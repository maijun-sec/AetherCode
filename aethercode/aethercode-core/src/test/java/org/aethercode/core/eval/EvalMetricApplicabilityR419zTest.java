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
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */

package org.aethercode.core.eval;

import org.aethercode.core.app.AppState;
import org.aethercode.core.cost.CostTracker;
import org.aethercode.core.engine.PermissionPolicy;
import org.aethercode.core.engine.QueryEngine;
import org.aethercode.core.engine.StreamingToolExecutor;
import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.metrics.MetricsCollector;
import org.aethercode.core.permission.PermissionResult;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419z: A COUNTER THE RUN COULD NOT MOVE MUST NOT LOOK LIKE ZERO.
 *
 * <p>★ THE DEFECT ★ the eval sandbox offers five file tools. The
 * decomposition counters — sub-tasks started, sub-tasks ended,
 * sub-agents spawned — are moved by the plan tool and the spawn tool,
 * neither of which is in that sandbox. So they were structurally zero
 * in every eval run, and they were published as zeros. A zero in a
 * metrics snapshot is read as a measurement: "the agent spawned no
 * sub-agent". The truth is "the run could not spawn one".
 *
 * <p>★ WHAT IS PINNED ★
 *
 * <ul>
 *   <li>the applicability table is derived from the run's own tool
 *       pool, not hard-coded per call site;</li>
 *   <li>a counter the pool could not move is LEFT OUT of the
 *       published metrics — absence, not a zero;</li>
 *   <li>the names of the counters left out are published next to
 *       them, with a reason;</li>
 *   <li>and the end-to-end shape: an eval run's metadata carries no
 *       zero for a counter the sandbox could not move.</li>
 * </ul>
 */
class EvalMetricApplicabilityR419zTest {

    /**
     * ★ R420e: THE POOL, NOT THE ALLOWLIST ★ these assertions used to
     * ask the question about {@code EvalSandbox.DEFAULT_ALLOWED_TOOLS},
     * which was the sandbox's whole tool set at the time. The allowlist
     * grew in R420e (it now carries the plan tool and the delegation
     * tool), so asking it again would answer a different question — and
     * a wrong one. The question these assertions mean is "a run that was
     * never offered the tool that moves the counter".
     */
    private static final Set<String> FILE_TOOLS_ONLY =
            Set.of("file_read", "file_write", "file_edit", "glob", "grep");

    // ------------------------------------------------------------------
    // the table
    // ------------------------------------------------------------------

    @Test
    void aRunOfferedOnlyFileToolsCanMeasureNoneOfTheDecompositionCounters() {
        Set<String> notApplicable = EvalMetricApplicability.notApplicable(
                FILE_TOOLS_ONLY);

        assertThat(notApplicable)
                .as("a run that was never offered the plan tool or the spawn tool "
                        + "can move none of the decomposition counters")
                .containsExactlyInAnyOrderElementsOf(
                        EvalMetricApplicability.allCounters());
    }

    @Test
    void aPoolWithTheSpawnToolCanMeasureTheSpawnCounter() {
        Set<String> notApplicable = EvalMetricApplicability.notApplicable(
                Set.of("file_write", "spawn_agent"));

        assertThat(notApplicable)
                .as("the spawn counter becomes measurable as soon as the tool that "
                        + "moves it is in the pool")
                .containsExactlyInAnyOrderElementsOf(
                        EvalMetricApplicability.countersOf("plan_decomposition"))
                .doesNotContain(MetricsCollector.SUB_AGENTS_SPAWNED);
    }

    @Test
    void aPoolWithThePlanToolCanMeasureTheTodoCounters() {
        Set<String> notApplicable = EvalMetricApplicability.notApplicable(
                Set.of("file_write", "todo_write"));

        assertThat(notApplicable)
                .containsExactly(MetricsCollector.SUB_AGENTS_SPAWNED)
                .doesNotContain(MetricsCollector.SUB_TASKS_STARTED,
                        MetricsCollector.SUB_TASKS_ENDED);
    }

    @Test
    void anEmptyPoolMeasuresNothing() {
        assertThat(EvalMetricApplicability.notApplicable(Set.of()))
                .as("no tools means no counter could move")
                .containsExactlyInAnyOrderElementsOf(
                        EvalMetricApplicability.allCounters());
    }

    // ------------------------------------------------------------------
    // the published shape
    // ------------------------------------------------------------------

    @Test
    void publishedMetricsDropsExactlyTheCountersThatWereNotMeasured() {
        Map<String, Object> snapshot = new java.util.LinkedHashMap<>();
        snapshot.put("toolCalls", 7L);
        snapshot.put("subTasksStarted", 0L);
        snapshot.put("subTasksEnded", 0L);
        snapshot.put("subAgentsSpawned", 0L);

        Set<String> notApplicable = EvalMetricApplicability.notApplicable(
                FILE_TOOLS_ONLY);
        Map<String, Object> published = EvalMetricApplicability.publishedMetrics(
                snapshot, notApplicable);

        assertThat(published)
                .as("the counters the run could not move must be ABSENT — a zero "
                        + "in a metrics map is read as a measurement")
                .doesNotContainKeys("subTasksStarted", "subTasksEnded", "subAgentsSpawned");
        assertThat(published)
                .as("the counters the run DID measure stay")
                .containsEntry("toolCalls", 7L);
    }

    @Test
    void theReasonSaysNotMeasuredAndNamesTheCounters() {
        Set<String> notApplicable = EvalMetricApplicability.notApplicable(
                FILE_TOOLS_ONLY);
        String reason = EvalMetricApplicability.reason(notApplicable);

        assertThat(reason)
                .as("the reason is what a reader sees; it must say 'not measured', "
                        + "not leave 'zero' to be inferred")
                .contains("not measured")
                .contains("subTasksStarted")
                .contains("subAgentsSpawned");
        assertThat(EvalMetricApplicability.reason(Set.of()))
                .as("an empty list means everything was measured")
                .contains("every counter");
    }

    // ------------------------------------------------------------------
    // end to end: the run's own metadata
    // ------------------------------------------------------------------

    @Test
    @SuppressWarnings("unchecked")
    void anEvalRunDoesNotPublishAZeroForACounterItCouldNotMeasure() {
        EvalResult r = AgentRunner.builder()
                .engine(engineWith(new TextOnlyClient()))
                .toolPool(List.of(new FakeTool("file_write")))
                .build()
                .run(simpleRequest(), 0, 5.0, 60_000L);

        Map<String, Object> metrics = (Map<String, Object>) r.metadata.get("metrics");
        assertThat(metrics)
                .as("the run's metrics must not carry a zero for a counter the "
                        + "sandbox could not move")
                .doesNotContainKeys("subTasksStarted", "subTasksEnded", "subAgentsSpawned");
        assertThat(metrics)
                .as("but the counters the run DID measure are still there")
                .containsKey("toolCalls");

        List<String> notApplicable = (List<String>) r.metadata.get("metrics_not_applicable");
        assertThat(notApplicable)
                .as("the names of the counters left out must be published next to them")
                .containsExactlyInAnyOrderElementsOf(
                        EvalMetricApplicability.allCounters());

        assertThat((String) r.metadata.get("metrics_not_applicable_reason"))
                .as("and a reader must be told what a missing counter means")
                .contains("not measured");
    }

    @Test
    @SuppressWarnings("unchecked")
    void theReportCollectsWhatTheSuiteDidNotMeasure() {
        EvalResult r = AgentRunner.builder()
                .engine(engineWith(new TextOnlyClient()))
                .toolPool(List.of(new FakeTool("file_write")))
                .build()
                .run(simpleRequest(), 0, 5.0, 60_000L);

        var report = new ScoreAggregator().aggregate(List.of(r), Map.of());

        assertThat(report.notApplicableMetrics)
                .as("the scorecard must say what the suite did not measure — "
                        + "otherwise the reader assumes zero")
                .containsExactlyInAnyOrderElementsOf(
                        EvalMetricApplicability.allCounters());
    }

    // ------------------------------------------------------------------
    // scaffolding
    // ------------------------------------------------------------------

    private static EvalRequest simpleRequest() {
        return new EvalRequest("A1.demo", "A1", "a test", "a description",
                "say hello", Map.of(), List.of(), Map.of(), "deterministic", List.of(), 1);
    }

    private static QueryEngine engineWith(ChatClient client) {
        AppState state = new AppState("s1", Path.of(""));
        PermissionPolicy allowAll = (tool, input, ctx) ->
                CompletableFuture.completedFuture(new PermissionResult.Allow(Map.of()));
        StreamingToolExecutor exec = new StreamingToolExecutor(allowAll, 1);
        return new QueryEngine(state, client, allowAll,
                "BASE PROMPT", m -> { }, null, new CostTracker(), exec, null, null);
    }

    /** A client that answers in one turn and calls no tools. */
    private static final class TextOnlyClient implements ChatClient {
        @Override
        public Stream<StreamEvent> stream(List<org.aethercode.core.message.Message> messages,
                                          String systemPrompt, List<Tool> tools) {
            List<StreamEvent> events = new java.util.ArrayList<>();
            events.add(new StreamEvent.Usage(10, 5));
            events.add(new StreamEvent.TextDelta("hello"));
            events.add(new StreamEvent.RunEnd("end_turn", List.of(
                    new ContentBlock.TextBlock("hello"))));
            return events.stream();
        }

        @Override
        public String modelId() { return "fake"; }
    }

    /** A tool that does nothing — the run never needs to call it. */
    private static final class FakeTool implements Tool {
        private final String name;

        FakeTool(String name) { this.name = name; }

        @Override public String name() { return name; }
        @Override public String description() { return "a fake tool"; }
        @Override public Map<String, Object> inputSchema() { return Map.of("type", "object"); }

        @Override
        public CompletableFuture<PermissionResult> checkPermissions(
                Map<String, Object> input, CallContext ctx) {
            return CompletableFuture.completedFuture(new PermissionResult.Allow(input));
        }

        @Override
        public CompletableFuture<ToolResult> call(Map<String, Object> input, CallContext ctx) {
            return CompletableFuture.completedFuture(ToolResult.of("ok"));
        }
    }
}
