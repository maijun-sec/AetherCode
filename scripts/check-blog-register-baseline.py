#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""★ THE REGISTER'S READINGS MUST CARRY THEIR POINT-IN-TIME — AND ITS TABLES MUST RENDER ★

Two documents hold the numbers this repository quotes to other people:

  * ``doc/tech-docs/blog-gap-status-2026-12-05.md``  (the register)
  * ``doc/tech-docs/gap-register-r419-backlog.md``   (the backlog)

★ WHY THIS CHECK EXISTS — PROVENANCE ★
The register states its current state in three places (the §2.1 table header,
the §2.4 current-state line, the §十 summary line).  Each of them used to
**copy** the baseline (the downstream commit hash) and a hand-written re-read
counter instead of **pointing** at the one place that owns them ⇒ **three
copies of one fact**, and copies drift.  Measured: the product axis said
``R420x`` while the same document's §7.2 already recorded ``R459`` — forty
rounds stale.  And two hand-written counters disagreed with each other (36 vs
47) while the document's own chain of re-reads only reached 36 ⇒ one of them
was **not derivable from anything**.

⇒ A reading is a **point-in-time measurement**.  Quoting it without saying
*when* it was taken is quoting half a coordinate, and here the reading has
**two axes**: the labels come from the downstream articles (article axis) while
the "fixed" judgement is made against our own source (product axis).

⇒ So this check:
  1. the §2.1 header must **name both axes on one line** (a line that names
     only one of them is half a coordinate, and "the section mentions it
     somewhere" is too weak — the mention can sit in an unrelated paragraph);
  2. the three reading sites may only **point** — no copied hash, no copied
     re-read counter;
  3. the product axis must not be **older** than the newest round §7.2
     records (that round is recomputed from §7.2, never typed in);
  4. the baseline hash itself must live in **exactly one** place;
  5. the baseline chain's stated count must **be the chain's length** — the
     header used to say "基准换过四十次" while the chain it introduced held
     42 hashes: a hand-written number next to the list it describes, and no
     gate could tell which one was true (the number was wrong for two
     rounds).  ⇒ the count is now written in a shape a machine can check;
  6. every reading inside §2.1 must **belong to a named round** — a paragraph
     that carries a reading must open with a dated round header (the current
     one is the table's subtotal row).  ⇒ A peer quoted a round-26 value as
     our current one, and the gap that produced looked real on both sides.

★ WHY THIS CHECK EXISTS — TABLE SHAPE ★
Both documents' main tables had stopped rendering: a **blank line inside a
table** ends it, a **row split across physical lines** is not a row at all,
and a ``|`` inside a code span (``dismissWithAction|dismissReconnect``)
starts a **new column** unless it is escaped.  A reader saw the first ~47
rows as a table and the rest as raw markdown ⇒ **a table nobody can read is a
table nobody can check**.

⇒ So this check also requires, for every table in both documents:
  5. every row has **exactly** as many cells as the header — GFM drops the
     extra ones (that text is invisible to a reader) and pads the missing
     ones at the END (so a row written for another schema lands its cells in
     the WRONG columns);
  6. no **row tail** on its own physical line (two table runs separated by
     prose with no blank line between them);
  7. no block of rows **without a header** (a blank line inside a table ends
     it, so the rows after it become prose);
  8. a **numbered** table is in ascending order — a reader who sees 76, 78,
     79, 77 cannot tell which row came first.

★ THE RULER FIRST ★ the cell splitter follows GFM: the leading and the
trailing pipe are BOTH optional, so a row whose trailing pipe is missing
still has its last cell.  The first version of this splitter dropped the
first and the last element unconditionally and therefore counted such a row
one cell short — which is the very defect this gate reports.  A gate whose
ruler is off by one reports the ruler's error as the document's error.

★ THREE STATES, NOT TWO ★
  ``0`` OK — every reading names its axes and every table renders.
  ``1`` BROKEN — a reading drifted or a table does not render.
  ``2`` NOT MEASURED — a document could not be read.  **That is not a pass.**

Usage:
    python scripts/check-blog-register-baseline.py [--reverse]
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

_HERE = Path(__file__).resolve().parent
DEFAULT_REGISTER = _HERE.parent / "doc" / "tech-docs" / "blog-gap-status-2026-12-05.md"
DEFAULT_BACKLOG = _HERE.parent / "doc" / "tech-docs" / "gap-register-r419-backlog.md"

SEP = re.compile(r"^\|[\s\-:|]+\|$")
HASH = re.compile(r"(?<![0-9a-fA-F])[0-9a-f]{8,40}(?![0-9a-fA-F])")
REREREAD = re.compile(r"第[一二三四五六七八九十百零两\d]+次重读")

AXIS_ARTICLE = "文章轴"
AXIS_PRODUCT = "产品轴"
REREAD_MARK = "次重读"
PRODUCT_AXIS_MARK = "产品源码当前形态"
TABLE_STATE_MARK = "这张表是「当前状态」"
CURRENT_STATE_MARK = "当前状态（"
SUMMARY_MARK = "**博客条目**："
BASELINE_MARK = "博客基准："

# ★ A READING IS A VALUE **AND** ITS ROUND ★ a triple like "23 / 11 / 100"
#   is a point-in-time value.  The current one lives in the table's subtotal
#   row; every other one belongs to a re-read, and a reader who scans the
#   section for "the number" must be able to see WHICH round it belongs to.
READING = re.compile(r"\d+\s*/\s*\d+\s*/\s*\d+")
# ★ the gate's own tri-state code ("0 / 1 / 2") looks exactly like a reading
#   ⇒ it must not be mistaken for one.
TRISTATE = re.compile(r"0\s*/\s*1\s*/\s*2")
# ★ THE BASELINE CHAIN ★ the header's line that lists every baseline the
# register has ever been pinned to.  The count next to it must BE the chain's
# length (rule 5) ⇒ so the count is written in a machine-checkable shape.
CHAIN_MARK = "基线链上有"
CHAIN_COUNT = re.compile(r"基线链上有\s*([0-9]+)\s*个基线")
ROUND_HEADER = re.compile(
    r"^\s*>\s.*\d{4}-\d{2}-\d{2}.*(?:R\d{3}|" + REREREAD.pattern + r")")
# ★ a baseline (a commit hash) or a round marker -- what a reading needs to
#   be able to name.
BASELINE_OR_ROUND = re.compile(
    r"`[0-9a-f]{7,40}`|R\d{3}|" + REREREAD.pattern + r"|\u57fa\u7ebf")


def has_reading(text):
    """True when the text carries a reading (and not merely the tri-state code)."""
    stripped = TRISTATE.sub(" ", text)
    return bool(READING.search(stripped))


# ★ THE TWO SHAPES A §7.2 ROW NAMES ITS OWN ROUND IN ★
#   A) the recent rows: "—— 波次 92 / R471：…"
#   B) the older rows:  "**已修（R419d）—— …**"
# ★ The cell has a leading space (GFM writes "| 121 | … |"), so the
#   leading-marker shape has to be matched against the STRIPPED cell. ★
ROW_TITLE_HEADER = "缺口"
ROW_ROUND_WAVE = re.compile(r"波次\s*\d+\s*/\s*R(\d{3})")
ROW_ROUND_LEAD = re.compile(r"^\*\*[^*]{0,40}（\s*R(\d{3})")


def own_round_of_row(title_cell):
    """The round a §7.2 row belongs to, or None when it cannot be read.

    ★ WHY NOT "the first R-number in the cell" ★ a row's body may name
    any other round -- a batch tag on a counter, a shape name, or a
    round from the project's OLDER 7xx lineage -- and the first
    R-number in the cell would then be that other round. ★
    """
    t = title_cell.strip()
    m = ROW_ROUND_WAVE.search(t) or ROW_ROUND_LEAD.match(t)
    return int(m.group(1)) if m else None


def cells(line):
    """The cells GFM sees: every UNESCAPED pipe splits, code spans included.

    A `\\|` inside a code span is content, not a column break -- and a plain
    `|` inside a code span IS a column break (which is why they get escaped).
    ★ BOTH the leading and the trailing pipe are OPTIONAL in GFM.  The first
    version of this function dropped the first and the last split element
    unconditionally, so every row whose trailing pipe was missing was counted
    one cell short -- and "one cell short" is exactly the defect this gate is
    supposed to report.  A gate whose own ruler is off by one reports the
    ruler's error as the document's error, so the ruler has to be right first.
    """
    s = line.strip()
    if s.startswith("|"):
        s = s[1:]
    if s.endswith("|"):
        s = s[:-1]
    return re.split(r"(?<!\\)\|", s)


# ----------------------------------------------------------------- helpers
def section(text, start_mark, end_mark):
    """The text between two markers (end marker exclusive)."""
    i = text.find(start_mark)
    if i < 0:
        return ""
    j = text.find(end_mark, i + len(start_mark))
    return text[i:] if j < 0 else text[i:j]


def line_with(text, mark):
    for ln in text.split("\n"):
        if mark in ln:
            return ln
    return ""


def table_runs(lines):
    """Every maximal run of consecutive lines that start with a pipe."""
    runs = []
    i = 0
    n = len(lines)
    while i < n:
        if not lines[i].startswith("|"):
            i += 1
            continue
        j = i
        while j < n and lines[j].startswith("|"):
            j += 1
        runs.append((i, j))
        i = j
    return runs


def table_blocks(lines):
    """Yield (kind, header_index, rows) for every table, plus headerless blocks.

    A table is a header line, a separator line, and the rows after it.  A
    block of rows with no header is returned separately: a reader sees prose.
    """
    for start, end in table_runs(lines):
        run = list(range(start, end))
        if len(run) >= 2 and SEP.match(lines[run[1]]):
            yield ("table", run[0], run[2:])
        else:
            yield ("headerless", run[0], run)


def check_tables(lines, label, problems):
    runs = table_runs(lines)

    # ★ A ROW'S TAIL ON ITS OWN PHYSICAL LINE ★ two table runs separated by
    # prose with NO blank line between them.  A blank line would have ended
    # the table on purpose; prose wedged between two runs means one row was
    # written across several physical lines, so the table really ends at the
    # first run and the tail is prose the reader never sees as a row.
    for a, b in zip(runs, runs[1:]):
        between = lines[a[1]:b[0]]
        if not between:
            continue
        if any(not ln.strip() for ln in between):
            continue
        problems.append(
            "%s line %d: %d line(s) sit between two table rows with no blank line -- "
            "that is a row's tail, not a row, so the table ends before it"
            % (label, a[1] + 1, len(between)))

    for kind, start, rows in table_blocks(lines):
        if kind == "headerless":
            problems.append(
                "%s line %d: %d table row(s) with no header -- a reader sees prose, "
                "not a table (the block starts with %r)"
                % (label, start + 1, len(rows), lines[start][:48]))
            continue
        ncols = len(cells(lines[start]))
        for r in rows:
            ln = lines[r]
            got = len(cells(ln))
            if got > ncols:
                problems.append(
                    "%s line %d: the row has %d cells, the table has %d -- GFM drops "
                    "the extra cell(s), so that text is invisible to a reader"
                    % (label, r + 1, got, ncols))
            elif got < ncols:
                problems.append(
                    "%s line %d: the row has %d cells, the table has %d -- GFM pads the "
                    "missing cell(s) at the END, so the row can only be read as the "
                    "table's first %d column(s); if the row was written for another "
                    "schema, its cells land in the WRONG columns"
                    % (label, r + 1, got, ncols, got))

        # ★ A NUMBERED TABLE MUST BE IN ORDER ★ the row ids are the table's
        # index; a reader who sees 76, 78, 79, 77 cannot tell which row came
        # first, and a gate that does not notice keeps that for ever.
        ids = []
        for r in rows:
            cs = cells(lines[r])
            if not cs or not re.fullmatch(r"\d+", cs[0].strip()):
                ids = []
                break
            ids.append((r, int(cs[0].strip())))
        if len(ids) >= 3:
            for k in range(1, len(ids)):
                if ids[k][1] <= ids[k - 1][1]:
                    problems.append(
                        "%s line %d: the row ids go %d -> %d -- a numbered table must be "
                        "in ascending order, or a reader cannot tell which row came first"
                        % (label, ids[k][0] + 1, ids[k - 1][1], ids[k][1]))
                    break


def section_line_range(lines, start_prefix, end_prefix):
    """The [start, end) line range of a section, by its heading prefixes."""
    s = None
    e = len(lines)
    for i, ln in enumerate(lines):
        if s is None:
            if ln.startswith(start_prefix):
                s = i
            continue
        if ln.startswith(end_prefix):
            e = i
            break
    if s is None:
        return None
    return s, e


def check_reading_ownership(lines, problems):
    """★ EVERY READING MUST BELONG TO A NAMED ROUND ★

    The current reading is the table's subtotal row.  Every other triple in
    the section is a point-in-time value that belongs to a re-read -- and a
    reader (or a peer across the fence) who scans for "the number" must be
    able to see WHICH round each one belongs to.  That is only true when every
    paragraph that carries a reading opens with a dated round header.

    ⇒ This is not pedantry: a peer quoted a round-26 value as our current
    one, and the gap that produced looked real on both sides.
    """
    rng = section_line_range(lines, "### 2.1 ", "### 2.2 ")
    if rng is None:
        problems.append("the register's §2.1 section was not found")
        return
    s, e = rng
    para = []

    def flush(para):
        if not para:
            return
        body = "\n".join(ln for _, ln in para)
        if not has_reading(body):
            return
        first_line, first = para[0]
        if first.startswith("|"):
            return                      # the table: its subtotal row is the current one
        if not ROUND_HEADER.search(first):
            problems.append(
                "register line %d: this paragraph carries a reading (%s) but does not "
                "open with a dated round header -- a reading without its round is a "
                "piece of history that looks like the current one"
                % (first_line + 1, READING.search(TRISTATE.sub(" ", body)).group(0)))

    for i in range(s, e):
        ln = lines[i]
        if not ln.strip():
            flush(para)
            para = []
            continue
        para.append((i, ln))
    flush(para)


def check_reading_baselines(lines, label, problems):
    """★ EVERY READING MUST BE ABLE TO NAME ITS BASELINE ★

    In both documents a paragraph that quotes a reading must open with a line
    that names a baseline (a commit hash) or a round.  Without that, the
    reading has no owner: a reader cannot tell whether it is the current one
    or a piece of history -- and the two look the same.
    """
    para = []

    def flush(para):
        if not para:
            return
        body = "\n".join(ln for _, ln in para)
        if not has_reading(body):
            return
        first_line, first = para[0]
        if first.startswith("|"):
            return                      # a table: its subtotal row is the current one
        if not BASELINE_OR_ROUND.search(body):
            problems.append(
                "%s line %d: this paragraph carries a reading (%s) but names no baseline "
                "and no round anywhere in it -- a reading without its owner is a piece "
                "of history that looks like the current one"
                % (label, first_line + 1, READING.search(TRISTATE.sub(" ", body)).group(0)))

    for i, ln in enumerate(lines):
        if not ln.strip():
            flush(para)
            para = []
            continue
        para.append((i, ln))
    flush(para)


def check_provenance(reg_text, problems):
    # 1) the §2.1 header must name both axes
    head = section(reg_text, "### 2.1 ", "\n### 2.2")
    if not head:
        problems.append("the register's §2.1 section was not found")
        return
    # ★ BOTH AXES ON ONE LINE ★ a reading has two coordinates: the labels come
    # from the downstream articles, the "fixed" judgement is made against our
    # own source.  A header that names one of them is half a coordinate -- and
    # "the section mentions it somewhere" is too weak: the mention can sit in
    # an unrelated paragraph while the header itself names only one axis.
    axis_lines = [ln for ln in head.split("\n")
                  if AXIS_ARTICLE in ln or AXIS_PRODUCT in ln]
    if not axis_lines:
        problems.append(
            "the §2.1 header names neither axis (%s, %s) -- a reading that does "
            "not say which baselines it was taken against is half a coordinate"
            % (AXIS_ARTICLE, AXIS_PRODUCT))
    elif not any(AXIS_ARTICLE in ln and AXIS_PRODUCT in ln for ln in axis_lines):
        problems.append(
            "the §2.1 header does not name BOTH axes (%s and %s) on one line -- the "
            "article axis says which article baseline the labels came from, the "
            "product axis says which source shape the judgement was made against, "
            "and a reading needs both" % (AXIS_ARTICLE, AXIS_PRODUCT))

    # 2) the three reading sites may only POINT
    sites = {
        "the §2.1 table header": line_with(head, TABLE_STATE_MARK),
        "the §2.1 axis line": line_with(head, AXIS_ARTICLE),
        "the §2.4 current-state line": line_with(reg_text, CURRENT_STATE_MARK),
        "the §十 summary line": line_with(reg_text, SUMMARY_MARK),
    }
    for name, ln in sites.items():
        if not ln:
            problems.append("%s was not found -- the gate cannot check what it "
                            "cannot find" % name)
            continue
        m = HASH.search(ln)
        if m:
            problems.append(
                "%s copies the baseline (%s) -- the baseline lives in ONE place "
                "(%s); every other site may only point at it, because a copy is a "
                "second fact that will drift" % (name, m.group(0), BASELINE_MARK))
        if REREREAD.search(ln):
            problems.append(
                "%s carries a hand-written re-read counter -- that counter is a "
                "point-in-time number; point at the chain instead" % name)

    # 3) the product axis must not be older than the newest round §7.2 records
    #    ★ THE ROW'S OWN ROUND, READ FROM A DEFINED PLACE ★ the first
    #      version of this check took the FIRST R-number in each row's
    #      title cell and compared the maximum -- and that is wrong twice
    #      over:
    #        (a) a row's BODY may name any other round (R718 / R719 are
    #            batch tags on counters, R735b is a shape name), and the
    #            first R-number in the cell is then that other round;
    #        (b) ★ THIS PROJECT HAS TWO ROUND LINEAGES ★ the 7xx one
    #            (R735 / R737 / R744, 2026-10) is OLDER than the current
    #            4xx one (R419..R472, 2026-12) -- so comparing the
    #            NUMBERS compares two lineages, and a body mention of an
    #            old 7xx round reads as "the axis is 265 rounds stale".
    #      ⇒ the fix reads each row's OWN round from the two shapes the
    #        register actually uses, and compares the NEWEST ROW (the
    #        rows are appended in round order) rather than a maximum
    #        over rows. ★
    axis_line = line_with(reg_text, PRODUCT_AXIS_MARK)
    m = re.search(r"%s\s*=\s*R(\d{3})" % re.escape(PRODUCT_AXIS_MARK), axis_line)
    if not m:
        problems.append("the document header no longer states the product axis "
                        "(%s = R<round>)" % PRODUCT_AXIS_MARK)
        return
    axis_round = int(m.group(1))
    sec72 = section(reg_text, "### 7.2 ", "\n## ")
    sec72_lines = sec72.split("\n")
    # ★ THE TITLE COLUMN IS FOUND BY NAME, NOT BY INDEX ★ (R479)  the
    #   header is the one place that says which column is which; R479 added
    #   a 状态 column to this table, and an index would have gone on
    #   reading the STATUS as the row's title -- silently.
    title_idx = None
    for kind_of_block, hdr_at, _rws in table_blocks(sec72_lines):
        if kind_of_block != "table":
            continue
        hdr = [h.strip() for h in cells(sec72_lines[hdr_at])]
        if ROW_TITLE_HEADER in hdr:
            title_idx = hdr.index(ROW_TITLE_HEADER)
        break
    if title_idx is None:
        problems.append("the §7.2 table has no %r column -- the gate cannot "
                        "find the row's own round" % ROW_TITLE_HEADER)
        return
    rows = []
    for ln in sec72_lines:
        if not re.match(r"^\|\s*\d+\s*\|", ln):
            continue
        cs = cells(ln)
        if len(cs) <= title_idx:
            continue
        rows.append((cs[0].strip(), cs[title_idx]))
    if not rows:
        problems.append("no §7.2 row could be read -- the product axis "
                        "has nothing to be compared against")
        return
    last_id, last_title = rows[-1]
    newest = own_round_of_row(last_title)
    if newest is None:
        problems.append(
            "the newest §7.2 row (#%s) does not name its own round in a shape "
            "this gate can read (either '波次 NN / RXXX' or a leading "
            "'**…（RXXX…') -- the axis has nothing to be compared against"
            % last_id)
        return
    if axis_round < newest:
        problems.append(
            "the product axis says R%d, but the newest §7.2 row (#%s) is R%d -- "
            "the axis that names the source shape a reading was taken against is "
            "%d rounds stale" % (axis_round, last_id, newest, newest - axis_round))

    # 4) the baseline hash lives in exactly one place
    hits = [ln for ln in reg_text.split("\n")
            if BASELINE_MARK in ln and HASH.search(ln)]
    if len(hits) != 1:
        problems.append(
            "the baseline is declared in %d place(s) -- it must be ONE place "
            "(the document header's %s line), because every copy is a second "
            "fact that will drift" % (len(hits), BASELINE_MARK))

    # 5) the baseline chain's stated count must BE the chain's length
    #    ★ WHY ★ the header used to say "基准换过四十次" while the chain that
    #    sentence introduced held 42 hashes -- a hand-written number sitting
    #    next to the list it describes, and NOBODY could tell which one was
    #    true (the number was wrong for two rounds and no gate looked).
    #    ⇒ the count is now written in a shape a machine can check: it IS the
    #    chain's length ⇒ ⇒ a drifted count and a drifted chain cannot
    #    disagree without the gate noticing.
    chain_line = None
    for ln in reg_text.split("\n"):
        # ★ THE LINE IS FOUND BY ITS SHAPE, NOT BY ITS POSITION ★ the
        #   re-read records QUOTE the phrase (they say what the wording used
        #   to be), so "the first line that mentions the chain" is not the
        #   chain — the chain is the line that states a count AND carries the
        #   hashes.
        if CHAIN_MARK in ln and CHAIN_COUNT.search(ln) and re.search(r"`[0-9a-f]{7,40}`", ln):
            chain_line = ln
            break
    if chain_line is None:
        problems.append(
            "the baseline chain (%s) was not found -- the gate cannot check a "
            "count it cannot find" % CHAIN_MARK)
    else:
        m = CHAIN_COUNT.search(chain_line)
        if not m:
            problems.append(
                "the baseline chain does not state its own length -- it must say "
                "'基线链上有 N 个基线' so that N can be checked against the chain")
        else:
            stated = int(m.group(1))
            actual = len(re.findall(r"`[0-9a-f]{7,40}`", chain_line))
            if stated != actual:
                problems.append(
                    "the baseline chain says it has %d baselines and it has %d -- "
                    "the count must be the chain's length, or the two are two "
                    "facts that can disagree" % (stated, actual))


def run_checks(reg_text, bkl_text):
    problems = []
    check_provenance(reg_text, problems)
    reg_lines = reg_text.split("\n")
    bkl_lines = bkl_text.split("\n")
    check_reading_ownership(reg_lines, problems)
    check_reading_baselines(reg_lines, "register", problems)
    check_reading_baselines(bkl_lines, "backlog", problems)
    check_tables(reg_lines, "register", problems)
    check_tables(bkl_lines, "backlog", problems)
    return problems


# ------------------------------------------------------------- self-check
def self_check():
    """The measuring instrument must be checked before its verdict counts."""
    problems = []
    if len(cells("| a | b |")) != 2:
        problems.append("the cell splitter miscounts a plain row")
    if len(cells("| a | b")) != 2:
        problems.append("the cell splitter drops the last cell of a row whose trailing "
                        "pipe is missing -- GFM's trailing pipe is OPTIONAL, so that row "
                        "has two cells, not one")
    if len(cells("a | b")) != 2:
        problems.append("the cell splitter drops the first cell of a row whose leading "
                        "pipe is missing -- GFM's leading pipe is OPTIONAL too")
    if len(cells("| a |")) != 1:
        problems.append("the cell splitter miscounts a row with one cell")
    if len(cells("| a | `x|y` |")) != 3:
        problems.append("the cell splitter miscounts a row whose code span holds "
                        "a pipe (GFM splits there -- that is why it gets escaped)")
    if len(cells("| a | `x\\|y` |")) != 2:
        problems.append("the cell splitter counts an ESCAPED pipe as a column break")
    if not HASH.search("`d90fca802237`"):
        problems.append("the hash matcher does not recognise a commit hash")
    if HASH.search("R420x"):
        problems.append("the hash matcher mistakes a round number for a hash")
    if not REREREAD.search("第三十六次重读"):
        problems.append("the re-read matcher does not recognise a re-read counter")
    # ★ THE ROW-ROUND READER ★ it must read the row's OWN round, and it
    #   must NOT be fooled by a round named in the row's body.
    if own_round_of_row(" **已修（R419d）—— something** —— the body says R471") != 419:
        problems.append("the row-round reader misses the leading round marker")
    if own_round_of_row(" **headline** —— 波次 92 / R471：① …") != 471:
        problems.append("the row-round reader misses the wave marker")
    if own_round_of_row(" **headline** —— the copy is missing R737 那 16 行") is not None:
        problems.append("the row-round reader mistakes a round named in the row's "
                        "body for the row's own round")
    if own_round_of_row(" **headline** —— no round at all") is not None:
        problems.append("the row-round reader invents a round")
    return problems


# ------------------------------------------------------------- reverse
def reverse_checks(reg_text, bkl_text):
    """Every mutation must turn the gate RED -- and it must use THIS gate."""
    cases = []

    def mutate_reg(fn, name):
        lines = reg_text.split("\n")
        fn(lines)
        return ("register", name, "\n".join(lines), bkl_text)

    def mutate_bkl(fn, name):
        lines = bkl_text.split("\n")
        fn(lines)
        return ("backlog", name, reg_text, "\n".join(lines))

    def find_row(lines, prefix, after=0):
        for i in range(after, len(lines)):
            if lines[i].startswith(prefix):
                return i
        raise AssertionError("the row %r was not found" % prefix)

    def drop_article_axis(lines):
        # ★ the mutation must hit the §2.1 header itself: the phrase occurs
        #   elsewhere in the document, and editing one of THOSE would leave the
        #   header intact -- a reverse check that does not test what it claims
        #   is a reverse check that proves nothing.
        start = None
        for i, ln in enumerate(lines):
            if ln.startswith("### 2.1 "):
                start = i
                break
        if start is None:
            raise AssertionError("the 2.1 section was not found")
        for i in range(start, len(lines)):
            if AXIS_ARTICLE in lines[i]:
                lines[i] = lines[i].replace(AXIS_ARTICLE, "the downstream one")
                return
        raise AssertionError("the article axis line was not found")

    def add_copied_hash(lines):
        for i, ln in enumerate(lines):
            if TABLE_STATE_MARK in ln:
                lines[i] = ln.replace(TABLE_STATE_MARK,
                                      TABLE_STATE_MARK + "（基线 `0123abcd`）")
                return
        raise AssertionError("the §2.1 header line was not found")

    def stale_product_axis(lines):
        for i, ln in enumerate(lines):
            if PRODUCT_AXIS_MARK in ln:
                lines[i] = re.sub(r"R\d{3}", "R420x", ln, count=1)
                return
        raise AssertionError("the product axis line was not found")

    def extra_cell(lines):
        i = find_row(lines, "| 108 |")
        lines[i] = lines[i].rstrip()[:-1].rstrip() + " | an extra cell |"

    def fewer_cells(lines):
        i = find_row(lines, "| 108 |")
        cs = cells(lines[i])
        lines[i] = "| " + " | ".join(c.strip() for c in cs[:2]) + " |"

    def blank_inside_table(lines):
        i = find_row(lines, "| 108 |")
        lines.insert(i, "")

    def split_row(lines):
        # the tail of row 107 lands on its own physical line, and row 108 is
        # still a row -> the two runs are separated by prose with no blank line
        i = find_row(lines, "| 107 |")
        cs = cells(lines[i])
        lines[i] = "| " + " | ".join(c.strip() for c in cs[:2]) + " |"
        lines.insert(i + 1, " ".join(c.strip() for c in cs[2:]))

    def headerless_block(lines):
        while lines and not lines[-1].strip():
            lines.pop()
        lines.append("")
        lines.append("| a row with no header |")
        lines.append("| another row with no header |")

    def out_of_order(lines):
        # swap two row ids inside the backlog's D table
        start = 0
        for i, ln in enumerate(lines):
            if ln.startswith("## D."):
                start = i
                break
        a = find_row(lines, "| 79 |", start)
        b = find_row(lines, "| 80 |", start)
        lines[a] = lines[a].replace("| 79 |", "| 80 |", 1)
        lines[b] = lines[b].replace("| 80 |", "| 79 |", 1)

    def chain_count_off_by_one(lines):
        # the count next to the chain drifts away from the chain's length
        for i, ln in enumerate(lines):
            if CHAIN_MARK in ln and CHAIN_COUNT.search(ln) \
                    and re.search(r"`[0-9a-f]{7,40}`", ln):
                lines[i] = re.sub(r"基线链上有\s*[0-9]+\s*个基线",
                                   "基线链上有 999 个基线", ln, count=1)
                return
        raise AssertionError("the baseline chain line was not found")

    def unowned_reading(lines):
        # the round header of a paragraph that carries a reading loses its date
        # and its round marker -> the reading belongs to no round any more
        s = None
        for i, ln in enumerate(lines):
            if ln.startswith("### 2.1 "):
                s = i
                break
        if s is None:
            raise AssertionError("the 2.1 section was not found")
        e = len(lines)
        for i in range(s, len(lines)):
            if lines[i].startswith("### 2.2"):
                e = i
                break
        para = []
        for i in range(s, e + 1):
            if i < e and lines[i].strip():
                para.append(i)
                continue
            if para:
                body = "\n".join(lines[k] for k in para)
                if has_reading(body) and ROUND_HEADER.search(lines[para[0]]):
                    head = lines[para[0]]
                    head = re.sub(r"\d{4}-\d{2}-\d{2}", "that day", head)
                    head = re.sub(r"R\d{3}", "that round", head)
                    head = re.sub(REREREAD.pattern, "that re-read", head)
                    lines[para[0]] = head
                    return
                para = []
        raise AssertionError("no dated round header carrying a reading was found")

    cases = [
        (mutate_reg(drop_article_axis,
                    "the §2.1 header stops naming the article axis"),
         "the §2.1 header"),
        (mutate_reg(add_copied_hash,
                    "a reading site copies the baseline again"),
         "copies the baseline"),
        (mutate_reg(stale_product_axis,
                    "the product axis goes stale"),
         "stale"),
        (mutate_reg(extra_cell,
                    "a row grows a cell GFM would drop"),
         "GFM drops"),
        (mutate_reg(fewer_cells,
                    "a row has fewer cells than the table has columns"),
         "pads"),
        (mutate_reg(blank_inside_table,
                    "a blank line lands inside the table"),
         "with no header"),
        (mutate_reg(split_row,
                    "a row's tail sits on its own line"),
         "row's tail"),
        (mutate_bkl(headerless_block,
                    "a block of rows loses its header"),
         "with no header"),
        (mutate_bkl(out_of_order,
                    "a numbered table's rows are out of order"),
         "ascending order"),
        (mutate_reg(unowned_reading,
                    "a reading loses the round it belongs to"),
         "does not open with a dated round header"),
        (mutate_reg(chain_count_off_by_one,
                    "the baseline chain's stated count drifts from its length"),
         "chain's length"),
    ]

    # ★ THE "MUST STAY GREEN" HALF ★ a rule that only knows "must turn
    #   red" trains people to ignore it.  This one asserts the opposite:
    #   a round named in a §7.2 row's BODY must NOT move the product
    #   axis -- that is exactly the defect the first version of the
    #   axis check had (it read the first R-number in the cell, and the
    #   project's OLDER 7xx lineage lives in those bodies). ★
    def mention_old_lineage_round(lines):
        # find the LAST row of the §7.2 table and name an old-series round
        # in its body -- the axis must not move.
        start = None
        for i, ln in enumerate(lines):
            if ln.startswith("### 7.2 "):
                start = i
                break
        if start is None:
            raise AssertionError("the 7.2 section was not found")
        last = None
        for i in range(start, len(lines)):
            if re.match(r"^\|\s*\d+\s*\|", lines[i]):
                last = i
            elif last is not None and lines[i].startswith("## "):
                break
        if last is None:
            raise AssertionError("no 7.2 row was found")
        lines[last] = lines[last].replace("——", "—— ★ 顺带一提，R735b 那个形状 ——", 1)

    green_cases = [
        (mutate_reg(mention_old_lineage_round,
                    "a §7.2 row's body names an old-lineage round"),
         "the axis must not move"),
    ]

    failures = []
    for (label, name, r, b), marker in cases:
        problems = run_checks(r, b)
        if not problems:
            failures.append("%s -> %s: the gate stayed GREEN" % (label, name))
        elif not any(marker in p for p in problems):
            failures.append("%s -> %s: the gate went red, but not with the rule that "
                            "should have caught it (expected %r in the problems)"
                            % (label, name, marker))
        else:
            hit = [p for p in problems if marker in p][0]
            print("  OK %-9s %-52s -> %d problem(s): %s"
                  % (label, name, len(problems), hit[:100]))

    for (label, name, r, b), _marker in green_cases:
        problems = run_checks(r, b)
        if problems:
            failures.append("%s -> %s: the gate went RED, but it must stay GREEN "
                            "(%s)" % (label, name, problems[0][:120]))
        else:
            print("  OK %-9s %-52s -> stayed GREEN, as it must"
                  % (label, name))
    return failures


def main():
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass

    ap = argparse.ArgumentParser()
    ap.add_argument("--register", default=None)
    ap.add_argument("--backlog", default=None)
    ap.add_argument("--reverse", action="store_true",
                    help="run the reverse checks: every mutation must turn this gate red")
    args = ap.parse_args()

    reg_path = Path(args.register) if args.register else DEFAULT_REGISTER
    bkl_path = Path(args.backlog) if args.backlog else DEFAULT_BACKLOG

    try:
        reg_text = reg_path.read_text(encoding="utf-8")
        bkl_text = bkl_path.read_text(encoding="utf-8")
    except OSError as exc:
        print("NOT MEASURED: a document could not be read: %s" % exc)
        return 2

    print("register: %s" % reg_path)
    print("backlog:  %s" % bkl_path)

    instrument = self_check()
    if instrument:
        for p in instrument:
            print("  X the measuring instrument is broken: %s" % p)
        print("BROKEN: the gate cannot measure, so it cannot pass")
        return 1
    print("=== the instrument agrees with hand-computed cells ===")

    if args.reverse:
        print("=== reverse checks: each mutation must turn this gate RED ===")
        failures = reverse_checks(reg_text, bkl_text)
        if failures:
            for f in failures:
                print("  X %s" % f)
            print("BROKEN: %d mutation(s) survived" % len(failures))
            return 1
        print("OK: every mutation was caught")
        return 0

    problems = run_checks(reg_text, bkl_text)
    for p in problems:
        print("  X %s" % p)
    print("=== checked %d problem(s) ===" % len(problems))
    if problems:
        print("BROKEN: %d problem(s)" % len(problems))
        return 1
    print("OK: every reading names its two axes, and every table in both "
          "documents renders.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
