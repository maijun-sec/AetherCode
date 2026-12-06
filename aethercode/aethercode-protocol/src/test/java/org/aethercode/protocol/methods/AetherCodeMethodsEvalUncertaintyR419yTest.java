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

import org.aethercode.core.eval.EvalResult;
import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.Message;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.aethercode.sdk.AetherCodeEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419y: the uncertainty and the comparison, on the wire.
 *
 * <p>★ WHY THE WIRE MATTERS ★ the formulas and the report live in
 * core, but a report nobody can read is a report nobody reads. The
 * interval, the MDE and the comparison have to reach the client —
 * and the comparison has to answer "there is nothing to compare yet"
 * instead of a delta of zero.
 */
class AetherCodeMethodsEvalUncertaintyR419yTest {

    private static final class IdleClient implements ChatClient {
        @Override
        public Stream<StreamEvent> stream(List<Message> messages, String systemPrompt,
                                          List<Tool> tools) {
            return Stream.of(new StreamEvent.RunStart("run-1", "minimax"));
        }

        @Override
        public String modelId() {
            return "minimax";
        }
    }

    private static AetherCodeMethods methods(Path cwd) {
        AetherCodeEngine engine = new AetherCodeEngine.Builder()
                .cwd(cwd)
                .tools(List.<Tool>of())
                .build();
        engine.setChatClient(new IdleClient());
        return new AetherCodeMethods(engine, n -> { });
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object o) {
        return (Map<String, Object>) o;
    }

    private static Map<String, Object> result(String testId, int runIdx, boolean passed) {
        return Map.of(
                "testId", testId,
                "runIdx", runIdx,
                "output", "out",
                "costUsd", 0.10,
                "wallClockMs", 100L,
                "passed", passed,
                "score", passed ? 1.0 : 0.0);
    }

    @Test
    void theAggregateCarriesTheIntervalAndTheMinimumDetectableEffect(@TempDir Path tmp) {
        AetherCodeMethods m = methods(tmp);
        List<Map<String, Object>> results = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            results.add(result("A1.task-" + i, 0, true));
        }

        Map<String, Object> resp = asMap(m.evalAggregate(Map.of("results", results)));
        assertThat(resp.get("ok")).isEqualTo(true);

        @SuppressWarnings("unchecked")
        Map<String, Object> report = (Map<String, Object>) resp.get("report");
        assertThat(report).containsKeys("runCount", "taskCount", "minDetectableEffect",
                "mdeText", "byRun");
        assertThat(((Number) report.get("taskCount")).intValue()).isEqualTo(30);
        assertThat(((Number) report.get("minDetectableEffect")).doubleValue())
                .isCloseTo(0.253, org.assertj.core.data.Offset.offset(1e-3));
        assertThat((String) report.get("mdeText")).contains("25.3");

        @SuppressWarnings("unchecked")
        Map<String, Object> byCat = (Map<String, Object>) report.get("byCategory");
        @SuppressWarnings("unchecked")
        Map<String, Object> a1 = (Map<String, Object>) byCat.get("A1");
        assertThat(a1).containsKeys("passed", "taskCount", "wilsonLow", "wilsonHigh", "ciText");
        assertThat(((Number) a1.get("passed")).intValue()).isEqualTo(30);
        assertThat(((Number) a1.get("wilsonLow")).doubleValue())
                .isLessThan(((Number) a1.get("score")).doubleValue());
        // ★ the upper bound is CLAMPED at 1.0 ★ a perfect 30/30 has
        // an upper bound of exactly 1.0, not "more than the score".
        assertThat(((Number) a1.get("wilsonHigh")).doubleValue())
                .isGreaterThanOrEqualTo(((Number) a1.get("score")).doubleValue());
        assertThat(((Number) a1.get("wilsonHigh")).doubleValue()).isLessThanOrEqualTo(1.0);

        // ★ the run dimension is on the wire too ★
        @SuppressWarnings("unchecked")
        Map<String, Object> byRun = (Map<String, Object>) report.get("byRun");
        assertThat(byRun).hasSize(1);
        @SuppressWarnings("unchecked")
        Map<String, Object> run0 = (Map<String, Object>) byRun.get("0");
        assertThat(((Number) run0.get("n")).intValue()).isEqualTo(30);
        @SuppressWarnings("unchecked")
        Map<String, Object> cells = (Map<String, Object>) run0.get("byCategory");
        assertThat(cells).containsKey("A1");
    }

    @Test
    void oneReportIsNotAComparison(@TempDir Path tmp) {
        AetherCodeMethods m = methods(tmp);

        Map<String, Object> resp = asMap(m.evalCompare(Map.of()));

        assertThat(resp.get("ok")).isEqualTo(true);
        assertThat(resp.get("comparable")).isEqualTo(false);
        assertThat((String) resp.get("reason")).isNotBlank();
        // ★ "no second report" is not "no difference" ★ there is no
        // delta of zero hiding in here.
        assertThat(resp).doesNotContainKey("accuracyDelta");
    }

    @Test
    void twoAggregationsAreComparedAndTheSmallChangeIsCalledNoise(@TempDir Path tmp) {
        AetherCodeMethods m = methods(tmp);

        List<Map<String, Object>> before = new ArrayList<>();
        List<Map<String, Object>> after = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            before.add(result("A1.task-" + i, 0, i < 24));
            after.add(result("A1.task-" + i, 0, i < 26));
        }
        m.evalAggregate(Map.of("results", before));
        m.evalAggregate(Map.of("results", after));

        Map<String, Object> resp = asMap(m.evalCompare(Map.of()));
        assertThat(resp.get("ok")).isEqualTo(true);
        assertThat(resp.get("comparable")).isEqualTo(true);

        @SuppressWarnings("unchecked")
        Map<String, Object> cmp = (Map<String, Object>) resp.get("comparison");
        assertThat(cmp).containsKeys("accuracyDelta", "mde", "accuracyReadable", "summary", "categories");
        assertThat(cmp.get("accuracyReadable")).isEqualTo(false);
        assertThat((String) cmp.get("summary")).contains("读不出");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> cats = (List<Map<String, Object>>) cmp.get("categories");
        assertThat(cats).hasSize(1);
        Map<String, Object> a1 = cats.get(0);
        assertThat(a1.get("category")).isEqualTo("A1");
        assertThat(a1.get("readable")).isEqualTo(false);
        assertThat((String) a1.get("note")).contains("读不出");
    }

    @Test
    void anExplicitPairCanBeComparedToo(@TempDir Path tmp) {
        AetherCodeMethods m = methods(tmp);

        List<Map<String, Object>> before = new ArrayList<>();
        List<Map<String, Object>> after = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            before.add(result("A1.task-" + i, 0, i < 6));
            after.add(result("A1.task-" + i, 0, true));
        }

        Map<String, Object> resp = asMap(m.evalCompare(Map.of(
                "before", before,
                "after", after)));

        assertThat(resp.get("comparable")).isEqualTo(true);
        @SuppressWarnings("unchecked")
        Map<String, Object> cmp = (Map<String, Object>) resp.get("comparison");
        assertThat(cmp.get("accuracyReadable")).isEqualTo(true);
    }

    @Test
    void theDaemonRemembersTheRunsItDidAndReportsThem(@TempDir Path tmp) {
        AetherCodeMethods m = methods(tmp);
        m.recordEvalResult(new EvalResult("A1.demo", 0, "ok", List.of(),
                0.10, 10, 20, 100, null, Map.of(), 1.0, true));

        Map<String, Object> resp = asMap(m.evalLastReport(Map.of()));
        @SuppressWarnings("unchecked")
        Map<String, Object> report = (Map<String, Object>) resp.get("report");
        assertThat(report).containsKeys("minDetectableEffect", "mdeText", "byRun");
    }
}
