#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""★ THE PERMISSION DECISIONS LEAVE A TRAIL ★ (R481)

THE DEFECT THIS GATE WAS WRITTEN FOR
====================================

``PermissionAuditLog`` was a complete, tested implementation of an
append-only audit trail for permission decisions -- and NOTHING in the
product ever wrote to it.  The daemon ruled on every tool call (deny
rules, allow rules, the permission mode, the matrix, the
skip-confirmation registry, the risk auto-approvals, and the answers a
human gave) and said NOTHING about any of it anywhere.

⇒ This gate measures the WIRING, not the feature:

  1. the trail is process-wide (one instance, one file) and the CLI
     enables it in the ONE place every engine passes through;
  2. every decision the policy makes by itself is written -- including
     the matrix subclass's early returns, which never reach the parent's
     ``check()``;
  3. the prompter writes the ASK event and the verdict, and the
     verdict's actor is CHOSEN (a timeout is not a user's decision);
  4. every ``Decision`` value has a production producer (the rule the
     memory audit follows);
  5. the trail file is owner read/write only (it carries the tool
     inputs);
  6. one malformed line does not cost the whole trail;
  7. the gate sees something (no vacuous truth).

★ WHY THE SOURCE ★ the Java module tests are not in the gate manifest, so
an invariant only they know about is an invariant the fast gates cannot
see.  ★ AND WHY THE COMMENTS ARE STRIPPED ★ a comment that says "the
policy records the decision" is not evidence that it does -- so the
gate reads the CODE, and the words stay the human's.

★ WHY THE ACTORS ARE TWO ★ only the prompter knows whether a HUMAN
answered or the risk policy answered on its own.  Writing "user" for
an auto-approval puts a decision nobody made into the audit trail, so
the gate requires the verdict's actor to be chosen, not constant.

THREE STATES, NOT TWO (house rule)
  ``0`` OK            -- every invariant holds.
  ``1`` BROKEN        -- an invariant does not hold.
  ``2`` NOT MEASURED  -- the sources could not be read.  **That is not a
                        pass.**

Usage:
    python -B scripts/check-permission-audit-wiring.py [--root <repo>]
    python -B scripts/check-permission-audit-wiring.py --reverse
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
import os
import re
import shutil
import sys
import tempfile
from pathlib import Path

try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
except Exception:
    pass

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

PERM = "aethercode/aethercode-permission/src/main/java/org/aethercode/permission/"
AUDIT_REL = PERM + "PermissionAuditLog.java"
POLICY_REL = PERM + "ProjectPermissionPolicy.java"
MATRIX_REL = PERM + "MatrixPermissionPolicy.java"
PROMPTER_REL = ("aethercode/aethercode-protocol/src/main/java/org/aethercode/"
                "protocol/permissions/JsonRpcPermissionPrompter.java")
MAIN_REL = "aethercode/aethercode-cli/src/main/java/org/aethercode/cli/Main.java"

SOURCES = (AUDIT_REL, POLICY_REL, MATRIX_REL, PROMPTER_REL, MAIN_REL)

# ★ THE CONSTRUCTIONS THAT MUST BE WRITTEN DOWN ★ every one of these is a
# decision the runtime made; each must be followed by an audit call before
# the method returns.
ALLOW_CONSTRUCTION = "new PermissionResult.Allow(input)"
DENY_CONSTRUCTION = "PermissionResult.Deny.of(msg)"

AUDIT_CALL_RE = re.compile(r"audit\w*\s*\(")
ACTOR_ARG_RE = re.compile(r"audit\w*\s*\(([^;]*?)\)\s*;", re.S)
DECISION_MAP_RE = re.compile(
    r"case\s+PermissionResult\.(\w+)[^;]*?->\s*Entry\.Decision\.(\w+)\s*;")
ENUM_RE = re.compile(r"enum\s+Decision\s*\{([^}]*)\}")


# ------------------------------------------------------------------ reading
def strip_java_comments(src):
    """The CODE, without the comments.  String and char literals survive."""
    out = []
    i = 0
    n = len(src)
    while i < n:
        c = src[i]
        if src.startswith('"""', i):
            j = src.find('"""', i + 3)
            j = n if j < 0 else j + 3
            out.append(src[i:j])
            i = j
            continue
        if c == '"' or c == "'":
            q = c
            out.append(c)
            i += 1
            while i < n:
                if src[i] == "\\":
                    out.append(src[i])
                    i += 1
                    if i < n:
                        out.append(src[i])
                        i += 1
                    continue
                out.append(src[i])
                if src[i] == q:
                    i += 1
                    break
                i += 1
            continue
        if c == "/" and i + 1 < n and src[i + 1] == "/":
            while i < n and src[i] != "\n":
                i += 1
            continue
        if c == "/" and i + 1 < n and src[i + 1] == "*":
            i += 2
            while i + 1 < n and not (src[i] == "*" and src[i + 1] == "/"):
                i += 1
            i += 2
            continue
        out.append(c)
        i += 1
    return "".join(out)


def method_body(text, signature):
    """The body of a method, located by its DECLARATION (a call site would
    find the wrong method)."""
    i = text.find(signature)
    if i < 0:
        return ""
    j = text.find("{", i)
    if j < 0:
        return ""
    depth = 0
    k = j
    while k < len(text):
        if text[k] == "{":
            depth += 1
        elif text[k] == "}":
            depth -= 1
            if depth == 0:
                break
        k += 1
    return text[j:k + 1]


def read_sources(root):
    """{relative posix path: code-without-comments}, or None when a file is
    missing."""
    out = {}
    for rel in SOURCES:
        p = root / rel
        if not p.is_file():
            return None
        try:
            out[rel] = strip_java_comments(p.read_text(encoding="utf-8"))
        except OSError:
            return None
    return out


def production_sources(root):
    """[(relative path, code)] for every src/main java file under aethercode/.

    ★ THE EVIDENCE EXCLUDES THE TABLE BEING CHECKED ★ a gate that asks
    "does this name have a producer?" must not find the name in the very
    class that declares it -- otherwise the declaration would answer the
    question.
    """
    out = []
    base = root / "aethercode"
    if not base.is_dir():
        return out
    for p in sorted(base.rglob("*.java")):
        parts = p.parts
        if "src" not in parts or "main" not in parts:
            continue
        try:
            rel = p.relative_to(root).as_posix()
            text = strip_java_comments(p.read_text(encoding="utf-8"))
        except OSError:
            continue
        out.append((rel, text))
    return out


def window_after(text, index, limit=600):
    """The text from ``index`` up to the next ``return`` (or ``limit``
    characters) -- the statements that follow a decision's construction."""
    tail = text[index:index + limit]
    cut = tail.find("return ")
    if cut >= 0:
        tail = tail[:cut]
    return tail


# ------------------------------------------------------------------ checks
def run_checks(root):
    problems = []
    checked = 0

    src = read_sources(root)
    if src is None:
        return 0, ["NOT MEASURED: cannot read the permission audit's sources"]

    audit = src[AUDIT_REL]
    policy = src[POLICY_REL]
    matrix = src[MATRIX_REL]
    prompter = src[PROMPTER_REL]
    main = src[MAIN_REL]

    # ---- I1: one process-wide trail, enabled in the one builder -------
    checked += 1
    if "public static PermissionAuditLog current(" not in audit:
        problems.append(
            "PermissionAuditLog has no process-wide instance (current()) -- two "
            "producers would each build their own trail")
    if "public static PermissionAuditLog enable(" not in audit:
        problems.append(
            "PermissionAuditLog cannot be enabled (enable()) -- nothing can turn "
            "the trail on")
    builder = method_body(main, "AetherCodeEngine buildEngineForSession(org.aethercode.sdk.SessionSpec spec)")
    if not builder:
        problems.append(
            "the CLI's engine builder (Main.buildEngineForSession) could not be "
            "located -- the trail would be enabled nowhere")
    elif "PermissionAuditLog.enable(" not in builder:
        problems.append(
            "the CLI's engine builder does not enable the permission trail -- "
            "the headless runs and the createEngine RPC would be un-audited")
    for name, code in (("the policy", policy), ("the prompter", prompter)):
        if "new PermissionAuditLog(" in code:
            problems.append(
                "%s builds its OWN PermissionAuditLog -- that is a second trail "
                "telling a slightly different story" % name)
        if "PermissionAuditLog.current()" not in code:
            problems.append(
                "%s never reads the process-wide trail (PermissionAuditLog.current()) "
                "-- it cannot write anything down" % name)

    # ---- I2: every decision the POLICY makes is written ---------------
    checked += 1
    for label, code in (("the policy", policy), ("the matrix policy", matrix)):
        for construction in (ALLOW_CONSTRUCTION, DENY_CONSTRUCTION):
            pos = 0
            while True:
                i = code.find(construction, pos)
                if i < 0:
                    break
                pos = i + len(construction)
                # the construction itself may sit on either side of the
                # assignment; look at what follows it.
                tail = window_after(code, pos)
                if "audit" not in tail:
                    problems.append(
                        "2. %s builds a decision (%s) and writes nothing down -- "
                        "the trail would miss it" % (label, construction))

    # ---- I3: the prompter writes the ask AND the verdict --------------
    checked += 1
    if "new PermissionResult.Ask(" not in prompter:
        problems.append(
            "3. the prompter never records the ASK -- 'a human was asked' could "
            "only be inferred from the absence of a row")
    if "PermissionAuditLog.ACTOR_USER" not in prompter:
        problems.append(
            "3. the prompter never credits the human (ACTOR_USER) -- the "
            "trail cannot tell a person from the risk policy")
    if "PermissionAuditLog.ACTOR_SYSTEM" not in prompter:
        problems.append(
            "3. the prompter never credits the system (ACTOR_SYSTEM) -- an "
            "auto-approval would be filed as somebody's decision")
    chosen_actor = False
    for m in ACTOR_ARG_RE.finditer(prompter):
        args = m.group(1)
        if ("PermissionAuditLog.ACTOR_USER" in args
                and "PermissionAuditLog.ACTOR_SYSTEM" in args):
            chosen_actor = True
            break
    if not chosen_actor:
        problems.append(
            "3. no audit call in the prompter CHOOSES its actor -- a timeout is "
            "not a user's decision, and a constant actor files it as one")

    # ---- I4: every Decision value has a production producer -----------
    checked += 1
    m = ENUM_RE.search(audit)
    if not m:
        problems.append("4. could not read the Decision enum out of PermissionAuditLog.java")
    else:
        values = [v.strip() for v in m.group(1).split(",") if v.strip()]
        mapping = dict((dec, variant) for variant, dec in DECISION_MAP_RE.findall(audit))
        producers = production_sources(root)
        if not producers:
            problems.append("4. NOT MEASURED: no src/main java file was found under aethercode/")
        for value in values:
            variant = mapping.get(value)
            if variant is None:
                problems.append(
                    "4. the decision `%s` has no PermissionResult mapping -- the "
                    "enum advertises a decision nothing can produce" % value)
                continue
            needle = "new PermissionResult.%s(" % variant
            needle2 = "PermissionResult.%s.of(" % variant
            sites = [rel for rel, text in producers
                     if rel != AUDIT_REL and (needle in text or needle2 in text)]
            if not sites:
                problems.append(
                    "4. the decision `%s` has NO production producer -- the enum "
                    "advertises it, nothing emits it" % value)

    # ---- I5: the trail file is owner read/write only ------------------
    checked += 1
    persist = method_body(audit, "private void persist(Entry e)")
    if not persist:
        problems.append("5. could not locate PermissionAuditLog.persist")
    elif "SecureFilePermissions.applyOwnerReadWriteOnly(" not in persist:
        problems.append(
            "5. the trail file is not owner read/write only -- it carries the "
            "tool inputs (commands, paths)")

    # ---- I6: one bad line does not cost the whole trail ---------------
    checked += 1
    load = method_body(audit, "private void load()")
    if not load:
        problems.append("6. could not locate PermissionAuditLog.load")
    else:
        if "Files.move(" in load or ".bak" in load:
            problems.append(
                "6. the load path quarantines the whole file -- one truncated "
                "line (a crash mid-write) would cost the entire history")
        if "catch" not in load:
            problems.append(
                "6. the load path has no per-line catch -- one malformed line "
                "would abort the whole replay")

    # ---- I7: the gate sees something ----------------------------------
    checked += 1
    for rel, code in src.items():
        if len(code.strip()) < 200:
            problems.append("%s looks empty -- the search scope is wrong" % rel)

    return checked, problems


# ------------------------------------------------------------------ reverse
REVERSE_MUTATIONS = [
    ("1. the policy stops writing the deny decision",
     POLICY_REL,
     "                auditDecision(tool, deny, msg, input);\n",
     ""),
    ("2. the matrix policy stops writing its deny",
     MATRIX_REL,
     "            auditDecision(tool, deny, msg, input);\n",
     ""),
    ("3. the prompter stops recording the ask",
     PROMPTER_REL,
     "        audit(tool, input, new PermissionResult.Ask(question),\n"
     "                PermissionAuditLog.ACTOR_SYSTEM, question, null, riskLevel);\n",
     ""),
    ("4. the prompter credits the human for every verdict",
     PROMPTER_REL,
     "                    audit(tool, input, deny,\n"
     "                            answeredByUser.get()\n"
     "                                    ? PermissionAuditLog.ACTOR_USER\n"
     "                                    : PermissionAuditLog.ACTOR_SYSTEM,\n"
     "                            auditReason, decision.rememberedScope(), riskLevel);\n",
     "                    audit(tool, input, deny,\n"
     "                            PermissionAuditLog.ACTOR_USER,\n"
     "                            auditReason, decision.rememberedScope(), riskLevel);\n"),
    ("5. the CLI stops enabling the trail",
     MAIN_REL,
     "            org.aethercode.permission.PermissionAuditLog audit =\n"
     "                    org.aethercode.permission.PermissionAuditLog.enable(MemoryWiring.memoryBase());\n",
     ""),
    ("6. the policy stops reading the process-wide trail",
     POLICY_REL,
     "        PermissionAuditLog log = PermissionAuditLog.current();\n",
     "        PermissionAuditLog log = null;\n"),
    ("7. the trail file loses its 0600",
     AUDIT_REL,
     "            SecureFilePermissions.applyOwnerReadWriteOnly(file);\n",
     ""),
    ("8. the load path quarantines the whole file again",
     AUDIT_REL,
     "            } catch (Exception ex) {\n                skipped++;\n            }\n",
     "            } catch (Exception ex) {\n                skipped++;\n"
     "                Files.move(file, file.resolveSibling(file.getFileName() + \".bak\"));\n"
     "            }\n"),
    ("9. the ASK decision loses its producer",
     PROMPTER_REL,
     "        audit(tool, input, new PermissionResult.Ask(question),\n"
     "                PermissionAuditLog.ACTOR_SYSTEM, question, null, riskLevel);\n",
     "        audit(tool, input, new PermissionResult.Allow(input),\n"
     "                PermissionAuditLog.ACTOR_SYSTEM, question, null, riskLevel);\n"),
    ("10. the reason wording changes (MUST STAY GREEN)",
     POLICY_REL,
     '            auditDecision(tool, allow, "no prompter installed: auto-allow", input);',
     '            auditDecision(tool, allow, "nobody to ask: allowed", input);'),
]


def run_reverse(root):
    print("reverse checks: each mutation must turn the gate RED, except the "
          "one marked MUST STAY GREEN")
    print()
    missed = []
    with tempfile.TemporaryDirectory(prefix="permission-audit-rev-") as tmp:
        base = Path(tmp) / "tree"
        for rel in SOURCES:
            src = root / rel
            dst = base / rel
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(src, dst)

        for label, rel, old, new in REVERSE_MUTATIONS:
            path = base / rel
            text = path.read_text(encoding="utf-8")
            if old not in text:
                print("  X SETUP BROKEN: %s -- the mutation anchor is not in "
                      "the file" % label)
                missed.append(label)
                continue
            path.write_text(text.replace(old, new, 1), encoding="utf-8")
            _checked, problems = run_checks(base)
            must_stay_green = "MUST STAY GREEN" in label
            if must_stay_green:
                if problems:
                    print("  X %-52s -> turned RED (it must stay GREEN): %s"
                          % (label, problems[0][:90]))
                    missed.append(label)
                else:
                    print("  OK %-52s -> stayed GREEN (as it must)" % label)
            elif problems:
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
    print("OK: every mutation was caught (%d reverse check(s))"
          % len(REVERSE_MUTATIONS))
    return 0


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=None, help="path to the repository root")
    ap.add_argument("--reverse", action="store_true",
                    help="mutate a copy of the tree and assert each invariant "
                         "is caught")
    args = ap.parse_args()
    root = Path(args.root) if args.root else _DEFAULT_ROOT

    if args.reverse:
        return run_reverse(root)

    print("root: %s" % root)
    print()
    checked, problems = run_checks(root)
    if checked == 0:
        for p in problems:
            print("  X " + p)
        return 2
    for p in problems:
        print("  X " + p)
    print()
    print("checked %d invariant(s)" % checked)
    if problems:
        print("BROKEN: %d problem(s)" % len(problems))
        return 1
    print("OK: every permission decision is written down, the trail is one "
          "file, and every decision value has a producer.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
