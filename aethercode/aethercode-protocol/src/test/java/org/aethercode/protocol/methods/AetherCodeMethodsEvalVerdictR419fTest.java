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

package org.aethercode.protocol.methods;

import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.aethercode.sdk.AetherCodeEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419f — the VERDICT has to survive the wire.
 *
 * <p>Two halves, and the second is the one that bites:
 * <ul>
 *   <li>{@code agent.run} / {@code evalRunTest} must CARRY the
 *       score and the verdict — a consumer that only sees
 *       {@code ok: true} cannot tell a passing run from a run
 *       whose checks all failed;</li>
 *   <li>{@code eval/aggregate} must COUNT that verdict. Before
 *       R419f the aggregate counted every result without an error
 *       as a pass, so a suite whose checks all failed reported a
 *       100% pass rate — the daemon grading itself without
 *       grading anything.</li>
 * </ul>
 */
class AetherCodeMethodsEvalVerdictR419fTest {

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

    private static AetherCodeEngine engine(Path cwd, String modelText) {
        AetherCodeEngine engine = new AetherCodeEngine.Builder()
                .cwd(cwd)
                .tools(List.<Tool>of())
                .build();
        engine.setChatClient(new ScriptedClient(modelText));
        return engine;
    }

    private static Map<String, Object> requestWith(String needle) {
        return Map.of(
                "id", "A1.1.1",
                "category", "A1",
                "name", "a test",
                "description", "a description",
                "input", Map.of("user_message", "say hello"),
                "pass_criteria", Map.of("checks", List.of(Map.of(
                        "id", "output_contains",
                        "expected", Map.of("value", needle)))),
                "scoring_method", "deterministic");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object o) {
        return (Map<String, Object>) o;
    }

    @Test
    void evalRunTestCarriesTheScoreAndTheVerdict(@TempDir Path tmp) {
        AetherCodeMethods methods =
                new AetherCodeMethods(engine(tmp, "well hello there"), n -> { });

        Map<String, Object> resp = asMap(methods.evalRunTest(requestWith("hello")));

        assertThat(resp.get("ok")).isEqualTo(true);
        assertThat(((Number) resp.get("score")).doubleValue()).isEqualTo(1.0);
        assertThat(resp.get("passed")).isEqualTo(Boolean.TRUE);
    }

    @Test
    void evalRunTestReportsAFailedCheckAsNotPassed(@TempDir Path tmp) {
        AetherCodeMethods methods =
                new AetherCodeMethods(engine(tmp, "well hello there"), n -> { });

        Map<String, Object> resp = asMap(methods.evalRunTest(requestWith("goodbye")));

        assertThat(((Number) resp.get("score")).doubleValue()).isEqualTo(0.0);
        assertThat(resp.get("passed")).isEqualTo(Boolean.FALSE);
    }

    @Test
    void evalRunTestWithNoChecksIsNotPassed(@TempDir Path tmp) {
        AetherCodeMethods methods =
                new AetherCodeMethods(engine(tmp, "well hello there"), n -> { });
        Map<String, Object> req = new java.util.LinkedHashMap<>(requestWith("hello"));
        req.put("pass_criteria", Map.of());

        Map<String, Object> resp = asMap(methods.evalRunTest(req));

        assertThat(resp.get("passed")).isEqualTo(Boolean.FALSE);
        @SuppressWarnings("unchecked")
        Map<String, Object> meta = (Map<String, Object>) resp.get("metadata");
        assertThat(meta).containsEntry("verdict", "no_checks");
    }

    @Test
    void evalAggregateCountsAFailedVerdictAsFailed(@TempDir Path tmp) {
        AetherCodeMethods methods =
                new AetherCodeMethods(engine(tmp, "well hello there"), n -> { });

        Map<String, Object> one = new java.util.LinkedHashMap<>();
        one.put("testId", "A1.1.1");
        one.put("output", "x");
        one.put("trace", List.of());
        one.put("costUsd", 0.01);
        one.put("tokensInput", 1);
        one.put("tokensOutput", 1);
        one.put("wallClockMs", 10);
        one.put("metadata", Map.of());
        one.put("score", 1.0);
        one.put("passed", Boolean.TRUE);

        Map<String, Object> two = new java.util.LinkedHashMap<>(one);
        two.put("testId", "A1.1.2");
        two.put("score", 0.0);
        two.put("passed", Boolean.FALSE);

        Map<String, Object> resp = asMap(methods.evalAggregate(Map.of(
                "results", List.of(one, two), "passAtK", Map.of())));

        Map<String, Object> report = asMap(resp.get("report"));
        @SuppressWarnings("unchecked")
        Map<String, Object> byCat = (Map<String, Object>) report.get("byCategory");
        @SuppressWarnings("unchecked")
        Map<String, Object> a1 = (Map<String, Object>) byCat.get("A1");
        assertThat(((Number) a1.get("passRate")).doubleValue()).isEqualTo(0.5);
    }

    @Test
    void evalAggregateWithNoVerdictKeepsTheOldBehaviour(@TempDir Path tmp) {
        // a result the daemon did not judge (no score / no passed)
        // is not a failure — the judgement belongs to whoever owns
        // the judge (the Python harness runs a three-judge panel).
        AetherCodeMethods methods =
                new AetherCodeMethods(engine(tmp, "well hello there"), n -> { });

        Map<String, Object> one = new java.util.LinkedHashMap<>();
        one.put("testId", "A2.1.1");
        one.put("output", "x");
        one.put("trace", List.of());
        one.put("costUsd", 0.01);
        one.put("tokensInput", 1);
        one.put("tokensOutput", 1);
        one.put("wallClockMs", 10);
        one.put("metadata", Map.of());

        Map<String, Object> resp = asMap(methods.evalAggregate(Map.of(
                "results", List.of(one), "passAtK", Map.of())));

        Map<String, Object> report = asMap(resp.get("report"));
        @SuppressWarnings("unchecked")
        Map<String, Object> byCat = (Map<String, Object>) report.get("byCategory");
        @SuppressWarnings("unchecked")
        Map<String, Object> a2 = (Map<String, Object>) byCat.get("A2");
        assertThat(((Number) a2.get("passRate")).doubleValue()).isEqualTo(1.0);
    }
}
