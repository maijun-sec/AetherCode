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

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * R504: THE GAUGE FOR MEMORY RECALL.
 *
 * <p>★ WHY THIS TEST EXISTS ★ the peer blog's gap analysis measured the
 * absence literally: {@code NDCG}, {@code ndcg}, {@code Recall@},
 * {@code recallAt}, {@code recall_at}, {@code recallK} and
 * {@code precisionAt} have ZERO hits in the production sources, so
 * "memory recall cannot be measured" was a fact about the repository.
 * This class pins the arithmetic that makes the statement false.
 *
 * <p>★ WHAT IS PINNED ★ the two numbers mean different things (did it
 * come back at all vs did it come back EARLY), a case without ground
 * truth is rejected rather than scored as zero, and the aggregate is the
 * MEAN of the cases (a micro average would let one easy case carry a
 * hard one).
 */
class MemoryRecallGaugeR504Test {

    @Test
    void recallAt_countsTheRelevantIdsInsideTheCutOff() {
        List<String> ranked = List.of("a", "b", "c", "d");
        // "c" is the 3rd, so a cut-off of 3 keeps it and a cut-off of 2 does not.
        assertThat(MemoryRecallGauge.recallAt(ranked, Set.of("a", "c"), 3))
                .isEqualTo(1.0);
        assertThat(MemoryRecallGauge.recallAt(ranked, Set.of("a", "c"), 2))
                .isEqualTo(1.0 / 2.0);
    }

    @Test
    void recallAt_isZeroWhenNothingRelevantCameBack() {
        assertThat(MemoryRecallGauge.recallAt(List.of("a", "b"), Set.of("z"), 5))
                .isEqualTo(0.0);
    }

    @Test
    void ndcgAt_rewardsAnEarlyHit() {
        double early = MemoryRecallGauge.ndcgAt(List.of("a", "x", "y"), Set.of("a"), 3);
        double late = MemoryRecallGauge.ndcgAt(List.of("x", "y", "a"), Set.of("a"), 3);
        // The same hit at rank 1 is worth twice the hit at rank 3.
        assertThat(early).isEqualTo(1.0);
        assertThat(late).isEqualTo(0.5);
        assertThat(early).isGreaterThan(late);
    }

    @Test
    void ndcgAt_isOneWhenTheIdealOrderingComesBack() {
        assertThat(MemoryRecallGauge.ndcgAt(List.of("a", "b", "c"), Set.of("a", "b"), 3))
                .isEqualTo(1.0);
    }

    @Test
    void ndcgAt_isNormalisedAgainstTheIdealOrdering() {
        // Two relevant ids, only one of them in the top 2: the score is
        // DCG(1 hit at rank 1) / IDCG(2 hits at ranks 1 and 2).
        double dcg = 1.0;
        double idcg = 1.0 + 1.0 / (Math.log(3) / Math.log(2));
        assertThat(MemoryRecallGauge.ndcgAt(List.of("a", "x"), Set.of("a", "b"), 2))
                .isEqualTo(dcg / idcg);
    }

    @Test
    void measure_computesTheMacroAverageOverTheCases() {
        List<MemoryRecallGauge.Case> cases = List.of(
                new MemoryRecallGauge.Case("easy", "q1", List.of("a")),
                new MemoryRecallGauge.Case("hard", "q2", List.of("z")));

        MemoryRecallGauge.Result r = MemoryRecallGauge.measure(cases, 5, (query, k) ->
                "q1".equals(query) ? List.of("a") : List.of("y"));

        assertThat(r.k()).isEqualTo(5);
        assertThat(r.cases()).isEqualTo(2);
        assertThat(r.macroRecall()).isEqualTo(0.5);
        assertThat(r.perCase()).hasSize(2);
        assertThat(r.perCase().get(0).hits()).isEqualTo(1);
        assertThat(r.perCase().get(1).hits()).isEqualTo(0);
    }

    @Test
    void measure_rejectsACaseWithoutGroundTruth() {
        List<MemoryRecallGauge.Case> cases =
                List.of(new MemoryRecallGauge.Case("empty", "q", List.of()));

        assertThatThrownBy(() -> MemoryRecallGauge.measure(cases, 5, (q, k) -> List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("ground truth");
    }

    @Test
    void measure_rejectsACaseWithoutAQuery() {
        List<MemoryRecallGauge.Case> cases =
                List.of(new MemoryRecallGauge.Case("noquery", "  ", List.of("a")));

        assertThatThrownBy(() -> MemoryRecallGauge.measure(cases, 5, (q, k) -> List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("query");
    }

    @Test
    void measure_rejectsAnEmptyCaseList() {
        assertThatThrownBy(() -> MemoryRecallGauge.measure(List.of(), 5, (q, k) -> List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void measure_recordsHowManyCameBack() {
        List<MemoryRecallGauge.Case> cases =
                List.of(new MemoryRecallGauge.Case("short", "q", List.of("a")));

        MemoryRecallGauge.Result r = MemoryRecallGauge.measure(cases, 5, (q, k) -> List.of("a"));

        assertThat(r.perCase().get(0).retrieved()).isEqualTo(1);
        assertThat(r.perCase().get(0).recall()).isEqualTo(1.0);
    }

    @Test
    void measure_countsADuplicateIdOnce() {
        List<MemoryRecallGauge.Case> cases =
                List.of(new MemoryRecallGauge.Case("dup", "q", List.of("a", "b")));

        MemoryRecallGauge.Result r = MemoryRecallGauge.measure(cases, 5,
                (q, k) -> List.of("a", "a", "b"));

        assertThat(r.perCase().get(0).hits()).isEqualTo(2);
        assertThat(r.perCase().get(0).recall()).isEqualTo(1.0);
    }

    @Test
    void measure_usesTheDefaultCutOffWhenKIsNotPositive() {
        List<MemoryRecallGauge.Case> cases =
                List.of(new MemoryRecallGauge.Case("k", "q", List.of("a")));

        MemoryRecallGauge.Result r = MemoryRecallGauge.measure(cases, 0, (q, k) -> List.of("a"));

        assertThat(r.k()).isEqualTo(MemoryRecallGauge.DEFAULT_K);
    }

    @Test
    void measure_passesTheCutOffToTheRetriever() {
        List<Integer> cuts = new ArrayList<>();
        List<MemoryRecallGauge.Case> cases =
                List.of(new MemoryRecallGauge.Case("cut", "q", List.of("a")));

        MemoryRecallGauge.measure(cases, 3, (q, k) -> {
            cuts.add(k);
            return List.of("a");
        });

        assertThat(cuts).containsExactly(3);
    }
}
