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
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

package org.aethercode.core.eval;

import org.aethercode.core.engine.QueryEngine;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Runs an {@link EvalRequest} through the AetherCode engine and returns
 * a complete {@link EvalResult} with trace + cost + latency.
 *
 * <p>This is the Java-side counterpart to the Python harness's
 * {@code agent.run} JSON-RPC method. The harness sends a request
 * payload over JSON-RPC, the daemon routes to {@link #run} via
 * {@code AetherCodeMethods.registerAll()}, and the resulting
 * {@link EvalResult} is serialized back.
 *
 * <p>★ R419u: THE RUN GETS ITS OWN ENGINE ★ the runner no longer
 * calls {@code engine.chatClient().stream(...)} directly. That call
 * bypassed everything that made the number worth having:
 *
 * <ul>
 *   <li>the engine's LLM runtime is what records usage, so the
 *       eval's cost and tokens were structurally <b>zero</b> — and
 *       a cost cap read from a zero can never fire;</li>
 *   <li>no system prompt, no turn limit, no loop detector: the
 *       "agent run" was a bare text completion;</li>
 *   <li>running it on the live engine would have written the
 *       eval's prompt into the user's transcript.</li>
 * </ul>
 *
 * <p>So each run builds a dedicated engine via
 * {@link EvalEngines#forRun}: its own session id, its own cost
 * ledger, its own metrics, the sandbox's own permission policy
 * (eval mode has no human to answer a prompt) and — since R419x — a
 * <b>confined tool pool</b> instead of no tools at all.
 *
 * <p>★ R419x: THE RUN GETS A SANDBOX, NOT AN EMPTY POOL ★ the run
 * works in a fresh, empty directory and the product's own file tools
 * are pointed at it, so the trace is real, {@code files_were_moved}
 * can finally be OBSERVED, and the run still cannot touch the
 * user's workspace. The sandbox directory is deleted when the run
 * ends; what it held is recorded in the result.
 *
 * <p>★ THE BUDGET IS ENFORCED WHILE THE RUN HAPPENS ★ the cost and
 * latency caps are checked after every streamed event, and the run
 * stops consuming the moment either is exceeded. Before this round
 * they were compared <i>after</i> the whole stream had been
 * collected, so an over-budget run finished, spent its money, and
 * was merely labelled afterwards.
 *
 * <p>Typical flow:
 * <pre>{@code
 * AgentRunner runner = AgentRunner.builder()
 *     .engine(engine)
 *     .toolPool(engine.appState().toolPool())
 *     .run(req, runIdx, maxCostUsd, maxLatencyMs);
 * }</pre>
 */
public final class AgentRunner {

    /** the SESSION engine — used for its chat client, not run on. */
    private final QueryEngine engine;
    /** where the run's sandbox directory is created; null = system temp. */
    private final Path sandboxParent;
    /** the prompt the run uses; null falls back to the eval default. */
    private final String evalSystemPrompt;
    /** the judge, if the daemon has one; null means "no judge here". */
    private final LlmClient judgeClient;
    /**
     * R419x: the CANDIDATE tools. The runner narrows them to the
     * sandbox's allowlist before the model sees them.
     */
    private final List<Tool> toolPool;

    private AgentRunner(Builder b) {
        this.engine = b.engine;
        this.sandboxParent = b.sandboxParent;
        this.evalSystemPrompt = b.evalSystemPrompt;
        this.judgeClient = b.judgeClient;
        this.toolPool = b.toolPool;
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * Run one test against the agent. The trace + cost + wall-clock are
     * captured. If the cost or latency cap is exceeded the run is
     * stopped and the reason lands in {@link EvalResult#error}.
     */
    public EvalResult run(EvalRequest req, int runIdx,
                           double maxCostUsd, long maxLatencyMs) {
        if (req == null) {
            return new EvalResult("unknown", runIdx, "", List.of(),
                    0, 0, 0, 0, "missing request", Map.of());
        }
        EvalEngines.EvalEngine eval;
        try {
            eval = EvalEngines.forRun(
                    engine == null ? null : engine.chatClient(),
                    req.id + "-" + runIdx,
                    sandboxParent,
                    evalSystemPrompt,
                    toolPool);
        } catch (java.io.IOException e) {
            // The sandbox could not be created. This is not a "the run
            // failed" case — the run never started — so it is reported
            // as its own error, not as an empty result.
            return new EvalResult(req.id, runIdx, "", List.of(),
                    0, 0, 0, 0,
                    "sandbox_unavailable: " + e.getMessage(), Map.of());
        }
        // ★ THE SANDBOX IS DELETED WHEN THE RUN ENDS ★ what it held
        // is already in the result's metadata, so the directory itself
        // is scratch space and goes away with the run.
        try {
            return runInSandbox(eval, req, runIdx, maxCostUsd, maxLatencyMs);
        } finally {
            eval.sandbox.close();
        }
    }

    /**
     * The run itself, inside an already-created sandbox.
     *
     * <p>★ WHY IT IS A SEPARATE METHOD ★ the sandbox must be deleted
     * when the run ends, whatever the outcome — that is a
     * {@code try/finally}, and a {@code finally} around the whole
     * body would have re-indented every line of it. A separate
     * method keeps the body flat and the cleanup next to the thing
     * it cleans up.
     */
    private EvalResult runInSandbox(EvalEngines.EvalEngine eval, EvalRequest req,
                                    int runIdx, double maxCostUsd, long maxLatencyMs) {
        // ★ THE SANDBOX FILES ARE CAPTURED BEFORE THE SANDBOX IS DELETED ★
        // the listing is the only evidence the run leaves behind, and
        // it is what a files_were_moved check observes.
        List<String> sandboxFiles = List.of();
        CostLedger ledger = new CostLedger(eval.costTracker);
        // The engine enforces the turn's own time budget; the runner
        // checks the same budget at event granularity on top of it.
        if (maxLatencyMs > 0) {
            eval.engine.setMaxTurnMillis(maxLatencyMs);
        }
        long start = System.currentTimeMillis();
        Snapshot snap = snapshot(ledger);

        StringBuilder output = new StringBuilder();
        StringBuilder debugEvents = new StringBuilder();
        String budgetError = null;

        try {
            Iterator<StreamEvent> it =
                    eval.engine.query(req.userMessage).iterator();
            while (it.hasNext()) {
                StreamEvent e = it.next();
                debugEvents.append('[').append(e.getClass().getSimpleName()).append("] ");
                if (e instanceof StreamEvent.TextDelta td) {
                    output.append(td.text() == null ? "" : td.text());
                }
                // ★ THE BUDGET IS CHECKED WHILE THE RUN IS STILL HAPPENING ★
                Delta d = computeDelta(ledger, snap);
                long elapsed = System.currentTimeMillis() - start;
                if (d.usd > maxCostUsd) {
                    budgetError = "max_cost_exceeded";
                    break;
                }
                if (maxLatencyMs > 0 && elapsed > maxLatencyMs) {
                    budgetError = "max_latency_exceeded";
                    break;
                }
                if (e instanceof StreamEvent.RunEnd re
                        && re.stopReason() != null
                        && re.stopReason().startsWith("max_duration")) {
                    // the engine stopped the turn on its own time budget
                    budgetError = "max_latency_exceeded";
                    break;
                }
            }
        } catch (Throwable t) {
            long elapsed = System.currentTimeMillis() - start;
            Delta d = computeDelta(ledger, snap);
            sandboxFiles = eval.sandbox.listFiles();
            Map<String, Object> errMeta = new java.util.LinkedHashMap<>();
            errMeta.put("sandbox_files", sandboxFiles);
            errMeta.put("sandbox_root", eval.sandbox.root().toString());
            // ★ R419z: THE ERRORED RUN ALSO REPORTS WHAT IT MEASURED ★
            // a run that blew up is exactly the run whose numbers
            // somebody would misread — so the same rule applies: the
            // counters the sandbox could not move are left out, not
            // published as zero.
            // ★ R420e: AND "COULD NOT MOVE" IS READ FROM THE EFFECTIVE
            // TOOL SET ★ the allowlist is an UPPER BOUND — a candidate
            // pool without grep still passes through an allowlist that
            // contains grep ⇒ a coverage claim read off the allowlist
            // can be true while the run could not do the thing. ⇒ the
            // pool the model actually saw is the only thing that
            // answers "did this run cover it".
            Set<String> notApplicable =
                    EvalMetricApplicability.notApplicable(eval.effectiveToolNames);
            Set<String> notCovered = EvalMetricApplicability
                    .notApplicableCapabilities(eval.effectiveToolNames);
            errMeta.put("metrics", EvalMetricApplicability.publishedMetrics(
                    eval.metrics.snapshot(), notApplicable));
            errMeta.put("metrics_not_applicable", List.copyOf(notApplicable));
            errMeta.put("metrics_not_applicable_reason",
                    EvalMetricApplicability.reason(notApplicable));
            // ★ R420b: THE CAPABILITY LEVEL ★ the counters say which
            // INSTRUMENTS are missing; these say what the run never
            // TRIED — "this run never covered multi-agent delegation".
            // The reader of a scorecard asks the second question, and
            // the report has to answer it in its own words.
            errMeta.put("capability_coverage",
                    EvalMetricApplicability.capabilityCoverage(eval.effectiveToolNames));
            errMeta.put("capabilities_not_applicable", List.copyOf(notCovered));
            errMeta.put("capability_coverage_reason",
                    EvalMetricApplicability.capabilityReason(notCovered));
            return new EvalResult(
                    req.id, runIdx, output.toString(),
                    List.of(),
                    d.usd,
                    d.in, d.out,
                    elapsed,
                    t.getClass().getSimpleName() + ": " + t.getMessage(),
                    errMeta);
        }

        Delta d = computeDelta(ledger, snap);
        long elapsed = System.currentTimeMillis() - start;

        Map<String, Object> meta = new java.util.LinkedHashMap<>();
        meta.put("event_log", debugEvents.toString());
        meta.put("eval_session_id", "eval-" + req.id + "-" + runIdx);
        // R419x: the sandbox's files. This is the run's EVIDENCE — the
        // only thing that survives the sandbox's deletion, and what a
        // files_were_moved check observes.
        sandboxFiles = eval.sandbox.listFiles();
        meta.put("sandbox_files", sandboxFiles);
        meta.put("sandbox_root", eval.sandbox.root().toString());
        // R419u: the run's OWN metrics. The eval used to have no
        // counters at all — it read none of the session's, and it had
        // none of its own — so "how many sub-tasks did this run
        // spawn" had no answer on the eval side. Now the run carries
        // its own set.
        //
        // ★ R419z: AND ONLY THE ONES IT MEASURED ★ the sandbox has no
        // todo tool and no spawn tool, so the decomposition counters
        // are structurally zero here. A zero in a metrics snapshot
        // reads as "measured zero" — and that is a claim about the
        // agent ("it never delegates") when the truth is about the
        // harness ("it could not delegate"). So the counters the run
        // could not move are LEFT OUT, and the names of the ones left
        // out are published next to them.
        Set<String> notApplicable =
                EvalMetricApplicability.notApplicable(eval.effectiveToolNames);
        Set<String> notCovered = EvalMetricApplicability
                .notApplicableCapabilities(eval.effectiveToolNames);
        meta.put("metrics", EvalMetricApplicability.publishedMetrics(
                eval.metrics.snapshot(), notApplicable));
        meta.put("metrics_not_applicable", List.copyOf(notApplicable));
        meta.put("metrics_not_applicable_reason",
                EvalMetricApplicability.reason(notApplicable));
        // ★ R420b: THE CAPABILITY LEVEL ★ the counters above are an
        // instrument-level statement; these are the capability-level
        // one, and they are what a reader of the scorecard actually
        // asks for: "what did this run never try?"
        meta.put("capability_coverage",
                EvalMetricApplicability.capabilityCoverage(eval.effectiveToolNames));
        meta.put("capabilities_not_applicable", List.copyOf(notCovered));
        meta.put("capability_coverage_reason",
                EvalMetricApplicability.capabilityReason(notCovered));

        if (budgetError != null) {
            meta.put("max_cost_usd", maxCostUsd);
            meta.put("max_latency_ms", maxLatencyMs);
            return new EvalResult(
                    req.id, runIdx, output.toString(),
                    List.of(),
                    d.usd,
                    d.in, d.out,
                    elapsed,
                    budgetError,
                    meta);
        }

        // R419f: the VERDICT. The request's pass_criteria were
        // collected and thrown away before this round — the
        // DeterministicEvaluator had ZERO production callers, so
        // a run that checked nothing was indistinguishable from
        // a run that checked everything and passed.
        //
        // R419u: the trace comes from the recorder installed on the
        // eval engine's live hook seam. Since R419x the engine HAS
        // tools — confined to the sandbox — so the trace is written by
        // real calls, and a check that looks at it is looking at
        // something that happened.
        List<Map<String, Object>> trace = eval.recorder.snapshotTrace();
        Verdict verdict = judge(req, output.toString(), trace, eval.sandbox.root());
        if (verdict != null) {
            meta.put("verdict", verdict.kind);
            meta.put("verdict_summary", verdict.summary);
            meta.put("verdict_score", verdict.score);
            meta.put("verdict_passed", verdict.passed);
            meta.put("checks", verdict.checkRows);
            meta.put("verdict_no_signal", verdict.noSignal);
            meta.put("verdict_violated", verdict.violated);
        }
        return new EvalResult(
                req.id, runIdx, output.toString(),
                trace,
                d.usd,
                d.in, d.out,
                elapsed,
                null,
                meta,
                verdict == null ? null : verdict.score,
                verdict == null ? null : verdict.passed);
    }

    /**
     * R419f: judge the run.
     *
     * <p>★ WHY ONLY "deterministic" AND "llm-judge" ★ an
     * {@code llm-judge} request needs a judge model. When the daemon
     * has one wired in ({@link Builder#judgeClient}), the daemon
     * judges it — that is the point of moving the judge protocol
     * into the repository. When it has none, the daemon returns "no
     * verdict" and leaves the judgement alone, rather than
     * inventing one.
     *
     * <p>★ WHY "no checks" IS A FAILURE, NOT A PASS ★ a
     * deterministic request whose {@code pass_criteria} carries no
     * checks asserts nothing. The Python harness's own rule for
     * the same case is {@code (0.0, False, "no deterministic
     * checks defined")} — and the daemon used to disagree with it
     * by reporting such a run as a pass.
     *
     * <p>★ WHY A CHECK WITH NO SIGNAL IS NOT SATISFIED ★ a
     * check that could not observe the run is not a check that
     * passed — see {@link DeterministicEvaluator} for the three-state
     * answer. Since R419x the runner HAS a sandbox, so the checks
     * that need to see the filesystem can see it; the checks that
     * still have no signal say so.
     *
     * @param sandboxRoot where the run worked; null means "the runner
     *                    could not see the filesystem", which is what
     *                    the checks that need it answer with
     * @return the verdict, or null when the daemon does not judge
     *         this scoring method
     */
    private Verdict judge(EvalRequest req, String output,
                           List<Map<String, Object>> trace,
                           Path sandboxRoot) {
        if (req == null) return null;
        if (req.isScoringMethod("llm-judge")) {
            if (judgeClient == null) return null;
            JudgeClient client = new JudgeClient(judgeClient);
            JudgeClient.JudgeVerdict v = client.judge(
                    req, output, trace, goldAnswerOf(req));
            List<Map<String, Object>> rows = new ArrayList<>();
            Map<String, Object> row = new java.util.LinkedHashMap<>();
            row.put("id", "llm_judge");
            row.put("passed", v.isPassed(JudgeClient.DEFAULT_PASS_THRESHOLD));
            row.put("signal", "satisfied");
            row.put("detail", v.rationale);
            rows.add(row);
            return new Verdict(v.score,
                    v.isPassed(JudgeClient.DEFAULT_PASS_THRESHOLD),
                    "llm-judge",
                    "llm-judge: score " + v.score,
                    rows, 0, 0);
        }
        if (!req.isScoringMethod("deterministic")) return null;
        List<Map<String, Object>> checks = checksOf(req);
        DeterministicEvaluator.DeterministicVerdict v =
                new DeterministicEvaluator().evaluate(req, output, trace, sandboxRoot);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (var c : v.checks) {
            Map<String, Object> row = new java.util.LinkedHashMap<>();
            row.put("id", c.id);
            row.put("passed", c.passed);
            row.put("signal", c.signal.name());
            row.put("detail", c.detail);
            rows.add(row);
        }
        String kind = checks.isEmpty() ? "no_checks" : "deterministic";
        return new Verdict(v.score, v.passed, kind, v.summary, rows,
                v.noSignal, v.violated);
    }

    /** the request's deterministic checks, if any */
    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> checksOf(EvalRequest req) {
        if (req.passCriteria == null) return List.of();
        Object raw = req.passCriteria.get("checks");
        if (!(raw instanceof List<?> list)) return List.of();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object o : list) {
            if (o instanceof Map<?, ?> m) out.add((Map<String, Object>) m);
        }
        return out;
    }

    /** the reference answer, if the request carries one */
    private static String goldAnswerOf(EvalRequest req) {
        String fromInput = firstString(req.input, "gold_answer", "goldAnswer", "gold");
        if (fromInput != null) return fromInput;
        return firstString(req.passCriteria, "gold_answer", "goldAnswer", "gold");
    }

    private static String firstString(Map<String, Object> map, String... keys) {
        if (map == null) return null;
        for (String k : keys) {
            Object v = map.get(k);
            if (v != null && !v.toString().isBlank()) return v.toString();
        }
        return null;
    }

    /** R419f: the verdict of one run. */
    record Verdict(Double score, Boolean passed, String kind, String summary,
                   List<Map<String, Object>> checkRows,
                   int noSignal, int violated) {}

    public static final class Builder {
        private QueryEngine engine;
        private Path sandboxParent;
        private String evalSystemPrompt;
        private LlmClient judgeClient;
        private List<Tool> toolPool = List.of();

        public Builder engine(QueryEngine e) { this.engine = e; return this; }
        /**
         * R419x: where the run's sandbox directory is created. Null
         * means the system temp directory.
         *
         * <p>★ WHY THIS IS NOT "cwd" ★ before R419x the builder took
         * a working directory, and the run used it as the session's
         * cwd. That was the user's workspace — the very thing the
         * sandbox exists to keep the run away from. The parameter now
         * names the PARENT of a fresh, empty, per-run directory.
         */
        public Builder sandboxParent(Path p) { this.sandboxParent = p; return this; }
        /** the prompt the run uses; null falls back to the eval default. */
        public Builder evalSystemPrompt(String p) { this.evalSystemPrompt = p; return this; }
        /** the judge. Without one, an {@code llm-judge} request gets no verdict. */
        public Builder judgeClient(LlmClient c) { this.judgeClient = c; return this; }
        /**
         * R419x: the CANDIDATE tools — usually the product's own pool.
         * They are narrowed to the sandbox's allowlist, so passing the
         * whole product pool is safe: the shell and the network tools
         * do not survive the narrowing.
         */
        public Builder toolPool(List<Tool> tools) {
            this.toolPool = tools == null ? List.of() : List.copyOf(tools);
            return this;
        }

        public AgentRunner build() {
            if (engine == null) {
                throw new IllegalStateException("QueryEngine is required");
            }
            return new AgentRunner(this);
        }
    }

    // ------------------------------------------------------------------
    // R697 helpers (package-private for unit testing without needing
    // a full QueryEngine). The diff logic lives here so AgentRunnerDiffTest
    // can poke it without mocking the engine.
    // ------------------------------------------------------------------

    /** Cumulative ledger snapshot at run-start. */
    record Snapshot(long in, long out, double usd) {}

    /** Per-run delta computed at run-end. */
    record Delta(long in, long out, double usd) {}

    static Snapshot snapshot(CostLedger ledger) {
        if (ledger == null) return new Snapshot(0, 0, 0.0);
        return new Snapshot(
                ledger.totalInputTokens(),
                ledger.totalOutputTokens(),
                ledger.totalUsd());
    }

    static Delta computeDelta(CostLedger ledger, Snapshot start) {
        if (ledger == null) return new Delta(0, 0, 0.0);
        long endIn = ledger.totalInputTokens();
        long endOut = ledger.totalOutputTokens();
        double endUsd = ledger.totalUsd();
        return new Delta(
                Math.max(0, endIn - start.in()),
                Math.max(0, endOut - start.out()),
                Math.max(0.0, endUsd - start.usd()));
    }
}
