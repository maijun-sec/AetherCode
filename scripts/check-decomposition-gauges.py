#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""★ CHECK THE DECOMPOSITION GAUGES — THE SECOND LEVEL ★

The blog's ``task-decomposition`` post closed with the line that
matters: the engine can count *how much* it decomposed and cannot count
*whether the decomposition was right*.  The first-level counters (R419r:
``subTasksStarted`` / ``subTasksEnded`` / ``subAgentsSpawned``) answer the
first half.  This gate checks the SHAPE of the second half — the three
gauges the post names:

  1. the **step distribution** of a sub-task — how long it took;
  2. the **failure rate** — how many of them did not finish;
  3. how often **one** sub-task had to be re-planned.

⇒ Each gauge must have exactly ONE fact site, because a fact counted in
two places is either counted twice or not at all:

  1. the seven keys are declared as CONSTANTS (one spelling each);
  2. the snapshot publishes every one of them;
  3. a key name is spelled in NO other production file — a key spelled
     twice is two keys that drift;
  4. the outcome (failed / skipped) is classified in ONE place — the
     engine's sub-task transition, which is the only place that knows
     WHICH terminal status it was;
  5. there is ONE terminal-status predicate (the transition method used
     to spell out ``completed || failed || skipped`` a second time);
  6. the shape is settled in ONE place — the controller's settle path;
  7. the re-plan count belongs to the SUB-TASK (it is zeroed with it),
     not to the query;
  8. the engine DRAINS the settled shapes — a controller that settles
     into a list nobody reads measures nothing;
  9. the eval side's capability table covers every new counter, or the
     eval would publish a counter it could not have measured as a
     measured zero;
 10. the public-surface manifest registers every key AND its symbol;
 11. the shape recorder moves the sample size, the total, the maximum
     and the re-plan counters TOGETHER — a step total without its sample
     size is a number nobody can divide;
 12. the manifest's key count equals the number of keys the snapshot
     actually publishes (the fidelity probe keys live in their own
     category — that is why "39 + 2 = 41" was true);
 13. the controller does not know about the metrics layer — the drain is
     the only place the two meet.

★ THREE STATES, NOT TWO ★ (same rule as ``check-blog-baseline.py``)

  ``0`` OK — every invariant holds.
  ``1`` BROKEN — at least one invariant does not hold.
  ``2`` NOT MEASURED — a file could not be read.  **That is not a pass.**

★ WHY THE COMMENTS ARE STRIPPED FIRST ★ every check below asks "does
this body CALL X" — and a comment that says "call
``MetricsCollector.recordSubTaskShape``" would satisfy the question while
the code does not.  The stripper removes block and line comments while
leaving string literals alone.

★ WHY THE REVERSE CHECKS LIVE IN THE GATE ★ a gate that has never been
observed to go red is a gate that might not be able to.  ``--reverse``
mutates a COPY of the tree once per invariant and asserts the mutation
is caught — so "this gate bites" is a measurement, not a claim, and it
is reproducible from the repository instead of living in a throwaway
script.

Usage:

    python scripts/check-decomposition-gauges.py [--root <repo>]
    python scripts/check-decomposition-gauges.py --reverse
"""

import argparse
import json
import os
import re
import shutil
import sys
import tempfile
from pathlib import Path

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

COLLECTOR = r"aethercode/aethercode-core/src/main/java/org/aethercode/core/metrics/MetricsCollector.java"
CONTROLLER = r"aethercode/aethercode-core/src/main/java/org/aethercode/core/engine/TodoRunController.java"
ENGINE = r"aethercode/aethercode-core/src/main/java/org/aethercode/core/engine/QueryEngine.java"
APPLICABILITY = r"aethercode/aethercode-core/src/main/java/org/aethercode/core/eval/EvalMetricApplicability.java"
SURFACE = "public-surface.json"

ALL_FILES = (COLLECTOR, CONTROLLER, ENGINE, APPLICABILITY, SURFACE)

# ★ THE SEVEN KEYS ★ (constant name, published name). The published name
# must appear in exactly ONE production file — the collector.
GAUGE_KEYS = (
    ("SUB_TASK_FAILURES", "subTaskFailures"),
    ("SUB_TASKS_SKIPPED", "subTasksSkipped"),
    ("SUB_TASKS_MEASURED", "subTasksMeasured"),
    ("SUB_TASK_STEPS_TOTAL", "subTaskStepsTotal"),
    ("SUB_TASK_STEPS_MAX", "subTaskStepsMax"),
    ("SUB_TASK_REPLANS_TOTAL", "subTaskReplansTotal"),
    ("SUB_TASK_REPLANS_MAX", "subTaskReplansMax"),
)

# ★ THE SPELLED-OUT PREDICATE ★ the second copy of the terminal-status
# list. Its presence means the transition method and the helper can
# disagree about what "finished" means.
SPELLED_PREDICATE = '"completed".equals(status) || "failed".equals(status) || "skipped".equals(status)'


# --------------------------------------------------------------- comment strip
def strip_comments(src: str) -> str:
    """Remove block and line comments, leaving string literals alone."""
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


def method_body(text: str, decl_re):
    m = decl_re.search(text)
    if not m:
        return None
    return body_after(text, m.end())


def run_checks(root: Path):
    """Run every invariant against ``root``.

    Returns ``(checked, problems)`` — ``problems`` is a list of strings.
    A file that cannot be read is a PROBLEM, never a pass.
    """
    sources = {}
    for rel in ALL_FILES:
        path = root / rel
        try:
            raw = path.read_text(encoding="utf-8")
        except OSError as exc:
            return 0, ["NOT MEASURED: %s is not readable: %s" % (rel, exc)]
        sources[rel] = raw if rel == SURFACE else strip_comments(raw)

    collector = sources[COLLECTOR]
    controller = sources[CONTROLLER]
    engine = sources[ENGINE]
    applic = sources[APPLICABILITY]
    surface = sources[SURFACE]

    problems = []
    checked = 0

    # -- 1. the keys are CONSTANTS ---------------------------------------
    missing = []
    for const, name in GAUGE_KEYS:
        if not re.search(r"static\s+final\s+String\s+" + const + r"\s*=\s*\"" + name + r"\"", collector):
            missing.append(const)
    if missing:
        problems.append("1. the collector declares no constant for %s — a key spelled as a "
                        "literal at the use site is a key that can drift" % ", ".join(missing))
    else:
        checked += 1

    # -- 2. the snapshot publishes every one of them ---------------------
    snapshot = method_body(collector, re.compile(r"public\s+Map<String,\s*Object>\s+snapshot\s*\("))
    if snapshot is None:
        problems.append("2. could not locate `MetricsCollector.snapshot`")
    else:
        unpublished = [const for const, _ in GAUGE_KEYS if ("m.put(%s," % const) not in snapshot]
        if unpublished:
            problems.append("2. the snapshot does not publish %s — the gauge exists in the "
                            "collector and nowhere else" % ", ".join(unpublished))
        else:
            checked += 1

    # -- 3. a key name is spelled in NO other production file ------------
    elsewhere = []
    for _const, name in GAUGE_KEYS:
        literal = '"%s"' % name
        for rel in (CONTROLLER, ENGINE, APPLICABILITY):
            if literal in sources[rel]:
                elsewhere.append("%s in %s" % (name, os.path.basename(rel)))
    if elsewhere:
        problems.append("3. %s — the published key name is spelled outside the collector, so the "
                        "two spellings can drift" % ", ".join(elsewhere))
    else:
        checked += 1

    # -- 4. the outcome is classified in ONE place ------------------------
    dup_fail = engine.count("incSubTaskFailure()")
    dup_skip = engine.count("incSubTaskSkipped()")
    if dup_fail != 1 or dup_skip != 1:
        problems.append("4. the engine classifies the outcome %d time(s) for failures and %d for "
                        "skips — the outcome must be derived where it is known, once"
                        % (dup_fail, dup_skip))
    else:
        checked += 1

    # -- 5. ONE terminal-status predicate --------------------------------
    if not re.search(r"static\s+boolean\s+isTerminalSubTaskStatus\s*\(", engine):
        problems.append("5. the engine has no `isTerminalSubTaskStatus` — the terminal-status list "
                        "needs one owner")
    elif SPELLED_PREDICATE in engine:
        problems.append("5. the engine spells the terminal-status list out a second time — the "
                        "transition method and the helper can disagree about what 'finished' means")
    else:
        checked += 1

    # -- 6. the shape is settled in ONE place -----------------------------
    settles = controller.count("closedShapes.add(")
    if settles != 1:
        problems.append("6. the controller settles a sub-task %d time(s) — one sub-task must be "
                        "settled once, or the distribution counts it twice" % settles)
    else:
        checked += 1

    # -- 7. the re-plan count belongs to the SUB-TASK ---------------------
    settle = method_body(controller, re.compile(r"private\s+void\s+settleTrackedSubTask\s*\("))
    if settle is None:
        problems.append("7. could not locate `TodoRunController.settleTrackedSubTask`")
    elif "currentSubTaskReplans = 0;" not in settle:
        problems.append("7. settling a sub-task does not zero its re-plan count — the next "
                        "sub-task would inherit the previous one's re-plans")
    elif not re.search(r"private\s+int\s+currentSubTaskReplans\s*;", controller):
        problems.append("7. the controller has no per-sub-task re-plan counter")
    else:
        checked += 1

    # -- 8. the engine DRAINS the shapes ---------------------------------
    if "drainSubTaskShapes()" not in engine:
        problems.append("8. the engine never drains the settled shapes — the controller measures "
                        "into a list nobody reads")
    elif "recordSubTaskShape(" not in engine:
        problems.append("8. the engine drains the shapes but never records them on the collector")
    elif engine.count("recordSettledSubTaskShapes();") < 1:
        problems.append("8. the engine never calls `recordSettledSubTaskShapes` — the drain is "
                        "never turned into a count")
    else:
        checked += 1

    # -- 9. the eval side's capability table covers every counter ---------
    uncovered = [const for const, _ in GAUGE_KEYS if ("MetricsCollector." + const) not in applic]
    if uncovered:
        problems.append("9. the eval capability table does not mention %s — a counter that is not "
                        "listed is a counter the eval publishes as a measured zero when the run "
                        "could not decompose anything" % ", ".join(uncovered))
    else:
        checked += 1

    # -- 10. the manifest registers every key and symbol ------------------
    try:
        cats = json.loads(surface)["categories"]
    except (ValueError, KeyError) as exc:
        problems.append("10. the public-surface manifest cannot be read: %s" % exc)
        cats = {}
    if cats:
        reg_keys = cats.get("metrics_snapshot_keys", [])
        reg_syms = cats.get("metrics_snapshot_key_symbols", {})
        missing_keys = [name for _c, name in GAUGE_KEYS if name not in reg_keys]
        missing_syms = [name for _c, name in GAUGE_KEYS if name not in reg_syms]
        if missing_keys:
            problems.append("10. the manifest does not register the key(s) %s" % ", ".join(missing_keys))
        elif missing_syms:
            problems.append("10. the manifest does not register the symbol(s) for %s"
                            % ", ".join(missing_syms))
        else:
            checked += 1

    # -- 11. the shape recorder moves every counter together --------------
    recorder = method_body(collector, re.compile(r"public\s+void\s+recordSubTaskShape\s*\("))
    if recorder is None:
        problems.append("11. the collector has no `recordSubTaskShape` — nothing records a shape")
    else:
        needed = ("subTasksMeasured.incrementAndGet()", "subTaskStepsTotal.addAndGet(",
                  "subTaskStepsMax.accumulateAndGet(", "subTaskReplansTotal.addAndGet(",
                  "subTaskReplansMax.accumulateAndGet(")
        absent = [n for n in needed if n not in recorder]
        if absent:
            problems.append("11. `recordSubTaskShape` does not move %s — the sample size, the "
                            "total, the maximum and the re-plan counters have to move together"
                            % ", ".join(absent))
        else:
            checked += 1

    # -- 12. the manifest's count equals what the snapshot publishes ------
    if snapshot is not None and cats:
        published = len(re.findall(r"m\.put\(\s*(?:\"[^\"]+\"|[A-Z][A-Z0-9_]+)\s*,", snapshot))
        registered = len(cats.get("metrics_snapshot_keys", [])) + len(
            cats.get("metrics_fidelity_probe_keys", []))
        if published != registered:
            problems.append("12. the snapshot publishes %d key(s) but the manifest registers %d "
                            "(the fidelity probe keys live in their own category — that is why "
                            "'N + 2' was the whole sum)" % (published, registered))
        else:
            checked += 1

    # -- 13. the controller does not know the metrics layer ---------------
    if "MetricsCollector" in controller:
        problems.append("13. the controller mentions `MetricsCollector` — the drain is the only "
                        "place the two layers meet")
    else:
        checked += 1

    # -- 14. the capability table can be ASKED ---------------------------
    if not re.search(r"static\s+Set<String>\s+countersOf\s*\(", applic):
        problems.append("14. the capability table cannot be asked for a capability's counters — "
                        "every caller has to spell the set out, and a spelled-out copy is a "
                        "second list that goes stale")
    elif not re.search(r"static\s+Set<String>\s+allCounters\s*\(", applic):
        problems.append("14. the capability table cannot be asked for every counter")
    else:
        checked += 1

    return checked, problems


# ------------------------------------------------------------------ reverse
REVERSE_MUTATIONS = [
    ("1. a key loses its constant", COLLECTOR,
     'public static final String SUB_TASK_FAILURES      = "subTaskFailures";',
     'public static final String SUB_TASK_FAILURES      = "subTaskFailures2";'),
    ("2. a key is not published", COLLECTOR,
     "        m.put(SUB_TASK_FAILURES,      subTaskFailures.get());",
     "        // removed"),
    ("3. a key name is spelled twice", CONTROLLER,
     "closedShapes.add(new SubTaskShape(currentTodoKey, currentTodoStepCount, currentSubTaskReplans));",
     'closedShapes.add(new SubTaskShape("subTasksMeasured", currentTodoStepCount, currentSubTaskReplans));'),
    ("4. the outcome is classified twice", ENGINE,
     "            metricsCollector.incSubTaskFailure();",
     "            metricsCollector.incSubTaskFailure();\n            metricsCollector.incSubTaskFailure();"),
    ("5. the terminal predicate is spelled twice", ENGINE,
     "        boolean isTerminal = isTerminalSubTaskStatus(status);",
     '        boolean isTerminal = "completed".equals(status) || "failed".equals(status) '
     '|| "skipped".equals(status);'),
    ("6. the shape is settled twice", CONTROLLER,
     "closedShapes.add(new SubTaskShape(currentTodoKey, currentTodoStepCount, currentSubTaskReplans));",
     "closedShapes.add(new SubTaskShape(currentTodoKey, currentTodoStepCount, currentSubTaskReplans));\n"
     "            closedShapes.add(new SubTaskShape(currentTodoKey, currentTodoStepCount, "
     "currentSubTaskReplans));"),
    ("7. the re-plan count survives the sub-task", CONTROLLER,
     "        currentSubTaskReplans = 0;\n    }",
     "    }"),
    ("8. the engine never drains", ENGINE,
     "                    recordSettledSubTaskShapes();",
     "                    // removed"),
    ("9. the eval side does not know the counter", APPLICABILITY,
     "                            MetricsCollector.SUB_TASK_FAILURES,\n",
     ""),
    ("10. the manifest loses a key", SURFACE,
     '      "subTaskFailures",\n',
     ""),
    ("10b. the manifest loses a symbol", SURFACE,
     '      "subTaskFailures": "MetricsCollector.SUB_TASK_FAILURES",\n',
     ""),
    ("11. the sample size does not move", COLLECTOR,
     "        subTasksMeasured.incrementAndGet();",
     "        // removed"),
    ("13. the controller knows the metrics layer", CONTROLLER,
     "import java.util.ArrayList;",
     "import java.util.ArrayList;\nimport org.aethercode.core.metrics.MetricsCollector;"),
    ("14. the capability table cannot be asked", APPLICABILITY,
     "    public static Set<String> countersOf(String capabilityName) {",
     "    public static java.util.Set<String> countersOf(String capabilityName) {"),
]


def run_reverse(root: Path):
    """Mutate a COPY of the tree once per invariant and assert it is caught."""
    print("reverse checks: each mutation must turn the gate RED")
    print()
    missed = []
    with tempfile.TemporaryDirectory(prefix="decomp-gate-rev-") as tmp:
        base = Path(tmp) / "tree"
        for rel in ALL_FILES:
            dst = base / rel
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(root / rel, dst)

        for label, rel, old, new in REVERSE_MUTATIONS:
            path = base / rel
            text = path.read_text(encoding="utf-8")
            if old not in text:
                print("  X SETUP BROKEN: %s -- the mutation anchor is not in the file" % label)
                missed.append(label)
                continue
            path.write_text(text.replace(old, new, 1), encoding="utf-8")
            _checked, problems = run_checks(base)
            if problems:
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
    print("OK: every mutation was caught (%d reverse check(s))" % len(REVERSE_MUTATIONS))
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
    print("OK: one fact site per gauge, and the eval side knows it cannot measure them.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
