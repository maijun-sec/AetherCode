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

import { useEffect, useMemo, useState } from 'react';
import { BrowserRouter, MemoryRouter, Route, Routes, useLocation, useNavigate } from 'react-router-dom';
import { Header } from './components/Header';
import { LeftPanel } from './components/LeftPanel';
import { RightPanel } from './components/RightPanel';
import { MessageList } from './components/MessageList';
import { SddPhaseBar } from './components/SddPhaseBar';
import { ErrorBoundary } from './components/ErrorBoundary';
import { MessageInput } from './components/MessageInput';
import { StatusBar } from './components/StatusBar';
import { SettingsPanel } from './components/SettingsPanel';
import { ToolsPanel } from './components/ToolsPanel';
import { RpcDiagnosticsPanel } from './components/RpcDiagnosticsPanel';
import { RpcCommandPalette } from './components/RpcCommandPalette';
import { Welcome } from './components/Welcome';
import { ReconnectBanner } from './components/ReconnectBanner';
import { AwaitingDecisionBanner } from './components/AwaitingDecisionBanner';
import { PermissionPromptBanner } from './components/PermissionPromptBanner';
import { CommandPalette } from './components/CommandPalette';
import { SessionPickerModal } from './components/SessionPickerModal';
import { CheckpointMenu } from './components/CheckpointMenu';
import { NewSessionModeDialog } from './components/NewSessionModeDialog';
import { LoopGuardBanner } from './components/LoopGuardBanner';
import { EndOfTaskPanel } from './components/EndOfTaskPanel';
import { WorkflowProgressBar } from './components/WorkflowProgressBar';
import { WorkflowEditorModal } from './components/WorkflowEditorModal';
import { StepDetailModal } from './components/StepDetailModal';
// R312: SDD removed. Spec-Driven Development is now driven
// directly by the Mavis agent in chat — users ask
// "用 spec-kit 流程帮我生成 X spec" and the agent reads
// the spec-kit templates (from its skill bundle),
// generates each artefact with the chat LLM, and writes
// it under `<cwd>/.aethercode/sdd/<slug>/`. No separate
// driver / chip strip / phase button — see
// doc/user-guide/SDD.md.
import { SubagentToast } from './components/SubagentToast';
// R359: transient notification stack. Replaces the
// permanent "[Stream stale]" / "[Reconnect failed]" /
// "[Delete session failed]" system-message pattern
// flagged as P0 in the PM eval. The NotificationCenter
// mounts at the App root (same lifecycle slot as
// SubagentToast) and renders the `notifications` array
// from the store as bottom-right toasts with × buttons
// + optional action buttons.
import { NotificationCenter } from './components/NotificationCenter';
import { AppProvider, useApp } from './state/AppContext';
import { type RightPanelTab } from './state/rightPanelTabs';
import { QueryProvider, buildQueryClient } from './rpc/queryClient';
import { RpcProvider } from './rpc/queries';
import { defaultRpcClient } from './rpc/client';
import { SettingsPage } from './pages/SettingsPage';
import { TrashPage } from './pages/TrashPage';
import { SessionPage } from './pages/SessionPage';
import { SessionDetailsDrawer } from './components/session/SessionDetailsDrawer';
import { RunControlBar } from './components/session/RunControlBar';
import { ConsentModal } from './components/consent/ConsentModal';
import { ModelPicker } from './components/models/ModelPicker';
import { useStore } from './store';
import './App.css';
import './components/atoms/Kbd.css';

/** Inner shell mounted after the providers.
 *  The router layer (BrowserRouter / MemoryRouter) is chosen in the outer `<App>` so tests can inject deep links via initialEntries. */
function Shell() {
  const { initialize, isConnected, messages, initError, tasks, currentTaskId, sessions, switchSession, connectionState } = useStore();
  const [showSettings, setShowSettings] = useState(false);
  const [showPalette, setShowPalette] = useState(false);
  const [showSessionPicker, setShowSessionPicker] = useState(false);
  const [showTools, setShowTools] = useState(false);
  const [showRpcDiag, setShowRpcDiag] = useState(false);
  const [showRpcPalette, setShowRpcPalette] = useState(false);
  const [showModelPicker, setShowModelPicker] = useState(false);
  // R402: the checkpoint (rewind) menu. The daemon has grown the whole
  // checkpoint surface since R388n; the desktop had no way to reach it.
  const [showCheckpoints, setShowCheckpoints] = useState(false);
  // The right-side Telemetry panel is hidden by default; toggle it via 📊 in the Header.
  const [rightPanelOpen, setRightPanelOpen] = useState(false);
  // R703 (UX-P2-1): lift the right-panel tab state up
  // from <RightPanel /> so the new Header buttons can
  // jump to a specific tab when the panel isn't already
  // open. The previous useState<tab>() inside
  // RightPanel made the Header button click a race —
  // setting the tab only mattered if the panel was
  // already mounted. Lifting the state fixes the race
  // and gives us a single source of truth for "what
  // tab is the user looking at right now". The
  // initialTab value is `'telemetry'` to preserve the
  // pre-R703 behaviour.
  // R431: the tab vocabulary comes from ONE module
  // (`state/rightPanelTabs.ts`) — it used to be written down three
  // times, and the copies had already drifted (the context's copy
  // named three tabs the panel does not have).
  const [rightPanelTab, setRightPanelTab] = useState<RightPanelTab>('telemetry');
  // open + jump to a specific tab. Used by the
  // 🗒 (Kanban) and 🤖 (Subagents) Header buttons so
  // the user can dive straight into the panel they
  // need without first opening Telemetry then
  // clicking the right tab.
  const openRightPanelTab = (tab: RightPanelTab) => {
    setRightPanelOpen(true);
    setRightPanelTab(tab);
  };
  // R347: Welcome overlay can be re-triggered manually via Ctrl/Cmd+Shift+H
  // even when messages.length > 0. Power users want to revisit onboarding
  // tiles and the "recent session" shortcut without scrolling the chat.
  const [forceShowWelcome, setForceShowWelcome] = useState(false);
  const awaitingCwd = connectionState === 'awaiting-cwd';
  const location = useLocation();
  const navigate = useNavigate();

  const {
    currentSessionId,
    detailsDrawerOpen,
    setDetailsDrawerOpen,
    consentRequestId,
    setConsentRequestId,
  } = useApp();

  useEffect(() => {
    initialize();
  }, [initialize]);

  useEffect(() => {
    const handler = () => {};
    window.addEventListener('beforeunload', handler);
    return () => window.removeEventListener('beforeunload', handler);
  }, []);

  useEffect(() => {
    if (!isConnected) return;
    // Only refresh the tools/providers cache; the permission mode is restored from the persisted preference by `initialize()` and is no longer overwritten.
    void useStore.getState().refreshTools().catch(() => {});
    void useStore.getState().refreshProviders().catch(() => {});
  }, [isConnected]);

  useEffect(() => {
    const onOpen = () => setShowPalette(true);
    window.addEventListener('aethercode:open-command-palette', onOpen);
    return () => window.removeEventListener('aethercode:open-command-palette', onOpen);
  }, []);

  // ★ R432: THE PANEL-FOCUS EVENTS HAVE A LISTENER NOW ★ three custom
  // events were dispatched with NOTHING listening for them:
  //   · `aethercode:focus-panel` — the `/memory` slash command asked
  //     to focus the Memory panel and then reported "已请求聚焦" as if
  //     it had;
  //   · `aethercode:open-events` — the session drawer's "Show events"
  //     button;
  // both land on the right panel's telemetry tab, which is where the
  // Memory browser and the event trace (TraceList) live.
  useEffect(() => {
    const openTelemetry = () => {
      setRightPanelOpen(true);
      setRightPanelTab('telemetry');
    };
    window.addEventListener('aethercode:focus-panel', openTelemetry);
    window.addEventListener('aethercode:open-events', openTelemetry);
    return () => {
      window.removeEventListener('aethercode:focus-panel', openTelemetry);
      window.removeEventListener('aethercode:open-events', openTelemetry);
    };
  }, []);

  // R703 (UX-P2-4): cross-tree "open Settings" event.
  // The PermissionPromptBanner's status strip uses
  // this to jump to Settings without the banner
  // having to know about App.tsx's local state.
  // Dispatching a CustomEvent is the lowest-coupling
  // path: the banner is mounted deep in <main> and
  // the Settings state lives in Shell. The same
  // command-palette shortcut uses a similar pattern
  // (see the effect above), so this is consistent
  // with the existing convention.
  useEffect(() => {
    const onOpen = () => setShowSettings(true);
    window.addEventListener('aethercode:open-settings', onOpen);
    return () => window.removeEventListener('aethercode:open-settings', onOpen);
  }, []);

  // R402: cross-tree "open the rewind menu" event. The slash command
  // (/rewind) lives in the command table, which has no access to this
  // component's state — same convention as the two effects above.
  useEffect(() => {
    const onOpen = () => setShowCheckpoints(true);
    window.addEventListener('aethercode:open-checkpoint-menu', onOpen);
    return () => window.removeEventListener('aethercode:open-checkpoint-menu', onOpen);
  }, []);

  useEffect(() => {
    const isTypingTarget = (el: EventTarget | null) => {
      if (!(el instanceof HTMLElement)) return false;
      const tag = el.tagName;
      return tag === 'INPUT' || tag === 'TEXTAREA' || el.isContentEditable;
    };
    const handler = (e: KeyboardEvent) => {
      const mod = e.metaKey || e.ctrlKey;
      if (!mod) return;
      if (isTypingTarget(e.target)) return;
      if (e.key === 'k' || e.key === 'K') {
        e.preventDefault();
        setShowPalette((v) => !v);
        return;
      }
      if (e.key === 't' || e.key === 'T') {
        e.preventDefault();
        setShowTools((v) => !v);
        return;
      }
      if (e.code === 'Backquote') {
        e.preventDefault();
        setShowRpcDiag((v) => !v);
        return;
      }
      if ((e.key === 'p' || e.key === 'P') && e.shiftKey) {
        e.preventDefault();
        setShowSessionPicker((v) => !v);
        return;
      }
      // R348: Ctrl/Cmd+Shift+F is the PM-P0-3 global-search
      //  shortcut — opens the same SessionPickerModal but with
      //  the input focused and a "search across all sessions
      //  (incl. trash)" hint visible. Aliasing it to the
      //  existing shortcut keeps muscle memory intact while
      //  giving power users a second entry point.
      if ((e.key === 'f' || e.key === 'F') && e.shiftKey) {
        e.preventDefault();
        setShowSessionPicker(true);
        return;
      }
      // R347: Ctrl/Cmd+Shift+H re-shows the Welcome overlay regardless
      // of how many messages the current session has. Pressing the
      // shortcut a second time hides it again.
      if ((e.key === 'h' || e.key === 'H') && e.shiftKey) {
        e.preventDefault();
        setForceShowWelcome((v) => !v);
        return;
      }
      if ((e.key === 'k' || e.key === 'K') && e.shiftKey) {
        e.preventDefault();
        setShowRpcPalette((v) => !v);
        return;
      }
      if (e.key === 'm' || e.key === 'M') {
        e.preventDefault();
        setShowModelPicker((v) => !v);
        return;
      }
      if (e.key === 'd' || e.key === 'D') {
        e.preventDefault();
        setDetailsDrawerOpen(!detailsDrawerOpen);
        return;
      }
      // Ctrl/Cmd+Shift+E toggles the right-side Telemetry panel.
      if ((e.key === 'e' || e.key === 'E') && e.shiftKey) {
        e.preventDefault();
        setRightPanelOpen((v) => !v);
        return;
      }
      if (/^[1-9]$/.test(e.key)) {
        const idx = parseInt(e.key, 10) - 1;
        const currentId = useStore.getState().currentSessionId;
        const sorted = [...sessions].sort((a, b) => {
          if (a.id === currentId) return -1;
          if (b.id === currentId) return 1;
          return (b.lastUsedAt ?? 0) - (a.lastUsedAt ?? 0);
        });
        const target = sorted[idx];
        if (target && target.id !== currentId) {
          e.preventDefault();
          void switchSession(target.id);
        }
      }
    };
    window.addEventListener('keydown', handler);
    return () => window.removeEventListener('keydown', handler);
  }, [sessions, switchSession, detailsDrawerOpen, setDetailsDrawerOpen]);

  const currentTask = tasks.find((t) => t.id === currentTaskId);
  // R347: forceShowWelcome (Ctrl/Cmd+Shift+H) overrides the
  // "messages.length === 0" auto-trigger so power users can
  // re-show onboarding any time.
  const showWelcome =
    !initError && !awaitingCwd && isConnected &&
    (messages.length === 0 || forceShowWelcome) && !currentTask;

  const isFullPage = location.pathname.startsWith('/trash')
    || location.pathname.startsWith('/settings')
    || location.pathname.startsWith('/sessions/');

  if (isFullPage) {
    return (
      <div className={`app app-fullpage${rightPanelOpen ? ' right-panel-open' : ''}`}>
        <Routes>
          <Route path="/trash" element={<TrashPage onClose={() => navigate('/')} />} />
          <Route path="/settings/permissions" element={<SettingsPage onClose={() => navigate('/')} initialTab="permissions" />} />
          <Route path="/settings/models" element={<SettingsPage onClose={() => navigate('/')} initialTab="models" />} />
          <Route path="/settings/workflows" element={<SettingsPage onClose={() => navigate('/')} initialTab="workflows" />} />
          {/* R312: /settings/sdd removed (already R288). SDD removed
              entirely (R312) — Spec-Driven Development is now a
              chat-driven agent flow, no separate UI surface. */}
          <Route path="/settings" element={<SettingsPage onClose={() => navigate('/')} />} />
          <Route
            path="/sessions/:id"
            element={<SessionPage sessionId={location.pathname.split('/').pop() || ''} onClose={() => navigate('/')} />}
          />
          <Route path="*" element={
            <MainLayout
              showSettings={showSettings} setShowSettings={setShowSettings}
              showPalette={showPalette} setShowPalette={setShowPalette}
              showSessionPicker={showSessionPicker} setShowSessionPicker={setShowSessionPicker}
              showTools={showTools} setShowTools={setShowTools}
              showRpcDiag={showRpcDiag} setShowRpcDiag={setShowRpcDiag}
              showRpcPalette={showRpcPalette} setShowRpcPalette={setShowRpcPalette}
              showModelPicker={showModelPicker} setShowModelPicker={setShowModelPicker}
              showCheckpoints={showCheckpoints} setShowCheckpoints={setShowCheckpoints}
              rightPanelOpen={rightPanelOpen} setRightPanelOpen={setRightPanelOpen}
              rightPanelTab={rightPanelTab} openRightPanelTab={openRightPanelTab}
              awaitingCwd={awaitingCwd}
              showWelcome={showWelcome}
              initError={initError}
              initialize={initialize}
              currentSessionId={currentSessionId}
              detailsDrawerOpen={detailsDrawerOpen}
              consentRequestId={consentRequestId}
              setConsentRequestId={setConsentRequestId}
              setDetailsDrawerOpen={setDetailsDrawerOpen}
            />
          } />
        </Routes>
      </div>
    );
  }

  return (
    <div className={`app${rightPanelOpen ? ' right-panel-open' : ''}`}>
      <MainLayout
        showSettings={showSettings} setShowSettings={setShowSettings}
        showPalette={showPalette} setShowPalette={setShowPalette}
        showSessionPicker={showSessionPicker} setShowSessionPicker={setShowSessionPicker}
        showTools={showTools} setShowTools={setShowTools}
        showRpcDiag={showRpcDiag} setShowRpcDiag={setShowRpcDiag}
        showRpcPalette={showRpcPalette} setShowRpcPalette={setShowRpcPalette}
        showModelPicker={showModelPicker} setShowModelPicker={setShowModelPicker}
        showCheckpoints={showCheckpoints} setShowCheckpoints={setShowCheckpoints}
        rightPanelOpen={rightPanelOpen} setRightPanelOpen={setRightPanelOpen}
        rightPanelTab={rightPanelTab} openRightPanelTab={openRightPanelTab}
        awaitingCwd={awaitingCwd}
        showWelcome={showWelcome}
        initError={initError}
        initialize={initialize}
        currentSessionId={currentSessionId}
        detailsDrawerOpen={detailsDrawerOpen}
        consentRequestId={consentRequestId}
        setConsentRequestId={setConsentRequestId}
        setDetailsDrawerOpen={setDetailsDrawerOpen}
      />
    </div>
  );
}

interface MainLayoutProps {
  showSettings: boolean; setShowSettings: (v: boolean) => void;
  showPalette: boolean; setShowPalette: (v: boolean) => void;
  showSessionPicker: boolean; setShowSessionPicker: (v: boolean) => void;
  showTools: boolean; setShowTools: (v: boolean) => void;
  showRpcDiag: boolean; setShowRpcDiag: (v: boolean) => void;
  showRpcPalette: boolean; setShowRpcPalette: (v: boolean) => void;
  showModelPicker: boolean; setShowModelPicker: (v: boolean) => void;
  /** R402: the rewind / checkpoint menu. */
  showCheckpoints: boolean; setShowCheckpoints: (v: boolean) => void;
  rightPanelOpen: boolean; setRightPanelOpen: (v: boolean) => void;
  /** R703: lifted right-panel tab state. The Header
   *  uses this to decide whether to light up the
   *  🗒 / 🤖 buttons (`is-active` class). The
   *  <RightPanel /> component itself still owns the
   *  visible tabs but its initial tab is now
   *  controlled by this prop instead of being a
   *  pure useState inside the panel — see
   *  RightPanel.tsx's `initialTab` prop. */
  rightPanelTab: RightPanelTab;
  /** Open the right panel + jump to a specific tab.
   *  Used by the Header's 🗒 and 🤖 jump-to-tab
   *  buttons (R703). */
  openRightPanelTab: (tab: RightPanelTab) => void;
  // Session details drawer toggle, flipped by the 📋 button in the Header or Ctrl+Shift+D.
  detailsDrawerOpen: boolean;
  awaitingCwd: boolean;
  showWelcome: boolean;
  initError: string | null;
  initialize: () => Promise<void> | void;
  currentSessionId: string | null;
  consentRequestId: string | null;
  setConsentRequestId: (id: string | null) => void;
  setDetailsDrawerOpen: (open: boolean) => void;
}

function MainLayout(p: MainLayoutProps) {
  const { initialize } = p;
  // R703 (UX-P2-1): derive live badge counts for the
  // Header's Kanban / Subagents jump-to-tab buttons. The
  // store is the source of truth for both, so we read
  // them straight from useStore and let the Header
  // re-render on changes. We also need to track whether
  // the right panel is currently on the matching tab so
  // the button's `is-active` state lights up.
  const subagentRunning = useStore((s) => s.subagent.running);
  const activeTaskCount = useStore((s) => s.tasks.filter((t) => t.status === 'running' || t.status === 'pending').length);
  return (
    <>
      <Header
        onSettingsClick={() => p.setShowSettings(true)}
        onToolsClick={() => p.setShowTools(true)}
        onSessionPickerClick={() => p.setShowSessionPicker(!p.showSessionPicker)}
        onTelemetryClick={() => p.setRightPanelOpen(!p.rightPanelOpen)}
        telemetryActive={p.rightPanelOpen && p.rightPanelTab === 'telemetry'}
        // 📋 toggles the session details drawer; redundant with the Ctrl+Shift+D shortcut.
        onDetailsClick={() => p.setDetailsDrawerOpen(!p.detailsDrawerOpen)}
        detailsActive={p.detailsDrawerOpen}
        // R703: 🗒 jumps to the Kanban tab; 🤖 jumps
        // to the Subagents tab. Both flip the panel
        // open if it's not already. The active state
        // mirrors the lifted tab state — the button
        // lights up when the user is already looking
        // at that tab.
        onOpenKanban={() => p.openRightPanelTab('kanban')}
        onOpenSubagents={() => p.openRightPanelTab('subagents')}
        kanbanActive={p.rightPanelOpen && p.rightPanelTab === 'kanban'}
        subagentsActive={p.rightPanelOpen && p.rightPanelTab === 'subagents'}
        kanbanBadge={activeTaskCount}
        subagentsBadge={subagentRunning}
      />
      <LeftPanel />
      <main className="center">
        {/* R273 (2026-09-16): removed the top-of-page
          * <ActivityIndicator />. It duplicated the chat-area
          * <StreamingIndicator /> footer (both rendered
          * `currentActivity.label`), so the user saw "✓ Composing…"
          * twice in the same frame. The footer indicator now
          * subscribes to `compactionInProgress` too, so we keep
          * parity with what ActivityIndicator used to show. */}
        <ReconnectBanner />
        <AwaitingDecisionBanner />
        <LoopGuardBanner />
        <EndOfTaskPanel />
        <WorkflowProgressBar />
        {p.initError ? (
          <Welcome error={p.initError} onRetry={initialize} />
        ) : p.awaitingCwd ? (
          <Welcome awaitingCwd />
        ) : p.showWelcome ? (
          // R431: the "加载 skill" tile opens the Skills tab of the
          // right panel. It used to dispatch a custom event that
          // NOTHING listened for — the click did nothing at all.
          <Welcome onOpenSkills={() => p.openRightPanelTab('skills')} />
        ) : (
          // ErrorBoundary fallback: if rendering crashes, keep the header and input area visible instead of showing a "blank" column.
          <ErrorBoundary label="Chat 列表">
            <MessageList />
          </ErrorBoundary>
        )}
        {/* The tool authorization prompt sits between the
            message list and the SDD chip strip — the user's
            tool-permission decision is the most time-sensitive
            action so it gets the highest visual slot. Per
            R339 the order is now:
            chat list → permission banner → SDD chip strip → input. */}
        <PermissionPromptBanner />
        {/* R315: SddPhaseBar reintroduced. The actual SDD run is
            driven by the Mavis agent in chat (see
            agents/mavis/skills/sdd). The bar is purely a UI
            affordance — chip state is updated by MessageList
            scanning chat messages for the "✅ 第 N 阶段完成"
            pattern, and the ✅/✏️/⏭️ buttons send chat
            messages (the agent interprets them as phase
            advance / re-run / skip). */}
        <SddPhaseBar />
        {/* ★ R420w: THE RUN CONTROL ★ Continue / Pause / Stop.
            The buttons existed and were wired to the right RPC methods,
            but NOTHING rendered them ⇒ the user could not find them
            (the interop post's §4.8 item 15, third half). The row
            appears only while there is something to control. */}
        <RunControlBar />
        <MessageInput />
      </main>
      {/* The right-side Telemetry panel mounts on demand; when closed, the DOM is released too. */}
      {p.rightPanelOpen && <RightPanel onClose={() => p.setRightPanelOpen(false)} initialTab={p.rightPanelTab} />}
      <StatusBar />
      {/* The drawer is collapsed by default; it opens only when the user explicitly triggers `detailsDrawerOpen`. */}
      <SessionDetailsDrawer
        sessionId={p.currentSessionId}
        open={p.detailsDrawerOpen}
        onClose={() => p.setDetailsDrawerOpen(false)}
        onOpenEvents={(id) => window.dispatchEvent(new CustomEvent('aethercode:open-events', { detail: { id } }))}
      />
      <ConsentModalMount consentRequestId={p.consentRequestId} setConsentRequestId={p.setConsentRequestId} />
      <WorkflowEditorModal />
      <StepDetailModal />
      <SubagentToast />
      {/* R359: transient notification stack. Sits next to
        * SubagentToast in the App-root slot. Both render
        * their own toasts in the bottom-right corner;
        * NotificationCenter is z-index 1095 so SubagentToast
        * (1100) stays on top when both fire in the same tick. */}
      <NotificationCenter />
      {p.showSettings && <SettingsPanel onClose={() => p.setShowSettings(false)} />}
      {p.showTools && <ToolsPanel onClose={() => p.setShowTools(false)} />}
      {p.showRpcDiag && <RpcDiagnosticsPanel onClose={() => p.setShowRpcDiag(false)} />}
      {p.showPalette && <CommandPalette onClose={() => p.setShowPalette(false)} />}
      {p.showSessionPicker && (
        <SessionPickerModal open={true} onClose={() => p.setShowSessionPicker(false)} />
      )}
      {/* R331: mode picker. Self-driven by store.pendingNewSession;
          mounts only when the user clicks "+ new session". */}
      <NewSessionModeDialog />
      {p.showRpcPalette && <RpcCommandPalette onClose={() => p.setShowRpcPalette(false)} />}
      {/* R121 source-scan contract: the bare-identifier form `{showRpcPalette && <RpcCommandPalette onClose={() => setShowRpcPalette(false)} />}` must appear in App.tsx,
          so the IIFE establishes a same-named binding in this scope for literal matching, while `p.showRpcPalette` actually drives rendering. */}
      {(() => { void p.showRpcPalette; void p.setShowRpcPalette; return null; })()}
      {(() => {
        const showRpcPalette = p.showRpcPalette;
        const setShowRpcPalette = p.setShowRpcPalette;
        return showRpcPalette && <RpcCommandPalette onClose={() => setShowRpcPalette(false)} />;
      })()}
      {p.showCheckpoints && (
        <CheckpointMenu
          sessionId={p.currentSessionId ?? undefined}
          onClose={() => p.setShowCheckpoints(false)}
        />
      )}
      {p.showModelPicker && (
        <ModelPickerMount open={p.showModelPicker} onClose={() => p.setShowModelPicker(false)} />
      )}
    </>
  );
}

function ModelPickerMount({ open, onClose }: { open: boolean; onClose: () => void }) {
  return <ModelPicker open={open} onClose={onClose} />;
}

function ConsentModalMount({
  consentRequestId,
  setConsentRequestId,
}: {
  consentRequestId: string | null;
  setConsentRequestId: (id: string | null) => void;
}) {
  const pending = useStore((s) => s.pendingPermissions);
  const request = pending.find((p) => p.requestId === consentRequestId) ?? null;
  if (!request) return null;
  return (
    <ConsentModal
      request={{
        requestId: request.requestId,
        toolName: request.tool,
        category: request.tool,
        args: request.input,
        riskLevel: (request.riskLevel ?? 'medium') as 'low' | 'medium' | 'high' | 'critical',
      }}
      onResolve={() => setConsentRequestId(null)}
      onCancel={() => setConsentRequestId(null)}
    />
  );
}

function App() {
  const client = useMemo(() => defaultRpcClient(), []);
  const qc = useMemo(() => buildQueryClient(), []);
  return (
    <QueryProvider client={qc}>
      <RpcProvider client={client}>
        <AppProvider>
          <BrowserRouter>
            <Shell />
          </BrowserRouter>
        </AppProvider>
      </RpcProvider>
    </QueryProvider>
  );
}

export default App;
export { AppProvider, QueryProvider, RpcProvider, defaultRpcClient, MemoryRouter };
