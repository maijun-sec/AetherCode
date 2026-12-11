#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""THE SKIP LIST MUST PRUNE THE WALK, NOT FILTER ITS RESULT (R493)

THE DEFECT THIS GATE WAS WRITTEN FOR
====================================

Two gates said "skip these directories" and then filtered the RESULT of
``Path.rglob("*")``.  ``rglob`` descends BEFORE the caller ever sees a path,
so the skip list was a filter on the answer, not on the walk: the gate still
crawled every ``node_modules`` and every ``target`` in the repository and
threw the paths away afterwards.

Measured on this repository (2026-12-09): ``scripts/check_mixed_eol.py`` had
been running for 28 minutes and had used 5 seconds of CPU -- it was I/O
bound on two ``node_modules`` trees and 24 ``target`` trees, one file at a
time, on a disk that was busy with somebody else's build.  The same shape
was in ``scripts/check-reader-criterion.py``, whose source roots include the
whole ``aethercode/`` module tree.

=> A gate that takes half an hour is a gate nobody runs -- and the gate
   suite runs every wave, so one slow gate taxes every wave.

=> THE SKIP HAS TO HAPPEN INSIDE THE WALK: the directory list is pruned
   before the walker descends.

★ AND PRUNING THE HEAVY DIRECTORIES WAS NOT ENOUGH ★ the gate still read
21456 files while the repository holds 4096 tracked ones -- 81% of what it
read was not this repository's code: two git SUBMODULE worktrees
(12638 files), this machine's scratch directory, the artifacts of past
releases, and a third-party dataset.  ⇒ ⇒ The walk skips three kinds of
thing, each with its own rule: a directory NAME, a path PREFIX, and a
NESTED REPOSITORY (a directory carrying its own ``.git``).

WHAT THIS GATE MEASURES
  1. both callers walk through the ONE shared helper;
  2. neither of them calls ``rglob`` any more;
  3. the helper PRUNES -- no file under a skipped directory is returned;
  4. the helper still RETURNS the files of ordinary directories (a walk that
     returned nothing would satisfy 3);
  5. the REAL gate, run against a synthetic tree, reports the mixed file in
     an ordinary directory and stays quiet about the ones under the skipped
     directories -- end to end, not by reading the helper's source;
  6. the skip set is written down ONCE -- no caller keeps its own copy.

★ WHY THE BEHAVIOURAL PART MATTERS ★ "the helper has a prune" is a claim
about the source.  "the gate does not look inside ``node_modules``" is a
claim about what the gate DOES.  A gate that only reads source can be
satisfied by a comment; this one runs the gate.

★ AND THE FIXTURE IS CHECKED FIRST ★ a fixture that stopped being a fixture
would make the behavioural claim vacuous (and a gate that passes for the
wrong reason trains people to ignore it).  So the fixture is asserted to be
genuinely mixed BEFORE the gate is run -- and a broken fixture says
"SETUP BROKEN", which is a different sentence from "the gate did not
catch it".

★ COMMENTS ARE STRIPPED ★ both callers explain in their comments what the
old shape was, and that text says ``rglob("*")``.  A gate that reads the
comments as code would report the very fix it is checking for.

THREE STATES, NOT TWO (house rule)
  ``0`` OK            -- every invariant holds.
  ``1`` BROKEN        -- an invariant does not hold.
  ``2`` NOT MEASURED  -- the sources could not be read.  **That is not a
                        pass.**

Usage:
    python -B scripts/check-gate-skip-semantics.py [--root <repo>]
    python -B scripts/check-gate-skip-semantics.py --reverse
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
import importlib
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
except Exception:
    pass

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

HELPER_REL = "scripts/pruned_walk.py"
MIXED_GATE_REL = "scripts/check_mixed_eol.py"
READER_GATE_REL = "scripts/check-reader-criterion.py"
CALLERS = (MIXED_GATE_REL, READER_GATE_REL)

# ★ THE FIXTURE ★ one file that is genuinely mixed (a CRLF line and a bare
# LF line), in five places: an ordinary directory, and four that must be
# skipped -- one by NAME, one by PATH PREFIX, one by being a nested
# repository, and one that is a second skipped name.  ``src/clean.py`` is
# the control: it must NOT be reported.
MIXED_BYTES = ("Copyright (c) 2026 maijun\n"
                "line one\r\n"
                "line two\n").encode("utf-8")
CLEAN_BYTES = ("Copyright (c) 2026 maijun\n"
               "line one\n"
               "line two\n").encode("utf-8")

FIXTURE_FILES = {
    "src/mixed.py": MIXED_BYTES,
    "src/clean.py": CLEAN_BYTES,
    "node_modules/dep/mixed.py": MIXED_BYTES,
    "target/classes/mixed.py": MIXED_BYTES,
    "release/mixed.py": MIXED_BYTES,
    "vendor/repo/mixed.py": MIXED_BYTES,
}
# ★ a nested repository announces itself with a ``.git`` FILE ★ (that is how
# a submodule worktree carries it)
FIXTURE_EXTRA = {
    "vendor/repo/.git": b"gitdir: ../../.git/modules/vendor/repo\n",
}

# the fixture files that must NOT be reported
QUIET = ("node_modules/dep/mixed.py", "target/classes/mixed.py",
         "release/mixed.py", "vendor/repo/mixed.py")
# the fixture files that must be mixed (otherwise the claim is vacuous)
MIXED_FIXTURES = ("src/mixed.py",) + QUIET


# ------------------------------------------------------------------ helpers
def strip_py_comments(src: str) -> str:
    """The CODE of a Python file: no docstrings, no ``#`` comments.

    ★ WHY ★ a comment that says "this used to call ``rglob``" is not a call
    to ``rglob``.  Reading comments as code makes a gate report the fix it
    is checking for.
    """
    out = []
    i = 0
    n = len(src)
    while i < n:
        if src.startswith('"""', i) or src.startswith("'''", i):
            quote = src[i:i + 3]
            j = src.find(quote, i + 3)
            i = n if j < 0 else j + 3
            continue
        if src[i] == "#":
            while i < n and src[i] != "\n":
                i += 1
            continue
        out.append(src[i])
        i += 1
    return "".join(out)


def _read(root: Path, rel: str):
    p = root / rel
    if not p.is_file():
        return None
    try:
        return p.read_text(encoding="utf-8")
    except (OSError, UnicodeDecodeError):
        return None


def _load_helper(root: Path):
    """Import the shared walk FROM THE TREE UNDER TEST.

    ★ THE TREE UNDER TEST IS THE ONE THAT COUNTS ★ the helper has to be
    imported out of the same directory the gate lives in, otherwise a
    reverse check would mutate a file that nothing reads.
    """
    scripts = root / "scripts"
    if not scripts.is_dir():
        return None
    if str(scripts) not in sys.path:
        sys.path.insert(0, str(scripts))
    name = "pruned_walk"
    for mod in list(sys.modules):
        if mod == name or mod.startswith(name + "."):
            del sys.modules[mod]
    try:
        return importlib.import_module(name)
    except Exception:
        return None


def _build_fixture(base: Path) -> Path:
    """The synthetic tree: a mixed file in an ordinary directory and in four
    that must be skipped."""
    for rel, data in FIXTURE_FILES.items():
        p = base / rel
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_bytes(data)
    for rel, data in FIXTURE_EXTRA.items():
        p = base / rel
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_bytes(data)
    return base


def _is_genuinely_mixed(data: bytes) -> bool:
    crlf = data.count(b"\r\n")
    lf = data.count(b"\n") - crlf
    return bool(crlf and lf)


# ------------------------------------------------------------------ checks
def run_checks(root: Path):
    """-> (checked, problems)"""
    problems = []
    checked = 0

    # ── the sources must be readable at all ────────────────────────────
    helper_raw = _read(root, HELPER_REL)
    mixed_raw = _read(root, MIXED_GATE_REL)
    reader_raw = _read(root, READER_GATE_REL)
    if helper_raw is None or mixed_raw is None or reader_raw is None:
        return 0, ["NOT MEASURED: cannot read %s / %s / %s"
                   % (HELPER_REL, MIXED_GATE_REL, READER_GATE_REL)]

    helper_src = strip_py_comments(helper_raw)
    mixed_src = strip_py_comments(mixed_raw)
    reader_src = strip_py_comments(reader_raw)

    # ── I1: one shared walk ───────────────────────────────────────────
    checked += 1
    for rel, src in ((MIXED_GATE_REL, mixed_src), (READER_GATE_REL, reader_src)):
        if "pruned_walk" not in src:
            problems.append(
                "1. %s does not walk through the shared helper -- the skip "
                "list has to be ONE list, or the two gates drift apart" % rel)

    # ── I2: no rglob left behind ──────────────────────────────────────
    checked += 1
    for rel, src in ((MIXED_GATE_REL, mixed_src), (READER_GATE_REL, reader_src)):
        if "rglob(" in src:
            problems.append(
                "2. %s still calls `rglob(` -- that descends BEFORE the "
                "caller sees the path, so the skip list stays a filter on "
                "the result instead of a prune of the walk" % rel)

    # ── I6: the skip set is written down once ─────────────────────────
    checked += 1
    if helper_src.count("SKIP_DIRS = frozenset(") != 1:
        problems.append(
            "6. the shared skip set is not defined exactly once in %s -- "
            "either it moved or it was copied" % HELPER_REL)
    if helper_src.count("SKIP_PATHS = (") != 1:
        problems.append(
            "6. the shared path list is not defined exactly once in %s -- "
            "either it moved or it was copied" % HELPER_REL)
    for rel, src in ((MIXED_GATE_REL, mixed_src), (READER_GATE_REL, reader_src)):
        if ("SKIP_DIRS = frozenset(" in src or "SKIP_DIRS = {" in src
                or "SKIP_PATHS = (" in src):
            problems.append(
                "6. %s defines its own skip set -- a second copy of the list "
                "is a second thing that can drift" % rel)

    # ── I3: the helper prunes ─────────────────────────────────────────
    checked += 1
    helper = _load_helper(root)
    if helper is None:
        return checked, problems + ["NOT MEASURED: %s could not be imported"
                                    % HELPER_REL]
    with tempfile.TemporaryDirectory(prefix="gate-skip-fixture-") as tmp:
        tree = _build_fixture(Path(tmp) / "tree")
        got = {p.relative_to(tree).as_posix()
               for p in helper.pruned_files(tree)}
        for quiet in QUIET:
            if quiet in got:
                problems.append(
                    "3. the walk returned %s -- the skip list is not pruning "
                    "the walk" % quiet)

    # ── I4: the helper still returns ordinary files ──────────────────
    checked += 1
    if "src/mixed.py" not in got or "src/clean.py" not in got:
        problems.append(
            "4. the walk did not return the ordinary files -- a walk that "
            "returns nothing would satisfy the rule above")

    # ── I5: the REAL gate, on the synthetic tree ──────────────────────
    checked += 1
    # ★ THE FIXTURE FIRST ★ a fixture that is not mixed would make the
    #   whole claim vacuous -- so say so, and say it differently from a
    #   gate failure.
    for rel in MIXED_FIXTURES:
        if not _is_genuinely_mixed(FIXTURE_FILES[rel]):
            return checked, problems + [
                "SETUP BROKEN: the fixture file %s is not mixed -- the "
                "behavioural claim below would be vacuous" % rel]
    with tempfile.TemporaryDirectory(prefix="gate-skip-run-") as tmp:
        tree = _build_fixture(Path(tmp) / "tree")
        gate = root / MIXED_GATE_REL
        try:
            p = subprocess.run(
                [sys.executable, "-B", str(gate), str(tree)],
                capture_output=True, text=True, encoding="utf-8",
                errors="replace", timeout=600)
        except (OSError, subprocess.TimeoutExpired) as exc:
            return checked, problems + [
                "NOT MEASURED: %s could not be run: %s" % (MIXED_GATE_REL, exc)]
        out = (p.stdout or "") + (p.stderr or "")
        reported = set()
        for line in out.splitlines():
            stripped = line.strip()
            for prefix in ("src/", "node_modules/", "target/", "release/",
                           "vendor/"):
                if stripped.startswith(prefix):
                    reported.add(stripped.split(":")[0].strip())
        if p.returncode != 1:
            problems.append(
                "5. the gate did not report the mixed file (exit %d) -- the "
                "fixture is broken or the gate stopped looking: %s"
                % (p.returncode, out.strip()[:200]))
        if "src/mixed.py" not in reported:
            problems.append(
                "5. the gate did not report the mixed file in the ordinary "
                "directory -- it is not looking where it should")
        if "src/clean.py" in reported:
            problems.append(
                "5. the gate reported a clean file -- it is not measuring "
                "mixed line endings")
        for quiet in QUIET:
            if quiet in reported:
                problems.append(
                    "5. the gate reported %s -- it walked into a directory it "
                    "said it would skip" % quiet)

    # ── I7: the gate measured something ───────────────────────────────
    checked += 1
    for rel, src in ((HELPER_REL, helper_raw), (MIXED_GATE_REL, mixed_raw),
                     (READER_GATE_REL, reader_raw)):
        if len(src.strip()) < 400:
            problems.append("%s looks empty -- the search scope is wrong" % rel)

    return checked, problems


# ------------------------------------------------------------------ reverse
REVERSE_MUTATIONS = [
    ("1. the walk stops pruning (the skip becomes a filter again)",
     HELPER_REL,
     "        dirnames[:] = keep\n",
     "        dirnames[:] = dirnames\n"),
    ("2. a caller goes back to rglob",
     READER_GATE_REL,
     "        for p in pruned_walk.pruned_files(root, suffixes=TEXT_EXT):\n",
     '        for p in root.rglob("*"):\n'),
    ("3. the skip set loses node_modules",
     HELPER_REL,
     '    "node_modules",\n',
     ""),
    ("4. the walk returns nothing at all",
     HELPER_REL,
     "    for dirpath, dirnames, filenames in os.walk(base):\n",
     "    for dirpath, dirnames, filenames in []:\n"),
    ("5. a caller keeps its own copy of the skip list",
     READER_GATE_REL,
     "import pruned_walk\n",
     'import pruned_walk\n\nSKIP_DIRS = frozenset({"node_modules"})\n'),
    ("6. the nested-repository rule is dropped",
     HELPER_REL,
     "            if _is_nested_repo(child):\n                continue\n",
     "            if False:\n                continue\n"),
    ("7. the path list loses the release directory",
     HELPER_REL,
     '    "release/",         # the artifacts of past releases (untracked)\n',
     ""),
    ("8. the wording of the helper's docstring changes (MUST STAY GREEN)",
     HELPER_REL,
     "THE ONE PRUNED WALK (R493)",
     "THE ONE WALK (R493)"),
]


def run_reverse(root: Path):
    print("reverse checks: each mutation must turn the gate RED, except the "
          "one marked MUST STAY GREEN")
    print()
    missed = []
    with tempfile.TemporaryDirectory(prefix="gate-skip-rev-") as tmp:
        base = Path(tmp) / "tree"
        for rel in (HELPER_REL, MIXED_GATE_REL, READER_GATE_REL):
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
            if "MUST STAY GREEN" in label:
                if problems:
                    print("  X %-58s -> turned RED (it must stay GREEN): %s"
                          % (label, problems[0][:90]))
                    missed.append(label)
                else:
                    print("  OK %-58s -> stayed GREEN (as it must)" % label)
            elif problems:
                print("  OK %-58s -> %d problem(s): %s"
                      % (label, len(problems), problems[0][:90]))
            else:
                print("  X %-58s -> NOT CAUGHT (the mutation survived)" % label)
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
        print("BROKEN: %d problem(s) out of %d invariant(s)"
              % (len(problems), checked))
        return 1
    print("checked %d invariant(s)" % checked)
    print("OK: the skip list prunes the walk -- one shared walk, no rglob, "
          "and the gate itself stays out of the directories it skips.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
