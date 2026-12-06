// Copyright (c) 2026 maijun
//
// Permission is hereby granted, free of charge, to any person obtaining a copy
// of this software and associated documentation files (the "Software"), to deal
// in the Software without restriction, including without limitation the rights
// to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
// copies of the Software, and to permit persons to whom the Software is
// furnished to do so, subject to the following conditions:
//
// The above copyright notice and this permission notice shall be included in
// all copies or substantial portions of the Software.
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
import { stripComments } from '../test-support/strip-comments';

/**
 * R420b: the eval panel says WHAT THE RUN NEVER TRIED.
 *
 * <p>Source-only assertions, the same pattern as
 * `EvalPanelR419z.test.ts`: the desktop harness has no
 * @testing-library/react, so we verify the wiring.
 *
 * <p>★ WHY THE CAPABILITY LEVEL NEEDS A PANEL OF ITS OWN ★ the R419z
 * block prints the counters the suite could not measure. A counter is
 * an instrument. The reader of a scorecard asks what the run never
 * tried, and the answer is a capability — "this suite never covered
 * multi-agent delegation". Without that line on the screen, the
 * counter line is the only thing there is, and the reader is left to
 * translate instruments into capabilities on their own.
 *
 * <p>★ AND THE INVERSE INVARIANT ★ an uncovered capability must never
 * be turned into a number by the renderer. A renderer that decides
 * "not covered means zero" has undone the daemon's work on the way to
 * the screen — exactly the defect R419z fixed one level down.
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

describe('R420b: the eval panel and the capabilities it never covered', () => {
  it('the report type carries the capability level', () => {
    const m = readCode('src/lib/methods.ts');
    expect(m).toMatch(/notApplicableCapabilities/);
    expect(m).toMatch(/capabilityCoverage/);
  });

  it('the panel reads them off the report', () => {
    const p = readCode('src/components/EvalPanel.tsx');
    expect(p).toMatch(/notApplicableCapabilities/);
    expect(p).toMatch(/capabilityCoverage/);
  });

  it('the panel PRINTS the capability names, not a number', () => {
    const p = readCode('src/components/EvalPanel.tsx');
    expect(p).toMatch(/notCovered\.join/);
  });

  it('the panel says 没覆盖 and says it is not a verdict on the agent', () => {
    const p = readCode('src/components/EvalPanel.tsx');
    expect(p).toMatch(/没覆盖/);
    expect(p).toMatch(/一个字都没说/);
  });

  it('the panel does NOT print a number for a capability it never covered', () => {
    const p = readCode('src/components/EvalPanel.tsx');
    // ★ THE INVERSE INVARIANT ★ an uncovered capability must never be
    // turned into a number by the renderer. A renderer that decides
    // "not covered means zero" has undone the daemon's work on the way
    // to the screen.
    expect(p).not.toMatch(/notCovered[^;\n]*\?\?\s*0\b/);
    expect(p).not.toMatch(/notCovered[^;\n]*toFixed/);
  });

  it('the note is rendered only when there is something to say', () => {
    const p = readCode('src/components/EvalPanel.tsx');
    expect(p).toMatch(/notCovered\.length\s*>\s*0/);
  });
});
