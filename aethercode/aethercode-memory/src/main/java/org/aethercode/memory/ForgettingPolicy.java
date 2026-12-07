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
import java.util.Objects;

/**
 * R230 (G2): forgetting / decay policy.
 *
 * <p>Computes a {@code Forgetting Score (FS) ∈ [0, 1]} for a memory item;
 * a low score means the item is a good candidate for forgetting.
 *
 * <p>The composite score is a weighted sum of three signals (mirroring
 * arXiv:2512.13564 §5.2.3 "Forgetting" and the cognitive-science
 * Ebbinghaus–Atkinson–Shiffrin tradition):
 * <ul>
 *   <li><b>recency</b> — exponential decay: {@code exp(-Δdays / τ)}</li>
 *   <li><b>frequency</b> — log-scaled access count</li>
 *   <li><b>utility</b> — explicit user/LLM-assigned importance (0..1)</li>
 * </ul>
 *
 * <p>Items below {@link #tombstoneThreshold} for at least
 * {@code tombstoneDays} are tombstoned (moved to {@code .trash/} next
 * to the store's file, and recoverable with
 * {@code FileBackedMemory.restore}).
 * Items below {@link #pruneThreshold} are hard-deleted by
 * {@link #prune(FileBackedMemory, java.time.Instant)}.
 *
 * <p>★ R427: THE HARD-DELETE STAGE IS REACHABLE ★ it used to be
 * "programmatic only — never called from a scheduled pass", which in
 * practice meant "called from tests only": the second tier of the
 * forgetting pipeline existed as a method and nothing could reach it.
 * It is now driven by the {@code memory/forget} RPC (mode
 * {@code hard}), which is the production entry point the article's
 * §4.12 row asked for.
 *
 * <p>★ R419o (B4): THE TIME CONSTANT IS PER ITEM ★ arXiv:2305.10250
 * (memory bank): retention is {@code R = e^(-t/S)} where {@code S} is
 * the memory's IMPORTANCE — important memories decay slowly, trivia
 * decays fast. Before this round {@code S} was one global number
 * (30 days) for every memory, so a memory explicitly marked as
 * important and a piece of trivia were forgotten on the same
 * schedule. Now the recency term uses
 * {@link #effectiveTauMs(FileBackedMemory.MemoryItem)}:
 * {@code τ × (minTauFactor + (1 − minTauFactor + boost) × importance)}.
 *
 * <p>★ UNKNOWN IMPORTANCE KEEPS THE GLOBAL τ ★ an item with no
 * {@code utility=} tag is unmeasured, not trivial — it keeps the
 * default schedule. Treating every untagged memory as trivia would
 * make the default path decay four times faster than before, which
 * is a silent behaviour change on the majority of real memories.
 *
 * <p>★ R419p: A FLAT SIGNAL MUST NOT BECOME A FLOOR ★ the frequency
 * term is a RATIO ({@code log(1+c)/log(1+max)}), so when every item
 * in the judged set has the SAME access count the ratio comes out as
 * 1.0 for all of them ⇒ each item gets the same {@code 0.3 × 1.0 =
 * 0.3} floor ⇒ the composite score can never fall below 0.3 ⇒ the
 * soft-delete threshold (0.05) is <b>unreachable for that whole
 * set</b>. The judged set's basis is therefore computed ONCE per pass
 * ({@link Basis}) and a flat frequency falls back to the ABSOLUTE
 * amount of use ({@link #absoluteFrequency(int)}) — never to the
 * normalised maximum, and never to zero (zeroing it would take away
 * the protection of a genuinely heavily used item, which is a set of
 * one).
 *
 * <p>★ AND ONLY THE RATIO IS GUARDED ★ recency and utility are
 * absolute quantities: "0.72 for everyone, because they are all ten
 * days old" is a true statement about that set, so they are left
 * alone. A RANKING may normalise a flat factor — a constant added to
 * everybody changes no order; a THRESHOLD may not, because a
 * constant positive contribution lifts the whole set above it.
 *
 * <p>Decisions:
 * <ul>
 *   <li>Default weights are (recency 0.5, frequency 0.3, utility 0.2).</li>
 *   <li>Default τ is 30 days — well within the typical project memory
 *       refresh cycle.</li>
 *   <li>An item with NO recorded utility and NO recorded access
 *       scores 0 on those two signals — "unknown" is not "medium".
 *       The recency signal carries the "is this still relevant?"
 *       question. R419: the old 0.5 defaults put a floor of 0.1
 *       under the composite score, above both thresholds, so the
 *       soft-delete could never fire.</li>
 *   <li>Thresholds are deliberately conservative; the user can
 *       call {@link #runDecayPass(FileBackedMemory, boolean)} with
 *       {@code force=true} for an aggressive sweep.</li>
 * </ul>
 */
public final class ForgettingPolicy {

    /** Default exponential time constant in milliseconds (30 days). */
    public static final long DEFAULT_TAU_MS = 30L * 24 * 3600 * 1000;
    /**
     * R419o (B4): how much a memory's IMPORTANCE stretches its time
     * constant. A memory marked {@code utility=1.0} keeps the base
     * {@code τ} times {@code (1 + boost)}; a memory marked
     * {@code utility=0} keeps it times {@code minTauFactor}.
     */
    public static final double DEFAULT_TAU_BOOST = 3.0;
    /**
     * R419o (B4): the floor of the time-constant multiplier. A memory
     * explicitly marked as trivia decays this many times FASTER than
     * the global default.
     */
    public static final double DEFAULT_MIN_TAU_FACTOR = 0.25;
    /**
     * R419p: the half-point of the frequency saturation curve
     * {@code c / (c + K)}.
     *
     * <p>Ten accesses earn half of the frequency component, twenty
     * earn two thirds, a hundred earn 0.91 — and <b>no access count
     * ever reads as the maximum</b>, which is exactly what the
     * set-relative ratio did: it handed out 1.0 to whoever happened
     * to be the largest, including the case where EVERYBODY was
     * equally large.
     */
    public static final double DEFAULT_FREQUENCY_SATURATION = 10.0;
    /** Below this FS, a stale item becomes a tombstone candidate. */
    public static final double DEFAULT_TOMBSTONE_THRESHOLD = 0.05;
    /** Below this FS, an item is hard-deletable. */
    public static final double DEFAULT_PRUNE_THRESHOLD = 0.01;
    /** How long an item must stay below tombstone before it's actually moved. */
    public static final long DEFAULT_TOMBSTONE_DAYS = 7;

    private final double weightRecency;
    private final double weightFrequency;
    private final double weightUtility;
    private final long tauMs;
    private final double tombstoneThreshold;
    private final double pruneThreshold;
    private final long tombstoneDays;
    /** R419o (B4): scale τ per item by its recorded importance. */
    private final boolean importanceScaledTau;
    /** R419o (B4): how much importance stretches τ. */
    private final double tauBoost;
    /** R419o (B4): the floor of the τ multiplier (trivia decays faster). */
    private final double minTauFactor;

    public ForgettingPolicy(double weightRecency, double weightFrequency, double weightUtility,
                            long tauMs, double tombstoneThreshold, double pruneThreshold,
                            long tombstoneDays) {
        this(weightRecency, weightFrequency, weightUtility, tauMs, tombstoneThreshold,
                pruneThreshold, tombstoneDays, true, DEFAULT_TAU_BOOST, DEFAULT_MIN_TAU_FACTOR);
    }

    /**
     * R419o (B4): the full constructor.
     *
     * @param importanceScaledTau whether τ is scaled per item by the
     *   item's recorded importance (arXiv:2305.10250). {@code false}
     *   restores the pre-R419o behaviour — one global τ for everything.
     * @param tauBoost how much an item marked {@code utility=1}
     *   stretches its τ (multiplier {@code 1 + tauBoost}).
     * @param minTauFactor the multiplier floor — an item explicitly
     *   marked {@code utility=0} decays this many times faster.
     */
    public ForgettingPolicy(double weightRecency, double weightFrequency, double weightUtility,
                            long tauMs, double tombstoneThreshold, double pruneThreshold,
                            long tombstoneDays, boolean importanceScaledTau,
                            double tauBoost, double minTauFactor) {
        // Normalise weights so they sum to 1; ignore negative input
        double total = Math.max(1e-9, weightRecency + weightFrequency + weightUtility);
        this.weightRecency = Math.max(0, weightRecency) / total;
        this.weightFrequency = Math.max(0, weightFrequency) / total;
        this.weightUtility = Math.max(0, weightUtility) / total;
        this.tauMs = Math.max(1, tauMs);
        this.tombstoneThreshold = clamp01(tombstoneThreshold);
        this.pruneThreshold = clamp01(pruneThreshold);
        this.tombstoneDays = Math.max(0, tombstoneDays);
        this.importanceScaledTau = importanceScaledTau;
        this.tauBoost = Math.max(0, tauBoost);
        this.minTauFactor = Math.min(1.0, Math.max(0.01, minTauFactor));
    }

    public static ForgettingPolicy defaults() {
        return new ForgettingPolicy(0.5, 0.3, 0.2,
                DEFAULT_TAU_MS,
                DEFAULT_TOMBSTONE_THRESHOLD,
                DEFAULT_PRUNE_THRESHOLD,
                DEFAULT_TOMBSTONE_DAYS);
    }

    public double weightRecency() { return weightRecency; }
    public double weightFrequency() { return weightFrequency; }
    public double weightUtility() { return weightUtility; }
    public long tauMs() { return tauMs; }
    public double tombstoneThreshold() { return tombstoneThreshold; }
    public double pruneThreshold() { return pruneThreshold; }
    public long tombstoneDays() { return tombstoneDays; }
    /** R419o (B4): is τ scaled per item by importance? */
    public boolean importanceScaledTau() { return importanceScaledTau; }
    /** R419o (B4): the importance boost applied to τ. */
    public double tauBoost() { return tauBoost; }
    /** R419o (B4): the floor of the τ multiplier. */
    public double minTauFactor() { return minTauFactor; }

    /**
     * R419o (B4): the τ multiplier for an importance value.
     *
     * <p>{@code utility=0} ⇒ {@code minTauFactor} (trivia decays
     * faster); {@code utility=1} ⇒ {@code 1 + tauBoost} (important
     * memories decay slower).
     */
    public double tauFactor(double importance) {
        double u = clamp01(importance);
        return minTauFactor + (1.0 - minTauFactor + tauBoost) * u;
    }

    /**
     * R419o (B4): the time constant THIS item gets.
     *
     * <p>★ UNKNOWN IMPORTANCE KEEPS THE GLOBAL τ ★ an item with no
     * {@code utility=} tag is not "trivial" — it is unmeasured. The
     * whole point of the R419 rule ("unknown is not medium") applies
     * here too: treating every untagged memory as trivia would make the
     * default path decay 4x faster than before, which is a silent
     * behaviour change on the majority of real memories.
     */
    public long effectiveTauMs(FileBackedMemory.MemoryItem item) {
        if (!importanceScaledTau) return tauMs;
        Double importance = parseUtilityTag(item.tags());
        if (importance == null) return tauMs;
        double factor = tauFactor(importance);
        long scaled = (long) Math.round(tauMs * factor);
        return Math.max(1, scaled);
    }

    /**
     * R419p: the judged set's normalisation basis, computed ONCE per
     * pass.
     *
     * <p>★ WHY A BASIS EXISTS ★ the frequency term is a RATIO
     * ({@code log(1+c)/log(1+max)}), so when every item in the set has
     * the SAME access count the ratio comes out as <b>1.0 for
     * everyone</b> — the normalisation turns "no discrimination" into
     * "maximum signal". Every item then gets the same
     * {@code 0.3 × 1.0 = 0.3} floor, the composite score can never
     * fall below 0.3, and the soft-delete threshold (0.05) becomes
     * <b>unreachable for that whole set</b>.
     *
     * <p>⇒ A ratio-normalised component that is FLAT across the set
     * falls back to the <b>absolute</b> amount of use, not to its
     * normalised maximum and not to zero: the ratio says nothing
     * there, but an item that was really used a lot still deserves
     * its protection, and an item that was merely touched once must
     * not get a floor it never earned. See
     * {@link #absoluteFrequency(int)}.
     *
     * <p>★ AND WHY ONLY FREQUENCY ★ the other two components are
     * ABSOLUTE, not ratios: recency is {@code exp(-Δ/τ)} and utility
     * is the number written in the tag. If every item is 10 days old,
     * "0.72 for everyone" is a real statement about that set (they are
     * all equally stale) and zeroing it would throw away the age
     * information; if every item was explicitly marked
     * {@code utility=0.9}, that is a real statement too. Only the
     * ratio-normalised frequency can turn "no signal" into "full
     * signal", so only it is guarded.
     *
     * @param maxAccessCount the largest access count in the set
     * @param frequencyFlat  whether every item has the same access
     *   count (⇒ the ratio carries no information)
     */
    public record Basis(int maxAccessCount, boolean frequencyFlat) {
        public Basis {
            if (maxAccessCount < 0) maxAccessCount = 0;
        }
    }

    /**
     * R419p: the normalisation basis for a set of items.
     *
     * <p>An empty set is flat by definition (there is nothing to
     * discriminate).
     */
    public static Basis basisFor(java.util.List<FileBackedMemory.MemoryItem> items) {
        if (items == null || items.isEmpty()) return new Basis(0, true);
        int max = 0;
        int min = Integer.MAX_VALUE;
        for (FileBackedMemory.MemoryItem it : items) {
            if (it == null) continue;
            int a = estimateAccesses(it);
            if (a > max) max = a;
            if (a < min) min = a;
        }
        if (min == Integer.MAX_VALUE) return new Basis(0, true);
        return new Basis(max, max - min < 1);
    }

    /**
     * R419p: the frequency of an item read as an ABSOLUTE amount of
     * use — no set-relative normalisation.
     *
     * <p>★ WHY THIS EXISTS ★ the frequency term is a RATIO
     * ({@code log(1+c)/log(1+max)}). When every item in the judged set
     * has the SAME access count the ratio comes out as <b>1.0 for
     * everyone</b> — the normalisation turns "no discrimination" into
     * "maximum signal". Every item then gets the same
     * {@code 0.3 × 1.0 = 0.3} floor, the composite score can never
     * fall below 0.3, and the soft-delete threshold (0.05) becomes
     * <b>unreachable for that whole set</b>. A store whose entries
     * have all been touched once — the common shape, because
     * injection touches every entry it shows — could never forget
     * anything.
     *
     * <p>⇒ When the ratio has nothing to say, this absolute curve
     * says what can still be said: an item that was really used a lot
     * keeps its protection, an item that was merely touched once does
     * not get a floor it never earned.
     *
     * <p>★ AND WHY NOT ZERO ★ zeroing the component would break a
     * real contract along the way: R419 pins that "an item that is
     * used a lot must not be forgotten", and a single heavily used
     * item is a set of ONE — hence flat — hence would lose exactly
     * the protection that contract asks for. The defect is that the
     * ratio <b>manufactures</b> a signal; it is not that an
     * un-discriminating set deserves no protection at all.
     */
    public static double absoluteFrequency(int accessCount) {
        if (accessCount <= 0) return 0.0;
        return (double) accessCount / (accessCount + DEFAULT_FREQUENCY_SATURATION);
    }

    /** Compute the per-signal components for one item against a basis.
     *
     *  <p>R419p: a FLAT frequency falls back to the absolute amount of
     *  use (see {@link #absoluteFrequency(int)}); the other two
     *  components are absolute and are reported as they are. */
    public Components components(FileBackedMemory.MemoryItem item, Basis basis, Instant now) {
        Objects.requireNonNull(item, "item");
        Objects.requireNonNull(basis, "basis");
        Components raw = rawComponents(item, basis.maxAccessCount(), now);
        if (!basis.frequencyFlat()) return raw;
        return new Components(raw.recency(),
                absoluteFrequency(estimateAccesses(item)),
                raw.utility());
    }

    /** Composite forgetting score against a basis. Higher = should be kept. */
    public double score(FileBackedMemory.MemoryItem item, Basis basis, Instant now) {
        Components c = components(item, basis, now);
        return weightRecency * c.recency()
             + weightFrequency * c.frequency()
             + weightUtility * c.utility();
    }

    /** Compute the per-signal components for an item. All values ∈ [0, 1]. */
    public Components components(FileBackedMemory.MemoryItem item, int maxAccessCount, Instant now) {
        return rawComponents(item, maxAccessCount, now);
    }

    private Components rawComponents(FileBackedMemory.MemoryItem item, int maxAccessCount, Instant now) {
        Objects.requireNonNull(item, "item");
        Objects.requireNonNull(now, "now");
        // Recency: from updatedAt (or createdAt if no updates)
        Instant ref = item.updatedAt() != null ? item.updatedAt() : item.createdAt();
        long deltaMs = Math.max(0, now.toEpochMilli() - ref.toEpochMilli());
        // R419o (B4): the time constant is PER ITEM — an important
        // memory keeps a high recency for longer, trivia loses it
        // faster (arXiv:2305.10250: R = e^(-t/S), S ∝ importance).
        // An item with no recorded importance keeps the global τ.
        double recency = Math.exp(-((double) deltaMs / effectiveTauMs(item)));

        // Frequency: log-scaled access count. R419: this is the
        // item's REAL access counter, maintained by
        // FileBackedMemory.touch(). The old implementation derived
        // "accesses" from the span between creation and the last
        // revision (updatedAt - createdAt, in days) — a crude proxy
        // for "was this item revised after it was created". Note
        // what it did NOT do: an item that was never touched has
        // updatedAt == createdAt, so the span is 0 and it scored
        // the LOWEST frequency, not the highest. The old signal was
        // therefore never inverted; it was just unmeaningful (a
        // "usage" measure that counted days).
        //
        // R419b: the counter this reads now has a write side. Until
        // this round `FileBackedMemory.touch()` had zero callers in
        // src/main, so `accessCount` was 0 in production and the
        // frequency term was structurally 0.0 for every item — the
        // weight it carries never influenced a score. The write side
        // is a single-item read: `LayeredMemoryStore.touchUser` /
        // `touchProject`, reached from the memory RPC's per-item
        // fetch. A scope-wide read deliberately does NOT count —
        // touching every item of a scope would give them identical
        // counts and turn the normalised frequency into a constant
        // 1.0, which would put the soft-delete threshold out of
        // reach again.
        int accesses = estimateAccesses(item);
        double frequency;
        if (maxAccessCount <= 0) {
            // no normalisation base (an empty store, or a single
            // item). "no access data" means 0 accesses, not
            // "medium" — see the note on the utility default.
            frequency = accesses > 0 ? 1.0 : 0.0;
        } else {
            frequency = Math.log(1.0 + accesses) / Math.log(1.0 + Math.max(1, maxAccessCount));
        }

        // Utility: not on the item yet — the caller passes 0.5 by
        // default and overrides per entry via tags like
        // "utility=0.9".
        //
        // R419: the default is now 0.0, not 0.5. "Unknown" is not
        // "medium importance" — and treating it as medium put a
        // FLOOR under the composite score (0.2 weight x 0.5 = 0.1),
        // which sat above both thresholds (tombstone 0.05, prune
        // 0.01). The soft-delete could therefore never fire at all:
        // a mechanism that existed but was dead code. The recency
        // signal already carries the "is this still relevant?"
        // question; utility is for the cases where something
        // explicitly marked the entry as important.
        double utility = parseUtilityFromTags(item.tags());

        return new Components(recency, frequency, utility);
    }

    /** Composite forgetting score ∈ [0, 1]. Higher = should be kept. */
    public double score(FileBackedMemory.MemoryItem item, int maxAccessCount, Instant now) {
        Components c = components(item, maxAccessCount, now);
        return weightRecency * c.recency()
             + weightFrequency * c.frequency()
             + weightUtility * c.utility();
    }

    /** True iff the item should be moved to .trash now. */
    public boolean shouldTombstone(double score) {
        return score < tombstoneThreshold;
    }

    /** True iff the item should be hard-deleted (manual prune only). */
    public boolean shouldPrune(double score) {
        return score < pruneThreshold;
    }

    /** Three component signals — exposed for the recall scorer. */
    public record Components(double recency, double frequency, double utility) {
        public Components {
            recency = clamp01(recency);
            frequency = clamp01(frequency);
            utility = clamp01(utility);
        }
    }

    private static double clamp01(double v) {
        if (Double.isNaN(v)) return 0;
        if (v < 0) return 0;
        if (v > 1) return 1;
        return v;
    }

    /** the item's real access count.
     *
     *  <p>R419: this used to return the SPAN between creation and the
     *  last revision (updatedAt - createdAt, in days), capped at the
     *  store's maximum. That was a crude "days" measure, not a usage
     *  count — and it was never inverted: an untouched item has
     *  updatedAt == createdAt, so it scored 0, the lowest. The store
     *  has tracked real accesses all along ({@code MemoryItem.accessCount()},
     *  bumped by {@code FileBackedMemory.touch()}), so read that.
     *
     *  <p>R419b: {@code touch()} had no caller until this round, so
     *  this returned 0 in production. See the note in
     *  {@link #components} for why a per-item read is the write side. */
    private static int estimateAccesses(FileBackedMemory.MemoryItem item) {
        long n = item.accessCount();
        if (n < 0) return 0;
        return (int) Math.min(Integer.MAX_VALUE, n);
    }

    /** Look for a {@code utility=0.9} style tag.
     *
     *  <p>R419: an item with no utility tag scores 0.0, not 0.5.
     *  The 0.5 default put a floor under the composite score
     *  (0.2 x 0.5 = 0.1) that sat above the tombstone threshold
     *  (0.05) and the prune threshold (0.01) — so neither the soft
     *  delete nor the hard prune could ever fire. */
    private static double parseUtilityFromTags(java.util.List<String> tags) {
        Double v = parseUtilityTag(tags);
        return v == null ? 0.0 : v;
    }

    /**
     * R419o (B4): the recorded importance, or {@code null} when the
     * item carries no {@code utility=} tag at all.
     *
     * <p>★ WHY NULLABLE ★ "no record" and "recorded as zero" are
     * different facts, and the R419o time-constant scaling needs to
     * tell them apart: an unmeasured memory keeps the global τ, while
     * a memory explicitly marked {@code utility=0} is trivia and
     * decays faster. Collapsing the two would silently make every
     * untagged memory decay 4x faster — the same "unknown is not
     * medium" mistake the R419 round fixed for the score.
     */
    private static Double parseUtilityTag(java.util.List<String> tags) {
        if (tags == null) return null;
        for (String t : tags) {
            if (t == null) continue;
            String low = t.toLowerCase();
            if (low.startsWith("utility=")) {
                try {
                    return clamp01(Double.parseDouble(low.substring("utility=".length())));
                } catch (NumberFormatException ignore) {}
            }
        }
        return null;
    }

    /**
     * Run a single decay pass over the given file-backed store.
     *
     * <p>Returns a {@link Report} summarising what happened. Does not
     * hard-delete; the {@code force} flag only allows an aggressive
     * tombstone sweep. Hard-pruning is exposed separately as
     * {@link #prune(FileBackedMemory, java.time.Instant)}.
     *
     * <p>The pass is fast (one pass over the in-memory list).
     */
    public Report runDecayPass(FileBackedMemory store, boolean force) {
        return runDecayPass(store, force, Instant.now());
    }

    public Report runDecayPass(FileBackedMemory store, boolean force, Instant now) {
        return runDecayPass(store, force, now, 0);
    }

    /**
     * R424: the same pass, with a CAP on how many items it forgets.
     *
     * <p>★ WHAT THE CAP BOUNDS ★ the number of items this pass ACTS ON
     * (tombstoned) -- not the number it scans, and not the way it judges.
     * The scoring basis is still computed over the WHOLE set and every
     * item is still judged exactly as before ⇒ **the cap changes HOW MANY
     * are forgotten per pass, never WHICH ones qualify.**
     *
     * <p>★ WHY THAT SHAPE ★ the scan is over an in-memory list (cheap);
     * the expensive part is the write -- the file plus the {@code .trash/}
     * move. Bounding the writes is what "throttled by item count" has to
     * mean for a pass that runs every few minutes.
     *
     * <p>★ NO STARVATION ★ an item that did not fit in this pass's budget
     * is still there and still qualifies ⇒ the next pass finds it again.
     * The tombstoned ones leave the live list, so the budget slides
     * forward on its own.
     *
     * @param maxItems the cap on how many items this pass forgets;
     *                 {@code <= 0} means uncapped (the old behaviour).
     */
    public Report runDecayPass(FileBackedMemory store, boolean force, Instant now, int maxItems) {
        if (store == null) return new Report(0, 0, 0, 0);
        var items = store.all();
        if (items.isEmpty()) return new Report(0, 0, 0, 0);
        // ★ R425: the ids of the entries this pass soft-deletes ★ the
        // counts say HOW MANY, and the audit log needs WHICH.
        java.util.List<String> tombstonedIds = new java.util.ArrayList<>();
        // R419p: the normalisation basis is computed ONCE for the whole
        // set — that is the only place where "does this signal
        // discriminate between the items?" can be answered.
        Basis basis = basisFor(items);
        int decayed = 0;
        int tombstoned = 0;
        double effectiveTomb = force ? Math.max(pruneThreshold, tombstoneThreshold * 0.5)
                                     : tombstoneThreshold;
        for (var it : items) {
            double s = score(it, basis, now);
            boolean below = s < effectiveTomb;
            // R419: honour tombstoneDays. The field was documented
            // ("items below the threshold for AT LEAST tombstoneDays
            // are tombstoned") but the pass never read it, so an item
            // created ten minutes ago could be tombstoned on the very
            // first decay pass. A forced sweep skips the grace window
            // — that is what "force" means.
            boolean agedOut = force || daysSinceUpdate(it, now) >= tombstoneDays;
            if (below && agedOut) {
                // R424: THE PASS'S BUDGET. When it is spent the item
                // STAYS -- it still qualifies, the next pass finds it
                // again, and the report does not count it as changed
                // (nothing was changed).
                if (maxItems > 0 && tombstoned >= maxItems) {
                    continue;
                }
                // R419: tombstone, don't remove. remove() is a HARD
                // delete; the class javadoc promised the item is
                // moved to `.trash/` and stays recoverable. The
                // tombstoned item leaves the live list (it stops
                // being recalled) but is written to `.trash/` first.
                if (store.tombstone(it.id())) {
                    tombstoned++;
                    tombstonedIds.add(it.id());
                }
            } else if (below || s < effectiveTomb * 4) {
                // Soft decay: bump updatedAt? No — that breaks the
                // "touched" semantics. Just count it for stats.
                // R419: "below the threshold but still inside the
                // grace window" counts here too — that is an item
                // the next pass may well tombstone.
                decayed++;
            }
        }
        return new Report(items.size(), decayed, tombstoned, 0, tombstonedIds);
    }

    /** whole days since the item was last updated. */
    private static long daysSinceUpdate(FileBackedMemory.MemoryItem item, Instant now) {
        Instant ref = item.updatedAt() != null ? item.updatedAt() : item.createdAt();
        if (ref == null) return Long.MAX_VALUE;
        long deltaMs = Math.max(0, now.toEpochMilli() - ref.toEpochMilli());
        return deltaMs / (24L * 3600 * 1000);
    }

    /** Hard-delete everything below {@link #pruneThreshold}. */
    public Report prune(FileBackedMemory store, Instant now) {
        return prune(store, now, pruneThreshold);
    }

    /**
     * R427: hard-delete everything scoring below {@code threshold}.
     *
     * <p>★ WHY A THRESHOLD PARAMETER ★ the hard-delete stage had no
     * production entry point at all — this method was called from tests
     * only, so the second tier of the forgetting pipeline (tombstone →
     * prune) was a method and nothing else. Now the tier is reachable,
     * and the caller gets to say how aggressive it is: the policy's own
     * {@link #pruneThreshold} by default, or a number the caller chose.
     *
     * <p>★ THE IDS ARE COLLECTED ★ a count cannot answer "which entries
     * were hard-deleted?" — the audit log needs the names, for the same
     * reason {@code runDecayPass} collects the ids it tombstoned.
     *
     * @param threshold the score below which an entry is hard-deleted;
     *                  clamped into [0, 1].
     */
    public Report prune(FileBackedMemory store, Instant now, double threshold) {
        if (store == null) return new Report(0, 0, 0, 0);
        var items = store.all();
        if (items.isEmpty()) return new Report(0, 0, 0, 0);
        // R419p: same basis as the decay pass — the two must judge
        // with the same yardstick, or an item can be pruned by one and
        // kept by the other.
        Basis basis = basisFor(items);
        java.util.List<String> prunedIds = new java.util.ArrayList<>();
        int pruned = 0;
        double cut = Math.max(0.0, Math.min(1.0, threshold));
        for (var it : items) {
            double s = score(it, basis, now);
            if (s < cut) {
                if (store.remove(it.id())) {
                    pruned++;
                    prunedIds.add(it.id());
                }
            }
        }
        return new Report(items.size(), 0, 0, pruned, java.util.List.of(), prunedIds);
    }

    /**
     * What one pass did.
     *
     * <p>★ R425: {@code tombstonedIds} NAMES the entries that were
     * soft-deleted ★ the counts alone could not answer "which entries
     * did the forgetter take?", and the audit log had no way to write
     * that answer down — a soft delete was recorded under the
     * {@code decay} action with a total, so the log said "something was
     * forgotten" and never which.
     *
     * <p>The four-argument constructor is kept so the existing call
     * sites keep compiling; it reports an empty id list.
     */
    public record Report(int scanned, int decayed, int tombstoned, int pruned,
                         java.util.List<String> tombstonedIds,
                         java.util.List<String> prunedIds) {
        public Report(int scanned, int decayed, int tombstoned, int pruned) {
            this(scanned, decayed, tombstoned, pruned, java.util.List.of(), java.util.List.of());
        }

        public Report(int scanned, int decayed, int tombstoned, int pruned,
                     java.util.List<String> tombstonedIds) {
            this(scanned, decayed, tombstoned, pruned, tombstonedIds, java.util.List.of());
        }
    }
}
