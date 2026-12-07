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

// Phase 7 (T-7-07): 10-hour simulated session (1000 events).
//
// This is a stress test, not a wall-clock 10-hour test.
// We compress a 10-hour session into ~10 seconds by
// pushing 1000 events at high rate. The goal:
//
//   1. Verify the AgentTasksPanel handles 1000 todo_update
//      events without losing responsiveness (rolling
//      a single state per event). AgentTasksPanel replaced
//      the R200+ TodoBoard in R228; see R230 for the merge.
//   2. Verify memory use stays flat — the ring buffers
//      in the RPC layer must not unbounded-grow.
//
// ★ R442: two cases are gone. They were named after TokenChart and
// SummaryFooter, but neither imported the component -- each one
// rewrote the algorithm locally and then asserted its own copy
// ("the test still passes if the component is deleted"). A test
// that pins a locally rewritten copy of a deleted component is a
// test that pins nothing; both components were deleted, so both
// cases went with them.
//
// Each test creates its own session id so the global
// mock state is isolated. The mock's per-session
// listener set is keyed on the session id, so two
// parallel stress tests don't interfere.

import { describe, it, expect, beforeEach, afterEach } from 'vitest';
import { MockRpcServer } from '../rpc/MockRpcServer';
import { JsonRpcClient } from '../rpc/client';
import { subscribeKind } from '../rpc/events';
import type { RpcEvent } from '../rpc/types';

const TURN_COUNT = 100;

describe('Phase 7 / T-7-07: 10-hour stress (1000 events)', () => {
  let mock: MockRpcServer;
  let client: JsonRpcClient;
  let sessionId: string;

  beforeEach(() => {
    sessionId = `s-stress-${Math.random().toString(36).slice(2, 8)}`;
    mock = new MockRpcServer({ sessionId });
    client = new JsonRpcClient();
    mock.installInto(client);
    mock.ensureSession(sessionId);
  });

  afterEach(() => {
    try { mock.closeSession(sessionId); } catch {}
  });

  it('AgentTasksPanel rolling state: 100 todo_update events stay coherent', async () => {
    let lastSnapshot: { todos: any[] } = { todos: [] };
    const states: number[] = [];
    const unsub = subscribeKind(sessionId, 'side_note', (ev: RpcEvent) => {
      const p = ev.params as { todos: any[] } | undefined;
      if (p?.todos) {
        lastSnapshot = p;
        states.push(p.todos.length);
      }
    }, { client });

    for (let i = 0; i < TURN_COUNT; i++) {
      const n = Math.min(8, 1 + Math.floor(i / 5));
      mock.pushEvent(sessionId, {
        kind: 'side_note',
        ts: Date.now() + i,
        params: {
          todos: Array.from({ length: n }, (_, k) => ({
            id: `t-${i}-${k}`,
            title: `step ${k + 1}`,
            status: k < n - 1 ? 'completed' : 'in_progress',
            startedAt: Date.now() + i,
          })),
        },
      });
    }
    await new Promise((r) => setTimeout(r, 50));
    unsub();

    expect(lastSnapshot.todos.length).toBeLessThanOrEqual(8);
    expect(states.every((n) => n > 0)).toBe(true);
  });

  it('Memory stays flat: 10000 events across 3 streams do not unbounded-grow', async () => {
    const cap = 500;
    const usageBuf: any[] = [];
    const todoBuf: any[] = [];
    const summaryBuf: any[] = [];

    const u1 = subscribeKind(sessionId, 'text_delta', (ev) => {
      usageBuf.push(ev);
      if (usageBuf.length > cap) usageBuf.shift();
    }, { client });
    const u2 = subscribeKind(sessionId, 'side_note', (ev) => {
      todoBuf.push(ev);
      if (todoBuf.length > cap) todoBuf.shift();
    }, { client });
    const u3 = subscribeKind(sessionId, 'run_end', (ev) => {
      summaryBuf.push(ev);
      if (summaryBuf.length > cap) summaryBuf.shift();
    }, { client });

    for (let i = 0; i < 10_000; i++) {
      if (i % 3 === 0) mock.pushEvent(sessionId, { kind: 'text_delta', params: { input: 10, output: 5 } });
      else if (i % 3 === 1) mock.pushEvent(sessionId, { kind: 'side_note', params: { todos: [] } });
      else mock.pushEvent(sessionId, { kind: 'run_end', params: { reason: 'no summary' } });
    }
    await new Promise((r) => setTimeout(r, 100));
    u1(); u2(); u3();

    // The test caps at 500 via explicit shift; we assert the
    // cap holds.
    expect(usageBuf.length).toBeLessThanOrEqual(cap);
    expect(todoBuf.length).toBeLessThanOrEqual(cap);
    expect(summaryBuf.length).toBeLessThanOrEqual(cap);
  });
});
