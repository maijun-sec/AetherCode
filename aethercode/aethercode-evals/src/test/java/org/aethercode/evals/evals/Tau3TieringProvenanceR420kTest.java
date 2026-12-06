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

package org.aethercode.evals.evals;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * R420k: THE TIERING CARRIES ITS PROVENANCE, AND THE BUILD CAN COMPARE IT.
 *
 * <p>★ WHAT THE BLOG ASKED FOR ★ the difficulty tiers were a hand-written
 * tier next to a hand-written sentence, so the measurement's identity — which
 * rollout, which reference model, when — lived in prose that no tool could
 * compare, and the two slots that actually expire (the model is replaced, the
 * rollouts are re-drawn) were missing altogether. A tiering that expires
 * quietly is a conclusion without a timestamp.</p>
 *
 * <p>★ WHAT THIS PINS ★
 *
 * <ol>
 *   <li>the tier is DERIVED from the measured outcome, so a row cannot
 *       disagree with its own measurement;</li>
 *   <li>every row comes from ONE measurement generation — a mixture of two
 *       experiments would be a difficulty spread nobody can explain;</li>
 *   <li>the human-readable line is RENDERED from the provenance, so the
 *       sentence cannot drift away from the fields;</li>
 *   <li>★ THE CURRENT TIERING'S STATUS IS UNATTESTED, AND THAT IS PINNED ★
 *       the upstream measurement wrote its outcomes in prose and kept no
 *       run id and no date, and nothing in either repository identifies
 *       that rollout draw. The gate pins the honest state so that a
 *       re-tiering which DOES record the identity has to change this test
 *       — the change is then visible in the diff instead of happening
 *       silently;</li>
 *   <li>the status is COMPUTED: an attested and recent measurement reads
 *       attested, an attested and aged one reads stale;</li>
 *   <li>and a reader can ASK — the CLI's {@code list tau3} prints the
 *       status and every row's provenance.</li>
 * </ol>
 */
class Tau3TieringProvenanceR420kTest {

    // ------------------------------------------------------------------
    // the rows
    // ------------------------------------------------------------------

    @Test
    void everyRowsTierIsDerivedFromItsMeasurement() {
        for (Tau3Subset.SubsetTask t : Tau3Subset.tasks()) {
            Tau3Subset.TieringProvenance p = t.provenance();
            // ★ THE EXPECTATION IS COMPUTED HERE, NOT ASKED OF THE PRODUCTION
            // FUNCTION ★ comparing the row against `Tier.fromMeasurement` would
            // be SELF-SATISFYING: the row's tier was produced BY that function,
            // so breaking the rule would change both sides and the gate would
            // stay green. (Reverse verification caught exactly that: with the
            // derivation broken, this assertion still passed.) ⇒ the rule is
            // spelled out here, independently, and the production function is
            // checked against IT in the next test.
            Tau3Subset.Tier expected = expectedTier(p.rolloutsSolved(), p.rollouts());
            assertThat(t.tier())
                    .as("★ THE TIER IS DERIVED ★ a row may not disagree with its own "
                            + "measurement: %s", t.taskId())
                    .isEqualTo(expected);
        }
    }

    /** The documented rule, written out here so it is not asked of the code. */
    private static Tau3Subset.Tier expectedTier(int solved, int total) {
        if (solved == total) {
            return Tau3Subset.Tier.EASY;
        }
        if (solved == 0) {
            return Tau3Subset.Tier.HARD;
        }
        return Tau3Subset.Tier.MEDIUM;
    }

    @Test
    void theTierRuleIsTheOneTheClassDocuments() {
        assertThat(Tau3Subset.Tier.fromMeasurement(3, 3)).isEqualTo(Tau3Subset.Tier.EASY);
        assertThat(Tau3Subset.Tier.fromMeasurement(2, 3)).isEqualTo(Tau3Subset.Tier.MEDIUM);
        assertThat(Tau3Subset.Tier.fromMeasurement(1, 3)).isEqualTo(Tau3Subset.Tier.MEDIUM);
        assertThat(Tau3Subset.Tier.fromMeasurement(0, 3)).isEqualTo(Tau3Subset.Tier.HARD);

        assertThatThrownBy(() -> Tau3Subset.Tier.fromMeasurement(4, 3))
                .as("more solved rollouts than rollouts is not a measurement")
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Tau3Subset.Tier.fromMeasurement(1, 0))
                .as("a measurement with no rollouts measured nothing")
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void everyRowComesFromTheSameMeasurement() {
        Tau3Subset.TieringProvenance first = Tau3Subset.tasks().get(0).provenance();
        for (Tau3Subset.SubsetTask t : Tau3Subset.tasks()) {
            Tau3Subset.TieringProvenance p = t.provenance();
            assertThat(p.referenceModel())
                    .as("every row must name the same reference model: %s", t.taskId())
                    .isEqualTo(first.referenceModel());
            assertThat(p.rolloutRunId())
                    .as("every row must name the same rollout draw: %s", t.taskId())
                    .isEqualTo(first.rolloutRunId());
            assertThat(p.measuredAt())
                    .as("every row must carry the same measurement date: %s", t.taskId())
                    .isEqualTo(first.measuredAt());
            assertThat(p.rollouts())
                    .as("every row must come from the same rollout count: %s", t.taskId())
                    .isEqualTo(first.rollouts());
        }
    }

    @Test
    void theJustificationIsRenderedFromTheProvenance() {
        for (Tau3Subset.SubsetTask t : Tau3Subset.tasks()) {
            Tau3Subset.TieringProvenance p = t.provenance();
            String line = t.justification();
            assertThat(line)
                    .as("the rendered line must name the reference model: %s", t.taskId())
                    .contains(p.referenceModel());
            assertThat(line)
                    .as("the rendered line must carry the measured outcome: %s", t.taskId())
                    .contains(p.rolloutsSolved() + "/" + p.rollouts());
            // ★ AND THE VERDICT MUST MATCH THE OUTCOME ★ a rendered line that
            // calls a one-of-three row "reliably passes" is exactly the
            // mistake this round removes: the sentence telling the reader
            // something the measurement does not support.
            int solved = p.rolloutsSolved();
            int total = p.rollouts();
            if (solved == total) {
                assertThat(line)
                        .as("a fully solved row must read as reliable: %s", t.taskId())
                        .contains("reliably passes");
            } else if (solved == 0) {
                assertThat(line)
                        .as("an unsolved row must read as not solved: %s", t.taskId())
                        .contains("not solved");
            } else {
                assertThat(line)
                        .as("a partly solved row must read as intermittent: %s", t.taskId())
                        .contains("passes intermittently");
            }
            int verdicts = 0;
            for (String verdict : new String[] {"reliably passes", "passes intermittently",
                    "not solved"}) {
                if (line.contains(verdict)) {
                    verdicts++;
                }
            }
            assertThat(verdicts)
                    .as("the rendered line must carry exactly ONE verdict: %s", t.taskId())
                    .isEqualTo(1);
        }
    }

    // ------------------------------------------------------------------
    // the honest state of the CURRENT tiering
    // ------------------------------------------------------------------

    @Test
    void theCurrentTieringIsUnattestedAndSaysWhy() {
        Tau3Subset.TieringStatus status = Tau3Subset.tieringStatus(Instant.now());

        assertThat(status.state())
                .as("★ THE UPSTREAM MEASUREMENT WAS NEVER IDENTIFIED ★ its outcomes were "
                        + "written in prose and no run id and no date survive anywhere, so "
                        + "the tiering cannot be compared against a re-measurement. A "
                        + "re-tiering that DOES record the identity must change this test")
                .isEqualTo(Tau3Subset.TieringStatus.State.UNATTESTED);
        assertThat(status.reason())
                .as("the reason has to say WHY, in words a reader can act on")
                .contains("never recorded");
    }

    @Test
    void theTwoSlotsThatIdentifyTheMeasurementAreEmpty() {
        assertThat(Tau3Subset.ROLLOUT_RUN_ID)
                .as("★ THE ROLL-OUT DRAW WAS NEVER RECORDED ★ the slot stays empty rather "
                        + "than holding a made-up id, which would be indistinguishable from "
                        + "a real one once it is in the file")
                .isNull();
        assertThat(Tau3Subset.MEASURED_AT)
                .as("★ THE MEASUREMENT WAS NEVER DATED ★ a timestamp here would be the one "
                        + "slot that is easy to invent and useless to compare")
                .isNull();
        assertThat(Tau3Subset.REFERENCE_MODEL)
                .as("★ THE REFERENCE MODEL IS KNOWN ★ it is the one provenance slot the "
                        + "upstream did record")
                .isEqualTo("anthropic:claude-opus-4-8");
        assertThat(Tau3Subset.ROLLOUTS_PER_TASK)
                .as("the rollout count per task")
                .isEqualTo(3);
    }

    // ------------------------------------------------------------------
    // the status is computed, not claimed
    // ------------------------------------------------------------------

    @Test
    void anAttestedMeasurementIsFreshAndThenStale() {
        Instant now = Instant.parse("2026-12-07T00:00:00Z");

        Tau3Subset.TieringProvenance recent = new Tau3Subset.TieringProvenance(
                "anthropic:claude-opus-4-8",
                "tau3-tiering-2026-12-01",
                now.minus(Duration.ofDays(30)),
                3,
                2);
        Tau3Subset.TieringProvenance aged = new Tau3Subset.TieringProvenance(
                "anthropic:claude-opus-4-8",
                "tau3-tiering-2025-01-01",
                now.minus(Tau3Subset.REFRESH_CADENCE).minus(Duration.ofDays(1)),
                3,
                2);

        assertThat(recent.isAttested())
                .as("a measurement with BOTH a run id and a date is attested")
                .isTrue();
        assertThat(Tau3Subset.statusOf(recent, now).state())
                .isEqualTo(Tau3Subset.TieringStatus.State.ATTESTED);

        assertThat(aged.isAttested())
                .as("an OLD measurement is still attested — it is stale, not unidentified")
                .isTrue();
        assertThat(Tau3Subset.statusOf(aged, now).state())
                .as("★ THE CADENCE IS WHAT MAKES A TIERING EXPIRE ★ without it, an old "
                        + "tiering would keep reading as fresh")
                .isEqualTo(Tau3Subset.TieringStatus.State.STALE);
    }

    @Test
    void aMeasurementWithoutADateIsUnattestedAndNeverJustStale() {
        Instant now = Instant.parse("2026-12-07T00:00:00Z");
        Tau3Subset.TieringProvenance half = new Tau3Subset.TieringProvenance(
                "anthropic:claude-opus-4-8", "tau3-tiering-2026-12-01", null, 3, 2);

        assertThat(half.isAttested())
                .as("a run id without a date does not identify the measurement")
                .isFalse();
        assertThat(Tau3Subset.statusOf(half, now).state())
                .as("★ UNATTESTED IS STRONGER THAN STALE ★ an unidentified measurement is "
                        + "not merely old, it cannot be compared at all")
                .isEqualTo(Tau3Subset.TieringStatus.State.UNATTESTED);
        assertThat(half.ageAt(now))
                .as("an undated measurement has no age")
                .isNull();
    }

    @Test
    void theProvenanceRejectsAnImpossibleOutcome() {
        assertThatThrownBy(() -> new Tau3Subset.TieringProvenance(
                "anthropic:claude-opus-4-8", "run", Instant.now(), 3, 4))
                .as("more solved rollouts than rollouts is not a measurement")
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Tau3Subset.TieringProvenance(
                "  ", "run", Instant.now(), 3, 1))
                .as("a blank reference model identifies nobody")
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ------------------------------------------------------------------
    // the reader surface
    // ------------------------------------------------------------------

    @Test
    void theReaderSurfaceShowsTheStatusAndEveryRowsProvenance() {
        String text = runList("tau3", false);
        assertThat(text)
                .as("★ A READER HAS TO BE ABLE TO ASK ★ the status is the whole point of "
                        + "carrying the provenance")
                .contains("unattested");
        assertThat(text)
                .contains(Tau3Subset.REFERENCE_MODEL);

        String json = runList("tau3", true);
        assertThat(json)
                .as("the machine-readable surface carries the same facts")
                .contains("\"status\":\"unattested\"")
                .contains("\"referenceModel\":\"" + Tau3Subset.REFERENCE_MODEL + "\"")
                .contains("\"rolloutRunId\":null")
                .contains("\"measuredAt\":null");
    }

    @Test
    void theWireNamesAreTheRecordsOwnComponentNames() {
        Set<String> wire = new TreeSet<>();
        String json = runList("tau3", true);
        for (String key : new String[] {"taskId", "tier", "referenceModel", "rolloutRunId",
                "measuredAt", "rollouts", "rolloutsSolved"}) {
            assertThat(json)
                    .as("the wire must carry the field %s", key)
                    .contains("\"" + key + "\":");
            wire.add(key);
        }
        assertThat(wire)
                .as("★ ONE VOCABULARY ★ the wire names and the record components are one "
                        + "fact written twice")
                .containsExactlyInAnyOrder(
                        "taskId", "tier", "referenceModel", "rolloutRunId",
                        "measuredAt", "rollouts", "rolloutsSolved");
    }

    /**
     * ★ R420k: THIS SURFACE MUST NOT DEPEND ON THE PLATFORM'S CHARSET ★
     *
     * <p>The JVM writes stdout in the PLATFORM's native charset —
     * {@code stdout.encoding}, which is <b>not</b> {@code file.encoding} (on
     * this Windows host: {@code stdout.encoding=GBK} while
     * {@code file.encoding=UTF-8}, and {@code -Dfile.encoding=UTF-8} does not
     * change stdout at all). ⇒ one decorative em dash in the status line was
     * written as GBK bytes and arrived in a UTF-8 consumer (a pipe, a log, a
     * CI step) as <b>two replacement characters</b>.</p>
     *
     * <p>★ WHY THE SCOPE IS EXACTLY THIS SURFACE ★ the CLI's other surfaces
     * do print localized text (the capability category names are Chinese), and
     * that is content — it belongs to the platform's charset. This surface
     * carries ids, tiers, model names and counts: <b>nothing localized</b> ⇒
     * every character in it can be ASCII, and must be. The gate therefore
     * pins "this surface is ASCII", not "the CLI is ASCII" — which would be
     * a rule the CLI does not follow and should not be made to.</p>
     */
    @Test
    void theReaderSurfaceIsPureAscii() {
        String text = runList("tau3", false);
        assertThat(firstNonAscii(text))
                .as("★ THE TEXT SURFACE IS ASCII ★ it carries ids and counts only; a "
                        + "non-ASCII character is written in the platform's charset and read "
                        + "as a replacement character by a UTF-8 consumer")
                .isEqualTo(-1);

        String json = runList("tau3", true);
        assertThat(firstNonAscii(json))
                .as("★ THE MACHINE SURFACE IS ASCII ★ JSON is decoded as UTF-8 by "
                        + "definition, so a non-ASCII character here is a defect in the "
                        + "wire, not a rendering detail")
                .isEqualTo(-1);
    }

    /** Index of the first character outside US-ASCII, or -1 when there is none. */
    private static int firstNonAscii(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) > 127) {
                return i;
            }
        }
        return -1;
    }

    /** Run {@code list <target>} and return what it printed. */
    private static String runList(String target, boolean json) {
        Cli.Parsed args = new Cli.Parsed();
        args.listTarget = target;
        args.json = json;
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (PrintStream out = new PrintStream(buffer, true, StandardCharsets.UTF_8)) {
            int code = Cli.cmdList(args, out);
            assertThat(code).as("listing %s must succeed", target).isEqualTo(0);
        }
        return buffer.toString(StandardCharsets.UTF_8);
    }
}
