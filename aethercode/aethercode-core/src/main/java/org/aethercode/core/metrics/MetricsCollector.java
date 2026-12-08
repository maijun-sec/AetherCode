/*
 * Copyright (c) 2026 maijun
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

package org.aethercode.core.metrics;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * simple in-memory metrics collector.
 *
 * Counts the most useful per-session operations: turns, tool calls,
 * tool errors, tool retries, and approximate cost. Thread-safe via
 * {@link AtomicLong}; the user-facing snapshot is taken with a
 * single volatile read per counter.
 *
 * This is intentionally not Prometheus-shaped — we don't have
 * histograms, labels, or aggregation. It's the smallest thing that
 * gives the user a sense of "what has the engine done so far",
 * which is what the TUI's /metrics command needs.
 *
 * Scope: per-process (per-daemon). The collector is created when
 * the engine starts and never reset. The TUI displays a snapshot
 * at request time.
 */
public final class MetricsCollector {

    // Per-process counters.
    // ★ EVERY COUNTER CARRIES ITS OWN BATCH MARKER ★ the marker is the
    // round that introduced the counter, and it is the ONLY way a third
    // party can group the counters mechanically -- so a counter without
    // one cannot be grouped at all, and the reader has to guess from the
    // prose above the group. Pinned by
    // scripts/check-metrics-counter-batches.py.
    /** R77: how many turns the engine started. Bumped once per query
     *  dispatch, before the turn's event stream is consumed. */
    private final AtomicLong turnsStarted   = new AtomicLong();
    /** R77: how many turns reached a terminal event. Bumped when the
     *  turn's {@code RunEnd} event arrives. */
    private final AtomicLong turnsCompleted = new AtomicLong();
    /** R77: how many tool calls were started. Bumped once per
     *  {@code ToolUseStart} event. */
    private final AtomicLong toolCalls      = new AtomicLong();
    /** R77: how many tool calls came back as an error. Bumped once per
     *  {@code ToolResult} whose {@code isError()} is true. */
    private final AtomicLong toolErrors     = new AtomicLong();
    /** R77: how many times a tool call was ATTEMPTED AGAIN after a failed
     *  attempt.
     *
     *  <p>★ WHAT COUNTS ★ a re-attempt of the same work after it failed.
     *  The engine itself never re-dispatches a failed tool call, so the
     *  only tool that retries is {@code spawn_agent}: its sub-agent query
     *  is attempted again (3 attempts max) when the attempt throws or
     *  produces no output. A plan STEP's own retry (the SDK's plan
     *  executor) is a step retry, not a tool call, and is not counted
     *  here.
     *
     *  <p>★ WHERE IT IS BUMPED ★ at the retry site itself, once per
     *  re-attempt -- so a tool that succeeded on the first attempt
     *  counts 0, and a tool that was attempted three times counts 2. */
    private final AtomicLong toolRetries    = new AtomicLong();
    /** R77: how many turns ended in a DETERMINISTIC HARD STOP (the loop
     *  family: loop_detected, same_error_hard_stop, ...). Bumped when
     *  the terminal event's stop reason is one of them. */
    private final AtomicLong loopStops      = new AtomicLong();
    /** R77: how many times the permission policy ASKED the user.
     *
     *  <p>★ WHERE IT IS BUMPED ★ in the permission policy, at the one
     *  place where the prompter is called -- every ask route ends
     *  there (an ask rule, the DEFAULT / ASK_BEFORE_TOOL / PLAN modes,
     *  ACCEPT_EDITS on a mutating tool, an ACCEPT_TASK boundary).
     *  The tool executor cannot count it: by the time the result
     *  reaches the executor the question has already been asked and
     *  answered, so the executor only ever sees Allow or Deny.
     *
     *  <p>★ WHAT DOES NOT COUNT ★ a tool call that never reached the
     *  prompter: read-only tools are auto-allowed, and with no prompter
     *  installed at all the policy ALLOWS the call instead of asking
     *  (see the policy's own description -- that default is the
     *  dangerous one, and it is why the counter is not a count of
     *  "calls that were not confirmed"). */
    private final AtomicLong permissionAsks = new AtomicLong();
    /** R77: how many tool calls the permission policy REFUSED.
     *
     *  <p>★ WHERE IT IS BUMPED ★ in the tool executor, where the
     *  policy's result is consumed -- the same layer that bumps
     *  {@code permissionAutoApprovals}, so the two are complements:
     *  a call that ran without a confirmation prompt is an
     *  auto-approval, a call that did not run because permission was
     *  not granted is a denial. A denial is a deny rule, a
     *  permission-matrix row, the user answering "no" at the prompt,
     *  or the tool's own permission check refusing the call. */
    private final AtomicLong permissionDenies = new AtomicLong();
    /** R77: how many tool-result cache lookups HIT.
     *
     *  <p>★ THE SAME EVENT AS l3DedupHits ★ one cache lookup that found
     *  an entry is counted under two names: this one (the cache-usage
     *  view -- it is what the published {@code cacheHitRate} is
     *  computed from) and {@code l3DedupHits} (the compression-family
     *  view). Both are bumped at the one lookup site in the tool
     *  executor, so they carry the same number, and a test pins that
     *  they agree.
     *
     *  <p>★ THIS JAVADOC NAMES NO OTHER ROUND ★ on purpose: a citation
     *  of another round here would make the compression-family gate
     *  read this field as a member of the L1-L5 batch, and the two
     *  independent derivations of that family would then disagree. */
    private final AtomicLong cacheHits      = new AtomicLong();
    /** R77: how many tool-result cache lookups MISSED.
     *
     *  <p>★ WHERE IT IS BUMPED ★ at the one lookup site in the tool
     *  executor: a lookup that found no entry (or found an expired
     *  one) is a miss, and the tool then runs for real. Together with
     *  {@code cacheHits} it is the census of what the cache was asked,
     *  and the ratio of the two is the published {@code cacheHitRate}.
     *
     *  <p>★ WHAT IS NOT A MISS ★ a call that never consulted the cache
     *  (no cache installed) is not a miss -- it is not a lookup at all. */
    private final AtomicLong cacheMisses    = new AtomicLong();
    /** R250+7 baseline: cumulative input tokens (across all LLM calls).
     *  Populated by {@link #addTokens(int, int)} when the chat
     *  client emits a {@code StreamEvent.Usage} event.
     *
     *  ★ WHY THIS MARKER IS A BASELINE AND NOT A ROUND ★ the round that
     *  added this counter is NOT recorded in this repository: it is
     *  absent from R77's counter list (that round named ten counters and
     *  this is not one of them), and it is already present in this
     *  repository's first commit ("Initial commit: AetherCode v0.2.65
     *  (R250+7 complete)"). So the honest marker is the earliest round
     *  this repository can PROVE the counter existed in. A third party
     *  that groups by the first {@code R<round>} in this comment reads
     *  "R250" -- which is exactly the claim, and not a guess. */
    private final AtomicLong inputTokens    = new AtomicLong();
    /** R250+7 baseline: cumulative output tokens (across all LLM calls).
     *  Populated by {@link #addTokens(int, int)} from the same usage
     *  event as {@code inputTokens}.
     *
     *  ★ WHY THIS MARKER IS A BASELINE AND NOT A ROUND ★ see the note on
     *  {@code inputTokens}: the round that added this counter is not
     *  recorded in this repository, so the marker names the baseline
     *  snapshot the counter arrived with. */
    private final AtomicLong outputTokens   = new AtomicLong();

    // R718: 5-layer transcript-pruning pipeline telemetry.
    // Each event is bumped exactly once per pipeline firing so the
    // UI / dashboards can see "compression actually happens" —
    // a session that never trips any layer is over-budget and
    // should show a warning.
    /** R718-L1: how many tool results were offloaded to disk and
     *  replaced with a preview stub. Fires in
     *  StreamingToolExecutor.runOneBackpressured. */
    private final AtomicLong l1Offloads            = new AtomicLong();
    /** R718-L1: chars saved on the wire by L1 offloads. */
    private final AtomicLong l1CharsSaved          = new AtomicLong();
    /** R718-L2: how many messages were microcompacted (collapsed
     *  duplicate lines / trimmed trailing whitespace / shortened
     *  paths) inside the wire-side transcript. Fires in
     *  TranscriptPruner.stripOldestToFit. */
    private final AtomicLong l2Microcompacted      = new AtomicLong();
    /** R718-L2: chars saved by L2 microcompact. */
    private final AtomicLong l2CharsSaved          = new AtomicLong();
    /** R718-L3: how many tool calls were deduped at the executor
     *  level (same tool + same args hit within TTL).
     *
     *  <p>★ THE SAME EVENT AS cacheHits ★ the one cache-lookup site
     *  bumps both, so the two names carry the same number (a test pins
     *  that they agree). This field is the compression-family view of
     *  the event; the cache-usage view is the counter that feeds the
     *  published hit rate. */
    private final AtomicLong l3DedupHits           = new AtomicLong();
    /** R718-L3: how many duplicate tool_results were collapsed
     *  inside the transcript by the transcript-level dedup pass. */
    private final AtomicLong l3TranscriptDedupHits = new AtomicLong();
    /** R718-L4: how many strip-oldest rescues fired. */
    private final AtomicLong l4Strips              = new AtomicLong();
    /** R718-L4: messages dropped by L4 in total. */
    private final AtomicLong l4Dropped             = new AtomicLong();
    /** R718-L5: how many LLM-driven summarisations actually ran. */
    private final AtomicLong l5Compacts            = new AtomicLong();
    /** R718-L5: tokens the last compaction produced (input tokens
     *  to the summarise call). 0 when no compact has run. */
    private final AtomicLong lastCompactionTokens  = new AtomicLong();
    /** R718-L5: how many consecutive summarisation failures have
     *  tripped the circuit breaker. 0 when healthy. */
    private final AtomicLong compactFailures       = new AtomicLong();
    /** R719: how many session-anchor messages the engine
     *  auto-emitted (one per K turns, default K=5). Each
     *  emission appends a USER-role message with
     *  {@code metadata.anchor=true} so L4 never strips it.
     *  The model can use this to refresh its memory of the
     *  project on long-task cycles. */
    private final AtomicLong anchorInjections      = new AtomicLong();

    /** R727: how many turns ended with a {@code RunEnd} whose
     *  final assistant message was empty (no text and no
     *  tool_use) AND no {@code ToolUseStart} fired during the
     *  run. This is the "auto-continue no-op" / "silent turn"
     *  pattern the RAG Day 2 build surfaced: a turn where the
     *  model emits no actionable content, ends with
     *  {@code end_turn}, and the user has to send another
     *  prompt to nudge it. Surfaced in snapshots so the
     *  StatusBar / TokenUsage panel can show "idle turns: N" */
    private final AtomicLong idleTurnsDetected     = new AtomicLong();

    /** R729: how many tool calls were auto-approved by the
     *  permission policy (the policy returned {@code Allow}
     *  without a user click). Covers BYPASS_PERMISSIONS /
     *  ACCEPT_TASK / ACCEPT_EDITS / user-defined allow rule /
     *  safe-by-default tool decisions. Bumped at the
     *  StreamingToolExecutor layer where the policy result
     *  is consumed. Surfaced in snapshots so an operator can
     *  spot when the engine is silently bypassing user
     *  confirmation. */
    private final AtomicLong permissionAutoApprovals    = new AtomicLong();

    /** R419q (B6): how many fidelity probes have run — the count of
     *  MEASUREMENTS, not of compressions. Zero means "nobody ever
     *  asked whether the summary kept the important parts". */
    private final AtomicLong fidelityProbes             = new AtomicLong();
    /** R419q (B6): the last probe's score, in thousandths (the
     *  counter is an integer; the snapshot divides it back). */
    private final AtomicLong lastFidelityScore          = new AtomicLong();

    /** R419r (B8): how many sub-tasks the engine has STARTED — one
     *  per sub-task the model put in the plan, counted on the FIRST
     *  sight of it (a re-worded item re-announces itself, and must not
     *  count twice). */
    private final AtomicLong subTasksStarted             = new AtomicLong();
    /** R419r (B8): how many sub-tasks reached a TERMINAL status
     *  (completed / failed / skipped) — counted once per sub-task, on
     *  the transition into the terminal state. */
    private final AtomicLong subTasksEnded               = new AtomicLong();
    /** R419r (B8): how many sub-agents were actually SPAWNED — a
     *  child task really created, not a {@code spawn_agent} tool call
     *  that was refused (depth limit) or never ran. */
    private final AtomicLong subAgentsSpawned            = new AtomicLong();

    /** R420t (B27): how many sub-tasks reached the terminal status
     *  {@code failed}. ★ COUNTED WHERE THE OUTCOME IS KNOWN ★ the
     *  terminal transition is the only place that knows WHICH terminal
     *  status it was; a second guess somewhere else would be a second
     *  copy of the outcome list, and the two copies would drift. */
    private final AtomicLong subTaskFailures             = new AtomicLong();
    /** R420t (B27): how many sub-tasks reached the terminal status
     *  {@code skipped} — including the ones that were dropped from the
     *  plan without ever being finished. */
    private final AtomicLong subTasksSkipped             = new AtomicLong();
    /** R420t (B27): how many sub-tasks the engine measured — the
     *  sample size of the step / re-plan distribution. ★ IT IS NOT THE
     *  SAME POPULATION AS {@code subTasksEnded} ★ a sub-task the model
     *  abandoned (started another one without finishing this one) was
     *  still worked on, so its steps are real; the distribution says
     *  "sub-tasks the engine worked on", not "sub-tasks that
     *  finished". */
    private final AtomicLong subTasksMeasured            = new AtomicLong();
    /** R420t (B27): the summed step count of those sub-tasks. */
    private final AtomicLong subTaskStepsTotal           = new AtomicLong();
    /** R420t (B27): the largest single sub-task step count. ★ THE
     *  GRANULARITY SIGNAL ★ a plan whose longest sub-task took 40
     *  steps is a different shape from one whose longest took 4 — and
     *  without this number the engine could not tell them apart. */
    private final AtomicLong subTaskStepsMax             = new AtomicLong();
    /** R420t (B27): how many recovery decisions the engine issued
     *  across those sub-tasks — "the decomposition was wrong, so
     *  re-plan it" made countable. */
    private final AtomicLong subTaskReplansTotal         = new AtomicLong();
    /** R420t (B27): the worst single sub-task's recovery count. ★ THE
     *  RE-PLAN SIGNAL ★ one sub-task that had to be re-planned five
     *  times is a different thing from five sub-tasks that each needed
     *  one, and only the maximum tells them apart. */
    private final AtomicLong subTaskReplansMax           = new AtomicLong();

    /** R420r (B23): how many times the MEMORY side compressed. ★ NOT
     *  the transcript pipeline above — this is the memory store's own
     *  change-log summarisation (the project-memory change block).
     *  Zero used to mean two different things at once: "the memory
     *  side never compressed" and "the memory side compressed and
     *  nobody could see it". */
    private final AtomicLong memoryCompressions          = new AtomicLong();
    /** R420r (B23): of those compressions, how many produced a MODEL
     *  summary (the chat client answered with real text). */
    private final AtomicLong memoryModelSummaries        = new AtomicLong();
    /** R420r (B23): of those compressions, how many fell back to the
     *  tag-only "[compressed: N entries]" line — no chat client wired,
     *  the call failed, or the model answered with a blank. */
    private final AtomicLong memoryTagOnlyFallbacks      = new AtomicLong();

    /** R469 (B21 follow-up): how many MEMORY-side compressions were
     *  fidelity-MEASURED — the count of measurements, not of
     *  compressions. Zero means "nobody ever asked how much the memory
     *  side's summaries kept", which is the state the three counters
     *  above could not tell apart from "every summary was a
     *  placeholder". */
    private final AtomicLong memoryFidelityProbes        = new AtomicLong();
    /** R469 (B21 follow-up): the last measured memory-side fidelity
     *  score, in thousandths (the counter is an integer; the snapshot
     *  divides it back). ★ NOT THE TRANSCRIPT SIDE'S SCORE ★ that one is
     *  {@code lastFidelityScore} — a MODEL probe that asks whether a
     *  summary could be turned back into the original. This one is the
     *  memory side's retention rate over identity tokens, measured on
     *  every compression without a model call. */
    private final AtomicLong lastMemoryFidelityScore     = new AtomicLong();

    /**
     * ★ R419z: THE SNAPSHOT KEYS, IN ONE PLACE ★
     *
     * <p>★ WHY THE NAMES ARE CONSTANTS ★ the decomposition counters
     * have a second consumer now: the eval side has to say which
     * counters it did NOT measure, and it must name them with the
     * same spellings the snapshot uses. A literal spelled twice is two
     * literals that can drift — and a counter that is renamed on one
     * side and not the other is a counter the eval reports as
     * "measured" while the snapshot publishes it under another name.
     */
    public static final String SUB_TASKS_STARTED  = "subTasksStarted";
    public static final String SUB_TASKS_ENDED    = "subTasksEnded";
    public static final String SUB_AGENTS_SPAWNED = "subAgentsSpawned";

    /** R420t (B27): the SECOND-LEVEL decomposition gauges. ★ CONSTANTS,
     *  NOT LITERALS ★ the eval side names these counters when it says
     *  which ones a run could NOT measure, and the desktop / TUI read
     *  them out of the snapshot by name. A key spelled twice is two
     *  keys that drift — and a counter renamed on one side and not
     *  the other is a counter published under a name nobody reads. */
    public static final String SUB_TASK_FAILURES      = "subTaskFailures";
    public static final String SUB_TASKS_SKIPPED      = "subTasksSkipped";
    public static final String SUB_TASKS_MEASURED     = "subTasksMeasured";
    public static final String SUB_TASK_STEPS_TOTAL   = "subTaskStepsTotal";
    public static final String SUB_TASK_STEPS_MAX     = "subTaskStepsMax";
    public static final String SUB_TASK_REPLANS_TOTAL = "subTaskReplansTotal";
    public static final String SUB_TASK_REPLANS_MAX   = "subTaskReplansMax";

    /** R420u (B28): the two DERIVED gauges — the ratios the renderers
     *  draw. ★ THE DIVISION LIVES HERE ★ "how many of the finished
     *  sub-tasks failed" and "how long a sub-task ran on average" are
     *  both a division of two counters, and TWO renderers are about to
     *  draw them (the desktop token panel and the TUI status line).
     *  Two renderers that divide on their own can disagree about the
     *  same run, and a gauge two implementations compute differently
     *  is not a gauge. The daemon owns the arithmetic; the renderers
     *  read the number. */
    public static final String SUB_TASK_FAILURE_RATE = "subTaskFailureRate";
    public static final String SUB_TASK_STEPS_AVG     = "subTaskStepsAvg";

    /** R420r (B23): the memory-side compression keys. ★ CONSTANTS, NOT
     *  LITERALS ★ the desktop / TUI read these out of the snapshot by
     *  name, and a key spelled twice is two keys that drift. */
    public static final String MEMORY_COMPRESSIONS      = "memoryCompressions";
    public static final String MEMORY_MODEL_SUMMARIES   = "memoryModelSummaries";
    public static final String MEMORY_TAG_ONLY_FALLBACKS = "memoryTagOnlyFallbacks";

    /**
     * ★ R419r (B8): THE KEY THE COLLECTOR TRAVELS UNDER ★
     *
     * <p>★ WHY A TOOL NEEDS IT ★ The spawn counter can only be honest
     * if it is bumped where the spawn HAPPENS — and the spawn happens
     * inside the {@code spawn_agent} tool, which lives in another
     * module. So the engine publishes the collector through the tool
     * context's extras (the same seam the sub-agent depth uses), and
     * the tool bumps the counter itself.
     *
     * <p>★ WHY THE ENGINE DOES NOT COUNT THE TOOL CALL ★ A tool call
     * named {@code spawn_agent} is an ATTEMPT. The depth gate refuses
     * some of them, and the tool can fail before the child exists —
     * so counting the call would count spawns that never happened.
     */
    public static final String EXTRAS_KEY = "aethercode.metrics";

    // Cost is tracked as a double because cents precision isn't needed.
    private final java.util.concurrent.atomic.AtomicReference<Double> costUsd =
        new java.util.concurrent.atomic.AtomicReference<>(0.0);

    private final long startedAtMs = System.currentTimeMillis();

    public void incTurnStarted()   { turnsStarted.incrementAndGet(); }
    public void incTurnCompleted() { turnsCompleted.incrementAndGet(); }
    public void incToolCall()      { toolCalls.incrementAndGet(); }
    public void incToolError()     { toolErrors.incrementAndGet(); }
    public void incToolRetry()     { toolRetries.incrementAndGet(); }
    public void incLoopStop()      { loopStops.incrementAndGet(); }
    public void incPermissionAsk() { permissionAsks.incrementAndGet(); }
    public void incPermissionDeny() { permissionDenies.incrementAndGet(); }
    public void incCacheHit()      { cacheHits.incrementAndGet(); }
    public void incCacheMiss()     { cacheMisses.incrementAndGet(); }

    /* R466: the read side of the five counters that used to be published as a
     * constant 0.  A test reads the VALUE through these accessors instead of
     * copying the snapshot key into the test -- a key spelled twice is two
     * keys that drift, and a test that reads a renamed key would keep
     * asserting about a number nobody publishes any more. */
    /** R77: how many times a tool call was attempted again. */
    public long toolRetries()      { return toolRetries.get(); }
    /** R77: how many times the policy asked the user. */
    public long permissionAsks()   { return permissionAsks.get(); }
    /** R77: how many tool calls the policy refused. */
    public long permissionDenies() { return permissionDenies.get(); }
    /** R77: how many tool-result cache lookups hit. */
    public long cacheHits()        { return cacheHits.get(); }
    /** R77: how many tool-result cache lookups missed. */
    public long cacheMisses()      { return cacheMisses.get(); }
    /** R718-L3: how many tool calls the executor deduped. */
    public long l3DedupHits()      { return l3DedupHits.get(); }

    // R718: 5-layer compression telemetry. The UI's
    // "transcript compression events" log reads these from
    // getMetrics() to show "L1 offload saved 12K chars" /
    // "L4 stripped 200 oldest" / "L5 summarised at 140K tokens".
    // All counters are cumulative across the session lifetime —
    // never reset, even after compaction (so the user can see
    // "this session has been compressed 7 times so far").
    public void incL1Offload(long charsSaved) {
        if (charsSaved < 0) charsSaved = 0;
        l1Offloads.incrementAndGet();
        l1CharsSaved.addAndGet(charsSaved);
    }
    public void incL2Microcompact(long charsSaved) {
        if (charsSaved < 0) charsSaved = 0;
        l2Microcompacted.incrementAndGet();
        l2CharsSaved.addAndGet(charsSaved);
    }
    public void incL3DedupHit()           { l3DedupHits.incrementAndGet(); }
    public void incL3TranscriptDedupHit() { l3TranscriptDedupHits.incrementAndGet(); }
    public void incL4Strip(int dropped) {
        if (dropped < 0) dropped = 0;
        l4Strips.incrementAndGet();
        l4Dropped.addAndGet(dropped);
    }
    public void incL5Compact(long summaryInputTokens) {
        l5Compacts.incrementAndGet();
        if (summaryInputTokens > 0) lastCompactionTokens.set(summaryInputTokens);
    }
    public void incCompactFailure()       { compactFailures.incrementAndGet(); }
    public void incAnchorInjection()     { anchorInjections.incrementAndGet(); }

    /** R727: increment the "idle turn" counter. Called by the
     *  protocol layer when a {@code RunEnd} arrives with no
     *  tool calls and no assistant text — the user-visible
     *  symptom of an auto-continue no-op. Counter is cumulative
     *  across the session lifetime (never reset). */
    public void incIdleTurnsDetected()  { idleTurnsDetected.incrementAndGet(); }
    /** R727: read the running idle-turns counter. */
    public long idleTurnsDetected()     { return idleTurnsDetected.get(); }

    /** R729: increment the auto-approve counter. Called by
     *  {@code StreamingToolExecutor} when the permission
     *  policy returns {@code Allow} (i.e. the tool will run
     *  unprompted). Counter is cumulative across the session
     *  lifetime. */
    public void incPermissionAutoApprove() { permissionAutoApprovals.incrementAndGet(); }
    /** R729: read the running auto-approve counter. */
    public long permissionAutoApprovals()  { return permissionAutoApprovals.get(); }

    /** R419q (B6): record one fidelity probe.
     *
     * <p>★ WHY A SECOND-LEVEL GAUGE LIVES NEXT TO THE FIRST-LEVEL
     * COUNTERS ★ every other counter here answers "how much"; this
     * one answers "was it right". It belongs in the same snapshot so
     * a renderer can show "L5×12, fidelity 0.61" — the pair is the
     * whole point: a lot of compression with a bad fidelity is a
     * problem, and neither half says so alone.
     *
     * @param score the probe's score ∈ [0,1]
     */
    public void incFidelityProbe(double score) {
        fidelityProbes.incrementAndGet();
        double clamped = Double.isNaN(score) ? 0 : Math.max(0, Math.min(1, score));
        lastFidelityScore.set(Math.round(clamped * 1000.0));
    }
    /** R419q (B6): how many fidelity probes have run. */
    public long fidelityProbes() { return fidelityProbes.get(); }
    /** R419q (B6): the last probe's score ∈ [0,1] (0 when none ran). */
    public double lastFidelityScore() { return lastFidelityScore.get() / 1000.0; }

    /** R419r (B8): one sub-task entered the plan. */
    public void incSubTaskStarted() { subTasksStarted.incrementAndGet(); }
    /** R419r (B8): one sub-task reached a terminal status. */
    public void incSubTaskEnded()   { subTasksEnded.incrementAndGet(); }
    /** R419r (B8): one sub-agent was spawned. */
    public void incSubAgentSpawned(){ subAgentsSpawned.incrementAndGet(); }
    /** R419r (B8): how many sub-tasks the engine has started. */
    public long subTasksStarted()   { return subTasksStarted.get(); }
    /** R419r (B8): how many sub-tasks reached a terminal status. */
    public long subTasksEnded()     { return subTasksEnded.get(); }
    /** R419r (B8): how many sub-agents were spawned. */
    public long subAgentsSpawned()  { return subAgentsSpawned.get(); }

    /** R420t (B27): one sub-task reached the terminal status
     *  {@code failed}. */
    public void incSubTaskFailure() { subTaskFailures.incrementAndGet(); }
    /** R420t (B27): one sub-task reached the terminal status
     *  {@code skipped}. */
    public void incSubTaskSkipped() { subTasksSkipped.incrementAndGet(); }

    /**
     * R420t (B27): record the SHAPE of one sub-task the engine
     * measured.
     *
     * <p>★ ONE CALL, ONE SUB-TASK ★ the sample size, the total, the
     * maximum and the re-plan counters all move together, so they
     * cannot disagree about how many sub-tasks there were. A step
     * total without its sample size is a number nobody can divide.
     *
     * @param steps   how many tool-call steps the sub-task took
     * @param replans how many recovery decisions the engine issued
     *                for it
     */
    public void recordSubTaskShape(int steps, int replans) {
        if (steps < 0) steps = 0;
        if (replans < 0) replans = 0;
        subTasksMeasured.incrementAndGet();
        subTaskStepsTotal.addAndGet(steps);
        subTaskStepsMax.accumulateAndGet(steps, Math::max);
        subTaskReplansTotal.addAndGet(replans);
        subTaskReplansMax.accumulateAndGet(replans, Math::max);
    }

    /** R420t (B27): sub-tasks that ended as {@code failed}. */
    public long subTaskFailures()     { return subTaskFailures.get(); }
    /** R420t (B27): sub-tasks that ended as {@code skipped}. */
    public long subTasksSkipped()     { return subTasksSkipped.get(); }
    /** R420t (B27): sub-tasks whose shape was measured. */
    public long subTasksMeasured()    { return subTasksMeasured.get(); }
    /** R420t (B27): the summed step count of the measured sub-tasks. */
    public long subTaskStepsTotal()   { return subTaskStepsTotal.get(); }
    /** R420t (B27): the largest single sub-task step count. */
    public long subTaskStepsMax()     { return subTaskStepsMax.get(); }
    /** R420t (B27): recovery decisions over the measured sub-tasks. */
    public long subTaskReplansTotal() { return subTaskReplansTotal.get(); }
    /** R420t (B27): the worst single sub-task's recovery count. */
    public long subTaskReplansMax()   { return subTaskReplansMax.get(); }

    /** R420r (B23): record one MEMORY-side compression.
     *
     * <p>★ WHY THIS IS A TRIPLE ★ the transcript side has ELEVEN
     * compression counters and every one of them answers "how much"
     * (the twelfth counter in the same class, {@code l3DedupHits},
     * belongs to the TOOL EXECUTOR — it dedupes repeated calls, not
     * transcript content). When this seam did not exist the memory side
     * had none of them, so "the memory side compressed zero
     * times" and "the memory side compressed three times and every
     * one of them was a placeholder line" looked identical, and both
     * looked like "nothing happened". The split matters because the
     * two failures have opposite fixes: no compression at all is a
     * threshold problem; all-placeholder compression is a wiring
     * problem.
     *
     * <p>★ R469: THE TRIPLE IS NOT ENOUGH ★ the three counters say WHERE
     * a summary came from, never WHAT it kept — so "every summary kept
     * everything" and "every summary kept nothing" still looked the same
     * on the wire. The full shape carries the fidelity score as well;
     * this one-argument form is the shape that has no score to carry,
     * and it delegates so that the counters describing ONE compression
     * always move together.
     *
     * @param usedModelSummary true iff the summary came from the
     *        model; false iff it fell back to the tag-only line
     */
    public void incMemoryCompression(boolean usedModelSummary) {
        incMemoryCompression(usedModelSummary, 0, false, 0.0);
    }

    /**
     * R469 (B21 follow-up): record one MEMORY-side compression together
     * with the fidelity score that was measured for it.
     *
     * <p>★ ONE EVENT, ONE METHOD ★ the counters that describe the SAME
     * compression move together here, so a second name for the same event
     * can never drift away from the first.
     *
     * @param usedModelSummary true iff the summary came from the
     *        model; false iff it fell back to the tag-only line
     * @param entriesCollapsed how many change-log entries the summary
     *        replaced
     * @param fidelityMeasured whether a fidelity score was measured at
     *        all — false means the block had no identity tokens to lose,
     *        which is NOT a score of zero
     * @param fidelityScore the measured retention rate ∈ [0,1]
     */
    public void incMemoryCompression(boolean usedModelSummary,
                                     int entriesCollapsed,
                                     boolean fidelityMeasured,
                                     double fidelityScore) {
        memoryCompressions.incrementAndGet();
        if (usedModelSummary) memoryModelSummaries.incrementAndGet();
        else memoryTagOnlyFallbacks.incrementAndGet();
        if (fidelityMeasured) {
            memoryFidelityProbes.incrementAndGet();
            double clamped = Double.isNaN(fidelityScore)
                    ? 0 : Math.max(0, Math.min(1, fidelityScore));
            lastMemoryFidelityScore.set(Math.round(clamped * 1000.0));
        }
    }
    /** R420r (B23): how many memory-side compressions ran. */
    public long memoryCompressions()      { return memoryCompressions.get(); }
    /** R420r (B23): how many of them produced a model summary. */
    public long memoryModelSummaries()   { return memoryModelSummaries.get(); }
    /** R420r (B23): how many of them fell back to the tag-only line. */
    public long memoryTagOnlyFallbacks() { return memoryTagOnlyFallbacks.get(); }
    /** R469 (B21 follow-up): how many memory-side compressions were
     *  fidelity-MEASURED. */
    public long memoryFidelityProbes()   { return memoryFidelityProbes.get(); }
    /** R469 (B21 follow-up): the last measured memory-side fidelity
     *  score ∈ [0,1] (0 when none ran). ★ NOT THE TRANSCRIPT SIDE'S
     *  SCORE ★ that one is {@link #lastFidelityScore()}. */
    public double lastMemoryFidelityScore() { return lastMemoryFidelityScore.get() / 1000.0; }

    /** R727: protocol-layer entry point for idle-turn
     *  detection. The {@code AetherCodeMethods.query()} and
     *  {@code EngineContinuationDispatcher} both call this
     *  when a {@code RunEnd} arrives with the per-run
     *  {@code sawToolUse} flag and the final assistant blocks.
     *
     *  <p>Centralises the stop-reason carve-outs (cancelled /
     *  loop / error / awaiting_user_decision are real
     *  terminations, NOT idle). Pure decision + counter bump +
     *  warning log; no other side-effects on the engine.
     *
     *  @param runId run id used for the warning log only
     *  @param sawToolUse true iff at least one ToolUseStart
     *                    fired during this run; idle turns
     *                    never fire any tool calls
     *  @param stopReason the RunEnd's stopReason (e.g.
     *                    "end_turn", "cancelled"); null OK
     *  @param finalBlocks the RunEnd's finalBlocks; null OR
     *                     empty OR whitespace-only counts as
     *                     "no content"
     */
    public void recordIdleTurnIfApplicable(String runId,
                                           boolean sawToolUse,
                                           String stopReason,
                                           java.util.List<org.aethercode.core.message.ContentBlock> finalBlocks) {
        if (sawToolUse) return;
        if (stopReason != null) {
            String sr = stopReason.toLowerCase(java.util.Locale.ROOT);
            if (sr.equals("cancelled")
                    || sr.startsWith("loop")
                    || sr.startsWith("error")
                    || sr.equals("awaiting_user_decision")) {
                return;
            }
        }
        if (!hasMeaningfulAssistantContent(finalBlocks)) {
            idleTurnsDetected.incrementAndGet();
            try {
                org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(MetricsCollector.class);
                log.warn("R727: idle turn detected (runId={}, stopReason={}, finalBlocks={}) — model produced no actionable content; user may need to nudge",
                        runId, stopReason,
                        finalBlocks == null ? "null" : (finalBlocks.isEmpty() ? "[]" : String.valueOf(finalBlocks.size())));
            } catch (Throwable ignored) {}
        }
    }

    /** R727: classify the final blocks as "had meaningful
     *  content" (non-blank text or any tool_use block) or
     *  "empty" (whitespace-only text or no blocks at all). */
    private static boolean hasMeaningfulAssistantContent(
            java.util.List<org.aethercode.core.message.ContentBlock> blocks) {
        if (blocks == null || blocks.isEmpty()) return false;
        for (org.aethercode.core.message.ContentBlock b : blocks) {
            if (b instanceof org.aethercode.core.message.ContentBlock.TextBlock t) {
                if (t.text() != null && !t.text().isBlank()) return true;
            } else if (b instanceof org.aethercode.core.message.ContentBlock.ToolUseBlock) {
                return true;
            }
        }
        return false;
    }

    /** record per-call token usage from the chat client. Negative
     *  values are clamped to 0. */
    public void addTokens(int input, int output) {
        if (input > 0)  inputTokens.addAndGet(input);
        if (output > 0) outputTokens.addAndGet(output);
    }

    public long inputTokens()  { return inputTokens.get(); }
    public long outputTokens() { return outputTokens.get(); }
    public long totalTokens()  { return inputTokens.get() + outputTokens.get(); }

    /** Add cost in USD. Negative values are rejected. */
    public void addCostUsd(double usd) {
        if (!Double.isFinite(usd) || usd < 0) return;
        costUsd.updateAndGet((c) -> c + usd);
    }

    /** Take a snapshot of all counters. The returned map is a copy
     *  — the caller can mutate it freely. */
    public Map<String, Object> snapshot() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("uptimeMs",          System.currentTimeMillis() - startedAtMs);
        m.put("turnsStarted",      turnsStarted.get());
        m.put("turnsCompleted",    turnsCompleted.get());
        m.put("toolCalls",         toolCalls.get());
        m.put("toolErrors",        toolErrors.get());
        m.put("toolRetries",       toolRetries.get());
        m.put("loopStops",         loopStops.get());
        m.put("permissionAsks",    permissionAsks.get());
        m.put("permissionDenies",  permissionDenies.get());
        m.put("cacheHits",         cacheHits.get());
        m.put("cacheMisses",       cacheMisses.get());
        m.put("inputTokens",       inputTokens.get());
        m.put("outputTokens",      outputTokens.get());
        m.put("totalTokens",       inputTokens.get() + outputTokens.get());
        m.put("costUsd",           costUsd.get());
        m.put("errorRate",         ratio(toolErrors.get(), toolCalls.get()));
        m.put("cacheHitRate",      ratio(cacheHits.get(), cacheHits.get() + cacheMisses.get()));
        // aliases for the desktop UI's TS MetricsSnapshot type
        // (which uses the friendlier "totalQueries" / "totalToolCalls"
        // names). Without these, the TokenUsage panel and
        // StatusBar show "—" for these counters even after a run.
        m.put("totalQueries",      turnsStarted.get());
        m.put("totalToolCalls",    toolCalls.get());
        // R718: 5-layer compression telemetry. Surfaced under
        // the same snapshot so the UI's TokenUsage panel /
        // SessionBar can render "L1×3, L4×1, L5×1" without a
        // second RPC. Names mirror the layer convention so the
        // UI doesn't have to know internal details.
        m.put("l1Offloads",            l1Offloads.get());
        m.put("l1CharsSaved",          l1CharsSaved.get());
        m.put("l2Microcompacted",      l2Microcompacted.get());
        m.put("l2CharsSaved",          l2CharsSaved.get());
        m.put("l3DedupHits",           l3DedupHits.get());
        m.put("l3TranscriptDedupHits", l3TranscriptDedupHits.get());
        m.put("l4Strips",              l4Strips.get());
        m.put("l4Dropped",             l4Dropped.get());
        m.put("l5Compacts",            l5Compacts.get());
        m.put("lastCompactionTokens",  lastCompactionTokens.get());
        m.put("compactFailures",       compactFailures.get());
        // R419q (B6): the fidelity gauge. "l5Compacts: 12" says how
        // much was compressed; "lastFidelityScore: 0.61" says whether
        // the compression kept the important parts. The first number
        // existed for years, the second one did not exist at all —
        // which is why every compression layer was unfalsifiable.
        m.put("fidelityProbes",       fidelityProbes.get());
        m.put("lastFidelityScore",    lastFidelityScore.get() / 1000.0);
        // R719: session-anchor injection counter — fires
        // every K turns (default K=5). The UI can show this
        // as "anchor events" alongside the L1-L5 counters.
        m.put("anchorInjections",      anchorInjections.get());
        // R727: idle-turn detection counter — surfaced so the
        // desktop StatusBar / TokenUsage panel can show "idle
        // turns: N" alongside the L1-L5 counters and the
        // anchor counter. A nonzero value means at least one
        // turn ended with no tool calls and no assistant text.
        m.put("idleTurnsDetected",     idleTurnsDetected.get());
        // R729: permission auto-approve counter. Bumped every
        // time the StreamingToolExecutor consumes a
        // PermissionResult.Allow without a user click. The UI
        // / dashboard surfaces this so the operator can spot
        // when the engine is bypassing confirmation — a high
        // value with BYPASS_PERMISSIONS mode is expected; a
        // high value in ASK_BEFORE_TOOL mode is a bug.
        m.put("permissionAutoApprovals", permissionAutoApprovals.get());
        // R419r (B8): the decomposition gauge. The task-decomposition
        // post's closing line is "whether the decomposition is right,
        // you cannot see" — so the shape of the plan is now a number:
        // how many sub-tasks were started, how many of them finished,
        // and how many sub-agents the model actually spawned.
        m.put(SUB_TASKS_STARTED,   subTasksStarted.get());
        m.put(SUB_TASKS_ENDED,     subTasksEnded.get());
        m.put(SUB_AGENTS_SPAWNED,  subAgentsSpawned.get());
        // R420t (B27): the SECOND-LEVEL decomposition gauges. ★ THE PAIR
        // IS THE POINT ★ "subTasksStarted: 12" says how much was
        // decomposed; "subTaskFailures: 3" and "subTaskStepsMax: 41"
        // say whether the decomposition was any good. The first half
        // alone is a shape, and the blog's own closing line is that a
        // shape is not an answer.
        m.put(SUB_TASK_FAILURES,      subTaskFailures.get());
        m.put(SUB_TASKS_SKIPPED,      subTasksSkipped.get());
        m.put(SUB_TASKS_MEASURED,     subTasksMeasured.get());
        m.put(SUB_TASK_STEPS_TOTAL,   subTaskStepsTotal.get());
        m.put(SUB_TASK_STEPS_MAX,     subTaskStepsMax.get());
        m.put(SUB_TASK_REPLANS_TOTAL, subTaskReplansTotal.get());
        m.put(SUB_TASK_REPLANS_MAX,   subTaskReplansMax.get());
        // R420u (B28): the DERIVED gauges. ★ THE RATIOS ARE COMPUTED
        // HERE, NOT IN THE RENDERERS ★ "3 of 12 failed" is a division;
        // so is "4.6 steps per sub-task". `ratio` is the SAME safe
        // division the other two rates use (errorRate / cacheHitRate) —
        // 0.0 when the denominator is 0, and a renderer that wants to say
        // "no sub-task finished yet" says it by looking at the
        // denominator it already has, not by re-deriving the ratio.
        m.put(SUB_TASK_FAILURE_RATE, ratio(subTaskFailures.get(), subTasksEnded.get()));
        m.put(SUB_TASK_STEPS_AVG,     ratio(subTaskStepsTotal.get(), subTasksMeasured.get()));
        // R420r (B23): the memory-side compression gauge. ★ THE PAIR IS
        // THE POINT ★ "memoryCompressions: 3" says the memory side
        // compressed three times; "memoryModelSummaries: 0" says every
        // one of them was a placeholder line — a session that looks
        // busy and remembers nothing.
        m.put(MEMORY_COMPRESSIONS,       memoryCompressions.get());
        m.put(MEMORY_MODEL_SUMMARIES,    memoryModelSummaries.get());
        m.put(MEMORY_TAG_ONLY_FALLBACKS, memoryTagOnlyFallbacks.get());
        // R469 (B21 follow-up): the MEMORY side's fidelity gauge. ★ THE
        // PAIR IS THE POINT, AND IT IS NOT THE TRANSCRIPT SIDE'S PAIR ★
        // "memoryCompressions: 3" says the memory side compressed three
        // times; "memoryModelSummaries: 0" says every one of them was a
        // placeholder line; and NEITHER says what the summaries KEPT.
        // "memoryFidelityProbes: 3" + "lastMemoryFidelityScore: 0.42"
        // does. ★ NOT THE TRANSCRIPT SIDE'S GAUGE ★ that one is
        // `fidelityProbes` / `lastFidelityScore`, and it is a MODEL
        // probe: it asks whether a summary could be turned back into the
        // original. This one is the memory side's retention rate over
        // identity tokens — deterministic, measured on every compression,
        // no model call ⇒ it answers "this round", which is the question
        // the model probe cannot.
        m.put("memoryFidelityProbes",    memoryFidelityProbes.get());
        m.put("lastMemoryFidelityScore", lastMemoryFidelityScore.get() / 1000.0);
        return m;
    }

    /** Compute ratio (numerator / denominator) safely. Returns 0
     *  when denominator is 0. */
    private static double ratio(long n, long d) {
        return d <= 0 ? 0.0 : (double) n / (double) d;
    }
}
