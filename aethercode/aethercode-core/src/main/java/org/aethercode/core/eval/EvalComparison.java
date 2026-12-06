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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * ★ R419y: "IS THIS VERSION BETTER, OR IS IT NOISE?" ★
 *
 * <p>A regression judgement needs a paired comparison on the same
 * tasks, and it needs the answer to carry its own uncertainty: a
 * difference smaller than the suite's minimum detectable effect is
 * noise wearing a number's clothes. This class does the comparison
 * and says so — in words, because a boolean on the wire tells a
 * machine that a difference is noise while a human reading the report
 * still sees "+6.0pp" and believes it.
 *
 * <p>★ WHAT IT IS NOT ★ this is not a significance test and not a
 * claim that a bigger difference is "really" better. It is the
 * smallest honest statement: <b>this suite cannot read a difference
 * that small</b>.
 */
public final class EvalComparison {

    private EvalComparison() {}

    /** One category's movement between two reports. */
    public static final class CategoryDelta {
        public final String category;
        /** the score in the earlier report. */
        public final double before;
        /** the score in the later report. */
        public final double after;
        /** {@code after - before}. */
        public final double delta;
        /** the MDE that applies to this category. */
        public final double mde;
        /** {@code |delta| >= mde} — can this difference be read? */
        public final boolean readable;
        /**
         * ★ a category that only one side has is not a movement ★
         * it is a different suite, and a delta across it would be a
         * number about nothing.
         */
        public final boolean comparable;
        /** the same thing in words, for a report a human reads. */
        public final String note;

        public CategoryDelta(String category, double before, double after,
                             double mde) {
            this.category = category;
            this.before = before;
            this.after = after;
            this.delta = after - before;
            this.mde = mde;
            this.readable = EvalStatistics.isReadable(this.delta, mde);
            this.comparable = true;
            this.note = EvalStatistics.describeDelta(this.delta, mde);
        }

        private CategoryDelta(String category, String note) {
            this.category = category;
            this.before = 0.0;
            this.after = 0.0;
            this.delta = 0.0;
            this.mde = 1.0;
            this.readable = false;
            this.comparable = false;
            this.note = note;
        }

        /**
         * A category that exists on one side only.
         *
         * @param category the category id
         * @param side     which side has it ("before" / "after")
         */
        public static CategoryDelta oneSided(String category, String side) {
            return new CategoryDelta(category,
                    "只有" + side + "这份报告里有 " + category
                            + " —— 这不是变化，是两套不同的评测");
        }
    }

    /** The outcome of comparing two reports. */
    public static final class Comparison {
        /**
         * ★ "no second report" is not "no difference" ★ a comparison
         * that could not be made says so; it does not report a delta
         * of zero, which would read as "nothing changed".
         */
        public final boolean comparable;
        /** why the comparison could not be made (null when it could). */
        public final String reason;
        public final List<CategoryDelta> categories;

        /**
         * ★ SUITE LEVEL VERDICT ★ made on the ACCURACY score — the
         * weighted mean over the capability categories.
         *
         * <p>★ WHY NOT THE WEIGHTED TOTAL ★ the total score mixes
         * every category with its own weight, so on a partial suite a
         * category that moved by 80 points moves the total by 8 —
         * and comparing that shrunken number against an unweighted
         * MDE is comparing two different quantities. The accuracy
         * score is a pass rate, so the pass-rate MDE applies to it.
         */
        public final boolean suiteComparable;
        /** why the suite level verdict could not be made (null when it could). */
        public final String suiteReason;
        public final double accuracyBefore;
        public final double accuracyAfter;
        public final double accuracyDelta;
        public final double mde;
        public final boolean accuracyReadable;
        public final String summary;

        private Comparison(boolean comparable, String reason,
                           List<CategoryDelta> categories,
                           boolean suiteComparable, String suiteReason,
                           double accuracyBefore, double accuracyAfter,
                           double accuracyDelta, double mde,
                           boolean accuracyReadable, String summary) {
            this.comparable = comparable;
            this.reason = reason;
            this.categories = categories == null ? List.of() : categories;
            this.suiteComparable = suiteComparable;
            this.suiteReason = suiteReason;
            this.accuracyBefore = accuracyBefore;
            this.accuracyAfter = accuracyAfter;
            this.accuracyDelta = accuracyDelta;
            this.mde = mde;
            this.accuracyReadable = accuracyReadable;
            this.summary = summary;
        }
    }

    /**
     * Compare an earlier report with a later one.
     *
     * @param before the earlier report (may be null)
     * @param after  the later report (may be null)
     * @return the comparison, or an explicitly non-comparable result
     */
    public static Comparison compare(ScoreAggregator.EvalReport before,
                                     ScoreAggregator.EvalReport after) {
        if (before == null || after == null) {
            return notComparable("there is only one report so far — nothing to compare against");
        }

        List<CategoryDelta> deltas = new ArrayList<>();
        // The later report's catalog decides the order, so a category
        // that vanished does not silently disappear from the verdict.
        List<String> categories = new ArrayList<>(after.byCategory.keySet());
        for (String cat : before.byCategory.keySet()) {
            if (!categories.contains(cat)) {
                categories.add(cat);
            }
        }
        categories.sort(String::compareTo);

        for (String cat : categories) {
            var b = before.byCategory.get(cat);
            var a = after.byCategory.get(cat);
            if (b == null || a == null) {
                // ★ A CATEGORY THAT ONLY ONE SIDE HAS ★ a delta
                // across a category that exists on one side only is
                // not a movement — it is a different suite. Say so
                // instead of printing a number.
                deltas.add(CategoryDelta.oneSided(cat, b == null ? "after" : "before"));
                continue;
            }
            int tasks = Math.max(a.taskCount, b.taskCount);
            double mde = EvalStatistics.minDetectableEffect(tasks);
            deltas.add(new CategoryDelta(cat, b.score, a.score, mde));
        }

        // ★ SUITE LEVEL, ON THE ACCURACY SCORE ★
        boolean suiteComparable = before.accuracyTaskCount > 0 && after.accuracyTaskCount > 0;
        double accuracyDelta = after.accuracyScore - before.accuracyScore;
        double mde = Math.max(after.accuracyMinDetectableEffect,
                before.accuracyMinDetectableEffect);
        boolean accuracyReadable = suiteComparable
                && EvalStatistics.isReadable(accuracyDelta, mde);
        String summary;
        if (!suiteComparable) {
            // ★ NO ACCURACY CATEGORY RAN ★ the accuracy score is 0
            // because nothing fed it, not because the suite scored
            // zero — a delta of 0 there would be a fact about
            // nothing.
            summary = "没有可比的准确率类别（准确率没有被测到）";
        } else {
            summary = String.format(Locale.ROOT,
                    "准确率 %s → %s (Δ=%+.1fpp, MDE=%.1fpp) — %s",
                    fmt(before.accuracyScore), fmt(after.accuracyScore),
                    accuracyDelta * 100.0, mde * 100.0,
                    accuracyReadable ? "可读出" : "读不出（噪声）");
        }
        return new Comparison(true, null, deltas,
                suiteComparable,
                suiteComparable ? null : "没有可比的准确率类别（准确率没有被测到）",
                before.accuracyScore, after.accuracyScore, accuracyDelta, mde,
                accuracyReadable, summary);
    }

    /**
     * A comparison that could not be made.
     *
     * @param reason why (said in words — the caller reads this)
     */
    public static Comparison notComparable(String reason) {
        return new Comparison(false,
                reason == null ? "not comparable" : reason,
                List.of(), false, reason == null ? "not comparable" : reason,
                0.0, 0.0, 0.0, 0.0, false,
                "读不出（没有可比较的两份报告）");
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.3f", v);
    }
}
