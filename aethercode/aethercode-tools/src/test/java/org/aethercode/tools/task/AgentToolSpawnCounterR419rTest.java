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

package org.aethercode.tools.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.aethercode.core.app.AppState;
import org.aethercode.core.engine.StreamingToolExecutor;
import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.Message;
import org.aethercode.core.metrics.MetricsCollector;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.aethercode.tasks.Task;
import org.aethercode.tasks.TaskRegistry;
import org.aethercode.tasks.TaskStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * R419r (B8): the spawn counter counts SPAWNS, not attempts.
 *
 * <p>★ WHY THE COUNTER LIVES HERE ★ The engine cannot see a spawn:
 * the child task is created inside this tool, so this is the only
 * place where "a sub-agent really came into existence" is a fact
 * rather than an inference. The collector arrives through the call
 * context's extras — the same seam the sub-agent depth uses.
 *
 * <p>★ THE INTERESTING CASE ★ A {@code spawn_agent} call that the
 * depth gate REFUSES never becomes a child. Counting the call would
 * count a sub-agent that does not exist.
 */
class AgentToolSpawnCounterR419rTest {

    @BeforeEach
    void reset() {
        TaskRegistry.resetForTests();
        SubagentRegistry.instance().concurrencyLimiter().reset();
        SubagentRegistry.instance().setQuota("general-purpose", 100);
    }

    private static ChatClient fakeClient() {
        return new ChatClient() {
            @Override public String modelId() { return "fake"; }
            @Override
            public Stream<StreamEvent> stream(List<Message> messages, String systemPrompt,
                                             List<org.aethercode.core.tool.Tool> tools) {
                return Stream.of(
                        new StreamEvent.TextDelta("hello from subagent"),
                        new StreamEvent.RunEnd("stop", List.of()));
            }
        };
    }

    private Tool.CallContext context(ChatClient cc, MetricsCollector metrics) {
        TaskRegistry reg = TaskRegistry.instance();
        Task parent = reg.create(org.aethercode.tasks.TaskType.USER, "main task", null);
        reg.updateStatus(parent.id(), TaskStatus.RUNNING);
        Tool.CallContext ctx = Tool.CallContext.of(parent.id());
        ctx.setExtra("chat_client", cc);
        ctx.setExtra("app_state", new AppState("s1", java.nio.file.Path.of("")));
        if (metrics != null) ctx.setExtra(MetricsCollector.EXTRAS_KEY, metrics);
        return ctx;
    }

    @Test
    void aSpawnIsCounted() {
        MetricsCollector metrics = new MetricsCollector();
        Tool.CallContext ctx = context(fakeClient(), metrics);

        Tool.ToolResult result = AgentTool.call(Map.of("prompt", "summarize this"), ctx);

        assertFalse(result.isError(), "the spawn should have worked: " + result.output());
        assertEquals(1, metrics.subAgentsSpawned(),
                "a child task exists — that is one sub-agent");
    }

    @Test
    void aRefusedSpawnIsNotCounted() {
        MetricsCollector metrics = new MetricsCollector();
        Tool.CallContext ctx = context(fakeClient(), metrics);
        // the depth gate refuses here — no child is created
        ctx.setExtra(StreamingToolExecutor.SUBAGENT_DEPTH_EXTRAS_KEY, AgentTool.MAX_DEPTH);

        Tool.ToolResult result = AgentTool.call(Map.of("prompt", "summarize this"), ctx);

        assertTrue(result.isError(), "the depth gate should have refused");
        assertEquals(0, metrics.subAgentsSpawned(),
                "an attempt that never became a child is not a sub-agent");
    }

    @Test
    void withoutACollectorTheSpawnStillWorks() {
        Tool.CallContext ctx = context(fakeClient(), null);

        Tool.ToolResult result = AgentTool.call(Map.of("prompt", "summarize this"), ctx);

        assertFalse(result.isError(), "the spawn must not depend on the counter: " + result.output());
    }
}
