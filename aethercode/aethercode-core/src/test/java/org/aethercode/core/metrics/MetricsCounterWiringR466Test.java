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

package org.aethercode.core.metrics;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import org.aethercode.core.app.AppState;
import org.aethercode.core.engine.PermissionPolicy;
import org.aethercode.core.engine.StreamingToolExecutor;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.permission.PermissionResult;
import org.aethercode.core.tool.Tool;
import org.aethercode.core.tool.ToolDef;
import org.aethercode.core.tool.ToolResultCache;
import org.aethercode.core.tool.Tools;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * R466: the counters that used to be published as a constant 0.
 *
 * <p>★ WHY THIS TEST EXISTS ★ the snapshot published "permissionDenies",
 * "cacheHits" and "cacheMisses" as numbers that could never leave zero,
 * because no production code ever incremented them. A published 0 reads
 * as "nothing happened" -- while in truth a refusal WAS happening and a
 * cache WAS being consulted on every single tool call. These cases pin
 * the wiring, so each number means what its name says.
 *
 * <p>★ THE TWO NAMES PIN ★ {@code cacheHits} and {@code l3DedupHits}
 * count the same event under two family names (the cache-usage view and
 * the compression-family view), and they are bumped at one site -- so
 * they must always carry the same number.
 */
class MetricsCounterWiringR466Test {

    /** a tool that says "hello" and counts how often it ran. */
    private static Tool echoTool(AtomicInteger ran) {
        LinkedHashMap<String, Map<String, Object>> props = new LinkedHashMap<>();
        props.put("text", Tools.stringProp("the text to echo"));
        Map<String, Object> schema = Tools.objectSchema(props, "text");
        return Tools.build(new ToolDef("echo", "echo the text", schema,
                (in, ctx) -> {
                    ran.incrementAndGet();
                    return CompletableFuture.completedFuture(Tool.ToolResult.of("hello"));
                }));
    }

    private static AppState stateWith(Tool tool) {
        AppState st = new AppState("s1", Path.of(""));
        st.toolPool().add(tool);
        return st;
    }

    private static List<StreamingToolExecutor.Event> run(
            StreamingToolExecutor exec, AppState st, String id, Map<String, Object> input) {
        return exec.run(List.of(new ContentBlock.ToolUseBlock(id, "echo", input)), st)
                .collect(Collectors.toList());
    }

    @Test
    @DisplayName("R466: a tool call the policy refused is counted as a denial")
    void aRefusedToolCallIsCountedAsADenial() {
        MetricsCollector metrics = new MetricsCollector();
        AtomicInteger ran = new AtomicInteger();
        AppState st = stateWith(echoTool(ran));
        PermissionPolicy denyAll = (tool, input, ctx) -> CompletableFuture.completedFuture(
                PermissionResult.Deny.of("denied by the test policy"));
        StreamingToolExecutor exec = new StreamingToolExecutor(denyAll, 1)
                .withMetricsCollector(metrics);

        List<StreamingToolExecutor.Event> events =
                run(exec, st, "call_1", Map.of("text", "hi"));

        assertThat(ran.get()).as("a refused tool must not run").isZero();
        assertThat(metrics.permissionDenies())
                .as("the refusal is a fact the snapshot has to carry")
                .isEqualTo(1);
        assertThat(metrics.permissionAutoApprovals())
                .as("a refusal is not an approval -- the two counters are complements")
                .isZero();
        boolean refused = events.stream()
                .filter(e -> e instanceof StreamingToolExecutor.Event.Completed)
                .map(e -> (StreamingToolExecutor.Event.Completed) e)
                .anyMatch(c -> c.isError());
        assertThat(refused).as("the caller has to see the refusal").isTrue();
    }

    @Test
    @DisplayName("R466: the cache lookup is a census -- a miss and a hit")
    void theCacheLookupIsACensus() {
        MetricsCollector metrics = new MetricsCollector();
        AtomicInteger ran = new AtomicInteger();
        AppState st = stateWith(echoTool(ran));
        StreamingToolExecutor exec = new StreamingToolExecutor(PermissionPolicy.allowAll(), 1)
                .withMetricsCollector(metrics)
                .withToolResultCache(new ToolResultCache(16, 60_000L));

        run(exec, st, "call_1", Map.of("text", "hi"));
        assertThat(metrics.cacheMisses())
                .as("the first lookup found nothing -- that is a miss")
                .isEqualTo(1);
        assertThat(metrics.cacheHits()).as("no hit yet").isZero();
        assertThat(ran.get()).as("the tool really ran on the miss").isEqualTo(1);

        run(exec, st, "call_2", Map.of("text", "hi"));
        assertThat(metrics.cacheHits())
                .as("the second lookup found the entry -- that is a hit")
                .isEqualTo(1);
        assertThat(metrics.cacheMisses()).as("the miss count does not move").isEqualTo(1);
        assertThat(ran.get()).as("a hit short-circuits the tool").isEqualTo(1);
    }

    @Test
    @DisplayName("R466: the two names of one cache hit always carry the same number")
    void theTwoNamesOfOneCacheHitCarryTheSameNumber() {
        MetricsCollector metrics = new MetricsCollector();
        AtomicInteger ran = new AtomicInteger();
        AppState st = stateWith(echoTool(ran));
        StreamingToolExecutor exec = new StreamingToolExecutor(PermissionPolicy.allowAll(), 1)
                .withMetricsCollector(metrics)
                .withToolResultCache(new ToolResultCache(16, 60_000L));

        run(exec, st, "call_1", Map.of("text", "hi"));
        run(exec, st, "call_2", Map.of("text", "hi"));

        assertThat(metrics.cacheHits())
                .as("the cache-usage name and the compression-family name count the "
                        + "same event, so they cannot disagree")
                .isEqualTo(metrics.l3DedupHits());
    }

    @Test
    @DisplayName("R466: the published hit rate is a measurement, not a constant")
    void thePublishedHitRateIsAMeasurement() {
        MetricsCollector metrics = new MetricsCollector();
        AtomicInteger ran = new AtomicInteger();
        AppState st = stateWith(echoTool(ran));
        StreamingToolExecutor exec = new StreamingToolExecutor(PermissionPolicy.allowAll(), 1)
                .withMetricsCollector(metrics)
                .withToolResultCache(new ToolResultCache(16, 60_000L));

        run(exec, st, "call_1", Map.of("text", "hi"));
        run(exec, st, "call_2", Map.of("text", "hi"));

        Map<String, Object> snapshot = metrics.snapshot();
        assertThat((Double) snapshot.get("cacheHitRate"))
                .as("one hit out of two lookups -- before the wiring this could only "
                        + "ever be 0.0, because neither counter moved")
                .isEqualTo(0.5d);
        assertThat((Long) snapshot.get("cacheHits")).isEqualTo(1L);
        assertThat((Long) snapshot.get("cacheMisses")).isEqualTo(1L);
    }
}
