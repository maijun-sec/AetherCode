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
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R419i (B3): the three-factor ranking.
 *
 * <p>These pin the properties the shape depends on:
 * <ol>
 *   <li>each factor is min-max normalised, so the best candidate gets 1.0
 *       and the worst 0.0;</li>
 *   <li>a factor with NO variation contributes NOTHING — it must not
 *       invent an ordering;</li>
 *   <li>a MISSING importance is imputed, not treated as zero — otherwise
 *       the two memory kinds would be ranked against each other by an
 *       accident of which one happens to carry the score;</li>
 *   <li>relevance works for a CHINESE query — the old tokenizer split on
 *       {@code \W+}, which produced no tokens at all for Chinese, so the
 *       relevance term was structurally zero for the language this product
 *       is used in.</li>
 * </ol>
 */
class MemoryRankerR419iTest {

    private static MemoryRanker.Candidate file(String id, String text, Instant stamp, Double importance) {
        return new MemoryRanker.Candidate(
                MemoryRanker.Kind.FILE, id, "user", id, text, stamp, importance, text,
                // a topic file has NO access signal — not "never accessed"
                -1);
    }

    private static MemoryRanker.Candidate entry(String id, String text, Instant stamp,
                                                 Double importance, int accessCount) {
        return new MemoryRanker.Candidate(
                MemoryRanker.Kind.ENTRY, id, "project", id, text, stamp, importance, text,
                accessCount);
    }

    @Test
    void theBestCandidateGetsOneAndTheWorstGetsZero() {
        Instant now = Instant.now();
        var strong = file("strong", "the user prefers dark mode", now, 0.9);
        var weak = file("weak", "the build uses gradle", now, 0.1);

        var ranked = MemoryRanker.rank(List.of(weak, strong), "dark mode", List.of());

        assertEquals("strong", ranked.get(0).candidate().id());
        assertEquals(1.0, ranked.get(0).factors().relevance(), 1e-9);
        assertEquals(0.0, ranked.get(1).factors().relevance(), 1e-9);
    }

    @Test
    void aFactorWithNoVariationContributesNothing() {
        Instant now = Instant.now();
        // neither candidate matches the query, and both are equally fresh
        var a = file("a", "the build uses gradle", now, null);
        var b = file("b", "the build uses maven", now, null);

        var ranked = MemoryRanker.rank(List.of(a, b), "something unrelated", List.of());

        assertEquals(ranked.get(0).factors().total(), ranked.get(1).factors().total(), 1e-9,
                "a factor with no variation must not invent an ordering");
    }

    @Test
    void aMissingImportanceIsImputedNotTreatedAsZero() {
        Instant now = Instant.now();
        var scored = file("scored", "the build uses gradle", now, 0.9);
        var trivial = file("trivial", "the build uses maven", now, 0.1);
        var unscored = file("unscored", "the build uses ant", now, null);

        var ranked = MemoryRanker.rank(List.of(scored, trivial, unscored), "gradle", List.of());

        var unscoredFactors = ranked.stream()
                .filter(r -> r.candidate().id().equals("unscored")).findFirst().orElseThrow().factors();
        assertTrue(unscoredFactors.importance() > 0.0,
                "★ an unscored candidate must not be pushed to the bottom of the "
                        + "importance factor — it means \"not recorded\", not \"trivial\"");
        assertEquals(0.5, unscoredFactors.importance(), 1e-9,
                "★ the missing value is imputed with the MEAN of the present ones");
        assertEquals(1.0, ranked.stream()
                .filter(r -> r.candidate().id().equals("scored")).findFirst().orElseThrow()
                .factors().importance(), 1e-9);
    }

    @Test
    void theUsedMemoryBeatsTheBrandNewOne() {
        Instant now = Instant.now();
        // "an old but heavily used fact" vs "a brand new fact": the old
        // one has been used twenty times. Dropping the frequency signal
        // would hand this to the new one.
        var used = entry("used", "the same text", now, null, 20);
        var fresh = entry("fresh", "the same text", now, null, 0);

        var ranked = MemoryRanker.rank(List.of(fresh, used), "same", List.of());

        assertEquals("used", ranked.get(0).candidate().id(),
                "★ the frequency signal must survive the redesign");
        assertTrue(ranked.get(0).factors().frequency() > ranked.get(1).factors().frequency());
    }

    @Test
    void aNearConstantFactorIsNotAmplifiedIntoAnOrdering() {
        Instant now = Instant.now();
        // two candidates whose recency differs by a millisecond: min-max
        // would push them to 0.0 and 1.0 — a full swing for noise.
        var older = entry("older", "the same text", now.minus(1, ChronoUnit.MILLIS), null, 3);
        var newer = entry("newer", "the same text", now, null, 3);

        var ranked = MemoryRanker.rank(List.of(older, newer), "same", List.of());

        assertEquals(ranked.get(0).factors().recency(), ranked.get(1).factors().recency(), 1e-9,
                "★ a factor whose spread is noise must stay flat");
        assertEquals(ranked.get(0).factors().total(), ranked.get(1).factors().total(), 1e-9);
    }

    @Test
    void theImportanceScoreDecidesWhenTheRestIsEqual() {
        Instant now = Instant.now();
        var important = file("important", "the same text", now, 0.9);
        var trivial = file("trivial", "the same text", now, 0.2);

        var ranked = MemoryRanker.rank(List.of(trivial, important), "same", List.of());

        assertEquals("important", ranked.get(0).candidate().id());
    }

    @Test
    void theFresherCandidateWinsWhenTheRestIsEqual() {
        Instant now = Instant.now();
        var fresh = file("fresh", "the same text", now, 0.5);
        var stale = file("stale", "the same text", now.minus(60, ChronoUnit.DAYS), 0.5);

        var ranked = MemoryRanker.rank(List.of(stale, fresh), "same", List.of());

        assertEquals("fresh", ranked.get(0).candidate().id());
        assertTrue(ranked.get(0).factors().recency() > ranked.get(1).factors().recency());
    }

    @Test
    void relevanceWorksForAChineseQuery() {
        Instant now = Instant.now();
        var aboutDark = file("cn-hit", "用户偏好深色主题", now, null);
        var aboutBuild = file("cn-miss", "这个项目用 gradle 构建", now, null);

        var ranked = MemoryRanker.rank(List.of(aboutBuild, aboutDark), "用户喜欢什么主题", List.of());

        assertEquals("cn-hit", ranked.get(0).candidate().id(),
                "★ relevance must not be structurally zero for a Chinese question");
        assertTrue(ranked.get(0).factors().relevance() > ranked.get(1).factors().relevance());
    }

    @Test
    void aFileAndAnEntryCompeteInOneList() {
        Instant now = Instant.now();
        var file = file("the-file", "the user prefers dark mode", now, null);
        var entry = new MemoryRanker.Candidate(
                MemoryRanker.Kind.ENTRY, "the-entry", "project", "entry",
                "the user prefers dark mode", now, null, "the user prefers dark mode", 0);

        var ranked = MemoryRanker.rank(List.of(entry, file), "dark mode", List.of());

        assertEquals(2, ranked.size());
        assertTrue(ranked.get(0).factors().total() >= ranked.get(1).factors().total());
        assertTrue(ranked.stream().anyMatch(r -> r.candidate().kind() == MemoryRanker.Kind.FILE));
        assertTrue(ranked.stream().anyMatch(r -> r.candidate().kind() == MemoryRanker.Kind.ENTRY));
    }

    @Test
    void anEmptyPoolRanksToNothing() {
        assertTrue(MemoryRanker.rank(List.of(), "anything", List.of()).isEmpty());
        assertTrue(MemoryRanker.rank(null, "anything", List.of()).isEmpty());
    }
}
