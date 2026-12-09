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

// R492: the PERMISSION trail, on screen.
//
// ★ WHY THIS VIEW EXISTS ★ the daemon writes a row for every tool call
// it rules on, and until R492 nothing in the product read them back.
// So the question the blog asked -- "which high-risk calls did this
// project approve last week?" -- could only be answered by hand, with a
// text editor.  The query path is the `permission/audit` RPC; this is
// where a person reads its answer.
//
// ★ WHAT THE ROWS SAY ★ the decision, who made it, the risk the call
// was classified as, and the SCOPE the answer remembered at.  That
// last one is the half that says whether the permission is standing
// or a one-off -- and it is the half an auditor needs.

import { usePermissionAudit } from '../../rpc/queries';

/** ★ THE WORDS FOR A SCOPE ★ the daemon's vocabulary -- a decision
 *  that remembered nothing is not "unknown", it is a ONE-OFF. */
function scopeText(scope: string | null | undefined): string {
  if (!scope) return 'one-off';
  return scope;
}

/** ★ THE WORDS FOR A RISK ★ null means nothing classified the call
 *  (the policy's own rule decisions), which is not the same as
 *  "low risk". */
function riskText(risk: string | null | undefined): string {
  if (!risk) return '—';
  return risk;
}

export function AuditTrail() {
  const audit = usePermissionAudit({ limit: 50 });
  const entries = audit.data?.entries ?? [];
  const note = audit.data?.note;

  return (
    <section className="settings-audit" data-testid="settings-audit">
      <h2>Permission audit trail</h2>
      {audit.isLoading ? <p data-testid="audit-loading">Loading…</p> : null}
      {note ? (
        <p data-testid="audit-note">{note}</p>
      ) : null}
      {!note && !audit.isLoading && entries.length === 0 ? (
        <p data-testid="audit-empty">No permission decisions recorded yet.</p>
      ) : null}
      {entries.length > 0 ? (
        <ul className="settings-grants" data-testid="audit-list">
          {entries.map((e, i) => (
            <li
              className="settings-grant-row"
              data-testid={`audit-row-${i}`}
              key={`${e.ts}-${i}`}
              title={e.reason ?? ''}
            >
              <span className={`grant-decision ${e.decision === 'deny' ? 'grant-deny' : 'grant-allow'}`}>
                {e.decision}
              </span>
              <span className="grant-category">{e.tool}</span>
              <span className="grant-scope">{riskText(e.risk)}</span>
              <span className="grant-scope">{scopeText(e.scope)}</span>
              <span className="grant-pattern">{e.actor}</span>
            </li>
          ))}
        </ul>
      ) : null}
    </section>
  );
}
