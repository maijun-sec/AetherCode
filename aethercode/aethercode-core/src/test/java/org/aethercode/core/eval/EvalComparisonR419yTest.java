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

package org.aethercode.core.eval;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419y: the comparison — "is the new version better, or is the
 * difference noise?"
 *
 * <p>★ THE POINT OF THE WHOLE ROUND ★ a score without an interval is
 * a fact, and a difference without the MDE is a fact too. The
 * comparison is where the uncertainty pays off: a suite of 30 tasks
 * cannot read a 6-point change, so a comparison that says "+6.0pp,
 * improved!" is lying by omission.
 */
class EvalComparisonR419yTest {

    /** A suite of {@code tasks} tasks in one category, {@code passedOf} of them passing. */
    private static ScoreAggregator.EvalReport report(int tasks, int passedOf) {
        List<EvalResult> results = new ArrayList<>();
        for (int i = 0; i < tasks; i++) {
            results.add(new EvalResult("A1.task-" + i, 0, "out", List.of(),
                    0.10, 10, 20, 100, null, Map.of(),
                    i < passedOf ? 1.0 : 0.0, i < passedOf));
        }
        return new ScoreAggregator().aggregate(results, Map.of());
    }

    @Test
    void aSmallDifferenceIsNotReadable() {
        var before = report(30, 24); // 80%
        var after = report(30, 26);  // 86.7% — a 6.7pp change
        var cmp = EvalComparison.compare(before, after);

        assertThat(cmp.comparable).isTrue();
        var a1 = cmp.categories.get(0);
        assertThat(a1.category).isEqualTo("A1");
        assertThat(a1.delta).isCloseTo(0.0667, org.assertj.core.data.Offset.offset(1e-3));
        // MDE for 30 tasks is 25.3pp — the change is far below it.
        assertThat(a1.readable).isFalse();
        assertThat(a1.note).contains("读不出");
        assertThat(cmp.accuracyReadable).isFalse();
        assertThat(cmp.summary).contains("读不出");
    }

    @Test
    void aLargeDifferenceIsReadable() {
        var before = report(30, 6);  // 20%
        var after = report(30, 30);  // 100%
        var cmp = EvalComparison.compare(before, after);

        var a1 = cmp.categories.get(0);
        assertThat(a1.readable).isTrue();
        assertThat(a1.note).contains("可读出");
        assertThat(cmp.accuracyReadable).isTrue();
    }

    @Test
    void oneReportIsNotAComparison() {
        var cmp = EvalComparison.compare(report(30, 24), null);

        assertThat(cmp.comparable).isFalse();
        assertThat(cmp.reason).isNotBlank();
        assertThat(cmp.categories).isEmpty();
        // ★ "no second report" is not "no difference" ★
        assertThat(cmp.accuracyDelta).isEqualTo(0.0);
        assertThat(cmp.accuracyReadable).isFalse();
        assertThat(cmp.summary).contains("读不出");
    }

    @Test
    void aSuiteWithNoAccuracyCategoryHasNoSuiteLevelVerdict() {
        // A9 is the COST category — it is not an accuracy category,
        // so the accuracy score was never measured.
        var before = new ScoreAggregator().aggregate(List.of(
                new EvalResult("A9.cost", 0, "out", List.of(),
                        0.10, 10, 20, 100, null, Map.of(), 1.0, true)), Map.of());
        var after = new ScoreAggregator().aggregate(List.of(
                new EvalResult("A9.cost", 0, "out", List.of(),
                        0.10, 10, 20, 100, null, Map.of(), 0.0, false)), Map.of());

        var cmp = EvalComparison.compare(before, after);

        assertThat(cmp.comparable).isTrue();
        assertThat(cmp.suiteComparable)
                .as("the accuracy score was never measured — there is no suite level delta")
                .isFalse();
        assertThat(cmp.suiteReason).isNotBlank();
        assertThat(cmp.summary).contains("准确率没有被测到");
    }

    @Test
    void aCategoryThatOnlyOneSideHasIsNotAMovement() {
        var before = report(30, 24);
        var after = new ScoreAggregator().aggregate(List.of(
                new EvalResult("A2.other", 0, "out", List.of(),
                        0.10, 10, 20, 100, null, Map.of(), 1.0, true)), Map.of());

        var cmp = EvalComparison.compare(before, after);

        var a1 = cmp.categories.stream()
                .filter(c -> "A1".equals(c.category)).findFirst().orElseThrow();
        var a2 = cmp.categories.stream()
                .filter(c -> "A2".equals(c.category)).findFirst().orElseThrow();

        assertThat(a1.comparable).isFalse();
        assertThat(a1.note).contains("不是变化");
        assertThat(a2.comparable).isFalse();
        assertThat(a2.note).contains("不是变化");
    }
}
