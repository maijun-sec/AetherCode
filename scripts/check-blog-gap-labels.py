#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""★ CHECK THE BLOG'S GAP LABELS — THE THING THE REGISTER'S COUNTS REST ON ★

The gap register (``doc/tech-docs/blog-gap-status-2026-12-05.md``) records, per
article, how many of the blog's gaps are fixed / partly fixed / unfixed.  Each
of those three numbers is read from ONE place in the blog: the LABEL the
article puts in front of a numbered gap entry (``12. **（已修）…``).

★ WHY THIS CHECK EXISTS ★ the blog moves every round, and most of what it does
is PROSE — a reworded sentence, a fixed number ("five tools" -> "seven tools"),
a tightened claim.  Prose does not move the register's numbers; a LABEL does.
⇒ The register has to be able to say "the counts did not move" as a
**MEASUREMENT**, not as an assertion.  A round that only touched prose must be
distinguishable from a round that re-statused an entry — otherwise "the count
did not move" becomes a thing people say because it is convenient.

⇒ This check answers exactly that question: between the recorded baseline and
the blog's HEAD, **did any numbered gap entry change its label?**

★ THREE STATES, NOT TWO ★ (same rule as ``check-blog-baseline.py``)

* ``0`` — OK: no label changed; the register's per-item status still holds.
* ``1`` — CHANGED: at least one label changed; the register's counts for the
  named articles MUST be re-read before they are trusted.
* ``2`` — NOT MEASURED: the blog is unreachable or the baseline is unknown.
  This is NOT a pass — a check that could not run is not a check that found
  nothing.

★ ONE COPY OF THE TRUTH ★ the list of registered articles is NOT written here:
it is imported from ``check-blog-baseline.py`` (the file name has a hyphen, so
it is loaded by path).  Two copies of that list would drift, and the drift
would be invisible — the kind of bug this repository keeps paying for.

Usage:

    python scripts/check-blog-gap-labels.py [--blog <path>] [--doc <path>]
    python scripts/check-blog-gap-labels.py --baseline <sha>   # re-verify
"""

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

# ★ A NUMBERED GAP ENTRY ★ "12. **（已修）标题…" — the first bold span holds
# the label when the article declares one; no span means "no label", which the
# register reads as 未修.
_ITEM = re.compile(r"^\s*(\d+)\.\s*\*\*(.+?)\*\*")
_SPAN = re.compile(r"^（([^）]{0,24})）")


def label_of(bold_span):
    """The declared label of a gap entry, or '' when the entry declares none."""
    m = _SPAN.match(bold_span.strip())
    return m.group(1) if m else ""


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
            stem = Path(line).stem
            if stem.endswith(art):
                return line
    return ""


def labels_at(blog, rev, art):
    """{label: count} over every numbered gap entry of one article."""
    path = post_file(blog, rev, art)
    if not path:
        return None
    rc, out, _ = git(blog, "show", "%s:%s" % (rev, path))
    if rc != 0:
        return None
    c = Counter()
    for ln in out.split("\n"):
        m = _ITEM.match(ln)
        if m:
            c[label_of(m.group(2))] += 1
    return c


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

    print("blog HEAD          : %s" % head)
    print("recorded baseline  : %s" % baseline)
    print("registered articles: %d" % len(REGISTERED_ARTICLES))
    print("")

    changed, unseen = [], []
    for art in REGISTERED_ARTICLES:
        a = labels_at(blog, baseline, art)
        b = labels_at(blog, head, art)
        if a is None or b is None:
            unseen.append(art)
            print("  ? %-28s the article is not present at one of the two points" % art)
            continue
        if a != b:
            changed.append(art)
            print("  X %-28s A LABEL CHANGED" % art)
            for lab in sorted(set(a) | set(b)):
                if a.get(lab, 0) != b.get(lab, 0):
                    print("      %-26s %d -> %d" % (lab or "(no label = unfixed)", a.get(lab, 0), b.get(lab, 0)))
        else:
            print("  . %-28s %2d numbered entries, labels unchanged" % (art, sum(b.values())))

    print("")
    if unseen:
        print("NOT MEASURED for %d article(s): %s" % (len(unseen), ", ".join(unseen)))
        print("  ★ an article that is absent at one end is a gap in the measurement,")
        print("    not a pass.")
        return 2
    if changed:
        print("CHANGED: %d article(s) re-statused a gap entry since the baseline:" % len(changed))
        for art in changed:
            print("    - %s" % art)
        print("")
        print("★ the register's per-article counts for those articles MUST be re-read")
        print("  before they are trusted again (and the baseline updated in the same edit).")
        return 1

    print("OK: no gap entry changed its label between the baseline and the blog HEAD.")
    print("    => the register's per-item status still holds; the counts did not move.")
    print("    (prose edits CANNOT move them — only a label can.)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
