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

// Phase 4.2: SubagentSpawnCard (T-4-15).
//
// Inline card surfaced in the chat when a background subagent is
// registered. The card is collapsed by default (per spec §12.2 —
// "everything is collapsed by default") and shows the subagent's id
// + role + status. Clicking expands to show the assigned task
// description.
//
// The payload is the daemon's `subagent_event` notification, adapted
// to the renderer's vocabulary by `rpc/events.ts`.

import { useState } from 'react';
import type { SubagentEvent } from '../../rpc/events';
import './SubagentSpawnCard.css';

export interface SubagentSpawnCardProps {
  event: SubagentEvent;
  /** Optional callback to navigate to the subagent's session page. */
  onOpen?: (subagentId: string) => void;
  /** optional dismiss callback. The MessageList
   *  wires this to drop the card from its in-memory
   *  list; the engine doesn't fire a "spawn_dismissed"
   *  event because dismissing is a UI concern, not a
   *  session concern. */
  onDismiss?: (subagentId: string) => void;
}

export function SubagentSpawnCard({ event, onOpen, onDismiss }: SubagentSpawnCardProps) {
  const [open, setOpen] = useState(false);
  const subagentId = event.subagentId || 'subagent';
  const role = event.role || 'subagent';
  const description = event.description || '';
  const status = event.status || 'spawned';

  return (
    <article
      className={`subagent-spawn-card ${open ? 'open' : 'collapsed'}`}
      data-testid="subagent-spawn-card"
      data-subagent-id={subagentId}
    >
      <header
        className="subagent-spawn-header"
        role="button"
        tabIndex={0}
        aria-expanded={open}
        data-testid="subagent-spawn-toggle"
        onClick={() => setOpen((o) => !o)}
        onKeyDown={(e) => {
          if (e.key === 'Enter' || e.key === ' ') {
            e.preventDefault();
            setOpen((o) => !o);
          }
        }}
      >
        <span className="subagent-spawn-icon" aria-hidden>⤵</span>
        <span className="subagent-spawn-role" data-testid="subagent-spawn-role">{role}</span>
        <span className="subagent-spawn-id" data-testid="subagent-spawn-id">{subagentId}</span>
        <span className={`subagent-spawn-status subagent-spawn-status-${status}`} data-testid="subagent-spawn-status">
          {status}
        </span>
        <span className="subagent-spawn-caret" aria-hidden>{open ? '▾' : '▸'}</span>
      </header>
      {open && (
        <div className="subagent-spawn-body" data-testid="subagent-spawn-body">
          {description && <p data-testid="subagent-spawn-description">{description}</p>}
          {onOpen && (
            <button
              type="button"
              className="subagent-spawn-link"
              data-testid="subagent-spawn-link"
              onClick={() => onOpen(subagentId)}
            >
              View subagent →
            </button>
          )}
          {onDismiss && (
            <button
              type="button"
              className="subagent-spawn-dismiss"
              data-testid="subagent-spawn-dismiss"
              onClick={() => onDismiss(subagentId)}
              aria-label={`Dismiss subagent ${subagentId}`}
            >
              ×
            </button>
          )}
        </div>
      )}
    </article>
  );
}
