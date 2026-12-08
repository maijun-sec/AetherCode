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
 * R452 (B53): THE COMPRESSION COUNTERS — how much was compressed, and
 * whether it kept what mattered.
 *
 * ★ WHY THIS MODULE EXISTS ★ the daemon has published the compression
 * counters since R718 and **not one renderer read them**. The `/metrics`
 * view printed the whole snapshot as a raw key dump, so the operator saw
 * `l5Compacts  0` — a number with no meaning attached to it — and
 * `MetricsCollector`'s own comment promised a UI ("L1 offload saved 12K
 * chars" / "L4 stripped 200 oldest" / "L5 summarised at 140K tokens")
 * that no renderer ever drew.
 *
 * ★ WHY A LEAF MODULE ★ same reason as `decompositionGauges`: the wire
 * key names have to be spelled once, and a `.tsx` component cannot be
 * imported by a Node gate script, so the reader and the formatter live
 * here and both renderers ask this module. Two spellings of a wire key
 * are two keys that drift.
 *
 * ★ "NOT MEASURED" IS NOT "ZERO" ★ the daemon publishes 0 for a counter
 * it never moved, and it publishes nothing at all for a counter it does
 * not have. So each group carries its own anchor key: a daemon that does
 * not publish `l5Compacts` does not publish the transcript counters at
 * all, and this module says so by handing back `null` for that group —
 * it never invents a confident "0 compressions".
 *
 * ★ THE ARITHMETIC IS NOT HERE ★ everything this module prints is a
 * counter the daemon already published. The only derived number is the
 * fidelity score, and the daemon publishes that one too (already divided
 * out of its thousandths) — this module never divides two counters on
 * its own.
 */

/** The transcript pipeline's own counters (L1-L5 plus the session anchor). */
export interface TranscriptCompression {
  /** tool results offloaded to disk */
  l1Offloads: number;
  /** characters saved by the L1 offload */
  l1CharsSaved: number;
  /** messages microcompacted */
  l2Microcompacted: number;
  /** characters saved by the L2 microcompact */
  l2CharsSaved: number;
  /** repeated tool CALLS deduped at the executor */
  l3DedupHits: number;
  /** duplicate tool RESULTS collapsed inside the transcript */
  l3TranscriptDedupHits: number;
  /** strip-oldest rescues */
  l4Strips: number;
  /** messages dropped by L4 */
  l4Dropped: number;
  /** LLM-driven summarisations that actually ran */
  l5Compacts: number;
  /** input tokens the last summarisation consumed */
  lastCompactionTokens: number;
  /** consecutive summarisation failures (the circuit breaker) */
  compactFailures: number;
  /** session-anchor messages the engine injected */
  anchorInjections: number;
}

/** The memory side's own counters (R420r / B23). */
export interface MemoryCompression {
  /** how many times the memory side compressed */
  compressions: number;
  /** of those, how many produced a MODEL summary */
  modelSummaries: number;
  /** of those, how many fell back to the tag-only placeholder line */
  tagOnlyFallbacks: number;
}

/** The second-level gauge: did the compression keep what mattered (R419q / B6). */
export interface FidelityGauge {
  /** how many fidelity probes ran — the count of MEASUREMENTS */
  probes: number;
  /** the last probe's score, 0..1; null when no probe ran */
  score: number | null;
}

/**
 * R469: the MEMORY side's own fidelity gauge.
 *
 * ★ A DIFFERENT MEASUREMENT FROM `FidelityGauge` ★ that one is the
 * transcript side's MODEL probe (it masks the original turns, asks a
 * model to rebuild them from the summary, and scores the
 * reconstruction). This one is the memory side's retention rate over the
 * compressed block's IDENTITY tokens — deterministic, no model call,
 * measured on every memory-side compression. So it gets its own anchor,
 * its own group and its own rows; reading one and calling it the other
 * would answer a different question than the reader thinks.
 */
export interface MemoryFidelityGauge {
  /** how many memory-side compressions were fidelity-MEASURED */
  probes: number;
  /** the last measured score, 0..1; null when nothing was measured */
  score: number | null;
}

export interface CompressionMetrics {
  /** null when the daemon does not publish the transcript counters */
  transcript: TranscriptCompression | null;
  /** null when the daemon does not publish the memory-side counters */
  memory: MemoryCompression | null;
  /** null when the daemon does not publish the fidelity gauges */
  fidelity: FidelityGauge | null;
  /** null when the daemon does not publish the memory-side fidelity gauge */
  memoryFidelity: MemoryFidelityGauge | null;
}

/**
 * THE WIRE KEYS THIS MODULE READS — one list, so the gate can check it
 * against the daemon and against the public-surface manifest.
 *
 * ★ THE LIST IS THE MODULE'S CONTRACT ★ the gate asks "is every published
 * compression counter read by a renderer?" — and the way it can answer
 * is by looking at this list. A key that is added here but not published
 * is a key the block would draw as a dash forever.
 */
export const COMPRESSION_KEYS = [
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
] as const;

/** Read a number out of the snapshot; `undefined` when it is not a number. */
function num(v: unknown): number | undefined {
  return typeof v === "number" && Number.isFinite(v) ? v : undefined;
}

/**
 * Read the compression counters off a `getMetrics` snapshot.
 *
 * @param snapshot the raw RPC result
 * @returns the three groups, each `null` when its daemon side does not
 *          publish it; `null` overall when the daemon publishes none of
 *          them (a daemon too old to have the counters at all)
 */
export function readCompressionMetrics(snapshot: unknown): CompressionMetrics | null {
  if (!snapshot || typeof snapshot !== "object") return null;
  const m = snapshot as Record<string, unknown>;

  // ★ THE ANCHORS ★ each group is null when its anchor key is absent.
  const l5 = num(m.l5Compacts);
  const mem = num(m.memoryCompressions);
  const probes = num(m.fidelityProbes);
  const memProbes = num(m.memoryFidelityProbes);

  if (l5 === undefined && mem === undefined && probes === undefined && memProbes === undefined) {
    return null;
  }

  return {
    transcript:
      l5 === undefined
        ? null
        : {
            l1Offloads: num(m.l1Offloads) ?? 0,
            l1CharsSaved: num(m.l1CharsSaved) ?? 0,
            l2Microcompacted: num(m.l2Microcompacted) ?? 0,
            l2CharsSaved: num(m.l2CharsSaved) ?? 0,
            l3DedupHits: num(m.l3DedupHits) ?? 0,
            l3TranscriptDedupHits: num(m.l3TranscriptDedupHits) ?? 0,
            l4Strips: num(m.l4Strips) ?? 0,
            l4Dropped: num(m.l4Dropped) ?? 0,
            l5Compacts: l5,
            lastCompactionTokens: num(m.lastCompactionTokens) ?? 0,
            compactFailures: num(m.compactFailures) ?? 0,
            anchorInjections: num(m.anchorInjections) ?? 0,
          },
    memory:
      mem === undefined
        ? null
        : {
            compressions: mem,
            modelSummaries: num(m.memoryModelSummaries) ?? 0,
            tagOnlyFallbacks: num(m.memoryTagOnlyFallbacks) ?? 0,
          },
    fidelity:
      probes === undefined
        ? null
        : {
            probes,
            // ★ NO PROBE, NO SCORE ★ the daemon publishes 0.0 when the
            // denominator is 0 — so "no probe ran" and "the score was
            // zero" look identical, and only the counter tells them apart.
            score: probes > 0 ? (num(m.lastFidelityScore) ?? null) : null,
          },
    // ★ R469: THE MEMORY SIDE'S OWN GAUGE ★ its own anchor, so a daemon
    // that publishes the transcript gauge but not the memory one does not
    // get a confident "0.00" for a measurement that never ran.
    memoryFidelity:
      memProbes === undefined
        ? null
        : {
            probes: memProbes,
            score: memProbes > 0 ? (num(m.lastMemoryFidelityScore) ?? null) : null,
          },
  };
}

/** A character count as a short human string ("12.0k"). */
function chars(n: number): string {
  if (n < 1000) return String(n);
  if (n < 1_000_000) return `${(n / 1000).toFixed(1)}k`;
  return `${(n / 1_000_000).toFixed(2)}M`;
}

/**
 * THE BLOCK — the readable form of the numbers, so nobody has to dig
 * through the raw key dump to find out whether compression happened.
 *
 * ★ THE COLUMN IS THE SNAPSHOT'S ★ the raw dump prints `  ` + the key
 * padded to 18 + `  ` + the value, so the block uses the same width.
 */
export function formatCompressionBlock(m: CompressionMetrics | null): string[] {
  if (!m) return [];
  const out: string[] = ["compression"];
  const row = (label: string, value: string | number): void => {
    out.push(`  ${label.padEnd(18)}  ${value}`);
  };

  if (m.transcript) {
    const t = m.transcript;
    row("L1 offloads", t.l1Offloads);
    row("L1 saved", `${chars(t.l1CharsSaved)} chars`);
    row("L2 microcompact", t.l2Microcompacted);
    row("L2 saved", `${chars(t.l2CharsSaved)} chars`);
    row("L3 dedup calls", t.l3DedupHits);
    row("L3 dedup results", t.l3TranscriptDedupHits);
    row("L4 strips", t.l4Strips);
    row("L4 dropped", t.l4Dropped);
    row("L5 summarisations", t.l5Compacts);
    row("L5 input tokens", t.lastCompactionTokens);
    row("compact failures", t.compactFailures);
    row("anchors", t.anchorInjections);
  }
  if (m.memory) {
    row("memory compressions", m.memory.compressions);
    row("memory summaries", m.memory.modelSummaries);
    row("memory tag-only", m.memory.tagOnlyFallbacks);
  }
  if (m.fidelity) {
    row("fidelity probes", m.fidelity.probes);
    row("fidelity score", m.fidelity.score === null ? "—" : m.fidelity.score.toFixed(2));
  }
  if (m.memoryFidelity) {
    row("memory probes", m.memoryFidelity.probes);
    row(
      "memory fidelity",
      m.memoryFidelity.score === null ? "—" : m.memoryFidelity.score.toFixed(2),
    );
  }
  return out;
}
