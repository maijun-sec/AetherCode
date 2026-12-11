#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""THE DECAY PASS REACHES EVERY PROJECT SCOPE (R490)

THE DEFECT THIS GATE WAS WRITTEN FOR
====================================

One decay pass visited two stores: the USER scope (one store, global) and the
PROJECT scope of the directory the engine was working in right now
(``store.publicProjectStore(currentProjectCwd)``).

But the PROJECT scope is stored PER PROJECT -- inside each project, under
``<cwd>/.aethercode/agent-memory/<agentType>`` -- so the memory base cannot
say which projects exist, and the pass visited exactly one of them.

The consequence: a user who has worked in ten projects had only the LAST
one's project memory ever forgotten.  The impression "memories fade on their
own" was true for half the scopes.

==> The lifecycle now asks a SUPPLIER for the known project directories, and
    the daemon hands it over: the session index knows every cwd that has a
    session.  A supplier, not a snapshot -- the daemon learns about another
    project while it runs.

WHAT THIS GATE MEASURES
=======================

The SHAPE, not the meaning:

  1. the decay pass is not pinned to one cwd;
  2. it opens exactly one project store -- the one the loop is on;
  3. the audit's scope is STATED by the call site, never derived from a
     label ("project".equals(scope) ? PROJECT : USER);
  4. the audit line names the project the entry came from;
  5. the budget is SPLIT between the projects, not multiplied -- otherwise
     the knob means N times more work than it says;
  6. the source is a supplier, and the daemon installs it;
  7. the project list STILL READS the session index -- R495 added a second
     half (the product's own list of projects); that half is measured by
     ``scripts/check-project-registry.py``, so this gate keeps measuring the
     half it was written for rather than copying the other one's rule;
  8. the pass asks whether a project holds memory BEFORE opening its store
     -- ``publicProjectStore`` creates the directory it opens, so walking
     old projects would leave empty project directories behind.

★ THE MEASUREMENT IS SCOPED TO THE DECAY PASS ★
``publicProjectStore(currentProjectCwd)`` is CORRECT in the recall path
(``entryCandidates``): the model is shown the CURRENT project's memory, and
that is the product's decision.  So rule 1 measures the body of
``runDecayPass()`` -- not the whole file.  A gate that measured the whole
file would be measuring the wrong thing.

WHY THE COMMENTS ARE STRIPPED BEFORE THE JAVA IS READ
=====================================================

A javadoc has to be able to NAME the old thing -- that is how a reader
learns what happened.  So the code is measured, not the prose.

THREE STATES, NOT TWO (house rule)
===================================

  ``0`` OK            -- every invariant holds.
  ``1`` BROKEN        -- an invariant does not hold.
  ``2`` NOT MEASURED  -- the sources could not be read.  **That is not a
                        pass.**

Usage:
    python -B scripts/check-memory-decay-scope.py [--root <repo>]
    python -B scripts/check-memory-decay-scope.py --reverse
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
import sys
from pathlib import Path

try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
except Exception:
    pass

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

LIFECYCLE_REL = ("aethercode/aethercode-memory/src/main/java/org/aethercode/"
                 "memory/MemoryLifecycle.java")
WIRING_REL = ("aethercode/aethercode-cli/src/main/java/org/aethercode/cli/"
              "MemoryWiring.java")

# the method whose body is measured
DECAY_HEADER = "private void runDecayPass() {"

# ★ THE SCOPE IS STATED, NOT GUESSED ★ the two audit helpers take the scope
#   as a fact.  ★ NARROW ON PURPOSE ★ the lifecycle also dispatches on a
#   scope LABEL in two other places (the store a label refers to, and the
#   memory/forget RPC, whose scope IS a string on the wire) -- those are
#   label contracts, not guesses, and a rule that forbade every
#   "project".equals( in the file would be forbidding the wire format.
AUDIT_FILTERED_SIG = "auditFilteredPii(MemoryScope scope"
AUDIT_FILTERED_OLD = "auditFilteredPii(String scope"
AUDIT_TOMBSTONE_OLD = "auditTombstones(String"

# how the project store is opened, pinned to ONE cwd
ONE_CWD = "publicProjectStore(currentProjectCwd)"

# how the project store is opened, once per project in the loop
PER_PROJECT = "publicProjectStore("

# the audit line that names the project
NAMES_THE_PROJECT = 'auditTombstones(MemoryScope.PROJECT, "project:" + cwd'

# the knob, and the division that splits it
KNOB = "config.decayMaxItems"
KNOB_SPLIT = "config.decayMaxItems /"

# the supplier, and the daemon's hand-over
SUPPLIER_TYPE = "Supplier<"
SETTER = "setProjectScopeSource("
SUPPLIER_CALL = "setProjectScopeSource(() ->"

# where the project list comes from
# ★ NARROW ★ "sessionStore()" alone also matches the teardown helper's
#   "s.sessionStore()" -- a needle that matches two different things
#   measures neither.  This one names the ENGINE's session index.
SESSION_INDEX = "engine.sessionStore()"

# "does this project hold memory?" -- asked before the store is opened
HOLDS_MEMORY_DEF = "boolean projectScopeHoldsMemory(String cwd)"
HOLDS_MEMORY_CALL = "projectScopeHoldsMemory(cwd)"
IS_REGULAR_FILE = "Files.isRegularFile"

# ★ ONE PROJECT MUST NOT STARVE THE OTHERS ★ the walk over the projects
#   has its own catch.  Without it the whole pass (one try/catch) ends on
#   the first project that throws -- and the next pass hits the same
#   project and ends again, so every project after it is never decayed.
PROJECT_LOOP = "for (String cwd : projectCwds) {"
# ★ THE CATCH HAS TO COVER THE RUNTIME FAILURES ★ a narrower catch
#   (say IllegalStateException) leaves the failure travelling.
CATCHES = ("catch (RuntimeException", "catch (Exception")


# ------------------------------------------------------- the comment stripper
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


def mask_literals(code):
    """The same text with every string/char literal's CONTENT blanked out.

    ★ WHY THIS EXISTS ★ a brace counter that also counts the braces
    inside a string literal ends the method early -- and a method cut in
    half measures half of the thing, which usually passes.  The masked
    text has the SAME LENGTH as the original, so the indices still line
    up and the body can be sliced out of the ORIGINAL text.
    """
    out = list(code)
    n = len(code)
    i = 0
    while i < n:
        c = code[i]
        if code.startswith('"""', i):
            j = code.find('"""', i + 3)
            j = n if j < 0 else j
            for k in range(i, min(n, j + 3)):
                if out[k] != "\n":
                    out[k] = " "
            i = j + 3
            continue
        if c == '"' or c == "'":
            q = c
            j = i + 1
            while j < n:
                if code[j] == "\\":
                    j += 2
                    continue
                if code[j] == q:
                    break
                j += 1
            j = min(j, n - 1)
            for k in range(i, j + 1):
                if out[k] != "\n":
                    out[k] = " "
            i = j + 1
            continue
        i += 1
    return "".join(out)


def method_body(code, header):
    """The body of the method that starts with `header`, or None.

    ★ THE BRACES ARE COUNTED, NOT GUESSED ★ the method ends where its
    brace depth returns to zero -- a "search for the next blank line" would
    cut the method short and measure half of it.  ★ AND THE COUNTING
    IGNORES STRING LITERALS ★ otherwise a "}" inside a log message ends
    the method early.
    """
    i = code.find(header)
    if i < 0:
        return None
    masked = mask_literals(code)
    depth = 0
    started = False
    for j in range(i + len(header) - 1, len(code)):
        c = masked[j]
        if c == "{":
            depth += 1
            started = True
        elif c == "}":
            depth -= 1
            if started and depth == 0:
                return code[i:j + 1]
    return None


def read_code(root, rel):
    """(the code without its comments, the raw text) -- or (None, None)."""
    p = root / rel
    if not p.is_file():
        return None, None
    try:
        raw = p.read_text(encoding="utf-8", errors="replace")
    except OSError:
        return None, None
    return strip_java_comments(raw), raw


# ---------------------------------------------------------------- the checks
def run_checks(root):
    problems = []
    checked = 0

    life_code, life_raw = read_code(root, LIFECYCLE_REL)
    wire_code, _ = read_code(root, WIRING_REL)

    # --- 0. the sources are readable --------------------------------------
    checked += 1
    if life_code is None:
        problems.append(
            "sources-readable: NOT MEASURED: %s could not be read -- the "
            "rules below would be vacuous" % LIFECYCLE_REL)
        return checked, problems
    if wire_code is None:
        problems.append(
            "sources-readable: NOT MEASURED: %s could not be read" % WIRING_REL)

    body = method_body(life_code, DECAY_HEADER)
    if body is None:
        checked += 1
        problems.append(
            "decay-body-found: NOT MEASURED: %s does not contain %r -- the "
            "rules about the decay pass cannot be measured"
            % (LIFECYCLE_REL, DECAY_HEADER))
        return checked, problems

    # --- 1. the pass is not pinned to one cwd ------------------------------
    checked += 1
    if ONE_CWD in body:
        problems.append(
            "decay-not-pinned-to-one-cwd: the decay pass opens the project "
            "store of currentProjectCwd -- the PROJECT scope lives INSIDE "
            "each project, so the other projects' memory is never forgotten")

    # --- 2. one store per project ------------------------------------------
    checked += 1
    n_stores = body.count(PER_PROJECT)
    if n_stores != 1:
        problems.append(
            "decay-opens-one-store-per-project: the decay pass opens a "
            "project store %d time(s); it walks a LIST of projects and opens "
            "the store of the one it is on" % n_stores)

    # --- 3. the audit's scope is stated, not guessed ------------------------
    checked += 1
    if AUDIT_FILTERED_SIG not in life_code:
        problems.append(
            "audit-scope-is-stated-not-guessed: %s does not take the scope as "
            "a fact in %s -- a scope derived from a label is a guess"
            % (LIFECYCLE_REL, AUDIT_FILTERED_SIG))
    if AUDIT_FILTERED_OLD in life_code:
        problems.append(
            "audit-scope-is-stated-not-guessed: %s derives the scope of a "
            "filtered-pii line from a label again -- the call site knows the "
            "scope, so it says so" % LIFECYCLE_REL)
    if AUDIT_TOMBSTONE_OLD in life_code:
        problems.append(
            "audit-scope-is-stated-not-guessed: %s writes a tombstone line "
            "from a label again" % LIFECYCLE_REL)

    # --- 4. the audit line names the project -------------------------------
    checked += 1
    if NAMES_THE_PROJECT not in body:
        problems.append(
            "audit-names-the-project: the decay pass does not write an audit "
            "line naming the project -- with several projects a flat label "
            "cannot be read")

    # --- 5. the budget is split, not multiplied ---------------------------
    checked += 1
    n_knob = body.count(KNOB)
    if n_knob != 2:
        problems.append(
            "budget-is-split-not-multiplied: %s appears %d time(s) in the "
            "decay pass; it appears once as the USER scope's budget and once "
            "as the numerator of the split between the projects"
            % (KNOB, n_knob))
    if KNOB_SPLIT not in body:
        problems.append(
            "budget-is-split-not-multiplied: the decay pass does not divide "
            "the budget by the number of projects -- handing every project "
            "the whole knob makes it mean N times more work than it says")

    # --- 6. the source is a supplier, and the daemon installs it ----------
    checked += 1
    if SUPPLIER_TYPE not in life_code:
        problems.append(
            "source-is-a-supplier: %s does not hold a Supplier -- a snapshot "
            "would decay a stale set of projects for the life of the process"
            % LIFECYCLE_REL)
    if SETTER not in life_code:
        problems.append(
            "source-is-a-supplier: %s does not expose %s"
            % (LIFECYCLE_REL, SETTER))
    n_set = wire_code.count(SETTER)
    if wire_code is not None and n_set != 1:
        problems.append(
            "source-is-a-supplier: the daemon calls %s %d time(s); it "
            "installs the source once" % (SETTER, n_set))
    if wire_code is not None and SUPPLIER_CALL not in wire_code:
        problems.append(
            "source-is-a-supplier: the daemon does not hand over a SUPPLIER "
            "(%s) -- a snapshot taken at wiring time is empty, because the "
            "engine's session store is installed after that" % SUPPLIER_CALL)

    # --- 7. the project list still reads the session index ----------------
    checked += 1
    if wire_code is not None and SESSION_INDEX not in wire_code:
        problems.append(
            "project-list-still-reads-the-session-index: %s does not read "
            "%s -- the session index is the one place that knows every cwd "
            "that has a session (the product's own list is the OTHER half, "
            "measured by scripts/check-project-registry.py)"
            % (WIRING_REL, SESSION_INDEX))

    # --- 8. the pass does not create what it looks at ----------------------
    checked += 1
    if HOLDS_MEMORY_DEF not in life_code:
        problems.append(
            "decay-does-not-create-what-it-looks-at: %s does not ask whether "
            "a project holds memory" % LIFECYCLE_REL)
    if HOLDS_MEMORY_CALL not in life_code:
        problems.append(
            "decay-does-not-create-what-it-looks-at: %s never calls the "
            "check -- the store creates the directory it opens, so walking "
            "old projects would leave empty project directories behind"
            % LIFECYCLE_REL)
    if IS_REGULAR_FILE not in life_code:
        problems.append(
            "decay-does-not-create-what-it-looks-at: %s does not look for the "
            "entries file (%s)" % (LIFECYCLE_REL, IS_REGULAR_FILE))

    # --- 9. one project must not starve the others ------------------------
    checked += 1
    loop = method_body(life_code, PROJECT_LOOP)
    if loop is None:
        problems.append(
            "one-project-does-not-starve-the-others: NOT MEASURED: %s does "
            "not contain %r" % (LIFECYCLE_REL, PROJECT_LOOP))
    elif not any(c in loop for c in CATCHES):
        problems.append(
            "one-project-does-not-starve-the-others: the walk over the "
            "projects has no catch of its own -- the whole pass is wrapped "
            "in ONE try/catch, so a project that throws ends the pass, and "
            "the next pass hits the same project and ends again: every "
            "project after it is never decayed")

    return checked, problems


# -------------------------------------------------------------- the self-check
def self_check():
    """The measuring instrument must be checked before its verdict counts."""
    problems = []
    # ★ THE STRING LITERAL MUST NOT CARRY THE NEEDLE ★ otherwise the
    #   instrument "sees" the needle in a literal and reports that the
    #   comment stripper failed -- a false alarm about the instrument.
    src = ('class A { /** a comment with publicProjectStore(currentProjectCwd) '
           'inside */ int x = 1; String s = "a // b"; }')
    stripped = strip_java_comments(src)
    if "publicProjectStore(currentProjectCwd)" in stripped:
        problems.append("the comment stripper does not remove a block comment")
    if "int x = 1" not in stripped:
        problems.append("the comment stripper eats the code")
    if '"a // b"' not in stripped:
        problems.append("the comment stripper eats a string literal")

    # ★ THE GAUGE MUST SEE A PLANTED CALL ★ a gauge that cannot see the
    #   defect it was written for is a gauge that always says OK.  The
    #   planted call has to be spelled the way the gauge looks for it.
    planted = ('class B { void f() { store.publicProjectStore(cwd); } }')
    if PER_PROJECT not in strip_java_comments(planted):
        problems.append("the gauge cannot see a planted project store")

    # ★ THE BODY EXTRACTOR MUST FIND THE WHOLE METHOD ★ a brace counter
    #   that stops early measures half a method -- and half a method
    #   usually passes.
    sample = ('class C {\n'
              '  private void runDecayPass() {\n'
              '    if (x) { y(); }\n'
              '    log("a } brace in a string");\n'
              '  }\n'
              '  private void other() { z(); }\n'
              '}\n')
    body = method_body(strip_java_comments(sample), DECAY_HEADER)
    if body is None:
        problems.append("the body extractor cannot find the decay pass")
    else:
        if "z()" in body:
            problems.append("the body extractor runs past the end of the method")
        if "y()" not in body:
            problems.append("the body extractor stops too early")
        if "a } brace" not in body:
            problems.append("the body extractor eats a string literal")

    # ★ A MISSING METHOD IS "NOT MEASURED", NOT "EMPTY" ★
    if method_body(strip_java_comments(sample), "private void nope() {") is not None:
        problems.append("the body extractor invents a method that is not there")

    # ★ THE MASK MUST KEEP THE LENGTH ★ otherwise the indices stop
    #   lining up and the body is sliced out of the wrong place.
    probe = 'x = "abc"; y = 1;'
    if len(mask_literals(probe)) != len(probe):
        problems.append("the literal mask changes the text's length")

    return problems


# ------------------------------------------------------------------ reverse
# (label, the rule it must trip, the file, the anchor, the payload, how, expect)
#   expect "red"   -- the mutation must turn the gate RED
#   expect "green" -- the mutation must leave it GREEN (a rewording)
REVERSE_MUTATIONS = [
    ("1. the decay pass is pinned to one cwd again",
     "decay-not-pinned-to-one-cwd", LIFECYCLE_REL,
     "store.publicProjectStore(cwd)", "store.publicProjectStore(currentProjectCwd)",
     "replace", "red"),
    ("2. a project store is opened twice",
     "decay-opens-one-store-per-project", LIFECYCLE_REL,
     "var projectStore = store.publicProjectStore(cwd);",
     "var projectStore = store.publicProjectStore(cwd);\n"
     "                    var another = store.publicProjectStore(cwd);",
     "replace", "red"),
    ("3. the audit scope is guessed from a label again",
     "audit-scope-is-stated-not-guessed", LIFECYCLE_REL,
     "auditFilteredPii(MemoryScope scope",
     "auditFilteredPii(String scope", "replace", "red"),
    ("4. the audit line stops naming the project",
     "audit-names-the-project", LIFECYCLE_REL,
     "\"project:\" + cwd", "\"project\"", "replace", "red"),
    ("5. the budget is not split any more",
     "budget-is-split-not-multiplied", LIFECYCLE_REL,
     "config.decayMaxItems / projectCwds.size()", "config.decayMaxItems",
     "replace", "red"),
    ("6. one project gets the whole knob",
     "budget-is-split-not-multiplied", LIFECYCLE_REL,
     "projectStore, false, now, perProjectBudget",
     "projectStore, false, now, config.decayMaxItems", "replace", "red"),
    ("7. the daemon hands over a snapshot instead of a supplier",
     "source-is-a-supplier", WIRING_REL,
     "setProjectScopeSource(() -> knownProjectCwds(engine, shared));",
     "setProjectScopeSource(java.util.List.of());", "replace", "red"),
    ("8. the project list stops reading the session index",
     "project-list-still-reads-the-session-index", WIRING_REL,
     "engine.sessionStore()", "null", "replace", "red"),
    ("9. the pass stops asking whether the project holds memory",
     "decay-does-not-create-what-it-looks-at", LIFECYCLE_REL,
     "projectScopeHoldsMemory(cwd)", "true", "replace", "red"),
    ("10. the catch no longer covers the failure",
     "one-project-does-not-starve-the-others", LIFECYCLE_REL,
     "} catch (RuntimeException e) {", "} catch (IllegalStateException e) {",
     "replace", "red"),
    ("11. a comment is reworded (MUST STAY GREEN)",
     "reword", LIFECYCLE_REL,
     "R490: EVERY PROJECT SCOPE, NOT ONLY THE CURRENT ONE",
     "R490: THE PROJECT SCOPES ARE VISITED ONE BY ONE", "replace", "green"),
]


def _mutate(text, anchor, payload, how):
    if how == "replace":
        if anchor not in text:
            return None
        return text.replace(anchor, payload, 1)
    raise AssertionError("unknown mutation kind %r" % how)


def run_reverse(root):
    print("reverse checks: each mutation must turn the gate RED")
    print()

    missed = []
    for label, rid, rel, anchor, payload, how, expect in REVERSE_MUTATIONS:
        path = root / rel
        if not path.is_file():
            print("  X SETUP BROKEN: %s -- %s is not there" % (label, rel))
            missed.append(label)
            continue
        original = path.read_text(encoding="utf-8")
        mutated = _mutate(original, anchor, payload, how)
        if mutated is None:
            print("  X SETUP BROKEN: %s -- the anchor %r is not in %s"
                  % (label, anchor[:50], rel))
            missed.append(label)
            continue
        try:
            path.write_text(mutated, encoding="utf-8")
            _checked, problems = run_checks(root)
        finally:
            path.write_text(original, encoding="utf-8")

        hit = [p for p in problems if p.startswith(rid + ":")]
        if expect == "green":
            # ★ A MUTATION THAT MUST STAY GREEN ★ a reworded comment is not
            #   a defect; a harness that reported "NOT CAUGHT" for it would
            #   be training the reader to expect red for every change.
            if problems:
                print("  X %-56s -> turned RED (it must stay GREEN): %s"
                      % (label, problems[0][:90]))
                missed.append(label)
            else:
                print("  OK %-56s -> stayed GREEN (as it must)" % label)
            continue
        if hit:
            print("  OK %-56s -> %s" % (label, hit[0][:96]))
        else:
            print("  X %-56s -> NOT CAUGHT (the mutation survived)" % label)
            missed.append(label)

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
                    help="mutate the tree and assert each invariant is caught")
    args = ap.parse_args()
    root = Path(args.root) if args.root else _DEFAULT_ROOT

    if not args.reverse:
        instrument = self_check()
        if instrument:
            for p in instrument:
                print("  X the measuring instrument is broken: %s" % p)
            print("BROKEN: the gate cannot measure, so it cannot pass")
            return 1
        print("=== the instrument agrees with hand-computed shapes ===")

    if args.reverse:
        return run_reverse(root)

    checked, problems = run_checks(root)
    for p in problems:
        print("  X " + p)
    print()
    print("=== %d invariant(s) checked ===" % checked)
    if problems:
        print("BROKEN: %d problem(s)" % len(problems))
        return 1
    print("OK: the decay pass reaches every project scope, and it says which one.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
