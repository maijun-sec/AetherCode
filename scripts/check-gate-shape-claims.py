#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""★ A GATE-SHAPE NUMBER MUST CARRY ITS ROUND ★

The gap register describes each gate it introduces: "check-memory-audit-
coverage.py (23 invariants + 9 reverse checks)".  Those two numbers are **the
gate's own shape** -- they change whenever somebody adds an invariant.

⇒ So every such number in the register is **a copy of a truth that lives in
the gate**, and a copy with no time stamp rots: the gate grows, the number
does not, and the register keeps describing a gate that no longer exists.

★ WHY THIS GATE IS NARROW, AND WHAT IT DELIBERATELY DOES NOT DO ★

An earlier draft of this gate compared **all** copies of a gate's shape with
each other and reported the disagreement.  ★ **That rule is wrong**, and
measuring it is what showed it: the register describes
``scripts/check-memory-audit-coverage.py`` as "20 invariants + 7 reverse
checks" in the R425 row and as "23 invariants + 9 reverse checks" in the R427
row.  Those are **not** a stale copy and a fresh copy -- they are **two
rounds' snapshots**, and **each one is correct for its own round**.  A rule
that flags them is the *same disease* it is meant to catch (Lesson 1820:
"historical value mistaken for the current value"), wearing a gate's
clothes.

⇒ ⇒ So this gate checks the things that are **unambiguously** wrong:

  1. **The named gate must exist.**  A register that points at a gate
     nobody can run is pointing at nothing.
  2. **The number must carry its round.**  Every shape claim must sit in
     a context that names a round (``R###`` / ``波次 N``), so that the
     number reads as "the shape at that round" and not as "the shape now".
  3. **The claim must be attached.**  A shape number with no gate named
     next to it cannot be checked by anybody ⇒ that is NOT MEASURED, not
     a pass.

★ WHAT IT DOES NOT CHECK ★ the truth of the number itself.  Verifying that
would mean running the gate and reading the count it prints -- which was
measured: the eight gates the register names cost **~135 s** wall clock run
in parallel, and it only makes sense for claims stated in the PRESENT tense.
The register states them in the PAST tense (per round), so the check would
have to know which round each row describes -- a git-history question, not
a text question.  ⇒ ⇒ **So this gate checks the shape's ANCHOR (which gate,
which round), and says so, rather than pretending to check the number.**

★ OUT OF SCOPE, AND SAID SO ★ a shape number attached to something that is
not a gate script (a test file, a glob) is counted and printed, not checked:
this gate measures GATE shapes.  It does not claim the other face.

★ THREE STATES, NOT TWO ★ (house rule)
  ``0`` OK            -- every claim names a real gate and carries a round.
  ``1`` BROKEN        -- a claim names a gate that is not there, or carries
                         no round.
  ``2`` NOT MEASURED  -- the register could not be read, or a claim has no
                         owner (nothing can be checked against it).

Usage:

    python scripts/check-gate-shape-claims.py [--doc <register>]
                                              [--backlog <backlog>]
                                              [--root <tree>]
                                              [--reverse]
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
import shutil
import sys
import tempfile
from pathlib import Path

_HERE = Path(__file__).resolve().parent
DEFAULT_ROOT = _HERE.parent
DEFAULT_DOC = DEFAULT_ROOT / "doc" / "tech-docs" / "blog-gap-status-2026-12-05.md"
DEFAULT_BACKLOG = DEFAULT_ROOT / "doc" / "tech-docs" / "gap-register-r419-backlog.md"

# "N 条不变量" / "N 条反向验" / "N 项反向验"
CLAIM_RE = re.compile(r"(?P<num>\d+)\s*(?:条|项)\s*(?P<kind>不变量|反向验)")
# a backticked path -- the owner of a claim is the nearest one before it
OWNER_RE = re.compile(r"`([^`\n]+)`")
# a gate script (the only kind of owner this gate can measure)
GATE_RE = re.compile(r"^(?:[^/]*/)?check[^/]*\.py$")
# a round marker: "R467" / "波次 88"
ROUND_RE = re.compile(r"R\d{3}|波次\s*\d+")

# The files the gate needs in order to measure anything.
NEEDED = ("doc/tech-docs/blog-gap-status-2026-12-05.md",
          "doc/tech-docs/gap-register-r419-backlog.md",
          "scripts")


def looks_ordinal(prefix):
    """True when the number is an ORDINAL ("第 8 条不变量"), not a count.

    "23 条不变量" copies the gate's shape; "第 8 条不变量" only says which
    invariant is meant.  Conflating the two would make this gate report a
    contradiction that does not exist.
    """
    return bool(re.search(r"第\s*$", prefix))


def read_text(path):
    try:
        return path.read_text(encoding="utf-8")
    except OSError:
        return None


def block_of(lines, idx):
    """The context a claim lives in.

    A table row is its own context.  Otherwise it is the contiguous block of
    non-empty lines around it -- the register's header is one such block, and
    a claim there inherits the round markers the block carries.
    """
    line = lines[idx]
    if line.startswith("|"):
        return line
    start = idx
    while start > 0 and lines[start - 1].strip():
        start -= 1
    end = idx
    while end + 1 < len(lines) and lines[end + 1].strip():
        end += 1
    return "\n".join(lines[start:end + 1])


def collect_claims(docs):
    """Every gate-shape claim, with its owner and its context."""
    claims = []
    for path in docs:
        text = read_text(path)
        if text is None:
            continue
        lines = text.split("\n")
        # ★ R481: THE LINE NUMBER IS 1-BASED ★ the context of a claim is
        # the line the claim is ON.  This used to be `enumerate(lines)`
        # with `block_of(lines, lineno - 1)`, which took the PREVIOUS
        # line's context: a table row was judged by whatever round marker
        # the row above it carried.  ⇒ the gate was green for the wrong
        # reason, and a row whose own line had no marker passed whenever
        # its neighbour had one.  ⇒ 1-based numbering makes `lineno - 1`
        # the claim's own index.
        for lineno, line in enumerate(lines, 1):
            for m in CLAIM_RE.finditer(line):
                if looks_ordinal(line[:m.start("num")]):
                    continue          # ordinal ("第 8 条"), not a count
                kind = "invariants" if m.group("kind") == "不变量" else "reverse"
                owners = list(OWNER_RE.finditer(line[:m.start("num")]))
                owner = owners[-1].group(1) if owners else None
                claims.append({
                    "doc": path.name,
                    "line": lineno,
                    "num": int(m.group("num")),
                    "kind": kind,
                    "owner": owner,
                    "is_gate": bool(owner and GATE_RE.match(owner)),
                    "round": bool(ROUND_RE.search(block_of(lines, lineno - 1))),
                    "context": line[max(0, m.start() - 40):m.end() + 20],
                })
    return claims


def gate_exists(root, name):
    want = name.replace("\\", "/").lstrip("./")
    for cand in (root / want, root / "scripts" / want):
        if cand.exists():
            return True
    return False


def check(root, doc_path, backlog_path):
    """Measure.  Returns (problems, unmeasured, stats)."""
    problems = []
    unmeasured = []
    stats = {}

    claims = collect_claims([doc_path, backlog_path])
    stats["claims"] = len(claims)
    if not claims:
        unmeasured.append("no shape claim found -- the gauge would be measuring "
                          "nothing")
        return problems, unmeasured, stats

    in_scope = [c for c in claims if c["is_gate"]]
    other = [c for c in claims if c["owner"] is not None and not c["is_gate"]]
    unattached = [c for c in claims if c["owner"] is None]
    stats["in_scope"] = len(in_scope)
    stats["other"] = len(other)
    stats["unattached"] = len(unattached)

    # rule 1 -- the named gate must exist
    for c in in_scope:
        if not gate_exists(root, c["owner"]):
            problems.append("%s:%d: it names `%s`, which is not in the repo"
                            % (c["doc"], c["line"], c["owner"]))

    # rule 2 -- the number must carry its round
    for c in in_scope:
        if not c["round"]:
            problems.append("%s:%d: a shape number (%d %s) with no round marker "
                            "in its context => nobody can tell which round it "
                            "belongs to"
                            % (c["doc"], c["line"], c["num"], c["kind"]))

    # rule 3 -- a claim with no owner cannot be checked by anybody
    for c in unattached:
        unmeasured.append("%s:%d: a shape number (%d %s) with no gate named "
                          "next to it => nothing to check it against"
                          % (c["doc"], c["line"], c["num"], c["kind"]))

    stats["other_owners"] = [(c["doc"], c["line"], c["owner"]) for c in other]
    stats["unattached_detail"] = [(c["doc"], c["line"]) for c in unattached]
    return problems, unmeasured, stats


# --------------------------------------------------------------- reverse
# Each mutation must turn this gate RED, and it must be caught by the rule
# that is supposed to catch it -- not by an unrelated failure.
REVERSE_MUTATIONS = [
    {
        "label": "rule 1: the gate the register names is gone",
        "expect": "problem",
        "needle": "which is not in the repo",
        "rename": ("scripts/check-desktop-session-entry.py",
                   "scripts/check-desktop-session-entry-GONE.py"),
    },
    # ★ R481: THE OLD VERSION OF THIS CHECK WAS CAUGHT FOR THE WRONG
    # REASON ★ it removed the round marker from a row that carries NO
    # claim of its own -- and the gate, then off by one, was reading the
    # PREVIOUS line, so it blamed the neighbouring row and called that a
    # catch.  ⇒ the check proved nothing about rule 2.  ⇒ the mutation
    # below removes the marker from the claim's OWN line (the B40 row:
    # one marker, and a gate-shaped claim on it), which is what rule 2 is
    # actually about.
    {
        # ★ R481: THIS MUTATION PROVES THE CONTEXT IS THE CLAIM'S OWN LINE ★
        # the B40 row carries exactly ONE round marker ("R432") and the
        # row above it carries one too.  Removing the row's own marker
        # must turn the gate RED: before the off-by-one fix the gate read
        # the PREVIOUS line and stayed green.
        "label": "rule 2: the round marker is gone from the claim's own line",
        "expect": "problem",
        "needle": "no round marker",
        "edit": ("doc/tech-docs/blog-gap-status-2026-12-05.md",
                 "右面板 tab 词表的三份拷贝 | **已修（R432）**",
                 "右面板 tab 词表的三份拷贝 | **已修**"),
    },
    {
        "label": "rule 3: the claim names no gate",
        "expect": "unmeasured",
        "needle": "nothing to check it against",
        "edit": ("doc/tech-docs/gap-register-r419-backlog.md",
                 "**门禁** `scripts/check-desktop-reachability.py`"
                 "（**1 条不变量 + 2 项反向验全咬**）",
                 "**门禁**（**1 条不变量 + 2 项反向验全咬**）"),
    },
]


def copy_tree(src, dst):
    for rel in NEEDED:
        s = src / rel
        d = dst / rel
        if s.is_dir():
            shutil.copytree(s, d)
        elif s.exists():
            d.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(s, d)


def run_reverse(root):
    print("reverse checks: each mutation must turn the gate RED")
    print()
    missed = []
    with tempfile.TemporaryDirectory(prefix="gate-shape-rev-") as tmp:
        base = Path(tmp) / "tree"
        base.mkdir(parents=True)
        copy_tree(root, base)
        doc = base / "doc" / "tech-docs" / "blog-gap-status-2026-12-05.md"
        backlog = base / "doc" / "tech-docs" / "gap-register-r419-backlog.md"
        for mut in REVERSE_MUTATIONS:
            touched = []
            broken = False
            try:
                if "rename" in mut:
                    old_rel, new_rel = mut["rename"]
                    src = base / old_rel
                    dst = base / new_rel
                    if not src.exists():
                        print("  X SETUP BROKEN: %s does not exist" % old_rel)
                        broken = True
                    else:
                        src.rename(dst)
                        touched.append((dst, src))
                if "edit" in mut:
                    rel, old, new = mut["edit"]
                    path = base / rel
                    if not path.exists():
                        print("  X SETUP BROKEN: %s does not exist" % rel)
                        broken = True
                    else:
                        original = path.read_bytes()
                        body = original.decode("utf-8")
                        if old not in body:
                            print("  X SETUP BROKEN: %s -- the anchor is not in "
                                  "%s" % (mut["label"], rel))
                            broken = True
                        else:
                            body = body.replace(old, new, 1)
                            path.write_bytes(body.encode("utf-8"))
                            touched.append((path, original))
                if broken:
                    missed.append(mut["label"])
                    continue
                problems, unmeasured, _stats = check(base, doc, backlog)
                if mut["expect"] == "problem":
                    if not problems:
                        print("  X %-56s -> NOT CAUGHT (the mutation survived)"
                              % mut["label"])
                        missed.append(mut["label"])
                    elif not any(mut["needle"] in p for p in problems):
                        print("  X %-56s -> caught, but for the WRONG reason "
                              "(%s) -- the mutation was not measured"
                              % (mut["label"], problems[0][:90]))
                        missed.append(mut["label"])
                    else:
                        print("  OK %-56s -> %d problem(s): %s"
                              % (mut["label"], len(problems), problems[0][:110]))
                else:
                    if not unmeasured:
                        print("  X %-56s -> NOT CAUGHT (the mutation survived)"
                              % mut["label"])
                        missed.append(mut["label"])
                    elif not any(mut["needle"] in u for u in unmeasured):
                        print("  X %-56s -> caught, but for the WRONG reason "
                              "(%s) -- the mutation was not measured"
                              % (mut["label"], unmeasured[0][:90]))
                        missed.append(mut["label"])
                    else:
                        print("  OK %-56s -> %d unmeasured: %s"
                              % (mut["label"], len(unmeasured),
                                 unmeasured[0][:110]))
            finally:
                for path, original in touched:
                    if isinstance(original, bytes):
                        path.write_bytes(original)
                    else:
                        path.rename(original)
    print()
    if missed:
        print("REVERSE BROKEN: %d mutation(s) survived" % len(missed))
        return 1
    print("OK: every mutation was caught (%d reverse check(s))"
          % len(REVERSE_MUTATIONS))
    return 0


def self_check():
    """The gauge must measure something before it is allowed to pass."""
    probes = [
        ("CLAIM_RE finds a shape",
         bool(CLAIM_RE.search("门禁 x（23 条不变量 + 9 条反向验）"))),
        ("an ordinal is recognised as an ordinal",
         looks_ordinal("新增的第 ")),
        ("a plain count is NOT an ordinal",
         not looks_ordinal("门禁 x（")),
        ("GATE_RE accepts a gate script",
         bool(GATE_RE.match("scripts/check-x.py"))),
        ("GATE_RE rejects a test file",
         not GATE_RE.match("aethercode-tui/scripts/test/r433.test.mjs")),
        ("ROUND_RE finds R467", bool(ROUND_RE.search("已修（R467，波次 88）"))),
        ("ROUND_RE finds 波次 88", bool(ROUND_RE.search("波次 88"))),
    ]
    ok = True
    for name, got in probes:
        print("  self-check: %-38s %s" % (name, "OK" if got else "FAILED"))
        if not got:
            ok = False
    return ok


def main():
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass

    ap = argparse.ArgumentParser()
    ap.add_argument("--doc", default=None)
    ap.add_argument("--backlog", default=None)
    ap.add_argument("--root", default=None)
    ap.add_argument("--reverse", action="store_true")
    args = ap.parse_args()

    root = Path(args.root) if args.root else DEFAULT_ROOT
    doc_path = Path(args.doc) if args.doc else (root / DEFAULT_DOC.relative_to(DEFAULT_ROOT))
    backlog_path = (Path(args.backlog) if args.backlog
                    else (root / DEFAULT_BACKLOG.relative_to(DEFAULT_ROOT)))

    if args.reverse:
        return run_reverse(root)

    print("register: %s" % doc_path)
    print("backlog : %s" % backlog_path)
    print()
    print("=== self-check ===")
    if not self_check():
        print("BROKEN: the gauge cannot read the shapes it is supposed to check")
        return 1

    problems, unmeasured, stats = check(root, doc_path, backlog_path)
    print()
    print("=== claims found ===")
    print("gate-shape claims: %d" % stats.get("claims", 0))
    print("  attached to a gate script:      %d" % stats.get("in_scope", 0))
    print("  attached to something else:      %d  (out of scope: this gate "
          "measures gate shapes)" % stats.get("other", 0))
    print("  not attached to anything:        %d" % stats.get("unattached", 0))
    for doc_name, lineno, owner in stats.get("other_owners", []):
        print("    other-owner: %s:%d  owner=%s" % (doc_name, lineno, owner))

    print()
    print("=== rule 1: does the named gate exist? ===")
    print("=== rule 2: does the number carry its round? ===")
    print("=== rule 3: is every claim attached to something? ===")
    for p in problems:
        print("  X " + p)
    for u in unmeasured:
        print("  ? " + u)

    print()
    if problems:
        print("BROKEN: %d problem(s)" % len(problems))
        return 1
    if unmeasured:
        print("NOT MEASURED: %d claim(s) could not be checked" % len(unmeasured))
        return 2
    print("OK: every gate-shape claim names a gate that exists and carries "
          "its round.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
