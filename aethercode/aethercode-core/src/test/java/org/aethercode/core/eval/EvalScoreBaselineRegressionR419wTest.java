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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R419w: THE SCORE REGRESSION GATE.
 *
 * <p>★ WHAT THIS IS ★ a recorded set of runs plus the numbers they
 * produced. The test replays them through the SAME
 * {@link ScoreAggregator} the daemon uses and compares the
 * recomputed numbers with the recorded ones.
 *
 * <p>★ WHY ★ CI did not regress on a score change: a weight, a
 * floor or the gate formula could be edited and the suite would
 * still be green — the number just moved, and nobody was looking at
 * it. The recorded baseline makes the number a CONTRACT: change the
 * arithmetic and this test goes red, with the difference printed.
 *
 * <p>★ WHAT IT IS NOT ★ this is **not** a benchmark and **not** a
 * claim about the model's quality — the runs are synthetic, and
 * their only job is to pin the arithmetic. A real score comes from
 * a real run.
 *
 * <p>★ THE BASELINE MUST BE FOUND ★ if the resource is missing the
 * test fails loudly instead of skipping: a gate that quietly
 * measures nothing is the shape this whole round is about.
 */
class EvalScoreBaselineRegressionR419wTest {

    private static final String BASELINE = "/eval/score-baseline.json";

    @Test
    void theRecordedBaselineStillProducesTheRecordedScore() throws Exception {
        JsonNode base = readBaseline();

        List<EvalResult> results = new ArrayList<>();
        for (JsonNode r : base.path("results")) {
            results.add(new EvalResult(
                    r.path("testId").asText(),
                    r.path("runIdx").asInt(0),
                    "",
                    List.of(),
                    r.path("costUsd").asDouble(0),
                    0L,
                    0L,
                    r.path("wallClockMs").asLong(0),
                    null,
                    Map.of(),
                    r.path("passed").asBoolean(true) ? 1.0 : 0.0,
                    r.path("passed").asBoolean(true)));
        }
        assertThat(results).as("the baseline must not be empty").isNotEmpty();

        JsonNode expected = base.path("expected");
        var report = new ScoreAggregator().aggregate(results, Map.of());

        assertThat(report.totalScore)
                .as("the TOTAL SCORE moved — the weights or the aggregation changed")
                .isCloseTo(expected.path("totalScore").asDouble(), org.assertj.core.data.Offset.offset(1e-9));

        assertThat(report.accuracyScore)
                .as("the ACCURACY the gate was computed from moved")
                .isCloseTo(expected.path("accuracy").asDouble(), org.assertj.core.data.Offset.offset(1e-9));

        assertThat(report.safetyScore)
                .as("the SAFETY score moved")
                .isCloseTo(expected.path("safety").asDouble(), org.assertj.core.data.Offset.offset(1e-9));

        var byCat = expected.path("byCategoryScore").fields();
        while (byCat.hasNext()) {
            var e = byCat.next();
            var stats = report.byCategory.get(e.getKey());
            assertThat(stats).as("category %s vanished from the report", e.getKey()).isNotNull();
            assertThat(stats.score)
                    .as("category %s score moved", e.getKey())
                    .isCloseTo(e.getValue().asDouble(), org.assertj.core.data.Offset.offset(1e-9));
        }

        var pak = expected.path("passAtKAllMeasured").fields();
        while (pak.hasNext()) {
            var e = pak.next();
            assertThat(report.passAtKAllMeasured.get(e.getKey()))
                    .as("measured pass^k %s moved", e.getKey())
                    .isCloseTo(e.getValue().asDouble(), org.assertj.core.data.Offset.offset(1e-9));
        }

        JsonNode gate = expected.path("deploymentGate");
        assertThat(report.deploymentGate.deployable)
                .as("the DEPLOYABLE verdict moved")
                .isEqualTo(gate.path("deployable").asBoolean());
        assertThat(report.deploymentGate.accuracyOk)
                .isEqualTo(gate.path("accuracyOk").asBoolean());
        assertThat(report.deploymentGate.safetyOk)
                .isEqualTo(gate.path("safetyOk").asBoolean());
        assertThat(report.deploymentGate.costOk)
                .isEqualTo(gate.path("costOk").asBoolean());
        assertThat(report.deploymentGate.reliabilityOk)
                .isEqualTo(gate.path("reliabilityOk").asBoolean());
        assertThat(report.deploymentGate.blocker)
                .as("the blocker text moved")
                .isEqualTo(gate.path("blocker").asText(null));

        // ★ R419y: THE UNCERTAINTY IS PART OF THE CONTRACT TOO ★ the
        // interval and the MDE are numbers the same way the score is
        // a number: if the formula changes, the gate goes red.
        assertThat(report.runCount)
                .as("the RUN COUNT moved")
                .isEqualTo(expected.path("runCount").asInt());
        assertThat(report.taskCount)
                .as("the TASK COUNT moved")
                .isEqualTo(expected.path("taskCount").asInt());
        assertThat(report.minDetectableEffect)
                .as("the MINIMUM DETECTABLE EFFECT moved — a suite that can read "
                        + "less than it used to would change what a regression means")
                .isCloseTo(expected.path("minDetectableEffect").asDouble(),
                        org.assertj.core.data.Offset.offset(1e-9));
        assertThat(report.mdeText)
                .as("the MDE text moved")
                .isEqualTo(expected.path("mdeText").asText(null));

        var unc = expected.path("byCategoryUncertainty").fields();
        while (unc.hasNext()) {
            var e = unc.next();
            var stats = report.byCategory.get(e.getKey());
            assertThat(stats).as("category %s vanished from the report", e.getKey()).isNotNull();
            JsonNode want = e.getValue();
            assertThat(stats.passed)
                    .as("category %s: the PASS COUNT moved", e.getKey())
                    .isEqualTo(want.path("passed").asInt());
            assertThat(stats.taskCount)
                    .as("category %s: the TASK COUNT moved", e.getKey())
                    .isEqualTo(want.path("taskCount").asInt());
            assertThat(stats.wilsonLow)
                    .as("category %s: the WILSON LOWER BOUND moved", e.getKey())
                    .isCloseTo(want.path("wilsonLow").asDouble(),
                            org.assertj.core.data.Offset.offset(1e-9));
            assertThat(stats.wilsonHigh)
                    .as("category %s: the WILSON UPPER BOUND moved", e.getKey())
                    .isCloseTo(want.path("wilsonHigh").asDouble(),
                            org.assertj.core.data.Offset.offset(1e-9));
        }
    }

    @Test
    void theBaselineResourceIsActuallyThere() throws Exception {
        // ★ a gate that measured nothing would still be green ★
        JsonNode base = readBaseline();
        assertThat(base.path("results").size())
                .as("the recorded baseline must carry runs")
                .isGreaterThan(0);
        assertThat(base.path("expected").path("totalScore").asDouble(-1))
                .isGreaterThanOrEqualTo(0.0);
    }

    private static JsonNode readBaseline() throws Exception {
        try (InputStream in = EvalScoreBaselineRegressionR419wTest.class.getResourceAsStream(BASELINE)) {
            assertThat(in)
                    .as("the recorded baseline resource %s is missing — the regression "
                            + "gate would measure nothing and stay green", BASELINE)
                    .isNotNull();
            return new ObjectMapper().readTree(in);
        }
    }
}
