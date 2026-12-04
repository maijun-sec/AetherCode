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

package org.aethercode.sdk;

import org.aethercode.core.message.Message;
import org.aethercode.core.tool.Tool;
import org.aethercode.memory.ExperienceKind;
import org.aethercode.memory.ForgettingPolicy;
import org.aethercode.memory.LayeredMemoryStore;
import org.aethercode.memory.MemoryAudit;
import org.aethercode.memory.MemoryLifecycle;
import org.aethercode.memory.ProjectMemoryCompressor;
import org.aethercode.memory.SessionMemoryStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * regression tests for the tool-call → memory-lifecycle wiring.
 *
 * <p>The gap this guards: the executor's tool-call observer
 * ({@code StreamingToolExecutor.ToolCallObserver}) is the ONLY
 * production source of tool names, and the engine's
 * {@code onToolCallObserved} used to stop at the session-stats
 * bump without forwarding to the memory lifecycle. The
 * lifecycle's Tier 0 therefore never fired, its
 * {@code toolNamesInCurrentQuery} stayed empty, and two things
 * silently died with it:
 *
 * <ul>
 *   <li>Tier 2 (case extraction) — its threshold is "tool calls
 *       in this query &gt;= 1", so an always-empty list meant the
 *       threshold was never met and NO case experience was ever
 *       written in production;</li>
 *   <li>Tier 3's "the same tool was called &gt;= 3 times" gate —
 *       dead code, since the list it reads was always empty.</li>
 * </ul>
 *
 * <p>Both failures are invisible: nothing throws, the audit log
 * still gets written, and the counters simply stay at zero. So
 * the witness here is behavioural — drive the engine's observer
 * entry point, end the query, and assert that a case experience
 * came out with the tool names in its body.
 */
class MemoryToolCallWiringTest {

    @TempDir
    Path tmp;

    private SessionMemoryStore session;
    private MemoryLifecycle lifecycle;
    private AetherCodeEngine engine;

    @BeforeEach
    void setUp() throws Exception {
        Path memoryBase = tmp.resolve("base");
        session = new SessionMemoryStore(tmp.resolve("sessions.db"));
        ProjectMemoryCompressor.ChatClient noop = prompt -> java.util.Optional.empty();
        LayeredMemoryStore store = new LayeredMemoryStore(memoryBase, "test-agent", session,
                new ProjectMemoryCompressor(noop), 50, 10, true);
        // MemoryAudit's constructor is package-private; the public
        // entry point is enable(memoryBase), which installs a global
        // instance writing to <memoryBase>/audit.log. The teardown
        // clears it again so no other test inherits it.
        MemoryAudit audit = MemoryAudit.enable(memoryBase);
        audit.setEnabled(true);
        // extractCaseOnSuccess = true, minToolCallsForExtraction = 1
        MemoryLifecycle.Config cfg = new MemoryLifecycle.Config(
                true, 50L /*decayIntervalMs*/, 100, 2000, 1500, 1, true, true);
        lifecycle = new MemoryLifecycle("sess-wire", "test-agent", store,
                ForgettingPolicy.defaults(), audit, cfg);
        engine = new AetherCodeEngine.Builder()
                .cwd(tmp)
                .tools(List.<Tool>of())
                .memoryLifecycle(lifecycle)
                .build();
    }

    @AfterEach
    void tearDown() {
        if (lifecycle != null) lifecycle.stop();
        if (session != null) session.close();
        MemoryAudit.clearForTesting();
    }

    // -----------------------------------------------------------------
    //  the wiring itself
    // -----------------------------------------------------------------

    @Test
    void toolCallReachesTheLifecycle() {
        // The engine's observer entry point is what the executor
        // calls after every tool execution. It must reach the
        // memory lifecycle.
        engine.onToolCallObserved("file_read", 0.0);
        engine.onToolCallObserved("file_read", 0.0);
        engine.onToolCallObserved("grep", 0.0);

        // The tool names land in the case body, which is the
        // observable surface of the lifecycle's tool list.
        List<Message> transcript = List.of(
                Message.userText("find the build command"),
                Message.assistantText("it is `mvn -o test`"));
        var report = lifecycle.onQueryEnd(true, transcript, null);

        assertThat(lifecycle.stats().caseExtractions())
                .as("a query with 3 tool calls must produce a case experience")
                .isEqualTo(1);

        var record = report.caseRecord();
        assertThat(record).isNotNull();
        assertThat(record.kind())
                .as("the extracted experience must be a CASE")
                .isEqualTo(ExperienceKind.CASE);
        assertThat(record.body())
                .as("the case body must list the tools that were used")
                .contains("## Tools used")
                .contains("file_read × 2")
                .contains("grep × 1");
    }

    // -----------------------------------------------------------------
    //  the audit trail — the signal that was frozen at "0" in production
    // -----------------------------------------------------------------

    @Test
    void theAuditTrailCountsTheToolCalls() throws Exception {
        // The audit log is the only place where the tool-call count
        // was visible outside the lifecycle, and it was pinned at "0"
        // because the list it counts was always empty. After the
        // wiring it must carry the real number — this is the runtime
        // evidence that the gap is closed.
        engine.onToolCallObserved("file_read", 0.0);
        engine.onToolCallObserved("file_read", 0.0);
        engine.onToolCallObserved("grep", 0.0);

        List<Message> transcript = List.of(
                Message.userText("find the build command"),
                Message.assistantText("it is `mvn -o test`"));
        lifecycle.onQueryEnd(true, transcript, null);

        var toolCallRows = auditRowsOfKind("tool-call");
        assertThat(toolCallRows)
                .as("every tool call must leave a tool-call audit row")
                .hasSize(3)
                .anySatisfy(row -> assertThat(row).contains("\"tool\":\"file_read\""))
                .anySatisfy(row -> assertThat(row).contains("\"tool\":\"grep\""));

        var queryEndRows = auditRowsOfKind("query-end");
        assertThat(queryEndRows)
                .as("the query-end row must count the tool calls it saw")
                .hasSize(1)
                .allSatisfy(row -> assertThat(row).contains("\"toolCalls\":\"3\""));
    }

    // -----------------------------------------------------------------
    //  the negative control — without the wiring the case never appears
    // -----------------------------------------------------------------

    @Test
    void queryWithoutToolCallsProducesNoCase() {
        // The threshold has to mean something: a query that made
        // no tool calls must NOT produce a case experience. This
        // is the control that proves the test above is not
        // vacuously green.
        List<Message> transcript = List.of(
                Message.userText("just a question"),
                Message.assistantText("here is an answer"));
        lifecycle.onQueryEnd(true, transcript, null);

        assertThat(lifecycle.stats().caseExtractions())
                .as("no tool calls => the threshold is not met => no case")
                .isEqualTo(0);

        // and the audit must say the same thing, so the counter is
        // not merely unused but genuinely zero
        assertThat(auditRowsOfKind("query-end"))
                .as("without tool calls the audit counts zero")
                .hasSize(1)
                .allSatisfy(row -> assertThat(row).contains("\"toolCalls\":\"0\""));
    }

    // -----------------------------------------------------------------
    //  robustness
    // -----------------------------------------------------------------

    @Test
    void nullToolNameDoesNotBreakTheWiring() {
        // A tool without a name must not throw and must not
        // count towards the threshold.
        engine.onToolCallObserved(null, 0.0);

        List<Message> transcript = List.of(
                Message.userText("question"),
                Message.assistantText("answer"));
        lifecycle.onQueryEnd(true, transcript, null);

        assertThat(lifecycle.stats().caseExtractions())
                .as("a null tool name is ignored, so the threshold is still unmet")
                .isEqualTo(0);
    }

    @Test
    void engineWithoutPhaseTrackerStillFeedsTheLifecycle() {
        // The forward must sit BEFORE the phase-tracker
        // early-return: the memory layer must not depend on a
        // phase tracker being installed.
        AetherCodeEngine noPhase = new AetherCodeEngine.Builder()
                .cwd(tmp)
                .tools(List.<Tool>of())
                .memoryLifecycle(lifecycle)
                .build();
        assertThat(noPhase.phaseTracker())
                .as("pre-condition: this engine has no phase tracker")
                .isNull();

        noPhase.onToolCallObserved("file_read", 0.0);

        List<Message> transcript = List.of(
                Message.userText("question"),
                Message.assistantText("answer"));
        lifecycle.onQueryEnd(true, transcript, null);

        assertThat(lifecycle.stats().caseExtractions())
                .as("a phase-less engine must still feed the memory layer")
                .isEqualTo(1);
    }

    // -----------------------------------------------------------------
    //  helpers
    // -----------------------------------------------------------------

    /**
     * Every audit row whose {@code kind} field equals the given
     * value, newest first. The rows are JSON lines, so the kind is
     * matched as a quoted field.
     */
    private List<String> auditRowsOfKind(String kind) {
        var audit = MemoryAudit.current();
        if (audit == null) return List.of();
        List<String> rows;
        try {
            rows = audit.readRecent(200);
        } catch (Exception e) {
            return List.of();
        }
        List<String> out = new java.util.ArrayList<>();
        for (String row : rows) { // newest first
            if (row.contains("\"kind\":\"" + kind + "\"")) out.add(row);
        }
        return out;
    }
}
