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

package org.aethercode.sdk;

import org.aethercode.core.agent.Subagent;
import org.aethercode.core.app.AppState;
import org.aethercode.core.compact.Compactor;
import org.aethercode.core.cost.CostTracker;
import org.aethercode.core.engine.QueryEngine;
import org.aethercode.core.engine.StreamingToolExecutor;
import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.Message;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.core.tool.Tool;
import org.aethercode.core.transcript.SessionStore;
import org.aethercode.core.transcript.Transcript;
import org.aethercode.engine.springai.SpringAiChatClient;
import org.aethercode.hooks.Hook;
import org.aethercode.hooks.HookRegistry;
import org.aethercode.hooks.Hooks;
import org.aethercode.permission.ProjectPermissionPolicy;
import org.aethercode.permission.SettingsPermissions;
import org.aethercode.permission.Rule;
import org.aethercode.permission.ToolPermissionPrompter;
import org.aethercode.permission.policy.PermissionDocument;
import org.aethercode.permission.preset.PermissionPresets;
import org.aethercode.prompts.SystemPrompt;
import org.aethercode.tools.StandardTools;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * Public SDK entry point. Now that the engine is provided by spring-ai, the
 * constructor's main job is to wire the public API (tools, permissions, hooks,
 * transcript) onto a {@link SpringAiChatClient} and the internal
 * {@link QueryEngine} turn loop. Callers (CLI, TUI, IDEA plugin) only see the
 * {@link #query(String)} entry point and the public types.
 */
public class AetherCodeEngine implements Subagent.SubagentEngine {

    private static final Logger LOG = LoggerFactory.getLogger(AetherCodeEngine.class);

    private final AppState appState;
    private volatile ChatClient chatClient;
    /**
     * R419j (A10): the chat client WITH the model-side hook wrapper.
     *
     * <p>★ WHY A SEPARATE FIELD ★ the constructor checks
     * {@code this.chatClient instanceof SpringAiChatClient} to hand
     * the AppState and the subagent engine to the spring-ai client —
     * replacing that field with a wrapper would break the check. So
     * the raw client stays in the field and the wrapper lives here.
     *
     * <p>★ NEVER STACKED ★ a wrapper around a wrapper would fire
     * {@code PRE_MODEL_QUERY} twice per model call. The wrapper is
     * rebuilt only when the raw client changes (a model switch).
     */
    private volatile org.aethercode.hooks.HookedChatClient hookedChatClient;
    // non-final so we can swap the underlying ProjectPermissionPolicy
    // (or its prompter) when the daemon starts. The default path keeps
    // the field effectively immutable.
    private volatile org.aethercode.core.engine.PermissionPolicy policy;
    // shared per-session skip-confirmation counter. Lives on the
    // engine so the RPC can reach it; the policy consults it on each
    // permission check.
    private final org.aethercode.config.SkipConfirmationRegistry skipConfirmationRegistry;
    // per-session skip-confirmation statistics. Three
    // counters that the daemon tracks so the user can see
    // whether they're using the feature. Incremented on
    // consume (consumed), on setPositive (armed), and on
    // query (promptsTotal). All atomic for thread safety.
    private final java.util.concurrent.atomic.AtomicLong skipStatsConsumed =
            new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicLong skipStatsArmed =
            new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicLong skipStatsPrompts =
            new java.util.concurrent.atomic.AtomicLong();
    // per-tool consume count. Map key = tool name, value =
    // atomic counter. Snapshot via skipStatsByTool(). Cleared
    // when the engine shuts down.
    private final java.util.concurrent.ConcurrentHashMap<String,
            java.util.concurrent.atomic.AtomicLong> skipStatsByTool =
            new java.util.concurrent.ConcurrentHashMap<>();
    /** R409: the prompt's SECTIONS (not a rendered string). The per-turn
     *  renderer re-renders it with this turn's tool table and the session's
     *  current cwd, so the two per-turn facts are never frozen.
     *
     *  <p>Volatile because the rules watcher and the config watcher
     *  replace it when the project's rules / workflow mode change; the
     *  renderer reads it on every turn. */
    private volatile org.aethercode.prompts.SystemPrompt systemPrompt;
    /** R409: the prompt of the LAST turn — the one the model actually
     *  received. The {@code /prompt} preview shows this, so the window
     *  into the prompt shows the same tool table the model was given
     *  (a pruned one), not the session's full pool. */
    private volatile org.aethercode.prompts.SystemPrompt lastTurnPrompt;
    private volatile String planModeSuffix = "";
    private final QueryEngine queryEngine;
    private final HookRegistry hookRegistry;
    /** the StreamingToolExecutor is now a
     *  field (was previously a local in the constructor)
     *  so {@link #setPermissionMode} and
     *  {@link #swapPolicy} can push the freshly-built
     *  policy down to the executor. Previously, the
     *  executor captured the original policy at
     *  construction time and never saw later swaps,
     *  so picking BYPASS_PERMISSIONS in the dropdown updated
     *  the engine's appState but the streaming path
     *  kept consulting the pre-swap policy. The
     *  executor's policy field is now volatile +
     *  mutable (see StreamingToolExecutor.policy). */
    private final org.aethercode.core.engine.StreamingToolExecutor streamingToolExecutor;
    /** per-phase tool-call budget tracker. May be
     *  null (default, no budget enforcement). The
     *  engine does NOT itself record tool calls into
     *  the tracker — the executor / caller is
     *  responsible for {@code recordToolCall} on
     *  each completed tool execution. The
     *  PhaseBudgetHook consults the tracker on
     *  PRE_TOOL_USE and blocks when the current
     *  phase is over budget. */
    private final org.aethercode.hooks.builtin.PhaseTracker phaseTracker;
    /** multi-session manager. May be null
     *  (default, single-engine path). When set, the
     *  AetherCodeMethods RPCs route by sessionId to
     *  the engine registered for that session.
     *
     *  <p>prior round: relaxed from {@code final} to
     *  {@code volatile} so {@link #setSessionManager}
     *  can install the manager post-construction
     *  (the daemon pattern: the CLI builds the
     *  engine, the daemon wires the manager).
     *  Volatile because the setter is called from
     *  the same thread that uses the manager, but
     *  readers (the {@code sessionManager()}
     *  accessor) may run on the JSON-RPC
     *  dispatcher thread. */
    private volatile org.aethercode.sdk.SessionManager sessionManager;
    private final Compactor compactor;
    private final CostTracker costTracker;
    // R283: provider registry + current (provider,
    // model) id pair. Volatile because the daemon's
    // switchProvider RPC mutates them off the query
    // thread; the QueryEngine's pre-flight gate reads
    // them every turn. The fields are null-safe — when
    // unset (legacy boot path with --context-window
    // and no registry), the engine falls back to the
    // --context-window flag value.
    private volatile org.aethercode.core.providers.ProviderRegistry providerRegistry;
    private volatile String currentProviderName;
    private volatile String currentModelId;
    // R285: the variant name the engine is currently
    // driving. Mirrors the R283 (provider, model) pair
    // — the renderer's "Quality" dropdown and the
    // /model y:y picker syntax both update this so the
    // next chat-completion call uses the right
    // temperature / maxTokens / reasoning-budget knobs.
    // Null means "use the bundled default" (the same
    // fallback the variantByName lookup uses when no
    // match is found).
    private volatile String currentVariant;
    // R284: pre-compaction snapshot store. When set, every
    // successful runPreFlightCompact persists the pre-compact
    // transcript as a JSON file under <store.dir>/ so the
    // user can later "View original context" in the
    // MessageList. The engine keeps the snapshot in sync
    // with the active session: loadSession / createSession
    // push the new sessionId to QueryEngine via
    // setSnapshotStore so the next compact attributes
    // its snapshot to the correct session.
    private volatile org.aethercode.core.compact.SnapshotStore snapshotStore;
    /** R419q (B6): the compaction fidelity probe — the SECOND-LEVEL
     *  gauge. Null (the default) means no compaction is measured.
     *  When set, each successful compaction is scored by asking a
     *  frozen reconstructor to restore hidden turns of the original
     *  history FROM THE SUMMARY ALONE. */
    private volatile org.aethercode.core.compact.CompactionFidelityProbe fidelityProbe;
    /** per-session tool-call + state
     *  counters. Reset on {@link #loadSession}
     *  (so a new session in the same engine
     *  gets a clean slate). The {@code summary}
     *  RPC returns this snapshot regardless
     *  of pass/fail. */
    private final SessionStats sessionStats = new SessionStats();
    /** when the TUI last successfully pinged the engine.
     *  Updated by {@link #recordPing()} on every health probe.
     *  Volatile because the TUI ping RPC handler runs on the
     *  JSON-RPC worker thread while the TUI may also read it
     *  via {@link #lastPingAtMs()}. 0 = never pinged (fresh
     *  engine / just started). */
    private volatile long lastPingAtMs = 0;
    /** per-process metrics collector. Owned by the engine; never
     *  reset during the engine's lifetime. */
    private final org.aethercode.core.metrics.MetricsCollector metrics;
    /** lightweight span recorder (root-only first pass). Owned
     *  by the engine; never reset during the engine's lifetime. */
    private final org.aethercode.core.trace.TraceRecorder traces;
    /** per-query memory recall. Used to pick the memory files
     *  that should be injected into the system prompt for the current
     *  turn. Set via {@code Builder.memoryRecall(...)}; falls back to
     *  a default instance using the same chat client if not provided. */
    private final org.aethercode.memory.MemoryRecall memoryRecall;
    /** layered memory lifecycle orchestrator. Threads
     *  every memory read/write through {@link org.aethercode.memory.MemoryLifecycle}
     *  so the experience store, audit log, and forgetting policy are
     *  continuously updated (not just statically configured). Set via
     *  {@code Builder.memoryLifecycle(...)}; falls back to a disabled
     *  no-op when not provided (so existing test/CLI paths still work).
     * relaxed from {@code final} to {@code volatile} so the
     *  daemon can install a real one after the engine is built
     *  (the daemon builds the engine before the memory store is
     *  ready, so it must swap the lifecycle in later). */
    private volatile org.aethercode.memory.MemoryLifecycle memoryLifecycle;
    /** R419o (B5): the retrieval bandit — it picks the retrieval
     *  strategy for each recall episode and learns from the outcome.
     *  {@code null} ⇒ no bandit (the unified ranking is always used),
     *  which is what the tests and the opt-out path want. */
    private volatile org.aethercode.memory.RetrievalPolicyBandit retrievalBandit =
            new org.aethercode.memory.RetrievalPolicyBandit();
    /** optional multi-session store. When wired, every
     *  {@code appState.appendMessage} is mirrored to a per-session
     *  JSONL file under the store's directory, and the engine
     *  supports {@link #loadSession}, {@link #createSession},
     *  {@link #deleteSession}, {@link #listSessions}. The CLI has
     *  used this since prior round; the daemon (R105's localStorage
     *  fallback) starts using it in R106. May be {@code null} for
     *  unit tests that don't need persistence.
     *
     *  <p>R148: relaxed from {@code final} to {@code volatile}
     *  so {@link #setSessionStore} can install the store
     *  post-construction (the daemon pattern: the CLI
     *  builds the engine, the daemon wires the store).
     *  Volatile because the setter is called from the
     *  setup thread, but readers (the
     *  {@link #sessionStore()} accessor + the
     *  {@code createSession} / {@code loadSession} / etc.
     *  RPCs) may run on the JSON-RPC dispatcher thread.
     *  The setter is idempotent: a second call is a
     *  no-op so a misbehaving caller can't accidentally
     *  swap stores out from under a running session. */
    private volatile org.aethercode.core.transcript.SessionStore sessionStore;
    /** skill registry. Reads {@code ~/.aethercode/skills/<n>/SKILL.md}
     *  (R210 — previously {@code ~/.minimax/skills/}; the rename
     *  aligns the user-tier name with the project-tier
     *  {@code <cwd>/.aethercode/skills/} and with the existing
     *  {@code ~/.aethercode/mcp.json} location) and
     *  {@code <cwd>/.aethercode/skills/<n>/SKILL.md}; surfaces a
     *  list / body to the daemon's RPCs and a system-prompt
     *  preamble to {@link #queryInChildSession}. May be {@code null}
     *  for unit tests that don't need skill discovery. */
    private final org.aethercode.core.skill.SkillRegistry skillRegistry;
    /** prior round: unified file-watcher for skills / MCP / agents.
     *  Optional — unit tests and the stdio daemon skip it. */
    private org.aethercode.core.registry.RegistryReloadService registryReloadService;
    /** stateful MCP manager. Owns the live client handles
     *  for every {@code mcpServers} entry so a {@code mcp.json}
     *  edit can close old processes / sockets and start new
     *  ones without bouncing the daemon. Set by
     *  {@code Main.buildEngineForSession} on startup; called
     *  by the file watcher on every change. */
    private org.aethercode.mcp.McpManager mcpManager;
    /** agent registry. Reads {@code ~/.minimax/agents/<n>/agent.md};
     *  the workflow executor's {@code kind: agent} step uses this
     *  to look up the named agent's body and inject it as the
     *  child session's system-prompt context. May be {@code null}
     *  for unit tests. */
    private final org.aethercode.core.agent.AgentRegistry agentRegistry;
    /** concurrency controller. Bounds the engine's
     *  in-flight queries, tool subprocesses, and workflow
     *  parallel branches, and monitors JVM memory to apply
     *  backpressure when the host is under stress. May be
     *  {@code null} for unit tests. */
    private final org.aethercode.core.concurrency.ConcurrencyController concurrencyController;
    /** the JSONL transcript currently being written to. Replaced
     *  by {@link #loadSession} and {@link #createSession}. The field
     *  is mutable because switching sessions needs to point to a
     *  different file; reads on the engine's turn loop are
     *  single-threaded (the QueryEngine is serial), so the volatile
     *  + synchronized listener gives us a consistent write
     *  ordering. */
    private volatile org.aethercode.core.transcript.Transcript currentTranscript;
    /** optional fan-out for every transcript mutation.
     *  When non-null, the engine broadcasts two notification
     *  payloads via this consumer:
     *  <ul>
     *    <li>{@code {action:"append", sessionId, message}} on
     *        every {@code appendMessage} call (one per user
     *        input, one per assistant turn, one per tool
     *        result, plus occasional system notes)</li>
     *    <li>{@code {action:"sync", sessionId, messages[]}}
     *        after {@link #loadSession} replaces the
     *        in-memory transcript (the renderer's
     *        {@code transcript_event} subscriber uses this
     *        to reset its {@code messages} array when the
     *        user switches sessions)</li>
     *  </ul>
     *  Wired by {@code DaemonRunner.runHttp} to the
     *  {@code HttpJsonRpcServer.broadcast} entry point so a
     *  Tauri / CLI / TUI client can follow the session
     *  transcript in real time without polling. {@code null}
     *  in unit-test mode and in stdio daemon mode (where
     *  the parent process owns the transcript via
     *  {@code getState} polling). */
    private volatile java.util.function.Consumer<java.util.Map<String, Object>> transcriptPush;
    /** optional fan-out for task lifecycle
     *  changes. When non-null, the engine broadcasts a
     *  notification payload via this consumer on every
     *  {@link org.aethercode.tasks.TaskRegistry} change
     *  (create + status transition). The shape is
     *  {@code {action:"create"|"update", task}} where
     *  {@code task} is the full
     *  {@link org.aethercode.tasks.Task#toMap()}
     *  serialisation. Wired by
     *  {@code DaemonRunner.runHttp} to
     *  {@code HttpJsonRpcServer::broadcast} so a Tauri /
     *  TUI client can keep a Kanban board in sync with
     *  the engine's view of the task graph without
     *  polling. {@code null} in unit-test mode and in
     *  stdio daemon mode (where the parent process owns
     *  the transcript via {@code getState} polling). */
    private volatile java.util.function.Consumer<java.util.Map<String, Object>> taskPush;
    /** live-reload watcher for the rules
     *  directories. Created in the constructor and
     *  left running for the lifetime of the engine
     *  (the daemon thread is a daemon, so it does not
     *  keep the JVM alive). When a file under the
     *  rules directories changes, the watcher fires
     *  the listener registered below, which
     *  re-renders the system prompt and pushes it
     *  into {@code QueryEngine}. The watcher is
     *  package-private so tests can introspect /
     *  close it without going through reflection. */
    private org.aethercode.prompts.RulesWatcher rulesWatcher;
    // live-reload the project config (matrix + workflow
    // mode) when the user edits .aethercode/config.json. Mirrors
    // rulesWatcher for the rules directory.
    private org.aethercode.config.ConfigWatcher configWatcher;
    // remembered skip-consumed listener so a swapPolicy
    // (config reload) re-applies it to the new policy.
    private volatile java.util.function.IntConsumer skipConsumedListener = null;
    // remembered skip-low listener so a swapPolicy
    // (config reload) re-applies it. Receives (sessionId,
    // newRemaining) when the counter crosses DOWN through
    // the waterline. The protocol layer wires this to the
    // NOTIFY_SKIP_LOW JSON-RPC notification.
    private volatile java.util.function.BiConsumer<String, Integer> skipLowListener = null;
    // last-skip-low snapshot. Surfaced via
    // {@link #lastSkipLow} and through {@code getState}
    // so a client that just connected can show "skip
    // running low" even if it missed the live
    // notification. All three are atomic for thread
    // safety; reads may be stale by a few microseconds
    // which is fine for UI signals.
    private final java.util.concurrent.atomic.AtomicReference<String> lastSkipLowSessionId =
            new java.util.concurrent.atomic.AtomicReference<>();
    private final java.util.concurrent.atomic.AtomicInteger lastSkipLowRemaining =
            new java.util.concurrent.atomic.AtomicInteger(-1);
    private final java.util.concurrent.atomic.AtomicLong lastSkipLowAtMs =
            new java.util.concurrent.atomic.AtomicLong(0);

    private AetherCodeEngine(Builder b) {
        // prefer the `aethercode.cwd` system property when the caller
        // didn't pass an explicit `cwd` to the builder. The TUI launches
        // the daemon with `-Daethercode.cwd=<user's --cwd>`; the daemon's
        // Main then forwards `Path.of("").toAbsolutePath()` (the JVM cwd
        // = the directory the user ran `java -jar` from, NOT their --cwd)
        // to the engine. Without this fallback the engine would store
        // the JVM cwd and `FileWriteTool` would reject any path the model
        // generated relative to the user's intended cwd.
        String propCwd = System.getProperty("aethercode.cwd");
        boolean cwdIsDefault = b.cwd == null
                || b.cwd.toString().isEmpty()
                || b.cwd.equals(Path.of("").toAbsolutePath());
        if (cwdIsDefault && propCwd != null && !propCwd.isBlank()) {
            b.cwd(Path.of(propCwd).toAbsolutePath().normalize());
        } else {
            // Normalize so the engine's canonical cwd is comparable
            // cross-platform (e.g. Windows drive-letter casing).
            b.cwd(b.cwd.toAbsolutePath().normalize());
        }
        // publish the session's cwd to a process-level env var so tools
        // that need to validate relative paths (FileWriteTool, FileEditTool)
        // can use it as a fallback when the user passes a relative path. The
        // tool default still uses the JVM cwd, but with this var the engine
        // wins. The env var is per-process and only used by our own tools.
        //
        // STOP writing the `aethercode.cwd` SYSTEM PROPERTY here.
        // The system property is a JVM-wide singleton, so writing it
        // on every engine boot LEAKS state across sessions in a
        // multi-client setup (the user runs 2 sessions in one daemon
        // for different projects; the second session's `setCwd`
        // overwrites the first's system property, breaking any
        // out-of-band reader). The legacy code was wrong because
        // it conflated "this engine's cwd" with "this daemon's cwd"
        // — they're not the same thing in a multi-session world.
        // The session's AppState.cwd is the source of truth; tools
        // that need a fallback (FileWriteTool / FileReadTool) read it
        // from CallContext.extras per call. The env var below
        // (AETHERCODE_BASH_CWD) IS per-process but is set by
        // AppState.cwd setter, so it always reflects the active
        // session's cwd at the time of the most recent setCwd.
        // The system property is removed entirely — anyone reading
        // it should migrate to the env var or to AppState.cwd via
        // the engine reference.
        //
        // try { System.setProperty("aethercode.cwd", ...); } catch (...) {} // deleted in R185
        this.appState = new AppState(b.sessionId, b.cwd);
        // patch Spring AI's static OBJECT_MAPPER so empty
        // `finish_reason: ""` on streaming chunks deserializes to
        // null instead of throwing "Cannot deserialize value of
        // type ... from String ''". The MiniMax M3 model (and
        // other OpenAI-compatible backends) emit empty string
        // for finish_reason on every intermediate chunk; without
        // this patch the engine silently drops the model response
        // and the user sees a "white screen" / "no response"
        // symptom. Idempotent + best-effort: a no-op if the
        // Spring AI version doesn't expose OBJECT_MAPPER.
        org.aethercode.core.aicompat.SpringAiEnumCompat.patchOnce();
        // surface the context window on AppState so the TUI / CLI can
        // echo it. The actual AutoCompact wiring is R18 (the existing
        // AutoCompact class does not implement the core Compactor interface).
        if (b.contextWindow > 0) {
            this.appState.contextWindow(b.contextWindow);
        }
        // if a session store is wired, prefer the
        // persisted mode over the build-time default. The
        // builder's mode is the fall-back for the first
        // engine boot of a new session.
        org.aethercode.core.permission.PermissionMode effectiveMode = b.permissionMode;
        // AETHERCODE_DEFAULT_PERMISSION_MODE env var wins over
        // every other source (builder default, persisted mode, project
        // config). This is the opt-in for "I want the engine to
        // genuinely interrupt me before every non-read-only tool call
        // for this whole run" — the user sets it once at launch and
        // every session honours it. Recognised values are the
        // PermissionMode enum names (case-insensitive). Invalid
        // values log a warning and fall through to the normal
        // builder default.
        String envMode = System.getenv("AETHERCODE_DEFAULT_PERMISSION_MODE");
        if (envMode != null && !envMode.isBlank()) {
            String norm = envMode.trim().toUpperCase(java.util.Locale.ROOT).replace('-', '_');
            try {
                org.aethercode.core.permission.PermissionMode parsed =
                        org.aethercode.core.permission.PermissionMode.valueOf(norm);
                effectiveMode = parsed;
                java.util.logging.Logger.getLogger(AetherCodeEngine.class.getName())
                        .info(() -> "R163: AETHERCODE_DEFAULT_PERMISSION_MODE="
                                + envMode + " (parsed " + parsed + ") overrides default");
            } catch (IllegalArgumentException ex) {
                java.util.logging.Logger.getLogger(AetherCodeEngine.class.getName())
                        .warning("R163: AETHERCODE_DEFAULT_PERMISSION_MODE=" + envMode
                                + " is not a valid PermissionMode name; ignored. "
                                + "Valid: DEFAULT, ASK_BEFORE_TOOL, ACCEPT_EDITS, "
                                + "ACCEPT_TASK, BYPASS_PERMISSIONS, PLAN, AUTO_READ_ONLY");
            }
        }
        if (b.sessionStore != null) {
            org.aethercode.core.permission.PermissionMode persisted =
                    org.aethercode.config.PermissionModePersistence.loadFromDisk(
                            b.sessionStore.dir(), b.sessionId);
            if (persisted != null) {
                effectiveMode = persisted;
                java.util.logging.Logger.getLogger(AetherCodeEngine.class.getName())
                        .info(() -> "R105: restored permission mode from disk for session "
                                + b.sessionId + ": " + persisted);
            }
        }
        // AETHERCODE_DEFAULT_PERMISSION_MODE wins over the
        // suggester / .aethercode/config.json override. We do this
        // after the env-var / persisted checks so the precedence is:
        //   1. AETHERCODE_DEFAULT_PERMISSION_MODE env var (set at launch)
        //   2. Persisted mode (R105, per-session .aethercode/...)
        //   3. .aethercode/config.json::defaultPermissionMode (prior round)
        //   4. Builder's permissionMode (the legacy entry point)
        //   5. PermissionModeSuggester (CI → ACCEPT_TASK,
        //      src+tests → ACCEPT_EDITS, otherwise ASK_BEFORE_TOOL)
        //
        // The env-var / persisted branches above already short-circuit
        // by setting effectiveMode. Here we only fall through when
        // neither was set, in which case we still honour the
        // per-project defaultPermissionMode if it is present.
        if (effectiveMode == b.permissionMode) {
            // No env var and no persisted mode — let the project
            // config override the builder default. The suggester
            // still runs (and may upgrade the recommendation for CI
            // / mature projects) but the user can pin the mode with
            // a single line in .aethercode/config.json.
            try {
                org.aethercode.config.AetherCodeConfig cfg =
                        org.aethercode.config.ConfigEngine.loadFromProjectRoot(b.cwd);
                if (cfg != null && cfg.defaultPermissionMode != null
                        && !cfg.defaultPermissionMode.isBlank()) {
                    String norm = cfg.defaultPermissionMode.trim().toUpperCase(
                            java.util.Locale.ROOT).replace('-', '_');
                    try {
                        org.aethercode.core.permission.PermissionMode parsed =
                                org.aethercode.core.permission.PermissionMode.valueOf(norm);
                        effectiveMode = parsed;
                        java.util.logging.Logger.getLogger(AetherCodeEngine.class.getName())
                                .info(() -> "R163: .aethercode/config.json::defaultPermissionMode="
                                        + cfg.defaultPermissionMode + " (parsed " + parsed + ")");
                    } catch (IllegalArgumentException ex) {
                        java.util.logging.Logger.getLogger(AetherCodeEngine.class.getName())
                                .warning("R163: .aethercode/config.json::defaultPermissionMode="
                                        + cfg.defaultPermissionMode + " is not a valid PermissionMode "
                                        + "name; ignored. Valid: DEFAULT, ASK_BEFORE_TOOL, ACCEPT_EDITS, "
                                        + "ACCEPT_TASK, BYPASS_PERMISSIONS, PLAN, AUTO_READ_ONLY");
                    }
                }
            } catch (Exception ex) {
                // A missing / unparseable config is fine — the
                // suggester and builder default still apply.
                java.util.logging.Logger.getLogger(AetherCodeEngine.class.getName())
                        .fine("R163: could not load .aethercode/config.json: " + ex.getMessage());
            }
        }
        this.appState.permissionMode(effectiveMode);
        this.appState.mainLoopModel(b.model);
        // R286: AETHERCODE_SUBAGENT_VARIANT env override
        // for the per-agent quality preset. The explicit
        // Builder.subagentVariant(String) wins when the
        // caller passed one; otherwise the env var seeds
        // the engine default. Empty / null / unparseable
        // values log a warning and fall through to
        // Variant.DEFAULT so a typo doesn't break the
        // daemon. The executor's
        // {@code AgentRegistry.resolveVariant(...)} helper
        // consults this field at child-session time.
        String envVariant = System.getenv("AETHERCODE_SUBAGENT_VARIANT");
        String rawVariant = (b.subagentVariant != null && !b.subagentVariant.isBlank())
                ? b.subagentVariant
                : envVariant;
        String resolvedVariant = resolveVariantName(rawVariant);
        if (rawVariant != null && !rawVariant.isBlank() && resolvedVariant == null) {
            LOG.warn("subagent variant '{}' did not match any bundled preset; falling back to default", rawVariant);
        }
        if (resolvedVariant != null) {
            LOG.info("subagent variant set from {}: {}",
                    b.subagentVariant != null ? "builder" : "env",
                    resolvedVariant);
        }
        this.currentVariant = resolvedVariant;
        this.appState.toolPool().addAll(b.tools);
        if (b.transcript != null) {
            for (Message m : b.transcript.messages()) appState.appendMessage(m);
        }
        // wire the optional SessionStore. When present, the
        // current session's transcript is loaded from the store
        // (the builder's `transcript` is treated as a hint — if
        // the store has a different file, the store wins), and a
        // listener is installed that mirrors every appendMessage
        // to the store. The listener is attached AFTER the initial
        // transcript load so we don't re-write the same messages.
        this.sessionStore = b.sessionStore;
        if (this.sessionStore != null) {
            attachSessionStore();
            // R403: bind the checkpoint store to THIS session's
            // directory and load whatever it already holds. Without
            // this, a daemon restart would start with an empty
            // checkpoint history even though the files are on disk.
            bindCheckpointDisk(appState.sessionId());
        }
        // R284: stash the pre-compaction snapshot store
        // BEFORE QueryEngine is constructed below — we
        // forward it to QueryEngine right after construction
        // so the very first compact writes a snapshot. The
        // store is sourced from the builder (the daemon wires
        // a real one); tests can leave it null.
        this.snapshotStore = b.snapshotStore;
        // R419q (B6): the fidelity probe rides along with the
        // snapshot store — both are about "what the compression
        // threw away", and both are opt-in.
        this.fidelityProbe = b.fidelityProbe;
        // build the SkillRegistry. The user-tier dir is
        // resolved from {@code MAVIS_HOME} / {@code MINIMAX_HOME} /
        // {@code ~/.minimax}; the project-tier dir is
        // {@code <cwd>/.aethercode/skills}. Both lists are passed
        // verbatim — the registry tolerates missing dirs. A
        // {@code null} builder value disables skill discovery
        // (unit-test mode).
        if (b.skillRegistry != null) {
            this.skillRegistry = b.skillRegistry;
        } else if (b.skillDirs != null) {
            // lazy body load. The CLI / daemon build
            // with lazy=true so the always-on footprint of
            // 50+ skills is just their metadata. The body
            // is parsed on demand by getBody(name). Unit
            // tests can opt out via the 4-arg constructor.
            this.skillRegistry = new org.aethercode.core.skill.SkillRegistry(
                    b.skillProjectDirs == null ? List.of() : b.skillProjectDirs,
                    b.skillDirs,
                    b.skillReloadInterval,
                    /* lazy */ true);
        } else {
            this.skillRegistry = null;
        }
        // build the AgentRegistry from the same Mavis
        // directory tree. {@code null} disables agent discovery.
        if (b.agentRegistry != null) {
            this.agentRegistry = b.agentRegistry;
        } else if (b.agentsDir != null) {
            this.agentRegistry = new org.aethercode.core.agent.AgentRegistry(
                    b.agentsDir, b.agentReloadInterval);
        } else {
            this.agentRegistry = null;
        }
        // build the ConcurrencyController. The builder
        // may supply a pre-built instance (tests) or a profile
        // name. When neither is given, the controller defaults
        // to {@code NORMAL} (1 query, 4 tools, 2 branches). The
        // controller is intentionally NOT null when the engine
        // is daemon-mode — the desktop relies on it for the
        // StatusBar's memory badge and throttle pill.
        if (b.concurrencyController != null) {
            this.concurrencyController = b.concurrencyController;
        } else {
            org.aethercode.core.concurrency.ConcurrencyController c =
                    new org.aethercode.core.concurrency.ConcurrencyController(
                            b.concurrencyThrottlePct, b.concurrencyBackpressurePct, b.concurrencyMonitorMs);
            if (b.concurrencyProfileName != null) {
                try { c.setProfileByName(b.concurrencyProfileName); }
                catch (IllegalArgumentException ignored) {
                    LOG.warn("unknown concurrency profile '{}', using default NORMAL", b.concurrencyProfileName);
                }
            }
            this.concurrencyController = c;
        }
        // single chat client. spring-ai handles the wire protocol + tool
        // calling; we expose the model via our ChatClient interface.
        // when the builder carries a provider spec (the new
        // multi-provider path), build the client from that. The
        // legacy path (no spec) uses the explicit apiKey / baseUrl
        // on the builder — preserved so the CLI's --api-key and
        // --base-url flags still work.
        if (b.provider != null) {
            // Resolve the spec's apiKey from the env
            // var the spec declares (apiKeyEnv). The
            // legacy --api-key flag overrides when
            // both are set (so a quick CLI override
            // beats the providers.yaml).
            org.aethercode.core.providers.ProviderSpec spec = b.provider;
            if (b.apiKey == null || b.apiKey.isBlank()) {
                String envKey = spec.apiKey();
                if (envKey == null || envKey.isBlank()) {
                    throw new IllegalStateException(
                            "provider " + spec.name() + " requires env var "
                                    + spec.apiKeyEnv() + " (unset). "
                                    + "Set the env var or pass --api-key.");
                }
            }
            String modelId = b.model != null && !b.model.isBlank()
                    ? b.model : spec.defaultModel();
            this.chatClient = SpringAiChatClient.forProvider(
                    spec, modelId);
            LOG.info("chat client wired: provider={} model={}", spec.name(), modelId);
        } else {
            ChatClient.Options opts = b.options;
            if (b.apiKey != null) opts = opts.withApiKey(b.apiKey);
            this.chatClient = new SpringAiChatClient(b.model, opts);
        }
        // hand the AppState to the chat client so tools it dispatches
        // (via spring-ai's internal loop) can publish session state through
        // the CallContext — most importantly, TodoWriteTool can update the
        // in-session todo list which the TUI / CLI / hooks subscribe to.
        if (this.chatClient instanceof org.aethercode.engine.springai.SpringAiChatClient sac) {
            sac.appState(this.appState);
            // also pass the engine itself (we implement
            // SubagentEngine) so the spring-ai path can spawn
            // multi-step subagents.
            sac.subagentEngine(this);
            // ★ R483: the spring-ai adapter is the SECOND tool-execution
            // path (today the proxy switch keeps it out of the live path,
            // and the engine's executor owns the execution). Hand it the
            // LIVE policy -- a supplier reads the engine's current policy
            // at call time, so a permission-mode change is observed
            // WITHOUT a third push site (the engine already pushes to the
            // executor at two of them).
            sac.policySupplier(() -> this.policy);
        }
        this.costTracker = b.costTracker == null ? new CostTracker() : b.costTracker;
        // every engine has its own metrics collector. We never
        // share counters across engines (per-process isolation).
        this.metrics = new org.aethercode.core.metrics.MetricsCollector();
        // every engine has its own trace recorder. Spans are
        // bounded; old entries fall off the deque when the cap is hit.
        this.traces = new org.aethercode.core.trace.TraceRecorder();
        SettingsPermissions perms = b.permissions == null ? SettingsPermissions.empty() : b.permissions;
        // merge any project- or user-scope rules persisted on
        // disk into the in-memory allow list before constructing
        // the policy. The static `b.permissions` (e.g. from
        // settings.json) wins on conflict because we append the
        // persisted rules AFTER — but in practice a user adding a
        // rule via the TUI just wants it to be effective, so this
        // order is what they expect.
        try {
            mergePersistedRules(perms);
        } catch (Exception e) {
            // Best-effort — if the file is malformed or the IO
            // fails, the engine still works without persisted rules.
            // We just log a warning so the operator can investigate.
            java.util.logging.Logger.getLogger(AetherCodeEngine.class.getName())
                    .warning("R86 failed to merge persisted rules: " + e);
        }
        // build the policy with the effective (possibly
        // restored) mode so the matrix and the policy agree.
        this.policy = b.permissionMatrix != null
                ? new org.aethercode.permission.MatrixPermissionPolicy(
                        b.permissionMatrix, perms, effectiveMode, b.prompter, b.cwd)
                : new ProjectPermissionPolicy(perms, effectiveMode, b.prompter);
        // instantiate the persistent registry. If a
        // sessionStore was wired (prior round) we use its dir as
        // the persistence root so the counter survives
        // engine restarts; otherwise the in-memory-only
        // default applies. We need to do this BEFORE the
        // applyDefault() call below so the file-backed
        // default also gets persisted.
        java.nio.file.Path persistRoot = b.sessionStore == null ? null : b.sessionStore.dir();
        this.skipConfirmationRegistry = new org.aethercode.config.SkipConfirmationRegistry(persistRoot);
        if (persistRoot != null) {
            // load any persisted counter for this
            // session. The file is <sessionsDir>/<sessionId>/
            // skip-confirmation.json. Missing / malformed ->
            // 0, no exception.
            this.skipConfirmationRegistry.loadFromDisk(b.sessionId);
        }
        // wire the shared skip-confirmation registry into the
        // policy if it is a MatrixPermissionPolicy. The RPC
        // setSkipConfirmation updates this registry; the policy
        // consults it on each permission check to short-circuit
        // ASK -> ALLOW while rounds > 0.
        if (this.policy instanceof org.aethercode.permission.MatrixPermissionPolicy mpp) {
            mpp.setSkipConfirmationRegistry(this.skipConfirmationRegistry);
            // Apply the project's default skip count from
            // .aethercode/config.json (skipConfirmation or
            // skipConfirmationRounds).
            org.aethercode.config.AetherCodeConfig cfg =
                    org.aethercode.config.ConfigEngine.loadFromProjectRoot(b.cwd);
            this.skipConfirmationRegistry.applyDefault(b.sessionId, cfg);
            // when the policy consumes a skip-round, fire the
            // skip-consumed listener. The engine wires this to a
            // JSON-RPC notification in the protocol layer. The
            // listener is set later via setSkipConsumedListener()
            // (after the engine is constructed and the protocol
            // dispatcher is wired). Default is a no-op.
            // wrap so a future setSkipConsumedListener()
            // read waterline from config BEFORE the
            // listener wiring so the policy's waterline
            // matches what the engine will use.
            org.aethercode.config.AetherCodeConfig lowCfg =
                    org.aethercode.config.ConfigEngine.loadFromProjectRoot(b.cwd);
            mpp.setLowWaterline(lowCfg.skipLowWaterline);
            // install the engine's listener wrappers on
            // the policy in one place. The wrappers (a) update
            // engine-level state and (b) forward to whatever
            // user-installed listener is in the corresponding
            // engine field. swapPolicy() also calls this so
            // every listener survives a config reload.
            installPolicyListeners(mpp);
        }
        this.systemPrompt = b.systemPrompt != null ? b.systemPrompt : defaultSystemPrompt(b);
        this.hookRegistry = b.hookRegistry == null ? new HookRegistry() : b.hookRegistry;
        this.phaseTracker = b.phaseTracker;
        this.sessionManager = b.sessionManager;
        // compute the permission-mode suggestion at
        // construction. The suggester reads the project
        // root, so this is fast (just stat a handful of
        // paths). A failure here logs a warning and
        // leaves the suggestion as null — we don't fail
        // construction over a missing project root.
        recomputePermissionModeSuggestion(b.cwd);
        // when a phase tracker is supplied, register
        // the PhaseBudgetHook into the registry. The hook
        // is a no-op when no tool calls have been recorded
        // (the per-phase counters are all 0, well under
        // the default cap).
        if (this.phaseTracker != null) {
            registerBuiltinHookIfAbsent(this.hookRegistry,
                    new org.aethercode.hooks.builtin.PhaseBudgetHook(this.phaseTracker));
        }
        // if the caller set a contextWindow and didn't supply a custom
        // compactor, build the DEFAULT compaction chain so the engine's
        // core Compactor interface is satisfied. R504: that chain is
        // StructuredCompactor8 (or StructuredCompactor when
        // AETHERCODE_COMPACTOR=v7) wrapped in a SlidingWindowCompactor.
        // The comment used to name the AutoCompact / AutoCompactAdapter
        // pair instead -- neither has a production construction site,
        // so a reader following it would configure a path that does not
        // run. We resolve the compactor into a local first because
        // `compactor` is a final field and the compiler rejects the
        // two-step assignment pattern (this.compactor = b.compactor;
        // if (null) this.compactor = ...).
        Compactor resolvedCompactor = b.compactor;
        // R720-A3: the pre-R720 condition skipped building
        // a default compactor when the caller didn't pass
        // a non-zero contextWindow. The boot path (CLI
        // Main.java) only sets contextWindow from
        // --context-window (default 0 = "use the default
        // 200K window"), so the typical daemon-launched
        // engine has contextWindow=0 and therefore no
        // compactor at all. The chain that followed: empty
        // compactor → runPreFlightCompact returns at the
        // {@code if (compactor == null) return;} guard →
        // QueryEngine.runPreFlightCompact never invokes
        // AutoCompact.shouldCompact → l5Compacts stays at 0
        // across every run. Fix: drop the
        // {@code b.contextWindow > 0} half of the original
        // guard so the default-build block runs whenever
        // the caller didn't pass an explicit compactor.
        // The {@code ctx} variable below falls back to 200K
        // (= CompactConfig.DEFAULT_EFFECTIVE_CAP_TOKENS) when
        // the boot path left contextWindow=0, matching
        // resolveCompactConfig's same fallback so the
        // engine's effective cap agrees with the pre-flight
        // gate's effective cap.
        if (resolvedCompactor == null) {
            java.util.logging.Logger.getLogger(AetherCodeEngine.class.getName())
                    .info("R720-A3: no caller-supplied compactor and "
                            + "contextWindow=" + b.contextWindow
                            + " — building default StructuredCompactor8+SlidingWindow");
            int ctx = b.contextWindow > 0
                    ? b.contextWindow
                    : org.aethercode.core.compact.CompactConfig.DEFAULT_EFFECTIVE_CAP_TOKENS;
            // R718-G: lower buffer / maxIn. The user picked
            // 200K as the attention sweet spot ("最优的推理
            // 肯定不是 100w 的上下文, 而是 50w 左右的样子").
            // Pushing the window to the provider-declared
            // 1M cap dilutes attention — see R718-G below.
            // Old formula was 6.25% of window for buffer
            // and 90% of window for maxIn; new formula
            // honours the user's "more frequent compression"
            // directive by halving the cap and tightening the
            // buffer. Caller can override via env vars.
            int buffer = Math.max(32_000, Math.min(64_000, ctx / 8));
            int maxIn = Math.max(120_000, Math.min(900_000, ctx * 4 / 5));
            // default compactor is now the StructuredCompactor
            // (7-section LLM-driven summary) wrapped in a
            // SlidingWindowCompactor. The 7 sections — Goal /
            // R136.5: prefer the 8-section StructuredCompactor8
            // (Claude 7 + OpenCode 1: Active Constraints). For
            // million-token models the extra section preserves
            // detector mode / auto-approve state / denylist
            // across compaction boundaries. Falls back to the
            // 7-section StructuredCompactor if the caller
            // explicitly sets AETHERCODE_COMPACTOR=v7.
            String compactorVersion = System.getenv("AETHERCODE_COMPACTOR");
            boolean useV8 = !"v7".equalsIgnoreCase(compactorVersion);
            org.aethercode.core.compact.Compactor primary;
            if (useV8) {
                primary = new org.aethercode.compact.StructuredCompactor8(
                        this.chatClient, null,
                        ctx, buffer, maxIn,
                        postCompactContextSupplier());
            } else {
                primary = new org.aethercode.compact.StructuredCompactor(
                        this.chatClient, ctx, buffer, maxIn);
            }
            // Keep the SlidingWindowCompactor chain for tail
            // preservation (recent turns verbatim, head
            // summarised).
            org.aethercode.compact.SlidingWindowCompactor sw =
                    new org.aethercode.compact.SlidingWindowCompactor(
                            primary,
                            ctx, buffer);
            // R419m: the chain's trigger band is the compact
            // config's number - not a second one of its own.
            // Before this round the chain fired at
            // ctx - buffer (168K on a 200K window) while the
            // pre-flight gate fired at 40% (80K), so the
            // effective trigger was the larger of the two and
            // the declared band never applied.
            sw.useTriggerTokens(
                    org.aethercode.core.compact.CompactConfig.triggerFor(ctx));
            // R718-H: wire metrics into the primary compactor
            // when it's a StructuredCompactor8 (the v7 one
            // doesn't have a withMetricsCollector hook).
            if (primary instanceof org.aethercode.compact.StructuredCompactor8 sc8) {
                sc8.withMetricsCollector(this.metrics);
            }
            resolvedCompactor = sw;
        }
        if (resolvedCompactor == null) {
            // belt-and-braces: in case the outer if branch
            // didn't engage (b.contextWindow > 0 but caller
            // passed an explicit compactor that turned out
            // null on the way in), still leave it null —
            // the caller's contract is honoured and L5
            // simply stays dormant. The R720-A3 log line
            // above is the diagnostic.
            java.util.logging.Logger.getLogger(AetherCodeEngine.class.getName())
                    .warning("R720-A3: compactor is null after default-build "
                            + "attempt — L5 will stay dormant");
        }
        this.compactor = resolvedCompactor;
        // build the MemoryRecall. Use the caller's instance if
        // they passed one; otherwise default to a no-side-client instance
        // (lexical-only recall — the side-query LLM pass is skipped).
        this.memoryRecall = b.memoryRecall != null
                ? b.memoryRecall
                : new org.aethercode.memory.MemoryRecall(this.chatClient);
        // build the MemoryLifecycle. Default to a disabled
        // no-op so existing test/CLI paths that don't pass a
        // lifecycle still work. The daemon wires the real one
        // either via {@code builder.memoryLifecycle(...)} or via
        // the post-construction setter {@link #setMemoryLifecycle}.
        this.memoryLifecycle = b.memoryLifecycle != null
                ? b.memoryLifecycle
                : new org.aethercode.memory.MemoryLifecycle(
                        "default", "default", null, null, null,
                        new org.aethercode.memory.MemoryLifecycle.Config(
                                false, 60000L, 100, 2000, 1500, 1, false, false));
        // the executor is now a field (was previously a local
        // in the constructor) so setPermissionMode and swapPolicy
        // can push the freshly-built policy down to the
        // executor. Previously, the executor captured the
        // original policy at construction time and never
        // saw later swaps, so picking BYPASS_PERMISSIONS in the
        // dropdown updated the engine's appState but
        // the streaming path kept consulting the
        // pre-swap policy. The fix is to route every
        // policy swap through this.streamingToolExecutor.
        this.streamingToolExecutor =
                new org.aethercode.core.engine.StreamingToolExecutor(policy, 8);
        // R419c: the session-transcript resolver needs the executor to
        // exist. The constructor calls attachSessionStore() long before
        // this point, so the resolver is installed here as well — R419
        // had that line inside attachSessionStore(), which made every
        // engine built with a session store throw a NullPointerException
        // during construction. The setter is idempotent.
        installTranscriptResolver();
        // pass the chat client into the executor so tools like
        // AgentTool can spawn subagents from inside the engine path.
        // R419j (A10): the WRAPPED client — the executor's client is
        // what a subagent call goes through, so the model-side hook
        // kinds have to be on it too.
        this.streamingToolExecutor.withChatClient(hookedClient());
        // pass the engine itself (it implements SubagentEngine)
        // so multi-step AgentTool can re-enter the full engine loop.
        this.streamingToolExecutor.withSubagentEngine(this);
        // R362: pass the agent registry so spawn_agent(agent_name=...)
        // can look up custom agents under ~/.aethercode/agents/.
        // Null when the builder didn't supply an agents dir — the tool
        // falls back to SubagentRole builtin in that case.
        if (this.agentRegistry != null) {
            this.streamingToolExecutor.withAgentRegistry(this.agentRegistry);
        }
        // install a working-memory supplier so the wm_* tools
        // can find the current per-query buffer. The supplier is
        // looked up on every call (the buffer changes per query).
        // We capture `this` (the engine) so the supplier reads the
        // current lifecycle at call time — the lifecycle may be
        // installed post-construction via setMemoryLifecycle (the
        // daemon path). When the lifecycle is null or the buffer
        // is empty, the supplier returns Optional.empty() and the
        // wm_* tools gracefully report "no buffer active".
        this.streamingToolExecutor.withWorkingMemorySupplier(() -> {
            org.aethercode.memory.MemoryLifecycle lc = this.memoryLifecycle;
            if (lc == null) return java.util.Optional.empty();
            return lc.currentBuffer().map(buf -> (Object) buf);
        });
        // ★ R407: THE WRITE TOOLS REPORT WHAT THEY ARE ABOUT TO TOUCH ★
        // the checkpoint store has to know what a file looked like BEFORE
        // the session's first write to it — otherwise the point before
        // that turn cannot undo the turn, and a rewind reports success
        // while changing nothing.
        this.streamingToolExecutor.withFileTouchRecorder(this.fileTouchRecorder);
        // ★ R415: THE SHELL CHANNEL GETS ITS OWN WITNESS ★ the write
        // tools report through the recorder; the shell names no path, so
        // it reports through a diff of the tree.
        this.streamingToolExecutor.withShellWriteDetector(this.shellWriteDetector);
        // R718-B + R718-H: install the executor-level L3 dedup
        // cache + the metrics collector so L1 / L3 telemetry
        // bumps the snapshot the UI reads via getMetrics.
        // Cache is session-scoped (each engine instance has
        // one); TTL defaults to 10 minutes so a session
        // replaying the same file_read 30 min later actually
        // re-runs the tool. Cache size cap = 256 entries
        // (each entry is at most ~50K chars post-L1-offload,
        // so worst-case ~12 MB resident; well-bounded).
        this.streamingToolExecutor.withToolResultCache(
                new org.aethercode.core.tool.ToolResultCache(256, 10 * 60_000L));
        this.streamingToolExecutor.withMetricsCollector(this.metrics);
        // R718-H: forward metrics into the compactor too so
        // L5 compact-count fires the moment the engine path
        // calls compactor.compact(messages).
        if (this.compactor instanceof org.aethercode.compact.StructuredCompactor8 sc8) {
            sc8.withMetricsCollector(this.metrics);
        }
        // register the built-in safety hooks on the
        // registry we just stored. We use a class-keyed
        // dedup so the same hook isn't added twice if the
        // builder already registered a built-in (e.g. the
        // user added their own WriteExistingFileGuardHook).
        registerBuiltinHookIfAbsent(this.hookRegistry, new org.aethercode.hooks.builtin.WriteExistingFileGuardHook(
                b.cwd == null ? null : b.cwd.toAbsolutePath().normalize()));
        registerBuiltinHookIfAbsent(this.hookRegistry, new org.aethercode.hooks.builtin.EditErrorRecoveryHook());
        // Always wire the registry into the executor —
        // Previously, the code only wired it when the user
        // passed a registry, so the engine-created
        // registry never fired any hooks. R89 fixes this.
        this.streamingToolExecutor.withPreHook(Hooks.asPreBridge(this.hookRegistry));
        this.streamingToolExecutor.withPostHook(Hooks.asPostBridge(this.hookRegistry));
        // R419j (A10): SESSION_IDLE IS NOW ACTUALLY FIRED ★ the
        // engine HAS a session-idle event — AppState.fireSessionIdle
        // — but it never reached the hook registry, so a hook of
        // that kind received nothing at all.
        // The listener is installed here so the registry is the one
        // place a session-idle hook is dispatched from.
        //
        // ★ R502 (H2): TWO THINGS THIS COMMENT USED TO GET WRONG ★
        // ① the settings.json path: the hooks block of settings.json
        // registers four kinds only (PreToolUse / PostToolUse /
        // UserPromptSubmit / Stop) — SESSION_IDLE is NOT one of them,
        // so a session-idle hook has to be registered programmatically.
        // The earlier wording here ("a hook of that kind registered in
        // settings.json") named a path that does not exist.
        // ② the verdict: the listener shape is Consumer<SessionIdleEvent>,
        // so a Block verdict cannot travel back — and it must not: the
        // session is already idle, there is no action left to refuse.
        // The drop is the design, not an oversight; the table in
        // HookRegistry.canRefuse says the same thing.
        try {
            appState.onSessionIdle(ev -> fireHook(Hook.Kind.SESSION_IDLE,
                    Hook.HookContext.forSessionIdle(sessionId(), ev.stopReason(), ev.todoList())));
        } catch (RuntimeException idleHookEx) {
            LOG.warn("session-idle hook listener not installed: {}", idleHookEx.getMessage());
        }
        // wire the per-phase tool-call observer so
        // the budget actually fires. We install a
        // tracker-backed observer only when the engine
        // has a phase tracker; otherwise we install a
        // no-op so the executor's call site stays
        // branch-free. The observer delegates to
        // PhaseTracker.recordToolCall which atomically
        // bumps the current phase's counters and
        // (prior round) isOverBudget() picks up the change
        // for the next PRE_TOOL_USE gate.
        this.streamingToolExecutor.withToolCallObserver(this::onToolCallObserved);
        this.queryEngine = new QueryEngine(
                appState, hookedClient(), policy, systemPrompt.render(),
                null, this.metrics, this.costTracker, this.streamingToolExecutor, compactor, null);
        // R409: the prompt is rendered PER TURN, from this turn's tool pool
        // and the session's CURRENT cwd.
        //
        // Before R409 the prompt was rendered ONCE, here, from the FULL
        // tool pool and the construction-time cwd — and then frozen for
        // every turn that ever followed. R408 measured what that costs:
        //
        //   - the prompt advertised tools the API had not offered (the API
        //     carries the pool PRUNED to the turn's profile), so the model
        //     called them and got "unknown tool" — 48 calls to a shell that
        //     was not in the pool;
        //   - the prompt's working directory was the one the engine was
        //     BUILT with, so a later switchProject left the prompt and the
        //     session pointing at different directories.
        //
        // The renderer is installed on the QueryEngine, not called here:
        // the tool pool is decided per TURN (the profile's prune), so the
        // rendering has to happen where the turn is known.
        this.queryEngine.setTurnPromptRenderer(this::renderTurnPrompt);
        // R284: forward the snapshot store to QueryEngine
        // now that the engine exists. The session id is
        // already set on AppState at this point.
        if (this.snapshotStore != null) {
            this.queryEngine.setSnapshotStore(
                    this.snapshotStore, this.appState.sessionId());
        }
        // R419q (B6): forward the fidelity probe too — null is a
        // valid value (it means "no measurement").
        this.queryEngine.setFidelityProbe(this.fidelityProbe);
        // install the onUserPrompt hook so "no confirmation needed
        // for next N rounds" patterns in the prompt are auto-detected.
        // The hook reads the prompt, calls SkipConfirmationDetector,
        // and arms the skip registry for the active session.
        this.queryEngine.setOnUserPrompt(userInput -> {
            // count every user prompt, including ones that
            // don't arm a skip. The stat shows adoption
            // (consumed / promptsTotal), not raw usage.
            skipStatsPrompts.incrementAndGet();
            int rounds = org.aethercode.config.SkipConfirmationDetector.detect(userInput);
            if (rounds > 0) {
                skipConfirmationRegistry.set(appState.sessionId(), rounds);
                skipStatsArmed.incrementAndGet();
                java.util.logging.Logger.getLogger(AetherCodeEngine.class.getName())
                        .info(() -> "R98: auto-armed skip-confirmation for "
                                + rounds + " rounds on session " + appState.sessionId());
            }
        });
        // R388n: install the TURN BOUNDARY hook — the code checkpoint
        // producer.
        //
        // ★ This is where a checkpoint MUST be taken. ★ At the turn
        // boundary the working tree still holds the state the turn is
        // about to change, so that state is the "before" state. A
        // checkpoint taken after the tools ran would capture the
        // "after" state and restore nothing.
        //
        // The ordinal is the count of REAL user turns already in the
        // transcript — the turn that is STARTING is the next one.
        // The rule is the shared one in CodeCheckpointStore, so the
        // menu's numbering and the restore's boundary cannot drift.
        this.queryEngine.setOnTurnBoundary(prompt -> {
            try {
                // ★ R415: THE TURN'S CHANGES START HERE ★ the consistency
                // check compares "before this turn" with "now", so the
                // tracker's memory has to end at the previous turn.
                this.turnChanges.beginTurn();
                // ★ R415: the shell's changes are turn state too ★
                // yesterday's command is not this turn's change, and
                // reporting it again is the noise the user complained
                // about.
                this.shellWriteDetector.beginTurn();
                java.util.List<org.aethercode.core.message.Message> t = appState.transcript();
                int ordinal =
                        org.aethercode.core.transcript.CodeCheckpointStore.userTurnIndices(t).size();
                saveCodeCheckpoint(ordinal, summarizePrompt(prompt));
            } catch (RuntimeException cpErr) {
                // A broken checkpoint must never break a user's turn.
                LOG.warn("R388n: code checkpoint failed: {}", cpErr.getMessage());
            }
        });
        // R415: the engine's own CONSISTENCY PROBE. The engine asks it
        // once, at the end of the turn, when the tree is in its final
        // state. The probe knows the session's cwd and the turn's changed
        // files; the engine knows when to ask.
        //
        // ★ IT REPORTS ONLY WHEN THERE IS SOMETHING TO REPORT ★ a turn
        // that changed no value-bearing declaration produces no report —
        // otherwise every turn would end with a note about nothing.
        this.queryEngine.setConsistencyProbe(() -> {
            try {
                // ★ R415: ALL THREE CHANNELS, ONE JUDGE ★ the write
                // tools (which know the content before the write) and the
                // shell (which knows only the tree before and after) both
                // produce "what this file declared, before and now" —
                // and the same judge reads them.
                java.util.Map<java.nio.file.Path,
                        org.aethercode.core.consistency.ConsistencyVerifier.FileSymbols> merged =
                        new java.util.LinkedHashMap<>();
                for (org.aethercode.core.consistency.ConsistencyVerifier.FileSymbols fs :
                        org.aethercode.core.consistency.ConsistencyVerifier.symbolsOf(this.turnChanges.changes())) {
                    merged.put(fs.file().toAbsolutePath().normalize(), fs);
                }
                // ★ THE WRITE TOOLS WIN ★ the tracker's "after" is read
                // at the end of the turn, so it is the FINAL value; the
                // shell's "after" is from the last command, which may be
                // older. Taking both would make the judge see two values
                // for one constant and call it a contradiction.
                for (org.aethercode.core.consistency.ConsistencyVerifier.FileSymbols fs :
                        this.shellWriteDetector.pendingChanges()) {
                    merged.putIfAbsent(fs.file().toAbsolutePath().normalize(), fs);
                }
                if (merged.isEmpty()) return null;
                org.aethercode.core.consistency.ProjectIndex index =
                        org.aethercode.core.consistency.ProjectIndex.scan(appState.cwd());
                org.aethercode.core.consistency.ConsistencyVerdict verdict =
                        org.aethercode.core.consistency.ConsistencyVerifier.verifySymbols(
                                new java.util.ArrayList<>(merged.values()), index);
                if (verdict.missed().isEmpty() && verdict.overReach().isEmpty()) {
                    // ★ ONLY FAILURES REACH THE WIRE ★ a turn that changed
                    // every copy together has nothing to say, and a note
                    // that says "everything is fine" on every turn is
                    // exactly the noise the R208 side-note contract
                    // forbids.
                    return null;
                }
                return verdict.report();
            } catch (RuntimeException ex) {
                LOG.warn("R415: consistency probe failed: {}", ex.getMessage());
                return null;
            }
        });
        // ★ R415: THE ESCAPE HATCH IS DECLARED AT STARTUP ★ the write
        // scope is enforced by an environment variable, and this machine
        // sets it at the USER level — so the boundary is off by default
        // here, silently. A boundary that stops being a boundary without
        // saying so is worse than none: the user believes in it. One
        // line in the daemon log says it out loud, once.
        if (org.aethercode.core.scope.WriteScope.allowAnyPath()) {
            LOG.warn("R415: THE WRITE SCOPE IS DISABLED ({}=1) — writes in this session "
                    + "are not boundary-checked.",
                    org.aethercode.core.scope.WriteScope.ALLOW_ANY_PATH_ENV);
        }
        // per-query turn cap — bounds runaway tool loops. -1 / 0 disables.
        if (b.maxTurnsPerQuery > 0) {
            this.queryEngine.setMaxTurnsPerQuery(b.maxTurnsPerQuery);
        }
        // ★ R417: the per-turn TIME budget — the bound for a turn whose
        // calls are all DIFFERENT (which the count cannot catch).
        // -1 = not set (the engine's measured default applies); 0 =
        // unbounded. ⇒ both are forwarded, because "not set" and
        // "unbounded" are different requests.
        if (b.maxTurnSeconds >= 0) {
            this.queryEngine.setMaxTurnMillis(b.maxTurnSeconds * 1000L);
        }
        // loop detector (sliding window). 0 / negative disables.
        if (b.loopDetectWindow > 0 && b.loopDetectThreshold > 0) {
            this.queryEngine.setLoopDetector(b.loopDetectWindow, b.loopDetectThreshold);
        }
        // R136.4: pipe the context window through to the
        // engine so pickLoopDetector() can auto-select
        // forComplexTask vs forMaxContext for 1M-context
        // models. Wire the env-var-forced detector mode
        // too (set by DaemonRunner from AETHERCODE_LOOP_DETECTOR).
        if (b.contextWindow > 0) {
            this.queryEngine.setContextWindow(b.contextWindow);
        }
        String forcedMode = System.getenv("AETHERCODE_LOOP_DETECTOR");
        if (forcedMode != null && !forcedMode.isBlank()) {
            this.queryEngine.setForcedDetectorMode(forcedMode);
        }
        // live-reload for the rules directories.
        // The watcher is a daemon thread, so it does
        // not keep the JVM alive — the engine has no
        // explicit close() path today, and the JVM
        // shutdown will reap the watcher naturally.
        // The listener re-renders the prompt and
        // pushes the new value into the QueryEngine;
        // the next query picks it up.
        this.rulesWatcher = org.aethercode.prompts.RulesWatcher.start(
                b.cwd, deriveUserHomeForWatcher(), b.role);
        if (this.rulesWatcher != null) {
            final String[] lastFired = { "" };
            this.rulesWatcher.onChange(ev -> {
                // Skip the same-event flood: if the
                // listener already fired for this path
                // in the last second, don't bother
                // re-rendering (the prompt text would
                // be byte-identical). This is a
                // best-effort short-circuit; the
                // loader's debounce already coalesces
                // close-in-time events, so this only
                // fires for "long after" repeats that
                // somehow slip through.
                String key = ev.path() + ":" + ev.atMs() / 1000;
                if (key.equals(lastFired[0])) return;
                lastFired[0] = key;
                try {
                    // R409: replace the prompt's SECTIONS, not the
                    // QueryEngine's rendered string. The per-turn renderer
                    // reads this object, so the next turn picks the new
                    // rules up AND still gets this turn's tool table and
                    // the session's current cwd.
                    this.systemPrompt = defaultSystemPrompt(b);
                } catch (Exception ex) {
                    LOG.warn("rules reload failed: {}", ex.getMessage());
                }
            });
        }
        // live-reload .aethercode/config.json. On any
        // change (create / modify / delete) we re-read the
        // config, swap the policy's matrix if it changed, and
        // re-render the system prompt (workflow mode may have
        // toggled between "design-first" and "legacy"). The
        // best-effort semantics match RulesWatcher: a failing
        // listener logs at warn and the cached state stays.
        this.configWatcher = org.aethercode.config.ConfigWatcher.start(b.cwd);
        if (this.configWatcher != null) {
            this.configWatcher.onChange(ev -> {
                try {
                    org.aethercode.config.AetherCodeConfig fresh =
                            org.aethercode.config.ConfigEngine.loadFromProjectRoot(b.cwd);
                    // 1. swap the matrix if the policy is a MatrixPermissionPolicy.
                    if (this.policy instanceof org.aethercode.permission.MatrixPermissionPolicy mpp) {
                        org.aethercode.config.PermissionMatrix current = mpp.matrix();
                        if (current != null && !matrixEquals(current, fresh.permissionMatrix)) {
                            org.aethercode.permission.MatrixPermissionPolicy swapped = mpp.withMatrix(fresh.permissionMatrix);
                            // pick up the new waterline from the
                            // freshly loaded config. withMatrix already
                            // carried the old waterline; overwrite with
                            // the new value in case the user changed it.
                            swapped.setLowWaterline(fresh.skipLowWaterline);
                            this.swapPolicy(swapped);
                            // re-install all 3 listener wrappers on
                            // the swapped policy. The wrappers (a) update
                            // engine state and (b) forward to whatever
                            // user listener is currently in the field.
                            // Without this call, the new policy would be
                            // silent on consumes and the UI would never
                            // hear about skip events.
                            installPolicyListeners(swapped);
                        } else if (current == null || mpp.lowWaterline() != fresh.skipLowWaterline) {
                            // The matrix didn't change but the
                            // waterline did. Apply it directly.
                            mpp.setLowWaterline(fresh.skipLowWaterline);
                        }
                    }
                    // 2. re-render the system prompt (workflow mode may have changed).
                    // R409: replace the prompt's SECTIONS — the per-turn
                    // renderer reads this object, so the next turn sees the
                    // new workflow mode AND this turn's tool table.
                    this.systemPrompt = defaultSystemPrompt(b);
                    // 3. apply the project's default skip count if it changed.
                    this.skipConfirmationRegistry.applyDefault(b.sessionId, fresh);
                    // 4. re-compute the permission-mode
                    // suggestion. A config reload usually means
                    // the user is reshaping the project, so the
                    // suggestion may have shifted.
                    recomputePermissionModeSuggestion(b.cwd);
                } catch (Exception ex) {
                    LOG.warn("R101: config reload failed: {}", ex.getMessage());
                }
            });
        }
    }

    /** small helper that compares two {@link org.aethercode.config.PermissionMatrix}
     *  instances for structural equality. Avoids pulling in guava or
     *  commons-collections; we just stringify the entries map. */
    private static boolean matrixEquals(org.aethercode.config.PermissionMatrix a,
                                        org.aethercode.config.PermissionMatrix b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        return a.entries.toString().equals(b.entries.toString());
    }

    /** small helper that mirrors the home
     *  lookup in {@link #defaultSystemPrompt(Builder)}.
     *  Returns null when {@code user.home} is not set
     *  (matches the "no global layer" fallback). */
    private static java.nio.file.Path deriveUserHomeForWatcher() {
        String home = System.getProperty("user.home");
        if (home == null || home.isBlank()) return null;
        return java.nio.file.Path.of(home);
    }


    /** R362: render the agent-index block the SystemPrompt builder expects.
     *  Returns the empty string when no agent registry is wired (the engine
     *  was built without --agents-dir or no agents are present), so callers
     *  can {@code .agents(agentsBlock())} unconditionally.
     *
     *  <p>The block lists every agent the primary can dispatch to via
     *  {@code spawn_agent(agent_name=...)}. Only name + description are
     *  rendered — the full agent body would bloat the prompt (a single
     *  agent.md can be 5-10 KB). The body is loaded on demand by
     *  {@code AgentRegistry.getBody(name)} when spawn_agent is invoked.
     *
     *  <p>The block is regenerated on every call so the latest registry
     *  snapshot is reflected. The registry itself caches its entries (with
     *  a 10s background re-scan), so this is cheap.
     */
    private static String agentsBlock(Builder b) {
        // Read from the BUILDER's registry slot, not the
        // engine's instance field. The engine's instance
        // field is set during construction (this.agentRegistry
        // = b.agentRegistry) but the static method that builds
        // the SystemPrompt can run BEFORE the constructor's
        // body finishes, so it must consult the builder's
        // pre-construction state. When the builder didn't
        // supply a registry but supplied an agentsDir, the
        // builder's agentRegistry field is null — fall back
        // to creating one on the fly so the block matches
        // what the constructor would build.
        if (b == null) return "";
        org.aethercode.core.agent.AgentRegistry reg = b.agentRegistry;
        if (reg == null && b.agentsDir != null) {
            try {
                reg = new org.aethercode.core.agent.AgentRegistry(
                        b.agentsDir, b.agentReloadInterval);
            } catch (Throwable t) {
                LOG.debug("R362: agentsDir AgentRegistry build failed: {}", t.getMessage());
                return "";
            }
        }
        if (reg == null) return "";
        try {
            String block = reg.renderIndexBlock();
            return block == null ? "" : block;
        } catch (Throwable t) {
            LOG.debug("R362: agentRegistry.renderIndexBlock() failed: {}", t.getMessage());
            return "";
        }
    }


    public AppState appState() { return appState; }
    public ChatClient chatClient() { return chatClient; }
    public org.aethercode.core.engine.PermissionPolicy policy() { return policy; }

    /** accessor for the per-session skip-confirmation registry. */
    public org.aethercode.config.SkipConfirmationRegistry skipConfirmationRegistry() {
        return skipConfirmationRegistry;
    }

    /** snapshot of skip-confirmation adoption stats.
     *  Immutable record so the JSON-RPC layer can ship it
     *  without locking. */
    public record SkipStats(long consumed, long armed, long prompts) {
        /** Adoption rate: consumed / prompts. 0 when no prompts. */
        public double adoption() {
            return prompts == 0 ? 0.0 : (double) consumed / (double) prompts;
        }
    }

    /** snapshot the current skip-stats counters. */
    public SkipStats skipStats() {
        return new SkipStats(
                skipStatsConsumed.get(),
                skipStatsArmed.get(),
                skipStatsPrompts.get());
    }

    /** snapshot the per-tool consume count. Returns
     *  an unmodifiable map (tool name -> consume count). The
     *  map is the per-session per-tool adoption view: "this
     *  user armed a skip and the engine auto-allowed N
     *  calls of file_write, M calls of bash, etc."
     *  Empty tools (never auto-allowed) are NOT in the map. */
    public java.util.Map<String, Long> skipStatsByTool() {
        java.util.Map<String, Long> out = new java.util.LinkedHashMap<>();
        skipStatsByTool.forEach((name, counter) -> {
            long v = counter.get();
            if (v > 0) out.put(name, v);
        });
        // Sort by count desc so the UI shows "top-N" without
        // re-sorting on every render.
        out.entrySet().stream()
                .sorted((a, b) -> Long.compare(b.getValue(), a.getValue()))
                .forEach(e -> out.put(e.getKey(), e.getValue()));
        // LinkedHashMap is now sorted; return an unmodifiable view.
        return java.util.Collections.unmodifiableMap(out);
    }

    /** clear all skip-stats counters. Used by tests to
     *  start from a known state; production code does not
     *  call this. */
    void clearSkipStatsForTest() {
        skipStatsConsumed.set(0);
        skipStatsArmed.set(0);
        skipStatsPrompts.set(0);
        skipStatsByTool.clear();
    }

    /**
     * install a listener fired on every consumed skip-round.
     * The listener receives the REMAINING count after the consume.
     * If the policy isn't a {@code MatrixPermissionPolicy}, this is
     * a no-op.
     *
     * <p>R101: the listener is remembered so a later
     * {@code swapPolicy} (e.g. config.json reload) re-applies it
     * to the new policy instance.
     */
    public void setSkipConsumedListener(java.util.function.IntConsumer listener) {
        this.skipConsumedListener = listener;
        // Don't overwrite the policy's listener — the
        // constructor-installed wrapper is what we want to
        // keep (it increments skipStatsConsumed and then
        // forwards). The wrapper reads this field on every
        // fire and dispatches to the latest value.
    }

    /**
     * install a skip-low listener. Receives
     * {@code (sessionId, newRemaining)} ONCE per session
     * when the skip counter crosses DOWN through the
     * waterline. The protocol layer wires this to the
     * NOTIFY_SKIP_LOW JSON-RPC notification so the UI can
     * show "skip running low, re-arm?". The listener is
     * remembered on the engine so a {@code swapPolicy}
     * (config reload) re-applies it to the new policy.
     *
     * <p>Note: the engine's constructor installs a wrapper
     * on the policy that (a) updates the engine's snapshot
     * state and (b) forwards to the listener set here. The
     * setter does NOT replace the wrapper — it only stores
     * the listener that the wrapper dispatches to. This is
     * the same pattern R99 uses for
     * {@link #setSkipConsumedListener}.
     */
    public void setSkipLowListener(java.util.function.BiConsumer<String, Integer> listener) {
        this.skipLowListener = listener;
        // Don't overwrite the policy's listener — the
        // constructor-installed wrapper is what we want to
        // keep. The wrapper reads this field on every fire
        // and forwards to the latest value.
    }

    /**
     * install the engine's listener wrappers on a
     * {@link org.aethercode.permission.MatrixPermissionPolicy}.
     * Called once at construction AND once after every
     * {@code swapPolicy} so all three listener slots
     * (skip-consumed, per-tool, skip-low) survive a config
     * reload. The wrappers do two things: (a) update
     * engine-level state (stats counters, lastSkipLow
     * snapshot) and (b) forward to the user-installed
     * listener that's currently in the engine's field.
     *
     * <p>Also re-installs the engine's shared
     * {@code SkipConfirmationRegistry} on the new policy.
     * Without this, a swapPolicy would leave the new
     * policy with {@code skipRegistry == null}, and the
     * ASK -> consumeOne short-circuit would silently stop
     * working (consume returns false on a null registry,
     * the wrapper never fires). This was a pre-existing
     * R101 bug that R110 surfaced while testing the
     * wrapper-reinstall path.
     *
     * <p>Each wrapper is independently try/catch'd so a
     * failing listener cannot break the others or the
     * permission check. The order of install doesn't
     * matter — the policy invokes them in a fixed order
     * on every consume.
     */
    void installPolicyListeners(org.aethercode.permission.MatrixPermissionPolicy mpp) {
        // re-install the engine's shared skip
        // registry. The policy's volatile field is
        // null on a freshly constructed policy, so a
        // swapPolicy would leave it un-set.
        mpp.setSkipConfirmationRegistry(this.skipConfirmationRegistry);
        // skip-consumed wrapper. Increments
        // skipStatsConsumed and forwards to the user
        // listener (set later via setSkipConsumedListener).
        mpp.setOnSkipConsumed(remaining -> {
            skipStatsConsumed.incrementAndGet();
            if (skipConsumedListener != null) {
                try { skipConsumedListener.accept(remaining); }
                catch (RuntimeException ignore) {
                    // defensive — failing user listener
                    // must not break the engine counter.
                }
            }
        });
        // per-tool adoption wrapper. Bumps the
        // per-tool counter. No user-installed listener
        // (the engine owns the map; the protocol layer
        // reads it via skipStatsByTool()).
        mpp.setOnToolSkipConsumed((toolName, remaining) -> {
            skipStatsByTool.computeIfAbsent(toolName,
                    k -> new java.util.concurrent.atomic.AtomicLong())
                    .incrementAndGet();
        });
        // skip-low wrapper. Updates the engine's
        // lastSkipLow snapshot and forwards to the user
        // listener (set later via setSkipLowListener).
        mpp.setOnSkipLow((sessionId, remaining) -> {
            lastSkipLowSessionId.set(sessionId);
            lastSkipLowRemaining.set(remaining);
            lastSkipLowAtMs.set(System.currentTimeMillis());
            if (skipLowListener != null) {
                try { skipLowListener.accept(sessionId, remaining); }
                catch (RuntimeException ignore) {
                    // defensive — see above.
                }
            }
        });
    }

    /**
     * snapshot of the last skip-low event. The
     * {@code remaining} field is -1 if no skip-low has
     * fired yet on this engine. Useful for clients that
     * just connected and want to render "skip running low"
     * even if they missed the live notification.
     */
    public java.util.Optional<SkipLowSnapshot> lastSkipLow() {
        String sid = lastSkipLowSessionId.get();
        int rem = lastSkipLowRemaining.get();
        long at = lastSkipLowAtMs.get();
        if (rem < 0 || sid == null) return java.util.Optional.empty();
        return java.util.Optional.of(new SkipLowSnapshot(sid, rem, at));
    }

    /** immutable value type for the skip-low snapshot. */
    public record SkipLowSnapshot(String sessionId, int remaining, long atMs) {}

    /**
     * waterline read from the policy. -1 if the
     * policy is not a {@code MatrixPermissionPolicy}.
     */
    public int skipLowWaterline() {
        if (this.policy instanceof org.aethercode.permission.MatrixPermissionPolicy mpp) {
            return mpp.lowWaterline();
        }
        return -1;
    }

    /**
     * cached permission-mode suggestion. Computed
     * once at engine construction (the project root
     * doesn't change at runtime) and re-computed when
     * {@code .aethercode/config.json} is reloaded (a
     * reload usually means the user is re-shaping the
     * project, so the suggestion may shift). May be
     * null if the suggester threw — we don't fail
     * construction over a missing project root.
     */
    private org.aethercode.config.PermissionModeSuggester.Suggestion permissionModeSuggestion;

    /** accessor for the cached suggestion. May be
     *  null if the suggester threw. */
    public org.aethercode.config.PermissionModeSuggester.Suggestion permissionModeSuggestion() {
        return permissionModeSuggestion;
    }

    /** (re)compute the suggestion. Called at
     *  construction and on every config reload. The
     *  cwd is passed explicitly because the engine
     *  is on a different lifecycle than the builder
     *  (the recompute may be called from a watcher
     *  thread after construction). */
    private void recomputePermissionModeSuggestion(Path cwd) {
        try {
            this.permissionModeSuggestion =
                    org.aethercode.config.PermissionModeSuggester.suggest(cwd);
        } catch (Exception e) {
            LOG.warn("R109: permission-mode suggester failed: {}", e.toString());
            this.permissionModeSuggestion = null;
        }
    }

    /**
     * register a built-in hook on the registry only if no
     * hook of the same class is already there. The
     * {@link HookRegistry} is a flat list — without this guard,
     * a builder that calls {@code .hookRegistry(myReg)} and
     * also pre-registered a built-in would end up with two
     * instances, and every file_write would be checked twice.
     */
    private static void registerBuiltinHookIfAbsent(
            org.aethercode.hooks.HookRegistry registry,
            org.aethercode.hooks.Hook hook) {
        if (registry == null) return;
        registry.registerIfAbsent(hook);
    }

    /** replace the permission prompter. The daemon uses this
     *  to swap the in-process JLine prompter for a JSON-RPC one
     *  (which asks the connected TUI / orchestrator for decisions).
     *  No-op if the policy is not a {@code ProjectPermissionPolicy}. */
    public void setPermissionPrompter(org.aethercode.permission.ToolPermissionPrompter prompter) {
        org.aethercode.core.engine.PermissionPolicy p = this.policy;
        if (p instanceof org.aethercode.permission.ProjectPermissionPolicy ppp) {
            ppp.setPrompter(prompter);
            LOG.info("permission prompter replaced: {}", prompter == null ? "null" : prompter.getClass().getSimpleName());
        } else {
            LOG.warn("setPermissionPrompter: policy is {}, not ProjectPermissionPolicy; ignored",
                    p == null ? "null" : p.getClass().getName());
        }
    }

    /** install (or remove) the transcript-push fan-out.
     *  The HTTP+WS daemon wires this to
     *  {@code HttpJsonRpcServer::broadcast} so every
     *  {@code appendMessage} and every {@code loadSession}
     *  reaches every connected client in real time. Pass
     *  {@code null} to detach (e.g. on daemon shutdown, or
     *  to swap to a different broadcast target). Safe to
     *  call before {@code sessionStore} is wired — the
     *  push only fires once the listener is installed. */
    public void setTranscriptPush(java.util.function.Consumer<java.util.Map<String, Object>> push) {
        this.transcriptPush = push;
        LOG.info("transcript push {}",
                push == null ? "detached" : "attached: " + push.getClass().getSimpleName());
    }

    /** R419n (B7): install the red-flag gate. A malformed model
     *  response is discarded and the model is asked again (MAKER,
     *  arXiv:2511.09030) instead of being committed to the
     *  transcript. Pass {@code null} to remove it. */
    public void setResponseQualityGate(
            org.aethercode.core.engine.ResponseQualityGate gate) {
        if (queryEngine != null) queryEngine.setResponseQualityGate(gate);
    }

    /** R419n: how many times one turn may be resampled after the
     *  gate rejected a response. Default 2. */
    public void setMaxResamples(int maxResamples) {
        if (queryEngine != null) queryEngine.setMaxResamples(maxResamples);
    }

    /** hot-swap the ChatClient. The next
     *  {@code query()} call uses the new client. An
     *  in-flight query keeps its old client until
     *  it completes. Also updates the engine's
     *  mainLoopModel so the Settings panel's
     *  current-model badge reflects the change.
     *  The compaction / memory modules are
     *  rebound to the new client (they hold a
     *  reference captured at construction time).
     *  Pass {@code null} to clear (a test
     *  helper). */
    public void setChatClient(ChatClient client) {
        this.chatClient = client == null ? this.chatClient : client;
        // R419j (A10): the wrapper is rebuilt on demand — a model
        // switch must not leave the OLD wrapper (and the OLD model)
        // in the executor or the query engine.
        this.hookedChatClient = null;
        // QueryEngine captures its chatClient
        // reference at construction. The setter on
        // AetherCodeEngine must propagate so the
        // next query() actually uses the new client
        // — without this, a test that swaps the
        // client sees the engine's original
        // spring-ai path still wired in and can't
        // reach the catch (Throwable) branch.
        if (this.queryEngine != null) {
            this.queryEngine.setChatClient(hookedClient());
        // R283: keep the compact registry in sync with
        // the engine's current provider/model so
        // runPreFlightCompact() reads the right
        // thresholds. The QueryEngine constructor
        // was called before setProviderRegistry()
        // could be wired in, so we pass them here
        // too.
        if (providerRegistry != null) {
            this.queryEngine.setCompactRegistry(
                    providerRegistry,
                    currentProviderName,
                    currentModelId);
        }
        }
        if (client instanceof org.aethercode.engine.springai.SpringAiChatClient sac) {
            sac.appState(this.appState);
            // ★ R483: a swapped-in client needs the LIVE policy too ★ the
            // constructor wires it, and a client that arrives later (a
            // provider switch) would otherwise carry no policy at all --
            // which is the same class of bug as the executor's stale
            // snapshot: the wiring is per-CLIENT, not per-ENGINE.
            sac.policySupplier(() -> this.policy);
        }
        // R419d: the TOOL EXECUTOR hands the chat client to tools that
        // need one (the "chat_client" CallContext extra — the
        // single-shot subagent's path). It was registered ONCE, in the
        // constructor, so after a model swap the executor kept the OLD
        // client: a single-shot subagent ran on the OLD model while
        // recordSubagentUsage priced its usage with the NEW modelId.
        // The two prices then disagreed — the dashboard showed the new
        // model's rate for work the old model did.
        // Push it on every swap, the same way the policy swap pushes
        // setPolicy (see swapPolicy / setPermissionMode).
        if (this.streamingToolExecutor != null) {
            this.streamingToolExecutor.withChatClient(hookedClient());
        }
        LOG.info("chat client hot-swapped: {}",
                client == null ? "null" : client.getClass().getSimpleName()
                        + "/" + client.modelId());
    }
    /**
     * R419j (A10): the chat client the engine actually calls, with
     * the model-side hook wrapper on it.
     *
     * <p>The wrapper is what makes {@code PRE_MODEL_QUERY} and
     * {@code POST_STREAM_END} real: those kinds were DECLARED and
     * never dispatched, so a hook of either kind received silence.
     *
     * <p>★ R502 (H2): NOT "registered in settings.json" ★ the earlier
     * wording here said a user who registered one of them in
     * {@code settings.json} got silence. The hooks block of
     * {@code settings.json} registers four kinds only
     * ({@code PreToolUse} / {@code PostToolUse} / {@code UserPromptSubmit}
     * / {@code Stop}), so these two kinds cannot be configured there at
     * all — a hook of either kind has to be registered programmatically.
     * The sentence named a configuration path that does not exist.
     *
     * <p>★ NEVER STACKED ★ a wrapper around a wrapper would fire
     * every model-side hook twice per model call.
     */
    private ChatClient hookedClient() {
        ChatClient raw = this.chatClient;
        if (raw == null) return null;
        org.aethercode.hooks.HookedChatClient h = this.hookedChatClient;
        if (h != null && h.delegate() == raw) return h;
        h = new org.aethercode.hooks.HookedChatClient(raw, this.hookRegistry,
                () -> {
                    try {
                        String s = appState == null ? null : appState.sessionId();
                        return s == null ? "" : s;
                    } catch (RuntimeException sidEx) {
                        return "";
                    }
                });
        this.hookedChatClient = h;
        return h;
    }

    /**
     * R419j (A10): run one hook kind.
     *
     * <p>The registry already turns a hook that threw or overran into
     * a verdict (fail-closed for the kinds that have an action to
     * refuse). This is the net for a BRIDGE-level failure: the chain
     * itself could not be consulted. A model call is not a
     * destructive action, so the call proceeds — the opposite of the
     * tool side, where there IS an action to refuse.
     */
    private Hook.Outcome fireHook(Hook.Kind kind, Hook.HookContext ctx) {
        if (this.hookRegistry == null) return new Hook.Outcome.Continue();
        try {
            Hook.Outcome o = this.hookRegistry.runAll(kind, ctx).join();
            return o == null ? new Hook.Outcome.Continue() : o;
        } catch (Exception e) {
            LOG.warn("hook chain ({}) could not be consulted: {}", kind, e.getMessage());
            return new Hook.Outcome.Continue();
        }
    }
    /** update the engine's mainLoopModel
     *  field. Used after switchProvider so the
     *  next {@code getState} call surfaces the
     *  new model without a full engine rebuild.
     *  R283: also forwards to the QueryEngine so
     *  the next {@code runPreFlightCompact()} consults
     *  the new model's compact config (different
     *  contextWindow / compactAt / preserveTail /
     *  strategy per model). */
    public AetherCodeEngine mainLoopModelName(String m) {
        this.appState.mainLoopModel(m);
        if (this.queryEngine != null) {
            this.queryEngine.setCurrentModel(currentProviderName, m);
        }
        // R283: refresh the boot-time contextWindow
        // declared on AppState. The legacy
        // --context-window flag stays authoritative
        // for the legacy boot path; when the engine
        // runs through the ProviderRegistry, the
        // per-model config wins.
        if (providerRegistry != null && currentProviderName != null && m != null) {
            var spec = providerRegistry.get(currentProviderName);
            if (spec.isPresent()) {
                var compact = spec.get().compactFor(m);
                if (compact.contextWindow() > 0) {
                    this.appState.contextWindow(compact.contextWindow());
                }
                // R285: when the model changes, the
                // old variant might not exist on the
                // new model. Reset to null so the
                // variantByName fallback resolves to
                // the new model's bundled default
                // (claude-code-style low/medium/high/xhigh).
                this.currentVariant = null;
            }
        }
        return this;
    }

    /** R285: install a variant name. The next
     *  chat-completion call consults the registry
     *  for {@code provider.variantFor(modelId, name)}
     *  and hands the resulting knobs (temperature,
     *  maxTokens, reasoningBudget, extendedThinking)
     *  to the ChatClient. Pass {@code null} or
     *  {@code ""} to clear the override (the engine
     *  then falls back to the bundled default).
     *
     *  <p>Variant names are case-insensitive —
     *  {@code "Low"} and {@code "low"} resolve to the
     *  same preset. Unknown names silently fall back
     *  to the bundled default rather than throwing,
     *  so a typo in the {@code /model y:y} pick
     *  doesn't break the turn.
     *
     *  <p>Idempotent — re-installing the same variant
     *  is a no-op. */
    public AetherCodeEngine setVariant(String variant) {
        // normalize empty / null → null so the
        // variantFor lookup uses the bundled default.
        this.currentVariant = (variant == null || variant.isBlank()) ? null : variant.trim();
        return this;
    }

    /** R285: the currently-installed variant name,
     *  or {@code null} when the engine is using the
     *  bundled default. Tests use this to assert
     *  that {@code setVariant} propagated correctly. */
    public String currentVariant() {
        return currentVariant;
    }

    /** R286: resolve a raw variant name (from the
     *  AETHERCODE_SUBAGENT_VARIANT env override, the
     *  Builder.subagentVariant(String) setter, or an
     *  agent's frontmatter) into the canonical
     *  bundled preset. Returns {@code null} when the
     *  raw name is blank, doesn't match any preset,
     *  or alias. The constructor's boot path uses
     *  the same helper so a typo doesn't break the
     *  daemon — the warning log + bundled-default
     *  fallback is the user-facing contract.
     *
     *  <p>This is a static method (no engine state
     *  required) so tests can exercise it without
     *  spinning up a full engine or mutating
     *  process-level env vars. The full boot
     *  integration is covered by
     *  {@link AetherCodeEngineR286Test}. */
    public static String resolveVariantName(String rawName) {
        if (rawName == null) return null;
        String trimmed = rawName.trim();
        if (trimmed.isEmpty()) return null;
        org.aethercode.core.providers.Variant resolved =
                org.aethercode.core.providers.Variant.byName(trimmed);
        return resolved == null ? null : resolved.name();
    }

    /** R285: resolve the runtime {@link
     *  org.aethercode.core.providers.Variant} for the
     *  active (provider, model, variant) triple.
     *  Returns the bundled
     *  {@link org.aethercode.core.providers.Variant#DEFAULT}
     *  when the registry isn't wired or the model
     *  isn't known. The ChatClient consumes this
     *  shape to set temperature / maxTokens /
     *  reasoningBudget on each call.
     *
     *  <p>Resolving on every call (rather than at
     *  {@code setVariant} time) means a live
     *  reload of {@code providers.yaml} that
     *  changes the variant set takes effect on the
     *  very next turn. Same trade-off as
     *  {@code compactFor}: hot-reload-friendly at
     *  the cost of a registry lookup per query. */
    public org.aethercode.core.providers.Variant getActiveVariant() {
        if (providerRegistry == null || currentProviderName == null
                || currentModelId == null) {
            return org.aethercode.core.providers.Variant.DEFAULT;
        }
        var spec = providerRegistry.get(currentProviderName);
        if (spec.isEmpty()) {
            return org.aethercode.core.providers.Variant.DEFAULT;
        }
        return spec.get().variantFor(currentModelId, currentVariant);
    }

    /** R283: install the provider registry. The
     *  registry is the source of truth for the
     *  per-model compact config; without it, the
     *  engine falls back to the
     *  {@code --context-window} flag (legacy boot
     *  path). Safe to call repeatedly — re-installing
     *  a registry is a no-op if neither field
     *  changed. */
    public AetherCodeEngine setCompactRegistry(
            org.aethercode.core.providers.ProviderRegistry registry,
            String providerName,
            String modelId) {
        this.providerRegistry = registry;
        this.currentProviderName = providerName;
        this.currentModelId = modelId;
        if (this.queryEngine != null) {
            this.queryEngine.setCompactRegistry(registry, providerName, modelId);
        }
        return this;
    }

    /** R283 accessor for the current compact
     *  registry (mainly tests). */
    public org.aethercode.core.providers.ProviderRegistry compactRegistry() {
        return providerRegistry;
    }

    /** R284 accessor for the snapshot store. The
     *  {@code compact/listSnapshots} and
     *  {@code compact/getSnapshot} RPCs resolve the
     *  store via this accessor so they read from the
     *  same on-disk directory the engine itself wrote
     *  to. */
    public org.aethercode.core.compact.SnapshotStore snapshotStore() {
        return snapshotStore;
    }

    /** R284: install the snapshot store after construction.
     *  Used by the daemon pattern (CLI builds the engine,
     *  daemon wires the store on startup). Idempotent —
     *  re-installing the same instance is a no-op;
     *  swapping to a different instance rewires
     *  QueryEngine so the very next compact writes to
     *  the new store. */
    public synchronized void setSnapshotStore(
            org.aethercode.core.compact.SnapshotStore store) {
        if (store == this.snapshotStore) return;
        this.snapshotStore = store;
        if (this.queryEngine != null) {
            this.queryEngine.setSnapshotStore(
                    store, this.appState.sessionId());
        }
    }

    /** R419q (B6): install the compaction fidelity probe after
     *  construction. Idempotent — installing the same instance is a
     *  no-op; a different one rewires QueryEngine so the very next
     *  compaction is measured. Pass {@code null} to stop measuring. */
    public synchronized void setFidelityProbe(
            org.aethercode.core.compact.CompactionFidelityProbe probe) {
        if (probe == this.fidelityProbe) return;
        this.fidelityProbe = probe;
        if (this.queryEngine != null) {
            this.queryEngine.setFidelityProbe(probe);
        }
    }

    /** R419q (B6): probe ONE stored compaction for fidelity.
     *
     *  <p>The on-demand twin of the automatic measurement: it reads a
     *  stored snapshot (the pre-compaction history AND the summary
     *  that replaced it) and asks the frozen reconstructor to restore
     *  hidden turns <b>from the summary alone</b>. The number is the
     *  same one the automatic path records, so a user can re-run a
     *  probe on an old compaction and get a comparable result.
     *
     *  @param sessionId       the session the snapshot belongs to
     *  @param compactionIndex the snapshot's index
     *  @param blocks          how many turns to hide (≤ 0 ⇒ default)
     *  @param seed            the masking seed — the same seed hides
     *                         the same turns, so a probe is
     *                         reproducible
     *  @return the probe result; a "did not run" result carries the
     *          reason instead of a fake number */
    public java.util.Map<String, Object> probeCompactionFidelity(
            String sessionId, long compactionIndex, int blocks, long seed) {
        org.aethercode.core.compact.SnapshotStore store = this.snapshotStore;
        if (store == null) {
            return org.aethercode.core.compact.CompactionFidelityProbe.Result
                    .notRun("snapshot store not wired").toMap();
        }
        if (sessionId == null || sessionId.isBlank()) {
            return org.aethercode.core.compact.CompactionFidelityProbe.Result
                    .notRun("sessionId is required").toMap();
        }
        var snap = store.getByIndex(sessionId, compactionIndex);
        if (snap.isEmpty() || snap.get() == null) {
            return org.aethercode.core.compact.CompactionFidelityProbe.Result
                    .notRun("no snapshot " + sessionId + "__" + compactionIndex).toMap();
        }
        ChatClient client = this.chatClient;
        if (client == null) {
            return org.aethercode.core.compact.CompactionFidelityProbe.Result
                    .notRun("no chat client wired").toMap();
        }
        org.aethercode.core.compact.CompactionFidelityProbe probe =
                this.fidelityProbe != null ? this.fidelityProbe
                        : new org.aethercode.core.compact.CompactionFidelityProbe();
        // A seed of 0 means "derive it from the content" — then the
        // same compaction always hides the same turns, and two
        // probes of it are comparable.
        long effectiveSeed = seed > 0
                ? seed
                : org.aethercode.core.compact.CompactionFidelityProbe.seedFor(
                        snap.get().summary(), snap.get().messages());
        var result = probe.probe(
                snap.get().summary(), snap.get().messages(), blocks, effectiveSeed,
                org.aethercode.core.compact.CompactionFidelityProbe
                        .chatClientReconstructor(client));
        if (result.ran()) {
            this.metrics.incFidelityProbe(result.score());
        }
        java.util.Map<String, Object> out =
                new java.util.LinkedHashMap<>(result.toMap());
        out.put("sessionId", sessionId);
        out.put("compactionIndex", compactionIndex);
        return out;
    }

    /** install (or remove) the task-push fan-out.
     *  Same contract as {@link #setTranscriptPush} but
     *  for the {@link org.aethercode.tasks.TaskRegistry}.
     *  The HTTP+WS daemon wires this to
     *  {@code HttpJsonRpcServer::broadcast} so the
     *  desktop's Kanban board can react to task
     *  creates / status transitions without polling.
     *  The listener is installed the first time this
     *  setter is called with a non-null argument; the
     *  TaskRegistry is a process-singleton so
     *  multiple engine instances in the same JVM
     *  share it. Pass {@code null} to detach (e.g. on
     *  daemon shutdown). */
    public void setTaskPush(java.util.function.Consumer<java.util.Map<String, Object>> push) {
        boolean wasNull = this.taskPush == null;
        this.taskPush = push;
        LOG.info("task push {}",
                push == null ? "detached" : "attached: " + push.getClass().getSimpleName());
        // Install the listener the first time we have
        // a non-null push. Subsequent setTaskPush
        // calls (e.g. attach/detach/reattach on a
        // hot-reload) just swap the consumer — the
        // TaskRegistry still only has one listener.
        if (push != null && wasNull) {
            org.aethercode.tasks.TaskRegistry.instance()
                    .onChange(t -> {
                        var cur = this.taskPush;
                        if (cur == null) return;
                        try {
                            java.util.LinkedHashMap<String, Object> payload = new java.util.LinkedHashMap<>();
                            payload.put("action", t.endedAtMs() > 0 && t.status() == org.aethercode.tasks.TaskStatus.PENDING
                                    ? "create" : "update");
                            payload.put("task", taskToMap(t));
                            cur.accept(payload);
                        } catch (Exception e) {
                            LOG.debug("task push failed: {}", e.getMessage());
                        }
                    });
        }
    }

    /** serialise a {@link org.aethercode.tasks.Task}
     *  to a {@code Map} for the WS push payload. Same
     *  shape as the {@code listTasks} RPC return entry
     *  so the renderer can apply both paths uniformly. */
    private static java.util.Map<String, Object> taskToMap(org.aethercode.tasks.Task t) {
        java.util.LinkedHashMap<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("id", t.id());
        out.put("type", t.type().name().toLowerCase());
        out.put("status", t.status().name().toLowerCase());
        out.put("description", t.description());
        out.put("parentTaskId", t.parentTaskId());
        out.put("createdAtMs", t.createdAtMs());
        out.put("endedAtMs", t.endedAtMs());
        return out;
    }

    /** replace the live permission policy wholesale. Used by
     *  {@code AetherCodeMethods.permissionPolicyOverride} to install
     *  a "always allow" / "always deny" rule from the desktop.
     *  Atomic via the {@code volatile} field; the orchestrator's
     *  permission checks always see a fully-formed policy.
     *
     *  <p>R419: the swap RE-INSTALLS the engine's policy listeners
     *  when the incoming policy is a
     *  {@link org.aethercode.permission.MatrixPermissionPolicy}.
     *  A freshly constructed policy has {@code skipRegistry == null}
     *  and null listener slots, so a swap that skipped this step
     *  silently killed the skip-rounds escape hatch (the ASK ->
     *  consumeOne short-circuit stops firing) and the
     *  skip-consumed / per-tool / skip-low notifications. The
     *  javadoc on {@code installPolicyListeners} already claimed
     *  this happened "once after every swapPolicy" — it did not.
     *  Both call sites that build a NEW policy (the permission
     *  override and the config-driven matrix reload) need it. */
    public void swapPolicy(org.aethercode.core.engine.PermissionPolicy newPolicy) {
        org.aethercode.core.engine.PermissionPolicy old = this.policy;
        this.policy = newPolicy;
        // also push the new policy down to the
        // streaming executor. Previously, the executor
        // captured the original policy at construction
        // time and never saw this swap — every tool
        // call went through the stale policy. The
        // executor's policy field is volatile so the
        // next call observes the swap.
        if (this.streamingToolExecutor != null) {
            this.streamingToolExecutor.setPolicy(newPolicy);
        }
        // R419: re-install the shared skip-confirmation registry
        // and the three listener wrappers on the incoming policy.
        // Without this, a swap silently disabled the skip
        // escape hatch and its notifications.
        if (newPolicy instanceof org.aethercode.permission.MatrixPermissionPolicy mpp) {
            installPolicyListeners(mpp);
        }
        LOG.info("permission policy swapped: {} -> {}",
                old == null ? "null" : old.getClass().getSimpleName(),
                newPolicy == null ? "null" : newPolicy.getClass().getSimpleName());
    }

    /** change the live permission mode without rebuilding
     *  the rest of the policy (rules + prompter are preserved). The
     *  caller (the daemon's {@code setPermissionMode} RPC) used to
     *  only update {@code AppState.permissionMode}, but the live
     *  {@link ProjectPermissionPolicy} was constructed once with the
     *  original mode and the swap never reached it. The user saw
     *  "mode = ACCEPT_TASK" in the status bar while every tool call
     *  still triggered a permission prompt because the policy was
     *  effectively still DEFAULT.
     *
     *  <p>When the current policy is a {@code ProjectPermissionPolicy}
     *  we use {@code withMode} to produce a like-for-like copy; for
     *  other policy shapes (a unit-test {@code allowAll} etc.) we
     *  fall back to a plain reference swap (the caller knows what
     *  they're doing). */
    public void setPermissionMode(org.aethercode.core.permission.PermissionMode newMode) {
        org.aethercode.core.engine.PermissionPolicy current = this.policy;
        if (current instanceof org.aethercode.permission.ProjectPermissionPolicy ppp) {
            this.policy = ppp.withMode(newMode);
            // also push the new policy down to the
            // streaming executor. Previously, the executor
            // held the ORIGINAL policy reference (captured
            // at construction) and every subsequent
            // setPermissionMode() updated the engine's
            // this.policy but not the executor's. The
            // user saw BYPASS_PERMISSIONS in the status bar and the
            // engine's appState reflected it, yet tool
            // calls still prompted because the executor's
            // permissionPolicy field was a `final` snapshot
            // of the pre-swap mode. Now the executor's
            // field is volatile + mutable and we re-push
            // on every setPermissionMode() call.
            if (this.streamingToolExecutor != null) {
                this.streamingToolExecutor.setPolicy(this.policy);
            }
            LOG.info("permission mode: {} -> {}", ppp.mode(), newMode);
        } else {
            LOG.warn("setPermissionMode({}) called but live policy is {} (not ProjectPermissionPolicy); only AppState updated",
                    newMode, current == null ? "null" : current.getClass().getName());
        }
        // persist the new mode so the next engine boot
        // restores it. Best-effort: a failing write logs at
        // warn and the in-memory state still updates.
        if (this.sessionStore != null) {
            org.aethercode.config.PermissionModePersistence.saveToDisk(
                    this.sessionStore.dir(), this.appState.sessionId(), newMode);
        }
    }
    public String systemPrompt() { return systemPrompt.render(); }
    public HookRegistry hookRegistry() { return hookRegistry; }
    /** per-phase tool-call budget tracker (may be
     *  null if the engine was built without one). The
     *  caller can read the current state via
     *  {@code phaseTracker().snapshot()} and update via
     *  {@code phaseTracker().setPhase(name)} /
     *  {@code setBudget(name, calls, usd)}. Tool-call
     *  recording is the caller's responsibility — see
     *  {@link org.aethercode.hooks.builtin.PhaseTracker#recordToolCall}. */
    public org.aethercode.hooks.builtin.PhaseTracker phaseTracker() { return phaseTracker; }

    /** tool-call observer installed on the
     *  StreamingToolExecutor. Forwards to the
     *  phase tracker (when one is configured) so the
     *  budget counter actually increments per tool
     *  execution, and to the memory lifecycle so the
     *  lifecycle's write-side gates (Tier 2's threshold,
     *  Tier 3's "same tool called &gt;= 3 times" gate)
     *  see the tool names. We also opportunistically bump the
     *  phase from the tool name via
     *  {@link PhaseTracker#inferPhaseFromTool} so a
     *  single tool call (without an explicit
     *  {@code setPhase}) still gets the right bucket
     *  — useful when the model forgets to call
     *  {@code todo_write} between phases. */
    void onToolCallObserved(String toolName, double costUsd) {
        // bump the per-session stats
        // BEFORE the early-return so every
        // tool call is counted even if the
        // phase tracker is missing. The
        // stats survive across the whole
        // session and the TUI renders them
        // via the summary RPC.
        if (sessionStats != null) {
            sessionStats.recordToolCall(toolName);
        }
        // Forward the tool name to the memory lifecycle.
        //
        // The executor's tool-call observer is the ONLY
        // production source of tool names, so if the engine
        // does not forward here, the lifecycle's Tier 0
        // ("per tool call") never fires: its
        // toolNamesInCurrentQuery stays empty, which in turn
        // (a) kills Tier 2 case extraction — its threshold is
        // "tool calls in this query >= 1" — and (b) turns
        // Tier 3's "same tool called >= 3 times" gate into
        // dead code.
        //
        // This MUST sit BEFORE the phase-tracker early-return
        // below: the memory layer must not depend on a phase
        // tracker being installed.
        if (memoryLifecycle != null) {
            try {
                memoryLifecycle.onToolCall(toolName);
            } catch (Throwable t) {
                LOG.debug("memory lifecycle tool-call forward failed for {}: {}", toolName, t.toString());
            }
        }
        if (phaseTracker == null) return;
        if (phaseTracker.currentPhase() == null || phaseTracker.currentPhase().isEmpty()) {
            // Defensive: belt-and-suspenders for tests
            // that build an engine with a phase tracker
            // but no default phase.
            phaseTracker.setPhase(org.aethercode.hooks.builtin.PhaseTracker.DEFAULT_PHASE);
        }
        phaseTracker.recordToolCall(toolName, costUsd);
        // Phase auto-inference — if the user didn't
        // explicitly call setPhase, the tool name is
        // the strongest signal. We do NOT auto-promote
        // across canonical phases here (e.g. a write
        // tool during "explore" still increments the
        // explore bucket) — the user / model
        // explicitly transitions. We only set the
        // initial phase from the very first tool call.
        if (toolName != null) {
            // Single infer call: bucket the cost
            // against the inferred phase, but DON'T
            // switch active phase. This means a write
            // during explore still records as explore
            // (the active bucket). The model can call
            // setPhase via /phase when it's actually
            // moving to implement.
        }
    }
    /** multi-session manager (may be null). When
     *  set, the AetherCodeMethods RPCs route by
     *  sessionId to the engine registered for that
     *  session. */
    public org.aethercode.sdk.SessionManager sessionManager() { return sessionManager; }

    /** install (or replace) the SessionManager
     *  post-construction. Used by {@code DaemonRunner}
     *  when the engine was built without a manager
     *  (the default CLI flow) and the daemon needs
     *  to wire the manager around the existing
     *  engine. Replaces the previous
     *  constructor-only path; the field is now
     *  {@code volatile} to support this setter.
     *
     *  <p>Pass {@code null} to clear. The setter is
     *  idempotent: the same manager installed
     *  twice is a no-op. A different manager
     *  replaces the prior binding; existing
     *  {@code EngineHandle}s in the old manager
     *  are NOT migrated (callers that swap
     *  managers mid-flight own the migration). */
    public void setSessionManager(org.aethercode.sdk.SessionManager m) {
        this.sessionManager = m;
        LOG.info("SessionManager {} on engine {}",
                m == null ? "cleared" : "installed",
                appState().sessionId());
        // when a manager is installed after the engine
        // has already adopted a non-default sessionId (e.g. a
        // daemon restart that loaded an existing session via
        // the sidecar .cwd file), make sure the manager has
        // the current id registered. Without this the first
        // session-scoped RPC after startup (bindSessionCwd,
        // setModel, ...) would fail with "no engine for
        // sessionId: <id>" because the manager only knew
        // "default" + the engine's pre-load UUID.
        if (m != null) {
            syncSessionManagerRegistration();
        }
    }

    /** make sure the {@link SessionManager} (when
     *  installed) knows this engine under the engine's
     *  current {@code appState.sessionId()}.
     *
     *  <p>The manager is keyed by sessionId. The daemon
     *  registers the engine under "default" and the
     *  engine's startup UUID (see
     *  {@code DaemonRunner.buildSessionManager}). But
     *  {@link #createSession} and {@link #loadSession}
     *  replace {@code appState.sessionId()} with a fresh
     *  id from {@code SessionStore.newSessionId()} (a
     *  timestamp + short UUID, e.g.
     *  {@code 2026-09-01T04-49-44.811597300Z_16c023b9})
     *  WITHOUT telling the manager. The renderer (desktop
     *  / TUI) learns the new id from the
     *  {@code createSession} response or the
     *  {@code transcript_event(sync)} push, then sends
     *  subsequent RPCs (bindSessionCwd, setModel, ...)
     *  with that id — and the manager's
     *  {@code get(newId)} returns null.
     *
     *  <p>Calling {@code registerExisting(newId, this)} is
     *  safe because the manager's
     *  {@code registerExisting} is idempotent: it returns
     *  {@code null} when the id is already registered and
     *  leaves the existing handle intact. So calling this
     *  helper on every session swap is a cheap no-op for
     *  the no-change case and fixes the routing for the
     *  real one.
     *
     *  <p>Silently no-ops when the manager isn't installed
     *  (the legacy single-engine path), when the session
     *  id is null/blank, or when {@code registerExisting}
     *  itself throws (logged at WARN — a stale manager
     *  is a recoverable condition, not a crash). */
    private void syncSessionManagerRegistration() {
        org.aethercode.sdk.SessionManager m = this.sessionManager;
        if (m == null) return;
        String sid;
        try {
            sid = appState().sessionId();
        } catch (Throwable t) {
            LOG.warn("R178: cannot read sessionId for re-register: {}", t.getMessage());
            return;
        }
        if (sid == null || sid.isBlank()) return;
        try {
            m.registerExisting(sid, this);
        } catch (Throwable t) {
            // registerExisting throws on MAX_SESSIONS, but
            // returns null on the "already registered" case
            // so we won't see a duplicate-key error here.
            // Still, treat any throw as a soft warning —
            // routing a subsequent RPC through a stale
            // manager is recoverable (the caller will see
            // the "no engine" error and the user can retry).
            LOG.warn("R178: SessionManager re-register({}) failed: {}",
                    sid, t.getMessage());
        }
    }

    /** the in-memory skill registry, or {@code null} when
     *  the engine was built without skill discovery. */
    public org.aethercode.core.skill.SkillRegistry skillRegistry() { return skillRegistry; }
    /** the in-memory agent registry, or {@code null} when
     *  the engine was built without agent discovery. */
    public org.aethercode.core.agent.AgentRegistry agentRegistry() { return agentRegistry; }

    /** R379: mark an agent as the DEFAULT agent and make it real.
     *
     *  <p>The marker alone would be a fake success — a toast the user
     *  sees and nothing the model ever hears. So the default agent's
     *  body is rendered into a system-prompt block and installed on
     *  the live {@link QueryEngine}: from the next turn on, the model
     *  is instructed by the agent the user picked.
     *
     *  <p>A null / blank name clears the default (and the block).
     *
     *  @return the RESOLVED default agent name, or "" when cleared. */
    public String setDefaultAgent(String name) throws java.io.IOException {
        var reg = agentRegistry;
        if (reg == null) {
            throw new IllegalStateException(
                    "agentsDir is not wired — start the daemon with --agents-dir");
        }
        reg.setDefaultAgent(name);
        String resolved = reg.defaultAgent().orElse("");
        String block = resolved.isEmpty() ? "" : reg.renderSystemPromptBlock(resolved).orElse("");
        if (queryEngine != null) {
            queryEngine.setDefaultAgentBlock(block);
        }
        LOG.info("default agent set to {} (block {} chars)", resolved, block.length());
        return resolved;
    }
    /** list available skills, in alphabetical order. Returns
     *  an empty list when no registry is wired (the daemon's
     *  {@code listSkills} RPC translates the empty list to
     *  {@code {ok: true, skills: []}}). */
    public java.util.List<org.aethercode.core.skill.SkillRegistry.SkillMeta> listSkills() {
        return skillRegistry == null ? java.util.List.of() : skillRegistry.list();
    }
    /** full body of one skill. The {@code reloadSkills}
     *  RPC uses {@code listSkills()} metadata + this method to
     *  surface a skill to the LLM on demand. */
    public java.util.Optional<String> getSkillBody(String name) {
        return skillRegistry == null ? java.util.Optional.empty() : skillRegistry.getBody(name);
    }
    /** force a re-scan. Returns the new skill count. */
    public int reloadSkills() {
        return skillRegistry == null ? 0 : skillRegistry.reload();
    }
    /** prior round: the unified registry-reload service, or
     *  {@code null} when the engine was built without one
     *  (unit tests + the stdio daemon path that doesn't
     *  have a watch thread). The CLI / DaemonRunner wire
     *  this at startup; the daemon's {@code reloadRegistries}
     *  RPC delegates to it. */
    public org.aethercode.core.registry.RegistryReloadService registryReloadService() {
        return registryReloadService;
    }
    /** prior round: install the registry-reload service. The
     *  CLI's Main + DaemonRunner call this after building
     *  the engine so the file watcher is running before
     *  the first user command. Subsequent calls are no-ops
     *  (a second service would orphan the first watcher
     *  thread — callers should set it once). */
    public void registryReloadService(org.aethercode.core.registry.RegistryReloadService svc) {
        if (this.registryReloadService != null && this.registryReloadService != svc) {
            try { this.registryReloadService.close(); } catch (Exception ignore) {}
        }
        this.registryReloadService = svc;
    }
    /** the live MCP manager, or {@code null} when
     *  the engine was built without MCP support (unit
     *  tests, the stdio daemon that doesn't have any
     *  MCP config to load). The daemon's
     *  {@code reloadRegistries} RPC delegates the
     *  {@code MCP} kind to {@link org.aethercode.mcp.McpManager#reload}. */
    public org.aethercode.mcp.McpManager mcpManager() { return mcpManager; }
    /** install the MCP manager. The CLI / DaemonRunner
     *  call this after building the engine so the file
     *  watcher's reload trigger has a manager to call. */
    public void mcpManager(org.aethercode.mcp.McpManager m) {
        if (this.mcpManager != null && this.mcpManager != m) {
            try { this.mcpManager.closeAll(); } catch (Exception ignore) {}
        }
        this.mcpManager = m;
    }
    /** atomic MCP tool swap. Called by the
     *  reload handler after {@code McpManager.reload()}
     *  produces a new tools list. The swap removes the
     *  previously-installed MCP tools and installs the
     *  new ones; built-in tools are left alone. */
    public java.util.List<org.aethercode.core.tool.Tool> replaceMcpTools(
            java.util.List<org.aethercode.core.tool.Tool> fresh) {
        return appState.replaceMcpTools(fresh);
    }
    /** list available Mavis agents, in alphabetical order. */
    public java.util.List<org.aethercode.core.agent.AgentRegistry.AgentMeta> listAgents() {
        return agentRegistry == null ? java.util.List.of() : agentRegistry.list();
    }
    /** full body of one agent. */
    public java.util.Optional<String> getAgentBody(String name) {
        return agentRegistry == null ? java.util.Optional.empty() : agentRegistry.getBody(name);
    }
    /** full metadata for one agent (body +
     *  frontmatter fields, including the {@code model:}
     *  field the workflow executor uses to pick a
     *  per-agent ChatClient for child sessions). */
    public java.util.Optional<org.aethercode.core.agent.AgentRegistry.AgentMeta> getAgentMeta(String name) {
        return agentRegistry == null ? java.util.Optional.empty() : agentRegistry.getMeta(name);
    }

    /** the concurrency controller, or {@code null} when
     *  the engine was built without one. The controller is the
     *  source of truth for memory stats, throttle state, and
     *  in-flight counters. */
    public org.aethercode.core.concurrency.ConcurrencyController concurrencyController() { return concurrencyController; }
    /** live engine stats. The daemon's {@code getEngineStats}
     *  RPC returns this so the desktop can show a memory badge
     *  and a throttle pill. Cheap; safe to call from any thread. */
    public org.aethercode.core.concurrency.EngineStats getEngineStats() {
        return concurrencyController == null
                ? new org.aethercode.core.concurrency.EngineStats(
                        0, Runtime.getRuntime().maxMemory(), 0,
                        0, 0, false, false,
                        0, 0, 0, 0, 0, 0,
                        "off", System.currentTimeMillis())
                : concurrencyController.snapshot();
    }
    /** switch the concurrency profile by name
     *  ({@code low}, {@code normal}, {@code high}). Unknown
     *  values are logged and ignored (the engine keeps its
     *  current profile). */
    public void setConcurrencyProfile(String name) {
        if (concurrencyController == null) return;
        concurrencyController.setProfileByName(name);
    }
    /** try to acquire a query slot, blocking if needed.
     *  Used by internal callers (workflow executor, skill /
     *  agent child sessions) that don't want the BACKPRESSURE
     *  semantics — they would rather queue. */
    public org.aethercode.core.concurrency.ConcurrencyController.Lease acquireQuerySlot() {
        if (concurrencyController == null) return null;
        return concurrencyController.tryAcquireQuery();
    }
    /** the underlying QueryEngine, for callers (TUI / agent
     *  switcher) that need to mutate the per-turn state. Most
     *  consumers should use {@link #query(String)} and not poke at
     *  the engine directly. */
    public org.aethercode.core.engine.QueryEngine queryEngine() { return queryEngine; }
    /** the loop detector for the current user query, or
     *  {@code null} if no query is in flight (or the detector
     *  was disabled via {@code setLoopDetector(-1, -1)}). The
     *  detector is rebuilt on every {@code query()} call, so
     *  callers that hold a reference to it should re-read it
     *  on each new run. The {@code loopAck} RPC uses this to
     *  reset the tier when the user clicks "Continue" in the
     *  LoopGuardBanner. May be null between queries — the RPC
     *  handler treats that as a no-op (returns {@code ok=true}
     *  with {@code tier=0}). */
    public org.aethercode.core.engine.ProgressLoopDetector currentLoopDetector() {
        return queryEngine == null ? null : queryEngine.currentLoopDetector();
    }
    public Compactor compactor() { return compactor; }

    /** R718-C: build a supplier that, on each compact call,
     *  walks the live transcript for the most-recent file
     *  paths the model has touched and emits a
     *  {@link org.aethercode.compact.AutoCompact.PostCompactContext}
     *  carrying cwd / recent files / git status / active
     *  intent. The supplier is invoked ONCE per successful
     *  compact and is best-effort — null fields are dropped
     *  by the message builder.
     *
     *  <p>Recent-files heuristic: scan the most-recent 200
     *  messages, pick the unique {@code file_path} /
     *  {@code path} / {@code filepath} / {@code file} values
     *  from assistant tool_use blocks, keep the most recent
     *  first, dedupe, cap at 8. Cheap enough to run on every
     *  compact (the transcript is already small by the time
     *  L5 fires). */
    private java.util.function.Supplier<org.aethercode.compact.AutoCompact.PostCompactContext>
            postCompactContextSupplier() {
        return () -> {
            String cwd = (appState != null && appState.cwd() != null)
                    ? appState.cwd().toString() : null;
            java.util.List<String> recent = collectRecentFiles(200, 8);
            String gitStatus = readGitStatusHead();
            String activeIntent = readActiveIntentHead();
            return new org.aethercode.compact.AutoCompact.PostCompactContext(
                    cwd, recent, gitStatus, activeIntent);
        };
    }

    private java.util.List<String> collectRecentFiles(int maxMessages, int maxFiles) {
        if (appState == null) return java.util.List.of();
        java.util.List<org.aethercode.core.message.Message> transcript =
                appState.transcript();
        if (transcript == null || transcript.isEmpty()) return java.util.List.of();
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        int from = Math.max(0, transcript.size() - maxMessages);
        for (int i = transcript.size() - 1; i >= from && out.size() < maxFiles; i--) {
            org.aethercode.core.message.Message m = transcript.get(i);
            if (m == null || m.content() == null) continue;
            for (org.aethercode.core.message.ContentBlock b : m.content()) {
                if (b instanceof org.aethercode.core.message.ContentBlock.ToolUseBlock tu) {
                    Object input = tu.input();
                    if (input instanceof java.util.Map<?, ?> mp) {
                        for (String k : new String[]{"file_path", "path", "filepath", "file"}) {
                            Object v = mp.get(k);
                            if (v instanceof String s && !s.isBlank()) {
                                out.add(s);
                                break;
                            }
                        }
                    }
                }
            }
        }
        return new java.util.ArrayList<>(out);
    }

    /** R718-C: best-effort git status. Reads
     *  {@code git status --short} from {@code appState.cwd()}.
     *  Returns null on any failure (not a git repo, no git
     *  binary, no cwd). The compact re-injection message
     *  silently omits the line when null. */
    private String readGitStatusHead() {
        if (appState == null || appState.cwd() == null) return null;
        try {
            java.io.File cwd = appState.cwd().toFile();
            if (!new java.io.File(cwd, ".git").exists()
                    && !new java.io.File(cwd, ".git").isDirectory()) {
                return null;
            }
            java.lang.ProcessBuilder pb = new java.lang.ProcessBuilder(
                    "git", "status", "--short")
                    .directory(cwd)
                    .redirectErrorStream(true);
            java.lang.Process p = pb.start();
            byte[] out = p.getInputStream().readAllBytes();
            p.waitFor(2, java.util.concurrent.TimeUnit.SECONDS);
            if (p.exitValue() != 0) return null;
            String s = new String(out, java.nio.charset.StandardCharsets.UTF_8).trim();
            if (s.isEmpty()) return "clean";
            // cap at 200 chars so a massive status output
            // doesn't blow up the re-injection message
            if (s.length() > 200) s = s.substring(0, 200) + "…";
            return s;
        } catch (Throwable t) {
            return null;
        }
    }

    /** R718-C: read the most-recent user-role message as
     *  the "active intent" hint. Best-effort — first 200
     *  chars of the tail user's prompt. Null when no user
     *  message exists in the most-recent 20. */
    private String readActiveIntentHead() {
        if (appState == null) return null;
        java.util.List<org.aethercode.core.message.Message> transcript =
                appState.transcript();
        if (transcript == null || transcript.isEmpty()) return null;
        for (int i = transcript.size() - 1; i >= 0
                && i >= transcript.size() - 20; i--) {
            org.aethercode.core.message.Message m = transcript.get(i);
            if (m == null) continue;
            if (m.role() != org.aethercode.core.message.Role.USER) continue;
            String text = m.textContent();
            if (text == null || text.isBlank()) continue;
            text = text.strip();
            if (text.length() > 200) text = text.substring(0, 200) + "…";
            return text;
        }
        return null;
    }

    /** run the pre-flight compact synchronously. The
     *  TUI's "Compaction Recommended" button calls this via the
     *  {@code compact} RPC. Returns true if a compact
     *  actually ran, false if it was a no-op (e.g.
     *  transcript is already under the threshold). */
    public boolean runPreFlightCompact() {
        // R720-trace: forced stderr. Same lesson as QueryEngine.
        System.err.println("R720-trace: AetherCodeEngine.runPreFlightCompact enter: "
                + "queryEngine=" + (queryEngine == null ? "null" : queryEngine.getClass().getSimpleName())
                + ", appState=" + (appState == null ? "null" : appState.sessionId())
                + ", transcriptSize=" + (appState == null ? 0 : appState.transcript().size()));
        if (queryEngine == null) return false;
        int before = appState == null ? 0 : appState.transcript().size();
        try {
            queryEngine.runPreFlightCompact();
        } catch (RuntimeException ex) {
            java.util.logging.Logger.getLogger(AetherCodeEngine.class.getName())
                    .warning("R145 runPreFlightCompact failed: " + ex.getMessage());
            return false;
        }
        int after = appState == null ? 0 : appState.transcript().size();
        System.err.println("R720-trace: AetherCodeEngine.runPreFlightCompact exit: "
                + "before=" + before + ", after=" + after + ", didCompact=" + (after < before));
        return after < before;
    }
    /** R419m: run a compaction NOW and report what actually
     *  happened. {@code force} skips the trigger band (the
     *  "compact now" button); without it the normal band
     *  decides.
     *
     *  <p>This is what the {@code compact/run} RPC calls, so the
     *  reply can carry real numbers instead of a fixed
     *  {@code {ok:true, layer:0, beforeTokens:0, afterTokens:0}}. */
    public org.aethercode.core.compact.CompactOutcome compactNow(boolean force) {
        if (queryEngine == null) {
            return org.aethercode.core.compact.CompactOutcome.skipped(
                    org.aethercode.core.compact.CompactOutcome.REASON_NO_COMPACTOR,
                    0, 0,
                    org.aethercode.core.compact.CompactOutcome.STRATEGY_NONE);
        }
        try {
            return queryEngine.compactNow(force);
        } catch (RuntimeException ex) {
            java.util.logging.Logger.getLogger(AetherCodeEngine.class.getName())
                    .warning("R419m compactNow failed: " + ex.getMessage());
            // ★ R480: A FAILURE IS NOT A DECLINE ★ the engine has
            // already published the failure as an event (see
            // QueryEngine.publishCompaction), so this reply must say
            // the same thing -- otherwise the history says "failed"
            // and the reply says "declined", and the two stories
            // disagree about the same attempt.
            return org.aethercode.core.compact.CompactOutcome.failed(
                    org.aethercode.core.compact.CompactOutcome.REASON_FAILED,
                    appState == null ? 0 : appState.transcript().size(), 0,
                    0L,
                    org.aethercode.core.compact.CompactOutcome.STRATEGY_NONE);
        }
    }

    /**
     * ★ R480: install the subscriber for the engine's compaction
     * events. ★
     *
     * <p>The daemon points this at the compact history, so the
     * AUTOMATIC pre-flight compaction lands in the same place as the
     * manual one.  Before this round the automatic compaction was
     * never announced at all, and the compact history only ever held
     * the compactions somebody asked for over RPC.
     *
     * @param hook the subscriber, or null to clear it
     */
    public void setOnCompaction(
            java.util.function.Consumer<org.aethercode.core.compact.CompactOutcome> hook) {
        if (queryEngine == null) return;
        queryEngine.setOnCompaction(hook);
    }

    /** per-process metrics collector. Returns counters and
     *  derived ratios (errorRate, cacheHitRate, etc.) for the
     *  current engine. */
    public org.aethercode.core.metrics.MetricsCollector metrics() { return metrics; }
    /** lightweight span recorder. Returns the most recent
     *  completed spans via {@code snapshot()}.
     *
     *  <p>★ R426: THE SPANS ARE OPENED BY THE RPC LAYER, NOT BY THE
     *  ENGINE ★ this javadoc used to claim that "the engine's
     *  query-loop wires {@code startSpan}/{@code endSpan} around each
     *  query and tool invocation", and that was **false**: the only
     *  production callers of {@code startSpan} / {@code startChildSpan}
     *  are in the protocol layer -- {@code AetherCodeMethods.query}
     *  opens the root span {@code "query"} and a {@code "tool.<name>"}
     *  child per tool call, and {@code EngineContinuationDispatcher}
     *  opens {@code "query.continuation"}.  The engine's own model
     *  call opens **no span at all**.
     *
     *  <p>★ WHY THE WRONG WORDING WAS WORTH FIXING ★ a span opened by
     *  the CONSUMER records "who asked for this call", not "what the
     *  engine did" ⇒ a direct SDK call (no RPC) produces no tree at
     *  all, and the model call is not on the tree.  A comment that
     *  says more than the code does is worse than no comment: it makes
     *  the next reader believe the engine is instrumented. */
    public org.aethercode.core.trace.TraceRecorder traces() { return traces; }
    /** per-session context window in tokens, set via the Builder. */
    public int contextWindow() { return appState.contextWindow(); }
    public CostTracker costTracker() { return costTracker; }

    /**
     * R419: account for a SUBAGENT's own model usage.
     *
     * <p>The multi-step subagent runs through the engine's turn loop,
     * so its usage is counted there. The single-shot subagent calls
     * the chat client directly — its {@code StreamEvent.Usage} used
     * to be dropped, so the tokens and the dollars of every
     * single-shot subagent were missing from the dashboard while the
     * run itself cost real money.
     *
     * <p>Mirrors what the turn loop does: tokens into the metrics
     * collector, the run into the cost tracker, and the dollar
     * amount into the metrics collector's cost counter.
     */
    @Override
    public void recordSubagentUsage(int inputTokens, int outputTokens) {
        if (inputTokens <= 0 && outputTokens <= 0) return;
        if (metrics != null) {
            metrics.addTokens(inputTokens, outputTokens);
        }
        if (costTracker != null) {
            try {
                String modelId = chatClient == null ? null : chatClient.modelId();
                costTracker.record(modelId,
                        new CostTracker.Usage(inputTokens, outputTokens));
                if (metrics != null && modelId != null) {
                    metrics.addCostUsd(costTracker.costFor(modelId, inputTokens, outputTokens));
                }
            } catch (Throwable t) {
                // accounting must never break the subagent's result.
                LOG.warn("failed to record subagent usage: {}", t.toString());
            }
        }
    }
    /** per-session tool-call counters and
     *  state. Reset on every {@code loadSession}
     *  / {@code createSession}. The {@code summary}
     *  RPC exposes {@link SessionStats#toWireSnapshot()}
     *  to the TUI. */
    public SessionStats sessionStats() { return sessionStats; }

    /**
     * record that a TUI / supervisor successfully pinged
     * this engine. The engineHealth RPC surfaces this so a UI
     * can show "last ping 3s ago" and detect a frozen TUI even
     * when the engine is otherwise healthy. Idempotent.
     */
    public void recordPing() { this.lastPingAtMs = System.currentTimeMillis(); }

    /**
     * wall-clock millis when {@link #recordPing()} was
     * last called, or 0 if no ping has been received since the
     * engine started.
     */
    public long lastPingAtMs() { return lastPingAtMs; }

    /**
     * record an exception that the engine caught and
     * surfaced. Wraps {@link SessionStats#recordError(Throwable)}
     * so the engineHealth RPC can show "last error 2 minutes ago"
     * and the user can debug a stuck / failing session.
     */
    public void recordError(Throwable t) { sessionStats.recordError(t); }

    /** run a single query in a fresh child session. The
     *  parent session's transcript is untouched — the child
     *  lives on its own (minted via {@link #createSession})
     *  and is deleted at the end of the call. Returns the
     *  child session's final assistant text, or throws
     *  {@link UnsupportedOperationException} when no
     *  {@code SessionStore} is wired (the child lives on
     *  disk — without a store, "child" is meaningless).
     *
     *  <p>Used by the workflow executor's {@code skill} and
     *  {@code agent} step types. prior round was a stub; R106 wires
     *  the real call. The full streaming version (so the
     *  desktop can watch a skill run in real time) is R106+.
     *
     *  <p>The {@code prompt} is prefixed with a system note
     *  that tags it as a skill/agent invocation. The model
     *  sees the note in the system prompt and behaves
     *  accordingly. A real skill loader would replace this
     *  with the skill's full instructions; the placeholder
     *  is good enough for R106's smoke test. */
    /** prior round: run a query on a child session.
     *  The child session has its own transcript file
     *  (created via {@link #createSession}); the parent's
     *  state is restored on exit. The returned String is
     *  the captured assistant text (concatenation of all
     *  {@code text_delta} events).
     *
     *  <p>This overload does NOT forward the
     *  {@code StreamEvent}s to any external sink — the
     *  caller's only view of the child's output is the
     *  returned text. Use the four-arg overload
     *  (with {@code eventSink}) when the caller wants
     *  the events to flow back (e.g. for a workflow
     *  progress bar that shows what the child is doing
     *  in real time). */
    public String queryInChildSession(String parentSessionId, String kind, String name, String prompt) throws java.io.IOException {
        return queryInChildSession(parentSessionId, kind, name, prompt, ev -> { /* no-op sink */ }, null);
    }

    /** run a query on a child session AND
     *  forward every {@code StreamEvent} to the
     *  {@code eventSink} so the caller can render the
     *  child's progress in real time. The captured
     *  assistant text is still returned (same shape as
     *  the three-arg overload) so the
     *  {@code WorkflowExecutor}'s {@code SkillInvoker}
     *  hook can use it as the step's {@code stdout}.
     *
     *  <p>The {@code eventSink} runs on the call
     *  thread (the one that called
     *  {@code queryInChildSession}). The
     *  {@code WorkflowExecutor} passes its own
     *  workflow-wide sink, so the events fan out to
     *  every WS client that subscribed to the
     *  workflow. The sink is best-effort — a
     *  misbehaving consumer (e.g. a network blip on
     *  the broadcast notifier) doesn't break the
     *  child session; we wrap the sink.accept call in
     *  try/catch and log a debug line on failure. */
    public String queryInChildSession(String parentSessionId, String kind, String name, String prompt,
                                      java.util.function.Consumer<org.aethercode.core.stream.StreamEvent> eventSink) throws java.io.IOException {
        return queryInChildSession(parentSessionId, kind, name, prompt, eventSink, null);
    }

    /** child session with an explicit
     *  {@link ChatClient} override. Used by the
     *  workflow executor's {@code kind: agent} step
     *  when the named agent's frontmatter declares a
     *  {@code model:} field — the caller (the
     *  methods layer) builds a per-agent ChatClient
     *  from the {@link org.aethercode.core.providers.ProviderRegistry}
     *  and passes it here. The override is captured
     *  into the per-call query path; the engine's
     *  own {@code chatClient} field is NOT mutated,
     *  so a concurrent main-loop query on another
     *  thread still uses the default model. Pass
     *  {@code null} to use the engine's default —
     *  that's what the 3-arg and 5-arg overloads do.
     *  The captured text still flows back through
     *  the {@code eventSink}; the override only
     *  changes WHICH model the child session uses. */
    public String queryInChildSession(String parentSessionId, String kind, String name, String prompt,
                                      java.util.function.Consumer<org.aethercode.core.stream.StreamEvent> eventSink,
                                      ChatClient chatClientOverride) throws java.io.IOException {
        if (sessionStore == null) {
            throw new UnsupportedOperationException("SessionStore is not wired; child sessions need persistence");
        }
        if (kind == null || (!kind.equals("skill") && !kind.equals("agent"))) {
            throw new IllegalArgumentException("kind must be 'skill' or 'agent'");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name is required");
        }
        // 1. Save the parent's state so we can restore it.
        String savedSessionId = appState.sessionId();
        Transcript savedTranscript = currentTranscript;
        // 2. Mint a child session and switch to it. The new
        //    file is empty.
        String childId = createSession();
        try {
            // 3. Run the query. We pass the child session id
            //    as the active session; the QueryEngine
            //    appends to the listener's transcript (the
            //    child file) and streams events back through
            //    the regular path.
            //
            // build a per-child preamble that gives the
            // model the right context. For {@code kind=skill}
            // we look up the skill body and prepend it; for
            // {@code kind=agent} we look up the agent's
            // agent.md and prepend it. The skill registry
            // also renders an {@code <available_skills>} block
            // so the model knows the full set even when only
            // one skill is being run.
            String preamble = buildChildPreamble(kind, name);
            String formatted = (preamble.isEmpty() ? "" : preamble + "\n\n---\n\n")
                    + "[Running as " + kind + " \"" + name + "\"]\n\n"
                    + (prompt == null ? "" : prompt);
            StringBuilder out = new StringBuilder();
            // pass the per-call chat client
            // override (null when the caller used one of
            // the simpler overloads) so the child
            // session uses the agent's frontmatter
            // model instead of the engine's default.
            try (java.util.stream.Stream<org.aethercode.core.stream.StreamEvent> stream = query(formatted, chatClientOverride)) {
                java.util.stream.StreamSupport.stream(stream.spliterator(), false)
                        .forEach(ev -> {
                            if (ev instanceof org.aethercode.core.stream.StreamEvent.TextDelta td) {
                                out.append(td.text());
                            }
                            // forward every event to
                            // the caller's sink. The
                            // WorkflowExecutor passes its own
                            // sink so the events fan out via
                            // the workflow's stream-event
                            // channel to every connected
                            // client. A misbehaving sink
                            // (e.g. broken WS) must not
                            // break the child session — wrap
                            // the accept call.
                            if (eventSink != null) {
                                try { eventSink.accept(ev); }
                                catch (Exception e) {
                                    LOG.debug("child session event sink threw: {}", e.getMessage());
                                }
                            }
                        });
            }
            return out.toString();
        } finally {
            // 4. Switch back to the parent. The child file
            //    is left on disk for the user to inspect via
            //    listSessions; a future R106+ could delete
            //    it here if the child is short-lived.
            appState.transcript().clear();
            for (Message m : savedTranscript.messages()) appState.transcript().add(m);
            currentTranscript = savedTranscript;
            appState.sessionId(savedSessionId);
            // R403: the checkpoint store followed the CHILD into
            // createSession(); it has to follow the parent back —
            // otherwise the parent's next checkpoint lands in the
            // child's directory.
            bindCheckpointDisk(savedSessionId);
        }
    }

    /** build the per-child system-prompt preamble. The
     *  child sees the full engine system prompt + this preamble,
     *  which tells it which skill/agent it is and gives it the
     *  relevant body. The skill registry's
     *  {@code <available_skills>} block is appended at the end so
     *  the model can pick the right skill to delegate to from
     *  inside the child session. */
    private String buildChildPreamble(String kind, String name) {
        StringBuilder sb = new StringBuilder();
        if ("skill".equals(kind)) {
            if (skillRegistry != null) {
                String body = skillRegistry.getBody(name).orElse(null);
                if (body != null && !body.isBlank()) {
                    sb.append("<skill name=\"").append(name).append("\">\n");
                    sb.append(body.strip());
                    sb.append("\n</skill>\n");
                }
            }
        } else if ("agent".equals(kind)) {
            if (agentRegistry != null) {
                String body = agentRegistry.getBody(name).orElse(null);
                if (body != null && !body.isBlank()) {
                    sb.append("<agent name=\"").append(name).append("\">\n");
                    sb.append(body.strip());
                    sb.append("\n</agent>\n");
                }
            }
        }
        // Always append the available skills block so the child
        // session can delegate further.
        if (skillRegistry != null) {
            String block = skillRegistry.renderSystemPromptBlock();
            if (!block.isEmpty()) sb.append(block);
        }
        return sb.toString();
    }

    /** the {@link SessionStore} wired at construction, or
     *  {@code null} if persistence is disabled. The daemon wires
     *  this on startup so its RPC layer can list/load/create/
     *  delete sessions. The CLI has used this since prior round. */
    public org.aethercode.core.transcript.SessionStore sessionStore() { return sessionStore; }

    /** install a {@link SessionStore} after construction.
     *  Used by the daemon (which builds the engine in
     *  {@code Main.buildEngine()} and then wires the store
     *  with the {@code AETHERCODE_SESSIONS_DIR} env var, or
     *  the default {@code <cwd>/.aethercode/sessions} fallback).
     *  Idempotent: a second call with the same store is a
     *  no-op; a second call with a different store throws
     *  (the engine has already attached a listener to the
     *  first one, so swapping mid-flight would leak). When
     *  the engine did not have a store at construction time,
     *  this also installs the listener and loads the current
     *  session's transcript. */
    public synchronized void setSessionStore(org.aethercode.core.transcript.SessionStore store) {
        if (store == null) {
            throw new IllegalArgumentException("store must not be null");
        }
        if (this.sessionStore == store) {
            LOG.debug("R148: setSessionStore — same instance, no-op");
            return;
        }
        if (this.sessionStore != null) {
            throw new IllegalStateException(
                    "R148: sessionStore is already wired (refusing to swap mid-flight). "
                            + "Use a fresh engine if you need a different store.");
        }
        this.sessionStore = store;
        // The constructor's wiring (attach listener +
        // load current transcript) is only run when the
        // builder supplied a store. We replicate that
        // here so a post-construction setSessionStore
        // gives the engine the same capabilities.
        attachSessionStore();
        // R403: the store arrived late, so the checkpoint store has to
        // be bound (and its history loaded) now.
        bindCheckpointDisk(appState.sessionId());
        LOG.info("R148: SessionStore wired post-construction: {} (active session: {})",
                store.dir(), appState.sessionId());
    }

    /** the {@link Transcript} currently being written to.
     *  {@code null} until the first {@link #loadSession} or
     *  {@link #createSession} call (or until the constructor
     *  auto-loads the current session). The desktop's
     *  {@code getState} RPC reads this to surface a session's
     *  message count. */
    public org.aethercode.core.transcript.Transcript currentTranscript() { return currentTranscript; }

    /** list all known sessions (most-recently-modified first).
     *  Empty list when no {@code SessionStore} is wired — matches
     *  the legacy {@code listSessions} behaviour so the frontend
     *  keeps working. */
    public java.util.List<org.aethercode.core.transcript.SessionStore.SessionInfo> listSessions() {
        if (sessionStore == null) return java.util.List.of();
        try { return sessionStore.list(); }
        catch (java.io.IOException e) {
            LOG.warn("listSessions failed: {}", e.getMessage());
            return java.util.List.of();
        }
    }

    /**
     * R398: record WHICH session the user is in, so a daemon
     * restart can put them back where they were.
     *
     * <p>WHY THIS IS ITS OWN FACT. The index already tracks
     * {@code last_used_at}, but that records the last time a session
     * was <em>written</em>, not the last time it was <em>opened</em>.
     * So "switch to an old session and read it" would still restore
     * the wrong one — the session that was written to most recently
     * is not necessarily the one the user is looking at.
     *
     * <p>WHY BOTH CALLERS. The engine's session id changes in two
     * places: {@link #loadSession} (the user picked an existing
     * session) and {@link #createSession} (the user hit "＋ New
     * Session"). Both are "the user is now in this session", and a
     * restore that covered only one of them would send the user back
     * to the wrong place after the other — the "＋" button is the
     * more common of the two.
     *
     * <p>Best-effort by contract: failing to record must never fail
     * the operation the user actually asked for (switching or
     * creating a session). The pointer is a convenience, not a
     * correctness requirement — the daemon falls back to its startup
     * session when the pointer is missing.
     */
    private void recordActiveSession(String sessionId) {
        if (sessionStore == null) return;
        try {
            sessionStore.markActive(sessionId);
        } catch (java.io.IOException ioe) {
            LOG.warn("R398: could not record the active session {}: {}", sessionId, ioe.getMessage());
        }
    }

    /** switch the engine to an existing session. The current
     *  session's transcript is closed (the on-disk file already
     *  has every message via the append listener) and the new
     *  session's file is loaded into {@code appState.transcript}.
     *  Returns the loaded transcript on success, or throws if
     *  the session can't be read. Callers (the daemon's
     *  {@code loadSession} RPC) should serialize the response
     *  back to the client. */
    public org.aethercode.core.transcript.Transcript loadSession(String sessionId) throws java.io.IOException {
        if (sessionStore == null) {
            throw new UnsupportedOperationException("SessionStore is not wired");
        }
        if (sessionId == null || sessionId.isBlank()) {
            throw new IllegalArgumentException("sessionId is required");
        }
        // The on-disk file is already up-to-date (every
        // appendMessage during the current session was mirrored
        // by the listener). Just close the current handle and
        // open the new one.
        Transcript loaded = sessionStore.loadOrCreate(sessionId);
        // Replace the in-memory transcript. We don't appendMessage
        // here — that would re-fire the listener and re-write the
        // same lines. Instead, we mutate the list directly. The
        // CopyOnWriteArrayList supports clear() + addAll() safely.
        appState.transcript().clear();
        for (Message m : loaded.messages()) appState.transcript().add(m);
        this.currentTranscript = loaded;
        // also update the appState's sessionId so the
        // engine reports the new session as "current". Without
        // this, listSessions() / getState() would always show
        // the engine's startup sessionId, which the user can't
        // ever escape.
        appState.sessionId(sessionId);
        // R412: THE VERDICT BELONGS TO THE SESSION THAT RAN THE TURN.
        //
        // ★ WHY THIS IS HERE ★ one engine serves MANY sessions: the
        // daemon registers this engine under the new id
        // (syncSessionManagerRegistration, below), so the AppState —
        // and with it the verdict — is shared across the sessions this
        // engine has served. The verdict it still carries belongs to
        // the PREVIOUS session's turn.
        //
        // The desktop clears the chip on a session switch — and the very
        // next poll (every 15 s) would bring the old verdict straight
        // back, so the leak has to be closed HERE, not in the renderer.
        //
        // ★ AND WHY THE PROFILE IS DELIBERATELY NOT CLEARED ★
        // activeProfile is not only a display fact: the subagent path
        // prunes the CHILD's tool pool with it, so a running read-only
        // parent must keep its restriction even when the user walks
        // away to another session. Clearing it here would let that
        // parent launder writes through a child — exactly the hole
        // R401 closed.
        //
        // The verdict is different: it is a statement about a turn, and
        // the newly-loaded session's last turn is one we do not know
        // (it was never persisted). "No verdict" is the honest answer;
        // the next turn in this session sets it again.
        appState.activeIntent(null);
        // R403: the checkpoints belong to a session, so switching
        // sessions switches the checkpoint store — and loads the new
        // session's points from disk.
        bindCheckpointDisk(sessionId);
        // R398: record WHICH session the user is in, so a daemon
        // restart can put them back where they were.
        recordActiveSession(sessionId);
        // R284: keep QueryEngine's snapshot attribution in
        // sync with the active session. Without this, the
        // next runPreFlightCompact would write a snapshot
        // under the OLD session id and the user would
        // never see it on the freshly-loaded session.
        if (this.queryEngine != null) {
            this.queryEngine.setSnapshotStore(
                    this.snapshotStore, sessionId);
        }
        // re-register the engine under the new id in
        // the SessionManager (when one is installed). The
        // manager was set up by the daemon under "default" +
        // the engine's startup UUID; loadSession swaps
        // appState.sessionId() to a different existing
        // session's id, so the manager's get(sessionId) would
        // return null until the next restart. See
        // createSession's matching R178 block for the full
        // story.
        syncSessionManagerRegistration();
        // reset per-session stats on a new session.
        // The same engine may serve many sessions; the
        // summary RPC must reflect only the current
        // session's activity. Wipe counters and bump
        // the new "started_at" timestamp.
        if (sessionStats != null) {
            sessionStats.reset();
        }
        LOG.info("loadSession: {} ({} messages)", sessionId, loaded.messages().size());
        // fan out a "sync" event with the entire loaded
        // transcript so the desktop's `transcript_event`
        // subscriber can rebuild its `messages` array without
        // a separate getTranscript round-trip. We snapshot
        // transcriptPush before the null-check so a
        // setTranscriptPush(null) racing the load doesn't NPE.
        // The try/catch around the consumer keeps a broken
        // network target from surfacing as an exception out
        // of loadSession (the on-disk swap already succeeded).
        var push = transcriptPush;
        if (push != null) {
            try {
                java.util.LinkedHashMap<String, Object> payload = new java.util.LinkedHashMap<>();
                payload.put("action", "sync");
                payload.put("sessionId", sessionId);
                java.util.List<java.util.Map<String, Object>> msgs = new java.util.ArrayList<>(loaded.messages().size());
                for (Message m : loaded.messages()) msgs.add(m.toMap());
                payload.put("messages", msgs);
                push.accept(payload);
            } catch (Exception e) {
                LOG.debug("transcript push (sync) failed: {}", e.getMessage());
            }
        }
        return loaded;
    }

    /** R379: roll the conversation back to an earlier user
     *  message. {@code target} is a 0-based index into the
     *  sequence of USER messages: target 0 keeps the first user
     *  message and drops everything after it (i.e. the answer to
     *  that question), target 1 keeps the first two, and so on.
     *  This mirrors the "restore to this message" semantics of
     *  Claude Code — the user message the user picked is KEPT, the
     *  assistant's answer to it is NOT.
     *
     *  <p>The in-memory transcript AND the on-disk JSONL are
     *  truncated together: a file that still held the dropped
     *  messages would resurrect them on the next
     *  {@code loadSession}. The renderer is told about the change
     *  through the same {@code transcript_push} channel
     *  {@code loadSession} uses, so it rebuilds rather than
     *  guessing.
     *
     *  @throws IllegalArgumentException when no such user message
     *     exists. */
    public java.util.Map<String, Object> rewind(int target) throws java.io.IOException {
        if (target < 0) {
            throw new IllegalArgumentException("target must be >= 0, got " + target);
        }
        java.util.List<org.aethercode.core.message.Message> t = appState.transcript();
        int userIdx = -1;
        int seen = 0;
        for (int i = 0; i < t.size(); i++) {
            if (t.get(i).role() == org.aethercode.core.message.Role.USER) {
                if (seen == target) { userIdx = i; break; }
                seen++;
            }
        }
        if (userIdx < 0) {
            throw new IllegalArgumentException(
                    "no user message at index " + target + " (transcript has "
                    + seen + " user message(s))");
        }
        int keep = userIdx + 1;
        java.util.List<org.aethercode.core.message.Message> kept =
                new java.util.ArrayList<>(t.subList(0, keep));
        int removed = appState.truncateTranscript(keep);
        Transcript onDisk = this.currentTranscript;
        if (onDisk != null) onDisk.truncateTo(keep);
        // tell the renderer the transcript changed shape
        var push = transcriptPush;
        if (push != null) {
            try {
                java.util.LinkedHashMap<String, Object> payload = new java.util.LinkedHashMap<>();
                payload.put("action", "sync");
                payload.put("sessionId", appState.sessionId());
                java.util.List<java.util.Map<String, Object>> msgs =
                        new java.util.ArrayList<>(kept.size());
                for (org.aethercode.core.message.Message m : kept) msgs.add(m.toMap());
                payload.put("messages", msgs);
                push.accept(payload);
            } catch (Exception e) {
                LOG.debug("transcript push (rewind) failed: {}", e.getMessage());
            }
        }
        LOG.info("rewind: target={} kept={} removed={}", target, keep, removed);
        java.util.Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("ok", true);
        out.put("target", target);
        out.put("kept", keep);
        out.put("removed", removed);
        out.put("transcriptSize", keep);
        return out;
    }

    /**
     * R388n: the CODE checkpoints — the files, at each user turn.
     *
     * <p>Claude Code's rewind menu offers "Restore code and
     * conversation" / "Restore conversation" / "Restore code". The
     * conversation half existed ({@link #rewind(int)}); the CODE half
     * did not, and the pre-existing {@code CheckpointStore} was dead
     * code that stored messages and no files.
     *
     * <p>So the engine keeps a {@link org.aethercode.core.transcript.CodeCheckpointStore}
     * and exposes it. The checkpoints are DERIVED from the transcript's
     * tool calls — the files the session wrote — so there is no second
     * bookkeeping path that could disagree with what actually happened.
     */
    private volatile org.aethercode.core.transcript.CodeCheckpointStore codeCheckpoints =
            new org.aethercode.core.transcript.CodeCheckpointStore();

    /**
     * R403: point the checkpoint store at a SESSION's directory on disk.
     *
     * <p>★ WHY THE STORE IS RE-BOUND ★ Checkpoints belong to a session
     * — the directory is {@code <sessionsDir>/<sessionId>/checkpoints/} —
     * and the engine's session id CHANGES when the user switches
     * sessions ({@link #loadSession}) or starts a new one
     * ({@link #createSession}). So the store has to follow.
     *
     * <p>★ AND THE OLD SESSION'S POINTS ARE DROPPED ★ They belong to a
     * different conversation; showing them next to the new session's
     * points would offer the user a "rewind to point 3" that lands in
     * another conversation.
     *
     * <p>★ AND THE NEW SESSION'S POINTS ARE LOADED ★ This is the whole
     * point of R403: a daemon restart must not erase the history.
     *
     * @param sessionId the session whose directory to bind to
     */
    private void bindCheckpointDisk(String sessionId) {
        if (sessionStore == null || sessionId == null || sessionId.isBlank()) {
            // No store wired ⇒ no persistence. Keep the in-memory store.
            return;
        }
        java.nio.file.Path dir = sessionStore.dir()
                .resolve(sessionId)
                .resolve(org.aethercode.core.transcript.CheckpointDiskStore.DIR_NAME);
        var current = codeCheckpoints;
        if (current.disk() != null && dir.equals(current.disk().dir())) {
            // Already bound to this session — nothing to do. (This is
            // the common case: the turn-boundary hook fires on every
            // turn.)
            return;
        }
        var fresh = new org.aethercode.core.transcript.CodeCheckpointStore(dir);
        int loaded = fresh.loadFromDisk();
        codeCheckpoints = fresh;
        LOG.info("R403: checkpoint store bound to {} ({} point(s) loaded from disk)",
                dir, loaded);
    }

    /**
     * R403: the directory this session's checkpoints live in, or null when
     * persistence is off. Exposed so the delete path can clean it up.
     */
    private java.nio.file.Path checkpointDiskDir(String sessionId) {
        if (sessionStore == null || sessionId == null || sessionId.isBlank()) return null;
        return sessionStore.dir()
                .resolve(sessionId)
                .resolve(org.aethercode.core.transcript.CheckpointDiskStore.DIR_NAME);
    }

    /**
     * R388n: the one-line label the checkpoint menu shows.
     *
     * <p>The prompt is truncated to a single line — a checkpoint row is
     * a menu entry, not a paragraph. A blank prompt (which happens when
     * a tool-only turn follows a decision) gets an explicit placeholder
     * rather than an empty row, because an empty row in a list of
     * checkpoints is indistinguishable from a broken one.
     */
    private static String summarizePrompt(String prompt) {
        if (prompt == null || prompt.isBlank()) return "(no prompt)";
        String oneLine = prompt.replace('\n', ' ').replace('\r', ' ').strip();
        if (oneLine.length() > 60) oneLine = oneLine.substring(0, 57) + "…";
        return oneLine;
    }

    /**
     * R388n: take a code checkpoint of the files the session has touched.
     *
     * <p>★ The ORDINAL is resolved with
     * {@link org.aethercode.core.transcript.CodeCheckpointStore#userTurnIndices}
     * — the SAME rule every consumer uses. ★
     *
     * <p>An earlier version derived the transcript index from the
     * ordinal directly (`transcriptIndex = userMessageIndex`). That
     * works only when every USER-role message is a real user turn —
     * and the engine writes compaction notices, session anchors and
     * controller prompts with {@code Role.USER} too. Under that rule a
     * "restore to turn 3" would land on a compaction notice, and the
     * feature would look like it worked while corrupting the
     * conversation.
     *
     * @param userMessageIndex the 0-based user-TURN ordinal
     * @return the checkpoint
     */
    public org.aethercode.core.transcript.CodeCheckpointStore.Checkpoint
            saveCodeCheckpoint(int userMessageIndex, String summary) {
        return saveCodeCheckpoint(userMessageIndex, summary,
                org.aethercode.core.transcript.CodeCheckpointStore.KIND_TURN);
    }

    /**
     * R403: take a code checkpoint of the files the session has touched.
     *
     * @param userMessageIndex the 0-based user-TURN ordinal
     * @param summary the one-line menu label
     * @param kind {@code "turn"} or {@code "cancel"}
     * @return the checkpoint
     */
    public org.aethercode.core.transcript.CodeCheckpointStore.Checkpoint
            saveCodeCheckpoint(int userMessageIndex, String summary, String kind) {
        java.util.List<org.aethercode.core.message.Message> t = appState.transcript();
        java.util.List<Integer> turns =
                org.aethercode.core.transcript.CodeCheckpointStore.userTurnIndices(t);
        // The turn that is STARTING is not in the transcript yet — it is
        // one past the last existing turn. Its transcript index is the
        // current transcript size.
        int transcriptIndex;
        if (userMessageIndex >= 0 && userMessageIndex < turns.size()) {
            transcriptIndex = turns.get(userMessageIndex);
        } else {
            transcriptIndex = t.size();
        }
        java.nio.file.Path cwd = appState.cwd();
        String id = "cp-" + userMessageIndex + "-" + System.currentTimeMillis();
        return codeCheckpoints.save(id, t, transcriptIndex, userMessageIndex, cwd,
                summary, kind);
    }

    /**
     * R403: mark WHERE a cancelled run stopped.
     *
     * <p>★ WHAT THIS POINT MEANS ★ Its files hold the HALF-FINISHED
     * state — the working tree as it was at the instant the user hit
     * stop — and its conversation boundary is the START of the cancelled
     * turn, because that turn never finished and its half-written
     * messages are not a conversation the model can continue from.
     *
     * <p>★ IT IS NOT "UNDO THIS TURN" ★ It records the scene where the
     * task stopped. Undoing the cancelled turn's partial work is the
     * PREVIOUS turn-boundary point's job, and that point has a known
     * gap (a file this turn CREATED is not in it). Saying otherwise
     * would be claiming a capability that does not exist.
     *
     * <p>★ THE FILES COME FROM THE TRANSCRIPT'S TOOL CALLS ★ The engine
     * appends the assistant message — which carries the tool_use blocks
     * — to the transcript BEFORE the tools run
     * ({@code QueryEngine.java:2740-2743}), so at cancel time the
     * transcript already names every file the session actually wrote.
     *
     * @param reason why the run was stopped (for the log)
     * @return the cancel point, or empty when there is no user turn to
     *         anchor it to
     */
    public java.util.Optional<org.aethercode.core.transcript.CodeCheckpointStore.Checkpoint>
            markCancelCheckpoint(String reason) {
        try {
            java.util.List<org.aethercode.core.message.Message> t = appState.transcript();
            java.util.List<Integer> turns =
                    org.aethercode.core.transcript.CodeCheckpointStore.userTurnIndices(t);
            if (turns.isEmpty()) {
                // No user turn yet ⇒ nothing to anchor the point to.
                return java.util.Optional.empty();
            }
            // ★ THE LAST USER TURN IS THE CANCELLED ONE ★ Its message is
            // already in the transcript (the engine appends it before the
            // turn starts), so the LAST real user turn is the one that
            // was interrupted.
            int ordinal = turns.size() - 1;
            int transcriptIndex = turns.get(ordinal);
            String id = "cp-cancel-" + System.currentTimeMillis();
            String summary = "(stopped here)";
            var cp = codeCheckpoints.save(id, t, transcriptIndex, ordinal,
                    appState.cwd(), summary,
                    org.aethercode.core.transcript.CodeCheckpointStore.KIND_CANCEL);
            LOG.info("R403: cancel point {} marked (turn {}, transcript index {}, reason={})",
                    id, ordinal, transcriptIndex, reason);
            return java.util.Optional.of(cp);
        } catch (RuntimeException e) {
            // A broken checkpoint must never break a cancel — the run is
            // already being stopped, and the user is waiting for the
            // stop to take effect.
            LOG.warn("R403: could not mark the cancel point: {}", e.getMessage());
            return java.util.Optional.empty();
        }
    }

    /**
     * R407: the recorder the write path reports to.
     *
     * <p>★ IT READS THE CURRENT STORE AT CALL TIME ★ the store is
     * REPLACED when the engine binds to a session (R403), so a recorder
     * that captured the store it was created with would keep reporting
     * into the PREVIOUS session's points. A lambda over the field
     * always answers with the store the engine is using now.
     *
     * <p>★ AND THE TRACKER IS READ AT CALL TIME TOO ★ this composite
     * used to capture {@code this.turnChanges} <b>as a value</b> while
     * the field initialisers ran — and a field declared LATER is still
     * null at that moment. The composite skips null parts, so the
     * tracker was silently never notified: the wiring looked complete
     * and the consistency check saw nothing. Reading the field inside
     * the lambda removes the ordering trap entirely.
     */
    private final org.aethercode.core.transcript.FileTouchRecorder fileTouchRecorder =
            org.aethercode.core.transcript.FileTouchRecorder.composite(
                    path -> this.codeCheckpoints.beforeWrite(path),
                    path -> this.turnChanges.beforeWrite(path),
                    // ★ R415: A TOOL WRITE INVALIDATES THE SHELL BASELINE ★
                    // the baseline is an index of the tree; a tool write
                    // changes the tree, so the next shell diff would blame
                    // the shell for the tool's change.
                    path -> this.shellWriteDetector.invalidate());

    /**
     * R415: what THIS TURN changed.
     *
     * <p>★ TWO CONSUMERS, ONE MOMENT ★ the checkpoint store remembers a
     * file for a rewind (the session's first touch); the turn tracker
     * remembers it for the consistency check (this turn's touch). Both
     * need the moment BEFORE the write, so they are combined into the one
     * recorder the write path carries.
     */
    private final org.aethercode.core.consistency.TurnChangeTracker turnChanges =
            new org.aethercode.core.consistency.TurnChangeTracker();

    /**
     * R415: the SHELL WRITE DETECTOR — the third write channel.
     *
     * <p>★ WHY IT IS SESSION-SCOPED ★ it holds the baseline index of the
     * tree and the changes this turn's commands made. Both are turn
     * state, so both die with the session.
     */
    private final org.aethercode.core.scope.ShellWriteDetector shellWriteDetector =
            new org.aethercode.core.scope.ShellWriteDetector();

    /**
     * R415: the shell write detector.
     *
     * @return the detector (the bash tool reads it out of the call context)
     */
    public org.aethercode.core.scope.ShellWriteDetector shellWriteDetector() {
        return shellWriteDetector;
    }

    /**
     * R415: the detector the BASH TOOL will actually find.
     *
     * <p>★ THE SEAT, NOT THE INSTANCE ★ the engine owns a detector and
     * installs it on the executor; the bash tool reads it out of the call
     * context. An engine that owns one but never installs it has a
     * detector that watches nothing — so the two are exposed separately
     * and a test can compare them.
     *
     * @return the detector on the executor (null when it was never installed)
     */
    public org.aethercode.core.scope.ShellWriteDetector shellWriteDetectorOnExecutor() {
        return this.streamingToolExecutor.shellWriteDetector();
    }

    /**
     * R419d: the chat client the TOOL EXECUTOR hands to tools that
     * need one.
     *
     * <p>Test + observability hook. After a model swap this MUST be
     * the CURRENT client: the executor used to keep the one it booted
     * with, so a single-shot subagent ran on the old model while its
     * usage was priced with the new model's rate.
     */
    public org.aethercode.core.llm.ChatClient chatClientOnExecutor() {
        return this.streamingToolExecutor == null
                ? null
                : this.streamingToolExecutor.chatClient();
    }

    /**
     * R415: the turn-change tracker.
     *
     * @return the tracker (the consistency check reads it at the end of a turn)
     */
    public org.aethercode.core.consistency.TurnChangeTracker turnChanges() {
        return turnChanges;
    }

    /**
     * R407: the recorder the write path reports to.
     *
     * @return the recorder (it always writes into the CURRENT store)
     */
    public org.aethercode.core.transcript.FileTouchRecorder fileTouchRecorder() {
        return fileTouchRecorder;
    }

    /**
     * R407: the recorder the WRITE PATH actually carries.
     *
     * <p>★ NOT THE FIELD — THE ONE THE EXECUTOR CARRIES ★ the wiring is
     * the part that can rot quietly: a recorder that exists but was never
     * installed leaves every rewind silently undoing nothing, and no
     * other test would notice.
     *
     * @return the recorder the executor carries, or null when the write
     *         path reports to nobody
     */
    public org.aethercode.core.transcript.FileTouchRecorder writePathRecorder() {
        return streamingToolExecutor.fileTouchRecorder();
    }

    /** R388n: every code checkpoint, in creation order. */
    public java.util.List<org.aethercode.core.transcript.CodeCheckpointStore.Checkpoint>
            codeCheckpoints() {
        return codeCheckpoints.list();
    }

    /**
     * R388s: what restoring each checkpoint would change, compared with
     * the files as they are NOW.
     *
     * <p>★ WHY THE DAEMON COMPUTES IT ★ The store holds BOTH sides of
     * the comparison — the snapshot it took at that point and the live
     * file — so it is the only place that can answer "what would
     * restoring this point undo?" The renderer cannot: it never had the
     * snapshot.
     *
     * <p>★ AND THE COUNTS ARE LINE COUNTS ★ A full diff needs a
     * line-matching algorithm, and a second implementation of one in a
     * second language is a second truth. The preview reports the honest,
     * computable fact: how many LINES differ between the snapshot and
     * the file now.
     *
     * @param checkpointId the checkpoint
     * @return the per-file preview, in the checkpoint's own order
     */
    public java.util.List<org.aethercode.core.transcript.CodeCheckpointStore.FilePreview>
            previewCodeCheckpoint(String checkpointId) {
        return codeCheckpoints.get(checkpointId)
                .map(codeCheckpoints::preview)
                .orElseGet(java.util.List::of);
    }

    /**
     * R388p: how many checkpoints have been EVICTED from the store.
     *
     * <p>★ WHY THE CALLER NEEDS THIS ★ The store is bounded (each
     * checkpoint holds a full copy of every touched file, so an
     * unbounded store is a quadratic memory leak). The eviction is
     * FIFO — the OLDEST goes first — so the rewind menu does not show
     * the session's whole history. A renderer that does not know this
     * would show a list that mysteriously starts at "point 40" and
     * look as though the daemon had lost the history.
     *
     * @return the number of checkpoints dropped so far
     */
    public long codeCheckpointsEvicted() {
        return codeCheckpoints.evictedCount();
    }

    /**
     * R388n: put the files back to a checkpoint's state.
     *
     * <p>Only the CODE is restored — the transcript is a separate
     * operation ({@link #restoreConversationTo(String)}), and the menu
     * offers them separately for exactly that reason.
     */
    public org.aethercode.core.transcript.CodeCheckpointStore.RestoreResult
            restoreCodeCheckpoint(String id) {
        return codeCheckpoints.get(id)
                .map(codeCheckpoints::restore)
                .orElseThrow(() -> new IllegalArgumentException("no such checkpoint: " + id));
    }

    /**
     * R388n: roll the CONVERSATION back to a checkpoint.
     *
     * <p>★ The checkpoint's OWN transcript index is the boundary. ★
     *
     * <p>The pre-existing {@link #rewind(int)} takes a user-message
     * ordinal and re-derives the transcript index by counting
     * {@code Role.USER} messages — which includes the side-notes the
     * engine writes. A checkpoint, by contrast, was taken at a known
     * transcript position. Re-deriving the position from an ordinal
     * would put the two out of step and land the rewind on a
     * different message than the menu said.
     *
     * <p>So the checkpoint path uses the recorded index, and the
     * legacy ordinal path keeps its own behaviour — two entry points,
     * each honest about what it means.
     *
     * @param checkpointId the checkpoint to roll back to
     * @return what happened
     */
    public java.util.Map<String, Object> restoreConversationTo(String checkpointId)
            throws java.io.IOException {
        org.aethercode.core.transcript.CodeCheckpointStore.Checkpoint cp = codeCheckpoints
                .get(checkpointId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "no such checkpoint: " + checkpointId));
        java.util.List<org.aethercode.core.message.Message> t = appState.transcript();
        // The checkpoint's index was the transcript size at the moment
        // the turn STARTED — so the prompt of that turn is at that
        // index. Rolling back keeps everything BEFORE it.
        int keep = Math.max(0, Math.min(cp.transcriptIndex(), t.size()));
        java.util.List<org.aethercode.core.message.Message> kept =
                new java.util.ArrayList<>(t.subList(0, keep));
        int removed = appState.truncateTranscript(keep);
        Transcript onDisk = this.currentTranscript;
        if (onDisk != null) onDisk.truncateTo(keep);
        var push = transcriptPush;
        if (push != null) {
            try {
                java.util.LinkedHashMap<String, Object> payload = new java.util.LinkedHashMap<>();
                payload.put("action", "sync");
                payload.put("sessionId", appState.sessionId());
                java.util.List<java.util.Map<String, Object>> msgs =
                        new java.util.ArrayList<>(kept.size());
                for (org.aethercode.core.message.Message m : kept) msgs.add(m.toMap());
                payload.put("messages", msgs);
                push.accept(payload);
            } catch (Exception e) {
                LOG.debug("transcript push (restoreConversationTo) failed: {}", e.getMessage());
            }
        }
        LOG.info("restoreConversationTo: checkpoint={} kept={} removed={}",
                checkpointId, keep, removed);
        java.util.Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("ok", true);
        out.put("checkpointId", checkpointId);
        out.put("kept", keep);
        out.put("removed", removed);
        out.put("transcriptSize", keep);
        return out;
    }

    /**
     * R388n: "summarize from here" — replace the conversation UP TO a
     * point with a summary of that conversation.
     *
     * <p>Claude Code's rewind menu offers "Summarize from here" and
     * "Summarize up to here". The daemon had NO summarisation of a
     * transcript PREFIX: the {@code summary} RPC is a task-stats
     * snapshot, and {@code compact} is the automatic, context-window-
     * gated compaction. Neither is the user's explicit request.
     *
     * <p>So this:
     *
     * <ol>
     *   <li>summarises the transcript UP TO the target (the messages
     *       before the Nth user message), unconditionally — the user
     *       asked, so the context-window gate does not apply;</li>
     *   <li>replaces that prefix with the summary;</li>
     *   <li>keeps everything AFTER the target — that is the
     *       "from here" part.</li>
     * </ol>
     *
     * <p>★ BOTH MODES SUMMARISE THE HEAD ★ "Summarize UP TO here" is
     * NOT the mirror image of "from here": both summarise the part
     * BEFORE the point and keep the part after it. The only difference
     * is the BOUNDARY — {@code from} splits BEFORE the point's own
     * message (so that message survives) and {@code up_to} splits
     * AFTER it (so that message is folded into the summary).
     *
     * <p>★ THIS PARAGRAPH USED TO SAY THE OPPOSITE ★ it claimed the
     * summarised side was "flipped" and that {@code up_to} "keeps the
     * head". The implementation has never done that — see
     * {@code summarizeAtTranscriptIndex}, whose own comment says "the
     * head is what gets summarised; the tail is what survives". A
     * javadoc that describes the opposite of the code is worse than
     * no javadoc: it is the copy a reader trusts.
     *
     * @param target the 0-based user-message ordinal
     * @param keepAfter true = "summarize from here" (split BEFORE the
     *                  boundary message — it survives), false =
     *                  "summarize up to here" (split AFTER it — it is
     *                  summarised away)
     * @return a report: what was summarised, what was kept
     */
    public java.util.Map<String, Object> summarizeFrom(
            int target, boolean keepAfter) throws java.io.IOException {
        if (target < 0) {
            throw new IllegalArgumentException("target must be >= 0, got " + target);
        }
        java.util.List<org.aethercode.core.message.Message> t = appState.transcript();
        // The boundary: the index of the Nth REAL user turn. The rule
        // is shared with the checkpoint producer — the same helper —
        // so "summarise up to turn 3" and "restore to turn 3" land on
        // the SAME message.
        java.util.List<Integer> turns =
                org.aethercode.core.transcript.CodeCheckpointStore.userTurnIndices(t);
        if (target >= turns.size()) {
            throw new IllegalArgumentException(
                    "no user turn at index " + target + " (transcript has "
                    + turns.size() + " user turn(s))");
        }
        int userIdx = turns.get(target);
        return summarizeAtTranscriptIndex(userIdx, keepAfter, "target=" + target);
    }

    /**
     * R388n: summarise the conversation at a CHECKPOINT.
     *
     * <p>★ The checkpoint's own transcript index is the boundary. ★
     *
     * <p>Like {@link #restoreConversationTo(String)}, this uses the
     * recorded position rather than re-deriving one from an ordinal.
     * The menu says "summarise from checkpoint 3" — so the operation
     * must happen at checkpoint 3, not at whatever the Nth user turn
     * happens to be after a compaction notice shifted the numbering.
     *
     * @param checkpointId the checkpoint
     * @param keepAfter true = split BEFORE the boundary message (it
     *                  survives — "from here"), false = split AFTER it
     *                  (it is summarised away — "up to here"). BOTH
     *                  summarise the head and keep the tail.
     * @return what was summarised and what was kept
     */
    public java.util.Map<String, Object> summarizeAtCheckpoint(
            String checkpointId, boolean keepAfter) throws java.io.IOException {
        org.aethercode.core.transcript.CodeCheckpointStore.Checkpoint cp = codeCheckpoints
                .get(checkpointId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "no such checkpoint: " + checkpointId));
        return summarizeAtTranscriptIndex(cp.transcriptIndex(), keepAfter,
                "checkpoint=" + checkpointId);
    }

    /**
     * R388n: the summarisation primitive — split the transcript at a
     * transcript index, summarise the HEAD, keep the TAIL.
     *
     * <p>★ ONE implementation, three callers. ★
     *
     * <p>{@code summarizeFrom} (by ordinal), {@code summarizeAtCheckpoint}
     * (by checkpoint) and any future caller all go through here, so the
     * "which half is summarised" rule cannot differ between them.
     *
     * @param boundaryIndex the transcript index of the boundary message
     * @param keepAfter true = split BEFORE the boundary message (it
     *                  survives), false = split AFTER it (it is
     *                  summarised away). The head is summarised and
     *                  the tail survives in BOTH cases.
     * @param label a label for the log line
     */
    private java.util.Map<String, Object> summarizeAtTranscriptIndex(
            int boundaryIndex, boolean keepAfter, String label) throws java.io.IOException {
        java.util.List<org.aethercode.core.message.Message> t = appState.transcript();
        // The half to summarise: the HEAD — everything BEFORE the
        // boundary message ("from here", which keeps the boundary
        // message itself) or everything up to AND INCLUDING it ("up to
        // here", which folds it into the summary). The boundary
        // message is the ONLY difference between the two modes.
        int split = keepAfter ? boundaryIndex : boundaryIndex + 1;
        java.util.List<org.aethercode.core.message.Message> head =
                new java.util.ArrayList<>(t.subList(0, Math.max(0, Math.min(split, t.size()))));
        java.util.List<org.aethercode.core.message.Message> tail =
                new java.util.ArrayList<>(
                        t.subList(Math.max(0, Math.min(split, t.size())), t.size()));
        // The head is what gets summarised; the tail is what survives.
        // ("summarize from here" summarises the UP-TO part and keeps
        // the FROM part — the naming in the menu is about which end the
        // cursor is at, and the operation is the same.)
        if (head.isEmpty()) {
            throw new IllegalArgumentException(
                    "nothing to summarise at " + label + " (the head is empty)");
        }
        org.aethercode.core.compact.Compactor c = compactor();
        if (c == null) {
            throw new IllegalStateException("no compactor is wired — summarisation is unavailable");
        }
        java.util.List<org.aethercode.core.message.Message> summary =
                c.summarizeNow(head);
        if (summary == null || summary.isEmpty()) {
            throw new IllegalStateException(
                    "the summariser did not produce a summary — the conversation was NOT changed");
        }
        // Install: summary + tail.
        java.util.List<org.aethercode.core.message.Message> rebuilt =
                new java.util.ArrayList<>(summary.size() + tail.size());
        rebuilt.addAll(summary);
        rebuilt.addAll(tail);
        appState.transcript().clear();
        for (org.aethercode.core.message.Message m : rebuilt) appState.transcript().add(m);
        Transcript onDisk = this.currentTranscript;
        if (onDisk != null) onDisk.truncateTo(0);
        if (onDisk != null) {
            for (org.aethercode.core.message.Message m : rebuilt) onDisk.append(m);
        }
        // Tell the renderer the transcript changed shape.
        var push = transcriptPush;
        if (push != null) {
            try {
                java.util.LinkedHashMap<String, Object> payload = new java.util.LinkedHashMap<>();
                payload.put("action", "sync");
                payload.put("sessionId", appState.sessionId());
                java.util.List<java.util.Map<String, Object>> msgs =
                        new java.util.ArrayList<>(rebuilt.size());
                for (org.aethercode.core.message.Message m : rebuilt) msgs.add(m.toMap());
                payload.put("messages", msgs);
                push.accept(payload);
            } catch (Exception e) {
                LOG.debug("transcript push (summarizeFrom) failed: {}", e.getMessage());
            }
        }
        LOG.info("summarizeAt: {} keptAfter={} summarized={} kept={}",
                label, keepAfter, summary.size(), tail.size());
        java.util.Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("ok", true);
        out.put("target", boundaryIndex);
        out.put("summarized", summary.size());
        out.put("kept", tail.size());
        out.put("transcriptSize", rebuilt.size());
        return out;
    }

    /** mint a fresh session id and start an empty transcript
     *  in the store. The engine's in-memory transcript is
     *  cleared; subsequent appendMessages write to the new file.
     *  Returns the new session id. The daemon's {@code createSession}
     *  RPC hands this back to the frontend so the LeftPanel can
     *  show the new entry immediately. */
    public String createSession() throws java.io.IOException {
        if (sessionStore == null) {
            throw new UnsupportedOperationException("SessionStore is not wired");
        }
        return createSession(null);
    }

    /** prior round 1: create a session with a per-session cwd.
     *  When {@code cwd} is non-null, the new session's
     *  transcript file lives under
     *  {@code <memoryDir>/<sessionId>} AND a
     *  {@code .cwd} sidecar is written next to the
     *  transcript so a daemon restart can re-load the
     *  session with the right cwd. */
    public String createSession(String cwd) throws java.io.IOException {
        if (sessionStore == null) {
            throw new UnsupportedOperationException("SessionStore is not wired");
        }
        String newId = org.aethercode.core.transcript.SessionStore.newSessionId();
        Transcript empty = sessionStore.loadOrCreate(newId);
        // R361: persist the per-session cwd in BOTH the
        // legacy sidecar file (for backwards compat with older
        // daemons that read the sidecar) AND the SQLite
        // metadata index (the new authoritative source for
        // listSessions + ProjectGroupList). The dual-write
        // keeps a mixed-version fleet (R361 + R199-era
        // daemons) compatible during a phased rollout.
        String normalisedCwd = (cwd != null && !cwd.isBlank()) ? cwd : null;
        if (normalisedCwd != null) {
            java.nio.file.Path p = empty.file();
            if (p != null) {
                java.nio.file.Path cwdSidecar = p.getParent().resolve(newId + ".cwd");
                java.nio.file.Files.writeString(cwdSidecar, normalisedCwd);
            }
        }
        // R361: also upsert into SQLite so listSessions
        // (which reads SQLite, not the directory scan) sees
        // the new session immediately. Without this upsert,
        // the row only appears after the first message
        // lands and triggers the touch() path. The user
        // reported "clicked + New Session, the LeftPanel
        // doesn't show the new entry" — that was the gap.
        try {
            sessionStore.touch(newId, normalisedCwd, null, null, null, null, 0);
        } catch (java.io.IOException touchEx) {
            // touch() failure is non-fatal — the legacy
            // JSONL + sidecar path still works for older
            // readers. We log loudly so a broken DB
            // surfaces in the diagnostic log.
            LOG.warn("createSession({}): SessionStore.touch failed: {}", newId, touchEx.getMessage());
        }
        // materialise the empty file on disk so
        // listSessions surfaces the new session immediately.
        // Without this, the file only appears after the user
        // sends a message (when the listener's first append
        // creates it). The user-facing consequence is that
        // "+ New session" → the LeftPanel doesn't show the new
        // entry until the first message lands — which feels
        // like a missing row. Touching the file with a 0-byte
        // write fixes the UX at the cost of one empty file
        // per never-used session.
        java.nio.file.Path p = empty.file();
        if (p != null && !java.nio.file.Files.exists(p)) {
            java.nio.file.Files.createDirectories(p.getParent());
            java.nio.file.Files.createFile(p);
        }
        // Empty the in-memory transcript. No listener writes
        // happen here because the new file is empty.
        appState.transcript().clear();
        this.currentTranscript = empty;
        // also update the appState's sessionId so
        // the engine reports the new session as "current".
        // Without this, listSessions() / getState() / and the
        // prior round transcript_push payloads would always show the
        // old id, which the user can't ever escape.
        appState.sessionId(newId);
        // R403: a new session starts with its OWN checkpoint history —
        // the new session's directory, which is empty.
        bindCheckpointDisk(newId);
        // R398: record the new session as the active one — same
        // fact loadSession records, so a daemon restart puts the
        // user back in the session they just created.
        recordActiveSession(newId);
        // R284: keep QueryEngine's snapshot attribution in
        // sync with the freshly-minted session id so the
        // first compact on this session attributes its
        // snapshot correctly. The store itself is shared
        // across sessions (one flat dir on disk); only
        // the sessionId label changes.
        if (this.queryEngine != null) {
            this.queryEngine.setSnapshotStore(
                    this.snapshotStore, newId);
        }
        // also register the engine under the new id in
        // the SessionManager (when one is installed). The
        // manager was set up by the daemon under "default" +
        // the engine's startup UUID, but createSession
        // replaces appState.sessionId() with a fresh
        // SessionStore id, so the manager's get(newId) would
        // return null and bindSessionCwd / setModel would
        // fail with "no engine for sessionId: <newId>".
        syncSessionManagerRegistration();
        // reset per-session stats for a new session
        // (same reason as loadSession: the same engine may
        // serve many sessions; the summary RPC must reflect
        // only the current session's activity).
        if (sessionStats != null) {
            sessionStats.reset();
        }
        LOG.info("createSession: {}", newId);
        // fan out a "sync" event with the empty
        // transcript. Same try/catch discipline as
        // loadSession — a broken network target must not break
        // the on-disk swap. Without this push, the desktop's
        // `transcript_event` subscriber keeps the previous
        // session's messages in `state.messages` after the
        // user hits "+ New session", which would briefly show the
        // old conversation under the new session id.
        var push = transcriptPush;
        if (push != null) {
            try {
                java.util.LinkedHashMap<String, Object> payload = new java.util.LinkedHashMap<>();
                payload.put("action", "sync");
                payload.put("sessionId", newId);
                payload.put("messages", java.util.List.of());
                push.accept(payload);
            } catch (Exception e) {
                LOG.debug("transcript push (sync) failed: {}", e.getMessage());
            }
        }
        return newId;
    }

    /** delete a session from the store. The current session
     *  cannot be deleted (the user would need to switch first);
     *  attempting it throws. Other sessions are simply removed
     *  from the store's directory; their messages are not
     *  recoverable. */
    public boolean deleteSession(String sessionId) throws java.io.IOException {
        if (sessionStore == null) {
            throw new UnsupportedOperationException("SessionStore is not wired");
        }
        if (sessionId == null || sessionId.isBlank()) {
            throw new IllegalArgumentException("sessionId is required");
        }
        if (sessionId.equals(appState.sessionId())) {
            throw new IllegalStateException("cannot delete the active session; load another first");
        }
        boolean removed = sessionStore.delete(sessionId);
        // R403: the session's CHECKPOINTS go with it. Leaving the
        // code snapshots of a deleted session on disk is garbage that
        // the user cannot reach and cannot get rid of.
        java.nio.file.Path cpDir = checkpointDiskDir(sessionId);
        if (cpDir != null) {
            try {
                deleteRecursively(cpDir);
            } catch (java.io.IOException | RuntimeException e) {
                LOG.warn("R403: could not delete the checkpoints of {}: {}",
                        sessionId, e.getMessage());
            }
        }
        LOG.info("deleteSession: {} removed={}", sessionId, removed);
        return removed;
    }

    /** Delete a directory and everything under it. */
    private static void deleteRecursively(java.nio.file.Path root) throws java.io.IOException {
        if (!java.nio.file.Files.exists(root)) return;
        try (var stream = java.nio.file.Files.walk(root)) {
            stream.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try {
                    java.nio.file.Files.deleteIfExists(p);
                } catch (java.io.IOException ignored) { }
            });
        }
    }

    /**
     * change this engine's cwd. The session's
     * project-memory cache (the R127 {@code LayeredMemoryStore}
     * entry keyed by cwd) is NOT invalidated here — the
     * daemon's switchProject RPC invalidates it explicitly so
     * the in-flight call site can keep a reference to the
     * engine during the switch. Returns the previous cwd
     * (the engine never had a "no cwd" state, but returning
     * null if it did is a useful sanity check).
     *
     * <p>Concurrency: the engine is single-threaded for
     * {@code query} calls, so a mid-query switchProject would
     * either block on the engine's read lock or run after
     * the query completes. The setter is intentionally
     * not synchronised on the engine monitor because the
     * {@code appState.cwd} field is volatile — the happens-
     * before edge guarantees a query started after
     * {@code setCwd} returns sees the new value.
     */
    public java.nio.file.Path setCwd(java.nio.file.Path cwd) {
        if (cwd == null) throw new IllegalArgumentException("cwd is required");
        java.nio.file.Path normalised = cwd.toAbsolutePath().normalize();
        java.nio.file.Path prev = appState.cwd();
        appState.cwd(normalised);
        LOG.info("setCwd: {} -> {}", prev, normalised);
        // R361 Phase 2: keep the SQLite metadata's `cwd`
        // column in sync when the daemon's bindSessionCwd /
        // switchProject RPC re-binds a session to a new
        // project. The append-listener path (attachSessionStore
        // → onMessageAppend) only fires on the first user
        // message; before that, the per-session cwd would be
        // absent from the SQLite index even though the engine
        // has already been bound to the new project. Without
        // this touch, listByCwd() would silently mis-attribute
        // the session to the OLD cwd until the first message
        // arrived. byteDelta=0 here — this is a metadata-only
        // refresh, not a stats update.
        if (sessionStore != null) {
            try {
                String sid = appState.sessionId();
                if (sid != null) {
                    sessionStore.touch(sid, normalised.toString(),
                            null, null, null, null, 0);
                }
            } catch (java.io.IOException touchEx) {
                // non-fatal — the in-memory cwd is the
                // authoritative state for the engine's
                // own query path; SQLite is just the index
                // for listSessions / ProjectGroup. Log at
                // debug so a broken DB doesn't drown the
                // daemon log.
                LOG.debug("setCwd({}): SessionStore.touch failed: {}",
                        normalised, touchEx.getMessage());
            }
        }
        return prev;
    }

    /**
     * Publish the session transcript path to the tools.
     *
     * <p>The engine owns the store, so the engine is the one that knows
     * where a session's transcript lives — the directory is a daemon-level
     * fact and is NOT the session's cwd. A tool that re-derived the path
     * would look in the wrong place for every session whose cwd differs
     * from the daemon's launch directory.
     *
     * <p>R419c: this is its own method because the executor it touches
     * does not exist yet when the constructor calls
     * {@link #attachSessionStore()} — R419 had the call inline there, so
     * every engine built with a session store threw a
     * NullPointerException during construction. Safe to call more than
     * once; the setter is idempotent.
     */
    private void installTranscriptResolver() {
        if (this.streamingToolExecutor == null) return;
        this.streamingToolExecutor.withSessionTranscriptResolver(
                sid -> this.sessionStore == null ? null : this.sessionStore.pathFor(sid));
    }

    /** load the current session's transcript from the
     *  store, replacing any in-memory state. Called once at
     *  construction (after the optional {@code b.transcript}
     *  has been loaded into appState) and again from
     *  {@link #loadSession}. The listener is installed AFTER
     *  this returns so the initial load doesn't re-write every
     *  message. */
    private void attachSessionStore() {
        try {
            // ★ R419: publish the session transcript path to the tools.
            // The engine owns the store, so the engine is the one that
            // knows where a session's transcript lives — the directory
            // is a daemon-level fact and is NOT the session's cwd.
            // A tool that re-derived the path would look in the wrong
            // place for every session whose cwd differs from the
            // daemon's launch directory.
            //
            // R419c: the resolver installation lives in its own method
            // because this method is called by the CONSTRUCTOR — before
            // `streamingToolExecutor` exists. R419 had the call inline
            // here, so every engine built with a session store died with
            // a NullPointerException. The constructor now installs the
            // resolver right after the executor is built; calling it
            // here too keeps the post-construction path
            // (setSessionStore) self-contained.
            installTranscriptResolver();
            Transcript t = sessionStore.loadOrCreate(appState.sessionId());
            // materialise the session file on disk so
            // listSessions surfaces the engine's startup
            // session immediately. Without this, the file only
            // appears after the first user message — which
            // makes the engine's "current session" invisible
            // to the LeftPanel until the user types something.
            java.nio.file.Path p = t.file();
            if (p != null && !java.nio.file.Files.exists(p)) {
                java.nio.file.Files.createDirectories(p.getParent());
                java.nio.file.Files.createFile(p);
            }
            // If the store has fewer messages than the in-memory
            // transcript (e.g. the user passed a `b.transcript`
            // that was a snapshot from elsewhere), keep the
            // union. The store version is older; the in-memory
            // version is fresher (likely the CLI's resume path
            // loaded messages from a different location).
            // We just trust the in-memory state and replace the
            // store's view on the next append — i.e. the listener
            // is the source of truth going forward.
            if (t.messages().size() < appState.transcript().size()) {
                // Overwrite the on-disk file with the in-memory
                // transcript so future loads are consistent.
                overwriteTranscript(t, appState.transcript());
            } else if (t.messages().size() > appState.transcript().size()) {
                // The store is fresher. Replace in-memory.
                appState.transcript().clear();
                for (Message m : t.messages()) appState.transcript().add(m);
            }
            this.currentTranscript = t;
            // R390: register the session row NOW — with its cwd.
            //
            // The desktop's "+ New Session" goes through the
            // `createEngine` RPC, which builds a fresh engine for a
            // fresh session id. pre-R390 the row only appeared in the
            // SQLite index after the FIRST message landed (the
            // append listener's touch), so a session that had just
            // been created was invisible to `listSessions` — and
            // therefore invisible in the LeftPanel's project groups.
            // The SDK's own `createSession(cwd)` already did this
            // eager upsert (R361) precisely because of that gap, so
            // the eager touch is the ESTABLISHED behaviour on one path
            // and the createEngine path was the odd one out.
            //
            // The cwd is written here so the session is grouped under
            // the right project from its very first frame — the
            // "new session shows up under 未关联项目" symptom was a
            // missing cwd, not a missing row.
            try {
                String sid = appState.sessionId();
                if (sid != null) {
                    sessionStore.touch(sid,
                            appState.cwd() != null ? appState.cwd().toString() : null,
                            null, null, null, null, 0);
                }
            } catch (java.io.IOException touchEx) {
                // Non-fatal — the JSONL + sidecar path still works, and
                // the append listener will retry on the first message.
                LOG.debug("R390: attachSessionStore touch failed: {}", touchEx.getMessage());
            }
            // Install the listener that mirrors every new message
            // to the file. The listener holds a reference to the
            // current Transcript, so when loadSession swaps the
            // transcript, the new writes go to the new file.
            //
            // also fan out to the optional transcriptPush
            // consumer (the HTTP+WS daemon's broadcast notifier).
            // We snapshot transcriptPush into a local before the
            // null-check so a concurrent setTranscriptPush(null)
            // mid-fire doesn't NPE the engine's turn loop. A
            // misbehaving consumer is wrapped in try/catch —
            // a network blip on the WS side must not break
            // appendMessage.
            appState.onMessageAppend((msg) -> {
                Transcript cur = currentTranscript;
                if (cur != null) {
                    try { cur.append(msg); }
                    catch (java.io.IOException e) {
                        LOG.warn("failed to persist message to session file {}: {}",
                                cur.file(), e.getMessage());
                    }
                    // R361 Phase 2: keep the SQLite metadata
                    // in sync with the JSONL byte count so
                    // listSessions's size_bytes column is
                    // accurate (the renderer uses it for the
                    // "n msg" label via the sizeBytes / 800
                    // proxy). We delegate the per-message
                    // work to SessionStore.bumpStats via
                    // touch() so a single round-trip handles
                    // both metadata + stats. The cost is
                    // ~1ms per message (a SQLite update on
                    // an indexed PK) — fine for a chat-rate
                    // workload, far below the model latency.
                    try {
                        String sid = appState.sessionId();
                        if (sid != null) {
                            // R390: offer the message as the
                            // session's FIRST PROMPT. The store
                            // keeps the FIRST non-null value it is
                            // given (the SQLite upsert resolves it),
                            // so a later message can never rewrite
                            // the session's identity.
                            //
                            // Only USER-AUTHORED text qualifies: the
                            // engine writes user-role messages of
                            // its own (the R719 session anchor, the
                            // post-compact re-injection, the
                            // todo-continuation directive), and one
                            // of those becoming the session's title
                            // is exactly the bug this round fixes.
                            String firstPrompt = null;
                            if (org.aethercode.core.transcript.UserAuthoredText
                                    .isUserAuthored(msg)) {
                                String text = msg.textContent();
                                if (text != null && !text.isBlank()) {
                                    firstPrompt = text.length() > 2000
                                            ? text.substring(0, 2000) + "…"
                                            : text;
                                }
                            }
                            sessionStore.touch(sid, appState.cwd() != null
                                    ? appState.cwd().toString() : null,
                                    null, null, firstPrompt, null,
                                    approximateJsonlBytes(msg));
                        }
                    } catch (java.io.IOException bumpEx) {
                        LOG.debug("SessionStore.touch (append) failed: {}", bumpEx.getMessage());
                    }
                }
                var push = transcriptPush;
                if (push != null) {
                    try {
                        java.util.LinkedHashMap<String, Object> payload = new java.util.LinkedHashMap<>();
                        payload.put("action", "append");
                        payload.put("sessionId", appState.sessionId());
                        payload.put("message", msg.toMap());
                        push.accept(payload);
                    } catch (Exception e) {
                        LOG.debug("transcript push (append) failed: {}", e.getMessage());
                    }
                }
            });
            LOG.info("SessionStore wired: {} ({} messages on disk)",
                    appState.sessionId(), t.messages().size());
        } catch (java.io.IOException e) {
            LOG.warn("SessionStore attach failed: {}", e.getMessage());
        }
    }

    /** rewrite the on-disk transcript with the in-memory
     *  contents. Used when the in-memory transcript is fresher
     *  than the file (e.g. a CLI resume that loaded messages
     *  from another store). The file is truncated and re-written
     *  with one JSONL line per message. */
    private void overwriteTranscript(Transcript target, java.util.List<Message> messages) {
        try {
            java.nio.file.Path file = target.file();
            if (file == null) return;
            java.nio.file.Files.createDirectories(file.getParent());
            try (var writer = java.nio.file.Files.newBufferedWriter(file,
                    java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.TRUNCATE_EXISTING)) {
                for (Message m : messages) {
                    String line = serializeMessageForFile(m);
                    writer.write(line);
                    writer.write('\n');
                }
            }
        } catch (java.io.IOException e) {
            LOG.warn("overwriteTranscript failed: {}", e.getMessage());
        }
    }

    /** mirror of {@code Transcript.serialize} — write a
     *  single message as a JSONL line. Kept local to avoid
     *  exposing Transcript's private serializer. */
    private static String serializeMessageForFile(Message m) {
        try {
            com.fasterxml.jackson.databind.ObjectMapper m_ = new com.fasterxml.jackson.databind.ObjectMapper()
                    .registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule())
                    .findAndRegisterModules();
            java.util.LinkedHashMap<String, Object> out = new java.util.LinkedHashMap<>();
            out.put("id", m.id());
            out.put("role", m.role().name().toLowerCase());
            out.put("content", m.content());
            out.put("timestamp", m.timestamp().toString());
            out.put("metadata", m.metadata());
            return m_.writeValueAsString(out);
        } catch (Exception e) {
            throw new RuntimeException("failed to serialize message: " + e.getMessage(), e);
        }
    }

    /**
     * R361 Phase 2: estimate the on-disk byte cost of
     * appending {@code m} to the current session's
     * {@code <id>.jsonl}. We use the same ObjectMapper
     * shape that {@code Transcript.append} writes so the
     * {@code size_bytes} column in {@code sessions.db}
     * tracks the actual file size (modulo a 1-byte
     * newline that Transcript always appends). This is
     * called from the {@code onMessageAppend} listener
     * after {@link Transcript#append} returns, so the
     * cost is bounded — the engine has already paid for
     * the serialization once for the file write; we
     * re-use that result via {@link #serializeMessageForFile}
     * only when the listener is the one paying.
     *
     * <p>For an empty content block (a pure system
     * marker), the result is ~80 bytes — close enough to
     * the actual file delta that the renderer's
     * "n msg" badge stays meaningful.
     */
    private static long approximateJsonlBytes(Message m) {
        // reuse serializeMessageForFile's output length
        // + 1 byte for the trailing newline (Transcript
        // appends "\n" verbatim — see Transcript.java:67).
        // This is the cheapest approximation that's
        // still byte-accurate vs the real file size.
        try {
            return serializeMessageForFile(m).length() + 1L;
        } catch (Exception e) {
            return 80L; // sane fallback for the system-marker path
        }
    }

    /**
     * merge any project- or user-scope rules persisted on
     * disk into the in-memory allow list. We load from two
     * locations:
     *   1. {@code <cwd>/.aethercode/permissions.json} — the
     *      project scope. This file is the canonical record of
     *      what the user has decided to always allow inside this
     *      repo.
     *   2. {@code ~/.aethercode/permissions.json} — the user
     *      scope. Cross-project rules for the current OS user
     *      (e.g. "always allow npm install").
     *
     * <p>Existing in-memory allow rules (from settings.json) are
     * preserved; persisted rules are appended. If a persisted
     * rule's tool/prompt is already covered, the persisted one
     * is a duplicate — we don't deduplicate (the cost is small,
     * and deduping would risk hiding user intent).
     */
    private static void mergePersistedRules(SettingsPermissions perms) {
        java.util.List<java.nio.file.Path> files = java.util.List.of(
                PermissionDocument.projectDocument(
                        java.nio.file.Paths.get(System.getProperty("user.dir"))),
                PermissionDocument.userDocument(
                        java.nio.file.Paths.get(System.getProperty("user.home")))
        );
        java.util.List<Rule> appended = new java.util.ArrayList<>(perms.allow == null ? java.util.List.of() : perms.allow);
        String preset = null;
        for (var file : files) {
            if (file == null || !java.nio.file.Files.exists(file)) continue;
            try {
                String body = java.nio.file.Files.readString(file);
                PermissionDocument.Document doc = PermissionDocument.parse(body);
                appended.addAll(doc.rules());
                if (preset == null && doc.preset() != null && !doc.preset().isBlank()) {
                    preset = doc.preset();
                }
            } catch (Exception ex) {
                // Skip a malformed file rather than abort the
                // whole engine. The TUI can show the user a
                // warning toast if it wants.
                LOG.warn("R86: skipping malformed permissions file {}: {}",
                        file, ex.toString());
            }
        }
        perms.allow = appended;
        // R459: the preset's rules are a TEMPLATE -- derived from the
        // id every time, never written into the document's rules
        // array. That is what keeps the preset and the user's own
        // rules from overwriting each other, and why switching presets
        // cannot leave the old preset's rules behind.
        applyPresetRules(perms, preset);
    }

    /**
     * R459: add a preset's template rules to a policy's buckets.
     *
     * <p>The rules come from the CATALOGUE ({@link PermissionPresets}),
     * so there is one answer to "what does this preset do" and not one
     * per caller. An id the catalogue does not know is ignored (with a
     * warning) rather than guessed at.
     */
    private static void applyPresetRules(SettingsPermissions perms, String presetId) {
        if (presetId == null || presetId.isBlank()) return;
        if (PermissionPresets.byId(presetId).isEmpty()) {
            LOG.warn("R459: ignoring an unknown preset id in the policy document: {}", presetId);
            return;
        }
        java.util.List<Rule> allow = new java.util.ArrayList<>(perms.allow == null ? java.util.List.of() : perms.allow);
        java.util.List<Rule> deny  = new java.util.ArrayList<>(perms.deny  == null ? java.util.List.of() : perms.deny);
        for (Rule r : PermissionPresets.rulesFor(presetId)) {
            if ("deny".equals(PermissionPresets.decisionOf(r))) {
                deny.add(r);
            } else {
                allow.add(r);
            }
        }
        perms.allow = allow;
        perms.deny = deny;
    }

    /**
     * R459: apply a permission preset.
     *
     * <p>The DOCUMENT is the truth: the preset id is written into the
     * user-scope policy document -- keeping the rules the user has --
     * and the live policy is then re-derived from it. The preset's
     * rules are a template, so they are never written into the
     * document's rules array; that is why switching presets cannot
     * leave the old preset's rules behind, and why the user's own
     * "always allow" rules survive a preset change.
     *
     * <p>Before R459 {@code grants/setPreset} wrote the whole file
     * with one {@code Files.writeString}: choosing a preset erased
     * every "always allow" rule the user had, and nothing ever read
     * the preset back, so the preset had no effect either.
     */
    public java.util.Map<String, Object> applyPermissionPreset(String presetId) {
        if (PermissionPresets.byId(presetId).isEmpty()) {
            throw new IllegalArgumentException("unknown preset: " + presetId);
        }
        java.nio.file.Path file = PermissionDocument.userDocument(
                java.nio.file.Paths.get(System.getProperty("user.home")));
        if (file == null) {
            throw new IllegalStateException("no user home: the preset cannot be persisted");
        }
        try {
            PermissionDocument.writePreset(file, presetId);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("could not persist the preset: " + e.getMessage(), e);
        }
        // The live policy is a PROJECTION of the document: drop the
        // rules the previous preset installed (they carry the marker),
        // add this one's, and leave every other rule alone.
        if (!(this.policy instanceof ProjectPermissionPolicy ppp)) {
            throw new IllegalStateException("policy is " + this.policy.getClass().getSimpleName()
                    + ", not ProjectPermissionPolicy");
        }
        SettingsPermissions existing = ppp.rules();
        SettingsPermissions updated = new SettingsPermissions();
        updated.allow = withoutPresetRules(existing.allow);
        updated.deny  = withoutPresetRules(existing.deny);
        updated.ask   = withoutPresetRules(existing.ask);
        java.util.List<Rule> presetRules = PermissionPresets.rulesFor(presetId);
        for (Rule r : presetRules) {
            if ("deny".equals(PermissionPresets.decisionOf(r))) {
                updated.deny.add(r);
            } else {
                updated.allow.add(r);
            }
        }
        swapPolicy(ppp.withRules(updated));
        LOG.info("R459 permission preset applied: preset={} rules={}", presetId, presetRules.size());
        return java.util.Map.of("ok", Boolean.TRUE, "preset", presetId, "applied", presetRules.size());
    }

    /** Drop the rules a preset installed -- they carry the marker. */
    private static java.util.List<Rule> withoutPresetRules(java.util.List<Rule> rules) {
        java.util.List<Rule> out = new java.util.ArrayList<>();
        if (rules == null) return out;
        for (Rule r : rules) {
            if (!PermissionPresets.isPresetRule(r)) out.add(r);
        }
        return out;
    }

    @Override public String sessionId() { return appState.sessionId(); }
    @Override public List<Tool> tools() { return appState.toolPool(); }

    public void setPlanModeSuffix(String suffix) { this.planModeSuffix = suffix == null ? "" : suffix; }
    public String planModeSuffix() { return planModeSuffix; }

    /** install (or replace) the {@link org.aethercode.memory.MemoryLifecycle}.
     *  Idempotent: a second call with a null value is a no-op. The
     *  daemon uses this to wire the real lifecycle after the engine
     *  is built but before any query is issued. */
    public void setMemoryLifecycle(org.aethercode.memory.MemoryLifecycle lifecycle) {
        if (lifecycle == null) return;
        this.memoryLifecycle = lifecycle;
    }

    /** accessor for tests + the daemon shutdown path. */
    public org.aethercode.memory.MemoryLifecycle memoryLifecycle() { return memoryLifecycle; }

    /**
     * R419o (B5): install (or remove) the retrieval bandit.
     *
     * <p>Pass {@code null} to switch the bandit off — the recall path
     * then always uses the unified ranking. The daemon leaves it on;
     * tests that want a deterministic memory order turn it off.
     */
    public void setRetrievalBandit(org.aethercode.memory.RetrievalPolicyBandit bandit) {
        this.retrievalBandit = bandit;
    }

    /** R419o (B5): the installed retrieval bandit (may be null). */
    public org.aethercode.memory.RetrievalPolicyBandit retrievalBandit() { return retrievalBandit; }

    @Override
    public Stream<StreamEvent> query(String userInput) {
        return query(userInput, null);
    }

    /**
     * run a single user prompt with a per-call
     * {@link ChatClient} override. When {@code override}
     * is non-null the LLM stream + cost record for THIS
     * call use {@code override} instead of the engine's
     * default. The engine's {@code chatClient} field is
     * not mutated, so concurrent callers (a main-loop
     * query and a workflow executor's child session) do
     * not race on a shared field. The override is
     * captured into the per-call {@code effectiveChatClient}
     * local in {@link QueryEngine#query(String,
     * ChatClient)}. Pass {@code null} to use the engine's
     * default — that's what the 1-arg overload does.
     *
     * <p>R401: this is the MAIN (user) path. The prompt is
     * classified, a profile is selected (the user's override wins over
     * the classifier), and the tool pool is PRUNED to that profile
     * before the model ever sees the tool table.
     */
    public Stream<StreamEvent> query(String userInput, ChatClient override) {
        // R401: classify the user's prompt, resolve the posture, prune
        // the tool pool. The classification is deterministic (a rule
        // table) — no model call, no added latency.
        org.aethercode.core.intent.IntentClassifier.Intent intent =
                org.aethercode.core.intent.IntentClassifier.classify(userInput);
        org.aethercode.core.profile.Profile profile = resolveProfile(intent);
        java.util.List<org.aethercode.core.tool.Tool> pool =
                org.aethercode.core.profile.ProfileRegistry.prune(appState.toolPool(), profile);
        // Publish the RESOLVED profile on the session so a subagent
        // spawned by this turn inherits the restriction — a read-only
        // parent must not be able to launder a write through
        // `spawn_agent`.
        //
        // It is deliberately NOT cleared at the end of the turn: the
        // stream is lazy, so the "end of turn" is not observable from
        // here, and a stale profile only ever errs towards MORE
        // restriction. The next main turn overwrites it.
        appState.activeProfile(profile);
        // R412: publish the INTENT too, next to the profile. The
        // verdict used to travel only on the run_start event, so it was
        // visible only DURING a run — and a user who reloads the app
        // or switches sessions has no way to ask "what did the agent
        // think this turn was about?". Published here, it is readable
        // for as long as the session lives, and the wire can carry it
        // in the polled state.
        appState.activeIntent(intent);
        return queryInternal(userInput, override,
                new org.aethercode.core.intent.RunContext(intent, profile, pool));
    }

    /**
     * R401: the posture for this turn. The user's OVERRIDE wins over
     * the classifier's verdict — a mis-recognised prompt is corrected
     * by one click, not by a re-prompt.
     */
    private org.aethercode.core.profile.Profile resolveProfile(
            org.aethercode.core.intent.IntentClassifier.Intent intent) {
        String override = appState.profileOverride();
        if (override != null && !override.isBlank()) {
            org.aethercode.core.profile.Profile p =
                    org.aethercode.core.profile.ProfileRegistry.lookup(override);
            // An unknown name cannot happen (the RPC validates it), but
            // a stale one must not silently disable the pruning — fall
            // back to the classifier's verdict instead.
            if (p != null) return p;
        }
        // ★ R411: THE WHOLE VERDICT, NOT JUST THE KIND ★ the domain
        // axis picks the posture; the capability axis ("does this turn
        // ask for the working tree to change?") decides whether the
        // write channel is handed over. Passing only the kind would
        // drop the second axis — and a turn that has to land on disk
        // (a poem saved to a file) would be pruned back to read-only.
        return org.aethercode.core.profile.ProfileRegistry.forIntent(intent);
    }

    /**
     * run a query with an optional per-call tool pool
     * override. Used by {@code AgentTool} to scope a subagent's tool
     * set to a role preset (e.g. an {@code explore} agent can't call
     * {@code file_write}). {@code toolPoolOverride} may be
     * {@code null} or empty — both mean "use the engine's
     * default pool". The override is a superset/replacement,
     * not an additive filter.
     *
     * <p>R401: this is the SUBAGENT path, and it is deliberately
     * different from the 2-arg one. The "task" here was written by the
     * agent, not by the user, so classifying it would replace the
     * user's task with the agent's own words. No intent, no posture
     * directive.
     *
     * <p>What it DOES inherit is the parent's RESTRICTION: the pool is
     * pruned by the parent turn's profile, so a read-only parent cannot
     * hand a write-capable pool to its child.
     *
     * <p>Also note: the pool is captured EAGERLY here. The old
     * implementation installed it as a thread-local override and
     * popped it in a {@code finally} — but the returned stream is
     * LAZY, so the pop happened before a single LLM call was made and
     * the override never reached the executor. That is why the R90-B
     * "subagent tool scoping" was prompt-only in practice.
     */
    @Override
    public Stream<StreamEvent> query(String userInput, ChatClient override, List<org.aethercode.core.tool.Tool> toolPoolOverride) {
        return query(userInput, override, toolPoolOverride, 0);
    }

    /**
     * R419: the depth-aware query. The depth becomes part of the
     * turn's {@link org.aethercode.core.intent.RunContext}, which is
     * the per-turn VALUE the posture already travels in — so the
     * child's depth is the child's own, and the parent's depth is not
     * clobbered by the re-entrant child query.
     */
    @Override
    public Stream<StreamEvent> query(String userInput, ChatClient override,
                                      List<org.aethercode.core.tool.Tool> toolPoolOverride,
                                      int subagentDepth) {
        java.util.List<org.aethercode.core.tool.Tool> base =
                (toolPoolOverride != null && !toolPoolOverride.isEmpty())
                        ? List.copyOf(toolPoolOverride)
                        : appState.toolPool();
        org.aethercode.core.profile.Profile parent = appState.activeProfile();
        java.util.List<org.aethercode.core.tool.Tool> pool =
                org.aethercode.core.profile.ProfileRegistry.prune(base, parent);
        return queryInternal(userInput, override,
                new org.aethercode.core.intent.RunContext(null, null, pool, subagentDepth));
    }

    private Stream<StreamEvent> queryInternal(String userInput, ChatClient override,
                                              org.aethercode.core.intent.RunContext ctx) {
        // count this query in the per-session
        // stats so the summary RPC's `queries` field
        // reflects the actual turn-loop iterations.
        if (sessionStats != null) {
            sessionStats.recordQuery();
            // Each fresh query resets "state" to "running"
            // — the prior RunEnd's state would otherwise
            // linger if the TUI asks for a summary in
            // the middle of a long-running query.
            sessionStats.setState("running");
        }
        // backpressure gate. When the engine is over
        // its memory threshold, refuse the query up front
        // rather than letting it add to the pressure. The
        // caller (AetherCodeMethods.query) catches
        // {@link BackpressureException} and surfaces it as a
        // structured RPC error so the desktop can show
        // "System busy, please retry later" without spinning.
        if (concurrencyController != null && concurrencyController.backpressured()) {
            org.aethercode.core.concurrency.EngineStats s = concurrencyController.snapshot();
            throw new BackpressureException(
                    "Engine is backpressured (memory at " + s.memPct + "%). "
                            + "Please retry in a few seconds. Reduce the concurrency profile "
                            + "via setConcurrencyProfile(low) or close other apps to free memory.",
                    s);
        }
        // each user query becomes a Task. The Task ID is emitted as a
        // SideNote at the start of the stream so the TUI / CLI can correlate
        // engine events with task lifecycle. The task stays RUNNING until
        // the stream completes; transitions are visible in the
        // TaskRegistry.
        org.aethercode.tasks.TaskRegistry registry = org.aethercode.tasks.TaskRegistry.instance();
        org.aethercode.tasks.Task task = registry.create(
                org.aethercode.tasks.TaskType.USER, userInput, null);
        registry.updateStatus(task.id(), org.aethercode.tasks.TaskStatus.RUNNING);
        // recall the relevant memory files for this query and inject
        // them as a system-prompt section. We scan USER, PROJECT, and LOCAL
        // memory directories (in that priority order) and concatenate the
        // results, deduplicating by path. Surfaced paths are tracked in
        // AppState so subsequent turns in the same session don't re-inject
        // the same memory.
        // thread this through MemoryLifecycle so the lifecycle
        // gets the "onQueryStart" hook (creates the working buffer,
        // audits, runs the throttled decay pass) and can fire
        // "onMemoryRecallHit" on each surfaced file.
        if (memoryLifecycle != null) {
            memoryLifecycle.onQueryStart(userInput);
            // R280: bind the project cwd on the lifecycle so the post-query
            // hook can append a session-change entry to PROJECT_MEMORY.md.
            // This is best-effort: a missing cwd just means no change entry.
            try {
                if (appState != null) {
                    if (appState.cwd() != null) {
                        memoryLifecycle.setProjectCwd(appState.cwd().toString());
                    }
                    // R423: the project-memory reader excludes the session
                    // that wrote the entries (appState.sessionId()), so the
                    // writer has to record THAT id -- not the daemon-scoped
                    // id the lifecycle was constructed with. Both values come
                    // from the same appState, so the two sides of the filter
                    // live in one id space.
                    //
                    // ★ THE TWO BINDINGS ARE SEPARATE GUARDS ★ the session
                    // id is the one that makes the filter fire, so it must
                    // not be conditional on the cwd being present: a
                    // project without a cwd would keep the daemon-scoped id
                    // and the filter would stay dead.
                    memoryLifecycle.setActiveSessionId(appState.sessionId());
                }
            } catch (Exception projCwdEx) {
                LOG.debug("R280/R423 memory context binding skipped: " + projCwdEx.getMessage());
            }
        }
        String projectMemorySection = buildProjectMemorySection();
        // R419i (B3): ONE ranking for every kind of memory. The topic
        // files and the structured entries are pooled and ranked
        // together by relevance, recency and importance — before this
        // they were TWO lists ordered by TWO different rules, and
        // neither list had all three factors.
        String memorySection = buildUnifiedMemorySection(userInput);
        // also recall top-K experience records (prior round) and
        // render them as a separate system-prompt section. This closes
        // the R231 "write but never read" gap. Hits bump utility so
        // the next call sees a re-ranked list.
        String experienceSection = buildExperienceSection(userInput);
        // also recall SESSION k/v entries (R127 design intent
        // finally implemented) — anything the user said earlier in
        // this same session that was put into sessionStore.
        String sessionKvSection = buildSessionKvSection(userInput);
        // R280: project memory section precedes everything else.
        // The user's brief: "project memory needs to be put at the
        // front, with this session's entries excluded (the session
        // already knows its own work via the transcript)".
        String top    = projectMemorySection;
        // R473: the session's own digest joins the memory block -- it
        // is written by the daemon's extractor and was, until this
        // round, read by nobody.
        String middle = combineSections(combineThreeSections(
                memorySection,
                experienceSection, sessionKvSection),
                buildSessionSummarySection());
        // R419h: the memory GUIDANCE — how to save, what not to save,
        // and the live entrypoint index — sits right after the project
        // memory and BEFORE the recalled content: it is an
        // instruction ABOUT the memory the recalled content comes from.
        String memorySystemSection = buildMemorySystemSection();
        String combined = combineSections(top, combineSections(memorySystemSection, middle));
        queryEngine.setMemorySection(combined);
        // R419l (B2): the PLAN section — the ready set of the live
        // todo list. This is the call that gives DagPlan a
        // production consumer: the engine asks the plan which
        // sub-tasks may start now, and tells the model.
        queryEngine.setPlanSection(buildPlanSection());
        // R419j (A10): USER_PROMPT_SUBMIT IS NOW ACTUALLY FIRED ★
        // the kind was declared since R89 and the enum's own
        // javadoc claimed the engine fired it — nothing did, so a
        // user who registered one in settings.json got silence.
        // A Block means the prompt is refused and the model is
        // never called.
        Hook.Outcome promptVerdict = fireHook(Hook.Kind.USER_PROMPT_SUBMIT,
                Hook.HookContext.forUserPromptSubmit(sessionId(), userInput));
        if (promptVerdict instanceof Hook.Outcome.Block blocked) {
            LOG.info("USER_PROMPT_SUBMIT hook refused the prompt: {}", blocked.reason());
            return Stream.of(new StreamEvent.RunEnd(
                    org.aethercode.hooks.HookedChatClient.BLOCKED_STOP_REASON
                            + ": " + blocked.reason(), List.of()));
        }
        Stream<StreamEvent> inner = queryEngine.query(userInput, override, ctx);
        final String sectionForNote = memorySection;
        return StreamSupport.stream(new java.util.Spliterators.AbstractSpliterator<StreamEvent>(
                Long.MAX_VALUE,
                java.util.Spliterator.ORDERED | java.util.Spliterator.NONNULL) {
            private java.util.Spliterator<StreamEvent> src = inner.spliterator();
            private boolean taskAnnounced = false;
            @Override
            public boolean tryAdvance(java.util.function.Consumer<? super StreamEvent> action) {
                if (!taskAnnounced) {
                    action.accept(new StreamEvent.SideNote(
                            "task", "task " + task.id() + " started"));
                    // a second SideNote announces how many memories
                    // were recalled. Empty when no memories matched.
                    // also count "## Past experience" headers in
                    // the combined section so the user sees both numbers.
                    // R280: also surface the project-memory section size so
                    // the user knows what was injected at the top.
                    if (sectionForNote != null && !sectionForNote.isBlank()) {
                        int memCount = countRecalledFiles(sectionForNote);
                        int expCount = countExperienceEntries(sectionForNote);
                        String label = "recalled " + memCount + " memory file(s)";
                        if (expCount > 0) label += " + " + expCount + " experience(s)";
                        if (projectMemorySection != null && !projectMemorySection.isBlank()) {
                            int projChanges = countProjectMemoryChanges(projectMemorySection);
                            label += " + project memory (" + projChanges + " session-change line(s))";
                        }
                        action.accept(new StreamEvent.SideNote("memory", label));
                    }
                    taskAnnounced = true;
                }
                if (src == null) return false;
                boolean has = src.tryAdvance(ev -> {
                    if (ev instanceof StreamEvent.RunEnd re) {
                        registry.updateStatus(task.id(),
                                re.stopReason() != null && re.stopReason().startsWith("error")
                                        ? org.aethercode.tasks.TaskStatus.FAILED
                                        : org.aethercode.tasks.TaskStatus.COMPLETED);
                        // surface the stop reason + any error
                        // text into SessionStats so the summary RPC
                        // always has a fresh "state" + "last_error"
                        // regardless of pass/fail. The user explicitly
                        // asked for "a summary regardless of whether
                        // the task ended correctly" — and the most
                        // common reason the TUI shows a stale
                        // "running" was that the engine never updated
                        // anything on loop-detected / error stops.
                        if (sessionStats != null) {
                            String reason = re.stopReason() == null ? "end_turn" : re.stopReason();
                            sessionStats.setState(reason);
                            if (reason.startsWith("error")
                                    || reason.startsWith("loop_")
                                    || reason.startsWith("max_iterations")) {
                                sessionStats.setLastError(
                                        "run stopped: " + reason);
                            } else {
                                sessionStats.setLastError("");
                            }
                        }
                        // lifecycle hook on query end. The
                        // orchestrator audits, clears the working
                        // buffer, and runs Tier-2 / Tier-3 experience
                        // extraction (case-based by default; strategy
                        // gated on heuristic pattern match). The
                        // transcript snapshot is taken from the app
                        // state, which is the source of truth.
                        if (memoryLifecycle != null) {
                            boolean success = re.stopReason() != null
                                    && !re.stopReason().startsWith("error")
                                    && !re.stopReason().startsWith("loop_")
                                    && !re.stopReason().startsWith("max_iterations");
                            try {
                                memoryLifecycle.onQueryEnd(
                                        success,
                                        appState == null ? java.util.List.of() : appState.transcript(),
                                        null);
                            } catch (Exception lifecycleEx) {
                                LOG.warn("memory lifecycle onQueryEnd failed: {}",
                                        lifecycleEx.getMessage());
                            }
                        }
                    }
                    action.accept(ev);
                });
                if (!has) {
                    // R419j (A10): STOP IS NOW ACTUALLY FIRED ★
                    // the kind was declared and never dispatched.
                    // The run is over — there is no action left to
                    // refuse, so the verdict is informational.
                    fireHook(Hook.Kind.STOP, Hook.HookContext.forStop(sessionId()));
                    // Defensive: if inner ended without a RunEnd, mark completed.
                    registry.updateStatus(task.id(),
                            org.aethercode.tasks.TaskStatus.COMPLETED);
                    src = null;
                    return false;
                }
                return true;
            }
        }, false);
    }

    /**
     * R419i (B3): the ONE memory section.
     *
     * <p>★ BEFORE THIS THERE WERE TWO SECTIONS ORDERED BY TWO DIFFERENT
     * RULES ★ the topic files were ordered by a lexical score with a
     * linear mtime decay (no stored importance), and the structured
     * entries by the forgetting policy's composite (no relevance to the
     * query at all). Two lists, two rules, and the model saw both.
     *
     * <p>Now there is ONE pool and ONE ranking: the topic files and the
     * structured entries are candidates in the same list, scored by
     * {@link org.aethercode.memory.MemoryRanker} on three
     * min-max-normalised factors — relevance to the current input,
     * recency, and the importance stored with the memory.
     *
     * <p>Surfaced paths are marked so subsequent turns in the same
     * session don't re-inject the same memory. Errors are swallowed
     * (memory is a best-effort optimisation, not a correctness
     * requirement).
     */
    private String buildUnifiedMemorySection(String userInput) {
        if (memoryRecall == null || memoryLifecycle == null) return "";
        try {
            java.util.List<java.nio.file.Path> surfaced = new ArrayList<>(
                    appState.surfacedMemories());
            // R504: ONE pool, TWO readers (the live path and the recall
            // probe). A gauge that measured a pool built by a second copy
            // of this code would be a gauge of that copy.
            List<org.aethercode.memory.MemoryRanker.Candidate> pool =
                    memoryCandidatePool(surfaced);
            if (pool.isEmpty()) return "";
            // R419o (B5): THE BANDIT PICKS THE RETRIEVAL STRATEGY ★
            // `RetrievalBandit` implemented the AEL loop exactly but had
            // ZERO production construction sites — it could pick an arm,
            // and nothing ever asked it which arm to use. Now the recall
            // episode goes through it: the bandit samples an arm
            // (Thompson), the arm ranks the pool, and the outcome of
            // the episode updates the posterior.
            //
            // ★ THE INCUMBENT IS ONE OF THE ARMS ★ the arm pool contains
            // the unified ranking itself, so a bandit that converges on
            // "lexical" cannot silently drop the recency / frequency /
            // importance factors R419i added.
            org.aethercode.memory.RetrievalPolicyBandit.Selection selection = null;
            List<org.aethercode.memory.MemoryRanker.Ranked> ranked;
            if (retrievalBandit != null) {
                selection = retrievalBandit.rank(pool, userInput, recentToolNames(),
                        this::pickSideQueryMemories);
                ranked = selection.ranked();
            } else {
                ranked = org.aethercode.memory.MemoryRanker.rank(pool, userInput, recentToolNames());
            }
            // R419i: when the pool is large, let the side-query LLM pick
            // the memories that matter. The old file path had this; the
            // unified path must not lose it — otherwise it becomes
            // "implemented, registered, and called by nobody".
            //
            // R419o: with the bandit armed the side query is ONE ARM
            // (`SIDE_QUERY`), not an unconditional step — that is the
            // point of the bandit. Without the bandit (tests, callers
            // that opted out) the old unconditional behaviour stays.
            if (selection == null) {
                if (pool.size() > org.aethercode.memory.MemoryRecall.CANDIDATE_THRESHOLD
                        && memoryRecall.hasSideClient()) {
                    List<String> picked = memoryRecall.pickFiles(userInput, ranked);
                    if (!picked.isEmpty()) {
                        ranked = org.aethercode.memory.MemoryRanker.promote(ranked, picked);
                    }
                }
            }
            List<org.aethercode.memory.MemoryRanker.Ranked> selected =
                    memoryLifecycle.selectAndTouch(ranked,
                            org.aethercode.memory.MemoryLifecycle.DEFAULT_SCORED_ENTRIES,
                            appState.surfacedMemoryEntries());
            // R419o: the reward is measured on the selection the model
            // ACTUALLY saw — not on the arm's own ranking.
            if (selection != null) {
                retrievalBandit.observe(selection, selected, userInput, recentToolNames());
            }
            for (org.aethercode.memory.MemoryRanker.Ranked r : selected) {
                var c = r.candidate();
                if (c.kind() == org.aethercode.memory.MemoryRanker.Kind.FILE) {
                    appState.markMemorySurfaced(java.nio.file.Path.of(c.id()));
                    // the lifecycle audits the hit; the entry-side touch is
                    // done by selectAndTouch above.
                    memoryLifecycle.onMemoryRecallHit(c.scope(), c.title(), c.id());
                } else {
                    // R419c: the entry reached the model — remember that,
                    // so the next turn does not count it AGAIN. The
                    // counter must count SURFACINGS, not turns.
                    appState.markMemoryEntrySurfaced(c.id());
                }
            }
            return org.aethercode.memory.MemoryRanker.render(selected);
        } catch (Exception e) {
            LOG.warn("unified memory recall failed: {}", e.getMessage());
            return "";
        }
    }
    /**
     * R504: THE ONE CANDIDATE POOL.
     *
     * <p>★ WHY IT IS A METHOD ★ the live path and the recall
     * probe must rank the SAME pool.  A gauge that measured a pool
     * built by a second copy of this code would be a gauge of that
     * copy, so there is one method and two readers.
     *
     * @param surfaced the memories already surfaced to the model; the
     *                 probe passes an empty list so it sees everything
     * @return the candidates: the topic files and the structured entries
     */
    private List<org.aethercode.memory.MemoryRanker.Candidate> memoryCandidatePool(
            java.util.List<java.nio.file.Path> surfaced) {
        List<org.aethercode.memory.MemoryRanker.Candidate> pool = new ArrayList<>();
        // The "agent type" is the model id by default. The same memory
        // file is shared across all models of the same family.
        String agentType = appState.mainLoopModel() == null
                ? "default" : appState.mainLoopModel();
        for (org.aethercode.memory.MemoryScope scope : org.aethercode.memory.MemoryScope.values()) {
            // AUTO resolves to USER / PROJECT, so it would duplicate
            // one of them; SESSION lives in the daemon's SQLite, not
            // in a directory.
            if (scope == org.aethercode.memory.MemoryScope.AUTO
                    || scope == org.aethercode.memory.MemoryScope.SESSION) {
                continue;
            }
            java.nio.file.Path dir = org.aethercode.memory.MemoryPaths.agentMemoryDir(
                    agentType, scope, appState.cwd());
            pool.addAll(org.aethercode.memory.MemoryRecall.candidates(
                    dir, scope.name().toLowerCase(java.util.Locale.ROOT), surfaced));
        }
        // the structured entries join the SAME pool — they compete
        // with the files instead of sitting in a list of their own.
        pool.addAll(memoryLifecycle.entryCandidates());
        return pool;
    }

    /**
     * R504: MEASURE the memory recall.
     *
     * <p>★ WHY THE ENGINE ★ the gauge has to measure the
     * retrieval path that actually runs, and that path lives here: the
     * memory dirs, the lifecycle's entries and the unified ranking are
     * engine state.
     *
     * <p>★ WHAT IT MEASURES ★ the INCUMBENT ranking {★ the
     * deterministic unified ranking, which is one of the retrieval
     * band's arms.  The band may sample a different arm for a real
     * turn; a gauge whose number depends on a SAMPLED arm is not a
     * gauge, so the probe measures the incumbent and says so in the
     * reply.
     *
     * <p>★ IT CHANGES NOTHING ★ the probe builds the pool, ranks
     * it and scores it.  It does not touch the surfaced set, does not
     * touch the entries and does not report a reward to the band, so
     * running it cannot change what the model sees next turn.
     *
     * @param cases the labelled cases; each one names a query and the
     *              candidate ids that should come back
     * @param k     the cut-off; {@code <= 0} means the gauge default
     * @return the per-case numbers and their aggregate
     */
    public java.util.Map<String, Object> probeMemoryRecall(
            java.util.List<org.aethercode.memory.MemoryRecallGauge.Case> cases, int k) {
        java.util.Map<String, Object> out = new java.util.LinkedHashMap<>();
        if (memoryRecall == null || memoryLifecycle == null) {
            out.put("ok", false);
            out.put("reason", "memory is not configured");
            return out;
        }
        if (appState == null) {
            out.put("ok", false);
            out.put("reason", "no app state");
            return out;
        }
        try {
            // ★ THE PROBE SEES THE WHOLE POOL ★ the live path hides
            // the memories it already surfaced to the model.  A gauge
            // that measured the hidden remainder would answer a
            // different question ("what is left for the NEXT turn?")
            // than the one the caller asked ("would the right memory
            // come back if the model asked now?").
            List<org.aethercode.memory.MemoryRanker.Candidate> pool =
                    memoryCandidatePool(java.util.List.of());
            java.util.List<String> toolNames = recentToolNames();
            org.aethercode.memory.MemoryRecallGauge.Result r =
                    org.aethercode.memory.MemoryRecallGauge.measure(cases, k,
                            (query, cut) -> {
                                java.util.List<org.aethercode.memory.MemoryRanker.Ranked> ranked =
                                        org.aethercode.memory.MemoryRanker.rank(
                                                pool, query, toolNames);
                                int n = Math.min(ranked.size(), cut);
                                java.util.List<String> ids = new ArrayList<>(n);
                                for (int i = 0; i < n; i++) {
                                    ids.add(ranked.get(i).candidate().id());
                                }
                                return ids;
                            });
            out.put("ok", true);
            out.put("k", r.k());
            out.put("cases", r.cases());
            out.put("macroRecall", r.macroRecall());
            out.put("macroNdcg", r.macroNdcg());
            out.put("poolSize", pool.size());
            out.put("ranking", "unified-deterministic");
            java.util.List<java.util.Map<String, Object>> perCase = new ArrayList<>();
            for (org.aethercode.memory.MemoryRecallGauge.CaseResult cr : r.perCase()) {
                java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
                m.put("id", cr.id());
                m.put("query", cr.query());
                m.put("k", cr.k());
                m.put("retrieved", cr.retrieved());
                m.put("relevant", cr.relevant());
                m.put("hits", cr.hits());
                m.put("recall", cr.recall());
                m.put("ndcg", cr.ndcg());
                m.put("rankedIds", cr.rankedIds());
                perCase.add(m);
            }
            out.put("perCase", perCase);
            return out;
        } catch (IllegalArgumentException e) {
            out.put("ok", false);
            out.put("reason", e.getMessage());
            return out;
        } catch (Exception e) {
            out.put("ok", false);
            out.put("reason", "probe failed: " + e.getMessage());
            return out;
        }
    }

    /**
     * R419o (B5): the side-query disambiguator the {@code SIDE_QUERY}
     * arm uses. It only asks the LLM when the pool is big enough to be
     * worth asking about and a side client is wired — otherwise it
     * returns nothing and the arm keeps its own ranking.
     */
    private List<String> pickSideQueryMemories(String query, List<org.aethercode.memory.MemoryRanker.Ranked> ranked) {
        if (memoryRecall == null || ranked == null || ranked.isEmpty()) return List.of();
        if (!memoryRecall.hasSideClient()) return List.of();
        if (ranked.size() <= org.aethercode.memory.MemoryRecall.CANDIDATE_THRESHOLD) return List.of();
        try {
            List<String> picked = memoryRecall.pickFiles(query, ranked);
            return picked == null ? List.of() : picked;
        } catch (Exception e) {
            LOG.debug("R419o side query failed: {}", e.getMessage());
            return List.of();
        }
    }

    /**
     * R419h: the memory SYSTEM guidance — how to save, what not to
     *  save, and the live entrypoint index.
     *
     * <p>Until this, {@link org.aethercode.memory.MemoryPromptBuilder}
     * had ZERO production callers: the engine injected the
     * RECALLED files but never told the agent that it HAS a
     * file-based memory, nor how to maintain it. The topic files
     * the recall looks for are written BY THE AGENT — with no
     * instructions, nothing ever wrote them, so the whole
     * {@code .md} recall path had nothing to recall.
     *
     * <p>★ WHY ONE BLOCK PER EXISTING SCOPE ★ the guidance names a
     * directory, so it is only true for a scope whose directory
     * exists. A scope whose directory is absent gets no block —
     * telling the agent about a directory it does not have would
     * be an instruction it cannot follow.
     */
    private String buildMemorySystemSection() {
        if (memoryRecall == null) return "";
        try {
            String agentType = appState.mainLoopModel() == null
                    ? "default" : appState.mainLoopModel();
            StringBuilder out = new StringBuilder();
            for (org.aethercode.memory.MemoryScope scope
                    : org.aethercode.memory.MemoryScope.values()) {
                // AUTO resolves to USER / PROJECT, so it would
                // duplicate one of them; SESSION lives in the
                // daemon's SQLite, not in a directory.
                if (scope == org.aethercode.memory.MemoryScope.AUTO
                        || scope == org.aethercode.memory.MemoryScope.SESSION) {
                    continue;
                }
                java.nio.file.Path dir = org.aethercode.memory.MemoryPaths.agentMemoryDir(
                        agentType, scope, appState.cwd());
                if (dir == null || !java.nio.file.Files.isDirectory(dir)) continue;
                String block = org.aethercode.memory.MemoryPromptBuilder.build(
                        agentType, scope, dir);
                if (block == null || block.isBlank()) continue;
                if (out.length() > 0) out.append("\n\n");
                out.append(block);
            }
            return out.toString();
        } catch (Exception e) {
            LOG.warn("memory system section failed: {}", e.getMessage());
            return "";
        }
    }

    /**
     * recall top-K experience records (prior round) relevant to
     * the current input. Returns a markdown section ready to be
     * appended to the system prompt. Delegates the actual store scan
     * to {@link org.aethercode.memory.MemoryLifecycle#recallExperience}
     * so the lifecycle owns the audit + utility-bump side effects.
     */
    private String buildExperienceSection(String userInput) {
        if (memoryLifecycle == null) return "";
        try {
            var hits = memoryLifecycle.recallExperience(userInput,
                    org.aethercode.memory.MemoryLifecycle.DEFAULT_RECALL_PER_SCOPE);
            return org.aethercode.memory.MemoryLifecycle.renderExperienceSection(hits);
        } catch (Exception e) {
            LOG.warn("experience recall failed: {}", e.getMessage());
            return "";
        }
    }

    /** glue two non-empty sections with a blank line. */
    private static String combineSections(String a, String b) {
        boolean an = a == null || a.isBlank();
        boolean bn = b == null || b.isBlank();
        if (an && bn) return "";
        if (an) return b;
        if (bn) return a;
        return a + "\n\n" + b;
    }

    /**
     * R419l (B2): the READY SET of the live todo list.
     *
     * <p>★ WHY THIS EXISTS ★ a declared dependency that nothing ever
     * acts on is write-only: the model says "B depends on A" and no
     * one tells it that B is blocked. The blog puts it plainly — a
     * list is one-dimensional, dependencies are a graph, and the
     * first question a graph raises is "which sub-tasks may start
     * <b>now</b>".
     *
     * <p>★ AND WHY IT IS BUILT THROUGH {@link DagPlan} ★ the SDK's
     * {@code DagPlan} had the ready-set algorithm and no production
     * caller at all — the capability lived in the SDK while the
     * engine, which owns the todo list, could not reach it. Building
     * the section through {@code DagPlan} puts the same algorithm on
     * both sides, and gives the class the consumer it never had.
     *
     * <p>Nothing is rendered when the plan declares no dependencies:
     * a plan that does not use the feature must not change the
     * prompt.
     */
    private String buildPlanSection() {
        try {
            List<java.util.Map<String, Object>> todos = appState.todoList();
            if (todos == null || todos.isEmpty()) return "";
            org.aethercode.core.engine.TodoGraph graph =
                    org.aethercode.core.engine.TodoGraph.of(todos);
            boolean declaresDependencies = false;
            for (org.aethercode.core.engine.TodoGraph.Node n : graph.nodes()) {
                if (!n.dependsOn().isEmpty()) { declaresDependencies = true; break; }
            }
            if (!declaresDependencies) return "";
            DagPlan plan = DagPlan.fromTodoGraph(graph);
            // ★ SATISFIED, NOT MERELY "RAN" ★ a dependency that FAILED
            // did not produce the output its dependents build on, so
            // they stay blocked. That is the answer to "一个子任务失败，
            // 谁该被阻塞".
            List<String> ready = plan.readySteps(graph.satisfiedIds());
            if (ready.isEmpty()) return "";
            StringBuilder sb = new StringBuilder();
            sb.append("[Plan] The todo list declares dependencies between sub-tasks.\n");
            sb.append("These sub-tasks may start now (every step they depend on has finished):\n");
            for (String id : ready) {
                DagPlan.Step s = plan.get(id);
                sb.append("  - ").append(s == null ? id : s.title()).append("\n");
                // ★ THE ACCEPTANCE CRITERIA TRAVEL WITH THE STEP ★ a
                // criterion nobody reads is a criterion nobody can
                // meet: the model is told what "done" means BEFORE it
                // starts the step.
                org.aethercode.core.engine.TodoGraph.Node node = graph.node(id);
                if (node != null && !node.acceptance().isEmpty()) {
                    sb.append("      done when: ")
                      .append(String.join("; ", node.acceptance())).append("\n");
                }
            }
            sb.append("Do not start a sub-task whose dependencies have not finished.");
            return sb.toString();
        } catch (RuntimeException e) {
            // A plan view must never break a turn.
            return "";
        }
    }

    /** glue three non-empty sections with blank lines. */
    private static String combineThreeSections(String a, String b, String c) {
        return combineSections(combineSections(a, b), c);
    }

    // ----------------------------------------------------------------
    // R280: project memory section
    // ----------------------------------------------------------------

    /**
     * R280: build the project-memory system-prompt section.
     *
     * <p>Reads {@code PROJECT_MEMORY.md} from {@code appState.cwd()}
     * via the {@link MemoryLifecycle}'s underlying
     * {@link LayeredMemoryStore}. The section's purpose is to put
     * project-level context (info + recent session-change log) at the
     * top of the system prompt. Sessions from {@link #appState}'s
     * current {@code sessionId} are filtered out — the session
     * already sees its own work via the transcript.
     *
     * <p>Empty string when:
     * <ul>
     *   <li>no memory lifecycle wired (no daemon) — gracefully
     *       degrades to nothing</li>
     *   <li>no cwd set — project memory is project-scoped, no cwd
     *       → no project memory</li>
     *   <li>PROJECT_MEMORY.md does not exist yet (a fresh project)
     *       — nothing to inject</li>
     * </ul>
     */
    private String buildProjectMemorySection() {
        try {
            if (memoryLifecycle == null) return "";
            org.aethercode.memory.LayeredMemoryStore store = memoryLifecycle.store();
            if (store == null) return "";
            if (appState == null || appState.cwd() == null) return "";
            String cwd = appState.cwd().toString();
            String sid = appState.sessionId();
            String body = store.readProjectMemoryExcluding(cwd, sid);
            if (body == null || body.isBlank()) return "";
            String header = "# Project memory\n"
                    + "_Injected at the top of every prompt for this project. Entries from this session "
                    + "are filtered out (current session context is already in your transcript)._\n";
            return header + body;
        } catch (Exception e) {
            LOG.debug("R280 buildProjectMemorySection skipped: " + e.getMessage());
            return "";
        }
    }

    /** Count {@code [<sessionId> <iso>]} lines in a project-memory section
     *  for the SideNote label. */
    private static int countProjectMemoryChanges(String rendered) {
        if (rendered == null || rendered.isBlank()) return 0;
        int n = 0;
        for (String line : rendered.split("\n", -1)) {
            // match the on-disk format: [<non-blank> <iso>] desc
            if (line.startsWith("[") && line.contains("] ")
                    && Character.isLetterOrDigit(line.codePointAt(1))) {
                n++;
            }
        }
        return n;
    }

    /** recall the current session's k/v entries. Best-effort. */
    private String buildSessionKvSection(String userInput) {
        if (memoryLifecycle == null) return "";
        String sid = appState == null ? null : appState.sessionId();
        if (sid == null || sid.isBlank()) return "";
        try {
            var hits = memoryLifecycle.recallSessionKv(sid, userInput, 16);
            return org.aethercode.memory.MemoryLifecycle.renderSessionKvSection(hits);
        } catch (Exception e) {
            LOG.warn("session k/v recall failed: {}", e.getMessage());
            return "";
        }
    }

    /** R473: the cap on the injected session summary. */
    private static final int MAX_SESSION_SUMMARY_CHARS = 2_000;

    /**
     * R473: the digest of THIS conversation that the daemon's memory
     * extractor writes once the transcript crosses its threshold.
     *
     * <p>★ WHY THIS SECTION EXISTS ★ the extractor wrote that digest
     * and NOTHING read it. The engine skipped the SESSION scope on the
     * recall path — correctly, because the session scope's authoritative
     * store is the daemon's SQLite, which holds k/v facts, not a
     * conversation digest — so the daemon paid one model call per
     * crossing and the file was write-only. That is the "write but never
     * read" shape, and it cost money on every crossing.
     *
     * <p>★ WHY IT IS ITS OWN SECTION, NOT PART OF THE RANKED POOL ★ the
     * ranked pool answers "what does the user care about across
     * projects"; this answers "what happened in THIS conversation". A
     * digest competes with the transcript for the model's attention, so
     * it is capped, and it is labelled, so the model knows what it is.
     */
    private String buildSessionSummarySection() {
        if (appState == null || memoryLifecycle == null) return "";
        String sid = appState.sessionId();
        if (sid == null || sid.isBlank()) return "";
        try {
            java.nio.file.Path f = memoryLifecycle.sessionSummaryFile(sid);
            if (f == null || !java.nio.file.Files.exists(f)) return "";
            String body = java.nio.file.Files.readString(
                    f, java.nio.charset.StandardCharsets.UTF_8).strip();
            if (body.isEmpty()) return "";
            if (body.length() > MAX_SESSION_SUMMARY_CHARS) {
                body = body.substring(0, MAX_SESSION_SUMMARY_CHARS) + "\n… (truncated)";
            }
            return "## Session summary\n"
                    + "_A digest of this conversation from earlier, written by the memory "
                    + "extractor. Use it for context you would otherwise have to re-derive "
                    + "from the transcript._\n"
                    + body;
        } catch (Exception e) {
            LOG.debug("R473 session summary skipped: " + e.getMessage());
            return "";
        }
    }

    /** tool names used in the last few messages — used as a
     *  recall signal. Returns the tool name for each tool_use block in
     *  the most recent 4 messages (deduplicated). */
    private List<String> recentToolNames() {
        java.util.List<Message> transcript = appState.transcript();
        int n = Math.min(4, transcript.size());
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        for (int i = transcript.size() - n; i < transcript.size(); i++) {
            if (i < 0) continue;
            Message m = transcript.get(i);
            if (m == null) continue;
            for (org.aethercode.core.message.ContentBlock b : m.content()) {
                if (b instanceof org.aethercode.core.message.ContentBlock.ToolUseBlock u) {
                    out.add(u.name());
                }
            }
        }
        return new ArrayList<>(out);
    }

    /** cheap "how many files were recalled" counter for the
     *  SideNote. The MemoryRanker.render() output uses "## filename.md"
     *  as the per-file header so we count those. prior round: replaced
     *  the hand-rolled indexOf loop with a single split+count — the
     *  indexOf approach scanned the rendered text once per file
     *  (O(n) per match, O(n) matches = O(n²) in the worst case
     *  when the headers cluster). split gives us the parts directly.
     * also subtract the depth-2 "## Past experience" header
     *  (rendered by MemoryLifecycle.renderExperienceSection) so the
     *  count is the actual file count, not (files + section). */
    private static int countRecalledFiles(String rendered) {
        if (rendered == null || rendered.isBlank()) return 0;
        int n = 0;
        for (String line : rendered.split("\n", -1)) {
            if (!line.startsWith("## ")) continue;
            // Exclude the R232 "## Past experience" section heading
            // and the R232 "## Relevant memories (auto-recalled)"
            // section heading. Both start with "## " followed by a
            // recognised section word, NOT a filename.
            String tail = line.substring(3).trim();
            if (tail.startsWith("Past experience")) continue;
            if (tail.startsWith("Relevant memories")) continue;
            n++;
        }
        return n;
    }

    /** count experience entries in the rendered section. Each
     *  entry starts with "### N. title" (depth-3 header). */
    private static int countExperienceEntries(String rendered) {
        if (rendered == null || rendered.isBlank()) return 0;
        int n = 0;
        for (String line : rendered.split("\n", -1)) {
            if (line.startsWith("### ")) n++;
        }
        return n;
    }

    public static Builder builder() { return new Builder(); }

    public Builder toBuilder() {
        Builder b = new Builder()
                .sessionId(appState.sessionId())
                .cwd(appState.cwd())
                .model(appState.mainLoopModel())
                .permissionMode(appState.permissionMode())
                .tools(appState.toolPool());
        // R703 (UX-P2-4): propagate the live
        // permission prompter to the forked
        // engine. Without this, the parent's
        // JsonRpcPermissionPrompter (installed by
        // DaemonRunner after engine construction) is
        // dropped on fork — subagents then run with
        // a default in-process prompter and every
        // tool call short-circuits without ever
        // emitting `permission_request`. The user
        // saw "permission system is wired but no
        // banner appears when sub-agent tools run".
        // The accessor below reaches into the live
        // ProjectPermissionPolicy (or its
        // MatrixPermissionPolicy subclass) for the
        // currently-installed prompter. Null is OK
        // — the new engine just won't ask.
        ToolPermissionPrompter p = currentPrompter();
        if (p != null) b.prompter(p);
        return b;
    }

    /**
     * R703 (UX-P2-4): read the currently-installed
     * prompter from the live {@link
     * org.aethercode.core.engine.PermissionPolicy}.
     * Used by {@link #toBuilder()} to propagate
     * the prompter to forked sub-agent engines.
     * Returns null when the policy is not a
     * {@link ProjectPermissionPolicy} or the
     * prompter has never been installed.
     */
    public ToolPermissionPrompter currentPrompter() {
        org.aethercode.core.engine.PermissionPolicy p = this.policy;
        if (p instanceof org.aethercode.permission.ProjectPermissionPolicy ppp) {
            return ppp.prompter();
        }
        return null;
    }

    public static final class Builder {
        private String sessionId = UUID.randomUUID().toString();
        private Path cwd = Path.of("").toAbsolutePath();
        private String model = "MiniMax-M3";
        private String apiKey;
        // R286: per-agent quality preset override.
        // When non-null, takes precedence over the
        // AETHERCODE_SUBAGENT_VARIANT env var and
        // seeds the engine's currentVariant at boot.
        // Validated against Variant.byName() —
        // unknown names log a warning and fall
        // through to Variant.DEFAULT.
        private String subagentVariant;
        /** active agent role, drives the role-scoped
         *  rules subdirectory. Empty by default (no
         *  role layer). */
        private String role = "";
        private ChatClient.Options options = SpringAiChatClient.minimaxDefaults();
        /** optional provider spec (from
         *  {@code providers.yaml} or a programmatic
         *  call). When set, the engine builds the
         *  ChatClient from the spec's baseUrl +
         *  apiKeyEnv. The legacy {@link #apiKey} +
         *  {@link #options} still work for callers
         *  that don't have a provider spec (e.g. the
         *  --api-key / --base-url CLI path). */
        private org.aethercode.core.providers.ProviderSpec provider;
        /** per-query model-turn cap. Default 0 — UNBOUNDED.
         *  ★ R416 ★ the old default was 50 and NOTHING enforced it: the
         *  CLI's --help told the user "Cap on model turns per query
         *  (default 50)" while the engine never read the value (R83
         *  removed the cap and left the knob behind). A knob that does
         *  nothing is worse than no knob. The default is now what the
         *  engine always said (-1 = unbounded), and the bound that
         *  actually covers a turn is the loop detector plus R416's
         *  stall detector. A user who wants a hard cap sets one
         *  (CLI: --max-turns N; env: AETHERCODE_MAX_TURNS).
         *
         *  <p>When a cap IS set: the engine tells the model to wrap up
         *  in the last fifth of the budget, and ends the turn with
         *  stopReason "max_iterations" when the cap is reached. Set to
         *  0 or -1 for no cap. */
        private int maxTurnsPerQuery = 0;
        /** ★ R417: the per-turn wall-clock budget in seconds.
         *  {@code -1} = "not set" (the engine's default of ten minutes
         *  applies); {@code 0} = unbounded. */
        private int maxTurnSeconds = -1;
        /** loop-detector sliding window. The same tool-call
         *  fingerprint appearing this many times in the window triggers
         *  a stop. Default 8. Pass 0 / negative to disable. */
        private int loopDetectWindow = 8;
        /** loop-detector trigger threshold. The same tool-call
         *  fingerprint appearing this many times in the window triggers
         *  a stop. Default 3. */
        private int loopDetectThreshold = 3;
        /** per-session context window in tokens. Default 200K (matches
         *  Claude 3 family defaults). Set to 1_000_000 for million-token models
         *  (e.g. MiniMax-M3 advertises a 1M context). When non-positive, the
         *  default AutoCompact context window is used. */
        private int contextWindow = 0;
        private org.aethercode.core.permission.PermissionMode permissionMode =
                org.aethercode.core.permission.PermissionMode.DEFAULT;
        // opt-in to the AetherCodeAgent "create-agent"
        // system-prompt fragment. Defaults to {@code false}
        // so existing callers (unit tests, the REPL's
        // --print path, TUI's /prompt override) see no
        // behaviour change. The daemon (HTTP / stdio
        // paths in Main.java) sets this to {@code true}
        // so a fresh daemon session ships with the
        // multi-step planning / no-early-stop / batch-
        // tool-calls prompt that the AetherCodeAgent
        // facade documents. The default matters because
        // a future tightening of the AetherCodeAgent
        // fragment should not silently change the
        // engine's prompt for tests that don't opt in.
        private boolean createAgent = false;
        private SettingsPermissions permissions = SettingsPermissions.empty();
        // permission matrix (loaded from .aethercode/config.json). null = disabled (legacy).
        private org.aethercode.config.PermissionMatrix permissionMatrix = null;
        private ToolPermissionPrompter prompter;
        private List<Tool> tools = StandardTools.all();
        /** builder stores the SystemPrompt object (not
         *  just the rendered String) so a caller that wants
         *  section-level provenance can call renderWithSources()
         *  on the value passed in. The constructor unwraps
         *  it to a String when it hands it to the QueryEngine. */
        private org.aethercode.prompts.SystemPrompt systemPrompt;
        private HookRegistry hookRegistry;
        /** optional phase-budget tracker. When set, the
         *  engine wires a {@code PhaseBudgetHook} into the
         *  registry and exposes {@code phaseTracker()} for the
         *  daemon / TUI to read and update. Pass null to
         *  disable the budget (the default for backward
         *  compat). */
        private org.aethercode.hooks.builtin.PhaseTracker phaseTracker;
        /** optional multi-session manager. */
        private org.aethercode.sdk.SessionManager sessionManager;
        private Compactor compactor;
        private Transcript transcript;
        private CostTracker costTracker;
        /** optional {@code MemoryRecall} override. When {@code null}
         *  the engine builds a default one from the same chat client
         *  (so the side-query LLM pass is available). */
        private org.aethercode.memory.MemoryRecall memoryRecall;
        /** optional {@code MemoryLifecycle} override. When {@code null}
         *  the engine builds a default disabled one (so existing
         *  test/CLI paths that don't pass a lifecycle still work). The
         *  daemon wires the real one via {@code builder.memoryLifecycle(...)}. */
        private org.aethercode.memory.MemoryLifecycle memoryLifecycle;
        /** optional {@code SessionStore} for multi-session
         *  persistence. When {@code null} (the default) the engine
         *  is single-session and writes nothing to disk. */
        private org.aethercode.core.transcript.SessionStore sessionStore;
        /** R284: optional {@code SnapshotStore} for
         *  pre-compaction context snapshots. When {@code null}
         *  (the default) the engine skips snapshotting — so
         *  existing test paths that don't want disk side
         *  effects still pass. The daemon wires a real one. */
        private org.aethercode.core.compact.SnapshotStore snapshotStore;
        /** R419q (B6): optional compaction fidelity probe. When
         *  {@code null} (the default) no compaction is measured —
         *  the measurement costs a model call, so it is opt-in. */
        private org.aethercode.core.compact.CompactionFidelityProbe fidelityProbe;
        /** project-tier skill roots ({@code <cwd>/.aethercode/skills/}).
         *  Multiple roots are scanned in declaration order; project-tier
         *  wins on name collision against the user tier. When the list is
         *  empty AND {@link #skillRegistry} is null, the engine builds no
         *  registry. */
        private List<Path> skillProjectDirs;
        /** user-tier skill root ({@code ~/.minimax/skills/}). Single
         *  directory; the typical Mavis layout. */
        private List<Path> skillDirs;
        /** reload interval for the skill registry. Default 10s. */
        private java.time.Duration skillReloadInterval = java.time.Duration.ofSeconds(10);
        /** pre-built skill registry (skips the dir-based
         *  construction). The CLI / daemon build their own from
         *  flags / config. */
        private org.aethercode.core.skill.SkillRegistry skillRegistry;
        /** directory containing Mavis agents
         *  ({@code ~/.minimax/agents/}). */
        private Path agentsDir;
        /** reload interval for the agent registry. Default 10s. */
        private java.time.Duration agentReloadInterval = java.time.Duration.ofSeconds(10);
        /** pre-built agent registry. */
        private org.aethercode.core.agent.AgentRegistry agentRegistry;
        /** pre-built concurrency controller. */
        private org.aethercode.core.concurrency.ConcurrencyController concurrencyController;
        /** initial concurrency profile name
         *  ({@code low} / {@code normal} / {@code high}). */
        private String concurrencyProfileName;
        /** throttle threshold percentage. Default 75. */
        private int concurrencyThrottlePct = 75;
        /** backpressure threshold percentage. Default 88. */
        private int concurrencyBackpressurePct = 88;
        /** memory monitor polling interval. Default 5s. */
        private long concurrencyMonitorMs = 5_000L;

        public Builder sessionId(String s) { this.sessionId = s; return this; }
        public Builder cwd(Path p) { this.cwd = p; return this; }
        public Builder model(String m) { this.model = m; return this; }
        public Builder apiKey(String k) { this.apiKey = k; return this; }
        // R286: explicit setter for the per-agent
        // quality preset. Wins over the
        // AETHERCODE_SUBAGENT_VARIANT env var when
        // both are set. Tests use this to assert on
        // the boot-path resolution.
        public Builder subagentVariant(String v) { this.subagentVariant = v; return this; }
        /** install a provider spec. The engine
         *  will build its ChatClient from this spec's
         *  baseUrl + the apiKeyEnv-declared env var.
         *  When both a spec and a {@link #apiKey(String)}
         *  are set, the explicit key wins. */
        public Builder provider(org.aethercode.core.providers.ProviderSpec p) {
            this.provider = p;
            return this;
        }
        public Builder options(ChatClient.Options o) { this.options = o; return this; }
        /** set the active agent role. The role
         *  drives the per-agent role-scoped rules
         *  subdirectory (see
         *  {@code aethercode-prompts/docs/prior round-RULES-INJECTOR.md}).
         *  When non-empty, the engine loads rules from
         *  {@code <cwd>/.aethercode/rules/roles/<role>/}
         *  and {@code <home>/.aethercode/rules/roles/<role>/}
         *  in addition to the base rules directories.
         *  Names that fail the
         *  {@code RulesLoader.SAFE_ROLE} regex are
         *  silently treated as empty by the loader, so
         *  user-controlled input cannot inject
         *  path-traversal sequences. Default: empty
         *  (no role-scoped layer). */
        public Builder role(String r) { this.role = r == null ? "" : r; return this; }
        /** cap on model turns per query. {@code -1} or {@code 0} disables. */
        public Builder maxTurnsPerQuery(int n) { this.maxTurnsPerQuery = n; return this; }
        /** ★ R417: cap on the wall-clock seconds one turn may run.
         *  {@code 0} disables it; a NEGATIVE value means "not set", so
         *  the engine's own default (ten minutes) applies. ⇒ the two
         *  are distinguishable: "not set" and "unbounded" are different
         *  requests, and the CLI, the RPC and this builder all say so
         *  the same way. */
        public Builder maxTurnSeconds(int seconds) {
            this.maxTurnSeconds = seconds;
            return this;
        }
        /** configure the loop detector. The same tool-call fingerprint
         *  appearing {@code threshold} times in the last {@code window}
         *  turns triggers an early stop. Pass 0 / negative to disable
         *  the detector (rely on {@link #maxTurnsPerQuery} alone). */
        public Builder loopDetector(int window, int threshold) {
            this.loopDetectWindow = window;
            this.loopDetectThreshold = threshold;
            return this;
        }
        /** per-session context window in tokens. 0 = use AutoCompact
         *  default (200K). 1_000_000 for million-token models. */
        public Builder contextWindow(int tokens) { this.contextWindow = tokens; return this; }
        public Builder permissionMode(org.aethercode.core.permission.PermissionMode m) { this.permissionMode = m; return this; }
        public Builder permissions(SettingsPermissions p) { this.permissions = p; return this; }
        // opt into the AetherCodeAgent create-agent system-prompt
        // fragment. Defaults to false so existing callers (unit tests,
        // --print, TUI /prompt overrides) see no change. The daemon's
        // Main.java flips this on so a fresh session ships with the
        // todo-first / no-early-stop / batch-tool-calls prompt that
        // closes the gap where models ignore the existing
        // "Phase 1 — Plan" guidance on the first turn. The setter is
        // idempotent — calling it twice with the same value is a
        // no-op. The fragment is appended to the SystemPrompt's
        // identity section, so the {@code systemPrompt(String)}
        // setter still wins if the caller supplied their own
        // prompt.
        public Builder createAgent(boolean on) { this.createAgent = on; return this; }
        // install the permission matrix. When non-null, the engine
        // wraps the ProjectPermissionPolicy in a MatrixPermissionPolicy so
        // per-tool × per-path × per-op-kind decisions are made BEFORE the
        // existing deny/ask/allow rule list.
        public Builder permissionMatrix(org.aethercode.config.PermissionMatrix m) {
            this.permissionMatrix = m;
            return this;
        }
        public Builder prompter(ToolPermissionPrompter p) { this.prompter = p; return this; }
        public Builder tools(List<Tool> t) { this.tools = t; return this; }
        /** backwards-compat setter. Stores the raw
         *  String so the QueryEngine still gets the same
         *  text the caller intended. Callers that want
         *  section-level provenance (for the /prompt RPC
         *  or for a future debug panel) should prefer
         *  the {@link #systemPrompt(SystemPrompt)} overload. */
        public Builder systemPrompt(String s) {
            // Wrap a single-section SystemPrompt around
            // the supplied String so the rest of the
            // engine can use the new field type without
            // having to special-case "raw String" again.
            this.systemPrompt = org.aethercode.prompts.SystemPrompt.builder()
                    .identity(s == null ? "" : s)
                    .build();
            return this;
        }
        /** install a pre-built SystemPrompt (the
         *  one produced by the default-builder path or
         *  one assembled by the caller). The engine
         *  hands the rendered String to the QueryEngine
         *  for the LLM call site, and keeps the full
         *  object so the {@code getSystemPrompt} RPC
         *  can expose section provenance. */
        public Builder systemPrompt(org.aethercode.prompts.SystemPrompt p) {
            this.systemPrompt = p;
            return this;
        }
        public Builder hookRegistry(HookRegistry h) { this.hookRegistry = h; return this; }
        /** install a {@link org.aethercode.hooks.builtin.PhaseTracker}
         *  for per-phase tool-call budget enforcement. Pass
         *  {@code null} to disable (default). When non-null
         *  the engine auto-registers a
         *  {@code PhaseBudgetHook} into the hook registry. */
        public Builder phaseTracker(org.aethercode.hooks.builtin.PhaseTracker t) { this.phaseTracker = t; return this; }
        /** install a {@link SessionManager} for
         *  multi-session routing. When set, the
         *  AetherCodeMethods RPCs that take a sessionId
         *  route to the engine registered for that
         *  session. Pass null (default) for the
         *  single-engine path. */
        public Builder sessionManager(org.aethercode.sdk.SessionManager m) { this.sessionManager = m; return this; }
        public Builder compactor(Compactor c) { this.compactor = c; return this; }
        public Builder transcript(Transcript t) { this.transcript = t; return this; }
        public Builder costTracker(CostTracker t) { this.costTracker = t; return this; }
        /** install a custom {@code MemoryRecall}. When omitted the
         *  engine builds a default one. Useful in tests where you want
         *  to inject a stub. */
        public Builder memoryRecall(org.aethercode.memory.MemoryRecall r) { this.memoryRecall = r; return this; }
        /** install a {@code MemoryLifecycle}. When omitted
         *  the engine builds a disabled no-op (so existing test paths
         *  that don't need the lifecycle still pass). The daemon wires
         *  a real one with the LayeredMemoryStore + audit + ForgettingPolicy
         *  collaborators. */
        public Builder memoryLifecycle(org.aethercode.memory.MemoryLifecycle l) { this.memoryLifecycle = l; return this; }
        /** install a {@code SessionStore} for multi-session
         *  persistence. When set, every {@code appState.appendMessage}
         *  is mirrored to a per-session JSONL file under the store's
         *  directory, and the engine supports {@code listSessions /
         *  loadSession / createSession / deleteSession}. The CLI
         *  has used this since prior round; the daemon starts using it in
         *  R106. Pass {@code null} (the default) for unit tests
         *  that don't need persistence. */
        public Builder sessionStore(org.aethercode.core.transcript.SessionStore s) { this.sessionStore = s; return this; }
        /** install a {@code SnapshotStore} for pre-compaction
         *  context snapshots. When set, every
         *  {@code runPreFlightCompact} writes the pre-compact
         *  transcript to {@code <store.dir>/<sessionId>__<N>.json}
         *  and the next render of the summary message in
         *  MessageList gets a "View original (N msgs)" affordance.
         *  Pass {@code null} (the default) for unit tests
         *  that don't want disk side effects. */
        public Builder snapshotStore(org.aethercode.core.compact.SnapshotStore s) {
            this.snapshotStore = s;
            return this;
        }
        /** R419q (B6): install the compaction FIDELITY PROBE.
         *
         *  <p>When set, every successful compaction is measured:
         *  some turns of the pre-compaction history are hidden, a
         *  frozen reconstructor tries to restore them FROM THE
         *  SUMMARY ALONE, and the overlap with the truth becomes a
         *  number that lands in the metrics snapshot. It costs one
         *  model call per compaction, so it is opt-in — null (the
         *  default) means "nobody asked whether the summary kept the
         *  important parts". */
        public Builder fidelityProbe(org.aethercode.core.compact.CompactionFidelityProbe p) {
            this.fidelityProbe = p;
            return this;
        }
        /** project-tier skill roots (one entry per project
         *  directory to scan). Project wins on name collision. */
        public Builder skillProjectDirs(List<Path> dirs) { this.skillProjectDirs = dirs; return this; }
        /** user-tier skill root directory. */
        public Builder skillDirs(List<Path> dirs) { this.skillDirs = dirs; return this; }
        /** override the default 10s reload interval. */
        public Builder skillReloadInterval(java.time.Duration d) { this.skillReloadInterval = d; return this; }
        /** install a pre-built registry (skips the
         *  dir-based construction). */
        public Builder skillRegistry(org.aethercode.core.skill.SkillRegistry r) { this.skillRegistry = r; return this; }
        /** Mavis agents directory.
         *  R363: pre-construct the {@link AgentRegistry} the
         *  first time this setter is called with a non-null
         *  path, so the constructor body and
         *  {@link #defaultSystemPrompt(Builder)} share the
         *  same instance. Without this, the prior round's
         *  layout triggered two full {@code AgentRegistry}
         *  reloads at every {@code build()} — once when the
         *  constructor wired {@code this.agentRegistry = new
         *  AgentRegistry(b.agentsDir, ...)} (line ~557),
         *  then a second time when
         *  {@code agentsBlock(b)} inside
         *  {@code defaultSystemPrompt(b)} saw
         *  {@code b.agentRegistry == null} and constructed
         *  a fresh registry just to render the
         *  {@code <available_agents>} block (line ~1066).
         *  Each reload reads every {@code agent.md} from
         *  disk (currently 9 files, ~50-100 ms per pass);
         *  the duplicate pass was the single biggest
         *  "fixable" waste on the cold-start timeline.
         *
         *  <p>If the caller later overrides with
         *  {@link #agentRegistry(AgentRegistry)} before
         *  {@code build()}, that explicit registry wins —
         *  the pre-built one is replaced.
         *
         *  <p>If the caller later invokes {@code agentsDir()}
         *  again with a different path, we replace the
         *  pre-built registry so the path change actually
         *  takes effect; a stale {@code this.agentRegistry}
         *  pointing at the old directory would otherwise
         *  survive {@code build()}.
         */
        public Builder agentsDir(Path p) {
            this.agentsDir = p;
            if (p != null && (this.agentRegistry == null
                    || !p.equals(this.agentRegistry.agentsDir()))) {
                this.agentRegistry = new org.aethercode.core.agent.AgentRegistry(
                        p, this.agentReloadInterval);
            }
            return this;
        }
        /** override the default 10s reload interval. */
        public Builder agentReloadInterval(java.time.Duration d) { this.agentReloadInterval = d; return this; }
        /** install a pre-built registry. */
        public Builder agentRegistry(org.aethercode.core.agent.AgentRegistry r) { this.agentRegistry = r; return this; }
        /** install a pre-built controller. */
        public Builder concurrencyController(org.aethercode.core.concurrency.ConcurrencyController c) { this.concurrencyController = c; return this; }
        /** set the initial profile. */
        public Builder concurrencyProfile(String name) { this.concurrencyProfileName = name; return this; }
        /** override the throttle threshold (default 75%). */
        public Builder concurrencyThrottlePct(int pct) { this.concurrencyThrottlePct = pct; return this; }
        /** override the backpressure threshold (default 88%). */
        public Builder concurrencyBackpressurePct(int pct) { this.concurrencyBackpressurePct = pct; return this; }
        /** override the memory monitor interval (default 5s). */
        public Builder concurrencyMonitorMs(long ms) { this.concurrencyMonitorMs = ms; return this; }

        public AetherCodeEngine build() { return new AetherCodeEngine(this); }
    }

    private static org.aethercode.prompts.SystemPrompt defaultSystemPrompt(Builder b) {
        // load user-supplied project / global rules. Failures are swallowed
        // by the loader (logged at debug) so a missing or unreadable rules
        // directory can never block an engine boot.
        // forward the active role so the role-scoped
        // rules subdirectory is included in the prompt.
        // return the SystemPrompt object (not just the String) so
        // the /prompt RPC can later call renderWithSources() to expose
        // section-level provenance to the user.
        // read the project's workflow mode from
        // <cwd>/.aethercode/config.json and gate the design-first section
        // accordingly. Default is "design-first" (the new behaviour);
        // "legacy" disables it. Missing file / bad file -> design-first.
        // when the builder opted into the create-agent
        // fragment, append it to the identity section so the
        // model reads "what you are" + "what to do for
        // multi-step tasks" as a single block at the start of
        // the prompt. We don't add a new section type
        // (SystemPrompt is immutable from the caller's side);
        // we just extend the existing identity String.
        java.nio.file.Path userHome = null;
        String home = System.getProperty("user.home");
        if (home != null && !home.isBlank()) {
            userHome = java.nio.file.Path.of(home);
        }
        String rules = org.aethercode.prompts.RulesLoader.load(b.cwd, userHome, b.role);
        org.aethercode.config.AetherCodeConfig cfg =
                org.aethercode.config.ConfigEngine.loadFromProjectRoot(b.cwd);
        // null -> use the SystemPrompt's own default (the design-first
        // block). Empty string -> explicitly disable. This way
        // .aethercode/config.json with workflow="legacy" cleanly
        // suppresses the section.
        String designFirst = "legacy".equalsIgnoreCase(cfg.workflow) ? "" : null;
        // assemble the identity section. Default behaviour is
        // the canonical "You are AetherCode..." block. When
        // createAgent is opted in, we append the AetherCodeAgent
        // "Working contract" fragment so the LLM sees the
        // todo-first / batch-tool-calls / no-early-stop rules
        // immediately after the agent identity, before any
        // other context. The fragment is rendered verbatim;
        // the {@code identity} setter on SystemPrompt.Builder
        // accepts any String.
        // R473: the identity block comes from the ONE place it lives --
        // SystemPrompt.defaultIdentity(). The SDK used to keep a private
        // copy of that text and it had already drifted (the copy was
        // missing the R737 language rule), and the daemon uses THIS
        // path -- so the daemon's prompt never carried that rule.
        // A second copy of one fact is a second truth; there is one now.
        String identity = org.aethercode.prompts.SystemPrompt.defaultIdentity();
        if (b.createAgent) {
            identity = identity + "\n\n" +
                    org.aethercode.core.engine.AetherCodeAgent.defaultSystemPromptFragment();
        }
        return SystemPrompt.builder()
                .identity(identity)
                .environmentFrom(b.cwd, System.getProperty("os.name"))
                .toolingFrom(b.tools)
                .rules(rules)
                .designFirst(designFirst)
                .agents(agentsBlock(b))
                .build();
    }

    /**

    /** accessor for the current system prompt. Used by
     *  the {@code getSystemPrompt} JSON-RPC method and the
     *  RulesWatcher listener (which re-renders the prompt
     *  and pushes the new value into the QueryEngine). The
     *  returned object is a fresh build (prior round), not
     *  a cached reference, so callers that mutate the
     *  returned object do not see surprising aliasing.
     *
     *  <p>R409: the rendered prompt is the one THIS session would
     *  send — the current tool pool and the current cwd — so the
     *  preview does not show a stale table of tools the model
     *  cannot call. */
    public org.aethercode.prompts.RenderedPrompt currentRenderedPrompt() {
        return renderForTurn().renderWithSources();
    }

    /** convenience for the QueryEngine's
     *  {@code setSystemPrompt} and for the RulesWatcher
     *  listener. Returns just the rendered String, which
     *  is what the LLM call site consumes. */
    public String currentSystemPromptText() {
        return renderForTurn().render();
    }

    // ------------------------------------------------------------------
    //  R409 — the per-turn rendering
    // ------------------------------------------------------------------

    /**
     * R409: the prompt for the CURRENT turn.
     *
     * <p>Two facts are per-turn and were frozen before R409:
     * the tool table (the profile prunes the pool per turn) and the
     * working directory (the session's cwd changes). Both are read
     * live here.
     *
     * <p>★ WHAT THE PREVIEW SHOWS ★ The LAST turn's prompt — the one the
     * model actually received. Not the session's full pool: the preview
     * is the user's window into the prompt, and a window that shows a
     * tool table the model cannot call is a window that lies (the R383
     * failure mode, one layer down). Before the first turn there is no
     * last turn, so the session's pool is shown.
     *
     * <p>When the user replaced the prompt verbatim (the {@code /prompt}
     * RPC), the engine's prompt IS that string — the renderer is dropped
     * on purpose, and this method must not re-add a tool table the user
     * did not ask for.
     */
    private org.aethercode.prompts.SystemPrompt renderForTurn() {
        org.aethercode.prompts.SystemPrompt base = this.systemPrompt;
        if (base == null) return org.aethercode.prompts.SystemPrompt.builder().build();
        if (queryEngine == null || !queryEngine.hasTurnPromptRenderer()) {
            // The prompt was replaced verbatim: show exactly that.
            return base;
        }
        org.aethercode.prompts.SystemPrompt last = this.lastTurnPrompt;
        if (last != null) return last;
        return base
                .withEnvironment(appState.cwd(), System.getProperty("os.name"))
                .withTooling(appState.toolPool());
    }

    /**
     * R409: render the base prompt for one turn.
     *
     * <p>Called by the QueryEngine with the turn's tool pool (already
     * pruned) and the session's current cwd. The rendered prompt is kept
     * so the {@code /prompt} preview can show what the model got.
     */
    private String renderTurnPrompt(java.util.List<org.aethercode.core.tool.Tool> turnTools,
                                    java.nio.file.Path cwd) {
        org.aethercode.prompts.SystemPrompt base = this.systemPrompt;
        if (base == null) return "";
        org.aethercode.prompts.SystemPrompt turn = base
                .withEnvironment(cwd, System.getProperty("os.name"))
                .withTooling(turnTools);
        this.lastTurnPrompt = turn;
        return turn.render();
    }

    /**
     * R409: replace the system prompt VERBATIM.
     *
     * <p>This is the {@code /prompt} RPC: the user typed a prompt and
     * wants exactly that, with no tool table and no environment section
     * re-written under it. The engine's per-turn renderer is dropped for
     * the same reason — an explicit prompt is an explicit prompt.
     */
    public void setSystemPromptText(String prompt) {
        String p = prompt == null ? "" : prompt;
        this.systemPrompt = org.aethercode.prompts.SystemPrompt.builder()
                .identity(p)
                .build();
        // ★ THE LAST TURN'S PROMPT IS STALE NOW ★ the user replaced the
        // prompt; the preview must show THAT, not the turn that ran under
        // the previous one.
        this.lastTurnPrompt = null;
        if (this.queryEngine != null) this.queryEngine.setSystemPrompt(p);
    }
}
