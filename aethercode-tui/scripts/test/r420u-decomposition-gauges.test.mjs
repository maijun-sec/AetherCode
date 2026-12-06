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

// R420u (B28): the TUI draws the DECOMPOSITION GAUGES.
//
// The task-decomposition post's §4.10 item 1 says the gauges were
// "measurable but not visible": the TUI's status line drew the token
// batch and NOT ONE of the decomposition counters.
//
// ★ ONE LEAF MODULE ★ the wire key names, the reader, the chip and the
// gauge block live in `src/decompositionGauges.ts`, and BOTH renderers
// (the Ink status bar and the line-mode status line) ask it. Two
// spellings of a wire key are two keys that drift — and a `.tsx`
// component cannot be imported by a Node gate at all (Lesson 1323), so
// the leaf module is also what makes this file able to test the logic.

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { loadTsModule } from "./load-ts-module.mjs";

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, "..", "..");

const gauges = await loadTsModule(root, "src/decompositionGauges.ts");
const bar = readFileSync(join(root, "src", "components", "StatusBar.tsx"), "utf-8");
const line = readFileSync(join(root, "src", "line.ts"), "utf-8");
const state = readFileSync(join(root, "src", "state.ts"), "utf-8");
const tui = readFileSync(join(root, "src", "tui.tsx"), "utf-8");
const leaf = readFileSync(join(root, "src", "decompositionGauges.ts"), "utf-8");

/** A snapshot the daemon would publish. */
const SNAPSHOT = {
  subTasksStarted: 14,
  subTasksEnded: 12,
  subAgentsSpawned: 5,
  subTaskFailures: 3,
  subTasksSkipped: 1,
  subTasksMeasured: 10,
  subTaskStepsTotal: 46,
  subTaskStepsMax: 9,
  subTaskReplansTotal: 4,
  subTaskReplansMax: 2,
  subTaskFailureRate: 0.25,
  subTaskStepsAvg: 4.6,
};

test("R420u: a daemon that publishes no decomposition counters has no gauges", () => {
  assert.equal(gauges.readDecompositionGauges(null), null);
  assert.equal(gauges.readDecompositionGauges({}), null);
  // ★ NOT AN ALL-ZERO GAUGE SET ★ a zero would be a confident
  // "nothing failed" for a daemon that never measured anything.
  assert.equal(gauges.readDecompositionGauges({ subTasksStarted: 3 }), null);
});

test("R420u: the gauges are read off the daemon's own keys", () => {
  const g = gauges.readDecompositionGauges(SNAPSHOT);
  assert.equal(g.ended, 12);
  assert.equal(g.failures, 3);
  assert.equal(g.skipped, 1);
  assert.equal(g.agents, 5);
  assert.equal(g.measured, 10);
  assert.equal(g.stepsMax, 9);
  assert.equal(g.replans, 4);
  assert.equal(g.replansMax, 2);
  assert.equal(g.failureRate, 0.25);
  assert.equal(g.stepsAvg, 4.6);
});

test("R420u: a ratio with no denominator is NOT measured", () => {
  // The daemon publishes 0.0 for a ratio whose denominator is 0. A
  // "0% failure rate" on a run that never split anything looks
  // measured and is invented.
  const g = gauges.readDecompositionGauges({
    subTasksEnded: 0,
    subTasksMeasured: 0,
    subTaskFailureRate: 0,
    subTaskStepsAvg: 0,
  });
  assert.equal(g.failureRate, null);
  assert.equal(g.stepsAvg, null);
  assert.match(gauges.formatDecompositionBlock(g).join("\n"), /failure rate\s+—/);
});

test("R420u: the chip names the scale, the failures and the agents", () => {
  const g = gauges.readDecompositionGauges(SNAPSHOT);
  assert.equal(gauges.formatDecompositionChip(g), "sub 12 ✗3 ag 5");
});

test("R420u: no chip when nothing was decomposed", () => {
  const g = gauges.readDecompositionGauges({ ...SNAPSHOT, subTasksEnded: 0 });
  assert.equal(gauges.formatDecompositionChip(g), "");
  assert.deepEqual(gauges.decompositionChipParts(g), []);
});

test("R420u: the chip omits the failures when there were none", () => {
  const g = gauges.readDecompositionGauges({ ...SNAPSHOT, subTaskFailures: 0 });
  assert.equal(gauges.formatDecompositionChip(g), "sub 12 ag 5");
});

test("R420u: the gauge block is readable", () => {
  const lines = gauges.formatDecompositionBlock(gauges.readDecompositionGauges(SNAPSHOT));
  const text = lines.join("\n");
  assert.match(text, /^decomposition$/m);
  assert.match(text, /sub-tasks\s+12/);
  assert.match(text, /failure rate\s+25%/);
  assert.match(text, /steps avg\s+4\.6/);
  assert.match(text, /agents spawned\s+5/);
});

test("R420u: ★ the renderers do NOT divide two counters themselves", () => {
  // The daemon computes the two ratios (MetricsCollector.snapshot). A
  // renderer that divided on its own could show a different failure
  // rate than the desktop for the very same run.
  for (const [name, src] of [
    ["decompositionGauges.ts", leaf],
    ["StatusBar.tsx", bar],
    ["line.ts", line],
  ]) {
    assert.doesNotMatch(src, /subTaskFailures\s*[*/]/, `${name} divides the failures`);
    assert.doesNotMatch(src, /subTaskStepsTotal\s*[*/]/, `${name} divides the step total`);
    assert.doesNotMatch(src, /subTasksEnded\s*[*/]/, `${name} divides the ended count`);
  }
  // and it DOES read the daemon's ratios
  assert.match(leaf, /subTaskFailureRate/);
  assert.match(leaf, /subTaskStepsAvg/);
});

test("R420u: the Ink status bar draws the chip", () => {
  assert.match(
    bar,
    /import\s*\{[^}]*decompositionChipParts[^}]*\}\s*from\s*"\.\.\/decompositionGauges\.js"/,
  );
  assert.match(bar, /decompositionChipParts\(state\.decomposition\)/);
  assert.match(bar, /chipText/);
});

test("R420u: the line-mode status line draws the SAME chip", () => {
  assert.match(line, /decompositionChipParts\(state\.decomposition\)/);
  // the line renderer has no width budget, so the chip goes in whole
  assert.match(
    line,
    /import\s*\{[^}]*decompositionChipParts[^}]*\}\s*from\s*"\.\/decompositionGauges\.js"/,
  );
});

test("R420u: the state carries the gauges", () => {
  assert.match(state, /decomposition:\s*DecompositionGauges\s*\|\s*null/);
  assert.match(state, /type:\s*"setDecomposition"/);
  assert.match(state, /case\s+"setDecomposition"/);
});

test("R420u: the TUI polls the daemon's snapshot", () => {
  assert.match(tui, /client\.request\("getMetrics"/);
  assert.match(tui, /readDecompositionGauges\(snap\)/);
  // ★ THE READABLE BLOCK ★ the raw key dump is the whole snapshot;
  // the block is the part a reader came for.
  assert.match(tui, /formatDecompositionBlock\(readDecompositionGauges\(m\)\)/);
});
