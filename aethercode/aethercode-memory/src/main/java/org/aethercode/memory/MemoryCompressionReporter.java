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

package org.aethercode.memory;

/**
 * R420r (B23): where a MEMORY-side compression reports its outcome.
 *
 * <p>★ WHY THIS EXISTS ★ the transcript side answers "how much"
 * and the MEMORY side had no number at all: the project memory's own
 * change-log summarisation ran, produced either a model summary or a
 * placeholder line, and left no trace anywhere. So
 *
 * <p>★ THE TRANSCRIPT SIDE HAS ELEVEN, NOT TWELVE ★ the
 * compression counters that belong to the transcript pipeline are
 * {@code l1Offloads} / {@code l1CharsSaved} / {@code l2Microcompacted} /
 * {@code l2CharsSaved} / {@code l3TranscriptDedupHits} / {@code l4Strips} /
 * {@code l4Dropped} / {@code l5Compacts} / {@code lastCompactionTokens} /
 * {@code compactFailures} / {@code anchorInjections}. A twelfth counter sits
 * in the same class but belongs to the TOOL EXECUTOR ({@code l3DedupHits}
 * dedupes repeated calls, not transcript content), so a count of twelve
 * "transcript-side counters" was one too many.
 *
 * <p>★ THE MEMORY SIDE HAS THREE NUMBERS NOW ★ they are
 * {@code memoryCompressions} / {@code memoryModelSummaries} /
 * {@code memoryTagOnlyFallbacks}, published by
 * {@code MetricsCollector.snapshot()} and registered in the public surface
 * manifest. Before this seam existed the memory side had NONE — and a reader who
 * meets that sentence inside a description of the CURRENT state concludes
 * the opposite. The tense is the whole trap: "had NONE" is history, but
 * it sits in the middle of a present-tense description.
 *
 * <p>So the two failures that used to look identical:
 * <ul>
 *   <li>"the memory side never compressed" and</li>
 *   <li>"the memory side compressed five times and every summary was a
 *       placeholder line"</li>
 * </ul>
 *
 * looked identical — and both looked like "nothing happened". The two
 * failures have opposite fixes (a threshold problem vs a wiring
 * problem), so they must not share a number.
 *
 * <p>★ WHY AN INTERFACE AND NOT THE COLLECTOR ITSELF ★ this module
 * keeps no dependency on the engine. The reporter is the seam; the
 * daemon installs one that forwards into
 * {@code org.aethercode.core.metrics.MetricsCollector}. Tests install
 * their own.
 *
 * <p>★ R469: THE PAYLOAD IS AN EVENT, NOT A FLAG ★ the flag could only say
 * WHERE a summary came from (model or tag-only fallback). It could not
 * say WHAT the summary kept, so "the memory compressed three times and
 * every summary kept the important parts" and "the memory compressed
 * three times and every summary kept nothing" travelled the same seam and
 * looked the same on the wire. The payload now carries the whole
 * compression: the two flags, how many entries were collapsed, and the
 * fidelity score that {@link MemoryCompressionFidelity} measured.
 *
 * @see ProjectMemoryStore#setCompressionReporter(MemoryCompressionReporter)
 * @see ProjectMemoryCompressor#setCompressionReporter(MemoryCompressionReporter)
 */
@FunctionalInterface
public interface MemoryCompressionReporter {

    /**
     * One memory-side compression, as an event.
     *
     * @param usedModelSummary true iff the summary that was written came
     *        from the model; false iff it fell back to the tag-only
     *        "[compressed: N entries]" line (no chat client wired, the
     *        call failed, or the model answered with a blank)
     * @param entriesCollapsed how many change-log entries were collapsed
     *        into the summary
     * @param entriesAfter how many lines the block holds afterwards (the
     *        summary line plus the entries that were kept verbatim)
     * @param fidelityMeasured whether a fidelity score was measured at
     *        all - false means the block had no identity tokens to lose,
     *        which is NOT a score of zero
     * @param fidelityScore the measured retention rate ∈ [0,1]; only
     *        meaningful when {@code fidelityMeasured} is true
     */
    record Event(boolean usedModelSummary,
                 int entriesCollapsed,
                 int entriesAfter,
                 boolean fidelityMeasured,
                 double fidelityScore) { }

    /** The do-nothing reporter: a memory store built without one still
     *  compresses, it just compresses unobserved — which is exactly
     *  the state this counter exists to end. */
    MemoryCompressionReporter NOOP = event -> { };

    /**
     * Record one memory-side compression.
     *
     * @param event what the compression did
     */
    void record(Event event);
}
