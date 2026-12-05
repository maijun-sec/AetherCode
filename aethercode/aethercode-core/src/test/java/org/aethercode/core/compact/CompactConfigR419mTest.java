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

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R419m (A4): the compaction trigger band has ONE owner.
 *
 * <p>Before this round the band was computed in three places with
 * three answers — the pre-flight gate said 40% of the window, the
 * compactor chain said {@code ctx - buffer} (92%), and the tier
 * default said {@code ctx - buffer} as well. The gate ANDed with
 * the chain, so the effective trigger was the LARGEST of the
 * three: 168K on a 200K window, while the config claimed 184K and
 * the gate claimed 80K.
 *
 * <p>These tests pin the new shape: {@link
 * CompactConfig#triggerFor(int)} is the only place the default is
 * written down, and {@link CompactConfig#forContextWindow(int)}
 * derives from it.
 */
class CompactConfigR419mTest {

    @Test
    void theTierDefaultIsFortyPercentOfTheWindow() {
        assertEquals(0.4, CompactConfig.DEFAULT_TRIGGER_FRACTION);
        assertEquals(80_000, CompactConfig.forContextWindow(200_000).compactAt());
        assertEquals(51_200, CompactConfig.forContextWindow(128_000).compactAt());
        assertEquals(25_600, CompactConfig.forContextWindow(64_000).compactAt());
    }

    @Test
    void theBandHasExactlyOneOwner() {
        // ★ The whole point of the round: the tier default and the
        // standalone rule can never drift apart, because the tier
        // default IS the rule.
        for (int ctx : new int[]{1_000, 64_000, 128_000, 200_000, 1_000_000}) {
            assertEquals(CompactConfig.triggerFor(ctx),
                    CompactConfig.forContextWindow(ctx).compactAt(),
                    "the tier default must be the trigger band for ctx=" + ctx);
        }
    }

    @Test
    void theBandAlwaysSitsInsideTheWindow() {
        for (int ctx : new int[]{1, 2, 10, 200, 80_000, 200_000, 10_000_000}) {
            int band = CompactConfig.triggerFor(ctx);
            assertTrue(band >= 1, "the band must be positive for ctx=" + ctx);
            assertTrue(band <= ctx,
                    "the band must not exceed the window for ctx=" + ctx);
        }
    }

    @Test
    void triggerForRejectsANonPositiveWindow() {
        assertThrows(IllegalArgumentException.class,
                () -> CompactConfig.triggerFor(0));
        assertThrows(IllegalArgumentException.class,
                () -> CompactConfig.triggerFor(-1));
    }

    @Test
    void theDefaultConfigIsTheTwoHundredThousandBand() {
        assertEquals(200_000, CompactConfig.DEFAULT.contextWindow());
        assertEquals(80_000, CompactConfig.DEFAULT.compactAt());
    }

    @Test
    void theStrategyStillFollowsTheWindowSize() {
        // The band changed; the STRATEGY did not. A 64k model
        // still gets the 7-section summary.
        assertEquals(CompactConfig.Strategy.SUMMARY_7,
                CompactConfig.forContextWindow(64_000).strategy());
        assertEquals(CompactConfig.Strategy.SUMMARY_8,
                CompactConfig.forContextWindow(200_000).strategy());
    }
}
