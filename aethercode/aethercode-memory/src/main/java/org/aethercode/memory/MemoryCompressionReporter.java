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
 * <p>★ WHY THIS EXISTS ★ the transcript side has twelve compression
 * counters ({@code l5Compacts} and friends) and every one of them
 * answers "how much". The memory side had NONE: the project memory's
 * own change-log summarisation ran, produced either a model summary or
 * a placeholder line, and left no trace anywhere. So
 *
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
 * @see ProjectMemoryStore#setCompressionReporter(MemoryCompressionReporter)
 * @see ProjectMemoryCompressor#setCompressionReporter(MemoryCompressionReporter)
 */
@FunctionalInterface
public interface MemoryCompressionReporter {

    /** The do-nothing reporter: a memory store built without one still
     *  compresses, it just compresses unobserved — which is exactly
     *  the state this counter exists to end. */
    MemoryCompressionReporter NOOP = usedModelSummary -> { };

    /**
     * Record one memory-side compression.
     *
     * @param usedModelSummary true iff the summary that was written came
     *        from the model; false iff it fell back to the tag-only
     *        "[compressed: N entries]" line (no chat client wired, the
     *        call failed, or the model answered with a blank)
     */
    void record(boolean usedModelSummary);
}
