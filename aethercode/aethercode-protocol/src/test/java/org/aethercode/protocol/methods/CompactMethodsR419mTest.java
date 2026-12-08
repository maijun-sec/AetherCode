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
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R419m (A3): {@code compact/run} really runs a compaction.
 *
 * <p>Before this round the method answered a fixed
 * {@code {ok:true, layer:0, beforeTokens:0, afterTokens:0}} and
 * never called {@code Compactor.compact} — the numbers were
 * decoration. And {@code reportCompactFailure} had no production
 * caller, so the circuit breaker never tripped and
 * {@code compact/reset} had nothing to undo.
 */
class CompactMethodsR419mTest {

    private static CompactOutcome compacted() {
        return new CompactOutcome(true, 42, 3, 120_000, 9_000,
                CompactOutcome.REASON_OK, "summary8");
    }

    @Test
    void compactRunReallyRunsAndReportsTheRealNumbers() {
        CompactMethods cm = new CompactMethods();
        AtomicInteger forceSeen = new AtomicInteger(-1);
        cm.setCompactRunner(force -> {
            forceSeen.set(force ? 1 : 0);
            return compacted();
        });

        @SuppressWarnings("unchecked")
        Map<String, Object> r = (Map<String, Object>) cm.run(Map.of("sessionId", "s1"));

        assertEquals(0, forceSeen.get(), "the runner receives the force flag");
        assertEquals(Boolean.TRUE, r.get("ok"));
        assertEquals(Boolean.TRUE, r.get("compacted"));
        assertEquals(120_000L, r.get("beforeTokens"));
        assertEquals(9_000L, r.get("afterTokens"));
        assertEquals(42, r.get("beforeMessages"));
        assertEquals(3, r.get("afterMessages"));
        assertEquals(CompactOutcome.REASON_OK, r.get("reason"));
        assertEquals("summary8", r.get("strategy"));
        assertEquals(1, r.get("layer"));
    }

    @Test
    void aForceRequestReachesTheRunner() {
        CompactMethods cm = new CompactMethods();
        AtomicInteger forceSeen = new AtomicInteger(-1);
        cm.setCompactRunner(force -> {
            forceSeen.set(force ? 1 : 0);
            return compacted();
        });
        cm.run(Map.of("sessionId", "s1", "force", true));
        assertEquals(1, forceSeen.get());
    }

    @Test
    void compactRunBelowTheBandSaysWhy() {
        CompactMethods cm = new CompactMethods();
        cm.setCompactRunner(force -> CompactOutcome.skipped(
                CompactOutcome.REASON_BELOW_BAND, 42, 1_000, "summary8"));

        @SuppressWarnings("unchecked")
        Map<String, Object> r = (Map<String, Object>) cm.run(Map.of("sessionId", "s1"));

        assertEquals(Boolean.FALSE, r.get("compacted"));
        assertEquals(Boolean.TRUE, r.get("skipped"));
        assertEquals(CompactOutcome.REASON_BELOW_BAND, r.get("reason"));
        assertEquals(1_000L, r.get("beforeTokens"));
    }

    @Test
    void withoutARunnerTheReplySaysNotConfigured() {
        CompactMethods cm = new CompactMethods();
        @SuppressWarnings("unchecked")
        Map<String, Object> r = (Map<String, Object>) cm.run(Map.of("sessionId", "s1"));
        assertEquals(Boolean.FALSE, r.get("ok"));
        assertEquals(Boolean.TRUE, r.get("skipped"));
        assertEquals("compactor not configured", r.get("reason"));
    }

    @Test
    void aFailingRunnerTripsTheBreaker() {
        // ★ THE BREAKER HAS A PRODUCTION CALLER NOW ★
        CompactMethods cm = new CompactMethods();
        cm.setCompactRunner(force -> {
            throw new IllegalStateException("summariser exploded");
        });

        for (int i = 0; i < 3; i++) {
            @SuppressWarnings("unchecked")
            Map<String, Object> r =
                    (Map<String, Object>) cm.run(Map.of("sessionId", "s1"));
            assertEquals(Boolean.FALSE, r.get("ok"));
            assertEquals(Boolean.TRUE, r.get("failed"));
            assertEquals("summariser exploded", r.get("failureReason"));
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> status =
                (Map<String, Object>) cm.status(Map.of("sessionId", "s1"));
        assertEquals(Boolean.TRUE, status.get("autoCompactDisabled"),
                "three consecutive failures trip the breaker");
    }

    @Test
    void compactResetClearsTheBreakerAndTheFailureCount() {
        CompactMethods cm = new CompactMethods();
        cm.setCompactRunner(force -> {
            throw new IllegalStateException("summariser exploded");
        });

        for (int i = 0; i < 3; i++) {
            cm.run(Map.of("sessionId", "s1"));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> tripped =
                (Map<String, Object>) cm.status(Map.of("sessionId", "s1"));
        assertEquals(Boolean.TRUE, tripped.get("autoCompactDisabled"));

        @SuppressWarnings("unchecked")
        Map<String, Object> reset =
                (Map<String, Object>) cm.reset(Map.of("sessionId", "s1"));
        assertEquals(Boolean.TRUE, reset.get("wasDisabled"));

        // The failure counter must be cleared too — otherwise the
        // very next failure would trip the breaker again.
        cm.run(Map.of("sessionId", "s1"));
        @SuppressWarnings("unchecked")
        Map<String, Object> status =
                (Map<String, Object>) cm.status(Map.of("sessionId", "s1"));
        assertEquals(Boolean.FALSE, status.get("autoCompactDisabled"),
                "a reset must reset the failure count, not just the flag");
    }

    @Test
    void theHistoryCarriesTheRealEvent() {
        // ★ R480: THE ENGINE OWNS THE EVENT ★ the RPC layer no longer
        // keeps its own tally of an attempt that reached the
        // compactor: the engine publishes the outcome (see
        // QueryEngine.publishCompaction) and the history renders it.
        // The manual run below produces an outcome the engine
        // published, so the history holds ONE event -- not two.
        CompactMethods cm = new CompactMethods();
        cm.setCompactRunner(force -> compacted());
        cm.recordEngineOutcome("s1", compacted());
        cm.run(Map.of("sessionId", "s1"));

        List<Map<String, Object>> hist = cm.history(Map.of());
        assertEquals(1, hist.size());
        assertEquals("compacted", hist.get(0).get("kind"));
        assertEquals(120_000L, hist.get(0).get("beforeTokens"));
        assertEquals(9_000L, hist.get(0).get("afterTokens"));
    }

    @Test
    void aSuccessfulRunClearsTheFailureCounter() {
        CompactMethods cm = new CompactMethods();
        AtomicInteger calls = new AtomicInteger();
        cm.setCompactRunner(force -> {
            if (calls.incrementAndGet() <= 2) {
                throw new IllegalStateException("summariser exploded");
            }
            return compacted();
        });
        cm.run(Map.of("sessionId", "s1"));   // failure 1
        cm.run(Map.of("sessionId", "s1"));   // failure 2
        cm.run(Map.of("sessionId", "s1"));   // success — the counter restarts
        // Two more failures would trip the breaker if the success
        // had NOT cleared the counter (it would be the 3rd and 4th).
        cm.run(Map.of("sessionId", "s1"));   // failure 1 (after the reset)
        cm.run(Map.of("sessionId", "s1"));   // failure 2
        @SuppressWarnings("unchecked")
        Map<String, Object> status =
                (Map<String, Object>) cm.status(Map.of("sessionId", "s1"));
        assertFalse(Boolean.TRUE.equals(status.get("autoCompactDisabled")),
                "a successful compaction must clear the failure counter");
    }
}
