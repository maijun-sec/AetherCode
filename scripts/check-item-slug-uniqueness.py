#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Gate: every item-level row of the gap register carries a STABLE ASCII
slug, and no two rows share one.  (R478 / B17.)

THE DEFECT THIS GATE WAS WRITTEN FOR
====================================
A register row's identity used to live in the ARTICLE's text:

  * §三's key column was ``<article> <section> <ordinal>``;
  * §7.2 quoted the article's own title in most of its rows;
  * §2.1 keyed on ``(article, section)``.

All three move the moment the peer edits an article: a reworded title, a
renumbered section, an inserted item.  The register keeps its rows and its
counts, so nothing goes red -- the key simply stops resolving.  That is
the whole defect: **a cross-round comparison has to be re-keyed by hand
against wording that may have moved.**

⇒ The fix (B17): every item-level row gets a short ASCII slug, chosen
from the SUBSTANCE of the claim, assigned ONCE, and never re-derived.
The article's section / ordinal / title become *recorded attributes* that
the alignment procedure re-checks -- not the key.

★ WHY THIS GATE MAY READ THE REGISTER ONLY ★ a gate that resolves a slug
by looking the article's text up has re-introduced the very coupling the
slug was meant to remove.  So this gate measures the register alone:

  1. every item-level row HAS a slug (and the table's rows all have the
     header's cell count, so the column really is there);
  2. every slug is lower-case ASCII kebab-case;
  3. no two rows share a slug;
  4. a blog row's slug is prefixed with ITS OWN article (the article is
     a recorded attribute -- the slug may not point at another article);
  5. the ``nn`` part is the REGISTER'S OWN sequence -- the backlog tag
     for §2.3, the per-article ordinal for §三/§四/§五, the per-scope
     ordinal for §7.2 -- recomputed here, so a hand-typed number that
     disagrees with the tables is red;
  6. the number of slugs equals the number of item-level rows (no
     orphans, no rows that slipped past).

★ WHAT THIS GATE CANNOT CHECK ★ whether a slug still POINTS AT the thing
it was chosen for.  That is the human's call -- the slug was chosen on
purpose, and only the person who read the claim can say whether the
slug says the same thing.

⇒ ★ THE BOUNDARY IS THE CLAIM HALF, NOT THE WHOLE SLUG ★ the scope and the
number are the REGISTER's, and the gate owns them (rules 4 and 5).  The
claim half -- the words -- are the human's.  ⇒ so the "must stay GREEN"
reverse check below renames ONLY the claim half, keeping the scope and
the number, and the gate must NOT turn red.  ⇒ ⇒ a rename that changes the SCOPE
is a DIFFERENT claim ("this row now points at another article"), and that
one MUST be red -- rule 4 says so.

THREE STATES, NOT TWO (house rule)
  ``0`` OK            -- every row has a unique, well-formed, correctly
                          scoped slug.
  ``1`` BROKEN        -- a row has no slug, a slug is malformed, two rows
                          share one, a scope points elsewhere, or a number
                          disagrees with the tables.
  ``2`` NOT MEASURED  -- the register could not be read.

Usage:
    python -B scripts/check-item-slug-uniqueness.py [--root <repo>]
    python -B scripts/check-item-slug-uniqueness.py --reverse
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

SLUG_RE = re.compile(r"^[a-z0-9]+(-[a-z0-9]+)*$")
WORD_RE = re.compile(r"^[a-z0-9]+$")


def cells(line):
    """The cells GFM sees: an unescaped pipe splits, ``\\|`` does not."""
    s = line.strip()
    if s.startswith("|"):
        s = s[1:]
    if s.endswith("|"):
        s = s[:-1]
    return re.split(r"(?<!\\)\|", s)


def section(text, start_mark, end_mark):
    i = text.find(start_mark)
    if i < 0:
        return None
    j = text.find(end_mark, i)
    return text[i:] if j < 0 else text[i:j]


def first_table_rows(seg):
    """The header, the separator and the rows of the FIRST table in a
    section -- as a list of lines."""
    lines = seg.split("\n")
    out = []
    started = False
    for ln in lines:
        if ln.startswith("|"):
            started = True
            out.append(ln)
        elif started:
            break
    return out


def unquote(cell):
    """A cell's text without the code-span backticks."""
    return cell.strip().strip("`").strip()


def column_index(header_cells, name):
    """The index of the column whose header starts with ``name``.

    ★ WHY BY NAME ★ the header is the ONE place that says which column is
    which; an index written down here is a second copy of the schema, and
    the second copy is what goes stale when a column is added.
    """
    for i, h in enumerate(header_cells):
        h = h.strip()
        if h == name or h.startswith(name):
            return i
    return None


def article_slug(key_cell):
    """The article a row belongs to, from its key cell.

    The key cell is ``<article> <section> <ordinal>`` -- the article is
    its first token.  It is already kebab-case in this register
    (``agent-permission``, ``task-decomposition``); anything else is
    lower-cased and joined with hyphens.
    """
    tok = key_cell.strip().split(" ")[0].strip()
    tok = re.sub(r"[^A-Za-z0-9]+", "-", tok).strip("-").lower()
    return tok


# table, section start, section end, KEY column NAME, TEXT column NAME, kind
#   key column None  -> the table has no article (the register's own rows)
#
# ★ THE COLUMNS ARE NAMED, NOT INDEXED ★ (R479)  the header is the one
#   place that says which column is which; an index here is a SECOND COPY
#   of the schema, and the second copy is what silently reads the wrong
#   cell the moment a column is added (R479 added 状态 to §7.2).
#   A name is matched by PREFIX, because one table's header is
#   "博客原话（核查时的版本）" and another's is "博客原话".
SLUG_HEADER = "slug"
PLANS = [
    ("2.3", "### 2.3 ", "### 2.4", "文章", "缺口", "backlog"),
    ("3", "## 三、", "## 四、", "文章", "博客原话", "article"),
    ("4", "## 四、", "## 五、", "文章", "博客原话", "article"),
    ("5", "## 五、", "## 六、", "文章", "博客原话", "article"),
    ("7.2", "### 7.2 ", "\n---", None, "缺口", "scope"),
]


def read_rows(text):
    """Every item-level row, with its table, its identity columns and its
    slug.  Returns (rows, problems)."""
    rows = []
    problems = []
    for table, start_mark, end_mark, key_name, text_name, kind in PLANS:
        seg = section(text, start_mark, end_mark)
        if seg is None:
            problems.append("the register has no %r section" % start_mark)
            continue
        table_lines = first_table_rows(seg)
        if len(table_lines) < 3:
            problems.append("the %r section has no table with rows" % start_mark)
            continue
        ncols = len(cells(table_lines[0]))
        hdr = [h.strip() for h in cells(table_lines[0])]
        slug_col = column_index(hdr, SLUG_HEADER)
        text_col = column_index(hdr, text_name)
        key_col = column_index(hdr, key_name) if key_name else None
        if slug_col is None or text_col is None:
            problems.append(
                "the %r table has no %r column (or no %r column) -- the gate "
                "resolves columns BY NAME, so a renamed column is visible "
                "instead of silently mis-read"
                % (start_mark, SLUG_HEADER if slug_col is None else text_name))
            continue
        if key_name and key_col is None:
            problems.append(
                "the %r table has no %r column -- the gate resolves columns BY "
                "NAME" % (start_mark, key_name))
            continue
        for ln in table_lines[2:]:
            c = cells(ln)
            if len(c) < 2:
                continue
            key = c[key_col].strip() if key_col is not None else ""
            no = c[0].strip()
            rows.append({
                "table": table,
                "kind": kind,
                "no": no,
                "key": key,
                "article": article_slug(key) if key_col is not None else "",
                "ncells": len(c),
                "ncols": ncols,
                "slug": unquote(c[slug_col]) if len(c) > slug_col else "",
                "text": c[text_col].strip() if len(c) > text_col else "",
                "line": ln,
            })
    return rows, problems


def expected_numbers(rows):
    """The register's OWN sequence numbers, recomputed here.

    * §2.3   -> the backlog tag (``A5`` -> ``a5``) that the row records;
    * §三/§四/§五 -> the per-article ordinal, in table order;
    * §7.2  -> the per-scope ordinal, in table order.
    """
    expect = {}
    per_article = {}
    per_scope = {}
    for r in rows:
        if r["kind"] == "backlog":
            m = re.match(r"^\**A(\d+)\b", r["text"].replace("**", ""))
            if m:
                expect[id(r)] = "a" + m.group(1)
        elif r["kind"] == "article":
            n = per_article.get(r["article"], 0) + 1
            per_article[r["article"]] = n
            expect[id(r)] = str(n)
        else:
            scope = r["slug"].split("-")[0] if r["slug"] else ""
            n = per_scope.get(scope, 0) + 1
            per_scope[scope] = n
            expect[id(r)] = str(n)
    return expect


def check(text):
    problems = []
    rows, read_problems = read_rows(text)
    problems.extend(read_problems)
    if not rows:
        problems.append("no item-level row could be read -- the gate would "
                        "be measuring nothing")
        return problems, rows

    # --- 1. every row has a slug, and the column is really there ------
    for r in rows:
        if r["ncells"] != r["ncols"]:
            problems.append(
                "%s row %s: the row has %d cells, the table has %d -- the "
                "slug column is not on every row (GFM pads at the END, so "
                "the row can only be read as the table's first %d columns)"
                % (r["table"], r["no"] or r["key"], r["ncells"], r["ncols"],
                   r["ncells"]))
    # --- 2. every slug is well-formed ---------------------------------
    for r in rows:
        s = r["slug"]
        if not s:
            problems.append(
                "%s row %s (%s): no slug -- every item-level row must carry "
                "one, or its identity stays in the article's wording"
                % (r["table"], r["no"] or r["key"], r["article"] or "our own"))
            continue
        if not SLUG_RE.match(s):
            problems.append(
                "%s row %s: the slug %r is not lower-case ASCII kebab-case "
                "(a-z, 0-9 and hyphens only)" % (r["table"], r["no"] or r["key"], s))
    # --- 3. no two rows share a slug -----------------------------------
    seen = {}
    for r in rows:
        s = r["slug"]
        if not s:
            continue
        if s in seen:
            problems.append(
                "%s row %s: the slug %r is already used by %s row %s -- two "
                "rows may not share an identity"
                % (r["table"], r["no"] or r["key"], s,
                   seen[s]["table"], seen[s]["no"] or seen[s]["key"]))
        else:
            seen[s] = r
    # --- 4. a blog row's slug is prefixed with ITS OWN article ---------
    for r in rows:
        if r["kind"] == "scope" or not r["slug"]:
            continue
        if not r["slug"].startswith(r["article"] + "-"):
            problems.append(
                "%s row %s: the slug %r does not start with this row's own "
                "article (%s) -- the article is a recorded attribute; the "
                "slug may not point at another row's"
                % (r["table"], r["no"] or r["key"], r["slug"], r["article"]))
    # --- 5. the nn is the register's own sequence ----------------------
    expect = expected_numbers(rows)
    for r in rows:
        s = r["slug"]
        if not s or not SLUG_RE.match(s):
            continue
        want = expect.get(id(r))
        if want is None:
            continue
        if r["kind"] == "scope":
            parts = s.split("-")
            if len(parts) < 3 or not WORD_RE.match(parts[0]):
                problems.append(
                    "%s row %s: the slug %r must be <scope>-<nn>-<claim> with "
                    "a single-word scope (this section is the register's OWN "
                    "rows, so there is no article part)"
                    % (r["table"], r["no"], s))
                continue
            nn = parts[1]
        else:
            prefix = r["article"] + "-"
            if not s.startswith(prefix):
                continue          # already reported by rule 4
            rest = s[len(prefix):]
            nn = rest.split("-")[0]
        if nn != want:
            problems.append(
                "%s row %s: the slug's number is %r but this row's own "
                "sequence number is %r -- the numbers are the register's, "
                "not the article's" % (r["table"], r["no"] or r["key"], nn, want))
    return problems, rows


# ------------------------------------------------------------------ reverse
REVERSE_MUTATIONS = [
    # (label, kind, the sentence the rule being tested prints)
    ("1. two rows share one slug",
     "copy", "may not share an identity"),
    ("2. a row loses its slug",
     "blank", "no slug"),
    ("3. a slug is not kebab-case",
     "upper", "not lower-case ASCII kebab-case"),
    ("4. a slug points at another article",
     "scope", "does not start with this row's own article"),
    ("5. a slug's number disagrees with the tables",
     "number", "sequence number"),
    ("6. a slug's CLAIM is renamed (MUST STAY GREEN)",
     "rename", ""),
]


def slug_span(line):
    """The (start, end) of the slug inside the row's LAST cell.

    ★ THE SLUG IS THE LAST CELL ★ the slug column is the last one, so
    the text is at the END of the line -- and anchoring there is what
    makes the mutations edit the slug instead of the first
    backtick-quoted word in the row's TEXT.
    """
    m = re.search(r"(`[a-z0-9-]+`)\s*\|\s*$", line)
    if not m:
        return None
    return m.start(1) + 1, m.end(1) - 1


def mutate(lines, kind, index, src_slug=""):
    """Return a mutated copy of the register's lines."""
    out = list(lines)
    line = out[index]
    span = slug_span(line)
    if span is None:
        return out
    a, b = span
    slug = line[a:b]
    parts = slug.split("-")
    if kind == "copy":
        new = src_slug
    elif kind == "blank":
        new = ""
    elif kind == "upper":
        new = slug.upper()
    elif kind == "scope":
        # the SCOPE half (the article for a blog row, the subsystem for
        # one of our own rows) points at something else
        parts[0] = "some-other-scope"
        new = "-".join(parts)
    elif kind == "number":
        # the NUMBER half disagrees with the register's own sequence
        parts[1] = "99"
        new = "-".join(parts)
    elif kind == "rename":
        # ★ ONLY THE CLAIM HALF ★ the scope and the number are the
        # register's, and they are what the gate owns; whether the claim
        # still SAYS the right thing is the human's call.  So the rename
        # keeps the scope and the number, and the gate must stay green.
        parts[-1] = "renamed-claim"
        new = "-".join(parts)
    out[index] = line[:a] + new + line[b:]
    return out


def slug_of(line):
    span = slug_span(line)
    if span is None:
        return ""
    a, b = span
    return line[a:b]


def target_indices(original):
    """The absolute line index of the first slug-bearing row of each table."""
    lines = original.split("\n")
    out = []
    for start_mark, end_mark in (("### 2.3 ", "### 2.4"),
                                 ("## 三、", "## 四、"),
                                 ("## 四、", "## 五、"),
                                 ("## 五、", "## 六、"),
                                 ("### 7.2 ", "\n---")):
        seg = section(original, start_mark, end_mark)
        if seg is None:
            continue
        base = original[:original.index(start_mark)].count("\n")
        for off, ln in enumerate(seg.split("\n")):
            if slug_span(ln):
                out.append(base + off)
                break
    return out


def run_reverse(root):
    print("reverse checks: each mutation must turn the gate RED")
    print("(except the last one, which must stay GREEN -- that boundary is "
          "the human's)")
    print()

    path = root / REGISTER
    if not path.exists():
        print("NOT MEASURED: %s does not exist" % REGISTER)
        return 2
    original = path.read_text(encoding="utf-8")
    lines = original.split("\n")
    targets = target_indices(original)

    # ★ WHICH TABLE EACH MUTATION NEEDS ★ the "number" mutation replaces
    # the slug's NUMBER half, and only a scope row
    # (`<scope>-<nn>-<claim>`) has the number in the second segment --
    # a blog row's slug is `<article>-aN-<claim>`, where the number is
    # the FOURTH segment.  Mutating the wrong segment would trip a
    # different rule, and the check would report "caught for the wrong
    # reason" while the rule it meant to test was never exercised.
    by_table = {}
    for start_mark, end_mark, tag in (("### 2.3 ", "### 2.4", "2.3"),
                                      ("## 三、", "## 四、", "3"),
                                      ("## 四、", "## 五、", "4"),
                                      ("## 五、", "## 六、", "5"),
                                      ("### 7.2 ", "\n---", "7.2")):
        seg = section(original, start_mark, end_mark)
        if seg is None:
            continue
        base = original[:original.index(start_mark)].count("\n")
        for off, ln in enumerate(seg.split("\n")):
            if slug_span(ln):
                by_table[tag] = base + off
                break

    missed = []
    for label, kind, expect in REVERSE_MUTATIONS:
        if kind == "number":
            idx = by_table.get("7.2")
            if idx is None:
                print("  X SETUP BROKEN: %s -- no scope row to mutate" % label)
                missed.append(label)
                continue
        elif kind == "copy":
            if len(targets) < 2:
                print("  X SETUP BROKEN: %s -- no second row to copy from"
                      % label)
                missed.append(label)
                continue
            idx = targets[1]
        else:
            idx = targets[0]
        src_slug = slug_of(lines[targets[0]]) if kind == "copy" else ""
        mutated = mutate(lines, kind, idx, src_slug)
        text2 = "\n".join(mutated)
        problems, _rows = check(text2)
        if kind == "rename":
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
            print("  OK %-52s -> %d problem(s): %s"
                  % (label, len(problems), problems[0][:100]))
    print()
    if missed:
        print("REVERSE BROKEN: %d mutation(s) survived" % len(missed))
        return 1
    print("OK: every mutation was caught (%d reverse check(s))"
          % len(REVERSE_MUTATIONS))
    return 0


def fixture(rows_72=("| 1 | 一条缺口 | `Foo.bar` | `alpha-1-one-claim` |",)):
    """A synthetic register with all five item-level tables.

    ★ A SYNTHETIC FIXTURE, NOT THE REAL REGISTER ★ a gauge that measures
    the register itself drifts with it (the day a row is reworded, the
    gauge goes red -- and what is red is not the gauge).  ⇒ the states
    must be provable on a fixture nobody edits.
    """
    return (
        "### 2.3 没有独立差距章节的 5 篇\n\n"
        "| 文章 | 缺口 | 判定 | slug |\n"
        "|---|---|---|---|\n"
        "| git-ai-authorship | A3 `compact/run` 是固定桩 | **已修（R419m）** | "
        "`git-ai-authorship-a3-compact-run-stub` |\n\n"
        "### 2.4 全部合计\n\n"
        "## 三、已修的 17 条\n\n"
        "| # | 文章 | 博客原话 | 现在的样子 | slug |\n"
        "|---|---|---|---|---|\n"
        "| 1 | agent-permission 4.9 一 | 「…」 | … | "
        "`agent-permission-1-always-allow-drops-matrix` |\n\n"
        "## 四、部分修的 6 条\n\n"
        "| # | 文章 | 博客原话 | 现在的样子 | slug |\n"
        "|---|---|---|---|---|\n"
        "| 1 | agent-memory 4.12 A1 | 「…」 | … | "
        "`agent-memory-1-forgetting-lacks-execution-path` |\n\n"
        "## 五、判定翻转的一条\n\n"
        "| 文章 | 博客原话（核查时的版本） | 实际 | slug |\n"
        "|---|---|---|---|\n"
        "| agent-interop-protocols 4.8 #9 | 「…」 | … | "
        "`agent-interop-protocols-1-mcp-reload-config-blind` |\n\n"
        "### 7.2 其它\n\n"
        "| # | 缺口 | 位置 | slug |\n"
        "|---|---|---|---|\n"
        + "\n".join(rows_72) + "\n")


def self_check():
    """★ THE GAUGE'S OWN GAUGE ★ the states must be tellable apart.

    Five different reports, five different sentences: a correct slug, a
    missing one, a duplicated one, a malformed one, and a slug pointing
    at another article.
    """
    ok = True
    good = fixture()
    p, _ = check(good)
    if p:
        print("  X 自检：一个正确的 slug 被判成有问题：%s" % p[0])
        ok = False

    missing = good.replace("| `alpha-1-one-claim` |", "|  |")
    p, _ = check(missing)
    if not any("no slug" in x for x in p):
        print("  X 自检：缺 slug 与别的问题分不开")
        ok = False

    dup = fixture(rows_72=("| 1 | 一条缺口 | `Foo.bar` | `alpha-1-one-claim` |",
                            "| 2 | 另一条缺口 | `Baz.qux` | `alpha-1-one-claim` |"))
    p, _ = check(dup)
    if not any("may not share an identity" in x for x in p):
        print("  X 自检：重复 slug 与别的问题分不开")
        ok = False

    bad = good.replace("`alpha-1-one-claim`", "`Alpha-1-One-Claim`")
    p, _ = check(bad)
    if not any("kebab-case" in x for x in p):
        print("  X 自检：形状不对与别的问题分不开")
        ok = False

    wrong = good.replace("`agent-permission-1-always-allow-drops-matrix`",
                         "`agent-memory-1-always-allow-drops-matrix`")
    p, _ = check(wrong)
    if not any("does not start with this row's own article" in x for x in p):
        print("  X 自检：scope 指向别的文章与别的问题分不开")
        ok = False

    return ok


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=None)
    ap.add_argument("--reverse", action="store_true")
    args = ap.parse_args()
    root = Path(args.root) if args.root else DEFAULT_ROOT

    if args.reverse:
        return run_reverse(root)

    print("=== 量具自检 ===")
    if not self_check():
        print("NOT MEASURED -- the gauge itself is broken (that is not the "
              "register's fault)")
        return 2
    print("  OK 自检通过")
    print()

    path = root / REGISTER
    if not path.exists():
        print("NOT MEASURED: %s does not exist" % REGISTER)
        return 2
    text = path.read_text(encoding="utf-8")
    problems, rows = check(text)
    for p in problems:
        print("  X " + p)
    print()
    print("item-level rows: %d" % len(rows))
    if problems:
        print("BROKEN: %d problem(s)" % len(problems))
        return 1
    print("OK: every item-level row carries its own stable slug.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
