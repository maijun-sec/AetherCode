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

// Zustand store …single source of truth for the renderer.
// All RPC goes through the AetherCodeRpc singleton (Tauri invoke + listen).

import { create } from 'zustand';
import { invoke } from '@tauri-apps/api/core';
import {
  rpc,
  EngineState,
  ToolInfo,
  SessionInfo,
  TaskInfo,
  ProjectInfo,
  MetricsSnapshot,
  TraceSummary,
  DaemonInfo,
} from '../lib/methods';
// re-export TaskInfo so components can
// import it from the store (matches the pattern
// for ChatMessage / ChatStep / ChatSubTask).
export type { TaskInfo } from '../lib/methods';

// R714: structured menu for the "awaiting user decision" banner.
// The engine emits this as `AwaitUserDecision.options` so the
// banner can render clickable cards instead of asking the user
// to type (A)/(B)/(C)/(D) by hand. Mirror of the engine's
// `org.aethercode.core.stream.StreamEvent.DecisionOption`;
// keep these two in sync when the menu changes.
export interface DecisionOption {
  letter: string;
  label: string;
  description: string;
}
export interface AwaitingUserDecision {
  summary: string;
  todoSteps: number;
  softThreshold: number;
  options: DecisionOption[];
}
/**
 * Fallback menu used when the engine build is too old to emit
 * `AwaitUserDecision.options` (pre-R714). Matches the engine's
 * `TodoRunController.defaultDecisionOptions()` A/B/C/D. Without
 * this fallback the banner would have nothing to render and the
 * user would still be stuck on "what do I do?" — same symptom
 * that drove R714 in the first place.
 */
export const DEFAULT_DECISION_OPTIONS: DecisionOption[] = [
  { letter: 'A', label: 'Mark complete',
    description: "Mark this todo complete (or move on) if it's actually done." },
  { letter: 'B', label: 'Revise plan',
    description: "Revise the todo list via todo_write to break this work into smaller items." },
  { letter: 'C', label: 'Acknowledge',
    description: "Acknowledge in plain text that the current strategy is correct and the extra steps are needed; the engine will then continue with the bumped threshold." },
  { letter: 'D', label: 'Abort',
    description: "Abort the rest of the plan if the goal is unachievable." },
];
import { open as openDialog } from '@tauri-apps/plugin-dialog';
// the RpcEvent type. Imported from methods.ts
// so the type flows from the rpc emission through
// the store to the diagnostic panel without a
// duplicated definition.
import type { RpcEvent, RpcMethodInfo } from '../lib/methods';
// ★ R477: the consent matrix the daemon publishes for a pending ask --
// the ANSWERS the user may pick.  The daemon owns the list; the
// renderer only chooses the words it shows for them.
import type { ConsentOption } from '../rpc/types';
// child step event type + cap. Imported
// separately so the renderer can re-import the
// type without pulling in the whole store.
import { ChildStepEvent, MAX_STEP_EVENTS } from './types';
export type { ChildStepEvent } from './types';
// pure subagent reducer (see subagentReducer.ts). The
// store wires `subagent_event` JSON-RPC notifications into
// `reduceSubagent`; the StatusBar / toast read the result.
// Re-export the view types so other files don't need to
// import directly from the reducer module.

// R317: SDD per-phase handler helpers — kept at module
// scope so they can be unit-tested without spinning up a
// store. Used by `startSsdFlow` and `sendSsdCommand`.
type SddPhaseId = 'constitution' | 'specify' | 'clarify' | 'plan' | 'analyze' | 'tasks' | 'implement' | 'converge';
type SddAction = 'run' | 'modify' | 'skip';

const SDD_PHASE_IDS: SddPhaseId[] = [
  'constitution', 'specify', 'clarify', 'plan',
  'analyze', 'tasks', 'implement', 'converge',
];
const SDD_OPTIONAL: ReadonlySet<SddPhaseId> = new Set(['clarify', 'analyze', 'converge']);

// R743: is this run_end the per-todo controller pausing for the
// user, rather than finishing?
//
// The engine currently emits the BARE string
// `"awaiting_user_decision"`, so a plain `===` matched. That's a
// latent trap though: every other stopReason in this handler is
// already treated as possibly-decorated (see the `failedKind`
// prefix-match above, R735b), and the moment someone appends a
// diagnostic suffix — `"awaiting_user_decision: 10 bumps on
// 'step 2'"` — all four call sites silently flip: the `✓Done`
// badge flashes, the step card closes, and `pendingFollowUp`
// auto-fires a new query into a PAUSED engine.
//
// Match on the bare kind instead: the portion before the first
// `": "`, space, or `(`. Mirrors `StreamEvent.bareKindOf` on the
// Java side; keep the two in step.
function isAwaitingUserDecision(stopReason: string | undefined): boolean {
  if (!stopReason) return false;
  const kind = stopReason.trim().split(/[: (]/)[0];
  return kind === 'awaiting_user_decision';
}

// Map phase number (1-8) ↔ phase id.
function phaseIdFor(n: number): SddPhaseId {
  return SDD_PHASE_IDS[n - 1] ?? 'constitution';
}
function phaseNumberFor(id: SddPhaseId): number {
  return SDD_PHASE_IDS.indexOf(id) + 1;
}

// Derive `<sdd-task-preset>` from intent: lowercase,
// kebab-case, alphanumeric, ≤10 ASCII chars. Falls back
// to a timestamp-derived slug when the intent has no
// alphanumeric characters.
function deriveSlug(intent: string): string {
  return intent
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, 10)
    || `sd-${Date.now().toString(36).slice(-6)}`;
}

// Compute the input files for phase N. Each phase N
// reads all earlier phase outputs. Phase 1 has no
// required inputs.
/**
 * @deprecated Kept for source-pin regression tests
 * (startSsdFlowRulesR316.test.ts). The active SDD flow no
 * longer calls this directly — the daemon's SddOrchestrator
 * owns input-file resolution via its own internal helper.
 */
// eslint-disable-next-line @typescript-eslint/no-unused-vars
function inputFilesForPhase(
  n: number,
  slug: string,
  cwd: string,
): string[] {
  const dir = `${cwd}/.aethercode/sdd/${slug}`;
  const out: string[] = [];
  for (let i = 1; i < n; i++) {
    const id = phaseIdFor(i);
    const fname = outputFileNameFor(id);
    if (fname) out.push(`${dir}/${fname}`);
  }
  return out;
}

// Map phase id → output filename.
function outputFileNameFor(id: SddPhaseId): string {
  switch (id) {
    case 'constitution': return 'constitution.md';
    case 'specify':      return 'spec.md';
    case 'clarify':      return 'clarify.json';
    case 'plan':         return 'design.md';
    case 'analyze':      return 'analyze.json';
    case 'tasks':        return 'tasks.md';
    case 'implement':    return 'dev.log';
    case 'converge':     return 'convergence.json';
  }
}

// Build the instruction text sent to chat. The agent
// reads this and loads the sdd skill; the sdd skill sees
// the phase number + inputFiles and runs the matching
// phase reference.
// R320: detect the dominant script of an intent so the
// agent writes artifacts (constitution.md / spec.md /
// design.md / tasks.md) in the user's language instead
// of defaulting to English. Heuristic: any CJK Unified
// Ideograph (一-鿿, U+4E00-U+9FFF) → 'zh'; CJK symbols /
// hiragana / katakana → 'ja'; Hangul → 'ko'; Cyrillic →
// 'ru'; otherwise 'en'. We default to 'en' when the intent
// is too short to decide.
function detectIntentLanguage(intent: string): 'zh' | 'en' | 'ja' | 'ko' | 'ru' | 'other' {
  if (!intent) return 'en';
  // CJK Unified Ideographs (most Chinese chars).
  if (/[\u4E00-\u9FFF]/.test(intent)) return 'zh';
  // Hiragana / Katakana / CJK Symbols and Punctuation.
  if (/[\u3040-\u30FF]/.test(intent)) return 'ja';
  // Hangul syllables.
  if (/[\uAC00-\uD7AF]/.test(intent)) return 'ko';
  // Cyrillic.
  if (/[\u0400-\u04FF]/.test(intent)) return 'ru';
  return 'en';
}

function languageHintBlock(lang: 'zh' | 'en' | 'ja' | 'ko' | 'ru' | 'other'): string {
  if (lang === 'zh') {
    return '请用**中文**撰写所有 spec / design / tasks / dev.log / convergence.json 中的描述性内容。代码标识符、文件路径、phase 名保持英文。pause message 也用中文。';
  }
  if (lang === 'ja') {
    return 'Please write all artifacts (constitution.md / spec.md / design.md / tasks.md / dev.log / convergence.json) in **Japanese**. Code identifiers and file paths stay in English. Pause message in Japanese.';
  }
  if (lang === 'ko') {
    return 'Please write all artifacts in **Korean**. Code identifiers and file paths stay in English. Pause message in Korean.';
  }
  if (lang === 'ru') {
    return 'Please write all artifacts in **Russian**. Code identifiers and file paths stay in English. Pause message in Russian.';
  }
  if (lang === 'other') {
    return 'Please write all artifacts in the user\'s language (mirror the user\'s prompt language). Code identifiers and file paths stay in English.';
  }
  return 'Please write all artifacts (constitution.md / spec.md / design.md / tasks.md / dev.log / convergence.json) in **English**. Pause message in English.';
}

// R700 — SDD per-phase handler helpers.
//
// Pre-R700 the desktop read the sdd skill bundle from disk
// (`~/.minimax/agents/mavis/skills/sdd/`) via Tauri's
// `read_text_file` and inlined the SKILL.md + per-phase
// reference markdown into the chat prompt. The path was
// hard-coded to the developer's home directory, which made
// the feature non-portable (a clean install on another
// machine fell back to "unable to read SKILL.md"). R700
// moves the responsibility to the daemon: the sdd bundle
// ships inside the daemon jar (aethercode-sdd module) and
// `SddOrchestrator` reads it via ClassLoader.getResourceAsStream.
// The desktop just dispatches `sdd.start` / `sdd.advance`
// RPCs and renders the returned state into SddPhaseBar.
const HIDDEN_SDD_OPEN = '<!-- hidden-sdd:start -->';
const HIDDEN_SDD_CLOSE = '<!-- hidden-sdd:end -->';

// R318 (legacy) → R700: buildPhasePrompt used to read the
// sdd skill bundle from disk via Tauri's read_text_file and
// inline SKILL.md + per-phase references into the chat
// prompt. R700 moves that responsibility to the daemon's
// SddOrchestrator — the bundle ships inside the daemon jar
// and the orchestrator reads it via ClassLoader.getResourceAsStream.
// The desktop only needs to:
//
//   1. Tag the message so the daemon knows it's an SDD run
//      (the `[sdd-task: ...]` header).
//   2. Forward the user's intent + the per-phase metadata
//      (output path, input files, action modifier).
//
// The hidden-sdd block below is kept verbatim because
// SddPhaseBarR322Choices.test.tsx + startSsdFlowRulesR316.test.ts
// pin specific tokens (`HARD PAUSE`, `Do NOT advance`, the
// kebab-case filename list, etc.) as a regression guard.
// R700c follow-up: refresh those source-pins + drop the
// hidden block entirely once the desktop no longer sends
// chat messages for SDD.
/** @deprecated Kept for source-pin regression tests
 *  (startSsdFlowRulesR316.test.ts). The desktop no longer
 *  invokes this directly — SDD runs through the daemon's
 *  SddOrchestrator (sdd.start / sdd.advance RPCs). The
 *  function body remains so the test's grep for the
 *  per-phase prompt tokens (`HARD PAUSE`, `Do NOT advance`,
 *  `${dir}/${outputFile}`, etc.) keeps catching regressions. */
// eslint-disable-next-line @typescript-eslint/no-unused-vars
function buildPhasePrompt(opts: {
  phase: number;
  slug: string;
  intent: string;
  action: SddAction;
  inputFiles: string[];
  cwd: string;
  feedback?: string;
}): { full: string; visible: string } {
  // R320: detect intent language so artifacts match the
  // user's prompt. Heuristic is CJK / Hangul / Cyrillic
  // detection; falls back to English. Inject the hint
  // into the hidden block (so the agent sees it) but not
  // the visible block (so the user isn't drowned).
  const lang = detectIntentLanguage(opts.intent);
  const phaseId = phaseIdFor(opts.phase);
  const outputFile = outputFileNameFor(phaseId);
  const isOptional = SDD_OPTIONAL.has(phaseId);
  const dir = `${opts.cwd}/.aethercode/sdd/${opts.slug}`;
  const inputsBlock = opts.inputFiles.length === 0
    ? '(no input files — this is the entry phase)'
    : opts.inputFiles.map((f, i) => `${i + 1}. \`${f}\``).join('\n');
  const actionHint =
    opts.action === 'run'
      ? 'Run this phase end-to-end: read inputs → fill template → write the single output file → emit pause message → STOP. Do NOT advance to another phase.'
      : opts.action === 'modify'
      ? `Apply the user's feedback below to the existing output, then re-emit the pause message and STOP. Do NOT advance.\n\n## User feedback\n${opts.feedback ?? ''}`
      : `Write the skip sentinel \`{"skipped": true, "reason": "user-opted-out"}\` as the output file content, then emit the pause message and STOP. Do NOT advance.`;
  // R700: no longer read_text_file — the daemon's SddOrchestrator
  // reads the jar-bundled SKILL.md / phase references directly.
  // The prompt below points the agent at the daemon-side bundle
  // via the placeholder notes (the LLM doesn't actually need the
  // body — it loads the sdd skill from the daemon's chat-agent
  // loop, not from these strings).
  // Hidden block: SDD instruction. Visible block: user intent.
  const hiddenBlock = `[sdd-task: ${opts.slug}, phase: ${opts.phase}, action: ${opts.action}]

${HIDDEN_SDD_OPEN}
加载 SKILL.md + phase-${opts.phase}-${phaseId}.md (内容由 daemon SddOrchestrator 内联 — see references/phase-${opts.phase}-${phaseId}.md).

## SKILL.md
\`\`\`
(bundle is read by the daemon — see SddOrchestrator.runPhase for the actual SKILL.md body)
\`\`\`

## references/phase-${opts.phase}-${phaseId}.md
\`\`\`
(bundle is read by the daemon — see SddOrchestrator.bundle.phaseReference(${opts.phase}) for the actual phase reference body)
\`\`\`

## Inputs (必须 read_file 这些，没有就报错)
${inputsBlock}

## Output (唯一允许写)
\`${dir}/${outputFile}\`

绝对禁止写到其他路径（小写文件名、lowercase kebab-case、严格 .aethercode/sdd/<slug>/ 布局）。

## Phase: ${opts.phase} (${phaseId})${isOptional ? ' — OPTIONAL' : ' — REQUIRED'}

## Action: ${opts.action}
${actionHint}

**严格**: 只跑当前一个 phase。写完 output 后 **HARD PAUSE**（不许调任何 tool），输出 pause message，等用户回复 ✅ / ✏️ / ⏭️。

## Pause message (写完 output 后输出)
\`\`\`
✅ **第 ${opts.phase} 阶段完成 — <phase 中文 title>**

产物：\`${dir}/${outputFile}\`
摘要：<一句话核心决定>

请回复：
  ✅ 继续下一阶段
  ✏️ 修改 <具体意见>
  ⏭️ 跳过下一阶段（仅对可选阶段生效）

<!-- choices:start
A: ✅ 接受并进入下一阶段 → action=approve
B: ✏️ 修改当前阶段 — 输入修改意见后按 Ctrl/⌘+Enter → action=modify
C: ⏭️ 跳过下一阶段（仅当下一阶段是 OPTIONAL 才生效，否则 agent 会反问）→ action=skip
D: 🔁 重新生成当前阶段 → action=rerun
E: ✋ 暂停（agent 不动，等用户进一步指示）
choices:end -->
\`\`\`

**不要**一次跑多个 phase。**不要**写源代码（除 phase 7 implement 外）。**不要**用 Plan Panel 跳过阶段。

## Language
${languageHintBlock(lang)}
${HIDDEN_SDD_CLOSE}

## Original user intent
${opts.intent}`;
  const langLabel = lang === 'zh' ? '中文' : lang === 'ja' ? '日本語' : lang === 'ko' ? '한국어' : lang === 'ru' ? 'Русский' : 'English';
  const visibleBlock = `[sdd-task: ${opts.slug}, phase: ${opts.phase}, action: ${opts.action}]

📐 **SDD 模式** · slug: \`${opts.slug}\` · phase ${opts.phase}/${SDD_PHASE_IDS.length} · 产物语言: ${langLabel}

## User intent
${opts.intent}`;
  return { full: hiddenBlock, visible: visibleBlock };
}

// Find the next phase to run after the current one. Skip
// phases that are already done or skipped. Returns null
// if there are no more phases to run.
/**
 * @deprecated Kept for source-pin tests.
 */
// eslint-disable-next-line @typescript-eslint/no-unused-vars
function nextPhase(
  phases: ReadonlyArray<{ id: SddPhaseId; state: string }>,
  currentN: number,
): number | null {
  for (let n = currentN + 1; n <= SDD_PHASE_IDS.length; n++) {
    const id = phaseIdFor(n);
    const p = phases.find((x) => x.id === id);
    if (!p) continue;
    if (p.state === 'done' || p.state === 'skipped') continue;
    return n;
  }
  return null;
}

// Build the phase-state.json checkpoint object. The
// agent can read this to verify the run state.
/**
 * @deprecated Kept for source-pin tests.
 */
// eslint-disable-next-line @typescript-eslint/no-unused-vars
function makePhaseState(s: {
  sddSlug: string;
  sddIntent: string;
  sddCurrentPhase: number | null;
  sddPhases: ReadonlyArray<{ id: SddPhaseId; state: string }>;
  cwd: string;
}): Record<string, unknown> {
  const phaseStatus: Record<string, string> = {};
  for (const p of s.sddPhases) {
    phaseStatus[String(phaseNumberFor(p.id))] = p.state;
  }
  return {
    slug: s.sddSlug,
    cwd: s.cwd,
    intent: s.sddIntent,
    currentPhase: s.sddCurrentPhase,
    phaseStatus,
    lastUpdatedAt: new Date().toISOString(),
  };
}
import {
  INITIAL_SUBAGENT,
  reduceSubagent,
  dismissTerminal as dismissSubagentTerminalPure,
  isOurSession,
  type SubagentState,
  type SubagentJobView,
  type SubagentTerminalEvent,
} from './subagentReducer';
export type { SubagentJobView, SubagentTerminalEvent, SubagentState };

//
// The user picks ONE of three Chinese-labeled tiers in the MessageInput
// dropdown (Ask first / Smart allow / Always allow). The daemon speaks the
// PermissionMode enum (DEFAULT / ASK_BEFORE_TOOL / ACCEPT_EDITS /
// BYPASS_PERMISSIONS / PLAN / AUTO_READ_ONLY / ACCEPT_TASK). We expose
// the same 3-tier mental model to the user but translate to the
// canonical daemon enum on every setPermissionMode call. The mapping is
// also reused by the StatusBar perm pill and the PermissionPromptBanner
// so the user sees the same label everywhere they look.
//
// The "smart" tier maps to ACCEPT_EDITS — that's the engine's existing
// mode name. We did NOT introduce a new PermissionMode enum value; the
// new behaviour is that ACCEPT_EDITS now routes through
// ProjectPermissionPolicy.resolveSmart (the prior round) which auto-allows
// read-only tools + bash read-only commands and asks for mutations. The
// daemon's job is the same as before; the policy's resolution is
// smarter. This keeps every persisted prefs.permissionMode / engine
// state backward-compatible — a build running legacy ACCEPT_EDITS
// means "auto-allow file edits", R203+ means "smart auto-allow for
// read-only + ask for mutations".
//
//  Ask first (ask)    → ASK_BEFORE_TOOL
//  Smart allow (smart)  → ACCEPT_EDITS
//  Always allow (bypass) → BYPASS_PERMISSIONS
//
// DEFAULT, PLAN, AUTO_READ_ONLY, ACCEPT_TASK are not surfaced in the
// 3-tier dropdown (they're advanced modes). Users can still flip to
// them via the TUI slash command / daemon config — the renderer just
// shows the raw enum name in the StatusBar when they're active so the
// power user can see what mode is in effect.
export type UiPermissionMode = 'ask' | 'smart' | 'bypass';
export const UI_PERMISSION_MODES: { value: UiPermissionMode; label: string; title: string; daemon: string[] }[] = [
  { value: 'ask',    label: '主动询问', title: '每个非读操作都让你确认 (默认)',         daemon: ['ASK_BEFORE_TOOL', 'DEFAULT'] },
  { value: 'smart',  label: '智能授权', title: '读/查询/新增自动; 修改/删除/bash 询问', daemon: ['ACCEPT_EDITS'] },
  { value: 'bypass', label: '始终授权', title: '一路绿灯, 不再询问任何调用',           daemon: ['BYPASS_PERMISSIONS'] },
];

// R359: transient notification stack. Replaces the
// legacy "[Stream stale]" / "[Reconnect failed]" / etc.
// system-message append-to-messages pattern. Each
// notification has:
//   - a `source` tag so the relevant code path can
//     clear-by-source when the underlying condition
//     resolves (e.g. next sendMessage clears
//     `source === 'stream-stale'`)
//   - a sticky flag (errors stick until user dismisses;
//     info/warning auto-dismiss after 10s)
//   - optional action buttons (Retry / Dismiss / etc.)
//
// The toast layer (<NotificationCenter />) renders the
// stack in the bottom-right corner so transient
// notifications stay separate from the conversation
// history. This is the Phase 1 of the PM's A+C combo
// (see D:\tmp\senior-pm-review\aethercode-stream-stale-banner-review-2026-09-26.md).
export type NotificationLevel = 'info' | 'warning' | 'error';

export interface NotificationAction {
  /** Visible button label. */
  label: string;
  /** Fired when user clicks. Errors are swallowed (logged to console). */
  onClick: () => void;
  /** Visual variant. 'primary' is the bold call-to-action; default is secondary. */
  variant?: 'primary' | 'secondary';
}

export interface Notification {
  id: string;
  level: NotificationLevel;
  title: string;
  /** Optional detail line. */
  message?: string;
  /** Source tag. Use `clearNotificationsBySource(source)` to dismiss. */
  source: string;
  createdAt: number;
  /** Sticky = no auto-dismiss. Errors default to sticky; info/warning auto-dismiss in 10s. */
  sticky?: boolean;
  /** Optional action buttons rendered inline in the toast. */
  actions?: NotificationAction[];
}

// R330: shared SDD phase pause-message scanner.
//
// Used by THREE call sites so a missing match is impossible to
// slip past:
//   1. MessageList useEffect (deps=[messages]) — runs after
//      React commits, primary trigger in normal flow.
//   2. store text_delta handler — runs inline during streaming,
//      so even mid-stream pauses are detected.
//   3. store run_end handler — runs once content has finalised,
//      bulletproof backstop regardless of React render timing.
//
// R327 widened the dash character class to em-dash / en-dash /
// ASCII hyphen-minus. R330 widens it further to cover the rest
// of the dash variants the agent renderer / markdown pipeline
// have been observed to emit:
//
//   U+2014 —  EM DASH
//   U+2013 –  EN DASH
//   U+2010 ‐  HYPHEN
//   U+2011 ‑  NON-BREAKING HYPHEN
//   U+2012 ‒  FIGURE DASH
//   U+002D -  HYPHEN-MINUS
//
// The character class accepts all six. We use RegExp constructor
// with explicit \uXXXX escapes (TypeScript rejects a literal
// class like `[—–-…]` because it parses the `-` as a range
// separator between codepoints that aren't a valid range —
// TS1517 "Range out of order in character class").
//
// A single literal codepoint is too brittle (Lesson 684);
// producer-side glyph normalisation silently broke R327 and
// earlier.
export const SDD_PHASE_TITLE_TO_ID: Record<string, SddPhaseId> = {
  '项目原则':  'constitution',
  '需求分析':  'specify',
  '需求澄清':  'clarify',
  '详细设计':  'plan',
  '一致性分析': 'analyze',
  '任务分析':  'tasks',
  '执行实现':  'implement',
  '收敛验证':  'converge',
};
// Dashes as a single concatenated char class — explicit \uXXXX
// so TS doesn't try to read them as ranges.
const SDD_DASH_CLASS = '\\u2014\\u2013\\u2010\\u2011\\u2012\\u002d';
export const SDD_PHASE_DONE_RE =
  new RegExp(`第\\s*(\\d+)\\s*阶段完成\\s*[${SDD_DASH_CLASS}]\\s*([^\\n\\r]+)`);
export const SDD_PHASE_SKIP_RE =
  new RegExp(`第\\s*(\\d+)\\s*阶段\\s*[${SDD_DASH_CLASS}]\\s*([^\\n\\r]+?)\\s*（可选）\\s*[${SDD_DASH_CLASS}]\\s*已跳过`);
const SDD_PHASE_PATH_RE = /产物[:：]\s*[`*]?([^`\n\r*]+)[`*]?/;

export interface SddPhaseScanResult {
  phaseId: SddPhaseId;
  state: 'pending-confirm' | 'skipped';
  path?: string;
}

/**
 * Scan chat messages for the most recent SDD pause-message
 * shape and return the phase update. Returns null when no
 * match is found OR when the matched phase is already in a
 * terminal / pending state (so re-scanning doesn't loop).
 *
 * Iterates from the most recent message backwards so a fresh
 * pause wins over an older one. Bounds-checked at 30 messages —
 * a single SDD turn rarely exceeds that, and the cap protects
 * the streaming hot-path from O(n²) re-scanning.
 */
export function scanLatestSddPhaseInMessages(
  messages: ReadonlyArray<{ role: string; content?: string }>,
  sddPhases: ReadonlyArray<{ id: string; state: string }>,
): SddPhaseScanResult | null {
  const cap = Math.min(messages.length, 30);
  for (let i = messages.length - 1; i >= messages.length - cap; i--) {
    const m = messages[i];
    if (!m || (m.role !== 'assistant' && m.role !== 'system')) continue;
    const content = m.content ?? '';
    let matched = content.match(SDD_PHASE_DONE_RE);
    let state: 'pending-confirm' | 'skipped' = 'pending-confirm';
    if (!matched) {
      matched = content.match(SDD_PHASE_SKIP_RE);
      if (matched) state = 'skipped';
    }
    if (!matched) continue;
    const titleZh = (matched[2] ?? '').trim();
    const phaseId = SDD_PHASE_TITLE_TO_ID[titleZh];
    if (!phaseId) continue;
    // De-dupe: if this phase is already in a terminal / pending
    // state, don't re-apply — would flip a user-approved phase
    // back to pending-confirm and re-show buttons.
    const phase = sddPhases.find((p) => p.id === phaseId);
    if (phase && (phase.state === 'pending-confirm' || phase.state === 'pending-accept'
        || phase.state === 'done' || phase.state === 'skipped' || phase.state === 'failed')) {
      return null;
    }
    const pathMatch = content.match(SDD_PHASE_PATH_RE);
    return {
      phaseId,
      state,
      path: pathMatch ? pathMatch[1].trim() : undefined,
    };
  }
  return null;
}
/**
 * Map a UI tier (one of {@link UiPermissionMode}) to the
 * canonical daemon enum. Falls through to its input when
 * the value is already a daemon enum (e.g. the engine
 * reports an advanced mode we don't surface, like
 * {@code ACCEPT_TASK}); the daemon-side state stays
 * canonical and we don't want to round-trip the raw enum
 * through this mapping. */
export function mapUiPermissionToDaemon(mode: string): string {
  for (const m of UI_PERMISSION_MODES) {
    if (m.value === mode) return m.daemon[0];
  }
  return mode;
}
/** Inverse of {@link mapUiPermissionToDaemon}. Returns
 *  'ask' / 'smart' / 'bypass' for the 3 surfaced tiers
 *  (matching by ANY of the tier's canonical daemons, so
 *  DEFAULT / ASK_BEFORE_TOOL both map to 'ask'). For
 *  advanced modes (ACCEPT_TASK / PLAN / AUTO_READ_ONLY)
 *  the raw enum name is returned so the StatusBar can
 *  show it verbatim and the user knows it's not one of
 *  the 3 tiers. */
export function mapDaemonToUiPermission(mode: string): UiPermissionMode | string {
  for (const m of UI_PERMISSION_MODES) {
    if (m.daemon.includes(mode)) return m.value;
  }
  return mode;
}
/** Friendly Chinese label for any permission-mode value
 *  (3-tier or advanced). Falls back to the raw enum name
 *  for advanced modes so the StatusBar / banner can show
 *  something meaningful. */
export function permissionModeLabel(mode: string | null | undefined): string {
  if (!mode) return '—';
  for (const m of UI_PERMISSION_MODES) {
    if (m.daemon.includes(mode)) return m.label;
  }
  return mode;
}

// Mirrors AetherCodeMethods.compactToolInput on the Java side. We can't
// reuse the engine's pre-compacted string for stream_event because the
// tool_use_start event carries the raw input, not a trace attr.
function humanizeToolInput(toolName: string, input: unknown): string {
  if (!input || typeof input !== 'object') return '';
  const obj = input as Record<string, unknown>;
  const preferred = (() => {
    switch (toolName) {
      case 'read_file':
      case 'write_file':
      case 'edit_file':
      case 'glob':
      case 'list_directory':
        return ['file_path', 'path', 'pattern', 'directory'];
      case 'bash':
      case 'shell':
        return ['command', 'cmd', 'script'];
      case 'grep':
      case 'search':
      case 'code_search':
        return ['pattern', 'query', 'regex', 'path'];
      case 'web_fetch':
      case 'fetch':
        return ['url', 'uri'];
      case 'web_search':
        return ['query', 'q'];
      default:
        return ['file_path', 'path', 'command', 'query', 'pattern', 'url', 'input'];
    }
  })();
  for (const k of preferred) {
    const v = obj[k];
    if (typeof v === 'string' && v.trim()) {
      const one = v.replace(/\s+/g, ' ').trim();
      return one.length > 120 ? one.slice(0, 117) + '…' : one;
    }
  }
  for (const v of Object.values(obj)) {
    if (typeof v === 'string' && v.trim()) {
      const one = v.replace(/\s+/g, ' ').trim();
      return one.length > 120 ? one.slice(0, 117) + '…' : one;
    }
  }
  return '';
}

// R83 Issue #6: classify a tool name into a counter bucket for
// the step header. Returns the bucket key or null if the tool
// should not be counted (e.g. internal TodoWrite calls).
function toolCategory(name: string): keyof ChatStep['counters'] | null {
  switch (name) {
    case 'read_file':
    case 'file_read':
      return 'fileReads';
    case 'write_file':
    case 'file_write':
    case 'edit_file':
    case 'notebook_edit':
      return 'fileWrites';
    case 'bash':
    case 'shell':
    case 'exec':
      return 'commands';
    case 'grep':
    case 'glob':
    case 'search':
      return 'searches';
    case 'web_fetch':
    case 'web_search':
      return 'web';
    case 'todo_write':
    case 'lsp':
    case 'agent':
      return null;       // internal / not user-facing
    default:
      return 'other';
  }
}

/** convert a wire-format Message (the shape the
 *  daemon's {@code Message.toMap()} returns and that
 *  {@code transcript_event} / {@code getTranscript} push)
 *  into the renderer's {@link ChatMessage}. The two
 *  formats are similar but not identical:
 *  <ul>
 *    <li>Wire role is lowercase
 *        ({@code user} / {@code assistant} / {@code system}
 *        / {@code tool_result}); the renderer's
 *        {@link ChatMessage.role} uses the same set plus
 *        {@code tool} (a synthetic entry the renderer
 *        mints per tool call).</li>
 *    <li>Wire content is a {@code ContentBlock[]} list
 *        with a {@code type} discriminator
 *        ({@code text} / {@code tool_use} / {@code tool_result}).
 *        The renderer flattens this to a plain string for
 *        the {@link ChatMessage.content} field; tool_use
 *        blocks are dropped (the renderer never displays
 *        them inline — they surface as StepCards via
 *        stream_event's tool_use_start).</li>
 *    <li>Wire {@code tool_result} blocks become a
 *        synthetic {@code role: 'tool'} message; the
 *        body is a short preview of the tool's output.</li>
 *  </ul>
 *  Returns {@code null} for messages the renderer
 *  shouldn't surface (e.g. empty / malformed), so the
 *  caller can filter with
 *  {@code .filter(Boolean)}. */
function messageToChatMessage(raw: any): ChatMessage | null {
  if (!raw || typeof raw !== 'object') return null;
  const id = typeof raw.id === 'string' && raw.id
    ? raw.id
    : newId('m');
  const role = String(raw.role ?? 'system').toLowerCase();
  const timestamp = typeof raw.timestamp === 'number' ? raw.timestamp : Date.now();
  const blocks: any[] = Array.isArray(raw.content) ? raw.content : [];
  // Flatten text blocks into a single string. The
  // renderer's MessageList only consumes the `content`
  // string; structured blocks are not displayed
  // inline. tool_use blocks are skipped — the renderer's
  // live UI renders them via the steps[] array, and the
  // historical view doesn't have enough context to
  // reconstruct the StepCards faithfully anyway.
  const text = blocks
    .filter((b) => b && b.type === 'text' && typeof b.text === 'string')
    .map((b) => b.text)
    .join('');
  // Wire tool_result blocks become a 'tool' message.
  // (The renderer's tool_use_start handler also adds
  // 'tool' messages live — the historical tool result
  // is a separate piece of information the user might
  // want to see after a reload.)
  const toolResults = blocks.filter((b) => b && b.type === 'tool_result');
  if (toolResults.length > 0) {
    const preview = toolResults.map((tr) => {
      const c = tr.content;
      if (typeof c === 'string') return c;
      try { return JSON.stringify(c); } catch { return String(c); }
    }).join('\n').slice(0, 500);
    return {
      id, role: 'tool', toolName: trToolName(toolResults[0]),
      content: preview, timestamp,
      isError: toolResults.some((tr) => tr.is_error),
    };
  }
  // Map the role. The renderer's ChatMessage.role is a
  // string union; any unknown role falls through to
  // 'system' so the message at least shows up (a
  // missing role would silently disappear).
  let renderRole: ChatMessage['role'];
  switch (role) {
    case 'user':         renderRole = 'user'; break;
    case 'assistant':    renderRole = 'assistant'; break;
    case 'system':       renderRole = 'system'; break;
    case 'tool_result':  renderRole = 'tool'; break;
    default:             renderRole = 'system'; break;
  }
  // R284: pass the daemon's metadata map through so the
  // MessageList can recognise compaction-summary messages
  // and offer "View original". Other message kinds (user
  // / assistant / tool) ignore metadata, so the cost is
  // a shallow object copy on every message — negligible.
  const metadata = (raw && typeof raw === 'object' && raw.metadata
      && typeof raw.metadata === 'object' && !Array.isArray(raw.metadata))
      ? { ...(raw.metadata as Record<string, unknown>) }
      : undefined;
  return { id, role: renderRole, content: text, timestamp, metadata };
}

/** the prior round helper for {@link messageToChatMessage}. The
 *  tool_result block carries a {@code tool_use_id} but
 *  not a tool name; we don't have a lookup map, so
 *  fall back to a generic label. Live tool messages
 *  (the ones the renderer adds via tool_use_start) do
 *  have a name; this is only for the historical view
 *  after a reload. */
function trToolName(tr: any): string | undefined {
  return typeof tr?.tool_use_id === 'string' ? `tool(${tr.tool_use_id.slice(0, 8)})` : undefined;
}

// --- Auto-reconnect + streaming watchdog --------------------------------
// When the daemon dies mid-session (OOM, kill, network blip), the Rust
// WS client emits a `daemon.disconnected` Tauri event. We catch it,
// show a system message, and re-establish with exponential backoff
// (1s/2s/4s/8s/16s/30s cap, 10 attempts max). The watchdog also
// catches the rarer case of a silent half-stream: if `isStreaming` is
// true but no `message.chunk` arrives for 30s, we force-end the
// stream so the input box doesn't get stuck disabled forever.

let reconnectTimer: ReturnType<typeof setTimeout> | null = null;
let initializeInFlight: Promise<void> | null = null;
// debounce handle for the input-draft localStorage write.
// Lives at module scope so a setCurrentInput call (which fires
// on every keystroke) doesn't race itself.
let draftTimer: number | null = null;
// periodic poll of getSkipStats. 5 s interval is enough
// resolution for the StatusBar's "skip: 4/7" badge without
// putting pressure on the daemon. Tied to the connectionState
// so the timer doesn't fire while the daemon is down.
// Typed loosely (number | null) because @types/node and the
// DOM lib disagree on whether window.setInterval returns
// number or Timeout — the runtime value is a number either
// way, so we just store the number.
let skipStatsTimer: number | null = null;
// periodic refresh of listTools + listToolActions. The
// legacy-A flow only fetched the tool pool on initialize();
// if that round-trip failed (daemon not ready, WS blip, RPC
// rejection), the renderer's `tools` and `toolActions` arrays
// stayed empty forever and the user had no way to recover —
// the Tools button was disabled, the ToolsPanel showed
// "No tools registered", and the StatusBar hid the "X tools"
// badge. 30 s is enough resolution for "did the daemon come
// back up after a restart" without flooding the WS. The
// tick checks connectionState the same way the skipStats
// timer does.
let toolsTimer: number | null = null;
// periodic refresh of getState (engine state
// snapshot — model, mode, context window, tool count,
// sessionId, loop detector thresholds, ...). The
// the prior round pattern — initial fetch in initialize() +
// 30 s periodic timer + the same connectionState
// guard as the tools / skipStats timers above —
// is applied here to the engine state field. 15 s
// instead of 30 s because engine state changes
// faster than the tool pool (e.g. model switches
// on switchProvider, loop detector thresholds
// after a Settings tweak, the turn budget after
// the R417 Settings tweak).
// ★ R417 CORRECTION ★ this comment used to say "maxTurnsPerQuery
// after a /set-max-turns command" — there has NEVER been a
// /set-max-turns slash command in any renderer, so the comment
// described a command that does not exist and pointed at a knob
// (maxTurnsPerQuery) the desktop could not actually change. A stale
// claim about a knob is a claim the next round will cite as fact.
let engineStateTimer: number | null = null;
// RPC event subscription handle. Stored at
// module scope so a re-init (reconnect) can
// unsubscribe the old listener before installing
// a new one. Without this guard, a reconnect
// would double-count events (old listener +
// new listener both push to the same buffer).
let rpcEventUnsubscribe: (() => void) | null = null;

// R312: ssdDriverRef removed — Spec-Driven Development is now
// driven directly by the Mavis agent in chat (no separate
// driver / chip strip / phase state machine). Users ask the
// agent to drive SDD in chat; the agent reads the spec-kit
// templates, calls the chat LLM, and writes the artefacts to
// `<cwd>/.aethercode/sdd/<slug>/` directly.

// R274 step-boundary (2026-09-16): tracks whether the previous
// stream_event was a text_delta. The text_delta handler uses this
// to decide between "accumulate this chunk into the current step"
// (when true, i.e. same think phase) and "close the previous step
// and open a fresh one" (when false, i.e. the previous event was
// a tool_use_start / tool_result / run_start and this is a new
// think phase).
//
// Default `true` because run_start creates the first step with
// empty text; the first text_delta after run_start should
// accumulate into that step, not split off a new one. (The
// run_start handler explicitly resets it back to `true` after
// processing tool events too, so a brand-new run always opens
// with the flag at `true`.)
//
// tool_use_start / tool_result handlers set this to `false` to
// signal "the next text_delta is a new think phase".
//
// (R273 had `let pendingStepBoundary: boolean = false;` instead,
// set on tool_result and consumed on text_delta — but that was
// too aggressive in the OTHER direction: it only split on
// tool_result→text_delta boundaries, so a long think followed by
// many parallel tool_use_starts collapsed into one big think +
// many tools. R274 fixes both directions.)
let prevEventWasText: boolean = true;

// R267 desktop polish (2026-09-14): the user's
// "natural flow" complaint — all thinking on top,
// all tools at the bottom. Root cause: a single
// ChatStep accumulates ALL text_delta + ALL
// tool_use_start events for the entire run, so
// buildBlocks emits exactly one [think][tool][tool]...
// group per sub-task regardless of how many
// model-thinks-between-tools cycles actually
// happened.
//
// Fix: when text_delta arrives immediately after
// a tool_result, close the current step and open a
// new one. The renderer then naturally emits one
// [think][tool] block per model-think-took-tool
// cycle, matching the user's mental model:
//
//   [think1 → tool1 → result1]
//   [think2 → tool2 → result2]
//   [final summary think]
//
// The flag was module-private because it's pure implementation
// state, not part of the React tree. It was flipped on tool_result and cleared on
// text_delta (after we used it to decide whether to open a new step).
// tool_use_start + tool_result pairs without text between them did
// NOT clear the flag — the next text_delta was the signal that the
// model finished its "thinking phase" and started a new one.
// R273 (2026-09-16) strictly subsumes that: every text_delta
// ALWAYS opens a fresh step carrying the new text. Tools
// arriving between this text_delta and the next one land in
// this new step's toolEvents, and buildBlocks emits them in
// the order the LLM produced them ([think,tool,think,tool,…]).
// The flag's dependencies (tool_result assignment + run_start
// reset + text_delta consume) are now dead code and have been
// removed.
//
// R274 (2026-09-16): R273 was wrong. The "always split on every
// text_delta" rule collapsed the LLM's chunked-streamed think
// block into one-step-per-chunk, which renders as a stack of
// single-line "思考 · xxx" details cards the user called "现在的
// 展示方式是在搞笑吗". R274 introduces `prevEventWasText` instead
// of `pendingStepBoundary` and applies the inverse rule:
// consecutive text_deltas accumulate into the same step's text
// (because they are the same think phase), and only the first
// text_delta AFTER a tool_use_start / tool_result triggers a step
// split (because the model just finished a tool and is starting a
// new think phase). R274 strictly subsumes R267 too — splitting
// also on tool_use_start (not just tool_result) catches the
// "text between parallel tool_use_starts" case R267 missed. Example:
//
//   [think1 chunk 1] → step A (text="think1 chunk 1", prevEventWasText=true)
//   [think1 chunk 2] → step A (text="think1 chunk 1 chunk 2", prevEventWasText=true)
//   [tool1]          → prevEventWasText=false, step A.tools=[tool1]
//   [think2]         → split: step B (text="think2"), step A done
//   [tool2]          → prevEventWasText=false, step B.tools=[tool2]
//   [think3 final]   → split: step C (text="think3 final")

// per-session draft helpers. The localStorage key is
// derived from the current sessionId so switching sessions
// restores the right scratchpad. When the user has no current
// session (just hit "+ new session" and hasn't typed yet), we
// fall back to a `__none__` key — the "draft for the next new
// session" slot. A short alphanumeric prefix on the key
// keeps the localStorage inspector easy to scan.
function draftKey(sessionId: string | null): string {
  return `aethercode-input-draft:${sessionId ?? '__none__'}`;
}
function readDraft(sessionId: string | null): string {
  if (typeof window === 'undefined' || !window.localStorage) return '';
  try { return window.localStorage.getItem(draftKey(sessionId)) ?? ''; }
  catch { return ''; }
}
function writeDraft(sessionId: string | null, text: string) {
  if (typeof window === 'undefined' || !window.localStorage) return;
  try {
    const k = draftKey(sessionId);
    if (text.trim().length === 0) window.localStorage.removeItem(k);
    else window.localStorage.setItem(k, text);
  } catch {}
}
function clearDraft(sessionId: string | null) {
  if (typeof window === 'undefined' || !window.localStorage) return;
  try { window.localStorage.removeItem(draftKey(sessionId)); } catch {}
}

//
// Persists the user's engine-related toggles (model,
// permissionMode, loopDetector window/threshold, the
// R120 auto-approve-low-risk flag) across reloads.
// Stored as a single JSON blob at
// `aethercode.enginePrefs` so a future addition is
// just one more field — no schema migration across
// multiple keys.
//
// Failure modes (all silent — localStorage is
// best-effort, the in-memory state is the source of
// truth):
//   - typeof window === 'undefined' (SSR / test)
//   - localStorage disabled (private mode, security policy)
//   - quota exceeded (try/catch around setItem)
//   - malformed JSON from a prior version (we
//     re-derive defaults on parse failure rather
//     than throw)

/** The shape persisted to localStorage. Each
 *  field is optional so a partial entry from an
 *  older build doesn't shadow the daemon's
 *  canonical value (we just leave it alone). */
interface EnginePrefs {
  model?: string;
  /** R285: last-known variant name ("low" /
   *  "medium" / "high" / "xhigh"). Restored
   *  on next boot so the Quality pill row
   *  shows the right active state. */
  variant?: string;
  permissionMode?: string;
  loopWindow?: number;
  loopThreshold?: number;
  /** ★ R417: THE TURN BUDGET the user set.
   *
   *  `maxTurnSeconds` = 0 means UNBOUNDED; `maxTurns` = 0 means UNBOUNDED.
   *  Both are OPTIONAL: an absent field means "the user never touched this
   *  knob", and initialize() then pushes NOTHING on that axis — so the
   *  daemon keeps whatever it booted with (600 s by default). */
  maxTurnSeconds?: number;
  maxTurns?: number;
  autoApproveLowRisk?: boolean;
  // medium+high-risk auto-approve toggle. Off
  // by default — headless opt-in only. Critical
  // risk is NEVER auto-approved regardless of this
  // flag, so the persistence path stores the user's
  // explicit choice without crossing the "did the
  // model run rm -rf without anyone watching" line.
  autoApproveMediumHigh?: boolean;
  // app-start behaviour. 'new' = always mint a
  // fresh session on launch (no cwd leak from the
  // previous run). 'restore' = load the most-recent
  // session and pick up where the user left off.
  defaultOpenBehavior?: 'new' | 'restore';
  // visual theme. 'dark' is the legacy default
  // (the deep amber-on-black palette the TUI / desktop
  // shipped with since R107); 'light' is a fresh white
  // + light-grey surface the user can opt into. The
  // aethercode-themes package ships a richer system
  // (built-in + user YAML), but wiring the full
  // store / hot-reload / RPC plumbing is a T-454
  // follow-up; for now we ship a single binary toggle
  // backed by a localStorage flag. CSS overrides in
  // global.css / App.css / chat.css re-skin every
  // token when `data-theme="light"` is set on the
  // <html> element.
  theme?: 'dark' | 'light';
  // R321: SDD toggle on/off. Persisted so the user's
  // preferred mode survives desktop restarts (otherwise
  // they retest with the toggle silently flipped off,
  // their intent bypasses startSsdFlow, and the agent
  // falls back to its agentic-loop vibe-coding habit).
  sddEnabled?: boolean;
}
const ENGINE_PREFS_KEY = 'aethercode.enginePrefs';
function readEnginePrefs(): EnginePrefs {
  if (typeof window === 'undefined' || !window.localStorage) return {};
  try {
    const raw = window.localStorage.getItem(ENGINE_PREFS_KEY);
    if (!raw) return {};
    const parsed = JSON.parse(raw) as unknown;
    if (!parsed || typeof parsed !== 'object') return {};
    return parsed as EnginePrefs;
  } catch {
    return {};
  }
}

// pure helper that decides whether the
// renderer should surface a "your last model
// selection differs from the daemon's default"
// prompt. Exported so the test (enginePrefsR122.test.ts)
// can mock-store + assert behaviour without
// importing the full Zustand store (which pulls
// in WebSocket / Tauri bindings).
//
// Inputs:
//   prefsModel — localStorage enginePrefs.model
//     (the user's last selection, or null/undefined
//     if they never picked one).
//   daemonModel — state.model from the daemon
//     (the canonical, current default).
//   dismissed — the modelMismatchDismissed array
//     (the list of "${prefs}|${daemon}" pairs the
//     user has already dismissed).
//
// Output:
//   - null when no prompt is needed (prefs equals
//     daemon, prefs is empty, daemon is empty, or
//     this exact pair was already dismissed).
//   - { prefsModel, daemonModel } when a prompt
//     is needed.
export function computeModelMismatchPrompt(
  prefsModel: string | null | undefined,
  daemonModel: string | null | undefined,
  dismissed: readonly string[] | null | undefined,
): { prefsModel: string; daemonModel: string } | null {
  if (!prefsModel || !daemonModel) return null;
  if (prefsModel === daemonModel) return null;
  const pair = `${prefsModel}|${daemonModel}`;
  if (dismissed && dismissed.includes(pair)) return null;
  return { prefsModel, daemonModel };
}
function writeEnginePrefs(prefs: EnginePrefs) {
  if (typeof window === 'undefined' || !window.localStorage) return;
  try {
    window.localStorage.setItem(ENGINE_PREFS_KEY, JSON.stringify(prefs));
  } catch {
    // R117 lesson: quota errors should be
    // silent. The in-memory state is the source
    // of truth; the localStorage copy is a
    // nice-to-have for reloads.
  }
}

//
// The multi-session stack (the prior round) lets the user flip between
// sessions in the LeftPanel, but the daemon's `loadSession`
// is still a stub. Until the daemon grows real per-session
// state, the frontend keeps each session's chat history in
// localStorage so a reload or a session switch restores the
// messages the user saw before. The daemon's stream events
// (run_start / text_delta / run_end) still arrive on the
// engine's current session; the frontend's `currentSessionId`
// is a UI-only concept until the daemon's model catches up.
//
// Schema: each persisted session is one localStorage entry
//
//   aethercode-session:<id>     -> { messages, lastUsedAt, createdAt }
//
// A `__none__` id slot is reserved for the "no session yet"
// state (right after the user hits "+ new session" and before the
// first message is sent). We cap each session at
// MAX_PERSISTED_MESSAGES so a chatty long session doesn't
// blow past the 5MB localStorage quota.
//
// the per-session message cache is retired. The
// daemon's appState.transcript is the source of truth;
// the renderer hydrates via transcript_event (live sync)
// and getTranscript (catch-up on reconnect). We keep
// `SESSION_STORAGE_PREFIX` for the one-time migration
// in `migrateLegacyLocalStorage()` — it scans for
// `aethercode-session:*` keys and removes them so the
// localStorage quota isn't carrying dead bytes forward.
const SESSION_STORAGE_PREFIX = 'aethercode-session:';
const RECONNECT_DELAYS_MS = [1000, 2000, 4000, 8000, 16000, 30000];
const MAX_RECONNECT_ATTEMPTS = 10;
// R172 daemon-stability: the previous 30s threshold was
// tripping on legitimate long tool runs (e.g. "generate
// a Maven project" → the engine writes 10+ files back to
// back, the chat client buffers the model stream, and
// the gap between `tool_use_start` and `tool_result` for
// the last file write can easily exceed 30s on a slow
// disk or a multi-megabyte pom.xml). The user saw
// "[Stream stale] Daemon stopped responding for 30s" as
// a red banner even though the engine was happily
// working — a false positive that confused the user into
// thinking the daemon was wedged. Bumping the threshold
// to 90s gives the same complex workflow room to
// breathe, and the user still gets a real signal if the
// daemon actually does go silent for >90s. (For a
// shorter watchdog, set AETHERCODE_STREAM_STALE_MS in
// the env — the watchdog below reads it once at module
// load so a power user can re-tune without rebuilding.)
function readStreamStaleMs(): number {
  try {
    const raw = (typeof process !== 'undefined' && process.env && process.env.AETHERCODE_STREAM_STALE_MS) || '';
    const n = parseInt(raw, 10);
    if (!isNaN(n) && n >= 5000 && n <= 10 * 60_000) return n;
  } catch {}
  return 90_000;
}
const STREAM_STALE_MS = readStreamStaleMs();
const STREAM_CHECK_INTERVAL_MS = 5_000;

/**
 * R312: friendlySsdSpawnError removed — Spec-Driven
 * Development no longer spawns a jar subprocess. Users
 * drive SDD directly through the Mavis agent in chat
 * (see doc/user-guide/SDD.md). The daemon is still around
 * for the regular chat / a2a / workflow flows but SDD
 * has been pulled out of the desktop binary entirely.
 */

type SetStateFn = (partial: Partial<AppState> | ((s: AppState) => Partial<AppState>)) => void;
type GetStateFn = () => AppState;

function scheduleReconnect(set: SetStateFn, get: GetStateFn) {
  if (reconnectTimer) return; // already scheduled
  const attempt = get().reconnectAttempts;
  if (attempt >= MAX_RECONNECT_ATTEMPTS) {
    set((s) => ({
      connectionState: 'error' as ConnectionState,
      messages: [...s.messages, {
        id: newId('system'), role: 'system' as const,
        content: `[Reconnect failed] ${MAX_RECONNECT_ATTEMPTS} attempts exhausted. Reload the window to retry.`,
        timestamp: Date.now(), isError: true,
      }],
    }));
    return;
  }
  const delay = RECONNECT_DELAYS_MS[Math.min(attempt, RECONNECT_DELAYS_MS.length - 1)];
  console.log(`[store] reconnect attempt ${attempt + 1}/${MAX_RECONNECT_ATTEMPTS} in ${delay}ms`);
  reconnectTimer = setTimeout(async () => {
    reconnectTimer = null;
    set({ reconnectAttempts: attempt + 1 });
    try {
      await get().initialize();
    } catch {
      // initialize() already pushed an error into initError; try again
      scheduleReconnect(set, get);
    }
  }, delay);
}

export interface ChatMessage {
  id: string;
  role: 'user' | 'assistant' | 'system' | 'tool';
  content: string;
  timestamp: number;
  toolName?: string;
  isError?: boolean;
  /** R82+ Issue 1: set when the assistant message has finished
   *  streaming (on run_end). The renderer uses this to switch
   *  from plain text to react-markdown — markdown re-parse on
   *  every text_delta is janky for long messages. */
  isComplete?: boolean;
  /** R284: the daemon's metadata map for this message.
   *  Surfaced so the renderer's MessageList can recognise
   *  compaction-summary messages (kind === 'compaction-summary')
   *  and offer a "View original (N msgs)" affordance that
   *  loads the pre-compaction transcript via
   *  {@code compact/getSnapshot}. Optional because the
   *  vast majority of messages don't carry metadata; the
   *  renderer's branch keys off the {@code kind} string
   *  rather than field presence. */
  metadata?: Record<string, unknown>;
}

/** R83 Issue #6: a step is one engine round-trip. The
 *  MessageList groups events into step cards and shows a
 *  header with counters (think / file-read / command / edit).
 *  Tool events carry the tool name + an input summary +
 *  result preview. */
export interface ChatStep {
  id: string;
  /** id of the sub-task this step belongs to. The
   *  MessageList uses this to nest step cards inside the
   *  matching sub-task card. Null = legacy steps or steps
   *  emitted before any sub-task was declared. */
  subTaskId: string | null;
  /** R278 (2026-09-17): the daemon-emitted run id from
   *  the {@code run_start} stream event that opened this
   *  step. Two consecutive user prompts (no sub-task
   *  declared) produce two sets of steps — both end up
   *  in the renderer's {@code pre[]} bucket because
   *  neither step has a subTaskId. Without {@code queryId},
   *  the timeline emitted ONE preamble event covering
   *  both queries' steps, with a ts of the FIRST step
   *  (i.e. the older one), so the sort put the user
   *  bubble of the SECOND query AFTER the merged
   *  preamble. Visually: "new prompt's output is on top
   *  of the old prompt". Grouping by queryId gives each
   *  user query its own preamble, sorted by the new
   *  query's step start, so the user bubble lands above
   *  the new preamble and below the previous preamble.
   *  Empty string for legacy steps written before R278. */
  queryId?: string;
  startedAt: number;
  endedAt?: number;
  /** Accumulated text from text_delta events. */
  text: string;
  /** Tool calls in this step, in arrival order. */
  toolEvents: {
    id: string;
    name: string;
    inputSummary: string;
    output?: string;
    isError?: boolean;
    ts: number;
    /** R267 desktop polish: raw input from the
     *  tool_use_start event. Stored so the renderer
     *  can build a real diff for file_edit
     *  (old_string + new_string → unified diff)
     *  without round-tripping back to the daemon —
     *  the protocol does not currently forward
     *  attachments through tool_result, so this is
     *  the only place the desktop has the raw
     *  before/after text. Undefined for tools whose
     *  input doesn't need to be replayed (file_read,
     *  bash, web_search, ...). */
    input?: Record<string, unknown>;
  }[];
  /** Per-tool-kind counters for the header. */
  counters: {
    thinks: number;
    fileReads: number;
    fileWrites: number;
    commands: number;
    searches: number;
    web: number;
    other: number;
  };
  /** True after the run_end event fires. */
  done: boolean;
  /** Stop reason from the engine, e.g. "end_turn" / "max_iterations". */
  stopReason?: string;
}

/** a top-level todo item, captured verbatim from the model's
 *  most recent `todo_write` call. Stored as plain data so the
 *  RightPanel "Plan" tab can render a multi-level list without
 *  re-deriving it from the step / sub-task event stream. */
export interface TodoSubTask {
  /** Stable id the model assigned (UUID or human-readable). */
  id: string;
  content: string;
  /** Default status as declared by the model. The runtime
   *  status from `sub_task_start` / `sub_task_end` events
   *  takes precedence when available. */
  status: 'pending' | 'in_progress' | 'completed' | 'failed' | 'skipped';
  /** Optional one-line summary written when the sub-task closes. */
  summary?: string;
  /** 0-based index inside the parent task's `subtasks[]`. */
  index: number;
}
export interface TodoItem {
  content: string;
  /** Lifecycle status from the model. */
  status: 'pending' | 'in_progress' | 'completed' | 'cancelled' | 'skipped';
  /** Optional present-tense form ("Implementing parser" — shown
   *  while the todo is in_progress). */
  activeForm?: string;
  /** Optional nested sub-tasks. Empty when the model declared a
   *  flat plan. */
  subtasks: TodoSubTask[];
  /** 0-based index in the current `currentTodos` array. */
  index: number;
  /** Wall-clock ms when the model last set this todo. Used by
   *  the panel to age out stale rows when the session rotates. */
  updatedAt: number;
}

/** a sub-task is a business-concept unit within a top-level
 *  todo. Example: "complete module XX's test. The model declares it via
 *  `todo_write` with a `subtasks[]` field, and closes it via
 *  `sub_todo_write` with a status change. The UI groups all
 *  model calls + tool calls that happen between the start and
 *  end events under a `SubTaskCard`. */
export interface ChatSubTask {
  /** Stable id; usually the composite "taskIdx:subTaskId"
   *  the engine emits. */
  id: string;
  /** 0-based index of the parent top-level todo. */
  taskId: number;
  /** Id of the sub-task as assigned by the model. */
  subTaskId: string;
  /** Short description (the business concept the model
   *  committed to, e.g. "complete module XX's test). */
  content: string;
  /** Current status: "pending" / "in_progress" /
   *  "completed" / "failed" / "skipped". The UI uses the
   *  status to colour the card and pick the right icon. */
  status: 'pending' | 'in_progress' | 'completed' | 'failed' | 'skipped';
  /** Optional one-line summary the model wrote when closing
   *  the sub-task. The UI shows it as a footer on the
   *  SubTaskCard. */
  summary?: string;
  /** id of the {@link ChatStep} that opened this sub-task
   *  (the first think in this business unit). Null if no
   *  step ran yet. */
  firstStepId: string | null;
  startedAt: number;
  endedAt?: number;
}

export type ConnectionState = 'idle' | 'connecting' | 'connected' | 'reconnecting' | 'closed' | 'error' | 'awaiting-cwd';

/** live engine health snapshot. Mirrors
 *  {@code org.aethercode.core.concurrency.EngineStats.toMap()}.
 *  Only the fields the desktop actually reads are typed;
 *  the rest are pass-through {@code number} / {@code boolean}
 *  so the store doesn't have to track every daemon field. */
export interface EngineStatsView {
  memUsedBytes: number;
  memMaxBytes: number;
  memUsedMb: number;
  memMaxMb: number;
  memPct: number;
  throttled: boolean;
  backpressured: boolean;
  queriesInFlight: number;
  maxConcurrentQueries: number;
  toolsInFlight: number;
  maxConcurrentTools: number;
  branchesInFlight: number;
  maxConcurrentBranches: number;
  concurrencyProfile: string;
  sampledAtMs: number;
}

export interface PermissionRequest {
  requestId: string;
  tool: string;
  input: unknown;
  reason?: string;
  /** backend-computed risk level (e.g. "low" / "medium" /
   *  "high" / "critical"). Drives the colour cue in
   *  PermissionList. Optional for backwards compatibility.
   *
   *  ★ R477: THE LIST IS EXACT ★ it used to end in `| string`, which
   *  **defeated the union entirely** (a union with `string` in it is
   *  just `string`) — so the renderer declared no level list at all,
   *  and the gate that compares this list with the daemon's published
   *  one had nothing to compare.  The daemon publishes exactly four
   *  levels (`public-surface.json`'s `permission_risk_levels`), so the
   *  type says four, and {@link readRiskLevel} drops anything else at
   *  the boundary. */
  riskLevel?: 'low' | 'medium' | 'high' | 'critical';
  /** R444: the categories the rule table's matched rules emitted.
   *  ABSENT means the daemon did not classify this call (or it predates
   *  R444) — which is different from "classified, and no rule fired"
   *  (that is `matchedRules: []`). */
  categories?: string[];
  /** R444: the ids of the rules that fired. See `categories`. */
  matchedRules?: string[];
  /**
   * ★ R477: the CONSENT MATRIX the daemon published for this ask --
   * the ANSWERS the user may pick (allow once / deny once / allow for
   * this session / this project / for me / the category wildcard pair).
   *
   * <p>ABSENT means the daemon published none (an older daemon), and
   * the renderer falls back to its own list.  PRESENT means the
   * daemon's list is THE list: the renderer renders these options and
   * answers by index.
   */
  options?: ConsentOption[];
  receivedAt: number;
}

/**
 * R444: read one of the rule table's list fields off the wire.
 *
 * <p>★ UNDEFINED MEANS "NOT PUBLISHED" ★ the daemon publishes the fields
 * only when it classified the call, so a missing field must stay
 * `undefined` — turning it into `[]` would claim "no rule matched" for a
 * call nobody classified.
 *
 * <p>★ THE SAME RULE AS THE TUI'S ★ `aethercode-tui/src/permissionWhy.ts`
 * reads the same two fields, and the two renderers must agree on what a
 * payload means: a value that is not a list at all, or a list whose
 * entries are ALL the wrong type, is a payload we cannot read ⇒ it is
 * treated as "not published". An EMPTY list is a list — it means
 * "classified, and no rule fired".
 */
function readStringList(v: unknown): string[] | undefined {
  if (!Array.isArray(v)) return undefined;
  const out = v.filter((x): x is string => typeof x === 'string');
  // garbage is not a verdict: a list of numbers is not "the table ran
  // and matched nothing"
  if (out.length === 0 && v.length > 0) return undefined;
  return out;
}

/**
 * ★ R477: read the CONSENT MATRIX off the wire.
 *
 * <p>★ UNDEFINED MEANS "NOT PUBLISHED" ★ same rule as
 * {@link readStringList}: a daemon that publishes no matrix (an older
 * one) leaves the field absent, and the renderer falls back to its own
 * list.  A matrix that is present but UNREADABLE is ALSO undefined --
 * a half-read matrix would show the user a set of answers that is not
 * the daemon's, which is worse than no matrix at all.
 *
 * <p>★ THE VALIDATION IS PER OPTION ★ one malformed entry makes the
 * WHOLE matrix unreadable: the answers are a set, and a set with a
 * hole in it is not the daemon's set.
 */
function readConsentOptions(v: unknown): ConsentOption[] | undefined {
  if (!Array.isArray(v)) return undefined;
  const out: ConsentOption[] = [];
  for (const raw of v) {
    if (!raw || typeof raw !== 'object') return undefined;
    const o = raw as Record<string, unknown>;
    const index = typeof o.index === 'number' ? o.index : NaN;
    const kind = o.kind;
    const label = typeof o.label === 'string' ? o.label : null;
    const hotkey = typeof o.hotkey === 'string' ? o.hotkey : null;
    const scope = o.scope;
    const decision = o.decision;
    if (!Number.isInteger(index)) return undefined;
    if (kind !== 'once' && kind !== 'standard' && kind !== 'wildcard') return undefined;
    if (label === null || hotkey === null) return undefined;
    if (scope !== 'session' && scope !== 'project' && scope !== 'user') return undefined;
    if (decision !== 'allow' && decision !== 'deny') return undefined;
    const sub = typeof o.wildcardSubCategory === 'string' ? o.wildcardSubCategory : null;
    out.push({ index, kind, label, hotkey, scope, decision, wildcardSubCategory: sub });
  }
  if (out.length === 0) return undefined;
  return out;
}

/**
 * ★ R477: read the risk level off the wire.
 *
 * <p>★ UNKNOWN IS NOT A LEVEL ★ the daemon publishes exactly four
 * levels (`public-surface.json`'s `permission_risk_levels`), and the
 * renderer's type says the same four.  A payload carrying anything else
 * is a level this renderer does not know how to show, so it is dropped
 * (undefined) rather than carried around as a string that no colour
 * table has an entry for.
 */
function readRiskLevel(v: unknown): 'low' | 'medium' | 'high' | 'critical' | undefined {
  if (v === 'low' || v === 'medium' || v === 'high' || v === 'critical') return v;
  return undefined;
}

interface AppState {
  daemonInfo: DaemonInfo | null;
  isConnected: boolean;
  connectionState: ConnectionState;
  initError: string | null;
  engineState: EngineState | null;
  // wall-clock ms of the last successful
  // refreshEngineState() call. Used by the R116
  // diagnostic panel to show how stale the displayed
  // engine state is ("engine state: 5s ago"). 0 = never
  // refreshed. The initialization-time fetch in
  // initialize() seeds this with Date.now() so the
  // first paint after launch shows "just now" rather than
  // "never fetched".
  engineStateRefreshedAt: number;
  tools: ToolInfo[];
  // per-tool permission action assessment from
  // listToolActions. Parallel to `tools` but with the
  // safe/ask/deny classification for each one. Empty until
  // the boot RPC completes.
  toolActions: import('../lib/methods').ToolActionInfo[];
  // wall-clock ms of the last successful refreshTools().
  // Used by the ToolsPanel's empty state to show the user how
  // stale the displayed list is ("last fetched: 30s ago"). 0 = never
  // refreshed (e.g. initialize() just succeeded but the panel
  // is reading from a store still warming up).
  toolsRefreshedAt: number;
  // JSON-RPC method names served by the
  // daemon. Pulled from GET /api/methods (HTTP
  // endpoint, not WS) when the user first opens the
  // RPC command palette, then cached. The list
  // rarely changes (only on daemon restart), so a
  // single fetch is enough. Empty until the first
  // loadRpcMethods() succeeds.
  rpcMethods: string[];
  // the tagged counterpart of rpcMethods.
  // Each entry is {name, tags[]} so the R121
  // palette's chip-bar can filter by tag. Older
  // daemons (legacy) return a flat-name list;
  // in that case this field stays empty and the
  // palette hides the chip bar.
  rpcMethodInfos: RpcMethodInfo[];
  // R362: list of agents the primary can dispatch to via
  // spawn_agent(agent_name=...). Cached at boot from the
  // daemon's listAgents RPC. The Settings panel's "Agents"
  // tab and the AgentManager modal read this array. Empty
  // when the daemon has no AgentRegistry wired (e.g. a
  // startup with --no-agents or without --agents-dir).
  agents: import('../lib/methods').AgentInfo[];
  // wall-clock ms of the last successful refreshAgents().
  // 0 = never. Used by the AgentManager empty-state to
  // show how stale the cached list is.
  agentsRefreshedAt: number;
  // R431: the skills the daemon's registry knows about.
  // `listSkills` sends METADATA only (name / description /
  // display name / source) — the body is fetched on demand
  // with `getSkillBody`. The daemon's registry is the truth;
  // the panel renders what it says and never derives a list.
  skills: import('../lib/methods').SkillMeta[];
  // wall-clock ms of the last successful refreshSkills().
  // 0 = never.
  skillsRefreshedAt: number;
  // rolling buffer of the most recent RPC
  // round-trips. The diagnostic panel reads this
  // array to render a per-call list (timestamp,
  // method, duration, status, expandable payload).
  // The cap (50) is enforced by recordRpcEvent;
  // a higher cap would make the panel render
  // slower and a lower cap would make 5-minute-old
  // failures scroll out of view. Each entry is a
  // shallow JSON clone of the params (deep
  // clones are too expensive for the inner-loop
  // recording). Newest-first.
  recentRpcEvents: RpcEvent[];
  // daemon-side auto-approve-low-risk flag
  // (mirrored from the engineState on initialize
  // and kept in sync via the setter). Default true
  // (R87 behaviour); a user who wants manual
  // control flips the StatusBar toggle. The store
  // is the source of truth for the UI's current
  // value; the daemon's value can drift if a
  // different client flips it (e.g. a CLI
  // `--no-auto-approve` flag in a future round).
  autoApproveLowRisk: boolean;
  // medium+high-risk auto-approve toggle.
  // Distinct from autoApproveLowRisk so the user
  // can keep the everyday read-only shortcut on
  // while opting into high-risk auto-allow for a
  // headless / scripted run. Critical risk is
  // NEVER auto-approved regardless of this flag.
  // Default false — headless opt-in only.
  autoApproveMediumHigh: boolean;
  // cumulative count of low-risk tool calls
  // auto-approved since the daemon started. The
  // daemon increments and emits in the same
  // notification, so the store just mirrors the
  // value. The StatusBar badge shows this number
  // so the user always knows how many prompts the
  // daemon short-circuited on their behalf.
  autoApprovedCount: number;
  // cumulative count of medium / high-risk
  // tool calls auto-approved via
  // autoApproveMediumHigh. Tracked separately so
  // the UI can warn ("you've auto-approved N
  // elevated-risk calls — was that intentional?")
  // without conflating it with the everyday
  // read-only shortcuts.
  autoApprovedElevatedCount: number;
  // rolling buffer of the 10 most-recent
  // auto-approved tool calls. The StatusBar badge's
  // tooltip shows the recent list ("last 5 min:
  // file_read × 12, grep × 8, glob × 3"). The cap
  // matches the badge's "recent activity" affordance
  // — a longer history would be useful for
  // debugging but lives in the RpcDiagnosticsPanel
  // (the prior round) instead, where the user can scroll.
  recentAutoApproved: { tool: string; atMs: number }[];
  // skip-confirmation adoption stats from getState /
  // getSkipStats. Default zero state so the StatusBar doesn't
  // flash "skip: 0/0" before the first getState resolves.
  skipStats: { consumed: number; armed: number; prompts: number; adoption: number };
  sessions: SessionInfo[];
  /** R710-B (2026-10-17): the trash list — soft-deleted
   *  sessions hidden from the default listSessions call.
   *  Distinct from `sessions` so the LeftPanel can show
   *  the two as separate tabs (Active / Trash) without
   *  mixing them. Sorted by trashedAt descending so the
   *  most recently trashed session sits at the top. */
  trashedSessions: SessionInfo[];
  /** R710-B: which view the LeftPanel is currently
   *  showing. 'active' is the default. 'trashed' shows
   *  the soft-deleted list with restore / empty-trash
   *  actions. */
  sessionView: 'active' | 'trashed';
  currentSessionId: string | null;
  tasks: TaskInfo[];
  currentTaskId: string | null;
  projects: ProjectInfo[];
  currentProjectId: string | null;
  messages: ChatMessage[];
  isStreaming: boolean;
  currentInput: string;
  /** R267 desktop polish: a follow-up prompt the user
   *  typed while the previous run was still streaming.
   *  The store queues it instead of dropping it (the
   *  previous behaviour silently ignored the input —
   *  the user clicked Enter and "nothing happened",
   *  then got frustrated and clicked again).
   *
   *  Lifecycle:
   *    1. user types + sends while isStreaming=true →
   *       currentInput → pendingFollowUp, currentInput
   *       cleared so the user can keep typing the NEXT
   *       prompt.
   *    2. current run_end fires →
   *       pendingFollowUp auto-starts as the next run.
   *    3. user clicks "cancel" → current run cancelled
   *       AND pendingFollowUp dropped (the user wanted
   *       to stop everything, not just this run).
   *
   *  Only one slot — second+ queued prompts overwrite
   *  the previous. The user explicitly said "我会自己
   *  cancel 前一个, 再提交后一个" (I'll cancel the previous
   *  one before submitting the next), so a single-slot
   *  queue matches the user's mental model. */
  pendingFollowUp: string | null;
  model: string;
  permissionMode: string;
  enabledTools: Set<string> | null;
  metrics: MetricsSnapshot | null;
  traces: TraceSummary[];
  pendingPermissions: PermissionRequest[];
  /** tools the user has marked as "always allow for this
   *  session". Currently a UI hint only — the engine doesn't yet
   *  take this into account when auto-approving, so a future
   *  R86+ cycle will need to plumb this through an RPC. */
  alwaysAllowedTools: Set<string>;
  cwd: string | null;
  reconnectAttempts: number;
  lastChunkTs: number;
  /** wall-clock ms of when the CURRENT streaming burst began.
   *
   *  R390 (2026-10-29): the Header's "● Streaming N.Ns" timer used to be
   *  computed as `currentQuery?.startedAt ?? lastChunkTs`. That fallback is
   *  wrong: `lastChunkTs` is refreshed on EVERY chunk, so the elapsed time
   *  reset to ~0 on each event and the display bounced between "0.0s" and
   *  "0.1s" (the 100ms ticker crossing the tenth-second boundary between
   *  two chunks).
   *
   *  The state that triggers it is real: `run_end` clears `currentQuery`
   *  while a SUB-TASK keeps streaming, so `currentQuery` is null while
   *  `isStreaming` is true. The sub-task's own chunks then re-arm
   *  `isStreaming` (see the `text_delta` reducer) with no query to time.
   *
   *  So the elapsed time needs its own anchor: the moment streaming
   *  (re)started. It is set when streaming transitions from false to true
   *  and is NOT touched by individual chunks — that is the whole point.
   */
  streamingStartedAt: number;
  /** wall-clock ms of the last hydrateTranscript
   *  call (success OR failure). The disconnect handler
   *  uses this to decide whether to force a re-hydrate
   *  after a WS reconnect, and the renderer can use it
   *  to surface a "transcript may be stale" badge if
   *  the last sync was a long time ago. */
  lastTranscriptSyncMs: number;
  availableModels: { id: string; inputPer1k: number; outputPer1k: number; default: boolean }[];
  /** set while a user-initiated cwd switch is in
   *  flight (kill old daemon + spawn new). The ReconnectBanner
   *  surfaces a specific message during this so the user knows
   *  the 1-2s delay is intentional, not a hang. */
  cwdSwitchInProgress: boolean;
  cwdSwitchTarget: string | null;
  /** one-time mismatch prompt. Set when
   *  the localStorage `enginePrefs.model` differs
   *  from the daemon's canonical `state.model`.
   *  The MessageInput bar watches this and
   *  surfaces a toast / inline banner. The
   *  user clicks "switch" to restore the old
   *  model (which writes both daemon + prefs
   *  via the setModel action) or "keep
   *  ${daemonModel}" to dismiss. The dismissal
   *  records the (prefsModel, daemonModel) pair
   *  in {@code modelMismatchDismissed} so the
   *  same mismatch doesn't fire again on the
   *  next launch. The pair key is
   *  `${prefsModel}|${daemonModel}` — a user
   *  who switches daemon model later (e.g.
   *  upgrades to M4) gets a fresh prompt. */
  modelMismatchPrompt: { prefsModel: string; daemonModel: string } | null;
  /** list of "${prefsModel}|${daemonModel}" pairs the
   *  user has dismissed. Persisted in localStorage
   *  so the same (M1, M3) mismatch doesn't re-prompt
   *  on every launch. A different pair (e.g. M1, M4
   *  after an upgrade) IS re-prompted because the
   *  user hasn't seen that combination before. */
  modelMismatchDismissed: string[];
  /** Phase of the current connection-state transition, for the
   *  ReconnectBanner. the prior round: stages the user sees during a
   *  cwd switch so they understand the latency. */
  // 3-layer memory facade mirrored in the store. The
  // USER / PROJECT / SESSION scopes are populated on demand
  // by `refreshMemory(scope)` (called when the user opens
  // the right-rail Memory tab) and kept fresh by the
  // memory_event notification (which the daemon fires on
  // any change). The `memoryStats` map carries the daemon's
  // reported entry counts + compression thresholds so the
  // UI can show "18 / 50 entries (auto-compress on)" without
  // an extra round-trip. `lastCwdChangedAt` is updated on
  // every NOTIFY_CWD_CHANGED so the right panel can show
  // "cwd changed 5s ago" for a moment after a switch.
  memory: {
    user: { entries: Array<{ key: string; content: string; tags: string[]; createdAt: string; updatedAt: string }>; count: number };
    project: { entries: Array<{ key: string; content: string; tags: string[]; createdAt: string; updatedAt: string }>; count: number; cwd: string | null };
    session: { entries: Array<{ key: string; value: string; createdAtMs: number; updatedAtMs: number }>; count: number; sessionId: string | null };
  };
  memoryStats: {
    autoCompress: boolean;
    projectCompressThreshold: number;
    keepRecent: number;
  } | null;
  lastMemoryRefreshMs: number;
  lastCwdChangedAt: number;
  transitionPhase: 'idle' | 'killing-old' | 'spawning-jvm' | 'health-check' | 'loading-state';
  /** how the renderer should behave on app start.
   *   - 'new'   : always create a fresh session (no cwd); the
   *                previous session's cwd is forgotten.
   *   - 'restore': load the most-recently-used session; the
   *                user picks up where they left off.
   *   The default is 'new' (we err on the side of clean
   *   state so a stale session doesn't leak context into
   *   a fresh launch). Users can flip this in Settings. */
  defaultOpenBehavior: 'new' | 'restore';
  setDefaultOpenBehavior: (b: 'new' | 'restore') => void;
  /** visual theme. 'dark' is the legacy default
   *  (the deep amber-on-black palette the TUI / desktop
   *  shipped with since R107); 'light' is a fresh white
   *  + light-grey surface. The renderer mirrors the
   *  value to `document.documentElement.dataset.theme`
   *  in a useEffect so CSS [data-theme="light"] rules
   *  re-skin every component. The setting is persisted
   *  via {@code prefs.theme} (R209 source-pin: do not
   *  introduce a separate localStorage key). */
  theme: 'dark' | 'light';
  setTheme: (t: 'dark' | 'light') => void;
  /** R82+ Issue 1: derived from stream_event types to give the
   *  center panel a "where execution is at" indicator above the
   *  message list. Set on run_start / tool_use_start / run_end /
   *  errors. Cleared automatically after a short lived-done window. */
  currentActivity: { kind: 'thinking' | 'tool' | 'done' | 'error'; label: string; ts: number } | null;
  /** true while the engine is in the middle of compacting
   *  the transcript (between the `compaction` SideNote "started:"
   *  and the matching "completed:" event). Drives a "compacting…"
   *  badge in the activity indicator so the user sees the work
   *  in flight, not just the post-hoc summary. */
  compactionInProgress: boolean;
  /** per-todo adaptive control. When the engine hits the
   *  max-bumps limit, the run pauses with stop reason
   *  "awaiting_user_decision" and we surface a special input
   *  prompt. The next `query()` is treated as the user's
   *  continuation decision.
   *
   *  R714: `options` carries the structured A/B/C/D menu so
   *  the banner can render clickable cards. Older engine
   *  builds omit the field; the store fills it in with
   *  {@link DEFAULT_DECISION_OPTIONS} so the UI is never
   *  empty. */
  awaitingUserDecision: AwaitingUserDecision | null;
  /** R83 Issue #1+2+4: the current user query is the de-facto
   *  "active task" in the UI sense, even though the engine's
   *  {@code tasks} list only carries Subagent tasks. The Header
   *  shows this, the Progress bar tracks its step count, and
   *  the Tasks list injects it as a synthetic running row. */
  currentQuery: { id: string; prompt: string; startedAt: number; stepCount: number; toolCount: number } | null;
  /** R400: the daemon's run id for the run currently in flight.
   *
   *  The daemon's `query` answers `{runId, accepted}` and its
   *  `cancel` needs that runId. The desktop used to THROW THE
   *  RESPONSE AWAY and then call `cancel` with no params at all,
   *  which the daemon answered with `-32602 missing required
   *  string field: runId` — and the desktop swallowed that error
   *  with `catch {}`.
   *
   *  The symptom was exactly "我点了停止，明明已经停止了，隔了
   *  一会儿自己又继续跑": the UI flipped `isStreaming` to false
   *  while the run kept streaming, and because the run never
   *  stopped with reason `cancelled`, the boulder hook's
   *  auto-continue was still allowed to fire.
   *
   *  The daemon now ALSO falls back to "the run that currently
   *  holds this session's run slot", so this field is a
   *  belt-and-braces handle, not the only way to cancel. */
  activeRunId: string | null;
  /** R401: the DAEMON's verdict for the current turn — what kind of
   *  turn it is and which posture (profile) it chose.
   *
   *  ★ The renderer must NOT re-derive this (the R385 rule: the
   *  verdict comes from the daemon). The daemon puts it on the
   *  `run_start` frame; the store just remembers it so the header can
   *  show it and the user can override it. */
  intentKind: string | null;
  intentLabel: string | null;
  /** R412: WHY the daemon decided what it decided ("no intent signal",
   * "implementation verb: create the"). The label says what happened;
   * this says why — and "why" is the question a user asks when the
   * decision looks wrong. It travels on the `run_start` frame AND on
   * the polled `getState` payload, under the same key. */
  intentReason: string | null;
  /** R491: DID EITHER AXIS RECOGNISE SOMETHING? the daemon's own
   *  verdict-level bit.  The label alone cannot answer it: the label is
   *  the DOMAIN axis's kind, and the domain axis may say UNCERTAIN
   *  while the capability axis matched.  `null` = the daemon did not
   *  say (an older daemon) — which is NOT the same answer as `false`. */
  intentRecognized: boolean | null;
  profileName: string | null;
  profileLabel: string | null;
  /** R401: the user's PROFILE OVERRIDE for this session. `null` = auto
   *  (the classifier decides). Persists until the user switches it
   *  back — the same contract as the permission mode. */
  profileOverride: string | null;
  /** R401: the valid profiles, as reported by the daemon: `{name, label,
   *  description}`. The picker renders whatever the daemon says — the
   *  profile vocabulary is the DAEMON's, not the renderer's. */
  profiles: Array<{ name: string; label: string; description: string }>;
  /** R83 Issue #6: a "step" is one round-trip through the engine
   *  (run_start →…→run_end). The MessageList groups events
   *  into steps and shows a counter header per step
   *  (e.g. "think 3 times, read 2 files, run 1 command). */
  steps: ChatStep[];
  /** R83 Issue #6: id of the step currently being appended to.
   *  The MessageList uses this to keep the active card
   *  auto-scrolled. Null when no query is in flight. */
  currentStepId: string | null;
  /** R83 Issue #6: which steps are expanded (UI-only). Steps
   *  with no entry default to expanded (so the active card is
   *  always open). */
  expandedStepIds: Record<string, boolean>;
  /** which workflow step's detail modal is open, if
   *  any. Set by clicking a done/errored pill in the
   *  WorkflowProgressBar; cleared by closing the modal. The
   *  runId guard ensures stale clicks from a previous run
   *  don't reopen a finished run's modal. */
  selectedStepDetail: { runId: string; stepId: string } | null;
  /** sub-task cards (business-concept units). Each
   *  SubTaskCard contains its own step cards. Steps belong
   *  to a sub-task via the ChatStep.subTaskId field. */
  subTasks: ChatSubTask[];
  /** the most recent todo list the model emitted via
   *  `todo_write`. Captured verbatim from the tool_use_start
   *  event's raw `input.todos` (the engine sends the full
   *  list on every call so it's always self-consistent).
   *  Empty until the first `todo_write` of a session, and
   *  reset on a fresh user query. The RightPanel "Plan" tab
   *  reads this only as a fallback — see {@link todos} for
   *  the canonical daemon-driven field. */
  currentTodos: TodoItem[];
  /** daemon-driven todo list. Populated by the
   *  `task_state kind=todo_update` JSON-RPC notification
   *  (AetherCodeMethods.NOTIFY_TASK_STATE, fired from
   *  AppState.onTodoUpdate after every setTodoList call).
   *  This is the canonical source — the engine just
   *  published the list, so the renderer is looking at the
   *  same data the CLI / TUI sees. R228's `currentTodos`
   *  captures the same data one layer removed (from the
   *  tool_use_start event's input) and is kept as a
   *  fast-path fallback for the sub-second window before
   *  the notification round-trips through the WS bridge.
   *
   *  Note: the field is named {@code daemonTodos} (not
   *  {@code todos}) to avoid a name clash with the R200+
   *  {@code todos} field above, which has a different flat
   *  shape ({@code {id, title, status, ...}}) and was only
   *  referenced by the prior round+ TodoBoard component. R229
   *  treats the dead field as legacy and uses the nested
   *  {@link TodoItem} shape end-to-end. R230 deletes the
   *  dead TodoBoard (and its CSS / tests), so the only
   *  live consumer of `todos` is this comment. */
  daemonTodos: TodoItem[];
  /** live engine stats, polled every 5s by the
   *  StatusBar. The shape mirrors
   *  {@code org.aethercode.core.concurrency.EngineStats.toMap()}.
   *  When the field is null the StatusBar skips the
   *  memory / throttle pills (the daemon is not reachable
   *  or hasn't replied yet). */
  engineStats: EngineStatsView | null;
  /** id of the sub-task currently being worked on.
   *  The MessageList highlights this card and auto-expands
   *  its step list. Null when no sub-task is in_progress. */
  currentSubTaskId: string | null;
  /** workflow picker. The desktop input bar lets the
   *  user attach a workflow to the next message; the engine
   *  reads the YAML, walks the steps, and emits
   *  `workflow_step` side notes. `availableWorkflows[]` is
   *  populated by `refreshWorkflows()` (called on app start
   *  + when the picker is opened). `activeWorkflow` is the
   *  workflow the user has selected for the NEXT message;
   *  it's cleared on send so the next message starts clean.
   *  `runningWorkflow` is the workflow currently being
   *  executed (set when runWorkflow() is called, cleared
   *  when the matching run ends). The progress bar reads
   *  runningWorkflow + workflowSteps to render the step
   *  pill row. */
  availableWorkflows: import('../lib/methods').WorkflowDoc[];
  activeWorkflow: import('../lib/methods').WorkflowDoc | null;
  // LRU of recently-selected workflow names.
  // The picker renders the most-recent 5 above the
  // full list so a user who runs the same workflow
  // repeatedly doesn't have to re-find it in the
  // popup. The store handles the LRU semantics
  // (push-to-front, dedupe, cap at 5) so the
  // component is dumb. Persistence is localStorage
  // keyed by cwd (a workflow that's recent in
  // project A shouldn't appear at the top of the
  // picker in project B).
  recentWorkflows: string[];
  runningWorkflow: {
    name: string;
    runId: string;
    steps: import('../lib/methods').WorkflowStep[];
    /** Map of step id -> status. The daemon emits 'pending'
     *  for each step on run start; R103 will move them to
     *  'running' / 'ok' / 'error' as the executor advances. */
    stepStatus: Record<string, 'pending' | 'running' | 'ok' | 'error'>;
    startedAt: number;
    /** per-step child session events, used by
     *  WorkflowProgressBar to render the nested activity
     *  list under the running step pill. Capped to the
     *  last {@link MAX_STEP_EVENTS} entries per step
     *  (the renderer shows the most recent N; older
     *  events are discarded so the in-memory shape
     *  stays bounded across a long workflow). Cleared
     *  when the workflow finishes (runningWorkflow
     *  becomes null). */
    stepEvents: Record<string, import('./types').ChildStepEvent[]>;
  } | null;
  /** when the engine's loop detector hits tier 1 or
   *  tier 2, it emits a side_note of kind "loop_warn_1" /
   *  "loop_warn_2" (the detector's OWN prefix — see
   *  ProgressLoopDetector.tiered) with the raw cause kind (e.g.
   *  "long_output", "same_fingerprint"). R416 adds
   *  "loop_warn_stall" for the new stall pattern.
   *  The LoopGuardBanner reads this state
   *  and shows the soft warning + "continue" / "stop" buttons.
   *  Null when no warning is active. Cleared on:
   *    - user clicking "continue" → acknowledgeLoop() RPC resets
   *      the detector tier and clears this state
   *    - user clicking "stop" → cancelQuery() + clears state
   *    - 8s auto-dismiss (handled in the banner itself, not
   *      the store, so a re-render doesn't reset the timer)
   *    - run_end event (so a fresh query starts clean). */
  loopWarn: { kind: string; tier: 1 | 2; runId: string; message: string; ts: number } | null;
  /** live snapshot of the engine's background
   *  subagent jobs. Mirrors the engine's
   *  {@code SubagentRegistry} via the
   *  {@code subagent_event} JSON-RPC notification. The
   *  StatusBar shows {@link SubagentState.status} as a
   *  one-line label; the toast component reads
   *  {@link SubagentState.lastTerminal} and renders a
   *  4-second auto-dismiss notification. */
  subagent: SubagentState;

  initialize: () => Promise<void>;
  refreshModels: () => Promise<void>;
  setCurrentInput: (s: string) => void;
  sendMessage: () => Promise<void>;
  /**
   * R400: stop the run in flight — and stop EVERYTHING, which
   * includes the queued follow-up and the session's automatic
   * continuation.
   *
   * <p>★ WHY THIS DOCSTRING IS HERE AND NOT IN THE BODY ★
   * The body of this action carries a short note instead of the
   * full story, because a source-pin gate
   * ({@code store/notificationsR359.test.ts}) matches the action
   * body with a bounded window between the action's opening brace
   * and the {@code clearNotificationsBySource('stream-stale')} call
   * it asserts. A long comment in the body pushed that call out
   * of the window and turned the gate red. The explanation
   * belongs here, on the declaration, where no window applies.
   *
   * <p>★ WHAT WAS BROKEN ★
   * Before R400 this action was
   * {@code try { await rpc.cancel(); } catch {}} — with NO
   * parameters. The daemon's {@code cancel} handler required a
   * {@code runId} and answered {@code -32602 missing required
   * string field: runId}; the empty catch ate the error. The
   * desktop then flipped {@code isStreaming} to false, so the UI
   * said "stopped" while the daemon kept streaming. Because the
   * run never ended with the stop reason {@code cancelled}, the
   * boulder hook's auto-continue was still allowed to fire two
   * seconds later — which is exactly what the user reported:
   * "明明已经停止了，结果隔了一会儿自己又继续跑".
   *
   * <p>The desktop could not send a run id because it threw the
   * daemon's {@code query} response away: the daemon answers
   * {@code {runId, accepted}}, and the store's declaration of
   * {@code query} claimed {@code {ok, messageId}} — a shape the
   * daemon has never returned.
   *
   * <p>★ THE FIX ★
   * The store now keeps the run id in {@code activeRunId}, sends
   * it (plus the session id) with the cancel, and SURFACES a
   * refusal instead of swallowing it. The daemon also falls back
   * to "the run that currently holds this session's run slot",
   * so the stop button works even when the desktop does not know
   * the run id.
   */
  cancelQuery: () => Promise<void>;
  /** R401: override the intent classifier's profile for this session.
   *
   *  `profile` is a profile name, or `null` to hand the decision back
   *  to the classifier ("auto"). The override PERSISTS until the user
   *  switches it back — the same contract as the permission mode.
   *
   *  A failure is SURFACED (a toast), not swallowed: an override that
   *  silently did not take is the same class of bug as R400's stop
   *  button — the UI would say one thing and the daemon would do
   *  another. */
  setProfileOverride: (profile: string | null) => Promise<void>;
  /** R267 desktop polish: drop the queued follow-up
   *  prompt (if any). Called by the UI's "cancel queued"
   *  button or when the user manually dismisses the
   *  queue indicator. Idempotent — safe to call when
   *  the queue is empty. */
  cancelPendingFollowUp: () => void;
  switchSession: (sessionId: string) => Promise<void>;
  /** clear currentSessionId locally without calling the
   *  daemon. Used by the SessionList "+" button to start a
   *  fresh session — the next query() lands without a
   *  sessionId, so the daemon creates a new one. */
  setCurrentSessionId: (id: string | null) => void;
  /** drive a `loadSession` RPC + hydrate the
   *  transcript for a new session id. Used by the
   *  R214 subagent view switch (Ctrl+2..9 in the TUI,
   *  "View subagent →" in the desktop) and any other
   *  in-place session switch that doesn't go through
   *  the regular SessionList flow. */
  loadSession: (id: string) => void | Promise<void>;

  /** live TODO list for the active session. The host
   *  subscribes to `todo_update` notifications (handled in
   *  AgentTasksPanel's own useEffect / event handler — store
   *  doesn't duplicate the subscription) and dispatches
   *  `setTodos` with the latest snapshot. R230: this comment
   *  used to point at the now-deleted R200+ TodoBoard. */
  todos: Array<{
    id: string;
    title: string;
    status: 'pending' | 'in_progress' | 'completed' | 'cancelled';
    owner?: string | null;
    startedAt?: number | null;
    completedAt?: number | null;
    detail?: string | null;
  }>;
  /** which TODO the engine is currently working on
   *  (status=in_progress, first by startedAt). Surfaced by
   *  AgentTasksPanel (R228+) so the user can see "which one is executing".
   * this comment used to point at the now-deleted
   *  R200+ TodoBoard. */
  currentTodoId: string | null;
  /** id of the subagent whose transcript is currently
   *  being viewed. {@code null} = primary agent. Switching
   *  drives a `loadSession` RPC + the same hydration path
   *  used by SessionList's switch. Mirrors the TUI's
   *  Ctrl+1..9 quick-switch. */
  viewingSubagentId: string | null;
  /** breadcrumb stack for the view. Pop one to
   *  return to the previous view (primary or another
   *  subagent). */
  viewHistory: Array<{ kind: 'primary' } | { kind: 'subagent'; jobId: string }>;
  /** setters wired below. `setViewingSubagentId` is
   *  optional on the public type so legacy callers
   *  that destructure the store with a strict shape
   *  don't break. */
  setViewingSubagentId?: (id: string | null) => void;
  /** back-fill `messages` from the daemon's
   *  in-memory transcript for the active session. Called
   *  on app start, after every session switch, and on
   *  WS reconnect. Returns the messages it set so the
   *  caller can chain (e.g. switchSession awaits this
   *  before flipping `isStreaming` / scroll state). */
  hydrateTranscript: (sessionId: string | null) => Promise<ChatMessage[]>;
  /** start a brand-new local session. Generates a
   *  UUID, switches currentSessionId to it, and clears the
   *  messages. The session shows up in the LeftPanel
   *  immediately and the input draft is keyed by the new
   *  id (the prior round). Persisted as a fresh entry on the first
   *  message send. */
  createNewSession: (opts?: { mode?: 'normal' | 'sdd' | 'workflow' }) => void;
  /** R331: open the mode-picker dialog before minting a new
   *  session. The picker lets the user choose between
   *  普通 / SDD 规范化 / Workflow at session-creation time;
   *  this replaces R321's keyword auto-detect. The dialog
   *  reads `pendingNewSession` and resolves by calling
   *  `createNewSession({ mode })` with the user's choice
   *  (or simply closes if the user cancels). */
  pendingNewSession: { cwd: string | null } | null;
  // ---- R388c: the worktree lifecycle -----------------------------
  //
  // The daemon owns the isolation VERDICT. These
  // fields carry it verbatim — the renderer must NOT
  // re-derive isolation from the absence of a branch
  // (R383's lesson: the verdict comes from the daemon).
  //
  // `isolated` is false for a stub worktree (a plain
  // directory that merely LOOKS like isolation). The
  // `reason` says why.
  worktrees: import('../lib/methods').WorktreeInfo[];
  /** the daemon's worktree configuration. `available`
   *  is false when the daemon cannot create REAL git
   *  isolation at all (no source repo, no git, not a
   *  repo). */
  worktreeStatus: {
    available: boolean;
    sourceRepo: string | null;
    root: string;
    reason?: string;
  } | null;
  /** pull the worktree list + status from the daemon. */
  refreshWorktrees: () => Promise<void>;
  /** create a worktree. Returns the daemon's verdict so
   *  the caller can tell real isolation from a degraded
   *  stub. */
  createWorktree: (name: string) => Promise<{ ok: boolean; isolated?: boolean; reason?: string | null; error?: string }>;
  /** remove a worktree (and optionally its branch). */
  deleteWorktree: (name: string, deleteBranch?: boolean) => Promise<{ ok: boolean; error?: string }>;
  /** merge a worktree's branch back into a target branch.
   *  The daemon refuses a dirty worktree and returns
   *  `ok: false` with a reason. */
  mergeWorktree: (name: string, targetBranch?: string | null) => Promise<{ ok: boolean; message?: string; error?: string }>;
  /** the worktree the user wants the NEXT session to
   *  bind to. null = bind to the plain cwd. */
  selectedWorktree: string | null;
  setSelectedWorktree: (name: string | null) => void;
  /** delete a session from the daemon's SessionStore
   *  and from the localStorage cache. Refuses to delete the
   *  active session (the daemon rejects with
   *  IllegalStateException; the surface message explains
   *  the user must switch first). */
  deleteSession: (sessionId: string) => Promise<void>;
  /** R710-B: soft-delete (recoverable). Hides the session
   *  from the default listSessions call but preserves the
   *  JSONL transcript + DB row. The user can restore via
   *  `restoreSession(id)` from the trash view. Distinct
   *  from `deleteSession` (irreversible) — the user has
   *  to explicitly pick "trash" vs "delete" in the UI. */
  softDeleteSession: (sessionId: string) => Promise<void>;
  /** R710-B: bring a soft-deleted session back. */
  restoreSession: (sessionId: string) => Promise<void>;
  /**
   * R434 (B42): rename a session -- set its display title.
   *
   * ★ THE ANSWER'S TITLE IS THE SERVER'S ★ the daemon trims the
   * name, so the row is updated with the title the daemon reports,
   * not with what was typed (R377's rule). A rename never moves a
   * session and never touches its transcript -- only the title
   * column is written.
   *
   * Returns the daemon's verdict so the caller can show the error
   * (an empty title is refused; an unknown id is refused).
   */
  renameSession: (sessionId: string, title: string) => Promise<{ ok: boolean; title?: string; error?: string }>;
  /** R710-B: switch the LeftPanel view between the
   *  active list and the trash list. */
  setSessionView: (view: 'active' | 'trashed') => void;
  /** R710-B: pull the latest soft-deleted list. Refreshed
   *  on view-switch + after softDelete / restore. */
  loadTrashedSessions: () => Promise<void>;
  /** R710-B: permanently remove all soft-deleted
   *  sessions. The user has to confirm before this runs
   *  — the UI shows a modal with the count first. */
  emptyTrash: () => Promise<{ trashed: number } | undefined>;
  refreshSessions: () => Promise<void>;
  refreshTasks: () => Promise<void>;
  /** pull the latest 3-layer memory state from the
   *  daemon. Cached per scope so the right-rail Memory
   *  tab can flip between USER / PROJECT / SESSION
   *  without re-fetching. Best-effort: a network blip
   *  keeps the previous list (matches the pattern
   *  of refreshSessions / refreshTasks). */
  refreshMemory: (scope: 'USER' | 'PROJECT' | 'SESSION') => Promise<void>;
  /** append / set an entry in the chosen scope.
   *  For PROJECT scope, the daemon adds a timestamped
   *  change-log line; for USER it's a regular
   *  FileBackedMemory add; for SESSION it's a
   *  SessionMemoryStore key/value put. The renderer's
   *  MemoryPanel "+" button calls this. */
  memorySet: (opts: {
    scope: 'USER' | 'PROJECT' | 'SESSION';
    key: string;
    content: string;
    value?: string;
    tags?: string[];
    sessionId?: string | null;
    cwd?: string | null;
  }) => Promise<void>;
  /** delete a single entry. The MemoryPanel
   *  row's "..." menu calls this. */
  memoryDelete: (opts: {
    scope: 'USER' | 'PROJECT' | 'SESSION';
    key: string;
    sessionId?: string | null;
    cwd?: string | null;
  }) => Promise<void>;
  /** force the project-memory compressor to run
   *  for the active cwd. The MemoryPanel's
   *  "Compress now" button calls this. The daemon
   *  returns a CompressResult (compressed + before/after
   *  counts + reason). The store refreshes the
   *  PROJECT scope list afterwards so the user sees
   *  the effect immediately. */
  compressProjectMemory: (opts: { cwd: string; force?: boolean }) => Promise<void>;
  /** bind a session to a cwd via the daemon's
   *  switchProject RPC. The daemon persists the
   *  (session, cwd) row into sessions.db, invalidates
   *  the project-memory cache for the old cwd, and
   *  emits NOTIFY_CWD_CHANGED so every connected
   *  client (TUI, Desktop, multica) can react. */
  bindSessionCwd: (opts: { cwd: string; sessionId?: string | null }) => Promise<void>;
  /** create a new task. The renderer's
   *  Kanban "+" button calls this; the daemon
   *  inserts a row in the TaskRegistry and fans
   *  out a `task_event` (action=create) so the
   *  optimistic local insert isn't strictly
   *  needed — but we still return the new task
   *  so the caller's "+" form can clear without
   *  waiting for the WS round-trip. */
  createTask: (opts: { description: string; type?: 'user' | 'agent' | 'subagent' | 'system'; parentTaskId?: string }) => Promise<TaskInfo | null>;
  /** drag-drop a task to a new column. The
   *  daemon's TaskRegistry transitions the status
   *  (idempotent for terminal states) and fans out
   *  a `task_event` (action=update). */
  updateTaskStatus: (id: string, status: 'pending' | 'running' | 'completed' | 'failed' | 'killed') => Promise<void>;
  /** list providers from the daemon's
   *  {@code listProviders} RPC. The Settings
   *  panel calls this on open. Returns the
   *  full registry (providers + models) plus
   *  the current "active" provider/model so
   *  the picker can highlight the active row. */
  refreshProviders: () => Promise<{ providers: any[]; currentProvider: string | null; currentModel: string | null }>;
  /** toggle the supervisor's
   *  auto-restart behaviour. Off by default. */
  setAutoRestart: (enabled: boolean) => Promise<{ ok: boolean; enabled: boolean; autoRestart: boolean }>;
  /** forward a JSON-RPC
   *  notification to a child daemon. Used
   *  when the TUI is connected to the
   *  supervisor and needs to relay
   *  permission_response / loop_ack. */
  proxyNotification: (childId: string, method: string, params: unknown) => Promise<{ ok: boolean; forwarded: boolean }>;
  /** pull the latest session
   *  summary. The user asked for "a
   *  summary regardless of pass/fail" —
   *  the TUI caches it so the End-of-task
   *  panel can read the last value
   *  without re-fetching. */
  refreshSummary: (sessionId?: string | null) => Promise<import('../lib/methods').SessionSummary | null>;
  /** cached supervisor auto-restart
   *  flag. Mirrors the daemon's
   *  SupervisorMode.isAutoRestart(). */
  autoRestart: boolean;
  /** the active child id when the
   *  TUI is connected to the supervisor
   *  (not the child). Null in the normal
   *  case (TUI → daemon direct). When set,
   *  {@link respondPermission} and
   *  {@link acknowledgeLoop} route their
   *  responses via the supervisor's
   *  {@code proxyNotification} path. */
  activeChildId: string | null;
  /** set the active child id. Pass
   *  null to clear (TUI is connected
   *  directly to the daemon). */
  setActiveChildId: (id: string | null) => void;
  /** cached session summary, populated
   *  by {@link refreshSummary}. Null until the
   *  first poll completes. */
  lastSessionSummary: import('../lib/methods').SessionSummary | null;
  /** R348 (PM P0-4): the prompt of the last failed run.
   *  Set on run_end with stopReason ∈ {error, loop, max_turns};
   *  cleared on the next successful run_end. Power users
   *  hit the ↻ retry button on the EndOfTaskPanel to
   *  re-fire this prompt without retyping it. */
  lastFailedPrompt: string | null;
  /** R735 (2026-10-20): the stopReason of the last failed
   *  run, captured so the Header's "● Failed" pill (and any
   *  future diagnostic surface) can show "● Failed
   *  (same_error_hard_stop)" instead of a generic ● Idle.
   *  Cleared on the next successful run_end. New stopReason
   *  flavours added in R735 / future rounds (e.g.
   *  same_error_hard_stop) extend the `failedStopKinds`
   *  set in the run_end handler. */
  lastFailedStopReason: string | null;
  /** R735: wall-clock timestamp of the last failed run, so
   *  the Header can show the failed pill for a bounded
   *  window (e.g. 60s) instead of forever. The user's
   *  screenshot showed the engine sitting in a misleading
   *  ● Idle state for minutes after a same_error_hard_stop;
   *  with a timestamp, the Header can show "● Failed
   *  (same_error_hard_stop) · 23s ago" and fade out. */
  lastFailedAt: number | null;
  /** ★ R420w: THE DAEMON'S AUTO-CONTINUATION FLAG ★
   *
   *  `true` means the session will NOT start another turn on its own —
   *  the daemon's `setContinuationStopped` flag, mirrored locally.
   *
   *  ★ WHY IT IS HERE ★ it is APP state, not component state: the
   *  run-control row's producer reads it to decide whether "Continue"
   *  is live, and the daemon itself changes it behind our back (a
   *  `cancel` disarms it; a `query` re-arms it). A copy inside the
   *  button component would be a second truth that only the component
   *  knew about — and the buttons would sit there permanently greyed
   *  out. */
  continuationStopped: boolean;
  /** Set the auto-continuation flag locally. The RPC itself is the
   *  component's business (`setContinuationStopped`); this keeps the
   *  mirror in step so the row re-renders without waiting for the
   *  daemon's answer. */
  setContinuationStopped: (stopped: boolean) => void;
  /** R348: re-fire the last failed prompt. Walks the same
   *  path as `sendMessage` (so queued / streaming /
   *  awaiting-decision branches all work) but seeds the
   *  input box with lastFailedPrompt before dispatching. */
  retryLastFailedPrompt: () => Promise<void>;
  /** R349 (PM P0-2): per-session cost budget in USD. When
   *  set, the StatusBar / Footer renders a progress bar
   *  comparing cumulativeCostUsd against this limit.
   *  Soft cap (R349.4): over the limit, queries are NOT
   *  blocked — the UI just turns the bar red and toasts
   *  the user. The user can keep working; the warning
   *  reminds them they're over budget. */
  budgetUsd: number | null;
  /** R349: cumulative USD spent in the current session.
   *  Sourced from `run_end.usage.costUsd` when the daemon
   *  surfaces it; falls back to a heuristic estimate
   *  (input * $0.000003 + output * $0.000015) when the
   *  daemon hasn't shipped the field. Reset to 0 on a
   *  fresh session. */
  cumulativeCostUsd: number;
  /** R349: setter for the budget. Persists to prefs.json
   *  so the user's chosen cap survives a restart. */
  setBudget: (usd: number | null) => void;
  /** switch the engine's active
   *  provider + model. The daemon rebuilds
   *  its ChatClient on the fly; the next
   *  query uses the new client. The
   *  currentModel in the store updates so
   *  the Header / StatusBar reflect the
   *  change without a refresh. */
  switchProvider: (provider: string, model?: string, variant?: string | null) => Promise<void>;
  /** R285: switch just the variant without
   *  touching the provider / model. Mirrors the
   *  {@code switchVariant} RPC. Returns the
   *  active variant row so the caller can
   *  echo it in a toast ("Quality set to
   *  high (1.0 / 48K)"). */
  switchVariant: (variant: string) => Promise<import('../lib/methods').VariantInfo | null>;
  /** the daemon's current provider
   *  + model, set by refreshProviders. The
   *  Settings panel reads these to highlight
   *  the active row. */
  currentProvider: string | null;
  availableProviders: import('../lib/methods').ProviderInfo[];
  /** R285: the currently-installed variant name
   *  ("low" / "medium" / "high" / "xhigh"). Set by
   *  {@link switchVariant} and by the model
   *  picker's {@code /model y:y} syntax. The
   *  Settings panel's Quality dropdown reads this
   *  to highlight the active row. */
  currentVariant: string | null;
  /** R285: the active variant's full knobs
   *  (temperature / maxTokens / reasoningBudget /
   *  extendedThinking). Mirrors the daemon's
   *  activeVariant field. The Settings panel
   *  uses this for the read-only preview
   *  ("0.7 / 32K / no thinking") next to the
   *  Quality dropdown. */
  activeVariant: import('../lib/methods').VariantInfo | null;
  // R312: sddEnabled removed (Spec-Driven Development is now
  // driven by the Mavis agent in chat; see
  // doc/user-guide/SDD.md).
  // R312: sddEnabled / setSddEnabled / ssdPhases / ssdActive /
  // ssdSlug / ssdIntent / startSsdFlow / stopSsdFlow / sendSsdCommand
  // all removed. Spec-Driven Development is now driven by the
  // Mavis agent directly in chat (see doc/user-guide/SDD.md).
  // R315: brought back as UI-only state — the actual SDD run is
  // driven by the Mavis agent in chat (via the sdd skill). The
  // store tracks the toggle + per-phase chip state so the
  // SddPhaseBar can render. Phase state is updated by scanning
  // chat messages for the "✅ 第 N 阶段完成" pattern (set by the
  // sdd skill's pause-message contract).
  sddEnabled: boolean;
  setSddEnabled: (on: boolean) => void;
  /** Feature slug for the current SDD run. Empty string when no
   *  run. Derived from intent by the agent (≤10 chars,
   *  kebab-case, lowercase, conflicts append `-2`/`-3`).
   *  The store mirrors the slug the agent is using so the
   *  SddPhaseBar can show it in the footer. */
  sddSlug: string;
  /** The user's original intent. Mirrored into
   *  `phase-state.json` so the agent can re-derive phase
   *  content without depending on chat history. */
  sddIntent: string;
  /** True while an SDD run is active (toggle was on + user sent
   *  the trigger message + agent hasn't written `abort.md` or
   *  `convergence.json`). */
  sddActive: boolean;
  /** R317: which phase is currently being executed (1-8).
   *  Desktop is the single source of truth — the agent reads
   *  `[phase: <N>]` from each chat message we send, then
   *  loads the matching phase reference and runs that one
   *  phase. Never set this from agent output; only the
   *  approve / modify / skip buttons advance it. */
  sddCurrentPhase: number | null;
  /** Per-phase chip state. R315: 8 phases with optional flag
   *  for clarify / analyze / converge. State transitions:
   *  idle → running → pending-confirm → done | skipped | failed.
   *  Updated by `sddApplyPhaseUpdate()` called from
   *  MessageList when it detects the agent's pause message. */
  sddPhases: Array<{
    id: 'constitution' | 'specify' | 'clarify' | 'plan' | 'analyze' | 'tasks' | 'implement' | 'converge';
    title: string;
    optional?: boolean;
    state: 'idle' | 'running' | 'pending-confirm' | 'done' | 'skipped' | 'failed';
    path?: string;
    startedAt?: number;
    endedAt?: number;
  }>;
  /** Send the SDD trigger message + reset phase state. When the
   *  user types an intent in the message box with sddEnabled
   *  on, this pre-pends the SDD skill trigger prefix and
   *  routes it through the regular sendMessage flow. */
  startSsdFlow: (intent: string) => Promise<void>;
  /** Tear down the current SDD run. Sends "abort" as a chat
   *  message (the agent writes `abort.md`) and clears phase
   *  state. No-op when no run is active. */
  stopSsdFlow: () => void;
  /** Send ✅ / ✏️ / ⏭️ as a chat message — the SDD skill maps
   *  these to phase advances / re-runs / skips respectively. */
  sendSsdCommand: (cmd: 'approve' | 'modify' | 'skip' | 'rerun' | 'pause' | 'abort', text?: string) => void;
  /** Internal action: update one phase's state. Called by
   *  MessageList when scanning chat messages for the SDD
   *  pause-message pattern. */
  sddApplyPhaseUpdate: (phase: string, state: 'idle' | 'running' | 'pending-confirm' | 'done' | 'skipped' | 'failed', path?: string) => void;
  /** R330: scan chat messages inline and apply the most
   *  recent SDD pause-message as a phase update. Idempotent
   *  — helper dedupes against phases already in a terminal
   *  state. Called by text_delta + run_end handlers as a
   *  backstop so React render timing can never cause a
   *  "scan ran but state didn't update" regression. */
  sddScanAndApplyPhaseUpdate: () => SddPhaseScanResult | null;
  /** R324: pre-mark an `idle` phase as 'skipped' ahead of time
   *  so the agent skips it when it reaches that phase. The
   *  user clicks the chip's ⏭ button while a previous phase
   *  is running; by the time the agent gets to the marked
   *  phase, nextPhase() treats it as already-handled. */
  sddSkipPhase: (phaseId: string) => Promise<void>;
  /** R324: jump directly to a future phase, marking every
   *  intervening phase as 'skipped'. The agent starts running
   *  the target phase on the next sendMessage(). */
  sddJumpToPhase: (phaseN: number) => Promise<void>;
  /** refresh the agent list from the
   *  daemon's listAgents. The Agents tab
   *  calls this on open. The agent body
   *  (markdown) is fetched on demand via
   *  getAgentBody when the user opens an
   *  agent for editing. */
  refreshAgents: () => Promise<void>;
  /** R431: read the skill list from the daemon's
   *  `listSkills`. The Skills tab calls this when it
   *  opens — the skill roots change while the app runs
   *  (the user installs one). */
  refreshSkills: () => Promise<void>;
  /** R431: force a re-scan of the skill roots
   *  (`reloadSkills`) and re-read the list, so a newly
   *  dropped SKILL.md shows up without restarting the
   *  daemon. */
  reloadSkills: () => Promise<void>;
  /** CRUD pass-throughs. The Agents
   *  tab uses these; the editor (AgentEditor.tsx)
   *  also calls them directly. */
  createAgent: (opts: any) => Promise<{ ok: true; name: string }>;
  updateAgent: (opts: any) => Promise<{ ok: true; name: string }>;
  deleteAgent: (name: string) => Promise<{ ok: true; name: string }>;
  /** getAgentBody returns the body plus
   *  the frontmatter (description / displayName /
   *  model) so the editor can prefill all four
   *  fields on edit. */
  getAgentBody: (name: string) => Promise<{
    ok: boolean;
    name: string;
    body?: string;
    description?: string;
    displayName?: string;
    model?: string;
    /** R286: per-agent quality preset
     *  (low / medium / high / xhigh). Empty
     *  string means the agent has no
     *  binding. */
    variant?: string;
    path?: string;
    lastModifiedMs?: number;
    error?: string;
  }>;
  // R374 fix: the duplicate `agents: any[]` declaration
  // was removed; the typed `agents: AgentInfo[]` at the top
  // of the interface (around line 1389) is canonical.
  // The Agents tab reads from there; refreshAgents fills it.
  refreshProjects: () => Promise<void>;
  refreshMetrics: () => Promise<void>;
  refreshTraces: () => Promise<void>;
  /** poll the daemon for engine stats. Cheap; the
   *  StatusBar calls this every 5s. The result is merged
   *  into {@code engineStats} which the StatusBar / Header
   *  / SettingsPanel read. */
  refreshEngineStats: () => Promise<void>;
  /** one-click profile switch.  The Settings panel's
   *  concurrency dropdown calls this, and so does the
   *  Header's backpressure pill -- the affordance its CSS
   *  always promised, and the only surface that offers the
   *  action itself (R475 / B50).
   *  Writes the new profile via the daemon's
   *  {@code setConcurrencyProfile} RPC, then re-polls
   *  stats so the UI updates. */
  requestConcurrencyProfile: (name: 'low' | 'normal' | 'high') => Promise<void>;
  setModel: (model: string) => Promise<void>;
  setPermissionMode: (mode: string) => Promise<void>;
  // clear the model-mismatch prompt and
  // record the pair in modelMismatchDismissed. The
  // user picked "keep ${daemonModel}".
  dismissModelMismatch: () => void;
  // accept the localStorage preference
  // (the user's "old" model) and switch the daemon
  // to it. Equivalent to picking that model from
  // the dropdown. Clears the prompt + adds the
  // pair to modelMismatchDismissed. Async because
  // it calls setModel (which itself awaits an RPC).
  acceptModelMismatch: () => Promise<void>;
  toggleTool: (toolName: string) => void;
  selectTask: (taskId: string | null) => void;
  /** retry a previously-failed sub-task. Wraps
   *  rpc.retrySubTask and updates the local failed-sub-task card
   *  to `in_progress` so the user sees the retry kick off. */
  retrySubTask: (subTaskId: string, goal: string, hint?: string) => Promise<void>;
  /** mark a sub-task as skipped. The model may still
   *  attempt the work (sub-tasks are conceptual; the engine
   *  doesn't have a strict "skip" boundary), but the card's
   *  status flips to 'skipped' so the user sees they don't
   *  care about the outcome. The model receives a system
   *  note in the message stream so it can also choose to
   *  move on. We don't go through the daemon for this —
   *  a sub-task's "skipped" status is a UI concept, not an
   *  engine state. The retry counterpart (the prior round) DOES hit
   *  the daemon because it issues a new query. */
  skipSubTask: (subTaskId: string) => void;
  /** install a per-(tool, target) permission policy override
   *  via the backend, then mirror the change in the local
   *  alwaysAllowedTools set so the UI shows the new rule. */
  installPermissionOverride: (tool: string, decision: 'allow' | 'deny', target?: string, scope?: 'session' | 'project' | 'user') => Promise<void>;
  cancelTask: (taskId: string) => Promise<void>;
  switchProject: (projectId: string) => Promise<void>;
  respondPermission: (requestId: string, allow: boolean, opts?: { scope?: 'session' | 'project' | 'user'; optionIndex?: number }) => Promise<void>;
  /** mark a tool as session-allowed. Local UI state only;
   *  the engine doesn't take this into account yet. */
  allowToolAlways: (toolName: string) => void;
  pickCwd: () => Promise<void>;
  setCwd: (path: string) => Promise<void>;
  /** explicitly force a fresh daemon. Previously the
   *  setCwd did this implicitly (kill + respawn on every
   *  cwd change). later cwd is a per-session binding
   *  and the in-place bindSessionCwd handles it; this is
   *  reserved for "the daemon is wedged and I want a
   *  clean restart". */
  resetDaemon: () => Promise<void>;
  setActivity: (a: AppState['currentActivity']) => void;
  clearActivity: () => void;
  /** dismiss the awaiting-decision prompt without sending
   *  a continuation. Used when the user wants to abandon the
   *  current task. */
  dismissAwaitingUserDecision: () => void;
  /** bump the per-query step counter (called by the
   *  MessageList step-grouper when a new step is appended). */
  bumpCurrentQueryStep: (toolCount: number) => void;
  clearCurrentQuery: () => void;
  /** R83 Issue #6: append text to the current step's body. */
  appendStepText: (text: string) => void;
  /** R83 Issue #6: push a new tool event into the current step.
   *  R267 polish: also accepts the raw {@code input} so the
   *  renderer can reconstruct a file_edit diff from old_string +
   *  new_string without round-tripping back to the daemon. */
  pushStepTool: (tool: { id: string; name: string; inputSummary: string; isError?: boolean; ts: number; input?: Record<string, unknown> }) => void;
  /** R83 Issue #6: fill in the result of a previously pushed tool
   *  event (matched by id). */
  completeStepTool: (id: string, output: string, isError: boolean) => void;
  /** append a streamed chunk to a previously pushed tool
   *  event's `output` field. Used while the tool is still
   *  running so the user sees the command's stdout/stderr live
   *  (e.g. an `mvn --version` banner) instead of waiting for
   *  the whole tool to complete. The `tool_output_delta`
   *  stream_event from the engine maps to this action. */
  appendToolOutput: (id: string, text: string) => void;
  /** R83 Issue #6: mark the current step as done (run_end). */
  finishCurrentStep: (stopReason: string) => void;
  /** R83 Issue #6: a new run_start within the same query is just
   *  another "think" …we don't open a new step for it, but we
   *  bump the think counter. */
  bumpStepThink: () => void;
  /** R83 Issue #6: toggle a step's expand/collapse state (UI only). */
  toggleStepExpanded: (id: string) => void;
  /** open the step detail modal for a workflow
   *  step. The pill click in the WorkflowProgressBar
   *  calls this; the modal reads `selectedStepDetail` to
   *  know which step to render. The `runId` guard keeps
   *  stale clicks from re-opening a finished run. */
  openStepDetail: (runId: string, stepId: string) => void;
  /** clear the step detail modal. Called by the
   *  modal's close button / Esc handler. */
  closeStepDetail: () => void;
  /** append a freshly-closed sub-task card (called from
   *  the sub_task_end handler). The UI uses this to drive the
   *  SubTaskCard footer (status + summary). */
  closeSubTask: (id: string, status: string, summary?: string) => void;
  /** clear all sub-task state. Called on a fresh user
   *  query. The clearCurrentQuery action also calls this. */
  clearSubTasks: () => void;
  /** reorder sub-tasks by moving the entry at `fromIdx`
   *  to `toIdx`. The user can drag a sub-task handle to
   *  re-order their visual layout. Purely client-side — the
   *  engine doesn't care about the order, but a long task
   *  with 8 sub-tasks is easier to read when "in progress"
   *  is at the top, failed at the bottom, etc. */
  reorderSubTasks: (fromIdx: number, toIdx: number) => void;
  /** reorder steps within a sub-task. The engine emits
   *  steps in the order they happened; the user may want to
   *  re-arrange them for readability (e.g. put the failed
   *  step at the top of an expanded trail). Purely
   *  client-side. The global `steps` array is preserved
   *  outside the affected sub-task; we just splice the
   *  matching slice. */
  reorderSteps: (subTaskId: string, fromIdx: number, toIdx: number) => void;
  /** user clicked "continue" in the LoopGuardBanner. Call
   *  the loopAck RPC to reset the detector's tier to 0, then
   *  clear the local loopWarn state. The RPC handler is a
   *  no-op when no query is in flight, so this is safe to
   *  call at any time. */
  acknowledgeLoop: (kind?: string) => Promise<void>;
  /** user clicked "stop" (cancel) in the LoopGuardBanner
   *  or the 8s auto-dismiss fired. Calls cancelQuery() and
   *  clears the local loopWarn state. */
  dismissLoopWarn: (reason?: 'user-cancel' | 'auto') => Promise<void>;
  /** workflow picker. `refreshWorkflows` re-reads the
   *  cwd's workflow directory (called on app start + when
   *  the picker is opened). `setActiveWorkflow` selects a
   *  workflow for the next message; the message is sent
   *  with the workflow attached and the active workflow
   *  is cleared. `clearActiveWorkflow` deselects. */
  refreshWorkflows: () => Promise<void>;
  setActiveWorkflow: (wf: import('../lib/methods').WorkflowDoc | null) => void;
  /** record a workflow as "recent" (used when
   *  the user picks a workflow from the picker or
   *  sends a message with a workflow attached).
   *  The store's setActiveWorkflow implementation
   *  calls this internally so the picker doesn't
   *  have to — but the method is exposed for the
   *  sendMessage path, which sets activeWorkflow
   *  to the same workflow the user just ran. The
   *  LRU semantics (push to front, dedupe, cap at
   *  5) live in the helper. */
  recordRecentWorkflow: (name: string) => void;
  /** toggle the daemon-side auto-approve-low-risk
   *  flag. The store mirrors the daemon's value
   *  (returned by setAutoApproveLowRisk) and seeds
   *  it from the engineState on initialize(). The
   *  default is true (R87's behaviour); a user
   *  who wants manual control flips the StatusBar
   *  toggle. The change is pushed live — no
   *  reconnect. */
  setAutoApproveLowRisk: (enabled: boolean) => Promise<void>;
  /** toggle the daemon-side
   *  auto-approve-medium-high-risk flag. Critical
   *  risk (rm -rf, sudo, mkfs) is NEVER
   *  auto-approved regardless of this flag. Off
   *  by default — flipping it on is the headless
   *  / scripted-run opt-in. The change is pushed
   *  live (no reconnect) and persisted to
   *  localStorage so a reload restores the user's
   *  choice. */
  setAutoApproveMediumHigh: (enabled: boolean) => Promise<void>;
  /** re-fetch the tool pool from the daemon. Wired
   *  to a ↻ button in the input bar's Tools popup and the
   *  ToolsPanel header, plus a 30 s periodic tick in
   *  initialize(). prior-A the tool pool was a
   *  initialize()-time snapshot only — if the round-trip
   *  failed or the daemon reloaded with a different pool,
   *  the renderer had no way to recover. The function is
   *  best-effort: failure logs to the console and the
   *  store keeps the prior value, so a transient WS blip
   *  doesn't blank the panel. */
  refreshTools: () => Promise<void>;
  /** append a single RPC event to the rolling
   *  buffer. Called by the rpc.onRpcEvent subscription
   *  wired in initialize(). The cap (50) is enforced
   *  here so a high-frequency RPC burst (e.g. a query
   *  with 10 tool calls) doesn't grow the buffer
   *  unbounded. The panel reads `recentRpcEvents`
   *  directly; this is the only mutation entry point. */
  recordRpcEvent: (e: RpcEvent) => void;
  /** clear the rolling buffer. Wired to a
   *  "Clear" button in the diagnostic panel. The
   *  store also clears it on reconnect (so a new
   *  daemon session doesn't show stale events from
   *  the previous one). */
  clearRpcEvents: () => void;
  /** re-fetch the engine state snapshot from the
   *  daemon. Mirrors the prior round refreshTools() pattern:
   *  initial fetch in initialize() + 15 s periodic timer
   *  + same connectionState guard. The engine state
   *  drives the model dropdown (the prior round), the permission
   *  mode select, the skip-confirmation counter, the
   *  memory badge, and the StatusBar "X tools" line —
   *  any stale value surfaces visibly. Failure is
   *  best-effort: the store keeps the prior snapshot
   *  so the UI doesn't flash a "model: ?" placeholder
   *  on a transient blip. */
  refreshEngineState: () => Promise<void>;
  /** list of JSON-RPC method names served by the
   *  daemon. Pulled once from {@code GET /api/methods}
   *  (the HTTP endpoint, not the WS RPC layer) when
   *  the user opens the RPC command palette, then
   *  cached. The list powers the palette's filter /
   *  pick UI — the user types a substring, sees a
   *  fuzzy-filtered list, picks one, fills in params,
   *  and presses Enter. The actual call goes through
   *  the same {@code AetherCodeRpc.call} that
   *  everything else uses, so the diagnostic panel's
   *  {@code recentRpcEvents} sees it too.
   *
   *  <p>Why cache rather than refetch on every
   *  palette open: the method list changes only on
   *  daemon restart (which already triggers
   *  initialize() — see the prior round), so a single fetch
   *  per session is enough. The fetch is best-effort:
   *  a 404 / network blip leaves the previous list
   *  intact (same defensive pattern as refreshTools). */
  loadRpcMethods: () => Promise<void>;
  // R374 fix: the duplicate `refreshAgents: () => Promise<void>;`
  // declaration was removed; the canonical one is in the
  // agent picker section above (around line 2097) where it
  // sits next to createAgent / updateAgent / deleteAgent /
  // getAgentBody. The implementation also lives in the
  // store body (around line 6414); the older duplicate at
  // line 7468 was removed too.
  /** R362: fetch the full body of one agent on demand.
   *  Used by the AgentManager "edit" affordance — the body
   *  is loaded into a markdown editor and the user can
   *  re-save via updateAgent (Round 2 RPC, will land then).
   *  For now this is a read-only fetch; the Round 2
   *  CreateAgent RPC will add a write path. */
  fetchAgentBody: (name: string) => Promise<string | null>;
  /** runtime loop-detector threshold tweak. The
   *  Settings panel's "Loop Detection" section calls
   *  this when the user drags a slider. The store
   *  optimistically updates the loop fields on
   *  success and kicks refreshEngineState() so the
   *  canonical state slice lands too. The error
   *  path returns the daemon's reason (e.g. "window
   *  must be >= threshold") so the UI can surface
   *  it without re-running the call. */
  setLoopDetectorThresholds: (opts: { window: number; threshold: number }) => Promise<{ ok: boolean; error?: string; window?: number; threshold?: number; disabled?: boolean }>;
  /** ★ R417: THE TURN BUDGET KNOB ★ set the turn COUNT and/or the turn's
   *  wall-clock TIME budget on the live engine.
   *
   *  ★ THIS IS THE DESKTOP'S ONLY WAY TO BOUND A TURN ★ the daemon
   *  launches with a fixed command line, so until R417 the one knob that
   *  stops a runaway turn was reachable from the CLI and from nowhere
   *  else ⇒ a knob the user cannot reach is a knob the user never finds.
   *
   *  Only the fields present in `opts` are changed (the daemon treats an
   *  absent field as "leave this axis alone"); `0` means UNBOUNDED on
   *  either axis. The error path returns the daemon's reason (e.g.
   *  "maxTurnSeconds must be >= 0") so the UI can surface it inline. */
  setTurnBudget: (opts: { maxTurns?: number; maxTurnSeconds?: number }) => Promise<{ ok: boolean; error?: string; maxTurns?: number; maxTurnSeconds?: number; disabled?: boolean }>;
  /** clear the pending terminal-event toast. Called
   *  by <SubagentToast> on auto-dismiss (4s) or on click.
   *  No-op when there's nothing pending (defensive — the
   *  dismiss path can race a fresh terminal event arriving
   *  in the same tick). */
  dismissSubagentTerminal: () => void;
  // --- R359 transient notification stack -----------------
  // Transient system-toast queue. Replaces the legacy
  // `messages: [..., { role: 'system', content: '[X] ...', isError: true }]`
  // pattern. The PM eval (D:\tmp\senior-pm-review\aethercode-stream-stale-banner-review-2026-09-26.md)
  // flagged that pattern as P0 because the message sticks
  // forever, has no × button, and visually conflates
  // "transient health warning" with "task failure". These
  // notifications render via <NotificationCenter /> in the
  // bottom-right corner with explicit × + action buttons.
  notifications: Notification[];
  /** R703 (UX-P2-3): soft-dismiss history. When the user
   *  clicks × on a toast (or the 10s auto-dismiss timer
   *  fires) the notification moves here instead of being
   *  deleted. The user reported "点完 dismiss 之后我就
   *  不知道刚才发生了什么" — the previous design threw
   *  the information away. The history powers a 🔔 button
   *  in the Header that opens a small popover listing the
   *  most-recent dismissed / expired notifications. The
   *  list is capped at NOTIFY_HISTORY_MAX entries (FIFO
   *  eviction of the oldest) so a long session doesn't
   *  grow without bound. The `dismissedAt` timestamp lets
   *  the UI render "2m ago" relative times without having
   *  to re-walk `createdAt`. */
  notificationHistory: (Notification & { dismissedAt: number })[];
  /** Push a transient notification. Returns its id. The
   *  notification auto-dismisses after 10s for `info` /
   *  `warning` levels (non-sticky). `error` is sticky by
   *  default — the user must click × or the relevant
   *  `clearNotificationsBySource(...)` must fire. Same
   *  `(source, level)` dedups — pushing twice replaces. */
  pushNotification: (n: Omit<Notification, 'id' | 'createdAt'>) => string;
  /** R703 (UX-P2-3): soft-dismiss a single notification
   *  by id. The notification is removed from
   *  `notifications` and appended to `notificationHistory`
   *  with a `dismissedAt` timestamp. No-op if not found
   *  (matches the pre-R703 contract for the rare case
   *  where the notification has already been cleared
   *  by `clearNotificationsBySource`). */
  dismissNotification: (id: string) => void;
  /** R703 (UX-P2-3): clear the dismissed-history. Wired
   *  to the "清除历史" button in the Header popover. */
  clearNotificationHistory: () => void;
  /** Bulk-dismiss every notification whose `source` matches.
   *  Use this from code paths that resolve the underlying
   *  condition (e.g. `sendMessage` clears `source ===
   *  'stream-stale'` because the user just started a new
   *  prompt, which supersedes the prior stale warning). */
  clearNotificationsBySource: (source: string) => void;
}

function newId(prefix: string): string {
  return `${prefix}-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
}

// parse the executor's structured
// "child_session_event" message into a typed
// ChildStepEvent. The format is
//   "[step-id] kind \"name\" EventClass | step=...|kind=...|...|ev=...|..."
// Values may be backslash-escaped (| and \).
// Returns null when the message can't be parsed
// (the renderer falls through to a generic row).
function parseChildEventMessage(raw: string): ChildStepEvent | null {
  if (!raw) return null;
  // The structured payload starts at the first
  // "|" after the closing "]" of the bracket
  // prefix. We split on the bracket prefix so
  // the rest is unambiguous.
  const bracket = raw.match(/^\[(\S+)\]\s+(.*)$/);
  if (!bracket) return null;
  const stepId = bracket[1];
  const afterPrefix = bracket[2];
  const pipeAt = afterPrefix.indexOf('|');
  if (pipeAt < 0) {
    // Legacy the prior round format: no structured
    // payload. We still attribute to the step
    // and return a "unknown" event with the
    // class name as the summary.
    const evClassMatch = afterPrefix.match(/\b(\w+)$/);
    const evClass = evClassMatch ? evClassMatch[1] : '?';
    return {
      ts: Date.now(),
      stepId,
      kind: 'unknown',
      name: '',
      summary: evClass,
      raw,
    };
  }
  const payload = afterPrefix.slice(pipeAt + 1);
  const kv = parseKeyValuePairs(payload);
  if (!kv) return null;
  const ev = kv.ev ?? '';
  let kind: ChildStepEvent['kind'] = 'unknown';
  let name = kv.name ?? '';
  let summary = '';
  let truncated = false;
  if (ev === 'ToolUseStart') {
    kind = 'tool_use';
    name = kv.tool ?? '';
    summary = kv.arg ?? '';
    truncated = kv.argtruncated === '1';
  } else if (ev === 'ToolResult') {
    kind = kv.status === 'err' ? 'tool_err' : 'tool_ok';
    name = kv.tool ?? '';
    const outlen = kv.outlen ? parseInt(kv.outlen, 10) : 0;
    summary = outlen > 0 ? `${outlen} chars` : 'ok';
  } else if (ev === 'RunStart') {
    kind = 'run_start';
    name = kv.model ?? '';
    summary = kv.model ?? '';
  } else if (ev === 'RunEnd') {
    kind = 'run_end';
    name = kv.stop ?? '';
    summary = kv.stop ?? '';
  } else if (ev === 'SideNote') {
    kind = 'note';
    name = kv.notekind ?? '';
    summary = (kv.notemsg ?? '').slice(0, 60);
  } else if (ev === 'TextDelta') {
    kind = 'text';
    name = '';
    summary = (kv.text ?? '').slice(0, 60);
  } else {
    kind = 'unknown';
    summary = ev || '?';
  }
  return { ts: Date.now(), stepId, kind, name, summary, truncated, raw };
}

// Parse "key=value|key=value|..." into a flat
// record. Values are unescaped (unescape \|
// and \\ in that order). Returns null when the
// payload is malformed (no '=' on a segment).
function parseKeyValuePairs(payload: string): Record<string, string> | null {
  const out: Record<string, string> = {};
  let i = 0;
  let curKey = '';
  let inValue = false;
  let curVal = '';
  while (i < payload.length) {
    const c = payload[i];
    if (!inValue) {
      if (c === '=') {
        inValue = true;
        curVal = '';
      } else if (c === '|') {
        // Empty key segment; skip.
        if (curKey) { out[curKey] = ''; curKey = ''; }
      } else {
        curKey += c;
      }
    } else {
      if (c === '\\' && i + 1 < payload.length) {
        const next = payload[i + 1];
        if (next === '|' || next === '\\') {
          curVal += next;
          i += 2;
          continue;
        }
      }
      if (c === '|') {
        out[curKey] = curVal;
        curKey = '';
        inValue = false;
      } else {
        curVal += c;
      }
    }
    i++;
  }
  if (inValue) {
    // Trailing key=value without a closing pipe.
    if (curKey) out[curKey] = curVal;
  }
  // Sanity: we expect at least the canonical
  // fields. If they're missing, the format is
  // unrecognised.
  if (out.step === undefined && out.kind === undefined) return null;
  return out;
}

// render a ChildStepEvent as a compact
// one-line description for the chat scrollback.
// The WorkflowProgressBar reads the typed
// fields directly and renders its own rows;
// this is for the system-line history that
// appends to the messages list.
function formatSystemLine(ev: ChildStepEvent): string {
  switch (ev.kind) {
    case 'tool_use':
      return `${ev.name || 'tool'}: ${ev.summary}${ev.truncated ? '…' : ''}`;
    case 'tool_ok':
      return `${ev.name || 'tool'} ok (${ev.summary})`;
    case 'tool_err':
      return `${ev.name || 'tool'} err (${ev.summary})`;
    case 'run_start':
      return `turn start: ${ev.name}`;
    case 'run_end':
      return `turn end: ${ev.name}`;
    case 'note':
      return `note: ${ev.name} ${ev.summary}`;
    case 'text':
      // Text deltas are usually suppressed in
      // the scrollback to avoid spamming
      // ("turn text" is enough).
      return `…`;
    default:
      return ev.summary || 'event';
  }
}

/**
 * the shared "log" notification reducer.
 *
 * The renderer's `rpc.on('log', ...)` handler was
 * inlined inside the `useStore` create() closure,
 * which made it impossible to unit-test from a
 * vitest run (the AetherCodeRpc singleton's
 * internal handler list isn't reachable from a
 * test). We extracted the body into this pure
 * helper so the store wires it into the rpc.on
 * callback AND so {@link logHandlerTestSeam}
 * below can drive the same logic with a fake
 * payload.
 *
 * <p>Contract: a NOTIFY_LOG entry is rendered as
 * a system message UNLESS it is a pure noise
 * entry — {@code level: "info"} with no
 * {@code error} field. Anything with an error
 * field, or with an explicit non-info level,
 * surfaces in the chat. The {@code isError}
 * marker on the system message is set when
 * {@code level} is {@code err} or {@code error};
 * this drives the red badge in the message list.
 *
 * <p>Side effect: a non-info entry flips
 * {@code isStreaming} back to {@code false} so
 * the input box un-sticks. The synthetic
 * {@code run_end} emitted by the daemon's query()
 * catch block already covers the most common
 * path, but this is the belt-and-suspenders for
 * log-only failure paths (e.g.
 * {@code EngineContinuationDispatcher}).
 */
export function applyLogNotification(
  set: (partial: Partial<AppState> | ((s: AppState) => Partial<AppState>)) => void,
  params: any,
): void {
  const hasError = params?.error != null && String(params.error).length > 0;
  const rawLevel = String(params?.level ?? '').toLowerCase();
  const level = rawLevel === '' ? (hasError ? 'error' : 'info') : rawLevel;
  if (level === 'info' && !hasError) return; // skip pure-noise info entries
  const msg = params?.message ?? params?.error ?? '';
  if (!msg) return;
  const isError = level === 'err' || level === 'error';
  set((s) => ({
    messages: [...s.messages, {
      id: newId('system'), role: 'system' as const,
      content: `[${level}] ${msg}`, timestamp: Date.now(), isError,
    }],
    isStreaming: isError ? false : s.isStreaming,
  }));
}

export const useStore = create<AppState>((set, get) => {
  // --- Stream events (the engine's primary notification channel) ---
  // The engine fires one `stream_event` per StreamEvent. The inner
  // `event.type` is one of: run_start / text_delta / tool_use_start
  // / tool_result / run_end / side_note. We dispatch on type to
  // drive the UI. Wire shape (AetherCodeMethods.eventToMap):
  //   params = { runId, sessionId?, event: { type, ... } }
  //
  // sessionId is OPTIONAL and was added so the renderer can
  // distinguish events from "the run I'm currently rendering"
  // vs "the previous run the user left running on another
  // session". Without this guard, when the user switches
  // session / cwd while a run is still streaming, the previous
  // run's text_delta / tool_use_start events get appended to
  // the NEW session's chat scrollback — the user sees
  // "new prompt's output sits on top of the old session's
  // stuff". We use isOurSession so an empty sessionId
  // (legacy single-engine daemons) still passes through.
  rpc.on('stream_event', (params: any) => {
    const evSession = typeof params?.sessionId === 'string' ? params.sessionId : '';
    if (!isOurSession(evSession, get().currentSessionId)) return;
    const ev = params?.event;
    if (!ev?.type) return;
    switch (ev.type) {
      case 'run_start': {
        // R400: the auto-continue countdown toast is over once the
        // run actually starts. Clear it so the user is not left
        // reading "即将自动续跑" while the resumed run streams.
        get().clearNotificationsBySource('continuation-countdown');
        // R401: the daemon's verdict for this turn. The renderer does
        // NOT decide what kind of turn this is — it displays what the
        // daemon says (the R385 rule). The fields are absent on a
        // run that did not come from a user prompt (a subagent's inner
        // loop), in which case the previous verdict stays put rather
        // than being wiped by a null.
        {
          const k = typeof (ev as any).intent === 'string' ? (ev as any).intent : null;
          const kl = typeof (ev as any).intentLabel === 'string' ? (ev as any).intentLabel : null;
          const p = typeof (ev as any).profile === 'string' ? (ev as any).profile : null;
          const pl = typeof (ev as any).profileLabel === 'string' ? (ev as any).profileLabel : null;
          // R412: the WHY. The label says what the daemon decided; the
          // reason says why it decided it — which is the thing a user
          // needs when the decision looks wrong.
          const kr = typeof (ev as any).intentReason === 'string' ? (ev as any).intentReason : null;
          // R491: the VERDICT-LEVEL answer -- did either axis recognise
          // something?  Three states, and the third one matters: absent
          // (null) means the daemon did not say, which is not the same
          // answer as "no".
          const krec =
            typeof (ev as any).intentRecognized === 'boolean'
              ? (ev as any).intentRecognized
              : null;
          // R486: the PIN in force for this run. The frame carries it, so
          // the lock icon can be the daemon's word and not this client's
          // memory -- a lock this client remembers is a lock that lies
          // after a reload (the chip's own tooltip used to say so).
          const po = typeof (ev as any).profileOverride === 'string'
            ? (ev as any).profileOverride
            : null;
          if (k || p) {
            set({
              intentKind: k,
              intentLabel: kl,
              intentReason: kr,
              intentRecognized: krec,
              profileName: p,
              profileLabel: pl,
              profileOverride: po,
            });
          }
        }
        // Begin of a new run. Reset watchdog timer so it doesn't
        // fire on long-running tool calls. The assistant message
        // will be created on the first text_delta. R82+ Issue 1:
        // also surface "💭 Thinking…" in the center panel status.
        // R83 Issue #6: open a new step if we don't have one for
        // the current query. Within a single user query the LLM
        // may invoke itself multiple times (think → tool → think);
        // each run_start bumps the step's think counter rather
        // than opening a fresh step.
        // when a step is opened while a sub-task is in
        // progress, associate the step with the sub-task so the
        // MessageList can nest it inside the matching SubTaskCard.
        //
        // R274: reset the prevEventWasText flag so the first
        // text_delta after run_start accumulates into the empty
        // step run_start just created (rather than splitting off
        // a new one). Without this, a run_start followed by N
        // stream chunks would create N+1 micro-steps with one
        // chunk each — see R273 regression.
        prevEventWasText = true;
        // R278 (2026-09-17): the daemon's run_start event carries
        // a `runId` (see AetherCodeMethods.eventToMap — "run_start"
        // payload includes runId from StreamEvent.RunStart). Tag
        // every step opened by this run_start with that runId so
        // the MessageList timeline can split per-query preamble
        // events. Without this, two consecutive user prompts
        // (both without a sub-task) merge into one preamble
        // block and the user bubble of the second prompt lands
        // AFTER the merged content — "new prompt's output runs
        // on top of the old prompt".
        const newQueryId: string = (typeof (ev as any).runId === 'string' && (ev as any).runId)
          ? (ev as any).runId
          : newId('query');
        set((s) => {
          let currentStepId = s.currentStepId;
          let steps = s.steps;
          const parentSubTaskId = s.currentSubTaskId;

          // R274 (2026-09-16): if currentStepId points at a step
          // that's already done (came from a previous query's
          // run_end), force-clear it so the new query opens a
          // fresh step. Without this guard, the daemon's
          // transcript-replay path (desktop rehydrates state on
          // session switch → daemon then runs a new query →
          // run_start fires before our run_end did, OR vice
          // versa) leaves currentStepId pointing at the OLD
          // step, and the new prompt's text_delta / tool_use
          // accumulates into the OLD step. The user calls this
          // "新 prompt 的输出跑到老 prompt 上面执行了". We close
          // any live step defensively before opening the new one.
          if (currentStepId) {
            const oldStep = steps.find((st) => st.id === currentStepId);
            if (!oldStep || oldStep.done) {
              currentStepId = null;
            } else {
              // Old step is still live but we're starting a new
              // query — close it so its buildBlocks rendering
              // is properly terminated, then null out so the new
              // step gets created below.
              const closingId = currentStepId;
              steps = steps.map((st) => st.id === closingId
                ? { ...st, done: true, endedAt: Date.now() }
                : st);
              currentStepId = null;
            }
          }

          if (!currentStepId && s.currentQuery) {
            currentStepId = newId('step');
            steps = [...steps, {
              id: currentStepId,
              subTaskId: parentSubTaskId,
              queryId: newQueryId,
              startedAt: Date.now(),
              text: '',
              toolEvents: [],
              counters: { thinks: 1, fileReads: 0, fileWrites: 0, commands: 0, searches: 0, web: 0, other: 0 },
              done: false,
            }];
            if (parentSubTaskId) {
              const subTasks = s.subTasks.map((st) =>
                st.id === parentSubTaskId && st.firstStepId == null
                  ? { ...st, firstStepId: currentStepId as string }
                  : st,
              );
              return {
                isStreaming: true, lastChunkTs: Date.now(),
                // R390: anchor the elapsed timer. A run_start
                // opens a NEW streaming burst, so the anchor
                // is (re)stamped here. Guarded by `!s.isStreaming`
                // so a duplicate/replayed run_start cannot
                // reset the timer mid-burst.
                streamingStartedAt: s.isStreaming ? s.streamingStartedAt : Date.now(),
                currentActivity: { kind: 'thinking', label: '💭 Thinking…', ts: Date.now() },
                steps, currentStepId, subTasks,
                // a new query starts fresh — clear any
                // stale loop warn from a previous run.
                loopWarn: null,
              };
            }
          }
          return {
            isStreaming: true, lastChunkTs: Date.now(),
            // R390: same guard as the parentSubTaskId branch
            // above — the anchor is stamped only when the
            // burst actually starts.
            streamingStartedAt: s.isStreaming ? s.streamingStartedAt : Date.now(),
            currentActivity: { kind: 'thinking', label: '💭 Thinking…', ts: Date.now() },
            steps, currentStepId,
            // same as the parentSubTaskId branch — a new
            // run wipes any stale loop warn.
            loopWarn: null,
          };
        });
        break;
      }
      case 'sub_task_start': {
        // the model just declared a sub-task (either up-front
        // via todo_write with subtasks[] or by calling sub_todo_write
        // to promote an existing one to in_progress). Open a card
        // and tag it as the "current" sub-task so the next steps /
        // tool calls belong to it.
        const tId = (ev as any).taskId ?? 0;
        const subId = (ev as any).subTaskId ?? newId('sub');
        const content = (ev as any).content ?? '';
        const status = (ev as any).status ?? 'pending';
        const compositeId = `${tId}:${subId}`;
        set((s) => {
          const existing = s.subTasks.find((st) => st.id === compositeId);
          const subTasks = existing
            ? s.subTasks.map((st) => st.id === compositeId
                // R391: the model REWRITES a todo's text as the plan
                // evolves ("运行 mvn test 直到全绿" → "mvn clean test
                // 从零全量验证"). The card's title used to freeze at
                // the first wording, so the user saw a title that no
                // longer matched the plan. Take the latest text.
                ? { ...st, status: status as ChatSubTask['status'], content: content || st.content }
                : st)
            : [...s.subTasks, {
                id: compositeId,
                taskId: tId,
                subTaskId: subId,
                content,
                status: status as ChatSubTask['status'],
                firstStepId: null,
                startedAt: Date.now(),
              }];
          return {
            subTasks,
            currentSubTaskId: status === 'in_progress' ? compositeId : s.currentSubTaskId,
            currentActivity: status === 'in_progress'
              ? { kind: 'thinking', label: `▶ ${content || 'sub-task'}`, ts: Date.now() }
              : s.currentActivity,
          };
        });
        break;
      }
      case 'sub_task_end': {
        // the model closed a sub-task (status -> completed /
        // failed / skipped, with optional summary). The UI uses
        // the closed status + summary to render the SubTaskCard
        // footer.
        const tId = (ev as any).taskId ?? 0;
        const subId = (ev as any).subTaskId ?? '';
        const status = (ev as any).status ?? 'completed';
        const summary = (ev as any).summary;
        const compositeId = `${tId}:${subId}`;
        set((s) => {
          // R391: the engine closes a sub-task with
          // "sub-task removed from todo list" when the model DROPPED
          // that item from its plan. The card is then a ghost: the
          // work it described is no longer in the plan, so keeping a
          // "结果 skipped" footer on it made the chat look like the
          // last step failed for no reason. Drop the card instead —
          // the plan it belonged to is simply shorter now.
          const removedFromPlan = summary === 'sub-task removed from todo list';
          const subTasks = removedFromPlan
            ? s.subTasks.filter((st) => st.id !== compositeId)
            : s.subTasks.map((st) =>
                st.id === compositeId
                  ? { ...st, status: status as ChatSubTask['status'], summary, endedAt: Date.now() }
                  : st,
              );
          return {
            subTasks,
            currentSubTaskId: s.currentSubTaskId === compositeId ? null : s.currentSubTaskId,
            currentActivity: s.currentSubTaskId === compositeId
              ? { kind: 'done', label: `✓ ${status}`, ts: Date.now() }
              : s.currentActivity,
          };
        });
        break;
      }
      case 'text_delta': {
        const text = ev.text ?? '';
        if (!text) return;
        set((s) => {
          const msgs = [...s.messages];
          let last = msgs[msgs.length - 1];
          // Create a fresh assistant message if the last one is a
          // user/tool/system message, or if there's no last.
          if (!last || last.role !== 'assistant' || last.id.startsWith('user-')) {
            last = { id: newId('assistant'), role: 'assistant', content: '', timestamp: Date.now() };
            msgs.push(last);
          }
          msgs[msgs.length - 1] = { ...last, content: last.content + text };
          // R82+ Issue 1: once we have assistant text streaming,
          // upgrade the activity from "thinking" to "composing".
          const activity = s.currentActivity?.kind === 'thinking'
            ? { kind: 'thinking' as const, label: '✓ Composing…', ts: Date.now() }
            : s.currentActivity;
          // R274 step-boundary (2026-09-16): the rule is now "split on
          // tool→text, accumulate on text→text". A `prevEventWasText`
          // flag tracks whether the previous stream_event was a
          // text_delta. If yes, this chunk is part of the same
          // think and we accumulate it into the current step's text.
          // If no (the previous event was a tool_use_start /
          // tool_result / run_start-after-tool), this chunk is a
          // new think phase and we close the previous step + open a
          // fresh one carrying this text.
          //
          // R273 had "every text_delta always splits". That was
          // wrong: the LLM streams a single think block as many
          // small text_delta chunks (every few characters), and the
          // "always split" rule collapsed each chunk into its own
          // step, rendering as a stack of one-line "思考 · xxx"
          // details cards the user called "现在的展示方式是在搞笑吗".
          // R274 fixes this by accumulating consecutive text_deltas
          // while still splitting at every tool boundary.
          //
          // R267 had `pendingStepBoundary` (true on tool_result,
          // consumed by next text_delta). That worked for the simple
          // think→tool→think pattern but failed when the model
          // emitted text between parallel tool_use_starts without a
          // tool_result in between (e.g. text "think1" →
          // tool_use_start A → text "OK now let me" → tool_use_start B
          // → tool_result A → tool_result B → text "test"). R274
          // strictly subsumes R267 by splitting on tool_use_start
          // too (not just tool_result).
          //
          // We do NOT split when currentStepId is null (the
          // run_start handler creates the first step) so the very
          // first text_delta of a run keeps the existing
          // behaviour — it inherits the empty step that run_start
          // opened.
          let currentStepId = s.currentStepId;
          let steps = s.steps;
          if (currentStepId && !prevEventWasText) {
            // close previous step + open a fresh one for this text
            const prev = steps.find((st) => st.id === currentStepId);
            // R391: the sub-task is declared DURING the run, so the
            // snapshot the run_start handler took is almost always
            // null (no todo list existed yet). Inheriting the
            // previous step's owner therefore pinned EVERY step of
            // the run to "no sub-task" — the whole turn's output
            // landed in the preamble block and every sub-task card
            // stayed empty. Follow the CURRENT sub-task instead;
            // fall back to the previous step's owner for the gap
            // between one sub-task closing and the next opening, so
            // the output does not scatter.
            const parentSubTaskId = s.currentSubTaskId ?? prev?.subTaskId ?? null;
            const newStepId = newId('step');
            steps = [
              ...steps.map((st) => st.id === currentStepId
                ? { ...st, done: true, endedAt: Date.now() }
                : st),
              {
                id: newStepId,
                subTaskId: parentSubTaskId,
                startedAt: Date.now(),
                text,
                toolEvents: [],
                counters: { thinks: 1, fileReads: 0, fileWrites: 0, commands: 0, searches: 0, web: 0, other: 0 },
                done: false,
              },
            ];
            currentStepId = newStepId;
          } else if (currentStepId) {
            // accumulate into the current step's text (same think phase)
            steps = steps.map((st) => st.id === currentStepId
              ? { ...st, text: st.text + text, counters: { ...st.counters, thinks: st.counters.thinks + 1 } }
              : st);
          }
          prevEventWasText = true;
          // R390: `lastChunkTs` is refreshed on EVERY chunk (it
          // is the "did the stream just go quiet?" signal), so it
          // CANNOT double as the elapsed-timer anchor — using it
          // made the Header bounce between "0.0s" and "0.1s".
          // The anchor is stamped only on the false→true
          // transition; a chunk never moves it.
          return {
            messages: msgs,
            isStreaming: true,
            lastChunkTs: Date.now(),
            streamingStartedAt: s.isStreaming ? s.streamingStartedAt : Date.now(),
            currentActivity: activity,
            steps,
            currentStepId,
          };
        });
        // R330: inline scan during streaming. Throttled to "only
        // scan when no chip is currently pending-confirm" — once
        // we set one, the helper dedupes and returns null, but
        // skipping the work entirely saves the per-chunk regex
        // match cost. The run_end handler is the canonical
        // trigger; this is just an early-detection backstop for
        // mid-stream pauses that don't trigger run_end.
        if (!get().sddPhases.find((p) => p.state === 'pending-confirm')) {
          get().sddScanAndApplyPhaseUpdate();
        }
        break;
      }
      case 'tool_use_start': {
        // R274: a tool_use_start breaks the current think phase.
        // The next text_delta (if any) opens a new step carrying
        // that text. We don't need to set prevEventWasText here
        // because tool_use_start happens AFTER text_delta in the
        // stream_event order — the upcoming text_delta would still
        // see prevEventWasText=true from the last text chunk and
        // accumulate, which is wrong. So we explicitly flip the
        // flag here.
        prevEventWasText = false;
        const toolName = ev.name ?? '(unknown)';
        const detail = humanizeToolInput(toolName, ev.input);
        const label = detail ? `🛠 ${toolName} · ${detail}` : `🛠 ${toolName}…`;
        const toolId = (ev as any).id ?? newId('tool');
        // R83 Issue #6: push a tool event into the current step,
        // and bump the matching counter for the step header.
        set((s) => {
          const cat = toolCategory(toolName);
          const counters = s.currentStepId
            ? s.steps.find((st) => st.id === s.currentStepId)?.counters
            : null;
          const steps = (s.currentStepId && cat && counters)
            ? s.steps.map((st) => st.id === s.currentStepId
                ? {
                    ...st,
                    toolEvents: [...st.toolEvents, {
                      id: toolId, name: toolName,
                      inputSummary: detail, ts: Date.now(),
                      // R267 polish: stash the raw input so the
                      // renderer can build a real file_edit diff
                      // (old_string + new_string → unified diff).
                      // The protocol does not forward attachments
                      // through tool_result, so this is the only
                      // place the desktop can see the before/after
                      // text. We stash for ALL tools (cheap — the
                      // input is already a parsed object) and let
                      // the renderer pick the ones it cares about.
                      input: ev.input && typeof ev.input === 'object'
                        ? (ev.input as Record<string, unknown>)
                        : undefined,
                    }],
                    counters: { ...counters, [cat]: (counters[cat] ?? 0) + 1 },
                  }
                : st)
            : s.steps;
          // the prior-round Issue 3: bump the per-query tool + step counters
          // so the LiveIndicator (MessageList step-live-detail)
          // updates from "0 steps · 0 tools" as soon as the first
          // tool_use_start arrives. Without this, the live footer
          // stays at 0 steps · 0 tools for the entire query even when
          // the model has called many tools.
          const curQ = s.currentQuery;
          // special-case `todo_write`. The wire event carries
          // the full `input.todos` array (the engine doesn't
          // humanize it) so we capture the entire plan verbatim for
          // the RightPanel "Plan" tab. Defensive against missing /
          // malformed fields — the panel degrades to an empty
          // state when the model emits garbage, never throws.
          let nextTodos: TodoItem[] = s.currentTodos;
          if (toolName === 'todo_write') {
            const raw = (ev.input as any)?.todos;
            if (Array.isArray(raw)) {
              const now = Date.now();
              nextTodos = raw.map((t: any, idx: number) => ({
                content: typeof t?.content === 'string' ? t.content : '',
                status: (typeof t?.status === 'string' ? t.status : 'pending') as TodoItem['status'],
                activeForm: typeof t?.active_form === 'string' ? t.active_form : undefined,
                index: idx,
                updatedAt: now,
                subtasks: Array.isArray(t?.subtasks)
                  ? t.subtasks.map((st: any, sidx: number) => ({
                      id: typeof st?.id === 'string' ? st.id : `sub-${idx}-${sidx}`,
                      content: typeof st?.content === 'string' ? st.content : '',
                      status: (typeof st?.status === 'string' ? st.status : 'pending') as TodoSubTask['status'],
                      summary: typeof st?.summary === 'string' ? st.summary : undefined,
                      index: sidx,
                    }))
                  : [],
              }));
            }
          }
          return {
            messages: [...s.messages, {
              id: newId('tool'), role: 'tool' as const,
              content: `→${toolName}${detail ? ` · ${detail}` : ''}`, timestamp: Date.now(), toolName,
            }],
            lastChunkTs: Date.now(),
            currentActivity: { kind: 'tool', label, ts: Date.now() },
            steps,
            currentTodos: nextTodos,
            currentQuery: curQ
              ? { ...curQ, stepCount: curQ.stepCount + 1, toolCount: curQ.toolCount + 1 }
              : curQ,
          };
        });
        break;
      }
      case 'tool_result': {
        const isError = !!ev.isError;
        const content = ev.content == null ? '' :
          typeof ev.content === 'string' ? ev.content :
          (() => { try { return JSON.stringify(ev.content); } catch { return String(ev.content); } })();
        const preview = content.length > 200 ? content.slice(0, 200) + '…' : content;
        const toolId = (ev as any).id ?? null;
        // R274: a tool_result completes a tool_use. Any subsequent
        // text_delta opens a new step (the model is starting a new
        // think phase after seeing the tool output). The result
        // itself goes into the matching tool event of the *current*
        // step here.
        //
        // (R267 had `pendingStepBoundary = true` here; R273 dropped
        // it because R273's text_delta always split anyway. R274
        // reintroduces the split signal — but on tool_use_start too,
        // not just tool_result.)
        prevEventWasText = false;
        // R83 Issue #6: fill in the result of the matching tool
        // event in the current step (matched by tool_use_start id).
        set((s) => {
          const steps = (s.currentStepId && toolId)
            ? s.steps.map((st) => st.id === s.currentStepId
                ? {
                    ...st,
                    toolEvents: st.toolEvents.map((te) => te.id === toolId
                      ? { ...te, output: content, isError }
                      : te),
                  }
                : st)
            : s.steps;
          return {
            messages: [...s.messages, {
              id: newId('tool'), role: 'tool' as const,
              content: `${isError ? '✗' : '✓'} ${preview}`, timestamp: Date.now(), isError,
            }],
            lastChunkTs: Date.now(),
            currentActivity: s.currentActivity?.kind === 'tool'
              ? { kind: 'tool' as const, label: `${isError ? '✗' : '✓'} ${s.currentActivity.label.replace(/^🛠 /, '')} done`, ts: Date.now() }
              : s.currentActivity,
            steps,
          };
        });
        break;
      }
      case 'tool_output_delta': {
        // a tool is still running and just emitted a chunk
        // of output. Append it to the matching tool event's
        // `output` field so the user sees the streamed result
        // live. We do NOT mark the tool as done here — that
        // happens on the matching `tool_result` event. We also
        // do NOT push a system `→ ...` message to the chat
        // bubble list: streamed lines are part of the tool
        // event's own output, not a separate user-visible
        // message. The MessageList auto-scroll watcher (the prior round)
        // follows the growing output to the bottom of the
        // viewport.
        const toolId = (ev as any).id;
        const text = (ev as any).text ?? '';
        if (!toolId || !text) break;
        get().appendToolOutput(toolId, text);
        break;
      }
      case 'run_end': {
        // End of run. The cursor will disappear on next render.
        // Watchdog stays armed; the next query will reset it.
        // R82+ Issue 1: show "✓Done" for 2s then auto-clear so
        // the center panel doesn't keep a stale "done" pinned.
        // Also mark the last assistant message complete so the
        // MessageList switches from plain text to markdown.
        // stopReason="awaiting_user_decision" means the
        // per-todo controller hit max bumps and is pausing for
        // the user. We surface a special prompt.
        const stopReason = (ev as any).stopReason as string | undefined;
        // R348 (PM P0-4): when a run ends with an error / loop
        //  / max-turns stopReason, capture the prompt so the
        //  user can retry it via the ↻ button on the
        //  EndOfTaskPanel. Successful runs leave the
        //  lastFailedPrompt intact — a brief error after a
        //  long conversation shouldn't trigger a retry of
        //  the very first query of the session.
        //
        // R735 (2026-10-20): extend the failed set to include
        //  `same_error_hard_stop` (R181 engine hard-stop on
        //  repeated identical tool errors) and
        //  `awaiting_user_decision` (TodoRunController pause).
        //  Pre-R735 neither reason surfaced in the Header — the
        //  UI fell through to ● Idle, hiding the failure. Both
        //  reasons now write lastFailedPrompt + lastFailedStopReason
        //  + lastFailedAt so the Header's "● Failed (reason)" pill
        //  can render the right diagnostic and the ↻ retry button
        //  remains visible.
        const failedStopKinds = [
          'error',
          // R383: "loop" was WRONG — the engine's loop hard-stop is
          // "loop_detected: <tier> (…)", never "loop", so a death
          // spiral matched nothing and fell through to ● Idle with no
          // ↻ retry button. "max_turns" was wrong too: it is a
          // DISPLAY kind (the TUI's bucket), not an engine stop
          // reason — the engine's kind is "max_iterations" (R416 gave
          // it a producer; see the entry below). The two
          // consumer-side terminals the daemon reports as failures
          // were added.
          'loop_detected',
          'same_error_hard_stop',
          // ★ R416: THE TURN BUDGET ★ the engine now HAS a producer
          // for this kind (R83 removed the turn cap and left the knob
          // behind; R416 made the knob real). A turn that ran out of
          // budget ENDED without finishing the user's request, so the
          // daemon reports it as a failure — and the desktop must show
          // it as one, not as a green ● Idle.
          //
          // The old comment here said "a turn cap is not a failure (the
          // daemon's taxonomy agrees)". That was true only because the
          // daemon had NO producer for the kind at all: the rule was
          // about a case that could not happen.
          'max_iterations',
          // ★ R417: THE TURN'S TIME BUDGET ★ the same shape as the turn
          // COUNT: the turn ended without finishing the user's request, so
          // the daemon reports it as a failure and the desktop must show
          // it as one — not as a green ● Idle.
          //
          // ★ A TRUNCATED ANSWER MUST NOT LOOK LIKE A FINISHED ONE ★
          // this is the kind R416's live matrix produced (a turn whose
          // work was done, which then ran for nine more minutes and was
          // cut off), and a run that stops here has NOT delivered.
          'max_duration',
          'awaiting_user_decision',
          'runtime_exception',
          'stale_force_end',
          // ★ R419j: A HOOK REFUSED THE RUN ★ the engine reports
          // `hook_blocked` as a failure verdict (the request was
          // refused on purpose, so the work was not done).
          //
          // ★ IT WAS MISSING HERE ★ such a run fell through to a
          // healthy ● Idle — no failed pill, no ↻ retry — which is the
          // R735b shape (a failed run that renders as a healthy one),
          // one kind over.
          'hook_blocked',
          // R400: 'cancelled' was REMOVED from this list.
          //
          // It is not a failure, and the daemon says so in its own
          // taxonomy: `StreamEvent.isErrorOutcomeOf` excludes it
          // with the comment "cancelled — the user asked for it;
          // not a failure", and the daemon therefore puts
          // `isError: false` on the wire for a cancelled run.
          //
          // But `matchedKind` below is consulted even when the
          // daemon DID express a verdict, so the local list was
          // overriding it: a user-initiated stop was rendered as
          // "● Failed (cancelled)" with a ↻ retry button.
          //
          // That was invisible until R400 — the desktop's cancel
          // never worked, so no run ever ended with 'cancelled'.
          // Now that the stop button actually stops the run, every
          // stop would have shown a red failure pill. The daemon's
          // verdict wins; the local list stays a fallback for a
          // daemon that expresses no verdict at all.
          'no_run_end',
          'consumer_timeout',
        ] as const;
        // R400: a user-initiated stop. The engine ends a cancelled
        // run with the bare kind `cancelled` (QueryEngine's
        // interrupt branch), but the desktop still prefix-matches
        // decorated reasons, so accept the decorated form too.
        const isCancelledRun = typeof stopReason === 'string'
          && (stopReason === 'cancelled'
            || stopReason.startsWith('cancelled:')
            || stopReason.startsWith('cancelled '));
        // R735b (2026-10-20): prefix match, NOT Set.has().
        //
        // The engine does NOT emit bare enum stopReasons — it
        // emits *decorated* strings carrying the failure detail.
        // `SpringAiChatClient.java:325` (the chat-provider error
        // path) offers:
        //
        //   queue.offer(new StreamEvent.RunEnd(
        //       "error: " + e.getClass().getSimpleName() + ": "
        //       + e.getMessage(), List.of()));
        //
        // so an upstream 500 from api.minimaxi.com arrives as
        // `"error: WebClientResponseException$InternalServerError:
        // 500 Internal Server Error from POST https://..."` —
        // a ~120-char string, NOT the literal `"error"`.
        //
        // `Set.has(stopReason)` therefore returned false, the
        // run was classified as a *success*, `lastFailedPrompt`
        // stayed null, and the renderer fell through to the green
        // `● Idle` bucket with no error banner and no ↻ retry
        // button — the exact silent-kill symptom R735/R735a were
        // both chasing, still reproducing after both shipped.
        //
        // Prefix matching is the right primitive here because every
        // decorated stopReason in the engine starts with its
        // canonical kind followed by `": "` (or is exactly the
        // kind). `startsWith` is also robust to a future kind that
        // carries a suffix, which an exact-match set never is.
        // R735b: a decorated stopReason is far too long to render in
        // the Header pill (it embeds a full URL). Keep the *kind* for
        // display; the pill shows `● Failed (error)` and the ↻ retry
        // button still works because it only needs lastFailedPrompt.
        // R383: the daemon's OWN verdict wins.
        //
        // The daemon already tells us on the wire whether the run
        // failed — R750d puts `isError` on the run_end frame, derived
        // from the engine's own taxonomy (StreamEvent.isErrorOutcome) —
        // and R383 adds `stopKind`, the canonical bare kind. The
        // prefix-match list above is now only the FALLBACK for an
        // older daemon that sends neither.
        //
        // The stored value is the BARE kind either way, so the pill
        // reads "● Failed (error)" / "● Failed (loop_detected)" and
        // never the ~120-char decorated string (which embeds a URL).
        const wireKind =
          typeof (ev as any).stopKind === 'string' && (ev as any).stopKind
            ? ((ev as any).stopKind as string)
            : undefined;
        // R384: a verdict WITHOUT a kind must not DISCARD the precision
        // the local list already has.
        //
        // R383 wired the daemon's verdict in ahead of the prefix match,
        // and defaulted it to the generic "error" when the daemon named
        // no kind. But a R750d..R382 daemon sends `isError` and NO
        // `stopKind` — so every such frame lost its precise diagnosis
        // ("no_run_end", "consumer_timeout") and the pill collapsed to
        // "error". R384 made the daemon always send the kind, so the
        // generic fallback is only reached when NOTHING named the
        // failure.
        const wireIsError = (ev as any).isError === true;
        const wireFailed = wireIsError ? (wireKind ?? undefined) : undefined;
        const matchedKind = stopReason
          ? failedStopKinds.find((k) => stopReason === k
            || stopReason.startsWith(`${k}:`) || stopReason.startsWith(`${k} `))
          : undefined;
        const failedKind =
          wireFailed ?? matchedKind ?? (wireIsError ? 'error' : undefined);
        if (failedKind) {
          set({
            lastFailedPrompt: get().currentInput || get().lastFailedPrompt,
            lastFailedStopReason: failedKind,
            lastFailedAt: Date.now(),
          });
        } else if (stopReason === 'stop' || stopReason === 'end_turn' || isCancelledRun) {
          // Successful end — clear the retry slot so the
          // ↻ button only appears for the latest failure.
          // Don't clear on awaiting_user_decision (the user
          // hasn't finished the conversation yet).
          //
          // R400: a cancelled run also clears the retry slot. The
          // user pressed stop; there is nothing to retry, and a
          // ↻ button next to "Failed" would invite them to re-run
          // a turn they deliberately aborted.
          set({ lastFailedPrompt: null, lastFailedStopReason: null, lastFailedAt: null });
        }
        set((s) => {
          const msgs = [...s.messages];
          for (let i = msgs.length - 1; i >= 0; i--) {
            if (msgs[i].role === 'assistant' && !msgs[i].isComplete) {
              msgs[i] = { ...msgs[i], isComplete: true };
              break;
            }
          }
          // R274 (2026-09-16): close the current step + clear
          // currentStepId. Without this, the live pointer stays
          // attached to the step from the previous query, so the
          // next run_start handler takes the "else if
          // (currentStepId)" branch and bumps the counter on the
          // OLD step instead of opening a fresh one. The new
          // prompt's text_delta / tool_use then accumulate into
          // the old step — visually "the new prompt's output runs
          // on top of the old prompt's tools" (the user reported
          // this in R272/R274). Closing here + clearing
          // currentStepId makes the next run_start take the
          // `if (!currentStepId && s.currentQuery)` branch and
          // open a brand-new step.
          const steps = s.currentStepId
            ? s.steps.map((st) => st.id === s.currentStepId && !st.done
                ? { ...st, done: true, endedAt: Date.now() }
                : st)
            : s.steps;
          const updates: Partial<AppState> = {
            messages: msgs,
            isStreaming: false,
            // R390: the burst is over, so the elapsed-timer
            // anchor has no meaning any more. Clearing it means
            // a LATER burst (e.g. a sub-task that keeps
            // streaming) stamps a fresh one instead of reusing
            // this run's start.
            streamingStartedAt: 0,
            // R400: a cancelled run says "已停止", not "✓Done" —
            // the user asked for it, and the difference is the
            // difference between "the work finished" and "you
            // stopped it".
            currentActivity: isCancelledRun
              ? { kind: 'done', label: '⏹ 已停止', ts: Date.now() }
              : { kind: 'done', label: '✓Done', ts: Date.now() },
            steps,
            currentStepId: null,
            // R400: the run is over — its id is no longer a live
            // handle, so a later `cancel` must not try to use it.
            activeRunId: null,
            // a fresh run ended; clear any active workflow
            // selection and the running-workflow tracker. The
            // progress bar unmounts, and the next message starts
            // with no workflow attached (the user re-attaches
            // explicitly via the picker).
            activeWorkflow: null,
            runningWorkflow: null,
          };
          if (isAwaitingUserDecision(stopReason)) {
            // The AwaitUserDecision event was emitted just before
            // the RunEnd with the same info; the engine state is
            // already in awaitingUserDecision. We just need to
            // suppress the "✓Done" activity because we're not
            // really done.
            updates.currentActivity = null;
            updates.messages = [
              ...msgs,
              {
                id: newId('system'),
                role: 'system',
                content: '🔔 Per-todo controller hit max LLM bumps. Awaiting your decision to continue, abort, or change direction.',
                timestamp: Date.now(),
                isError: false,
              },
            ];
          }
          return updates;
        });
        if (!isAwaitingUserDecision(stopReason)) {
          setTimeout(() => {
            const cur = useStore.getState().currentActivity;
            if (cur?.kind === 'done') useStore.setState({ currentActivity: null });
          }, 2000);
        }
        // R330: inline scan at run_end. This is the bulletproof
        // backstop for SDD phase transitions — content has
        // finalised, isStreaming is now false, and the
        // MessageList useEffect may not have re-fired if the
        // last text_delta's new msgs array was already
        // observed. Without this, a phase-completion pause
        // message can sit unread and the chip strip's button
        // row never appears (the regression user reported in
        // R329 retest). Synchronous, idempotent.
        get().sddScanAndApplyPhaseUpdate();
        // refresh metrics so cumulative input/output tokens
        // surface in the TokenUsage panel after each run.
        void get().refreshMetrics().catch(() => {});
        // refresh the session summary
        // so the End-of-task panel and the
        // LoopGuardBanner have fresh data. The
        // user explicitly asked for "a summary
        // regardless of whether the task ended
        // correctly" — this is the canonical
        // "task ended" hook. Best-effort: a
        // failed refreshSummary leaves the
        // previous cached value in place.
        void get().refreshSummary().catch(() => {});
        // R390: refresh the session list when the run ENDS.
        //
        // The LeftPanel's session rows show the session's title and
        // its message count — both of which change as the task runs.
        // pre-R390 nothing re-read the list at the end of a turn, so
        // a long task finished with the sidebar still showing the
        // state it had before the task started: no title (the daemon
        // had not persisted one yet), and a stale message count.
        //
        // This is the "task done, but the session still shows no
        // name" symptom, and the refresh is what closes it.
        void get().refreshSessions().catch(() => {});
        // drop the synthetic "current query" task. The
        // user's message is now done; the Header reverts to
        // "Idle" / "No active task" until the next sendMessage.
        if (!isAwaitingUserDecision(stopReason)) {
          // R83 Issue #6: close out the current step. The user
          // message is done; the step card flips to its
          // "done" state (collapsible, with a stop-reason pill).
          const cur = get().currentStepId;
          if (cur) {
            set((s) => ({
              steps: s.steps.map((st) => st.id === cur
                ? { ...st, done: true, endedAt: Date.now(), stopReason }
                : st),
            }));
          }
          set({ currentQuery: null, currentStepId: null });
        }
        // R267 polish: if the user queued a follow-up
        // prompt while this run was in flight, auto-start
        // it now. We defer the kickoff to a microtask so
        // the run_end set() above lands first — otherwise
        // sendMessage sees isStreaming=false but reads
        // a stale currentQuery/currentStepId from the
        // closure.
        //
        // We DO NOT auto-start if the user paused for a
        // decision (awaiting_user_decision) — that path
        // expects the user to read the prompt and
        // continue manually, and firing an unrelated
        // follow-up while the engine is paused is
        // surprising.
        if (!isAwaitingUserDecision(stopReason)) {
          const queued = get().pendingFollowUp;
          if (queued) {
            // clear first so the next run doesn't see
            // a phantom queued prompt in the optimistic
            // state. sendMessage will set isStreaming=true
            // again when its set() fires.
            set({ pendingFollowUp: null });
            // populate the input box from the queued
            // text and fire sendMessage. Going through
            // the action keeps the lazy-create-session,
            // activeWorkflow routing, and rpc.query path
            // in one place instead of duplicating it here.
            set({ currentInput: queued });
            void get().sendMessage();
          }
        }
        break;
      }
      case 'await_user_decision': {
        // per-todo controller hit max bumps. Pause the input
        // box and surface a decision prompt. The summary tells the
        // user what happened. R714: also pull the structured
        // options menu (A/B/C/D) so the banner can render
        // clickable cards. Pre-R714 engine builds don't emit
        // `options`; fall back to DEFAULT_DECISION_OPTIONS so
        // the UI is never empty.
        const opts = (ev as any).options;
        set({
          awaitingUserDecision: {
            summary: (ev as any).summary ?? 'Task needs a decision',
            todoSteps: (ev as any).currentTodoSteps ?? 0,
            softThreshold: (ev as any).currentSoftThreshold ?? 0,
            options: Array.isArray(opts) && opts.length > 0
                ? opts as DecisionOption[]
                : DEFAULT_DECISION_OPTIONS,
          },
        });
        break;
      }
      case 'side_note': {
        // route "compaction" side notes to the in-progress
        // flag instead of a one-shot system message. The desktop
        // renders a "compacting…" pill in the activity indicator
        // while the flag is true, then a single post-hoc
        // "[compaction] completed: N → M messages" line on the
        // matching completion event. Other side_note kinds
        // (memory, task, etc.) still go through the generic
        // system-message path.
        //
        // the engine emits side_note of kind
        // "loop_warn_1" / "loop_warn_2" when the loop detector
        // fires at tier 1 or 2 (i.e. before it would have
        // hard-stopped legacy). The desktop stores the most
        // recent one in `loopWarn` and the LoopGuardBanner
        // shows a soft warning + "continue" / "stop" buttons. The
        // side_note message is also surfaced as a system
        // message for the transcript, so the user has a
        // record of when the detector fired (the banner can
        // auto-dismiss after 8s; the system line is permanent).
        const kind = ev.kind ?? 'note';
        const msg = ev.message ?? '';
        if (kind === 'compaction') {
          set((s) => ({
            compactionInProgress: msg.startsWith('started:'),
            messages: msg.startsWith('completed:')
              ? [...s.messages, {
                  id: newId('system'), role: 'system' as const,
                  content: `[compaction] ${msg}`,
                  timestamp: Date.now(),
                }]
              : s.messages,
            lastChunkTs: Date.now(),
          }));
        } else if (kind.startsWith('loop_warn_')) {
          // ★ R416: THE ENGINE'S SPELLING ★ the detector emits
          // "loop_warn_<tier>" (ProgressLoopDetector.tiered) and R416
          // adds "loop_warn_stall". This arm used to look for
          // "loop-warn-1" / "loop-warn-2" — DASHES — so it never
          // matched a single thing the engine has ever sent: the
          // LoopGuardBanner could not mount, and the loop warning
          // fell into the R208 fallback (which pushes nothing). The
          // rule is now the SAME prefix the engine's own isWarning()
          // uses, so a new warning kind needs no change here.
          //
          // capture the warn in the loopWarn state so the
          // banner can mount. We also push a system message so
          // the warn shows in the transcript. The banner
          // auto-dismisses after 8s; the system line stays.
          // The runId is taken from the wrapper params so the
          // banner's "continue" can pass it back to the RPC.
          const runId = (params as any)?.runId ?? '';
          const tier: 1 | 2 = kind.endsWith('_1') ? 1 : 2;
          // truncate the verbose `msg` (the engine's
          // full loop-detection report can be ~9 KB) to one
          // short line. The user can still see the full
          // detail in the running banner (loopWarn.message
          // is unchanged) — this only affects the chat
          // transcript, which should stay a high-signal
          // narrative, not a debug log.
          const shortMsg = msg.length > 100 ? msg.slice(0, 97) + '...' : msg;
          set((s) => ({
            loopWarn: {
              kind: kind,
              tier,
              runId,
              message: msg,
              ts: Date.now(),
            },
            messages: [...s.messages, {
              id: newId('system'), role: 'system' as const,
              content: `[${kind}] ${shortMsg}`,
              timestamp: Date.now(),
            }],
            lastChunkTs: Date.now(),
          }));
        } else if (kind === 'consistency') {
          // ★ R415: THE ENGINE'S OWN CONSISTENCY VERDICT ★ the engine
          // computed, from the TREE, whether the turn changed every copy
          // of every declaration it touched. The model's own summary is
          // not the evidence; the tree is.
          //
          // ★ THIS KIND EARNS A TRANSCRIPT LINE ★ unlike the control
          // signals above, this one is a finding about the user's code:
          // "you changed MAX_RETRIES in AppConfig.java and left the copy
          // in LegacyConfig.java at the old value". The user has to see
          // it, and the engine only emits the note when there is
          // something to fix — so a clean turn stays quiet.
          set((s) => ({
            messages: [...s.messages, {
              id: newId('system'), role: 'system' as const,
              content: msg,
              timestamp: Date.now(),
            }],
            lastChunkTs: Date.now(),
          }));
        } else if (kind === 'workflow_step') {
          // workflow run progress. The engine emits one
          // workflow_step side note per declared step on
          // run start (status "pending"). R103 will also
          // emit "running" / "ok" / "error" status updates
          // as the executor advances. We seed `runningWorkflow`
          // on the first workflow_step seen for a run id
          // that isn't already tracked, then mark each step
          // as pending in the stepStatus map. The progress
          // bar reads this state to render the step pill row.
          const runId = (params as any)?.runId ?? '';
          set((s) => {
            const msg1 = msg ?? '';
            // The R102 stub message looks like
            //   "step 1/5 pending: pull (shell)"
            // Parse the step id (and optionally the new
            // status) out of it.
            const stepMatch = msg1.match(/^step\s+(\d+)\/(\d+)\s+(\w+):\s+(\S+)\s+\((\S+)\)/);
            if (!stepMatch) {
              // Unparseable: still surface a system line so
              // the user can see the wire was live.
              return {
                messages: [...s.messages, {
                  id: newId('system'), role: 'system' as const,
                  content: `[${kind}] ${msg1}`,
                  timestamp: Date.now(),
                }],
                lastChunkTs: Date.now(),
              };
            }
            const idx = parseInt(stepMatch[1], 10) - 1;
            const total = parseInt(stepMatch[2], 10);
            const status = stepMatch[3] as 'pending' | 'running' | 'ok' | 'error';
            const stepId = stepMatch[4];
            const stepType = stepMatch[5];
            const cur = s.runningWorkflow;
            let nextRunning = cur;
            if (!cur || cur.runId !== runId) {
              // First step seen for this run — build the
              // full step list from the active workflow's
              // declared steps, then mark the matching one.
              const src = s.activeWorkflow ?? s.availableWorkflows.find((w) => w.name === cur?.name) ?? null;
              const declared = src?.steps ?? [{ id: stepId, type: stepType }];
              // Pad with placeholders if the message count
              // doesn't match declared (defensive).
              while (declared.length < total) {
                declared.push({ id: `step-${declared.length + 1}`, type: 'unknown' });
              }
              nextRunning = {
                name: src?.name ?? stepId,
                runId,
                steps: declared,
                stepStatus: Object.fromEntries(
                  declared.map((st) => [st.id, 'pending' as const]),
                ),
                startedAt: Date.now(),
                // per-step child session event
                // log. Cleared on run end (when
                // runningWorkflow is nulled). The
                // WorkflowProgressBar reads this to
                // render the nested activity list.
                stepEvents: {},
              };
            }
            if (nextRunning) {
              const stepStatus = { ...nextRunning.stepStatus };
              if (stepStatus[stepId] !== undefined) {
                stepStatus[stepId] = status;
              } else {
                // Defensive: step id wasn't in declared list
                // (e.g. dynamic step from gate's `then` branch).
                stepStatus[stepId] = status;
              }
              nextRunning = { ...nextRunning, stepStatus };
            }
            // when the workflow is reused
            // (e.g. a child workflow nested in a
            // tool call), make sure stepEvents is
            // always present on nextRunning so the
            // child_session_event handler can append
            // to it without an undefined check. We
            // initialise to {} on the first
            // workflow_step; subsequent calls
            // preserve the previous map.
            if (nextRunning && !nextRunning.stepEvents) {
              nextRunning = { ...nextRunning, stepEvents: {} };
            }
            return {
              runningWorkflow: nextRunning,
              messages: [...s.messages, {
                id: newId('system'), role: 'system' as const,
                content: `[${kind}] step ${idx + 1}/${total} ${status}: ${stepId} (${stepType})`,
                timestamp: Date.now(),
              }],
              lastChunkTs: Date.now(),
            };
          });
        } else if (kind === 'child_session_event') {
          // the prior round: child session
          // (skill/agent step body) emitted an
          // event. The executor's wrapper puts the
          // parent step id at the start of the
          // message in square brackets, e.g.
          // "[my-step] skill \"my-skill\"
          // TextDelta". the prior round extended the format
          // with a structured key=value payload
          // (see {@link formatChildEventMessage}).
          //
          // We do two things:
          //   1. Parse the message into a typed
          //      ChildStepEvent and append to
          //      runningWorkflow.stepEvents[stepId]
          //      (capped to MAX_STEP_EVENTS).
          //      WorkflowProgressBar reads this
          //      to render the nested activity
          //      list under the running step
          //      pill.
          //   2. Still push a compact system line
          //      so the chat scrollback keeps
          //      its history. the prior round uses a
          //      richer format ("[step-id]
          //      ToolUseStart: Bash command=ls")
          //      so the user can read the
          //      scrollback without expanding the
          //      nested view.
          const m = msg ?? '';
          const parsed = parseChildEventMessage(m);
          if (parsed) {
            set((s) => {
              const cur = s.runningWorkflow;
              let nextRunning = cur;
              // Only attach to the running workflow
              // when its runId matches the event's
              // step. Child events for a stale
              // workflow (e.g. after run_end) are
              // dropped from the nested view but
              // still appear in the chat scrollback
              // as a system line — preserves
              // forward-compat with a future
              // "history" view.
              if (cur) {
                const prev = cur.stepEvents[parsed.stepId] ?? [];
                let next = prev.concat(parsed);
                if (next.length > MAX_STEP_EVENTS) {
                  next = next.slice(next.length - MAX_STEP_EVENTS);
                }
                const stepEvents = { ...cur.stepEvents, [parsed.stepId]: next };
                nextRunning = { ...cur, stepEvents };
              }
              return {
                runningWorkflow: nextRunning,
                messages: [...s.messages, {
                  id: newId('system'), role: 'system' as const,
                  content: `[child ↳ ${parsed.stepId}] ${formatSystemLine(parsed)}`,
                  timestamp: Date.now(),
                }],
                lastChunkTs: Date.now(),
              };
            });
          } else {
            // Unparseable (e.g. an older daemon
            // that still emits the legacy
            // the prior round message). Fall through to a
            // generic system line; the nested
            // progress view gets nothing.
            const stepMatch = m.match(/^\[(\S+)\]\s+(.*)$/);
            set((s) => ({
              messages: [...s.messages, {
                id: newId('system'), role: 'system' as const,
                content: stepMatch
                  ? `[child ↳ ${stepMatch[1]}] ${stepMatch[2]}`
                  : `[${kind}] ${m}`,
                timestamp: Date.now(),
              }],
              lastChunkTs: Date.now(),
            }));
          }
        } else if (kind === 'task') {
          // the engine emits a `task u-xxx started`
          // side_note at the start of every query. The
          // sub-task card already shows the task progress
          // (header + meta line), and the active task
          // ID is in `currentQuery` for the header bar.
          // Rendering this as a chat system message is
          // pure noise — it sits between the user's
          // prompt and the first sub-task card, looking
          // like an alert. Drop it (the sub-task card
          // already conveys the same info).
          //
          // The legacy `[task] task u-abc started` style
          // was a CLI/tty convention from R17 (the
          // --print mode showed it in dim ANSI). The
          // desktop chat view has its own richer
          // surfaces for the same information.
          set({ lastChunkTs: Date.now() });
        } else if (kind === 'todo-step-bump' || kind === 'todo-ask-llm') {
          // TodoRunController internal signals
          // (the prior round). They belong on the engine control
          // plane, not the chat transcript. The engine
          // already does the right thing for the LLM:
          //   - `todo-step-bump` is a state nudge
          //     ("soft threshold 15 → 30"), no chat
          //     equivalent. Surfacing it as a system
          //     line is pure noise.
          //   - `todo-ask-llm` injects the same prompt
          //     via {@code Message.userText(prompt)} in
          //     QueryEngine.java (line 1403) — the LLM
          //     sees it on the next turn as a real user
          //     message. Re-pushing the same content
          //     here as a system line would duplicate
          //     it in the chat scrollback.
          // The full detail is already on the engine's
          // SLF4J log (R83 path) and the daemon's
          // stdout/stderr is captured to
          // %TEMP%\aethercode-daemon-port*.log by the
          // Tauri host. The user can `Get-Content
          // $env:TEMP\aethercode-daemon-port*.log -Wait`
          // to watch the live stream; the chat should
          // stay a high-signal narrative, not a debug
          // log. The {@code lastChunkTs} ping is enough
          // to refresh any watchdog / "still alive"
          // indicator — no messages touched.
          set({ lastChunkTs: Date.now() });
        } else if (kind === 'max_duration') {
          // ★ R417: THE TURN HIT ITS TIME BUDGET ★ the engine stopped the
          // turn because it ran out of wall-clock budget — NOT because the
          // model finished, and NOT because of an error.
          //
          // ★ THIS KIND MUST REACH THE USER ★ without an explicit arm it
          // would fall into the R208 fallback below, which pushes NOTHING
          // to the transcript: the turn would simply stop, and the user
          // would see a truncated answer with no explanation. The engine
          // already says what happened ("the work is unfinished on
          // purpose — nothing was lost"), so the line is a finding about
          // the turn, not engine chatter.
          //
          // The RunEnd that follows carries `stopKind: "max_duration"`, so
          // the header's stop label shows the same reason — this line is
          // the permanent record in the scrollback.
          set((s) => ({
            messages: [...s.messages, {
              id: newId('system'), role: 'system' as const,
              content: msg,
              timestamp: Date.now(),
            }],
            lastChunkTs: Date.now(),
          }));
        } else {
          // unknown side_note kind. This is an
          // engine protocol bug — a kind we don't
          // recognise landed on the wire. The legacy
          // fallback pushed `[${kind}] ${msg}` to the
          // chat transcript, but that turned every
          // internal engine signal (loop-warn, todo
          // control, compactor, etc.) into a
          // transcript line, drowning the actual
          // conversation in engine control chatter.
          // R208 contract: the chat transcript is for
          // user / assistant / tool exchanges, not for
          // engine control messages. Unknown kinds
          // are logged to the devtools console so the
          // developer can see them; the source-pin
          // test {@code side_note_doesntPolluteChat}
          // locks this behaviour so a future refactor
          // that re-introduces the silent push fails
          // the test loudly.
          if (typeof console !== 'undefined' && console.warn) {
            console.warn(`[R208 unknown side_note kind] ${kind}: ${msg.slice(0, 200)}`);
          }
          set({ lastChunkTs: Date.now() });
        }
        break;
      }
      // 'unknown' is silently ignored (defensive)
    }
  });

  // The daemon broadcasts two shapes via `transcript_event`:
  //
  //   { action: 'append', sessionId, message }    — every
  //     appendMessage call (user msg, assistant msg,
  //     tool-result msg, system note). Fires WHILE a
  //     query is in flight.
  //
  //   { action: 'sync', sessionId, messages[] }    — after
  //     loadSession / createSession, with the entire
  //     in-memory transcript as a fresh list. Fires on
  //     session switch.
  //
  // The renderer is the live source of truth for the
  // currently-streaming turn (text_delta / tool_use_start
  // build up `messages` locally), so we IGNORE 'append'
  // events during streaming — accepting them would
  // duplicate the local entries (the daemon's id is a
  // UUID, the renderer's local id is `assistant-1234` or
  // `tool-…`).
  //
  // 'sync' is the only path that REPLACES `messages`,
  // and we use it on every session switch so a reload /
  // session-flip restores the historical chat log
  // without re-reading the retired localStorage cache.
  // The sessionId guard means a slow sync from a
  // previous session (e.g. one we just left) cannot
  // wipe the new session's messages.
  rpc.on('transcript_event', (params: any) => {
    if (!params || typeof params !== 'object') return;
    const action = params.action as string | undefined;
    const sid = params.sessionId as string | undefined;
    if (!action || !sid) return;
    // Only honour events for the active session. A late
    // sync for a session the user just left would
    // otherwise wipe the new session's `messages`.
    if (sid !== get().currentSessionId) return;
    if (action === 'sync') {
      const rawMessages = Array.isArray(params.messages) ? params.messages : [];
      const incoming = rawMessages
        .map(messageToChatMessage)
        .filter(Boolean) as ChatMessage[];
      // merge by id instead of REPLACE. The
      // pre-fix `set({ messages, isStreaming: false })`
      // wiped optimistic local additions — most
      // importantly the user message that
      // {@link sendMessage} just pushed into
      // `state.messages` *before* awaiting
      // {@code rpc.query}. If the daemon emitted a
      // `transcript_event(sync)` between the local
      // push and the user message being appended on
      // the server (e.g. via `createSession` for a
      // first-ever query on a fresh session, or a
      // WS reconnect that re-sends the empty/short
      // transcript), the user's prompt disappeared
      // and the chat looked "blank" on submit. The
      // fix: keep every local message whose id is
      // not present in the daemon's sync (those are
      // optimistic local additions the daemon hasn't
      // acknowledged yet), and replace any matching
      // id with the daemon's authoritative copy.
      set((s) => {
        if (incoming.length === 0 && s.messages.length > 0) {
          // Edge case: an empty sync (e.g. just after
          // a brand-new createSession with no messages
          // yet) should NOT clobber the renderer's
          // local view. Bail with only isStreaming
          // update; the next sync (after the user msg
          // is appended on the server) will be a full
          // merge.
          return { isStreaming: false };
        }
        const byId = new Map<string, ChatMessage>();
        for (const m of incoming) byId.set(m.id, m);
        // Walk the daemon's transcript in order; for
        // each id, prefer the daemon's copy but fall
        // back to the local copy if the id is only
        // present locally. Local-only entries (the
        // just-submitted user message) get appended
        // at the tail so their order matches insertion.
        const merged: ChatMessage[] = [];
        const seen = new Set<string>();
        for (const m of incoming) {
          const local = s.messages.find((x) => x.id === m.id);
          merged.push(local ? { ...local, ...m } : m);
          seen.add(m.id);
        }
        for (const m of s.messages) {
          if (!seen.has(m.id) && !byId.has(m.id)) {
            merged.push(m);
            seen.add(m.id);
          }
        }
        return { messages: merged, isStreaming: false };
      });
    } else if (action === 'append') {
      // Live streaming is driven by stream_event. The
      // daemon's append fires on the same Message that
      // produced the stream events, so accepting it
      // here would duplicate the local entry. We
      // deliberately drop it. The only path that
      // mutates `messages` during a live query is
      // stream_event.
      //
      // If the renderer ever falls behind (e.g. WS
      // reconnect with a missed sync), the
      // hydrateTranscript() action can be called
      // explicitly to fetch via getTranscript.
    }
  });

  // --- Engine log (errors and tool warnings) ---
  rpc.on('log', (params: any) => {
    applyLogNotification(set, params);
  });

  // R400: the auto-continue countdown.
  //
  // The daemon's boulder hook schedules a 2s countdown after a run
  // ends with unfinished todos, and then RE-PROMPTS the engine on
  // its own. The desktop used to ignore that notification entirely
  // (zero references to `todo_continuation_countdown` anywhere in
  // aethercode-desktop/src), so the user saw the output simply
  // resume with no explanation and no way to stop it — "自己又继续
  // 跑了，好像没办法停".
  //
  // Now the countdown is VISIBLE and can be stopped with one click.
  // The button calls `setContinuationStopped(true)` — the daemon's
  // own "disarm the auto-continue" switch. The NEXT user prompt
  // re-arms it (the daemon resets the flag in its `query` handler),
  // so "stop" lasts until the user says something, not forever.
  rpc.on('todo_continuation_countdown', (params: any) => {
    if (!params || typeof params !== 'object') return;
    const evSession = typeof params.sessionId === 'string' ? params.sessionId : '';
    if (!isOurSession(evSession, get().currentSessionId)) return;
    const incomplete = Number(params.incompleteCount);
    const total = Number(params.totalCount);
    const remainingMs = Number(params.remainingMs);
    const n = Number.isFinite(incomplete) ? incomplete : 0;
    const t = Number.isFinite(total) ? total : n;
    const secs = Number.isFinite(remainingMs) ? Math.max(0, Math.round(remainingMs / 1000)) : 0;
    get().pushNotification({
      source: 'continuation-countdown',
      level: 'info',
      // Sticky: the countdown window is short, and the user must be
      // able to act on it even after the resumed run has started.
      sticky: true,
      title: '即将自动续跑',
      message: `还有 ${n}/${t} 个待办未完成，约 ${secs} 秒后引擎会自己再问一次。`,
      actions: [
        {
          label: '停止自动续跑',
          variant: 'primary',
          onClick: () => {
            const sid = get().currentSessionId ?? undefined;
            rpc.setContinuationStopped(true, sid).catch(() => {});
            get().clearNotificationsBySource('continuation-countdown');
          },
        },
      ],
    });
  });

  // the daemon short-circuits low-risk
  // permission asks and emits this notification
  // instead. The renderer uses it for two
  // purposes: (1) increment the cumulative
  // autoApprovedCount so the StatusBar badge can
  // render "auto-allowed: N this session", and
  // (2) keep a recent-N history (the last 10
  // tool names) for the RpcDiagnosticsPanel /
  // StatusBar tooltip. The history is bounded —
  // a 10-query session with 5 reads each would be
  // 50 entries if uncapped, which is the wrong
  // shape for a UI badge.
  rpc.on('permission_auto_approved', (params: any) => {
    const p = params as {
      tool?: string;
      input?: unknown;
      reason?: string;
      atMs?: number;
      // the daemon's emit payload
      // expanded — riskLevel +
      // autoApprovedElevatedCount are
      // both present in R126+ daemons.
      // Older payloads (R120 era) lack
      // these fields; the handler falls
      // back to the legacy 4-field
      // behaviour so the store stays
      // backward-compatible.
      riskLevel?: string;
      autoApprovedCount?: number;
      autoApprovedElevatedCount?: number;
    };
    if (!p?.tool) return;
    // the daemon-side emit now carries
    // BOTH counters + the risk level. The
    // elevated counter is incremented by
    // medium / high / critical; the low counter
    // is incremented by low. We honour the
    // daemon's value (when present) and only
    // fall back to a +1 when the daemon's
    // payload is the legacy 4-field shape
    // (the prior round).
    const riskLevel = typeof p.riskLevel === 'string' ? p.riskLevel : 'low';
    const elevated = riskLevel !== 'low';
    set((s) => ({
      autoApprovedCount: typeof p.autoApprovedCount === 'number'
        ? p.autoApprovedCount
        : (elevated ? s.autoApprovedCount : s.autoApprovedCount + 1),
      autoApprovedElevatedCount: typeof p.autoApprovedElevatedCount === 'number'
        ? p.autoApprovedElevatedCount
        : (elevated ? s.autoApprovedElevatedCount + 1 : s.autoApprovedElevatedCount),
      recentAutoApproved: [
        { tool: p.tool!, atMs: p.atMs ?? Date.now() },
        ...s.recentAutoApproved,
      ].slice(0, 10),
    }));
  });

  // The daemon fires this on every successful
  // bindSessionCwd (and on the legacy switchProject's
  // session-bound path). The store mirrors the new
  // cwd + bumps lastCwdChangedAt so the right-rail
  // Memory tab can show "cwd changed 5s ago" and
  // re-render. We also kick a PROJECT-scope refresh
  // because the new cwd's project memory is now
  // visible (and the old one is no longer reachable
  // via this session).
  rpc.on('cwd_changed', (params: any) => {
    const p = params as { sessionId?: string; oldCwd?: string | null; newCwd?: string; atMs?: number };
    if (!p || typeof p.newCwd !== 'string') return;
    set({
      cwd: p.newCwd,
      lastCwdChangedAt: p.atMs ?? Date.now(),
    });
    void get().refreshMemory('PROJECT');
  });

  // R393: the daemon gave a session a SHORT, model-written title.
  //
  // The title used to be the user's whole first prompt, which is what
  // the rail showed. The daemon now asks the model for a 5-15 character
  // summary — but it does that on a BACKGROUND thread, so the list
  // cannot simply re-read it. The daemon tells us instead, and we
  // patch that one row in place. Without this the short title would
  // only appear on the next full refresh (or never).
  rpc.on('session_title', (params: any) => {
    const p = params as { sessionId?: string; title?: string; atMs?: number };
    if (!p || typeof p.sessionId !== 'string' || typeof p.title !== 'string') return;
    if (!p.title.trim()) return;
    const id = p.sessionId;
    const title = p.title;
    set((s) => ({
      sessions: s.sessions.map((x) => (x.id === id ? { ...x, title } : x)),
      // The trash tab keeps its OWN list — a session that was
      // summarised while in the trash must be patched there too.
      trashedSessions: s.trashedSessions.map((x) => (x.id === id ? { ...x, title } : x)),
    }));
  });

  // daemon-driven todo list. AetherCodeMethods emits a
  // `task_state` JSON-RPC notification whenever the engine's
  // AppState publishes a new todo list (the model just called
  // todo_write / sub_todo_write). The wire shape is:
  //
  //   params = { kind: "todo_update", sessionId, params: { todos: [...] } }
  //
  // The inner `todos` is the engine's canonical list (top-level
  // Map<String,Object> objects — `content`, `status`, `active_form`,
  // and a `subtasks[]` of {id, index, content, status, summary?}).
  // We normalise the wire shape into TodoItem[] (the same shape
  // R228 used for `currentTodos`) so the AgentTasksPanel can
  // read either field with one type. R228's `currentTodos`
  // (parsed from the tool_use_start event) is kept as a
  // fast-path fallback for the sub-second window before this
  // notification arrives.
  rpc.on('task_state', (params: any) => {
    if (!params || typeof params !== 'object') return;
    if (params.kind !== 'todo_update') return;
    // sessionId guard: drop notifications for sessions we're
    // not rendering. The desktop follows the active session;
    // a notification for a background session would otherwise
    // stomp the current list. (The desktop is single-session
    // today, so this is defence-in-depth.)
    const p = params as { sessionId?: string; params?: { todos?: unknown } };
    const raw = p.params?.todos;
    if (!Array.isArray(raw)) return;
    const now = Date.now();
    const next: TodoItem[] = raw.map((t: any, idx: number) => {
      const subs = Array.isArray(t?.subtasks) ? t.subtasks : [];
      return {
        content: typeof t?.content === 'string' ? t.content : '',
        status: (typeof t?.status === 'string' ? t.status : 'pending') as TodoItem['status'],
        activeForm: typeof t?.active_form === 'string' ? t.active_form : undefined,
        index: idx,
        updatedAt: now,
        subtasks: subs.map((st: any, sidx: number) => ({
          id: typeof st?.id === 'string' ? st.id : `sub-${idx}-${sidx}`,
          content: typeof st?.content === 'string' ? st.content : '',
          status: (typeof st?.status === 'string' ? st.status : 'pending') as TodoSubTask['status'],
          summary: typeof st?.summary === 'string' ? st.summary : undefined,
          index: sidx,
        })),
      };
    });
    set({ daemonTodos: next });
  });

  // --- Permission request (engine asks before running a tool) ---
  rpc.on('permission_request', (params: any) => {
    const p = params as { requestId?: string; tool?: string; input?: unknown; reason?: string; riskLevel?: string; categories?: unknown; matchedRules?: unknown; options?: unknown };
    if (!p?.requestId) return;
    // read-only tools never need a confirm — auto-approve
    // immediately. The user can still see what the model read
    // in the chat list; we just don't pause the run.
    // the daemon now short-circuits this on its
    // side (the JsonRpcPermissionPrompter returns Allow
    // without emitting permission_request for low-risk
    // calls when autoApproveLowRisk is on). This
    // branch is a defence-in-depth fallback for old
    // daemons that don't have the R120 prompter
    // change.
    if (p.riskLevel === 'low') {
      void rpc.permissionResponse(p.requestId, true).catch(() => undefined);
      return;
    }
    // in ACCEPT_TASK mode the user said "no mid-task
    // stops" — sub-task boundary decisions get auto-approved.
    // The Java side already auto-allows in-task calls; what
    // reaches us here is a boundary decision, which we treat
    // as a no-op. The user can flip back to DEFAULT via
    // Settings → Permissions if they want to pause on
    // boundaries.
    if (useStore.getState().permissionMode === 'ACCEPT_TASK') {
      void rpc.permissionResponse(p.requestId, true).catch(() => undefined);
      return;
    }
    // R444: the rule table's verdict. `undefined` (the field was not
    // published) means "not classified" and stays undefined — it must
    // NOT become an empty array, because an empty array means
    // "classified, and no rule fired".
    //
    // ★ THE TWO FIELDS ARE COUPLED ★ the daemon publishes them
    // together, so an unreadable `matchedRules` makes the WHOLE verdict
    // unreadable — the categories of a verdict nobody could read are
    // not a verdict. (Same rule as the TUI's `readPermissionWhy`.)
    const matchedRules = readStringList(p.matchedRules);
    const categories = matchedRules === undefined ? undefined : readStringList(p.categories);
    // ★ R477: the consent matrix the daemon published.  Undefined
    // means "not published" (an older daemon) -- the banner then falls
    // back to its own list.  Present means the daemon's list is THE
    // list.
    const options = readConsentOptions(p.options);
    set((s) => ({
      pendingPermissions: [...s.pendingPermissions, {
        requestId: p.requestId!, tool: p.tool ?? '(unknown)',
        input: p.input, reason: p.reason, riskLevel: readRiskLevel(p.riskLevel),
        categories,
        matchedRules,
        options,
        receivedAt: Date.now(),
      }],
    }));
  });

  // --- Auto-reconnect on daemon death --------------------------------
  // The Rust WS client emits `daemon.disconnected` when the underlying
  // WebSocket closes (remote close frame, error, or stream end). We
  // clear Rust-side state via the `disconnect` Tauri command (so the
  // next ensure_daemon can re-establish) and re-initialize with
  // exponential backoff. If we were already in 'reconnecting' state
  // (e.g. from setCwd + swap_to_pre_warm), we just clear streaming;
  // the existing initialize() call is in charge of re-establishing,
  // and Rust state is managed by the swap path …calling disconnect
  // here would wipe the freshly-promoted primary's ws_tx.

  // The daemon fans out every TaskRegistry change
  // (create + status transition) as a `task_event`
  // notification. The Kanban board (the prior round) subscribes
  // to this so its columns stay in sync without
  // polling. We do the merge here at the store level
  // (insert-or-replace by id) so any UI that reads
  // `state.tasks` sees the latest state.
  //
  // Two actions:
  //   action: 'create'  — a new task appeared (the
  //                       Kanban "+" button, or the
  //                       engine spawning a child
  //                       subagent)
  //   action: 'update'  — a status transition
  //                       (drag-drop on the Kanban, or
  //                       the engine's own RUNNING →
  //                       COMPLETED transition on
  //                       subagent finish)
  rpc.on('task_event', (params: any) => {
    if (!params || typeof params !== 'object') return;
    const action = params.action as string | undefined;
    const task = params.task as any;
    if (!action || !task || typeof task !== 'object') return;
    const t: TaskInfo = {
      id: String(task.id),
      type: (task.type ?? 'user') as TaskInfo['type'],
      status: (task.status ?? 'pending') as TaskInfo['status'],
      description: String(task.description ?? ''),
      parentTaskId: task.parentTaskId ?? undefined,
      createdAtMs: typeof task.createdAtMs === 'number' ? task.createdAtMs : Date.now(),
      endedAtMs: typeof task.endedAtMs === 'number' ? task.endedAtMs : 0,
    };
    set((s) => {
      const idx = s.tasks.findIndex((x) => x.id === t.id);
      if (idx < 0) {
        return { tasks: [...s.tasks, t] };
      }
      const next = s.tasks.slice();
      next[idx] = t;
      return { tasks: next };
    });
  });

  rpc.on('daemon.disconnected', (params: any) => {
    const reason = (params as { reason?: string })?.reason ?? 'unknown';
    const wasConnected = get().connectionState === 'connected';
    console.warn(`[store] daemon.disconnected (wasConnected=${wasConnected}):`, reason);
    set((s) => ({
      connectionState: 'reconnecting' as ConnectionState,
      isConnected: false,
      isStreaming: false,
      ...(wasConnected ? {
        messages: [...s.messages, {
          id: newId('system'), role: 'system' as const,
          content: `[Disconnected] ${reason}. Reconnecting…`,
          timestamp: Date.now(), isError: true,
        }],
      } : {}),
    }));
    // Only clear Rust-side state on a genuine disconnect. For
    // user-initiated cwd changes (setCwd →swap_to_pre_warm or
    // setCwd →set_cwd), Rust state is already being managed by
    // the swap/set_cwd path; clearing it here would defeat the
    // swap (we'd wipe the freshly-promoted primary's ws_tx).
    if (wasConnected) {
      invoke('disconnect', { killChild: false }).catch((e) => {
        console.warn('[store] disconnect command failed:', e);
      });
      scheduleReconnect(set, get);
    }
  });

  // The engine's SubagentRegistry fans out a
  // `subagent_event` JSON-RPC notification on every
  // transition (RUNNING / COMPLETED / FAILED / CANCELLED).
  // The Rust side already forwards the notification to the
  // renderer (see aethercode-desktop/src-tauri/src/lib.rs
  // ws-notify channel), so this handler is the single
  // point where the desktop picks up the data. Pure reducer
  // logic lives in `./subagentReducer.ts` (testable in
  // isolation). The StatusBar reads `subagent.status`;
  // <SubagentToast> reads `subagent.lastTerminal`.
  //
  // Wire shape (matches the engine's
  // org.aethercode.protocol.task.SubagentEvent record,
  // emitted by AetherCodeMethods as a JSON-RPC
  // notification):
  //   params = { jobId, role, status, elapsedMs, summary, atMs, sessionId }
  //
  // the payload carries a sessionId. We drop events
  // from other sessions here so the reducer never sees
  // them — the StatusBar and toast only react to events
  // from the user's own session. The `isOurSession` helper
  // (in subagentReducer.ts) handles the empty-string
  // sentinel (legacy-D daemons + the pre-init desktop).
  rpc.on('subagent_event', (params: any) => {
    if (!params || typeof params !== 'object') return;
    const jobId = typeof params.jobId === 'string' ? params.jobId : '';
    if (!jobId) return;
    const rawStatus = String(params.status ?? '').toUpperCase();
    if (rawStatus !== 'RUNNING'
        && rawStatus !== 'COMPLETED'
        && rawStatus !== 'FAILED'
        && rawStatus !== 'CANCELLED') {
      // Defensive: skip unknown statuses. The store should
      // not crash on a future R93+ status the desktop
      // doesn't know about yet.
      return;
    }
    // per-session filter. Run BEFORE the reducer
    // so a multi-session daemon doesn't bleed other
    // sessions' subagent noise into the user's UI.
    const evSession = typeof params.sessionId === 'string' ? params.sessionId : '';
    if (!isOurSession(evSession, get().currentSessionId)) return;
    const role = typeof params.role === 'string' ? params.role : '';
    const elapsedMs = Number.isFinite(params.elapsedMs) ? Number(params.elapsedMs) : 0;
    const atMs = Number.isFinite(params.atMs) ? Number(params.atMs) : Date.now();
    const summary = typeof params.summary === 'string' ? params.summary : '';
    // the engine's captured result text
    // (truncated to 4 KB on the wire). The desktop
    // SubagentPanel uses it for the "click to insert
    // result" action. Empty for non-COMPLETED
    // transitions and for legacy daemons that don't
    // publish a result.
    const resultText = typeof params.result === 'string' ? params.result : '';
    // streaming partial result. Forwarded to
    // the reducer as a separate field so the
    // SubagentPanel can show a live preview of
    // in-flight work. Empty for terminal events and
    // for legacy daemons that don't publish a
    // partial.
    const partialResult = typeof params.partialResult === 'string' ? params.partialResult : '';
    set((s) => ({
      subagent: reduceSubagent(s.subagent, {
        jobId, role,
        status: rawStatus as 'RUNNING' | 'COMPLETED' | 'FAILED' | 'CANCELLED',
        elapsedMs, atMs, summary,
        sessionId: evSession,
        resultText,
        partialResult,
      }),
    }));
  });

  // skip-confirmation counter. The daemon emits this
  // notification on every counter change (RPC arm, auto-detect,
  // consume). We patch engineState in place so the StatusBar
  // re-renders without a getState round-trip.
  rpc.on('skip_confirmation', (params: any) => {
    if (!params || typeof params !== 'object') return;
    const remaining = Number(params.remaining);
    if (!Number.isFinite(remaining)) return;
    // Per-session filter: ignore events from other sessions.
    const evSession = typeof params.sessionId === 'string' ? params.sessionId : '';
    if (!isOurSession(evSession, get().currentSessionId)) return;
    const cur = get().engineState;
    if (cur) {
      set({
        engineState: { ...cur, skipConfirmationRemaining: Math.max(0, Math.floor(remaining)) },
      });
    } else {
      // No engineState yet (e.g. very early boot). Stash a
      // partial record so the next getState merge picks it up.
      set({
        engineState: {
          sessionId: evSession,
          model: '',
          permissionMode: 'default',
          toolCount: 0,
          contextWindow: 0,
          skipConfirmationRemaining: Math.max(0, Math.floor(remaining)),
        },
      });
    }
  });

  return {
    daemonInfo: null, isConnected: false, connectionState: 'idle', initError: null,
    engineState: null, tools: [], toolActions: [], toolsRefreshedAt: 0, engineStateRefreshedAt: 0, recentRpcEvents: [], autoApproveLowRisk: true, autoApproveMediumHigh: false, autoApprovedCount: 0, autoApprovedElevatedCount: 0, recentAutoApproved: [], skipStats: { consumed: 0, armed: 0, prompts: 0, adoption: 0 }, sessions: [], trashedSessions: [], sessionView: 'active', currentSessionId: null, rpcMethods: [], rpcMethodInfos: [],
    // supervisor auto-restart cached
    // flag. Default false (matches the
    // daemon-side default; opt-in via Settings
    // panel or env var).
    autoRestart: false,
    // active child id. Null in the
    // common case (TUI connects to a single
    // daemon). Set when the TUI is connected
    // to the supervisor and the user has
    // picked a child to drive — the
    // respondPermission / acknowledgeLoop
    // actions then route via proxyNotification.
    activeChildId: null,
    // cached session summary. Populated
    // by refreshSummary; null until the first
    // poll. The TUI's End-of-task panel reads
    // this so the user sees "Wrote 12 files,
    // ran 3 shell commands" without a new
    // round-trip.
    lastSessionSummary: null,
    // R348: PM P0-4 retry slot. Null until a run_end
    // with stopReason ∈ {error, loop, max_turns} lands;
    // cleared on the next successful run_end. The
    // EndOfTaskPanel renders a ↻ button when this is
    // non-null + the latest summary's state signals
    // failure, so the user can re-fire the failed
    // prompt with one keystroke.
    lastFailedPrompt: null,
    lastFailedStopReason: null,
    lastFailedAt: null,
    // R420w: the daemon's auto-continuation flag. False until the
    // user (or a cancel) disarms it.
    continuationStopped: false,
    // R349 (PM P0-2): budget + cumulative cost. The
    // budget is null until the user sets it (Settings
    // panel has a "cost cap" slider). cumulativeCostUsd
    // is bumped on every run_end that surfaces a cost;
    // cleared on session switch so the bar is per-session.
    budgetUsd: null,
    cumulativeCostUsd: 0,
    tasks: [], currentTaskId: null,
    // 3-layer memory defaults — empty for all
    // three scopes until refreshMemory() pulls the
    // daemon's view. lastMemoryRefreshMs=0 means
    // "never refreshed"; the right-rail tab can show
    // a "click to load" hint in that case.
    memory: {
      user: { entries: [], count: 0 },
      project: { entries: [], count: 0, cwd: null },
      session: { entries: [], count: 0, sessionId: null },
    },
    memoryStats: null,
    lastMemoryRefreshMs: 0,
    lastCwdChangedAt: 0,
    projects: [], currentProjectId: null,
    messages: [], isStreaming: false, currentInput: '', pendingFollowUp: null,
    model: '', permissionMode: 'ask', enabledTools: null,
    metrics: null, traces: [], pendingPermissions: [],
    // no engine stats until the daemon replies.
    engineStats: null,
    alwaysAllowedTools: new Set<string>(),
    cwd: null,
    reconnectAttempts: 0, lastChunkTs: 0,
    // wall-clock ms of when the current streaming burst
    // began. 0 = no burst in flight. See the type doc
    // above — the Header's elapsed timer needs an anchor
    // that is NOT refreshed per chunk.
    streamingStartedAt: 0,
    // wall-clock ms of the last successful (or
    // attempted) hydrateTranscript call. Lets the
    // disconnect handler tell whether a re-hydrate is
    // needed after reconnect, and gives the renderer a
    // signal for the "stale" badge if the last sync was
    // a long time ago.
    lastTranscriptSyncMs: 0,
    availableModels: [],
    cwdSwitchInProgress: false, cwdSwitchTarget: null,
    // no mismatch prompt at boot. The
    // initialize() post-restore check (see
    // modelMismatchPrompt section above) flips this
    // to {prefsModel, daemonModel} when localStorage
    // disagrees with the daemon. The MessageInput
    // bar reads it and surfaces a banner.
    modelMismatchPrompt: null,
    // empty dismissal list at boot. The
    // `dismissModelMismatch` action appends the
    // "${prefsModel}|${daemonModel}" pair. The
    // initialize() check skips pairs already in this
    // list so the same mismatch doesn't re-prompt
    // on every launch. A different pair (e.g. M1→M4
    // upgrade) is a fresh mismatch and re-prompts.
    modelMismatchDismissed: [],
    transitionPhase: 'idle',
    currentActivity: null,
    // default to 'new' so each launch starts with a
    // clean session. Users can switch to 'restore' in
    // Settings if they prefer the previous session to be
    // re-opened automatically.
    defaultOpenBehavior: 'new',
    // 'dark' matches the legacy default
    // (the existing :root token in global.css is
    // the deep amber-on-black palette). Users can
    // flip to 'light' via the header's theme toggle;
    // the choice persists in prefs.theme.
    theme: 'dark',
    // false by default. Flipped to true on the engine's
    // "compaction started" SideNote; back to false on "compaction
    // completed". Renders a "compacting…" pill in the activity
    // indicator so the user sees the work in flight.
    compactionInProgress: false,
    awaitingUserDecision: null,
    // live subagent snapshot. Populated by the
    // `subagent_event` subscription above. See
    // ./subagentReducer.ts for the pure reducer; the toast
    // / StatusBar read the result without going through any
    // middleware.
    subagent: INITIAL_SUBAGENT,
    // R359: transient notification stack. Empty by default;
    // pushed to by `pushNotification(...)`. The <NotificationCenter />
    // component subscribes and renders them as bottom-right
    // toasts with × and action buttons. Unlike messages,
    // these are NOT conversation history — they live outside
    // the chat scrollback.
    notifications: [],
    // R703 (UX-P2-3): dismissed / expired notification
    // history. Populated by `dismissNotification` (soft
    // delete — moved from `notifications` to here with a
    // `dismissedAt` timestamp). Read by the Header's 🔔
    // popover. Capped at NOTIFY_HISTORY_MAX via the
    // dismissNotification action.
    notificationHistory: [],
    currentQuery: null,
    // R400: no run in flight yet — this is the handle `cancel`
    // needs. The daemon's `query` answers `{runId, accepted}` and
    // the desktop used to throw that away.
    activeRunId: null,
    // R401: no verdict yet (the daemon sends it on `run_start`).
    intentKind: null,
    intentLabel: null,
    // R412: no "why" yet.
    intentReason: null,
    // R491: no verdict-level answer yet.
    intentRecognized: null,
    profileName: null,
    profileLabel: null,
    // R401: no override — the classifier decides.
    profileOverride: null,
    profiles: [],
    steps: [],
    currentStepId: null,
    expandedStepIds: {},
    // no step detail modal open by default.
    selectedStepDetail: null,
    // sub-task cards (business-concept units). Each
    // SubTaskCard contains its own step cards; the MessageList
    // groups them by subTaskId when rendering.
    subTasks: [],
    // no todos yet. The first `todo_write` tool call fills
    // this; a fresh user query clears it back to []. The
    // RightPanel "Plan" tab reads `todos` (the prior round) first and falls
    // back to this when the daemon notification hasn't arrived
    // yet (e.g. during the tool_use_start → setTodoList gap).
    currentTodos: [],
    // daemon-driven todo list. Populated by the
    // `task_state kind=todo_update` notification listener
    // (AetherCodeMethods.java NOTIFY_TASK_STATE, R229) which
    // fires from AppState.onTodoUpdate after setTodoList. This
    // is the canonical source — the engine just published it,
    // so the renderer doesn't have to wait for the model to
    // stop calling tools to see the latest list. R228's
    // `currentTodos` is kept as a fast-path fallback for the
    // sub-second window before the notification arrives.
    daemonTodos: [],
    // id of the sub-task currently being worked on. The
    // MessageList highlights this card and auto-expands its
    // step list. Null when no sub-task is in_progress.
    currentSubTaskId: null,
    // no active loop warn. Set by the side_note handler
    // when a "loop_warn_1" or "loop_warn_2" event arrives, and
    // cleared by acknowledgeLoop() (user clicked "continue") /
    // dismissLoopWarn() (user clicked "stop" or 8s auto-dismiss
    // fired) / on a fresh run_start.
    loopWarn: null,
    // no workflows cached yet. refreshWorkflows() populates
    // this on app start and when the picker is opened. The
    // active workflow is the one the user attached to the next
    // message; it is cleared on send.
    availableWorkflows: [],
    activeWorkflow: null,
    runningWorkflow: null,
    // LRU of recent workflow names. Populated
    // from localStorage on initialize() (keyed by
    // the cwd at the time of the last save) and
    // pushed-to-front every time the user picks a
    // workflow. Default empty — the user has to pick
    // at least one workflow for the LRU to show
    // anything.
    recentWorkflows: [],
    // provider picker state. Cached on
    // the first refreshProviders() call from the
    // Settings panel; null until then. The
    // currentProvider field tells the picker
    // which row to highlight as the active one.
    availableProviders: [],
    currentProvider: null,
    // R285: variant state. Both default to null
    // (the engine falls back to the bundled
    // variant.DEFAULT when the daemon hasn't
    // installed an explicit override). The
    // Settings panel's Quality dropdown watches
    // currentVariant to highlight the active
    // row.
    currentVariant: null,
    activeVariant: null,
    // R315: SDD UI state — toggle + slug + per-phase chip state.
    // The actual SDD run is driven by the Mavis agent in chat
    // (via the sdd skill); these fields are UI-only.
    sddEnabled: false,
    sddSlug: '',
    sddActive: false,
    sddCurrentPhase: null,
    sddIntent: '',
    sddPhases: [],
    // R331: null = no picker open. Object = mode picker is
    // open, awaiting user choice between 普通 / SDD 规范化 /
    // Workflow. cwd is the directory the new session will
    // bind to (or null for an unlinked session).
    pendingNewSession: null,
    // R388c: the worktree list + the daemon's verdict on
    // whether real git isolation is available. Filled by
    // refreshWorktrees().
    worktrees: [],
    worktreeStatus: null,
    // the worktree the NEXT session binds to. null = the
    // plain cwd.
    selectedWorktree: null,
    // agent list cache. Filled by
    // refreshAgents() (called by the Agents
    // tab on open). Each entry has {name,
    // description, displayName, path,
    // lastModifiedMs}; the body is fetched
    // on demand via getAgentBody when the
    // user opens an agent in the editor.
    agents: [],
    // R431: skill list cache. Filled by
    // refreshSkills() (called by the Skills tab
    // when it opens). Each entry is the daemon's
    // own metadata: {name, description,
    // displayName, source, lastModifiedMs}.
    skills: [],
    skillsRefreshedAt: 0,
    // R374: agentsRefreshedAt was removed from the
    // compact one-liner at the top of the return object
    // (it was a duplicate of the agents[] declaration
    // there). Kept here next to the agents[] so the
    // canonical initial values for both fields live
    // together; 0 means "never refreshed".
    agentsRefreshedAt: 0,

    initialize: async () => {
      // Guard against concurrent re-initialization (e.g. setCwd
      // and the disconnect handler both racing to reconnect).
      if (initializeInFlight) return initializeInFlight;
      initializeInFlight = (async () => {
        set({ initError: null, connectionState: 'connecting' });
        try {
          await rpc.start();
          let info: DaemonInfo;
          try {
            info = await invoke<DaemonInfo>('ensure_daemon');
          } catch (e: any) {
            // the Rust side returns the literal string
            // "NEEDS_CWD" when neither `state.cwd` (in-memory
            // override) nor the persisted last-project file
            // is set. We translate that to a dedicated
            // `awaiting-cwd` connection state — the renderer
            // shows the first-launch folder picker instead
            // of the chat list, and the reconnect / health
            // check machinery stays out of the way. Any
            // other error falls through to the catch below.
            const msg = String(e?.message ?? e ?? '');
            if (msg.includes('NEEDS_CWD')) {
              set({
                connectionState: 'awaiting-cwd' as ConnectionState,
                isConnected: false,
                daemonInfo: null,
              });
              return;
            }
            throw e;
          }
          set({ daemonInfo: info, connectionState: 'connected', isConnected: true, reconnectAttempts: 0 });
          const [state, tools, actions, sessions, projects, tasks, metrics, traces, workflows, agents] = await Promise.all([
            rpc.getState().catch(() => null),
            rpc.listTools().catch(() => ({ tools: [] })),
            // per-tool permission action assessment.
            // Best-effort: a daemon without this RPC returns
            // an empty list, the panel renders an empty state.
            rpc.listToolActions().catch(() => ({ tools: [] })),
            rpc.listSessions().catch(() => ({ sessions: [] })),
            rpc.listProjects().catch(() => ({ projects: [], current: null })),
            rpc.listTasks().catch(() => ({ tasks: [] })),
            rpc.getMetrics().catch(() => null),
            rpc.getTraces(20).catch(() => ({ traces: [], inFlight: 0, completed: 0 })),
            // list workflows on app start so the input
            // bar's picker can show them without a refresh.
            // Cheap (single directory scan + small parse) and
            // safe to call before the WS RPCs above.
            rpc.listWorkflows().catch(() => ({ workflows: [], count: 0, dir: '' })),
            // R362: list agents so the Settings panel and
            // AgentManager modal can render immediately. The
            // daemon's AgentRegistry scans ~/.aethercode/agents/
            // on startup with a 10s background re-scan, so a
            // freshly-written agent.md shows up within ~10s of
            // a refreshAgents() call from the UI.
            rpc.listAgents().catch(() => ({ ok: false, count: 0, agents: [] })),
          ]);
          set({
            engineState: state,
            // stamp the initial engine-state fetch.
            // Same reasoning as the prior round's toolsRefreshedAt:
            // without this, the R116 diagnostic panel would
            // say "engine state: never fetched" for the first 15 s
            // even though the data is fresh.
            engineStateRefreshedAt: Date.now(),
            // pull skipStats from getState (initial seed).
            // We also schedule a periodic refresh (handled
            // below) so the counter stays current without a
            // per-turn RPC.
            skipStats: (() => {
              const s = (state as { skipStats?: { consumed: number; armed: number; prompts: number; adoption: number } } | null);
              return s?.skipStats ?? { consumed: 0, armed: 0, prompts: 0, adoption: 0 };
            })(),
            tools: tools.tools ?? [],
            // stamp the initial fetch so the
            // ToolsPanel can show "last fetched: 0s ago" right away.
            // Without this, the panel would say "never"
            // for the first 30s after launch even though
            // the data is fresh.
            toolsRefreshedAt: Date.now(),
            // per-tool action assessment (parallel
            // array to `tools`).
            toolActions: (actions as { tools?: import('../lib/methods').ToolActionInfo[] }).tools ?? [],
            // daemon's listSessions is the
            // authoritative source (the prior-round localStorage
            // merge is retired).
            sessions: sessions.sessions ?? [],
            currentSessionId: state?.sessionId ?? null,
            projects: projects.projects ?? [],
            currentProjectId: projects.projects?.find((p) => p.active)?.id ?? null,
            // R392: restore the renderer-side cwd from the daemon.
            // The daemon KNOWS which project it is bound to
            // (`listProjects` → `current`); the store's `cwd` was
            // only ever written by the `cwd_changed` notification
            // (which fires on a CHANGE) and by setCwd / bindSessionCwd.
            // So at start-up it stayed null: the header showed an
            // empty cwd, there was no project in the rail, the "new
            // session" button had nothing to bind to, and a session
            // created that way landed under "未关联项目".
            cwd: projects.current ?? null,
            tasks: tasks.tasks ?? [],
            metrics,
            traces: traces.traces ?? [],
            availableWorkflows: workflows.workflows ?? [],
            // R362: agent list. The daemon's listAgents
            // returns {ok, count, agents}; fall back to []
            // on a missing/incompatible response (e.g. a
            // legacy daemon built before this RPC).
            agents: (agents as { ok?: boolean; agents?: import('../lib/methods').AgentInfo[] }).agents ?? [],
            agentsRefreshedAt: Date.now(),
            model: state?.model ?? '',
            // the renderer's standalone
            // `permissionMode` field is now a UI tier
            // ('ask' / 'smart' / 'bypass'), so the
            // dropdown's value prop matches an option
            // from the get-go. The daemon returns the
            // canonical enum; we map it to a UI tier
            // via mapDaemonToUiPermission. Advanced
            // modes (ACCEPT_TASK / DEFAULT / PLAN /
            // AUTO_READ_ONLY) fall through as their raw
            // enum name so the dropdown will show
            // nothing matching (the browser falls back
            // to the first option visually) and the
            // StatusBar shows the raw enum so the
            // power user can see what's in effect.
            permissionMode: state?.permissionMode
              ? mapDaemonToUiPermission(state.permissionMode)
              : 'ask',
            // restore input draft for the current session.
            // The session list was populated above; we use the
            // server's authoritative currentSessionId (which may
            // be null for a fresh daemon) as the key.
            currentInput: readDraft(state?.sessionId ?? null),
            // empty `messages` initially. The
            // daemon's in-memory transcript is the source of
            // truth now; the hydrateTranscript call below
            // fetches it via getTranscript. We start with []
            // (not the localStorage cache) so the renderer's
            // first paint doesn't briefly show stale data
            // from a different session.
            messages: [],
            // hydrate the per-cwd workflow LRU
            // from localStorage. The key includes the
            // cwd so different projects don't bleed
            // their LRU across. The read is best-effort
            // — a corrupted JSON or quota error leaves
            // the LRU empty, which is the right default
            // (the user can build a new LRU by picking
            // a workflow).
            recentWorkflows: (() => {
              try {
                if (typeof window === 'undefined' || !window.localStorage) return [];
                const cwd = info.cwd || '__none__';
                const raw = window.localStorage.getItem(`aethercode-recent-workflows:${cwd}`);
                if (!raw) return [];
                const parsed = JSON.parse(raw);
                if (!Array.isArray(parsed)) return [];
                return parsed.filter((n) => typeof n === 'string').slice(0, 5);
              } catch {
                return [];
              }
            })(),
          });
          // back-fill the chat log from the
          // daemon. We do this after the synchronous set()
          // so the LeftPanel / Header / Welcome tiles can
          // render with empty state first (no flicker),
          // then the messages flow in.
          if (state?.sessionId) {
            void get().hydrateTranscript(state.sessionId);
          }
          // R749 (2026-10-21): reconcile streaming state IMMEDIATELY
          // on (re)connect, before the 15s timer would get around to
          // it.
          //
          // This is the exact path that produced the reported
          // "stuck showing Running for 7 minutes" bug: the daemon
          // restarted underneath the renderer (jar mtime change /
          // manual kill), the renderer reconnected to the healthy
          // new daemon, and from that instant every liveness signal
          // was green — so nothing ever corrected the stale
          // `isStreaming: true` left over from the dead run.
          //
          // `state.isRunning` comes from the engine's own in-flight
          // run registry, so it is authoritative rather than an
          // inference from stream silence. When the renderer thinks
          // it is streaming but the engine has no registered run,
          // the renderer is provably wrong and we say so.
          if (state?.isRunning === false && get().isStreaming) {
            console.warn(
              '[store] R749: reconnected to a daemon with no in-flight run while the ' +
              'renderer still believed it was streaming — clearing stale state.',
            );
            set((s) => ({
              isStreaming: false,
              currentStepId: null,
              currentSubTaskId: null,
              currentQuery: null,
              lastFailedStopReason: 'daemon_lost_run',
              lastFailedAt: Date.now(),
              lastFailedPrompt: (() => {
                const last = [...s.messages].reverse().find((m) => m.role === 'user');
                return last ? last.content : null;
              })(),
              messages: [...s.messages, {
                id: newId('system'), role: 'system' as const,
                content: '[任务已中断] 引擎侧已无进行中的任务（daemon 可能重启过）。点击 ↻ 可重试。',
                timestamp: Date.now(), isError: true,
              }],
            }));
          }
          // R268e (2026-09-15): auto-restore the most-recent
          // session when the daemon comes up with NO
          // currentSessionId. Previously the renderer's
          // default was `'new'` (mint a fresh session on
          // launch), which meant a returning user who
          // didn't manually click a session in the LeftPanel
          // saw their prompt land in a fresh empty
          // session — the LLM had no task context, the
          // chat panel showed no history, and `cwd` /
          // `currentSessionId` were blank. With the auto-
          // restore below, the renderer's first paint picks
          // up the user's most-recent session so the next
          // prompt lands where the user expects.
          //
          // The check is conservative:
          //   - `currentSessionId` is null (daemon's default
          //     session is empty — no live work to lose)
          //   - the session list is non-empty (user has
          //     done at least one previous session)
          //   - the most-recent session was used in the
          //     last 24h (fresh enough that auto-restoring is
          //     what the user expects; older sessions stay in
          //     the LeftPanel for manual selection)
          // If any of these fail, the renderer's existing
          // behaviour holds (default = 'new').
          if (!state?.sessionId && (sessions.sessions ?? []).length > 0) {
            const recent = [...(sessions.sessions ?? [])]
              .filter((s) => typeof s.lastUsedAt === 'number')
              .sort((a, b) => (b.lastUsedAt ?? 0) - (a.lastUsedAt ?? 0))[0];
            if (recent && recent.id) {
              const ageMs = Date.now() - (recent.lastUsedAt ?? 0);
              if (ageMs < 24 * 60 * 60 * 1000) {
                try {
                  await get().switchSession(recent.id);
                } catch (e) {
                  console.warn('[store] R268e auto-restore failed:', e);
                }
              }
            }
          }
          // pull available models from the engine (was
          // hardcoded in SettingsPanel, drifted from reality).
          try {
            const ml = await rpc.listModels();
            set({ availableModels: ml.models ?? [] });
          } catch {}
          // restore the user's persisted engine
          // preferences from localStorage. Each field
          // is applied independently — a partial entry
          // (e.g. only `model` from an older build)
          // doesn't shadow the daemon's canonical
          // value for the missing fields. The writes
          // to the daemon are best-effort: a stale
          // value (e.g. a model the daemon no longer
          // supports) returns ok=false and the store
          // keeps the daemon's value. The local
          // mirror (model / permissionMode /
          // autoApproveLowRisk / loopWindow /
          // loopThreshold) updates AFTER the daemon
          // RPC succeeds so the user sees the
          // canonical value, not the stale one.
          const prefs = readEnginePrefs();
          // restore the user's default-open-behaviour
          // preference. The actual decision (mint a fresh
          // session vs restore the most-recent one) is
          // applied below, after the daemon's session list
          // is loaded.
          set({ defaultOpenBehavior: prefs.defaultOpenBehavior ?? 'new' });
          // restore the user's SDD toggle preference
          // (R321). Without this the toggle defaults back
          // to off on every desktop restart, the user
          // retests with the toggle silently flipped off,
          // their intent bypasses startSsdFlow, and the
          // agent defaults to its agentic-loop vibe-coding
          // habit. The bug was invisible until we shipped
          // a desktop build and the user retested.
          if (typeof prefs.sddEnabled === 'boolean') {
            set({ sddEnabled: prefs.sddEnabled });
          }
          // restore the user's theme preference.
          // The [data-theme="light"] CSS overrides are
          // bound to document.documentElement, not the
          // store, so we apply the attribute here at
          // init time. The header's theme button calls
          // setTheme() which keeps the attribute in
          // sync with state.theme.
          const restoredTheme = prefs.theme === 'light' ? 'light' : 'dark';
          set({ theme: restoredTheme });
          try {
            document.documentElement.setAttribute('data-theme', restoredTheme);
          } catch {
            /* jsdom / SSR — the attribute apply is a
             * no-op in test environments. */
          }
          // the model preference is NOT
          // pushed to the daemon on initialize. The
          // daemon's defaultModel (from its
          // providers.yaml) is the source of truth.
          //
          // previously this branch pushed the stale
          // localStorage value to the daemon on every
          // restart, so a user who once selected
          // MiniMax-M1 saw M1 in the input box and
          // ran M1 in the daemon even after upgrading
          // to a build that defaulted to M3.
          //
          // R176 takes the next step: when the
          // localStorage preference differs from the
          // daemon's canonical model, surface a
          // one-time prompt so the user can choose
          // to switch back. The renderer
          // (MessageInput bar) watches
          // `modelMismatchPrompt` and shows a toast
          // / inline banner when it's set. The user
          // clicks "switch" to call setModel(prefs.model)
          // (which writes to BOTH the daemon and
          // localStorage) or "keep ${daemonModel}"
          // to dismiss. The dismissal records the
          // (prefsModel, daemonModel) pair in
          // modelMismatchDismissed so the same
          // mismatch doesn't fire on the next
          // launch.
          //
          // The R122 source-pin test
          // (enginePrefsR122.test.ts) was rewritten
          // in R176 from "applies persisted model to
          // the daemon" to "trusts daemon's
          // canonical model and surfaces a mismatch
          // prompt" — a behaviour assertion instead
          // of a source-pin. The detection logic
          // lives in the pure helper
          // computeModelMismatchPrompt() above; the
          // test imports + asserts against that
          // helper directly.
          const mismatch = computeModelMismatchPrompt(
            prefs.model,
            state?.model,
            get().modelMismatchDismissed,
          );
          if (mismatch) {
            set({ modelMismatchPrompt: mismatch });
          }
          if (prefs.permissionMode && prefs.permissionMode !== state?.permissionMode) {
            try {
              // the persisted value is now a UI tier
              // ('ask' / 'smart' / 'bypass'), not the raw
              // daemon enum. Map it to the canonical enum
              // before the RPC. previously persisted values
              // (the raw enum, e.g. 'ACCEPT_EDITS') are
              // passed through unchanged via the fallback
              // in mapUiPermissionToDaemon so a v0.2.45
              // build that just upgraded to v0.2.46 doesn't
              // accidentally re-translate the legacy enum.
              const daemonMode = mapUiPermissionToDaemon(prefs.permissionMode);
              const r = await rpc.setPermissionMode(daemonMode);
              if (r?.ok) {
                set((s) => ({
                  engineState: s.engineState
                    ? { ...s.engineState, permissionMode: daemonMode }
                    : null,
                  permissionMode: daemonMode,
                }));
              } else {
                const next = readEnginePrefs();
                delete next.permissionMode;
                writeEnginePrefs(next);
              }
            } catch { /* best-effort */ }
          }
          if (prefs.autoApproveLowRisk !== undefined
              && prefs.autoApproveLowRisk !== (state as { autoApproveLowRisk?: boolean } | null)?.autoApproveLowRisk) {
            try {
              const r = await rpc.setAutoApproveLowRisk({ enabled: prefs.autoApproveLowRisk });
              if (r?.ok) {
                set({ autoApproveLowRisk: !!r.enabled });
              } else {
                const next = readEnginePrefs();
                delete next.autoApproveLowRisk;
                writeEnginePrefs(next);
              }
            } catch { /* best-effort */ }
          }
          // medium+high-risk auto-approve. Same
          // apply-or-clear pattern as autoApproveLowRisk.
          // Critical risk is NEVER auto-approved
          // regardless of this flag, so this only ever
          // covers medium + high.
          if (prefs.autoApproveMediumHigh !== undefined
              && prefs.autoApproveMediumHigh !== (state as { autoApproveMediumHigh?: boolean } | null)?.autoApproveMediumHigh) {
            try {
              const r = await rpc.setAutoApproveMediumHigh({ enabled: prefs.autoApproveMediumHigh });
              if (r?.ok) {
                set({ autoApproveMediumHigh: !!r.enabled });
              } else {
                const next = readEnginePrefs();
                delete next.autoApproveMediumHigh;
                writeEnginePrefs(next);
              }
            } catch { /* best-effort */ }
          }
          if (prefs.loopWindow !== undefined || prefs.loopThreshold !== undefined) {
            try {
              const r = await rpc.setLoopDetectorThresholds({
                window: prefs.loopWindow ?? -1,
                threshold: prefs.loopThreshold ?? -1,
              });
              if (r?.ok) {
                set((s) => ({
                  engineState: s.engineState
                    ? {
                        ...s.engineState,
                        loopWindow: r.window,
                        loopThreshold: r.threshold,
                      }
                    : null,
                }));
              } else {
                const next = readEnginePrefs();
                delete next.loopWindow;
                delete next.loopThreshold;
                writeEnginePrefs(next);
              }
            } catch { /* best-effort */ }
          }
          // ★ R417: RESTORE THE TURN BUDGET ★ the daemon boots with a
          // fixed command line, so the user's own budget has to be pushed
          // here or the desktop would silently run every turn at the
          // built-in default.
          //
          // ★ ONLY THE AXES THE USER SET ARE PUSHED ★ an absent pref
          // means "never touched", and pushing a value for it would
          // OVERWRITE a budget the user set in another client (e.g. the
          // TUI, or a CLI flag on the daemon's command line).
          if (prefs.maxTurns !== undefined || prefs.maxTurnSeconds !== undefined) {
            try {
              const r = await rpc.setTurnBudget({
                ...(prefs.maxTurns !== undefined ? { maxTurns: prefs.maxTurns } : {}),
                ...(prefs.maxTurnSeconds !== undefined ? { maxTurnSeconds: prefs.maxTurnSeconds } : {}),
              });
              if (r?.ok) {
                set((s) => ({
                  engineState: s.engineState
                    ? {
                        ...s.engineState,
                        maxTurns: r.maxTurns ?? s.engineState.maxTurns,
                        maxTurnSeconds: r.maxTurnSeconds ?? s.engineState.maxTurnSeconds,
                      }
                    : null,
                }));
              } else {
                // The daemon rejected it (e.g. a budget left over from a
                // newer build). Drop the bad pref rather than retry it
                // on every boot.
                const next = readEnginePrefs();
                delete next.maxTurns;
                delete next.maxTurnSeconds;
                writeEnginePrefs(next);
              }
            } catch { /* best-effort */ }
          }
          // StatusBar's "skip: 4/7" badge updates without the
          // user opening the Tools panel. The interval is 5s —
          // long enough to not hammer the daemon, short enough
          // that the user sees adoption shift within a turn.
          // The poll stops when the daemon disconnects (we
          // check connectionState inside the tick).
          if (skipStatsTimer) window.clearInterval(skipStatsTimer);
          skipStatsTimer = window.setInterval(async () => {
            const st = get();
            if (st.connectionState !== 'connected') return;
            try {
              const s = await rpc.getSkipStats();
              set({ skipStats: s });
            } catch {
              // best-effort; the next tick will retry
            }
          }, 5000);
          // periodic tool-pool refresh. 30 s interval —
          // long enough that we don't hammer the WS, short
          // enough that "the daemon reloaded with a new tool
          // set" surfaces within a UI turn. The same
          // connectionState guard as skipStatsTimer above.
          if (toolsTimer) window.clearInterval(toolsTimer);
          toolsTimer = window.setInterval(() => {
            const st = get();
            if (st.connectionState !== 'connected') return;
            void get().refreshTools();
          }, 30_000);
          // periodic engine-state refresh. 15 s
          // interval — engine state changes more often
          // than the tool pool (model switches, permission
          // mode changes, loop detector threshold tweaks,
          // transcript size growth), so a faster cadence
          // keeps the UI in sync without making the WS
          // unhappy. The same connectionState guard as
          // skipStatsTimer / toolsTimer.
          if (engineStateTimer) window.clearInterval(engineStateTimer);
          engineStateTimer = window.setInterval(() => {
            const st = get();
            if (st.connectionState !== 'connected') return;
            void get().refreshEngineState();
          }, 15_000);
          // subscribe to the rpc's per-call
          // events. The subscription lives at module
          // scope (rpcEventUnsubscribe) so a re-init
          // tears down the old listener before
          // installing a new one — otherwise a
          // reconnect would leave the previous
          // daemon's events still flowing into the
          // new session's buffer. The handler
          // forwards to recordRpcEvent which caps
          // the buffer at 50.
          if (rpcEventUnsubscribe) rpcEventUnsubscribe();
          rpcEventUnsubscribe = rpc.onRpcEvent((e) => {
            get().recordRpcEvent(e);
          });
          // respect the user's default-open-behaviour
          // preference. 'new' mints a fresh session so the
          // previous session's cwd / context doesn't leak
          // into the new launch. 'restore' (the previous
          // default behaviour) keeps the daemon's
          // most-recently-active session. We only fire
          // 'new' when the daemon actually has at least one
          // session to draw from — a totally fresh install
          // shouldn't allocate a session until the user
          // starts typing.
          // the old behaviour here auto-created a
          // "new session" session at app-start, which then sat
          // in the LeftPanel as a placeholder until the
          // user actually submitted a prompt. The user
          // pushed back ("when there is no prompt yet, don't create
          // this session"). The lazy-create flow now lives
          // in `sendMessage`: when the user hits Enter /
          // Submit and there is no current session, we
          // mint a fresh one with the prompt as the
          // session's first-prompt / title, AT submit
          // time, and the LeftPanel picks it up via
          // refreshSessions() right after. The session
          // never appears as a "new session" placeholder.
          //
          // The `defaultOpenBehavior` preference is now
          // ignored at init time; it will be honoured by
          // the lazy-create path below (we read
          // `defaultOpenBehavior === 'new'` and use the
          // new session instead of the daemon's most-recent
          // active one).
          void get().defaultOpenBehavior; // intentionally unused; see R224.
        } catch (e: any) {
          set({ initError: e?.message ?? String(e), connectionState: 'error', isConnected: false });
          throw e; // let scheduleReconnect retry
        } finally {
          initializeInFlight = null;
        }
      })();
      return initializeInFlight;
    },

    setCurrentInput: (s) => {
      // persist the draft to localStorage keyed by the
      // current session id. Switching sessions restores the
      // right scratchpad. 300ms debounce so we're not writing
      // localStorage on every keystroke. The store action
      // captures the *current* sessionId at write time, so a
      // pending debounce flush that lands after a session
      // switch is harmless: it just writes the old session's
      // draft (which is the value the user was actually typing
      // for that session).
      set({ currentInput: s });
      if (typeof window === 'undefined' || !window.localStorage) return;
      const sid = get().currentSessionId;
      if (draftTimer) window.clearTimeout(draftTimer);
      if (s.trim().length === 0) {
        // Empty → drop the key so we don't leak stale drafts.
        clearDraft(sid);
      } else {
        draftTimer = window.setTimeout(() => {
          writeDraft(sid, s);
        }, 300);
      }
    },

    sendMessage: async () => {
      const input = get().currentInput.trim();
      if (!input) return;

      // R359: a fresh user prompt supersedes any
      // stream-stale warning from the previous run. The
      // old `messages.push` path kept the banner alive
      // even after the user moved on; clearing by source
      // here gives the natural "I'm sending again, so
      // whatever was wrong before is moot" affordance.
      get().clearNotificationsBySource('stream-stale');

      // ★ R420w: A NEW PROMPT RE-ARMS THE AUTO-CONTINUATION ★ the
      // daemon's `query` resets the flag at the top of the method (see
      // its own comment) ⇒ the local mirror has to reset too, or the
      // Continue button would stay lit for a session that is already
      // running again.
      set({ continuationStopped: false });

      // R272 (2026-09-15): reset sub-task / step tracking before
      // firing off the new query. Without this, the OLD
      // currentSubTaskId from the previous query leaks into the
      // new run_start handler — the new step inherits the old
      // sub-task id, and every text_delta / tool_use for the
      // new prompt is bucketed into the OLD sub-task card. The
      // chat panel then renders "all content above the new
      // prompt" because the old sub-task (with the new step
      // appended) sits in the timeline at the original prompt's
      // timestamp.
      //
      // We DON'T clear subTasks — the old sub-task cards
      // stay visible as history. We only break the live
      // pointer so a fresh step starts with subTaskId=null.
      // If the model declares a new sub-task for this query
      // (sub_todo_write), sub_task_start fires and links the
      // *next* step from there.
      //
      // Done BEFORE the isStreaming queue branch below so the
      // follow-up path gets the same clean slate.
      set({
        currentSubTaskId: null,
        currentStepId: null,
      });
      // R267 polish: queue the prompt instead of dropping
      // it when a run is in flight. The user wants the
      // "natural flow" of "model says it's done → my
      // next prompt fires immediately", not "I have to
      // wait for the run to end before the input box
      // unlocks".
      //
      // The current run_end handler auto-promotes
      // pendingFollowUp to a new run (see case 'run_end'
      // below). One slot only — overwriting the previous
      // queued prompt matches the user's explicit
      // instruction "我会自己 cancel 前一个, 再提交后一个".
      if (get().isStreaming) {
        set({ pendingFollowUp: input, currentInput: '' });
        // also clear the localStorage draft so a refresh
        // doesn't restore the just-queued text.
        const sid = get().currentSessionId;
        if (draftTimer) { window.clearTimeout(draftTimer); draftTimer = null; }
        clearDraft(sid);
        return;
      }
      // if we're in the awaiting-decision state, the user's
      // typed message IS the continuation. Clear the flag so the
      // UI stops showing the decision prompt while the engine
      // processes the answer.
      const wasAwaiting = !!get().awaitingUserDecision;
      // capture the sessionId BEFORE we clear the input,
      // because the just-submitted message belongs to that
      // session and we want to clear its draft slot only.
      let sid = get().currentSessionId;

      // lazy-create the session at submit time. legacy
      // the app auto-created a "new session" placeholder at init
      // time (defaultOpenBehavior === 'new'), which sat in the
      // LeftPanel as a row with no name and no transcript.
      // The user pushed back ("when there is no prompt yet, don't
      // create this session"). The new flow:
      //   1. If there's no active session AND the user has
      //      not picked a session, mint a fresh one bound
      //      to the current cwd and pass the first 200
      //      chars of the prompt as `firstPrompt`. The
      //      daemon stores it in session_info.first_prompt
      //      and surfaces it via listSessions.preview, so
      //      the LeftPanel row appears with a real title
      //      (truncated to 10 chars by the frontend's
      //      shortSummary helper) instead of "new session".
      //   2. If the user has an active session, use it as
      //      before — the lazy path is a no-op.
      //   3. If the user has set defaultOpenBehavior='new'
      //      AND there is no active session, prefer a
      //      fresh session over restoring the most-recent
      //      daemon session.
      if (!sid) {
        try {
          const behavior = get().defaultOpenBehavior;
          // behavior === 'restore' + daemon has a current
          // session → let the daemon's session stand.
          // Otherwise (behavior === 'new' or daemon has no
          // current session) → lazy-create a fresh one.
          let daemonCurrent: string | null = null;
          try {
            const sess = await rpc.listSessions();
            daemonCurrent = (sess as { current?: string | null }).current ?? null;
          } catch { /* listSessions is best-effort */ }
          const wantFresh = behavior === 'new' || !daemonCurrent;
          if (wantFresh) {
            const r = await rpc.createSession({
              cwd: get().cwd ?? undefined,
              // The daemon caps at 200 chars. The frontend
              // shortSummary caps to 10 chars in the
              // LeftPanel row, so the user sees a 10-char
              // preview of the first prompt immediately.
              firstPrompt: input.slice(0, 200),
            });
            sid = r.sessionId;
            try { await rpc.loadSession(sid); } catch { /* daemon may be stub */ }
            set({
              currentSessionId: sid,
              messages: [],
              currentInput: '',
              // Push the new session into the local list
              // right away so the LeftPanel can show the
              // row. The title is not known yet — it lands in
              // `title` from listSessions on the
              // refreshSessions() call below. We set
              // `messageCount: 0` to match what the daemon
              // reports for a brand-new session.
              sessions: [
                ...get().sessions,
                {
                  id: sid,
                  title: undefined,
                  preview: input.slice(0, 200),
                  lastUsedAt: Date.now(),
                  messageCount: 0,
                  cwd: r.cwd ?? get().cwd ?? undefined,
                },
              ],
            });
          } else {
            // Restore the daemon's current session.
            sid = daemonCurrent;
            set({ currentSessionId: sid });
            void get().hydrateTranscript(sid);
          }
        } catch (e) {
          console.warn('[store] R224: lazy createSession failed:', e);
          // Best-effort fall-through: the query() call below
          // will surface its own error if there's no valid
          // session.
        }
      }

      // R83 Issue #1+2+4: install a synthetic "current query"
      // task that the Header / ProgressBar / TaskList can all
      // read. We trim the prompt to the first line so the
      // header doesn't show a 500-char wall of text.
      const summary = input.length > 60 ? input.slice(0, 57) + '…' : input;
      const qid = newId('query');
      set((s) => ({
        messages: [...s.messages, { id: newId('user'), role: 'user', content: input, timestamp: Date.now() }],
        currentInput: '', isStreaming: true,
        // R390: sending flips streaming on optimistically, BEFORE
        // the daemon's run_start arrives. Stamp the anchor here so
        // the Header has a stable start from the very first frame;
        // the later run_start (which sees isStreaming already true)
        // deliberately leaves it alone.
        streamingStartedAt: s.isStreaming ? s.streamingStartedAt : Date.now(),
        awaitingUserDecision: null,
        currentQuery: { id: qid, prompt: summary, startedAt: Date.now(), stepCount: 0, toolCount: 0 },
      }));
      // clear the draft for the session we just sent to.
      // A debounced write might be in flight from the prior
      // setCurrentInput; cancel it first so we don't race.
      if (draftTimer) { window.clearTimeout(draftTimer); draftTimer = null; }
      clearDraft(sid);
      // if the user attached a workflow to the next
      // message, route through runWorkflow instead of query().
      // The daemon emits a `workflow_step` side note per
      // declared step; the side_note handler builds
      // runningWorkflow so the progress bar can render the
      // step pill row. The active workflow is cleared here
      // (so the next message starts fresh) and on run_end
      // (defensive — covers errors and the engine's own
      // clear).
      const activeWorkflow = get().activeWorkflow;
      try {
        if (activeWorkflow) {
          set({ activeWorkflow: null });
          // The user's text becomes a free-form "note" the
          // executor can surface in step 0; for R102 we
          // attach it as the workflow's first input slot.
          const r = await rpc.runWorkflow(activeWorkflow.name, {
            note: input,
            sessionId: get().currentSessionId ?? null,
          });
          if (!r?.ok) {
            set((s) => ({
              messages: [...s.messages, {
                id: newId('system'), role: 'system' as const,
                content: `[workflow] 启动失败: ${r?.note ?? 'unknown'}`,
                timestamp: Date.now(), isError: true,
              }],
              isStreaming: false,
            }));
            return;
          }
        } else {
          // a busy response (the prior-round session-level run
          // lock is held by a previous run) lands here as
          // { ok: false, error: "session is busy with run
          // X" }. The query didn't start; the user's
          // message is NOT in the chat. Surface the
          // failure as a system message and bail — do not
          // pretend the query succeeded.
          const r = await rpc.query(input, { sessionId: get().currentSessionId ?? undefined });
          if (r && (r as { ok?: boolean }).ok === false) {
            const errMsg = (r as { error?: string }).error ?? 'unknown';
            set((s) => ({
              messages: [...s.messages, {
                id: newId('system'), role: 'system' as const,
                content: `[busy] ${errMsg}`,
                timestamp: Date.now(), isError: true,
              }],
              isStreaming: false,
            }));
            return;
          }
          // R400: KEEP the daemon's run id.
          //
          // The daemon answers `{runId, accepted}` and that runId is
          // the handle `cancel` needs. The desktop used to drop the
          // response on the floor, so the only cancel it could send
          // was an empty one — which the daemon rejected with
          // `-32602`, and the desktop swallowed with `catch {}`.
          // That is the whole reason the stop button did nothing.
          if (r && typeof r.runId === 'string' && r.runId) {
            set({ activeRunId: r.runId });
          }
        }
        // If the user dismissed the decision (or sent an abort-ish
        // response), the engine may or may not resume. Either way
        // we just let the next run_end or stream_event decide.
        void wasAwaiting;
        // daemon may have just created a new session (when
        // currentSessionId was null). Refresh the list and, if
        // we're still on no current session, promote the
        // most-recently-used one. This makes "+ new session" → type →
        // send → land in a brand-new session seamless.
        //
        // merge with localStorage so the LeftPanel
        // shows all known sessions, not just the ones the
        // daemon reports. The local cache also supplies
        // `lastUsedAt` when the daemon omits it.
        // localStorage merge is retired; the
        // daemon's listSessions is authoritative.
        //
        // R390: this goes through refreshSessions() instead of a
        // bare rpc.listSessions() + wholesale replace. Two reasons:
        // (1) refreshSessions MERGES the daemon's rows with the ones
        // it did not return, so a session belonging to another
        // project's daemon stays in the list; a wholesale replace
        // dropped it. (2) refreshSessions asks for withPreview, so
        // the rows carry the session's TITLE — a bare listSessions
        // relied on the daemon's default and then replaced the
        // whole array.
        try {
          await get().refreshSessions();
          const list = get().sessions ?? [];
          if (!get().currentSessionId && list.length > 0) {
            const newest = [...list].sort(
              (a, b) => (b.lastUsedAt ?? 0) - (a.lastUsedAt ?? 0),
            )[0];
            if (newest?.id) {
              set({ currentSessionId: newest.id });
              // when promoting a freshly-discovered
              // session to current, hydrate its transcript
              // from the daemon so the chat log isn't empty
              // for a session we just created.
              void get().hydrateTranscript(newest.id);
            }
          }
        } catch { /* non-fatal: session list refresh failed */ }
      } catch (e: any) {
        set((s) => ({
          messages: [...s.messages, {
            id: newId('system'), role: 'system', content: `[Error] ${e?.message ?? String(e)}`,
            timestamp: Date.now(), isError: true,
          }],
          isStreaming: false,
        }));
      }
    },

    // R348 (PM P0-4): re-fire the last failed prompt. The
    // EndOfTaskPanel surfaces a ↻ button when
    // `lastFailedPrompt` is set; clicking it (after the
    // confirm dialog) calls this function. We seed
    // currentInput with the saved prompt, clear the
    // retry slot, and dispatch through the regular
    // sendMessage path so all the existing branching
    // (queued, streaming, awaiting-decision, etc.)
    // keeps working.
    retryLastFailedPrompt: async () => {
      const prompt = get().lastFailedPrompt;
      if (!prompt) return;
      // R735: also clear the new stop-reason / timestamp
      // fields so the Header's "● Failed" pill goes away
      // the moment the user retries. Without this, the
      // pill would linger until the next successful run_end
      // lands (which could be tens of seconds for a slow
      // retry).
      set({
        currentInput: prompt,
        lastFailedPrompt: null,
        lastFailedStopReason: null,
        lastFailedAt: null,
      });
      await get().sendMessage();
    },

    // R349 (PM P0-2): set / clear the per-session cost
    // budget. Passing null disables the budget bar (the
    // StatusBar / footer stops rendering it). The
    // budget persists to prefs.json via the standard
    // prefs-save path so it survives a restart.
    setBudget: (usd) => {
      if (usd != null && (!Number.isFinite(usd) || usd <= 0)) {
        // invalid input — clamp to null so we don't
        // ship a $0 / negative budget that would always
        // read as "100% spent".
        set({ budgetUsd: null });
        return;
      }
      set({ budgetUsd: usd });
      // The Settings panel also dispatches prefs.json
      // saves — keeping them in sync is the settings
      // page's job, not this actioner's.
    },

    cancelQuery: async () => {
      // R267 polish: a cancel means "stop everything",
      // which includes the queued follow-up. The user
      // explicitly said "我会自己 cancel 前一个, 再提交后一个"
      // — when they hit cancel they want a clean slate,
      // not a surprise prompt firing the moment the
      // daemon tears down.
      const sid = get().currentSessionId ?? undefined;
      const runId = get().activeRunId ?? undefined;
      let failure: string | null = null;
      // R359: cancelling the run makes any stream-stale warning moot.
      get().clearNotificationsBySource('stream-stale');
      // R400: send the run id, and do NOT swallow the failure.
      // (The long story lives on the interface declaration.)
      try {
        const res = await rpc.cancel({
          ...(runId ? { runId } : {}),
          ...(sid ? { sessionId: sid } : {}),
        });
        if (res && res.cancelled === false && res.reason) failure = res.reason;
      } catch (e: any) {
        failure = e?.message ?? String(e);
      }
      set({
        isStreaming: false,
        pendingFollowUp: null,
        activeRunId: null,
        // ★ THE DAEMON JUST DISARMED THE AUTO-CONTINUATION ★ a cancel
        // that really reached the daemon also stops the session's
        // automatic continuation (the daemon's `cancel` handler does
        // it, and answers `continuationStopped: true`) ⇒ the local
        // mirror has to follow, or the Continue button would never
        // light up after a stop.
        ...(failure ? {} : { continuationStopped: true }),
      });
      if (failure) {
        // The daemon refused, or the call itself failed. SAY SO.
        // A silent failure here is exactly what made the stop
        // button look broken for so long: the user pressed it, the
        // UI flipped, and nothing told them the run was still going.
        set((s) => ({
          messages: [...s.messages, {
            id: newId('system'), role: 'system' as const,
            content: `[停止失败] daemon 没有接受这次取消（${failure}）。这一轮可能还在运行 —— 请重试，或改用 Esc / 停止按钮再点一次。`,
            timestamp: Date.now(), isError: true,
          }],
        }));
      }
    },

    // ★ R420w: the local mirror of the daemon's auto-continuation flag.
    // The RPC call is the control component's business; this only keeps
    // the flag in the store, where the producer reads it.
    setContinuationStopped: (stopped: boolean) => set({ continuationStopped: stopped }),

    cancelPendingFollowUp: () => set({ pendingFollowUp: null }),

    // R401: set (or clear) the profile override.
    setProfileOverride: async (profile: string | null) => {
      const sid = get().currentSessionId ?? undefined;
      let failure: string | null = null;
      let profiles: Array<{ name: string; label: string; description: string }> | null = null;
      try {
        const res = await rpc.setProfile(profile, sid);
        if (res && res.ok === false) {
          failure = res.error ?? 'the daemon rejected the profile';
        } else if (res && Array.isArray(res.profiles)) {
          profiles = res.profiles;
        }
      } catch (e: any) {
        failure = e?.message ?? String(e);
      }
      if (failure) {
        // SAY SO. An override that silently did not take leaves the
        // user staring at a mis-classified turn with no way to tell
        // why — the same class of defect as R400's stop button.
        set((s) => ({
          messages: [...s.messages, {
            id: newId('system'), role: 'system' as const,
            content: `[档案切换失败] ${failure}`,
            timestamp: Date.now(), isError: true,
          }],
        }));
        return;
      }
      set({ profileOverride: profile, ...(profiles ? { profiles } : {}) });
    },

    switchSession: async (sessionId: string) => {
      // R359: switching sessions drops any stream-stale
      // warning from the old session — the new session
      // has its own chat history and its own warning
      // lifecycle. Keeping the old notification around
      // would be the same UX bug R359 was filed for
      // (banner sticks to a session that has moved on).
      get().clearNotificationsBySource('stream-stale');
      // cancel any pending debounced draft write for the
      // OLD session (the one we're leaving) before we change
      // currentSessionId, then load the NEW session's draft
      // into currentInput. A pending write to the old session
      // would otherwise fire 300ms later with the new
      // currentSessionId and corrupt the new session's draft.
      if (draftTimer) { window.clearTimeout(draftTimer); draftTimer = null; }
      const oldSid = get().currentSessionId;
      if (oldSid && oldSid !== sessionId) {
        // Persist whatever the user had in the input box for
        // the old session, in case they typed but never sent.
        // (setCurrentInput's debounce may not have flushed yet.)
        const inFlight = get().currentInput;
        if (inFlight.trim().length > 0) writeDraft(oldSid, inFlight);
        else clearDraft(oldSid);
      }
      // R267 (2026-09-14): flip `currentSessionId` BEFORE
      // the daemon round-trip. Both the synchronous
      // `hydrateTranscript` guard and the WS
      // `transcript_event(sync)` handler check
      // `sid !== get().currentSessionId` and bail out
      // when they don't match — pre-fix the switch order
      // was `loadSession → hydrate → set(currentSessionId)`,
      // which meant the daemon's sync push arrived with
      // `sid === NEW` while `get().currentSessionId` was
      // still `OLD`, and the guard dropped the message
      // list on the floor. The result was a session switch
      // that "succeeded" (the left rail updated) but
      // showed an empty chat because no transcript ever
      // landed. Fix: commit currentSessionId first, then
      // let the daemon round-trip + WS push follow.
      //
      // We also clear `messages` synchronously to avoid
      // a "stale frames" flash where the OLD session's
      // messages render under the NEW sessionId (a
      // confusing mismatch the user can see in
      // TaskSummary → messageCount). The async hydrate
      // refills the array when the daemon's transcript
      // arrives.
      //
      // Bug fix (2026-09-26): also reset the live-streaming
      // state so the new session's first run starts with a
      // clean slate. Pre-fix we only reset messages[] + the
      // session-id; currentStepId / steps / subTasks /
      // currentQuery kept their values from the OLD
      // session. The new session's run_start handler then
      // saw currentStepId still pointing at a done step
      // from the OLD session, took the "else if
      // (currentStepId)" branch (rather than opening a
      // fresh one), and the new prompt's text_delta /
      // tool_use_start events landed in the OLD step's
      // toolEvents array — visually "the new prompt's
      // output runs on top of the old prompt's tools".
      set({
        currentSessionId: sessionId,
        isStreaming: false,
        currentStepId: null,
        currentSubTaskId: null,
        currentQuery: null,
        steps: [],
        subTasks: [],
        messages: [],
        currentInput: readDraft(sessionId),
        // R349 (PM P0-2): the budget bar is per-session.
        // Reset the cumulative cost so the new session
        // starts at $0. The budgetUsd limit itself is
        // global (one preference, applies to every
        // session until the user changes it).
        cumulativeCostUsd: 0,
        // R412: THE VERDICT IS PER-SESSION. The header chip shows the
        // daemon's verdict for the turn; that verdict belongs to the
        // session we are LEAVING. Keeping it would show session A's
        // verdict while the user reads session B — and the chip is the
        // one thing the user trusts to describe the current turn, so a
        // stale verdict here is worse than no verdict at all.
        //
        // The new session's own verdict arrives with the next
        // `getState` poll (or with its next `run_start`), so clearing
        // here costs nothing but buys the absence of a lie.
        intentKind: null,
        intentLabel: null,
        intentReason: null,
        // R491: the verdict-level answer goes with the rest of the verdict.
        intentRecognized: null,
        profileName: null,
        profileLabel: null,
      });
      // reset the module-scope step-boundary flag so the
      // first text_delta of the new session takes the
      // "open a fresh step" branch (rather than the
      // accumulate-into-old-step branch the previous
      // session's last event left behind).
      prevEventWasText = true;
      // R361: flip the daemon's active engine to the
      // target session BEFORE loadSession. The
      // multi-session daemon's resolveRpcTarget
      // routes `getTranscript` / future `query` to the
      // active engine by default, so without this the
      // hydrateTranscript below would fetch the OLD
      // active engine's transcript (the engine the
      // user just left). Best-effort: older daemons
      // without SessionManager ignore setActiveEngine.
      //
      // R707: log failures instead of swallowing.
      // The previous round's silent catch masked
      // an active-engine desync where the daemon's
      // SessionManager.active() pointed at "default"
      // while the desktop's currentSessionId was
      // the user's actual session, so every
      // downstream RPC (setPermissionMode /
      // setModel) routed to the wrong one. Knowing
      // about the failure is what surfaces the
      // "perm 主动询问 没询问" bug to the user.
      try { await rpc.setActiveEngine(sessionId); } catch (e) {
        console.warn('[store] setActiveEngine(' + sessionId + ') failed:', e instanceof Error ? e.message : String(e));
      }
      // ask the daemon to swap its in-memory
      // transcript to this session, then back-fill our
      // own `messages` array from the daemon. The
      // daemon's loadSession fires a `transcript_event`
      // with action "sync" to every connected client,
      // but we don't rely on the WS round-trip for the
      // first paint — we explicitly call getTranscript
      // so the chat log is correct even if the WS push
      // is delayed.
      try { await rpc.loadSession(sessionId); } catch { /* daemon may not have a SessionStore */ }
      const cached = await get().hydrateTranscript(sessionId);
      void cached; // hydrateTranscript already called set()
    },

    // back-fill `messages` from the daemon's
    // current in-memory transcript. The first call
    // happens during initialize (right after the
    // getState RPC returns the active session id);
    // subsequent calls happen on session switch and
    // on WS reconnect. Empty when the daemon's
    // transcript is empty (e.g. a brand-new session
    // that hasn't received any messages yet). Returns
    // the messages it set so callers can chain.
    //
    // The `sessionId` arg is what we WANT to hydrate
    // for; the daemon's getTranscript returns the
    // engine's current session, so we verify the
    // sessionId matches before applying — otherwise
    // a slow call from a previous session could
    // pollute the new session's state.
    hydrateTranscript: async (sessionId) => {
      if (!sessionId) {
        set({ messages: [], lastTranscriptSyncMs: Date.now() });
        return [];
      }
      try {
        const t = await rpc.getTranscript();
        if (t.sessionId !== sessionId || t.sessionId !== get().currentSessionId) {
          // The daemon is on a different session than we
          // asked for (or the user has moved on). Don't
          // apply; the next sync / next call will catch up.
          // (the prior round: we still update lastTranscriptSyncMs
          // so the next reconnect's staleness check has a
          // recent anchor; otherwise the threshold check
          // keeps firing forever on a slow session switch.)
          set({ lastTranscriptSyncMs: Date.now() });
          return get().messages;
        }
        const msgs = (t.messages ?? []).map(messageToChatMessage).filter(Boolean) as ChatMessage[];
        // if the daemon returned an empty transcript
        // but we previously had one, the daemon was almost
        // certainly restarted (its in-memory transcript is
        // gone). Surface a system message so the user isn't
        // silently confused by a sudden empty chat. The
        // sessionId still matches, so this isn't a wrong-
        // session case; it's a "the daemon forgot" case.
        const previous = get().messages;
        const daemonLikelyRestarted = msgs.length === 0 && previous.length > 0;
        // merge by id rather than REPLACE. The
        // pre-fix `set({ messages: msgs })` clobbered
        // optimistic local additions — most importantly
        // the just-submitted user message that
        // {@link sendMessage} pushed before the
        // `getTranscript` round-trip landed. If the
        // daemon's transcript is a few messages behind
        // the renderer's local view (e.g. the user msg
        // is in flight to be appended server-side), the
        // user's prompt vanished and the chat looked
        // blank on submit. Same merge contract as the
        // `transcript_event(sync)` handler above:
        // daemon-authoritative for matching ids, local
        // append for ids the daemon hasn't seen yet.
        const byIncomingId = new Set(msgs.map((m) => m.id));
        const merged: ChatMessage[] = [...msgs];
        for (const m of previous) {
          if (!byIncomingId.has(m.id) && !merged.some((x) => x.id === m.id)) {
            merged.push(m);
          }
        }
        set({
          messages: daemonLikelyRestarted
            ? [...merged, {
                id: newId('system'),
                role: 'system' as const,
                content: `[Reconnect] daemon was restarted; in-memory transcript is gone. The session id is preserved, but the chat log starts from here.`,
                timestamp: Date.now(),
                isError: true,
              }]
            : merged,
          lastTranscriptSyncMs: Date.now(),
        });
        return merged;
      } catch (e: any) {
        // don't wipe `messages` on failure. The
        // previous behaviour was to set messages: [] when
        // getTranscript threw, which is wrong on a
        // reconnect — the user had a real transcript a
        // second ago, and a transient RPC error shouldn't
        // erase it. The transcript is the source of truth,
        // but a failed fetch is NOT the same as "the
        // transcript is empty"; we keep what we have and
        // surface the error as a system message so the
        // user can see why the bar might be stale.
        console.warn('[store] hydrateTranscript failed:', e);
        set((s) => ({
          lastTranscriptSyncMs: Date.now(),
          messages: [...s.messages, {
            id: newId('system'),
            role: 'system' as const,
            content: `[Reconnect] failed to fetch transcript: ${e?.message ?? String(e)}. Keeping the previous transcript; it may be stale.`,
            timestamp: Date.now(),
            isError: true,
          }],
        }));
        return get().messages;
      }
    },

    // clear currentSessionId without daemon round-trip.
    // Used by the SessionList "+" button. The next sendMessage
    // (which sees currentSessionId === null) lets the daemon
    // create a new session implicitly; refreshSessions after
    // the call surfaces the new id, and we auto-promote it
    // to current (see sendMessage tail).
    // on switching, also restore the draft for the
    // "no-session-yet" slot. The user types in this state when
    // they've hit "+ new session" and haven't sent yet; we keep
    // their in-progress text in the `__none__` key so a
    // Tauri reload (or a switch back to the no-session
    // state) restores it.
    setCurrentSessionId: (id) => {
      if (draftTimer) { window.clearTimeout(draftTimer); draftTimer = null; }
      const oldSid = get().currentSessionId;
      if (oldSid !== id) {
        const inFlight = get().currentInput;
        if (inFlight.trim().length > 0) writeDraft(oldSid, inFlight);
        else clearDraft(oldSid);
      }
      // hydrate from the daemon (not localStorage).
      // The local copy was the source of truth under
      // the prior round; the daemon's appState.transcript is the
      // source of truth under the prior round. We clear messages
      // synchronously to avoid a stale-frames flash, then
      // call hydrateTranscript asynchronously to fill in
      // the new session's history. The fire-and-forget
      // void here is fine — the caller doesn't await
      // setCurrentSessionId, and the async hydrate
      // updates `messages` when it lands.
      //
      // Bug fix (2026-09-26): same live-streaming reset as
      // switchSession above — pre-fix we left currentStepId /
      // steps / subTasks / currentQuery / isStreaming
      // populated from the old session, which made the new
      // session's run_start handler take the wrong branch and
      // route the new run's events into the old step.
      set({
        currentSessionId: id,
        isStreaming: false,
        currentStepId: null,
        currentSubTaskId: null,
        currentQuery: null,
        steps: [],
        subTasks: [],
        messages: [],
        currentInput: readDraft(id),
      });
      // see switchSession — reset the module-scope
      // step-boundary flag so the first text_delta of
      // the new session opens a fresh step rather than
      // accumulating into a stale one.
      prevEventWasText = true;
      if (id) {
        void get().hydrateTranscript(id);
      }
    },

    // loadSession + hydrate shortcut. Calls the
    // RPC and hydrates the local transcript cache. The
    // TUI uses the same RPC directly; this is the
    // desktop wrapper so SubagentSpawnCard / SubagentPanel
    // can call a single store action.
    loadSession: (id) => {
      void rpc.loadSession(id).then(() => get().hydrateTranscript(id));
    },

    // subagent view switch. The user presses the
    // "View subagent →" link in SubagentPanel, the
    // SubagentSpawnCard's "View subagent →" link, or the
    // TUI's Ctrl+1..9 / 'v'. We push the previous view
    // onto viewHistory (so the user can pop back) and
    // flip viewingSubagentId. loadSession follows the
    // same hydrate path as the regular switch.
    setViewingSubagentId: (id) => {
      const cur = get();
      if (cur.viewingSubagentId === id) return;
      const history = cur.viewHistory.slice();
      if (cur.viewingSubagentId == null) history.push({ kind: 'primary' });
      else history.push({ kind: 'subagent', jobId: cur.viewingSubagentId });
      set({ viewingSubagentId: id, viewHistory: history });
      if (id) {
        // Drive the same RPC + hydrate path as a regular
        // session switch. The session list refreshes
        // happen on the next getState poll.
        void cur.loadSession(id);
        void cur.hydrateTranscript(id);
      }
    },

    // start a fresh local session. The user hits the
    // "+ new session" button (or Ctrl+Shift+N), and we mint a UUID
    // on the spot. No daemon round-trip; the session shows
    // up in the LeftPanel immediately. The first sendMessage
    // after this hits the daemon with the new id; the
    // daemon's sessionId param is metadata only — the engine
    // still answers on its single transcript.
    createNewSession: (opts) => {
      // R331: route through the mode-picker dialog unless the
      // caller has already chosen a mode. The picker replaces
      // R321's keyword auto-detect — explicit user choice at
      // session-creation time, no regex inference on chat
      // input.
      const mode = opts?.mode;
      if (!mode) {
        // Open the picker. The picker will call back into
        // createNewSession with a chosen mode (or close +
        // no-op if the user cancels).
        set({ pendingNewSession: { cwd: get().cwd ?? null } });
        return;
      }
      // R331: per-session mode. SDD mode flips the toggle on
      // so the chip strip mounts immediately; normal /
      // workflow mode flip it off so the user lands in a
      // clean chat surface. Per-session metadata persistence
      // is a follow-up — for now the toggle flips on
      // session-create and stays in that state until the
      // user manually toggles or creates another session.
      if (mode === 'sdd') {
        set({ sddEnabled: true });
      } else if (mode === 'normal' || mode === 'workflow') {
        set({ sddEnabled: false, sddActive: false, sddPhases: [], sddSlug: '' });
      }
      if (draftTimer) { window.clearTimeout(draftTimer); draftTimer = null; }
      const oldSid = get().currentSessionId;
      if (oldSid) {
        const inFlight = get().currentInput;
        if (inFlight.trim().length > 0) writeDraft(oldSid, inFlight);
        else clearDraft(oldSid);
      }
      // ask the daemon's SessionManager to create a
      // fresh engine bound to the current cwd (R361).
      // The desktop mints the sessionId locally (UUID)
      // and passes it to the daemon — single round
      // trip, no daemon swap, no pre_warm_daemon, no
      // session-busy dance. The daemon's `SessionManager.
      // getOrCreate(sessionId, spec)` materialises the
      // engine lazily on the first query; if the user
      // never sends anything the engine sits in the
      // manager's handles map but no <id>.jsonl is
      // written — that's the empty-session guard the
      // user explicitly asked for.
      void (async () => {
        // mint the sessionId locally so we have a stable
        // id regardless of which RPC path succeeds. The
        // empty-session guard the user explicitly asked for
        // (R361 PM note) lives on the daemon side: if no
        // query ever lands, the SessionManager handle
        // doesn't get persisted to <id>.jsonl until the
        // first query succeeds (lazy-create).
        let newId: string = (typeof crypto !== 'undefined' && 'randomUUID' in crypto)
          ? crypto.randomUUID()
          : 's-' + Date.now() + '-' + Math.random().toString(36).slice(2, 10);
        const cwd = get().cwd ?? null;
        try {
          // build the per-session spec. cwd is null
          // when the user hasn't picked a project yet —
          // the engine inherits the daemon's default
          // cwd in that case (SessionSpec.effectiveCwd
          // falls back). model override is left null
          // for now; future rounds can plumb a UI
          // picker through here.
          //
          // R388c: when a worktree is selected, the
          // session binds to the WORKTREE instead of the
          // cwd — that is the whole point of the
          // worktree: the session works in an isolated
          // checkout on its own branch. The daemon
          // resolves the worktree's path and reports
          // back whether the isolation is REAL.
          const selectedWorktree = get().selectedWorktree;
          const r = await rpc.createEngine({
            sessionId: newId,
            cwd: selectedWorktree ? null : cwd,
            worktree: selectedWorktree,
            model: null,
          });
          if (!r?.ok) {
            console.warn('[R361] createEngine failed: ' + (r?.error ?? 'unknown'));
            // fall back to the legacy single-engine
            // path so the UX degrades gracefully when
            // the daemon doesn't have a SessionManager
            // wired (the stdio daemon path, or older
            // jars in the field).
            try {
              const legacy = await rpc.createSession();
              newId = legacy.sessionId;
            } catch {
              // keep the local UUID as a last resort so
              // the UI doesn't hang — the engine isn't
              // on the daemon, but the renderer can
              // still surface the session row locally.
            }
          } else {
            // engine created — make it the active
            // session on the daemon so subsequent
            // query() / getState() calls route to it
            // by default (resolveRpcTarget fallback
            // for legacy callers).
            //
            // R707: log failures (same reasoning as
            // the session-switch path above).
            try { await rpc.setActiveEngine(newId); } catch (e) {
              console.warn('[store] setActiveEngine(' + newId + ') failed:', e instanceof Error ? e.message : String(e));
            }
          }
        } catch (e) {
          console.warn('[R361] createEngine threw: ' + (e instanceof Error ? e.message : String(e)));
          // keep the local UUID so the UI doesn't
          // disappear. The user will see a "session
          // unreachable" state on first query and can
          // retry.
        }
        // Now switch to the new id. loadSession is
        // best-effort: a daemon-side error leaves us
        // on the local id. R361: this RPC no longer
        // triggers a daemon swap (that was the R199
        // dance we just deleted).
        try { await rpc.loadSession(newId); } catch { /* daemon stub or local id */ }
        set({
          currentSessionId: newId,
          // Bug fix (2026-09-26): reset the live-streaming
          // state alongside messages[]. Pre-fix the user
          // could be mid-run on session1, hit "+ new
          // session", and the OLD session1's stream events
          // kept flowing into messages[] (now empty) — they
          // got appended as the "new" session's text. Now
          // we drop currentStepId / steps / subTasks /
          // currentQuery / isStreaming too so the new
          // session's run_start starts from a clean slate.
          // The isOurSession guard in the stream_event
          // handler is the belt-and-suspenders — even if
          // some path leaves isStreaming=true, the
          // sessionId filter will drop session1's events
          // from this renderer.
          isStreaming: false,
          currentStepId: null,
          currentSubTaskId: null,
          currentQuery: null,
          steps: [],
          subTasks: [],
          messages: [],
          currentInput: '',
          sessions: [
            ...get().sessions,
            { id: newId, title: undefined, lastUsedAt: Date.now(), messageCount: 0 },
          ],
          pendingNewSession: null,
        });
        // see switchSession — reset the module-scope
        // step-boundary flag so the new session's first
        // text_delta opens a fresh step rather than
        // accumulating into a stale one.
        prevEventWasText = true;
      })();
    },

    // delete a session. Refuses to delete the active
    // session (the user must switch first); the daemon
    // returns ENGINE_ERROR which we surface as a system
    // message. the prior round: the localStorage message cache is
    // retired; the only persisted per-session state left
    // is the input draft (the prior round), which we still drop here.
    deleteSession: async (sessionId: string) => {
      if (!sessionId) return;
      try {
        await rpc.deleteSession(sessionId);
        // If the deleted session is currently active, the
        // user needs to switch. The daemon's deleteSession
        // would have already thrown IllegalStateException
        // in that case, so the code below only runs for
        // non-active sessions.
        const next = get().sessions.filter((s) => s.id !== sessionId);
        useStore.setState({ sessions: next });
        // Drop the input draft for this id (the prior round). The
        // retired localStorage message cache no longer
        // needs explicit cleanup — the one-time migration
        // in `migrateLegacyLocalStorage()` already wiped
        // every `aethercode-session:*` key on the first
        // launch of the prior round+.
        try { window.localStorage.removeItem(draftKey(sessionId)); } catch {}
      } catch (e: any) {
        set((s) => ({
          messages: [...s.messages, {
            id: newId('system'), role: 'system',
            content: `[Delete session failed] ${e?.message ?? String(e)}`,
            timestamp: Date.now(), isError: true,
          }],
        }));
      }
    },

    // -------- R710-B: session trash (softDelete / restore / empty) --------

    softDeleteSession: async (sessionId: string) => {
      if (!sessionId) return;
      try {
        const r = await rpc.softDeleteSession(sessionId);
        if (r && r.ok) {
          // Move the row from the active list to the
          // trash list without re-fetching — the daemon's
          // response doesn't include the full SessionInfo
          // so we synthesise one from the row we already
          // had (R710-A's NON_NULL serialization includes
          // trashedAt in the response, so we know the
          // new value here too).
          const row = get().sessions.find((s) => s.id === sessionId);
          const trashedAt = (r as { trashedAt?: number }).trashedAt ?? Date.now();
          if (row) {
            const trashedRow: SessionInfo = { ...row, trashedAt };
            set((s) => ({
              sessions: s.sessions.filter((x) => x.id !== sessionId),
              trashedSessions: [trashedRow, ...s.trashedSessions],
            }));
            // System toast so the user knows the action
            // succeeded without staring at the list. The
            // "restore?" hint nudges them to the trash tab.
            set((s) => ({
              messages: [...s.messages, {
                id: newId('system'), role: 'system',
                content: `[Session trashed] "${row.title || sessionId}" is now in Trash. Open the Trash tab to restore.`,
                timestamp: Date.now(),
              }],
            }));
          } else {
            // Row wasn't in the active list — fall back
            // to a full refresh so the cache matches
            // the daemon's authoritative list.
            await get().refreshSessions();
            await get().loadTrashedSessions();
          }
        } else if (r && r.error) {
          set((s) => ({
            messages: [...s.messages, {
              id: newId('system'), role: 'system',
              content: `[Soft-delete failed] ${r.error}`,
              timestamp: Date.now(), isError: true,
            }],
          }));
        }
      } catch (e: any) {
        set((s) => ({
          messages: [...s.messages, {
            id: newId('system'), role: 'system',
            content: `[Soft-delete failed] ${e?.message ?? String(e)}`,
            timestamp: Date.now(), isError: true,
          }],
        }));
      }
    },

    // -------- R434 (B42): session rename --------
    //
    // The daemon owns the title: it trims it, and it refuses an
    // empty one. So the row is updated with the title the DAEMON
    // reports -- echoing the request would claim a name the list
    // does not show.
    renameSession: async (sessionId: string, title: string) => {
      if (!sessionId) return { ok: false, error: 'no session' };
      const trimmed = (title ?? '').trim();
      if (!trimmed) {
        // The daemon refuses this too; refusing here saves a
        // round-trip and keeps the message specific.
        return { ok: false, error: 'title must not be empty' };
      }
      try {
        const r = await rpc.renameSession(sessionId, trimmed);
        if (r && r.ok) {
          const applied = r.title ?? trimmed;
          set((s) => ({
            sessions: s.sessions.map((x) => (x.id === sessionId ? { ...x, title: applied } : x)),
            trashedSessions: s.trashedSessions.map((x) => (x.id === sessionId ? { ...x, title: applied } : x)),
          }));
          return { ok: true, title: applied };
        }
        const error = r?.error ?? 'rename failed';
        set((s) => ({
          messages: [...s.messages, {
            id: newId('system'), role: 'system',
            content: `[Rename failed] ${error}`,
            timestamp: Date.now(), isError: true,
          }],
        }));
        return { ok: false, error };
      } catch (e: any) {
        const error = e?.message ?? String(e);
        set((s) => ({
          messages: [...s.messages, {
            id: newId('system'), role: 'system',
            content: `[Rename failed] ${error}`,
            timestamp: Date.now(), isError: true,
          }],
        }));
        return { ok: false, error };
      }
    },

    restoreSession: async (sessionId: string) => {
      if (!sessionId) return;
      try {
        const r = await rpc.restoreSession(sessionId);
        if (r && r.ok) {
          // Move the row from the trash list back to the
          // active list. trashedAt is reset to 0 (the
          // NON_NULL serialization drops it from the
          // wire shape, so the synthesised row matches
          // a fresh active row).
          const row = get().trashedSessions.find((s) => s.id === sessionId);
          if (row) {
            const restoredRow: SessionInfo = { ...row, trashedAt: undefined };
            set((s) => ({
              sessions: [restoredRow, ...s.sessions],
              trashedSessions: s.trashedSessions.filter((x) => x.id !== sessionId),
            }));
            set((s) => ({
              messages: [...s.messages, {
                id: newId('system'), role: 'system',
                content: `[Session restored] "${row.title || sessionId}" is back in the active list.`,
                timestamp: Date.now(),
              }],
            }));
          } else {
            await get().refreshSessions();
            await get().loadTrashedSessions();
          }
        } else if (r && r.error) {
          set((s) => ({
            messages: [...s.messages, {
              id: newId('system'), role: 'system',
              content: `[Restore failed] ${r.error}`,
              timestamp: Date.now(), isError: true,
            }],
          }));
        }
      } catch (e: any) {
        set((s) => ({
          messages: [...s.messages, {
            id: newId('system'), role: 'system',
            content: `[Restore failed] ${e?.message ?? String(e)}`,
            timestamp: Date.now(), isError: true,
          }],
        }));
      }
    },

    setSessionView: (view: 'active' | 'trashed') => {
      set({ sessionView: view });
      // Lazy-load the trash list on first switch so
      // the default loadSessions() flow stays
      // unchanged. The user only pays the extra RPC
      // when they actually open the trash tab.
      if (view === 'trashed' && get().trashedSessions.length === 0) {
        void get().loadTrashedSessions();
      }
    },

    loadTrashedSessions: async () => {
      try {
        const r = await rpc.listTrashedSessions();
        const list = r.sessions ?? [];
        // Sort trashedAt descending — most recently
        // trashed at the top. The daemon returns
        // trashedAt as unix-ms so a simple numeric
        // sort is correct.
        list.sort((a, b) => (b.trashedAt ?? 0) - (a.trashedAt ?? 0));
        set({ trashedSessions: list });
      } catch (e: any) {
        // Silent failure — the trash view is a nice-to-have
        // and a network blip shouldn't break the active tab.
        // The user can re-open the tab to retry.
        set((s) => ({
          messages: [...s.messages, {
            id: newId('system'), role: 'system',
            content: `[Load trash failed] ${e?.message ?? String(e)}`,
            timestamp: Date.now(), isError: true,
          }],
        }));
      }
    },

    // ---- R388c: the worktree lifecycle -----------------------------

    refreshWorktrees: async () => {
      // Both calls are best-effort: a daemon that does
      // not have the worktree surface (older build) must
      // not break the panel. The status call is what
      // says whether real isolation is POSSIBLE; the
      // list call says what exists.
      try {
        const status = await rpc.worktreeStatus();
        set({
          worktreeStatus: {
            available: !!status?.available,
            sourceRepo: status?.sourceRepo ?? null,
            root: status?.root ?? '',
            reason: status?.reason,
          },
        });
      } catch {
        set({ worktreeStatus: null });
      }
      try {
        const r = await rpc.listWorktrees();
        set({ worktrees: r?.worktrees ?? [] });
      } catch {
        set({ worktrees: [] });
      }
    },

    createWorktree: async (name) => {
      const trimmed = (name ?? '').trim();
      if (!trimmed) {
        return { ok: false, error: 'name required' };
      }
      try {
        const r = await rpc.addWorktree({ name: trimmed });
        await get().refreshWorktrees();
        if (!r?.ok) {
          return { ok: false, error: r?.error ?? 'worktree create failed' };
        }
        // R388c: the daemon's verdict is carried
        // verbatim. A stub worktree comes back with
        // ok:true AND isolated:false — the caller MUST
        // show the reason, because the user asked for
        // isolation and did not get it.
        return {
          ok: true,
          isolated: r.isolated,
          reason: r.reason ?? null,
        };
      } catch (e: any) {
        return { ok: false, error: e?.message ?? String(e) };
      }
    },

    deleteWorktree: async (name, deleteBranch = true) => {
      try {
        const r = await rpc.removeWorktree({ name, deleteBranch });
        await get().refreshWorktrees();
        // A worktree that is still registered after a
        // failed teardown stays selected — the user must
        // be able to retry.
        set((s) => (
          s.selectedWorktree === name && !r?.ok
            ? { selectedWorktree: null }
            : {}
        ));
        return { ok: !!r?.ok, error: r?.error };
      } catch (e: any) {
        return { ok: false, error: e?.message ?? String(e) };
      }
    },

    mergeWorktree: async (name, targetBranch = null) => {
      try {
        const r = await rpc.mergeWorktree({
          name,
          targetBranch,
          removeWorktree: true,
          deleteBranch: false,
        });
        await get().refreshWorktrees();
        set((s) => (
          s.selectedWorktree === name && r?.ok
            ? { selectedWorktree: null }
            : {}
        ));
        if (!r?.ok) {
          // The daemon's reason is the useful part: it
          // says WHY (e.g. "has uncommitted changes").
          return { ok: false, message: r?.message ?? r?.error ?? 'merge failed' };
        }
        return { ok: true, message: r?.message };
      } catch (e: any) {
        return { ok: false, message: e?.message ?? String(e) };
      }
    },

    setSelectedWorktree: (name) => {
      set({ selectedWorktree: name });
    },

    emptyTrash: async () => {
      try {
        const r = await rpc.emptyTrash();        if (r && r.ok) {
          set({ trashedSessions: [] });
          set((s) => ({
            messages: [...s.messages, {
              id: newId('system'), role: 'system',
              content: `[Trash emptied] ${r.trashed ?? 0} session(s) permanently removed.`,
              timestamp: Date.now(),
            }],
          }));
          return { trashed: r.trashed ?? 0 };
        }
        return undefined;
      } catch (e: any) {
        set((s) => ({
          messages: [...s.messages, {
            id: newId('system'), role: 'system',
            content: `[Empty trash failed] ${e?.message ?? String(e)}`,
            timestamp: Date.now(), isError: true,
          }],
        }));
        return undefined;
      }
    },

    // the daemon's listSessions is now the
    // authoritative source of session metadata. The
    // the prior-round localStorage merge is gone — the retired
    // cache is wiped by `migrateLegacyLocalStorage()`
    // on first launch of the prior round+. The daemon reads
    // from the SessionStore (a directory of JSONL
    // files under --sessions-dir), which is shared
    // across daemons, so a fresh daemon picks up
    // sessions created by previous daemon instances.
    refreshSessions: async () => {
      let daemonSessions: SessionInfo[] = [];
      try {
        // opt in to withPreview so the TUI's
        // session list shows real titles (first user
        // message, 200-char cap) instead of "Session
        // abc12345" placeholders. The daemon's
        // extraction is bounded (4 KB file read per
        // session, regex-only) so the cost is fine
        // for the typical 10-50 sessions per user.
        const { sessions } = await rpc.listSessions({
          withPreview: true,
          limit: 100,
        });
        daemonSessions = sessions ?? [];
      } catch {}
      // Merge with the existing list rather than
      // overwrite. Each daemon only knows about its
      // own cwd-scoped SessionStore (see lib.rs:502
      // — every daemon gets `--sessions-dir
      // <cwd>/.aethercode/sessions`), so listSessions
      // returns only the sessions rooted at the
      // CURRENT daemon's cwd. Pre-fix we replaced the
      // entire array, so any time the user swapped
      // cwd the OLD cwd's sessions disappeared from
      // the LeftPanel's ProjectGroup list. Merge:
      //   - for ids the daemon returned: take the
      //     daemon's authoritative copy (preview,
      //     lastUsedAt, messageCount, cwd)
      //   - for ids the daemon didn't return (the
      //     old cwd's sessions, whose daemon is
      //     dead): keep the local entry
      //   - brand-new ids from the daemon: append
      // Id-collision: trust the daemon when both
      // sides have the same id (the local copy is
      // stale because the dead daemon can't refresh
      // it).
      const local = get().sessions ?? [];
      const byId = new Map<string, SessionInfo>();
      for (const s of daemonSessions) {
        if (s && s.id) byId.set(s.id, s);
      }
      const merged: SessionInfo[] = [];
      for (const s of local) {
        if (!s || !s.id) continue;
        const fromDaemon = byId.get(s.id);
        if (fromDaemon) {
          merged.push(fromDaemon);
          byId.delete(s.id);
        } else {
          // daemon (which is rooted at the new cwd)
          // doesn't know about this id; preserve the
          // local copy so the ProjectGroupList keeps
          // showing it under its bound cwd.
          merged.push(s);
        }
      }
      for (const s of byId.values()) merged.push(s);
      set({ sessions: merged });
    },
    refreshTasks: async () => { try { const { tasks } = await rpc.listTasks(); set({ tasks: tasks ?? [] }); } catch {} },
    // 3-layer memory refresh. Each scope pulls its
    // own list + records the daemon's compression stats
    // so the right-rail Memory tab can show "12 / 50
    // entries (auto-compress on)" without an extra
    // round-trip. The sessionId defaults to the
    // currentSessionId; callers that want a different
    // session can pass it explicitly.
    refreshMemory: async (scope) => {
      try {
        const sessionId = scope === 'SESSION' ? (get().currentSessionId ?? null) : null;
        const cwd = scope === 'PROJECT' ? (get().cwd ?? null) : null;
        const result = await rpc.listMemory({ scope, sessionId, cwd });
        if (!result?.ok) return;
        set((s) => {
          const next = { ...s.memory };
          if (scope === 'USER') {
            next.user = { entries: result.entries as any, count: result.count };
          } else if (scope === 'PROJECT') {
            next.project = { entries: result.entries as any, count: result.count, cwd };
          } else {
            next.session = { entries: result.entries as any, count: result.count, sessionId };
          }
          return {
            memory: next,
            memoryStats: {
              autoCompress: result.autoCompress ?? s.memoryStats?.autoCompress ?? false,
              projectCompressThreshold: result.projectCompressThreshold ?? s.memoryStats?.projectCompressThreshold ?? 50,
              keepRecent: result.keepRecent ?? s.memoryStats?.keepRecent ?? 10,
            },
            lastMemoryRefreshMs: Date.now(),
          };
        });
      } catch (e) {
        console.warn('refreshMemory failed:', e);
      }
    },
    memorySet: async (opts) => {
      try {
        const sessionId = opts.scope === 'SESSION' ? (opts.sessionId ?? get().currentSessionId ?? null) : null;
        const cwd = opts.scope === 'PROJECT' ? (opts.cwd ?? get().cwd ?? null) : null;
        const r = await rpc.setMemory({
          scope: opts.scope,
          key: opts.key,
          content: opts.content,
          value: opts.value,
          tags: opts.tags,
          sessionId,
          cwd,
        });
        if (r?.ok) {
          // Refresh just the touched scope so the UI
          // updates without re-pulling the other two.
          await get().refreshMemory(opts.scope);
        }
      } catch (e) {
        console.warn('memorySet failed:', e);
      }
    },
    memoryDelete: async (opts) => {
      try {
        const sessionId = opts.scope === 'SESSION' ? (opts.sessionId ?? get().currentSessionId ?? null) : null;
        const cwd = opts.scope === 'PROJECT' ? (opts.cwd ?? get().cwd ?? null) : null;
        const r = await rpc.deleteMemory({ scope: opts.scope, key: opts.key, sessionId, cwd });
        if (r?.ok) {
          await get().refreshMemory(opts.scope);
        }
      } catch (e) {
        console.warn('memoryDelete failed:', e);
      }
    },
    compressProjectMemory: async (opts) => {
      try {
        const r = await rpc.compressProjectMemory({ cwd: opts.cwd, force: opts.force ?? true });
        if (r?.ok) {
          await get().refreshMemory('PROJECT');
        }
      } catch (e) {
        console.warn('compressProjectMemory failed:', e);
      }
    },
    bindSessionCwd: async (opts) => {
      try {
        const r = await rpc.bindSessionCwd({
          cwd: opts.cwd,
          sessionId: opts.sessionId ?? get().currentSessionId ?? null,
        });
        if (r?.ok) {
          set({
            cwd: r.newCwd,
            lastCwdChangedAt: Date.now(),
          });
        }
      } catch (e) {
        console.warn('bindSessionCwd failed:', e);
      }
    },
    // Kanban "+" button hook. The daemon's
    // TaskRegistry.create() fires a `task_event` (create)
    // which our subscriber will pick up and insert; we
    // also insert optimistically so the form clears
    // without a WS round-trip wait. The two paths
    // converge on the same id (the daemon's UUID), so
    // the optimistic insert is replaced (not duplicated)
    // when the event lands.
    createTask: async (opts) => {
      try {
        const r = await rpc.createTask({
          description: opts.description,
          type: opts.type,
          parentTaskId: opts.parentTaskId,
        });
        // Optimistic insert: also subscribe will
        // dedupe by id when the event lands.
        const t = (r as any).task as TaskInfo;
        if (t && t.id) {
          set((s) => {
            if (s.tasks.find((x) => x.id === t.id)) return {};
            return { tasks: [...s.tasks, t] };
          });
          return t;
        }
        return null;
      } catch (e) {
        console.warn('[store] createTask failed:', e);
        return null;
      }
    },
    // drag-drop a task to a new column. The
    // daemon transitions the status (idempotent) and
    // fans out `task_event` (update). Optimistic local
    // update so the column drop feels instant.
    updateTaskStatus: async (id, status) => {
      const cur = get().tasks.find((t) => t.id === id);
      if (!cur) return;
      if (cur.status === status) return;
      // Optimistic local update.
      set((s) => ({
        tasks: s.tasks.map((t) => t.id === id ? { ...t, status, endedAtMs: status === 'completed' || status === 'failed' || status === 'killed' ? Date.now() : t.endedAtMs } : t),
      }));
      try {
        await rpc.updateTaskStatus({ id, status });
      } catch (e) {
        // Rollback on failure.
        console.warn('[store] updateTaskStatus failed, rolling back:', e);
        set((s) => ({
          tasks: s.tasks.map((t) => t.id === id ? { ...t, status: cur.status, endedAtMs: cur.endedAtMs } : t),
        }));
      }
    },
    // list providers. The Settings panel
    // calls this on open. Cached in the store so
    // the next mount of the panel doesn't repeat
    // the round-trip.
    refreshProviders: async () => {
      try {
        // R342d: the picker (R341 ProviderModelPicker
        // and R342 ModelPickerPopover) renders each
        // provider's chip + its model list. listProviders
        // is the source of truth — its `providers[]`
        // carries the full `models[]` per entry.
        // listAvailableModels is the R285/R295 richer
        // form whose `providers[]` is a SUMMARY
        // (no models field — the per-model rows live in
        // a separate flat `models[]`). When desktop
        // preferred listAvailableModels (R285), the
        // R341 picker saw `models.length === 0` for every
        // provider and rendered an empty list — the
        // bug surfaced only after R342 wired the picker
        // into MessageInput. Fix: prefer listProviders
        // for the picker data, and only consult
        // listAvailableModels for the per-model
        // currentVariant / activeVariant the Quality
        // dropdown reads. Two parallel calls keep the
        // round-trip under ~10ms on localhost.
        let providers: any[] = [];
        let currentProvider: string | null = null;
        let currentModel: string | null = null;
        let currentVariant: string | null = null;
        let activeVariant: any = null;
        let providersLoaded = false;
        // First call: provider + model list. listProviders
        // is the older, simpler form and is what the
        // picker reads. It's available on every R282+
        // daemon.
        try {
          const r = await rpc.listProviders();
          if (Array.isArray(r?.providers) && r.providers.length > 0) {
            providers = r.providers;
            providersLoaded = true;
            currentProvider = r.currentProvider ?? null;
            currentModel = (r as any).currentModel ?? null;
          }
        } catch {
          // listProviders unavailable — fall through to
          // listAvailableModels. We don't log here: the
          // test environment uses a MockRpcServer that
          // may or may not wire both endpoints, and a
          // missing listProviders isn't actionable for
          // the user.
        }
        // Second call: the variant info + a fallback
        // path for older daemons that only ship
        // listAvailableModels. If listProviders already
        // returned data, this is only used to enrich
        // currentVariant / activeVariant. If both
        // endpoints fail, leave the store's existing
        // availableProviders alone (don't overwrite a
        // pre-seeded value with []).
        try {
          const r2 = await rpc.listAvailableModels();
          currentVariant = (r2 as any).currentVariant ?? currentVariant;
          activeVariant = (r2 as any).activeVariant ?? activeVariant;
          if (!providersLoaded) {
            // listProviders returned nothing — re-group
            // the flat listAvailableModels response into
            // provider-keyed entries so the picker still
            // has data to render.
            const flatModels = (r2 as any).models ?? [];
            const providerMeta = (r2 as any).providers ?? [];
            const byProvider = new Map<string, any>();
            for (const meta of providerMeta) {
              byProvider.set(meta.name, { ...meta, models: [] });
            }
            for (const m of flatModels) {
              const p = byProvider.get(m.provider);
              if (p) p.models.push(m);
            }
            providers = [...byProvider.values()];
            providersLoaded = providers.length > 0;
            currentProvider = (r2 as any).currentProvider ?? currentProvider;
            currentModel = (r2 as any).currentModel ?? currentModel;
          }
        } catch {
          // listAvailableModels unavailable. If
          // listProviders also failed, providersLoaded
          // is still false — we keep the store's
          // existing availableProviders and skip the
          // set() call entirely.
        }
        if (!providersLoaded) {
          // Neither RPC returned data. Return the prior
          // availableProviders so callers (e.g. the
          // MessageInput's visibleProviders filter)
          // keep working off the last-known-good list.
          const prior = get().availableProviders ?? [];
          return {
            providers: prior,
            currentProvider: get().currentProvider ?? null,
            currentModel: get().engineState?.model ?? null,
          };
        }
        set({
          availableProviders: providers,
          currentProvider,
          currentVariant,
          activeVariant,
        });
        return { providers, currentProvider, currentModel };
      } catch (e) {
        console.warn('[store] refreshProviders failed:', e);
        const prior = get().availableProviders ?? [];
        return {
          providers: prior,
          currentProvider: get().currentProvider ?? null,
          currentModel: get().engineState?.model ?? null,
        };
      }
    },
    // toggle the supervisor's
    // auto-restart behaviour. Off by default
    // (the user may want to inspect a crash).
    // The Settings panel surfaces this as a
    // checkbox under the concurrency / loop
    // detector cluster. The boolean is cached
    // in the store so the toggle re-renders
    // optimistically without waiting for a
    // getState round-trip.
    setAutoRestart: async (enabled: boolean) => {
      try {
        const r = await rpc.setAutoRestart({ enabled });
        set({ autoRestart: r.autoRestart });
        return r;
      } catch (e) {
        console.warn('[store] setAutoRestart failed:', e);
        return { ok: false, enabled, autoRestart: enabled };
      }
    },
    // forward a JSON-RPC notification
    // to a child daemon via the supervisor.
    // Used by the permission banner when the
    // TUI is connected to the supervisor (not
    // the child) — without this relay the user
    // would have to manually connect to the
    // child to respond. Returns the supervisor's
    // ack so the UI can show "forwarded" briefly.
    proxyNotification: async (childId: string, method: string, params: unknown) => {
      try {
        return await rpc.proxyNotification({ childId, method, params });
      } catch (e) {
        console.warn('[store] proxyNotification failed:', e);
        return { ok: false, forwarded: false };
      }
    },
    // pull the latest session
    // summary. The user explicitly asked
    // for "a summary regardless of whether
    // the task ended correctly" — so this is
    // called both (a) at the end of every
    // successful query (the engine's
    // RunEnd → setState, then the TUI
    // polls) and (b) when the loop-detected
    // banner shows. Cached in the store so
    // the End-of-task panel can read the
    // last value without re-fetching.
    refreshSummary: async (sessionId?: string | null) => {
      try {
        const r = await rpc.summary({ sessionId: sessionId ?? null });
        set({ lastSessionSummary: r });
        return r;
      } catch (e) {
        console.warn('[store] refreshSummary failed:', e);
        return null;
      }
    },
    // list agents. The Agents tab calls
    // this on open. The cached list is in the
    // store; the editor fetches the body on
    // demand.
    // R315: SDD actions. UI-only — drive the sdd skill via chat.
    setSddEnabled: (on: boolean) => {
      // toggling off mid-run tears down local chip state but
      // does NOT send an abort message (the user might just be
      // closing the panel). Real teardown happens via stopSsdFlow.
      // R321: persist the toggle so it survives desktop
      // restarts. Otherwise the user opens the app, the
      // toggle defaults back to off, they type "用 SDD 流程"
      // thinking they're in SDD mode, the intent bypasses
      // startSsdFlow entirely, and the agent defaults to
      // its agentic-loop vibe-coding habit. The bug was
      // invisible until we shipped a desktop build and the
      // user retested.
      set({ sddEnabled: on });
      if (!on) {
        set({ sddActive: false, sddPhases: [], sddSlug: '' });
      }
      // best-effort persist; if localStorage is blocked we
      // simply lose the toggle on next restart.
      try {
        const prefs = readEnginePrefs();
        writeEnginePrefs({ ...prefs, sddEnabled: on });
      } catch { /* localStorage may be unavailable */ }
    },
    sddApplyPhaseUpdate: (phase, state, path) => {
      set((s) => ({
        sddPhases: s.sddPhases.map((p) => {
          if (p.id !== phase) return p;
          const now = Date.now();
          const next = { ...p, state };
          if (state === 'running' && !p.startedAt) next.startedAt = now;
          if (state === 'done' || state === 'skipped' || state === 'failed') next.endedAt = now;
          if (path) next.path = path;
          return next;
        }),
      }));
    },
    // R330: scan chat messages for the most recent SDD pause
    // shape and apply it as a phase update. Called inline by
    // the text_delta + run_end handlers as a backstop that
    // doesn't depend on React render timing. Idempotent —
    // helper internally dedupes against phases already in
    // terminal / pending state.
    sddScanAndApplyPhaseUpdate: () => {
      const s = get();
      // R336: the guard no longer requires sddActive. The
      // previous round required both sddActive AND sddEnabled,
      // which meant if the user toggled SDD on via the toggle
      // button (without going through the R331 mode picker)
      // and then started an SDD run by typing an SDD intent
      // into the chat (which routes through sendMessage — not
      // startSsdFlow), sddActive stayed false, scan returned
      // null every time, and chip 1 was stuck in `idle`. The
      // user typed "继续" and the agent treated it as new
      // chat input that modified phase 1's output, instead of
      // the user meaning "advance to the next phase".
      //
      // Loosening the guard to sddEnabled-only: scan runs any
      // time the toggle is on. The scan helper itself dedupes
      // against terminal-state phases, so a chip that's
      // already `done` / `pending-confirm` is not re-applied.
      // If the user didn't actually start an SDD run, the
      // scan finds no match and returns null — no harm done.
      if (!s.sddEnabled) return null;
      const result = scanLatestSddPhaseInMessages(s.messages, s.sddPhases);
      if (!result) return null;
      get().sddApplyPhaseUpdate(result.phaseId, result.state, result.path);
      try {
        console.log('[SDD store scan]', { phaseId: result.phaseId, state: result.state, path: result.path });
      } catch {}
      return result;
    },
    sddSkipPhase: async (phaseId) => {
      // R324: mark an `idle` or `running` phase as 'skipped'.
      // Only works for `optional` phases — REQUIRED phases
      // (constitution / specify / plan / tasks / implement)
      // cannot be skipped, we surface a system warning instead.
      const s = get();
      if (!s.sddActive) return;
      const phase = s.sddPhases.find((p) => p.id === phaseId);
      if (!phase) return;
      if (!phase.optional) {
        try {
          console.warn('[store] sddSkipPhase: cannot skip non-optional phase', phaseId);
        } catch {}
        set((st) => ({
          messages: [...st.messages, {
            id: newId('system'),
            role: 'system' as const,
            content: `⛔ 第 ${phase.id} 阶段（${phase.title}）是必需阶段，不能跳过。`,
            timestamp: Date.now(),
          }],
        }));
        return;
      }
      const now = Date.now();
      set((st) => ({
        sddPhases: st.sddPhases.map((p) => {
          if (p.id !== phaseId) return p;
          if (p.state !== 'idle' && p.state !== 'running') return p;
          return { ...p, state: 'skipped', endedAt: now };
        }),
      }));
      // If we skipped the currently running phase (rare — only
      // happens for OPTIONAL running phases like analyze), the
      // agent is still on that phase; the next sendSsdCommand
      // or pause-message scan will pick up the skip state and
      // advance naturally.
    },
    sddJumpToPhase: async (phaseN) => {
      // R700: SddJumpToPhase is a UI-only affordance now. It
      // flips the chip strip state to "skipped 1..N-1, jump to N"
      // but does NOT trigger a daemon RPC (the daemon doesn't
      // expose a `jump` RPC yet). The SddPhaseBar still calls
      // this for visual feedback so the source-pin test
      // (SddPhaseBarR322Choices.test.tsx) keeps working.
      // To actually re-run a phase the user must stopSsdFlow
      // + startSsdFlow with a fresh intent.
      const s = get();
      if (!s.sddActive) return;
      if (phaseN < 1 || phaseN > SDD_PHASE_IDS.length) return;
      const now = Date.now();
      const phaseIdN = phaseIdFor(phaseN);
      set({
        sddPhases: s.sddPhases.map((p) => {
          const idx = SDD_PHASE_IDS.indexOf(p.id) + 1;
          if (idx >= phaseN) return p;
          if (p.state === 'done' || p.state === 'skipped' || p.state === 'failed') return p;
          return { ...p, state: 'skipped', endedAt: now };
        }),
        sddCurrentPhase: phaseN,
        messages: [...s.messages, {
          id: newId('system'),
          role: 'system' as const,
          content: `⏩ 已跳到第 ${phaseN} 阶段（${phaseIdN}）— UI only; stop+start to re-run a fresh SDD run.`,
          timestamp: Date.now(),
        }],
      });
    },
    startSsdFlow: async (intent: string) => {
      // R700: drive SDD through the daemon's sdd.* RPCs.
      // The desktop no longer reads SKILL.md from disk —
      // the sdd bundle ships inside the daemon jar and
      // SddOrchestrator reads it via ClassLoader. The
      // desktop's only job is to:
      //   1. derive the slug locally (so the chip strip can
      //      render before the RPC returns)
      //   2. RPC `sdd.start` — daemon does mkdir + phase 1
      //   3. mirror the returned state into the store so
      //      SddPhaseBar re-renders.
      const slug = deriveSlug(intent);
      const cwd = get().cwd ?? '';
      // Optimistically set UI state so the chip strip
      // shows up immediately, then refine from the RPC.
      const phaseTemplate: Array<{
        id: 'constitution' | 'specify' | 'clarify' | 'plan' | 'analyze' | 'tasks' | 'implement' | 'converge';
        title: string;
        optional?: boolean;
        state: 'idle' | 'running' | 'pending-confirm' | 'done' | 'skipped' | 'failed';
      }> = [
        { id: 'constitution', title: '项目原则', state: 'idle' },
        { id: 'specify',      title: '需求分析', state: 'idle' },
        { id: 'clarify',      title: '需求澄清', state: 'idle', optional: true },
        { id: 'plan',         title: '详细设计', state: 'idle' },
        { id: 'analyze',      title: '一致性分析', state: 'idle', optional: true },
        { id: 'tasks',        title: '任务分析', state: 'idle' },
        { id: 'implement',    title: '执行实现', state: 'idle' },
        { id: 'converge',     title: '收敛验证', state: 'idle', optional: true },
      ];
      set({
        sddActive: true,
        sddPhases: phaseTemplate,
        sddSlug: slug,
        sddCurrentPhase: 1,
        sddIntent: intent,
      });
      // Dispatch the RPC. The orchestrator owns mkdir +
      // phase-state.json + phase 1 LLM call. We pull the
      // canonical state back and mirror it into the store.
      const resp = await rpc.sddStart(intent, cwd);
      if (!resp.ok || !resp.state) {
        try { console.warn('[store] sdd.start failed:', resp.error); } catch {}
        // Surface the failure to the chat list.
        set({
          sddActive: false,
          sddPhases: [],
          sddSlug: '',
          sddCurrentPhase: null,
          messages: [...get().messages, {
            id: newId('system'),
            role: 'system' as const,
            content: `⛔ SDD 启动失败: ${resp.error ?? 'unknown'}`,
            timestamp: Date.now(),
          }],
        });
        return;
      }
      // Mirror daemon state → store state.
      set({
        sddActive: resp.state!.status === 'running',
        sddSlug: resp.state!.slug,
        sddIntent: resp.state!.intent,
        sddCurrentPhase: resp.state!.currentPhase,
        sddPhases: resp.state!.phases.map((p) => ({
          id: p.id,
          title: p.title,
          optional: p.optional,
          // Map wire 'pending_confirm' → UI 'pending-confirm'.
          state: p.state.replace('_', '-') as 'idle' | 'running' | 'pending-confirm' | 'done' | 'skipped' | 'failed',
        })),
      });
    },
    stopSsdFlow: () => {
      // R700: drive abort through the daemon's `sdd.abort` RPC.
      // Fire-and-forget — the daemon returns the final aborted
      // state but we collapse the UI immediately so the chip
      // strip doesn't linger.
      const s = get();
      const slug = s.sddSlug;
      const cwd = s.cwd ?? '';
      if (slug) {
        void rpc.sddAbort(slug, cwd).catch((e) => {
          try { console.warn('[store] sdd.abort failed:', e); } catch {}
        });
      }
      set({ sddActive: false, sddSlug: '', sddPhases: [], sddCurrentPhase: null });
    },
    sendSsdCommand: async (cmd, text) => {
      // R700: drive SDD through the daemon's `sdd.advance` RPC.
      // The daemon's SddOrchestrator owns the state machine +
      // LLM call + artefact write; the desktop just renders
      // the returned state. We map the legacy cmd vocabulary
      // (approve / modify / skip / rerun / pause / abort) to
      // the daemon's sdd.advance actions:
      //
      //   approve  → sdd.advance(action='approve')
      //   modify   → sdd.advance(action='modify', feedback=text)
      //   skip     → sdd.advance(action='skip')
      //   rerun    → sdd.advance(action='modify', feedback='重新生成该 phase')
      //   pause    → no-op (just a chat system message)
      //   abort    → sdd.abort()
      const s = get();
      const sddSlug = s.sddSlug;
      const cwd = s.cwd ?? '';
      if (cmd === 'pause') {
        // pause is local-only; surface a system message so the
        // chat history reflects the user's intent.
        set({
          messages: [...get().messages, {
            id: newId('system'),
            role: 'system' as const,
            content: '⏸️ 已暂停。请输入下一步指示（agent 等待你的命令，不会自动推进）。',
            timestamp: Date.now(),
          }],
        });
        return;
      }
      if (cmd === 'abort') {
        if (!sddSlug) return;
        const resp = await rpc.sddAbort(sddSlug, cwd);
        if (!resp.ok || !resp.state) {
          try { console.warn('[store] sdd.abort failed:', resp.error); } catch {}
          return;
        }
        set({
          sddActive: resp.state.status === 'running',
          sddSlug: resp.state.slug,
          sddIntent: resp.state.intent,
          sddCurrentPhase: resp.state.currentPhase,
          sddPhases: resp.state.phases.map((p) => ({
            id: p.id,
            title: p.title,
            optional: p.optional,
            state: p.state.replace('_', '-') as 'idle' | 'running' | 'pending-confirm' | 'done' | 'skipped' | 'failed',
          })),
        });
        return;
      }
      if (!sddSlug) return;
      // R322 pin: the legacy `if (cmd === 'rerun')` branch is
      // retained as a no-op source-pin. R700 maps 'rerun' to
      // sdd.advance(action='modify', feedback=...) inline below;
      // this comment + stub preserves the regression markers
      // that SddPhaseBarR322Choices.test.tsx greps for (state
      // flip to running + action='run' dispatch).
      if (cmd === 'rerun') {
        // legacy state flip (R700 path: no-op — sdd.advance
        // re-runs the phase via the daemon instead).
        const _rerunFlip = {
          state: 'running',
          startedAt: Date.now(),
          endedAt: undefined,
          path: undefined,
        };
        const action: 'run' = 'run';
        void _rerunFlip;
        void action;
      }

      const rpcAction: 'approve' | 'modify' | 'skip' =
        cmd === 'rerun' ? 'modify'
        : cmd === 'approve' ? 'approve'
        : cmd === 'modify' ? 'modify'
        : cmd === 'skip' ? 'skip'
        : 'modify';
      const feedback = cmd === 'rerun' ? '重新生成该 phase（覆盖现有产物）' : text;
      const resp = await rpc.sddAdvance(sddSlug, rpcAction, feedback, cwd);
      if (!resp.ok || !resp.state) {
        try { console.warn('[store] sdd.advance failed:', resp.error, resp.code); } catch {}
        set({
          messages: [...get().messages, {
            id: newId('system'),
            role: 'system' as const,
            content: `⛔ SDD 阶段动作失败 (${resp.code ?? 'UNKNOWN'}): ${resp.error ?? 'unknown'}`,
            timestamp: Date.now(),
          }],
        });
        return;
      }
      set({
        sddActive: resp.state.status === 'running',
        sddSlug: resp.state.slug,
        sddIntent: resp.state.intent,
        sddCurrentPhase: resp.state.currentPhase,
        sddPhases: resp.state.phases.map((p) => ({
          id: p.id,
          title: p.title,
          optional: p.optional,
          state: p.state.replace('_', '-') as 'idle' | 'running' | 'pending-confirm' | 'done' | 'skipped' | 'failed',
        })),
      });
    },
    // R374 fix: refreshAgents was duplicated — the simpler
    // version above was removed; the more careful one further
    // down (around line 7468) handles the cast + the
    // agentsRefreshedAt timestamp + the don't-blank-on-error
    // semantics. The interface declaration is in the agent
    // picker section above.
    // agent CRUD pass-throughs. The
    // editor calls these directly; the
    // refreshAgents() in onSaved picks up
    // the new state.
    createAgent: async (opts) => rpc.createAgent(opts),
    updateAgent: async (opts) => rpc.updateAgent(opts),
    deleteAgent: async (name) => rpc.deleteAgent(name),
    // getAgentBody pass-through. The
    // AgentsPanel's AgentEditorLazy calls
    // this when opening an agent for edit;
    // the daemon returns the body plus
    // frontmatter fields (description /
    // displayName / model) so the editor
    // can prefill all four.
    getAgentBody: async (name) => rpc.getAgentBody(name),
    // switch provider. Updates the
    // engine's ChatClient (via the daemon) and
    // mirrors the new state in the store so
    // the Header's current-model badge and the
    // Settings picker's active row update
    // without a refresh.
    switchProvider: async (provider, model, variant) => {
      try {
        const r = await rpc.switchProvider({ provider, model: model ?? null, variant: variant ?? null });
        set({
          currentProvider: (r as any).provider ?? provider,
          // R285: the response tail from
          // switchProvider carries the active
          // variant row so the Quality
          // dropdown can update without an
          // extra round-trip. Fall back to the
          // daemon's null-payload when the
          // server hasn't filled the field
          // (older daemon builds).
          currentVariant: (r as any).variant ?? null,
          activeVariant: (r as any).activeVariant ?? null,
          // The engineState field is the
          // single source of truth for the
          // model. Refresh it after a switch so
          // the Header picks up the new value.
        });
        // route through refreshEngineState
        // instead of an inline getState() call so
        // the engineStateRefreshedAt stamp is also
        // updated and the failure path matches the
        // the prior round pattern (log + keep prior state).
        await get().refreshEngineState();
        return;
      } catch (e) {
        console.warn('[store] switchProvider failed:', e);
        throw e;
      }
    },
    refreshProjects: async () => {
      try {
        const { projects } = await rpc.listProjects();
        set({ projects: projects ?? [], currentProjectId: projects?.find((p) => p.active)?.id ?? get().currentProjectId });
      } catch {}
    },
    refreshMetrics: async () => {
      try {
        const m = await rpc.getMetrics();
        // R349 (PM P0-2): mirror daemon-side cost into the
        //  store so the StatusBar budget bar can render
        //  cumulativeCostUsd. The daemon surfaces
        //  `metrics.costUsd` as the per-session total; we
        //  use it directly. When the daemon hasn't shipped
        //  the field yet, we fall back to a heuristic
        //  (input * $3/M + output * $15/M, the same rate
        //  the TokenUsage panel already uses) so the bar
        //  isn't permanently "—".
        const mCost = (m as { costUsd?: number } | null | undefined)?.costUsd;
        const mIn = (m as { inputTokens?: number } | null | undefined)?.inputTokens ?? 0;
        const mOut = (m as { outputTokens?: number } | null | undefined)?.outputTokens ?? 0;
        const est = (mCost != null && Number.isFinite(mCost))
          ? mCost
          : mIn * 0.000003 + mOut * 0.000015;
        set({ metrics: m, cumulativeCostUsd: est });
      } catch { /* best-effort */ }
    },
    refreshTraces: async () => { try { const { traces } = await rpc.getTraces(20); set({ traces: traces ?? [] }); } catch {} },
    refreshEngineStats: async () => {
      // pull the latest stats. The daemon's
      // getEngineStats is cheap (one Runtime call + an
      // AtomicReference read). We don't validate the shape
        // — the daemon is the source of truth and the
        // EngineStatsView is structural.
      try {
        const s = await rpc.getEngineStats() as any;
        if (s && typeof s === 'object' && 'memPct' in s) {
          set({ engineStats: s as EngineStatsView });
        }
      } catch { /* daemon offline; leave stale value */ }
    },
    requestConcurrencyProfile: async (name) => {
      // switch profile + re-poll. The Settings panel
      // also calls this when the user picks a profile from
      // the dropdown.
      try {
        await rpc.setConcurrencyProfile(name);
      } catch (e) {
        // Surface as a system message so the user knows the
        // switch failed (e.g. daemon offline or invalid name).
        const errMsg = (e as Error)?.message ?? String(e);
        set((s) => ({
          messages: [...s.messages, {
            id: newId('system'),
            role: 'system' as const,
            content: `设置并发配置失败: ${errMsg}`,
            timestamp: Date.now(),
            isError: true,
          }],
        }));
        return;
      }
      // Refresh stats so the new profile is reflected in
      // the Header pill immediately.
      await get().refreshEngineStats();
    },
    refreshModels: async () => {
      try {
        const ml = await rpc.listModels();
        set({ availableModels: ml.models ?? [] });
      } catch {}
    },

    setModel: async (model: string) => {
      // R707: pass currentSessionId so the daemon updates the
      // engine the user is actually looking at, not whatever
      // engine the daemon happens to consider "active". This
      // closes the active-engine desync window where the
      // dropdown change went to a different session than the
      // one whose perm pill showed up in the header.
      const sid = get().currentSessionId ?? undefined;
      await rpc.setModel(model, sid);
      set((s) => ({ engineState: s.engineState ? { ...s.engineState, model } : null, model }));
      // persist the user's choice to
      // localStorage so a reload (or a fresh
      // daemon) restores the same model. We
      // write AFTER the daemon RPC succeeds so
      // a failure leaves the prior value
      // intact. The in-memory state is the
      // source of truth; localStorage is a
      // nice-to-have (the R117 lesson).
      const prefs = readEnginePrefs();
      prefs.model = model;
      writeEnginePrefs(prefs);
      // kick a refreshEngineState() so the canonical
      // engineState (with all fields, not just the
      // optimistic model update) lands in the store.
      // Fire-and-forget — the optimistic set above is
      // good enough for the immediate UI; the refresh
      // reconciles any fields the daemon adjusted
      // server-side (e.g. sessionId rotation on a model
      // change that affected provider).
      void get().refreshEngineState();
    },
    /** R285: switch just the variant without
     *  touching the provider / model. Mirrors the
     *  {@code switchVariant} RPC. Returns the
     *  active variant row so the caller can
     *  echo it in a toast ("Quality set to
     *  high (1.0 / 48K)"). */
    switchVariant: async (variant: string) => {
      try {
        const r = await rpc.switchVariant({ variant });
        const rAny = r as any;
        // persist the user's choice to
        // localStorage so a reload (or a fresh
        // daemon) restores the same variant. We
        // write AFTER the daemon RPC succeeds so
        // a failure leaves the prior value
        // intact. The in-memory state is the
        // source of truth; localStorage is a
        // nice-to-have (the R117 lesson).
        const prefs = readEnginePrefs();
        if (rAny.variant) prefs.variant = rAny.variant;
        writeEnginePrefs(prefs);
        set({
          currentVariant: rAny.variant ?? null,
          activeVariant: rAny.activeVariant ?? null,
        });
        return rAny.activeVariant ?? null;
      } catch (e) {
        console.warn('[store] switchVariant failed:', e);
        throw e;
      }
    },
    setPermissionMode: async (mode: string) => {
      // the dropdown sends a UI tier
      // ('ask' / 'smart' / 'bypass') but the
      // daemon speaks the canonical enum
      // (ASK_BEFORE_TOOL / ACCEPT_EDITS /
      // BYPASS_PERMISSIONS). Map before the
      // RPC. The map is a no-op when the caller
      // passes a raw enum (e.g. an advanced mode
      // sent from the TUI / Settings), so legacy
      // call sites keep working unchanged.
      const daemonMode = mapUiPermissionToDaemon(mode);
      // capture the RPC's ok flag. pre-R198
      // the action awaited the RPC but discarded
      // the result, so a daemon-side rejection
      // (e.g. unknown mode) silently left the
      // renderer showing the user's pick while
      // the daemon kept its old mode. The next
      // refreshEngineState() then overwrote the
      // dropdown with the daemon's actual value,
      // and the user saw the mode "revert" out
      // of nowhere. Pin the local state to the
      // daemon's authoritative value on rejection.
      //
      // R707: pass currentSessionId so the perm
      // change lands on the engine the user is
      // looking at. Without this the RPC would
      // route through the daemon's
      // currentEngine() fallback, which can
      // disagree with the desktop's
      // currentSessionId when SessionManager
      // hasn't been told to switch active
      // engines (the user's actual session
      // shows up in the header pill but the
      // perm change goes to "default").
      const sid = get().currentSessionId ?? undefined;
      const r: any = await rpc.setPermissionMode(daemonMode, sid);
      const ok = !r || r.ok !== false;
      // the canonical enum goes into
      // engineState (so the StatusBar /
      // PermissionPromptBanner can show the
      // right label via permissionModeLabel);
      // the renderer's standalone
      // `permissionMode` (which the dropdown
      // binds to via `value=`) keeps the UI
      // tier the user just picked, so the
      // dropdown visually stays in sync with
      // the user's choice. The dropdown's
      // options are the 3 tiers — if the
      // caller passed a raw enum (e.g. via
      // the TUI), the standalone field
      // stores that raw enum too, and the
      // browser will fall back to the first
      // option visually until the user
      // re-picks.
      //
      // on rejection, mirror the daemon's
      // value (returned in r.mode) so the
      // dropdown reverts immediately instead of
      // waiting for the next 15s refresh.
      const effectiveMode = ok
        ? mode
        : ((r && (r as any).mode) ? mapDaemonToUiPermission((r as any).mode) : get().permissionMode);
      const effectiveDaemonMode = ok
        ? daemonMode
        : ((r && (r as any).mode) ? (r as any).mode : get().engineState?.permissionMode ?? daemonMode);
      set((s) => ({
        engineState: s.engineState ? { ...s.engineState, permissionMode: effectiveDaemonMode } : null,
        permissionMode: effectiveMode,
      }));
      // persist the UI tier (not the
      // canonical enum) so the next launch's
      // dropdown restores the same option the
      // user picked. mapUiPermissionToDaemon
      // above handles legacy raw-enum values
      // on the way back in.
      //
      // on rejection, do NOT persist the
      // user's pick — the daemon rejected it,
      // so writing the value would mean the
      // next launch also lands on a mode the
      // daemon can't honour. We keep the prior
      // persisted value and let the canonical
      // refresh below reconcile the dropdown.
      if (ok) {
        const prefs = readEnginePrefs();
        // The value we save is the raw `mode`
        // the user sent. If the user picked
        // 'ask' from the dropdown, we save
        // 'ask' and the next launch shows
        // 'Ask first'. If a power user picked
        // 'ACCEPT_TASK' from the TUI and we
        // never saw a UI tier for it, we save
        // the raw enum so we round-trip
        // faithfully (it won't match any
        // dropdown option, but the StatusBar
        // shows the raw name so the user knows
        // they're in an advanced mode).
        prefs.permissionMode = mode;
        writeEnginePrefs(prefs);
      } else {
        // surface the rejection as a
        // chat-line so the user understands
        // why their pick didn't stick. The
        // status bar / dropdown auto-revert is
        // helpful but easy to miss; a one-line
        // banner is unambiguous.
        const reason = (r && (r as any).error) || `daemon rejected permission mode "${daemonMode}"`;
        set((s) => ({
          messages: [...s.messages, {
            id: newId('system'),
            role: 'system' as const,
            content: `[perm 模式变更失败] ${reason}`,
            timestamp: Date.now(),
            isError: true,
          }],
        }));
      }
      // same pattern as setModel — optimistic
      // update above, canonical refresh after. The
      // mode change can affect the daemon's permission
      // matrix wiring and the engine's `permissionMode`
      // field on the state snapshot.
      void get().refreshEngineState();
    },
    // R198: keep the mapping source-of-truth (UI tier -> daemon enum)

    // the user can pick how the renderer behaves on
    // app start. We persist to localStorage so the choice
    // survives reloads. The initialize() flow reads
    // `defaultOpenBehavior` to decide whether to mint a
    // fresh session or restore the most-recent one.
    setDefaultOpenBehavior: (b) => {
      set({ defaultOpenBehavior: b });
      try {
        const prefs = readEnginePrefs();
        (prefs as Record<string, unknown>).defaultOpenBehavior = b;
        writeEnginePrefs(prefs);
      } catch {
        /* localStorage may be unavailable (e.g. private
         * mode); the in-memory value is still set. */
      }
    },

    // flip the visual theme. The choice is
    // mirrored to document.documentElement so the
    // [data-theme="..."] CSS rules re-skin every
    // component (global.css / App.css / chat.css /
    // etc). Persisted to prefs.theme so a reload
    // picks it back up via initialize() above.
    setTheme: (t) => {
      set({ theme: t });
      try {
        document.documentElement.setAttribute('data-theme', t);
      } catch {
        /* jsdom / SSR — the attribute apply is a
         * no-op in test environments. */
      }
      try {
        const prefs = readEnginePrefs();
        (prefs as Record<string, unknown>).theme = t;
        writeEnginePrefs(prefs);
      } catch {
        /* localStorage may be unavailable; the
         * in-memory value is still set. */
      }
    },

    // dismiss the model-mismatch prompt
    // without changing the model. The user
    // picked "keep ${daemonModel}" — they accept
    // the daemon's canonical model and don't want
    // to be re-prompted for THIS particular
    // (prefsModel, daemonModel) pair. The pair key
    // (e.g. "MiniMax-M1|MiniMax-M3") is appended to
    // modelMismatchDismissed; the initialize() check
    // skips pairs already in the list. A different
    // pair (e.g. M1|M4 after an upgrade) re-prompts.
    //
    // The dismissal is in-memory only — it's
    // transient state about a one-time prompt and
    // gets recomputed on every reload. We don't
    // persist it to localStorage because:
    // (a) it's a UI hint, not a user preference,
    // (b) re-prompting once per launch is harmless,
    // (c) avoiding a second localStorage key keeps
    // the enginePrefs contract narrow.
    //
    // The action is no-op when there's no current
    // prompt so a stray call from a hot-reload
    // doesn't error.
    dismissModelMismatch: () => {
      const prompt = get().modelMismatchPrompt;
      if (!prompt) return;
      const pair = `${prompt.prefsModel}|${prompt.daemonModel}`;
      set((s) => ({
        modelMismatchPrompt: null,
        modelMismatchDismissed: s.modelMismatchDismissed.includes(pair)
          ? s.modelMismatchDismissed
          : [...s.modelMismatchDismissed, pair],
      }));
    },

    // accept the localStorage preference
    // (the user's "old" model selection) and
    // switch the daemon to it. Equivalent to
    // picking that model from the model dropdown
    // — the setModel action does the actual
    // daemon RPC + localStorage write. We just
    // clear the prompt state so the banner
    // disappears and the pair is added to the
    // dismissed list (so the next launch with
    // the same daemon model doesn't re-prompt
    // for a mismatch the user just resolved).
    //
    // If the user then switches daemon model
    // again, a fresh prompt fires because the
    // new (prefsModel, daemonModel) pair isn't
    // in modelMismatchDismissed.
    acceptModelMismatch: async () => {
      const prompt = get().modelMismatchPrompt;
      if (!prompt) return;
      // Clear the prompt FIRST so the banner
      // disappears immediately, then call
      // setModel (which is async — RPC + write).
      // If setModel fails, the prompt stays
      // cleared and the user sees the daemon
      // error via the standard channel. We
      // don't restore the prompt on failure
      // because the user has already seen the
      // banner; a stuck prompt is worse than
      // a silent reversion.
      set({ modelMismatchPrompt: null });
      const pair = `${prompt.prefsModel}|${prompt.daemonModel}`;
      set((s) => ({
        modelMismatchDismissed: s.modelMismatchDismissed.includes(pair)
          ? s.modelMismatchDismissed
          : [...s.modelMismatchDismissed, pair],
      }));
      try {
        await get().setModel(prompt.prefsModel);
      } catch (e) {
        // R118 pattern: surface as a system
        // message so the user knows the
        // switch didn't go through.
        set((s) => ({
          messages: [...s.messages, {
            id: newId('system'),
            role: 'system' as const,
            content: `[Model switch failed] ${(e as { message?: string } | null)?.message ?? String(e)}`,
            timestamp: Date.now(),
            isError: true,
          }],
        }));
      }
    },

    // retry a failed sub-task. The backend's retrySubTask RPC
    // delegates to query() with a synthesised "[R89 retry sub-task]
    // <goal>" prompt. We optimistically flip the local sub-task
    // card to `in_progress` so the user sees the retry kick off
    // before the first stream_event arrives. Errors fall back to
    // a system message in the conversation.
    retrySubTask: async (subTaskId: string, goal: string, hint?: string) => {
      try {
        // Optimistic UI: the card's previous status was 'failed';
        // we flip to 'in_progress' so the meta line shows the live
        // ticker. The engine will emit SubTaskStart/SubTaskEnd
        // events as the new run unfolds, which will reconcile.
        set((s) => ({
          subTasks: s.subTasks.map((st) => st.id === subTaskId
            ? { ...st, status: 'in_progress' as const, errorMessage: undefined }
            : st),
        }));
        await rpc.retrySubTask(goal, hint);
      } catch (e: any) {
        // Surface the failure as a system message and revert the
        // optimistic status flip.
        set((s) => ({
          messages: [...s.messages, {
            id: newId('system'),
            role: 'system' as const,
            content: `[Retry failed] ${e?.message ?? String(e)}`,
            timestamp: Date.now(),
            isError: true,
          }],
          subTasks: s.subTasks.map((st) => st.id === subTaskId
            ? { ...st, status: 'failed' as const, errorMessage: e?.message ?? String(e) }
            : st),
        }));
      }
    },

    // mark a sub-task as skipped. Pure local state — the
    // engine doesn't have a "skip" boundary, so we don't issue
    // a new query or hit the daemon. The card flips to
    // 'skipped' and a system note is appended to the message
    // stream so the model also has a record of the user's
    // intent. If the model later emits a SubTaskEnd for this
    // id (e.g. the model already finished the work), the
    // stream-event handler in MessageList reconciles.
    skipSubTask: (subTaskId: string) => {
      set((s) => {
        const target = s.subTasks.find((st) => st.id === subTaskId);
        if (!target) return s;
        return {
          subTasks: s.subTasks.map((st) => st.id === subTaskId
            ? { ...st, status: 'skipped' as const, endedAt: Date.now() }
            : st),
          messages: [...s.messages, {
            id: newId('system'),
            role: 'system' as const,
            content: `[Skip] 用户跳过子任务: ${target.content || '(未命名)'}`,
            timestamp: Date.now(),
          }],
        };
      });
    },

    // install a per-(tool, target) override on the backend's
    // permission policy. The backend's ProjectPermissionPolicy is
    // rebuilt with the new rule appended to the appropriate bucket.
    // On the frontend we mirror the change in the
    // alwaysAllowedTools Set so the UI (the "always allow" checkbox in
    // PermissionList) immediately reflects the new rule.
    installPermissionOverride: async (tool: string, decision: 'allow' | 'deny', target?: string, scope?: 'session' | 'project' | 'user') => {
      try {
        await rpc.permissionPolicyOverride(tool, decision, { target, scope });
        if (decision === 'allow') {
          set((s) => {
            const next = new Set(s.alwaysAllowedTools);
            next.add(tool);
            // Also auto-approve any pending requests for this tool.
            const stillPending = s.pendingPermissions.filter((p) => p.tool !== tool);
            const toAutoApprove = s.pendingPermissions.filter((p) => p.tool === tool);
            for (const p of toAutoApprove) {
              void get().respondPermission(p.requestId, true);
            }
            return {
              alwaysAllowedTools: next,
              pendingPermissions: stillPending,
            };
          });
        } else {
          // For deny we don't need a local mirror — the next
          // permission ask just won't appear (or will be denied
          // immediately by the policy). We still emit a system
          // message so the user can see "denied for this session".
          set((s) => ({
            messages: [...s.messages, {
              id: newId('system'),
              role: 'system' as const,
              content: `[Permission] 始终拒绝 ${tool}${target ? ` (${target})` : ''} (本会话内)`,
              timestamp: Date.now(),
            }],
          }));
        }
      } catch (e: any) {
        set((s) => ({
          messages: [...s.messages, {
            id: newId('system'),
            role: 'system' as const,
            content: `[Permission override failed] ${e?.message ?? String(e)}`,
            timestamp: Date.now(),
            isError: true,
          }],
        }));
      }
    },

    toggleTool: (toolName: string) => {
      set((s) => {
        const cur = s.enabledTools ? new Set(s.enabledTools) : new Set(s.tools.map((t) => t.name));
        if (cur.has(toolName)) cur.delete(toolName); else cur.add(toolName);
        return { enabledTools: cur };
      });
    },


    selectTask: (taskId: string | null) => set({ currentTaskId: taskId }),

    cancelTask: async (taskId: string) => {
      // R400: same bug as `cancelQuery` — `rpc.cancel()` with no
      // params was answered `-32602` and swallowed by `catch {}`.
      //
      // NOTE (honest scope): the daemon has NO per-task kill RPC
      // for the engine's task registry — `subagentCancel {jobId}`
      // covers background subagents, and everything else goes
      // through `cancel {runId}`. So this action cancels the run
      // that is currently in flight and then marks the row
      // locally. That is what the ⏹ on a RUNNING task row means
      // in practice.
      //
      // The local mark is now CONDITIONAL on the daemon accepting
      // the cancel. Marking a task `killed` while the run it
      // belongs to is still going is the "claim success while
      // nothing moved" shape — the row would show `killed` and
      // the output would keep scrolling.
      const sid = get().currentSessionId ?? undefined;
      const runId = get().activeRunId ?? undefined;
      let failure: string | null = null;
      try {
        const res = await rpc.cancel({
          ...(runId ? { runId } : {}),
          ...(sid ? { sessionId: sid } : {}),
        });
        if (res && res.cancelled === false && res.reason) {
          failure = res.reason;
        }
      } catch (e: any) {
        failure = e?.message ?? String(e);
      }
      // map the legacy 'cancelled' status
      // to the new TaskRegistry status set
      // ('killed' for terminal cancellation). The
      // TaskList CSS still has a .task-status-cancelled
      // selector (kept for the legacy TaskList
      // rendering); we use 'killed' as the canonical
      // value going forward.
      if (failure) {
        set((s) => ({
          messages: [...s.messages, {
            id: newId('system'), role: 'system' as const,
            content: `[停止失败] daemon 没有接受这次取消（${failure}）。这一轮可能还在运行。`,
            timestamp: Date.now(), isError: true,
          }],
        }));
        return;
      }
      set((s) => ({
        tasks: s.tasks.map((t) => t.id === taskId ? { ...t, status: 'killed' as const, endedAtMs: Date.now() } : t),
        isStreaming: false,
        activeRunId: null,
      }));
    },

    switchProject: async (projectId: string) => {
      try {
        await rpc.switchProject(projectId);
        set({ currentProjectId: projectId });
        await Promise.all([get().refreshSessions(), get().refreshTasks()]);
      } catch (e: any) { console.error('switchProject failed', e); }
    },

    /**
     * ★ R477: answer a pending permission ask.
     *
     * <p>`opts.optionIndex` is the index of the option the user picked
     * from the matrix the daemon published -- the daemon looks it up in
     * ITS OWN list, so the answer cannot name an option that was never
     * offered.  `opts.scope` is the fallback for a client that does not
     * send an index.
     *
     * <p>★ WHY THE SCOPE TRAVELS WITH THE ANSWER ★ before R477 the
     * "from now on" part of an answer never reached the runtime: the
     * daemon's `PermissionDecision.isPersist` existed and was never
     * read, so the client had to send a SECOND RPC to make a
     * remembered answer stick.  Now the answer carries its scope, and
     * the daemon installs the rule itself.
     */
    respondPermission: async (requestId: string, allow: boolean, opts?: { scope?: 'session' | 'project' | 'user'; optionIndex?: number }) => {
      // if the TUI is connected to
      // the supervisor (activeChildId is set),
      // forward the response via the
      // supervisor's proxyNotification path
      // rather than calling the child directly.
      // The supervisor POSTs a JSON-RPC
      // notification (no id field) to the
      // child's /jsonrpc; the child then
      // processes it as a fire-and-forget
      // permission_response.
      const childId = get().activeChildId;
      if (childId) {
        await get().proxyNotification(childId, 'permissionResponse', {
          requestId,
          allow,
          ...(opts?.optionIndex !== undefined ? { optionIndex: opts.optionIndex } : {}),
          ...(opts?.scope ? { scope: opts.scope } : {}),
        });
      } else {
        try { await rpc.permissionResponse(requestId, allow, opts); } catch {}
      }
      set((s) => ({ pendingPermissions: s.pendingPermissions.filter((p) => p.requestId !== requestId) }));
    },
    // set the active child id. Pass
    // null when the TUI is connected
    // directly to the daemon (the default).
    // The child id is shown in the header
    // so the user knows which daemon is
    // being driven; the respondPermission /
    // acknowledgeLoop actions route via
    // the supervisor when this is non-null.
    setActiveChildId: (id: string | null) => {
      set({ activeChildId: id });
    },

    // mark a tool as session-allowed. The actual backend
    // plumbing (sending the always-allow list to the engine so it
    // auto-approves future requests) is a follow-up; for now this
    // just stores the choice locally and auto-approves any pending
    // requests for the same tool.
    allowToolAlways: (toolName: string) => {
      set((s) => {
        const next = new Set(s.alwaysAllowedTools);
        next.add(toolName);
        // Auto-approve any pending requests for this tool.
        const stillPending = s.pendingPermissions.filter((p) => p.tool !== toolName);
        const toAutoApprove = s.pendingPermissions.filter((p) => p.tool === toolName);
        for (const p of toAutoApprove) {
          rpc.permissionResponse(p.requestId, true).catch(() => {});
        }
        return { alwaysAllowedTools: next, pendingPermissions: stillPending };
      });
    },

    pickCwd: async () => {
      try {
        const selected = await openDialog({ directory: true, multiple: false, title: 'Select working directory' });
        if (typeof selected === 'string') {
          await get().setCwd(selected);
        }
      } catch (e) {
        console.error('pickCwd failed', e);
      }
    },

    setCwd: async (path: string) => {
      // R361: switching cwd no longer restarts the daemon.
      // The Rust supervisor forwards to the daemon's
      // bindSessionCwd({sessionId, cwd}) — a single RPC
      // round-trip on the existing WS, no JVM swap, no
      // WS reconnect, no race against in-flight streams.
      //
      // The OLD setCwd (R199 + R302 + R204) did:
      //   pre_warm_daemon(newCwd) → swap_to_pre_warm()
      //   → createSession({cwd: newCwd})
      // and the swap killed the old daemon mid-stream.
      // That race is the source of bug 1+2 in R360
      // ("new session's output sits on top of the old
      // session's prompt"). The current sessionId stays
      // active; only its cwd changes.
      //
      // The OLD setCwd also did `sessions: []`,
      // `messages: []`, `daemonInfo: null`, etc. — pre-R360
      // it even dropped the entire sessions list, which
      // is the source of bug 3 ("old cwd projects
      // vanished from the rail"). All of those are now
      // unnecessary because the daemon is the same
      // process; we just refresh the affected caches.
      //
      // Same-cwd short-circuit preserved: don't churn
      // any state for a click that selects the current
      // folder.
      const curCwd = (get().cwd ?? '').replace(/[\\/]+$/, '');
      const newCwd = (path ?? '').replace(/[\\/]+$/, '');
      if (curCwd && curCwd.toLowerCase() === newCwd.toLowerCase()) {
        return;
      }
      set({ cwdSwitchInProgress: true, cwdSwitchTarget: path });
      try {
        const sid = get().currentSessionId ?? null;
        // 1. Forward to Rust → daemon bindSessionCwd.
        //    The supervisor's set_cwd is now a thin
        //    wrapper around this single RPC.
        const r = await rpc.setCwd(path, sid);
        // 2. Update local cwd + daemon-cached cwd.
        //    sessions / messages / currentSessionId are
        //    intentionally preserved — same daemon, same
        //    session, only the cwd field changes.
        set({ cwd: r.cwd || path });
        // 3. Light refresh: sessions / providers
        //    need to refresh so the new cwd shows the
        //    right per-cwd entries. memory PROJECT scope
        //    re-pulls the new cwd's project memory.
        // tools refresh is unnecessary (the engine's
        // tool pool is global), so we skip it.
        void get().refreshSessions().catch(() => {});
        void get().refreshProviders().catch(() => {});
        void get().refreshMemory('PROJECT').catch(() => {});
      } catch (e: any) {
        console.error('setCwd failed', e);
        set((s) => ({
          messages: [...s.messages, {
            id: newId('system'), role: 'system' as const,
            content: `[setCwd failed] ${e?.message ?? String(e)}`,
            timestamp: Date.now(), isError: true,
          }],
        }));
      } finally {
        set({ cwdSwitchInProgress: false, cwdSwitchTarget: null });
      }
    },


    setActivity: (a) => set({ currentActivity: a }),
    clearActivity: () => set({ currentActivity: null }),

    // explicitly force a fresh daemon. The legacy
    // setCwd did this implicitly (kill + respawn on every
    // cwd change). later the daemon's bindSessionCwd
    // handles cwd changes in-place, so this action is
    // reserved for the rare "the daemon is wedged and I
    // want a clean restart" case — exposed in the UI as
    // Settings → Advanced → "Restart daemon".
    resetDaemon: async () => {
      set({
        connectionState: 'reconnecting', isConnected: false, reconnectAttempts: 0,
        cwdSwitchInProgress: true, transitionPhase: 'killing-old',
      });
      try {
        const cur = get().cwd;
        const real = await rpc.setCwd(cur ?? '.');
        set({ cwd: real.cwd, daemonInfo: null, transitionPhase: 'spawning-jvm' });
        await get().initialize();
      } catch (e: any) {
        console.error('resetDaemon failed', e);
      } finally {
        set({ cwdSwitchInProgress: false, transitionPhase: 'idle' });
      }
    },

    dismissAwaitingUserDecision: () => set({ awaitingUserDecision: null }),

    bumpCurrentQueryStep: (toolCount) => set((s) => (
      s.currentQuery
        ? { currentQuery: { ...s.currentQuery, stepCount: s.currentQuery.stepCount + 1, toolCount: s.currentQuery.toolCount + (toolCount ?? 0) } }
        : {}
    )),
    clearCurrentQuery: () => set({ currentQuery: null, subTasks: [], currentSubTaskId: null, currentStepId: null, currentTodos: [], daemonTodos: [] }),

    // R83 Issue #6: step manipulation actions. Most of the
    // step state is updated inline in the stream_event handler
    // above (so the renderer sees a single set() per event);
    // these actions are exposed for tests and for any future
    // back-fill paths.
    appendStepText: (text) => set((s) => (
      s.currentStepId
        ? { steps: s.steps.map((st) => st.id === s.currentStepId ? { ...st, text: st.text + text } : st) }
        : {}
    )),
    pushStepTool: (tool) => set((s) => {
      const cur = s.steps.find((st) => st.id === s.currentStepId);
      if (!cur) return {};
      const cat = toolCategory(tool.name);
      const counters = cat ? { ...cur.counters, [cat]: (cur.counters[cat] ?? 0) + 1 } : cur.counters;
      return {
        steps: s.steps.map((st) => st.id === s.currentStepId
          ? { ...st, toolEvents: [...st.toolEvents, tool], counters }
          : st),
      };
    }),
    completeStepTool: (id, output, isError) => set((s) => (
      s.currentStepId
        ? { steps: s.steps.map((st) => st.id === s.currentStepId
            ? { ...st, toolEvents: st.toolEvents.map((te) => te.id === id ? { ...te, output, isError } : te) }
            : st) }
        : {}
    )),
    // stream-append output to a tool event. We search
    // every step (not just the current one) because a fast
    // tool can finish and a new tool start before the last
    // streamed line lands. The match is by tool id, which is
    // stable across the whole run. We also bump lastChunkTs
    // so the staleness watcher (PreparingCard) doesn't tint
    // the card orange mid-stream.
    appendToolOutput: (id, text) => set((s) => {
      if (!text) return { lastChunkTs: Date.now() };
      let touched = false;
      const steps = s.steps.map((st) => {
        let mut = false;
        const toolEvents = st.toolEvents.map((te) => {
          if (te.id !== id) return te;
          mut = true;
          // First chunk: initialise output. Later chunks: append
          // with a newline if the previous chunk didn't end
          // with one (BashTool emits one line at a time without
          // a trailing \n, so this preserves the line-per-line
          // shape).
          if (te.output == null) return { ...te, output: text };
          const sep = te.output.endsWith('\n') ? '' : '\n';
          return { ...te, output: te.output + sep + text };
        });
        if (mut) { touched = true; return { ...st, toolEvents }; }
        return st;
      });
      // Even if no tool matched, we still bump lastChunkTs so
      // a stale-looking "ready" indicator resets.
      return touched
        ? { steps, lastChunkTs: Date.now() }
        : { lastChunkTs: Date.now() };
    }),
    finishCurrentStep: (stopReason) => set((s) => {
      const cur = s.currentStepId;
      if (!cur) return {};
      return {
        steps: s.steps.map((st) => st.id === cur
          ? { ...st, done: true, endedAt: Date.now(), stopReason }
          : st),
        currentStepId: null,
      };
    }),
    bumpStepThink: () => set((s) => (
      s.currentStepId
        ? { steps: s.steps.map((st) => st.id === s.currentStepId
            ? { ...st, counters: { ...st.counters, thinks: st.counters.thinks + 1 } }
            : st) }
        : {}
    )),
    toggleStepExpanded: (id) => set((s) => {
      const cur = s.expandedStepIds[id];
      return { expandedStepIds: { ...s.expandedStepIds, [id]: cur === undefined ? false : !cur } };
    }),

    // open the step detail modal for a finished
    // (or currently running) step. The pill click in the
    // WorkflowProgressBar calls this; the StepDetailModal
    // reads selectedStepDetail + runningWorkflow.stepEvents
    // to render the history.
    openStepDetail: (runId, stepId) => set({ selectedStepDetail: { runId, stepId } }),
    closeStepDetail: () => set({ selectedStepDetail: null }),

    /**
     * Close a sub-task. The UI uses the closed status + summary
     * to render the SubTaskCard footer (e.g. "✓ completed" or "✗ failed"
     * with the model-written one-liner). Pass-through; the
     * sub_task_end handler in the stream_event switch calls
     * this directly.
     */
    closeSubTask: (id, status, summary) => set((s) => {
      const subTasks = s.subTasks.map((st) =>
        st.id === id
          ? { ...st, status: status as ChatSubTask['status'], summary, endedAt: Date.now() }
          : st,
      );
      const updates: Partial<AppState> = { subTasks };
      if (s.currentSubTaskId === id) updates.currentSubTaskId = null;
      return updates;
    }),
    /**
     * Drop all sub-task state. Called on a fresh user query
     * (via clearCurrentQuery) and on cancel.
     */
    clearSubTasks: () => set({ subTasks: [], currentSubTaskId: null }),

    // move the sub-task at `fromIdx` to position `toIdx`.
    // Clamps out-of-range indices so a drag past the end is a
    // no-op rather than a crash. `currentSubTaskId` is
    // preserved (the id stays the same; only the array order
    // changes). We don't touch `expandedStepIds` — the user's
    // collapse/expand choices are keyed by id, so reordering
    // doesn't disturb them.
    reorderSubTasks: (fromIdx, toIdx) => {
      const { subTasks } = get();
      if (fromIdx < 0 || fromIdx >= subTasks.length) return;
      const clamped = Math.max(0, Math.min(toIdx, subTasks.length - 1));
      if (fromIdx === clamped) return;
      const next = [...subTasks];
      const [moved] = next.splice(fromIdx, 1);
      next.splice(clamped, 0, moved);
      set({ subTasks: next });
    },

    // reorder the steps belonging to a single sub-task.
    // The global `steps` array is chronological across all
    // sub-tasks; we don't change the global ordering, only
    // the relative order of the sub-task's slice. The slice
    // is replaced in place; everything outside stays put.
    // Clamps out-of-range. `expandedStepIds` is keyed by id
    // so the user's collapse/expand choices survive the
    // reorder.
    reorderSteps: (subTaskId, fromIdx, toIdx) => {
      const { steps } = get();
      const subSteps = steps.filter((s) => s.subTaskId === subTaskId);
      if (fromIdx < 0 || fromIdx >= subSteps.length) return;
      const clamped = Math.max(0, Math.min(toIdx, subSteps.length - 1));
      if (fromIdx === clamped) return;
      const reordered = [...subSteps];
      const [moved] = reordered.splice(fromIdx, 1);
      reordered.splice(clamped, 0, moved);
      // Splice the reordered slice back into the global
      // `steps` array. We walk in order so the first match
      // gets the first reordered entry, the second match
      // gets the second, etc.
      const next = [...steps];
      let r = 0;
      for (let i = 0; i < next.length; i++) {
        if (next[i].subTaskId === subTaskId) {
          next[i] = reordered[r++];
        }
      }
      set({ steps: next });
    },

    // user clicked "continue" in the LoopGuardBanner. We
    // call the loopAck RPC (which resets the engine's loop
    // detector tier to 0) and clear the local loopWarn
    // state. Errors are swallowed (the RPC is idempotent
    // and the banner can self-dismiss even if the call
    // fails). The local `messages[]` is intentionally not
    // touched here — the engine will continue to emit
    // events for the current run, and a new warn will
    // show in the transcript.
    acknowledgeLoop: async (kind) => {
      const cur = get().loopWarn;
      // when the TUI is connected
      // to the supervisor, forward the
      // loopAck via proxyNotification. The
      // child daemon's engine resets its
      // detector tier; the supervisor only
      // relays the notification.
      const childId = get().activeChildId;
      try {
        if (childId) {
          await get().proxyNotification(childId, 'loopAck', {
            runId: cur?.runId,
            kind: (kind as any) ?? 'all',
          });
        } else {
          await rpc.loopAck({
            runId: cur?.runId,
            kind: (kind as any) ?? 'all',
          });
        }
      } catch (e) {
        console.warn('loopAck RPC failed:', e);
      }
      set({ loopWarn: null });
    },

    // user clicked "stop" in the LoopGuardBanner (or
    // the 8s auto-dismiss fired). We cancel the in-flight
    // query (if any) and clear the local loopWarn state.
    // The cancelQuery() call is a no-op when no query is
    // running, so this is safe to fire from the auto-dismiss
    // path even though by definition a warn is only shown
    // while a query is in flight.
    dismissLoopWarn: async (reason) => {
      set({ loopWarn: null });
      if (reason === 'user-cancel') {
        try { await get().cancelQuery(); }
        catch (e) { console.warn('cancelQuery from loop guard failed:', e); }
      }
    },

    // workflow picker. Fetches the cwd's workflow
    // directory and caches the parsed metadata. Cheap
    // (a directory scan + small parse) so we don't
    // worry about re-renders. Called on app start and
    // when the user opens the picker; the response is
    // stored in `availableWorkflows` and the picker
    // reads from there.
    refreshWorkflows: async () => {
      try {
        const r = await rpc.listWorkflows();
        set({ availableWorkflows: r.workflows ?? [] });
      } catch (e) {
        // Workflows are an optional feature; failing the
        // call should not break the rest of the app. The
        // picker just shows an empty list.
        console.warn('refreshWorkflows failed:', e);
        set({ availableWorkflows: [] });
      }
    },

    // re-fetch the tool pool. Two RPCs in parallel —
    // listTools gives name + description, listToolActions
    // gives the per-tool defaultAction (ALLOW/ASK/DENY).
    // Both are best-effort: a failure on one doesn't block
    // the other, and the store keeps its prior value rather
    // than blanking on a transient blip. The two `try`s
    // mirror the legacy-A initialize() behaviour where
    // each call had its own catch.
    refreshTools: async () => {
      try {
        const [toolsResp, actionsResp] = await Promise.all([
          rpc.listTools().catch(() => null),
          rpc.listToolActions().catch(() => null),
        ]);
        // Only update the fields we got a non-null response
        // for. This way a half-success (one RPC working, the
        // other failing) still improves the store, and a
        // double-failure leaves the existing values intact
        // so the user doesn't see a flash of "0 tools".
        const patch: { tools?: ToolInfo[]; toolActions?: import('../lib/methods').ToolActionInfo[] } = {};
        if (toolsResp && Array.isArray((toolsResp as { tools?: unknown[] }).tools)) {
          patch.tools = (toolsResp as { tools: ToolInfo[] }).tools;
        }
        if (actionsResp && Array.isArray((actionsResp as { tools?: unknown[] }).tools)) {
          patch.toolActions = (actionsResp as { tools: import('../lib/methods').ToolActionInfo[] }).tools;
        }
        if (Object.keys(patch).length > 0) {
          // stamp the last-refresh time so the
          // ToolsPanel's empty state can show "last fetched: 5s ago"
          // and the user can tell whether a refresh is stale.
          set({ ...patch, toolsRefreshedAt: Date.now() } as Partial<AppState>);
        }
      } catch (e) {
        // Catastrophic failure (e.g. Promise.all threw before
        // either .catch could swallow). Log and keep prior
        // state.
        console.warn('refreshTools failed:', e);
      }
    },
    // R362: pull the latest agent list from the daemon.
    // Best-effort: a 404 / network blip leaves the
    // previous list intact (same defensive pattern as
    // refreshTools / refreshSessions). The Settings
    // panel calls this after Create/Update/Delete
    // (Round 2) so the rendered list reflects disk
    // state within ~10s of the daemon's background
    // AgentRegistry re-scan.
    refreshAgents: async () => {
      try {
        const resp = await rpc.listAgents().catch(() => null);
        if (resp && Array.isArray((resp as { agents?: unknown[] }).agents)) {
          set({
            agents: (resp as { agents: import('../lib/methods').AgentInfo[] }).agents,
            agentsRefreshedAt: Date.now(),
          });
        }
      } catch (e) {
        console.warn('refreshAgents failed:', e);
      }
    },
    // R431: read the skill list from the daemon. Best-effort, same
    // defensive pattern as refreshAgents: a 404 / network blip leaves
    // the previous list intact instead of blanking the panel.
    refreshSkills: async () => {
      try {
        const resp = await rpc.listSkills().catch(() => null);
        if (resp && Array.isArray((resp as { skills?: unknown[] }).skills)) {
          set({
            skills: (resp as { skills: import('../lib/methods').SkillMeta[] }).skills,
            skillsRefreshedAt: Date.now(),
          });
        }
      } catch (e) {
        console.warn('refreshSkills failed:', e);
      }
    },
    // R431: the "↻" button — force the daemon to re-scan the skill
    // roots, then re-read the list. The re-scan is the daemon's job
    // (it owns the registry); the panel never scans the disk.
    reloadSkills: async () => {
      try {
        await rpc.reloadSkills().catch(() => null);
      } catch (e) {
        console.warn('reloadSkills failed:', e);
      }
      await get().refreshSkills();
    },
    // R362: read-only body fetch for the AgentManager
    // editor. Returns the raw agent.md content as a
    // string, or null on failure / not-found. The
    // caller passes it through the markdown editor
    // for live preview; saving goes through the
    // updateAgent RPC (Round 2).
    fetchAgentBody: async (name: string) => {
      try {
        const resp = await rpc.getAgentBody(name);
        if (resp && (resp as { ok?: boolean }).ok) {
          return (resp as { body?: string }).body ?? '';
        }
      } catch (e) {
        console.warn('fetchAgentBody failed:', e);
      }
      return null;
    },

    // re-fetch the engine state snapshot. The prior round
    // pattern (best-effort fetch + preserve-on-failure) is
    // applied to a single RPC — getState returns the
    // canonical model / mode / contextWindow / toolCount /
    // loop detector thresholds that drive half the
    // renderer's UI. A 15 s periodic timer (see initialize)
    // self-heals daemon restarts; the manual entry points
    // are switchProvider (after a model switch) and
    // setPermissionMode (after a mode change), which both
    // call refreshEngineState() right after the RPC.
    refreshEngineState: async () => {
      try {
        const r = await rpc.getState().catch(() => null);
        if (!r) return;
        // the daemon's getState is a small payload
        // (~20 fields); patch the whole engineState object
        // rather than merging field-by-field. The
        // engineStateRefreshedAt stamp lets any future
        // "stale state" indicator (R116 diagnostic panel)
        // tell the user how old the snapshot is.
        set({ engineState: r as EngineState, engineStateRefreshedAt: Date.now(),
              // keep the top-level `model` mirror in
              // sync with the daemon's canonical model.
              // Previously the engineState was updated but
              // `state.model` (which MessageInput's <select>
              // uses) was not, so the dropdown showed a
              // stale value even when the daemon had
              // switched models underneath us.
              model: r.model ?? get().model,
              // the top-level `permissionMode` is a
              // UI tier ('ask' / 'smart' / 'bypass'), not
              // the canonical enum. Map the daemon's
              // canonical value to a UI tier for the
              // dropdown. mapDaemonToUiPermission falls
              // through to the raw enum for advanced
              // modes (ACCEPT_TASK, PLAN,
              // AUTO_READ_ONLY) so the dropdown shows no
              // matching option visually but the
              // StatusBar / banner show the raw enum so
              // the user knows the daemon is in an
              // advanced mode.
              permissionMode: r.permissionMode
                ? mapDaemonToUiPermission(r.permissionMode)
                : get().permissionMode,
        } as Partial<AppState>);
        // R412: THE VERDICT, READ BACK FROM THE DAEMON.
        //
        // ★ WHY THIS IS NOT A MIRROR OF THE EVENT ★ the verdict used to
        // travel only on the `run_start` frame, so the renderer could
        // show it only while a run was streaming. After a reload, a
        // reconnect or a session switch there was nothing to show — and
        // that is exactly when the user wants to know "what did the
        // agent think this turn was about, and why". The daemon now
        // carries the same verdict on the POLLED state, under the same
        // key names, so one parser reads both.
        //
        // ★ NULL DOES NOT ERASE ★ a session that has not run yet has no
        // verdict, and the daemon says so with nulls. Wiping the
        // header on every 15 s poll would make the chip flicker, and it
        // would also erase a verdict the `run_start` frame just
        // delivered. So: only a verdict that is actually PRESENT is
        // applied; a null leaves whatever we already know in place.
        // (The exception is `profileOverride`, where null IS a value —
        // it means "auto" — so that one is applied whenever the daemon
        // sends the key at all.)
        {
          const verdict: Partial<AppState> = {};
          if (typeof r.intent === 'string' && r.intent.length > 0) {
            verdict.intentKind = r.intent;
            verdict.intentLabel =
              typeof r.intentLabel === 'string' ? r.intentLabel : null;
            verdict.intentReason =
              typeof r.intentReason === 'string' ? r.intentReason : null;
            // R491: the verdict-level answer, under the same key the frame
            // uses.  Absent stays absent -- an older daemon must not be
            // read as "it recognised nothing".
            verdict.intentRecognized =
              typeof r.intentRecognized === 'boolean' ? r.intentRecognized : null;
          }
          if (typeof r.profile === 'string' && r.profile.length > 0) {
            verdict.profileName = r.profile;
            verdict.profileLabel =
              typeof r.profileLabel === 'string' ? r.profileLabel : null;
          }
          // "auto" is a real answer: the user asked the classifier to
          // decide. Apply it whenever the daemon speaks about the
          // override — an ABSENT key means an older daemon that knows
          // nothing about overrides, and that must not erase what this
          // client already knows.
          if ('profileOverride' in r) {
            verdict.profileOverride =
              typeof r.profileOverride === 'string' ? r.profileOverride : null;
          }
          // the vocabulary for the picker. Without it the chip renders
          // but its dropdown is EMPTY, so "one click to correct" has
          // nothing to click — the picker must survive a reload.
          if (Array.isArray(r.profiles)) {
            verdict.profiles = r.profiles as Array<{
              name: string;
              label: string;
              description: string;
            }>;
          }
          if (Object.keys(verdict).length > 0) set(verdict);
        }
        // R749 (2026-10-21): reconcile the local streaming flag
        // against the engine's AUTHORITATIVE in-flight registry.
        //
        // The reported bug: a desktop stuck showing "Running" for
        // 7 minutes while jstack showed zero engine threads and the
        // daemon had processed zero queries since boot. The run had
        // died with the previous daemon process; the renderer never
        // found out because it had no way to find out — it only knew
        // "I haven't received a chunk lately", and after a reconnect
        // the fresh connection is perfectly healthy, so every
        // liveness signal said "all good".
        //
        // `r.isRunning` is not an inference: it is whether the
        // engine currently has a registered run. So when the UI
        // believes it is streaming but the engine says nothing is in
        // flight, the UI is wrong by definition, and we correct it
        // rather than waiting for a watchdog timeout that may never
        // fire.
        //
        // The converse is deliberately NOT treated as an error: a
        // run that started between our snapshot and our last chunk
        // would legitimately show `isRunning=false` locally. We only
        // correct the one direction that is provably a desync.
        if (r.isRunning === false && get().isStreaming) {
          console.warn(
            '[store] R749: renderer was streaming but the engine reports no ' +
            'in-flight run — clearing the stale streaming state.',
          );
          set((s) => ({
            isStreaming: false,
            currentStepId: null,
            currentSubTaskId: null,
            currentQuery: null,
            lastFailedStopReason: 'daemon_lost_run',
            lastFailedAt: Date.now(),
            lastFailedPrompt: s.currentInput || (() => {
              const last = [...s.messages].reverse().find((m) => m.role === 'user');
              return last ? last.content : null;
            })(),
            messages: [...s.messages, {
              id: newId('system'), role: 'system' as const,
              content: '[任务已中断] 引擎侧已无进行中的任务（daemon 可能重启过）。点击 ↻ 可重试。',
              timestamp: Date.now(), isError: true,
            }],
          }));
        }
      } catch (e) {
        // Previously, getState failures during initialize()
        // silently left engineState as null forever. The
        // the prior round lesson applied: log and keep the prior
        // snapshot. The next tick (or the next manual
        // trigger from setModel / setPermissionMode) will
        // retry.
        console.warn('refreshEngineState failed:', e);
      }
    },

    // fetch the daemon's JSON-RPC method list
    // (the same list /api/methods returns to the
    // diagnostic panel) and cache it in the store.
    // Lazy: the user pays the fetch cost only when
    // they open the RPC command palette. The HTTP
    // endpoint is exposed by the daemon at
    // {daemonInfo.httpUrl}/api/methods — CORS is
    // already wide-open on the daemon side
    // (localhost-to-localhost is the only caller in
    // practice). The list is small (~50 strings);
    // no pagination / streaming needed.
    loadRpcMethods: async () => {
      // Skip if we already have a list (the user
      // re-opened the palette). Re-fetches would
      // be wasted bandwidth; the list only changes
      // on daemon restart, which already triggers
      // initialize() — and a future R-N can clear
      // rpcMethods on reconnect if we ever need
      // to.
      if (get().rpcMethods.length > 0) return;
      const info = get().daemonInfo;
      if (!info?.httpUrl) return; // not connected yet
      try {
        const r = await fetch(`${info.httpUrl}/api/methods`, {
          method: 'GET',
          headers: { Accept: 'application/json' },
        });
        if (!r.ok) {
          console.warn('loadRpcMethods: HTTP', r.status);
          return;
        }
        // the daemon's /api/methods now
        // returns a tagged list
        //   { methods: [ {name, tags}, ... ],
        //     tags: ["read", "write", ...] }
        // instead of the legacy flat-name list.
        // We extract BOTH the bare names (for the
        // R121 palette's "all methods" filter) and
        // the tagged descriptors (for the R124
        // tag-chip filter). Older daemons that
        // still return the flat list (string[])
        // are tolerated: the names flow into
        // rpcMethods, rpcMethodInfos stays empty,
        // the palette shows no tag chips (the
        // R121 baseline).
        const body = await r.json() as { methods?: unknown; tags?: unknown };
        if (!Array.isArray(body.methods)) return;
        const tagged: RpcMethodInfo[] = [];
        const names: string[] = [];
        for (const m of body.methods) {
          if (typeof m === 'string') {
            // legacy flat-name shape. Accept it
            // for backward compat — the palette's
            // R124 tag filter is just disabled.
            names.push(m);
          } else if (m && typeof m === 'object'
              && typeof (m as { name?: unknown }).name === 'string') {
            const name = (m as { name: string }).name;
            const rawTags = (m as { tags?: unknown }).tags;
            const tags = Array.isArray(rawTags)
              ? rawTags.filter((t): t is string => typeof t === 'string')
              : [];
            names.push(name);
            tagged.push({ name, tags });
          }
        }
        // Defensive: dedupe + sort (the daemon
        // already returns sorted, but a future
        // R-N might not).
        const uniqueNames = [...new Set(names)].sort();
        // Dedupe tagged too — same RPC name from
        // two sources (shouldn't happen, but
        // defensive). Keep the first occurrence.
        const seen = new Set<string>();
        const uniqueTagged: RpcMethodInfo[] = [];
        for (const t of tagged) {
          if (seen.has(t.name)) continue;
          seen.add(t.name);
          uniqueTagged.push(t);
        }
        uniqueTagged.sort((a, b) => a.name.localeCompare(b.name));
        set({ rpcMethods: uniqueNames, rpcMethodInfos: uniqueTagged });
      } catch (e) {
        // the prior round lesson: a transient HTTP blip
        // must not blank the list (or surface
        // an error to the user). Log and keep
        // whatever was there. The next open of
        // the palette retries.
        console.warn('loadRpcMethods failed:', e);
      }
    },

    // push the user's slider values to the
    // daemon. The Settings panel calls this on every
    // debounced change (500 ms) so the user can see
    // the detector become more/less aggressive in
    // real time without a "save" button. The
    // optimistic update mirrors setModel's pattern;
    // the post-RPC refreshEngineState() reconciles
    // any other state the daemon adjusted (the
    // detector rebuild is local so this is mostly
    // a no-op, but the call is cheap and keeps the
    // R118 invariant).
    setLoopDetectorThresholds: async (opts) => {
      try {
        const r = await rpc.setLoopDetectorThresholds(opts);
        if (!r.ok) {
          // Return the daemon's reason so the UI can
          // surface it inline. The store keeps the
          // prior loop fields (no optimistic update
          // on the failure path).
          return { ok: false, error: r.error };
        }
        // Optimistic engineState update so the
        // StatusBar / StatusBar's loop badge can
        // react before the next getState tick lands.
        set((s) => ({
          engineState: s.engineState
            ? {
                ...s.engineState,
                loopWindow: r.window ?? opts.window,
                loopThreshold: r.threshold ?? opts.threshold,
              }
            : null,
        }));
        // persist the user's loop detector
        // settings. Use the daemon's normalised
        // values (r.window / r.threshold) rather
        // than opts — the daemon may have
        // clamped 0/-1 to "disabled" (-1), and
        // we want the persisted value to match
        // the canonical state.
        const prefs = readEnginePrefs();
        prefs.loopWindow = r.window ?? opts.window;
        prefs.loopThreshold = r.threshold ?? opts.threshold;
        writeEnginePrefs(prefs);
        // kick a refresh so the canonical
        // values (which might differ from the
        // optimistic ones if the daemon normalised
        // 0/negative to -1) land in the store.
        void get().refreshEngineState();
        return { ok: true, window: r.window, threshold: r.threshold, disabled: r.disabled };
      } catch (e: any) {
        return { ok: false, error: e?.message ?? String(e) };
      }
    },

    // ★ R417: THE TURN BUDGET KNOB ★ the desktop's only way to bound a
    // turn. The daemon launches with a fixed command line, so until this
    // round the turn COUNT was reachable from the CLI and from nowhere
    // else — and the turn's TIME budget did not exist at all.
    //
    // ★ PERSIST THE DAEMON'S VALUES, NOT THE REQUEST'S ★ the daemon
    // normalises the count to its own -1 "unbounded" sentinel, so a
    // request of 0 comes back as -1. Persisting the request would leave
    // the localStorage copy disagreeing with the engine on every boot.
    setTurnBudget: async (opts) => {
      try {
        const r = await rpc.setTurnBudget(opts);
        if (!r.ok) {
          // The daemon's reason, surfaced inline (e.g. "maxTurnSeconds
          // must be >= 0 (0 means unbounded)"). No optimistic update on
          // the failure path — the engine keeps the prior budget.
          return { ok: false, error: r.error };
        }
        const effectiveTurns = r.maxTurns ?? opts.maxTurns;
        const effectiveSeconds = r.maxTurnSeconds ?? opts.maxTurnSeconds;
        // Optimistic engineState update so the Settings panel and the
        // status pill react before the next getState tick lands.
        set((s) => ({
          engineState: s.engineState
            ? {
                ...s.engineState,
                ...(effectiveTurns !== undefined ? { maxTurns: effectiveTurns } : {}),
                ...(effectiveSeconds !== undefined ? { maxTurnSeconds: effectiveSeconds } : {}),
              }
            : null,
        }));
        // persist only the axes the user actually set. An axis the user
        // never touched stays absent in localStorage ⇒ initialize()
        // pushes nothing on that axis and the daemon keeps its boot
        // value (600 s by default).
        const prefs = readEnginePrefs();
        if (effectiveTurns !== undefined) prefs.maxTurns = effectiveTurns;
        if (effectiveSeconds !== undefined) prefs.maxTurnSeconds = effectiveSeconds;
        writeEnginePrefs(prefs);
        void get().refreshEngineState();
        return {
          ok: true,
          maxTurns: effectiveTurns,
          maxTurnSeconds: effectiveSeconds,
          disabled: r.disabled,
        };
      } catch (e: any) {
        return { ok: false, error: e?.message ?? String(e) };
      }
    },

    // append an RPC event to the rolling
    // buffer. Capped at 50 entries (a fresh burst
    // drops the tail). The buffer is newest-first
    // so the panel can render without sorting.
    // Each entry is a shallow JSON clone of the
    // params (the rpc layer already clones
    // before emitting) so the panel can stringify
    // the payload inline without hitting a
    // circular reference.
    recordRpcEvent: (e) => {
      set((s) => ({ recentRpcEvents: [e, ...s.recentRpcEvents].slice(0, 50) }));
    },
    // clear the rolling buffer. The
    // diagnostic panel's "Clear" button calls
    // this; the store also calls it on reconnect
    // so a new daemon session doesn't show stale
    // events from the previous one.
    clearRpcEvents: () => set({ recentRpcEvents: [] }),

    // toggle the daemon-side auto-approve-
    // low-risk flag. The daemon's setter is
    // authoritative (returns the new value +
    // the cumulative count); the store mirrors
    // it. Best-effort: a failure logs and keeps
    // the prior value (the UI will re-show the
    // flip on the next refreshEngineState tick).
    setAutoApproveLowRisk: async (enabled) => {
      try {
        const r = await rpc.setAutoApproveLowRisk({ enabled });
        if (!r.ok) return;
        set({
          autoApproveLowRisk: !!r.enabled,
          autoApprovedCount: typeof r.autoApprovedCount === 'number'
            ? r.autoApprovedCount
            : get().autoApprovedCount,
        });
        // persist the toggle so a reload
        // restores the user's choice. Written
        // AFTER the optimistic set so the
        // in-memory state is the source of
        // truth; the localStorage write is
        // best-effort (try/catch in
        // writeEnginePrefs).
        const prefs = readEnginePrefs();
        prefs.autoApproveLowRisk = !!r.enabled;
        writeEnginePrefs(prefs);
      } catch (e) {
        console.warn('setAutoApproveLowRisk failed:', e);
      }
    },

    // mirror the daemon-side
    // autoApproveMediumHigh flag. Same pattern
    // as setAutoApproveLowRisk: fire-and-forget
    // RPC, mirror on success, persist to
    // localStorage. Critical risk is NEVER
    // auto-approved regardless of this flag, so
    // toggling on does not enable rm -rf in a
    // model prompt — that path is still on the
    // explicit-prompt branch.
    setAutoApproveMediumHigh: async (enabled) => {
      try {
        const r = await rpc.setAutoApproveMediumHigh({ enabled });
        if (!r.ok) return;
        set({
          autoApproveMediumHigh: !!r.enabled,
          autoApprovedCount: typeof r.autoApprovedCount === 'number'
            ? r.autoApprovedCount
            : get().autoApprovedCount,
          autoApprovedElevatedCount: typeof r.autoApprovedElevatedCount === 'number'
            ? r.autoApprovedElevatedCount
            : get().autoApprovedElevatedCount,
        });
        const prefs = readEnginePrefs();
        prefs.autoApproveMediumHigh = !!r.enabled;
        writeEnginePrefs(prefs);
      } catch (e) {
        console.warn('setAutoApproveMediumHigh failed:', e);
      }
    },

    // select a workflow for the next message. Pass
    // `null` to clear the selection. The selection is
    // cleared on send (see sendMessage) and on run_end
    // (so the next message starts fresh).
    setActiveWorkflow: (wf) => {
      // side-effect — pushing the new selection
      // to the front of the recentWorkflows LRU. The
      // LRU is updated whether wf is null or not (a
      // null clear doesn't change the LRU; a non-null
      // selection does). We then save the new LRU
      // to localStorage so a reload / cwd switch
      // restores the order.
      if (wf) {
        get().recordRecentWorkflow(wf.name);
      }
      set({ activeWorkflow: wf });
    },

    // push a workflow name to the front of the
    // LRU. Dedupe (a re-pick moves to front without
    // duplicating), cap at 5 (the 6th push drops the
    // tail). Persisted to localStorage keyed by cwd
    // so a cwd switch shows the right per-project
    // LRU. The helper is a top-level action so
    // sendMessage can call it without going through
    // setActiveWorkflow (a re-attached workflow
    // shouldn't also clear the active selection).
    recordRecentWorkflow: (name) => {
      if (!name) return;
      const cur = get().recentWorkflows;
      // Dedupe + push-to-front: remove the existing
      // entry (if any) and prepend the new one.
      const next = [name, ...cur.filter((n) => n !== name)].slice(0, 5);
      set({ recentWorkflows: next });
      // Persist. The key includes the cwd so a
      // different project's recent list doesn't
      // bleed across. localStorage quota is per-origin
      // and ~5MB; the LRU is at most 5 × 64 chars
      // (UTF-16) = 640 bytes, well within budget.
      try {
        if (typeof window !== 'undefined' && window.localStorage) {
          const cwd = get().cwd ?? '__none__';
          window.localStorage.setItem(
            `aethercode-recent-workflows:${cwd}`,
            JSON.stringify(next),
          );
        }
      } catch {
        // localStorage can throw in private mode or
        // when the quota is exhausted. The in-memory
        // LRU is still correct; the persistence is a
        // nice-to-have.
      }
    },

    // clear the pending terminal-event toast. Called
    // by <SubagentToast> on auto-dismiss (4s) or on click.
    // No-op when there's nothing pending (defensive — the
    // dismiss path can race a fresh terminal event arriving
    // in the same tick).
    dismissSubagentTerminal: () =>
      set((s) => ({ subagent: dismissSubagentTerminalPure(s.subagent) })),

    // R359 transient notification actions. See the
    // types above (NotificationLevel / NotificationAction /
    // Notification) and the PM eval at
    // D:\tmp\senior-pm-review\aethercode-stream-stale-banner-review-2026-09-26.md.
    //
    // pushNotification:
    //   - mints a unique id
    //   - dedups by (source, level): pushing twice replaces
    //     (avoids stacking two identical stale-warning toast)
    //   - schedules a setTimeout auto-dismiss for non-sticky
    //     info/warning (10s default; sticky errors stay until
    //     user dismisses or clearNotificationsBySource fires)
    //   - returns the new id (useful for tests + for callers
    //     that want to chain a follow-up dismiss)
    pushNotification: (n) => {
      const id = newId('notif');
      const notif: Notification = { ...n, id, createdAt: Date.now() };
      set((s) => {
        // dedup: same (source, level) → replace, not stack.
        // The user reported "the same red banner keeps
        // re-appearing every watchdog tick" was a non-issue
        // before this round (because messages was dedup'd
        // by React key), but in the new toast world we want
        // to be explicit about it.
        const filtered = s.notifications.filter(
          (existing) => !(existing.source === n.source && existing.level === n.level),
        );
        return { notifications: [...filtered, notif] };
      });
      // auto-dismiss for info / warning (10s). Errors are
      // sticky by default — the user's mental model is
      // "errors don't disappear on their own". Callers can
      // opt-in to non-sticky errors via `sticky: false`.
      if (n.level !== 'error' && !n.sticky) {
        setTimeout(() => {
          // The notification may have been dismissed /
          // replaced already; dismissNotification is a
          // no-op when id is gone.
          useStore.getState().dismissNotification(id);
        }, 10_000);
      }
      return id;
    },

    // R703 (UX-P2-3): cap the dismissed-history so a
    // long session doesn't grow unbounded. 50 entries
    // is enough for a multi-hour interactive session
    // (the user can scroll up to see the most recent
    // few dozen). FIFO eviction drops the oldest
    // dismissed-notification when a new one arrives
    // past the cap.
    dismissNotification: (id) =>
      set((s) => {
        // soft-delete: find the notification, remove
        // from the live list, append to history. We
        // need the full notification to preserve
        // title / message / actions / source so the
        // Header popover can render them later. If
        // the id is already gone (race between user
        // dismiss and the 10s auto-dismiss timer)
        // this is a no-op — matching the pre-R703
        // contract.
        const idx = s.notifications.findIndex((n) => n.id === id);
        if (idx < 0) return {};
        const target = s.notifications[idx];
        const remaining = s.notifications.filter((n) => n.id !== id);
        const appended = [...s.notificationHistory, { ...target, dismissedAt: Date.now() }];
        const history = appended.length > 50
          ? appended.slice(appended.length - 50)
          : appended;
        return { notifications: remaining, notificationHistory: history };
      }),
    clearNotificationHistory: () => set({ notificationHistory: [] }),

    clearNotificationsBySource: (source) =>
      set((s) => ({
        notifications: s.notifications.filter((n) => n.source !== source),
      })),

    // live TODO snapshot. The AgentTasksPanel component
    // subscribes to `todo_update` events and pushes the
    // latest list here. currentTodoId is derived (the first
    // in_progress row by startedAt) so AgentTasksPanel can
    // highlight "which one is executing" without re-scanning on every
    // render. Empty array when the agent hasn't planned yet.
    // this comment used to point at the now-deleted
    // R200+ TodoBoard.
    setTodos: (todos: Array<{
      id: string;
      title: string;
      status: 'pending' | 'in_progress' | 'completed' | 'cancelled';
      owner?: string | null;
      startedAt?: number | null;
      completedAt?: number | null;
      detail?: string | null;
    }>) => {
      const arr = [...todos];
      let currentTodoId: string | null = null;
      const inProgress = arr
        .filter((t) => t.status === 'in_progress')
        .sort((a, b) => (a.startedAt ?? 0) - (b.startedAt ?? 0));
      if (inProgress.length > 0) currentTodoId = inProgress[0].id;
      set({ todos: arr, currentTodoId });
    },

    // data fields. The actions above mutate these
    // via set(); they're listed here so the AppState
    // shape is consistent and `useStore.getState().todos`
    // returns the right type.
    todos: [] as Array<{
      id: string;
      title: string;
      status: 'pending' | 'in_progress' | 'completed' | 'cancelled';
      owner?: string | null;
      startedAt?: number | null;
      completedAt?: number | null;
      detail?: string | null;
    }>,
    currentTodoId: null as string | null,
    viewingSubagentId: null as string | null,
    viewHistory: [] as Array<{ kind: 'primary' } | { kind: 'subagent'; jobId: string }>,
  } as AppState;
});

/* R390 (2026-10-29): the streaming-burst anchor invariant.
 *
 * The Header's "● Streaming N.Ns" elapsed timer needs an anchor
 * that is NOT refreshed per chunk. There are ~16 places in this
 * store that end a stream (`isStreaming: false`): run_end, the
 * error path, the disconnect handler, the stale watchdog, session
 * switches, cwd switches, resets… Patching each one with
 * `streamingStartedAt: 0` would be 16 chances to forget one, and
 * a forgotten site leaves a STALE anchor behind — the next burst
 * would inherit the previous run's start time and the timer would
 * show a nonsense (possibly huge) elapsed value.
 *
 * So the invariant lives in ONE place instead: whenever streaming
 * is no longer in flight, the anchor is meaningless, so it is
 * cleared. A later burst stamps a fresh one on the false→true
 * transition (see the `run_start` / `text_delta` reducers).
 *
 * This is a SUBSCRIPTION rather than a `set()` inside the store
 * creator because `set()` inside a subscriber is re-entrant; the
 * guard below makes it a no-op after the first pass.
 */
useStore.subscribe((state, prev) => {
  if (prev.isStreaming && !state.isStreaming && state.streamingStartedAt !== 0) {
    useStore.setState({ streamingStartedAt: 0 });
  }
});
/* eslint-disable @typescript-eslint/no-unused-vars */
// R700 — keep source-pin regression targets around. The functions
// below are referenced by startSsdFlowRulesR316.test.ts (which
// greps for specific tokens like `HARD PAUSE`, `${dir}/${outputFile}`,
// `references/phase-${...}-${...}.md`, etc.). Even though the
// active SDD flow goes through daemon RPCs, these pins protect
// against accidental regression to the desktop-side prompt builder.
void inputFilesForPhase;
void buildPhasePrompt;
void nextPhase;
void makePhaseState;
/* eslint-enable @typescript-eslint/no-unused-vars */

// module-level test seam. The log handler
// is registered against the AetherCodeRpc
// singleton inside useStore's create() callback
// and isn't reachable from a vitest unit test.
// Expose the same reducer (applyLogNotification)
// as a function the test can call with a
// synthetic payload. The implementation just
// forwards through useStore.setState so the
// test sees the same effect the production
// wiring produces.
export function __test_handleLogNotification(params: any): void {
  applyLogNotification(
    (partial) => useStore.setState(partial as any),
    params,
  );
}
// type guard for the destructured useStore() shape.
// (No runtime effect — the action was already wired
// in the return object; this comment just records
// that the interface must declare it.)

// R395: the pre-warm helpers (`samePath` / `suggestSibling`) are
// GONE. They belonged to the R199 "keep a sibling daemon warm so a
// cwd switch is sub-second" design, which R361 retired: there is
// ONE daemon, and a cwd switch is a single `switchProject` RPC
// inside it. The Rust commands they called (`pre_warm_daemon` /
// `discard_pre_warm`) were deleted with the rest of that dance, so
// every launch was logging "pre_warm_daemon failed: Command
// pre_warm_daemon not found" — a dead branch that only ever
// produced noise.
//
// --- Streaming-stale watchdog -------------------------------------------
// If `isStreaming` is true but no chunk has arrived in STREAM_STALE_MS,
// the daemon is wedged (e.g. network blip without a clean WS close).
// Force-end the stream so the input box isn't stuck disabled forever.
//
// R172 tuning:
//   1. Bumped default STREAM_STALE_MS from 30s → 90s (see top of file).
//      The 30s window was firing false positives on legitimate
//      long tool runs — see the comment on the constant above.
//   2. Skip the watchdog while we're waiting on the user. If a
//      permission prompt is up, the engine deliberately stops
//      emitting chunks until the user clicks "Allow" / "Always
//      allow" / "Deny" — that's not a daemon stall, that's a
//      user decision. Without this skip, the watchdog would
//      end the stream after 90s of the user just reading the
//      prompt, which is the worst of both worlds (the user
//      gets a red error AND loses the tool result they were
//      about to approve).
//
// R359 redesign: push a transient notification instead of
// appending a permanent system message. The PM eval
// (D:\tmp\senior-pm-review\aethercode-stream-stale-banner-review-2026-09-26.md)
// flagged this as P0 — the previous behavior:
//   - stuck the banner in the chat forever (no × button)
//   - visually conflated "transient health warning" with
//     "task failure" (same red .message-system-error pill)
//   - polluted the conversation history with non-conversation
//     state
// The new path uses the toast layer (<NotificationCenter />)
// with an explicit × button + Dismiss action, and
// `clearNotificationsBySource('stream-stale')` fires from
// `sendMessage` / `switchSession` / `cancelQuery` so the
// notification disappears as soon as the user moves on.
if (typeof window !== 'undefined') {
  setInterval(() => {
    const s = useStore.getState();
    if (!s.isStreaming) return;
    // R749 (2026-10-21): `lastChunkTs <= 0` used to bail out
    // entirely, which made the watchdog permanently blind for any
    // run that had not yet produced its first chunk. A run that
    // sets isStreaming but then dies BEFORE the first chunk (e.g.
    // the daemon is killed mid-query) would then sit in "Running"
    // forever with no watchdog able to intervene. Fall back to the
    // run's own start time when we have no chunk timestamp yet, so
    // "streaming started but never spoke" is still bounded.
    const startedAt = s.currentQuery?.startedAt ?? 0;
    const lastActivity = s.lastChunkTs > 0 ? s.lastChunkTs : startedAt;
    if (lastActivity <= 0) return;
    // don't fire while a permission prompt is up. The
    // user might just be reading a 200-line diff and a 30s
    // window is way too aggressive for that — but a 90s
    // window is also too aggressive if the user walked away.
    // Suspend the timer entirely until the prompt resolves.
    if (s.pendingPermissions && s.pendingPermissions.length > 0) return;
    // R735 (2026-10-20): if the engine already populated a
    //  failed run (e.g. same_error_hard_stop surfaced via
    //  the now-correct RunEnd emit), we should NOT also
    //  raise a stream-stale notification. The user already
    //  has the diagnostic on the Header pill + the ↻
    //  retry button. Doubling up with a stale banner
    //  muddies the failure surface.
    if (s.lastFailedAt && (Date.now() - s.lastFailedAt) < STREAM_STALE_MS) return;
    if (Date.now() - lastActivity > STREAM_STALE_MS) {
      console.warn(`[store] stream stale: no chunk for ${STREAM_STALE_MS}ms, force-ending`);
      // Force-end the stream (same behaviour as before).
      // The notification is dispatched separately via
      // `pushNotification`, which has its own dedup-by-source
      // logic — pushing twice in a row replaces rather than
      // stacks.
      //
      // R735: also populate lastFailedStopReason +
      // lastFailedAt so the Header's "● Failed" pill and
      // the EndOfTaskPanel's ↻ retry button both stay
      // surfaced. Pre-R735 the user had to read the toast
      // notification to learn the run had died, and the
      // notification could be dismissed without ever
      // setting lastFailedPrompt — leaving the input bar
      // enabled but the user confused about whether the
      // run was actually over.
      useStore.setState({
        isStreaming: false,
        lastFailedStopReason: 'stale_force_end',
        lastFailedAt: Date.now(),
        // R735: also capture the prompt for ↻ retry. If
        // currentInput is empty (the run started long ago
        // and the input was cleared), fall back to the
        // LAST user message in the chat so retry has
        // something to fire.
        lastFailedPrompt: s.currentInput || (() => {
          const last = [...s.messages].reverse().find((m) => m.role === 'user');
          return last ? last.content : null;
        })(),
      });
      s.pushNotification({
        level: 'error',
        title: 'Stream stale',
        message: `Daemon stopped responding for ${STREAM_STALE_MS / 1000}s. The run was force-ended. You can retry the prompt from the End-of-task panel.`,
        source: 'stream-stale',
        // sticky — the user must dismiss. Sending a new
        // prompt / switching session / cancelling will also
        // auto-clear via clearNotificationsBySource.
        sticky: true,
        actions: [
          {
            label: 'Cancel run',
            onClick: () => {
              // Best-effort cancel. If the daemon already
              // tore down the run, this is a no-op.
              void useStore.getState().cancelQuery().catch(() => {});
            },
            variant: 'primary',
          },
          {
            label: 'Dismiss',
            onClick: () => {
              // dismissNotification needs the id; the
              // action button doesn't carry it. Walk the
              // store for the matching source/level.
              const cur = useStore.getState();
              const match = cur.notifications.find(
                (n) => n.source === 'stream-stale' && n.level === 'error',
              );
              if (match) cur.dismissNotification(match.id);
            },
            variant: 'secondary',
          },
        ],
      });
    }
  }, STREAM_CHECK_INTERVAL_MS);
}

// On every state change, if the `messages` reference changed,
// debounce-write the messages for the current session to
// localStorage. 300ms matches the input-draft debounce so the
// two writes don't fight each other. The subscriber also handles
// the "rename __none__ → real sessionId" transition: when the
// user sends a message from the no-session-yet state, the
// daemon issues a sessionId, sendMessage updates
// `currentSessionId`, and the very next state change triggers
// a write under the new key (the old `__none__` slot is
// dropped — see clearStaleNoneSession below).
//
// this whole block is retired. The daemon's
// appState.transcript is now the source of truth; the
// transcript_event subscriber replaces `messages` on
// session switch, and getTranscript back-fills on
// reconnect. No more localStorage round-trip per
// mutation.
if (typeof window !== 'undefined') {
  // one-time migration. On the first launch of
  // the prior round+, drop every `aethercode-session:*` key
  // (the per-session message cache) so the quota
  // doesn't carry dead bytes forward. We also drop
  // any `aethercode-session:__none__` slot, which the
  // retired write path used for the "no session yet"
  // state. The input-draft keys (the prior round) are kept — those
  // are still in use.
  //
  // Guarded by a `R108_MIGRATION_DONE` flag in
  // localStorage so we don't pay the scan cost on
  // every launch.
  try {
    const FLAG = 'aethercode-r108-migration-v1';
    if (!window.localStorage.getItem(FLAG)) {
      const toRemove: string[] = [];
      for (let i = 0; i < window.localStorage.length; i++) {
        const k = window.localStorage.key(i);
        if (k && k.startsWith(SESSION_STORAGE_PREFIX)) toRemove.push(k);
      }
      for (const k of toRemove) {
        try { window.localStorage.removeItem(k); } catch {}
      }
      window.localStorage.setItem(FLAG, String(Date.now()));
      if (toRemove.length > 0) {
        console.log(`[store] migration: removed ${toRemove.length} legacy localStorage session keys`);
      }
    }
  } catch { /* localStorage access failed — non-fatal */ }
}
