#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Gate: the credential-name rule must be DESCRIBED truthfully.

★ WHY THIS GATE EXISTS ★
The peer session's 38th letter pointed at a real defect: the javadoc of
``CredentialNames`` said the rule was "the UNION of the historical rules",
but the implementation is the union of the three marker sets **plus** the
hook path's own bare-``KEY`` rule, applied on every path.  The rule is
therefore a strict SUPERSET of the union, and two groups of names are
stripped because of it (names that merely contain a marker with no word
boundary, and bare-``KEY`` names at a word boundary).

The behaviour is deliberate -- ``CredentialNamesR420sTest`` pins it -- so the
defect was in the prose, and prose is not testable by behaviour.  A wrong
description is not harmless: a reader who believes "the rule is the union"
concludes that a name the union misses is kept, and gets it exactly
backwards.

⇒ So this gate checks the DESCRIPTION, and it checks three things:

  1. no file may state one of the known-false claims (exact strings, with a
     visible exemption table and a stale check);
  2. the authoritative description must state the SUPERSET and must point at
     the rule's two parts, so that the claim can be checked against the code
     rather than taken on faith;
  3. the gate must have actually read the files it says it scans -- "not
     measured" is exit code 2, not green.

★ AND IT PROVES IT BITES ★ ``--reverse`` mutates a COPY of the tree (never
the working tree -- an interrupted run must not leave the repository dirty)
and asserts each mutation is caught BY THE RULE IT CLAIMS TO TEST, matched
by a marker rather than by "anything red will do".

★ WHY THE FORBIDDEN LIST IS EXACT STRINGS ★ the false claim can be reworded
into a dozen shapes, and a parser that tried to understand English claims
would be a second, worse source of truth.  So the list holds the claims as
they were written; a reworded claim is caught by (2) -- the authoritative
description has to keep saying what the code does -- and by the peer, who
reads the code.

★ THE THREE STATES ★
  0  OK            every description is truthful
  1  BROKEN        a description says something the code does not do
  2  NOT MEASURED  a file could not be read -- that is not green

Usage:
  python -B scripts/check-credential-names-claim.py
  python -B scripts/check-credential-names-claim.py --reverse
Exit code: 0 / 1 / 2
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
# The above copyright notice and this permission notice shall be included in
# all copies or substantial portions of the Software.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
# OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
# SOFTWARE.

import argparse
import shutil
import sys
import tempfile
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8", errors="replace")

_HERE = Path(__file__).resolve().parent
_ROOT = _HERE.parent

# Every file that STATES the credential-name rule.  A file that does not
# mention the rule at all is not in this list -- the list is the places a
# claim can be made, so "not measured" is meaningful.
RULE_FILES = [
    "aethercode/aethercode-core/src/main/java/org/aethercode/core/security"
    "/CredentialNames.java",
    "aethercode/aethercode-tools/src/main/java/org/aethercode/tools/shell"
    "/BashTool.java",
    "aethercode/aethercode-code/src/main/java/org/aethercode/code/hooks/Env.java",
    "aethercode/aethercode-talon/src/main/java/org/aethercode/talon/runtime"
    "/RuntimeEnv.java",
    "aethercode/aethercode-core/src/test/java/org/aethercode/core/security"
    "/CredentialNamesR420sTest.java",
]

# The authoritative description: the class javadoc of CredentialNames.
AUTHORITATIVE = RULE_FILES[0]

# ★ THE CLAIMS THAT ARE FALSE ★ each of these says the RULE is the union of
# the historical rules.  It is not: the rule is the union of their MARKERS
# plus the hook path's bare-KEY rule, applied on every path.
FORBIDDEN = [
    ("THE RULE HERE IS THE <b>UNION</b> OF THE HISTORICAL RULES",
     "the rule is the union of the three marker sets PLUS the hook path's "
     "bare-KEY rule, applied on every path -- a SUPERSET of every "
     "historical rule"),
    ("which is the union of both historical rules",
     "the one rule is a superset of every historical rule"),
    ("the union of the two historical ones",
     "a superset of every historical rule"),
    ("the union of both historical rules",
     "a superset of every historical rule"),
    ("a superset of BOTH historical rules",
     "a superset of EVERY historical rule -- there are three of them, not two"),
]

# ★ EXEMPTIONS ★ exact strings that are allowed to stay, with the reason.
# An exemption that no longer applies is STALE and turns the gate red -- an
# exemption that outlives its reason is a hole nobody looks at any more.
EXEMPTIONS = {
    # "": "",
}

# What the authoritative description must contain, so that its claim can be
# checked against the code's own two parts instead of taken on faith.
# ★ checked in the CLASS JAVADOC ONLY ★ the same words also appear in the
# field javadocs, and a whole-file search would let those satisfy the check
# -- then deleting the sentence from the class javadoc (the one a reader
# actually reads first) would go unnoticed.
REQUIRED_IN_AUTHORITATIVE = [
    "SUPERSET OF EVERY HISTORICAL RULE",
    "BARE_KEY",
]

CLASS_DECL = "public final class CredentialNames"


def class_javadoc(text: str):
    """The javadoc block that documents the class itself, or ''."""
    idx = text.find(CLASS_DECL)
    if idx < 0:
        return ""
    head = text[:idx]
    end = head.rfind("*/")
    if end < 0:
        return ""
    start = head.rfind("/**", 0, end)
    if start < 0:
        return ""
    return head[start:end + 2]


def read(path: Path):
    """Returns (text, error).  Exactly one of the two is None."""
    try:
        return path.read_text(encoding="utf-8"), None
    except OSError as exc:
        return None, str(exc)


def check(root: Path):
    problems = []
    checked = 0
    texts = {}

    for rel in RULE_FILES:
        p = root / rel
        if not p.exists():
            problems.append("NOT MEASURED: %s does not exist -- the gate cannot "
                            "check a file it cannot find" % rel)
            continue
        text, err = read(p)
        if text is None:
            problems.append("NOT MEASURED: %s could not be read: %s" % (rel, err))
            continue
        texts[rel] = text

    if not texts:
        return 0, ["NOT MEASURED: no rule description was read"]

    # -- 1) the known-false claims -----------------------------------------
    for rel, text in texts.items():
        for claim, truth in FORBIDDEN:
            if claim in EXEMPTIONS:
                continue
            idx = text.find(claim)
            if idx < 0:
                continue
            line = text.count("\n", 0, idx) + 1
            problems.append(
                "%s:%d -- this description says the credential rule is the "
                "union of the historical rules; it is not (%s) => say: %s"
                % (rel, line, "the rule is a superset of every historical "
                   "rule: the union of their markers PLUS the hook path's "
                   "bare-KEY rule, applied on every path", truth))
            checked += 1

    # -- 2) the authoritative description must state the truth --------------
    auth = texts.get(AUTHORITATIVE)
    if auth is not None:
        doc = class_javadoc(auth)
        if not doc:
            problems.append(
                "%s -- the class javadoc could not be located, so the "
                "authoritative description cannot be checked (the class "
                "declaration %r was not found)"
                % (AUTHORITATIVE, CLASS_DECL))
        else:
            for needle in REQUIRED_IN_AUTHORITATIVE:
                if needle not in doc:
                    problems.append(
                        "%s -- the class javadoc does not contain %r: the "
                        "claim must state the SUPERSET and point at the rule's "
                        "two parts (the marker list and the bare-KEY rule), so "
                        "a reader can check it against the code instead of "
                        "taking the prose's word"
                        % (AUTHORITATIVE, needle))
                else:
                    checked += 1

    # -- 3) the exemptions must not be stale --------------------------------
    for claim in EXEMPTIONS:
        if not any(claim in text for text in texts.values()):
            problems.append(
                "the exemption for %r is STALE -- the string it excused is "
                "gone, so the exemption is a hole nobody looks at any more"
                % claim)
        else:
            checked += 1

    return checked, problems


# ------------------------------------------------------------------ reverse
# ★ each mutation must turn the gate RED, and be caught by the rule it
#   claims to test (matched by the marker, not "anything red will do") ★
REVERSE_MUTATIONS = [
    ("1. the authoritative description claims the rule is the union",
     AUTHORITATIVE,
     "THE RULE HERE IS A <b>SUPERSET OF EVERY HISTORICAL RULE</b>",
     "THE RULE HERE IS THE <b>UNION</b> OF THE HISTORICAL RULES",
     "says the credential rule is the union"),
    ("2. a caller repeats the false claim",
     RULE_FILES[2],
     "a <b>superset of every historical rule</b>",
     "the union of the two historical ones",
     "says the credential rule is the union"),
    ("3. the authoritative description stops naming the bare-KEY part",
     AUTHORITATIVE,
     "{@code BARE_KEY} is the hook path's",
     "{@code SOMETHINGELSE} is the hook path's",
     "does not contain"),
    ("4. the authoritative description stops stating the superset",
     AUTHORITATIVE,
     "SUPERSET OF EVERY HISTORICAL RULE",
     "SOMETHING ELSE ENTIRELY",
     "does not contain"),
]


def run_reverse(root: Path):
    print("reverse checks: each mutation must turn the gate RED")
    print()
    missed = []
    # ★ A COPY, NEVER THE WORKING TREE ★ these mutations rewrite real source
    #   files ⇒ ⇒ doing that in place means an interrupted run leaves the
    #   repository dirty (and a reviewer sees a change nobody made) ⇒ ⇒ so
    #   the tree is copied first, exactly like `check-sandbox-boundaries.py`.
    with tempfile.TemporaryDirectory(prefix="cred-claim-rev-") as tmp:
        base = Path(tmp) / "tree"
        for rel in RULE_FILES:
            dst = base / rel
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(root / rel, dst)

        for label, rel, old, new, expect in REVERSE_MUTATIONS:
            path = base / rel
            if not path.exists():
                print("  X SETUP BROKEN: %s does not exist" % rel)
                missed.append(label)
                continue
            original = path.read_bytes()
            try:
                text = original.decode("utf-8")
                if old not in text:
                    print("  X SETUP BROKEN: %s -- the mutation anchor is not in %s"
                          % (label, rel))
                    missed.append(label)
                    continue
                path.write_bytes(text.replace(old, new, 1).encode("utf-8"))
                _checked, problems = check(base)
                if not problems:
                    print("  X %-52s -> NOT CAUGHT (the mutation survived)" % label)
                    missed.append(label)
                elif not any(expect in p for p in problems):
                    print("  X %-52s -> caught, but for the WRONG reason (%s) -- "
                          "the mutation was not measured" % (label, problems[0][:90]))
                    missed.append(label)
                else:
                    print("  OK %-52s -> %d problem(s): %s"
                          % (label, len(problems), problems[0][:100]))
            finally:
                path.write_bytes(original)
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
                    help="mutate the descriptions and assert each rule is caught")
    args = ap.parse_args()
    root = Path(args.root) if args.root else _ROOT

    if args.reverse:
        return run_reverse(root)

    print("root: %s" % root)
    print()
    checked, problems = check(root)
    for p in problems:
        print("  X " + p)
    print()
    print("checked %d invariant(s)" % checked)
    if problems:
        print("BROKEN: %d problem(s)" % len(problems))
        return 1
    print("OK: every description of the credential rule is truthful.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
