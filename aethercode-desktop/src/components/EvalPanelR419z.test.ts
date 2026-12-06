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
// OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
// THE SOFTWARE.

import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { stripComments } from '../test-support/strip-comments';

/**
 * R419z: the eval panel SAYS WHAT IT DID NOT MEASURE.
 *
 * <p>Source-only assertions, the same pattern as
 * `EvalPanelR419y.test.ts`: the desktop harness has no
 * @testing-library/react, so we verify the wiring.
 *
 * <p>★ WHY THE PANEL HAS TO SAY IT ★ the daemon now leaves the
 * counters the sandbox could never move OUT of the metrics instead of
 * publishing them as zero. That is the honest shape — but a reader
 * who sees no number at all still wonders whether it is zero. The
 * report therefore carries the names, and the panel says them in
 * words: 「没量到」 is not 「0」.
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

describe('R419z: the eval panel and the counters it did not measure', () => {
  it('the report type carries the not-measured counters', () => {
    const m = readCode('src/lib/methods.ts');
    expect(m).toMatch(/notApplicableMetrics/);
  });

  it('the panel reads them off the report', () => {
    const p = readCode('src/components/EvalPanel.tsx');
    expect(p).toMatch(/notApplicableMetrics/);
  });

  it('the panel PRINTS the names, not a number', () => {
    const p = readCode('src/components/EvalPanel.tsx');
    expect(p).toMatch(/notApplicable\.join/);
  });

  it('the panel says 没量到 and says it is not 0', () => {
    const p = readCode('src/components/EvalPanel.tsx');
    expect(p).toMatch(/没量到/);
    expect(p).toMatch(/不是 0/);
  });

  it('the panel does NOT print a zero for a counter it did not measure', () => {
    const p = readCode('src/components/EvalPanel.tsx');
    // ★ THE INVERSE INVARIANT ★ the not-measured counters must never
    // be turned into a number by the renderer. A renderer that
    // decides "not measured means zero" has undone the daemon's work
    // on the way to the screen.
    expect(p).not.toMatch(/notApplicable[^;\n]*\?\?\s*0\b/);
    expect(p).not.toMatch(/notApplicable[^;\n]*toFixed/);
  });

  it('the note is rendered only when there is something to say', () => {
    const p = readCode('src/components/EvalPanel.tsx');
    expect(p).toMatch(/notApplicable\.length\s*>\s*0/);
  });
});
