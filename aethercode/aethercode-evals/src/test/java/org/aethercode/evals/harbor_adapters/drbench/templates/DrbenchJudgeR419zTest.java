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
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */

package org.aethercode.evals.harbor_adapters.drbench.templates;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * R419z: THE DRBENCH ENTRY POINT MUST NOT PUBLISH A FAKE ZERO.
 *
 * <p>★ WHAT WAS WRONG ★ the verifier entry point computed
 * {@code compute(null)} — which answered with a map of zeros — and
 * wrote THAT to {@code reward.json}. Every run that could not be
 * scored published a reward of {@code 0.0}, and the breakdown said
 * nothing about the difference. Harbor reads the reward file, so an
 * unscored run was indistinguishable from a run that scored nothing.
 *
 * <p>★ WHAT IS PINNED ★
 *
 * <ul>
 *   <li>a run with no upstream score writes NO reward file, says
 *       {@code scored: false} in the breakdown, and exits non-zero;</li>
 *   <li>a run WITH an upstream score writes the reward file and the
 *       real numbers;</li>
 *   <li>an INCOMPLETE upstream score is not a score — the missing
 *       metrics are named;</li>
 *   <li>the helper that produced the zeros is gone, and the source
 *       pin keeps it gone (a source pin, because a method that
 *       returns zeros is exactly the thing a behavioural test cannot
 *       see).</li>
 * </ul>
 */
class DrbenchJudgeR419zTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @TempDir
    Path tmp;

    private Path report;
    private Path reward;
    private Path breakdown;

    @BeforeEach
    void pointTheEntryPointAtTheTempDir() {
        report = tmp.resolve("report.md");
        reward = tmp.resolve("verifier").resolve("reward.json");
        breakdown = tmp.resolve("verifier").resolve("drbench_metrics.json");
        System.setProperty(DrbenchJudge.REPORT_PATH_PROPERTY, report.toString());
        System.setProperty(DrbenchJudge.REWARD_PATH_PROPERTY, reward.toString());
        System.setProperty(DrbenchJudge.BREAKDOWN_PATH_PROPERTY, breakdown.toString());
        System.clearProperty(DrbenchJudge.UPSTREAM_SCORES_PROPERTY);
    }

    @AfterEach
    void clearTheProperties() {
        System.clearProperty(DrbenchJudge.REPORT_PATH_PROPERTY);
        System.clearProperty(DrbenchJudge.REWARD_PATH_PROPERTY);
        System.clearProperty(DrbenchJudge.BREAKDOWN_PATH_PROPERTY);
        System.clearProperty(DrbenchJudge.UPSTREAM_SCORES_PROPERTY);
    }

    // ------------------------------------------------------------------
    // the run that could not be scored
    // ------------------------------------------------------------------

    @Test
    void aRunWithNoUpstreamScoreWritesNoRewardFile() throws Exception {
        Files.writeString(report, "# the report\n", StandardCharsets.UTF_8);

        int code = DrbenchJudge.run(new String[0]);

        assertThat(code)
                .as("an unscored run must not exit 0 — the exit code is one of the "
                        + "three ways the run says so")
                .isEqualTo(DrbenchJudge.EXIT_NOT_SCORED);
        assertThat(Files.exists(reward))
                .as("★ THE POINT ★ no reward file may be written for a run that was "
                        + "not scored: a reward of zero would be read as a measurement")
                .isFalse();
        assertThat(Files.exists(breakdown))
                .as("but the breakdown must exist — it is where the reason lives")
                .isTrue();
    }

    @Test
    void theBreakdownSaysTheRunWasNotScored() throws Exception {
        Files.writeString(report, "# the report\n", StandardCharsets.UTF_8);

        DrbenchJudge.run(new String[0]);

        JsonNode node = readJson(breakdown);
        assertThat(node.path("scored").asBoolean())
                .as("the breakdown must say the run was NOT scored")
                .isFalse();
        assertThat(node.path("status").asText())
                .isEqualTo("not_scored");
        assertThat(node.path("reason").asText())
                .as("and say WHY")
                .contains("no upstream scores");
    }

    @Test
    void aMissingReportIsNotScoredEither() throws Exception {
        int code = DrbenchJudge.run(new String[0]);

        assertThat(code).isEqualTo(DrbenchJudge.EXIT_NOT_SCORED);
        assertThat(Files.exists(reward)).isFalse();
        assertThat(readJson(breakdown).path("reason").asText())
                .as("a missing report and missing scores are different failures and "
                        + "must be reported differently")
                .contains("no report");
    }

    // ------------------------------------------------------------------
    // the run that could be scored
    // ------------------------------------------------------------------

    @Test
    void aRunWithAnUpstreamScoreWritesTheRealReward() throws Exception {
        Files.writeString(report, "# the report\n", StandardCharsets.UTF_8);
        Path scores = tmp.resolve("upstream.json");
        Files.writeString(scores, """
                {
                  "insights_recall": 0.5,
                  "distractor_recall": 0.25,
                  "factuality": 0.75,
                  "report_quality": 1.0
                }
                """, StandardCharsets.UTF_8);

        int code = DrbenchJudge.run(new String[]{scores.toString()});

        assertThat(code).isZero();
        assertThat(Files.exists(reward)).isTrue();

        JsonNode node = readJson(reward);
        assertThat(node.path("insights_recall").asDouble())
                .as("the reward file carries the upstream numbers, not zeros")
                .isEqualTo(0.5);
        assertThat(node.path("distractor_recall").asDouble()).isEqualTo(0.25);
        assertThat(node.path("factuality").asDouble()).isEqualTo(0.75);
        assertThat(node.path("report_quality").asDouble()).isEqualTo(1.0);
        assertThat(node.path("distractor_avoidance").asDouble())
                .as("the paper's own transform: avoidance = 1 - distractor recall")
                .isEqualTo(0.75);
        assertThat(node.path("reward").asDouble())
                .as("the composite is the harmonic mean of the four components")
                .isGreaterThan(0.0);

        assertThat(readJson(breakdown).path("scored").asBoolean()).isTrue();
    }

    @Test
    void anIncompleteUpstreamScoreIsNotAScore() throws Exception {
        Files.writeString(report, "# the report\n", StandardCharsets.UTF_8);
        Path scores = tmp.resolve("partial.json");
        Files.writeString(scores, """
                { "insights_recall": 0.5, "factuality": 0.75 }
                """, StandardCharsets.UTF_8);

        int code = DrbenchJudge.run(new String[]{scores.toString()});

        assertThat(code).isEqualTo(DrbenchJudge.EXIT_NOT_SCORED);
        assertThat(Files.exists(reward))
                .as("a partial score must not be published as a full one")
                .isFalse();
        assertThat(readJson(breakdown).path("reason").asText())
                .as("the missing metrics must be NAMED — 'not scored' without a "
                        + "reason is not an answer")
                .contains("distractor_recall")
                .contains("report_quality");
    }

    // ------------------------------------------------------------------
    // the helper that produced the zeros
    // ------------------------------------------------------------------

    @Test
    void computeRefusesToInventAScore() {
        assertThatThrownBy(() -> DrbenchJudge.compute(null))
                .as("no scores is not a score of zero")
                .isInstanceOf(DrbenchJudge.NotScoredException.class);

        assertThatThrownBy(() -> DrbenchJudge.compute(Map.of("insights_recall", 0.5)))
                .as("a partial score is not a score")
                .isInstanceOf(DrbenchJudge.NotScoredException.class);
    }

    @Test
    void theHelperThatProducedTheZerosIsGone() throws Exception {
        // ★ WHY A SOURCE PIN ★ a method that returns a map of zeros is
        // invisible to a behavioural test as long as nobody calls it —
        // and the whole point of the pin is that it comes back the
        // moment somebody does.
        Path src = Path.of("src", "main", "java", "org", "aethercode", "evals",
                "harbor_adapters", "drbench", "templates", "DrbenchJudge.java");
        assertThat(Files.exists(src))
                .as("the gate must read the REAL source — if it found nothing "
                        + "because it looked in the wrong place, it would pass "
                        + "vacuously")
                .isTrue();

        String code = Files.readString(src, StandardCharsets.UTF_8);

        assertThat(code)
                .as("the zero-reward helper must not come back")
                .doesNotContain("zeroRewards");
        assertThat(code)
                .as("and no reward of 0.0 may be written by hand")
                .doesNotContain("rewards.put(\"reward\", 0.0)");
    }

    @Test
    void theUpstreamScoreFileIsReadInEveryShapeUpstreamMightWriteIt() throws Exception {
        Path nested = tmp.resolve("nested.json");
        Files.writeString(nested, """
                { "scores": { "insights_recall": 0.1, "distractor_recall": 0.2,
                              "factuality": 0.3, "report_quality": 0.4 } }
                """, StandardCharsets.UTF_8);

        var read = DrbenchJudge.readUpstreamScores(nested);
        assertThat(read).isPresent();
        assertThat(read.get())
                .as("a scorer that only accepts one spelling of the score file "
                        + "fails on the others with a zero")
                .containsEntry("insights_recall", 0.1)
                .containsEntry("report_quality", 0.4);

        assertThat(DrbenchJudge.readUpstreamScores(tmp.resolve("nope.json")))
                .as("a missing file is not a score")
                .isEmpty();
    }

    @Test
    void theMetricNamesTheRewardFileMustCarryAreUnchanged() {
        assertThat(DrbenchJudge.METRIC_NAMES)
                .as("the reward file's shape is a contract the harness reads")
                .containsExactlyInAnyOrder("insights_recall", "distractor_recall",
                        "distractor_avoidance", "factuality", "report_quality");
        assertThat(DrbenchJudge.UPSTREAM_METRICS)
                .as("the upstream metrics are the four the paper defines")
                .containsExactlyInAnyOrder("insights_recall", "distractor_recall",
                        "factuality", "report_quality");
    }

    private static JsonNode readJson(Path path) throws Exception {
        return MAPPER.readTree(Files.readString(path, StandardCharsets.UTF_8));
    }
}
