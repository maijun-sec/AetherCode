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

import { useEffect, useRef, useState } from 'react';
import { useStore } from '../store';
import { ProgressBar } from './ProgressBar';
import { TokenUsage } from './TokenUsage';
import { ContextMeter } from './ContextMeter';
import { TraceList } from './TraceList';
import { PermissionList } from './PermissionList';
import { MemoryPanel } from './MemoryPanel';
import { PromptHistory } from './PromptHistory';
import { KanbanPanel } from './KanbanPanel';
import { AgentsPanel } from './AgentsPanel';
import { WorktreePanel } from './WorktreePanel';
import { SubagentPanel } from './SubagentPanel';
import { AgentTasksPanel } from './AgentTasksPanel';
import { EvalPanel } from './EvalPanel';
import { SkillsPanel } from './SkillsPanel';
import { RIGHT_PANEL_TAB_LABELS, type RightPanelTab } from '../state/rightPanelTabs';
import './RightPanel.css';

interface RightPanelProps {
  /**
   * parent-supplied close callback. The RightPanel now
   * renders an explicit ✕ button in its header so the user can
   * dismiss the panel without reaching for the keyboard
   * shortcut. legacy the panel was always-mounted and
   * unclosable, which forced every screen to reserve a
   * permanent 320px column.
   */
  onClose?: () => void;
  /**
   * R703 (UX-P2-1): initial tab from the lifted
   * parent state. The previous design had a useState
   * inside RightPanel and the Header buttons couldn't
   * control it. The parent now owns the tab and we
   * mirror it on mount + on every change so clicking
   * the Header's 🗒 / 🤖 buttons while the panel is
   * already mounted jumps straight to the right tab
   * (not "open and stay on whatever tab you were
   * on"). Default 'telemetry' preserves the pre-R703
   * behaviour for tests that mount RightPanel in
   * isolation. */
  initialTab?: RightPanelTab;
}

export function RightPanel({ onClose, initialTab = 'telemetry' }: RightPanelProps = {}) {
  const { refreshMetrics, refreshTraces, refreshEngineStats, isConnected } = useStore();
  // tab toggle between the existing engine
  // telemetry (default), the Kanban board, the
  // Agents tab (prior round), and the Subagents tab
  // (prior round). The telemetry view is what an active
  // user wants during a live query; the Kanban is
  // for project planning; the Agents tab manages
  // the static agent registry; the Subagents tab
  // shows the live list of background subagent
  // jobs (a sibling of the StatusBar's indicator,
  // but with per-row Cancel / Insert actions).
  //
  // R703 (UX-P2-1): the initial tab is now driven
  // by the parent's lifted state (initialTab prop)
  // so the Header's 🗒 / 🤖 jump-to-tab buttons can
  // switch tabs without the panel being already
  // mounted. We mirror initialTab into local state
  // on every change so a click on the Header while
  // the panel is already open jumps tabs immediately
  // (the user shouldn't have to close + reopen).
  const [tab, setTab] = useState<RightPanelTab>(initialTab);
  useEffect(() => { setTab(initialTab); }, [initialTab]);
  // badge on the Subagents tab so the user
  // notices a running job even when they're on
  // another tab. The badge shows the count of
  // RUNNING jobs; we read the subagent slice to
  // keep it in sync with the store. Declared
  // before the auto-jump effect below so the
  // effect can read the running count on first
  // mount.
  const subagentRunning = useStore((s) => s.subagent.running);
  // R703 (UX-P2-1, UX-P2-2): auto-jump to the
  // Subagents tab on first mount when there are
  // running background jobs. The user opened the
  // right panel (or had it auto-opened by the
  // Header's 🤖 button) because something is
  // running — drop them straight into the
  // Subagents list instead of forcing a click on
  // the tab. The effect only fires on mount (no
  // deps on subagentRunning) so a manual tab click
  // isn't yanked away mid-session. If the user
  // navigates to Telemetry, they stay on
  // Telemetry even if a new subagent starts.
  const didAutoJumpRef = useRef(false);
  useEffect(() => {
    if (didAutoJumpRef.current) return;
    if (subagentRunning > 0 && initialTab === 'telemetry') {
      setTab('subagents');
    }
    didAutoJumpRef.current = true;
  }, [subagentRunning, initialTab]);

  useEffect(() => {
    if (!isConnected) return;
    refreshMetrics();
    refreshTraces();
    // also poll engine stats. The StatusBar reads
    // engineStats for the memory / throttle pills; piggy-
    // backing on the RightPanel's existing 5s timer avoids
    // a second setInterval.
    void refreshEngineStats();
    const t = setInterval(() => {
      refreshMetrics();
      refreshTraces();
      void refreshEngineStats();
    }, 5000);
    return () => clearInterval(t);
  }, [isConnected, refreshMetrics, refreshTraces, refreshEngineStats]);

  return (
    <aside className="right-panel">
      <div className="right-tabs">
        {/* explicit close button so the user can dismiss
            the telemetry panel without learning the Ctrl+Shift+E
            shortcut. The button sits at the right edge of the
            tab strip and is `pointer-events: auto` even though
            the tab row is `flex: 0 0 auto` (so the close button
            inherits the natural row height). */}
        <button
          className={`right-tab ${tab === 'telemetry' ? 'active' : ''}`}
          onClick={() => setTab('telemetry')}
        >{RIGHT_PANEL_TAB_LABELS.telemetry}</button>
        <button
          className={`right-tab ${tab === 'plan' ? 'active' : ''}`}
          onClick={() => setTab('plan')}
        >{RIGHT_PANEL_TAB_LABELS.plan}</button>
        <button
          className={`right-tab ${tab === 'kanban' ? 'active' : ''}`}
          onClick={() => setTab('kanban')}
        >{RIGHT_PANEL_TAB_LABELS.kanban}</button>
        <button
          className={`right-tab ${tab === 'subagents' ? 'active' : ''}`}
          onClick={() => setTab('subagents')}
        >
          Subagents
          {/* live badge — the user is on another
              tab when a background subagent starts, the
              badge pulses so they can switch over and
              cancel / read the result. Empty when no
              job is running. */}
          {subagentRunning > 0 ? (
            <span className="right-tab-badge">{subagentRunning}</span>
          ) : null}
        </button>
        <button
          className={`right-tab ${tab === 'agents' ? 'active' : ''}`}
          onClick={() => setTab('agents')}
        >{RIGHT_PANEL_TAB_LABELS.agents}</button>
        <button
          className={`right-tab ${tab === 'worktrees' ? 'active' : ''}`}
          onClick={() => setTab('worktrees')}
          data-testid="right-tab-worktrees"
        >{RIGHT_PANEL_TAB_LABELS.worktrees}</button>
        {/* R419w: the eval report of THIS daemon. The panel used to
            be unreachable — it was defined but imported by nobody,
            and it read a hard-coded path on one developer's disk. */}
        <button
          className={`right-tab ${tab === 'eval' ? 'active' : ''}`}
          onClick={() => setTab('eval')}
          data-testid="right-tab-eval"
        >{RIGHT_PANEL_TAB_LABELS.eval}</button>
        {/* R431: the skills the daemon's registry knows. The daemon
            SERVES this surface and the method layer carried the
            wrappers, but no panel existed — the Welcome screen's
            "加载 skill" tile dispatched a custom event that nothing
            listened for, so the click did nothing at all. */}
        <button
          className={`right-tab ${tab === 'skills' ? 'active' : ''}`}
          onClick={() => setTab('skills')}
          data-testid="right-tab-skills"
        >{RIGHT_PANEL_TAB_LABELS.skills}</button>
        {onClose ? (
          <button
            className="right-tab right-tab-close"
            title="Close telemetry panel (Ctrl/Cmd+Shift+E)"
            onClick={onClose}
          >✕</button>
        ) : null}
      </div>
      {tab === 'telemetry' ? (
        <>
          <section className="right-section right-progress"><ProgressBar /></section>
          <section className="right-section right-context"><ContextMeter /></section>
          <section className="right-section right-tokens"><TokenUsage /></section>
          <section className="right-section right-traces"><TraceList /></section>
          <section className="right-section right-perms"><PermissionList /></section>
          <section className="right-section right-memory"><MemoryPanel /></section>
          {/* prompt history + templates. Sits at the very bottom
              because the user only interacts with it occasionally —
              the engine telemetry above is the primary right-panel
              focus during a live query. localStorage-backed, so the
              history survives a Tauri reload. */}
          <section className="right-section right-prompts"><PromptHistory /></section>
        </>
      ) : tab === 'kanban' ? (
        <section className="right-section right-kanban"><KanbanPanel /></section>
      ) : tab === 'plan' ? (
        // the "Plan" tab shows the live todo list the
        // model is currently working through. The store
        // captures `todo_write` tool calls verbatim; subtask
        // status is cross-referenced with the runtime
        // sub_task_start / sub_task_end events.
        <section className="right-section right-plan"><AgentTasksPanel /></section>
      ) : tab === 'subagents' ? (
        // live list of background subagent
        // jobs. The panel reads the same `subagent`
        // slice the StatusBar pill uses, so the
        // data is always in sync. Per-row actions
        // (Cancel / Insert) call the store + the
        // subagentCancel RPC.
        <section className="right-section right-subagents"><SubagentPanel /></section>
      ) : tab === 'worktrees' ? (
        // R388c: the worktree lifecycle — create an
        // isolated git worktree, bind the next session
        // to it, merge it back, remove it. The panel
        // displays the daemon's isolation VERDICT; it
        // never derives it.
        <section className="right-section right-worktrees"><WorktreePanel /></section>
      ) : tab === 'eval' ? (
        // R419w: what this daemon measured. The catalog and the
        // gate verdict both come from the daemon — the panel never
        // derives either (Lesson 1225).
        <section className="right-section right-eval"><EvalPanel /></section>
      ) : tab === 'skills' ? (
        // R431: the skills the daemon's registry knows. The list
        // comes from `listSkills`; the "↻" button asks the daemon
        // to re-scan its skill roots (the daemon owns the registry
        // — the panel never scans the disk).
        <section className="right-section right-skills"><SkillsPanel /></section>
      ) : (
        // agents tab. The AgentsPanel
        // handles the list + the AgentEditor
        // modal internally; we just mount the
        // section.
        <section className="right-section right-agents"><AgentsPanel /></section>
      )}
    </aside>
  );
}
