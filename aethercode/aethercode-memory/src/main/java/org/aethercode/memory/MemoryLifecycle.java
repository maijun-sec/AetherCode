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

import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.Message;
import org.aethercode.core.message.Role;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

/**
 * layered memory lifecycle orchestrator.
 *
 * <p>Threads every "memory write" / "memory read" / "memory evolve"
 * event into the session execution pipeline so memory is
 * <i>continuously</i> updated, not just statically configured.
 *
 * <p>Tier model (the "分层分级" the user asked for):
 * <ul>
 *   <li><b>Tier 0 — per tool call (free)</b>: {@link #onToolCall(String)}
 *       records the name for the next recall signal. No DB write.</li>
 *   <li><b>Tier 1 — per query (free)</b>: {@link #onQueryStart} creates
 *       a {@link WorkingMemoryBuffer}, audits, bumps recall hit
 *       counters, and runs the decay pass if its interval is due.
 *       {@link #onQueryEnd} clears the buffer, audits, and may
 *       trigger Tier-2 / Tier-3 extraction.</li>
 *   <li><b>Tier 2 — per successful query (heuristic, no LLM)</b>:
 *       {@link #extractCaseFromTranscript} auto-writes a Case-based
 *       experience when the query produced a final assistant
 *       message and at least one tool call. Body is the last
 *       assistant turn + tool names. No LLM cost.</li>
 *   <li><b>Tier 3 — per pattern (heuristic + LLM, gated)</b>:
 *       {@link #maybeExtractStrategy} fires when the transcript
 *       matches a strategy pattern (e.g. "always", "remember to",
 *       "use X for Y", or ≥3 calls to the same tool). The LLM is
 *       called via {@link MemoryExtractor}'s forked subagent. Cost
 *       amortised — at most one LLM call per session. ★ <b>R424:
 *       that budget is now REAL</b> — it is keyed by the ACTIVE
 *       session id ({@link #activeSessionId()}), NOT by the
 *       lifecycle's own id: the lifecycle is a daemon-scoped
 *       singleton, so keying on its own id would mean "once per
 *       daemon", not "once per session". The budget is spent by the
 *       CALL, so a failed call cannot be retried forever.</li>
 *   <li><b>Tier 4 — background periodic</b>:
 *       ★ <b>R484: ONE automatic trigger, and it never runs on the query
 *       thread</b> — the scheduler tick and the query start BOTH go
 *       through {@code requestDecayPass}, which CLAIMS the interval and
 *       hands the work to the daemon thread.  A pass recomputes the
 *       scores over EVERY item in the store, so the query thread must
 *       not pay for it.  {@link #runDecayPassNow} stays the explicit
 *       "run one now" API and runs on the caller's thread.
 *       Calls
 *       {@link ForgettingPolicy#runDecayPass} on the user store and on
 *       EVERY known project store (R490: the current project plus the
 *       projects the {@link #setProjectScopeSource} supplier names; a
 *       project with no memory is skipped and is not created).  All
 *       passes are throttled by item count: the user store gets the
 *       whole budget and the projects share it. ★ <b>R424:
 *       the throttle is now REAL</b> — each store's pass forgets at
 *       most {@code decayMaxItems} items. The cap bounds HOW MANY are
 *       forgotten per pass, never WHICH ones qualify; the rest wait
 *       for the next pass (nothing is starved).</li>
 * </ul>
 *
 * <p>Best-effort: every method swallows + logs its own exceptions.
 * The agent loop must not break because the memory layer hiccupped.
 */
public final class MemoryLifecycle {

    private static final Logger LOG = LoggerFactory.getLogger(MemoryLifecycle.class);

    /** Default Tier-4 decay interval: 5 minutes. */
    public static final long DEFAULT_DECAY_INTERVAL_MS = 5L * 60 * 1000;
    /** Default cap on items per periodic decay pass. */
    public static final int DEFAULT_DECAY_MAX_ITEMS = 100;
    /** Default cap on Tier-2 case extraction: at most this many chars in the body. */
    public static final int DEFAULT_CASE_BODY_MAX_CHARS = 2000;
    /** Default cap on Tier-3 strategy extraction: same as case for now. */
    public static final int DEFAULT_STRATEGY_BODY_MAX_CHARS = 1500;
    /** Default minimum tool calls required before a query is considered "experience-worthy". */
    public static final int DEFAULT_MIN_TOOL_CALLS_FOR_EXTRACTION = 1;
    /** R424: how many sessions' strategy-extraction budgets are
     *  remembered. Past this the oldest is dropped (see
     *  {@code strategyBudgetSpent}). */
    public static final int MAX_TRACKED_STRATEGY_SESSIONS = 512;
    /** Default strategy pattern: phrases that suggest the user is teaching a rule. */
    private static final Pattern STRATEGY_PATTERN = Pattern.compile(
            "(?i)\\b(always|never|remember|keep in mind|note that|important:|rule:|"
                    + "going forward|from now on|use .+ for|in general|don't forget)\\b"
    );

    /** Configuration knob bundle. */
    public record Config(
            boolean enabled,
            long decayIntervalMs,
            int decayMaxItems,
            int caseBodyMaxChars,
            int strategyBodyMaxChars,
            int minToolCallsForExtraction,
            boolean extractCaseOnSuccess,
            boolean extractStrategyGated
    ) {
        public static Config defaults() {
            return new Config(true,
                    DEFAULT_DECAY_INTERVAL_MS,
                    DEFAULT_DECAY_MAX_ITEMS,
                    DEFAULT_CASE_BODY_MAX_CHARS,
                    DEFAULT_STRATEGY_BODY_MAX_CHARS,
                    DEFAULT_MIN_TOOL_CALLS_FOR_EXTRACTION,
                    true,
                    true);
        }
    }

    /** Cumulative counters (read-only snapshot via {@link #stats()}). */
    public record Stats(
            long queriesStarted,
            long queriesCompleted,
            long queriesFailed,
            long recallHits,
            long caseExtractions,
            long strategyExtractions,
            long decayPasses,
            long decayItemsRemoved,
            long workingBufferClears
    ) {
        Stats add(Stats o) {
            return new Stats(
                    queriesStarted + o.queriesStarted,
                    queriesCompleted + o.queriesCompleted,
                    queriesFailed + o.queriesFailed,
                    recallHits + o.recallHits,
                    caseExtractions + o.caseExtractions,
                    strategyExtractions + o.strategyExtractions,
                    decayPasses + o.decayPasses,
                    decayItemsRemoved + o.decayItemsRemoved,
                    workingBufferClears + o.workingBufferClears);
        }
    }

    // ---------- collaborators ----------
    private final LayeredMemoryStore store;
    private final ForgettingPolicy forgettingPolicy;
    private final MemoryAudit audit;
    private volatile MemoryExtractor memoryExtractor; // R232: optional, lazy-wired by daemon
    private volatile ChatClient strategyChatClient; // prior round: optional, lazy-wired for strategy extraction
    private final Config config;

    // ---------- per-engine state ----------
    private final String sessionId;
    /** The session whose work is being written RIGHT NOW. The
     *  constructor's {@code sessionId} is the LIFECYCLE's own
     *  identity -- in the daemon it is a daemon-scoped singleton,
     *  so it is a random id -- while this one is the ENGINE's
     *  current session id, pushed per query.
     *
     *  <p>R423: the project-memory session-change entry is filtered
     *  out of the next prompt by exactly one id -- the reader
     *  excludes {@code appState.sessionId()}. So the writer has to
     *  record THAT id. They were in two different id spaces (the
     *  daemon's random lifecycle id vs. the engine's session id),
     *  which made "exclude this session's own entries" structurally
     *  unreachable: the session's own summary was injected back at
     *  the top of its next prompt. */
    private volatile String activeSessionId;
    /** R424: the sessions whose ONE strategy-extraction LLM call is
     *  already spent. The key is the ACTIVE session id (R423) — the
     *  lifecycle's own id is a daemon-scoped singleton, so keying on
     *  it would mean "once per daemon", not "once per session".
     *
     *  <p>Bounded: past {@link #MAX_TRACKED_STRATEGY_SESSIONS} the
     *  oldest entry is dropped. A session older than that window may
     *  extract a second time — a stated trade-off, not an accident:
     *  an unbounded set would grow with every session the daemon ever
     *  served. */
    private final java.util.LinkedHashSet<String> strategyBudgetSpent =
            new java.util.LinkedHashSet<>();
    private final Object strategyBudgetLock = new Object();
    private final String agentType;
    private final AtomicLong queriesStarted = new AtomicLong();
    private final AtomicLong queriesCompleted = new AtomicLong();
    private final AtomicLong queriesFailed = new AtomicLong();
    private final AtomicLong recallHits = new AtomicLong();
    private final AtomicLong caseExtractions = new AtomicLong();
    private final AtomicLong strategyExtractions = new AtomicLong();
    private final AtomicLong decayPasses = new AtomicLong();
    private final AtomicLong decayItemsRemoved = new AtomicLong();
    private final AtomicLong workingBufferClears = new AtomicLong();

    // ---------- per-query state ----------
    private WorkingMemoryBuffer currentBuffer;
    private String currentQueryId;
    private String currentUserInput;
    private Instant lastDecayAt = Instant.EPOCH;
    /** R484: guards the CLAIM of a decay pass. The claim decides WHO runs
     *  the next pass, so two threads must not claim it at once. */
    private final Object decayLock = new Object();
    /** R484: TEST SEAM (package private, like
     *  {@code MemoryWiring.setMemoryBaseForTesting}) — the thread the last
     *  decay pass ran on.  The whole point of this round is WHICH THREAD
     *  does the work, and the answer has to be observable. */
    private volatile String lastDecayThreadName;
    private final List<String> toolNamesInCurrentQuery = new ArrayList<>();
    /** R484: VOLATILE — the decay pass reads this from the scheduler
     *  thread while the query thread writes it (setProjectCwd).  Before
     *  this round the pass ran on the query thread, so the field never
     *  crossed a thread boundary; now it does, and a plain field would
     *  let the pass decay a stale project's store. */
    private volatile String currentProjectCwd; // optional; set via setProjectCwd before onQueryStart

    /** ★ R490: WHERE THE PROJECT SCOPES COME FROM ★ the decay pass has to
     *  reach every project the user has worked in, and this module cannot
     *  find them by itself: the PROJECT scope's memory lives INSIDE each
     *  project ({@code <cwd>/.aethercode/agent-memory/<agentType>}), so
     *  there is no global directory to scan and no index in the memory base.
     *  => ⇒ Somebody else has to hand the list over, and the daemon does:
     *  the session index knows every cwd that has a session.
     *
     *  <p>★ A SUPPLIER, NOT A SNAPSHOT ★ the daemon learns about another
     *  project while it runs, and a snapshot would decay a stale set for
     *  the life of the process.  (The same rule the permission policy
     *  follows -- R483: send the supplier, not the snapshot.) */
    private volatile java.util.function.Supplier<java.util.Collection<String>> projectScopeSource;

    // ---------- background ----------
    private final ScheduledExecutorService scheduler;
    private final AtomicBoolean schedulerRunning = new AtomicBoolean(false);

    public MemoryLifecycle(String sessionId, String agentType,
                           LayeredMemoryStore store,
                           ForgettingPolicy forgettingPolicy,
                           MemoryAudit audit,
                           Config config) {
        this.sessionId = sessionId == null ? "anon-" + UUID.randomUUID() : sessionId;
        this.agentType = agentType == null ? "default" : agentType;
        this.store = store;
        this.forgettingPolicy = forgettingPolicy == null ? ForgettingPolicy.defaults() : forgettingPolicy;
        this.audit = audit;
        this.config = config == null ? Config.defaults() : config;
        this.scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "memory-lifecycle");
            t.setDaemon(true);
            return t;
        });
    }

    public String sessionId() { return sessionId; }
    public String agentType() { return agentType; }
    public Config config() { return config; }

    /**
    /**
     * ★ R490: install the source of the KNOWN project scopes. ★
     *
     * <p>The decay pass walks the scopes this supplier names, not just the
     * project the engine is working in right now.  With no supplier
     * installed the behaviour is exactly what it was: the current project
     * only.
     *
     * @param source the known project directories, or null to keep the
     *               current-project-only behaviour
     */
    public void setProjectScopeSource(
            java.util.function.Supplier<java.util.Collection<String>> source) {
        this.projectScopeSource = source;
    }

    /** accessor for the underlying {@link LayeredMemoryStore}.
     * {@code AetherCodeEngine.buildProjectMemorySection} (R280) to read PROJECT_MEMORY.md
     * for the system-prompt injection. Returns {@code null} when no store was
     * wired (the default disabled no-op lifecycle). Never null in production.
     */
    public LayeredMemoryStore store() { return store; }

    /**
     * R473: the summary file of ONE session — the digest this
     * lifecycle's extractor writes and the engine reads back.
     *
     * <p>Both sides ask the store (the store owns the memory base), so
     * the writer and the reader cannot resolve different paths.
     */
    public java.nio.file.Path sessionSummaryFile(String sessionId) {
        LayeredMemoryStore s = store;
        if (s == null) return null;
        return s.sessionSummaryFile(sessionId);
    }

    /**
     * The policy instance this lifecycle scores with.
     *
     * <p>R419c: the engine picks what to put in front of the model with the
     * SAME instance the decay pass judges by, so "what is scored" and "what
     * is shown" cannot drift apart.
     */
    public ForgettingPolicy forgettingPolicy() { return forgettingPolicy; }

    /**
     * install the {@link MemoryExtractor} (used to write
     * SESSION-scope MEMORY.md after long conversations). Lazy-wired
     * by the daemon after the lifecycle is constructed. Idempotent
     * — a second call with a null value is a no-op.
     */
    public void setMemoryExtractor(MemoryExtractor extractor) {
        if (extractor == null) return;
        this.memoryExtractor = extractor;
    }

    public Optional<MemoryExtractor> memoryExtractor() {
        return Optional.ofNullable(memoryExtractor);
    }

    /**
     * install the {@link ChatClient} used by Tier-3 strategy
     * extraction. When wired, {@link #maybeExtractStrategy} makes a
     * focused LLM call to distil a transferable strategy from the
     * transcript. Idempotent: a second call with null is a no-op.
     */
    public void setStrategyChatClient(ChatClient chatClient) {
        if (chatClient == null) return;
        this.strategyChatClient = chatClient;
    }

    public Optional<ChatClient> strategyChatClient() {
        return Optional.ofNullable(strategyChatClient);
    }
    public Stats stats() {
        return new Stats(
                queriesStarted.get(), queriesCompleted.get(), queriesFailed.get(),
                recallHits.get(), caseExtractions.get(), strategyExtractions.get(),
                decayPasses.get(), decayItemsRemoved.get(), workingBufferClears.get());
    }

    /** Optional: bind the project cwd so project-scope experience + decay are routed correctly. */
    public void setProjectCwd(String cwd) {
        this.currentProjectCwd = cwd;
    }

    /** Optional: bind the session id whose work is being written now
     *  -- the ENGINE's session id, not the lifecycle's own. R423:
     *  this is what makes the project-memory entries filterable,
     *  because the reader excludes {@code appState.sessionId()} and
     *  the writer has to record the same value. */
    public void setActiveSessionId(String sessionId) {
        this.activeSessionId = (sessionId == null || sessionId.isBlank()) ? null : sessionId;
    }

    /** The id the project-memory entries are recorded under: the
     *  engine's current session id when one was pushed, else the
     *  lifecycle's own id (the direct-lifecycle paths, which have no
     *  engine session to speak of). */
    public String activeSessionId() {
        String s = activeSessionId;
        return (s == null || s.isBlank()) ? sessionId : s;
    }

    /** R424: does this session still have its one strategy-extraction
     *  LLM call? */
    private boolean strategyBudgetAvailable(String budgetKey) {
        synchronized (strategyBudgetLock) {
            return !strategyBudgetSpent.contains(budgetKey);
        }
    }

    /** R424: spend this session's one strategy-extraction LLM call.
     *  The set is insertion-ordered, so the first element is the
     *  oldest ⇒ that is the one dropped when the window overflows. */
    private void spendStrategyBudget(String budgetKey) {
        synchronized (strategyBudgetLock) {
            strategyBudgetSpent.add(budgetKey);
            while (strategyBudgetSpent.size() > MAX_TRACKED_STRATEGY_SESSIONS) {
                java.util.Iterator<String> it = strategyBudgetSpent.iterator();
                it.next();
                it.remove();
            }
        }
    }

    public Optional<WorkingMemoryBuffer> currentBuffer() {
        return Optional.ofNullable(currentBuffer);
    }

    // ----------------------------------------------------------------
    // Tier 1: onQueryStart
    // ----------------------------------------------------------------

    /**
     * Hook called by {@code AetherCodeEngine.query(...)} before the inner
     * {@code QueryEngine.query} runs.
     *
     * <p>Creates a fresh {@link WorkingMemoryBuffer} for this query,
     * logs the start to the audit log, and ASKS for the periodic decay
     * if its interval is due.
     *
     * <p>★ R484: the query asks; it does not do the work ★ the decay
     * pass recomputes the scores over EVERY item in the store, so it
     * runs on the scheduler thread (see {@code requestDecayPass}).  The
     * query thread used to run it inline, which made a query's latency
     * depend on the size of the memory store.
     */
    public WorkingMemoryBuffer onQueryStart(String userInput) {
        if (!config.enabled) return new WorkingMemoryBuffer(sessionId, "noop");
        currentQueryId = UUID.randomUUID().toString();
        currentUserInput = userInput == null ? "" : userInput;
        toolNamesInCurrentQuery.clear();
        currentBuffer = new WorkingMemoryBuffer(sessionId, currentQueryId);
        queriesStarted.incrementAndGet();
        if (audit != null) {
            audit.record("agent:" + agentType, MemoryAudit.Action.WRITE,
                    null, null, "buffer", sessionId, MemoryAudit.Decision.ALLOW, null);
        }
        // Throttled decay -- R484: ASK for it; the pass runs on the
        // scheduler thread, never here.
        requestDecayPass();
        return currentBuffer;
    }

    // ----------------------------------------------------------------
    // Tier 0: onToolCall
    // ----------------------------------------------------------------

    /**
     * Hook called by the tool executor (or by the engine's tool-name
     * tracker) for every tool invocation. Records the name for this
     * query's write-side gates and audits it.
     *
     * <p>The two consumers of the recorded names are BOTH on the write
     * side: Tier 2's threshold ("tool calls in this query &gt;= 1") and
     * Tier 3's "the same tool was called &gt;= 3 times" gate.
     *
     * <p>It does NOT feed the recall scoring's "recent tools" signal.
     * That signal is computed by the engine from the transcript
     * ({@code AetherCodeEngine.recentToolNames()}) and it has to be:
     * recall happens at the START of a query, before any tool of THAT
     * query has run, so this list is empty at the moment recall runs.
     */
    public void onToolCall(String toolName) {
        if (!config.enabled) return;
        if (toolName == null || toolName.isBlank()) return;
        toolNamesInCurrentQuery.add(toolName);
        if (audit != null) {
            audit.record(null, MemoryAudit.Action.WRITE, null, null, "tool-call",
                    sessionId, MemoryAudit.Decision.ALLOW,
                    java.util.Map.of("tool", toolName, "queryId", currentQueryId == null ? "" : currentQueryId));
        }
    }

    // ----------------------------------------------------------------
    // Tier 1: onMemoryRecallHit
    // ----------------------------------------------------------------

    /**
     * Hook called by the memory recall path whenever a memory file
     * is surfaced into the system prompt. Bumps its
     * {@code accessCount} (Tier-3 in the lifecycle) and audits.
     */
    public void onMemoryRecallHit(String scope, String key, String itemId) {
        if (!config.enabled) return;
        recallHits.incrementAndGet();
        if (audit != null) {
            audit.record("recall", MemoryAudit.Action.RECALL,
                    org.aethercode.memory.MemoryScope.valueOf(scope == null ? "USER" : scope.toUpperCase()),
                    key, "hit", sessionId, MemoryAudit.Decision.ALLOW,
                    java.util.Map.of("itemId", itemId == null ? "" : itemId,
                                     "queryId", currentQueryId == null ? "" : currentQueryId));
        }
        // Note: actual touch() of the file-backed item is the caller's
        // responsibility (we don't have the FileBackedMemory handle
        // here). The engine should call {@code store.touch(id)} after
        // surfacing. We just bump our own counter.
    }

    // ----------------------------------------------------------------
    // Tier 1: onMemoryWrite
    // ----------------------------------------------------------------

    /**
     * Hook called by the memory write path (any scope, any kind).
     * Audits. If the scope is project, may also bump the
     * project-decay counter to be more aggressive.
     */
    public void onMemoryWrite(String scope, String key, String kind, String sensitivity) {
        if (!config.enabled) return;
        if (audit != null) {
            audit.record(null, MemoryAudit.Action.WRITE,
                    scope == null ? null : org.aethercode.memory.MemoryScope.valueOf(scope.toUpperCase()),
                    key, kind, sessionId, MemoryAudit.Decision.ALLOW,
                    sensitivity == null ? null : java.util.Map.of("sensitivity", sensitivity));
        }
    }

    // ----------------------------------------------------------------
    // Tier 1: onQueryEnd
    // ----------------------------------------------------------------

    /**
     * Hook called by {@code AetherCodeEngine.query(...)} after the
     * stream ends (or the user explicitly closes the query).
     *
     * <p>Performs the cheap, deterministic post-query housekeeping:
     * audit, working-buffer clear, and Tier-2 / Tier-3 experience
     * extraction.
     *
     * @param success {@code true} iff the query ended in a clean
     *                {@code end_turn} (or another non-error stop reason)
     * @param transcript the full message log (may be empty)
     * @param extraExperienceSink optional. When non-null, extracted
     *        experiences are appended here in addition to the store.
     *        Used by tests; production passes {@code null}.
     */
    public QueryEndReport onQueryEnd(boolean success, List<Message> transcript,
                                     List<ExperienceRecord> extraExperienceSink) {
        if (!config.enabled) {
            return new QueryEndReport(false, false, null, null);
        }
        Instant now = Instant.now();
        String stopReason = success ? "end_turn" : "error";
        if (success) {
            queriesCompleted.incrementAndGet();
        } else {
            queriesFailed.incrementAndGet();
        }
        if (audit != null) {
            audit.record(null, MemoryAudit.Action.WRITE, null, null, "query-end",
                    sessionId,
                    success ? MemoryAudit.Decision.ALLOW : MemoryAudit.Decision.DENY,
                    java.util.Map.of("stopReason", stopReason,
                            "toolCalls", Integer.toString(toolNamesInCurrentQuery.size()),
                            "queryId", currentQueryId == null ? "" : currentQueryId));
        }
        // Tier 2: case-based extraction (no LLM, heuristic)
        ExperienceRecord caseRec = null;
        if (success && config.extractCaseOnSuccess
                && toolNamesInCurrentQuery.size() >= config.minToolCallsForExtraction) {
            caseRec = extractCaseFromTranscript(transcript, now);
            if (caseRec != null) {
                caseExtractions.incrementAndGet();
                if (store != null) {
                    if (currentProjectCwd != null) {
                        store.appendProjectExperience(currentProjectCwd, caseRec);
                    } else {
                        store.appendUserExperience(caseRec);
                    }
                }
                if (extraExperienceSink != null) extraExperienceSink.add(caseRec);
            }
        }
        // Tier 3: strategy-based extraction (heuristic + optional LLM)
        ExperienceRecord stratRec = null;
        if (success && config.extractStrategyGated && transcript != null) {
            // Heuristic gate: transcript mentions a strategy keyword
            // OR the same tool was called ≥3 times.
            boolean shouldRun = false;
            for (Message m : transcript) {
                if (m.textContent() != null && STRATEGY_PATTERN.matcher(m.textContent()).find()) {
                    shouldRun = true; break;
                }
            }
            if (!shouldRun) {
                java.util.Map<String, Integer> counts = new java.util.HashMap<>();
                for (String n : toolNamesInCurrentQuery) {
                    counts.merge(n, 1, Integer::sum);
                }
                for (int c : counts.values()) if (c >= 3) { shouldRun = true; break; }
            }
            if (shouldRun) {
                stratRec = maybeExtractStrategy(transcript, now);
                if (stratRec != null) {
                    strategyExtractions.incrementAndGet();
                    if (store != null) {
                        if (currentProjectCwd != null) {
                            store.appendProjectExperience(currentProjectCwd, stratRec);
                        } else {
                            store.appendUserExperience(stratRec);
                        }
                    }
                    if (extraExperienceSink != null) extraExperienceSink.add(stratRec);
                }
            }
        }
        // Clear the working buffer (free the LRU space)
        if (currentBuffer != null) {
            currentBuffer.clear();
            workingBufferClears.incrementAndGet();
        }
        // optional MemoryExtractor pass. When wired (daemon-side)
        // and the transcript crosses the threshold (10k tokens for the
        // first pass, 5k between subsequent passes, 3+ tool calls in
        // between — matches the existing MemoryExtractor.shouldExtract
        // semantics), the LLM-backed digest is written to THIS
        // session's summary file. Best-effort: failures are logged
        // but never thrown.
        //
        // ★ R473: the summary is written under the ACTIVE session id
        // (the engine's session id, the same one the reader uses) —
        // before, the file was keyed by agent type, so every session
        // overwrote the last one's digest.
        if (memoryExtractor != null && transcript != null && !transcript.isEmpty()) {
            try {
                if (memoryExtractor.shouldExtract(transcript)) {
                    String sid = activeSessionId();
                    boolean wrote = memoryExtractor.extract(transcript, sid);
                    if (audit != null) {
                        java.nio.file.Path summaryFile = memoryExtractor.memoryFile(sid);
                        audit.record(null, MemoryAudit.Action.WRITE,
                                null, summaryFile.toString(),
                                "session-summary", sid,
                                wrote ? MemoryAudit.Decision.ALLOW : MemoryAudit.Decision.DENY,
                                java.util.Map.of("path", summaryFile.toString()));
                    }
                }
            } catch (Exception extractEx) {
                LOG.warn("memory extractor pass failed: {}", extractEx.getMessage());
            }
        }
        // R280: auto-append a project-memory session-change entry on
        // successful query end. Best-effort. The summary is derived from
        // the last assistant turn's text content (heuristic, no LLM).
        // When currentProjectCwd is null (session ran without project
        // context), we skip — project memory is project-scoped by design.
        if (success && store != null && currentProjectCwd != null
                && transcript != null && !transcript.isEmpty()) {
            try {
                String summary = R280DeriveSessionSummary.fromTranscript(transcript);
                if (summary != null && !summary.isBlank()) {
                    // R423: under the ACTIVE session id -- the reader
                    // excludes appState.sessionId(), so the writer must
                    // record that one (the lifecycle's own id is a
                    // daemon-scoped random id, and the two never matched).
                    store.appendSessionChange(currentProjectCwd, activeSessionId(), summary);
                    if (audit != null) {
                        audit.record(null, MemoryAudit.Action.WRITE,
                                MemoryScope.PROJECT, "session-change", "session-change",
                                activeSessionId(), MemoryAudit.Decision.ALLOW,
                                java.util.Map.of("cwd", currentProjectCwd,
                                        "summaryLen", Integer.toString(summary.length())));
                    }
                }
            } catch (Exception projEx) {
                LOG.warn("R280 appendSessionChange failed: {}", projEx.getMessage());
            }
        }
        return new QueryEndReport(
                caseRec != null,
                stratRec != null,
                caseRec,
                stratRec);
    }

    public record QueryEndReport(
            boolean caseExtracted,
            boolean strategyExtracted,
            ExperienceRecord caseRecord,
            ExperienceRecord strategyRecord
    ) {}

    // ----------------------------------------------------------------
    // Tier 2 helper: extractCaseFromTranscript
    // ----------------------------------------------------------------

    /**
     * Build a Case-based experience record from the transcript.
     *
     * <p>Body = last assistant message + a short "tools used" line.
     * Title = first user message, truncated to 80 chars. No LLM call.
     *
     * @return the new record, or {@code null} if the transcript is
     *         too sparse to bother (no user/assistant turn, or both
     *         bodies empty).
     */
    public ExperienceRecord extractCaseFromTranscript(List<Message> transcript, Instant now) {
        if (transcript == null || transcript.isEmpty()) return null;
        Message firstUser = null;
        Message lastAssistant = null;
        for (Message m : transcript) {
            if (m.role() == Role.USER && firstUser == null) firstUser = m;
            if (m.role() == Role.ASSISTANT) lastAssistant = m;
        }
        if (firstUser == null) return null;
        String title = truncate(firstUser.textContent() == null ? "(empty)" : firstUser.textContent().strip(), 80);
        StringBuilder body = new StringBuilder();
        if (lastAssistant != null && lastAssistant.textContent() != null
                && !lastAssistant.textContent().isBlank()) {
            body.append("## Last assistant response\n\n")
                .append(truncate(lastAssistant.textContent().strip(), config.caseBodyMaxChars))
                .append("\n\n");
        }
        if (!toolNamesInCurrentQuery.isEmpty()) {
            body.append("## Tools used\n\n");
            java.util.Map<String, Integer> counts = new java.util.LinkedHashMap<>();
            for (String n : toolNamesInCurrentQuery) counts.merge(n, 1, Integer::sum);
            for (var e : counts.entrySet()) body.append("- ").append(e.getKey()).append(" × ").append(e.getValue()).append("\n");
            body.append("\n");
        }
        if (body.length() == 0) return null;
        List<String> tags = new ArrayList<>(toolNamesInCurrentQuery.size());
        for (String n : toolNamesInCurrentQuery) {
            if (!tags.contains(n)) tags.add(n);
            if (tags.size() >= 8) break;
        }
        return new ExperienceRecord(
                UUID.randomUUID().toString(),
                ExperienceKind.CASE,
                title,
                body.toString(),
                now,
                sessionId,
                currentUserInput == null ? title : truncate(currentUserInput, 200),
                "success",
                0.5, 0L,
                tags,
                List.of()
        );
    }

    /**
     * Tier 3 helper. prior round: LLM-backed strategy extraction.
     *
     * <p>Builds a focused prompt that asks the model to distil a
     * transferable strategy from the transcript. Requires
     * {@link #strategyChatClient} to be wired. Returns null when:
     * <ul>
     *   <li>strategy chat client is null</li>
     *   <li>transcript is empty or too short to extract from</li>
     *   <li>the LLM call fails or returns empty text</li>
     * </ul>
     *
     * <p>Best-effort: never throws. The LLM call is bounded by
     * {@code strategyBodyMaxChars} (default 1500) so a runaway
     * response can't blow the system prompt later.
     */
    public ExperienceRecord maybeExtractStrategy(List<Message> transcript, Instant now) {
        if (strategyChatClient == null) return null;
        if (transcript == null || transcript.isEmpty()) return null;
        // Take the last 6 messages (or fewer) — enough context for
        // the LLM to see the resolution, cheap enough to fit in a
        // small prompt.
        int n = Math.min(6, transcript.size());
        StringBuilder convo = new StringBuilder();
        for (int i = transcript.size() - n; i < transcript.size(); i++) {
            Message m = transcript.get(i);
            if (m == null) continue;
            String text = m.textContent();
            if (text == null) text = "";
            convo.append("[").append(m.role()).append("] ")
                 .append(text.strip().replace("\n", " "))
                 .append("\n");
        }
        if (convo.length() < 30) return null;  // too short to learn from
        // R424: THE ONE-CALL-PER-SESSION BUDGET. The class javadoc and
        // DaemonRunner's comment both promise "at most one LLM call per
        // session" — and there was no gate at all: every successful
        // query whose transcript matched the heuristic fired another
        // distillation, one model call each.
        //
        // ★ THE BUDGET IS SPENT BY THE CALL, not by a successful
        // extraction ⇒ a failing call cannot be retried forever.
        // ★ the key is the ACTIVE session id (R423), not the
        // lifecycle's own id ⇒ the budget is per SESSION, not per
        // daemon (the lifecycle is a daemon-scoped singleton).
        String budgetKey = activeSessionId();
        if (!strategyBudgetAvailable(budgetKey)) {
            if (audit != null) {
                audit.record(null, MemoryAudit.Action.WRITE, null, null, "strategy-budget",
                        budgetKey, MemoryAudit.Decision.DENY,
                        java.util.Map.of("session", budgetKey));
            }
            return null;
        }
        spendStrategyBudget(budgetKey);
        String response;
        try {
            response = runStrategyChat(buildStrategyPrompt(convo));
        } catch (Exception e) {
            LOG.warn("strategy chat call failed: {}", e.getMessage());
            return null;
        }
        if (response == null || response.isBlank() || "NONE".equalsIgnoreCase(response.trim())) {
            return null;
        }
        String strategy = response.trim();
        if (strategy.length() > config.strategyBodyMaxChars) {
            strategy = strategy.substring(0, config.strategyBodyMaxChars - 1) + "…";
        }
        String title = "strategy: " + truncate(strategy, 80);
        String body = "## Distilled strategy\n\n" + strategy +
                "\n\n## Source conversation (last " + n + " messages)\n\n" + convo;
        List<String> tags = extractTags(strategy, 6);
        ExperienceRecord rec = new ExperienceRecord(
                java.util.UUID.randomUUID().toString(),
                ExperienceKind.STRATEGY,
                title,
                body,
                now == null ? Instant.now() : now,
                sessionId,
                currentUserInput == null ? title : truncate(currentUserInput, 200),
                "success",
                0.5, 0L,
                tags,
                List.of());
        if (audit != null) {
            audit.record(null, MemoryAudit.Action.WRITE, null, rec.id(), "experience",
                    sessionId, MemoryAudit.Decision.ALLOW,
                    java.util.Map.of("kind", "strategy", "title", title));
        }
        return rec;
    }

    private static String buildStrategyPrompt(StringBuilder convo) {
        return "You are distilling a transferable strategy from a recent agent " +
                "session. Look at the conversation below and write a short, generalizable " +
                "rule or workflow that would help a future agent handle a similar task. " +
                "Keep it under 200 characters. Format: a single line, no prefix. " +
                "If the conversation is too trivial to abstract, return the literal " +
                "string \"NONE\".\n\n" +
                "Conversation:\n" + convo;
    }

    /**
     * Run the strategy chat with a tight text response. Drain the
     * {@code Stream<StreamEvent>} synchronously to assemble the final text.
     */
    private String runStrategyChat(String prompt) {
        if (strategyChatClient == null) return null;
        List<Message> req = new ArrayList<>();
        req.add(Message.userText(prompt));
        StringBuilder out = new StringBuilder();
        // R746b: close the stream. Synchronous in-process
        // strategy chat — close-only, no bounded wait (see
        // docs/R746-consumer-guard-rollout.md).
        try (java.util.stream.Stream<org.aethercode.core.stream.StreamEvent> stream =
                     strategyChatClient.stream(req,
                             "You distil transferable strategies from agent sessions. Be concise.",
                             List.of())) {
            for (java.util.Iterator<org.aethercode.core.stream.StreamEvent> it = stream.iterator();
                 it.hasNext(); ) {
                org.aethercode.core.stream.StreamEvent ev = it.next();
                if (ev instanceof org.aethercode.core.stream.StreamEvent.TextDelta td) {
                    out.append(td.text());
                } else if (ev instanceof org.aethercode.core.stream.StreamEvent.RunEnd) {
                    break;
                }
            }
        }
        return out.toString();
    }

    // ----------------------------------------------------------------
    // Experience recall
    // ----------------------------------------------------------------

    /**
     * Default cap for {@link #recallExperience(String, String, int)}.
     * Top-3 from each scope (user + project) keeps the system-prompt
     * section bounded even if the experience store grows large.
     */
    public static final int DEFAULT_RECALL_PER_SCOPE = 3;

    /**
     * recall top-K experience records relevant to the current
     * user input. Pulls from both user-scope and project-scope stores,
     * filters by token overlap (cheap), and bumps {@code utility} on
     * every hit so the next call sees a re-ranked list.
     *
     * <p>Best-effort: returns an empty list if the store is unavailable
     * or no experience is recorded yet.
     *
     * @param userInput the user's current query (used as the recall signal)
     * @param k         cap per scope (use {@link #DEFAULT_RECALL_PER_SCOPE})
     * @return merged list of recalled experiences, most relevant first
     */
    public List<ExperienceRecord> recallExperience(String userInput, int k) {
        if (!config.enabled) return List.of();
        if (store == null) return List.of();
        if (k <= 0) k = DEFAULT_RECALL_PER_SCOPE;
        List<String> tagFilter = extractTags(userInput, 6);
        // user scope
        List<ExperienceRecord> userHits = filterByOverlap(store.listUserExperience(k), userInput);
        // project scope (if bound)
        List<ExperienceRecord> projectHits = List.of();
        if (currentProjectCwd != null) {
            projectHits = filterByOverlap(store.listProjectExperience(currentProjectCwd, k), userInput);
        }
        // Merge: project first if its top-1 is more relevant than user top-1
        // (heuristic: the user is asking about the current project).
        List<ExperienceRecord> merged = new ArrayList<>(k * 2);
        int ui = 0, pi = 0;
        while (merged.size() < k * 2 && (ui < userHits.size() || pi < projectHits.size())) {
            // Project gets a slight priority on its first hit (assumes the
            // user is asking about the current project, not global
            // conventions). Beyond the first, alternate by utility rank.
            if (pi < projectHits.size() && (ui >= userHits.size() || pi == 0)) {
                merged.add(projectHits.get(pi++));
            } else if (ui < userHits.size()) {
                merged.add(userHits.get(ui++));
            } else {
                merged.add(projectHits.get(pi++));
            }
        }
        // Trim to final cap (k from each = 2k max)
        if (merged.size() > k * 2) merged = merged.subList(0, k * 2);
        // Bump utility on every hit so the next call sees a re-ranked list.
        for (ExperienceRecord r : merged) {
            store.recordExperienceUse(currentProjectCwd, r.id());
        }
        if (audit != null && !merged.isEmpty()) {
            audit.record(null, MemoryAudit.Action.RECALL, null, null, "experience",
                    sessionId, MemoryAudit.Decision.ALLOW,
                    java.util.Map.of("count", Integer.toString(merged.size()),
                            "userK", Integer.toString(userHits.size()),
                            "projectK", Integer.toString(projectHits.size())));
        }
        return merged;
    }

    /**
     * Cheap token-overlap filter: drop records whose combined title+tags
     * share no token with the user input. Keeps the order from
     * {@link ExperienceStore#topK} (utility desc).
     */
    private static List<ExperienceRecord> filterByOverlap(List<ExperienceRecord> source, String userInput) {
        if (source == null || source.isEmpty()) return List.of();
        if (userInput == null || userInput.isBlank()) return source;
        java.util.Set<String> qTokens = tokenize(userInput.toLowerCase());
        if (qTokens.isEmpty()) return source;
        List<ExperienceRecord> kept = new ArrayList<>();
        for (ExperienceRecord r : source) {
            String bag = (r.title() + " " + String.join(" ", r.tags())).toLowerCase();
            java.util.Set<String> rTokens = tokenize(bag);
            for (String t : rTokens) {
                if (qTokens.contains(t)) {
                    kept.add(r);
                    break;
                }
            }
        }
        return kept.isEmpty() ? source : kept;
    }

    /** Build a tag filter from the user input — first 6 non-stopword tokens. */
    private static List<String> extractTags(String userInput, int max) {
        if (userInput == null || userInput.isBlank()) return List.of();
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        for (String t : userInput.toLowerCase().split("[^a-z0-9一-龥]+")) {
            if (t.length() < 3) continue;
            if (STOPWORDS.contains(t)) continue;
            out.add(t);
            if (out.size() >= max) break;
        }
        return new ArrayList<>(out);
    }

    private static final java.util.Set<String> STOPWORDS = java.util.Set.of(
            "the", "and", "for", "are", "but", "not", "you", "all", "can", "had",
            "her", "was", "one", "our", "out", "day", "get", "has", "him", "his",
            "how", "its", "may", "new", "now", "old", "see", "two", "way", "who",
            "boy", "did", "use", "what", "when", "your", "this", "that",
            "with", "from", "have", "will", "would", "there", "their", "which",
            "about", "could", "should", "shouldn't", "don't", "doesn't", "isn't"
    );

    private static java.util.Set<String> tokenize(String s) {
        java.util.Set<String> out = new java.util.HashSet<>();
        if (s == null) return out;
        for (String t : s.split("[^a-z0-9一-龥]+")) {
            if (t.length() >= 2) out.add(t);
        }
        return out;
    }

    /**
     * render a list of recalled experiences as a markdown section
     * suitable for the system prompt. Empty string when the list is
     * null or empty.
     */
    public static String renderExperienceSection(List<ExperienceRecord> records) {
        if (records == null || records.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        sb.append("## Past experience (auto-recalled)\n");
        int i = 1;
        for (ExperienceRecord r : records) {
            sb.append("\n### ").append(i++).append(". ")
                    .append(r.title() == null ? "(untitled)" : r.title().strip());
            if (r.kind() != null) {
                sb.append(" [").append(r.kind().wire()).append("]");
            }
            sb.append("\n\n");
            // Body — strip Markdown headers we don't need to repeat; keep
            // the first 1500 chars to bound the system-prompt size.
            String body = r.body() == null ? "" : r.body();
            if (body.length() > 1500) body = body.substring(0, 1499) + "…";
            sb.append(body);
            if (!body.endsWith("\n")) sb.append("\n");
        }
        return sb.toString();
    }

    // ----------------------------------------------------------------
    // SESSION k/v recall
    // ----------------------------------------------------------------

    /**
     * recall k/v entries from the current session's session_store
     * (the {@link SessionMemoryStore} SQLite table). Cheap — the
     * session table is small (one row per session). Filters by token
     * overlap with the user input; falls back to "all" if no overlap
     * (the user might be asking about something they just told us).
     *
     * <p>Designed for the R232 SESSION-into-recall gap: the previous
     * flow only scanned USER/PROJECT file-backed memory, so anything
     * a user said earlier in the same session ("use junit 5", "the
     * build command is mvn -B install", ...) wasn't surfaced into
     * later turns' system prompts.
     */
    public List<SessionMemoryStore.MemoryEntry> recallSessionKv(String sessionId, String userInput, int k) {
        if (!config.enabled) return List.of();
        if (store == null) return List.of();
        if (sessionId == null || sessionId.isBlank()) return List.of();
        SessionMemoryStore ss = store.sessionStore();
        if (ss == null) return List.of();
        List<SessionMemoryStore.MemoryEntry> all;
        try {
            all = ss.listMemory(sessionId);
        } catch (Exception e) {
            LOG.warn("session k/v list failed: {}", e.getMessage());
            return List.of();
        }
        if (all == null || all.isEmpty()) return List.of();
        if (k <= 0) k = 16;
        // Token overlap filter
        java.util.Set<String> qTokens = tokenize(userInput == null ? "" : userInput.toLowerCase());
        List<SessionMemoryStore.MemoryEntry> matched = new ArrayList<>();
        for (SessionMemoryStore.MemoryEntry e : all) {
            if (qTokens.isEmpty()) {
                matched.add(e);
                if (matched.size() >= k) break;
                continue;
            }
            String bag = (e.key() + " " + e.value()).toLowerCase();
            java.util.Set<String> eTokens = tokenize(bag);
            for (String t : eTokens) {
                if (qTokens.contains(t)) {
                    matched.add(e);
                    break;
                }
            }
            if (matched.size() >= k) break;
        }
        // If no overlap, surface the most recent (assumes the user
        // is asking about something they just told us).
        if (matched.isEmpty()) {
            int n = Math.min(k, all.size());
            for (int i = 0; i < n; i++) matched.add(all.get(i));
        }
        if (audit != null && !matched.isEmpty()) {
            audit.record(null, MemoryAudit.Action.RECALL, MemoryScope.SESSION,
                    null, "kv", sessionId, MemoryAudit.Decision.ALLOW,
                    java.util.Map.of("count", Integer.toString(matched.size())));
        }
        return matched;
    }

    /**
     * render a list of session k/v entries as a small system-prompt
     * section. Best-effort: empty when the list is null/empty.
     */
    public static String renderSessionKvSection(List<SessionMemoryStore.MemoryEntry> entries) {
        if (entries == null || entries.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        sb.append("## Session facts (auto-recalled)\n");
        for (SessionMemoryStore.MemoryEntry e : entries) {
            sb.append("- **").append(e.key()).append("**: ");
            String v = e.value() == null ? "" : e.value();
            if (v.length() > 500) v = v.substring(0, 499) + "…";
            sb.append(v).append("\n");
        }
        return sb.toString();
    }

    // ----------------------------------------------------------------
    // R419c: the scored set must BE the injected set
    // ----------------------------------------------------------------

    /** How many scored entries to put in front of the model per turn. */
    public static final int DEFAULT_SCORED_ENTRIES = 8;

    /** Soft cap on the characters of one rendered entry. */
    private static final int MAX_SCORED_ENTRY_CHARS = 2_000;

    /**
     * One entry the forgetting policy scored, with the score it got and the
     * scope it came from.
     */
    public record ScoredEntry(FileBackedMemory.MemoryItem item, String scope, double score) {}

    /**
     * R419c: pick the entries the forgetting policy scores highest and hand
     * them back so the engine can put them in front of the model.
     *
     * <p>Until this, the set the policy scored and the set the model actually
     * saw never overlapped. The scored set is the {@code FileBackedMemory}
     * entries in {@code MEMORY.md}; the seen set is the other {@code .md}
     * files under the memory dir — and {@code MemoryRecall.candidates（原 scan）} skips
     * {@code MEMORY.md} BY NAME. The only class that read it
     * ({@code MemoryPromptBuilder}) had no production caller. A forgetting
     * policy with no subject is a policy that cannot work: it scored a set
     * nobody read and deleted a set nobody had seen. Now the scored set IS
     * the injected set.
     *
     * <p>Selection:
     * <ol>
     *   <li>score every live entry with the SAME {@link ForgettingPolicy} the
     *       decay pass judges by, per store, so the normalisation base
     *       matches (the decay pass computes its base per store too);</li>
     *   <li>drop entries below the soft-delete threshold — do not put in
     *       front of the model what the policy is about to forget;</li>
     *   <li>take the top {@code k-1} by score;</li>
     *   <li>reserve one slot for the best entry the model has never seen
     *       ({@code accessCount == 0}). Without it a new entry can never beat
     *       the entries surfaced before it (their access count is already
     *       higher), so it would be forgotten without ever having been
     *       used.</li>
     * </ol>
     *
     * <p>The touch: an entry put in front of the model for the first time in
     * this session gets its access counter bumped, so the counter finally
     * means "the model actually saw this" and not just "a client read this".
     * Entries already surfaced in this session are NOT bumped again — the
     * section is a fixed always-on block, and bumping once per turn would
     * inflate the counter with turn count rather than usage.
     *
     * <p>Note: {@code FileBackedMemory.touch} also refreshes {@code updatedAt},
     * and the recency term is computed from {@code updatedAt}. So being
     * surfaced keeps an entry's recency fresh — that is what makes the
     * retention set converge: the entries that keep being shown survive, the
     * ones that stop being shown age out and are tombstoned once the grace
     * window passes. It also means "surfaced" and "revised" share one
     * timestamp; that conflation is pre-existing and tracked on its own.
     *
     * @param alreadySurfacedIds ids already shown to the model this session
     * @param k                 how many entries to return at most
     */
    public List<ScoredEntry> recallScoredEntries(Set<String> alreadySurfacedIds, int k) {
        List<ScoredEntry> out = new ArrayList<>();
        if (store == null || k <= 0 || !config.enabled) return out;
        // R419i: the entries-only view of the unified ranking. The
        // engine ranks the POOLED candidates (topic files + entries)
        // together; this method stays for callers that want only the
        // entries, and it uses the SAME selection rule so the two
        // cannot drift apart.
        List<MemoryRanker.Candidate> pool = entryCandidates();
        if (pool.isEmpty()) return out;
        List<MemoryRanker.Ranked> ranked = MemoryRanker.rank(pool, "", List.of());
        for (MemoryRanker.Ranked r : selectAndTouch(ranked, k, alreadySurfacedIds)) {
            MemoryRanker.Candidate c = r.candidate();
            FileBackedMemory.MemoryItem item = findItem(c.scope(), c.id());
            if (item != null) out.add(new ScoredEntry(item, c.scope(), r.factors().total()));
        }
        return out;
    }

    /**
     * R419i (B3): the structured entries as ranking candidates.
     *
     * <p>These are pooled with the topic files and ranked by the SAME
     * three-factor rule, so an entry competes with a file in one list
     * instead of sitting in a list ordered by a different rule.
     *
     * <p>★ THE SOFT-DELETE FLOOR STILL GATES ★ an entry the forgetting
     * policy is about to forget is not a candidate at all: the policy
     * judges what to keep, the ranking decides what to show.
     *
     * <p>★ WHERE THE FREQUENCY SIGNAL WENT ★ the forgetting policy's
     * frequency term is not a retrieval factor, but it is not lost
     * either: being surfaced calls {@code touch()}, which refreshes the
     * entry's {@code updatedAt} — so a memory that keeps being used
     * keeps its recency factor high. Frequency reaches the retrieval
     * path through recency.
     */
    public List<MemoryRanker.Candidate> entryCandidates() {
        return entryCandidates(false);
    }

    /**
     * R425: the structured entries as ranking candidates, with or
     * without the sensitive ones.
     *
     * <p>★ WHY THE DEFAULT IS "WITHOUT" ★ a label nobody reads is a
     * label that does not exist: {@link Sensitivity#isHiddenByDefault()}
     * had exactly ONE caller and it was a test. An entry labelled
     * {@code PII} or {@code SENSITIVE} was therefore injected into the
     * model prompt like any other — the label was stored, and no
     * downstream code ever asked. This method is the first reader.
     *
     * <p>★ WHERE THE GATE SITS ★ on the ENTRY path — the path that
     * puts STRUCTURED ENTRIES in front of the model. Topic FILES have
     * no sensitivity field to filter on (see {@link Sensitivity}).
     *
     * <p>★ AND IT IS AUDITED ★ every skipped entry is written to the
     * audit log as {@code filtered-pii}, so "the label kept it out" is
     * a fact in the log and not only a behaviour.
     *
     * <p>★ WHO OPTS IN ★ the management reads ({@code memory/get} /
     * {@code memory/list}) are NOT filtered — they are an explicit
     * request for a named entry or a listing. Only the path that feeds
     * the MODEL defaults to hiding them.
     *
     * @param includeSensitive true to hand back the PII / SENSITIVE
     *                         entries as well
     */
    public List<MemoryRanker.Candidate> entryCandidates(boolean includeSensitive) {
        List<MemoryRanker.Candidate> out = new ArrayList<>();
        if (store == null) return out;
        Instant now = Instant.now();
        collectEntryCandidates(store.userStore(), MemoryScope.USER, "user", out, now, includeSensitive);
        if (currentProjectCwd != null) {
            FileBackedMemory projectStore = store.publicProjectStore(currentProjectCwd);
            if (projectStore != null) {
                collectEntryCandidates(projectStore, MemoryScope.PROJECT, "project", out, now, includeSensitive);
            }
        }
        return out;
    }

    private void collectEntryCandidates(FileBackedMemory mem, MemoryScope memoryScope, String scope,
                                       List<MemoryRanker.Candidate> out, Instant now,
                                       boolean includeSensitive) {
        if (mem == null) return;
        List<FileBackedMemory.MemoryItem> items = mem.all();
        if (items.isEmpty()) return;
        // The decay pass computes its normalisation base per store too
        // (ForgettingPolicy.runDecayPass), so scoring per store keeps the
        // injected ranking identical to the one the policy judges by.
        // R419p: the basis carries the "is the frequency signal flat
        // across this store?" answer too — the same yardstick, not just
        // the same divisor.
        org.aethercode.memory.ForgettingPolicy.Basis basis =
                org.aethercode.memory.ForgettingPolicy.basisFor(items);
        double floor = forgettingPolicy.tombstoneThreshold();
        for (FileBackedMemory.MemoryItem it : items) {
            // ★ R425: THE SENSITIVITY GATE ★ an entry labelled PII or
            // SENSITIVE does not reach the model unless the caller
            // explicitly asked for it. The label has been stored since
            // R230 and NOTHING read it until here.
            if (!includeSensitive && it.sensitivity() != null
                    && it.sensitivity().isHiddenByDefault()) {
                auditFilteredPii(memoryScope, it);
                continue;
            }
            double score = forgettingPolicy.score(it, basis, now);
            if (score < floor) continue;
            double utility = forgettingPolicy.components(it, basis, now).utility();
            // R419i: recency is measured on the LAST ACCESS (the paper's
            // "recency (last access)"), not on the last edit. A memory
            // that keeps being used keeps its recency; one that is only
            // edited does not.
            Instant stamp = it.lastAccessedAt() != null ? it.lastAccessedAt()
                    : (it.updatedAt() != null ? it.updatedAt() : it.createdAt());
            String content = it.content() == null ? "" : it.content();
            out.add(new MemoryRanker.Candidate(
                    MemoryRanker.Kind.ENTRY,
                    it.id(), scope,
                    firstLine(content),
                    searchableText(it),
                    stamp,
                    // the stored importance (the "utility=" tag). Absent
                    // means "not recorded", not "zero" — see MemoryRanker.
                    utility > 0 ? utility : null,
                    content,
                    (int) Math.min(Integer.MAX_VALUE, it.accessCount())));
        }
    }

    /**
     * R425: write down that an entry was withheld from the prompt
     * because of its sensitivity label.
     *
     * <p>★ WHY THIS LINE EXISTS ★ the {@code filtered-pii} decision had
     * NO producer at all — it was an enum value and nothing else, so
     * "the audit log can tell you that a PII entry was filtered" was a
     * statement about a type. Now the filter and the line are the same
     * event: the entry was withheld, and the log says so, naming it.
     *
     * <p>★ R490: THE SCOPE IS STATED, NOT GUESSED ★ this used to take a
     * label ("user" / "project") and derive the scope from it with
     * {@code "project".equals(scope) ? PROJECT : USER} — a scope decided by
     * a string comparison.  The call site knows the scope, so it says so.
     * The label stays where it belongs: as the candidate's scope.
     */
    private void auditFilteredPii(MemoryScope scope, FileBackedMemory.MemoryItem it) {
        if (audit == null) return;
        audit.record(null, MemoryAudit.Action.RECALL,
                scope == null ? MemoryScope.USER : scope,
                it.id(), null, activeSessionId(),
                MemoryAudit.Decision.FILTERED_PII,
                java.util.Map.of(
                        "scope", scope == null ? "user" : scope.name().toLowerCase(),
                        "sensitivity", it.sensitivity() == null
                                ? Sensitivity.INTERNAL.name() : it.sensitivity().name(),
                        "reason", "sensitivity"));
    }

    /**
     * R419i: pick the candidates to put in front of the model, and record
     * the access.
     *
     * <p>★ THE EXPLORATION SLOT ★ one slot is reserved for the best
     * candidate the model has never seen — an entry whose
     * {@code accessCount == 0}. Without it a new memory can never beat
     * the ones surfaced before it (their access count is already
     * higher), so it would be forgotten without ever having been used.
     *
     * <p>★ THE TOUCH ★ an entry that reaches the model for the FIRST
     * time in this session gets its counter bumped, so the counter
     * means "the model actually saw this" and not just "a client read
     * this". Entries already surfaced in this session are NOT bumped
     * again — the section is a fixed always-on block, and bumping once
     * per turn would inflate the counter with turn count.
     *
     * @param ranked            the ranked candidates (already sorted)
     * @param k                 how many to return at most
     * @param alreadySurfacedIds ids already shown to the model this session
     */
    public List<MemoryRanker.Ranked> selectAndTouch(List<MemoryRanker.Ranked> ranked, int k,
                                                     Set<String> alreadySurfacedIds) {
        List<MemoryRanker.Ranked> out = new ArrayList<>();
        if (ranked == null || k <= 0) return out;
        List<MemoryRanker.Ranked> selected = new ArrayList<>();
        Set<String> selectedIds = new HashSet<>();
        int rankedSlots = Math.max(0, k - 1);   // one slot reserved for exploration
        for (MemoryRanker.Ranked r : ranked) {
            if (selected.size() >= rankedSlots) break;
            selected.add(r);
            selectedIds.add(r.candidate().id());
        }
        for (MemoryRanker.Ranked r : ranked) {
            if (selected.size() >= k) break;
            MemoryRanker.Candidate c = r.candidate();
            if (c.kind() != MemoryRanker.Kind.ENTRY) continue;
            if (c.accessCount() != 0) continue;
            if (!selectedIds.add(c.id())) continue;   // already in the ranked slots
            selected.add(r);
        }
        for (MemoryRanker.Ranked r : selected) {
            MemoryRanker.Candidate c = r.candidate();
            if (c.kind() != MemoryRanker.Kind.ENTRY) continue;
            if (alreadySurfacedIds != null && alreadySurfacedIds.contains(c.id())) continue;
            FileBackedMemory mem = storeFor(c.scope());
            if (mem != null) mem.touch(c.id());
        }
        out.addAll(selected);
        return out;
    }

    /** the store a scope label refers to. */
    private FileBackedMemory storeFor(String scope) {
        if (store == null) return null;
        if ("project".equals(scope)) {
            return currentProjectCwd == null ? null : store.publicProjectStore(currentProjectCwd);
        }
        return store.userStore();
    }

    private FileBackedMemory.MemoryItem findItem(String scope, String id) {
        FileBackedMemory mem = storeFor(scope);
        if (mem == null || id == null) return null;
        return mem.get(id).orElse(null);
    }

    private static String firstLine(String s) {
        if (s == null) return "";
        int nl = s.indexOf('\n');
        String line = nl < 0 ? s : s.substring(0, nl);
        return line.length() > 80 ? line.substring(0, 80) : line;
    }

    /** the text the relevance factor matches against: the content plus the tags. */
    private static String searchableText(FileBackedMemory.MemoryItem it) {
        StringBuilder sb = new StringBuilder();
        sb.append(it.content() == null ? "" : it.content());
        if (it.tags() != null) {
            for (String t : it.tags()) sb.append('\n').append(t == null ? "" : t);
        }
        return sb.toString();
    }

    /**
     * Render the scored entries as a system-prompt section.
     *
     * <p>No depth-2 ("## ") headers on purpose: the engine counts "## "
     * headers to report "recalled N memory file(s)", and a section heading at
     * that depth would be miscounted as a recalled file.
     */
    public static String renderScoredSection(List<ScoredEntry> entries) {
        if (entries == null || entries.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        sb.append("# Retained memories (forgetting-policy ranked)\n");
        for (ScoredEntry e : entries) {
            sb.append("\n[").append(e.scope()).append("] ");
            String content = e.item() == null ? "" : e.item().content();
            if (content == null) content = "";
            if (content.length() > MAX_SCORED_ENTRY_CHARS) {
                content = content.substring(0, MAX_SCORED_ENTRY_CHARS) + "…";
            }
            sb.append(content).append("\n");
        }
        return sb.toString();
    }

    // ----------------------------------------------------------------
    // Tier 4: periodic decay
    // ----------------------------------------------------------------

    /**
     * Run a single decay pass NOW, on the caller's thread.
     *
     * <p>★ R424: the throttle is REAL now — each store's pass is
     * given {@code config.decayMaxItems} as its budget, and it forgets
     * at most that many items per pass. The cap bounds HOW MANY are
     * forgotten, never WHICH ones qualify; the ones that did not fit
     * are still there and the next pass picks them up.
     *
     * <p>★ R484: this is the EXPLICIT API ("run one now"), and it runs on
     * the caller's thread.  The AUTOMATIC triggers (the scheduler tick and
     * the query start) go through {@code requestDecayPass}, which runs the
     * pass on the daemon thread — a query must not pay for a recompute
     * over every item in the store.
     *
     * <p>★ R488: THIS METHOD WAS RENAMED ★ it used to be called
     * {@code runPeriodicDecay()} — a name that said "periodic" while the
     * body said "run one pass now" (R484 moved the periodic trigger to
     * {@code requestDecayPass}).  ⇒ A public method whose name contradicts
     * its body is a contract that lies, and a contract that lies gets read
     * as a contract.  ⇒ ⇒ There is **no deprecated alias**: an alias
     * nobody calls is the same defect wearing a hat, and this module is
     * internal (the SDK is not published to Maven Central — no
     * {@code distributionManagement} in the root POM).
     *
     * <p>Safe to call from any thread.
     */
    public void runDecayPassNow() {
        if (!config.enabled) return;
        synchronized (decayLock) {
            lastDecayAt = Instant.now();
        }
        runDecayPass();
    }

    /**
     * ★ R484: the ONE automatic trigger ★
     *
     * <p>CLAIM the interval, then hand the work to the scheduler thread.
     * The claim comes FIRST: two callers that both find the interval due
     * must not queue two passes — and the claim is what makes the
     * interval a budget on PASSES, not on requests.
     *
     * <p>The work never runs on the caller's thread.  A pass recomputes
     * the scores over EVERY item in the store, so a query that ran it
     * inline made its own latency depend on the size of the memory.
     */
    private void requestDecayPass() {
        if (!config.enabled) return;
        synchronized (decayLock) {
            if (Duration.between(lastDecayAt, Instant.now()).toMillis() < config.decayIntervalMs) {
                return;
            }
            lastDecayAt = Instant.now();
        }
        try {
            scheduler.execute(this::runDecayPass);
        } catch (RejectedExecutionException e) {
            // the lifecycle is shutting down (stop()) -- the pass is skipped
            // rather than run inline: an inline pass would be the SECOND
            // execution path this round removes.
            LOG.debug("memory lifecycle: the scheduler is gone; this decay pass is skipped");
        }
    }

    /**
     * ★ R484: the WORK — one decay pass over the stores. ★
     *
     * <p>This is the only place that runs a pass and the only place that
     * counts one.  It runs on the scheduler thread when the automatic
     * triggers ask for it, and on the caller's thread when
     * {@link #runDecayPassNow()} is called explicitly.
     */
    private void runDecayPass() {
        lastDecayThreadName = Thread.currentThread().getName();
        decayPasses.incrementAndGet();
        try {
            if (store == null) return;
            int total = 0;
            // R424: one clock for both stores ⇒ the two passes judge
            // with the same "now" instead of two different instants.
            Instant now = Instant.now();
            // user scope
            var userStore = store.userStore();
            var userReport = forgettingPolicy.runDecayPass(userStore, false, now, config.decayMaxItems);
            total += userReport.tombstoned() + userReport.decayed();
            decayItemsRemoved.addAndGet(userReport.tombstoned());
            // ★ R425: ONE AUDIT LINE PER SOFT-DELETED ENTRY ★
            // ★ R490: THE SCOPE IS STATED, NOT GUESSED ★ the label is only a
            //   label; the scope is a fact this call site knows.
            auditTombstones(MemoryScope.USER, "user", userReport.tombstonedIds());
            // ★ R490: EVERY PROJECT SCOPE, NOT ONLY THE CURRENT ONE ★
            //   Before this round the pass visited the USER scope and ONE
            //   project -- the one the engine is working in.  A user who
            //   has worked in ten projects therefore had only the LAST
            //   one's project memory ever forgotten, and the impression
            //   "memories fade on their own" was true for half the
            //   scopes.
            java.util.List<String> projectCwds = projectScopesToDecay();
            if (!projectCwds.isEmpty()) {
                // ★ THE BUDGET IS SPLIT, NOT MULTIPLIED ★ decayMaxItems is
                //   "how many entries one pass may touch".  Handing every
                //   project the FULL budget would make the knob mean N
                //   times more work than it says -- and a knob whose
                //   meaning changes with the number of projects is a lie
                //   about how much the daemon does.  => ⇒ the budget is
                //   divided, so the total work stays what the knob says.
                int perProjectBudget = Math.max(1, config.decayMaxItems / projectCwds.size());
                for (String cwd : projectCwds) {
                    // ★ ONE PROJECT MUST NOT STARVE THE OTHERS ★ the whole
                    //   pass is wrapped in ONE try/catch, so a project whose
                    //   store throws used to end the pass -- and the next
                    //   pass hit the same project and ended again, so every
                    //   project AFTER it was never decayed.  => ⇒ each
                    //   project is isolated: the failure is logged and the
                    //   walk continues.
                    try {
                        var projectStore = store.publicProjectStore(cwd);
                        if (projectStore == null) continue;
                        var projReport = forgettingPolicy.runDecayPass(
                                projectStore, false, now, perProjectBudget);
                        total += projReport.tombstoned() + projReport.decayed();
                        decayItemsRemoved.addAndGet(projReport.tombstoned());
                        // ★ THE AUDIT LINE NAMES THE PROJECT ★ the scope label
                        //   used to be a flat "project", so with several
                        //   projects a reader could not tell which one an
                        //   entry came from.  => ⇒ the scope is an explicit
                        //   MemoryScope and the label carries the cwd.
                        auditTombstones(MemoryScope.PROJECT, "project:" + cwd,
                                projReport.tombstonedIds());
                    } catch (RuntimeException e) {
                        // ★ THE PASS CONTINUES ★ one unreadable project
                        //   must not cost the others their decay.
                        LOG.warn("the decay pass failed for the project {}: {}",
                                cwd, e.getMessage());
                    }
                }
            }
            if (audit != null && total > 0) {
                audit.record(null, MemoryAudit.Action.DECAY, null, null, "decay",
                        sessionId,
                        total > 0 ? MemoryAudit.Decision.TOMBSTONED : MemoryAudit.Decision.ALLOW,
                        java.util.Map.of("total", Integer.toString(total)));
            }
        } catch (Exception e) {
            LOG.warn("periodic decay failed: {}", e.getMessage());
        }
    }

    /**
     * ★ R484: TEST SEAM — the thread the last decay pass ran on. ★
     *
     * <p>Package private on purpose: this round is about WHICH THREAD does
     * the work, and the answer has to be observable without opening the
     * class's public surface.
     */
    String lastDecayThreadName() {
        return lastDecayThreadName;
    }

    /**
     * R427: what one {@link #forget} call did.
     *
     * @param scanned how many entries the scope held
     * @param forgotten how many were removed (soft- or hard-deleted)
     * @param ids the ids of the removed entries — the counts alone cannot
     *            answer "which entries were forgotten?"
     * @param hard whether this was the irreversible stage
     */
    public record ForgetReport(int scanned, int forgotten,
                               java.util.List<String> ids, boolean hard) {}

    /**
     * R427: run ONE stage of the forgetting pipeline on demand.
     *
     * <p>★ WHY THIS EXISTS ★ the pipeline had two stages — soft delete
     * (tombstone: move to {@code .trash/}, recoverable) and hard delete
     * (irreversible) — and only the first one had a production entry
     * point. The second existed as a method that only tests called, so
     * the article's §4.12 row ("the hard delete still only shows up in
     * tests") was literally true. Now both stages are reachable, and
     * the caller picks:
     *
     * <ul>
     *   <li>{@code hard=false} → the soft stage: {@code runDecayPass}
     *       with the SAME yardstick the periodic forgetter uses.
     *       {@code force=true} skips the grace window and lowers the
     *       threshold — the aggressive sweep, which until now had no
     *       caller either.</li>
     *   <li>{@code hard=true} → the hard stage: {@code prune}, i.e.
     *       {@code store.remove(id)}, irreversible.</li>
     * </ul>
     *
     * <p>★ EVERY REMOVAL IS NAMED ★ one audit line per removed entry,
     * for both stages — the same rule the soft delete already follows.
     *
     * @param scope {@code "user"} or {@code "project"}
     * @param cwd the project directory (project scope only)
     * @param hard the irreversible stage?
     * @param force the aggressive sweep (soft stage only)
     * @param threshold the score below which an entry is hard-deleted;
     *                  {@code null} means the policy's own threshold
     * @param now the clock
     */
    public ForgetReport forget(String scope, String cwd, boolean hard, boolean force,
                               Double threshold, Instant now) {
        if (store == null) return new ForgetReport(0, 0, java.util.List.of(), hard);
        Instant at = now == null ? Instant.now() : now;
        String scopeLabel = scope == null ? "" : scope.trim().toLowerCase(java.util.Locale.ROOT);
        FileBackedMemory target;
        MemoryScope memoryScope;
        if ("project".equals(scopeLabel)) {
            target = cwd == null || cwd.isBlank() ? null : store.publicProjectStore(cwd);
            memoryScope = MemoryScope.PROJECT;
        } else if ("user".equals(scopeLabel)) {
            target = store.userStore();
            memoryScope = MemoryScope.USER;
        } else {
            return new ForgetReport(0, 0, java.util.List.of(), hard);
        }
        if (target == null) return new ForgetReport(0, 0, java.util.List.of(), hard);
        if (hard) {
            double cut = threshold == null ? forgettingPolicy.pruneThreshold() : threshold;
            ForgettingPolicy.Report report = forgettingPolicy.prune(target, at, cut);
            java.util.List<String> ids = report.prunedIds();
            decayItemsRemoved.addAndGet(report.pruned());
            auditPrunes(memoryScope, ids);
            return new ForgetReport(report.scanned(), report.pruned(), ids, true);
        }
        ForgettingPolicy.Report report =
                forgettingPolicy.runDecayPass(target, force, at, config.decayMaxItems);
        java.util.List<String> ids = report.tombstonedIds();
        decayItemsRemoved.addAndGet(report.tombstoned());
        auditTombstones(memoryScope, scopeLabel, ids);
        return new ForgetReport(report.scanned(), report.tombstoned(), ids, false);
    }

    /**
     * R427: write one audit line PER hard-deleted entry.
     *
     * <p>★ WHY IT IS A SEPARATE ACTION ★ the soft delete and the hard
     * delete are different events: one is recoverable, the other is
     * not. Writing both under {@code tombstone} would make the log
     * unable to say which entries are gone for good.
     */
    private void auditPrunes(MemoryScope scope, java.util.List<String> ids) {
        if (audit == null || ids == null || ids.isEmpty()) return;
        for (String id : ids) {
            audit.record(null, MemoryAudit.Action.PRUNE, scope, id, null,
                    sessionId(), MemoryAudit.Decision.ALLOW,
                    java.util.Map.of("stage", "hard"));
        }
    }

    /**
     * ★ R490: THE PROJECT SCOPES THIS PASS DECAYS ★
     *
     * <p>★ THE CURRENT PROJECT ALWAYS GOES THROUGH ★ it is the one the
     * engine is working in, and its directory may not exist yet (the very
     * first query in a project) -- that is the normal path, not a special
     * case.
     *
     * <p>★ A PROJECT WITH NO MEMORY IS SKIPPED ★ and, more importantly, it
     * is not CREATED: {@link LayeredMemoryStore#publicProjectStore(String)}
     * creates the directory it opens, so walking ten old projects would
     * leave ten empty project directories behind.  A decay pass must not
     * create the things it looks at.
     */
    private java.util.List<String> projectScopesToDecay() {
        java.util.LinkedHashSet<String> candidates = new java.util.LinkedHashSet<>();
        String current = currentProjectCwd;
        if (current != null && !current.isBlank()) {
            candidates.add(current);
        }
        java.util.function.Supplier<java.util.Collection<String>> source = projectScopeSource;
        if (source != null) {
            try {
                java.util.Collection<String> known = source.get();
                if (known != null) {
                    for (String cwd : known) {
                        if (cwd == null || cwd.isBlank()) continue;
                        candidates.add(cwd);
                    }
                }
            } catch (RuntimeException e) {
                // ★ A SOURCE THAT FAILS IS NOT A REASON TO FORGET NOTHING ★
                //   the current project still decays; the known projects
                //   are simply not known on this pass.
                LOG.warn("the project-scope source failed: {}", e.getMessage());
            }
        }
        java.util.List<String> scopes = new java.util.ArrayList<>();
        for (String cwd : candidates) {
            if (cwd.equals(current) || projectScopeHoldsMemory(cwd)) {
                scopes.add(cwd);
            }
        }
        return scopes;
    }

    /**
     * ★ R490: DOES THIS PROJECT HOLD ANY MEMORY? ★
     *
     * <p>The entries live in one file, and the path is computed by the
     * same {@link MemoryPaths} the store uses -- so the question has one
     * answer, not two.
     */
    private boolean projectScopeHoldsMemory(String cwd) {
        try {
            java.nio.file.Path dir = MemoryPaths.agentMemoryDir(
                    agentType, MemoryScope.PROJECT, java.nio.file.Path.of(cwd));
            return java.nio.file.Files.isRegularFile(MemoryPaths.entries(dir));
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * R425: write one audit line PER soft-deleted entry.
     *
     * <p>★ WHY ONE LINE EACH ★ the soft delete used to be recorded
     * under the {@code decay} action with a total, so the log could say
     * "something was forgotten" but never WHICH — and the
     * {@code tombstone} action itself had no producer at all. The entry
     * that moved to {@code .trash/} is now named in the log.
     */
    /** R427: the scope-aware overload — the lifecycle's own
     *  {@link #forget} knows which scope it acted on, while the
     *  periodic pass only has the label. */
    private void auditTombstones(MemoryScope scope, String scopeLabel,
                                 java.util.List<String> ids) {
        if (audit == null || ids == null || ids.isEmpty()) return;
        for (String id : ids) {
            audit.record(null, MemoryAudit.Action.TOMBSTONE, scope,
                    id, null, sessionId(), MemoryAudit.Decision.TOMBSTONED,
                    java.util.Map.of("scope", scopeLabel == null ? "user" : scopeLabel));
        }
    }

    /** Start the periodic decay background task. Idempotent.
     *
     *  <p>★ R484: the tick goes through {@code requestDecayPass}, the same
     *  funnel the query start uses ⇒ the interval is a budget on PASSES
     *  (one per interval, whoever claims it first) and the pass always
     *  runs on this daemon thread. */
    public void start() {
        if (!config.enabled) return;
        if (!schedulerRunning.compareAndSet(false, true)) return;
        scheduler.scheduleAtFixedRate(this::requestDecayPass,
                config.decayIntervalMs, config.decayIntervalMs, TimeUnit.MILLISECONDS);
    }

    /** Stop the periodic decay background task. Safe to call from any thread. */
    public void stop() {
        schedulerRunning.set(false);
        scheduler.shutdownNow();
    }

    // ---------- helpers ----------

    private static String truncate(String s, int max) {
        if (s == null) return "";
        if (s.length() <= max) return s;
        return s.substring(0, max - 1) + "…";
    }
}
