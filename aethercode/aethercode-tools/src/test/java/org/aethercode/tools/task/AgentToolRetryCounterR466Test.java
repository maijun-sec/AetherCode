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

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.aethercode.core.agent.Subagent;
import org.aethercode.core.app.AppState;
import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.Message;
import org.aethercode.core.metrics.MetricsCollector;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.aethercode.tasks.Task;
import org.aethercode.tasks.TaskRegistry;
import org.aethercode.tasks.TaskStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * R466: the retry counter.
 *
 * <p>★ WHAT IS A TOOL RETRY ★ a re-attempt of the same work after it
 * failed. The engine itself never re-dispatches a failed tool call, so
 * the only tool that retries is {@code spawn_agent}: its multi-step
 * sub-agent query is attempted again when the attempt throws or produces
 * no output. The counter therefore counts re-attempts, not failures.
 *
 * <p>★ WHY THE COUNT IS TAKEN AT THE RETRY SITE ★ the first invocation
 * is the original attempt and every later one is a retry, so counting
 * them where they happen cannot disagree with what the tool did.
 */
class AgentToolRetryCounterR466Test {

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

    /** a child engine whose first attempt fails and whose second one works. */
    private static Subagent.SubagentEngine flakyEngine(AtomicInteger calls) {
        return new Subagent.SubagentEngine() {
            @Override public String sessionId() { return "s1"; }
            @Override public List<Tool> tools() { return List.of(); }
            @Override
            public Stream<StreamEvent> query(String task, ChatClient chatClientOverride,
                                             List<Tool> toolPoolOverride) {
                if (calls.incrementAndGet() == 1) {
                    throw new RuntimeException("transient failure");
                }
                return Stream.of(
                        new StreamEvent.TextDelta("the subagent worked"),
                        new StreamEvent.RunEnd("stop", List.of()));
            }
        };
    }

    /** a child engine that works on the first attempt. */
    private static Subagent.SubagentEngine steadyEngine(AtomicInteger calls) {
        return new Subagent.SubagentEngine() {
            @Override public String sessionId() { return "s1"; }
            @Override public List<Tool> tools() { return List.of(); }
            @Override
            public Stream<StreamEvent> query(String task, ChatClient chatClientOverride,
                                             List<Tool> toolPoolOverride) {
                calls.incrementAndGet();
                return Stream.of(
                        new StreamEvent.TextDelta("the subagent worked"),
                        new StreamEvent.RunEnd("stop", List.of()));
            }
        };
    }

    private static Tool.CallContext contextWith(Subagent.SubagentEngine engine,
                                                 MetricsCollector metrics) {
        TaskRegistry reg = TaskRegistry.instance();
        Task parent = reg.create(org.aethercode.tasks.TaskType.USER, "main task", null);
        reg.updateStatus(parent.id(), TaskStatus.RUNNING);
        Tool.CallContext ctx = Tool.CallContext.of(parent.id());
        ctx.setExtra("chat_client", fakeClient());
        ctx.setExtra("app_state", new AppState("s1", Path.of("")));
        if (engine != null) ctx.setExtra("subagent_engine", engine);
        if (metrics != null) ctx.setExtra(MetricsCollector.EXTRAS_KEY, metrics);
        return ctx;
    }

    @Test
    @DisplayName("R466: a tool call that was attempted again is counted")
    void aRetriedToolCallIsCounted() {
        MetricsCollector metrics = new MetricsCollector();
        AtomicInteger engineCalls = new AtomicInteger();
        Tool.CallContext ctx = contextWith(flakyEngine(engineCalls), metrics);

        Tool.ToolResult result = AgentTool.call(
                Map.of("prompt", "do the thing", "multi_step", true), ctx);

        assertFalse(result.isError(), "the retry should have worked: " + result.output());
        assertEquals(2, engineCalls.get(), "the tool was attempted twice");
        assertEquals(1, metrics.toolRetries(),
                "one re-attempt is one retry");
    }

    @Test
    @DisplayName("R466: a tool call that worked first time is not a retry")
    void aToolCallThatWorkedFirstTimeIsNotARetry() {
        MetricsCollector metrics = new MetricsCollector();
        AtomicInteger engineCalls = new AtomicInteger();
        Tool.CallContext ctx = contextWith(steadyEngine(engineCalls), metrics);

        Tool.ToolResult result = AgentTool.call(
                Map.of("prompt", "do the thing", "multi_step", true), ctx);

        assertFalse(result.isError(), "the call should have worked: " + result.output());
        assertEquals(1, engineCalls.get(), "the tool was attempted once");
        assertEquals(0, metrics.toolRetries(),
                "the first attempt is not a retry");
    }
}
