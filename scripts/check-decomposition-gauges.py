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
 12. the number of key sites the snapshot publishes equals the size of
     the manifest's published-key categories (the compression-policy
     gauges live in their own categories, so the published set is a
     UNION of categories, never a sum of them);
 13. the controller does not know about the metrics layer — the drain is
     the only place the two meet.

★ R420u (B28): THE GAUGES HAVE TO BE VISIBLE ★

The post's §4.10 item 1 has a second half: the numbers were
"measurable but not visible" — the desktop's token panel and the TUI's
status line drew the token batch and NOT ONE of the decomposition
counters, so "how many sub-agents did we spawn" could only be read out
of the raw ``getMetrics`` return.

 14. the daemon publishes the two DERIVED gauges (the failure rate and
     the average steps) — and computes them with the SAME ``ratio``
     helper the other two rates use;
 15. the RENDERERS DO NOT DIVIDE — a panel that divided two counters on
     its own could disagree with the TUI about the same run;
 16. the manifest registers the derived keys AND their symbols;
 17. the desktop's TS type declares every decomposition key the daemon
     publishes — a type that drifts from the wire is a type that lies;
 18. the TUI spells the wire keys in ONE place (the leaf module) — two
     renderers, one spelling;
 19. BOTH renderers draw the gauges (the desktop panel, the Ink status
     bar, the line-mode status line);
 20. "not measured" is not "zero" — a ratio whose denominator is 0 is
     reported as a dash, not as a confident 0%.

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
import importlib.util
import json
import os
import re
import shutil
import sys
import tempfile
from pathlib import Path

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

# ★ THE SHARED SOURCE OF TRUTH ★ "which manifest categories carry the
#   keys the metrics snapshot publishes" is owned by the sibling gate
#   that checks the relation between those categories.  Spelling the
#   list here would be a SECOND COPY of a moving fact -- and that is
#   exactly how this gate went red in R469: the list it carried did not
#   know about the category that round opened.
#   ⇒ load it instead of copying it (same pattern as
#   `check-blog-gap-labels.py`).
_HERE = Path(__file__).resolve().parent
PUBLISHED_KEY_CATEGORIES = None
PUBLISHED_KEY_CATEGORIES_ERROR = None
try:
    _spec = importlib.util.spec_from_file_location(
        "check_public_surface_metrics_keys",
        _HERE / "check-public-surface-metrics-keys.py")
    _pkm_mod = importlib.util.module_from_spec(_spec)
    _spec.loader.exec_module(_pkm_mod)
    PUBLISHED_KEY_CATEGORIES = _pkm_mod.PUBLISHED_KEY_CATEGORIES
except Exception as exc:  # pragma: no cover -- a missing sibling is NOT MEASURED
    PUBLISHED_KEY_CATEGORIES_ERROR = str(exc)

COLLECTOR = r"aethercode/aethercode-core/src/main/java/org/aethercode/core/metrics/MetricsCollector.java"
CONTROLLER = r"aethercode/aethercode-core/src/main/java/org/aethercode/core/engine/TodoRunController.java"
ENGINE = r"aethercode/aethercode-core/src/main/java/org/aethercode/core/engine/QueryEngine.java"
APPLICABILITY = r"aethercode/aethercode-core/src/main/java/org/aethercode/core/eval/EvalMetricApplicability.java"
SURFACE = "public-surface.json"

# ★ R420u: THE RENDERERS ★ the second half of the blog's complaint is
# that the gauges were measurable but not VISIBLE, so the files that
# draw them are part of what this gate measures.
DESKTOP_TYPES = "aethercode-desktop/src/lib/methods.ts"
DESKTOP_PANEL = "aethercode-desktop/src/components/TokenUsage.tsx"
TUI_LEAF = "aethercode-tui/src/decompositionGauges.ts"
TUI_BAR = "aethercode-tui/src/components/StatusBar.tsx"
TUI_LINE = "aethercode-tui/src/line.ts"

ALL_FILES = (COLLECTOR, CONTROLLER, ENGINE, APPLICABILITY, SURFACE,
             DESKTOP_TYPES, DESKTOP_PANEL, TUI_LEAF, TUI_BAR, TUI_LINE)

# ★ THE DERIVED GAUGES ★ (constant name, published name). These two are
# RATIOS, and a ratio is the one thing two renderers must not compute
# on their own.
DERIVED_KEYS = (
    ("SUB_TASK_FAILURE_RATE", "subTaskFailureRate"),
    ("SUB_TASK_STEPS_AVG", "subTaskStepsAvg"),
)

# ★ THE TWELVE KEYS THE DESKTOP TYPE MUST DECLARE ★ the counters the
# daemon publishes about a decomposition. The TS type is a declaration
# of the wire shape, and a declaration that drifts from the wire is a
# declaration that lies.
DECOMPOSITION_KEYS = (
    "subTasksStarted",
    "subTasksEnded",
    "subTaskFailures",
    "subTasksSkipped",
    "subTasksMeasured",
    "subTaskStepsTotal",
    "subTaskStepsMax",
    "subTaskReplansTotal",
    "subTaskReplansMax",
    "subAgentsSpawned",
    "subTaskFailureRate",
    "subTaskStepsAvg",
)

# ★ THE KEYS THE TUI LEAF MODULE READS ★ the leaf module is where the
# TUI touches the wire, so it reads what the chip and the gauge block
# draw. `subTasksStarted` and `subTaskStepsTotal` are deliberately NOT
# among them: the chip draws the FINISHED sub-tasks, the block draws the
# average, and the other two counters live in the raw dump under it.
TUI_LEAF_KEYS = (
    "subTasksEnded",
    "subTaskFailures",
    "subTasksSkipped",
    "subAgentsSpawned",
    "subTasksMeasured",
    "subTaskFailureRate",
    "subTaskStepsAvg",
    "subTaskStepsMax",
    "subTaskReplansTotal",
    "subTaskReplansMax",
)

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
    # ★ R420u: TEMPLATE LITERALS ★ the gate now reads TypeScript as
    # well as Java, and a TS template literal can hold an apostrophe
    # ("the daemon's answer") — an apostrophe the stripper would take
    # for the start of a string, and then it would swallow the rest of
    # the file looking for the partner. A template literal is tracked
    # as a string of its own.
    in_tpl = False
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
        if in_tpl:
            out.append(c)
            if c == "\\" and i + 1 < n:
                out.append(src[i + 1])
                i += 2
                continue
            if c == "`":
                in_tpl = False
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
        if c == "`":
            in_tpl = True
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


def strip_string_literals(line: str) -> str:
    """Remove the CONTENTS of string literals from one line.

    ★ WHY ★ a check that asks "does this line divide something?" must
    not be fooled by a ``/`` that lives inside a string — a URL, a
    path, a sentence. The string bodies are blanked out (the quotes
    stay, so the line's shape does not change) and only what is left is
    searched for an operator.
    """
    out = []
    i = 0
    n = len(line)
    quote = None
    while i < n:
        c = line[i]
        if quote is None:
            if c in "\"'`":
                quote = c
                out.append(c)
            else:
                out.append(c)
        else:
            if c == "\\" and i + 1 < n:
                out.append(" ")
                out.append(" ")
                i += 2
                continue
            if c == quote:
                quote = None
                out.append(c)
            else:
                out.append(" ")
        i += 1
    return "".join(out)


def divides_a_counter(src: str, counters) -> bool:
    """Does any line mention a counter AND divide outside a string?"""
    for raw in src.splitlines():
        line = strip_string_literals(raw)
        if not any(c in line for c in counters):
            continue
        code = line
        # a `//` cannot be here (comments are stripped upstream), but a
        # lone `/` in code IS a division.
        if "/" in code or " * " in code:
            return True
    return False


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
    #  ★ THE PUBLISHED SET IS A UNION ★ the compression-policy gauges
    #    live in their own categories, so the registered count is the
    #    size of the UNION of those categories -- never a sum of lists
    #    that merely look disjoint (a sum would double-count a name
    #    that appears in two of them).
    #  ★ AND IT IS COMPARED AGAINST KEY SITES ★ the snapshot's number of
    #    `put` sites is what catches a key published twice.
    if PUBLISHED_KEY_CATEGORIES is None:
        problems.append("12. NOT MEASURED: the manifest's published-key categories could "
                        "not be loaded from the sibling gate (%s) -- the count was NOT "
                        "measured, which is not the same as 'no problem'"
                        % PUBLISHED_KEY_CATEGORIES_ERROR)
    elif snapshot is not None and cats:
        published = len(re.findall(r"m\.put\(\s*(?:\"[^\"]+\"|[A-Z][A-Z0-9_]+)\s*,", snapshot))
        registered = len(set().union(*[set(cats.get(c) or []) for c in PUBLISHED_KEY_CATEGORIES]))
        if published != registered:
            problems.append("12. the snapshot publishes %d key(s) but the manifest registers %d "
                            "(the published set is the UNION of the published-key categories, "
                            "never a sum of them -- a key published twice, or a published key "
                            "that no category names, shows up here)" % (published, registered))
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

    # -- 15. the daemon publishes the two DERIVED gauges ------------------
    derived_missing = []
    for const, name in DERIVED_KEYS:
        if not re.search(r"static\s+final\s+String\s+" + const + r"\s*=\s*\"" + name + r"\"",
                         collector):
            derived_missing.append("%s (%s)" % (const, name))
        if snapshot is not None and ("m.put(%s," % const) not in snapshot:
            derived_missing.append("%s is not published" % const)
    if derived_missing:
        problems.append("15. the daemon does not publish the derived gauges (%s) — the two "
                        "ratios are the whole point of the second-level gauges"
                        % ", ".join(derived_missing))
    else:
        checked += 1

    # -- 16. the ratios are computed by the DAEMON ------------------------
    if snapshot is None:
        problems.append("16. could not locate `MetricsCollector.snapshot`")
    else:
        not_divided = []
        for const, _name in DERIVED_KEYS:
            # ★ THE NEEDLE IS BUILT ONCE ★ one string, one place.
            needle = "m.put(%s," % const
            hit = None
            for ln in snapshot.splitlines():
                if needle in ln:
                    hit = ln
                    break
            if hit is None or "ratio(" not in hit:
                not_divided.append(const)
        if not_divided:
            problems.append("16. %s is not computed with the shared `ratio` helper — a second "
                            "division helper is a second answer to the same question"
                            % ", ".join(not_divided))
        else:
            checked += 1

    # -- 17. the RENDERERS DO NOT DIVIDE ---------------------------------
    # ★ PER LINE, NOT PER PREFIX ★ the first version looked for a
    # counter name IMMEDIATELY followed by `/` or `*`, and a mutation
    # that writes `(a ?? 0) / (b ?? 1)` slipped past it. The question is
    # "does this line mention a counter and divide something?", so that
    # is the question that gets asked — with the string literals blanked
    # out first, so a `/` inside a string is not an operator.
    dividers = []
    for rel in (DESKTOP_PANEL, TUI_LEAF, TUI_BAR, TUI_LINE):
        src = sources.get(rel, "")
        if divides_a_counter(src, ("subTaskFailures", "subTaskStepsTotal", "subTasksEnded")):
            dividers.append(os.path.basename(rel))
    if dividers:
        problems.append("17. the renderers divide the counters themselves (%s) — the daemon "
                        "computes the ratios, and two renderers that divide on their own can "
                        "disagree about the same run" % ", ".join(dividers))
    else:
        checked += 1

    # -- 18. the manifest registers the derived keys ---------------------
    if cats:
        reg_keys = cats.get("metrics_snapshot_keys", [])
        reg_syms = cats.get("metrics_snapshot_key_symbols", {})
        miss_k = [name for _c, name in DERIVED_KEYS if name not in reg_keys]
        miss_s = [name for _c, name in DERIVED_KEYS if name not in reg_syms]
        if miss_k:
            problems.append("18. the manifest does not register the derived key(s) %s"
                            % ", ".join(miss_k))
        elif miss_s:
            problems.append("18. the manifest does not register the symbol(s) for %s"
                            % ", ".join(miss_s))
        else:
            checked += 1

    # -- 19. the desktop's TS type declares every key --------------------
    desktop_types = sources.get(DESKTOP_TYPES, "")
    undeclared = [k for k in DECOMPOSITION_KEYS
                  if not re.search(r"\b" + k + r"\?:\s*number", desktop_types)]
    if undeclared:
        problems.append("19. the desktop's `MetricsSnapshot` does not declare %s — a TS type "
                        "that drifts from the wire is a type that lies" % ", ".join(undeclared))
    else:
        checked += 1

    # -- 20. the TUI spells the wire keys in ONE place --------------------
    leaf = sources.get(TUI_LEAF, "")
    outside = []
    for rel in (TUI_BAR, TUI_LINE):
        src = sources.get(rel, "")
        for key in DECOMPOSITION_KEYS:
            if re.search(r"[\"']" + key + r"[\"']", src):
                outside.append("%s in %s" % (key, os.path.basename(rel)))
    if outside:
        problems.append("20. the TUI spells the wire keys outside the leaf module (%s) — two "
                        "renderers, one spelling" % ", ".join(outside))
    elif leaf and not all(key in leaf for key in TUI_LEAF_KEYS):
        missing_leaf = [key for key in TUI_LEAF_KEYS if key not in leaf]
        problems.append("20. the leaf module does not read %s — the wire keys have to be read "
                        "in ONE place" % ", ".join(missing_leaf))
    else:
        checked += 1

    # -- 21. BOTH renderers draw the gauges ------------------------------
    panel = sources.get(DESKTOP_PANEL, "")
    bar = sources.get(TUI_BAR, "")
    line = sources.get(TUI_LINE, "")
    undrawn = []
    if "Decomposition" not in panel:
        undrawn.append("the desktop panel has no Decomposition section")
    for label in ("Sub-tasks", "Failed", "Skipped", "Agents", "Fail rate",
                  "Steps avg", "Steps max", "Replan max"):
        if ("token-label\">%s<" % label) not in panel:
            undrawn.append("the desktop panel does not draw %s" % label)
    if "decompositionChipParts" not in bar:
        undrawn.append("the Ink status bar does not draw the chip")
    if "decompositionChipParts" not in line:
        undrawn.append("the line-mode status line does not draw the chip")
    if undrawn:
        problems.append("21. the gauges are not even DRAWN in the files that are "
                        "supposed to draw them — %s.  ★ THIS RULE MEASURES THE "
                        "DRAWING, NOT THE RENDERING: whether the drawing file is "
                        "REACHABLE from the production entry point belongs to the "
                        "reachability gates -- the desktop's is "
                        "scripts/check-desktop-reachability.py, the TUI's is "
                        "aethercode-tui/scripts/test/r450-dead-exports.test.mjs "
                        "-- and this gate does not copy that logic.  (R471: the "
                        "message used to claim 'not on a screen' while the rule "
                        "only looked inside the file.)"
                        % "; ".join(undrawn))
    else:
        checked += 1

    # -- 22. "not measured" is not "zero" --------------------------------
    # ★ EACH FORMATTER ON ITS OWN ★ the panel has TWO formatters (the
    # rate and the average), so asking whether the panel mentions the
    # denominator ANYWHERE left the other formatter's check standing
    # after one of them was removed.
    undashed = []
    fmt_rate = method_body(panel, re.compile(r"function\s+fmtRate\s*\("))
    fmt_avg = method_body(panel, re.compile(r"function\s+fmtAvg\s*\("))
    if fmt_rate is None or "denominator <= 0" not in fmt_rate:
        undashed.append("the desktop panel's rate formatter does not look at the denominator")
    if fmt_avg is None or "denominator <= 0" not in fmt_avg:
        undashed.append("the desktop panel's average formatter does not look at the denominator")
    if not re.search(r"failureRate:\s*ended\s*>\s*0", leaf):
        undashed.append("the TUI reader does not look at the denominator")
    if undashed:
        problems.append("22. a ratio whose denominator is 0 would be drawn as a confident zero "
                        "(%s) — the daemon publishes 0.0 for 'nothing to measure'" % "; ".join(undashed))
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
    ("15. the daemon does not publish a derived gauge", COLLECTOR,
     "        m.put(SUB_TASK_FAILURE_RATE, ratio(subTaskFailures.get(), subTasksEnded.get()));\n",
     "        // removed\n"),
    ("16. the ratio is computed somewhere else", COLLECTOR,
     "        m.put(SUB_TASK_STEPS_AVG,     ratio(subTaskStepsTotal.get(), subTasksMeasured.get()));\n",
     "        m.put(SUB_TASK_STEPS_AVG,     (double) subTaskStepsTotal.get());\n"),
    ("17. the panel divides the counters itself", DESKTOP_PANEL,
     "  const ended = metrics?.subTasksEnded;\n",
     "  const ended = metrics?.subTasksEnded;\n"
     "  const failureRate = (metrics?.subTaskFailures ?? 0) / (metrics?.subTasksEnded ?? 1);\n"),
    ("18. the manifest loses a derived key", SURFACE,
     '      "subTaskFailureRate",\n',
     ""),
    ("19. the desktop type loses a key", DESKTOP_TYPES,
     "  subTasksMeasured?: number;\n",
     ""),
    ("20. the TUI spells a wire key twice", TUI_LINE,
     'import {\n  decompositionChipParts,\n  readDecompositionGauges,\n  type DecompositionGauges,\n} from "./decompositionGauges.js";\n',
     'import {\n  decompositionChipParts,\n  readDecompositionGauges,\n  type DecompositionGauges,\n} from "./decompositionGauges.js";\n'
     'const wireKey = "subTaskFailures";\n'),
    ("21. the panel does not draw the gauges", DESKTOP_PANEL,
     "        <div className=\"token-cell\"><div className=\"token-label\">Fail rate</div>",
     "        <div className=\"token-cell\"><div className=\"token-label\">Fail pct</div>"),
    ("22. a zero denominator is drawn as zero", DESKTOP_PANEL,
     "  if (denominator === undefined || denominator === null || denominator <= 0) return '—';\n"
     "  return `${(rate * 100).toFixed(0)}%`;",
     "  if (denominator === undefined || denominator === null) return '—';\n"
     "  return `${(rate * 100).toFixed(0)}%`;"),
    ("22b. the TUI reader draws a zero it did not measure", TUI_LEAF,
     "    failureRate: ended > 0 && rate !== undefined ? rate : null,\n",
     "    failureRate: rate ?? null,\n"),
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
