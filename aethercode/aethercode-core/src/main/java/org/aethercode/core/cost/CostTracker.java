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

package org.aethercode.core.cost;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * token + cost tracker. Modelled on the TS {@code src/cost-tracker.ts}.
 *
 * <p>Two pieces of state, both atomic so concurrent LLM streams can record safely:
 *
 * <ul>
 *   <li>per-model cumulative input / output token counts</li>
 *   <li>per-model cumulative USD cost, derived from a configurable price table</li>
 * </ul>
 *
 * <p>The default price table covers the Anthropic Claude 3 / 3.5 / 4 family; callers
 * can override via {@link #setPrice(String, double, double)}. Prices are in USD per
 * 1,000 tokens (input, output).
 */
public class CostTracker {

    public record Usage(int inputTokens, int outputTokens) {
        public Usage { if (inputTokens < 0) inputTokens = 0; if (outputTokens < 0) outputTokens = 0; }
        public int total() { return inputTokens + outputTokens; }
    }

    public record ModelUsage(long inputTokens, long outputTokens, double costUsd) {
        public long totalTokens() { return inputTokens + outputTokens; }
    }

    public record Summary(long totalInput, long totalOutput, double totalCostUsd, Map<String, ModelUsage> byModel) {}

    private final Map<String, double[]> priceTable = new LinkedHashMap<>(); // [inputPer1k, outputPer1k]
    private final Map<String, AtomicLong> input = new LinkedHashMap<>();
    private final Map<String, AtomicLong> output = new LinkedHashMap<>();
    private final AtomicLong totalInput = new AtomicLong();
    private final AtomicLong totalOutput = new AtomicLong();

    /** R379: bucket key for usage recorded before a session id
     *  was known (the daemon's boot window, before the first
     *  query reaches the engine). It is a REAL bucket, not a
     *  missing one — {@link #sessionSummary(String)} can always
     *  answer with a number instead of null. */
    public static final String UNKNOWN_SESSION = "__unknown__";
    /** R379: per-session token counters, keyed by session id and
     *  then by model. The process-wide counters above stay the
     *  global totals; these are the per-session view that the
     *  {@code session/tokens} RPC serves. */
    private final Map<String, Map<String, AtomicLong>> sessionInput = new LinkedHashMap<>();
    private final Map<String, Map<String, AtomicLong>> sessionOutput = new LinkedHashMap<>();

    public CostTracker() { defaultPriceTable(); }

    /** list model ids known to this tracker (i.e.
     *  ones with a price entry). The desktop UI uses this to
     *  populate the model selector instead of hardcoding. */
    public java.util.List<String> knownModels() {
        return java.util.Collections.unmodifiableList(new java.util.ArrayList<>(priceTable.keySet()));
    }

    /** the model id used as the catch-all price when a model is not
     *  in the table. Every chat client identifies itself differently
     *  ("claude-sonnet-4-5", "anthropic/claude-sonnet-4-5", a
     *  provider-prefixed id, ...), so an exact lookup misses more
     *  often than it hits. */
    public static final String DEFAULT_MODEL = "default";

    /** get the (input, output) price per 1k tokens for
     *  a model, or {@code null} if unknown.
     *
     *  <p>R419: an unknown model id falls back to the
     *  {@link #DEFAULT_MODEL} entry rather than reporting "no
     *  price". The default entry existed since the tracker was
     *  written, but the lookup was exact-match, so the catch-all
     *  was unreachable and every unlisted model cost exactly $0 —
     *  a dashboard that reads "free" for a model that is not
     *  free. */
    public double[] priceFor(String model) {
        double[] p = priceTable.get(model);
        if (p == null) p = priceTable.get(DEFAULT_MODEL);
        return p == null ? null : p.clone();
    }

    private void defaultPriceTable() {
        // USD per 1,000 tokens (input, output). Numbers are the public Claude prices as of mid-2026.
        setPrice("claude-sonnet-4-5", 0.003, 0.015);
        setPrice("claude-sonnet-4",   0.003, 0.015);
        setPrice("claude-opus-4",     0.015, 0.075);
        setPrice("claude-haiku-4-5",  0.001, 0.005);
        setPrice("claude-3-5-sonnet", 0.003, 0.015);
        setPrice("claude-3-5-haiku",  0.0008, 0.004);
        setPrice("claude-3-opus",     0.015, 0.075);

        // R694: fallback prices for the local dev model. These were
        // added when an unlisted model priced at $0. R419 added the
        // real catch-all (DEFAULT_MODEL, below), so an unlisted model
        // no longer costs zero — these entries now just PIN the
        // MiniMax models to the same numbers the catch-all would give.
        setPrice("MiniMax-M3",        0.003, 0.015);
        setPrice("MiniMax-M2",        0.002, 0.010);
        setPrice("minimax",           0.003, 0.015);

        // Catch-all for any model not in the table. Real chat clients vary
        // wildly in how they identify themselves; we pick a defensive
        // mid-tier estimate so the eval report shows non-zero cost.
        setPrice(DEFAULT_MODEL,       0.003, 0.015);
    }

    /** Override or add a price for a model id. Prices are USD per 1,000 tokens. */
    public CostTracker setPrice(String model, double inputPer1k, double outputPer1k) {
        priceTable.put(model, new double[]{inputPer1k, outputPer1k});
        input.computeIfAbsent(model, k -> new AtomicLong());
        output.computeIfAbsent(model, k -> new AtomicLong());
        return this;
    }

    /** Record one LLM call's usage. Thread-safe. */
    public synchronized void record(String model, Usage usage) {
        if (model == null || model.isBlank() || usage == null) return;
        input.computeIfAbsent(model, k -> new AtomicLong());
        output.computeIfAbsent(model, k -> new AtomicLong());
        input.get(model).addAndGet(usage.inputTokens());
        output.get(model).addAndGet(usage.outputTokens());
        totalInput.addAndGet(usage.inputTokens());
        totalOutput.addAndGet(usage.outputTokens());
    }

    /** R379: record one LLM call's usage against a SPECIFIC
     *  session. The process-wide counters are updated too (so the
     *  global summary stays correct); this adds the per-session
     *  dimension the {@code session/tokens} RPC serves.
     *
     *  <p>A null / blank session id lands in the
     *  {@link #UNKNOWN_SESSION} bucket rather than being dropped:
     *  silently discarding tokens would make the per-session
     *  numbers disagree with the global ones. */
    public synchronized void record(String sessionId, String model, Usage usage) {
        record(model, usage);
        if (model == null || model.isBlank() || usage == null) return;
        String key = (sessionId == null || sessionId.isBlank()) ? UNKNOWN_SESSION : sessionId;
        sessionInput.computeIfAbsent(key, k -> new LinkedHashMap<>())
                .computeIfAbsent(model, k -> new AtomicLong())
                .addAndGet(usage.inputTokens());
        sessionOutput.computeIfAbsent(key, k -> new LinkedHashMap<>())
                .computeIfAbsent(model, k -> new AtomicLong())
                .addAndGet(usage.outputTokens());
    }

    /** R379: per-session token + cost snapshot. Returns an
     *  all-zero Summary for a session that has recorded nothing —
     *  never null, so the RPC can serialise it without a special
     *  case. A null / blank session id resolves to the
     *  {@link #UNKNOWN_SESSION} bucket. */
    public synchronized Summary sessionSummary(String sessionId) {
        String key = (sessionId == null || sessionId.isBlank()) ? UNKNOWN_SESSION : sessionId;
        Map<String, AtomicLong> in = sessionInput.get(key);
        Map<String, AtomicLong> out = sessionOutput.get(key);
        Map<String, ModelUsage> by = new LinkedHashMap<>();
        long totalIn = 0;
        long totalOut = 0;
        if (in != null) {
            for (String m : in.keySet()) {
                long mi = in.get(m).get();
                long mo = out == null ? 0L : out.getOrDefault(m, new AtomicLong()).get();
                by.put(m, new ModelUsage(mi, mo, costFor(m, mi, mo)));
                totalIn += mi;
                totalOut += mo;
            }
        }
        double cost = 0.0;
        for (ModelUsage u : by.values()) cost += u.costUsd();
        return new Summary(totalIn, totalOut, cost, by);
    }

    /** Cumulative usage snapshot, broken down by model. */
    public Summary summary() {
        Map<String, ModelUsage> by = new LinkedHashMap<>();
        for (String m : input.keySet()) {
            long in = input.get(m).get();
            long out = output.get(m).get();
            by.put(m, new ModelUsage(in, out, costFor(m, in, out)));
        }
        return new Summary(totalInput.get(), totalOutput.get(),
                costForTotal(totalInput.get(), totalOutput.get()), by);
    }

    /** Per-message cost for a model.
     *
     *  <p>R419: an unknown model id falls back to the
     *  {@link #DEFAULT_MODEL} price instead of costing $0. */
    public double costFor(String model, long inputTokens, long outputTokens) {
        double[] p = priceTable.get(model);
        if (p == null) p = priceTable.get(DEFAULT_MODEL);
        if (p == null) return 0.0;
        return (inputTokens / 1000.0) * p[0] + (outputTokens / 1000.0) * p[1];
    }

    private double costForTotal(long in, long out) {
        // We can't easily sum per-model without re-walking; approximate by walking priceTable.
        double total = 0.0;
        for (String m : input.keySet()) {
            long mi = input.get(m).get();
            long mo = output.get(m).get();
            total += costFor(m, mi, mo);
        }
        return total;
    }

    /** Reset all counters — useful for "this session only" mode. */
    public synchronized void reset() {
        input.values().forEach(a -> a.set(0));
        output.values().forEach(a -> a.set(0));
        totalInput.set(0);
        totalOutput.set(0);
        // R379: the per-session buckets are part of the same
        // accounting — leaving them behind would make
        // session/tokens disagree with the global summary.
        sessionInput.clear();
        sessionOutput.clear();
    }
}
