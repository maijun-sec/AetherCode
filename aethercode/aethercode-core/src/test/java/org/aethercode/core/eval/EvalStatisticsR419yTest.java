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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.data.Offset.offset;

/**
 * R419y: the uncertainty of an eval score.
 *
 * <p>★ WHY THIS TEST IS ABOUT NUMBERS ★ the formulas were in the
 * repository for a long time (in the evals module, where nothing
 * called them) and no report ever carried a number computed with
 * them. A formula nobody can check is a formula nobody can trust, so
 * the values are pinned here against hand-computed numbers — and
 * against the table the blog published for the MDE.
 */
class EvalStatisticsR419yTest {

    @Test
    void theWilsonIntervalIsTheKnownOne() {
        // 72/90 ≈ 0.80 — a mid-range proportion with a decent sample.
        double[] ci = EvalStatistics.wilsonCi(72, 90);
        assertThat(ci[0]).isCloseTo(0.706, offset(0.001));
        assertThat(ci[1]).isCloseTo(0.870, offset(0.002));
        assertThat(ci[0]).isLessThan(0.80);
        assertThat(ci[1]).isGreaterThan(0.80);
    }

    @Test
    void anEmptySampleHasNoIntervalRatherThanAPoint() {
        double[] ci = EvalStatistics.wilsonCi(0, 0);
        assertThat(ci[0]).isEqualTo(0.0);
        assertThat(ci[1]).isEqualTo(0.0);
        assertThat(EvalStatistics.formatCi(0, 0)).isEqualTo("N/A (no trials)");
    }

    @Test
    void theIntervalNarrowsAsTheSampleGrows() {
        double[] small = EvalStatistics.wilsonCi(9, 10);
        double[] large = EvalStatistics.wilsonCi(900, 1000);
        assertThat(large[1] - large[0]).isLessThan(small[1] - small[0]);
    }

    @Test
    void theMinimumDetectableEffectMatchesThePublishedTable() {
        // The blog's table: MDE = 1.96·√(0.5/n).
        assertThat(EvalStatistics.minDetectableEffect(3)).isCloseTo(0.800, offset(0.001));
        assertThat(EvalStatistics.minDetectableEffect(9)).isCloseTo(0.462, offset(0.001));
        assertThat(EvalStatistics.minDetectableEffect(30)).isCloseTo(0.253, offset(0.001));
        assertThat(EvalStatistics.minDetectableEffect(90)).isCloseTo(0.146, offset(0.001));
        assertThat(EvalStatistics.minDetectableEffect(164)).isCloseTo(0.108, offset(0.001));
        assertThat(EvalStatistics.minDetectableEffect(311)).isCloseTo(0.079, offset(0.001));
        assertThat(EvalStatistics.minDetectableEffect(500)).isCloseTo(0.062, offset(0.001));
    }

    @Test
    void aDifferenceBelowTheMinimumDetectableEffectIsNotReadable() {
        double mde = EvalStatistics.minDetectableEffect(30); // 25.3pp
        assertThat(EvalStatistics.isReadable(0.06, mde)).isFalse();
        assertThat(EvalStatistics.isReadable(-0.06, mde)).isFalse();
        assertThat(EvalStatistics.isReadable(0.30, mde)).isTrue();
        assertThat(EvalStatistics.isReadable(-0.30, mde)).isTrue();
    }

    @Test
    void theVerdictIsSaidInWords() {
        double mde = EvalStatistics.minDetectableEffect(30);
        assertThat(EvalStatistics.describeDelta(0.06, mde))
                .contains("读不出")
                .contains("MDE=25.3pp");
        assertThat(EvalStatistics.describeDelta(0.30, mde))
                .contains("可读出");
    }
}
