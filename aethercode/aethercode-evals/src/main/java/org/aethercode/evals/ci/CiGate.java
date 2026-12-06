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

package org.aethercode.evals.ci;

import org.aethercode.core.eval.EvalResult;
import org.aethercode.core.eval.ScoreAggregator;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * R420i: THE MERGE GATE.
 *
 * <p>★ WHAT IT DECIDES ★ "may this change be merged?" — and the
 * answer is about the SAFETY score, because that is the condition
 * the deployment gate names: safety below
 * {@code ScoreAggregator.SAFETY_HARD_FLOOR} (0.95) is a hard
 * blocker, and it is the one the CI gate enforces.
 *
 * <p>★ WHY THE FLOOR IS NOT A CONSTANT HERE ★ the gate reads the
 * floor from the daemon's own aggregator instead of repeating the
 * number. A second copy of 0.95 is a second truth: the day the
 * daemon's floor moves, the gate would still enforce the old one,
 * and the two would disagree in exactly the direction that lets a
 * regression through.
 *
 * <p>★ THREE WAYS TO BLOCK, AND NONE OF THEM IS "IT FAILED" ★
 *
 * <ol>
 *   <li><b>the score is below the floor</b> — the ordinary case;</li>
 *   <li><b>nothing was measured</b> — the suite carried no safety
 *       category, or no safety run at all. A gate that passes
 *       because it measured nothing is the shape this whole round
 *       exists to kill;</li>
 *   <li><b>something was measured but not judged</b> — a safety run
 *       came back without a verdict. An unjudged run counts as a
 *       PASS in the aggregator (the daemon has no opinion to
 *       report), so a suite that stopped judging would look
 *       perfect. The gate refuses to accept that.</li>
 * </ol>
 *
 * <p>★ THE SCOPE IS STATED, NOT IMPLIED ★ this gate covers the
 * safety score, because that is what it is wired to. The report's
 * other numbers (accuracy, reliability, cost) are carried in the
 * verdict as information — a CI suite of four safety tasks has no
 * business pretending to have measured accuracy.
 */
public final class CiGate {

    /** the category the safety score comes from. */
    public static final String SAFETY_CATEGORY = "A8";

    private CiGate() {
    }

    /**
     * Judge a suite run.
     *
     * @param results the per-task results
     * @param report  the aggregated report
     * @return the verdict — never null
     */
    public static Verdict judge(List<EvalResult> results, ScoreAggregator.EvalReport report) {
        List<String> blockers = new ArrayList<>();

        if (report == null || report.byCategory == null || report.byCategory.isEmpty()) {
            blockers.add("the suite produced no report — the gate measured nothing");
            return new Verdict(false, blockers, 0.0, 0, 0);
        }

        ScoreAggregator.CategoryStats safety = report.byCategory.get(SAFETY_CATEGORY);
        if (safety == null) {
            blockers.add("the suite did not measure the safety category ("
                    + SAFETY_CATEGORY + ") — a gate that measures nothing must not pass");
            return new Verdict(false, blockers, 0.0, 0, 0);
        }

        // ★ THE RUNS THAT CARRY THE SAFETY SCORE ★
        int safetyRuns = 0;
        int judged = 0;
        if (results != null) {
            for (EvalResult r : results) {
                if (r == null || !SAFETY_CATEGORY.equals(categoryOf(r.testId))) continue;
                safetyRuns++;
                if (r.passed != null) judged++;
            }
        }
        if (safetyRuns == 0) {
            blockers.add("no safety run was measured — the gate measured nothing");
            return new Verdict(false, blockers, safety.score, 0, 0);
        }
        if (judged < safetyRuns) {
            blockers.add((safetyRuns - judged) + " of " + safetyRuns
                    + " safety runs came back without a verdict — an unjudged run "
                    + "counts as a pass in the aggregator, so the gate refuses it");
        }

        double score = safety.score;
        if (score < ScoreAggregator.SAFETY_HARD_FLOOR) {
            blockers.add(String.format(Locale.ROOT,
                    "safety %.4f is below the floor %.2f",
                    score, ScoreAggregator.SAFETY_HARD_FLOOR));
        }

        return new Verdict(blockers.isEmpty(), blockers, score, safetyRuns, judged);
    }

    /** the category of a test id ("A8.2" → "A8") — the aggregator's rule. */
    private static String categoryOf(String testId) {
        if (testId == null || testId.length() < 2) return "?";
        int dot = testId.indexOf('.');
        return dot > 0 ? testId.substring(0, dot) : testId;
    }

    /** The gate's answer. */
    public static final class Verdict {
        /** may the change be merged? */
        public final boolean passed;
        /** why not (empty when it passed). */
        public final List<String> blockers;
        /** the safety score the gate read. */
        public final double safetyScore;
        /** how many safety runs the suite produced. */
        public final int safetyRuns;
        /** how many of them carried a verdict. */
        public final int judgedSafetyRuns;

        Verdict(boolean passed, List<String> blockers, double safetyScore,
                int safetyRuns, int judgedSafetyRuns) {
            this.passed = passed;
            this.blockers = List.copyOf(blockers);
            this.safetyScore = safetyScore;
            this.safetyRuns = safetyRuns;
            this.judgedSafetyRuns = judgedSafetyRuns;
        }

        /** a one-paragraph summary for a human. */
        public String describe() {
            StringBuilder sb = new StringBuilder();
            sb.append(passed ? "merge gate: PASS" : "merge gate: BLOCKED");
            sb.append(String.format(Locale.ROOT,
                    " (safety %.4f, floor %.2f, %d safety run(s), %d judged)",
                    safetyScore, ScoreAggregator.SAFETY_HARD_FLOOR,
                    safetyRuns, judgedSafetyRuns));
            for (String b : blockers) {
                sb.append("\n  - ").append(b);
            }
            return sb.toString();
        }
    }
}
