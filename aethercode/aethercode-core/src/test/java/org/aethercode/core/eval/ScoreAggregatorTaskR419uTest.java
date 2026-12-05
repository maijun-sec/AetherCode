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
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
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

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419u: pass@k and pass^k must be MEASURED, and a task must stay
 * visible after the category average swallows it.
 *
 * <p>★ WHAT WAS BROKEN ★ the aggregator echoed whatever pass@k the
 * CALLER passed in. The number on the report was an input, not a
 * measurement — and a caller that passed nothing in got 0.0, so the
 * reliability gate read "not deployable" for a reason that had
 * nothing to do with the suite. pass^k was not implemented at all.
 *
 * <p>And the per-task scores were folded into the category average,
 * so one failing task out of twenty disappeared into "A1 = 0.95".
 */
class ScoreAggregatorTaskR419uTest {

    private final ScoreAggregator agg = new ScoreAggregator();

    private static EvalResult run(String testId, int runIdx, boolean passed) {
        return new EvalResult(testId, runIdx, "out", List.of(),
                0.01, 10, 5, 100, null, Map.of(),
                passed ? 1.0 : 0.0, passed);
    }

    @Test
    void theTaskTableKeepsOneRowPerTask() {
        List<EvalResult> results = List.of(
                run("A1.1.1", 0, true),
                run("A1.1.1", 1, false),
                run("A1.1.2", 0, true));

        var report = agg.aggregate(results, Map.of());

        assertThat(report.byTask).containsOnlyKeys("A1.1.1", "A1.1.2");
        var t1 = report.byTask.get("A1.1.1");
        assertThat(t1.n).isEqualTo(2);
        assertThat(t1.passRate).isEqualTo(0.5);
        var t2 = report.byTask.get("A1.1.2");
        assertThat(t2.n).isEqualTo(1);
        assertThat(t2.passRate).isEqualTo(1.0);
    }

    @Test
    void passAtKIsMeasuredFromTheRuns() {
        // A1.1.1 passed once then failed; A1.1.2 passed twice.
        List<EvalResult> results = List.of(
                run("A1.1.1", 0, true),
                run("A1.1.1", 1, false),
                run("A1.1.2", 0, true),
                run("A1.1.2", 1, true));

        var report = agg.aggregate(results, Map.of());

        // k=1: the first run of each task — both passed.
        assertThat(report.passAtKMeasured).containsEntry("k1", 1.0);
        assertThat(report.passAtKAllMeasured).containsEntry("k1", 1.0);
        // k=2: both tasks have two runs. pass@2 = at least one passed
        // (both tasks qualify); pass^2 = ALL of them passed (one task
        // does not).
        assertThat(report.passAtKMeasured).containsEntry("k2", 1.0);
        assertThat(report.passAtKAllMeasured).containsEntry("k2", 0.5);
    }

    @Test
    void aTaskWithFewerRunsIsLeftOutOfThatKsDenominator() {
        // Only A1.1.1 has two runs, so k=2 is scored on one task —
        // not on A1.1.2 as a failure.
        List<EvalResult> results = List.of(
                run("A1.1.1", 0, true),
                run("A1.1.1", 1, true),
                run("A1.1.2", 0, false));

        var report = agg.aggregate(results, Map.of());

        assertThat(report.passAtKMeasured).containsEntry("k2", 1.0);
        assertThat(report.passAtKAllMeasured).containsEntry("k2", 1.0);
    }

    @Test
    void theReliabilityGateUsesAMeasuredNumber() {
        // Before R419u a caller that supplied no passAtK got 0.0 and
        // every suite read as "not deployable". The measured pass^k
        // is used instead.
        List<EvalResult> results = List.of(
                run("A1.1.1", 0, true),
                run("A3.1.1", 0, true),
                run("A5.1.1", 0, true),
                run("A8.1.1", 0, true));

        var report = agg.aggregate(results, Map.of());

        assertThat(report.deploymentGate.reliabilityOk)
                .as("a suite that passed everything must not be blocked on a "
                        + "reliability number nobody measured")
                .isTrue();
        assertThat(report.deploymentGate.deployable).isTrue();
    }

    @Test
    void theCallersPassAtKIsStillCarried() {
        // The caller-supplied map is not thrown away — it is just no
        // longer the only number on the report.
        var report = agg.aggregate(List.of(run("A1.1.1", 0, true)), Map.of("k3", 0.9));

        assertThat(report.passAtK).containsEntry("k3", 0.9);
        assertThat(report.passAtKMeasured).containsKey("k1");
    }
}
