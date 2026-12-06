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
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R420b: THE REPORT SAYS WHAT THE RUN NEVER TRIED.
 *
 * <p>★ THE PROBLEM ★ R419z stopped the eval from publishing a fake
 * zero for a counter its sandbox could never move. That fixed the
 * instrument level. But the report still spoke in <b>counters</b>:
 * "these three numbers are missing". A reader of a scorecard does not
 * care which counters are absent — they want to know <b>what the run
 * never tried</b>. The honest answer is a capability: "this run never
 * covered multi-agent delegation, and it never covered plan
 * decomposition". Without that sentence, a scorecard that says nothing
 * about delegation reads like a scorecard that found delegation
 * unremarkable.
 *
 * <p>★ WHY THE CAPABILITY IS THE ROOT ★ the counter→tool map used to
 * be hand-written; now it is DERIVED from the capability table. Two
 * hand-written lists would be free to disagree, and the disagreement
 * would show up as a counter published as a fake zero — the exact
 * defect R419z was about.
 *
 * <p>★ WHAT IS PINNED HERE ★
 * <ul>
 *   <li>the counter→tool map is derived from the capability table (one list);</li>
 *   <li>a run offered only the file tools covers <b>no</b> capability at all;</li>
 *   <li>★ R420e: the coverage is read off <b>the pool the run was
 *       offered</b>, not off the sandbox's allowlist — the allowlist is
 *       an upper bound, and since R420e it contains the delegation tool,
 *       so a report that read coverage off it would claim delegation
 *       for every run, including the ones that had no way to
 *       delegate;</li>
 *   <li>adding the spawn tool covers delegation and nothing else;</li>
 *   <li>the coverage map publishes the <b>covered</b> capabilities too;</li>
 *   <li>the reason names the <b>capability</b>, not the counter;</li>
 *   <li>and the end-to-end shape: a run's metadata and the report both
 *       carry the capability level.</li>
 * </ul>
 */
class EvalCapabilityCoverageR420bTest {

    // ------------------------------------------------------------------
    // one list
    // ------------------------------------------------------------------

    @Test
    void theCounterMapIsDerivedFromTheCapabilityTable() {
        assertThat(EvalMetricApplicability.CAPABILITIES)
                .as("★ THE TABLE MUST NOT BE EMPTY ★ every assertion below would "
                        + "pass vacuously on an empty table")
                .isNotEmpty();

        for (EvalMetricApplicability.Capability c : EvalMetricApplicability.CAPABILITIES) {
            assertThat(c.counters())
                    .as("a capability that governs no counter cannot be reported as "
                            + "uncovered — the reader would be told about a thing the "
                            + "report never measured")
                    .isNotEmpty();
            for (String counter : c.counters()) {
                assertThat(EvalMetricApplicability.COUNTER_CAPABILITIES.get(counter))
                        .as("the counter→tool map must be INVERTED out of the "
                                + "capability table, not written beside it")
                        .containsExactlyInAnyOrderElementsOf(c.tools());
                assertThat(EvalMetricApplicability.COUNTER_CAPABILITY.get(counter))
                        .isEqualTo(c.name());
            }
        }
    }

    @Test
    void everyCounterBelongsToAKnownCapability() {
        for (String counter : EvalMetricApplicability.COUNTER_CAPABILITIES.keySet()) {
            assertThat(EvalMetricApplicability.COUNTER_CAPABILITY.get(counter))
                    .as("a counter with no capability would be a number nobody can "
                            + "translate into 'what did this run not try'")
                    .isNotNull();
        }
    }

    // ------------------------------------------------------------------
    // the capability level
    // ------------------------------------------------------------------

    @Test
    void aRunOfferedOnlyFileToolsCoversNoCapabilityAtAll() {
        Set<String> notCovered = EvalMetricApplicability.notApplicableCapabilities(
                Set.of("file_read", "file_write", "file_edit", "glob", "grep"));

        assertThat(notCovered)
                .as("★ A RUN THAT WAS NEVER OFFERED THE PLAN TOOL OR THE DELEGATION "
                        + "TOOL COVERS NEITHER ★ the allowlist grew in R420e and now "
                        + "contains both — so this assertion deliberately asks the "
                        + "question about the POOL, not about the allowlist")
                .containsExactlyInAnyOrder("plan_decomposition", "agent_delegation");
    }

    @Test
    void aPoolWithTheSpawnToolCoversDelegationAndNothingElse() {
        Map<String, Boolean> coverage = EvalMetricApplicability.capabilityCoverage(
                Set.of("file_write", "spawn_agent"));

        assertThat(coverage)
                .as("the spawn tool is what makes delegation reachable, so exactly "
                        + "that one capability flips to covered")
                .containsEntry("agent_delegation", true)
                .containsEntry("plan_decomposition", false);
    }

    @Test
    void coveragePublishesEveryKnownCapabilityNotOnlyTheMisses() {
        Map<String, Boolean> coverage = EvalMetricApplicability.capabilityCoverage(
                Set.of("file_read", "file_write", "file_edit", "glob", "grep"));

        assertThat(coverage.keySet())
                .as("★ THE COVERED ONES MUST BE IN HERE TOO ★ 'what did this run "
                        + "cover' is the question a reader starts from; publishing "
                        + "only the misses answers a question nobody asked")
                .containsExactlyInAnyOrderElementsOf(
                        EvalMetricApplicability.CAPABILITIES.stream()
                                .map(EvalMetricApplicability.Capability::name)
                                .toList());
        assertThat(coverage.values())
                .as("a run offered only the file tools covered none of them")
                .containsOnly(false);
    }

    @Test
    void theCapabilityReasonNamesTheCapabilityNotTheCounter() {
        Set<String> notCovered = EvalMetricApplicability.notApplicableCapabilities(
                Set.of("file_read", "file_write", "file_edit", "glob", "grep"));
        String reason = EvalMetricApplicability.capabilityReason(notCovered);

        assertThat(reason)
                .as("the reason is what a reader sees; it must say 'not covered' and "
                        + "name the capability in words")
                .contains("not covered")
                .contains("agent_delegation")
                .contains("plan_decomposition");
        assertThat(reason)
                .as("★ A COUNTER-LEVEL SENTENCE HERE WOULD LEAVE THE TRANSLATION TO "
                        + "THE READER ★ — and the translation is the whole point")
                .doesNotContain("subTasksStarted")
                .doesNotContain("subAgentsSpawned");
        assertThat(EvalMetricApplicability.capabilityReason(Set.of()))
                .as("an empty list means every capability was covered")
                .contains("every capability");
    }

    // ------------------------------------------------------------------
    // end to end: the run's metadata and the report
    // ------------------------------------------------------------------

    @Test
    @SuppressWarnings("unchecked")
    void anEvalRunSaysWhatItNeverTried() {
        EvalResult r = AgentRunner.builder()
                .engine(engineWith(new TextOnlyClient()))
                .toolPool(List.of(new FakeTool("file_write")))
                .build()
                .run(simpleRequest(), 0, 5.0, 60_000L);

        List<String> notCovered = (List<String>) r.metadata.get("capabilities_not_applicable");
        assertThat(notCovered)
                .as("the run must say which capabilities it never exercised")
                .containsExactlyInAnyOrder("plan_decomposition", "agent_delegation");

        Map<String, Boolean> coverage =
                (Map<String, Boolean>) r.metadata.get("capability_coverage");
        assertThat(coverage)
                .as("and it must say which ones it DID cover — a map with only the "
                        + "misses answers a question nobody asked")
                .containsEntry("agent_delegation", false)
                .containsEntry("plan_decomposition", false);

        assertThat((String) r.metadata.get("capability_coverage_reason"))
                .as("and a reader must be told what 'not covered' means")
                .contains("not covered");
    }

    @Test
    @SuppressWarnings("unchecked")
    void aRunThatWasOfferedTheDelegationToolSaysItCoveredDelegation() {
        EvalResult r = AgentRunner.builder()
                .engine(engineWith(new TextOnlyClient()))
                .toolPool(List.of(new FakeTool("file_write"), new FakeTool("spawn_agent")))
                .build()
                .run(simpleRequest(), 0, 5.0, 60_000L);

        Map<String, Boolean> coverage =
                (Map<String, Boolean>) r.metadata.get("capability_coverage");

        assertThat(coverage)
                .as("★ THE COVERAGE MUST BE READ OFF THE POOL THE RUN WAS OFFERED ★ "
                        + "the allowlist is only an UPPER BOUND — and since R420e it "
                        + "contains the delegation tool, so a report that read coverage "
                        + "off the allowlist would claim delegation for every run, "
                        + "including the ones that had no way to delegate. This is the "
                        + "lie the round removes.")
                .containsEntry("agent_delegation", true)
                .containsEntry("plan_decomposition", false);

        assertThat((List<String>) r.metadata.get("capabilities_not_applicable"))
                .as("and the misses are named from the same place")
                .containsExactly("plan_decomposition");
    }

    @Test
    void theReportCollectsWhatTheSuiteDidNotCover() {
        EvalResult r = AgentRunner.builder()
                .engine(engineWith(new TextOnlyClient()))
                .toolPool(List.of(new FakeTool("file_write")))
                .build()
                .run(simpleRequest(), 0, 5.0, 60_000L);

        var report = new ScoreAggregator().aggregate(List.of(r), Map.of());

        assertThat(report.notApplicableCapabilities)
                .as("the scorecard must say what the suite never tried — otherwise "
                        + "the reader assumes the suite covered everything")
                .containsExactlyInAnyOrder("plan_decomposition", "agent_delegation");
        assertThat(report.capabilityCoverage)
                .as("and it must carry the coverage of every known capability")
                .containsEntry("agent_delegation", false)
                .containsEntry("plan_decomposition", false);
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
        public java.util.stream.Stream<StreamEvent> stream(
                List<Message> messages, String systemPrompt, List<Tool> tools) {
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
