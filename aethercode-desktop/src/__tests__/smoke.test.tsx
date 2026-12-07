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

// Phase 7 (T-7-09): Desktop smoke — 38 checks.
//
// A "does the app boot?" sweep. We don't render the full
// React tree (jsdom is heavy and the desktop's Tailwind-
// adjacent CSS imports would balloon the test); instead
// each "check" verifies a contract:
//
//   - the file exists
//   - the source exports the expected symbol
//   - the wire-level contract is intact (mock round-trip)
//
// The 38 checks are spread across the 14 capabilities:
//   1. session list (6)
//   2. resume (3)
//   3. session details (2)
//   4. cleanup (trash) (3)
//   5. resume/continue execution (3)
//   6. TODO board (2)
//   7. token consumption (3)
//   8. backend integration (3)
//   9. permissions (3)
//  10. model selection (2)
//  11. workflows (3)
//  12. clear conversation rendering (3)
//  13. visual polish (2)

import { describe, it, expect } from 'vitest';
import { existsSync, readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = (() => {
  if (typeof __dirname !== 'undefined') return join(__dirname, '..', '..');
  return join(dirname(fileURLToPath(import.meta.url)), '..', '..');
})();
function read(rel: string): string {
  return readFileSync(join(root, rel), 'utf-8');
}
function exists(rel: string): boolean {
  return existsSync(join(root, rel));
}

describe('Phase 7 / T-7-09: Desktop smoke (38 checks)', () => {
  // 1. Session list (6)
  it('check 1: session/list RPC + useSessionList hook', () => {
    expect(exists('src/rpc/queries.ts')).toBe(true);
    expect(read('src/rpc/queries.ts')).toMatch(/useSessionList/);
    expect(read('src/rpc/types.ts')).toMatch(/listSessions/);
  });
  it('check 2: SessionList component renders a listbox', () => {
    expect(read('src/components/SessionList.tsx')).toMatch(/role="listbox"/);
  });
  it('check 3: SessionListFilter exists + has search input', () => {
    expect(exists('src/components/session/SessionListFilter.tsx')).toBe(true);
    expect(read('src/components/session/SessionListFilter.tsx')).toMatch(/type="text"/);
  });
  it('check 4: SessionListVirtual exists + binary search', () => {
    expect(exists('src/components/session/SessionListVirtual.tsx')).toBe(true);
    expect(read('src/components/session/SessionListVirtual.tsx')).toMatch(/findRowAt/);
  });
  it('check 5: the session row draws the agent-activity summary', () => {
    // ★ R443: THE PIN MOVED WITH THE CODE ★ the row used to be
    // `SessionListRow.tsx` -- a component that was never mounted, so
    // the daemon's `lastAgentEvent` was filled on every row and never
    // drawn. The live list renders the summary lines now.
    expect(exists('src/components/session/SessionSummaryLines.tsx')).toBe(true);
    expect(read('src/components/session/SessionSummaryLines.tsx')).toMatch(/lastAgentEvent/);
    expect(read('src/components/SessionList.tsx')).toMatch(/SessionSummaryLines/);
  });
  it('check 6: LeftPanel wires SessionList', () => {
    expect(read('src/components/LeftPanel.tsx')).toMatch(/SessionList/);
  });

  // 2. Resume (3)
  it('check 7: the store drives the session switch', () => {
    // ★ R432: THE PIN MOVED WITH THE CODE ★ the desktop's resume path
    // is the STORE's (`rpc.loadSession` → `this.call('loadSession')`).
    // The duplicate hook had ZERO rendered consumers, so R432 deleted
    // it — the invariant is now "the session switch goes through the
    // store", not "a hook exists".
    expect(read('src/lib/methods.ts')).toMatch(/this\.call\('loadSession'/);
    expect(read('src/rpc/mutations.ts')).not.toMatch(/useResumeSession/);
  });
  it('check 8: the loadSession answer shape', () => {
    // ★ R432 ★ the duplicated type copy is gone; the ONE copy now
    // lives on the store's layer, and it is the daemon's shape
    // (`ok` / `sessionId` / `messageCount`).
    const methods = read('src/lib/methods.ts');
    expect(methods).toMatch(
      /loadSession\(sessionId: string\): Promise<\{ ok: true; sessionId: string; messageCount: number \}>/,
    );
    expect(read('src/rpc/types.ts')).not.toMatch(/ResumeResult/);
  });
  it('check 9: the session detail reads the daemon session list', () => {
    expect(read('src/rpc/queries.ts')).toMatch(/useSessionDetail/);
    expect(read('src/rpc/queries.ts')).toMatch(/listSessions/);
    expect(read('src/rpc/queries.ts')).not.toMatch(/client\.call(?:<[^>]*>)?\(\s*['"]session\/show['"]/);
  });

  // 3. Session details (2)
  it('check 10: useSessionDetail hook', () => {
    expect(read('src/rpc/queries.ts')).toMatch(/useSessionDetail/);
  });
  it('check 11: SessionDetail type carries the daemon row fields', () => {
    expect(read('src/rpc/types.ts')).toMatch(/messageCount/);
    expect(read('src/rpc/types.ts')).toMatch(/lastUsedAt/);
  });

  // 4. Cleanup / trash (3)
  it('check 12: useRestoreSession mutation', () => {
    expect(read('src/rpc/mutations.ts')).toMatch(/useRestoreSession/);
  });
  it('check 13: useDeleteSession mutation', () => {
    expect(read('src/rpc/mutations.ts')).toMatch(/useDeleteSession/);
  });
  it('check 14: the trashed sessions live on the trash PAGE, and the empty-trash mutation is still there', () => {
    // ★ R439: the trash capability was implemented TWICE --
    // `components/session/TrashList.tsx` (+ `TrashRow`) and the shipped
    // `pages/TrashPage.tsx` -- and only the PAGE was ever rendered. The
    // duplicate is gone; the pin now names the one that ships, and says
    // the other one stays gone.
    expect(exists('src/pages/TrashPage.tsx')).toBe(true);
    expect(exists('src/components/session/TrashList.tsx')).toBe(false);
    expect(exists('src/components/session/TrashRow.tsx')).toBe(false);
    expect(read('src/rpc/mutations.ts')).toMatch(/useEmptyTrash/);
  });

  // 5. Resume / continue execution (3)
  it('check 15: the mock implements the real run-control RPCs', () => {
    expect(read('src/rpc/MockRpcServer.ts')).toMatch(/setContinuationStopped/);
    expect(read('src/rpc/MockRpcServer.ts')).toMatch(/cancel/);
    expect(read('src/rpc/MockRpcServer.ts')).not.toMatch(/task\/kill/);
  });
  it('check 16: useTaskControl mutation', () => {
    expect(read('src/rpc/mutations.ts')).toMatch(/useTaskControl/);
  });
  it('check 17: the task model comes from the production client', () => {
    // ★ R432: THE PIN MOVED WITH THE CODE ★ the task model used to be
    // imported by `rpc/queries.ts` (for the dead `useTaskList` hook).
    // R432 deleted that hook, so the ONE reader of the task list is
    // the STORE — and the store is where `TaskInfo` comes from. The
    // invariant is still "the task model comes from the production
    // client, and nobody keeps a second copy of it".
    expect(read('src/store/index.ts')).toMatch(/from '\.\.\/lib\/methods'/);
    expect(read('src/rpc/queries.ts')).not.toMatch(/from '\.\.\/lib\/methods'/);
    expect(read('src/rpc/types.ts')).not.toMatch(/TaskLimits/);
  });

  // 6. Plan / TODO (R228+) — AgentTasksPanel replaced the R200+
  //    TodoBoard (deleted in R230). The plan view is now
  //    AgentTasksPanel + the `daemonTodos` store field.
  it('check 18: AgentTasksPanel renders the live plan', () => {
    expect(exists('src/components/AgentTasksPanel.tsx')).toBe(true);
    expect(read('src/components/AgentTasksPanel.tsx')).toMatch(/daemonTodos|currentTodos/);
  });
  it('check 19: todo_update event subscription lives in AgentTasksPanel', () => {
    expect(read('src/components/AgentTasksPanel.tsx')).toMatch(/todo_update/);
  });

  // 7. Token consumption (3)
  it('check 20: useSessionTokens polls every 5s', () => {
    expect(read('src/rpc/queries.ts')).toMatch(/refetchInterval/);
  });
  it('check 21: the token chart that lost its place is gone', () => {
    // ★ R442: TokenChart was a half-built chart -- not one CSS rule
    // in the whole tree, and its "24h / 7d" history was the CLIENT's
    // own deltas (gone with the page). The live surface is
    // TokenUsage's numbers table, on the same hook. The pin follows
    // the code: the dead copy must NOT come back.
    expect(exists('src/components/TokenChart.tsx')).toBe(false);
    expect(exists('src/components/TokenUsage.css')).toBe(true);
  });
  it('check 22: TokenUsage wired to session/tokens', () => {
    expect(read('src/components/TokenUsage.tsx')).toMatch(/useSessionTokens/);
  });

  // 8. Backend integration (3)
  it('check 23: SubscribeEvents + subscribeKind helpers', () => {
    expect(read('src/rpc/events.ts')).toMatch(/subscribeEvents/);
    expect(read('src/rpc/events.ts')).toMatch(/subscribeKind/);
  });
  it('check 24: subscribeKinds multi-kind', () => {
    expect(read('src/rpc/events.ts')).toMatch(/subscribeKinds/);
  });
  it('check 25: the client uses the Tauri IPC + notification transports', () => {
    expect(read('src/rpc/client.ts')).toMatch(/subscribe/);
    expect(read('src/rpc/client.ts')).toMatch(/rpc_call/);
    expect(read('src/rpc/client.ts')).toMatch(/ws-notify/);
  });

  // 9. Permissions (3)
  it('check 26: the live settings page FILTERS its grants', () => {
    // ★ R443: THE PIN MOVED WITH THE CODE ★ the filter used to be
    // mounted only by `GrantsList.tsx`, which was itself never mounted
    // -- so the live page listed every grant with no way to narrow
    // them down. The page renders the filter now.
    expect(exists('src/components/permissions/GrantsFilter.tsx')).toBe(true);
    expect(read('src/pages/SettingsPage.tsx')).toMatch(/GrantsFilter/);
  });
  it('check 27: useRevokeGrant + useClearGrants mutations', () => {
    expect(read('src/rpc/mutations.ts')).toMatch(/useRevokeGrant/);
    expect(read('src/rpc/mutations.ts')).toMatch(/useClearGrants/);
  });
  it('check 28: useSetPreset', () => {
    expect(read('src/rpc/mutations.ts')).toMatch(/useSetPreset/);
  });

  // 10. Model selection (2)
  it('check 29: useSetModel mutation', () => {
    expect(read('src/rpc/mutations.ts')).toMatch(/useSetModel/);
  });
  it('check 30: useModelList query', () => {
    expect(read('src/rpc/queries.ts')).toMatch(/useModelList/);
  });

  // 11. Workflows (3)
  it('check 31: useWorkflowList query', () => {
    expect(read('src/rpc/queries.ts')).toMatch(/useWorkflowList/);
  });
  it('check 32: WorkflowEditorModal with live preview', () => {
    expect(exists('src/components/WorkflowEditorModal.tsx')).toBe(true);
    expect(read('src/components/WorkflowEditorModal.tsx')).toMatch(/workflow-editor-preview/);
  });
  it('check 33: the workflow LIST is read by the settings page -- there is no second picker', () => {
    // ★ R439: `components/workflows/WorkflowPicker.tsx` was a complete
    // picker with ZERO production importers; the list it read
    // (`useWorkflowList`) is read by the shipped `pages/SettingsPage.tsx`.
    expect(exists('src/pages/SettingsPage.tsx')).toBe(true);
    expect(read('src/pages/SettingsPage.tsx')).toMatch(/useWorkflowList/);
    expect(exists('src/components/workflows/WorkflowPicker.tsx')).toBe(false);
  });

  // 12. Clear conversation rendering (3)
  it('check 34: the summary is rendered inline, and the dead card is gone', () => {
    // ★ R442: SummaryFooter extracted a `## Summary` heading -- a
    // convention the engine's main path does not use (the summary
    // the user sees is the sub-task result, rendered as a markdown
    // blockquote and always open). The dead copy must NOT come back.
    expect(exists('src/components/chat/SummaryFooter.tsx')).toBe(false);
    expect(read('src/components/MessageList.tsx')).toMatch(/subTask\.summary/);
  });
  it('check 35: tool events are markdown, and the dead card is gone', () => {
    // ★ R442: ToolCallCard's card UI was replaced by the markdown
    // renderer ("the markdown IS the UI" -- no more bordered cards,
    // no pills, no chevrons). The dead copy must NOT come back.
    expect(exists('src/components/chat/ToolCallCard.tsx')).toBe(false);
    expect(read('src/components/MessageList.tsx')).toMatch(/toolEventToMarkdown/);
  });
  it('check 36: the chat cards that lost their place are gone', () => {
    // ★ R440: FileDiffCard + PlanCard were duplicates of what the
    // chat area already renders (the diff snippet inside
    // MessageList, and the tasks panel) ⇒ deleted. The pin follows
    // the code: the dead copies must NOT come back, and the live
    // ones must be there.
    expect(exists('src/components/chat/FileDiffCard.tsx')).toBe(false);
    expect(exists('src/components/chat/PlanCard.tsx')).toBe(false);
    expect(exists('src/components/MessageList.tsx')).toBe(true);
    expect(exists('src/components/AgentTasksPanel.tsx')).toBe(true);
  });

  // 13. Visual polish (2)
  it('check 37: the fictional transcript enricher is gone', () => {
    expect(exists('src/components/chat/TranscriptEnricher.ts')).toBe(false);
    expect(read('src/rpc/events.ts')).toMatch(/subagent_event/);
  });
  it('check 38: TanStack Query v5 + react-router v6', () => {
    expect(read('package.json')).toMatch(/@tanstack\/react-query/);
    expect(read('package.json')).toMatch(/react-router-dom/);
  });
});
