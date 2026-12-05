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

package org.aethercode.core.engine;

import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.tool.Tool;
import org.aethercode.core.tool.ToolDef;
import org.aethercode.core.tool.Tools;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419 — the subagent depth gate must be ARMED.
 *
 * <p>{@code AgentTool.MAX_DEPTH} refuses a spawn once the
 * delegation is too deep. The gate read the depth from the call
 * context's {@code subagent_depth} extra — and NOTHING ever wrote
 * that extra, so the depth was always 0, the gate never fired, and
 * nested delegation was UNBOUNDED. The real limit was the turn
 * budget, not the depth.
 *
 * <p>The depth has to travel with the TURN (the engine re-enters
 * itself), so it is carried by the turn's {@code RunContext} and
 * published by the executor into every call context.
 */
class SubagentDepthR419Test {

    /** a tool that records the depth it saw. */
    private static Tool depthProbe(List<Integer> seen) {
        return Tools.build(new ToolDef(
                "probe",
                "records the subagent depth",
                Tools.objectSchema(new LinkedHashMap<>()),
                (input, ctx) -> {
                    Object v = ctx.extra(StreamingToolExecutor.SUBAGENT_DEPTH_EXTRAS_KEY);
                    seen.add(v instanceof Number n ? n.intValue() : -1);
                    return CompletableFuture.completedFuture(Tool.ToolResult.of("ok"));
                }));
    }

    private static List<ContentBlock.ToolUseBlock> oneCall() {
        return List.of(new ContentBlock.ToolUseBlock("c1", "probe", Map.of()));
    }

    @Test
    void theExecutorPublishesTheDepthIntoTheCallContext() {
        List<Integer> seen = new ArrayList<>();
        StreamingToolExecutor exec = new StreamingToolExecutor(
                org.aethercode.core.engine.PermissionPolicy.allowAll(), 4);
        org.aethercode.core.app.AppState state =
                new org.aethercode.core.app.AppState("s1", java.nio.file.Path.of("."));

        exec.run(oneCall(), state, List.of(depthProbe(seen)), 2)
                .iterator().forEachRemaining(ev -> { });

        assertThat(seen)
                .as("the executor must publish the turn's depth")
                .containsExactly(2);
    }

    @Test
    void theDepthDefaultsToZeroForATopLevelTurn() {
        List<Integer> seen = new ArrayList<>();
        StreamingToolExecutor exec = new StreamingToolExecutor(
                org.aethercode.core.engine.PermissionPolicy.allowAll(), 4);
        org.aethercode.core.app.AppState state =
                new org.aethercode.core.app.AppState("s1", java.nio.file.Path.of("."));

        // the 3-arg form, with no depth given: a top-level turn.
        exec.run(oneCall(), state, List.of(depthProbe(seen)))
                .iterator().forEachRemaining(ev -> { });

        assertThat(seen).containsExactly(0);
    }

    @Test
    void theDepthIsCarriedByTheTurnNotByTheEngine() {
        // the depth belongs to the TURN: the engine re-enters itself
        // (spawn_agent calls back into query()), so a field would be
        // clobbered by the child's turn and the parent's remaining
        // turns would run under the child's depth.
        org.aethercode.core.intent.RunContext parent =
                new org.aethercode.core.intent.RunContext(null, null, List.of(), 0);
        org.aethercode.core.intent.RunContext child =
                new org.aethercode.core.intent.RunContext(null, null, List.of(), 1);

        assertThat(parent.subagentDepth()).isZero();
        assertThat(child.subagentDepth()).isEqualTo(1);
    }
}
