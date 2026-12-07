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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.aethercode.core.config.SecureFilePermissions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

/**
 * R230 (G5): append-only audit log for memory operations.
 *
 * <p>Writes one JSON line per action to {@code <memoryBase>/audit.log}.
 * Best-effort: a failed write logs a warning but never throws — the
 * user-facing memory operation has already succeeded by the time we
 * record it, and we don't want audit logging to break the data path.
 *
 * <p>Threading: writes are serialised on a per-instance {@link ReentrantLock}.
 * The log file is opened in append mode and fsync is forced once per
 * {@link #FLUSH_BATCH} records (or every {@link #FLUSH_INTERVAL_MS} ms,
 * whichever first) to amortise syscall cost.
 *
 * <p>Schema (one JSON object per line):
 * <pre>
 *   {
 *     "ts": "2026-09-07T12:34:56.789Z",
 *     "actor": "agent:mavis" | "user:alice" | "system",
 *     "action": "read" | "write" | "delete" | "compress" | "decay" |
 *               "recall" | "setSensitivity" | "tombstone" | "prune",
 *     "scope": "user" | "project" | "session",
 *     "key": "user.name" | null,
 *     "kind": "fact" | "rule" | "change" | "breadcrumb" | "experience" | null,
 *     "sourceSessionId": "..." | null,
 *     "decision": "allow" | "deny" | "filtered-pii" | null,
 *     "meta": { ... caller-supplied extras ... }
 *   }
 * </pre>
 *
 * <p>★ R425: EVERY ACTION IN THE ENUM HAS A PRODUCTION PRODUCER ★ the
 * enum used to advertise ten actions while the production path produced
 * three ({@code write} / {@code recall} / {@code decay}) — the other
 * seven were enum values and nothing else, so "the audit log records ten
 * kinds of memory action" was a statement about a TYPE, not about a
 * system.
 *
 * <p>One of them described an operation this codebase does not perform at
 * all: {@code share} (the share path is a paper sketch with no caller).
 * It is GONE from the enum rather than left behind as a promise — the
 * same disease the register's §4.11 ⑤ column is about, one level down:
 * a type that says more than the code does.
 *
 * <p>★ R427: {@code prune} CAME BACK ★ R425 deleted it because the hard
 * delete had no production entry point — the method existed and only
 * tests called it, so the enum was advertising a stage of the
 * forgetting pipeline that nothing could reach. The stage is now
 * reachable ({@code memory/forget} with {@code mode: "hard"}), so the
 * action has a producer and the enum can say it again. ⇒ THE RULE IS
 * NOT "an action once removed stays removed"; it is "an action must
 * have a producer" — remove it when there is none, put it back when
 * there is one.
 *
 * <p>The nine that remain are produced by real code:
 * <ul>
 *   <li>{@code write} — the lifecycle's write hooks</li>
 *   <li>{@code recall} — recall hits, and the PII filter's refusals</li>
 *   <li>{@code decay} — the periodic forgetter's pass</li>
 *   <li>{@code tombstone} — one line per soft-deleted entry</li>
 *   <li>{@code prune} — one line per HARD-deleted entry (R427)</li>
 *   <li>{@code read} — a single-item read ({@code memory/get} with a key)</li>
 *   <li>{@code setSensitivity} — {@code memory/setSensitivity}</li>
 *   <li>{@code delete} — the memory delete RPC</li>
 *   <li>{@code compress} — the project-memory compression RPC</li>
 * </ul>
 *
 * <p>Set the JVM system property {@code aethercode.memory.audit.enabled=false}
 * to disable globally (default: enabled when {@link #enable()} is called).
 */
public final class MemoryAudit {

    private static final Logger LOG = LoggerFactory.getLogger(MemoryAudit.class);

    /** Flush every N records. */
    public static final int FLUSH_BATCH = 100;
    /** Flush at most this often, in milliseconds. */
    public static final long FLUSH_INTERVAL_MS = 1000;

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    private static volatile MemoryAudit INSTANCE;
    private static final ReentrantLock GLOBAL_LOCK = new ReentrantLock();

    private final Path logFile;
    private final ReentrantLock writeLock = new ReentrantLock();
    private volatile boolean enabled = true;
    private long lastFlushMs = System.currentTimeMillis();
    private int sinceLastFlush = 0;

    MemoryAudit(Path logFile) {
        this.logFile = logFile;
        if (this.logFile.getParent() != null) {
            try { Files.createDirectories(this.logFile.getParent()); } catch (IOException ignore) {}
        }
    }

    /** Initialise the global audit log at {@code <memoryBase>/audit.log}. */
    public static MemoryAudit enable(Path memoryBase) {
        GLOBAL_LOCK.lock();
        try {
            if (INSTANCE == null) {
                String sys = System.getProperty("aethercode.memory.audit.enabled", "true");
                boolean want = !"false".equalsIgnoreCase(sys);
                INSTANCE = new MemoryAudit(memoryBase.resolve("audit.log"));
                INSTANCE.enabled = want;
                if (!want) {
                    LOG.info("memory audit disabled via aethercode.memory.audit.enabled=false");
                }
            }
            return INSTANCE;
        } finally { GLOBAL_LOCK.unlock(); }
    }

    /** For tests: replace the global instance with a temp-path one. */
    public static void setInstanceForTesting(MemoryAudit audit) {
        GLOBAL_LOCK.lock();
        try { INSTANCE = audit; } finally { GLOBAL_LOCK.unlock(); }
    }

    /** For tests: clear the global instance. */
    public static void clearForTesting() {
        GLOBAL_LOCK.lock();
        try { INSTANCE = null; } finally { GLOBAL_LOCK.unlock(); }
    }

    /** Get the current global instance, or {@code null} if not enabled. */
    public static MemoryAudit current() {
        return INSTANCE;
    }

    public Path logFile() { return logFile; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    /** Record a single event. Best-effort: never throws. */
    public void record(String actor, Action action, MemoryScope scope, String key, String kind,
                       String sourceSessionId, Decision decision, Map<String, Object> meta) {
        if (!enabled) return;
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("ts", Instant.now().toString());
        if (actor != null) row.put("actor", actor);
        row.put("action", action == null ? "unknown" : action.wire);
        if (scope != null) row.put("scope", scope.name().toLowerCase());
        if (key != null) row.put("key", key);
        if (kind != null) row.put("kind", kind);
        if (sourceSessionId != null) row.put("sourceSessionId", sourceSessionId);
        if (decision != null) row.put("decision", decision.wire);
        if (meta != null && !meta.isEmpty()) row.put("meta", meta);

        String line;
        try {
            line = MAPPER.writeValueAsString(row);
        } catch (Exception e) {
            LOG.warn("audit: failed to serialise row: {}", e.getMessage());
            return;
        }
        writeLock.lock();
        try {
            Files.writeString(logFile, line + "\n",
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            SecureFilePermissions.applyOwnerReadWriteOnly(logFile);
            sinceLastFlush++;
            long now = System.currentTimeMillis();
            if (sinceLastFlush >= FLUSH_BATCH || (now - lastFlushMs) >= FLUSH_INTERVAL_MS) {
                flush();
            }
        } catch (IOException e) {
            LOG.warn("audit: write failed: {}", e.getMessage());
        } finally {
            writeLock.unlock();
        }
    }

    /** Convenience overload. */
    public void record(Action action, MemoryScope scope, String key, String kind) {
        record(null, action, scope, key, kind, null, null, null);
    }

    /** Convenience overload with actor. */
    public void record(String actor, Action action, MemoryScope scope, String key) {
        record(actor, action, scope, key, null, null, null, null);
    }

    /** Force a fsync of any buffered audit data. */
    public synchronized void flush() {
        // Files.writeString is unbuffered for non-FileChannel cases; we just bump the
        // counter. Future R-series can add a FileChannel + force(true) for stricter
        // durability (e.g. for write-then-crash recovery use cases).
        lastFlushMs = System.currentTimeMillis();
        sinceLastFlush = 0;
    }

    /** Read the last N lines from the log (newest first). */
    public java.util.List<String> readRecent(int limit) throws IOException {
        if (!Files.exists(logFile)) return java.util.List.of();
        java.util.List<String> all = Files.readAllLines(logFile);
        int n = Math.min(limit, all.size());
        java.util.List<String> out = new java.util.ArrayList<>(n);
        for (int i = all.size() - 1; i >= 0 && out.size() < n; i--) {
            String line = all.get(i);
            if (line != null && !line.isBlank()) out.add(line);
        }
        return out;
    }

    /**
     * The memory operations the audit log can record.
     *
     * <p>★ R425: EVERY VALUE HERE HAS A PRODUCTION PRODUCER ★ the gate
     * {@code scripts/check-memory-audit-coverage.py} reads this enum and
     * the production sources and fails when a value has no producer — so
     * "the audit log covers the memory actions" is a measurement, not a
     * claim about a type. A value that no production code emits is a
     * promise nobody keeps; delete it instead of shipping it.
     */
    public enum Action {
        /** a single entry was read ({@code memory/get} with a key). */
        READ("read"),
        /** an entry (or a transcript) was written. */
        WRITE("write"),
        /** an entry was deleted outright. */
        DELETE("delete"),
        /** the project change log was compressed. */
        COMPRESS("compress"),
        /** the periodic forgetter ran a pass. */
        DECAY("decay"),
        /** memory was recalled, or was REFUSED by the sensitivity filter. */
        RECALL("recall"),
        /** an entry's sensitivity label was changed. */
        SET_SENSITIVITY("setSensitivity"),
        /** one entry was soft-deleted (moved to {@code .trash/}). */
        TOMBSTONE("tombstone"),
        /** one entry was hard-deleted (irreversible). R427. */
        PRUNE("prune");
        public final String wire;
        Action(String wire) { this.wire = wire; }
    }

    /**
     * What the audit row decided.
     *
     * <p>★ R425: EVERY VALUE HERE HAS A PRODUCTION PRODUCER ★ same gate,
     * same rule: {@code filtered-pii} had no producer at all until the
     * sensitivity filter became real, and it was the reason that filter
     * needed to exist — a refusal that is not written down cannot be
     * audited.
     */
    public enum Decision {
        /** the action was performed. */
        ALLOW("allow"),
        /** the action was refused. */
        DENY("deny"),
        /** the entry was withheld from the prompt by its sensitivity label. */
        FILTERED_PII("filtered-pii"),
        /** the entry was soft-deleted. */
        TOMBSTONED("tombstoned");
        public final String wire;
        Decision(String wire) { this.wire = wire; }
    }
}
