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
 * R419y: the eval panel shows the UNCERTAINTY, and does not compute it.
 *
 * <p>Source-only assertions, the same pattern as
 * `EvalPanelR419w.test.ts`: the desktop harness has no
 * @testing-library/react, so we verify the wiring.
 *
 * <p>★ THE ASSERTIONS THAT MATTER ★ the panel must PRINT the
 * interval and the MDE the daemon computed, and must NOT invent its
 * own verdict about whether a difference is real — that judgement
 * belongs to the daemon (Lesson 1225: a renderer never decides on its
 * own whether a run failed).
 */
const root = (() => {
  if (typeof __dirname !== 'undefined') return join(__dirname, '..', '..');
  return join(dirname(fileURLToPath(import.meta.url)), '..', '..');
})();

function read(rel: string): string {
  return readFileSync(join(root, rel), 'utf-8');
}

/** The file with its COMMENTS removed — see EvalPanelR419w.test.ts. */
function readCode(rel: string): string {
  return stripComments(read(rel), 'ts');
}

describe('R419y: the eval panel and the uncertainty', () => {
  it('EvalPanel.tsx exists', () => {
    expect(existsSync(join(root, 'src', 'components', 'EvalPanel.tsx'))).toBe(true);
  });

  it('asks the daemon for the comparison', () => {
    const p = readCode('src/components/EvalPanel.tsx');
    expect(p).toMatch(/evalCompare/);
    const m = readCode('src/lib/methods.ts');
    expect(m).toMatch(/evalCompare/);
    expect(m).toMatch(/eval\.compare/);
  });

  it('prints the interval next to the score', () => {
    const p = readCode('src/components/EvalPanel.tsx');
    expect(p).toMatch(/wilsonLow/);
    expect(p).toMatch(/wilsonHigh/);
  });

  it('prints the minimum detectable effect', () => {
    const p = readCode('src/components/EvalPanel.tsx');
    expect(p).toMatch(/mdeText/);
  });

  it('shows a difference the daemon called unreadable as 读不出', () => {
    const p = readCode('src/components/EvalPanel.tsx');
    expect(p).toMatch(/读不出/);
    expect(p).toMatch(/readable/);
  });

  it('does NOT compute its own interval or its own verdict', () => {
    const p = readCode('src/components/EvalPanel.tsx');
    // no second copy of the statistics in the renderer
    expect(p).not.toMatch(/wilsonCi/);
    expect(p).not.toMatch(/minDetectableEffect\s*\(/);
    expect(p).not.toMatch(/Math\.sqrt/);
    // … and it does not decide whether a difference is real: the
    // verdict is the daemon's `readable` flag, not a comparison the
    // panel makes against the MDE.
    expect(p).not.toMatch(/delta\s*>=\s*[a-zA-Z.]*mde/i);
    expect(p).not.toMatch(/delta\s*>\s*[a-zA-Z.]*mde/i);
  });

  it('says so when there is nothing to compare', () => {
    const p = readCode('src/components/EvalPanel.tsx');
    expect(p).toMatch(/compareNote/);
  });
});
