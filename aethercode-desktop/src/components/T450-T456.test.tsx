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

/**
 * T-451 / T-452 / T-456 (Phase 5 R5): desktop additions.
 *
 * Source-code assertions. We assert on the components'
 * source rather than rendering with testing-library
 * (no jsdom in the env).
 *
 * ★ R442: the T-450 (ConfirmDialog), T-453 (TaskWindow) and
 * T-454 (ThemeSettings) blocks are gone -- those three components
 * had no render point at all and were deleted; what they promised
 * is registered as the residual gaps instead.
 */

import { describe, it, expect } from 'vitest';
import { readFileSync, existsSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = (() => {
  if (typeof __dirname !== 'undefined') return join(__dirname, '..', '..');
  return join(dirname(fileURLToPath(import.meta.url)), '..', '..');
})();

const read = (rel: string) => readFileSync(join(root, rel), 'utf-8');

// ----- T-451: MemoryPanel.tsx -------------------------------------

describe('T-451: MemoryPanel (dockable)', () => {
  const src = read('src/components/MemoryPanel.tsx');
  const css = read('src/components/MemoryPanel.css');

  it('component file exists', () => {
    expect(existsSync(join(root, 'src', 'components', 'MemoryPanel.tsx'))).toBe(true);
  });

  it('exports the React component', () => {
    expect(src).toMatch(/export function MemoryPanel\b/);
  });

  it('declares the three scopes (USER / PROJECT / LOCAL)', () => {
    expect(src).toMatch(/'USER'/);
    expect(src).toMatch(/'PROJECT'/);
    expect(src).toMatch(/'LOCAL'/);
  });

  it('uses the listMemoryFiles / readMemoryFile / writeMemoryFile / deleteMemoryFile RPCs', () => {
    expect(src).toMatch(/rpc\.listMemoryFiles/);
    expect(src).toMatch(/rpc\.readMemoryFile/);
    expect(src).toMatch(/rpc\.writeMemoryFile/);
    expect(src).toMatch(/rpc\.deleteMemoryFile/);
  });

  it('caps the open-tabs at 8 (memory budget)', () => {
    expect(src).toMatch(/next\.length > 8/);
  });

  it('has the SCOPES description (path hint on hover)', () => {
    expect(src).toMatch(/\.aethercode\/agent-memory/);
  });

  it('CSS styles exist', () => {
    expect(css).toMatch(/\.memory-panel/);
    expect(css).toMatch(/\.memory-scope/);
    expect(css).toMatch(/\.memory-files/);
  });
});

// ----- T-452: ContextMeter.tsx ------------------------------------

describe('T-452: ContextMeter (status bar widget)', () => {
  const src = read('src/components/ContextMeter.tsx');
  const css = read('src/components/ContextMeter.css');

  it('component file exists', () => {
    expect(existsSync(join(root, 'src', 'components', 'ContextMeter.tsx'))).toBe(true);
  });

  it('exports the React component', () => {
    expect(src).toMatch(/export function ContextMeter\b/);
  });

  it('uses three colour tiers (green / amber / red)', () => {
    expect(src).toMatch(/pct < 50 \? 'green'/);
    expect(src).toMatch(/pct < 80 \? 'amber'/);
    expect(src).toMatch(/'red'/);
  });

  it('shows the 压缩推荐 prompt when >= 80%', () => {
    expect(src).toMatch(/\u538b\u7f29\u63a8\u8350/);
  });

  it('detects compaction events (>30% drop heuristic)', () => {
    expect(src).toMatch(/cur < prev \* 0\.7/);
  });

  it('caps the sample window at 60 entries (~2 min at 2s/poll)', () => {
    expect(src).toMatch(/length > 60/);
  });

  it('CSS styles exist', () => {
    expect(css).toMatch(/\.context-meter/);
    expect(css).toMatch(/\.context-fill/);
    expect(css).toMatch(/\.context-history/);
  });
});

// ----- T-456: cross-cutting ----------------------------------------

describe('T-456: desktop additions cross-cutting', () => {
  it('CSS module imports match the existing pattern', () => {
    // Every new / existing desktop component imports its
    // CSS via the same `import './X.css'` pattern.
    const comp = ['MemoryPanel', 'ContextMeter'];
    for (const name of comp) {
      const c = read(`src/components/${name}.tsx`);
      expect(c).toMatch(new RegExp(`import '\\.\\/${name}\\.css'`));
    }
  });
});
