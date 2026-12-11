#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""THE DAEMON PATH HAS A PLAN REVIEW (R493)

THE DEFECT THIS GATE WAS WRITTEN FOR
====================================

The product had a plan approval on ONE of its two paths.  The ACP (IDE
plugin) asked the user to review the plan before the work started, and a
rejection told the model "the user rejected the plan, ask them how to
change it and write a new one".  The daemon path -- the one the TUI and
the desktop talk to -- had nothing of the kind: a todo_write call was an
ordinary tool call, so the user was asked "may this tool run" about a
plan they could not see, and a rejection said nothing about what the
model should do next.

=> This gate measures the WIRING, not the feature:

  1. the plan review has ONE owner (the sentence both paths quote lives
     in exactly one place);
  2. the TOOL says whether it proposes a plan (the permission layer must
     not know the plan tool's name);
  3. the policy asks the PLAN's question for a plan proposal;
  4. the policy does not ask again for the plan the session already
     holds (the model rewrites the whole list on every call);
  5. the prompter publishes the PLAN's answers, and the consent matrix
     for everything else;
  6. the rejection the model reads is the plan's rejection;
  7. there is a READER -- a surface draws the plan.

WHY THE COMMENTS ARE STRIPPED
  A comment that says "this is the plan's question" is not evidence that
  it is.  The gate reads the CODE; the words stay the human's.

THREE STATES, NOT TWO (house rule)
  ``0`` OK            -- every invariant holds.
  ``1`` BROKEN        -- an invariant does not hold.
  ``2`` NOT MEASURED  -- the sources could not be read.  **That is not a
                        pass.**

Usage:
    python -B scripts/check-plan-review.py [--root <repo>]
    python -B scripts/check-plan-review.py --reverse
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

try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
except Exception:
    pass

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

CORE = "aethercode/aethercode-core/src/main/java/org/aethercode/core/"
PLAN_REL = CORE + "plan/PlanReview.java"
TOOL_REL = CORE + "tool/Tool.java"
PERM = "aethercode/aethercode-permission/src/main/java/org/aethercode/permission/"
POLICY_REL = PERM + "ProjectPermissionPolicy.java"
PLAN_OPTS_REL = PERM + "prompt/PlanOptionMatrix.java"
PROTOCOL = "aethercode/aethercode-protocol/src/main/java/org/aethercode/protocol/"
PROMPTER_REL = PROTOCOL + "permissions/JsonRpcPermissionPrompter.java"
ACP_REL = "aethercode/aethercode-acp/src/main/java/org/aethercode/acp/AgentServerACP.java"
TODO_REL = ("aethercode/aethercode-tools/src/main/java/org/aethercode/tools/task/"
            "TodoWriteTool.java")
BANNER_REL = "aethercode-desktop/src/components/PermissionPromptBanner.tsx"

JAVA_SOURCES = (
    PLAN_REL,
    TOOL_REL,
    POLICY_REL,
    PLAN_OPTS_REL,
    PROMPTER_REL,
    ACP_REL,
    TODO_REL,
)
TS_SOURCES = (BANNER_REL,)

# ★ THE SENTENCE THE MODEL READS ★ the rejection's first words.  It must
# be spelled in exactly ONE file: the owner.  A second copy is a second
# thing that can drift, and the model reads one of them while a human
# reads the other.
REJECTION_MARK = "The user rejected the plan"


# ------------------------------------------------------------------ reading
def strip_comments(src, lang="java"):
    """The CODE, without the comments.  String and char literals survive."""
    out = []
    i = 0
    n = len(src)
    while i < n:
        c = src[i]
        if lang == "java" and src.startswith('"""', i):
            j = src.find('"""', i + 3)
            j = n if j < 0 else j + 3
            out.append(src[i:j])
            i = j
            continue
        if c in "\"'`":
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


def read_sources(root):
    """{relative posix path: code-without-comments}, or None when a file is
    missing."""
    out = {}
    for rel in JAVA_SOURCES:
        p = root / rel
        if not p.is_file():
            return None
        try:
            out[rel] = strip_comments(p.read_text(encoding="utf-8"), "java")
        except OSError:
            return None
    for rel in TS_SOURCES:
        p = root / rel
        if not p.is_file():
            return None
        try:
            out[rel] = strip_comments(p.read_text(encoding="utf-8"), "ts")
        except OSError:
            return None
    return out


# ------------------------------------------------------------------ checks
def run_checks(root):
    problems = []
    checked = 0

    src = read_sources(root)
    if src is None:
        return 0, ["NOT MEASURED: cannot read the plan review's sources"]

    plan = src[PLAN_REL]
    tool = src[TOOL_REL]
    policy = src[POLICY_REL]
    plan_opts = src[PLAN_OPTS_REL]
    prompter = src[PROMPTER_REL]
    acp = src[ACP_REL]
    todo = src[TODO_REL]
    banner = src[BANNER_REL]

    # ---- I1: the plan review has ONE owner ----------------------------
    checked += 1
    for needle in ("public static final String TITLE",
                   "public static String question(",
                   "public static String rejectionMessage(",
                   "public static String shape(",
                   "public static boolean samePlan("):
        if needle not in plan:
            problems.append(
                "1. the plan owner has no `%s` -- the review's question, its "
                "rejection and its identity have to live in one place" % needle)
    spelled = [rel for rel, code in src.items() if REJECTION_MARK in code]
    if sorted(spelled) != [PLAN_REL]:
        problems.append(
            "1. the sentence the model reads on a rejection is spelled in %s "
            "-- it must be spelled in exactly one file (the owner): %s"
            % (sorted(spelled) or "no file", PLAN_REL))

    # ---- I2: the TOOL says whether it proposes a plan ------------------
    checked += 1
    if "default boolean isPlanProposal(Map<String, Object> input) { return false; }" not in tool:
        problems.append(
            "2. the Tool interface has no `isPlanProposal` default -- the "
            "permission layer must not have to know the plan tool's name")
    if "isPlanProposal" not in todo:
        problems.append(
            "2. the plan tool does not say it proposes a plan -- nothing "
            "would ever be reviewed")
    elif "proposesPlan(input)" not in todo:
        problems.append(
            "2. the plan tool's answer is not the predicate -- the rule "
            "'a non-empty todo list is a plan' has to be one place")

    # ---- I3: the policy asks the PLAN's question -----------------------
    checked += 1
    if "tool.isPlanProposal(input)" not in policy:
        problems.append(
            "3. the policy does not recognise a plan proposal -- the daemon "
            "path still has no plan review")
    if "PlanReview.question(" not in policy:
        problems.append(
            "3. the policy does not ask the plan's question -- the user is "
            "asked whether the tool may run, not whether the plan is right")

    # ---- I4: the same plan is not asked again --------------------------
    checked += 1
    if "PlanReview.samePlan(" not in policy:
        problems.append(
            "4. the policy does not compare with the plan the session holds "
            "-- the model rewrites the list on every call, so the review "
            "would become noise")
    if "todoList()" not in policy:
        problems.append(
            "4. the policy does not read the session's own list -- there is "
            "nothing to compare the proposal with")

    # ---- I5: the prompter publishes the PLAN's answers -----------------
    checked += 1
    if "PlanOptionMatrix.build()" not in prompter:
        problems.append(
            "5. the prompter does not publish the plan's answers -- a plan "
            "review would offer the ten tool-rule answers")
    if "ConsentOptionMatrix.build(" not in prompter:
        problems.append(
            "5. the prompter no longer publishes the consent matrix -- every "
            "other call would lose its answers")
    if "public static List<ConsentOption> build()" not in plan_opts:
        problems.append(
            "5. the plan's answers have no owner -- the daemon publishes "
            "them, so they cannot live in a renderer")

    # ---- I6: the rejection the model reads is the plan's ---------------
    checked += 1
    if "PlanReview.rejectionMessage(" not in prompter:
        problems.append(
            "6. the daemon does not send the plan's rejection -- the model "
            "gets a refusal with no next step")
    if "PlanReview.rejectionMessage(" not in acp:
        problems.append(
            "6. the ACP path does not quote the same owner -- the two paths "
            "would tell the model different things")

    # ---- I7: there is a READER ----------------------------------------
    checked += 1
    if not re.search(r"planItems\(p\.input\)", banner):
        problems.append(
            "7. no surface reads the plan out of the ask -- the user is "
            "asked to approve something they cannot see")
    if not re.search(r"plan\.length\s*>\s*0", banner):
        problems.append(
            "7. the surface does not DRAW the plan -- reading it and "
            "showing it are two different things")
    if "todos" not in banner:
        problems.append(
            "7. the surface does not read the plan's items -- the ask's "
            "input is where the daemon puts them")

    # ---- I8: the gate sees something ----------------------------------
    checked += 1
    for rel, code in src.items():
        if len(code.strip()) < 200:
            problems.append("%s looks empty -- the search scope is wrong" % rel)

    return checked, problems


# ------------------------------------------------------------------ reverse
REVERSE_MUTATIONS = [
    ("1. the policy asks the ordinary question again",
     POLICY_REL,
     "            return prompter.ask(tool, input, PlanReview.question(tool.name(), input), categorization);\n",
     "            return prompter.ask(tool, input, question, categorization);\n"),
    ("2. the policy stops comparing with the session's plan",
     POLICY_REL,
     "            if (PlanReview.samePlan(proposed, current)) {\n",
     "            if (false) {\n"),
    ("3. the prompter publishes the consent matrix for a plan",
     PROMPTER_REL,
     "                ? PlanOptionMatrix.build()\n",
     "                ? ConsentOptionMatrix.build(cat, projectId)\n"),
    ("4. the rejection the model reads is the ordinary one",
     PROMPTER_REL,
     "                        String message = PlanReview.rejectionMessage(tool.name(), comment);\n",
     "                        String message = reason;\n"),
    ("5. the ACP path keeps its own copy of the sentence",
     ACP_REL,
     "                                org.aethercode.core.plan.PlanReview.rejectionMessage(toolName, null));\n",
     "                                \"The user rejected the plan.\");\n"),
    ("6. the plan tool stops saying it proposes a plan",
     TODO_REL,
     "            @Override public boolean isPlanProposal(Map<String, Object> input) {\n"
     "                return proposesPlan(input);\n"
     "            }\n",
     ""),
    ("7. every tool claims to propose a plan",
     TOOL_REL,
     "    default boolean isPlanProposal(Map<String, Object> input) { return false; }\n",
     "    default boolean isPlanProposal(Map<String, Object> input) { return true; }\n"),
    ("8. the surface stops drawing the plan",
     BANNER_REL,
     "  const plan = planItems(p.input);\n",
     "  const plan = [];\n"),
    ("9. the wording of the title changes (MUST STAY GREEN -- the words "
     "are the owner's)",
     PLAN_REL,
     '    public static final String TITLE = "Review Plan";\n',
     '    public static final String TITLE = "Plan Review";\n'),
]


def run_reverse(root):
    print("reverse checks: each mutation must turn the gate RED, except the "
          "one marked MUST STAY GREEN")
    print()
    missed = []
    with tempfile.TemporaryDirectory(prefix="plan-review-rev-") as tmp:
        base = Path(tmp) / "tree"
        for rel in JAVA_SOURCES + TS_SOURCES:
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
                    print("  X %-56s -> turned RED (it must stay GREEN): %s"
                          % (label, problems[0][:90]))
                    missed.append(label)
                else:
                    print("  OK %-56s -> stayed GREEN (as it must)" % label)
            elif problems:
                print("  OK %-56s -> %d problem(s): %s"
                      % (label, len(problems), problems[0][:90]))
            else:
                print("  X %-56s -> NOT CAUGHT (the mutation survived)" % label)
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
    root = root.resolve()

    print("root: %s" % root)
    print()
    if args.reverse:
        return run_reverse(root)

    checked, problems = run_checks(root)
    if checked == 0:
        print("NOT MEASURED")
        return 2
    for p in problems:
        print("  X %s" % p)
    if problems:
        print()
        print("BROKEN: %d problem(s) out of %d invariant(s)" % (len(problems), checked))
        return 1
    print("checked %d invariant(s)" % checked)
    print("OK: the daemon path has a plan review -- one owner, the tool says "
          "it, the policy asks it, the rejection tells the model what to do, "
          "and a surface draws it.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
