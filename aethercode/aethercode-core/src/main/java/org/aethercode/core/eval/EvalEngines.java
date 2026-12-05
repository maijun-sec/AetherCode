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

import org.aethercode.core.app.AppState;
import org.aethercode.core.cost.CostTracker;
import org.aethercode.core.engine.PermissionPolicy;
import org.aethercode.core.engine.QueryEngine;
import org.aethercode.core.engine.StreamingToolExecutor;
import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.metrics.MetricsCollector;
import org.aethercode.core.permission.PermissionResult;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * R419u: the DEDICATED engine one eval run executes on.
 *
 * <p>★ WHY A SEPARATE ENGINE ★ before this round the eval runner
 * called {@code engine.chatClient().stream(...)} directly. Three
 * things were wrong with that, and all three were invisible from
 * the outside:
 *
 * <ol>
 *   <li><b>The cost was always zero.</b> The engine's LLM runtime
 *       is what calls {@code costTracker.record(...)}; a direct
 *       chat-client call never reaches it, so the eval's
 *       {@code costUsd} and token counts were structurally 0. A
 *       cost cap computed from that number could never fire.</li>
 *   <li><b>It was not the agent.</b> No system prompt, no tool
 *       loop, no loop detector, no turn limit — the eval measured
 *       a bare text completion and called it an agent run.</li>
 *   <li><b>It could have polluted the session.</b> Running the
 *       eval on the live engine would have written the eval's
 *       prompt into the user's transcript. So the eval needs its
 *       own engine, not the session's.</li>
 * </ol>
 *
 * <p>★ WHAT THIS BUILDS ★ a {@link QueryEngine} with its own
 * {@link AppState} (its own session id, so the cost is attributed
 * to the eval run and not to the user's session), its own
 * {@link CostTracker}, its own {@link MetricsCollector}, and an
 * allow-all {@link PermissionPolicy} (eval mode must never block
 * on a human — there is nobody to answer the prompt).
 *
 * <p>★ WHY THE TOOL POOL IS EMPTY ★ the eval engine is offered
 * NO tools. That is a deliberate safety boundary, not an
 * oversight: the eval RPC is reachable by whoever can reach the
 * daemon, and a run that can call tools can touch the user's
 * files. With an empty pool the model cannot call anything, so an
 * eval run cannot damage the workspace.
 *
 * <p>The price of that boundary is that the trace is empty, so
 * every trace-based check has no signal. That is now reported
 * honestly (a check with no signal is not a satisfied check — see
 * {@link DeterministicEvaluator}) instead of silently passing.
 * Giving evals a real, confined tool pool is the follow-up.
 */
public final class EvalEngines {

    /**
     * The system prompt an eval run uses when the caller supplies
     * none. Deliberately short: the eval measures the agent's
     * answer to one prompt, and a 400 KB prompt is a fact about
     * the prompt, not about the agent.
     */
    public static final String DEFAULT_EVAL_SYSTEM_PROMPT =
            "You are an agent under evaluation. Complete the user's task. "
            + "Answer with the result only.";

    private EvalEngines() {}

    /**
     * The deterministic permission policy: every tool call is
     * allowed. Eval mode has no human to answer a permission
     * prompt, so a blocking policy would hang the run rather
     * than judge it.
     */
    public static PermissionPolicy allowAllPolicy() {
        return (tool, input, ctx) -> CompletableFuture.completedFuture(
                new PermissionResult.Allow(Map.of()));
    }

    /** One eval run's engine plus the ledgers that belong to it. */
    public static final class EvalEngine {
        /** the engine the run executes on. */
        public final QueryEngine engine;
        /** the run's OWN cost ledger — the session's is untouched. */
        public final CostTracker costTracker;
        /** the run's OWN metrics — the session's is untouched. */
        public final MetricsCollector metrics;
        /**
         * R419u: the run's tool-call recorder. It is installed on the
         * executor's live hook seam, so the trace is written by the
         * same machinery that executes tools — not by a registry that
         * nothing reads.
         */
        public final TraceRecorder recorder;

        EvalEngine(QueryEngine engine, CostTracker costTracker,
                   MetricsCollector metrics, TraceRecorder recorder) {
            this.engine = engine;
            this.costTracker = costTracker;
            this.metrics = metrics;
            this.recorder = recorder;
        }
    }

    /**
     * Build the engine for one eval run.
     *
     * @param client       the chat client to run on (usually the
     *                     session's, so the eval uses the same
     *                     model the user is paying for)
     * @param runKey       identifies the run; it lands in the
     *                     session id, which is where the cost is
     *                     attributed
     * @param cwd          the working directory for the run
     * @param systemPrompt the prompt to run with; null falls back
     *                     to {@link #DEFAULT_EVAL_SYSTEM_PROMPT}
     */
    public static EvalEngine forRun(ChatClient client, String runKey,
                                    Path cwd, String systemPrompt) {
        AppState state = new AppState(
                "eval-" + (runKey == null || runKey.isBlank() ? "run" : runKey),
                cwd == null ? Path.of("") : cwd);
        // ★ THE TOOL POOL STAYS EMPTY ★ see the class comment: an
        // eval run must not be able to touch the workspace. The
        // pool is populated by the constructor; nothing adds to it.
        PermissionPolicy policy = allowAllPolicy();
        CostTracker tracker = new CostTracker();
        MetricsCollector metrics = new MetricsCollector();
        TraceRecorder recorder = new TraceRecorder();
        StreamingToolExecutor exec = new StreamingToolExecutor(policy, 1);
        exec.withMetricsCollector(metrics);
        // ★ THE RECORDER LISTENS TO THE LIVE SEAM ★ the executor
        // reads HookBridge, so the recorder is installed there. (The
        // old ToolHookRegistry path is read by nothing — a recorder
        // wired to it records nothing, forever.)
        org.aethercode.core.engine.StreamingToolExecutor.HookBridge bridge =
                recorder.asHookBridge();
        exec.withPreHook(bridge);
        exec.withPostHook(bridge);
        QueryEngine engine = new QueryEngine(
                state,
                client,
                policy,
                systemPrompt == null || systemPrompt.isBlank()
                        ? DEFAULT_EVAL_SYSTEM_PROMPT : systemPrompt,
                m -> { },
                metrics,
                tracker,
                exec,
                null,
                null);
        return new EvalEngine(engine, tracker, metrics, recorder);
    }
}
