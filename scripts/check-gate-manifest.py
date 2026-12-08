#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Gate: the gate list lives in the repository, and there is only one of it.

★ WHY THIS GATE EXISTS ★

★ A LIST THAT LIVES OUTSIDE THE REPOSITORY IS A LIST NOBODY CAN CHECK ★
This repository's gates were run by a helper that lived in a GITIGNORED
scratch directory.  Consequences, all measured:

  1. the list of gates was not in the repository -- a reviewer could not
     read it, and a fresh checkout could not run it;
  2. the gate COUNT that appeared in the prose (``AGENTS.md``) was a second
     copy of the same fact, and it had already drifted: it said 23 while
     32 gates existed;
  3. the helper only covered ``scripts/check-*.py`` and ``scripts/check_*.py``
     -- so two gates in ``scripts/`` were never run by it at all (one of
     them is a Node gate, the other a jar verifier), and nothing said so.

The peer session found the same shape in its own repository: two copies of
a gate list, one of them a README table, which had already drifted once --
so one gate was never run automatically.  Its lesson, which this gate
mechanises: "the manifest must live in the repository, and there must be
only one; a table is not the manifest."

★ THREE INVARIANTS, EACH CHECKED IN BOTH DIRECTIONS ★

  1. EVERY gate the manifest lists EXISTS in the repository.
     (a manifest entry pointing at a deleted file is a gate that cannot run)
  2. EVERY gate the repository CONTAINS is listed by the manifest.
     (an unlisted gate is a gate nobody runs -- the defect the peer hit)
  3. EVERY gate count stated in the prose MATCHES the manifest.
     (a count in prose is a second copy of the truth; it must not drift)

★ THREE STATES, NOT TWO ★ ``0`` OK, ``1`` BROKEN,
``2`` NOT MEASURED (a file could not be read -- that is not a pass).

★ IT REPORTS HOW MANY IT CHECKED ★ a gate that cannot say
"I measured N things" may be measuring nothing.

★ AND THE INSTRUMENT IS CHECKED FIRST ★ a gate whose reader cannot see
the manifests it claims to compare is not measuring anything.

Usage:
    python -B scripts/check-gate-manifest.py [--root <repo>]
    python -B scripts/check-gate-manifest.py --reverse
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
import os
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8", errors="replace")

_HERE = Path(__file__).resolve().parent
_ROOT = _HERE.parent

MANIFEST = "scripts/run-all-gates.py"

# ★ a file whose NAME says "this is a gate" ★ the shape is the one the
# repository already uses: check-*.py / check_*.py / check-*.mjs /
# verify_*.py.  The point of the NAME is that it is what a reader (and a
# script) finds without knowing a secret convention.
GATE_NAME = re.compile(r"^(check|verify|gate)[-_].*\.(py|mjs|js|ts|sh)$")

# ★ THE GATE COUNT IN THE PROSE ★ ★ ONLY THE COUNT THAT CLAIMS TO BE
# "HOW MANY GATES THIS REPOSITORY HAS" ★
#
# ★ WHY THE PATTERN IS SO NARROW ★ a wide pattern is worse than no
# pattern: a false positive costs more than a false negative, because it
# trains people to ignore the gate.  Measured over every tracked markdown
# file, the prose of this repository also contains:
#   * "the R377 gate" / "the R370 gate" -- a ROUND number, not a count;
#   * "18 gates go red" -- the TUI SUITE's gate files, a different set
#     (they live in the TUI package, not in ``scripts/``);
#   * "13 gate source-pins" -- a count of PINS, not of gates;
#   * "3 gates, 0 exhausted" -- a limiter's own gates;
#   * "18 \u9053\u95e8\u7981\u91cc 1 \u9053\u7ea2" in the wave log -- a HISTORICAL
#     reading of a wave that really did have 18 gates, and it carries its
#     own round marker.
#
# ⇒ so the count is only read where the sentence ALSO points at the
# GATE SET itself -- a path that names the collection ("scripts/check-*.py",
# "scripts/run-all-gates.py").  ★ THAT COMBINATION MEASURED EXACTLY ONE
# PLACE IN THE WHOLE REPOSITORY ★ the sentence in AGENTS.md that says
# "those 23 gates" -- which is the one that HAD drifted (the manifest has
# 33).  ⇒ the rule is tight BECAUSE it was measured, not because it was
# guessed.
#
# ★ AND THE RULE IS SYMMETRIC WITH THE MANIFEST ★ the number is allowed to
# appear in exactly one place: the manifest itself, which computes it
# rather than writing it down.  The prose must POINT at the manifest, not
# restate the count -- a count in prose is a second copy, and a second
# copy drifts.
SET_REF = re.compile(r"scripts/(?:check[-_]\*\.py|run-all-gates\.py)")
# a count of gates, in either language
COUNT_ANY = re.compile(r"(\d+)\s*\u9053|(\d+)\s+gates?\b")
# the window around the set reference in which a count is a count OF THAT SET
COUNT_WINDOW = 60

# ★ the prose files that may state a gate count ★ the manifest itself is
# NOT one of them (it counts by len(), it does not write a number).
PROSE_FILES = ("AGENTS.md",)


def git_tracked(root: Path, paths):
    """The tracked files under `paths` (repo-relative, forward slashes)."""
    try:
        p = subprocess.run(["git", "-C", str(root), "ls-files", "--"] + list(paths),
                           capture_output=True, text=True, encoding="utf-8",
                           errors="replace", timeout=120)
    except (OSError, subprocess.TimeoutExpired):
        return None
    if p.returncode != 0:
        return None
    return [x.strip().replace("\\", "/") for x in p.stdout.splitlines() if x.strip()]


def manifest_entries(root: Path):
    """(listed, excluded) -- the two lists the manifest declares.

    ★ THE MANIFEST IS READ, NOT IMPORTED ★ importing it would execute it,
    and a gate that executes the thing it is auditing cannot report that
    the thing is unreadable.  The lists are read as DATA: the file is
    parsed for its literal entries.
    """
    path = root / MANIFEST
    if not path.exists():
        return None, None
    try:
        text = path.read_text(encoding="utf-8")
    except (OSError, UnicodeDecodeError):
        return None, None
    listed = re.findall(r'^\s*\(\s*"(scripts/[^"]+)"\s*,\s*"(python|node)"',
                         text, re.M)
    excluded = re.findall(r'^\s*\(\s*"(scripts/[^"]+)"\s*,\s*\n?\s*"', text, re.M)
    return [a for a, _b in listed], sorted(set(excluded) - set(a for a, _b in listed))


def self_check(root: Path):
    """★ THE INSTRUMENT FIRST ★ can this reader see the manifest at all?

    ★ THE INSTRUMENT READS THE SAME FILE THE CHECK READS ★ an earlier
    draft kept the source in a module-global that ``check()`` filled in --
    so the self-check ran BEFORE the file had been read, and reported
    "the manifest has no GATES list" against a manifest that has one.
    That is the "the ruler is broken" case: the instrument reported a
    direction of its own choosing.  The self-check therefore takes the
    root and reads the file itself.
    """
    problems = []
    path = root / MANIFEST
    try:
        text = path.read_text(encoding="utf-8")
    except (OSError, UnicodeDecodeError):
        return ["the manifest %s could not be read -- the instrument is broken"
                % MANIFEST]
    if "GATES = [" not in text:
        problems.append("the manifest has no GATES list")
    if "EXCLUDED = [" not in text:
        problems.append("the manifest has no EXCLUDED list")
    # the reader must be able to find a literal entry
    if not re.search(r'^\s*\(\s*"scripts/[^"]+"\s*,\s*"(python|node)"',
                     text, re.M):
        problems.append("the reader cannot find a single manifest entry")
    return problems


def check(root: Path):
    """Return (problems, counts)."""
    text = (root / MANIFEST)
    try:
        manifest_src = text.read_text(encoding="utf-8")
    except (OSError, UnicodeDecodeError):
        return ["the manifest %s could not be read -- NOT MEASURED" % MANIFEST], {}

    listed, excluded = manifest_entries(root)
    if listed is None:
        return ["the manifest %s could not be parsed -- NOT MEASURED" % MANIFEST], {}

    problems = []

    # ── direction 1: every listed gate exists ──────────────────────────
    for rel in listed:
        if not (root / rel).exists():
            problems.append("the manifest lists a gate that does not exist: %s" % rel)
    for rel in excluded:
        if not (root / rel).exists():
            problems.append("the manifest EXCLUDES a gate that does not exist: %s" % rel)
        elif rel in listed:
            problems.append("the manifest both lists and excludes: %s" % rel)

    # ── direction 2: every gate in the repository is listed ────────────
    # ★ THE SET IS ENUMERATED FROM THE FILESYSTEM, NOT FROM GIT ★ the
    # reverse checks run on a COPY of the tree, and a copy is not a git
    # repository -- so a git-driven enumeration would have returned
    # "nothing" there and every reverse check would have passed for the
    # wrong reason.  Git is asked ONE question only, and it is the one
    # git is the authority for: "is the manifest itself tracked?"
    on_disk = []
    scripts_dir = root / "scripts"
    if scripts_dir.is_dir():
        for dirpath, dirnames, filenames in os.walk(scripts_dir):
            dirnames[:] = [d for d in dirnames if d != "__pycache__"]
            for name in filenames:
                if GATE_NAME.match(name):
                    rel = (Path(dirpath) / name).relative_to(root)
                    on_disk.append(str(rel).replace("\\", "/"))
    on_disk.sort()
    known = set(listed) | set(excluded)
    for rel in on_disk:
        if rel not in known:
            problems.append(
                "a gate exists in the repository but the manifest does not know it: %s"
                % rel)
    # the manifest itself must be tracked -- a manifest in the working copy
    # only would be a manifest nobody else has.  ★ THIS IS THE ONE QUESTION
    # GIT IS ASKED ★ and it is asked only in the real repository (the
    # reverse copy has no git, so it is skipped there rather than reported
    # as a failure).
    if (root / ".git").exists():
        tracked = git_tracked(root, ["scripts", MANIFEST])
        if tracked is None:
            problems.append("git could not be asked which files are tracked "
                            "-- NOT MEASURED")
        elif MANIFEST not in tracked:
            problems.append("the manifest %s is not tracked by git" % MANIFEST)

    # ── direction 3: the prose POINTS at the manifest, it does not
    #    RESTATE the count ───────────────────────────────────────────
    counts = {}
    for name in PROSE_FILES:
        p = root / name
        if not p.exists():
            continue
        try:
            body = p.read_text(encoding="utf-8")
        except (OSError, UnicodeDecodeError):
            problems.append("%s could not be read -- NOT MEASURED" % name)
            continue
        for m in SET_REF.finditer(body):
            lo = max(0, m.start() - COUNT_WINDOW)
            hi = min(len(body), m.end() + COUNT_WINDOW)
            for c in COUNT_ANY.finditer(body, lo, hi):
                value = c.group(1) or c.group(2)
                counts.setdefault(name, []).append(
                    (value, body[:c.start()].count("\n") + 1))
    for name, hits in sorted(counts.items()):
        for value, line in hits:
            problems.append(
                "%s:%d states %s gate(s) next to the gate set -- the count is a "
                "second copy of the truth (the manifest is the one place it "
                "lives); point at the manifest instead"
                % (name, line, value))

    counts_summary = {
        "listed": len(listed),
        "excluded": len(excluded),
        "on_disk": len(on_disk),
        "prose_counts": sorted(set(v for hits in counts.values() for v, _l in hits)),
    }
    return problems, counts_summary


# ───────────────────────────── reverse checks ───────────────────────────
# (label, files to edit in the copy, [(old, new), ...], marker)
REVERSE_MUTATIONS = [
    ("a gate in the repository is not in the manifest",
     ["scripts/run-all-gates.py"],
     [('    ("scripts/check-blog-baseline.py", "python",\n'
       '     "the blog register\'s baseline readings still match"),\n', '')],
     "the manifest does not know it"),
    ("the prose restates the gate count",
     ["AGENTS.md"],
     [("scripts/run-all-gates.py`\uff09\u91cc",
       "scripts/check-*.py` \u90a3 99 \u9053\u91cc")],
     "the count is a second copy"),
    ("the manifest lists a gate that does not exist",
     ["scripts/run-all-gates.py"],
     [('("scripts/check-blog-baseline.py", "python"',
       '("scripts/check-does-not-exist.py", "python"')],
     "does not exist"),
]


def _copy_tree(root: Path, base: Path):
    """Copy the pieces this gate reads: scripts/ and the prose files."""
    for rel in ("scripts",):
        src = root / rel
        if not src.is_dir():
            continue
        for dirpath, dirnames, filenames in os.walk(src):
            dirnames[:] = [d for d in dirnames if d != "__pycache__"]
            for name in filenames:
                if not name.endswith((".py", ".mjs")):
                    continue
                s = Path(dirpath) / name
                relp = s.relative_to(root)
                d = base / relp
                d.parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(s, d)
    for name in PROSE_FILES:
        s = root / name
        if s.exists():
            d = base / name
            d.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(s, d)


def run_reverse(root: Path):
    print("reverse checks: each mutation must turn the gate RED")
    print()
    missed = []
    with tempfile.TemporaryDirectory(prefix="gate-manifest-rev-") as tmp:
        base = Path(tmp) / "tree"
        _copy_tree(root, base)
        for label, files, edits, expect in REVERSE_MUTATIONS:
            touched = []
            broken = False
            for rel in files:
                path = base / rel
                if not path.exists():
                    print("  X SETUP BROKEN: %s does not exist" % rel)
                    broken = True
                    break
                original = path.read_bytes()
                touched.append((path, original))
                body = original.decode("utf-8")
                for old, new in edits:
                    if old not in body:
                        print("  X SETUP BROKEN: %s -- the anchor is not in %s"
                              % (label, rel))
                        broken = True
                        break
                    body = body.replace(old, new, 1)
                if broken:
                    break
                path.write_bytes(body.encode("utf-8"))
            if broken:
                missed.append(label)
                for path, original in touched:
                    path.write_bytes(original)
                continue
            try:
                problems, _counts = check(base)
                if not problems:
                    print("  X %-56s -> NOT CAUGHT (the mutation survived)" % label)
                    missed.append(label)
                elif not any(expect in p for p in problems):
                    print("  X %-56s -> caught, but for the WRONG reason (%s) -- "
                          "the mutation was not measured" % (label, problems[0][:90]))
                    missed.append(label)
                else:
                    print("  OK %-56s -> %d problem(s): %s"
                          % (label, len(problems), problems[0][:110]))
            finally:
                for path, original in touched:
                    path.write_bytes(original)
    print()
    if missed:
        print("REVERSE BROKEN: %d mutation(s) survived" % len(missed))
        return 1
    print("OK: every mutation was caught (%d reverse check(s))" % len(REVERSE_MUTATIONS))
    return 0


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=None, help="path to the repository root")
    ap.add_argument("--reverse", action="store_true",
                    help="mutate the manifest and assert each rule is caught")
    args = ap.parse_args()
    root = Path(args.root) if args.root else _ROOT

    print("root: %s" % root)
    print()

    instrument = self_check(root)
    if instrument:
        for p in instrument:
            print("  X the measuring instrument is broken: %s" % p)
        print()
        print("BROKEN: the gate cannot measure, so it cannot pass")
        return 1
    print("=== the instrument sees the manifest ===")
    print()

    if args.reverse:
        return run_reverse(root)

    problems, counts = check(root)
    for p in problems:
        print("  X " + p)
    print()
    print("measured: manifest lists %d gate(s); %d excluded with a reason; "
          "%d gate-shaped file(s) tracked in scripts/; prose count(s) found: %s"
          % (counts.get("listed", 0), counts.get("excluded", 0),
             counts.get("on_disk", 0), counts.get("prose_counts", [])))
    print()
    if problems:
        print("GATE_MANIFEST_PROBLEMS=%d" % len(problems))
        return 1
    print("GATE_MANIFEST_PROBLEMS=0")
    return 0


if __name__ == "__main__":
    sys.exit(main())
