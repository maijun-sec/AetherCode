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

// @vitest-environment jsdom
import { describe, it, expect, beforeEach } from 'vitest';
import { screen } from '@testing-library/react';
import { createFixture, autoCleanup } from '../test/testUtils';
import { SessionControl } from '../components/session/SessionControl';
import type { RpcMethod } from '../rpc/types';

autoCleanup();

/**
 * Phase 7 / T-7-05: full session lifecycle (mocked).
 *
 * Drives the App shell through create → list → pause → resume →
 * stop. Each step is a real RPC round-trip against the in-process
 * MockRpcServer, and every method name is one the daemon serves.
 */
describe('Phase 7 / T-7-05: full session lifecycle', () => {
  let fixture = createFixture({ seed: { sessions: [], tasks: [] } });
  beforeEach(() => { fixture = createFixture({ seed: { sessions: [], tasks: [] } }); });

  it('walks through create → list → pause → resume → stop', async () => {
    // 1. Create a session via the mock's RPC layer.
    // ★ THE CAST IS THE POINT (the same convention as the `ping`
    // case in `rpc/__tests__/MockRpcServer.test.ts`) ★ the desktop's
    // PRODUCTION create path is the store's layer, so `createSession`
    // is not on the production list `RpcMethod`. This e2e drives the
    // client's method directly to prove the wire shape — the cast
    // says exactly that, instead of the list quietly widening.
    const created = await fixture.client.call<{ ok: true; sessionId: string; messageCount: number }>(
      'createSession' as RpcMethod,
      { cwd: '/tmp/proj', firstPrompt: 'demo' },
    );
    expect(created.ok).toBe(true);
    expect(created.sessionId).toBeDefined();

    // 2. The session shows up in the daemon's session list.
    const listed = await fixture.client.call<{ sessions: Array<{ id: string }>; current: string | null }>(
      'listSessions',
      {},
    );
    expect(listed.sessions.map((s) => s.id)).toContain(created.sessionId);

    // 3. Pause — the session's auto-continuation flag.
    const paused = await fixture.client.call<{ sessionId: string; stopped: boolean }>(
      'setContinuationStopped',
      { stopped: true },
    );
    expect(paused.stopped).toBe(true);

    // 4. Resume.
    const resumed = await fixture.client.call<{ sessionId: string; stopped: boolean }>(
      'setContinuationStopped',
      { stopped: false },
    );
    expect(resumed.stopped).toBe(false);

    // 5. Stop — the daemon's `cancel`.
    const cancelled = await fixture.client.call<{ cancelled: boolean }>('cancel', {});
    expect(cancelled.cancelled).toBe(true);

    // The mock's call log shows the full sequence of round-trips.
    const methods = fixture.server.callLog.map((c) => c.method);
    expect(methods).toEqual(
      expect.arrayContaining(['createSession', 'listSessions', 'setContinuationStopped', 'cancel']),
    );
  });

  it('the SessionControl re-renders when the task state changes', async () => {
    // Mount the SessionControl directly so we can assert the
    // wire contract without going through the legacy Tauri-
    // coupled zustand store.
    const { rerender } = fixture.render(
      <SessionControl taskId="task-1" taskState="running" />,
    );
    expect(screen.getByTestId('session-control-pause').hasAttribute('disabled')).toBe(false);
    rerender(<SessionControl taskId="task-1" taskState="paused" />);
    expect(screen.getByTestId('session-control-continue').hasAttribute('disabled')).toBe(false);
    expect(screen.getByTestId('session-control-pause').hasAttribute('disabled')).toBe(true);
  });

  it('rejects a failing call with a typed error envelope', async () => {
    // The mock returns RpcError on a handler throw; the client
    // surfaces it as a thrown RpcError.
    fixture.server.handle('createSession', () => {
      throw new Error('limit reached');
    });
    await expect(
      // the same cast as above — this case proves the ERROR path, not
      // a desktop call site.
      fixture.client.call('createSession' as RpcMethod, { cwd: '/tmp' }),
    ).rejects.toThrow(/limit reached/);
  });
});
