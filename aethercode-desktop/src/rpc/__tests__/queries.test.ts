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

import { describe, it, expect } from 'vitest';
import { readFileSync, existsSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

/**
 * Phase 3 (T-3-03): TanStack Query hooks (queries.ts).
 *
 * Source-level checks: each hook must wrap a method the DAEMON
 * actually serves, expose a sensible query key, and feed TanStack
 * Query the right options.
 */
const root = (() => {
  if (typeof __dirname !== 'undefined') return join(__dirname, '..', '..', '..');
  return join(dirname(fileURLToPath(import.meta.url)), '..', '..', '..');
})();
function read(rel: string): string {
  return readFileSync(join(root, rel), 'utf-8');
}

describe('Phase 3 / T-3-03: queries.ts (source-level)', () => {
  it('queries.ts exists', () => {
    expect(existsSync(join(root, 'src/rpc/queries.ts'))).toBe(true);
  });

  it('exports useSessionList, useSessionDetail, useSessionTokens', () => {
    const src = read('src/rpc/queries.ts');
    expect(src).toMatch(/export\s+function\s+useSessionList\b/);
    expect(src).toMatch(/export\s+function\s+useSessionDetail\b/);
    expect(src).toMatch(/export\s+function\s+useSessionTokens\b/);
  });

  it('useSessionList calls listSessions with limit + withPreview + trashed', () => {
    const src = read('src/rpc/queries.ts');
    expect(src).toMatch(/client\.call<SessionListResult>\(\s*['"]listSessions['"]/);
    expect(src).toMatch(/withPreview/);
    expect(src).toMatch(/trashed/);
  });

  it('useSessionList queryKey uses qkeys.sessionList', () => {
    const src = read('src/rpc/queries.ts');
    expect(src).toMatch(/qkeys\.sessionList/);
  });

  it('useSessionDetail reads the daemon list — there is no session/show', () => {
    const src = read('src/rpc/queries.ts');
    expect(src).toMatch(/client\.call<SessionListResult>\(\s*['"]listSessions['"]/);
    // The method name may still appear in a comment (it explains
    // why the daemon has no such call) — pin the CALL SITE.
    expect(src).not.toMatch(/client\.call(?:<[^>]*>)?\(\s*['"]session\/show['"]/);
  });

  it('useSessionDetail picks the requested row out of the list', () => {
    const src = read('src/rpc/queries.ts');
    expect(src).toMatch(/sessions\.find\(/);
  });

  it('useSessionDetail is disabled when id is null', () => {
    const src = read('src/rpc/queries.ts');
    expect(src).toMatch(/enabled/);
    expect(src).toMatch(/!!sessionId/);
  });

  it('useSessionTokens polls every 5 s by default', () => {
    const src = read('src/rpc/queries.ts');
    expect(src).toMatch(/refetchInterval/);
    expect(src).toMatch(/5_?000/);
  });

  it('useSessionTokens calls session/tokens with the session id', () => {
    const src = read('src/rpc/queries.ts');
    expect(src).toMatch(/client\.call<SessionTokens>\(\s*['"]session\/tokens['"]/);
    expect(src).toMatch(/sessionId/);
  });

  it('the task list is NOT read here — the store owns it', () => {
    // ★ R432: THE DEAD HOOK IS GONE ★ `useTaskList` had ZERO
    // production consumers: the desktop's task surfaces (TaskList /
    // KanbanPanel / TaskWindow) all read the STORE's `tasks` +
    // `refreshTasks()`, and the store is what calls `listTasks`.
    // ⇒ the hook was a SECOND way to read the same truth with
    // nobody using it — a second copy that can drift.
    const src = read('src/rpc/queries.ts');
    expect(src).not.toMatch(/useTaskList/);
    expect(src).not.toMatch(/['"]listTasks['"]/);
    // ...and the store really is the one that calls the daemon.
    const store = read('src/store/index.ts');
    expect(store).toMatch(/rpc\.listTasks\(\)/);
  });

  it('useGrantsList hands back the WHOLE envelope, not just the rows', () => {
    // ★ THE ENVELOPE ★ the daemon sends the grant rows together with
    // the preset catalogue and the preset it has on record. The hook
    // used to keep only the rows and drop the other two — which is
    // why the page had to keep copies of them itself.
    const src = read('src/rpc/queries.ts');
    expect(src).toMatch(/client\.call<GrantsListResult>\(\s*['"]grants\/list['"]/);
    expect(src).not.toMatch(/res\.grants\s*\?\?\s*\[\]/);
  });

  it('useWorkflowList calls listWorkflows', () => {
    const src = read('src/rpc/queries.ts');
    expect(src).toMatch(/['"]listWorkflows['"]/);
  });

  it('uses TanStack Query v5 useQuery', () => {
    const src = read('src/rpc/queries.ts');
    expect(src).toMatch(/useQuery\b/);
    expect(src).toMatch(/@tanstack\/react-query/);
  });

  it('exports a centralised qkeys object', () => {
    const src = read('src/rpc/queries.ts');
    expect(src).toMatch(/export\s+const\s+qkeys\b/);
    expect(src).toMatch(/sessionList/);
    expect(src).toMatch(/sessionDetail/);
    expect(src).toMatch(/sessionTokens/);
  });

  it('exports an RpcProvider (so the rest of the tree can swap clients)', () => {
    const src = read('src/rpc/queries.ts');
    expect(src).toMatch(/export\s+function\s+RpcProvider\b/);
    expect(src).toMatch(/useRpc\b/);
  });
});
