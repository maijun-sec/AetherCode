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

// Phase 3: in-process mock of the daemon's JSON-RPC surface.
//
// ★ WHAT THIS MOCK IS FOR ★ it is the desktop's test double for the
// DAEMON — not for a supervisor that never existed. Every method it
// implements is a method the daemon really serves, and every answer
// it hands back is the shape the daemon really sends.
//
// That rule is the whole point. The previous mock implemented 21
// methods the daemon does NOT answer (`session/show`, `task/spawn`,
// `workflow/run`, …), so the desktop's own e2e suite was green against
// a product that could not exist. The gate
// `scripts/check-desktop-rpc-surface.py` keeps that from coming back:
// a mock method the daemon does not serve is a gate failure.
//
// The mock's API is shaped by the TS-D1 test suite (see
// `__tests__/MockRpcServer.test.ts`): `handle` registers a method,
// `remove` unregisters, `reset` clears, `pushEvent` enqueues an
// event, `subscribe` / `streamEvents` expose the notification path,
// and `installInto` swaps the client's transport for the in-process
// equivalents.

import {
  err as buildErr,
  ok as buildOk,
  RpcError,
  type Grant,
  type ModelCatalog,
  type ModelInfo,
  type PermissionAuditEntry,
  type PermissionPreset,
  type RpcEvent,
  type RpcEventKind,
  type RpcRequest,
  type SessionListItem,
  type WorkflowSummary,
} from './types';
import type { FetchImpl, JsonRpcClient, ListenImpl, WsNotification } from './client';
import type { TaskInfo } from '../lib/methods';

interface SessionEntry {
  id: string;
  /** Per-session log of events. The notification path replays it
   *  to new subscribers. */
  log: RpcEvent[];
  /** Active subscriptions — they each hold a queued-until-next-tick
   *  promise that the mock resolves after every push. */
  subs: Set<{
    listener: (ev: RpcEvent) => void;
    buffer: RpcEvent[];
    closed: boolean;
  }>;
}

interface MockContext {
  session: SessionEntry | null;
}

type Handler = (params: unknown, ctx: MockContext) => unknown | Promise<unknown>;

/** R282: subset of {@link ProviderInfo} the test mock
 *  accepts. We don't reuse the full type so the test
 *  fixtures stay small and so the contract (the
 *  `hasApiKey` flag in particular) is enforced at the
 *  mock's boundary. */
export interface MockProviderInfo {
  name: string;
  type: string;
  baseUrl: string;
  apiKeyEnv: string;
  defaultModel: string | null;
  hasApiKey: boolean;
  models: {
    id: string;
    inputPer1k: number;
    outputPer1k: number;
    context: number;
    default: boolean;
  }[];
}

/** The mock's per-session token counters. The daemon reads these
 *  from its cost tracker, so the seed has to supply them — a
 *  `session/tokens` answer with no numbers would be a shape no
 *  daemon produces. */
export interface MockTokenUsage {
  input: number;
  output: number;
  costUsd?: number;
}

export interface MockSeed {
  /** Convenience: the first session to create. Subsequent
   *  `newSession` calls append. */
  sessionId?: string;
  /** The sessions, in the daemon's `listSessions` row shape. */
  sessions?: SessionListItem[];
  grants?: Grant[];
  /** ★ R492: the PERMISSION trail's rows, as the daemon publishes them
   *  over `permission/audit`. OLDEST first -- the order the daemon's
   *  trail holds; the answer comes back newest first. */
  auditEntries?: PermissionAuditEntry[];
  /** The preset catalogue the daemon publishes over `grants/list`.
   *  Defaults to {@link DEFAULT_PRESETS} — the daemon's own
   *  catalogue, mirrored here so the renderer is tested against the
   *  shape a real daemon sends. */
  presets?: PermissionPreset[];
  /** The preset the daemon currently has on record (its
   *  `activePreset`). null = the daemon has none on record. */
  activePreset?: string | null;
  /** The model rows the catalog carries. */
  models?: ModelInfo[];
  /** R282: provider catalog returned by listProviders +
   *  listAvailableModels. Each entry carries a
   *  {@code hasApiKey} flag the mock uses verbatim
   *  (rather than reading the host's env vars). */
  providers?: MockProviderInfo[];
  workflows?: WorkflowSummary[];
  /** The daemon's task registry rows. */
  tasks?: TaskInfo[];
  /** Per-session token counters, keyed by session id. */
  tokens?: Record<string, MockTokenUsage>;
  lastUsedModelId?: string;
  events?: RpcEvent[];
  /** R284: per-session pre-compaction snapshots for the
   * MessageList's "View original" affordance. Tests
   * populate this when a session's transcript contains
   * a compaction-summary message so
   * {@code compact/getSnapshot} returns a fixture
   * without needing a real daemon SnapshotStore. The
   * key is sessionId; the value is the list of
   * snapshots in {@code compactionIndex} order (0, 1,
   * 2, ...). */
  snapshots?: Record<string, MockSnapshot[]>;
  /** R402: per-session CHECKPOINT points for the rewind
   *  menu. The key is sessionId; the value is the list of
   *  points in the daemon's own order (oldest first). The
   *  menu reverses them for display — the ORDER is the
   *  renderer's business, the points are the daemon's. */
  checkpoints?: Record<string, MockCheckpointPoint[]>;
  /** R402: how many points the daemon has evicted. The menu
   *  shows it, because a menu that silently starts at "point
   *  40" looks like the daemon lost the history. */
  checkpointsEvicted?: number;
  /** R406: what the checkpoint's FILE LIST covers. The daemon owns
   * this fact (it derives it from the same map the list is derived
   * from), so the mock mirrors the daemon's shape.
   *
   *  ★ WHY THE SEED CAN SAY "null" ★ a daemon OLDER than R406 does
   *  not send the field at all, and the menu must survive that. Set
   *  this key to `null` to simulate such a daemon; leave it out and
   *  the mock sends the current daemon's coverage. */
  checkpointsFilesCoverage?: MockCheckpointFilesCoverage | null;
}

/** R406: the coverage of a checkpoint's file list — the shape the
 * daemon puts on the wire (`filesCoverage`). */
export interface MockCheckpointFilesCoverage {
  /** the write tools whose files ARE listed (and restored). */
  coveredTools: string[];
  /** whether the shell's writes are covered too. False today. */
  shellCovered: boolean;
  // ★ R506: NO `note` ★ the daemon used to publish an English sentence
  // with the coverage, and the mock kept a COPY of it — a copy of a
  // sentence nobody read. The facts are the two fields above.
}

/** R402: a checkpoint point, the shape `checkpoints/list`
 * returns. The `kind` ('turn' | 'cancel') and the per-file
 * `preview` are the DAEMON's verdict — the mock hands them
 * over verbatim so a test cannot pass by re-deriving them
 * in the renderer. */
export interface MockCheckpointPoint {
  id: string;
  userMessageIndex: number;
  transcriptIndex: number;
  summary: string;
  kind?: string;
  files?: Array<{ path: string; name: string; restorable: boolean; created: boolean }>;
  preview?: Array<{
    name: string; linesNow: number; linesDelta: number;
    created: boolean; known: boolean;
    // ★ R506: the daemon sends the reason as a CODE, beside its
    // parameter — not as a sentence.
    noteStatus?: string | null; noteDetail?: string | null;
  }>;
  changedFiles?: number;
  changedLines?: number;
  previewComplete?: boolean;
}

/** R284: a single pre-compaction snapshot row, the
 * shape {@code compact/getSnapshot} returns. Matches
 * the daemon's wire contract (kept loose so a future
 * server-side field addition doesn't break tests). */
export interface MockSnapshot {
  compactionIndex: number;
  originalMessageCount: number;
  keptMessageCount: number;
  createdAt?: string;
  fileName?: string;
  summary?: string;
  messages?: Array<Record<string, unknown>>;
}

/** R406: the coverage the CURRENT daemon sends — the file list covers
 * the file-writing tools, and the shell is not one of them.
 *
 *  ★ WHY THE MOCK CARRIES IT ★ the mock exists so the renderer can be
 *  tested against the daemon's contract. If the mock did not send the
 *  field, every renderer test would run against a shape no daemon
 *  ever sends. */
const DEFAULT_FILES_COVERAGE: MockCheckpointFilesCoverage = {
  coveredTools: ['file_edit', 'file_write', 'notebook_edit'],
  shellCovered: false,
};

/** The preset catalogue the DAEMON publishes (the daemon's
 *  `org.aethercode.permission.preset.PermissionPresets`).
 *
 *  ★ WHY THE MOCK CARRIES IT ★ the daemon is the only place that can
 *  say what a preset actually does — the renderer used to keep its
 *  own hand-written list, which named tools the product does not
 *  have. ⇒ the mock mirrors the daemon's catalogue verbatim, so the
 *  renderer is exercised against the wire shape a real daemon sends. */
const DEFAULT_PRESETS: PermissionPreset[] = [
  {
    id: 'permissive',
    summary: 'reading and searching never ask; everything else asks',
    rules: [
      { tool: 'file_read', decision: 'allow' },
      { tool: 'glob', decision: 'allow' },
      { tool: 'grep', decision: 'allow' },
    ],
  },
  {
    id: 'cautious',
    summary: 'reading and globbing never ask; everything else asks',
    rules: [
      { tool: 'file_read', decision: 'allow' },
      { tool: 'glob', decision: 'allow' },
    ],
  },
  {
    id: 'strict',
    summary: 'the shell and the file writers are denied until you allow them',
    rules: [
      { tool: 'bash', decision: 'deny' },
      { tool: 'file_write', decision: 'deny' },
      { tool: 'file_edit', decision: 'deny' },
      { tool: 'notebook_edit', decision: 'deny' },
    ],
  },
];

/** The in-process mock. Tests construct one per `it()` block so
 *  state doesn't leak between cases. */
export class MockRpcServer {
  private sessions = new Map<string, SessionEntry>();
  private handlers = new Map<string, Handler>();
  /** The notification handlers the mock's `listenImpl` handed out.
   *  A pushed event goes to every one of them. */
  private notifyHandlers = new Set<(payload: WsNotification) => void>();
  private store: {
    sessions: SessionListItem[];
    grants: Grant[];
    /** ★ R492: the PERMISSION trail's rows. The daemon writes one row
     *  per tool call it rules on; this mirrors them so the renderer is
     *  tested against the shape a real daemon sends. */
    auditEntries: PermissionAuditEntry[];
    /** The preset catalogue the daemon publishes. */
    presets: PermissionPreset[];
    /** The preset the daemon currently has on record. */
    activePreset: string | null;
    models: ModelInfo[];
    providers: MockProviderInfo[];
    workflows: WorkflowSummary[];
    tasks: TaskInfo[];
    tokens: Record<string, MockTokenUsage>;
    lastUsedModelId?: string;
    snapshots: Record<string, MockSnapshot[]>;
    /** R402: the checkpoint points, per session. */
    checkpoints: Record<string, MockCheckpointPoint[]>;
    /** R402: how many points the daemon has evicted. */
    checkpointsEvicted?: number;
    /** R406: the file list's coverage.
     *
     *  ★ THREE STATES, THREE MEANINGS ★
     *  `undefined` = the seed did not mention it ⇒ the mock sends the
     *  CURRENT daemon's coverage;
     *  `null` = an OLDER daemon ⇒ the mock sends no coverage at all;
     *  an object = a daemon with that coverage. */
    checkpointsFilesCoverage?: MockCheckpointFilesCoverage | null;
    /** R284: the {@code MockSeed.sessionId} the mock was
     * constructed with. The compact/* RPCs resolve an
     * omitted {@code sessionId} param to this value (the
     * daemon defaults to the engine's active session).
     *  Stored separately from {@code sessions} because the
     *  engine's "active session" is a higher-level concept
     *  than the sessions list. */
    defaultSessionId?: string;
    /** The daemon's ACTIVE session. `listSessions` reports it as
     *  `current`. */
    currentSessionId?: string;
    /** The session's auto-continuation flag, as
     *  `setContinuationStopped` set it. */
    continuationStopped: Record<string, boolean>;
    /** R285: mock-side mirror of the engine's
     * currentProvider / currentModel. Set by the
     * switchProvider handler and echoed by
     * listAvailableModels so the MessageInput
     * dropdown's active row reflects the latest
     * pick on first paint. */
    currentProvider?: string;
    currentModel?: string;
    /** R285: mock-side mirror of the active
     * variant row. Set by switchVariant +
     * switchProvider(variant). Echoed by
     * listAvailableModels so the Quality pill
     * can render the right active state
     * before the user clicks anything. */
    currentVariant?: string;
    activeVariant?: Record<string, unknown> | null;
  } = {
    sessions: [], grants: [], models: [],
    providers: [], workflows: [], tasks: [],
    tokens: {},
    snapshots: {},
    presets: [],
    activePreset: null,
    auditEntries: [],
    // R402: the checkpoint points. A seeded field the
    // constructor does NOT copy is a field the mock silently
    // ignores — so the seed has to land here, cloned like the
    // rest.
    checkpoints: {},
    continuationStopped: {},
  };
  private idCounter = 1;
  private now = 1_700_000_000_000;
  private installHandle: { restore: () => void } | null = null;
  /** Per-handler call log. Tests can assert on what was sent. */
  public callLog: { method: string; params: unknown; ts: number }[] = [];

  constructor(seed: MockSeed = {}) {
    this.store = {
      // Deep-clone via JSON so a `session/restore` or
      // `session/trash` call in one test doesn't mutate
      // the test's module-level seed object and leak
      // into the next test's fixture. The clone is
      // cheap (sessions are small DTOs) and keeps the
      // mock's behaviour predictable across test cases.
      sessions: seed.sessions ? JSON.parse(JSON.stringify(seed.sessions)) : [],
      grants: seed.grants ? JSON.parse(JSON.stringify(seed.grants)) : [],
      // ★ R492: the PERMISSION trail's rows, deep-cloned like the
      // grants above.
      auditEntries: seed.auditEntries ? JSON.parse(JSON.stringify(seed.auditEntries)) : [],
      // The preset catalogue. A seed that does not mention it gets
      // the daemon's own catalogue — the mock's job is to send the
      // shape a real daemon sends, not an empty one.
      presets: seed.presets
        ? JSON.parse(JSON.stringify(seed.presets))
        : JSON.parse(JSON.stringify(DEFAULT_PRESETS)),
      activePreset: seed.activePreset ?? null,
      models: seed.models ? JSON.parse(JSON.stringify(seed.models)) : [],
      providers: seed.providers ? JSON.parse(JSON.stringify(seed.providers)) : [],
      workflows: seed.workflows ? JSON.parse(JSON.stringify(seed.workflows)) : [],
      tasks: seed.tasks ? JSON.parse(JSON.stringify(seed.tasks)) : [],
      tokens: seed.tokens ? JSON.parse(JSON.stringify(seed.tokens)) : {},
      lastUsedModelId: seed.lastUsedModelId,
      // R284: per-session pre-compaction snapshots. Same
      // JSON deep-clone so a test that mutates the
      // response (e.g. optimistic append) doesn't leak
      // into the next test's fixture.
      snapshots: seed.snapshots
        ? JSON.parse(JSON.stringify(seed.snapshots))
        : {},
      defaultSessionId: seed.sessionId,
      currentSessionId: seed.sessionId,
      // R402: same deep-clone discipline as the snapshots above.
      checkpoints: seed.checkpoints
        ? JSON.parse(JSON.stringify(seed.checkpoints))
        : {},
      checkpointsEvicted: seed.checkpointsEvicted,
      // R406: the coverage, deep-cloned like the snapshots above.
      // ★ THE THREE STATES ★ undefined = "the seed did not say" ⇒ the
      // handler sends the current daemon's coverage; null = "an older
      // daemon" ⇒ it sends none. A copy that dropped the null would
      // turn the old-daemon case into the new one.
      checkpointsFilesCoverage: seed.checkpointsFilesCoverage
        ? JSON.parse(JSON.stringify(seed.checkpointsFilesCoverage))
        : seed.checkpointsFilesCoverage,
      continuationStopped: {},
    };
    if (seed.sessionId) this.ensureSession(seed.sessionId);
    this.registerDefaults();
  }

  // --- Session management ----------------------------------------------

  newSession(id: string): SessionEntry {
    return this.ensureSession(id);
  }

  ensureSession(id: string): SessionEntry {
    let e = this.sessions.get(id);
    if (!e) {
      e = { id, log: [], subs: new Set() };
      this.sessions.set(id, e);
    }
    return e;
  }

  // --- Handler lifecycle ----------------------------------------------

  /** Register (or replace) the handler for `method`. The handler's
   *  return value becomes the JSON-RPC `result`; a thrown error
   *  is wrapped in an error envelope. */
  handle(method: string, fn: Handler): this {
    this.handlers.set(method, fn);
    return this;
  }

  remove(method: string): this {
    this.handlers.delete(method);
    return this;
  }

  reset(): this {
    this.handlers.clear();
    this.registerDefaults();
    return this;
  }

  /** Convenience for tests that want a fully-resolved session
   *  view to compare against. Returns a copy so the caller can
   *  mutate without disturbing the in-process state. */
  closeSession(id: string): boolean {
    const idx = this.store.sessions.findIndex((s) => s.id === id);
    if (idx < 0) return false;
    this.store.sessions.splice(idx, 1);
    this.sessions.delete(id);
    return true;
  }

  // --- Event queue ----------------------------------------------------

  /** Push an engine event onto the session's log and hand it to
   *  every live subscriber as a `stream_event` notification —
   *  the daemon's own frame: `{ runId, sessionId, event }`. */
  pushEvent(sessionId: string, ev: { kind: RpcEventKind; params?: Record<string, unknown>; ts?: number }): RpcEvent {
    const e = this.ensureSession(sessionId);
    const next: RpcEvent = {
      kind: ev.kind,
      sessionId,
      ts: ev.ts ?? this.now,
      params: ev.params ?? {},
    };
    e.log.push(next);
    // Drain subscribers: each sub's `buffer` is appended, and the
    // listener is invoked on the next microtask (matches the
    // real notification cadence).
    for (const sub of e.subs) {
      if (sub.closed) continue;
      sub.buffer.push(next);
      queueMicrotask(() => {
        if (sub.closed) return;
        while (sub.buffer.length > 0) {
          const ev2 = sub.buffer.shift()!;
          sub.listener(ev2);
        }
      });
    }
    // The live path: the daemon's `stream_event` frame.
    const frame = {
      runId: `run-${sessionId}`,
      sessionId,
      event: { type: next.kind, ...next.params },
    };
    for (const h of [...this.notifyHandlers]) {
      try { h({ method: 'stream_event', params: frame }); } catch { /* ignore */ }
    }
    return next;
  }

  /** Async generator over a session's event log. Yields the
   *  events already recorded, then waits for new pushes. */
  async *streamEvents(sessionId: string): AsyncGenerator<RpcEvent, void, void> {
    const e = this.ensureSession(sessionId);
    let cursor = 0;
    while (true) {
      const ready = e.log.slice(cursor);
      for (const ev of ready) {
        cursor += 1;
        yield ev;
      }
      await new Promise<void>((resolve) => {
        const sub = {
          listener: () => { resolve(); },
          buffer: [],
          closed: false,
        };
        e.subs.add(sub);
        // Also resolve after a 1ms tick so a missed push doesn't
        // hang the test forever.
        setTimeout(() => { resolve(); }, 1);
      });
    }
  }

  /** Listener-style subscription for non-generator consumers. */
  subscribe(sessionId: string, listener: (ev: RpcEvent) => void): () => void {
    const e = this.ensureSession(sessionId);
    const sub = { listener, buffer: [], closed: false };
    e.subs.add(sub);
    // Replay any backlog synchronously.
    for (const ev of e.log) {
      queueMicrotask(() => listener(ev));
    }
    return () => {
      sub.closed = true;
      e.subs.delete(sub);
    };
  }

  // --- Install into a real client -------------------------------------

  installInto(client: JsonRpcClient): void {
    if (this.installHandle) this.installHandle.restore();
    const fetchImpl: FetchImpl = async (_input, init) => {
      const body = JSON.parse(String(init?.body ?? '{}')) as RpcRequest;
      const id = body.id;
      const params = body.params;
      this.callLog.push({ method: body.method, params, ts: this.now });
      try {
        const result = await this.dispatch(body.method, params);
        return {
          ok: true,
          status: 200,
          statusText: 'OK',
          text: async () => JSON.stringify(buildOk(id, result)),
          json: async () => buildOk(id, result),
        };
      } catch (e: any) {
        const code = e instanceof RpcError ? e.code : -32603;
        const message = e?.message ?? 'Internal error';
        return {
          ok: true,
          status: 200,
          statusText: 'OK',
          text: async () => JSON.stringify(buildErr(id, code, message)),
          json: async () => buildErr(id, code, message),
        };
      }
    };
    // ★ THE NOTIFICATION PATH ★ the client subscribes through the
    // Tauri event bridge; the mock stands in for it and hands the
    // daemon's `{ method, params }` notification frames to whoever
    // is listening.
    const listenImpl: ListenImpl = async (_eventName, handler) => {
      this.notifyHandlers.add(handler);
      return () => { this.notifyHandlers.delete(handler); };
    };
    // Reach into the private fields. The mock is a test-only
    // file so the dependency is intentional.
    (client as any).fetchImpl = fetchImpl;
    (client as any).listenImpl = listenImpl;
    this.installHandle = {
      restore: () => {
        (client as any).fetchImpl = undefined;
        (client as any).listenImpl = undefined;
      },
    };
  }

  // --- Dispatch -------------------------------------------------------

  private async dispatch(method: string, params: unknown): Promise<unknown> {
    const handler = this.handlers.get(method);
    if (!handler) {
      throw new RpcError(method, -32601, `Method not found: ${method}`);
    }
    // Resolve the ctx.session from params if a sessionId is present.
    const ctx: MockContext = {
      session: this.resolveCtxSession(params),
    };
    try {
      return await handler(params ?? {}, ctx);
    } catch (e: any) {
      if (e instanceof RpcError) throw e;
      // Wrap non-RpcError throws as -32603 Internal error.
      throw new RpcError(method, -32603, e?.message ?? String(e));
    }
  }

  private resolveCtxSession(params: unknown): SessionEntry | null {
    if (!params || typeof params !== 'object') return null;
    const id = (params as Record<string, unknown>).sessionId
      ?? (params as Record<string, unknown>).id;
    if (typeof id !== 'string') return null;
    return this.sessions.get(id) ?? null;
  }

  // --- Default handlers -----------------------------------------------

  private registerDefaults(): void {
    // The default handlers reproduce the DAEMON's behaviour for the
    // methods the desktop calls. Tests that need different
    // responses can override with `handle()`.

    // ---- session surface ------------------------------------------------
    this.handle('listSessions', (params) => {
      const p = (params ?? {}) as { limit?: number; withPreview?: boolean; trashed?: boolean };
      // The daemon's `trashed` flag SELECTS the trashed rows; the
      // default call lists the active ones. There is no "both".
      const all = this.store.sessions
        .filter((s) => (p.trashed ? !!s.trashedAt : !s.trashedAt))
        .sort((a, b) => (b.lastUsedAt ?? 0) - (a.lastUsedAt ?? 0));
      const total = all.length;
      const limit = p.limit ?? 200;
      const slice = all.slice(0, limit);
      return {
        sessions: slice.map((s) => toRow(s, !!p.withPreview)),
        current: this.store.currentSessionId ?? null,
        total,
        returned: slice.length,
      };
    });
    this.handle('session/rename', (params) => {
      const p = (params ?? {}) as { id: string; title: string };
      const s = this.store.sessions.find((x) => x.id === p.id);
      if (!s) {
        return { ok: false, id: p.id, error: 'no such session: ' + p.id };
      }
      const title = (p.title ?? '').trim();
      if (!title) {
        return { ok: false, id: p.id, error: 'title must not be empty' };
      }
      s.title = title;
      return { ok: true, id: p.id, title };
    });
    this.handle('session/restore', (params) => {
      const p = (params ?? {}) as { sessionId?: string; id?: string };
      const sessionId = p.sessionId ?? p.id;
      if (!sessionId) {
        throw new RpcError('session/restore', -32602, 'missing sessionId');
      }
      const s = this.store.sessions.find((x) => x.id === sessionId);
      if (!s) {
        return { ok: false, error: 'session is not trashed or does not exist', sessionId };
      }
      s.trashedAt = 0;
      return { ok: true, sessionId };
    });
    this.handle('session/softDelete', (params) => {
      const p = (params ?? {}) as { sessionId?: string };
      const sessionId = p.sessionId ?? '';
      const s = this.store.sessions.find((x) => x.id === sessionId);
      if (!s) {
        return { ok: false, error: 'no such session: ' + sessionId, sessionId };
      }
      s.trashedAt = this.now;
      return { ok: true, sessionId, trashed: true };
    });
    this.handle('session/trash', (params) => {
      const p = (params ?? {}) as { empty?: boolean; restoreId?: string; list?: boolean };
      if (p.empty) {
        const deleted = this.store.sessions.filter((s) => !!s.trashedAt).length;
        this.store.sessions = this.store.sessions.filter((s) => !s.trashedAt);
        return { ok: true, deleted };
      }
      if (p.restoreId) {
        const s = this.store.sessions.find((x) => x.id === p.restoreId);
        if (!s) {
          return { ok: false, error: 'session is not trashed or does not exist', sessionId: p.restoreId };
        }
        s.trashedAt = 0;
        return { ok: true, sessionId: p.restoreId };
      }
      return { ok: true, count: this.store.sessions.filter((s) => !!s.trashedAt).length };
    });
    this.handle('session/tokens', (params) => {
      const p = (params ?? {}) as { sessionId?: string };
      const sessionId = p.sessionId ?? this.store.defaultSessionId ?? '';
      const usage = this.store.tokens[sessionId] ?? { input: 0, output: 0 };
      const input = usage.input ?? 0;
      const output = usage.output ?? 0;
      return {
        ok: true,
        sessionId,
        input,
        output,
        total: input + output,
        costUsd: usage.costUsd ?? 0,
        byModel: {},
      };
    });
    this.handle('createSession', (params) => {
      const p = (params ?? {}) as { cwd?: string | null; worktree?: string | null; firstPrompt?: string | null };
      const id = `sess-${this.idCounter++}`;
      const now = this.now;
      const row: SessionListItem = {
        id,
        title: p.firstPrompt ?? '',
        lastUsedAt: now,
        sizeBytes: 0,
        trashedAt: 0,
        messageCount: p.firstPrompt ? 1 : 0,
        preview: p.firstPrompt ?? undefined,
        lastAgentEvent: '',
      };
      if (p.cwd) row.cwd = p.cwd;
      this.store.sessions.push(row);
      this.ensureSession(id);
      // ★ THE DAEMON'S SHAPE ★ `AetherCodeMethods.createSession`
      // answers `{ ok, sessionId, cwd, worktree, messageCount,
      // active, isolated }` — the mock used to invent a `note`
      // field the daemon never sends.
      return {
        ok: true,
        sessionId: id,
        cwd: p.cwd ?? '',
        worktree: p.worktree ?? '',
        messageCount: row.messageCount,
        active: id,
        isolated: true,
      };
    });
    this.handle('loadSession', (params) => {
      const p = (params ?? {}) as { sessionId?: string };
      const sessionId = p.sessionId ?? '';
      const s = this.store.sessions.find((x) => x.id === sessionId);
      if (!s) throw new RpcError('loadSession', -32004, `no such session: ${sessionId}`);
      this.store.currentSessionId = sessionId;
      return { ok: true, sessionId, messageCount: s.messageCount };
    });
    this.handle('deleteSession', (params) => {
      const p = (params ?? {}) as { sessionId?: string };
      const sessionId = p.sessionId ?? '';
      const idx = this.store.sessions.findIndex((x) => x.id === sessionId);
      if (idx < 0) throw new RpcError('deleteSession', -32004, `no such session: ${sessionId}`);
      this.store.sessions.splice(idx, 1);
      this.sessions.delete(sessionId);
      return { ok: true, sessionId, removed: true };
    });

    // ---- task surface --------------------------------------------------
    this.handle('listTasks', () => ({ tasks: this.store.tasks, count: this.store.tasks.length }));

    // ---- run control ---------------------------------------------------
    this.handle('cancel', (params) => {
      const p = (params ?? {}) as { runId?: string; sessionId?: string };
      // ★ THE DAEMON'S SHAPE ★ the daemon answers `cancelled` plus
      // `runId` / `sessionId` / `continuationStopped`.
      const out: Record<string, unknown> = { cancelled: true };
      if (p.runId) out.runId = p.runId;
      const sessionId = p.sessionId ?? this.store.currentSessionId ?? this.store.defaultSessionId;
      if (sessionId) out.sessionId = sessionId;
      out.continuationStopped = this.store.continuationStopped[sessionId ?? ''] ?? false;
      return out;
    });
    this.handle('setContinuationStopped', (params) => {
      const p = (params ?? {}) as { stopped?: boolean; sessionId?: string };
      const sessionId = p.sessionId ?? this.store.defaultSessionId ?? '';
      const stopped = p.stopped === undefined ? true : !!p.stopped;
      this.store.continuationStopped[sessionId] = stopped;
      return { sessionId, stopped };
    });

    // ---- grants --------------------------------------------------------
    // ★ THE ENVELOPE ★ the daemon sends the grant rows AND the
    // preset catalogue AND the preset it currently has on record —
    // all three in one answer, so the renderer never has to keep a
    // copy of any of them.
    this.handle('grants/list', () => ({
      grants: this.store.grants,
      activePreset: this.store.activePreset,
      presets: this.store.presets,
    }));
    this.handle('grants/revoke', (params) => {
      const { id } = (params ?? {}) as { id: string };
      this.store.grants = this.store.grants.filter((g) => g.id !== id);
      return { ok: true, id };
    });
    this.handle('grants/clear', (params) => {
      const { scope } = (params ?? {}) as { scope?: string };
      const before = this.store.grants.length;
      this.store.grants = scope ? this.store.grants.filter((g) => g.scope !== scope) : [];
      return { ok: true, revoked: before - this.store.grants.length, scope: scope ?? '' };
    });
    this.handle('grants/setPreset', (params) => {
      // ★ THE DAEMON VALIDATES THE NAME ★ the mock does it against
      // the catalogue it publishes, exactly like the daemon does —
      // the client has no catalogue of its own to check against.
      const { preset } = (params ?? {}) as { preset: string };
      const found = this.store.presets.find((p) => p.id === preset);
      if (!found) {
        throw new RpcError('grants/setPreset', -32602, `unknown preset: ${preset}`);
      }
      this.store.activePreset = found.id;
      return { ok: true, preset: found.id, applied: found.rules.length };
    });

    // ---- permission/audit ----------------------------------------------
    // ★ THE PERMISSION TRAIL'S READ SIDE ★ the daemon writes a row for
    // every tool call it rules on and answers a query over them.  The
    // mock answers the same way: the seed is OLDEST first (the order
    // the daemon's trail holds), the answer is NEWEST first, and the
    // filters are the daemon's names.
    this.handle('permission/audit', (params) => {
      const q = (params ?? {}) as {
        limit?: number;
        tool?: string;
        decision?: string;
        actor?: string;
        risk?: string;
        scope?: string;
      };
      const limit = Math.min(Math.max(q.limit ?? 100, 1), 1000);
      const matches = (e: PermissionAuditEntry): boolean => {
        if (q.tool && e.tool.toLowerCase() !== q.tool.toLowerCase()) return false;
        if (q.decision && e.decision.toLowerCase() !== q.decision.toLowerCase()) return false;
        if (q.actor && e.actor.toLowerCase() !== q.actor.toLowerCase()) return false;
        if (q.risk && (e.risk ?? '').toLowerCase() !== q.risk.toLowerCase()) return false;
        if (q.scope && (e.scope ?? '').toLowerCase() !== q.scope.toLowerCase()) return false;
        return true;
      };
      const entries = this.store.auditEntries.filter(matches).slice(0, limit).reverse();
      return {
        ok: true,
        count: entries.length,
        entries,
        path: '.aethercode/permission-audit.jsonl',
      };
    });

    // ---- models --------------------------------------------------------
    // ★ `model/list` AND `listAvailableModels` ARE THE SAME DAEMON
    // METHOD ★ (the daemon routes both names to
    // `listAvailableModels`), so the mock answers them with the same
    // catalog.
    this.handle('model/list', () => this.modelCatalog());
    this.handle('listProviders', () => ({
      ok: true,
      providers: this.store.providers,
      currentProvider: null,
      currentModel: null,
    }));
    this.handle('listAvailableModels', () => this.modelCatalog());
    // R285: provider/model swap. Mirrors the daemon's
    // switchProvider RPC: persists the new (provider,
    // model) on the mock store, optionally carries
    // a variant argument, and echoes the active
    // variant row back so the renderer's Quality
    // pill highlights it. Tests rely on this to
    // exercise `/model y:y` syntax + provider
    // dropdown changes end-to-end.
    this.handle('switchProvider', (params) => {
      const { provider, model, variant } = (params ?? {}) as {
        provider?: string | null;
        model?: string | null;
        variant?: string | null;
      };
      if (provider) this.store.currentProvider = provider;
      const targetModel = model || (this.store.currentModel ?? '');
      if (targetModel) this.store.currentModel = targetModel;
      if (variant) {
        this.store.currentVariant = variant;
        this.store.activeVariant = resolveVariant(variant);
      }
      return {
        ok: true,
        provider: this.store.currentProvider,
        model: this.store.currentModel,
        variant: this.store.currentVariant ?? null,
        activeVariant: this.store.activeVariant ?? null,
      };
    });
    // R285: variant-only swap. Mirrors the daemon's
    // switchVariant RPC: keeps the current
    // provider / model, just rotates the variant.
    // Returns the active variant row (with knob
    // values like temperature / maxTokens /
    // reasoningBudget) so the Quality pill can
    // echo the new state immediately.
    this.handle('switchVariant', (params) => {
      const { variant } = (params ?? {}) as { variant?: string | null };
      const name = (variant ?? '').toString().trim().toLowerCase();
      const resolved = resolveVariant(name);
      this.store.currentVariant = resolved.name;
      this.store.activeVariant = resolved;
      return {
        ok: true,
        variant: resolved.name,
        activeVariant: resolved,
      };
    });
    this.handle('setModel', (params) => {
      const p = (params ?? {}) as { model?: string; sessionId?: string };
      const model = p.model ?? '';
      this.store.lastUsedModelId = model;
      this.store.currentModel = model;
      // ★ THE DAEMON'S SHAPE ★ the daemon answers `{ sessionId,
      // model }` on success — there is NO `ok` field on the happy
      // path (only the "no such sessionId" branch sends one).
      const sessionId = p.sessionId ?? this.store.currentSessionId ?? this.store.defaultSessionId ?? '';
      return { sessionId, model };
    });

    // ---- workflows -----------------------------------------------------
    this.handle('listWorkflows', () => ({
      workflows: this.store.workflows,
      count: this.store.workflows.length,
      dir: '.aethercode/workflows',
    }));
    this.handle('runWorkflow', (params) => {
      const p = (params ?? {}) as { name?: string; inputs?: Record<string, unknown> };
      const name = p.name ?? '';
      const w = this.store.workflows.find((x) => x.name === name);
      if (!w) throw new RpcError('runWorkflow', -32004, `workflow ${name} not found`);
      return {
        ok: true,
        runId: `run-${this.idCounter++}`,
        name,
        stepCount: w.stepCount,
        accepted: true,
      };
    });

    // R284: pre-compaction snapshot access for the
    // MessageList's "View original" affordance. Mirrors
    // the daemon's compact/listSnapshots +
    // compact/getSnapshot contract so tests don't need a
    // real SnapshotStore on disk.
    this.handle('compact/listSnapshots', (params) => {
      const p = (params ?? {}) as { sessionId?: string | null };
      const sid = p.sessionId || this.store.defaultSessionId || 'default';
      const rows = this.store.snapshots[sid] ?? [];
      return {
        ok: true,
        sessionId: sid,
        snapshots: rows.map((s) => ({
          compactionIndex: s.compactionIndex,
          originalMessageCount: s.originalMessageCount,
          keptMessageCount: s.keptMessageCount,
          createdAt: s.createdAt ?? null,
          fileName: s.fileName ?? `${sid}__${s.compactionIndex}.json`,
          summary: s.summary ?? '',
        })),
      };
    });
    this.handle('compact/getSnapshot', (params) => {
      const p = (params ?? {}) as { sessionId?: string | null; compactionIndex?: number };
      const sid = p.sessionId || this.store.defaultSessionId || 'default';
      const idx = p.compactionIndex ?? -1;
      const rows = this.store.snapshots[sid] ?? [];
      const hit = rows.find((s) => s.compactionIndex === idx);
      if (!hit) {
        return { ok: false, error: 'not-found', sessionId: sid, compactionIndex: idx };
      }
      return {
        ok: true,
        snapshot: {
          compactionIndex: hit.compactionIndex,
          originalMessageCount: hit.originalMessageCount,
          keptMessageCount: hit.keptMessageCount,
          createdAt: hit.createdAt ?? null,
          fileName: hit.fileName ?? `${sid}__${hit.compactionIndex}.json`,
          summary: hit.summary ?? '',
          messages: hit.messages ?? [],
        },
      };
    });
    // R402: the checkpoint surface — the rewind menu's data
    // source. Mirrors the daemon's contract so the menu can be
    // tested without a live daemon.
    this.handle('checkpoints/list', (params) => {
      const p = (params ?? {}) as { sessionId?: string | null };
      const sid = p.sessionId || this.store.defaultSessionId || 'default';
      const rows = this.store.checkpoints?.[sid] ?? [];
      return {
        ok: true,
        checkpoints: rows.map((c) => ({
          id: c.id,
          userMessageIndex: c.userMessageIndex,
          transcriptIndex: c.transcriptIndex,
          summary: c.summary ?? '',
          kind: c.kind ?? 'turn',
          files: c.files ?? [],
          preview: c.preview ?? [],
          changedFiles: c.changedFiles ?? 0,
          changedLines: c.changedLines ?? 0,
          previewComplete: c.previewComplete ?? true,
        })),
        evicted: this.store.checkpointsEvicted ?? 0,
        // ★ R406: THE COVERAGE MIRRORS THE DAEMON ★ the mock must send
        // the same shape the daemon does, or a test would prove the
        // renderer handles a shape no daemon ever sends.
        filesCoverage:
          this.store.checkpointsFilesCoverage === undefined
            ? DEFAULT_FILES_COVERAGE
            : this.store.checkpointsFilesCoverage,
      };
    });
    this.handle('checkpoints/restore', (params) => {
      const p = (params ?? {}) as { sessionId?: string | null; id?: string; scope?: string };
      const sid = p.sessionId || this.store.defaultSessionId || 'default';
      const rows = this.store.checkpoints?.[sid] ?? [];
      const hit = rows.find((c) => c.id === p.id);
      if (!hit) return { ok: false, reason: 'no such checkpoint: ' + p.id };
      const scope = p.scope ?? 'code';
      const touchesCode = scope === 'code' || scope === 'both';
      const touchesConversation = scope === 'conversation' || scope === 'both';
      const out: Record<string, unknown> = { ok: true, id: hit.id, scope };
      if (touchesCode) {
        const names = (hit.files ?? []).map((f) => f.name);
        out.restored = (hit.files ?? []).filter((f) => !f.created && f.restorable).map((f) => f.name);
        out.deleted = (hit.files ?? []).filter((f) => f.created).map((f) => f.name);
        out.skipped = (hit.files ?? []).filter((f) => !f.created && !f.restorable).map((f) => f.name);
        out.failed = [];
        out.changed = names.length;
        // ★ R406: THE RESTORE IS SCOPED TO WHAT IT COVERED ★ the daemon
        // sends the same coverage on the restore, because "restored:
        // [a.txt]" reads as "the tree is back" and a shell-written file
        // was never in the snapshot.
        out.filesCoverage =
          this.store.checkpointsFilesCoverage === undefined
            ? DEFAULT_FILES_COVERAGE
            : this.store.checkpointsFilesCoverage;
      }
      if (touchesConversation) {
        out.conversation = { ok: true, kept: hit.transcriptIndex, removed: 0, transcriptSize: hit.transcriptIndex };
      }
      return out;
    });
    this.handle('checkpoints/summarize', (params) => {
      const p = (params ?? {}) as { sessionId?: string | null; checkpointId?: string; mode?: string };
      const sid = p.sessionId || this.store.defaultSessionId || 'default';
      const rows = this.store.checkpoints?.[sid] ?? [];
      const hit = rows.find((c) => c.id === p.checkpointId);
      if (!hit) return { ok: false, reason: 'no such checkpoint: ' + p.checkpointId };
      return {
        ok: true,
        checkpointId: hit.id,
        target: hit.transcriptIndex,
        summarized: hit.transcriptIndex,
        kept: 0,
        transcriptSize: hit.transcriptIndex,
        mode: p.mode ?? 'from',
      };
    });
    this.handle('compact/status', () => ({
      ok: true,
      tokensIn: 0,
      contextWindow: 0,
      effectiveWindow: 0,
      totalTokens: 0,
      costUsd: 0,
    }));
    this.handle('compact/run', () => ({ ok: true }));
  }

  /** The model catalog, in the daemon's `listAvailableModels`
   *  shape. */
  private modelCatalog(): ModelCatalog {
    const models: ModelInfo[] = this.store.models.length > 0
      ? this.store.models.map((m) => ({ ...m }))
      : this.store.providers.flatMap((p) =>
          p.models.map((m) => ({
            id: m.id,
            name: m.id,
            provider: p.name,
            apiKeyEnv: p.apiKeyEnv,
            hasApiKey: p.hasApiKey,
            inputPer1k: m.inputPer1k,
            outputPer1k: m.outputPer1k,
            context: m.context,
            maxOutput: m.context,
            default: m.default,
          })),
        );
    return {
      ok: true,
      models,
      providers: this.store.providers.map((p) => ({
        name: p.name,
        apiKeyEnv: p.apiKeyEnv,
        hasApiKey: p.hasApiKey,
        defaultModel: p.defaultModel,
      })),
      currentProvider: this.store.currentProvider ?? null,
      currentModel: this.store.currentModel ?? null,
      // R285: surface the active variant row so the
      // MessageInput Quality pills can highlight the
      // active state on first paint without an extra
      // round-trip. Defaults to null when nothing
      // has been picked yet.
      currentVariant: this.store.currentVariant ?? null,
      activeVariant: this.store.activeVariant ?? null,
    };
  }
}

/** One row of the daemon's `listSessions` answer. The daemon
 *  omits `preview` when the caller did not ask for it, so the row
 *  omits it too. */
function toRow(d: SessionListItem, withPreview: boolean): SessionListItem {
  const row: SessionListItem = {
    id: d.id,
    title: d.title,
    lastUsedAt: d.lastUsedAt,
    sizeBytes: d.sizeBytes,
    trashedAt: d.trashedAt,
    messageCount: d.messageCount,
  };
  if (d.cwd !== undefined) row.cwd = d.cwd;
  if (d.gitBranch !== undefined) row.gitBranch = d.gitBranch;
  if (withPreview && d.preview !== undefined) row.preview = d.preview;
  if (d.lastAgentEvent !== undefined) row.lastAgentEvent = d.lastAgentEvent;
  return row;
}

// Re-export so the tests can `import { ok, err } from
// '../MockRpcServer'` and pull the same builders the client uses.
export function ok<R>(id: number, result: R) { return buildOk(id, result); }
export function err(id: number, code: number, message: string, data?: unknown) {
  return buildErr(id, code, message, data);
}

// R285: variant resolver. Mirrors the daemon's
// Variant.byName() — opencode-style aliases
// ("default"/"medium"/"med" → MEDIUM,
// "low"/"fast" → LOW, "high"/"deep" → HIGH,
// "xhigh" → XHIGH), falling back to a generic
// default when nothing matches. Each preset
// carries the same temperature / maxTokens /
// reasoningBudget / extendedThinking knobs
// the daemon ships. Tests use this to
// exercise switchVariant end-to-end without
// needing a real ChatClient.
const VARIANT_PRESETS: Record<string, {
  name: string;
  description: string;
  temperature: number | null;
  maxTokens: number | null;
  reasoningBudget: number | null;
  extendedThinking: boolean | null;
}> = {
  low: {
    name: 'low', description: 'Low — fastest, lowest temperature.',
    temperature: 0.3, maxTokens: 16_000,
    reasoningBudget: null, extendedThinking: false,
  },
  medium: {
    name: 'medium', description: 'Medium — balanced (default).',
    temperature: 0.7, maxTokens: 32_000,
    reasoningBudget: null, extendedThinking: false,
  },
  high: {
    name: 'high', description: 'High — sharper, larger max.',
    temperature: 1.0, maxTokens: 48_000,
    reasoningBudget: null, extendedThinking: false,
  },
  xhigh: {
    name: 'xhigh', description: 'XHIGH — sharpest, with extended thinking.',
    temperature: 1.0, maxTokens: 64_000,
    reasoningBudget: 8_192, extendedThinking: true,
  },
};
export function resolveVariant(name: string | null | undefined): {
  name: string;
  description: string;
  temperature: number | null;
  maxTokens: number | null;
  reasoningBudget: number | null;
  extendedThinking: boolean | null;
} {
  const key = (name ?? '').trim().toLowerCase();
  if (key === 'default' || key === 'med') return VARIANT_PRESETS.medium;
  if (key === 'fast') return VARIANT_PRESETS.low;
  if (key === 'deep') return VARIANT_PRESETS.high;
  return VARIANT_PRESETS[key] ?? VARIANT_PRESETS.medium;
}
