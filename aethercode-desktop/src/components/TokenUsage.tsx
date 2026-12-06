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
    </div>
  );
}
