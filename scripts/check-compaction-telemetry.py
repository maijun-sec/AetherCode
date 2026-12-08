#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""★ THE COMPACTION TELEMETRY IS WIRED END TO END ★ (R480)

THE DEFECT THIS GATE WAS WRITTEN FOR
====================================

The engine compacts on its own initiative -- the pre-flight run at the
start of every turn -- and announced NOTHING.  The compact history
therefore only ever held the compactions somebody ASKED for over RPC, and
the client read a `lastEvent.ts` the daemon never sent.  ⇒ the panel's
"last compaction" was empty forever, and the history showed the rare case
and hid the common one.

⇒ This gate measures the WIRING, not the feature:

  1. the engine has a compaction-event hook, and the compaction path
     publishes through it;
  2. the outcome says whether an attempt actually reached the compactor
     (so the history is not flooded with per-turn skips);
  3. a failure has its own reason, distinct from "the compactor declined"
     (a failure that reads as a decline never trips the breaker);
  4. the daemon wires the hook to the compact history -- on BOTH
     transports;
  5. the event carries its own timestamp (WHEN), and the duration slot
     carries HOW LONG;
  6. the RPC layer does not keep a SECOND tally of an attempt the engine
     already published;
  7. the HTTP path registers `compact/*` OUTSIDE the memory install's try
     block (a capability must not die with an unrelated feature);
  8. the gate sees something (no vacuous truth).

★ WHY THE SOURCE ★ the Java module tests are not in the gate manifest, so
an invariant only they know about is an invariant the fast gates cannot
see.  ★ AND WHY THE COMMENTS ARE STRIPPED ★ a comment that says "the engine
publishes" is not evidence that the engine publishes -- so the gate reads
the CODE, and the words stay the human's.

THREE STATES, NOT TWO (house rule)
  ``0`` OK            -- every invariant holds.
  ``1`` BROKEN        -- an invariant does not hold.
  ``2`` NOT MEASURED  -- the sources could not be read.  **That is not a
                        pass.**

Usage:
    python -B scripts/check-compaction-telemetry.py [--root <repo>]
    python -B scripts/check-compaction-telemetry.py --reverse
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

try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
except Exception:
    pass

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

CORE = "aethercode/aethercode-core/src/main/java/org/aethercode/core/"
SDK = "aethercode/aethercode-sdk/src/main/java/org/aethercode/sdk/"
PROTO = "aethercode/aethercode-protocol/src/main/java/org/aethercode/protocol/methods/"
CLI = "aethercode/aethercode-cli/src/main/java/org/aethercode/cli/"

ENGINE_REL = CORE + "engine/QueryEngine.java"
OUTCOME_REL = CORE + "compact/CompactOutcome.java"
SDK_REL = SDK + "AetherCodeEngine.java"
METHODS_REL = PROTO + "CompactMethods.java"
RUNNER_REL = CLI + "DaemonRunner.java"

SOURCES = (ENGINE_REL, OUTCOME_REL, SDK_REL, METHODS_REL, RUNNER_REL)

# ★ THE TWO CONSTRUCTIONS THE PUBLISH CHECK COMPARES ★
PUBLISH_RE = re.compile(r"publishCompaction\(\s*([A-Za-z_][A-Za-z0-9_]*)\s*\)")
RETURN_RE = re.compile(r"return\s+([A-Za-z_][A-Za-z0-9_]*)\s*;")


# ------------------------------------------------------------------ reading
def strip_java_comments(src):
    """The CODE, without the comments.  String and char literals survive.

    ★ WHY ★ a javadoc that says "the engine publishes the outcome" is not
    evidence that it does -- and a gate that reads prose is a gate that a
    comment can turn green.
    """
    out = []
    i = 0
    n = len(src)
    while i < n:
        c = src[i]
        # a text block
        if src.startswith('"""', i):
            j = src.find('"""', i + 3)
            j = n if j < 0 else j + 3
            out.append(src[i:j])
            i = j
            continue
        if c == '"' or c == "'":
            q = c
            out.append(c)
            i += 1
            while i < n:
                if src[i] == "\\":
                    out.append(src[i])
                    i += 1
                    if i < n:
                        out.append(src[i])
                        i += 1
                    continue
                out.append(src[i])
                if src[i] == q:
                    i += 1
                    break
                i += 1
            continue
        if c == "/" and i + 1 < n and src[i + 1] == "/":
            while i < n and src[i] != "\n":
                i += 1
            continue
        if c == "/" and i + 1 < n and src[i + 1] == "*":
            i += 2
            while i + 1 < n and not (src[i] == "*" and src[i + 1] == "/"):
                i += 1
            i += 2
            continue
        out.append(c)
        i += 1
    return "".join(out)


def method_body(text, signature):
    """The body of a method, located by its DECLARATION (a call site would
    find the wrong method)."""
    i = text.find(signature)
    if i < 0:
        return ""
    j = text.find("{", i)
    if j < 0:
        return ""
    depth = 0
    k = j
    while k < len(text):
        if text[k] == "{":
            depth += 1
        elif text[k] == "}":
            depth -= 1
            if depth == 0:
                break
        k += 1
    return text[j:k + 1]


def read_sources(root):
    """{relative posix path: code-without-comments}, or None when a file is
    missing."""
    out = {}
    for rel in SOURCES:
        p = root / rel
        if not p.is_file():
            return None
        try:
            out[rel] = strip_java_comments(p.read_text(encoding="utf-8"))
        except OSError:
            return None
    return out


# ------------------------------------------------------------------ checks
def run_checks(root):
    problems = []
    checked = 0

    src = read_sources(root)
    if src is None:
        return 0, ["NOT MEASURED: cannot read the compaction telemetry's sources"]

    engine = src[ENGINE_REL]
    outcome = src[OUTCOME_REL]
    sdk = src[SDK_REL]
    methods = src[METHODS_REL]
    runner = src[RUNNER_REL]

    # ---- I1: the engine has a compaction-event hook --------------------
    checked += 1
    if "setOnCompaction" not in engine:
        problems.append(
            "the engine has no compaction-event hook (setOnCompaction) -- the "
            "automatic pre-flight compaction would again announce nothing")
    if "onCompaction.accept(" not in engine:
        problems.append(
            "the engine never accepts a compaction event (onCompaction.accept) "
            "-- the hook exists but nothing is published through it")
    if "setOnCompaction" not in sdk:
        problems.append(
            "the SDK engine does not expose the hook (setOnCompaction) -- the "
            "daemon cannot reach the engine's compaction events")

    # ---- I2: the compaction path PUBLISHES ----------------------------
    checked += 1
    compact_now = method_body(engine, "public org.aethercode.core.compact.CompactOutcome compactNow(")
    if not compact_now:
        problems.append("the engine's compactNow could not be located")
    else:
        # ★ THE OUTCOME THAT IS RETURNED MUST BE THE ONE THAT IS PUBLISHED ★
        # a coarser check ("compactNow mentions publishCompaction") is NOT
        # enough: the failure path publishes too, so removing the publish
        # of the SUCCESSFUL outcome would survive it.  ⇒ compare the
        # identifier the method returns with the identifiers it publishes.
        published = set(PUBLISH_RE.findall(compact_now))
        returned = RETURN_RE.findall(compact_now)
        if not returned:
            problems.append("the engine's compactNow returns nothing")
        elif returned[-1] not in published:
            problems.append(
                "the engine's compactNow returns %r without publishing it -- "
                "the automatic compaction stays invisible to the history"
                % returned[-1])
    publish = method_body(engine, "private void publishCompaction(")
    if not publish:
        problems.append("the engine's publishCompaction could not be located")
    elif "onCompaction.accept(" not in publish:
        problems.append(
            "publishCompaction does not hand the outcome to the subscriber")

    # ---- I3: the outcome says whether an attempt TRIED -----------------
    checked += 1
    if "attempted()" not in outcome:
        problems.append(
            "CompactOutcome has no attempted() -- the history cannot tell "
            "'the engine tried' from 'the engine never got there', so every "
            "turn's skip would be published")
    else:
        attempted = method_body(outcome, "public boolean attempted()")
        for reason in ("REASON_OK", "REASON_DECLINED", "REASON_FAILED"):
            if reason not in attempted:
                problems.append(
                    "CompactOutcome.attempted() does not mention %s -- the "
                    "attempt taxonomy is incomplete" % reason)

    # ---- I4: a failure is not a decline --------------------------------
    checked += 1
    if "REASON_FAILED" not in outcome:
        problems.append(
            "CompactOutcome has no REASON_FAILED -- a failure and a decline "
            "read the same, so the circuit breaker never trips")
    run_body = method_body(methods, "public Map<String, Object> run(")
    if not run_body:
        problems.append("CompactMethods.run could not be located")
    else:
        if "REASON_FAILED" not in run_body:
            problems.append(
                "CompactMethods.run does not read REASON_FAILED -- a failed "
                "compaction is reported as a plain skip")
        if "reportCompactFailure(" not in run_body:
            problems.append(
                "CompactMethods.run does not count a failure -- the circuit "
                "breaker never trips on a real failure")

    # ---- I5: the event carries its own timestamp -----------------------
    checked += 1
    to_map = method_body(methods, "private static Map<String, Object> eventToMap(")
    if not to_map:
        problems.append("CompactMethods.eventToMap could not be located")
    elif '"ts"' not in to_map:
        problems.append(
            "the compact event does not carry a 'ts' -- the client reads "
            "lastEvent.ts, so the panel's 'last compaction' stays empty")

    # ---- I6: the RPC layer keeps no SECOND tally -----------------------
    checked += 1
    if not run_body:
        pass
    elif "attempted()" not in run_body:
        problems.append(
            "CompactMethods.run does not ask whether the engine already "
            "published the outcome -- the same compaction is recorded twice")
    elif "recordEvent(" not in run_body:
        problems.append(
            "CompactMethods.run records nothing at all -- a refusal the engine "
            "never saw would vanish")

    # ---- I7: the daemon wires the hook on BOTH transports --------------
    checked += 1
    wires = runner.count("setOnCompaction(")
    if wires < 2:
        problems.append(
            "the daemon wires the compaction hook %d time(s) -- the stdio and "
            "the HTTP transport each need it (one of them is the path the "
            "desktop and the TUI actually talk to)" % wires)
    if runner.count("recordEngineOutcome(") < 2:
        problems.append(
            "the daemon hands the engine's outcomes to the compact history "
            "%d time(s) -- once per transport"
            % runner.count("recordEngineOutcome("))

    # ---- I8: the HTTP registration is OUTSIDE the memory try/catch ------
    checked += 1
    register_at = runner.find("http.setCompactMethods(")
    memory_at = runner.find("org.aethercode.memory.LayeredMemoryStore httpMemoryStore")
    if register_at < 0:
        problems.append(
            "the HTTP path never registers compact/* -- the desktop and the "
            "TUI would get -32601 for the whole namespace")
    elif memory_at >= 0 and register_at > memory_at:
        problems.append(
            "the HTTP path registers compact/* INSIDE the memory install's "
            "try block -- a failing memory install would take the whole "
            "compact/* namespace down with it")

    # ---- I9: the gate sees something -----------------------------------
    checked += 1
    for rel, code in src.items():
        if len(code.strip()) < 200:
            problems.append("%s looks empty -- the search scope is wrong" % rel)

    return checked, problems


# ------------------------------------------------------------------ reverse
REVERSE_MUTATIONS = [
    ("1. the engine stops publishing its outcome",
     ENGINE_REL,
     "        publishCompaction(outcome);\n        return outcome;",
     "        return outcome;"),
    ("2. the engine's hook is never handed the outcome",
     ENGINE_REL,
     "            onCompaction.accept(outcome);",
     "            // the subscriber is never told"),
    ("3. the daemon stops wiring the hook (stdio)",
     RUNNER_REL,
     "            sdkCompact.setOnCompaction(outcome ->\n"
     "                    compactRpcs.recordEngineOutcome(sdkCompact.sessionId(), outcome));",
     "            // the stdio transport no longer wires the hook"),
    ("4. the daemon stops wiring the hook (http)",
     RUNNER_REL,
     "                sdkHttpCompact.setOnCompaction(outcome ->\n"
     "                        httpCompactRpcs.recordEngineOutcome(\n"
     "                                sdkHttpCompact.sessionId(), outcome));",
     "                // the http transport no longer wires the hook"),
    ("5. the event stops carrying its timestamp",
     METHODS_REL,
     '        r.put("ts",           ev.ts());',
     '        // no ts on the wire'),
    ("6. the RPC layer records the engine's event again",
     METHODS_REL,
     "        if (!outcome.attempted()) {",
     "        if (true) {"),
    ("7. the HTTP registration moves back inside the memory try",
     RUNNER_REL,
     "        http.setCompactMethods(httpCompactRpcs);\n        try {",
     "        try {"),
    ("8. the failure loses its own reason (MUST STAY GREEN)",
     OUTCOME_REL,
     '    public static final String REASON_FAILED = "compaction_failed";',
     '    public static final String REASON_FAILED = "compaction-failed";'),
]


def run_reverse(root):
    print("reverse checks: each mutation must turn the gate RED, except the "
          "one marked MUST STAY GREEN")
    print()
    missed = []
    with tempfile.TemporaryDirectory(prefix="compaction-telemetry-rev-") as tmp:
        base = Path(tmp) / "tree"
        for rel in SOURCES:
            src = root / rel
            dst = base / rel
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(src, dst)

        for label, rel, old, new in REVERSE_MUTATIONS:
            path = base / rel
            text = path.read_text(encoding="utf-8")
            if old not in text:
                print("  X SETUP BROKEN: %s -- the mutation anchor is not in "
                      "the file" % label)
                missed.append(label)
                continue
            path.write_text(text.replace(old, new, 1), encoding="utf-8")
            _checked, problems = run_checks(base)
            must_stay_green = "MUST STAY GREEN" in label
            if must_stay_green:
                if problems:
                    print("  X %-52s -> turned RED (it must stay GREEN): %s"
                          % (label, problems[0][:90]))
                    missed.append(label)
                else:
                    print("  OK %-52s -> stayed GREEN (as it must)" % label)
            elif problems:
                print("  OK %-52s -> %d problem(s): %s"
                      % (label, len(problems), problems[0][:90]))
            else:
                print("  X %-52s -> NOT CAUGHT (the mutation survived)" % label)
                missed.append(label)
            path.write_text(text, encoding="utf-8")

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
                    help="mutate a copy of the tree and assert each invariant "
                         "is caught")
    args = ap.parse_args()
    root = Path(args.root) if args.root else _DEFAULT_ROOT

    if args.reverse:
        return run_reverse(root)

    print("root: %s" % root)
    print()
    checked, problems = run_checks(root)
    if checked == 0:
        for p in problems:
            print("  X " + p)
        return 2
    for p in problems:
        print("  X " + p)
    print()
    print("checked %d invariant(s)" % checked)
    if problems:
        print("BROKEN: %d problem(s)" % len(problems))
        return 1
    print("OK: the engine publishes its compactions, the daemon wires them to "
          "one history on both transports, and the event carries a timestamp.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
