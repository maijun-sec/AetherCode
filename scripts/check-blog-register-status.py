#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Gate: every item-level row of the gap register carries a STATUS, and that
status is a FIELD that agrees with the row's own prose.  (R479.)

THE DEFECT THIS GATE WAS WRITTEN FOR
=====================================

Eleven of the twenty rows the register still listed as "not fixed" had been
fixed long before -- R425, R431, R443, R471, R472, R473, R474 and R420u had
each closed one of them, and the register's own text still said the
opposite.  Nothing was red: **the state lived in the PROSE**, where a round
that closes a gap does not have to touch it.

⇒ A state you can only recover by parsing prose is not a field.  ⇒ the
  state is now a COLUMN, and this gate owns the column.

THE FIVE INVARIANTS
===================

  1. §7.2 has a 状态 column, and every row has a cell in it;
  2. the cell holds one of the four states the register already uses
     (§2.4's vocabulary: 已修 / 部分修 / 未修 / 过期);
  3. ★ THE TWO COPIES AGREE ★ the cell and the row's own leading marker
     say the same thing -- two copies of one fact, and a gate says when
     they disagree;
  4. the round a cell names is a round this repository has actually talked
     about (the LEDGER: the register outside §7.2, plus the backlog) -- an
     invented round cannot have closed a gap;
  5. a row that is still 未修 / 部分修 names something checkable (a code
     span) -- an open row that points at nothing is a mood, not a task.

★ WHAT THIS GATE CANNOT CHECK ★ whether the state is TRUE.  The state is a
judgement about the source; the re-read that produced it is an act of
reading, not a rule.  What the gate owns is the SHAPE and the AGREEMENT --
and by owning them it makes the next re-read cheap: a row's state is a
cell, so a re-read is a diff of one column.

★ A RULE THAT FIRES ON LEGAL TEXT TEACHES PEOPLE TO IGNORE THE GATE ★ so
every rule here was measured on the register before it was written down.
The first candidate ("a 已修 row may not contain residual wording") would
have fired on seventeen already-fixed rows whose PROSE narrates the history
-- so it is not a rule here.

THREE STATES, NOT TWO (house rule)
  ``0`` OK            -- every row carries a status, and the two copies of
                          it agree.
  ``1`` BROKEN        -- a row has no status, an unknown status, a status
                          that disagrees with its prose, a round nobody
                          talked about, or an open row that points at
                          nothing.
  ``2`` NOT MEASURED  -- the register could not be read.  **That is not a
                          pass.**

Usage:
    python -B scripts/check-blog-register-status.py [--root <repo>]
    python -B scripts/check-blog-register-status.py --reverse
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

sys.stdout.reconfigure(encoding="utf-8", errors="replace")

_HERE = Path(__file__).resolve().parent
DEFAULT_ROOT = _HERE.parent
REGISTER = "doc/tech-docs/blog-gap-status-2026-12-05.md"
BACKLOG = "doc/tech-docs/gap-register-r419-backlog.md"

# ---------------------------------------------------------------- vocabulary
FIXED = "已修"
PARTLY = "部分修"
OPEN = "未修"
STALE = "过期"
STATES = (FIXED, PARTLY, OPEN, STALE)

STATUS_HEADER = "状态"
TITLE_HEADER = "缺口"

# a status cell: a state, optionally with the round that produced it
STATUS_RE = re.compile(r"^(%s)(（\s*(R[0-9]{3}[a-z]?)\s*）)?$" % "|".join(STATES))
# the marker a ROW opens with (the prose's own copy of the state)
MARKER_RE = re.compile(r"^\*\*(%s)(（\s*(R[0-9]{3}[a-z]?)\s*）)?" % "|".join(STATES))
# a round token, anywhere
ROUND_RE = re.compile(r"(?<![A-Za-z0-9])(R[0-9]{3}[a-z]?)(?![A-Za-z0-9])")
# a pointer at one of §7.2's own rows ("§7.2 row 129" / "§7.2 第 129 行")
PTR_RE = re.compile(r"§7\.2\s*(?:row|第)\s*(\d+)")


def cells(line):
    """The cells GFM sees: an unescaped pipe splits, ``\\|`` does not."""
    s = line.strip()
    if s.startswith("|"):
        s = s[1:]
    if s.endswith("|"):
        s = s[:-1]
    return re.split(r"(?<!\\)\|", s)


def column_index(header_cells, name):
    """The index of the column whose header starts with ``name``.

    ★ BY NAME, NOT BY INDEX ★ the header is the one place that says which
    column is which; an index written down here is a second copy of the
    schema, and the second copy is what goes stale when a column is added.
    """
    for i, h in enumerate(header_cells):
        h = h.strip()
        if h == name or h.startswith(name):
            return i
    return None


def section(text, start_mark, end_mark):
    """The text between two markers (end marker exclusive)."""
    i = text.find(start_mark)
    if i < 0:
        return ""
    j = text.find(end_mark, i + len(start_mark))
    return text[i:] if j < 0 else text[i:j]


def table_of(text):
    """(header cells, rows) of §7.2's table -- rows are lists of cells."""
    seg = section(text, "### 7.2 ", "\n## ")
    if not seg:
        return None, []
    header = None
    rows = []
    for ln in seg.split("\n"):
        if not ln.startswith("|"):
            if header is not None:
                break
            continue
        c = [x.strip() for x in cells(ln)]
        if header is None:
            header = c
            continue
        if set("".join(c)) <= set("-: "):
            continue
        rows.append(c)
    return header, rows


def ledger_of(reg_text, backlog_text):
    """The round LEDGER: the register WITHOUT §7.2's TABLE, plus the backlog.

    ★ WHY THE TABLE, NOT THE SECTION ★ the first version cut the whole
    §7.2 *section* (down to the next ``##``), and that took §7.1d and
    §7.1e with it -- and those two subsections are where R419h is
    documented.  ⇒ the ledger lost a round that really exists, and the
    gate called it "invented".  ⇒ cut the TABLE only.

    ★ WHY §7.2 IS EXCLUDED ★ the table under test is not evidence about
    itself: a round invented in a status cell would enter the ledger
    through the very cell that claims it.
    """
    i = reg_text.find("### 7.2 ")
    if i < 0:
        return reg_text + "\n" + backlog_text
    rest = reg_text[i:]
    # the table ends at the first line after it that is not a table row
    lines = rest.split("\n")
    cut = 0
    started = False
    for off, ln in enumerate(lines):
        if ln.startswith("|"):
            started = True
            cut = off + 1
            continue
        if started:
            break
    j = i + len("\n".join(lines[:cut])) + 1
    outside = reg_text[:i] + reg_text[j:]
    return outside + "\n" + backlog_text


def check(reg_text, backlog_text):
    """The problems, and the rows it read."""
    problems = []
    header, rows = table_of(reg_text)
    if header is None:
        return ["the register has no §7.2 table -- the gate would measure nothing"], []
    if not rows:
        return ["the §7.2 table has no rows -- the gate would measure nothing"], []

    status_idx = column_index(header, STATUS_HEADER)
    title_idx = column_index(header, TITLE_HEADER)
    if status_idx is None:
        problems.append(
            "the §7.2 table has no %r column -- the state of a row must be a "
            "FIELD, not a phrase buried in its prose" % STATUS_HEADER)
        return problems, rows
    if title_idx is None:
        problems.append("the §7.2 table has no %r column" % TITLE_HEADER)
        return problems, rows

    ledger = ledger_of(reg_text, backlog_text)
    known_rounds = set(ROUND_RE.findall(ledger))

    n_fixed = n_partly = n_open = n_stale = 0
    for c in rows:
        if len(c) <= max(status_idx, title_idx):
            problems.append(
                "a §7.2 row has %d cells, the table has %d -- the %r column is "
                "not on every row" % (len(c), len(header), STATUS_HEADER))
            continue
        no = c[0].strip()
        raw_status = c[status_idx].strip()
        title = c[title_idx].strip()

        # --- 2. the vocabulary -------------------------------------------
        sm = STATUS_RE.match(raw_status)
        if not sm:
            problems.append(
                "§7.2 row %s: the status %r is not one of the four states the "
                "register already uses (%s)" % (no, raw_status, " / ".join(STATES)))
            continue
        state = sm.group(1)
        round_token = sm.group(3)

        # --- 3. THE TWO COPIES AGREE --------------------------------------
        mm = MARKER_RE.match(title)
        if not mm:
            problems.append(
                "§7.2 row %s: the prose does not open with a status marker "
                "(**%s…**) -- the state has to be readable from the row itself"
                % (no, " / ".join(STATES)))
        else:
            if mm.group(1) != state:
                problems.append(
                    "§7.2 row %s: the status column says %s but the row's own "
                    "marker says %s -- two copies of one fact, and they "
                    "disagree" % (no, state, mm.group(1)))
            elif mm.group(3) != round_token:
                problems.append(
                    "§7.2 row %s: the status column names %s but the row's own "
                    "marker names %s" % (no, round_token or "(no round)",
                                          mm.group(3) or "(no round)"))

        # --- 4. the round is a real one ------------------------------------
        if round_token and round_token not in known_rounds:
            problems.append(
                "§7.2 row %s: the status names the round %s, and no other part "
                "of the register or the backlog has ever mentioned it -- an "
                "invented round cannot have closed a gap" % (no, round_token))

        # --- 5. an open row points at something ----------------------------
        if state in (OPEN, PARTLY) and "`" not in title:
            problems.append(
                "§7.2 row %s: the row is %s but names nothing checkable (no "
                "code span) -- an open row that points at nothing is a mood, "
                "not a task" % (no, state))

        if state == FIXED:
            n_fixed += 1
        elif state == PARTLY:
            n_partly += 1
        elif state == OPEN:
            n_open += 1
        else:
            n_stale += 1

    # --- 6. every §7.2 pointer resolves to a row that EXISTS --------------
    # ★ A POINTER IS A PROMISE THAT THE TARGET IS THERE ★ the register's own
    #   prose points at its rows ("§7.2 row 129").  When a row is renumbered
    #   or removed, the pointer keeps its old number and sends the reader to
    #   the wrong row -- or to nothing.  R488 found one that had been wrong
    #   since the row was first registered (the backlog said "§7.2 row 130"
    #   for a row that was numbered 129).
    #   ★ WHAT THIS CHECK IS, AND WHAT IT IS NOT ★ the number must EXIST --
    #   that is mechanical.  Whether the pointed-at row is the row the
    #   sentence MEANS is READ, not measured: a pointer can resolve and
    #   still be about the wrong row (R488's off-by-one resolved fine).
    known = set()
    for c in rows:
        if c and re.fullmatch(r"\d+", c[0].strip()):
            known.add(int(c[0].strip()))
    for label, text in (("register", reg_text), ("backlog", backlog_text)):
        for m in PTR_RE.finditer(text):
            n = int(m.group(1))
            if n not in known:
                problems.append(
                    "the %s points at §7.2 row %d, and there is no such row -- "
                    "a pointer to a row that is not there sends the reader "
                    "looking for it" % (label, n))

    print("=== §7.2 rows: %d  (已修 %d / 部分修 %d / 未修 %d / 过期 %d)"
          % (len(rows), n_fixed, n_partly, n_open, n_stale))
    return problems, rows


# ------------------------------------------------------------------ fixtures
def fixture(rows_72=None, ledger=""):
    """★ A SYNTHETIC REGISTER, NOT THE REAL ONE ★ a gauge that measures the
    register itself drifts with it (the day a row is reworded, the gauge
    goes red -- and what is red is not the gauge).  ⇒ the states must be
    provable on a fixture nobody edits.
    """
    if rows_72 is None:
        rows_72 = [
            "| 1 | 已修（R419d） | **已修（R419d）—— 一条缺口** —— `Foo.bar` 的说法 | `Foo.bar` | `x-1-one` |",
            "| 2 | 未修 | **未修 —— 另一条缺口** —— `Baz.qux` 的说法 | `Baz.qux` | `x-2-two` |",
        ]
    register = (
        "### 7.2 其它\n\n"
        "| # | 状态 | 缺口 | 位置 | slug |\n"
        "|---|---|---|---|---|\n"
        + "\n".join(rows_72) + "\n\n"
        "## 八、别的\n\nR419d 在别处也出现过。\n")
    return register, ledger + "\nR419d 在别处也出现过。\n"


def self_check():
    """★ THE GAUGE'S OWN GAUGE ★ the states must be tellable apart."""
    ok = True

    reg, bkl = fixture()
    p, _ = check(reg, bkl)
    if p:
        print("  X 自检：一个正确的状态被判成有问题：%s" % p[0])
        ok = False

    cases = [
        ("no status column",
         (reg.replace("| # | 状态 | 缺口 | 位置 | slug |", "| # | 缺口 | 位置 | slug |")
             .replace("| 1 | 已修（R419d） |", "| 1 |").replace("| 2 | 未修 |", "| 2 |")),
         "状态"),
        ("the two copies disagree",
         reg.replace("| 1 | 已修（R419d） |", "| 1 | 未修 |"),
         "disagree"),
        ("an invented round",
         reg.replace("| 1 | 已修（R419d） |", "| 1 | 已修（R999） |")
            .replace("**已修（R419d）——", "**已修（R999）——"),
         "invented round"),
        ("a status outside the vocabulary",
         reg.replace("| 1 | 已修（R419d） |", "| 1 | 差不多修好了 |"),
         "not one of the four states"),
        ("an open row that points at nothing",
         reg.replace("`Baz.qux` 的说法", "没有锚点"),
         "points at nothing"),
        ("a pointer at a row that is not there",
         reg.replace("`Baz.qux` 的说法", "`Baz.qux` 的说法（见 §7.2 第 999 行）"),
         "no such row"),
    ]
    for label, text, expect in cases:
        p, _ = check(text, bkl)
        if not any(expect in x for x in p):
            print("  X 自检：%s 与别的问题分不开（%s）" % (label, p[:1]))
            ok = False

    return ok


# ------------------------------------------------------------------- reverse
#   label, what the mutation does, what the report must say
REVERSE_MUTATIONS = [
    ("状态列与正文不一致", "disagree", "disagree"),
    ("凭空的轮次", "invented-round", "invented round"),
    ("删掉状态列", "drop-column", "状态"),
    ("状态不在词汇表里", "bad-vocabulary", "not one of the four states"),
    ("未修行不点锚点", "no-anchor", "points at nothing"),
    ("指向不存在的行", "dangling-pointer", "no such row"),
    ("正文措辞改一改（必须保持绿）", "reword", None),
]


def run_reverse(root):
    """Mutate the register and prove the gate bites -- each mutation for its
    OWN reason, and one that must stay GREEN."""
    path = root / REGISTER
    if not path.exists():
        print("NOT MEASURED: %s does not exist" % REGISTER)
        return 2
    original = path.read_text(encoding="utf-8")
    backlog = (root / BACKLOG).read_text(encoding="utf-8") if (root / BACKLOG).exists() else ""
    lines = original.split("\n")

    # the first numbered row of §7.2, and the first OPEN one
    seg = section(original, "### 7.2 ", "\n## ")
    seg_off = original[:original.index("### 7.2 ")].count("\n")
    idx_fixed = idx_open = None
    for off, ln in enumerate(seg.split("\n")):
        if not re.match(r"^\|\s*\d+\s*\|", ln):
            continue
        c = [x.strip() for x in cells(ln)]
        if len(c) < 5:
            continue
        if c[1].startswith(OPEN) and idx_open is None:
            idx_open = seg_off + off
        if c[1].startswith(FIXED) and idx_fixed is None:
            idx_fixed = seg_off + off
    if idx_fixed is None:
        print("  X SETUP BROKEN: no 已修 row to mutate")
        return 1

    missed = []
    for label, kind, expect in REVERSE_MUTATIONS:
        if kind == "no-anchor":
            if idx_open is None:
                print("  X SETUP BROKEN: %s -- no 未修 row to mutate" % label)
                missed.append(label)
                continue
            idx = idx_open
        else:
            idx = idx_fixed
        mutated = mutate(lines, kind, idx)
        text2 = "\n".join(mutated)
        problems, _rows = check(text2, backlog)
        if expect is None:
            if problems:
                print("  X %-52s -> turned RED (it must stay GREEN): %s"
                      % (label, problems[0][:90]))
                missed.append(label)
            else:
                print("  OK %-52s -> stayed GREEN (as it must)" % label)
            continue
        if not problems:
            print("  X %-52s -> NOT CAUGHT (the mutation survived)" % label)
            missed.append(label)
        elif not any(expect in p for p in problems):
            print("  X %-52s -> caught, but for the WRONG reason (%s)"
                  % (label, problems[0][:90]))
            missed.append(label)
        else:
            print("  OK %-52s -> caught (%s)" % (label, expect))

    print()
    if missed:
        print("REVERSE BROKEN: %d mutation(s) survived" % len(missed))
        return 1
    print("OK: every mutation was caught (%d reverse check(s))"
          % len(REVERSE_MUTATIONS))
    return 0


def mutate(lines, kind, idx):
    """A copy of ``lines`` with one mutation applied."""
    out = list(lines)
    ln = out[idx]
    c = [x.strip() for x in cells(ln)]
    if kind == "disagree":
        c[1] = OPEN
        out[idx] = "| " + " | ".join(c) + " |"
    elif kind == "invented-round":
        c[1] = "%s（R999）" % FIXED
        c[2] = re.sub(r"（R[0-9]{3}[a-z]?）", "（R999）", c[2], count=1)
        out[idx] = "| " + " | ".join(c) + " |"
    elif kind == "bad-vocabulary":
        c[1] = "差不多修好了"
        out[idx] = "| " + " | ".join(c) + " |"
    elif kind == "no-anchor":
        # ★ EVERY code span, not the first one ★ a row whose title still
        # has one code span left still points at something -- and the
        # mutation would have "survived" for a reason that has nothing to
        # do with the rule.
        c[2] = re.sub(r"`[^`]*`", "它", c[2])
        out[idx] = "| " + " | ".join(c) + " |"
    elif kind == "reword":
        # ★ ONLY THE WORDING ★ the marker stays, so the two copies still agree
        c[2] = c[2].replace("的", "之")
        out[idx] = "| " + " | ".join(c) + " |"
    elif kind == "dangling-pointer":
        # ★ A POINTER AT A ROW THAT IS NOT THERE ★ the row keeps its
        #   status and its marker, so every OTHER rule stays green -- only
        #   the pointer rule can catch this one.
        c[2] = c[2] + "（见 §7.2 第 999 行）"
        out[idx] = "| " + " | ".join(c) + " |"
    elif kind == "drop-column":
        new = []
        for i, l in enumerate(out):
            if not l.startswith("|"):
                new.append(l)
                continue
            cc = [x.strip() for x in cells(l)]
            if i == idx - 2:
                new.append("| # | 缺口 | 位置 | slug |")
                continue
            if i == idx - 1:
                new.append("|---|---|---|---|")
                continue
            if len(cc) >= 5 and re.match(r"^\d+$", cc[0]):
                del cc[1]
            new.append("| " + " | ".join(cc) + " |")
        out = new
    else:
        raise AssertionError("unknown mutation kind: %s" % kind)
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=None)
    ap.add_argument("--reverse", action="store_true")
    args = ap.parse_args()
    root = Path(args.root) if args.root else DEFAULT_ROOT

    print("=== 量具自检 ===")
    if not self_check():
        print("  X 自检没过 -- 量具自己都说不清状态，那它量什么都不算数")
        return 2
    print("  OK 自检通过")
    print()

    if args.reverse:
        return run_reverse(root)

    path = root / REGISTER
    if not path.exists():
        print("NOT MEASURED: %s does not exist" % REGISTER)
        return 2
    try:
        reg_text = path.read_text(encoding="utf-8")
    except OSError as exc:
        print("NOT MEASURED: the register is not readable: %s" % exc)
        return 2
    bpath = root / BACKLOG
    backlog = bpath.read_text(encoding="utf-8") if bpath.exists() else ""

    problems, _rows = check(reg_text, backlog)
    for p in problems:
        print("  X " + p)
    print()
    if problems:
        print("BROKEN: %d problem(s)" % len(problems))
        return 1
    print("OK: every row carries a status, and the two copies of it agree.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
