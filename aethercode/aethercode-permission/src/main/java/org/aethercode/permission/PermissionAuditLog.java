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

package org.aethercode.permission;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.aethercode.core.config.SecureFilePermissions;
import org.aethercode.core.permission.PermissionResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

/**
 * R481: the append-only audit trail of PERMISSION DECISIONS -- every
 * tool call the permission layer ruled on, with the verdict, the actor
 * who produced it, and the reason.
 *
 * <p>★ R481: THIS CLASS USED TO HAVE ZERO PRODUCTION CALLERS ★ it was
 * a complete, tested implementation that nothing in the product ever
 * wrote to, so "the daemon audits permission decisions" was a claim
 * about a TYPE, not about a system.  The trail now has two producers,
 * and they are split by WHO KNOWS THE ANSWER:
 * <ul>
 *   <li>{@code ProjectPermissionPolicy} (and its
 *       {@code MatrixPermissionPolicy} subclass) record the decisions
 *       the policy makes by itself -- deny rules, allow rules, the
 *       permission mode, the matrix, the skip-confirmation registry,
 *       the read-only bypass and the "nobody to ask" fallback.  The
 *       actor is {@link #ACTOR_SYSTEM}.</li>
 *   <li>{@code JsonRpcPermissionPrompter} records the decisions that
 *       leave the policy's hands -- the risk-based auto-approvals
 *       (actor {@link #ACTOR_SYSTEM}) and the answers a human gave
 *       (actor {@link #ACTOR_USER}).  It also records the ASK event
 *       itself, so "a human was asked" is a ROW in the trail instead
 *       of an inference from the absence of one.</li>
 * </ul>
 *
 * <p>★ ONE TRAIL, ONE OWNER ★ both producers write to the SAME
 * process-wide instance ({@link #current()}), so a policy copy
 * ({@code withMode} / {@code withRules}) cannot drop the trail, and
 * there is never a second file telling a slightly different story.
 *
 * <p>★ EVERY {@link Decision} VALUE HAS A PRODUCER ★ the same rule
 * the memory audit follows (see {@code MemoryAudit.Action} and
 * {@code scripts/check-memory-audit-coverage.py}): a value nobody
 * emits is a promise nobody keeps.  {@code ALLOW} / {@code DENY} are
 * written by the policy and by the prompter; {@code ASK} is written
 * by the prompter when it actually puts the question to a human.
 *
 * <p>★ THE FILE IS THE READ SIDE ★ the trail is a JSONL file under the
 * aethercode home ({@code <home>/permission-audit.jsonl}), owner
 * read/write only -- it carries the tool inputs (commands, paths), so
 * it is as sensitive as the session transcript.
 * {@link #all()} reads it back, and {@link PermissionAuditQuery} is the
 * one place that says what a query MEANS (which rows match, in which
 * order, up to how many).
 *
 * <p>★ R492: THE READ SIDE HAS A QUERY PATH ★ the trail used to be
 * written and never read back by anything in the product -- a query
 * could only be done by hand, with a text editor.  The query path is
 * the {@code permission/audit} RPC, which returns entries (not raw
 * lines) and filters them.
 *
 * <p>★ A BAD LINE DOES NOT COST THE WHOLE TRAIL ★ the log is
 * append-only and a crash can leave the last line truncated; that
 * used to move the ENTIRE file aside and start empty, which threw
 * away the whole history over one partial write.  A malformed line
 * is now skipped and the rest of the trail survives.
 */
public class PermissionAuditLog {

    private static final Logger LOG = LoggerFactory.getLogger(PermissionAuditLog.class);

    /** The actor of a decision the runtime made on its own (a rule, the
     *  mode, the matrix, the risk auto-approver). */
    public static final String ACTOR_SYSTEM = "system";

    /** The actor of a decision a human made (the answer to a prompt). */
    public static final String ACTOR_USER = "user";

    /** The file name under the aethercode home. */
    public static final String FILE_NAME = "permission-audit.jsonl";

    /**
     * One decision, as it appears in the trail.
     *
     * <p>★ R481: EVERY VALUE HAS A PRODUCER ★ {@code ALLOW} and
     * {@code DENY} are written by the policy and by the prompter;
     * {@code ASK} is written by the prompter when it really puts the
     * question to a human (the risk auto-approver does NOT ask, so it
     * writes no ASK row).
     *
     * <p>★ R492: THE SCOPE AND THE RISK TRAVEL WITH THE DECISION ★ an
     * ALLOW row that does not say WHETHER it is standing tells an
     * auditor nothing: "allowed bash" and "allowed bash for this
     * project from now on" are two different decisions, and only one of
     * them changes what happens next time.
     *
     * <p>★ THE SCOPE IS WHAT ACTUALLY TOOK EFFECT ★ it is null when
     * the decision was NOT remembered -- a one-off answer, an
     * auto-approval, a rule the policy applied by itself, or a
     * remembered answer whose rule could not be installed.  It is
     * never the scope the user merely picked: the trail records what
     * the runtime did, not what was tried (the same rule the actor
     * follows -- a timeout is not a user's decision).
     *
     * <p>★ THE RISK IS WHAT THE CALL WAS CLASSIFIED AS ★ null when
     * nothing classified it (the policy's own rule decisions).  It is
     * the level the prompter computed, so a query can ask for "the
     * high-risk calls that were approved" without re-deriving the
     * risk from the recorded input.
     */
    public record Entry(
            Instant timestamp,
            String toolName,
            String actor,
            Decision decision,
            String reason,
            String scope,
            String riskLevel,
            Map<String, Object> input
    ) {
        public enum Decision { ALLOW, DENY, ASK }
    }

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    /** The process-wide instance. Null until something enables it. */
    private static volatile PermissionAuditLog INSTANCE;
    private static final ReentrantLock GLOBAL_LOCK = new ReentrantLock();

    private final Path file;
    private final List<Entry> inMemory = new CopyOnWriteArrayList<>();
    private final AtomicLong allowCount = new AtomicLong();
    private final AtomicLong denyCount = new AtomicLong();
    private final AtomicLong askCount = new AtomicLong();
    private final ReentrantLock writeLock = new ReentrantLock();
    private volatile boolean enabled = true;

    public PermissionAuditLog(Path file) {
        this.file = file;
        load();
    }

    // ------------------------------------------------------------------
    //  R481 -- the process-wide instance
    // ------------------------------------------------------------------

    /**
     * Enable the process-wide permission audit log under {@code base}
     * (the aethercode home).  Idempotent: the first call wins, so the
     * daemon and the headless CLI runs share ONE trail rather than
     * one file each.
     *
     * <p>Set the system property {@code aethercode.permission.audit.enabled=false}
     * to turn the trail off (default: on).
     */
    public static PermissionAuditLog enable(Path base) {
        Objects.requireNonNull(base, "base");
        GLOBAL_LOCK.lock();
        try {
            if (INSTANCE == null) {
                PermissionAuditLog created = new PermissionAuditLog(base.resolve(FILE_NAME));
                String sys = System.getProperty("aethercode.permission.audit.enabled", "true");
                created.enabled = !"false".equalsIgnoreCase(sys);
                if (!created.enabled) {
                    LOG.info("permission audit disabled via aethercode.permission.audit.enabled=false");
                }
                INSTANCE = created;
            }
            return INSTANCE;
        } finally {
            GLOBAL_LOCK.unlock();
        }
    }

    /** The process-wide instance, or null when nothing enabled it. */
    public static PermissionAuditLog current() {
        return INSTANCE;
    }

    /** For tests: replace the process-wide instance. */
    public static void setInstanceForTesting(PermissionAuditLog log) {
        GLOBAL_LOCK.lock();
        try {
            INSTANCE = log;
        } finally {
            GLOBAL_LOCK.unlock();
        }
    }

    /** For tests: drop the process-wide instance. */
    public static void clearForTesting() {
        GLOBAL_LOCK.lock();
        try {
            INSTANCE = null;
        } finally {
            GLOBAL_LOCK.unlock();
        }
    }

    public Path file() { return file; }

    public boolean isEnabled() { return enabled; }

    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    // ------------------------------------------------------------------
    //  Write
    // ------------------------------------------------------------------

    /**
     * Record a decision, deriving the reason from the result.
     *
     * <p>Kept for callers that have no reason of their own.  The
     * producers in the product pass an explicit reason -- a rule's
     * text, a mode name, the question that was asked -- because
     * "allowed" on its own tells an auditor nothing.
     */
    public synchronized Entry record(String toolName, PermissionResult result, String actor,
                                     Map<String, Object> input) {
        return record(toolName, result, actor, null, input);
    }

    /**
     * Record a decision that remembered nothing -- a rule the policy
     * applied by itself, a mode's answer, a matrix verdict.
     */
    public synchronized Entry record(String toolName, PermissionResult result, String actor,
                                     String reason, Map<String, Object> input) {
        return record(toolName, result, actor, reason, null, null, input);
    }

    /**
     * Record a decision.
     *
     * @param toolName the tool that was called ("?" when unknown)
     * @param result   the verdict -- its type IS the decision
     * @param actor    who produced it ({@link #ACTOR_SYSTEM} /
     *                 {@link #ACTOR_USER}); null means "system"
     * @param reason   why; null falls back to the reason the result
     *                 itself carries
     * @param scope    the scope the answer remembered AT, or null when
     *                 the decision is not standing
     * @param riskLevel the level the call was classified as, or null
     *                 when nothing classified it
     * @param input    the call's input -- copied defensively
     * @return the recorded entry, or null when the trail is disabled
     *         (then nothing was kept, counted or written)
     */
    public synchronized Entry record(String toolName, PermissionResult result, String actor,
                                     String reason, String scope, String riskLevel,
                                     Map<String, Object> input) {
        Objects.requireNonNull(result, "result");
        Entry e = new Entry(
                Instant.now(),
                toolName == null ? "?" : toolName,
                actor == null || actor.isBlank() ? ACTOR_SYSTEM : actor,
                toDecision(result),
                reason == null ? reasonOf(result) : reason,
                scope,
                riskLevel,
                copyInput(input)
        );
        // ★ A DISABLED TRAIL RECORDS NOTHING, AND COUNTS NOTHING ★ the
        // counters must agree with the file: a counter that counted what
        // was never written down is a counter that lies.  ⇒ the entry is
        // built and returned (the caller may want to see it), but
        // nothing is kept, nothing is counted, nothing is written.
        if (!enabled) return null;
        inMemory.add(e);
        if (file != null) persist(e);
        switch (e.decision()) {
            case ALLOW -> allowCount.incrementAndGet();
            case DENY  -> denyCount.incrementAndGet();
            case ASK   -> askCount.incrementAndGet();
        }
        return e;
    }

    // ------------------------------------------------------------------
    //  Read
    // ------------------------------------------------------------------

    public List<Entry> all() { return List.copyOf(inMemory); }

    public List<Entry> byTool(String toolName) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : inMemory) if (e.toolName().equals(toolName)) out.add(e);
        return out;
    }

    public List<Entry> byDecision(Entry.Decision d) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : inMemory) if (e.decision() == d) out.add(e);
        return out;
    }

    public long allowCount() { return allowCount.get(); }
    public long denyCount()  { return denyCount.get(); }
    public long askCount()   { return askCount.get(); }
    public long totalCount() { return inMemory.size(); }

    /**
     * Clear the IN-MEMORY view of the trail.
     *
     * <p>The file is append-only and is NOT truncated -- an audit trail
     * that can be emptied by an in-process call is not an audit trail.
     */
    public void clear() {
        inMemory.clear();
        allowCount.set(0);
        denyCount.set(0);
        askCount.set(0);
    }

    public Map<String, Object> stats() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", totalCount());
        out.put("allow", allowCount.get());
        out.put("deny", denyCount.get());
        out.put("ask", askCount.get());
        return out;
    }

    // ------------------------------------------------------------------
    //  internals
    // ------------------------------------------------------------------

    private static Entry.Decision toDecision(PermissionResult r) {
        return switch (r) {
            case PermissionResult.Allow ignored -> Entry.Decision.ALLOW;
            case PermissionResult.Deny  ignored -> Entry.Decision.DENY;
            case PermissionResult.Ask   ignored -> Entry.Decision.ASK;
        };
    }

    private static String reasonOf(PermissionResult r) {
        return switch (r) {
            case PermissionResult.Allow a -> "allowed";
            case PermissionResult.Deny d  -> d.decisionReason() == null ? d.message() : d.decisionReason();
            case PermissionResult.Ask a   -> a.question();
        };
    }

    /**
     * Copy the call's input defensively.
     *
     * <p>★ NOT {@code Map.copyOf} ★ that factory rejects null VALUES,
     * and a tool input straight off the model may well carry one
     * ({@code {"file_path": null}}) -- the copy would then throw an
     * NPE inside the permission check, which is the worst possible
     * place for it.  A null value is legal in the trail.
     */
    private static Map<String, Object> copyInput(Map<String, Object> input) {
        if (input == null || input.isEmpty()) return Map.of();
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : input.entrySet()) {
            if (e.getKey() == null) continue;
            out.put(e.getKey(), e.getValue());
        }
        return Collections.unmodifiableMap(out);
    }

    private void persist(Entry e) {
        if (!enabled) return;
        writeLock.lock();
        try {
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("timestamp", e.timestamp().toString());
            m.put("toolName", e.toolName());
            m.put("actor", e.actor());
            m.put("decision", e.decision().name());
            m.put("reason", e.reason());
            m.put("scope", e.scope());
            m.put("riskLevel", e.riskLevel());
            m.put("input", e.input());
            String json = MAPPER.writeValueAsString(m);
            Files.writeString(file, json + "\n",
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            // ★ R481: the trail carries the tool inputs (commands and
            // paths), so it is as sensitive as the transcript -- owner
            // read/write only, like the memory audit's log.
            SecureFilePermissions.applyOwnerReadWriteOnly(file);
        } catch (IOException ex) {
            // best-effort: an audit failure must never break a decision
            LOG.warn("permission audit: write failed ({}): {}", file, ex.toString());
        } finally {
            writeLock.unlock();
        }
    }

    /**
     * Load the trail back.
     *
     * <p>★ R481: A MALFORMED LINE IS SKIPPED, NOT FATAL ★ the log is
     * append-only and a crash can leave the last line truncated.  The
     * old behaviour moved the WHOLE file aside and started empty --
     * one partial write cost the entire history.  Now the bad line is
     * dropped and every other row survives.
     */
    private void load() {
        if (file == null || !Files.exists(file)) return;
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOG.warn("permission audit: read failed ({}): {}", file, e.toString());
            return;
        }
        int skipped = 0;
        for (String line : lines) {
            if (line.isBlank()) continue;
            try {
                Map<String, Object> m = MAPPER.readValue(line, new TypeReference<>() {});
                Entry e = new Entry(
                        Instant.parse((String) m.get("timestamp")),
                        (String) m.get("toolName"),
                        (String) m.get("actor"),
                        Entry.Decision.valueOf((String) m.get("decision")),
                        (String) m.get("reason"),
                        (String) m.get("scope"),
                        (String) m.get("riskLevel"),
                        (Map<String, Object>) m.getOrDefault("input", Map.of())
                );
                inMemory.add(e);
                switch (e.decision()) {
                    case ALLOW -> allowCount.incrementAndGet();
                    case DENY  -> denyCount.incrementAndGet();
                    case ASK   -> askCount.incrementAndGet();
                }
            } catch (Exception ex) {
                skipped++;
            }
        }
        if (skipped > 0) {
            LOG.warn("permission audit: skipped {} malformed line(s) in {}", skipped, file);
        }
    }
}
