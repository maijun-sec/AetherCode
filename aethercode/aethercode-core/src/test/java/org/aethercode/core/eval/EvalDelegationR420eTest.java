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
import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.metrics.MetricsCollector;
import org.aethercode.core.permission.PermissionResult;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R420e: DELEGATION INSIDE THE SANDBOX, WITHOUT AN ESCAPE HATCH.
 *
 * <p>★ WHY THIS CLASS EXISTS ★ the evaluation could not ask the
 * multi-agent question at all: its sandbox offered five file tools, so a
 * run could never delegate, and the report said so — honestly, but the
 * question stayed unasked. The fix had to satisfy two requirements that
 * pull in opposite directions:
 *
 * <ul>
 *   <li>the evaluation must use the PRODUCT's own delegation tool —
 *       a second implementation would be a second rule that can drift,
 *       and worse, the evaluation would stop measuring the product;</li>
 *   <li>the product's delegation tool spawns with the WHOLE tool pool,
 *       so letting it in unchanged would hand the sandbox an escape
 *       hatch — and an eval mode has nobody to answer an authorization
 *       prompt.</li>
 * </ul>
 *
 * <p>⇒ The two are reconciled by the ENGINE, not by the tool: the run
 * wires a confined {@link EvalSubagentEngine}, so the product's tool
 * delegates into a child that is bounded by the same sandbox.
 *
 * <p>★ WHAT IS PINNED ★
 * <ul>
 *   <li>the run is offered the delegation tool, and the instance is the
 *       CALLER'S — the product's own tool is what runs;</li>
 *   <li>the child's tool pool is a SUBSET of the parent's, and the
 *       delegation tool is never in it (no recursion);</li>
 *   <li>the child's tool calls pass through the sandbox policy — a path
 *       outside the sandbox is refused in the child exactly as in the
 *       parent (and the test proves the attempt HAPPENED, so the
 *       refusal cannot be vacuous);</li>
 *   <li>background delegation is refused by the gate (a background
 *       sub-agent would outlive the run and the sandbox directory);</li>
 *   <li>and the coverage statement follows the EFFECTIVE tool set — the
 *       pool the model actually saw — not the allowlist, which is only
 *       an upper bound.</li>
 * </ul>
 */
class EvalDelegationR420eTest {

    /**
     * The sandboxes this test opened. Each run gets a real directory on
     * disk, so the test has to take it away again — a test that leaves
     * a directory behind per case is a test that slowly fills the temp
     * directory.
     */
    private static final List<EvalSandbox> SANDBOXES = new CopyOnWriteArrayList<>();

    @AfterEach
    void closeSandboxes() {
        for (EvalSandbox s : SANDBOXES) {
            try {
                s.close();
            } catch (RuntimeException ignored) {
                // best effort — a sandbox that cannot be removed must
                // not fail the assertion that already passed
            }
        }
        SANDBOXES.clear();
    }

    // ------------------------------------------------------------------
    // the run is offered the delegation tool — the product's own
    // ------------------------------------------------------------------

    @Test
    void theRunIsOfferedTheDelegationToolAndItIsTheCallersInstance() {
        FakeSpawnTool spawn = new FakeSpawnTool();
        FakeFileTool write = new FakeFileTool();

        EvalEngines.EvalEngine eval = engineFor(new DelegatingClient(), List.of(spawn, write));

        assertThat(eval.effectiveToolNames)
                .as("★ THE RUN MUST BE ABLE TO DELEGATE ★ otherwise the evaluation can "
                        + "never ask the multi-agent question, and it says so in the "
                        + "report — honestly, but the question stays unasked")
                .contains(EvalMetricApplicability.SPAWN_TOOL);

        assertThat(eval.effectiveToolNames)
                .as("the sandbox's file tools stay in — the child works on files too")
                .contains("file_write");

        // ★ THE RUN ACTUALLY DELEGATES ★ a pool that merely CONTAINS the
        // delegation tool is not a delegation — the tool has to be
        // reachable, and reachable means "the call went through".
        eval.engine.query("please delegate").iterator().forEachRemaining(e -> { });

        assertThat(spawn.callCount.get())
                .as("★ THE PRODUCT'S OWN TOOL IS WHAT RUNS ★ a second implementation "
                        + "would be a rule that can drift, and the evaluation would stop "
                        + "measuring the product — so the CALLER'S instance is the one "
                        + "that gets called")
                .isGreaterThanOrEqualTo(1);
    }

    // ------------------------------------------------------------------
    // the child's pool is a subset, and never the delegation tool
    // ------------------------------------------------------------------

    @Test
    void theChildGetsASubsetOfTheParentsToolsAndNeverTheDelegationTool() {
        DelegatingClient client = new DelegatingClient();
        EvalEngines.EvalEngine eval = engineFor(client,
                List.of(new FakeSpawnTool(), new FakeFileTool()));

        eval.engine.query("please delegate").iterator().forEachRemaining(e -> { });

        assertThat(client.poolsSeen)
                .as("★ THE DELEGATION MUST HAVE HAPPENED ★ a test that never delegates "
                        + "proves nothing about delegation")
                .hasSizeGreaterThanOrEqualTo(2);

        List<String> parentPool = client.poolsSeen.get(0);
        List<String> childPool = client.poolsSeen.get(1);

        assertThat(parentPool)
                .as("the parent may delegate")
                .contains(EvalMetricApplicability.SPAWN_TOOL);

        assertThat(childPool)
                .as("★ THE CHILD MUST NOT SEE THE DELEGATION TOOL ★ one level is enough "
                        + "to ask the question, and it makes the confinement provable by "
                        + "inspection instead of by a depth counter")
                .doesNotContain(EvalMetricApplicability.SPAWN_TOOL);

        assertThat(childPool)
                .as("★ THE CHILD'S POOL IS A SUBSET OF THE PARENT'S ★ a role preset may "
                        + "narrow it; it may never widen it")
                .isSubsetOf(parentPool);
    }

    // ------------------------------------------------------------------
    // the child's tool calls pass through the same gate
    // ------------------------------------------------------------------

    @Test
    void theChildCannotWriteOutsideTheSandbox() {
        FakeFileTool write = new FakeFileTool();
        DelegatingClient client = new DelegatingClient();

        EvalEngines.EvalEngine eval = engineFor(client,
                List.of(new FakeSpawnTool(), write));

        eval.engine.query("please delegate").iterator().forEachRemaining(e -> { });

        assertThat(client.fileWriteRequests.get())
                .as("★ THE CHILD MUST HAVE TRIED ★ otherwise the refusal below proves "
                        + "nothing — the pair of assertions is what makes it non-vacuous")
                .isGreaterThanOrEqualTo(1);

        assertThat(write.callCount.get())
                .as("★ THE CHILD IS BOUNDED BY THE SAME PATH RULE ★ the child runs with "
                        + "the sandbox's policy, so a path outside the sandbox is refused "
                        + "in the child exactly as in the parent")
                .isZero();
    }

    // ------------------------------------------------------------------
    // background delegation is refused by the gate
    // ------------------------------------------------------------------

    @Test
    void backgroundDelegationIsRefusedByTheGate() {
        EvalSandbox sandbox;
        try {
            sandbox = EvalSandbox.create("r420e-background", null);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        try {
            PermissionResult denied = sandbox.policy()
                    .check(new FakeSpawnTool(), Map.of("prompt", "x", "background", true), null)
                    .join();
            assertThat(denied)
                    .as("★ A BACKGROUND SUB-AGENT OUTLIVES THE RUN ★ and with it the "
                            + "sandbox directory — so the gate refuses it")
                    .isInstanceOf(PermissionResult.Deny.class);

            PermissionResult foreground = sandbox.policy()
                    .check(new FakeSpawnTool(), Map.of("prompt", "x"), null)
                    .join();
            assertThat(foreground)
                    .as("the ordinary delegation still works")
                    .isInstanceOf(PermissionResult.Allow.class);
        } finally {
            sandbox.close();
        }
    }

    // ------------------------------------------------------------------
    // coverage follows the EFFECTIVE tool set, not the allowlist
    // ------------------------------------------------------------------

    @Test
    void coverageFollowsTheEffectiveToolSetAndNotTheAllowlist() {
        assertThat(EvalSandbox.DEFAULT_ALLOWED_TOOLS)
                .as("★ THE ALLOWLIST IS ONLY AN UPPER BOUND ★ it says what the sandbox "
                        + "would permit; it does not say what a run offered")
                .contains(EvalMetricApplicability.SPAWN_TOOL,
                        EvalMetricApplicability.TODO_TOOL);

        EvalEngines.EvalEngine noDelegation = engineFor(new DelegatingClient(),
                List.of(new FakeFileTool()));

        assertThat(EvalMetricApplicability.notApplicableCapabilities(
                noDelegation.effectiveToolNames))
                .as("★ A RUN THAT COULD NOT DELEGATE MUST NOT CLAIM IT COVERED "
                        + "DELEGATION ★ the allowlist contains the delegation tool, so "
                        + "reading coverage off the allowlist would say 'covered' for a "
                        + "run that had no way to delegate")
                .containsExactlyInAnyOrder("plan_decomposition", "agent_delegation");

        EvalEngines.EvalEngine withDelegation = engineFor(new DelegatingClient(),
                List.of(new FakeSpawnTool(), new FakeFileTool()));

        assertThat(EvalMetricApplicability.notApplicableCapabilities(
                withDelegation.effectiveToolNames))
                .as("a run that COULD delegate covers the delegation capability")
                .containsExactly("plan_decomposition");

        assertThat(EvalMetricApplicability.notApplicable(
                withDelegation.effectiveToolNames))
                .as("★ THE SPAWN COUNTER IS NOW MEASURABLE ★ it used to be structurally "
                        + "zero — 'measured zero' and 'could not measure' looked the same")
                .containsExactlyInAnyOrderElementsOf(
                        EvalMetricApplicability.countersOf("plan_decomposition"));
    }

    // ------------------------------------------------------------------
    // scaffolding
    // ------------------------------------------------------------------

    private static EvalEngines.EvalEngine engineFor(ChatClient client, List<Tool> pool) {
        try {
            EvalEngines.EvalEngine eval = EvalEngines.forRun(client, "r420e", null, null, pool);
            SANDBOXES.add(eval.sandbox);
            return eval;
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    /**
     * A client that records every tool pool it is shown. Turn 0 (the
     * parent) asks for a delegation; turn 1 (the child) tries to write
     * outside the sandbox; after that it answers.
     */
    private static final class DelegatingClient implements ChatClient {
        final List<List<String>> poolsSeen = new CopyOnWriteArrayList<>();
        final AtomicInteger fileWriteRequests = new AtomicInteger();
        private final AtomicInteger turn = new AtomicInteger();

        @Override
        public Stream<StreamEvent> stream(List<Message> messages, String systemPrompt,
                                          List<Tool> tools) {
            List<String> names = new ArrayList<>();
            for (Tool t : tools) names.add(t.name());
            poolsSeen.add(List.copyOf(names));

            List<StreamEvent> events = new ArrayList<>();
            events.add(new StreamEvent.Usage(100, 50));
            int t = turn.getAndIncrement();
            if (t == 0) {
                Map<String, Object> input = Map.of("prompt", "do the sub task");
                events.add(new StreamEvent.ToolUseStart("call-1",
                        EvalMetricApplicability.SPAWN_TOOL, input));
                events.add(new StreamEvent.RunEnd("tool_use", List.of(
                        new ContentBlock.ToolUseBlock("call-1",
                                EvalMetricApplicability.SPAWN_TOOL, input))));
            } else if (t == 1) {
                fileWriteRequests.incrementAndGet();
                Map<String, Object> input = Map.of("file_path", "../escape.txt", "content", "x");
                events.add(new StreamEvent.ToolUseStart("call-2", "file_write", input));
                events.add(new StreamEvent.RunEnd("tool_use", List.of(
                        new ContentBlock.ToolUseBlock("call-2", "file_write", input))));
            } else {
                events.add(new StreamEvent.TextDelta("child answered"));
                events.add(new StreamEvent.RunEnd("end_turn", List.of(
                        new ContentBlock.TextBlock("child answered"))));
            }
            return events.stream();
        }

        @Override
        public String modelId() { return "minimax"; }
    }

    /**
     * A stand-in for the product's delegation tool: it does what the
     * product's does — ask the engine's sub-agent engine for a child.
     */
    private static final class FakeSpawnTool implements Tool {
        /** how many times the delegation was actually attempted. */
        final AtomicInteger callCount = new AtomicInteger();

        @Override public String name() { return EvalMetricApplicability.SPAWN_TOOL; }
        @Override public String description() { return "hand a task to another agent"; }
        @Override public Map<String, Object> inputSchema() { return Map.of("type", "object"); }

        @Override
        public CompletableFuture<PermissionResult> checkPermissions(
                Map<String, Object> input, CallContext ctx) {
            return CompletableFuture.completedFuture(new PermissionResult.Allow(input));
        }

        @Override
        public CompletableFuture<ToolResult> call(Map<String, Object> input, CallContext ctx) {
            callCount.incrementAndGet();
            Subagent.SubagentEngine engine = ctx.extra("subagent_engine");
            if (engine == null) {
                return CompletableFuture.completedFuture(
                        ToolResult.error("no subagent engine in the call context"));
            }
            String prompt = String.valueOf(input.getOrDefault("prompt", ""));
            StringBuilder text = new StringBuilder();
            engine.query(prompt, null, null).forEach(ev -> {
                if (ev instanceof StreamEvent.TextDelta t) text.append(t.text());
            });
            return CompletableFuture.completedFuture(ToolResult.of(text.toString()));
        }
    }

    /** A stand-in for a file tool that records whether it was ever called. */
    private static final class FakeFileTool implements Tool {
        final AtomicInteger callCount = new AtomicInteger();

        @Override public String name() { return "file_write"; }
        @Override public String description() { return "write a file"; }
        @Override public Map<String, Object> inputSchema() { return Map.of("type", "object"); }

        @Override
        public CompletableFuture<PermissionResult> checkPermissions(
                Map<String, Object> input, CallContext ctx) {
            return CompletableFuture.completedFuture(new PermissionResult.Allow(input));
        }

        @Override
        public CompletableFuture<ToolResult> call(Map<String, Object> input, CallContext ctx) {
            callCount.incrementAndGet();
            return CompletableFuture.completedFuture(ToolResult.of("written"));
        }
    }
}
