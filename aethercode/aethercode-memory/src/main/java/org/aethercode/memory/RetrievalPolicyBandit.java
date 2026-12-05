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

import org.aethercode.memory.bandit.RetrievalBandit;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * R419o (B5): the retrieval bandit, ARMED.
 *
 * <h2>★ THE DEFECT THIS FIXES ★</h2>
 * <p>{@link RetrievalBandit} implemented the AEL loop exactly
 * (arXiv:2604.21725: Beta(1,1) prior, Thompson sampling per episode,
 * Beta update on the reward) — and had <b>zero production construction
 * sites</b>. It was a paper-compat sketch: the class could pick an
 * arm, but nothing in the recall path ever asked it which arm to use,
 * so no arm was ever exercised and no posterior was ever updated.
 *
 * <h2>★ WHAT IT DOES NOW ★</h2>
 * <p>Every recall episode, the bandit picks a <b>retrieval strategy</b>
 * and the engine ranks the memory pool with it:
 * <ul>
 *   <li>{@link Arm#UNIFIED} — the incumbent: relevance + recency +
 *       frequency + importance (R419i's four-factor ranking).</li>
 *   <li>{@link Arm#LEXICAL} — relevance only.</li>
 *   <li>{@link Arm#RECENCY} — recency only.</li>
 *   <li>{@link Arm#SIDE_QUERY} — the unified ranking plus the
 *       side-query LLM's picks promoted to the front (the side query
 *       only runs when the pool is big enough to be worth asking
 *       about, so this arm falls back to the unified ranking
 *       otherwise).</li>
 * </ul>
 * <p>★ THE INCUMBENT IS IN THE POOL ★ the arm pool deliberately
 * contains the ranking the engine used before the bandit existed. A
 * pool without it would let the bandit converge to "lexical" and
 * silently drop the recency / frequency / importance factors that
 * R419i added — the bandit would be improving a metric, not the
 * product.
 *
 * <h2>★ THE REWARD, AND WHAT IT IS NOT ★</h2>
 * <p>The reward is <b>1 when the selection the model actually saw
 * contains at least one candidate that mentions the query</b> (a
 * non-zero lexical relevance), 0 otherwise. It is measured on the
 * REAL selection — the list the engine handed to the model — not on a
 * proxy, and it is arm-dependent: an arm that ranks by recency alone
 * regularly misses the one memory that mentions the query, while a
 * relevance-weighted arm usually finds it.
 *
 * <p><b>It is a retrieval-level reward, not task success.</b> A real
 * task-success reward needs a verifier for the whole turn, which
 * AetherCode still does not have (the acceptance-criteria work of R419l
 * writes the criteria down but does not judge them). The honest
 * consequence: this reward is <b>biased towards the arms that weight
 * relevance</b>, so the bandit converges towards them — which is the
 * correct behaviour for a bandit, but it means the bandit cannot be
 * trusted to discover that a completely different strategy is better
 * for a class of queries this reward cannot see.
 *
 * <h2>★ NO SIGNAL ⇒ NO EPISODE ★</h2>
 * <p>If NO candidate in the pool mentions the query, the episode
 * carries no information: every arm would score 0, and feeding those
 * zeros to the posterior would be indistinguishable from saying
 * "every arm is bad". In that case the bandit is <b>not consulted at
 * all</b> and the unified ranking is used. A constant signal is worse
 * than no signal.
 */
public final class RetrievalPolicyBandit {

    /** The retrieval strategies the bandit chooses between. */
    public enum Arm {
        /** the incumbent four-factor ranking (R419i). */
        UNIFIED,
        /** relevance only. */
        LEXICAL,
        /** recency only. */
        RECENCY,
        /** the unified ranking plus the side-query LLM's picks on top. */
        SIDE_QUERY
    }

    /**
     * The side-query disambiguator. It is asked for the memory files
     * that matter for the current question; an empty answer means
     * "could not decide" and the caller keeps its own ranking.
     */
    public interface SidePicker {
        List<String> pick(String query, List<MemoryRanker.Ranked> ranked);
    }

    /**
     * One recall episode.
     *
     * @param arm the arm the bandit chose; {@code null} when no
     *   episode was opened (empty pool, or no signal to learn from)
     * @param ranked the ranking the engine must use
     * @param episode whether this is a learnable episode
     */
    public record Selection(Arm arm, List<MemoryRanker.Ranked> ranked, boolean episode) {
        public Selection {
            if (ranked == null) ranked = List.of();
        }
    }

    private final RetrievalBandit bandit;
    private final Map<Arm, RetrievalBandit.Arm> arms = new EnumMap<>(Arm.class);
    private final Map<Arm, AtomicInteger> armEpisodes = new EnumMap<>(Arm.class);

    public RetrievalPolicyBandit() {
        this(new Random());
    }

    public RetrievalPolicyBandit(Random rng) {
        List<RetrievalBandit.Arm> raw = new ArrayList<>();
        for (Arm a : Arm.values()) {
            RetrievalBandit.Arm r = new RetrievalBandit.Arm(a.name());
            arms.put(a, r);
            armEpisodes.put(a, new AtomicInteger());
            raw.add(r);
        }
        this.bandit = new RetrievalBandit(raw, RetrievalBandit.BINARY, rng);
    }

    /** the underlying bandit (for tests and for the episode history). */
    public RetrievalBandit bandit() { return bandit; }

    /** how many episodes have been learned from. */
    public int episodesRecorded() { return bandit.episodesRecorded(); }

    /** how many episodes each arm has run. */
    public int armEpisodes(Arm arm) {
        AtomicInteger c = armEpisodes.get(arm);
        return c == null ? 0 : c.get();
    }

    /** the posterior mean success rate of an arm. */
    public double posteriorMean(Arm arm) {
        RetrievalBandit.Arm r = arms.get(arm);
        return r == null ? 0.0 : bandit.estimatedSuccessRate(r);
    }

    /** a one-line summary for the logs. */
    public String statsLine() {
        StringBuilder sb = new StringBuilder("episodes=").append(episodesRecorded());
        for (Arm a : Arm.values()) {
            sb.append(' ').append(a.name()).append('=')
              .append(armEpisodes(a)).append('/')
              .append(String.format(java.util.Locale.ROOT, "%.2f", posteriorMean(a)));
        }
        return sb.toString();
    }

    /**
     * Pick an arm and rank the pool with it.
     *
     * @param pool the candidates (topic files + structured entries)
     * @param query the user's current input
     * @param recentTools the tool names used recently (a relevance signal)
     * @param sidePicker the side-query disambiguator; may be {@code null}
     * @return the arm that was used and the ranking to use
     */
    public Selection rank(List<MemoryRanker.Candidate> pool, String query,
                          List<String> recentTools, SidePicker sidePicker) {
        if (pool == null || pool.isEmpty()) {
            return new Selection(null, List.of(), false);
        }
        // ★ NO SIGNAL ⇒ NO EPISODE ★ if nothing in the pool mentions
        // the query, every arm would score 0 and the posterior would
        // learn nothing. Use the incumbent ranking and leave the bandit
        // alone.
        if (!anyRelevant(pool, query, recentTools)) {
            return new Selection(null,
                    MemoryRanker.rank(pool, query, recentTools), false);
        }
        Arm arm = armOf(bandit.selectArm());
        List<MemoryRanker.Ranked> ranked =
                rankWithArm(arm, pool, query, recentTools, sidePicker);
        return new Selection(arm, ranked, true);
    }

    /**
     * Rank the pool with a SPECIFIC arm.
     *
     * <p>Used by the bandit's own {@link #rank} and available to callers
     * that want a deterministic strategy (and to the tests, which must
     * be able to pin one arm's behaviour without depending on the
     * sampler's luck).
     */
    public List<MemoryRanker.Ranked> rankWithArm(Arm arm, List<MemoryRanker.Candidate> pool,
                                                  String query, List<String> recentTools,
                                                  SidePicker sidePicker) {
        if (pool == null || pool.isEmpty()) return List.of();
        List<MemoryRanker.Ranked> ranked = rankWith(arm, pool, query, recentTools);
        if (arm == Arm.SIDE_QUERY && sidePicker != null) {
            List<String> picked = sidePicker.pick(query, ranked);
            if (picked != null && !picked.isEmpty()) {
                ranked = MemoryRanker.promote(ranked, picked);
            }
        }
        return ranked;
    }

    /**
     * Report the outcome of the episode and update the posterior.
     *
     * @param selection the episode opened by {@link #rank}
     * @param selected the selection the model ACTUALLY saw (the
     *   engine's own selection, not a proxy)
     * @param query the user's current input
     * @param recentTools the tool names used recently
     */
    public void observe(Selection selection, List<MemoryRanker.Ranked> selected,
                        String query, List<String> recentTools) {
        if (selection == null || !selection.episode() || selection.arm() == null) return;
        boolean hit = false;
        if (selected != null) {
            for (MemoryRanker.Ranked r : selected) {
                if (MemoryRanker.relevance(r.candidate(), query, recentTools) > 0) {
                    hit = true;
                    break;
                }
            }
        }
        RetrievalBandit.Arm raw = arms.get(selection.arm());
        if (raw == null) return;
        bandit.update(raw, hit);
        armEpisodes.get(selection.arm()).incrementAndGet();
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private static boolean anyRelevant(List<MemoryRanker.Candidate> pool, String query,
                                        List<String> recentTools) {
        for (MemoryRanker.Candidate c : pool) {
            if (MemoryRanker.relevance(c, query, recentTools) > 0) return true;
        }
        return false;
    }

    private static List<MemoryRanker.Ranked> rankWith(Arm arm,
                                                      List<MemoryRanker.Candidate> pool,
                                                      String query,
                                                      List<String> recentTools) {
        switch (arm) {
            case LEXICAL:
                return MemoryRanker.rank(pool, query, recentTools, 1.0, 0.0, 0.0, 0.0);
            case RECENCY:
                return MemoryRanker.rank(pool, query, recentTools, 0.0, 1.0, 0.0, 0.0);
            case UNIFIED:
            case SIDE_QUERY:
            default:
                return MemoryRanker.rank(pool, query, recentTools);
        }
    }

    private Arm armOf(RetrievalBandit.Arm raw) {
        for (Map.Entry<Arm, RetrievalBandit.Arm> e : arms.entrySet()) {
            if (e.getValue().name().equals(raw.name())) return e.getKey();
        }
        return Arm.UNIFIED;
    }
}
