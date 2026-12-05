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
import { stripComments } from '../test-support/strip-comments';

/**
 * R419w: the eval panel — the ONE catalog, and the daemon's verdict.
 *
 * <p>Source-only assertions, the same pattern as
 * WorktreePanel.test.ts / ToolsPanel.test.ts: the desktop harness
 * has no @testing-library/react, so we verify the wiring.
 *
 * <p>★ THE ASSERTIONS THAT MATTER ★ they are mostly NEGATIVE,
 * because the defects were copies of things and paths that should
 * not have been there:
 *
 * <ul>
 *   <li>the panel must NOT read a hard-coded path on one
 *       developer's disk (it did, and it was the only way it could
 *       find data at all);</li>
 *   <li>the panel must NOT keep its own copy of the category
 *       weights or floors (it did — a different number for every
 *       category, and its weights summed to 0.96);</li>
 *   <li>the panel must NOT decide the gate itself (it did, from
 *       its own table — so the panel could say PASS while the
 *       daemon's gate said blocked);</li>
 *   <li>the panel must be REACHABLE (it was defined and imported
 *       by nobody).</li>
 * </ul>
 */
const root = (() => {
  if (typeof __dirname !== 'undefined') return join(__dirname, '..', '..');
  return join(dirname(fileURLToPath(import.meta.url)), '..', '..');
})();

function read(rel: string): string {
  return readFileSync(join(root, rel), 'utf-8');
}

/**
 * The file with its COMMENTS removed.
 *
 * ★ WHY ★ the pins below are about CODE, and the file explains at
 * length why each thing was removed — including the very names the
 * pins forbid ("the old tile filled P50 with the average"). A pin
 * that matched the prose would forbid the explanation. The repo's
 * own `stripComments` helper exists for exactly this (R395).
 */
function readCode(rel: string): string {
  return stripComments(read(rel), 'ts');
}

describe('R419w: the eval panel', () => {
  it('EvalPanel.tsx exists', () => {
    expect(existsSync(join(root, 'src', 'components', 'EvalPanel.tsx'))).toBe(true);
  });

  it('the panel is reachable — mounted in the RightPanel with a tab', () => {
    const rp = readCode('src/components/RightPanel.tsx');
    expect(rp).toMatch(/import\s*\{\s*EvalPanel\s*\}\s*from\s*['"]\.\/EvalPanel['"]/);
    expect(rp).toMatch(/<EvalPanel\s*\/>/);
    // without the tab, the panel is a class nobody can open
    expect(rp).toMatch(/setTab\('eval'\)/);
  });

  it('reads NO hard-coded path off the disk', () => {
    const p = readCode('src/components/EvalPanel.tsx');
    // the old candidates lived on one developer's machine
    expect(p).not.toMatch(/D:\/research\/ai-agent-eval/);
    expect(p).not.toMatch(/ai-agent-eval/);
    // and it read the file through Tauri's fs API instead of the RPC
    expect(p).not.toMatch(/@tauri-apps\/api\/fs/);
  });

  it('keeps NO copy of the category weights or floors', () => {
    const p = readCode('src/components/EvalPanel.tsx');
    expect(p).not.toMatch(/CATEGORY_WEIGHTS/);
    expect(p).not.toMatch(/const\s+FLOORS/);
    // … it asks the daemon for the catalog instead
    expect(p).toMatch(/evalListCategories/);
  });

  it('the gate verdict is the DAEMON\'s, not the panel\'s', () => {
    const p = readCode('src/components/EvalPanel.tsx');
    // it READS the daemon's verdict …
    expect(p).toMatch(/deploymentGate/);
    expect(p).toMatch(/evalLastReport/);
    // … and does NOT compute one of its own
    expect(p).not.toMatch(/overallPass/);
    expect(p).not.toMatch(/\.every\(/);
  });

  it('no percentile is claimed — the report has none', () => {
    const p = readCode('src/components/EvalPanel.tsx');
    // the old tile filled "P50" with the AVERAGE
    expect(p).not.toMatch(/P50/);
    expect(p).not.toMatch(/P95/);
    expect(p).toMatch(/avgLatencyMs/);
  });

  it('an empty history is "no runs", not a score of zero', () => {
    const p = readCode('src/components/EvalPanel.tsx');
    expect(p).toMatch(/runCount === 0/);
  });
});
