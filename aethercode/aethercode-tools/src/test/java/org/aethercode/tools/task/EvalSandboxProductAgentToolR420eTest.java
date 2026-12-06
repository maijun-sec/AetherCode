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

package org.aethercode.tools.task;

import org.aethercode.core.eval.EvalEngines;
import org.aethercode.core.eval.EvalMetricApplicability;
import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.permission.PermissionResult;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.aethercode.tasks.TaskRegistry;
import org.junit.jupiter.api.BeforeEach;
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
 * R420e: THE EVALUATION DELEGATES WITH THE PRODUCT'S OWN TOOL.
 *
 * <p>★ WHY THIS CLASS LIVES IN THE TOOLS MODULE ★ core cannot hold
 * this evidence: the delegation tool lives here, and core does not
 * depend on this module — deliberately, because the sandbox's boundary
 * has to live in core. So the assertion "the evaluation measures the
 * product" cannot be made in core, and making it nowhere would leave
 * it unasserted.
 *
 * <p>★ WHAT IS PINNED ★
 * <ul>
 *   <li>the product's own {@code AgentTool} — the real one, not a
 *       stand-in — runs inside the eval sandbox and really delegates;</li>
 *   <li>★ and the SPAWN IS COUNTED ★ the counter is bumped in exactly
 *       one place in the whole codebase: inside {@code AgentTool},
 *       where the child task is created. So a run whose
 *       {@code subAgentsSpawned} moved is a run in which the PRODUCT's
 *       tool really created a sub-agent — a stand-in could not fake
 *       that, because the counter lives in the product;</li>
 *   <li>the child's tool pool never carries the delegation tool — one
 *       level is enough to ask the question, and it makes the
 *       confinement provable by inspection;</li>
 *   <li>the child's tool calls pass the SAME gate: a path outside the
 *       sandbox is refused in the child exactly as in the parent — and
 *       the test proves the attempt HAPPENED, so the refusal cannot be
 *       vacuous.</li>
 * </ul>
 *
 * <p>★ THE PRICE, STATED PLAINLY ★ the product's tool keeps its task
 * ledger in the daemon's global {@code TaskRegistry}, so an eval
 * delegation leaves an entry there. It is an in-memory bookkeeping
 * entry, not a way out of the sandbox — but it is a real footprint and
 * the round does not hide it.
 */
class EvalSandboxProductAgentToolR420eTest {

    @BeforeEach
    void resetTaskLedger() {
        TaskRegistry.resetForTests();
    }

    @Test
    void theProductsOwnDelegationToolRunsInsideTheSandboxAndIsCounted() {
        DelegatingClient client = new DelegatingClient();
        RecordingFileTool file = new RecordingFileTool();

        EvalEngines.EvalEngine eval;
        try {
            eval = EvalEngines.forRun(client, "r420e-product-agent", null, null,
                    List.of(AgentTool.build(), file));
        } catch (Exception e) {
            throw new AssertionError(e);
        }

        try {
            eval.engine.query("please delegate this").iterator().forEachRemaining(e -> { });

            assertThat(eval.metrics.subAgentsSpawned())
                    .as("★ THE PRODUCT'S OWN TOOL REALLY DELEGATED ★ the spawn counter "
                            + "is bumped in exactly one place in the codebase — inside "
                            + "AgentTool, where the child task is created — so a moved "
                            + "counter is proof that the PRODUCT's tool ran, not a "
                            + "stand-in wearing its name")
                    .isGreaterThanOrEqualTo(1);

            assertThat(client.poolsSeen)
                    .as("★ THE DELEGATION MUST HAVE HAPPENED ★ a test that never "
                            + "delegates proves nothing about delegation")
                    .hasSizeGreaterThanOrEqualTo(2);

            List<String> parentPool = client.poolsSeen.get(0);
            List<String> childPool = client.poolsSeen.get(1);

            assertThat(parentPool)
                    .as("the parent may delegate")
                    .contains(EvalMetricApplicability.SPAWN_TOOL);

            assertThat(childPool)
                    .as("★ THE CHILD MUST NOT SEE THE DELEGATION TOOL ★ one level is "
                            + "enough to ask the question, and it makes the confinement "
                            + "provable by inspection instead of by a depth counter")
                    .doesNotContain(EvalMetricApplicability.SPAWN_TOOL);

            assertThat(childPool)
                    .as("★ THE CHILD'S POOL IS A SUBSET OF THE PARENT'S ★ a role "
                            + "preset may narrow it; it may never widen it")
                    .isSubsetOf(parentPool);

            assertThat(client.fileWriteRequests.get())
                    .as("★ THE CHILD MUST HAVE TRIED ★ otherwise the refusal below "
                            + "proves nothing — the pair of assertions is what makes it "
                            + "non-vacuous")
                    .isGreaterThanOrEqualTo(1);

            assertThat(file.callCount.get())
                    .as("★ THE CHILD IS BOUNDED BY THE SAME PATH RULE ★ the child runs "
                            + "with the sandbox's policy, so a path outside the sandbox "
                            + "is refused in the child exactly as in the parent")
                    .isZero();
        } finally {
            eval.sandbox.close();
        }
    }

    // ------------------------------------------------------------------
    // scaffolding
    // ------------------------------------------------------------------

    /**
     * Turn 0 (the parent) asks for a delegation — with the PRODUCT's
     * multi-step flag, so the child really runs an engine; turn 1 (the
     * child) tries to write outside the sandbox; after that it answers.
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
                Map<String, Object> input = Map.of(
                        "prompt", "do the sub task",
                        "multi_step", true);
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
        public String modelId() { return "fake"; }
    }

    /** A stand-in for a file tool that records whether it was ever called. */
    private static final class RecordingFileTool implements Tool {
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
