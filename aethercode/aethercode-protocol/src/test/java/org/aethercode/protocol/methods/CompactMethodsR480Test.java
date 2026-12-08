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

import org.aethercode.core.compact.CompactOutcome;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R480: the compact surface TELLS THE TRUTH.
 *
 * <p>★ THE DEFECTS THIS TEST WAS WRITTEN FOR ★
 * <ol>
 *   <li>the AUTOMATIC pre-flight compaction was never announced, so the
 *       history only ever held the compactions somebody asked for over
 *       RPC;</li>
 *   <li>the event carried NO timestamp, while the client reads
 *       {@code lastEvent.ts} -- so even a recorded event was invisible
 *       to the consumer that asked for it;</li>
 *   <li>the client DECLARED a shape the daemon never sent, and the
 *       daemon's own {@code elapsedMs} slot was filled with a
 *       wall-clock millisecond (a compaction that "took" 1.7 trillion
 *       milliseconds);</li>
 *   <li>a compaction that FAILED came back as a plain decline, so the
 *       circuit breaker never tripped and the panel's "auto-compact
 *       OFF" badge could never appear.</li>
 * </ol>
 *
 * <p>★ THE OWNERSHIP ★ the ENGINE owns the fact ("a compaction
 * happened"); this layer only RENDERS it.  ⇒ the RPC layer must not
 * keep a second tally of the same attempt.
 */
class CompactMethodsR480Test {

    private static CompactOutcome compacted() {
        return new CompactOutcome(true, 42, 3, 120_000, 9_000, 12L,
                CompactOutcome.REASON_OK, "summary8");
    }

    @Test
    void theEnginesOutcomeLandsInTheHistoryWithATimestamp() {
        CompactMethods cm = new CompactMethods();
        long before = System.currentTimeMillis();
        cm.recordEngineOutcome("s1", compacted());

        List<Map<String, Object>> hist = cm.history(Map.of());
        assertEquals(1, hist.size());
        Map<String, Object> ev = hist.get(0);
        assertEquals("compacted", ev.get("kind"));
        assertEquals(120_000L, ev.get("beforeTokens"));
        assertEquals(9_000L, ev.get("afterTokens"));
        assertEquals(12L, ev.get("ms"), "the elapsed time is the attempt's, not a clock");
        assertNotNull(ev.get("ts"), "★ the event carries its own timestamp");
        assertTrue(((Number) ev.get("ts")).longValue() >= before,
                "the timestamp is WHEN the compaction happened");
        assertEquals("s1", ev.get("sessionId"));
    }

    @Test
    void aManualRunDoesNotRecordTheEnginesEventTwice() {
        CompactMethods cm = new CompactMethods();
        cm.setCompactRunner(force -> compacted());

        // The engine published the outcome (in production it does so
        // from inside the runner).
        cm.recordEngineOutcome("s1", compacted());
        @SuppressWarnings("unchecked")
        Map<String, Object> r = (Map<String, Object>) cm.run(Map.of("sessionId", "s1"));

        assertEquals(Boolean.TRUE, r.get("ok"));
        assertEquals(1, cm.history(Map.of()).size(),
                "★ the engine owns the event -- the RPC layer must not put the "
                        + "same compaction in the history a second time");
    }

    @Test
    void aBelowBandManualRunIsRecordedHere() {
        // The engine did NOT publish this one (it never reached the
        // compactor), so the layer that decided to refuse records it.
        CompactMethods cm = new CompactMethods();
        cm.setCompactRunner(force -> CompactOutcome.skipped(
                CompactOutcome.REASON_BELOW_BAND, 42, 1_000, "summary8"));
        cm.run(Map.of("sessionId", "s1"));

        List<Map<String, Object>> hist = cm.history(Map.of());
        assertEquals(1, hist.size());
        assertEquals("skipped", hist.get(0).get("kind"));
        assertEquals(CompactOutcome.REASON_BELOW_BAND, hist.get(0).get("note"));
        long ms = ((Number) hist.get(0).get("ms")).longValue();
        assertTrue(ms >= 0 && ms < 60_000,
                "★ the duration slot holds a DURATION -- the old code put a "
                        + "wall-clock millisecond there, so the history claimed a "
                        + "compaction took 1.7 trillion milliseconds (got " + ms + ")");
    }

    @Test
    void aFailedCompactionSaysFailedAndTripsTheBreaker() {
        CompactMethods cm = new CompactMethods();
        cm.setCompactRunner(force -> CompactOutcome.failed(
                CompactOutcome.REASON_FAILED, 42, 1_000, 7L, "summary8"));

        for (int i = 0; i < 3; i++) {
            @SuppressWarnings("unchecked")
            Map<String, Object> r =
                    (Map<String, Object>) cm.run(Map.of("sessionId", "s1"));
            assertEquals(Boolean.FALSE, r.get("ok"));
            assertEquals(Boolean.TRUE, r.get("failed"),
                    "★ a failure is not a decline -- the reply must say so");
            assertEquals(Boolean.FALSE, r.get("skipped"));
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> status =
                (Map<String, Object>) cm.status(Map.of("sessionId", "s1"));
        assertEquals(Boolean.TRUE, status.get("autoCompactDisabled"),
                "★ three consecutive failures trip the breaker -- before R480 the "
                        + "SDK wrapper turned the failure into a decline, so the "
                        + "breaker never tripped in production");
    }

    @Test
    void theStatusCarriesTheTimestampTheClientReads() {
        CompactMethods cm = new CompactMethods();
        cm.recordEngineOutcome("s1", compacted());

        @SuppressWarnings("unchecked")
        Map<String, Object> status =
                (Map<String, Object>) cm.status(Map.of("sessionId", "s1"));
        @SuppressWarnings("unchecked")
        Map<String, Object> last =
                (Map<String, Object>) status.get("lastEvent");
        assertNotNull(last, "the status carries the last event");
        assertNotNull(last.get("ts"),
                "★ the client reads lastEvent.ts -- before R480 the daemon never "
                        + "sent one, so the panel's 'last compaction' stayed empty");
    }

    @Test
    void anAttemptThatNeverReachedTheCompactorIsNotAnEvent() {
        CompactMethods cm = new CompactMethods();
        cm.recordEngineOutcome("s1", CompactOutcome.skipped(
                CompactOutcome.REASON_BELOW_BAND, 42, 1_000, "summary8"));

        assertEquals(0, cm.history(Map.of()).size(),
                "★ an attempt that never reached the compactor is not an event -- "
                        + "the pre-flight runs on every turn");
        assertFalse(cm.history(Map.of()).iterator().hasNext());
    }
}
