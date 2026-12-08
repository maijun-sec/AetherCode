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
import { stripComments } from '../../test-support/strip-comments';

/**
 * R452 (B53): the desktop panel draws THE COMPRESSION COUNTERS.
 *
 * <p>Source-only assertions, the same pattern as
 * TokenUsageDecompositionR420u: the desktop harness has no
 * @testing-library/react, so we verify the wiring.
 *
 * <p>★ WHAT THIS PINS ★ the daemon has published the compression counters
 * since R718 and NOTHING read them — the desktop's `MetricsSnapshot` type
 * declared not one of them, so the panel could not show whether the
 * transcript was compressed at all, let alone whether the compression kept
 * what mattered.
 *
 * <p>★ THE NEGATIVE ASSERTION IS THE POINT ★ a daemon that does not
 * publish `l5Compacts` does not publish the compression counters at all,
 * and a panel that drew "0" there would be drawing a confident "nothing
 * was compressed" for a daemon that never measured anything.
 */
const root = (() => {
  if (typeof __dirname !== 'undefined') return join(__dirname, '..', '..', '..');
  return join(dirname(fileURLToPath(import.meta.url)), '..', '..', '..');
})();

function read(rel: string): string {
  return readFileSync(join(root, rel), 'utf-8');
}

/** The file with its COMMENTS removed — the pins below are about CODE. */
function readCode(rel: string): string {
  return stripComments(read(rel), 'ts');
}

/** The nineteen compression keys the daemon publishes. */
const COMPRESSION_KEYS = [
  'l1Offloads',
  'l1CharsSaved',
  'l2Microcompacted',
  'l2CharsSaved',
  'l3DedupHits',
  'l3TranscriptDedupHits',
  'l4Strips',
  'l4Dropped',
  'l5Compacts',
  'lastCompactionTokens',
  'compactFailures',
  'anchorInjections',
  'memoryCompressions',
  'memoryModelSummaries',
  'memoryTagOnlyFallbacks',
  'fidelityProbes',
  'lastFidelityScore',
  'memoryFidelityProbes',
  'lastMemoryFidelityScore',
];

describe('R451: the desktop panel draws the compression counters', () => {
  it('the panel has its own Compression section', () => {
    const src = read('src/components/TokenUsage.tsx');
    expect(src).toMatch(/<span>Compression<\/span>/);
    // ★ ITS OWN HEADER ★ the numbers are not tokens and not money; a
    // header that says "Tokens" would make them look like another token
    // counter.
    expect(src).toMatch(/section-meta">engine<\/span>/);
  });

  it('the section draws the numbers a reader needs', () => {
    const src = read('src/components/TokenUsage.tsx');
    for (const label of [
      'L1 offloads',
      'L1 saved',
      'L2 microcompact',
      'L2 saved',
      'L3 calls',
      'L3 results',
      'L4 strips',
      'L4 dropped',
      'Summaries',
      'L5 tokens',
      'Failures',
      'Anchors',
      'Mem compacts',
      'Mem summaries',
      'Mem tag-only',
      'Probes',
      'Fidelity',
      'Mem probes',
      'Mem fidelity',
    ]) {
      expect(src).toContain(`>${label}</div>`);
    }
  });

  it('the counters come from the daemon snapshot', () => {
    const src = read('src/components/TokenUsage.tsx');
    // ★ EVERY member of the family ★ the gate
    // `scripts/check-compression-metric-readers.py` asks the same
    // question from the source side; a key declared in the wire type but
    // never drawn by the panel is a promise nobody keeps.
    for (const field of COMPRESSION_KEYS) {
      expect(src).toContain(`metrics?.${field}`);
    }
  });

  it('★ NOT PUBLISHED IS NOT ZERO ★ a missing anchor shows a dash', () => {
    const src = readCode('src/components/TokenUsage.tsx');
    // ★ the anchors decide ★ one anchor per group: the transcript group
    // is anchored on l5Compacts, the memory group on
    // memoryCompressions, the fidelity gauge on fidelityProbes.
    expect(src).toMatch(/l5\s*=\s*metrics\?\.l5Compacts/);
    expect(src).toMatch(/memCompactions\s*=\s*metrics\?\.memoryCompressions/);
    expect(src).toMatch(/probes\s*=\s*metrics\?\.fidelityProbes/);
    // ★ R469: THE MEMORY SIDE'S GAUGE HAS ITS OWN ANCHOR ★ it is a
    // different measurement from the transcript side's model probe, so a
    // daemon that publishes one and not the other must not draw a
    // confident "0.00" for the missing one.
    expect(src).toMatch(/memProbes\s*=\s*metrics\?\.memoryFidelityProbes/);
    // and every cell that depends on an anchor must be able to say "—"
    expect(src).toMatch(/l5 === undefined \? '—'/);
    expect(src).toMatch(/memCompactions === undefined \? '—'/);
    expect(src).toMatch(/probes === undefined \|\| probes <= 0 \? '—'/);
    expect(src).toMatch(/memProbes === undefined \|\| memProbes <= 0 \? '—'/);
  });

  it('★ the panel does NOT divide two counters itself', () => {
    const src = readCode('src/components/TokenUsage.tsx');
    // The daemon owns the arithmetic. A panel that divided on its own
    // could show a different fidelity for the very same run than the TUI.
    expect(src).not.toMatch(/l4Dropped\s*\//);
    expect(src).not.toMatch(/memoryCompressions\s*\//);
    expect(src).not.toMatch(/fidelityProbes\s*\//);
  });

  it('the TS type declares every compression key the daemon publishes', () => {
    const src = read('src/lib/methods.ts');
    for (const field of COMPRESSION_KEYS) {
      expect(src).toMatch(new RegExp(`\\b${field}\\?:\\s*number;`));
    }
  });
});
