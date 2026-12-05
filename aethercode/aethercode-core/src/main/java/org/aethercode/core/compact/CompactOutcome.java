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
        String reason,
        String strategy) {

    /** reason tag for "there is no compactor to run". */
    public static final String REASON_NO_COMPACTOR = "no_compactor";
    /** reason tag for "the transcript is below the trigger band". */
    public static final String REASON_BELOW_BAND = "below_trigger_band";
    /** reason tag for "the compactor was asked and declined". */
    public static final String REASON_DECLINED = "compactor_declined";
    /** reason tag for "the compaction ran". */
    public static final String REASON_OK = "ok";
    /** strategy name when nothing was configured. */
    public static final String STRATEGY_NONE = "none";

    /** an outcome where nothing happened. */
    public static CompactOutcome skipped(
            String reason, int beforeMessages, long beforeTokens, String strategy) {
        return new CompactOutcome(
                false, beforeMessages, beforeMessages, beforeTokens, beforeTokens, reason, strategy);
    }
}
