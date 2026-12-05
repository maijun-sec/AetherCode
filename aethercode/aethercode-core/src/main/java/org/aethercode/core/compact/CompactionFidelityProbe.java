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

import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.Message;
import org.aethercode.core.stream.StreamEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * R419q (B6): a FIDELITY PROBE — the second-level gauge.
 *
 * <p>★ THE GAP ★ every counter this project has around compression
 * answers "how much was compressed" ({@code l5Compacts},
 * {@code lastCompactionTokens}, chars saved). <b>None of them answers
 * "did the right thing survive"</b> — so every additional compression
 * layer is currently unfalsifiable: a summary that reads beautifully
 * and dropped the one constraint the next turn needed looks exactly
 * like a good one in the metrics.
 *
 * <p>★ THE SHAPE ★ borrowed from SumOne (arXiv:2611.06445, preprint):
 * mask random blocks of the ORIGINAL history, ask a frozen
 * reconstructor to restore them <b>from the summary alone</b>, and
 * score the reconstruction against the ground truth (precision +
 * recall, minus a length penalty). SumOne uses that signal as a
 * <i>training</i> reward; here it is a <i>measurement</i> — the same
 * machinery, pointed at the question "is this summary faithful?".
 *
 * <p>★ WHY THE SCORE IS DETERMINISTIC ★ the model is only the
 * RECONSTRUCTOR. Masking, the prompt, the token overlap and the
 * length penalty are all plain code, so the number that gates
 * anything is reproducible: the same summary and the same history
 * always produce the same blocks and the same arithmetic. A gauge
 * whose value moves when the model is in a different mood is not a
 * gauge.
 *
 * <p>★ WHY THE PROBE IS NOT ON THE HOT PATH ★ it costs one model
 * call. It is opt-in (see the engine's {@code setFidelityProbe}) and
 * can also be run on demand against a stored snapshot.
 */
public final class CompactionFidelityProbe {

    /** How the hidden turns are restored. */
    @FunctionalInterface
    public interface Reconstructor {
        /**
         * @param prompt the reconstruction prompt (summary + the list
         *               of hidden turns)
         * @return the restored turns, or {@code null}/empty when the
         *         model could not restore them
         */
        String reconstruct(String prompt);
    }

    /**
     * The masked view of the original history: what was hidden, and
     * the ground truth behind the holes.
     *
     * @param groundTruth the hidden turns' text, joined
     * @param roles       the role of each hidden turn
     * @param indexes     the index of each hidden turn in the original
     *                    list
     */
    public record Masked(String groundTruth, List<String> roles, List<Integer> indexes) {
        public Masked {
            groundTruth = groundTruth == null ? "" : groundTruth;
            roles = roles == null ? List.of() : List.copyOf(roles);
            indexes = indexes == null ? List.of() : List.copyOf(indexes);
        }

        /** how many turns were hidden */
        public int blocks() { return roles.size(); }
    }

    /**
     * The probe's verdict.
     *
     * @param ran                whether the probe actually ran
     * @param score              the headline number ∈ [0,1]
     * @param precision          share of the reconstructed tokens that
     *                           are really in the hidden text
     * @param recall             share of the hidden tokens that were
     *                           reconstructed
     * @param lengthPenalty      how much longer the reconstruction was
     *                           than the truth (0 when it was not
     *                           longer)
     * @param maskedBlocks       how many turns were hidden
     * @param referenceTokens    token count of the hidden text
     * @param reconstructedTokens token count of the reconstruction
     * @param error              why it did not run, when it did not
     */
    public record Result(boolean ran, double score, double precision, double recall,
                          double lengthPenalty, int maskedBlocks, int referenceTokens,
                          int reconstructedTokens, String error) {
        public Result {
            score = clamp01(score);
            precision = clamp01(precision);
            recall = clamp01(recall);
            lengthPenalty = Math.max(0, lengthPenalty);
        }

        /** A probe that did not run — carries the reason, not a fake number. */
        public static Result notRun(String error) {
            return new Result(false, 0, 0, 0, 0, 0, 0, 0,
                    error == null ? "not run" : error);
        }

        /** the JSON-RPC shape */
        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("ran", ran);
            m.put("score", score);
            m.put("precision", precision);
            m.put("recall", recall);
            m.put("lengthPenalty", lengthPenalty);
            m.put("maskedBlocks", maskedBlocks);
            m.put("referenceTokens", referenceTokens);
            m.put("reconstructedTokens", reconstructedTokens);
            m.put("error", error == null ? "" : error);
            return m;
        }
    }

    /** How many turns are hidden by default. */
    public static final int DEFAULT_BLOCKS = 3;
    /** The hard ceiling — a probe that hides everything proves nothing. */
    public static final int MAX_BLOCKS = 16;
    /**
     * How much a padded reconstruction is charged.
     *
     * <p>The penalty is the EXCESS length relative to the truth,
     * capped at one full "worth of the truth" and then weighted. It
     * has to be bounded: an unbounded penalty (the raw ratio) turns
     * a reconstruction that DID recover the content but said it
     * verbosely into a zero, which would make the gauge unable to
     * tell "wrong" from "wordy".
     */
    public static final double LENGTH_PENALTY_WEIGHT = 0.25;

    private final int defaultBlocks;

    public CompactionFidelityProbe() { this(DEFAULT_BLOCKS); }

    public CompactionFidelityProbe(int defaultBlocks) {
        this.defaultBlocks = Math.max(1, Math.min(MAX_BLOCKS, defaultBlocks));
    }

    public int defaultBlocks() { return defaultBlocks; }

    /** Probe with the default block count and a content-derived seed. */
    public Result probe(String summary, List<Message> original, Reconstructor reconstructor) {
        return probe(summary, original, defaultBlocks, seedFor(summary, original), reconstructor);
    }

    /**
     * Run the probe.
     *
     * @param summary        the summary that replaced the original
     * @param original       the original history
     * @param blocks         how many turns to hide (≤ 0 ⇒ default)
     * @param seed           the masking seed — the same seed hides the
     *                      same turns, so a probe is reproducible
     * @param reconstructor  the frozen reconstructor
     */
    public Result probe(String summary, List<Message> original, int blocks, long seed,
                         Reconstructor reconstructor) {
        if (reconstructor == null) return Result.notRun("no reconstructor wired");
        if (original == null || original.isEmpty()) return Result.notRun("no original history");
        int n = blocks <= 0 ? defaultBlocks : Math.min(blocks, MAX_BLOCKS);
        Masked masked = mask(original, n, seed);
        if (masked.blocks() == 0) return Result.notRun("nothing to mask");
        String prompt = buildPrompt(summary, masked);
        String reconstruction;
        try {
            reconstruction = reconstructor.reconstruct(prompt);
        } catch (Exception e) {
            return Result.notRun("reconstructor failed: " + e.getMessage());
        }
        if (reconstruction == null || reconstruction.isBlank()) {
            return Result.notRun("reconstructor returned nothing");
        }
        String cleaned = stripMarkers(reconstruction);
        List<String> ref = tokenize(masked.groundTruth());
        List<String> got = tokenize(cleaned);
        double precision = got.isEmpty() ? 0 : overlap(ref, got) / (double) got.size();
        double recall = ref.isEmpty() ? 0 : overlap(ref, got) / (double) ref.size();
        double lengthPenalty = lengthPenalty(got.size(), ref.size());
        // Same shape as the paper's reward (precision + recall minus a
        // length penalty), halved so the result lands in [0,1].
        double score = clamp01(0.5 * (precision + recall) - lengthPenalty);
        return new Result(true, score, precision, recall, lengthPenalty,
                masked.blocks(), ref.size(), got.size(), null);
    }

    /**
     * Hide {@code blocks} turns of the original history.
     *
     * <p>★ DETERMINISTIC ★ the turns are chosen with a seeded
     * {@link Random}, so the same (history, seed) pair always hides
     * the same turns — a probe whose sample moved between runs could
     * not tell a good summary from a bad one.
     */
    public static Masked mask(List<Message> messages, int blocks, long seed) {
        if (messages == null || messages.isEmpty()) return new Masked("", List.of(), List.of());
        List<Integer> candidates = new ArrayList<>();
        for (int i = 0; i < messages.size(); i++) {
            if (messages.get(i) != null) candidates.add(i);
        }
        int n = Math.min(Math.max(0, blocks), candidates.size());
        if (n == 0) return new Masked("", List.of(), List.of());
        List<Integer> shuffled = new ArrayList<>(candidates);
        Collections.shuffle(shuffled, new Random(seed));
        List<Integer> picked = new ArrayList<>(shuffled.subList(0, n));
        // Number the hidden turns in the order they appeared, so the
        // reconstructor sees a chronological list.
        picked.sort(Integer::compareTo);
        List<String> roles = new ArrayList<>();
        StringBuilder truth = new StringBuilder();
        for (int idx : picked) {
            Message m = messages.get(idx);
            roles.add(m.role() == null ? "unknown" : m.role().name().toLowerCase());
            if (truth.length() > 0) truth.append('\n');
            truth.append(m.textContent());
        }
        return new Masked(truth.toString(), roles, picked);
    }

    /**
     * The reconstruction prompt.
     *
     * <p>★ THE SUMMARY ALONE ★ the reconstructor sees the summary and
     * the NUMBER and ROLE of the hidden turns — and nothing else. The
     * visible turns are not shown on purpose: if they were, the probe
     * would measure "can the model copy from its neighbours" instead
     * of "did the summary keep the information".
     */
    public static String buildPrompt(String summary, Masked masked) {
        StringBuilder sb = new StringBuilder();
        sb.append("Below is a summary of a conversation. ").append(masked.blocks())
          .append(" turn(s) of the original conversation were removed.\n");
        sb.append("Your task: restore each removed turn using ONLY the summary.\n");
        sb.append("For each turn, output a line that starts with \"[BLOCK k]\" ")
          .append("(k = 1..").append(masked.blocks())
          .append(") followed by the restored text of that turn.\n");
        sb.append("If the summary does not carry the information, write \"[BLOCK k] UNKNOWN\" ")
          .append("and nothing else. Do not invent content the summary does not support.\n\n");
        sb.append("SUMMARY:\n").append(summary == null ? "" : summary).append("\n\n");
        sb.append("REMOVED TURNS:\n");
        for (int i = 0; i < masked.roles().size(); i++) {
            sb.append(i + 1).append(". role=").append(masked.roles().get(i)).append('\n');
        }
        return sb.toString();
    }

    /**
     * Score a reconstruction against the ground truth.
     *
     * <p>Token overlap (multiset), so a reconstruction that repeats
     * one word many times does not get credit for it. The length
     * penalty charges for padding: a reconstruction longer than the
     * truth is paying for the words it made up.
     */
    public static double score(String reconstruction, String groundTruth) {
        List<String> ref = tokenize(groundTruth);
        List<String> got = tokenize(stripMarkers(reconstruction));
        if (ref.isEmpty() && got.isEmpty()) return 0;
        double precision = got.isEmpty() ? 0 : overlap(ref, got) / (double) got.size();
        double recall = ref.isEmpty() ? 0 : overlap(ref, got) / (double) ref.size();
        double lengthPenalty = lengthPenalty(got.size(), ref.size());
        return clamp01(0.5 * (precision + recall) - lengthPenalty);
    }

    /**
     * The length penalty: how much longer the reconstruction was than
     * the truth, as a fraction of the truth, capped and weighted.
     */
    static double lengthPenalty(int reconstructedTokens, int referenceTokens) {
        if (referenceTokens <= 0) return 0;
        double excess = (reconstructedTokens - referenceTokens) / (double) referenceTokens;
        return LENGTH_PENALTY_WEIGHT * Math.min(1.0, Math.max(0.0, excess));
    }

    /**
     * A reconstructor backed by a chat client.
     *
     * <p>★ THE MODEL IS ONLY THE RECONSTRUCTOR ★ the model never
     * sees the hidden text, so it cannot copy the answer — it can
     * only recall what the summary kept.
     */
    public static Reconstructor chatClientReconstructor(ChatClient client) {
        if (client == null) return prompt -> null;
        return prompt -> {
            List<Message> req = new ArrayList<>();
            req.add(Message.userText(prompt));
            StringBuilder out = new StringBuilder();
            try (java.util.stream.Stream<StreamEvent> stream = client.stream(
                    req,
                    "You restore conversation turns that were removed from the "
                    + "original transcript, using only the summary provided. "
                    + "Be literal. If the summary does not carry the "
                    + "information, answer UNKNOWN.",
                    List.of())) {
                for (Iterator<StreamEvent> it = stream.iterator(); it.hasNext(); ) {
                    StreamEvent ev = it.next();
                    if (ev instanceof StreamEvent.TextDelta td) out.append(td.text());
                    else if (ev instanceof StreamEvent.RunEnd) break;
                }
            }
            return out.toString();
        };
    }

    /**
     * Remove the scaffolding ("[BLOCK k]") from a reconstruction.
     *
     * <p>★ THE MARKER AND THE CONTENT SHARE A LINE ★ the prompt asks
     * for "{@code [BLOCK k]} followed by the restored text", so the
     * marker is a PREFIX, not a whole line: dropping the line would
     * drop the content with it and every reconstruction would score
     * zero. A line that carries nothing but the marker is dropped.
     */
    static String stripMarkers(String text) {
        if (text == null || text.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (String line : text.split("\\R")) {
            String t = line.trim();
            if (t.toUpperCase(java.util.Locale.ROOT).startsWith("[BLOCK")) {
                int close = t.indexOf(']');
                String rest = close >= 0 ? t.substring(close + 1).trim() : "";
                if (rest.isEmpty()) continue;
                sb.append(rest).append('\n');
                continue;
            }
            sb.append(line).append('\n');
        }
        return sb.toString();
    }

    /**
     * Split text into comparable tokens.
     *
     * <p>Latin/digit runs are one token; every CJK character is its
     * own token — the project's transcripts mix both, and a
     * whitespace split would treat a whole Chinese sentence as one
     * unmatchable token.
     */
    static List<String> tokenize(String text) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isEmpty()) return out;
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (isCjk(c)) {
                if (cur.length() > 0) { out.add(cur.toString()); cur.setLength(0); }
                out.add(String.valueOf(c));
            } else if (Character.isLetterOrDigit(c)) {
                cur.append(Character.toLowerCase(c));
            } else {
                if (cur.length() > 0) { out.add(cur.toString()); cur.setLength(0); }
            }
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }

    /** The size of the multiset intersection of {@code ref} and {@code got}. */
    static int overlap(List<String> ref, List<String> got) {
        Map<String, Integer> pool = new HashMap<>();
        for (String t : ref) pool.merge(t, 1, Integer::sum);
        int hit = 0;
        for (String t : got) {
            Integer n = pool.get(t);
            if (n != null && n > 0) { hit++; pool.put(t, n - 1); }
        }
        return hit;
    }

    /**
     * A seed derived from the content, so the same compression always
     * hides the same turns without the caller having to pick one.
     */
    public static long seedFor(String summary, List<Message> original) {
        long h = 1125899906842597L;
        if (summary != null) h = 31 * h + summary.hashCode();
        if (original != null) {
            for (Message m : original) {
                if (m == null) continue;
                h = 31 * h + m.textContent().hashCode();
            }
        }
        return h;
    }

    private static boolean isCjk(char c) {
        return (c >= 0x4E00 && c <= 0x9FFF)     // CJK unified
            || (c >= 0x3400 && c <= 0x4DBF)     // extension A
            || (c >= 0xF900 && c <= 0xFAFF)     // compatibility
            || (c >= 0x3040 && c <= 0x30FF)     // kana
            || (c >= 0xAC00 && c <= 0xD7AF);    // hangul
    }

    private static double clamp01(double v) {
        if (Double.isNaN(v)) return 0;
        if (v < 0) return 0;
        if (v > 1) return 1;
        return v;
    }
}
