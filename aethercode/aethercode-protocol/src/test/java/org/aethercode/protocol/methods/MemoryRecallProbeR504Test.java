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

import org.aethercode.memory.MemoryRecallGauge;
import org.aethercode.protocol.server.JsonRpcDispatcher;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R504: the {@code memory/recallProbe} RPC -- the surface that makes the
 * memory recall MEASURABLE instead of "a human looks at it".
 *
 * <p>★ WHY THE HTTP ROUTE IS TESTED ELSEWHERE ★ the HTTP daemon has its
 * OWN hand-written dispatch switch ({@code HttpJsonRpcServer.dispatch}),
 * and a method registered on the stdio dispatcher but missing from that
 * switch is served by one daemon and DEAD in the other -- the R720
 * {@code memory/*} gap and the R419s {@code ensemble/run} gap had that
 * shape.  The HTTP route is pinned by
 * {@code HttpJsonRpcServerMemoryRecallProbeR504Test}, which lives in the
 * HTTP package because {@code dispatchOnce} is package-private.
 *
 * <p>★ WHY THE REJECTION IS PINNED ★ a case without ground truth cannot
 * be measured, and scoring it as zero would hide that.  The reply has to
 * SAY it instead of returning a number nobody can act on.
 */
class MemoryRecallProbeR504Test {

    private static Map<String, Object> params(String query, List<String> relevant) {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("id", "case-1");
        c.put("query", query);
        c.put("relevantIds", relevant);
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("k", 5);
        p.put("cases", List.of(c));
        return p;
    }

    @Test
    void theStdioDispatcher_answersMemoryRecallProbe() {
        JsonRpcDispatcher dispatcher = new JsonRpcDispatcher(msg -> {});
        MemoryMethods rpc = new MemoryMethods();
        rpc.registerAll(dispatcher);

        assertThat(dispatcher.hasMethod("memory/recallProbe"))
                .as("a fix that lands on one transport only is a half-wired fix")
                .isTrue();
    }

    @Test
    void withoutARunner_theReplySaysItIsNotConfigured() {
        MemoryMethods rpc = new MemoryMethods();

        Map<String, Object> r = rpc.recallProbe(params("q", List.of("a")));

        assertThat(r.get("ok")).isEqualTo(false);
        assertThat((String) r.get("reason")).contains("not configured");
    }

    @Test
    void aCaseWithoutRelevantIdsIsRejected() {
        MemoryMethods rpc = new MemoryMethods();
        rpc.setRecallProbeRunner((cases, k) -> Map.of("ok", true));

        Map<String, Object> r = rpc.recallProbe(params("q", List.of()));

        assertThat(r.get("ok")).isEqualTo(false);
        assertThat((String) r.get("reason")).contains("ground truth");
    }

    @Test
    void aCaseWithoutAQueryIsRejected() {
        MemoryMethods rpc = new MemoryMethods();
        rpc.setRecallProbeRunner((cases, k) -> Map.of("ok", true));

        Map<String, Object> r = rpc.recallProbe(params("", List.of("a")));

        assertThat(r.get("ok")).isEqualTo(false);
        assertThat((String) r.get("reason")).contains("query");
    }

    @Test
    void aMissingCaseListIsRejected() {
        MemoryMethods rpc = new MemoryMethods();

        Map<String, Object> r = rpc.recallProbe(Map.of("k", 5));

        assertThat(r.get("ok")).isEqualTo(false);
        assertThat((String) r.get("reason")).contains("cases");
    }

    @Test
    void theRunnerReceivesTheCasesAndTheCutOff() {
        List<MemoryRecallGauge.Case> seen = new ArrayList<>();
        int[] cut = {0};
        MemoryMethods rpc = new MemoryMethods();
        rpc.setRecallProbeRunner((cases, k) -> {
            seen.addAll(cases);
            cut[0] = k;
            return Map.of("ok", true, "macroRecall", 1.0);
        });

        Map<String, Object> r = rpc.recallProbe(params("what did we decide", List.of("mem-1")));

        assertThat(r.get("ok")).isEqualTo(true);
        assertThat(seen).hasSize(1);
        assertThat(seen.get(0).query()).isEqualTo("what did we decide");
        assertThat(seen.get(0).relevantIds()).containsExactly("mem-1");
        assertThat(cut[0]).isEqualTo(5);
    }

    @Test
    void aRunnerThatThrowsBecomesAStructuredError() {
        MemoryMethods rpc = new MemoryMethods();
        rpc.setRecallProbeRunner((cases, k) -> {
            throw new IllegalStateException("boom");
        });

        Map<String, Object> r = rpc.recallProbe(params("q", List.of("a")));

        assertThat(r.get("ok")).isEqualTo(false);
        assertThat((String) r.get("reason")).contains("boom");
    }

    @Test
    void theInstalledRunnerCanBeReadBack() {
        MemoryMethods rpc = new MemoryMethods();
        assertThat(rpc.recallProbeRunner()).isNull();

        MemoryMethods.RecallProbeRunner runner = (cases, k) -> Map.of("ok", true);
        rpc.setRecallProbeRunner(runner);

        assertThat(rpc.recallProbeRunner()).isSameAs(runner);
    }
}
