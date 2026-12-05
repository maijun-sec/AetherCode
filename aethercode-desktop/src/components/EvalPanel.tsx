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
 * R697 → R419w: the eval panel — it now shows what THIS daemon measured.
 *
 * <p>★ WHAT WAS WRONG ★ the panel had two defects that made it
 * unusable everywhere except one developer's machine:
 *
 * <ol>
 *   <li><b>It read a hard-coded path off the disk</b> —
 *       `D:/research/ai-agent-eval/results/full_real_daemon_v2.json`
 *       and `.../latest.json`. On any other machine both reads
 *       fail ⇒ the panel always showed "No baseline result found",
 *       and the error message told the user to run a harness that
 *       lives outside the repository.</li>
 *   <li><b>It kept its own copy of the category weights and its own
 *       copy of the floors</b> — with a <i>different number for
 *       every category</i> (its weights did not even sum to 1: they
 *       summed to 0.96), and it decided the deployment gate ITSELF
 *       from those numbers. So the panel could show "PASS" while the
 *       daemon's own gate said "blocked", or the other way round.</li>
 * </ol>
 *
 * <p>⇒ Now the panel asks the daemon: the catalog comes from
 * `eval.listCategories` (the same list the score is computed from —
 * `core.eval.EvalCategories`) and the numbers come from
 * `eval.lastReport` (the aggregate of the eval runs THIS daemon
 * did). The **gate verdict is the daemon's own** — a renderer never
 * decides on its own whether a run failed (Lesson 1225); the
 * per-category floor shown here is reference data, not a second
 * gate.
 *
 * <p>⇒ The "P50 / P95" tile is gone: the report carries an
 * <i>average</i> latency per category and no percentile at all, and
 * the old tile filled "P50" with the average. A label that lies
 * about the number under it is worse than no tile.
 */
import { useEffect, useState } from 'react';
import { rpc, type EvalCategoryInfo, type EvalReportInfo } from '../lib/methods';
import './EvalPanel.css';

export interface EvalPanelProps {
  /** kept for the standalone/overlay use; the tab use ignores it. */
  onClose?: () => void;
}

export function EvalPanel({ onClose }: EvalPanelProps = {}) {
  const [catalog, setCatalog] = useState<EvalCategoryInfo[]>([]);
  const [report, setReport] = useState<Partial<EvalReportInfo> | null>(null);
  const [runCount, setRunCount] = useState(0);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    let cancelled = false;
    (async () => {
      try {
        const [cats, last] = await Promise.all([
          rpc.evalListCategories(),
          rpc.evalLastReport(),
        ]);
        if (cancelled) return;
        setCatalog(cats.categories ?? []);
        setReport(last.report ?? null);
        setRunCount(last.count ?? 0);
        if (!cats.ok) {
          setError('the daemon did not serve the category catalog');
        }
      } catch (e: any) {
        if (!cancelled) setError(e?.message ?? String(e));
      } finally {
        if (!cancelled) setLoading(false);
      }
    })();
    return () => { cancelled = true; };
  }, []);

  const byCategory = report?.byCategory ?? {};
  const gate = report?.deploymentGate;
  const catById: Record<string, EvalCategoryInfo> = {};
  for (const c of catalog) catById[c.id] = c;

  // ★ THE VERDICT IS THE DAEMON'S ★ not a verdict this panel
  // computed from its own table.
  const deployable = gate?.deployable ?? false;
  const blocker = gate?.blocker ?? null;

  // measured pass^k — the report's own number, keyed "k1", "k2", …
  const passKAll = report?.passAtKAllMeasured ?? {};
  const passKKeys = Object.keys(passKAll).sort();

  const measured = Object.keys(byCategory).length;

  return (
    <div className="eval-panel-overlay" data-testid="eval-panel">
      <div className="eval-panel">
        <header className="eval-panel-header">
          <h2>Eval · 本 daemon 的评测</h2>
          {onClose && (
            <button className="eval-close" onClick={onClose} aria-label="Close">×</button>
          )}
        </header>

        {loading && <p className="eval-loading">Loading eval report…</p>}

        {error && (
          <div className="eval-error">
            <strong>Eval report unavailable</strong>
            <pre>{error}</pre>
          </div>
        )}

        {!loading && !error && runCount === 0 && (
          <div className="eval-empty">
            <p>这个 daemon 还没跑过评测（0 次运行）。</p>
            <p className="eval-hint">
              ★ 「没有运行」不是「分数为 0」★ 面板不会在没有数据时编一个分数出来。
            </p>
          </div>
        )}

        {!loading && runCount > 0 && (
          <>
            <div className="eval-totals">
              <div><label>Total score</label><span>{(report?.totalScore ?? 0).toFixed(2)}</span></div>
              <div><label>Runs</label><span>{runCount}</span></div>
              <div><label>Categories</label><span>{measured}</span></div>
              <div>
                <label>pass^k (measured)</label>
                <span>
                  {passKKeys.length === 0
                    ? '—'
                    : passKKeys.map((k) => `${k.slice(1)}:${passKAll[k].toFixed(2)}`).join('  ')}
                </span>
              </div>
            </div>

            <div className={`eval-gate ${deployable ? 'pass' : 'fail'}`}>
              {deployable ? '✓ Deployment gate: PASS（daemon 的判定）' : '✗ Deployment gate: FAIL（daemon 的判定）'}
              {blocker && <span className="eval-blocker"> — {blocker}</span>}
            </div>

            <table className="eval-cats">
              <thead>
                <tr>
                  <th>Cat</th>
                  <th>Score</th>
                  <th>Floor</th>
                  <th>Pass</th>
                  <th>Weight</th>
                  <th>Avg latency</th>
                  <th>Avg cost</th>
                </tr>
              </thead>
              <tbody>
                {Object.entries(byCategory)
                  .sort(([a], [b]) => a.localeCompare(b))
                  .map(([cat, s]) => {
                    const info = catById[cat];
                    const floor = info?.hardFloor ?? 0;
                    const hit = s.score >= floor;
                    return (
                      <tr key={cat} className={hit ? 'gate-pass' : 'gate-fail'}>
                        <td title={info?.description ?? ''}>{cat}</td>
                        <td>{s.score.toFixed(2)}</td>
                        <td>{floor.toFixed(2)} {hit ? '✓' : '✗'}</td>
                        <td>{Math.round(s.passRate * s.n)}/{s.n} ({(s.passRate * 100).toFixed(0)}%)</td>
                        <td>{((info?.weight ?? 0) * 100).toFixed(0)}%</td>
                        <td>{Math.round(s.avgLatencyMs / 1000)}s</td>
                        <td>${s.avgCostUsd.toFixed(3)}</td>
                      </tr>
                    );
                  })}
              </tbody>
            </table>

            <footer className="eval-footer">
              <div className="eval-hint">
                ★ 权重与下限来自 daemon 的分类目录（<code>core.eval.EvalCategories</code>），
                闸门判定也是 daemon 的 —— 面板不自己算。
              </div>
            </footer>
          </>
        )}
      </div>
    </div>
  );
}
