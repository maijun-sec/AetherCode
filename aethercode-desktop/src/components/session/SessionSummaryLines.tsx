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

// R443: the session row's agent-activity SUMMARY lines.
//
// ★ WHY THIS COMPONENT EXISTS ★ the session list renders its rows TWICE
// (the virtual path and the plain-<ul> fallback). The summary lines --
// the "→ last agent action" line and the conditional verbatim first-prompt
// line -- live HERE, once, and both paths render it. Writing them twice
// would be a second copy of the truth, and the two copies drift.
//
// ★ WHY IT IS NEW ★ the behaviour is not new: it is R270's, and it used to
// live in `components/session/SessionListRow.tsx` -- a component that was
// NEVER MOUNTED (the reachability gate named it). So the daemon filled
// `lastAgentEvent` on every row (R270, with its own contract test) and the
// desktop's real session list never drew it. The data was there; the
// renderer was not.
//
// ★ THE DATA IS LIVE ★ `listSessions` fills `lastAgentEvent` and `preview`
// when the caller passes `withPreview: true`; the desktop's store does
// (`refreshSessions`), and the daemon has a contract test for it
// (`AetherCodeMethodsR270Test`).
//
// ★ ONE DECISION, TWO CONSUMERS ★ `sessionSummaryLines` decides what the
// row shows; the component renders that decision and
// `sessionSummaryLineCount` reports how many lines it took -- the virtual
// list needs the height BEFORE it renders. If the two ever disagreed, the
// row would be clipped, so they must not be separate copies.

/** The three fields the summary lines are decided from. */
export interface SessionSummarySource {
  /** The daemon's persisted title (the user's own rename, else null). */
  title?: string;
  /** The first user prompt, capped by the daemon. */
  preview?: string;
  /** The most recent agent activity, one line. */
  lastAgentEvent?: string;
}

/** What the row draws under its meta line. */
export interface SessionSummary {
  /** The "→ last agent action" line, or undefined when there is none. */
  event?: string;
  /** The verbatim first prompt, or undefined when it must not be shown. */
  preview?: string;
}

/**
 * Decide the summary lines. ONE decision, used by the renderer and by the
 * row-height maths.
 *
 * The preview line is shown only when the session was explicitly renamed
 * (title != preview): when the title is just the truncated first prompt,
 * that line would repeat the title, so it is skipped.
 */
export function sessionSummaryLines(s: SessionSummarySource): SessionSummary {
  const rawEvent = s.lastAgentEvent;
  const event = rawEvent && rawEvent.trim() ? rawEvent : undefined;

  const title = s.title ? s.title.trim() : '';
  const preview = s.preview ? s.preview.trim() : '';
  const showPreview = !!(title && preview && preview !== title);

  return { event, preview: showPreview ? preview : undefined };
}

/** How many lines `sessionSummaryLines` renders for this row. */
export function sessionSummaryLineCount(s: SessionSummarySource): number {
  const lines = sessionSummaryLines(s);
  return (lines.event ? 1 : 0) + (lines.preview ? 1 : 0);
}

/**
 * The vertical space one summary line takes, in pixels. The virtual list
 * adds this per line so a row is not clipped.
 */
export const SUMMARY_LINE_HEIGHT = 16;

export function SessionSummaryLines({ title, preview, lastAgentEvent }: SessionSummarySource) {
  const lines = sessionSummaryLines({ title, preview, lastAgentEvent });
  if (!lines.event && !lines.preview) return null;

  return (
    <>
      {lines.event && (
        // Most recent agent activity. Always renders when present so the
        // user gets a "what was the agent just doing" summary regardless
        // of whether the session has a custom title.
        <div className="session-summary-event" title={lines.event}>
          <span className="session-summary-arrow" aria-hidden>→</span>
          {' '}
          <span className="session-summary-event-text">{lines.event}</span>
        </div>
      )}
      {lines.preview && (
        // The original first user prompt in quotes -- only shown when the
        // user has explicitly renamed the session (title != preview).
        <div className="session-summary-preview">"{lines.preview}"</div>
      )}
    </>
  );
}
