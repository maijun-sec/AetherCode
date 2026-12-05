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

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * R419i (B3): ONE ranking for every kind of memory.
 *
 * <h2>★ THE DEFECT THIS FIXES ★</h2>
 * <p>Before this there were two recall paths, and NEITHER had all three
 * retrieval factors:
 * <ul>
 *   <li>the topic-file path ({@link MemoryRecall}) scored
 *       filename-match + manifest-match + tool-name-match plus a linear
 *       mtime decay — so it had <b>relevance</b> and a weak
 *       <b>recency</b>, but <b>no stored importance</b>;</li>
 *   <li>the structured-entry path ({@link MemoryLifecycle}) scored with
 *       {@link ForgettingPolicy} — <b>recency</b>, <b>frequency</b> and
 *       <b>importance</b> — but <b>no relevance to the query at
 *       all</b>: an entry about the user's dark-mode preference ranked
 *       exactly as high on a question about a Java utility class.</li>
 * </ul>
 * <p>And they ranked SEPARATELY, so the model saw two lists ordered by
 * two different rules.
 *
 * <h2>★ THE SHAPE ★</h2>
 * <p>Min-max-normalised factors, per arXiv:2304.03442:
 * <ol>
 *   <li><b>relevance</b> — how much the candidate matches the current
 *       input (and the recent tool names);</li>
 *   <li><b>recency</b> — {@code exp(-Δdays/τ)} on the candidate's own
 *       timestamp (the file's mtime, the entry's LAST ACCESS);</li>
 *   <li><b>importance</b> — a score stored WITH the memory: the
 *       {@code utility=} tag on an entry, an {@code importance:} line at
 *       the top of a topic file;</li>
 *   <li><b>frequency</b> — how often the candidate has actually been
 *       used. This is NOT one of the paper's three: it is the signal
 *       the entries' path already ranked by (the forgetting policy's
 *       second term). Dropping it would make a memory that has been
 *       used twenty times lose to a brand-new one — a regression, not a
 *       redesign.</li>
 * </ol>
 *
 * <h2>★ MIN-MAX, AND WHAT "NO SIGNAL" MEANS ★</h2>
 * <p>Each factor is min-max normalised across the pool, so the factors
 * are comparable and the weights mean what they say. A factor whose
 * values are ALL EQUAL (max == min) contributes nothing: every
 * candidate gets 1.0, so the factor adds no ordering. That is the
 * common case for <b>importance</b> today — and it is the honest one:
 * a factor with no variation must not pretend to discriminate.
 *
 * <p>★ A MISSING importance is NOT a zero ★ a candidate with no
 * recorded importance is <b>excluded</b> from the importance
 * min-max and receives the MEAN of the candidates that do have one.
 * Two reasons:
 * <ul>
 *   <li>the two memory kinds would otherwise be ranked against each
 *       other by an accident of which one happens to carry the tag —
 *       entries would be pushed below files for ever;</li>
 *   <li>"no record" is not "unimportant". The opposite decision
 *       ("unknown = 0") is right on the FORGETTING path, where an
 *       unproven memory should decay fast; it is wrong on the
 *       RETRIEVAL path, where an unrecorded score should not cost a
 *       candidate its place.</li>
 * </ul>
 *
 * <h2>★ TOKENISING ★</h2>
 * <p>The old scorer split the input on {@code \W+} and dropped tokens
 * shorter than three characters — which means a Chinese question
 * ("这个仓库里的 XxxUtil 在哪里") produced NO tokens at all, so the
 * relevance term was structurally zero for every candidate. Relevance
 * was dead for the language this product is used in. The tokeniser
 * here keeps Han runs as <b>bigrams</b> and Latin/digit runs of three
 * characters or more.
 */
public final class MemoryRanker {

    /** Default weights: relevance dominates, then recency, then frequency, then importance. */
    public static final double DEFAULT_W_RELEVANCE = 0.40;
    public static final double DEFAULT_W_RECENCY = 0.25;
    public static final double DEFAULT_W_FREQUENCY = 0.20;
    public static final double DEFAULT_W_IMPORTANCE = 0.15;

    /**
     * A factor whose spread is below this is FLAT: every candidate gets
     * 1.0 and the factor contributes nothing.
     *
     * <p>★ WHY ★ min-max amplifies whatever spread it is given. Two
     * candidates whose last-access timestamps differ by a millisecond
     * would be pushed to 0.0 and 1.0 — a full swing for a difference
     * that means nothing. A near-constant signal that gets amplified is
     * WORSE than no signal, because it invents an ordering out of
     * noise. A factor only earns the right to discriminate once its
     * spread is real.
     */
    static final double FACTOR_EPS = 1e-6;

    /** The recency time constant — the same 30 days the forgetting policy uses. */
    public static final long RECENCY_TAU_MS = ForgettingPolicy.DEFAULT_TAU_MS;

    /** What kind of memory a candidate is. */
    public enum Kind { FILE, ENTRY }

    /**
     * One candidate for the ranking.
     *
     * @param kind        FILE or ENTRY
     * @param id          a stable id (the file path, or the entry id)
     * @param scope       "user" / "project" / "local"
     * @param title       the display name (file name, or a short label)
     * @param text        the searchable text (manifest, or the entry content)
     * @param stamp       the recency reference (mtime / last update)
     * @param importance  the stored importance, or {@code null} when none
     *                    is recorded
     * @param payload     what to render into the prompt
     * @param accessCount the candidate's real access counter; {@code -1}
     *                    means the candidate has NO access signal at all
     *                    (a topic file), which is not the same as "never
     *                    accessed" ({@code 0})
     * @param textKnown   {@code false} when the candidate's TEXT COULD NOT
     *                    BE READ (a locked file, a vanished path). Then
     *                    the relevance is UNKNOWN, not zero — see
     *                    {@link #relevance}.
     */
    public record Candidate(
            Kind kind,
            String id,
            String scope,
            String title,
            String text,
            Instant stamp,
            Double importance,
            String payload,
            int accessCount,
            boolean textKnown) {

        public Candidate {
            if (kind == null) kind = Kind.FILE;
            if (id == null) id = "";
            if (scope == null) scope = "";
            if (title == null) title = "";
            if (text == null) text = "";
            if (payload == null) payload = "";
        }

        /**
         * The 9-component form: the text is known.
         *
         * <p>Kept so the existing call sites (and any caller outside this
         * package) keep compiling — a candidate that carries a text is
         * readable by definition.
         */
        public Candidate(Kind kind, String id, String scope, String title, String text,
                         Instant stamp, Double importance, String payload, int accessCount) {
            this(kind, id, scope, title, text, stamp, importance, payload, accessCount, true);
        }
    }

    /** The normalised factors and their weighted sum. */
    public record Factors(double relevance, double recency, double frequency,
                           double importance, double total) {}

    /** A candidate with its factors. */
    public record Ranked(Candidate candidate, Factors factors) {}

    private MemoryRanker() {}

    // ------------------------------------------------------------------
    // ranking
    // ------------------------------------------------------------------

    public static List<Ranked> rank(List<Candidate> pool, String query, List<String> recentTools) {
        return rank(pool, query, recentTools,
                DEFAULT_W_RELEVANCE, DEFAULT_W_RECENCY,
                DEFAULT_W_FREQUENCY, DEFAULT_W_IMPORTANCE);
    }

    /**
     * Rank the pool. The returned list is sorted by the weighted total,
     * descending.
     *
     * <p>★ TIES BREAK ON THE TITLE, NOT ON THE ID ★ the id of a
     * structured entry is a random UUID
     * ({@code FileBackedMemory.add} mints one), so an id tie-break
     * decides the order of two equally-scored memories by comparing a
     * path with a random string — a coin flip that changes with every
     * new memory. The title is the memory's own name, it does not
     * change between turns, and it means something to a reader. The
     * sort is stable, so two memories with the same title keep the
     * order they had in the pool.
     */
    public static List<Ranked> rank(List<Candidate> pool, String query, List<String> recentTools,
                                    double wRelevance, double wRecency,
                                    double wFrequency, double wImportance) {
        if (pool == null || pool.isEmpty()) return List.of();
        int n = pool.size();
        double[] relRaw = new double[n];
        double[] recRaw = new double[n];
        double[] freqRaw = new double[n];
        double[] impRaw = new double[n];
        Instant now = Instant.now();
        long maxAccess = 0;
        for (Candidate c : pool) {
            if (c.accessCount() > maxAccess) maxAccess = c.accessCount();
        }
        for (int i = 0; i < n; i++) {
            Candidate c = pool.get(i);
            relRaw[i] = relevance(c, query, recentTools);
            recRaw[i] = recency(c, now);
            impRaw[i] = c.importance() == null ? Double.NaN : c.importance();
            // ★ THE FREQUENCY SIGNAL ★ the entries' path already ranked by
            // the forgetting policy's composite, whose second term is the
            // access count. Dropping it here would make a memory that has
            // been used twenty times lose to a brand-new one — a
            // REGRESSION, not a redesign. A candidate with no access
            // signal at all (a topic file) is MISSING, not zero.
            freqRaw[i] = c.accessCount() < 0 ? Double.NaN
                    : (maxAccess <= 0 ? 0.0
                       : Math.log(1.0 + c.accessCount()) / Math.log(1.0 + maxAccess));
        }
        // relevance, recency and frequency are always present; importance
        // may be missing, and a missing value is imputed, not zero.
        // ★ RELEVANCE MAY BE MISSING TOO ★ a candidate whose text could
        // not be read scores NaN — imputed with the mean, so a locked
        // file is not pushed to the bottom of the list as if it were
        // about something else entirely.
        double[] rel = minMax(relRaw, true);
        double[] rec = minMax(recRaw, false);
        double[] freq = minMax(freqRaw, true);
        double[] imp = minMax(impRaw, true);
        double wsum = Math.max(1e-9, wRelevance + wRecency + wFrequency + wImportance);
        double wr = Math.max(0, wRelevance) / wsum;
        double wc = Math.max(0, wRecency) / wsum;
        double wf = Math.max(0, wFrequency) / wsum;
        double wi = Math.max(0, wImportance) / wsum;
        List<Ranked> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            double total = wr * rel[i] + wc * rec[i] + wf * freq[i] + wi * imp[i];
            out.add(new Ranked(pool.get(i),
                    new Factors(rel[i], rec[i], freq[i], imp[i], total)));
        }
        out.sort(Comparator.comparingDouble((Ranked r) -> r.factors().total()).reversed()
                .thenComparing(r -> r.candidate().title() == null ? "" : r.candidate().title()));
        return out;
    }

    /**
     * Min-max normalise one factor.
     *
     * @param imputeMissing when true, a missing (NaN) value receives the
     *                      mean of the present values instead of the
     *                      minimum
     */
    private static double[] minMax(double[] raw, boolean imputeMissing) {
        int n = raw.length;
        double[] out = new double[n];
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        int present = 0;
        for (double v : raw) {
            if (Double.isNaN(v)) continue;
            present++;
            if (v < min) min = v;
            if (v > max) max = v;
        }
        if (present == 0) {
            // no signal at all: the factor must not invent an ordering
            java.util.Arrays.fill(out, 1.0);
            return out;
        }
        boolean flat = (max - min) < FACTOR_EPS;
        double sum = 0;
        for (int i = 0; i < n; i++) {
            if (Double.isNaN(raw[i])) { out[i] = Double.NaN; continue; }
            out[i] = flat ? 1.0 : (raw[i] - min) / (max - min);
            sum += out[i];
        }
        if (imputeMissing) {
            double mean = sum / present;
            for (int i = 0; i < n; i++) if (Double.isNaN(out[i])) out[i] = mean;
        }
        return out;
    }

    /**
     * R419i: move the candidates whose title is in {@code titles} to the
     * front, keeping the relative order of the rest.
     *
     * <p>Used when the side-query LLM picked the memories that matter:
     * its picks are promoted instead of replacing the ranking, so the
     * unified list keeps its order for everything the LLM did not name.
     */
    public static List<Ranked> promote(List<Ranked> ranked, List<String> titles) {
        if (ranked == null || ranked.isEmpty() || titles == null || titles.isEmpty()) {
            return ranked == null ? List.of() : ranked;
        }
        java.util.Set<String> want = new java.util.HashSet<>(titles);
        List<Ranked> head = new ArrayList<>();
        List<Ranked> tail = new ArrayList<>();
        for (Ranked r : ranked) {
            if (want.contains(r.candidate().title())) head.add(r);
            else tail.add(r);
        }
        if (head.isEmpty()) return ranked;
        head.addAll(tail);
        return head;
    }

    // ------------------------------------------------------------------
    // rendering
    // ------------------------------------------------------------------

    /** Soft cap on the characters of one rendered entry. */
    private static final int MAX_ENTRY_CHARS = 2_000;

    /**
     * Render the selected candidates as ONE system-prompt section.
     *
     * <p>★ ONE SECTION, TWO SHAPES ★ a topic file gets a depth-2
     * header — the engine counts "## " headers to report how many
     * memory FILES were recalled, so a file must carry one. An entry
     * gets a "[scope] " prefix and NO depth-2 header: the R419c
     * contract is that a scored entry never adds a depth-2 header, or
     * it would be counted as a file.
     */
    public static String render(List<Ranked> selected) {
        if (selected == null || selected.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        sb.append("# Relevant memories (auto-recalled)\n");
        for (Ranked r : selected) {
            Candidate c = r.candidate();
            if (c.kind() == Kind.FILE) {
                sb.append("\n## ").append(c.title()).append("\n\n");
                sb.append(readFile(c.id(), c.text())).append("\n");
            } else {
                sb.append("\n[").append(c.scope()).append("] ");
                sb.append(truncate(c.payload())).append("\n");
            }
        }
        return sb.toString();
    }

    private static String readFile(String path, String fallback) {
        try {
            String s = java.nio.file.Files.readString(java.nio.file.Path.of(path));
            return truncate(s);
        } catch (Exception e) {
            return fallback == null ? "" : fallback;
        }
    }

    private static String truncate(String s) {
        if (s == null) return "";
        if (s.length() <= MAX_ENTRY_CHARS) return s;
        return s.substring(0, MAX_ENTRY_CHARS) + "…";
    }

    // ------------------------------------------------------------------
    // the three factors
    // ------------------------------------------------------------------

    /**
     * Relevance: how much of the query (and the recent tool names) shows
     * up in the candidate's own text.
     *
     * <p>★ AN UNREADABLE TEXT IS UNKNOWN, NOT IRRELEVANT ★ a topic file
     * whose text could not be read (a transient lock, a vanished path)
     * must not be scored as "this memory has nothing to do with the
     * question" — that is a claim the engine cannot make. It returns
     * NaN, which the normaliser IMPUTES with the mean of the candidates
     * that could be read, exactly like a missing importance.
     */
    static double relevance(Candidate c, String query, List<String> recentTools) {
        if (!c.textKnown()) {
            return Double.NaN;
        }
        StringBuilder hay = new StringBuilder();
        hay.append(c.title()).append('\n').append(c.text());
        String lowerHay = hay.toString().toLowerCase();
        double s = 0;
        for (Token tok : tokenize(query)) {
            s += countOccurrences(lowerHay, tok.text()) * tok.weight();
        }
        if (recentTools != null) {
            for (String t : recentTools) {
                if (t == null || t.isBlank()) continue;
                // a tool name appearing in the candidate is a strong signal
                if (lowerHay.contains(t.toLowerCase().trim())) s += 1.5;
            }
        }
        return s;
    }

    /** Recency: exponential decay on the candidate's own timestamp. */
    static double recency(Candidate c, Instant now) {
        if (c.stamp() == null) return 0.0;
        long deltaMs = Math.max(0, now.toEpochMilli() - c.stamp().toEpochMilli());
        return Math.exp(-((double) deltaMs / RECENCY_TAU_MS));
    }

    // ------------------------------------------------------------------
    // tokenising
    // ------------------------------------------------------------------

    /** a query token with its weight */
    private record Token(String text, double weight) {}

    private static final Pattern RUN = Pattern.compile("[\\p{IsHan}]+|[A-Za-z0-9_]+");

    /**
     * Split the query into matchable tokens.
     *
     * <p>Latin/digit runs of three characters or more are kept whole. A
     * Han run is kept as bigrams — a Chinese sentence has no spaces, so
     * the old {@code \W+} split produced nothing usable and the
     * relevance term was structurally zero for Chinese questions.
     */
    static List<Token> tokenize(String query) {
        List<Token> out = new ArrayList<>();
        if (query == null || query.isBlank()) return out;
        Matcher m = RUN.matcher(query.toLowerCase());
        while (m.find()) {
            String run = m.group();
            if (run.isEmpty()) continue;
            if (isHan(run.charAt(0))) {
                if (run.length() == 1) continue;
                if (run.length() == 2) {
                    out.add(new Token(run, 0.8));
                    continue;
                }
                for (int i = 0; i + 1 < run.length(); i++) {
                    out.add(new Token(run.substring(i, i + 2), 0.6));
                }
            } else {
                if (run.length() < 3) continue;
                out.add(new Token(run, 1.0));
            }
        }
        return out;
    }

    private static boolean isHan(char c) {
        return Character.UnicodeScript.of(c) == Character.UnicodeScript.HAN;
    }

    private static int countOccurrences(String hay, String needle) {
        if (needle == null || needle.isEmpty()) return 0;
        int n = 0;
        int idx = hay.indexOf(needle);
        while (idx >= 0) {
            n++;
            idx = hay.indexOf(needle, idx + needle.length());
        }
        return n;
    }
}
