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
import org.aethercode.core.engine.PermissionPolicy;
import org.aethercode.core.engine.QueryEngine;
import org.aethercode.core.engine.StreamingToolExecutor;
import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.permission.PermissionResult;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419u: the budget must STOP the run, not label it afterwards.
 *
 * <p>★ WHAT WAS BROKEN ★ the runner collected the whole stream and
 * only then compared the elapsed time and the cost against the
 * caps. So an over-budget run finished, spent its money, and was
 * tagged "max_cost_exceeded" at the end. The class comment promised
 * "kill if exceeded" and the Javadoc promised "the run is aborted";
 * neither was true.
 *
 * <p>It was worse than that: the cost was read from a ledger the
 * bypassed engine never wrote to, so the cost cap compared against
 * zero and could not fire at all.
 *
 * <p>★ WHAT THIS PINS ★ the run stops consuming the stream the
 * moment the budget is blown — the assertions are on how MUCH of the
 * answer arrived, not only on the error string. A runner that
 * finished the run and then set an error field would still produce
 * the error string, so the error string alone proves nothing.
 */
class EvalBudgetR419uTest {

    /** A client that emits many deltas, so "stopped early" is visible. */
    private static final class ChattyClient implements ChatClient {
        private final int deltas;
        private final int in;
        private final int out;
        private final long delayMillis;

        ChattyClient(int deltas, int in, int out, long delayMillis) {
            this.deltas = deltas;
            this.in = in;
            this.out = out;
            this.delayMillis = delayMillis;
        }

        @Override
        public Stream<StreamEvent> stream(List<Message> messages, String systemPrompt,
                                          List<Tool> tools) {
            List<StreamEvent> events = new ArrayList<>();
            events.add(new StreamEvent.RunStart("run-1", "minimax"));
            events.add(new StreamEvent.Usage(in, out));
            for (int i = 0; i < deltas; i++) {
                if (delayMillis > 0) {
                    try {
                        Thread.sleep(delayMillis);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
                events.add(new StreamEvent.TextDelta("0123456789"));
            }
            events.add(new StreamEvent.RunEnd("end_turn",
                    List.of(new ContentBlock.TextBlock("done"))));
            return events.stream();
        }

        @Override
        public String modelId() {
            return "minimax";
        }
    }

    private static QueryEngine engineWith(ChatClient client) {
        AppState state = new AppState("s1", Path.of(""));
        PermissionPolicy allowAll = (tool, input, ctx) ->
                CompletableFuture.completedFuture(new PermissionResult.Allow(Map.of()));
        StreamingToolExecutor exec = new StreamingToolExecutor(allowAll, 1);
        return new QueryEngine(state, client, allowAll,
                "BASE PROMPT", m -> {}, exec, null, null);
    }

    private static EvalRequest req() {
        return new EvalRequest("A1.1.1", "A1", "a test", "a description",
                "do the thing", Map.of(), List.of(), Map.of(),
                "deterministic", List.of(), 1);
    }

    @Test
    void anOverBudgetRunStopsInsteadOfFinishing() {
        // 50 deltas of 10 chars = 500 chars if the run is drained.
        ChattyClient client = new ChattyClient(50, 1000, 1000, 0);

        EvalResult r = AgentRunner.builder().engine(engineWith(client)).build()
                .run(req(), 0, 0.0001, 60_000L);

        assertThat(r.error).isEqualTo("max_cost_exceeded");
        assertThat(r.output.length())
                .as("the run must STOP at the cap, not finish and then be labelled")
                .isLessThan(500);
        assertThat(r.costUsd).isGreaterThan(0.0);
    }

    @Test
    void aRunOverTheLatencyCapStopsToo() {
        // Each delta takes 80ms; the cap is 20ms.
        ChattyClient client = new ChattyClient(50, 0, 0, 80);

        EvalResult r = AgentRunner.builder().engine(engineWith(client)).build()
                .run(req(), 0, 5.0, 20);

        assertThat(r.error).isEqualTo("max_latency_exceeded");
        assertThat(r.output.length())
                .as("the run must STOP at the cap")
                .isLessThan(500);
    }

    @Test
    void aRunInsideTheBudgetIsNotFlagged() {
        ChattyClient client = new ChattyClient(3, 100, 100, 0);

        EvalResult r = AgentRunner.builder().engine(engineWith(client)).build()
                .run(req(), 0, 5.0, 60_000L);

        assertThat(r.error).isNull();
        assertThat(r.output).hasSize(30);
    }
}
