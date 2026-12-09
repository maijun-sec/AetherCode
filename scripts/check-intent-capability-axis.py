#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""★ THE DELIVERABLE'S FORM IS A SECOND SIGNAL, AND IT STAYS A SECOND ONE ★ (R485)

THE DEFECT THIS GATE WAS WRITTEN FOR
====================================

The gap register's row 12 said the capability axis's escape hatch demands
that the user spell out WHERE the result goes: ``IntentClassifier``'s
``PERSIST_MARKERS`` held 27 markers and every one of them was a
LANDING-POINT word ("save to", "写入", "落盘").  So "帮我写一份 X 的设计稿"
("write me a design doc for X") named no destination, fell through to
``Kind.UNCERTAIN``, and the read-only ``navigator`` profile was chosen
=> the write tool was pruned and the user got the document in the chat
instead of on disk.

=> The fix is a SECOND signal, not a bigger table:  the landing point
answers "WHERE does the result go?", the deliverable's FORM answers "WHAT
is the result?".  Two questions, two tables, side by side.

★ WHAT THIS GATE MEASURES ★

  1. the deliverable table EXISTS, and it is its own table (not a second
     copy of the landing-point one);
  2. the two tables do NOT OVERLAP — merging them is exactly what the
     register forbade;
  3. the capability rule requires BOTH halves (the artefact AND the
     production verb) — the noun alone would grant the write channel to
     "帮我解释一下设计稿的结构";
  4. the rule keeps the question mirror;
  5. the chat-sized artefact stays OUT of the table — R411 measured that
     a poem needs no file;
  6. the deliverable markers do NOT leak into the DOMAIN axis (the
     capability axis is additive; it must not re-classify);
  7. the production-verb table is not empty — an empty one makes the
     whole signal dead code;
  8. the gate sees something.

★ WHY THE SOURCE ★ the Java module's tests are not in the gate manifest,
so an invariant only they know about is an invariant the fast gates cannot
see.  ★ AND WHY THE COMMENTS ARE STRIPPED ★ a comment that says "the
deliverable grants the write channel" is not evidence that it does.

★ WHY EVERY REVERSE CHECK CARRIES THE SENTENCE IT MUST PRODUCE ★ (R484's
Lesson 1846) a mutation that is caught by an UNRELATED rule proves
nothing about the rule it names => each mutation names the sentence its
own rule must print.

THREE STATES, NOT TWO (house rule)
  ``0`` OK            -- every invariant holds.
  ``1`` BROKEN        -- an invariant does not hold.
  ``2`` NOT MEASURED  -- the sources could not be read.  **That is not a
                        pass.**

Usage:
    python -B scripts/check-intent-capability-axis.py [--root <repo>]
    python -B scripts/check-intent-capability-axis.py --reverse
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

CLASSIFIER_REL = ("aethercode/aethercode-core/src/main/java/org/"
                  "aethercode/core/intent/IntentClassifier.java")

# the two tables the register asks for
PERSIST = "PERSIST_MARKERS"
DELIVERABLES = "DELIVERABLE_ARTIFACTS"
DELIVERABLE_VERBS = "DELIVERABLE_VERBS"

# R411's measured case: the poem IS the answer, so it is not a deliverable.
CHAT_SIZED = ("诗", "poem", "打油诗")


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
    """The body of a method, located by its DECLARATION."""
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


def field_entries(text, name):
    """the literal entries of a ``List.of(...)`` field, or None."""
    m = re.search(r"List<String>\s+%s\s*=\s*List\.of\(" % name, text)
    if not m:
        return None
    depth = 0
    j = m.end() - 1
    k = j
    while k < len(text):
        if text[k] == "(":
            depth += 1
        elif text[k] == ")":
            depth -= 1
            if depth == 0:
                break
        k += 1
    region = text[j:k]
    return re.findall(r'"((?:[^"\\]|\\.)*)"', region)


# ------------------------------------------------------------------ checks
def run_checks(root):
    problems = []
    checked = 0

    path = root / CLASSIFIER_REL
    try:
        raw = path.read_text(encoding="utf-8")
    except OSError as exc:
        return 0, ["NOT MEASURED: cannot read %s: %s" % (CLASSIFIER_REL, exc)]
    code = strip_java_comments(raw)

    persist = field_entries(code, PERSIST)
    deliverables = field_entries(code, DELIVERABLES)

    # ---- 1. the deliverable table exists, and it is its own table -------
    checked += 1
    if deliverables is None:
        problems.append(
            "1. there is no `%s` table -- the deliverable's FORM is still "
            "read out of the landing-point table" % DELIVERABLES)
    elif not deliverables:
        problems.append(
            "1. the `%s` table is EMPTY -- a table with no words is not a "
            "signal" % DELIVERABLES)
    elif len(deliverables) < 10:
        problems.append(
            "1. the `%s` table holds %d words -- a table that thin cannot "
            "carry a form" % (DELIVERABLES, len(deliverables)))
    else:
        pass

    # ---- 2. the two tables do NOT overlap ------------------------------
    if deliverables is not None and persist is not None:
        checked += 1
        shared = sorted(set(deliverables) & set(persist))
        if shared:
            problems.append(
                "2. the deliverable table and the landing-point table share "
                "%s -- the register said they must be TWO signals, not one "
                "table" % shared[:5])

    # ---- 3. the rule needs BOTH halves ---------------------------------
    # ★ R487: THE CONDITION, NOT THE BODY ★ R487 made the capability axis
    # name its signal, so the body now mentions the production-verb table
    # a second time (inside the reason it publishes).  ⇒ A rule that
    # measures "the body mentions both tables" would keep passing after
    # the CONDITION had lost its second half -- and the mutation below
    # (the rule stops asking for the production verb) survived it.
    # ⇒ The rule is now measured on the CONDITION: the deliverable rule
    # must ASK for both halves.
    capability = method_body(code, "private static Capability capabilityVerdict(")
    domain = method_body(code, "private static Intent classifyInternal(")
    if not capability:
        problems.append(
            "3. NOT MEASURED: `capabilityVerdict` could not be located "
            "-- the judgement would be vacuous")
    elif DELIVERABLES not in capability:
        problems.append(
            "3. the capability axis never consults the deliverable table -- "
            "the form grants nothing")
    else:
        checked += 1
        cond = rule_condition(capability)
        if cond is None:
            problems.append(
                "3. NOT MEASURED: the deliverable rule's condition could not "
                "be located -- the judgement would be vacuous")
        elif DELIVERABLE_VERBS not in cond:
            problems.append(
                "3. the capability rule consults the deliverable table but "
                "not the production verbs -- \"帮我解释一下设计稿的结构\" would "
                "be read as a request to write one")

    # ---- 4. the question mirror ----------------------------------------
    if capability:
        checked += 1
        rule = rule_body(capability)
        if rule is None:
            problems.append(
                "4. NOT MEASURED: the deliverable rule could not be located "
                "inside the capability axis")
        elif "!question" not in rule or "requestHint" not in rule:
            problems.append(
                "4. the deliverable rule does not keep the question mirror "
                "-- a question must not reach the write channel on its own")

    # ---- 5. the chat-sized artefact stays OUT --------------------------
    if deliverables is not None:
        checked += 1
        intruders = sorted(w for w in CHAT_SIZED if w in deliverables)
        if intruders:
            problems.append(
                "5. the deliverable table holds %s -- R411 measured that a "
                "poem IS the answer, so it needs no file" % intruders)

    # ---- 6. the DOMAIN axis did not move --------------------------------
    if domain:
        checked += 1
        leaked = [n for n in (DELIVERABLES, DELIVERABLE_VERBS) if n in domain]
        if leaked:
            problems.append(
                "6. the domain axis (`classifyInternal`) reads %s -- the "
                "capability axis is ADDITIVE; it must not re-classify"
                % leaked)

    # ---- 7. the production-verb table is not empty ----------------------
    checked += 1
    if re.search(r"List<String>\s+%s\s*=\s*deliverableVerbs\(\)" % DELIVERABLE_VERBS,
                 code) is None:
        if re.search(r"List<String>\s+%s\s*=" % DELIVERABLE_VERBS, code) is None:
            problems.append(
                "7. there is no `%s` table -- the production verb is not a "
                "signal of its own" % DELIVERABLE_VERBS)
        else:
            problems.append(
                "7. the `%s` table is not built by `deliverableVerbs()` -- the "
                "gate cannot see what is in it" % DELIVERABLE_VERBS)
    elif "deliverableVerbs()" not in code:
        problems.append(
            "7. the `%s` table claims a builder that does not exist"
            % DELIVERABLE_VERBS)

    # ---- 8. the gate sees something ------------------------------------
    checked += 1
    if len(code.strip()) < 2000:
        problems.append(
            "8. the classifier looks empty -- the search scope is wrong")

    return checked, problems


def rule_condition(capability):
    """the CONDITION of the ``if`` that consults the deliverable table.

    ★ WHY NOT "the last if before the table" ★ the capability axis has
    four rules, and the one BEFORE the deliverable rule is a different
    rule -- so "the last ``if`` before the table" reads the wrong
    condition.  ⇒ The condition is the one that MENTIONS the table.
    """
    for m in re.finditer(r"\bif\s*\(", capability):
        k = m.end() - 1
        depth = 0
        j = k
        while j < len(capability):
            if capability[j] == "(":
                depth += 1
            elif capability[j] == ")":
                depth -= 1
                if depth == 0:
                    break
            j += 1
        cond = capability[k + 1:j]
        if DELIVERABLES in cond:
            return cond
    return None


def rule_body(capability):
    """the ``if`` block that consults the deliverable table."""
    i = capability.find(DELIVERABLES)
    if i < 0:
        return None
    j = capability.rfind("if", 0, i)
    if j < 0:
        return None
    k = capability.find("{", i)
    if k < 0:
        return None
    depth = 0
    m = k
    while m < len(capability):
        if capability[m] == "{":
            depth += 1
        elif capability[m] == "}":
            depth -= 1
            if depth == 0:
                break
        m += 1
    return capability[j:m + 1]


# ------------------------------------------------------------------ reverse
REVERSE_MUTATIONS = [
    ("1. the deliverable table is gutted",
     'private static final List<String> DELIVERABLE_ARTIFACTS = List.of(\n'
     '            // Chinese — the file-shaped artefacts\n'
     '            "设计稿", "设计文档", "需求文档", "接口文档", "架构文档", "文档",\n'
     '            "报告", "方案", "说明书", "手册", "笔记", "清单", "大纲", "提纲",\n'
     '            "白皮书", "幻灯片", "讲稿", "会议纪要", "计划", "路线图",\n'
     '            // English\n'
     '            "readme", "doc", "spec", "proposal", "checklist", "notes", "guide",\n'
     '            "tutorial", "changelog", "adr", "rfc", "roadmap", "report", "plan",\n'
     '            "manual", "slides", "deck", "memo");',
     'private static final List<String> DELIVERABLE_ARTIFACTS = List.of("文档");',
     "table holds"),
    ("2. the two tables are merged",
     '            "保存到", "存到", "存进", "存成", "存为", "另存",\n',
     '            "保存到", "存到", "存进", "存成", "存为", "另存", "文档",\n',
     "share"),
    ("3. the rule stops asking for the production verb",
     '        if (firstHit(lower, DELIVERABLE_ARTIFACTS) != null\n'
     '                && firstHit(lower, DELIVERABLE_VERBS) != null\n',
     '        if (firstHit(lower, DELIVERABLE_ARTIFACTS) != null\n',
     "not the production verbs"),
    ("4. the question mirror is dropped",
     '                && firstHit(lower, DELIVERABLE_VERBS) != null\n'
     '                && (!question || requestHint)) {\n',
     '                && firstHit(lower, DELIVERABLE_VERBS) != null\n'
     '                && true) {\n',
     "question mirror"),
    ("5. the chat-sized artefact joins the table",
     '            "白皮书", "幻灯片", "讲稿", "会议纪要", "计划", "路线图",\n',
     '            "白皮书", "幻灯片", "讲稿", "会议纪要", "计划", "路线图", "诗",\n',
     "poem IS the answer"),
    ("6. the domain axis starts reading the deliverable table",
     '        // 8. Not a question: an explicit implementation verb means code\n',
     '        String deliverableHit = firstHit(lower, DELIVERABLE_ARTIFACTS);\n'
     '        // 8. Not a question: an explicit implementation verb means code\n',
     "capability axis is ADDITIVE"),
    ("7. the production-verb table is emptied",
     '    private static final List<String> DELIVERABLE_VERBS = deliverableVerbs();\n',
     '    private static final List<String> DELIVERABLE_VERBS = List.of();\n',
     "not built by `deliverableVerbs()`"),
    ("8. the wording of a comment changes (MUST STAY GREEN)",
     '     * <p>★ WHY THEY MUST NOT BE ONE TABLE ★ a landing point says nothing\n',
     '     * <p>★ WHY THEY MUST NOT BE ONE TABLE ★ a landing point says nothing\n'
     '     * at all about the artefact.\n',
     ""),
]


def run_reverse(root):
    print("reverse checks: each mutation must turn the gate RED, except the "
          "one marked MUST STAY GREEN")
    print()
    missed = []
    with tempfile.TemporaryDirectory(prefix="intent-axis-rev-") as tmp:
        base = Path(tmp) / "tree"
        src = root / CLASSIFIER_REL
        dst = base / CLASSIFIER_REL
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(src, dst)

        for label, old, new, needle in REVERSE_MUTATIONS:
            path = base / CLASSIFIER_REL
            text = path.read_text(encoding="utf-8")
            if old not in text:
                print("  X SETUP BROKEN: %s -- the mutation anchor is not in "
                      "the file" % label)
                missed.append(label)
                continue
            # ★ EVERY occurrence is mutated ★ an anchor that appears twice
            # and is changed once leaves the other copy alive.
            path.write_bytes(text.replace(old, new).encode("utf-8"))
            _checked, problems = run_checks(base)
            must_stay_green = "MUST STAY GREEN" in label
            if must_stay_green:
                if problems:
                    print("  X %-56s -> turned RED (it must stay GREEN): %s"
                          % (label, problems[0][:90]))
                    missed.append(label)
                else:
                    print("  OK %-56s -> stayed GREEN (as it must)" % label)
            elif not problems:
                print("  X %-56s -> NOT CAUGHT (the mutation survived)" % label)
                missed.append(label)
            elif not any(needle in p for p in problems):
                print("  X %-56s -> caught, but NOT by the rule it targets: %s"
                      % (label, problems[0][:90]))
                missed.append(label)
            else:
                print("  OK %-56s -> %d problem(s): %s"
                      % (label, len(problems), problems[0][:90]))
            path.write_bytes(text.encode("utf-8"))

    print()
    if missed:
        print("REVERSE BROKEN: %d mutation(s) survived" % len(missed))
        return 1
    print("OK: every mutation was caught (%d reverse check(s))"
          % len(REVERSE_MUTATIONS))
    return 0


def self_check():
    """The gauge must measure something before it is allowed to pass."""
    probes = [
        ("field_entries finds a literal list",
         field_entries('List<String> X = List.of("a", "b");', "X") == ["a", "b"]),
        ("field_entries returns None for a missing field",
         field_entries('List<String> X = List.of("a");', "Y") is None),
        ("the chat-sized words are the ones R411 measured",
         "诗" in CHAT_SIZED and "poem" in CHAT_SIZED),
    ]
    ok = True
    for name, got in probes:
        print("  self-check: %-46s %s" % (name, "OK" if got else "FAILED"))
        if not got:
            ok = False
    return ok


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=None)
    ap.add_argument("--reverse", action="store_true")
    args = ap.parse_args()
    root = Path(args.root) if args.root else _DEFAULT_ROOT

    if args.reverse:
        return run_reverse(root)

    print("root: %s" % root)
    print()
    print("=== self-check ===")
    if not self_check():
        print("BROKEN: the gauge cannot read what it is supposed to check")
        return 1
    print()
    checked, problems = run_checks(root)
    for p in problems:
        print("  X " + p)
    print()
    if not checked:
        for p in problems:
            print("X %s" % p)
        return 2
    print("checked %d invariant(s)" % checked)
    if problems:
        print("BROKEN: %d problem(s)" % len(problems))
        return 1
    print("OK: the deliverable's form is a second signal, and it stays one "
          "(%d invariant(s))" % checked)
    return 0


if __name__ == "__main__":
    sys.exit(main())
