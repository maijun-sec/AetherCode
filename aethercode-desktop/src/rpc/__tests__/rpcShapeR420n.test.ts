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
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

/**
 * R420n — the wire shapes must be the DAEMON's shapes.
 *
 * ★ WHY THIS FILE EXISTS ★ B20 found that the desktop's RPC layer had a
 * whole fictional surface. The method NAMES were the loud half; the
 * SHAPES were the quiet half, and they were wrong in the same way:
 * the desktop declared fields the daemon never sends, and the MOCK
 * invented fields so the desktop's own tests stayed green.
 *
 * Three concrete lies, all confirmed against
 * `org.aethercode.protocol.methods.AetherCodeMethods`:
 *
 *   ① `createSession` answers
 *      `{ ok, sessionId, cwd, worktree, messageCount, active, isolated }`
 *      — there is NO `note` field (the daemon's degradation reason is
 *      called `reason`).
 *   ② `setModel` answers `{ sessionId, model }` on success — there is
 *      NO `ok` field on the happy path (only the "no such sessionId"
 *      branch answers `{ ok: false, error }`).
 *   ③ `cancel` answers `cancelled` plus `runId` / `sessionId` /
 *      `continuationStopped`.
 *
 * ★ WHY SOURCE PINS ★ the shape lives in the DESKTOP's TypeScript, and
 * the reference lives in the DAEMON's Java — a cross-language contract
 * that no compiler checks. A pin is the cheapest thing that turns
 * "somebody remembered to look" into "the repo says so".
 *
 * ★ WHY COMMENTS ARE STRIPPED ★ the negative assertions are about
 * fields that must NOT be there — and the source explains WHY in
 * prose, which contains the very word being banned. Stripping the
 * comments first is what keeps "the field is absent" and "the word
 * appears in a comment" from being the same check.
 */
const root = (() => {
  if (typeof __dirname !== 'undefined') return join(__dirname, '..', '..', '..');
  return join(dirname(fileURLToPath(import.meta.url)), '..', '..', '..');
})();
function read(rel: string): string {
  return readFileSync(join(root, rel), 'utf-8');
}

/** Drop `/* … *\/` blocks and `// …` line comments. */
function stripComments(src: string): string {
  return src
    .replace(/\/\*[\s\S]*?\*\//g, ' ')
    .replace(/\/\/.*$/gm, ' ');
}

/** The body of one interface / type alias in a TS source. */
function block(src: string, header: string): string {
  const at = src.indexOf(header);
  expect(at, `找不到 ${header}`).toBeGreaterThan(-1);
  const open = src.indexOf('{', at);
  const close = src.indexOf('}', open);
  return src.slice(open, close + 1);
}

/** The body of one `this.handle('X', …)` handler, comments removed.
 *
 *  ★ BOUNDED BY THE NEXT HANDLER ★ a fixed character span runs into
 *  the NEXT `this.handle(...)` and then the negative assertions see
 *  somebody else's `ok: true` ⇒ the slice ends at the next handler.
 */
function handler(src: string, method: string, span = 4000): string {
  const at = src.indexOf(`this.handle('${method}'`);
  expect(at, `找不到 handler ${method}`).toBeGreaterThan(-1);
  const next = src.indexOf("this.handle('", at + 1);
  const end = next === -1 ? Math.min(src.length, at + span) : Math.min(next, at + span);
  return stripComments(src.slice(at, end));
}

describe('R420n: the desktop\'s RPC shapes are the daemon\'s shapes', () => {
  const types = read('src/rpc/types.ts');
  const mock = read('src/rpc/MockRpcServer.ts');

  it('① the desktop\'s createSession answer is the daemon\'s shape', () => {
    // ★ R432: THE PIN MOVED TO THE LIVE COPY ★ the desktop declared
    // this shape TWICE: once as `SpawnResult` in `rpc/types.ts` (used
    // by a hook nobody rendered) and once inline in
    // `lib/methods.ts` (the store's layer — the one production
    // actually calls). The DEAD copy was the accurate one; the live
    // copy had drifted (it invented `note` and dropped three fields).
    // ⇒ the dead copy is deleted and the pin now guards the live one.
    const methods = read('src/lib/methods.ts');
    const m = /createSession\(opts\?:[^)]*\): Promise<\{([\s\S]*?)\}>/.exec(methods);
    expect(m, '找不到 createSession 的返回形状').not.toBeNull();
    const b = m![1];
    expect(b).toMatch(/\bok:\s*true/);
    expect(b).toMatch(/\bsessionId:\s*string/);
    expect(b).toMatch(/\bcwd:\s*string/);
    expect(b).toMatch(/\bworktree:\s*string/);
    expect(b).toMatch(/\bmessageCount:\s*number/);
    expect(b).toMatch(/\bactive:\s*string/);
    expect(b).toMatch(/\bisolated:\s*boolean/);
    expect(b).toMatch(/\breason\?:\s*string/);
    // ★ the invented field: the daemon never sends `note`.
    expect(b).not.toMatch(/\bnote\b/);
    // ...and the dead copy is really gone.
    expect(types).not.toMatch(/SpawnResult/);
  });

  it('② SetModelResult does not claim an `ok` the daemon never sends', () => {
    const b = block(types, 'export interface SetModelResult');
    expect(b).toMatch(/\bsessionId\?:\s*string/);
    expect(b).toMatch(/\bmodel\?:\s*string/);
    // `ok` may exist — the daemon's ERROR branch sends `ok: false` —
    // but it may not be a REQUIRED `true`.
    expect(b).not.toMatch(/\bok:\s*true/);
  });

  it('② the mock\'s setModel answers the daemon\'s success shape', () => {
    const body = handler(mock, 'setModel');
    expect(body).toMatch(/return\s*\{\s*sessionId,\s*model\s*\}/);
    expect(body).not.toMatch(/ok:\s*true/);
  });

  it('① the mock\'s createSession answers the daemon\'s shape', () => {
    const body = handler(mock, 'createSession');
    expect(body).toMatch(/\bok:\s*true/);
    expect(body).toMatch(/\bsessionId:\s*id/);
    expect(body).toMatch(/\bcwd:\s*p\.cwd\s*\?\?\s*''/);
    expect(body).toMatch(/\bworktree:\s*p\.worktree\s*\?\?\s*''/);
    expect(body).toMatch(/\bmessageCount:\s*row\.messageCount/);
    expect(body).toMatch(/\bactive:\s*id/);
    expect(body).toMatch(/\bisolated:\s*true/);
    // ★ the invented field.
    expect(body).not.toMatch(/\bnote\b/);
  });

  it('③ the mock\'s cancel answers the daemon\'s shape', () => {
    const body = handler(mock, 'cancel');
    expect(body).toMatch(/\bcancelled:\s*true/);
    expect(body).toMatch(/\bcontinuationStopped\b/);
  });
});
