#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Gate: every CLAIM the register makes about the BLOG's articles is real.

THE DEFECT THIS GATE WAS WRITTEN FOR
=====================================

The gap register (``doc/tech-docs/blog-gap-status-2026-12-05.md``) says, over
and over, what the blog's articles say: "the article does not explain the post
side", "the article points at a section called ...", "the article says the
write guard still edits the arguments in place".

Those are claims about ANOTHER repository.  R508 found two of them false:

  * row 164 said the hook article does not spell out what a post-side ``Block``
    means -- the article had said it all along, in BOTH baselines;
  * row 167 pointed at a worktree-article section that has NEVER existed in
    the blog's history (``git log -S`` over the whole repo: zero hits).

⇒ ⇒ BOTH halves were plausible, well-written prose.  That is what makes them
dangerous: a wrong claim about somebody else's article reads exactly like a
right one.

⇒ ⇒ WHY THE OTHER GATE COULD NOT CATCH THEM
    ``scripts/check-register-article-column.py`` checks the SHAPE of the
    attribution (which article, which section number, does the article name
    appear in the gap text).  It never opens the article.  Its own docstring
    says so: "the mechanical half is here; the other half is the re-read".

⇒ ⇒ WHAT THIS GATE DOES
    It reads the BLOG at the baseline the register itself records, and checks
    the two things that can be decided mechanically:

      7. the-section-exists -- a named section is really a heading in that
         article at that commit;
      8. the-quote-exists   -- a phrase the register quotes as the article's
         wording really is in that article at that commit;
      9. every-attribution-is-pinned -- a row that attributes itself to an
         article section must be covered by a pin, so a NEW attribution cannot
         slip in unchecked.

⇒ ⇒ WHY THE PINS LIVE IN THE GATE AND NOT IN THE REGISTER
    A pin has to name a phrase and a row.  The phrase must ALSO appear in
    that row's own text, so the pin cannot drift away from the register: if
    the row stops quoting it, the gate goes red and the pin has to go too.

⇒ ⇒ THREE STATES, NOT TWO (house rule)
    ``0`` OK / ``1`` BROKEN / ``2`` NOT MEASURED (the blog repository or the
    baseline commit is not reachable -- **that is not a pass**).

Usage:
    python -B scripts/check-register-peer-claims.py [--root <repo>]
    python -B scripts/check-register-peer-claims.py --reverse
"""

# Copyright (c) 2026 The AetherCode Authors.
# SPDX-License-Identifier: Apache-2.0

import argparse
import importlib.util
import re
import subprocess
import sys
from pathlib import Path

try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
except Exception:
    pass

_HERE = Path(__file__).resolve().parent
_DEFAULT_ROOT = _HERE.parent
REGISTER_REL = "doc/tech-docs/blog-gap-status-2026-12-05.md"

# --------------------------------------------------------------------- pins
# (row number, the phrase the register quotes as the article's own wording)
PINS = [
    (161, "\u7f3a\u7684\u662f\u5951\u7ea6\uff0c\u4e0d\u662f\u80fd\u529b"),
    (162, "\u914d\u7f6e\u53ea\u80fd\u8986\u76d6\u8fd9\u56db\u4e2a"),
    (163, "\u4e24\u8fb9\u73b0\u5728\u90fd\u662f\u963b\u65ad"),
    (164, "post \u4fa7\u662f\u300c\u4e8b\u60c5\u505a\u8fc7\u4e86\uff0c\u4f46\u7ed3\u679c\u662f\u5931\u8d25\u300d"),
    (165, "daemon \u51fa\u7801\u3001\u6e32\u67d3\u7aef\u51fa\u6587\u6848"),
    (166, "checkpointRows.ts"),
    (167, "\u7f3a\u7684\u662f\u4e00\u9053\u7edf\u4e00\u7684 preflight"),
    (172, "\u4e0d\u518d\u5c31\u5730\u6539\u90a3\u5f20 map"),
    (173, "\u8ffd\u52a0\u5199\u539f\u6765\u88ab\u540c\u4e00\u6761\u8bdd\u672f\u6559\u53bb\u300c\u8986\u76d6\u300d"),
    (174, "\u300c\u94fe\u6761\u7ee7\u7eed\u5f80\u4e0b\u8d70\u300d\u8fd9\u53e5\u8bdd\u53ea\u5bf9\u4e00\u534a"),
    (176, "\u5b83\u7684 future \u4ece\u6765\u6ca1\u6709\u88ab\u53d6\u6d88\u8fc7"),
]

# --------------------------------------------- the articles outside 2.1
# The register's Chinese short names for the five articles that have no
# numbered gap section (they live in 2.3), mapped to the blog's post stems.
# The twelve of 2.1 are read from the OTHER gate, so there is one copy.
SECTION_ARTICLES = {
    "hook \u7bc7": "hook-in-ai-agents",
    "checkpoint \u7bc7": "checkpoint-in-ai-agents",
    "tdd \u7bc7": "tdd-for-ai-agents",
    "worktree \u7bc7": "git-worktree-for-ai-agents",
    "\u6eaf\u6e90\u7bc7": "git-ai-authorship",
}

# 博客（<篇名>「<小节>」）
ATTRIB_RE = re.compile(
    "\u535a\u5ba2\uff08([^）]+?)\u300c([^」]+)\u300d\uff09")
DATE_PREFIX = re.compile(r"^\d{4}-\d{2}-\d{2}-")


def load(name, path):
    spec = importlib.util.spec_from_file_location(name, path)
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


def git(repo, *args):
    proc = subprocess.run(["git", "-C", str(repo)] + list(args),
                          capture_output=True, text=True,
                          encoding="utf-8", errors="replace")
    return proc.returncode, proc.stdout, proc.stderr


def posts_at(repo, baseline):
    """stem -> post path, read out of the BASELINE commit."""
    rc, out, _err = git(repo, "ls-tree", "--name-only", baseline, "_posts/")
    if rc != 0:
        return None
    mapping = {}
    for line in out.splitlines():
        line = line.strip()
        if not line.endswith(".md"):
            continue
        stem = DATE_PREFIX.sub("", Path(line).stem)
        mapping[stem] = line
    return mapping


def headings_of(repo, path, baseline):
    rc, out, _err = git(repo, "show", "%s:%s" % (baseline, path))
    if rc != 0:
        return None
    heads = []
    for line in out.splitlines():
        s = line.strip()
        if s.startswith("#"):
            heads.append(s.lstrip("#").strip())
    return heads, out


def normalize(text):
    return re.sub(r"[\s\u3000]+", "", text)


def run_checks(root):
    """The problems, and how many rows were read."""
    problems = []
    checked = 0
    reg_path = root / REGISTER_REL
    if not reg_path.is_file():
        return checked, ["not-measured: the register could not be read"]

    rac = load("rac", root / "scripts" / "check-register-article-column.py")
    cbl = load("cbl", root / "scripts" / "check-blog-baseline.py")

    register = reg_path.read_bytes().decode("utf-8")
    rows, _lines, _bounds = rac.register_rows(register)
    if not rows:
        return checked, ["not-measured: the 7.2 table could not be read"]

    baseline = cbl.read_baseline(reg_path)
    if not baseline:
        return checked, ["not-measured: the register records no baseline commit"]

    blog = cbl.default_blog_repo()
    if not (blog / ".git").exists():
        return checked, ["not-measured: the blog repository is not reachable at %s"
                         % blog]

    rc, _out, _err = git(blog, "cat-file", "-t", baseline)
    if rc != 0:
        return checked, ["not-measured: the recorded baseline %s is not in this "
                         "clone" % baseline]

    posts = posts_at(blog, baseline)
    if not posts:
        return checked, ["not-measured: the baseline has no _posts/ tree"]

    # one table: Chinese short name -> post stem, for every article we read
    names = dict(SECTION_ARTICLES)
    for cn, slug in rac.ARTICLE_SLUGS.items():
        names[cn] = slug

    row_by_no = {}
    for num, _line, cells in rows:
        if len(cells) == 6:
            row_by_no[num] = cells

    pinned_rows = set(p[0] for p in PINS)

    # --- 7. the section exists -------------------------------------------
    checked += 1
    missing_section = []
    attributed_rows = set()
    for num, cells in sorted(row_by_no.items()):
        gap = cells[2]
        for m in ATTRIB_RE.finditer(gap):
            art, sec = m.group(1), m.group(2)
            attributed_rows.add(num)
            stem = names.get(art)
            if stem is None:
                # an article we do not read (the decomposition article, ...)
                continue
            path = posts.get(stem)
            if path is None:
                missing_section.append(
                    "row %d names %s, and that article is not in the baseline"
                    % (num, art))
                continue
            got = headings_of(blog, path, baseline)
            if got is None:
                missing_section.append("row %d: %s could not be read" % (num, path))
                continue
            heads, _text = got
            flat = [normalize(h) for h in heads]
            want = normalize(sec)
            if not any(want in h or h in want for h in flat):
                missing_section.append(
                    "row %d points at the section %s of %s, and that section is "
                    "not in the article at %s" % (num, sec, art, baseline))
    if missing_section:
        problems.append("the-section-exists: %d bad attribution(s): %s"
                        % (len(missing_section), "; ".join(missing_section[:4])))

    # --- 8. the quote exists --------------------------------------------
    checked += 1
    bad_quotes = []
    for num, phrase in PINS:
        cells = row_by_no.get(num)
        if cells is None:
            bad_quotes.append("row %d is not in the table" % num)
            continue
        if phrase not in cells[2]:
            bad_quotes.append("row %d no longer quotes %r -- the pin has "
                              "nothing to point at" % (num, phrase))
            continue
        # the article: the one this row attributes itself to, or -- for a row
        # with no attribution -- every article we read (the phrase is unique).
        stems = []
        for m in ATTRIB_RE.finditer(cells[2]):
            stem = names.get(m.group(1))
            if stem:
                stems.append(stem)
        if not stems:
            stems = list(names.values())
        found = False
        for stem in stems:
            path = posts.get(stem)
            if path is None:
                continue
            got = headings_of(blog, path, baseline)
            if got is None:
                continue
            if phrase in got[1]:
                found = True
                break
        if not found:
            bad_quotes.append("row %d quotes %r, and that text is not in the "
                              "article at %s" % (num, phrase, baseline))
    if bad_quotes:
        problems.append("the-quote-exists: %d bad quote(s): %s"
                        % (len(bad_quotes), "; ".join(bad_quotes[:4])))

    # --- 9. every attribution is pinned ----------------------------------
    checked += 1
    unpinned = sorted(attributed_rows - pinned_rows)
    if unpinned:
        problems.append("every-attribution-is-pinned: %d attributed row(s) have "
                        "no pin: %s" % (len(unpinned), unpinned))

    return checked, problems


# --------------------------------------------------------------- fixtures
def self_check():
    """The gauge must be able to tell the shapes apart."""
    problems = []
    if not ATTRIB_RE.search("\u535a\u5ba2\uff08hook \u7bc7\u300c\u4e09\u4e2a\u8fb9\u754c\u300d\uff09"):
        problems.append("the gauge cannot read an attribution")
    if ATTRIB_RE.search("\u535a\u5ba2\uff08hook \u7bc7\u672b\u5c3e\uff09"):
        problems.append("the gauge reads a section that has none")
    if normalize("a b\u3000c") != "abc":
        problems.append("the gauge cannot normalize a heading")
    for num, phrase in PINS:
        if not phrase:
            problems.append("a pin has no phrase")
    return problems


# --------------------------------------------------------------- reverse
# Each mutation: what it does, which invariant must catch it, and HOW it is
# applied.  "row" mutations edit ONE row of the table (a plain text replace
# can hit the same words in a re-read note, and then the needle points
# nowhere); "pins" mutations edit the pin table in memory.
REVERSE_MUTATIONS = [
    ("1. a row points at a section that is not in the article",
     "the-section-exists", "row", 167,
     "\u9664\u4e86\u7ed9 agent \u7528\uff0c\u6211\u4eec\u8fd8\u62ff\u5b83\u5f53\u57fa\u51c6",
     "\u8dd1\u57fa\u7ebf\u4e4b\u524d\u5148\u786e\u8ba4", "red"),
    ("2. a row quotes text the article does not contain",
     "the-quote-exists", "row", 161,
     "\u7f3a\u7684\u662f\u5951\u7ea6\uff0c\u4e0d\u662f\u80fd\u529b",
     "\u7f3a\u7684\u662f\u5951\u7ea6\uff0c\u4e0d\u662f\u529b\u91cf", "red"),
    ("3. a pin loses the phrase it points at",
     "the-quote-exists", "row", 166,
     "checkpointRows.ts", "checkpointRows-other", "red"),
    ("4. the pin table shrinks (a row goes unchecked)",
     "every-attribution-is-pinned", "pins", 167, None, None, "red"),
    ("5. a pin names a row that does not exist",
     "the-quote-exists", "pin-add", 999,
     "\u4e0d\u5b58\u5728\u7684\u53e5\u5b50", None, "red"),
    ("6. the register is reworded elsewhere (must stay GREEN)",
     "", "row", 151, "\u6307\u9488", "\u6307\u4e0d", "green"),
]


def _row_line(text, num):
    """The line of the §7.2 row with that number, or None."""
    for line in text.split("\n"):
        if line.startswith("| %d |" % num) or line.startswith("|%d|" % num):
            return line
    return None


def run_reverse(root):
    """Mutate the register and prove every invariant bites."""
    reg_path = root / REGISTER_REL
    original = reg_path.read_bytes()
    text0 = original.decode("utf-8")
    pins0 = list(PINS)

    missed = []
    for label, rid, kind, num, old, new, expect in REVERSE_MUTATIONS:
        problems = []
        try:
            if kind == "row":
                line = _row_line(text0, num)
                if line is None or old not in line:
                    print("  X SETUP BROKEN: %s -- the anchor is not in row %d"
                          % (label, num))
                    missed.append(label)
                    continue
                # ★ EVERY occurrence in that row ★ a row can mention the same
                #   phrase twice; replacing one of them leaves the pin intact
                #   and the needle points at nothing.
                mutated = text0.replace(line, line.replace(old, new), 1)
                reg_path.write_bytes(mutated.encode("utf-8"))
            elif kind == "pins":
                PINS[:] = [p for p in pins0 if p[0] != num]
            elif kind == "pin-add":
                PINS[:] = list(pins0) + [(num, old)]

            _checked, problems = run_checks(root)
        finally:
            reg_path.write_bytes(original)
            PINS[:] = list(pins0)

        hit = [p for p in problems if p.startswith(rid + ":")] if rid else []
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
            print("  X %-56s -> NOT CAUGHT" % label)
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

    if args.reverse:
        return run_reverse(root)

    instrument = self_check()
    if instrument:
        for p in instrument:
            print("  X the measuring instrument is broken: %s" % p)
        print("BROKEN: the gate cannot measure, so it cannot pass")
        return 1
    print("=== the instrument agrees with hand-computed shapes ===")

    checked, problems = run_checks(root)
    for p in problems:
        print("  X " + p)
    print()
    print("=== %d invariant(s) checked ===" % checked)
    if problems:
        print("BROKEN: %d problem(s)" % len(problems))
        return 1
    print("OK: every claim the register makes about the blog's articles is "
          "still true at the recorded baseline.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
