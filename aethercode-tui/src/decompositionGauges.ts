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
 * R420u (B28): THE DECOMPOSITION GAUGES — the numbers that say whether
 * the plan was any good.
 *
 * ★ WHY A LEAF MODULE ★ the Ink status bar and the line-mode status
 * line are TWO renderers, and the wire key names have to be spelled
 * once. A `.tsx` component cannot be imported by a Node gate script
 * (Lesson 1323), so the shape, the reader and the chip format live here
 * and both renderers ask this module. Two spellings of a wire key are
 * two keys that drift.
 *
 * ★ THE ARITHMETIC IS THE DAEMON'S ★ `subTaskFailureRate` and
 * `subTaskStepsAvg` are computed in `MetricsCollector.snapshot` — the
 * same place the counters themselves live. This module READS them; it
 * never divides two counters on its own. A gauge that two renderers
 * compute separately is a gauge the two renderers can disagree about.
 *
 * ★ "NOT MEASURED" IS NOT "ZERO" ★ the daemon publishes 0.0 for a ratio
 * whose denominator is 0 (the rule `errorRate` already uses). A run
 * that never split anything would therefore publish a "0% failure
 * rate" — which looks measured and is invented. The reader therefore
 * looks at the denominator it already has and reports `null` instead,
 * and both renderers print a dash.
 */

export interface DecompositionGauges {
  /** sub-tasks that reached a terminal status (completed / failed / skipped). */
  ended: number;
  /** of those, how many failed. */
  failures: number;
  /** of those, how many were skipped. */
  skipped: number;
  /** sub-agents the model ACTUALLY created — not the attempts. */
  agents: number;
  /** sub-tasks whose shape was measured — the denominator of the average. */
  measured: number;
  /** failures / finished sub-tasks — the daemon's division; null when nothing finished. */
  failureRate: number | null;
  /** steps per measured sub-task — the daemon's division; null when nothing was measured. */
  stepsAvg: number | null;
  /** the longest sub-task, in steps. */
  stepsMax: number;
  /** how often a sub-task had to be re-planned, summed over the sub-tasks. */
  replans: number;
  /** the worst single sub-task's re-plan count — the thrash detector. */
  replansMax: number;
}

/** How one piece of the chip is coloured. */
export type DecompositionTone = "dim" | "warn" | "err";

export interface DecompositionChipPart {
  /** the text as it appears in the bar. */
  text: string;
  /** the tone the renderer gives it. */
  tone: DecompositionTone;
}

/** Read a number out of the snapshot; `undefined` when it is not a number. */
function num(v: unknown): number | undefined {
  return typeof v === "number" && Number.isFinite(v) ? v : undefined;
}

/**
 * Read the gauges off a `getMetrics` snapshot.
 *
 * @param snapshot the raw RPC result
 * @returns the gauges, or `null` when the daemon does not publish them
 */
export function readDecompositionGauges(snapshot: unknown): DecompositionGauges | null {
  if (!snapshot || typeof snapshot !== "object") return null;
  const m = snapshot as Record<string, unknown>;
  const ended = num(m.subTasksEnded);
  // ★ NO COUNTERS, NO GAUGES ★ a daemon that does not publish
  // `subTasksEnded` does not publish the decomposition counters at all —
  // returning an all-zero gauge set there would draw a confident "0"
  // for a daemon that never measured anything.
  if (ended === undefined) return null;
  const measured = num(m.subTasksMeasured) ?? 0;
  const rate = num(m.subTaskFailureRate);
  const avg = num(m.subTaskStepsAvg);
  return {
    ended,
    failures: num(m.subTaskFailures) ?? 0,
    skipped: num(m.subTasksSkipped) ?? 0,
    agents: num(m.subAgentsSpawned) ?? 0,
    measured,
    failureRate: ended > 0 && rate !== undefined ? rate : null,
    stepsAvg: measured > 0 && avg !== undefined ? avg : null,
    stepsMax: num(m.subTaskStepsMax) ?? 0,
    replans: num(m.subTaskReplansTotal) ?? 0,
    replansMax: num(m.subTaskReplansMax) ?? 0,
  };
}

/**
 * THE CHIP — the one shape both renderers draw.
 *
 * ★ THE PARTS, NOT A STRING ★ the Ink bar colours the failure count
 * differently from the counts around it, and the line-mode renderer
 * cannot colour a fragment of a string. So the chip is a list of
 * parts, and each renderer decides how to paint it.
 */
export function decompositionChipParts(g: DecompositionGauges | null): DecompositionChipPart[] {
  if (!g || g.ended <= 0) return [];
  const parts: DecompositionChipPart[] = [{ text: `sub ${g.ended}`, tone: "dim" }];
  if (g.failures > 0) parts.push({ text: `✗${g.failures}`, tone: "err" });
  if (g.agents > 0) parts.push({ text: `ag ${g.agents}`, tone: "dim" });
  return parts;
}

/** The chip as one plain string (the line-mode renderer, and the gate). */
export function formatDecompositionChip(g: DecompositionGauges | null): string {
  return decompositionChipParts(g)
    .map((p) => p.text)
    .join(" ");
}

/**
 * The gauge block the `/metrics` view prints — the readable form of
 * the numbers, so nobody has to dig through the raw key dump to find
 * out how the plan went.
 */
export function formatDecompositionBlock(g: DecompositionGauges | null): string[] {
  if (!g) return [];
  const pct = (r: number | null): string => (r === null ? "—" : `${(r * 100).toFixed(0)}%`);
  const avg = (a: number | null): string => (a === null ? "—" : a.toFixed(1));
  // ★ THE COLUMN IS THE SNAPSHOT'S ★ the raw dump below the block
  // prints `  ` + the key padded to 18 + `  ` + the value, so the block
  // uses the same width — two different column widths in one view make
  // the reader hunt for the alignment.
  return [
    "decomposition",
    `  ${"sub-tasks".padEnd(18)}  ${g.ended}`,
    `  ${"failed".padEnd(18)}  ${g.failures}`,
    `  ${"failure rate".padEnd(18)}  ${pct(g.failureRate)}`,
    `  ${"skipped".padEnd(18)}  ${g.skipped}`,
    `  ${"agents spawned".padEnd(18)}  ${g.agents}`,
    `  ${"steps avg".padEnd(18)}  ${avg(g.stepsAvg)}`,
    `  ${"steps max".padEnd(18)}  ${g.stepsMax}`,
    `  ${"re-plans".padEnd(18)}  ${g.replans}`,
    `  ${"re-plans max".padEnd(18)}  ${g.replansMax}`,
  ];
}
