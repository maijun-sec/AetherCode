#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""check-tui-summary-contract.py -- A CLIENT MUST NOT LOOK FOR A MARKER THE DAEMON NEVER WRITES.

★ THE DEFECT THIS GATE WAS BORN FROM (R446, B45 #2) ★

The TUI's chat column used to end every assistant turn with a footer that
rendered::

    ⚠ auto-summary pending

The footer's own documentation said the post-turn hook would "populate it
within ~1s".  Measured (R446): **9 of 9** assistant messages the daemon had
actually recorded took that branch -- and the hook it was waiting for
(`aethercode-tasks`'s `engine/summary` package, wired by `engine/core/
SupervisorService`) was **dead code**: nothing on the daemon's path reaches
it.  ⇒ the UI showed a permanently-true warning that promised something no
code would ever deliver.  ★ A signal that is always true and never resolves
is worse than no signal: the user is told to wait for a thing that is never
going to happen.

⇒ The general shape: ★ **a client may DETECT a marker only if the daemon
actually PRODUCES it.** ★ The marker is the contract; the two sides must
agree or the contract is a fiction.

★ HOW THE TWO SIDES ARE FOUND ★

  * a client DETECTOR is a client source line that CONSUMES the marker --
    it matches it (a regex literal, or a string handed to `match` /
    `startsWith` / `includes` / ... );
  * a client PRODUCER is a client source line that EMITS the marker (the
    desktop's RPC-diagnostics panel writes its own `## Summary` report
    heading -- that is a producer, and it is not a defect);
  * a daemon PRODUCER is a class **on the daemon's path** (see
    `scripts/daemon-reachability.py`) whose source contains the marker.

⇒ A detector with no daemon producer is the defect.  A detector WITH one is
fine -- that is the contract working.

★ WHY "ON THE DAEMON'S PATH" AND NOT "IN THE REACTOR" ★ The reactor holds
several products (`aethercode-deepagents`, `aethercode-talon`,
`aethercode-acp`).  A class only THOSE products reach is not dead -- it is
simply off the daemon's path, and the clients never talk to it.  ⇒ the
liveness question is asked against the daemon's entry points.

★ THREE STATES, NOT TWO ★
  ``0`` OK           -- every invariant holds
  ``1`` BROKEN       -- a contract has no producer
  ``2`` NOT MEASURED -- a tree could not be read (that is NOT a pass)

Usage:
    python scripts/check-tui-summary-contract.py [--root <repo>]
    python scripts/check-tui-summary-contract.py --reverse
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
# copies of the Software.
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
import shutil
import sys
import tempfile
from pathlib import Path

try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
except Exception:
    pass

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

# --------------------------------------------------------------- the contract
# The markers of the "turn summary" convention.  Each is one contract:
# a client that looks for it needs a daemon that writes it.
#
# ★ THE MARKER IS A PATTERN, NOT A STRING ★ A detector does not spell the
# heading the way the producer does: the producer writes "## Summary" while
# the detector writes a REGEX -- `/^##\s+Summary[ \t]*$/m`.  A gate that
# searches for the literal therefore finds the producer and MISSES the
# detector -- which is the one side that matters.  ⇒ both sides are matched
# by the same pattern: "##", then the separator noise a regex may carry
# (`\s+`, `\s*`, `{1,3}`, ...), then "Summary".
MARKERS = [
    ("heading",
     re.compile(r"##(?:\{[^}]*\}|\s|\\[sSdDwW][+*?]?){0,4}Summary"),
     "## Summary"),
    ("tag", re.compile(r"<auto-summary>"), "<auto-summary>"),
]

# The client trees.  Both are the renderers of an assistant turn.
CLIENT_TREES = [
    ("tui", "aethercode-tui/src"),
    ("desktop", "aethercode-desktop/src"),
]

# The calls that CONSUME a string (as opposed to emitting it).
MATCHISH = re.compile(
    r"\b(match|exec|test|startsWith|endsWith|includes|indexOf|lastIndexOf|"
    r"search|split|replace|replaceAll|RegExp|regex)\b")

SKIP_DIRS = {"node_modules", "dist", "build", ".git", "target", "__tests__"}

# ---------------------------------------------------------------- comment strip
_BLOCK = re.compile(r"/\*.*?\*/", re.S)
_LINE = re.compile(r"//[^\n]*")


def strip_ts_comments(src: str) -> str:
    """Remove block and line comments; string literals survive.

    ★ WHY ★ a comment that says "the daemon emits `## Summary`" answers the
    question while the code does not.  The stripper keeps the string
    literals, because the marker lives in one.
    """
    out = []
    i, n = 0, len(src)
    state = "code"
    while i < n:
        c = src[i]
        nxt = src[i + 1] if i + 1 < n else ""
        if state == "code":
            if c == "/" and nxt == "/":
                state = "line"
                out.append("  ")
                i += 2
                continue
            if c == "/" and nxt == "*":
                state = "block"
                out.append("  ")
                i += 2
                continue
            if c == "'":
                state = "sq"
            elif c == '"':
                state = "dq"
            elif c == "`":
                state = "tpl"
            out.append(c)
            i += 1
            continue
        if state == "line":
            if c == "\n":
                state = "code"
                out.append("\n")
            else:
                out.append(" ")
            i += 1
            continue
        if state == "block":
            if c == "*" and nxt == "/":
                state = "code"
                out.append("  ")
                i += 2
                continue
            out.append("\n" if c == "\n" else " ")
            i += 1
            continue
        out.append(c)
        if c == "\\" and i + 1 < n:
            out.append(src[i + 1])
            i += 2
            continue
        if (state == "sq" and c == "'") or (state == "dq" and c == '"') \
                or (state == "tpl" and c == "`"):
            state = "code"
        i += 1
    return "".join(out)


def inside_string(line: str, pos: int) -> bool:
    """Is the character at `pos` inside a quoted string on this line?"""
    quote = None
    i = 0
    while i < len(line):
        c = line[i]
        if quote is None:
            if c in ("'", '"', "`"):
                quote = c
        else:
            if c == "\\":
                i += 2
                continue
            if c == quote:
                quote = None
        if i == pos:
            return quote is not None
        i += 1
    return quote is not None


def client_sources(root: Path):
    """-> [(rel, text)] for every client production source, or None if a
    client tree is missing.

    ★ THIS FUNCTION USED TO BE A GENERATOR ★ It had a `yield None, None`
    in its "tree missing" branch, which silently turned the whole function
    into a generator: the `return out` at the end then just stopped the
    iteration, and the caller received an EMPTY sequence -- so the gate
    scanned NOTHING and reported green.  A gate that measures nothing must
    say so, not pass.  ⇒ the "missing tree" case is a plain `return None`
    and the caller turns it into NOT MEASURED (exit 2).
    """
    out = []
    for _label, rel_tree in CLIENT_TREES:
        base = root / rel_tree
        if not base.exists():
            return None
        for p in sorted(base.rglob("*")):
            if not p.is_file() or p.suffix not in {".ts", ".tsx"}:
                continue
            if any(part in SKIP_DIRS for part in p.parts):
                continue
            if ".test." in p.name:
                continue
            rel = p.relative_to(root).as_posix()
            out.append((rel, strip_ts_comments(p.read_text(encoding="utf-8", errors="replace"))))
    return out


def detectors_in(rel: str, text: str):
    """-> [(marker_name, line_no, line)] where the line CONSUMES the marker."""
    hits = []
    for name, pattern, _display in MARKERS:
        for m in pattern.finditer(text):
            idx = m.start()
            line_no = text.count("\n", 0, idx) + 1
            line_start = text.rfind("\n", 0, idx) + 1
            line_end = text.find("\n", idx)
            if line_end < 0:
                line_end = len(text)
            line = text[line_start:line_end]
            col = idx - line_start
            if inside_string(line, col):
                # a string literal: it is a CONSUMER only if the line also
                # calls something that matches
                if not MATCHISH.search(line):
                    continue
            # otherwise the marker sits in a bare regex literal -> a CONSUMER
            hits.append((name, line_no, line.strip()))
    return hits


def load_reachability(root: Path):
    path = root / "scripts" / "daemon-reachability.py"
    spec = importlib.util.spec_from_file_location("daemon_reachability", str(path))
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


def daemon_producers(root: Path):
    """-> {marker_name: [fqn]} for producers ON THE DAEMON'S PATH."""
    mod = load_reachability(root)
    classes, _files = mod.collect(root)
    edges = mod.build_edges(classes)
    on_daemon, _missing = mod.closure(mod.DAEMON_ROOTS, edges)
    out = {name: [] for name, _p, _d in MARKERS}
    for fqn in on_daemon:
        info = classes[fqn]
        text = mod.strip_java_comments(info.path.read_text(encoding="utf-8", errors="replace"))
        for name, pattern, _display in MARKERS:
            if pattern.search(text):
                out[name].append(fqn)
    return out


# ---------------------------------------------------------------- self-test
SELFTEST_LINES = [
    ("a regex literal consumes the marker",
     "const RE = /^##\\s+Summary[ \\t]*$/m;", True),
    ("a string handed to startsWith consumes the marker",
     'if (body.startsWith("<auto-summary>")) {', True),
    ("a string handed to includes consumes the marker",
     'if (text.includes("## Summary")) {', True),
    ("a push is a PRODUCER, not a consumer",
     "lines.push('## Summary');", False),
    ("a plain assignment is a PRODUCER, not a consumer",
     'const s = "## Summary";', False),
    ("a regex without the marker is not a hit",
     "const RE = /^##\\s+Tasks[ \\t]*$/m;", False),
]


def self_test():
    """量具的量具：the classifier must agree with these six cases."""
    bad = []
    for name, line, want in SELFTEST_LINES:
        got = bool(detectors_in("synthetic.ts", line))
        if got != want:
            bad.append((name, want, got))
    return bad


# ------------------------------------------------------------------ checks
def run_checks(root: Path):
    """-> (checked, problems)"""
    st = self_test()
    if st:
        return 0, ["NOT MEASURED: the classifier is broken: %s" % (st,)]

    sources = client_sources(root)
    if sources is None:
        return 0, ["NOT MEASURED: a client tree is missing"]

    try:
        producers = daemon_producers(root)
    except Exception as exc:  # noqa: BLE001
        return 0, ["NOT MEASURED: the daemon's liveness could not be computed: %s" % exc]

    problems = []
    checked = 0
    for rel, text in sources:
        for name, line_no, line in detectors_in(rel, text):
            if producers.get(name):
                continue
            problems.append(
                "%s:%d  the client DETECTS the %s marker (%r) and the daemon has NO "
                "producer for it on its path  ==>  the UI can only ever show a "
                "state that never resolves" % (rel, line_no, name, line[:70]))
    if not problems:
        checked = 1
    return checked, problems


# ------------------------------------------------------------------ reverse
REVERSE = [
    ("a client detector for a marker nobody produces",
     "aethercode-tui/src/components/ChatBlocks.tsx",
     "const body = block.md;",
     "const SUMMARY_RE = /^##\\s+Summary[ \\t]*$/m;\n    const body = block.md;"),
    ("a client detector for the auto-summary tag",
     "aethercode-tui/src/components/ChatBlocks.tsx",
     "const body = block.md;",
     'if (block.md.startsWith("<auto-summary>")) { /* x */ }\n    const body = block.md;'),
]


def run_reverse(root: Path):
    """Mutate a COPY of a client tree once per invariant and assert the gate
    catches it.

    ★ THE REVERSE CHECK RUNS THE GATE'S OWN MEASUREMENT ★ An earlier shape
    of this function re-implemented the detector scan inline, so it could
    have passed while the gate itself stayed green -- a reverse check that
    tests a DIFFERENT code path proves nothing.  ⇒ the producers are
    measured once from the real tree (the daemon side does not change), and
    the mutated client copy is then measured by the SAME
    `detectors_in` / `inside_string` code the gate uses.
    """
    print("reverse checks: each mutation must turn the gate RED")
    print()

    try:
        producers = daemon_producers(root)
    except Exception as exc:  # noqa: BLE001
        print("NOT MEASURED: the daemon's liveness could not be computed: %s" % exc)
        return 2

    missed = []
    with tempfile.TemporaryDirectory(prefix="summary-contract-rev-") as tmp:
        base = Path(tmp)
        for case_no, (label, rel, old, new) in enumerate(REVERSE):
            src = root / rel
            if not src.exists():
                print("  X SETUP BROKEN: %s does not exist" % rel)
                missed.append(label)
                continue
            text = src.read_text(encoding="utf-8")
            if old not in text:
                print("  X SETUP BROKEN: the mutation anchor is not in %s" % rel)
                missed.append(label)
                continue
            # copy the client trees, then mutate the copy
            copy_root = base / ("case%d" % case_no) / "repo"
            for _label, rel_tree in CLIENT_TREES:
                tree = root / rel_tree
                if tree.exists():
                    dst = copy_root / rel_tree
                    dst.parent.mkdir(parents=True, exist_ok=True)
                    shutil.copytree(tree, dst)
            target = copy_root / rel
            target.write_text(text.replace(old, new, 1), encoding="utf-8")

            sources = client_sources(copy_root)
            problems = []
            for r, t in sources:
                for name, line_no, line in detectors_in(r, t):
                    if producers.get(name):
                        continue
                    problems.append("%s:%d %s" % (r, line_no, name))
            if problems:
                print("  OK %-52s -> %d hit(s): %s" % (label, len(problems), problems[0]))
            else:
                print("  X %-52s -> NOT CAUGHT (the mutation survived)" % label)
                missed.append(label)
    print()
    if missed:
        print("REVERSE BROKEN: %d mutation(s) survived" % len(missed))
        return 1
    print("OK: every mutation was caught (%d reverse check(s))" % len(REVERSE))
    return 0


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=None, help="path to the repository root")
    ap.add_argument("--reverse", action="store_true",
                    help="mutate a copy of a client file and assert the gate catches it")
    args = ap.parse_args()
    root = Path(args.root) if args.root else _DEFAULT_ROOT

    if args.reverse:
        return run_reverse(root)

    print("root: %s" % root)
    print()
    checked, problems = run_checks(root)
    for p in problems:
        print("  X " + p)
    print()
    print("checked %d invariant(s)" % checked)
    if problems:
        print("BROKEN: %d problem(s)" % len(problems))
        return 1
    print("OK: every marker a client detects is a marker the daemon produces.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
