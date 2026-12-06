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
    </div>
  );
}
