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
import static org.assertj.core.data.Offset.offset;

/**
 * R419y: the report carries the uncertainty and the run dimension.
 *
 * <p>★ WHAT WAS MISSING ★ a report said "A1 = 0.90" and stopped
 * there. Three things were missing:
 *
 * <ol>
 *   <li>how wide the interval around that number is;</li>
 *   <li>how big a difference this suite can read at all (the MDE);</li>
 *   <li>what a single repetition looked like — the report had a
 *       category view and a task view, but the <b>run</b> view was
 *       gone, and a run index only exists while the runs are being
 *       aggregated.</li>
 * </ol>
 */
class EvalReportUncertaintyR419yTest {

    private static EvalResult run(String testId, int runIdx, boolean passed) {
        return new EvalResult(testId, runIdx, "out", List.of(),
                0.10, 10, 20, 100, null, Map.of(),
                passed ? 1.0 : 0.0, passed);
    }

    @Test
    void everyCategoryCarriesItsInterval() {
        List<EvalResult> results = new ArrayList<>();
        results.add(run("A1.task", 0, true));
        results.add(run("A1.task", 1, true));
        results.add(run("A1.task", 2, false));

        var report = new ScoreAggregator().aggregate(results, Map.of());
        var a1 = report.byCategory.get("A1");

        assertThat(a1).as("A1 vanished from the report").isNotNull();
        assertThat(a1.n).isEqualTo(3);
        assertThat(a1.passed).isEqualTo(2);
        assertThat(a1.taskCount).as("one task, three runs").isEqualTo(1);
        assertThat(a1.score).isCloseTo(2.0 / 3.0, offset(1e-9));

        // the interval is around the score, and it contains it
        assertThat(a1.wilsonLow).isLessThan(a1.score);
        assertThat(a1.wilsonHigh).isGreaterThan(a1.score);
        assertThat(a1.wilsonLow).isGreaterThanOrEqualTo(0.0);
        assertThat(a1.wilsonHigh).isLessThanOrEqualTo(1.0);
        assertThat(a1.ciText).contains("CI").contains("n=3");
    }

    @Test
    void theReportCarriesTheMinimumDetectableEffect() {
        List<EvalResult> results = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            results.add(run("A1.task-" + i, 0, true));
        }

        var report = new ScoreAggregator().aggregate(results, Map.of());

        assertThat(report.taskCount).isEqualTo(30);
        assertThat(report.runCount).isEqualTo(30);
        // MDE = 1.96·√(0.5/30) = 25.3pp — the blog's own table.
        assertThat(report.minDetectableEffect).isCloseTo(0.253, offset(0.001));
        assertThat(report.mdeText).contains("25.3").contains("n=30");
    }

    @Test
    void theRunDimensionIsKept() {
        List<EvalResult> results = new ArrayList<>();
        results.add(run("A1.task", 0, true));
        results.add(run("A2.task", 0, false));
        results.add(run("A1.task", 1, true));
        results.add(run("A2.task", 1, true));

        var report = new ScoreAggregator().aggregate(results, Map.of());

        assertThat(report.byRun).hasSize(2);
        var run0 = report.byRun.get("0");
        var run1 = report.byRun.get("1");

        assertThat(run0.n).isEqualTo(2);
        assertThat(run0.passed).isEqualTo(1);
        assertThat(run0.byCategory).containsOnlyKeys("A1", "A2");
        assertThat(run0.byCategory.get("A1").score()).isEqualTo(1.0);
        assertThat(run0.byCategory.get("A2").score()).isEqualTo(0.0);

        assertThat(run1.passed).isEqualTo(2);
        assertThat(run1.score).isEqualTo(1.0);
    }

    @Test
    void aCategoryTheRunDidNotCoverIsNotAZero() {
        List<EvalResult> results = new ArrayList<>();
        results.add(run("A1.task", 0, true));
        results.add(run("A2.task", 1, true));

        var report = new ScoreAggregator().aggregate(results, Map.of());

        var run0 = report.byRun.get("0");
        var run1 = report.byRun.get("1");
        assertThat(run0.byCategory).containsOnlyKeys("A1");
        assertThat(run1.byCategory).containsOnlyKeys("A2");
        // ★ "did not run" is not "ran and scored zero" ★
        assertThat(run0.byCategory.containsKey("A2")).isFalse();
    }

    @Test
    void anEmptyReportSaysSoRatherThanInventingNumbers() {
        var report = new ScoreAggregator().aggregate(List.of(), Map.of());

        assertThat(report.runCount).isZero();
        assertThat(report.taskCount).isZero();
        assertThat(report.byRun).isEmpty();
        assertThat(report.mdeText).isEqualTo("N/A (no tasks)");
        // with no tasks nothing is detectable — the MDE is the whole range
        assertThat(report.minDetectableEffect).isEqualTo(1.0);
    }
}
