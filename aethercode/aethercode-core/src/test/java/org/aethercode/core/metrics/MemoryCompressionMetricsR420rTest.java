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
 * <p>★ WHAT THIS PINS ★ the transcript side's twelve compression
 * counters all answer "how much"; the memory side had none, so
 * "the memory side never compressed" and "the memory side compressed
 * five times and every summary was a placeholder line" were the same
 * number. The split matters because the two failures have opposite
 * fixes.
 *
 * <p>★ WHY THE SNAPSHOT KEYS ARE CHECKED ★ a counter that is not in
 * the snapshot is a counter nobody can read — the whole point of the
 * round is that the memory side becomes visible.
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
}
