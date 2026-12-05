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

package org.aethercode.core.compact;

import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R419q (B6): the compression FIDELITY PROBE.
 *
 * <p>★ THE GAP THIS FILLS ★ every counter around compression
 * measured HOW MUCH was compressed; none measured WHETHER THE RIGHT
 * THING SURVIVED. A summary that read beautifully and dropped the
 * one constraint the next turn needed looked exactly like a good one.
 *
 * <p>★ THE SHAPE ★ mask turns of the original history, let a frozen
 * reconstructor restore them FROM THE SUMMARY ALONE, score the
 * overlap. SumOne (arXiv:2611.06445) uses that signal as a training
 * reward; here it is a measurement.
 *
 * <p>★ WHY THESE ASSERTIONS ★ the probe is only a gauge if it is
 * reproducible and if it cannot be gamed by the reconstructor: the
 * same seed must hide the same turns, the hidden text must not be in
 * the prompt, and padding must not raise the score.
 */
class CompactionFidelityProbeR419qTest {

    private static Message user(String t) { return Message.userText(t); }
    private static Message asst(String t) { return Message.assistantText(t); }

    @Test
    void maskingIsReproducible() {
        List<Message> msgs = List.of(user("one"), asst("two"), user("three"), asst("four"));
        var a = CompactionFidelityProbe.mask(msgs, 2, 42L);
        var b = CompactionFidelityProbe.mask(msgs, 2, 42L);
        assertEquals(a.indexes(), b.indexes(),
                "the same seed must hide the same turns — otherwise two probes of one "
                + "compaction are not comparable");
        assertEquals(a.groundTruth(), b.groundTruth());
    }

    @Test
    void differentSeedsHideDifferentTurns() {
        // Not "seed 1 ≠ seed 999" — two seeds CAN collide (the sample
        // space is small). The property that matters is that the seed
        // can MOVE the sample at all.
        List<Message> msgs = List.of(user("one"), asst("two"), user("three"), asst("four"),
                user("five"), asst("six"), user("seven"), asst("eight"));
        java.util.Set<List<Integer>> samples = new java.util.HashSet<>();
        for (long seed = 1; seed <= 8; seed++) {
            samples.add(CompactionFidelityProbe.mask(msgs, 2, seed).indexes());
        }
        assertTrue(samples.size() > 1,
                "the seed must be able to move the sample — otherwise the probe always "
                + "measures the same two turns");
    }

    @Test
    void maskingNeverHidesMoreTurnsThanExist() {
        var m = CompactionFidelityProbe.mask(List.of(user("only")), 5, 1L);
        assertEquals(1, m.blocks());
        assertEquals(1, m.indexes().size());
    }

    @Test
    void thePromptCarriesTheSummaryAndNothingElse() {
        // ★ THE ANTI-CHEAT ★ the reconstructor may only use the
        // summary. If the visible turns were in the prompt, the
        // probe would measure "can the model copy from its
        // neighbours" instead of "did the summary keep it".
        var msgs = List.of(user("hidden-turn-text"), asst("other-turn-text"));
        var masked = CompactionFidelityProbe.mask(msgs, 1, 3L);
        String prompt = CompactionFidelityProbe.buildPrompt("the summary text", masked);
        assertTrue(prompt.contains("the summary text"));
        assertFalse(prompt.contains("hidden-turn-text"),
                "the hidden turn must not be in the prompt");
        assertFalse(prompt.contains("other-turn-text"),
                "the visible turns must not be in the prompt either");
        assertTrue(prompt.contains("[BLOCK"), "the prompt names the blocks to restore");
    }

    @Test
    void aPerfectReconstructionScoresOne() {
        var probe = new CompactionFidelityProbe();
        var res = probe.probe("summary",
                List.of(user("alpha beta"), asst("gamma delta")),
                2, 1L, prompt -> "alpha beta\ngamma delta");
        assertTrue(res.ran());
        assertEquals(1.0, res.score(), 1e-9);
        assertEquals(1.0, res.precision(), 1e-9);
        assertEquals(1.0, res.recall(), 1e-9);
        assertEquals(0.0, res.lengthPenalty(), 1e-9);
        assertEquals(2, res.maskedBlocks());
    }

    @Test
    void anUnknownReconstructionScoresZero() {
        // the honest failure mode: the summary did not carry the
        // information, so the reconstructor says UNKNOWN.
        var probe = new CompactionFidelityProbe();
        var res = probe.probe("summary",
                List.of(user("alpha beta"), asst("gamma delta")),
                2, 1L, prompt -> "UNKNOWN");
        assertTrue(res.ran());
        assertEquals(0.0, res.score(), 1e-9);
        assertEquals(0.0, res.recall(), 1e-9);
    }

    @Test
    void paddingIsPenalised() {
        double honest = CompactionFidelityProbe.score("alpha beta", "alpha beta");
        double padded = CompactionFidelityProbe.score(
                "alpha beta gamma delta epsilon zeta eta theta", "alpha beta");
        assertEquals(1.0, honest, 1e-9);
        assertTrue(padded < honest,
                "a reconstruction longer than the truth must pay for it (" + padded + ")");
        assertTrue(padded > 0, "padding must not zero out the overlap either");
    }

    @Test
    void theMarkerLinesAreStrippedBeforeScoring() {
        // "[BLOCK 1]" is scaffolding, not content — it must not count
        // against the precision.
        assertEquals(1.0,
                CompactionFidelityProbe.score("[BLOCK 1] alpha beta", "alpha beta"), 1e-9);
    }

    @Test
    void aProbeThatCannotRunSaysWhyInsteadOfGuessing() {
        var probe = new CompactionFidelityProbe();
        var noReconstructor = probe.probe("summary", List.of(user("x")), null);
        assertFalse(noReconstructor.ran());
        assertTrue(noReconstructor.error().contains("reconstructor"));

        var noHistory = probe.probe("summary", List.of(), p -> "x");
        assertFalse(noHistory.ran());
        assertTrue(noHistory.error().contains("history"));

        var oneTurnIsEnough = probe.probe("summary", List.of(user("x")), 0, 1L, p -> "x");
        assertTrue(oneTurnIsEnough.ran(), "one turn is enough to hide");
    }

    @Test
    void aFailingReconstructorIsNotAFailingProbe() {
        var res = new CompactionFidelityProbe().probe("summary",
                List.of(user("x")), 1, 1L, prompt -> {
                    throw new IllegalStateException("provider down");
                });
        assertFalse(res.ran());
        assertTrue(res.error().contains("reconstructor failed"));
    }

    @Test
    void theCjkTokenizerSplitsPerCharacter() {
        assertEquals(List.of("中", "文"), CompactionFidelityProbe.tokenize("中文"));
        assertEquals(List.of("hello", "world"), CompactionFidelityProbe.tokenize("hello world"));
    }

    @Test
    void theChatClientReconstructorReadsTheTextDeltas() {
        ChatClient fake = new ChatClient() {
            @Override
            public java.util.stream.Stream<StreamEvent> stream(
                    List<Message> messages, String systemPrompt, List<Tool> tools) {
                return java.util.stream.Stream.of(
                        new StreamEvent.TextDelta("hello "),
                        new StreamEvent.TextDelta("world"),
                        new StreamEvent.RunEnd("stop",
                                List.of(new ContentBlock.TextBlock("hello world"))));
            }
            @Override public String modelId() { return "fake"; }
        };
        String out = CompactionFidelityProbe.chatClientReconstructor(fake).reconstruct("p");
        assertEquals("hello world", out);
    }

    @Test
    void theResultCarriesTheNumbersOnTheWire() {
        var res = new CompactionFidelityProbe().probe("summary",
                List.of(user("alpha"), asst("beta")), 2, 5L, p -> "alpha beta");
        Map<String, Object> m = res.toMap();
        assertEquals(Boolean.TRUE, m.get("ran"));
        assertEquals(2, m.get("maskedBlocks"));
        assertTrue(m.containsKey("score"));
        assertTrue(m.containsKey("precision"));
        assertTrue(m.containsKey("recall"));
        assertTrue(m.containsKey("lengthPenalty"));
        assertTrue(m.containsKey("error"));
    }
}
