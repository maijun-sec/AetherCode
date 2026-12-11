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

package org.aethercode.protocol.methods;

import org.aethercode.core.app.AppState;
import org.aethercode.core.compact.Compactor;
import org.aethercode.protocol.jsonrpc.JsonRpcError;
import org.aethercode.protocol.jsonrpc.JsonRpcProtocolException;
import org.aethercode.protocol.server.JsonRpcDispatcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * T-500 / design.md §5.4: registers the {@code compact/*} JSON-RPC
 * methods on a {@link JsonRpcDispatcher}. They are the user-facing
 * counterparts to the engine's internal {@link Compactor}
 * pipeline.
 *
 * <p>Methods exposed:
 * <ul>
 *   <li>{@code compact/run}     — T-190: trigger a compaction
 *       pass; returns layer + before/after token counts +
 *       elapsed milliseconds.</li>
 *   <li>{@code compact/status}  — T-191: report the
 *       {@code autoCompactDisabled} flag (circuit breaker)
 *       and the most recent {@code CompactEvent} (if any).</li>
 *   <li>{@code compact/reset}   — T-192: clear the
 *       {@code autoCompactDisabled} flag so the next event
 *       triggers an auto-compaction again.</li>
 *   <li>{@code compact/history} — T-193: return the last N
 *       compact events (default 50) for the LogViewer /
 *       TUI panel.</li>
 *   <li>{@code compact/probe}   — R419q (B6): measure ONE stored
 *       compaction for fidelity — hide turns of the pre-compaction
 *       history, let a frozen reconstructor restore them FROM THE
 *       SUMMARY ALONE, score the overlap.</li>
 * </ul>
 *
 * <p>The implementation is intentionally small — the heavy
 * lifting lives in the engine's {@link Compactor}. This class
 * only adapts that state to the JSON-RPC wire surface and keeps
 * the in-memory event ring buffer for {@code compact/history}.
 *
 * <p>★ R504: THE COMPACTOR IT TALKS ABOUT IS NOT THE ORPHAN ★ the
 * engine's compactor is the StructuredCompactor8 / StructuredCompactor
 * chain wrapped in a SlidingWindowCompactor.  This javadoc used to
 * name {@code CompactGate} as well, and that class has NO production
 * construction site.
 */
public final class CompactMethods {

    private static final Logger LOG = LoggerFactory.getLogger(CompactMethods.class);

    public static final String METHOD_RUN     = "compact/run";
    public static final String METHOD_STATUS  = "compact/status";
    public static final String METHOD_RESET   = "compact/reset";
    public static final String METHOD_HISTORY = "compact/history";
    /** R419q (B6): measure ONE stored compaction for fidelity. */
    public static final String METHOD_PROBE   = "compact/probe";

    private static final int DEFAULT_HISTORY_LIMIT = 50;
    private static final int MAX_HISTORY_LIMIT     = 500;

    /** Optional live compactor; if null, the methods are
     *  registered but the {@code compact/run} call returns
     *  a structured "not configured" reply. The TUI uses
     *  the structured reply to surface the missing wiring
     *  rather than crash. */
    private volatile Compactor compactor;

    /** R419m: the hook that actually RUNS a compaction.
     *
     *  <p>Before this round {@code compact/run} had no way to
     *  reach the engine: it returned a fixed
     *  {@code {ok:true, layer:0, beforeTokens:0, afterTokens:0}}
     *  and never called {@code Compactor.compact}. The daemon
     *  wires this to the engine's {@code compactNow(force)}, so
     *  the reply carries the real before/after numbers — and
     *  the circuit breaker below finally has a production
     *  caller. */
    private volatile CompactRunner runner;

    /** R419m: per-session consecutive failure counter feeding
     *  {@link #reportCompactFailure(String, int)}. */
    private final Map<String, AtomicInteger> consecutiveFailures
            = new ConcurrentHashMap<>();

    /** R419m: what actually runs a compaction. Implemented by
     *  the daemon (it owns the engine); kept as a functional
     *  interface so this class does not depend on the engine's
     *  API shape. */
    public interface CompactRunner {
        /**
         * @param force true to compact regardless of the trigger band
         * @return what the attempt did
         */
        org.aethercode.core.compact.CompactOutcome run(boolean force);
    }

    /**
     * R419q (B6): what actually MEASURES a compaction.
     *
     * <p>Implemented by the daemon (it owns the engine and its
     * snapshot store); kept as a functional interface so this class
     * does not depend on the engine's API shape. The probe asks a
     * frozen reconstructor to restore hidden turns of the
     * pre-compaction history <b>from the summary alone</b> and
     * scores the overlap — the first gauge that answers "was the
     * right thing kept" rather than "how much was thrown away".
     */
    public interface FidelityProbeRunner {
        /**
         * @param sessionId       the session the snapshot belongs to
         * @param compactionIndex the snapshot's index
         * @param blocks          how many turns to hide (≤ 0 ⇒ default)
         * @param seed            the masking seed
         * @return the probe result
         */
        Map<String, Object> probe(String sessionId, long compactionIndex, int blocks, long seed);
    }

    /** Per-session autoCompactDisabled flag. Keyed by
     *  sessionId. T-142 / design.md §2.6. */
    private final Map<String, Boolean> autoCompactDisabled
            = new ConcurrentHashMap<>();

    /** Ring buffer of recent compact events. We cap at
     *  {@link #MAX_HISTORY_LIMIT} entries and serve
     *  {@code compact/history} from the back. */
    private final List<CompactEvent> history = new ArrayList<>();
    private final AtomicLong totalEvents = new AtomicLong(0);

    public CompactMethods() {}

    public CompactMethods(Compactor compactor) {
        this.compactor = compactor;
    }

    /** Wire a live compactor (called by the daemon after
     *  the engine is up). */
    public void setCompactor(Compactor compactor) {
        this.compactor = compactor;
        LOG.info("compact: compactor {}", compactor == null ? "cleared" : "installed");
    }

    public Compactor compactor() { return compactor; }

    /** R419m: install the hook that actually runs a compaction. */
    public void setCompactRunner(CompactRunner r) {
        this.runner = r;
        LOG.info("compact: runner {}", r == null ? "cleared" : "installed");
    }

    /** R419m: the installed runner (may be null). */
    public CompactRunner compactRunner() { return runner; }

    /** R419q (B6): the hook that MEASURES a stored compaction. */
    private volatile FidelityProbeRunner fidelityProbeRunner;

    /** R419q (B6): install the fidelity probe runner. */
    public void setFidelityProbeRunner(FidelityProbeRunner r) {
        this.fidelityProbeRunner = r;
        LOG.info("compact: fidelity probe {}", r == null ? "cleared" : "installed");
    }

    /** R419q (B6): the installed probe runner (may be null). */
    public FidelityProbeRunner fidelityProbeRunner() { return fidelityProbeRunner; }

    // ------------------------------------------------------------------
    //  Registration
    // ------------------------------------------------------------------

    public void registerAll(JsonRpcDispatcher dispatcher) {
        Objects.requireNonNull(dispatcher, "dispatcher");
        dispatcher.register(METHOD_RUN,     this::run);
        dispatcher.register(METHOD_STATUS,  this::status);
        dispatcher.register(METHOD_RESET,   this::reset);
        dispatcher.register(METHOD_HISTORY, this::history);
        dispatcher.register(METHOD_PROBE,   this::probe);
    }

    // ------------------------------------------------------------------
    //  T-190 — compact/run
    // ------------------------------------------------------------------

    /**
     * {@code compact/run}. Triggers a compaction pass on the
     * current session's transcript. Optional params:
     * {@code from}, {@code upTo} (T-160/161 partial-compact
     * cutoffs) and {@code force} (bypass the token-budget
     * check). Returns a small report:
     * <pre>
     *   { ok, layer, beforeTokens, afterTokens, ms, skipped?, reason? }
     * </pre>
     */
    public Map<String, Object> run(Object params) {
        Map<String, Object> p = asMap(params);
        String sessionId = p.get("sessionId") instanceof String s && !s.isBlank()
                ? s : "default";
        boolean force = Boolean.TRUE.equals(p.get("force"));
        long t0 = System.currentTimeMillis();

        // Honor the circuit breaker. The TUI uses the
        // structured "skipped" reply to show a non-fatal
        // "auto-compact disabled" badge.
        if (Boolean.TRUE.equals(autoCompactDisabled.get(sessionId)) && !force) {
            // ★ R480: ts is WHEN, elapsedMs is HOW LONG ★ the refusal
            // never ran a compaction, so its duration is 0 and the
            // timestamp is the moment it was refused.
            CompactEvent ev = new CompactEvent(
                    "skipped", sessionId, t0, 0, 0, 0L, "auto-compact disabled");
            recordEvent(ev);
            Map<String, Object> r = eventToMap(ev);
            r.put("ok", false);
            r.put("skipped", true);
            r.put("compacted", false);
            r.put("reason", "auto_compact_disabled");
            return r;
        }

        // R419m: run it for real. The runner is the engine; the
        // reply carries the numbers the attempt actually produced.
        CompactRunner compactRunner = runner;
        if (compactRunner == null) {
            CompactEvent ev = new CompactEvent(
                    "skipped", sessionId, t0, 0, 0, 0L, "compactor not configured");
            recordEvent(ev);
            Map<String, Object> r = eventToMap(ev);
            r.put("ok", false);
            r.put("skipped", true);
            r.put("compacted", false);
            r.put("reason", "compactor not configured");
            return r;
        }

        org.aethercode.core.compact.CompactOutcome outcome;
        try {
            outcome = compactRunner.run(force);
        } catch (Exception e) {
            // R419m: a failed compaction feeds the circuit
            // breaker - this is the production caller
            // reportCompactFailure never had.
            int failures = consecutiveFailures
                    .computeIfAbsent(sessionId, k -> new AtomicInteger())
                    .incrementAndGet();
            reportCompactFailure(sessionId, failures);
            long ms = System.currentTimeMillis() - t0;
            CompactEvent ev = new CompactEvent(
                    "failed", sessionId, System.currentTimeMillis(), 0, 0, ms,
                    e.getMessage() == null ? e.toString() : e.getMessage());
            recordEvent(ev);
            Map<String, Object> r = eventToMap(ev);
            r.put("ok", false);
            r.put("compacted", false);
            r.put("failed", true);
            r.put("failureReason", ev.note());
            return r;
        }
        if (outcome == null) {
            CompactEvent ev = new CompactEvent(
                    "failed", sessionId, System.currentTimeMillis(), 0, 0,
                    System.currentTimeMillis() - t0,
                    "the compaction returned no outcome");
            recordEvent(ev);
            Map<String, Object> r = eventToMap(ev);
            r.put("ok", false);
            r.put("compacted", false);
            r.put("failed", true);
            r.put("failureReason", ev.note());
            return r;
        }

        if (outcome.compacted()) {
            consecutiveFailures.remove(sessionId);
        }
        long ms = System.currentTimeMillis() - t0;
        boolean failed = org.aethercode.core.compact.CompactOutcome.REASON_FAILED
                .equals(outcome.reason());
        CompactEvent ev = new CompactEvent(
                outcome.compacted() ? "compacted" : (failed ? "failed" : "skipped"),
                sessionId,
                System.currentTimeMillis(),
                outcome.beforeTokens(),
                outcome.afterTokens(),
                ms,
                outcome.reason());
        // ★ R480: THE ENGINE OWNS THE EVENT ★ an attempt that reached
        // the compactor was ALREADY published by the engine (see
        // QueryEngine.publishCompaction) -- recording it here too
        // would put the same compaction in the history twice, under
        // two slightly different renderings.  An attempt that never
        // reached the compactor was NOT published, so this layer
        // records it, and says why.
        if (!outcome.attempted()) {
            recordEvent(ev);
        }
        // ★ R480: A FAILED COMPACTION IS A FAILURE ★ the engine
        // reports it as REASON_FAILED; the reply must say so, and the
        // circuit breaker must count it.  Before this round the SDK
        // wrapper turned the exception into a plain decline, so the
        // breaker never tripped and the panel's "auto-compact OFF"
        // badge could never appear.
        if (failed) {
            int failures = consecutiveFailures
                    .computeIfAbsent(sessionId, k -> new AtomicInteger())
                    .incrementAndGet();
            reportCompactFailure(sessionId, failures);
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ok", outcome.compacted());
        r.put("compacted", outcome.compacted());
        r.put("layer", layerOf(outcome.strategy()));
        r.put("strategy", outcome.strategy());
        r.put("beforeMessages", outcome.beforeMessages());
        r.put("afterMessages", outcome.afterMessages());
        r.put("beforeTokens", outcome.beforeTokens());
        r.put("afterTokens", outcome.afterTokens());
        r.put("ms", ms);
        r.put("reason", outcome.reason());
        if (!outcome.compacted()) {
            r.put("skipped", !failed);
            r.put("failed", failed);
        }
        return r;
    }

    /** R419m: the TUI's {@code layer} is 1|2|3. Map the compact
     *  strategy's wire name onto it: summary8 = 1 (the deepest
     *  structured summary), summary7 = 2, sliding-window = 3
     *  (no LLM round trip). */
    private static int layerOf(String strategy) {
        if (strategy == null) return 1;
        switch (strategy) {
            case "summary7": return 2;
            case "summarySliding": return 3;
            default: return 1;
        }
    }

    // ------------------------------------------------------------------
    //  R419q (B6) — compact/probe
    // ------------------------------------------------------------------

    /**
     * {@code compact/probe}. MEASURES one stored compaction for
     * fidelity — the first RPC that answers "was the right thing
     * kept" instead of "how much was thrown away".
     *
     * <p>Params: {@code sessionId} (required), {@code compactionIndex}
     * (required), {@code blocks} (optional — how many turns to hide)
     * and {@code seed} (optional — the masking seed; the same seed
     * hides the same turns, so two probes of the same compaction are
     * comparable). A seed of 0 means "derive it from the content".
     *
     * <p>Reply: {@code { ok, ran, score, precision, recall,
     * lengthPenalty, maskedBlocks, referenceTokens,
     * reconstructedTokens, error? }}.
     */
    public Map<String, Object> probe(Object params) {
        Map<String, Object> p = asMap(params);
        String sessionId = p.get("sessionId") instanceof String s && !s.isBlank()
                ? s : null;
        if (sessionId == null) return probeError("sessionId is required");
        long index;
        Object idx = p.get("compactionIndex");
        if (idx instanceof Number n) {
            index = n.longValue();
        } else if (idx instanceof String s2 && !s2.isBlank()) {
            try {
                index = Long.parseLong(s2.trim());
            } catch (NumberFormatException e) {
                return probeError("compactionIndex must be an integer");
            }
        } else {
            return probeError("compactionIndex is required");
        }
        int blocks = p.get("blocks") instanceof Number bn ? bn.intValue() : 0;
        long seed = p.get("seed") instanceof Number sn ? sn.longValue() : 0L;
        FidelityProbeRunner r = fidelityProbeRunner;
        if (r == null) return probeError("fidelity probe not configured");
        Map<String, Object> out;
        try {
            out = r.probe(sessionId, index, blocks, seed);
        } catch (Exception e) {
            return probeError("probe failed: "
                    + (e.getMessage() == null ? e.toString() : e.getMessage()));
        }
        if (out == null) return probeError("the probe returned nothing");
        Map<String, Object> res = new LinkedHashMap<>(out);
        res.put("ok", Boolean.TRUE.equals(out.get("ran")));
        return res;
    }

    private static Map<String, Object> probeError(String reason) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", false);
        m.put("ran", false);
        m.put("score", 0.0);
        m.put("error", reason);
        return m;
    }

    // ------------------------------------------------------------------
    //  T-191 — compact/status
    // ------------------------------------------------------------------

    /**
     * {@code compact/status}. Returns the live state of the
     * per-session circuit breaker plus the most recent
     * {@link CompactEvent} (if any). Pure read; does not
     * mutate state.
     */
    public Map<String, Object> status(Object params) {
        Map<String, Object> p = asMap(params);
        String sessionId = p.get("sessionId") instanceof String s && !s.isBlank()
                ? s : "default";
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ok", true);
        r.put("sessionId", sessionId);
        r.put("autoCompactDisabled",
                Boolean.TRUE.equals(autoCompactDisabled.get(sessionId)));
        synchronized (history) {
            if (!history.isEmpty()) {
                r.put("lastEvent", eventToMap(history.get(history.size() - 1)));
            } else {
                r.put("lastEvent", null);
            }
        }
        r.put("totalEvents", totalEvents.get());
        return r;
    }

    // ------------------------------------------------------------------
    //  T-192 — compact/reset
    // ------------------------------------------------------------------

    /**
     * {@code compact/reset}. Clears the
     * {@code autoCompactDisabled} flag for the session so
     * the next auto-compaction attempt is allowed. Returns
     * {@code {ok: true, sessionId, autoCompactDisabled: false}}.
     */
    public Map<String, Object> reset(Object params) {
        Map<String, Object> p = asMap(params);
        String sessionId = p.get("sessionId") instanceof String s && !s.isBlank()
                ? s : "default";
        boolean wasDisabled = autoCompactDisabled.remove(sessionId) != null;
        // R419m: the reset also clears the consecutive-failure
        // count, otherwise the next failure would trip the
        // breaker immediately after the user reset it.
        consecutiveFailures.remove(sessionId);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ok", true);
        r.put("sessionId", sessionId);
        r.put("autoCompactDisabled", false);
        r.put("wasDisabled", wasDisabled);
        LOG.info("compact/reset session={} wasDisabled={}", sessionId, wasDisabled);
        return r;
    }

    // ------------------------------------------------------------------
    //  T-193 — compact/history
    // ------------------------------------------------------------------

    /**
     * {@code compact/history}. Returns the last N
     * {@link CompactEvent}s as a JSON array (newest first).
     * The default limit is 50; the hard cap is 500 to keep
     * the wire payload bounded.
     */
    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> history(Object params) {
        Map<String, Object> p = asMap(params);
        int limit = DEFAULT_HISTORY_LIMIT;
        Object l = p.get("limit");
        if (l instanceof Number n) {
            limit = Math.max(1, Math.min(MAX_HISTORY_LIMIT, n.intValue()));
        } else if (l instanceof String s && !s.isBlank()) {
            try { limit = Math.max(1, Math.min(MAX_HISTORY_LIMIT, Integer.parseInt(s.trim()))); }
            catch (NumberFormatException ignore) { /* fall through */ }
        }
        List<Map<String, Object>> out = new ArrayList<>();
        synchronized (history) {
            int from = Math.max(0, history.size() - limit);
            for (int i = history.size() - 1; i >= from; i--) {
                out.add(eventToMap(history.get(i)));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------
    //  Internal: event recording (callable from AetherCodeMethods / engine).
    // ------------------------------------------------------------------

    /** Record a {@link CompactEvent} from the engine's own
     *  listener stream. The TUI uses the ring buffer to
     *  show the last 5-10 compactions in the status bar. */
    public void recordEvent(CompactEvent ev) {
        Objects.requireNonNull(ev, "ev");
        totalEvents.incrementAndGet();
        synchronized (history) {
            history.add(ev);
            while (history.size() > MAX_HISTORY_LIMIT) {
                history.remove(0);
            }
        }
    }

    /**
     * ★ R480: THE ENGINE'S COMPACTION EVENT, RENDERED ★
     *
     * <p>★ WHY THIS EXISTS ★ the engine compacts on its own initiative
     * (the pre-flight run at the start of every turn) and used to
     * announce nothing -- so the history only ever held the
     * compactions somebody ASKED for over RPC.  The automatic ones,
     * which are the ones that actually happen, were invisible.
     *
     * <p>★ THE ENGINE OWNS THE FACT ★ this method only RENDERS an
     * outcome the engine produced; it never decides whether a
     * compaction happened.  The engine's own taxonomy says whether
     * an attempt reached the compactor at all
     * ({@link org.aethercode.core.compact.CompactOutcome#attempted()}),
     * and an attempt that did not is not an event.
     *
     * @param sessionId the session the compaction happened in
     * @param outcome   the engine's outcome
     */
    public void recordEngineOutcome(
            String sessionId,
            org.aethercode.core.compact.CompactOutcome outcome) {
        if (outcome == null) return;
        if (!outcome.attempted()) return;
        boolean failed = org.aethercode.core.compact.CompactOutcome.REASON_FAILED
                .equals(outcome.reason());
        recordEvent(new CompactEvent(
                outcome.compacted() ? "compacted" : (failed ? "failed" : "skipped"),
                sessionId == null ? "default" : sessionId,
                System.currentTimeMillis(),
                outcome.beforeTokens(),
                outcome.afterTokens(),
                outcome.elapsedMs(),
                outcome.reason()));
    }

    /** Engine hook: trip the circuit breaker for a session
     *  after the configured number of consecutive
     *  failures. The T-141 / §2.6 contract says
     *  "after 3 failures, set autoCompactDisabled = true"
     *  — the engine reports the failure here, the method
     *  is responsible for flipping the flag. */
    public void reportCompactFailure(String sessionId, int consecutiveFailures) {
        Objects.requireNonNull(sessionId, "sessionId");
        if (consecutiveFailures >= 3) {
            autoCompactDisabled.put(sessionId, Boolean.TRUE);
            LOG.warn("compact circuit breaker tripped for session={} after {} consecutive failures",
                    sessionId, consecutiveFailures);
        }
    }

    // ------------------------------------------------------------------
    //  DTO
    // ------------------------------------------------------------------

    /**
     * Compact event shape. Kept tiny — the LogViewer /
     * TUI pair this with the existing stream_event
     * notification to render the full event detail.
     *
     * <p>★ R480: THE EVENT CARRIES ITS OWN TIMESTAMP ★
     *
     * <p>★ WHY ★ the client reads {@code lastEvent.ts} to answer
     * "when did the last compaction happen?" -- and the daemon never
     * sent a {@code ts}.  The client's declared type had one, so the
     * type read as if the field were there; on the wire it was not,
     * and the panel's "last compaction" line stayed empty forever.
     *
     * <p>★ AND WHY {@code elapsedMs} IS NOT THE TIMESTAMP ★ the two
     * are different facts: {@code ts} is WHEN, {@code elapsedMs} is
     * HOW LONG.  The refusals used to pass a wall-clock millisecond
     * into the {@code elapsedMs} slot, so the history claimed a
     * compaction took 1.7 trillion milliseconds.
     */
    public record CompactEvent(
            String kind,
            String sessionId,
            long ts,
            long beforeTokens,
            long afterTokens,
            long elapsedMs,
            String note) {
    }

    private static Map<String, Object> eventToMap(CompactEvent ev) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("kind",         ev.kind());
        r.put("sessionId",    ev.sessionId());
        // ★ R480: the timestamp the client reads ★
        r.put("ts",           ev.ts());
        r.put("beforeTokens", ev.beforeTokens());
        r.put("afterTokens",  ev.afterTokens());
        r.put("ms",           ev.elapsedMs());
        r.put("note",         ev.note());
        return r;
    }

    private static Map<String, Object> asMap(Object params) {
        if (params == null) return java.util.Collections.emptyMap();
        if (!(params instanceof Map)) {
            throw new JsonRpcProtocolException(
                    "compact/* params must be an object",
                    JsonRpcError.invalidParams("expected object"));
        }
        return (Map<String, Object>) params;
    }
}
