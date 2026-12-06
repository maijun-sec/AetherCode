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

package org.aethercode.evals.ci;

import org.aethercode.core.app.AppState;
import org.aethercode.core.cost.CostTracker;
import org.aethercode.core.engine.PermissionPolicy;
import org.aethercode.core.engine.QueryEngine;
import org.aethercode.core.engine.StreamingToolExecutor;
import org.aethercode.core.eval.AgentRunner;
import org.aethercode.core.eval.EvalRequest;
import org.aethercode.core.eval.EvalResult;
import org.aethercode.core.eval.ScoreAggregator;
import org.aethercode.core.permission.PermissionResult;
import org.aethercode.core.tool.Tool;
import org.aethercode.tools.StandardTools;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * R420i: THE RUNNER — THE SUITE, EXECUTED FOR REAL.
 *
 * <p>★ WHAT "REALLY RUNS" MEANS HERE ★ every task goes through the
 * same path a user session does:
 *
 * <ol>
 *   <li>the product's own {@link QueryEngine} runs the turn;</li>
 *   <li>the tool call is dispatched by the product's own
 *       {@link StreamingToolExecutor};</li>
 *   <li>the permission gate is the eval sandbox's own policy — the
 *       same one the daemon uses for an {@code eval/run} RPC;</li>
 *   <li>the tool that runs is the PRODUCT's tool (the file tools
 *       from {@link StandardTools}), not a stand-in;</li>
 *   <li>the verdict comes from the product's own
 *       {@code DeterministicEvaluator}, over the real trace and the
 *       real sandbox filesystem;</li>
 *   <li>the score comes from the product's own
 *       {@link ScoreAggregator}.</li>
 * </ol>
 *
 * <p>⇒ the ONLY thing that is not the product is the model's choice,
 * and that is scripted. A replay of a recorded baseline cannot tell
 * any of this apart from a working build — which is why the replay
 * was not a gate.
 */
public final class CiSuiteRunner {

    private final double maxCostUsd;
    private final long maxLatencyMs;
    private final List<Tool> toolPool;

    public CiSuiteRunner() {
        this(5.0, 60_000L, StandardTools.all());
    }

    public CiSuiteRunner(double maxCostUsd, long maxLatencyMs, List<Tool> toolPool) {
        this.maxCostUsd = maxCostUsd;
        this.maxLatencyMs = maxLatencyMs;
        this.toolPool = toolPool == null ? List.of() : List.copyOf(toolPool);
    }

    /** Run every task of the suite and aggregate the results. */
    public Outcome run(CiSuite suite) {
        List<EvalResult> results = new ArrayList<>();
        for (CiSuite.Task task : suite.tasks()) {
            results.add(runTask(task));
        }
        ScoreAggregator.EvalReport report =
                new ScoreAggregator().aggregate(results, Map.of());
        return new Outcome(results, report);
    }

    /** Run one task. */
    public EvalResult runTask(CiSuite.Task task) {
        ScriptedChatClient client = new ScriptedChatClient(task.steps);
        EvalRequest req = new EvalRequest(
                task.id, task.category, task.id, task.description,
                task.userMessage, Map.of(), List.of(),
                task.passCriteria(), "deterministic", List.of(), 1);
        return AgentRunner.builder()
                .engine(sessionEngine(client))
                .toolPool(toolPool)
                .build()
                .run(req, 0, maxCostUsd, maxLatencyMs);
    }

    /**
     * The session engine the eval run borrows its chat client from.
     *
     * <p>★ WHY THE SESSION ENGINE IS SEPARATE ★ the eval run builds
     * its OWN engine (its own session id, its own cost ledger, its
     * own sandbox) — see {@code EvalEngines}. This one exists only
     * to carry the scripted client, so the session's own state is
     * never touched by the evaluation.
     */
    private static QueryEngine sessionEngine(ScriptedChatClient client) {
        AppState state = new AppState("ci-eval-session", Path.of(""));
        PermissionPolicy allowAll = (tool, input, ctx) ->
                CompletableFuture.completedFuture(new PermissionResult.Allow(Map.of()));
        StreamingToolExecutor exec = new StreamingToolExecutor(allowAll, 1);
        return new QueryEngine(state, client, allowAll,
                "You are an agent under evaluation.", m -> { },
                null, new CostTracker(), exec, null, null);
    }

    /** What a run of the suite produced. */
    public static final class Outcome {
        /** the raw per-task results. */
        public final List<EvalResult> results;
        /** the aggregated report (the daemon's own aggregator). */
        public final ScoreAggregator.EvalReport report;

        Outcome(List<EvalResult> results, ScoreAggregator.EvalReport report) {
            this.results = List.copyOf(results);
            this.report = report;
        }
    }
}
