#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""EVERY §7.2 ROW SAYS WHICH BLOG ARTICLE IT CAME FROM, AND WHETHER THE
   SENTENCE THERE STILL MEANS WHAT IT USED TO (R497)

THE DEFECT THIS GATE WAS WRITTEN FOR
====================================

The blog side asked for one more column: "which article / section does this gap
come from, and did the round that closed it change what that article says?".

Without it, the register could not answer a question the other side keeps
asking -- "your row 123 says it is half-fixed; which of MY sentences is the
half that is still open?"  The answer used to live in prose, spread over §6, and
was therefore not checkable by anything.

So the column was added.  A column that nobody checks is a column that rots,
and a column that rots is worse than no column: it reads like an answer.

⇒ ⇒ WHAT THIS GATE MEASURES (the SHAPE, not the prose)

  1. the-table-has-six-columns        -- the header names six columns and the
                                         separator has six cells
  2. every-row-has-six-cells          -- every row still splits into six cells
  3. the-front-half-is-in-the-gap-text-- an article named in the front half
                                         appears VERBATIM in the gap text, so
                                         nobody can invent an attribution
  4. the-section-matches-2-1          -- the section of a named article is the
                                         section §2.1 gives that article (the
                                         gap list lives in exactly one place)
  5. an-open-gap-cannot-claim-a-change-- a row that is still 未修 cannot say
                                         "语义已改": the gap is open, so the
                                         sentence there still stands
  6. the-measure-is-not-vacuous       -- the column is populated and carries
                                         both outcomes, so the gate cannot pass
                                         on an empty column

⇒ ⇒ AND THE ONE PART THAT STAYS HUMAN: "does that sentence still say what it
   used to say?" is prose against prose.  The mechanical half (which article,
   which section) is here; the other half is the re-read, and it is written
   into the row.

Usage:
    python -B scripts/check-register-article-column.py [--root <repo>]
    python -B scripts/check-register-article-column.py --reverse
"""

# Copyright (c) 2026 The AetherCode Authors.
# SPDX-License-Identifier: Apache-2.0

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

ROW_RE = re.compile(r"^\|\s*(\d+)\s*\|")

# ★ THE ARTICLE VOCABULARY ★ the register speaks about the blog's articles in
#   their Chinese short names; §2.1 keys them by their file slug.  This table
#   joins the two -- and the self-check below refuses to let it drift: if §2.1
#   ever names an article this table does not know, the gate reports
#   "not-measured" instead of quietly passing.
ARTICLE_SLUGS = {
    "\u8bc4\u6d4b\u7bc7": "agent-evaluation",
    "\u4e92\u64cd\u4f5c\u7bc7": "agent-interop-protocols",
    "\u8bb0\u5fc6\u7bc7": "agent-memory",
    "\u53ef\u89c2\u6d4b\u6027\u7bc7": "agent-observability-cost",
    "\u6743\u9650\u7bc7": "agent-permission",
    "\u63a8\u7406\u9884\u7b97\u7bc7": "agent-reasoning-budget",
    "\u6c99\u7bb1\u7bc7": "agent-sandbox-isolation",
    "\u6280\u80fd\u7bc7": "agent-skills",
    "\u5de5\u5177\u8c03\u7528\u7bc7": "agent-tool-calling",
    "\u610f\u56fe\u8bc6\u522b\u7bc7": "intent-recognition",
    "\u538b\u7f29\u7bc7": "memory-compression",
    "\u4efb\u52a1\u62c6\u5206\u7bc7": "task-decomposition",
}

COL_HEADER = "\u53d7\u5f71\u54cd\u7684\u535a\u5ba2\u6587\u7ae0 / \u5c0f\u8282 / \u8bed\u4e49\u53d8\u6ca1\u53d8"
SEM_CHANGED = "\u8bed\u4e49\u5df2\u6539"
SEM_SAME = "\u8bed\u4e49\u672a\u6539"
NO_SOURCE = "\u2014"
STATUS_OPEN = "\u672a\u4fee"


def read(root, rel):
    p = root / rel
    if not p.is_file():
        return None
    try:
        return p.read_bytes().decode("utf-8")
    except Exception:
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


def section_bounds(lines, marker):
    for i, l in enumerate(lines):
        if l.startswith(marker):
            for j in range(i + 1, len(lines)):
                if lines[j].startswith("## "):
                    return i, j
            return i, len(lines)
    return None, None


def register_rows(text):
    """[(row number, cells)] for the §7.2 table."""
    lines = text.split("\n")
    start, end = section_bounds(lines, "### 7.2 ")
    if start is None:
        return None, None, None
    rows = []
    for l in lines[start:end]:
        m = ROW_RE.match(l)
        if not m:
            continue
        rows.append((int(m.group(1)), l, split_cells(l)))
    return rows, lines, (start, end)


def sections_of_2_1(text):
    """article slug -> section number, read from the §2.1 table."""
    lines = text.split("\n")
    start, end = section_bounds(lines, "### 2.1 ")
    if start is None:
        return None
    out = {}
    for l in lines[start:end]:
        cells = split_cells(l)
        if len(cells) < 2:
            continue
        art = cells[0].strip().strip("`")
        sec = cells[1].strip()
        if re.fullmatch(r"\d+\.\d+", sec) and art and art != "\u6587\u7ae0":
            out[art] = sec
    return out


def run_checks(root):
    problems = []
    checked = 0
    register = read(root, REGISTER_REL)
    if register is None:
        return checked, ["not-measured: the register could not be read"]

    rows, lines, bounds = register_rows(register)
    if not rows:
        return checked, ["not-measured: the §7.2 table could not be read"]

    sections = sections_of_2_1(register)
    if not sections:
        return checked, ["not-measured: the §2.1 table could not be read"]

    # ★ the vocabulary must still describe §2.1 exactly, or the section lookup
    #   below would be a second, drifting copy of it.
    if set(sections) != set(ARTICLE_SLUGS.values()):
        only21 = sorted(set(sections) - set(ARTICLE_SLUGS.values()))
        onlymap = sorted(set(ARTICLE_SLUGS.values()) - set(sections))
        return checked, ["not-measured: the article vocabulary no longer matches "
                         "§2.1 (only in §2.1: %s; only in the gate: %s)"
                         % (only21, onlymap)]

    # --- 1. the header names six columns --------------------------------
    checked += 1
    start, end = bounds
    header = None
    for l in lines[start:end]:
        if l.startswith("| #"):
            header = l
            break
    if header is None:
        problems.append("the-table-has-six-columns: the §7.2 table has no header row")
    else:
        hcells = split_cells(header)
        if len(hcells) != 6:
            problems.append("the-table-has-six-columns: the header has %d cells, "
                            "the table has 6" % len(hcells))
        if COL_HEADER not in hcells:
            problems.append("the-table-has-six-columns: the header does not name "
                            "the article/semantics column (%s)" % COL_HEADER)
        sep = lines[start + lines[start:end].index(header) + 1]
        if len(split_cells(sep)) != 6:
            problems.append("the-table-has-six-columns: the separator row has %d "
                            "cells, the table has 6" % len(split_cells(sep)))

    # --- 2. every row has six cells -------------------------------------
    checked += 1
    short = ["row %d has %d cells, the table has 6" % (num, len(cells))
             for num, _, cells in rows if len(cells) != 6]
    if short:
        problems.append("every-row-has-six-cells: %d row(s) lost a cell: %s"
                        % (len(short), "; ".join(short[:6])))

    # --- 3 & 4 & 5. the front half ---------------------------------------
    checked += 1
    invented = []
    wrong_section = []
    open_but_changed = []
    named_rows = 0
    sem_changed = 0
    sem_same = 0
    for num, _line, cells in rows:
        if len(cells) != 6:
            continue
        status = cells[1]
        gap = cells[2]
        col = cells[5]
        if col == NO_SOURCE:
            continue
        parts = [p.strip() for p in col.split("\uff0f")]
        if len(parts) != 2:
            invented.append("row %d: the cell %r is not <article> ／ <outcome>"
                            % (num, col[:40]))
            continue
        front, outcome = parts
        named_rows += 1
        if outcome == SEM_CHANGED:
            sem_changed += 1
        elif outcome == SEM_SAME:
            sem_same += 1
        else:
            invented.append("row %d: the outcome %r is neither %s nor %s"
                            % (num, outcome, SEM_CHANGED, SEM_SAME))
            continue
        for piece in front.split(" / "):
            m = re.fullmatch(r"(.+?)\s*\u00a7\s*(\d+\.\d+)", piece.strip())
            if not m:
                invented.append("row %d: %r is not <article> §<section>" % (num, piece))
                continue
            art, sec = m.group(1), m.group(2)
            if art not in ARTICLE_SLUGS:
                invented.append("row %d: %r is not one of the registered articles"
                                % (num, art))
                continue
            if art not in gap:
                invented.append("row %d: %r does not appear in the gap text -- "
                                "an attribution that is not there is a lie" % (num, art))
                continue
            if sections[ARTICLE_SLUGS[art]] != sec:
                wrong_section.append("row %d: %s is §%s, §2.1 says §%s"
                                     % (num, art, sec, sections[ARTICLE_SLUGS[art]]))
        if status.startswith(STATUS_OPEN) and outcome == SEM_CHANGED:
            open_but_changed.append("row %d is still %s, so the sentence there "
                                     "still stands -- it cannot be %s"
                                     % (num, status, SEM_CHANGED))

    if invented:
        problems.append("the-front-half-is-in-the-gap-text: %d bad front half(s): %s"
                        % (len(invented), "; ".join(invented[:6])))
    checked += 1
    if wrong_section:
        problems.append("the-section-matches-2-1: %d row(s) name the wrong "
                        "section: %s" % (len(wrong_section), "; ".join(wrong_section[:6])))
    checked += 1
    if open_but_changed:
        problems.append("an-open-gap-cannot-claim-a-change: %d row(s): %s"
                        % (len(open_but_changed), "; ".join(open_but_changed[:6])))

    # --- 6. the measure is not vacuous ----------------------------------
    checked += 1
    if named_rows < 5:
        problems.append("the-measure-is-not-vacuous: only %d row(s) name an "
                        "article -- the gate would pass on a column nobody "
                        "filled" % named_rows)
    if sem_changed < 1 or sem_same < 1:
        problems.append("the-measure-is-not-vacuous: the column carries %d "
                        "changed and %d unchanged outcome(s) -- both sides must "
                        "be present" % (sem_changed, sem_same))

    return checked, problems


# -------------------------------------------------------------- the self-check
def self_check():
    """The measuring instrument must be checked before its verdict counts."""
    problems = []
    row = "| 1 | x | y | z | `s-1` | a §4.10 ／ b |"
    cells = split_cells(row)
    if len(cells) != 6:
        problems.append("the gauge cannot split a six-cell row")
    if cells[5] != "a §4.10 ／ b":
        problems.append("the gauge mis-reads the sixth cell")
    if split_cells("| a \\| b | c |")[0] != "a \\| b":
        problems.append("the gauge splits an escaped pipe")
    sample = "| 1 | %s | gap | loc | `s-1` | a §4.10 ／ %s |" % (STATUS_OPEN, SEM_CHANGED)
    if len(split_cells(sample)) != 6:
        problems.append("the gauge cannot split the self-check row")
    return problems


# -------------------------------------------------------------- reverse checks
REVERSE_MUTATIONS = [
    ("1. a row claims an article its gap text never mentions",
     "the-front-half-is-in-the-gap-text", REGISTER_REL,
     "\u6743\u9650\u7bc7 §4.9 ／ \u8bed\u4e49\u5df2\u6539", "replace",
     "\u6c99\u7bb1\u7bc7 §4.10 ／ \u8bed\u4e49\u5df2\u6539", "red"),
    ("2. a row names the wrong section",
     "the-section-matches-2-1", REGISTER_REL,
     "\u6743\u9650\u7bc7 §4.9 ／ \u8bed\u4e49\u5df2\u6539", "replace",
     "\u6743\u9650\u7bc7 §4.8 ／ \u8bed\u4e49\u5df2\u6539", "red"),
    ("3. an open gap claims a semantic change",
     "an-open-gap-cannot-claim-a-change", REGISTER_REL,
     "\u6743\u9650\u7bc7 §4.9 ／ \u8bed\u4e49\u672a\u6539", "replace",
     "\u6743\u9650\u7bc7 §4.9 ／ \u8bed\u4e49\u5df2\u6539", "red"),
    ("4. a row loses a cell",
     "every-row-has-six-cells", REGISTER_REL,
     "`permission-15-the-grants-store-never-reaches-the-runtime` | \u6743\u9650\u7bc7 §4.9",
     "replace", "`permission-15-the-grants-store-never-reaches-the-runtime`", "red"),
    ("5. the header loses the column",
     "the-table-has-six-columns", REGISTER_REL,
     "| # | \u72b6\u6001 | \u7f3a\u53e3 | \u4f4d\u7f6e | slug | "
     + COL_HEADER + " |",
     "replace", "| # | \u72b6\u6001 | \u7f3a\u53e3 | \u4f4d\u7f6e | slug |", "red"),
    ("6. the whole column is emptied",
     "the-measure-is-not-vacuous", REGISTER_REL,
     r"[^|]*\u00a7\d+\.\d+ \uff0f \u8bed\u4e49(?:\u5df2\u6539|\u672a\u6539)", "regex",
     NO_SOURCE, "red"),
    ("7. a row gains a legitimate attribution (gap text + column together)",
     "the-front-half-is-in-the-gap-text", REGISTER_REL,
     [("| 1 | \u5df2\u4fee\uff08R419d\uff09 | **\u5df2\u4fee\uff08R419d\uff09\u2014\u2014 "
       "\u5b50 agent \u7684\u94b1\u6309\u9519\u6a21\u578b\u5355\u4ef7\u8bb0**",
       "| 1 | \u5df2\u4fee\uff08R419d\uff09 | **\u5df2\u4fee\uff08R419d\uff09\u2014\u2014 "
       "\u5b50 agent \u7684\u94b1\u6309\u9519\u6a21\u578b\u5355\u4ef7\u8bb0**"
       "\uff08\u535a\u5ba2\uff1a\u6743\u9650\u7bc7 \u00a74.9 \u7b2c\u4e00\u6761\uff09"),
      ("| `core-1-subagent-billed-stale-model` | " + NO_SOURCE + " |",
       "| `core-1-subagent-billed-stale-model` | \u6743\u9650\u7bc7 \u00a74.9 \uff0f "
       "\u8bed\u4e49\u5df2\u6539 |")],
     "replace2", None, "green"),
]


def _mutate(text, payload, how, replacement):
    if how == "replace":
        if payload not in text:
            return None
        return text.replace(payload, replacement, 1)
    if how == "replace2":
        out = text
        for old, new in payload:
            if old not in out:
                return None
            out = out.replace(old, new, 1)
        return out
    if how == "regex":
        new, n = re.subn(payload, replacement, text)
        if n == 0:
            return None
        return new
    if how == "remove_all":
        if payload not in text:
            return None
        return text.replace(payload, replacement)
    return None


def run_reverse(root):
    path = root / REGISTER_REL
    original = path.read_bytes()
    missed = []
    for label, rid, rel, payload, how, replacement, expect in REVERSE_MUTATIONS:
        text = original.decode("utf-8")
        mutated = _mutate(text, payload, how, replacement)
        if mutated is None:
            print("  X SETUP BROKEN: %s -- the anchor %r is not in %s"
                  % (label, payload[:50], rel))
            missed.append(label)
            continue
        try:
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
    print("OK: every §7.2 row says which article it came from, and an open gap "
          "never claims the sentence there changed.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
