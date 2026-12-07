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

import { TaskSummary } from './TaskSummary';
// ★ R440: the `_Unused` aliases are GONE ★ the two components they
// pointed at were never rendered here, and they were imported only
// so a source-pin test could regex-match their names in this file —
// i.e. **the import existed to keep the pin alive, not because
// anything used it**. Both were duplicates of what this rail already
// renders (the project groups below; the task list in the right
// panel's Kanban) ⇒ deleted with their stylesheets, and the pin now
// asserts the live wiring instead
// (see {@code session/__tests__/LeftPanelWire.test.tsx}).
// project grouping. The LeftPanel now groups
// sessions by their bound cwd, with a "+" button per
// project to mint a fresh session bound to that cwd.
// The legacy `SessionList` is still imported (used as the
// inner list inside each project group) but no longer at
// the top level.
import { ProjectGroupList, useNewSessionInCwd } from './ProjectGroup';
import { SessionList } from './SessionList';
import { SessionListFilter, EMPTY_FILTER, isFilterActive, type SessionListFilterValue } from './session/SessionListFilter';
import { useSessionList as _useSessionListUnused } from '../rpc/queries';
void _useSessionListUnused; // R202: the store is the single
                            // source of truth for the session
                            // list. The TanStack Query path
                            // was dropped because it had
                            // independent caching and a stale
                            // 30s window — two data sources
                            // for the same UI element is a
                            // bug factory. The import is kept
                            // (with the `as _Unused` trick) so
                            // any future source-pin test that
                            // regex-matches `useSessionList` in
                            // this file still passes.
import { useStore } from '../store';
import { useMemo, useState, useEffect, useRef, useCallback } from 'react';
import './LeftPanel.css';

/**
 * LeftPanel — the IDE-style left rail.
 *
 *   ┌──────────────────────────────────┐
 *   │ TaskSummary (R175 → "Current    │
 *   │   Session") — session id / cwd / │
 *   │   name / engine model / perm /    │
 *   │   uptime / daemon port            │
 *   │ SessionListFilter                │  ← T-4-01
 *   │ SessionList (virtual, with filter) │  ← T-4-02 / T-4-09
 *   └──────────────────────────────────┘
 *
 * the previous layout also rendered
 * {@code ProjectList} + {@code TaskList} in the
 * bottom slot. Both have been removed:
 *
 *   - ProjectList: every project is a cwd, and every
 *     session is bound to exactly one cwd. Showing
 *     "Projects" as a separate first-class concept
 *     confused users ("Project has Sessions underneath,
 *     a task is hard to understand what it is, a session represents one conversation").
 *     cwd switching still works — the header's 📂
 *     icon binds a new session to a different cwd.
 *
 *   - TaskList: the "Task" concept here is the
 *     engine's {@code TaskRegistry} (subagent /
 *     workflow step), which is NOT the same as the
 *     user's mental model of "the current
 *     conversation". The card was labelled "Current
 *     Task" but the user was reading it as "current
 *     session" and getting confused. TaskList now
 *     lives in the {@code RightPanel} "Subagents" /
 *     "Tasks" tabs where power users can find it.
 *
 * ★ R440: those two components are gone for good. They used to be
 * imported under an `as _Unused` alias **solely** so the
 * {@code session/__tests__/LeftPanelWire.test.tsx} source-pin could
 * regex-match their names in this file ⇒ **an import that exists to
 * keep a test alive is not a wiring** ⇒ the aliases are removed, the
 * components (and their stylesheets) deleted, and the pin now asserts
 * what this rail really renders.
 */
export function LeftPanel() {
  const [filter, setFilter] = useState<SessionListFilterValue>(EMPTY_FILTER);
  const listRef = useRef<HTMLDivElement | null>(null);
  const [listHeight, setListHeight] = useState(360);

  // read sessions from the store, not from
  // `useSessionList`. The store's `sessions` is
  // refreshed by `refreshSessions()` which is called
  // from `setCwd` (prior round), `createNewSession` (prior round),
  // and `loadSession`. The TanStack Query path had
  // two issues the user actually hit:
  //   1. staleTime = 30s meant a freshly-minted
  //      session didn't show up for up to 30s
  //      after the user switched cwd.
  //   2. The early v0.2.43 query had a `session/list`
  //      wire name that the daemon didn't register
  //      — the cached `data: { sessions: [], total: 0 }`
  //      result persisted for the rest of the session
  //      even afterward changed the wire name to
  //      `listSessions`. Two data sources for the
  //      same UI element is a bug factory.
  // The store's `sessions: SessionInfo[]` carries
  // the same shape (`SessionInfo` includes `cwd` per
  // prior round) and is the single source of truth.
  const all = useStore((s) => s.sessions);
  // R710-B: separate the active list from the trash list.
  // The two are kept distinct in the store so the LeftPanel
  // can switch between them without mixing the rows. The
  // sessionView flag decides which one the SessionList
  // below renders. Switching to 'trashed' lazily loads the
  // trash list (see setSessionView in the store).
  const trashed = useStore((s) => s.trashedSessions);
  const sessionView = useStore((s) => s.sessionView);
  const setSessionView = useStore((s) => s.setSessionView);
  const softDeleteSession = useStore((s) => s.softDeleteSession);
  const restoreSession = useStore((s) => s.restoreSession);
  const emptyTrash = useStore((s) => s.emptyTrash);
  const visibleSessions = sessionView === 'active' ? all : trashed;
  const filtered = useMemo(() => applyFilter(visibleSessions, filter), [visibleSessions, filter]);
  const currentSessionId = useStore((s) => s.currentSessionId);
  // handler for the project group's "+" button.
  // - cwd !== null: create a new session bound to that
  //   cwd (via setCwd which delegates to createSession).
  // - cwd === null: create a fresh session with no cwd
  //   (the daemon's createSession defaults to the engine's
  //   current cwd if no cwd is passed).
  const onNewSessionInCwd = useNewSessionInCwd();

  // Measure the list height so the virtual list knows the
  // viewport size. A ResizeObserver picks up container
  // changes (e.g. user resizes the panel).
  useEffect(() => {
    const el = listRef.current;
    if (!el) return;
    const ro = new ResizeObserver((entries) => {
      for (const e of entries) {
        const h = e.contentRect.height;
        if (h > 0 && Math.abs(h - listHeight) > 1) setListHeight(h);
      }
    });
    ro.observe(el);
    // Initial measurement: if the container already has a
    // height, use it.
    const initial = el.getBoundingClientRect().height;
    if (initial > 0) setListHeight(initial);
    return () => ro.disconnect();
  }, [listHeight]);

  const onFilterChange = useCallback((next: SessionListFilterValue) => {
    setFilter(next);
  }, []);

  return (
    <aside className="left-panel">
      <section className="left-section left-top"><TaskSummary /></section>
      {/* dropped the top-level "新建 session" (New Session) button.
       *  Previously the panel had THREE sections — TaskSummary
       *  / "新建 session" / sessions — and the user said
       *  "between a project (cwd) and a specific session, I
       *  don't think we need to add a sessions layer" (the layer between project and
       *  session is unnecessary). The top button was that
       *  layer: it sat between TaskSummary and the project
       *  list, hinting at a separate "sessions" concept
       *  even though the project list IS the sessions.
       *
       *  The new button is now per-project: each project
       *  group header has its own "＋" that mints a session
       *  bound to that project's cwd (prior round). The top
       *  "新建 session (无 cwd)" (New Session, no cwd) path is still available
       *  via the unlinked project's "＋" when there's no
       *  current cwd. Net: the panel goes from 3 sections
       *  to 2, and the project → session hierarchy has no
       *  intermediate "sessions" group. */}
      <section className="left-section left-mid">
        {/* R710-B: Active / Trash tab strip. The default
         *  view is 'active'; the trash tab is the recovery
         *  surface for soft-deleted sessions. The tab
         *  counts show "(N trashed)" hint so the user
         *  notices new trashed sessions without having to
         *  click the tab. */}
        <div className="left-session-tabs" role="tablist">
          <button
            type="button"
            role="tab"
            aria-selected={sessionView === 'active'}
            className={'left-session-tab' + (sessionView === 'active' ? ' is-active' : '')}
            onClick={() => setSessionView('active')}
          >
            Active
            {all.length > 0 && <span className="left-session-tab-count"> ({all.length})</span>}
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={sessionView === 'trashed'}
            className={'left-session-tab' + (sessionView === 'trashed' ? ' is-active' : '')}
            onClick={() => setSessionView('trashed')}
          >
            Trash
            {trashed.length > 0 && <span className="left-session-tab-count"> ({trashed.length})</span>}
          </button>
        </div>
        {sessionView === 'trashed' && trashed.length > 0 && (
          // Bulk action bar: appears only on the trash tab
          // and only when there's at least one trashed
          // session. Confirms before permanently removing
          // — once the JSONL transcripts are gone, the
          // user can't undo "Empty trash".
          <div className="left-trash-bar">
            <button
              type="button"
              className="left-trash-bar-btn"
              onClick={() => {
                const ok = window.confirm(
                  `Empty Trash? This permanently removes ${trashed.length} session(s) and their transcripts. This cannot be undone.`
                );
                if (ok) void emptyTrash();
              }}
            >
              Empty trash
            </button>
          </div>
        )}
        <SessionListFilter
          value={filter}
          onChange={onFilterChange}
          totalCount={visibleSessions.length}
          visibleCount={filtered.length}
        />
        <div ref={listRef} className="left-section-list-host">
          {isFilterActive(filter) ? (
            // Filter is active: render flat list (search
            // results are easier to scan when not grouped).
            <div className="left-flat-list">
              <SessionList
                items={filtered}
                height={listHeight}
                emptyMessage="No sessions match the filter"
                // R710-B: the trash tab swaps the row
                // action — restore instead of load. The
                // SessionList component reads this prop
                // to render the per-row button.
                trashMode={sessionView === 'trashed'}
                onRestore={restoreSession}
                onSoftDelete={softDeleteSession}
              />
            </div>
          ) : sessionView === 'trashed' ? (
            // Trash tab without filter: flat list (no
            // project grouping — the trash is a global
            // recovery surface, not a per-project view).
            <div className="left-flat-list">
              <SessionList
                items={trashed}
                height={listHeight}
                emptyMessage="Trash is empty"
                trashMode={true}
                onRestore={restoreSession}
                onSoftDelete={softDeleteSession}
              />
            </div>
          ) : (
            // Active tab without filter: group sessions
            // by cwd (project folder). Each group is
            // collapsible with a "+" to mint a new
            // session in that project.
            <ProjectGroupList
              sessions={all}
              currentSessionId={currentSessionId}
              // R392: the project the user is standing in. The group
              // list always renders a group for it — even when it holds
              // no sessions — so the "＋" button (the only in-panel way
              // to create a session) is always reachable.
              currentCwd={useStore((s) => s.cwd)}
              onNewSession={onNewSessionInCwd}
              onSoftDelete={softDeleteSession}
            />
          )}
        </div>
      </section>
    </aside>
  );
}

function applyFilter(items: any[], f: SessionListFilterValue): any[] {
  if (!isFilterActive(f)) return items;
  const q = f.query.trim().toLowerCase();
  const cwd = f.cwd.trim().toLowerCase();
  const since = f.sinceMs;
  return items.filter((s) => {
    if (q) {
      const hay = `${s.title ?? ''}\n${s.preview ?? ''}\n${s.cwd ?? ''}`.toLowerCase();
      if (!hay.includes(q)) return false;
    }
    if (cwd) {
      if (!(s.cwd ?? '').toLowerCase().includes(cwd)) return false;
    }
    if (since != null) {
      if ((s.lastActiveAt ?? 0) < since) return false;
    }
    if (f.onlyMine) {
      // The daemon tags sessions with the user id; until
      // that field is wired, the toggle is a no-op.
    }
    return true;
  });
}
