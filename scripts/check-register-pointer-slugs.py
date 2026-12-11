#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""EVERY §7.2 POINTER CARRIES THE SLUG OF THE ROW IT NAMES (R496)

THE DEFECT THIS GATE WAS WRITTEN FOR
====================================

§7.2 row 151 recorded it: "a pointer can resolve and still point at the
wrong row".  A row NUMBER is a POSITION -- it says WHERE, never WHAT.  The
mechanical half of the old check ("the row exists") was already closed; the
other half ("the row is the one the sentence means") was left to a human
re-read, because prose against prose has no decidable shape.

THE RULING
==========

A coordinate needs TWO components: an IDENTITY and a POSITION.  So every
pointer now names the slug of the row it names:

    §7.2 第 123 行（`permission-6-risk-gate-verdict-blind`）
    §7.2 row 123 (`permission-6-risk-gate-verdict-blind`)

⇒ ⇒ NOW TWO THINGS ARE MECHANICALLY CHECKABLE:

  1. the slug exists;
  2. the row the NUMBER names carries exactly that slug.

⇒ ⇒ A pointer that drifts -- a row renumbered, a slug edited, a number
typed wrong -- goes red.  The re-read of every pointer in this round
found two that were wrong; the gate keeps the rest from rotting.

★ WHAT IS STILL A HUMAN'S ★ "does this sentence mean that row" stays a
re-read.  This gate does not pretend to judge it; it makes the drift
visible instead of silent.

★ THE EXEMPTIONS ★ three pointers are quotes of text that must stay as it
is.  They are EXACT STRINGS -- not per file, not per line: an exemption
keyed by anything weaker turns into a hole.

THREE STATES, NOT TWO (house rule)
===================================

  ``0`` OK            -- every invariant holds.
  ``1`` BROKEN        -- an invariant does not hold.
  ``2`` NOT MEASURED  -- the sources could not be read.  **That is not a
                        pass.**

Usage:
    python -B scripts/check-register-pointer-slugs.py [--root <repo>]
    python -B scripts/check-register-pointer-slugs.py --reverse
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
import sys
from pathlib import Path

try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
except Exception:
    pass

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

REGISTER_REL = "doc/tech-docs/blog-gap-status-2026-12-05.md"
BACKLOG_REL = "doc/tech-docs/gap-register-r419-backlog.md"

ROW_RE = re.compile(r"^\|\s*(\d+)\s*\|")
PTR_RE = re.compile(
    r"§7\.2\s*(第\s*(\d+)\s*[行条]|row\s*(\d+))(\s*(?:（|`|\()\s*`([a-z0-9][a-z0-9\-]*)`)?")
SLUG_CELL_RE = re.compile(r"`([a-z0-9][a-z0-9\-]*)`\s*$")

# ★ THE EXEMPTION LIST -- EXACT STRINGS ★ three pointers are quotes.
EXEMPTIONS = [
    # the quoted sentence inside row 151 -- it quotes the backlog verbatim
    "「⇒ that is now REGISTERED as its own row (§7.2 row 130)」",
    # the sentence that describes the very mistake this round fixes
    '"§7.2 row 130" for a row that was numbered 129',
    # a quoted example of the convention
    '("§7.2 row 79")',
    # ★ R496: the quotes inside row 151 -- the OLD shape (a bare row
    #   number) and two of the wrong pointers it names.  A quotation
    #   has no slug to carry: a slug there would be a lie.
    "（`§7.2 第 130 行`）",
    "「授权存储这一半仍然开着，记在 §7.2 第 123 条」",
    "「授权存储既没有产生方也没有读者（那一半记在 §7.2 row 123）」",
]


def read(root, rel):
    p = root / rel
    if not p.is_file():
        return None
    try:
        return p.read_text(encoding="utf-8")
    except OSError:
        return None


def split_cells(line):
    """Split a GFM table row into its cells (honours \\| escapes)."""
    inner = line.strip()
    if inner.startswith("|"):
        inner = inner[1:]
    if inner.endswith("|"):
        inner = inner[:-1]
    cells, cur, i = [], [], 0
    while i < len(inner):
        ch = inner[i]
        if ch == "\\" and i + 1 < len(inner) and inner[i + 1] == "|":
            cur.append(inner[i:i + 2])
            i += 2
            continue
        if ch == "|":
            cells.append("".join(cur).strip())
            cur = []
            i += 1
            continue
        cur.append(ch)
        i += 1
    cells.append("".join(cur).strip())
    return cells


def section_slugs(register_text):
    """row number -> slug, read from the §7.2 table."""
    lines = register_text.split("\n")
    start = None
    for i, l in enumerate(lines):
        if l.startswith("### 7.2 "):
            start = i
            break
    if start is None:
        return None
    end = len(lines)
    for i in range(start + 1, len(lines)):
        if lines[i].startswith("## "):
            end = i
            break
    # ★ R497: the table grew a sixth column, so the slug is no longer the LAST
    #   cell.  Read the HEADER and take the column NAMED "slug" -- a hardcoded
    #   index would be a second copy of the table's shape, and it would rot the
    #   next time a column is added.
    slug_idx = None
    for l in lines[start:end]:
        if l.startswith("| #"):
            for k, c in enumerate(split_cells(l)):
                if c == "slug":
                    slug_idx = k
                    break
            break
    if slug_idx is None:
        return None
    out = {}
    for l in lines[start:end]:
        m = ROW_RE.match(l)
        if not m:
            continue
        num = int(m.group(1))
        if num in out:
            continue
        cells = split_cells(l)
        if len(cells) <= slug_idx:
            continue
        sm = SLUG_CELL_RE.search(cells[slug_idx])
        if sm:
            out[num] = sm.group(1)
    return out


def pointer_slugs(text):
    """Every pointer in the text, with the slug it carries (or None)."""
    out = []
    for m in PTR_RE.finditer(text):
        num = int(m.group(2) or m.group(3))
        slug = m.group(5)
        # is this occurrence inside an exemption?
        exempt = False
        for ex in EXEMPTIONS:
            i = text.find(ex)
            while i >= 0:
                if i <= m.start() < i + len(ex):
                    exempt = True
                    break
                i = text.find(ex, i + 1)
            if exempt:
                break
        out.append((num, slug, exempt, m.group(0)))
    return out


# ---------------------------------------------------------------- the checks
def run_checks(root):
    problems = []
    checked = 0

    register = read(root, REGISTER_REL)
    backlog = read(root, BACKLOG_REL)
    if register is None:
        problems.append("not-measured: %s could not be read" % REGISTER_REL)
    if backlog is None:
        problems.append("not-measured: %s could not be read" % BACKLOG_REL)
    if problems:
        return checked, problems

    slugs = section_slugs(register)
    if not slugs:
        problems.append("not-measured: the §7.2 table could not be read -- the "
                        "gate cannot compare a pointer against a row")
        return checked, problems

    all_pointers = []
    for label, text in (("register", register), ("backlog", backlog)):
        for num, slug, exempt, raw in pointer_slugs(text):
            all_pointers.append((label, num, slug, exempt, raw))

    # --- 1. every pointer names a slug -----------------------------------
    checked += 1
    missing = [(label, num, raw) for label, num, slug, exempt, raw in all_pointers
               if not exempt and not slug]
    if missing:
        problems.append(
            "every-pointer-names-a-slug: %d pointer(s) name a row but not its "
            "slug -- a row number is a POSITION, and a position alone can "
            "drift silently: %s"
            % (len(missing),
               ", ".join("%s §7.2 %s" % (label, raw) for label, _, raw in missing[:6])))

    # --- 2. the slug exists ----------------------------------------------
    checked += 1
    unknown = [(label, num, slug) for label, num, slug, exempt, raw in all_pointers
               if slug and slug not in set(slugs.values())]
    if unknown:
        problems.append(
            "the-slug-exists: %d pointer(s) name a slug that is not in the "
            "§7.2 table: %s"
            % (len(unknown),
               ", ".join("%s %s" % (label, slug) for label, _, slug in unknown[:6])))

    # --- 3. the number and the slug agree --------------------------------
    checked += 1
    mismatched = []
    for label, num, slug, exempt, raw in all_pointers:
        if exempt or not slug:
            continue
        actual = slugs.get(num)
        if actual is None:
            mismatched.append("%s §7.2 %d names %s but there is no row %d"
                              % (label, num, slug, num))
        elif actual != slug:
            mismatched.append("%s §7.2 %d names %s but row %d is %s"
                              % (label, num, slug, num, actual))
    if mismatched:
        problems.append(
            "the-number-and-the-slug-agree: %d pointer(s) point at a row that "
            "is not the one they name: %s"
            % (len(mismatched), "; ".join(mismatched[:6])))

    # --- 4. the exemptions are still needed ------------------------------
    checked += 1
    both = register + "\n" + backlog
    stale = [ex for ex in EXEMPTIONS if ex not in both]
    if stale:
        problems.append(
            "the-exemptions-are-still-needed: %d exemption(s) no longer match "
            "anything -- a stale exemption is a hole that outlives its reason: "
            "%s" % (len(stale), "; ".join(ex[:50] for ex in stale)))
    used = set()
    for label, num, slug, exempt, raw in all_pointers:
        if exempt:
            used.add(raw)
    if len(EXEMPTIONS) > 8:
        problems.append(
            "the-exemptions-are-still-needed: there are %d exemptions -- the "
            "list is an exact-string allow-list, and a long one is a hole"
            % len(EXEMPTIONS))

    # --- 5. the measure is not vacuous -----------------------------------
    checked += 1
    with_slug = [p for p in all_pointers if p[2]]
    if len(all_pointers) < 20:
        problems.append(
            "the-measure-is-not-vacuous: only %d pointer(s) were found -- the "
            "gate would pass on a document that had no pointers at all"
            % len(all_pointers))
    if len(with_slug) < 20:
        problems.append(
            "the-measure-is-not-vacuous: only %d pointer(s) carry a slug"
            % len(with_slug))

    return checked, problems


# -------------------------------------------------------------- the self-check
def self_check():
    """The measuring instrument must be checked before its verdict counts."""
    problems = []
    sample = "见 §7.2 第 123 行（`permission-6-risk-gate-verdict-blind`）"
    got = pointer_slugs(sample)
    if not got or got[0][1] != "permission-6-risk-gate-verdict-blind":
        problems.append("the gauge cannot read a slug off a Chinese pointer")
    sample2 = "see §7.2 row 123 (`permission-6-risk-gate-verdict-blind`)"
    got2 = pointer_slugs(sample2)
    if not got2 or got2[0][1] != "permission-6-risk-gate-verdict-blind":
        problems.append("the gauge cannot read a slug off an English pointer")
    if pointer_slugs("见 §7.2 第 123 行")[0][1] is not None:
        problems.append("the gauge invents a slug that is not there")
    return problems


# ------------------------------------------------------------------ reverse
# (label, the rule it must trip, the file, the payload, how, replacement, expect)
REVERSE_MUTATIONS = [
    ("1. a pointer names another row's slug",
     "the-number-and-the-slug-agree", REGISTER_REL,
     "§7.2 第 123 行（`permission-6-risk-gate-verdict-blind`）",
     "replace",
     "§7.2 第 123 行（`permission-15-the-grants-store-never-reaches-the-runtime`）",
     "red"),
    ("2. a pointer's row number drifts",
     "the-number-and-the-slug-agree", REGISTER_REL,
     "§7.2 第 156 行（`permission-15-the-grants-store-never-reaches-the-runtime`）",
     "replace",
     "§7.2 第 157 行（`permission-15-the-grants-store-never-reaches-the-runtime`）",
     "red"),
    ("3. every pointer of one row loses its slug",
     "every-pointer-names-a-slug", REGISTER_REL,
     "（`permission-15-the-grants-store-never-reaches-the-runtime`）", "remove_all", "",
     "red"),
    ("4. an exemption stops matching",
     "every-pointer-names-a-slug", BACKLOG_REL,
     '"§7.2 row 130" for a row that was numbered 129', "replace",
     '"§7.2 row 131" for a row that was numbered 129', "red"),
    ("5. a row's slug is renamed",
     "the-number-and-the-slug-agree", REGISTER_REL,
     "| `permission-6-risk-gate-verdict-blind` |", "replace",
     "| `permission-6-risk-gate-verdict-blind-renamed` |", "red"),
    ("6. the pointer's prose is reworded (MUST STAY GREEN)",
     "reword", REGISTER_REL,
     "这一半仍然开着", "replace", "这一半依旧开着", "green"),
]


def _mutate(text, payload, how, replacement):
    if how == "replace":
        if payload not in text:
            return None
        return text.replace(payload, replacement, 1)
    if how == "remove":
        if payload not in text:
            return None
        return text.replace(payload, replacement, 1)
    if how == "remove_all":
        # ★ EVERY occurrence ★ one slug can be named by several pointers, so
        #   removing only the first one would leave the others carrying it --
        #   and the mutation would "survive" for the wrong reason.
        if payload not in text:
            return None
        return text.replace(payload, replacement)
    raise AssertionError("unknown mutation kind %r" % how)


def run_reverse(root):
    print("reverse checks: each mutation must turn the gate RED")
    print()

    missed = []
    for label, rid, rel, payload, how, replacement, expect in REVERSE_MUTATIONS:
        path = root / rel
        if not path.is_file():
            print("  X SETUP BROKEN: %s -- %s is not there" % (label, rel))
            missed.append(label)
            continue
        original = path.read_bytes()
        try:
            mutated = _mutate(original.decode("utf-8"), payload, how, replacement)
            if mutated is None:
                print("  X SETUP BROKEN: %s -- the anchor %r is not in %s"
                      % (label, payload[:50], rel))
                missed.append(label)
                continue
            # ★ BYTES, NOT TEXT ★ `Path.write_text` translates "\n" into
            #   "\r\n" on Windows, so restoring an LF file through it would
            #   rewrite that file's whole line endings.
            path.write_bytes(mutated.encode("utf-8"))
            _checked, problems = run_checks(root)
        finally:
            path.write_bytes(original)

        hit = [p for p in problems if p.startswith(rid + ":")]
        if expect == "green":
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
    print("OK: every §7.2 pointer names the row it points at, in two "
          "coordinates.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
