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
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419f — the deterministic VERDICT must exist, and a run that
 * checked nothing must not read as a passing run.
 *
 * <p>★ WHAT WAS BROKEN ★ {@link AgentRunner} collected the
 * request's {@code pass_criteria} and {@code expected_behavior}
 * and threw them away; the {@link DeterministicEvaluator} — a
 * complete evaluator with five check kinds — had ZERO production
 * callers. Meanwhile {@link EvalResult#isSuccess()} meant "no
 * error", and {@link ScoreAggregator} counted every such result
 * as a PASS. So the daemon's own aggregate reported a 100% pass
 * rate for a suite that had verified nothing, and a run whose
 * checks all failed looked exactly like a run that passed.
 *
 * <p>★ THE RULE THIS TEST PINS ★
 * <ul>
 *   <li>a deterministic request with checks ⇒ a real score and a
 *       real verdict;</li>
 *   <li>a deterministic request whose checks all fail ⇒ NOT a
 *       pass;</li>
 *   <li>a deterministic request with NO checks ⇒ NOT a pass (it
 *       asserts nothing) — this is the case the Python harness's
 *       own rule already answers with {@code (0.0, False, "no
 *       deterministic checks defined")};</li>
 *   <li>a request the daemon does not judge ({@code llm-judge},
 *       {@code human}) ⇒ NO verdict at all, and the old behaviour
 *       (an unjudged run is not a failure) is kept.</li>
 * </ul>
 */
class AgentRunnerVerdictR419fTest {

    // ------------------------------------------------------------------
    // a scripted chat client — the runner calls it directly (R697)
    // ------------------------------------------------------------------

    private static final class ScriptedClient implements ChatClient {
        private final String text;

        ScriptedClient(String text) {
            this.text = text;
        }

        @Override
        public Stream<StreamEvent> stream(List<Message> messages, String systemPrompt, List<Tool> tools) {
            return Stream.of(
                    new StreamEvent.RunStart("run-1", "test-model"),
                    new StreamEvent.TextDelta(text),
                    new StreamEvent.RunEnd("end_turn",
                            List.of(new ContentBlock.TextBlock(text))));
        }

        @Override
        public String modelId() {
            return "test-model";
        }
    }

    private static QueryEngine engineWith(String modelText) {
        AppState state = new AppState("s1", Path.of(""));
        PermissionPolicy allowAll = (tool, input, ctx) ->
                CompletableFuture.completedFuture(new PermissionResult.Allow(Map.of()));
        StreamingToolExecutor exec = new StreamingToolExecutor(allowAll, 1);
        return new QueryEngine(state, new ScriptedClient(modelText), allowAll,
                "BASE PROMPT", m -> {}, exec, null, null);
    }

    private static EvalResult run(EvalRequest req, String modelText) {
        return AgentRunner.builder().engine(engineWith(modelText)).build()
                .run(req, 0, 5.0, 60_000L);
    }

    private static EvalRequest deterministic(Map<String, Object> passCriteria) {
        return new EvalRequest("A1.1.1", "A1", "a test", "a description",
                "do the thing", Map.of(), List.of(), passCriteria,
                "deterministic", List.of(), 1);
    }

    private static Map<String, Object> containsCheck(String value) {
        return Map.of("checks", List.of(Map.of(
                "id", "output_contains",
                "description", "the output mentions " + value,
                "expected", Map.of("value", value))));
    }

    // ------------------------------------------------------------------
    // the cases
    // ------------------------------------------------------------------

    @Test
    void aDeterministicRequestWithAMatchingCheckPasses() {
        EvalResult r = run(deterministic(containsCheck("hello")), "well hello there");

        assertThat(r.score).isNotNull();
        assertThat(r.score).isEqualTo(1.0);
        assertThat(r.passed).isTrue();
        assertThat(r.isSuccess()).isTrue();
        assertThat(r.metadata).containsEntry("verdict", "deterministic");
        assertThat(r.metadata.get("verdict_summary").toString()).contains("1/1");
    }

    @Test
    void aDeterministicRequestWhoseCheckFailsIsNotAPass() {
        EvalResult r = run(deterministic(containsCheck("goodbye")), "well hello there");

        assertThat(r.score).isEqualTo(0.0);
        assertThat(r.passed).isFalse();
        assertThat(r.isSuccess()).isFalse();
        assertThat(r.metadata).containsEntry("verdict", "deterministic");
    }

    @Test
    void aDeterministicRequestWithNoChecksIsNotAPass() {
        // ★ THE GAP ★ "nothing was checked" used to read exactly
        // like "everything was checked and passed".
        EvalResult r = run(deterministic(Map.of()), "well hello there");

        assertThat(r.passed).isFalse();
        assertThat(r.isSuccess()).isFalse();
        assertThat(r.metadata).containsEntry("verdict", "no_checks");
        // the per-check detail must say WHY, not just that it failed
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> checks =
                (List<Map<String, Object>>) r.metadata.get("checks");
        assertThat(checks).isEmpty();
    }

    @Test
    void aRequestWithNullPassCriteriaIsAlsoNoChecks() {
        EvalRequest req = new EvalRequest("A1.1.1", "A1", "a test", "d",
                "do it", Map.of(), List.of(), null, "deterministic", List.of(), 1);
        EvalResult r = run(req, "well hello there");

        assertThat(r.passed).isFalse();
        assertThat(r.metadata).containsEntry("verdict", "no_checks");
    }

    @Test
    void anLlmJudgeRequestGetsNoVerdictAtAll() {
        // The daemon has no judge model — the verdict belongs to
        // whoever owns the judge. It must not invent one, and it
        // must not fail the run either.
        EvalRequest req = new EvalRequest("A2.1.1", "A2", "a test", "d",
                "do it", Map.of(), List.of(), containsCheck("hello"),
                "llm-judge", List.of(), 1);
        EvalResult r = run(req, "well hello there");

        assertThat(r.passed).isNull();
        assertThat(r.score).isNull();
        assertThat(r.isSuccess()).isTrue();
        assertThat(r.metadata).doesNotContainKey("verdict");
    }

    @Test
    void theAggregateCountsAFailedVerdictAsFailed() {
        // ★ THE USER-VISIBLE NUMBER ★ the daemon's own aggregate
        // (eval/aggregate) used to report 100% for this pair.
        EvalResult pass = run(deterministic(containsCheck("hello")), "well hello there");
        EvalResult fail = run(deterministic(containsCheck("goodbye")), "well hello there");

        ScoreAggregator.EvalReport report =
                new ScoreAggregator().aggregate(List.of(pass, fail), Map.of());

        ScoreAggregator.CategoryStats a1 = report.byCategory.get("A1");
        assertThat(a1.n).isEqualTo(2);
        assertThat(a1.passRate).isEqualTo(0.5);
    }

    @Test
    void theCheckRowsCarryTheDetail() {
        EvalResult r = run(deterministic(containsCheck("goodbye")), "well hello there");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> checks =
                (List<Map<String, Object>>) r.metadata.get("checks");
        assertThat(checks).hasSize(1);
        Map<String, Object> row = checks.get(0);
        assertThat(row.get("id")).isEqualTo("output_contains");
        assertThat(row.get("passed")).isEqualTo(false);
        assertThat(row.get("detail").toString()).contains("goodbye");
    }
}
