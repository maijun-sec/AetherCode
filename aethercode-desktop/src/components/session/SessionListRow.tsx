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

// Phase 4.1 (T-4-03): SessionListRow.
//
// One row in the virtual session list. Visual model:
//
//   ┌──────────────────────────────────────────────┐
//   │ ●  Fix Cwe252 unchecked return              │
//   │   /Users/me/proj/fathom-dfa · 3h · 42 msg    │
//   │   → file_write HeapSortTest.java            │
//   └──────────────────────────────────────────────┘
//
// ★ THE ROW SHOWS WHAT THE DAEMON SENDS ★ the row is one line of
// the daemon's `listSessions` answer: the title it holds, the cwd,
// the branch, the last write, the message count, and the most
// recent agent activity. The columns this row used to draw — the
// lifecycle state, the cost, the changed-file list and the model —
// have NO server-side source, so they are not drawn.
//
// title resolution. The daemon's title is a persisted fact (the
// user's own rename, else the session's first prompt). The preview
// is the same first prompt, and it is the fallback when the title
// is empty. The session id is still in the tooltip (browser native)
// for power users.

import { useMemo, type CSSProperties } from 'react';
import type { SessionListItem } from '../../rpc/types';

export interface SessionListRowProps {
  session: SessionListItem;
  isCurrent: boolean;
  isStreaming?: boolean;
  onSelect: (id: string) => void;
  onDelete?: (id: string) => void;
  /** Style spread from the parent (absolute positioning). */
  style?: CSSProperties;
  /** Tab index override (default 0). */
  tabIndex?: number;
}

function formatLastActive(ts?: number): string {
  if (!ts) return '—';
  const now = Date.now();
  const dt = now - ts;
  if (dt < 60_000) return 'just now';
  if (dt < 3_600_000) return `${Math.floor(dt / 60_000)}m`;
  if (dt < 86_400_000) return `${Math.floor(dt / 3_600_000)}h`;
  return `${Math.floor(dt / 86_400_000)}d`;
}

function ellipsisePath(p: string, max: number): string {
  if (p.length <= max) return p;
  return p.slice(0, max - 1) + '…';
}

function sessionDisplayTitle(s: SessionListItem): string {
  // title fallback chain:
  //   1. The daemon's title (a rename, else the first prompt).
  //   2. The preview — the same first prompt, for a daemon that
  //      has not persisted a title yet.
  //   3. <未命名> (Unnamed) — a session with no message yet is
  //      genuinely unnamed.
  if (s.title && s.title.trim()) return s.title;
  if (s.preview && s.preview.trim()) {
    const p = s.preview.trim();
    return p.length > 60 ? p.slice(0, 57) + '...' : p;
  }
  return '未命名';
}

export function SessionListRow({
  session,
  isCurrent,
  isStreaming = false,
  onSelect,
  onDelete,
  style,
  tabIndex = 0,
}: SessionListRowProps) {
  const title = useMemo(() => sessionDisplayTitle(session), [session]);
  const lastActive = useMemo(() => formatLastActive(session.lastUsedAt), [session.lastUsedAt]);
  const cwd = useMemo(() => ellipsisePath(session.cwd ?? '', 36), [session.cwd]);
  const isStale = !isCurrent && (session.lastUsedAt ?? 0) < Date.now() - 3_600_000;

  return (
    <div
      className={[
        'session-list-row',
        isCurrent ? 'session-list-row-current' : '',
        isStreaming ? 'session-list-row-streaming' : '',
        isStale ? 'session-list-row-stale' : '',
      ].filter(Boolean).join(' ')}
      style={style}
      role="option"
      aria-selected={isCurrent}
      tabIndex={tabIndex}
      onClick={() => onSelect(session.id)}
      onKeyDown={(e) => {
        if (e.key === 'Enter' || e.key === ' ') {
          e.preventDefault();
          onSelect(session.id);
        }
      }}
      title={`${session.id}\n${session.cwd ?? ''}\nlast active ${lastActive}`}
    >
      <span
        className={[
          'session-list-row-dot',
          isCurrent ? (isStreaming ? 'session-list-row-dot-active' : 'session-list-row-dot-current') : '',
          isStale ? 'session-list-row-dot-stale' : '',
        ].filter(Boolean).join(' ')}
        aria-hidden
      />
      <div className="session-list-row-body">
        <div className="session-list-row-title">{title}</div>
        <div className="session-list-row-meta">
          <span className="session-list-row-cwd">{cwd || '—'}</span>
          <span className="session-list-row-sep" aria-hidden>·</span>
          <span className="session-list-row-when">{lastActive}</span>
          <span className="session-list-row-sep" aria-hidden>·</span>
          <span className="session-list-row-messages">{session.messageCount} msg</span>
          {session.gitBranch && (
            <>
              <span className="session-list-row-sep" aria-hidden>·</span>
              <span className="session-list-row-branch">{session.gitBranch}</span>
            </>
          )}
        </div>
        {session.lastAgentEvent && session.lastAgentEvent.trim() && (
          // Most recent agent activity. Always renders when
          // present so the user gets a "what was the agent just
          // doing" summary regardless of whether the session has a
          // custom title.
          <div
            className="session-list-row-last-event"
            title={session.lastAgentEvent}
          >
            <span className="session-list-row-last-event-arrow" aria-hidden>→</span>
            {' '}
            <span className="session-list-row-last-event-text">{session.lastAgentEvent}</span>
          </div>
        )}
        {session.preview
          && session.title
          && session.title.trim()
          && session.preview.trim() !== session.title.trim()
          && (
          // The original first user prompt in quotes — only show
          // when the user has explicitly renamed the session
          // (title != preview). When the title is just the
          // truncated first prompt, this line would be redundant
          // with the title and we skip it.
          <div className="session-list-row-preview">"{session.preview}"</div>
        )}
      </div>
      {!isCurrent && onDelete && (
        <button
          className="session-list-row-delete"
          title="Delete this session"
          aria-label={`Delete session ${title}`}
          onClick={(e) => {
            e.stopPropagation();
            onDelete(session.id);
          }}
        >×</button>
      )}
    </div>
  );
}
