#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""★ CHECK THE GAP REGISTER'S OWN ARITHMETIC — EVERY COUNT MUST BE RECOMPUTABLE ★

The register (``doc/tech-docs/blog-gap-status-2026-12-05.md``) states counts in
several places: the §2.1 table, the §2.2 table, the §2.4 current-state line,
the §十 summary and the per-article headings in §六.  A count that is **typed
in twice** is a count that will drift, and the document's own rule says the
opposite: "two places disagree ⇒ one of them is stale" — but that rule only
works if somebody **checks** it.

★ WHY THIS CHECK EXISTS ★ the sentence "两处对不上就是其中一处过期了" was an
*assertion*, not a check: nothing recomputed the numbers, so nothing noticed
that the register had grown a second base.  The peer review of 2026-12-07 found
it: §2.1 counts the **numbered gap lists** only, while the §六 headings count
**every gap the article states** (numbered lists **plus** §2.2's scattered body
items).  Two articles have scattered items, so those two had **two different
totals** for the same article — and the §2.1 header claimed the two sections
were "逐篇一致" ⇒ a reader comparing them saw a difference of 5 / 10 and could
not tell which one was stale.

⇒ So this check:
  1. **recomputes** every count from the tables it lives in (a count that
     cannot be recomputed is a count that cannot be maintained);
  2. **cross-checks** §2.1 against the §六 per-article headings;
  3. ★ **and now checks the two bases are NAMED** ★ an article that has §2.2
     items must have a §六 heading that says so ("§2.1 的 N 条 + §2.2 的 M 条"),
     and an article that has none must not mention §2.2 at all ⇒ **one article
     can never quietly carry two totals again**.

★ THREE STATES, NOT TWO ★ (same rule as ``check-blog-baseline.py``)
  ``0`` OK — every count recomputes and every base is named.
  ``1`` BROKEN — a count does not recompute, or a base is not named.
  ``2`` NOT MEASURED — the register document could not be read.  **That is not
  a pass.**

Usage:

    python scripts/check-blog-register-selfcheck.py [--doc <path-to-register>]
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
DEFAULT_DOC = _HERE.parent / "doc" / "tech-docs" / "blog-gap-status-2026-12-05.md"
DEFAULT_BACKLOG = _HERE.parent / "doc" / "tech-docs" / "gap-register-r419-backlog.md"

fail = []


def bad(msg):
    fail.append(msg)
    print("  X " + msg)


def table_after(text, anchor, stop):
    """The markdown table rows that follow ``anchor``."""
    seg = text.split(anchor, 1)[1].split(stop, 1)[0]
    out = []
    started = False
    for ln in seg.split("\n"):
        if ln.startswith("|"):
            started = True
            out.append(ln)
        elif started:
            break
    return out


def cells(row):
    return [x.strip().replace("**", "") for x in row.split("|")[1:-1]]


def main():
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass

    ap = argparse.ArgumentParser()
    ap.add_argument("--doc", default=None, help="path to the register document")
    ap.add_argument("--backlog", default=None, help="path to the backlog document")
    args = ap.parse_args()

    doc_path = Path(args.doc) if args.doc else DEFAULT_DOC
    backlog_path = Path(args.backlog) if args.backlog else DEFAULT_BACKLOG
    try:
        text = doc_path.read_text(encoding="utf-8")
    except OSError as exc:
        print("NOT MEASURED: the register document is not readable: %s" % exc)
        return 2

    print("register: %s" % doc_path)

    # ------------------------------------------------------------ §2.1
    rows = []
    for ln in table_after(text, "### 2.1 ", "\n### 2.2")[2:]:
        p = cells(ln)
        if len(p) >= 7 and all(re.fullmatch(r"\d+", p[i]) for i in (2, 3, 4)):
            rows.append((p[0], int(p[2]), int(p[3]), int(p[4]), int(p[5]), int(p[6])))

    per = [r for r in rows if not r[0].startswith("小计")]
    sub = [r for r in rows if r[0].startswith("小计")]
    print("=== §2.1 per-article ===")
    tot_items = tot_f = tot_p = tot_o = 0
    for name, items, f, p, o, st in per:
        ok = (f + p + o == items)
        if not ok:
            bad("§2.1 %s: %d+%d+%d != %d" % (name, f, p, o, items))
        print("  %-26s items=%3d  %2d/%2d/%3d  %s"
              % (name, items, f, p, o, "OK" if ok else "MISMATCH"))
        tot_items += items
        tot_f += f
        tot_p += p
        tot_o += o
    print("  derived  items=%d fixed=%d partial=%d open=%d"
          % (tot_items, tot_f, tot_p, tot_o))

    if not sub:
        bad("§2.1 subtotal row not found")
    else:
        _, items, f, p, o, st = sub[0]
        print("  stated   items=%d fixed=%d partial=%d open=%d" % (items, f, p, o))
        if (items, f, p, o) != (tot_items, tot_f, tot_p, tot_o):
            bad("§2.1 subtotal %d/%d/%d/%d != derived %d/%d/%d/%d"
                % (items, f, p, o, tot_items, tot_f, tot_p, tot_o))
        else:
            print("  OK subtotal == derived")

    # ------------------------------------------------------- §2.2 / §2.3
    s22 = {}
    s22_sub = None
    for ln in table_after(text, "### 2.2 ", "\n### 2.3")[2:]:
        p = cells(ln)
        if len(p) >= 5 and all(re.fullmatch(r"\d+", p[i]) for i in (2, 3, 4)):
            if p[0].startswith("小计"):
                s22_sub = (int(p[2]), int(p[3]), int(p[4]))
            else:
                s22[p[0]] = (int(p[2]), int(p[3]), int(p[4]))
    print("=== §2.2 rows: %s" % s22)
    s2_items = sum(v[0] for v in s22.values())
    s2_f = sum(v[1] for v in s22.values())
    s2_o = sum(v[2] for v in s22.values())
    print("  derived items=%d fixed=%d open=%d  stated 小计=%s"
          % (s2_items, s2_f, s2_o, s22_sub))
    if s22_sub != (s2_items, s2_f, s2_o):
        bad("§2.2 stated subtotal %s != derived %s"
            % (s22_sub, (s2_items, s2_f, s2_o)))

    seg23 = text.split("### 2.3 ", 1)[1].split("\n### 2.4 ", 1)[0]
    s23 = seg23.count("| **已修（")
    print("=== §2.3 '已修' rows: %d" % s23)

    TOTAL = tot_items + s2_items + s23 - 1
    WANT = (tot_f + s2_f + s23 - 1, tot_p, tot_o + s2_o)
    print("=== total = %d + %d + %d - 1 = %d" % (tot_items, s2_items, s23, TOTAL))
    print("=== states across 2.1+2.2+2.3-1 = %s" % (WANT,))

    # -------------------------------------------------------- §2.4 / §十
    cur = re.search(
        r"当前状态（[^）]*）：已修 (\d+) / 部分修 (\d+) / 未修 (\d+) / 过期 (\d+)"
        r"\*\*（(\d+) \+ (\d+) \+ (\d+) = (\d+) ✓）", text)
    if not cur:
        bad("§2.4 current-state line not found")
    else:
        f, p, o, st = (int(cur.group(i)) for i in (1, 2, 3, 4))
        sf, sp, so, tt = (int(cur.group(i)) for i in (5, 6, 7, 8))
        print("=== §2.4 current: %d/%d/%d/%d  (sum line %d+%d+%d=%d)"
              % (f, p, o, st, sf, sp, so, tt))
        if (f, p, o) != WANT:
            bad("§2.4 current %d/%d/%d != derived %s" % (f, p, o, WANT))
        if (sf, sp, so, tt) != (f, p, o, f + p + o):
            bad("§2.4 sum line %s != current %s" % ((sf, sp, so, tt), (f, p, o, f + p + o)))
        if tt != TOTAL:
            bad("§2.4 current total %d != computed %d" % (tt, TOTAL))

    sec10 = re.search(
        r"\*\*博客条目\*\*：(\d+) 条里\*\*已修 (\d+) / 部分修 (\d+) / 未修 (\d+)\*\*", text)
    if not sec10:
        bad("§十 total line not found")
    else:
        t, f, p, o = (int(x) for x in sec10.groups())
        print("=== §十: %d 条  %d/%d/%d" % (t, f, p, o))
        if t != TOTAL:
            bad("§十 total %d != computed %d" % (t, TOTAL))
        if (f, p, o) != WANT:
            bad("§十 states %d/%d/%d != derived %s" % (f, p, o, WANT))

    # ------------------------------------- §六 headings vs §2.1 (+ §2.2)
    print("=== §6 headings vs §2.1 (+§2.2 where the article has one) ===")
    if "## 六、分篇小结" not in text:
        bad("§六 section not found")
    else:
        sec6 = text.split("## 六、分篇小结", 1)[1].split("\n## 七、", 1)[0]
        t21 = {r[0]: r for r in per}
        for m in re.finditer(r"^### ([a-z0-9\-]+)（(.+?)）", sec6, re.M):
            art, body = m.group(1), m.group(2)
            base = t21.get(art)
            if base is None:
                bad("§6 %s: not in the §2.1 table" % art)
                continue
            items, f, p, o = base[1], base[2], base[3], base[4]
            if art in s22:
                i2, f2, o2 = s22[art]
                items += i2
                f += f2
                o += o2
            mitems = re.match(r"(\d+)(?: \+ (\d+))? 条", body)
            if not mitems:
                bad("§6 %s: cannot read the item count from the header: %s" % (art, body))
                continue
            hi = int(mitems.group(1))
            hi2 = int(mitems.group(2)) if mitems.group(2) else 0
            ms = re.search(r"关了 (\d+) 条，(?:部分修 (\d+) 条，)?剩 (\d+) 条", body)
            if ms:
                hf = int(ms.group(1))
                hp = int(ms.group(2)) if ms.group(2) else 0
                ho = int(ms.group(3))
            elif "全未修" in body:
                hf, hp, ho = 0, 0, items
            elif re.search(r"\d+ 已修", body):
                hf = sum(int(x) for x in re.findall(r"(\d+) 已修", body))
                hp = sum(int(x) for x in re.findall(r"(\d+) 部分修", body))
                ho = sum(int(x) for x in re.findall(r"(\d+) 未修", body))
            else:
                bad("§6 %s: cannot read the three states from the header: %s" % (art, body))
                continue
            want = (hi + hi2, f, p, o)
            got = (items, hf, hp, ho)
            ok = want == got
            if not ok:
                bad("§6 %s: header says %s but §2.1(+§2.2) says %s" % (art, got, want))

            # ★ THE TWO BASES MUST BE NAMED ★ an article with scattered body
            # items has two totals; the heading has to say which is which, or a
            # reader comparing it with §2.1 sees a difference and cannot tell
            # which of the two is stale.
            if art in s22:
                if "§2.1" not in body or "§2.2" not in body:
                    bad("§6 %s: this article HAS §2.2 items (%d of them) but its heading "
                        "does not name both bases — it reads %r ⇒ the reader cannot tell "
                        "which total is which" % (art, s22[art][0], body))
            elif "§2.2" in body:
                bad("§6 %s: the heading mentions §2.2 but the article has no §2.2 row" % art)
            print("  %-26s §6=%s  §2.1+2.2=%s  bases named: %s  %s"
                  % (art, got, want, "both" if art in s22 else "single",
                     "OK" if ok else "MISMATCH"))

    # --------------------------- the §2.1 header's claim must be scoped
    head = text.split("### 2.1 ", 1)[1].split("\n### 2.2", 1)[0]
    claim = None
    for ln in head.split("\n"):
        if "与 §六" in ln:
            claim = ln
            break
    if claim is None:
        bad("§2.1: the header's consistency claim about §六 was not found")
    elif "不含 §2.2" not in claim:
        bad("§2.1: the header claims it agrees with §六 '逐篇一致' without scoping the "
            "claim to the §2.1 base ⇒ articles with §2.2 items have two totals and the "
            "reader cannot tell which is stale")
    else:
        print("=== §2.1 header claim is scoped to the §2.1 base ===")

    # ------------- R420m: B17's per-section counts must RECOMPUTE -----
    #  A number that cannot be recomputed from the file it lives in is a
    #  second copy of the truth. B17's prose said "§7.2 57" when §7.2 had
    #  50 rows -- and nothing caught it, because nobody recounted.
    print("=== B17's per-section row counts vs the tables they name ===")
    try:
        backlog = backlog_path.read_text(encoding="utf-8")
    except OSError as exc:
        print("NOT MEASURED: the backlog document is not readable: %s" % exc)
        return 2

    # §7.2's rows are split by a blank line (the table was extended over
    # several rounds), so the contiguous-table helper only sees the first
    # half — count every numbered row in the section instead.
    seg_72 = text.split("### 7.2 ", 1)[1].split("\n---", 1)[0]
    counted = {
        "§2.3": len(table_after(text, "### 2.3 ", "\n### 2.4")) - 2,
        "§三": len(table_after(text, "## 三、", "\n## 四、")) - 2,
        "§四": len(table_after(text, "## 四、", "\n## 五、")) - 2,
        "§五": len(table_after(text, "## 五、", "\n## 六、")) - 2,
        "§7.2": len([ln for ln in seg_72.split("\n") if re.match(r"^\|\s*\d+\s*\|", ln)]),
    }

    m = re.search(
        r"(\d+)\s+item-level rows carry an identity today\s*\n\s*\(([^)]*)\)",
        backlog)
    if m is None:
        bad("B17: the 'item-level rows' sentence was not found — the gate cannot "
            "check a number it cannot find")
    else:
        stated_total = int(m.group(1))
        claimed = {}
        for part in m.group(2).split("+"):
            part = part.strip()
            mm = re.match(r"(§[^\s]+)\s+(\d+)$", part)
            if mm:
                claimed[mm.group(1)] = int(mm.group(2))
        for key, want in counted.items():
            got = claimed.get(key)
            if got is None:
                bad("B17: the sentence does not name %s's row count" % key)
            elif got != want:
                bad("B17: it says %s has %d rows; the table has %d" % (key, got, want))
        if claimed and sum(claimed.values()) != stated_total:
            bad("B17: it says %d item-level rows but the parts sum to %d"
                % (stated_total, sum(claimed.values())))
        if claimed and sum(counted.values()) != stated_total:
            bad("B17: it says %d item-level rows but the tables hold %d"
                % (stated_total, sum(counted.values())))
        if not fail:
            print("  OK B17's counts recompute: %s = %d" % (counted, sum(counted.values())))

    print()
    if fail:
        print("BROKEN: %d problem(s)" % len(fail))
        return 1
    print("OK: every count in the register recomputes, and every base is named.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
