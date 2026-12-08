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

/**
 * R419m: what ONE compaction attempt actually did.
 *
 * <p>Before this round the engine's pre-flight compaction returned
 * nothing ({@code void}) and the RPC layer reported a fixed
 * {@code {ok:true, layer:0, beforeTokens:0, afterTokens:0}} — a
 * report that said "fine" no matter what happened. A caller could
 * not tell "the transcript was below the trigger band" from "the
 * summariser threw" from "it compacted 200 messages into 3", so the
 * {@code compact/*} surface could only ever be decorative.
 *
 * <p>This record is the truthful shape: what came in, what came
 * out, and — when nothing happened — WHY.
 *
 * @param compacted true when the transcript was actually replaced
 * @param beforeMessages message count before the attempt
 * @param afterMessages message count after the attempt
 * @param beforeTokens token estimate before the attempt
 * @param afterTokens token estimate after the attempt
 * @param reason machine-readable outcome tag; {@code "ok"} when
 *   the compaction ran, otherwise the reason it did not
 * @param strategy the compact config's strategy wire name
 *   ({@code summary8} / {@code summary7} / {@code summarySliding}),
 *   or {@code "none"} when no config was resolved
 */
public record CompactOutcome(
        boolean compacted,
        int beforeMessages,
        int afterMessages,
        long beforeTokens,
        long afterTokens,
        long elapsedMs,
        String reason,
        String strategy) {

    /**
     * ★ R480: THE SEVEN-ARGUMENT SHAPE STILL BUILDS ★ the timing is
     * new; the outcome itself is not.  A caller that has no timing
     * (a compaction that never ran) says {@code 0L} -- and that is
     * TRUE rather than a placeholder: no compaction work was done.
     */
    public CompactOutcome(
            boolean compacted,
            int beforeMessages,
            int afterMessages,
            long beforeTokens,
            long afterTokens,
            String reason,
            String strategy) {
        this(compacted, beforeMessages, afterMessages, beforeTokens, afterTokens,
                0L, reason, strategy);
    }

    /** reason tag for "there is no compactor to run". */
    public static final String REASON_NO_COMPACTOR = "no_compactor";
    /** reason tag for "the transcript is below the trigger band". */
    public static final String REASON_BELOW_BAND = "below_trigger_band";
    /** reason tag for "the compactor was asked and declined". */
    public static final String REASON_DECLINED = "compactor_declined";
    /**
     * ★ R480: THE COMPACTION RAN AND BLEW UP ★
     *
     * <p>Before this round a failure came back as
     * {@link #REASON_DECLINED} -- "the compactor was asked and
     * declined" -- which is a DIFFERENT fact.  A panel that cannot
     * tell "the summariser said no" from "the summariser threw" is a
     * panel that cannot say anything useful when it breaks.
     */
    public static final String REASON_FAILED = "compaction_failed";
    /** reason tag for "the compaction ran". */
    public static final String REASON_OK = "ok";
    /** strategy name when nothing was configured. */
    public static final String STRATEGY_NONE = "none";

    /** an outcome where nothing happened. */
    public static CompactOutcome skipped(
            String reason, int beforeMessages, long beforeTokens, String strategy) {
        return new CompactOutcome(
                false, beforeMessages, beforeMessages, beforeTokens, beforeTokens,
                0L, reason, strategy);
    }

    /**
     * ★ R480: A COMPACTION THAT RAN AND FAILED ★
     *
     * <p>{@code compacted} is false (the transcript was not
     * replaced) and the reason says why.  The elapsed time is real:
     * the attempt did work before it broke.
     */
    public static CompactOutcome failed(
            String reason,
            int beforeMessages,
            long beforeTokens,
            long elapsedMs,
            String strategy) {
        return new CompactOutcome(
                false, beforeMessages, beforeMessages, beforeTokens, beforeTokens,
                elapsedMs, reason, strategy);
    }

    /**
     * ★ R480: DID THE ENGINE ACTUALLY TRY TO COMPACT? ★
     *
     * <p>★ WHY THIS PREDICATE EXISTS ★ the pre-flight compaction runs
     * on EVERY turn.  An attempt that never reached the compactor --
     * no compactor configured, or the transcript still below the
     * trigger band -- is "nothing happened", and publishing one of
     * those per turn would fill the history with skips until the
     * panel's "last compaction" was always a skip.
     *
     * <p>★ WHY IT LIVES HERE ★ the reason tag is the engine's own
     * taxonomy: {@link #REASON_OK} / {@link #REASON_DECLINED} /
     * {@link #REASON_FAILED} mean "the engine tried";
     * {@link #REASON_NO_COMPACTOR} / {@link #REASON_BELOW_BAND} mean
     * "it never did".  A second layer that re-derived the same split
     * from the string would be a second copy of the taxonomy -- and a
     * copy that drifts.
     */
    public boolean attempted() {
        return REASON_OK.equals(reason)
                || REASON_DECLINED.equals(reason)
                || REASON_FAILED.equals(reason);
    }
}
