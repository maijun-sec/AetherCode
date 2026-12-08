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

// R452 (B53) -- THE COMPRESSION COUNTERS MUST HAVE A READER.
//
// ## The defect this gate was born from
//
// The daemon published the compression counters since R718 and NOT ONE
// renderer read them.  `/metrics` printed the whole snapshot as a raw
// key dump, so the operator saw "l5Compacts  0" -- a number with no
// meaning attached to it -- and `MetricsCollector`'s own comment promised
// a "transcript compression events" log ("L1 offload saved 12K chars" /
// "L4 stripped 200 oldest" / "L5 summarised at 140K tokens") that no
// renderer ever drew.
//
// A counter nobody reads is a number nobody can act on.
//
// ## The rule
//
// The leaf module `src/compressionMetrics.ts` reads the nineteen
// compression keys, and it says "not published" (null) rather than "zero"
// when the daemon does not publish them.  This gate runs the REAL module
// -- compiled out of `src/`, not re-implemented here -- so a test of a
// copy cannot pass while the product's reader is broken.
//
// ## The other half
//
// The Python gate `scripts/check-compression-metric-readers.py` asks the
// same question from the other side: is every published compression
// counter read by a renderer?  This file asks whether the reader reads
// what it claims to.

import { test } from "node:test";
import assert from "node:assert/strict";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { loadTsModule } from "./load-ts-module.mjs";

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, "..", "..");

const mod = await loadTsModule(root, "src/compressionMetrics.ts");
const { readCompressionMetrics, formatCompressionBlock, COMPRESSION_KEYS } = mod;

/** A snapshot with nothing but the decompression gauges -- an old daemon. */
const noCompression = {
  turnsStarted: 3,
  inputTokens: 1200,
  outputTokens: 340,
  subTasksStarted: 2,
};

/** A daemon that publishes everything, with a real compression story. */
const full = {
  ...noCompression,
  l1Offloads: 4,
  l1CharsSaved: 12000,
  l2Microcompacted: 2,
  l2CharsSaved: 800,
  l3DedupHits: 1,
  l3TranscriptDedupHits: 3,
  l4Strips: 5,
  l4Dropped: 41,
  l5Compacts: 7,
  lastCompactionTokens: 3532,
  compactFailures: 0,
  anchorInjections: 2,
  memoryCompressions: 3,
  memoryModelSummaries: 1,
  memoryTagOnlyFallbacks: 2,
  fidelityProbes: 2,
  lastFidelityScore: 0.61,
  memoryFidelityProbes: 3,
  lastMemoryFidelityScore: 0.42,
};

test("the module reads exactly the nineteen compression keys", () => {
  assert.equal(COMPRESSION_KEYS.length, 19);
  const expected = [
    "l1Offloads",
    "l1CharsSaved",
    "l2Microcompacted",
    "l2CharsSaved",
    "l3DedupHits",
    "l3TranscriptDedupHits",
    "l4Strips",
    "l4Dropped",
    "l5Compacts",
    "lastCompactionTokens",
    "compactFailures",
    "anchorInjections",
    "memoryCompressions",
    "memoryModelSummaries",
    "memoryTagOnlyFallbacks",
    "fidelityProbes",
    "lastFidelityScore",
    "memoryFidelityProbes",
    "lastMemoryFidelityScore",
  ];
  assert.deepEqual([...COMPRESSION_KEYS].sort(), expected.sort());
  // no duplicates -- a repeated key would make the count a lie
  assert.equal(new Set(COMPRESSION_KEYS).size, COMPRESSION_KEYS.length);
});

test("a daemon that publishes no compression counters yields nothing at all", () => {
  const m = readCompressionMetrics(noCompression);
  assert.equal(m, null, "a daemon without the counters must not produce a block");
  assert.deepEqual(formatCompressionBlock(m), []);
});

test("a daemon that publishes the counters yields all four groups", () => {
  const m = readCompressionMetrics(full);
  assert.ok(m, "the reader must return the metrics");
  assert.equal(m.transcript.l5Compacts, 7);
  assert.equal(m.transcript.l4Dropped, 41);
  assert.equal(m.transcript.anchorInjections, 2);
  assert.equal(m.memory.compressions, 3);
  assert.equal(m.memory.modelSummaries, 1);
  assert.equal(m.memory.tagOnlyFallbacks, 2);
  assert.equal(m.fidelity.probes, 2);
  assert.equal(m.fidelity.score, 0.61);
  // ★ R469: THE MEMORY SIDE'S OWN GAUGE ★ a different measurement from
  // the transcript side's, so it has its own group and its own numbers.
  assert.equal(m.memoryFidelity.probes, 3);
  assert.equal(m.memoryFidelity.score, 0.42);
});

test("★ THE TWO SIDES ARE NOT THE SAME MEASUREMENT ★", () => {
  // The transcript gauge is a MODEL probe; the memory gauge is a
  // deterministic retention rate.  A reader that swapped them would
  // answer a question nobody asked.
  const m = readCompressionMetrics(full);
  assert.notEqual(m.fidelity.probes, m.memoryFidelity.probes);
  assert.notEqual(m.fidelity.score, m.memoryFidelity.score);
  // ★ and the memory gauge must not be derived from the transcript one ★
  const swapped = readCompressionMetrics({
    ...full,
    fidelityProbes: 0,
    lastFidelityScore: 0,
  });
  assert.equal(swapped.fidelity.score, null, "no transcript probe, no transcript score");
  assert.equal(
    swapped.memoryFidelity.score,
    0.42,
    "the memory gauge must survive a transcript gauge that never ran",
  );
});

test("★ NOT MEASURED IS NOT ZERO ★ a missing anchor means the daemon has no such counter", () => {
  // ★ ONE anchor missing: the OTHER groups are still published, so the
  //   reader must hand back an object whose missing group is null -- NOT
  //   a set of zeros for that group.
  const partial = { ...full };
  delete partial.l5Compacts;
  const m = readCompressionMetrics(partial);
  assert.ok(m, "the other two groups are published, so the reader must return them");
  assert.equal(m.transcript, null, "the transcript group must be null, not zeros");
  assert.equal(m.memory.compressions, 3, "the memory group is still readable");
  assert.equal(m.fidelity.probes, 2, "the fidelity group is still readable");
  // ★ and the block must not draw a confident "0 summarisations"
  const lines = formatCompressionBlock(m);
  assert.ok(
    !lines.some((l) => /summaris/i.test(l)),
    "the block must not draw a summarisation count for a daemon that publishes none",
  );
  assert.ok(
    lines.some((l) => /memory compressions/i.test(l)),
    "the groups that ARE published must still be drawn",
  );

  // ★ ALL FOUR anchors missing: the daemon has no compression counters
  //   at all -- so there is nothing to draw, and the reader says so by
  //   handing back null rather than an empty block of zeros.
  const none = { ...full };
  delete none.l5Compacts;
  delete none.memoryCompressions;
  delete none.fidelityProbes;
  delete none.memoryFidelityProbes;
  assert.equal(readCompressionMetrics(none), null);
  assert.deepEqual(formatCompressionBlock(readCompressionMetrics(none)), []);
});

test("a probe count of zero means no score -- the daemon publishes 0.0 for both", () => {
  const m = readCompressionMetrics({ ...full, fidelityProbes: 0, lastFidelityScore: 0 });
  assert.equal(m.fidelity.probes, 0);
  assert.equal(m.fidelity.score, null, "no probe ran, so there is no score to report");

  // ★ R469: the memory side's gauge obeys the same rule ★ and it has its
  // OWN anchor -- a daemon that publishes the transcript gauge but not the
  // memory one must not draw a confident "0.00".
  const memZero = readCompressionMetrics({
    ...full,
    memoryFidelityProbes: 0,
    lastMemoryFidelityScore: 0,
  });
  assert.equal(memZero.memoryFidelity.probes, 0);
  assert.equal(memZero.memoryFidelity.score, null);

  const memMissing = { ...full };
  delete memMissing.memoryFidelityProbes;
  const m2 = readCompressionMetrics(memMissing);
  assert.equal(m2.memoryFidelity, null, "a missing anchor is null, not zeros");
});

test("the block is the readable form -- the labels a reader needs", () => {
  const lines = formatCompressionBlock(readCompressionMetrics(full));
  const text = lines.join("\n");
  assert.ok(lines[0] === "compression", "the block starts with its own heading");
  for (const label of [
    "L1 offloads",
    "L1 saved",
    "L2 microcompact",
    "L3 dedup calls",
    "L3 dedup results",
    "L4 strips",
    "L4 dropped",
    "L5 summarisations",
    "compact failures",
    "anchors",
    "memory compressions",
    "memory summaries",
    "memory tag-only",
    "fidelity probes",
    "fidelity score",
    "memory probes",
    "memory fidelity",
  ]) {
    assert.ok(text.includes(label), "the block must carry the label: " + label);
  }
  // ★ the numbers are in there, not just the labels
  assert.ok(text.includes("3532"), "the L5 input-token count must be drawn");
  assert.ok(text.includes("0.61"), "the fidelity score must be drawn");
  assert.ok(text.includes("0.42"), "the memory side's fidelity score must be drawn");
});
