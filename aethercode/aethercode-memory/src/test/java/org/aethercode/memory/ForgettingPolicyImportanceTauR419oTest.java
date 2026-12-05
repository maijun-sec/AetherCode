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

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R419o (B4): the retention time constant is PER ITEM — it scales with
 * the memory's recorded importance (arXiv:2305.10250: retention
 * {@code R = e^(-t/S)}, {@code S ∝ importance}).
 *
 * <p>★ THE CASE THAT MATTERS MOST ★ "no {@code utility=} tag" and
 * "explicitly {@code utility=0}" are DIFFERENT facts. The first is
 * unmeasured and keeps the global schedule; the second is trivia and
 * decays faster. Collapsing them would make every untagged memory
 * decay four times faster — a silent behaviour change on the majority
 * of real memories, and the same "unknown is not medium" mistake the
 * R419 round fixed for the score itself.
 */
class ForgettingPolicyImportanceTauR419oTest {

    private static FileBackedMemory.MemoryItem item(List<String> tags, Instant updatedAt) {
        return new FileBackedMemory.MemoryItem(
                "id-1", "content", "user", tags,
                updatedAt, updatedAt,
                Sensitivity.PUBLIC, 0, updatedAt);
    }

    @Test
    void untaggedItemKeepsTheGlobalTau() {
        ForgettingPolicy p = ForgettingPolicy.defaults();
        Instant t0 = Instant.now();
        var untagged = item(List.of("other-tag"), t0);
        assertEquals(p.tauMs(), p.effectiveTauMs(untagged),
                "an unmeasured memory keeps the global time constant");
    }

    @Test
    void importantItemDecaysSlowerAndTriviaFaster() {
        ForgettingPolicy p = ForgettingPolicy.defaults();
        Instant t0 = Instant.now();
        long important = p.effectiveTauMs(item(List.of("utility=1.0"), t0));
        long trivia = p.effectiveTauMs(item(List.of("utility=0.0"), t0));
        long untagged = p.effectiveTauMs(item(List.of(), t0));
        assertTrue(important > untagged, "an important memory must decay slower");
        assertTrue(trivia < untagged, "trivia must decay faster");
        assertTrue(p.tauFactor(0.0) < p.tauFactor(0.5) && p.tauFactor(0.5) < p.tauFactor(1.0),
                "the factor must be monotonic in importance");
    }

    @Test
    void utilityZeroIsNotTheSameAsUnknown() {
        ForgettingPolicy p = ForgettingPolicy.defaults();
        Instant t0 = Instant.now();
        long zero = p.effectiveTauMs(item(List.of("utility=0.0"), t0));
        long unknown = p.effectiveTauMs(item(List.of(), t0));
        assertTrue(zero != unknown,
                "an explicitly trivial memory must NOT share the schedule of an unmeasured one");
    }

    @Test
    void anOldImportantMemoryOutlivesAnOldTrivialOne() {
        ForgettingPolicy p = ForgettingPolicy.defaults();
        Instant t0 = Instant.now();
        // 90 days old — well past the point where the global τ (30 days)
        // has dropped the composite score below the tombstone threshold.
        Instant old = t0.minusMillis(90L * 24 * 3600 * 1000);
        var important = item(List.of("utility=0.95"), old);
        var trivia = item(List.of("utility=0.0"), old);
        double sImportant = p.score(important, 10, t0);
        double sTrivia = p.score(trivia, 10, t0);
        assertTrue(sImportant > sTrivia,
                "an important memory must score higher than trivia of the same age");
        assertTrue(!p.shouldTombstone(sImportant),
                "the important memory must still be kept (score=" + sImportant + ")");
        assertTrue(p.shouldTombstone(sTrivia),
                "the trivial memory must be a tombstone candidate (score=" + sTrivia + ")");
    }

    @Test
    void theScalingCanBeSwitchedOff() {
        Instant t0 = Instant.now();
        ForgettingPolicy off = new ForgettingPolicy(0.5, 0.3, 0.2,
                ForgettingPolicy.DEFAULT_TAU_MS,
                ForgettingPolicy.DEFAULT_TOMBSTONE_THRESHOLD,
                ForgettingPolicy.DEFAULT_PRUNE_THRESHOLD,
                ForgettingPolicy.DEFAULT_TOMBSTONE_DAYS,
                false, ForgettingPolicy.DEFAULT_TAU_BOOST, ForgettingPolicy.DEFAULT_MIN_TAU_FACTOR);
        assertEquals(off.tauMs(), off.effectiveTauMs(item(List.of("utility=1.0"), t0)));
        assertEquals(off.tauMs(), off.effectiveTauMs(item(List.of("utility=0.0"), t0)));
        assertEquals(off.tauMs(), off.effectiveTauMs(item(List.of(), t0)));
    }

    @Test
    void theComponentsRecordIsUnchanged() {
        // the recency term now uses the per-item τ; the utility term
        // still reports 0.0 for an untagged item (the R419 contract).
        ForgettingPolicy p = ForgettingPolicy.defaults();
        Instant t0 = Instant.now();
        var c = p.components(item(List.of(), t0), 10, t0);
        assertEquals(0.0, c.utility(), 1e-9);
        assertTrue(c.recency() >= 0.0 && c.recency() <= 1.0);
    }
}
