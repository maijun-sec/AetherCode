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

// Phase 3: non-React event subscription helpers.
//
// ★ THE DAEMON'S NOTIFICATION VOCABULARY ★ the daemon pushes
// notifications over the same WebSocket the calls travel on. The two
// this layer consumes are:
//
//   stream_event   — one engine event per frame. The payload is
//                    `{ runId, sessionId?, event: { type, … } }`,
//                    and the inner `type` is the event's kind.
//   subagent_event — a background subagent's lifecycle. The payload is
//                    `{ jobId, role, status, elapsedMs, summary, atMs }`.
//
// The previous `session/events` name was invented: the daemon never
// served it, so the subscription never received anything.

import { defaultRpcClient, type JsonRpcClient } from './client';
import type { RpcEvent, RpcEventKind } from './types';

/** Options carried by every event subscription. */
export interface SubscribeOptions {
  /** Optional client override. Defaults to the defaultRpcClient singleton. */
  client?: JsonRpcClient;
}

/** The daemon's `subagent_event` payload, renamed to the vocabulary
 *  the renderer's spawn card already uses. */
export interface SubagentEvent {
  subagentId: string;
  role: string;
  description: string;
  status: string;
  elapsedMs?: number;
  atMs?: number;
  /** When the notification was seen. */
  ts?: number;
}

/** Subscribe to every engine event on `sessionId`. Returns an
 *  unsubscribe function. Throws when `sessionId` is missing so the
 *  caller gets a loud failure instead of a silent no-op. */
export function subscribeEvents(
  sessionId: string,
  listener: (ev: RpcEvent) => void,
  options: SubscribeOptions = {},
): () => void {
  if (!sessionId) {
    throw new Error('subscribeEvents: sessionId is required');
  }
  const client = options.client ?? defaultRpcClient();
  const sub = client.subscribe(
    'stream_event',
    { sessionId },
    (raw) => listener(toRpcEvent(raw, sessionId)),
  );
  return () => sub.unsubscribe();
}

/** Subscribe to a single engine-event kind. */
export function subscribeKind(
  sessionId: string,
  kind: RpcEventKind,
  listener: (ev: RpcEvent) => void,
  options: SubscribeOptions = {},
): () => void {
  if (!sessionId) {
    throw new Error('subscribeKind: sessionId is required');
  }
  const off = subscribeEvents(sessionId, (ev) => {
    if (ev.kind === kind) listener(ev);
  }, options);
  return off;
}

/** Subscribe to several engine-event kinds. */
export function subscribeKinds(
  sessionId: string,
  kinds: RpcEventKind[],
  listener: (ev: RpcEvent) => void,
  options: SubscribeOptions = {},
): () => void {
  const set = new Set<RpcEventKind>(kinds);
  return subscribeEvents(sessionId, (ev) => {
    if (set.has(ev.kind)) listener(ev);
  }, options);
}

/** Subscribe to the background subagent lifecycle.
 *
 *  ★ NOT A `stream_event` ★ the subagent registry fires its OWN
 *  notification, and the payload is NOT session-scoped — so there is
 *  no session filter here to apply. */
export function subscribeSubagentEvents(
  listener: (ev: SubagentEvent) => void,
  options: SubscribeOptions = {},
): () => void {
  const client = options.client ?? defaultRpcClient();
  const sub = client.subscribe('subagent_event', {}, (raw) => {
    listener(toSubagentEvent(raw));
  });
  return () => sub.unsubscribe();
}

// --- internals --------------------------------------------------------

/** Map the daemon's `stream_event` payload onto the layer's
 *  {@link RpcEvent}. The daemon's frame is
 *  `{ runId, sessionId?, event: { type, … } }` — the inner map's
 *  `type` is the kind, and the rest of the map is the payload. */
function toRpcEvent(raw: unknown, fallbackSessionId: string): RpcEvent {
  const frame = (raw ?? {}) as {
    sessionId?: unknown;
    event?: { type?: unknown } & Record<string, unknown>;
  };
  const inner = frame.event ?? {};
  const kind = typeof inner.type === 'string' ? inner.type : '';
  const params: Record<string, unknown> = { ...inner };
  delete params.type;
  return {
    kind: kind as RpcEventKind,
    sessionId: typeof frame.sessionId === 'string' ? frame.sessionId : fallbackSessionId,
    ts: Date.now(),
    params,
  };
}

/** Map the daemon's `subagent_event` payload onto the renderer's
 *  vocabulary. */
function toSubagentEvent(raw: unknown): SubagentEvent {
  const p = (raw ?? {}) as Record<string, unknown>;
  return {
    subagentId: typeof p.jobId === 'string' ? p.jobId : 'subagent',
    role: typeof p.role === 'string' ? p.role : 'subagent',
    description: typeof p.summary === 'string' ? p.summary : '',
    status: typeof p.status === 'string' ? p.status : 'unknown',
    elapsedMs: typeof p.elapsedMs === 'number' ? p.elapsedMs : undefined,
    atMs: typeof p.atMs === 'number' ? p.atMs : undefined,
  };
}
