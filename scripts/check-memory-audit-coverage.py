#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""★ CHECK THAT THE AUDIT ENUM AND THE AUDIT PRODUCERS AGREE ★

The downstream's memory article (§4.12) carries a row that reads
"the audit only covers three actions": of the TEN actions the
``MemoryAudit.Action`` enum advertised, the production path produced
``write`` / ``recall`` / ``decay`` and NOTHING else — read, delete,
compress, share, setSensitivity, tombstone and prune were enum values
and nothing more.  So "the audit log records ten kinds of memory
action" was a statement about a TYPE, not about a system.

★ THE DISEASE IS THE SAME ONE THE REGISTER'S §4.11 ⑤ COLUMN IS ABOUT ★
that column is "the comment promised more than the code did" — here the
promise is carried by a type instead of a comment, which is the same
illness in a place nobody thought to look.

⇒ This gate measures the PAIR, in both directions:

  1. every ``Action`` value has a PRODUCTION producer (a
     ``MemoryAudit.Action.X`` in some module's ``src/main``);
  2. every ``Decision`` value has a PRODUCTION producer;
  3. the schema block in the class javadoc lists EXACTLY the enum's
     wire values — one truth, one copy (a doc that lists an action
     nobody can produce is the same promise in a second place);
  4. the paper value is GONE — ``share`` describes an operation this
     codebase does not perform at all, so it must not sit in the enum
     advertising itself.  (``prune`` was here once and was NOT
     permanent: it was removed because it had no producer, and it came
     back in R427 because the hard-delete stage finally has one.)
  5. the sensitivity label is actually READ on the path that puts
     structured entries in front of the model, and every refusal is
     audited as ``filtered-pii``;
  6. the soft delete writes ONE line per entry (a total cannot answer
     "which entries were forgotten?");
  7. the ``memory/setSensitivity`` RPC is registered on BOTH transports
     (stdio's ``registerAll`` and the HTTP switch) — a fix that lands on
     one path only is a half-wired fix;
  8. the HARD-DELETE STAGE is reachable: the lifecycle's ``forget``
     really calls the policy's ``prune`` (the irreversible stage) and
     its ``runDecayPass`` (the recoverable one), and the
     ``memory/forget`` RPC that drives it is registered on BOTH
     transports.

★ WHY THE COMMENTS ARE STRIPPED FIRST ★ every check below asks "does
this body CALL X" — and a comment that says "call complete(prompt)"
would satisfy the question while the code does not.

★ THREE STATES, NOT TWO ★ (same rule as the other gates)

  ``0`` OK — every invariant holds.
  ``1`` BROKEN — at least one invariant does not hold.
  ``2`` NOT MEASURED — a file could not be read.  **That is not a pass.**

★ WHY THE REVERSE CHECKS LIVE IN THE GATE ★ a gate that has never been
observed to go red is a gate that might not be able to.  ``--reverse``
mutates a COPY of the tree once per invariant and asserts the mutation
is caught.

Usage:

    python scripts/check-memory-audit-coverage.py [--root <repo>]
    python scripts/check-memory-audit-coverage.py --reverse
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

AUDIT = "aethercode/aethercode-memory/src/main/java/org/aethercode/memory/MemoryAudit.java"
LIFECYCLE = "aethercode/aethercode-memory/src/main/java/org/aethercode/memory/MemoryLifecycle.java"
POLICY = "aethercode/aethercode-memory/src/main/java/org/aethercode/memory/ForgettingPolicy.java"
SENSITIVITY = "aethercode/aethercode-memory/src/main/java/org/aethercode/memory/Sensitivity.java"
LAYERED = "aethercode/aethercode-memory/src/main/java/org/aethercode/memory/LayeredMemoryStore.java"
METHODS = "aethercode/aethercode-protocol/src/main/java/org/aethercode/protocol/methods/MemoryMethods.java"
HTTP = "aethercode/aethercode-protocol/src/main/java/org/aethercode/protocol/http/HttpJsonRpcServer.java"
ACM = "aethercode/aethercode-protocol/src/main/java/org/aethercode/protocol/methods/AetherCodeMethods.java"

ALL_FILES = (AUDIT, LIFECYCLE, POLICY, SENSITIVITY, LAYERED, METHODS, HTTP, ACM)

# The values that were advertised but never produced, and that describe
# operations this codebase does not perform at all.
# R427: ``PRUNE`` used to be in this tuple. It was removed in R425
# because the hard delete had no production entry point -- the method
# existed and only tests called it. R427 gave the stage one
# (``memory/forget`` with ``mode: "hard"``), so the action came back.
# The rule is "an action must have a producer", NOT "an action once
# removed stays removed".
PAPER_ACTIONS = ("SHARE",)


# --------------------------------------------------------------- comment strip
def strip_comments(src: str) -> str:
    """Remove block and line comments, leaving string literals alone.

    ★ WHY ★ every check asks "does this body CALL X" — a comment that
    says "call complete(prompt)" would answer yes while the code does
    not.  Newlines are preserved so line-based patterns still work.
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


def body_after(text: str, pos: int):
    """the text inside the braces that follow ``pos`` (None if unbalanced)."""
    i = text.find("{", pos)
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


def method_body(text: str, decl_re: str):
    """the body of the method whose DECLARATION matches ``decl_re``.

    ★ WHY THE DECLARATION AND NOT THE NAME ★ the first occurrence of a
    method's name in a file is often its CALL SITE (an earlier method
    calls it), and the braces after a call site belong to the caller's
    block — so a name search reads the wrong body.
    """
    m = re.search(decl_re, text)
    if not m:
        return None
    return body_after(text, m.end() - 1)


def enum_values(src: str, name: str):
    """the (constant, wire) pairs of a nested enum in ``src``."""
    m = re.search(r"public enum %s\s*\{" % name, src)
    if not m:
        return None
    # m.end() is one past the enum's OWN opening brace — body_after must
    # start THERE, or it finds the next brace further down the file.
    body = body_after(src, m.end() - 1)
    if body is None:
        return None
    return re.findall(r"\b([A-Z][A-Z_]*)\s*\(\s*\"([A-Za-z]+)\"\s*\)", body)


def schema_action_names(src: str):
    """the wire names the class javadoc's schema block advertises."""
    i = src.find('"action":')
    if i < 0:
        return None
    end = src.find('",', i)
    if end < 0:
        return None
    block = src[i:end + 2]
    names = re.findall(r'"([A-Za-z]+)"', block)
    return names[1:] if names else None


def production_sources(root: Path):
    """every ``src/main`` java file of every module, as (rel, stripped text)."""
    out = []
    base = root / "aethercode"
    if not base.is_dir():
        return out
    for path in sorted(base.glob("*/src/main/java/**/*.java")):
        try:
            text = path.read_text(encoding="utf-8")
        except OSError:
            continue
        rel = path.relative_to(root).as_posix()
        out.append((rel, strip_comments(text)))
    return out


def run_checks(root: Path):
    """Run every invariant against ``root``.

    Returns ``(checked, problems)`` — ``problems`` is a list of strings.
    A file that cannot be read is a PROBLEM, never a pass.
    """
    sources = {}
    raw = {}
    for rel in ALL_FILES:
        path = root / rel
        try:
            text = path.read_text(encoding="utf-8")
        except OSError as exc:
            return 0, ["NOT MEASURED: %s is not readable: %s" % (rel, exc)]
        raw[rel] = text
        sources[rel] = strip_comments(text)

    audit = sources[AUDIT]
    audit_raw = raw[AUDIT]
    lifecycle = sources[LIFECYCLE]
    policy = sources[POLICY]
    methods = sources[METHODS]
    http = sources[HTTP]
    acm = sources[ACM]

    problems = []
    checked = 0

    # -- 1. every Action value has a PRODUCTION producer ---------------
    actions = enum_values(audit, "Action")
    if not actions:
        problems.append("1. could not read the Action enum out of MemoryAudit.java")
    else:
        producers = production_sources(root)
        if not producers:
            problems.append("1. NOT MEASURED: no src/main java file was found under aethercode/")
        else:
            for const, wire in actions:
                needle = "MemoryAudit.Action.%s" % const
                sites = [rel for rel, text in producers if needle in text]
                if not sites:
                    problems.append(
                        "1. the action `%s` (%s) has NO production producer — the enum "
                        "advertises it, nothing emits it" % (const, wire))
                else:
                    checked += 1

    # -- 2. every Decision value has a PRODUCTION producer --------------
    decisions = enum_values(audit, "Decision")
    if not decisions:
        problems.append("2. could not read the Decision enum out of MemoryAudit.java")
    else:
        producers = production_sources(root)
        for const, wire in decisions:
            needle = "MemoryAudit.Decision.%s" % const
            sites = [rel for rel, text in producers if needle in text]
            if not sites:
                problems.append(
                    "2. the decision `%s` (%s) has NO production producer — a refusal "
                    "that is never written down cannot be audited" % (const, wire))
            else:
                checked += 1

    # -- 3. the schema block lists EXACTLY the enum's wire values -------
    schema = schema_action_names(audit_raw)
    if schema is None:
        problems.append("3. could not read the schema block out of MemoryAudit.java")
    elif not actions:
        pass
    elif set(schema) != set(w for _, w in actions) or len(schema) != len(actions):
        problems.append(
            "3. the javadoc schema advertises %s but the enum holds %s — one truth, "
            "one copy" % (sorted(schema), sorted(w for _, w in actions)))
    else:
        checked += 1

    # -- 4. the paper values are GONE -----------------------------------
    for const in PAPER_ACTIONS:
        if re.search(r"\b%s\s*\(\s*\"[a-zA-Z]+\"\s*\)" % const, audit):
            problems.append(
                "4. the action `%s` is still in the enum — it describes an operation "
                "this codebase does not perform, so it must not advertise itself" % const)
        else:
            checked += 1

    # -- 5. the sensitivity label is READ, and the refusal is audited ---
    gate = method_body(lifecycle, r"private\s+void\s+collectEntryCandidates\s*\(")
    refusal = method_body(lifecycle, r"private\s+void\s+auditFilteredPii\s*\(")
    if gate is None:
        problems.append("5. could not locate `collectEntryCandidates`")
    elif refusal is None:
        problems.append("5. could not locate `auditFilteredPii`")
    elif "isHiddenByDefault()" not in gate:
        problems.append(
            "5. `collectEntryCandidates` never reads `isHiddenByDefault()` — the "
            "sensitivity label is stored and nothing asks")
    elif "auditFilteredPii" not in gate:
        problems.append(
            "5. `collectEntryCandidates` filters without recording the refusal — the "
            "`filtered-pii` decision would have no producer again")
    elif "Decision.FILTERED_PII" not in refusal:
        problems.append(
            "5. `auditFilteredPii` does not write the `filtered-pii` decision")
    else:
        checked += 1

    # -- 5b. the default really is "without the sensitive ones" ---------
    if "entryCandidates(false)" not in lifecycle:
        problems.append(
            "5b. the no-argument `entryCandidates()` does not delegate to the "
            "filtering overload — the production caller could still opt in by accident")
    else:
        checked += 1

    # -- 6. the soft delete writes ONE line per entry -------------------
    decay_pass = method_body(
        policy,
        r"public\s+Report\s+runDecayPass\s*\(\s*FileBackedMemory\s+store\s*,\s*"
        r"boolean\s+force\s*,\s*Instant\s+now\s*,\s*int\s+maxItems\s*\)")
    if decay_pass is None:
        problems.append("6. could not locate the four-argument `runDecayPass`")
    elif "tombstonedIds.add(" not in decay_pass:
        problems.append(
            "6. the decay pass does not COLLECT the ids it soft-deleted — the report "
            "carries a count, and a count cannot answer 'what was forgotten?'")
    elif not re.search(r"tombstonedIds\s*\)", decay_pass):
        problems.append(
            "6. the decay pass collects the ids but does not hand them back — the "
            "report still only carries the count")
    else:
        checked += 1
    decay = method_body(lifecycle, r"public\s+void\s+runPeriodicDecay\s*\(")
    if decay is None:
        problems.append("6. could not locate `runPeriodicDecay`")
    elif "auditTombstones" not in decay:
        problems.append(
            "6. `runPeriodicDecay` does not write the per-entry tombstone lines")
    elif "Action.TOMBSTONE" not in lifecycle:
        problems.append("6. the `tombstone` action has no producer in the lifecycle")
    else:
        checked += 1

    # -- 8. the hard-delete stage is REACHABLE ---------------------------
    forget = method_body(lifecycle, r"public\s+ForgetReport\s+forget\s*\(")
    if forget is None:
        problems.append(
            "8. could not locate `forget` on the lifecycle -- the forgetting "
            "pipeline has no production entry point for either stage")
    elif "forgettingPolicy.prune(" not in forget:
        problems.append(
            "8. `forget` never calls the policy's `prune` -- the HARD-delete "
            "stage still has no production caller")
    elif "forgettingPolicy.runDecayPass(" not in forget:
        problems.append(
            "8. `forget` never calls the policy's `runDecayPass` -- the soft "
            "stage is not reachable on demand either")
    else:
        checked += 1
    if "METHOD_FORGET" not in methods or "this::forget" not in methods:
        problems.append(
            "8. the stdio path does not register `memory/forget` -- the "
            "forgetting stages could not be triggered")
    else:
        checked += 1
    if 'case "memory/forget"' not in http:
        problems.append(
            "8. the HTTP+WS path does not route `memory/forget` -- a fix "
            "that lands on one transport only is a half-wired fix")
    else:
        checked += 1

    # -- 7. the setSensitivity RPC is on BOTH transports -----------------
    if "METHOD_SET_SENSITIVITY" not in methods or "this::setSensitivity" not in methods:
        problems.append(
            "7. the stdio path does not register `memory/setSensitivity` — the "
            "label could be stored and never changed")
    else:
        checked += 1
    if 'case "memory/setSensitivity"' not in http:
        problems.append(
            "7. the HTTP+WS path does not route `memory/setSensitivity` — a fix "
            "that lands on one transport only is a half-wired fix")
    else:
        checked += 1

    return checked, problems


REVERSE_MUTATIONS = [
    ("1. an action loses its producer",
     LIFECYCLE, "MemoryAudit.Action.TOMBSTONE", "MemoryAudit.Action.WRITE"),
    ("2. a decision loses its producer",
     LIFECYCLE, "MemoryAudit.Decision.FILTERED_PII", "MemoryAudit.Decision.ALLOW"),
    ("3. the schema block drifts from the enum",
     AUDIT, '*               "recall" | "setSensitivity" | "tombstone" | "prune",',
     '*               "recall" | "setSensitivity" | "tombstone" | "prune" | "share",'),
    ("4. a paper action comes back",
     AUDIT, '        PRUNE("prune");',
     '        PRUNE("prune"),\n        SHARE("share");'),
    ("5. the sensitivity gate stops reading the label",
     LIFECYCLE, "it.sensitivity().isHiddenByDefault()", "false"),
    ("6. the soft delete stops naming the entries",
     POLICY, "tombstonedIds.add(it.id());", ""),
    ("7. the HTTP transport loses the route",
     HTTP, '            case "memory/setSensitivity"         -> routeMemory(m -> m.setSensitivity(params)); // R425\n', ""),
    ("8a. the stdio path loses the forget RPC",
     METHODS, '        dispatcher.register(METHOD_FORGET,               this::forget); // R427\n', ""),
    ("8b. the hard-delete stage stops being reachable",
     LIFECYCLE, "forgettingPolicy.prune(target, at, cut);",
     "forgettingPolicy.runDecayPass(target, force, at, 0);"),
]


def run_reverse(root: Path):
    """Mutate a COPY of the tree once per invariant and assert it is caught."""
    print("reverse checks: each mutation must turn the gate RED")
    print()
    missed = []
    with tempfile.TemporaryDirectory(prefix="audit-gate-rev-") as tmp:
        base = Path(tmp) / "tree"
        for rel in ALL_FILES:
            dst = base / rel
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(root / rel, dst)

        for label, rel, old, new in REVERSE_MUTATIONS:
            path = base / rel
            text = path.read_text(encoding="utf-8")
            if old not in text:
                print("  X SETUP BROKEN: %s -- the mutation anchor is not in the file" % label)
                missed.append(label)
                continue
            path.write_text(text.replace(old, new, 1), encoding="utf-8")
            _checked, problems = run_checks(base)
            if problems:
                print("  OK %-52s -> %d problem(s): %s"
                      % (label, len(problems), problems[0][:90]))
            else:
                print("  X %-52s -> NOT CAUGHT (the mutation survived)" % label)
                missed.append(label)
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
    print("OK: every audit action the enum advertises has a production producer, "
          "and the sensitivity label is really read.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
