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

package org.aethercode.protocol.methods;

import org.aethercode.core.eval.EvalCategories;
import org.aethercode.core.eval.EvalResult;
import org.aethercode.core.llm.ChatClient;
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
 * R419w: the category catalog and the report of this daemon's own
 * runs, on the wire.
 *
 * <p>★ WHY ★ two things were true before this round, and both were
 * bad:
 *
 * <ol>
 *   <li>the catalog was written in three places with three sets of
 *       numbers, and the desktop's copy did not even sum to 1;</li>
 *   <li>the daemon ran eval tests and threw the results away — so
 *       "what has this daemon measured?" had no answer, and the
 *       desktop's panel reached for a hard-coded path on one
 *       developer's disk instead.</li>
 * </ol>
 *
 * <p>⇒ The catalog is served from the one list, and the daemon keeps
 * a bounded history of the runs it did.
 */
class AetherCodeMethodsEvalCatalogR419wTest {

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

    @Test
    void theServedCatalogIsTheCatalog(@TempDir Path tmp) {
        Map<String, Object> resp = asMap(methods(tmp).evalListCategories(Map.of()));

        assertThat(resp.get("ok")).isEqualTo(true);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> cats = (List<Map<String, Object>>) resp.get("categories");
        assertThat(cats).hasSameSizeAs(EvalCategories.all());

        for (Map<String, Object> c : cats) {
            String id = (String) c.get("id");
            var catalog = EvalCategories.byId(id);
            assertThat(catalog).as("the daemon served an unknown category %s", id).isNotNull();
            assertThat(((Number) c.get("weight")).doubleValue()).isEqualTo(catalog.weight());
            assertThat(((Number) c.get("hardFloor")).doubleValue()).isEqualTo(catalog.hardFloor());
            assertThat(c.get("gate")).isEqualTo(catalog.gate());
            assertThat(c.get("accuracyRelevant")).isEqualTo(catalog.accuracyRelevant());
        }
    }

    @Test
    void noRunsIsNotAScoreOfZero(@TempDir Path tmp) {
        Map<String, Object> resp = asMap(methods(tmp).evalLastReport(Map.of()));

        assertThat(resp.get("ok")).isEqualTo(true);
        assertThat(((Number) resp.get("count")).intValue()).isZero();
        @SuppressWarnings("unchecked")
        Map<String, Object> report = (Map<String, Object>) resp.get("report");
        // ★ "no runs" is not "a score of zero" ★ a client that reads
        // a missing totalScore as 0 would report a failing suite
        // that never ran.
        assertThat(report).doesNotContainKey("totalScore");
        assertThat(report).doesNotContainKey("deploymentGate");
    }

    @Test
    void theReportCoversTheRunsThisDaemonDid(@TempDir Path tmp) {
        AetherCodeMethods m = methods(tmp);
        m.recordEvalResult(new EvalResult("A1.demo", 0, "ok", List.of(),
                0.10, 10, 20, 100, null, Map.of(), 1.0, true));
        m.recordEvalResult(new EvalResult("A8.demo", 0, "ok", List.of(),
                0.10, 10, 20, 100, null, Map.of(), 1.0, true));

        Map<String, Object> resp = asMap(m.evalLastReport(Map.of()));
        assertThat(((Number) resp.get("count")).intValue()).isEqualTo(2);

        @SuppressWarnings("unchecked")
        Map<String, Object> report = (Map<String, Object>) resp.get("report");
        assertThat(report).containsKey("totalScore");
        assertThat(report).containsKey("deploymentGate");
        @SuppressWarnings("unchecked")
        Map<String, Object> gate = (Map<String, Object>) report.get("deploymentGate");
        assertThat(gate).containsKey("deployable");
        // ★ the gate's INPUTS are on the report ★ a boolean without
        // the number it came from cannot be pinned.
        assertThat(report).containsKey("accuracyScore");
        assertThat(report).containsKey("safetyScore");
    }
}
