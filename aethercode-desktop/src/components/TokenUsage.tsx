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

import { useMemo } from 'react';
import { useStore } from '../store';
import { useSessionTokens } from '../rpc/queries';
import './TokenUsage.css';

function fmtNum(n?: number): string {
  if (n === undefined || n === null) return '—';
  if (n < 1000) return String(n);
  if (n < 1_000_000) return `${(n / 1000).toFixed(1)}k`;
  return `${(n / 1_000_000).toFixed(2)}M`;
}
function fmtCost(n?: number): string {
  if (n === undefined || n === null) return '—';
  if (n < 0.01) return `$${(n * 1000).toFixed(2)}m`;
  return `$${n.toFixed(4)}`;
}

/**
 * R420u (B28): a RATIO, as a percentage.
 *
 * ★ THE DENOMINATOR DECIDES, NOT THE NUMBER ★ the daemon publishes 0.0
 * for a ratio whose denominator is 0 — the same rule `errorRate` uses.
 * A run that never split anything would therefore publish a "0%
 * failure rate", which looks measured and is invented. So the panel
 * looks at the denominator it already has and says "—" instead.
 */
function fmtRate(rate?: number, denominator?: number): string {
  if (rate === undefined || rate === null) return '—';
  if (denominator === undefined || denominator === null || denominator <= 0) return '—';
  return `${(rate * 100).toFixed(0)}%`;
}

/**
 * R420u (B28): an AVERAGE, with the same denominator rule as
 * {@link fmtRate}. The division itself is the daemon's — this only
 * rounds what the daemon computed.
 */
function fmtAvg(avg?: number, denominator?: number): string {
  if (avg === undefined || avg === null) return '—';
  if (denominator === undefined || denominator === null || denominator <= 0) return '—';
  return avg.toFixed(1);
}

export interface TokenUsageProps {
  /** Optional session id. When provided, the panel polls
   *  the daemon's `session/tokens` RPC every 5 s for a
   *  fresh snapshot. When omitted, falls back to the
   *  Zustand store (the legacy R83 path). */
  sessionId?: string | null;
}

/**
 * Phase 5 (T-5-03): TokenUsage — wired to the daemon's
 * `session/tokens` RPC. The TanStack Query hook polls every 5 s
 * and the daemon's snapshot is the source of truth.
 *
 * ★ NO LIVE DELTA ★ there used to be a `usage` event
 * subscription that patched the counter between polls — the
 * daemon emits no such notification, so the subscription could
 * never fire. The polled snapshot is the real number; the
 * `costUsd` total is the canonical dollar figure.
 */
export function TokenUsage({ sessionId }: TokenUsageProps = {}) {
  const { metrics } = useStore();
  const tokensQ = useSessionTokens(sessionId ?? null);

  const polledIn = tokensQ.data?.input;
  const polledOut = tokensQ.data?.output;

  // Pick the freshest source: the polled RPC when we have one,
  // otherwise the Zustand store.
  const input = useMemo(() => {
    if (polledIn != null) return polledIn;
    if (sessionId == null) return metrics?.inputTokens;
    return polledIn;
  }, [polledIn, metrics?.inputTokens, sessionId]);
  const output = useMemo(() => {
    if (polledOut != null) return polledOut;
    if (sessionId == null) return metrics?.outputTokens;
    return polledOut;
  }, [polledOut, metrics?.outputTokens, sessionId]);
  const total = (input ?? 0) + (output ?? 0) || tokensQ.data?.total || metrics?.totalTokens;
  const cost = tokensQ.data?.costUsd ?? metrics?.costUsd;

  // ★ R420u (B28): THE DECOMPOSITION GAUGES ★
  //
  // "How much did we decompose" (sub-tasks, sub-agents) is the shape;
  // "was the decomposition any good" (failures, failure rate, how long
  // a sub-task ran, how often it had to be re-planned) is the quality.
  // The post's own line is that a shape is not an answer — so the panel
  // draws both halves.
  //
  // ★ THE SCOPE IS THE ENGINE'S ★ the daemon's metrics are cumulative
  // across sessions (the same scope as the "Tools" cell above), so the
  // section header says "engine" rather than pretending it is this
  // session's.
  const ended = metrics?.subTasksEnded;
  const failed = metrics?.subTaskFailures;
  const skipped = metrics?.subTasksSkipped;
  const measured = metrics?.subTasksMeasured;

  // ★ R452 (B53): THE COMPRESSION COUNTERS ★
  //
  // "How much was compressed" (L1-L5) and "was it any good"
  // (the fidelity score) are two halves of the same question, and the
  // daemon publishes both.  Before R452 nothing read either: the
  // operator could not see whether the transcript was being compressed
  // at all.
  //
  // ★ "NOT PUBLISHED" IS NOT "ZERO" ★ a daemon that does not publish
  // `l5Compacts` does not publish the compression counters at all, and a
  // panel that drew "0" there would be drawing a confident "nothing was
  // compressed" for a daemon that never measured anything.  So each
  // group has its own anchor key, and a missing anchor means "—".
  const l5 = metrics?.l5Compacts;
  const memCompactions = metrics?.memoryCompressions;
  const probes = metrics?.fidelityProbes;
  // ★ R469: THE MEMORY SIDE'S OWN GAUGE ★ its own anchor, its own score.
  // "Probes" / "Fidelity" below are the TRANSCRIPT side's (a model probe);
  // these two are the memory side's retention rate over identity tokens —
  // a different measurement, so it gets its own anchor and its own cells.
  const memProbes = metrics?.memoryFidelityProbes;

  return (
    <div className="token-usage">
      <div className="section-header">
        <span>Tokens</span>
        <span className="section-meta">{fmtCost(cost)}</span>
      </div>
      <div className="token-grid">
        <div className="token-cell"><div className="token-label">In</div><div className="token-value">{fmtNum(input)}</div></div>
        <div className="token-cell"><div className="token-label">Out</div><div className="token-value">{fmtNum(output)}</div></div>
        <div className="token-cell"><div className="token-label">Σ</div><div className="token-value">{fmtNum(total)}</div></div>
        <div className="token-cell"><div className="token-label">Tools</div><div className="token-value">{metrics?.totalToolCalls ?? '—'}</div></div>
      </div>
      {/* R420u (B28): the decomposition gauges. ★ THE SECTION IS ITS OWN
          GRID ★ the numbers below are not tokens and not money — they
          are the shape of the plan and its quality, and putting them
          under a header that says "Tokens" would make them look like
          another token counter. */}
      <div className="section-header">
        <span>Decomposition</span>
        <span className="section-meta">engine</span>
      </div>
      <div className="token-grid">
        <div className="token-cell"><div className="token-label">Sub-tasks</div><div className="token-value">{fmtNum(ended)}</div></div>
        <div className="token-cell"><div className="token-label">Failed</div><div className="token-value">{fmtNum(failed)}</div></div>
        <div className="token-cell"><div className="token-label">Skipped</div><div className="token-value">{fmtNum(skipped)}</div></div>
        <div className="token-cell"><div className="token-label">Agents</div><div className="token-value">{fmtNum(metrics?.subAgentsSpawned)}</div></div>
        <div className="token-cell"><div className="token-label">Fail rate</div><div className="token-value">{fmtRate(metrics?.subTaskFailureRate, ended)}</div></div>
        <div className="token-cell"><div className="token-label">Steps avg</div><div className="token-value">{fmtAvg(metrics?.subTaskStepsAvg, measured)}</div></div>
        <div className="token-cell"><div className="token-label">Steps max</div><div className="token-value">{fmtNum(metrics?.subTaskStepsMax)}</div></div>
        <div className="token-cell"><div className="token-label">Replan max</div><div className="token-value">{fmtNum(metrics?.subTaskReplansMax)}</div></div>
      </div>
      {/* R452 (B53): the compression counters. ★ ITS OWN SECTION ★ the
          numbers below are not tokens and not money — they say whether
          the transcript was compressed and whether the compression kept
          what mattered, and putting them under a header that says
          "Tokens" would make them look like another token counter. */}
      <div className="section-header">
        <span>Compression</span>
        <span className="section-meta">engine</span>
      </div>
      <div className="token-grid">
        <div className="token-cell"><div className="token-label">L1 offloads</div><div className="token-value">{l5 === undefined ? '—' : fmtNum(metrics?.l1Offloads)}</div></div>
        <div className="token-cell"><div className="token-label">L1 saved</div><div className="token-value">{l5 === undefined ? '—' : fmtNum(metrics?.l1CharsSaved)}</div></div>
        <div className="token-cell"><div className="token-label">L2 microcompact</div><div className="token-value">{l5 === undefined ? '—' : fmtNum(metrics?.l2Microcompacted)}</div></div>
        <div className="token-cell"><div className="token-label">L2 saved</div><div className="token-value">{l5 === undefined ? '—' : fmtNum(metrics?.l2CharsSaved)}</div></div>
        <div className="token-cell"><div className="token-label">L3 calls</div><div className="token-value">{l5 === undefined ? '—' : fmtNum(metrics?.l3DedupHits)}</div></div>
        <div className="token-cell"><div className="token-label">L3 results</div><div className="token-value">{l5 === undefined ? '—' : fmtNum(metrics?.l3TranscriptDedupHits)}</div></div>
        <div className="token-cell"><div className="token-label">L4 strips</div><div className="token-value">{l5 === undefined ? '—' : fmtNum(metrics?.l4Strips)}</div></div>
        <div className="token-cell"><div className="token-label">L4 dropped</div><div className="token-value">{l5 === undefined ? '—' : fmtNum(metrics?.l4Dropped)}</div></div>
        <div className="token-cell"><div className="token-label">Summaries</div><div className="token-value">{l5 === undefined ? '—' : fmtNum(l5)}</div></div>
        <div className="token-cell"><div className="token-label">L5 tokens</div><div className="token-value">{l5 === undefined ? '—' : fmtNum(metrics?.lastCompactionTokens)}</div></div>
        <div className="token-cell"><div className="token-label">Failures</div><div className="token-value">{l5 === undefined ? '—' : fmtNum(metrics?.compactFailures)}</div></div>
        <div className="token-cell"><div className="token-label">Anchors</div><div className="token-value">{l5 === undefined ? '—' : fmtNum(metrics?.anchorInjections)}</div></div>
        <div className="token-cell"><div className="token-label">Mem compacts</div><div className="token-value">{memCompactions === undefined ? '—' : fmtNum(memCompactions)}</div></div>
        <div className="token-cell"><div className="token-label">Mem summaries</div><div className="token-value">{memCompactions === undefined ? '—' : fmtNum(metrics?.memoryModelSummaries)}</div></div>
        <div className="token-cell"><div className="token-label">Mem tag-only</div><div className="token-value">{memCompactions === undefined ? '—' : fmtNum(metrics?.memoryTagOnlyFallbacks)}</div></div>
        <div className="token-cell"><div className="token-label">Probes</div><div className="token-value">{probes === undefined || probes <= 0 ? '—' : fmtNum(probes)}</div></div>
        <div className="token-cell"><div className="token-label">Fidelity</div><div className="token-value">{probes === undefined || probes <= 0 ? '—' : (metrics?.lastFidelityScore ?? 0).toFixed(2)}</div></div>
        <div className="token-cell"><div className="token-label">Mem probes</div><div className="token-value">{memProbes === undefined || memProbes <= 0 ? '—' : fmtNum(memProbes)}</div></div>
        <div className="token-cell"><div className="token-label">Mem fidelity</div><div className="token-value">{memProbes === undefined || memProbes <= 0 ? '—' : (metrics?.lastMemoryFidelityScore ?? 0).toFixed(2)}</div></div>
      </div>
    </div>
  );
}
