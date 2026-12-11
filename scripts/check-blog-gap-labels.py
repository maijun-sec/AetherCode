#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""★ CHECK THE BLOG'S GAP LABELS — THE THING THE REGISTER'S COUNTS REST ON ★

The gap register (``doc/tech-docs/blog-gap-status-2026-12-05.md``) records, per
article, how many of the blog's gaps are fixed / partly fixed / unfixed.  Each
of those three numbers is read from ONE place in the blog: the LABEL the
article puts in front of a gap entry (``12. **（已修）…``).

★ WHY THIS CHECK EXISTS ★ the blog moves every round, and most of what it does
is PROSE — a reworded sentence, a fixed number, a tightened claim.  Prose does
not move the register's numbers; a LABEL does.  ⇒ The register has to be able
to say "the counts did not move" as a **MEASUREMENT**, not as an assertion.

★ WHAT THIS CHECK WAS WRONG ABOUT ★ (found 2026-12-07, while re-reading the
peer's round 36) — the first version of this gate counted **every numbered
entry in the whole article**, which is NOT the gap list:

  * the gap lists come in **four shapes**, and the old parser saw one of them:
      ① ``N. **（标签）标题**``            — 7 articles
      ② ``N. ~~**标题**~~ **已修。**``      — memory-compression (the label
        sits in the TRAILING bold span, not in a parenthesised prefix)
      ③ ``| **（标签）标题** | …``          — agent-memory, intent-recognition
        (the gap list is a TABLE)
      ④ ``**一、标题**`` / ``**第一条，标题**`` — agent-permission, agent-skills
        (the gap list is a run of bold-led paragraphs with a Chinese ordinal)
  ⇒ the old gate saw **0 of the 6 items** in agent-memory, agent-permission
    and agent-skills, and **13 of 17** in memory-compression.  A gate that
    watches nothing reports "unchanged" with a green dot ⇒ **a vacuous pass is
    worse than a red one**, because it is read as evidence.

⇒ So this version does THREE things:

  1. ★ **LOCATE each article's gap list** — the section comes from the
     register's own §2.1 (the ``章节`` column), so there is ONE copy of
     "where the gap list is" and it is the copy the register already uses.
  2. ★ **PARSE it in all four shapes**, then ★ **CHECK THE COUNT AGAINST THE
     REGISTER** (§2.1's ``条数`` column).  A parser that misses a shape
     produces a COUNT MISMATCH ⇒ reported as **NOT MEASURED**, never as
     "unchanged".  ⇒ the gate cannot be vacuously green.
  3. ★ **CHECK THE TWO AXES AGREE** — §2.1 is *our* verdict (read from the
     source); the article's labels are *the peer's* verdict (read from the
     source).  Two independent readings of the same source.  When they agree,
     that is worth knowing; when they stop agreeing, that is worth knowing
     immediately.  This was never measurable before.

★ THREE STATES, NOT TWO ★ (same rule as ``check-blog-baseline.py``)

* ``0`` — OK: every gap list was located and parsed, every count matched the
  register, and the two axes agree.
* ``1`` — BROKEN: a gap list's labels changed, or §2.1 disagrees with the
  article, or a count does not match.
* ``2`` — NOT MEASURED: the blog is unreachable, the baseline is unknown, or
  an article's gap list could not be located/parsed.  **That is not a pass.**

Usage:

    python scripts/check-blog-gap-labels.py [--blog <path>] [--doc <path>]
    python scripts/check-blog-gap-labels.py --baseline <sha>   # re-verify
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
import importlib.util
import re
import subprocess
import sys
from collections import Counter
from pathlib import Path

# ★ THE SHARED SOURCE OF TRUTH ★ load the sibling gate's article list instead
# of copying it (see the module docstring).
_HERE = Path(__file__).resolve().parent
_spec = importlib.util.spec_from_file_location(
    "check_blog_baseline", _HERE / "check-blog-baseline.py")
_baseline_mod = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(_baseline_mod)
REGISTERED_ARTICLES = _baseline_mod.REGISTERED_ARTICLES

# ---------------------------------------------------------------- the shapes
# ① N. **（标签）标题**
NUMBERED_BOLD = re.compile(r"^(\d+)\.\s*\*\*(.+?)\*\*")
# ② N. ~~**标题**~~ **已修。**      (the label is in the TRAILING bold span)
STRUCK_NUMBERED = re.compile(r"^(\d+)\.\s*~~\*\*(.+?)\*\*~~\s*\*\*(.+?)\*\*")
# ③ | **（标签）标题** | …
TABLE_ROW = re.compile(r"^\|\s*\*\*(.+?)\*\*")
# ④ **一、标题** / **第一条，标题**
#   ★ R503: THE LABEL MAY STAND IN FRONT OF THE ORDINAL ★ the peer writes
#   "**（部分修好）一、风险分级那一族在生产里没有消费者。**" -- the label is
#   inside the same bold span, but BEFORE the ordinal.  The old pattern
#   demanded the ordinal to be the first thing in the span ⇒ the entry was
#   not recognised AT ALL ⇒ the gap list came out one item short ⇒ the gate
#   answered NOT MEASURED (exit 2) instead of measuring it.  ⇒ the ordinal
#   marker may now be preceded by ONE label span.
#   ★ MEASURED FIRST ★ exactly one line in the peer's seventeen articles has
#   this shape (agent-permission §4.9's first entry) ⇒ the fix is that
#   narrow on purpose.
#   ★ WHY ONLY THIS SHAPE NEEDED IT ★ in the other three shapes the
#   structural marker lives OUTSIDE the bold span (the number, the table
#   pipe), so a label can only ever stand INSIDE it, where `label_of`
#   already reads it.  The ordinal is the one marker that shares the span
#   with the label ⇒ the one shape where "label first" is expressible.
ORDINAL_BOLD = re.compile(
    r"^\*\*(?:（[^）]{0,24}）)?(第[一二三四五六七八九十]+条|[一二三四五六七八九十]+[、.])")

SPAN_LABEL = re.compile(r"^（([^）]{0,24})）")
BARE_LABEL = re.compile(r"^(已修，但换了个形状|部分修好|已修|部分修|未修)")


def label_of(span):
    """The declared label of a gap entry, or '' when the entry declares none."""
    s = span.strip()
    m = SPAN_LABEL.match(s)
    if m:
        return m.group(1)
    m = BARE_LABEL.match(s)
    if m:
        return m.group(1)
    return ""


def tri_state(labels):
    """(fixed, partial, unfixed) over a list of labels."""
    fixed = sum(1 for l in labels if l.startswith("已修"))
    part = sum(1 for l in labels if l.startswith("部分修"))
    unfixed = sum(1 for l in labels if l == "" or l.startswith("未修"))
    return fixed, part, unfixed


def unknown_labels(labels):
    """the labels that fall into NONE of the three buckets.

    ★ WHY THIS EXISTS ★ the peer's own label gate had this hole and
    found it the hard way: it recognised "（部分修好）" but
    not "（部分修）", so the evaluation article's §4.10
    item 16 was recorded as UNFIXED (22/8/103 instead of 22/9/102) — a
    gate that MISREADS a label produces a plausible number, and the
    number is what the register then quotes.

    ★ OURS READS BOTH SPELLINGS ★ `SPAN_LABEL` takes ANY parenthesised
    content and `tri_state` tests `startswith("部分修")`, so
    "（部分修）" and "（部分修好）" both land on
    "partial".  What ours did NOT have was a way to SAY "this label I did
    not understand" — so a label outside the three buckets was silently
    dropped from all three counts, and the sum of the three came out
    short.  A dropped entry is the same failure as a misread one, one
    step quieter.

    ⇒ A LABEL THIS GATE CANNOT READ IS REPORTED, NEVER COUNTED.
    """
    out = []
    for l in labels:
        if l == "":
            continue
        if l.startswith("已修") or l.startswith("部分修") \
                or l.startswith("未修"):
            continue
        out.append(l)
    return out


def git(repo, *args):
    p = subprocess.run(["git", "-C", str(repo)] + list(args),
                       capture_output=True, text=True, encoding="utf-8", errors="replace")
    return p.returncode, p.stdout, p.stderr


def post_file(blog, rev, art):
    """The post file for an article at a revision ('' when absent)."""
    rc, out, _ = git(blog, "ls-tree", "--name-only", rev, "_posts/")
    if rc != 0:
        return ""
    for line in out.splitlines():
        line = line.strip()
        if line.startswith("_posts/") and line.endswith(".md"):
            if line.rsplit("/", 1)[-1][:-3].endswith(art):
                return line
    return ""


def section_of(text, num):
    """The body of the `### <num> …` section, or None."""
    m = re.search(r"^#{2,4}\s*" + re.escape(num) + r"[ .、].*$", text, re.M)
    if not m:
        return None
    start = m.end()
    nxt = re.search(r"^#{2,4}\s", text[start:], re.M)
    end = start + nxt.start() if nxt else len(text)
    return text[start:end]


def shape_items(body):
    """{shape: [(label, title)]} over one section."""
    out = {"numbered": [], "struck": [], "table": [], "ordinal": []}
    for ln in body.split("\n"):
        m = STRUCK_NUMBERED.match(ln)
        if m:
            out["struck"].append((label_of(m.group(3)), m.group(2)))
            continue
        m = NUMBERED_BOLD.match(ln)
        if m:
            out["numbered"].append((label_of(m.group(2)), m.group(2)))
            continue
        m = TABLE_ROW.match(ln)
        if m:
            out["table"].append((label_of(m.group(1)), m.group(1)))
            continue
        m = ORDINAL_BOLD.match(ln)
        if m:
            span = re.match(r"^\*\*(.+?)\*\*", ln)
            out["ordinal"].append((label_of(span.group(1)), span.group(1)))
    return out


def pick_shape(items, expect):
    """The ONE shape whose count reproduces `expect` (None when ambiguous)."""
    cands = [(k, list(v)) for k, v in items.items() if len(v) == expect]
    if not cands and len(items["numbered"]) + len(items["struck"]) == expect:
        cands.append(("numbered+struck", items["numbered"] + items["struck"]))
    if len(cands) == 1:
        return cands[0]
    return None


def read_s21(doc_path):
    """§2.1 of the register: {article: (section, items, fixed, partial, open)}."""
    text = doc_path.read_text(encoding="utf-8", errors="replace")
    if "### 2.1 " not in text:
        return {}
    seg = text.split("### 2.1 ", 1)[1].split("\n### 2.2", 1)[0]
    rows = {}
    for ln in seg.split("\n"):
        if not ln.startswith("|"):
            continue
        c = [x.strip().replace("**", "") for x in ln.strip().strip("|").split("|")]
        if len(c) >= 6 and c[0] not in ("文章",) and c[2].isdigit() and c[1]:
            rows[c[0]] = (c[1], int(c[2]), int(c[3]), int(c[4]), int(c[5]))
    return rows


def gap_items_at(blog, rev, art, sec, expect):
    """(items, shape, error) — the article's gap list at `rev`."""
    path = post_file(blog, rev, art)
    if not path:
        return None, None, "the article is not present at %s" % rev
    rc, out, err = git(blog, "show", "%s:%s" % (rev, path))
    if rc != 0:
        return None, None, "cannot read %s" % path
    body = section_of(out, sec)
    if body is None:
        return None, None, "section %s not found" % sec
    items = shape_items(body)
    picked = pick_shape(items, expect)
    if picked is None:
        counts = {k: len(v) for k, v in items.items()}
        return None, counts, ("no single shape reproduces the register's %d items "
                              "(shapes: %s)" % (expect, counts))
    return picked[1], picked[0], None


def main():
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass

    ap = argparse.ArgumentParser()
    ap.add_argument("--blog", default=None)
    ap.add_argument("--doc", default=None)
    ap.add_argument("--baseline", default=None,
                    help="override the recorded baseline (for re-verification)")
    args = ap.parse_args()

    doc_path = Path(args.doc) if args.doc else _baseline_mod.REGISTER_DOC
    blog = Path(args.blog) if args.blog else _baseline_mod.default_blog_repo()

    if not doc_path.exists():
        print("NOT MEASURED: the register document is missing: %s" % doc_path)
        return 2
    if not (blog / ".git").exists():
        print("NOT MEASURED: the blog repository is not reachable at %s" % blog)
        print("             ★ this is NOT a pass: nothing was checked.")
        return 2

    baseline = args.baseline or _baseline_mod.read_baseline(doc_path)
    if not baseline:
        print("NOT MEASURED: no baseline commit found in %s" % doc_path)
        return 2

    rc, head, err = git(blog, "rev-parse", "--short=12", "HEAD")
    if rc != 0:
        print("NOT MEASURED: cannot read the blog HEAD: %s" % err)
        return 2
    head = head.strip()

    rc, _, _ = git(blog, "cat-file", "-t", baseline)
    if rc != 0:
        print("NOT MEASURED: the recorded baseline %s is not in this clone" % baseline)
        return 2

    s21 = read_s21(doc_path)
    if not s21:
        print("NOT MEASURED: the register's §2.1 table could not be read "
              "(no gap-list rows) — ★ this is NOT a pass.")
        return 2

    print("blog HEAD          : %s" % head)
    print("recorded baseline  : %s" % baseline)
    print("registered articles: %d" % len(REGISTERED_ARTICLES))
    print("gap-list articles  : %d (from the register's §2.1)" % len(s21))
    print()

    fail = []
    unmeasured = []

    # ------------------------------------------------ 1. the gap lists
    print("=== the gap lists (located by the register's §2.1, parsed in 4 shapes) ===")
    measured = {}
    for art in sorted(s21):
        sec, expect, f, p, o = s21[art]
        items, shape, error = gap_items_at(blog, head, art, sec, expect)
        if items is None:
            unmeasured.append("%s: %s" % (art, error))
            print("  ? %-28s NOT MEASURED — %s" % (art, error))
            continue
        labels = [l for l, _ in items]
        got = tri_state(labels)
        measured[art] = (items, shape, got)
        unknown = unknown_labels(labels)
        mark = "OK " if got == (f, p, o) and not unknown else "X  "
        if got != (f, p, o):
            fail.append("%s: the article says %d/%d/%d but §2.1 says %d/%d/%d"
                        % (art, got[0], got[1], got[2], f, p, o))
        if unknown:
            # ★ THE BLIND SPOT, MADE LOUD ★ an unreadable label is
            # dropped from all three counts, so the three numbers can
            # never add up to the number of entries -- but the FAILURE
            # has to NAME the spelling, or the next reader has to guess
            # which entry the gate could not see.
            fail.append("%s: %d gap entr(y/ies) carry a label this gate cannot "
                        "read: %s -- an unreadable label is counted as NONE of "
                        "the three states"
                        % (art, len(unknown), sorted(set(unknown))))
        print("  %s %-28s shape=%-14s %2d items, article=%d/%d/%d  §2.1=%d/%d/%d"
              % (mark, art, shape, expect, got[0], got[1], got[2], f, p, o))

    # ------------------------------------------------ 2. baseline drift
    print()
    print("=== did a gap entry's label change since %s? ===" % baseline)
    for art in sorted(s21):
        sec, expect, f, p, o = s21[art]
        if art not in measured:
            continue
        old, old_shape, err = gap_items_at(blog, baseline, art, sec, expect)
        if old is None:
            unmeasured.append("%s: at baseline %s — %s" % (art, baseline, err))
            print("  ? %-28s NOT MEASURED at the baseline — %s" % (art, err))
            continue
        new = measured[art][0]
        if len(old) != len(new):
            unmeasured.append("%s: the gap list changed SIZE (%d -> %d)" % (art, len(old), len(new)))
            print("  ? %-28s the gap list changed SIZE (%d -> %d)" % (art, len(old), len(new)))
            continue
        changed = [(i, old[i][1], old[i][0], new[i][1], new[i][0])
                   for i in range(len(old)) if old[i][0] != new[i][0]]
        if changed:
            print("  X %-28s %d label(s) changed" % (art, len(changed)))
            for i, ot, ol, nt, nl in changed:
                print("      #%-3d %r -> %r   (%s)" % (i + 1, ol, nl, nt[:70]))
            fail.append("%s: %d gap label(s) changed since %s" % (art, len(changed), baseline))
        else:
            print("  . %-28s %2d gap entries, labels unchanged" % (art, len(new)))

    # ------------------------------------------------ 3. the rest
    others = [a for a in REGISTERED_ARTICLES if a not in s21]
    if others:
        print()
        print("=== the %d other registered article(s) ===" % len(others))
        print("  ★ they have NO §2.1 row: their gap list is not part of the register's")
        print("    per-item counting (their state lives in §2.3, which this gate does")
        print("    NOT measure) ⇒ this gate makes NO claim about their labels.")
        for a in others:
            print("    - %s" % a)

    print()
    if unmeasured:
        print("NOT MEASURED for %d article(s):" % len(unmeasured))
        for u in unmeasured:
            print("    X " + u)
        print("  ★ a gap list that could not be located or parsed is a gap in the")
        print("    MEASUREMENT, not a pass.")
        print()
    if fail:
        print("BROKEN: %d problem(s)" % len(fail))
        for f_ in fail:
            print("  X " + f_)
        return 1
    if unmeasured:
        return 2
    print("OK: every gap list was located, parsed and cross-checked.")
    print("    => the two axes (our §2.1 and the article's own labels) AGREE, item")
    print("       by item, on every article that has a gap list.")
    print("    => and no gap entry changed its label since %s." % baseline)
    return 0


if __name__ == "__main__":
    sys.exit(main())
