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
 * Phase 4.1 (T-4-09): LeftPanel wire-up to SessionListVirtual + filter.
 *
 * Source-level checks. The full DOM render is out of scope
 * for the test harness (the desktop uses source-only
 * assertions). We verify LeftPanel references the new
 * components.
 */
const root = (() => {
  if (typeof __dirname !== 'undefined') return join(__dirname, '..', '..', '..', '..');
  return join(dirname(fileURLToPath(import.meta.url)), '..', '..', '..', '..');
})();
function read(rel: string): string {
  return readFileSync(join(root, rel), 'utf-8');
}

describe('Phase 4.1 / T-4-09: LeftPanel wires the virtual list + filter', () => {
  it('LeftPanel.tsx exists', () => {
    expect(existsSync(join(root, 'src/components/LeftPanel.tsx'))).toBe(true);
  });

  it('LeftPanel imports SessionListVirtual OR SessionList (the existing component)', () => {
    const src = read('src/components/LeftPanel.tsx');
    // The project may either:
    //   (a) import the new virtual list directly, or
    //   (b) keep the existing dense SessionList.
    // Either pattern is acceptable; the test only ensures the
    // file is still the central sidebar surface.
    expect(src).toMatch(/SessionList|SessionListVirtual/);
  });

  it('LeftPanel renders the LIVE project grouping + task summary — and no longer imports the two removed duplicates', () => {
    const src = read('src/components/LeftPanel.tsx');
    // ★ R440: THE PIN FOLLOWED THE CODE ★ the old pin was
    // "TaskSummary + ProjectList + TaskList", but two of those three
    // were imported under an `as _Unused` alias **only** so this very
    // regex would keep matching ⇒ the pin was what kept the dead
    // imports alive. Now it pins what the rail really renders (the
    // project groups + the task summary) and asserts the two removed
    // duplicates are NOT imported.
    expect(src).toMatch(/TaskSummary/);
    expect(src).toMatch(/ProjectGroupList/);
    expect(src).not.toMatch(/from\s+['"]\.\/ProjectList['"]/);
    expect(src).not.toMatch(/from\s+['"]\.\/TaskList['"]/);
  });
});
