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

import java.util.Locale;

/**
 * ★ R419y: THE UNCERTAINTY OF AN EVAL SCORE ★
 *
 * <p>Two numbers that belong to every eval report and were in
 * <b>neither</b>:
 *
 * <ul>
 *   <li><b>Wilson confidence interval</b> — the interval around a
 *       pass rate. A point estimate alone reads as a fact; "0.90" from
 *       9 runs and "0.90" from 900 runs are the same number and mean
 *       wildly different things.</li>
 *   <li><b>Minimum detectable effect (MDE)</b> — how big a
 *       difference this suite can even read. {@code MDE = z·√(2p(1−p)/n)}.
 *       A suite of 30 tasks has an MDE of ~25 percentage points: any
 *       change smaller than that is noise, and a report that shows the
 *       change without showing the MDE invites the reader to believe
 *       it.</li>
 * </ul>
 *
 * <p>★ WHY THEY ARE HERE ★ both formulas used to live in the
 * <code>aethercode-evals</code> module as
 * {@code org.aethercode.evals.harbor.Stats} — and <b>nothing called
 * them</b>. The formulas were in the repository; no report ever carried
 * a number computed with them. So the knowledge existed and the
 * capability did not. The copy in the evals module is deleted: one
 * implementation, in the module the daemon actually uses.
 *
 * <p>★ WHAT THE CI IS ABOUT ★ the interval is computed on the same
 * quantity the score is: successes over total <b>runs</b> of a
 * category. Repeated runs of one task are correlated, so with a
 * repeated task the true interval is <i>wider</i> than the one
 * printed here — the report also carries the task count, so a reader
 * can see how much repetition there was.
 */
public final class EvalStatistics {

    /** z-score for a 95% confidence level. */
    public static final double Z_95 = 1.96;

    private EvalStatistics() {}

    /**
     * Compute the Wilson score confidence interval for a binomial proportion.
     *
     * <p>More accurate than the normal approximation for small samples and
     * proportions near 0 or 1.</p>
     *
     * @param successes number of successes (e.g. passed runs)
     * @param total     total number of trials
     * @param z         z-score for the desired confidence level
     * @return {@code [lower_bound, upper_bound]} as proportions in {@code [0, 1]};
     *         {@code [0, 0]} when there were no trials at all
     */
    public static double[] wilsonCi(int successes, int total, double z) {
        if (total <= 0) {
            return new double[]{0.0, 0.0};
        }
        double p = (double) successes / total;
        double z2 = z * z;
        double denom = 1.0 + z2 / total;
        double center = (p + z2 / (2.0 * total)) / denom;
        double margin = (z / denom) * Math.sqrt(p * (1.0 - p) / total + z2 / (4.0 * total * total));
        return new double[]{Math.max(0.0, center - margin), Math.min(1.0, center + margin)};
    }

    /** Convenience overload using the 95% CI z-score ({@code 1.96}). */
    public static double[] wilsonCi(int successes, int total) {
        return wilsonCi(successes, total, Z_95);
    }

    /**
     * Format a success rate with its Wilson confidence interval.
     *
     * <p>Example output: {@code "72.3% [68.1%, 76.2%] (95% CI, n=90)"}.</p>
     *
     * @param successes number of successes
     * @param total     total number of trials
     * @param z         z-score for the desired confidence level
     * @return a human-readable line, or {@code "N/A (no trials)"} when
     *         there were no trials
     */
    public static String formatCi(int successes, int total, double z) {
        if (total <= 0) {
            return "N/A (no trials)";
        }
        double rate = (successes / (double) total) * 100.0;
        double[] ci = wilsonCi(successes, total, z);
        double confidence = erf(z / Math.sqrt(2.0)) * 100.0;
        return String.format(Locale.ROOT,
                "%.1f%% [%.1f%%, %.1f%%] (%.0f%% CI, n=%d)",
                rate, ci[0] * 100.0, ci[1] * 100.0, confidence, total);
    }

    /** Convenience overload using the 95% CI z-score ({@code 1.96}). */
    public static String formatCi(int successes, int total) {
        return formatCi(successes, total, Z_95);
    }

    /**
     * Estimate the minimum detectable effect size for a given sample count.
     *
     * <p>The MDE is the smallest difference in success rates between two
     * runs that can be considered statistically significant. If two runs
     * score 72% and 78% but the MDE is 14pp, that 6pp gap is
     * indistinguishable from noise at the chosen confidence level.</p>
     *
     * <p>Derived from the standard error of the difference between two
     * independent proportions: {@code MDE = z * sqrt(2 * p * (1-p) / n)}.
     * Assumes equal sample sizes in both runs. Defaults to
     * {@code p=0.5} because that maximizes {@code p*(1-p)}, giving the
     * most conservative (widest) estimate.</p>
     *
     * @param total number of tasks per run (assumes both runs have the same count)
     * @param z     z-score for the desired confidence level
     * @param p     assumed base proportion; {@code 0.5} is the conservative default
     * @return the minimum detectable difference as a proportion
     *         (e.g., {@code 0.042 = 4.2pp}); {@code 1.0} when there are no
     *         samples at all (nothing is detectable)
     */
    public static double minDetectableEffect(int total, double z, double p) {
        if (total <= 0) {
            return 1.0;
        }
        return z * Math.sqrt(2.0 * p * (1.0 - p) / total);
    }

    /** Convenience overload using {@code z=1.96} and {@code p=0.5}. */
    public static double minDetectableEffect(int total) {
        return minDetectableEffect(total, Z_95, 0.5);
    }

    /**
     * ★ Can this difference be read at all? ★
     *
     * <p>A difference smaller than the MDE is noise wearing a number's
     * clothes. Reporting it as an improvement is how a tuning loop ends
     * up chasing randomness for a week.</p>
     *
     * @param delta the observed difference (sign does not matter)
     * @param mde   the suite's minimum detectable effect
     * @return {@code true} when {@code |delta| >= mde}
     */
    public static boolean isReadable(double delta, double mde) {
        return Math.abs(delta) >= mde;
    }

    /**
     * ★ Say "readable" or "cannot be read" — in words, for a report ★
     *
     * <p>★ WHY A STRING ★ a boolean on the wire tells a machine that a
     * difference is noise; a human reading the report needs the sentence
     * that says so, because the number itself still looks like a
     * difference.</p>
     *
     * @param delta the observed difference
     * @param mde   the suite's minimum detectable effect
     * @return a one-line verdict, e.g.
     *         {@code "Δ=+6.0pp < MDE=25.3pp ⇒ 读不出（噪声）"}
     */
    public static String describeDelta(double delta, double mde) {
        double pp = delta * 100.0;
        double mdePp = mde * 100.0;
        if (isReadable(delta, mde)) {
            return String.format(Locale.ROOT, "Δ=%+.1fpp ≥ MDE=%.1fpp ⇒ 可读出", pp, mdePp);
        }
        return String.format(Locale.ROOT, "Δ=%+.1fpp < MDE=%.1fpp ⇒ 读不出（噪声）", pp, mdePp);
    }

    /**
     * Gaussian error function.
     *
     * <p>Java 17+ exposes {@code Math.erf} on OpenJDK / Hotspot, but the
     * function is missing on some pre-JDK-21 runtimes; the closed-form
     * Abramowitz &amp; Stegun approximation keeps this self-contained.</p>
     *
     * @param x input
     * @return erf(x)
     */
    static double erf(double x) {
        // Numerical Recipes Chebyshev approximation; max error ~1.2e-7.
        double t = 1.0 / (1.0 + 0.5 * Math.abs(x));
        double ans = t * Math.exp(-x * x - 1.26551223
                + t * (1.00002368
                + t * (0.37409196
                + t * (0.09678418
                + t * (-0.18628806
                + t * (0.27886807
                + t * (-1.13520398
                + t * (1.48851587
                + t * (-0.82215223
                + t * 0.17087277)))))))));
        return x >= 0 ? 1.0 - ans : ans - 1.0;
    }
}
