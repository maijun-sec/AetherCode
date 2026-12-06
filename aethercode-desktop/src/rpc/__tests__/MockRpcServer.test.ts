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

import { describe, it, expect, beforeEach } from 'vitest';
import { readFileSync, existsSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { MockRpcServer, ok, err } from '../MockRpcServer';
import { JsonRpcClient } from '../client';
import type { RpcEvent, RpcMethod } from '../types';

/**
 * Phase 3 (T-3-02): MockRpcServer — functional tests.
 *
 * Exercises the round-trip:
 *   1. register a handler
 *   2. installInto(client)
 *   3. client.call(method, params) → typed result
 *   4. push a session event, verify the subscriber fires
 *
 * ★ THE MOCK IS THE DAEMON'S TEST DOUBLE ★ every method it
 * implements is a method the daemon serves, and every answer is
 * the shape the daemon sends. The gate
 * `scripts/check-desktop-rpc-surface.py` enforces the first half.
 */
const root = (() => {
  if (typeof __dirname !== 'undefined') return join(__dirname, '..', '..', '..');
  return join(dirname(fileURLToPath(import.meta.url)), '..', '..', '..');
})();
function read(rel: string): string {
  return readFileSync(join(root, rel), 'utf-8');
}

describe('Phase 3 / T-3-02: MockRpcServer shape', () => {
  it('MockRpcServer.ts exists', () => {
    expect(existsSync(join(root, 'src/rpc/MockRpcServer.ts'))).toBe(true);
  });

  it('exports MockRpcServer class + ok/err helpers', () => {
    const src = read('src/rpc/MockRpcServer.ts');
    expect(src).toMatch(/export\s+class\s+MockRpcServer\b/);
    expect(src).toMatch(/export\s+function\s+ok\b/);
    expect(src).toMatch(/export\s+function\s+err\b/);
  });

  it('exposes handle/remove/reset lifecycle', () => {
    const src = read('src/rpc/MockRpcServer.ts');
    expect(src).toMatch(/handle\s*\(\s*method/);
    expect(src).toMatch(/remove\s*\(\s*method/);
    expect(src).toMatch(/reset\s*\(\s*\)/);
  });

  it('implements pushEvent on the session log', () => {
    const src = read('src/rpc/MockRpcServer.ts');
    expect(src).toMatch(/pushEvent\s*\(/);
  });

  it('implements streamEvents as an AsyncGenerator', () => {
    const src = read('src/rpc/MockRpcServer.ts');
    expect(src).toMatch(/async\s*\*\s*streamEvents\s*\(/);
  });

  it('installs into a JsonRpcClient by overriding fetch + the event listener', () => {
    const src = read('src/rpc/MockRpcServer.ts');
    expect(src).toMatch(/installInto\s*\(\s*client\s*:\s*JsonRpcClient/);
    expect(src).toMatch(/fetchImpl/);
    expect(src).toMatch(/listenImpl/);
  });

  it('ships default handlers for the major RPCs', () => {
    const src = read('src/rpc/MockRpcServer.ts');
    expect(src).toMatch(/this\.handle\(['"]listSessions['"]/);
    expect(src).toMatch(/this\.handle\(['"]deleteSession['"]/);
    expect(src).toMatch(/this\.handle\(['"]setModel['"]/);
    expect(src).toMatch(/this\.handle\(['"]createSession['"]/);
    expect(src).toMatch(/this\.handle\(['"]loadSession['"]/);
    expect(src).toMatch(/this\.handle\(['"]listTasks['"]/);
    expect(src).toMatch(/this\.handle\(['"]cancel['"]/);
    expect(src).toMatch(/this\.handle\(['"]setContinuationStopped['"]/);
    expect(src).toMatch(/this\.handle\(['"]listWorkflows['"]/);
    expect(src).toMatch(/this\.handle\(['"]runWorkflow['"]/);
    expect(src).toMatch(/this\.handle\(['"]grants\/list['"]/);
    expect(src).toMatch(/this\.handle\(['"]model\/list['"]/);
  });

  it('implements NO method the daemon does not serve', () => {
    const src = read('src/rpc/MockRpcServer.ts');
    for (const gone of [
      'session/show', 'session/spawn', 'session/resume', 'session/delete',
      'model/get', 'model/set', 'task/spawn', 'task/resume', 'task/pause',
      'task/kill', 'task/attach', 'task/attached', 'task/events',
      'task/list', 'task/setLimits', 'workflow/list', 'workflow/show',
      'workflow/run', 'workflow/upsert', 'workflow/delete',
    ]) {
      expect(src).not.toMatch(new RegExp(`this\\.handle\\(['"]${gone.replace('/', '\\/')}['"]`));
    }
  });
});

describe('Phase 3 / T-3-02: MockRpcServer behaviour', () => {
  let mock: MockRpcServer;
  let client: JsonRpcClient;
  beforeEach(() => {
    mock = new MockRpcServer({ sessionId: 's-1' });
    client = new JsonRpcClient();
    mock.installInto(client);
  });

  it('handles a method and returns the typed result', async () => {
    mock.handle('ping', () => ({ ok: true, ts: 1234 }));
    // ★ THE CAST IS THE POINT ★ `ping` is a daemon method, but the
    // desktop's production list (`RpcMethod`) does not carry it —
    // this case exercises the mock's plumbing, not a desktop call
    // site. The cast says exactly that; without it the type would
    // refuse the name.
    const r = await client.call<{ ok: true; ts: number }>('ping' as RpcMethod);
    expect(r.ok).toBe(true);
    expect(r.ts).toBe(1234);
  });

  it('returns a JSON-RPC error envelope for an unknown method', async () => {
    let caught: any = null;
    try {
      // ★ DELIBERATE NEGATIVE PROBE ★ the name is not on the
      // desktop's list on purpose: this case proves the mock rejects
      // a method the product does not have.
      await client.call('not-a-method' as RpcMethod);
    } catch (e: any) {
      caught = e;
    }
    expect(caught).toBeTruthy();
    expect(caught.code).toBe(-32601);
    expect(String(caught.message)).toContain('not-a-method');
  });

  it('lets a handler throw and still produces a typed error envelope', async () => {
    mock.handle('boom', () => { throw new Error('kaboom'); });
    let caught: any = null;
    try {
      // ★ DELIBERATE NEGATIVE PROBE ★ see above: a name the product
      // does not have, registered by this case only.
      await client.call('boom' as RpcMethod);
    } catch (e: any) {
      caught = e;
    }
    expect(caught).toBeTruthy();
    expect(String(caught.message)).toContain('kaboom');
    expect(caught.code).toBe(-32603);
  });

  it('routes sessionId-aware params into the right session', async () => {
    mock.newSession('s-2');
    let seen: string | null = null;
    mock.handle('echo', (_params, ctx) => {
      seen = ctx.session?.id ?? null;
      return ctx.session?.id;
    });
    // ★ DELIBERATE NEGATIVE PROBE ★ `echo` looks like a real method
    // name, which is the point: the mock must still route it.
    const r = await client.call<any>('echo' as RpcMethod, { sessionId: 's-2' });
    expect(seen).toBe('s-2');
    expect(r).toBe('s-2');
  });

  it('pushEvent lands on the session log', () => {
    mock.ensureSession('s-3');
    const a = mock.pushEvent('s-3', { kind: 'text_delta', params: { text: 'a' } });
    const b = mock.pushEvent('s-3', { kind: 'text_delta', params: { text: 'b' } });
    expect(b.kind).toBe('text_delta');
    expect(a.sessionId).toBe('s-3');
  });

  it('subscribe delivers a queued event to the listener', async () => {
    mock.ensureSession('s-4');
    const received: RpcEvent[] = [];
    const unsub = mock.subscribe('s-4', (ev) => received.push(ev));
    mock.pushEvent('s-4', { kind: 'side_note', params: { message: 'x' } });
    await new Promise((r) => setTimeout(r, 0));
    expect(received.length).toBe(1);
    expect(received[0].kind).toBe('side_note');
    unsub();
  });

  it('unsubscribe stops further deliveries', async () => {
    mock.ensureSession('s-5');
    const received: RpcEvent[] = [];
    const unsub = mock.subscribe('s-5', (ev) => received.push(ev));
    mock.pushEvent('s-5', { kind: 'tool_use_start', params: { name: 'read_file' } });
    await new Promise((r) => setTimeout(r, 0));
    unsub();
    mock.pushEvent('s-5', { kind: 'tool_use_start', params: { name: 'bash' } });
    await new Promise((r) => setTimeout(r, 0));
    expect(received.length).toBe(1);
  });

  it('default listSessions handler returns the daemon shape', async () => {
    const r = await client.call<{ sessions: any[]; current: string | null; total: number }>('listSessions', {});
    expect(r.sessions).toEqual([]);
    expect(r.total).toBe(0);
    expect(r.current).toBe('s-1');
  });

  it('listSessions returns the daemon row shape', async () => {
    mock.handle('listSessions', () => ({
      sessions: [{
        id: 's-9', title: 'T', lastUsedAt: 1, sizeBytes: 2, trashedAt: 0, messageCount: 3,
      }],
      current: 's-9', total: 1, returned: 1,
    }));
    const r = await client.call<{ sessions: Array<Record<string, unknown>> }>('listSessions', {});
    expect(Object.keys(r.sessions[0]).sort()).toEqual(
      ['id', 'lastUsedAt', 'messageCount', 'sizeBytes', 'title', 'trashedAt'],
    );
  });

  it('ok/err helpers build the right envelope shape', () => {
    expect(ok(1, { x: 1 })).toEqual({ jsonrpc: '2.0', id: 1, result: { x: 1 } });
    expect(err(2, -1, 'oops', { extra: true })).toEqual({
      jsonrpc: '2.0', id: 2, error: { code: -1, message: 'oops', data: { extra: true } },
    });
  });
});
