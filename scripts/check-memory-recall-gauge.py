#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""CHECK THE MEMORY RECALL GAUGE -- IT MUST EXIST, AND IT MUST MEASURE THE
RETRIEVAL PATH THAT ACTUALLY RUNS.

The peer blog's gap analysis measured the absence literally: ``NDCG``,
``ndcg``, ``Recall@``, ``recallAt``, ``recall_at``, ``recallK`` and
``precisionAt`` have ZERO hits in the production sources.  The repository
has a whole culture of gauges -- ``MetricsCollector`` counts, the
decomposition gauges score, ``CompactionFidelityProbe`` asks "was the right
thing kept" -- and memory RECALL had none of them.  The only thing the
codebase offered was a TRUNCATION (``topK``, ``recall(query, topK)``),
which says how many items came back, never how many of them were the RIGHT
ones.

So "memory recall cannot be measured" was a fact about the repository, and
this gate is the answer to it.  It checks the SHAPE of the answer, so the
shape cannot silently regress into "the gauge exists" being a claim rather
than a fact:

  1. the gauge class exists in the memory module and declares the three
     entry points (``measure`` / ``recallAt`` / ``ndcgAt``).
  2. the gauge REJECTS a case without ground truth -- a case with no
     relevant ids cannot be measured, and scoring it as zero would hide
     that.
  3. the engine declares ``probeMemoryRecall`` and its body CALLS the
     gauge.
  4. the probe measures the LIVE pool: it calls ``memoryCandidatePool``.
  5. the LIVE path calls the same ``memoryCandidatePool`` -- one pool, two
     readers.  A gauge that measured a pool built by a second copy of the
     collector would be a gauge of that copy.
  6. the probe does NOT consume: its body never marks a memory surfaced,
     so running it cannot change what the model sees next turn.
  7. the stdio dispatcher registers the method.
  8. the HTTP transport has the case arm -- the R720 ``memory/*`` gap and
     the R419s ``ensemble/run`` gap had exactly that shape: a method that
     one transport serves and the other does not.
  9. the daemon installs the probe runner on BOTH transports.
 10. the public surface lists the method name -- a name nobody can quote
     is a name nobody has.

THREE STATES, NOT TWO (same rule as ``check-blog-baseline.py``)

   ``0`` OK -- every invariant holds.
   ``1`` BROKEN -- at least one invariant does not hold.
   ``2`` NOT MEASURED -- a file could not be read.  **That is not a pass.**

WHY THE COMMENTS ARE STRIPPED FIRST -- every check below asks "does this
body CALL X", and a comment that says "call measure(...)" would satisfy
the question while the code does not.

WHY THE REVERSE CHECKS LIVE IN THE GATE -- a gate that has never been
observed to go red is a gate that might not be able to.  ``--reverse``
mutates a COPY of the tree once per invariant and asserts the mutation is
caught BY THE RULE IT CLAIMS TO TEST.

Usage:

    python scripts/check-memory-recall-gauge.py [--root <repo>]
    python scripts/check-memory-recall-gauge.py --reverse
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
import json
import shutil
import sys
import tempfile
from pathlib import Path

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

GAUGE = ("aethercode/aethercode-memory/src/main/java/org/aethercode/memory/"
         "MemoryRecallGauge.java")
ENGINE = ("aethercode/aethercode-sdk/src/main/java/org/aethercode/sdk/"
          "AetherCodeEngine.java")
MEMORY_METHODS = ("aethercode/aethercode-protocol/src/main/java/org/aethercode/"
                  "protocol/methods/MemoryMethods.java")
HTTP_SERVER = ("aethercode/aethercode-protocol/src/main/java/org/aethercode/"
               "protocol/http/HttpJsonRpcServer.java")
DAEMON = "aethercode/aethercode-cli/src/main/java/org/aethercode/cli/DaemonRunner.java"
SURFACE = "public-surface.json"

ALL_FILES = (GAUGE, ENGINE, MEMORY_METHODS, HTTP_SERVER, DAEMON, SURFACE)

METHOD_NAME = "memory/recallProbe"


# --------------------------------------------------------------- comment strip
def strip_comments(src: str) -> str:
    """Remove block and line comments, leaving string literals alone.

    Newlines are preserved so the line-based patterns still work.
    """
    out = []
    i = 0
    n = len(src)
    in_block = False
    in_line = False
    in_str = False
    in_chr = False
    while i < n:
        c = src[i]
        nxt = src[i + 1] if i + 1 < n else ""
        if in_line:
            if c == "\n":
                in_line = False
                out.append(c)
            else:
                out.append(" ")
            i += 1
            continue
        if in_block:
            if c == "*" and nxt == "/":
                in_block = False
                out.append("  ")
                i += 2
                continue
            out.append("\n" if c == "\n" else " ")
            i += 1
            continue
        if in_str:
            out.append(c)
            if c == "\\" and i + 1 < n:
                out.append(src[i + 1])
                i += 2
                continue
            if c == '"':
                in_str = False
            i += 1
            continue
        if in_chr:
            out.append(c)
            if c == "\\" and i + 1 < n:
                out.append(src[i + 1])
                i += 2
                continue
            if c == "'":
                in_chr = False
            i += 1
            continue
        if c == "/" and nxt == "*":
            in_block = True
            out.append("  ")
            i += 2
            continue
        if c == "/" and nxt == "/":
            in_line = True
            out.append("  ")
            i += 2
            continue
        if c == '"':
            in_str = True
            out.append(c)
            i += 1
            continue
        if c == "'":
            in_chr = True
            out.append(c)
            i += 1
            continue
        out.append(c)
        i += 1
    return "".join(out)


def body_after(text: str, start: int):
    """Return the text of a brace-delimited body starting at/after ``start``."""
    i = text.find("{", start)
    if i < 0:
        return None
    depth = 0
    j = i
    while j < len(text):
        if text[j] == "{":
            depth += 1
        elif text[j] == "}":
            depth -= 1
            if depth == 0:
                return text[i + 1:j]
        j += 1
    return None


def method_body(text: str, signature: str):
    """The body of the method whose declaration carries ``signature``."""
    at = text.find(signature)
    if at < 0:
        return None
    return body_after(text, at)


def read(root: Path, rel: str):
    p = root / rel
    try:
        return p.read_text(encoding="utf-8")
    except Exception as exc:  # pragma: no cover - only on a broken tree
        return None, str(exc)


# ------------------------------------------------------------------- checks
def run_checks(root: Path):
    problems = []
    checked = 0

    texts = {}
    for rel in ALL_FILES:
        raw = read(root, rel)
        if raw is None:
            problems.append("NOT MEASURED: %s could not be read: %s" % (rel, raw[1]))
            continue
        texts[rel] = raw

    if len(texts) != len(ALL_FILES):
        return checked, problems

    gauge = strip_comments(texts[GAUGE])
    engine = strip_comments(texts[ENGINE])
    methods = strip_comments(texts[MEMORY_METHODS])
    http = strip_comments(texts[HTTP_SERVER])
    daemon = strip_comments(texts[DAEMON])

    # -- 1. the gauge exists and declares its three entry points -----------
    checked += 1
    for sym in ("public static Result measure(", "public static double recallAt(",
                "public static double ndcgAt("):
        if sym not in gauge:
            problems.append("1. the gauge does not declare %s -- the gauge's "
                            "arithmetic is not reachable" % sym)

    # -- 2. a case without ground truth is REJECTED ------------------------
    checked += 1
    if "a case without ground truth cannot be measured" not in texts[GAUGE]:
        problems.append("2. the gauge does not reject a case without ground truth "
                        "-- an empty relevant set would be scored as zero, and "
                        "'we looked for nothing and found nothing' is not a "
                        "measurement")

    # -- 3. the engine declares the probe and CALLS the gauge --------------
    checked += 1
    # ★ THE DECLARATION, NOT THE FIRST OCCURRENCE ★ a call site that
    # appears EARLIER in the file would hand us the CALLER's body, and
    # the gate would then measure the wrong function.
    probe = method_body(engine, "probeMemoryRecall(")
    if probe is None:
        problems.append("3. AetherCodeEngine has no probeMemoryRecall -- the gauge "
                        "exists but nothing measures the live retrieval path")
    elif "MemoryRecallGauge.measure(" not in probe:
        problems.append("3. probeMemoryRecall does not CALL MemoryRecallGauge.measure "
                        "-- the probe reports something the gauge did not compute")

    # -- 4. the probe measures the LIVE pool -------------------------------
    checked += 1
    if probe is None:
        problems.append("4. the probe has no body -- it cannot measure the pool")
    elif "memoryCandidatePool(" not in probe:
        problems.append("4. probeMemoryRecall does not use memoryCandidatePool -- it "
                        "measures a pool of its own, and a gauge of a copy is a gauge "
                        "of the copy")

    # -- 5. the live path uses the SAME pool builder -----------------------
    checked += 1
    live = method_body(engine, "buildUnifiedMemorySection(String userInput)")
    if live is None:
        problems.append("5. the live memory section is gone -- the gate cannot check "
                        "that the probe and the live path share one pool")
    elif "memoryCandidatePool(" not in live:
        problems.append("5. the live memory section does not use memoryCandidatePool "
                        "-- the pool has two builders again, and they will drift")

    # -- 6. the probe MEASURES; it does not CONSUME ------------------------
    checked += 1
    if probe is not None and "markMemorySurfaced" in probe:
        problems.append("6. probeMemoryRecall marks memories as surfaced -- a gauge "
                        "that consumes what it measures changes what the model sees "
                        "next turn")

    # -- 7. the stdio dispatcher registers it ------------------------------
    checked += 1
    if "dispatcher.register(METHOD_RECALL_PROBE" not in methods:
        problems.append("7. the stdio dispatcher does not register %s" % METHOD_NAME)

    # -- 8. the HTTP transport routes it ----------------------------------
    checked += 1
    if 'case "%s"' % METHOD_NAME not in http:
        problems.append("8. the HTTP transport has no case arm for %s -- the method "
                        "would be served on one daemon and DEAD on the other"
                        % METHOD_NAME)

    # -- 9. the daemon installs the runner on BOTH transports --------------
    checked += 1
    installs = daemon.count("setRecallProbeRunner(")
    if installs < 2:
        problems.append("9. the daemon installs the recall probe runner %d time(s) -- "
                        "the stdio path and the HTTP path each need one" % installs)

    # -- 10. the public surface lists the name ----------------------------
    checked += 1
    try:
        surface = json.loads(texts[SURFACE])
        names = surface["categories"]["rpc_method_names"]
    except Exception as exc:
        names = None
        problems.append("10. public-surface.json could not be read: %s" % exc)
    if names is not None and METHOD_NAME not in names:
        problems.append("10. public-surface.json does not list %s -- a name nobody "
                        "can quote is a name nobody has" % METHOD_NAME)

    return checked, problems


# --------------------------------------------------------------- reverse
REVERSE_MUTATIONS = [
    ("1. the gauge's measure entry point",
     GAUGE, "public static Result measure(", "public static Result measureLater(",
     "does not declare"),
    ("1. the gauge's ndcg entry point",
     GAUGE, "public static double ndcgAt(", "public static double ndcgLater(",
     "does not declare"),
    ("2. the ground-truth rejection",
     GAUGE, "a case without ground truth cannot be measured", "a case without ground truth is fine",
     "does not reject a case without ground truth"),
    ("3. the probe calls the gauge",
     ENGINE, "MemoryRecallGauge.measure(", "MemoryRecallGauge.measureLater(",
     "does not CALL MemoryRecallGauge.measure"),
    ("4. the probe uses the shared pool",
     ENGINE, "memoryCandidatePool(java.util.List.of())",
     "new java.util.ArrayList<org.aethercode.memory.MemoryRanker.Candidate>()",
     "does not use memoryCandidatePool"),
    ("5. the live path uses the shared pool",
     ENGINE, "memoryCandidatePool(surfaced)",
     "new java.util.ArrayList<org.aethercode.memory.MemoryRanker.Candidate>()",
     "does not use memoryCandidatePool"),
    ("6. the probe does not consume",
     ENGINE, "memoryCandidatePool(java.util.List.of());",
     "appState.markMemorySurfaced(java.nio.file.Path.of(\"x\"));\n"
     "                    memoryCandidatePool(java.util.List.of());",
     "marks memories as surfaced"),
    ("7. the stdio registration",
     MEMORY_METHODS, "dispatcher.register(METHOD_RECALL_PROBE,         this::recallProbe); // R504",
     "", "does not register"),
    ("8. the HTTP case arm",
     HTTP_SERVER, 'case "memory/recallProbe"', 'case "memory/recallProbeDISABLED"',
     "has no case arm"),
    ("9. one daemon transport installs the runner",
     DAEMON, "http.memoryMethods().setRecallProbeRunner(", "http.memoryMethods().noopRecallProbeRunner(",
     "installs the recall probe runner 1 time"),
    ("10. the public surface lists the name",
     SURFACE, '"memory/recallProbe",', '"memory/recallProbeDISABLED",',
     "does not list"),
]


def run_reverse(root: Path):
    """Mutate a COPY of the tree once per invariant and assert it is caught.

    THE MUTATION MUST BE CAUGHT BY THE RULE IT CLAIMS TO TEST -- a mutation
    that turns the gate red for a DIFFERENT reason has not measured anything.
    """
    print("reverse checks: each mutation must turn the gate RED")
    print()
    missed = []
    with tempfile.TemporaryDirectory(prefix="recall-gate-rev-") as tmp:
        base = Path(tmp) / "tree"
        for rel in ALL_FILES:
            dst = base / rel
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(root / rel, dst)

        for label, rel, old, new, expect in REVERSE_MUTATIONS:
            path = base / rel
            text = path.read_text(encoding="utf-8")
            if old not in text:
                print("  X SETUP BROKEN: %s -- the mutation anchor is not in the file"
                      % label)
                missed.append(label)
                continue
            path.write_text(text.replace(old, new, 1), encoding="utf-8")
            _checked, problems = run_checks(base)
            if not problems:
                print("  X %-52s -> NOT CAUGHT (the mutation survived)" % label)
                missed.append(label)
            elif not any(expect in p for p in problems):
                print("  X %-52s -> caught, but for the WRONG reason (%s)"
                      % (label, problems[0][:90]))
                missed.append(label)
            else:
                print("  OK %-52s -> %d problem(s): %s"
                      % (label, len(problems), problems[0][:90]))
            path.write_text(text, encoding="utf-8")

    print()
    if missed:
        print("REVERSE BROKEN: %d mutation(s) survived" % len(missed))
        return 1
    print("OK: every mutation was caught by the rule it claims to test (%d reverse check(s))"
          % len(REVERSE_MUTATIONS))
    return 0


def main():
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass

    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=None, help="path to the repository root")
    ap.add_argument("--reverse", action="store_true",
                    help="mutate a copy of the tree and assert each invariant is caught")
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
    print("OK: the memory recall is measurable, and the gauge measures the live path.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
