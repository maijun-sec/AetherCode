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

/**
 * THE RIGHT PANEL'S TAB VOCABULARY — ONE COPY.
 *
 * ★ WHY THIS FILE EXISTS ★ the vocabulary was written down THREE times
 * and the three copies had already drifted:
 *
 *  - `App.tsx` declared its own union of FIVE tabs;
 *  - `RightPanel.tsx` declared its own union of SEVEN (the panel's own
 *    list — it had two more tabs than the caller knew about);
 *  - `AppContext.tsx` declared a union of FIVE that named THREE TABS
 *    THAT DO NOT EXIST (`todos`, `tokens`, `details`) and missed four
 *    that do (`plan`, `kanban`, `agents`, `worktrees`, `eval`).
 *
 * ⇒ three copies, three answers to "what tabs are there?". The
 *   context's copy was worse than useless: it was DEAD state (nothing
 *   ever read it — the panel's tab lives in `App.tsx`'s local state)
 *   AND it advertised tabs that are not on the strip.
 *
 * ★ THE RULE ★ a vocabulary that names a set of things belongs in ONE
 * place, and everything that names or uses it imports it from there. A
 * second union is a second answer, and the two answers disagree the
 * first time somebody adds a tab to one of them.
 */
export type RightPanelTab =
  | 'telemetry'
  | 'plan'
  | 'kanban'
  | 'subagents'
  | 'agents'
  | 'worktrees'
  | 'eval'
  | 'skills';

/** the tab strip's labels — also one copy (the strip renders from it). */
export const RIGHT_PANEL_TAB_LABELS: Record<RightPanelTab, string> = {
  telemetry: 'Telemetry',
  plan: 'Plan',
  kanban: 'Tasks',
  subagents: 'Subagents',
  agents: 'Agents',
  worktrees: 'Worktrees',
  eval: 'Eval',
  skills: 'Skills',
};

/** the tabs, in the order the strip shows them. */
export const RIGHT_PANEL_TABS: readonly RightPanelTab[] = [
  'telemetry',
  'plan',
  'kanban',
  'subagents',
  'agents',
  'worktrees',
  'eval',
  'skills',
];
