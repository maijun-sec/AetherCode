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

package org.aethercode.compact;

import org.aethercode.core.compact.Compactor;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.message.Role;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R419m (A4): the compaction chain adopts the engine's band, and
 * the inner summariser's floor stops being a second band.
 */
class SlidingWindowCompactorR419mTest {

    /** an inner summariser that records both paths. */
    private static class Inner implements Compactor {
        int compactCalls = 0;
        int summarizeNowCalls = 0;
        boolean compactReturnsNull = false;

        @Override public boolean shouldCompact(List<Message> m) { return true; }
        @Override public List<Message> compact(List<Message> m) {
            compactCalls++;
            if (compactReturnsNull) return null;
            return summary();
        }
        @Override public List<Message> summarizeNow(List<Message> m) {
            summarizeNowCalls++;
            return summary();
        }
        private List<Message> summary() {
            return List.of(new Message(
                    "inner-summary", Role.ASSISTANT,
                    List.of(new ContentBlock.TextBlock("inner summary")),
                    null, java.util.Map.of("kind", "summary-stub")));
        }
    }

    private static List<Message> transcript(int messages, int charsEach) {
        List<Message> out = new java.util.ArrayList<>();
        String body = "y".repeat(charsEach);
        for (int i = 0; i < messages; i++) {
            out.add(new Message("m" + i, Role.USER,
                    List.of(new ContentBlock.TextBlock(body)), null, java.util.Map.of()));
        }
        return out;
    }

    @Test
    void theDefaultBandIsContextMinusBuffer() {
        SlidingWindowCompactor sw = new SlidingWindowCompactor(new Inner(), 200_000, 32_000, 2);
        assertEquals(168_000, sw.triggerTokens());
    }

    @Test
    void useTriggerTokensMovesTheBand() {
        // ★ the engine hands the chain the config's band; before
        // this the chain kept ctx - buffer (168K) and vetoed the
        // gate's 80K.
        Inner inner = new Inner();
        SlidingWindowCompactor sw = new SlidingWindowCompactor(inner, 200_000, 32_000, 2);
        List<Message> t = transcript(20, 20_000);   // 100k tokens
        assertFalse(sw.shouldCompact(t), "100k tokens is below the 168k default band");
        sw.useTriggerTokens(80_000);
        assertEquals(80_000, sw.triggerTokens());
        assertTrue(sw.shouldCompact(t), "100k tokens is above the 80k band");
    }

    @Test
    void aNonPositiveBandIsIgnored() {
        SlidingWindowCompactor sw = new SlidingWindowCompactor(new Inner(), 200_000, 32_000, 2);
        sw.useTriggerTokens(0);
        assertEquals(168_000, sw.triggerTokens(), "a zero band must not disarm the chain");
        sw.useTriggerTokens(-5);
        assertEquals(168_000, sw.triggerTokens());
    }

    @Test
    void summarizeNowIgnoresTheBand() {
        Inner inner = new Inner();
        SlidingWindowCompactor sw = new SlidingWindowCompactor(inner, 200_000, 32_000, 2);
        List<Message> t = transcript(20, 100);   // ~500 tokens, far below any band
        assertNull(sw.compact(t), "the gated path stays gated");
        List<Message> out = sw.summarizeNow(t);
        assertNotNull(out, "the unconditional path must summarise anyway");
        assertEquals(1, inner.summarizeNowCalls);
    }

    @Test
    void compactFallsBackToTheInnerUnconditionalPath() {
        // ★ THE FLOOR IS NOT A BAND ★ the inner summariser's own
        // threshold (how much it will summarise in one go) must not
        // become a second context band.
        Inner inner = new Inner();
        inner.compactReturnsNull = true;
        SlidingWindowCompactor sw = new SlidingWindowCompactor(inner, 200_000, 32_000, 2);
        sw.useTriggerTokens(80_000);
        List<Message> t = transcript(20, 20_000);   // 100k tokens
        List<Message> out = sw.compact(t);
        assertNotNull(out, "the chain must not give up because the inner refused");
        assertEquals(1, inner.compactCalls);
        assertEquals(1, inner.summarizeNowCalls);
        assertEquals(inner.summary().size() + 2, out.size(),
                "the summary replaces the head, the tail survives verbatim");
    }
}
