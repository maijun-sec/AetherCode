package org.aethercode.memory;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * R504: THE GAUGE FOR MEMORY RECALL.
 *
 * <p>★ WHY THIS CLASS EXISTS ★ the repository has a whole culture of
 * gauges -- {@link org.aethercode.core.metrics.MetricsCollector} counts,
 * the decomposition gauges score, {@code CompactionFidelityProbe} asks
 * "was the right thing kept".  Memory RECALL had none of them: the only
 * thing the codebase offered was a TRUNCATION ({@code topK}, {@code
 * recall(query, topK)}), which is not a measurement -- it says how many
 * items came back, never how many of them were the RIGHT ones.  The
 * peer blog's gap analysis measured the absence literally: {@code NDCG},
 * {@code ndcg}, {@code Recall@}, {@code recallAt}, {@code recall_at},
 * {@code recallK} and {@code precisionAt} have ZERO hits in the
 * production sources.  This class is the answer to that measurement.
 *
 * <p>★ A METRIC WITHOUT GROUND TRUTH IS NOT A GAUGE ★ so the ground
 * truth travels with the case: a {@link Case} names the query AND the
 * ids that SHOULD come back.  Without them there is nothing to score,
 * and a case with an empty relevance set is rejected rather than scored
 * as zero -- "we looked for nothing and found nothing" is not a
 * measurement.
 *
 * <p>★ WHY THE RETRIEVER IS AN INTERFACE ★ the metric has to be
 * computable against the retrieval path that actually runs, and that
 * path lives in the SDK (the engine owns the memory dirs, the lifecycle
 * and the ranking).  Keeping the metric here and the retrieval behind
 * {@link Retriever} means the arithmetic can be tested without a disk,
 * a store, or a model -- and the engine can measure ITS OWN chain rather
 * than a copy of it.
 *
 * <p>★ THE TWO METRICS ANSWER DIFFERENT QUESTIONS ★ {@code Recall@k}
 * asks "did the right thing come back at all"; {@code NDCG@k} asks
 * "did it come back EARLY".  A retrieval that finds the right memory
 * at rank 9 of 10 has Recall@10 = 1.0 and NDCG@10 far below 1.0, and
 * only the second number says the model had to read past eight wrong
 * memories first.
 */
public final class MemoryRecallGauge {

    /** The default {@code k}: how many candidates the probe looks at. */
    public static final int DEFAULT_K = 5;

    /**
     * One labelled query.
     *
     * @param id          a stable name for the case (the report echoes it
     *                    back, so the caller can tell two cases apart)
     * @param query       the query the retrieval is asked
     * @param relevantIds the candidate ids that SHOULD come back -- the
     *                    ground truth
     */
    public record Case(String id, String query, List<String> relevantIds) {
        public Case {
            if (id == null) id = "";
            if (query == null) query = "";
            if (relevantIds == null) relevantIds = List.of();
        }
    }

    /**
     * The measurement of one case at one {@code k}.
     *
     * @param id       the case id
     * @param query    the query
     * @param k        the cut-off this measurement was taken at
     * @param retrieved how many candidates the retriever actually returned
     *                  (it may return fewer than {@code k})
     * @param relevant how many ids the case declares as relevant
     * @param hits     how many of the top {@code k} were relevant
     * @param recall   {@code hits / relevant}
     * @param ndcg     the normalised discounted cumulative gain
     * @param rankedIds the ids the retriever returned, best first
     */
    public record CaseResult(String id, String query, int k, int retrieved,
                             int relevant, int hits, double recall, double ndcg,
                             List<String> rankedIds) {}

    /**
     * The aggregate over the cases.
     *
     * <p>★ MACRO, NOT MICRO ★ the aggregate is the MEAN of the per-case
     * numbers, not the ratio of the summed hits: a micro average would
     * let one easy case carry a hard case, and the whole point of the
     * gauge is to make a hard case visible.
     *
     * @param k          the cut-off
     * @param cases      how many cases were measured
     * @param macroRecall the mean Recall@k
     * @param macroNdcg  the mean NDCG@k
     * @param perCase    the per-case numbers
     */
    public record Result(int k, int cases, double macroRecall, double macroNdcg,
                         List<CaseResult> perCase) {}

    /**
     * What actually retrieves.
     *
     * <p>★ THE CONTRACT ★ return the candidate ids, BEST FIRST, and stop
     * at {@code k} (returning fewer is allowed -- the gauge records how
     * many came back).  The ids are the ones the caller labelled, i.e.
     * {@link MemoryRanker.Candidate#id()}.
     */
    @FunctionalInterface
    public interface Retriever {
        List<String> retrieve(String query, int k);
    }

    private MemoryRecallGauge() {}

    /**
     * Measure every case against the retriever.
     *
     * @param cases     the labelled cases -- at least one
     * @param k         the cut-off; {@code <= 0} means {@link #DEFAULT_K}
     * @param retriever the retrieval path to measure
     * @return the per-case numbers and their aggregate
     * @throws IllegalArgumentException when a case carries no ground
     *         truth -- a case without relevant ids cannot be measured,
     *         and scoring it as zero would hide that
     */
    public static Result measure(List<Case> cases, int k, Retriever retriever) {
        if (cases == null || cases.isEmpty()) {
            throw new IllegalArgumentException("the probe needs at least one case");
        }
        if (retriever == null) {
            throw new IllegalArgumentException("the probe needs a retriever");
        }
        int cut = k <= 0 ? DEFAULT_K : k;
        List<CaseResult> perCase = new ArrayList<>(cases.size());
        double sumRecall = 0.0;
        double sumNdcg = 0.0;
        for (int i = 0; i < cases.size(); i++) {
            Case c = cases.get(i);
            if (c.query().isBlank()) {
                throw new IllegalArgumentException(
                        "case " + i + " has no query");
            }
            if (c.relevantIds().isEmpty()) {
                throw new IllegalArgumentException(
                        "case " + i + " (" + c.id() + ") has no relevant ids -- "
                        + "a case without ground truth cannot be measured");
            }
            Set<String> relevant = new LinkedHashSet<>(c.relevantIds());
            List<String> ranked = retriever.retrieve(c.query(), cut);
            if (ranked == null) ranked = List.of();
            // ★ ONE COUNT, TWO USERS ★ the hit count and the recall
            // ratio must come from the SAME counting rule, or the
            // report says "3 hits" next to "recall 1.0" and the reader
            // has to guess which one is wrong.
            int hits = hitsAt(ranked, relevant, cut);
            double recall = recallAt(ranked, relevant, cut);
            double ndcg = ndcgAt(ranked, relevant, cut);
            perCase.add(new CaseResult(c.id(), c.query(), cut, ranked.size(),
                    relevant.size(), hits, recall, ndcg, List.copyOf(ranked)));
            sumRecall += recall;
            sumNdcg += ndcg;
        }
        int n = perCase.size();
        return new Result(cut, n, sumRecall / n, sumNdcg / n, List.copyOf(perCase));
    }

    /**
     * {@code Recall@k}: the share of the relevant ids that came back
     * within the top {@code k}.
     *
     * @param rankedIds  the retrieved ids, best first
     * @param relevantIds the ground truth
     * @param k          the cut-off
     * @return 0.0 when nothing relevant came back, 1.0 when all of it did
     */
    public static double recallAt(List<String> rankedIds, Set<String> relevantIds, int k) {
        if (relevantIds == null || relevantIds.isEmpty()) return 0.0;
        int cut = k <= 0 ? DEFAULT_K : k;
        return (double) hitsAt(rankedIds, relevantIds, cut) / relevantIds.size();
    }

    /**
     * How many of the top {@code k} were relevant -- each id counted
     * ONCE, even when the retriever returns it twice.
     *
     * <p>★ WHY THE DEDUP ★ a retriever that returns the same id twice
     * must not make a case look better than it is: "the right memory
     * came back" is a fact about the SET, not about the list's length.
     *
     * @param rankedIds   the retrieved ids, best first
     * @param relevantIds the ground truth
     * @param k           the cut-off
     * @return the number of distinct relevant ids inside the cut-off
     */
    public static int hitsAt(List<String> rankedIds, Set<String> relevantIds, int k) {
        if (relevantIds == null || relevantIds.isEmpty()) return 0;
        int cut = k <= 0 ? DEFAULT_K : k;
        int hits = 0;
        Set<String> seen = new LinkedHashSet<>();
        for (int i = 0; i < rankedIds.size() && i < cut; i++) {
            String id = rankedIds.get(i);
            if (!seen.add(id)) continue;
            if (relevantIds.contains(id)) hits++;
        }
        return hits;
    }

    /**
     * {@code NDCG@k} with binary relevance.
     *
     * <p>★ THE POSITION IS THE POINT ★ the gain of the hit at rank
     * {@code i} is discounted by {@code log2(i + 1)}, so a hit at rank 1
     * counts far more than the same hit at rank 10, and the score is
     * normalised by the ideal ordering (all the relevant ids first).
     *
     * @param rankedIds   the retrieved ids, best first
     * @param relevantIds the ground truth
     * @param k           the cut-off
     * @return 0.0 .. 1.0
     */
    public static double ndcgAt(List<String> rankedIds, Set<String> relevantIds, int k) {
        if (relevantIds == null || relevantIds.isEmpty()) return 0.0;
        int cut = k <= 0 ? DEFAULT_K : k;
        double dcg = 0.0;
        Set<String> seen = new LinkedHashSet<>();
        for (int i = 0; i < rankedIds.size() && i < cut; i++) {
            String id = rankedIds.get(i);
            if (!seen.add(id)) continue;
            if (!relevantIds.contains(id)) continue;
            dcg += 1.0 / (Math.log(i + 2) / Math.log(2));
        }
        int ideal = Math.min(cut, relevantIds.size());
        double idcg = 0.0;
        for (int i = 0; i < ideal; i++) {
            idcg += 1.0 / (Math.log(i + 2) / Math.log(2));
        }
        if (idcg <= 0.0) return 0.0;
        return dcg / idcg;
    }
}
