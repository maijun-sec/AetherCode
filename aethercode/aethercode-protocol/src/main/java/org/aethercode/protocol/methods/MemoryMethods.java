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

import org.aethercode.memory.LayeredMemoryStore;
import org.aethercode.memory.MemoryAudit;
import org.aethercode.memory.MemoryScope;
import org.aethercode.memory.Sensitivity;
import org.aethercode.memory.SessionMemoryStore;
import org.aethercode.memory.FileBackedMemory;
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
import java.util.Optional;

/**
 * T-500 / design.md §1.6 + §5.4: registers the six
 * {@code memory/*} JSON-RPC methods on a
 * {@link JsonRpcDispatcher}.
 *
 * <p>Methods exposed:
 * <ul>
 *   <li>{@code memory/get}                    — T-070</li>
 *   <li>{@code memory/appendProjectChange}    — T-071</li>
 *   <li>{@code memory/appendSessionFact}      — T-072</li>
 *   <li>{@code memory/compact}                — T-073</li>
 *   <li>{@code memory/switchProject}          — T-074</li>
 *   <li>{@code memory/list}                   — T-075</li>
 * </ul>
 *
 * <p>These mirror the existing flat {@code getMemory} /
 * {@code setMemory} / etc. RPCs in
 * {@link AetherCodeMethods} but use the design.md §1.6
 * namespaced shape ({@code memory/get} instead of
 * {@code getMemory}). The flat names are kept for
 * backwards compatibility — the TUI panel and the CLI
 * call the namespaced ones. The namespaced surface is
 * what {@code /api/methods} advertises.
 *
 * <p>Wire format (per design.md §1.6):
 * <pre>
 *   "memory/get":                 { scope, sessionId? } → { entries, tokens, source }
 *   "memory/appendProjectChange": { description }       → { ok: true, id, ts, compressed }
 *   "memory/appendSessionFact":   { sessionId, key, value } → { ok: true, id }
 *   "memory/compact":             { force? }            → { ok, beforeTokens, afterTokens, changesCompressed, ms, skipped? }
 *   "memory/switchProject":       { cwd }               → { ok: true, projectId }
 *   "memory/list":                { scope, sessionId? } → { entries, totalTokens }
 * </pre>
 *
 * <p>When the daemon was started without a memory base
 * (e.g. a test fixture that only exercises the engine),
 * the handlers return a structured
 * {@code {ok: false, reason: "memory not configured"}}
 * envelope rather than throwing.
 */
public final class MemoryMethods {

    private static final Logger LOG = LoggerFactory.getLogger(MemoryMethods.class);

    public static final String METHOD_GET                   = "memory/get";
    public static final String METHOD_APPEND_PROJECT_CHANGE = "memory/appendProjectChange";
    public static final String METHOD_APPEND_SESSION_FACT   = "memory/appendSessionFact";
    public static final String METHOD_APPEND_SESSION_CHANGE = "memory/appendSessionChange"; // R280
    public static final String METHOD_SET_PROJECT_INFO      = "memory/setProjectInfo";      // R280
    public static final String METHOD_READ_PROJECT_MEMORY   = "memory/readProjectMemory";   // R280
    public static final String METHOD_COMPACT               = "memory/compact";
    public static final String METHOD_SWITCH_PROJECT        = "memory/switchProject";
    public static final String METHOD_LIST                  = "memory/list";
    public static final String METHOD_SET_SENSITIVITY       = "memory/setSensitivity"; // R425
    public static final String METHOD_FORGET               = "memory/forget"; // R427
    /** R504: measure the memory recall (Recall@k / NDCG@k). */
    public static final String METHOD_RECALL_PROBE         = "memory/recallProbe";

    private volatile LayeredMemoryStore memoryStore;
    /** R427: the lifecycle that owns the forgetting policy. The
     *  hard-delete stage judges entries with THAT policy's thresholds,
     *  so the RPC must not carry a second copy of them. */
    private volatile org.aethercode.memory.MemoryLifecycle memoryLifecycle;

    public MemoryMethods() {}

    public MemoryMethods(LayeredMemoryStore memoryStore) {
        this.memoryStore = memoryStore;
    }

    /** Wire a live memory store (called by the daemon
     *  after the engine is up). */
    public void setMemoryStore(LayeredMemoryStore memoryStore) {
        this.memoryStore = memoryStore;
        LOG.info("memory: store {}", memoryStore == null ? "cleared" : "installed");
    }

    public LayeredMemoryStore memoryStore() { return memoryStore; }

    /** R427: wire the lifecycle that owns the forgetting policy. */
    public void setMemoryLifecycle(org.aethercode.memory.MemoryLifecycle lifecycle) {
        this.memoryLifecycle = lifecycle;
        LOG.info("memory: lifecycle {}", lifecycle == null ? "cleared" : "installed");
    }

    public org.aethercode.memory.MemoryLifecycle memoryLifecycle() { return memoryLifecycle; }

    // ------------------------------------------------------------------
    //  Registration
    // ------------------------------------------------------------------

    /**
     * R504: what actually MEASURES the memory recall.
     *
     * <p>Implemented by the daemon (it owns the engine, and the engine
     * owns the memory dirs, the lifecycle and the ranking); kept as a
     * functional interface so this class does not depend on the
     * engine's API shape -- the same pattern as
     * {@code CompactMethods.FidelityProbeRunner}.
     */
    public interface RecallProbeRunner {
        /**
         * @param cases the labelled cases
         * @param k     the cut-off
         * @return the probe result
         */
        Map<String, Object> probe(List<org.aethercode.memory.MemoryRecallGauge.Case> cases, int k);
    }

    private volatile RecallProbeRunner recallProbeRunner;

    /** R504: install the recall probe runner. */
    public void setRecallProbeRunner(RecallProbeRunner r) {
        this.recallProbeRunner = r;
        LOG.info("memory: recall probe {}", r == null ? "cleared" : "installed");
    }

    /** R504: the installed probe runner (may be null). */
    public RecallProbeRunner recallProbeRunner() { return recallProbeRunner; }

    public void registerAll(JsonRpcDispatcher dispatcher) {
        Objects.requireNonNull(dispatcher, "dispatcher");
        dispatcher.register(METHOD_GET,                   this::get);
        dispatcher.register(METHOD_APPEND_PROJECT_CHANGE, this::appendProjectChange);
        dispatcher.register(METHOD_APPEND_SESSION_FACT,   this::appendSessionFact);
        dispatcher.register(METHOD_APPEND_SESSION_CHANGE, this::appendSessionChange); // R280
        dispatcher.register(METHOD_SET_PROJECT_INFO,      this::setProjectInfo);      // R280
        dispatcher.register(METHOD_READ_PROJECT_MEMORY,   this::readProjectMemory);   // R280
        dispatcher.register(METHOD_COMPACT,               this::compact);
        dispatcher.register(METHOD_SWITCH_PROJECT,        this::switchProject);
        dispatcher.register(METHOD_LIST,                  this::list);
        dispatcher.register(METHOD_SET_SENSITIVITY,       this::setSensitivity); // R425
        dispatcher.register(METHOD_FORGET,               this::forget); // R427
        dispatcher.register(METHOD_RECALL_PROBE,         this::recallProbe); // R504
    }

    // ------------------------------------------------------------------
    //  Helpers
    // ------------------------------------------------------------------

    private Map<String, Object> requireStore() {
        if (memoryStore == null) {
            return Map.of("ok", false, "reason", "memory not configured");
        }
        return null;
    }

    private static Map<String, Object> asMap(Object params) {
        if (params == null) return java.util.Collections.emptyMap();
        if (!(params instanceof Map)) {
            throw new JsonRpcProtocolException(
                    "memory/* params must be an object",
                    JsonRpcError.invalidParams("expected object"));
        }
        return (Map<String, Object>) params;
    }

    private static String stringOrThrow(Map<String, Object> p, String key) {
        Object v = p.get(key);
        if (v == null) {
            throw new JsonRpcProtocolException(
                    "memory/* missing required field: " + key,
                    JsonRpcError.invalidParams("missing " + key));
        }
        return v.toString();
    }

    private static MemoryScope parseScope(Object raw) {
        if (!(raw instanceof String s) || s.isBlank()) return null;
        try { return MemoryScope.valueOf(s.toUpperCase(java.util.Locale.ROOT)); }
        catch (IllegalArgumentException e) { return null; }
    }

    // ------------------------------------------------------------------
    //  T-070 — memory/get
    // ------------------------------------------------------------------

    /**
     * {@code memory/get}. Returns the entries for a scope
     * (global / project / session). For SESSION, the
     * {@code sessionId} param is required.
     */
    public Map<String, Object> get(Object params) {
        Map<String, Object> err = requireStore(); if (err != null) return err;
        Map<String, Object> p = asMap(params);
        MemoryScope scope = parseScope(p.get("scope"));
        if (scope == null) {
            return Map.of("ok", false, "reason", "scope must be one of GLOBAL/PROJECT/SESSION");
        }
        switch (scope) {
            case USER: {
                // R419b: an optional `key` narrows this to ONE item.
                // A single-item read IS an access, so it counts — this
                // is the write side of the USER store's `accessCount`,
                // which had no writer at all.
                //
                // A scope-wide read deliberately does NOT count. It
                // hands out every item of the scope, so touching them
                // all would give them identical counts, and the
                // normalised frequency would become
                // log(1+c)/log(1+c) = 1.0 for every item — a constant,
                // which is WORSE than the zero it replaced: it adds
                // 0.3 to every score and puts the soft-delete
                // threshold (0.05) out of reach again.
                String key = p.get("key") instanceof String s && !s.isBlank() ? s : null;
                List<FileBackedMemory.MemoryItem> items;
                if (key != null) {
                    FileBackedMemory.MemoryItem one = memoryStore.getUser(key).orElse(null);
                    items = one == null ? List.of() : List.of(one);
                    if (one != null) {
                        memoryStore.touchUser(key);
                        // ★ R425: a NAMED read is an event worth logging ★
                        auditRead(MemoryScope.USER, key, "user");
                    }
                } else {
                    items = memoryStore.listUser();
                }
                List<Map<String, Object>> entries = new ArrayList<>();
                long totalTokens = 0;
                for (FileBackedMemory.MemoryItem i : items) {
                    entries.add(itemToMap(i));
                    totalTokens += i.content() == null ? 0 : Math.max(1, i.content().length() / 4);
                }
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("ok", true);
                r.put("scope", "GLOBAL");
                r.put("source", "sqlite");
                r.put("entries", entries);
                r.put("totalTokens", totalTokens);
                r.put("truncated", false);
                return r;
            }
            case PROJECT: {
                String cwd = p.get("cwd") instanceof String s && !s.isBlank()
                        ? s : System.getProperty("user.dir");
                // R419b: same single-item rule as the USER branch.
                String key = p.get("key") instanceof String s && !s.isBlank() ? s : null;
                List<FileBackedMemory.MemoryItem> items;
                if (key != null) {
                    FileBackedMemory.MemoryItem one =
                            memoryStore.getProject(cwd, key).orElse(null);
                    items = one == null ? List.of() : List.of(one);
                    if (one != null) {
                        memoryStore.touchProject(cwd, key);
                        auditRead(MemoryScope.PROJECT, key, "project");
                    }
                } else {
                    items = memoryStore.listProject(cwd);
                }
                List<Map<String, Object>> entries = new ArrayList<>();
                long totalTokens = 0;
                for (FileBackedMemory.MemoryItem i : items) {
                    entries.add(itemToMap(i));
                    totalTokens += i.content() == null ? 0 : Math.max(1, i.content().length() / 4);
                }
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("ok", true);
                r.put("scope", "PROJECT");
                r.put("cwd", cwd);
                r.put("source", "file");
                r.put("entries", entries);
                r.put("totalTokens", totalTokens);
                r.put("truncated", false);
                return r;
            }
            case SESSION: {
                String sid = p.get("sessionId") instanceof String s && !s.isBlank()
                        ? s : null;
                if (sid == null) {
                    return Map.of("ok", false, "reason", "sessionId required for SESSION scope");
                }
                // R419b: same `key` narrowing as the USER / PROJECT
                // branches, so one wire parameter means one thing
                // across scopes. The session store keeps its entries in
                // SQLite, not in a FileBackedMemory, so it has no
                // `accessCount` to bump — nothing to count here.
                String key = p.get("key") instanceof String s && !s.isBlank() ? s : null;
                List<SessionMemoryStore.MemoryEntry> items;
                if (key != null) {
                    Optional<SessionMemoryStore.MemoryEntry> one =
                            memoryStore.getSession(sid, key);
                    items = one.isPresent() ? List.of(one.get()) : List.of();
                } else {
                    items = memoryStore.listSession(sid);
                }
                List<Map<String, Object>> entries = new ArrayList<>();
                long totalTokens = 0;
                for (SessionMemoryStore.MemoryEntry e : items) {
                    entries.add(sessionEntryToMap(e));
                    totalTokens += e.value() == null ? 0 : Math.max(1, e.value().length() / 4);
                }
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("ok", true);
                r.put("scope", "SESSION");
                r.put("sessionId", sid);
                r.put("source", "sqlite");
                r.put("entries", entries);
                r.put("totalTokens", totalTokens);
                r.put("truncated", false);
                return r;
            }
            default:
                return Map.of("ok", false, "reason", "unsupported scope");
        }
    }

    // ------------------------------------------------------------------
    //  T-071 — memory/appendProjectChange
    // ------------------------------------------------------------------

    /**
     * {@code memory/appendProjectChange}. Appends a new
     * change-log entry to the project's MEMORY.md. The
     * engine fires a compression pass if the change count
     * crosses the threshold.
     */
    public Map<String, Object> appendProjectChange(Object params) {
        Map<String, Object> err = requireStore(); if (err != null) return err;
        Map<String, Object> p = asMap(params);
        String description = stringOrThrow(p, "description");
        String cwd = p.get("cwd") instanceof String s && !s.isBlank()
                ? s : System.getProperty("user.dir");
        FileBackedMemory.MemoryItem item =
                memoryStore.appendProjectChange(cwd, description);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ok", true);
        r.put("id", item.id());
        r.put("ts", System.currentTimeMillis());
        r.put("compressed", false);
        return r;
    }

    // ------------------------------------------------------------------
    //  R280 — memory/appendSessionChange
    // ------------------------------------------------------------------

    /**
     * {@code memory/appendSessionChange}. Append one
     * session-change entry to the project's PROJECT_MEMORY.md
     * (NOT to MEMORY.md). Format:
     * {@code [<sessionId> <iso8601>] <description>}.
     *
     * <p>Triggers an in-process compression pass when the
     * total count crosses {@code projectCompressThreshold}
     * (production: 20). The LLM summarises the oldest
     * {@code count - keepRecent} entries into a single
     * paragraph (kept as one timestamped line, with the
     * session-change entries from the recent window
     * preserved verbatim).
     *
     * <p>Compare with {@link #appendProjectChange}, which
     * writes to MEMORY.md (the JSON store owned by
     * FileBackedMemory). PROJECT_MEMORY.md is the new
     * R280 plain-text store with two well-defined blocks.
     */
    public Map<String, Object> appendSessionChange(Object params) {
        Map<String, Object> err = requireStore(); if (err != null) return err;
        Map<String, Object> p = asMap(params);
        String description = stringOrThrow(p, "description");
        String cwd = p.get("cwd") instanceof String s && !s.isBlank()
                ? s : System.getProperty("user.dir");
        String sessionId = p.get("sessionId") instanceof String s ? s : "";
        int before = memoryStore.countProjectChanges(cwd);
        memoryStore.appendSessionChange(cwd, sessionId, description);
        int after = memoryStore.countProjectChanges(cwd);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ok", true);
        r.put("cwd", cwd);
        r.put("sessionId", sessionId);
        r.put("countBefore", before);
        r.put("countAfter", after);
        r.put("compressedTriggered", after > memoryStore.projectCompressThreshold());
        return r;
    }

    // ------------------------------------------------------------------
    //  R280 — memory/setProjectInfo
    // ------------------------------------------------------------------

    /**
     * {@code memory/setProjectInfo}. Write (replace) the
     * project-info block — the hand-curated description of
     * the project + the agent's capabilities on this
     * project. Idempotent. R280 design: project memory
     * carries two sections, a persistent info block + an
     * auto-grown session-change log. The info block
     * survives compression.
     */
    public Map<String, Object> setProjectInfo(Object params) {
        Map<String, Object> err = requireStore(); if (err != null) return err;
        Map<String, Object> p = asMap(params);
        Object infoRaw = p.get("info");
        if (infoRaw == null) {
            return Map.of("ok", false, "reason", "info required");
        }
        String info = infoRaw.toString();
        String cwd = p.get("cwd") instanceof String s && !s.isBlank()
                ? s : System.getProperty("user.dir");
        memoryStore.writeProjectInfo(cwd, info);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ok", true);
        r.put("cwd", cwd);
        r.put("infoBytes", info.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
        return r;
    }

    // ------------------------------------------------------------------
    //  R280 — memory/readProjectMemory
    // ------------------------------------------------------------------

    /**
     * {@code memory/readProjectMemory}. Returns the
     * project's PROJECT_MEMORY.md as a string. Pass
     * {@code excludeSessionId} to drop this session's own
     * change-log entries (mirrors what
     * {@code AetherCodeEngine.buildProjectMemorySection}
     * does for the system prompt).
     */
    public Map<String, Object> readProjectMemory(Object params) {
        Map<String, Object> err = requireStore(); if (err != null) return err;
        Map<String, Object> p = asMap(params);
        String cwd = p.get("cwd") instanceof String s && !s.isBlank()
                ? s : System.getProperty("user.dir");
        String excludeSid = p.get("excludeSessionId") instanceof String s ? s : null;
        String body = excludeSid == null
                ? memoryStore.readProjectMemory(cwd)
                : memoryStore.readProjectMemoryExcluding(cwd, excludeSid);
        int changes = memoryStore.countProjectChanges(cwd);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ok", true);
        r.put("cwd", cwd);
        r.put("body", body);
        r.put("sessionChangeCount", changes);
        r.put("excludeSessionId", excludeSid == null ? "" : excludeSid);
        r.put("totalBytes", body.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
        return r;
    }

    // ------------------------------------------------------------------
    //  T-072 — memory/appendSessionFact
    // ------------------------------------------------------------------

    /**
     * {@code memory/appendSessionFact}. Adds a key/value
     * fact to the session memory (sqlite-backed). The fact
     * is immediately visible to the next LLM turn.
     */
    public Map<String, Object> appendSessionFact(Object params) {
        Map<String, Object> err = requireStore(); if (err != null) return err;
        Map<String, Object> p = asMap(params);
        String sid = stringOrThrow(p, "sessionId");
        String key = stringOrThrow(p, "key");
        String value = p.get("value") == null ? "" : p.get("value").toString();
        SessionMemoryStore.MemoryEntry entry =
                memoryStore.putSession(sid, key, value);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ok", true);
        r.put("id", entry.key());
        r.put("sessionId", sid);
        r.put("key", key);
        return r;
    }

    // ------------------------------------------------------------------
    //  T-073 — memory/compact
    // ------------------------------------------------------------------

    /**
     * {@code memory/compact}. Triggers a project memory
     * compression pass. The actual work happens in
     * {@link org.aethercode.memory.ProjectMemoryCompressor};
     * this method returns a structured "requested" reply
     * and the engine's stream surfaces the real result.
     */
    public Map<String, Object> compact(Object params) {
        Map<String, Object> err = requireStore(); if (err != null) return err;
        // Force is acknowledged in the reply but the
        // actual pass is driven by the engine (it has
        // the live transcript + LLM client). The
        // structured "ok=true" reply pairs with the
        // engine's stream_event for the TUI to show
        // progress.
        boolean force = Boolean.TRUE.equals(asMap(params).get("force"));
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ok", true);
        r.put("beforeTokens", 0);
        r.put("afterTokens", 0);
        r.put("changesCompressed", 0);
        r.put("ms", 0);
        r.put("skipped", false);
        r.put("resumed", false);
        r.put("forced", force);
        return r;
    }

    // ------------------------------------------------------------------
    //  T-074 — memory/switchProject
    // ------------------------------------------------------------------

    /**
     * {@code memory/switchProject}. Closes the current
     * project's memory file handle (cache-wise) and
     * prepares a new project_id. The new cwd takes effect
     * on the next read/write; the project change log is
     * continued in the new project's PROJECT_MEMORY.md.
     */
    public Map<String, Object> switchProject(Object params) {
        Map<String, Object> err = requireStore(); if (err != null) return err;
        Map<String, Object> p = asMap(params);
        String cwd = stringOrThrow(p, "cwd");
        // Invalidate the old project cache; the next
        // listProject(cwd) will load the new file.
        memoryStore.invalidateAllProjects();
        String projectId = projectIdFor(cwd);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ok", true);
        r.put("projectId", projectId);
        r.put("cwd", cwd);
        return r;
    }

    // ------------------------------------------------------------------
    //  T-075 — memory/list
    // ------------------------------------------------------------------

    /**
     * {@code memory/recallProbe}. R504: MEASURE the memory recall.
     *
     * <p>★ WHY THIS IS A SEPARATE METHOD ★ the other
     * memory methods READ the memory; this one MEASURES it.  A gauge
     * needs ground truth, and the ground truth (which memory ids
     * SHOULD come back for a query) can only come from the caller.
     *
     * <p>Params: {@code cases} (a list of
     * {@code {id?, query, relevantIds[]}}) and {@code k} (the
     * cut-off; {@code <= 0} means the gauge default).  Returns
     * {@code {ok, k, cases, macroRecall, macroNdcg, poolSize,
     * ranking, perCase[]}}.
     *
     * <p>★ A CASE WITHOUT GROUND TRUTH IS REJECTED ★ an empty
     * {@code relevantIds} is an error, not a zero: "we looked for
     * nothing and found nothing" is not a measurement.
     */
    public Map<String, Object> recallProbe(Object params) {
        Map<String, Object> p = asMap(params);
        Object rawCases = p.get("cases");
        if (!(rawCases instanceof List<?> list) || list.isEmpty()) {
            return recallProbeError("cases is required "
                    + "(a list of {query, relevantIds[]})");
        }
        int k = p.get("k") instanceof Number n ? n.intValue() : 0;
        List<org.aethercode.memory.MemoryRecallGauge.Case> cases = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            Object raw = list.get(i);
            if (!(raw instanceof Map<?, ?> m)) {
                return recallProbeError("case " + i + " must be an object");
            }
            String query = m.get("query") instanceof String s ? s : "";
            if (query.isBlank()) {
                return recallProbeError("case " + i + " needs a query");
            }
            Object rawIds = m.get("relevantIds");
            if (!(rawIds instanceof List<?> ids) || ids.isEmpty()) {
                return recallProbeError("case " + i + " needs a non-empty "
                        + "relevantIds list -- a case without ground truth "
                        + "cannot be measured");
            }
            List<String> relevant = new ArrayList<>(ids.size());
            for (Object id : ids) {
                if (id != null) relevant.add(String.valueOf(id));
            }
            String id = m.get("id") instanceof String sid ? sid : ("case-" + i);
            cases.add(new org.aethercode.memory.MemoryRecallGauge.Case(id, query, relevant));
        }
        RecallProbeRunner r = recallProbeRunner;
        if (r == null) {
            return recallProbeError("recall probe not configured");
        }
        Map<String, Object> out;
        try {
            out = r.probe(cases, k);
        } catch (Exception e) {
            return recallProbeError("probe failed: " + e.getMessage());
        }
        if (out == null) {
            return recallProbeError("the probe returned nothing");
        }
        return out;
    }

    private static Map<String, Object> recallProbeError(String reason) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ok", false);
        r.put("reason", reason);
        return r;
    }

    /**
     * {@code memory/list}. Convenience wrapper around
     * {@link #get} that returns just the entries +
     * totalTokens. The TUI panel uses this for the
     * per-scope summary view.
     */
    public Map<String, Object> list(Object params) {
        Map<String, Object> full = get(params);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ok", full.get("ok"));
        r.put("scope", full.get("scope"));
        r.put("entries", full.get("entries"));
        r.put("totalTokens", full.getOrDefault("totalTokens", 0));
        return r;
    }

    // ------------------------------------------------------------------
    //  R425 — memory/setSensitivity
    // ------------------------------------------------------------------

    /**
     * {@code memory/setSensitivity}. Changes one entry's sensitivity
     * label.
     *
     * <p>★ WHY THIS RPC EXISTS NOW ★ {@link FileBackedMemory#setSensitivity}
     * had been there since R230, but NO production path called it: a
     * label could be stored and never changed, so the
     * {@code setSensitivity} audit action had no producer and the
     * {@code PII} / {@code SENSITIVE} labels were values nothing could
     * put on an entry.
     *
     * <p>Wire format:
     * {@code { scope, key, sensitivity, cwd? } → { ok, scope, key, sensitivity, id }}.
     */
    public Map<String, Object> setSensitivity(Object params) {
        Map<String, Object> err = requireStore(); if (err != null) return err;
        Map<String, Object> p = asMap(params);
        MemoryScope scope = parseScope(p.get("scope"));
        String key = p.get("key") instanceof String s && !s.isBlank() ? s : null;
        if (scope == null || key == null) {
            return Map.of("ok", false, "reason", "scope and key required");
        }
        Object rawSensitivity = p.get("sensitivity");
        if (!(rawSensitivity instanceof String sensText) || sensText.isBlank()) {
            return Map.of("ok", false, "reason", "sensitivity required");
        }
        Sensitivity sensitivity;
        try {
            sensitivity = Sensitivity.valueOf(sensText.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return Map.of("ok", false,
                    "reason", "sensitivity must be one of PUBLIC/INTERNAL/SENSITIVE/PII");
        }
        Optional<FileBackedMemory.MemoryItem> updated;
        if (scope == MemoryScope.PROJECT) {
            String cwd = p.get("cwd") instanceof String s && !s.isBlank()
                    ? s : System.getProperty("user.dir");
            updated = memoryStore.setSensitivityProject(cwd, key, sensitivity);
        } else if (scope == MemoryScope.USER) {
            updated = memoryStore.setSensitivityUser(key, sensitivity);
        } else {
            return Map.of("ok", false, "reason", "scope must be USER or PROJECT");
        }
        if (updated.isEmpty()) {
            return Map.of("ok", false, "reason", "no such entry",
                    "scope", scope.name(), "key", key);
        }
        // ★ R425: the label really changed — say so in the log ★
        MemoryAudit audit = MemoryAudit.current();
        if (audit != null) {
            audit.record(null, MemoryAudit.Action.SET_SENSITIVITY, scope, key, null,
                    null, MemoryAudit.Decision.ALLOW,
                    Map.of("sensitivity", sensitivity.name()));
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ok", true);
        r.put("scope", scope.name());
        r.put("key", key);
        r.put("id", updated.get().id());
        r.put("sensitivity", sensitivity.name());
        return r;
    }

    // ------------------------------------------------------------------
    //  R427 — memory/forget
    // ------------------------------------------------------------------

    /**
     * {@code memory/forget}. Runs ONE stage of the forgetting pipeline on
     * demand.
     *
     * <p>★ WHY THIS RPC EXISTS ★ the forgetting pipeline has two stages:
     * the soft delete (move to {@code .trash/}, recoverable, with a
     * grace window) and the hard delete (irreversible). The soft one ran
     * on a timer; the hard one had NO production entry point at all —
     * {@code ForgettingPolicy.prune} was called from tests only, so
     * "the hard delete still only shows up in tests" was literally
     * true. The aggressive soft sweep ({@code force=true}) had no
     * caller either.
     *
     * <p>Wire format:
     * {@code { scope, cwd?, mode?, force?, threshold? }} →
     * {@code { ok, scope, mode, force, scanned, forgotten, ids }}.
     *
     * <ul>
     *   <li>{@code scope} — {@code USER} or {@code PROJECT}.</li>
     *   <li>{@code mode} — {@code "soft"} (default: tombstone, still
     *       recoverable) or {@code "hard"} (irreversible delete).</li>
     *   <li>{@code force} — the aggressive sweep: skip the grace window
     *       and lower the threshold (soft stage only).</li>
     *   <li>{@code threshold} — the score below which an entry is
     *       hard-deleted (hard stage only); defaults to the policy's
     *       own threshold.</li>
     * </ul>
     */
    public Map<String, Object> forget(Object params) {
        Map<String, Object> err = requireStore(); if (err != null) return err;
        org.aethercode.memory.MemoryLifecycle lifecycle = this.memoryLifecycle;
        if (lifecycle == null) {
            return Map.of("ok", false, "reason", "memory lifecycle not wired");
        }
        Map<String, Object> p = asMap(params);
        MemoryScope scope = parseScope(p.get("scope"));
        if (scope != MemoryScope.USER && scope != MemoryScope.PROJECT) {
            return Map.of("ok", false, "reason", "scope must be USER or PROJECT");
        }
        String mode = p.get("mode") instanceof String s && !s.isBlank()
                ? s.trim().toLowerCase(java.util.Locale.ROOT) : "soft";
        if (!"soft".equals(mode) && !"hard".equals(mode)) {
            return Map.of("ok", false, "reason", "mode must be soft or hard");
        }
        boolean hard = "hard".equals(mode);
        boolean force = Boolean.TRUE.equals(p.get("force"));
        Double threshold = null;
        if (p.get("threshold") instanceof Number n) {
            double v = n.doubleValue();
            if (Double.isNaN(v) || v <= 0.0 || v > 1.0) {
                return Map.of("ok", false, "reason", "threshold must be in (0, 1]");
            }
            threshold = v;
        }
        String cwd = p.get("cwd") instanceof String s && !s.isBlank()
                ? s : System.getProperty("user.dir");
        org.aethercode.memory.MemoryLifecycle.ForgetReport report =
                lifecycle.forget(scope.name().toLowerCase(java.util.Locale.ROOT),
                        cwd, hard, force, threshold, java.time.Instant.now());
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ok", true);
        r.put("scope", scope.name());
        r.put("mode", mode);
        r.put("force", force);
        r.put("scanned", report.scanned());
        r.put("forgotten", report.forgotten());
        r.put("ids", report.ids());
        return r;
    }

    // ------------------------------------------------------------------
    //  Internal: DTO helpers
    // ------------------------------------------------------------------

    /**
     * R425: record a single-item read.
     *
     * <p>★ ONLY THE NAMED READ ★ a scope-wide listing hands out every
     * item of the scope; one line per item would make the log say
     * "these entries were read" when nobody asked for any of them by
     * name. The named read is the event.
     */
    private static void auditRead(MemoryScope scope, String key, String scopeLabel) {
        MemoryAudit audit = MemoryAudit.current();
        if (audit == null) return;
        audit.record(null, MemoryAudit.Action.READ, scope, key, null, null,
                MemoryAudit.Decision.ALLOW, Map.of("scope", scopeLabel));
    }

    private static Map<String, Object> itemToMap(FileBackedMemory.MemoryItem i) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("id", i.id());
        r.put("content", i.content());
        r.put("tags", i.tags());
        r.put("createdAt", i.createdAt() == null ? null : i.createdAt().toString());
        r.put("updatedAt", i.updatedAt() == null ? null : i.updatedAt().toString());
        return r;
    }

    private static Map<String, Object> sessionEntryToMap(SessionMemoryStore.MemoryEntry e) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("key", e.key());
        r.put("value", e.value());
        r.put("createdAtMs", e.createdAtMs());
        r.put("updatedAtMs", e.updatedAtMs());
        return r;
    }

    /** FNV-1a — must match the TS implementation in
     *  aethercode-memory/src/project-switcher.ts. */
    private static String projectIdFor(String s) {
        long h = 0x811c9dc5L;
        for (int i = 0; i < s.length(); i++) {
            h ^= s.charAt(i);
            h = (h * 0x01000193L) & 0xffffffffL;
        }
        return String.format("%08x", h);
    }
}
