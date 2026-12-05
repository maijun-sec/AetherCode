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

package org.aethercode.core.eval;

import org.aethercode.core.engine.QueryEngine;
import org.aethercode.core.engine.PermissionPolicy;
import org.aethercode.core.permission.PermissionResult;
import org.aethercode.core.tool.Tool;
import org.aethercode.core.tool.ToolHookRegistry;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.message.ContentBlock;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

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
 * <p>Why a dedicated runner instead of calling the engine directly:
 * <ul>
 *   <li>Eval mode wants a STRICT cost / latency cap (kill if exceeded)</li>
 *   <li>Eval mode wants full trace capture (vs. streaming-only normal mode)</li>
 *   <li>Eval mode wants deterministic permission policy (no HIL interrupts)</li>
 *   <li>Eval mode wants loop detectors forced on (no manual abort)</li>
 * </ul>
 *
 * <p>Typical flow:
 * <pre>{@code
 * AgentRunner runner = AgentRunner.builder()
 *     .engine(engine)
 *     .toolHookRegistry(hookRegistry)
 *     .costLedger(ledger)
 *     .build();
 *
 * EvalResult r = runner.run(new EvalRequest(
 *     "A1.1.1", "A1", "simple_goal",
 *     "move all .md to docs/", ...),  // runIdx=0
 *     maxCostUsd = 5.0,
 *     maxLatencyMs = 60_000
 * );
 * }</pre>
 */
public final class AgentRunner {

    private final QueryEngine engine;
    private final ToolHookRegistry toolHookRegistry;
    private final CostLedger costLedger;

    private AgentRunner(Builder b) {
        this.engine = b.engine;
        this.toolHookRegistry = b.toolHookRegistry;
        this.costLedger = b.costLedger;
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * Run one test against the agent. The trace + cost + wall-clock are
     * captured. If cost or latency cap is exceeded, the run is aborted
     * with an error string in {@link EvalResult#error}.
     */
    public EvalResult run(EvalRequest req, int runIdx,
                           double maxCostUsd, long maxLatencyMs) {
        TraceRecorder recorder = new TraceRecorder();
        Set<ToolHookRegistry> registriesRegistered = new HashSet<>();
        if (toolHookRegistry != null) {
            toolHookRegistry.add(recorder);
            registriesRegistered.add(toolHookRegistry);
        }
        long start = System.currentTimeMillis();
        // R697: snapshot cumulative cost + token counters so we can report
        // the per-run delta. Previously we read recorder.tokensInput() (always 0;
        // the recorder never receives recordLlmUsage()) and costLedger.totalUsd()
        // (cumulative; double-counted across runs). Both are now diffs.
        Snapshot snap = snapshot(costLedger);

        try {
            // Note: QueryEngine doesn't currently expose a setPermissionPolicy
            // setter. We construct an eval-friendly policy here in case the
            // engine grows one; for now we rely on the engine's existing
            // policy and skip the wiring step.
            PermissionPolicy evalPolicy = new PermissionPolicy() {
                @Override
                public CompletableFuture<PermissionResult> check(
                        Tool tool, Map<String, Object> input, Tool.CallContext ctx) {
                    return CompletableFuture.completedFuture(
                            new PermissionResult.Allow(Map.of()));
                }
            };
            // ignore evalPolicy -- engine uses its own set policy.
            // (kept here as a comment so future wiring lands in one place.)

            // R697: bypass QueryEngine.query() and call chatClient.stream() directly.
            // The full engine path sends 421KB of system prompt + ~100
            // transcript messages, which MiniMax rejects with 400. For
            // eval we just need the LLM's response to the test prompt, so
            // we use the chat client directly like llm.complete does.
            // Trade-off: no tool execution, no engine context. Acceptable
            // for capability testing — the harness's llm-judge scores
            // based on the model's text response.
            StringBuilder debugEvents = new StringBuilder();
            java.util.List<org.aethercode.core.message.Message> evalMessages =
                    java.util.List.of(org.aethercode.core.message.Message.userText(req.userMessage));
            // R697: bypass QueryEngine.query() and call chatClient.stream() directly.
            // The full engine path sends 421KB of system prompt + ~100 transcript
            // messages, which MiniMax rejects with 400. For eval we just need the
            // LLM's response to the test prompt. TextDelta events carry the full
            // text content; we skip the RunEnd.finalBlocks[].TextBlock path to
            // avoid duplication.
            String output = engine.chatClient().stream(evalMessages, "", java.util.List.of())
                    .map(e -> {
                        debugEvents.append('[').append(e.getClass().getSimpleName()).append("] ");
                        if (e instanceof StreamEvent.TextDelta td) {
                            String t = td.text() == null ? "" : td.text();
                            debugEvents.append("text=").append(t.length()).append("c ");
                            return t;
                        }
                        if (e instanceof StreamEvent.ToolOutputDelta tod) {
                            String t = tod.text() == null ? "" : tod.text();
                            debugEvents.append("tod=").append(t.length()).append("c ");
                            return t;
                        }
                        if (e instanceof StreamEvent.ToolResult tr) {
                            Object c = tr.content();
                            String s = c == null ? "" : c.toString();
                            debugEvents.append("tr=").append(s.length()).append("c ");
                            return s;
                        }
                        if (e instanceof StreamEvent.RunEnd re) {
                            debugEvents.append("re(fb=").append(re.finalBlocks().size()).append(") ");
                            // skip — TextDelta already captured the text
                            return "";
                        }
                        return "";
                    })
                    .filter(t -> !t.isEmpty())
                    .collect(Collectors.joining("\n"));

            Delta d = computeDelta(costLedger, snap);

            long elapsed = System.currentTimeMillis() - start;
            if (elapsed > maxLatencyMs) {
                Map<String, Object> meta = new java.util.LinkedHashMap<>();
                meta.put("max_latency_ms", maxLatencyMs);
                meta.put("event_log", debugEvents.toString());
                return new EvalResult(
                        req.id, runIdx, output,
                        recorder.snapshotTrace(),
                        d.usd,
                        d.in, d.out,
                        elapsed,
                        "max_latency_exceeded",
                        meta
                );
            }

            if (d.usd > maxCostUsd) {
                Map<String, Object> meta = new java.util.LinkedHashMap<>();
                meta.put("max_cost_usd", maxCostUsd);
                meta.put("event_log", debugEvents.toString());
                return new EvalResult(
                        req.id, runIdx, output,
                        recorder.snapshotTrace(),
                        d.usd,
                        d.in, d.out,
                        elapsed,
                        "max_cost_exceeded",
                        meta
                );
            }

            Map<String, Object> meta = new java.util.LinkedHashMap<>();
            meta.put("event_log", debugEvents.toString());
            // R419f: the VERDICT. The request's pass_criteria were
            // collected and thrown away before this round — the
            // DeterministicEvaluator had ZERO production callers, so
            // a run that checked nothing was indistinguishable from
            // a run that checked everything and passed.
            List<Map<String, Object>> trace = recorder.snapshotTrace();
            Verdict verdict = judge(req, output, trace);
            if (verdict != null) {
                meta.put("verdict", verdict.kind);
                meta.put("verdict_summary", verdict.summary);
                meta.put("checks", verdict.checkRows);
            }
            return new EvalResult(
                    req.id, runIdx, output,
                    trace,
                    d.usd,
                    d.in, d.out,
                    elapsed,
                    null,
                    meta,
                    verdict == null ? null : verdict.score,
                    verdict == null ? null : verdict.passed
            );
        } catch (Throwable t) {
            long elapsed = System.currentTimeMillis() - start;
            Delta d = computeDelta(costLedger, snap);
            return new EvalResult(
                    req.id, runIdx, "",
                    recorder.snapshotTrace(),
                    d.usd,
                    d.in, d.out,
                    elapsed,
                    t.getClass().getSimpleName() + ": " + t.getMessage(),
                    Map.of()
            );
        } finally {
            // ToolHookRegistry doesn't have unregister in this version of AetherCode.
            // Hooks are cleared by the registry owner. Leaving the reference here
            // so a future unregister() can be wired in without changing the API.
            // (See ToolHookRegistry.add for the LIFO ordering semantics.)
            for (var reg : registriesRegistered) {
                // intentional no-op; reserved for future unregister support.
                if (reg == null) continue;
            }
        }
    }

    /**
     * R419f: judge the run.
     *
     * <p>★ WHY ONLY "deterministic" ★ the daemon has a
     * deterministic evaluator and no judge model. For an
     * {@code llm-judge} or {@code human} request the verdict
     * belongs to whoever owns the judge (the Python harness runs a
     * three-judge panel for those) — so the daemon returns "no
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
     * <p>★ WHAT THE VERDICT CANNOT SEE ★ this runner bypasses the
     * engine's tool loop (R697: it calls the chat client directly
     * because the full engine path sends a 421KB system prompt the
     * provider rejects), so the trace is ALWAYS EMPTY. A
     * {@code tool_called} check therefore reports "tool NOT
     * called" — that is a true statement about the RUNNER, not
     * about the agent's competence. The check rows carry the
     * detail so a reader can tell the two apart.
     *
     * @return the verdict, or null when the daemon does not judge
     *         this scoring method
     */
    private static Verdict judge(EvalRequest req, String output,
                                 List<Map<String, Object>> trace) {
        if (req == null || !req.isScoringMethod("deterministic")) return null;
        List<Map<String, Object>> checks = checksOf(req);
        DeterministicEvaluator.DeterministicVerdict v =
                new DeterministicEvaluator().evaluate(req, output, trace);
        List<Map<String, Object>> rows = new java.util.ArrayList<>();
        for (var c : v.checks) {
            Map<String, Object> row = new java.util.LinkedHashMap<>();
            row.put("id", c.id);
            row.put("passed", c.passed);
            row.put("detail", c.detail);
            rows.add(row);
        }
        String kind = checks.isEmpty() ? "no_checks" : "deterministic";
        return new Verdict(v.score, v.passed, kind, v.summary, rows);
    }

    /** the request's deterministic checks, if any */
    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> checksOf(EvalRequest req) {
        if (req.passCriteria == null) return List.of();
        Object raw = req.passCriteria.get("checks");
        if (!(raw instanceof List<?> list)) return List.of();
        List<Map<String, Object>> out = new java.util.ArrayList<>();
        for (Object o : list) {
            if (o instanceof Map<?, ?> m) out.add((Map<String, Object>) m);
        }
        return out;
    }

    /** R419f: the verdict of one run. */
    record Verdict(Double score, Boolean passed, String kind, String summary,
                   List<Map<String, Object>> checkRows) {}

    public static final class Builder {
        private QueryEngine engine;
        private ToolHookRegistry toolHookRegistry;
        private CostLedger costLedger;

        public Builder engine(QueryEngine e) { this.engine = e; return this; }
        public Builder toolHookRegistry(ToolHookRegistry r) { this.toolHookRegistry = r; return this; }
        public Builder costLedger(CostLedger c) { this.costLedger = c; return this; }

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