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
 * Phase 3 (T-3-04): TanStack Query mutations.
 *
 * Every method name asserted here is one the daemon registers —
 * the gate `scripts/check-desktop-rpc-surface.py` proves that
 * against the daemon's source, not against this file.
 */
const root = (() => {
  if (typeof __dirname !== 'undefined') return join(__dirname, '..', '..', '..');
  return join(dirname(fileURLToPath(import.meta.url)), '..', '..', '..');
})();
function read(rel: string): string {
  return readFileSync(join(root, rel), 'utf-8');
}

/** Drop block and line comments — a negative pin must not be
 *  satisfied by a comment that explains the deletion. */
function stripComments(src: string): string {
  return src
    .replace(/\/\*[\s\S]*?\*\//g, ' ')
    .replace(/\/\/.*$/gm, ' ');
}

describe('Phase 3 / T-3-04: mutations.ts (source-level)', () => {
  it('mutations.ts exists', () => {
    expect(existsSync(join(root, 'src/rpc/mutations.ts'))).toBe(true);
  });

  it('exports the session lifecycle mutations the UI renders', () => {
    const src = read('src/rpc/mutations.ts');
    expect(src).toMatch(/export\s+function\s+useDeleteSession\b/);
    expect(src).toMatch(/export\s+function\s+useRestoreSession\b/);
    expect(src).toMatch(/export\s+function\s+useSetModel\b/);
    expect(src).toMatch(/export\s+function\s+useSetPreset\b/);
  });

  it('the STORE layer is the one that calls createSession', () => {
    // ★ R432: THE DEAD HOOK IS GONE ★ the desktop's create path is
    // the STORE's (`rpc.createSession` → `this.call('createSession')`),
    // and that is what production actually runs. The hook that used
    // to duplicate it had ZERO rendered consumers.
    const src = stripComments(read('src/rpc/mutations.ts'));
    expect(src).not.toMatch(/useSpawnSession/);
    const methods = read('src/lib/methods.ts');
    expect(methods).toMatch(/this\.call\('createSession'/);
    expect(methods).toMatch(/firstPrompt/);
  });

  it('the STORE layer is the one that calls loadSession', () => {
    const src = stripComments(read('src/rpc/mutations.ts'));
    expect(src).not.toMatch(/useResumeSession/);
    const methods = read('src/lib/methods.ts');
    expect(methods).toMatch(/this\.call\('loadSession'/);
  });

  it('useSetModel calls setModel with the model id', () => {
    const src = read('src/rpc/mutations.ts');
    // ★ R420n ★ the shape is the daemon's: `setModel` answers
    // `{ sessionId, model }` on success — there is NO `ok` field on
    // the happy path, so a call typed `{ ok: true; ... }` would be
    // pinning a field the daemon never sends.
    expect(src).toMatch(/client\.call<SetModelResult>\(\s*['"]setModel['"]/);
    expect(src).not.toMatch(/client\.call<\{ ok: true; model: string/);
  });

  it('useDeleteSession calls deleteSession', () => {
    const src = read('src/rpc/mutations.ts');
    expect(src).toMatch(/['"]deleteSession['"]/);
  });

  it('useSetPreset hands the id to the daemon — it keeps NO catalogue', () => {
    const src = read('src/rpc/mutations.ts');
    expect(src).toMatch(/client\.call<SetPresetResult>\(\s*['"]grants\/setPreset['"]/);
    // ★ THE CLIENT HAS NO CATALOGUE ★ the three preset ids used to
    // be literals in this file, and `isPresetId` refused any name
    // outside them — a second copy of the daemon's catalogue, which
    // could only ever agree with the daemon by luck (and the daemon
    // is the one that validates the name: it answers
    // `unknown preset: …`). ⇒ the id travels as an opaque string and
    // the client has no list to check it against.
    const code = stripComments(src);
    expect(code).not.toMatch(/['"]permissive['"]/);
    expect(code).not.toMatch(/['"]cautious['"]/);
    expect(code).not.toMatch(/['"]strict['"]/);
    expect(code).not.toMatch(/isPresetId/);
    expect(code).not.toMatch(/PRESET_IDS/);
  });

  it('the daemon owns the preset catalogue AND the current preset', () => {
    // ★ ONE SOURCE ★ the catalogue, the id of the preset that is
    // current, and the answer shape of a pick all come from the
    // daemon. The desktop's copy of the first two is what made the
    // "current preset" badge able to disagree with the process that
    // actually enforces the rules.
    const types = read('src/rpc/types.ts');
    expect(types).toMatch(/interface\s+PermissionPreset\b/);
    expect(types).toMatch(/interface\s+GrantsListResult\b/);
    expect(types).toMatch(/activePreset:\s*string\s*\|\s*null/);
    expect(types).toMatch(/interface\s+SetPresetResult\b/);
    expect(types).toMatch(/applied:\s*number/);
    // ...and the page renders the daemon's rows, not its own.
    const page = stripComments(read('src/pages/SettingsPage.tsx'));
    expect(page).not.toMatch(/['"]permissive['"]/);
    expect(page).not.toMatch(/['"]cautious['"]/);
    expect(page).not.toMatch(/['"]strict['"]/);
  });

  it('the four zero-consumer hooks are gone — here AND in the re-export', () => {
    // ★ R432 ★ three of them re-read a path the store already drives
    // (spawn / resume / trash); the fourth one had no UI at all — the
    // desktop still cannot rename a session, which is registered as
    // its own gap. `rpc/queries.ts` re-exported all four, and that is
    // exactly how they stayed invisible: a RE-EXPORT IS NOT A USE.
    const src = stripComments(read('src/rpc/mutations.ts'));
    expect(src).not.toMatch(/useSpawnSession/);
    expect(src).not.toMatch(/useResumeSession/);
    expect(src).not.toMatch(/useRenameSession/);
    expect(src).not.toMatch(/useTrashSession/);
    const queries = stripComments(read('src/rpc/queries.ts'));
    expect(queries).not.toMatch(/useSpawnSession/);
    expect(queries).not.toMatch(/useResumeSession/);
    expect(queries).not.toMatch(/useRenameSession/);
    expect(queries).not.toMatch(/useTrashSession/);
  });

  it('exports the grants mutations', () => {
    const src = read('src/rpc/mutations.ts');
    expect(src).toMatch(/export\s+function\s+useRevokeGrant\b/);
    expect(src).toMatch(/export\s+function\s+useClearGrants\b/);
  });

  it('exports a useTaskControl mutation (pause / resume / kill)', () => {
    const src = read('src/rpc/mutations.ts');
    expect(src).toMatch(/export\s+function\s+useTaskControl\b/);
    // The three verbs point at the daemon's real methods.
    expect(src).toMatch(/['"]setContinuationStopped['"]/);
    expect(src).toMatch(/['"]cancel['"]/);
    expect(src).not.toMatch(/task\/\$\{op\}/);
  });

  it('uses TanStack Query v5 useMutation', () => {
    const src = read('src/rpc/mutations.ts');
    expect(src).toMatch(/useMutation\b/);
    expect(src).toMatch(/@tanstack\/react-query/);
  });

  it('invalidateQueries after session lifecycle mutations', () => {
    const src = read('src/rpc/mutations.ts');
    expect(src).toMatch(/qc\.invalidateQueries/);
  });
});
