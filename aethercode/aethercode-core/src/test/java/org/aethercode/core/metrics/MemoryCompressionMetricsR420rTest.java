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

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R420r (B23): the MEMORY side gets its own compression counters.
 *
 * <p>★ WHAT THIS PINS ★ the transcript side's ELEVEN compression
 * counters all answer "how much"; the memory side had none, so
 * "the memory side never compressed" and "the memory side compressed
 * five times and every summary was a placeholder line" were the same
 * number. The split matters because the two failures have opposite
 * fixes.
 *
 * <p>★ WHY THE SNAPSHOT KEYS ARE CHECKED ★ a counter that is not in
 * the snapshot is a counter nobody can read — the whole point of the
 * round is that the memory side becomes visible.
 *
 * <p>★ R469: AND THE FIDELITY PAIR ★ the three counters say WHERE a
 * summary came from, never WHAT it kept — so a second pair was added:
 * how many memory-side compressions were fidelity-MEASURED, and the last
 * measured score.
 */
class MemoryCompressionMetricsR420rTest {

    @Test
    void countersStartAtZero() {
        MetricsCollector m = new MetricsCollector();
        assertEquals(0, m.memoryCompressions());
        assertEquals(0, m.memoryModelSummaries());
        assertEquals(0, m.memoryTagOnlyFallbacks());
    }

    @Test
    void modelSummaryCountsAsModel() {
        MetricsCollector m = new MetricsCollector();
        m.incMemoryCompression(true);
        assertEquals(1, m.memoryCompressions());
        assertEquals(1, m.memoryModelSummaries());
        assertEquals(0, m.memoryTagOnlyFallbacks());
    }

    @Test
    void tagOnlyCountsAsFallback() {
        MetricsCollector m = new MetricsCollector();
        m.incMemoryCompression(false);
        assertEquals(1, m.memoryCompressions());
        assertEquals(0, m.memoryModelSummaries());
        assertEquals(1, m.memoryTagOnlyFallbacks());
    }

    @Test
    void theTwoHalvesAlwaysAddUpToTheTotal() {
        MetricsCollector m = new MetricsCollector();
        m.incMemoryCompression(true);
        m.incMemoryCompression(false);
        m.incMemoryCompression(true);
        assertEquals(3, m.memoryCompressions());
        assertEquals(m.memoryCompressions(),
                m.memoryModelSummaries() + m.memoryTagOnlyFallbacks(),
                "the split must be a partition of the total, never an overlap");
    }

    @Test
    void theCountersAreInTheSnapshot() {
        MetricsCollector m = new MetricsCollector();
        m.incMemoryCompression(true);
        m.incMemoryCompression(false);
        Map<String, Object> snap = m.snapshot();
        assertEquals(2L, snap.get(MetricsCollector.MEMORY_COMPRESSIONS));
        assertEquals(1L, snap.get(MetricsCollector.MEMORY_MODEL_SUMMARIES));
        assertEquals(1L, snap.get(MetricsCollector.MEMORY_TAG_ONLY_FALLBACKS));
    }

    @Test
    void theSnapshotKeyNamesAreTheOnesTheProductReads() {
        // ★ ONE TRUTH ★ the key names are constants, and the constants
        // are what the snapshot publishes — a name spelled twice is two
        // names that drift.
        assertEquals("memoryCompressions", MetricsCollector.MEMORY_COMPRESSIONS);
        assertEquals("memoryModelSummaries", MetricsCollector.MEMORY_MODEL_SUMMARIES);
        assertEquals("memoryTagOnlyFallbacks", MetricsCollector.MEMORY_TAG_ONLY_FALLBACKS);
    }

    @Test
    void theTranscriptCountersAreNotDisturbedByTheMemoryOnes() {
        // The two sides must not share a counter: a memory compression
        // is not an L5 transcript compaction.
        MetricsCollector m = new MetricsCollector();
        m.incMemoryCompression(true);
        Map<String, Object> snap = m.snapshot();
        assertEquals(0L, snap.get("l5Compacts"));
        assertTrue(snap.containsKey("memoryCompressions"));
    }

    // ------------------------------------------------------------------
    // R469: the memory side's fidelity pair
    // ------------------------------------------------------------------

    @Test
    void theFidelityPairStartsAtZero() {
        MetricsCollector m = new MetricsCollector();
        assertEquals(0, m.memoryFidelityProbes());
        assertEquals(0.0, m.lastMemoryFidelityScore());
    }

    @Test
    void aMeasuredCompressionBumpsTheProbeCountAndTheLastScore() {
        MetricsCollector m = new MetricsCollector();
        m.incMemoryCompression(true, /* entriesCollapsed */ 12, true, 0.42);

        assertEquals(1, m.memoryFidelityProbes());
        assertEquals(0.42, m.lastMemoryFidelityScore(), 1e-9);
    }

    @Test
    void anUnmeasuredCompressionDoesNotBumpTheProbeCount() {
        // ★ "NOT MEASURED" IS NOT A SCORE OF ZERO ★ a block with no
        // identity tokens to lose must not be counted as a probe, and it
        // must not overwrite the last real score with a zero.
        MetricsCollector m = new MetricsCollector();
        m.incMemoryCompression(true, /* entriesCollapsed */ 3, true, 0.8);
        m.incMemoryCompression(false, /* entriesCollapsed */ 3, false, 0.0);

        assertEquals(1, m.memoryFidelityProbes());
        assertEquals(0.8, m.lastMemoryFidelityScore(), 1e-9);
    }

    @Test
    void theFidelityPairIsInTheSnapshotUnderItsOwnNames() {
        MetricsCollector m = new MetricsCollector();
        m.incMemoryCompression(true, /* entriesCollapsed */ 12, true, 0.42);
        Map<String, Object> snap = m.snapshot();

        assertEquals(1L, snap.get("memoryFidelityProbes"));
        assertEquals(0.42, (Double) snap.get("lastMemoryFidelityScore"), 1e-9);
    }

    @Test
    void theMemorySideScoreIsNotTheTranscriptSideScore() {
        // ★ THE TWO GAUGES ARE DIFFERENT MEASUREMENTS ★ the transcript
        // side's is a MODEL probe; the memory side's is a deterministic
        // retention rate. A reader that confuses them reads a number
        // that answers a different question.
        MetricsCollector m = new MetricsCollector();
        m.incFidelityProbe(0.9);
        m.incMemoryCompression(true, /* entriesCollapsed */ 5, true, 0.2);

        Map<String, Object> snap = m.snapshot();
        assertEquals(0.9, (Double) snap.get("lastFidelityScore"), 1e-9);
        assertEquals(0.2, (Double) snap.get("lastMemoryFidelityScore"), 1e-9);
    }

    @Test
    void aScoreOutsideTheUnitIntervalIsClamped() {
        MetricsCollector m = new MetricsCollector();
        m.incMemoryCompression(true, 1, true, 1.7);
        assertEquals(1.0, m.lastMemoryFidelityScore(), 1e-9);
        m.incMemoryCompression(true, 1, true, -0.4);
        assertEquals(0.0, m.lastMemoryFidelityScore(), 1e-9);
    }

    @Test
    void theOneArgumentFormStillWorksAndMeasuresNothing() {
        // ★ THE OLD SHAPE DELEGATES ★ the counters that describe ONE
        // compression move together, so the legacy one-argument call
        // must not skip the others.
        MetricsCollector m = new MetricsCollector();
        m.incMemoryCompression(true);
        assertEquals(1, m.memoryCompressions());
        assertEquals(1, m.memoryModelSummaries());
        assertEquals(0, m.memoryFidelityProbes());
    }
}
