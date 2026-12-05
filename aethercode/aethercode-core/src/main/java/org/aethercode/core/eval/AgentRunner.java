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

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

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
 * ledger, its own metrics, an allow-all permission policy (eval
 * mode has no human to answer a prompt) and — deliberately — <b>no
 * tools</b>, so an eval run cannot touch the workspace.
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
 *     .run(req, runIdx, maxCostUsd, maxLatencyMs);
 * }</pre>
 */
public final class AgentRunner {

    /** the SESSION engine — used for its chat client, not run on. */
    private final QueryEngine engine;
    /** where the eval run's working directory points (tools are off). */
    private final Path cwd;
    /** the prompt the run uses; null falls back to the eval default. */
    private final String evalSystemPrompt;
    /** the judge, if the daemon has one; null means "no judge here". */
    private final LlmClient judgeClient;

    private AgentRunner(Builder b) {
        this.engine = b.engine;
        this.cwd = b.cwd;
        this.evalSystemPrompt = b.evalSystemPrompt;
        this.judgeClient = b.judgeClient;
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
        EvalEngines.EvalEngine eval = EvalEngines.forRun(
                engine == null ? null : engine.chatClient(),
                req.id + "-" + runIdx,
                cwd,
                evalSystemPrompt);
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
            return new EvalResult(
                    req.id, runIdx, output.toString(),
                    List.of(),
                    d.usd,
                    d.in, d.out,
                    elapsed,
                    t.getClass().getSimpleName() + ": " + t.getMessage(),
                    Map.of());
        }

        Delta d = computeDelta(ledger, snap);
        long elapsed = System.currentTimeMillis() - start;

        Map<String, Object> meta = new java.util.LinkedHashMap<>();
        meta.put("event_log", debugEvents.toString());
        meta.put("eval_session_id", "eval-" + req.id + "-" + runIdx);
        // R419u: the run's OWN metrics. The eval used to have no
        // counters at all — it read none of the session's, and it had
        // none of its own — so "how many sub-tasks did this run
        // spawn" had no answer on the eval side. Now the run carries
        // its own set (still zero for sub-tasks, because the eval
        // engine is given no tools; but the counters are THERE, and
        // they will move the moment it gets a confined tool pool).
        meta.put("metrics", eval.metrics.snapshot());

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
        // eval engine's live hook seam. It is empty today (the eval
        // engine is given no tools), but it is empty because
        // nothing ran — not because nothing was listening.
        List<Map<String, Object>> trace = eval.recorder.snapshotTrace();
        Verdict verdict = judge(req, output.toString(), trace);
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
     * <p>★ WHY A CHECK WITH NO SIGNAL IS NOT SATISFIED ★ the
     * runner offers no tools (see {@link EvalEngines}), so the
     * trace is empty and every trace-based check has nothing to
     * look at. A check that could not be observed is not a check
     * that passed — see {@link DeterministicEvaluator} for the
     * three-state answer.
     *
     * @return the verdict, or null when the daemon does not judge
     *         this scoring method
     */
    private Verdict judge(EvalRequest req, String output,
                           List<Map<String, Object>> trace) {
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
                new DeterministicEvaluator().evaluate(req, output, trace);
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
        private Path cwd = Path.of("");
        private String evalSystemPrompt;
        private LlmClient judgeClient;

        public Builder engine(QueryEngine e) { this.engine = e; return this; }
        /** the working directory the run points at. */
        public Builder cwd(Path p) { this.cwd = p == null ? Path.of("") : p; return this; }
        /** the prompt the run uses; null falls back to the eval default. */
        public Builder evalSystemPrompt(String p) { this.evalSystemPrompt = p; return this; }
        /** the judge. Without one, an {@code llm-judge} request gets no verdict. */
        public Builder judgeClient(LlmClient c) { this.judgeClient = c; return this; }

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
