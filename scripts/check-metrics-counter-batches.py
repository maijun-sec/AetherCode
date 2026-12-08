#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Gate: every metrics counter carries a batch marker, and says the truth.

★ WHY THIS GATE EXISTS ★

A third party groups this repository's counters by the batch marker in
each field's comment -- the first ``R<round>`` above the field IS the
batch.  That works for 29 of the 41 counters.  The other 12 had no marker
at all, so the only way to tell "the turn layer (10)" from "the token
layer (2)" was to read the prose above the group -- which is exactly the
kind of classification that drifts the moment somebody edits the prose.

So this gate pins two things:

  1. EVERY counter carries its own batch marker, in its OWN javadoc.
     Not inherited from a group comment: inherited markers are the reason
     a third party had to guess.
  2. EVERY counter says the TRUTH about whether anything increments it.
     A counter that no production code touches must declare that
     ("NOT WIRED"), and a counter that IS wired must not keep a stale
     declaration.  "The class is there, the mechanism is not connected" is
     a real state -- but it has to be a DECLARED state, not a silent one.

★ THREE STATES, NOT TWO ★  ``0`` OK, ``1`` BROKEN,
``2`` NOT MEASURED (a file could not be read -- that is not a pass).

★ IT REPORTS HOW MANY IT CHECKED ★ a gate that cannot say
"I measured N things" may be measuring nothing.

Usage:
    python -B scripts/check-metrics-counter-batches.py [--root <repo>]
    python -B scripts/check-metrics-counter-batches.py --reverse
Exit code: 0 / 1 / 2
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
import shutil
import sys
import tempfile
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8", errors="replace")

_HERE = Path(__file__).resolve().parent
_ROOT = _HERE.parent

COLLECTOR = "aethercode/aethercode-core/src/main/java/org/aethercode/core/metrics/MetricsCollector.java"
EXECUTOR = "aethercode/aethercode-core/src/main/java/org/aethercode/core/engine/StreamingToolExecutor.java"

# the batch marker: the round that introduced the counter
MARKER = re.compile(r"\b(R\d+[a-z]?)\b")

# the phrase a counter must carry when nothing in production increments it
NOT_WIRED = "NOT WIRED"

FIELD = re.compile(r"private final AtomicLong\s+(\w+)\s*=\s*new\s+AtomicLong\(\)")
METHOD = re.compile(r"public\s+(?:void|long|double|int|boolean|String)\s+(\w+)\s*\(")
BUMP = re.compile(r"\b(\w+)\s*\.\s*(?:incrementAndGet|decrementAndGet|addAndGet|accumulateAndGet|getAndSet|set)\s*\(")

# ★ a published gauge: a snapshot key whose value is a ratio() of counters ★
# The key is either a literal or one of the collector's own constants, and
# the ratio() call sits on ONE line -- so the expression is captured whole.
GAUGE = re.compile(
    r'put\(\s*(?:"([^"]+)"|([A-Z][A-Z0-9_]*))\s*,\s*(ratio\(.*\))\s*\)')
GETTER = re.compile(r"\b(\w+)\s*\.\s*get\s*\(\s*\)")


# ------------------------------------------------------------------ helpers
def main_java_files(root: Path):
    """Yield (repo-relative path, path) for every PRODUCTION java source.

    ★ src/test IS NOT PRODUCTION ★ a test that increments a
    counter proves the counter is EXERCISED, not that it is WIRED -- and
    the whole point of rule 2 is to tell those two apart.
    """
    base = root / "aethercode"
    for dirpath, dirnames, filenames in os.walk(base):
        dirnames[:] = [d for d in dirnames if d != "target"]
        if os.sep + "src" + os.sep + "main" + os.sep not in dirpath + os.sep:
            continue
        for name in filenames:
            if name.endswith(".java"):
                p = Path(dirpath) / name
                yield str(p.relative_to(root)).replace("\\", "/"), p


def comment_block_above(lines, index):
    """The comment lines directly above ``lines[index]``.

    A BLANK LINE DOES NOT BREAK THE BLOCK -- the same rule the third
    party's extractor uses, so the two agree by construction.  A code line
    does break it.
    """
    out = []
    j = index - 1
    while j >= 0:
        s = lines[j].strip()
        if s == "":
            j -= 1
            continue
        if s.startswith("/*") or s.startswith("//") or s.startswith("*") or s.endswith("*/"):
            out.append(s)
            j -= 1
            continue
        break
    out.reverse()
    return out


def javadoc_of(block):
    """The javadoc inside a comment block, or None."""
    start = None
    for k, s in enumerate(block):
        if s.startswith("/**"):
            start = k
        if s.endswith("*/") and start is not None:
            return "\n".join(block[start:k + 1])
    return None


def method_body(text, open_paren_idx):
    """Return (body_text, end_index) for the method whose '(' is at the index."""
    i = text.index("{", open_paren_idx)
    depth = 0
    n = len(text)
    while i < n:
        c = text[i]
        if c == '"':
            i += 1
            while i < n:
                if text[i] == "\\":
                    i += 2
                    continue
                if text[i] == '"':
                    break
                i += 1
        elif c == "{":
            depth += 1
        elif c == "}":
            depth -= 1
            if depth == 0:
                return text[open_paren_idx:i], i
        i += 1
    return text[open_paren_idx:], n


def parse_collector(text):
    """Return (fields, methods).

    fields: list of dicts {name, line, block, javadoc}
    methods: dict name -> set of counter field names it increments
    """
    lines = text.splitlines()
    fields = []
    for idx, line in enumerate(lines):
        m = FIELD.search(line)
        if not m:
            continue
        block = comment_block_above(lines, idx)
        fields.append({
            "name": m.group(1),
            "line": idx + 1,
            "block": block,
            "javadoc": javadoc_of(block),
        })

    methods = {}
    for m in METHOD.finditer(text):
        name = m.group(1)
        body, _end = method_body(text, m.end())
        bumped = set()
        for b in BUMP.finditer(body):
            bumped.add(b.group(1))
        methods.setdefault(name, set()).update(bumped)
    return fields, methods


def published_gauges(text):
    """The published gauges and the counters each one is computed from.

    ★ ONLY THE ratio() FORM ★ a gauge that divides two live counters can
    be structurally constant.  A raw counter is already covered by rule 2
    (a dead counter has to declare itself).

    Returns ``None`` when the snapshot's body cannot be located -- that is
    "NOT MEASURED", not "no gauge".
    """
    m = re.search(r"public\s+Map<String,\s*Object>\s+snapshot\s*\(", text)
    if not m:
        return None
    body = method_body(text, m.end())[0]
    consts = {c.group(1): c.group(2)
              for c in re.finditer(r'\bString\s+([A-Z][A-Z0-9_]*)\s*=\s*"([^"]*)"', text)}
    out = []
    for g in GAUGE.finditer(body):
        key = g.group(1) or consts.get(g.group(2))
        if key is None:
            continue
        fields = []
        for f in GETTER.finditer(g.group(3)):
            if f.group(1) not in fields:
                fields.append(f.group(1))
        out.append((key, fields))
    return out


def called_outside(root: Path, collector_rel: str, method_names):
    """Which of ``method_names`` are called from PRODUCTION code outside the
    collector itself.

    ★ THE SEARCH IS GENEROUS ON PURPOSE ★ a call site is
    counted whenever the method name appears in a call position anywhere
    outside the collector.  A same-named method on another class can
    therefore mask a dead counter -- the cost of that is a hole (a dead
    counter that does not declare itself), which is the cheaper error.
    The opposite error -- calling a LIVE counter dead and forcing a
    declaration onto it -- would turn the gate red on correct code.
    """
    called = set()
    for rel, path in main_java_files(root):
        if rel == collector_rel:
            continue
        try:
            text = path.read_text(encoding="utf-8")
        except OSError:
            continue
        for name in method_names:
            if name in called:
                continue
            if re.search(r"\b%s\s*\(" % re.escape(name), text):
                called.add(name)
    return called


# ------------------------------------------------------------------- checks
def check(root: Path):
    problems = []
    checked = 0

    rel = COLLECTOR
    path = root / rel
    try:
        text = path.read_text(encoding="utf-8")
    except OSError as exc:
        return 0, ["NOT MEASURED: %s could not be read: %s" % (rel, exc)], 0

    fields, methods = parse_collector(text)
    if not fields:
        return 0, ["NOT MEASURED: %s has no AtomicLong counter field -- the gate "
                   "would measure nothing" % rel], 0

    field_names = {f["name"] for f in fields}

    # -- 1) every counter carries its OWN batch marker ---------------------
    unmarked = []
    for f in fields:
        checked += 1
        jd = f["javadoc"]
        if not jd:
            problems.append(
                "%s:%d -- the counter %r has NO javadoc of its own => it carries no "
                "batch marker => a third party cannot group it (the marker is the "
                "first R<round> in the field's own comment; a group comment above it "
                "does not count -- inherited markers are exactly what made this "
                "un-groupable)"
                % (rel, f["line"], f["name"]))
            unmarked.append(f["name"])
            continue
        m = MARKER.search(jd)
        if not m:
            problems.append(
                "%s:%d -- the counter %r has a javadoc but NO batch marker in it => "
                "a third party cannot group it" % (rel, f["line"], f["name"]))
            unmarked.append(f["name"])
            continue
        # the block's FIRST marker must be the same one, so that the third
        # party's "first R<round> in the comment buffer" lands on our marker
        block_marker = None
        for s in f["block"]:
            bm = MARKER.search(s)
            if bm:
                block_marker = bm.group(1)
                break
        if block_marker != m.group(1):
            problems.append(
                "%s:%d -- the counter %r has two different batch markers: the comment "
                "block's first is %r, the javadoc's is %r => a third party that reads "
                "the whole block gets a different answer than one that reads the "
                "javadoc" % (rel, f["line"], f["name"], block_marker, m.group(1)))

    # -- 2) every counter says the truth about being wired ----------------
    #     which collector method increments which counter
    bumps = {}
    for mname, bumped in methods.items():
        for fld in bumped & field_names:
            bumps.setdefault(fld, set()).add(mname)

    called = called_outside(root, rel, set(methods.keys()))

    live = {}
    for f in fields:
        checked += 1
        name = f["name"]
        jd = f["javadoc"] or ""
        own = bumps.get(name, set())
        wired = any(m in called for m in own)
        live[name] = wired
        if wired:
            if NOT_WIRED in jd:
                problems.append(
                    "%s:%d -- the counter %r declares %r, but production code DOES "
                    "increment it (via %s) => the declaration is STALE, and a stale "
                    "declaration is a hole nobody looks at any more"
                    % (rel, f["line"], name, NOT_WIRED, ", ".join(sorted(own))))
        else:
            if NOT_WIRED not in jd:
                problems.append(
                    "%s:%d -- the counter %r is NEVER incremented by production code "
                    "(no call site for %s) => it is published in the snapshot as a "
                    "constant 0, and the description has to say so: add the %r "
                    "declaration to its javadoc"
                    % (rel, f["line"], name,
                       (", ".join(sorted(own)) if own else "any of its methods"),
                       NOT_WIRED))

    # -- 3) a published gauge must not be structurally constant -----------
    #     ★ A RATIO WHOSE COUNTERS NEVER MOVE IS A CONSTANT ★ a gauge
    #     whose numerator or denominator is never incremented by
    #     production code can only ever be 0.0 -- it looks like a
    #     measurement and it is a constant.  Rule 2 does NOT catch this:
    #     a counter is allowed to declare itself dead, and a declared-dead
    #     counter inside a published gauge still leaves the gauge at 0.
    gauges = published_gauges(text)
    if gauges is None:
        problems.append(
            "NOT MEASURED: the snapshot's body could not be located in %s -- the "
            "gauge rule cannot measure, so it cannot pass" % rel)
    else:
        for key, gauge_fields in gauges:
            checked += 1
            dead = [f for f in gauge_fields if f in field_names and not live.get(f, False)]
            unknown = [f for f in gauge_fields if f not in field_names]
            if unknown:
                problems.append(
                    "%s -- the published gauge %r is computed from %s, which is not a "
                    "counter of this collector => the gauge cannot be measured"
                    % (rel, key, ", ".join(unknown)))
            if dead:
                problems.append(
                    "%s -- the published gauge %r is STRUCTURALLY CONSTANT: it is "
                    "computed from %s, and %s %s never incremented by production code "
                    "=> the gauge can only ever be 0.0, and declaring the counter "
                    "dead does not make the gauge move (a constant that looks like "
                    "a measurement is worse than no gauge at all)"
                    % (rel, key, ", ".join(gauge_fields), ", ".join(dead),
                       "is" if len(dead) == 1 else "are"))

    return checked, problems, len(fields)


# ------------------------------------------------------------------- self-check
def self_check():
    """The measuring instrument must be checked before its verdict counts.

    ★ THE HOUSE RULE ★ measure a language's shape with that
    language's own parser, or give your own scanner a self-check.  This
    gate hand-parses Java, so the scanner has to be able to prove it is
    still a scanner.
    """
    problems = []

    # -- the comment block --
    lines = ["// a", "", "/** R77: doc */", "int x;"]
    block = comment_block_above(lines, 3)
    if len(block) != 2:
        problems.append("the comment-block scanner loses the javadoc")
    if javadoc_of(block) != "/** R77: doc */":
        problems.append("the javadoc extractor does not find the javadoc")

    # a code line breaks the block
    lines = ["/** R77: doc */", "int y = 1;", "int x;"]
    if comment_block_above(lines, 2):
        problems.append("the comment-block scanner does not stop at a code line")

    # a blank line does NOT break the block
    lines = ["/** R77: doc */", "", "int x;"]
    if len(comment_block_above(lines, 2)) != 1:
        problems.append("the comment-block scanner breaks on a blank line")

    # a multi-line javadoc is found whole
    lines = ["/**", " * R77: doc", " */", "int x;"]
    jd = javadoc_of(comment_block_above(lines, 3))
    if jd is None or "R77" not in jd:
        problems.append("the javadoc extractor misses a multi-line javadoc")

    # -- the method body --
    src = "public void incX() { x.incrementAndGet(); } public long y() { return 1; }"
    fields, methods = parse_collector(src)
    if methods.get("incX") != {"x"}:
        problems.append("the method parser does not see which counter a method bumps")
    if methods.get("y"):
        problems.append("the method parser thinks a getter bumps a counter")

    # -- the field scanner --
    src = ("private final AtomicLong a = new AtomicLong();\n"
           "private final AtomicLong b = new AtomicLong();\n")
    fields, _m = parse_collector(src)
    if [f["name"] for f in fields] != ["a", "b"]:
        problems.append("the field scanner miscounts the counters")

    # -- the gauge scanner --
    src = ('public Map<String, Object> snapshot() {\n'
           '  m.put("errorRate", ratio(toolErrors.get(), toolCalls.get()));\n'
           '  m.put("cacheHitRate", ratio(cacheHits.get(), cacheHits.get() '
           '+ cacheMisses.get()));\n'
           '  return m;\n'
           '}\n')
    gauges = published_gauges(src)
    if gauges is None:
        problems.append("the gauge scanner cannot find the snapshot body")
    else:
        got = dict(gauges)
        if got.get("errorRate") != ["toolErrors", "toolCalls"]:
            problems.append("the gauge scanner misreads the counters of a gauge")
        if got.get("cacheHitRate") != ["cacheHits", "cacheMisses"]:
            problems.append("the gauge scanner drops a counter from a compound gauge")

    # a gauge whose key is a constant resolves to the constant's value
    src = ('public Map<String, Object> snapshot() {\n'
           '  m.put(SUB_TASK_FAILURE_RATE, ratio(subTaskFailures.get(), '
           'subTasksEnded.get()));\n'
           '  return m;\n'
           '}\n'
           'public static final String SUB_TASK_FAILURE_RATE = "subTaskFailureRate";\n')
    gauges = published_gauges(src)
    if gauges is None or dict(gauges).get("subTaskFailureRate") != ["subTaskFailures", "subTasksEnded"]:
        problems.append("the gauge scanner does not resolve a constant key")

    return problems


# ------------------------------------------------------------------- reverse
# ★ each mutation must turn the gate RED, and be caught by the rule it
#   claims to test (matched by the marker, not "anything red will do") ★
# ★ ONE MUTATION MAY TOUCH SEVERAL FILES ★ a state that only one rule
#   can catch is often a COMBINATION of two states (a counter that is
#   dead AND declares itself dead) -- and that combination is exactly
#   what rule 3 exists for, so the mutation has to build it. ★
REVERSE_MUTATIONS = [
    ("1. a counter loses its batch marker",
     [(COLLECTOR,
       "/** R77: how many turns the engine started. Bumped once per query",
       "/** how many turns the engine started. Bumped once per query")],
     "NO batch marker"),
    ("2. a new counter arrives with no javadoc",
     [(COLLECTOR,
       "    private final AtomicLong turnsStarted   = new AtomicLong();",
       "    private final AtomicLong brandNewCounter = new AtomicLong();\n"
       "    private final AtomicLong turnsStarted   = new AtomicLong();")],
     "NO javadoc of its own"),
    ("3. a live counter declares itself dead",
     [(COLLECTOR,
       "/** R77: how many turns the engine started. Bumped once per query",
       "/** R77: how many turns the engine started. NOT WIRED. Bumped once per query")],
     "STALE"),
    ("4. a counter loses its bumper",
     [(COLLECTOR,
       "    public void incToolCall()      { toolCalls.incrementAndGet(); }",
       "    public void incToolCall()      { }")],
     "NEVER incremented by production code"),
    ("5. the gauge's denominator stops moving",
     [(EXECUTOR,
       "                if (metricsCollector != null) {\n"
       "                    metricsCollector.incCacheMiss();\n"
       "                }",
       "")],
     "STRUCTURALLY CONSTANT"),
    ("6. a dead counter inside a gauge declares itself dead",
     [(EXECUTOR,
       "                if (metricsCollector != null) {\n"
       "                    metricsCollector.incCacheMiss();\n"
       "                }",
       ""),
      (COLLECTOR,
       "    /** R77: how many tool-result cache lookups MISSED.",
       "    /** R77: how many tool-result cache lookups MISSED.\n"
       "     *\n"
       "     *  ★ NOT WIRED ★ declared dead on purpose.")],
     "STRUCTURALLY CONSTANT"),
]


def run_reverse(root: Path):
    print("reverse checks: each mutation must turn the gate RED")
    print()

    missed = []
    with tempfile.TemporaryDirectory(prefix="metrics-batches-rev-") as tmp:
        base = Path(tmp) / "tree"
        for rel, path in main_java_files(root):
            dst = base / rel
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(path, dst)

        for label, edits, expect in REVERSE_MUTATIONS:
            touched = []
            broken = False
            for rel, old, new in edits:
                path = base / rel
                if not path.exists():
                    print("  X SETUP BROKEN: %s does not exist" % rel)
                    broken = True
                    break
                original = path.read_bytes()
                touched.append((path, original))
                text = original.decode("utf-8")
                if old not in text:
                    print("  X SETUP BROKEN: %s -- the mutation anchor is not in %s"
                          % (label, rel))
                    broken = True
                    break
                path.write_bytes(text.replace(old, new, 1).encode("utf-8"))
            if broken:
                missed.append(label)
                for path, original in touched:
                    path.write_bytes(original)
                continue
            try:
                _checked, problems, _n = check(base)
                if not problems:
                    print("  X %-52s -> NOT CAUGHT (the mutation survived)" % label)
                    missed.append(label)
                elif not any(expect in p for p in problems):
                    print("  X %-52s -> caught, but for the WRONG reason (%s) -- "
                          "the mutation was not measured" % (label, problems[0][:90]))
                    missed.append(label)
                else:
                    print("  OK %-52s -> %d problem(s): %s"
                          % (label, len(problems), problems[0][:100]))
            finally:
                for path, original in touched:
                    path.write_bytes(original)
    print()
    if missed:
        print("REVERSE BROKEN: %d mutation(s) survived" % len(missed))
        return 1
    print("OK: every mutation was caught (%d reverse check(s))" % len(REVERSE_MUTATIONS))
    return 0


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=None, help="path to the repository root")
    ap.add_argument("--reverse", action="store_true",
                    help="mutate the collector and assert each rule is caught")
    args = ap.parse_args()
    root = Path(args.root) if args.root else _ROOT

    print("root: %s" % root)
    print()

    # ★ THE INSTRUMENT IS CHECKED FIRST ★ a broken instrument
    # reports a direction of its own choosing, and a reader cannot tell
    # that apart from a product defect.
    instrument = self_check()
    if instrument:
        for p in instrument:
            print("  X the measuring instrument is broken: %s" % p)
        print()
        print("BROKEN: the gate cannot measure, so it cannot pass")
        return 1
    print("=== the instrument agrees with hand-computed values ===")
    print()

    if args.reverse:
        return run_reverse(root)

    checked, problems, counters = check(root)
    for p in problems:
        print("  X " + p)
    print()
    print("checked %d invariant(s) over %d counter(s) in %s"
          % (checked, counters, COLLECTOR))
    if problems:
        print("BROKEN: %d problem(s)" % len(problems))
        return 1
    print("OK: every counter carries a batch marker, and says whether it is wired.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
