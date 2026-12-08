#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""★ CHECK THE SANDBOX BOUNDARIES — THREE THINGS THE BLOG SAID WERE NOT ENFORCED ★

The blog's ``agent-sandbox-isolation`` list named three boundaries that were
*described* but not *enforced*:

  1. **the credential rule existed THREE times** — the shell matched by
     substring, the hook environment by suffix + word boundary, and the talon
     backend by a case-SENSITIVE substring with three markers the shell did
     not know ⇒ the same variable had different fates on different paths
     (`MYTOKEN` was stripped for the shell and handed to the hook
     subprocess; `HTTP_AUTHORIZATION` reached the shell child while the
     talon backend scrubbed it);
  2. **the deny list had two engines** — the permission module carried a
     general ``CommandAllowlist`` with the right semantics and NO caller,
     while the shell ran its own hand-written loop over its own rule table
     ⇒ "two rule sets exist, only one runs";
  3. **the captured output had no cap** — the tool collected stdout / stderr
     into memory without a limit; the transcript's 10 000-character
     offload threshold lives *after* the tool returns, so the window
     between "the child wrote it" and "the transcript prunes it" was open.

⇒ This gate checks the SHAPE of the fix, so the shape cannot silently
regress into "there is one rule" being a claim rather than a fact:

  1. core declares the ONE rule (``CredentialNames.isCredentialName`` /
     ``CredentialNames.sanitize``);
  2. that class really holds the marker list — somebody has to own it;
  3. the shell's ``isCredentialName`` DELEGATES to it;
  4. the shell carries NO marker list of its own (a second copy of a rule is
     a second rule that can disagree — and this one did);
  5. the hook environment's ``isSecretEnv`` DELEGATES to it;
  6. the hook environment carries NO marker list of its own;
  7. BOTH sanitizers go through that one class;
  8. the permission module's ``CommandAllowlist.Decision`` carries the
     matched rule — without it a caller cannot report which pattern
     matched, and would have to re-run the matching loop (a second copy of
     the decision);
  9. the shell's deny check goes through that engine and does NOT compile
     its own regexes;
 10. the deny list is built as deny rules with an ALLOW default (so a
     command that matches nothing is allowed);
 11. the output cap is a CONSTANT and the drain path ENFORCES the cap with
     that constant (a notice that merely quotes the number is not
     enforcement);
 12. the cap's VALUE is spelled exactly once in the shell's source, and the
     tool description quotes the constant (the model reads the description);
 13. the talon backend's public marker constant is DERIVED from the one
     rule (the constant stays — it is part of that module's ported surface
     — but the list is not written down twice);
 14. the talon backend asks the one rule for the secret-name half (the
     environment-hijack keys and the tracing providers' prefixes are a
     different concern and stay where they are).

★ THREE STATES, NOT TWO ★ (same rule as ``check-blog-baseline.py``)

  ``0`` OK — every invariant holds.
  ``1`` BROKEN — at least one invariant does not hold.
  ``2`` NOT MEASURED — a file could not be read.  **That is not a pass.**

★ WHY THE COMMENTS ARE STRIPPED FIRST ★ every check below asks "does this
body CALL X" — and a comment that says "call CredentialNames.isCredentialName"
would satisfy the question while the code does not.  The stripper removes
block and line comments while leaving string literals alone.

★ WHY THE REVERSE CHECKS LIVE IN THE GATE ★ a gate that has never been
observed to go red is a gate that might not be able to.  ``--reverse``
mutates a COPY of the tree once per invariant and asserts the mutation is
caught — so "this gate bites" is a measurement, not a claim, and it is
reproducible from the repository instead of living in a throwaway script.

★ AND CAUGHT BY THE RIGHT RULE ★ a mutation that trips some OTHER invariant
still counts as "caught" unless somebody checks which message came back ⇒ ⇒
so every reverse entry carries a MARKER — a substring the INTENDED rule's
message must contain — and a mutation caught without it is reported as
"caught for the wrong reason", which is a failure, not a pass.

Usage:

    python scripts/check-sandbox-boundaries.py [--root <repo>]
    python scripts/check-sandbox-boundaries.py --reverse
"""

# Copyright (c) 2026 maijun
#
# Permission is hereby granted, free of charge, to any person obtaining a copy
# of this software and associated documentation files (the "Software"), to deal
# in the Software without restriction, including without limitation the rights
# to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
# copies of the Software, and to permit persons to whom the Software is
# furnished to do so, subject to the following conditions:
#
# The above copyright notice and this permission notice shall be included in all
# copies or substantial portions of the Software.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
# OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
# SOFTWARE.

import argparse
import re
import shutil
import sys
import tempfile
from pathlib import Path

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

CREDENTIALS = "aethercode/aethercode-core/src/main/java/org/aethercode/core/security/CredentialNames.java"
BASH = "aethercode/aethercode-tools/src/main/java/org/aethercode/tools/shell/BashTool.java"
ENV = "aethercode/aethercode-code/src/main/java/org/aethercode/code/hooks/Env.java"
RUNTIME_ENV = "aethercode/aethercode-talon/src/main/java/org/aethercode/talon/runtime/RuntimeEnv.java"
ALLOWLIST = "aethercode/aethercode-permission/src/main/java/org/aethercode/permission/CommandAllowlist.java"

ALL_FILES = (CREDENTIALS, BASH, ENV, RUNTIME_ENV, ALLOWLIST)

# ★ THE MARKERS ★ the strings that make a name credential-shaped. A file that
# is NOT the owner of the rule must not mention them.
MARKER_LITERALS = ('"API_KEY"', '"APIKEY"', '"TOKEN"', '"SECRET"',
                   '"PASSWORD"', '"CREDENTIAL"', '"PRIVATE_KEY"', '"PASSWD"')

# ★ ENFORCEMENT, NOT MENTION ★ the output cap must be used to COMPUTE the
# room that is left, not merely quoted in a human-readable notice. The first
# alternative is the shape the shell uses (`CAP - captured`); the second
# accepts a counter compared against the cap in the other order, so a
# refactor of the enforcement point does not silently turn the gate red for
# a reason nobody looks at.
CAP_ENFORCEMENT = re.compile(
    r"MAX_CAPTURED_OUTPUT_CHARS\s*-\s*captured"
    r"|captured[^\n;]{0,40}[<>=!]{1,2}\s*MAX_CAPTURED_OUTPUT_CHARS")


# --------------------------------------------------------------- comment strip
def strip_comments(src: str) -> str:
    """Remove block and line comments, leaving string literals alone.

    ★ WHY ★ every check asks "does this body CALL X" — a comment that
    says "call CredentialNames.isCredentialName" would answer yes while the
    code does not.  Newlines are preserved so line-based patterns still work.
    """
    out = []
    i = 0
    n = len(src)
    in_block = False
    in_line = False
    in_str = False
    in_chr = False
    while i < n:
        c = src[i]
        nxt = src[i + 1] if i + 1 < n else ""
        if in_line:
            if c == "\n":
                in_line = False
                out.append(c)
            else:
                out.append(" ")
            i += 1
            continue
        if in_block:
            if c == "*" and nxt == "/":
                in_block = False
                out.append("  ")
                i += 2
                continue
            out.append("\n" if c == "\n" else " ")
            i += 1
            continue
        if in_str:
            out.append(c)
            if c == "\\" and i + 1 < n:
                out.append(src[i + 1])
                i += 2
                continue
            if c == '"':
                in_str = False
            i += 1
            continue
        if in_chr:
            out.append(c)
            if c == "\\" and i + 1 < n:
                out.append(src[i + 1])
                i += 2
                continue
            if c == "'":
                in_chr = False
            i += 1
            continue
        if c == "/" and nxt == "*":
            in_block = True
            out.append("  ")
            i += 2
            continue
        if c == "/" and nxt == "/":
            in_line = True
            out.append("  ")
            i += 2
            continue
        if c == '"':
            in_str = True
            out.append(c)
            i += 1
            continue
        if c == "'":
            in_chr = True
            out.append(c)
            i += 1
            continue
        out.append(c)
        i += 1
    return "".join(out)


def body_after(text: str, start: int):
    """Return the text of a brace-delimited body starting at/after ``start``."""
    i = text.find("{", start)
    if i < 0:
        return None
    depth = 0
    j = i
    while j < len(text):
        if text[j] == "{":
            depth += 1
        elif text[j] == "}":
            depth -= 1
            if depth == 0:
                return text[i + 1:j]
        j += 1
    return None


def method_body(text: str, decl_re):
    m = decl_re.search(text)
    if not m:
        return None
    return body_after(text, m.end())


def run_checks(root: Path):
    """Run every invariant against ``root``.

    Returns ``(checked, problems)`` — ``problems`` is a list of strings.
    A file that cannot be read is a PROBLEM, never a pass.
    """
    sources = {}
    for rel in ALL_FILES:
        path = root / rel
        try:
            sources[rel] = strip_comments(path.read_text(encoding="utf-8"))
        except OSError as exc:
            return 0, ["NOT MEASURED: %s is not readable: %s" % (rel, exc)]

    creds = sources[CREDENTIALS]
    bash = sources[BASH]
    env = sources[ENV]
    runtime_env = sources[RUNTIME_ENV]
    allow = sources[ALLOWLIST]

    problems = []
    checked = 0

    # -- 1. core declares the ONE rule --------------------------------
    if not re.search(r"class\s+CredentialNames\b", creds):
        problems.append("1. core has no `CredentialNames` class — the one credential rule has no home")
    elif not re.search(r"static\s+boolean\s+isCredentialName\s*\(\s*String\s+name\s*\)", creds):
        problems.append("1. `CredentialNames` declares no `isCredentialName(String)`")
    elif not re.search(r"static\s+Map<String,\s*String>\s+sanitize\s*\(", creds):
        problems.append("1. `CredentialNames` declares no `sanitize(Map)` — the two paths would "
                        "still filter by hand")
    else:
        checked += 1

    # -- 2. somebody OWNS the marker list -----------------------------
    if not any(m in creds for m in MARKER_LITERALS):
        problems.append("2. `CredentialNames` mentions no marker at all — the rule has no content")
    else:
        checked += 1

    # -- 3. the shell DELEGATES ----------------------------------------
    bash_delegate = method_body(
        bash, re.compile(r"static\s+boolean\s+isCredentialName\s*\(\s*String\s+name\s*\)"))
    if bash_delegate is None:
        problems.append("3. could not locate `BashTool.isCredentialName`")
    elif "CredentialNames.isCredentialName(" not in bash_delegate:
        problems.append("3. `BashTool.isCredentialName` does not delegate to `CredentialNames` — "
                        "the shell keeps its own answer")
    else:
        checked += 1

    # -- 4. the shell carries NO marker list ---------------------------
    own = [m for m in MARKER_LITERALS if m in bash]
    if own:
        problems.append("4. `BashTool` mentions %s — the shell carries a second copy of the "
                        "credential rule" % ", ".join(own))
    else:
        checked += 1

    # -- 5. the hook environment DELEGATES ----------------------------
    env_delegate = method_body(
        env, re.compile(r"static\s+boolean\s+isSecretEnv\s*\(\s*String\s+name\s*\)"))
    if env_delegate is None:
        problems.append("5. could not locate `hooks.Env.isSecretEnv`")
    elif "CredentialNames.isCredentialName(" not in env_delegate:
        problems.append("5. `hooks.Env.isSecretEnv` does not delegate to `CredentialNames` — "
                        "the hook path keeps its own answer")
    else:
        checked += 1

    # -- 6. the hook environment carries NO marker list -----------------
    own = [m for m in MARKER_LITERALS if m in env]
    if own:
        problems.append("6. `hooks.Env` mentions %s — the hook path carries a second copy of "
                        "the credential rule" % ", ".join(own))
    elif "SECRET_SUFFIXES" in env:
        problems.append("6. `hooks.Env` still declares its own `SECRET_SUFFIXES`")
    else:
        checked += 1

    # -- 7. BOTH sanitizers go through that one class ------------------
    bash_sanitize = method_body(
        bash, re.compile(r"static\s+java\.util\.Map<String,\s*String>\s+sanitizedEnv\s*\("))
    env_sanitize = method_body(
        env, re.compile(r"static\s+Map<String,\s*String>\s+sanitizeHookEnviron\s*\("))
    if bash_sanitize is None:
        problems.append("7. could not locate `BashTool.sanitizedEnv`")
    elif "CredentialNames.sanitize(" not in bash_sanitize:
        problems.append("7. `BashTool.sanitizedEnv` does not go through `CredentialNames.sanitize`")
    elif env_sanitize is None:
        problems.append("7. could not locate `hooks.Env.sanitizeHookEnviron`")
    elif "CredentialNames.sanitize(" not in env_sanitize:
        problems.append("7. `hooks.Env.sanitizeHookEnviron` does not go through "
                        "`CredentialNames.sanitize`")
    else:
        checked += 1

    # -- 8. the verdict carries the matched rule -----------------------
    if not re.search(r"record\s+Decision\s*\(\s*Verdict\s+verdict\s*,\s*String\s+reason\s*"
                     r"\s*,\s*String\s+pattern\s*\)", allow):
        problems.append("8. `CommandAllowlist.Decision` no longer carries the matched `pattern` — "
                        "a caller that has to name the rule would have to re-run the matching loop")
    else:
        checked += 1

    # -- 9. the deny check goes through the engine ---------------------
    deny_body = method_body(bash, re.compile(r"static\s+DenyReason\s+checkDenylist\s*\("))
    # ★ ORDER MATTERS ★ the two failures are INDEPENDENT facts, and an
    #   `elif` chain reports only the first ⇒ ⇒ so the "compiles its own
    #   regexes" half has to be asked FIRST: a body that both drops the
    #   delegation AND compiles a regex would otherwise always be reported
    #   as "does not go through", and the "own regexes" message would be
    #   unreachable ⇒ ⇒ (and a reverse check for it would then be caught
    #   for the WRONG reason — see `run_reverse`).
    if deny_body is None:
        problems.append("9. could not locate `BashTool.checkDenylist`")
    elif "Pattern.compile" in deny_body or ".matcher(" in deny_body:
        problems.append("9. `BashTool.checkDenylist` compiles its OWN regexes — that is the "
                        "second engine this round removed")
    elif "buildDenylist()" not in deny_body:
        problems.append("9. `BashTool.checkDenylist` does not go through `buildDenylist()` — "
                        "the shell runs its own loop and the permission engine stays unused")
    else:
        checked += 1

    # -- 10. the deny list is built as deny rules, default ALLOW -------
    # ★ WHERE THE CONSTRUCTION LIVES IS NOT THE POINT ★ R463 moved the
    #   construction into a helper — the table is built ONCE now, because the
    #   process environment cannot change under it — and asking "does the
    #   method NAMED `buildDenylist` contain `new CommandAllowlist`" would
    #   measure the NAME, not the rule ⇒ ⇒ so the gate looks for the method
    #   that actually constructs the table and checks THAT one.
    build_body = None
    builder = None
    for m in re.finditer(
            r"static\s+org\.aethercode\.permission\.CommandAllowlist\s+(\w+)\s*\(", bash):
        b = body_after(bash, m.end())
        if b and "new org.aethercode.permission.CommandAllowlist()" in b:
            build_body = b
            builder = m.group(1)
            break
    if build_body is None:
        problems.append("10. could not locate the method that builds the deny list "
                        "(no method constructs a `CommandAllowlist`)")
    elif "Verdict.ALLOW" not in build_body:
        problems.append("10. the deny list builder (%s) does not set the default verdict "
                        "to ALLOW — a command that matches nothing would be refused"
                        % builder)
    elif not re.search(r"for\s*\(Object\[\]\s+entry\s*:\s*BUILTIN_DENY\)\s*\{[^}]*list\.deny\(",
                       build_body):
        problems.append("10. the deny list builder (%s) does not add the BUILT-IN table "
                        "as DENY rules — the table would not be enforced" % builder)
    else:
        checked += 1

    # -- 11. the cap is a constant and the drain ENFORCES it ----------
    if not re.search(r"static\s+final\s+int\s+MAX_CAPTURED_OUTPUT_CHARS\s*=", bash):
        problems.append("11. `BashTool` has no `MAX_CAPTURED_OUTPUT_CHARS` constant — "
                        "the captured output is unbounded again")
    else:
        # ★ EVERY OVERLOAD ★ `drain` has two (one delegates to the other),
        # and the cap lives in the six-argument one. Asking "the first
        # `drain` body" would look at the WRONG body — a needle that is not
        # unique lands on the wrong occurrence and pretends to have tested
        # something.
        drain_bodies = []
        for m in re.finditer(r"private\s+static\s+Thread\s+drain\s*\(", bash):
            b = body_after(bash, m.end())
            if b:
                drain_bodies.append(b)
        # ★ ENFORCEMENT, NOT MENTION ★ the constant appears TWICE in that
        #   body: once where the room left is computed (that is the
        #   enforcement) and once in the "[output truncated at N]" notice
        #   (that is only prose) ⇒ ⇒ asking "does a drain body MENTION the
        #   constant" would still pass when the enforcement point stopped
        #   using it ⇒ ⇒ so the check looks for the constant in an
        #   arithmetic relation with the running counter.
        if not drain_bodies:
            problems.append("11. could not locate the drain method that captures the output")
        elif not any(CAP_ENFORCEMENT.search(b) for b in drain_bodies):
            problems.append("11. no drain overload enforces the cap with "
                            "`MAX_CAPTURED_OUTPUT_CHARS` — the constant exists but "
                            "nothing enforces it")
        else:
            checked += 1

    # -- 12. the cap's VALUE is spelled once, and quoted by the desc ---
    spelled = bash.count("100_000") + bash.count("100000")
    if spelled != 1:
        problems.append("12. the output cap's value is spelled %d time(s) in `BashTool` — "
                        "one copy, so the number cannot drift" % spelled)
    elif "+ MAX_CAPTURED_OUTPUT_CHARS +" not in bash:
        problems.append("12. the tool description does not quote the cap from the constant — "
                        "the model would not know how much output it gets")
    else:
        checked += 1

    # -- 13. the talon backend's marker list is DERIVED ----------------
    own = [m for m in MARKER_LITERALS if m in runtime_env]
    if "CredentialNames.MARKERS" not in runtime_env:
        problems.append("13. `RuntimeEnv.BACKEND_ENV_SECRET_MARKERS` is not derived from "
                        "`CredentialNames.MARKERS` — the talon backend keeps its own list")
    elif own:
        problems.append("13. `RuntimeEnv` still spells the markers out (%s) — a third copy of "
                        "the rule" % ", ".join(own))
    else:
        checked += 1

    # -- 14. the talon backend asks the one rule ------------------------
    scrub_body = method_body(
        runtime_env, re.compile(r"static\s+boolean\s+isScrubbedBackendEnvKey\s*\("))
    if scrub_body is None:
        problems.append("14. could not locate `RuntimeEnv.isScrubbedBackendEnvKey`")
    elif "CredentialNames.isCredentialName(" not in scrub_body:
        problems.append("14. `RuntimeEnv.isScrubbedBackendEnvKey` does not ask "
                        "`CredentialNames` — the talon backend keeps its own answer")
    else:
        checked += 1

    return checked, problems


# ------------------------------------------------------------------ reverse
# ★ EVERY ENTRY CARRIES A MARKER ★ the fifth element is a substring that the
#   PROBLEM MESSAGE of the intended invariant must contain.  Without it, a
#   mutation that trips some OTHER rule would still count as "caught" ⇒ ⇒ and
#   "caught for the wrong reason" is not caught at all ⇒ ⇒ (this bit the gate
#   twice already: the "own regexes" half of invariant 9 was unreachable
#   because the `elif` chain reported the delegation half first).
REVERSE_MUTATIONS = [
    ("3. the shell's delegation", BASH,
     "return org.aethercode.core.security.CredentialNames.isCredentialName(name);",
     "return false;",
     "3. `BashTool.isCredentialName`"),
    ("4. a second marker list in the shell", BASH,
     "return org.aethercode.core.security.CredentialNames.isCredentialName(name);",
     "return name != null && name.contains(\"API_KEY\");",
     "4. `BashTool` mentions"),
    ("5. the hook path's delegation", ENV,
     "return org.aethercode.core.security.CredentialNames.isCredentialName(name);",
     "return false;",
     "5. `hooks.Env.isSecretEnv`"),
    ("6. a second marker list in the hook path", ENV,
     "return org.aethercode.core.security.CredentialNames.isCredentialName(name);",
     "return name != null && name.contains(\"TOKEN\");",
     "6. `hooks.Env` mentions"),
    ("7. the shell's sanitizer", BASH,
     "return org.aethercode.core.security.CredentialNames.sanitize(env);",
     "return env;",
     "7. `BashTool.sanitizedEnv`"),
    ("8. the verdict's matched pattern", ALLOWLIST,
     "public record Decision(Verdict verdict, String reason, String pattern) {",
     "public record Decision(Verdict verdict, String reason) {",
     "8. `CommandAllowlist.Decision`"),
    ("9. the deny check goes through the engine", BASH,
     "buildDenylist().check(cmd)",
     "null",
     "9. `BashTool.checkDenylist` does not go through"),
    ("9b. the deny check compiles its own regexes", BASH,
     "org.aethercode.permission.CommandAllowlist.Decision d = buildDenylist().check(cmd);",
     "org.aethercode.permission.CommandAllowlist.Decision d = "
     "java.util.regex.Pattern.compile(\"x\").matcher(cmd).find() ? null : null;",
     "9. `BashTool.checkDenylist` compiles its OWN regexes"),
    ("10a. the deny list defaults to ALLOW", BASH,
     "list.defaultVerdict(org.aethercode.permission.CommandAllowlist.Verdict.ALLOW);",
     "list.defaultVerdict(org.aethercode.permission.CommandAllowlist.Verdict.DENY);",
     "does not set the default verdict to ALLOW"),
    ("10b. the built-in table is added as DENY rules", BASH,
     "list.deny(new org.aethercode.permission.CommandAllowlist.Rule(",
     "list.allow(new org.aethercode.permission.CommandAllowlist.Rule(",
     "does not add the BUILT-IN table"),
    ("11. the drain enforces the constant", BASH,
     "int room = MAX_CAPTURED_OUTPUT_CHARS - captured.get();",
     "int room = 100000 - captured.get();",
     "11. no drain overload enforces the cap"),
    ("12a. the cap's value is spelled once", BASH,
     "+ MAX_CAPTURED_OUTPUT_CHARS +",
     "+ 100000 +",
     "12. the output cap's value is spelled"),
    ("12b. the description quotes the constant", BASH,
     "+ MAX_CAPTURED_OUTPUT_CHARS +",
     "+ \"cap\" +",
     "12. the tool description does not quote the cap"),
    ("13. the talon marker list is derived", RUNTIME_ENV,
     "org.aethercode.core.security.CredentialNames.MARKERS.toArray(new String[0])",
     "new String[] {\"TOKEN\"}",
     "13. `RuntimeEnv.BACKEND_ENV_SECRET_MARKERS`"),
    ("14. the talon backend asks the one rule", RUNTIME_ENV,
     "return org.aethercode.core.security.CredentialNames.isCredentialName(key);",
     "return false;",
     "14. `RuntimeEnv.isScrubbedBackendEnvKey`"),
]


def run_reverse(root: Path):
    """Mutate a COPY of the tree once per invariant and assert it is caught."""
    print("reverse checks: each mutation must turn the gate RED")
    print()
    missed = []
    with tempfile.TemporaryDirectory(prefix="sandbox-gate-rev-") as tmp:
        base = Path(tmp) / "tree"
        for rel in ALL_FILES:
            dst = base / rel
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(root / rel, dst)

        for entry in REVERSE_MUTATIONS:
            label, rel, old, new = entry[0], entry[1], entry[2], entry[3]
            marker = entry[4] if len(entry) > 4 else None
            path = base / rel
            text = path.read_text(encoding="utf-8")
            if old not in text:
                print("  X SETUP BROKEN: %s -- the mutation anchor is not in the file" % label)
                missed.append(label)
                continue
            path.write_text(text.replace(old, new, 1), encoding="utf-8")
            _checked, problems = run_checks(base)
            if not problems:
                print("  X %-52s -> NOT CAUGHT (the mutation survived)" % label)
                missed.append(label)
            elif marker and not any(marker in p for p in problems):
                print("  X %-52s -> CAUGHT FOR THE WRONG REASON (no problem mentions %r)"
                      % (label, marker))
                missed.append(label)
            else:
                print("  OK %-52s -> %d problem(s): %s"
                      % (label, len(problems), problems[0][:90]))
            path.write_text(text, encoding="utf-8")

    print()
    if missed:
        print("REVERSE BROKEN: %d mutation(s) survived" % len(missed))
        return 1
    print("OK: every mutation was caught (%d reverse check(s))" % len(REVERSE_MUTATIONS))
    return 0


def main():
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass

    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=None, help="path to the repository root")
    ap.add_argument("--reverse", action="store_true",
                    help="mutate a copy of the tree and assert each invariant is caught")
    args = ap.parse_args()
    root = Path(args.root) if args.root else _DEFAULT_ROOT

    if args.reverse:
        return run_reverse(root)

    print("root: %s" % root)
    print()
    checked, problems = run_checks(root)
    for p in problems:
        print("  X " + p)
    print()
    print("checked %d invariant(s)" % checked)
    if problems:
        print("BROKEN: %d problem(s)" % len(problems))
        return 1
    print("OK: one credential rule, one deny engine, and a hard cap on the captured output.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
