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

// Phase 3: shared types for the desktop's JSON-RPC surface.
//
// ★ WHAT THIS FILE IS ★
// The wire shapes the desktop's RPC layer actually exchanges with the
// daemon, plus the list of method names this client calls.
//
// ★ THE SHAPES MIRROR THE DAEMON, NOT THE RENDERER'S WISHES ★
// A field the daemon never sends renders as `undefined` in production —
// and the mock used to fill it in, so the desktop's own tests were green
// on a shape no daemon produces. Every DTO below is the daemon's actual
// wire shape (`org.aethercode.protocol.methods.AetherCodeMethods`); a
// field with no server-side source is ABSENT, not defaulted.
//
// Field names use camelCase to match Jackson's
// `PropertyNamingStrategies.LOWER_CAMEL_CASE` on the wire.

export interface RpcRequest<P = unknown> {
  jsonrpc: '2.0';
  id: number;
  method: string;
  params?: P;
}

export interface RpcResponse<R = unknown> {
  jsonrpc: '2.0';
  id: number;
  result?: R;
  error?: { code: number; message: string; data?: unknown };
}

/** Discriminated error envelope (JSON-RPC 2.0 §5.1). The client
 *  throws {@link RpcError} on any non-empty `error` field; callers
 *  can `try { ... } catch (e) { if (e instanceof RpcError) ... }`. */
export class RpcError extends Error {
  readonly code: number;
  readonly data: unknown;
  readonly method: string;
  constructor(method: string, code: number, message: string, data?: unknown) {
    super(message);
    this.name = 'RpcError';
    this.code = code;
    this.data = data;
    this.method = method;
  }
}

/** Pre-built success / error envelopes. The mock and the test
 *  fixtures both use these to keep the wire shape identical to
 *  what the real supervisor emits. */
export function ok<R>(id: number, result: R): RpcResponse<R> {
  return { jsonrpc: '2.0', id, result };
}
export function err(id: number, code: number, message: string, data?: unknown): RpcResponse<never> {
  return { jsonrpc: '2.0', id, error: { code, message, data } };
}

// --- Domain DTOs ---------------------------------------------------------

/** The daemon's `stream_event` payload carries ONE engine event, and
 *  the event's `type` is the discriminator. These are the types the
 *  daemon's `eventToMap` actually emits — a kind outside this list is
 *  a kind the daemon never sends. */
export type RpcEventKind =
  | 'run_start'
  | 'text_delta'
  | 'tool_use_start'
  | 'tool_result'
  | 'tool_output_delta'
  | 'run_end'
  | 'side_note'
  | 'sub_task_start'
  | 'sub_task_end';

/** One engine event, as the daemon's `stream_event` notification
 *  carries it: the `type` becomes the {@link RpcEventKind}, and the
 *  rest of the frame becomes {@link RpcEvent.params}. */
export interface RpcEvent {
  kind: RpcEventKind;
  /** The session the event belongs to. The daemon omits it when no
   *  session is bound, so an empty string means "all sessions". */
  sessionId: string;
  ts: number;
  params: Record<string, unknown>;
}

/** One row of the daemon's `listSessions` result.
 *
 *  ★ THE FIELDS ARE THE DAEMON'S ★ `AetherCodeMethods.listSessions`
 *  puts exactly these on each row. There is NO `model`, NO `state`,
 *  NO `startedAt` / `lastActiveAt`, NO `tokensIn` / `tokensOut` and
 *  NO `parentId` — the daemon has no source for any of them, so a
 *  renderer that draws them draws blanks. */
export interface SessionListItem {
  id: string;
  /** The persisted title (user rename → first prompt → preview). */
  title: string;
  /** Unix-ms timestamp of the session's last write. */
  lastUsedAt: number;
  /** Transcript size in bytes. */
  sizeBytes: number;
  /** Unix-ms timestamp of the soft-delete; 0 for an active row. */
  trashedAt: number;
  /** The REAL message count, from the daemon's session index. */
  messageCount: number;
  /** The folder the session is bound to. Absent when unlinked. */
  cwd?: string;
  /** The repository's current branch. Absent when not a repo. */
  gitBranch?: string;
  /** First user message, capped at 200 chars. Populated when the
   *  caller passes `withPreview: true`. */
  preview?: string;
  /** Most recent agent activity, one line. Populated alongside the
   *  preview. */
  lastAgentEvent?: string;
}

/** The daemon's `listSessions` result. `current` is the daemon's
 *  active session id (null when none is bound). */
export interface SessionListResult {
  sessions: SessionListItem[];
  current: string | null;
  total?: number;
  returned?: number;
}

/** ★ THE DAEMON HAS NO `session/show` ★ there is no single-session
 *  read RPC, so "the session's detail" IS one row of `listSessions`.
 *  The drawer and the session page render these fields and nothing
 *  else — a field with no server-side source is not rendered at all,
 *  because a placeholder would read as a fact. */
export type SessionDetail = SessionListItem;

/** The daemon's `session/tokens` result: a per-session cost
 *  snapshot. The daemon reports INPUT / OUTPUT (not "tokensIn"), and
 *  it breaks the total down per model. */
export interface SessionTokens {
  ok: boolean;
  sessionId: string;
  input: number;
  output: number;
  total: number;
  costUsd: number;
  byModel?: Record<string, {
    inputTokens: number;
    outputTokens: number;
    totalTokens: number;
    costUsd: number;
  }>;
}

/** The daemon's `setModel` result.
 *
 *  ★ TWO SHAPES, AND THE SUCCESS ONE HAS NO `ok` ★ the daemon
 *  answers `{ sessionId, model }` on success; only the "no such
 *  sessionId" branch answers `{ ok: false, error }`. The old shape
 *  claimed `ok: true` on every answer — a field the daemon never
 *  sends on the happy path. */
export interface SetModelResult {
  sessionId?: string;
  model?: string;
  ok?: boolean;
  error?: string;
}

export interface Grant {
  id: string;
  scope: 'session' | 'project' | 'user';
  /** The scope's own identifier (the session id, the project path…). */
  scopeId?: string;
  category: string;
  decision: 'allow' | 'deny';
  /** Why the grant exists. The daemon sends `reason` — there is no
   *  `pattern` field on the wire. */
  reason?: string;
  createdAt: number;
  expiresAt?: number;
}

/** One rule of a permission preset: the tool it decides about, and
 *  how. The decision vocabulary is the daemon's (`allow` / `deny`). */
export interface PermissionPresetRule {
  tool: string;
  decision: 'allow' | 'deny';
}

/** One preset, as the daemon publishes it over `grants/list`.
 *
 *  ★ THE CATALOGUE IS THE DAEMON'S ★ the desktop used to keep its own
 *  hand-written list of presets (id / label / description) — a second
 *  copy that could only ever agree with the daemon by luck: a preset
 *  the daemon adds never showed up, and one it dropped stayed on
 *  screen. ⇒ the id is an opaque `string` here, because the client
 *  has no catalogue left to check it against — the daemon is the one
 *  that validates a preset name (`grants/setPreset` answers
 *  `unknown preset: …` for a name it does not know). */
export interface PermissionPreset {
  id: string;
  summary: string;
  rules: PermissionPresetRule[];
}

/** The daemon's `grants/list` envelope: the grant rows, the preset
 *  the daemon currently has on record, and the catalogue. */
export interface GrantsListResult {
  grants: Grant[];
  /** The preset id the daemon records as the current one; null when
   *  it has none on record. */
  activePreset: string | null;
  presets: PermissionPreset[];
}

/** The daemon's `grants/setPreset` answer: which preset it applied
 *  and how many of that preset's rules took effect. */
export interface SetPresetResult {
  ok: boolean;
  preset: string;
  applied: number;
}

/** ★ R492: one row of the PERMISSION trail, as the daemon publishes it
 *  over `permission/audit`.
 *
 *  ★ THE SCOPE AND THE RISK ARE THE POINT ★ "allowed" and "allowed
 *  from now on in this project" are two different decisions -- only the
 *  second one changes what happens next time -- so the trail says
 *  which one it was.  A null scope means the decision remembered
 *  nothing (a one-off answer, an auto-approval, a rule the policy
 *  applied by itself). */
export interface PermissionAuditEntry {
  /** The ISO-8601 instant the decision was made. */
  ts: string;
  tool: string;
  /** Who produced it: a human, or the runtime on its own. */
  actor: 'user' | 'system';
  decision: 'allow' | 'deny' | 'ask';
  reason?: string | null;
  /** The scope the answer remembered at; null when it remembered
   *  nothing. */
  scope?: 'session' | 'project' | 'user' | null;
  /** The level the call was classified as; null when nothing
   *  classified it. */
  risk?: 'low' | 'medium' | 'high' | 'critical' | null;
  /** The call's input -- it carries the commands and paths, so it is
   *  as sensitive as the transcript. */
  input?: Record<string, unknown>;
}

/** The daemon's `permission/audit` answer: the rows that matched the
 *  query, and where the trail lives. */
export interface PermissionAuditResult {
  ok: boolean;
  count: number;
  entries: PermissionAuditEntry[];
  /** The trail's file. */
  path: string;
  /** Set when the daemon has no trail enabled -- an empty list would
   *  read as "nothing happened". */
  note?: string;
}

/** One model row, as the daemon's `model/list` (a.k.a.
 *  `listAvailableModels`) sends it: the pricing is PER 1K TOKENS,
 *  and there is no `tier` and no capability flags — the daemon does
 *  not know them. */
export interface ModelInfo {
  id: string;
  name: string;
  provider: string;
  /** The env var the provider's key is read from. */
  apiKeyEnv: string;
  /** Whether the host has that env var set. The renderer filters
   *  the un-configured providers out. */
  hasApiKey: boolean;
  inputPer1k: number;
  outputPer1k: number;
  /** The context window in tokens. */
  context: number;
  maxOutput: number;
  default: boolean;
  /** The compact config the model ships with. */
  compact?: { contextWindow: number; compactAt: number; preserveTail: number; strategy: string };
}

/** The daemon's `model/list` answer: the model rows plus the
 *  provider rows and the currently active picks. */
export interface ModelCatalog {
  ok: boolean;
  models: ModelInfo[];
  providers: Array<{
    name: string;
    apiKeyEnv: string;
    hasApiKey: boolean;
    defaultModel: string | null;
  }>;
  currentProvider: string | null;
  currentModel: string | null;
  currentVariant?: string | null;
  activeVariant?: Record<string, unknown> | null;
}

/** One workflow, as the daemon's `listWorkflows` describes it. The
 *  daemon parses the YAML and sends the declared inputs as NAMES;
 *  there is no `builtin` / `scope` field on the wire. */
export interface WorkflowSummary {
  name: string;
  description: string;
  /** The declared input names, in declaration order. */
  inputs: string[];
  /** The declared steps, id + type. */
  steps: Array<{ id: string; type: string; continueOnError?: boolean }>;
  stepCount: number;
}

/** Payload of a `todo_update` event. The daemon emits one
 * such event per assistant turn, carrying the full
 * current TODO list. The renderer's AgentTasksPanel
 * replaces its snapshot on every event. R230: replaced
 * the R200+ TodoBoard reference. */
export interface TodoUpdate {
  todos: Array<{
    id: string;
    title: string;
    status: 'pending' | 'in_progress' | 'completed' | 'cancelled';
    owner?: string;
    startedAt?: number;
    completedAt?: number;
    category?: string;
  }>;
}

/**
 * ★ R477: THE CONSENT MATRIX, AS THE DAEMON PUBLISHED IT ★
 *
 * <p>This IS the daemon's wire shape. The daemon's `permission_request`
 * payload carries an `options` field — the ANSWERS the user may pick —
 * and this type is exactly that field's shape:
 *
 * <pre>
 *   { index: 1, kind: "once", label: "Allow (this once)", hotkey: "a",
 *     scope: "session", decision: "allow", wildcardSubCategory: null }
 * </pre>
 *
 * ⇒ The daemon OWNS the list of answers. A renderer may choose the WORDS
 * it shows for an answer (this desktop speaks Chinese), but it may not
 * keep its own list of answers — that is the shape R477 removed: the
 * desktop used to hard-code eight English labels plus a hand-written
 * wildcard pair, and the TUI kept a key map of its own, so the two sides
 * had already drifted from the matrix they were both imitating.
 *
 * ⇒ The answer goes back by INDEX (`optionIndex`), not by a name the
 * client invented: the daemon looks the option up in its own list, so a
 * client cannot ask for an answer that was never offered.
 */
export interface ConsentOption {
  index: number;
  kind: 'once' | 'standard' | 'wildcard';
  label: string;
  hotkey: string;
  scope: 'session' | 'project' | 'user';
  decision: 'allow' | 'deny';
  /** The category the wildcard pair covers; null for the standard answers. */
  wildcardSubCategory?: string | null;
}

/** ★ THE DESKTOP'S OWN METHOD LIST ★
 *
 *  This is NOT the daemon's full surface — it is every method name
 *  THIS CLIENT calls. The two lists are reconciled, in both
 *  directions, by the gate `scripts/check-desktop-rpc-surface.py`:
 *  every name here must be called from the desktop's production
 *  code, and every production call site must appear here. The gate
 *  also checks each name against the daemon's real service面, so a
 *  name the daemon does not answer can neither be called nor
 *  listed.
 *
 *  ★ A TEST THAT CALLS A NAME OUTSIDE THIS LIST MUST CAST IT ★ and
 *  write the reason next to the cast (see the `ping` case in
 *  `rpc/__tests__/MockRpcServer.test.ts`): this list is the
 *  PRODUCTION list, not the daemon's, so a test that drives the
 *  client directly says so out loud instead of quietly widening it.
 *
 *  ★ R439: `runWorkflow` LEFT this list. It used to be here because the
 *    (never-rendered) `components/workflows/WorkflowPicker.tsx` called it
 *    through the `client.call` layer; that component was deleted as a
 *    duplicate of the shipped picker in `components/MessageInput.tsx`.
 *    ⇒ the capability is still alive -- the STORE calls it through
 *    `lib/methods.ts` (`this.call`), which is a different layer and is
 *    reconciled by the gate's section ⑧.
 *    ★ this list is the `client.call` layer's production call points;
 *    a name with no call site here is a promise nobody keeps. */
export type RpcMethod =
  | 'listSessions'
  | 'session/tokens'
  | 'session/restore'
  | 'session/trash'
  | 'grants/list'
  | 'grants/revoke'
  | 'grants/clear'
  | 'grants/setPreset'
  | 'permission/audit'
  | 'model/list'
  | 'setModel'
  | 'deleteSession'
  | 'listWorkflows'
  | 'cancel'
  | 'setContinuationStopped'
  | 'checkpoints/list'
  | 'checkpoints/restore'
  | 'checkpoints/summarize'
  | 'compact/getSnapshot';
