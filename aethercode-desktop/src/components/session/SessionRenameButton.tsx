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

// R434 (B42): the session row's RENAME entry point.
//
// ★ WHY THIS COMPONENT EXISTS ★ the session list renders its rows TWICE
// (the virtual path and the plain-<ul> fallback). The rename interaction
// -- the button, the inline editor, the submit -- lives HERE, once, and
// both paths render it. Writing it twice would be a second copy of the
// truth, and the two copies drift.
//
// ★ THE DAEMON OWNS THE TITLE ★ the RPC answers with the title the
// session STORE now holds (the daemon trims what we sent), so the list
// shows what the daemon accepted -- not what the user typed (R377's
// rule: report what the server did).
//
// ★ AN EMPTY TITLE IS NOT A RENAME ★ the daemon refuses it (clearing the
// name would fall back to the first prompt, which is a legitimate state
// but is not a rename). The editor therefore does not submit an empty
// title -- it just closes.
//
// ★ THE ROW IS NOT SWITCHED ★ clicking the button must not select the
// session: the click is stopped before it reaches the row's own
// onClick.

import { useEffect, useRef, useState } from 'react';

export interface SessionRenameButtonProps {
  /** the session to rename */
  sessionId: string;
  /** the title the daemon currently holds (the editor's seed) */
  title: string;
  /** the human label, for the button's accessible name */
  label: string;
  /** called with the new title; the caller owns the RPC + the store */
  onRename: (sessionId: string, title: string) => void | Promise<void>;
  /** shown when the daemon refused the rename */
  onError?: (message: string) => void;
}

export function SessionRenameButton({
  sessionId,
  title,
  label,
  onRename,
  onError,
}: SessionRenameButtonProps) {
  const [editing, setEditing] = useState(false);
  const [draft, setDraft] = useState(title);
  const inputRef = useRef<HTMLInputElement | null>(null);

  // The seed follows the daemon's title: while the editor is closed the
  // next open must start from what the session is actually called.
  useEffect(() => {
    if (!editing) setDraft(title);
  }, [title, editing]);

  useEffect(() => {
    if (editing) inputRef.current?.focus();
  }, [editing]);

  const submit = async () => {
    const next = draft.trim();
    setEditing(false);
    if (!next) return;          // an empty title is not a rename
    if (next === title) return;  // nothing changed -- do not spam the daemon
    try {
      await onRename(sessionId, next);
    } catch (e: any) {
      onError?.(e?.message ?? String(e));
    }
  };

  if (!editing) {
    return (
      <button
        type="button"
        className="session-rename-btn"
        title="Rename this session"
        aria-label={`Rename session ${label}`}
        onClick={(e) => {
          // the row's own onClick selects the session -- the rename
          // button must not do that.
          e.stopPropagation();
          setDraft(title);
          setEditing(true);
        }}
      >
        ✎
      </button>
    );
  }

  return (
    <input
      ref={inputRef}
      className="session-rename-input"
      type="text"
      value={draft}
      aria-label={`New name for session ${label}`}
      placeholder="session name"
      onClick={(e) => e.stopPropagation()}
      onKeyDown={(e) => {
        if (e.key === 'Enter') {
          e.preventDefault();
          e.stopPropagation();
          void submit();
        } else if (e.key === 'Escape') {
          e.preventDefault();
          e.stopPropagation();
          setEditing(false);
        }
      }}
      onBlur={() => { void submit(); }}
    />
  );
}
