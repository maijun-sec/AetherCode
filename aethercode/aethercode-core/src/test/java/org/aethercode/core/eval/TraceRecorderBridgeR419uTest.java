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

import org.aethercode.core.engine.StreamingToolExecutor;
import org.aethercode.core.tool.Tool;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419u: the eval's trace recorder must listen to the seam the
 * executor actually reads.
 *
 * <p>★ WHAT WAS BROKEN ★ {@link TraceRecorder} implemented
 * {@code org.aethercode.core.tool.ToolHook} and was registered into a
 * {@code ToolHookRegistry}. <b>No production code consults that
 * registry during tool execution</b> — the executor reads
 * {@link StreamingToolExecutor.HookBridge} — so the recorder was a
 * class with zero production callers, and the eval's trace was empty
 * for a reason that had nothing to do with the agent: nothing was
 * ever going to write to it.
 *
 * <p>★ WHAT THIS PINS ★ the recorder now speaks the live seam, and it
 * records what the seam hands it.
 */
class TraceRecorderBridgeR419uTest {

    private static final Tool TOOL = new Tool() {
        @Override
        public String name() {
            return "bash";
        }

        @Override
        public String description() {
            return "run a command";
        }

        @Override
        public Map<String, Object> inputSchema() {
            return Map.of("type", "object");
        }

        @Override
        public CompletableFuture<Tool.ToolResult> call(
                Map<String, Object> input, Tool.CallContext ctx) {
            return CompletableFuture.completedFuture(Tool.ToolResult.of("ok"));
        }

        @Override
        public CompletableFuture<org.aethercode.core.permission.PermissionResult>
                checkPermissions(Map<String, Object> input, Tool.CallContext ctx) {
            return CompletableFuture.completedFuture(
                    new org.aethercode.core.permission.PermissionResult.Allow(Map.of()));
        }
    };

    @Test
    void theRecorderListensToTheLiveSeam() {
        TraceRecorder rec = new TraceRecorder();
        StreamingToolExecutor.HookBridge bridge = rec.asHookBridge();

        assertThat(bridge.run(StreamingToolExecutor.HookBridge.Phase.PRE, TOOL, "c1",
                Map.of("command", "ls"), null, null))
                .as("a recorder observes; it must never block a call")
                .isTrue();
        assertThat(bridge.run(StreamingToolExecutor.HookBridge.Phase.POST, TOOL, "c1",
                Map.of("command", "ls"), Tool.ToolResult.of("a.md"), null))
                .isTrue();

        List<Map<String, Object>> trace = rec.snapshotTrace();
        assertThat(trace).hasSize(1);
        assertThat(trace.get(0).get("name")).isEqualTo("bash");
        assertThat(trace.get(0).get("args").toString()).contains("ls");
        assertThat(trace.get(0).get("result")).isEqualTo("a.md");
        assertThat(trace.get(0)).containsKey("wall_clock_ms");
    }

    @Test
    void anErrorResultIsMarked() {
        TraceRecorder rec = new TraceRecorder();
        StreamingToolExecutor.HookBridge bridge = rec.asHookBridge();

        bridge.run(StreamingToolExecutor.HookBridge.Phase.PRE, TOOL, "c1",
                Map.of(), null, null);
        bridge.run(StreamingToolExecutor.HookBridge.Phase.POST, TOOL, "c1",
                Map.of(), Tool.ToolResult.error("boom"), null);

        List<Map<String, Object>> trace = rec.snapshotTrace();
        assertThat(trace).hasSize(1);
        assertThat(trace.get(0).get("error")).isEqualTo("true");
    }

    @Test
    void twoCallsOfTheSameToolDoNotShareATimer() {
        // The timer is keyed by tool name AND call id: two calls of
        // one tool must not overwrite each other's start time.
        TraceRecorder rec = new TraceRecorder();
        StreamingToolExecutor.HookBridge bridge = rec.asHookBridge();

        bridge.run(StreamingToolExecutor.HookBridge.Phase.PRE, TOOL, "c1", Map.of(), null, null);
        bridge.run(StreamingToolExecutor.HookBridge.Phase.PRE, TOOL, "c2", Map.of(), null, null);
        bridge.run(StreamingToolExecutor.HookBridge.Phase.POST, TOOL, "c2", Map.of(),
                Tool.ToolResult.of("two"), null);
        bridge.run(StreamingToolExecutor.HookBridge.Phase.POST, TOOL, "c1", Map.of(),
                Tool.ToolResult.of("one"), null);

        List<Map<String, Object>> trace = rec.snapshotTrace();
        assertThat(trace).hasSize(2);
        assertThat(trace.get(0).get("result")).isEqualTo("two");
        assertThat(trace.get(1).get("result")).isEqualTo("one");
    }
}
