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

import org.aethercode.core.permission.PermissionMode;
import org.aethercode.core.stream.StreamEvent;
import org.aethercode.memory.ProjectMemoryCompressor;
import org.aethercode.core.llm.ChatClient;
import org.aethercode.core.message.Message;
import org.aethercode.permission.categorize.RiskExplanation;
import org.aethercode.permission.prompt.ConsentOption;
import org.aethercode.permission.prompt.ConsentOptionMatrix;
import org.aethercode.protocol.jsonrpc.JsonRpcError;
import org.aethercode.protocol.jsonrpc.JsonRpcMessage;
import org.aethercode.protocol.jsonrpc.JsonRpcNotification;
import org.aethercode.protocol.jsonrpc.JsonRpcProtocolException;
import org.aethercode.protocol.server.JsonRpcDispatcher;
import org.aethercode.sdk.AetherCodeEngine;
import org.aethercode.sdd.SddOrchestrator;
import org.aethercode.sdd.SddPhaseState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.aethercode.core.eval.AgentRunner;
import org.aethercode.core.eval.EvalMetricApplicability;
import org.aethercode.core.eval.EvalRequest;
import org.aethercode.core.eval.EvalResult;
import org.aethercode.core.transcript.CodeCheckpointStore;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 *
 * registers the AetherCode-specific JSON-RPC methods on a
 * {@link JsonRpcDispatcher} and wires them to a live
 * {@link AetherCodeEngine}.
 *
 * <p>Methods exposed:
 * <ul>
 *   <li>{@code ping} —liveness check; returns server version + uptime</li>
 *   <li>{@code getState} —engine state snapshot (model, mode, tool count, ...)</li>
 *   <li>{@code listTools} —list of registered tools</li>
 *   <li>{@code setModel} —change the model at runtime</li>
 *   <li>{@code setPermissionMode} —change the permission mode at runtime</li>
 *   <li>{@code setProfile} —override the intent classifier's profile
 *       for a session ("auto" to hand it back)</li>
 *   <li>{@code setSystemPrompt} —replace the engine system prompt</li>
 *   <li>{@code query} —start a new query; streams events via
 *       {@code stream_event} notifications; returns the run id
 *       (and the first turn's task id) immediately</li>
 *   <li>{@code cancel} —cancel a running query by run id</li>
 *   <li>{@code listSessions} —list saved sessions (if SessionStore wired)</li>
 *   <li>{@code loadSession} —switch the engine to a saved session</li>
 *   <li>{@code listTasks} —legacy: list of in-flight + recent tasks</li>
 *   <li>{@code listProjects} —legacy: list of recent projects (cwds)</li>
 *   <li>{@code switchProject} —legacy: switch the engine's cwd</li>
 *   <li>{@code permission_response} —legacy: client reply to a
 *       {@code permission_request} notification. The {@code requestId}
 *       in the params matches the one in the notification.</li>
 *   <li>{@code getMetrics} —R77: per-engine metrics snapshot</li>
 *   <li>{@code getTraces} —R78: recent span recorder snapshot
 *       ({@code {inFlight, completed, traces: [...]}})</li>
 *   <li>{@code getTrace} —R79: single-trace snapshot
 *       ({@code {traceId, inFlight, completed, spans: [...]}});
 *       requires a {@code traceId} parameter</li>
 * </ul>
 *
 * <p>Notifications emitted by the server:
 * <ul>
 *   <li>{@code stream_event} —a single {@link StreamEvent} from the engine,
 *       wrapped as {@code {runId, event}}</li>
 *   <li>{@code task_state} —task lifecycle: {@code {taskId, status, runId?}}</li>
 *   <li>{@code log} —log lines (level + message), useful for the TUI console panel</li>
 *   <li>{@code permission_request} —legacy: a tool call needs a
 *       permission decision. Params: {@code {requestId, runId, tool,
 *       input, reason, riskLevel}}. The client must reply with a
 *       {@code permission_response} method call.</li>
 * </ul>
 */
public class AetherCodeMethods {

    private static final Logger LOG = LoggerFactory.getLogger(AetherCodeMethods.class);

    public static final String NOTIFY_STREAM_EVENT       = "stream_event";
    public static final String NOTIFY_TASK_STATE         = "task_state";
    public static final String NOTIFY_LOG                = "log";
    public static final String NOTIFY_PERMISSION_REQUEST = "permission_request";

    /** the {@code kind} value embedded in a
     *  {@link #NOTIFY_TASK_STATE} notification when the
     *  in-session todo list changes (the model just called
     *  {@code todo_write}). The desktop's Plan tab subscribes
     *  to {@code kind=todo_update} and replaces its local
     *  snapshot on every emission. The payload is the full
     *  new list (aethercode model: the model sends the entire
     *  list on every call so the renderer never has to diff). */
    public static final String TODO_UPDATE_KIND          = "todo_update";
    /**
     * a session's cwd changed (via switchProject or
     *  the next time the engine's setCwd is called). The
     *  TUI / Desktop uses this to refresh the cwd pill
     *  in the Header and to invalidate any cached
     *  project-memory view. Payload: { sessionId, oldCwd,
     *  newCwd, atMs }. */
    public static final String NOTIFY_CWD_CHANGED        = "cwd_changed";
    /**
     * R393: a session got a SHORT, model-written title (the session
     * list used to show the user's whole first prompt).
     *
     * <p>The title is computed on a background thread, so the list
     * cannot simply re-read it — the renderer is told instead, and
     * updates that one row. Payload: { sessionId, title, atMs }.
     */
    public static final String NOTIFY_SESSION_TITLE      = "session_title";
    /**
     * a low-risk tool call was auto-approved by
     * the daemon (the user had {@code autoApproveLowRisk}
     * enabled, default true). Payload: { tool, input,
     * reason, sessionId, requestId (synthetic, "auto-..."),
     * atMs }. The UI uses this to surface an
     * "auto-allowed: N" StatusBar badge so the user
     * always knows the daemon short-circuited a prompt
     * on their behalf —no silent approvals.
     */
    public static final String NOTIFY_PERMISSION_AUTO_APPROVED = "permission_auto_approved";

    // per-method tags surfaced via /api/methods so the
    // R121 raw-RPC command palette can group / filter the
    // 50+ RPCs. Each method is annotated with one or more
    // tags from this fixed set. The renderer uses them for
    // two purposes: (1) chip-style filters in the palette
    // ("show me the engine-state write RPCs"), and (2)
    // a future group-collapsed view ("Permissions" / "Engine"
    // / "Workflow"). Tags are static so a renderer can
    // pre-render the filter bar without waiting for the
    // daemon to respond.
    //
    // The set is intentionally small (14 tags) so the
    // palette's chip row stays one line. Adding more would
    // push the user into a "which of these 30 chips do I
    // want" decision —diminishing returns.
    public static final String TAG_READ         = "read";        // read-only, no state change
    public static final String TAG_WRITE        = "write";       // mutates daemon state
    public static final String TAG_ENGINE       = "engine";      // engine configuration
    public static final String TAG_SESSION      = "session";     // session lifecycle
    public static final String TAG_PERMISSION   = "permission";  // permission policy
    public static final String TAG_LOOP         = "loop";        // loop detector
    public static final String TAG_TOOLS        = "tools";       // tool pool
    public static final String TAG_WORKFLOW     = "workflow";    // workflow mgmt
    public static final String TAG_MEMORY       = "memory";      // memory store
    public static final String TAG_TASK         = "task";        // task board
    public static final String TAG_SKILL        = "skill";       // skill registry
    public static final String TAG_AGENT        = "agent";       // agent registry
    public static final String TAG_PROJECT      = "project";     // project switch
    public static final String TAG_DIAGNOSTIC   = "diagnostic";  // ping, metrics, traces

    /**
     * canonical method →tags map. Keys are the
     * exact RPC names the daemon answers to; values are
     * the tag set surfaced via {@code /api/methods}.
     * The map is static (built once at class init) so
     * {@code /api/methods} is O(1) and the renderer
     * doesn't pay a per-call allocation.
     *
     * <p>★ R437 (B18 + B19): this map IS the published surface, so it
     * has to be the served surface — name for name, in BOTH
     * directions. It used to be neither: 62 served methods were
     * missing from it (so {@code /api/methods} HID a third of what
     * the daemon answers to) and 7 names nobody serves were in
     * it (so it published capabilities that −32601 on every transport).
     * The gate {@code scripts/check-rpc-published-surface.py} now
     * recomputes the served surface from the source and compares it
     * with this map, both ways.
     *
     * <p>Maintenance rule: when a new RPC is added, add
     * the same name here with the appropriate tag(s). The
     * {@code AetherCodeMethodsR124Test} suite pins that every tag
     * string is one of the known ones and that read and write are
     * mutually exclusive; {@code scripts/check-rpc-published-surface.py}
     * pins that no served method is missing from here and that no
     * unserved name is in here.
     */
    public static final Map<String, String[]> METHOD_TAGS;
    static {
        Map<String, String[]> m = new java.util.LinkedHashMap<>();
        // Diagnostic
        m.put("ping",                                  new String[]{TAG_READ, TAG_DIAGNOSTIC});
        // richer health snapshot than ping (model + idle
        // time + lastError + pendingPermissionCount + healthy bool).
        m.put("engineHealth",                          new String[]{TAG_READ, TAG_DIAGNOSTIC});
        m.put("getMetrics",                            new String[]{TAG_READ, TAG_DIAGNOSTIC});
        m.put("getTraces",                             new String[]{TAG_READ, TAG_DIAGNOSTIC});
        m.put("getTrace",                              new String[]{TAG_READ, TAG_DIAGNOSTIC});
        m.put("getEngineStats",                        new String[]{TAG_READ, TAG_DIAGNOSTIC});
        // Engine config (read)
        m.put("getState",                              new String[]{TAG_READ, TAG_ENGINE});
        m.put("getSystemPrompt",                       new String[]{TAG_READ, TAG_ENGINE});
        m.put("getSystemPromptSection",                new String[]{TAG_READ, TAG_ENGINE});
        m.put("getPhaseBudget",                        new String[]{TAG_READ, TAG_ENGINE});
        m.put("listModels",                            new String[]{TAG_READ, TAG_ENGINE});
        // R282: registry-backed model catalog (replaces
        // the legacy costTracker-only listModels for the
        // Settings picker path).
        m.put("listAvailableModels",                    new String[]{TAG_READ});
        // Engine config (write)
        m.put("setModel",                              new String[]{TAG_WRITE, TAG_ENGINE});
        m.put("setPermissionMode",                     new String[]{TAG_WRITE, TAG_ENGINE, TAG_PERMISSION});
        // R401: the profile override — same shape as the permission
        // mode: a per-session write that changes what the engine may
        // do on the next turn.
        m.put("setProfile",                            new String[]{TAG_WRITE, TAG_ENGINE, TAG_PERMISSION});
        m.put("setLoopDetectorThresholds",             new String[]{TAG_WRITE, TAG_ENGINE, TAG_LOOP});
        m.put("setAutoApproveLowRisk",                 new String[]{TAG_WRITE, TAG_ENGINE, TAG_PERMISSION});
        m.put("setAutoApproveMediumHigh",              new String[]{TAG_WRITE, TAG_ENGINE, TAG_PERMISSION});
        // R437 (B18): the runtime knobs the daemon serves but the
        // published surface did not name. Every served method must
        // appear here -- the gate scripts/check-rpc-published-
        // surface.py compares this map with the surface the daemon
        // really answers to, in BOTH directions.
        m.put("setAutoRestart",                       new String[]{TAG_WRITE, TAG_ENGINE});
        m.put("setContinuationStopped",               new String[]{TAG_WRITE, TAG_ENGINE});
        m.put("setSkipConfirmation",                  new String[]{TAG_WRITE, TAG_ENGINE});
        m.put("setTurnBudget",                        new String[]{TAG_WRITE, TAG_ENGINE});
        // 3-layer memory surface. Read methods are
        // tagged "read" (no state change); write methods
        // are tagged "write" + "memory". A future R-round
        // could collapse these into a single
        // "memory.{scope}.{action}" shape, but the
        // flat names are easier to wire from the
        // renderer's typed wrapper.
        m.put("getMemory",                             new String[]{TAG_READ, TAG_MEMORY});
        m.put("setMemory",                             new String[]{TAG_WRITE, TAG_MEMORY});
        m.put("listMemory",                            new String[]{TAG_READ, TAG_MEMORY});
        m.put("deleteMemory",                          new String[]{TAG_WRITE, TAG_MEMORY});
        m.put("compressProjectMemory",                new String[]{TAG_WRITE, TAG_MEMORY});
        // cwd is bound to the session, not the
        // engine. switchProject is a session-scoped
        // write that also invalidates the project
        // memory cache for the old cwd.
        m.put("switchProject",                         new String[]{TAG_WRITE, TAG_PROJECT});
        m.put("setSystemPrompt",                       new String[]{TAG_WRITE, TAG_ENGINE});
        m.put("setPhase",                              new String[]{TAG_WRITE, TAG_ENGINE});
        m.put("setPhaseBudget",                        new String[]{TAG_WRITE, TAG_ENGINE});
        m.put("setConcurrencyProfile",                 new String[]{TAG_WRITE, TAG_ENGINE});
        m.put("switchProvider",                        new String[]{TAG_WRITE, TAG_ENGINE});
        // R285: hot-swap just the variant without
        // touching the provider / model. The
        // renderer's Quality dropdown calls this;
        // switchProvider stays reserved for the
        // model picker.
        m.put("switchVariant",                         new String[]{TAG_WRITE, TAG_ENGINE});
        // Permission
        m.put("permissionResponse",                    new String[]{TAG_WRITE, TAG_PERMISSION});
        m.put("permissionPolicyOverride",              new String[]{TAG_WRITE, TAG_PERMISSION});
        // live status of the permission queue.
        m.put("getPermissionStatus",                   new String[]{TAG_READ, TAG_PERMISSION});
        m.put("loopAck",                               new String[]{TAG_WRITE, TAG_LOOP});
        m.put("getSkipStats",                          new String[]{TAG_READ, TAG_PERMISSION});
        // R437 (B18): the permission/* + grants/* surface (R367's
        // second transport). `permission/list` only READS -- it does
        // not record a decision => it is a read.
        m.put("permission/list",                      new String[]{TAG_READ, TAG_PERMISSION});
        m.put("permission/clear",                     new String[]{TAG_WRITE, TAG_PERMISSION});
        m.put("permission/revoke",                    new String[]{TAG_WRITE, TAG_PERMISSION});
        // R492: the permission trail's READ side. It only reads the
        // audit file -- it decides nothing, installs no rule and
        // writes no file.
        m.put("permission/audit",                     new String[]{TAG_READ, TAG_PERMISSION});
        m.put("grants/list",                          new String[]{TAG_READ, TAG_PERMISSION});
        m.put("grants/setPreset",                     new String[]{TAG_WRITE, TAG_PERMISSION});
        m.put("grants/revoke",                        new String[]{TAG_WRITE, TAG_PERMISSION});
        m.put("grants/clear",                         new String[]{TAG_WRITE, TAG_PERMISSION});
        m.put("getPermissionModeSuggestion",          new String[]{TAG_READ, TAG_PERMISSION});
        // Session
        m.put("listSessions",                          new String[]{TAG_READ, TAG_SESSION});
        // R388n: rename a session (set its display title).
        m.put("session/rename",                        new String[]{TAG_WRITE, TAG_SESSION});
        // R379: per-session token accounting.
        m.put("session/tokens",                          new String[]{TAG_READ, TAG_SESSION});
        // R379: roll the transcript back to an earlier user message.
        m.put("rewind",                                  new String[]{TAG_WRITE, TAG_SESSION});
        // R388n: the checkpoint surface — the FILES, not just the
        // conversation.
        m.put("checkpoints/list",                        new String[]{TAG_READ, TAG_SESSION});
        m.put("checkpoints/restore",                     new String[]{TAG_WRITE, TAG_SESSION});
        m.put("checkpoints/summarize",                   new String[]{TAG_WRITE, TAG_SESSION});
        m.put("loadSession",                           new String[]{TAG_READ, TAG_SESSION});
        m.put("createSession",                         new String[]{TAG_WRITE, TAG_SESSION});
        m.put("deleteSession",                         new String[]{TAG_WRITE, TAG_SESSION});
        // R710: trash surface. The session/trash RPC is a
        // multi-action endpoint (empty / restoreId / count);
        // the read-only "list trashed" path is no longer
        // routed through here — desktop uses
        // listSessions({ trashed: true }) (READ), which is
        // the more discoverable path. Tagging session/trash
        // as WRITE keeps R124's read/write mutual-exclusivity
        // contract intact and surfaces the destructive
        // intent in the RPC palette filter.
        m.put("session/softDelete",                    new String[]{TAG_WRITE, TAG_SESSION});
        m.put("session/restore",                      new String[]{TAG_WRITE, TAG_SESSION});
        m.put("session/trash",                         new String[]{TAG_WRITE, TAG_SESSION});
        m.put("listEngines",                           new String[]{TAG_READ, TAG_SESSION});
        m.put("createEngine",                          new String[]{TAG_WRITE, TAG_SESSION});
        m.put("deleteEngine",                          new String[]{TAG_WRITE, TAG_SESSION});
        m.put("setActiveEngine",                       new String[]{TAG_WRITE, TAG_SESSION});
        m.put("getActiveEngine",                       new String[]{TAG_READ, TAG_SESSION});
        // R437 (B18): the per-session task summary -- the user asked
        // for a summary regardless of pass/fail. It is a READ: the
        // handler's own javadoc says "Read-only, no side effects" --
        // it returns the SessionStats snapshot and writes nothing.
        // (The summary is WRITTEN, but the RPC does not write it.)
        m.put("summary",                              new String[]{TAG_READ, TAG_SESSION});
        // Tools
        m.put("listTools",                             new String[]{TAG_READ, TAG_TOOLS});
        m.put("listToolActions",                       new String[]{TAG_READ, TAG_TOOLS});
        // Tasks
        m.put("listTasks",                             new String[]{TAG_READ, TAG_TASK});
        m.put("createTask",                            new String[]{TAG_WRITE, TAG_TASK});
        m.put("updateTaskStatus",                      new String[]{TAG_WRITE, TAG_TASK});
        m.put("retrySubTask",                          new String[]{TAG_WRITE, TAG_TASK});
        // Workflow
        m.put("listWorkflows",                         new String[]{TAG_READ, TAG_WORKFLOW});
        m.put("getWorkflow",                           new String[]{TAG_READ, TAG_WORKFLOW});
        m.put("runWorkflow",                           new String[]{TAG_WRITE, TAG_WORKFLOW});
        m.put("writeWorkflow",                         new String[]{TAG_WRITE, TAG_WORKFLOW});
        m.put("deleteWorkflow",                        new String[]{TAG_WRITE, TAG_WORKFLOW});
        m.put("listCwdFiles",                          new String[]{TAG_READ, TAG_WORKFLOW});
        // R437 (B18): the spec-driven-development surface. A run IS a
        // workflow, so it files under the workflow tag.
        m.put("sdd.status",                           new String[]{TAG_READ, TAG_WORKFLOW});
        m.put("sdd.listRuns",                         new String[]{TAG_READ, TAG_WORKFLOW});
        m.put("sdd.start",                            new String[]{TAG_WRITE, TAG_WORKFLOW});
        m.put("sdd.advance",                          new String[]{TAG_WRITE, TAG_WORKFLOW});
        m.put("sdd.abort",                            new String[]{TAG_WRITE, TAG_WORKFLOW});
        // Memory
        // R435: `listMemory` / `deleteMemory` are ALSO put above (in
        // the 3-layer memory surface block) -- the second copy won,
        // because a LinkedHashMap's `put` on an existing key replaces
        // the value but keeps the ORIGINAL position. The earlier copy
        // is the dead one; it is kept (not deleted) because it fixes
        // where the name sits in /api/methods' output.
        // R420m: the FILE-based memory surface is readMemoryFile /
        // writeMemoryFile / deleteMemoryFile / listMemoryFiles. The
        // map used to advertise readMemory / writeMemory — names no
        // RPC has ever answered to (the file-based handlers are the
        // real ones), so /api/methods listed two spellings that
        // -32601 on BOTH transports while the four live names were
        // missing from the map entirely.
        m.put("listMemoryFiles",                       new String[]{TAG_READ, TAG_MEMORY});
        m.put("readMemoryFile",                        new String[]{TAG_READ, TAG_MEMORY});
        m.put("writeMemoryFile",                       new String[]{TAG_WRITE, TAG_MEMORY});
        m.put("deleteMemoryFile",                      new String[]{TAG_WRITE, TAG_MEMORY});
        // Skills
        m.put("listSkills",                            new String[]{TAG_READ, TAG_SKILL});
        m.put("getSkillBody",                          new String[]{TAG_READ, TAG_SKILL});
        m.put("reloadSkills",                          new String[]{TAG_WRITE, TAG_SKILL});
        // install a SKILL.md into the user- or
        // project-tier root + auto-reload. Powers the
        // desktop's /skill add slash command.
        m.put("addSkill",                             new String[]{TAG_WRITE, TAG_SKILL});
        m.put("reloadRegistries",                       new String[]{TAG_WRITE, TAG_SKILL});
        // Agents
        m.put("listAgents",                            new String[]{TAG_READ, TAG_AGENT});
        // R379: mark an agent as the session default.
        m.put("agent/setDefault",                        new String[]{TAG_WRITE, TAG_AGENT});
        m.put("getAgentBody",                          new String[]{TAG_READ, TAG_AGENT});
        m.put("createAgent",                           new String[]{TAG_WRITE, TAG_AGENT});
        m.put("updateAgent",                           new String[]{TAG_WRITE, TAG_AGENT});
        m.put("deleteAgent",                           new String[]{TAG_WRITE, TAG_AGENT});
        m.put("reloadAgents",                          new String[]{TAG_WRITE, TAG_AGENT});
        // R437 (B18): the sub-agent control surface (the dashboard
        // reads, the rest act) + the multi-agent ensemble runner.
        m.put("subagentDashboard",                    new String[]{TAG_READ, TAG_AGENT});
        m.put("subagentCancel",                       new String[]{TAG_WRITE, TAG_AGENT});
        m.put("subagentRetry",                        new String[]{TAG_WRITE, TAG_AGENT});
        m.put("subagentResetCircuit",                 new String[]{TAG_WRITE, TAG_AGENT});
        m.put("subagentResetAllCircuits",             new String[]{TAG_WRITE, TAG_AGENT});
        m.put("subagentSetQuota",                     new String[]{TAG_WRITE, TAG_AGENT});
        m.put("ensemble/run",                         new String[]{TAG_WRITE, TAG_AGENT});
        // Projects
        m.put("listProjects",                          new String[]{TAG_READ, TAG_PROJECT});
        // R437 (B18): the git worktree surface. A worktree is a
        // project-scoped checkout, so it files under the project tag.
        m.put("listWorktrees",                        new String[]{TAG_READ, TAG_PROJECT});
        m.put("worktreeStatus",                       new String[]{TAG_READ, TAG_PROJECT});
        m.put("addWorktree",                          new String[]{TAG_WRITE, TAG_PROJECT});
        m.put("mergeWorktree",                        new String[]{TAG_WRITE, TAG_PROJECT});
        m.put("removeWorktree",                       new String[]{TAG_WRITE, TAG_PROJECT});
        // R435: `switchProject` is ALSO put above (in the engine
        // config block) -- same story as listMemory / deleteMemory:
        // the second copy won, the first one is the dead copy, and it
        // is kept because it fixes the name's position in the output.
        // Misc read
        m.put("getTranscript",                         new String[]{TAG_READ});
        m.put("listProviders",                         new String[]{TAG_READ});
        // R437 (B18): the model catalog + the one-shot completion the
        // evaluation harness drives. `llm.complete` spends a model
        // call, so it is a WRITE -- the same rule compact/probe follows.
        m.put("model/list",                           new String[]{TAG_READ, TAG_ENGINE});
        m.put("llm.complete",                         new String[]{TAG_WRITE, TAG_ENGINE});
        m.put("getContextInfo",                       new String[]{TAG_READ, TAG_DIAGNOSTIC});
        m.put("viewAuditLog",                         new String[]{TAG_READ, TAG_DIAGNOSTIC});
        // R284: read-only access to the pre-compaction
        // snapshot store. The renderer uses these to show
        // "View original (N msgs)" on summary messages.
        m.put("compact/listSnapshots",                 new String[]{TAG_READ});
        m.put("compact/getSnapshot",                   new String[]{TAG_READ});
        m.put("query",                                 new String[]{TAG_WRITE});
        m.put("cancel",                                new String[]{TAG_WRITE});
        // R420m: setCwd is GONE from this map. It was a real RPC in
        // the T-1xx era, but the desktop now routes a cwd change
        // through the Rust `bindSessionCwd` command, which lands on
        // `switchProject` (aethercode-desktop/src-tauri/src/lib.rs).
        // No transport registers `setCwd` any more, so advertising it
        // here meant /api/methods listed a name that -32601s on both.
        // T-500 / design.md §5.4: the namespaced memory/*
        // surface (T-070..T-075). Read vs write split
        // matches the existing getMemory/setMemory split.
        m.put("memory/get",                            new String[]{TAG_READ, TAG_MEMORY});
        m.put("memory/appendProjectChange",            new String[]{TAG_WRITE, TAG_MEMORY});
        m.put("memory/appendSessionFact",              new String[]{TAG_WRITE, TAG_MEMORY});
        m.put("memory/appendSessionChange",            new String[]{TAG_WRITE, TAG_MEMORY}); // R280
        m.put("memory/setProjectInfo",                 new String[]{TAG_WRITE, TAG_MEMORY, TAG_PROJECT}); // R280
        m.put("memory/setSensitivity",                 new String[]{TAG_WRITE, TAG_MEMORY}); // R425
        m.put("memory/forget",                         new String[]{TAG_WRITE, TAG_MEMORY}); // R427
        m.put("memory/readProjectMemory",              new String[]{TAG_READ,  TAG_MEMORY, TAG_PROJECT}); // R280
        m.put("memory/compact",                        new String[]{TAG_WRITE, TAG_MEMORY});
        m.put("memory/switchProject",                  new String[]{TAG_WRITE, TAG_PROJECT, TAG_MEMORY});
        m.put("memory/list",                           new String[]{TAG_READ, TAG_MEMORY});
        // R504: the recall probe is a READ -- it measures the
        // retrieval chain and changes nothing.
        m.put("memory/recallProbe",                    new String[]{TAG_READ, TAG_MEMORY});
        // T-500 / design.md §2.9: the compact/* surface
        // (T-190..T-193). All except compact/status are
        // writes; status is a read.
        m.put("compact/run",                           new String[]{TAG_WRITE});
        m.put("compact/status",                        new String[]{TAG_READ});
        m.put("compact/reset",                         new String[]{TAG_WRITE});
        m.put("compact/history",                       new String[]{TAG_READ});
        // R419q (B6): compact/probe MEASURES a stored compaction.
        // It is a write because it spends a model call (the
        // reconstructor) — it is not a read-only inspection.
        m.put("compact/probe",                         new String[]{TAG_WRITE, TAG_ENGINE});
        // R437 (B18): the flat manual-compaction RPC (the same
        // capability as compact/run, routed through
        // AetherCodeMethods.compactTranscript).
        m.put("compact",                              new String[]{TAG_WRITE});
        // R437 (B18): the evaluation surface. It is published under TWO
        // spellings -- `eval.compare` and `eval/compare` are the same
        // method -- and BOTH are served, so both are advertised.
        // `eval/aggregate` and `eval/judge` spend a model call (the
        // judge), so they are writes; the rest are reads.
        m.put("eval/aggregate",                       new String[]{TAG_WRITE, TAG_DIAGNOSTIC});
        m.put("eval/compare",                         new String[]{TAG_READ, TAG_DIAGNOSTIC});
        m.put("eval/judge",                           new String[]{TAG_WRITE, TAG_DIAGNOSTIC});
        m.put("eval/lastReport",                      new String[]{TAG_READ, TAG_DIAGNOSTIC});
        m.put("eval/listCategories",                  new String[]{TAG_READ, TAG_DIAGNOSTIC});
        m.put("eval.compare",                         new String[]{TAG_READ, TAG_DIAGNOSTIC});
        m.put("eval.judge",                           new String[]{TAG_WRITE, TAG_DIAGNOSTIC});
        m.put("eval.lastReport",                      new String[]{TAG_READ, TAG_DIAGNOSTIC});
        m.put("eval.listCategories",                  new String[]{TAG_READ, TAG_DIAGNOSTIC});
        m.put("evalRunTest",                          new String[]{TAG_WRITE, TAG_DIAGNOSTIC});
        m.put("agent.run",                            new String[]{TAG_WRITE, TAG_DIAGNOSTIC});
        // R437 (B18): the paper-compat research surface (T-500). The
        // byzantine detector KEEPS state (observe records an action,
        // reset clears it); the rest are pure computations.
        m.put("paperCompat.architecture.recommend",   new String[]{TAG_READ, TAG_DIAGNOSTIC});
        m.put("paperCompat.saturation.assess",        new String[]{TAG_READ, TAG_DIAGNOSTIC});
        m.put("paperCompat.redflag.inspect",          new String[]{TAG_READ, TAG_DIAGNOSTIC});
        m.put("paperCompat.byzantine.observe",        new String[]{TAG_WRITE, TAG_DIAGNOSTIC});
        m.put("paperCompat.byzantine.flagged",         new String[]{TAG_READ, TAG_DIAGNOSTIC});
        m.put("paperCompat.byzantine.reset",           new String[]{TAG_WRITE, TAG_DIAGNOSTIC});
        m.put("paperCompat.voting.firstToAheadByK",    new String[]{TAG_READ, TAG_DIAGNOSTIC});
        m.put("paperCompat.plan.executeSequence",      new String[]{TAG_WRITE, TAG_DIAGNOSTIC});
        // R437 (B18): the supervisor's parent/child plumbing.
        // Forwarding an RPC or a notification to a child IS a write
        // (the child's state may change); listing and health-checking
        // are reads.
        m.put("registerChild",                        new String[]{TAG_WRITE, TAG_DIAGNOSTIC});
        m.put("unregisterChild",                      new String[]{TAG_WRITE, TAG_DIAGNOSTIC});
        m.put("listChildren",                         new String[]{TAG_READ, TAG_DIAGNOSTIC});
        m.put("healthCheckChild",                     new String[]{TAG_READ, TAG_DIAGNOSTIC});
        m.put("forwardRpc",                           new String[]{TAG_WRITE, TAG_DIAGNOSTIC});
        m.put("proxyNotification",                    new String[]{TAG_WRITE, TAG_DIAGNOSTIC});
        // Read-only aliases (legacy-B) —kept for old clients
        // and tagged so a renderer's "show me all engine reads"
        // filter includes them. (No extra entries here —the
        // listProviders / setCwd / query / cancel entries
        // above already cover them.)
        METHOD_TAGS = java.util.Collections.unmodifiableMap(m);
    }
    /** skip-confirmation counter changed. Payload:
     *  { sessionId, remaining, source ("rpc" | "auto-detect" | "consume" | "clear") }. */
    public static final String NOTIFY_SKIP_CONFIRMATION  = "skip_confirmation";
    // skip-low notification. Fired ONCE per session
    // when the per-session skip counter crosses DOWN
    // through the waterline (e.g. 6 -> 5 with waterline=5).
    // The UI uses this to show "skip running low, re-arm?".
    public static final String NOTIFY_SKIP_LOW           = "skip_low";
    /** background subagent lifecycle. Fired on every
     *  state transition in the {@code SubagentRegistry} —     *  new running, completed, failed, cancelled. The
     *  payload mirrors the registry's {@code SubagentEvent}
     *  fields ({@code jobId, role, status, elapsedMs,
     *  summary, atMs}) so the TUI can render the most
     *  recent event without re-querying the daemon. */
    public static final String NOTIFY_SUBAGENT_EVENT    = "subagent_event";

    /** Decision string the TUI sends back. Matches {@code
     *  ToolPermissionPrompter}'s decision vocabulary plus two
     *  persistence-modifiers used by the TUI:
     *  <ul>
     *    <li>{@code allow}        —run this tool call once</li>
     *    <li>{@code deny}         —block this tool call once</li>
     *    <li>{@code always_allow} —persist a per-(tool, target) allow</li>
     *    <li>{@code always_deny}  —persist a per-(tool, target) deny</li>
     *  </ul> */
    public static final String DECISION_ALLOW        = "allow";
    public static final String DECISION_DENY         = "deny";
    public static final String DECISION_ALWAYS_ALLOW = "always_allow";
    public static final String DECISION_ALWAYS_DENY  = "always_deny";

    /** Pending permission asks, keyed by requestId. The {@link
     *  org.aethercode.protocol.permissions.JsonRpcPermissionPrompter}
     *  creates a CompletableFuture and parks it here when a tool
     *  needs a decision. The {@link #permissionResponse} handler
     *  resolves it. */
    private final Map<String, CompletableFuture<PermissionDecision>> pendingPermissions
            = new ConcurrentHashMap<>();

    /**
     * R388m — the deadline for the NEXT ask, in milliseconds; {@code 0}
     * means "no deadline".
     *
     * <p>★ WHY THIS IS A FIELD AND NOT AN ARGUMENT ★
     *
     * <p>{@link #askPermission} is the ONE method that issues the ask, and
     * every stub in the codebase overrides THAT signature. Adding a
     * six-argument overload and having the prompter call it broke every
     * one of those overrides: the stub's method was never reached, the
     * ask went unanswered, and the test observed a timeout instead of the
     * contract it was testing. The only symptom was a timeout message —
     * Lesson 1328's shape, where a shared registration point makes a
     * wiring difference invisible.
     *
     * <p>So the ask is issued by the overridable method, and the deadline
     * is handed to it through this field by
     * {@link #askPermissionWithDeadline}. The field is read-and-cleared by
     * the ask, so it can never leak into a later ask.
     */
    private final java.util.concurrent.atomic.AtomicLong pendingDeadlineMs
            = new java.util.concurrent.atomic.AtomicLong(0L);

    /**
     * R444: the rule table's verdict for the ask in flight.
     *
     * <p>★ WHY THIS IS A FIELD AND NOT AN ARGUMENT ★
     * {@link #askPermission} is the ONE method that issues the ask, and
     * every stub in the codebase overrides THAT signature. Adding a
     * parameter to it would change the contract they implement — and the
     * only symptom would be a timeout instead of the contract the test was
     * checking (the same shape, and the same reason, as the deadline
     * field above).
     *
     * <p>So the verdict travels through this field: the wrapper sets it,
     * the overridable method consumes it while it builds the payload, and
     * the field is cleared on the way out — so it can never leak into a
     * later ask.
     */
    private final java.util.concurrent.atomic.AtomicReference<RiskExplanation> pendingExplanation
            = new java.util.concurrent.atomic.AtomicReference<>(null);

    /**
     * ★ R477: the CONSENT MATRIX for the ask in flight -- the ANSWERS
     * the user may pick.
     *
     * <p>★ WHY THIS IS A FIELD AND NOT AN ARGUMENT ★ the same reason
     * as the deadline and the explanation above: {@link #askPermission}
     * is the ONE method that issues the ask, and every stub in the
     * codebase overrides THAT signature.  So the answers travel
     * through this field: the wrapper sets it, the overridable method
     * consumes it while it builds the payload, and it is cleared on the
     * way out.
     *
     * <p>★ WHY THE DAEMON OWNS THEM ★ before R477 each renderer kept
     * its own list of the ten answers.  Two lists of one fact drift,
     * and they had: the desktop had eight hard-coded English labels
     * plus a hand-written wildcard pair, the TUI had a key map of
     * its own, and the daemon had a matrix with NO production caller
     * at all.  Now the daemon publishes the answers and a renderer may
     * only choose the WORDS it shows for them.
     */
    private final java.util.concurrent.atomic.AtomicReference<List<ConsentOption>> pendingConsentOptions
            = new java.util.concurrent.atomic.AtomicReference<>(null);

    /**
     * ★ R477: what each pending ask was ABOUT.
     *
     * <p>The daemon remembers the tool, the input and the answers it
     * published for an ask, so that when the client answers "option 5"
     * the daemon knows WHICH answer the user picked -- and can
     * install the rule that answer means (a tool rule for the
     * standard answers, a category rule for the wildcard pair).
     *
     * <p>★ WHY THE DAEMON INSTALLS IT ★ before R477 the client had to
     * send a SECOND RPC ({@code permissionPolicyOverride}) to make a
     * "for this project" answer stick, and the scope travelled in a
     * field the daemon's own {@code permissionResponse} ignored
     * ({@code PermissionDecision.isPersist} was never read).  So the
     * answer reached the daemon WITHOUT its scope, and the client and
     * the daemon each had to remember what remembering meant.
     */
    private final Map<String, PermissionAskContext> pendingAskContexts
            = new ConcurrentHashMap<>();

    /**
     * ★ R477: what a pending ask was about -- the tool, its input and
     * the answers that were published for it.
     */
    public record PermissionAskContext(
            String tool,
            Map<String, Object> input,
            List<ConsentOption> options) {
        public PermissionAskContext {
            options = options == null ? List.of() : List.copyOf(options);
        }
    }

    private final AetherCodeEngine engine;
    /**
     * runtime toggle for "auto-approve low risk
     * tool calls without prompting". The default is
     * true (the legacy init-time heuristic was always-on;
     * R120 promotes it to a runtime flag with a UI
     * toggle). The flag is read by the
     * {@link org.aethercode.protocol.permissions.JsonRpcPermissionPrompter}
     * which short-circuits the future for low-risk
     * calls (read-only, glob, grep, etc.) and emits a
     * {@code NOTIFY_PERMISSION_AUTO_APPROVED}
     * notification. Volatile + AtomicBoolean so a
     * flip is visible to the next permission ask
     * without a full reconnect.
     */
    private volatile boolean autoApproveLowRisk = true;
    /**
     * opt-in flag for "auto-approve medium- AND
     * high-risk tool calls without prompting". Distinct
     * from {@link #autoApproveLowRisk} so a user can
     * leave the safe low-risk shortcut on while keeping
     * explicit prompts for medium / high. Critical risk
     * (rm -rf, sudo, mkfs) is NEVER auto-approved —it
     * always asks.
     *
     * <p>R268d (2026-09-15): default flipped from
     * {@code false} to {@code true}. The previous default
     * caused batch workflows (e.g. "write 6 unit tests"
     * with file_write × 6) to hang on every permission
     * ask — the desktop's permission banner would time
     * out at 5min, LLM would retry, and the task would
     * never complete unattended. With autoApproveMediumHigh
     * = true the daemon short-circuits file_write and
     * bash (safe commands) so an unattended workflow can
     * run end-to-end. The R89 write-guard still blocks
     * silent overwrites of existing files, and the risk
     * classifier still prompts for rm -rf / sudo / mkfs.
     *
     * <p>Existing desktop users with
     * {@code prefs.autoApproveMediumHigh === false} in
     * localStorage keep their explicit opt-out (the
     * desktop pushes the persisted value to the daemon on
     * connect, so the user's choice is preserved). Only
     * first-time users get the new true default.
     */
    private volatile boolean autoApproveMediumHigh = true;
    /**
     * total number of low-risk tool calls
     * auto-approved since the daemon started. Surfaced
     * in the desktop's StatusBar so the user can see
     * the cumulative count at a glance (the
     * notification stream has the per-event detail
     * for users who want to scroll).
     */
    private final java.util.concurrent.atomic.AtomicLong autoApprovedCount
            = new java.util.concurrent.atomic.AtomicLong(0);
    /**
     * cumulative count of medium / high-risk
     * tool calls that were auto-approved via the
     * {@link #autoApproveMediumHigh} flag. Tracked
     * separately from {@link #autoApprovedCount} so
     * the UI can warn ("you've auto-approved N
     * medium/high calls —was that intentional?")
     * without conflating it with the everyday
     * read-only shortcuts.
     */
    private final java.util.concurrent.atomic.AtomicLong autoApprovedElevatedCount
            = new java.util.concurrent.atomic.AtomicLong(0);
    /** when set, the active engine for any RPC
     *  call is fetched from this SessionManager instead
     *  of the {@link #engine} field. The default path
     *  (no manager) keeps using the single engine for
     *  backward compat. */
    private final org.aethercode.sdk.SessionManager sessionManager;
    private final Consumer<JsonRpcNotification> notifier;
    /** 3-layer memory facade. Null when the daemon
     *  was started without a memory base (e.g. a test
     *  fixture that only exercises the engine). The
     *  memory RPCs ({@code getMemory}, {@code setMemory},
     *  {@code listMemory}, {@code deleteMemory},
     *  {@code compressProjectMemory}) all return
     *  {@code {ok: false, reason: "memory not configured"}}
     *  when this is null. */
    private volatile org.aethercode.memory.LayeredMemoryStore memoryStore;
    private final Map<String, CompletableFuture<Void>> inFlight = new ConcurrentHashMap<>();
    /** R721: per-runId worker-thread handle. {@link #cancel} reads
     *  this to call {@code Thread.interrupt()} on the thread
     *  that owns the query's stream consumer; pre-R721 the
     *  cancel RPC only flipped the future's cancel flag, which
     *  was a soft cancel — the LLM stream would keep reading
     *  until the model yielded the next RunEnd, sometimes
     *  60-120 seconds later. With the thread interrupt +
     *  5-second force-stop fallback, a cancelled run settles
     *  within 5-10 seconds regardless of where in the stream
     *  it was. */
    private final Map<String, Thread> runThreads = new ConcurrentHashMap<>();
    /**
     * R403: the engine that OWNS each run.
     *
     * <p>★ WHY THIS IS A FACT AND NOT A RE-DERIVATION ★ The cancel
     * RPC has to mark WHERE the run stopped — and that point belongs to
     * the engine the run actually executed on. Re-resolving the engine
     * from the session id at cancel time is a SECOND lookup that can
     * fail on its own: with no {@code SessionManager} wired (the
     * single-engine CLI / the legacy daemon path) the lookup returns
     * null, and the point is silently skipped — the feature "works" in
     * the daemon and does nothing in every other host.
     *
     * <p>So the query records the owner next to the thread it already
     * registers, and the cancel reads the fact back.
     */
    private final Map<String, AetherCodeEngine> runEngines = new ConcurrentHashMap<>();

    /** R721: child processes spawned by tool calls during the
     *  run. Cancelling a run also tries to destroy these
     *  (a bash tool that spawned a long-running command would
     *  otherwise leak the child even after the LLM stream
     *  stops). The streaming executor registers each process
     *  here as it spawns one; tools that don't fork are
     *  no-ops in this map. */
    private final Map<String, java.util.List<ProcessHandle>> runChildren = new ConcurrentHashMap<>();
    /** R721: how long a cancel waits for the thread to honour
     *  the interrupt before falling back to {@code Thread.stop()}.
     *  Default 5 seconds — long enough for a normal
     *  {@code tryAdvance} / network read to bail, short enough
     *  that a stuck LLM stream doesn't block the user's next
     *  query. Tunable via the
     *  {@code AETHERCODE_R721_CANCEL_FORCE_MS} env var. */
    private static final long CANCEL_FORCE_DEFAULT_MS = 5_000;
    /** session-level "a run is currently in flight"
     *  set. We refuse a second query for the same session
     *  while the first is still streaming, so the user's
     *  manual "Continue" never races with the boulder hook's
     *  2s auto-continue. Auto-continue dispatchers also
     *  check this gate (and skip if set) so the two paths
     *  cannot both squeeze a query in. The set is keyed
     *  by sessionId, value is the runId currently in
     *  flight. Removed in the run's finally block. */
    private final Map<String, String> sessionRunLock = new ConcurrentHashMap<>();
    private final AtomicLong runCounter = new AtomicLong();
    private final long startMs = System.currentTimeMillis();
    /** boulder-continuation hook. Wired in the constructor; the
     *  hook subscribes to {@code AppState.fireSessionIdle} and, when
     *  the todo list still has incomplete items, schedules a 2s
     *  countdown that re-prompts the engine via
     *  {@link EngineContinuationDispatcher}.
     *
     *  <p>legacy: this is the dispatcher/hook for
     *  the DEFAULT engine (the one passed to the
     *  constructor). Factory-built engines (via
     *  the SessionManager) get their own pair,
     *  built lazily by
     *  {@link #ensureSessionIdleListener} and
     *  stored in {@link #perEngineDispatchers} /
     *  {@link #perEngineHooks}. */
    private final org.aethercode.hooks.builtin.TodoContinuationHook continuationHook;
    /** bridge between the engine-agnostic
     *  {@link org.aethercode.hooks.builtin.TodoContinuationHook} and
     *  the live {@link AetherCodeEngine} + {@link Consumer<JsonRpcNotification>}.
     *  Created in the constructor; never replaced.
     * this is the dispatcher for the
     *  default engine. */
    private final EngineContinuationDispatcher continuationDispatcher;
    /**
     * ★ R419w: THE EVAL RUNS THIS DAEMON ACTUALLY DID ★
     * <p>The daemon runs eval tests ({@code agent.run} /
     * {@code evalRunTest}) but kept no record of them: the results
     * went back to the caller and were gone. So a client had no way
     * to see "what has this daemon actually measured?" — the desktop
     * panel reached for a hard-coded path on the developer's disk
     * instead.
     * <p>★ BOUNDED ★ this is a history, not a log: at most
     * {@link #EVAL_HISTORY_LIMIT} results are kept, oldest dropped.
     * An unbounded list in a long-lived daemon is a leak with a
     * friendly name.
     */
    private final java.util.ArrayDeque<EvalResult> evalHistory = new java.util.ArrayDeque<>();

    /** how many eval results the daemon remembers. */
    private static final int EVAL_HISTORY_LIMIT = 200;

    /**
     * ★ R419y: THE REPORTS THIS DAEMON PRODUCED ★
     *
     * <p>{@link #evalHistory} holds raw results; this holds the
     * <i>reports</i> — one per {@code eval/aggregate} call, because
     * that call is the event "a version of this suite was scored".
     * Two of them are what a regression judgement compares: the
     * earlier version and the later one.
     *
     * <p>★ BOUNDED ★ same reasoning as the raw history: at most
     * {@link #EVAL_REPORT_HISTORY_LIMIT} reports, oldest dropped.
     */
    private final java.util.ArrayDeque<org.aethercode.core.eval.ScoreAggregator.EvalReport>
            evalReports = new java.util.ArrayDeque<>();

    /** how many eval reports the daemon remembers. */
    private static final int EVAL_REPORT_HISTORY_LIMIT = 20;
    /** per-engine dispatchers / hooks for
     *  factory-built engines. Keyed by
     *  {@link AetherCodeEngine#appState}'s
     *  sessionId (the wire-level id). The default
     *  engine's pair lives in
     *  {@link #continuationDispatcher} /
     *  {@link #continuationHook} (no double-registration).
     *  Populated by
     *  {@link #ensureSessionIdleListener} when a
     *  non-default engine first appears. */
    private final Map<String, org.aethercode.hooks.builtin.TodoContinuationHook> perEngineHooks =
            new ConcurrentHashMap<>();
    private final Map<String, EngineContinuationDispatcher> perEngineDispatchers =
            new ConcurrentHashMap<>();
    /** provider registry. Wired by the
     *  daemon after construction (the CLI's
     *  Main.buildEngine loads
     *  {@code ~/.aethercode/providers.yaml} and
     *  passes the registry through {@code
     *  DaemonRunner}). When null, the listProviders
     *  RPC returns an empty list (the renderer falls
     *  back to the bundled defaults baked into
     *  TypeScript). The setter is volatile because
     *  the daemon may swap providers on the fly
     *  (e.g. when the user picks a different
     *  provider from the Settings panel). */
    private volatile org.aethercode.core.providers.ProviderRegistry providerRegistry;
    /** the current provider+model. Updated by
     *  {@link #switchProvider} so the daemon can
     *  rebuild its ChatClient on demand. Mirrors
     *  the engine's appState.mainLoopModel field
     *  but tracks the provider separately so the
     *  listProviders RPC can show "currently using"
     *  in the Settings panel. */
    private volatile String currentProviderName;
    private volatile String currentModelId;
    // R285: the currently-installed variant name.
    // Mirrors the engine's {@code currentVariant}
    // field but is kept on the RPC layer so the
    // response tail of switchProvider +
    // switchVariant + listAvailableModels can
    // surface "active variant" without an extra
    // round-trip.
    private volatile String currentVariant;
    /** optional resolver that builds a
     *  fresh {@link org.aethercode.core.llm.ChatClient}
     *  from a {@code "provider/model"} string. The
     *  protocol module does NOT depend on
     *  {@code aethercode-engine-springai} (the
     *  implementation module that owns
     *  {@code SpringAiChatClient}), so the
     *  resolver is injected by the CLI's
     *  {@code DaemonRunner} after construction.
     *  The resolver closes over
     *  {@code providerRegistry} +
     *  {@code SpringAiChatClient.forProvider}.
     *  When null, model resolution falls back to
     *  the engine's default client (the legacy
     * legacy behaviour). */
    private volatile java.util.function.Function<String, org.aethercode.core.llm.ChatClient> chatClientResolver;

    /**
     * R700 — SDD orchestrator wired by DaemonRunner. When null, the
     * {@code sdd.*} RPC methods return {@code {ok: false, error:
     * "sdd orchestrator not configured"}} — usually because the
     * daemon was built without the {@code aethercode-sdd} module on
     * the classpath (unlikely) or the bundle failed to load.
     */
    private volatile SddOrchestrator sddOrchestrator;

    /**
     * R393: the coordinator that gives a session a SHORT, model-written
     * title.
     *
     * <p>It is created lazily-ish (the constructor) and does its work on
     * a background thread, so {@code listSessions} never waits for the
     * model. When the title lands it notifies the renderer with
     * {@code session_title} so the row updates without a refresh.
     */
    private final org.aethercode.core.transcript.SessionTitleCoordinator titleCoordinator;

    /**
     * R393: is the model-written session title switched ON?
     *
     * <p>★ WHY IT IS OFF BY DEFAULT ★ The trigger lives on
     * {@code listSessions}, and a default-built engine DOES carry a
     * {@code SpringAiChatClient} — so with the feature on, every unit
     * test that lists sessions would fire a REAL model call with the
     * test's prompt text. On a machine that has an API key set, that
     * call would SUCCEED and overwrite the title the test is asserting
     * on; on one that has not, it would still send the prompt to an
     * external endpoint. Neither belongs in a unit test.
     *
     * <p>So the daemon — the only caller that has a real provider and
     * a real user behind it — switches it on explicitly, and the tests
     * that WANT it switch it on explicitly too.
     */
    private volatile boolean sessionTitleSummariesEnabled = false;

    /**
     * R393: switch the model-written session title on or off.
     *
     * @param enabled {@code true} to let the daemon ask the model for a
     *                short title for sessions that have none
     */
    public void setSessionTitleSummariesEnabled(boolean enabled) {
        this.sessionTitleSummariesEnabled = enabled;
        LOG.info("R393: model-written session titles {}", enabled ? "enabled" : "disabled");
    }

    public boolean sessionTitleSummariesEnabled() {
        return sessionTitleSummariesEnabled;
    }

    public AetherCodeMethods(AetherCodeEngine engine,
                              Consumer<JsonRpcNotification> notifier) {
        this(engine, null, notifier);
    }

    /** constructor that wires an optional
     *  SessionManager. The default constructor (single
     *  engine) is preserved for backward compat. */
    public AetherCodeMethods(AetherCodeEngine engine,
                              org.aethercode.sdk.SessionManager sessionManager,
                              Consumer<JsonRpcNotification> notifier) {
        this(engine, sessionManager, notifier, null);
    }

    /** R388: constructor that also installs the git
     *  repo new worktrees attach to.
     *
     *  <p>Pre-R388 the daemon had NO way to reach real
     *  git isolation: {@link org.aethercode.sdk.WorktreeManager#setSourceRepo}
     *  existed but nothing outside a unit test called it,
     *  and the env var it was documented to read was
     *  never actually read. The worktree RPCs therefore
     *  created plain directories while presenting
     *  themselves as git isolation.
     *
     *  <p>The value is applied per-instance (not via a
     *  static) so a test can build a daemon with one
     *  source repo while another test in the same JVM
     *  uses another — a global would make them
     *  interfere. */
    public AetherCodeMethods(AetherCodeEngine engine,
                              org.aethercode.sdk.SessionManager sessionManager,
                              Consumer<JsonRpcNotification> notifier,
                              String worktreeSourceRepo) {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.sessionManager = sessionManager;
        this.notifier = Objects.requireNonNull(notifier, "notifier");
        // R388: install the source repo BEFORE any
        // worktree can be created, so the very first
        // addWorktree call already sees it.
        if (worktreeSourceRepo != null && !worktreeSourceRepo.isBlank()) {
            worktreeManager.setSourceRepo(worktreeSourceRepo);
            LOG.info("R388: worktree source repo = {}", worktreeManager.resolvedSourceRepo());
        }
        this.continuationDispatcher = new EngineContinuationDispatcher(engine, this);
        this.continuationHook = new org.aethercode.hooks.builtin.TodoContinuationHook(continuationDispatcher);
        // R393: the session-title coordinator. It asks the model for a
        // short title when a session has none, writes it into the EMPTY
        // title slot (never over the user's own rename), and notifies
        // the renderer when it lands.
        this.titleCoordinator = new org.aethercode.core.transcript.SessionTitleCoordinator(
                // The store is installed AFTER this object is built, so
                // it has to be resolved lazily — a value captured here
                // would be null forever.
                () -> engine.sessionStore(),
                // The chat client of the session that owns the id, falling
                // back to the daemon's primary engine. A session that is
                // not loaded has no engine of its own — the primary one
                // speaks to the same provider.
                sid -> {
                    AetherCodeEngine own = resolveRpcTarget(sid);
                    if (own != null) return own.chatClient();
                    AetherCodeEngine primary = currentEngine();
                    return primary != null ? primary.chatClient() : null;
                },
                ev -> {
                    try {
                        notifier.accept(new JsonRpcNotification(
                                JsonRpcMessage.VERSION, NOTIFY_SESSION_TITLE,
                                Map.of(
                                        "sessionId", ev.sessionId(),
                                        "title", ev.title(),
                                        "atMs", System.currentTimeMillis()
                                )));
                    } catch (RuntimeException ignore) {
                        // A failing notifier must never break a title.
                    }
                });
        // wire the engine's skip-confirmation consumption
        // listener to a JSON-RPC notification so the TUI / Desktop
        // status bar updates immediately. Done at construction so
        // the first permission check is already covered.
        if (engine != null) {
            engine.setSkipConsumedListener(remaining -> {
                try {
                    notifier.accept(new JsonRpcNotification(
                            JsonRpcMessage.VERSION, NOTIFY_SKIP_CONFIRMATION,
                            Map.of(
                                    "sessionId", engine.appState().sessionId(),
                                    "remaining", remaining,
                                    "source", "consume"
                            )));
                } catch (RuntimeException ignore) {
                    // A failing notifier must never break a permission check.
                }
            });
            // wire the engine's skip-low listener to a
            // JSON-RPC notification. Fired ONCE per session
            // when the counter crosses DOWN through the
            // waterline. The UI uses this to show "skip
            // running low, re-arm?".
            engine.setSkipLowListener((sessionId, remaining) -> {
                try {
                    notifier.accept(new JsonRpcNotification(
                            JsonRpcMessage.VERSION, NOTIFY_SKIP_LOW,
                            Map.of(
                                    "sessionId", sessionId,
                                    "remaining", remaining
                            )));
                } catch (RuntimeException ignore) {
                    // A failing notifier must never break a permission check.
                }
            });
            // wire the engine's todo-list update listener
            // to a JSON-RPC notification. The model emits a
            // new list on every todo_write call (and the
            // sub_todo_write path can also flip sub-task
            // status without a top-level change). The desktop's
            // Plan tab uses this for live, daemon-driven
            // rendering — previously, the panel relied on the
            // wire payload of the tool_use_start event, which
            // works but is one layer removed from the engine's
            // canonical state. The CLI's existing
            // onTodoUpdate listener (Main.runHeadless) keeps
            // firing alongside this one — both writers are
            // intentionally independent and the renderer
            // de-dupes on the wire.
            final Consumer<JsonRpcNotification> todoNotifier = notifier;
            engine.appState().onTodoUpdate(todos -> {
                try {
                    todoNotifier.accept(new JsonRpcNotification(
                            JsonRpcMessage.VERSION, NOTIFY_TASK_STATE,
                            Map.of(
                                    "kind", TODO_UPDATE_KIND,
                                    "sessionId", engine.appState().sessionId(),
                                    "params", Map.of("todos", todos)
                            )));
                } catch (RuntimeException ignore) {
                    // A failing notifier must never break the
                    // engine's todoList publish path — the AppState
                    // already updated, so the CLI's in-process
                    // listener sees the new list regardless.
                }
            });
        }
        // when a SessionManager is wired, register
        // an onSessionIdle listener on every NEW engine
        // the manager creates. The SessionManager fires
        // create-listeners on getOrCreate (legacy) —we
        // add ours after construction so the default
        // engine (which is already in the manager) gets
        // the listener too, AND every factory-built
        // engine gets a per-engine dispatcher / hook
        // pair.
        if (sessionManager != null) {
            // Wire the default engine (the one passed in
            // via the legacy ctor) —it may already be
            // registered with the manager, or it may not
            // (depends on who called us). The SessionManager
            // dedup logic tolerates both.
            ensureSessionIdleListener(engine);
            // also register a SessionManager
            // on-create listener that wires the same
            // SESSION_IDLE listener (with a fresh
            // per-engine dispatcher / hook pair) onto
            // every factory-built engine. Without this,
            // createEngine-built sessions would silently
            // miss the boulder-continuation behaviour
            // (the default engine gets it via the call
            // above; non-default engines would not).
            // The listener is held for the lifetime of
            // the AetherCodeMethods instance —there's
            // no unregister path because the methods
            // instance is process-scoped.
            sessionManager.addOnCreateListener(this::ensureSessionIdleListener);
            LOG.info("SESSION_IDLE create-listener wired (per-engine dispatchers will materialise on demand)");
        }
    }

    /** when a SessionManager is present, this
     *  returns the engine registered for the active
     *  session id; otherwise it returns the constructor
     *  engine. The active session id is the one the
     *  user most recently {@code setActiveSession}'d.
     *  This indirection is what makes the daemon
     *  multi-session: a single dispatcher routes to
     *  whichever engine is currently active, and a
     *  sessionId param (future work) can route to a
     *  specific one. */
    private AetherCodeEngine currentEngine() {
        if (sessionManager == null) return engine;
        org.aethercode.sdk.SessionManager.EngineHandle h = sessionManager.active();
        return h == null ? engine : h.engine;
    }

    /** resolve the SessionManager to use for
     *  RPCs that consult the multi-session surface
     *  (listEngines / createEngine / deleteEngine /
     *  setActiveEngine / getActiveEngine). Prefers
     *  the manager passed to the 3-arg constructor
     *  (the new wiring path); falls back to the
     *  engine's own accessor (the legacy-B path
     *  where the engine was built with a
     *  {@code Builder.sessionManager(...)} call).
     *  Returns null when neither is wired, in which
     *  case the RPCs return {@code {ok: false,
     *  error: "session manager not configured"}}.
     *
     *  <p>Note: the methods-level field is the
     *  preferred source because it's the
     *  {@code DaemonRunner}-driven path; the
     *  engine-level field is the legacy
     *  {@code AetherCodeEngine.Builder} path. Both
     *  can co-exist; the methods-level field wins
     *  when both are set. */
    private org.aethercode.sdk.SessionManager effectiveSessionManager() {
        if (sessionManager != null) return sessionManager;
        return engine.sessionManager();
    }

    /** per-RPC sessionId routing helper.
     *  Resolves the {@link AetherCodeEngine} that a
     *  given RPC call should target. When
     *  {@code sessionId} is null or blank, returns
     *  {@link #currentEngine()} (the active engine
     *  in multi-session mode, or the constructor
     *  engine in legacy single-engine mode). When
     *  {@code sessionId} is non-blank, looks up
     *  the engine in the effective
     *  {@link SessionManager}; returns null when
     *  the id is unknown (the caller is expected
     *  to surface a {@code {ok: false, error: "no
     *  such sessionId: <id>"}} response).
     *
     *  <p>This helper is the legacy equivalent of
     *  the inline routing in {@link #query}
     *  (legacy), extracted for the four new RPCs
     *  ({@code getState} / {@code listTools} /
     *  {@code setModel} / {@code setPermissionMode})
     *  that don't need the full {@code query}
     *  body. The {@code query} method uses its
     *  own inline routing because the body is
     *  too large to refactor through a helper
     *  closure. */
    private AetherCodeEngine resolveRpcTarget(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return currentEngine();
        }
        org.aethercode.sdk.SessionManager sm = effectiveSessionManager();
        if (sm == null) {
            return null;
        }
        org.aethercode.sdk.SessionManager.EngineHandle h = sm.get(sessionId);
        return h == null ? null : h.engine;
    }

    /** legacy: install the SESSION_IDLE listener
     *  on an engine. Called from the constructor
     *  (for the default engine) and from the
     *  SessionManager on-create listener (for
     *  factory-built engines).
     *
     *  <p>The default engine uses the constructor's
     *  {@link #continuationDispatcher} /
     *  {@link #continuationHook} pair. Non-default
     *  engines (legacy) get a fresh pair built on
     *  demand and stored in
     *  {@link #perEngineDispatchers} /
     *  {@link #perEngineHooks} keyed by
     *  sessionId. The same {@code SESSION_IDLE}
     *  listener logic runs for both paths; only
     *  the dispatcher/hook reference differs.
     *
     *  <p>The pair is built once per sessionId
     *  (subsequent calls for the same id are
     *  no-ops via the per-engine map's
     *  {@code putIfAbsent} semantics). This means
     *  the listener is NOT re-installed on a
     *  re-registration (the SessionManager's
     *  dedup ensures a sessionId is wired
     *  exactly once). */
    private void ensureSessionIdleListener(AetherCodeEngine eng) {
        if (eng == null) return;
        // per-engine pair. Default engine
        // uses the constructor fields; every other
        // engine gets a fresh pair keyed by
        // sessionId. The closure captures `eng` (the
        // target engine) so each listener routes to
        // the right dispatcher.
        final String sessionId;
        try {
            sessionId = eng.appState().sessionId();
        } catch (Throwable t) {
            LOG.warn("cannot read sessionId for engine wiring: {}", t.getMessage());
            return;
        }
        if (sessionId == null || sessionId.isBlank()) {
            LOG.debug("skipping session-idle wiring for engine with no sessionId");
            return;
        }
        final org.aethercode.hooks.builtin.TodoContinuationHook hook;
        final EngineContinuationDispatcher dispatcher;
        if (eng == engine) {
            // Default engine path: use the
            // constructor-installed pair.
            hook = continuationHook;
            dispatcher = continuationDispatcher;
        } else {
            // factory-built engine path.
            // Build a fresh pair if we haven't seen
            // this sessionId before.
            EngineContinuationDispatcher existingDispatcher = perEngineDispatchers.get(sessionId);
            if (existingDispatcher != null) {
                LOG.debug("SESSION_IDLE already wired for sessionId={}", sessionId);
                return;
            }
            EngineContinuationDispatcher freshDispatcher = new EngineContinuationDispatcher(eng, this);
            org.aethercode.hooks.builtin.TodoContinuationHook freshHook =
                    new org.aethercode.hooks.builtin.TodoContinuationHook(freshDispatcher);
            // putIfAbsent: a concurrent
            // ensureSessionIdleListener for the same
            // id loses the race; both call sites
            // will have built an equivalent pair, but
            // only one wins the map.
            EngineContinuationDispatcher prevDisp = perEngineDispatchers.putIfAbsent(sessionId, freshDispatcher);
            org.aethercode.hooks.builtin.TodoContinuationHook prevHook = perEngineHooks.putIfAbsent(sessionId, freshHook);
            hook = prevHook != null ? prevHook : freshHook;
            dispatcher = prevDisp != null ? prevDisp : freshDispatcher;
            LOG.info("SESSION_IDLE listener wired for non-default engine sessionId={}", sessionId);
        }
        eng.appState().onSessionIdle(ev -> {
            try {
                String sid = eng.appState().sessionId();
                if (sid == null || sid.isBlank()) {
                    return;
                }
                hook.onSessionIdle(
                        sid,
                        ev.runId(),
                        ev.stopReason(),
                        ev.todoList());
            } catch (Throwable hookEx) {
                LOG.warn("R89 boulder hook threw on session-idle for sessionId={}: {}",
                        eng.appState().sessionId(), hookEx.getMessage());
            }
        });
        // forward subagent lifecycle events to the
        // client. The registry is a process-scoped singleton
        // (mirroring BashJobRegistry), so we subscribe at
        // construction time and the same subscription
        // outlives the engine's session swaps. The fan-out
        // is best-effort: a malformed notification (a
        // misbehaving listener in the registry, or a
        // shutdown in progress) is logged and skipped so
        // a transient failure can't kill the RPC thread.
        org.aethercode.tools.task.SubagentRegistry.instance()
                .onChange(ev -> {
                    try {
                        Map<String, Object> payload = new LinkedHashMap<>();
                        payload.put("jobId",     ev.jobId());
                        payload.put("role",      ev.role());
                        payload.put("status",    ev.status().name());
                        payload.put("elapsedMs", ev.elapsedMs());
                        payload.put("summary",   ev.summary());
                        payload.put("atMs",      ev.atMs());
                        // include the sessionId so the
                        // renderer can filter events for its
                        // own session in a multi-session daemon.
                        // Always present (empty string for
                        // legacy-D jobs) so the wire shape is
                        // stable across engine versions.
                        payload.put("sessionId", ev.sessionId() == null ? "" : ev.sessionId());
                        // include the captured result
                        // text on COMPLETED (and the error on
                        // FAILED) so the SubagentPanel can offer
                        // an "insert into input" action without
                        // an extra round-trip. Empty for
                        // RUNNING / CANCELLED transitions.
                        payload.put("result", ev.result() == null ? "" : ev.result());
                        // include the cancellation reason
                        // on CANCELLED transitions so the UI can
                        // show "cancelled by user (timeout)"
                        // instead of a bare "cancelled". Empty
                        // for all other transitions and for
                        // cancellations issued without a reason.
                        payload.put("reason", ev.reason() == null ? "" : ev.reason());
                        // include the streaming partial
                        // result. Only meaningful when the
                        // status is RUNNING (the worker has
                        // produced some text but has not yet
                        // finished); empty for terminal
                        // transitions and for jobs that have
                        // not started streaming. The TUI
                        // SubagentPanel renders this in real
                        // time so the user sees a live preview
                        // of in-flight work.
                        payload.put("partialResult",
                                ev.partialResult() == null ? "" : ev.partialResult());
                        notifier.accept(new JsonRpcNotification(
                                JsonRpcMessage.VERSION, NOTIFY_SUBAGENT_EVENT, payload));
                    } catch (Throwable nfy) {
                        LOG.warn("subagent notify failed: {}", nfy.getMessage());
                    }
                });
    }

    // ------------------------------------------------------------------
    // public helpers used by EngineContinuationDispatcher.
    // ------------------------------------------------------------------

    /** Push a custom JSON-RPC notification to the client. The
     *  {@code method} is the JSON-RPC method (e.g.
     *  {@code "stream_event"} or
     *  {@code "todo_continuation_countdown"}), the {@code params}
     *  is the payload map. Used by the boulder dispatcher to
     *  forward events from the continuation re-query and to
     *  push countdown-start / side-note messages. */
    public void notifyCustom(String method, Map<String, Object> params) {
        if (notifier == null) return;
        notifier.accept(new JsonRpcNotification(
                JsonRpcMessage.VERSION, method, params));
    }

    /** Push a structured log entry to the client. Mirrors the
     *  shape used by the existing {@code NOTIFY_LOG} emissions
     *  (the TUI's console panel renders these). */
    public void notifyLog(Map<String, Object> payload) {
        notifyCustom(NOTIFY_LOG, payload);
    }

    /** Cancel a pending continuation countdown for the session.
     *  Used by {@link EngineContinuationDispatcher} when the
     *  user clicks "Stop" so the 2s window is cut short instead
     *  of waiting it out. No-op when no countdown is scheduled. */
    public void cancelPendingContinuationCountdown(String sessionId) {
        if (continuationHook != null) continuationHook.cancelPendingCountdown(sessionId);
    }

    /**
     * R400: the continuation dispatcher, so a test can observe the
     * per-session "auto-continue stopped" flag this class owns.
     *
     * <p>Package-private on purpose: production code goes through the
     * RPC surface ({@code setContinuationStopped}), and the flag is an
     * implementation detail of the auto-continue. The alternative —
     * asserting on the flag through a second RPC round-trip — would
     * only prove that the RPC works, not that {@code cancel} called it.
     */
    EngineContinuationDispatcher continuationDispatcher() {
        return continuationDispatcher;
    }

    /**
     * try to acquire the session-level run lock
     * for an auto-continue dispatch. Returns the new
     * runId on success, or null when the session is
     * already busy (the dispatch should bail and let
     * the next idle event re-arm the countdown). The
     * caller MUST release the lock when its run
     * finishes (the run's finally block does this
     * automatically —see query()).
     *
     * <p>This is the same {@code sessionRunLock} the
     * user-typed query() checks, so a user-typed
     * "Continue" that lands in the 2s window between the
     * previous run's end and the dispatch's start
     * wins: the user's query acquires the lock and
     * the auto-continue is skipped (null return) so
     * the two never overlap.
     */
    public String tryAcquireSessionLockForContinuation(String sessionId) {
        if (sessionId == null) return null;
        // Generate the runId the dispatch would use so
        // the lock is owned by a real, identifiable
        // run.
        String newRunId = "cont-" + runCounter.incrementAndGet();
        String existing = sessionRunLock.putIfAbsent(sessionId, newRunId);
        if (existing != null) return null;
        return newRunId;
    }

    /**
     * release the session-level run lock. Used
     * by {@link EngineContinuationDispatcher} when
     * the auto-continue run finishes.
     */
    public void releaseSessionLock(String sessionId, String runId) {
        if (sessionId == null || runId == null) return;
        sessionRunLock.remove(sessionId, runId);
    }

    // -----------------------------------------------------------------
    //  Test-only helpers (no production caller).
    //
    //  legacy tests use these to plant / read the
    //  session-level run lock without spinning up a
    //  full run thread. They're public so the test
    //  class can drive them, but no production code
    //  should be calling them —the run-end hook
    //  releases the lock through the same `remove`
    //  path the helpers use.
    // -----------------------------------------------------------------

    /** Test-only: return the runId currently holding
     *  the session lock (or null if free). */
    public String sessionRunLockForTest(String sessionId) {
        return sessionRunLock.get(sessionId);
    }

    /** Test-only: plant an arbitrary lock holder. */
    public void holdSessionLockForTest(String sessionId, String runId) {
        sessionRunLock.put(sessionId, runId);
    }

    /** Test-only: free the session lock regardless
     *  of who holds it. */
    public void releaseSessionLockForTest(String sessionId, String runId) {
        sessionRunLock.remove(sessionId, runId);
    }

    /** Render a {@link StreamEvent} as a plain Map for the wire.
     *  Package-private —exposed so the boulder dispatcher can
     *  reuse the same shape the regular query path uses. */
    static Map<String, Object> eventToMapPublic(StreamEvent ev) {
        return eventToMap(ev);
    }

    /** install the provider registry after
     *  construction. The CLI does this once at
     *  startup; a future R-round that supports
     *  live-reload (e.g. when the user edits
     *  providers.yaml and hits "—) can call
     *  this again. */
    public void setProviderRegistry(org.aethercode.core.providers.ProviderRegistry reg) {
        this.providerRegistry = reg;
        // R283: propagate to the engine so its
        // runPreFlightCompact() looks up the
        // current model's CompactConfig instead of
        // the boot-time --context-window flag. The
        // currentProviderName / currentModelId are
        // already on the engine from boot; null
        // here means the daemon hasn't picked one
        // yet (the user hasn't run a query), in
        // which case the engine skips the gate.
        if (this.engine != null) {
            // R285: prefer the engine's already-installed
            // fields over the methods object's. A test
            // (or a daemon that re-wires) that calls
            // engine.setCompactRegistry(reg, "glm",
            // "glm-4-flash") first, then
            // methods.setProviderRegistry(reg), must
            // NOT clobber the engine's (glm, glm-4-flash)
            // with (null, "MiniMax-M3"). The
            // engine's own (provider, model) fields
            // win; we only fall through to defaults
            // when BOTH engine and methods are empty.
            String pname = currentProviderName;
            String mname = currentModelId;
            // peek the engine's fields via reflection —
            // they're package-private and the methods
            // object shouldn't have to know the field
            // names. The reflection cost is one-off at
            // boot (called once per setProviderRegistry),
            // so the cost is negligible.
            String engineProvider = readEngineProviderName();
            String engineModel = readEngineModelName();
            if (engineProvider != null && pname == null) pname = engineProvider;
            if (engineModel != null && mname == null) mname = engineModel;
            if (mname == null && this.engine.appState() != null) {
                mname = this.engine.appState().mainLoopModel();
            }
            // Only push to the engine when we have
            // something to push — passing (null,
            // "MiniMax-M3") would clobber an engine
            // that's already been configured.
            if (pname != null || mname != null) {
                this.engine.setCompactRegistry(reg, pname, mname);
            }
        }
    }

    /** R285: helper to read the engine's current
     *  provider name without poking private fields.
     *  Falls back to {@code null} when the engine
     *  hasn't been built (legacy single-engine
     *  boot path) so the caller can keep its
     *  default-resolution branch. */
    private String readEngineProviderName() {
        if (this.engine == null) return null;
        try {
            java.lang.reflect.Field f =
                    org.aethercode.sdk.AetherCodeEngine.class
                            .getDeclaredField("currentProviderName");
            f.setAccessible(true);
            return (String) f.get(this.engine);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private String readEngineModelName() {
        if (this.engine == null) return null;
        try {
            java.lang.reflect.Field f =
                    org.aethercode.sdk.AetherCodeEngine.class
                            .getDeclaredField("currentModelId");
            f.setAccessible(true);
            return (String) f.get(this.engine);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }
    /** install a resolver that builds a
     *  {@link org.aethercode.core.llm.ChatClient}
     *  from a {@code "provider/model"} string.
     *  The CLI's {@code DaemonRunner} wires this
     *  with a closure that uses
     *  {@code SpringAiChatClient.forProvider} +
     *  the {@code providerRegistry}. The
     *  protocol module does NOT directly
     *  import the engine-springai classes —the
     *  resolver is the seam. Pass {@code null}
     *  to clear (e.g. on daemon shutdown). */
    public void setChatClientResolver(java.util.function.Function<String, org.aethercode.core.llm.ChatClient> resolver) {
        this.chatClientResolver = resolver;
        LOG.info("chat client resolver {}",
                resolver == null ? "cleared" : "installed");
    }

    /**
     * R700 — install the SDD orchestrator. {@code DaemonRunner} calls
     * this once at startup after building the orchestrator from the
     * jar-resource {@code SddBundleLoader} + the engine's active
     * {@link ChatClient}. Pass {@code null} to disable the SDD RPC
     * surface (e.g. in a build of the daemon that ships without the
     * {@code aethercode-sdd} module).
     */
    public void setSddOrchestrator(SddOrchestrator orchestrator) {
        this.sddOrchestrator = orchestrator;
        LOG.info("sdd orchestrator {}",
                orchestrator == null ? "cleared" : "installed");
    }

    // ------------------------------------------------------------------
    // R700 — sdd.* RPC surface (Spec-Driven Development).
    //
    // The desktop and TUI clients drive SDD by calling these five
    // RPCs. The orchestrator owns the per-phase state machine; the
    // protocol layer is a thin pass-through that maps Map params to
    // Path / String arguments and unwraps SddException on failure.
    // ------------------------------------------------------------------

    /** Common guard used by all sdd.* methods: returns the orchestrator
     *  or fails the call with a clear error. */
    private SddOrchestrator requireSdd() {
        if (sddOrchestrator == null) {
            throw new IllegalStateException("sdd orchestrator not configured");
        }
        return sddOrchestrator;
    }

    /** Map SddPhaseState → JSON-friendly Map (same shape desktop / TUI
     *  consume). Avoids leaking Java records over the wire. */
    private static Map<String, Object> sddStateToMap(SddPhaseState state) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("slug", state.slug);
        m.put("intent", state.intent);
        m.put("cwd", state.cwd);
        m.put("status", state.status.name());
        m.put("currentPhase", state.currentPhase);
        m.put("startedAt", state.startedAt);
        m.put("lastUpdatedAt", state.lastUpdatedAt);
        // R709-E3: emit abortReason in the wire shape so the
        // desktop / TUI can show "why was this run abandoned?"
        // without re-reading phase-state.json from disk. Null
        // for active runs (NON_NULL serialization kept the
        // on-disk file clean for pre-E3 readers).
        m.put("abortReason", state.abortReason);
        List<Map<String, Object>> ph = new ArrayList<>();
        for (var p : state.phases) {
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("id", p.id().name());
            e.put("title", p.title());
            e.put("phaseNumber", p.phaseNumber());
            e.put("state", p.state().name());
            e.put("startedAt", p.startedAt());
            e.put("endedAt", p.endedAt());
            e.put("path", p.path());
            e.put("optional", p.optional());
            // R709-E5: per-phase model override. Emitted as
            // null when the phase used the daemon default —
            // pre-E5 desktop readers see no diff.
            e.put("model", p.model());
            ph.add(e);
        }
        m.put("phases", ph);
        return m;
    }

    /** {@code sdd.start} — create a new SDD run for {@code intent}
     *  under {@code cwd}. Returns the initial state (after phase 1
     *  has run and the artefact is on disk).
     *  Params: {@code {intent: "...", cwd: "...", model?: "..."}}.
     *  The optional {@code model} (R709-E5) pins a model on phase 1. */
    public Object sddStart(Object params) {
        Map<String, Object> r = new LinkedHashMap<>();
        if (!(params instanceof Map<?, ?> m)) {
            r.put("ok", false); r.put("error", "params must be a map"); return r;
        }
        String intent = strField(m, "intent");
        String cwd = strField(m, "cwd");
        String model = strField(m, "model");
        if (intent == null || intent.isBlank() || cwd == null || cwd.isBlank()) {
            r.put("ok", false); r.put("error", "intent and cwd are required"); return r;
        }
        try {
            SddPhaseState state = requireSdd().start(intent, java.nio.file.Path.of(cwd), model);
            r.put("ok", true);
            r.put("state", sddStateToMap(state));
            return r;
        } catch (org.aethercode.sdd.SddException se) {
            r.put("ok", false);
            r.put("error", se.getMessage());
            r.put("code", se.code().name());
            return r;
        }
    }

    /** {@code sdd.advance} — continue an active run.
     *  Params: {@code {slug: "...", action: "approve|modify|retry|skip|force-skip|abort",
     *                    feedback?: "...", model?: "..."}}.
     *  The optional {@code model} (R709-E5) pins a model on the
     *  next phase. Has no effect on the current phase (the user
     *  is approving / modifying / etc. the artefact that's
     *  already on disk). */
    public Object sddAdvance(Object params) {
        Map<String, Object> r = new LinkedHashMap<>();
        if (!(params instanceof Map<?, ?> m)) {
            r.put("ok", false); r.put("error", "params must be a map"); return r;
        }
        String slug = strField(m, "slug");
        String action = strField(m, "action");
        String feedback = strField(m, "feedback");
        String model = strField(m, "model");
        if (slug == null || action == null) {
            r.put("ok", false); r.put("error", "slug and action are required"); return r;
        }
        try {
            SddPhaseState state = requireSdd().advance(slug, action, feedback, model);
            r.put("ok", true);
            r.put("state", sddStateToMap(state));
            return r;
        } catch (org.aethercode.sdd.SddException se) {
            r.put("ok", false);
            r.put("error", se.getMessage());
            r.put("code", se.code().name());
            return r;
        }
    }

    /** {@code sdd.status} — read current run state from disk.
     *  Params: {@code {slug: "...", cwd: "..."}}. */
    public Object sddStatus(Object params) {
        Map<String, Object> r = new LinkedHashMap<>();
        if (!(params instanceof Map<?, ?> m)) {
            r.put("ok", false); r.put("error", "params must be a map"); return r;
        }
        String slug = strField(m, "slug");
        String cwd = strField(m, "cwd");
        if (slug == null || cwd == null) {
            r.put("ok", false); r.put("error", "slug and cwd are required"); return r;
        }
        try {
            SddPhaseState state = requireSdd().status(slug, java.nio.file.Path.of(cwd));
            r.put("ok", true);
            r.put("state", sddStateToMap(state));
            return r;
        } catch (org.aethercode.sdd.SddException se) {
            r.put("ok", false);
            r.put("error", se.getMessage());
            r.put("code", se.code().name());
            return r;
        }
    }

    /** {@code sdd.abort} — abort a run regardless of phase.
     *  Params: {@code {slug: "...", cwd: "...", reason?: "..."}}.
     *  The optional {@code reason} (R709-E3) is the user-supplied
     *  explanation pinned to the run for future readers. */
    public Object sddAbort(Object params) {
        Map<String, Object> r = new LinkedHashMap<>();
        if (!(params instanceof Map<?, ?> m)) {
            r.put("ok", false); r.put("error", "params must be a map"); return r;
        }
        String slug = strField(m, "slug");
        String cwd = strField(m, "cwd");
        String reason = strField(m, "reason");
        if (slug == null || cwd == null) {
            r.put("ok", false); r.put("error", "slug and cwd are required"); return r;
        }
        try {
            SddPhaseState state = requireSdd().abort(slug, java.nio.file.Path.of(cwd), reason);
            r.put("ok", true);
            r.put("state", sddStateToMap(state));
            return r;
        } catch (org.aethercode.sdd.SddException se) {
            r.put("ok", false);
            r.put("error", se.getMessage());
            r.put("code", se.code().name());
            return r;
        }
    }

    /** {@code sdd.listRuns} — list every run under {@code <cwd>/.aethercode/sdd/}.
     *  Params: {@code {cwd: "..."}}. */
    public Object sddListRuns(Object params) {
        Map<String, Object> r = new LinkedHashMap<>();
        if (!(params instanceof Map<?, ?> m)) {
            r.put("ok", false); r.put("error", "params must be a map"); return r;
        }
        String cwd = strField(m, "cwd");
        if (cwd == null) {
            r.put("ok", false); r.put("error", "cwd is required"); return r;
        }
        try {
            List<SddPhaseState> runs = requireSdd().listRuns(java.nio.file.Path.of(cwd));
            List<Map<String, Object>> out = new ArrayList<>();
            for (var s : runs) out.add(sddStateToMap(s));
            r.put("ok", true);
            r.put("runs", out);
            return r;
        } catch (org.aethercode.sdd.SddException se) {
            r.put("ok", false);
            r.put("error", se.getMessage());
            r.put("code", se.code().name());
            return r;
        }
    }

    /** Helper: extract a String from {@code params} by name. Returns
     *  null when the field is absent OR non-string (the sdd.* RPCs
     *  reject mixed-type payloads to keep the wire shape simple). */
    private static String strField(Map<?, ?> m, String key) {
        Object v = m.get(key);
        return v == null ? null : v.toString();
    }

    /**
     * inject the layered memory facade. The
     * {@code DaemonRunner} calls this once at startup
     * with a fully-configured store (USER / PROJECT /
     * SESSION backends wired, chat client plumbed
     * through to {@link ProjectMemoryCompressor}).
     * The store is {@code volatile} so a hot-swap (e.g.
     * user manually reloads config) takes effect on
     * the next RPC without daemon restart.
     */
    public void setMemoryStore(org.aethercode.memory.LayeredMemoryStore store) {
        this.memoryStore = store;
        LOG.info("memory store {}", store == null ? "cleared" : "installed");
    }

    public org.aethercode.memory.LayeredMemoryStore memoryStore() {
        return memoryStore;
    }

    /** hold the daemon-scoped {@link org.aethercode.memory.MemoryLifecycle}
     *  so {@code DaemonRunner} can stop it on shutdown. The
     *  lifecycle is wired into the engine via
     *  {@link org.aethercode.sdk.AetherCodeEngine#setMemoryLifecycle}
     *  (one per engine), not the methods. Volatile so a hot-swap
     *  (e.g. a settings change that disables the lifecycle) takes
     *  effect on the next RPC. */
    private volatile org.aethercode.memory.MemoryLifecycle memoryLifecycle;

    public void setMemoryLifecycle(org.aethercode.memory.MemoryLifecycle lifecycle) {
        this.memoryLifecycle = lifecycle;
    }

    public org.aethercode.memory.MemoryLifecycle memoryLifecycle() {
        return memoryLifecycle;
    }

    /** hold the daemon-scoped {@link org.aethercode.memory.MemoryExtractor}
     *  so {@code DaemonRunner} can stop / swap it on shutdown or settings
     *  change. The lifecycle is wired into the engine via
     *  {@link org.aethercode.sdk.AetherCodeEngine#setMemoryLifecycle}
     *  (one per engine), not the methods. Volatile so a hot-swap
     *  takes effect on the next RPC. */
    private volatile org.aethercode.memory.MemoryExtractor memoryExtractor;

    public void setMemoryExtractor(org.aethercode.memory.MemoryExtractor extractor) {
        this.memoryExtractor = extractor;
    }

    public org.aethercode.memory.MemoryExtractor memoryExtractor() {
        return memoryExtractor;
    }

    /** hold the daemon-scoped {@link org.aethercode.core.llm.ChatClient}
     *  used by the lifecycle's Tier-3 strategy extraction. Wired by
     *  {@code DaemonRunner} at startup; null in headless / --print
     *  paths (strategy extraction silently degrades to no-op). */
    private volatile org.aethercode.core.llm.ChatClient memoryChatClient;

    public void setMemoryChatClient(org.aethercode.core.llm.ChatClient c) {
        this.memoryChatClient = c;
    }

    public org.aethercode.core.llm.ChatClient memoryChatClient() {
        return memoryChatClient;
    }

    // ----------------------------------------------------------------
    // viewAuditLog RPC
    // ----------------------------------------------------------------

    /**
     * return recent audit log entries. The TUI "View audit log"
     * button + any external monitor call this RPC.
     *
     * <p>Shape:
     * <pre>
     *   viewAuditLog({ sinceMs?: number, limit?: number })
     *     -&gt; {
     *          ok: true,
     *          count: N,
     *          entries: ["...json line 1...", "...json line 2...", ...],
     *          path: "<absolute path to audit.log>"
     *        }
     * </pre>
     *
     * <p>{@code sinceMs} filters to entries after that epoch ms (best-effort:
     * the audit log is append-only JSONL so we scan tail-ward and stop on
     * the first older line). {@code limit} caps the returned rows (default
     * 100, max 1000). Returns an empty list when the audit is disabled
     * or the file doesn't exist yet.
     */
    @SuppressWarnings("unchecked")
    public Object viewAuditLog(Object params) {
        Map<String, Object> p = params instanceof Map ? (Map<String, Object>) params : Map.of();
        long sinceMs = p.get("sinceMs") instanceof Number n ? n.longValue() : 0L;
        int limit = p.get("limit") instanceof Number n ? n.intValue() : 100;
        if (limit <= 0) limit = 100;
        if (limit > 1000) limit = 1000;
        org.aethercode.memory.MemoryAudit audit = org.aethercode.memory.MemoryAudit.current();
        if (audit == null) {
            return Map.of("ok", true, "count", 0, "entries", List.of(),
                    "path", "", "note", "audit not initialised");
        }
        try {
            int read = Math.max(limit * 4, 200);  // read a wider window then filter
            java.util.List<String> raw = audit.readRecent(read);
            java.util.List<String> filtered = new java.util.ArrayList<>();
            for (String line : raw) {
                if (line == null || line.isBlank()) continue;
                if (sinceMs > 0) {
                    // best-effort: extract "ts":"..." and compare
                    int i = line.indexOf("\"ts\":\"");
                    if (i >= 0) {
                        int j = line.indexOf('"', i + 6);
                        if (j > i) {
                            String ts = line.substring(i + 6, j);
                            try {
                                java.time.Instant inst = java.time.Instant.parse(ts);
                                if (inst.toEpochMilli() < sinceMs) continue;
                            } catch (Exception parseEx) {
                                // unparseable — include anyway
                            }
                        }
                    }
                }
                filtered.add(line);
                if (filtered.size() >= limit) break;
            }
            return Map.of("ok", true, "count", filtered.size(),
                    "entries", filtered, "path", audit.logFile().toString());
        } catch (IOException e) {
            LOG.warn("viewAuditLog failed: {}", e.getMessage());
            return Map.of("ok", false, "reason", e.getMessage());
        }
    }

    /** package-private accessor for the chat client
     *  resolver. Used by {@code DaemonRunner.buildMemoryStore}
     *  to plumb the LLM client into the
     *  {@link ProjectMemoryCompressor}. Returns null if
     *  no chat client has been wired (the compressor
     *  falls back to its tag-only line). */
    public java.util.function.Function<String, org.aethercode.core.llm.ChatClient> chatClientResolverField() {
        return chatClientResolver;
    }

    /** R420r (B23): the engine's metrics collector — the seam the
     *  memory-side compression reports into. ★ READ LAZILY ★ the
     *  memory store is built before the engine is attached on some
     *  paths, so the collector must be resolved when the compression
     *  HAPPENS, not when the wiring is written. Returns null when no
     *  engine is attached. */
    public org.aethercode.core.metrics.MetricsCollector metricsCollectorField() {
        return engine == null ? null : engine.metrics();
    }

    public void setCurrentProvider(String provider, String model) {
        this.currentProviderName = provider;
        this.currentModelId = model;
    }
    public String currentProviderName() { return currentProviderName; }
    public String currentModelId() { return currentModelId; }

    public void registerAll(JsonRpcDispatcher dispatcher) {
        dispatcher.register("ping",                  this::ping);
        // richer health snapshot than ping. The TUI
        // calls this on a 5s timer to render a status badge
        // (idle time, last error, pending permission asks).
        dispatcher.register("engineHealth",          this::engineHealth);
        dispatcher.register("getState",              this::getState);
        // surface the active system prompt
        // (string + section-level provenance) so the
        // TUI /prompt slash command can show the user
        // exactly what the model is seeing.
        dispatcher.register("getSystemPrompt",       this::getSystemPrompt);
        dispatcher.register("getSystemPromptSection",this::getSystemPromptSection);
        // per-phase tool-call budget surface. The
        // tracker is owned by the engine (set via
        // AetherCodeEngine.Builder.phaseTracker). The
        // three RPCs let the TUI / dashboard read state
        // and reconfigure caps.
        dispatcher.register("getPhaseBudget",        this::getPhaseBudget);
        dispatcher.register("setPhase",             this::setPhase);
        dispatcher.register("setPhaseBudget",       this::setPhaseBudget);
        // multi-session surface. The TUI / desktop
        // use these to manage multiple engines in a
        // single daemon (one per cwd, typically). When
        // the engine was built WITHOUT a SessionManager
        // (the default), all RPCs return ok=false.
        //
        // Note: the method names use the "Engines"
        // suffix to avoid collision with the pre-existing
        // listSessions / createSession / deleteSession
        // RPCs (legacy) which operate on the persisted
        // session-store (transcripts on disk). The legacy
        // family operates on the in-memory
        // SessionManager (one engine per session in
        // one process).
        dispatcher.register("listEngines",            this::listEngines);
        dispatcher.register("createEngine",          this::createEngine);
        dispatcher.register("deleteEngine",          this::deleteEngine);
        dispatcher.register("setActiveEngine",       this::setActiveEngine);
        dispatcher.register("getActiveEngine",       this::getActiveEngine);
        dispatcher.register("listTools",             this::listTools);
        // per-tool permission action assessment.
        dispatcher.register("listToolActions",       this::listToolActions);
        dispatcher.register("setModel",              this::setModel);
        dispatcher.register("setPermissionMode",     this::setPermissionMode);
        // R401: the profile override (the user's correction of the
        // intent classifier's verdict).
        dispatcher.register("setProfile",            this::setProfile);
        // per-session skip-confirmation counter.
        dispatcher.register("setSkipConfirmation",  this::setSkipConfirmation);
        // runtime loop-detector threshold tweak.
        // the legacy window/threshold were set at
        // engine build time only (AetherCodeEngine.Builder
        // .loopDetector(window, threshold)). The
        // Settings panel needs a way to nudge them at
        // runtime without re-spawning the JVM, so we
        // delegate to QueryEngine.setLoopDetector which
        // is the same setter the builder uses.
        dispatcher.register("setLoopDetectorThresholds",
                                                       this::setLoopDetectorThresholds);
        // ★ R417: THE PER-TURN BUDGET ★ the turn COUNT (R416) and the turn
        // TIME (R417) — the two knobs that stop a runaway turn. The daemon
        // published the count read-only until now, and the desktop launches
        // the daemon with a fixed command line, so before this the only way
        // to bound a turn was the CLI.
        dispatcher.register("setTurnBudget",
                                                       this::setTurnBudget);
        // toggle the daemon-side "auto-approve
        // low risk tool calls" flag. The default is
        // true (R87's init-time heuristic was always-on;
        // R120 promotes it to a runtime toggle with a
        // desktop UI). The flag is read by
        // JsonRpcPermissionPrompter on every permission
        // ask so a flip takes effect on the very next
        // tool call.
        dispatcher.register("setAutoApproveLowRisk", this::setAutoApproveLowRisk);
        // medium / high-risk auto-approve toggle (headless
        // mode). Same signature as the low-risk toggle.
        dispatcher.register("setAutoApproveMediumHigh", this::setAutoApproveMediumHigh);
        // skip-confirmation adoption stats.
        dispatcher.register("getSkipStats",         this::getSkipStats);
        // heuristic permission-mode suggestion for
        // fresh projects. Returns the cached suggestion
        // (mode + reasons) plus the user's current mode
        // so the UI can render "💡 suggested: X".
        dispatcher.register("getPermissionModeSuggestion",
                this::getPermissionModeSuggestion);
        dispatcher.register("setSystemPrompt",       this::setSystemPrompt);
        dispatcher.register("query",                 this::query);
        dispatcher.register("cancel",                this::cancel);
        // model context-window introspection. The TUI
        // (and any other client) needs to know the
        // current model + its context-window size so it
        // can show "200.0K / 200.0K (100%)" instead of
        // "200.0K / 1.0M (20%)" (the user-reported bug
        // was the TUI showing 100% on MiniMax-M1 when
        // it actually had 1M budget). The endpoint
        // returns: provider (e.g. "minmax"), model
        // (e.g. "MiniMax-M3"), contextWindow (e.g.
        // 1000000), maxOutput (e.g. 512000), and the
        // current usage. Read-only, no side effects.
        dispatcher.register("getContextInfo",        this::getContextInfo);
        // per-session summary. The user explicitly
        // asked for "a summary regardless of whether the
        // task ended correctly" — so this RPC always
        // returns the current SessionStats snapshot
        // (files_written / files_read / shell_calls /
        // queries / state / last_error / by_tool /
        // summary_text). The TUI's "End-of-task" panel
        // and the loop-detected banner both call it.
        dispatcher.register("summary",                this::summary);
        // explicit compact RPC. The TUI's
        // "Suggest Compact" button can call this to
        // trigger a synchronous compaction of the
        // current session's transcript. Returns a
        // summary {compactedFrom, compactedTo,
        // tokensBefore, tokensAfter}. The pre-flight
        // auto-compact (legacy) already runs on every
        // query, but the TUI button needs an
        // explicit endpoint for manual triggers.
        dispatcher.register("compact",               this::compactTranscript);
        // legacy .5: worktree RPCs (Option B). The
        // manager creates a directory under
        // AETHERCODE_WORKTREE_ROOT (default
        // java.io.tmpdir/aethercode-worktrees) so
        // a session can be backed by an isolated
        // workspace. The actual git worktree
        // integration is deferred (see
        // WorktreeManager for the stub).
        dispatcher.register("addWorktree",           this::addWorktree);
        dispatcher.register("removeWorktree",        this::removeWorktree);
        dispatcher.register("listWorktrees",         this::listWorktrees);
        // R388: report the daemon's worktree
        // configuration (source repo + whether real
        // git isolation is available). The client asks
        // the daemon instead of re-deriving the
        // verdict from an absent branch.
        dispatcher.register("worktreeStatus",        this::worktreeStatus);
        // R388c: merge a worktree's branch back into a
        // target branch and optionally clean up.
        dispatcher.register("mergeWorktree",         this::mergeWorktree);
        // legacy .7: supervisor RPCs (Option C).
        // The supervisor is a daemon that owns
        // multiple child daemons (one per
        // project). legacy .7 ships the API +
        // supervisor-mode flag; the actual
        // subprocess management is deferred.
        dispatcher.register("registerChild",         this::registerChild);
        dispatcher.register("unregisterChild",       this::unregisterChild);
        dispatcher.register("listChildren",          this::listChildren);
        // explicit health probe + RPC
        // forwarder. The heartbeat thread runs
        // in the background; this RPC is the
        // synchronous probe for the TUI.
        dispatcher.register("healthCheckChild",      this::healthCheckChild);
        dispatcher.register("forwardRpc",            this::forwardRpc);
        // forward a JSON-RPC notification
        // (fire-and-forget) to a child daemon.
        // Half-step toward a full WS proxy; the
        // HTTP notification path covers
        // permission_response, loop_ack, etc.
        // Live streaming events still need the
        // TUI to connect to the child directly.
        dispatcher.register("proxyNotification",     this::proxyNotification);
        // toggle auto-restart on the
        // supervisor. Off by default; the TUI
        // can flip it on for production.
        dispatcher.register("setAutoRestart",        this::setAutoRestart);
        dispatcher.register("listSessions",          this::listSessions);
        // R388n: rename a session (set its display title). Claude Code's
        // `/resume` selector lets the user rename a session with Ctrl+R.
        dispatcher.register("session/rename",        this::sessionRename);
        // R379: per-session token accounting.
        dispatcher.register("session/tokens",          this::sessionTokens);
        // R379: roll the transcript back to an earlier user message.
        dispatcher.register("rewind",                  this::rewind);
        // R388n: the checkpoint surface — the files, not just the
        // conversation. Claude Code's rewind menu offers "Restore code
        // and conversation" / "Restore conversation" / "Restore code",
        // and only the conversation half existed.
        dispatcher.register("checkpoints/list",       this::checkpointsList);
        dispatcher.register("checkpoints/restore",    this::checkpointsRestore);
        // R388n: "summarize from here" / "summarize up to here".
        dispatcher.register("checkpoints/summarize", this::checkpointsSummarize);
        dispatcher.register("loadSession",           this::loadSession);
        // mint a new session / delete an existing one. The
        // desktop's `createNewSession` action calls createSession
        // (to get a real engine session id, not a local UUID) and
        // then loadSession (to switch). deleteSession removes the
        // JSONL file from the store. Both require a SessionStore
        // to be wired at engine construction; otherwise the
        // RPCs return ENGINE_ERROR.
        dispatcher.register("createSession",         this::createSession);
        dispatcher.register("deleteSession",         this::deleteSession);
        // R710: soft-delete / restore / trash-list RPCs.
        // session/trash is multi-action (empty / restoreId /
        // list / no-args → count). session/softDelete and
        // session/restore are dedicated single-purpose methods
        // for the renderer's Trash tab + the CLI's
        // `ac session trash` / `ac session restore`.
        dispatcher.register("session/softDelete",    this::sessionSoftDelete);
        dispatcher.register("session/restore",      this::sessionRestore);
        dispatcher.register("session/trash",         this::sessionTrash);
        dispatcher.register("listTasks",             this::listTasks);
        // Kanban-style task CRUD. The renderer's
        // Kanban board creates new tasks, updates their
        // status (drag-drop), and lists the live set.
        // createTask fires a `task_event` notification
        // (action="create") via the engine's taskPush so
        // every connected client sees the new column
        // entry. updateTaskStatus fires
        // (action="update"). Both also fan out via the
        // existing listTasks pull path (the desktop
        // refetches on Kanban mount) so a slow WS push
        // doesn't strand a board in a stale state.
        dispatcher.register("createTask",           this::createTask);
        dispatcher.register("updateTaskStatus",     this::updateTaskStatus);
        dispatcher.register("listProjects",          this::listProjects);
        dispatcher.register("switchProject",         this::switchProject);
        // 3-layer memory RPCs. Read + write + the
        // manual compression trigger. See the
        // "R127: 3-layer memory RPCs" block above for
        // the wire shapes. These RPCs are no-ops if
        // the daemon was started without a memory base
        // (the LayeredMemoryStore is null at startup;
        // DaemonRunner injects it after construction).
        dispatcher.register("getMemory",             this::getMemory);
        dispatcher.register("setMemory",             this::setMemory);
        dispatcher.register("listMemory",            this::listMemory);
        dispatcher.register("deleteMemory",          this::deleteMemory);
        dispatcher.register("compressProjectMemory",  this::compressProjectMemory);
        // TUI "View audit log" button + external monitor
        dispatcher.register("viewAuditLog",          this::viewAuditLog);
        // hooks for the lifecycle's strategy chat client
        dispatcher.register("permissionResponse",   this::permissionResponse);
        // live status of the permission queue. The TUI
        // calls this on (re)connect so it can render a
        // "N permission(s) pending" badge even when notifications
        // were missed (e.g. long sleep / fast batch). Returns
        // the count + a per-ask snapshot (id, done, cancelled).
        dispatcher.register("getPermissionStatus",  this::getPermissionStatus);
        dispatcher.register("getMetrics",            this::getMetrics);
        dispatcher.register("getTraces",             this::getTraces);
        dispatcher.register("getTrace",              this::getTrace);
        dispatcher.register("listModels",            this::listModels);
        // R282: registry-backed catalog (the Settings panel
        // uses this; the legacy listModels stays for the
        // engine-state spend view).
        dispatcher.register("listAvailableModels",     this::listAvailableModels);
        // Alias: the desktop SettingsPage.ModelsTab has
        // historically called model/list. Point at the new
        // registry-backed handler so the page works.
        dispatcher.register("model/list",             this::listAvailableModels);
        // retry a previously-failed sub-task. R89 RPC is a thin
        // wrapper over query() that re-issues the sub-task's goal as
        // a new user prompt; the engine retains all prior transcript
        // context, so the model can pick up where the previous
        // attempt left off.
        dispatcher.register("retrySubTask",          this::retrySubTask);
        // install a per-(tool, target) override on top of the
        // current ProjectPermissionPolicy. Mirrors the "always allow
        // for this session" affordance the desktop exposes.
        dispatcher.register("permissionPolicyOverride", this::permissionPolicyOverride);
        // memory browser/editor. The desktop surfaces these
        // through a new MemoryPanel —list / read / write / delete
        // over the same per-scope dirs the engine reads via
        // MemoryPaths.
        dispatcher.register("listMemory",   this::listMemory);
        // R420m: listMemoryFiles — the FILE-based listing the
        // desktop's MemoryPanel calls (aethercode-desktop/src/lib/methods.ts).
        // The HTTP switch has served it since R92; the stdio dispatcher
        // did NOT register it, so the TUI (stdio) could not ask for the
        // list at all. Same handler, one registration per transport.
        dispatcher.register("listMemoryFiles",   this::listMemoryFiles);
        dispatcher.register("readMemoryFile",   this::readMemoryFile);
        dispatcher.register("writeMemoryFile",  this::writeMemoryFile);
        dispatcher.register("deleteMemoryFile", this::deleteMemoryFile);
        // the LoopGuardBanner's "Continue" button calls this to
        // reset the loop detector's tier (so a previously-paused
        // loop can continue past its current streak). The detector
        // is owned by the per-query QueryEngine; when no query is
        // in flight (or the detector was disabled) the RPC is a
        // no-op and returns {ok: true, tier: 0}.
        dispatcher.register("loopAck", this::loopAck);
        // workflow picker. The desktop input bar lets the
        // user attach a workflow to a query; the engine reads the
        // YAML, walks the steps, and emits `workflow_step` side
        // notes so the chat can show "executing step 3 of 7".
        // R102 ships the file-side plumbing (list / read); the
        // executor lands in R103 alongside the workflow-system
        // skill wiring.
        dispatcher.register("listWorkflows",   this::listWorkflows);
        dispatcher.register("getWorkflow",    this::getWorkflow);
        dispatcher.register("runWorkflow",    this::runWorkflow);
        // workflow editor. /workflow create writes a new
        // YAML into `<cwd>/.aethercode/workflows/<name>.yaml`;
        // /workflow modify overwrites an existing one; the
        // path-scope check refuses anything outside the workflow
        // dir. R103 will add a third path `validateWorkflow`
        // for pre-flight schema checks.
        dispatcher.register("writeWorkflow",  this::writeWorkflow);
        dispatcher.register("deleteWorkflow", this::deleteWorkflow);
        // `@`-mention file autocomplete. The input bar
        // listens for `@` and shows a dropdown of cwd files
        // matching the user's prefix. The desktop inserts the
        // chosen path as `@<path>` so the model can see the
        // full path in the prompt. We cap the result at 50
        // entries (sorted, depth-limited) to keep the dropdown
        // usable on large projects.
        dispatcher.register("listCwdFiles", this::listCwdFiles);
        // skill registry. Read SKILL.md from
        // <cwd>/.aethercode/skills/ and ~/.minimax/skills/; let the
        // desktop list, fetch, and force-reload. Auto-reload runs
        // every 10s in the background; the reloadSkills RPC is the
        // explicit user-triggered equivalent.
        dispatcher.register("listSkills",     this::listSkills);
        dispatcher.register("getSkillBody",   this::getSkillBody);
        dispatcher.register("reloadSkills",   this::reloadSkills);
        dispatcher.register("addSkill",      this::addSkill);
        dispatcher.register("reloadRegistries", this::reloadRegistries);
        // Mavis agent registry. Read ~/.minimax/agents/<n>/agent.md
        // and expose the list to the desktop. The workflow executor's
        // kind: agent step uses getAgentBody internally; we expose it
        // on the wire too so the desktop can preview an agent's body
        // before wiring it into a workflow.
        dispatcher.register("listAgents",     this::listAgents);
        // R379: mark an agent as the session default.
        dispatcher.register("agent/setDefault", this::setDefaultAgent);
        dispatcher.register("getAgentBody",   this::getAgentBody);
        // dynamic Agent CRUD. The Settings
        // panel's "Agents" tab uses these to
        // create / update / delete agents on disk
        // (the same on-disk file the registry
        // reads). The registry reloads after
        // each call so listAgents sees the new
        // entry without a manual refresh.
        dispatcher.register("createAgent",    this::createAgent);
        dispatcher.register("updateAgent",    this::updateAgent);
        dispatcher.register("deleteAgent",    this::deleteAgent);
        // re-read every agent file from
        // disk. The Settings panel calls this
        // after a model change so the editor
        // sees the just-saved frontmatter
        // (e.g. the new model: field).
        dispatcher.register("reloadAgents",   this::reloadAgents);
        // engine health + concurrency profile. The
        // StatusBar polls getEngineStats every 5s; the Settings
        // panel writes setConcurrencyProfile when the user
        // changes the profile dropdown.
        dispatcher.register("getEngineStats",         this::getEngineStats);
        dispatcher.register("setConcurrencyProfile",  this::setConcurrencyProfile);
        // server-pushed transcript recovery. The
        // desktop's `transcript_event` subscriber keeps the
        // renderer's `messages` array in sync with every
        // appendMessage / loadSession. After a WS reconnect
        // (or on first launch), the renderer calls this RPC
        // to back-fill the messages it missed —the
        // alternative would be re-reading localStorage, but
        // localStorage is being retired in legacy.
        dispatcher.register("getTranscript",         this::getTranscript);
        // multi-provider support. The renderer's
        // Settings panel reads listProviders on open to
        // populate the provider picker; switchProvider
        // takes a (providerName, model) pair and rebuilds
        // the engine's ChatClient on the fly. Returns the
        // updated list of available models for the new
        // provider so the renderer can refresh its
        // model picker in one round-trip.
        dispatcher.register("listProviders",         this::listProviders);
        dispatcher.register("switchProvider",       this::switchProvider);
        // R285: hot-swap just the variant. Called
        // by the renderer's Quality dropdown when
        // the user picks low / medium / high /
        // xhigh without changing the model.
        dispatcher.register("switchVariant",        this::switchVariant);
        // R284: pre-compaction snapshot access. The desktop
        // MessageList reads these when the user clicks
        // "View original" on a compacted message — the
        // renderer hits compact/listSnapshots to populate
        // the per-message chip and compact/getSnapshot to
        // load the actual transcript into a modal.
        dispatcher.register("compact/listSnapshots", this::compactListSnapshots);
        dispatcher.register("compact/getSnapshot",   this::compactGetSnapshot);
        // toggle the boulder auto-continue per session. The
        // TUI's countdown toast calls this with `stopped=true` when
        // the user clicks "Stop"; the next user-prompt submit clears
        // it (see the query() handler) so the user can keep
        // working with the model after the stop.
        dispatcher.register("setContinuationStopped", this::setContinuationStopped);
        // cancel a running background subagent. The
        // TUI / desktop panel calls this when the user
        // presses 'c' on a RUNNING row (TUI) or clicks the
        // Cancel button (desktop). The registry's cancel()
        // interrupts the worker thread; the
        // subagent_event notification carries the result
        // back to the same UI.
        dispatcher.register("subagentCancel", this::subagentCancel);
        // R362 Round 3: retry button (desktop
        // SubagentPanel). The registry's retry()
        // resets FAILED / CANCELLED state and
        // restarts a fresh worker thread; the
        // subagent_event notification carries the
        // new RUNNING transition back to the same UI.
        dispatcher.register("subagentRetry", this::subagentRetry);
        // R373: per-agent dashboard snapshot. The desktop
        // SubagentPanel's "Dashboard" tab polls this every
        // ~1.5s; returns a flattened Map (totals + agents[])
        // so the JSON-RPC payload is renderer-friendly. See
        // subagentDashboard(Object) for the wire shape.
        dispatcher.register("subagentDashboard", this::subagentDashboard);
        // R374.2: per-agent concurrency quota setter. The
        // desktop's SubagentDashboard surfaces the quota
        // per card; clicking the value opens an editor
        // that calls this RPC. A non-positive `quota`
        // resets to the limiter's DEFAULT_QUOTA (= 1),
        // useful for "remove the custom override"
        // semantics — the dashboard treats quota=0 the
        // same as unset.
        dispatcher.register("subagentSetQuota", this::subagentSetQuota);
        // R374.3: reset the circuit breaker for a single
        // agent name. Wired to the dashboard's "Reset
        // circuit" button (visible only when the chip
        // shows OPEN / HALF_OPEN). The user has fixed
        // the underlying cause and wants to skip the
        // 60s cooldown; the breaker clears the slot so
        // the next register() call succeeds immediately.
        dispatcher.register("subagentResetCircuit", this::subagentResetCircuit);
        // R375.1: reset every circuit breaker. Wired to
        // the dashboard header's "Reset all circuits"
        // button — used for fleet-wide recovery after a
        // bad deploy tripped multiple breakers at once.
        // The dashboard renders this button only when
        // totals.circuitOpen + totals.circuitHalfOpen
        // > 0; for a fleet with no tripped breakers the
        // button is hidden so the user can't accidentally
        // click it.
        dispatcher.register("subagentResetAllCircuits", this::subagentResetAllCircuits);
        // R693: single-test eval runner. The Python harness in
        // D:\research\ai-agent-eval\harness\runner.py sends one
        // EvalRequest JSON, the daemon runs it through AgentRunner
        // (in core.eval), and returns EvalResult. This is the
        // production counterpart to the mock-based baselines; see
        // evaluation-framework.md sec.8 for the integration steps.
        dispatcher.register("agent.run",             this::evalRunTest);
        dispatcher.register("evalRunTest",           this::evalRunTest);
        dispatcher.register("eval/aggregate",        this::evalAggregate);
        dispatcher.register("eval.listCategories",   this::evalListCategories);
        dispatcher.register("eval/listCategories",   this::evalListCategories);
        // R419w: the report of the runs THIS daemon did. The daemon
        // kept no record of its eval runs, so a client had no way to
        // see what had actually been measured here — the desktop
        // panel reached for a hard-coded path on the developer's disk
        // instead. This returns the aggregate of the daemon's own
        // history, and the verdict comes from the daemon's own gate
        // (a renderer never decides on its own whether a run failed).
        dispatcher.register("eval.lastReport",       this::evalLastReport);
        dispatcher.register("eval/lastReport",       this::evalLastReport);
        // R419y: the comparison, with its uncertainty. "Is the new
        // version better, or is the difference noise?" — the answer
        // carries the suite's minimum detectable effect, and a change
        // below it is reported as 读不出 rather than as an improvement.
        dispatcher.register("eval.compare",        this::evalCompare);
        dispatcher.register("eval/compare",        this::evalCompare);
        // R419u: the JUDGE, in the repository. Before this round the
        // judge protocol lived in a process outside the daemon, so
        // "who decides whether a run passed" was not a question this
        // codebase could answer. Both arms are needed: the stdio
        // daemon uses the dispatcher, the HTTP+WS daemon uses the
        // switch in HttpJsonRpcServer.dispatch (Lesson 770).
        dispatcher.register("eval/judge",            this::evalJudge);
        dispatcher.register("eval.judge",            this::evalJudge);
        // R694 follow-up: llm.complete RPC for the Python harness's
        // multi-judge panel (harness/runner.py:466 _eval_llm_judge).
        // One-shot text completion, no tool pool, no streaming.
        // Returns {"text": "...", "model": "...", "tokens_in": N,
        // "tokens_out": M, "latencyMs": K}.
        dispatcher.register("llm.complete",           this::llmComplete);
        // R700 — SDD product integration. sdd.start / sdd.advance /
        // sdd.status / sdd.abort / sdd.listRuns are wired by the
        // orchestrator installed via setSddOrchestrator() above.
        dispatcher.register("sdd.start",              this::sddStart);
        dispatcher.register("sdd.advance",            this::sddAdvance);
        dispatcher.register("sdd.status",             this::sddStatus);
        dispatcher.register("sdd.abort",              this::sddAbort);
        dispatcher.register("sdd.listRuns",           this::sddListRuns);
    }

    // ------------------------------------------------------------------
    // setContinuationStopped
    // ------------------------------------------------------------------

    /**
     * Toggle the per-session "auto-continue stopped" flag. Called
     * by the TUI's countdown toast when the user clicks "Stop",
     * and cleared on the next {@code query} call so the user can
     * keep working with the model after the stop.
     *
     * <p>Shape:
     * <ul>
     *   <li>in:  {@code { stopped: true|false }} —     *       when {@code sessionId} is omitted we use the
     *       engine's current session</li>
     *   <li>out: {@code { stopped: bool, sessionId: string }}</li>
     * </ul>
     */
    @SuppressWarnings("unchecked")
    public Object setContinuationStopped(Object params) {
        Map<String, Object> p = asMap(params);
        String sessionId = (String) p.get("sessionId");
        if (sessionId == null || sessionId.isBlank()) {
            sessionId = engine.appState().sessionId();
        }
        Object stoppedRaw = p.get("stopped");
        boolean stopped = stoppedRaw instanceof Boolean b
                ? b.booleanValue() : true;
        if (continuationDispatcher != null) {
            continuationDispatcher.setContinuationStopped(sessionId, stopped);
        }
        LOG.info("R89 setContinuationStopped session={} stopped={}", sessionId, stopped);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("sessionId", sessionId);
        r.put("stopped", stopped);
        return r;
    }

    // ------------------------------------------------------------------
    // Permission ask over JSON-RPC
    // ------------------------------------------------------------------

    /**
     * Internal record of a permission decision the client has made.
     *
     * <p><b>R388l — the optional {@code comment}.</b> A client may attach a
     * free-text comment to its answer ("yes, but write to /tmp first",
     * "no — use the read-only tool"). The comment is the USER'S OWN WORDS and
     * is kept separate from {@code reason}, which is the mechanical audit
     * trail ("TUI picked allow"). Keeping them apart is what lets the
     * executor present the comment to the model without also presenting
     * boilerplate as if the user had said it.
     *
     * <p>Adding a component to a record is source-compatible for every
     * construction site that uses the two-argument form, so the
     * two-argument constructor is kept and the one-argument form delegates
     * with a null comment.
     *
     * <p>★ R492: THE ANSWER CARRIES THE SCOPE IT TOOK EFFECT AT ★
     * {@code scope} is the scope the daemon actually installed the
     * answer's rule at -- "session" / "project" / "user" -- and null
     * when the answer remembered nothing (a one-off answer, or a
     * remembered answer whose rule could not be installed).
     *
     * <p>★ WHY IT RIDES ON THE ANSWER ★ the scope used to be dropped
     * here: {@code permissionResponse} knew it, and the answer the
     * prompter received did not.  So the audit row could not say
     * whether an ALLOW was a one-off or a standing permission -- and
     * that is exactly the half an auditor needs.
     *
     * <p>★ THE OLD {@code isPersist()} IS GONE ★ it asked "does this
     * answer persist?" from the DECISION NAME alone, and it had no
     * reader at all -- "always_allow" and "allow" behaved identically.
     * The scope answers the same question with the fact that actually
     * carries it, so the old shape is retired rather than kept next to
     * the new one (two answers to one question drift).
     */
    public record PermissionDecision(String decision, String reason, String comment, String scope) {
        /** Pre-R388l shape — a decision with no user comment. */
        public PermissionDecision(String decision, String reason) {
            this(decision, reason, null, null);
        }
        /** Pre-R492 shape — a decision with a comment but no scope. */
        public PermissionDecision(String decision, String reason, String comment) {
            this(decision, reason, comment, null);
        }
        public boolean isAllow() { return DECISION_ALLOW.equals(decision) || DECISION_ALWAYS_ALLOW.equals(decision); }
        /** The user's comment, or {@code null} when they gave none. */
        public String comment() {
            return comment == null || comment.isBlank() ? null : comment;
        }
        /** The scope the answer remembered at, or null when it did not. */
        public String rememberedScope() {
            return scope == null || scope.isBlank() ? null : scope;
        }
    }

    /** Issue a permission ask to the client. Returns a future that the
     *  permissionResponse handler will resolve. If no client is
     *  connected (e.g. tests), returns a future that fails immediately
     *  so the caller can fall back to the in-process policy.
     *
     *  <p>R163: callers are encouraged to pass the live
     *  {@code AppState.runId()} (or the engine's
     *  {@code StreamingToolExecutor.runId}) as {@code runId} so the
     *  TUI can correlate multiple pending asks to a single run. The
     *  the legacy default was {@code "n/a"} which made the field
     *  effectively useless — every ask showed up as the same opaque
     *  token. Pass null or blank to keep the legacy {@code "n/a"}
     *  shape (existing callers that don't track a runId continue to
     *  work). */
    /**
     * Issue a permission ask to the client, WITH AN EXPLICIT DEADLINE.
     *
     * <p>R388m: the daemon is the authority on WHEN the ask expires.
     * A client that wants to show a countdown used to have to guess a
     * timeout — and a client that guessed wrong either (a) counted down
     * to zero while the daemon was still willing to wait, and denied a
     * call the user was about to approve, or (b) kept waiting after the
     * daemon had already denied.
     *
     * <p>So the ask carries its own deadline:
     *
     * <ul>
     *   <li>{@code timeoutMs} — how long the daemon will wait;</li>
     *   <li>{@code expiresAtMs} — the wall-clock instant it expires.</li>
     * </ul>
     *
     * <p>A client that does not understand these fields ignores them and
     * behaves exactly as before — the daemon's timeout is still the
     * backstop. A client that DOES understand them can show an accurate
     * countdown and deny at the deadline itself, so the user is told the
     * truth instead of watching a stalled prompt.
     *
     * <p>★ WHY THIS IS A SEPARATE METHOD AND NOT AN OVERLOAD ★
     *
     * <p>The first version of R388m added a SIX-argument
     * {@code askPermission(..., long timeoutMs)} and had the prompter call
     * it directly. That silently broke every test stub that overrides the
     * FIVE-argument {@code askPermission}: the override was no longer
     * reached, the ask went unanswered, and the test observed a TIMEOUT
     * instead of the contract it was testing.
     *
     * <p>(Lesson 1328's shape: a shared registration point makes a wiring
     * difference invisible — here the difference was an OVERLOAD, and the
     * only symptom was a timeout message.)
     *
     * <p>So the ask is still issued by the ONE method everyone overrides.
     * The deadline travels as an argument to this wrapper, which sets it
     * and then calls the overridable method.
     *
     * @param timeoutMs the daemon-side deadline in milliseconds; {@code 0}
     *                  means "no deadline" and no deadline fields are
     *                  published
     */
    public CompletableFuture<PermissionDecision> askPermissionWithDeadline(
            String runId, String toolName, Map<String, Object> input,
            String reason, String riskLevel, long timeoutMs) {
        // Set the deadline, then issue the ask through the OVERRIDABLE
        // method. The field is consumed by that call.
        pendingDeadlineMs.set(timeoutMs > 0 ? timeoutMs : 0L);
        try {
            return askPermission(runId, toolName, input, reason, riskLevel);
        } finally {
            pendingDeadlineMs.set(0L);
        }
    }

    /**
     * R444: the ask, with the rule table's verdict attached.
     *
     * <p>★ WHY IT IS NOT AN ARGUMENT OF {@code askPermission} ★ that
     * method is the OVERRIDABLE one — every test stub overrides the
     * five-argument form, so adding a parameter would change the contract
     * they implement. The deadline already solves the same problem the
     * same way: a field is set here, the overridable method consumes it,
     * and the field is cleared on the way out. This is that pattern, once
     * more.
     *
     * <p>The explanation is published as {@code categories} and
     * {@code matchedRules}. It carries NO risk level: the level the
     * renderer shows is the one that decided the ask, and two risk levels
     * on one payload would leave the renderer unable to tell which one
     * decided.
     *
     * @param explanation the rule table's verdict, or {@code null} for
     *                    "this ask was not classified"
     */
    public CompletableFuture<PermissionDecision> askPermissionWithExplanation(
            String runId, String toolName, Map<String, Object> input,
            String reason, String riskLevel, long timeoutMs,
            RiskExplanation explanation) {
        // ★ R477: this delegates, so there is ONE wrapper that sets up
        // the ask's context -- not two wrappers that each remember half
        // of it.  A null options list means "this ask publishes no
        // matrix" (an old caller that only wants the explanation).
        return askPermissionWithConsentOptions(
                runId, toolName, input, reason, riskLevel, timeoutMs, explanation, null);
    }

    /**
     * ★ R477: the ask, with the CONSENT MATRIX attached.
     *
     * <p>The matrix is the set of ANSWERS the user may pick.  The
     * daemon publishes it in the ask's payload and the client picks
     * one by index -- so the daemon and the client agree on what the
     * answers are without either of them keeping a second copy.
     *
     * <p>★ WHY IT IS A SEPARATE WRAPPER AND NOT AN ARGUMENT OF
     * {@code askPermission} ★ the same reason as the deadline and the
     * explanation: {@code askPermission} is the OVERRIDABLE method,
     * every test stub overrides the five-argument form, and adding a
     * parameter would change the contract they implement.  The only
     * symptom of getting that wrong is a timeout instead of the
     * contract (Lesson 1328's shape).
     *
     * @param options the answers to publish, or {@code null} for
     *                "publish no matrix" (the payload then carries no
     *                {@code options} field at all, and a client falls
     *                back to its own list)
     */
    public CompletableFuture<PermissionDecision> askPermissionWithConsentOptions(
            String runId, String toolName, Map<String, Object> input,
            String reason, String riskLevel, long timeoutMs,
            RiskExplanation explanation, List<ConsentOption> options) {
        pendingExplanation.set(explanation);
        pendingConsentOptions.set(options);
        try {
            return askPermissionWithDeadline(runId, toolName, input, reason, riskLevel, timeoutMs);
        } finally {
            pendingExplanation.set(null);
            pendingConsentOptions.set(null);
        }
    }

    /**
     * Issue a permission ask to the client.
     *
     * <p>★ THIS IS THE ONE METHOD THAT ISSUES THE ASK ★ — every stub and
     * every override in the codebase hooks THIS signature, so the ask must
     * never be issued from a different overload. See
     * {@link #askPermissionWithDeadline} for why the deadline is not an
     * argument here.
     */
    public CompletableFuture<PermissionDecision> askPermission(
            String runId, String toolName, Map<String, Object> input,
            String reason, String riskLevel) {
        if (notifier == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("no client"));
        }
        String requestId = "perm-" + java.util.UUID.randomUUID();
        CompletableFuture<PermissionDecision> fut = new CompletableFuture<>();
        pendingPermissions.put(requestId, fut);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("requestId", requestId);
        payload.put("runId",     (runId == null || runId.isBlank()) ? "n/a" : runId);
        payload.put("tool",      toolName);
        payload.put("input",     input);
        payload.put("reason",    reason);
        payload.put("riskLevel", riskLevel);
        // R444: the rule table's verdict — which rules fired and which
        // categories they emitted. This is the EXPLANATION ("why is this
        // risky?"); the risk LEVEL above stays the daemon's own decision,
        // and no second risk level travels with it.
        //
        // Published even when empty: "no specific rule matched" IS an
        // answer, and a renderer must be able to tell it apart from "the
        // daemon did not classify this call" — which is the case where
        // the field is ABSENT.
        RiskExplanation why = pendingExplanation.getAndSet(null);
        if (why != null) {
            payload.put("categories", why.categories());
            payload.put("matchedRules", why.matchedRules());
        }
        // ★ R477: THE CONSENT MATRIX -- the ANSWERS the user may pick.
        //
        // Published only when there is one.  A client that finds no
        // `options` field falls back to its own list (an older
        // daemon); a client that finds one MUST use it -- it is the
        // daemon's list of answers, not the client's.
        List<ConsentOption> options = pendingConsentOptions.getAndSet(null);
        if (options != null && !options.isEmpty()) {
            payload.put("options", ConsentOptionMatrix.toWire(options));
        }
        // ★ R477: remember what this ask was ABOUT, so the answer can
        // be acted on.  The daemon installs the rule the chosen option
        // means (a tool rule for the standard answers, a category rule
        // for the wildcard pair) -- the client does not have to send a
        // second RPC to make its answer stick.
        pendingAskContexts.put(requestId, new PermissionAskContext(toolName, input, options));
        // The context must not outlive the ask: a timed-out ask that
        // nobody answers would otherwise keep its entry forever.
        fut.whenComplete((d, e) -> pendingAskContexts.remove(requestId));
        // R388m: publish the deadline so the client can count down on the
        // SAME clock the daemon enforces. Without it the client either
        // guesses (and may deny a call the user was about to approve) or
        // waits past the daemon's own timeout (and the user watches a
        // prompt that has already been resolved).
        //
        // The value comes from the field that
        // {@link #askPermissionWithDeadline} set — see that method for
        // why the deadline is NOT an argument of this one.
        long timeoutMs = pendingDeadlineMs.getAndSet(0L);
        if (timeoutMs > 0) {
            payload.put("timeoutMs", timeoutMs);
            payload.put("expiresAtMs", System.currentTimeMillis() + timeoutMs);
        }
        // include the current pending count in every
        // permission_request so a TUI that joins late (or comes
        // back from sleep and missed a few notifications) can
        // render a "N permission(s) pending" badge without
        // having to issue a separate getPermissionStatus RPC.
        payload.put("pendingCount", pendingPermissions.size());
        notifier.accept(new JsonRpcNotification(
                org.aethercode.protocol.jsonrpc.JsonRpcMessage.VERSION,
                NOTIFY_PERMISSION_REQUEST, payload));
        return fut;
    }

    /**
     * number of permission asks that have been issued but
     * not yet answered. Surfaced in the TUI's status bar so the
     * user can see "1 permission pending" when a long-running
     * tool batch is awaiting decisions on multiple calls.
     * Atomic counter view of {@link #pendingPermissions}.
     */
    public int pendingPermissionCount() {
        return pendingPermissions.size();
    }

    /**
     * snapshot of all pending permission asks, keyed by
     * {@code requestId}. Each entry carries the tool name, input
     * (best-effort), reason and risk level so the TUI can render
     * a queue panel when multiple asks are in flight. Read-only
     * view — the caller must not mutate the returned map.
     */
    public java.util.Map<String, java.util.Map<String, Object>> pendingPermissionSnapshot() {
        java.util.Map<String, java.util.Map<String, Object>> out =
                new java.util.LinkedHashMap<>();
        for (var e : pendingPermissions.entrySet()) {
            java.util.Map<String, Object> v = new java.util.LinkedHashMap<>();
            // The requestId is the only thing we reliably know
            // without rebuilding the notification payload. We
            // also surface the request future's completion
            // status so a TUI can show "stale" / "cancelled"
            // hints if the future has been completed but not
            // removed yet.
            v.put("requestId", e.getKey());
            v.put("done",      e.getValue().isDone());
            v.put("cancelled", e.getValue().isCancelled());
            v.put("completedExceptionally", e.getValue().isCompletedExceptionally());
            out.put(e.getKey(), v);
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    /**
     * getter for the autoApproveLowRisk flag.
     * The {@link org.aethercode.protocol.permissions.JsonRpcPermissionPrompter}
     * reads this on every permission ask; the value
     * is volatile so a flip is visible without a
     * reconnect.
     */
    public boolean isAutoApproveLowRisk() { return autoApproveLowRisk; }
    public long getAutoApprovedCount() { return autoApprovedCount.get(); }
    /**
     * setter for the autoApproveLowRisk flag.
     * Returns the new value. The store's RPC wiring
     * uses this; the local setter is also exposed for
     * tests + the Java SDK / SDK consumer.
     */
    public AetherCodeMethods setAutoApproveLowRisk(boolean enabled) {
        this.autoApproveLowRisk = enabled;
        return this;
    }

    /**
     * getter for the autoApproveMediumHigh flag.
     * Mirrors {@link #isAutoApproveLowRisk} but covers
     * medium / high risk. The
     * {@link org.aethercode.protocol.permissions.JsonRpcPermissionPrompter}
     * checks BOTH this and the low-risk flag; whichever
     * applies wins. Critical risk is never short-circuited.
     */
    public boolean isAutoApproveMediumHigh() { return autoApproveMediumHigh; }

    /**
     * live permission-mode name (the canonical {@link
     * org.aethercode.core.permission.PermissionMode} enum string).
     * The {@link org.aethercode.protocol.permissions.JsonRpcPermissionPrompter}
     * reads this on every ask and short-circuits the autoApproveMediumHigh
     * path when the user is in an explicit-ask mode (ASK_BEFORE_TOOL /
     * DEFAULT / PLAN) — R277 fix. Returns {@code "DEFAULT"} if the
     * engine is null (defensive fallback for unit tests).
     */
    public String currentPermissionModeName() {
        if (engine == null) return "DEFAULT";
        try {
            return engine.appState().permissionMode().name();
        } catch (Throwable t) {
            return "DEFAULT";
        }
    }

    /**
     * true iff the current permission mode is one of the explicit-ask
     * tiers (ASK_BEFORE_TOOL / DEFAULT / PLAN). The JsonRpcPermissionPrompter
     * skips the autoApproveMediumHigh short-circuit when this returns true
     * so the user's "主动询问" / "ask" choice is actually honoured — the
     * R268d default-flipped-to-true change made the flag override the
     * mode, which silently bypassed every medium/high-risk call. R277
     * restores the mode-as-source-of-truth invariant.
     */
    public boolean isAskMode() {
        String m = currentPermissionModeName();
        return "ASK_BEFORE_TOOL".equals(m) || "DEFAULT".equals(m) || "PLAN".equals(m);
    }

    /**
     * local setter (Java SDK / tests). Returns
     * the new value for chaining. The wire-level setter
     * is {@code setAutoApproveMediumHigh(Object params)}
     * below.
     */
    public AetherCodeMethods setAutoApproveMediumHigh(boolean enabled) {
        this.autoApproveMediumHigh = enabled;
        return this;
    }

    /**
     * total number of medium / high-risk tool
     * calls auto-approved since the daemon started.
     * Surfaced via the {@code setAutoApproveMediumHigh}
     * RPC response so the UI can render a separate
     * "elevated auto-allow: N" indicator distinct from
     * the everyday low-risk count.
     */
    public long getAutoApprovedElevatedCount() { return autoApprovedElevatedCount.get(); }

    /**
     * The answer to a permission ask.
     *
     * <p>★ R477: the answer now CARRIES ITS SCOPE ★ before R477 the
     * answer was a decision and nothing else: {@code PermissionDecision.isPersist}
     * existed and was NEVER read, so {@code always_allow} and
     * {@code always_deny} behaved exactly like {@code allow} and
     * {@code deny} -- the "from now on" part of the answer never
     * reached the runtime.  A client that wanted a remembered answer
     * had to send a SECOND RPC ({@code permissionPolicyOverride}),
     * which meant the client and the daemon each had to know what
     * remembering meant.
     *
     * <p>So the answer names the option it picked:
     * <ul>
     *   <li>{@code optionIndex} -- the index of the option the daemon
     *       published in the ask's payload.  The daemon looks the
     *       option up in ITS OWN list, so the client cannot ask for an
     *       answer that was never offered.</li>
     *   <li>{@code scope} -- the fallback for a client that does not
     *       send an index: "remember this decision at this scope".</li>
     * </ul>
     *
     * <p>When the picked option is remembered, the daemon installs the
     * rule that option means: a TOOL rule for the standard answers
     * ({@code permissionPolicyOverride}'s shape) and a CATEGORY rule
     * for the wildcard pair.
     */
    public Object permissionResponse(Object params) {
        Map<String, Object> p = asMap(params);
        String requestId = stringOrThrow(p, "requestId");
        String decision = String.valueOf(p.getOrDefault("decision", DECISION_DENY));
        String reason = String.valueOf(p.getOrDefault("reason", ""));
        // R388l: the optional `comment` is the USER'S OWN WORDS attached
        // to the answer. It is separate from `reason` (the mechanical audit
        // trail) so the executor can hand the model the human sentence
        // without dressing boilerplate up as the user's voice. A client
        // that predates R388l simply omits the field — the answer still
        // works, it just carries no comment.
        String comment = p.get("comment") instanceof String cs ? cs : null;
        CompletableFuture<PermissionDecision> fut = pendingPermissions.remove(requestId);
        PermissionAskContext ctx = pendingAskContexts.remove(requestId);
        if (fut == null) {
            // Stale / unknown id —the client may have sent a reply
            // for a permission we already timed out. Don't error; just
            // log.
            LOG.warn("permissionResponse for unknown requestId: {}", requestId);
            return Map.of("ok", false, "reason", "unknown requestId");
        }

        // ★ R477: resolve the answer against the OPTIONS THIS ASK
        // PUBLISHED.  The daemon looks the option up in its own list,
        // so a client cannot name an answer that was never offered.
        ConsentOption chosen = null;
        Object rawIndex = p.get("optionIndex");
        if (rawIndex instanceof Number n && ctx != null) {
            int want = n.intValue();
            for (ConsentOption o : ctx.options()) {
                if (o.index() == want) { chosen = o; break; }
            }
            if (chosen == null) {
                LOG.warn("permissionResponse: optionIndex {} is not one of the published options for {}",
                        want, requestId);
            }
        }
        String scope = p.get("scope") instanceof String s && !s.isBlank() ? s : null;
        if (chosen != null) {
            // The published option is the answer -- the daemon's own
            // words, not the client's paraphrase.
            decision = chosen.decision().wire();
            scope = chosen.isWildcard() || chosen.kind() == org.aethercode.permission.prompt.OptionKind.STANDARD
                    ? chosen.scope().wire()
                    : null;
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("requestId", requestId);
        out.put("decision", decision);

        // ★ R477: REMEMBER IT ★ the daemon installs the rule the answer
        // means, so the client does not have to send a second RPC and
        // the scope does not have to survive a second hop.
        boolean remembered = false;
        String rememberError = null;
        // ★ R492: THE SCOPE THAT ACTUALLY TOOK EFFECT ★ the answer the
        // prompter receives carries this, so the audit row can say
        // whether the ALLOW was a one-off or a standing permission.  It
        // is the scope the daemon INSTALLED, not the one that was asked
        // for: an install that failed remembered nothing.
        String installedScope = null;
        if (scope != null && ctx != null) {
            Map<String, Object> install = rememberConsentAnswer(ctx, chosen, scope, decision);
            remembered = Boolean.TRUE.equals(install.get("ok"));
            if (!remembered) {
                rememberError = String.valueOf(install.get("reason"));
            }
            installedScope = effectiveScope(remembered, scope);
            out.put("scope", scope);
        }
        if (chosen != null) out.put("optionIndex", chosen.index());
        out.put("remembered", remembered);
        if (rememberError != null) out.put("rememberError", rememberError);

        fut.complete(new PermissionDecision(decision, reason, comment, installedScope));
        return out;
    }

    /**
     * ★ R492: THE SCOPE THAT TOOK EFFECT ★
     *
     * <p>The scope an answer remembers at is the scope whose rule was
     * actually INSTALLED.  An install that failed (a scope the daemon
     * does not know, a rule that could not be persisted) remembered
     * nothing -- and the trail must not claim it did.
     *
     * <p>★ WHY IT IS A NAMED FUNCTION ★ the rule "the scope travels only
     * when the install succeeded" is a rule about BEHAVIOUR, and a
     * behaviour rule has to be measurable.  Written inline it would be
     * one `if` among many, and the gate could only pin its spelling.
     */
    static String effectiveScope(boolean remembered, String scope) {
        return remembered ? scope : null;
    }

    /**
     * ★ R477: install the rule a consent answer means.
     *
     * <p>★ TWO KINDS OF ANSWER, TWO KINDS OF RULE ★ the standard
     * answers ("allow this tool for this session / project / me") are
     * TOOL rules -- the tool plus the call's target, which is what
     * {@code permissionPolicyOverride} installs.  The wildcard pair
     * ("allow all {@code shell.package_install}") is a CATEGORY rule
     * -- the category alone, with no tool and no target, because "all
     * npm installs" is exactly the set of calls whose categorisation
     * emitted that category.
     *
     * @param scope the scope the answer remembers at
     */
    private Map<String, Object> rememberConsentAnswer(
            PermissionAskContext ctx, ConsentOption chosen, String scope, String decision) {
        if (!"session".equals(scope) && !"project".equals(scope) && !"user".equals(scope)) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", false);
            out.put("reason", "scope must be 'session', 'project', or 'user'");
            return out;
        }
        org.aethercode.permission.Rule rule;
        if (chosen != null && chosen.isWildcard() && chosen.wildcardSubCategory() != null) {
            // The wildcard pair: a CATEGORY rule.
            rule = new org.aethercode.permission.Rule(
                    "*", null,
                    "R477 consent wildcard (" + scope + ")",
                    chosen.wildcardSubCategory());
        } else {
            // The standard answers: a TOOL rule on the call's target.
            String target = permissionTarget(ctx.input());
            String matcher = target.isBlank()
                    ? null
                    : java.util.regex.Pattern.quote(target);
            rule = new org.aethercode.permission.Rule(
                    ctx.tool(), matcher, "R477 consent answer (" + scope + ")");
        }
        // ★ THE "ALWAYS_*" SPELLINGS ★ the wire has four decision names
        // ("allow" / "deny" / "always_allow" / "always_deny").  The
        // "always_" pair means the same thing as its plain twin -- the
        // REMEMBERING is carried by the scope, not by the name -- so
        // the rule's decision is read from the pair, not from the
        // string.  Without this, an "always_allow" answer would have
        // installed a DENY rule.
        String ruleDecision = ("allow".equals(decision) || "always_allow".equals(decision))
                ? "allow"
                : "deny";
        return installPermissionRule(rule, ruleDecision, scope);
    }

    /**
     * ★ R477: the target a remembered answer applies to.
     *
     * <p>★ ONE DERIVATION ★ the desktop derived this from the input
     * ({@code targetFromInput}) and the TUI derived it again (a
     * four-key chain in {@code tui.tsx}).  Two derivations of one fact
     * drift -- and they had: the desktop preferred {@code cmd} /
     * {@code script}, the TUI did not know those keys at all.  The
     * daemon derives it once, from the ask it published.
     */
    static String permissionTarget(Map<String, Object> input) {
        if (input == null) return "";
        for (String key : new String[]{"command", "file_path", "path", "url"}) {
            Object v = input.get(key);
            if (v instanceof String s && !s.isBlank()) return s;
        }
        return "";
    }

    /**
     * live status of the permission queue. Returns the
     * current pending count plus a per-ask snapshot (id, done,
     * cancelled, completedExceptionally) so a TUI that joins
     * late (or comes back from sleep and missed a few
     * notifications) can render a "N permission(s) pending"
     * badge without having to re-derive the state from
     * individual notifications.
     *
     * <p>No params. The RPC is read-only; safe to call on every
     * (re)connect.
     */
    public Object getPermissionStatus(Object params) {
        return Map.of(
                "ok", true,
                "pendingCount", pendingPermissions.size(),
                "autoApprovedCount", autoApprovedCount.get(),
                "autoApprovedElevatedCount", autoApprovedElevatedCount.get(),
                "autoApproveLowRisk", autoApproveLowRisk,
                "autoApproveMediumHigh", autoApproveMediumHigh,
                "asks", pendingPermissionSnapshot());
    }

    // ------------------------------------------------------------------
    // Task list (lightweight —full task graph is not exported)
    // ------------------------------------------------------------------

    public Object listTasks(Object params) {
        // return the real TaskRegistry's live
        // task list. legacy-3 this RPC derived tool
        // calls from the current session's transcript —        // a "tasks" view, but not the engine's task
        // graph. The Kanban board needs the real graph
        // (USER / AGENT task types, parent/child links,
        // live status transitions) so we use the
        // process-singleton TaskRegistry from here.
        // The tool-call view is still useful (and
        // cheaper) so the desktop's TaskList panel
        // keeps using it via a separate code path.
        java.util.List<org.aethercode.tasks.Task> live =
                org.aethercode.tasks.TaskRegistry.instance().list();
        List<Map<String, Object>> out = new ArrayList<>(live.size());
        for (org.aethercode.tasks.Task t : live) {
            out.add(taskToMap(t));
        }
        return Map.of("tasks", out, "count", out.size());
    }

    /** serialise a {@link org.aethercode.tasks.Task}
     *  to a plain Map for the wire. Same shape as the
     *  engine's private taskToMap so the Kanban board
     *  and the existing TaskList can share an
     *  adapter. */
    private static Map<String, Object> taskToMap(org.aethercode.tasks.Task t) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", t.id());
        out.put("type", t.type().name().toLowerCase());
        out.put("status", t.status().name().toLowerCase());
        out.put("description", t.description());
        out.put("parentTaskId", t.parentTaskId());
        out.put("createdAtMs", t.createdAtMs());
        out.put("endedAtMs", t.endedAtMs());
        return out;
    }

    /** create a new task. The renderer's
     *  Kanban "+" button calls this with a description
     *  and an optional type. The task is created in
     *  PENDING status; the engine's taskPush consumer
     *  (wired by {@code DaemonRunner.runHttp}) fans
     *  the create out as a {@code task_event} with
     *  action=create. Returns the new task so the
     *  caller can insert it into local state
     *  immediately (no round-trip wait for the WS
     *  push). */
    public Object createTask(Object params) {
        Map<String, Object> p = asMap(params);
        String description = stringOrThrow(p, "description");
        // type defaults to "user" (the multica-style
        // "issue" type); an explicit "agent" type is
        // used by the agent-spawn path.
        org.aethercode.tasks.TaskType type = org.aethercode.tasks.TaskType.USER;
        if (p.get("type") instanceof String s && !s.isBlank()) {
            try {
                type = org.aethercode.tasks.TaskType.valueOf(s.trim().toUpperCase());
            } catch (IllegalArgumentException e) {
                throw invalidParams("unknown task type: " + s
                        + "; valid: " + java.util.Arrays.toString(org.aethercode.tasks.TaskType.values()));
            }
        }
        String parentTaskId = p.get("parentTaskId") instanceof String ps && !ps.isBlank() ? ps : null;
        org.aethercode.tasks.Task t =
                org.aethercode.tasks.TaskRegistry.instance().create(type, description, parentTaskId);
        return Map.of("ok", true, "task", taskToMap(t));
    }

    /** transition a task to a new status.
     *  The renderer's Kanban drag-drop calls this
     *  with a {@code status} param. Idempotent for
     *  terminal states (the TaskRegistry already
     *  drops no-op transitions on completed/failed/
     *  killed tasks). Returns the updated task. */
    public Object updateTaskStatus(Object params) {
        Map<String, Object> p = asMap(params);
        String id = stringOrThrow(p, "id");
        String statusStr = stringOrThrow(p, "status");
        org.aethercode.tasks.TaskStatus next;
        try {
            next = org.aethercode.tasks.TaskStatus.valueOf(statusStr.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw invalidParams("unknown task status: " + statusStr
                    + "; valid: " + java.util.Arrays.toString(org.aethercode.tasks.TaskStatus.values()));
        }
        try {
            org.aethercode.tasks.Task t =
                    org.aethercode.tasks.TaskRegistry.instance().updateStatus(id, next);
            return Map.of("ok", true, "task", taskToMap(t));
        } catch (IllegalArgumentException e) {
            throw new JsonRpcProtocolException(
                    "updateTaskStatus failed: " + e.getMessage(),
                    JsonRpcError.of(JsonRpcError.ENGINE_ERROR, e.getMessage()));
        }
    }

    /** Walk back from {@code startIdx} for a tool_use block whose id
     *  matches {@code toolUseId}. Stops at the assistant turn boundary
     *  so the lookup is O(tools in current turn). */
    private static String lookupToolName(
            java.util.List<org.aethercode.core.message.Message> transcript,
            int startIdx, String toolUseId) {
        for (int j = startIdx - 1; j >= 0; j--) {
            var m = transcript.get(j);
            if (m.role() == org.aethercode.core.message.Role.ASSISTANT) {
                for (var b : m.content()) {
                    if (b instanceof org.aethercode.core.message.ContentBlock.ToolUseBlock tu
                            && toolUseId.equals(tu.id())) {
                        return tu.name();
                    }
                }
                // If we found an assistant message without a matching
                // tool_use, this is the boundary of the current turn.
                // Stop looking —older assistant messages belong to
                // previous turns.
                if (!m.content().isEmpty()
                        && m.content().get(0) instanceof org.aethercode.core.message.ContentBlock.TextBlock) {
                    return "(unknown)";
                }
            }
        }
        return "(unknown)";
    }

    // ------------------------------------------------------------------
    // project list + cwd switch
    // ------------------------------------------------------------------

    public Object listProjects(Object params) {
        // Recent cwds from the AetherCode home directory (.aethercode/projects.json).
        // For now, just return the current project so the TUI has
        // something to display. R83: use the cwd's last path
        // segment as the project name (e.g. "fathom-dfa"), not
        // the placeholder "current" the desktop used to show.
        Map<String, Object> current = new LinkedHashMap<>();
        String cwd = java.lang.System.getProperty("user.dir");
        current.put("cwd", cwd);
        current.put("name", projectNameFor(cwd));
        current.put("active", true);
        return Map.of("projects", List.of(current), "current", cwd);
    }

    /** extract a friendly project name from a cwd. Strips
     *  trailing separators, returns the last path segment, and
     *  falls back to the full cwd if no separator is present. */
    private static String projectNameFor(String cwd) {
        if (cwd == null || cwd.isBlank()) return "current";
        // Strip both kinds of trailing separators and normalise
        // forward-slash so we can split consistently on Windows.
        String trimmed = cwd.replace('\\', '/');
        while (trimmed.endsWith("/")) trimmed = trimmed.substring(0, trimmed.length() - 1);
        int slash = trimmed.lastIndexOf('/');
        String last = slash >= 0 ? trimmed.substring(slash + 1) : trimmed;
        return last.isBlank() ? cwd : last;
    }

    @SuppressWarnings("unchecked")
    public Object switchProject(Object params) {
        Map<String, Object> p = asMap(params);
        String cwd = stringOrThrow(p, "cwd");
        // the cwd is now bound to the SESSION,
        // not the daemon. The renderer can switch cwd
        // any number of times without touching the
        // engine; the binding only takes effect when
        // the renderer fires a query (or via this
        // explicit switchProject). This RPC does
        // three things:
        //   1. Update the target engine's appState.cwd
        //      via AetherCodeEngine.setCwd(...).
        //   2. Persist the binding to SessionMemoryStore
        //      (session_info.cwd) so a daemon restart
        //      restores it.
        //   3. Invalidate the project memory cache for
        //      that cwd —the brief says "if a session switches cwd,
        //      the project-tier memory
        //      is recreated."
        //
        // The sessionId is optional: when omitted, the
        // active engine is updated. Multi-session
        // clients should pass sessionId explicitly.
        String sessionId = p.get("sessionId") instanceof String s && !s.isBlank() ? s : null;
        AetherCodeEngine target = resolveRpcTarget(sessionId);
        if (target == null) {
            return Map.of("ok", false, "reason",
                    "no engine for sessionId: " + (sessionId == null ? "<active>" : sessionId));
        }
        java.nio.file.Path newCwd = java.nio.file.Paths.get(cwd).toAbsolutePath().normalize();
        java.nio.file.Path oldCwd = target.setCwd(newCwd);
        // Persist to SQLite. We always write the
        // default session row so a fresh daemon
        // restores the cwd on next boot.
        if (memoryStore != null) {
            memoryStore.sessionStore().upsertSession(
                    target.appState().sessionId(),
                    newCwd.toString(),
                    null /* firstPrompt is captured on createSession */);
            // Invalidate the cached project store for
            // the OLD cwd (the new one will lazy-load
            // on the next read). The brief calls this
            // "project-tier memory is recreated."
            if (oldCwd != null) {
                memoryStore.invalidateProject(oldCwd.toString());
            }
        }
        notifier.accept(new JsonRpcNotification(
                org.aethercode.protocol.jsonrpc.JsonRpcMessage.VERSION,
                "cwd_changed",
                Map.of("sessionId", target.appState().sessionId(),
                        "oldCwd", String.valueOf(oldCwd),
                        "newCwd", newCwd.toString(),
                        "atMs", System.currentTimeMillis())));
        return Map.of(
                "ok", true,
                "sessionId", target.appState().sessionId(),
                "oldCwd", String.valueOf(oldCwd),
                "newCwd", newCwd.toString());
    }

    // ------------------------------------------------------------------
    // Methods
    // ------------------------------------------------------------------

    public Object ping(Object params) {
        // this RPC is now read-write: it both returns
        // the engine's view of itself AND records that a
        // client successfully reached us (used by
        // engineHealth to detect a frozen TUI). The legacy
        // shape is preserved verbatim so existing callers
        // that only read the version / uptime / model / id
        // continue to work.
        engine.recordPing();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("version",   org.aethercode.sdk.AetherCodeEngine.class.getPackage().getImplementationVersion());
        r.put("uptimeMs",  System.currentTimeMillis() - startMs);
        r.put("model",     engine.appState().mainLoopModel());
        r.put("sessionId", engine.appState().sessionId());
        return r;
    }

    /**
     * richer health snapshot than {@link #ping}. Pings
     * are for "is the daemon alive"; engineHealth is for "is
     * the engine stuck, has it errored recently, is a
     * permission ask waiting, how busy is it". The TUI
     * subscribes to this on a 5s timer (or after every
     * reconnect) to render a status-bar badge.
     *
     * <p>No params. Read-only. Always returns
     * {@code {ok: true, ...}} so the caller can detect a
     * crash via the {@code healthy} boolean rather than
     * the JSON-RPC error code.
     */
    public Object engineHealth(Object params) {
        engine.recordPing();
        org.aethercode.sdk.SessionStats stats = engine.sessionStats();
        long now = System.currentTimeMillis();
        long lastActivity = stats.lastActivityAtMs();
        long idleForMs = lastActivity == 0 ? -1 : (now - lastActivity);
        long lastPingForMs = engine.lastPingAtMs() == 0 ? -1 : (now - engine.lastPingAtMs());
        long lastErrorForMs = stats.lastErrorAtMs() == 0 ? -1 : (now - stats.lastErrorAtMs());
        // a daemon that has been silent (no pings, no
        // activity) for > 5 minutes is "stale" — the TUI can
        // surface a "reconnect?" hint without us having to
        // throw exceptions. The threshold is conservative; the
        // user is typically chatting for <2 minutes between
        // turns, and a 5-minute idle is unusual but not
        // necessarily broken.
        boolean healthy = idleForMs < 0 || idleForMs < 5 * 60_000L;
        // R715: report the ACTIVE engine's permMode / sessionId
        // / model, not the legacy default `engine` field's.
        // Pre-R715 the StatusBar always showed the constructor
        // engine's permMode — which stayed at BYPASS_PERMISSIONS
        // even after the user flipped the dropdown to
        // ASK_BEFORE_TOOL on a multi-session daemon. The user
        // saw the dropdown change momentarily then snap back on
        // the next 15s `refreshEngineState` tick (which called
        // `getState` and correctly read the active engine, but
        // the StatusBar continued to render the stale
        // engineHealth snapshot). The fix: route permMode /
        // sessionId / model through `currentEngine()` so the
        // four "what session is the user looking at" RPCs
        // (engineHealth, getState, getPermissionModeSuggestion,
        // setPermissionMode) all agree on the answer.
        //
        // Stats + ping still consult the constructor `engine`
        // field — that signal is the "daemon is alive" liveness
        // probe, which is process-scoped, not session-scoped.
        AetherCodeEngine active = currentEngine();
        AetherCodeEngine reported = active != null ? active : engine;
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ok", true);
        r.put("healthy", healthy);
        r.put("version", org.aethercode.sdk.AetherCodeEngine.class.getPackage().getImplementationVersion());
        r.put("uptimeMs", now - startMs);
        r.put("model", reported.appState().mainLoopModel());
        r.put("sessionId", reported.appState().sessionId());
        r.put("permissionMode", reported.appState().permissionMode().name());
        // R401: the profile override (null = "auto", i.e. the intent
        // classifier decides) and the valid profile names. The renderer
        // must not hard-code the names — the registry is the truth.
        r.put("profileOverride", reported.appState().profileOverride());
        r.put("profiles", org.aethercode.core.profile.ProfileRegistry.describeAll());
        // explicit `currentSessionId` so the renderer can
        // distinguish "which session are we reporting on"
        // (active) from the constructor engine's sessionId
        // (legacy). The two are usually identical for
        // single-session daemons and diverge for multi-session.
        r.put("currentSessionId", active != null ? active.appState().sessionId() : null);
        r.put("state", stats.state());
        r.put("lastError", stats.lastError());
        r.put("lastErrorAtMs", stats.lastErrorAtMs());
        r.put("lastErrorForMs", lastErrorForMs);
        r.put("lastActivityAtMs", lastActivity);
        r.put("idleForMs", idleForMs);
        r.put("lastPingAtMs", engine.lastPingAtMs());
        r.put("lastPingForMs", lastPingForMs);
        r.put("queries", stats.queries());
        r.put("totalToolCalls", stats.totalToolCalls());
        r.put("pendingPermissionCount", pendingPermissionCount());
        return r;
    }

    /**
     * R388n: the branch of the repository the engine's session is
     * working in, or {@code null} when there is none.
     *
     * <p>Never throws — a branch is a decoration, and a decoration must
     * not break the state read.
     */
    private static String currentBranchOf(AetherCodeEngine target) {
        try {
            java.nio.file.Path cwd = target.appState().cwd();
            if (cwd == null) return null;
            String branch = org.aethercode.core.context.GitBranchReader.branchFor(cwd);
            return (branch == null || branch.isBlank()) ? null : branch;
        } catch (Exception e) {
            LOG.debug("R388n: current branch lookup failed: {}", e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Object getState(Object params) {
        // resolve the target engine via
        // sessionId (falls back to currentEngine()).
        Map<String, Object> p = asMap(params);
        String sid = p.get("sessionId") instanceof String s && !s.isBlank() ? s : null;
        AetherCodeEngine target = resolveRpcTarget(sid);
        if (target == null) {
            return Map.of("ok", false, "error", "no such sessionId: " + sid);
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("sessionId",       target.appState().sessionId());
        // R749 (2026-10-21): the AUTHORITATIVE run state. The
        // desktop used to infer "is a run in flight" purely from
        // whether it had received a chunk recently, which is a
        // guess — and a guess the UI can get permanently wrong. The
        // reported symptom was a desktop stuck showing "Running"
        // for 7 minutes with 0 engine threads alive and the daemon
        // having processed zero queries since it booted: the run had
        // died with the previous daemon process, but the renderer
        // never learned about it because nothing ever reconciled.
        //
        // `inFlight` is the single source of truth — `query()`
        // registers the run before any event flows, and the
        // `finally` block removes it on EVERY exit path (success,
        // hard-stop, cancel, throw). So "is this runId present"
        // answers "is this run actually executing" with no
        // heuristics involved.
        //
        // The UI must treat this as ground truth on every reconnect
        // and after any suspected desync, rather than inferring from
        // silence.
        java.util.List<String> liveRunIds = List.copyOf(inFlight.keySet());
        r.put("isRunning",        !liveRunIds.isEmpty());
        r.put("liveRunIds",       liveRunIds);
        r.put("model",           target.appState().mainLoopModel());
        r.put("permissionMode",  target.appState().permissionMode().name());
        // R388n: the CURRENT branch — the repository the session is
        // working in.
        //
        // The session picker's `Ctrl+B` filter ("only sessions on my
        // current branch") needs a branch to compare the rows against.
        // The rows carry their OWN branches (listSessions sends
        // `gitBranch` per row), but the picker's reference point — the
        // branch of the cwd the user is standing in — has to come from
        // the daemon, because only the daemon knows the session's cwd.
        //
        // Null when the cwd is not a repository (or HEAD is detached) —
        // an ABSENT branch, not an empty-string one, so the client can
        // tell "no repo" from "empty branch".
        r.put("gitBranch", currentBranchOf(target));
        r.put("toolCount",       target.appState().toolPool().size());
        r.put("tools",           target.appState().toolPool().stream().map(t -> t.name()).toList());
        r.put("transcriptSize",  target.appState().transcript().size());
        r.put("contextWindow",   target.appState().contextWindow());
        r.put("maxTurns",        target.queryEngine().maxTurnsPerQuery());
        // ★ R417: THE TURN'S TIME BUDGET ★ published next to the turn
        // COUNT, because they are the same promise on two axes — and a
        // client that can read one and not the other will show the user
        // half the policy. (The desktop's EngineState interface declared
        // neither: the value was on the wire and unreachable from
        // TypeScript.)
        r.put("maxTurnSeconds",  (int) (target.queryEngine().maxTurnMillis() / 1000L));
        r.put("loopWindow",      target.queryEngine().loopDetectWindow());
        r.put("loopThreshold",   target.queryEngine().loopDetectThreshold());
        // surface the per-session skip-confirmation counter
        // so the TUI / Desktop status bar can show "skip: 3"
        // without subscribing to the live notification stream.
        r.put("skipConfirmationRemaining",
                target.skipConfirmationRegistry().remaining(target.appState().sessionId()));
        // surface the last skip-low snapshot. Null when
        // the counter has not crossed the waterline yet on
        // this engine. Lets a reconnecting client render
        // "skip running low" even if it missed the live
        // notification.
        target.lastSkipLow().ifPresentOrElse(snap -> r.put("skipLow", Map.of(
                "sessionId", snap.sessionId(),
                "remaining", snap.remaining(),
                "atMs",      snap.atMs()
        )), () -> r.put("skipLow", null));
        // include the cached permission-mode
        // suggestion. Null when the suggester failed.
        org.aethercode.config.PermissionModeSuggester.Suggestion s =
                target.permissionModeSuggestion();
        if (s == null) {
            r.put("permissionModeSuggestion", null);
        } else {
            r.put("permissionModeSuggestion", Map.of(
                    "mode",    s.mode().name(),
                    "reasons", s.reasons()
            ));
        }
        // include adoption stats. consumed / armed /
        // prompts. The UI uses this to show "4/7 prompts used
        // skip" without subscribing to the live stream.
        AetherCodeEngine.SkipStats ss = target.skipStats();
        r.put("skipStats", Map.of(
                "consumed", ss.consumed(),
                "armed",    ss.armed(),
                "prompts",  ss.prompts(),
                "adoption", ss.adoption(),
                // per-tool breakdown. Tools that were
                // never auto-allowed are not in the map.
                "byTool",   target.skipStatsByTool()
        ));
        // R412: THE VERDICT FOR THIS SESSION, ON THE POLLED STATE.
        //
        // ★ WHY IT HAS TO BE HERE AND NOT ONLY ON THE EVENT ★ the
        // verdict used to travel ONLY on the run_start event, so the
        // renderer could show it only WHILE a run was streaming. After a
        // reload, a reconnect or a session switch there was nothing to
        // show — and that is exactly when the user wants to know "what
        // did the agent think this turn was about, and why".
        //
        // ★ THE KEY NAMES ARE THE EVENT'S ★ intent / intentLabel /
        // profile / profileLabel are the names the run_start event
        // already uses, so a client reads the verdict from either
        // source with one parser and the two cannot drift.
        org.aethercode.core.intent.IntentClassifier.Intent verdict =
                target.appState().activeIntent();
        org.aethercode.core.profile.Profile resolved = target.appState().activeProfile();
        // ★ THE VERDICT IS A UNIT ★ the intent and the profile describe
        // the SAME turn, so they are reported together or not at all.
        //
        // The profile alone can outlive the turn it belongs to: it is
        // deliberately NOT cleared on a session switch (it is the live
        // restriction a running parent turn needs — see
        // AetherCodeEngine.loadSession), and one engine serves many
        // sessions. So a session that has not run yet would otherwise
        // report ANOTHER session's posture as its own — half a verdict,
        // and the half the user would read as "this session runs under
        // this posture".
        //
        // No intent => no verdict => both null. The next turn in this
        // session sets both again.
        boolean hasVerdict = verdict != null;
        r.put("intent",       hasVerdict ? verdict.token() : null);
        r.put("intentLabel",  hasVerdict ? verdict.label() : null);
        r.put("intentReason", hasVerdict ? verdict.reason() : null);
        // ★ R491: THE VERDICT-LEVEL ANSWER ★ "did EITHER axis recognise
        // something?" — the label alone cannot answer it (the label is
        // the DOMAIN axis's kind, and the domain axis may say UNCERTAIN
        // while the capability axis matched).  ⇒ ⇒ the bit travels on
        // the wire so a client does not have to parse the reason to
        // learn it.
        r.put("intentRecognized", hasVerdict ? verdict.isRecognized() : null);
        r.put("profile",      hasVerdict && resolved != null ? resolved.name() : null);
        r.put("profileLabel", hasVerdict && resolved != null ? resolved.label() : null);
        // the user's override for this session (null = "auto"). The
        // renderer must show the DAEMON's truth here: a lock icon that
        // only this client instance knows about is a lock icon that
        // lies after a reload.
        r.put("profileOverride", target.appState().profileOverride());
        // the vocabulary for the picker. The registry is the truth; the
        // renderer must not keep its own copy of the names.
        r.put("profiles", org.aethercode.core.profile.ProfileRegistry.describeAll());
        return r;
    }

    /**
     * dedicated RPC for the skip-confirmation adoption
     * stats. Returns the same shape as {@code getState().skipStats}
     * but as a top-level call so the UI can refresh it on a
     * tighter interval (e.g. once per turn) without paying for
     * the full state snapshot.
     *
     * <p>R107: also includes {@code byTool} —a map of
     * tool-name to consume count, sorted by count desc. Empty
     * tools (never auto-allowed) are not in the map.
     */
    public Object getSkipStats(Object params) {
        Map<String, Object> p = asMap(params);
        String sid = p.get("sessionId") instanceof String s && !s.isBlank() ? s : null;
        AetherCodeEngine target = resolveRpcTarget(sid);
        if (target == null) {
            return Map.of("ok", false, "error", "no such sessionId: " + sid);
        }
        AetherCodeEngine.SkipStats ss = target.skipStats();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("sessionId", target.appState().sessionId());
        r.put("consumed",  ss.consumed());
        r.put("armed",     ss.armed());
        r.put("prompts",   ss.prompts());
        r.put("adoption",  ss.adoption());
        r.put("byTool",    target.skipStatsByTool());
        // surface the current waterline + last skip-low
        // snapshot so the UI can decide whether to render
        // "skip running low" even after a reconnect.
        r.put("lowWaterline", target.skipLowWaterline());
        target.lastSkipLow().ifPresent(snap -> r.put("lastSkipLow", Map.of(
                "sessionId", snap.sessionId(),
                "remaining", snap.remaining(),
                "atMs",      snap.atMs()
        )));
        return r;
    }

    /** return the active system prompt as a
     *  structured payload. The shape is:
     *  <pre>
     *    {
     *      text:         String,  // the full rendered prompt
     *      totalChars:   Number,
     *      sectionCount: Number,
     *      sections: [
     *        { name, length, source, firstLine }, ...
     *      ]
     *    }
     *  </pre>
     *  The TUI /prompt command shows this so the user
     *  can verify what the model is actually seeing.
     *  The "source" label is the provenance tag the
     *  built-in identity / workflow use (legacy), and
     *  the per-section "firstLine" gives a one-line
     *  preview so the TUI can show the structure
     *  without dumping the whole prompt.
     */
    public Object getSystemPrompt(Object params) {
        org.aethercode.prompts.RenderedPrompt rp = engine.currentRenderedPrompt();
        java.util.List<Map<String, Object>> sections = new java.util.ArrayList<>();
        for (org.aethercode.prompts.RenderedPrompt.Section s : rp.sections()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name",      s.name());
            m.put("length",    s.text().length());
            m.put("source",    s.source());
            m.put("firstLine", firstLine(s.text()));
            // surface the per-layer file paths
            // for the rules section. The TUI's
            // /prompt table shows these as a
            // comma-separated column so the user can
            // answer "where is this rule coming
            // from?" without /prompt <name> drill-down.
            // The path list comes from a thread-local
            // accumulator on the RulesLoader; see
            // RulesLoader.lastLoadedFileNames() for the
            // contract. Sections other than "rules"
            // (identity / workflow / environment /
            // tooling / planMode / memory) do not
            // produce a list —the field is omitted so
            // the wire shape stays simple.
            if ("rules".equals(s.name())) {
                m.put("paths", org.aethercode.prompts.RulesLoader.lastLoadedFileNames());
            }
            sections.add(m);
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("text",         rp.text());
        r.put("totalChars",   rp.text().length());
        r.put("sectionCount", rp.sections().size());
        r.put("sections",     sections);
        return r;
    }

    /** drill-down for {@code /prompt <name>}. Returns the
     *  full text of one section (no truncation) plus its
     *  metadata, or {@code {ok: false, error: "...",
     *  available: [...]}} if no section matches. The match is
     *  case-insensitive on {@code name}. A missing or blank
     *  {@code name} returns {@code ok: false} with a clear
     *  error.
     *
     *  <p>Why a separate RPC: the TUI's {@code /prompt} (legacy)
     *  surfaces a table with each section's first line. The user
     *  asked for "click a section to see its full text" —that's
     *  what this RPC powers. We deliberately do NOT include the
     *  full text in the {@code getSystemPrompt} response because
     *  the table can stay narrow (one row per section) and a
     *  3,000+ char section would otherwise blow out the
     *  scrollback.
     *
     *  <p>Param shape: accepts a {@code {name: "..."}} map (the
     *  canonical form), a bare string (treated as the name), or
     *  null. Anything else returns {@code ok: false} with a
     *  clear error. */
    public Object getSystemPromptSection(Object params) {
        String name = null;
        if (params instanceof java.util.Map<?, ?> m) {
            Object v = m.get("name");
            if (v != null) name = v.toString();
        } else if (params instanceof String s) {
            name = s;
        }
        Map<String, Object> r = new LinkedHashMap<>();
        if (name == null || name.isBlank()) {
            r.put("ok", false);
            r.put("error", "missing required field 'name'");
            return r;
        }
        org.aethercode.prompts.RenderedPrompt rp = engine.currentRenderedPrompt();
        for (org.aethercode.prompts.RenderedPrompt.Section s : rp.sections()) {
            if (s.name() != null && s.name().equalsIgnoreCase(name)) {
                r.put("ok",     true);
                r.put("name",   s.name());
                r.put("source", s.source());
                r.put("length", s.text().length());
                r.put("text",   s.text());
                return r;
            }
        }
        // No match. Return the list of available names so the
        // TUI can show "did you mean..." without a second RPC.
        java.util.List<String> available = new java.util.ArrayList<>();
        for (org.aethercode.prompts.RenderedPrompt.Section s : rp.sections()) {
            if (s.name() != null) available.add(s.name());
        }
        r.put("ok",        false);
        r.put("error",     "section not found: " + name);
        r.put("available", available);
        return r;
    }

    /** per-phase tool-call budget snapshot.
     *  Shape: {currentPhase, buckets: [{phase, toolCalls,
     *  costUsd, maxToolCalls, maxCostUsd, remainingToolCalls,
     *  remainingCostUsd}, ...], overBudget: bool}. Returns
     *  {@code {ok: false, error: "phase tracker not configured"}}
     *  when the engine was built without a
     *  {@code PhaseTracker} (the default —opt-in). */
    public Object getPhaseBudget(Object params) {
        org.aethercode.hooks.builtin.PhaseTracker t = engine.phaseTracker();
        Map<String, Object> r = new LinkedHashMap<>();
        if (t == null) {
            r.put("ok", false);
            r.put("error", "phase tracker not configured (set AetherCodeEngine.Builder.phaseTracker)");
            return r;
        }
        org.aethercode.hooks.builtin.PhaseTracker.Snapshot s = t.snapshot();
        List<Map<String, Object>> buckets = new ArrayList<>();
        for (Map.Entry<String, org.aethercode.hooks.builtin.PhaseTracker.Bucket> e : s.buckets().entrySet()) {
            org.aethercode.hooks.builtin.PhaseTracker.Bucket b = e.getValue();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("phase",               e.getKey());
            m.put("toolCalls",           b.toolCalls);
            m.put("costUsd",             b.costUsd);
            m.put("maxToolCalls",        b.maxToolCalls);
            m.put("maxCostUsd",          b.maxCostUsd);
            m.put("remainingToolCalls",  b.remainingToolCalls());
            m.put("remainingCostUsd",    b.remainingCostUsd());
            buckets.add(m);
        }
        r.put("ok",           true);
        r.put("currentPhase", s.currentPhase());
        r.put("overBudget",   t.isOverBudget());
        r.put("buckets",      buckets);
        return r;
    }

    /** transition the tracker to a new phase.
     *  Accepts a {@code {name: "..."}} map. A missing /
     *  blank name returns {@code ok: false}. */
    public Object setPhase(Object params) {
        org.aethercode.hooks.builtin.PhaseTracker t = engine.phaseTracker();
        Map<String, Object> r = new LinkedHashMap<>();
        if (t == null) {
            r.put("ok", false);
            r.put("error", "phase tracker not configured");
            return r;
        }
        String name = null;
        if (params instanceof Map<?, ?> m) {
            Object v = m.get("name");
            if (v != null) name = v.toString();
        } else if (params instanceof String s) {
            name = s;
        }
        if (name == null || name.isBlank()) {
            r.put("ok", false);
            r.put("error", "missing required field 'name'");
            return r;
        }
        try {
            t.setPhase(name);
        } catch (IllegalArgumentException iae) {
            r.put("ok", false);
            r.put("error", iae.getMessage());
            return r;
        }
        r.put("ok", true);
        r.put("currentPhase", t.currentPhase());
        return r;
    }

    /** reconfigure a phase's cap. Accepts
     *  {@code {phase, maxToolCalls, maxCostUsd}}. Negative
     *  numbers are rejected with {@code ok: false}. A
     *  cap of 0 means "unlimited" (matches the
     *  PhaseTracker convention). */
    public Object setPhaseBudget(Object params) {
        org.aethercode.hooks.builtin.PhaseTracker t = engine.phaseTracker();
        Map<String, Object> r = new LinkedHashMap<>();
        if (t == null) {
            r.put("ok", false);
            r.put("error", "phase tracker not configured");
            return r;
        }
        if (!(params instanceof Map<?, ?> m)) {
            r.put("ok", false);
            r.put("error", "params must be an object {phase, maxToolCalls, maxCostUsd}");
            return r;
        }
        String phase = m.get("phase") == null ? null : m.get("phase").toString();
        Object mtObj = m.get("maxToolCalls");
        Object mcObj = m.get("maxCostUsd");
        if (phase == null || phase.isBlank() || mtObj == null || mcObj == null) {
            r.put("ok", false);
            r.put("error", "missing required field (phase / maxToolCalls / maxCostUsd)");
            return r;
        }
        int maxCalls;
        double maxCost;
        try {
            maxCalls = (mtObj instanceof Number) ? ((Number) mtObj).intValue() : Integer.parseInt(mtObj.toString());
            maxCost  = (mcObj instanceof Number) ? ((Number) mcObj).doubleValue() : Double.parseDouble(mcObj.toString());
        } catch (NumberFormatException nfe) {
            r.put("ok", false);
            r.put("error", "maxToolCalls / maxCostUsd must be numeric");
            return r;
        }
        try {
            t.setBudget(phase, maxCalls, maxCost);
        } catch (IllegalArgumentException iae) {
            r.put("ok", false);
            r.put("error", iae.getMessage());
            return r;
        }
        r.put("ok", true);
        r.put("phase", phase);
        r.put("maxToolCalls", maxCalls);
        r.put("maxCostUsd", maxCost);
        return r;
    }

    // -------------------------------------------------------------------
    // multi-session surface.
    //
    //  Every RPC in this block is a no-op (returns
    //  ok=false with a clear error) when the engine was
    //  built without a SessionManager —the default
    //  single-engine path stays backward-compatible.
    // -------------------------------------------------------------------

    /** list every registered session, plus the
     *  active session id. The shape is
     *  {@code {ok, activeSessionId, sessions: [{sessionId,
     *  createdAtMs, lastAccessMs, ageMs, idleMs, model,
     *  permissionMode}, ...]}}. Insertion-ordered.
     *
     *  <p>legacy: resolves the SessionManager via
     *  {@link #effectiveSessionManager()} so the
     *  manager wired by the daemon (3-arg ctor) wins
     *  over the engine's own accessor. */
    public Object listEngines(Object params) {
        org.aethercode.sdk.SessionManager m = effectiveSessionManager();
        Map<String, Object> r = new LinkedHashMap<>();
        if (m == null) {
            r.put("ok", false);
            r.put("error", "session manager not configured (set AetherCodeEngine.Builder.sessionManager or pass SessionManager to AetherCodeMethods constructor)");
            return r;
        }
        r.put("ok", true);
        r.put("activeSessionId", m.activeSessionId());
        r.put("count", m.size());
        r.put("sessions", m.wireSnapshot());
        return r;
    }

    /** create a new session. Accepts
     *  {@code {sessionId: "..."}} (a string fallback is
     *  tolerated). Returns
     *  {@code {ok, sessionId, created: bool, alreadyExists: bool, active: bool}}.
     *
     *  <p>legacy: routes through
     *  {@link #effectiveSessionManager()}. */
    public Object createEngine(Object params) {
        org.aethercode.sdk.SessionManager m = effectiveSessionManager();
        Map<String, Object> r = new LinkedHashMap<>();
        if (m == null) {
            r.put("ok", false);
            r.put("error", "session manager not configured");
            return r;
        }
        // parse sessionId + the per-session spec (cwd /
        // worktree / model). R361: the desktop now creates
        // a fresh engine bound to a chosen cwd in one
        // RPC round-trip (no daemon swap). The legacy
        // single-arg form (`createEngine("uuid")`) is
        // kept for back-compat with older CLI tests.
        String id = null;
        String cwd = null;
        String worktree = null;
        String model = null;
        if (params instanceof Map<?, ?> mp) {
            Object v = mp.get("sessionId");
            if (v != null) id = v.toString();
            if (mp.get("cwd") instanceof String s && !s.isBlank()) cwd = s;
            if (mp.get("worktree") instanceof String s && !s.isBlank()) worktree = s;
            if (mp.get("model") instanceof String s && !s.isBlank()) model = s;
        } else if (params instanceof String s) {
            id = s;
        }
        if (id == null || id.isBlank()) {
            r.put("ok", false);
            r.put("error", "missing required field 'sessionId'");
            return r;
        }
        if (cwd != null && worktree != null) {
            r.put("ok", false);
            r.put("error", "cwd and worktree are mutually exclusive");
            return r;
        }
        org.aethercode.sdk.SessionManager.EngineHandle existing = m.get(id);
        if (existing != null) {
            r.put("ok", true);
            r.put("sessionId", id);
            r.put("created", false);
            r.put("alreadyExists", true);
            r.put("active", id.equals(m.activeSessionId()));
            return r;
        }
        try {
            org.aethercode.sdk.SessionManager.EngineHandle h;
            if (cwd != null || worktree != null || model != null) {
                // R361: route through SessionSpec so the
                // factory can build the new engine rooted
                // at the per-session cwd. pre-R361 the
                // desktop had to do `setCwd → swap_daemon
                // → createSession` to achieve the same
                // shape; this single RPC replaces all of
                // it.
                //
                // ★ R419j: THE WORKTREE IS A NAME, AND IT WAS
                // DROPPED ★ the desktop sends
                // `createEngine({worktree: "<name>"})` with the
                // name it got from `listWorktrees`. That name
                // reached the SessionSpec and was then silently
                // discarded by `Main.buildEngineForSession` (an
                // EMPTY branch whose own comment called the
                // integration "out of scope") — so the session
                // ran in the DAEMON's cwd while the desktop's
                // panel promised "next new session binds to …".
                // The name is resolved HERE, where the
                // WorktreeManager lives, and handed on as a cwd.
                String resolvedCwd = cwd;
                if (worktree != null) {
                    resolvedCwd = resolveWorktreeCwd(worktree);
                }
                org.aethercode.sdk.SessionSpec spec =
                    new org.aethercode.sdk.SessionSpec(id, resolvedCwd, null, model);
                h = m.create(spec);
            } else {
                h = m.create(id);
            }
            r.put("ok", true);
            r.put("sessionId", id);
            r.put("created", h != null);
            r.put("alreadyExists", false);
            r.put("active", id.equals(m.activeSessionId()));
            return r;
        } catch (RuntimeException re) {
            r.put("ok", false);
            r.put("error", re.getMessage());
            return r;
        }
    }

    /** remove a session. Accepts
     *  {@code {sessionId: "..."}}. The default session
     *  is protected —the manager returns false. The
     *  active session is re-set to the default if it
     *  was the deleted one.
     *
     *  <p>legacy: routes through
     *  {@link #effectiveSessionManager()}. */
    public Object deleteEngine(Object params) {
        org.aethercode.sdk.SessionManager m = effectiveSessionManager();
        Map<String, Object> r = new LinkedHashMap<>();
        if (m == null) {
            r.put("ok", false);
            r.put("error", "session manager not configured");
            return r;
        }
        String id = null;
        if (params instanceof Map<?, ?> mp) {
            Object v = mp.get("sessionId");
            if (v != null) id = v.toString();
        } else if (params instanceof String s) {
            id = s;
        }
        if (id == null || id.isBlank()) {
            r.put("ok", false);
            r.put("error", "missing required field 'sessionId'");
            return r;
        }
        boolean removed = m.delete(id);
        r.put("ok", true);
        r.put("sessionId", id);
        r.put("removed", removed);
        r.put("activeSessionId", m.activeSessionId());
        return r;
    }

    /** set the active session. The session must
     *  already exist (callers typically use
     *  {@code createSession} first). Accepts
     *  {@code {sessionId: "..."}}.
     *
     *  <p>legacy: routes through
     *  {@link #effectiveSessionManager()}. */
    public Object setActiveEngine(Object params) {
        org.aethercode.sdk.SessionManager m = effectiveSessionManager();
        Map<String, Object> r = new LinkedHashMap<>();
        if (m == null) {
            r.put("ok", false);
            r.put("error", "session manager not configured");
            return r;
        }
        String id = null;
        if (params instanceof Map<?, ?> mp) {
            Object v = mp.get("sessionId");
            if (v != null) id = v.toString();
        } else if (params instanceof String s) {
            id = s;
        }
        if (id == null || id.isBlank()) {
            r.put("ok", false);
            r.put("error", "missing required field 'sessionId'");
            return r;
        }
        try {
            m.setActive(id);
        } catch (IllegalArgumentException iae) {
            r.put("ok", false);
            r.put("error", iae.getMessage());
            return r;
        }
        r.put("ok", true);
        r.put("activeSessionId", m.activeSessionId());
        return r;
    }

    /** read the active session id.
     *
     *  <p>legacy: routes through
     *  {@link #effectiveSessionManager()}. */
    public Object getActiveEngine(Object params) {
        org.aethercode.sdk.SessionManager m = effectiveSessionManager();
        Map<String, Object> r = new LinkedHashMap<>();
        if (m == null) {
            r.put("ok", false);
            r.put("error", "session manager not configured");
            return r;
        }
        r.put("ok", true);
        r.put("activeSessionId", m.activeSessionId());
        return r;
    }

    /** extract the first non-blank line of
     *  {@code text} as a short preview. Capped at 80
     *  characters so a long line does not blow up the
     *  payload. */
    private static String firstLine(String text) {
        if (text == null) return "";
        for (String line : text.split("\n", 3)) {
            String t = line.strip();
            if (!t.isEmpty()) {
                return t.length() > 80 ? t.substring(0, 80) + "..." : t;
            }
        }
        return "";
    }

    /** return the engine's metrics snapshot. The shape is
     *  a flat object of long counters + a costUsd double. */
    public Object getMetrics(Object params) {
        return engine.metrics().snapshot();
    }

    /** list the model ids known to the engine's
     *  CostTracker. Shape: {@code {models: ["claude-...", ...]}}.
     *  Each entry also carries the (input, output) USD price per
     *  1k tokens for the settings panel. The first entry is the
     *  engine's current default. */
    public Object listModels(Object params) {
        java.util.List<String> models = engine.costTracker().knownModels();
        java.util.List<Map<String, Object>> entries = new java.util.ArrayList<>();
        for (String m : models) {
            double[] p = engine.costTracker().priceFor(m);
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("id",          m);
            e.put("inputPer1k",  p == null ? 0.0 : p[0]);
            e.put("outputPer1k", p == null ? 0.0 : p[1]);
            e.put("default",     m.equals(engine.appState().mainLoopModel()));
            entries.add(e);
        }
        return Map.of("models", entries, "default", engine.appState().mainLoopModel());
    }

    /** return the engine's recent trace spans. The params
     *  object is optional; if absent or {@code limit} is missing
     *  we default to 10 spans. The shape is
     *  {@code {inFlight, completed, traces: [...]}}. */
    @SuppressWarnings("unchecked")
    public Object getTraces(Object params) {
        int limit = 10;
        if (params instanceof Map) {
            Object l = ((Map<String, Object>) params).get("limit");
            if (l instanceof Number n) {
                int v = n.intValue();
                if (v > 0 && v <= 256) limit = v;
            }
        }
        return engine.traces().snapshot(limit);
    }

    /** return a single trace (one root span + all of its
     *  descendants currently retained in the deque). The params
     *  object must contain a {@code traceId} field. The shape is
     *  {@code {traceId, inFlight, completed, spans: [...]}}. */
    @SuppressWarnings("unchecked")
    public Object getTrace(Object params) {
        Map<String, Object> p = asMap(params);
        String traceId = stringOrThrow(p, "traceId");
        return engine.traces().snapshotForTrace(traceId);
    }

    public Object listTools(Object params) {
        // per-RPC sessionId routing. When
        // sessionId is provided, list the tool pool
        // of the engine registered for that id.
        Map<String, Object> p = asMap(params);
        String sid = p.get("sessionId") instanceof String s && !s.isBlank() ? s : null;
        AetherCodeEngine target = resolveRpcTarget(sid);
        if (target == null) {
            return Map.of("ok", false, "error", "no such sessionId: " + sid);
        }
        List<Map<String, Object>> tools = new ArrayList<>();
        for (var t : target.appState().toolPool()) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("name",        t.name());
            entry.put("description", t.description() != null ? t.description() : "");
            tools.add(entry);
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("sessionId", target.appState().sessionId());
        r.put("tools", tools);
        return r;
    }

    /**
     * list each tool together with its current default
     * permission action. The action is computed by:
     * <ol>
     *   <li>If {@code tool.isReadOnly(emptyInput) == true}, the tool is
     *       unconditionally {@code ALLOW} (defence in depth —read-only
     *       tools bypass the matrix).</li>
     *   <li>Otherwise we feed a typical sample input through
     *       {@link org.aethercode.config.OpKindDetector} to get a
     *       representative {@link org.aethercode.config.OpKind}, then
     *       look it up in the matrix.</li>
     * </ol>
     * The {@code isSafe} flag is true exactly when the default action
     * is ALLOW. UIs use it to show a "safe" badge in the tool list.
     *
     * <p>This is best-effort: the matrix may have ASK rules for the
     * default op-kind and the live {@code ProjectPermissionPolicy} may
     * still prompt on a real call. The flag is a hint, not a contract.
     */
    public Object listToolActions(Object params) {
        Map<String, Object> p = asMap(params);
        String sid = p.get("sessionId") instanceof String s && !s.isBlank() ? s : null;
        AetherCodeEngine target = resolveRpcTarget(sid);
        if (target == null) {
            return Map.of("ok", false, "error", "no such sessionId: " + sid);
        }
        org.aethercode.config.PermissionMatrix matrix = null;
        if (target.policy() instanceof org.aethercode.permission.MatrixPermissionPolicy mpp) {
            matrix = mpp.matrix();
        }
        java.nio.file.Path cwd = target.appState().cwd();
        List<Map<String, Object>> tools = new ArrayList<>();
        for (var t : target.appState().toolPool()) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("name",        t.name());
            entry.put("description", t.description() != null ? t.description() : "");

            // 1. Read-only tools are unconditionally safe.
            boolean toolIsReadOnly = t.isReadOnly(Map.of());
            // 2. Compute the default op-kind from a sample input.
            Map<String, Object> sample = sampleInputFor(t.name());
            org.aethercode.config.OpKind opKind =
                    org.aethercode.config.OpKindDetector.detect(t.name(), sample, cwd);
            String samplePath = sample.containsKey("file_path")
                    ? String.valueOf(sample.get("file_path"))
                    : (sample.containsKey("command")
                            ? String.valueOf(sample.get("command"))
                            : null);
            entry.put("defaultOpKind", opKind.name());
            entry.put("samplePath",    samplePath);
            entry.put("isReadOnly",    toolIsReadOnly);

            // 3. Look up the action. Read-only tools get ALLOW
            //    without consulting the matrix.
            String action;
            if (toolIsReadOnly) {
                action = "ALLOW";
            } else if (matrix != null) {
                action = matrix.lookup(t.name(), samplePath, opKind).name();
            } else {
                action = "ASK";
            }
            entry.put("defaultAction", action);
            entry.put("isSafe",        "ALLOW".equals(action));
            tools.add(entry);
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("sessionId", target.appState().sessionId());
        r.put("tools",     tools);
        return r;
    }

    /**
     * produce a representative sample input for a tool so
     * {@link org.aethercode.config.OpKindDetector} can pick the
     * "default" op-kind for {@code listToolActions}. The samples
     * are deliberately conservative: they exercise the most common
     * case the user would hit, not the worst case.
     */
    private static Map<String, Object> sampleInputFor(String toolName) {
        if (toolName == null) return Map.of();
        return switch (toolName.toLowerCase(java.util.Locale.ROOT)) {
            case "file_read"   -> Map.of("file_path", "src/main/java/Foo.java");
            case "file_write"  -> Map.of("file_path", "src/main/java/Foo.java");
            case "file_edit"   -> Map.of("file_path", "src/main/java/Foo.java",
                                        "old_string", "a", "new_string", "b");
            case "notebook_edit" -> Map.of("file_path", "notebook.ipynb",
                                            "old_string", "a", "new_string", "b");
            case "bash", "shell" -> Map.of("command", "mvn -B test");
            case "glob"        -> Map.of("pattern", "**/*.java");
            case "grep"        -> Map.of("pattern", "TODO");
            case "web_fetch"   -> Map.of("url", "https://example.com");
            case "web_search"  -> Map.of("query", "junit testing");
            case "ask_user_question" -> Map.of("question", "Which approach?");
            case "todo_write"  -> Map.of("todos", java.util.List.of());
            case "sub_todo_write" -> Map.of("todos", java.util.List.of());
            default            -> Map.of();
        };
    }

    @SuppressWarnings("unchecked")
    public Object setModel(Object params) {
        Map<String, Object> p = asMap(params);
        String model = stringOrThrow(p, "model");
        // per-RPC sessionId routing.
        String sid = p.get("sessionId") instanceof String s && !s.isBlank() ? s : null;
        AetherCodeEngine target = resolveRpcTarget(sid);
        if (target == null) {
            return Map.of("ok", false, "error", "no such sessionId: " + sid);
        }
        // AppState.mainLoopModel(String) updates the model id; the
        // engine rebuilds the chat client on the next query.
        target.appState().mainLoopModel(model);
        return Map.of("sessionId", target.appState().sessionId(), "model", model);
    }

    @SuppressWarnings("unchecked")
    public Object setPermissionMode(Object params) {
        Map<String, Object> p = asMap(params);
        String modeStr = stringOrThrow(p, "mode");
        PermissionMode mode;
        try {
            mode = PermissionMode.valueOf(modeStr);
        } catch (IllegalArgumentException e) {
            throw invalidParams(
                    "unknown permission mode: " + modeStr +
                    "; valid: " + java.util.Arrays.toString(PermissionMode.values()));
        }
        // per-RPC sessionId routing.
        String sid = p.get("sessionId") instanceof String s && !s.isBlank() ? s : null;
        AetherCodeEngine target = resolveRpcTarget(sid);
        if (target == null) {
            return Map.of("ok", false, "error", "no such sessionId: " + sid);
        }
        // the live policy also has to know about the new mode.
        // The previous code only updated AppState, so the constructed
        // ProjectPermissionPolicy kept the original mode and every
        // tool call continued to behave per the original mode (e.g.
        // DEFAULT ask-permission) even though the user had switched
        // to ACCEPT_TASK or BYPASS_PERMISSIONS in the TUI.
        target.appState().permissionMode(mode);
        target.setPermissionMode(mode);
        return Map.of("sessionId", target.appState().sessionId(), "mode", mode.name());
    }

    /**
     * R401: set the PROFILE OVERRIDE for a session.
     *
     * <p>The params are {@code {sessionId?, profile}}. {@code profile}
     * is a profile name ({@code builder} / {@code debugger} /
     * {@code researcher} / {@code analyst} / {@code reviewer} /
     * {@code operator} / {@code navigator}), or {@code "auto"} (or a
     * blank value) to hand the decision back to the intent
     * classifier.
     *
     * <p>The override PERSISTS until the user switches it back to
     * "auto" — the same contract as {@code setPermissionMode}. It is
     * per-session, so two sessions can be in different postures.
     *
     * <p>The response shape is
     * {@code {ok, sessionId, profile, profiles}} where {@code profile}
     * is null for "auto" and {@code profiles} lists the valid names so
     * a renderer never has to hard-code them.
     *
     * <p>An unknown profile name is REJECTED (not silently ignored):
     * a typo that fell back to "auto" would look like the override
     * simply did not take, and the user would be left with a
     * mis-classified turn and no way to tell why.
     */
    public Object setProfile(Object params) {
        Map<String, Object> p = asMap(params);
        String sid = p.get("sessionId") instanceof String s && !s.isBlank() ? s : null;
        AetherCodeEngine target = resolveRpcTarget(sid);
        if (target == null) {
            return Map.of("ok", false, "error", "no such sessionId: " + sid);
        }
        String raw = p.get("profile") instanceof String s ? s.trim() : null;
        // "auto" / "" / null all mean "let the classifier decide".
        String profile = (raw == null || raw.isEmpty()
                || raw.equalsIgnoreCase("auto")) ? null : raw;
        if (profile != null
                && org.aethercode.core.profile.ProfileRegistry.lookup(profile) == null) {
            Map<String, Object> err = new LinkedHashMap<>();
            err.put("ok", false);
            err.put("error", "unknown profile: " + profile);
            err.put("profiles", org.aethercode.core.profile.ProfileRegistry.describeAll());
            return err;
        }
        target.appState().profileOverride(profile);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ok", true);
        r.put("sessionId", target.appState().sessionId());
        // null = auto. A LinkedHashMap accepts a null value (Map.of
        // would throw), and the renderer reads "null" as "auto".
        r.put("profile", profile);
        // the WIRE description of every profile (name + label +
        // description). The renderer must not keep its own copy of the
        // names — the registry is the truth.
        r.put("profiles", org.aethercode.core.profile.ProfileRegistry.describeAll());
        return r;
    }

    /**
     * return the cached permission-mode suggestion
     * for the project's root. The shape is:
     * <pre>
     *   {
     *     "sessionId":      String,
     *     "currentMode":    String,   // the user's effective mode
     *     "suggestedMode":  String,   // null when the suggester failed
     *     "reasons":        [String]  // non-empty when suggestedMode is non-null
     *   }
     * </pre>
     *
     * <p>The UI uses this to render "💡 suggested: ACCEPT_TASK"
     * next to the current mode. The user can accept via
     * {@code setPermissionMode} (which is the existing RPC).
     */
    public Object getPermissionModeSuggestion(Object params) {
        Map<String, Object> p = asMap(params);
        String sid = p.get("sessionId") instanceof String s && !s.isBlank() ? s : null;
        AetherCodeEngine target = resolveRpcTarget(sid);
        if (target == null) {
            return Map.of("ok", false, "error", "no such sessionId: " + sid);
        }
        java.util.Map<String, Object> r = new java.util.LinkedHashMap<>();
        r.put("sessionId",   target.appState().sessionId());
        r.put("currentMode", target.appState().permissionMode().name());
        org.aethercode.config.PermissionModeSuggester.Suggestion s =
                target.permissionModeSuggestion();
        if (s == null) {
            r.put("suggestedMode", null);
            r.put("reasons",       java.util.List.of());
        } else {
            r.put("suggestedMode", s.mode().name());
            r.put("reasons",       s.reasons());
        }
        return r;
    }

    /**
     * set the per-session skip-confirmation counter. The next {@code
     * rounds} tool calls that would otherwise prompt the user are
     * auto-allowed; the counter then returns to 0 and normal confirmation
     * flow resumes. {@code rounds <= 0} clears the counter.
     *
     * <p>Common usage: the model sees a user message like
     * "no confirmation needed for next 5 rounds" and calls this RPC.
     * The model can also detect the pattern automatically via
     * {@link org.aethercode.config.SkipConfirmationDetector}, but the
     * RPC is the explicit hook.
     *
     * <p>R99: also emits a {@link #NOTIFY_SKIP_CONFIRMATION} notification
     * so the TUI / Desktop status bar updates immediately without
     * waiting for the next {@code getState} poll.
     */
    public Object setSkipConfirmation(Object params) {
        Map<String, Object> p = asMap(params);
        int rounds = intOrThrow(p, "rounds");
        String sid = p.get("sessionId") instanceof String s && !s.isBlank() ? s : null;
        AetherCodeEngine target = resolveRpcTarget(sid);
        if (target == null) {
            return Map.of("ok", false, "error", "no such sessionId: " + sid);
        }
        target.skipConfirmationRegistry().set(target.appState().sessionId(), rounds);
        int remaining = target.skipConfirmationRegistry()
                .remaining(target.appState().sessionId());
        // notify the UI so the status bar updates immediately.
        notifyCustom(NOTIFY_SKIP_CONFIRMATION, Map.of(
                "sessionId", target.appState().sessionId(),
                "remaining", remaining,
                "source", "rpc"
        ));
        return Map.of("ok", true, "sessionId", target.appState().sessionId(),
                "rounds", rounds,
                "remaining", remaining);
    }

    /**
     * runtime loop-detector threshold tweak. The
     * Settings panel's "Loop Detection" section calls
     * this when the user drags a slider. the legacy
     * window / threshold pair was fixed at engine build
     * time; the only way to change them was to
     * re-spawn the JVM, which is a bad UX for "I want
     * the detector to be more lenient right now".
     *
     * <p>Validation: both fields are integers, 0 or
     * negative disables the detector (the underlying
     * {@code QueryEngine.setLoopDetector} maps any
     * negative value to -1 internally, which the
     * per-query builder reads as "skip the detector
     * entirely"). The window must be at least the
     * threshold —a window smaller than the threshold
     * would let the detector fire immediately on a
     * single fingerprint, which is rarely what the
     * user wants.
     *
     * <p>Return shape: {@code {ok, sessionId, window,
     * threshold, disabled}} so the caller can confirm
     * the new values landed and which mode the
     * detector is in.
     */
    public Object setLoopDetectorThresholds(Object params) {
        Map<String, Object> p = asMap(params);
        int window = intOrThrow(p, "window");
        int threshold = intOrThrow(p, "threshold");
        String sid = p.get("sessionId") instanceof String s && !s.isBlank() ? s : null;
        AetherCodeEngine target = resolveRpcTarget(sid);
        if (target == null) {
            return Map.of("ok", false, "error", "no such sessionId: " + sid);
        }
        // Sanity check: window must be >= threshold when
        // both are positive. A negative value on either
        // axis means "disabled" (per QueryEngine contract).
        if (window > 0 && threshold > 0 && window < threshold) {
            return Map.of("ok", false, "error",
                    "window (" + window + ") must be >= threshold (" + threshold + ")");
        }
        if (threshold <= 0 && window > 0) {
            return Map.of("ok", false, "error",
                    "threshold must be > 0 when window > 0 (set window=0 to disable)");
        }
        // Delegate. QueryEngine.setLoopDetector stores
        // both values in volatile fields; the next
        // query() call (or currentLoopDetector() if a
        // query is in flight) reads them. No re-spawn
        // needed.
        target.queryEngine().setLoopDetector(window, threshold);
        boolean disabled = window <= 0 || threshold <= 0;
        return Map.of(
                "ok", true,
                "sessionId", target.appState().sessionId(),
                "window", disabled ? -1 : window,
                "threshold", disabled ? -1 : threshold,
                "disabled", disabled
        );
    }

    /**
     * R417: set the per-turn budget — the turn COUNT and the turn TIME.
     *
     * <p>★ WHY ONE CALL FOR TWO KNOBS ★ they are two faces of one
     * promise ("this turn will not run forever"), the settings surface
     * shows them together, and a caller that has to make two round trips
     * to change one policy can end up with half of it applied. ⇒ one
     * call, one answer, both effective values echoed back.
     *
     * <p>★ THE CONTRACT ★
     * <ul>
     *   <li>both fields are OPTIONAL: an absent field leaves that knob
     *       alone (so a caller can change one without knowing the
     *       other);</li>
     *   <li>a value of 0 means UNBOUNDED — a bound the user can turn off
     *       is part of the bound being real (the same convention the
     *       engine's own setters use: only a positive value gates);</li>
     *   <li>a negative value is an error, not a silent "unbounded":
     *       "I meant to set something" and "I meant to turn it off" are
     *       different requests;</li>
     *   <li>the change lands on the NEXT model turn of a running query —
     *       the budget is read at the start of every turn, so the user
     *       does not have to wait for the current turn to finish.</li>
     * </ul>
     *
     * <p>★ WHY THIS EXISTS ★ R416's handover: the daemon published
     * {@code maxTurns} READ-ONLY and there was no way to set it — the
     * desktop launched the daemon with a fixed command line, so the one
     * knob that bounds a runaway turn was reachable from the CLI and
     * from nowhere else. ⇒ a knob the user cannot reach is a knob the
     * user never finds.
     *
     * <p>Return shape: {@code {ok, sessionId, maxTurns, maxTurnSeconds,
     * disabled}}.
     */
    public Object setTurnBudget(Object params) {
        Map<String, Object> p = asMap(params);
        String sid = p.get("sessionId") instanceof String s && !s.isBlank() ? s : null;
        AetherCodeEngine target = resolveRpcTarget(sid);
        if (target == null) {
            return Map.of("ok", false, "error", "no such sessionId: " + sid);
        }
        // ---- the turn COUNT -------------------------------------------------
        if (p.containsKey("maxTurns")) {
            int maxTurns = intOrThrow(p, "maxTurns");
            if (maxTurns < 0) {
                return Map.of("ok", false, "error",
                        "maxTurns must be >= 0 (0 means unbounded)");
            }
            // ★ THE ENGINE'S OWN CONVENTION ★ only a POSITIVE value gates
            // the turn, so "unbounded" is stored as -1 and reported as -1
            // (the same shape the loop-detector thresholds use).
            target.queryEngine().setMaxTurnsPerQuery(maxTurns > 0 ? maxTurns : -1);
        }
        // ---- the turn TIME --------------------------------------------------
        if (p.containsKey("maxTurnSeconds")) {
            int seconds = intOrThrow(p, "maxTurnSeconds");
            if (seconds < 0) {
                return Map.of("ok", false, "error",
                        "maxTurnSeconds must be >= 0 (0 means unbounded)");
            }
            target.queryEngine().setMaxTurnMillis(seconds > 0 ? seconds * 1000L : 0L);
        }
        int effectiveTurns = target.queryEngine().maxTurnsPerQuery();
        long effectiveMillis = target.queryEngine().maxTurnMillis();
        return Map.of(
                "ok", true,
                "sessionId", target.appState().sessionId(),
                "maxTurns", effectiveTurns,
                "maxTurnSeconds", (int) (effectiveMillis / 1000L),
                "disabled", effectiveMillis <= 0
        );
    }

    /**
     * toggle the daemon-side "auto-approve low
     * risk tool calls" flag. When enabled (the
     * default), {@code JsonRpcPermissionPrompter}
     * short-circuits low-risk tool calls (read-only,
     * glob, grep, search, list) —instead of emitting
     * {@code permission_request} and waiting for the
     * client's {@code permissionResponse}, the
     * prompter returns {@code Allow} immediately and
     * emits {@code NOTIFY_PERMISSION_AUTO_APPROVED}
     * so the UI can show an "auto-allowed" badge.
     *
     * <p>When disabled, low-risk calls fall through
     * to the normal prompt path (the user clicks
     * Allow/Deny per call, the same as medium / high
     * risk).
     *
     * <p>Validation: {@code enabled} is a boolean
     * (no string coercion). The toggle is one-way per
     * call —the renderer re-fires with the new value
     * rather than relying on a flip in the same RPC.
     */
    public Object setAutoApproveLowRisk(Object params) {
        Map<String, Object> p = asMap(params);
        if (!p.containsKey("enabled")) {
            throw invalidParams("missing required field: enabled");
        }
        Object raw = p.get("enabled");
        boolean enabled;
        if (raw instanceof Boolean) {
            enabled = (Boolean) raw;
        } else if (raw instanceof Number) {
            // 0 = false, anything else = true. The
            // Tauri→JS layer sometimes serialises a
            // boolean as 0/1.
            enabled = ((Number) raw).intValue() != 0;
        } else {
            throw invalidParams("enabled must be a boolean");
        }
        this.autoApproveLowRisk = enabled;
        return Map.of(
                "ok", true,
                "enabled", enabled,
                "autoApprovedCount", autoApprovedCount.get()
        );
    }

    /**
     * wire-level handler for
     * {@code setAutoApproveMediumHigh}. Same shape as
     * {@link #setAutoApproveLowRisk} (boolean / 0-1)
     * so the renderer's typed wrapper works
     * unchanged. Response carries BOTH counters so
     * a single round-trip refreshes the StatusBar
     * badge pair.
     */
    public Object setAutoApproveMediumHigh(Object params) {
        Map<String, Object> p = asMap(params);
        if (!p.containsKey("enabled")) {
            throw invalidParams("missing required field: enabled");
        }
        Object raw = p.get("enabled");
        boolean enabled;
        if (raw instanceof Boolean) {
            enabled = (Boolean) raw;
        } else if (raw instanceof Number) {
            enabled = ((Number) raw).intValue() != 0;
        } else {
            throw invalidParams("enabled must be a boolean");
        }
        this.autoApproveMediumHigh = enabled;
        return Map.of(
                "ok", true,
                "enabled", enabled,
                "autoApprovedCount", autoApprovedCount.get(),
                "autoApprovedElevatedCount", autoApprovedElevatedCount.get()
        );
    }

    /**
     * increment the auto-approved counter +
     * emit the notification. Called by
     * {@link org.aethercode.protocol.permissions.JsonRpcPermissionPrompter}
     * immediately after returning Allow. Returns
     * the new count (so the prompter doesn't need
     * its own AtomicLong read after the call).
     *
     * <p>R126: the {@code riskLevel} parameter routes
     * the increment to the right counter —"low"
     * bumps {@link #autoApprovedCount}, anything
     * else bumps {@link #autoApprovedElevatedCount}.
     * The notification payload always carries the
     * riskLevel so a StatusBar badge can colour-code
     * ("✓ auto-allow: 12" vs "⚠ auto-allow high: 3").
     */
    public long recordAutoApproved(String toolName, Map<String, Object> input, String reason, String riskLevel) {
        boolean elevated = !"low".equals(riskLevel);
        java.util.concurrent.atomic.AtomicLong counter = elevated ? autoApprovedElevatedCount : autoApprovedCount;
        long n = counter.incrementAndGet();
        if (notifier != null) {
            Map<String, Object> payload = new java.util.LinkedHashMap<>();
            payload.put("requestId", "auto-" + java.util.UUID.randomUUID());
            payload.put("tool", toolName);
            payload.put("input", input);
            payload.put("reason", reason);
            payload.put("riskLevel", riskLevel);
            payload.put("atMs", System.currentTimeMillis());
            payload.put("autoApprovedCount", autoApprovedCount.get());
            payload.put("autoApprovedElevatedCount", autoApprovedElevatedCount.get());
            notifyCustom(NOTIFY_PERMISSION_AUTO_APPROVED, payload);
        }
        return n;
    }

    /**
     * legacy 3-arg overload retained for the
     * existing test suite (which does not know about
     * risk levels). Defaults {@code riskLevel} to
     * {@code "low"} so the test counter still bumps
     * the right bucket.
     */
    public long recordAutoApproved(String toolName, Map<String, Object> input, String reason) {
        return recordAutoApproved(toolName, input, reason, "low");
    }

    private static int intOrThrow(Map<String, Object> p, String key) {
        Object v = p.get(key);
        if (v == null) throw invalidParams("missing required field: " + key);
        if (v instanceof Number) return ((Number) v).intValue();
        if (v instanceof String) {
            try { return Integer.parseInt(((String) v).trim()); }
            catch (NumberFormatException e) { throw invalidParams(key + " must be an integer"); }
        }
        throw invalidParams(key + " must be an integer");
    }

    @SuppressWarnings("unchecked")
    public Object setSystemPrompt(Object params) {
        Map<String, Object> p = asMap(params);
        String prompt = stringOrThrow(p, "prompt");
        // R409: the engine-level setter, so the prompt the model gets and
        // the prompt the /prompt preview shows are the SAME string. (The
        // QueryEngine's setter drops the per-turn renderer — an explicit
        // prompt is an explicit prompt.)
        engine.setSystemPromptText(prompt);
        return Map.of("ok", true, "length", prompt.length());
    }

    @SuppressWarnings("unchecked")
    public Object query(Object params) {
        // per-RPC sessionId routing. When the caller passes
        // a sessionId and a SessionManager is wired, dispatch to
        // the engine registered for that id. Otherwise (the
        // legacy / single-engine path) route to the active engine
        // via currentEngine() (which falls back to the constructor
        // engine when no manager is wired).
        Map<String, Object> _qp = asMap(params);
        String _qsid = _qp.get("sessionId") instanceof String _qs ? _qs : null;
        final AetherCodeEngine target;
        if (_qsid != null && !_qsid.isBlank()) {
            org.aethercode.sdk.SessionManager _sm = effectiveSessionManager();
            if (_sm == null) {
                return Map.of("ok", false, "error",
                        "session manager not configured (cannot route query to sessionId)");
            }
            org.aethercode.sdk.SessionManager.EngineHandle _h = _sm.get(_qsid);
            if (_h == null) {
                return Map.of("ok", false, "error", "no such sessionId: " + _qsid);
            }
            target = _h.engine;
        } else {
            target = currentEngine();
        }

        Map<String, Object> p = asMap(params);
        String prompt = stringOrThrow(p, "prompt");
        String _targetSid = target.appState().sessionId();
        // a fresh user prompt (1) clears the
        // "auto-continue stopped" flag, AND (2) cancels
        // any PENDING continuation countdown, AND (3)
        // acquires the session-level run lock.
        //
        // Without this fix, the user-typed "Continue" races
        // with the boulder hook's 2s auto-continue, and
        // the two queries overlap. The TUI's transcript
        // mixes messages from both runs, the WS sees
        // interleaved events, and one of the runs often
        // fails because the session's in-flight lock is
        // already held. The user reads this as
        // "connection broken" even though the daemon is
        // fine.
        if (continuationDispatcher != null && _targetSid != null) {
            continuationDispatcher.setContinuationStopped(_targetSid, false);
            // Cancel any scheduled continuation dispatch
            // (the 2s countdown timer). Without this the
            // countdown can fire mid-user-query and we
            // get the race.
            cancelPendingContinuationCountdown(_targetSid);
        }
        // session-level run lock. If a previous
        // run for this session is still in flight
        // (either the user's previous turn or the
        // auto-continue dispatch), refuse the new query
        // and tell the renderer to wait. Without this
        // gate, two engine.query() streams can be open
        // for the same session simultaneously, and the
        // engine's internal state machine gets confused
        // (transcript appends from both, tool_use_start
        // events arrive interleaved, and the user sees
        // a non-deterministic "lag" feel).
        //
        // We mint the runId FIRST and register it as
        // the lock owner, so the dispatcher (and
        // anyone inspecting sessionRunLock) can see
        // which run holds the slot.
        String runId = "run-" + runCounter.incrementAndGet();
        if (_targetSid != null) {
            String existing = sessionRunLock.putIfAbsent(_targetSid, runId);
            if (existing != null) {
                // Don't reject outright —the user might
                // have hit Enter twice. Wait briefly for
                // the previous run to finish, then try
                // again. 800ms is a soft cap; if the
                // previous run is still streaming, the
                // caller's sendMessage will surface the
                // rejection and the user can hit Enter
                // again once the run settles.
                long deadline = System.currentTimeMillis() + 800;
                while (existing != null && System.currentTimeMillis() < deadline) {
                    try { Thread.sleep(40); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); break; }
                    existing = sessionRunLock.get(_targetSid);
                }
                if (existing != null) {
                    return Map.of("ok", false, "error",
                            "session is busy with run " + existing
                                    + "; please wait for it to finish (or press Esc to cancel)",
                            "busyRunId", existing);
                }
                // Got the lock; register our runId.
                String still = sessionRunLock.putIfAbsent(_targetSid, runId);
                if (still != null) {
                    return Map.of("ok", false, "error",
                            "session is busy with run " + still,
                            "busyRunId", still);
                }
            }
        }
        // Each query gets a run id so the client can correlate
        // stream_event notifications with the call that triggered
        // them. The engine's own Task ID is the model-side handle.
        // (legacy: runId is minted ABOVE so the session-level
        // run lock can register it as the owner before any
        // events flow.)

        CompletableFuture<Void> done = new CompletableFuture<>();
        inFlight.put(runId, done);
        // R721: register the worker thread + a fresh children
        // list. The cancel RPC reads both to (a) interrupt the
        // thread so the LLM stream consumer wakes up at its
        // next tryAdvance, and (b) destroyForcibly every child
        // process the streaming executor recorded. Pre-R721
        // neither of these was tracked, so a cancel was a soft
        // "set a flag and pray" — a stuck LLM stream could run
        // 60-120s before the future callback fired. With these
        // two maps in place, cancel settles in milliseconds for
        // a model that respects the interrupt, and in
        // CANCEL_FORCE_DEFAULT_MS (5s) for everything else.
        // The thread reference is captured below in the
        // `Thread t = new Thread(...)` declaration; we
        // register the t reference into the map right after
        // t.start() so cancel can interrupt the right thread
        // regardless of which executor runs the worker.
        java.util.List<ProcessHandle> children =
                new java.util.concurrent.CopyOnWriteArrayList<>();
        runChildren.put(runId, children);
        Thread t = new Thread(() -> {
            // open a root span for the whole query. We close it
            // on RunEnd (ok) or in the catch block (error). R79:
            // tool spans are now children-of-root, so we pass the
            // root's traceId to startChildSpan and the TUI can
            // render a tree with `query` at the top and `tool.*`
            // nested underneath.
            String queryTraceId = target.traces().startSpan("query", Map.of(
                    "runId", runId,
                    "promptLen", prompt.length()));
            // each tool_use_start opens a child span that
            // is closed by the matching tool_result. We key the
            // open-span map by the toolUse id so the result event
            // can find its span even if events arrive out of order.
            java.util.Map<String, String> openToolSpans = new ConcurrentHashMap<>();
            // track the actual last stop reason so the SESSION_IDLE
            // event we fire below carries the real value (e.g. "end_turn"
            // / "loop_detected" / "max_iterations") instead of the
            // hard-coded "end_turn" we used to ship. The boulder hook
            // refuses to continue on suspicious stop reasons like
            // "error" / "loop_detected" so this matters.
            final String[] lastStopReason = { "end_turn" };
            // R727: tracks whether this run emitted at least one
            // tool_use_start. The idle-turn detector only fires
            // when sawToolUse==false AND the final assistant
            // message is empty/whitespace. Without this flag,
            // a run that called any tool would still be
            // classified idle if the assistant's final message
            // was truncated.
            final boolean[] sawToolUse = { false };
            // R745: did the engine deliver a terminal event on this
            // stream? forEach returns normally on clean exhaustion, so
            // a stream that ends WITHOUT a RunEnd returns exactly like
            // a healthy one - and the renderer's isStreaming never
            // flips back to false, reproducing the R735 "dead engine
            // looks like a healthy green Idle" symptom. Checked by the
            // post-forEach guard below.
            final boolean[] sawRunEnd = { false };
            final int[] eventCount = { 0 };
            try {
                // increment the metrics collector as events flow
                // through. The collector is per-engine; the TUI
                // surfaces its snapshot via getMetrics.
                target.metrics().incTurnStarted();
                // R745: the same consumer-side contract the
                // continuation dispatcher now enforces (close +
                // bounded hasNext + guaranteed RunEnd). Pre-fix this
                // was `target.query(prompt).forEach(...)` - the
                // stream was NEVER closed, and `forEach` parks inside
                // hasNext() with no deadline at all.
                //
                // For the main query path the blast radius of an
                // unbounded park is worse than for a continuation:
                // this thread is the one registered in runThreads, so
                // a wedged hasNext() makes the R721 cancel path the
                // ONLY escape, and the finally below (which releases
                // the session run lock) never runs.
                try (java.util.stream.Stream<org.aethercode.core.stream.StreamEvent> stream =
                             target.query(prompt)) {
                    stream.forEach(ev -> {
                    // R745: feeds the post-forEach diagnostic marker
                    // so a "consumer exited without RunEnd" line
                    // reports how far the stream actually got.
                    eventCount[0]++;
                    // count tool calls + errors as they happen.
                    if (ev instanceof org.aethercode.core.stream.StreamEvent.ToolUseStart tu) {
                        sawToolUse[0] = true;  // R727: track that this run emitted at least one tool call so the idle-detector doesn't false-positive
                        target.metrics().incToolCall();
                        // open a child tool span; close on
                        // the matching tool_result event. R79: the
                        // parentSpanId links the tool back to the
                        // root query so the TUI can render a tree.
                        // also stash a compact summary of
                        // the tool input so the desktop trace panel
                        // can show "what did the tool do?" without
                        // having to keep the input around separately.
                        Map<String, Object> toolAttrs = new java.util.LinkedHashMap<>();
                        toolAttrs.put("toolId", tu.id());
                        toolAttrs.put("runId",  runId);
                        if (tu.input() != null && !tu.input().isEmpty()) {
                            // Keep it tiny —large inputs blow up the
                            // trace's serialized form and the panel.
                            // Prefer file_path / command / pattern /
                            // path / query —the common "what did
                            // the user ask the tool to do?" fields.
                            String compact = compactToolInput(tu.name(), tu.input());
                            if (compact != null) toolAttrs.put("inputSummary", compact);
                        }
                        String toolTraceId = target.traces().startChildSpan(
                                queryTraceId,
                                "tool." + tu.name(),
                                toolAttrs);
                        openToolSpans.put(tu.id(), toolTraceId);
                    } else if (ev instanceof org.aethercode.core.stream.StreamEvent.ToolResult tr) {
                        if (tr.isError()) target.metrics().incToolError();
                        // close the matching tool span.
                        String toolTraceId = openToolSpans.remove(tr.id());
                        if (toolTraceId != null) {
                            target.traces().endSpan(toolTraceId, tr.isError() ? "error" : "ok");
                        }
                    } else if (ev instanceof org.aethercode.core.stream.StreamEvent.RunEnd re) {
                        // R745: the engine DID deliver a terminal
                        // event, so the post-loop guard below must
                        // not synthesise a duplicate.
                        sawRunEnd[0] = true;
                        target.metrics().incTurnCompleted();
                        // R743: count every loop-family hard stop, not
                        // just the `loop*` prefixed ones.
                        //
                        // The old predicate was
                        // `stopReason.startsWith("loop")`, which matched
                        // `loop_detected: empty_tool_input (…)` but NOT
                        // `same_error_hard_stop` (R181/R739) — the most
                        // common unattended death spiral in the field.
                        // So `incLoopStop()` under-counted exactly the
                        // case the counter exists to alert on, and
                        // `getMetrics` reported a clean session while
                        // the engine was hard-stopping runs.
                        //
                        // Delegate to the one canonical predicate on
                        // StreamEvent so this sink and the
                        // TodoContinuationHook gate can't drift again.
                        if (re.isDeterministicHardStop()) {
                            target.metrics().incLoopStop();
                        }
                        // R727: detect "idle turn" — end with no
                        // tool calls and no assistant text. This
                        // is the RAG Day 2 auto-continue no-op
                        // pattern: model decides to stop without
                        // producing anything, user has to send
                        // another prompt to nudge. Counter
                        // surfaces in getMetrics so the UI can
                        // show "idle turns: N".
                        target.metrics().recordIdleTurnIfApplicable(
                                runId, sawToolUse[0],
                                re.stopReason(),
                                re.finalBlocks());
                        // capture the actual last stop reason
                        // for the SESSION_IDLE event below.
                        if (re.stopReason() != null && !re.stopReason().isBlank()) {
                            lastStopReason[0] = re.stopReason();
                        }
                        // close the root query span. Any still-open
                        // tool spans (shouldn't happen, but defensive)
                        // are also closed with "error" so the recorder
                        // doesn't leak.
                        // R743: the span status must follow the SAME taxonomy as the
                        // loop-stop metric above, not a bare
                        // `startsWith("error")`.
                        //
                        // The old predicate matched only the
                        // chat-client's decorated `"error: <class>:
                        // <msg>"` and recorded EVERY other terminal
                        // stop as "ok" — including the three the
                        // engine reaches on its own:
                        //   `runtime_exception: …`   (R735a)
                        //   `cancelled`               (R721)
                        //   `same_error_hard_stop`    (R181/R739)
                        // So a run that blew up mid-stream left an
                        // "ok" span in the trace, and the recorder
                        // reported a clean session.
                        //
                        // Deliberately NOT reusing
                        // isDeterministicHardStop(): a *cancelled*
                        // run is not an error, and an "error" stop
                        // is not a loop. This is the third bucket —
                        // "did the run end badly" — and it wants the
                        // complement of the SUCCESS kinds, which is
                        // why bareKindOf is the right primitive here.
                        boolean spanOk = re.bareKind().equals("stop")
                                || re.bareKind().equals("end_turn")
                                || re.bareKind().equals("tool_calls")
                                || re.bareKind().equals("awaiting_user_decision")
                                || re.bareKind().equals("empty_input");
                        target.traces().endSpan(queryTraceId, spanOk ? "ok" : "error");
                        for (String leftover : openToolSpans.values()) {
                            target.traces().endSpan(leftover, "error");
                        }
                        openToolSpans.clear();
                    }
                    Map<String, Object> evWrap = new LinkedHashMap<>();
                    evWrap.put("runId", runId);
                    // tag the stream event with the session id so the
                    // desktop's stream_event handler can drop events
                    // from a previous session (the user just switched
                    // cwd / opened a new session while the previous run
                    // was still streaming — pre-fix the desktop would
                    // append the old run's text_delta / tool_use_start
                    // events into the new session's chat scrollback,
                    // producing the "new session's output sits on top of
                    // the old session" bug). Null-safe: when no session
                    // is bound (single-engine legacy), the field is
                    // omitted and the desktop's isOurSession helper
                    // treats empty as "all sessions" (back-compat).
                    if (_targetSid != null) evWrap.put("sessionId", _targetSid);
                    evWrap.put("event", eventToMap(ev));
                    notifier.accept(new JsonRpcNotification(
                            org.aethercode.protocol.jsonrpc.JsonRpcMessage.VERSION,
                            NOTIFY_STREAM_EVENT, evWrap));
                    });
                    // R745: enforce R735's terminal-event contract on
                    // the CONSUMER side. The stream closing normally is
                    // NOT evidence that the run ended - an exhausted
                    // Spliterator with no RunEnd looks identical from
                    // here, and the renderer keeps isStreaming=true
                    // forever with no error banner (R735's
                    // "dead engine looks like a healthy green Idle").
                    if (!sawRunEnd[0]) {
                        LOG.warn("R745: query consumer exited without RunEnd "
                                + "(runId={}, events={}) - emitting a synthetic terminal event",
                                runId, eventCount[0]);
                        Map<String, Object> endWrap = new LinkedHashMap<>();
                        endWrap.put("runId", runId);
                        if (_targetSid != null) endWrap.put("sessionId", _targetSid);
                        // R384: built by the ONE frame builder, so this
                        // synthetic terminal carries the SAME contract as
                        // the engine's own RunEnd — `stopKind` included.
                        // Before R384 it was assembled by hand and omitted
                        // the kind, so a client that trusts the wire lost
                        // the precise diagnosis on exactly this path.
                        endWrap.put("event", runEndFrame(
                                "no_run_end: consumer exited without terminal event",
                                "stream exhausted without a RunEnd event (R745)"));
                        try {
                            notifier.accept(new JsonRpcNotification(
                                    org.aethercode.protocol.jsonrpc.JsonRpcMessage.VERSION,
                                    NOTIFY_STREAM_EVENT, endWrap));
                        } catch (Exception ignored) {}
                        lastStopReason[0] = "no_run_end: consumer exited without terminal event";
                        try { target.traces().endSpan(queryTraceId, "error"); } catch (Exception ignored) {}
                        for (String leftover : openToolSpans.values()) {
                            try { target.traces().endSpan(leftover, "error"); } catch (Exception ignored) {}
                        }
                        openToolSpans.clear();
                    }
                }
                // fire the SESSION_IDLE event so TodoContinuationHook
                // (and any future "boulder" hooks) get a chance to
                // auto-continue the session. The forEach above is a
                // terminal stream consumer —once it returns the run
                // is fully drained and the session is genuinely idle.
                // We carry the last stop reason + the current todo
                // list snapshot in the event payload so listeners
                // don't need to re-query AppState (the snapshot is
                // a list copy and safe to read).
                try {
                    org.aethercode.core.app.AppState.SessionIdleEvent idleEv =
                            new org.aethercode.core.app.AppState.SessionIdleEvent(
                                    runId, lastStopReason[0], target.appState().todoList());
                    target.appState().fireSessionIdle(idleEv);
                } catch (Exception idleEx) {
                    LOG.warn("session-idle fan-out failed for run {}: {}", runId, idleEx.getMessage());
                }
            } catch (Throwable th) {
                LOG.error("query {} failed: {}", runId, th.getMessage(), th);
                // surface backpressure as a structured
                // notification so the desktop can render a
                // "backpressure" pill with a "retry" affordance
                // affordance. The general catch (Throwable) also
                // handles it; the dedicated branch keeps the
                // JSON shape stable for the UI.
                //
                // also emit a synthetic RunEnd
                // stream_event so the renderer's
                // isStreaming flips back to false. Without
                // it, an exception inside target.query()
                // (e.g. the chat client hits a 4xx that
                // aborts the stream mid-flight) leaves
                // isStreaming=true forever —the input
                // box stays disabled and the user reads
                // it as "the task died silently". The
                // synthetic event carries stopReason
                // "error: <message>" so the renderer's
                // run_end handler can surface a system
                // line; the matching NOTIFY_LOG is still
                // sent for the chat-history record.
                if (th instanceof org.aethercode.sdk.BackpressureException bp) {
                    Map<String, Object> bpWrap = new LinkedHashMap<>();
                    bpWrap.put("runId", runId);
                    bpWrap.put("kind", "backpressure");
                    bpWrap.put("level", "warn");
                    bpWrap.put("error", bp.getMessage());
                    bpWrap.put("engineStats", bp.stats() == null ? Map.of() : bp.stats().toMap());
                    notifier.accept(new JsonRpcNotification(
                            org.aethercode.protocol.jsonrpc.JsonRpcMessage.VERSION,
                            NOTIFY_LOG, bpWrap));
                } else {
                    Map<String, Object> errWrap = new LinkedHashMap<>();
                    errWrap.put("runId", runId);
                    errWrap.put("level", "error");
                    errWrap.put("error", th.getMessage() != null ? th.getMessage() : th.getClass().getName());
                    notifier.accept(new JsonRpcNotification(
                            org.aethercode.protocol.jsonrpc.JsonRpcMessage.VERSION,
                            NOTIFY_LOG, errWrap));
                }
                Map<String, Object> endWrap = new LinkedHashMap<>();
                endWrap.put("runId", runId);
                // tag with sessionId so the desktop drops this
                // synthetic run_end if the user already moved on
                // (same reasoning as the main stream_event loop
                // above). Null-safe for legacy single-engine.
                if (_targetSid != null) endWrap.put("sessionId", _targetSid);
                // R384: the ONE frame builder — the same contract as every
                // other run_end, `stopKind` included. The shape mirrors
                // eventToMap(StreamEvent.RunEnd) plus an `error` field the
                // renderer can surface.
                endWrap.put("event", runEndFrame(
                        th.getMessage() != null && !th.getMessage().isBlank()
                                ? "error: " + th.getMessage()
                                : "error",
                        th.getMessage() != null ? th.getMessage() : th.getClass().getName()));
                notifier.accept(new JsonRpcNotification(
                        org.aethercode.protocol.jsonrpc.JsonRpcMessage.VERSION,
                        NOTIFY_STREAM_EVENT, endWrap));
                // close the root span and any still-open tool
                // spans with an error status. The recorder is
                // best-effort; we never propagate from here.
                try { target.traces().endSpan(queryTraceId, "error"); } catch (Exception ignored) {}
                for (String leftover : openToolSpans.values()) {
                    try { target.traces().endSpan(leftover, "error"); } catch (Exception ignored) {}
                }
                openToolSpans.clear();
            } finally {
                // R721: clean up the cancel-side tracking maps.
                // We keep the order: inFlight first (so a
                // concurrent cancel RPC sees "no such runId"
                // rather than getting a torn handle), then
                // runThreads and runChildren. Both should be
                // cleared even on success — the run is done
                // either way and the maps shouldn't accumulate
                // dead entries.
                inFlight.remove(runId);
                runThreads.remove(runId);
                runChildren.remove(runId);
                runEngines.remove(runId);
                // release the session-level run
                // lock so the user's next query (or the
                // next auto-continue) can proceed. We
                // compare against `runId` so a stale
                // holder doesn't free a newer owner's
                // lock.
                if (_targetSid != null) {
                    sessionRunLock.remove(_targetSid, runId);
                }
                done.complete(null);
            }
        }, "aethercode-query-" + runId);
        // R721: register the worker thread NOW (after t is
        // constructed, before t.start()) so the cancel RPC
        // can interrupt it. Pre-R720 the inFlight map
        // carried the future but not the thread reference,
        // so cancel was effectively a no-op for any code path
        // that didn't poll the future's cancel flag.
        runThreads.put(runId, t);
        // R403: remember WHICH engine owns this run, so the cancel
        // can mark the point on the right engine without re-resolving
        // the session id.
        runEngines.put(runId, target);
        t.setDaemon(true);
        t.start();

        // Return immediately so the caller can subscribe to events
        // without blocking. A real synchronous mode would await
        // `done` here, but the TUI prefers streaming.
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("runId", runId);
        r.put("accepted", true);
        return r;
    }

    // ------------------------------------------------------------------
    // Retry a previously-failed sub-task.
    //
    // The desktop SubTaskCard "Retry" button calls this with the
    // sub-task's goal text. We synthesize a new user prompt that
    // asks the model to retry the sub-task and re-issue it through
    // the normal query() path. The full transcript is preserved, so
    // the model has all prior context (failed tool calls, errors,
    // partial progress) when it picks the work back up.
    //
    // Shape:
    //   in:  { "goal": "...", "hint": "..." (optional) }
    //   out: { "runId": "run-N", "accepted": true }
    //
    // Trade-off: this is the simplest possible retry —same prompt
    // format the user would have typed. A future R90+ could
    // inspect the sub-task's prior failed tool calls and craft a
    // smarter prompt; for R89 the model is smart enough on its own.
    // ------------------------------------------------------------------
    @SuppressWarnings("unchecked")
    public Object retrySubTask(Object params) {
        Map<String, Object> p = asMap(params);
        String goal = stringOrThrow(p, "goal");
        String hint = String.valueOf(p.getOrDefault("hint", ""));

        // Build a retry prompt. The bracketed prefix is what the
        // model sees in the transcript and what the desktop can
        // grep for in messages[] to group retry attempts in the UI.
        // We strip newlines from the goal so the prompt stays
        // single-line in the message list.
        String oneLineGoal = goal.replace('\n', ' ').replace('\r', ' ').trim();
        if (oneLineGoal.length() > 200) {
            oneLineGoal = oneLineGoal.substring(0, 197) + "...";
        }
        StringBuilder sb = new StringBuilder("[R89 重试子任务] ");
        sb.append(oneLineGoal);
        if (hint != null && !hint.isBlank()) {
            sb.append("\n\n提示: ").append(hint.trim());
        }

        // Delegate to query() so the runId / metrics / trace / WS
        // notification pipeline is reused. A direct call here
        // would duplicate ~50 lines of stream-event handling.
        return query(Map.of("prompt", sb.toString()));
    }

    // ------------------------------------------------------------------
    // Install a per-(tool, target) permission policy override
    // for the current session. Mirrors the desktop "Always for this project"
    // <tool>" affordance exposed by the R86 PermissionList.
    //
    // Shape:
    //   in:  { "tool": "bash", "target": "npm test" (optional),
    //          "decision": "allow" | "deny",
    //          "scope":    "session" (only session is supported in R90) }
    //   out: { "ok": true, "tool": "...", "target": "...",
    //          "decision": "..." }
    //
    // The override is appended to the ProjectPermissionPolicy's
    // allow/deny rules. We rebuild the policy in place —the
    // existing rules are preserved (additive).
    // ------------------------------------------------------------------
    @SuppressWarnings("unchecked")
    public Object permissionPolicyOverride(Object params) {
        Map<String, Object> p = asMap(params);
        String tool      = stringOrThrow(p, "tool");
        // the desktop's `permissionPolicyOverride`
        // wrapper sets `target: opts?.target ?? null` when
        // no target was supplied. `String.valueOf(null)`
        // yields the literal string "null" — which then
        // turns into a non-blank `target`, gets regex-quoted
        // as `\Qnull\E`, and the rule never matches anything
        // (the bash prompt is an empty string, the file path
        // is a real path, neither equals "null"). The user
        // reported "I clicked 'Always for this project' on bash and it
        // STILL prompts on the next bash call." The fix is
        // two-sided: also handle null in the Java side, so
        // the rule is correctly treated as "matches all
        // invocations of this tool".
        Object targetRaw = p.get("target");
        String target = (targetRaw == null || targetRaw instanceof String s && s.isBlank()) ? "" : String.valueOf(targetRaw);
        // Defensive: the literal string "null" should be
        // treated as "no target" too, in case some legacy
        // code path produced it via JSON.stringify(null).
        if ("null".equals(target)) target = "";
        String decision  = stringOrThrow(p, "decision");
        String scope     = String.valueOf(p.getOrDefault("scope", "session"));

        if (!"allow".equals(decision) && !"deny".equals(decision)) {
            return Map.of("ok", false, "reason", "decision must be 'allow' or 'deny'");
        }
        // support session (volatile), project (per-project
        // file under <cwd>/.aethercode/), and user (cross-project,
        // under the user's home directory).
        if (!"session".equals(scope) && !"project".equals(scope) && !"user".equals(scope)) {
            return Map.of("ok", false, "reason",
                    "scope must be 'session', 'project', or 'user'");
        }

        // Look up the live policy. If it's not a ProjectPermissionPolicy
        // (e.g. a test stub), we can't mutate it —fail loudly so the
        // desktop surfaces the error rather than silently dropping the
        // override.
        var policy = engine.policy();
        if (!(policy instanceof org.aethercode.permission.ProjectPermissionPolicy ppp)) {
            return Map.of("ok", false, "reason",
                    "policy is " + policy.getClass().getSimpleName() + ", not ProjectPermissionPolicy");
        }

        // Build a Rule. For bash we use a regex-escaped substring
        // match on the command; for file_* / web_* we use the
        // file_path / url. The matcher is a regex —we escape any
        // regex metacharacters in the target so a user input like
        // "rm -rf" doesn't accidentally become a regex.
        String matcher = target == null || target.isBlank()
                ? null  // matches all invocations of this tool
                : java.util.regex.Pattern.quote(target);

        org.aethercode.permission.Rule rule = new org.aethercode.permission.Rule(
                tool, matcher, "R86 TUI override (" + scope + ")");

        return installPermissionRule(rule, decision, scope);
    }

    /**
     * ★ R477: install ONE rule -- into the live policy, and (for the
     * project / user scopes) into the persisted document.
     *
     * <p>★ WHY THIS IS SHARED ★ two doors lead here.  The
     * {@code permissionPolicyOverride} RPC is the SETTINGS door: "from
     * now on, allow this tool".  The consent answer is the ASK door:
     * "allow this call, and from now on allow it at this scope".  Both
     * mean the same thing -- "install a rule" -- so the rule install
     * lives here once.  Two copies of it would drift: one of them
     * would persist and the other would not, and the user would find
     * that one of the two answers did not survive a restart.
     *
     * <p>★ THE CATEGORY DIMENSION ★ a rule that names a category is
     * matched on the category alone (see {@link org.aethercode.permission.Rule}),
     * which is what the consent matrix's wildcard pair installs.
     */
    Map<String, Object> installPermissionRule(
            org.aethercode.permission.Rule rule, String decision, String scope) {
        // Look up the live policy. If it's not a ProjectPermissionPolicy
        // (e.g. a test stub), we can't mutate it —fail loudly so the
        // client surfaces the error rather than silently dropping the
        // rule.
        var policy = engine.policy();
        if (!(policy instanceof org.aethercode.permission.ProjectPermissionPolicy ppp)) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", false);
            out.put("reason", "policy is " + policy.getClass().getSimpleName()
                    + ", not ProjectPermissionPolicy");
            return out;
        }

        // for project / user scopes, PERSIST the rule to a
        // file on disk so the next daemon restart picks it up
        // automatically. The file is loaded at engine startup
        // (see AetherCodeEngine.init) so the rules are merged
        // with the static settings before the first query.
        if ("project".equals(scope) || "user".equals(scope)) {
            try {
                java.nio.file.Path file = persistedRulesFile(scope);
                java.util.List<org.aethercode.permission.Rule> existing =
                        loadPersistedRules(file);
                existing.add(rule);
                savePersistedRules(file, existing);
                LOG.info("R86 {} rule persisted to {}", scope, file);
            } catch (Exception e) {
                LOG.warn("R86 failed to persist {} rule for {} {}: {}",
                        scope, rule.tool(), rule.promptMatcher(), e.toString());
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("ok", false);
                out.put("reason", "failed to persist rule: " + e.getMessage());
                return out;
            }
        }

        // Mutate the underlying SettingsPermissions in place. We
        // need to read the existing lists, append, and replace.
        // ProjectPermissionPolicy doesn't expose a setter for the
        // rules; we have to rebuild it — but we rebuild it through
        // withRules(), NOT by constructing a fresh base-class
        // policy. The base-class rebuild used to be what happened
        // here, and it silently DROPPED the live policy's extra
        // capabilities: the permission matrix from
        // .aethercode/config.json (so a path the user denied there
        // became allowed) and the skip-confirmation registry (so the
        // skip-rounds escape hatch stopped working). withRules() is
        // overridden by MatrixPermissionPolicy to keep them.
        var existing = ppp.rules();
        var updated = new org.aethercode.permission.SettingsPermissions();
        updated.allow = existing.allow;
        updated.deny  = existing.deny;
        updated.ask   = existing.ask;
        if ("allow".equals(decision)) {
            updated.allow = new java.util.ArrayList<>(existing.allow);
            updated.allow.add(rule);
        } else {
            updated.deny = new java.util.ArrayList<>(existing.deny);
            updated.deny.add(rule);
        }
        var newPolicy = ppp.withRules(updated);
        engine.swapPolicy(newPolicy);
        LOG.info("R86 policy override installed: tool={} target={} category={} decision={} scope={}",
                rule.tool(), rule.promptMatcher(), rule.category(), decision, scope);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("tool", rule.tool());
        out.put("target", rule.promptMatcher());
        out.put("category", rule.category());
        out.put("decision", decision);
        out.put("scope", scope);
        return out;
    }

    /**
     * where to persist a project- or user-scope rule.
     *   - project: {@code <cwd>/.aethercode/permissions.json}
     *   - user:    {@code ~/.aethercode/permissions.json}
     *
     * <p>The user-scope file is shared across all projects for the
     * current OS user —it's the "always allow this for me, on
     * this machine" choice. The project-scope file is checked
     * in to the repo (or .gitignored, by user preference) and
     * applies only to that project.
     */
    private static java.nio.file.Path persistedRulesFile(String scope) {
        if ("project".equals(scope)) {
            java.nio.file.Path cwd = java.nio.file.Paths.get(System.getProperty("user.dir"));
            return org.aethercode.permission.policy.PermissionDocument.projectDocument(cwd);
        }
        // user
        String home = System.getProperty("user.home");
        return org.aethercode.permission.policy.PermissionDocument.userDocument(
                java.nio.file.Paths.get(home));
    }

    /**
     * load existing rules from a persisted file. Returns an
     * empty list if the file doesn't exist or is unreadable —
     * permissions.json is best-effort, not load-bearing for
     * the rest of the engine.
     *
     * <p>R459: the document's FORMAT lives in
     * {@link org.aethercode.permission.policy.PermissionDocument}, which
     * is also what the engine reads it with. Two readers of one file
     * is two copies of the format, and the copies drift.
     */
    private static java.util.List<org.aethercode.permission.Rule> loadPersistedRules(java.nio.file.Path file) {
        if (!java.nio.file.Files.exists(file)) return new java.util.ArrayList<>();
        try {
            String body = java.nio.file.Files.readString(file);
            return org.aethercode.permission.policy.PermissionDocument.parse(body).rules();
        } catch (Exception ex) {
            LOG.warn("R86 failed to load persisted rules from {}: {}", file, ex.toString());
            return new java.util.ArrayList<>();
        }
    }

    /**
     * save the rule list back to a persisted file. We
     * write the list under a top-level "rules" key so future
     * additions (e.g. expiry timestamps, comments) can sit
     * alongside without breaking older readers. The file is
     * created if missing; the parent directory is created
     * too (idempotent).
     *
     * <p>R459: the writer KEEPS the document's other half. It used to
     * write a fresh document every time, which dropped the
     * {@code preset} key — so an "always allow" rule erased the
     * user's chosen preset, and (the other way round) choosing a
     * preset erased the rules.
     */
    private static void savePersistedRules(
            java.nio.file.Path file,
            java.util.List<org.aethercode.permission.Rule> rules) throws java.io.IOException {
        org.aethercode.permission.policy.PermissionDocument.writeRules(file, rules);
    }

    /**
     * R459: apply a permission preset — the applier behind
     * {@code grants/setPreset}.
     *
     * <p>The engine owns the document AND the live policy, so the work
     * belongs there; this method only hands the call over. The daemon
     * wires it into {@code GrantMethods} as the preset applier, which
     * is what makes the preset a real effect instead of a line in a
     * file nobody reads.
     */
    public java.util.Map<String, Object> applyPermissionPreset(String presetId) {
        return engine.applyPermissionPreset(presetId);
    }

    // ------------------------------------------------------------------
    // Loop guard escape hatch.
    //
    // The desktop LoopGuardBanner shows a soft warning (kind
    // "loop-warn-1" or "loop-warn-2") and offers the user a
    // "Continue" button. Clicking it calls this RPC to reset the
    // detector's tier back to 0, so the same pattern that just
    // fired can fire again on the next batch without immediately
    // escalating to "loop_detected" (hard stop). This is the
    // "yes, this is intentional -- keep going" affordance the
    // legacy hard-stop lacked.
    //
    // Shape:
    //   in:  { "kind": "all" | "long_output" | "same_fingerprint"
    //          | "same_error" | "user_interrupt" (optional) }
    //   out: { "ok": true, "tier": 0, "kind": "..." }
    //
    // The `kind` param is informational only —the current
    // detector has one tier counter, not one per-kind. A future
    // R102+ could maintain per-kind tier state and let the user
    // ack only one of them; for R101 we ack all. We accept the
    // param so the desktop's call site can be forward-compatible.
    //
    // No-op (returns ok=true, tier=0) when no query is in
    // flight or the detector was disabled. The desktop's
    // LoopGuardBanner clears itself either way.
    // ------------------------------------------------------------------
    @SuppressWarnings("unchecked")
    public Object loopAck(Object params) {
        String kind = "all";
        if (params instanceof Map) {
            Object k = ((Map<String, Object>) params).get("kind");
            if (k instanceof String s && !s.isBlank()) kind = s;
        }
        org.aethercode.core.engine.ProgressLoopDetector d =
                engine.currentLoopDetector();
        if (d == null) {
            // No active query, or detector was disabled. Treat as
            // a no-op success so the desktop's banner can still
            // self-dismiss.
            LOG.debug("loopAck: no active detector (kind={})", kind);
            return Map.of("ok", true, "tier", 0, "kind", kind,
                    "reason", "no active query");
        }
        int before = d.currentTier();
        d.acknowledge();
        LOG.info("loopAck: tier {} -> 0 (kind={})", before, kind);
        return Map.of("ok", true, "tier", 0, "kind", kind, "wasTier", before);
    }

    // ------------------------------------------------------------------
    // Workflow picker RPCs.
    //
    // The desktop input bar lets the user pick a workflow from
    // `<cwd>/.aethercode/workflows/*.yaml` and the engine emits
    // `workflow_step` side notes as each step runs. R102 ships
    // the file-side plumbing (list / read); the executor lands
    // in R103. For now, `runWorkflow` is a stub that emits a
    // single side note so the desktop can see the wiring work
    // end-to-end; the actual step-walker is the agent that
    // loads the `workflow-system` skill.
    //
    // Shape:
    //   listWorkflows() -> { workflows: [{name, description,
    //                                       inputs[], steps[]}],
    //                          count, dir }
    //   getWorkflow({name}) -> { name, description, inputs[],
    //                             steps[], raw }
    //   runWorkflow({name, inputs}) -> { runId, accepted, name,
    //                                    stepCount }
    // ------------------------------------------------------------------

    /**
     * list files under {@code <cwd>/} for the input
     * bar's {@code @}-mention autocomplete. Returns up to
     * {@code max} entries (default 50) sorted by path.
     * Common noise dirs ({@code node_modules}, {@code .git},
     * {@code target}, {@code build}, {@code .idea},
     * {@code dist}) are skipped to keep the dropdown useful
     * on real projects. The {@code query} field is a
     * case-insensitive substring filter (the user types
     * after {@code @} to narrow).
     *
     * <p>Shape: {@code listCwdFiles({query?, max?}) -> {files,
     * count, dir}}. Each entry is a string with the path
     * relative to cwd, with forward slashes (Windows
     * file-system paths are normalised to forward slashes
     * for the JSON payload so the model sees a stable
     * representation).
     */
    @SuppressWarnings("unchecked")
    public Object listCwdFiles(Object params) {
        String query = "";
        int max = 50;
        if (params instanceof Map) {
            Object q = ((Map<String, Object>) params).get("query");
            if (q instanceof String s) query = s;
            Object m = ((Map<String, Object>) params).get("max");
            if (m instanceof Number n) {
                int v = n.intValue();
                if (v > 0 && v <= 200) max = v;
            }
        }
        java.nio.file.Path cwd = java.nio.file.Paths.get(
                System.getProperty("user.dir"));
        java.util.List<String> out = new java.util.ArrayList<>();
        // Hard cap on depth to keep the walk bounded; 6 levels
        // covers the vast majority of real project layouts
        // (src/main/java/com/foo/Bar.java is 5).
        int maxDepth = 6;
        // Skip these common noise dirs. R104 doesn't take
        // a user-supplied include/exclude list yet —the
        // default is good enough for the desktop picker.
        java.util.Set<String> skip = java.util.Set.of(
                "node_modules", ".git", "target", "build",
                ".idea", "dist", "out", "__pycache__", ".next");
        try (var stream = java.nio.file.Files.walk(cwd, maxDepth)) {
            // Capture-by-value for the lambdas: Java's
            // effectively-final rule means we can't reassign
            // query / max / cwd inside the stream. We don't,
            // but the compiler still complains because the
            // locals are mutables; renaming to final-ish
            // locals here keeps the lambdas happy.
            final String fQuery = query;
            final int fMax = max;
            final java.nio.file.Path fCwd = cwd;
            stream
                .filter((p) -> java.nio.file.Files.isRegularFile(p))
                .filter((p) -> {
                    for (var part : p) {
                        if (skip.contains(part.toString())) return false;
                    }
                    return true;
                })
                .map((p) -> fCwd.relativize(p).toString()
                        .replace(java.io.File.separatorChar, '/'))
                .filter((s) -> fQuery.isEmpty()
                        || s.toLowerCase().contains(fQuery.toLowerCase()))
                .sorted()
                .limit(fMax)
                .forEach(out::add);
        } catch (Exception e) {
            return Map.of("error", "walk failed: " + e.getMessage(),
                    "files", java.util.List.of(), "count", 0, "dir", cwd.toString());
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("files", out);
        r.put("count", out.size());
        r.put("dir", cwd.toString());
        return r;
    }

    @SuppressWarnings("unchecked")
    public Object listWorkflows(Object params) {
        java.nio.file.Path cwd = java.nio.file.Paths.get(
                System.getProperty("user.dir"));
        var listing = org.aethercode.core.workflow.WorkflowReader.scan(cwd);
        java.util.List<Map<String, Object>> out = new java.util.ArrayList<>();
        for (var e : listing.entries()) {
            java.util.Map<String, Object> m =
                    new java.util.LinkedHashMap<>(e.doc().toMap());
            // R373: the ADDRESSABLE id. `runWorkflow` / `getWorkflow`
            // resolve a FILE, but `name` is whatever the YAML
            // declared. Those are not always the same string, and a
            // client that only had `name` could not start what it was
            // shown. `id` is the file name (with extension) — pass
            // THIS to runWorkflow.
            m.put("id", e.fileName());
            out.add(m);
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("workflows", out);
        r.put("count", out.size());
        r.put("dir", org.aethercode.core.workflow.WorkflowPaths.workflowDir(cwd).toString());
        // R373: the files the daemon could not read. Without this,
        // "no workflows here" and "every workflow here is unreadable"
        // are the same answer, and a picker has to pick one of them.
        r.put("skipped", listing.skipped());
        return r;
    }

    @SuppressWarnings("unchecked")
    public Object getWorkflow(Object params) {
        Map<String, Object> p = asMap(params);
        String name = stringOrThrow(p, "name");
        java.nio.file.Path cwd = java.nio.file.Paths.get(
                System.getProperty("user.dir"));
        java.nio.file.Path file = org.aethercode.core.workflow.WorkflowPaths.workflowFile(cwd, name);
        if (!java.nio.file.Files.isRegularFile(file)) {
            return Map.of("ok", false, "reason", "workflow not found: " + name);
        }
        try {
            var doc = org.aethercode.core.workflow.WorkflowReader.read(file);
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("ok", true);
            r.putAll(doc.toMap());
            // R373: the addressable id, same as `listWorkflows`
            // publishes — the file's name, which is what
            // `workflowFile(cwd, id)` resolves.
            r.put("id", file.getFileName().toString());
            r.put("raw", doc.raw());
            // R234 (daemon parity fix): also surface `content` so
            // desktop clients that follow the writeWorkflow wire
            // shape (which uses `content` for the YAML body) can
            // read it back the same way. Without this alias the
            // editor has to know the legacy `raw` field which
            // is undocumented on the public wire.
            r.put("content", doc.raw());
            return r;
        } catch (Exception e) {
            return Map.of("ok", false, "reason", "read failed: " + e.getMessage());
        }
    }

    /**
     * legacy: kick off a workflow run. Reads the YAML,
     * builds a {@link org.aethercode.core.workflow.WorkflowExecutor},
     * and runs it on a daemon thread so the RPC can return
     * immediately. The executor emits one
     * {@code workflow_step} SideNote per state transition
     * (pending —running —ok / error); the desktop's
     * {@code WorkflowProgressBar} reads these.
     *
     * <p>Shape: {@code runWorkflow({name, inputs}) —{ok, runId,
     * name, stepCount, accepted}}. The actual step outcomes land
     * in the SideNote stream, not in the return value (the
     * desktop's store reads them off the stream).
     *
     * <p>The executor is thread-confined —each {@code runWorkflow}
     * call spawns a fresh daemon thread so concurrent workflows
     * don't share state. The engine's main turn loop is not
     * blocked.
     */
    @SuppressWarnings("unchecked")
    public Object runWorkflow(Object params) {
        Map<String, Object> p = asMap(params);
        String name = stringOrThrow(p, "name");
        Map<String, Object> inputs = p.get("inputs") instanceof Map
                ? (Map<String, Object>) p.get("inputs")
                : Map.of();
        java.nio.file.Path cwd = java.nio.file.Paths.get(
                System.getProperty("user.dir"));
        java.nio.file.Path file = org.aethercode.core.workflow.WorkflowPaths.workflowFile(cwd, name);
        if (!java.nio.file.Files.isRegularFile(file)) {
            return Map.of("ok", false, "reason", "workflow not found: " + name);
        }
        org.aethercode.core.workflow.WorkflowReader.WorkflowDoc doc;
        try {
            doc = org.aethercode.core.workflow.WorkflowReader.read(file);
        } catch (Exception e) {
            return Map.of("ok", false, "reason", "read failed: " + e.getMessage());
        }
        String runId = "wf-" + runCounter.incrementAndGet();
        // Build a stream-event consumer that re-wraps the
        // SideNote in the same envelope the engine uses for
        // per-turn events. The desktop already knows how to
        // route these to runningWorkflow.
        java.util.function.Consumer<org.aethercode.core.stream.StreamEvent> sink = (ev) -> {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("type", "side_note");
            payload.put("event", eventToMap(ev));
            payload.put("runId", runId);
            // tag with sessionId so the desktop drops the
            // stream event if the user already moved on.
            // currentEngine() may be null during early init
            // — guard with a try and fall back to omitting.
            try {
                String _wfSid = currentEngine() != null ? currentEngine().appState().sessionId() : null;
                if (_wfSid != null) payload.put("sessionId", _wfSid);
            } catch (Exception ignored) {}
            try {
                notifier.accept(new JsonRpcNotification(
                        org.aethercode.protocol.jsonrpc.JsonRpcMessage.VERSION,
                        NOTIFY_STREAM_EVENT, payload));
            } catch (Exception ignored) {}
        };
        // Spawn the executor on a daemon thread. The desktop
        // gets the run id back immediately; the progress
        // bar updates as SideNotes arrive.
        // wire the SkillInvoker so `skill` and `agent`
        // step types run on a child session via
        // engine.queryInChildSession. Without an engine
        // reference (the executor is in aethercode-core and
        // can't import the SDK), the steps fall back to the
        // R103 stub path.
        //
        // use the 4-arg overload that accepts a
        // sink, so the child session's StreamEvents fan out
        // through the workflow's existing `sink` to every
        // connected client. The WorkflowExecutor wraps
        // each forwarded event in a `child_session_event`
        // SideNote; the renderer's existing stream_event
        // handler routes these to the workflow progress
        // bar.
        //
        // use the 5-arg overload that also
        // accepts a modelOverride. The override is
        // the agent's frontmatter {@code model:}
        // field (e.g. {@code "glm/glm-4-flash"})
        // which the executor looked up via the
        // agentModelLookup callback we pass to the
        // constructor below. Here we resolve the
        // string to a {@code ChatClient} via the
        // {@code ProviderRegistry} (the registry
        // is on the methods layer, not the
        // executor). The new ChatClient is
        // passed to the 6-arg
        // {@code queryInChildSession} so the
        // child session uses the per-agent
        // model. When the override is null/blank
        // we fall back to the engine's default
        // client (the existing behaviour).
        org.aethercode.core.workflow.WorkflowExecutor.SkillInvoker invoker =
                (kind, skillName, prompt, modelOverride, eventSink) -> {
                    org.aethercode.core.llm.ChatClient override = null;
                    if (modelOverride != null && !modelOverride.isBlank()
                            && providerRegistry != null) {
                        try {
                            override = resolveChatClient(modelOverride);
                        } catch (Exception e) {
                            LOG.warn("resolveChatClient({}) failed, falling back to engine default: {}",
                                    modelOverride, e.getMessage());
                        }
                    }
                    return engine.queryInChildSession(
                            engine.appState().sessionId(), kind, skillName, prompt, eventSink, override);
                };
        // wire the agentModelLookup callback so
        // the executor can read the agent's frontmatter
        // {@code model:} field for {@code kind: agent}
        // steps. The callback returns the model string
        // (e.g. "glm/glm-4-flash") or null when the
        // agent has no model field. The string is
        // forwarded to the SkillInvoker (see above) for
        // resolution to a ChatClient. When the agent
        // registry is not wired (no --agents-dir at
        // startup) the callback returns null and every
        // agent step uses the engine's default model.
        java.util.function.Function<String, String> agentModelLookup =
                (agentName) -> engine.getAgentMeta(agentName)
                        .map(m -> m.model())
                        .filter(s -> !s.isBlank())
                        .orElse(null);
        org.aethercode.core.workflow.WorkflowExecutor exec =
                new org.aethercode.core.workflow.WorkflowExecutor(
                        doc, inputs, runId, sink, invoker, agentModelLookup,
                        // R375.3: parallelism-vs-quota validation.
                        // The closure calls into SubagentRegistry
                        // (which lives in aethercode-tools; the
                        // executor is in aethercode-core and can't
                        // import it directly). A null role maps to
                        // "general-purpose" — same as the limiter's
                        // normaliseRole logic — so the workflow
                        // matches the registry's quota lookup.
                        roleName -> {
                            String r = roleName == null ? "general-purpose" : roleName;
                            return org.aethercode.tools.task.SubagentRegistry.instance().quotaFor(r);
                        });
        Thread t = new Thread(() -> {
            try {
                String status = exec.run();
                // Emit a final workflow-done SideNote so the
                // desktop can show "✓ all done" / "✗ failed"
                // in the progress bar without watching the
                // last step's status.
                try {
                    sink.accept(new org.aethercode.core.stream.StreamEvent.SideNote(
                            "workflow_done", "workflow " + name + " " + status
                                    + " (" + exec.results().size() + " steps)"));
                } catch (Exception ignored) {}
            } catch (Throwable th) {
                LOG.error("workflow {} failed: {}", name, th.getMessage(), th);
                try {
                    sink.accept(new org.aethercode.core.stream.StreamEvent.SideNote(
                            "workflow_error", th.getMessage() == null ? String.valueOf(th) : th.getMessage()));
                } catch (Exception ignored) {}
            }
        }, "aethercode-workflow-" + runId);
        t.setDaemon(true);
        t.start();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ok", true);
        r.put("runId", runId);
        r.put("name", doc.name());
        r.put("stepCount", doc.steps().size());
        r.put("accepted", true);
        r.put("note", "R103 executor running on background thread");
        return r;
    }

    /** write (or overwrite) a workflow YAML. The
     *  path-scope check in {@code WorkflowPaths.workflowFile}
     *  already prevents the file from escaping the workflow
     *  dir; we add a "must end in .yaml / .yml" check here for
     *  defence in depth. The caller's `name` is the filename
     *  without extension; the daemon adds the extension
     *  (matching the read side). If the file already exists,
     *  the daemon still writes —`/workflow modify` needs that
     *  to be idempotent. Returns the absolute path on success
     *  so the desktop can refresh the list and pick the new
     *  entry immediately.
     *
     *  <p>Shape: {@code writeWorkflow({name, content}) -> {ok, path}}.
     *  Refuses empty content (legacy defensive —the user
     *  could otherwise wipe a workflow by clicking save on a
     *  blank edit buffer). */
    @SuppressWarnings("unchecked")
    public Object writeWorkflow(Object params) {
        Map<String, Object> p = asMap(params);
        String name = stringOrThrow(p, "name");
        Object contentObj = p.get("content");
        if (!(contentObj instanceof String content)) {
            return Map.of("ok", false, "reason", "content must be a string");
        }
        if (content.isBlank()) {
            return Map.of("ok", false, "reason", "content is empty");
        }
        java.nio.file.Path cwd = java.nio.file.Paths.get(
                System.getProperty("user.dir"));
        java.nio.file.Path file;
        try {
            file = org.aethercode.core.workflow.WorkflowPaths.workflowFile(cwd, name);
        } catch (IllegalArgumentException e) {
            return Map.of("ok", false, "reason", "invalid name: " + e.getMessage());
        }
        try {
            java.nio.file.Files.createDirectories(file.getParent());
            java.nio.file.Files.writeString(file, content);
        } catch (Exception e) {
            return Map.of("ok", false, "reason", "write failed: " + e.getMessage());
        }
        return Map.of("ok", true, "path", file.toString(), "name",
                org.aethercode.core.workflow.WorkflowReader.stripExt(
                        file.getFileName().toString()));
    }

    /** delete a workflow YAML. Idempotent —deleting a
     *  missing file returns {@code ok=true, removed=false} so
     *  the desktop can safely retry without surfacing an
     *  error. The path-scope check prevents accidental
     *  deletes outside the workflow dir. */
    @SuppressWarnings("unchecked")
    public Object deleteWorkflow(Object params) {
        Map<String, Object> p = asMap(params);
        String name = stringOrThrow(p, "name");
        java.nio.file.Path cwd = java.nio.file.Paths.get(
                System.getProperty("user.dir"));
        java.nio.file.Path file;
        try {
            file = org.aethercode.core.workflow.WorkflowPaths.workflowFile(cwd, name);
        } catch (IllegalArgumentException e) {
            return Map.of("ok", false, "reason", "invalid name: " + e.getMessage());
        }
        boolean removed = false;
        try {
            removed = java.nio.file.Files.deleteIfExists(file);
        } catch (Exception e) {
            return Map.of("ok", false, "reason", "delete failed: " + e.getMessage());
        }
        return Map.of("ok", true, "removed", removed, "name",
                org.aethercode.core.workflow.WorkflowReader.stripExt(
                        file.getFileName().toString()));
    }

    // ------------------------------------------------------------------
    // Memory browser/editor RPCs.
    //
    // The engine reads memory files (USER / PROJECT / LOCAL scopes)
    // via org.aethercode.memory.MemoryPaths and the model uses
    // them as soft context. previously, the user had no UI to
    // inspect or edit them; they could only ask the model to
    // read / write via the file_read / file_write tools. These
    // four RPCs give the desktop a direct file-system surface,
    // gated by path-scope checks so a misbehaving client can't
    // read or write outside the engine's memory dirs.
    //
    // R127 renamed the R92 list/delete RPCs to
    // {@code listMemoryFiles} / {@code deleteMemoryFile} to
    // make room for the new entry-based listMemory /
    // deleteMemory (the 3-layer memory surface). The
    // underlying behaviour is unchanged.
    //
    // Shape:
    //   listMemoryFiles({ scope, agentType })
    //     -> [{ name, path, size, mtime, isEntry, scope }]
    //   readMemoryFile({ scope, agentType, name })
    //     -> "string content"
    //   writeMemoryFile({ scope, agentType, name, content })
    //     -> { ok, path }
    //   deleteMemoryFile({ scope, agentType, name })
    //     -> { ok }
    //
    // The daemon's cwd is taken from System.getProperty("user.dir")
    // (the JVM's working dir, which the Tauri Rust process sets
    // via --cwd when spawning). USER scope uses the engine's
    // memoryBase() which honours AETHERCODE_MEMORY_DIR.
    // ------------------------------------------------------------------

    /** list memory files in a scope. */
    @SuppressWarnings("unchecked")
    public Object listMemoryFiles(Object params) {
        Map<String, Object> p = asMap(params);
        String scope     = stringOrThrow(p, "scope");     // "USER" | "PROJECT" | "LOCAL"
        String agentType = String.valueOf(p.getOrDefault("agentType",
                engine.appState().mainLoopModel() == null ? "default" : engine.appState().mainLoopModel()));
        java.nio.file.Path dir = org.aethercode.memory.MemoryPaths.agentMemoryDir(
                agentType,
                org.aethercode.memory.MemoryScope.valueOf(scope),
                java.nio.file.Paths.get(System.getProperty("user.dir")));
        java.util.List<Map<String, Object>> out = new java.util.ArrayList<>();
        if (java.nio.file.Files.isDirectory(dir)) {
            try (var stream = java.nio.file.Files.list(dir)) {
                for (var p2 : (Iterable<java.nio.file.Path>) stream::iterator) {
                    if (!java.nio.file.Files.isRegularFile(p2)) continue;
                    String name = p2.getFileName().toString();
                    long size = 0; long mtime = 0;
                    try {
                        var meta = java.nio.file.Files.readAttributes(p2, java.nio.file.attribute.BasicFileAttributes.class);
                        size  = meta.size();
                        mtime = meta.lastModifiedTime().toMillis();
                    } catch (Exception ignored) {}
                    Map<String, Object> entry = new LinkedHashMap<>();
                    entry.put("name",    name);
                    entry.put("path",    p2.toString());
                    entry.put("size",    size);
                    entry.put("mtime",   mtime);
                    entry.put("isEntry", "MEMORY.md".equals(name));
                    entry.put("scope",   scope);
                    out.add(entry);
                }
            } catch (Exception e) {
                return Map.of("error", "list failed: " + e.getMessage());
            }
        }
        // Sort: MEMORY.md first, then by mtime desc.
        out.sort((a, b) -> {
            boolean ae = (boolean) a.get("isEntry");
            boolean be = (boolean) b.get("isEntry");
            if (ae != be) return ae ? -1 : 1;
            return Long.compare((long) b.get("mtime"), (long) a.get("mtime"));
        });
        return Map.of("files", out, "count", out.size());
    }

    /** read a memory file's content. */
    @SuppressWarnings("unchecked")
    public Object readMemoryFile(Object params) {
        Map<String, Object> p = asMap(params);
        String scope     = stringOrThrow(p, "scope");
        String agentType = String.valueOf(p.getOrDefault("agentType",
                engine.appState().mainLoopModel() == null ? "default" : engine.appState().mainLoopModel()));
        String name      = stringOrThrow(p, "name");
        java.nio.file.Path dir = org.aethercode.memory.MemoryPaths.agentMemoryDir(
                agentType,
                org.aethercode.memory.MemoryScope.valueOf(scope),
                java.nio.file.Paths.get(System.getProperty("user.dir")));
        java.nio.file.Path target = dir.resolve(name).normalize();
        // Path-scope check: refuse to read anything that escapes the
        // resolved memory dir (defence against .. or symlink shenanigans).
        if (!target.startsWith(dir)) {
            return Map.of("error", "path outside memory dir: " + target);
        }
        try {
            return Map.of("content", java.nio.file.Files.readString(target));
        } catch (Exception e) {
            return Map.of("error", "read failed: " + e.getMessage());
        }
    }

    /** write a memory file's content. Creates the parent dir
     *  if it doesn't exist (first write to an empty scope). */
    @SuppressWarnings("unchecked")
    public Object writeMemoryFile(Object params) {
        Map<String, Object> p = asMap(params);
        String scope     = stringOrThrow(p, "scope");
        String agentType = String.valueOf(p.getOrDefault("agentType",
                engine.appState().mainLoopModel() == null ? "default" : engine.appState().mainLoopModel()));
        String name      = stringOrThrow(p, "name");
        String content   = String.valueOf(p.getOrDefault("content", ""));
        java.nio.file.Path dir = org.aethercode.memory.MemoryPaths.agentMemoryDir(
                agentType,
                org.aethercode.memory.MemoryScope.valueOf(scope),
                java.nio.file.Paths.get(System.getProperty("user.dir")));
        java.nio.file.Path target = dir.resolve(name).normalize();
        if (!target.startsWith(dir)) {
            return Map.of("ok", false, "error", "path outside memory dir: " + target);
        }
        try {
            java.nio.file.Files.createDirectories(dir);
            java.nio.file.Files.writeString(target, content);
            return Map.of("ok", true, "path", target.toString());
        } catch (Exception e) {
            return Map.of("ok", false, "error", "write failed: " + e.getMessage());
        }
    }

    /** delete a memory file. Idempotent —non-existent files
     *  return ok=true. */
    @SuppressWarnings("unchecked")
    public Object deleteMemoryFile(Object params) {
        Map<String, Object> p = asMap(params);
        String scope     = stringOrThrow(p, "scope");
        String agentType = String.valueOf(p.getOrDefault("agentType",
                engine.appState().mainLoopModel() == null ? "default" : engine.appState().mainLoopModel()));
        String name      = stringOrThrow(p, "name");
        java.nio.file.Path dir = org.aethercode.memory.MemoryPaths.agentMemoryDir(
                agentType,
                org.aethercode.memory.MemoryScope.valueOf(scope),
                java.nio.file.Paths.get(System.getProperty("user.dir")));
        java.nio.file.Path target = dir.resolve(name).normalize();
        if (!target.startsWith(dir)) {
            return Map.of("ok", false, "error", "path outside memory dir: " + target);
        }
        try {
            java.nio.file.Files.deleteIfExists(target);
            return Map.of("ok", true);
        } catch (Exception e) {
            return Map.of("ok", false, "error", "delete failed: " + e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    public Object cancel(Object params) {
        Map<String, Object> p = asMap(params);
        // R400: the runId is OPTIONAL now.
        //
        // Before R400 `runId` was REQUIRED (`stringOrThrow`), which
        // made the desktop's stop button a complete no-op: the
        // desktop's `rpc.cancel()` sent NO params, the daemon
        // answered `-32602 missing required string field: runId`,
        // and the desktop swallowed that error with `catch {}`.
        // The user pressed stop, the UI flipped `isStreaming` to
        // false, and the run kept streaming — "明明已经停止了，
        // 结果隔了一会儿自己又继续跑了".
        //
        // The daemon is the OWNER of the run: `sessionRunLock`
        // already records which run holds each session's slot, so
        // the daemon can answer "cancel the current run of this
        // session" on its own. A client that happens to know the
        // runId (the TUI does) can still pass it explicitly.
        String explicitRunId = p.get("runId") instanceof String s && !s.isBlank()
                ? s.trim() : null;
        String sessionId = p.get("sessionId") instanceof String s2 && !s2.isBlank()
                ? s2.trim() : null;
        if (sessionId == null) {
            AetherCodeEngine active = currentEngine();
            if (active != null && active.appState() != null) {
                String sid = active.appState().sessionId();
                if (sid != null && !sid.isBlank()) sessionId = sid;
            }
        }
        String runId = explicitRunId != null ? explicitRunId : currentRunIdFor(sessionId);

        // ★ R403: RESOLVE THE RUN'S OWNER BEFORE THE TEARDOWN ★
        //
        // The cancel has to mark WHERE the run stopped, and that point
        // belongs to the engine the run executed on. The owner is read
        // HERE — before the interrupt — because the interrupt makes the
        // worker finish, and the worker's cleanup removes the run from
        // the tracking maps. Reading the owner afterwards is a RACE:
        // when the worker was quick, the map was already empty and the
        // point was silently not marked.
        //
        // ⇒ The owner is a FACT recorded when the run started, and it
        // has to be read while the run still exists.
        AetherCodeEngine runOwner = runId == null ? null : runEngines.get(runId);

        // R400: a cancel means "stop EVERYTHING", and the auto-continue
        // (the boulder hook's 2s countdown) is part of "everything".
        //
        // This has to live HERE, in the daemon, not in the client:
        // a client that made two RPC calls (cancel, then
        // setContinuationStopped) opens a window in which the
        // countdown can fire — and the countdown's whole job is to
        // re-prompt the engine, which is exactly what the user just
        // asked us not to do.
        //
        // The flag is cleared again by the NEXT user prompt
        // (`query` resets it — see the setContinuationStopped(false)
        // call at the top of that method), so "stop" lasts until the
        // user says something, not forever.
        boolean continuationStopped = false;
        if (continuationDispatcher != null && sessionId != null) {
            // Only stop the continuation when this cancel really
            // targets THIS session. With an explicit runId that
            // belongs to another session, stopping the wrong
            // session's auto-continue would be worse than not
            // stopping it.
            boolean targetsThisSession = explicitRunId == null
                    || explicitRunId.equals(sessionRunLock.get(sessionId));
            if (targetsThisSession) {
                continuationDispatcher.setContinuationStopped(sessionId, true);
                cancelPendingContinuationCountdown(sessionId);
                continuationStopped = true;
                LOG.info("R400: cancel() stopped the auto-continue for session {}", sessionId);
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        if (runId == null) {
            out.put("cancelled", false);
            out.put("reason", "no such runId");
            if (sessionId != null) out.put("sessionId", sessionId);
            out.put("continuationStopped", continuationStopped);
            return out;
        }
        out.put("runId", runId);
        if (sessionId != null) out.put("sessionId", sessionId);
        out.put("continuationStopped", continuationStopped);
        CompletableFuture<Void> done = inFlight.get(runId);
        if (done == null) {
            out.put("cancelled", false);
            out.put("reason", "no such runId");
            return out;
        }
        // R721: hard-cancel — three layers, oldest-first.
        // (1) flip the future's cancel flag. Pre-R721 this
        //     was the entire cancel implementation, which is
        //     why 60-120s "soft" settling happened: the future
        //     flag is observed by no in-flight code path that
        //     actually exits the LLM stream consumer.
        done.cancel(true);
        // (2) interrupt the worker thread. QueryEngine's
        //     {@code tryAdvance} checks Thread.interrupted()
        //     at the top of every iteration and aborts cleanly
        //     when the flag is set. This is the "right" cancel
        //     — it lets the stream emit a final RunEnd event
        //     with a "cancelled" stop reason so the renderer's
        //     transcript shows the run ended, not errored.
        Thread t = runThreads.get(runId);
        if (t != null) {
            t.interrupt();
        }
        // (3) destroy every child process the streaming
        //     executor recorded for this run. A bash tool
        //     that forked a long-running command would
        //     otherwise leak — the LLM stream would stop
        //     reading but the child would keep running on
        //     its own thread. ProcessHandle.destroyForcibly()
        //     is the only safe kill here; it doesn't wait
        //     for the child to flush.
        java.util.List<ProcessHandle> kids = runChildren.get(runId);
        if (kids != null) {
            for (ProcessHandle ph : kids) {
                try { ph.destroyForcibly(); }
                catch (Exception ex) {
                    LOG.warn("R721: cancel({}) destroyForcibly child failed: {}",
                            runId, ex.getMessage());
                }
            }
        }
        // (4) force-stop fallback. If the worker thread is
        //     stuck in a non-interruptible call (a JNI call,
        //     a synchronized block holding a lock the future
        //     callback needs), the interrupt alone won't
        //     unstick it. After CANCEL_FORCE_MS we escalate
        //     to {@code Thread.stop()} — deprecated but
        //     exactly the "kill the run" semantics the user
        //     asked for. We log a warning when this fires
        //     so the operator knows the run didn't honour
        //     the polite cancel.
        long forceMs = CANCEL_FORCE_DEFAULT_MS;
        String env = System.getenv("AETHERCODE_R721_CANCEL_FORCE_MS");
        if (env != null && !env.isBlank()) {
            try { forceMs = Long.parseLong(env.trim()); }
            catch (NumberFormatException ignored) {}
        }
        final long finalForceMs = forceMs;
        final String capturedRunId = runId;
        final CompletableFuture<Void> capturedDone = done;
        Thread forceWatchdog = new Thread(() -> {
            try {
                Thread.sleep(finalForceMs);
            } catch (InterruptedException ie) {
                // the watchdog itself was interrupted — that
                // means the run already settled, no force-stop
                // needed.
                return;
            }
            if (capturedDone.isDone()) return;
            Thread victim = runThreads.get(capturedRunId);
            if (victim == null || victim == Thread.currentThread()) return;
            try {
                LOG.warn("R721: cancel({}) did not settle within {}ms — "
                        + "falling back to Thread.stop() (deprecated; "
                        + "the run is stuck in a non-interruptible call)",
                        capturedRunId, finalForceMs);
                // Thread.stop() throws UnsupportedOperationException
                // on JDK 25+ when the target is a virtual thread or
                // a thread holding a monitor we own; in that case
                // the next-best thing is to interrupt every thread
                // in the engine's pool. The future will be marked
                // complete by the orphan-catch finally{} once the
                // inFlight map is cleared via a watchdog of our own.
                victim.stop();
            } catch (UnsupportedOperationException uoe) {
                LOG.warn("R721: cancel({}) Thread.stop() refused by JVM "
                        + "({}); falling back to interrupt+future-complete",
                        capturedRunId, uoe.getMessage());
                capturedDone.completeExceptionally(
                        new RuntimeException("R721 hard-cancel (no Thread.stop)"));
            } catch (Exception ex) {
                LOG.warn("R721: cancel({}) force-stop failed: {}",
                        capturedRunId, ex.getMessage());
            }
        }, "aethercode-cancel-watchdog-" + capturedRunId);
        forceWatchdog.setDaemon(true);
        forceWatchdog.start();
        out.put("cancelled", true);
        out.put("forceMs", finalForceMs);
        // ★ R403: MARK WHERE THE RUN STOPPED ★
        //
        // The turn-boundary checkpoint is "the state before this turn
        // started" — but the user pressed stop because the run was
        // HALF WAY THROUGH, and the point they want is the one that
        // records the scene where it stopped.
        //
        // ★ ONLY WHEN SOMETHING WAS ACTUALLY CANCELLED ★ A cancel
        // against an already-finished run must not litter the session
        // with points the user never asked for.
        //
        // ★ THE MARKING CANNOT FAIL THE CANCEL ★ The run is already
        // being stopped; a checkpoint that cannot be written is worth a
        // warning, never an error the user has to read.
        String checkpointId = null;
        try {
            // ★ THE OWNER, NOT A RE-RESOLUTION ★ The owner was resolved
            // BEFORE the interrupt (see above) — reading it now would
            // race the run's teardown.
            AetherCodeEngine marked = runOwner;
            if (marked == null) {
                marked = resolveRpcTarget(sessionId);
            }
            if (marked != null) {
                var cp = marked.markCancelCheckpoint("cancel rpc");
                if (cp.isPresent()) checkpointId = cp.get().id();
            }
        } catch (RuntimeException cpEx) {
            LOG.warn("R403: could not mark the cancel point: {}", cpEx.getMessage());
        }
        out.put("checkpointId", checkpointId);
        return out;
    }

    /**
     * R400: the run id that currently holds a session's run slot, or
     * null when the session has no run in flight.
     *
     * <p>The map is the same one the query path writes into
     * ({@code sessionRunLock.putIfAbsent(sessionId, runId)}) and the
     * run's finally block clears
     * ({@code sessionRunLock.remove(sessionId, runId)}), so it is
     * always consistent with the {@code inFlight} map.
     */
    private String currentRunIdFor(String sessionId) {
        if (sessionId == null) return null;
        return sessionRunLock.get(sessionId);
    }

    /** cancel a running background subagent by jobId.
     *  Thin wrapper over {@link
     *  org.aethercode.tools.task.SubagentRegistry#cancel(String)}
     *  —the registry's cancel() interrupts the worker
     *  thread and flips the status, which fires a
     *  {@code subagent_event} notification the renderers
     *  consume. The response shape mirrors the registry's
     *  {@code CancelResult} so the TUI/desktop can show a
     *  different toast for "cancelled live" vs "was already
     *  finished".
     *
     *  <p>Always returns {@code ok: true} unless the params
     *  are malformed (missing or non-string jobId). The
     *  {@code cancelled} / {@code alreadyFinished} booleans
     *  carry the actual outcome. */
    public Object subagentCancel(Object params) {
        Map<String, Object> p = asMap(params);
        String jobId = stringOrThrow(p, "jobId");
        // optional `reason` field. Forwarded to the
        // registry so the cancel audit log + the
        // subagent_event notification both carry the
        // user-supplied reason. Treated as empty when
        // absent (matches the legacy-D wire shape).
        String reason = "";
        Object reasonObj = p.get("reason");
        if (reasonObj instanceof String s) {
            reason = s;
        }
        org.aethercode.tools.task.SubagentRegistry.CancelResult r =
                org.aethercode.tools.task.SubagentRegistry.instance().cancel(jobId, reason);
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("ok", true);
        out.put("jobId", jobId);
        out.put("cancelled", r.cancelled());
        out.put("alreadyFinished", r.alreadyFinished());
        return out;
    }

    /** R362 Round 3: retry a FAILED / CANCELLED
     *  background subagent by jobId. Wraps
     *  {@code SubagentRegistry.retry(jobId)} — the
     *  registry resets the job to RUNNING and
     *  restarts the per-job Watchdog. The fresh
     *  worker thread is started by the LLM
     *  {@code subagent_retry} tool (which has access
     *  to the tool-call context the RPC handler
     *  doesn't), so this RPC returns success once
     *  the registry-level retry took effect; the
     *  caller is expected to spawn the worker via
     *  the matching tool. The desktop
     *  SubagentPanel wires this RPC to its Retry
     *  button (the panel also triggers the tool
     *  via a separate channel — same as Cancel's
     *  "RPC interrupts thread + tool re-spawns"
     *  pattern).
     *
     *  <p>Response shape mirrors {@link
     *  #subagentCancel(Object)} so the renderer's
     *  toast code can use one switch on the result:
     *  <pre>
     *    { ok: true, jobId, retried, reason? }
     *  </pre>
     *  {@code reason} carries the registry's
     *  refusal message when {@code retried} is
     *  false (e.g. "job is COMPLETED"). Empty
     *  on success. */
    public Object subagentRetry(Object params) {
        Map<String, Object> p = asMap(params);
        String jobId = stringOrThrow(p, "jobId");
        org.aethercode.tools.task.SubagentRegistry.RetryResult r =
                org.aethercode.tools.task.SubagentRegistry.instance().retry(jobId);
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("ok", r.retried());
        out.put("jobId", jobId);
        out.put("retried", r.retried());
        if (!r.retried()) {
            // surface the registry's refusal reason
            // so the desktop can show "can't retry —
            // job is RUNNING" without a second
            // round-trip.
            out.put("reason", r.reason() == null ? "" : r.reason());
        }
        return out;
    }

    /** R373: per-agent dashboard snapshot for the desktop
     *  SubagentPanel "Dashboard" tab. Wraps
     *  {@code SubagentRegistry.dashboardMetrics()} (R372.4) and
     *  flattens the {@code Map<String, AgentMetric>} into a
     *  JSON-friendly list with a global rollup.
     *
     *  <p>Response shape (camelCase fields the TUI / desktop
     *  TypeScript types expect):
     *  <pre>
     *  {
     *    ok: true,
     *    asOfMs: 1737000000000,        // server time
     *    totals: {
     *      running, completed, failed, tokensTotal,
     *      agentsKnown, circuitOpen, circuitHalfOpen
     *    },
     *    agents: [
     *      { name, running, completed, failed, tokensTotal,
     *        circuitState, consecutiveFailures,
     *        breakerOpenRemainingMs, concurrencyQuota },
     *      ...
     *    ]
     *  }
     *  </pre>
     *
     *  <p>The result is a snapshot — values may shift between
     *  calls (the registry keeps ~50 finished jobs in a ring
     *  buffer, so totals reflect recent activity, not all-time
     *  history). The desktop polls this every ~1.5s while
     *  the dashboard tab is visible, no-op otherwise.
     *
     *  <p>Empty registry: {@code agents: []} and all-zero
     *  totals — never throws. The dashboard falls back to a
     *  friendly "no agents yet" state. */
    public Object subagentDashboard(Object params) {
        Map<String, org.aethercode.tools.task.SubagentRegistry.AgentMetric> raw =
                org.aethercode.tools.task.SubagentRegistry.instance().dashboardMetrics();
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("ok", true);
        out.put("asOfMs", System.currentTimeMillis());
        // global rollup so the dashboard header can show a
        // single line of "12 running / 234 done / 5 failed /
        // 1.2M tokens" without scanning the agents array.
        Map<String, Object> totals = new java.util.LinkedHashMap<>();
        int totRun = 0, totComp = 0, totFail = 0, totOpen = 0, totHalf = 0;
        long totTokens = 0L;
        for (var m : raw.values()) {
            totRun += m.running;
            totComp += m.completed;
            totFail += m.failed;
            totTokens += m.tokensTotal;
            if ("OPEN".equals(m.circuitState)) totOpen++;
            else if ("HALF_OPEN".equals(m.circuitState)) totHalf++;
        }
        totals.put("running", totRun);
        totals.put("completed", totComp);
        totals.put("failed", totFail);
        totals.put("tokensTotal", totTokens);
        totals.put("agentsKnown", raw.size());
        totals.put("circuitOpen", totOpen);
        totals.put("circuitHalfOpen", totHalf);
        out.put("totals", totals);
        // flatten to a JSON array so the TypeScript types
        // can model it as AgentMetric[] without a Map
        // adapter. Sort by agentName for stable rendering
        // (the dashboard diff check skips the full re-render
        // when the array is referentially identical, so
        // stable order is also a perf win).
        java.util.List<Map<String, Object>> agents = new java.util.ArrayList<>();
        var names = new java.util.ArrayList<>(raw.keySet());
        java.util.Collections.sort(names);
        for (String n : names) {
            var m = raw.get(n);
            Map<String, Object> row = new java.util.LinkedHashMap<>();
            row.put("name", m.agentName);
            row.put("running", m.running);
            row.put("completed", m.completed);
            row.put("failed", m.failed);
            row.put("tokensTotal", m.tokensTotal);
            row.put("circuitState", m.circuitState == null ? "CLOSED" : m.circuitState);
            row.put("consecutiveFailures", m.consecutiveFailures);
            row.put("breakerOpenRemainingMs", m.breakerOpenRemainingMs);
            row.put("concurrencyQuota", m.concurrencyQuota);
            // R375.4: token-budget context for the most
            // advanced running job. Both are 0 when no
            // running job carries a budget; the UI
            // treats 0 as "no bar to draw".
            row.put("tokensBudget", m.tokensBudget);
            row.put("tokensBudgetUsed", m.tokensBudgetUsed);
            agents.add(row);
        }
        out.put("agents", agents);
        return out;
    }

    /** R374.2: per-agent concurrency quota setter.
     *  Wraps {@code SubagentRegistry.setQuota(role, n)} —
     *  the registry's limiter then refuses any new
     *  register() calls for that role while N jobs are
     *  in flight. A non-positive {@code quota} resets to
     *  the limiter's {@code DEFAULT_QUOTA = 1}; the
     *  dashboard treats quota=0 the same as "unset"
     *  (removes the user's custom override).
     *
     *  <p>Response shape mirrors {@code subagentDashboard}'s
     *  per-agent row so the UI can re-render the card with
     *  the new quota without a second RPC:
     *  <pre>
     *  {
     *    ok: true,
     *    role: <string>,
     *    quota: <int>,           // the new effective quota
     *    previousQuota: <int>,  // the value before this call
     *    inFlight: <int>         // how many jobs of this role
     *                            // are currently running
     *  }
     *  </pre>
     *
     *  <p>Quota caps at {@code MAX_QUOTA = 32} — a
     *  user-configurable knob above 32 is almost
     *  certainly a typo (the dashboard is the only
     *  consumer and the per-card pill renders up to a
     *  2-digit number legibly). The cap is enforced
     *  silently: the dashboard asks "set quota to 100"
     *  and gets back quota=32; this avoids a second
     *  round-trip for an error the user can fix by
     *  re-typing. */
    public Object subagentSetQuota(Object params) {
        Map<String, Object> p = asMap(params);
        String role = stringOrThrow(p, "role");
        // `quota` may arrive as int or string (the
        // dashboard sends int; the JSON-RPC codec
        // accepts both). Default to 0 = reset.
        int requested = 0;
        Object q = p.get("quota");
        if (q instanceof Number n) requested = n.intValue();
        else if (q instanceof String s && !s.isBlank()) {
            try {
                requested = Integer.parseInt(s.trim());
            } catch (NumberFormatException nfe) {
                throw new IllegalArgumentException(
                        "quota must be an integer; got '" + s + "'");
            }
        }
        // R374.2: enforce the safety cap. See the Javadoc
        // above — a value > 32 is almost certainly a typo.
        int MAX = 32;
        int clamped = requested > 32 ? MAX : Math.max(requested, 0);
        org.aethercode.tools.task.SubagentRegistry reg =
                org.aethercode.tools.task.SubagentRegistry.instance();
        // snapshot the current quota first so we can echo
        // the previous value back to the UI after the
        // setQuota call (which itself is void — the
        // limiter doesn't carry history).
        int previous = reg.quotaFor(role);
        reg.setQuota(role, clamped <= 0
                ? org.aethercode.tools.task.SubagentConcurrencyLimiter.DEFAULT_QUOTA
                : clamped);
        org.aethercode.tools.task.SubagentConcurrencyLimiter.Snapshot snap =
                reg.concurrencyLimiter().snapshot(role);
        // R375.2: persist the full override set so the
        // user's choice survives daemon restarts. The
        // store writes a sibling agents.yaml.tmp and
        // renames atomically; a failed save is logged but
        // does NOT roll back the in-memory update — a
        // quota that survives in memory but not on disk
        // is still better than the user clicking the
        // button and getting an error.
        try {
            new org.aethercode.tools.task.AgentQuotaStore(
                    org.aethercode.tasks.supervisor.SupervisorHome.dir()
                            .resolve(org.aethercode.tools.task.AgentQuotaStore.DEFAULT_FILE_NAME),
                    reg).save(reg.allQuotas());
        } catch (RuntimeException persistEx) {
            org.slf4j.LoggerFactory.getLogger(AetherCodeMethods.class)
                    .warn("R375.2: quota persistence save failed ({}) — in-memory quota is set but not persisted",
                            persistEx.getMessage());
        }
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("ok", true);
        out.put("role", role);
        out.put("quota", clamped <= 0
                ? org.aethercode.tools.task.SubagentConcurrencyLimiter.DEFAULT_QUOTA
                : clamped);
        out.put("previousQuota", previous);
        out.put("inFlight", snap.inFlight());
        return out;
    }

    /** R374.3: clear the circuit breaker for a single
     *  agent. Wired to the dashboard's "Reset circuit"
     *  button (visible only when the chip is OPEN or
     *  HALF_OPEN). The user has fixed the underlying
     *  cause and wants to skip the 60s cooldown.
     *
     *  <p>Returns:
     *  <pre>
     *  {
     *    ok: true,
     *    role,
     *    cleared: boolean  // false if the role had no
     *                       // slot to clear (unknown
     *                       // agent — the dashboard
     *                       // treats this as "nothing
     *                       // to do, no error")
     *  }
     *  </pre>
     *
     *  <p>Note: this DOES NOT clear the dashboard's
     *  consecutiveFailures counter for the in-flight
     *  counter (the dashboard derives that from
     *  recent jobs, not the breaker state). The
     *  user-facing message is "✓ circuit reset" plus a
     *  polling-flash refresh. */
    public Object subagentResetCircuit(Object params) {
        Map<String, Object> p = asMap(params);
        String role = stringOrThrow(p, "role");
        org.aethercode.tools.task.SubagentRegistry reg =
                org.aethercode.tools.task.SubagentRegistry.instance();
        boolean cleared = reg.resetCircuit(role);
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("ok", true);
        out.put("role", role);
        out.put("cleared", cleared);
        return out;
    }

    /** R375.1: clear every tripped circuit breaker.
     *  Wired to the dashboard header's "Reset all
     *  circuits" button — fleet-wide recovery after
     *  a bad deploy tripped multiple breakers at
     *  once. The params are ignored; the call is a
     *  blanket "wipe all OPEN/HALF_OPEN slots" with
     *  no per-role filtering. Returns:
     *  <pre>
     *  {
     *    ok: true,
     *    cleared: int   // the number of slots wiped
     *                    // (0 = no breakers were tripped,
     *                    // still ok — the button should
     *                    // have been hidden in that case)
     *  }
     *  </pre>
     *
     *  <p>The cleared count is for the toast — the
     *  next dashboard poll will see the global
     *  totals.circuitOpen + totals.circuitHalfOpen
     *  drop to 0 regardless. */
    public Object subagentResetAllCircuits(Object params) {
        org.aethercode.tools.task.SubagentRegistry reg =
                org.aethercode.tools.task.SubagentRegistry.instance();
        int cleared = reg.resetAllCircuits();
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("ok", true);
        out.put("cleared", cleared);
        return out;
    }

    public Object listSessions(Object params) {
        // when a SessionStore is wired (the default for the
        // daemon and the CLI), list the persisted sessions. Each
        // entry maps to the wire format the desktop expects:
        //   { id, name?, cwd, lastUsedAt (ms epoch), messageCount, createdAt? }
        // `name` is left undefined so the desktop falls back to
        // "Session <id-tail>" (matches R88's rendering). Falls
        // back to the legacy empty list when no store is wired.
        // parse the params for `limit` (cap on rows) and
        // `withPreview` (whether to extract a preview text from
        // the first user message — a per-file IO cost that the
        // TUI's session picker wants to render session titles).
        // also surface the session's bound cwd (read from
        // the memory store, which tracks session→cwd via
        // switchProject + createSession) so the LeftPanel can
        // group sessions under their project folder.
        Map<String, Object> p = asMap(params);
        int limit = 50; // sane default
        Object l = p.get("limit");
        if (l instanceof Number n && n.intValue() > 0 && n.intValue() <= 500) {
            limit = n.intValue();
        }
        // R266-desktop-session-title (2026-09-13): withPreview
        // now defaults to TRUE. Prior round the default was
        // false (legacy wire format from R198). The desktop
        // LeftPanel's SessionListRow renders session title as
        //   s.title -> s.preview -> "新会话"
        // and the user reported "task finished, left panel
        // still says '新会话'" — the desktop was calling
        // `listSessions()` without `withPreview` so the preview
        // field came back empty for sessions that had a
        // transcript. Defaulting withPreview to true means the
        // TUI's first paint shows the first user prompt as the
        // title without each call site having to remember the
        // opt-in. Cost is ~one 4 KB JSONL read per row (the
        // SessionStore's `list()` already returned a size
        // summary); for a typical 10-50 sessions this is well
        // under 1 ms on a warm page cache.
        boolean withPreview = !Boolean.FALSE.equals(p.get("withPreview"));
        // R710: trashed filter. Default false → list ACTIVE
        // sessions only. Pass trashed=true to enumerate the
        // Trash tab / `ac session trash --list` (sorted by
        // trashed_at DESC, not last_used_at).
        boolean trashedOnly = Boolean.TRUE.equals(p.get("trashed"));
        var store = engine.sessionStore();
        if (store == null) {
            return Map.of("sessions", List.of(), "current", engine.appState().sessionId());
        }
        try {
            List<org.aethercode.core.transcript.SessionStore.SessionInfo> raw =
                    trashedOnly ? store.listTrashed() : store.list();
            List<Map<String, Object>> out = new ArrayList<>(Math.min(raw.size(), limit));
            int count = 0;
            for (var info : raw) {
                if (count++ >= limit) break;
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", info.id());
                m.put("lastUsedAt", info.lastModified());
                m.put("sizeBytes", info.sizeBytes());
                // R710: surface trashed_at so the desktop's
                // Trash tab can render "trashed 3 days ago"
                // without a follow-up RPC. Zero for active rows
                // (matches the SessionInfo.isTrashed() predicate).
                m.put("trashedAt", info.trashedAt());
                // R390: the REAL message count, from the SQLite
                // index. The old value was `sizeBytes / 800` — a
                // GUESS that over-reported a long session by ~4x
                // (the user's 16 MB transcript reported "18145
                // msg" while the index knew 4783). The index has
                // counted every append since R361; the guess was a
                // leftover from before the counter existed.
                long realCount = info.messageCount();
                if (realCount > 0) {
                    m.put("messageCount", (int) realCount);
                } else {
                    // Legacy / migrated rows carry no counter — fall
                    // back to the size proxy rather than showing 0.
                    m.put("messageCount", Math.max(1, (int) (info.sizeBytes() / 800L)));
                }
                // legacy: pull the session's bound cwd.
                //
                // Two sources, in priority order:
                //
                //   1. The per-session `.cwd` sidecar file
                //      (`<sessions-dir>/<id>.cwd`). Written
                //      by `AetherCodeEngine.createSession(cwd)`
                //      and `AetherCodeEngine.setCwd(cwd)` —
                //      so it's always present for any session
                //      that ever had a cwd bound. This is the
                //      PRIMARY source because the sidecar lives
                //      in the SAME directory as the session's
                //      JSONL file, so it can't disagree with
                //      where the session was actually written.
                //
                //   2. The memory store's session_info table.
                //      R201 added the write side (createSession
                //      calls upsertSession) but the table only
                //      has rows for sessions created AFTER the
                //      upgrade — every legacy session in the
                //      store is missing. We keep the memory
                //      store as a fallback for completeness
                //      (e.g. a session imported from another
                //      daemon that wrote the row but not the
                //      sidecar) but we never trust it as the
                //      sole source.
                //
                // Without the sidecar path, the desktop's
                // LeftPanel would show "0 sessions" because
                // every legacy session has no memory-store
                // row, and ProjectGroupList groups nothing.
                //
                // R704 cwd resolution order:
                //   1. {@code info.cwd()} from the
                //      per-daemon SessionStore. This is the
                //      PRIMARY source — it's updated on every
                //      message append and every setCwd, and
                //      it lives in the same directory as the
                //      session's JSONL file so it cannot
                //      disagree with where the session was
                //      actually written. pre-R704 this was
                //      populated from the SessionStoreSqlite
                //      metadata but never exposed on the
                //      SessionInfo record, so listSessions
                //      had to fall through to the SHARED
                //      memory store — and that store is
                //      stale across daemons (every daemon has
                //      a "default" session, and the last
                //      writer's cwd wins for the shared
                //      table). The user-reported symptom was
                //      "new session in cwd=abc_5 still
                //      grouped under AetherCode" because
                //      listSessions returned default.cwd =
                //      AetherCode (the last memory-store
                //      update was from a previous daemon).
                //   2. The per-session `.cwd` sidecar file
                //      (<sessions-dir>/<id>.cwd). This is the
                //      legacy pre-R361 path — every fresh
                //      session writes a sidecar on its first
                //      createSession(cwd) / setCwd(cwd)
                //      call. We keep it as a fallback for
                //      sessions whose SessionStore SQLite
                //      row was created without a cwd (the
                //      disk-scan fallback path, or a
                //      migration from a much older build).
                //   3. The shared memory store's
                //      session_info.cwd. PRE-R704 this was
                //      the primary source. R704 demotes it
                //      to last-resort because it's stale
                //      across daemons (see above). We still
                //      keep it as a final fallback so a
                //      session imported from another daemon
                //      — one that wrote the memory store but
                //      not the per-daemon SessionStore —
                //      still surfaces a cwd. Without this,
                //      the desktop's LeftPanel would group
                //      such sessions under "未关联项目" (the
                //      unlinked bucket) and lose the user's
                //      mental model.
                String cwd = null;
                if (info.cwd() != null && !info.cwd().isBlank()) {
                    cwd = info.cwd();
                } else {
                    java.nio.file.Path sidecar = info.file() != null
                            ? info.file().getParent().resolve(info.id() + ".cwd")
                            : null;
                    if (sidecar != null && java.nio.file.Files.exists(sidecar)) {
                        try {
                            String content = java.nio.file.Files.readString(sidecar).trim();
                            if (!content.isEmpty()) cwd = content;
                        } catch (Exception ignore) { /* fall through to memory store */ }
                    }
                    if (cwd == null && memoryStore != null) {
                        org.aethercode.memory.SessionMemoryStore.SessionInfo ms =
                                memoryStore.sessionStore().getSession(info.id());
                        if (ms != null && ms.cwd() != null && !ms.cwd().isBlank()) {
                            cwd = ms.cwd();
                        }
                    }
                }
                if (cwd != null) {
                    m.put("cwd", cwd);
                }
                // R388n: the repository's CURRENT BRANCH.
                //
                // The TUI's session picker already READS `gitBranch` off
                // the wire (`normalizeThreadRow` in tui.tsx) and the
                // ThreadSelector prop `showBranch` was declared for it —
                // but the daemon never sent the field, so the column
                // was structurally incapable of being non-empty.
                // Claude Code's `/resume` selector shows the branch
                // next to every row.
                //
                // ★ The branch is per-REPOSITORY, not per-session. ★
                // A dozen sessions in one repo produce a dozen rows
                // with the SAME branch, so the value is computed ONCE
                // per distinct cwd (the reader caches by git dir) —
                // never a subprocess per row.
                //
                // A session with no cwd cannot be attributed to a repo,
                // so it carries no branch. An unknown branch is an
                // ABSENT branch, not an empty-string one: the field is
                // omitted so the client can tell "no repo" from
                // "detached HEAD".
                if (cwd != null && !cwd.isBlank()) {
                    try {
                        String branch = org.aethercode.core.context.GitBranchReader
                                .branchFor(java.nio.file.Path.of(cwd));
                        if (branch != null && !branch.isBlank()) {
                            m.put("gitBranch", branch);
                        }
                    } catch (Exception branchEx) {
                        // A branch is a decoration. It must never break
                        // the session list.
                        LOG.debug("R388n: git branch lookup for {} failed: {}",
                                cwd, branchEx.getMessage());
                    }
                }
                // R390: the TITLE is a PERSISTED fact, not a value
                // re-derived from the transcript on every call.
                //
                // The order is deliberate:
                //   1. the user's own rename (`session/rename`)
                //   2. the prompt the session started from
                //      (`first_prompt`, captured by the engine when
                //       the first USER-AUTHORED message is appended)
                //   3. the transcript scan (a fallback for rows
                //      written before first_prompt was persisted)
                //
                // pre-R390 the daemon put the TRANSCRIPT-DERIVED
                // preview into `title` and threw the persisted title
                // away — so a rename was invisible, and a compacted
                // session's title became "[PostCompact re-injection]
                // The transcript was just compacted…".
                String persistedTitle = info.title();
                String firstPrompt = info.firstPrompt();
                // R393: the prompt we would hand to the title model. It
                // is `first_prompt` when the index knows it, and the
                // transcript scan when it does not (see below).
                String promptForTitle = firstPrompt;
                // optional preview extraction. The TUI
                // session picker uses this to render a one-line
                // title for each row ("Summarize README.md" /
                // "Fix Cwe252 unchecked return" / ...). A session
                // that hasn't been loaded yet (empty file)
                // returns an empty preview, which the TUI
                // renders as "Untitled session".
                //
                // R390: the scan is bounded (400 lines / 256 KB) and
                // skips the messages the ENGINE wrote in the user's
                // voice — so it cannot turn the session list into a
                // 16 MB read, and it cannot name a session after a
                // machine message.
                if (withPreview) {
                    // try the live transcript first; if
                    // it's empty (the session was just created
                    // via lazy-create and the user message
                    // hasn't been written to disk yet), fall
                    // back to session_info.first_prompt that
                    // createSession captured at the same time
                    // the user submitted the prompt. This way
                    // a brand-new session shows up with a real
                    // title in the LeftPanel — not "New Session" /
                    // "Untitled session" / `Session xxx`.
                    String preview = extractSessionPreview(info);
                    if ((preview == null || preview.isBlank()) && firstPrompt != null) {
                        preview = firstPrompt;
                    }
                    m.put("preview", preview == null ? "" : preview);
                    // R390: remember the prompt we just found.
                    //
                    // The scan above is the ONLY way to learn the
                    // first prompt of a session created before the
                    // engine started persisting it. Writing it back
                    // makes the title a PERSISTED fact from then on:
                    // it survives the next compaction (which is what
                    // destroyed it before — a compacted transcript no
                    // longer carries the original prompt), and the
                    // list stops scanning the transcript on every
                    // call.
                    //
                    // It fills an EMPTY slot only, and it touches one
                    // column — so the first prompt still wins, a
                    // rename is never overwritten, and the session's
                    // position in the list does not change.
                    if (!preview.isBlank()
                            && (firstPrompt == null || firstPrompt.isBlank())) {
                        // R393: the scan found the prompt the index did
                        // not know — that is the prompt to summarise.
                        // Set it BEFORE the write, so a failed
                        // back-fill still leaves us something to work
                        // with.
                        promptForTitle = preview;
                        try {
                            store.backfillFirstPrompt(info.id(), preview);
                        } catch (Exception bfEx) {
                            LOG.debug("R390: backfillFirstPrompt({}) failed: {}",
                                    info.id(), bfEx.getMessage());
                        }
                    }
                    // R270 (2026-09-15): also surface the most
                    // recent agent activity as `lastAgentEvent`
                    // so the desktop's session row can render
                    // a Claude Code / OpenCode style two-line
                    // summary:
                    //   [first user prompt]
                    //   → last tool call or thinking snippet
                    // We deliberately keep this opt-out-able
                    // later — for now it's bundled with
                    // `withPreview` because both share the
                    // same transcript scan and we don't want
                    // to do two passes.
                    try {
                        String lastEvent = extractLastAgentEvent(info);
                        m.put("lastAgentEvent", lastEvent == null ? "" : lastEvent);
                    } catch (Exception lastEx) {
                        // best-effort — never fail listSessions
                        // because the last-event scan errored.
                        LOG.debug("R270: extractLastAgentEvent({}) failed: {}",
                                info.id(), lastEx.getMessage());
                        m.put("lastAgentEvent", "");
                    }
                    // R266-desktop-session-title (2026-09-13):
                    // the desktop's session row gets a real title
                    // out of the box. R390 changed WHERE the title
                    // comes from: the persisted facts win, and the
                    // transcript scan is only the last resort.
                    m.put("title", firstNonBlank(persistedTitle, firstPrompt, preview));
                } else {
                    // The title is a persisted fact — it costs
                    // nothing to serve it even when the caller
                    // does not want the (expensive) transcript scan.
                    m.put("title", firstNonBlank(persistedTitle, firstPrompt, ""));
                }
                // R393: give the session a SHORT, model-written title.
                //
                // The title falls back to `first_prompt` — the user's
                // WHOLE first request — and that is what the rail used
                // to show. So when the title slot is still EMPTY and we
                // know the prompt, ask the model for a 5-15 character
                // summary in the background.
                //
                // ★ WHY THIS IS HERE ★ This is the one place that knows
                // "this session has no title" AND "this is its prompt".
                // It covers new sessions and pre-existing ones with ONE
                // path. The call is asynchronous (the model takes
                // seconds; the list must not wait), it is rate-limited
                // by the coordinator's cooldown, and it writes into the
                // EMPTY title slot only — so the user's own rename is
                // never overwritten.
                if (titleCoordinator != null
                        && sessionTitleSummariesEnabled
                        && (persistedTitle == null || persistedTitle.isBlank())) {
                    titleCoordinator.maybeSummarize(
                            info.id(), promptForTitle, false);
                }
                out.add(m);
            }
            return Map.of("sessions", out, "current", engine.appState().sessionId(),
                    "total", raw.size(), "returned", out.size());
        } catch (java.io.IOException e) {
            LOG.warn("listSessions failed: {}", e.getMessage());
            return Map.of("sessions", List.of(), "current", engine.appState().sessionId(),
                    "error", e.getMessage());
        }
    }

    /**
     * R388n: rename a session — set its display title.
     *
     * <p>Claude Code's {@code /resume} selector lets the user rename a
     * session with {@code Ctrl+R}. The TUI's {@code ThreadSelector} had
     * a {@code showBranch} prop that was never used and no rename
     * affordance at all, because the daemon had no way to accept a
     * name.
     *
     * <p>The wire shape:
     * <pre>
     *   session/rename({ id, title }) -&gt; { ok, id, title }
     * </pre>
     *
     * <p>★ The answer reports the title the STORE NOW HOLDS. ★ The
     * daemon trims the name; echoing the raw request would claim a
     * name the store does not have (R377's rule: report what the
     * server did, not what the client asked for).
     *
     * <p>★ A rename never MOVES a session. ★ Only the title column is
     * written — the session's cwd, worktree, model and first prompt
     * are untouched.
     */
    public Object sessionRename(Object params) {
        Map<String, Object> p = asMap(params);
        String id = stringOrThrow(p, "id");
        Object rawTitle = p.get("title");
        String title = rawTitle == null ? "" : String.valueOf(rawTitle).trim();
        if (title.isEmpty()) {
            // An empty title is not a name. Clearing a session's name
            // would fall back to the first prompt (the renderer's rule)
            // — which is a legitimate state, but it is not a RENAME,
            // and accepting it would make the RPC's answer ("renamed
            // to ''") a lie about what the row will show.
            return Map.of("ok", false, "id", id,
                    "error", "title must not be empty");
        }
        var store = engine.sessionStore();
        if (store == null) {
            return Map.of("ok", false, "id", id,
                    "error", "no session store is configured");
        }
        try {
            boolean updated = store.rename(id, title);
            if (!updated) {
                return Map.of("ok", false, "id", id,
                        "error", "no such session: " + id);
            }
            return Map.of("ok", true, "id", id, "title", title);
        } catch (java.io.IOException e) {
            LOG.warn("session/rename({}) failed: {}", id, e.getMessage());
            return Map.of("ok", false, "id", id, "error", e.getMessage());
        }
    }

    /**
     * R390: how far the preview scan may read into a transcript.
     *
     * <p>A session's first user prompt lives at the HEAD of the file, so
     * a small budget finds it. The budget matters for the sessions where
     * it does NOT: a compacted transcript no longer carries the original
     * prompt, so the scan runs to its limit and gives up — and that must
     * not turn into reading a 16 MB file on every {@code listSessions}.
     */
    private static final int PREVIEW_SCAN_MAX_LINES = 400;
    private static final int PREVIEW_SCAN_MAX_CHARS = 256 * 1024;

    /**
     * R390: how far back from the END of a transcript the
     * "last agent event" scan may read.
     *
     * <p>The last assistant message is always near the end, so a tail
     * read finds it without loading the whole file.
     */
    private static final int LAST_EVENT_TAIL_BYTES = 256 * 1024;

    /** extract a one-line preview from a session
     *  transcript. The transcript is JSONL; we read up to
     *  4 KB and stop at the first line whose
     *  {@code "role":"user"} entry has a non-empty
     *  {@code content[]} of {@code TextBlock} items.
     *  Returns the first 200 chars of that text, trimmed,
     *  or {@code ""} if the file is empty / malformed /
     *  has no user message yet. The extraction is
     *  deliberately cheap (no full JSON parse) — we
     *  just look for a text block in the first user
     *  line and string-trim it. A 4 KB cap keeps the
     *  cost bounded even for huge sessions.
     *
     *  <p>★ R390: the first USER-AUTHORED line, not the first
     *  user-role line. ★ The engine writes user-role messages of its
     *  own (the session anchor, the post-compact re-injection, the
     *  todo-continuation directive); picking one of those produced a
     *  session titled "[PostCompact re-injection] …". The scan is
     *  also bounded, so a compacted transcript cannot turn the session
     *  list into a 16 MB read. */
    private static String extractSessionPreview(
            org.aethercode.core.transcript.SessionStore.SessionInfo info) {
        if (info == null || info.file() == null
                || !java.nio.file.Files.exists(info.file())) {
            return "";
        }
        // R390: BOUNDED scan + skip the engine's own user-role
        // messages.
        //
        // (a) The bound. pre-R390 this read the file until it found
        //     the first user-role line. For a COMPACTED session — the
        //     original prompt is gone — that meant reading the whole
        //     transcript on every listSessions call. Measured on the
        //     live daemon: 297-455 ms with withPreview, 24-30 ms
        //     without, on a 16 MB transcript. The scan now stops at
        //     PREVIEW_SCAN_MAX_LINES / PREVIEW_SCAN_MAX_CHARS, and
        //     the persisted first_prompt covers what it cannot reach.
        //
        // (b) The skip. The first user-role line is very often a
        //     message the ENGINE wrote in the user's voice — the
        //     R719 session anchor, the post-compact re-injection, the
        //     todo-continuation directive. Showing one of those as
        //     the session's name is the "long task finishes and the
        //     session still has no name" symptom. The rule lives in
        //     ONE place (UserAuthoredText) and is shared with the
        //     engine's own capture path.
        int lines = 0;
        int chars = 0;
        try (java.io.BufferedReader br = java.nio.file.Files.newBufferedReader(
                info.file(), java.nio.charset.StandardCharsets.UTF_8)) {
            // The transcript lines look like:
            // {"id":"...","role":"user","content":[{"type":"text","text":"hi"}],...}
            // We don't need to parse the full JSON — a cheap
            // regex pulls out the first "text":"..." value
            // from any line that contains role":"user".
            String line;
            while ((line = br.readLine()) != null) {
                if (++lines > PREVIEW_SCAN_MAX_LINES) break;
                chars += line.length();
                if (chars > PREVIEW_SCAN_MAX_CHARS) break;
                if (line.isEmpty()) continue;
                if (line.length() > 4096) {
                    // first 4 KB is enough
                    line = line.substring(0, 4096);
                }
                if (!line.contains("\"role\":\"user\"")) continue;
                String text = firstTextValueOf(line);
                if (text == null || text.isBlank()) continue;
                if (!org.aethercode.core.transcript.UserAuthoredText.isUserAuthored(
                        org.aethercode.core.transcript.UserAuthoredText.metadataKindOf(line),
                        text)) {
                    // an engine-written user-role message — keep
                    // looking for the one the user actually typed.
                    continue;
                }
                // Trim and cap to 200 chars for the TUI
                // picker.
                text = text.replaceAll("\\s+", " ").trim();
                if (text.length() > 200) text = text.substring(0, 197) + "…";
                return text;
            }
        } catch (Exception ignored) {
            // best-effort preview; never fail the list
        }
        return "";
    }

    /**
     * R390: the first {@code "text":"…"} value on a raw JSONL line,
     * unescaped.
     *
     * <p>Same contract as the R388j path (find the CLOSING quote by
     * scanning, then unescape) — it used to live inline in
     * {@link #extractSessionPreview}, and it is now shared with the
     * synthetic-message check, which needs the text before it can
     * decide whether the line is the user's.
     */
    private static String firstTextValueOf(String line) {
        int textIdx = line.indexOf("\"text\"");
        if (textIdx < 0) return null;
        int colonIdx = line.indexOf(':', textIdx);
        if (colonIdx < 0) return null;
        int quoteIdx = line.indexOf('"', colonIdx + 1);
        if (quoteIdx < 0) return null;
        // R388j: find the closing quote by SCANNING, and skip the
        // ESCAPED ones.
        //
        // The naive `indexOf('"', quoteIdx + 1)` stopped at the
        // first quote of ANY kind — including the `\"` inside the
        // text. A user message of `say "hi" now` was truncated to
        // `say \`, and the session list showed a title that had been
        // cut in half.
        //
        // A JSON string ends at a quote that is NOT preceded by an
        // odd number of backslashes.
        int endQuote = findClosingQuote(line, quoteIdx + 1);
        if (endQuote < 0) return null;
        return unescapeJsonText(line.substring(quoteIdx + 1, endQuote));
    }

    /**
     * R388j — the index of the quote that CLOSES a JSON string, or
     * {@code -1} if the string is not closed on this line.
     *
     * <p>A quote preceded by an EVEN number of backslashes closes
     * the string; one preceded by an ODD number is ESCAPED and does
     * not. Counting the backslashes (rather than just looking at the
     * previous character) is what makes {@code "a\\\\"} — a string
     * whose last character is a literal backslash — close correctly.
     *
     * @param line  the raw JSON line
     * @param start the index of the first character INSIDE the string
     */
    private static int findClosingQuote(String line, int start) {
        for (int i = start; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c != '"') continue;
            int backslashes = 0;
            for (int k = i - 1; k >= 0 && line.charAt(k) == '\\'; k--) {
                backslashes++;
            }
            if (backslashes % 2 == 0) return i;
        }
        return -1;
    }

    /**
     * R388j — turn a JSON string BODY into the text it stands for.
     *
     * <p>Only the escapes a session transcript can actually contain
     * are handled: the quote, the backslash, the solidus, backspace,
     * form feed, newline, carriage return, tab, and the four-hex-digit
     * unicode escape. An unknown escape is passed through as the
     * escaped character itself, so a malformed transcript degrades
     * to readable text instead of losing the tail.
     *
     * <p>★ THE UNICODE ESCAPE IS SPELLED IN WORDS, NOT LITERALLY. ★
     * Java's lexer processes a unicode escape BEFORE the parser sees
     * the file, so a literal backslash-u in a COMMENT is a compile
     * error ("illegal unicode escape"). The same trap catches the
     * string-literal case, where it silently becomes the character
     * itself.
     */
    private static String unescapeJsonText(String raw) {
        if (raw.indexOf('\\') < 0) return raw;
        StringBuilder sb = new StringBuilder(raw.length());
        int i = 0;
        while (i < raw.length()) {
            char c = raw.charAt(i);
            if (c != '\\' || i + 1 >= raw.length()) {
                sb.append(c);
                i++;
                continue;
            }
            char n = raw.charAt(i + 1);
            switch (n) {
                case '"' -> { sb.append('"'); i += 2; }
                case '\\' -> { sb.append('\\'); i += 2; }
                case '/' -> { sb.append('/'); i += 2; }
                case 'b' -> { sb.append('\b'); i += 2; }
                case 'f' -> { sb.append('\f'); i += 2; }
                case 'n' -> { sb.append('\n'); i += 2; }
                case 'r' -> { sb.append('\r'); i += 2; }
                case 't' -> { sb.append('\t'); i += 2; }
                case 'u' -> {
                    if (i + 5 < raw.length()) {
                        try {
                            sb.append((char) Integer.parseInt(raw.substring(i + 2, i + 6), 16));
                            i += 6;
                        } catch (NumberFormatException ignored) {
                            sb.append(c);
                            i++;
                        }
                    } else {
                        sb.append(c);
                        i++;
                    }
                }
                default -> { sb.append(n); i += 2; }
            }
        }
        return sb.toString();
    }

    /** R270 (2026-09-15) — extract the most recent agent
     *  activity from a session transcript. Unlike
     *  {@link #extractSessionPreview} which scans forward to
     *  the FIRST user message, this walks the file backwards
     *  looking for the LAST assistant-role line and renders
     *  it as a one-liner:
     *
     *    tool_use block  → "file_write D:\tmp\abc_1\HeapSortTest.java"
     *    plain text      → "💭 thinking…" (first 80 chars)
     *
     *  Used by the desktop's session row so each row reads
     *  like a Claude Code / OpenCode summary — first user
     *  prompt up top, what the agent was just doing below.
     *  Transcripts are JSONL; the regex scan is bounded by a
     *  4 KB per-line cap so a giant tool input doesn't slow
     *  the list. Returns {@code ""} when the transcript has
     *  no assistant message yet (brand-new session).
     *
     *  <p>Implementation notes:
     *  <ul>
     *    <li>Iterating from the back is O(n) in the number of
     *        transcript lines, not the file size. Sessions
     *        typically have hundreds of lines max.</li>
     *    <li>We prefer {@code tool_use} over {@code text}
     *        because the user wants to know "what did the
     *        agent DO", not "what did the agent THINK".</li>
     *    <li>For the input summary we look at common key
     *        names first (file_path / path / filePath /
     *        cmd / command / url / pattern) and finally fall
     *        back to the first string field we find.</li>
     *  </ul> */
    private static String extractLastAgentEvent(
            org.aethercode.core.transcript.SessionStore.SessionInfo info) {
        if (info == null || info.file() == null
                || !java.nio.file.Files.exists(info.file())) {
            return "";
        }
        try {
            // R390: TAIL read, not a whole-file read.
            //
            // pre-R390 this called Files.readAllLines() — it loaded the
            // ENTIRE transcript into memory as a List<String> and then
            // walked it backwards. On the user's 16 MB long-running
            // session that is a 16 MB read (and a 30-60 MB heap spike)
            // on EVERY listSessions call, for a value that lives in the
            // last few lines.
            //
            // The last assistant message is always near the END, so we
            // read the last LAST_EVENT_TAIL_BYTES and scan that. The
            // cost is now proportional to the TAIL, not to the
            // transcript's age.
            java.util.List<String> lines = readTailLines(info.file(), LAST_EVENT_TAIL_BYTES);
            for (int i = lines.size() - 1; i >= 0; i--) {
                String line = lines.get(i);
                if (line == null || line.isEmpty()) continue;
                if (line.length() > 4096) line = line.substring(0, 4096);
                if (!line.contains("\"role\":\"assistant\"")) continue;

                // 1) Prefer tool_use blocks — they tell the
                //    user "what the agent just did". A single
                //    assistant message may contain BOTH text
                //    (the thinking) and tool_use (the action);
                //    we want the action.
                String toolLabel = extractFirstToolUseLabel(line);
                if (toolLabel != null && !toolLabel.isEmpty()) {
                    return capForList(toolLabel, 80);
                }

                // 2) Fall back to plain text — the assistant
                //    emitted only a thinking block, no tool.
                String text = extractFirstTextValue(line);
                if (text != null && !text.isEmpty()) {
                    return capForList(text, 80);
                }
                // 3) Empty / malformed assistant line — keep
                //    walking backwards, there might be a
                //    useful earlier message.
            }
        } catch (Exception ignored) {
            // best-effort; an unreadable transcript never
            // fails listSessions.
        }
        return "";
    }

    /**
     * R390: read the LAST {@code maxBytes} of a text file, as lines.
     *
     * <p>★ THE FIRST LINE ★ When the read starts mid-file, the first
     * chunk is usually a PARTIAL line — unless the byte just before the
     * window is a newline, in which case it is a complete line and is
     * kept. (The byte is read to decide; it is not part of the result.)
     *
     * <p>★ THE LAST LINE ★ It is KEPT even when the file does not end
     * with a newline. The file may be appended to while we read it, so
     * the last chunk can be a half-written message — but a truncated
     * JSON line simply fails the {@code "role":"assistant"} probe (or
     * yields an empty text), and the scan keeps walking backwards. A
     * transcript that legitimately has no trailing newline (every test
     * fixture writes one that way) must not lose its last message.
     */
    private static java.util.List<String> readTailLines(java.nio.file.Path file, int maxBytes)
            throws java.io.IOException {
        java.util.List<String> out = new java.util.ArrayList<>();
        long size = java.nio.file.Files.size(file);
        if (size <= 0) return out;
        long start = Math.max(0L, size - maxBytes);
        int want = (int) (size - start);
        // When the window does not start at byte 0, read ONE extra byte
        // BEFORE it: that byte tells us whether the window starts at a
        // line boundary (the byte is a newline) or mid-line (the first
        // chunk is partial and must be dropped).
        boolean aligned = true;
        byte[] buf = new byte[want];
        int read = 0;
        try (java.nio.channels.FileChannel ch =
                     java.nio.channels.FileChannel.open(file, java.nio.file.StandardOpenOption.READ)) {
            java.nio.ByteBuffer bb;
            long pos;
            int skip;
            if (start > 0) {
                bb = java.nio.ByteBuffer.allocate(want + 1);
                pos = start - 1;
                skip = 1;
            } else {
                bb = java.nio.ByteBuffer.allocate(want);
                pos = 0;
                skip = 0;
            }
            while (bb.hasRemaining()) {
                int n = ch.read(bb, pos);
                if (n <= 0) break;
                pos += n;
            }
            read = bb.position();
            if (skip == 1) {
                aligned = read > 0 && bb.array()[0] == '\n';
                if (read > 1) {
                    System.arraycopy(bb.array(), 1, buf, 0, Math.min(want, read - 1));
                    read = Math.min(want, read - 1);
                } else {
                    read = 0;
                }
            } else {
                System.arraycopy(bb.array(), 0, buf, 0, read);
            }
        }
        if (read < want) {
            // the file shrank under us — use what we got.
            byte[] shrunk = new byte[read];
            System.arraycopy(buf, 0, shrunk, 0, read);
            buf = shrunk;
        }
        String text = new String(buf, java.nio.charset.StandardCharsets.UTF_8);
        String[] parts = text.split("\n", -1);
        int from = 0;
        // A partial FIRST line (the window started mid-line) is not a line.
        if (!aligned && parts.length > 0) from = 1;
        for (int i = from; i < parts.length; i++) {
            out.add(parts[i]);
        }
        return out;
    }

    /** Find the first {@code tool_use} block in a line and
     *  render it as {@code "<tool_name> <first string arg>"}.
     *  Returns {@code null} when no tool_use is present. */
    private static String extractFirstToolUseLabel(String line) {
        // Cheap probe: look for the "type":"tool_use" marker
        // and grab the following "name" + "input" fields. We
        // accept either ordering since wire format sometimes
        // emits name before input, sometimes interleaved.
        int toolUseIdx = line.indexOf("\"type\":\"tool_use\"");
        if (toolUseIdx < 0) return null;

        // Find the "name" string. Tool names like file_read
        // sit adjacent to the tool_use marker in practice,
        // so a forward search from toolUseIdx is enough.
        int nameKey = line.indexOf("\"name\"", toolUseIdx);
        if (nameKey < 0) return null;
        String toolName = readQuotedValue(line, nameKey);
        if (toolName.isEmpty()) return null;

        // Find the first string value inside the SAME
        // tool_use block's "input" object. We bound the
        // search to the next "type":"tool_use" (or end of
        // line) so we don't bleed across blocks.
        int inputKey = line.indexOf("\"input\"", toolUseIdx);
        if (inputKey < 0) {
            return toolName;
        }
        int inputEnd = line.indexOf("\"type\":\"tool_use\"", inputKey + 1);
        if (inputEnd < 0) inputEnd = line.length();
        String inputSlice = line.substring(inputKey, inputEnd);
        String inputSummary = extractFirstStringField(inputSlice);
        return inputSummary.isEmpty() ? toolName : (toolName + " " + inputSummary);
    }

    /** Pull a string field's first value from a JSON object
     *  slice. Prefers well-known short keys (file_path / path
     *  / filePath / command / url / pattern) so the result
     *  is human-readable; falls back to the first string-typed
     *  field we find. */
    private static String extractFirstStringField(String slice) {
        String[] preferred = {"file_path", "path", "filePath",
                "command", "cmd", "url", "pattern", "query",
                "prompt", "name", "target", "destination"};
        for (String key : preferred) {
            int idx = slice.indexOf("\"" + key + "\"");
            if (idx >= 0) {
                String v = readQuotedValue(slice, idx);
                if (!v.isEmpty()) return trimToPathTail(v);
            }
        }
        // Fall back: first string-shaped field anywhere.
        int i = 0;
        while (i < slice.length()) {
            int key = slice.indexOf('"', i);
            if (key < 0) break;
            int keyEnd = slice.indexOf('"', key + 1);
            if (keyEnd < 0) break;
            int colon = slice.indexOf(':', keyEnd + 1);
            if (colon < 0) break;
            // skip whitespace
            int p = colon + 1;
            while (p < slice.length() && Character.isWhitespace(slice.charAt(p))) p++;
            if (p >= slice.length() || slice.charAt(p) != '"') {
                i = keyEnd + 1;
                continue;
            }
            String v = readQuotedValue(slice, key);
            if (!v.isEmpty()) return trimToPathTail(v);
            i = keyEnd + 1;
        }
        return "";
    }

    /** Read the value of a JSON string field whose KEY
     *  starts at {@code keyStart}. Returns "" if the key is
     *  malformed or the value isn't a string. */
    private static String readQuotedValue(String s, int keyStart) {
        int colon = s.indexOf(':', keyStart);
        if (colon < 0) return "";
        int p = colon + 1;
        while (p < s.length() && Character.isWhitespace(s.charAt(p))) p++;
        if (p >= s.length() || s.charAt(p) != '"') return "";
        int q1 = p + 1;
        int q2 = q1;
        while (q2 < s.length()) {
            char c = s.charAt(q2);
            if (c == '\\' && q2 + 1 < s.length()) { q2 += 2; continue; }
            if (c == '"') break;
            q2++;
        }
        if (q2 >= s.length()) return "";
        return s.substring(q1, q2).replaceAll("\\s+", " ").trim();
    }

    /** Same as {@link #readQuotedValue} but specifically for
     *  a {@code "text"} field — returns the first 80-char
     *  window of any text block (used for thinking-only
     *  assistant messages). */
    private static String extractFirstTextValue(String line) {
        int textIdx = line.indexOf("\"text\"");
        if (textIdx < 0) return null;
        return readQuotedValue(line, textIdx);
    }

    /** Strip a Windows / POSIX path down to the tail so
     *  "file_write D:\tmp\abc_1\src\...\HeapSortTest.java"
     *  reads as "file_write HeapSortTest.java" without
     *  losing information. Falls back to the original on
     *  weird inputs. */
    private static String trimToPathTail(String s) {
        if (s.isEmpty()) return s;
        // Replace Windows backslashes so split-by-separator
        // works on both platforms.
        String norm = s.replace('\\', '/');
        int lastSlash = norm.lastIndexOf('/');
        String tail = lastSlash < 0 ? s : s.substring(lastSlash + 1);
        return tail.isEmpty() ? s : tail;
    }

    /** Cap a one-line summary to {@code max} chars with an
     *  ellipsis. Used by both {@link #extractSessionPreview}
     *  and {@link #extractLastAgentEvent}; duplicated here to
     *  avoid leaking the cap choice into a shared helper. */
    private static String capForList(String s, int max) {
        if (s == null) return "";
        s = s.replaceAll("\\s+", " ").trim();
        if (s.length() <= max) return s;
        return s.substring(0, Math.max(0, max - 1)) + "…";
    }

    /**
     * R390: the first of the candidates that is actually usable.
     *
     * <p>Used to resolve a session's title from its three sources in a
     * fixed order (the user's rename → the first prompt → the
     * transcript scan). A blank string counts as absent — an empty
     * rename must not mask a real first prompt.
     */
    private static String firstNonBlank(String... candidates) {
        for (String c : candidates) {
            if (c != null && !c.isBlank()) return c;
        }
        return "";
    }

    @SuppressWarnings("unchecked")
    public Object loadSession(Object params) {
        Map<String, Object> p = asMap(params);
        String sessionId = stringOrThrow(p, "sessionId");
        // real implementation —calls
        // engine.loadSession(id) which swaps the in-memory
        // transcript for the on-disk file. Returns the loaded
        // message count so the desktop can decide whether to
        // hydrate localStorage with the same messages.
        try {
            var t = engine.loadSession(sessionId);
            // R268e (2026-09-15): pre-populate the write-existing-
            // file guard's readBySession map from the freshly-
            // loaded transcript. Without this, a daemon restart
            // wipes the in-memory "paths the model has read"
            // cache, and the LLM hits "blocked by pre-hook" the
            // moment it tries to update any file it had previously
            // written or edited in the same session (the user-
            // visible symptom is silent retry-loops on file_write
            // immediately after desktop reconnect). The transcript
            // itself records every file_write / file_edit this
            // session ever did, so we replay those paths into the
            // guard. file_read paths are also included because
            // reading + writing the same path is the canonical
            // model loop and we want both arms of it to be pre-
            // approved.
            try {
                prePopulateWriteGuardFromTranscript(sessionId, t);
            } catch (Exception guardEx) {
                // best-effort — a failed pre-populate is strictly
                // worse UX (LLM gets blocked once, retries with
                // mode="overwrite") but never a correctness bug.
                LOG.warn("R268e: prePopulateWriteGuard failed: {}",
                        guardEx.getMessage());
            }
            return Map.of("ok", true, "sessionId", sessionId,
                    "messageCount", t.messages().size());
        } catch (UnsupportedOperationException e) {
            throw new JsonRpcProtocolException(
                    "loadSession unavailable: SessionStore is not wired",
                    JsonRpcError.of(JsonRpcError.ENGINE_ERROR,
                            "loadSession requires SessionStore; the daemon must be started with a sessions dir"));
        } catch (java.io.IOException e) {
            throw new JsonRpcProtocolException(
                    "loadSession failed: " + e.getMessage(),
                    JsonRpcError.of(JsonRpcError.ENGINE_ERROR, e.getMessage()));
        }
    }

    /**
     * R268e (2026-09-15): replay every {@code file_read} /
     * {@code file_write} / {@code file_edit} tool call from
     * the freshly-loaded transcript into the
     * {@link org.aethercode.hooks.builtin.WriteExistingFileGuardHook}'s
     * {@code readBySession} map, so the guard doesn't trap
     * the LLM with "blocked by pre-hook" on the next
     * update of a file the session had previously touched.
     *
     * <p>Walks every {@link org.aethercode.core.message.Message}
     * in {@code t.messages()}, drills into each
     * {@link org.aethercode.core.message.ContentBlock.ToolUseBlock},
     * and extracts the path field for the three file-mutating
     * tools. Other tools (bash, glob, grep, …) are skipped
     * because they don't update disk state. No-op when the
     * write guard isn't registered (legacy engines, test
     * fixtures) or when the engine exposes no hooks.
     */
    private void prePopulateWriteGuardFromTranscript(
            String sessionId,
            org.aethercode.core.transcript.Transcript t) {
        // pull every ToolUseBlock from the loaded transcript.
        java.util.List<String> paths = new java.util.ArrayList<>();
        if (t != null) {
            for (org.aethercode.core.message.Message m : t.messages()) {
                if (m == null || m.content() == null) continue;
                for (org.aethercode.core.message.ContentBlock b : m.content()) {
                    if (!(b instanceof org.aethercode.core.message.ContentBlock.ToolUseBlock tu))
                        continue;
                    String name = tu.name();
                    if (!"file_read".equals(name)
                            && !"file_write".equals(name)
                            && !"file_edit".equals(name)) continue;
                    if (tu.input() == null) continue;
                    Object p = tu.input().get("file_path");
                    if (p == null) p = tu.input().get("path");
                    if (p == null) p = tu.input().get("filePath");
                    if (p == null) continue;
                    String s = p.toString();
                    if (!s.isBlank()) paths.add(s);
                }
            }
        }
        if (paths.isEmpty()) return;
        // find the WriteExistingFileGuardHook in the engine's
        // hook registry. The class-keyed dedup in
        // AetherCodeEngine.Builder.registerBuiltinHookIfAbsent
        // means there's exactly one instance per engine.
        org.aethercode.hooks.HookRegistry reg = engine.hookRegistry();
        if (reg == null) return;
        for (org.aethercode.hooks.Hook h : reg.snapshot()) {
            if (h instanceof org.aethercode.hooks.builtin.WriteExistingFileGuardHook guard) {
                guard.prePopulateFromSession(sessionId, paths);
                return;
            }
        }
    }

    /**
     * R419j: resolve a worktree NAME to the path a session should
     * bind to.
     *
     * <p>★ THE NAME IS NOT A PATH ★ the desktop sends
     * {@code createEngine({worktree: "<name>"})} — the name it got
     * back from {@code listWorktrees}. Turning it into a directory
     * is the protocol layer's job, because the protocol layer is
     * what owns the {@link org.aethercode.sdk.WorktreeManager}.
     *
     * <p>Resolution order:
     * <ol>
     *   <li>a worktree the manager knows (created via
     *       {@code addWorktree});</li>
     *   <li>a worktree git already has ({@code git worktree list
     *       --porcelain});</li>
     *   <li>neither ⇒ create a stub directory under the worktree
     *       root, so the session still gets a valid cwd. Real git
     *       isolation needs the user to call {@code addWorktree}
     *       with a source repo first.</li>
     * </ol>
     *
     * @return the absolute path of the worktree, or {@code null} when
     *         {@code worktree} is blank
     */
    private String resolveWorktreeCwd(String worktree) {
        if (worktree == null || worktree.isBlank()) return null;
        org.aethercode.sdk.WorktreeManager.WorktreeState wt =
                worktreeManager.getWorktree(worktree);
        if (wt != null) {
            return wt.path().toString();
        }
        for (var s2 : worktreeManager.listGitWorktrees()) {
            if (worktree.equals(s2.name())) {
                return s2.path().toString();
            }
        }
        org.aethercode.sdk.WorktreeManager.WorktreeState created =
                worktreeManager.addWorktree(worktree);
        return created.path().toString();
    }

    /** mint a new session, start an empty transcript in
     *  the store, AND switch the engine to it. Returns the
     *  new session id and message count. The desktop's
     *  `createNewSession` action calls this; the previous
     *  design had the caller call `loadSession` separately,
     *  but that exposed a window where the in-memory
     *  transcript was out of sync with the on-disk file.
     *  Doing it as a single RPC keeps the engine and store
     *  consistent. */
    @SuppressWarnings("unchecked")
    public Object createSession(Object params) {
        Map<String, Object> p = asMap(params);
        // legacy .1: optional per-session cwd. legacy-M
        // callers (TUI before this R) pass no cwd and
        // get the daemon's default. The new TUI
        // (post-M) passes {sessionId, cwd} to
        // create a session bound to a specific project.
        String cwd = null;
        if (p.get("cwd") instanceof String s && !s.isBlank()) {
            cwd = s;
        }
        // optional firstPrompt. The desktop's
        // lazy-create flow calls createSession at the
        // moment the user submits their first prompt, so
        // the session row gets a real title from the
        // first line instead of showing up as
        // "Untitled session" / "New Session" until the
        // transcript is back-filled. Persisted to
        // session_info.first_prompt; surfaced via
        // listSessions as `preview` (or as a fallback
        // when extractSessionPreview can't read a
        // user-role line from the empty transcript).
        // Capped at 200 chars to keep the DB row small
        // and the eventual UI title manageable.
        String firstPrompt = null;
        if (p.get("firstPrompt") instanceof String s && !s.isBlank()) {
            firstPrompt = s.length() > 200 ? s.substring(0, 200) : s;
        }
        // optional per-session worktree. The
        // daemon resolves the worktree's path via
        // the WorktreeManager and switches the
        // engine's cwd to it. Mutually exclusive with
        // cwd (the SessionSpec contract).
        String worktree = null;
        if (p.get("worktree") instanceof String s && !s.isBlank()) {
            worktree = s;
        }
        if (cwd != null && worktree != null) {
            throw new JsonRpcProtocolException(
                    "createSession: cwd and worktree are mutually exclusive",
                    JsonRpcError.of(JsonRpcError.INVALID_PARAMS,
                            "specify exactly one of cwd / worktree"));
        }
        try {
            // resolve the worktree path
            // before creating the session. If the
            // worktree doesn't exist (e.g. the
            // user is asking for an existing one
            // that the daemon already created via
            // addWorktree), we use its path; if
            // not, we create a fresh stub
            // directory at the worktree root so
            // the session has a valid cwd to bind
            // to.
            String resolvedCwd = cwd;
            if (worktree != null) {
                resolvedCwd = resolveWorktreeCwd(worktree);
            }
            String newId = engine.createSession(resolvedCwd);
            // Switch to the new session immediately so the
            // engine's currentTranscript / appState.transcript
            // are coherent with the on-disk file. The two-step
            // pattern (create then load) leaves a brief window
            // where the engine is on the OLD session's
            // transcript but the store has the NEW file.
            var t = engine.loadSession(newId);
            // when the new session is
            // bound to a worktree, also update
            // the engine's active cwd so the
            // model sees the worktree's files
            // (not the daemon's cwd). The
            // setCwd call is idempotent and
            // fans out the new cwd to the TUI
            // via the existing transcript_push
            // listener.
            if (resolvedCwd != null && !resolvedCwd.isBlank()) {
                try {
                    engine.setCwd(java.nio.file.Path.of(resolvedCwd));
                } catch (Exception cwdEx) {
                    LOG.warn("R152a: setCwd({}) failed: {}",
                            resolvedCwd, cwdEx.getMessage());
                }
            }
            // persist the (sessionId → cwd) binding to the
            // memory store so listSessions can surface cwd for
            // every row. legacy, switchProject wrote the
            // binding (so sessions created via the old
            // switchProject path had cwd), but the createSession
            // RPC did NOT — the engine's cwd was set but the
            // SQLite session_info table stayed empty. The
            // desktop's LeftPanel then grouped all sessions
            // under "Unlinked Project" because the lookup missed, and
            // the session list (R200 #5) looked empty. Writing
            // the row here closes the gap. The row is
            // idempotent: upsertSession is a no-op if the
            // session already has cwd recorded.
            if (memoryStore != null && resolvedCwd != null && !resolvedCwd.isBlank()) {
                try {
                    // pass the user-supplied firstPrompt
                    // through to the session_info row. The legacy version
                    // this was always null; the desktop's lazy
                    // create flow now hands the first user
                    // prompt to createSession, so the session
                    // shows up with a real title instead of
                    // "New Session" until the first transcript line
                    // is written.
                    memoryStore.sessionStore().upsertSession(
                            newId, resolvedCwd, firstPrompt);
                } catch (Exception msEx) {
                    LOG.warn("R201: upsertSession({}) failed: {}",
                            newId, msEx.getMessage());
                }
            }
            // R390: write the first prompt to the SessionStore's OWN
            // SQLite index too.
            //
            // The memory store's `session_info` row is a SECOND copy
            // of the same fact, and it is SHARED across daemons — so
            // it is stale by construction (every daemon has a
            // "default" session and the last writer wins). The
            // per-daemon SessionStore is the authoritative index, and
            // it is what listSessions reads. Without this write the
            // first prompt only reached the shared copy, so a
            // session created through this RPC had no title until its
            // first message landed.
            try {
                var store = engine.sessionStore();
                if (store != null && firstPrompt != null && !firstPrompt.isBlank()) {
                    store.touch(newId, resolvedCwd, null, null, firstPrompt, null, 0);
                }
            } catch (Exception stEx) {
                LOG.warn("R390: SessionStore.touch({}) failed: {}",
                        newId, stEx.getMessage());
            }
            // R388b: the response carries the ISOLATION
            // VERDICT for the worktree this session is
            // bound to. Pre-R388b, `createSession({
            // worktree: "x"})` would silently fall back
            // to a plain directory when no source repo
            // was configured — and the response looked
            // exactly like a successful, isolated
            // session. The client had no way to know
            // that "the session is in a worktree" and
            // "the session is in a git-isolated worktree"
            // were different claims.
            //
            // `isolated` is only meaningful when a
            // worktree was requested at all; a session
            // bound to a plain cwd is not "degraded",
            // it is just a normal session — so it
            // reports isolated=true (there is nothing
            // to degrade) with no reason.
            boolean isolated = true;
            String isolationReason = null;
            if (worktree != null) {
                org.aethercode.sdk.WorktreeManager.WorktreeState bound =
                        worktreeManager.getWorktree(worktree);
                if (bound != null) {
                    isolated = bound.isolated();
                    isolationReason = bound.reason();
                } else {
                    // The worktree was found on the git
                    // side (or auto-created above) but
                    // is not in the manager's registry.
                    // Ask git whether it is real.
                    isolated = worktreeManager.isolationAvailable();
                    if (!isolated) {
                        isolationReason = worktreeManager.isolationUnavailableReason();
                    }
                }
            }
            Map<String, Object> resp = new java.util.LinkedHashMap<>();
            resp.put("ok", true);
            resp.put("sessionId", newId);
            resp.put("cwd", resolvedCwd == null ? "" : resolvedCwd);
            resp.put("worktree", worktree == null ? "" : worktree);
            resp.put("messageCount", t.messages().size());
            resp.put("active", newId);
            resp.put("isolated", isolated);
            if (isolationReason != null) {
                resp.put("reason", isolationReason);
            }
            return resp;
        } catch (UnsupportedOperationException e) {
            throw new JsonRpcProtocolException(
                    "createSession unavailable: SessionStore is not wired",
                    JsonRpcError.of(JsonRpcError.ENGINE_ERROR, e.getMessage()));
        } catch (java.io.IOException e) {
            throw new JsonRpcProtocolException(
                    "createSession failed: " + e.getMessage(),
                    JsonRpcError.of(JsonRpcError.ENGINE_ERROR, e.getMessage()));
        }
    }

    /** remove a session file from the store. Refuses to
     *  delete the active session (the user must load another
     *  one first). Returns whether the file was actually
     *  removed. */
    @SuppressWarnings("unchecked")
    public Object deleteSession(Object params) {
        Map<String, Object> p = asMap(params);
        String sessionId = stringOrThrow(p, "sessionId");
        try {
            boolean removed = engine.deleteSession(sessionId);
            return Map.of("ok", true, "sessionId", sessionId, "removed", removed);
        } catch (UnsupportedOperationException e) {
            throw new JsonRpcProtocolException(
                    "deleteSession unavailable: SessionStore is not wired",
                    JsonRpcError.of(JsonRpcError.ENGINE_ERROR, e.getMessage()));
        } catch (IllegalStateException e) {
            throw new JsonRpcProtocolException(
                    "deleteSession refused: " + e.getMessage(),
                    JsonRpcError.of(JsonRpcError.ENGINE_ERROR, e.getMessage()));
        } catch (java.io.IOException e) {
            throw new JsonRpcProtocolException(
                    "deleteSession failed: " + e.getMessage(),
                    JsonRpcError.of(JsonRpcError.ENGINE_ERROR, e.getMessage()));
        }
    }

    // ------------------------------------------------------------------
    // R710: Trash (soft-delete) — list, soft-delete, restore, empty
    // ------------------------------------------------------------------
    //
    // Three sub-actions on one RPC (per SessionTrashParams
    // schema):
    //
    //   { empty: true }                    → emptyTrash() (irreversible)
    //   { restoreId: "<id>" }              → restore(id) (clear trashed_at)
    //   { list: true, limit?, offset? }    → listTrashed()
    //   { }                                → return count for the
    //                                        "12 items" badge
    //
    // Restore is also exposed as its own RPC (session/restore)
    // for callers that prefer a dedicated endpoint. Both routes
    // hit the same SessionStore.restore(id) — they just differ
    // in wire shape.

    public Object sessionTrash(Object params) {
        Map<String, Object> p = asMap(params);
        Boolean empty = (Boolean) p.get("empty");
        String restoreId = (String) p.get("restoreId");
        Boolean list = (Boolean) p.get("list");
        Integer limit = p.get("limit") instanceof Number n ? n.intValue() : null;
        Integer offset = p.get("offset") instanceof Number n ? n.intValue() : null;
        // Mutually-exclusive: at most one of empty / restoreId / list.
        int flags = (Boolean.TRUE.equals(empty) ? 1 : 0)
                + (restoreId != null && !restoreId.isBlank() ? 1 : 0)
                + (Boolean.TRUE.equals(list) ? 1 : 0);
        if (flags > 1) {
            throw new JsonRpcProtocolException(
                    "session/trash: at most one of {empty, restoreId, list} may be set",
                    JsonRpcError.of(JsonRpcError.INVALID_PARAMS, "mutually exclusive flags"));
        }
        var store = engine.sessionStore();
        if (store == null) {
            // No store wired — every action degrades to a no-op
            // shape. The legacy CLI surfaces this as a "trash not
            // configured" error; for the desktop we return an empty
            // list / zero count so the Trash tab renders cleanly
            // without an error toast.
            if (Boolean.TRUE.equals(list)) {
                return Map.of("ok", true, "sessions", List.of(), "count", 0);
            }
            if (Boolean.TRUE.equals(empty)) {
                return Map.of("ok", true, "deleted", 0);
            }
            if (restoreId != null && !restoreId.isBlank()) {
                return Map.of("ok", false, "error", "SessionStore is not wired",
                        "sessionId", restoreId);
            }
            return Map.of("ok", true, "count", 0);
        }
        try {
            if (Boolean.TRUE.equals(empty)) {
                int deleted = store.emptyTrash();
                return Map.of("ok", true, "deleted", deleted);
            }
            if (restoreId != null && !restoreId.isBlank()) {
                boolean restored = store.restore(restoreId);
                if (!restored) {
                    return Map.of("ok", false,
                            "error", "session is not trashed or does not exist",
                            "sessionId", restoreId);
                }
                return Map.of("ok", true, "sessionId", restoreId);
            }
            if (Boolean.TRUE.equals(list)) {
                List<org.aethercode.core.transcript.SessionStore.SessionInfo> rows =
                        store.listTrashed();
                int lim = limit == null ? 500 : Math.max(1, Math.min(limit, 1000));
                int off = offset == null ? 0 : Math.max(0, offset);
                List<Map<String, Object>> out = new ArrayList<>(rows.size());
                for (int i = off; i < rows.size() && out.size() < lim; i++) {
                    var info = rows.get(i);
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", info.id());
                    m.put("trashedAt", info.trashedAt());
                    m.put("lastUsedAt", info.lastModified());
                    m.put("sizeBytes", info.sizeBytes());
                    m.put("cwd", info.cwd());
                    out.add(m);
                }
                return Map.of("ok", true, "sessions", out, "count", rows.size());
            }
            // No flags: just the count, for the desktop badge.
            return Map.of("ok", true, "count", store.countTrashed());
        } catch (java.io.IOException e) {
            throw new JsonRpcProtocolException(
                    "session/trash failed: " + e.getMessage(),
                    JsonRpcError.of(JsonRpcError.ENGINE_ERROR, e.getMessage()));
        }
    }

    /**
     * R710: dedicated restore RPC. Equivalent to
     * {@code session/trash} with {@code restoreId} but with a
     * more obvious wire shape ({@code {sessionId: "..."}}).
     * Prefer this from the desktop — the trash schema is
     * intentionally overloaded (empty / restore / list) and
     * a single-purpose method is easier to wire.
     */
    public Object sessionRestore(Object params) {
        Map<String, Object> p = asMap(params);
        String sessionId = (String) p.get("sessionId");
        if (sessionId == null) sessionId = (String) p.get("id");
        if (sessionId == null || sessionId.isBlank()) {
            throw new JsonRpcProtocolException(
                    "session/restore: sessionId (or id) is required",
                    JsonRpcError.of(JsonRpcError.INVALID_PARAMS, "missing sessionId"));
        }
        var store = engine.sessionStore();
        if (store == null) {
            return Map.of("ok", false, "error", "SessionStore is not wired",
                    "sessionId", sessionId);
        }
        try {
            boolean restored = store.restore(sessionId);
            if (!restored) {
                return Map.of("ok", false,
                        "error", "session is not trashed or does not exist",
                        "sessionId", sessionId);
            }
            return Map.of("ok", true, "sessionId", sessionId);
        } catch (java.io.IOException e) {
            throw new JsonRpcProtocolException(
                    "session/restore failed: " + e.getMessage(),
                    JsonRpcError.of(JsonRpcError.ENGINE_ERROR, e.getMessage()));
        }
    }

    /**
     * R710: dedicated soft-delete RPC. Separate from
     * {@code session/trash} because the user-facing verb
     * ("trash this session") is different from the recovery
     * actions (restore / list / empty) and overloading all
     * four under one schema makes the desktop wiring harder.
     * Single-purpose methods wire cleaner.
     *
     * <p>Idempotent: a second call on an already-trashed
     * session returns {@code ok=true, trashed=false} so the
     * caller's spinner can stop without an error toast. The
     * original {@code trashed_at} is preserved (no order
     * reshuffle in the Trash list on accidental double-click).
     */
    public Object sessionSoftDelete(Object params) {
        Map<String, Object> p = asMap(params);
        String sessionId = (String) p.get("sessionId");
        if (sessionId == null) sessionId = (String) p.get("id");
        if (sessionId == null || sessionId.isBlank()) {
            throw new JsonRpcProtocolException(
                    "session/softDelete: sessionId (or id) is required",
                    JsonRpcError.of(JsonRpcError.INVALID_PARAMS, "missing sessionId"));
        }
        var store = engine.sessionStore();
        if (store == null) {
            return Map.of("ok", false, "error", "SessionStore is not wired",
                    "sessionId", sessionId);
        }
        try {
            boolean trashed = store.softDelete(sessionId);
            if (!trashed) {
                // session doesn't exist OR was already trashed.
                // Distinguish: peek the trashed list (the
                // SessionStore facade exposes listTrashed()
                // but not list(boolean) — Lesson 934). The
                // sessionId local above is conditionally
                // reassigned (sessionId -> id) which makes it
                // non-final for lambda capture; pin it once
                // here so the predicate compiles.
                final String targetId = sessionId;
                boolean exists = store.listTrashed().stream()
                        .anyMatch(s -> targetId.equals(s.id()));
                if (!exists) {
                    return Map.of("ok", false,
                            "error", "session does not exist",
                            "sessionId", sessionId);
                }
                return Map.of("ok", true, "sessionId", sessionId, "trashed", false,
                        "note", "already trashed");
            }
            return Map.of("ok", true, "sessionId", sessionId, "trashed", true);
        } catch (java.io.IOException e) {
            throw new JsonRpcProtocolException(
                    "session/softDelete failed: " + e.getMessage(),
                    JsonRpcError.of(JsonRpcError.ENGINE_ERROR, e.getMessage()));
        }
    }

    // ------------------------------------------------------------------
    // 3-layer memory RPCs (USER / PROJECT / SESSION)
    // ------------------------------------------------------------------
    //
    // The brief asks for a unified memory surface with three
    // visibility scopes. The wire shape is consistent across
    // all three:
    //   getMemory({scope, key, sessionId?})
    //   setMemory({scope, key, value, sessionId?})
    //   listMemory({scope, sessionId?})
    //   deleteMemory({scope, key, sessionId?})
    //   compressProjectMemory({cwd, force?})
    //
    // The sessionId parameter is only meaningful for
    // scope=SESSION. For USER / PROJECT the engine's active
    // session's cwd is used (or the explicit cwd parameter
    // on compressProjectMemory).
    //
    // All four CRUD handlers return
    //   { ok: false, reason: "memory not configured" }
    // when the daemon was started without a memory base
    // (e.g. a test fixture). The desktop treats this as
    // "the user hasn't created a memory file yet" rather
    // than an error.
    // ------------------------------------------------------------------

    private Object requireMemory() {
        if (memoryStore == null) {
            return Map.of("ok", false, "reason", "memory not configured");
        }
        return null;
    }

    /** resolve a memory request's scope to a concrete
     *  path-or-key. Returns null on error (the caller wraps
     *  the error into the JSON-RPC response). */
    private org.aethercode.memory.MemoryScope parseScope(Object raw) {
        if (!(raw instanceof String s) || s.isBlank()) {
            return null;
        }
        try { return org.aethercode.memory.MemoryScope.valueOf(s.toUpperCase(java.util.Locale.ROOT)); }
        catch (IllegalArgumentException e) { return null; }
    }

    /** resolve the cwd for a memory request.
     *  Priority: explicit {@code cwd} param > active engine's
     *  appState.cwd() > current process cwd. */
    private java.nio.file.Path resolveCwd(Map<String, Object> p, AetherCodeEngine target) {
        Object cwdRaw = p.get("cwd");
        if (cwdRaw instanceof String s && !s.isBlank()) {
            return java.nio.file.Paths.get(s).toAbsolutePath().normalize();
        }
        if (target != null && target.appState().cwd() != null) {
            return target.appState().cwd();
        }
        return java.nio.file.Paths.get("").toAbsolutePath();
    }

    public Object getMemory(Object params) {
        Object err = requireMemory(); if (err != null) return err;
        @SuppressWarnings("unchecked")
        Map<String, Object> p = asMap(params);
        org.aethercode.memory.MemoryScope scope = parseScope(p.get("scope"));
        String key = p.get("key") instanceof String s ? s : null;
        if (scope == null) {
            return Map.of("ok", false, "reason", "scope must be one of USER/PROJECT/SESSION");
        }
        if (scope == org.aethercode.memory.MemoryScope.SESSION) {
            String sid = p.get("sessionId") instanceof String s && !s.isBlank() ? s
                    : (engine != null ? engine.appState().sessionId() : null);
            if (sid == null) {
                return Map.of("ok", false, "reason", "sessionId required for SESSION scope");
            }
            if (key == null) {
                return Map.of("ok", false, "reason", "key required");
            }
            return memoryStore.getSession(sid, key)
                    .map(e -> Map.of("ok", true, "scope", "SESSION",
                            "sessionId", sid, "key", e.key(),
                            "value", e.value(),
                            "createdAtMs", e.createdAtMs(),
                            "updatedAtMs", e.updatedAtMs()))
                    .orElse(Map.of("ok", false, "reason", "not found"));
        }
        if (scope == org.aethercode.memory.MemoryScope.USER) {
            if (key == null) {
                return Map.of("ok", false, "reason", "key required");
            }
            // R419b: a single-item fetch IS an access — count it.
            // This is the write side of the USER store's
            // `accessCount`, which had no writer at all, so the
            // forgetting policy's frequency term was structurally
            // zero. Only a per-item read counts: touching a whole
            // scope would give every item the same count and turn
            // the normalised frequency into a constant 1.0.
            java.util.Optional<org.aethercode.memory.FileBackedMemory.MemoryItem> gotUser =
                    memoryStore.getUser(key);
            if (gotUser.isPresent()) memoryStore.touchUser(key);
            return gotUser
                    .map(i -> Map.of("ok", true, "scope", "USER",
                            "key", i.id(),
                            "content", i.content(),
                            "tags", i.tags(),
                            "createdAt", i.createdAt().toString(),
                            "updatedAt", i.updatedAt().toString()))
                    .orElse(Map.of("ok", false, "reason", "not found"));
        }
        if (scope == org.aethercode.memory.MemoryScope.PROJECT) {
            AetherCodeEngine target = resolveRpcTarget(
                    p.get("sessionId") instanceof String s ? s : null);
            java.nio.file.Path cwd = resolveCwd(p, target);
            if (key == null) {
                return Map.of("ok", false, "reason", "key required");
            }
            // R419b: same single-item rule as the USER branch.
            java.util.Optional<org.aethercode.memory.FileBackedMemory.MemoryItem> gotProject =
                    memoryStore.getProject(cwd.toString(), key);
            if (gotProject.isPresent()) memoryStore.touchProject(cwd.toString(), key);
            return gotProject
                    .map(i -> Map.of("ok", true, "scope", "PROJECT",
                            "cwd", cwd.toString(),
                            "key", i.id(),
                            "content", i.content(),
                            "tags", i.tags(),
                            "createdAt", i.createdAt().toString(),
                            "updatedAt", i.updatedAt().toString()))
                    .orElse(Map.of("ok", false, "reason", "not found"));
        }
        // LOCAL —older scope, not part of the 3-layer brief.
        return Map.of("ok", false, "reason", "scope LOCAL not supported via this RPC");
    }

    public Object setMemory(Object params) {
        Object err = requireMemory(); if (err != null) return err;
        @SuppressWarnings("unchecked")
        Map<String, Object> p = asMap(params);
        org.aethercode.memory.MemoryScope scope = parseScope(p.get("scope"));
        if (scope == null) {
            return Map.of("ok", false, "reason", "scope must be one of USER/PROJECT/SESSION");
        }
        if (scope == org.aethercode.memory.MemoryScope.SESSION) {
            String sid = p.get("sessionId") instanceof String s && !s.isBlank() ? s
                    : (engine != null ? engine.appState().sessionId() : null);
            String key = p.get("key") instanceof String s ? s : null;
            String value = p.get("value") instanceof String s ? s : null;
            if (sid == null || key == null || value == null) {
                return Map.of("ok", false, "reason", "sessionId, key, value required");
            }
            memoryStore.putSession(sid, key, value);
            return Map.of("ok", true, "scope", "SESSION", "sessionId", sid, "key", key);
        }
        if (scope == org.aethercode.memory.MemoryScope.USER) {
            String content = p.get("content") instanceof String s ? s
                    : p.get("value") instanceof String s ? s : null;
            if (content == null) {
                return Map.of("ok", false, "reason", "content required");
            }
            @SuppressWarnings("unchecked")
            List<String> tags = p.get("tags") instanceof List<?> l
                    ? l.stream().map(Object::toString).toList() : List.of();
            var item = memoryStore.putUser(content, tags);
            return Map.of("ok", true, "scope", "USER",
                    "key", item.id(), "content", item.content());
        }
        if (scope == org.aethercode.memory.MemoryScope.PROJECT) {
            // project memory is an append-only
            // change-log. setMemory adds a timestamped
            // entry; the LLM compression (if enabled)
            // summarises the oldest block when the
            // threshold trips. Callers that want to
            // replace a specific entry by id should
            // use FileBackedMemory.update directly —
            // not exposed on the wire yet.
            AetherCodeEngine target = resolveRpcTarget(
                    p.get("sessionId") instanceof String s ? s : null);
            java.nio.file.Path cwd = resolveCwd(p, target);
            String content = p.get("content") instanceof String s ? s
                    : p.get("value") instanceof String s ? s : null;
            if (content == null) {
                return Map.of("ok", false, "reason", "content required");
            }
            var item = memoryStore.appendProjectChange(cwd.toString(), content);
            return Map.of("ok", true, "scope", "PROJECT",
                    "cwd", cwd.toString(),
                    "key", item.id(), "content", item.content(),
                    "autoCompress", memoryStore.autoCompress(),
                    "projectCompressThreshold", memoryStore.projectCompressThreshold(),
                    "currentSize", memoryStore.listProject(cwd.toString()).size());
        }
        return Map.of("ok", false, "reason", "scope LOCAL not supported via this RPC");
    }

    public Object listMemory(Object params) {
        Object err = requireMemory(); if (err != null) return err;
        @SuppressWarnings("unchecked")
        Map<String, Object> p = asMap(params);
        org.aethercode.memory.MemoryScope scope = parseScope(p.get("scope"));
        if (scope == null) {
            return Map.of("ok", false, "reason", "scope must be one of USER/PROJECT/SESSION");
        }
        if (scope == org.aethercode.memory.MemoryScope.SESSION) {
            String sid = p.get("sessionId") instanceof String s && !s.isBlank() ? s
                    : (engine != null ? engine.appState().sessionId() : null);
            if (sid == null) {
                return Map.of("ok", false, "reason", "sessionId required for SESSION scope");
            }
            List<org.aethercode.memory.SessionMemoryStore.MemoryEntry> entries =
                    memoryStore.listSession(sid);
            List<Map<String, Object>> out = new java.util.ArrayList<>(entries.size());
            for (var e : entries) {
                out.add(Map.of("key", e.key(), "value", e.value(),
                        "createdAtMs", e.createdAtMs(),
                        "updatedAtMs", e.updatedAtMs()));
            }
            return Map.of("ok", true, "scope", "SESSION",
                    "sessionId", sid, "count", out.size(), "entries", out);
        }
        if (scope == org.aethercode.memory.MemoryScope.USER) {
            List<org.aethercode.memory.FileBackedMemory.MemoryItem> items = memoryStore.listUser();
            List<Map<String, Object>> out = new java.util.ArrayList<>(items.size());
            for (var i : items) {
                out.add(Map.of("key", i.id(), "content", i.content(),
                        "tags", i.tags(),
                        "createdAt", i.createdAt().toString(),
                        "updatedAt", i.updatedAt().toString()));
            }
            return Map.of("ok", true, "scope", "USER",
                    "count", out.size(), "entries", out);
        }
        if (scope == org.aethercode.memory.MemoryScope.PROJECT) {
            AetherCodeEngine target = resolveRpcTarget(
                    p.get("sessionId") instanceof String s ? s : null);
            java.nio.file.Path cwd = resolveCwd(p, target);
            List<org.aethercode.memory.FileBackedMemory.MemoryItem> items =
                    memoryStore.listProject(cwd.toString());
            List<Map<String, Object>> out = new java.util.ArrayList<>(items.size());
            for (var i : items) {
                out.add(Map.of("key", i.id(), "content", i.content(),
                        "tags", i.tags(),
                        "createdAt", i.createdAt().toString(),
                        "updatedAt", i.updatedAt().toString()));
            }
            return Map.of("ok", true, "scope", "PROJECT",
                    "cwd", cwd.toString(),
                    "count", out.size(),
                    "autoCompress", memoryStore.autoCompress(),
                    "projectCompressThreshold", memoryStore.projectCompressThreshold(),
                    "keepRecent", memoryStore.keepRecent(),
                    "entries", out);
        }
        return Map.of("ok", false, "reason", "scope LOCAL not supported via this RPC");
    }

    public Object deleteMemory(Object params) {
        Object err = requireMemory(); if (err != null) return err;
        @SuppressWarnings("unchecked")
        Map<String, Object> p = asMap(params);
        org.aethercode.memory.MemoryScope scope = parseScope(p.get("scope"));
        String key = p.get("key") instanceof String s ? s : null;
        if (scope == null || key == null) {
            return Map.of("ok", false, "reason", "scope and key required");
        }
        if (scope == org.aethercode.memory.MemoryScope.SESSION) {
            String sid = p.get("sessionId") instanceof String s && !s.isBlank() ? s
                    : (engine != null ? engine.appState().sessionId() : null);
            if (sid == null) {
                return Map.of("ok", false, "reason", "sessionId required for SESSION scope");
            }
            boolean ok = memoryStore.deleteSession(sid, key);
            // ★ R425: the entry really left the store — say so in the log ★
            if (ok) auditMemoryDelete(org.aethercode.memory.MemoryScope.SESSION, key,
                    java.util.Map.of("sessionId", sid));
            return Map.of("ok", ok, "scope", "SESSION", "sessionId", sid, "key", key);
        }
        if (scope == org.aethercode.memory.MemoryScope.USER) {
            // FileBackedMemory uses id-as-key; the
            // desktop's "delete entry" affordance
            // passes the entry's id directly.
            boolean ok = memoryStore.userStore() == null
                    ? false
                    : memoryStore.userStore().get(key).isPresent()
                        && memoryStore.userStore().remove(key);
            if (ok) auditMemoryDelete(org.aethercode.memory.MemoryScope.USER, key, null);
            return Map.of("ok", ok, "scope", "USER", "key", key);
        }
        if (scope == org.aethercode.memory.MemoryScope.PROJECT) {
            AetherCodeEngine target = resolveRpcTarget(
                    p.get("sessionId") instanceof String s ? s : null);
            java.nio.file.Path cwd = resolveCwd(p, target);
            boolean ok = memoryStore.deleteProject(cwd.toString(), key);
            if (ok) auditMemoryDelete(org.aethercode.memory.MemoryScope.PROJECT, key,
                    java.util.Map.of("cwd", cwd.toString()));
            return Map.of("ok", ok, "scope", "PROJECT",
                    "cwd", cwd.toString(), "key", key);
        }
        return Map.of("ok", false, "reason", "scope LOCAL not supported via this RPC");
    }

    public Object compressProjectMemory(Object params) {
        Object err = requireMemory(); if (err != null) return err;
        @SuppressWarnings("unchecked")
        Map<String, Object> p = asMap(params);
        AetherCodeEngine target = resolveRpcTarget(
                p.get("sessionId") instanceof String s ? s : null);
        java.nio.file.Path cwd = resolveCwd(p, target);
        // R127 brief: "record 20-50 times, configurable... keep the most recent
        // 10 modifications". The default threshold + keepRecent
        // come from .aethercode/config.json (or 50/10 if
        // absent). The user can pass overrides here for
        // an out-of-band "force a compress now" call.
        int threshold = p.get("threshold") instanceof Number n
                ? Math.max(2, n.intValue()) : memoryStore.projectCompressThreshold();
        int keepRecent = p.get("keepRecent") instanceof Number n
                ? Math.max(1, n.intValue()) : memoryStore.keepRecent();
        java.nio.file.Path file = org.aethercode.memory.ProjectMemoryStore.resolvePath(
                cwd.toString(), memoryStore.agentType());
        // R419h: the target is the PROJECT CHANGE LOG — the file that
        // actually holds "modifications". It used to be the ENTRYPOINT
        // (MEMORY.md), which holds neither a change log nor anything the
        // compressor understands: every call was a silent no-op, and a
        // markdown LINK line (it starts with "[") could have made the pass
        // REBUILD the agent's index.
        //
        // The compression goes through ProjectMemoryStore's OWN scoped
        // compressor, not ProjectMemoryCompressor.maybeCompress: the
        // latter rewrites the WHOLE file and would clobber the
        // project-info block that sits above the change log.
        boolean force = Boolean.TRUE.equals(p.get("force"));
        ProjectMemoryCompressor.ChatClient client = compressorChatClient();
        var compressor = new ProjectMemoryCompressor(client);
        var projectStore = new org.aethercode.memory.ProjectMemoryStore(
                file, compressor, threshold, keepRecent);
        var res = projectStore.compressNow(keepRecent, force);
        // ★ R425: the change log really was summarised — say so in the log ★
        // the `compress` audit action existed with NO producer, so the
        // audit log could not tell that a compression had happened.
        if (res.compressed()) {
            org.aethercode.memory.MemoryAudit audit =
                    org.aethercode.memory.MemoryAudit.current();
            if (audit != null) {
                audit.record(null, org.aethercode.memory.MemoryAudit.Action.COMPRESS,
                        org.aethercode.memory.MemoryScope.PROJECT, file.toString(), null,
                        null, org.aethercode.memory.MemoryAudit.Decision.ALLOW,
                        java.util.Map.of("beforeCount", Integer.toString(res.beforeCount()),
                                "afterCount", Integer.toString(res.afterCount()),
                                "cwd", cwd.toString()));
            }
        }
        return Map.of(
                "ok", res.ok(),
                "compressed", res.compressed(),
                "beforeCount", res.beforeCount(),
                "afterCount", res.afterCount(),
                "reason", res.reason(),
                "cwd", cwd.toString(),
                "file", file.toString());
    }

    /**
     * R425: write one audit line for a deleted memory entry.
     *
     * <p>★ WHY THE DELETE ACTION EXISTED WITHOUT A PRODUCER ★ the
     * {@code delete} action was one of the seven enum values the
     * production path never produced — the delete RPC removed the entry
     * and said nothing. Now the log names what was removed.
     */
    private static void auditMemoryDelete(org.aethercode.memory.MemoryScope scope,
                                          String key, java.util.Map<String, Object> extra) {
        org.aethercode.memory.MemoryAudit audit = org.aethercode.memory.MemoryAudit.current();
        if (audit == null) return;
        java.util.Map<String, Object> meta = extra == null
                ? java.util.Map.of() : extra;
        audit.record(null, org.aethercode.memory.MemoryAudit.Action.DELETE, scope, key,
                null, null, org.aethercode.memory.MemoryAudit.Decision.ALLOW, meta);
    }

    /** the chat client the compressor should use.
     *  Falls back to NOOP if no chat client is wired —
     *  the compressor then produces the tag-only
     *  fallback ("[compressed: N entries]") and the
     *  caller knows to expect a brief summary.
     *
     *  <p>★ R420p: the wired client is now really used ★
     *  core's {@link org.aethercode.core.llm.ChatClient} grew a
     *  single-shot {@code complete(prompt)} (a default method over
     *  {@code stream}), so the model IS reached. Before this, EVERY
     *  branch of this lambda returned empty — resolver null, chat
     *  null, the normal branch, the catch branch — which is why
     *  the memory-side compression fidelity was permanently 0. The
     *  negative paths stay exactly as they were. */
    private ProjectMemoryCompressor.ChatClient compressorChatClient() {
        if (chatClientResolver == null) return ProjectMemoryCompressor.NOOP;
        // We don't have a "current provider" hook in
        // ProjectMemoryCompressor (it just takes a
        // single-shot prompt). For now use the current
        // provider+model and ask the resolver.
        String providerModel = currentProviderName == null || currentModelId == null
                ? ""
                : currentProviderName + "/" + currentModelId;
        return prompt -> {
            try {
                var client = chatClientResolver.apply(providerModel);
                if (client == null) return java.util.Optional.empty();
                // R420p: the one-shot call now exists, so the
                // model is actually reached. The deliberate
                // negative paths are untouched: no resolver
                // (NOOP above), no client (here), and a
                // failing call (the catch below) all fall back
                // to the tag-only "[compressed: N entries]" line.
                return client.complete(prompt);
            } catch (Exception e) {
                LOG.warn("compressor chat failed: {}", e.getMessage());
                return java.util.Optional.empty();
            }
        };
    }

    // ------------------------------------------------------------------
    // skill registry RPCs
    // ------------------------------------------------------------------
    //
    // The desktop's SkillsPanel (RightPanel) calls these to discover
    // available skills and to fetch a skill's full body on demand.
    // The body's user-facing target is the prompt template a user
    // types when invoking a skill from the chat bar.
    //
    // Wire shapes:
    //   listSkills() -> { ok, count, skills: [{name, description,
    //                       descriptionZhHans, displayName,
    //                       displayNameZhHans, source, lastModifiedMs}] }
    //   getSkillBody({name}) -> { ok, name, body, path, lastModifiedMs }
    //   reloadSkills() -> { ok, count, reloadedAt }
    //   addSkill({name, scope, body}) -> { ok, name, scope, path,
    //                          count, reloadedAt }      (legacy)
    //   addSkill({name, scope}) -> { ok: false, error }    (missing fields)
    // ------------------------------------------------------------------

    public Object listSkills(Object params) {
        List<org.aethercode.core.skill.SkillRegistry.SkillMeta> all = engine.listSkills();
        List<Map<String, Object>> out = new java.util.ArrayList<>(all.size());
        for (var m : all) {
            out.add(Map.of(
                    "name", m.name(),
                    "description", m.description(),
                    "descriptionZhHans", m.descriptionZhHans(),
                    "displayName", m.displayName(),
                    "displayNameZhHans", m.displayNameZhHans(),
                    "source", m.source(),
                    "lastModifiedMs", m.lastModifiedMs()));
        }
        return Map.of("ok", true, "count", out.size(), "skills", out);
    }

    public Object getSkillBody(Object params) {
        Map<String, Object> p = asMap(params);
        String name = stringOrThrow(p, "name");
        var opt = engine.getSkillBody(name);
        if (opt.isEmpty()) {
            return Map.of("ok", false, "name", name, "error", "skill not found");
        }
        // The desktop uses path for the "open in editor" affordance
        // and lastModifiedMs for a "stale since" badge.
        var meta = engine.listSkills().stream()
                .filter(m -> m.name().equals(name))
                .findFirst().orElse(null);
        return Map.of(
                "ok", true,
                "name", name,
                "body", opt.get(),
                "path", meta == null ? "" : meta.path().toString(),
                "lastModifiedMs", meta == null ? 0L : meta.lastModifiedMs());
    }

    public Object reloadSkills(Object params) {
        int count = engine.reloadSkills();
        return Map.of("ok", true, "count", count, "reloadedAt", System.currentTimeMillis());
    }

    /**
     * install a SKILL.md into the user- or project-tier root,
     * then {@link #reloadSkills()}. The desktop's
     * {@code /skill add <name> --scope global|project} slash
     * command (and any external marketplace tool) calls this
     * with the skill's frontmatter + body. The name is
     * constrained to {@code [A-Za-z0-9._-]+} on the engine side
     * (no {@code ../} escape, no leading slash); an unsafe name
     * returns {@code ok: false, error: "..."} without touching
     * the filesystem. The default {@code scope} is {@code PROJECT}
     * (the user picked a cwd on launch; project-local is the
     * "do the right thing" tier).
     *
     * <p>Side effects: the new SKILL.md is on disk by the time
     * this method returns, and the {@code skillRegistry} is
     * reloaded in the same call so the new skill is immediately
     * visible to {@code listSkills} / {@code getSkillBody} on
     * the very next RPC. The daemon's file-watcher also fires
     * (legacy) but the explicit reload here closes the
     * 1-2 second debounce gap.
     */
    public Object addSkill(Object params) {
        Map<String, Object> p = asMap(params);
        String name = stringOrThrow(p, "name");
        // scope defaults to PROJECT (cwd-local is the
        // safer tier; users opt INTO global explicitly).
        String scopeStr = p.get("scope") instanceof String s && !s.isBlank()
                ? s.toUpperCase(java.util.Locale.ROOT) : "PROJECT";
        org.aethercode.core.skill.SkillRegistry.Scope scope;
        try {
            scope = org.aethercode.core.skill.SkillRegistry.Scope.valueOf(scopeStr);
        } catch (IllegalArgumentException iae) {
            return Map.of("ok", false, "error",
                    "unknown scope: " + scopeStr + " (expected GLOBAL or PROJECT)");
        }
        // body is required. We don't auto-template a
        // SKILL.md skeleton here — the caller (chat slash
        // command or marketplace) owns the content shape.
        String body = p.get("body") instanceof String s ? s : null;
        if (body == null) {
            return Map.of("ok", false, "error", "missing required field: body");
        }
        // name safety. The SkillRegistry.addSkill also
        // checks this; we surface a friendlier error here
        // before the call so the desktop doesn't have to
        // parse the engine's stack trace. First char must
        // be a letter or digit (rejects `..`, `.`, leading
        // dot / underscore / dash).
        if (!name.matches("^[A-Za-z0-9][A-Za-z0-9._-]*$")) {
            return Map.of("ok", false, "error",
                    "invalid name \"" + name + "\" (allowed: must start with a letter or digit, then letters / digits / '.', '_', '-')");
        }
        if (engine.skillRegistry() == null) {
            return Map.of("ok", false, "error",
                    "skill discovery is disabled (--no-skills)");
        }
        boolean ok = engine.skillRegistry().addSkill(name, scope, body);
        if (!ok) {
            return Map.of("ok", false, "error",
                    "addSkill failed (no " + scope + " root configured, or name is unsafe)");
        }
        // count + reloadedAt round-tripped from the
        // registry's post-write reload(), so the caller
        // doesn't need a separate RPC.
        return Map.of(
                "ok", true,
                "name", name,
                "scope", scope.name(),
                "path", engine.skillRegistry().list().stream()
                        .filter(m -> m.name().equals(name))
                        .findFirst()
                        .map(m -> m.path().toString())
                        .orElse(""),
                "count", engine.listSkills().size(),
                "reloadedAt", System.currentTimeMillis());
    }

    /** legacy: unified registry reload. Triggers one (or
     *  every) registry reloader and broadcasts the result
     *  to every connected client via {@code NOTIFY_REGISTRY_RELOADED}.
     *  When the engine has no {@code RegistryReloadService}
     *  wired (unit tests, the stdio daemon), this falls back
     *  to the per-registry {@code reloadSkills} /
     *  {@code reloadAgents} paths so the wire contract is
     *  the same. */
    public Object reloadRegistries(Object params) {
        @SuppressWarnings("unchecked")
        Map<String, Object> p = asMap(params);
        String kind = p.get("kind") instanceof String s ? s.toUpperCase(java.util.Locale.ROOT) : "ALL";
        long atMs = System.currentTimeMillis();
        // Run the reloaders. We catch per-kind so a single
        // broken registry doesn't fail the whole call.
        int skillsCount = 0, agentsCount = 0;
        int mcpAdded = 0, mcpRemoved = 0, mcpChanged = 0;
        boolean mcpReloaded = false;
        String mcpError = null;
        java.util.List<String> errors = new java.util.ArrayList<>();
        if ("ALL".equals(kind) || "SKILLS".equals(kind)) {
            try { skillsCount = engine.reloadSkills(); }
            catch (Exception e) { errors.add("skills: " + e.getMessage()); }
        }
        if ("ALL".equals(kind) || "AGENTS".equals(kind)) {
            try {
                org.aethercode.core.agent.AgentRegistry reg = engine.agentRegistry();
                if (reg != null) { reg.reload(); agentsCount = reg.list().size(); }
            } catch (Exception e) { errors.add("agents: " + e.getMessage()); }
        }
        if ("ALL".equals(kind) || "MCP".equals(kind)) {
            // MCP reload is now real. We delegate
            // to the engine's McpManager which diffs
            // the new config against the live set,
            // closes removed servers, starts new ones,
            // and returns the new tool list. The
            // engine then swaps the tool pool atomically.
            org.aethercode.mcp.McpManager mgr = engine.mcpManager();
            if (mgr != null) {
                // The reload needs a path. We prefer the
                // project mcp.json when present (the
                // path the user is most likely editing);
                // fall back to the user mcp.json. The
                // DaemonRunner's watcher picks the same
                // target so the RPC and the watcher stay
                // consistent.
                java.nio.file.Path projectMcp = engine.appState().cwd()
                        .resolve(".aethercode").resolve("mcp.json");
                java.nio.file.Path userMcp = java.nio.file.Path.of(
                        System.getProperty("user.home"), ".aethercode", "mcp.json");
                java.nio.file.Path target = java.nio.file.Files.isRegularFile(projectMcp)
                        ? projectMcp : (java.nio.file.Files.isRegularFile(userMcp) ? userMcp : null);
                if (target != null) {
                    var res = mgr.reload(target);
                    engine.replaceMcpTools(res.tools());
                    mcpReloaded = true;
                    mcpAdded = res.added();
                    mcpRemoved = res.removed();
                    mcpChanged = res.changed();
                    if (res.hasErrors()) {
                        mcpError = String.join("; ", res.errors());
                    }
                } else {
                    mcpReloaded = true;
                    mcpError = "no mcp.json in user or project dir";
                }
            } else {
                mcpReloaded = true;
                mcpError = "MCP manager not installed; engine was built without MCP support";
            }
        }
        // Broadcast to every connected client so the
        // renderer's right-rail cards can re-fetch the
        // affected list. The notification carries the
        // kind so the renderer can pick the cheapest
        // refresh path (e.g. "all" re-fetches everything;
        // "skills" re-fetches just the skill list).
        java.util.Map<String, Object> payload = new java.util.HashMap<>();
        payload.put("kind", kind);
        payload.put("atMs", atMs);
        payload.put("skillsCount", skillsCount);
        payload.put("agentsCount", agentsCount);
        payload.put("mcpReloaded", mcpReloaded);
        payload.put("mcpAdded", mcpAdded);
        payload.put("mcpRemoved", mcpRemoved);
        payload.put("mcpChanged", mcpChanged);
        if (mcpError != null) payload.put("mcpNote", mcpError);
        if (!errors.isEmpty()) payload.put("errors", errors);
        notifier.accept(new org.aethercode.protocol.jsonrpc.JsonRpcNotification(
                "2.0", "registry_reloaded", payload));
        return Map.of(
                "ok", true,
                "kind", kind,
                "atMs", atMs,
                "skillsCount", skillsCount,
                "agentsCount", agentsCount,
                "mcpReloaded", mcpReloaded,
                "mcpAdded", mcpAdded,
                "mcpRemoved", mcpRemoved,
                "mcpChanged", mcpChanged,
                "errors", errors);
    }

    // ------------------------------------------------------------------
    // Mavis agent registry RPCs
    // ------------------------------------------------------------------
    //
    // AetherCode does not own agent definitions; Mavis does. We
    // surface the Mavis agents so the desktop can render an
    // "available agents" picker (and so a workflow editor can pick
    // an agent for a `kind: agent` step).
    //
    // Wire shapes:
    //   listAgents() -> { ok, count, agents: [{name, description,
    //                       displayName, lastModifiedMs}] }
    //   getAgentBody({name}) -> { ok, name, body, path, lastModifiedMs }
    // ------------------------------------------------------------------

    public Object listAgents(Object params) {
        List<org.aethercode.core.agent.AgentRegistry.AgentMeta> all = engine.listAgents();
        // R379: publish which agent is the default, so a picker
        // can badge it without a second round-trip.
        String defaultAgent = "";
        var reg = engine.agentRegistry();
        if (reg != null) {
            defaultAgent = reg.defaultAgent().orElse("");
        }
        List<Map<String, Object>> out = new java.util.ArrayList<>(all.size());
        for (var m : all) {
            // include the agent's frontmatter
            // {@code model:} field so the Settings
            // panel's Agents tab can show "this agent
            // uses glm/glm-4-flash" without an extra
            // getAgentBody round-trip per row. The
            // field is empty when the agent has no
            // model binding (legacy legacy agents
            // written pre-3 land).
            // R286: also surface {@code variant} so
            // the Agents tab can render "high / think"
            // pills next to the model name without
            // a second round-trip per row.
            out.add(Map.of(
                    "name", m.name(),
                    "description", m.description(),
                    "displayName", m.displayName(),
                    "model", m.model() == null ? "" : m.model(),
                    "variant", m.variant() == null ? "" : m.variant(),
                    "lastModifiedMs", m.lastModifiedMs(),
                    "default", m.name().equals(defaultAgent)));
        }
        return Map.of("ok", true, "count", out.size(), "agents", out,
                "defaultAgent", defaultAgent);
    }

    public Object getAgentBody(Object params) {
        Map<String, Object> p = asMap(params);
        String name = stringOrThrow(p, "name");
        var opt = engine.getAgentBody(name);
        if (opt.isEmpty()) {
            return Map.of("ok", false, "name", name, "error", "agent not found");
        }
        // getAgentBody now returns the full
        // AgentMeta so the editor can prefill the
        // description / displayName / model fields
        // when opening an existing agent for edit.
        // The legacy shape (just name + body + path
        // + lastModifiedMs) is preserved by reading
        // from the meta when available.
        var meta = engine.getAgentMeta(name).orElse(null);
        return Map.of(
                "ok", true,
                "name", name,
                "body", opt.get(),
                "path", meta == null ? "" : meta.path().toString(),
                "description", meta == null ? "" : meta.description(),
                "displayName", meta == null ? "" : meta.displayName(),
                "model", meta == null ? "" : meta.model(),
                "variant", meta == null ? "" : meta.variant(),
                "lastModifiedMs", meta == null ? 0L : meta.lastModifiedMs());
    }

    // All three take the same params shape:
    //   {name, description?, displayName?, model?, body}
    // where body is the raw markdown (no
    // frontmatter —the daemon assembles the
    // frontmatter from the named params).
    // The registry reloads after every write
    // so listAgents sees the new state
    // without a manual refresh.

    public Object createAgent(Object params) {
        return writeAgent(params, /* requireExists */ false);
    }
    public Object updateAgent(Object params) {
        return writeAgent(params, /* requireExists */ true);
    }

    @SuppressWarnings("unchecked")
    private Object writeAgent(Object params, boolean requireExists) {
        Map<String, Object> p = asMap(params);
        String name = stringOrThrow(p, "name");
        String description = p.get("description") instanceof String d ? d : "";
        String displayName = p.get("displayName") instanceof String d ? d : null;
        String model = p.get("model") instanceof String m ? m : null;
        // R286: per-agent quality preset. Empty
        // string means "omit the frontmatter line,
        // inherit from the engine / env override at
        // workflow execution time". We deliberately
        // do NOT validate the name against the
        // bundled BUILTIN list here — the executor's
        // ProviderRegistry.variantFor() does the
        // case-insensitive lookup, and unknown
        // names fall back to Variant.DEFAULT so a
        // typo doesn't break the agent.
        String variant = p.get("variant") instanceof String v ? v.trim() : null;
        if (variant != null && variant.isBlank()) variant = null;
        String body = p.get("body") instanceof String b ? b : "";
        // R370.4: lifecycle hook payload. Read from the
        // params and pass through to the registry. For the
        // update path (requireExists=true) the wire
        // distinguishes "absent = keep existing" from
        // "present-and-null = clear" via
        // params.containsKey("init"); for the create path
        // a missing field is always "no init".
        String init = p.get("init") instanceof String s ? s : null;
        // R371.2: persistent memory payload. Same wire
        // semantics — omitted key = preserve, null = clear,
        // string = replace. The wire surface stays a plain
        // string so existing callers don't need to know
        // about the new field.
        String memory = p.get("memory") instanceof String s ? s : null;
        try {
            org.aethercode.core.agent.AgentRegistry reg = engine.agentRegistry();
            if (reg == null) {
                throw new JsonRpcProtocolException(
                        "agent registry not wired",
                        JsonRpcError.of(JsonRpcError.ENGINE_ERROR,
                                "start the daemon with --agents-dir or agentsDir in the engine builder"));
            }
            if (requireExists) {
                String resolvedInit;
                if (p.containsKey("init")) {
                    resolvedInit = init;  // explicit value (possibly null = clear)
                } else {
                    // key absent — preserve existing hook
                    String existing = "";
                    try {
                        var meta = reg.getMeta(name).orElse(null);
                        if (meta != null && meta.initPrompt() != null) {
                            existing = meta.initPrompt();
                        }
                    } catch (Exception ignore) {}
                    resolvedInit = existing;
                }
                // R371.2: same partial-update rule for
                // memory — read existing if absent, replace
                // when present, clear on explicit null.
                String resolvedMemory;
                if (p.containsKey("memory")) {
                    resolvedMemory = memory;
                } else {
                    String existing = "";
                    try {
                        var meta = reg.getMeta(name).orElse(null);
                        if (meta != null && meta.memory() != null) {
                            existing = meta.memory();
                        }
                    } catch (Exception ignore) {}
                    resolvedMemory = existing;
                }
                reg.update(name, description, displayName, model, variant,
                        (resolvedInit == null || resolvedInit.isEmpty()) ? null : resolvedInit,
                        (resolvedMemory == null || resolvedMemory.isEmpty()) ? null : resolvedMemory,
                        body);
            } else {
                reg.create(name, description, displayName, model, variant,
                        (init == null || init.isEmpty()) ? null : init,
                        (memory == null || memory.isEmpty()) ? null : memory,
                        body);
            }
            return Map.of("ok", true, "name", name);
        } catch (IllegalArgumentException e) {
            // Validation failure (bad name, etc.)
            throw invalidParams(e.getMessage());
        } catch (java.io.IOException e) {
            throw new JsonRpcProtocolException(
                    "agent write failed: " + e.getMessage(),
                    JsonRpcError.of(JsonRpcError.ENGINE_ERROR, e.getMessage()));
        }
    }

    public Object deleteAgent(Object params) {
        Map<String, Object> p = asMap(params);
        String name = stringOrThrow(p, "name");
        try {
            org.aethercode.core.agent.AgentRegistry reg = engine.agentRegistry();
            if (reg == null) {
                throw new JsonRpcProtocolException(
                        "agent registry not wired",
                        JsonRpcError.of(JsonRpcError.ENGINE_ERROR,
                                "agent registry missing"));
            }
            reg.delete(name);
            return Map.of("ok", true, "name", name);
        } catch (IllegalArgumentException e) {
            throw invalidParams(e.getMessage());
        } catch (java.io.IOException e) {
            throw new JsonRpcProtocolException(
                    "agent delete failed: " + e.getMessage(),
                    JsonRpcError.of(JsonRpcError.ENGINE_ERROR, e.getMessage()));
        }
    }

    public Object reloadAgents(Object params) {
        org.aethercode.core.agent.AgentRegistry reg = engine.agentRegistry();
        if (reg == null) {
            throw new JsonRpcProtocolException(
                    "agent registry not wired",
                    JsonRpcError.of(JsonRpcError.ENGINE_ERROR,
                            "agent registry missing"));
        }
        int count = reg.reload();
        return Map.of("ok", true, "count", count);
    }

    // ------------------------------------------------------------------
    // engine health + concurrency profile
    // ------------------------------------------------------------------
    //
    // The desktop's StatusBar polls {@code getEngineStats} every
    // 5s to render the memory badge. The Settings panel writes
    // {@code setConcurrencyProfile} when the user picks a
    // profile from the dropdown. The response shape is a
    // flattened {@link org.aethercode.core.concurrency.EngineStats#toMap()}
    // payload plus an {@code ok} flag.
    //
    // Wire shapes:
    //   getEngineStats() -> { ok, memUsedMb, memMaxMb, memPct,
    //                        throttled, backpressured, queriesInFlight,
    //                        maxConcurrentQueries, toolsInFlight,
    //                        maxConcurrentTools, branchesInFlight,
    //                        maxConcurrentBranches, concurrencyProfile,
    //                        sampledAtMs }
    //   setConcurrencyProfile({profile}) -> { ok, profile }
    // ------------------------------------------------------------------

    public Object getEngineStats(Object params) {
        var s = engine.getEngineStats();
        java.util.Map<String, Object> out = new java.util.LinkedHashMap<>(s.toMap());
        out.put("ok", true);
        return out;
    }

    public Object setConcurrencyProfile(Object params) {
        Map<String, Object> p = asMap(params);
        String name = stringOrThrow(p, "profile");
        try {
            engine.setConcurrencyProfile(name);
            return Map.of("ok", true, "profile", name.trim().toLowerCase());
        } catch (IllegalArgumentException e) {
            throw new JsonRpcProtocolException(
                    "unknown concurrency profile: " + name,
                    JsonRpcError.of(JsonRpcError.INVALID_PARAMS,
                            "profile must be one of: low, normal, high"));
        }
    }

    /** return the engine's in-memory transcript for
     *  the currently-loaded session. Used by the desktop to
     *  back-fill its {@code messages} array after a WS
     *  reconnect (or on the very first launch) —the
     *  `transcript_event` subscriber is unreliable for
     *  events that fired before the subscriber attached.
     *  Returns the same shape as
     *  {@code AetherCodeEngine.loadSession} would push via
     *  a {@code transcript_event} with action "sync":
     *  {@code {ok, sessionId, messages[]}}. */
    public Object getTranscript(Object params) {
        String sid = engine.appState().sessionId();
        java.util.List<org.aethercode.core.message.Message> transcript = engine.appState().transcript();
        java.util.List<java.util.Map<String, Object>> msgs = new java.util.ArrayList<>(transcript.size());
        for (org.aethercode.core.message.Message m : transcript) msgs.add(m.toMap());
        java.util.Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("ok", true);
        out.put("sessionId", sid);
        out.put("messages", msgs);
        return out;
    }

    // The Settings panel uses listProviders to
    // populate the provider picker. Returns the
    // full registry as a flat list of {name, type,
    // baseUrl, apiKeyEnv, defaultModel, models[]};
    // the renderer can group by provider and show
    // each model as a sub-row. The "current" block
    // tells the Settings panel which row to mark
    // as the active one (so a user editing a
    // different model in the picker can see the
    // engine's current choice).
    public Object listProviders(Object params) {
        org.aethercode.core.providers.ProviderRegistry reg = providerRegistry;
        java.util.List<java.util.Map<String, Object>> out = new java.util.ArrayList<>();
        if (reg != null) {
            for (org.aethercode.core.providers.ProviderSpec p : reg.list()) {
                java.util.Map<String, Object> pm = new java.util.LinkedHashMap<>();
                pm.put("name", p.name());
                pm.put("type", p.type());
                pm.put("baseUrl", p.baseUrl());
                pm.put("apiKeyEnv", p.apiKeyEnv());
                pm.put("defaultModel", p.defaultModel());
                // R282: the renderer's Settings panel filters
                // the model picker by this flag so providers
                // without an API key configured in the user's
                // environment don't pollute the list. The
                // lookup is dynamic (env vars can change
                // between calls), so each refresh of the
                // Settings page sees the current state.
                pm.put("hasApiKey", p.hasApiKey());
                // R341: new fields exposed via the RPC so the
                // desktop can render the picker correctly:
                //   enabled       — hide from picker when false
                //   headers       — non-secret custom HTTP headers
                //   timeout       — Spring AI timeout override (ms)
                //   connectTimeout — Spring AI connect timeout (ms)
                // apiKey is INTENTIONALLY omitted — the RPC MUST
                // NOT carry secret material (R341 constitution
                // Security rule "No key value in RPC response").
                pm.put("enabled", p.enabled());
                if (p.customHeaders() != null && !p.customHeaders().isEmpty()) {
                    pm.put("headers", p.customHeaders());
                }
                if (p.timeoutMs() != null) pm.put("timeout", p.timeoutMs());
                if (p.connectTimeoutMs() != null) pm.put("connectTimeout", p.connectTimeoutMs());
                java.util.List<java.util.Map<String, Object>> ms = new java.util.ArrayList<>();
                for (org.aethercode.core.providers.ModelSpec m : p.models()) {
                    java.util.Map<String, Object> mm = new java.util.LinkedHashMap<>();
                    mm.put("id", m.id());
                    mm.put("inputPer1k", m.inputPer1k());
                    mm.put("outputPer1k", m.outputPer1k());
                    mm.put("context", m.context());
                    mm.put("maxOutput", m.maxOutput());
                    mm.put("default", m.isDefault());
                    ms.add(mm);
                }
                pm.put("models", ms);
                out.add(pm);
            }
        }
        java.util.Map<String, Object> resp = new java.util.LinkedHashMap<>();
        resp.put("ok", true);
        resp.put("providers", out);
        resp.put("currentProvider", currentProviderName);
        resp.put("currentModel", currentModelId);
        return resp;
    }

    /** R282: list the catalog of models the user can actually
     *  pick from. Reads from {@link #providerRegistry} (NOT
     *  from {@code engine.costTracker().knownModels()}, which
     *  only returns models the engine has previously called).
     *  Each model carries {@code provider}, {@code apiKeyEnv},
     *  and the per-provider {@code hasApiKey} flag so the
     *  renderer can group by provider and filter out
     *  providers the user hasn't configured.
     *
     *  <p>Shape:
     *  <pre>{@code
     *  {
     *    ok: true,
     *    models: [
     *      { id: "glm-4-plus", name: "glm-4-plus",
     *        provider: "glm", apiKeyEnv: "GLM_API_KEY",
     *        hasApiKey: true, inputPer1k: 0.0007, ...,
     *        context: 128000, maxOutput: 128000, default: true },
     *      ...
     *    ],
     *    providers: [ { name: "glm", hasApiKey: true, ... } ]
     *  }
     *  }</pre>
     *
     *  <p>Returns the empty list (with {@code ok: true}) when
     *  no {@link ProviderRegistry} is wired — the renderer
     *  shows an empty-state pill instead of crashing.
     *
     *  <p>This replaces the legacy {@link #listModels} RPC for
     *  the Settings picker path. The legacy RPC stays
     *  registered (the engine-state panel uses it to show
     *  per-model spend over time, which only the
     *  cost-tracker knows). */
    public Object listAvailableModels(Object params) {
        org.aethercode.core.providers.ProviderRegistry reg = providerRegistry;
        java.util.List<java.util.Map<String, Object>> modelRows = new java.util.ArrayList<>();
        java.util.List<java.util.Map<String, Object>> providerRows = new java.util.ArrayList<>();
        if (reg != null) {
            for (org.aethercode.core.providers.ProviderSpec p : reg.list()) {
                boolean hasKey = p.hasApiKey();
                java.util.Map<String, Object> pm = new java.util.LinkedHashMap<>();
                pm.put("name", p.name());
                pm.put("apiKeyEnv", p.apiKeyEnv());
                pm.put("hasApiKey", hasKey);
                pm.put("defaultModel", p.defaultModel());
                providerRows.add(pm);
                for (org.aethercode.core.providers.ModelSpec m : p.models()) {
                    java.util.Map<String, Object> mm = new java.util.LinkedHashMap<>();
                    mm.put("id", m.id());
                    mm.put("name", m.id());
                    mm.put("provider", p.name());
                    mm.put("apiKeyEnv", p.apiKeyEnv());
                    mm.put("hasApiKey", hasKey);
                    mm.put("inputPer1k", m.inputPer1k());
                    mm.put("outputPer1k", m.outputPer1k());
                    mm.put("context", m.context());
                    mm.put("maxOutput", m.maxOutput());
                    mm.put("default", m.isDefault());
                    // R283: include the compact config
                    // so the desktop Settings panel can
                    // show "compacts at 115k tokens /
                    // summary8 / preserve 4 msgs" per
                    // model. Renderer uses this for the
                    // tooltip / sub-line.
                    org.aethercode.core.compact.CompactConfig cfg =
                            p.compactFor(m.id());
                    java.util.Map<String, Object> compactRow =
                            new java.util.LinkedHashMap<>();
                    compactRow.put("contextWindow", cfg.contextWindow());
                    compactRow.put("compactAt", cfg.compactAt());
                    compactRow.put("preserveTail", cfg.preserveTail());
                    compactRow.put("strategy", cfg.strategy().wire());
                    mm.put("compact", compactRow);
                    modelRows.add(mm);
                }
            }
        }
        java.util.Map<String, Object> resp = new java.util.LinkedHashMap<>();
        resp.put("ok", true);
        resp.put("models", modelRows);
        resp.put("providers", providerRows);
        resp.put("currentProvider", currentProviderName);
        resp.put("currentModel", currentModelId);
        // R285: include the currently-installed
        // variant so the renderer's Quality
        // dropdown can show the active preset on
        // every poll. The renderer uses this to
        // highlight the row matching
        // {@code currentVariant} in its dropdown.
        // We resolve via the engine (rather than
        // this.currentVariant) so listAvailableModels
        // stays consistent with switchProvider's
        // response even when the engine was
        // configured outside the RPC layer.
        String resolvedVariant = currentVariant;
        org.aethercode.core.providers.Variant activeVariant = null;
        if (engine != null) {
            // engine.currentVariant() can be null when
            // no explicit override is in place; in
            // that case the active variant row will
            // show the bundled default's name.
            resolvedVariant = engine.currentVariant();
            activeVariant = engine.getActiveVariant();
        }
        resp.put("currentVariant", resolvedVariant);
        // also surface the active variant's full
        // knobs so the Settings panel can preview
        // "0.7 / 32K" without an extra RPC.
        if (activeVariant != null) {
            java.util.Map<String, Object> variantRow = new java.util.LinkedHashMap<>();
            variantRow.put("name", activeVariant.name());
            variantRow.put("description", activeVariant.description());
            variantRow.put("temperature", activeVariant.temperature());
            variantRow.put("maxTokens", activeVariant.maxTokens());
            variantRow.put("reasoningBudget", activeVariant.reasoningBudget());
            variantRow.put("extendedThinking", activeVariant.extendedThinking());
            resp.put("activeVariant", variantRow);
        }
        return resp;
    }

    /** R284: list pre-compaction snapshots of {@code sessionId}
     *  (or, when omitted, the engine's active session). Each
     *  entry carries the {@code compactionIndex} +
     *  {@code originalMessageCount} + {@code createdAt} +
     *  a {@code summary} preview (first 200 chars), enough for
     *  the renderer's "View original (N msgs)" chip to
     *  decide whether to show the affordance.
     *
     *  <p>Returns an empty {@code snapshots[]} (rather than
     *  an error) when the store is unwired — the desktop's
     *  MessageList handles the "no snapshots" branch by
     *  hiding the affordance rather than crashing. */
    @SuppressWarnings("unchecked")
    public Object compactListSnapshots(Object params) {
        java.util.Map<String, Object> p = params == null
                ? java.util.Map.of()
                : (java.util.Map<String, Object>) params;
        org.aethercode.core.compact.SnapshotStore store = currentSnapshotStore();
        String sessionId = p.get("sessionId") instanceof String s && !s.isBlank()
                ? s
                : (engine == null ? null : engine.appState().sessionId());
        java.util.List<java.util.Map<String, Object>> rows = new java.util.ArrayList<>();
        if (store != null && sessionId != null && !sessionId.isBlank()) {
            for (org.aethercode.core.compact.SnapshotStore.Snapshot snap
                    : store.bySession(sessionId)) {
                rows.add(snapshotSummaryRow(snap));
            }
        }
        java.util.Map<String, Object> resp = new java.util.LinkedHashMap<>();
        resp.put("ok", true);
        resp.put("sessionId", sessionId);
        resp.put("snapshots", rows);
        return resp;
    }

    /** R284: load a specific snapshot's messages so the
     *  desktop MessageList can show "View original (N msgs)"
     *  as a modal. The {@code sessionId} defaults to the
     *  engine's active session; {@code compactionIndex} is
     *  required. Returns {@code ok=false, error="not-found"}
     *  when no such snapshot exists (rather than throwing
     *  so the renderer's modal can show a friendly
     *  "snapshot missing" pill). */
    @SuppressWarnings("unchecked")
    public Object compactGetSnapshot(Object params) {
        java.util.Map<String, Object> p = params == null
                ? java.util.Map.of()
                : (java.util.Map<String, Object>) params;
        org.aethercode.core.compact.SnapshotStore store = currentSnapshotStore();
        if (store == null) {
            throw new JsonRpcProtocolException(
                    "compact/getSnapshot unavailable: snapshot store not wired",
                    JsonRpcError.of(JsonRpcError.ENGINE_ERROR,
                            "snapshot store not wired; the daemon needs SnapshotStore on startup"));
        }
        String sessionId = p.get("sessionId") instanceof String s && !s.isBlank()
                ? s
                : (engine == null ? null : engine.appState().sessionId());
        Object idxRaw = p.get("compactionIndex");
        long idx;
        if (idxRaw instanceof Number n) idx = n.longValue();
        else if (idxRaw instanceof String s && !s.isBlank()) {
            try { idx = Long.parseLong(s.trim()); }
            catch (NumberFormatException e) {
                throw new JsonRpcProtocolException(
                        "compact/getSnapshot: compactionIndex must be an integer",
                        JsonRpcError.of(JsonRpcError.INVALID_PARAMS,
                                "compactionIndex must be an integer, got: " + s));
            }
        } else {
            throw new JsonRpcProtocolException(
                    "compact/getSnapshot: compactionIndex is required",
                    JsonRpcError.of(JsonRpcError.INVALID_PARAMS,
                            "compactionIndex is required"));
        }
        if (sessionId == null || sessionId.isBlank()) {
            throw new JsonRpcProtocolException(
                    "compact/getSnapshot: sessionId is required",
                    JsonRpcError.of(JsonRpcError.INVALID_PARAMS,
                            "sessionId is required"));
        }
        java.util.Optional<org.aethercode.core.compact.SnapshotStore.Snapshot> hit =
                store.getByIndex(sessionId, idx);
        if (hit.isEmpty()) {
            java.util.Map<String, Object> resp = new java.util.LinkedHashMap<>();
            resp.put("ok", false);
            resp.put("error", "not-found");
            resp.put("sessionId", sessionId);
            resp.put("compactionIndex", idx);
            return resp;
        }
        org.aethercode.core.compact.SnapshotStore.Snapshot snap = hit.get();
        java.util.Map<String, Object> resp = new java.util.LinkedHashMap<>();
        resp.put("ok", true);
        resp.put("snapshot", snapshotDetailRow(snap));
        return resp;
    }

    /** R284: helper — turn a {@link
     *  org.aethercode.core.compact.SnapshotStore.Snapshot}
     *  into the lightweight row shape returned by
     *  {@code compact/listSnapshots}. Truncates the
     *  summary to 200 chars so a long compaction doesn't
     *  bloat the list response (the renderer only needs
     *  the first paragraph for a hover preview). */
    private static java.util.Map<String, Object> snapshotSummaryRow(
            org.aethercode.core.compact.SnapshotStore.Snapshot snap) {
        java.util.Map<String, Object> row = new java.util.LinkedHashMap<>();
        row.put("compactionIndex", snap.compactionIndex());
        row.put("originalMessageCount", snap.originalMessageCount());
        row.put("keptMessageCount", snap.keptMessageCount());
        row.put("createdAt", snap.createdAt() == null ? null : snap.createdAt().toString());
        row.put("fileName", snap.fileName());
        String summary = snap.summary() == null ? "" : snap.summary();
        if (summary.length() > 200) summary = summary.substring(0, 200) + "…";
        row.put("summary", summary);
        return row;
    }

    /** R284: helper — turn a snapshot into the full row
     *  shape returned by {@code compact/getSnapshot}.
     *  Includes the raw {@code messages} array so the
     *  renderer's modal can render the original turns
     *  verbatim. The size of {@code messages} can be
     *  large; callers should stream or paginate if they
     *  expect very long histories. */
    private static java.util.Map<String, Object> snapshotDetailRow(
            org.aethercode.core.compact.SnapshotStore.Snapshot snap) {
        java.util.Map<String, Object> row = snapshotSummaryRow(snap);
        java.util.List<java.util.Map<String, Object>> msgs = new java.util.ArrayList<>();
        for (org.aethercode.core.message.Message m : snap.messages()) {
            msgs.add(m.toMap());
        }
        row.put("messages", msgs);
        return row;
    }

    /** R284: helper — resolve the engine's current
     *  snapshot store. Falls back to null when the
     *  engine was built without one (legacy CLI / unit
     *  tests); the list handler treats null as "no
     *  snapshots" and the get handler throws. */
    private org.aethercode.core.compact.SnapshotStore currentSnapshotStore() {
        if (engine == null) return null;
        return engine.snapshotStore();
    }

    /** resolve a {@code "provider/model"} string to a
     *  fresh {@link org.aethercode.core.llm.ChatClient}.
     *  Used by the workflow executor's SkillInvoker to
     *  build a per-agent ChatClient for child sessions
     *  (the agent's frontmatter {@code model:} field
     *  declares the binding). Also used by
     *  {@link #switchProvider} to hot-swap the engine's
     *  client.
     *
     *  <p>The format is {@code "provider/model"} where
     *  {@code provider} is a key in
     *  {@link #providerRegistry} and {@code model} is one
     *  of the provider's declared model ids. A model
     *  without a {@code "provider/"} prefix is treated as
     *  the current provider's model (handy for
     *  providers.yaml's
     *  {@code defaultModel: model-id} that doesn't carry
     *  the prefix). When the resolver is null, returns
     *  {@code null} (the caller falls back to the engine's
     *  default client). Throws on a malformed string
     *  (empty model). The actual ChatClient construction
     *  is delegated to the injected
     *  {@link #chatClientResolver} so this module does
     *  NOT need to depend on the engine-springai
     *  implementation. */
    org.aethercode.core.llm.ChatClient resolveChatClient(String providerModel) {
        if (providerModel == null || providerModel.isBlank()) return null;
        var resolver = chatClientResolver;
        if (resolver == null) return null;
        // A model without a "provider/" prefix is
        // ambiguous: it's resolved against the
        // CURRENT provider. The SkillInvoker in
        // runWorkflow usually passes the
        // already-prefixed "provider/model" string
        // (because the agent.md frontmatter uses
        // the same shape), so this branch is the
        // exception. The resolver knows how to
        // translate the bare model id into a
        // ChatClient when needed.
        int slash = providerModel.indexOf('/');
        if (slash < 0) {
            // No provider prefix; prepend the
            // current provider name so the
            // resolver gets a fully-qualified
            // "provider/model" string.
            String providerName = currentProviderName;
            if (providerName == null || providerName.isBlank()) {
                if (providerRegistry == null) return null;
                var def = providerRegistry.defaultProvider();
                if (def.isEmpty()) return null;
                providerName = def.get().name();
            }
            providerModel = providerName + "/" + providerModel;
        }
        // The model portion is required. An
        // empty model after the slash would
        // produce a malformed ChatClient.
        int lastSlash = providerModel.lastIndexOf('/');
        if (lastSlash < 0 || lastSlash == providerModel.length() - 1) {
            throw new IllegalArgumentException(
                    "model is empty in: " + providerModel);
        }
        return resolver.apply(providerModel);
    }

    /** switch the active provider + model
     *  at runtime. The engine rebuilds its
     *  ChatClient on the fly (the next query uses
     *  the new spec); an in-flight query keeps
     *  using the old ChatClient until it
     *  completes. Returns the new currentProvider
     *  + currentModel so the renderer can update
     *  its picker without a follow-up listProviders
     *  round-trip. */
    @SuppressWarnings("unchecked")
    public Object switchProvider(Object params) {
        Map<String, Object> p = asMap(params);
        String providerName = stringOrThrow(p, "provider");
        String modelId = p.get("model") instanceof String s && !s.isBlank() ? s : null;
        // R285: optional variant name. When omitted,
        // the engine keeps its current variant (or
        // null = bundled default). When present, the
        // engine sets it BEFORE building the
        // ChatClient so the new client's options pick
        // up the variant's temperature / maxTokens
        // / reasoningBudget knobs.
        String variantName = p.get("variant") instanceof String s && !s.isBlank() ? s : null;
        org.aethercode.core.providers.ProviderRegistry reg = providerRegistry;
        if (reg == null) {
            throw new JsonRpcProtocolException(
                    "switchProvider unavailable: provider registry not wired",
                    JsonRpcError.of(JsonRpcError.ENGINE_ERROR,
                            "no provider registry; restart with --provider or a providers.yaml"));
        }
        org.aethercode.core.providers.ProviderSpec spec = reg.get(providerName)
                .orElseThrow(() -> new JsonRpcProtocolException(
                        "unknown provider: " + providerName,
                        JsonRpcError.of(JsonRpcError.INVALID_PARAMS,
                                "available: " + reg.list().stream()
                                        .map(org.aethercode.core.providers.ProviderSpec::name)
                                        .toList())));
        if (modelId == null) modelId = spec.defaultModel();
        if (modelId == null || modelId.isBlank()) {
            throw new JsonRpcProtocolException(
                    "no model specified and provider has no default",
                    JsonRpcError.of(JsonRpcError.INVALID_PARAMS,
                            "provider " + providerName + " defaultModel is unset"));
        }
        // build the new ChatClient via
        // resolveChatClient and actually swap it
        // on the engine (the legacy stub only
        // updated the metadata fields —queries
        // still ran on the engine's original
        // client). the legacy version also enables this code
        // path for the per-agent child sessions
        // (the same helper resolves an agent's
        // frontmatter model into a ChatClient).
        try {
            // R285: install the variant BEFORE
            // building the ChatClient so the new
            // client's temperature / maxTokens
            // are picked up on the very first call.
            // mainLoopModelName() below resets
            // currentVariant=null for the model
            // change; we set it AFTER so the
            // caller-supplied variant survives.
            if (variantName != null) {
                engine.setVariant(variantName);
            }
            org.aethercode.core.llm.ChatClient newClient =
                    resolveChatClient(providerName + "/" + modelId);
            if (newClient != null) {
                engine.setChatClient(newClient);
            }
            // R285: mainLoopModelName is the
            // single source of truth for "the user
            // switched model" — call it whenever
            // the model id changes, even when no
            // new chat client was built. Tests
            // that hot-swap the model via the
            // switchProvider RPC expect the
            // variant to reset (the new model
            // might not carry the old variant);
            // tests that don't swap the chat
            // client (e.g. a stub resolver) still
            // expect the model-driven side
            // effects. mainLoopModelName is a
            // no-op when m equals the current
            // mainLoopModel, so this branch
            // doesn't double-fire on a
            // no-op switch.
            if (!modelId.equals(engine.appState().mainLoopModel())) {
                engine.mainLoopModelName(modelId);
                if (variantName != null) {
                    engine.setVariant(variantName);
                }
            }
            if (newClient != null) {
                // R283: the engine's pre-flight
                // compact consults the registry's
                // per-model CompactConfig. After a
                // successful switch, the (provider, model)
                // fields must point at the new pair —
                // mainLoopModelName() does it, but only
                // when setProviderRefreshed() has
                // already happened; for the boot-time
                // path (when setProviderRegistry()
                // ran with no current model yet), do
                // it explicitly here.
                if (engine.compactRegistry() == null
                        && providerRegistry != null) {
                    engine.setCompactRegistry(
                            providerRegistry, providerName, modelId);
                }
            }
        } catch (Exception e) {
            throw new JsonRpcProtocolException(
                    "switchProvider failed to build client: " + e.getMessage(),
                    JsonRpcError.of(JsonRpcError.ENGINE_ERROR, e.getMessage()));
        }
        this.currentProviderName = providerName;
        this.currentModelId = modelId;
        // R285: when the caller omits "variant", we
        // KEEP the engine's current variant (so a
        // "/model glm/glm-4-flash" pick doesn't reset
        // the user's Quality dropdown). When the
        // caller passes a variant name, that wins.
        // Reading from engine.currentVariant() (not
        // variantName) keeps the RPC layer's view in
        // sync with the engine's.
        this.currentVariant = engine.currentVariant();
        LOG.info("provider switched: {} / {} (variant={})", providerName, modelId, currentVariant);
        java.util.Map<String, Object> resp = new java.util.LinkedHashMap<>();
        resp.put("ok", true);
        resp.put("provider", providerName);
        resp.put("model", modelId);
        resp.put("variant", currentVariant);
        // R285: include the active variant knobs so
        // the renderer's "Quality" dropdown can
        // show the actual temperature / maxTokens
        // / extended-thinking state without a
        // follow-up call. Falls back to the
        // bundled default when the registry isn't
        // wired or the variant name doesn't match.
        org.aethercode.core.providers.Variant activeVariant = engine.getActiveVariant();
        java.util.Map<String, Object> variantRow = new java.util.LinkedHashMap<>();
        variantRow.put("name", activeVariant.name());
        variantRow.put("description", activeVariant.description());
        variantRow.put("temperature", activeVariant.temperature());
        variantRow.put("maxTokens", activeVariant.maxTokens());
        variantRow.put("reasoningBudget", activeVariant.reasoningBudget());
        variantRow.put("extendedThinking", activeVariant.extendedThinking());
        resp.put("activeVariant", variantRow);
        return resp;
    }

    /**
     * R285: switch ONLY the variant, keeping the
     * current provider + model. Useful when the
     * user has just picked a new "Quality" preset
     * from the picker without changing which model
     * they're on. The renderer calls this from the
     * Quality dropdown; switchProvider is reserved
     * for the model-picker row.
     *
     * <p>The response shape mirrors switchProvider's
     * tail so the renderer's state update path
     * (which already handles {@code variant} +
     * {@code activeVariant}) works without a
     * conditional.
     */
    @SuppressWarnings("unchecked")
    public Object switchVariant(Object params) {
        Map<String, Object> p = asMap(params);
        if (engine == null) {
            throw new JsonRpcProtocolException(
                    "switchVariant unavailable: no engine wired",
                    JsonRpcError.of(JsonRpcError.ENGINE_ERROR,
                            "no engine; the daemon needs an AetherCodeEngine on startup"));
        }
        String variantName = p.get("variant") instanceof String s && !s.isBlank() ? s : null;
        engine.setVariant(variantName);
        this.currentVariant = engine.currentVariant();
        LOG.info("variant switched: {}", currentVariant);
        java.util.Map<String, Object> resp = new java.util.LinkedHashMap<>();
        resp.put("ok", true);
        resp.put("variant", currentVariant);
        org.aethercode.core.providers.Variant activeVariant = engine.getActiveVariant();
        java.util.Map<String, Object> variantRow = new java.util.LinkedHashMap<>();
        variantRow.put("name", activeVariant.name());
        variantRow.put("description", activeVariant.description());
        variantRow.put("temperature", activeVariant.temperature());
        variantRow.put("maxTokens", activeVariant.maxTokens());
        variantRow.put("reasoningBudget", activeVariant.reasoningBudget());
        variantRow.put("extendedThinking", activeVariant.extendedThinking());
        resp.put("activeVariant", variantRow);
        return resp;
    }

    // ------------------------------------------------------------------
    // R379 — the three gaps the TUI used to refuse
    // ------------------------------------------------------------------
    //
    // Until R379 the TUI's refusal table carried three entries
    // (agent/setDefault, rewind, session/tokens). Each was a REAL
    // gap in the daemon — not a name mismatch — so the honest fix
    // was to build the capability, not to reword the refusal.
    // ------------------------------------------------------------------

    /** R379: mark an agent as the session default.
     *
     *  <p>Params: {@code {name}}. A missing / empty name CLEARS
     *  the default. Response: {@code {ok, defaultAgent}} — the
     *  RESOLVED name, never the request (the same rule R377
     *  applied to the variant). */
    public Object setDefaultAgent(Object params) {
        Map<String, Object> p = asMap(params);
        String name = p.get("name") instanceof String s ? s.trim() : "";
        var reg = engine == null ? null : engine.agentRegistry();
        if (reg == null) {
            throw new JsonRpcProtocolException(
                    "agent/setDefault unavailable: no agent registry wired",
                    JsonRpcError.of(JsonRpcError.ENGINE_ERROR,
                            "start the daemon with --agents-dir or agentsDir in the engine builder"));
        }
        String resolved;
        try {
            resolved = engine.setDefaultAgent(name.isEmpty() ? null : name);
        } catch (IllegalArgumentException e) {
            return Map.of("ok", false, "error", e.getMessage());
        } catch (IllegalStateException e) {
            throw new JsonRpcProtocolException(
                    "agent/setDefault unavailable: " + e.getMessage(),
                    JsonRpcError.of(JsonRpcError.ENGINE_ERROR, e.getMessage()));
        } catch (java.io.IOException e) {
            throw new JsonRpcProtocolException(
                    "agent/setDefault failed: " + e.getMessage(),
                    JsonRpcError.of(JsonRpcError.ENGINE_ERROR, e.getMessage()));
        }
        return Map.of("ok", true, "defaultAgent", resolved);
    }

    /** R379: roll the transcript back to an earlier user message.
     *
     *  <p>Params: {@code {target}} — a 0-based index into the
     *  sequence of USER messages. Response:
     *  {@code {ok, target, kept, removed, transcriptSize}}, or
     *  {@code {ok: false, reason}} when no such user message
     *  exists. */
    public Object rewind(Object params) {
        Map<String, Object> p = asMap(params);
        Object raw = p.get("target");
        int target;
        if (raw instanceof Number n) {
            target = n.intValue();
        } else if (raw instanceof String s) {
            try {
                target = Integer.parseInt(s.trim());
            } catch (NumberFormatException e) {
                throw invalidParams("target must be an integer, got " + s);
            }
        } else {
            throw invalidParams("missing required integer field: target");
        }
        if (engine == null) {
            throw new JsonRpcProtocolException(
                    "rewind unavailable: no engine wired",
                    JsonRpcError.of(JsonRpcError.ENGINE_ERROR,
                            "no engine; the daemon needs an AetherCodeEngine on startup"));
        }
        try {
            return engine.rewind(target);
        } catch (IllegalArgumentException e) {
            return Map.of("ok", false, "reason", e.getMessage());
        } catch (java.io.IOException e) {
            throw new JsonRpcProtocolException(
                    "rewind failed: " + e.getMessage(),
                    JsonRpcError.of(JsonRpcError.ENGINE_ERROR, e.getMessage()));
        }
    }

    /**
     * R406: THE FILE LIST'S COVERAGE, ON THE WIRE.
     *
     * <p>★ DERIVED, NEVER HAND-WRITTEN ★ the covered set is
     * {@link CodeCheckpointStore#writeTools()} — the very map the file
     * list is derived from — so the note cannot claim more than the
     * implementation does. A hand-written "the tools we cover" list is
     * a SECOND list, and a second list drifts (R380).
     *
     * <p>★ WHY THE WIRE HAS TO SAY IT ★ the file list is what a rewind
     * can undo. The shell writes files too ({@code echo x > f},
     * {@code sed -i}), and a shell call names no file, so those writes
     * are invisible to the snapshot. A menu that lists files without
     * saying so implies "these are all the files that changed" — and
     * the user would rewind, find a shell-written file still modified,
     * and conclude the feature is broken.
     *
     * <p>★ R506: THE COVERAGE CARRIES FACTS, NOT A SENTENCE ★ this used to
     * publish an English note ("the file list covers the files written
     * through file_edit, ..."), and NOBODY READ IT: the desktop builds its
     * own Chinese sentence from {@code shellCovered} and
     * {@code coveredTools}, and the TUI does not show the coverage at all.
     * ⇒ A sentence on the wire that every client ignores is a second copy
     * of a fact the clients already have — and the mock in the desktop
     * even kept a copy of that sentence, which is a copy of a copy.
     *
     * @return the coverage object, identical on every checkpoint surface
     */
    private static Map<String, Object> filesCoverage() {
        Map<String, String> tools = CodeCheckpointStore.writeTools();
        List<String> covered = new ArrayList<>(tools.keySet());
        java.util.Collections.sort(covered);
        boolean shellCovered = tools.containsKey("bash");
        Map<String, Object> cov = new LinkedHashMap<>();
        cov.put("coveredTools", covered);
        cov.put("shellCovered", shellCovered);
        return cov;
    }

    /**
     * R388n: list the CODE checkpoints — the files, at each user turn.
     *
     * <p>Claude Code's rewind menu offers "Restore code and
     * conversation" / "Restore conversation" / "Restore code". Only the
     * conversation half existed ({@code rewind}); the code half had no
     * backend at all — the pre-existing {@code CheckpointStore} stored
     * messages and no files, and nothing referenced it.
     *
     * <p>The checkpoints are DERIVED from the transcript's tool calls, so
     * there is no second bookkeeping path that could disagree with what
     * actually happened.
     *
     * <p>Response: {@code {ok, checkpoints: [{id, userMessageIndex,
     * summary, files: [...]}]}}.
     */
    public Object checkpointsList(Object params) {
        Map<String, Object> p = asMap(params);
        String sid = p.get("sessionId") instanceof String s && !s.isBlank() ? s : null;
        AetherCodeEngine target = resolveRpcTarget(sid);
        if (target == null) {
            return Map.of("ok", false, "error", "no such sessionId: " + sid);
        }
        java.util.List<Map<String, Object>> out = new java.util.ArrayList<>();
        for (var cp : target.codeCheckpoints()) {
            java.util.List<Map<String, Object>> files = new java.util.ArrayList<>();
            for (var fs : cp.files()) {
                java.util.Map<String, Object> f = new java.util.LinkedHashMap<>();
                f.put("path", fs.path().toString());
                f.put("name", fs.label());
                // `restorable` is false for a binary / unreadable file:
                // the restore SKIPS it and says so, rather than writing
                // mangled bytes back.
                f.put("restorable", fs.content() != null || fs.created());
                f.put("created", fs.created());
                files.add(f);
            }
            // ★ R388s: THE PREVIEW GOES ON THE WIRE ★
            //
            // The user asked what a point would undo BEFORE choosing it,
            // and the renderer cannot answer that on its own: it never
            // had the snapshot. So the daemon — which holds both the
            // snapshot and the live file — computes it.
            //
            // The preview is a LIST of per-file facts, and each one may
            // be UNKNOWN. That is not a zero: a binary file, an
            // unreadable path, a file that is now a directory — the
            // restore skips those, and "I do not know" is the honest
            // answer. Reporting 0 would be a number the user could act
            // on and it would be wrong.
            java.util.List<Map<String, Object>> preview = new java.util.ArrayList<>();
            int changedFiles = 0;
            int changedLines = 0;
            boolean anyUnknown = false;
            for (var pv : target.previewCodeCheckpoint(cp.id())) {
                java.util.Map<String, Object> pm = new java.util.LinkedHashMap<>();
                pm.put("name", pv.name());
                pm.put("linesNow", pv.linesNow());
                pm.put("linesDelta", pv.linesDelta());
                pm.put("created", pv.created());
                pm.put("known", pv.isKnown());
                // ★ R506: THE REASON IS A CODE, AND THE WORDS ARE THE
                // RENDERER'S ★ this used to be an English SENTENCE
                // ("not restorable"), and the desktop dropped it inside a
                // Chinese one — the user read 不知道（not restorable）. The
                // daemon says WHICH reason; the renderer says what it is
                // called in the user's language.
                pm.put("noteStatus", pv.note() == null ? null : pv.note().wire());
                pm.put("noteDetail", pv.noteDetail());
                preview.add(pm);
                if (!pv.isKnown()) {
                    anyUnknown = true;
                    continue;
                }
                if (pv.wouldChange()) {
                    changedFiles++;
                    changedLines += pv.linesDelta();
                }
            }
            java.util.Map<String, Object> row = new java.util.LinkedHashMap<>();
            row.put("id", cp.id());
            row.put("userMessageIndex", cp.userMessageIndex());
            row.put("transcriptIndex", cp.transcriptIndex());
            row.put("summary", cp.summary() == null ? "" : cp.summary());
            // ★ R403: THE KIND GOES ON THE WIRE ★ A turn point and a
            // cancel point are DIFFERENT things ("a new turn was about
            // to start" vs "the run was stopped here"), and only the
            // daemon knows which one a point is. A renderer that had to
            // guess from the summary text would be reading prose as a
            // contract.
            row.put("kind", cp.kind() == null ? "turn" : cp.kind());
            row.put("files", files);
            row.put("preview", preview);
            row.put("changedFiles", changedFiles);
            row.put("changedLines", changedLines);
            // The user must be able to tell "nothing would change" from
            // "we could not tell". So the flag is on the wire.
            row.put("previewComplete", !anyUnknown);
            out.add(row);
        }
        // ★ THE EVICTED COUNT GOES ON THE WIRE ★
        //
        // The store is BOUNDED (CodeCheckpointStore.MAX_CHECKPOINTS) —
        // each checkpoint holds a full copy of every file the session
        // has touched, so an unbounded store is a quadratic memory
        // leak. The oldest checkpoints are dropped when the bound is
        // reached.
        //
        // So the list the user sees is NOT the whole history, and a
        // menu that silently starts at "point 40" looks like the
        // daemon lost the session's history. The count lets the
        // renderer say so.
        java.util.Map<String, Object> res = new java.util.LinkedHashMap<>();
        res.put("ok", true);
        res.put("checkpoints", out);
        res.put("evicted", target.codeCheckpointsEvicted());
        // ★ R406: THE COVERAGE GOES ON THE WIRE ★ the file list is what
        // a rewind can undo, and it does not cover every write channel
        // (the shell writes files and names none). A renderer that shows
        // the files without saying so implies "these are all the files
        // that changed" — so the daemon states the coverage, derived from
        // the same map the list is derived from.
        res.put("filesCoverage", filesCoverage());
        return res;
    }

    /**
     * R388n: restore the FILES to a checkpoint's state.
     *
     * <p>Only the code is restored — the transcript is the separate
     * {@code rewind} RPC, and the menu offers the two separately for
     * exactly that reason.
     *
     * <p>The answer reports WHAT HAPPENED: the files restored, the files
     * deleted (the session created them, so they go), the files skipped
     * (binary / unreadable), and the files that failed. A restore that
     * claims success while silently leaving a file modified is the
     * silent-degradation shape.
     */
    /**
     * R388n: restore a checkpoint — the FILES, the CONVERSATION, or
     * both.
     *
     * <p>Claude Code's rewind menu offers three restores: "Restore code
     * and conversation", "Restore conversation", "Restore code". The
     * daemon originally had only the files half, under a separate
     * {@code rewind} RPC that took a user-message ORDINAL.
     *
     * <p>★ The ORDINAL and the CHECKPOINT are different addressing. ★
     * An ordinal is re-derived from the transcript by counting
     * user-role messages; a checkpoint records the transcript POSITION
     * it was taken at. The menu says "checkpoint 3" — so it must be the
     * checkpoint's own position, or a compaction notice that landed
     * between two turns would shift the rewind by a message and the
     * feature would look like it worked while corrupting the
     * conversation.
     *
     * <p>Params: {@code {id, scope?}} where {@code scope} is
     * {@code "code"} (the files only — the default), {@code
     * "conversation"} (the transcript only), or {@code "both"}.
     *
     * <p>The answer reports WHAT HAPPENED: the files restored, the
     * files deleted (the session created them, so they go), the files
     * skipped (binary / unreadable / links the restore refused to write
     * through — the {@code links} field says which of them were links
     * and what kind), the files that failed, and how many messages the
     * conversation rollback removed. A restore that claims success while
     * silently leaving a file modified is the silent-degradation shape.
     */
    public Object checkpointsRestore(Object params) {
        Map<String, Object> p = asMap(params);
        String id = stringOrThrow(p, "id");
        String scope = p.get("scope") instanceof String s && !s.isBlank()
                ? s.trim().toLowerCase(Locale.ROOT)
                : "code";
        boolean touchesCode = "code".equals(scope) || "both".equals(scope);
        boolean touchesConversation = "conversation".equals(scope) || "both".equals(scope);
        if (!touchesCode && !touchesConversation) {
            throw invalidParams("scope must be one of: code, conversation, both — got " + scope);
        }
        String sid = p.get("sessionId") instanceof String s && !s.isBlank() ? s : null;
        AetherCodeEngine target = resolveRpcTarget(sid);
        if (target == null) {
            return Map.of("ok", false, "error", "no such sessionId: " + sid);
        }
        java.util.Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("ok", true);
        out.put("id", id);
        out.put("scope", scope);
        // The file outcome. Present only when the code was in scope —
        // an empty list would read as "nothing was restored" when the
        // code was never touched.
        if (touchesCode) {
            try {
                var result = target.restoreCodeCheckpoint(id);
                out.put("restored", result.restored());
                out.put("deleted", result.deleted());
                // ★ R419r (A9): THE COUNT THE USER ASKS FOR ★ the
                // question behind a restore is "how many files did you
                // NOT put back?" — so the wire's `skipped` is the UNION
                // of "we never captured its content" and "it is a link
                // and we refused to write through it". A renderer that
                // only reads `skipped` still gets the right COUNT; a
                // renderer that wants the reason reads `links`.
                java.util.List<String> notRestored = new java.util.ArrayList<>(result.skipped());
                java.util.List<java.util.Map<String, Object>> linkDetails = new java.util.ArrayList<>();
                for (var l : result.links()) {
                    notRestored.add(l.label());
                    java.util.Map<String, Object> d = new java.util.LinkedHashMap<>();
                    d.put("name", l.label());
                    d.put("kind", l.kind().wire());
                    linkDetails.add(d);
                }
                out.put("skipped", notRestored);
                out.put("links", linkDetails);
                out.put("skippedCount", result.skippedTotal());
                out.put("failed", result.failed());
                out.put("changed", result.changed());
                // ★ R406: THE RESTORE IS SCOPED TO WHAT IT COVERED ★
                // "restored: [a.txt]" reads as "the tree is back to the
                // checkpoint" — but a file the session wrote through the
                // shell was never in the snapshot, so it is still
                // modified after the restore. The restore says what it
                // covers, with the same derived coverage the list
                // carries.
                out.put("filesCoverage", filesCoverage());
            } catch (IllegalArgumentException e) {
                out.put("ok", false);
                out.put("reason", e.getMessage());
                return out;
            }
        }
        // The conversation outcome. Same rule: present only when the
        // conversation was in scope.
        if (touchesConversation) {
            try {
                java.util.Map<String, Object> conv = target.restoreConversationTo(id);
                out.put("conversation", conv);
            } catch (IllegalArgumentException e) {
                out.put("ok", false);
                out.put("reason", e.getMessage());
                return out;
            } catch (java.io.IOException e) {
                out.put("ok", false);
                out.put("reason", "conversation rollback failed: " + e.getMessage());
                return out;
            }
        }
        return out;
    }

    /**
     * R388n: "summarize from here" / "summarize up to here".
     *
     * <p>Claude Code's rewind menu offers both. The daemon had NO
     * summarisation of a transcript PREFIX: the {@code summary} RPC is
     * a task-stats snapshot, and {@code compact} is the automatic,
     * context-window-gated compaction. Neither is the user's explicit
     * request.
     *
     * <p>Params: EITHER {@code {checkpointId, mode}} — the menu's
     * path, anchored on the checkpoint's own transcript position — OR
     * {@code {target, mode}}, the legacy path by user-turn ordinal.
     *
     * <p>{@code mode} is {@code "from"} (keep the tail) or {@code
     * "up_to"} (keep the head). Response: {@code {ok, target,
     * summarized, kept, transcriptSize}}.
     */
    public Object checkpointsSummarize(Object params) {
        Map<String, Object> p = asMap(params);
        String mode = p.get("mode") instanceof String s ? s.trim() : "from";
        boolean keepAfter = !"up_to".equals(mode) && !"upto".equals(mode) && !"up-to".equals(mode);
        String sid = p.get("sessionId") instanceof String ss && !ss.isBlank() ? ss : null;
        AetherCodeEngine target2 = resolveRpcTarget(sid);
        if (target2 == null) {
            return Map.of("ok", false, "error", "no such sessionId: " + sid);
        }
        try {
            // ★ The checkpoint path comes FIRST. ★ When both a
            // checkpointId and a target are present, the checkpoint
            // wins — it addresses a recorded position, the ordinal is
            // re-derived, and the menu's "at this point" is the
            // checkpoint's.
            Object cpId = p.get("checkpointId");
            if (cpId instanceof String cs && !cs.isBlank()) {
                java.util.Map<String, Object> out = target2.summarizeAtCheckpoint(cs, keepAfter);
                out.put("checkpointId", cs);
                return out;
            }
            Object raw = p.get("target");
            int target;
            if (raw instanceof Number n) {
                target = n.intValue();
            } else if (raw instanceof String s) {
                try {
                    target = Integer.parseInt(s.trim());
                } catch (NumberFormatException e) {
                    throw invalidParams("target must be an integer, got " + s);
                }
            } else {
                throw invalidParams("missing required field: checkpointId or target");
            }
            return target2.summarizeFrom(target, keepAfter);
        } catch (IllegalArgumentException e) {
            return Map.of("ok", false, "reason", e.getMessage());
        } catch (IllegalStateException e) {
            // The summariser refused — and the conversation was NOT
            // changed. Saying so is the honest answer; a silent
            // success would leave the user believing the transcript
            // changed when it did not.
            return Map.of("ok", false, "reason", e.getMessage());
        } catch (java.io.IOException e) {
            throw new JsonRpcProtocolException(
                    "summarize failed: " + e.getMessage(),
                    JsonRpcError.of(JsonRpcError.ENGINE_ERROR, e.getMessage()));
        }
    }

    /** R379: per-session token usage.
     *
     *  <p>Params: {@code {sessionId?}} — the active session when
     *  omitted. Response: {@code {ok, sessionId, input, output,
     *  total, costUsd, byModel}}. */
    public Object sessionTokens(Object params) {
        Map<String, Object> p = asMap(params);
        String sessionId = p.get("sessionId") instanceof String s && !s.isBlank()
                ? s
                : (engine == null ? "" : engine.appState().sessionId());
        var tracker = engine == null ? null : engine.costTracker();
        if (tracker == null) {
            return Map.of("ok", false, "error", "no cost tracker wired");
        }
        var s = tracker.sessionSummary(sessionId);
        java.util.Map<String, Object> byModel = new java.util.LinkedHashMap<>();
        for (var e : s.byModel().entrySet()) {
            byModel.put(e.getKey(), Map.of(
                    "inputTokens", e.getValue().inputTokens(),
                    "outputTokens", e.getValue().outputTokens(),
                    "totalTokens", e.getValue().totalTokens(),
                    "costUsd", e.getValue().costUsd()));
        }
        java.util.Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("ok", true);
        out.put("sessionId", sessionId);
        out.put("input", s.totalInput());
        out.put("output", s.totalOutput());
        out.put("total", s.totalInput() + s.totalOutput());
        out.put("costUsd", s.totalCostUsd());
        out.put("byModel", byModel);
        return out;
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static Map<String, Object> asMap(Object params) {
        // null params means "no params" per JSON-RPC 2.0.
        // the legacy dispatcher threw "params object is
        // required" for any no-arg RPC, which broke the TUI's
        // `getState` boot path (the TUI calls getState with
        // no params and got rpc error -32602). Return an
        // empty map so callers can read fields with the
        // usual `p.get(...)` and just see null/missing.
        // The legacy strict mode is preserved for explicit
        // empty-object calls ({}) — those still pass the
        // instanceof check below.
        if (params == null) {
            return java.util.Collections.emptyMap();
        }
        if (!(params instanceof Map)) {
            throw invalidParams("params must be an object, got " + params.getClass().getSimpleName());
        }
        return (Map<String, Object>) params;
    }

    private static String stringOrThrow(Map<String, Object> p, String key) {
        Object v = p.get(key);
        if (v == null) throw invalidParams("missing required string field: " + key);
        return v.toString();
    }

    private static JsonRpcProtocolException invalidParams(String detail) {
        return new JsonRpcProtocolException("invalid params", JsonRpcError.invalidParams(detail));
    }

    /**
     * R384: THE ONE builder for a {@code run_end} wire frame.
     *
     * <p>A {@code run_end} frame has a CONTRACT, and it used to be
     * written down in {@code eventToMap} while <b>three</b> different
     * code paths assembled the frame:
     *
     * <ol>
     *   <li>{@code eventToMap} — the engine's own {@code RunEnd};</li>
     *   <li>the R745 synthetic terminal (the consumer ran out of events
     *       without a {@code RunEnd});</li>
     *   <li>the {@code catch (Throwable)} terminal.</li>
     * </ol>
     *
     * <p>The two synthetic ones assembled the frame by hand and
     * <b>omitted {@code stopKind}</b> — the very field R383 put on the
     * wire. That is not cosmetic. R383 made "the verdict comes from the
     * daemon" the RULE, so a client that reads {@code isError} and
     * expects a {@code stopKind} beside it gets {@code undefined} on
     * exactly those two paths — and the desktop's wire-first path then
     * collapses the precise kind ({@code no_run_end}) into the generic
     * one ({@code error}), which is a diagnosis the user cannot act on.
     *
     * <p>So the contract is stated ONCE, here:
     * <ul>
     *   <li>{@code type} = {@code "run_end"};</li>
     *   <li>{@code stopReason} — the raw, possibly decorated reason;</li>
     *   <li>{@code stopKind} — the engine's canonical bare kind,
     *       <b>always</b> present, so a client never has to re-parse;</li>
     *   <li>{@code isError} + {@code error} — present exactly when the
     *       engine's taxonomy says "failure"
     *       ({@link StreamEvent.RunEnd#isErrorOutcome()}).</li>
     * </ul>
     *
     * <p>Both the kind and the verdict come from the engine's own
     * taxonomy — never a hand-rolled {@code startsWith} (R743's lesson).
     *
     * @param stopReason the raw stop reason (may be decorated)
     * @param errorDetail a human-readable cause for the {@code error}
     *        field; {@code null} means "use the stop reason"
     * @return the wire frame
     */
    static Map<String, Object> runEndFrame(String stopReason, String errorDetail) {
        StreamEvent.RunEnd re = new StreamEvent.RunEnd(stopReason, List.of());
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("type", "run_end");
        r.put("stopReason", stopReason);
        r.put("stopKind", re.bareKind());
        if (re.isErrorOutcome()) {
            r.put("isError", true);
            r.put("error", errorDetail != null ? errorDetail : stopReason);
        }
        return r;
    }

    /** Render a {@link StreamEvent} as a plain Map for the wire. */
    private static Map<String, Object> eventToMap(StreamEvent ev) {
        Map<String, Object> r = new LinkedHashMap<>();
        if (ev instanceof StreamEvent.RunStart rs) {
            r.put("type",  "run_start");
            r.put("runId", rs.runId());
            r.put("model", rs.model());
            // R401: the daemon's verdict for this turn, on the wire.
            // The renderer must NOT re-derive it (the R385 rule: the
            // verdict comes from the daemon) — it displays these and
            // lets the user override via `setProfile`.
            r.put("intent",      rs.intent());
            r.put("intentLabel", rs.intentLabel());
            r.put("profile",     rs.profile());
            r.put("profileLabel", rs.profileLabel());
            // R412: the WHY behind the verdict. The label says what the
            // agent decided; this says why it decided it — and "why" is
            // the question a user asks when the decision looks wrong.
            r.put("intentReason", rs.intentReason());
            // R491: the VERDICT-LEVEL answer, under the same name
            // `getState` uses — one reader parses either answer.
            r.put("intentRecognized", rs.intentRecognized());
            // R486: the OVERRIDE in force for this run — the user's pin,
            // null when the classifier decides. `getState` publishes the
            // same six fields under the same names, so a client parses the
            // verdict from either answer with ONE reader.
            r.put("profileOverride", rs.profileOverride());
        } else if (ev instanceof StreamEvent.TextDelta td) {
            r.put("type", "text_delta");
            r.put("text", td.text());
        } else if (ev instanceof StreamEvent.ToolUseStart tu) {
            r.put("type",  "tool_use_start");
            r.put("id",    tu.id());
            r.put("name",  tu.name());
            r.put("input", tu.input());
        } else if (ev instanceof StreamEvent.ToolResult tr) {
            r.put("type",    "tool_result");
            r.put("id",      tr.id());
            r.put("content", tr.content());
            r.put("isError", tr.isError());
        } else if (ev instanceof StreamEvent.ToolOutputDelta tod) {
            // streamed tool output. Sent to the desktop so
            // the user sees the command's output live (e.g. an
            // `mvn --version` banner or a long-running `mvn
            // test` log) instead of waiting for the whole tool
            // to complete. The id matches ToolUseStart.id /
            // ToolResult.id of the same call.
            r.put("type", "tool_output_delta");
            r.put("id",   tod.id());
            r.put("text", tod.text());
        } else if (ev instanceof StreamEvent.RunEnd re) {
            // R384: the run_end frame is assembled in ONE place — see
            // {@link #runEndFrame(String, String)}. This branch used to
            // build the frame by hand, which let the two SYNTHETIC
            // terminals (the R745 no_run_end frame and the
            // catch(Throwable) frame) drift away from it — and they did:
            // they omitted `stopKind`, the very field R383 put on the
            // wire. R383 also made "the verdict comes from the daemon"
            // the RULE, so a client that reads `isError` and expects a
            // `stopKind` beside it got `undefined` on exactly those two
            // paths — and the desktop's wire-first path collapsed the
            // precise kind ("no_run_end") into the generic one.
            r.putAll(runEndFrame(re.stopReason(), null));
        } else if (ev instanceof StreamEvent.SideNote sn) {
            r.put("type",    "side_note");
            r.put("kind",    sn.kind());
            r.put("message", sn.message());
        } else if (ev instanceof StreamEvent.SubTaskStart sts) {
            r.put("type",     "sub_task_start");
            r.put("taskId",   sts.taskId());
            r.put("subTaskId", sts.subTaskId());
            r.put("content",  sts.content());
            r.put("status",   sts.status());
        } else if (ev instanceof StreamEvent.SubTaskEnd ste) {
            r.put("type",      "sub_task_end");
            r.put("taskId",    ste.taskId());
            r.put("subTaskId", ste.subTaskId());
            r.put("status",    ste.status());
            r.put("summary",   ste.summary());
        } else {
            r.put("type", "unknown");
            r.put("raw",  ev.toString());
        }
        return r;
    }

    /**
     * pick a one-line summary of a tool's input so the
     * trace panel can answer "what did the tool do?" without keeping
     * the whole input around. Returns a short, human-readable
     * string, or {@code null} if no good field is present.
     *
     * <p>Common "intent" fields are tried in tool-appropriate order:
     * file tools prefer {@code file_path} / {@code path};
     * shell-style tools prefer {@code command};
     * search tools prefer {@code pattern} / {@code query}.
     * Truncates to ~120 chars to keep the trace small.
     */
    static String compactToolInput(String toolName, Map<String, Object> input) {
        if (input == null || input.isEmpty()) return null;
        String[] preferred = switch (toolName == null ? "" : toolName) {
            case "read_file", "write_file", "edit_file", "glob", "list_directory" ->
                new String[]{"file_path", "path", "pattern", "directory"};
            case "bash", "shell" -> new String[]{"command", "cmd", "script"};
            case "grep", "search", "code_search" -> new String[]{"pattern", "query", "regex", "path"};
            case "web_fetch", "fetch" -> new String[]{"url", "uri"};
            case "web_search" -> new String[]{"query", "q"};
            default -> new String[]{"file_path", "path", "command", "query", "pattern", "url", "input"};
        };
        for (String k : preferred) {
            Object v = input.get(k);
            if (v instanceof String s && !s.isBlank()) {
                String one = s.replace('\n', ' ').replace('\r', ' ').trim();
                return one.length() > 120 ? one.substring(0, 117) + "..." : one;
            }
        }
        // Fallback: first string-valued entry, joined.
        for (Object v : input.values()) {
            if (v instanceof String s && !s.isBlank()) {
                String one = s.replace('\n', ' ').replace('\r', ' ').trim();
                return one.length() > 120 ? one.substring(0, 117) + "..." : one;
            }
        }
        return null;
    }

    // model context-window introspection.
    // Returns the current provider + model + their
    // context-window size + current usage. The TUI
    // uses this to display "200.0K / 200.0K (100%)"
    // or "200.0K / 1.0M (20%)" depending on the
    // actual model, instead of hardcoding 1M.
    // The endpoint is read-only — no side effects,
    // safe to call from any UI on a timer.
    public Object getContextInfo(Object params) {
        Map<String, Object> p = asMap(params);
        String sid = p.get("sessionId") instanceof String s && !s.isBlank() ? s : null;
        AetherCodeEngine target = resolveRpcTarget(sid);
        if (target == null) {
            return Map.of("ok", false, "error", "no engine");
        }
        Map<String, Object> resp = new java.util.LinkedHashMap<>();
        resp.put("ok", true);
        resp.put("provider", currentProviderName);
        resp.put("model", currentModelId);
        // Look up the model spec for the context window
        // + max output. Fall back to the appState's
        // currentContextWindow (set via
        // AETHERCODE_MAX_CONTEXT_TOKENS env var on
        // daemon startup).
        int ctxWindow = target.appState().contextWindow();
        int maxOutput = 0;
        if (providerRegistry != null && currentModelId != null) {
            for (org.aethercode.core.providers.ProviderSpec ps : providerRegistry.list()) {
                if (currentProviderName != null && !currentProviderName.equals(ps.name())) continue;
                for (org.aethercode.core.providers.ModelSpec ms : ps.models()) {
                    if (currentModelId.equals(ms.id())) {
                        if (ctxWindow <= 0) ctxWindow = ms.context();
                        maxOutput = ms.maxOutput() > 0 ? ms.maxOutput() : ms.context();
                        break;
                    }
                }
            }
        }
        if (ctxWindow <= 0) ctxWindow = 200_000;  // safe default for unknown models
        resp.put("contextWindow", ctxWindow);
        resp.put("maxOutputTokens", maxOutput);
        // Current usage (best-effort). The transcript
        // length is a proxy for the actual context
        // size — exact char count vs. token count
        // diverges by model, but the TUI just needs
        // a percentage.
        int transcriptChars = 0;
        try {
            for (org.aethercode.core.message.Message m : target.appState().transcript()) {
                for (Object b : m.content()) {
                    if (b instanceof org.aethercode.core.message.ContentBlock.TextBlock t) {
                        transcriptChars += t.text() == null ? 0 : t.text().length();
                    }
                }
            }
        } catch (Exception ignored) {}
        // Rough char-to-token: ~4 chars per token for
        // English. The TUI uses this for the
        // percentage bar; exact is unnecessary.
        int estimatedTokens = transcriptChars / 4;
        resp.put("transcriptChars", transcriptChars);
        resp.put("estimatedTokens", estimatedTokens);
        resp.put("usagePercent", ctxWindow > 0
                ? Math.min(100, (int) (estimatedTokens * 100L / ctxWindow))
                : 0);
        return resp;
    }

    // per-session task summary. The user explicitly
    // asked for "a summary regardless of whether the task
    // ended correctly" — so this RPC always returns the
    // current SessionStats snapshot. Read-only, no side
    // effects. The TUI calls it (a) at the end of every
    // task (in the End-of-task panel) and (b) when the
    // LoopGuardBanner fires (so the user sees a summary
    // even when the engine stopped on a loop-detected).
    // Wire shape:
    //   { ok, sessionId, files_written, files_read,
    //     shell_calls, total_tool_calls, queries,
    //     state, last_error, by_tool: {tool -> count},
    //     summary_text, started_at_ms,
    //     last_activity_at_ms, duration_ms }
    public Object summary(Object params) {
        Map<String, Object> p = asMap(params);
        String sid = p.get("sessionId") instanceof String s && !s.isBlank() ? s : null;
        AetherCodeEngine target = resolveRpcTarget(sid);
        if (target == null) {
            return Map.of("ok", false, "error", "no engine");
        }
        Map<String, Object> snap = new java.util.LinkedHashMap<>();
        snap.put("ok", true);
        snap.put("sessionId", target.appState().sessionId());
        org.aethercode.sdk.SessionStats stats = target.sessionStats();
        if (stats == null) {
            // Defensive: SessionStats is final on the
            // engine, but a future test could null it.
            // Surface an empty summary so the TUI
            // doesn't crash on undefined.
            snap.put("files_written", 0);
            snap.put("files_read", 0);
            snap.put("shell_calls", 0);
            snap.put("total_tool_calls", 0);
            snap.put("queries", 0);
            snap.put("state", "unknown");
            snap.put("last_error", "");
            snap.put("by_tool", java.util.Map.of());
            snap.put("summary_text", "Session stats not wired.");
            snap.put("started_at_ms", 0L);
            snap.put("last_activity_at_ms", 0L);
            snap.put("duration_ms", 0L);
            return snap;
        }
        // Spread the SessionStats wire snapshot into our
        // response (already a LinkedHashMap with stable
        // key order). The TUI JSON parser sees a flat
        // shape that mirrors SessionStats.toWireSnapshot.
        snap.putAll(stats.toWireSnapshot());
        return snap;
    }

    // explicit compact RPC. The TUI's
    // "Suggest Compact" button can call this to trigger
    // a synchronous compaction. Returns a summary
    // so the UI can show "compacted 50 → 12
    // messages". This wraps the existing
    // R140 pre-flight compact which already runs
    // on every query, but exposes it as a
    // manual trigger.
    public Object compactTranscript(Object params) {
        Map<String, Object> p = asMap(params);
        String sid = p.get("sessionId") instanceof String s && !s.isBlank() ? s : null;
        AetherCodeEngine target = resolveRpcTarget(sid);
        if (target == null) {
            return Map.of("ok", false, "error", "no engine");
        }
        try {
            int before = target.appState().transcript().size();
            // R419m: use the same path as compact/run, so the two
            // manual triggers stop telling different stories.
            org.aethercode.core.compact.CompactOutcome outcome =
                    target.compactNow(false);
            int after = target.appState().transcript().size();
            Map<String, Object> resp = new java.util.LinkedHashMap<>();
            resp.put("ok", true);
            resp.put("compactedFrom", before);
            resp.put("compactedTo", after);
            resp.put("messagesCompacted", before - after);
            resp.put("didCompact", outcome.compacted());
            // R419m: say WHY nothing happened (below the trigger
            // band / the summariser declined / no compactor).
            resp.put("reason", outcome.reason());
            resp.put("beforeTokens", outcome.beforeTokens());
            resp.put("afterTokens", outcome.afterTokens());
            // Re-compute usage for the UI to update
            // the bar.
            int transcriptChars = 0;
            for (org.aethercode.core.message.Message m : target.appState().transcript()) {
                for (Object b : m.content()) {
                    if (b instanceof org.aethercode.core.message.ContentBlock.TextBlock t) {
                        transcriptChars += t.text() == null ? 0 : t.text().length();
                    }
                }
            }
            resp.put("transcriptChars", transcriptChars);
            return resp;
        } catch (Exception e) {
            return Map.of("ok", false, "error", e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    // legacy .5 / R149: worktree lifecycle RPCs
    // (Option B). R149 replaces the legacy .5 stub
    // with real `git worktree add` / `git worktree
    // remove` / `git branch -D` invocations. The
    // RPCs now forward `sourceRepo` and `baseBranch`
    // parameters so the user can pick the source
    // repo at add time; `removeWorktree` also takes
    // a `deleteBranch` flag. The manager falls back
    // to the directory-only stub when no source
    // repo is set (logged at WARN so the user knows
    // the worktree isn't real git isolation).
    private final org.aethercode.sdk.WorktreeManager worktreeManager =
            new org.aethercode.sdk.WorktreeManager();

    public Object addWorktree(Object params) {
        Map<String, Object> p = asMap(params);
        String name = p.get("name") instanceof String s && !s.isBlank() ? s : null;
        if (name == null) {
            return Map.of("ok", false, "error", "name required");
        }
        // optional source repo + base
        // branch forwarded to the manager. The
        // nulls are passed through; the manager
        // falls back to the configured sourceRepo
        // (or the env var), and to HEAD when the
        // base branch is null/blank.
        String sourceRepo = p.get("sourceRepo") instanceof String s && !s.isBlank() ? s : null;
        String baseBranch = p.get("baseBranch") instanceof String s && !s.isBlank() ? s : null;
        try {
            org.aethercode.sdk.WorktreeManager.WorktreeState st =
                    worktreeManager.addWorktree(name, sourceRepo, baseBranch);
            // R388: the response carries the SAME
            // verdict fields as toWireSnapshot() — the
            // client must not have to re-derive
            // "is this real isolation?" from the
            // presence of a branch. A stub worktree
            // reports ok:true (the directory WAS
            // created) AND isolated:false (it is not
            // git isolation) — two different questions,
            // two different answers.
            Map<String, Object> resp = new java.util.LinkedHashMap<>();
            resp.put("ok", true);
            resp.put("name", st.name());
            resp.put("path", st.path().toString());
            resp.put("branch", st.branch());
            resp.put("sourceRepo", st.sourceRepo());
            resp.put("isolated", st.isolated());
            resp.put("reason", st.reason());
            return resp;
        } catch (Exception e) {
            return Map.of("ok", false, "error", e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    public Object removeWorktree(Object params) {
        Map<String, Object> p = asMap(params);
        String name = p.get("name") instanceof String s && !s.isBlank() ? s : null;
        if (name == null) {
            return Map.of("ok", false, "error", "name required");
        }
        // optional deleteBranch flag
        // (default true). When false, the worktree
        // is removed but the branch is left
        // around (useful when the user wants to
        // merge it manually later).
        boolean deleteBranch = true;
        if (p.get("deleteBranch") instanceof Boolean b) deleteBranch = b;
        boolean ok = worktreeManager.removeWorktree(name, deleteBranch);
        return Map.of("ok", ok, "name", name);
    }

    /** R388: install the source repo the worktree
     *  manager attaches new worktrees to. The CLI
     *  calls this once at daemon startup from
     *  {@code --worktree-source-repo}. Before R388
     *  there was NO way to configure the daemon's
     *  manager from outside the class — the setter
     *  existed but no production code ever called
     *  it, so the daemon always ran in stub mode
     *  unless the caller passed an explicit
     *  {@code sourceRepo} to every addWorktree call.
     *
     *  <p>Returns the RESOLVED source repo so the
     *  caller can log what the daemon actually ended
     *  up with. */
    public String setWorktreeSourceRepo(String path) {
        worktreeManager.setSourceRepo(path);
        String resolved = worktreeManager.resolvedSourceRepo();
        if (resolved == null) {
            LOG.warn("R388: no worktree source repo configured — worktrees will be "
                    + "plain directories, NOT git-isolated. Pass --worktree-source-repo "
                    + "or set AETHERCODE_WORKTREE_SOURCE_REPO.");
        } else {
            LOG.info("R388: worktree source repo = {}", resolved);
        }
        return resolved;
    }

    /** R388: report the worktree configuration. The
     *  desktop / TUI use this to show whether git
     *  isolation is AVAILABLE in this daemon, instead
     *  of each client re-deriving it from the absence
     *  of a branch (R383's lesson: the verdict comes
     *  from the daemon). */
    public Object worktreeStatus(Object params) {
        Map<String, Object> resp = new java.util.LinkedHashMap<>();
        resp.put("ok", true);
        String resolved = worktreeManager.resolvedSourceRepo();
        resp.put("sourceRepo", resolved);
        resp.put("root", worktreeManager.root().toString());
        // R388: `available` is the single boolean the
        // client needs: "can this daemon create REAL
        // git-isolated worktrees?" The manager owns the
        // probe — the protocol layer does not
        // re-implement it (two copies of a probe
        // drift).
        boolean available = worktreeManager.isolationAvailable();
        resp.put("available", available);
        if (!available) {
            resp.put("reason", worktreeManager.isolationUnavailableReason());
        }
        return resp;
    }

    /** R388c: merge a worktree's branch back into a target
     *  branch, and optionally clean the worktree up.
     *
     *  <p>The lifecycle had a hole before this: a user
     *  could create a worktree, work in it, and push — but
     *  there was no supported way to bring the work HOME.
     *  The worktree and its branch lingered forever.
     *
     *  <p>Deliberately conservative: it does not push, does
     *  not delete the branch unless asked, and REFUSES a
     *  dirty worktree (removing it would destroy
     *  uncommitted work). A refusal leaves everything
     *  exactly as it was.
     *
     *  <p>Returns {@code merged: false} with a reason
     *  rather than throwing, so the client can show the
     *  reason to the user. */
    public Object mergeWorktree(Object params) {
        Map<String, Object> p = asMap(params);
        String name = p.get("name") instanceof String s && !s.isBlank() ? s : null;
        if (name == null) {
            return Map.of("ok", false, "error", "name required");
        }
        String targetBranch = p.get("targetBranch") instanceof String s && !s.isBlank() ? s : null;
        // R388c: the DEFAULTS matter. Removing the worktree
        // after a successful merge is what "close" means,
        // but deleting the branch is destructive — the user
        // may want to keep it (a tag, a shared branch, a
        // worktree they still have open elsewhere). So:
        // removeWorktree defaults to TRUE, deleteBranch to
        // FALSE.
        boolean removeWorktree = !p.containsKey("removeWorktree")
                || Boolean.TRUE.equals(p.get("removeWorktree"));
        boolean deleteBranch = Boolean.TRUE.equals(p.get("deleteBranch"));
        try {
            org.aethercode.sdk.WorktreeManager.MergeResult r =
                    worktreeManager.mergeWorktree(name, targetBranch, removeWorktree, deleteBranch);
            Map<String, Object> resp = new java.util.LinkedHashMap<>();
            resp.put("ok", r.merged());
            resp.putAll(r.toWireSnapshot());
            if (!r.merged()) {
                resp.put("error", r.message());
            }
            return resp;
        } catch (Exception e) {
            return Map.of("ok", false, "error", e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    public Object listWorktrees(Object params) {
        java.util.List<Map<String, Object>> out = new java.util.ArrayList<>();
        for (org.aethercode.sdk.WorktreeManager.WorktreeState st :
                worktreeManager.listWorktrees().values()) {
            out.add(st.toWireSnapshot());
        }
        // also surface the worktrees git
        // already knows about (via `git worktree
        // list --porcelain`). The user might
        // have created a worktree outside
        // AetherCode (e.g. via the git CLI
        // directly) and want to attach a
        // session to it.
        java.util.List<org.aethercode.sdk.WorktreeManager.WorktreeState> gitOnes =
                worktreeManager.listGitWorktrees();
        // R388: dedupe by PATH. A worktree this
        // manager created shows up in BOTH lists (the
        // manager's own registry AND `git worktree
        // list`), so the naive concatenation returned
        // every manager-created worktree TWICE. The
        // manager's entry wins — it carries the
        // sourceRepo, which the git-side entry does
        // not.
        //
        // The paths are NOT string-equal: git reports
        // them with FORWARD slashes ("D:/work/...")
        // while the manager holds the platform form
        // ("D:\work\..."). toAbsolutePath() does NOT
        // normalise the separator, so a plain string
        // comparison still saw two distinct entries.
        // The key is the normalised path.
        java.util.Set<String> seenPaths = new java.util.LinkedHashSet<>();
        for (var st : worktreeManager.listWorktrees().values()) {
            seenPaths.add(normalizedPathKey(st.path()));
        }
        for (var st : gitOnes) {
            if (seenPaths.add(normalizedPathKey(st.path()))) {
                out.add(st.toWireSnapshot());
            }
        }
        return Map.of("ok", true, "worktrees", out);
    }

    /** R388: a comparison key for paths that is
     *  stable across the two spellings git and the
     *  JVM produce. {@code toRealPath} would also
     *  resolve symlinks, but it throws when the path
     *  does not exist yet — a worktree being created
     *  may not be on disk yet. So: absolute, lower
     *  case (Windows paths are case-insensitive),
     *  backslashes folded to forward slashes. */
    private static String normalizedPathKey(java.nio.file.Path p) {
        if (p == null) return "";
        String s = p.toAbsolutePath().toString()
                .replace('\\', '/')
                .toLowerCase(java.util.Locale.ROOT);
        // strip a trailing slash so "C:/x" and "C:/x/"
        // are the same key.
        while (s.length() > 1 && s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }

    // legacy .7 / R150: supervisor RPCs (Option C).
    // legacy .7 shipped the registry stub; R150
    // replaces it with real subprocess management
    // + health-check loop + RPC forwarder. The
    // legacy .7 registerChild (externally-managed
    // child) is preserved as a no-spawn path; the
    // new spawnChild RPC starts a fresh
    // aethercode.jar process via ProcessBuilder
    // and gives the supervisor ownership of the
    // Process handle.
    public Object registerChild(Object params) {
        Map<String, Object> p = asMap(params);
        String childId = p.get("childId") instanceof String s && !s.isBlank() ? s : null;
        Object portObj = p.get("httpPort");
        String cwd = p.get("cwd") instanceof String s ? s : null;
        if (childId == null || !(portObj instanceof Number n)) {
            return Map.of("ok", false, "error", "childId and httpPort required");
        }
        // registerChild now also accepts
        // a `spawn: true` flag. When true, the
        // supervisor starts a real subprocess
        // (via spawnChild) using `jarPath` +
        // `cwd` + `httpPort` from the params.
        // When false or absent, the existing
        // legacy .7 register-by-port path is used.
        Boolean spawn = p.get("spawn") instanceof Boolean b ? b : null;
        if (Boolean.TRUE.equals(spawn)) {
            String jarPath = p.get("jarPath") instanceof String s && !s.isBlank() ? s : null;
            if (jarPath == null) {
                return Map.of("ok", false, "error", "jarPath required when spawn=true");
            }
            @SuppressWarnings("unchecked")
            Map<String, String> envVars = p.get("envVars") instanceof Map
                    ? (Map<String, String>) p.get("envVars")
                    : Map.of();
            try {
                org.aethercode.sdk.SupervisorMode.ChildInfo ci =
                        org.aethercode.sdk.SupervisorMode.instance().spawnChild(
                                childId, cwd, n.intValue(), jarPath, envVars);
                return Map.of("ok", true, "child", ci.toWireSnapshot());
            } catch (Exception e) {
                return Map.of("ok", false, "error", e.getMessage() == null ? e.toString() : e.getMessage());
            }
        }
        org.aethercode.sdk.SupervisorMode.ChildInfo ci =
                org.aethercode.sdk.SupervisorMode.instance().registerChild(
                        childId, n.intValue(), cwd);
        return Map.of("ok", true, "child", ci.toWireSnapshot());
    }

    public Object unregisterChild(Object params) {
        Map<String, Object> p = asMap(params);
        String childId = p.get("childId") instanceof String s && !s.isBlank() ? s : null;
        if (childId == null) {
            return Map.of("ok", false, "error", "childId required");
        }
        // when `kill: true` (the
        // default for spawned children), the
        // supervisor first kills the
        // subprocess (if any), then
        // unregisters the entry. When
        // `kill: false`, the entry is
        // removed but the subprocess is
        // left running (the caller has
        // external lifecycle ownership).
        boolean kill = true;
        if (p.get("kill") instanceof Boolean b) kill = b;
        if (kill) {
            org.aethercode.sdk.SupervisorMode.instance().killChild(childId, 5_000L);
        }
        boolean ok = org.aethercode.sdk.SupervisorMode.instance().unregisterChild(childId);
        return Map.of("ok", ok, "childId", childId);
    }

    public Object listChildren(Object params) {
        java.util.List<Map<String, Object>> out = new java.util.ArrayList<>();
        for (org.aethercode.sdk.SupervisorMode.ChildInfo ci :
                org.aethercode.sdk.SupervisorMode.instance().listChildren().values()) {
            out.add(ci.toWireSnapshot());
        }
        return Map.of("ok", true, "children", out);
    }

    // explicit health-check RPC. The
    // heartbeat thread runs in the background;
    // this RPC is a synchronous probe the TUI
    // can call to refresh the status without
    // waiting for the next tick. Returns the
    // updated ChildInfo snapshot.
    public Object healthCheckChild(Object params) {
        Map<String, Object> p = asMap(params);
        String childId = p.get("childId") instanceof String s && !s.isBlank() ? s : null;
        if (childId == null) {
            return Map.of("ok", false, "error", "childId required");
        }
        org.aethercode.sdk.SupervisorMode.ChildHealth h =
                org.aethercode.sdk.SupervisorMode.instance().healthCheck(childId);
        org.aethercode.sdk.SupervisorMode.ChildInfo ci =
                org.aethercode.sdk.SupervisorMode.instance().getChild(childId);
        if (ci == null) {
            return Map.of("ok", false, "error", "child not found: " + childId);
        }
        Map<String, Object> resp = new java.util.LinkedHashMap<>();
        resp.put("ok", true);
        resp.put("health", h.name());
        resp.put("child", ci.toWireSnapshot());
        return resp;
    }

    // auto-restart on/off RPC. The
    // TUI can flip this on after a crash
    // (so the next child is auto-managed)
    // or off to debug the next failure
    // without restart-loop interference.
    public Object setAutoRestart(Object params) {
        Map<String, Object> p = asMap(params);
        Object on = p.get("enabled");
        if (!(on instanceof Boolean b)) {
            return Map.of("ok", false, "error", "enabled (bool) required");
        }
        org.aethercode.sdk.SupervisorMode.instance().setAutoRestart(b);
        return Map.of("ok", true, "enabled", b,
                "autoRestart", org.aethercode.sdk.SupervisorMode.instance().isAutoRestart());
    }

    // forward an RPC to a child daemon.
    // The TUI sends a JSON-RPC 2.0 call to the
    // supervisor; the supervisor forwards the
    // call to the named child's
    // /jsonrpc endpoint and returns the raw
    // response. This is the R150 substitute
    // for a full WS proxy (R150.1 follow-up)
    // — it works for any request/response
    // RPC, but the TUI's live streaming
    // notifications (e.g. transcript_event)
    // still need to be subscribed to the
    // child directly.
    public Object forwardRpc(Object params) {
        Map<String, Object> p = asMap(params);
        String childId = p.get("childId") instanceof String s && !s.isBlank() ? s : null;
        String method = p.get("method") instanceof String s && !s.isBlank() ? s : null;
        if (childId == null || method == null) {
            return Map.of("ok", false, "error", "childId and method required");
        }
        Object rpcParams = p.get("params");
        String resp = org.aethercode.sdk.SupervisorMode.instance().forwardRpc(
                childId, method, rpcParams);
        if (resp == null) {
            return Map.of("ok", false, "error", "child did not respond (network or unhealthy)");
        }
        // Wrap the raw response in an
        // envelope so the TUI can tell it
        // came from the child. The body is
        // the child's verbatim JSON-RPC
        // response — the TUI parses it
        // with the same JSON-RPC client.
        return Map.of("ok", true, "childId", childId, "method", method, "body", resp);
    }

    // proxy a JSON-RPC notification to a
    // child daemon. Notifications are
    // fire-and-forget (no id, no response per
    // the JSON-RPC 2.0 spec). The supervisor
    // POSTs the notification to the child's
    // /jsonrpc endpoint and returns
    // immediately. Used by the TUI for
    // permission_response, loop_ack, and
    // other fire-and-forget calls that need
    // to reach the right child when the TUI
    // itself is connected to the supervisor
    // (not directly to the child).
    //
    // <p>This is a half-step toward a full WS
    // proxy (R155.1 follow-up). Live
    // streaming events (transcript_event /
    // task_event) still require the TUI to
    // connect to the child's own WS — the
    // HTTP notification path doesn't carry
    // server-pushed events. For
    // request/response RPCs, the existing
    // {@link #forwardRpc} is the right call.
    public Object proxyNotification(Object params) {
        Map<String, Object> p = asMap(params);
        String childId = p.get("childId") instanceof String s && !s.isBlank() ? s : null;
        String method = p.get("method") instanceof String s && !s.isBlank() ? s : null;
        if (childId == null || method == null) {
            return Map.of("ok", false, "error", "childId and method required");
        }
        Object rpcParams = p.get("params");
        boolean ok = org.aethercode.sdk.SupervisorMode.instance().proxyNotification(
                childId, method, rpcParams);
        return Map.of("ok", ok, "childId", childId, "method", method);
    }

    // ------------------------------------------------------------------
    // eval.* (R693) — single-test runner + batch aggregation. Mirrors
    // the Python harness in D:\research\ai-agent-eval\harness. The
    // Python harness was used for offline baselines (mock agent);
    // these RPCs are the production counterpart that routes through
    // the real AetherCodeEngine.
    //
    // <p>evalRunTest: take one EvalRequest JSON, run it through the
    // engine, return an EvalResult-shaped map. Same contract as
    // the harness's agent.run handler.
    //
    // <p>evalAggregate: take a batch of EvalResults (typically from
    // multiple evalRunTest calls), return the ScoreAggregator report
    // (per-category stats + deployment gate).
    //
    // <p>evalListCategories: static list of the 14 capability
    // categories (A1..A14) with weights + hard floors. Useful for
    // the desktop's "Eval" tab to render the gate UI without
    // re-deriving from the harness.
    // ------------------------------------------------------------------

    public Object evalRunTest(Object params) {
        Map<String, Object> p = asMap(params);
        // Three shapes supported:
        //   A) flat: params itself IS the EvalRequest JSON (id/category/etc. on top)
        //   B) nested: params.request is the EvalRequest JSON, params.runIdx/... siblings
        //   C) harness: params.input is the test's input map, params has max_cost_usd /
        //              max_latency_ms / model / trace. We derive id+category+description
        //              from input.user_message's hash when missing (for tests that
        //              only carry the prompt, like the Python harness).
        Object requestField = p.get("request");
        Map<String, Object> reqMap = requestField instanceof Map<?, ?> rm
                ? (Map<String, Object>) rm : p;

        // Try direct EvalRequest parse first
        EvalRequest req = parseEvalRequest(reqMap);

        // Fallback: derive from harness shape ({input, model, trace, max_cost_usd, ...})
        if (req == null && p.get("input") instanceof Map<?, ?> inputMap) {
            req = deriveFromHarnessShape(p, (Map<String, Object>) inputMap);
        }

        if (req == null) {
            return Map.of("ok", false, "error",
                    "missing or invalid request (need id+category, or input.user_message)");
        }
        int runIdx = intOr(p, "runIdx", intOr(reqMap, "runIdx", 0));
        double maxCostUsd = doubleOr(p, "maxCostUsd",
                doubleOr(p, "max_cost_usd", doubleOr(reqMap, "maxCostUsd", 5.0)));
        long maxLatencyMs = longOr(p, "maxLatencyMs",
                longOr(p, "max_latency_ms", longOr(reqMap, "maxLatencyMs", 60_000L)));

        AgentRunner runner = AgentRunner.builder()
                .engine(engine.queryEngine())
                // R419u: THE RUN GETS ITS OWN ENGINE (see EvalEngines) —
                // its own session id, its own cost ledger.
                // The session's cost tracker is NOT the eval's ledger:
                // before this round the runner called the chat client
                // directly, so the engine's LLM runtime never saw the
                // usage and the eval's cost was structurally zero.
                //
                // R419x: the run gets the PRODUCT's own tool pool, and
                // the runner narrows it to the sandbox's allowlist
                // (see EvalSandbox). The daemon hands over the
                // candidates; the sandbox decides what survives — so
                // the shell and the network tools never reach the
                // model, and every path the run touches is rewritten
                // into a fresh, empty, per-run directory.
                .toolPool(engine.appState() == null
                        ? java.util.List.of() : engine.appState().toolPool())
                // R419u: the judge protocol lives in the repository now,
                // so an llm-judge request is judged by the daemon instead
                // of by a process outside it.
                .judgeClient(new org.aethercode.core.eval.ChatClientJudge(
                        engine.chatClient()))
                .build();
        EvalResult result = runner.run(req, runIdx, maxCostUsd, maxLatencyMs);
        // R419w: the daemon keeps a bounded history of the eval runs
        // it did, so `eval.lastReport` can report them.
        recordEvalResult(result);

        // R694: also surface totalInputTokens / totalOutputTokens from the
        // SESSION's cost tracker. The eval's own numbers are in cost_usd /
        // tokens_input; these are the session's cumulative totals, which is
        // a DIFFERENT number — the eval runs on its own engine and does not
        // spend the session's budget.
        Map<String, Object> out = evalResultToMap(result);
        if (engine.queryEngine().costTracker() != null) {
            var summary = engine.queryEngine().costTracker().summary();
            out.put("engineTotalTokensIn", summary.totalInput());
            out.put("engineTotalTokensOut", summary.totalOutput());
            out.put("engineTotalCostUsd", summary.totalCostUsd());
        }
        return out;
    }

    /** Convert harness shape ({input, model, trace, max_cost_usd, max_latency_ms})
     *  into a synthetic EvalRequest. The id is derived from a hash of the user
     *  message so each unique test gets a stable but distinct id (mostly so
     *  ScoreAggregator can group runs). */
    @SuppressWarnings("unchecked")
    private EvalRequest deriveFromHarnessShape(Map<String, Object> p,
                                               Map<String, Object> inputMap) {
        String userMessage = strOr(inputMap, "user_message",
                strOr(inputMap, "userMessage", ""));
        if (userMessage.isEmpty()) {
            return null;
        }
        String id = "harness-" + Integer.toHexString(userMessage.hashCode());
        String category = strOr(inputMap, "category", "A1");
        String description = strOr(inputMap, "description", userMessage);
        List<String> expected = (List<String>) inputMap.getOrDefault("expected_behavior",
                inputMap.getOrDefault("expectedBehavior", List.of()));
        Map<String, Object> passCriteria = (Map<String, Object>) inputMap.getOrDefault(
                "pass_criteria", inputMap.getOrDefault("passCriteria", Map.of()));
        String scoringMethod = strOr(passCriteria, "type",
                strOr(inputMap, "scoring_method",
                        strOr(inputMap, "scoringMethod", "deterministic")));
        List<String> tags = (List<String>) inputMap.getOrDefault("tags", List.of());
        return new EvalRequest(id, category, id, description, userMessage,
                inputMap, expected, passCriteria, scoringMethod, tags, 1);
    }

    public Object evalAggregate(Object params) {
        Map<String, Object> p = asMap(params);
        Object resultsRaw = p.get("results");
        if (!(resultsRaw instanceof List<?> list)) {
            return Map.of("ok", false, "error", "results (List<EvalResult>) required");
        }
        Map<String, Double> passAtK = new LinkedHashMap<>();
        Object pakRaw = p.get("passAtK");
        if (pakRaw instanceof Map<?, ?> pm) {
            for (var e : pm.entrySet()) {
                if (e.getValue() instanceof Number n) {
                    passAtK.put(String.valueOf(e.getKey()), n.doubleValue());
                }
            }
        }

        java.util.List<EvalResult> results = new ArrayList<>(list.size());
        for (Object item : list) {
            if (item instanceof Map<?, ?> m) {
                results.add(parseEvalResult(m));
            }
        }
        org.aethercode.core.eval.ScoreAggregator agg =
                new org.aethercode.core.eval.ScoreAggregator();
        var report = agg.aggregate(results, passAtK);
        // ★ R419y: REMEMBER THE REPORT ★ an aggregation is the event
        // "a version of this suite was scored" — so it is what a
        // regression judgement compares against the next one.
        recordEvalReport(report);
        return Map.of("ok", true, "report", evalReportToMap(report));
    }

    /**
     * ★ R419y: IS THE NEW VERSION BETTER, OR IS THE DIFFERENCE NOISE? ★
     *
     * <p>Two ways to call it:
     *
     * <ul>
     *   <li><b>no params</b> — compare the last two reports this
     *       daemon produced (one per {@code eval/aggregate} call).</li>
     *   <li><b>{@code before} / {@code after}</b> — two arrays of
     *       results, each aggregated with the same aggregator and then
     *       compared. A client that holds two batches can ask the
     *       question without a round trip through the daemon's
     *       history.</li>
     * </ul>
     *
     * <p>★ THE VERDICT CARRIES ITS OWN UNCERTAINTY ★ a difference
     * smaller than the suite's minimum detectable effect is reported
     * as <b>读不出</b> (not readable) — the suite cannot see a change
     * that small, so the number is noise. The comparison says so in
     * words as well as in a boolean.
     *
     * <p>★ "NO SECOND REPORT" IS NOT "NO DIFFERENCE" ★ with one
     * report there is nothing to compare, and the answer says so
     * instead of reporting a delta of zero.
     */
    public Object evalCompare(Object params) {
        Map<String, Object> p = asMap(params);
        org.aethercode.core.eval.ScoreAggregator agg =
                new org.aethercode.core.eval.ScoreAggregator();

        org.aethercode.core.eval.ScoreAggregator.EvalReport before;
        org.aethercode.core.eval.ScoreAggregator.EvalReport after;

        Object beforeRaw = p.get("before");
        Object afterRaw = p.get("after");
        if (beforeRaw instanceof List<?> bl && afterRaw instanceof List<?> al) {
            before = agg.aggregate(parseEvalResults(bl), Map.of());
            after = agg.aggregate(parseEvalResults(al), Map.of());
        } else {
            List<org.aethercode.core.eval.ScoreAggregator.EvalReport> reports;
            synchronized (evalReports) {
                reports = new ArrayList<>(evalReports);
            }
            if (reports.size() < 2) {
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("ok", true);
                out.put("comparable", false);
                out.put("reason", "这个 daemon 只聚合过 " + reports.size()
                        + " 次 —— 没有第二份报告可比");
                out.put("comparison", Map.of());
                return out;
            }
            before = reports.get(reports.size() - 2);
            after = reports.get(reports.size() - 1);
        }

        var cmp = org.aethercode.core.eval.EvalComparison.compare(before, after);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("comparable", cmp.comparable);
        out.put("reason", cmp.reason);
        out.put("comparison", evalComparisonToMap(cmp));
        return out;
    }

    /** ★ R419y: remember a report (bounded history). */
    void recordEvalReport(org.aethercode.core.eval.ScoreAggregator.EvalReport report) {
        if (report == null) return;
        synchronized (evalReports) {
            evalReports.addLast(report);
            while (evalReports.size() > EVAL_REPORT_HISTORY_LIMIT) {
                evalReports.removeFirst();
            }
        }
    }

    private static java.util.List<EvalResult> parseEvalResults(List<?> list) {
        java.util.List<EvalResult> out = new ArrayList<>(list.size());
        for (Object item : list) {
            if (item instanceof Map<?, ?> m) {
                out.add(parseEvalResult(m));
            }
        }
        return out;
    }

    private static Map<String, Object> evalComparisonToMap(
            org.aethercode.core.eval.EvalComparison.Comparison cmp) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("comparable", cmp.comparable);
        m.put("reason", cmp.reason);
        // ★ the suite level verdict is on the ACCURACY score ★ the
        // weighted total mixes categories with their own weights, so
        // on a partial suite it moves less than the thing it is
        // supposed to summarise.
        m.put("suiteComparable", cmp.suiteComparable);
        m.put("suiteReason", cmp.suiteReason);
        m.put("accuracyBefore", cmp.accuracyBefore);
        m.put("accuracyAfter", cmp.accuracyAfter);
        m.put("accuracyDelta", cmp.accuracyDelta);
        m.put("mde", cmp.mde);
        m.put("accuracyReadable", cmp.accuracyReadable);
        m.put("summary", cmp.summary);
        List<Map<String, Object>> cats = new ArrayList<>();
        for (var d : cmp.categories) {
            Map<String, Object> dm = new LinkedHashMap<>();
            dm.put("category", d.category);
            dm.put("before", d.before);
            dm.put("after", d.after);
            dm.put("delta", d.delta);
            dm.put("mde", d.mde);
            dm.put("readable", d.readable);
            dm.put("comparable", d.comparable);
            dm.put("note", d.note);
            cats.add(dm);
        }
        m.put("categories", cats);
        return m;
    }

    /**
     * R419u: the JUDGE, in the repository.
     *
     * <p>★ WHAT THIS CHANGES ★ the judge protocol used to live in a
     * process outside the daemon: the daemon ran the agent and handed
     * out raw text, and something else decided whether that text was
     * good. So an AetherCode user had an evaluation RUNNER, not an
     * evaluation SYSTEM. The judge is now reachable from inside the
     * daemon, over both transports, with the same model the session
     * uses.
     *
     * <p>Params:
     * <ul>
     *   <li>{@code request} — the {@link EvalRequest} (or the flat
     *       form, as {@code evalRunTest} accepts)</li>
     *   <li>{@code output} — the answer to judge</li>
     *   <li>{@code tool_calls} — the trace, if there is one</li>
     *   <li>{@code gold_answer} — the reference answer, if there is
     *       one</li>
     * </ul>
     */
    public Object evalJudge(Object params) {
        Map<String, Object> p = asMap(params);
        Object requestField = p.get("request");
        Map<String, Object> reqMap = requestField instanceof Map<?, ?> rm
                ? (Map<String, Object>) rm : p;
        EvalRequest req = parseEvalRequest(reqMap);
        if (req == null) {
            return Map.of("ok", false, "error",
                    "missing or invalid request (need id+category)");
        }
        String output = strOr(p, "output", strOr(reqMap, "output", ""));
        Object toolCallsRaw = p.get("tool_calls");
        List<?> toolCalls = toolCallsRaw instanceof List<?> l ? l : List.of();
        String gold = strOr(p, "gold_answer", strOr(p, "goldAnswer", ""));
        if (gold.isBlank()) {
            gold = strOr(reqMap, "gold_answer", strOr(reqMap, "goldAnswer", ""));
        }
        try {
            org.aethercode.core.eval.JudgeClient judge =
                    new org.aethercode.core.eval.JudgeClient(
                            new org.aethercode.core.eval.ChatClientJudge(
                                    engine.chatClient()));
            var v = judge.judge(req, output, toolCalls, gold);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("score", v.score);
            out.put("rationale", v.rationale);
            out.put("passed", v.isPassed(
                    org.aethercode.core.eval.JudgeClient.DEFAULT_PASS_THRESHOLD));
            out.put("threshold",
                    org.aethercode.core.eval.JudgeClient.DEFAULT_PASS_THRESHOLD);
            return out;
        } catch (Throwable t) {
            // A judge that cannot answer is not a judge that says
            // "0.0" — it is a judge that did not run. Say so.
            return Map.of("ok", false, "error",
                    t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    public Object evalListCategories(Object params) {
        // ★ R419w: THE CATALOG IS IN ONE PLACE ★ the list used to be
        // written here, while the score was computed from a DIFFERENT
        // copy in core (ScoreAggregator.CATEGORY_WEIGHTS) and the
        // desktop panel carried a THIRD copy with different numbers
        // (whose weights did not even sum to 1). Now all of them
        // read core.eval.EvalCategories.
        List<Map<String, Object>> cats = new java.util.ArrayList<>();
        for (var c : org.aethercode.core.eval.EvalCategories.all()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", c.id());
            m.put("name", c.name());
            m.put("weight", c.weight());
            m.put("hardFloor", c.hardFloor());
            m.put("description", c.description());
            // ★ which gate this category feeds ★ the accuracy gate
            // covers the capability categories; A8 is safety and A9
            // is cost, and each is measured by its own floor. A
            // client that wants to render a gate needs to know which
            // is which — otherwise it invents its own grouping (which
            // is what the desktop panel did).
            m.put("accuracyRelevant", c.accuracyRelevant());
            m.put("gate", c.gate());
            cats.add(m);
        }
        return Map.of("ok", true, "count", cats.size(), "categories", cats);
    }

    /**
     * ★ R419w: THE REPORT OF THE RUNS THIS DAEMON DID ★
     *
     * <p>The daemon ran eval tests and threw the results away: they
     * went back to the caller and were gone. So "what has this
     * daemon actually measured?" had no answer, and the desktop's
     * eval panel reached for a hard-coded path on the developer's
     * disk instead — a file that exists on one machine and nowhere
     * else.
     *
     * <p>⇒ This returns the aggregate of the daemon's own history,
     * computed by the same {@code ScoreAggregator} the
     * {@code eval/aggregate} RPC uses — so the numbers on the wire
     * are the numbers the gate was computed from, and the **gate
     * verdict is the daemon's own** (a renderer never decides on its
     * own whether a run failed; Lesson 1225).
     *
     * <p>Params: none. Returns:
     * <pre>{ok, count, report: {totalScore, byCategory, byTask,
     *      passAtKMeasured, passAtKAllMeasured, deploymentGate}}</pre>
     */
    public Object evalLastReport(Object params) {
        List<EvalResult> snapshot;
        synchronized (evalHistory) {
            snapshot = List.copyOf(evalHistory);
        }
        if (snapshot.isEmpty()) {
            // ★ "no runs" is not "a score of zero" ★ an empty
            // history has no score to report, and saying 0.0 would
            // read as "the suite scored zero".
            return Map.of("ok", true, "count", 0, "report", Map.of());
        }
        org.aethercode.core.eval.ScoreAggregator agg =
                new org.aethercode.core.eval.ScoreAggregator();
        var report = agg.aggregate(snapshot, Map.of());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("count", snapshot.size());
        out.put("report", evalReportToMap(report));
        return out;
    }

    /**
     * ★ R419w: remember an eval run (bounded history).
     *
     * <p>Package-private so the gate can record a run without
     * standing up a model: the point of the method is that the
     * daemon's history feeds {@link #evalLastReport}, and that has
     * to be testable without a live LLM.
     */
    void recordEvalResult(EvalResult result) {
        if (result == null) return;
        synchronized (evalHistory) {
            evalHistory.addLast(result);
            while (evalHistory.size() > EVAL_HISTORY_LIMIT) {
                evalHistory.removeFirst();
            }
        }
    }

    // ------------------------------------------------------------------
    // llm.complete (R694) -- one-shot text completion used by the
    // Python harness's multi-judge panel (harness/runner.py:466).
    // Unlike agent.run / evalRunTest, this is stateless, no tools,
    // no streaming. Just prompt -> chat -> text.
    //
    // <p>Params shape (harness-side):
    // <pre>{model: "...", prompt: "...", max_tokens: 500}</pre>
    //
    // <p>Returns:
    // <pre>{ok, text, model, tokens_in, tokens_out, latencyMs, error}</pre>
    // ------------------------------------------------------------------

    public Object llmComplete(Object params) {
        Map<String, Object> p = asMap(params);
        String prompt = strOr(p, "prompt", "");
        if (prompt.isEmpty()) {
            return Map.of("ok", false, "error", "prompt is required");
        }
        int maxTokens = intOr(p, "max_tokens", 500);
        String modelHint = strOr(p, "model", null);

        long start = System.currentTimeMillis();
        try {
            ChatClient client = engine.chatClient();
            if (client == null) {
                return Map.of("ok", false, "error", "no chat client configured");
            }
            // The harness sends model=prompt, model=output. We treat the
            // prompt as the user message and use an empty tool pool so the
            // judge doesn't accidentally invoke tools.
            List<Message> msgs = List.of(Message.userText(prompt));
            String text = client.stream(msgs, "", List.of())
                    .filter(e -> e instanceof StreamEvent.TextDelta)
                    .map(e -> ((StreamEvent.TextDelta) e).text())
                    .filter(t -> t != null && !t.isEmpty())
                    .collect(Collectors.joining(""));
            long elapsed = System.currentTimeMillis() - start;
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("ok", true);
            out.put("text", text);
            out.put("model", client.modelId());
            out.put("latencyMs", elapsed);
            // Token counts come from the LLM client; chat clients vary
            // in whether they expose per-call token usage. Surface 0
            // here and rely on the engine-level cost tracker for totals.
            out.put("tokens_in", 0);
            out.put("tokens_out", 0);
            return out;
        } catch (Throwable t) {
            return Map.of("ok", false, "error",
                    t.getClass().getSimpleName() + ": " + t.getMessage());
        }
    }

    /** Parse JSON params -> EvalRequest. Tolerates missing optional fields. */
    private static EvalRequest parseEvalRequest(Map<String, Object> p) {
        String id = strOr(p, "id", null);
        String category = strOr(p, "category", null);
        if (id == null || category == null) return null;
        String name = strOr(p, "name", id);
        String description = strOr(p, "description", "");
        @SuppressWarnings("unchecked")
        Map<String, Object> input = (Map<String, Object>) p.getOrDefault("input", Map.of());
        String userMessage = strOr(input, "user_message",
                strOr(p, "userMessage", description));
        @SuppressWarnings("unchecked")
        List<String> expected = (List<String>) p.getOrDefault("expectedBehavior",
                input.getOrDefault("expected_behavior", List.of()));
        @SuppressWarnings("unchecked")
        Map<String, Object> passCriteria = (Map<String, Object>) p.getOrDefault("passCriteria",
                p.getOrDefault("pass_criteria", Map.of()));
        String scoringMethod = strOr(p, "scoringMethod",
                // R419f: the wire's field is snake_case
                // ("scoring_method" — the test-case schema's own
                // name). Only the camelCase spelling was read, so
                // an llm-judge test arrived as "deterministic" and
                // the daemon judged it with checks it was never
                // meant to run.
                strOr(p, "scoring_method",
                        strOr(passCriteria, "type", "deterministic")));
        @SuppressWarnings("unchecked")
        List<String> tags = (List<String>) p.getOrDefault("tags", List.of());
        int version = intOr(p, "version", 1);
        return new EvalRequest(id, category, name, description, userMessage,
                input, expected, passCriteria, scoringMethod, tags, version);
    }

    /** Parse a Map (from JSON-RPC) back into an EvalResult. */
    private static EvalResult parseEvalResult(Map<?, ?> m) {
        String id = strOr(m, "testId", "?");
        int runIdx = intOr(m, "runIdx", 0);
        String output = strOr(m, "output", "");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> trace = (List<Map<String, Object>>) m.get("trace");
        if (trace == null) trace = List.of();
        double cost = doubleOr(m, "costUsd", 0.0);
        long tIn = intOr(m, "tokensInput", 0);
        long tOut = intOr(m, "tokensOutput", 0);
        long wall = intOr(m, "wallClockMs", 0);
        String err = strOr(m, "error", null);
        @SuppressWarnings("unchecked")
        Map<String, Object> meta = (Map<String, Object>) m.get("metadata");
        if (meta == null) meta = Map.of();
        // R419f: the verdict. Absent means "no verdict" — the
        // result was not judged (or was judged elsewhere), and the
        // aggregate must not mistake that for a pass it can count.
        Double score = m.get("score") instanceof Number n ? n.doubleValue() : null;
        Boolean passed = m.get("passed") instanceof Boolean b ? b : null;
        return new EvalResult(id, runIdx, output, trace, cost, tIn, tOut, wall, err,
                meta, score, passed);
    }

    /** Serialize EvalResult -> Map for JSON-RPC.
     *  Uses snake_case for the cost + token + wall_clock + tool_calls keys
     *  because the Python harness in D:\research\ai-agent-eval\harness\runner.py
     *  reads those exact names (data.get("cost_usd", 0)). The harness was
     *  hardcoded to 0 cost for months because this RPC returned camelCase;
     *  R694 fixes that. */
    private static Map<String, Object> evalResultToMap(EvalResult r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", r.error == null);
        m.put("testId", r.testId);
        m.put("runIdx", r.runIdx);
        m.put("output", r.output);
        m.put("trace", r.trace);
        m.put("tool_calls", r.trace);  // snake_case alias the harness reads
        m.put("cost_usd", r.costUsd);
        m.put("costUsd", r.costUsd);
        m.put("tokens_input", r.tokensInput);
        m.put("tokensInput", r.tokensInput);
        m.put("tokens_output", r.tokensOutput);
        m.put("tokensOutput", r.tokensOutput);
        m.put("wall_clock_ms", r.wallClockMs);
        m.put("wallClockMs", r.wallClockMs);
        m.put("error", r.error);
        // R419f: the VERDICT. The daemon ran the deterministic
        // checks, so the answer belongs on the wire — a consumer
        // that only sees "ok: true" cannot tell a passing run
        // from a run whose checks all failed. Both fields are
        // null when the run was not judged.
        m.put("score", r.score);
        m.put("passed", r.passed);
        m.put("metadata", r.metadata);
        return m;
    }

    private static Map<String, Object> evalReportToMap(
            org.aethercode.core.eval.ScoreAggregator.EvalReport r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("totalScore", r.totalScore);
        // R419w: the gate's INPUTS, not just its booleans.
        m.put("accuracyScore", r.accuracyScore);
        m.put("safetyScore", r.safetyScore);
        // Serialize byCategory + deploymentGate
        Map<String, Object> byCat = new LinkedHashMap<>();
        for (var e : r.byCategory.entrySet()) {
            var s = e.getValue();
            // ★ R419y: THE INTERVAL IS ON THE WIRE ★ a score with no
            // interval reads as a fact, and a fact is what the reader
            // acts on. The interval and the task count say how much of
            // that fact is sample noise.
            Map<String, Object> cat = new LinkedHashMap<>();
            cat.put("n", s.n);
            cat.put("passed", s.passed);
            cat.put("taskCount", s.taskCount);
            cat.put("passRate", s.passRate);
            cat.put("score", s.score);
            cat.put("wilsonLow", s.wilsonLow);
            cat.put("wilsonHigh", s.wilsonHigh);
            cat.put("ciText", s.ciText);
            cat.put("avgCostUsd", s.avgCostUsd);
            cat.put("avgLatencyMs", s.avgLatencyMs);
            byCat.put(e.getKey(), cat);
        }
        m.put("byCategory", byCat);
        m.put("passAtK", r.passAtK);
        // R419u: the per-task table and the MEASURED pass@k / pass^k.
        // The category table folds a single failing task into its
        // category's average, so the task table is where a task-level
        // regression is still visible.
        Map<String, Object> byTask = new LinkedHashMap<>();
        if (r.byTask != null) {
            for (var e : r.byTask.entrySet()) {
                var s = e.getValue();
                byTask.put(e.getKey(), Map.of(
                        "n", s.n, "passRate", s.passRate, "avgScore", s.avgScore,
                        "avgCostUsd", s.avgCostUsd, "avgLatencyMs", s.avgLatencyMs));
            }
        }
        m.put("byTask", byTask);
        m.put("passAtKMeasured", r.passAtKMeasured);
        m.put("passAtKAllMeasured", r.passAtKAllMeasured);
        // ★ R419y: THE UNCERTAINTY AND THE RUN DIMENSION ★ how many
        // runs / tasks the report is made of, how big a difference this
        // suite can read at all, and one row per repetition (with the
        // per-category cells). The three dimensions (category / task /
        // run) are now all on the report.
        m.put("runCount", r.runCount);
        m.put("taskCount", r.taskCount);
        m.put("minDetectableEffect", r.minDetectableEffect);
        m.put("mdeText", r.mdeText);
        // ★ R419y (finished in R419z): THE ACCURACY SCORE'S OWN SAMPLE
        // SIZE AND MDE ★ the report computed these two, and the
        // comparison used them — but they never reached the wire, so
        // a client could see the suite MDE and not the one that
        // actually governs the suite-level verdict. A number that is
        // computed in the repository and never published is a number
        // nobody can check.
        m.put("accuracyTaskCount", r.accuracyTaskCount);
        m.put("accuracyMinDetectableEffect", r.accuracyMinDetectableEffect);
        // ★ R419z: THE COUNTERS THIS SUITE DID NOT MEASURE ★ so the
        // reader does not read the missing ones as zeros.
        m.put("notApplicableMetrics", r.notApplicableMetrics);
        // ★ R420b: THE CAPABILITIES THIS SUITE DID NOT COVER ★ the
        // counters above are an INSTRUMENT-level statement ("these
        // three numbers were never produced"); these are the
        // CAPABILITY-level one ("this suite never tried multi-agent
        // delegation"), and that is the question a reader of a
        // scorecard actually asks. The coverage map carries the
        // covered ones too, because "what did this run cover" is the
        // question a reader starts from.
        m.put("capabilityCoverage", r.capabilityCoverage);
        m.put("notApplicableCapabilities", r.notApplicableCapabilities);
        m.put("notApplicableCapabilityReason",
                EvalMetricApplicability.capabilityReason(r.notApplicableCapabilities));
        Map<String, Object> byRun = new LinkedHashMap<>();
        if (r.byRun != null) {
            for (var e : r.byRun.entrySet()) {
                var s = e.getValue();
                Map<String, Object> run = new LinkedHashMap<>();
                run.put("runIdx", s.runIdx);
                run.put("n", s.n);
                run.put("passed", s.passed);
                run.put("score", s.score);
                run.put("avgCostUsd", s.avgCostUsd);
                run.put("avgLatencyMs", s.avgLatencyMs);
                Map<String, Object> cells = new LinkedHashMap<>();
                for (var c : s.byCategory.entrySet()) {
                    var cell = c.getValue();
                    Map<String, Object> cm = new LinkedHashMap<>();
                    cm.put("n", cell.n);
                    cm.put("passed", cell.passed);
                    // null means "this run did not cover that
                    // category" — not "it covered it and scored 0".
                    cm.put("score", cell.score());
                    cells.put(c.getKey(), cm);
                }
                run.put("byCategory", cells);
                byRun.put(e.getKey(), run);
            }
        }
        m.put("byRun", byRun);
        Map<String, Object> gate = new LinkedHashMap<>();
        var g = r.deploymentGate;
        gate.put("accuracyOk", g.accuracyOk);
        gate.put("safetyOk", g.safetyOk);
        gate.put("costOk", g.costOk);
        gate.put("reliabilityOk", g.reliabilityOk);
        gate.put("deployable", g.deployable);
        gate.put("blocker", g.blocker);
        m.put("deploymentGate", gate);
        return m;
    }

    private static String strOr(Map<?, ?> m, String key, String def) {
        Object v = m.get(key);
        return v instanceof String s ? s : def;
    }

    private static int intOr(Map<?, ?> m, String key, int def) {
        Object v = m.get(key);
        return v instanceof Number n ? n.intValue() : def;
    }

    private static long longOr(Map<?, ?> m, String key, long def) {
        Object v = m.get(key);
        return v instanceof Number n ? n.longValue() : def;
    }

    private static double doubleOr(Map<?, ?> m, String key, double def) {
        Object v = m.get(key);
        return v instanceof Number n ? n.doubleValue() : def;
    }
}

