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
import { stripComments } from '../../test-support/strip-comments';

/**
 * R420u (B28): the desktop panel draws the DECOMPOSITION GAUGES.
 *
 * <p>Source-only assertions, the same pattern as EvalPanelR419w /
 * ToolsPanel: the desktop harness has no @testing-library/react, so we
 * verify the wiring.
 *
 * <p>★ WHAT THIS PINS ★ the task-decomposition post's §4.10 item 1 says
 * the gauges were "measurable but not visible": the token panel drew
 * `inputTokens` / `outputTokens` / `totalTokens` / `costUsd` /
 * `totalToolCalls` and NOT ONE of the decomposition counters, so "how
 * many sub-agents did we spawn" could only be read out of the raw
 * `getMetrics` return.
 *
 * <p>★ THE TWO NEGATIVE ASSERTIONS ARE THE POINT ★
 *
 * <ul>
 *   <li>the panel must NOT divide two counters itself — the daemon
 *       computes `subTaskFailureRate` and `subTaskStepsAvg`, and a
 *       panel that divided on its own could disagree with the TUI
 *       about the same run;</li>
 *   <li>the panel must NOT show "0%" for a run that never split
 *       anything — the daemon publishes 0.0 for a ratio whose
 *       denominator is 0, so the panel looks at the denominator.</li>
 * </ul>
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

describe('R420u: the desktop panel draws the decomposition gauges', () => {
  it('the panel has its own Decomposition section', () => {
    const src = read('src/components/TokenUsage.tsx');
    expect(src).toMatch(/<span>Decomposition<\/span>/);
    // ★ ITS OWN HEADER ★ the numbers are not tokens and not money; a
    // header that says "Tokens" would make them look like another
    // token counter.
    expect(src).toMatch(/section-meta">engine<\/span>/);
  });

  it('the section draws the eight gauges the post names', () => {
    const src = read('src/components/TokenUsage.tsx');
    for (const label of [
      'Sub-tasks',
      'Failed',
      'Skipped',
      'Agents',
      'Fail rate',
      'Steps avg',
      'Steps max',
      'Replan max',
    ]) {
      expect(src).toContain(`>${label}</div>`);
    }
  });

  it('the gauges come from the daemon snapshot', () => {
    const src = read('src/components/TokenUsage.tsx');
    for (const field of [
      'subTasksEnded',
      'subTaskFailures',
      'subTasksSkipped',
      'subAgentsSpawned',
      'subTaskFailureRate',
      'subTaskStepsAvg',
      'subTaskStepsMax',
      'subTaskReplansMax',
    ]) {
      expect(src).toContain(`metrics?.${field}`);
    }
  });

  it('★ the panel does NOT divide two counters itself', () => {
    const src = readCode('src/components/TokenUsage.tsx');
    // The daemon owns the arithmetic (MetricsCollector.snapshot). A
    // panel that divided on its own could show a different failure
    // rate than the TUI for the very same run.
    expect(src).not.toMatch(/subTaskFailures\s*\//);
    expect(src).not.toMatch(/subTaskStepsTotal\s*\//);
    expect(src).not.toMatch(/subTasksEnded\s*\//);
  });

  it('★ a ratio with no denominator shows a dash, not a confident zero', () => {
    const src = readCode('src/components/TokenUsage.tsx');
    expect(src).toMatch(/function fmtRate\(/);
    // the denominator decides — a run that never split anything
    // publishes 0.0, and "0%" would look measured and be invented
    expect(src).toMatch(/denominator\s*<=\s*0\)\s*return\s*'—'/);
    expect(src).toMatch(/function fmtAvg\(/);
  });

  it('the TS type declares every decomposition key the daemon publishes', () => {
    const src = read('src/lib/methods.ts');
    for (const field of [
      'subTasksStarted',
      'subTasksEnded',
      'subTaskFailures',
      'subTasksSkipped',
      'subTasksMeasured',
      'subTaskStepsTotal',
      'subTaskStepsMax',
      'subTaskReplansTotal',
      'subTaskReplansMax',
      'subAgentsSpawned',
      'subTaskFailureRate',
      'subTaskStepsAvg',
    ]) {
      expect(src).toMatch(new RegExp(`\\b${field}\\?:\\s*number;`));
    }
  });
});
