#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""THE ONE PRUNED WALK (R493)

★ THE NAME ★ it is not called ``check-*`` on purpose: the manifest gate
  treats a file whose NAME says "this is a gate" as a gate, and a helper
  that is not a gate must not wear that name (else it is a gate nobody
  lists -- the exact defect that gate exists to end).

★ THE DEFECT THIS EXISTS FOR ★
A gate that says "skip these directories" but filters AFTER the walk has
still walked them.  ``Path.rglob("*")`` descends into ``node_modules`` and
``target`` before the caller ever sees the path -- so the skip list was a
filter on the RESULT, not on the WALK.

★ WHAT THAT COST ★ measured on this repository (2026-12-09):
``scripts/check_mixed_eol.py`` had been running for 28 minutes and had used
5 seconds of CPU.  It was crawling two ``node_modules`` trees and 24
``target`` trees, one file at a time, on a disk that was busy with
somebody else's build.  The same shape was in
``scripts/check-reader-criterion.py``, whose source roots include the whole
``aethercode/`` module tree.

⇒ ⇒ A check that takes half an hour is a check nobody runs -- and the
gate suite is run every wave, so one slow gate taxes every wave.  ⇒ ⇒
⇒ ★ THE SKIP HAS TO HAPPEN INSIDE THE WALK: the directory list is pruned
before the walker descends.

★ AND THE SCOPE WAS ALSO WRONG ★ pruning the heavy directories was not
enough: the gate still read 21456 files while the repository holds 4096
tracked ones.  81% of what it read was not this repository's code:

  * ``reference/projects/*`` -- two **git submodules** (mode 160000): their
    worktrees are other repositories, and their 12638 files are not ours;
  * ``.aethercode/`` -- this machine's scratch directory (gitignored);
  * ``release/`` -- the artifacts of past releases (untracked);
  * ``reference/benchmarks/`` -- a third-party dataset, byte for byte the
    upstream's (the sibling encoding gate excludes it for that reason).

⇒ ⇒ So the walk skips THREE kinds of thing, and each kind has its own
rule: a DIRECTORY NAME (heavy build output), a PATH PREFIX (this
repository's own scratch and output directories), and a NESTED REPOSITORY
(a directory that carries its own ``.git`` -- a submodule worktree or a
cloned project, which is never this repository's source).

★ WHY THE FILESYSTEM AND NOT GIT ★ the repository's own rule (AGENTS.md):
do not enumerate with ``git ls-files`` -- a gate whose reverse check runs on
a COPY of the tree would enumerate an empty set and pass for the wrong
reason.  Git is asked only the one thing it is authoritative about.  So:
walk the filesystem, and prune the walk.

★ AND THE WALK MUST WORK ON A TREE THAT IS NOT A REPOSITORY ★
``scripts/check-gate-skip-semantics.py`` runs ``check_mixed_eol.py`` against
a synthetic tree; a walk that asked git for the file list would find
nothing there, and the behavioural claim would be vacuous.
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

import os
from pathlib import Path

# ★ THE CANONICAL SKIP SET ★ one list, owned here.  A gate that needs extra
#   names passes ``skip_dirs=SKIP_DIRS | {...}`` -- the extra names are its
#   own, the common ones are not copied into it.
SKIP_DIRS = frozenset({
    "node_modules",
    "target",
    ".git",
    "dist",
    ".pnpm",
    "build",
    "out",
})

# ★ THE PATHS THAT ARE NOT THIS REPOSITORY'S CODE ★ relative to the walk
#   root, with a trailing separator.  A directory NAME would be too blunt
#   (there is no directory named "release" that means anything else, but
#   there are plenty of directories named "projects" that do).
SKIP_PATHS = (
    ".aethercode/",     # this machine's scratch directory (gitignored)
    "release/",         # the artifacts of past releases (untracked)
)


def _is_nested_repo(path: Path) -> bool:
    """Does this directory carry its own ``.git``?

    ★ A SUBMODULE WORKTREE IS NOT THIS REPOSITORY ★ a submodule is a
    gitlink (mode 160000) in the index; on disk its worktree holds a
    ``.git`` FILE.  Its files are another repository's files, and this
    repository's gates have no business reading them -- and there are
    12638 of them under ``reference/projects/`` alone.
    """
    try:
        return (path / ".git").exists()
    except OSError:
        return False


def pruned_files(root, suffixes=None, skip_dirs=SKIP_DIRS,
                 skip_paths=SKIP_PATHS, lowercase_suffixes=False):
    """Every FILE under ``root`` that is not inside a skipped directory.

    ★ THE PRUNE IS INSIDE THE WALK ★ ``dirnames[:] = [...]`` edits the
    list the walker is about to descend into, so a skipped directory is
    never entered -- not "entered and then thrown away".

    :param root: the directory to walk (a missing directory yields nothing)
    :param suffixes: when given, only files with these suffixes
    :param skip_dirs: the directory NAMES to prune
    :param skip_paths: the path PREFIXES (relative to ``root``) to prune
    :param lowercase_suffixes: compare the suffix lowercased (the two
        callers disagreed: one matched ``.JAVA``, the other did not, and a
        shared helper must not silently change either one's set)
    """
    out = []
    if root is None:
        return out
    base = Path(root)
    if not base.is_dir():
        return out
    skip = set(skip_dirs)
    prefixes = tuple(skip_paths or ())
    for dirpath, dirnames, filenames in os.walk(base):
        here = Path(dirpath)
        keep = []
        for name in dirnames:
            if name in skip:
                continue
            child = here / name
            if prefixes:
                try:
                    rel = child.relative_to(base).as_posix() + "/"
                except ValueError:
                    rel = ""
                if rel and any(rel.startswith(p) for p in prefixes):
                    continue
            if _is_nested_repo(child):
                continue
            keep.append(name)
        dirnames[:] = keep
        for name in filenames:
            p = here / name
            if suffixes is not None:
                suf = p.suffix.lower() if lowercase_suffixes else p.suffix
                if suf not in suffixes:
                    continue
            out.append(p)
    return out
