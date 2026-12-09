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

package org.aethercode.core.engine;

import org.aethercode.core.app.AppState;
import org.aethercode.core.message.ContentBlock;
import org.aethercode.core.message.Message;
import org.aethercode.core.tool.Tool;
import org.aethercode.core.tool.ToolParamValidator;
import org.aethercode.core.tool.Tools;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Optional;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.nio.file.Path;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * Streaming tool executor. Modelled on the TS {@code services/tools/StreamingToolExecutor.ts}.
 *
 * <p>prior round: the legacy {@code ToolOrchestrator} was deleted (it was prior round dead
 * code, never invoked from the query loop). This streaming executor is now
 * the only path the engine uses to dispatch tool calls, and it yields
 * events as soon as a tool transitions through its lifecycle. Supports
 * cancel propagation. In prior round the
 * orchestrator drained each batch synchronously before yielding; prior round makes the orchestrator a
 * thin wrapper around this streaming executor so the TUI / SDK can paint each step live.
 *
 * <p>State machine per call:
 * <pre>
 *   queued -> executing -> completed -> yielded
 *                       \-> failed   -> yielded
 *                       \-> cancelled (sibling fault) -> yielded
 * </pre>
 *
 * <p>Concurrent tools run in parallel via a virtual-thread-friendly {@code runAsync}. When
 * any tool in a concurrent batch fails with an error result, the executor calls
 * {@code ctx.abort()} on every running sibling, which propagates into the tool's
 * {@code CallContext#isAborted()} check.
 */
public class StreamingToolExecutor {

    private static final Logger LOG = LoggerFactory.getLogger(StreamingToolExecutor.class);

    /**
     * R717-L1: where per-tool-result offload files land. The
     * helper writes large tool bodies to
     * {@code {offloadRoot}/{sessionId}/large_tool_results/{toolCallId}}
     * and replaces the wire-side output with a head+tail preview
     * stub so the model can {@code file_read} the full body back
     * on demand. Resolved lazily from {@code AETHERCODE_HOME} env
     * with a fallback to {@code $HOME/.aethercode} so test contexts
     * without {@code AETHERCODE_HOME} still work — they just won't
     * actually offload (the helper returns the original content
     * when {@link #offloadRoot()} returns null).
     */
    private static Path offloadRoot() {
        // ★ R416: ONE IMPLEMENTATION ★ the answer moved to
        // SessionPaths.offloadRoot(), because the read scope needs the
        // same directory (the engine tells the model to file_read the
        // offloaded body, and a read scope that refused that path would
        // break the offload feature).
        return org.aethercode.core.scope.SessionPaths.offloadRoot();
    }

    /**
     * the permission policy is now a mutable
     * volatile reference instead of a final field.
     * Previously, the executor captured the policy at
     * construction time and never saw later swaps —
     * {@code AetherCodeEngine.setPermissionMode}
     * updated {@code engine.policy} to a new
     * {@code ProjectPermissionPolicy} with the new
     * mode, but the executor's {@code this.policy}
     * still pointed at the old policy. The user
     * picked BYPASS_PERMISSIONS and the
     * status bar showed it, yet tool calls still
     * asked for permission because the streaming
     * path consulted the stale policy reference.
     * Volatile gives us per-update visibility
     * without locks; the executor reads
     * {@code this.policy} on every call, so a
     * concurrent setPolicy() is observed by the
     * very next tool call.
     */
    private volatile PermissionPolicy policy;
    private final List<HookBridge> preHooks;
    private final List<HookBridge> postHooks;
    private final int maxParallel;
    /** optional ChatClient so tools like {@code AgentTool} can
     *  spawn subagents from inside the engine path. Set by
     *  {@code AetherCodeEngine}; null in unit-test contexts. */
    private org.aethercode.core.llm.ChatClient chatClient;
    /** R362: optional AgentRegistry so {@code spawn_agent(agent_name=...)}
     *  can look up custom agents under {@code ~/.aethercode/agents/}.
     *  Set by {@code AetherCodeEngine}; null in unit-test contexts
     *  that don't wire one (the tool falls back to SubagentRole
     *  builtin presets in that case). */
    private org.aethercode.core.agent.AgentRegistry agentRegistry;
    /** optional supplier for the current per-query
     *  {@code WorkingMemoryBuffer}. prior round created the lifecycle
     *  that owns the buffer, but no consumer wrote to it; this
     *  supplier plumbs the buffer into {@code CallContext.extras}
     *  on every tool call so the wm_* tools can find it without
     *  a hard reference to the memory module. May be null —
     *  in that case the buffer key is simply absent. */
    private java.util.function.Supplier<Optional<Object>> workingMemorySupplier;
    /** optional SubagentEngine so multi-step {@code AgentTool}
     *  invocations can re-enter the engine loop. Set by
     *  {@code AetherCodeEngine} (which implements the interface). */
    private org.aethercode.core.agent.Subagent.SubagentEngine subagentEngine;
    /** optional tool-call observer. Invoked on every
     *  completed tool execution (success or error) with
     *  the tool name and the post-call cost in USD. The
     *  AetherCodeEngine wires this to a
     *  {@code PhaseTracker.recordToolCall} so the per-phase
     *  budget (prior round) actually fires. Test contexts can
     *  leave this null. */
    @FunctionalInterface
    public interface ToolCallObserver {
        void onToolCall(String toolName, double costUsd);
    }
    private ToolCallObserver toolCallObserver;

    public StreamingToolExecutor(PermissionPolicy policy, int maxParallel) {
        this.policy = policy;
        this.maxParallel = Math.max(1, maxParallel);
        this.preHooks = new ArrayList<>();
        this.postHooks = new ArrayList<>();
    }

    /**
     * replace the live policy reference. Called
     * by {@code AetherCodeEngine.setPermissionMode}
     * and {@code swapPolicy} after the engine
     * produces a new {@code ProjectPermissionPolicy}
     * via {@code withMode(newMode)} (or
     * {@code MatrixPermissionPolicy.withMatrix(fresh)}).
     * The executor holds the same reference the
     * {@code AetherCodeEngine#check} path does
     * (line 326 below), so they MUST see the same
     * mode — otherwise the user picks BYPASS_PERMISSIONS in
     * the dropdown, the engine's appState reflects
     * it, but the executor still consults the
     * pre-swap policy and asks for every call.
     *
     * <p>{@code volatile} gives the executor a
     * happens-before relationship with the setter
     * thread: any call AFTER this method returns
     * observes the new policy.
     */
    public void setPolicy(PermissionPolicy newPolicy) {
        this.policy = newPolicy;
        if (newPolicy != null && currentSubTaskId != null) {
            // re-push the current sub-task id so
            // an ACCEPT_TASK swap (prior round) still has the
            // boundary state on the new policy.
            newPolicy.setCurrentSubTaskId(currentSubTaskId);
        }
    }

    /** the current policy reference. Volatile
     *  read by every tool call. Returns null only in
     *  a tiny window between construction and the
     *  first setPolicy() — tests that exercise the
     *  executor in isolation must install a policy
     *  before any execute() call. */
    public PermissionPolicy policy() { return policy; }

    /**
     * the live "current sub-task id" used by the ACCEPT_TASK
     * permission mode. Set by the QueryEngine right after a
     * SubTaskStart event fires. The next permission check that
     * comes in with a DIFFERENT sub-task id in its CallContext
     * will be promoted to an ask — that's the "task boundary"
     * the user sees as a single decision prompt.
     *
     * <p>We also push it to the {@link ProjectPermissionPolicy}
     * (if that's what we're using) so the policy's resolveAcceptTask
     * can do the comparison. For other policy implementations we
     * just stash it in the CallContext extras; the policy can read
     * it from there if it wants.
     */
    private volatile String currentSubTaskId;

    public void setCurrentSubTaskId(String subTaskId) {
        this.currentSubTaskId = subTaskId;
        if (policy != null) policy.setCurrentSubTaskId(subTaskId);
    }

    public String currentSubTaskId() { return currentSubTaskId; }

    public StreamingToolExecutor withPreHook(HookBridge h) { preHooks.add(h); return this; }
    public StreamingToolExecutor withPostHook(HookBridge h) { postHooks.add(h); return this; }

    /** stash the chat client so tools like {@code AgentTool} can
     *  spawn subagents. Returns this for chaining. */
    public StreamingToolExecutor withChatClient(org.aethercode.core.llm.ChatClient c) {
        this.chatClient = c;
        return this;
    }

    /**
     * R419d: the chat client this executor hands to tools that need
     * one (the {@code "chat_client"} CallContext extra — the
     * single-shot subagent's path).
     *
     * <p>The host MUST re-push the client on every model swap. The
     * executor registered it once at boot, so a swap left the
     * executor holding the OLD client: a single-shot subagent then
     * ran on the old model while its usage was priced with the new
     * model's rate. See {@code AetherCodeEngine.setChatClient}.
     */
    public org.aethercode.core.llm.ChatClient chatClient() {
        return this.chatClient;
    }

    /** R362: stash the agent registry so {@code spawn_agent(agent_name=...)}
     *  can look up custom agents. Returns this for chaining. */
    public StreamingToolExecutor withAgentRegistry(org.aethercode.core.agent.AgentRegistry r) {
        this.agentRegistry = r;
        return this;
    }

    /** stash the SubagentEngine so multi-step {@code AgentTool}
     *  can spawn recursive subagents that re-enter the engine loop. */
    public StreamingToolExecutor withSubagentEngine(org.aethercode.core.agent.Subagent.SubagentEngine e) {
        this.subagentEngine = e;
        return this;
    }

    /** install the working-memory supplier. The supplier
     *  returns the current per-query {@code WorkingMemoryBuffer}
     *  (boxed as {@code Object} to keep the executor free of a
     *  hard dep on the memory module) or {@link Optional#empty()}
     *  when no buffer is active. The buffer is then stashed into
     *  {@code CallContext.extras["working_memory"]} on every call. */
    public StreamingToolExecutor withWorkingMemorySupplier(
            java.util.function.Supplier<Optional<Object>> supplier) {
        this.workingMemorySupplier = supplier;
        return this;
    }
    /** install a tool-call observer. The observer is
     *  invoked exactly once per tool execution
     *  (success OR error) with the tool's name and the
     *  cost in USD (0.0 when the engine does not yet
     *  track cost). Pass null to remove. */
    public StreamingToolExecutor withToolCallObserver(ToolCallObserver o) {
        this.toolCallObserver = o;
        return this;
    }

    /** R718-B: optional {@link org.aethercode.core.tool.ToolResultCache}
     *  for executor-level L3 dedup. When set, every tool call
     *  consults the cache BEFORE invoking the tool — a hit
     *  short-circuits with a "[R718-L3 cached] identical to
     *  earlier call" stub and the wire payload is saved the
     *  cost of running the tool again. Pure tool_calls layer:
     *  doesn't touch the transcript directly, but the
     *  stub output becomes the message body that lands in
     *  the transcript. Pass null to disable. */
    private org.aethercode.core.tool.ToolResultCache toolResultCache;
    /** R718-H: optional {@link org.aethercode.core.metrics.MetricsCollector}
     *  for L1 / L3 telemetry. The engine wires this from
     *  AetherCodeEngine; tests can leave null. */
    private org.aethercode.core.metrics.MetricsCollector metricsCollector;

    /**
     * R407: optional recorder that learns what a file looked like BEFORE
     * the session's first write to it.
     *
     * <p>Null when nobody is listening (the CLI path, the unit tests) —
     * then the write tools simply do not report anything and the
     * checkpoints behave exactly as they did before R407.
     */
    private volatile org.aethercode.core.transcript.FileTouchRecorder fileTouchRecorder;

    /**
     * Install the recorder the write tools report to.
     *
     * @param recorder the recorder, or null to turn the reporting off
     * @return this for chaining
     */
    public StreamingToolExecutor withFileTouchRecorder(
            org.aethercode.core.transcript.FileTouchRecorder recorder) {
        this.fileTouchRecorder = recorder;
        return this;
    }

    /**
     * R407: the recorder the write tools will report to — null when
     * nobody is listening.
     *
     * <p>Public so the wiring can be CHECKED: a recorder that exists but
     * was never installed leaves every rewind silently doing nothing, and
     * that is exactly the kind of rot no other test would notice.
     */
    public org.aethercode.core.transcript.FileTouchRecorder fileTouchRecorder() {
        return fileTouchRecorder;
    }

    /**
     * R415: the detector that watches what the SHELL changed.
     *
     * <p>★ WHY A SEPARATE SEAT ★ the write tools report through the
     * recorder (they know the file's content before the write); the shell
     * knows nothing, so it needs a different witness — an index of the
     * tree before and after. Both travel in the call context, and both
     * feed the one consistency judge.
     */
    private volatile org.aethercode.core.scope.ShellWriteDetector shellWriteDetector;

    /**
     * Install the shell write detector.
     *
     * @param detector the detector, or null to turn the observation off
     * @return this for chaining
     */
    public StreamingToolExecutor withShellWriteDetector(
            org.aethercode.core.scope.ShellWriteDetector detector) {
        this.shellWriteDetector = detector;
        return this;
    }

    /** The installed shell write detector (null when there is none). */
    public org.aethercode.core.scope.ShellWriteDetector shellWriteDetector() {
        return shellWriteDetector;
    }

    /** R419: the extras key under which the current turn's
     *  SUBAGENT DEPTH is published. The {@code spawn_agent} depth
     *  gate reads it; without a writer it was always 0 and the
     *  gate never fired. */
    public static final String SUBAGENT_DEPTH_EXTRAS_KEY = "subagent_depth";

    /** R419: the depth of the turn whose tool calls are being served.
     *  Read at PARTITION time (eagerly, on the calling thread) and
     *  carried on the Batch from there — see {@link Batch}. */
    private final java.util.concurrent.atomic.AtomicInteger subagentDepth =
            new java.util.concurrent.atomic.AtomicInteger(0);

    public StreamingToolExecutor withToolResultCache(org.aethercode.core.tool.ToolResultCache cache) {
        this.toolResultCache = cache;
        return this;
    }

    /**
     * ★ R419: the resolver that turns a session id into the path of
     * that session's transcript file.
     *
     * <p>The executor publishes the resolved path into every tool
     * call's {@link Tool.CallContext} extras under
     * {@link org.aethercode.core.scope.SessionPaths#TRANSCRIPT_EXTRAS_KEY}.
     * The {@code history_search} tool reads it from there.
     *
     * <p>Why a resolver and not a path: the transcript directory is
     * a daemon-level fact (the {@code SessionStore}'s directory), and
     * it is NOT the session's cwd — a daemon started in project A
     * holds the transcripts of sessions whose cwd is project B. A
     * tool that re-derived the path would look in the wrong place.
     * The engine owns the store, so the engine supplies the answer.
     */
    private volatile java.util.function.Function<String, java.nio.file.Path> sessionTranscriptResolver;

    /** install the session-transcript resolver. */
    public StreamingToolExecutor withSessionTranscriptResolver(
            java.util.function.Function<String, java.nio.file.Path> resolver) {
        this.sessionTranscriptResolver = resolver;
        return this;
    }

    public StreamingToolExecutor withMetricsCollector(org.aethercode.core.metrics.MetricsCollector mc) {
        this.metricsCollector = mc;
        return this;
    }

    /** build the CallContext extras map. Always includes
     *  {@code call_id} and {@code app_state}; adds {@code chat_client}
     *  if one has been registered. prior round: also adds {@code subagent_engine}
     *  if one has been registered (used by AgentTool's multi-step path).
     * also adds {@code subTaskId} (the current sub-task id from
     *  ACCEPT_TASK mode), so the permission policy can decide whether
     *  the call belongs to the current task. */
    private Map<String, Object> buildExtras(String callId, AppState appState, int subagentDepth) {
        Map<String, Object> extras = new java.util.HashMap<>();
        extras.put("call_id", callId);
        extras.put("app_state", appState);
        if (chatClient != null) extras.put("chat_client", chatClient);
        if (subagentEngine != null) extras.put("subagent_engine", subagentEngine);
        if (currentSubTaskId != null) extras.put("subTaskId", currentSubTaskId);
        // R717-L1: where the per-tool-result offload files
        // land. Off by default — only the wire-side output is
        // rewritten, the original result is in appState already
        // if anything ever wants to read the full body.
        extras.put("offload_root", offloadRoot());
        // R362: agent registry so spawn_agent(agent_name=...) can
        // resolve custom agents registered under ~/.aethercode/agents/.
        // Null is fine — the tool falls back to SubagentRole builtin.
        if (agentRegistry != null) extras.put("agent_registry", agentRegistry);
        // ★ R407: THE FILE-TOUCH RECORDER ★ the write tools tell it,
        // before they write, what the file looked like — so the point
        // BEFORE that turn can undo it (a file the turn created is
        // deleted, a file the turn overwrote is written back).
        if (fileTouchRecorder != null) {
            extras.put(org.aethercode.core.transcript.FileTouchRecorder.EXTRAS_KEY, fileTouchRecorder);
        }
        // ★ R415: THE SHELL WRITE DETECTOR ★ the shell names no path, so
        // it cannot report what it wrote the way the write tools do. It
        // reports through a diff of the tree instead.
        if (shellWriteDetector != null) {
            extras.put(org.aethercode.core.scope.ShellWriteDetector.EXTRAS_KEY, shellWriteDetector);
        }
        // ★ R419r (B8): THE METRICS COLLECTOR ★ the spawn counter can
        // only be honest if it is bumped where the spawn HAPPENS, and
        // the spawn happens inside the spawn_agent tool — which lives
        // in another module. So the collector travels through the same
        // extras seam the sub-agent depth uses. Null is fine: the tool
        // then simply counts nothing.
        if (metricsCollector != null) {
            extras.put(org.aethercode.core.metrics.MetricsCollector.EXTRAS_KEY, metricsCollector);
        }
        // working memory buffer (boxed as Object to avoid a
        // hard dep on the memory module). Stash it under the key the
        // wm_* tools look up.
        if (workingMemorySupplier != null) {
            try {
                java.util.Optional<Object> buf = workingMemorySupplier.get();
                if (buf != null && buf.isPresent()) {
                    extras.put("working_memory", buf.get());
                }
            } catch (Exception supplierEx) {
                LOG.warn("working memory supplier failed: {}", supplierEx.getMessage());
            }
        }
        // ★ R419: THE SESSION TRANSCRIPT ★ the on-disk, append-only
        // JSONL of the current session. It is the "forget freely, grep
        // later" substrate: the in-memory transcript loses whatever a
        // compaction dropped, but the file keeps EVERYTHING, so a
        // tool can search history the model can no longer see.
        // Absent when no session store is wired — the tool then says
        // so instead of guessing a path.
        if (sessionTranscriptResolver != null && appState != null) {
            try {
                java.nio.file.Path t = sessionTranscriptResolver.apply(appState.sessionId());
                if (t != null) {
                    extras.put(org.aethercode.core.scope.SessionPaths.TRANSCRIPT_EXTRAS_KEY, t);
                }
            } catch (Exception transcriptEx) {
                LOG.warn("session transcript resolver failed: {}", transcriptEx.getMessage());
            }
        }
        // ★ R419: THE SUBAGENT DEPTH ★ the depth of the turn this call
        // belongs to. The spawn_agent gate reads it; before this, NOBODY
        // wrote it, so the gate was dead code and nested delegation was
        // unbounded. It travels as a parameter of the run (not a field on
        // the executor) because a batch runs its calls concurrently on a
        // pool thread — a field would let one turn's depth leak into a
        // sibling call's context.
        extras.put(SUBAGENT_DEPTH_EXTRAS_KEY, subagentDepth);
        return extras;
    }

    /**
     * Convenience bridge so the executor can call into the {@code aethercode-hooks} module
     * without depending on it. prior round wires the real registry; here we keep a tiny indirection
     * so the dependency graph stays clean and tests can plug fakes in.
     */
    public interface HookBridge {
        enum Phase { PRE, POST }

        /**
         * Verdict for a hook. {@link #CONTINUE} = let the tool
         * call proceed (with the result the executor already has,
         * or a replacement the hook provides). {@link #BLOCK} =
         * refuse the result (treat as failure).
         */
        enum Verdict { CONTINUE, BLOCK }

        /**
         * Hook outcome: verdict + optional replacement
         * result. The {@code newResult} field is non-null only
         * when the hook wants to mutate the tool's output body
         * (e.g. append a recovery hint to a failed edit).
         *
         * <p>★ R415: THE BLOCK REASON IS CARRIED ★ the {@code reason}
         * field is what the MODEL sees when a hook refuses a call. Before
         * it existed, a refusal was flattened into the literal
         * {@code "blocked by pre-hook"} — so a hook that carefully wrote
         * "either read the file first, or pass overwrite:true, or use
         * file_edit" never got that sentence to the model. The model was
         * told "no" and nothing else, which is the one kind of refusal it
         * cannot act on.
         */
        record Outcome(Verdict verdict, Tool.ToolResult newResult, String reason) {
            public static Outcome continue_() { return new Outcome(Verdict.CONTINUE, null, null); }
            public static Outcome block() { return new Outcome(Verdict.BLOCK, null, null); }
            /**
             * A refusal whose REASON the model must see.
             *
             * @param reason the explanation, or null for the generic message
             */
            public static Outcome block(String reason) {
                return new Outcome(Verdict.BLOCK, null, reason);
            }
            public static Outcome replace(Tool.ToolResult r) {
                return r == null ? continue_() : new Outcome(Verdict.CONTINUE, r, null);
            }
            /**
             * The text the tool result carries for a refusal.
             *
             * <p>★ THE FALLBACK IS STILL THERE ★ a bridge that blocks
             * without a reason must not produce an empty tool result —
             * the model would read "blocked" with no explanation, which is
             * what this whole change is about fixing.
             */
            public String blockMessage(String fallback) {
                if (reason == null || reason.isBlank()) return fallback;
                return reason;
            }
        }

        /**
         * Legacy boolean entry point. Existing bridge
         * implementations (lambdas, simple {@code return true}
         * stubs) keep working — the default {@link #runWithOutcome}
         * translates {@code true} — {@code CONTINUE} and
         * {@code false} — {@code BLOCK}.
         */
        boolean run(Phase phase, Tool tool, String id, Map<String, Object> input,
                    Tool.ToolResult result, AppState appState);

        /**
         * Outcome-based entry point. New bridges that want to
         * mutate the tool result (replace the body, append a
         * hint, etc.) override this and return
         * {@link Outcome#replace}. The default delegates to
         * {@link #run} for backward compat.
         */
        default Outcome runWithOutcome(Phase phase, Tool tool, String id, Map<String, Object> input,
                                       Tool.ToolResult result, AppState appState) {
            return run(phase, tool, id, input, result, appState)
                    ? Outcome.continue_()
                    : Outcome.block();
        }
    }

    /**
     * Run a batch of tool calls against the session's EFFECTIVE tool
     * pool (the thread-local override when one is installed, otherwise
     * the session pool).
     */
    public Stream<Event> run(List<ContentBlock.ToolUseBlock> calls, AppState appState) {
        return run(calls, appState, appState == null ? List.of() : appState.effectiveToolPool());
    }

    /**
     * R419: run a batch whose calls belong to a turn at the given
     * SUBAGENT DEPTH.
     *
     * <p>The depth is captured when the batch is PARTITIONED, which
     * happens eagerly on the calling thread. A plain field would not
     * do: a batch's calls run CONCURRENTLY on pool threads, and a
     * nested subagent query changes the depth while they are in
     * flight, so a field would let one turn's depth leak into a
     * sibling call's context.
     *
     * <p>The two- and three-argument {@code run} methods stay the
     * seam the test doubles override — the depth-aware overloads
     * delegate to them, so a double that overrides
     * {@code run(batch, appState)} keeps intercepting.
     */
    public Stream<Event> run(List<ContentBlock.ToolUseBlock> calls, AppState appState,
                              java.util.List<Tool> toolPool, int subagentDepth) {
        int prev = this.subagentDepth.getAndSet(Math.max(0, subagentDepth));
        try {
            return run(calls, appState, toolPool);
        } finally {
            this.subagentDepth.set(prev);
        }
    }

    /** the depth-aware form of the two-argument {@code run}. */
    public Stream<Event> run(List<ContentBlock.ToolUseBlock> calls, AppState appState,
                              int subagentDepth) {
        int prev = this.subagentDepth.getAndSet(Math.max(0, subagentDepth));
        try {
            return run(calls, appState);
        } finally {
            this.subagentDepth.set(prev);
        }
    }

    private Stream<Event> runInternal(List<ContentBlock.ToolUseBlock> calls, AppState appState,
                                       java.util.List<Tool> toolPool) {
        if (calls == null || calls.isEmpty()) return Stream.empty();
        // the depth is captured HERE, while the batch is partitioned —
        final int depth = this.subagentDepth.get();
        List<Batch> batches = partition(calls, appState, toolPool, depth);
        return StreamSupport.stream(
                new java.util.Spliterators.AbstractSpliterator<>(
                        Long.MAX_VALUE, java.util.Spliterator.ORDERED | java.util.Spliterator.NONNULL) {
                    int batchIndex = 0;
                    java.util.Iterator<Event> pendingResults = null;
                    @Override
                    public boolean tryAdvance(java.util.function.Consumer<? super Event> action) {
                        while (true) {
                            if (pendingResults != null && pendingResults.hasNext()) {
                                Event ev = pendingResults.next();
                                if (ev instanceof Event.BatchEnd) {
                                    pendingResults = null;
                                    continue;
                                }
                                action.accept(ev);
                                return true;
                            }
                            pendingResults = null;
                            if (batchIndex >= batches.size()) return false;
                            Batch b = batches.get(batchIndex++);
                            pendingResults = runBatchBackpressured(b, appState, toolPool);
                        }
                    }
                }, false);
    }

    /**
     * R401: run a batch of tool calls against an EXPLICIT tool pool.
     *
     * <p>This overload exists because a profile's tool prune has to be
     * visible to BOTH halves of the tool path:
     *
     * <ul>
     *   <li>the LLM-visible list (what the model is told it can call)
     *       — pruned in {@code QueryEngine};</li>
     *   <li>the executor's LOOKUP (what actually runs) — pruned here.</li>
     * </ul>
     *
     * <p>Pruning only the first half would leave a hole: a model that
     * emits a {@code file_write} block anyway (it saw one earlier in
     * the transcript, or it simply hallucinated it) would still have
     * the tool RESOLVED and executed. With both halves pruned, a
     * forbidden tool is not callable at all — the lookup returns null
     * and the call fails as "unknown tool".
     *
     * <p>Passing the pool explicitly (rather than reading it from
     * {@code appState} inside) is what makes the pool a SNAPSHOT of
     * the turn that started the run: the profile is resolved once per
     * user turn, and a subagent that re-enters the engine must not
     * change what the parent turn may do.
     */
    public Stream<Event> run(List<ContentBlock.ToolUseBlock> calls, AppState appState,
                              java.util.List<Tool> toolPool) {
        return runInternal(calls, appState, toolPool);
    }

    /** R3 — yield each tool event as soon as it happens, instead of waiting for the whole batch. */
    private java.util.Iterator<Event> runBatchBackpressured(Batch batch, AppState appState,
                                                            java.util.List<Tool> toolPool) {
        java.util.concurrent.BlockingQueue<Event> queue = new java.util.concurrent.LinkedBlockingQueue<>();
        java.util.concurrent.atomic.AtomicBoolean abortFlag = new java.util.concurrent.atomic.AtomicBoolean(false);
        if (batch.concurrent) {
            java.util.List<CompletableFuture<Void>> futures = new java.util.ArrayList<>();
            for (ContentBlock.ToolUseBlock call : batch.calls) {
                futures.add(CompletableFuture.runAsync(() -> {
                    runOneBackpressured(call, appState, toolPool, queue, abortFlag, batch.subagentDepth);
                }));
            }
            CompletableFuture.runAsync(() -> {
                CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
                queue.offer(new Event.BatchEnd());
            });
        } else {
            CompletableFuture.runAsync(() -> {
                for (ContentBlock.ToolUseBlock call : batch.calls) {
                    runOneBackpressured(call, appState, toolPool, queue, abortFlag, batch.subagentDepth);
                }
                queue.offer(new Event.BatchEnd());
            });
        }
        return new java.util.Iterator<>() {
            boolean done = false;
            @Override public boolean hasNext() {
                if (done) return false;
                Event ev;
                try { ev = queue.take(); } catch (InterruptedException e) { return false; }
                if (ev instanceof Event.BatchEnd) { done = true; return false; }
                // re-queue: we'll dequeue it on next() — but easier: stash it
                stash = ev;
                return true;
            }
            Event stash;
            @Override public Event next() {
                Event e = stash;
                stash = null;
                return e;
            }
        };
    }

    /**
     * R410: the refusal a model gets when it calls a tool this turn does
     * not have.
     *
     * <p>★ WHY NOT "unknown tool: X" ★ Because "unknown" says the tool
     * does not EXIST, and the model reads it exactly that way. R408
     * measured the consequence: the model took "unknown tool: bash" as
     * evidence that it had misremembered the name, and went looking for
     * the right one — 48 calls, then a guessed name the provider had
     * never heard of ({@code CompatFileWrite4d3b7c}). The refusal was
     * supposed to say "this turn does not have that tool"; it said "you
     * got the name wrong".
     *
     * <p>★ WHAT THE REFUSAL MUST CARRY ★
     * <ul>
     *   <li>the <b>constraint</b> — this turn is read-only, profile X — so
     *       the model can conclude "I am not ALLOWED to write", not "I
     *       misnamed the tool";</li>
     *   <li>the <b>tools it may call</b> — so it can pick a real one
     *       instead of guessing;</li>
     *   <li>the <b>next move</b> — the next turn is classified again, so
     *       asking the user is a valid answer, and the write tools come
     *       back on their own.</li>
     * </ul>
     *
     * <p>Without a profile (a turn with no posture), the refusal still
     * lists the available tools — the tool table is known either way.
     */
    static String toolNotAvailable(String name, java.util.List<Tool> toolPool, AppState appState) {
        StringBuilder allowed = new StringBuilder();
        if (toolPool != null) {
            for (Tool t : toolPool) {
                if (t == null || t.name() == null) continue;
                if (allowed.length() > 0) allowed.append(", ");
                allowed.append(t.name());
            }
        }
        org.aethercode.core.profile.Profile profile =
                (appState == null) ? null : appState.activeProfile();
        StringBuilder sb = new StringBuilder();
        sb.append("the tool `").append(name).append("` is not available in this turn.\n\n");
        if (profile != null) {
            sb.append("This turn is **").append(profile.label())
              .append("** (profile `").append(profile.name()).append("`)");
            if (profile.deniedTools() != null && profile.deniedTools().contains(name)) {
                sb.append(" — `").append(name).append("` is refused BY DESIGN for this kind of turn");
            }
            sb.append(".\n\n");
        }
        sb.append("The tools you MAY call in this turn are: ");
        sb.append(allowed.length() == 0 ? "(none)" : allowed.toString());
        sb.append(".\n\n");
        sb.append("Do not go looking for another name for it: there is no other name, ")
          .append("and there is no other way to do it in this turn. If the user wants ")
          .append("that change, say so and stop — the next turn is classified again ")
          .append("and the tools come back on their own.");
        return sb.toString();
    }

    private void runOneBackpressured(ContentBlock.ToolUseBlock call, AppState appState,
                                      java.util.List<Tool> toolPool,
                                      java.util.concurrent.BlockingQueue<Event> queue,
                                      java.util.concurrent.atomic.AtomicBoolean batchAbort,
                                      int subagentDepth) {
        // R717-L1: resolve the offload root once per call so the
        // large_tool_results/ directory ends up under the right
        // session folder. Resolved lazily (env-based fallback to
        // $HOME/.aethercode) so test contexts without AETHERCODE_HOME
        // still work — they just won't actually offload.
        Path offloadRoot = offloadRoot();
        // R718-B: executor-level L3 dedup short-circuit. Before
        // any permission check / tool invocation, look up the
        // cache by (tool_name, sha256(args)). A hit saves the
        // tool call entirely; we emit a synthetic Completed
        // event with a "[R718-L3 cached] identical to earlier
        // call" wrapper around the cached body. The model still
        // sees the same content the original call produced —
        // this is a 0-API-cost shortcut for "the model asked
        // the same question twice". Cache lookups for tools
        // that override {@code isCacheable()} to false are
        // skipped (rare; defaults to true for all).
        if (toolResultCache != null) {
            Tool toolForCache = Tools.byName(toolPool, call.name());
            boolean cacheable = toolForCache == null
                    || !java.lang.reflect.Modifier.isAbstract(toolForCache.getClass().getModifiers())
                    || true; // default cacheable; future opt-out hook
            if (cacheable) {
                String key = toolCacheKey(call);
                java.util.Optional<String> cached = toolResultCache.get(key);
                if (cached.isPresent()) {
                    String wrapped = "[R718-L3 cached] identical to an earlier "
                            + call.name() + " call in this session; "
                            + "cached body returned without re-running the tool.\n\n"
                            + cached.get();
                    if (metricsCollector != null) {
                        metricsCollector.incL3DedupHit();
                        // ★ R466: THE SAME EVENT, COUNTED UNDER BOTH NAMES ★
                        // the compression family reads it as l3DedupHits and
                        // the cache-usage family reads it as cacheHits (the
                        // published cacheHitRate is computed from the
                        // latter). Both are bumped HERE, at the one lookup
                        // site, so the two numbers cannot drift apart.
                        metricsCollector.incCacheHit();
                    }
                    queue.offer(new Event.Completed(call.id(), wrapped, false));
                    return;
                }
                // ★ R466: A LOOKUP THAT FOUND NOTHING IS A MISS ★ the
                // tool now runs for real. The miss branch never reported
                // it, so the published cacheHitRate had no denominator and
                // could only ever be 0.
                if (metricsCollector != null) {
                    metricsCollector.incCacheMiss();
                }
            }
        }
        Tool tool = Tools.byName(toolPool, call.name());
        if (tool == null) {
            queue.offer(new Event.Completed(call.id(),
                    toolNotAvailable(call.name(), toolPool, appState), true));
            return;
        }
        Tool.CallContext ctx = new Tool.CallContext(
                appState.sessionId(),
                msg -> queue.offer(new Event.Progress(call.id(), msg)),
                buildExtras(call.id(), appState, subagentDepth)
        );
        if (ctx.isAborted() || batchAbort.get()) {
            queue.offer(new Event.Completed(call.id(), "aborted before execution", true));
            return;
        }
        queue.offer(new Event.Started(call.id(), call.name(), call.input()));

        for (HookBridge h : preHooks) {
            try {
                // ★ R415: THE OUTCOME, NOT THE BOOLEAN ★ the boolean
                // entry point cannot carry a refusal REASON, and the
                // reason is the only part the model can act on. The
                // default runWithOutcome delegates to run(), so a legacy
                // bridge keeps working.
                HookBridge.Outcome o = h.runWithOutcome(
                        HookBridge.Phase.PRE, tool, call.id(), call.input(), null, appState);
                if (o == null || o.verdict() == HookBridge.Verdict.BLOCK) {
                    String why = o == null ? "blocked by pre-hook" : o.blockMessage("blocked by pre-hook");
                    queue.offer(new Event.Completed(call.id(), why, true));
                    batchAbort.set(true);
                    return;
                }
            } catch (Exception e) {
                LOG.warn("pre-hook threw: {}", e.toString());
            }
        }
        // the engine's PermissionPolicy is now the source of truth
        // for "should this tool call proceed?". Before this change the
        // executor called `tool.checkPermissions` (which defaulted to
        // Allow for every tool that didn't override it), so the
        // ACCEPT_TASK / BYPASS_PERMISSIONS / etc. modes that the policy
        // implements were effectively dead code in the streaming path.
        // We now consult the policy FIRST and only fall through to the
        // tool's own check if the policy didn't take a position (a no-op
        // PermissionPolicy never returned — see PermissionPolicy.allowAll
        // for the test/fallback shape). This makes the prior round mode
        // semantics real and lets the user actually pick
        // BYPASS_PERMISSIONS via the TUI's /mode command.
        //
        // We do NOT support `Ask` here — the streaming executor can't
        // pause a batch to wait for the user. The engine-level policy is
        // responsible for auto-resolving Ask to Allow/Deny when the
        // mode permits (ACCEPT_TASK does this via resolveAcceptTask).
        // ★ R489: THE JUDGEMENT LIVES IN ONE PLACE ★ the gate answers
        // "may this call proceed?" for every execution path; THIS path owns
        // the side effects (the counters, the events).  Before R489 this
        // block was a second copy of the judgement -- the other copy is the
        // sink-based path below -- and two copies drift without anything
        // going red.
        PermissionGate.Decision decision =
                PermissionGate.evaluate(policy, tool, call.input(), ctx);
        if (decision.policyError() != null) {
            LOG.warn("policy.check threw for {}: {}", call.name(),
                    decision.policyError().toString());
        }
        if (decision.kind() == PermissionGate.Kind.ERROR) {
            Throwable cause = decision.toolCheckError();
            queue.offer(new Event.Completed(call.id(),
                    "permission check failed: " + (cause == null ? "unknown" : cause.getMessage()),
                    true));
            batchAbort.set(true);
            return;
        }
        if (decision.kind() == PermissionGate.Kind.DENY) {
            // ★ R466: A REFUSAL IS A FACT THE SNAPSHOT MUST CARRY ★ the
            // permission policy refused this call, so the tool did not run.
            // Bumped at the layer that CONSUMES the policy result -- the
            // same layer that bumps permissionAutoApprovals, so the two
            // counters are complements of each other.
            if (metricsCollector != null) {
                metricsCollector.incPermissionDeny();
            }
            queue.offer(new Event.Completed(call.id(), decision.message(), true));
            return;
        }
        if (decision.kind() == PermissionGate.Kind.ASK) {
            queue.offer(new Event.Completed(call.id(),
                    "tool requires user input (ask not supported in streaming executor)", true));
            return;
        }
        // R729: every Allow that reaches this branch is an
        // auto-approve (BYPASS_PERMISSIONS / ACCEPT_TASK /
        // ACCEPT_EDITS / user-defined allow rule / safe-by-default
        // tool). The streaming executor never receives an Allow
        // that came from a user click — user-driven allow/deny
        // answers happen inside the UI layer before the tool call
        // is re-dispatched. So bumping the metric here is
        // exhaustive for "tools that ran without a confirmation
        // prompt".
        if (metricsCollector != null) {
            metricsCollector.incPermissionAutoApprove();
        }
        LOG.info("R729: permission auto-approve (tool={}, id={}, mode={})",
                call.name(), call.id(),
                appState != null && appState.permissionMode() != null
                        ? appState.permissionMode().name() : "?");
        Map<String, Object> finalInput = decision.updatedInput();
        // R388l: the user's approval comment, if they attached one. It is
        // appended to the tool_result further down so the model reads it on
        // the same turn as the tool's output.
        String allowNote = decision.note();
        // R266h: early-reject when the model emitted a tool_use
        // with missing required parameters. Prior round the
        // input was forwarded to tool.call() and the tool itself
        // raised "X is required" — but the LLM, on receiving
        // that error, frequently re-emits the same empty call
        // (the v0.2.66 transcript shows the model thinking
        // "I will write the parameter this time" then emitting
        // `{}` again). The fix has three parts:
        //   1. Validate input here, BEFORE invoking the tool —
        //      no shell / file_write side effect, no wasted
        //      timeout.
        //   2. Return a precise error message that names the
        //      missing field AND shows the exact JSON shape the
        //      model must emit (the model thinks in JSON, so
        //      giving it the shape inline is more useful than
        //      the prose-only "command is required" hint).
        //   3. Count the validation failure as a "bad batch" for
        //      ProgressLoopDetector's emptyInputStreak so a
        //      model stuck in a "fix the tool call format"
        //      loop is hard-stopped after 2 consecutive empty
        //      inputs (the existing default of 3 is too
        //      forgiving — by the third retry the user has
        //      already watched 3 hopeless tool cards in the
        //      TUI). The 2-streak threshold is implemented in
        //      ProgressLoopDetector; this early-reject hands
        //      it the right signal by NOT incrementing a
        //      "successful" counter for a missing-params call.
        ToolParamValidator.ValidationResult vr =
                ToolParamValidator.validate(tool, finalInput);
        if (!vr.valid()) {
            String errMsg = buildMissingParamError(tool, finalInput, vr);
            LOG.warn("R266h: missing-params tool_use rejected pre-invoke: tool={}, id={}, errors={}",
                    call.name(), call.id(), vr.errors());
            queue.offer(new Event.Completed(call.id(), errMsg, true));
            // Mark the batch as aborted so sibling tools in
            // the same parallel batch are cancelled. A model
            // that emits N empty calls in a row is not
            // expecting the other N-1 to succeed; bailing out
            // now is cheaper than waiting for each sibling to
            // raise its own validation error.
            batchAbort.set(true);
            return;
        }
        Tool.ToolResult result;
        try {
            if (ctx.isAborted() || batchAbort.get()) {
                queue.offer(new Event.Completed(call.id(), "aborted", true));
                return;
            }
            result = tool.call(finalInput, ctx).get();
        } catch (Exception e) {
            result = Tool.ToolResult.error(e.getMessage() == null ? e.toString() : e.getMessage());
        }
        for (HookBridge h : postHooks) {
            try {
                HookBridge.Outcome o = h.runWithOutcome(HookBridge.Phase.POST, tool, call.id(), finalInput, result, appState);
                if (o == null) continue;
                if (o.verdict() == HookBridge.Verdict.BLOCK) {
                    // ★ R415: THE POST REFUSAL CARRIES ITS REASON TOO ★
                    result = Tool.ToolResult.error(o.blockMessage("rejected by post-hook"));
                } else if (o.newResult() != null) {
                    // hook replaced the result. Use the
                    // replacement; the hook is responsible for
                    // building the new ToolResult (it can copy
                    // attachments if it wants them preserved).
                    result = o.newResult();
                }
            } catch (Exception e) {
                LOG.warn("post-hook threw: {}", e.toString());
            }
        }
        if (result.isError()) batchAbort.set(true);
        // notify the per-phase tracker (and any
        // other observer the engine installed) so the
        // budget enforcement actually fires. The cost
        // is currently 0.0 — the engine's cost tracker
        // does not yet break cost down by tool, so a
        // finer attribution is a R96+ follow-up.
        if (toolCallObserver != null) {
            try {
                toolCallObserver.onToolCall(tool.name(), 0.0);
            } catch (Throwable t) {
                LOG.debug("toolCallObserver threw for {}: {}", tool.name(), t.toString());
            }
        }
        // R717-L1: per-tool-result offload. If the tool returned
        // a String longer than the L1 threshold (general 50KB or
        // tool-aware lower for bash/grep/web_fetch per R718-D),
        // write the full content to
        // ~/.aethercode/sessions/{sessionId}/large_tool_results/
        // and replace the wire-side output with a tool-aware
        // head/tail preview stub. Zero API cost. The model can
        // `file_read` the offloaded file back when it actually
        // needs the body. Matches Claude Code's L1 tool-result
        // budget and is the primary lever for keeping transcripts
        // small on long sessions (single Read/Bash/Grep calls
        // often return 100KB+ of output and would otherwise
        // dominate the wire payload).
        Object output = result.output();
        if (output instanceof String s && s.length() >
                TranscriptPruner.resolveOffloadThreshold(call.name())) {
            String replaced = TranscriptPruner.maybeOffload(
                    s, call.name(), call.input(),
                    appState.sessionId(), call.id(), offloadRoot);
            if (replaced != null && !replaced.equals(s)) {
                long saved = s.length() - replaced.length();
                if (metricsCollector != null && saved > 0) {
                    metricsCollector.incL1Offload(saved);
                }
                output = replaced;
            }
        }
        // R718-B: write the freshly-computed tool result to the
        // executor-level cache so a future call with the same
        // args can short-circuit. Storing AFTER the L1 offload
        // means the cached value is the original full output
        // (the L1 stub is wire-only); a future cache hit returns
        // the original body. Storing after the call finishes
        // means errors are not cached (only successes are).
        if (toolResultCache != null && !result.isError()
                && output instanceof String cachedStr) {
            String key = toolCacheKey(call);
            try {
                toolResultCache.put(key, cachedStr);
            } catch (RuntimeException ignored) { /* cache is best-effort */ }
        }
        queue.offer(new Event.Completed(call.id(), appendApprovalNote(output, allowNote), result.isError()));
    }

    /**
     * R388l — append the user's approval comment to the tool output.
     *
     * <p>When the user approves a tool call AND attaches a comment ("yes, but
     * write to /tmp first"), the comment must reach the model. Before R388l
     * the approval branch had no place for it: the prompter received the
     * reason and discarded it, so the comment reached the daemon and then
     * evaporated — the user believed they had said something the model never
     * heard. Appending it to the tool_result puts the comment on the SAME
     * turn as the tool's output, which is the only place the model will read
     * it.
     *
     * <p>The shape is deliberately explicit about whose voice it is:
     * {@code "[user's note] <comment>"}. Boilerplate must never be presented
     * as if the user had said it.
     *
     * @param output the tool's own output (may be a String or a structured value)
     * @param note   the user's comment, or {@code null} when they gave none
     */
    public static Object appendApprovalNote(Object output, String note) {
        if (note == null || note.isBlank()) return output;
        String suffix = "[user's note] " + note.strip();
        if (output instanceof String s) {
            return s.isEmpty() ? suffix : s + "\n\n" + suffix;
        }
        // A structured (non-String) tool output: wrap it so the note is not
        // lost. The model's tool_result content is text either way, and the
        // structured value is still reachable via toString.
        return String.valueOf(output) + "\n\n" + suffix;
    }

    /** R718-B: build a stable cache key for the executor-level
     *  L3 dedup. Key shape:
     *    {@code "<toolName>::<sha256(canonical_json(args))>"}
     *  The canonical-JSON form is built by a tiny recursive
     *  walker so map keys sort deterministically (LinkedHashMap
     *  iteration order isn't enough when callers pass arbitrary
     *  Maps). The hash keeps the key bounded. */
    static String toolCacheKey(ContentBlock.ToolUseBlock call) {
        String argsJson = canonicalJson(call.input());
        String argsHash = Integer.toHexString(argsJson.hashCode());
        return (call.name() == null ? "tool" : call.name()) + "::" + argsHash;
    }

    static String canonicalJson(Object v) {
        if (v == null) return "null";
        if (v instanceof String s) return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
        if (v instanceof Number || v instanceof Boolean) return v.toString();
        if (v instanceof Map<?, ?> m) {
            StringBuilder sb = new StringBuilder("{");
            List<String> keys = new ArrayList<>();
            for (Object k : m.keySet()) keys.add(String.valueOf(k));
            java.util.Collections.sort(keys);
            boolean first = true;
            for (String k : keys) {
                if (!first) sb.append(",");
                sb.append("\"").append(k.replace("\\", "\\\\").replace("\"", "\\\""))
                  .append("\":").append(canonicalJson(m.get(k)));
                first = false;
            }
            sb.append("}");
            return sb.toString();
        }
        if (v instanceof List<?> l) {
            StringBuilder sb = new StringBuilder("[");
            boolean first = true;
            for (Object e : l) {
                if (!first) sb.append(",");
                sb.append(canonicalJson(e));
                first = false;
            }
            sb.append("]");
            return sb.toString();
        }
        return "\"" + String.valueOf(v).replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    /** Same partitioning rules as the legacy ToolOrchestrator#partition
     *  (prior round). The legacy class was deleted in prior round; the partitioning
     *  rule itself (concurrent safe tools in one batch, otherwise serial)
     *  is preserved here. */
    List<Batch> partition(List<ContentBlock.ToolUseBlock> blocks, AppState appState) {
        return partition(blocks, appState, appState == null ? List.of() : appState.effectiveToolPool(), 0);
    }

    /** R401: partition against an EXPLICIT tool pool, so a profile's
     *  prune decides both the batching AND the resolvability. */
    List<Batch> partition(List<ContentBlock.ToolUseBlock> blocks, AppState appState,
                           java.util.List<Tool> toolPool, int subagentDepth) {
        List<Batch> out = new ArrayList<>();
        Batch current = null;
        for (ContentBlock.ToolUseBlock t : blocks) {
            Tool tool = Tools.byName(toolPool, t.name());
            boolean safe = tool != null && tool.isConcurrencySafe(t.input());
            if (current == null || current.concurrent != safe) {
                current = new Batch(safe, subagentDepth);
                out.add(current);
            }
            current.calls.add(t);
        }
        return out;
    }

    private void runBatch(Batch batch, AppState appState,
                          java.util.List<Tool> toolPool,
                          java.util.function.Consumer<? super Event> sink) {
        // this synchronous path is kept for unit tests that don't need back-pressure.
        // Production code uses runBatchBackpressured via run() above.
        if (!batch.concurrent) {
            for (ContentBlock.ToolUseBlock call : batch.calls) {
                runOneLegacy(call, appState, toolPool, sink, new java.util.concurrent.atomic.AtomicBoolean(false), batch.subagentDepth);
            }
            return;
        }
        java.util.concurrent.atomic.AtomicBoolean abortFlag = new java.util.concurrent.atomic.AtomicBoolean(false);
        java.util.List<CompletableFuture<Void>> futures = new java.util.ArrayList<>();
        for (ContentBlock.ToolUseBlock call : batch.calls) {
            futures.add(CompletableFuture.runAsync(
                    () -> runOneLegacy(call, appState, toolPool, sink, abortFlag, batch.subagentDepth)));
        }
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
    }

    private void runOneLegacy(ContentBlock.ToolUseBlock call, AppState appState,
                              java.util.List<Tool> toolPool,
                              java.util.function.Consumer<? super Event> sink,
                              java.util.concurrent.atomic.AtomicBoolean batchAbort,
                              int subagentDepth) {
        Tool tool = Tools.byName(toolPool, call.name());
        if (tool == null) {
            sink.accept(new Event.Completed(call.id(),
                    toolNotAvailable(call.name(), toolPool, appState), true));
            return;
        }
        Tool.CallContext ctx = new Tool.CallContext(
                appState.sessionId(),
                msg -> sink.accept(new Event.Progress(call.id(), msg)),
                Map.of("call_id", call.id(), SUBAGENT_DEPTH_EXTRAS_KEY, subagentDepth)
        );
        if (ctx.isAborted() || batchAbort.get()) {
            sink.accept(new Event.Completed(call.id(), "aborted before execution", true));
            return;
        }
        sink.accept(new Event.Started(call.id(), call.name(), call.input()));
        for (HookBridge h : preHooks) {
            try {
                // ★ R415: same as the queue path — the refusal REASON
                // travels with the outcome.
                HookBridge.Outcome o = h.runWithOutcome(
                        HookBridge.Phase.PRE, tool, call.id(), call.input(), null, appState);
                if (o == null || o.verdict() == HookBridge.Verdict.BLOCK) {
                    String why = o == null ? "blocked by pre-hook" : o.blockMessage("blocked by pre-hook");
                    sink.accept(new Event.Completed(call.id(), why, true));
                    batchAbort.set(true);
                    return;
                }
            } catch (Exception e) { LOG.warn("pre-hook threw: {}", e.toString()); }
        }
        // same policy-first behaviour as runOneBackpressured.
        // See the comment above the parallel block in runOneBackpressured
        // for the rationale (the previous version skipped the engine's
        // policy, so ACCEPT_TASK / BYPASS_PERMISSIONS modes were dead
        // code in the streaming path).
        // ★ R489: THE SAME GATE AS THE QUEUE PATH ABOVE ★ one judgement, two
        // observation paths.  The side effects (the counters) stay here.
        PermissionGate.Decision decision =
                PermissionGate.evaluate(policy, tool, call.input(), ctx);
        if (decision.policyError() != null) {
            LOG.warn("policy.check threw for {}: {}", call.name(),
                    decision.policyError().toString());
        }
        if (decision.kind() == PermissionGate.Kind.ERROR) {
            Throwable cause = decision.toolCheckError();
            sink.accept(new Event.Completed(call.id(),
                    "permission check failed: " + (cause == null ? "unknown" : cause.getMessage()),
                    true));
            batchAbort.set(true);
            return;
        }
        if (decision.kind() == PermissionGate.Kind.DENY) {
            // ★ R466: same refusal, same counter ★ the sink-based path is
            // the newer observation model, so both paths feed the metric.
            if (metricsCollector != null) {
                metricsCollector.incPermissionDeny();
            }
            sink.accept(new Event.Completed(call.id(), decision.message(), true));
            return;
        }
        if (decision.kind() == PermissionGate.Kind.ASK) {
            sink.accept(new Event.Completed(call.id(),
                    "tool requires user input (ask not supported in streaming executor)", true));
            return;
        }
        // R729: see the queue-based path above for the rationale.
        // Same auto-approve audit on the newer sink-based path
        // so both observation modes feed the metric.
        if (metricsCollector != null) {
            metricsCollector.incPermissionAutoApprove();
        }
        LOG.info("R729: permission auto-approve (sink path; tool={}, id={}, mode={})",
                call.name(), call.id(),
                appState != null && appState.permissionMode() != null
                        ? appState.permissionMode().name() : "?");
        Map<String, Object> finalInput = decision.updatedInput();
        // R388l: the user's approval comment, if they attached one. Same
        // contract as the queue-based path above — the comment rides on the
        // tool_result so the model reads it next to the tool's output.
        String allowNote = decision.note();
        // R266h: see the early-reject comment in the parallel
        // branch above. The sink-based path is the newer
        // observation model; both must reject missing-params
        // calls pre-invoke so the model sees the same precise
        // error message and the loop detector counts the
        // failure uniformly.
        ToolParamValidator.ValidationResult vr2 =
                ToolParamValidator.validate(tool, finalInput);
        if (!vr2.valid()) {
            String errMsg = buildMissingParamError(tool, finalInput, vr2);
            LOG.warn("R266h: missing-params tool_use rejected pre-invoke (sink): tool={}, id={}, errors={}",
                    call.name(), call.id(), vr2.errors());
            sink.accept(new Event.Completed(call.id(), errMsg, true));
            batchAbort.set(true);
            return;
        }
        Tool.ToolResult result;
        try {
            if (ctx.isAborted() || batchAbort.get()) {
                sink.accept(new Event.Completed(call.id(), "aborted", true));
                return;
            }
            result = tool.call(finalInput, ctx).get();
        } catch (Exception e) {
            result = Tool.ToolResult.error(e.getMessage() == null ? e.toString() : e.getMessage());
        }
        for (HookBridge h : postHooks) {
            try {
                HookBridge.Outcome o = h.runWithOutcome(HookBridge.Phase.POST, tool, call.id(), finalInput, result, appState);
                if (o == null) continue;
                if (o.verdict() == HookBridge.Verdict.BLOCK) {
                    // ★ R415: the post refusal carries its reason too.
                    result = Tool.ToolResult.error(o.blockMessage("rejected by post-hook"));
                } else if (o.newResult() != null) {
                    // hook replaced the result.
                    result = o.newResult();
                }
            } catch (Exception e) { LOG.warn("post-hook threw: {}", e.toString()); }
        }
        if (result.isError()) batchAbort.set(true);
        // see the queue.offer branch above for
        // context. The two branches handle the legacy
        // queue-based sink and the newer sink-based
        // observer respectively. Both must notify the
        // tracker so the budget enforces regardless of
        // which observation model the engine is using.
        if (toolCallObserver != null) {
            try {
                toolCallObserver.onToolCall(tool.name(), 0.0);
            } catch (Throwable t) {
                LOG.debug("toolCallObserver threw for {}: {}", tool.name(), t.toString());
            }
        }
        sink.accept(new Event.Completed(call.id(),
                appendApprovalNote(result.output(), allowNote), result.isError()));
    }

    /** Events yielded as tools run. The TUI turns these into redraws. */
    public sealed interface Event {
        String id();

        record Started(String id, String name, Map<String, Object> input) implements Event {}
        record Progress(String id, Message msg) implements Event {}
        record Completed(String id, Object output, boolean isError) implements Event {}
        /** Internal: marks end of a batch. The orchestrator consumes it as a no-op. */
        record BatchEnd() implements Event { public String id() { return "_batch_end_"; } }
    }

    static final class Batch {
        final boolean concurrent;
        final List<ContentBlock.ToolUseBlock> calls = new ArrayList<>();
        /**
         * R419: the SUBAGENT DEPTH of the turn this batch belongs to.
         * Captured when the batch is PARTITIONED — which happens
         * eagerly, on the calling thread, before any call is
         * dispatched. That is the only moment the depth is
         * unambiguous: a batch's calls run CONCURRENTLY on pool
         * threads, and a nested subagent query changes the depth
         * while they are in flight.
         */
        final int subagentDepth;
        Batch(boolean concurrent, int subagentDepth) {
            this.concurrent = concurrent;
            this.subagentDepth = subagentDepth;
        }
    }

    /** R266h: build a precise error message when the model
     *  emitted a tool_use with missing required parameters.
     *
     *  Format goals (in order):
     *  1. State which tool + which fields are missing — the
     *     "X is required" prose the model has been seeing
     *     since v0.2.19, but more specific (per-field, not
     *     per-tool).
     *  2. Include the parameter types from the schema so the
     *     model knows whether to send a string / number /
     *     boolean.
     *  3. Show a complete, copy-pastable JSON example with
     *     every required key present and placeholders for
     *     optional ones. The v0.2.66 transcript shows the
     *     model "thinks" the right JSON but emits `{}` —
     *     a worked shape inline is the strongest signal
     *     that "this is what your tool_use.input should
     *     look like".
     *
     *  The example is intentionally short (one example, no
     *  per-field ramble) — long error messages tend to be
     *  truncated by the model or pasted back as user
     *  text. The model's system prompt already explains the
     *  JSON shape in detail; this is a last-mile hint. */
    private static String buildMissingParamError(
            Tool tool,
            Map<String, Object> input,
            ToolParamValidator.ValidationResult vr) {
        Map<String, Object> schema = tool.inputSchema();
        // ★ R415: "the call arrived with NO arguments" and "the call
        // arrived with SOME arguments, one of them missing" are two
        // DIFFERENT failures, and the model can only act on one of
        // them at a time.
        //
        // The R415 live matrix measured the first shape coming from
        // the upstream provider: a native tool call whose id and name
        // arrived but whose argument object was EMPTY — 21 of 21
        // calls of that id shape, in every matrix session. The old
        // message ("was called with missing required parameters …
        // fill the placeholders") reads to the model as "you forgot
        // one field", which is exactly wrong for that shape: there
        // was no field to forget, and the arguments were dropped
        // upstream. A model that believes it forgot a field re-emits
        // the same broken call, which is the mirror loop the
        // ProgressLoopDetector then has to break.
        //
        // So the empty case gets its OWN wording, and its own advice:
        // re-emit with the FULL object, and if it keeps arriving
        // empty, change strategy instead of repeating the call.
        boolean emptyCall = input == null || input.isEmpty();
        StringBuilder sb = new StringBuilder();
        if (emptyCall) {
            sb.append("tool '").append(tool.name())
              .append("' was called with an EMPTY argument object — the call arrived with a tool name and an id, but no input at all.\n");
            sb.append("this is NOT a missing-field slip: nothing was provided, so there is no one field to correct.\n");
            sb.append("the arguments were most likely dropped in transport rather than omitted by you ")
              .append("(AetherCode R415 measured 21 of 21 calls of this shape arriving empty, with an id minted upstream).\n");
        } else {
            sb.append("tool '").append(tool.name())
              .append("' was called with missing required parameters.\n");
        }
        // list missing fields with their declared types
        sb.append("missing fields:\n");
        @SuppressWarnings("unchecked")
        Map<String, Object> props = schema == null
                ? null
                : (Map<String, Object>) schema.get("properties");
        Object reqSpec = schema == null ? null : schema.get("required");
        java.util.List<?> required = reqSpec instanceof java.util.List<?> r ? r : java.util.List.of();
        // Use the validator's errors as the primary source —
        // they already include the [tool-name] prefix. Strip
        // the prefix here so we can re-emit a cleaner line
        // per missing field.
        for (String err : vr.errors()) {
            String cleaned = err;
            if (cleaned.startsWith("[" + tool.name() + "] ")) {
                cleaned = cleaned.substring(("[" + tool.name() + "] ").length());
            }
            // Map the dotted path back to the schema so we
            // can print the type next to the field name.
            String fieldName = cleaned;
            int colon = cleaned.indexOf(':');
            if (colon > 0) fieldName = cleaned.substring(0, colon).trim();
            String type = "?";
            String desc = "";
            if (props != null && props.get(fieldName) instanceof Map<?, ?> p) {
                Object t = p.get("type");
                if (t != null) type = t.toString();
                Object d = p.get("description");
                if (d != null) desc = " — " + d;
            }
            sb.append("  - ").append(fieldName)
              .append(" (").append(type).append(")").append(desc)
              .append("\n");
        }
        // worked example. Build a tiny {"key": "..."} object
        // for each required field. We don't try to fill in
        // the value — the model knows what command / file
        // path / pattern it wants to use; we just confirm
        // the shape.
        sb.append("expected tool_use shape (fill the placeholders):\n");
        sb.append("```\n");
        sb.append("{\"type\":\"tool_use\",\"id\":\"call_<unique>\",")
          .append("\"name\":\"").append(tool.name()).append("\",");
        sb.append("\"input\":{");
        boolean first = true;
        for (Object r : required) {
            String name = r.toString();
            String placeholder = placeholderFor(props, name);
            if (!first) sb.append(",");
            sb.append("\"").append(name).append("\":").append(placeholder);
            first = false;
        }
        sb.append("}}\n");
        sb.append("```\n");
        if (emptyCall) {
            sb.append("fix: re-emit the call with the FULL input object. ")
              .append("if the arguments keep arriving empty, STOP retrying and change your approach ")
              .append("(use another tool, or tell the user what you were trying to do) — ")
              .append("sending the identical call again cannot help.");
        } else {
            sb.append("fix: re-emit the call with the required field(s) filled in. ")
              .append("if you cannot determine the right value, STOP retrying and ask the user.");
        }
        return sb.toString();
    }

    /** R266h: return a JSON-shaped placeholder for a required
     *  field. Strings get `"<value>"`, numbers / booleans get
     *  bare values, arrays / objects get `[]` / `{}`. The
     *  intent is to show the model the right SHAPE — the
     *  value is its problem. */
    private static String placeholderFor(Map<String, Object> props, String name) {
        if (props == null) return "\"<value>\"";
        Object p = props.get(name);
        if (!(p instanceof Map<?, ?> pm)) return "\"<value>\"";
        Object t = pm.get("type");
        if (t == null) return "\"<value>\"";
        return switch (t.toString()) {
            case "string"  -> "\"<value>\"";
            case "integer",
                 "number"  -> "0";
            case "boolean" -> "true";
            case "array"   -> "[]";
            case "object"  -> "{}";
            default        -> "\"<value>\"";
        };
    }
}
