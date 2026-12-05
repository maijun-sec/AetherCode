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

import org.aethercode.core.agent.Subagent;
import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.Message;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.aethercode.tasks.Task;
import org.aethercode.tasks.TaskRegistry;
import org.aethercode.tasks.TaskType;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419 — a single-shot subagent's usage must be COUNTED.
 *
 * <p>The multi-step subagent re-enters the engine's turn loop, so its
 * tokens and dollars were already accounted for. The single-shot
 * subagent calls the chat client DIRECTLY — and its
 * {@code StreamEvent.Usage} was dropped on the floor, so the cost of
 * every "just summarise this file" delegation never reached the
 * metrics collector or the cost tracker. The run cost real money; the
 * dashboard said zero.
 *
 * <p>This pins the INVARIANT ("a subagent reports the usage it
 * consumed"), not the spelling of the reporting method — a rename must
 * not turn this gate red, and dropping the report must.
 */
class AgentToolUsageR419Test {

    /** a chat client that reports a fixed usage. */
    private static ChatClient client(int in, int out) {
        return new ChatClient() {
            @Override
            public Stream<StreamEvent> stream(List<Message> messages,
                                              String systemPrompt,
                                              List<Tool> tools) {
                return Stream.of(
                        new StreamEvent.TextDelta("the answer"),
                        new StreamEvent.Usage(in, out));
            }

            @Override
            public String modelId() { return "test-model"; }
        };
    }

    /** an engine that records what the subagent reported. */
    private static Subagent.SubagentEngine recordingEngine(List<int[]> seen) {
        return new Subagent.SubagentEngine() {
            @Override
            public Stream<StreamEvent> query(String task,
                                              ChatClient chatClientOverride,
                                              List<Tool> toolPoolOverride) {
                return Stream.empty();
            }

            @Override
            public void recordSubagentUsage(int inputTokens, int outputTokens) {
                seen.add(new int[]{inputTokens, outputTokens});
            }

            @Override
            public String sessionId() { return "s1"; }

            @Override
            public List<Tool> tools() { return List.of(); }
        };
    }

    @Test
    void theSingleShotSubagentReportsItsUsage() {
        List<int[]> seen = new ArrayList<>();
        Task child = TaskRegistry.instance().create(TaskType.AGENT, "do the thing", null);

        Tool.ToolResult r = AgentTool.callSingleShot(
                "do the thing", null, null, null, child,
                client(120, 45), null, recordingEngine(seen));

        assertThat(r.isError()).isFalse();
        assertThat(seen)
                .as("the subagent's own usage must reach the engine")
                .hasSize(1);
        assertThat(seen.get(0)[0]).isEqualTo(120);
        assertThat(seen.get(0)[1]).isEqualTo(45);
    }

    @Test
    void aSubagentWithoutAnEngineStillProducesItsResult() {
        // the reporting hook is OPTIONAL — a caller that has no engine
        // must still get the subagent's text back.
        Task child = TaskRegistry.instance().create(TaskType.AGENT, "another thing", null);

        Tool.ToolResult r = AgentTool.callSingleShot(
                "another thing", null, null, null, child,
                client(10, 5), null, null);

        assertThat(r.isError()).isFalse();
        assertThat(String.valueOf(r.output())).contains("the answer");
    }
}
