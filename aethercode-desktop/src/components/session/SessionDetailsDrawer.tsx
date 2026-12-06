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

// SessionDetailsDrawer.
//
// ★ ONLY THE FIELDS THE DAEMON ACTUALLY SENDS ★ the daemon has no
// single-session read: the drawer reads one row of `listSessions`.
// That row carries the id, the title, the cwd, the branch, the last
// write, the transcript size, the message count and the preview —
// and nothing else.
//
// The rows this drawer used to draw (model, effort, started,
// parent, token counters, todos, state) had NO server-side source:
// the daemon never sent them, so they rendered as blanks in
// production while the mock filled them in. A field with no source is
// not rendered here — a placeholder would read as a fact.

import { useState } from 'react';
import { useSessionDetail } from '../../rpc/queries';
import { useApp } from '../../state/AppContext';
import './SessionDetailsDrawer.css';

export interface SessionDetailsDrawerProps {
  sessionId: string | null;
  /** Explicit open flag; when `undefined`, falls back to "open if a session is set", for compatibility with older callers that don't pass it. */
  open?: boolean;
  onClose: () => void;
  /** Callback to jump to the events view, injected by the page that hosts the drawer. */
  onOpenEvents?: (sessionId: string) => void;
  /** Callback to jump to the file-diffs view. */
  onOpenFileDiffs?: (sessionId: string) => void;
}

export function SessionDetailsDrawer({
  sessionId,
  open: openProp,
  onClose,
  onOpenEvents,
  onOpenFileDiffs,
}: SessionDetailsDrawerProps) {
  const detail = useSessionDetail(sessionId);
  const { setDetailsDrawerOpen } = useApp();
  const [copied, setCopied] = useState<'id' | 'cwd' | null>(null);

  // The prop takes precedence; when it isn't provided, fall back to "open if a session is set".
  const open = openProp ?? (sessionId !== null);

  return (
    <aside
      className={`session-details-drawer ${open ? 'open' : 'closed'}`}
      data-testid="session-details-drawer"
      data-open={open}
      aria-hidden={!open}
    >
      <header className="session-details-header">
        <h2>Session details</h2>
        <button
          type="button"
          aria-label="Close details drawer"
          data-testid="session-details-close"
          onClick={() => { setDetailsDrawerOpen(false); onClose(); }}
        >
          ×
        </button>
      </header>
      {open && (detail.isLoading ? (
        <p data-testid="session-details-loading">Loading…</p>
      ) : detail.isError || !detail.data ? (
        <p data-testid="session-details-error">
          Could not load session: {(detail.error as Error)?.message ?? 'unknown'}
        </p>
      ) : (
        <SessionDetailsBody
          d={detail.data}
          onCopy={(field) => {
            if (!navigator?.clipboard) return;
            const value = field === 'id' ? detail.data!.id : (detail.data!.cwd ?? '');
            void navigator.clipboard.writeText(value).then(() => {
              setCopied(field);
              setTimeout(() => setCopied((c) => (c === field ? null : c)), 1500);
            });
          }}
          copied={copied}
          onOpenEvents={onOpenEvents}
          onOpenFileDiffs={onOpenFileDiffs}
        />
      ))}
    </aside>
  );
}

function fmtDate(ts: number | null | undefined): string {
  if (!ts) return '—';
  try { return new Date(ts).toLocaleString(); } catch { return String(ts); }
}

function fmtBytes(n: number | undefined): string {
  if (n == null) return '—';
  if (n < 1024) return `${n} B`;
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`;
  return `${(n / (1024 * 1024)).toFixed(1)} MB`;
}

function SessionDetailsBody({
  d,
  onCopy,
  copied,
  onOpenEvents,
  onOpenFileDiffs,
}: {
  d: NonNullable<ReturnType<typeof useSessionDetail>['data']>;
  onCopy: (field: 'id' | 'cwd') => void;
  copied: 'id' | 'cwd' | null;
  onOpenEvents?: (sessionId: string) => void;
  onOpenFileDiffs?: (sessionId: string) => void;
}) {
  return (
    <div className="session-details-body" data-testid="session-details-body">
      <section className="details-row" data-testid="details-row-id">
        <label>id</label>
        <code data-testid="details-id">{d.id}</code>
        <button
          type="button"
          data-testid="details-copy-id"
          onClick={() => onCopy('id')}
        >
          {copied === 'id' ? 'Copied' : 'Copy'}
        </button>
      </section>
      <section className="details-row" data-testid="details-row-title">
        <label>title</label>
        <span data-testid="details-title">{d.title || '—'}</span>
      </section>
      <section className="details-row" data-testid="details-row-cwd">
        <label>cwd</label>
        <code data-testid="details-cwd">{d.cwd ?? '—'}</code>
        <button
          type="button"
          data-testid="details-copy-cwd"
          onClick={() => onCopy('cwd')}
        >
          {copied === 'cwd' ? 'Copied' : 'Copy'}
        </button>
      </section>
      {d.gitBranch && (
        <section className="details-row" data-testid="details-row-branch">
          <label>branch</label>
          <code data-testid="details-branch">{d.gitBranch}</code>
        </section>
      )}
      <section className="details-row" data-testid="details-row-time">
        <label>last active</label>
        <span data-testid="details-last-active">{fmtDate(d.lastUsedAt)}</span>
      </section>
      <section className="details-row" data-testid="details-row-messages">
        <label>messages</label>
        <span data-testid="details-message-count">{d.messageCount}</span>
      </section>
      <section className="details-row" data-testid="details-row-size">
        <label>size</label>
        <span data-testid="details-size">{fmtBytes(d.sizeBytes)}</span>
      </section>
      {d.preview && (
        <section className="details-row" data-testid="details-row-preview">
          <label>first prompt</label>
          <span data-testid="details-preview">{d.preview}</span>
        </section>
      )}
      <section className="details-row details-row-actions" data-testid="details-row-actions">
        <button
          type="button"
          data-testid="details-open-diffs"
          disabled={!onOpenFileDiffs}
          onClick={() => onOpenFileDiffs?.(d.id)}
        >
          Show file diffs
        </button>
        <button
          type="button"
          data-testid="details-open-events"
          disabled={!onOpenEvents}
          onClick={() => onOpenEvents?.(d.id)}
        >
          Show events
        </button>
      </section>
    </div>
  );
}
