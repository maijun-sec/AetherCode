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

package org.aethercode.core.engine;

import org.aethercode.core.app.AppState;
import org.aethercode.core.compact.CompactOutcome;
import org.aethercode.core.compact.Compactor;
import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.message.Role;
import org.aethercode.core.metrics.MetricsCollector;
import org.aethercode.core.stream.StreamEvent;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R419m (A3 + A4): the pre-flight compaction reports what it
 * did, and the trigger band has one owner.
 *
 * <h2>★ WHY THESE CASES EXIST ★</h2>
 * <ol>
 *   <li><b>the outcome is truthful</b> — before this round the
 *       method returned {@code void} and the RPC layer reported a
 *       fixed {@code {ok:true, layer:0, beforeTokens:0,
 *       afterTokens:0}}; "below the band" and "the summariser
 *       threw" looked identical on the wire.</li>
 *   <li><b>the chain is handed the band</b> — the compactor's own
 *       threshold used to veto the gate with a SECOND number
 *       ({@code ctx - buffer} = 168K) so the effective trigger was
 *       the larger of the two.</li>
 *   <li><b>force really forces</b> — the "compact now" button
 *       must compact below the band.</li>
 *   <li><b>a decline falls back</b> — when the compactor's
 *       chunk-level floor refuses, the engine asks it to
 *       summarise anyway; otherwise the band is still the larger
 *       of two numbers.</li>
 * </ol>
 */
class QueryEnginePreFlightCompactR419mTest {

    /** a compactor that records what it was asked and hands the
     *  engine a one-message summary. */
    private static class RecordingCompactor implements Compactor {
        int compactCalls = 0;
        int summarizeNowCalls = 0;
        int triggerTokens = -1;

        @Override public void useTriggerTokens(int tokens) {
            this.triggerTokens = tokens;
        }
        @Override public boolean shouldCompact(List<Message> m) { return true; }
        @Override public List<Message> compact(List<Message> m) {
            compactCalls++;
            return summary(m);
        }
        @Override public List<Message> summarizeNow(List<Message> m) {
            summarizeNowCalls++;
            return summary(m);
        }
        private List<Message> summary(List<Message> m) {
            return List.of(new Message(
                    "sum-" + (compactCalls + summarizeNowCalls), Role.ASSISTANT,
                    List.of(new ContentBlock.TextBlock("summary of " + m.size() + " msgs")),
                    null, java.util.Map.of("kind", "summary-stub")));
        }
    }

    /** a compactor whose gated path refuses but whose
     *  unconditional path works — the chunk-floor case. */
    private static class FloorBoundCompactor implements Compactor {
        int summarizeNowCalls = 0;
        @Override public boolean shouldCompact(List<Message> m) { return true; }
        @Override public List<Message> compact(List<Message> m) { return null; }
        @Override public List<Message> summarizeNow(List<Message> m) {
            summarizeNowCalls++;
            return List.of(new Message(
                    "sum-floor", Role.ASSISTANT,
                    List.of(new ContentBlock.TextBlock("floor summary")),
                    null, java.util.Map.of("kind", "summary-stub")));
        }
    }

    private static ChatClient stubChat() {
        return new ChatClient() {
            @Override public Stream<StreamEvent> stream(
                    List<Message> m, String sp, List<org.aethercode.core.tool.Tool> tools) {
                return Stream.empty();
            }
            @Override public String modelId() { return "stub"; }
        };
    }

    private QueryEngine buildEngine(Compactor comp, AppState appState) {
        org.aethercode.core.engine.PermissionPolicy allowAll =
                (tool, input, ctx) -> java.util.concurrent.CompletableFuture.completedFuture(
                        new org.aethercode.core.permission.PermissionResult.Allow(java.util.Map.of()));
        return new QueryEngine(
                appState, stubChat(),
                allowAll, "system",
                msg -> {},
                new MetricsCollector(),
                null, null, comp, null);
    }

    private static Message textOf(String body) {
        return new Message(
                "msg-" + System.nanoTime(), Role.USER,
                List.of(new ContentBlock.TextBlock(body)), null, java.util.Map.of());
    }

    /** fill the transcript to roughly {@code targetChars}. */
    private static void pumpTranscript(AppState appState, long targetChars) {
        long current = 0;
        int i = 0;
        String body = "x".repeat(1024);
        while (current < targetChars) {
            appState.appendMessage(textOf(body));
            current += 1024;
            if (++i > 5000) break;
        }
    }

    private static AppState newState() {
        AppState st = new AppState("r419m-" + System.nanoTime(), java.nio.file.Path.of("."));
        st.contextWindow(200_000);
        return st;
    }

    @Test
    void belowTheBand_theOutcomeSaysWhy() {
        RecordingCompactor comp = new RecordingCompactor();
        AppState st = newState();
        QueryEngine engine = buildEngine(comp, st);
        pumpTranscript(st, 4_000);          // ~1k tokens, band is 80k
        CompactOutcome out = engine.compactNow(false);
        assertFalse(out.compacted());
        assertEquals(CompactOutcome.REASON_BELOW_BAND, out.reason());
        assertEquals(0, comp.compactCalls, "below the band the compactor is not asked");
        assertEquals(0, comp.summarizeNowCalls);
    }

    @Test
    void aboveTheBand_theOutcomeCarriesTheRealNumbers() {
        RecordingCompactor comp = new RecordingCompactor();
        AppState st = newState();
        QueryEngine engine = buildEngine(comp, st);
        pumpTranscript(st, 360_000);        // ~90k tokens, band is 80k
        int before = st.transcript().size();
        CompactOutcome out = engine.compactNow(false);
        assertTrue(out.compacted(), "past the band the compaction must run");
        assertEquals(CompactOutcome.REASON_OK, out.reason());
        assertEquals(before, out.beforeMessages());
        assertEquals(1, out.afterMessages());
        assertTrue(out.beforeTokens() > 80_000,
                "beforeTokens must be the real estimate, got " + out.beforeTokens());
        assertTrue(out.afterTokens() < out.beforeTokens());
        assertEquals(1, st.transcript().size(), "the summary replaced the transcript");
    }

    @Test
    void theChainIsHandedTheBand() {
        // ★ THE POINT OF A4 ★ the compactor chain must not keep a
        // threshold of its own: the engine hands it the number it
        // used, so the two can never disagree.
        RecordingCompactor comp = new RecordingCompactor();
        AppState st = newState();
        QueryEngine engine = buildEngine(comp, st);
        pumpTranscript(st, 360_000);
        engine.compactNow(false);
        assertEquals(80_000, comp.triggerTokens,
                "the chain must be handed the config's band (40% of 200k)");
    }

    @Test
    void aForcedRunCompactsBelowTheBand() {
        RecordingCompactor comp = new RecordingCompactor();
        AppState st = newState();
        QueryEngine engine = buildEngine(comp, st);
        pumpTranscript(st, 4_000);          // way below the band
        CompactOutcome out = engine.compactNow(true);
        assertTrue(out.compacted(), "a forced run must compact regardless of the band");
        assertEquals(CompactOutcome.REASON_OK, out.reason());
        assertEquals(1, comp.summarizeNowCalls,
                "the forced path asks for an unconditional summary");
    }

    @Test
    void aCompactorThatDeclinesFallsBackToSummarizeNow() {
        // ★ THE BAND IS REALLY THE BAND ★ the compactor's own floor
        // (how much it will summarise in one go) must not become a
        // second context band.
        FloorBoundCompactor comp = new FloorBoundCompactor();
        AppState st = newState();
        QueryEngine engine = buildEngine(comp, st);
        pumpTranscript(st, 360_000);
        CompactOutcome out = engine.compactNow(false);
        assertEquals(1, comp.summarizeNowCalls,
                "the engine must retry on the unconditional path");
        assertTrue(out.compacted());
        assertEquals(1, st.transcript().size());
    }

    @Test
    void noCompactor_theOutcomeSaysNoCompactor() {
        AppState st = newState();
        QueryEngine engine = buildEngine(null, st);
        pumpTranscript(st, 360_000);
        CompactOutcome out = engine.compactNow(false);
        assertFalse(out.compacted());
        assertEquals(CompactOutcome.REASON_NO_COMPACTOR, out.reason());
    }

    @Test
    void theLegacyNoArgFormStillCompilesAndRuns() {
        // the void form is what the pre-flight hot path calls.
        RecordingCompactor comp = new RecordingCompactor();
        AppState st = newState();
        QueryEngine engine = buildEngine(comp, st);
        pumpTranscript(st, 360_000);
        engine.runPreFlightCompact();
        assertEquals(1, comp.compactCalls);
    }
}
