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
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * R469 (B21 follow-up): the memory side's fidelity gauge.
 *
 * <p>★ WHAT IS PINNED ★ three things, in this order:
 * <ol>
 *   <li>★ IT DISCRIMINATES ★ a gauge that always reads low teaches nobody
 *       anything. The four shapes of summary must come out in a strict
 *       order: a faithful one above a good-but-lossy one, that above a
 *       generic one, that above the tag-only fallback.</li>
 *   <li>★ IT DOES NOT PAY FOR A TIMESTAMP ★ the compression prompt asks
 *       the model to preserve a timestamp prefix, so a summary that kept
 *       nothing but a date would otherwise score above zero.</li>
 *   <li>★ IT KNOWS WHEN IT DID NOT MEASURE ★ a block whose entries say
 *       the same thing has no identity tokens to lose, and that is not a
 *       score of zero.</li>
 * </ol>
 *
 * <p>★ WHY THE EXPECTED NUMBERS ARE LITERALS ★ they were produced by an
 * independent implementation of the same algorithm (a Python mirror), not
 * by the code under test — a test that computes its expectation with the
 * code under test asserts nothing.
 */
class MemoryCompressionFidelityR469Test {

    private static final List<String> BLOCK = List.of(
            "[s0 2026-12-08T10:00:00Z] lifted the MemoryWiring store construction one level up, "
                    + "so both engines share one instance",
            "[s1 2026-12-08T11:00:00Z] added three reverse checks to check-gate-shape-claims",
            "[s2 2026-12-08T12:00:00Z] fixed the stdio path in DaemonRunner, which never "
                    + "installed the resolver",
            "[s3 2026-12-09T09:00:00Z] changed the key count of snapshot() from 48 to 35 and "
                    + "deleted three aliases nobody read",
            "[s4 2026-12-09T10:00:00Z] added the fidelity computation to ProjectMemoryStore",
            "[s5 2026-12-09T11:00:00Z] gave MemoryCompressionReporter an event-shaped signature");

    private static final String FAITHFUL =
            "[summary 2026-12-09T12:00:00Z] lifted the MemoryWiring store construction one "
            + "level up, so both engines share one instance; added three reverse checks to "
            + "check-gate-shape-claims; fixed the stdio path in DaemonRunner, which never "
            + "installed the resolver; changed the key count of snapshot() from 48 to 35 and "
            + "deleted three aliases nobody read; added the fidelity computation to "
            + "ProjectMemoryStore; gave MemoryCompressionReporter an event-shaped signature.";

    private static final String LOSSY =
            "[summary 2026-12-09T12:00:00Z] this round did six things: lifted the memory "
            + "store construction one level up, added reverse checks to the gate, fixed a "
            + "daemon path's wiring, changed the snapshot's key count, added the fidelity "
            + "computation to the memory store, and gave the reporting interface a new "
            + "signature.";

    private static final String GENERIC =
            "[summary 2026-12-09T12:00:00Z] this round fixed some problems and made some "
            + "improvements.";

    private static final String TAG_ONLY =
            "[summary 2026-12-09T12:00:00Z] [compressed: 6 older session-change entries]";

    // ------------------------------------------------------------------
    // ① it discriminates
    // ------------------------------------------------------------------

    @Test
    void aFaithfulSummaryKeepsAlmostEverything() {
        MemoryCompressionFidelity.Probe p =
                MemoryCompressionFidelity.measure(BLOCK, FAITHFUL);

        assertThat(p.measured()).isTrue();
        assertThat(p.rareTokens()).isEqualTo(45);
        assertThat(p.retainedTokens()).isEqualTo(45);
        assertThat(p.score()).isEqualTo(1.0, org.assertj.core.data.Offset.offset(1e-9));
    }

    @Test
    void aLossySummaryScoresBelowAFaithfulOneAndAboveAGenericOne() {
        double faithful = MemoryCompressionFidelity.score(BLOCK, FAITHFUL);
        double lossy = MemoryCompressionFidelity.score(BLOCK, LOSSY);
        double generic = MemoryCompressionFidelity.score(BLOCK, GENERIC);
        double tagOnly = MemoryCompressionFidelity.score(BLOCK, TAG_ONLY);

        assertThat(lossy).isEqualTo(19.0 / 45.0,
                org.assertj.core.data.Offset.offset(1e-9));
        assertThat(generic).isEqualTo(2.0 / 45.0,
                org.assertj.core.data.Offset.offset(1e-9));

        // ★ THE ORDER IS THE POINT ★ a gauge that cannot tell these four
        // apart is a number nobody can act on.
        assertThat(faithful).isGreaterThan(lossy);
        assertThat(lossy).isGreaterThan(generic);
        assertThat(generic).isGreaterThan(tagOnly);
        assertThat(tagOnly).isEqualTo(0.0);
    }

    @Test
    void theTagOnlyFallbackKeepsNothingAtAll() {
        // ★ THE FALLBACK IS THE CASE THAT MATTERS ★ a summary that is
        // only a marker line has lost every word of the block, and the
        // gauge must say so with a zero rather than a small number.
        MemoryCompressionFidelity.Probe p =
                MemoryCompressionFidelity.measure(BLOCK, TAG_ONLY);

        assertThat(p.measured()).isTrue();
        assertThat(p.rareTokens()).isEqualTo(45);
        assertThat(p.retainedTokens()).isEqualTo(0);
        assertThat(p.score()).isEqualTo(0.0);
    }

    @Test
    void theMeasurementIsDeterministicAndCallsNoModel() {
        // ★ THE WHOLE POINT OF THIS GAUGE ★ it is pure arithmetic over
        // the block and the summary, so it runs on EVERY compression and
        // answers "this round" — the transcript side's model probe cannot.
        for (int i = 0; i < 5; i++) {
            assertThat(MemoryCompressionFidelity.score(BLOCK, FAITHFUL))
                    .isEqualTo(1.0, org.assertj.core.data.Offset.offset(1e-9));
        }
    }

    // ------------------------------------------------------------------
    // ② the timestamp is metadata, not content
    // ------------------------------------------------------------------

    @Test
    void aSummaryThatKeptOnlyATimestampIsNotCreditedForIt() {
        // ★ WHY THE PREFIX IS STRIPPED ★ the compression prompt asks the
        // model to PRESERVE a timestamp prefix. So a summary that kept
        // the date and nothing else would otherwise score above zero and
        // the gauge would reward the one thing that carries no content.
        String onlyTheTimestamp = "[summary 2026-12-08T10:00:00Z]";

        MemoryCompressionFidelity.Probe p =
                MemoryCompressionFidelity.measure(BLOCK, onlyTheTimestamp);

        assertThat(p.retainedTokens()).isEqualTo(0);
        assertThat(p.score()).isEqualTo(0.0);
    }

    @Test
    void aPreservedBareTimestampIsNotCreditedForItEither() {
        // ★ THE PROMPT'S OWN EXAMPLE ★ the compression prompt tells the
        // model to preserve a timestamp prefix such as
        // "[2026-09-17T10:00:00Z]" - a BARE timestamp, with no session
        // id. So the bare shape has to be stripped too, or the one token
        // the prompt asks for would be the one thing the gauge pays for.
        String onlyABareTimestamp = "[2026-12-08T10:00:00Z]";

        MemoryCompressionFidelity.Probe p =
                MemoryCompressionFidelity.measure(BLOCK, onlyABareTimestamp);

        assertThat(p.retainedTokens()).isEqualTo(0);
        assertThat(p.score()).isEqualTo(0.0);
    }

    @Test
    void theTimestampPrefixIsStrippedButTheTagOnlyLineIsNot() {
        // ★ THE TAG-ONLY LINE IS CONTENT ★ it is what the file holds when
        // the model was never reached, and the gauge must SEE that it
        // keeps nothing — so its bracket is not a timestamp and must not
        // be stripped.
        assertThat(MemoryCompressionFidelity.stripTimestampPrefix(
                "[s0 2026-12-08T10:00:00Z] the body"))
                .isEqualTo("the body");
        assertThat(MemoryCompressionFidelity.stripTimestampPrefix(
                "[compressed: 6 older session-change entries]"))
                .isEqualTo("[compressed: 6 older session-change entries]");
    }

    // ------------------------------------------------------------------
    // ③ what counts as an identity token
    // ------------------------------------------------------------------

    @Test
    void anIdentifierIsOneTokenNotFour() {
        // ★ WHY THE TOKENIZER IS NOT THE TRANSCRIPT PROBE'S ★ there, a
        // hyphen splits the identifier and the question is "did the
        // reconstruction contain these words". Here the question is "did
        // the identifier SURVIVE", so it is one piece of information.
        List<String> entries = List.of(
                "[s0 2026-12-04T10:00:00Z] check-gate-shape-claims",
                "[s1 2026-12-04T10:01:00Z] something else entirely");

        MemoryCompressionFidelity.Probe p =
                MemoryCompressionFidelity.measure(entries, "check-gate-shape-claims");

        // two identity tokens: "check-gate-shape-claims" and "something"
        // ("else", "entirely", "the" are the other ones)
        assertThat(p.rareTokens()).isEqualTo(4);
        assertThat(p.retainedTokens()).isEqualTo(1);
        assertThat(p.score()).isEqualTo(0.25, org.assertj.core.data.Offset.offset(1e-9));
    }

    @Test
    void aTokenEveryEntrySharesIsNotAnIdentityToken() {
        // ★ SHARED TOKENS CARRY NO INFORMATION ★ "changed the file" in
        // every entry says nothing about WHICH entry said what, so it is
        // excluded from the denominator.
        List<String> entries = List.of(
                "[s0 2026-12-04T10:00:00Z] changed the file",
                "[s1 2026-12-04T10:01:00Z] changed the file");

        MemoryCompressionFidelity.Probe p =
                MemoryCompressionFidelity.measure(entries, "changed the file");

        assertThat(p.rareTokens()).isEqualTo(0);
        assertThat(p.measured()).isFalse();
    }

    @Test
    void aBlockWithNothingToLoseIsNotMeasuredRatherThanScoredZero() {
        // ★ "NOT MEASURED" IS NOT "ZERO" ★ reporting a harmless
        // compression as a lossy one would make the gauge lie.
        List<String> identical = List.of(
                "[s0 2026-12-04T10:00:00Z] same",
                "[s1 2026-12-04T10:01:00Z] same");

        MemoryCompressionFidelity.Probe p =
                MemoryCompressionFidelity.measure(identical, "same");

        assertThat(p.measured()).isFalse();
        assertThat(p.rareTokens()).isEqualTo(0);
        assertThat(p.score()).isEqualTo(0.0);
    }

    @Test
    void anEmptyBlockIsNotMeasured() {
        MemoryCompressionFidelity.Probe p =
                MemoryCompressionFidelity.measure(List.of(), "anything");

        assertThat(p.measured()).isFalse();
        assertThat(p.rareTokens()).isEqualTo(0);
    }

    // ------------------------------------------------------------------
    // the wiring: the PRODUCTION path reports the score
    // ------------------------------------------------------------------

    @Test
    void theStoreReportsTheMeasuredFidelity(@TempDir Path tmp) throws Exception {
        Path file = tmp.resolve(ProjectMemoryStore.FILENAME);
        StringBuilder sb = new StringBuilder();
        sb.append(ProjectMemoryStore.PROJECT_INFO_START).append('\n');
        sb.append("# project info\n");
        sb.append(ProjectMemoryStore.PROJECT_INFO_END).append('\n');
        sb.append('\n');
        sb.append(ProjectMemoryStore.SESSION_CHANGES_START).append('\n');
        sb.append("[s0 2026-12-04T10:00:00Z] wired the resolver into the stdio path\n");
        sb.append("[s1 2026-12-04T10:01:00Z] deleted three aliases nobody read\n");
        sb.append("[s2 2026-12-04T10:02:00Z] added the fidelity computation\n");
        sb.append(ProjectMemoryStore.SESSION_CHANGES_END).append('\n');
        Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);

        ProjectMemoryCompressor compressor = new ProjectMemoryCompressor(
                prompt -> Optional.of("wired the resolver, deleted three aliases, "
                        + "added the fidelity computation"));
        ProjectMemoryStore store =
                new ProjectMemoryStore(file, compressor, /* threshold */ 2, /* keepRecent */ 1);
        final List<MemoryCompressionReporter.Event> events = new java.util.ArrayList<>();
        store.setCompressionReporter(events::add);

        var outcome = store.compressNow(1, /* force */ true);

        assertThat(outcome.compressed()).isTrue();
        assertThat(events).hasSize(1);
        MemoryCompressionReporter.Event e = events.get(0);
        assertThat(e.usedModelSummary()).isTrue();
        assertThat(e.entriesCollapsed()).isEqualTo(2);
        assertThat(e.entriesAfter()).isEqualTo(2);
        assertThat(e.fidelityMeasured()).isTrue();
        assertThat(e.fidelityScore()).isGreaterThan(0.0);
    }

    @Test
    void theTagOnlyFallbackIsReportedAsMeasuredAndWorthNothing(@TempDir Path tmp) throws Exception {
        // ★ THE NEGATIVE PATH IS A REAL PATH ★ no chat client wired ⇒
        // the tag-only line ⇒ a measured score of ZERO (not "not
        // measured"), because the block really was emptied.
        Path file = tmp.resolve(ProjectMemoryStore.FILENAME);
        StringBuilder sb = new StringBuilder();
        sb.append(ProjectMemoryStore.PROJECT_INFO_START).append('\n');
        sb.append("# project info\n");
        sb.append(ProjectMemoryStore.PROJECT_INFO_END).append('\n');
        sb.append('\n');
        sb.append(ProjectMemoryStore.SESSION_CHANGES_START).append('\n');
        sb.append("[s0 2026-12-04T10:00:00Z] wired the resolver into the stdio path\n");
        sb.append("[s1 2026-12-04T10:01:00Z] deleted three aliases nobody read\n");
        sb.append(ProjectMemoryStore.SESSION_CHANGES_END).append('\n');
        Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);

        ProjectMemoryCompressor compressor = new ProjectMemoryCompressor(
                ProjectMemoryCompressor.NOOP);
        ProjectMemoryStore store =
                new ProjectMemoryStore(file, compressor, /* threshold */ 1, /* keepRecent */ 1);
        final List<MemoryCompressionReporter.Event> events = new java.util.ArrayList<>();
        store.setCompressionReporter(events::add);

        store.compressNow(1, /* force */ true);

        assertThat(events).hasSize(1);
        MemoryCompressionReporter.Event e = events.get(0);
        assertThat(e.usedModelSummary()).isFalse();
        assertThat(e.fidelityMeasured()).isTrue();
        assertThat(e.fidelityScore()).isEqualTo(0.0);
    }
}
