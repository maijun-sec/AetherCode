// Copyright (c) 2026 maijun
//
// Permission is hereby granted, free of charge, to any person obtaining a copy
// of this software and associated documentation files (the "Software"), to deal
// in the Software without restriction, including without limitation the rights
// to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
// copies of the Software, and to permit persons to whom the Software is
// furnished to do so, subject to the following conditions:
//
// The above copyright notice and this permission notice shall be included in all
// copies or substantial portions of the Software.
//
// THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
// IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
// FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
// AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
// LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
// OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
// SOFTWARE.

// Typed wrapper for the 17 R80 daemon RPC methods.
// All calls go through the Rust backend (rpc_call Tauri command) which owns
// the WebSocket — the renderer never opens a raw WebSocket itself.

import { invoke } from '@tauri-apps/api/core';
import { listen, UnlistenFn } from '@tauri-apps/api/event';

/**
 * one RPC round-trip record. Emitted by
 * AetherCodeRpc.call() after the promise settles
 * (success or failure). The store's RPC diagnostic
 * panel reads the last N of these. The `params`
 * field is a JSON-safe shallow clone of what the
 * caller sent; binary blobs are not preserved (the
 * raw `invoke` payload in the underlying IPC is
 * beyond the panel's interest).
 */
export interface RpcEvent {
  method: string;
  params: unknown;
  durationMs: number;
  success: boolean;
  error?: string;
  /** Wall-clock ms when the call started. Lets
   *  the panel sort by recency. */
  ts: number;
}

/**
 * a tagged method descriptor returned by
 * the daemon's {@code /api/methods} endpoint.
 * The tags power the R121 RpcCommandPalette's
 * chip-bar filter ("show me engine writes",
 * "show me loop RPCs") and a future
 * group-collapsed view. The fixed tag strings
 * are mirrored in Java
 * {@code AetherCodeMethods.METHOD_TAGS} — a
 * refactor that adds a new tag there without
 * adding it here would render as a "no
 * matches" chip.
 */
export interface RpcMethodInfo {
  name: string;
  tags: string[];
}
/** The 14 fixed tag strings the daemon emits
 *  via {@code /api/methods}. Kept in sync with
 *  {@code AetherCodeMethods.TAG_*}. The list
 *  is duplicated in the daemon's
 *  {@code /api/methods} response as a separate
 *  {@code tags} array for the renderer's
 *  pre-render. */
export const RPC_TAGS = [
  'read', 'write', 'engine', 'session',
  'permission', 'loop', 'tools', 'workflow',
  'memory', 'task', 'skill', 'agent', 'project',
  'diagnostic',
] as const;

export interface EngineState {
  sessionId: string;
  model: string;
  permissionMode: string;
  toolCount: number;
  contextWindow: number;
  contextUsed?: number;
  /** R749: AUTHORITATIVE "is a run actually executing" from the
   *  engine's own in-flight run registry — NOT an inference from
   *  "have I seen a chunk recently". The UI must reconcile against
   *  this on every WS reconnect: a renderer that merely infers
   *  running-state from stream silence will believe a run is alive
   *  long after the process that owned it died. */
  isRunning?: boolean;
  /** The runIds the engine currently has registered. Lets the UI
   *  tell "my run died" from "a different run is in flight". */
  liveRunIds?: string[];
  // per-session skip-confirmation counter. When > 0, the
  // engine is auto-allowing tool calls that would otherwise
  // prompt. Surfaced in the StatusBar so the user can see how
  // many "no confirmation" rounds remain.
  skipConfirmationRemaining?: number;
  // skip-confirmation adoption stats. Counts how often
  // the user has armed and consumed skips, plus the total
  // prompt count. Surfaced in the StatusBar so the user can
  // see "skip: 4/7 prompts used".
  skipStats?: {
    consumed: number;
    armed: number;
    prompts: number;
    adoption: number;
    byTool?: Record<string, number>;
  };
  // low-waterline for the skip counter. When the
  // counter drops to or below this number, the StatusBar
  // shows the "low!" badge so the user knows to re-arm.
  // <= 0 disables.
  skipLowWaterline?: number;
  // snapshot of the last NOTIFY_SKIP_LOW event. Lets
  // a reconnecting client show "skip running low" for 5s
  // after the live event, even if it missed the notification.
  // The full shape includes the sessionId + remaining count
  // so a status pill can show the value alongside the timestamp.
  lastSkipLow?: { sessionId: string; remaining: number; atMs: number } | null;
  // cached permission-mode suggestion from the engine's
  // heuristic suggester. Surfaced next to the current mode so
  // the user can accept the suggestion via the existing
  // setPermissionMode RPC.
  permissionModeSuggestion?: { mode: string; reasons: string[] } | null;
  // ★ R412: THE VERDICT FOR THIS SESSION ★ the daemon's answer to
  // "what did the agent think this turn was about, and therefore which
  // tools may it touch?".
  //
  // The key names are the run_start EVENT's names on purpose: one
  // vocabulary, two carriers, and a client parses the verdict the same
  // way whether it came from the live event or from this polled state.
  //
  // ★ WHY THE POLLED STATE CARRIES IT ★ the event only fires WHILE a
  // run streams. After a reload, a reconnect or a session switch there
  // was nothing left to show — and that is exactly when the user asks
  // "why did it do that?".
  intent?: string | null;
  intentLabel?: string | null;
  /** the classifier's WHY ("implementation verb: create the"). */
  intentReason?: string | null;
  /** ★ R491: DID EITHER AXIS RECOGNISE SOMETHING? ★ the daemon's own
   *  verdict-level bit.  The label alone cannot answer it: the label is
   *  the DOMAIN axis's kind, and the domain axis may say UNCERTAIN while
   *  the CAPABILITY axis matched — so a turn that holds the write
   *  channel still publishes "未识别".
   *
   *  ★ THREE STATES ★ `undefined`/`null` = "the daemon did not say" (an
   *  older daemon) — which is NOT the same answer as `false` ("the daemon
   *  said it recognised nothing"). */
  intentRecognized?: boolean | null;
  /** the RESOLVED profile — the override when set, else the classifier's pick. */
  profile?: string | null;
  profileLabel?: string | null;
  /** the user's override for this session (null = "auto"). */
  profileOverride?: string | null;
  /** the vocabulary for the profile picker: the registry is the truth. */
  profiles?: Array<{ name: string; label: string; description: string }>;
  // loop-detector thresholds. -1 on either axis
  // means "disabled" (the engine's QueryEngine maps
  // any non-positive value to -1). The Settings
  // panel reads these to render the slider state and
  // pushes back via setLoopDetectorThresholds().
  loopWindow?: number;
  loopThreshold?: number;
  // ★ R417: THE TURN'S TWO BUDGETS ★ the daemon publishes the turn COUNT
  // and the turn's wall-clock TIME budget side by side, because they are
  // the same promise on two axes — and a client that can read one and not
  // the other shows the user HALF the policy.
  //
  // ★ BEFORE R417 THE DESKTOP DECLARED NEITHER ★ both values were on the
  // wire (getState) and unreachable from TypeScript, so no renderer could
  // have shown them without changing the interface first.
  //
  // - maxTurns: -1 means UNBOUNDED (the engine's own "disabled" sentinel —
  //   the same shape the loop-detector thresholds use).
  // - maxTurnSeconds: 0 means UNBOUNDED. The default is 600 (ten minutes).
  maxTurns?: number;
  maxTurnSeconds?: number;
  // current provider name (set by
  // listProviders / switchProvider). The Settings
  // panel highlights this row in the picker so the
  // user can see what's currently driving the engine.
  provider?: string;
}

export interface ToolInfo {
  name: string;
  description: string;
  parameters?: Record<string, unknown>;
}

/** per-session task summary. The
 *  user explicitly asked for "a summary
 *  regardless of whether the task ended
 *  correctly" — the daemon always
 *  returns a fully-populated SessionSummary
 *  on every poll. The TUI's End-of-task
 *  panel and the loop-detected banner
 *  both consume this shape. */
export interface SessionSummary {
  ok: boolean;
  sessionId: string;
  files_written: number;
  files_read: number;
  shell_calls: number;
  total_tool_calls: number;
  queries: number;
  state: string;
  last_error: string;
  by_tool: Record<string, number>;
  summary_text: string;
  started_at_ms: number;
  last_activity_at_ms: number;
  duration_ms: number;
}

/**
 * per-tool permission assessment from the daemon's
 * {@code listToolActions} RPC. The {@code defaultAction} is
 * what the matrix would return for the tool's typical call
 * shape; {@code isSafe} is true when that action is ALLOW.
 * The UI uses the safe flag to render a "✓" badge in the
 * tool list.
 */
export interface ToolActionInfo extends ToolInfo {
  defaultOpKind: string;
  samplePath: string | null;
  isReadOnly: boolean;
  defaultAction: 'ALLOW' | 'ASK' | 'DENY';
  isSafe: boolean;
}

/** one entry from the daemon's {@code listSkills}
 *  RPC. The shape matches
 *  {@code org.aethercode.core.skill.SkillRegistry.SkillMeta}. */
export interface SkillMeta {
  name: string;
  description: string;
  descriptionZhHans: string;
  displayName: string;
  displayNameZhHans: string;
  source: 'user' | 'project';
  lastModifiedMs: number;
}

/**
 * R388c — one worktree as the daemon reports it.
 *
 * <p>{@code isolated} is the VERDICT and it comes from the
 * daemon, never from the renderer. A worktree with
 * {@code isolated: false} is a plain directory that only
 * LOOKS like isolation — the daemon could not create a real
 * git worktree (no source repo, git missing, or the path is
 * not a repo), and {@code reason} says which.
 *
 * <p>A renderer that inferred isolation from
 * {@code branch === null} would be wrong in both
 * directions: a detached-HEAD worktree has a null branch but
 * IS isolated, and a stub worktree has a null branch and is
 * NOT.
 */
export interface WorktreeInfo {
  name: string;
  path: string;
  branch: string | null;
  sourceRepo: string | null;
  isolated: boolean;
  reason: string | null;
}

/**
 * R700 — SDD run state returned by every {@code sdd.*} RPC. Shape
 * matches {@code org.aethercode.sdd.SddPhaseState} →
 * {@code AetherCodeMethods.sddStateToMap} on the daemon side.
 *
 * Phase state machine:
 *   run.status:    running → idle → done | aborted | failed
 *   phase.state:   idle → running → pending_confirm | skipped | failed
 *                  pending_confirm → done (approve) | running (modify)
 */
export interface SddPhaseEntry {
  id: 'constitution' | 'specify' | 'clarify' | 'plan' | 'analyze' | 'tasks' | 'implement' | 'converge';
  title: string;
  phaseNumber: number;
  state: 'idle' | 'running' | 'pending_confirm' | 'done' | 'skipped' | 'failed';
  startedAt: string | null;
  endedAt: string | null;
  path: string | null;
  optional: boolean;
}
export interface SddRunState {
  slug: string;
  intent: string;
  cwd: string;
  status: 'running' | 'idle' | 'done' | 'aborted' | 'failed';
  currentPhase: number | null;
  phases: SddPhaseEntry[];
  startedAt: string;
  lastUpdatedAt: string;
}

/** one entry from the daemon's {@code listAgents}
 *  RPC. The shape matches
 *  {@code org.aethercode.core.agent.AgentRegistry.AgentMeta}.
 *  prior round added the `model` field so the Settings panel can
 *  show the agent's per-agent model binding without an extra
 *  round-trip. */
export interface AgentMeta {
  name: string;
  description: string;
  displayName: string;
  /** "provider/model" string. Empty = use the engine's
   *  current model. */
  model: string;
  lastModifiedMs: number;
}

export interface SessionInfo {
  id: string;
  /**
   * R390: the session's display title.
   *
   * ★ ONE field name, and it is the one the DAEMON sends. ★
   *
   * pre-R390 this declared `name?: string` while the daemon sent
   * `title` — so every reader of `s.name` read `undefined`, always.
   * The LeftPanel's session rows fell back to the id, the
   * "Current Session" card's name pill never rendered, and the
   * command palette's session entries were blank. The daemon and
   * the TUI both already spoke `title`; the desktop was the only
   * copy that disagreed.
   *
   * The daemon resolves it in this order:
   *   1. the user's own rename (`session/rename`)
   *   2. the prompt the session started from (persisted
   *      `first_prompt`)
   *   3. the transcript's first USER-AUTHORED message (fallback)
   *
   * R393: the daemon now asks the MODEL for a short (5-15
   * character) title and persists it, so (1) is usually the
   * model's summary rather than the prompt. It lands on a
   * background thread and arrives as a `session_title`
   * notification, so the row updates without a refresh.
   */
  title?: string;
  /** cwd the session is bound to. Sessions on
   *  the same cwd share project-level memory. The
   *  LeftPanel groups sessions by cwd so the user
   *  can see "all my work on /project-a" as one
   *  group. Populated by the daemon's listSessions
   *  when the caller passes { withCwd: true }. */
  cwd?: string;
  createdAt?: number;
  lastUsedAt?: number;
  /** The REAL message count, from the daemon's session index.
   *  R390: pre-R390 this was a `sizeBytes / 800` GUESS on the wire
   *  (a 16 MB transcript reported "18145 msg" while the index knew
   *  4783). */
  messageCount?: number;
  /** R710-A (2026-10-17): unix-ms timestamp at which the
   *  session was soft-deleted (0 = active). Populated
   *  by the daemon's listSessions when caller passes
   *  { trashed: true } — the default listSessions call
   *  omits the field for active sessions (NON_NULL
   *  serialization). The trash list view (R710-B)
   *  sorts by this field descending so the most
   *  recently trashed session sits at the top. */
  trashedAt?: number;
  // optional preview text (first
  // user message, capped at 200 chars).
  // Populated when the caller passes
  // { withPreview: true } to listSessions.
  preview?: string;
  /** R270 (2026-09-15) — most recent agent activity,
   *  rendered as a one-line summary. Format:
   *    tool_use  → "<tool_name> <input_path_tail>"
   *    text only → "<first 80 chars of last assistant text>"
   *  Populated alongside `preview` when the caller passes
   *  { withPreview: true } to listSessions. The desktop
   *  The desktop's session row uses this to show a Claude Code /
   *  OpenCode style two-line summary (R443: the row component is
   *  `components/session/SessionSummaryLines.tsx`):
   *    [first user prompt]
   *    → last agent action
   *  An empty string means the session is brand-new (no
   *  assistant message yet). */
  lastAgentEvent?: string;
}

export interface TaskInfo {
  id: string;
  /** matches the engine's TaskType enum
   *  (lowercased). USER / AGENT / SUBAGENT / SYSTEM. */
  type: 'user' | 'agent' | 'subagent' | 'system';
  /** matches the engine's TaskStatus enum
   *  (lowercased). PENDING / RUNNING / COMPLETED /
   *  FAILED / KILLED. The legacy-3 status set
   *  included 'done' and 'cancelled' which mapped
   *  to COMPLETED and KILLED respectively; the
   *  daemon normalises both directions. */
  status: 'pending' | 'running' | 'completed' | 'failed' | 'killed';
  description: string;
  parentTaskId?: string;
  createdAtMs: number;
  endedAtMs: number;
  result?: string;
  error?: string;
}

export interface ProjectInfo {
  id: string;
  name: string;
  path: string;
  active?: boolean;
  lastUsedAt?: number;
}

/** R362: metadata for one agent in {@code ~/.aethercode/agents/<name>/}.
 *  Mirrors the daemon's `AgentRegistry.AgentMeta` record so the
 *  desktop can render an Agent Manager panel without extra
 *  round-trips. The full body is fetched separately via
 *  {@link AetherCodeRpc.getAgentBody}. */
export interface AgentInfo {
  name: string;
  description: string;
  displayName: string;
  /** per-agent model binding (e.g. "glm/glm-4-flash").
   *  Empty string when the agent inherits the engine's default
   *  model. */
  model: string;
  /** R286 quality preset ("low" / "medium" / "high" /
   *  "xhigh" / opencode aliases). Empty string means
   *  "inherit from env override / bundled default". */
  variant: string;
  lastModifiedMs: number;
}

export interface MetricsSnapshot {
  /** R77 alias for {@code turnsStarted} on the Java side. */
  totalQueries: number;
  /** R77 alias for {@code toolCalls}. */
  totalToolCalls: number;
  /** cumulative input tokens across all LLM calls. The chat
   *  client emits a {@code Usage} event after each call; the engine
   *  accumulates the numbers in {@code MetricsCollector}. */
  inputTokens?: number;
  /** cumulative output tokens. */
  outputTokens?: number;
  /** convenience — input + output. The desktop TokenUsage
   *  panel prefers the split view; this stays for backward
   *  compatibility with any older consumer. */
  totalTokens?: number;
  cacheHitRate?: number;
  uptime?: number;
  costUsd?: number;

  /* ★ R420u (B28): THE DECOMPOSITION GAUGES ★
   *
   * The task-decomposition post closed with "whether the decomposition
   * is right, you cannot see". The daemon counts it — R419r for the
   * shape (how much was decomposed), R420t for the quality (whether it
   * was any good) — and the two renderers draw it.
   *
   * ★ THE TWO RATIOS ARE THE DAEMON'S ★ `subTaskFailureRate` and
   * `subTaskStepsAvg` are computed in `MetricsCollector.snapshot`. A
   * renderer that divided two counters on its own could disagree with
   * the other renderer about the same run — and a gauge that two
   * implementations compute differently is not a gauge. */
  /** sub-tasks that entered the plan. */
  subTasksStarted?: number;
  /** sub-tasks that reached a terminal status (completed / failed / skipped). */
  subTasksEnded?: number;
  /** of those, how many failed. */
  subTaskFailures?: number;
  /** of those, how many were skipped. */
  subTasksSkipped?: number;
  /** sub-tasks whose shape was measured — the denominator of the average. */
  subTasksMeasured?: number;
  /** steps summed over the measured sub-tasks. */
  subTaskStepsTotal?: number;
  /** the longest sub-task, in steps. */
  subTaskStepsMax?: number;
  /** how often a sub-task had to be re-planned, summed. */
  subTaskReplansTotal?: number;
  /** the worst single sub-task's re-plan count — the thrash detector. */
  subTaskReplansMax?: number;
  /** sub-agents the model actually created (not the attempts). */
  subAgentsSpawned?: number;
  /** failures / finished sub-tasks — computed by the daemon. */
  subTaskFailureRate?: number;
  /** steps per measured sub-task — computed by the daemon. */
  subTaskStepsAvg?: number;

  /* ★ R452 (B53): THE COMPRESSION COUNTERS ★
   *
   * The daemon has published these since R718 and NOTHING read them:
   * the panel could not show whether the transcript was compressed at
   * all, let alone whether the compression kept what mattered.  The
   * daemon's own comment promised a "transcript compression events" log
   * — these are the keys it would have read.
   *
   * ★ THE GROUPING IS THE COLLECTOR'S ★ L1 offload / L2 microcompact /
   * L3 dedup / L4 strip / L5 summarise are the transcript pipeline;
   * `memoryCompressions` and friends are the MEMORY side's own (R420r);
   * `fidelityProbes` / `lastFidelityScore` are the second-level gauge
   * (R419q) — "how much" AND "whether it was any good".
   */
  /** tool results offloaded to disk. */
  l1Offloads?: number;
  /** characters saved by the L1 offload. */
  l1CharsSaved?: number;
  /** messages microcompacted. */
  l2Microcompacted?: number;
  /** characters saved by the L2 microcompact. */
  l2CharsSaved?: number;
  /** repeated tool CALLS deduped at the executor. */
  l3DedupHits?: number;
  /** duplicate tool RESULTS collapsed inside the transcript. */
  l3TranscriptDedupHits?: number;
  /** strip-oldest rescues. */
  l4Strips?: number;
  /** messages dropped by L4. */
  l4Dropped?: number;
  /** LLM-driven summarisations that actually ran. */
  l5Compacts?: number;
  /** input tokens the last summarisation consumed. */
  lastCompactionTokens?: number;
  /** consecutive summarisation failures (the circuit breaker). */
  compactFailures?: number;
  /** session-anchor messages the engine injected. */
  anchorInjections?: number;
  /** how many times the MEMORY side compressed. */
  memoryCompressions?: number;
  /** of those, how many produced a MODEL summary. */
  memoryModelSummaries?: number;
  /** of those, how many fell back to the tag-only placeholder line. */
  memoryTagOnlyFallbacks?: number;
  /** how many fidelity probes ran — the count of MEASUREMENTS. */
  fidelityProbes?: number;
  /** the last probe's score, 0..1; 0.0 when no probe ran. */
  lastFidelityScore?: number;
  /**
   * R469: how many MEMORY-side compressions were fidelity-measured.
   *
   * ★ NOT THE TRANSCRIPT SIDE'S PROBE COUNT ★ that one is
   * `fidelityProbes`. This one counts the MEMORY side's own retention
   * measurements — deterministic, no model call, measured on every
   * memory-side compression.
   */
  memoryFidelityProbes?: number;
  /**
   * R469: the last measured memory-side fidelity score, 0..1.
   *
   * ★ A DIFFERENT MEASUREMENT FROM `lastFidelityScore` ★ that one is a
   * MODEL probe (could a summary be turned back into the original?); this
   * one is the retention rate over the block's identity tokens.
   */
  lastMemoryFidelityScore?: number;
}

export interface TraceSummary {
  traceId: string;
  name: string;
  startMs: number;
  endMs?: number;
  status: 'ok' | 'error' | 'running';
  attrs?: Record<string, unknown>;
  parentSpanId?: string | null;
}

export interface SpanNode {
  traceId: string;
  name: string;
  startMs: number;
  endMs?: number;
  status: 'ok' | 'error' | 'running';
  attrs?: Record<string, unknown>;
  parentSpanId?: string | null;
  children: SpanNode[];
}

export interface DaemonInfo {
  port: number;
  wsUrl: string;
  httpUrl: string;
  spawned: boolean;
  jarPath: string;
  /** The cwd the daemon is serving. R82+: set by the Rust side
   *  so the renderer can compare to the user's chosen path. */
  cwd?: string;
}

// R395: the `PreWarmInfo` interface is GONE. It described the
// R199 "keep a sibling daemon warm" design, which R361 retired
// (one daemon; a cwd switch is a single `switchProject` RPC
// inside it) and whose Rust commands were deleted with it. The
// renderer kept the type (and the slot that held it) long after
// the feature it described was gone.

export interface ModelInfo {
  id: string;
  inputPer1k: number;
  outputPer1k: number;
  default: boolean;
}

/** one provider entry from the daemon's
 *  listProviders RPC. Mirrors the engine's
 *  ProviderSpec / ModelSpec. The renderer
 *  surfaces this in the Settings provider
 *  picker; the user picks a row to drive
 *  switchProvider. */
export interface ProviderInfo {
  name: string;
  type: string;
  baseUrl: string;
  apiKeyEnv: string;
  defaultModel: string | null;
  /** R282: true when the {@link apiKeyEnv} env var is
   *  set to a non-blank value in the daemon's process
   *  environment. The renderer uses this to filter the
   *  model picker — providers the user hasn't
   *  configured (no API key) are hidden from the
   *  Settings / dropdown so the user doesn't see a
   *  bunch of models they can't call. */
  hasApiKey?: boolean;
  /** R341: false when a {@code providers.yaml} entry
   *  (or bundled default) explicitly toggled the
   *  provider off. The renderer hides disabled rows
   *  entirely — they shouldn't appear in the picker,
   *  even with "Show all" enabled. Daemon builds
   *  pre-R341 don't send the flag; default to true
   *  on the wire (the daemon's Boolean.TRUE.equals
   *  fallback in ProviderRegistry). */
  enabled?: boolean;
  /** R341: non-secret custom HTTP headers the
   *  Spring AI client attaches to outbound requests
   *  (e.g. anthropic-version, openai-organization).
   *  Excluded from the RPC response when empty. */
  headers?: Record<string, string>;
  /** R341: Spring AI request timeout override (ms). */
  timeout?: number;
  /** R341: Spring AI connect timeout override (ms). */
  connectTimeout?: number;
  models: {
    id: string;
    inputPer1k: number;
    outputPer1k: number;
    context: number;
    default: boolean;
  }[];
}

/** R282: one row of the flat catalog returned by
 *  listAvailableModels (the Settings picker
 *  reads THIS rather than the legacy costTracker-
 *  backed listModels). Carries the
 *  {@link apiKeyEnv} + {@link hasApiKey} fields so
 *  the renderer can group by provider and filter. */
export interface AvailableModelInfo {
  id: string;
  name: string;
  provider: string;
  apiKeyEnv: string;
  hasApiKey: boolean;
  inputPer1k: number;
  outputPer1k: number;
  context: number;
  maxOutput: number;
  default: boolean;
}

/** R285: one variant (Quality preset) of a
 *  single model. Mirrors the daemon's
 *  {@code org.aethercode.core.providers.Variant}
 *  shape — name + description + temperature +
 *  maxTokens + reasoningBudget +
 *  extendedThinking. The Settings panel's
 *  Quality dropdown shows one row per
 *  variant; the picker previews the active
 *  variant's knobs as a read-only line below
 *  the dropdown. */
export interface VariantInfo {
  name: string;
  description: string;
  /** null = inherit from the model's bundled
   *  default. Always populated on the wire
   *  because the daemon fills nulls with the
   *  bundled-default value at RPC time. */
  temperature: number | null;
  maxTokens: number | null;
  reasoningBudget: number | null;
  extendedThinking: boolean | null;
}

/** parsed workflow metadata returned by `listWorkflows` /
 *  `getWorkflow`. The `raw` field is the full YAML body, only
 *  populated for `getWorkflow`. The `steps[]` is the step list
 *  with id + type, which is enough for the input bar's
 *  progress pill (no need to expose the full executor schema
 *  to the renderer). */
export interface WorkflowDoc {
  name: string;
  description: string;
  inputs: string[];
  steps: WorkflowStep[];
  stepCount: number;
}
export interface WorkflowStep {
  id: string;
  type: string;
  /** per-step `continue_on_error: true` flag. When true,
   *  a failure in this step is downgraded to "skipped" and the
   *  workflow keeps advancing. Default false. */
  continueOnError?: boolean;
}

export type NotificationHandler = (params: unknown) => void;

/** R402: one checkpoint point, the shape `checkpoints/list` returns.
 *
 *  ★ `kind` IS THE DAEMON'S VERDICT ★ 'turn' = "a new turn was about to
 *  start here"; 'cancel' = "the run was stopped here". The renderer
 *  displays it — it never re-derives it from the summary text (reading
 *  prose as a contract is the R378 failure mode).
 *
 *  ★ `preview` IS THE DAEMON'S ANSWER TO "WHAT WOULD THIS CHANGE?" ★
 *  The renderer cannot compute it: it never held the snapshot. Each
 *  entry carries `known` — false means "I do not know", which is NOT
 *  the same as zero (R1406).
 */
export interface CheckpointPoint {
  id: string;
  /** the 0-based user-message ordinal the point sits at. */
  userMessageIndex: number;
  /** the transcript index the point sits at. */
  transcriptIndex: number;
  /** one line for the menu. */
  summary: string;
  /** 'turn' | 'cancel' */
  kind: string;
  files: Array<{
    path: string;
    name: string;
    restorable: boolean;
    created: boolean;
  }>;
  preview: Array<{
    name: string;
    linesNow: number;
    linesDelta: number;
    created: boolean;
    known: boolean;
    /**
     * R506: WHY the preview is unknown, as the daemon's CODE — not a
     * sentence. The daemon used to send English prose here, and the menu
     * dropped it inside a Chinese one ("不知道（not restorable）"). The
     * reason is a fact; the wording is the menu's business (see
     * `checkpointNotes.ts`).
     *
     * Absent for an older daemon that sent no reason at all — and absent
     * means "no reason to state", not "some reason we can guess".
     */
    noteStatus?: string | null;
    /** The reason's parameter — the kind of link, for a skipped link. */
    noteDetail?: string | null;
  }>;
  changedFiles: number;
  changedLines: number;
  /** false when at least one preview entry is unknown. */
  previewComplete: boolean;
}

/** R406: what the checkpoint's FILE LIST actually covers.
 *
 *  ★ WHY THE DAEMON HAS TO SAY IT ★ the file list is what a rewind can
 *  undo — and it is derived from the tool calls that NAME a file. The
 *  shell writes files too (`echo x > f`), and it names none, so those
 *  writes are invisible to the snapshot. A menu that lists files
 *  without saying so implies "these are all the files that changed".
 *
 *  ★ THE COVERAGE IS THE DAEMON'S ★ `coveredTools` is derived from the
 *  same map the list is derived from, so it cannot claim more than the
 *  implementation does. The renderer displays it; it never re-derives
 *  a list of its own (R380).
 */
export interface CheckpointFilesCoverage {
  /** the write tools whose files ARE listed (and restored). */
  coveredTools: string[];
  /** whether the shell's writes are covered too. False today. */
  shellCovered: boolean;
  // ★ R506: THERE IS NO `note` HERE ★ the daemon used to publish an
  // English sentence with the coverage, and NOBODY READ IT — this menu
  // builds its own Chinese sentence from the two fields above, and the
  // TUI does not show the coverage at all. A sentence on the wire that
  // every client ignores is a second copy of a fact the clients already
  // have.
}


export class AetherCodeRpc {
  private handlers = new Map<string, Set<NotificationHandler>>();
  private unlisten: UnlistenFn | null = null;
  // RPC event observers. Every call() emits a
  // {method, params, durationMs, success, error?, ts}
  // event after the round-trip completes. The store
  // subscribes via onRpcEvent() and appends to a
  // capped array — the RpcDiagnosticsPanel reads
  // that array. The hook is intentionally NOT
  // coupled to the store (the rpc class is a
  // transport, the store is a domain model) so
  // future consumers (e.g. a dedicated TUI
  // logger) can also subscribe. A Set keeps
  // unsubscribed handlers from leaking (a
  // disconnected store should not pin a dead
  // closure).
  private rpcEventHandlers = new Set<(e: RpcEvent) => void>();

  // subscribe to RPC events. Returns an
  // unsubscribe function. Used by the store; the
  // panel reads from the store, not directly from
  // the rpc, so the rpc has no UI coupling.
  onRpcEvent(handler: (e: RpcEvent) => void): () => void {
    this.rpcEventHandlers.add(handler);
    return () => { this.rpcEventHandlers.delete(handler); };
  }

  // emit to all observers. Swallows
  // individual handler errors so a buggy observer
  // can't take down the call() path.
  private emitRpcEvent(e: RpcEvent) {
    for (const h of this.rpcEventHandlers) {
      try { h(e); } catch { /* ignore */ }
    }
  }
  async start(): Promise<void> {
    if (this.unlisten) return;
    this.unlisten = await listen<{ method: string; params: unknown }>('ws-notify', (event) => {
      const { method, params } = event.payload;
      const set = this.handlers.get(method);
      if (!set) return;
      for (const h of set) {
        try { h(params); } catch (e) { console.error('notif handler threw:', e); }
      }
    });
  }

  async stop(): Promise<void> {
    if (this.unlisten) { this.unlisten(); this.unlisten = null; }
    this.handlers.clear();
  }

  async call<T = unknown>(method: string, params?: unknown): Promise<T> {
    // capture start time + a JSON-safe
    // shallow clone of the params so the diagnostic
    // panel can show what the caller sent. We
    // intentionally don't deep-clone (a
    // 200-field sessionId-bearing object would be
    // expensive to serialise) — a shallow clone
    // via JSON round-trip is good enough for the
    // human-readable panel.
    const startedAt = performance.now();
    const ts = Date.now();
    let paramsSnapshot: unknown = null;
    try {
      paramsSnapshot = params ? JSON.parse(JSON.stringify(params)) : null;
    } catch {
      // Params had a non-serialisable field (function,
      // circular ref). The panel falls back to a
      // "[unserialisable]" placeholder.
      paramsSnapshot = '[unserialisable]';
    }
    try {
      // daemon's strict JSON-RPC handler rejects
      // `params: null` with -32602 (every method
      // requires a params object, even an empty one).
      // Default to `{}` so callers that omit the second
      // arg still get a valid params object — same
      // fix as the tui's `jsonrpc.request()`.
      const result = await invoke<T>('rpc_call', { method, params: params ?? {} });
      const durationMs = Math.round(performance.now() - startedAt);
      this.emitRpcEvent({ method, params: paramsSnapshot, durationMs, success: true, ts });
      return result;
    } catch (e: any) {
      const durationMs = Math.round(performance.now() - startedAt);
      this.emitRpcEvent({
        method,
        params: paramsSnapshot,
        durationMs,
        success: false,
        error: e?.message ?? String(e),
        ts,
      });
      throw e;
    }
  }

  on(method: string, handler: NotificationHandler): () => void {
    let set = this.handlers.get(method);
    if (!set) { set = new Set(); this.handlers.set(method, set); }
    set.add(handler);
    return () => set!.delete(handler);
  }

  /**
   * R400: deliver a notification to the registered handlers.
   *
   * <p>★ WHY THIS EXISTS ★
   * The production path delivers notifications from the WS
   * {@code ws-notify} listener (see {@link #start}). A test that
   * wants to drive the store's real {@code stream_event} /
   * {@code todo_continuation_countdown} handlers has no other way in
   * — the handler map is private, and re-implementing the handler
   * body in the test would pin a COPY of the logic instead of the
   * thing that ships.
   *
   * <p>So the seam dispatches to the SAME handler set the WS
   * listener uses. A handler that throws is swallowed exactly as the
   * production path swallows it.
   */
  __test_dispatchNotification(method: string, params: unknown): void {
    const set = this.handlers.get(method);
    if (!set) return;
    for (const h of set) {
      try { h(params); } catch (e) { console.error('notif handler threw:', e); }
    }
  }

  ping(): Promise<{ ok: true; timestamp: number }> { return this.call('ping'); }
  getState(): Promise<EngineState> { return this.call('getState'); }
  listTools(): Promise<{ tools: ToolInfo[] }> { return this.call('listTools'); }
  // per-tool permission action assessment. The UI uses
  // `tools[i].isSafe` to render a "safe" badge.
  listToolActions(): Promise<{ tools: ToolActionInfo[] }> { return this.call('listToolActions'); }
  // skip-confirmation adoption stats (consumed / armed /
  // prompts / adoption). Refreshed on a tighter interval than
  // getState so the StatusBar's "skip: 4/7" badge updates
  // quickly.
  getSkipStats(opts?: { sessionId?: string }): Promise<{
    sessionId: string;
    consumed: number;
    armed: number;
    prompts: number;
    adoption: number;
  }> { return this.call('getSkipStats', opts ?? {}); }
  /** runtime loop-detector threshold tweak. Pass
   *  `window` and `threshold` as positive integers to
   *  enable the detector; pass either as 0 to disable
   *  (the daemon maps 0 / negative to -1 internally).
   *  Returns the new effective values + a `disabled`
   *  flag so the Settings panel can render the
   *  post-tick state without an extra getState
   *  round-trip. The Settings panel pairs this call
   *  with refreshEngineState() so the canonical
   *  state slice lands in the store. */
  setLoopDetectorThresholds(opts: {
    window: number;
    threshold: number;
    sessionId?: string;
  }): Promise<{ ok: boolean; sessionId?: string; window: number; threshold: number; disabled: boolean; error?: string }> {
    return this.call('setLoopDetectorThresholds', opts);
  }
  /** ★ R417: THE TURN BUDGET KNOB ★ set the turn COUNT and/or the turn's
   *  wall-clock TIME budget on the live engine.
   *
   *  ★ ONLY THE FIELDS YOU PASS ARE CHANGED ★ an absent field leaves that
   *  axis alone, so the Settings panel can push the time axis without
   *  disturbing the count axis (and vice versa). `0` means UNBOUNDED on
   *  both axes; a negative value is rejected by the daemon with a reason
   *  (the store surfaces that reason inline, like the loop detector's).
   *
   *  The daemon answers with the EFFECTIVE values (it normalises the count
   *  to its own -1 sentinel), so the caller persists what the daemon
   *  reports rather than what it asked for. */
  setTurnBudget(opts: {
    maxTurns?: number;
    maxTurnSeconds?: number;
    sessionId?: string;
  }): Promise<{ ok: boolean; sessionId?: string; maxTurns?: number; maxTurnSeconds?: number; disabled?: boolean; error?: string }> {
    return this.call('setTurnBudget', opts);
  }
  /** toggle the daemon-side auto-approve-
   *  low-risk flag. The default (true) matches R87
   *  behaviour; the StatusBar exposes a flip so
   *  a user who wants manual control can disable
   *  it without a restart. The RPC returns the
   *  new value + the cumulative auto-approved
   *  count so the store can mirror the daemon
   *  without an extra getState round-trip. */
  setAutoApproveLowRisk(opts: { enabled: boolean }): Promise<{ ok: boolean; enabled: boolean; autoApprovedCount: number }> {
    return this.call('setAutoApproveLowRisk', opts);
  }
  /** medium+high-risk auto-approve toggle.
   *  Distinct from setAutoApproveLowRisk so the
   *  user can keep everyday read-only shortcuts
   *  on while opting into high-risk auto-allow
   *  for a headless / scripted run. Critical
   *  risk (rm -rf, sudo, mkfs) is NEVER
   *  auto-approved regardless of this flag.
   *  Response carries BOTH counters so a single
   *  round-trip refreshes the StatusBar badge
   *  pair. */
  setAutoApproveMediumHigh(opts: { enabled: boolean }): Promise<{ ok: boolean; enabled: boolean; autoApprovedCount: number; autoApprovedElevatedCount: number }> {
    return this.call('setAutoApproveMediumHigh', opts);
  }
  setModel(model: string, sessionId?: string): Promise<{ ok: true; model: string; sessionId?: string }> { return this.call('setModel', { model, sessionId }); }
  setPermissionMode(mode: string, sessionId?: string): Promise<{ ok: true; mode: string; sessionId?: string }> { return this.call('setPermissionMode', { mode, sessionId }); }
  setSystemPrompt(prompt: string): Promise<{ ok: true }> { return this.call('setSystemPrompt', { prompt }); }
  /**
   * R400: the daemon's `query` returns `{runId, accepted}` — the
   * runId is the handle `cancel` needs. The old declaration said
   * `{ok, messageId}`, which the daemon has NEVER returned; the
   * store therefore had no runId to cancel with, and the desktop's
   * `cancel()` (which sent no params) was answered `-32602`.
   */
  query(prompt: string, opts?: { sessionId?: string }): Promise<{ runId: string; accepted: boolean }> { return this.call('query', { prompt, ...opts }); }
  /**
   * R400: cancel a run.
   *
   * The runId is optional now — the daemon falls back to "the run
   * that currently holds this session's run slot", which is what
   * the desktop wants (the desktop does not always know the
   * runId, e.g. when the run was started before a session switch).
   * The desktop still sends it when it has one, so the daemon does
   * not have to guess.
   */
  cancel(opts?: { runId?: string; sessionId?: string }): Promise<{ cancelled: boolean; runId?: string; sessionId?: string; reason?: string; continuationStopped?: boolean }> { return this.call('cancel', opts ?? {}); }
  /** stop the session's automatic continuation (the boulder hook's
   *  countdown). Distinct from `cancel` — this one does not touch a
   *  running turn, it only disarms the auto-continue. */
  setContinuationStopped(stopped: boolean, sessionId?: string): Promise<{ sessionId: string; stopped: boolean }> {
    return this.call('setContinuationStopped', { stopped, ...(sessionId ? { sessionId } : {}) });
  }
  /**
   * R401: override the intent classifier's profile for this session.
   *
   * `profile` is a profile name (`builder` / `debugger` / `investigator` /
   * `researcher` / `analyst` / `reviewer` / `operator` / `navigator` /
   * `producer`) or `null` / `'auto'` to hand the decision back to the
   * classifier.
   *
   * ★ R411: THIS LIST IS A COPY, AND IT IS ONLY A COMMENT ★ the
   * registry grew a profile (`producer` — a turn whose deliverable has
   * to land on disk but is not code). The picker does NOT read this
   * list: it reads the names the daemon sends back. Keep the comment
   * roughly in step, but never let it become the source.
   *
   * ★ R413: IT GREW AGAIN ★ `investigator` is the READ-ONLY twin of
   * `debugger` — a diagnosis the user asked to LOCATE rather than to
   * fix. Same reason as `producer`: the daemon sends the list, this
   * comment only helps the reader.
   *
   * The daemon REJECTS an unknown name (it does not silently fall back
   * to "auto") — a typo that fell back would look like the override
   * did not take, and the user would be left with a mis-classified
   * turn and no way to tell why. The response carries the valid names
   * so the picker never hard-codes them.
   */
  setProfile(profile: string | null, sessionId?: string): Promise<{ ok: boolean; sessionId?: string; profile?: string | null; profiles?: Array<{ name: string; label: string; description: string }>; error?: string }> {
    return this.call('setProfile', { profile: profile ?? 'auto', ...(sessionId ? { sessionId } : {}) });
  }
  // listSessions accepts optional
  // { limit, withPreview } params. The
  // legacy wire shape is preserved
  // (no-arg call still works). withPreview
  // reads the first user message from
  // each session's JSONL transcript (4 KB
  // cap, regex-only) so the TUI's session
  // picker can render one-line titles.
  listSessions(opts?: { limit?: number; withPreview?: boolean; trashed?: boolean }): Promise<{ sessions: SessionInfo[]; current: string; total?: number; returned?: number; error?: string }> {
    return this.call('listSessions', opts ?? null);
  }
  /** R710-A: soft-delete a session. The session is
   *  hidden from the default listSessions call but
   *  the JSONL transcript + DB row are preserved so
   *  `restoreSession(id)` brings it back. Idempotent:
   *  a second call returns `trashed: false` rather
   *  than an error so the caller's spinner can stop
   *  without a toast. */
  softDeleteSession(sessionId: string): Promise<{ ok: boolean; sessionId: string; trashed?: boolean; note?: string; error?: string }> {
    return this.call('session/softDelete', { sessionId });
  }
  /** R710-A: restore a soft-deleted session. Returns
   *  it to the default listSessions call. */
  restoreSession(sessionId: string): Promise<{ ok: boolean; sessionId: string; error?: string }> {
    return this.call('session/restore', { sessionId });
  }
  /**
   * R434 (B42): rename a session -- set its display title.
   *
   * ★ THE PARAM NAMES ARE THE DAEMON'S ★ the daemon reads `id` and
   * `title` (`session/rename({ id, title })`), NOT `sessionId`. This is
   * the one session-lifecycle call whose params differ from its
   * siblings, so the wrapper takes the daemon's spelling.
   *
   * ★ THE ANSWER REPORTS THE SERVER'S TITLE ★ the daemon trims the
   * name, so `title` here is what the store NOW holds, not what the
   * client asked for (R377's rule: report what the server did). A
   * caller that echoes its own request would claim a name the list
   * does not show.
   *
   * ★ AN EMPTY TITLE IS REFUSED ★ the daemon answers `ok: false` with
   * an error rather than clearing the name (clearing would fall back
   * to the first prompt, which is a legitimate state but is not a
   * rename).
   */
  renameSession(id: string, title: string): Promise<{ ok: boolean; id?: string; title?: string; error?: string }> {
    return this.call('session/rename', { id, title });
  }
  /** R710-A: list soft-deleted sessions (for the trash
   *  view). Equivalent to listSessions({ trashed: true })
   *  but more discoverable from the desktop. */
  listTrashedSessions(): Promise<{ sessions: SessionInfo[]; total?: number; returned?: number; error?: string }> {
    return this.call('listSessions', { trashed: true });
  }
  /** R710-A: permanently remove all soft-deleted
   *  sessions from the SQLite row + JSONL transcript.
   *  Distinct from softDelete (recoverable) — the user
   *  has to explicitly say "yes, empty the trash"
   *  before the data is gone. */
  emptyTrash(opts?: { restoreId?: string }): Promise<{ ok: boolean; trashed?: number; restored?: boolean; sessionId?: string; error?: string }> {
    return this.call('session/trash', opts ?? null);
  }
  loadSession(sessionId: string): Promise<{ ok: true; sessionId: string; messageCount: number }> { return this.call('loadSession', { sessionId }); }
  /** mint a fresh session id on the daemon and start an
   *  empty transcript. Returns the new id; the caller should
   *  follow up with `loadSession(newId)` to make the new
   *  session the active one. R197: the optional `cwd` is
   *  bound to the new session (engine.createSession(cwd)
   *  + setCwd), so the renderer can hand a new project
   *  folder to the daemon and get back a clean session
   *  that operates on that folder — no need to first
   *  switch the cwd and then create.
   * `firstPrompt` is the user's first prompt
   * (or a short prefix of it). The daemon persists it
   * to `session_info.first_prompt` and surfaces it via
   * `listSessions.preview` as a fallback when the
   * transcript has no user-role line yet — i.e. the
   * session was just created and the user message
   * hasn't been written to disk. The desktop's lazy
   * create flow uses this to show a real session title
   * from the moment the user submits the prompt,
   * instead of "New Session" / "Untitled session".
   *
   * R361: this is the LEGACY single-engine path. For
   * multi-session / multi-cwd work the renderer should
   * call {@link #createEngine} instead — that RPC
   * goes through SessionManager and is the foundation
   * for "one daemon, N sessions".
   *
   * ★ THE ANSWER IS THE DAEMON'S SHAPE ★ `createSession` answers
   * `{ ok, sessionId, cwd, worktree, messageCount, active, isolated }`
   * plus `reason` when the worktree could not be isolated. There is
   * NO `note` field — the shape this file used to declare invented
   * one, and it was the SECOND copy of a shape that was right
   * somewhere else (R432 deleted that dead copy; the live one had
   * drifted). */
  createSession(opts?: { cwd?: string; worktree?: string; firstPrompt?: string }): Promise<{ ok: true; sessionId: string; cwd: string; worktree: string; messageCount: number; active: string; isolated: boolean; reason?: string }> {
    return this.call('createSession', {
      cwd: opts?.cwd ?? null,
      worktree: opts?.worktree ?? null,
      firstPrompt: opts?.firstPrompt ?? null,
    });
  }

  // ---- R388c: the worktree lifecycle -------------------------------
  //
  // The desktop is the client that makes worktree
  // isolation usable: it is the UI where the user picks
  // "work in an isolated branch" and later merges it
  // back. The daemon owns the verdict (`isolated`), and
  // these bindings carry it verbatim — the renderer must
  // NOT re-derive isolation from the absence of a branch
  // (R383's lesson: the verdict comes from the daemon).

  /** the daemon's worktree configuration. `available`
   *  says whether REAL git isolation is possible at all;
   *  `reason` says why not when it is not. */
  worktreeStatus(): Promise<{
    ok: boolean;
    sourceRepo: string | null;
    root: string;
    available: boolean;
    reason?: string;
  }> {
    return this.call('worktreeStatus', {});
  }

  /** every worktree the daemon knows about — both the
   *  ones it created and the ones git already had. Each
   *  entry carries `isolated` (the verdict) and `reason`
   *  (a degradation explanation). */
  listWorktrees(): Promise<{
    ok: boolean;
    worktrees: Array<{
      name: string;
      path: string;
      branch: string | null;
      sourceRepo: string | null;
      isolated: boolean;
      reason: string | null;
    }>;
  }> {
    return this.call('listWorktrees', {});
  }

  /** create a git worktree and bind it to a branch
   *  (`aethercode/<name>`). Returns the verdict: a stub
   *  worktree comes back with `ok: true` AND
   *  `isolated: false` — the directory was created, but
   *  it is not git isolation. */
  addWorktree(opts: { name: string; baseBranch?: string | null }): Promise<{
    ok: boolean;
    name?: string;
    path?: string;
    branch?: string | null;
    isolated?: boolean;
    reason?: string | null;
    error?: string;
  }> {
    return this.call('addWorktree', {
      name: opts.name,
      baseBranch: opts.baseBranch ?? null,
    });
  }

  /** remove a worktree. `deleteBranch` defaults to true
   *  on the daemon side; pass false to keep the branch. */
  removeWorktree(opts: { name: string; deleteBranch?: boolean }): Promise<{
    ok: boolean;
    name?: string;
    error?: string;
  }> {
    return this.call('removeWorktree', {
      name: opts.name,
      deleteBranch: opts.deleteBranch ?? true,
    });
  }

  /** merge a worktree's branch back into a target
   *  branch. The daemon REFUSES a dirty worktree and
   *  returns `ok: false` with a reason — the renderer
   *  shows that reason rather than pretending it
   *  worked. */
  mergeWorktree(opts: { name: string; targetBranch?: string | null; removeWorktree?: boolean; deleteBranch?: boolean }): Promise<{
    ok: boolean;
    merged?: boolean;
    targetBranch?: string | null;
    sourceBranch?: string | null;
    commit?: string | null;
    message?: string;
    worktreeRemoved?: boolean;
    branchDeleted?: boolean;
    error?: string;
  }> {
    return this.call('mergeWorktree', {
      name: opts.name,
      targetBranch: opts.targetBranch ?? null,
      removeWorktree: opts.removeWorktree ?? true,
      deleteBranch: opts.deleteBranch ?? false,
    });
  }
  /** R361: create a fresh engine in the daemon's
   *  SessionManager and bind it to a per-session cwd /
   *  worktree / model. This is the multi-session API
   *  that lets a single daemon host many engines, each
   *  rooted at its own cwd. The desktop calls this
   *  from `createNewSession` (no daemon swap, just
   *  one RPC round-trip). The new engine is registered
   *  but NOT auto-activated — the renderer follows up
   *  with {@link #setActiveEngine} to make it the
   *  active one.
   *
   *  Empty / null params return `{ok: false}` — the
   *  daemon requires an explicit sessionId so we
   *  don't mint empty placeholder sessions (R361 PM
   *  note: avoid empty session rows). */
  createEngine(opts: { sessionId: string; cwd?: string | null; worktree?: string | null; model?: string | null }): Promise<{ ok: boolean; sessionId?: string; created?: boolean; alreadyExists?: boolean; active?: boolean; error?: string }> {
    return this.call('createEngine', {
      sessionId: opts.sessionId,
      cwd: opts.cwd ?? null,
      worktree: opts.worktree ?? null,
      model: opts.model ?? null,
    });
  }
  /** R361: switch the daemon's active session. The
   *  caller typically follows up with loadSession() to
   *  hydrate the transcript. */
  setActiveEngine(sessionId: string): Promise<{ ok: boolean; sessionId?: string; activeSessionId?: string; error?: string }> {
    return this.call('setActiveEngine', { sessionId });
  }
  /** remove a session file from the store. The active
   *  session cannot be deleted (the daemon rejects with
   *  IllegalStateException). */
  deleteSession(sessionId: string): Promise<{ ok: true; sessionId: string; removed: boolean }> { return this.call('deleteSession', { sessionId }); }
  // listAgents / getAgentBody are defined further below in
  // the agent picker section (line ~935). The block above
  // used to declare them with the narrower R362 round 1
  // shape (AgentInfo + { ok: boolean, error?: string });
  // R362 round 2 extended them to AgentMeta (which carries
  // R286's variant field) and changed ok to the literal
  // `true`. The narrower declaration was kept around as
  // a "remove before R373 release" task; this comment
  // marks it as done. The remaining declaration below is
  // the canonical one.
  // listTasks / createTask / updateTaskStatus
  // are defined in the prior round block below (line ~500).
  // The original legacy-3 listTasks shape returned
  // a different format (tool-call derived) and was
  // replaced; the new shape matches the engine's
  // TaskRegistry output.
  // R392: `current` is the daemon's CURRENT working directory (the
  // project the desktop is bound to). The renderer needs it at
  // start-up to restore its own `cwd` — without it the desktop showed
  // an empty cwd and the user had no project (and therefore no
  // "new session" button) even though the daemon was perfectly
  // healthy.
  listProjects(): Promise<{ projects: ProjectInfo[]; current?: string | null }> { return this.call('listProjects'); }
  switchProject(projectId: string): Promise<{ ok: true; project: ProjectInfo }> { return this.call('switchProject', { projectId }); }
  /**
   * ★ R477: answer a permission ask.
   *
   * <p>`opts.optionIndex` names the option the user picked from the
   * matrix the daemon published; the daemon looks it up in ITS OWN
   * list, so the answer cannot name an option that was never offered.
   * `opts.scope` is the fallback for a client that does not send an
   * index ("remember this decision at this scope").
   *
   * <p>Both fields are OMITTED when absent, so an answer to a daemon
   * that predates R477 is byte-identical to the pre-R477 answer.
   */
  permissionResponse(
    requestId: string,
    allow: boolean,
    opts?: { scope?: 'session' | 'project' | 'user'; optionIndex?: number },
  ): Promise<{ ok: boolean }> {
    const params: Record<string, unknown> = { requestId, decision: allow ? 'allow' : 'deny' };
    if (opts?.optionIndex !== undefined) params.optionIndex = opts.optionIndex;
    if (opts?.scope) params.scope = opts.scope;
    return this.call('permissionResponse', params);
  }
  getMetrics(): Promise<MetricsSnapshot> { return this.call('getMetrics'); }
  getTraces(limit?: number): Promise<{ traces: TraceSummary[]; inFlight: number; completed: number }> { return this.call('getTraces', { limit: limit ?? 10 }); }
  getTrace(traceId: string): Promise<{ root: SpanNode; orphans: SpanNode[] }> { return this.call('getTrace', { traceId }); }
  listModels(): Promise<{ models: ModelInfo[]; default: string }> { return this.call('listModels'); }
  /** retry a previously-failed sub-task. The backend delegates
   *  to query() with a synthesised "[R89 retry] <goal>" prompt; the
   *  full transcript is preserved so the model has all prior context.
   *  Returns `{ runId, accepted }`. */
  retrySubTask(goal: string, hint?: string): Promise<{ runId: string; accepted: boolean }> {
    return this.call('retrySubTask', { goal, hint: hint ?? null });
  }
  /** install a per-(tool, target) override on top of the
   *  current permission policy. Mirrors the "始终允许 <tool>" button
   *  the PermissionList exposes. Returns `{ ok, tool, target,
   *  decision }`. */
  permissionPolicyOverride(
    tool: string,
    decision: 'allow' | 'deny',
    opts?: { target?: string; scope?: 'session' | 'project' | 'user' },
  ): Promise<{ ok: boolean; tool: string; target: string; decision: string; scope: string }> {
    // when the caller passes no target, omit the
    // field instead of sending `null`. The Java side
    // `String.valueOf(null)` returns the literal string
    // "null", which the rule-matcher then regex-quotes
    // as `\Qnull\E` and never matches anything. Omitting
    // the field means `p.get("target")` returns null on
    // the Java side, which our R200 fix there treats as
    // "match all invocations of this tool" (a blank
    // matcher). Symmetric defence: the Java side also
    // tolerates the literal "null" string.
    const params: Record<string, unknown> = { tool, decision, scope: opts?.scope ?? 'session' };
    if (opts?.target !== undefined) {
      params.target = opts.target;
    }
    return this.call('permissionPolicyOverride', params);
  }
  /** list memory files in a scope. The browser calls this
   *  once per scope on mount. `files` is sorted MEMORY.md first,
   *  then by mtime desc.
   *
   *  R172 fix: the wire name is `listMemoryFiles` (R92
   *  file-based), NOT `listMemory` (R127 entry-based). The two
   *  shapes are different:
   *    listMemoryFiles  -> { files: [...], count }  (R92 file-based, what MemoryPanel wants)
   *    listMemory       -> { ok, entries, count }   (R127 entry-based, different surface)
   *  legacy the code was calling `listMemory` and then reading
   *  `r.files` from the response — the field doesn't exist on
   *  the entry-based shape, so `r.files` was always undefined.
   *  The downstream `setFiles((f) => ({...f, [scope]: r.files}))`
   *  clobbered `files[scope]` with undefined, and the very next
   *  render of `MemoryPanel` crashed in a `useMemo` that did
   *  `files.USER.length + files.PROJECT.length + files.LOCAL.length`
   *  on the now-undefined slots. The crash took the whole right
   *  panel down with it (the parent component is the closest
   *  error boundary), which is what the user saw as
   *  "Disconnected" + a blank window. */
  listMemoryFiles(scope: 'USER' | 'PROJECT' | 'LOCAL', agentType: string): Promise<{
    files: { name: string; path: string; size: number; mtime: number; isEntry: boolean; scope: string }[];
    count: number;
  }> {
    return this.call('listMemoryFiles', { scope, agentType });
  }
  /** read a memory file's content. Returns the raw markdown
   *  text. The engine re-parses the same string when it next
   *  recalls this file. R172: same wire-name fix as above —
   *  readMemoryFile (file-based), not readMemory (entry-based). */
  readMemoryFile(scope: 'USER' | 'PROJECT' | 'LOCAL', agentType: string, name: string): Promise<{ content: string }> {
    return this.call('readMemoryFile', { scope, agentType, name });
  }
  /** write a memory file's content. Returns the absolute
   *  path the daemon wrote to (handy for the "open in OS" affordance
   *  if we add one later). R172: wire-name fix. */
  writeMemoryFile(scope: 'USER' | 'PROJECT' | 'LOCAL', agentType: string, name: string, content: string): Promise<{ ok: boolean; path: string }> {
    return this.call('writeMemoryFile', { scope, agentType, name, content });
  }
  /** delete a memory file. Idempotent. R172: wire-name fix. */
  deleteMemoryFile(scope: 'USER' | 'PROJECT' | 'LOCAL', agentType: string, name: string): Promise<{ ok: boolean }> {
    return this.call('deleteMemoryFile', { scope, agentType, name });
  }
  /** reset the loop detector's tier to 0. The desktop
   *  LoopGuardBanner's "Continue" button calls this when the user
   *  decides "yes, this loop is intentional — keep going". The
   *  `kind` param is informational only (the current detector
   *  has a single tier counter, not one per kind); the field
   *  is accepted so future R102+ can support per-kind ack
   *  without a frontend rewrite. Resolves to `{ ok, tier, kind,
   *  wasTier? }`. */
  loopAck(opts?: { runId?: string; kind?: 'all' | 'long_output' | 'same_fingerprint' | 'same_error' | 'user_interrupt' }): Promise<{ ok: boolean; tier: number; kind: string; wasTier?: number; reason?: string }> {
    return this.call('loopAck', {
      runId: opts?.runId ?? null,
      kind: opts?.kind ?? 'all',
    });
  }
  /** list workflows in `<cwd>/.aethercode/workflows/*.yaml`.
   *  The desktop calls this once on app start and again whenever
   *  the user opens the workflow picker — the response is cheap
   *  (a directory scan + small parse) and the picker is
   *  user-driven so there's no need to subscribe to changes.
   *  Shape: `{ workflows: WorkflowDoc[], count, dir }`. */
  listWorkflows(): Promise<{
    workflows: WorkflowDoc[];
    count: number;
    dir: string;
  }> {
    return this.call('listWorkflows', null);
  }
  /** read a single workflow's raw YAML + parsed metadata.
   *  Used by the input bar's "selected workflow" pill to show the
   *  declared inputs / step list. Shape: `{ ok, name, description,
   *  inputs, steps, raw }`. */
  getWorkflow(name: string): Promise<{
    ok: boolean;
    name: string;
    description: string;
    inputs: string[];
    steps: WorkflowStep[];
    raw: string;
    stepCount: number;
  }> {
    return this.call('getWorkflow', { name });
  }
  /** kick off a workflow run. For now the daemon emits a
   *  `workflow_step` side note per declared step and returns the
   *  run id. R103 will wire the executor that advances the steps
   *  from "pending" → "running" → "ok" / "error". Shape: `{ ok,
   *  runId, name, stepCount, accepted, note }`. */
  runWorkflow(name: string, inputs: Record<string, unknown> = {}): Promise<{
    ok: boolean;
    runId: string;
    name: string;
    stepCount: number;
    accepted: boolean;
    note?: string;
  }> {
    return this.call('runWorkflow', { name, inputs });
  }
  /** write a workflow YAML. Used by `/workflow create`
   *  and `/workflow modify`. The daemon path-scope check
   *  refuses names with `..` or path separators; the call
   *  here is otherwise idempotent (overwrites on name
   *  collision). Shape: `{ ok, path, name }`. */
  writeWorkflow(name: string, content: string): Promise<{
    ok: boolean;
    path?: string;
    name?: string;
    reason?: string;
  }> {
    return this.call('writeWorkflow', { name, content });
  }
  /** delete a workflow YAML. Idempotent — returns
   *  `{ok: true, removed: false}` for a missing file so the
   *  desktop can safely retry. Shape: `{ ok, removed, name }`. */
  deleteWorkflow(name: string): Promise<{
    ok: boolean;
    removed: boolean;
    name?: string;
    reason?: string;
  }> {
    return this.call('deleteWorkflow', { name });
  }
  /** list files under `<cwd>/` for the input bar's
   *  `@`-mention autocomplete. The daemon walks up to
   *  depth 6 and skips common noise dirs (node_modules,
   *  .git, target, etc.). Shape: `{ files: string[], count,
   *  dir }`. */
  listCwdFiles(query: string = '', max: number = 50): Promise<{
    files: string[];
    count: number;
    dir: string;
    error?: string;
  }> {
    return this.call('listCwdFiles', { query, max });
  }

  // The desktop's SkillsPanel (right panel) calls these to
  // discover available skills and to fetch a skill's full
  // body on demand. The reload RPC is wired to a small "↻"
  // button so the user can force a re-scan after adding a
  // new SKILL.md without restarting the daemon.
  listSkills(): Promise<{ ok: true; count: number; skills: SkillMeta[] }> {
    return this.call('listSkills');
  }
  getSkillBody(name: string): Promise<{
    ok: boolean;
    name: string;
    body?: string;
    path?: string;
    lastModifiedMs?: number;
    error?: string;
  }> {
    return this.call('getSkillBody', { name });
  }
  reloadSkills(): Promise<{ ok: true; count: number; reloadedAt: number }> {
    return this.call('reloadSkills');
  }

  // R700 — SDD product integration. Desktop drives the 8-phase
  // SDD workflow by calling these RPCs directly instead of going
  // through the regular chat path. The daemon's SddOrchestrator
  // owns the state machine + LLM calls + artefact writes; the
  // desktop is just a status renderer.
  //
  // Wire shape matches what the daemon emits in
  // aethercode-sdd/SddOrchestrator + AetherCodeMethods.sddStateToMap.
  sddStart(intent: string, cwd: string): Promise<{
    ok: boolean;
    error?: string;
    code?: string;
    state?: SddRunState;
  }> {
    return this.call('sdd.start', { intent, cwd });
  }
  sddAdvance(slug: string, action: 'approve' | 'modify' | 'skip' | 'abort',
              feedback?: string, cwd?: string): Promise<{
    ok: boolean;
    error?: string;
    code?: string;
    state?: SddRunState;
  }> {
    return this.call('sdd.advance', { slug, action, feedback, cwd });
  }
  sddStatus(slug: string, cwd: string): Promise<{
    ok: boolean;
    error?: string;
    code?: string;
    state?: SddRunState;
  }> {
    return this.call('sdd.status', { slug, cwd });
  }
  sddAbort(slug: string, cwd: string): Promise<{
    ok: boolean;
    error?: string;
    code?: string;
    state?: SddRunState;
  }> {
    return this.call('sdd.abort', { slug, cwd });
  }
  sddListRuns(cwd: string): Promise<{
    ok: boolean;
    error?: string;
    code?: string;
    runs?: SddRunState[];
  }> {
    return this.call('sdd.listRuns', { cwd });
  }

  // The desktop surfaces the available Mavis agents in a
  // picker (used by the workflow editor's "agent" step) and
  // previews the body in a modal before wiring the agent
  // into a workflow.
  listAgents(): Promise<{ ok: true; count: number; agents: AgentInfo[] }> {
    return this.call('listAgents');
  }
  getAgentBody(name: string): Promise<{
    ok: boolean;
    name: string;
    body?: string;
    path?: string;
    /** frontmatter fields returned alongside
     *  the body so the AgentEditor can prefill
     *  description / displayName / model on edit.
     *  Empty strings when the field is missing in
     *  the on-disk frontmatter. */
    description?: string;
    displayName?: string;
    model?: string;
    /** R286: per-agent quality preset
     *  (low / medium / high / xhigh). Empty
     *  string means the agent has no variant
     *  binding — the executor falls back to
     *  AETHERCODE_SUBAGENT_VARIANT, then the
     *  bundled default. */
    variant?: string;
    lastModifiedMs?: number;
    error?: string;
  }> {
    // R286: the variant field was added in
    // R286 to the daemon's getAgentBody
    // response. Older daemons (pre-R286) don't
    // return it; the type stays optional so a
    // mixed deployment doesn't break the
    // renderer's TS check. We cast through
    // unknown because `call` is generic in its
    // return type — the cast tells TS the
    // extended shape including the new
    // variant field is the canonical contract.
    return this.call('getAgentBody', { name }) as unknown as Promise<{
      ok: boolean;
      name: string;
      body?: string;
      path?: string;
      description?: string;
      displayName?: string;
      model?: string;
      variant?: string;
      lastModifiedMs?: number;
      error?: string;
    }>;
  }

  // The Settings panel's "Agents" tab uses
  // these to manage agents on disk. The
  // shape mirrors the daemon's AgentRegistry
  // write path: a free-form body plus named
  // frontmatter params (description,
  // displayName, model, variant).
  createAgent(opts: {
    name: string;
    description?: string;
    displayName?: string;
    model?: string;
    /** R286: per-agent quality preset
     *  (low / medium / high / xhigh). The
     *  daemon writes it to frontmatter only
     *  when non-blank; empty means "inherit
     *  from the engine's env override". */
    variant?: string;
    body: string;
  }): Promise<{ ok: true; name: string }> {
    return this.call('createAgent', {
      name: opts.name,
      description: opts.description ?? null,
      displayName: opts.displayName ?? null,
      model: opts.model ?? null,
      variant: opts.variant ?? null,
      body: opts.body,
    });
  }
  updateAgent(opts: {
    name: string;
    description?: string;
    displayName?: string;
    model?: string;
    variant?: string;
    body: string;
  }): Promise<{ ok: true; name: string }> {
    return this.call('updateAgent', {
      name: opts.name,
      description: opts.description ?? null,
      displayName: opts.displayName ?? null,
      model: opts.model ?? null,
      variant: opts.variant ?? null,
      body: opts.body,
    });
  }
  deleteAgent(name: string): Promise<{ ok: true; name: string }> {
    return this.call('deleteAgent', { name });
  }
  reloadAgents(): Promise<{ ok: true; count: number }> {
    return this.call('reloadAgents', null);
  }

  // The StatusBar polls getEngineStats every 5s; the
  // Settings panel writes setConcurrencyProfile when the
  // user picks a profile from the dropdown. The
  // getEngineStats return type matches
  // org.aethercode.core.concurrency.EngineStats.toMap().
  getEngineStats(): Promise<{
    ok: true;
    memUsedBytes: number;
    memMaxBytes: number;
    memUsedMb: number;
    memMaxMb: number;
    memPct: number;
    throttled: boolean;
    backpressured: boolean;
    queriesInFlight: number;
    maxConcurrentQueries: number;
    toolsInFlight: number;
    maxConcurrentTools: number;
    branchesInFlight: number;
    maxConcurrentBranches: number;
    concurrencyProfile: string;
    sampledAtMs: number;
  }> {
    return this.call('getEngineStats');
  }
  setConcurrencyProfile(profile: 'low' | 'normal' | 'high'): Promise<{
    ok: true;
    profile: string;
  }> {
    return this.call('setConcurrencyProfile', { profile: profile as string });
  }

  // The renderer's Settings panel reads
  // listProviders() on open to populate the
  // provider picker; switchProvider() rebuilds
  // the engine's ChatClient on the fly. The
  // "currentProvider" / "currentModel" fields
  // let the renderer highlight the active row
  // in the picker so the user sees what's
  // currently driving the engine.
  listProviders(): Promise<{
    ok: true;
    providers: ProviderInfo[];
    currentProvider: string | null;
    currentModel: string | null;
  }> {
    return this.call('listProviders', null);
  }
  // R282: registry-backed catalog. The Settings
  // panel reads this so the model picker shows
  // every model across every provider that has an
  // API key configured in the daemon's process
  // environment. Returns the flat catalog (one row
  // per model) plus a top-level {@code providers}
  // block (one row per provider) carrying the
  // per-provider hasApiKey flag. Replaces the
  // legacy listModels for the Settings panel; the
  // legacy RPC stays for the engine-state spend
  // view.
  listAvailableModels(): Promise<{
    ok: true;
    models: AvailableModelInfo[];
    providers: {
      name: string;
      apiKeyEnv: string;
      hasApiKey: boolean;
      defaultModel: string | null;
    }[];
    currentProvider: string | null;
    currentModel: string | null;
  }> {
    return this.call('listAvailableModels', null);
  }
  switchProvider(opts: {
    provider: string;
    model?: string | null;
    variant?: string | null;
  }): Promise<{
    ok: true;
    provider: string;
    model: string;
    variant: string | null;
    activeVariant: import('./methods').VariantInfo | null;
  }> {
    return this.call('switchProvider', {
      provider: opts.provider,
      model: opts.model ?? null,
      variant: opts.variant ?? null,
    });
  }
  // R285: switch just the variant without
  // touching the provider / model. Mirrors
  // the {@code switchVariant} RPC. The
  // desktop's Quality pills row calls this
  // on click. The daemon normalises the
  // name (case-insensitive) and returns the
  // active variant row so the renderer can
  // echo it in a preview chip ("0.7 /
  // 32K / no thinking").
  switchVariant(opts: {
    variant: string;
  }): Promise<{
    ok: true;
    variant: string;
    activeVariant: import('./methods').VariantInfo | null;
  }> {
    return this.call('switchVariant', {
      variant: opts.variant,
    });
  }
  // R284: pre-compaction snapshot access. The desktop
  // MessageList calls compactListSnapshots to populate
  // the "View original" affordance on summary messages
  // and compactGetSnapshot to load the actual transcript
  // into a modal. Both RPCs are read-only — the daemon
  // owns the on-disk SnapshotStore.
  compactListSnapshots(opts?: { sessionId?: string }): Promise<{
    ok: true;
    sessionId: string | null;
    snapshots: Array<{
      compactionIndex: number;
      originalMessageCount: number;
      keptMessageCount: number;
      createdAt: string | null;
      fileName: string;
      summary: string;
    }>;
  }> {
    return this.call('compact/listSnapshots', {
      sessionId: opts?.sessionId ?? null,
    });
  }
  compactGetSnapshot(opts: {
    sessionId?: string;
    compactionIndex: number;
  }): Promise<{
    ok: true;
    snapshot: {
      compactionIndex: number;
      originalMessageCount: number;
      keptMessageCount: number;
      createdAt: string | null;
      fileName: string;
      summary: string;
      messages: Array<Record<string, unknown>>;
    };
  } | {
    ok: false;
    error: string;
  }> {
    return this.call('compact/getSnapshot', {
      sessionId: opts.sessionId ?? null,
      compactionIndex: opts.compactionIndex,
    });
  }

  // R402: the CHECKPOINT surface — the data behind the rewind menu.
  //
  // ★ WHY THE RENDERER KEEPS NO COPY OF THE SHAPE ★ the daemon owns
  // the taxonomy (a point is a "turn" or a "cancel", and only the
  // daemon knows which), the preview (what a restore would change),
  // and the evicted counter. The renderer asks and displays.
  //
  // ★ THE FILE LIST IS THE POINT'S OWN ★ the daemon stores the files
  // with the point (R403) — the renderer never re-derives them from
  // the transcript, because after a restart the transcript has moved
  // on and the re-derived set would be a different set.
  checkpointsList(opts?: { sessionId?: string | null }): Promise<{
    ok: boolean;
    error?: string;
    checkpoints: CheckpointPoint[];
    evicted: number;
    // R406: what the file list covers. Optional because an OLDER daemon
    // does not send it — and a missing field must not crash the menu.
    filesCoverage?: CheckpointFilesCoverage;
  }> {
    return this.call('checkpoints/list', {
      sessionId: opts?.sessionId ?? null,
    });
  }
  // scope: 'code' | 'conversation' | 'both'
  checkpointsRestore(opts: {
    sessionId?: string | null;
    id: string;
    scope: 'code' | 'conversation' | 'both';
  }): Promise<{
    ok: boolean;
    reason?: string;
    // ★ THE DAEMON USES TWO ERROR FIELDS ★ `reason` when the OPERATION
    // was refused ("no such checkpoint", "the summariser refused") and
    // `error` when the SESSION could not be resolved ("no such
    // sessionId"). A client that reads only one of them shows a generic
    // fallback for the other case — so both are declared, and the menu
    // reads `reason` first, then `error`.
    error?: string;
    id?: string;
    scope?: string;
    restored?: string[];
    deleted?: string[];
    // ★ R419r (A9): `skipped` IS EVERY FILE THE RESTORE DID NOT PUT
    // BACK ★ — the files whose content was never captured AND the
    // links the restore refused to write through. `links` says which
    // of them were links and what kind, so a client that wants the
    // reason does not have to re-derive it from the names.
    skipped?: string[];
    links?: Array<{ name: string; kind: 'symlink' | 'hardlink' | string }>;
    skippedCount?: number;
    failed?: string[];
    changed?: number;
    conversation?: Record<string, unknown>;
    // R406: the restore is scoped to what it covered — present only
    // when the CODE was in scope (the daemon omits the file outcome
    // otherwise).
    filesCoverage?: CheckpointFilesCoverage;
  }> {
    return this.call('checkpoints/restore', {
      sessionId: opts?.sessionId ?? null,
      id: opts.id,
      scope: opts.scope,
    });
  }
  // mode: 'from' | 'up_to' — 'from' splits BEFORE the point, 'up_to'
  // folds the point's own message into the summary. Both keep the tail.
  checkpointsSummarize(opts: {
    sessionId?: string | null;
    checkpointId: string;
    mode: 'from' | 'up_to';
  }): Promise<{
    ok: boolean;
    reason?: string;
    // the daemon's OTHER error field — see the note on `checkpointsRestore`.
    error?: string;
    checkpointId?: string;
    target?: number;
    summarized?: number;
    kept?: number;
    transcriptSize?: number;
  }> {
    return this.call('checkpoints/summarize', {
      sessionId: opts?.sessionId ?? null,
      checkpointId: opts.checkpointId,
      mode: opts.mode,
    });
  }

  // The user explicitly asked for "a summary
  // regardless of whether the task ended
  // correctly" — so this RPC always returns
  // the current SessionStats snapshot
  // (files_written / files_read / shell_calls
  // / state / last_error / by_tool /
  // summary_text).
  summary(opts?: { sessionId?: string | null }): Promise<SessionSummary> {
    return this.call('summary', { sessionId: opts?.sessionId ?? null });
  }
  // Off by default. The TUI Settings panel
  // surfaces this as a checkbox; flipping it
  // on makes crashed children respawn up to
  // MAX_RESTARTS_PER_CHILD (5) times.
  setAutoRestart(opts: { enabled: boolean }): Promise<{
    ok: boolean;
    enabled: boolean;
    autoRestart: boolean;
  }> {
    return this.call('setAutoRestart', { enabled: opts.enabled });
  }
  // ---- R153: forward a JSON-RPC notification
  // (fire-and-forget) to a child daemon via
  // the supervisor. Used when the TUI is
  // connected to the supervisor (not the
  // child) and needs to relay user events
  // like permission_response or loop_ack.
  proxyNotification(opts: {
    childId: string;
    method: string;
    params: unknown;
  }): Promise<{ ok: boolean; forwarded: boolean }> {
    return this.call('proxyNotification', {
      childId: opts.childId,
      method: opts.method,
      params: opts.params,
    });
  }
  // Returns the engine's in-memory transcript for the
  // currently-loaded session. Used by the desktop to
  // back-fill its `messages` array on first launch and
  // after a WS reconnect (the `transcript_event`
  // subscriber is unreliable for events that fired
  // before it attached). The shape matches the payload
  // the daemon broadcasts via `transcript_event` with
  // action "sync", so the same Message→ChatMessage
  // adapter handles both paths.
  getTranscript(): Promise<{
    ok: true;
    sessionId: string;
    messages: Array<{
      id: string;
      role: 'user' | 'assistant' | 'system' | 'tool_result';
      content: Array<{
        type: 'text' | 'tool_use' | 'tool_result';
        text?: string;
        id?: string;
        name?: string;
        input?: Record<string, unknown>;
        tool_use_id?: string;
        content?: unknown;
        is_error?: boolean;
      }>;
      timestamp: number;
      metadata: Record<string, unknown>;
    }>;
  }> {
    return this.call('getTranscript', null);
  }

  // The desktop's Kanban board creates new tasks
  // (the "+" button), updates their status (drag-drop
  // to a new column), and lists the live set on mount.
  // The shape matches the TaskRegistry's Task record
  // (lowercased enum names) so the renderer's
  // adapter can share the same TypeScript type.
  // The `task_event` WS subscription (registered in
  // store/index.ts) keeps the columns in sync with
  // the engine's view without polling.
  listTasks(): Promise<{
    tasks: TaskInfo[];
    count: number;
  }> {
    return this.call('listTasks', null);
  }
  createTask(opts: {
    description: string;
    type?: 'user' | 'agent' | 'subagent' | 'system';
    parentTaskId?: string;
  }): Promise<{
    ok: true;
    task: TaskInfo;
  }> {
    return this.call('createTask', {
      description: opts.description,
      type: opts.type ?? 'user',
      parentTaskId: opts.parentTaskId ?? null,
    });
  }
  updateTaskStatus(opts: {
    id: string;
    status: 'pending' | 'running' | 'completed' | 'failed' | 'killed';
  }): Promise<{
    ok: true;
    task: TaskInfo;
  }> {
    return this.call('updateTaskStatus', {
      id: opts.id,
      status: opts.status,
    });
  }

  // R361: CWD is no longer a daemon-swap operation.
  // Rust supervisor forwards to daemon's bindSessionCwd
  // (per-session cwd binding on the active engine).
  // `swapped` is now always false (no daemon swap); it's
  // kept in the return shape for backwards compat with
  // any renderer code that branches on it. When the
  // caller has no active session yet (first-launch
  // project pick), pass `sessionId: null` and the
  // supervisor just updates the persisted cwd slot.
  setCwd(path: string, sessionId?: string | null): Promise<{ cwd: string; sessionId: string | null; swapped: boolean }> {
    return invoke('set_cwd', { path, sessionId: sessionId ?? null });
  }

  getCwd(): Promise<string | null> {
    return invoke<string | null>('get_cwd');
  }

  // The desktop's MemoryPanel and the right-rail
  // "session vs project vs user" tabs call these.
  // Shapes match the daemon's
  // org.aethercode.protocol.methods.AetherCodeMethods
  // implementation:
  //   - getMemory({scope, key, sessionId?})
  //   - setMemory({scope, key|content, value?, sessionId?})
  //   - listMemory({scope, sessionId?, cwd?})
  //   - deleteMemory({scope, key, sessionId?})
  //   - compressProjectMemory({cwd, threshold?, keepRecent?, force?})
  // The PROJECT scope is bound to a cwd, not a session —
  // the daemon reads the cwd from the engine's appState
  // unless the caller passes one explicitly (used by
  // Settings → Memory's "force compress now" affordance).
  // The SESSION scope needs a sessionId; the renderer
  // always passes the active one to keep the engine and
  // the renderer looking at the same scope.
  getMemory(opts: {
    scope: 'USER' | 'PROJECT' | 'SESSION';
    key: string;
    sessionId?: string | null;
    cwd?: string | null;
  }): Promise<{
    ok: boolean;
    scope: string;
    sessionId?: string;
    cwd?: string;
    key: string;
    content?: string;
    value?: string;
    tags?: string[];
    createdAt?: string;
    updatedAt?: string;
    createdAtMs?: number;
    updatedAtMs?: number;
    reason?: string;
  }> {
    return this.call('getMemory', {
      scope: opts.scope,
      key: opts.key,
      sessionId: opts.sessionId ?? null,
      cwd: opts.cwd ?? null,
    });
  }
  setMemory(opts: {
    scope: 'USER' | 'PROJECT' | 'SESSION';
    key: string;
    content?: string;
    value?: string;
    tags?: string[];
    sessionId?: string | null;
    cwd?: string | null;
  }): Promise<{
    ok: boolean;
    scope: string;
    sessionId?: string;
    cwd?: string;
    key: string;
    autoCompress?: boolean;
    projectCompressThreshold?: number;
    currentSize?: number;
    reason?: string;
  }> {
    return this.call('setMemory', {
      scope: opts.scope,
      key: opts.key,
      content: opts.content ?? opts.value ?? null,
      value: opts.value ?? opts.content ?? null,
      tags: opts.tags ?? null,
      sessionId: opts.sessionId ?? null,
      cwd: opts.cwd ?? null,
    });
  }
  listMemory(opts: {
    scope: 'USER' | 'PROJECT' | 'SESSION';
    sessionId?: string | null;
    cwd?: string | null;
  }): Promise<{
    ok: boolean;
    scope: string;
    sessionId?: string;
    cwd?: string;
    count: number;
    autoCompress?: boolean;
    projectCompressThreshold?: number;
    keepRecent?: number;
    entries: Array<{
      key: string;
      content?: string;
      value?: string;
      tags?: string[];
      createdAt?: string;
      updatedAt?: string;
      createdAtMs?: number;
      updatedAtMs?: number;
    }>;
    reason?: string;
  }> {
    return this.call('listMemory', {
      scope: opts.scope,
      sessionId: opts.sessionId ?? null,
      cwd: opts.cwd ?? null,
    });
  }
  deleteMemory(opts: {
    scope: 'USER' | 'PROJECT' | 'SESSION';
    key: string;
    sessionId?: string | null;
    cwd?: string | null;
  }): Promise<{
    ok: boolean;
    scope: string;
    sessionId?: string;
    cwd?: string;
    key: string;
    reason?: string;
  }> {
    return this.call('deleteMemory', {
      scope: opts.scope,
      key: opts.key,
      sessionId: opts.sessionId ?? null,
      cwd: opts.cwd ?? null,
    });
  }
  compressProjectMemory(opts: {
    cwd: string;
    threshold?: number;
    keepRecent?: number;
    force?: boolean;
    sessionId?: string | null;
  }): Promise<{
    ok: boolean;
    compressed: boolean;
    beforeCount: number;
    afterCount: number;
    reason: string;
    cwd: string;
    file: string;
  }> {
    return this.call('compressProjectMemory', {
      cwd: opts.cwd,
      threshold: opts.threshold ?? null,
      keepRecent: opts.keepRecent ?? null,
      force: opts.force ?? null,
      sessionId: opts.sessionId ?? null,
    });
  }
  // bindSessionCwd replaces the Tauri-only setCwd
  // path so multi-session TUI/Desktop clients can pin
  // a cwd to a specific session. The daemon persists
  // the new cwd into the sessions.db table and emits a
  // NOTIFY_CWD_CHANGED notification that every
  // connected client can listen for.
  //
  // Note: there's also a legacy `switchProject(projectId)`
  // overload from R83 that operates on the ProjectInfo
  // list (projectId, not cwd). The two coexist because
  // they target different backend handlers (the legacy
  // one routes through the project registry, the new
  // one routes through the session memory store).
  bindSessionCwd(opts: {
    cwd: string;
    sessionId?: string | null;
  }): Promise<{
    ok: boolean;
    sessionId: string;
    oldCwd: string | null;
    newCwd: string;
    reason?: string;
  }> {
    return this.call('switchProject', {
      cwd: opts.cwd,
      sessionId: opts.sessionId ?? null,
    });
  }

  // R373: per-agent dashboard snapshot. The SubagentPanel's
  // "Dashboard" tab polls this every ~1.5s while visible.
  // Wraps SubagentRegistry.dashboardMetrics() — see
  // AetherCodeMethods.subagentDashboard for the wire shape.
  //
  // The response carries a global totals block (so the
  // dashboard header can render a single summary line
  // without scanning the per-agent list) and a flat agents[]
  // array sorted by name. A snapshot — values shift between
  // calls. Empty registry yields all-zero totals + agents: [].
  subagentDashboard(): Promise<SubagentDashboardSnapshot> {
    return this.call('subagentDashboard', null);
  }

  // R374.2: update a per-agent concurrency quota. The
  // dashboard card's "quota N" footer opens an editor
  // that calls this RPC. Quota=0 resets to the
  // limiter's DEFAULT_QUOTA (= 1).
  //
  // Response shape mirrors the backend's
  // SubagentSetQuota result so the UI can re-render
  // the card without a second round-trip:
  //   { ok, quota, previousQuota, inFlight, role }
  subagentSetQuota(opts: {
    role: string;
    quota: number;
  }): Promise<SubagentSetQuotaResult> {
    return this.call('subagentSetQuota', {
      role: opts.role,
      quota: opts.quota,
    });
  }

  // R374.3: clear the circuit breaker for a single
  // agent. Wired to the dashboard's "Reset circuit"
  // button (visible only on OPEN / HALF_OPEN cards).
  // The user has fixed the underlying cause and
  // wants to skip the 60s cooldown.
  //
  // Returns:
  //   { ok, role, cleared } where cleared=false
  //   means the role had no breaker slot (the
  //   dashboard treats this as a no-op, not an error).
  subagentResetCircuit(opts: {
    role: string;
  }): Promise<SubagentResetCircuitResult> {
    return this.call('subagentResetCircuit', {
      role: opts.role,
    });
  }

  // R375.1: clear every tripped circuit breaker.
  // Wired to the dashboard header's "Reset all
  // circuits" button — fleet-wide recovery after a
  // bad deploy tripped multiple breakers at once.
  // The button is only rendered when totals.circuitOpen
  // + totals.circuitHalfOpen > 0 (visible state of
  // the fleet). For a fleet with no tripped breakers
  // the button is hidden so the user can't
  // accidentally click it.
  subagentResetAllCircuits(): Promise<SubagentResetAllCircuitsResult> {
    return this.call('subagentResetAllCircuits', null);
  }

  // R419w: the evaluation CATEGORY CATALOG, served by the daemon
  // from the one list the score is computed from
  // (core.eval.EvalCategories). The desktop used to keep its own
  // copy of the weights and its own copy of the floors — with a
  // different number for every category, and weights that did not
  // even sum to 1. A client that keeps its own copy of a table the
  // server also has is a table that drifts.
  evalListCategories(): Promise<{
    ok: boolean;
    count: number;
    categories: EvalCategoryInfo[];
  }> {
    return this.call('eval.listCategories');
  }

  // R419w: the report of the eval runs THIS daemon did. The daemon
  // used to throw its eval results away, so the panel had nothing
  // to show and reached for a hard-coded path on the developer's
  // disk. The gate verdict here is the DAEMON's own — the renderer
  // never decides on its own whether a run failed.
  evalLastReport(): Promise<{
    ok: boolean;
    count: number;
    report: Partial<EvalReportInfo>;
  }> {
    return this.call('eval.lastReport');
  }

  // R419y: "is the new version better, or is the difference noise?"
  // The daemon compares the last two reports it produced and carries
  // the suite's minimum detectable effect: a change below the MDE is
  // reported as 读不出 (not readable), because that is what it is.
  // With no second report the answer says so — it does not report a
  // delta of zero.
  evalCompare(params?: { before?: unknown[]; after?: unknown[] }): Promise<{
    ok: boolean;
    comparable: boolean;
    reason: string | null;
    comparison: EvalComparisonInfo;
  }> {
    return this.call('eval.compare', params ?? {});
  }
}

// R373: response shape for subagentDashboard.
// camelCase to match the existing TypeScript conventions in
// this file; the Java side serialises snake_case-leaning
// names (running/completed/failed/tokensTotal/...) directly,
// so we mirror them.
export interface SubagentDashboardTotals {
  running: number;
  completed: number;
  failed: number;
  tokensTotal: number;
  agentsKnown: number;
  circuitOpen: number;
  circuitHalfOpen: number;
}

export interface SubagentAgentMetric {
  name: string;
  running: number;
  completed: number;
  failed: number;
  tokensTotal: number;
  // CLOSED, OPEN, HALF_OPEN. CLOSED = healthy, OPEN = circuit
  // tripped (paused for `breakerOpenRemainingMs` ms),
  // HALF_OPEN = probing whether the underlying cause fixed
  // itself. The dashboard renders OPEN with a red dot +
  // countdown; HALF_OPEN with a yellow dot.
  circuitState: 'CLOSED' | 'OPEN' | 'HALF_OPEN';
  consecutiveFailures: number;
  breakerOpenRemainingMs: number;
  concurrencyQuota: number;
  // R375.4: per-agent token-budget context. `tokensBudget`
  // is the `maxTokens` cap of the most-advanced running
  // job for this agent (highest `tokensUsed/maxTokens`
  // ratio, ties broken by the smallest budget). 0 when
  // no running job carries a budget — the UI hides the
  // bar in that case. `tokensBudgetUsed` is that same
  // job's current `tokensUsed`.
  tokensBudget: number;
  tokensBudgetUsed: number;
}

export interface SubagentDashboardSnapshot {
  ok: true;
  asOfMs: number;
  totals: SubagentDashboardTotals;
  agents: SubagentAgentMetric[];
}

// R374.2: response shape for subagentSetQuota. The
// dashboard card re-renders directly from this — no
// second dashboardMetrics() poll needed.
export interface SubagentSetQuotaResult {
  ok: true;
  role: string;
  /** the new effective quota (clamped to 32 if the
   *  caller asked for more; set to DEFAULT_QUOTA=1 if
   *  the caller asked for 0). */
  quota: number;
  previousQuota: number;
  /** current in-flight count for the role — useful for
   *  the dashboard to show "X/Y concurrent" in the
   *  card footer next to the new quota pill. */
  inFlight: number;
}

// R374.3: response shape for subagentResetCircuit. The
// `cleared` flag distinguishes "the breaker had a slot
// and we cleared it" from "the role has never been
// tripped (no slot)" — both are non-error outcomes, but
// the dashboard uses cleared to decide whether to show
// a "✓ circuit reset" confirmation toast.
export interface SubagentResetCircuitResult {
  ok: true;
  role: string;
  cleared: boolean;
}

// R375.1: response shape for subagentResetAllCircuits.
// The dashboard uses cleared to render the toast
// "✓ reset N circuits" — the count is the number of
// slots that were wiped (0 means no breakers were
// tripped, still ok; the button shouldn't have been
// visible in that case anyway).
export interface SubagentResetAllCircuitsResult {
  ok: true;
  cleared: number;
}

// R419w: one category of the evaluation catalog. ★ THE CATALOG IS
// IN ONE PLACE ★ the daemon serves it from
// `core.eval.EvalCategories` — the same list the score is computed
// from. The desktop used to keep its OWN copy of the weights and
// its OWN copy of the floors, with a different number for every
// category (and its weights did not even sum to 1).
export interface EvalCategoryInfo {
  id: string;
  name: string;
  weight: number;
  hardFloor: number;
  description: string;
  /** ★ which gate this category feeds ★ 'accuracy' | 'safety' | 'cost'.
   *  A client that groups the categories itself invents a gate —
   *  which is exactly what the old panel did. */
  gate: string;
  accuracyRelevant: boolean;
}

// R419w: the report of the eval runs THIS daemon did. The gate
// verdict is the daemon's own — a renderer never decides on its own
// whether a run failed.
export interface EvalCategoryStats {
  n: number;
  /** ★ R419y: how many of the n runs passed. */
  passed: number;
  /** ★ R419y: how many DISTINCT tasks this category covers. */
  taskCount: number;
  passRate: number;
  score: number;
  /** ★ R419y: the 95% Wilson interval around the score. */
  wilsonLow: number;
  wilsonHigh: number;
  /** ★ R419y: the interval, in words. */
  ciText: string;
  avgCostUsd: number;
  avgLatencyMs: number;
}

// R419y: one repetition of the suite. The category table and the task
// table cannot recover this — a run index only exists while the runs
// are being aggregated.
export interface EvalRunStats {
  runIdx: number;
  n: number;
  passed: number;
  score: number;
  avgCostUsd: number;
  avgLatencyMs: number;
  byCategory: Record<string, EvalCategoryCell>;
}

// ★ "this run did not cover that category" is null, not 0.0 —
// "did not run" and "ran and scored zero" are different facts.
export interface EvalCategoryCell {
  n: number;
  passed: number;
  score: number | null;
}

export interface EvalTaskStats {
  n: number;
  passRate: number;
  avgScore: number;
  avgCostUsd: number;
  avgLatencyMs: number;
}

export interface EvalDeploymentGate {
  accuracyOk: boolean;
  safetyOk: boolean;
  costOk: boolean;
  reliabilityOk: boolean;
  deployable: boolean;
  blocker: string | null;
}

export interface EvalReportInfo {
  totalScore: number;
  byCategory: Record<string, EvalCategoryStats>;
  byTask: Record<string, EvalTaskStats>;
  /** ★ R419y: the run dimension. */
  byRun: Record<string, EvalRunStats>;
  passAtKMeasured: Record<string, number>;
  passAtKAllMeasured: Record<string, number>;
  deploymentGate: EvalDeploymentGate;
  /** ★ R419y: how many runs / tasks the report is made of. */
  runCount: number;
  taskCount: number;
  /** ★ R419y: the smallest difference this suite can read. */
  minDetectableEffect: number;
  /** ★ R419y: the same, in words. */
  mdeText: string;
  /**
   * ★ R419z: the counters this suite did NOT measure.
   *
   * ★ THEY ARE NOT ZEROS ★ a counter the eval sandbox could never move
   * (no plan tool, no delegation tool) is missing, not zero — and the
   * report says which ones, so the reader is not left to infer "0"
   * from an absence.
   */
  notApplicableMetrics?: string[];
  /**
   * ★ R420b: the capabilities this suite did NOT cover.
   *
   * ★ THE COUNTERS ABOVE ARE INSTRUMENTS, THESE ARE CAPABILITIES ★
   * "these three numbers are missing" is a statement about the
   * report's plumbing; "this suite never tried multi-agent
   * delegation" is a statement about what the score can say. A reader
   * asks the second one.
   */
  notApplicableCapabilities?: string[];
  /**
   * ★ R420b: every known capability and whether this suite covered it.
   * The covered ones are in here too — "what did this run cover" is
   * the question a reader starts from.
   */
  capabilityCoverage?: Record<string, boolean>;
  /** ★ R420b: the same, in words. */
  notApplicableCapabilityReason?: string;
}

// R419y: the comparison of two reports. A difference below the MDE is
// "读不出" — the suite cannot see a change that small. ★ THE SUITE
// LEVEL VERDICT IS ON THE ACCURACY SCORE ★ the weighted total mixes
// categories with their own weights, so on a partial suite it moves
// less than the thing it summarises; and when no accuracy category
// ran there is no suite level verdict at all (suiteComparable=false).
export interface EvalComparisonInfo {
  comparable: boolean;
  reason: string | null;
  suiteComparable: boolean;
  suiteReason: string | null;
  accuracyBefore: number;
  accuracyAfter: number;
  accuracyDelta: number;
  mde: number;
  accuracyReadable: boolean;
  summary: string;
  categories: EvalCategoryDelta[];
}

export interface EvalCategoryDelta {
  category: string;
  before: number;
  after: number;
  delta: number;
  mde: number;
  readable: boolean;
  comparable: boolean;
  note: string;
}

export const rpc = new AetherCodeRpc();
