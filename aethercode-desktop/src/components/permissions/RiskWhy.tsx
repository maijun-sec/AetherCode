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
 * R444 — WHY the daemon is asking.
 *
 * <p>The daemon has carried a rule table since T-233/T-234: it knows which
 * rules fired for a call and which categories they emit. Until R444 that
 * knowledge never left the daemon — the permission payload carried only
 * {@code riskLevel}, so the user was told "high" and never told WHICH rule
 * made it high.
 *
 * <p>★ THREE STATES, NOT TWO ★ the daemon publishes the fields only when it
 * classified the call, and an EMPTY list is an answer of its own:
 *
 * <ul>
 *   <li>{@code matchedRules} absent → nobody classified this call (or the
 *       daemon predates R444) → there is nothing to explain, and this
 *       component renders NOTHING;</li>
 *   <li>{@code matchedRules} present and empty → the table ran and no rule
 *       fired → "no specific rule matched" is the answer;</li>
 *   <li>{@code matchedRules} present and non-empty → the rules that fired.</li>
 * </ul>
 *
 * <p>Collapsing the last two is the bug this component exists to prevent: a
 * renderer that cannot tell them apart either invents an explanation or shows
 * nothing at all for a call that WAS classified.
 *
 * <p>★ ONE COMPONENT, TWO SURFACES ★ the chat banner and the right-panel
 * list both ask the user the same question, so the DECISION of what to show
 * lives here once. Only the WORDS are per-surface — the chat banner speaks
 * Chinese and the right panel speaks English, and neither should force the
 * other to change.
 */

import './RiskWhy.css';

export interface RiskWhyFields {
  /** the categories the matched rules emitted. */
  categories?: string[];
  /**
   * the ids of the rules that fired. ABSENT means "not classified" —
   * see the class comment.
   */
  matchedRules?: string[];
}

export interface RiskWhyLabels {
  /** the label of the line itself. */
  why: string;
  /** what to say when the daemon classified the call and no rule fired. */
  noRule: string;
  /** the label of the category list. */
  categories: string;
}

/** The wording used by surfaces that do not pass their own. */
export const DEFAULT_RISK_WHY_LABELS: RiskWhyLabels = {
  why: 'why',
  noRule: 'no specific rule matched',
  categories: 'categories',
};

export function RiskWhy({
  categories,
  matchedRules,
  labels = DEFAULT_RISK_WHY_LABELS,
}: RiskWhyFields & { labels?: RiskWhyLabels }) {
  // ★ ABSENT MEANS "NOT CLASSIFIED" ★ an old daemon sends neither field.
  // Rendering an empty "why" section there would be a lie: it would
  // read "no rule matched" for a call nobody classified.
  if (!matchedRules) return null;

  if (matchedRules.length === 0) {
    return (
      <div className="risk-why risk-why-empty" data-testid="risk-why">
        <span className="risk-why-label">{labels.why}</span>
        <span className="risk-why-text">{labels.noRule}</span>
      </div>
    );
  }

  return (
    <div className="risk-why" data-testid="risk-why">
      <span className="risk-why-label">{labels.why}</span>
      <span className="risk-why-rules">{matchedRules.join(', ')}</span>
      {categories && categories.length > 0 ? (
        <span className="risk-why-categories">
          <span className="risk-why-categories-label">{labels.categories}:</span>
          {categories.join(', ')}
        </span>
      ) : null}
    </div>
  );
}
