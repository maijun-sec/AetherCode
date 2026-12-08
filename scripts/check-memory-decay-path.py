#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""★ THE DECAY HAS ONE TRIGGER, AND IT NEVER RUNS ON THE QUERY THREAD ★ (R484)

THE DEFECT THIS GATE WAS WRITTEN FOR
====================================

The gap register's row 11 said the memory decay's throttle had a second
trigger path: ``MemoryLifecycle.onQueryStart`` ran the decay pass INLINE,
on the query thread, in addition to the scheduler's periodic tick.

⇒ The interval itself was honoured (both paths shared ``lastDecayAt``), so
the throttle was not broken.  What was broken is the OWNERSHIP:

  1. a pass recomputes the scores over EVERY item in the store, so a
     query's latency depended on the size of the memory store;
  2. the same work had two triggers, and the two could race (two threads
     can both find the interval due before either updates the timer).

⇒ This gate measures the SHAPE of the fix:

  1. the query path ASKS -- it does not run the pass;
  2. the request CLAIMS the interval and then hands the work to the
     scheduler thread (the claim comes FIRST, or two callers could queue
     two passes);
  3. the scheduler tick goes through the SAME funnel (one trigger, one
     owner of "the interval is a budget on passes");
  4. the pass itself has ONE implementation and ONE counter owner, and
     the explicit "run one now" API delegates to it;
  5. the gate sees something (no vacuous truth).

★ WHY THE SOURCE ★ the Java module tests are not in the gate manifest, so
an invariant only they know about is an invariant the fast gates cannot
see.  ★ AND WHY THE COMMENTS ARE STRIPPED ★ a comment that says "the query
only asks" is not evidence that it does -- so the gate reads the CODE, and
the words stay the human's.

★ WHY THE ANCHORS ARE CALL EXPRESSIONS ★ a gate that asks "is the word
`runDecayPass` in the file?" would be answered by the method's own
declaration, or by a comment, or by a dead local.  Every anchor below is a
call, and the ORDER between the claim and the dispatch is part of the
judgement.

THREE STATES, NOT TWO (house rule)
  ``0`` OK            -- every invariant holds.
  ``1`` BROKEN        -- an invariant does not hold.
  ``2`` NOT MEASURED  -- the sources could not be read.  **That is not a
                        pass.**

Usage:
    python -B scripts/check-memory-decay-path.py [--root <repo>]
    python -B scripts/check-memory-decay-path.py --reverse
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
import shutil
import sys
import tempfile
from pathlib import Path

try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
except Exception:
    pass

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

LIFECYCLE_REL = ("aethercode/aethercode-memory/src/main/java/org/"
                 "aethercode/memory/MemoryLifecycle.java")
SOURCES = (LIFECYCLE_REL,)

# the method that owns the trigger
ON_QUERY_START = "public WorkingMemoryBuffer onQueryStart(String userInput)"
REQUEST = "private void requestDecayPass()"
PASS = "private void runDecayPass()"
EXPLICIT = "public void runPeriodicDecay()"
START = "public void start()"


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


# ------------------------------------------------------------------ checks
def run_checks(root):
    problems = []
    checked = 0

    src = read_sources(root)
    if src is None:
        return 0, ["NOT MEASURED: cannot read MemoryLifecycle.java"]

    code = src[LIFECYCLE_REL]

    on_query = method_body(code, ON_QUERY_START)
    request = method_body(code, REQUEST)
    work = method_body(code, PASS)
    explicit = method_body(code, EXPLICIT)
    start = method_body(code, START)

    # ---- I1: the query path ASKS; it does not do the work ---------------
    checked += 1
    if not on_query:
        problems.append(
            "1. NOT MEASURED: onQueryStart could not be located -- the "
            "judgement would be vacuous")
    else:
        for needle in ("runDecayPass(", "runPeriodicDecay("):
            if needle in on_query:
                problems.append(
                    "1. onQueryStart calls %s -- the query thread must ASK for "
                    "the pass, not run it (a pass recomputes the scores over "
                    "every item in the store)" % needle)

    # ---- I2: the query path asks the one funnel ------------------------
    checked += 1
    if on_query and "requestDecayPass(" not in on_query:
        problems.append(
            "2. onQueryStart does not ask for a decay pass -- the trigger was "
            "deleted instead of moved")

    # ---- I3: the request CLAIMS, then DISPATCHES to the scheduler ------
    checked += 1
    if not request:
        problems.append(
            "3. NOT MEASURED: requestDecayPass could not be located -- the "
            "judgement would be vacuous")
    else:
        if "scheduler.execute(" not in request:
            problems.append(
                "3. requestDecayPass does not hand the work to the scheduler "
                "thread -- the pass would run on the caller's thread")
        claim = request.find("lastDecayAt = ")
        dispatch = request.find("scheduler.execute(")
        if claim < 0:
            problems.append(
                "3. requestDecayPass never claims the interval -- two callers "
                "could both find it due and queue two passes")
        elif dispatch >= 0 and claim > dispatch:
            problems.append(
                "3. requestDecayPass dispatches BEFORE it claims -- the claim "
                "has to come first, or two callers queue two passes")

    # ---- I4: the periodic tick uses the SAME funnel --------------------
    checked += 1
    if not start:
        problems.append(
            "4. NOT MEASURED: start() could not be located -- the judgement "
            "would be vacuous")
    elif "scheduleAtFixedRate(this::requestDecayPass" not in start:
        problems.append(
            "4. the periodic tick does not go through requestDecayPass -- the "
            "interval would have two owners again")

    # ---- I5: one implementation, one counter owner ----------------------
    checked += 1
    if not work:
        problems.append(
            "5. NOT MEASURED: runDecayPass could not be located -- the "
            "judgement would be vacuous")
    else:
        if "decayPasses.incrementAndGet()" not in work:
            problems.append(
                "5. the pass does not count itself -- the counter would have "
                "no owner")
        if "decayPasses.incrementAndGet()" in explicit:
            problems.append(
                "5. the explicit API counts the pass itself -- the counter "
                "would have two owners")
        if code.count("decayPasses.incrementAndGet()") != 1:
            problems.append(
                "5. the decay counter is incremented in %d places -- the "
                "counter must have exactly one owner"
                % code.count("decayPasses.incrementAndGet()"))
    if explicit and "runDecayPass(" not in explicit:
        problems.append(
            "5. the explicit API does not delegate to the one implementation "
            "-- there would be two ways to run a pass")

    # ---- I6: the gate sees something -----------------------------------
    checked += 1
    for rel, text in src.items():
        if len(text.strip()) < 200:
            problems.append("%s looks empty -- the search scope is wrong" % rel)

    return checked, problems


# ------------------------------------------------------------------ reverse
REVERSE_MUTATIONS = [
    ("1. the query thread runs the pass again",
     LIFECYCLE_REL,
     "        requestDecayPass();\n",
     "        runDecayPass();\n"),
    ("2. the request runs the pass on the caller's thread",
     LIFECYCLE_REL,
     "            scheduler.execute(this::runDecayPass);\n",
     "            runDecayPass();\n"),
    ("3. the request dispatches before it claims",
     LIFECYCLE_REL,
     "            lastDecayAt = Instant.now();\n"
     "        }\n"
     "        try {\n"
     "            scheduler.execute(this::runDecayPass);\n",
     "        }\n"
     "        try {\n"
     "            scheduler.execute(this::runDecayPass);\n"
     "            synchronized (decayLock) {\n"
     "                lastDecayAt = Instant.now();\n"
     "            }\n"),
    ("4. the periodic tick goes back to its own path",
     LIFECYCLE_REL,
     "        scheduler.scheduleAtFixedRate(this::requestDecayPass,\n",
     "        scheduler.scheduleAtFixedRate(this::runDecayPass,\n"),
    ("5. the explicit API stops delegating",
     LIFECYCLE_REL,
     "        runDecayPass();\n"
     "    }\n",
     "    }\n"),
    ("6. the wording of the skip message changes (MUST STAY GREEN)",
     LIFECYCLE_REL,
     '            LOG.debug("memory lifecycle: the scheduler is gone; this decay pass is skipped");\n',
     '            LOG.debug("memory lifecycle: the scheduler is gone; the pass is dropped");\n'),
]


def run_reverse(root):
    print("reverse checks: each mutation must turn the gate RED, except the "
          "one marked MUST STAY GREEN")
    print()
    missed = []
    with tempfile.TemporaryDirectory(prefix="memory-decay-rev-") as tmp:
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
            # ★ EVERY occurrence is mutated ★ an anchor that appears twice
            # and is changed once leaves the other copy alive.
            path.write_text(text.replace(old, new), encoding="utf-8")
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
    checked, problems = run_checks(root)
    if not checked:
        for p in problems:
            print("X %s" % p)
        return 2
    if problems:
        for p in problems:
            print("X %s" % p)
        print("BROKEN: %d problem(s) in %d invariant(s)" % (len(problems), checked))
        return 1
    print("OK: the decay has one trigger, and it never runs on the query "
          "thread (%d invariant(s))" % checked)
    return 0


if __name__ == "__main__":
    sys.exit(main())
