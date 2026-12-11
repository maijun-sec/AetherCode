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
 * R283 (2025-09-18): per-model compaction configuration. Lives
 * on {@link org.aethercode.core.providers.ModelSpec} (not the
 * engine) so each provider can declare its own context window,
 * its own threshold for triggering auto-compact, its own
 * tail-preservation count, and its own strategy preference.
 *
 * <p>The engine reads this every turn via
 * {@code ProviderRegistry.get(providerName).getModel(modelId).compact()}
 * — when the user switches models mid-session, the new
 * configuration takes over on the next
 * {@link org.aethercode.core.engine.QueryEngine#runPreFlightCompact()}
 * call without needing a daemon restart.
 *
 * <p>The four fields together cover the four knobs Claude Code
 * and OpenCode surface for the same problem:
 * <ul>
 *   <li><b>contextWindow</b> — model's max input tokens
 *       (Claude Code: native per-model; OpenCode: per-model).</li>
 *   <li><b>compactAt</b> — THE trigger band, in absolute
 *       tokens (Claude Code: {@code CLAUDE_AUTOCOMPACT_PCT_OVERRIDE};
 *        OpenCode: {@code COMPACT_THRESHOLD}). R419m: this is
 *       the ONE number that decides when a compaction fires —
 *       the engine's pre-flight gate, the compactor chain and
 *       the default config all read it, so there is no second
 *       band to drift. The default is
 *       {@link #DEFAULT_TRIGGER_FRACTION} of the window
 *       ({@link #triggerFor(int)}); a provider may still
 *       declare its own absolute value (e.g. leave 12k
 *       headroom on a 200k Claude, 8k headroom on a 128k
 *       GLM).</li>
 *   <li><b>preserveTail</b> — last N messages to never summarise
 *       (mirrors {@link org.aethercode.compact.CompactGate#spliceSummary}'s
 *       hard-coded {@code Math.min(4, original.size())}).</li>
 *   <li><b>strategy</b> — which compactor strategy to use
 *       (8-section, 7-section, sliding-window, or none).
 *       Drives the compactor selection in
 *       {@link org.aethercode.compact.CompactorRegistry}.</li>
 * </ul>
 */
public record CompactConfig(
        int contextWindow,
        int compactAt,
        int preserveTail,
        Strategy strategy
) {

    /** R419m: the fraction of the context window at which a
     *  compaction fires, unless a provider declares its own
     *  absolute {@code compactAt}. This is the ONE place the
     *  default band is written down — the engine's pre-flight
     *  gate, the compactor chain's trigger and
     *  {@link #forContextWindow(int)} all derive from it. */
    public static final double DEFAULT_TRIGGER_FRACTION = 0.4;

    /** R504: the default context window when the boot path set none.
     *  THE owner of the number.
     *
     *  <p>★ WHY IT LIVES HERE ★ the number used to be
     *  written in {@code AutoCompact} -- a class the live compaction
     *  path never constructs -- and the two places that actually USE
     *  it (the engine's default-build fallback and the pre-flight
     *  gate's fallback) each wrote their own literal {@code 200_000}
     *  and kept the two in step with a COMMENT.  That is two copies of
     *  one number, and the copy a reader could see was the orphan's.
     *  Worse, the module graph made the pointer unusable:
     *  {@code aethercode-core} does not depend on
     *  {@code aethercode-compact}, so the core-side reader could not
     *  even NAME the constant it was told to match.  => the number now
     *  has ONE home, in a module every reader already depends on.
     */
    public static final int DEFAULT_EFFECTIVE_CAP_TOKENS = 200_000;


    /** R419m: the trigger band for a given context window, in
     *  tokens. THE owner of the number: 40% of the window
     *  (80K on a 200K window).
     *
     *  <p>Why 40% and not the 92% the old tier default used:
     *  the pre-flight gate fired at 40% but the compactor
     *  chain refused until 92%, so the *effective* trigger was
     *  the larger of the two — the band nobody declared. With
     *  one number, the effective trigger IS the declared one.
     *
     *  @param ctxWindow the model's context window, > 0
     *  @return the token count at which compaction fires
     */
    public static int triggerFor(int ctxWindow) {
        if (ctxWindow <= 0) {
            throw new IllegalArgumentException(
                    "contextWindow must be > 0, got " + ctxWindow);
        }
        return Math.max(1, (int) (ctxWindow * DEFAULT_TRIGGER_FRACTION));
    }

    /** compaction strategy. The string names are
     *  stable wire values (the YAML key, the RPC field,
     *  the env override). Add new strategies here, NOT by
     *  reusing existing fields. */
    public enum Strategy {
        /** the {@link org.aethercode.compact.StructuredCompactor8}
         *  layout (Goal / Progress / Active Constraints /
         *  Decisions / Files Touched / Open Questions /
         *  Current State / Next Steps) — the most detailed
         *  summary we have. Best for &ge; 128k context. */
        SUMMARY_8("summary8"),
        /** the {@link org.aethercode.compact.StructuredCompactor}
         *  7-section layout (no Active Constraints). Better
         *  for &lt; 128k context where the 8-section prompt
         *  overflows the input budget. */
        SUMMARY_7("summary7"),
        /** {@link org.aethercode.compact.SlidingWindowCompactor}
         *  — drops the oldest non-pinned turns. No LLM round
         * trip. Best for code-execution / small-context models
         * where a real summary is overkill. */
        SUMMARY_SLIDING("summarySliding"),
        /** disable auto-compact. The model is left to fail
         *  on its own when the context overflows; the
         *  user is opting in to live-context count loss.
         *  Useful for ollama / very-small models where the
         *  compactor summary would cost more than the
         *  saved tokens. */
        DISABLED("disabled");

        private final String wire;
        Strategy(String wire) { this.wire = wire; }
        public String wire() { return wire; }

        /** lookup by wire name (case-insensitive). Unknown
         *  names fall back to {@link #SUMMARY_8} so a
         *  typo in users.yaml never crashes the daemon. */
        public static Strategy fromWire(String s) {
            if (s == null) return SUMMARY_8;
            for (Strategy v : values()) {
                if (v.wire.equalsIgnoreCase(s)) return v;
            }
            return SUMMARY_8;
        }
    }

    public CompactConfig {
        if (contextWindow <= 0) {
            throw new IllegalArgumentException(
                    "compact.contextWindow must be > 0, got " + contextWindow);
        }
        if (compactAt <= 0) {
            throw new IllegalArgumentException(
                    "compact.compactAt must be > 0, got " + compactAt);
        }
        // guard against inverted pairs — the user has a
        // typo in their providers.yaml and we don't want to
        // compact at 100% of the window (would only ever
        // trigger on overflow, defeating the pre-flight
        // gate).
        if (compactAt > contextWindow) {
            throw new IllegalArgumentException(
                    "compact.compactAt (" + compactAt
                                    + ") must not exceed compact.contextWindow ("
                                    + contextWindow + ")");
        }
        if (preserveTail < 0) {
            throw new IllegalArgumentException(
                    "compact.preserveTail must be >= 0, got " + preserveTail);
        }
    }

    /** recommended config for a given context window —
     *  used as the default when the model doesn't declare
     *  its own. The "compact at" is {@link #triggerFor(int)}
     *  (40% of the window) - the single band the whole
     *  engine agrees on.
     *
     *  <p>R419m: the old tier rule was {@code ctx - buffer}
     *  (92% on a 200K window). That number was a SECOND band:
     *  the pre-flight gate fired at 40% while the compactor
     *  chain refused until 92%, so the effective trigger was
     *  92% - nobody's declared value. One band, one owner. */
    public static CompactConfig forContextWindow(int ctx) {
        // R419m: the band is ONE number — see triggerFor(int).
        int compactAt = triggerFor(ctx);
        // small-context models (≤ 64k) use summary7 because
        // the 8-section prompt alone eats ~3k of the budget;
        // bigger models get the full 8-section because the
        // structured output is the highest-quality summary
        // we have.
        Strategy strategy = ctx <= 80_000
                ? Strategy.SUMMARY_7
                : Strategy.SUMMARY_8;
        return new CompactConfig(ctx, compactAt, 4, strategy);
    }

    /** sensible default for "user didn't say anything",
     *  used when the model is missing the compact block. */
    public static final CompactConfig DEFAULT =
            forContextWindow(200_000);
}