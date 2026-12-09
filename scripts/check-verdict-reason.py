#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""★ THE PUBLISHED REASON NAMES EVERY AXIS THAT SPOKE ★ (R487)

THE DEFECT THIS GATE WAS WRITTEN FOR
====================================

The gap register's row 143 said the verdict's REASON names only the
DOMAIN axis: ``IntentClassifier.classify`` filled ``Intent.reason`` with
``base.reason()``, and the CAPABILITY axis contributed a bare boolean.
So a turn that got the write channel THROUGH the capability axis
("help me write a design doc for X") published the domain's reason --
**"no intent signal"** -- while the very same turn held the write tools,
and both the reason and the posture were on the wire (``getState`` and
the ``run_start`` frame).

=> The sentence and the structure said different things, which is the
R413 family again -- only this time the text that lied was the verdict's
own reason.

=> The fix: the capability axis now answers with a VALUE (the boolean
AND the signal that produced it), and the published reason JOINS the two
axes.  One field, one owner, one shape -- but a clause may now name the
axis it came from.

★ WHAT THIS GATE MEASURES ★

  1. the capability axis answers with a VALUE (a type that carries a
     grant AND a reason), not a boolean;
  2. the grants are not SILENT -- exactly one of them may be (the one
     for the kinds that already mean "change"), and it must be that one;
  3. the published reason JOINS the two axes -- one return expression
     carries the domain's reason AND the capability clause;
  4. the "no signal" clause is NOT kept next to a grant -- it is
     dropped, because "no intent signal" contradicts a write channel in
     the same breath;
  5. the boolean the verdict carries comes from the capability verdict
     (one call, one owner) -- not from a second decision;
  6. the DOMAIN axis did not move -- it must not read the capability
     verdict (the capability axis is additive);
  7. the composition happens in ONE place -- a second "capability: "
     would be a second copy of the truth;
  8. the gate sees something.

★ WHY THE SOURCE ★ the Java module's tests are not in the gate manifest,
so an invariant only they know about is an invariant the fast gates
cannot see.  ★ AND WHY THE COMMENTS ARE STRIPPED ★ a comment that says
"the capability axis names its signal" is not evidence that it does.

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
    python -B scripts/check-verdict-reason.py [--root <repo>]
    python -B scripts/check-verdict-reason.py --reverse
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

# the capability axis and the composition
CAPABILITY_SIG = "private static Capability capabilityVerdict("
COMPOSE_SIG = "private static String publishedReason("
CLASSIFY_SIG = "public static Intent classify("
DOMAIN_SIG = "private static Intent classifyInternal("

# the two halves of the published reason
CAPABILITY_CLAUSE = '"capability: "'
NO_SIGNAL_CONST = "NO_SIGNAL"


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


def return_expressions(body):
    """the expressions of the method's `return` statements.

    ★ THE SCANNER SKIPS THE STRING LITERALS ★ a `;` INSIDE a string
    ("; ") is not the end of the statement — a plain regex stops there
    and reports a truncated expression, which reads as "the join is
    missing" when the join is right there.
    """
    out = []
    i = 0
    n = len(body)
    while i < n:
        c = body[i]
        if c == '"' or c == "'":
            i = skip_literal(body, i)
            continue
        if (body.startswith("return", i)
                and (i == 0 or not (body[i - 1].isalnum() or body[i - 1] == "_"))):
            j = i + len("return")
            while j < n and body[j] != ";":
                if body[j] == '"' or body[j] == "'":
                    j = skip_literal(body, j)
                    continue
                j += 1
            out.append(body[i + len("return"):j])
            i = j + 1
            continue
        i += 1
    return out


def skip_literal(text, i):
    """the index just past the string / char literal that starts at i."""
    q = text[i]
    j = i + 1
    n = len(text)
    while j < n:
        if text[j] == "\\":
            j += 2
            continue
        if text[j] == q:
            return j + 1
        j += 1
    return n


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

    capability = method_body(code, CAPABILITY_SIG)
    compose = method_body(code, COMPOSE_SIG)
    classify = method_body(code, CLASSIFY_SIG)
    domain = method_body(code, DOMAIN_SIG)

    # ---- 1. the capability axis answers with a VALUE -------------------
    # ★ THE DECLARATION, NOT THE BODY ★ the body's absence could be a
    # rename (NOT MEASURED), but the axis answering with a plain
    # `boolean` is a defect -- and a body lookup cannot tell the two
    # apart, so the RETURN TYPE is what this rule reads.
    checked += 1
    decl = re.search(r"private\s+static\s+(\w+)\s+capabilityVerdict\s*\(", code)
    if decl is None:
        problems.append(
            "1. NOT MEASURED: the capability axis's declaration could not be "
            "located -- the judgement would be vacuous")
    elif decl.group(1) != "Capability":
        problems.append(
            "1. the capability axis answers with a `%s`, not with a value "
            "that carries a grant AND a reason -- a boolean cannot name the "
            "signal that granted the write channel" % decl.group(1))
    elif re.search(r"record\s+Capability\s*\(\s*boolean\s+granted\s*,"
                   r"\s*String\s+reason\s*\)", code) is None:
        problems.append(
            "1. the value the capability axis answers with does not carry a "
            "grant AND a reason -- the reason is what names the signal")

    # ---- 2. the grants are not SILENT ---------------------------------
    if capability:
        checked += 1
        silent = len(re.findall(r"Capability\.grant\(\s*\)", capability))
        if silent != 1:
            problems.append(
                "2. %d grant(s) in the capability axis are silent -- exactly "
                "one may be (the kinds that already mean \"change\"), and "
                "every other grant has to name the signal that granted it"
                % silent)
        if re.search(r"\breturn\s+(true|false)\s*;", capability):
            problems.append(
                "2. the capability axis still returns a bare boolean -- that "
                "is the shape whose grants were silent")

    # ---- 3. the published reason JOINS the two axes --------------------
    if compose:
        checked += 1
        joined = [e for e in return_expressions(compose)
                  if "base.reason()" in e and "clause" in e]
        if not joined:
            problems.append(
                "3. the published reason does not join the two axes -- no "
                "return expression carries the domain's reason AND the "
                "capability clause")

    # ---- 4. the "no signal" clause is dropped next to a grant ---------
    if compose:
        checked += 1
        if NO_SIGNAL_CONST not in compose or "base.reason()" not in compose:
            problems.append(
                "4. the composition does not recognise the domain's \"no "
                "signal\" clause -- keeping it next to a capability grant "
                "publishes a sentence that contradicts the write channel")

    # ---- 5. the boolean comes from the capability verdict --------------
    if classify:
        checked += 1
        if "capabilityVerdict(" not in classify:
            problems.append(
                "5. `classify` does not ask the capability axis -- the "
                "verdict's boolean has to come from the one capability "
                "verdict")
        elif ".granted()" not in classify:
            problems.append(
                "5. the boolean the verdict carries does not come from the "
                "capability verdict -- the axis is computed and then "
                "ignored")

    # ---- 6. the DOMAIN axis did not move -------------------------------
    if domain:
        checked += 1
        leaked = [n for n in ("Capability", "capabilityVerdict",
                              CAPABILITY_CLAUSE) if n in domain]
        if leaked:
            problems.append(
                "6. the domain axis (`classifyInternal`) reads %s -- the "
                "capability axis is ADDITIVE; it must not re-classify"
                % leaked)

    # ---- 7. the composition happens in ONE place -----------------------
    checked += 1
    sites = code.count(CAPABILITY_CLAUSE)
    if sites != 1:
        problems.append(
            "7. the capability clause is built in %d place(s) -- a second "
            "one would be a second copy of the truth" % sites)

    # ---- 8. the gate sees something ------------------------------------
    checked += 1
    if len(code.strip()) < 2000:
        problems.append(
            "8. the classifier looks empty -- the search scope is wrong")

    return checked, problems


# ------------------------------------------------------------------ reverse
REVERSE_MUTATIONS = [
    ("1. the capability axis answers with a boolean again",
     "private static Capability capabilityVerdict(",
     "private static boolean capabilityVerdict(",
     "a boolean cannot name the signal"),
    ("2. a grant stops naming its signal",
     '            return Capability.grant("the user asks for a "\n',
     '            return Capability.grant(); // the user asks for a "\n',
     "silent"),
    ("3. the published reason stops joining the two axes",
     '        return base.reason() + "; " + clause;\n',
     '        return base.reason();\n',
     "does not join the two axes"),
    ("4. the no-signal clause is kept next to a grant",
     '        if (NO_SIGNAL.equals(base.reason())) {\n',
     '        if (false) {\n',
     "does not recognise"),
    ("5. the boolean stops coming from the capability verdict",
     '                    cap.granted());\n',
     '                    true);\n',
     "does not come from the capability verdict"),
    ("6. the domain axis starts reading the capability verdict",
     '    private static Intent classifyInternal(String prompt) {\n',
     '    private static Intent classifyInternal(String prompt) {\n'
     '        String leak = capabilityVerdict(Kind.UNCERTAIN, prompt).reason();\n',
     "must not re-classify"),
    ("7. a second place builds the capability clause",
     '        String clause = "capability: " + cap.reason();\n',
     '        String clause = "capability: " + cap.reason();\n'
     '        String other = "capability: " + cap.reason();\n',
     "second copy of the truth"),
    ("8. the wording of a comment changes (MUST STAY GREEN)",
     '     * <p>The verdict has TWO axes and ONE published reason, so the reason\n',
     '     * <p>The verdict has TWO axes and ONE published reason, so the reason\n'
     '     * is one string.\n',
     ""),
]


def run_reverse(root):
    print("reverse checks: each mutation must turn the gate RED, except the "
          "one marked MUST STAY GREEN")
    print()
    missed = []
    with tempfile.TemporaryDirectory(prefix="verdict-reason-rev-") as tmp:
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
        ("method_body finds a method",
         method_body("void a() { if (x) { y(); } }", "void a(") != ""),
        ("method_body returns empty for a missing method",
         method_body("void a() { }", "void b(") == ""),
        ("the comments are gone but the strings survive",
         strip_java_comments('String s = "x"; // gone\n').strip()
         == 'String s = "x";'),
        ("return_expressions finds the returns",
         len(return_expressions("int a() { return 1; return 2 + 3; }")) == 2),
        ("return_expressions does not stop at a ';' inside a string",
         len(return_expressions('String a() { return "x;y"; }')) == 1),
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
    print("OK: the published reason names every axis that spoke "
          "(%d invariant(s))" % checked)
    return 0


if __name__ == "__main__":
    sys.exit(main())
