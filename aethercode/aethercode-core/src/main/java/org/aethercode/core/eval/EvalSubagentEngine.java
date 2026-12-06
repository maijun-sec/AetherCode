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
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */

package org.aethercode.core.eval;

import org.aethercode.core.agent.Subagent;
import org.aethercode.core.app.AppState;
import org.aethercode.core.cost.CostTracker;
import org.aethercode.core.engine.QueryEngine;
import org.aethercode.core.engine.StreamingToolExecutor;
import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.metrics.MetricsCollector;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * R420e: THE SANDBOX'S OWN SUB-AGENT ENGINE — delegation without an escape
 * hatch.
 *
 * <p>★ WHY THIS CLASS EXISTS ★ the evaluation could not ask the multi-agent
 * question at all: its sandbox offered five file tools, so the run could
 * never delegate, and the report said so honestly
 * ({@code agent_delegation} was never covered). The fix is NOT to write a
 * second delegation tool — a second implementation of the same rule is a
 * rule that can drift, and worse, the evaluation would stop measuring the
 * product: it would be measuring a tool the daemon does not have.
 *
 * <p>★ SO THE PRODUCT'S OWN TOOL STAYS ★ the product's {@code AgentTool}
 * is the one the model calls, and it is the one that counts the spawn
 * ({@code subAgentsSpawned}, at the moment the child task really exists).
 * What it needs from the engine is a {@link Subagent.SubagentEngine} —
 * and that is what this class is. The product's tool asks the engine to
 * run the child; this engine runs the child <b>inside the sandbox</b>.
 *
 * <p>★ WHAT "CONFINED" MEANS, EXACTLY ★ four rules, all enforced here:
 *
 * <ul>
 *   <li><b>The child's tools are the PARENT'S OWN instances, filtered by
 *       name.</b> A role preset may narrow the child's tools; it may never
 *       introduce one the parent did not have, and the instances are the
 *       parent's — not the caller's. So the child's pool is a SUBSET of
 *       the parent's, by construction.</li>
 *   <li><b>The child's policy is the sandbox's policy</b> — the same
 *       allowlist and the same path rewriting. A child cannot write
 *       outside the sandbox, because "outside" is decided by the same
 *       rule that bounds the parent.</li>
 *   <li><b>The child's working directory is the sandbox root</b> — the
 *       same directory, so a relative path means the same thing in the
 *       child as in the parent.</li>
 *   <li><b>The child's ledgers are the parent's</b> — the same cost
 *       tracker, the same metrics collector, the same trace recorder. So
 *       a delegated turn costs the run what it cost, and the trace shows
 *       what the child did. (The product's own AgentTool counts the
 *       spawn itself, at the moment the child task exists.)</li>
 * </ul>
 *
 * <p>★ AND NO RECURSION ★ the child's executor gets NO sub-agent engine,
 * and the delegation tool is not in the child's pool at all — so a
 * delegated agent cannot delegate again. One level is enough to ask the
 * question ("did this run hand work to another agent?"), and it makes
 * the confinement provable by inspection instead of by a depth counter.
 *
 * <p>★ WHAT IT DOES NOT ANSWER ★ it does not make delegation
 * <i>appropriate</i> — only possible. Whether a run <b>should</b>
 * delegate is a question about the model, and the evaluation is the thing
 * that measures it.
 */
public final class EvalSubagentEngine implements Subagent.SubagentEngine {

    /** the chat client the child runs on. */
    private final ChatClient client;

    /** the sandbox that bounds the child. */
    private final EvalSandbox sandbox;

    /** the run's shared ledgers. */
    private final MetricsCollector metrics;
    private final CostTracker costTracker;
    private final TraceRecorder recorder;

    /** the system prompt the child runs with. */
    private final String systemPrompt;

    /** the parent's own tool instances — the child's pool is a subset of these. */
    private final List<Tool> parentTools;

    /** the session id the child runs under. */
    private final String sessionId;

    /**
     * the parent engine — the child inherits its turn budget, so a
     * delegation cannot buy the run more wall clock than the run had.
     */
    private final QueryEngine parent;

    /**
     * @param client       the chat client to run the child on
     * @param sandbox      the sandbox that bounds the child
     * @param metrics      the run's shared metrics collector
     * @param costTracker  the run's shared cost tracker
     * @param recorder     the run's shared trace recorder
     * @param systemPrompt the prompt the child runs with
     * @param parentTools  the parent's own tool instances
     * @param sessionId    the session id the child runs under
     * @param parent       the parent engine (for the turn budget)
     */
    public EvalSubagentEngine(ChatClient client, EvalSandbox sandbox,
                               MetricsCollector metrics, CostTracker costTracker,
                               TraceRecorder recorder, String systemPrompt,
                               List<Tool> parentTools, String sessionId,
                               QueryEngine parent) {
        this.client = client;
        this.sandbox = sandbox;
        this.metrics = metrics;
        this.costTracker = costTracker;
        this.recorder = recorder;
        this.systemPrompt = systemPrompt == null ? "" : systemPrompt;
        this.parentTools = parentTools == null ? List.of() : List.copyOf(parentTools);
        this.sessionId = sessionId == null ? "eval-sub" : sessionId;
        this.parent = parent;
    }

    @Override
    public Stream<StreamEvent> query(String task,
                                     ChatClient chatClientOverride,
                                     List<Tool> toolPoolOverride) {
        return query(task, chatClientOverride, toolPoolOverride, 1);
    }

    @Override
    public Stream<StreamEvent> query(String task,
                                     ChatClient chatClientOverride,
                                     List<Tool> toolPoolOverride,
                                     int subagentDepth) {
        ChatClient clientForChild = chatClientOverride != null ? chatClientOverride : client;

        // ★ THE CHILD'S POOL IS A SUBSET OF THE PARENT'S ★ the role
        // preset may narrow it; it may never widen it, and the
        // instances are the parent's own.
        List<Tool> childTools = subsetOfParent(toolPoolOverride);

        AppState childState = new AppState(sessionId + "-sub", sandbox.root());
        childState.toolPool().addAll(childTools);

        // ★ THE CHILD GETS THE SAME GATE ★ the same allowlist, the same
        // path rewriting, the same sandbox directory.
        StreamingToolExecutor exec = new StreamingToolExecutor(sandbox.policy(), 1);
        exec.withMetricsCollector(metrics);
        if (clientForChild != null) exec.withChatClient(clientForChild);
        // ★ THE CHILD'S TOOL CALLS LAND IN THE RUN'S TRACE ★ otherwise
        // the delegation would be invisible to every trace-based check —
        // and an invisible delegation is the same as no delegation.
        org.aethercode.core.engine.StreamingToolExecutor.HookBridge bridge =
                recorder.asHookBridge();
        exec.withPreHook(bridge);
        exec.withPostHook(bridge);
        // ★ NO SUB-AGENT ENGINE ON THE CHILD ★ the child cannot
        // delegate again, and the delegation tool is not in its pool at
        // all — so it is never even shown to the child's model.

        QueryEngine child = new QueryEngine(
                childState,
                clientForChild,
                sandbox.policy(),
                systemPrompt,
                m -> { },
                metrics,
                costTracker,
                exec,
                null,
                null);
        // ★ THE CHILD INHERITS THE PARENT'S TURN BUDGET ★ a delegation
        // must not buy the run more wall clock than the run had — the
        // cap the runner enforces has to mean the same thing for the
        // whole turn, delegation included.
        if (parent != null) child.setMaxTurnMillis(parent.maxTurnMillis());
        return child.query(task == null ? "" : task);
    }

    @Override
    public void recordSubagentUsage(int inputTokens, int outputTokens) {
        if (metrics != null) {
            // The child's usage flows through its own engine, but the
            // single-shot path calls the chat client directly — so the
            // numbers are recorded here when the product reports them.
            metrics.addTokens(inputTokens, outputTokens);
        }
    }

    @Override
    public String sessionId() {
        return sessionId;
    }

    @Override
    public List<Tool> tools() {
        return parentTools;
    }

    /**
     * The parent's own tools, restricted to the names the caller asked
     * for — and never including the delegation tool.
     *
     * @param requested the names the caller asked for; null means "the
     *                  parent's own tools"
     * @return the child's pool
     */
    private List<Tool> subsetOfParent(List<Tool> requested) {
        Set<String> wanted = null;
        if (requested != null) {
            wanted = new LinkedHashSet<>();
            for (Tool t : requested) {
                if (t != null && t.name() != null) wanted.add(t.name());
            }
        }
        List<Tool> out = new ArrayList<>();
        for (Tool t : parentTools) {
            if (t == null) continue;
            // ★ THE CHILD NEVER SEES THE DELEGATION TOOL ★ no recursion,
            // and no way for a child to widen its own reach.
            if (EvalMetricApplicability.SPAWN_TOOL.equals(t.name())) continue;
            if (wanted != null && !wanted.contains(t.name())) continue;
            out.add(t);
        }
        return List.copyOf(out);
    }
}
