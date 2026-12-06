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

// Phase 3: JSON-RPC client.
//
// ★ THE TRANSPORT IS THE TAURI IPC BRIDGE ★ The desktop never opens a
// socket to the daemon itself. A call travels
//
//   renderer --Tauri IPC--> invoke('rpc_call') --> Rust --WebSocket--> daemon
//
// which is the same road `src/lib/methods.ts` uses. The previous
// `fetch('POST /api/rpc')` path pointed at an endpoint that does not
// exist in any configuration (no Vite proxy, no HTTP server in the
// Rust shell), so every call this layer made failed in production
// while the in-process mock made its own tests green.
//
// The live-event side is the daemon's WS NOTIFICATION surface: the
// Rust bridge re-emits every daemon notification as a Tauri event
// named `ws-notify`, carrying `{ method, params }`.
//
// `MockRpcServer.installInto(client)` swaps the transport for an
// in-process fake. The injection seam stays narrow on purpose — a
// mock that reimplements the transport can hide a transport that
// cannot reach the daemon.

import {
  ok as buildOk,
  err as buildErr,
  RpcError,
  type RpcMethod,
  type RpcRequest,
  type RpcResponse,
} from './types';

export type FetchImpl = (input: string, init?: RequestInit) => Promise<{
  ok: boolean;
  status: number;
  statusText: string;
  text(): Promise<string>;
  json(): Promise<unknown>;
}>;

/** The shape of the Tauri event payload the Rust bridge emits for
 *  every daemon notification: `{ method, params }`. */
export interface WsNotification {
  method: string;
  params: unknown;
}

/** The `listen` half of the Tauri event API, narrowed to what this
 *  client needs. Injected so the mock can drive the notification
 *  surface without a Tauri runtime. */
export type ListenImpl = (
  eventName: string,
  handler: (payload: WsNotification) => void,
) => Promise<() => void>;

/** Per-call subscription handle. The unsubscribe tears the listener
 *  down. */
export interface Subscription {
  unsubscribe(): void;
}

/** The shape the {@link MockRpcServer.installInto} overrides. */
export interface RpcClientDeps {
  /** Test seam: when present, `call()` speaks plain JSON-RPC over
   *  `fetch` instead of the Tauri IPC bridge. The wire shape is
   *  identical either way. */
  fetchImpl?: FetchImpl;
  /** Test seam: when present, `subscribe()` registers through this
   *  instead of the Tauri event bridge. */
  listenImpl?: ListenImpl;
  defaultHeaders?: Record<string, string>;
  defaultTimeoutMs?: number;
}

/** The Tauri event name the Rust bridge emits daemon notifications
 *  under. */
const WS_NOTIFY_EVENT = 'ws-notify';

/** ★ WHY THE IPC BRIDGE IS RESOLVED LAZILY ★ the Tauri modules are
 *  resolved on first use, not at import time: the desktop's tests
 *  import this module in plain Node / jsdom, where there is no Tauri
 *  runtime, and a top-level import would make the whole RPC layer
 *  unloadable there. A missing bridge produces a named error at the
 *  call site instead of an import-time crash. */
type InvokeFn = (command: string, args?: Record<string, unknown>) => Promise<unknown>;

let invokeFn: InvokeFn | null = null;
let invokeResolved = false;

async function resolveInvoke(): Promise<InvokeFn | null> {
  if (!invokeResolved) {
    invokeResolved = true;
    try {
      const mod = await import('@tauri-apps/api/core');
      invokeFn = mod.invoke as unknown as InvokeFn;
    } catch {
      invokeFn = null;
    }
  }
  return invokeFn;
}

let listenFn: ListenImpl | null = null;
let listenResolved = false;

async function resolveListen(): Promise<ListenImpl | null> {
  if (!listenResolved) {
    listenResolved = true;
    try {
      const mod = await import('@tauri-apps/api/event');
      listenFn = ((eventName: string, handler: (payload: WsNotification) => void) =>
        mod.listen<WsNotification>(eventName, (e) => handler(e.payload))) as ListenImpl;
    } catch {
      listenFn = null;
    }
  }
  return listenFn;
}

export class JsonRpcClient {
  private idCounter = 1;
  private fetchImpl: FetchImpl | undefined;
  private listenImpl: ListenImpl | undefined;
  private defaultHeaders: Record<string, string>;
  private timeoutMs: number;
  /** Teardown handles for the live subscriptions this client opened.
   *  `closeAll()` runs them all. */
  private teardowns = new Set<() => void>();

  constructor(deps: RpcClientDeps & { endpoint?: string } = {}) {
    this.fetchImpl = deps.fetchImpl;
    this.listenImpl = deps.listenImpl;
    this.defaultHeaders = deps.defaultHeaders ?? {};
    this.timeoutMs = deps.defaultTimeoutMs ?? 30_000;
  }

  /** Call one daemon method.
   *
   *  ★ TWO TRANSPORTS, ONE WIRE SHAPE ★ with a `fetchImpl` injected
   *  (the mock), the call goes out as a JSON-RPC 2.0 POST. Without
   *  one, it goes through the Tauri IPC bridge — the only road the
   *  desktop has to the daemon.
   *
   *  ★ THE METHOD NAME IS A COMPILE-TIME CONTRACT ★ `method` is
   *  typed as {@link RpcMethod} — the desktop's own method list — so
   *  a name that is not on the list does not compile. The runtime
   *  gate `scripts/check-desktop-rpc-surface.py` checks the SAME
   *  list against the daemon's real service面; the two checks are
   *  independent on purpose: the compiler knows the list, the gate
   *  knows the daemon, and neither can stand in for the other. */
  async call<T = unknown>(method: RpcMethod, params?: unknown, signal?: AbortSignal): Promise<T> {
    if (this.fetchImpl) {
      return this.callOverFetch<T>(method, params, signal);
    }
    const invoke = await resolveInvoke();
    if (!invoke) {
      throw new RpcError(
        method,
        -32000,
        'No Tauri IPC bridge available — the desktop reaches the daemon only through the `rpc_call` command',
      );
    }
    try {
      // The daemon's strict handler rejects `params: null` with
      // -32602 — every method needs a params object, even an empty
      // one (same reason `src/lib/methods.ts` defaults to `{}`).
      return (await invoke('rpc_call', { method, params: params ?? {} })) as T;
    } catch (e: any) {
      throw new RpcError(method, -32000, e?.message ?? String(e));
    }
  }

  /** The JSON-RPC-over-HTTP transport. Only the mock's injected
   *  `fetchImpl` reaches this path; the production app does not. */
  private async callOverFetch<T = unknown>(method: string, params?: unknown, signal?: AbortSignal): Promise<T> {
    const id = this.idCounter++;
    const body: RpcRequest = { jsonrpc: '2.0', id, method, params };
    const fetchImpl = this.fetchImpl!;
    const ac = new AbortController();
    const timer = setTimeout(() => ac.abort(), this.timeoutMs);
    signal?.addEventListener('abort', () => ac.abort(), { once: true });
    let res: Awaited<ReturnType<FetchImpl>>;
    try {
      res = await fetchImpl('/api/rpc', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', ...this.defaultHeaders },
        body: JSON.stringify(body),
        signal: ac.signal,
      });
    } catch (e: any) {
      clearTimeout(timer);
      throw new RpcError(method, -32000, e?.message ?? String(e));
    }
    clearTimeout(timer);
    if (!res.ok) {
      throw new RpcError(method, res.status, `HTTP ${res.status} ${res.statusText}`);
    }
    const text = await res.text();
    let parsed: RpcResponse<T>;
    try { parsed = JSON.parse(text) as RpcResponse<T>; }
    catch (e: any) {
      throw new RpcError(method, -32700, `Parse error: ${e?.message ?? String(e)}`);
    }
    if ('error' in parsed && parsed.error) {
      throw new RpcError(method, parsed.error.code, parsed.error.message, parsed.error.data);
    }
    return parsed.result as T;
  }

  /** Subscribe to a daemon notification.
   *
   *  ★ THE NOTIFICATION SURFACE, NOT A STREAM ENDPOINT ★ the daemon
   *  pushes notifications over the same WebSocket the calls travel
   *  on; the Rust bridge re-emits each one as a `ws-notify` Tauri
   *  event. `method` names the notification to listen for (the
   *  daemon's own vocabulary — `stream_event`, `subagent_event`,
   *  `task_state`, …) and `params` narrows it: a `sessionId` in the
   *  params drops notifications that belong to another session. */
  subscribe(method: string, params: Record<string, unknown>, onMessage: (raw: unknown) => void): Subscription {
    const sessionId = typeof params.sessionId === 'string' ? params.sessionId : null;
    let closed = false;
    let unlisten: (() => void) | null = null;
    const teardown = () => {
      closed = true;
      if (unlisten) {
        unlisten();
        unlisten = null;
        this.teardowns.delete(teardown);
      }
    };
    this.teardowns.add(teardown);

    const handler = (payload: WsNotification) => {
      if (closed) return;
      if (!payload || payload.method !== method) return;
      const p = payload.params as { sessionId?: unknown } | null | undefined;
      if (sessionId && p && typeof p.sessionId === 'string' && p.sessionId !== sessionId) return;
      onMessage(payload.params);
    };
    const attach = (fn: (() => void) | null | undefined) => {
      if (typeof fn !== 'function') return;
      // The subscription was torn down before the listener attached —
      // close it now instead of leaking it.
      if (closed) { fn(); return; }
      unlisten = fn;
    };

    const injected = this.listenImpl;
    if (injected) {
      // ★ THE INJECTED LISTENER REGISTERS SYNCHRONOUSLY ★ the mock
      // installs a listener that is live the moment this call
      // returns, so a notification pushed right after `subscribe()`
      // is not lost. Deferring the registration by a microtask
      // would drop exactly that first event.
      void Promise.resolve(injected(WS_NOTIFY_EVENT, handler)).then(attach).catch(() => { /* no-op */ });
    } else {
      void resolveListen()
        .then((l) => l && l(WS_NOTIFY_EVENT, handler))
        .then(attach)
        .catch(() => {
          // No Tauri event bridge (plain Node / jsdom): the caller
          // gets a no-op subscription rather than a crash.
        });
    }

    return { unsubscribe: teardown };
  }

  /** Tear down every open subscription. Called on app exit. */
  closeAll(): void {
    for (const teardown of [...this.teardowns]) teardown();
    this.teardowns.clear();
  }
}

// Re-export the ok/err helpers so the tests' `import { ok, err } from
// '../MockRpcServer'` keeps working if a future refactor moves them.
export { buildOk, buildErr };
export { RpcError };

/** Singleton — the production app uses this everywhere. */
export const defaultRpcClient = (() => {
  let _default: JsonRpcClient | null = null;
  return (): JsonRpcClient => {
    if (!_default) _default = new JsonRpcClient();
    return _default;
  };
})();
