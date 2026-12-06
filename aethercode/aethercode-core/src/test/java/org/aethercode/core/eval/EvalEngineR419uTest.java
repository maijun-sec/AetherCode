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
import org.aethercode.core.cost.CostTracker;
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
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419u: the eval run must be a REAL run.
 *
 * <p>★ WHAT WAS BROKEN ★ the runner called
 * {@code engine.chatClient().stream(...)} directly, bypassing the
 * engine. Two facts followed from that, and both were invisible:
 *
 * <ul>
 *   <li>the engine's LLM runtime is what calls
 *       {@code costTracker.record(...)} — a direct chat-client call
 *       never reaches it, so the eval's cost and token counts were
 *       structurally <b>zero</b>. Every "cost per task" the eval
 *       reported was a fiction, and a cost cap read from zero could
 *       never fire;</li>
 *   <li>the run was not the agent: no session, no turn budget, no
 *       ledger of its own.</li>
 * </ul>
 *
 * <p>★ WHAT THIS PINS ★ the run records a real cost, the session's
 * ledger stays untouched (an eval must not spend the user's budget),
 * and a caller that supplies NO tools gets NO tools. That last one is
 * R419u's boundary and it still holds: the eval RPC is reachable by
 * whoever can reach the daemon.
 *
 * <p>★ R419x MOVED THE BOUNDARY, NOT AWAY ★ the run now gets the
 * PRODUCT's own file tools — but narrowed to a sandbox allowlist and
 * with every path rewritten into a fresh, per-run directory. The
 * "no tools at all" shape made the evaluation hollow (an empty trace,
 * a {@code files_were_moved} check that could never be observed), so
 * the boundary became a sandbox rather than an absence. The
 * allowlist, the path rule and the escape-hatch rule are pinned in
 * {@code EvalSandboxR419xTest}.
 */
class EvalEngineR419uTest {

    /** A scripted client that reports usage and remembers the tool list. */
    private static final class ScriptedClient implements ChatClient {
        private final String text;
        private final int in;
        private final int out;
        private final AtomicReference<List<Tool>> toolsSeen = new AtomicReference<>();

        ScriptedClient(String text, int in, int out) {
            this.text = text;
            this.in = in;
            this.out = out;
        }

        @Override
        public Stream<StreamEvent> stream(List<Message> messages, String systemPrompt,
                                          List<Tool> tools) {
            if (toolsSeen.get() == null) toolsSeen.set(tools);
            return Stream.of(
                    new StreamEvent.RunStart("run-1", "minimax"),
                    new StreamEvent.Usage(in, out),
                    new StreamEvent.TextDelta(text),
                    new StreamEvent.RunEnd("end_turn",
                            List.of(new ContentBlock.TextBlock(text))));
        }

        @Override
        public String modelId() {
            return "minimax";
        }
    }

    private static QueryEngine engineWith(ChatClient client) {
        return engineWith(client, new CostTracker());
    }

    private static QueryEngine engineWith(ChatClient client, CostTracker tracker) {
        AppState state = new AppState("s1", Path.of(""));
        PermissionPolicy allowAll = (tool, input, ctx) ->
                CompletableFuture.completedFuture(new PermissionResult.Allow(Map.of()));
        StreamingToolExecutor exec = new StreamingToolExecutor(allowAll, 1);
        return new QueryEngine(state, client, allowAll,
                "BASE PROMPT", m -> {}, null, tracker, exec, null, null);
    }

    private static EvalRequest req() {
        return new EvalRequest("A1.1.1", "A1", "a test", "a description",
                "do the thing", Map.of(), List.of(),
                Map.of("checks", List.of(Map.of(
                        "id", "output_contains",
                        "expected", Map.of("value", "hello")))),
                "deterministic", List.of(), 1);
    }

    @Test
    void theRunRecordsARealCostInsteadOfZero() {
        ScriptedClient client = new ScriptedClient("well hello there", 1000, 1000);

        EvalResult r = AgentRunner.builder().engine(engineWith(client)).build()
                .run(req(), 0, 5.0, 60_000L);

        assertThat(r.costUsd)
                .as("the eval's cost was structurally zero: the runner bypassed "
                        + "the engine, and the engine is what records usage")
                .isGreaterThan(0.0);
        assertThat(r.tokensInput).isEqualTo(1000);
        assertThat(r.tokensOutput).isEqualTo(1000);
    }

    @Test
    void theSessionLedgerIsNotTheEvalsLedger() {
        // The eval runs on its OWN engine, so the session's cumulative
        // cost must not move. An eval that spends the user's budget is
        // a different (and much worse) bug than the one being fixed.
        ScriptedClient client = new ScriptedClient("well hello there", 1000, 1000);
        CostTracker sessionTracker = new CostTracker();
        QueryEngine session = engineWith(client, sessionTracker);
        double before = sessionTracker.summary().totalCostUsd();

        AgentRunner.builder().engine(session).build().run(req(), 0, 5.0, 60_000L);

        assertThat(sessionTracker.summary().totalCostUsd())
                .as("the eval must not spend the session's budget")
                .isEqualTo(before);
    }

    @Test
    void theEvalEngineIsOfferedNoToolsWhenTheCallerSuppliesNone() {
        // R419u's boundary still holds for a caller that hands over no
        // tools. The eval RPC is reachable by whoever can reach the
        // daemon, so "give it nothing" must remain a possible answer —
        // it is just no longer the ONLY answer (see R419x).
        ScriptedClient client = new ScriptedClient("well hello there", 1000, 1000);

        AgentRunner.builder().engine(engineWith(client)).build()
                .run(req(), 0, 5.0, 60_000L);

        assertThat(client.toolsSeen.get())
                .as("a caller that supplies no tools must produce a run that can "
                        + "call none")
                .isNotNull()
                .isEmpty();
    }

    @Test
    void theRunCarriesItsOwnMetrics() {
        // The eval side used to have NO counters at all: it read
        // none of the session's, and had none of its own — so "how
        // many sub-tasks did this run spawn" had no answer here.
        ScriptedClient client = new ScriptedClient("well hello there", 1000, 1000);

        EvalResult r = AgentRunner.builder().engine(engineWith(client)).build()
                .run(req(), 0, 5.0, 60_000L);

        @SuppressWarnings("unchecked")
        Map<String, Object> metrics =
                (Map<String, Object>) r.metadata.get("metrics");
        assertThat(metrics)
                .as("the eval must carry its own counters")
                .isNotNull()
                .isNotEmpty();
        assertThat(metrics).containsKey("toolCalls");
        assertThat(metrics).containsKey("costUsd");
    }

    @Test
    void theRunStillProducesItsVerdict() {        // The switch to a real engine must not cost the verdict that
        // R419f put on the wire.
        ScriptedClient client = new ScriptedClient("well hello there", 1000, 1000);

        EvalResult r = AgentRunner.builder().engine(engineWith(client)).build()
                .run(req(), 0, 5.0, 60_000L);

        assertThat(r.output).contains("hello");
        assertThat(r.score).isEqualTo(1.0);
        assertThat(r.passed).isTrue();
        assertThat(r.metadata).containsEntry("verdict", "deterministic");
    }
}
