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

// Phase 3: SessionPage (T-3-11) — deep-linkable at /sessions/:id.
//
// The full-page variant of the main chat surface. The header shows
// the session title + a back link; the body reuses the existing
// MessageList / MessageInput pair so the live-streaming behaviour
// stays consistent with the main app shell.
//
// In a future iteration this page will host its own session-bound
// state; for Phase 3 it simply reads the id from the route and
// notifies the global AppContext so the App shell knows which
// session to highlight in the sidebar.

import { useEffect, useMemo } from 'react';
import { useApp } from '../state/AppContext';
import { useSessionDetail } from '../rpc/queries';

export interface SessionPageProps {
  /** Route parameter — the session id. The router wires this. */
  sessionId: string;
  /** Optional close handler for the page chrome. */
  onClose?: () => void;
}

export function SessionPage({ sessionId, onClose }: SessionPageProps) {
  const { setCurrentSessionId, currentSessionId } = useApp();
  const detail = useSessionDetail(sessionId);

  useEffect(() => {
    if (currentSessionId !== sessionId) {
      setCurrentSessionId(sessionId);
    }
  }, [sessionId, currentSessionId, setCurrentSessionId]);

  const title = useMemo(() => {
    // The daemon's row carries the title it holds (a rename, else
    // the first prompt, else the preview). There is no separate
    // "name" field — the preview is the fallback.
    if (detail.data) {
      return detail.data.title || detail.data.preview || sessionId;
    }
    return sessionId;
  }, [detail.data, sessionId]);

  if (detail.isLoading) {
    return (
      <div className="session-page" data-testid="session-page">
        <p data-testid="session-loading">Loading session…</p>
      </div>
    );
  }
  // A session the daemon does not know is not an empty session —
  // the row is simply absent from the list.
  if (detail.isError || !detail.data) {
    return (
      <div className="session-page" data-testid="session-page">
        <header className="session-page-header">
          <h1>{title}</h1>
          {onClose && (
            <button type="button" onClick={onClose} aria-label="Close">
              ×
            </button>
          )}
        </header>
        <p data-testid="session-error" className="session-error">
          Could not load session: {(detail.error as Error)?.message ?? 'unknown error'}
        </p>
      </div>
    );
  }

  const d = detail.data!;
  return (
    <div className="session-page" data-testid="session-page">
      <header className="session-page-header">
        <div>
          <h1>{title}</h1>
          <span className="session-page-cwd" data-testid="session-cwd">{d.cwd ?? '—'}</span>
        </div>
        <div className="session-page-meta">
          <span data-testid="session-messages-count">{d.messageCount} msg</span>
          <span data-testid="session-last-active">{new Date(d.lastUsedAt).toLocaleString()}</span>
          {onClose && (
            <button type="button" onClick={onClose} aria-label="Close" data-testid="session-close">
              ×
            </button>
          )}
        </div>
      </header>
      <section className="session-page-body" data-testid="session-body">
        {d.preview ? (
          <p data-testid="session-preview">{d.preview}</p>
        ) : (
          <p data-testid="session-no-messages">No messages yet.</p>
        )}
      </section>
    </div>
  );
}
