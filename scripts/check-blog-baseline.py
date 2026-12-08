#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""★ CHECK THE BLOG BASELINE THE REGISTER IS PINNED TO ★

The gap register (``doc/tech-docs/blog-gap-status-2026-12-05.md``) reads the
blog's gap sections out of the blog repository and records, per article, how
many of the gaps are fixed / partly fixed / unfixed.  Those numbers are only
true for the blog text they were read from.

★ WHY THIS CHECK EXISTS ★ the blog moves.  Every commit to the blog can add a
gap, reword one, or drop one — and a register that was read from an older
commit then says something the blog no longer says.  The failure is silent:
the register still reads like a careful, itemised account.

A **baseline** is a commit id, and a commit id goes stale exactly like any
other snapshot.  So the baseline is not a note in the document — it is read
OUT of the document (single source of truth), and this check compares it
against the blog's current HEAD.

★ THREE STATES, NOT TWO ★

* ``0`` — OK: no REGISTERED article changed since the recorded baseline.
  ★ The blog itself may well have moved — it usually has — but the readings
  are only about the registered articles, so a move that misses all of them
  cannot have moved a number.  (Saying "the blog has not moved" here was a
  statement about the world that the measurement does not support: R470
  measured the blog two commits ahead of the baseline, with 17/17 registered
  articles byte-identical.)
* ``1`` — STALE: a registered article changed; its item list must be re-read
  before the register's per-item status is trusted again.
* ``2`` — NOT MEASURED: the blog repository is not reachable from here, so
  nothing was checked.  This is NOT a pass — a check that could not run is
  not a check that found nothing (the three-state rule).

Usage:

    python scripts/check-blog-baseline.py [--blog <path-to-blog-repo>]

The blog repository path defaults to ``$AETHERCODE_BLOG_REPO`` and then to a
sibling ``maijun-sec.github.io`` next to this repository.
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
import os
import re
import subprocess
import sys
from pathlib import Path

# ★ THE 17 ARTICLES THE REGISTER READS ★
# §2.1 (12 articles with their own gap section) + §2.3 (5 articles that map
# to backlog entries).  §2.2 adds no new article — its two rows are
# task-decomposition and agent-sandbox-isolation, already in §2.1.
#
# The names are the blog's post file names WITHOUT the date prefix.
REGISTERED_ARTICLES = [
    # §2.1 — 12 articles with an independent gap section
    "agent-evaluation",
    "agent-interop-protocols",
    "agent-memory",
    "agent-observability-cost",
    "agent-permission",
    "agent-reasoning-budget",
    "agent-sandbox-isolation",
    "agent-skills",
    "agent-tool-calling",
    "intent-recognition",
    "memory-compression",
    "task-decomposition",
    # §2.3 — 5 articles without one (they map to backlog A3–A10)
    "git-ai-authorship",
    "checkpoint-in-ai-agents",
    "git-worktree-for-ai-agents",
    "tdd-for-ai-agents",
    "hook-in-ai-agents",
]

# The register document that carries the baseline.
REGISTER_DOC = Path(__file__).resolve().parent.parent / "doc" / "tech-docs" / \
    "blog-gap-status-2026-12-05.md"


def read_baseline(doc_path):
    """★ THE BASELINE IS READ OUT OF THE DOCUMENT ★ not duplicated here: a
    second copy of the same number is a second number that can disagree."""
    if not doc_path.exists():
        return None
    text = doc_path.read_text(encoding="utf-8", errors="replace")
    # The header line looks like: > 博客基准：`maijun-sec.github.io` **`603bb77f`**（…）
    m = re.search(r"博客基准[^\n]*?\*\*`([0-9a-f]{7,40})`\*\*", text)
    if m:
        return m.group(1)
    # Fallback: any 7+ hex sha in the first 40 lines.
    for line in text.splitlines()[:40]:
        m = re.search(r"`([0-9a-f]{7,40})`", line)
        if m:
            return m.group(1)
    return None


def default_blog_repo():
    env = os.environ.get("AETHERCODE_BLOG_REPO")
    if env:
        return Path(env)
    return Path(__file__).resolve().parent.parent.parent / "maijun-sec.github.io"


def git(repo, *args):
    proc = subprocess.run(
        ["git", "-C", str(repo)] + list(args),
        capture_output=True, text=True, encoding="utf-8", errors="replace")
    return proc.returncode, proc.stdout.strip(), proc.stderr.strip()


def main():
    # ★ THE OUTPUT MUST BE UTF-8 ★ on a Chinese Windows console the default
    # stdout encoding is the OEM code page (cp936), so the non-ASCII parts
    # of this report go out as GBK bytes and every reader that assumes
    # UTF-8 — a log file, a CI transcript, an agent harness — sees
    # replacement characters instead of the message.
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass

    ap = argparse.ArgumentParser()
    ap.add_argument("--blog", default=None,
                    help="path to the maijun-sec.github.io repository")
    ap.add_argument("--doc", default=None,
                    help="path to the gap register document")
    args = ap.parse_args()

    doc_path = Path(args.doc) if args.doc else REGISTER_DOC
    blog = Path(args.blog) if args.blog else default_blog_repo()

    if not doc_path.exists():
        print("NOT MEASURED: the register document is missing: %s" % doc_path)
        return 2

    baseline = read_baseline(doc_path)
    if not baseline:
        print("NOT MEASURED: no baseline commit found in %s" % doc_path)
        return 2

    if not (blog / ".git").exists():
        print("NOT MEASURED: the blog repository is not reachable at %s" % blog)
        print("             (set AETHERCODE_BLOG_REPO or pass --blog)")
        print("             ★ this is NOT a pass: nothing was checked.")
        return 2

    rc, head, err = git(blog, "rev-parse", "--short=12", "HEAD")
    if rc != 0:
        print("NOT MEASURED: cannot read the blog HEAD: %s" % err)
        return 2

    rc, out, err = git(blog, "cat-file", "-t", baseline)
    if rc != 0:
        print("NOT MEASURED: the recorded baseline %s is not in this clone "
              "(it may have been rewritten or never fetched)" % baseline)
        return 2

    rc, changed_raw, err = git(blog, "diff", "--name-only",
                               "%s..%s" % (baseline, "HEAD"), "--", "_posts/")
    if rc != 0:
        print("NOT MEASURED: git diff failed: %s" % err)
        return 2

    changed = set()
    for line in changed_raw.splitlines():
        line = line.strip()
        if not line:
            continue
        stem = Path(line).stem
        # strip the date prefix: 2026-12-04-agent-memory -> agent-memory
        if "-" in stem and re.match(r"^\d{4}-\d{2}-\d{2}-", stem):
            stem = re.sub(r"^\d{4}-\d{2}-\d{2}-", "", stem)
        changed.add(stem)

    stale = [a for a in REGISTERED_ARTICLES if a in changed]
    untouched = [a for a in REGISTERED_ARTICLES if a not in changed]
    # how many POSTS the blog changed in total -- the blog moves for reasons
    # that have nothing to do with the articles this register reads
    moved_posts = len(changed)

    print("blog HEAD          : %s" % head)
    print("recorded baseline  : %s" % baseline)
    print("registered articles: %d" % len(REGISTERED_ARTICLES))
    print("posts changed      : %d (all of _posts/, registered or not)" % moved_posts)
    print("")
    if not stale:
        print("OK: no REGISTERED article changed since the recorded baseline.")
        print("    %d/%d registered articles are byte-identical to the baseline,"
              % (len(untouched), len(REGISTERED_ARTICLES)))
        print("    so the register's readings cannot have drifted.")
        print("    (the blog moved %d post(s) in total -- but not one of the"
              % moved_posts)
        print("     articles this register reads.)")
        return 0

    print("STALE: the blog moved since the recorded baseline.")
    print("")
    print("★ these articles' item lists MUST be re-read before the register's")
    print("  per-item status (已修 / 部分修 / 未修) is trusted again:")
    for a in stale:
        print("    - %s" % a)
    print("")
    print("  (%d/%d registered articles are byte-identical to the baseline, so"
          % (len(untouched), len(REGISTERED_ARTICLES)))
    print("   their numbers cannot have drifted.)")
    print("")
    print("★ after re-reading, update the baseline in")
    print("  %s" % doc_path)
    print("  — and the count in the same edit, because the two move together.")
    return 1


if __name__ == "__main__":
    sys.exit(main())
