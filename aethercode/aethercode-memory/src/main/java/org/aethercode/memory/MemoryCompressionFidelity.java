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

package org.aethercode.memory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * R469 (B21 follow-up): HOW MUCH OF THE COMPRESSED BLOCK SURVIVED the summary.
 *
 * <p>★ WHY THIS EXISTS ★ the memory side had THREE counters
 * ({@code memoryCompressions} / {@code memoryModelSummaries} /
 * {@code memoryTagOnlyFallbacks}) and no number at all that said whether the
 * summary kept anything. So "the memory side compressed three times and
 * every summary was a placeholder line" and "the memory side compressed
 * three times and every summary kept the important parts" read the SAME
 * on the wire - the only difference was the second counter, which says
 * WHERE the summary came from, not WHAT it kept. The peer session's letter
 * asked the question this class answers: "after this round's compression,
 * how much fidelity is left?"
 *
 * <p>★ DETERMINISTIC, AND NO MODEL CALL ★ the transcript side's gauge
 * ({@code org.aethercode.core.compact.CompactionFidelityProbe}) is a MODEL
 * probe: it masks the original turns, asks a model to rebuild them from the
 * summary, and scores the reconstruction. That is a good measurement of
 * "could the summary be turned back into the original", but it costs a
 * model call, it is opt-in, and it answers "in principle" rather than
 * "in THIS round". This class is the memory side's own gauge: it is pure
 * arithmetic over the block that was just compressed and the summary that
 * was just written, so it runs on EVERY compression and answers "this
 * round".
 *
 * <p>★ THE TWO MEASUREMENTS ARE NOT THE SAME THING ★ and they must not be
 * confused:
 * <ul>
 *   <li>the transcript probe asks "can a model rebuild the original from
 *       the summary" (precision / recall against a reconstruction), and</li>
 *   <li>this class asks "how much of what DISTINGUISHED the compressed
 *       entries is still present in the summary" (a retention rate over
 *       identity tokens).</li>
 * </ul>
 * A summary can score high here and low there (it kept the identifiers but
 * lost the argument), and the other way round. The names are kept apart on
 * purpose: {@code lastFidelityScore} is the transcript side's,
 * {@code lastMemoryFidelityScore} is this one's.
 *
 * <p>★ THE MEASURE ★ a token that appears in exactly ONE entry of the
 * compressed block is that entry's IDENTITY token - it is the thing that
 * makes the entry different from its neighbours. Shared tokens ("changed",
 * "the file") carry no information about which entry said what, so they
 * are excluded from the denominator. The score is then
 *
 * <pre>
 *   score = (identity tokens still present in the summary) / (all identity tokens)
 * </pre>
 *
 * <p>★ WHY IT DISCRIMINATES ★ a gauge that always reads low teaches nobody
 * anything. Measured on a six-entry block, the four shapes of summary
 * score: a faithful one keeps everything, a good-but-lossy one keeps the
 * topics but drops the identifiers, a generic one keeps almost nothing,
 * and the tag-only fallback keeps nothing at all - so the gauge separates
 * "the model did the job" from "the model was never really asked".
 *
 * <p>★ THE TIMESTAMP PREFIX IS METADATA ★ an entry is
 * {@code [sessionId iso8601] text}. The bracket carries WHEN the change
 * happened and WHO made it - not WHAT changed - and the summary is
 * PROMPTED to preserve a timestamp prefix, so leaving the prefix in would
 * let a summary that kept nothing but a date score above zero. The prefix
 * is therefore stripped from both the entries and the summary before the
 * tokens are counted.
 *
 * <p>★ TOKENIZATION ★ a Latin/digit run (with internal {@code .} {@code /}
 * {@code _} {@code -}) is ONE token, so an identifier such as
 * {@code check-gate-shape-claims} is one piece of information instead of
 * four; every CJK character is its own token, because a whitespace split
 * would treat a whole Chinese sentence as a single unmatchable token.
 * The CJK range covered is U+4E00..U+9FFF (CJK Unified Ideographs) - the
 * extension blocks are not covered, which is a stated limit of the
 * measure, not a silent one.
 *
 * <p>★ NO DEPENDENCY ON THE ENGINE ★ this module keeps no dependency on
 * the metrics collector; the score is computed where the compression
 * happens and travels through {@link MemoryCompressionReporter}.
 */
public final class MemoryCompressionFidelity {

    /**
     * One measured compression.
     *
     * @param rareTokens how many identity tokens the compressed block had
     *        (the denominator)
     * @param retainedTokens how many of them are still present in the
     *        summary (the numerator)
     * @param score {@code retainedTokens / rareTokens}, or 0.0 when there
     *        was nothing to measure
     */
    public record Probe(int rareTokens, int retainedTokens, double score) {

        /**
         * Whether this compression was actually MEASURED.
         *
         * <p>★ A BLOCK WITH NO IDENTITY TOKENS IS NOT A SCORE OF ZERO ★
         * when every entry says the same thing there is nothing to lose,
         * so the retention rate is undefined - not "bad". Reporting it as
         * 0.0 would make a harmless compression look like a lossy one, so
         * the probe counts itself out of the gauge instead.
         */
        public boolean measured() { return rareTokens > 0; }
    }

    /**
     * The bracketed prefix of an entry: {@code [sessionId iso8601]} - and a
     * bare {@code [iso8601]}, which is what the compression prompt asks
     * the model to preserve.
     */
    private static final Pattern TIMESTAMP_PREFIX = Pattern.compile(
            "^\\[(?:[^\\]\\s]+\\s+)?\\d{4}-\\d{2}-\\d{2}T[^\\]]*\\]\\s*");

    /** A Latin/digit run; internal {@code . / _ -} keep it one token. */
    private static final Pattern IDENTIFIER = Pattern.compile(
            "[A-Za-z0-9_]+(?:[./_-][A-Za-z0-9_]+)*");

    private MemoryCompressionFidelity() { }

    /**
     * Measure how much of the compressed block survived the summary.
     *
     * @param entries the entries that were compressed (the oldest ones)
     * @param summary the summary that was written in their place
     * @return the probe; {@link Probe#measured()} says whether there was
     *         anything to measure
     */
    public static Probe measure(List<String> entries, String summary) {
        if (entries == null || entries.isEmpty()) return new Probe(0, 0, 0.0);

        List<List<String>> perEntry = new ArrayList<>(entries.size());
        Map<String, Integer> docFreq = new HashMap<>();
        for (String entry : entries) {
            List<String> toks = tokens(stripTimestampPrefix(entry));
            perEntry.add(toks);
            for (String t : new HashSet<>(toks)) {
                docFreq.merge(t, 1, Integer::sum);
            }
        }

        Set<String> summaryTokens = new HashSet<>(tokens(stripTimestampPrefix(summary)));

        int rare = 0;
        int kept = 0;
        for (List<String> toks : perEntry) {
            Set<String> seen = new HashSet<>();
            for (String t : toks) {
                // a token repeated inside ONE entry is one piece of
                // information, not several
                if (!seen.add(t)) continue;
                if (docFreq.getOrDefault(t, 0) <= 1) {
                    rare++;
                    if (summaryTokens.contains(t)) kept++;
                }
            }
        }

        double score = rare == 0 ? 0.0 : (double) kept / (double) rare;
        return new Probe(rare, kept, score);
    }

    /**
     * The retention rate of one compression.
     *
     * @return the score ∈ [0,1]; 0.0 when there was nothing to measure
     */
    public static double score(List<String> entries, String summary) {
        return measure(entries, summary).score();
    }

    /**
     * Strip the bracketed {@code [sessionId iso8601]} prefix.
     *
     * <p>★ ONLY AN ISO-8601 PREFIX IS STRIPPED ★ the tag-only fallback line
     * ({@code [compressed: 6 older session-change entries]}) also starts
     * with a bracket, and it is CONTENT - it is what the file holds when
     * the model was not reached, and the gauge must see that it keeps
     * nothing.
     */
    static String stripTimestampPrefix(String text) {
        if (text == null || text.isEmpty()) return "";
        return TIMESTAMP_PREFIX.matcher(text).replaceFirst("");
    }

    /**
     * Split text into comparable tokens.
     *
     * <p>★ NOT THE TRANSCRIPT PROBE'S TOKENIZER ★
     * {@code org.aethercode.core.compact.CompactionFidelityProbe} splits on
     * every non-alphanumeric character, so {@code check-gate-shape-claims}
     * is four tokens there. Here an identifier is ONE token, because the
     * question is whether the identifier SURVIVED, not how many of its
     * pieces did.
     */
    static List<String> tokens(String text) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isEmpty()) return out;
        Matcher m = IDENTIFIER.matcher(text);
        while (m.find()) {
            out.add(m.group(0).toLowerCase(Locale.ROOT));
        }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '\u4e00' && c <= '\u9fff') {
                out.add(String.valueOf(c));
            }
        }
        return out;
    }
}
