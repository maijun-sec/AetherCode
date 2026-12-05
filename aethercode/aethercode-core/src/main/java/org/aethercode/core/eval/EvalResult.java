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

import java.util.List;
import java.util.Map;

/**
 * One run of one test, returned to the harness via JSON-RPC.
 *
 * <p>The Python harness expects these fields when calling
 * {@code agent.run} (see {@code harness/runner.py}):
 *
 * <pre>{@code
 * {
 *   "output": "...",
 *   "trace": [...tool calls...],
 *   "cost_usd": 0.05,
 *   "tokens": {"input": 1000, "output": 500},
 *   "wall_clock_ms": 12000
 * }
 * }</pre>
 *
 * <p>The harness records these to disk and aggregates per-category
 * 4-tuple metrics (accuracy x cost x latency x reliability).
 *
 * <p>Tool calls in {@link #trace} are flat maps with at least
 * {@code name} and {@code args}. Captured by {@link TraceRecorder}
 * on the tool executor's live hook seam (R419u).
 *
 * <p>★ R419f: THE VERDICT ★ {@link #score} and {@link #passed}
 * carry the outcome of the request's deterministic checks. They
 * are {@code null} when the daemon did not judge the run (the
 * scoring method was {@code llm-judge} or {@code human}). Before
 * R419f there was no verdict at all: the request's
 * {@code pass_criteria} was collected and thrown away, so a run
 * that checked nothing was indistinguishable from a run that
 * checked everything and passed.
 */
public final class EvalResult {

    public final String testId;
    public final int runIdx;
    public final String output;
    public final List<Map<String, Object>> trace;  // tool calls
    public final double costUsd;
    public final long tokensInput;
    public final long tokensOutput;
    public final long wallClockMs;
    public final String error;
    public final Map<String, Object> metadata;

    /**
     * R419f: the VERDICT of the deterministic checks — a score in
     * {@code [0.0, 1.0]}.
     *
     * <p>{@code null} means "no verdict": the daemon did not
     * judge this run (the scoring method was {@code llm-judge}
     * or {@code human}, so the judgement belongs to whoever
     * owns the judge). The field is nullable rather than
     * defaulted to {@code 0.0} on purpose: a run with no verdict
     * and a run that scored zero are DIFFERENT facts, and a
     * defaulted field would erase the difference.
     */
    public final Double score;

    /**
     * R419f: whether the run PASSED the deterministic checks.
     *
     * <p>{@code null} means "no verdict" — see {@link #score}.
     */
    public final Boolean passed;

    public EvalResult(
            String testId,
            int runIdx,
            String output,
            List<Map<String, Object>> trace,
            double costUsd,
            long tokensInput,
            long tokensOutput,
            long wallClockMs,
            String error,
            Map<String, Object> metadata) {
        this(testId, runIdx, output, trace, costUsd, tokensInput, tokensOutput,
                wallClockMs, error, metadata, null, null);
    }

    /** R419f: the form that carries a verdict. {@code score} /
     *  {@code passed} are {@code null} when the run was not
     *  judged. */
    public EvalResult(
            String testId,
            int runIdx,
            String output,
            List<Map<String, Object>> trace,
            double costUsd,
            long tokensInput,
            long tokensOutput,
            long wallClockMs,
            String error,
            Map<String, Object> metadata,
            Double score,
            Boolean passed) {
        this.testId = testId;
        this.runIdx = runIdx;
        this.output = output;
        this.trace = trace;
        this.costUsd = costUsd;
        this.tokensInput = tokensInput;
        this.tokensOutput = tokensOutput;
        this.wallClockMs = wallClockMs;
        this.error = error;
        this.metadata = metadata;
        this.score = score;
        this.passed = passed;
    }

    /**
     * R419f: did the run pass?
     *
     * <p>★ WHY THIS IS NO LONGER "NO ERROR" ★ before R419f this
     * method returned {@code error == null}, and
     * {@link ScoreAggregator} counted every such result as a
     * PASS. So an eval that checked NOTHING — the request's
     * {@code pass_criteria} was collected and then thrown away —
     * read as a passing eval, and the daemon's own aggregate
     * reported a 100% pass rate for a suite that had verified
     * nothing. The evaluator now runs, so the verdict exists;
     * this method reports it.
     *
     * <p>★ WHY A MISSING VERDICT STILL COUNTS AS A PASS ★ a run
     * with no verdict was NOT judged by the daemon (its scoring
     * method is {@code llm-judge} or {@code human}), so the
     * daemon has no opinion to report. Inventing a failure there
     * would be as wrong as the old invented success — it would
     * fail every externally-judged run.
     */
    public boolean isSuccess() {
        if (error != null && !error.isEmpty()) return false;
        if (passed == null) return true;
        return passed;
    }

    public long totalTokens() {
        return tokensInput + tokensOutput;
    }
}