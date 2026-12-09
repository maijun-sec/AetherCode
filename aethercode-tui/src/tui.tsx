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
 * the Ink-based TUI.
 *
 * Layout (top to bottom):
 *   ┌──────────────────────────────────────────────────────┐
 *   │ Header  · brand · model · mode · conn · session      │  1 row
 *   ├──────────────────────────────────────────────────────┤
 *   │                                                      │
 *   │  Scrollback (assistant / user / tool / system msgs)  │  flex
 *   │                                                      │
 *   ├──────────────────────────────────────────────────────┤
 *   │ ▸ input (the user prompt)                             │  1 row
 *   ├──────────────────────────────────────────────────────┤
 *   │ StatusBar · tokens · cost · mode · jar                │  1 row
 *   └──────────────────────────────────────────────────────┘
 *
 * The state is a small reducer (useReducer) over a list of
 * "turns" (one per visible line / card in the scrollback).
 * Side effects (RPC calls, file I/O) live in the App component
 * via useEffect / event handlers.
 */

import React, { useEffect, useReducer, useRef, useState } from "react";
import { render, Box, Text, useApp, useInput, type Instance as InkInstance } from "ink";
import Spinner from "ink-spinner";
import { JsonRpcClient, RpcCallError, type RpcValue } from "./jsonrpc.js";
import { findJar } from "./ac-tui.js";
import {
  reducer,
  INITIAL,
  nextTurnId,
  type State,
  type Action,
  type PermissionAsk,
  type SddRunState,
  type PanelId,
  type PanelStatus,
  type MemoryScopeId,
  type MemoryRow,
  type ThreadRow,
  type GrantRow,
  type WorkflowRow,
} from "./state.js";
// R372: the messages→turns converter. Until this existed the TUI had
// no way to show a session's history after switching to it.
import { replayTranscript } from "./transcriptHydrate.js";
import { handleSlash, completeSlash } from "./commands.js";
// R377: the reasoning-effort capability. The daemon calls it a VARIANT
// (`switchVariant`); the TUI used to call `effort/set`, refuse the
// user, and never touch the daemon at all. The vocabulary and the
// one-line description live in their own module so both renderers
// describe the same preset the same way.
import { EFFORT_METHOD, unsupportedMessage, unsupportedReason } from "./rpcCapabilities.js";
// R379 — the daemon's auto-continuation countdown. The daemon
// schedules a turn and says so; until R379 neither renderer had a
// case for the notification, so the user saw a turn start on its own
// with no warning and no way to call it off.
import { COUNTDOWN_METHOD, countdownLine, parseCountdown } from "./continuationCountdown.js";
// ★ R433: the todo snapshot arrives on `task_state` ★ and the shared
// normaliser turns it into the board's rows.
import { todoSnapshotFromNotification } from "./todoSnapshot.js";
// R457: the envelope readers — the leaf module owns the wire key names and
// the field mapping, so BOTH renderers spell the daemon's shapes once.
import { currentProjectRow, readTaskRows } from "./rpcEnvelope.js";
// R379 — one-line reports for the RPCs the TUI fires on the user's
// behalf. Shared with the line renderer so the two cannot word the
// same answer differently.
import { formatRewind, formatSessionTokens, formatSetDefaultAgent } from "./rpcReports.js";
import { EFFORT_EFFECT, EFFORT_LEVELS, variantLine, type VariantInfo } from "./effort.js";
// R362 — the sentinel → intent contract. The slash dispatcher looks
// intents up here instead of hand-writing an `if (local === "__X__")`
// chain, so a sentinel can never be emitted without a declared owner
// on this renderer.
import { intentForSentinel, describeSentinel } from "./panelIntents.js";
// R370 — `sameCwd` / `partitionByCwd` for `/sessions`. String `===`
// on a path is not a cwd comparison: it is case- and separator-
// sensitive, which on Windows empties the list it is filtering.
import { partitionByCwd, cwdBasename, sameCwd } from "./cwdMatch.js";
// R388j — the shell draws the frame; a panel body draws the content,
// and every line is fitted to the content width so nothing can
// overflow the border.
import { fitRow } from "./components/PanelBody.js";
// R371: mounted on Ink for the first time. T-441 wrote this component
// in T-441 and nothing has imported it since.
import { ContextMeter } from "./components/ContextMeter.js";
// R373: the Ink half of `/workflow`. Line mode has had a workflow
// panel since R102; the registry row sat at `ink: 'unavailable'`
// because nobody wrote this one.
import { WorkflowPicker } from "./components/WorkflowPicker.js";
// R373: the pure part of the workflow list — normalising the daemon's
// envelope, and the empty-state copy. Kept out of this file so the
// gate can RUN it instead of grepping for it.
import { parseWorkflowListing } from "./workflowRows.js";
// R374: `/update` and `/update-deps`. The daemon has NO update RPC, so
// this panel reports the versions and the manual path instead of
// offering a button that cannot work.
import { UpdatePanel } from "./components/UpdatePanel.js";
import {
  buildUpdatePanel,
  updateVerbForSentinel,
  daemonVersionOf,
  scalarRows,
  UPDATE_ENDPOINTS,
  type UpdateFacts,
} from "./updateInfo.js";
import { TUI_VERSION } from "./version.js";
// R375: the run-control vocabulary — which daemon method carries
// "stop", "pause" and "continue", what params it takes, and what the
// user is told afterwards. Shared with the line renderer, so the two
// cannot drift (the same reason the update copy lives in a module).
import {
  RUN_STOP_METHOD,
  RUN_PAUSE_METHOD,
  runParams,
  runOutcome,
  runAlreadyInState,
  runNothingInFlight,
  type RunAction,
} from "./runControl.js";
// R387: what `/clear` does — the daemon method that starts a fresh
// conversation, the params it takes, and the sentence the user reads
// afterwards. Shared with the line renderer, so the two cannot drift:
// `/clear` used to really clear in line mode and print a no-op notice in
// Ink mode, and the two answers for one command is the defect.
import { runClear } from "./clearConversation.js";
import { formatSystemPrompt, formatSystemPromptSection } from "./prompt-formatter.js";
import { t, icon } from "./theme.js";
// R388o: the terminal's size, from ONE source. Every surface lays out
// for the SAME width, and the frame is pinned to the terminal's rows.
import { INPUT_PILL_ROWS, terminalSize, transcriptRows } from "./terminalGeometry.js";
// R388m: ONE width rule — columns are laid out in terminal CELLS,
// not characters. A CJK glyph is twice as wide as its length.
import { maxCells, padCells } from "./cellWidth.js";
// R420u (B28): the decomposition gauges — the leaf module owns the wire
// key names and the reader, so this renderer spells them once.
import { readDecompositionGauges, formatDecompositionBlock } from "./decompositionGauges.js";
// R452 (B53): the compression counters — the leaf module owns the wire
// key names and the reader, so this renderer spells them once too.
import { readCompressionMetrics, formatCompressionBlock } from "./compressionMetrics.js";
import { Header } from "./components/Header.js";
import { StatusBar } from "./components/StatusBar.js";
import { SddMode } from "./components/SddMode.js";
import { SddReview } from "./components/SddReview.js";
// R388k — SDD run discovery, shared with the line renderer. The runs live
// on disk, so the slug is DISCOVERED rather than remembered in session
// state (which dies with the process).
import { extractRuns, isActiveRun } from "./sddRun.js";
import { SubagentPanel } from "./components/SubagentPanel.js";
import { InputBox } from "./components/InputBox.js";
import { Scrollback } from "./components/Scrollback.js";
import { SubagentSpawnCards } from "./components/chat/SubagentSpawnCard.js";
import { HelpOverlay } from "./components/HelpOverlay.js";
import { Sidebar } from "./components/Sidebar.js";
import { SearchBar } from "./components/SearchBar.js";
import { ToastStack } from "./components/Toast.js";
// T-6-15..T-6-18: 3-column layout (left = session list,
// center = chat, right = details + todos + tokens).
import { SessionDetailsPanel } from "./components/session/SessionDetailsPanel.js";
import { TodoBoard, summaryOf } from "./components/todo/TodoBoard.js";
// R457: `StaleWarning` is GONE. It was imported here "so the host can
// mount it on demand", and the host never did -- the import was the only
// thing keeping the component alive, and the re-attach action it offered
// was `task/attach`, a method the daemon does not serve. The spec it
// carried (a stale badge and a re-attach prompt) is registered as a gap
// in `doc/tech-docs/gap-register-r419-backlog.md` (B52 #3), not faked.
import { ThemeProvider, useActiveTheme } from "./ThemeContext.js";
import { ThemePicker, type PickerTheme } from "./components/ThemePicker.js";
// R386: the theme registry IS the picker catalog. The TUI used to
// drive the picker from the `aethercode-themes` package — a SECOND
// vocabulary (`light` / `dark` / `solarized-light` / …) that had
// nothing to do with the palettes the TUI actually renders, and a
// `ThemeStore` whose `setActive()` wrote to `<UserHome>/.aethercode/
// theme.json` while the screen kept rendering the TUI's own colours.
// The package's themes are a light/dark model; the TUI's terminal
// surface is fixed and dark, so a light theme is not selectable here.
import {
  PALETTES,
  THEME_LABELS,
  THEME_NAMES,
  paletteIsDark,
  resolveThemeName,
  type ThemeName,
} from "./themes.js";
import { CommandPalette } from "./components/CommandPalette.js";
import { LogViewer } from "./components/LogViewer.js";
import { Welcome } from "./components/Welcome.js";
/* --- R362: the twelve previously-unmounted panels ------------------ */
import { MemoryPanel, type CompactProgress } from "./components/MemoryPanel.js";
import { ThreadSelector, type ThreadInfo } from "./components/ThreadSelector.js";
import { AgentSelector, type AgentEntry } from "./components/AgentSelector.js";
import { EffortPicker, type EffortEntry } from "./components/EffortPicker.js";
// R385: the Ink half of `/mode`. Bare `/mode` used to work only in the
// cmd.exe line mode; on Ink it fell through to the R362 fallback and
// told the user the command did not exist.
import { ModePicker } from "./components/ModePicker.js";
// R458: the model picker. The rows are the daemon's own (read by
// `src/modelRows.ts`), so the picker cannot offer a model the
// daemon does not have.
import { ModelSelector } from "./components/models/ModelSelector.js";
import { currentModelName, readModelRows } from "./modelRows.js";
// R459: the permission-preset catalogue. The rows are the daemon's own
// (read by `src/presetRows.ts`), so the picker cannot offer a preset
// the daemon does not publish -- and the "(current)" badge lights up
// on the daemon's word.
import { readActivePreset, readPresetRows, type PresetRow } from "./presetRows.js";
// R459: the preset picker itself -- the narrow-terminal fallback draws
// it too, so narrowing the terminal does not take the capability away.
import { PresetSelector } from "./components/permissions/PresetSelector.js";
// R482: the intent-profile catalogue. The rows are the daemon's own (read by
// `src/profileRows.ts`), so the picker cannot offer a profile the daemon
// does not publish -- and the "(current)" badge lights up on the daemon's
// word.
import { readProfileOverride, readProfilePickerRows, readProfileRows } from "./profileRows.js";
// R486: the daemon's VERDICT for the last turn.  Read from `getState` at
// boot and from every `run_start` frame, so the header shows what the
// daemon decided -- and WHY -- instead of leaving the user with "it did
// the wrong thing" and no explanation.
import { readVerdict, hasVerdict, verdictTurnLine } from "./verdictRows.js";
// R482: the profile picker itself.
import { ProfilePicker } from "./components/ProfilePicker.js";
// R388n — the CHECKPOINT menu (Claude Code's `/rewind` / `Esc Esc`
// menu). It offers the six actions; two of them ("Restore code",
// "Summarize from here") had no backend before R388n.
import {
  CheckpointMenu,
  CHECKPOINT_ACTION_INFO,
  type CheckpointAction,
  type CheckpointRow,
} from "./components/CheckpointMenu.js";
// R388r — the file-changes card's ACTIONS. The card renders this
// table and the app binds its keys, so the card cannot advertise a
// key that nothing handles.
// R388r — the diff counts and the grouping, so the app can find the
// card a key means.
import { fileCardEffect, fileCardEffectFor, type FileCardEffect } from "./fileCardActions.js";
import { fileChangeGroupIdAt, fileChangeOfTurnParts } from "./fileChanges.js";
// R388s — the checkpoint PREVIEW: what restoring a point would change.
import { checkpointPreviewOf } from "./checkpointPreview.js";
// R388k — `/help` as a filterable LIST projected from the one command
// catalog, instead of a truncated wall of text.
import { CommandHelpPanel } from "./components/CommandHelpPanel.js";
// R385: the one permission-mode catalog — the same list the picker
// shows, the status pill badges and the toast blurb all read.
import { MODE, permissionModeBlurb, type PermissionModeName } from "./permissionModes.js";
// R388l: the permission comment box. Claude Code lets the user attach
// a free-text comment to a permission answer; the comment reaches the
// model. The pure logic lives in its own module so a gate script can
// import it (a `.tsx` component cannot be imported by a Node gate).
import {
  armDecision,
  DECISION_KEYS,
  DEFAULT_ARMED_DECISION,
  newCommentBox,
  NUMBERED_DECISION_KEYS,
  permissionResponseParams,
  resolveDecisionKey,
} from "./permissionComment.js";
// ★ R477: the CONSENT MATRIX the daemon publishes for an ask -- the
// ANSWERS the user may pick.  The daemon owns the list; the TUI asks it
// which key means what instead of keeping a second copy of the answers.
import { findOptionByHotkey, readPermissionOptions } from "./permissionOptions.js";
// R388m: the permission DEADLINE contract — the daemon publishes the
// expiry, the client counts down on it, and every renderer denies for
// "nobody can approve" with the SAME words.
import {
  readDeadline,
  nobodyCanApproveReason,
  PERMISSION_COUNTDOWN_MS,
} from "./permissionDeadline.js";
// R444: the rule table's verdict — why the daemon is asking. Same
// reason as the deadline above: the decision of what the card says
// lives in a pure module a gate script can import.
import { readPermissionWhy } from "./permissionWhy.js";
import { CwdSwitcher, makeStatValidator } from "./components/CwdSwitcher.js";
import { WorktreePanel } from "./components/WorktreePanel.js";
import {
  GrantsManager,
  filterGrants,
  groupGrantsByScope,
  formatGrantLine,
  type Grant,
} from "./components/permissions/GrantsManager.js";
import { McpViewer, type ServerInfo } from "./components/McpViewer.js";
import { NotificationCenter, type PendingNotification } from "./components/NotificationCenter.js";
import * as fs from "node:fs";

export interface TuiOptions {
  jar: string;
  cwd: string;
  javaBin: string;
  jvmArgs: string[];
  model?: string;
  noColor?: boolean;
}

/**
 * The tool's INPUT map, as a JSON string.
 *
 * <p>★ THE MAP IS KEPT AS A MAP ★ The diff counts are derived from the
 * input's FIELDS — `content`, `old_string`, `new_string` — so the
 * structure has to survive. A stringified blob would have to be
 * re-parsed to get at those fields, and a truncated or re-serialized
 * blob would give the wrong counts.
 *
 * @param input the wire value
 * @returns the JSON text, or undefined when there is no input
 */
function serializeToolInput(input: unknown): string | undefined {
  if (input === undefined || input === null) return undefined;
  if (typeof input === "string") return input;
  try {
    return JSON.stringify(input);
  } catch {
    // A value that cannot be serialized (a cycle, a BigInt) must not
    // take the whole turn down.
    return undefined;
  }
}

/**
 * The tool's RESULT, as text.
 *
 * <p>The daemon sends the result under `content`, and it may be a
 * string or a structured value. Both are accepted.
 *
 * @param content the wire value
 * @returns the text, or undefined when there is no result
 */
function serializeToolResult(content: unknown): string | undefined {
  if (content === undefined || content === null) return undefined;
  if (typeof content === "string") return content;
  try {
    return JSON.stringify(content);
  } catch {
    return undefined;
  }
}

function handleStreamEvent(dispatch: (a: Action) => void, ev: Record<string, unknown>): void {
  const t = ev.type as string | undefined;
  switch (t) {
    case "run_start":
      // R486: the daemon's verdict for THIS turn.  The frame carries the
      // intent, its label, its reason, the resolved profile and the pin --
      // the same seven fields `getState` publishes, so ONE reader parses
      // both and the header cannot show a verdict the daemon never made.
      //
      // ★ A RUN WITHOUT A VERDICT MUST NOT ERASE THE LAST ONE ★ the
      // desktop's store already has this guard (`if (k || p)`): a
      // subagent's inner loop emits a run_start with no verdict, and
      // replacing the verdict with it would wipe the user's turn's
      // verdict in the middle of the run.
      const verdictRow = readVerdict(ev);
      if (hasVerdict(verdictRow)) {
        dispatch({ type: "setVerdict", verdict: verdictRow });
        // ★ R491: THE REASON TRAVELS WITH THE TURN ★ the header's chip
        //   carries only the "what" now -- a narrow terminal drops a
        //   chip's tail, and the tail used to be the reason, which is
        //   the part the user needs exactly when the verdict looks
        //   wrong.  => ⇒ the turn's own line (what it was about, and
        //   why) goes into the scrolling area, where it belongs to that
        //   turn and the width is not a constraint.
        const turnLine = verdictTurnLine(verdictRow);
        if (turnLine) {
          dispatch({ type: "sideNote", kind: "verdict", message: turnLine });
        }
      }
      dispatch({ type: "streamStart" });
      break;
    case "text_delta":
      dispatch({ type: "streamText", text: String(ev.text ?? "") });
      break;
    case "tool_use_start":
      // ★ THE FIELD IS `input`, NOT `args` ★
      //
      // The daemon's `eventToMap` sends {type, id, name, input}. The
      // Ink renderer read `ev.args` — a field the daemon NEVER sends —
      // so every tool card was a nearly empty box with the tool's
      // name and nothing else. The line renderer read `ev.input`
      // correctly, which is why only the Ink path was broken.
      //
      // Both spellings are accepted, because a daemon that predates
      // the fix may send the other one — and a card that shows
      // nothing is worse than one that shows the wrong field.
      dispatch({
        type: "streamToolStart",
        name: String(ev.name ?? "?"),
        args: serializeToolInput(ev.input ?? ev.args),
      });
      break;
    case "tool_result":
      // ★ AND THE RESULT FIELD IS `content` ★ (the daemon sends
      // {type, id, content, isError}).
      dispatch({
        type: "streamToolEnd",
        name: String(ev.id ?? "?"),
        isError: Boolean(ev.isError),
        result: serializeToolResult(ev.content ?? ev.result),
      });
      break;
    case "run_end":
      // capture the cost for the sparkline.
      const evCost = (ev.usage as { costUsd?: number } | undefined)?.costUsd;
      if (typeof evCost === "number" && Number.isFinite(evCost)) {
        dispatch({ type: "pushCost", cost: evCost });
      }
      dispatch({
        type: "streamEnd",
        stopReason: String(ev.stopReason ?? "end_turn"),
        // R383: hand the daemon's OWN verdict + kind to the reducer.
        //
        // The stopReason is decorated ("error: <class>: <msg>"), so the
        // reducer must not re-derive the outcome from it — that is how an
        // upstream 500 became a green "✓ ready" (the old rule matched
        // "error_" with an underscore; the engine emits "error:" with a
        // colon). The daemon already knows: `isError` is the verdict
        // (R750d) and `stopKind` the canonical kind (R383).
        stopKind: typeof ev.stopKind === "string" ? ev.stopKind : undefined,
        isError: ev.isError === true ? true : undefined,
        usage: ev.usage as { input?: number; output?: number; costUsd?: number } | undefined,
      });
      break;
    case "side_note":
      dispatch({
        type: "sideNote",
        kind: String(ev.kind ?? "note"),
        message: String(ev.message ?? ""),
      });
      break;
    case "plan":
      dispatch({
        type: "plan",
        items: Array.isArray(ev.items) ? ev.items.map((x) => String(x)) : [],
      });
      break;
    /**
     * R389 — the model opened a sub-task.
     *
     * <p>The daemon sends `{type:"sub_task_start", taskId, subTaskId,
     * content, status}` (see `AetherCodeMethods.eventToMap`). Until
     * R389 the TUI dropped these on the floor — the `default: break`
     * at the bottom of this switch — so the daemon's own statement of
     * "this is the task I am working on" never reached the screen.
     * The desktop rendered it as a `##` heading with a `结果` footer.
     */
    case "sub_task_start":
      dispatch({
        type: "subTaskStart",
        taskId: Number(ev.taskId ?? 0),
        subTaskId: String(ev.subTaskId ?? ""),
        content: String(ev.content ?? ""),
        status: String(ev.status ?? "pending"),
      });
      break;
    /** R389 — the model closed a sub-task, with an optional summary. */
    case "sub_task_end":
      dispatch({
        type: "subTaskEnd",
        taskId: Number(ev.taskId ?? 0),
        subTaskId: String(ev.subTaskId ?? ""),
        status: String(ev.status ?? "completed"),
        summary: typeof ev.summary === "string" ? ev.summary : undefined,
      });
      break;
    default:
      break;
  }
}

/**
 * send a permission decision back to the daemon. Wraps the
 * `permissionResponse` RPC call and ALSO issues a
 * `permissionPolicyOverride` when the user picks a remembered
 * scope (T / P / U / N). The override registers a rule in the
 * engine's ProjectPermissionPolicy so the next call to the same
 * tool / target auto-resolves without an ask.
 *
 * Mapping:
 *   A — allow once
 *   T — allow for this task (session-scope rule, future calls in
 *       the current task skip the ask)
 *   P — allow for this project (project-scope rule, persisted to
 *       .aethercode/permissions.json)
 *   U — allow for this user (user-scope rule, persisted to
 *       ~/.aethercode/projects/<hash>/permissions.json)
 *   D — deny once
 *   N — deny and remember for this tool (session-scope deny rule)
 *
 * <p><b>R388l — the optional comment.</b> The user may attach a free-text
 * comment to their answer ("yes, but write to /tmp first", "no — use the
 * read-only tool"). The comment travels in its OWN wire field, separate
 * from `reason` (the mechanical audit trail): the daemon needs to be able
 * to present the human sentence to the model without dressing boilerplate
 * up as the user's voice. A reply with no comment produces byte-identical
 * params to the pre-R388l reply.
 */
/**
 * R388m — the pending permission COUNTDOWN timers, keyed by requestId.
 *
 * <p>Each timer denies its ask when the deadline passes. A timer MUST be
 * cleared when the user answers first — otherwise the timer fires later,
 * finds the ask already resolved, and keeps the event loop alive for the
 * rest of the session. Clearing it is also just correct: one ask, one
 * timer.
 *
 * <p>★ WHY A MODULE-LEVEL REGISTRY ★
 *
 * <p>The alternative — threading the map through every call site as a
 * 7th positional parameter — turned each call into nine lines and broke
 * the R388l gate's anchor on `replyPermission(client, ask, "allow"`.
 * The registry has exactly ONE owner (the permission flow), so a module
 * level is the honest scope: a React ref would have to be threaded
 * through a module-level function for no benefit.
 */
const permissionExpiryTimers = new Map<string, ReturnType<typeof setTimeout>>();

/** Cancel the countdown timer for an ask, if one is armed. */
function cancelPermissionExpiry(requestId: string): void {
  const t = permissionExpiryTimers.get(requestId);
  if (!t) return;
  clearTimeout(t);
  permissionExpiryTimers.delete(requestId);
}

/**
 * R388n: the ANSWER a permission reply carries.
 *
 * <p>★ WHY AN OBJECT, AND NOT MORE POSITIONAL PARAMETERS ★
 *
 * <p>`replyPermission` already had six positional parameters, and the
 * mode would have been the seventh. R388m's own lesson was about
 * exactly this shape: a 7th positional parameter turned every call site
 * into nine lines, and the fix was to move the data to where it belongs
 * (a module-level registry) instead of threading it.
 *
 * <p>The decision's parts — the decision, the scope it installs, the
 * comment, the mode it switches to — are ONE answer. They travel
 * together, they are produced together (the registry entry), and they
 * are consumed together (the wire). Passing them as four loose
 * arguments lets the call site pair a scope with the WRONG decision.
 *
 * <p>So the answer is an OBJECT, and the call site names its parts.
 */
interface PermissionAnswer {
  decision: "allow" | "deny" | "always_allow" | "always_deny";
  /** The scope a remembered decision installs, if any. */
  rememberScope?: "session" | "project" | "user";
  /** The user's own words, if any. */
  comment?: string;
  /** The permission mode the answer switches the session to, if any. */
  mode?: PermissionModeName;
  /**
   * ★ R477: the index of the PUBLISHED answer the user picked.  The
   * daemon looks it up in its own list, so the answer cannot name an
   * answer that was never offered.
   */
  optionIndex?: number;
}

function replyPermission(
  client: JsonRpcClient,
  ask: PermissionAsk,
  answer: PermissionAnswer,
  dispatch: (a: Action) => void,
): void {
  const { decision, rememberScope, comment, mode, optionIndex } = answer;
  // R388m: the user answered — cancel this ask's countdown timer.
  cancelPermissionExpiry(ask.requestId);
  void client
    .request(
      "permissionResponse",
      permissionResponseParams(
        ask.requestId,
        decision,
        rememberScope,
        comment,
        "TUI",
        undefined,
        mode,
        // ★ R477: the index of the published answer, when the daemon
        // published a matrix.
        optionIndex,
      ),
    )
    .catch((e: Error) => {
      dispatch({ type: "log", message: `permission reply failed: ${e.message}` });
    });
  // R388n: the "yes, and switch to auto mode" answer.
  //
  // The mode change is a SECOND RPC, issued AFTER the permission
  // reply — deliberately not chained onto it. Two reasons:
  //
  //  1. The reply is what unblocks the model. If the mode change were
  //     chained, a failing `setPermissionMode` would delay (or fail)
  //     the approval — the user said YES and the tool still did not
  //     run. The approval must not depend on a cosmetic follow-up.
  //  2. The daemon's `setPermissionMode` answers with the mode it
  //     ACTUALLY applied (`PermissionMode.valueOf` resolution), so the
  //     toast can report the daemon's word rather than the client's
  //     request — R377's rule, unchanged.
  //
  // Both requests are fire-and-forget with independent failure
  // reports: a failed mode change must not look like a failed
  // approval, and vice versa.
  if (mode) {
    void client
      .request("setPermissionMode", { mode })
      .then((res) => {
        const r = res as { ok?: boolean; mode?: string; error?: string } | null | undefined;
        if (r && r.ok === false) {
          dispatch({
            type: "pushToast",
            kind: "err",
            text: `permission mode not changed — ${r.error ?? "the daemon refused it"}`,
          });
          return;
        }
        // Report the mode the daemon RESOLVED, never the one we asked
        // for — the daemon's answer is the only claim about what is in
        // force (R377).
        const applied = r?.mode ?? mode;
        dispatch({ type: "setPermissionMode", mode: applied });
        dispatch({
          type: "pushToast",
          kind: applied === MODE.DEFAULT ? "info" : "ok",
          text: `mode → ${applied}: ${permissionModeBlurb(applied)}. Run /mode to change again.`,
        });
      })
      .catch((e: Error) => {
        dispatch({
          type: "pushToast",
          kind: "err",
          text: `permission mode not changed — ${(e as Error).message}`,
        });
      });
  }
  // ★ R477: THE DAEMON REMEMBERS IT ★ the "from now on" half of the
  // answer used to be a SECOND rpc: the client sent
  // `permissionPolicyOverride` after the reply, so the scope had to
  // survive a second hop -- and the daemon's own `PermissionDecision.isPersist`
  // was never read, so the answer itself arrived WITHOUT its scope.
  // The answer now carries the scope and the daemon installs the rule
  // itself: ONE door, and the client cannot install a rule the answer
  // did not mean.  (The rule's TARGET -- the command / path the answer
  // applies to -- is derived by the daemon from the ask it published,
  // so there is one derivation of it instead of one per client.)
  // clear the inline permission prompt once
  // the user has chosen an option. The card is
  // unmounted by the reducer's permissionClear case.
  dispatch({ type: "permissionClear" });
}

/** insert a finished subagent's result (or
 *  short note for failed / cancelled) into the
 *  input box. The user can edit before sending.
 *  Mirrors the desktop's "insert result" button on
 *  the SubagentPanel. */
function cancelSubagent(
  jobId: string,
  state: State,
  client: JsonRpcClient,
  dispatch: (a: Action) => void,
): void {
  const job = state.subagentJobs[jobId];
  if (!job || job.status !== "RUNNING") {
    dispatch({ type: "pushToast", kind: "warn", text: `subagent ${jobId} is not running` });
    return;
  }
  dispatch({ type: "pushToast", kind: "info", text: `cancelling subagent ${jobId}…` });
  void (async () => {
    try {
      const r = (await client.request("subagentCancel", { jobId })) as
        { ok?: boolean; cancelled?: boolean; alreadyFinished?: boolean } | null | undefined;
      if (r?.alreadyFinished) {
        dispatch({ type: "pushToast", kind: "warn", text: `subagent ${jobId} already finished` });
      } else if (r?.cancelled) {
        dispatch({ type: "pushToast", kind: "ok", text: `cancelled subagent ${jobId}` });
      } else {
        dispatch({ type: "pushToast", kind: "warn", text: `subagent ${jobId}: nothing to cancel` });
      }
    } catch (e: any) {
      dispatch({
        type: "pushToast",
        kind: "err",
        text: `cancel failed: ${e?.message ?? String(e)}`,
      });
    }
  })();
}

function insertSubagentResult(jobId: string, state: State, dispatch: (a: Action) => void): void {
  const job = state.subagentJobs[jobId];
  if (!job) {
    dispatch({ type: "pushToast", kind: "warn", text: `subagent ${jobId} not found` });
    return;
  }
  let text = "";
  if (job.status === "COMPLETED" && job.resultText) {
    text = job.resultText;
  } else if (job.status === "FAILED") {
    text = `[subagent ${jobId} failed: ${job.summary || "no detail"}]`;
  } else if (job.status === "CANCELLED") {
    text = `[subagent ${jobId} was cancelled; result not available]`;
  } else {
    dispatch({ type: "pushToast", kind: "warn", text: `subagent ${jobId} is still running` });
    return;
  }
  dispatch({ type: "setInput", text });
  dispatch({ type: "closeSubagentPanel" });
  dispatch({ type: "pushToast", kind: "info", text: `inserted subagent ${jobId} result` });
}

/**
 * R362 — one-line preview for a queued prompt in the strip above the input
 * box. Collapses newlines so a multi-line prompt does not break the row, and
 * clips to the terminal width so the strip never wraps into the transcript.
 */
function truncateForQueue(text: string, max = 56): string {
  const flat = text.replace(/\s+/g, " ").trim();
  if (flat.length <= max) return flat;
  return `${flat.slice(0, max - 1)}…`;
}

/* ===================================================================
 * R362 — Ink panel host
 *
 * Twelve components sat behind slash-command sentinels that no
 * renderer claimed, so `/memory` printed `__MEMORY_PANEL__:project`
 * to the screen. This block is everything needed to mount them:
 * a registry-driven claim in `handleSubmit`, one fetch effect, one
 * shared modal shell, and the per-panel prop wiring.
 * =================================================================== */

/** `PanelIntent.id` (panelIntents.ts) → the `PanelId` the reducer
 *  stores. Two tables keyed by the same string would be exactly the
 *  drift the registry exists to prevent, so keep this next to it. */
const PANEL_BY_INTENT: Record<string, PanelId> = {
  "memory-panel": "memory",
  "thread-selector": "threads",
  // R370: same panel as `thread-selector` on purpose. `/threads`
  // lists everything the daemon knows; `/sessions` lists this
  // cwd's sessions. The difference is `State.panelCwdOnly`, not the
  // component, not the fetch, and not the continuation.
  "session-picker": "threads",
  "todo-board": "todos",
  "agent-selector": "agents",
  "effort-picker": "effort",
  "cwd-switcher": "cwd",
  "grants-manager": "grants",
  "notification-center": "notifications",
  "mcp-viewer": "mcp",
  // R371: the row that R362 shipped as a `no-command` placeholder.
  "context-meter": "context",
  // R373: the row R365 re-derived as "line mode has a real frame,
  // Ink has none". This is the Ink half.
  "workflow-picker": "workflows",
  // R374: `/update`, `/update install` and `/update-deps` share ONE
  // panel; the verb (a flag, written at openPanel) says which
  // operation the panel is about.
  "update-available": "update",
  // R385: bare `/mode`. Line mode has had this picker since R352; the
  // Ink side fell through to the "no panel for that command" fallback
  // and reported a feature that worked one keystroke away in the
  // other renderer as missing.
  "mode-picker": "mode",
  // R388k: `/help` as a filterable LIST. The sentinel goes through the
  // GENERIC panel claim below (intentForSentinel -> PANEL_BY_INTENT ->
  // openPanel), so it needs no special case here — and that is the
  // point: one path claims every panel, so a new one cannot forget to
  // register.
  "command-help": "help",
  // R388c: the git worktree lifecycle. The daemon owns the isolation
  // VERDICT — the panel displays `isolated` and never derives it.
  "worktree-panel": "worktrees",
  // R388n: the checkpoint menu (Claude Code's `/rewind` menu).
  "checkpoint-menu": "checkpoints",
  // R458: the model picker.
  "model-picker": "model",
  // R482: the intent-profile picker.
  "profile-picker": "profile",
};

/** Intents whose panel row list is scoped to the active cwd. Kept as
 *  an explicit set rather than an `id === "session-picker"` test at
 *  the call site, so adding a third cwd-scoped intent is a one-line
 *  change and the `openPanel` call site stays a lookup. */
const CWD_SCOPED_INTENTS = new Set(["session-picker"]);

/** Per-panel chrome copy. The shell renders the `title` and
 *  `hint`; `loading` names the RPC in flight so the pending row
 *  says WHAT is loading, not just "loading". */
const PANEL_META: Record<PanelId, { title: string; hint: string; loading: string }> = {
  model: {
    title: "Model",
    // The component prints its own hint (from `componentKeys.ts`),
    // so the shell's copy stays empty -- two hints would be two
    // copies of the same truth.
    hint: "",
    loading: "listing models",
  },
  profile: {
    title: "Profile",
    // R482: same rule as the model picker -- the component prints its
    // own hint.
    hint: "",
    loading: "listing profiles",
  },
  memory: {
    title: "Memory",
    hint: "1/2/3 or ←/→ scope · ↑/↓ select · Enter edit · c compact",
    loading: "reading memory",
  },
  threads: {
    title: "Threads",
    hint: "type to filter · ↑/↓ or j/k navigate · Enter switch · Esc cancel",
    loading: "listing sessions",
  },
  todos: {
    title: "TODO board",
    hint: "j/k or ↑/↓ navigate · Enter expand · g/G top/bottom",
    loading: "loading todos",
  },
  agents: {
    title: "Agents",
    hint: "type to filter · ↑/↓ or j/k navigate · Enter make active · Ctrl+S default",
    loading: "listing agents",
  },
  effort: {
    title: "Reasoning effort",
    hint: "↑/↓ or j/k navigate · Enter set · Esc cancel",
    loading: "loading effort levels",
  },
  cwd: {
    title: "Working directory",
    hint: "type an absolute path · Enter switch · Esc cancel",
    loading: "validating path",
  },
  grants: {
    title: "Consents",
    hint: "↑/↓ or j/k navigate · r revoke · 1-4 scope filter",
    loading: "listing grants",
  },
  notifications: {
    title: "Notifications",
    hint: "↑/↓ or j/k navigate · Enter select · Tab settings · Esc close",
    loading: "loading notifications",
  },
  mcp: {
    title: "MCP servers",
    hint: "↑/↓ or j/k navigate · Enter sign in · Ctrl+R reconnect",
    loading: "listing MCP servers",
  },
  // R371: no `loading` copy is needed — this panel renders from state
  // the 15 s poll already fills, and inventing a spinner here would
  // flash on every tick.
  context: {
    title: "Context",
    hint: "Esc close · /context re-reads on a 15 s tick",
    loading: "reading the context window",
  },
  // R373: `/workflow`. The hint names the two actions the panel
  // actually has — navigate and run — because a hint that lists
  // keys the component does not handle is how a picker ends up
  // advertising a filter it never had.
  workflows: {
    title: "Workflows",
    hint: "↑/↓ (j/k): navigate · Enter: run · Esc close",
    loading: "listing workflows",
  },
  // R374: the update panel. The hint names the ONE action it has —
  // print the changelog — because a hint that lists keys the panel
  // does not handle is how a surface ends up advertising a button it
  // never had.
  update: {
    title: "Update",
    hint: "Enter: show the changelog URL · Esc close",
    loading: "asking the daemon about updates",
  },
  // R385: the permission-mode picker. The hint names the three
  // actions the panel has — navigate, set, cancel — and the loading
  // copy is honest: this panel reads the mode the daemon already
  // reported, so it never has anything to fetch.
  mode: {
    title: "Permission mode",
    hint: "↑/↓ or j/k navigate · Enter set · Esc cancel",
    loading: "reading the current permission mode",
  },
  // R388k: the command reference, as a LIST. The hint names the four
  // actions the panel has — filter, navigate, run, close — and the
  // loading copy is honest: the rows come from the command catalog
  // compiled into the TUI, so there is nothing to fetch.
  help: {
    title: "Commands",
    hint: "type to filter · ↑/↓ navigate · Enter run · Esc close",
    loading: "listing the commands",
  },
  worktrees: {
    title: "Worktrees",
    hint: "n new · m merge target · d remove · Enter merge · Esc cancel",
    loading: "reading the daemon's worktrees",
  },
  // R388n: the checkpoint menu. The hint names the TWO questions the
  // menu asks — which point, and which action — because the panel has
  // a Tab that switches between them. A hint that listed only one
  // would leave the second list unexplainable.
  checkpoints: {
    title: "Rewind",
    hint: "Tab switch list · ↑/↓ navigate · Enter choose · 1-6 action · Esc close",
    loading: "reading the session's checkpoints",
  },
};

/** Strip the argument suffix from a sentinel: `__MCP_LOGIN__:github`
 *  → `__MCP_LOGIN__`. The registry keys on the bare token; several
 *  commands pass a target after a colon. */
function bareSentinel(s: string): string {
  const i = s.indexOf(":");
  return i < 0 ? s : s.slice(0, i);
}

/**
 * MemoryPanel's scope union is `global | project | session`, but the
 * daemon's `MemoryScope` enum is `USER | PROJECT | SESSION` — the
 * cross-project layer is called "global" in the panel and "USER" on
 * the wire. Anything sent as `"GLOBAL"` comes back as an unknown
 * scope. This map is the only place the two vocabularies meet.
 */
const MEMORY_WIRE_SCOPE: Record<MemoryScopeId, string> = {
  global: "USER",
  project: "PROJECT",
  session: "SESSION",
};

/** Panel width from the live terminal, minus the shell's own frame.
 *  80 columns is the hard floor the layout is designed against; the
 *  cap stops the panel from becoming a letterboxed island on a 4K
 *  terminal. */
function panelWidthFor(cols: number): number {
  return Math.max(52, Math.min(cols - 4, 100));
}

/**
 * Minimum terminal width at which `GrantsManager`'s 3-column layout
 * still fits: left 36 + right 32 + both inner borders/padding +
 * margins + the outer frame ≈ 112. Below it we render
 * `GrantsCompact` instead.
 */
const GRANTS_WIDE_MIN_COLS = 112;

/** Horizontal rule exactly `n` cells wide, for the shell dividers. */
function rule(n: number): string {
  return "─".repeat(Math.max(4, n));
}

/** Stable across renders — CwdSwitcher's validation effect lists
 *  `validate` in its dependency array, so a fresh closure each
 *  render would loop forever. */
const CWD_VALIDATE = makeStatValidator((p: string) => {
  try {
    return fs.statSync(p);
  } catch {
    return null;
  }
});

/** Static reasoning-effort catalog.
 *
 *  R377: this used to carry the note "the daemon exposes no effort
 *  RPC (verified against `AetherCodeMethods`' method registry — there
 *  is neither a read nor a write path for it)". The verification was
 *  real; the conclusion was not. The registry does not contain the
 *  word "effort" — it contains a SYNONYM: `switchVariant`, the
 *  daemon's "per-model effort / quality preset" (`Variant`), which has
 *  been registered on both transports since R285. The TUI was the only
 *  renderer refusing a feature the desktop has been driving all along.
 *
 *  The catalog is still static — the daemon publishes the ACTIVE
 *  preset (`listAvailableModels` → `activeVariant`) but not the list
 *  of available ones — so the four canonical levels are the ones the
 *  daemon's bundled presets define. */
const EFFORT_CATALOG: ReadonlyArray<EffortEntry> = EFFORT_LEVELS.map((id) => ({
  label: id,
  id,
  description: EFFORT_EFFECT[id],
}));

/* ------------------------- wire normalisers ------------------------ */

/** The daemon is the source of truth for the wire shape, but the
 *  three "list" RPCs have grown optional fields over time. Each
 *  normaliser therefore reads the canonical key first and falls
 *  back rather than throwing — a renamed field should degrade one
 *  column, not blank the panel. */

function normalizeMemoryRow(raw: unknown, i: number): MemoryRow {
  const r = (raw ?? {}) as Record<string, unknown>;
  const k = String(r.kind ?? "fact");
  const kind = k === "rule" || k === "change" || k === "breadcrumb" ? k : "fact";
  return {
    id: String(r.id ?? r.entryId ?? r.key ?? `mem-${i}`),
    kind,
    key: r.key == null ? undefined : String(r.key),
    value: String(r.value ?? r.text ?? r.description ?? r.body ?? ""),
    ts: Number(r.ts ?? r.updatedAt ?? r.createdAt ?? 0),
    source: String(r.source ?? r.scope ?? r.origin ?? "—"),
    tags: Array.isArray(r.tags) ? r.tags.map(String) : [],
  };
}

/** R370 — `listSessions` sends `lastUsedAt` as EPOCH MILLIS (a JSON
 *  number, from `SessionInfo.lastModified()`), not a formatted
 *  string, and sends NO `updatedAt` / `lastActiveAt` at all. The old
 *  reader (`r.updatedAt ?? r.lastActiveAt`) therefore resolved to
 *  `""` for every row, every time — a field that is structurally
 *  incapable of being non-empty. Render it as an age instead, and
 *  only when the wire actually carried one. */
function formatAge(raw: unknown, now: number): string {
  const ms = typeof raw === "number" ? raw : Number(raw);
  if (!Number.isFinite(ms) || ms <= 0) return "";
  const d = now - ms;
  if (d < 0) return "just now";
  const min = Math.floor(d / 60_000);
  if (min < 1) return "just now";
  if (min < 60) return `${min}m ago`;
  const hr = Math.floor(min / 60);
  if (hr < 24) return `${hr}h ago`;
  const day = Math.floor(hr / 24);
  if (day < 30) return `${day}d ago`;
  const mo = Math.floor(day / 30);
  if (mo < 12) return `${mo}mo ago`;
  return `${Math.floor(mo / 12)}y ago`;
}

function normalizeThreadRow(raw: unknown, i: number, now: number): ThreadRow {
  const r = (raw ?? {}) as Record<string, unknown>;
  return {
    threadId: String(r.sessionId ?? r.id ?? r.threadId ?? `session-${i}`),
    agentName: String(r.agentName ?? r.agent ?? "primary"),
    messages: Number(r.messageCount ?? r.messages ?? r.count ?? 0) || 0,
    createdAt: formatAge(r.createdAt, now),
    updatedAt: formatAge(r.lastUsedAt ?? r.updatedAt ?? r.lastActiveAt, now),
    prompt: String(r.title ?? r.prompt ?? r.summary ?? r.firstPrompt ?? r.preview ?? ""),
    cwd: String(r.cwd ?? r.workingDirectory ?? ""),
    gitBranch: r.gitBranch == null ? undefined : String(r.gitBranch),
    // R388n: the size. The daemon has always sent it; the TUI never
    // read it. `sizeBytes` is a number on the wire.
    sizeBytes: r.sizeBytes == null ? undefined : Number(r.sizeBytes),
  };
}

/**
 * R388n: normalise one checkpoint row from the daemon.
 *
 * <p>The row's `files` are the files the session touched up to that
 * point. Each one says whether it can be restored (`restorable` — a
 * binary file cannot) and whether the session CREATED it (`created` —
 * a restore deletes it rather than writing it back).
 */
function normalizeCheckpointRow(raw: unknown): CheckpointRow {
  const r = (raw ?? {}) as Record<string, unknown>;
  const files = Array.isArray(r.files) ? r.files : [];
  return {
    id: String(r.id ?? ""),
    userMessageIndex: Number(r.userMessageIndex ?? 0) || 0,
    summary: String(r.summary ?? ""),
    files: files.map((f) => {
      const fr = (f ?? {}) as Record<string, unknown>;
      return {
        path: String(fr.path ?? ""),
        name: String(fr.name ?? fr.path ?? "?"),
        restorable: Boolean(fr.restorable),
        created: Boolean(fr.created),
      };
    }),
    // R388s: the PREVIEW — what restoring this point would change.
    // Absent is null, and null is NOT "nothing would change": it is a
    // point we know nothing about (an older daemon, or a fetch that
    // predates R388s).
    preview: checkpointPreviewOf(raw),
  };
}

function normalizeGrantRow(raw: unknown, i: number): GrantRow {
  const r = (raw ?? {}) as Record<string, unknown>;
  const s = String(r.scope ?? "session");
  const scope: GrantRow["scope"] = s === "project" || s === "user" ? s : "session";
  return {
    id: String(r.id ?? r.grantId ?? `grant-${i}`),
    scope,
    scopeId: String(r.scopeId ?? r.target ?? r.tool ?? "—"),
    category: String(r.category ?? r.tool ?? "—"),
    decision: String(r.decision ?? "allow") === "deny" ? "deny" : "allow",
    reason: String(r.reason ?? ""),
    createdAt: Number(r.createdAt ?? r.createdAtMs ?? r.ts ?? 0) || 0,
    expiresAt: r.expiresAt == null ? null : Number(r.expiresAt),
  };
}

/** Turn `{ ok: false, error }` daemon envelopes into a message
 *  instead of rendering them as an empty list. */
function envelopeError(v: unknown): string | null {
  if (v && typeof v === "object") {
    const r = v as Record<string, unknown>;
    if (r.ok === false) return String(r.error ?? r.reason ?? "the daemon rejected the request");
  }
  return null;
}

/**
 * R374: is this the daemon saying "I have no such method"?
 *
 * -32601 is JSON-RPC's `METHOD_NOT_FOUND`. The daemon's error object
 * carries the CODE, so check the code — not the message. A
 * message-substring test would also match a timeout whose text
 * happened to contain "method not found", and would silently stop
 * matching if the daemon reworded its message.
 */
function isMissingMethod(e: unknown): boolean {
  return e instanceof RpcCallError && e.code === -32601;
}

/* --------------------------- the shell ---------------------------- */

/**
 * The shared modal chrome. Every R362 panel renders inside this so
 * the twelve surfaces read as one family: same rounded frame, same
 * brand title bar, same hint line, same pending / error / notice
 * row, same Esc affordance.
 *
 * Esc is handled HERE as well as by each component. Two components
 * (`GrantsManager`, `TodoBoard`) have no Esc branch of their own,
 * and Ink's `useInput` fans every keystroke out to every mounted
 * hook — so this is the safety net, and a component that also
 * closes on Esc simply dispatches the same idempotent action twice.
 *
 * ================= R388j — THE SHELL IS THE ONLY FRAME =================
 *
 * Before this round the shell drew a `round` frame and the panel
 * component inside it drew its OWN `double` frame. The result was
 * two nested boxes:
 *
 *     ╭────────────────────────────────╮
 *     │ ◆ Threads          esc close   │
 *     │ ╔════════════════════════════╗ │
 *     │ ║║                          ║ │
 *     │ ║  ◆ Sessions in AetherCode  ║ │   ← the title ran INTO the border
 *     │ ║   D:\work\...             ║ │
 *     │ ╚════════════════════════════╝ │
 *     ╰────────────────────────────────╯
 *
 * Four defects, all of them the same defect seen from a different
 * angle:
 *
 *   1. The inner frame's own border was DOUBLED (`║║`) — the
 *      component's border cells and the shell's padding cells
 *      landed on top of each other.
 *   2. The inner frame was WIDER than the space the shell gave
 *      it, so its right border was pushed off the edge.
 *   3. The title line OVERFLOWED the inner frame and overlapped
 *      the shell's border.
 *   4. The notice line ("! 0 of 50 sessions…") wrapped PAST the
 *      shell's right border.
 *
 * The fix is structural, not cosmetic: **the shell owns the frame
 * and the component owns the content.** A component that wants a
 * box (a tool card, a permission card) draws its own; a panel does
 * not.
 *
 * ================= THE WIDTH CONTRACT =================
 *
 * The shell now publishes the CONTENT width — the number of cells
 * available between the two border columns, after the shell's own
 * padding — and panels lay their rows out to that number. Without
 * this contract every panel guesses, and a guess that is one cell
 * too wide shoves the border off the edge.
 *
 * `inner` is the value every panel's row-width maths must use. It
 * is passed DOWN to the components that lay out rows.
 */
const PanelShell: React.FC<{
  title: string;
  /**
   * Optional. Six of the nine components already print their own
   * keymap line under their title, so passing their hint here would
   * render the same sentence twice. The shell only supplies a hint
   * for the component that has none (TodoBoard).
   */
  hint?: string;
  width: number;
  status: PanelStatus;
  loadingLabel: string;
  onClose: () => void;
  children?: React.ReactNode;
}> = ({ title, hint, width, status, loadingLabel, onClose, children }) => {
  useInput((_input, key) => {
    if (key.escape) onClose();
  });
  // frame = 2 border cells + 2 padding cells.
  const inner = Math.max(20, width - 4);
  // The title bar is one line: the brand title on the left, the
  // Esc affordance on the right. `space-between` only separates
  // them while there IS room (Lesson 1305), so the right-hand
  // text is allowed to shrink rather than push the title out of
  // the frame.
  return (
    <Box flexDirection="column" width={width} borderStyle="round" borderColor={t.dim} paddingX={1}>
      {/* R388j: the title row.

          ★ IT IS ONE `<Text>`, NOT TWO. ★

          The first version had a `<Box width={inner}>` holding a
          padded title `<Text>` and a separate `esc` `<Text>`. Ink's
          flexbox divides the container's width between the
          children, and it shrinks the FIRST child to its content
          width — so the title's 92 cells of padding were thrown
          away and the row came out 13 cells wide. The padding was
          in the string, but the LAYOUT discarded it.

          With one `<Text>`, there is nothing to distribute: the
          whole row is one string of exactly `inner` cells, so the
          frame's right border cannot move. */}
      <Text>
        <Text color={t.brand} bold>
          {fitRow(`◆ ${title}`, inner - 4)}
        </Text>
        <Text dimColor> esc</Text>
      </Text>
      {hint ? <Text dimColor>{fitRow(hint, inner)}</Text> : null}
      <Text color={t.dim}>{rule(inner)}</Text>
      <Box flexDirection="column" width={inner}>
        {children}
      </Box>
      <Text color={t.dim}>{rule(inner)}</Text>
      {status.loading ? (
        <Box>
          <Text color={t.spinner}>
            <Spinner type="dots" />
          </Text>
          <Text color={t.warn}>{` ${loadingLabel}…`}</Text>
        </Box>
      ) : null}
      {/* R388j: the notice and the error are lines like any other —
          they are fitted to the content width, so they cannot run
          past the frame's right border. */}
      {status.error ? <Text color={t.err}>{fitRow(`✗ ${status.error}`, inner)}</Text> : null}
      {status.notice && !status.error ? (
        <Text color={t.warn}>{fitRow(`! ${status.notice}`, inner)}</Text>
      ) : null}
    </Box>
  );
};

/* ------------------ GrantsManager narrow-terminal fallback -------- */

/**
 * `GrantsManager` hard-codes a 3-column layout whose fixed columns
 * (36 + 32 + borders + margins) need ~112 columns before the middle
 * column gets any width. Below that it wraps into an unreadable
 * mess, which breaks the 80-column floor the rest of the TUI is
 * designed against.
 *
 * This is the same data and the same actions in a single column,
 * reusing the component's own pure helpers so the filtering and
 * grouping semantics cannot drift. The component itself needs a
 * `width`-prop fix; this is the host-side mitigation.
 */
const GrantsCompact: React.FC<{
  grants: Grant[];
  presets: PresetRow[];
  activePreset: string | null;
  width: number;
  onRevoke: (id: string) => void;
  onApplyPreset: (presetId: string) => void;
}> = ({ grants, presets, activePreset, width, onRevoke, onApplyPreset }) => {
  const [focus, setFocus] = useState(0);
  const [scope, setScope] = useState<"all" | "session" | "project" | "user">("all");
  const filtered = React.useMemo(() => filterGrants(grants, scope, ""), [grants, scope]);
  const grouped = React.useMemo(() => groupGrantsByScope(filtered), [filtered]);

  // Flatten the grouped view so ↑/↓ walks what the user sees.
  const flat = React.useMemo(() => grouped.flatMap((g) => g.items), [grouped]);
  useEffect(() => {
    if (focus >= flat.length) setFocus(Math.max(0, flat.length - 1));
  }, [flat.length, focus]);

  useInput((input, key) => {
    if (key.upArrow || input === "k") {
      setFocus((f) => Math.max(0, f - 1));
      return;
    }
    if (key.downArrow || input === "j") {
      setFocus((f) => Math.min(flat.length - 1, f + 1));
      return;
    }
    if (input === "r") {
      const g = flat[focus];
      if (g) onRevoke(g.id);
      return;
    }
    if (input === "1") setScope("all");
    else if (input === "2") setScope("session");
    else if (input === "3") setScope("project");
    else if (input === "4") setScope("user");
  });

  const label = (s: string) => (s === "all" ? `all (${filtered.length})` : s);
  return (
    <Box flexDirection="column" width={width}>
      <Box>
        <Text dimColor>scope: </Text>
        {(["all", "session", "project", "user"] as const).map((s) => (
          <Text key={s} color={scope === s ? t.accent : undefined} bold={scope === s}>
            {` [${s === "all" ? 1 : s === "session" ? 2 : s === "project" ? 3 : 4}]${label(s)} `}
          </Text>
        ))}
      </Box>
      {flat.length === 0 ? (
        <Text dimColor>
          no grants stored yet — answer a permission prompt with P / U to remember one, or run
          /consents again
        </Text>
      ) : (
        grouped.map(({ scope: gscope, items }) => (
          <Box key={gscope} flexDirection="column" marginTop={1}>
            <Text dimColor>{`▼ ${gscope}`}</Text>
            {items.map((g) => {
              const idx = flat.indexOf(g);
              const on = idx === focus;
              return (
                <Text key={g.id} color={on ? t.accent : undefined} bold={on}>
                  {on ? "▶ " : "  "}
                  {g.decision === "allow" ? icon.ok : icon.err} {formatGrantLine(g)}
                  <Text dimColor>{`  · ${g.scopeId}`}</Text>
                </Text>
              );
            })}
          </Box>
        ))
      )}
      <Text dimColor> {`${flat.length} shown · ↑/↓ navigate · r revoke · 1-4 scope`}</Text>
      {/* R459: the narrow layout carries the preset picker too.  A
          capability that exists only in the wide layout is a capability
          the user loses by narrowing the terminal -- and the badge
          would still have to light up here. */}
      <PresetSelector presets={presets} active={activePreset} onApply={onApplyPreset} compact />
    </Box>
  );
};

const App: React.FC<{
  client: JsonRpcClient;
  cwd: string;
  stateRef: React.MutableRefObject<State>;
}> = ({ client, cwd, stateRef }) => {
  const { exit } = useApp();

  // R364 — seed `state.cwd` from the launch directory ONCE, then let
  // the daemon own it. Using a lazy useReducer initialiser rather than
  // a mount effect: an effect would render one frame with an empty
  // cwd, and every `currentCwd={currentCwd}` would flash.
  // The prop is only a bootstrap value — from here on `state.cwd` is
  // whatever the daemon last reported.
  const [state, dispatch] = useReducer(reducer, INITIAL, (init) => (cwd ? { ...init, cwd } : init));
  stateRef.current = state;

  // R386 — publish the palette for THIS frame, before the tree is
  // built.
  //
  // The App builds the JSX, and an expression like `color={t.warn}`
  // in that tree READS the token table while the tree is being built
  // — before any provider inside it has had a chance to publish. If
  // the palette were published only by `ThemeProvider` (which
  // renders AFTER this body), those elements would paint with the
  // PREVIOUS palette and catch up only on the next repaint. That is
  // the R386 defect wearing a one-frame delay.
  //
  // `useActiveTheme` is the ONE publish site — the R386 gate renders
  // the same function, so the test exercises this path and not a
  // copy of it.
  useActiveTheme(state.themeName);

  const [h, setH] = useState(20);

  // R364 — the ONE place the app reads its working directory from.
  //
  // Before this, `cwd` (the launch-time prop) was read in ~10 places:
  // the Header pill, the Welcome card, the Sidebar, the SDD banner,
  // the `/export` default path, the export frontmatter, and — worst —
  // four `sdd.*` RPC payloads. After a `/cwd` switch all ten showed
  // the OLD directory, and the SDD calls told the daemon to build
  // against a directory the session had already left.
  //
  // `state.cwd || cwd` keeps the launch prop as the bootstrap value
  // (the daemon may not have reported anything yet), and after the
  // first `switchProject` / `cwd_changed` the state wins.
  const currentCwd = state.cwd || cwd;

  // R363 — "a cancel for THIS run has already been dispatched".
  // Distinct from `state.cancelRequested` (which the reducer owns and
  // which a failed cancel deliberately rolls back): this ref is the
  // synchronous latch that makes a double-tap of Esc within one
  // render frame a single RPC. Cleared on every run boundary.
  const cancelSentRef = React.useRef(false);

  // R386: the theme picker is driven by the TUI's OWN registry.
  //
  // It used to be driven by the `aethercode-themes` package: a
  // `ThemeStore` per session, a `useSyncExternalStore` subscription,
  // and a picker whose rows came from the package's `list()`. Two
  // problems, both fatal to the promise "the theme you pick is the
  // theme you see":
  //
  //   1. The package's vocabulary (`light`, `dark`, `solarized-light`,
  //      `solarized-dark`, `high-contrast`) is a DIFFERENT set from
  //      the palettes the TUI renders. Picking one changed a file on
  //      disk and nothing on screen.
  //   2. The picker's selection never touched `state.themeName`, so
  //      the palette the TUI paints with was never the palette the
  //      user picked.
  //
  // Now the rows come from `THEME_NAMES`, and picking one writes
  // `state.themeName` — the same field `/theme NAME` writes — which
  // is what `ThemeProvider` publishes to the token table.
  const pickerThemes: ReadonlyArray<PickerTheme> = THEME_NAMES.map((name) => {
    const palette = PALETTES[name];
    const label = THEME_LABELS[name];
    return {
      name,
      isDark: paletteIsDark(palette),
      origin: "builtin" as const,
      description: label?.blurb,
      colors: {
        background: palette.background,
        foreground: palette.asst,
        accent: palette.accent,
        muted: palette.dim,
        success: palette.ok,
        warning: palette.warn,
        error: palette.err,
        border: palette.panel,
        selection: palette.brand,
      },
    };
  });
  const pickerCurrent = state.themeName;
  // The theme the picker was opened on. If the user dismisses the
  // picker without choosing, the screen goes back to it — a live
  // preview that cannot be taken back is a trap, not a preview.
  const themeBeforePickRef = React.useRef<ThemeName>(state.themeName);
  // Whether the picker produced a selection. `onSelect` runs BEFORE
  // `onClose` (the picker calls both on Enter), so this flag is what
  // tells "the user picked X" apart from "the user walked away".
  const themePickedRef = React.useRef(false);
  // wire the JsonRpcClient's onConnectionState into
  // the reducer. The runTui entry point sets up a no-op
  // placeholder (the dispatch is owned by App), so we
  // re-wire it here on mount. The callback is the one path
  // for the daemon's lifecycle events (connecting /
  // connected / reconnecting / disconnected) to reach
  // the renderer; the legacy `client.onExit` callback
  // remains for the user's terminal stderr, but the
  // status bar reads the reducer state, not the onExit.
  useEffect(() => {
    // The client has no public setter for the connection
    // callback (it's wired at construction), so we use
    // an out-of-band event on process. runTui emits; App
    // listens here and dispatches into the reducer.
    const onConn = (state: string, attempt: number, lastError: string | null) => {
      dispatch({
        type: "setConnectionState",
        state: state as any,
        attempt,
        lastError,
      });
    };
    (process as any).on("aethercode:connectionState", onConn);
    // R388f: REPLAY the current state.
    //
    // The client is started BEFORE React mounts (`runTui` does
    // `await client.request("ping")` and only then calls
    // `render(...)`), so BOTH the "connecting" and the "connected"
    // events were emitted before this listener existed. The
    // reducer therefore kept its INITIAL state — "connecting" —
    // for the whole session, and the status bar sat on
    // "connecting…" on a daemon that was up and answering RPCs.
    //
    // A late listener must be able to ASK for the current state
    // instead of waiting for an event that already happened.
    const current = client.connectionState();
    onConn(current.state, current.attempt, current.lastError);
    return () => {
      (process as any).off("aethercode:connectionState", onConn);
    };
  }, []);

  // are running tools. We use this as a `key` on the running
  // ToolCards so Ink re-renders them and the duration timer
  // updates. Without this, a running tool would show "0ms"
  // forever (its render is one-shot on streamToolStart).
  const [tick, setTick] = useState(0);
  useEffect(() => {
    if (state.pending === 0) return;
    const id = setInterval(() => setTick((t) => t + 1), 500);
    return () => clearInterval(id);
  }, [state.pending]);

  // R245.5: welcome-banner bank status. We fire-and-forget
  // a single readBankStats() on mount; the resolved summary
  // (always populates `text`, including the "down" case) is
  // dropped into local state and rendered as a dim hint on
  // the welcome screen. The fetch is bounded by the
  // BankClient's own 10s timeout (R244.3); we don't add a
  // second layer of bookkeeping here.
  const [bankStatus, setBankStatus] = useState<string | null>(null);
  // R700d — ephemeral diff-viewer state. /sdd-view and /sdd-diff
  // populate this; /sdd-clear-cache + /sdd-snapshot both leave
  // the slot untouched so the user can browse the rendered
  // output without re-issuing the read.
  const [sddReview, setSddReview] = useState<{
    path: string;
    lines: string[];
    previousLines: string[] | null;
  } | null>(null);
  // R362: which TODO row the user expanded inside the /todos panel.
  // Local, not in the reducer: it is pure view state that resets on
  // every open and nothing else reads it.
  const [todoSelectedId, setTodoSelectedId] = useState<string | null>(null);
  useEffect(() => {
    let cancelled = false;
    void (async () => {
      try {
        const { readBankStats } = await import("aethercode-memory");
        const summary = await readBankStats();
        if (!cancelled) setBankStatus(summary.text);
      } catch {
        if (!cancelled) setBankStatus(null);
      }
    })();
    return () => {
      cancelled = true;
    };
  }, []);

  // 200ms tick that trims expired toasts. Cheap; runs only
  // when at least one toast is active.
  useEffect(() => {
    if (state.toasts.length === 0) return;
    const id = setInterval(() => {
      dispatch({ type: "trimToasts", now: Date.now() });
    }, 200);
    return () => clearInterval(id);
  }, [state.toasts.length]);

  // 1s tick that auto-clears the "low!" badge 5
  // seconds after the last skip-low event. Runs only when
  // the badge is active; the dispatch is a no-op when
  // there's nothing to clear.
  useEffect(() => {
    if (!state.lastSkipLow) return;
    const id = setInterval(() => {
      const atMs = stateRef.current.lastSkipLow?.atMs ?? 0;
      if (atMs > 0 && Date.now() - atMs > 5_000) {
        dispatch({ type: "clearLastSkipLow" });
      }
    }, 1_000);
    return () => clearInterval(id);
  }, [state.lastSkipLow?.atMs]);

  useEffect(() => {
    client.setNotificationHandler((method: string, params: RpcValue | undefined) => {
      switch (method) {
        case "cwd_changed": {
          // R364 — the daemon emits this on EVERY cwd change
          // (`AetherCodeMethods.switchProject` → NOTIFY_CWD_CHANGED),
          // not just the ones this window initiated. Pre-R364 the
          // TUI had no case for it and dropped it on the floor, so a
          // switch — even a successful one — left every cwd display
          // showing the launch directory.
          //
          // The RPC response already covers "the user just clicked";
          // this covers everything else: the desktop changing it, a
          // second connected client, or a switch initiated by the
          // `/cwd` slash command rather than the panel.
          const p = (params ?? {}) as { newCwd?: string; oldCwd?: string; sessionId?: string };
          if (p.newCwd) {
            dispatch({ type: "setCurrentCwd", cwd: p.newCwd });
            // Full path, not `shortCwd(...)` — that helper is local to
            // line.ts and a sideNote already wraps/truncates for
            // display. Copying it here would be a second copy to drift.
            dispatch({
              type: "sideNote",
              kind: "cwd",
              message: `cwd → ${p.newCwd}`,
            });
          }
          break;
        }
        case COUNTDOWN_METHOD: {
          // R379 — the daemon is about to start a turn on its own.
          // Claude Code says "Continuing automatically at 3:45pm · esc
          // to cancel"; so does the TUI, and the "esc" half is wired
          // to the RPC that actually stops the continuation.
          const countdown = parseCountdown(params);
          if (!countdown) break;
          dispatch({ type: "setContinuationCountdown", countdown });
          dispatch({
            type: "sideNote",
            kind: "continuation",
            message: countdownLine(countdown),
          });
          break;
        }
        case "stream_event": {
          const p = (params ?? {}) as { runId?: string; event?: Record<string, unknown> };
          // R363 — runId fallback. `sendPrompt` captures the id from
          // the `query` response, but that response can be lost (a
          // reconnect between request and reply) while the stream
          // keeps flowing. The notification carries the same id, so
          // adopting it here keeps Esc functional instead of stranding
          // the user in a run they cannot stop.
          if (p.runId && stateRef.current.activeRunId !== p.runId) {
            dispatch({ type: "setActiveRunId", runId: p.runId });
          }
          handleStreamEvent(dispatch, p.event ?? {});
          break;
        }
        case "task_state": {
          // ★ R433: THE TODO SNAPSHOT IS STATE, NOT A TASK EVENT ★
          // the daemon multiplexes TWO things onto `task_state`:
          // ordinary task transitions (`taskId` + `status`), and the
          // FULL plan the model wrote (`kind=todo_update`). The
          // snapshot is a STATE snapshot — the model re-sends the
          // whole list on every change — so it must NOT fall into
          // the task-transition branch below: that branch toasted
          // "task ? → ?" on every plan update and left the
          // TodoBoard empty (B41).
          const snapshot = todoSnapshotFromNotification("task_state", params);
          if (snapshot) {
            dispatch({ type: "setTodos", todos: snapshot });
            break;
          }
          // a task update notification. Show as a side note
          // AND schedule a listTasks re-fetch so the sidebar
          // reflects the new state within ~100ms.
          const p = (params ?? {}) as { taskId?: string; status?: string; name?: string };
          dispatch({
            type: "sideNote",
            kind: "task",
            message: `task ${p.taskId ?? "?"} → ${p.status ?? "?"}`,
          });
          // also push a transient toast so the user notices
          // the task update without scrolling.
          const tkind =
            p.status === "error" || p.status === "failed"
              ? "err"
              : p.status === "done" || p.status === "ok" || p.status === "completed"
                ? "ok"
                : "info";
          dispatch({
            type: "pushToast",
            kind: tkind,
            text: `task ${p.taskId ?? "?"} → ${p.status ?? "?"}`,
          });
          // optimistically update the recent-tasks list with
          // the new status. We don't know the full name from
          // task_state alone, so we patch the matching id in place
          // if we already have it; otherwise we re-fetch.
          void (async () => {
            try {
              // R457: the daemon answers `{ tasks: [...], count: N }`.
              // The old read cast the ANSWER to an array and asked
              // `Array.isArray`, so the guard was always false and the
              // sidebar's "tasks" section never left "(none yet)".
              const tasks = readTaskRows(await client.request("listTasks", { limit: 10 }));
              dispatch({ type: "setRecentTasks", tasks });
            } catch {
              /* ignore — sidebar will refresh on the next tick */
            }
          })();
          break;
        }
        case "log": {
          const p = (params ?? {}) as { message?: string; runId?: string; level?: string };
          if (p.runId) {
            dispatch({ type: "log", message: `[error] ${p.message ?? "unknown"}` });
          } else {
            dispatch({ type: "log", message: p.message ?? "" });
          }
          // also push to the log buffer for the log viewer.
          const level =
            p.level === "warn" ? "warn" : p.level === "err" || p.level === "error" ? "err" : "info";
          dispatch({ type: "pushLog", level, message: p.message ?? "" });
          break;
        }
        case "subagent_event": {
          // a background subagent lifecycle transition.
          // The payload mirrors the daemon's SubagentEvent
          // (jobId, role, status, elapsedMs, summary, atMs,
          // sessionId). We dispatch into the reducer which
          // updates subagentStatus (rendered in the StatusBar)
          // and runningSubagents (a count). A terminal event
          // also pushes a transient toast so the user notices
          // the completion without staring at the status bar.
          //
          // sessionId is on the payload; the reducer
          // drops events from other sessions. Older daemons
          // don't send a sessionId — the reducer treats an
          // empty string as "ours" when state.sessionId is
          // also empty, so a legacy-D daemon + a single-
          // session TUI still works.
          const p = (params ?? {}) as {
            jobId?: string;
            role?: string;
            status?: string;
            elapsedMs?: number;
            summary?: string;
            atMs?: number;
            sessionId?: string;
            result?: string;
          };
          dispatch({
            type: "subagentEvent",
            jobId: String(p.jobId ?? ""),
            role: String(p.role ?? ""),
            status: String(p.status ?? ""),
            elapsedMs: Number(p.elapsedMs ?? 0),
            atMs: Number(p.atMs ?? Date.now()),
            summary: String(p.summary ?? ""),
            sessionId: String(p.sessionId ?? ""),
            // the engine's captured result text
            // (truncated to 4 KB on the wire). The TUI
            // SubagentPanel uses it for the "Enter to
            // insert" action. Empty for non-COMPLETED
            // transitions and for legacy daemons that
            // don't publish a result.
            resultText: String(p.result ?? ""),
          });
          // surface terminal events as toasts. A
          // background subagent finishing is a useful
          // signal — the parent may want to read the
          // result — so we don't want the user to miss
          // it. Running / intermediate transitions stay
          // in the status bar only (toast spam would
          // bury the actual chat).
          const st = String(p.status ?? "").toUpperCase();
          if (st === "COMPLETED") {
            dispatch({
              type: "pushToast",
              kind: "ok",
              text: `subagent ${p.jobId ?? "?"} done (${Math.round(Number(p.elapsedMs ?? 0))}ms)`,
            });
          } else if (st === "FAILED") {
            dispatch({
              type: "pushToast",
              kind: "err",
              text: `subagent ${p.jobId ?? "?"} failed`,
            });
          } else if (st === "CANCELLED") {
            dispatch({
              type: "pushToast",
              kind: "warn",
              text: `subagent ${p.jobId ?? "?"} cancelled`,
            });
          }
          break;
        }
        case "permission_request": {
          // a tool call is waiting for a permission decision.
          // We park the request in state; the user picks A/Y/D/N
          // and we send back permission_response.
          const p = (params ?? {}) as Record<string, unknown>;
          // R388m: the daemon publishes the deadline for this ask, so the
          // card's countdown runs on the SAME clock the daemon enforces.
          const deadline = readDeadline(p);
          // R444: the rule table's verdict — which rules fired, and which
          // categories they emitted. ABSENT means nobody classified this
          // call, which is not the same as "no rule matched".
          const why = readPermissionWhy(p);
          // ★ R477: the consent matrix -- the ANSWERS the user may pick.
          // ABSENT means the daemon published none (an older daemon), and
          // the card falls back to the legacy key map.
          const options = readPermissionOptions(p);
          const ask: PermissionAsk = {
            requestId: String(p.requestId ?? ""),
            runId: String(p.runId ?? ""),
            tool: String(p.tool ?? "(unknown)"),
            input: (p.input as Record<string, unknown>) ?? {},
            reason: String(p.reason ?? ""),
            riskLevel: ((p.riskLevel as string) ?? "medium") as PermissionAsk["riskLevel"],
            expiresAtMs: deadline ? deadline.expiresAtMs : null,
            timeoutMs: deadline ? deadline.timeoutMs : null,
            categories: why.categories,
            matchedRules: why.matchedRules,
            options,
          };
          // R363 — runId fallback #2. A permission ask is proof a run
          // is live, and the daemon has already stamped it with the
          // owning runId. This is the last opportunity to make Esc
          // work before the first token arrives.
          if (ask.runId && ask.runId !== "n/a" && stateRef.current.activeRunId !== ask.runId) {
            dispatch({ type: "setActiveRunId", runId: ask.runId });
          }
          // R344: REMOVED the ACCEPT_TASK auto-allow branch.
          // The previous behaviour silently allow'd every
          // permission_request when the user was in ACCEPT_TASK
          // mode — defeating the daemon's per-sub-task boundary
          // prompts. The daemon already short-circuits IN-TASK
          // calls in ACCEPT_TASK (so the user only sees ONE
          // decision per sub-task, not one per tool call);
          // what reaches the renderer here is a real boundary
          // decision that the user should see. Render the
          // PermissionCard so the user can pick A/T/P/U/D/N.
          //
          // R344: also REMOVED the riskLevel==="low" auto-allow
          // branch. The daemon's JsonRpcPermissionPrompter
          // short-circuits low-risk calls before the renderer
          // is asked (see JsonRpcPermissionPrompter.ask line
          // 77: `if ("low".equals(riskLevel) && isAutoApproveLowRisk())`)
          // so this branch was dead code; defensive fallback
          // for old daemons only kicked in if the daemon
          // hadn't reported autoApproveLowRisk — which is
          // exactly the case where the user WANTS to be
          // asked. Render the card and let the user decide.
          dispatch({ type: "permissionAsk", ask });
          // R388m: the COUNTDOWN that actually denies.
          //
          // The card shows the remaining time, but a countdown that only
          // DISPLAYS is a decoration. The client must send the deny
          // itself when the window closes — otherwise the user watches
          // "0:00" and then waits for the daemon's (much longer)
          // backstop timeout, with no idea whether their click landed.
          //
          // The daemon's own timeout is the backstop; this is the
          // EARLY, INFORMED deny. The reason uses the ONE contract
          // wording (permissionDeadline.ts) so the model reads the same
          // sentence whichever path denied it.
          if (deadline) {
            const expiresInMs = Math.max(0, deadline.expiresAtMs - Date.now());
            const timer = setTimeout(() => {
              // only deny if this ask is STILL the pending one — the
              // user may have answered in the meantime.
              if (stateRef.current.permissionAsk?.requestId !== ask.requestId) return;
              dispatch({ type: "permissionClear" });
              void client
                .request(
                  "permissionResponse",
                  permissionResponseParams(ask.requestId, "deny", undefined, undefined, "TUI"),
                )
                .catch((e: Error) => {
                  dispatch({ type: "log", message: `permission auto-deny failed: ${e.message}` });
                });
              dispatch({
                type: "pushToast",
                kind: "warn",
                text: `no response for '${ask.tool}' — denied`,
              });
            }, expiresInMs);
            // keep the timer from holding the process open
            (timer as unknown as { unref?: () => void }).unref?.();
            permissionExpiryTimers.set(ask.requestId, timer);
          }
          break;
        }
        case "skip_confirmation": {
          // live counter update from the daemon. The
          // payload is { sessionId, remaining, source }. We
          // update the State so the StatusBar re-renders
          // without waiting for the next getState poll.
          const p = (params ?? {}) as { remaining?: number; source?: string };
          const remaining = Number(p.remaining ?? 0);
          // Defensive: ignore events for other sessions if the
          // daemon is multi-session.
          dispatch({ type: "setSkipConfirmationRemaining", remaining });
          // Toast on a fresh arm so the user knows the
          // counter changed (only when source is "rpc" or
          // "auto-detect" — "consume" is too noisy).
          const src = String(p.source ?? "");
          if ((src === "rpc" || src === "auto-detect") && remaining > 0) {
            dispatch({
              type: "pushToast",
              kind: "info",
              text: `skip confirmation: ${remaining} round${remaining === 1 ? "" : "s"}`,
            });
          }
          // when the source is "consume" the user just
          // burned a skip-round. Bump the consumed counter in
          // the local stats so the footer reflects it without
          // waiting for the next getState poll.
          if (src === "consume") {
            dispatch({
              type: "setSkipStats",
              consumed: stateRef.current.skipStats.consumed + 1,
              armed: stateRef.current.skipStats.armed,
              prompts: stateRef.current.skipStats.prompts,
            });
          }
          break;
        }
        case "skip_low": {
          // skip-low notification. The daemon fires
          // this ONCE per session when the per-session skip
          // counter crosses DOWN through the waterline. The
          // TUI shows a 5-second "low!" badge so the user
          // knows to re-arm.
          const p = (params ?? {}) as { sessionId?: string; remaining?: number };
          const sid = String(p.sessionId ?? "");
          const remaining = Number(p.remaining ?? 0);
          if (sid) {
            dispatch({
              type: "setLastSkipLow",
              snap: { sessionId: sid, remaining, atMs: Date.now() },
            });
            // also push a toast so the user is alerted
            // even if the StatusBar is offscreen (small TUI
            // window, or scrollback covers the footer).
            dispatch({
              type: "pushToast",
              kind: "warn",
              text: `⏩ skip running low (${remaining} left) — /skip 50 to re-arm`,
            });
          }
          break;
        }
        default:
          dispatch({
            type: "sideNote",
            kind: "rpc",
            message: `${method}: ${JSON.stringify(params)}`,
          });
      }
    });
  }, [client]);

  useEffect(() => {
    (async () => {
      try {
        const st = (await client.request("getState")) as Record<string, unknown> | null | undefined;
        const stObj = (st ?? {}) as Record<string, unknown>;
        dispatch({
          type: "init",
          sessionId: String(stObj.sessionId ?? "—"),
          model: String(stObj.model ?? "—"),
          // R385: the fallback is the daemon's OWN default
          // (`AppState.permissionMode = PermissionMode.DEFAULT`).
          // It used to be "ACCEPT_TASK" here while the cmd.exe
          // renderer and the reducer's INITIAL state said "DEFAULT" —
          // so the Ink header claimed "everything in this task runs
          // without asking" while the daemon was still asking.
          permissionMode: String(stObj.permissionMode ?? MODE.DEFAULT),
          jarPath: client.jarPath,
          // R344: surface the model's context window so the
          // Header can render a fill glyph + percentage. The
          // daemon's getState returns contextWindow as a
          // number; we coerce defensively.
          contextWindow: Number(stObj.contextWindow ?? 0) || 0,
          // R344: provider is reserved for the daemon's future
          // getProviders RPC. Today the wire doesn't carry it,
          // so we leave it undefined.
          provider: typeof stObj.provider === "string" ? stObj.provider : undefined,
          // R388n: the cwd's branch, for the session picker's Ctrl+B
          // filter. Absent when the cwd is not a repository (or HEAD
          // is detached) — an absent branch, not an empty one.
          gitBranch: typeof stObj.gitBranch === "string" ? stObj.gitBranch : undefined,
        });

        // R482: the profile catalogue.  The rows are the daemon's
        // (`getState` publishes `profiles` beside `profileOverride`), so
        // the picker cannot offer a profile the daemon does not have, and
        // the "(current)" badge lights up on the daemon's word.
        dispatch({
          type: "setProfileRows",
          rows: readProfilePickerRows(stObj),
        });

        // R486: the daemon's verdict for the last turn.  `getState`
        // publishes the same seven fields the `run_start` frame does, so
        // the header shows the verdict even before the first turn of
        // THIS client -- a reload keeps the last turn's answer, which is
        // exactly when the user wants to know why the agent behaved the
        // way it did.
        const bootVerdict = readVerdict(stObj);
        dispatch({ type: "setVerdict", verdict: bootVerdict });

        // ★ R491: THE BOOT PATH GETS A LINE TOO ★ the REASON lives with
        //   the turn it explains (the header's chip carries only the
        //   "what" now) -- so a verdict that arrives WITHOUT a turn (a
        //   reload, a reconnect, a session switch) has nowhere to show
        //   its reason ⇒ ⇒ and the comment above says exactly why the
        //   verdict is read at boot: "a reload keeps the last turn's
        //   answer, which is exactly when the user wants to know why".
        //   ⇒ ⇒ so the boot path asks for the same line the frame path
        //   asks for -- ONE helper, two callers, and the two cannot word
        //   the same verdict differently.
        if (hasVerdict(bootVerdict)) {
          const bootLine = verdictTurnLine(bootVerdict);
          if (bootLine) {
            dispatch({ type: "sideNote", kind: "verdict", message: bootLine });
          }
        }

        // R364 — reconcile the launch directory against the DAEMON's.
        //
        // The `cwd` prop is where the TUI was started, which is not
        // necessarily where the engine is rooted (the desktop spawns
        // the daemon with its own `--cwd`, and a daemon restarted by
        // someone else keeps its binding). Until this, every cwd
        // display showed the launch directory for the whole session,
        // and the four `sdd.*` calls sent that wrong path to the
        // daemon.
        //
        // `listProjects` is the read that already carries the truth --
        // it answers `{ projects: [{cwd, name, active}], current }`,
        // with `active: true` on the current binding
        // (`AetherCodeMethods.listProjects`), and `panelCwdPick` already
        // depends on that shape.
        //
        // R457: this read used to cast the ANSWER to an array and ask
        // `Array.isArray` -- but the answer is an envelope, so the guard
        // was always false and the daemon's cwd never replaced the
        // launch directory.  The comment above used to say "it returns
        // `{cwd, name, active}`", which is the ROW's shape, not the
        // answer's.  ⇒ the reader lives in `rpcEnvelope.ts`.
        void (async () => {
          try {
            const current = currentProjectRow(await client.request("listProjects"));
            const daemonCwd = String(current?.cwd ?? "").trim();
            if (daemonCwd) dispatch({ type: "setCurrentCwd", cwd: daemonCwd });
          } catch {
            // Best-effort. The launch prop is still the fallback, so a
            // daemon without `listProjects` still shows a sensible cwd.
          }
        })();
        // seed the skip-confirmation counter from
        // getState (R98 default-skip-from-config may have armed
        // a non-zero value at engine boot).
        const skipInitial = Number(stObj.skipConfirmationRemaining ?? 0);
        if (skipInitial > 0) {
          dispatch({ type: "setSkipConfirmationRemaining", remaining: skipInitial });
        }
        // seed skip-confirmation adoption stats. The
        // daemon reports consumed / armed / prompts so we
        // can show "skip: 4/7 prompts used" in the footer.
        const st2 = stObj.skipStats as
          { consumed?: number; armed?: number; prompts?: number } | undefined;
        if (st2 && typeof st2 === "object") {
          dispatch({
            type: "setSkipStats",
            consumed: Number(st2.consumed ?? 0),
            armed: Number(st2.armed ?? 0),
            prompts: Number(st2.prompts ?? 0),
          });
        }
        // seed the waterline + last-skip-low snapshot
        // from getState. A reconnecting client (after a TUI
        // crash or daemon restart) should still see the
        // "low!" badge if the snapshot is recent.
        const w = Number((stObj as Record<string, unknown>).skipLowWaterline ?? 0);
        if (Number.isFinite(w)) {
          dispatch({ type: "setSkipLowWaterline", waterline: w });
        }
        const lsl = (stObj as Record<string, unknown>).skipLow as
          { sessionId?: string; remaining?: number; atMs?: number } | null | undefined;
        if (lsl && typeof lsl === "object" && lsl.sessionId) {
          dispatch({
            type: "setLastSkipLow",
            snap: {
              sessionId: String(lsl.sessionId),
              remaining: Number(lsl.remaining ?? 0),
              atMs: Number(lsl.atMs ?? Date.now()),
            },
          });
        }
        // seed the permission-mode suggestion. The
        // // `currentMode` is also seeded by the existing
        // dispatch above; we only need the suggestion.
        const pms = (stObj as Record<string, unknown>).permissionModeSuggestion as
          { mode?: string; reasons?: string[] } | null | undefined;
        if (pms && typeof pms === "object" && pms.mode) {
          dispatch({
            type: "setPermissionModeSuggestion",
            suggestion: {
              mode: String(pms.mode),
              reasons: Array.isArray(pms.reasons) ? pms.reasons.map(String) : [],
            },
          });
        }
        // R347: REMOVED the "silently switch to ACCEPT_TASK on first
        // connect" code path. The previous behaviour overwrote
        // whatever mode the daemon was already in (the user's
        // pinned mode from a prior session, or DEFAULT) without
        // asking, then toasted "permission mode → ACCEPT_TASK"
        // — effectively hijacking the user's choice. Senior PM
        // (R347 review) flagged this as the most-loathed current
        // behaviour: "products doing things behind the user's
        // back".
        //
        // The replacement behaviour is purely *read*: we already
        // dispatch `setPermissionMode` above when `engineState`
        // reports the daemon's mode. The user picks the mode
        // explicitly via `/mode <name>` or the slash-menu
        // autocomplete. If the user wants ACCEPT_TASK semantics
        // ("no mid-task stops") they can set it with one
        // keystroke: `/mode ACCEPT_TASK`. The Welcome card tip
        // row already advertises this.
        //
        // We deliberately do NOT call setPermissionMode here.
        // This is the only correct behaviour: the daemon owns
        // the persisted mode, the client only mirrors it.
      } catch (e) {
        dispatch({ type: "log", message: `init failed: ${(e as Error).message}` });
      }
    })();
  }, [client]);

  useEffect(() => {
    return () => {
      client.stop().catch(() => undefined);
    };
  }, [client]);

  // when the sidebar is visible, fetch the task list once on
  // mount and refresh every 30s. The user can hide the panel and
  // the polling stops naturally.
  useEffect(() => {
    if (!state.sidebarVisible) return;
    let cancelled = false;
    const fetchTasks = async () => {
      try {
        // R457: see the other call site -- the answer is an envelope.
        const tasks = readTaskRows(await client.request("listTasks", { limit: 10 }));
        if (!cancelled) {
          dispatch({ type: "setRecentTasks", tasks });
        }
      } catch {
        /* ignore — task list is best-effort */
      }
    };
    fetchTasks();
    const id = setInterval(fetchTasks, 30_000);
    return () => {
      cancelled = true;
      clearInterval(id);
    };
  }, [state.sidebarVisible, client]);

  // R371 — feed the ContextMeter.
  //
  // T-441 declared `contextMaxTokens` / `lastCompactTs` /
  // `autoCompactDisabled` on State and wired a ContextMeter into the
  // StatusBar in spirit only: no action ever wrote those fields, so
  // the bar would have measured against a hard-coded 200_000 forever.
  //
  // `getContextInfo` (AetherCodeMethods:8077, routed on HTTP at
  // HttpJsonRpcServer:846) is the real window. `compact/status` is the
  // compaction circuit breaker + last event — and it was `-32601` on
  // every daemon until R371 wired CompactMethods into both transports,
  // because CrossCuttingMethodsT500Test registered it on a dispatcher
  // it built itself.
  //
  // Best-effort and quiet: a failure here leaves the previous answer in
  // place and the meter showing `—`. It must never surface as an error
  // toast — a status-bar widget that interrupts the user is worse than
  // a status-bar widget that is briefly stale.
  useEffect(() => {
    let cancelled = false;
    const refresh = async () => {
      try {
        const raw = (await client.request("getContextInfo", {} as RpcValue)) as Record<
          string,
          unknown
        > | null;
        if (cancelled || !raw || raw.ok === false) return;
        const num = (v: unknown) => (typeof v === "number" && Number.isFinite(v) ? v : 0);
        const window = num(raw.contextWindow);
        // A daemon that answers `ok:true` with contextWindow 0 would
        // leave `contextMaxTokens` at 0 and the ratio division would
        // fall back to 0% — the same invented reading, one layer down.
        if (window <= 0) return;
        dispatch({
          type: "setContextInfo",
          info: {
            provider: String(raw.provider ?? "—"),
            model: String(raw.model ?? "—"),
            contextWindow: window,
            maxOutputTokens: num(raw.maxOutputTokens),
            transcriptChars: num(raw.transcriptChars),
            estimatedTokens: num(raw.estimatedTokens),
            usagePercent: num(raw.usagePercent),
          },
        });
      } catch {
        /* best-effort */
      }
      try {
        const st = (await client.request("compact/status", {} as RpcValue)) as Record<
          string,
          unknown
        > | null;
        if (cancelled || !st || st.ok === false) return;
        const ev = (st.lastEvent ?? null) as Record<string, unknown> | null;
        const ts = ev && typeof ev.ts === "number" && ev.ts > 0 ? ev.ts : null;
        dispatch({
          type: "setCompactStatus",
          autoCompactDisabled: st.autoCompactDisabled === true,
          lastEventTs: ts,
        });
      } catch {
        /* best-effort */
      }
    };
    void refresh();
    const id = setInterval(refresh, 15_000);
    return () => {
      cancelled = true;
      clearInterval(id);
    };
  }, [client]);

  // ★ R420u (B28): POLL THE DECOMPOSITION GAUGES ★
  //
  // The task-decomposition post's line is that the engine could count
  // how much it decomposed and could NOT count whether the decomposition
  // was right — and then that the numbers were on no screen at all. The
  // daemon counts them (R419r for the shape, R420t for the quality); this
  // poll is what puts them on the status line.
  //
  // Quiet by design: a failed poll leaves the previous gauges in place. A
  // status-bar widget that interrupts the user is worse than one that is
  // briefly stale.
  useEffect(() => {
    let cancelled = false;
    const refreshGauges = async () => {
      try {
        const snap = (await client.request("getMetrics", {} as RpcValue)) as unknown;
        if (!cancelled) {
          dispatch({ type: "setDecomposition", gauges: readDecompositionGauges(snap) });
        }
      } catch {
        /* best-effort — the bar keeps the gauges it has */
      }
    };
    void refreshGauges();
    const id = setInterval(refreshGauges, 5_000);
    return () => {
      cancelled = true;
      clearInterval(id);
    };
  }, [client]);

  // R362 — fetch the open panel's data.
  //
  // One effect for all nine panels, keyed on `activePanel` plus
  // `memoryTab` (the memory panel re-fetches on a tab switch). Only
  // the panels that actually issue an RPC set `panelStatus.loading`;
  // the rest resolve synchronously so the shell never flashes a
  // spinner over a local dataset.
  useEffect(() => {
    const panel = state.activePanel;
    if (!panel) return;
    let cancelled = false;
    const begin = () =>
      dispatch({ type: "setPanelStatus", status: { loading: true, error: null, notice: null } });
    const done = () => {
      if (!cancelled) {
        dispatch({ type: "setPanelStatus", status: { loading: false, error: null, notice: null } });
      }
    };
    const fail = (what: string, e: unknown) => {
      if (cancelled) return;
      const msg = e instanceof Error ? e.message : String(e);
      dispatch({
        type: "setPanelStatus",
        status: { loading: false, error: `${what} failed: ${msg}`, notice: null },
      });
    };
    const notice = (n: string) => {
      if (!cancelled) {
        dispatch({ type: "setPanelStatus", status: { loading: false, error: null, notice: n } });
      }
    };

    if (panel === "memory") {
      // Each scope loads independently: a dead USER scope must not
      // blank the PROJECT tab the user is actually looking at.
      (["global", "project", "session"] as MemoryScopeId[]).forEach((scope) => {
        dispatch({
          type: "setMemorySlice",
          scope,
          // Fresh slice, NOT `{...state.memoryScopes[scope]}`:
          // reading it here would put `memoryScopes` in the dep
          // array, and the dispatch below would re-trigger this
          // effect forever.
          slice: { entries: [], totalTokens: 0, source: "file", loading: true, error: null },
        });
        void client
          .request("memory/list", {
            scope: MEMORY_WIRE_SCOPE[scope],
            sessionId: state.sessionId,
          } as RpcValue)
          .then((raw) => {
            if (cancelled) return;
            const envErr = envelopeError(raw);
            const r = (raw ?? {}) as { entries?: unknown[]; totalTokens?: number };
            dispatch({
              type: "setMemorySlice",
              scope,
              slice: {
                entries: envErr
                  ? []
                  : (Array.isArray(r.entries) ? r.entries : []).map(normalizeMemoryRow),
                totalTokens: Number(r.totalTokens ?? 0),
                source: "file",
                loading: false,
                error: envErr,
              },
            });
          })
          .catch((e: unknown) => {
            if (cancelled) return;
            dispatch({
              type: "setMemorySlice",
              scope,
              slice: {
                entries: [],
                totalTokens: 0,
                source: "file",
                loading: false,
                error: e instanceof Error ? e.message : String(e),
              },
            });
          });
      });
      return () => {
        cancelled = true;
      };
    }

    if (panel === "threads") {
      begin();
      void client
        .request("listSessions", {} as RpcValue)
        .then((raw) => {
          if (cancelled) return;
          const envErr = envelopeError(raw);
          if (envErr) {
            fail("listSessions", envErr);
            dispatch({ type: "setThreads", threads: [] });
            return;
          }
          // `listSessions` has returned both a bare array and
          // `{sessions: [...]}` over its lifetime; accept both.
          const arr = Array.isArray(raw)
            ? raw
            : ((raw as { sessions?: unknown[] })?.sessions ?? []);
          const now = stateRef.current.panelOpenedAt || Date.now();
          const all = (arr as unknown[]).map((r, i) => normalizeThreadRow(r, i, now));
          // R370 — `/sessions` is "this project's sessions", so the
          // row list is scoped to the active cwd. `/threads` keeps
          // everything and lets the picker offer `switchProject`.
          //
          // The ATTRIBUTED count goes in `threads` and the rest is
          // reported as a notice rather than dropped: `listSessions`
          // omits `cwd` entirely for sessions it cannot attribute,
          // and a panel that quietly shows 0 rows next to `/threads`'s
          // 20 reads as a bug instead of an honest answer.
          const { mine, other } = partitionByCwd(all, (r) => r.cwd, currentCwd);
          const scoped = stateRef.current.panelCwdOnly;
          dispatch({ type: "setThreads", threads: scoped ? mine : all });
          if (scoped && other.length > 0) {
            setNotice(
              `${mine.length} of ${all.length} sessions are recorded under ` +
                `${cwdBasename(currentCwd) || currentCwd || "(no cwd)"} — ` +
                `the other ${other.length} have no recorded directory. ` +
                `Use /threads to see everything.`,
            );
          } else {
            done();
          }
        })
        .catch((e: unknown) => fail("listSessions", e));
      return () => {
        cancelled = true;
      };
    }

    // R388n — the checkpoint menu's rows.
    //
    // ★ An EMPTY list and a FAILED fetch are DIFFERENT facts. ★ The
    // daemon has no checkpoints because the session has not written
    // any files yet; that is not the same as "the wire is broken".
    // The menu says which, because a menu that shows "no checkpoints
    // yet" when the RPC failed sends the user looking for a problem
    // that is in the wire.
    if (panel === "checkpoints") {
      begin();
      void client
        .request("checkpoints/list", {} as RpcValue)
        .then((raw) => {
          if (cancelled) return;
          const envErr = envelopeError(raw);
          if (envErr) {
            dispatch({ type: "setCheckpoints", checkpoints: [] });
            dispatch({ type: "setCheckpointsError", error: envErr });
            fail("checkpoints/list", envErr);
            return;
          }
          const arr = (raw as { checkpoints?: unknown[] })?.checkpoints;
          const rows = Array.isArray(arr) ? arr : [];
          // R388p: the daemon's store is BOUNDED, so the list is not
          // the whole history — it carries how many were evicted.
          const evictedRaw = (raw as { evicted?: unknown })?.evicted;
          const evicted = typeof evictedRaw === "number" ? evictedRaw : 0;
          dispatch({
            type: "setCheckpoints",
            checkpoints: rows.map((r) => normalizeCheckpointRow(r)),
            evicted,
          });
          dispatch({ type: "setCheckpointsError", error: null });
          done();
        })
        .catch((e: unknown) => {
          if (cancelled) return;
          const msg = e instanceof Error ? e.message : String(e);
          dispatch({ type: "setCheckpoints", checkpoints: [], evicted: 0 });
          dispatch({ type: "setCheckpointsError", error: msg });
          fail("checkpoints/list", e);
        });
      return () => {
        cancelled = true;
      };
    }

    if (panel === "agents") {
      begin();
      void client
        .request("listAgents", {} as RpcValue)
        .then((raw) => {
          if (cancelled) return;
          const envErr = envelopeError(raw);
          const arr = (raw as { agents?: unknown[] })?.agents;
          const agents: AgentEntry[] =
            envErr || !Array.isArray(arr)
              ? []
              : (arr as Record<string, unknown>[]).map((a) => ({
                  name: String(a.name ?? a.displayName ?? "?"),
                  description: a.description == null ? undefined : String(a.description),
                  // R379 — the daemon publishes the default agent
                  // two ways: a top-level `defaultAgent` and a
                  // per-row `default` flag. Read the row flag, and
                  // fall back to the legacy `isDefault` spelling.
                  isDefault: Boolean(a.default ?? a.isDefault),
                }));
          dispatch({ type: "setAgents", agents });
          dispatch({
            type: "setDefaultAgent",
            name: (raw as { defaultAgent?: string })?.defaultAgent ?? null,
          });
          if (envErr) fail("listAgents", envErr);
          else done();
        })
        .catch((e: unknown) => fail("listAgents", e));
      return () => {
        cancelled = true;
      };
    }

    if (panel === "model") {
      // R458: the catalog comes from the daemon
      // (`model/list` -> `AetherCodeMethods.listAvailableModels`).
      // There is no built-in catalog to fall back on: the hand-
      // written one this picker used to carry was a SECOND copy of a
      // list the daemon already owns, and it could not be right.
      begin();
      void client
        .request("model/list", {} as RpcValue)
        .then((raw) => {
          if (cancelled) return;
          const envErr = envelopeError(raw);
          if (envErr) {
            dispatch({ type: "setModelRows", rows: [], currentModel: null });
            fail("model/list", envErr);
            return;
          }
          dispatch({
            type: "setModelRows",
            rows: readModelRows(raw),
            currentModel: currentModelName(raw),
          });
          done();
        })
        .catch((e: unknown) => fail("model/list", e));
      return () => {
        cancelled = true;
      };
    }

    if (panel === "grants") {
      begin();
      // R459: `grants/list` is the surface that carries the preset
      // catalogue and the preset on record BESIDE the grants -- one
      // answer, "what does this daemon think the consent posture is".
      // The older `permission/list` answers with a bare array of grants
      // and has no preset to publish, so it is the FALLBACK: asking it
      // first is exactly how the "(current)" badge stayed dark.
      const applyGrants = (method: string, raw: unknown) => {
        if (cancelled) return;
        const envErr = envelopeError(raw);
        if (envErr) {
          dispatch({ type: "setGrants", grants: [] });
          dispatch({ type: "setPresetRows", rows: [], active: null });
          fail(method, envErr);
          return;
        }
        const arr = Array.isArray(raw) ? raw : ((raw as { grants?: unknown[] })?.grants ?? []);
        dispatch({ type: "setGrants", grants: (arr as unknown[]).map(normalizeGrantRow) });
        dispatch({
          type: "setPresetRows",
          rows: readPresetRows(raw),
          active: readActivePreset(raw),
        });
        done();
      };
      void client
        .request("grants/list", {} as RpcValue)
        .then((raw) => applyGrants("grants/list", raw))
        .catch((e: unknown) => {
          if (cancelled) return;
          if (!isMissingMethod(e)) {
            fail("grants/list", e);
            return;
          }
          void client
            .request("permission/list", {} as RpcValue)
            .then((raw) => applyGrants("permission/list", raw))
            .catch((e2: unknown) => fail("permission/list", e2));
        });
      return () => {
        cancelled = true;
      };
    }

    if (panel === "mcp") {
      // No MCP RPC exists on the daemon. Rather than render an
      // empty viewer that reads like "you have no servers", say so
      // explicitly — a wrong empty state is worse than a gap.
      notice("this daemon exposes no MCP RPC yet — /mcp shows the viewer shell only");
    }

    if (panel === "worktrees") {
      // R388c. Two calls, in parallel:
      //
      //   1. `worktreeStatus` — does this daemon have REAL git
      //      isolation configured at all? Without it the panel
      //      would render an empty list that reads like "you have
      //      no worktrees" when the truth is "this daemon cannot
      //      make worktrees".
      //   2. `listWorktrees` — what exists.
      //
      // Both are best-effort: an older daemon answers -32601 and
      // the panel shows "this daemon does not expose worktrees"
      // rather than an error the user cannot act on.
      begin();
      void client
        .request("worktreeStatus", {} as RpcValue)
        .then((raw) => {
          if (cancelled) return;
          const envErr = envelopeError(raw);
          if (envErr) {
            dispatch({ type: "setWorktrees", worktrees: [], status: null });
            fail("worktreeStatus", envErr);
            return;
          }
          const st = raw as {
            ok?: boolean;
            available?: boolean;
            sourceRepo?: string | null;
            root?: string;
            reason?: string;
          } | null;
          dispatch({
            type: "setWorktrees",
            worktrees: state.worktrees,
            status: {
              available: !!st?.available,
              sourceRepo: st?.sourceRepo ?? null,
              root: st?.root ?? "",
              reason: st?.reason,
            },
          });
          done();
        })
        .catch((e: unknown) => fail("worktreeStatus", e));
      void client
        .request("listWorktrees", {} as RpcValue)
        .then((raw) => {
          if (cancelled) return;
          const envErr = envelopeError(raw);
          if (envErr) return; // the status call already reported the failure
          const rows = ((raw as { worktrees?: unknown[] } | null)?.worktrees ?? []) as Array<{
            name?: string;
            path?: string;
            branch?: string | null;
            sourceRepo?: string | null;
            isolated?: boolean;
            reason?: string | null;
          }>;
          dispatch({
            type: "setWorktrees",
            worktrees: rows
              .filter((r) => typeof r.name === "string" && typeof r.path === "string")
              .map((r) => ({
                name: r.name as string,
                path: r.path as string,
                branch: r.branch ?? null,
                sourceRepo: r.sourceRepo ?? null,
                // R388c: the daemon's verdict, carried
                // verbatim. The renderer must NOT derive
                // it from the absence of a branch.
                isolated: r.isolated === true,
                reason: r.reason ?? null,
              })),
            status: state.worktreeStatus,
          });
        })
        .catch(() => {
          // the status call surfaces the failure
        });
      return () => {
        cancelled = true;
      };
    }

    if (panel === "workflows") {
      // R373. `listWorkflows` answers `{ workflows, count, dir,
      // skipped }`.
      //
      // The daemon drops workflow files it cannot READ, so the
      // `skipped` list is what tells "the directory is empty" apart
      // from "you cannot read what is in it". The picker renders the
      // two differently; collapsing them here would make that
      // impossible.
      begin();
      void client
        .request("listWorkflows", {} as RpcValue)
        .then((raw) => {
          if (cancelled) return;
          const envErr = envelopeError(raw);
          if (envErr) {
            dispatch({
              type: "setWorkflows",
              workflows: [],
              dir: null,
              skipped: [],
            });
            fail("listWorkflows", envErr);
            return;
          }
          const listing = parseWorkflowListing(raw);
          dispatch({
            type: "setWorkflows",
            workflows: listing.workflows,
            dir: listing.dir,
            skipped: listing.skipped,
          });
          done();
        })
        .catch((e: unknown) => fail("listWorkflows", e));
      return () => {
        cancelled = true;
      };
    }

    if (panel === "update") {
      // R374. Two probes in parallel:
      //
      //   1. the verb's endpoint — does this daemon have it at all?
      //   2. `ping` — what version is the daemon actually running?
      //
      // The first is the load-bearing one: the daemon has NO update
      // RPC today, and the panel must be able to say so WITHOUT
      // hard-coding "this is unavailable" — the day the daemon grows
      // one, the same panel reports it.
      begin();
      const verb = stateRef.current.panelUpdateVerb;
      const method = UPDATE_ENDPOINTS[verb];
      // R374. NOTE: the discriminant is a STRING, not a boolean.
      //
      // TypeScript narrows a union by a boolean discriminant only when
      // `strictNullChecks` is ON. The npm gates compile TypeScript
      // with DEFAULT options — they pass the file on the command line,
      // so `tsconfig.json` is ignored and `strict` stays off — and
      // under that `!p.ok && f(p.err)` does not compile at all, even
      // though the project's own `tsc --noEmit` (`strict: true`) is
      // perfectly happy. A string discriminant narrows in BOTH modes,
      // so the two compilers can never disagree about this file again.
      const probe = client.request(method, {} as RpcValue).then(
        (raw) => ({ state: "ok" as const, raw }),
        (e: unknown) => ({ state: "err" as const, err: e }),
      );
      const ping = client.request("ping", undefined, { timeoutMs: 10_000 }).then(
        (raw) => ({ state: "ok" as const, raw }),
        (e: unknown) => ({ state: "err" as const, err: e }),
      );
      void Promise.all([probe, ping]).then(([p, g]) => {
        if (cancelled) return;
        const facts: UpdateFacts = {
          tuiVersion: TUI_VERSION,
          daemonVersion: g.state === "ok" ? daemonVersionOf(g.raw) : null,
          endpointMissing: p.state === "err" && isMissingMethod(p.err),
          reason: p.state === "ok" ? null : p.err instanceof Error ? p.err.message : String(p.err),
          reported: p.state === "ok" ? scalarRows(p.raw) : [],
        };
        dispatch({ type: "setUpdateFacts", facts });
        done();
      });
      return () => {
        cancelled = true;
      };
    }

    // "todos", "cwd", "effort", "notifications", "mode" and "help" are
    // served from local state; nothing to fetch, so nothing to await.
    //
    // R385: "mode" (the permission-mode picker) reads the mode the
    // daemon already reported in `state.permissionMode`, so it has
    // nothing to ask for either — and inventing a fetch here would
    // put a spinner over a list that is already on screen.
    //
    // R388k: "help" (the command reference) projects the command
    // CATALOG, which is compiled into the TUI. There is no RPC to make
    // and nothing to wait for.
    return () => {
      cancelled = true;
    };
    // R370: `state.panelCwdOnly` is a DEP, not an afterthought.
    // `/threads` and `/sessions` both resolve to `activePanel ===
    // "threads"`, so opening one straight after closing the other can
    // leave `activePanel` unchanged while the filter flips — without
    // this dep the panel would re-render showing the previous
    // command's row list with the new command's title.
    //
    // R388n: `state.threadsRefresh` is a DEP too — a rename changes a
    // row in the STORE, and the row list is a local copy, so it has
    // to be re-read.
  }, [
    state.activePanel,
    state.memoryTab,
    state.sessionId,
    state.panelCwdOnly,
    state.threadsRefresh,
    client,
  ]);

  useEffect(() => {
    // TUI flicker fix (R-2026-09-13-R-tui-flicker): the
    // `process.stdout.on("resize", ...)` handler was firing on
    // every ANSI re-render in Windows + Ink 5.x. Ink writes
    // cursor-position / clear-line sequences to redraw the
    // frame; the Windows console treats each write as a
    // potential buffer-shape change and re-emits `"resize"`
    // even when the actual `rows` count did not change. Each
    // spurious `resize` triggered `setH(...)` → React
    // re-render → Ink redraws → spurious resize → setH
    // → ...  a tight feedback loop the user reported as
    // "screen flashes, can't read a thing".
    //
    // The fix has two parts:
    //   1. A 80 ms debounce so a burst of resize events (one
    //      per Ink redraw) collapses into a single setH.
    //   2. A `lastH` ref guard so we only setH when the
    //      computed height actually changed — most resize
    //      events are no-ops on `rows` and now drop on the
    //      floor.
    let lastH = 20;
    let debounceId: ReturnType<typeof setTimeout> | null = null;
    const apply = (rows: number) => {
      const next = Math.max(5, rows - 6);
      if (next === lastH) return;
      lastH = next;
      setH(next);
    };
    const onResize = () => {
      if (debounceId !== null) clearTimeout(debounceId);
      debounceId = setTimeout(() => {
        debounceId = null;
        apply(process.stdout.rows ?? 24);
      }, 80);
    };
    // initial sync without going through the debounce —
    // the first frame is needed immediately so the layout
    // doesn't pop on mount.
    apply(process.stdout.rows ?? 24);
    process.stdout.on("resize", onResize);
    return () => {
      if (debounceId !== null) clearTimeout(debounceId);
      process.stdout.off("resize", onResize);
    };
  }, []);

  async function handleSubmit(text: string): Promise<void> {
    // R362 — the ordering here was the actual bug, not just the toast.
    //
    // Before: `if (state.submitting) { toast(...); return; }` sat at the
    // TOP of the function, *above* the slash handling — so despite the
    // comment claiming "Slash commands stay local to the TUI and don't need
    // a roundtrip, so we still run them even if the model is busy", a
    // streaming run silently swallowed every slash command too.
    //
    // Two real defects, one place:
    //   1. slash commands were blocked while streaming (contradicts the comment)
    //   2. prompts were dropped while streaming, after a toast claimed "queued"
    //
    // Now: slash first (local, no roundtrip, always allowed), then queue.
    const slash = handleSlash(text);
    if (slash?.local === "__EXIT__") {
      dispatch({ type: "exit" });
      exit();
      return;
    }
    if (slash?.local === "__DEMO__") {
      // R344: walk through a canned conversation that exercises
      // every visual surface. Dispatches happen on a timer so
      // the user can see each surface paint before the next
      // one lands. No RPC, no model round-trip.
      //
      // R350 (PM P1-4): the demo's permission step is now a
      // REAL wait — `runDemo` polls `stateRef.current.permissionAsk`
      // and only continues once the user has pressed 1/2/3/4 (or
      // A/Y/D/N). Earlier rounds faked the answer via a
      // setTimeout, which defeated the point of demonstrating
      // the prompt UX.
      void runDemo(dispatch, client, stateRef);
      return;
    }
    if (slash?.local === "__CLEAR__") {
      // R387 — `/clear` is a REAL clear now.
      //
      // It used to print "(clear is a no-op in this build; restart for a
      // fresh scrollback)" while the catalogue promised "clear the
      // scrollback" and the LINE renderer really did clear the screen.
      // The daemon already had the primitive (`createSession`, on both
      // transports), so the capability was never missing — only the
      // wiring was. This is R385's defect class: a command that works
      // in line mode and shows a FALSE FAILURE in Ink mode.
      //
      // The clear is ATOMIC. The daemon has to confirm a new session
      // BEFORE the scrollback is replaced: a view-only clear would hide
      // a conversation the model still remembers, and the next session
      // switch would bring the whole history back.
      void runClear((method, params) => client.request(method, params), {
        cwd: state.cwd,
      }).then((r) => {
        if (r.ok && r.sessionId) {
          dispatch({ type: "adoptSession", sessionId: r.sessionId, turns: [] });
        }
        dispatch({ type: "pushToast", kind: r.ok ? "ok" : "err", text: r.message });
      });
      return;
    }
    if (slash?.local === "__HISTORY__") {
      const lines =
        state.history.length === 0
          ? "(empty)"
          : state.history.map((h, i) => `${String(i + 1).padStart(3, " ")}  ${h}`).join("\n");
      dispatch({ type: "sideNote", kind: "history", message: lines });
      return;
    }
    if (slash?.local?.startsWith("__THEME__:")) {
      // /theme NAME — switch the active colour palette.
      //
      // R386: the name used to be CAST to a three-value union, so the
      // type system could not tell that the registry ships five
      // palettes. The registry resolves it now, and a name it does
      // not know is REPORTED rather than painted on.
      const raw = slash.local.slice("__THEME__:".length);
      const name = resolveThemeName(raw);
      if (!name) {
        dispatch({ type: "pushToast", kind: "err", text: `unknown theme: ${raw}` });
        return;
      }
      dispatch({ type: "setTheme", theme: name });
      dispatch({ type: "pushToast", kind: "info", text: `theme → ${name}` });
      return;
    }
    if (slash?.local === "__THEMES_PICK__") {
      // Bare `/theme` or `/theme-pick` — open the theme picker.
      // The picker previews by writing `themeName`, so what the user
      // sees while moving the highlight IS the theme they are about
      // to pick.
      themeBeforePickRef.current = state.themeName;
      themePickedRef.current = false;
      dispatch({ type: "setThemePickerOpen", open: true });
      return;
    }
    if (slash?.local?.startsWith("__LAYOUT__:")) {
      // /layout NAME — switch the layout preset.
      const name = slash.local.slice("__LAYOUT__:".length) as "full" | "minimal" | "focus";
      dispatch({ type: "setLayout", layout: name });
      dispatch({ type: "pushToast", kind: "info", text: `layout → ${name}` });
      return;
    }
    if (slash?.local?.startsWith("__BUDGET__:")) {
      // /budget USD — set the cost budget for the progress bar.
      const usd = Number(slash.local.slice("__BUDGET__:".length));
      dispatch({ type: "setCostBudget", usd });
      dispatch({
        type: "pushToast",
        kind: "info",
        text: usd === 0 ? "budget off" : `budget = $${usd.toFixed(2)}`,
      });
      return;
    }
    if (slash?.local === "__TURN_BUDGET_SHOW__") {
      // ★ R417: bare `/turn-budget` SHOWS the budget the engine is
      // actually running with. The numbers come from the daemon's
      // getState — the TUI never guesses them, because the daemon may
      // have been started with a command line the TUI cannot see.
      try {
        const st = (await client.request("getState")) as Record<string, unknown> | null | undefined;
        const stObj = (st ?? {}) as Record<string, unknown>;
        const secs = Number(stObj.maxTurnSeconds ?? 0);
        const turns = Number(stObj.maxTurns ?? -1);
        const timeText = secs > 0 ? `${secs} s` : "unbounded";
        const turnText = turns > 0 ? `${turns}` : "unbounded";
        dispatch({
          type: "sideNote",
          kind: "info",
          message: [
            "turn budget",
            `  time:  ${timeText}`,
            `  turns: ${turnText}`,
            "",
            "change it: /turn-budget <minutes> · /turn-budget off · /turn-budget turns <N>",
          ].join("\n"),
        });
      } catch (e) {
        dispatch({
          type: "pushToast",
          kind: "err",
          text: `could not read the turn budget: ${e instanceof Error ? e.message : String(e)}`,
        });
      }
      return;
    }
    if (slash?.local === "__TUTORIAL__") {
      // /tutorial — re-show the welcome overlay.
      dispatch({ type: "setTutorialOpen", open: true });
      return;
    }
    if (slash?.local === "__BOOKMARK_LAST__") {
      // /bookmark — bookmark the most recent turn.
      const last = state.turns[state.turns.length - 1];
      if (!last) {
        dispatch({ type: "pushToast", kind: "warn", text: "no turns to bookmark" });
        return;
      }
      dispatch({ type: "toggleBookmark", id: last.id });
      dispatch({ type: "pushToast", kind: "ok", text: `bookmarked turn #${last.id}` });
      return;
    }
    if (slash?.local?.startsWith("__BOOKMARK__:")) {
      // /bookmark N — bookmark turn by 1-based index.
      const n = Number(slash.local.slice("__BOOKMARK__:".length));
      const target = state.turns[n - 1];
      if (!target) {
        dispatch({ type: "pushToast", kind: "err", text: `turn #${n} not found` });
        return;
      }
      dispatch({ type: "toggleBookmark", id: target.id });
      dispatch({ type: "pushToast", kind: "ok", text: `bookmarked turn #${n} (id ${target.id})` });
      return;
    }
    if (slash?.local === "__SNIPPET_LIST__") {
      // /snippet list — show the saved snippets.
      const names = Object.keys(state.snippets);
      if (names.length === 0) {
        dispatch({
          type: "sideNote",
          kind: "snippet",
          message: "(no snippets yet — /snippet save <name> to save the current input)",
        });
      } else {
        const lines = names
          .sort()
          .map(
            (n) =>
              `  ${padCells(n, 20)}  ${state.snippets[n].slice(0, 50)}${state.snippets[n].length > 50 ? "…" : ""}`,
          );
        dispatch({ type: "sideNote", kind: "snippet", message: lines.join("\n") });
      }
      return;
    }
    if (slash?.local?.startsWith("__SNIPPET_SAVE__:")) {
      // /snippet save NAME — save the current input.
      const name = slash.local.slice("__SNIPPET_SAVE__:".length);
      if (!state.input.trim()) {
        dispatch({ type: "pushToast", kind: "warn", text: "no input to save" });
        return;
      }
      dispatch({ type: "saveSnippet", name, body: state.input });
      dispatch({ type: "pushToast", kind: "ok", text: `saved snippet "${name}"` });
      return;
    }
    if (slash?.local?.startsWith("__SNIPPET_LOAD__:")) {
      // /snippet load NAME — replace the current input.
      const name = slash.local.slice("__SNIPPET_LOAD__:".length);
      const body = state.snippets[name];
      if (body == null) {
        dispatch({ type: "pushToast", kind: "err", text: `snippet "${name}" not found` });
        return;
      }
      dispatch({ type: "setInput", text: body });
      dispatch({ type: "pushToast", kind: "ok", text: `loaded snippet "${name}"` });
      return;
    }
    if (slash?.local?.startsWith("__SNIPPET_DELETE__:")) {
      // /snippet delete NAME.
      const name = slash.local.slice("__SNIPPET_DELETE__:".length);
      if (state.snippets[name] == null) {
        dispatch({ type: "pushToast", kind: "err", text: `snippet "${name}" not found` });
        return;
      }
      dispatch({ type: "deleteSnippet", name });
      dispatch({ type: "pushToast", kind: "ok", text: `deleted snippet "${name}"` });
      return;
    }
    if (
      slash?.local?.startsWith("__EXPORT_MD__:") ||
      slash?.local?.startsWith("__EXPORT_JSON__:")
    ) {
      // R347: `/export` and `/export json` (no path) now fall
      // back to `<cwd>/.aethercode/exports/session-<id>-<YYYYMMDD-HHMM>.{md,json}`
      // so the user doesn't have to type a path. The helper
      // mkdir -p's the parent directory before writeFileSync
      // (writeFileSync throws ENOENT on a missing dir).
      const isJson = slash.local.startsWith("__EXPORT_JSON__:");
      const userPath = slash.local.slice(
        isJson ? "__EXPORT_JSON__:".length : "__EXPORT_MD__:".length,
      );
      void (async () => {
        try {
          const {
            exportToMarkdown,
            exportToJson,
            exportWithFrontmatter,
            defaultExportPath,
            writeExport,
          } = await import("./exportScrollback.js");
          const { mkdirSync } = await import("node:fs");
          const path =
            userPath && userPath.length > 0
              ? userPath
              : defaultExportPath(currentCwd, state.sessionId, isJson ? "json" : "md");
          // Ensure the exports/ directory exists. mkdirSync with
          // { recursive: true } is a no-op when the directory
          // already exists, so this is safe to call every time.
          mkdirSync(path.replace(/[\\/][^\\/]+$/, ""), { recursive: true });
          // R347: markdown exports get a YAML frontmatter
          // (session / model / turns / exported_at / cwd / cost)
          // so the pasted document is self-describing in GitHub
          // PRs / Obsidian. JSON stays raw so tooling can
          // round-trip it.
          const body = isJson
            ? exportToJson(state.turns)
            : exportWithFrontmatter(state.turns, state.model, state.sessionId, { cwd: currentCwd });
          writeExport(path, body);
          dispatch({
            type: "pushToast",
            kind: "ok",
            text: `exported ${state.turns.length} turns → ${path}`,
          });
        } catch (e) {
          dispatch({
            type: "pushToast",
            kind: "err",
            text: `export failed: ${(e as Error).message}`,
          });
        }
      })();
      return;
    }
    if (slash?.local === "__BANK_STATS__") {
      // R245.1: read the daemon's strategy bank and dispatch a
      // one-line sideNote. We use the same fire-and-forget
      // pattern as /export: lazy-import aethercode-memory's
      // bank-recall wrapper, call readBankStats() in a void
      // async, and surface the summary text via sideNote so
      // the user can see it in the next render tick. If the
      // daemon is down, the helper already returns a
      // "bank: down" line — no extra try/catch needed in the
      // dispatcher.
      void (async () => {
        try {
          const { readBankStats } = await import("aethercode-memory");
          const summary = await readBankStats();
          dispatch({ type: "sideNote", kind: "bank", message: summary.text });
        } catch (e) {
          dispatch({
            type: "sideNote",
            kind: "bank",
            message: `bank: error (${(e as Error).message})`,
          });
        }
      })();
      return;
    }
    if (slash?.local?.startsWith("__BANK_RECALL__:")) {
      // R245.1: same fire-and-forget as /bank-stats but with
      // a (kind, n) payload. The local token shape is
      // `__BANK_RECALL__:<kind>:<n>`. We don't URL-decode
      // either field — kinds are short ASCII identifiers and
      // n is always an integer, both opaque strings that the
      // daemon parses server-side.
      const body = slash.local.slice("__BANK_RECALL__:".length);
      const colonAt = body.lastIndexOf(":");
      const kind = colonAt >= 0 ? body.slice(0, colonAt) : body;
      const n = colonAt >= 0 ? Math.max(1, Number(body.slice(colonAt + 1)) || 3) : 3;
      void (async () => {
        try {
          const { readBankRecall } = await import("aethercode-memory");
          const summary = await readBankRecall(kind, n);
          dispatch({ type: "sideNote", kind: "bank", message: summary.text });
        } catch (e) {
          dispatch({
            type: "sideNote",
            kind: "bank",
            message: `bank: error (${(e as Error).message})`,
          });
        }
      })();
      return;
    }
    if (slash?.local === "__MEMORY_AUDIT__") {
      // R245.2: cross-process self-eval audit. Pulls the
      // bank stats + every unit, aggregates per-kind success
      // rate + Laplace-smoothed avg confidence, and renders
      // a 1-screen summary. Fire-and-forget — same pattern
      // as /bank-stats and /export. On failure the helper
      // already returns a "down" line; we just need a
      // safety net for unexpected throws.
      void (async () => {
        try {
          const { auditSelfEval } = await import("aethercode-memory");
          const summary = await auditSelfEval();
          dispatch({ type: "sideNote", kind: "memoryAudit", message: summary.text });
        } catch (e) {
          dispatch({
            type: "sideNote",
            kind: "memoryAudit",
            message: `memory-audit: error (${(e as Error).message})`,
          });
        }
      })();
      return;
    }
    // R700 — SDD product integration. The TUI dispatches
    // the sdd.* RPCs and mirrors the returned state into
    // store.sddRun so SddMode.tsx re-renders. The RPC
    // parameters come from the slash handler (commands.ts);
    // we only need the slug here for advance/abort/status,
    // which we read from store.sddRun if the user didn't pass
    // it explicitly. cwd is the daemon-side current
    // working directory from the engine (read from store).
    if (slash?.local === "__SDD_START__") {
      const intent = String((slash.rpcParams as { intent?: unknown } | undefined)?.intent ?? "");
      if (!intent) {
        dispatch({ type: "sideNote", kind: "error", message: "sdd.start: missing intent" });
        return;
      }
      void (async () => {
        try {
          const resp = await client.request<{ ok: boolean; state?: SddRunState; error?: string }>(
            "sdd.start",
            { intent, cwd: currentCwd } as RpcValue,
          );
          if (!resp.ok || !resp.state) {
            dispatch({
              type: "sideNote",
              kind: "error",
              message: `sdd.start failed: ${resp.error ?? "unknown"}`,
            });
            return;
          }
          dispatch({ type: "sddRun.set", state: resp.state });
          dispatch({
            type: "sideNote",
            kind: "info",
            message: `📐 SDD started · slug=${resp.state.slug} · phase 1/8 · ${resp.state.phases[0]?.title ?? "?"}`,
          });
        } catch (e) {
          dispatch({
            type: "sideNote",
            kind: "error",
            message: `sdd.start error: ${(e as Error).message}`,
          });
        }
      })();
      return;
    }
    if (slash?.local === "__SDD_ADVANCE__") {
      const rpcAction = String(
        (slash.rpcParams as { action?: unknown } | undefined)?.action ?? "approve",
      );
      const feedback = String(
        (slash.rpcParams as { feedback?: unknown } | undefined)?.feedback ?? "",
      );
      const sddSlug = state.sddRun?.slug;
      if (!sddSlug) {
        dispatch({
          type: "sideNote",
          kind: "error",
          message: "sdd.advance: no active run (run /sdd <intent> first)",
        });
        return;
      }
      void (async () => {
        try {
          const resp = await client.request<{
            ok: boolean;
            state?: SddRunState;
            error?: string;
            code?: string;
          }>("sdd.advance", {
            slug: sddSlug,
            action: rpcAction,
            feedback: feedback || undefined,
            cwd: currentCwd,
          } as RpcValue);
          if (!resp.ok || !resp.state) {
            dispatch({
              type: "sideNote",
              kind: "error",
              message: `sdd.advance failed (${resp.code ?? "UNKNOWN"}): ${resp.error ?? "unknown"}`,
            });
            return;
          }
          dispatch({ type: "sddRun.set", state: resp.state });
          const ph = resp.state.currentPhase ?? resp.state.phases.length;
          dispatch({
            type: "sideNote",
            kind: "info",
            message: `📐 SDD ${rpcAction} · now at phase ${ph}/${resp.state.phases.length}`,
          });
        } catch (e) {
          dispatch({
            type: "sideNote",
            kind: "error",
            message: `sdd.advance error: ${(e as Error).message}`,
          });
        }
      })();
      return;
    }
    if (slash?.local === "__SDD_ABORT__") {
      const sddSlug = state.sddRun?.slug;
      if (!sddSlug) {
        dispatch({ type: "sideNote", kind: "error", message: "sdd.abort: no active run" });
        return;
      }
      void (async () => {
        try {
          await client.request("sdd.abort", { slug: sddSlug, cwd: currentCwd } as RpcValue);
          dispatch({ type: "sddRun.clear" });
          dispatch({ type: "sideNote", kind: "info", message: "📐 SDD run aborted" });
        } catch (e) {
          dispatch({
            type: "sideNote",
            kind: "error",
            message: `sdd.abort error: ${(e as Error).message}`,
          });
        }
      })();
      return;
    }
    if (slash?.local === "__SDD_STATUS__") {
      const sddSlug = state.sddRun?.slug;
      if (!sddSlug) {
        dispatch({ type: "sideNote", kind: "info", message: "sdd.status: no active run" });
        return;
      }
      void (async () => {
        try {
          const resp = await client.request<{ ok: boolean; state?: SddRunState; error?: string }>(
            "sdd.status",
            { slug: sddSlug, cwd: currentCwd } as RpcValue,
          );
          if (!resp.ok || !resp.state) {
            dispatch({
              type: "sideNote",
              kind: "error",
              message: `sdd.status failed: ${resp.error ?? "unknown"}`,
            });
            return;
          }
          dispatch({ type: "sddRun.set", state: resp.state });
          const ph = resp.state.currentPhase ?? resp.state.phases.length;
          dispatch({
            type: "sideNote",
            kind: "info",
            message: `📐 SDD · slug=${resp.state.slug} · ${ph}/${resp.state.phases.length} · status=${resp.state.status}`,
          });
        } catch (e) {
          dispatch({
            type: "sideNote",
            kind: "error",
            message: `sdd.status error: ${(e as Error).message}`,
          });
        }
      })();
      return;
    }
    if (slash?.local === "__SDD_LIST__") {
      // R388k: /sdd-list used to be a bare `rpcMethod: "sdd.listRuns"` with
      // no params, but the daemon requires `{cwd}` — so the command failed
      // here too, with "cwd is required". Now it is a local sentinel, and
      // only the renderer knows the cwd it is running in.
      void (async () => {
        try {
          const resp = await client.request<{ ok: boolean; runs?: unknown; error?: string }>(
            "sdd.listRuns",
            { cwd: currentCwd } as RpcValue,
          );
          if (!resp.ok) {
            dispatch({
              type: "sideNote",
              kind: "error",
              message: `sdd.listRuns failed: ${resp.error ?? "unknown"}`,
            });
            return;
          }
          const runs = extractRuns(resp);
          if (runs.length === 0) {
            dispatch({
              type: "sideNote",
              kind: "info",
              message: `📐 no SDD run under ${currentCwd}`,
            });
            return;
          }
          const lines = runs.map((run) => {
            const active = isActiveRun(run) ? "•" : " ";
            const ph = run.currentPhase ? `phase ${run.currentPhase}` : "";
            // R388m: pad in CELLS — `padEnd` pads by character count, so
            // a Chinese slug/status made the columns drift right.
            return `  ${active} ${padCells(run.slug, 22)} ${padCells(run.status || "?", 9)} ${ph}`;
          });
          dispatch({
            type: "sideNote",
            kind: "info",
            message: [`📐 SDD runs · ${currentCwd}`, ...lines].join("\n"),
          });
        } catch (e) {
          dispatch({
            type: "sideNote",
            kind: "error",
            message: `sdd.listRuns error: ${(e as Error).message}`,
          });
        }
      })();
      return;
    }
    // R700d — /sdd-view [N] shows the artefact on disk (first
    // 80 lines) + a file:// link. The artefact path comes from
    // sddRun.phases[N-1].path, which the daemon populates when
    // it emits the SddRunState over RPC. When no phase is given
    // we default to the run's currentPhase.
    if (
      slash?.local === "__SDD_VIEW__" ||
      slash?.local === "__SDD_DIFF__" ||
      slash?.local === "__SDD_SNAPSHOT__"
    ) {
      const sddRun = state.sddRun;
      if (!sddRun) {
        dispatch({ type: "sideNote", kind: "error", message: "sdd: no active run" });
        return;
      }
      const phaseParam = (slash.rpcParams as { phase?: number | null } | undefined)?.phase;
      const phaseIdx =
        phaseParam && phaseParam >= 1 && phaseParam <= sddRun.phases.length
          ? phaseParam - 1
          : (sddRun.currentPhase ?? 1) - 1;
      const phase = sddRun.phases[phaseIdx];
      if (!phase || !phase.path) {
        dispatch({
          type: "sideNote",
          kind: "error",
          message: `sdd: phase ${phaseIdx + 1} has no artefact yet`,
        });
        return;
      }
      const path = phase.path;
      void (async () => {
        try {
          const fs = await import("node:fs");
          const lines = fs.readFileSync(path, "utf-8").split(/\r?\n/);
          if (slash?.local === "__SDD_SNAPSHOT__") {
            dispatch({ type: "sddCache.set", phase: phaseIdx + 1, lines });
            dispatch({
              type: "sideNote",
              kind: "info",
              message: `📐 cached snapshot for phase ${phaseIdx + 1} (${lines.length} lines)`,
            });
            return;
          }
          const cached = state.sddCache[phaseIdx + 1] ?? null;
          setSddReview({
            path,
            lines,
            previousLines: slash.local === "__SDD_DIFF__" ? cached : null,
          });
          dispatch({
            type: "sideNote",
            kind: "info",
            message: `📂 viewing ${path} (${lines.length} lines${cached ? `, diff vs cached ${cached.length} lines` : ""})`,
          });
        } catch (e) {
          dispatch({
            type: "sideNote",
            kind: "error",
            message: `sdd read ${path}: ${(e as Error).message}`,
          });
        }
      })();
      return;
    }
    if (slash?.local === "__SDD_CLEAR_CACHE__") {
      dispatch({ type: "sddCache.clear" });
      setSddReview(null);
      dispatch({ type: "sideNote", kind: "info", message: "📐 cleared sdd cache + viewer" });
      return;
    }
    // R362 — panel claim. Lookup goes through `panelIntents.ts`
    // instead of a hand-written `if (local === "__X__")` chain, so
    // a sentinel emitted by `commands.ts` can never reach the
    // fallback below without first being given a declared owner.
    //
    // `bareSentinel` strips the `:<arg>` suffix (`__MCP_LOGIN__:gh`)
    // so the registry's bare-token keys resolve.
    //
    // R385: every sentinel the command layer emits now has an owner
    // on BOTH renderers, and `scripts/test/r385-mode-surface.test.mjs`
    // requires it — so the fallback below is the LAST resort for a
    // sentinel the registry does not know, not the normal path for a
    // feature that happens to live in line mode only.
    const panelLocal = slash?.local;
    if (panelLocal) {
      const bare = bareSentinel(panelLocal);
      const intent = intentForSentinel(bare);
      const panelId = intent ? PANEL_BY_INTENT[intent.id] : undefined;
      if (panelId) {
        // R370: cwd-scoped intents (today: `session-picker` =
        // `/sessions`) get their filter flag here, once, at the only
        // place a panel is opened. Every other consumer reads
        // `state.panelCwdOnly` and does not re-derive it, so the
        // filter cannot disagree between the fetch and the header.
        //
        // R374: same rule for the update verb. Three sentinels share
        // ONE panel, and the verb says which operation the user
        // asked for. It is decided HERE — the only place a panel is
        // opened — so the probe and the render cannot disagree.
        dispatch({
          type: "openPanel",
          id: panelId,
          cwdOnly: intent ? CWD_SCOPED_INTENTS.has(intent.id) : false,
          updateVerb: updateVerbForSentinel(bare),
        });
        return;
      }
    }
    if (slash?.local) {
      // R362: the fallback must be a SENTENCE, never the raw
      // token. Pre-R362 this printed `__MCP_VIEWER__` straight to
      // the user; `describeSentinel` resolves the intent and
      // renders its title plus why it is not available.
      //
      // `describeSentinel` returns its argument UNCHANGED when the
      // token has no registry entry (a sentinel the registry does
      // not own). Passing that through would re-introduce exactly
      // the leak this branch exists to close,
      // so anything still shaped like a token gets a fixed
      // sentence instead.
      const bare = bareSentinel(slash.local);
      const described = describeSentinel(bare, "ink");
      dispatch({
        type: "sideNote",
        kind: "info",
        message: described.includes("__")
          ? "no panel for that command in the TUI yet — /help lists what is supported"
          : described,
      });
      return;
    }
    if (slash?.rpcMethod) {
      // R375: the run-control verbs go through the SAME functions the
      // status bar's buttons use. Before R375 the slash commands and
      // the buttons were two implementations of one idea, and the
      // buttons' one was pointing at a method this daemon does not
      // have.
      if (slash.rpcMethod === RUN_STOP_METHOD) {
        const p = (slash.rpcParams ?? {}) as { runId?: string };
        await stopActiveRun(p.runId ?? null);
        return;
      }
      if (slash.rpcMethod === RUN_PAUSE_METHOD) {
        const p = (slash.rpcParams ?? {}) as { stopped?: boolean };
        await pauseAutoContinue(p.stopped !== false);
        return;
      }
      // R385: `/mode <name>`, `/no-confirm` and the picker's Enter are
      // the SAME operation, so they go through the SAME function — one
      // request, one toast, one description of what the mode means.
      //
      // Before this round the slash path carried its own copy of the
      // mode→blurb table (six `===` arms), the picker had none, and
      // the two could not agree about a mode the daemon accepted.
      if (slash.rpcMethod === "setPermissionMode") {
        const requested = String((slash.rpcParams as { mode?: unknown } | undefined)?.mode ?? "");
        if (requested) {
          await applyPermissionMode(requested);
          return;
        }
      }
      // ★ R417: the turn budget gets a SENTENCE, not a JSON dump. The
      // daemon answers with the EFFECTIVE values (it normalises the turn
      // count to its own -1 sentinel), so the message reports what the
      // engine will actually do — not what the request asked for.
      if (slash.rpcMethod === "setTurnBudget") {
        try {
          const r = (await client.request("setTurnBudget", (slash.rpcParams ?? {}) as RpcValue)) as
            Record<string, unknown> | null | undefined;
          const obj = (r ?? {}) as Record<string, unknown>;
          if (obj.ok === false) {
            dispatch({
              type: "pushToast",
              kind: "err",
              text: `turn budget rejected: ${String(obj.error ?? "unknown reason")}`,
            });
            return;
          }
          const secs = Number(obj.maxTurnSeconds ?? 0);
          const turns = Number(obj.maxTurns ?? -1);
          dispatch({
            type: "sideNote",
            kind: "info",
            message: [
              "turn budget",
              `  time:  ${secs > 0 ? `${secs} s` : "unbounded"}`,
              `  turns: ${turns > 0 ? `${turns}` : "unbounded"}`,
            ].join("\n"),
          });
        } catch (e) {
          dispatch({
            type: "pushToast",
            kind: "err",
            text: `turn budget failed: ${e instanceof Error ? e.message : String(e)}`,
          });
        }
        return;
      }
      try {
        const result = await client.request<unknown>(slash.rpcMethod, slash.rpcParams as RpcValue);
        // pretty-print the metrics snapshot. For other
        // RPCs we fall back to a plain JSON dump.
        if (slash.rpcMethod === "getMetrics" && result && typeof result === "object") {
          const m = result as Record<string, unknown>;
          const fmt = (n: unknown) => (typeof n === "number" ? n.toFixed(3) : String(n));
          const lines: string[] = [];
          lines.push("engine metrics");
          // ★ R420u (B28): THE DECOMPOSITION GAUGES, READABLE ★ the raw
          // key dump below is the whole snapshot; this block is the part a
          // reader came for — "was the plan any good?" — and it does not
          // depend on the terminal being wide enough for a chip.
          lines.push(...formatDecompositionBlock(readDecompositionGauges(m)));
          // ★ R452 (B53): THE COMPRESSION COUNTERS ★ the daemon has
          // published them for a long time and NOTHING read them — the
          // raw key dump below shows "l5Compacts  0", a number with no
          // meaning attached. This block is the readable form.
          lines.push(...formatCompressionBlock(readCompressionMetrics(m)));
          for (const k of Object.keys(m)) {
            const v = m[k];
            if (typeof v === "number" && (k === "errorRate" || k === "cacheHitRate")) {
              lines.push(`  ${padCells(k, 18)}  ${fmt((v as number) * 100)}%`);
            } else if (typeof v === "number" && k === "costUsd") {
              lines.push(`  ${padCells(k, 18)}  ${fmt(v)}`);
            } else {
              lines.push(`  ${padCells(k, 18)}  ${v}`);
            }
          }
          dispatch({ type: "sideNote", kind: "metrics", message: lines.join("\n") });
        } else if (slash.rpcMethod === "getTraces" && result && typeof result === "object") {
          // pretty-print the trace snapshot. The shape is
          // {inFlight, completed, traces: [{traceId, name,
          // startMs, endMs, status, durationMs, attrs}, ...]}.
          // We surface the most recent N spans as a small table:
          // status icon + name + duration. ★ R421: THE SIDE NOTE IS
          // THE ONE COPY ★ The state used to keep a second copy of
          // this table — the spans, the in-flight count and the
          // completed count — that nothing ever read. So the /trace
          // output had two homes, and one of them was invisible.
          const r = result as {
            inFlight?: number;
            completed?: number;
            traces?: Array<Record<string, unknown>>;
          };
          const traces = Array.isArray(r.traces) ? r.traces : [];
          const inFlight = typeof r.inFlight === "number" ? r.inFlight : 0;
          const completed = typeof r.completed === "number" ? r.completed : 0;
          const lines: string[] = [];
          lines.push(`traces (${traces.length} shown, ${completed} total, ${inFlight} in flight)`);
          for (const t of traces) {
            const name = String(t.name ?? "?");
            const status = String(t.status ?? "?");
            const dur = typeof t.durationMs === "number" ? t.durationMs : 0;
            const durStr = dur < 1000 ? `${dur}ms` : `${(dur / 1000).toFixed(2)}s`;
            const icon = status === "ok" ? "✓" : status === "error" ? "✗" : "·";
            lines.push(`  ${icon} ${padCells(name, 20)}  ${durStr.padStart(8, " ")}  ${status}`);
          }
          if (traces.length === 0) {
            lines.push("  (no traces yet — run a query to populate)");
          }
          dispatch({ type: "sideNote", kind: "trace", message: lines.join("\n") });
        } else if (slash.rpcMethod === "getTrace" && result && typeof result === "object") {
          // render a single trace as a tree. The shape is
          // {traceId, inFlight, completed, spans: [{traceId,
          // name, parentSpanId, ...}, ...]}. ★ R421: THE TREE IS
          // DRAWN HERE AND NOWHERE ELSE ★ The state used to keep the
          // tree and the trace id as well, and nothing read either —
          // the pretty printer below was the only place the tree was
          // ever drawn, with ├─/└─ connectors, inline.
          const r = result as {
            traceId?: string;
            inFlight?: number;
            completed?: number;
            spans?: Array<Record<string, unknown>>;
          };
          const spans = Array.isArray(r.spans) ? r.spans : [];
          const traceId =
            typeof r.traceId === "string"
              ? r.traceId
              : ((slash.rpcParams as { traceId?: string } | undefined)?.traceId ?? "?");
          const lines: string[] = [];
          lines.push(
            `trace ${traceId} (${spans.length} spans, ${typeof r.completed === "number" ? r.completed : 0} total in recorder)`,
          );
          if (spans.length === 0) {
            lines.push("  (empty — root evicted or unknown id)");
          } else {
            // Build children-by-parent map. The root is the span
            // whose traceId equals the requested id; orphans
            // (parent missing from the spans list) get rendered
            // at the top with no connectors. A node is an orphan
            // iff its parentSpanId is set AND its parent is not
            // in the spans list.
            interface TNode {
              id: string;
              name: string;
              status: string;
              dur: number;
              children: TNode[];
            }
            const byId = new Map<string, TNode>();
            const childrenOf = new Map<string, TNode[]>();
            let rootNode: TNode | null = null;
            for (const s of spans) {
              const id = String(s.traceId ?? "?");
              const name = String(s.name ?? "?");
              const status = String(s.status ?? "?");
              const dur = typeof s.durationMs === "number" ? s.durationMs : 0;
              const node: TNode = { id, name, status, dur, children: [] };
              byId.set(id, node);
              if (id === traceId) rootNode = node;
            }
            for (const s of spans) {
              const id = String(s.traceId ?? "?");
              const parent = (s.parentSpanId as string | null | undefined) ?? null;
              const node = byId.get(id);
              if (!node) continue;
              // An "orphan" is any span whose parent is missing
              // from the spans list (regardless of whether the
              // parent's parentSpanId is null). We collect them
              // under the sentinel key "__orphans__" so we can
              // render them flat at the top.
              if (parent == null || !byId.has(parent)) {
                let arr = childrenOf.get("__orphans__");
                if (!arr) {
                  arr = [];
                  childrenOf.set("__orphans__", arr);
                }
                arr.push(node);
              } else {
                let arr = childrenOf.get(parent);
                if (!arr) {
                  arr = [];
                  childrenOf.set(parent, arr);
                }
                arr.push(node);
              }
            }
            // Wire children into every node (not just the root)
            // so grandchild nesting works.
            for (const [id, node] of byId) {
              node.children = childrenOf.get(id) ?? [];
            }
            // Emit. The order: requested root (if present),
            // then its descendants depth-first. Orphans (if the
            // root is missing) get a "(root not found)" header.
            const emit = (node: TNode, prefix: string, isLast: boolean) => {
              const icon = node.status === "ok" ? "✓" : node.status === "error" ? "✗" : "·";
              const durStr = node.dur < 1000 ? `${node.dur}ms` : `${(node.dur / 1000).toFixed(2)}s`;
              const connector = prefix === "" ? "" : isLast ? "└─ " : "├─ ";
              lines.push(
                `  ${prefix}${connector}${icon} ${padCells(node.name, 20)}  ${durStr.padStart(8, " ")}  ${node.status}`,
              );
              const kids = node.children;
              for (let i = 0; i < kids.length; i++) {
                const k = kids[i];
                const childPrefix = prefix === "" ? "  " : prefix + (isLast ? "   " : "│  ");
                emit(k, childPrefix, i === kids.length - 1);
              }
            };
            if (rootNode) {
              emit(rootNode, "", true);
            } else {
              lines.push(`  (root ${traceId} not in the recorder — showing orphans)`);
              const orphans = childrenOf.get("__orphans__") ?? [];
              for (let i = 0; i < orphans.length; i++) {
                emit(orphans[i], "", i === orphans.length - 1);
              }
            }
          }
          dispatch({ type: "sideNote", kind: "traceTree", message: lines.join("\n") });
        } else if (slash.rpcMethod === "listAgents" && result && typeof result === "object") {
          // prior round-sync: pretty-print the agent list as a
          // "name | model" table. The shape is
          // {ok, count, agents: [{name, description,
          // displayName, model, lastModifiedMs}, ...]}.
          // Empty / missing model column shows "(default)"
          // — same UX as the desktop AgentsPanel model
          // badge so the two surfaces match.
          const r = result as {
            count?: number;
            agents?: Array<{
              name?: string;
              description?: string;
              displayName?: string;
              model?: string;
            }>;
          };
          const agents = Array.isArray(r.agents) ? r.agents : [];
          const lines: string[] = [];
          lines.push(`agents (${r.count ?? agents.length})`);
          if (agents.length === 0) {
            lines.push("  (no agents — run the desktop editor to create one)");
          } else {
            // R388m: the name column is measured in CELLS. A Chinese
            // display name is twice as wide as its character count, and
            // the character-count width made the column one cell short
            // per CJK agent — the model column drifted right.
            const nameWidth = maxCells([
              "name",
              ...agents.map((a) => a.displayName || a.name || ""),
            ]);
            lines.push(`  ${padCells("name", nameWidth)}  model`);
            for (const a of agents) {
              const nm = a.displayName || a.name || "?";
              const mdl = a.model && a.model.length > 0 ? a.model : "(default)";
              lines.push(`  ${padCells(nm, nameWidth)}  ${mdl}`);
              if (a.description) {
                lines.push(`  ${padCells("", nameWidth)}    ${a.description}`);
              }
            }
          }
          dispatch({ type: "sideNote", kind: "agents", message: lines.join("\n") });
        } else if (slash.rpcMethod === "getAgentBody" && result && typeof result === "object") {
          // prior round-sync: show an agent's body +
          // frontmatter. The shape is
          // {ok, name, body, path, description,
          // displayName, model, lastModifiedMs}.
          const r = result as {
            ok?: boolean;
            name?: string;
            body?: string;
            path?: string;
            description?: string;
            displayName?: string;
            model?: string;
            error?: string;
          };
          if (r.ok === false) {
            dispatch({ type: "log", message: `agent not found: ${r.error ?? r.name ?? "?"}` });
          } else {
            const lines: string[] = [];
            lines.push(`agent: ${(r.displayName || r.name) ?? "?"}`);
            if (r.path) lines.push(`  path:  ${r.path}`);
            if (r.description) lines.push(`  desc:  ${r.description}`);
            lines.push(`  model: ${r.model && r.model.length > 0 ? r.model : "(engine default)"}`);
            lines.push("");
            lines.push("--- body ---");
            lines.push(r.body ?? "(empty)");
            dispatch({ type: "sideNote", kind: "agent", message: lines.join("\n") });
          }
        } else if (slash.rpcMethod === "getSystemPrompt" && result && typeof result === "object") {
          // pretty-print the system prompt the
          // model is currently seeing. Delegates to
          // formatSystemPrompt (in prompt-formatter.ts)
          // so the contract is unit-testable and the
          // renderer doesn't carry parsing logic.
          //
          // also push a 2-second toast
          // summarising the response. The sideNote
          // stays in the scrollback for users who want
          // to scroll back to it; the toast gives the
          // "you ran a command" feedback in the same
          // way other RPCs do (e.g. /metrics, /traces).
          // The toast text mirrors the sideNote's
          // first line so the two views never disagree.
          const r = result as {
            text?: string;
            totalChars?: number;
            sectionCount?: number;
            sections?: Array<{
              name?: string;
              length?: number;
              source?: string;
              firstLine?: string;
            }>;
          };
          const formatted = formatSystemPrompt(r);
          dispatch({ type: "sideNote", kind: "systemPrompt", message: formatted });
          const sectionCount =
            typeof r.sectionCount === "number"
              ? r.sectionCount
              : Array.isArray(r.sections)
                ? r.sections.length
                : 0;
          const totalChars =
            typeof r.totalChars === "number"
              ? r.totalChars
              : typeof r.text === "string"
                ? r.text.length
                : 0;
          if (sectionCount > 0) {
            dispatch({
              type: "pushToast",
              kind: "info",
              text: `system prompt: ${sectionCount} sections, ${totalChars} chars (run /prompt <name> to drill down)`,
            });
          } else {
            dispatch({
              type: "pushToast",
              kind: "warn",
              text: "system prompt: empty (no sections)",
            });
          }
        } else if (
          slash.rpcMethod === "getSystemPromptSection" &&
          result &&
          typeof result === "object"
        ) {
          // drill-down. The /prompt <name> variant
          // routes here. The response carries {ok, name,
          // source, length, text} on success and {ok: false,
          // error, available: [...]} on failure. The
          // formatter handles both shapes — we just forward
          // the wire payload and trust the formatter.
          const r = result as {
            ok?: boolean;
            name?: string;
            source?: string;
            length?: number;
            text?: string;
            error?: string;
            available?: string[];
          };
          dispatch({
            type: "sideNote",
            kind: "systemPromptSection",
            message: formatSystemPromptSection(r),
          });
        } else if (slash.rpcMethod === "session/tokens" && result && typeof result === "object") {
          // R379 — the token report used to be a raw JSON dump.
          dispatch({
            type: "sideNote",
            kind: "tokens",
            message: formatSessionTokens(result),
          });
        } else if (slash.rpcMethod === "rewind" && result && typeof result === "object") {
          dispatch({
            type: "sideNote",
            kind: "rewind",
            message: formatRewind(result),
          });
        } else if (slash.rpcMethod === "agent/setDefault" && result && typeof result === "object") {
          dispatch({
            type: "sideNote",
            kind: "agent",
            message: formatSetDefaultAgent(result),
          });
        } else {
          dispatch({
            type: "sideNote",
            kind: "rpc",
            message: `${slash.rpcMethod} → ${JSON.stringify(result)}`,
          });
        }
      } catch (e) {
        dispatch({ type: "log", message: `${slash.rpcMethod} failed: ${(e as Error).message}` });
      }
      return;
    }
    // R362 — a prompt typed while a run is in flight is QUEUED, not dropped.
    // This is the path the old "model is still working - prompt queued" toast
    // claimed to take. It now actually exists.
    if (state.submitting) {
      dispatch({ type: "enqueuePrompt", text });
      const pos = state.pendingPrompts.length; // 0-based index of the entry just pushed
      dispatch({
        type: "pushToast",
        kind: "info",
        text:
          pos === 0
            ? "model is still working - prompt queued (sends when this run ends)"
            : `model is still working - prompt queued (#${pos + 1})`,
      });
      return;
    }
    void sendPrompt(text);
  }

  /**
   * The single send path for a non-slash prompt, shared by the direct submit
   * and the queue drain. Extracted in R362 so the queued-prompt path cannot
   * drift away from the live one (they must produce identical turn history,
   * status transitions and error handling — a queued prompt that renders or
   * errors differently is worse than no queue).
   */
  async function sendPrompt(text: string): Promise<void> {
    dispatch({ type: "submit" });
    try {
      // R363 — the `query` response carries `{runId, accepted}`. This
      // is the ONLY reliable place the TUI learns the id it must hand
      // back to `cancel`, so it has to be captured here rather than
      // left to the notification fallback. A daemon that answers
      // `{ok:false, busyRunId}` (session lock held) is also handled:
      // we adopt `busyRunId` so Esc can stop the run that is actually
      // blocking us instead of dead-ending on a cancel we can't send.
      const resp =
        (await client.request<{
          runId?: string;
          accepted?: boolean;
          ok?: boolean;
          busyRunId?: string;
          error?: string;
        }>("query", { prompt: text })) ?? {};
      const runId = resp.runId ?? resp.busyRunId ?? null;
      if (runId) dispatch({ type: "setActiveRunId", runId });
      if (resp.ok === false || resp.accepted === false) {
        // The daemon refused the turn (session busy). Do NOT go into
        // streaming: there is no run to watch. Surface the reason and
        // leave the queue intact so the prompt retries after the live
        // run ends.
        dispatch({ type: "streamEnd", stopReason: "error" });
        dispatch({
          type: "pushToast",
          kind: "warn",
          text: resp.error ? `run refused: ${resp.error}` : "run refused by daemon",
        });
      }
      // The full lifecycle is observed via stream_event notifications.
    } catch (e) {
      dispatch({ type: "streamEnd", stopReason: "error" });
      dispatch({ type: "log", message: `query failed: ${(e as Error).message}` });
      // capture the error for the dedicated error card.
      const err = e as Error;
      dispatch({
        type: "setLastError",
        error: { message: err.message, ts: Date.now(), stack: err.stack },
      });
    }
  }

  /**
   * R363/R375 — interrupt the run currently in flight.
   *
   * Wired to Esc (and Ctrl-C's non-exit sibling path). The daemon's
   * cancel is R721-hard: thread interrupt + destroyForcibly on the
   * recorded children + a 5s `Thread.stop` fallback, so it settles in
   * milliseconds for a cooperative model and ≤5s for a wedged one.
   *
   * Three rules this function exists to enforce:
   *
   *  1. **Never fire blind.** `cancel` is keyed by runId and the daemon
   *     hard-fails without one. If we don't have an id we say so in
   *     human words instead of sending a request that is guaranteed to
   *     error.
   *  2. **Never fire twice.** `requestCancelRun` is a no-op the second
   *     time, and the guard here makes it a no-op even before the
   *     reducer has re-rendered.
   *  3. **Never swallow the failure.** If the cancel RPC itself fails
   *     (old daemon, transport drop) we must clear `cancelRequested`,
   *     otherwise the strip shows "stopping..." forever on a run that
   *     is still happily running.
   *
   * R375: this is now the ONE implementation of "stop". Esc, the
   * status bar's Stop button and the `/stop` command all come through
   * here. Before R375 the button called `task/kill` — a method this
   * daemon does not register — and its rejection was swallowed, so the
   * button did nothing at all.
   */
  async function stopActiveRun(explicitRunId?: string | null): Promise<void> {
    if (cancelSentRef.current) return;
    const runId = explicitRunId ?? stateRef.current.activeRunId;
    if (!runId) {
      dispatch({
        type: "pushToast",
        kind: "warn",
        text: runNothingInFlight(),
      });
      return;
    }
    cancelSentRef.current = true;
    dispatch({ type: "requestCancelRun" });
    dispatch({
      type: "pushToast",
      kind: "info",
      text: runOutcome("stop", true, { runId }),
    });
    try {
      await client.request(RUN_STOP_METHOD, runParams("stop", { runId }));
    } catch (e) {
      // The daemon may not know this run (it already finished), or the
      // transport dropped. Either way the run is not ours to stop, so
      // release the latch and let the strip go back to normal.
      cancelSentRef.current = false;
      dispatch({ type: "setCancelSettled" });
      dispatch({
        type: "pushToast",
        kind: "err",
        text: runOutcome("stop", false, { error: (e as Error).message }),
      });
    }
  }

  /**
   * R375 — pause / resume this session's automatic continuation.
   *
   * The daemon owns the flag (`setContinuationStopped` → the engine's
   * continuation dispatcher) and clears it on the next user-prompt
   * submit, so the TUI's mirror is cleared in the same place. The
   * daemon also cancels the pending countdown when the flag goes on,
   * which is why pausing takes effect immediately rather than after
   * the countdown window.
   *
   * Before R375 this capability was never called at all: the status
   * bar's Pause button asked for `task/pause`, a method that exists
   * nowhere.
   */
  async function pauseAutoContinue(paused: boolean): Promise<void> {
    const action: RunAction = paused ? "pause" : "continue";
    // R375 — idempotent, and it says so. Firing a request whose only
    // effect is to set a flag to the value it already has would be
    // noise dressed up as feedback.
    if (stateRef.current.continuationPaused === paused) {
      const already = runAlreadyInState(action);
      if (already) {
        dispatch({ type: "pushToast", kind: "info", text: already });
        return;
      }
    }
    try {
      await client.request(RUN_PAUSE_METHOD, runParams(action));
      dispatch({ type: "setContinuationPaused", paused });
      dispatch({
        type: "pushToast",
        kind: "info",
        text: runOutcome(action, true),
      });
    } catch (e) {
      dispatch({
        type: "pushToast",
        kind: "err",
        text: runOutcome(action, false, { error: (e as Error).message }),
      });
    }
  }

  /**
   * R377 — set the reasoning effort for real.
   *
   * <p>The daemon calls it a VARIANT: `switchVariant { variant: "<name>" }`
   * answers with the RESOLVED preset, so the toast reports what the
   * daemon actually applied — not the name the TUI asked for. (A name
   * the daemon does not know falls back to its bundled default, and a
   * toast that echoed the request would be lying.)
   */
  async function applyEffort(variant: string): Promise<void> {
    try {
      const r = (await client.request(EFFORT_METHOD, { variant })) as
        { ok?: boolean; variant?: string; activeVariant?: VariantInfo } | null | undefined;
      if (!r?.ok) {
        dispatch({
          type: "pushToast",
          kind: "err",
          text: `reasoning effort not changed — the daemon refused ${variant}`,
        });
        return;
      }
      dispatch({ type: "setEffortCurrent", effort: r.activeVariant?.name ?? r.variant ?? variant });
      dispatch({
        type: "pushToast",
        kind: "info",
        text: `reasoning effort → ${r.activeVariant ? variantLine(r.activeVariant) : (r.variant ?? variant)}`,
      });
    } catch (e) {
      dispatch({
        type: "pushToast",
        kind: "err",
        text: `reasoning effort not changed — ${(e as Error).message}`,
      });
    }
  }

  /**
   * R385 — set the permission mode for real.
   *
   * <p>The daemon's `setPermissionMode` resolves its argument with
   * `PermissionMode.valueOf(...)`, so it answers with the mode it
   * actually applied. The toast reports THAT, not the name the user
   * picked — the same rule `applyEffort` follows, and for the same
   * reason: an echo of the request would be a claim the daemon never
   * made.
   *
   * <p>Both routes into this function — the picker's Enter and the
   * `/mode <name>` slash command — go through here, so the picker and
   * the command cannot describe the same mode differently.
   */
  /**
   * R458 — set the model for real.
   *
   * <p>The daemon's `setModel` reads the key `model`
   * (`stringOrThrow(p, "model")`) and answers `{ sessionId,
   * model }`.  The toast reports the ANSWER, not the request — the
   * same rule `applyPermissionMode` follows, and for the same
   * reason: an echo of the request would be a claim the daemon
   * never made.
   *
   * <p>Both routes into this function — the picker's Enter and
   * the `/model <name>` slash command — go through here, so the
   * picker and the command cannot describe the same change
   * differently.
   *
   * @returns whether the daemon accepted the model.
   */
  async function applyModel(model: string): Promise<boolean> {
    try {
      const r = (await client.request("setModel", { model })) as
        { ok?: boolean; model?: string; error?: string } | null | undefined;
      if (r && r.ok === false) {
        dispatch({
          type: "pushToast",
          kind: "err",
          text: `model not changed — ${r.error ?? "the daemon refused it"}`,
        });
        return false;
      }
      const applied = r?.model ?? model;
      dispatch({
        type: "pushToast",
        kind: "ok",
        text: `model -> ${applied}`,
      });
      // The daemon says which model is in force; we keep THAT, not
      // the name we asked for.
      dispatch({
        type: "setModelRows",
        rows: state.modelRows,
        currentModel: applied,
      });
      return true;
    } catch (e) {
      dispatch({
        type: "pushToast",
        kind: "err",
        text: `model not changed — ${e instanceof Error ? e.message : String(e)}`,
      });
      return false;
    }
  }

  /**
   * R482: set the intent-profile override.
   *
   * <p>The daemon's `setProfile` reads the key `profile` and answers
   * `{ ok, sessionId, profile, profiles }` — where `profile` is the
   * override it applied (null for "auto") and `profiles` is the same
   * catalogue `getState` publishes.  The toast reports the ANSWER, not
   * the request: the daemon REJECTS an unknown name instead of falling
   * back, so a request echoed back would be a claim the daemon never
   * made.
   *
   * <p>Both routes into this function — the picker's Enter and the
   * `/profile <name>` slash command — go through here, so the picker
   * and the command cannot describe the same change differently.
   *
   * @returns whether the daemon accepted the profile.
   */
  async function applyProfile(profile: string): Promise<boolean> {
    try {
      const r = (await client.request("setProfile", { profile })) as
        | {
            ok?: boolean;
            profile?: string | null;
            profiles?: unknown;
            error?: string;
          }
        | null
        | undefined;
      if (r && r.ok === false) {
        dispatch({
          type: "pushToast",
          kind: "err",
          text: `profile not changed — ${r.error ?? "the daemon refused it"}`,
        });
        return false;
      }
      // The daemon says which profile is in force; we keep THAT, not
      // the name we asked for.  A null profile means "auto" -- the
      // intent classifier decides.
      const applied = readProfileOverride(r) ?? "auto";
      dispatch({
        type: "pushToast",
        kind: "ok",
        text: `profile -> ${applied}`,
      });
      dispatch({
        type: "setProfileRows",
        // The answer carries the catalogue too.  If it did not (an older
        // daemon, or a transport that dropped it), keep what we already
        // have rather than blanking the picker.
        rows: readProfileRows(r).length > 0 ? readProfilePickerRows(r) : state.profileRows,
      });
      // R486: the PIN moves into the verdict -- that is where it lives
      // now (one field, one owner).  The daemon's answer says which
      // profile is in force; we keep THAT, not the name we asked for.
      dispatch({
        type: "setVerdict",
        verdict: { ...state.verdict, profileOverride: readProfileOverride(r) },
      });
      return true;
    } catch (e) {
      dispatch({
        type: "pushToast",
        kind: "err",
        text: `profile not changed — ${e instanceof Error ? e.message : String(e)}`,
      });
      return false;
    }
  }

  async function applyPermissionMode(mode: string): Promise<void> {
    try {
      const r = (await client.request("setPermissionMode", { mode })) as
        { ok?: boolean; mode?: string; error?: string } | null | undefined;
      // The daemon answers `{sessionId, mode}`; an `ok: false` with an
      // `error` is the "no such session" path.
      if (r && r.ok === false) {
        dispatch({
          type: "pushToast",
          kind: "err",
          text: `permission mode not changed — ${r.error ?? "the daemon refused it"}`,
        });
        return;
      }
      const applied = r?.mode ?? mode;
      dispatch({ type: "setPermissionMode", mode: applied });
      dispatch({
        type: "pushToast",
        kind: applied === MODE.DEFAULT ? "info" : "ok",
        text: `mode → ${applied}: ${permissionModeBlurb(applied)}. Run /mode to change again.`,
      });
    } catch (e) {
      dispatch({
        type: "pushToast",
        kind: "err",
        text: `permission mode not changed — ${(e as Error).message}`,
      });
    }
  }

  /**
   * R362 — drain the prompt queue.
   *
   * Fires whenever the run stops (`submitting` flips false) and the queue is
   * non-empty: pops the oldest prompt and sends it through the SAME
   * `sendPrompt` path the live submit uses.
   *
   * Deliberately an effect rather than a reducer side effect: the reducer is
   * pure and cannot issue the `query` RPC. The reducer flips `submitting`;
   * this reacts.
   *
   * Guarded on `state.submitting` so we never double-fire: React StrictMode
   * double-invokes effects in development, and a double-dispatch would send
   * the queued prompt twice.
   */
  useEffect(() => {
    if (state.submitting) return;
    const next = state.pendingPrompts[0];
    if (!next) return;
    dispatch({ type: "dequeuePrompt" });
    dispatch({
      type: "pushToast",
      kind: "info",
      text:
        state.pendingPrompts.length > 1
          ? `sending queued prompt (${state.pendingPrompts.length - 1} still queued)`
          : "sending queued prompt",
    });
    void sendPrompt(next);
    // `state.pendingPrompts` is the trigger. Depending on the full state
    // would re-enter this while a send is still in flight; the submitting
    // guard covers that, so the narrow dep list is deliberate.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [state.pendingPrompts, state.submitting]);

  // R363 — re-arm the Esc latch at every run boundary.
  //
  // `cancelSentRef` is a synchronous latch (see its declaration). It
  // has to be cleared when a run ENDS, not when a cancel succeeds —
  // the two differ on the failure path, where a failed cancel must
  // leave the latch closed only until the run actually ends. Keyed on
  // `submitting` alone so it fires on both edges (start and end).
  const prevSubmittingRef = React.useRef(state.submitting);
  useEffect(() => {
    if (prevSubmittingRef.current === state.submitting) return;
    prevSubmittingRef.current = state.submitting;
    if (!state.submitting) cancelSentRef.current = false;
  }, [state.submitting]);

  // R388n: the ESC ESC shortcut — Claude Code's way into the rewind
  // menu.
  //
  // ★ Two presses, not one. ★ A single Esc already means "close the
  // overlay / stop the run / drop the queue"; stealing it for the
  // menu would break every other use. The second press within
  // ESC_ESC_WINDOW_MS is the one that opens the menu.
  //
  // The timestamp lives in a REF, not in the reducer: it is not UI
  // state, it must not trigger a re-render, and a stale timestamp
  // from ten minutes ago must not count as "the second press".
  const escEscRef = React.useRef(0);
  const ESC_ESC_WINDOW_MS = 600;

  useInput((input, key) => {
    if (key.ctrl && input === "c") {
      dispatch({ type: "exit" });
      exit();
      return;
    }
    // R362 — an open panel owns the keyboard. Ink's `useInput` is
    // NOT focus-scoped: every mounted hook receives every keystroke,
    // so without this gate ↑/↓ would also drive the prompt history,
    // `d` would expand a tool turn, `b` would bookmark, Tab would
    // run slash completion and Esc would toggle the decision card —
    // all while the user is trying to navigate the panel.
    // Ctrl+C above stays live so the user is never trapped.
    if (state.activePanel) return;
    // Ctrl+1..9 quick-switch between primary agent and
    // the most recent subagents. Ctrl+1 always returns to the
    // primary (current session) view. Ctrl+2..9 pick the
    // subagent at that index in the most-recent-first order
    // (which matches the SubagentPanel's display order, so
    // the user can read the panel and press the matching
    // shortcut). The previous view is pushed onto
    // viewHistory so the user can pop back with Ctrl+Shift+B
    // (or the planned 'back' shortcut in a later round).
    if (key.ctrl && /^[1-9]$/.test(input)) {
      const idx = Number(input);
      if (idx === 1) {
        // Back to primary.
        void client
          .request("loadSession", { sessionId: state.sessionId })
          .then(() => dispatch({ type: "viewPrimary" }))
          .catch((e) =>
            dispatch({
              type: "pushToast",
              kind: "err",
              text: `view primary failed: ${(e as any)?.message ?? String(e)}`,
            }),
          );
        return;
      }
      // Pick the (idx-2)th subagent in MRU order. We mirror
      // the SubagentPanel sort (RUNNING first, then terminal
      // newest-first).
      const ids = Object.keys(state.subagentJobs)
        .filter((id) => state.subagentJobs[id]?.status === "RUNNING")
        .sort(
          (a, b) =>
            (state.subagentJobs[b].startedAtMs ?? 0) - (state.subagentJobs[a].startedAtMs ?? 0),
        );
      const terminal = Object.keys(state.subagentJobs)
        .filter((id) => state.subagentJobs[id]?.status !== "RUNNING")
        .sort(
          (a, b) =>
            (state.subagentJobs[b].endedAtMs ?? state.subagentJobs[b].startedAtMs ?? 0) -
            (state.subagentJobs[a].endedAtMs ?? state.subagentJobs[a].startedAtMs ?? 0),
        );
      const ordered = [...ids, ...terminal];
      const subId = ordered[idx - 2];
      if (!subId) {
        dispatch({
          type: "pushToast",
          kind: "warn",
          text: `Ctrl+${idx}: no subagent at that slot`,
        });
        return;
      }
      void client
        .request("loadSession", { sessionId: subId })
        .then(() => dispatch({ type: "viewSubagent", jobId: subId }))
        .catch((e) =>
          dispatch({
            type: "pushToast",
            kind: "err",
            text: `view subagent failed: ${(e as any)?.message ?? String(e)}`,
          }),
        );
      return;
    }
    if (key.ctrl && key.shift && (input === "b" || input === "B")) {
      // Ctrl+Shift+B pops the view history — AND GOES BACK.
      //
      // ★ R421: THE POP HAS TO REACH THE WIRE ★ The reducer moved
      // the stack and handed the popped entry to nobody, so the key
      // did nothing the user could see: the transcript still showed
      // the subagent the user had just left. A stack is only a stack
      // if something climbs it — so the popped entry is turned into
      // the session to load, and the load happens BEFORE the stack is
      // popped (a failed load must not lose the entry).
      const top = state.viewHistory[state.viewHistory.length - 1];
      if (!top) {
        dispatch({
          type: "pushToast",
          kind: "warn",
          text: "no view history to go back to",
        });
        return;
      }
      const sessionId = top.kind === "subagent" ? top.jobId : state.sessionId;
      void client
        .request("loadSession", { sessionId })
        .then(() => dispatch({ type: "viewHistoryPop" }))
        .catch((e) =>
          dispatch({
            type: "pushToast",
            kind: "err",
            text: `go back failed: ${(e as any)?.message ?? String(e)}`,
          }),
        );
      return;
    }

    // R363 — the Esc ladder, resolved in strict priority order and
    // placed BEFORE the permission/decision-card branches on purpose.
    //
    // Those branches sit at their current position because they
    // predate cancel, and two of them `return` on Esc. Left alone,
    // they would make a live run **structurally uncancellable**:
    // pressing Esc with a pending permission ask would just collapse
    // the decision card, and pressing Esc with no ask would
    // re-expand it. The user would hold down Esc on a run they
    // cannot stop — the exact defect R363 exists to close.
    //
    // Priority: overlays (close what you opened) > stop the live run
    // > drop the queue. A run is never something Esc opened, so it
    // never competes with rule 1.
    if (key.escape) {
      if (state.showSearch) {
        dispatch({ type: "showSearch", show: false });
        return;
      }
      if (state.helpVisible) {
        dispatch({ type: "showHelp", show: false });
        return;
      }
      if (state.submitting) {
        void stopActiveRun();
        return;
      }
      if (state.continuationCountdown) {
        // R379 — Esc cancels a PENDING auto-continuation. The line in
        // the transcript promises "esc to cancel", so the promise has
        // to be backed by the RPC that stops it. `pauseAutoContinue`
        // is the same implementation `/pause` and the status bar's
        // button use, so there is one path, not three.
        dispatch({ type: "setContinuationCountdown", countdown: null });
        void pauseAutoContinue(true);
        return;
      }
      // R388n: ESC ESC opens the checkpoint menu.
      //
      // ★ It sits AFTER the overlay cases, not before. ★ The first
      // Esc must still close the overlay the user opened — a shortcut
      // that swallows the first press would make every panel need
      // two Escs to close.
      //
      // The rule: the SECOND Esc within the window opens the menu. The
      // FIRST one falls through to the rest of the ladder (stop the
      // run / drop the queue), so the shortcut never takes a meaning
      // away from a single press.
      const now = Date.now();
      if (now - escEscRef.current <= ESC_ESC_WINDOW_MS) {
        escEscRef.current = 0;
        // ★ The panel's open state IS `state.activePanel`. ★ There is
        // no second flag saying "the checkpoint menu is open" — a
        // second holder would be a second truth, and the two could
        // disagree (the flag says open, the panel says closed).
        dispatch({ type: "openPanel", id: "checkpoints" });
        return;
      }
      escEscRef.current = now;
    }
    // R388l — the permission COMMENT BOX.
    //
    // Claude Code lets the user attach a free-text comment to a
    // permission answer, and the comment reaches the model. A boolean
    // gate becomes a communication channel.
    //
    // This branch sits BEFORE the decision-key branch on purpose: while
    // the comment box is open the plain letter keys are TEXT (typing "d"
    // must not deny), so the decision keys have to be out of the way.
    if (state.commentBox) {
      const box = state.commentBox;
      // Ctrl+<decision key> arms the decision the comment will be sent
      // with. The armed decision is shown in the box header, so the user
      // can see what they are about to send before they send it.
      //
      // ★ The chords are spelled out as EXPLICIT comparisons, not as
      // `armDecision(box, input)`. The key-binding registry scans this
      // handler for a letter compared against the input inside a Ctrl
      // window, to learn which chords the app really binds — a bare
      // `input` is invisible to it, so the help would promise
      // Ctrl+A / Ctrl+D / … that the registry cannot see bound. (The
      // registry is derived from the handler, so the handler has to be
      // readable to it.)
      //
      // ★ And the comparisons are written ONE PER LINE on purpose: the
      // registry's scanner reads the raw source, comments included, so a
      // comment that QUOTES the comparison it describes would read as a
      // second, unbound chord.
      if (
        key.ctrl &&
        (input === "a" ||
          input === "t" ||
          input === "p" ||
          input === "u" ||
          input === "y" ||
          input === "d" ||
          input === "n")
      ) {
        const armed = armDecision(box, input);
        if (armed !== box) {
          dispatch({ type: "setCommentBox", state: armed });
          return;
        }
      }
      // Esc cancels the box WITHOUT answering. The ask stays pending —
      // a cancelled comment must not be indistinguishable from an
      // answer, or the user believes they responded when they did not.
      if (key.escape) {
        dispatch({ type: "closeCommentBox" });
        return;
      }
      // Enter sends the armed decision + the comment. The comment text
      // itself is collected by the InputBox (it owns text editing); this
      // branch only owns the control keys.
      if (key.return) {
        const comment = box.text.trim();
        if (comment.length === 0) {
          // An empty comment is not an answer — the user probably meant
          // to type something. Close the box and leave the ask pending
          // rather than silently denying.
          dispatch({ type: "closeCommentBox" });
          return;
        }
        dispatch({ type: "closeCommentBox" });
        if (state.permissionAsk) {
          replyPermission(
            client,
            state.permissionAsk,
            {
              decision: box.armed,
              rememberScope: box.scope,
              comment,
              // R388n: the armed decision may carry a mode — the `M`
              // answer, armed with Ctrl+M.
              mode: box.mode,
            },
            dispatch,
          );
        }
        return;
      }
      // Everything else (printable characters, backspace) belongs to the
      // InputBox's own handler. Falling through here would let the
      // decision keys fire while the user is typing a comment.
      return;
    }
    // when a permission ask is on screen, route the decision
    // keys to replyPermission. The card is now INLINE in the
    // scrollback (not a full-screen modal), so the user can keep
    // typing in the input box while the ask is pending. The
    // decision keys A / T / P / U / D / N work regardless of
    // focus.
    if (state.permissionAsk) {
      const ask = state.permissionAsk;
      // R388l: `Tab` opens the comment box. It is the same affordance
      // Claude Code uses, and it is deliberately a SEPARATE key from the
      // decision keys so the plain decision path (press `A`, done) keeps
      // its muscle memory.
      //
      // `key.tab` alone — the same form the app handler already uses
      // elsewhere. Adding the raw tab CHARACTER as an alternative would
      // make the key-binding registry see a SECOND chord beside the real
      // one, and the help would then owe the user a binding nobody
      // documented.
      if (key.tab) {
        dispatch({ type: "openCommentBox", state: newCommentBox() });
        return;
      }
      // R344: numbered selector aliases (1=allow / 2=always_allow /
      // 3=deny / 4=always_deny) match Claude Code's modal style.
      // Letter aliases (A/Y/D/N + T/P/U for scope variants) are
      // still accepted for muscle memory.
      //
      // ★ R388n: the keys are resolved through the ONE registry
      // (`DECISION_KEYS`), not a hand-written if-chain. ★
      //
      // The chain used to be a SECOND list of the decision keys — the
      // registry (which the comment box arms) and the chain (which
      // answers) were two lists that had to agree. That is Lesson
      // 1207's shape, and it already cost a bug: `y` was in the
      // registry and in the chain, but the chain's copy was the one
      // that decided the SCOPE, so a scope fix in the registry would
      // have silently done nothing.
      //
      // The `M` key (R388n's "yes, and switch to auto mode") makes the
      // drift fatal: a chain that does not know about `m` would leave
      // the key DEAD — it would look advertised on the card and do
      // nothing when pressed. So there is now ONE list, and the chain
      // is a LOOKUP.
      //
      // The numbered aliases (1..5) are a DIFFERENT axis — they are
      // Claude Code's modal hotkeys, positional, not per-decision.
      // They come from the registry's OWN `number` field, so a digit
      // can never point at a different answer than the one the list
      // documents (R380: the number is the catalog's projection, not
      // a second numbering).
      const numericAlias = NUMBERED_DECISION_KEYS.find(
        (e) => e.number === Number.parseInt(input, 10),
      );
      // ★ R477: THE PUBLISHED ANSWERS WIN ★ when the daemon published a
      // consent matrix, the key that picks an answer is the DAEMON's
      // hotkey -- not the legacy map's.  Two key vocabularies at once
      // would be two copies of the same answers, and they had already
      // drifted: the legacy map has no scope-aware DENY and no wildcard
      // pair, so the answers the daemon published were unreachable in
      // the TUI.
      const published = findOptionByHotkey(ask.options, input);
      if (published) {
        replyPermission(
          client,
          ask,
          {
            decision: published.decision === "allow" ? "allow" : "deny",
            // the "once" answers remember nothing -- the scope is still
            // carried, but it is the daemon that decides what to install.
            rememberScope: published.kind === "once" ? undefined : published.scope,
            optionIndex: published.index,
          },
          dispatch,
        );
        return;
      }
      const pressed = resolveDecisionKey(input);
      if (pressed) {
        replyPermission(
          client,
          ask,
          {
            decision: pressed.decision,
            rememberScope: pressed.scope,
            mode: pressed.mode,
          },
          dispatch,
        );
        return;
      }
      if (numericAlias && /^[1-9]$/.test(input)) {
        replyPermission(
          client,
          ask,
          {
            decision: numericAlias.decision,
            rememberScope: numericAlias.scope,
            mode: numericAlias.mode,
          },
          dispatch,
        );
        return;
      }
      // Esc collapses the inline card but leaves the ask pending.
      if (key.escape && state.decisionCardExpanded) {
        dispatch({ type: "setDecisionCardExpanded", expanded: false });
        return;
      }
    } else {
      // No active ask — Esc re-expands the card slot (it'll show
      // again next time a permission request comes in).
      if (key.escape && !state.decisionCardExpanded) {
        dispatch({ type: "setDecisionCardExpanded", expanded: true });
        return;
      }
    }
    if (key.ctrl && input === "?") {
      dispatch({ type: "showHelp", show: !state.helpVisible });
      return;
    }
    if (key.escape) {
      // R362 — Esc drops the queued prompts. The strip above the input box
      // advertises this, so it has to actually work. Without it a queued
      // prompt can only be sent, never cancelled, which is the same
      // "no user control" defect the PM review flagged on the stale banner.
      //
      // R363: the search/help/`cancelActiveRun` cases moved UP into the
      // unified Esc ladder, so by the time we get here `submitting` is
      // false and no overlay is open. What is left is exactly the
      // "nothing to stop, something queued" case.
      if (state.pendingPrompts.length > 0) {
        dispatch({ type: "clearPendingPrompts" });
        dispatch({
          type: "pushToast",
          kind: "warn",
          text: `dropped ${state.pendingPrompts.length} queued prompt${state.pendingPrompts.length === 1 ? "" : "s"}`,
        });
      }
      return;
    }
    if (state.helpVisible) {
      // Help is modal — any other key dismisses it.
      dispatch({ type: "showHelp", show: false });
      return;
    }
    if (key.ctrl && (input === "o" || input === "O")) {
      // Ctrl-O toggles collapse-all.
      dispatch({ type: "setCollapseAll", collapsed: !state.collapseAll });
      return;
    }
    if (key.ctrl && (input === "b" || input === "B")) {
      // Ctrl-B toggles the side panel.
      dispatch({ type: "toggleSidebar" });
      return;
    }
    if (key.ctrl && (input === "d" || input === "D")) {
      // T-6-15: Ctrl-D toggles the right column (session
      // details + todo board + tokens). The user can
      // collapse the column for more chat space.
      dispatch({ type: "toggleRightPanel" });
      return;
    }
    if (key.ctrl && (input === "f" || input === "F")) {
      // Ctrl-F opens the search bar. Esc closes it.
      dispatch({ type: "showSearch", show: true });
      return;
    }
    if (key.ctrl && (input === "p" || input === "P")) {
      // Ctrl-P opens the command palette.
      dispatch({ type: "setPaletteOpen", open: !state.paletteOpen });
      return;
    }
    if (key.ctrl && key.shift && (input === "t" || input === "T")) {
      // Ctrl-Shift-T opens the theme picker.
      if (state.themePickerOpen) {
        dispatch({ type: "setThemePickerOpen", open: false });
      } else {
        themeBeforePickRef.current = state.themeName;
        themePickedRef.current = false;
        dispatch({ type: "setThemePickerOpen", open: true });
      }
      return;
    }
    if (key.ctrl && (input === "l" || input === "L")) {
      // Ctrl-L toggles the log viewer.
      dispatch({ type: "setLogViewerOpen", open: !state.logViewerOpen });
      return;
    }
    if (key.ctrl && (input === "t" || input === "T")) {
      // Ctrl-T re-shows the tutorial / welcome screen.
      dispatch({ type: "setTutorialOpen", open: !state.tutorialOpen });
      return;
    }
    if (key.ctrl && (input === "i" || input === "I")) {
      // Ctrl-I toggles the dim "thinking" sub-section. When
      // off, model <think>...</think> content is hidden from the
      // scrollback (the turn is still in state, so re-toggling
      // brings it back). Default is on because the model emits
      // long reasoning blocks that would otherwise drown the
      // actual answer.
      dispatch({ type: "setShowThinking", show: !state.showThinking });
      dispatch({
        type: "pushToast",
        kind: "info",
        text: `thinking ${state.showThinking ? "hidden" : "shown"}`,
      });
      return;
    }
    // SubagentPanel. Toggle with Ctrl+S; the
    // per-row actions (c, Enter) are handled below
    // when the panel is open. We process the toggle
    // BEFORE the panel-open branch so the user can
    // dismiss the panel with the same chord.
    if (key.ctrl && (input === "s" || input === "S")) {
      if (state.subagentPanelOpen) {
        dispatch({ type: "closeSubagentPanel" });
      } else {
        dispatch({ type: "openSubagentPanel" });
      }
      return;
    }
    // panel-open keys. While the panel is open,
    // Esc closes it; ↑/↓ move the cursor; Enter inserts
    // the focused job's result; c cancels the focused
    // running job. We treat these as modal-ish — they
    // take precedence over the scrollback input but
    // NOT over a permission ask (the user must answer
    // the ask first).
    if (state.subagentPanelOpen) {
      if (key.escape) {
        dispatch({ type: "closeSubagentPanel" });
        return;
      }
      if (key.upArrow) {
        dispatch({ type: "subagentPanelFocusPrev" });
        return;
      }
      if (key.downArrow) {
        dispatch({ type: "subagentPanelFocusNext" });
        return;
      }
      if (key.return) {
        const focusId = state.subagentPanelFocus;
        if (focusId) insertSubagentResult(focusId, state, dispatch);
        return;
      }
      if (input === "c" || input === "C") {
        const focusId = state.subagentPanelFocus;
        if (!focusId) return;
        const job = state.subagentJobs[focusId];
        if (!job || job.status !== "RUNNING") {
          dispatch({ type: "pushToast", kind: "warn", text: `subagent ${focusId} is not running` });
          return;
        }
        dispatch({ type: "pushToast", kind: "info", text: `cancelling subagent ${focusId}…` });
        void (async () => {
          try {
            const r = (await client.request("subagentCancel", { jobId: focusId })) as
              { ok?: boolean; cancelled?: boolean; alreadyFinished?: boolean } | null | undefined;
            if (r?.alreadyFinished) {
              dispatch({
                type: "pushToast",
                kind: "warn",
                text: `subagent ${focusId} already finished`,
              });
            } else if (r?.cancelled) {
              dispatch({ type: "pushToast", kind: "ok", text: `cancelled subagent ${focusId}` });
            } else {
              dispatch({
                type: "pushToast",
                kind: "warn",
                text: `subagent ${focusId}: nothing to cancel`,
              });
            }
          } catch (e: any) {
            dispatch({
              type: "pushToast",
              kind: "err",
              text: `cancel failed: ${e?.message ?? String(e)}`,
            });
          }
        })();
        return;
      }
      if (input === "v" || input === "V") {
        // 'v' switches the active transcript to the
        // focused subagent. Same as onView (the SubagentPanel
        // also surfaces the onView callback for mouse/click
        // parity, but the keyboard binding lives in the host's
        // useInput so the panel stays purely presentational).
        const focusId = state.subagentPanelFocus;
        if (!focusId) return;
        void client
          .request("loadSession", { sessionId: focusId })
          .then(() => dispatch({ type: "viewSubagent", jobId: focusId }))
          .catch((e) =>
            dispatch({
              type: "pushToast",
              kind: "err",
              text: `view subagent failed: ${(e as any)?.message ?? String(e)}`,
            }),
          );
        return;
      }
      // Other keys are swallowed while the panel is open
      // so the user can press j/k/etc. without affecting
      // the input box.
      return;
    }
    if (
      input === "b" &&
      !state.permissionAsk &&
      !state.helpVisible &&
      !state.showSearch &&
      !state.paletteOpen &&
      !state.logViewerOpen &&
      !state.tutorialOpen
    ) {
      // 'b' bookmarks the most recent turn (when no modal
      // is open). The user can /bookmark <id> for specific ids.
      const last = state.turns[state.turns.length - 1];
      if (last) {
        dispatch({ type: "toggleBookmark", id: last.id });
        const isBookmarked = state.bookmarks.includes(last.id);
        dispatch({
          type: "pushToast",
          kind: isBookmarked ? "info" : "ok",
          text: isBookmarked
            ? `removed bookmark from turn #${last.id}`
            : `bookmarked turn #${last.id}`,
        });
      }
      return;
    }
    if (key.ctrl && (input === "z" || input === "Z")) {
      // Ctrl-Z rewinds to the most recent user message.
      // The engine RPC `rewind` is called; on success, the
      // engine emits a fresh "run_start" event for the rewound
      // session, which we handle like any other run.
      //
      // R377: this path used to call `rewind` DIRECTLY, bypassing the
      // refusal table that `/rewind` consults — so the slash command
      // answered in plain words and the SAME key press answered with a
      // raw -32601. One capability, two answers. The refusal now
      // applies here too, and says the same thing.
      const rewindWhy = unsupportedReason("rewind");
      if (rewindWhy) {
        dispatch({
          type: "pushToast",
          kind: "warn",
          text: unsupportedMessage("rewind", rewindWhy),
        });
        return;
      }
      if (state.history.length === 0) {
        dispatch({ type: "pushToast", kind: "warn", text: "nothing to rewind" });
        return;
      }
      const target = state.history.length - 1;
      void (async () => {
        try {
          const r = (await client.request("rewind", { target })) as
            { ok?: boolean; reason?: string } | null | undefined;
          if (r?.ok) {
            // ★ R421: THE TOAST IS THE FEEDBACK ★ The state used to
            // keep a `rewindTarget` marker as well, and nothing read
            // it — the rewind RPC and this toast are the whole story.
            dispatch({ type: "pushToast", kind: "ok", text: `rewound to #${target + 1}` });
          } else {
            dispatch({
              type: "pushToast",
              kind: "err",
              text: `rewind failed: ${r?.reason ?? "unknown"}`,
            });
          }
        } catch (e) {
          dispatch({
            type: "pushToast",
            kind: "err",
            text: `rewind error: ${(e as Error).message}`,
          });
        }
      })();
      return;
    }
    if (key.tab) {
      // Tab completes the current slash command. The
      // completion logic returns a "completed" string (to set
      // the input to) and a list of "alternatives" (when there's
      // more than one match). When alternatives are non-empty,
      // we show them as a side note so the user can pick.
      if (state.input.startsWith("/")) {
        const c = completeSlash(state.input);
        dispatch({ type: "setInput", text: c.completed });
        if (c.alternatives.length > 0) {
          dispatch({
            type: "sideNote",
            kind: "completion",
            message: `→ ${c.alternatives.map((a) => "/" + a).join(", ")}`,
          });
        }
      }
      return;
    }
    if (key.ctrl && (input === "e" || input === "E")) {
      // Ctrl-E toggles a foldable block.
      //
      // ★ R389 — THE LAST FOLDABLE BLOCK, NOT THE LAST TURN ★ The
      // chat column is the desktop's flat document now: a `##`
      // heading, folded think blocks, folded tool rows, the answer.
      // The last turn is usually the ANSWER, so folding "the last
      // turn" would fold the answer — the one block the desktop
      // refuses to hide.
      //
      // So the key picks the last block that is actually FOLDABLE
      // (a think or a tool), and falls back to the last turn when
      // there is none. That is the block the user is looking at.
      const foldable = [...state.turns]
        .reverse()
        .find((t) => t.role === "tool" || t.role === "thinking");
      const last = foldable ?? state.turns[state.turns.length - 1];
      if (last) dispatch({ type: "toggleTurn", id: last.id });
      return;
    }
    // R388r — the FILE-CHANGES card's actions.
    //
    // ★ THE PROMPT MUST BE EMPTY ★ Ink's `useInput` delivers a
    // keystroke to EVERY mounted hook — measured: a letter typed into
    // the prompt also reaches this handler. So a bare-letter command
    // fires while the user is typing, and the app's own `d` key has
    // exactly that behaviour today (a pre-existing collision this
    // binding does NOT copy).
    //
    // The card's keys are COMMAND-MODE keys: they fire only when the
    // prompt is empty, which is the REPL convention and what the user
    // expects from a label that reads "[撤销 u]". While the prompt has
    // text the card DIMS its actions, so the user learns why the key
    // did nothing instead of concluding the feature is broken.
    //
    // ★ ONE BINDING, THREE ACTIONS ★ The action is looked up in the
    // ONE action table (`fileCardActions.ts`), so the card's label
    // and the app's binding cannot disagree about which key does what.
    //
    // ★ AND THE EFFECT IS RESOLVED BY THE SHARED MODULE ★ The app
    // does not decide what an action MEANS — `fileCardEffectFor` does,
    // and it is the same function the gate reads. So "what does `u`
    // do?" has ONE answer, and it is a value the gate can assert on.
    {
      const effect = fileCardEffectFor(
        input,
        state.input.trim().length === 0,
        focusedFileCardTurnId,
      );
      if (effect) {
        if (effect.kind === "none") {
          dispatch({
            type: "pushToast",
            kind: "warn",
            text: "no file changes to act on",
          });
          return;
        }
        applyFileCardEffect(effect);
        return;
      }
    }
    if (input === "d" || input === "D") {
      // 'd' on a tool turn toggles the full-content "details"
      // view. We toggle the most recent tool turn. The user can
      // press it again to collapse.
      for (let i = state.turns.length - 1; i >= 0; i--) {
        const t = state.turns[i];
        if (t.role === "tool") {
          dispatch({ type: "toggleToolExpand", id: t.id });
          break;
        }
      }
      return;
    }
    if (key.upArrow) {
      dispatch({ type: "historyUp" });
      return;
    }
    if (key.downArrow) {
      dispatch({ type: "historyDown" });
      return;
    }
  });

  /**
   * R388r — the file-changes card a key means.
   *
   * <p>★ THE MOST RECENT GROUP, LIKE EVERY OTHER CARD KEY ★ The app's
   * `d` key acts on the most recent tool turn; `Ctrl+E` on the most
   * recent turn. So the card's keys act on the most recent
   * file-changes GROUP — and a group is identified by its FIRST
   * turn's id, because that is what the card renders and what the
   * group's expansion state hangs off.
   *
   * <p>★ AND THE GROUPING IS THE SAME RULE THE CARD USES ★ The card
   * groups CONSECUTIVE file-changing turns, and a non-file turn
   * breaks the group. If the app picked a different group than the
   * card shows, a key would act on a card the user is not looking at.
   * So the app derives the group the same way: walk the turns
   * backwards, and the first file-changing turn that is not preceded
   * by a run of file-changing turns is the group's first turn.
   *
   * @returns the group's first turn id, or null when there is no card
   */
  const focusedFileCardTurnId = React.useMemo<number | undefined>(() => {
    const turns = state.turns;
    // Walk backwards to the most recent file-changing turn, then ask
    // the SHARED rule for that turn's group. ★ ONE RULE, USED BY BOTH
    // SIDES ★ — if the app and the card grouped differently, a key
    // would act on a card the user is not looking at.
    for (let i = turns.length - 1; i >= 0; i--) {
      if (fileChangeOfTurnParts(turns[i].role, turns[i].toolName, turns[i].toolArgs)) {
        return fileChangeGroupIdAt(turns, i);
      }
    }
    return undefined;
  }, [state.turns]);

  /**
   * R388r — the card's three actions, ONE implementation.
   *
   * <p>★ THE APP HANDLES THE KEY, AND THE CARD CALLS THE SAME
   * FUNCTION ★ R388q's card advertised three keys and did nothing
   * with them. The fix is not "the card listens for keys" — it is that
   * the app and the card call the SAME functions, so a key that the
   * card shows is a key that acts.
   *
   * <p>★ AND THE EFFECT IS THE TESTABLE PART ★ The semantics live in
   * `fileCardActions.ts` as a VALUE (`fileCardEffect`), and the app
   * only carries the value out. A gate cannot mount the app's
   * `useInput` handler, but it CAN assert on the value — so a gate
   * that greps the source for `openPanel", id: "checkpoints"` (which
   * the `Esc Esc` handler also contains, and which therefore passes
   * even when the card's undo does something else) is replaced by one
   * that reads the effect.
   *
   * <p>★ AND THE CARD'S CALLBACKS GO THROUGH THE SAME EFFECT ★ So
   * the card's key and the card's own button cannot mean different
   * things — they are the same effect, carried out the same way.
   */
  const onShowFileCardFiles = (turnId: number): void => {
    applyFileCardEffect(fileCardEffect("showFiles", turnId));
  };
  const onUndoFileCard = (turnId: number): void => {
    applyFileCardEffect(fileCardEffect("undo", turnId));
  };
  const onReviewFileCard = (turnId: number): void => {
    applyFileCardEffect(fileCardEffect("review", turnId));
  };

  /**
   * R388r — carry out a card effect.
   *
   * <p>★ ONE PLACE TURNS AN EFFECT INTO A DISPATCH ★ Every path into
   * the card's behaviour — the keyboard and the card's own callbacks —
   * goes through here, so the card's key and the card's button cannot
   * mean different things.
   *
   * @param effect the effect
   */
  const applyFileCardEffect = (effect: FileCardEffect): void => {
    if (effect.kind === "openRewind") {
      dispatch({ type: "openPanel", id: "checkpoints" });
    } else if (effect.kind === "toggleFiles") {
      dispatch({ type: "toggleTurn", id: effect.turnId });
    }
  };

  // R362 — panel geometry + the shared close handler.
  //
  // R388o: the terminal's size comes from ONE source
  // (`terminalGeometry`), so the header, the scrollback, the input and
  // the status bar all lay out for the SAME width. Before this the
  // TUI asked the terminal in four places with four different
  // fallbacks (120, 80, the raw `process.stdout.columns`, and
  // "whatever the caller passed"), and a component that guessed 120
  // on an 80-column terminal is exactly how the frame overflowed.
  const { cols, rows } = terminalSize();
  // R388o: the transcript gets the rows the CHROME leaves. The
  // chrome's height depends on which surfaces are mounted (the header
  // and the status bar are optional), so it is computed HERE, where
  // that knowledge lives — and the same number is used for the
  // transcript's budget and for the root's height.
  const chromeHeight =
    (state.layout !== "focus" && state.layout !== "minimal" ? 4 : 0) +
    (state.layout === "full" ? 2 : 0) +
    INPUT_PILL_ROWS;
  const transcriptBudget = transcriptRows(rows, chromeHeight);
  const panelWidth = panelWidthFor(cols);
  // R388j: the CONTENT width — the cells between the shell's border
  // columns, after the shell's own padding. This is the number
  // every panel lays its rows out to, so a row that is one cell
  // too wide cannot shove the frame's border off the edge.
  //
  // It is derived from `panelWidth`, not guessed per panel. A panel
  // that guessed would be right exactly until the terminal was
  // resized.
  const panelContentWidth = Math.max(20, panelWidth - 4);
  // R388p: how many checkpoint rows the rewind menu may show.
  //
  // ★ THE MENU'S OTHER ROWS COME FIRST ★ The menu is not only the
  // checkpoint list: it also shows the caption, the action list (six
  // rows), the file list and the hint. So the checkpoints get what is
  // LEFT over, and the list's own window follows the selection inside
  // that budget.
  //
  // ★ WHY IT IS DERIVED FROM THE TERMINAL ★ A fixed number is right
  // on a 30-row terminal and wrong on a 12-row one — and a menu that
  // does not fit the terminal is the R388o defect all over again: the
  // frame grows, Ink wipes the screen, and the panel stacks.
  const checkpointRows = Math.max(3, Math.min(12, rows - 18));
  const meta = state.activePanel ? PANEL_META[state.activePanel] : null;
  const closePanel = () => dispatch({ type: "closePanel" });
  const setNotice = (n: string) =>
    dispatch({ type: "setPanelStatus", status: { loading: false, error: null, notice: n } });
  const setPanelError = (m: string) =>
    dispatch({ type: "setPanelStatus", status: { loading: false, error: m, notice: null } });
  const errMsg = (e: unknown) => (e instanceof Error ? e.message : String(e));

  /**
   * R388n: carry out a checkpoint menu action.
   *
   * <p>★ The action's FLAGS decide which RPCs fire — not the action's
   * name. ★ "Restore code and conversation" is the code restore AND the
   * conversation restore; a separate branch for it would let the two
   * drift.
   *
   * <p>★ The scope is sent as ONE request. ★ The daemon's
   * `checkpoints/restore` takes a `scope` of `code`, `conversation` or
   * `both` and does both in one round trip. Two requests would mean
   * the code restore could succeed while the conversation restore
   * failed — and the user would be told "done" with half the work
   * undone.
   *
   * <p>The toast reports what ACTUALLY happened, including the files
   * the daemon skipped (binary) and the ones it failed on. A toast
   * that says "restored" while a file is still modified is the
   * silent-degradation shape.
   */
  async function applyCheckpointAction(
    action: CheckpointAction,
    checkpoint: CheckpointRow,
    touchesCode: boolean,
    touchesConversation: boolean,
  ): Promise<void> {
    // The two SUMMARIZE actions are a different operation entirely —
    // they replace the conversation with a summary instead of
    // rolling it back. They are the only actions that do not restore.
    const isSummarize = action === "summarize_from_here" || action === "summarize_up_to_here";
    if (isSummarize) {
      try {
        const raw = (await client.request("checkpoints/summarize", {
          checkpointId: checkpoint.id,
          mode: action === "summarize_from_here" ? "from" : "up_to",
        } as RpcValue)) as {
          ok?: boolean;
          reason?: string;
          summarized?: number;
          kept?: number;
        };
        if (raw?.ok === false) {
          dispatch({
            type: "pushToast",
            kind: "err",
            text: `summarize failed — ${raw.reason ?? "the daemon refused it"}`,
          });
          return;
        }
        dispatch({
          type: "pushToast",
          kind: "ok",
          text: `summarised ${raw?.summarized ?? 0} message(s), kept ${raw?.kept ?? 0}`,
        });
      } catch (e) {
        dispatch({
          type: "pushToast",
          kind: "err",
          text: `summarize failed — ${errMsg(e)}`,
        });
      }
      return;
    }

    const scope =
      touchesCode && touchesConversation ? "both" : touchesCode ? "code" : "conversation";
    try {
      const raw = (await client.request("checkpoints/restore", {
        id: checkpoint.id,
        scope,
      } as RpcValue)) as {
        ok?: boolean;
        reason?: string;
        restored?: string[];
        deleted?: string[];
        skipped?: string[];
        failed?: string[];
        conversation?: { removed?: number };
      };
      if (raw?.ok === false) {
        dispatch({
          type: "pushToast",
          kind: "err",
          text: `restore failed — ${raw.reason ?? "the daemon refused it"}`,
        });
        return;
      }
      // Report what happened. The skipped and failed lists are the
      // interesting part: they say which files were NOT put back.
      const parts: string[] = [];
      if (touchesCode) {
        const restored = raw?.restored?.length ?? 0;
        const deleted = raw?.deleted?.length ?? 0;
        const skipped = raw?.skipped?.length ?? 0;
        const failed = raw?.failed?.length ?? 0;
        parts.push(
          `${restored} restored${deleted ? `, ${deleted} deleted` : ""}` +
            `${skipped ? `, ${skipped} skipped` : ""}` +
            `${failed ? `, ${failed} FAILED` : ""}`,
        );
        if (skipped) parts.push(`skipped: ${raw?.skipped?.join(", ")}`);
        if (failed) parts.push(`failed: ${raw?.failed?.join(", ")}`);
      }
      if (touchesConversation) {
        parts.push(`${raw?.conversation?.removed ?? 0} message(s) rolled back`);
      }
      dispatch({
        type: "pushToast",
        kind: raw?.failed?.length ? "err" : "ok",
        text: parts.join(" · "),
      });
    } catch (e) {
      dispatch({
        type: "pushToast",
        kind: "err",
        text: `restore failed — ${errMsg(e)}`,
      });
    }
  }

  // The memory panel's compact action. Fires `memory/compact` with
  // `force: true`, mirrors the outcome into `memoryCompact` so the
  // panel's own footer can show the before/after token counts, and
  // re-fetches by switching the tab (which the fetch effect keys on).
  async function compactProjectMemory(): Promise<void> {
    dispatch({ type: "setMemoryCompact", progress: { state: "running" } });
    try {
      const r = (await client.request("memory/compact", { force: true } as RpcValue)) as
        Record<string, unknown> | null | undefined;
      if (r?.skipped) {
        dispatch({
          type: "setMemoryCompact",
          progress: {
            state: "skipped",
            reason: String(r.reason ?? "the daemon reported nothing to compress"),
          },
        });
      } else {
        dispatch({
          type: "setMemoryCompact",
          progress: {
            state: "ok",
            beforeTokens: Number(r?.beforeTokens ?? 0),
            afterTokens: Number(r?.afterTokens ?? 0),
            changesCompressed: Number(r?.changesCompressed ?? 0),
            ms: Number(r?.ms ?? 0),
          },
        });
      }
      dispatch({ type: "setMemoryTab", tab: "project" });
    } catch (e) {
      dispatch({ type: "setMemoryCompact", progress: { state: "error", message: errMsg(e) } });
    }
  }

  /**
   * R419b — opening a memory row performs a PER-ITEM read.
   *
   * The scope-wide `memory/list` deliberately does NOT count as an
   * access on the daemon side: it hands out every item of the scope,
   * so counting them all would give them identical counts and turn
   * the forgetting policy's normalised frequency into a constant 1.0
   * — which adds 0.3 to every score and puts the soft-delete
   * threshold (0.05) out of reach again. A single-item read is the
   * event that counts, and it is the write side of the store's
   * `accessCount` (which otherwise had no writer at all).
   */
  async function readMemoryEntry(scope: MemoryScopeId, entry: { id: string }): Promise<void> {
    try {
      const r = (await client.request("memory/get", {
        scope: MEMORY_WIRE_SCOPE[scope],
        key: entry.id,
        sessionId: state.sessionId,
      } as RpcValue)) as Record<string, unknown> | null | undefined;
      const envErr = envelopeError(r);
      if (envErr) {
        setPanelError(envErr);
        return;
      }
      const rows = Array.isArray(r?.entries) ? r.entries : [];
      setNotice(
        rows.length > 0
          ? `read memory entry ${entry.id} — ${rows.length} row(s) returned`
          : `memory entry ${entry.id} not found`,
      );
    } catch (e) {
      setPanelError(`memory read failed: ${errMsg(e)}`);
    }
  }

  /**
   * The open panel's body. Each branch owns its own props and its
   * own action wiring; the surrounding chrome (frame, title, hint,
   * pending / error row, Esc) comes from `PanelShell`.
   *
   * Three of these panels are honest about a missing daemon RPC
   * rather than pretending to work:
   *   - agents  — no `agent/setActive` exists
   *   - effort  — no effort RPC at all
   *   - mcp     — no MCP RPC at all
   * Each surfaces the gap inside the panel rather than silently
   * accepting the pick and doing nothing.
   */
  const panelBody = (): React.ReactNode => {
    switch (state.activePanel) {
      case "memory": {
        const progress: CompactProgress =
          state.memoryCompact.state === "running"
            ? { state: "running", startedAt: state.panelOpenedAt || Date.now() }
            : state.memoryCompact;
        return (
          <MemoryPanel
            global={state.memoryScopes.global}
            project={state.memoryScopes.project}
            session={state.memoryScopes.session}
            sessionId={state.sessionId}
            activeTab={state.memoryTab}
            onTabChange={(tab) => dispatch({ type: "setMemoryTab", tab })}
            now={state.panelOpenedAt || Date.now()}
            width={panelContentWidth}
            onEditFact={(scope, entry) => void readMemoryEntry(scope, entry)}
            onCompact={() => void compactProjectMemory()}
            compactProgress={progress}
            onClose={closePanel}
          />
        );
      }

      case "threads": {
        const threads: ThreadInfo[] = state.threads.map((r) => ({
          threadId: r.threadId,
          agentName: r.agentName,
          messages: r.messages,
          createdAt: r.createdAt,
          updatedAt: r.updatedAt,
          prompt: r.prompt,
          cwd: r.cwd,
          gitBranch: r.gitBranch,
          sizeBytes: r.sizeBytes,
        }));
        return (
          <ThreadSelector
            width={panelContentWidth}
            threads={threads}
            currentCwd={currentCwd}
            // R388j: `a` widens the scope in place. The panel stays
            // open and the fetch effect re-runs with the wider
            // scope, so the user lands on the full list rather than
            // having to close the panel and remember another
            // command's name.
            onShowAll={() => dispatch({ type: "widenPanelScope" })}
            showAllOffered={state.panelCwdOnly}
            // R388n: the branch filter's reference point. Without it
            // "Ctrl+B: this branch" has no branch to filter BY, so
            // the panel would show everything while claiming a
            // filter — a lie about the list.
            currentBranch={state.currentGitBranch}
            // R388n: Ctrl+R renames the session. The daemon answers
            // with the title it STORED, and the toast reports that —
            // never the request (R377's rule).
            onRename={(threadId, title) => {
              void client
                .request("session/rename", { id: threadId, title } as RpcValue)
                .then((res: unknown) => {
                  const r = (res ?? {}) as { ok?: boolean; title?: string; error?: string };
                  if (r.ok === false) {
                    dispatch({
                      type: "pushToast",
                      kind: "err",
                      text: `rename failed — ${r.error ?? "the daemon refused it"}`,
                    });
                    return;
                  }
                  dispatch({
                    type: "pushToast",
                    kind: "ok",
                    text: `renamed to "${r.title ?? title}"`,
                  });
                  // Re-fetch so the row shows the name the STORE holds.
                  dispatch({ type: "refreshThreads" });
                })
                .catch((e: unknown) =>
                  dispatch({
                    type: "pushToast",
                    kind: "err",
                    text: `rename failed — ${errMsg(e)}`,
                  }),
                );
            }}
            // R388n: Ctrl+A / Ctrl+W widen the scope. They are the
            // SAME scope the picker already has (`panelCwdOnly`), so
            // the two chords dispatch the SAME action — one fact, one
            // action (Lesson 1207).
            onShowAllProjects={() => dispatch({ type: "widenPanelScope" })}
            onShowAllWorktrees={() => dispatch({ type: "widenPanelScope" })}
            onSelect={(threadId, choice) => {
              closePanel();
              const target = state.threads.find((r) => r.threadId === threadId);
              // A thread recorded under a different cwd is only
              // usable if the daemon is pointed at it too.
              //
              // R364: this used to send `setCwd`, which is the
              // DESKTOP's Tauri IPC command name (aethercode-desktop
              // src/store/index.ts → rpc.setCwd(path, sid)). It was
              // copied here as if it were a JSON-RPC method, and it
              // is not one — the daemon has no such handler, so every
              // cross-cwd thread switch died on `-32601 method not
              // found` before it could do anything. The JSON-RPC
              // name is `switchProject`
              // (AetherCodeMethods.registerAll + HttpJsonRpcServer).
              // R370: `choice` is decided by ThreadSelector from a
              // strict `t.cwd === currentCwd`, but we gate the actual
              // `switchProject` on `sameCwd`. The two disagreed
              // before: a row whose cwd differed only in case
              // (`d:\work` vs `D:\Work`) was labelled "cwd≠" and
              // would have fired a project switch for a directory
              // the daemon is already in.
              if (choice === "switch" && target?.cwd && !sameCwd(target.cwd, currentCwd)) {
                void client
                  .request("switchProject", { cwd: target.cwd } as RpcValue)
                  .then(() =>
                    dispatch({ type: "pushToast", kind: "ok", text: `cwd → ${target.cwd}` }),
                  )
                  .catch((e: unknown) =>
                    dispatch({
                      type: "pushToast",
                      kind: "warn",
                      text: `switchProject failed: ${errMsg(e)}`,
                    }),
                  );
              }
              void client
                .request("loadSession", { sessionId: threadId } as RpcValue)
                .then((res: unknown) => {
                  // R370 — the daemon swapped its active session, so
                  // the TUI's own sessionId is now a lie (it still
                  // names the session we just left, and it is what
                  // the Header pill and `/export` show). Take the id
                  // back off the response rather than assuming the
                  // request succeeded into the one we asked for.
                  const sid = (res as { sessionId?: unknown } | null)?.sessionId;
                  const adopted = typeof sid === "string" && sid.length > 0 ? sid : threadId;

                  // R372 — replay the session's transcript.
                  //
                  // The daemon has it (`getTranscript`), and the
                  // converter lives in `src/transcriptHydrate.ts`.
                  // The scrollback is replaced ATOMICALLY with the
                  // replay, in one `adoptSession`, because two
                  // dispatches would leave a window where the
                  // scrollback is empty and the header names the new
                  // session — a user who types in that window is
                  // talking to a conversation they cannot see.
                  //
                  // If the transcript cannot be read, we still adopt
                  // the session (the daemon HAS switched — that part
                  // is real) and the scrollback is empty, which is
                  // the honest state. The toast says which of the two
                  // happened.
                  void client
                    .request("getTranscript", {} as RpcValue)
                    .then((raw: unknown) => {
                      const replay = replayTranscript(raw, nextTurnId());
                      dispatch({ type: "adoptSession", sessionId: adopted, turns: replay.turns });
                      const dropped = replay.totalMessages - replay.replayedMessages;
                      dispatch({
                        type: "pushToast",
                        kind: "ok",
                        text:
                          dropped > 0
                            ? `now working in ${adopted} — replayed ${replay.replayedMessages} of ` +
                              `${replay.totalMessages} messages (${dropped} older ones not shown)`
                            : `now working in ${adopted} — replayed ${replay.turns.length} turns`,
                      });
                    })
                    .catch((e: unknown) => {
                      // The switch happened; the replay did not. Say
                      // exactly that, and do not pretend the history
                      // is empty when it is merely unread.
                      dispatch({ type: "adoptSession", sessionId: adopted });
                      dispatch({
                        type: "pushToast",
                        kind: "warn",
                        text: `now working in ${adopted} — its history could not be read (${errMsg(e)})`,
                      });
                    });
                })
                .catch((e: unknown) =>
                  dispatch({
                    type: "pushToast",
                    kind: "err",
                    text: `loadSession failed: ${errMsg(e)}`,
                  }),
                );
            }}
            onClose={closePanel}
            // R370: this was `title=""`, which rendered a bare `◆ `
            // with nothing after it — a modal with no name, on BOTH
            // `/threads` and (new) `/sessions`. Two commands share
            // this panel now, so the heading has to say which one is
            // open or the user cannot tell whether the row list is
            // filtered.
            title={
              state.panelCwdOnly
                ? `Sessions in ${cwdBasename(currentCwd) || currentCwd || "(no cwd)"}`
                : "All sessions"
            }
            emptyLabel={
              state.panelCwdOnly
                ? `no sessions recorded under ${cwdBasename(currentCwd) || currentCwd || "the current directory"} — press 'a' to see every session`
                : "no sessions yet — start one with a prompt"
            }
            // The title carries the leaf name; two checkouts can
            // share one. Print the absolute path under it so the
            // filter target is never a guess.
            subtitle={state.panelCwdOnly ? currentCwd : undefined}
            maxVisible={10}
          />
        );
      }

      case "todos":
        return (
          <TodoBoard
            todos={state.todos}
            selectedId={todoSelectedId}
            onSelect={(id) => setTodoSelectedId(id)}
            currentTodoId={state.currentTodoId}
            maxRows={14}
            emptyLabel="(no todos yet — ask the model to plan something and they appear here)"
            showHeader
            progressBarWidth={Math.max(8, Math.min(28, panelWidth - 24))}
          />
        );

      case "agents":
        return (
          <AgentSelector
            width={panelContentWidth}
            agents={state.agents}
            current={state.defaultAgent}
            onSelect={(name) => {
              // R379 — the daemon owns a DEFAULT agent now, and
              // setting it is a real behaviour: the agent's body is
              // installed into the system prompt for every subsequent
              // turn. Before R379 this handler refused the pick in
              // plain words, because the daemon really had no
              // agent-level write at all.
              void (async () => {
                try {
                  const res = (await client.request("agent/setDefault", {
                    name,
                  } as RpcValue)) as { ok?: boolean; defaultAgent?: string; error?: string };
                  if (res?.ok) {
                    const applied = res.defaultAgent ?? name;
                    dispatch({ type: "setDefaultAgent", name: applied || null });
                    dispatch({
                      type: "setAgents",
                      agents: state.agents.map((a) => ({ ...a, isDefault: a.name === applied })),
                    });
                    dispatch({
                      type: "pushToast",
                      kind: "ok",
                      text: `default agent → ${applied}`,
                    });
                  } else {
                    dispatch({
                      type: "pushToast",
                      kind: "err",
                      text: `default agent not changed — ${res?.error ?? "unknown error"}`,
                    });
                  }
                } catch (e) {
                  dispatch({
                    type: "pushToast",
                    kind: "err",
                    text: `default agent not changed — ${(e as Error).message}`,
                  });
                }
              })();
            }}
            onSetDefault={(name) => {
              // Ctrl+S in the picker — the same write, stated
              // explicitly. One implementation, two keys.
              void (async () => {
                try {
                  const res = (await client.request("agent/setDefault", {
                    name,
                  } as RpcValue)) as { ok?: boolean; defaultAgent?: string; error?: string };
                  dispatch({
                    type: "pushToast",
                    kind: res?.ok ? "ok" : "err",
                    text: res?.ok
                      ? `default agent → ${res.defaultAgent ?? name}`
                      : `default agent not changed — ${res?.error ?? "unknown error"}`,
                  });
                } catch (e) {
                  dispatch({
                    type: "pushToast",
                    kind: "err",
                    text: `default agent not changed — ${(e as Error).message}`,
                  });
                }
              })();
            }}
            onClose={closePanel}
            title=""
            maxVisible={10}
          />
        );

      case "effort":
        return (
          <Box flexDirection="column">
            <EffortPicker
              width={panelContentWidth}
              efforts={EFFORT_CATALOG}
              current={state.effortCurrent}
              /* ★ R421: NO "(default)" BADGE ★ The daemon has no
                 notion of a persisted default effort — `switchVariant`
                 sets the CURRENT variant, and that is already marked
                 as current. The picker used to be handed a hard-coded
                 "medium", which was a second copy of the daemon's
                 default: right today, and drifting the day the daemon
                 changed it. The effect text under each level still
                 says which one is balanced. */
              defaultEffort={null}
              modelSpec={state.model}
              onSelect={(id) => {
                void applyEffort(id);
              }}
              onClose={closePanel}
              title=""
              maxVisible={8}
            />
          </Box>
        );

      case "mode":
        return (
          <Box flexDirection="column">
            {/* R385: bare `/mode`. The rows come from the shared
                catalog (`src/permissionModes.ts`), which is checked
                against the daemon's `PermissionMode` enum — the
                picker cannot offer a mode the daemon does not have. */}
            <ModePicker
              width={panelContentWidth}
              current={state.permissionMode}
              onSelect={(mode) => {
                void applyPermissionMode(mode);
              }}
              onClose={closePanel}
              title=""
              maxVisible={8}
            />
          </Box>
        );

      case "model":
        return (
          <Box flexDirection="column">
            {/* R458: bare `/model`. The rows are the DAEMON's own
                (`model/list`), so the picker cannot offer a model
                the daemon does not have — and it cannot show a
                price the daemon does not publish. */}
            <ModelSelector
              width={panelContentWidth}
              models={state.modelRows}
              current={state.currentModel}
              onSelect={(m) => {
                void applyModel(m.name).then((ok) => {
                  if (ok) closePanel();
                });
              }}
              onCancel={closePanel}
            />
          </Box>
        );

      case "profile":
        return (
          <Box flexDirection="column">
            {/* R482: bare `/profile`. The rows are the DAEMON's own
                (`getState` -> `profiles`), so the picker cannot offer a
                profile the daemon does not publish — and the first row
                is "auto", the daemon's own word for "no override". */}
            <ProfilePicker
              width={panelContentWidth}
              profiles={state.profileRows}
              current={state.verdict.profileOverride}
              onSelect={(name) => {
                void applyProfile(name).then((ok) => {
                  if (ok) closePanel();
                });
              }}
              onClose={closePanel}
              title=""
              maxVisible={10}
            />
          </Box>
        );

      case "help":
        return (
          <Box flexDirection="column">
            {/* R388k: `/help` as a LIST. The rows are PROJECTED from
                the one command catalog (`src/commands.ts`), so the help
                surface cannot describe a command that does not exist
                and cannot omit one that does.

                Before R388k `/help` returned the whole reference as ONE
                `sideNote`, which the scrollback truncated to 3 visible
                lines — commands 4–89 were unreachable and there was no
                scroll, no pagination and no filter.

                The benchmark: Claude Code's `/` menu merges built-ins,
                skills, plugin and MCP commands into one list; Cursor
                has a `/` menu plus `/help <command>`; Aider's `/help`
                renders the command table GENERATED FROM SOURCE. */}
            <CommandHelpPanel
              width={panelContentWidth}
              onRun={(command) => {
                closePanel();
                // Run the chosen command through the SAME router the
                // user would have reached by typing it — so the panel
                // and the prompt cannot disagree about what a command
                // does.
                void handleSubmit(`/${command}`);
              }}
              onClose={closePanel}
              title=""
              maxVisible={18}
            />
          </Box>
        );

      case "cwd":
        return (
          <CwdSwitcher
            width={panelContentWidth}
            currentCwd={currentCwd}
            validate={CWD_VALIDATE}
            onSelect={(path) => {
              closePanel();
              // R364 — `switchProject`, not `setCwd`. See the
              // ThreadSelector call site above for the full story:
              // `setCwd` is a Tauri IPC command that does not exist
              // on the JSON-RPC surface.
              void client
                .request("switchProject", { cwd: path } as RpcValue)
                .then((r: unknown) => {
                  // The RPC echoes the daemon's NORMALISED absolute
                  // path. Adopt it rather than the user's raw string
                  // so the panel shows what the engine actually
                  // bound — `Paths.get(cwd).toAbsolutePath().normalize()`
                  // resolves `.` and relative segments.
                  const normalised = (r as { newCwd?: string } | null)?.newCwd;
                  dispatch({ type: "setCurrentCwd", cwd: normalised || path });
                  dispatch({ type: "pushToast", kind: "ok", text: `cwd → ${normalised || path}` });
                })
                .catch((e: unknown) =>
                  dispatch({
                    type: "pushToast",
                    kind: "err",
                    text: `switchProject failed: ${errMsg(e)}`,
                  }),
                );
            }}
            onClose={closePanel}
            title=""
          />
        );

      case "context": {
        // R371. The panel exists because three half-rounds left the
        // pieces unconnected: the component, the State fields and the
        // RPCs each landed separately and nothing read any of them.
        //
        // It renders the SNAPSHOT plus the live bar, and it says what
        // it does not know. `getContextInfo` estimates tokens as
        // `transcriptChars / 4` — a crude proxy the daemon itself
        // calls "rough" — so calling the number exact here would be
        // the first lie the panel tells.
        const info = state.contextInfo;
        const known = info != null;
        const pct = known ? Math.min(100, info.usagePercent) : null;
        const lastCompact = state.lastCompactTs
          ? new Date(state.lastCompactTs).toLocaleTimeString()
          : null;
        return (
          <Box flexDirection="column">
            <ContextMeter
              info={{
                inputTokens: state.inputTokens,
                maxTokens: state.contextMaxTokens ?? 200_000,
                lastCompactTs: state.lastCompactTs,
                autoCompactDisabled: state.autoCompactDisabled,
              }}
              width={Math.max(20, Math.min(48, panelWidth - 20))}
            />
            <Text> </Text>
            {known ? (
              <>
                <Text>
                  <Text dimColor>model </Text>
                  <Text>
                    {info.provider}/{info.model}
                  </Text>
                </Text>
                <Text>
                  <Text dimColor>window </Text>
                  <Text>{info.contextWindow.toLocaleString()} tokens</Text>
                  <Text dimColor> (max output {info.maxOutputTokens.toLocaleString()})</Text>
                </Text>
                <Text>
                  <Text dimColor>in use </Text>
                  <Text>~{info.estimatedTokens.toLocaleString()} tokens</Text>
                  <Text dimColor> — {pct}% of the window</Text>
                </Text>
                <Text>
                  <Text dimColor>transcript </Text>
                  <Text>{info.transcriptChars.toLocaleString()} characters</Text>
                </Text>
              </>
            ) : (
              <Text dimColor> the daemon has not reported a context window yet</Text>
            )}
            <Text> </Text>
            <Text dimColor>
              {state.autoCompactDisabled
                ? "⚠ auto-compact is OFF for this session — the window will fill until the provider rejects the turn"
                : "auto-compact is on"}
              {lastCompact ? `  ·  last compacted ${lastCompact}` : ""}
            </Text>
            {known ? (
              <Text dimColor>
                token count is the daemon's estimate (transcript characters ÷ 4), not a tokenizer
                count
              </Text>
            ) : null}
          </Box>
        );
      }

      case "worktrees":
        return (
          <WorktreePanel
            width={panelContentWidth}
            worktrees={state.worktrees}
            status={state.worktreeStatus}
            selected={state.selectedWorktree}
            onSelect={(name) => {
              dispatch({ type: "selectWorktree", name });
            }}
            onCreate={async (name) => {
              // R388c: the daemon's verdict is carried
              // through verbatim — the panel shows WHY a
              // stub is a stub.
              try {
                const raw = (await client.request("addWorktree", {
                  name,
                } as RpcValue)) as {
                  ok?: boolean;
                  isolated?: boolean;
                  reason?: string | null;
                  error?: string;
                };
                dispatch({
                  type: "setWorktrees",
                  worktrees: state.worktrees,
                  status: state.worktreeStatus,
                });
                if (!raw?.ok) {
                  return { ok: false, error: raw?.error ?? "worktree create failed" };
                }
                return { ok: true, isolated: raw.isolated, reason: raw.reason ?? null };
              } catch (e) {
                return { ok: false, error: errMsg(e) };
              }
            }}
            onRemove={async (name) => {
              try {
                const raw = (await client.request("removeWorktree", {
                  name,
                  deleteBranch: true,
                } as RpcValue)) as { ok?: boolean; error?: string };
                dispatch({
                  type: "setWorktrees",
                  worktrees: state.worktrees,
                  status: state.worktreeStatus,
                });
                return { ok: !!raw?.ok, error: raw?.error };
              } catch (e) {
                return { ok: false, error: errMsg(e) };
              }
            }}
            onMerge={async (name, targetBranch) => {
              try {
                const raw = (await client.request("mergeWorktree", {
                  name,
                  targetBranch: targetBranch ?? null,
                  removeWorktree: true,
                  deleteBranch: false,
                } as RpcValue)) as {
                  ok?: boolean;
                  merged?: boolean;
                  message?: string;
                  error?: string;
                };
                dispatch({
                  type: "setWorktrees",
                  worktrees: state.worktrees,
                  status: state.worktreeStatus,
                });
                if (!raw?.ok) {
                  // The daemon's reason is the useful part —
                  // it says WHY (e.g. "has uncommitted changes").
                  return {
                    ok: false,
                    message: raw?.message ?? raw?.error ?? "merge failed",
                  };
                }
                return { ok: true, message: raw?.message };
              } catch (e) {
                return { ok: false, message: errMsg(e) };
              }
            }}
            onClose={closePanel}
          />
        );

      // R388n: the checkpoint menu — Claude Code's `/rewind` menu.
      //
      // ★ The DISPATCH reads the FLAGS, not a switch on the action
      // name. ★ "Restore code and conversation" is not a third
      // implementation: it is the code restore AND the conversation
      // restore, and expressing it as a separate branch would let the
      // two drift — a fix to one would not reach the other, and the
      // user would get code restored in one menu entry and not the
      // other.
      case "checkpoints":
        return (
          <CheckpointMenu
            width={panelContentWidth}
            maxRows={checkpointRows}
            evicted={state.checkpointsEvicted}
            checkpoints={state.checkpoints}
            /* ★ R421: "EMPTY" AND "THE FETCH FAILED" ARE TWO FACTS ★
               The menu used to say "no checkpoints yet" for both, so
               a broken wire looked like a session with no history. */
            error={state.checkpointsError}
            onClose={closePanel}
            onChoose={(action: CheckpointAction, checkpoint: CheckpointRow) => {
              const info = CHECKPOINT_ACTION_INFO[action];
              if (!info.touchesCode && !info.touchesConversation) {
                // "Never mind" — the menu closes and nothing changes.
                closePanel();
                return;
              }
              closePanel();
              void applyCheckpointAction(
                action,
                checkpoint,
                info.touchesCode,
                info.touchesConversation,
              );
            }}
          />
        );

      case "grants": {
        const grants = state.grants;
        const onRevoke = (id: string) => {
          dispatch({
            type: "setPanelStatus",
            status: { loading: true, error: null, notice: null },
          });
          void client
            .request("permission/revoke", { id } as RpcValue)
            .then(() => {
              dispatch({ type: "setGrants", grants: state.grants.filter((g) => g.id !== id) });
              setNotice(`revoked grant ${id}`);
              dispatch({ type: "pushToast", kind: "ok", text: `revoked grant ${id}` });
            })
            .catch((e: unknown) => setPanelError(`permission/revoke failed: ${errMsg(e)}`));
        };
        // R459: applying a preset goes to the DAEMON, and what the panel
        // shows afterwards is the daemon's answer -- the client never
        // assumes the preset took effect.  The answer is followed by a
        // re-read, because the "(current)" badge must show what the
        // daemon NOW has on record, not what we asked for.
        const onApplyPreset = (presetId: string) => {
          dispatch({
            type: "setPanelStatus",
            status: { loading: true, error: null, notice: null },
          });
          void client
            .request("grants/setPreset", { preset: presetId } as RpcValue)
            .then((raw) => {
              const answer = (raw ?? {}) as { ok?: boolean; preset?: string; applied?: number };
              const which = typeof answer.preset === "string" ? answer.preset : presetId;
              const applied = typeof answer.applied === "number" ? answer.applied : 0;
              return client.request("grants/list", {} as RpcValue).then((list) => {
                dispatch({
                  type: "setPresetRows",
                  rows: readPresetRows(list),
                  active: readActivePreset(list),
                });
                setNotice(`applied preset ${which} (${applied} rules)`);
                dispatch({
                  type: "pushToast",
                  kind: "ok",
                  text: `applied preset ${which}`,
                });
              });
            })
            .catch((e: unknown) => setPanelError(`grants/setPreset failed: ${errMsg(e)}`));
        };
        // GrantsManager hard-codes a ~112-column 3-column layout;
        // below that it wraps into unreadable columns. Swap in the
        // single-column fallback rather than ship a broken frame.
        return cols >= GRANTS_WIDE_MIN_COLS ? (
          <GrantsManager
            grants={grants}
            presets={state.presetRows}
            activePreset={state.activePreset}
            onRevoke={onRevoke}
            onApplyPreset={onApplyPreset}
          />
        ) : (
          <GrantsCompact
            grants={grants}
            presets={state.presetRows}
            activePreset={state.activePreset}
            width={panelWidth - 4}
            onRevoke={onRevoke}
            onApplyPreset={onApplyPreset}
          />
        );
      }

      case "notifications": {
        // The daemon has no notification RPC; the pending notices the
        // user actually has are the live toasts. Rendering them here
        // gives the hub real content instead of a permanent "nothing
        // pending" line.
        const entries: PendingNotification[] = state.toasts.map((tst) => ({
          key: String(tst.id),
          title: `${tst.kind === "err" ? "✗" : tst.kind === "warn" ? "!" : "·"} ${tst.text}`,
          body: new Date(tst.createdAt).toLocaleTimeString(),
          actions: [{ actionId: { value: "dismiss" }, label: "Dismiss", primary: true }],
        }));
        return (
          <Box flexDirection="column">
            {/* Empty state done properly: NotificationCenter's own
                blank line says "no pending notifications" without
                telling the user what one IS or how to make one. */}
            {entries.length === 0 ? (
              <Box flexDirection="column" marginBottom={1}>
                <Text dimColor>
                  {
                    "  nothing pending — notices appear here (and as toasts) when the daemon asks for a"
                  }
                </Text>
                <Text dimColor>
                  {"  permission decision, a background subagent finishes, or a tool call errors."}
                </Text>
              </Box>
            ) : null}
            <NotificationCenter
              entries={entries}
              onSelect={() =>
                setNotice(
                  "notification actions are local-only — the daemon exposes no notification RPC",
                )
              }
              /* ★ R421: NO WARNING KINDS, NO SWITCHES ★ The port's
                 registry lists four kinds (cold cache, ripgrep, TAVILY,
                 YOLO) and the TUI raises NONE of them: there is no
                 producer for any of the four, and the daemon exposes
                 no notification RPC to deliver one. A switch that
                 suppresses nothing is a switch the user can flip and
                 see no effect — so the hub offers none. */
              toggles={[]}
              onClose={closePanel}
              title=""
            />
          </Box>
        );
      }

      case "mcp": {
        const servers: ServerInfo[] = state.mcpServers.map((s) => ({
          name: s.name,
          status: s.status,
          tools: s.tools,
        }));
        return (
          <McpViewer
            servers={servers}
            onSelect={(name) =>
              setNotice(`signing in to ${name} needs an MCP RPC, which this daemon does not expose`)
            }
            onReconnect={() =>
              setNotice("reconnect needs an MCP RPC, which this daemon does not expose")
            }
            onClose={closePanel}
            title=""
            maxVisible={10}
          />
        );
      }

      case "workflows": {
        // R373. The Ink half of `/workflow`.
        //
        // The picker sends the workflow's ADDRESSABLE id, never its
        // display name: `runWorkflow` resolves a FILE, and the
        // YAML's declared `name:` is not necessarily that file's
        // name. The daemon publishes `id` for exactly this.
        //
        // `WorkflowRow` and the component's `WorkflowInfo` are the
        // same shape (one type, declared in `workflowRows.ts`), so
        // the rows go straight through — a copy here would be a
        // second place for a field to be dropped.
        return (
          <WorkflowPicker
            workflows={state.workflows}
            dir={state.workflowDir}
            skipped={state.workflowSkipped}
            onRun={(id) => {
              closePanel();
              // `runWorkflow` answers `{ok:true, runId, name,
              // stepCount, accepted}` — "accepted", NOT "finished".
              // The workflow runs on a daemon thread and reports
              // through the stream, so saying "started" would be
              // claiming an outcome this call did not report.
              void client
                .request("runWorkflow", { name: id } as RpcValue)
                .then((res: unknown) => {
                  const envErr = envelopeError(res);
                  if (envErr) {
                    dispatch({
                      type: "pushToast",
                      kind: "warn",
                      text: `workflow ${id} was not accepted: ${envErr}`,
                    });
                    return;
                  }
                  const r = (res ?? {}) as { runId?: unknown; stepCount?: unknown };
                  const runId = typeof r.runId === "string" ? r.runId : "unknown";
                  dispatch({
                    type: "pushToast",
                    kind: "ok",
                    text: `workflow ${id} accepted (run ${runId})`,
                  });
                })
                .catch((e: unknown) =>
                  dispatch({
                    type: "pushToast",
                    kind: "warn",
                    text: `runWorkflow failed: ${errMsg(e)}`,
                  }),
                );
            }}
            onClose={closePanel}
            title=""
            maxVisible={10}
          />
        );
      }

      case "update": {
        // R374. The update panel.
        //
        // It is NOT the old `UpdateAvailable` modal: that one needed
        // an "an update is available" fact, and this daemon has no
        // update RPC to produce one. Mounting it would have put a
        // button on screen that cannot do anything. R453 deleted it
        // (gap B52) -- the modal is gone, not merely unmounted.
        //
        // What the panel does instead: report the versions it knows,
        // say plainly what did NOT happen, and point at the package
        // manager — which is what Electron's own docs recommend for
        // platforms with no built-in updater.
        const verb = state.panelUpdateVerb;
        const facts: UpdateFacts = state.updateFacts ?? {
          tuiVersion: TUI_VERSION,
          daemonVersion: null,
          endpointMissing: false,
          reason: null,
          reported: [],
        };
        const model = buildUpdatePanel(verb, facts);
        return (
          <UpdatePanel
            model={model}
            onChangelog={() =>
              // Print the URL. The terminal is what opens it — a
              // panel that spawned a browser would be a side effect
              // the user did not ask for.
              dispatch({
                type: "sideNote",
                kind: "info",
                message: `changelog: ${model.changelogUrl}`,
              })
            }
            onClose={closePanel}
            title=""
          />
        );
      }

      default:
        return null;
    }
  };

  return (
    <Box flexDirection="column" flexGrow={1}>
      <ThemeProvider themeName={state.themeName}>
        {state.themePickerOpen ? (
          <Box flexDirection="column" flexGrow={1} justifyContent="center" alignItems="center">
            <ThemePicker
              themes={pickerThemes}
              current={pickerCurrent}
              onClose={() => {
                // Dismissing the picker without choosing puts the
                // screen back where it was: the preview wrote
                // `themeName` as the user moved, so leaving it
                // would make "Esc" mean "keep whatever I happened
                // to hover".
                if (!themePickedRef.current) {
                  dispatch({ type: "setTheme", theme: themeBeforePickRef.current });
                }
                dispatch({ type: "setThemePickerOpen", open: false });
              }}
              onSelect={(name) => {
                const theme = resolveThemeName(name);
                if (!theme) return;
                themePickedRef.current = true;
                dispatch({ type: "setTheme", theme });
                dispatch({ type: "pushToast", kind: "info", text: `theme → ${theme}` });
              }}
              onPreview={(name) => {
                const theme = resolveThemeName(name);
                if (!theme) return;
                dispatch({ type: "setTheme", theme });
              }}
            />
          </Box>
        ) : state.paletteOpen ? (
          <Box flexDirection="column" flexGrow={1} justifyContent="center" alignItems="center">
            <CommandPalette
              onClose={() => dispatch({ type: "setPaletteOpen", open: false })}
              onSelect={(cmd) => dispatch({ type: "setInput", text: cmd + " " })}
            />
          </Box>
        ) : state.tutorialOpen ? (
          <Box flexDirection="column" flexGrow={1} justifyContent="center" alignItems="center">
            <Welcome
              model={state.model}
              cwd={currentCwd}
              sessionId={state.sessionId}
              mode={state.permissionMode}
              bankStatus={bankStatus ?? undefined}
            />
          </Box>
        ) : state.logViewerOpen ? (
          <Box flexDirection="column" flexGrow={1} justifyContent="center" alignItems="center">
            <LogViewer
              entries={state.logBuffer}
              onClose={() => dispatch({ type: "setLogViewerOpen", open: false })}
            />
          </Box>
        ) : state.helpVisible ? (
          <Box flexDirection="column" flexGrow={1} justifyContent="center" alignItems="center">
            <HelpOverlay />
          </Box>
        ) : (
          <Box flexDirection="row" flexGrow={1}>
            {/* R362: the sidebar and the right column are suppressed
              while a panel is open. Two reasons, both hard:
              (1) the right column embeds its own TodoBoard, whose
                  `useInput` would receive ↑/↓/j/k a second time and
                  move a focus the user cannot see; (2) 26 + 30
                  columns of chrome leaves the panel too narrow to
                  honour the 80-column floor.
              The `activePanel ? null :` guards sit INSIDE the
              pinned `sidebarVisible ?` / `rightPanelVisible ?`
              ternaries so both remain the single source of truth
              for whether the column is toggled on. */}
            {state.sidebarVisible ? (
              state.activePanel ? null : (
                <Sidebar
                  width={26}
                  cwd={currentCwd}
                  sessionId={state.sessionId}
                  recentQueries={state.history}
                  tasks={state.recentTasks}
                />
              )
            ) : null}
            {state.subagentPanelOpen ? (
              // live list of recent subagent jobs.
              // Sits to the right of the sidebar (or the
              // main column when the sidebar is hidden).
              // Width is capped so the main column keeps
              // enough horizontal space; on a 120-col
              // terminal the panel is ~42 cols.
              // NOTE: do NOT pass `now={Date.now()}` here
              // — that produces a fresh value every render,
              // which forces a re-render of the whole
              // SubagentPanel subtree (and Ink re-paints the
              // row), which the user perceives as a visible
              // "jumping" of the layout. The panel reads
              // `Date.now()` internally for its duration
              // counters; that only re-runs when something
              // else (the panel's own setInterval) ticks.
              <SubagentPanel
                state={state}
                width={Math.max(
                  36,
                  Math.min(
                    54,
                    Math.floor(
                      (typeof process.stdout.columns === "number" ? process.stdout.columns : 120) *
                        0.35,
                    ),
                  ),
                )}
                onCancel={(jobId) => cancelSubagent(jobId, state, client, dispatch)}
                onInsert={(jobId) => insertSubagentResult(jobId, state, dispatch)}
                onView={(jobId) => {
                  // R214: 'v' → loadSession + viewSubagent
                  void client
                    .request("loadSession", { sessionId: jobId })
                    .then(() => dispatch({ type: "viewSubagent", jobId }))
                    .catch((e) =>
                      dispatch({
                        type: "pushToast",
                        kind: "err",
                        text: `view subagent failed: ${(e as any)?.message ?? String(e)}`,
                      }),
                    );
                }}
              />
            ) : null}
            {/* R388o: THE ROOT IS THE TERMINAL. */}
            {/*
              The root Box used to carry `flexGrow={1}` and nothing
              else. Ink's root has NO height constraint (it only sets
              the WIDTH), so `flexGrow` distributed nothing: the frame
              was exactly as tall as its content. A long transcript
              therefore made the frame TALLER THAN THE TERMINAL, and
              Ink responds to that by switching to its
              `clearTerminal` path (`ESC[2J ESC[3J ESC[H`) instead of
              redrawing in place. On a console that does not honour
              `ESC[2J` — the classic Windows console host — every
              render then APPENDS a frame instead of replacing one,
              which is the band of repeated headers the user saw.

              Fixing the root's HEIGHT is what makes the frame fit.
              With the root pinned to the terminal's rows, Ink always
              takes the in-place redraw path.
            */}
            <Box flexDirection="column" flexGrow={1} height={rows}>
              {/* toast notifications sit above the header so
                they don't compete with the scrollback for space. */}
              <ToastStack toasts={state.toasts} />
              {/* layout presets control which sub-components are
                rendered. "full" = everything; "minimal" = no header
                / statusbar; "focus" = scrollback + input only. */}
              {state.layout !== "focus" && state.layout !== "minimal" ? (
                <Header state={state} cwd={currentCwd} width={cols} />
              ) : null}
              {/* R700 — SDD mode banner. Renders only when
                state.sddRun is non-null (i.e. an active SDD run
                exists). Sits above the scrollback so the user
                always sees the current phase + chip strip. */}
              {state.sddRun ? <SddMode run={state.sddRun} cwd={currentCwd} /> : null}
              {sddReview ? (
                <Box flexDirection="column" paddingX={1}>
                  <SddReview
                    artefactPath={sddReview.path}
                    currentLines={sddReview.lines}
                    previousLines={sddReview.previousLines}
                    maxLines={60}
                  />
                </Box>
              ) : null}
              {/* R362 — the open panel. Deliberately placed HERE,
                above the scrollback and NOT as a full-screen
                replacement: the Header, the scrollback, the input
                box and the status bar all stay mounted and visible
                underneath, which is the same contract the inline
                permission card follows (see the `useInput` block
                above). The user can always see their draft and that
                the session is alive while a panel is open; only the
                keyboard is handed over. */}
              {state.activePanel && meta ? (
                <Box flexDirection="column" paddingX={1}>
                  <PanelShell
                    title={meta.title}
                    // Only TodoBoard lacks a keymap line of its own;
                    // for the other eight the component prints it.
                    hint={state.activePanel === "todos" ? meta.hint : undefined}
                    width={panelWidth}
                    status={state.panelStatus}
                    loadingLabel={meta.loading}
                    onClose={closePanel}
                  >
                    {panelBody()}
                  </PanelShell>
                </Box>
              ) : null}
              <Box flexDirection="row" flexGrow={1} flexBasis={0} minHeight={0}>
                <Box flexDirection="column" flexGrow={1} flexBasis={0} minHeight={0}>
                  {/* R388h: the transcript is a flat, narrow, CENTRED
                   *column — the desktop's centre panel shape. The
                   *frame around it is gone; the markdown IS the UI.
                   *See `components/Scrollback.tsx`. */}
                  {/* R388o: THE COLUMN IS THE FLEX ONE. */}
                  {/*
                    The Scrollback is `flexGrow={1}`: it takes the rows
                    the chrome leaves. The chrome below it (the input
                    pill, the status bar) is `flexShrink={0}`: it keeps
                    its rows no matter what.

                    Before this the Scrollback carried a FIXED height
                    AND `flexGrow={1}`. A fixed height inside a growing
                    column is a contradiction: the column grew to the
                    terminal's rows, the Scrollback claimed all of
                    them, and the input pill and the status bar were
                    pushed off the bottom of the frame. The user saw a
                    header, a rule, an empty middle — and no input box.
                  */}
                  <Scrollback
                    turns={state.turns}
                    /* R388o: the transcript's ROW budget — the rows the
                       chrome leaves in the terminal. It used to be
                       1000, a TURN count used as a row count: one
                       turn can be forty rows of markdown, so a long
                       conversation made the frame taller than the
                       terminal, and Ink then wiped and redrew the
                       whole screen on every frame. */
                    height={transcriptBudget}
                    welcomeCtx={{
                      model: state.model,
                      cwd: currentCwd,
                      sessionId: state.sessionId,
                      mode: state.permissionMode,
                    }}
                    collapseAll={state.collapseAll}
                    onToggleTurn={(id) => dispatch({ type: "toggleTurn", id })}
                    lastStopReason={state.lastStopReason}
                    lastStopKind={state.lastStopKind}
                    lastError={state.lastError}
                    showThinking={state.showThinking}
                    permissionAsk={state.permissionAsk}
                    decisionCardExpanded={state.decisionCardExpanded}
                    terminalWidth={cols}
                    /* R389: the chat column's blocks. The sub-tasks
                       carry the `##` heading and the `结果` footer of
                       each agent block — the daemon's own statement of
                       "this is the task I am working on", which the
                       TUI ignored until R389. */
                    subTasks={state.subTasks}
                    isLive={state.status === "streaming" || state.status === "running-tool"}
                    /* R388r: the file-changes card's actions. The
                       APP owns the keys (a letter typed into the
                       prompt is TEXT, so the card's keys are live
                       only when the prompt is empty) and this
                       component reports which card is the target. */
                    focusedFileCardTurnId={focusedFileCardTurnId}
                    fileCardActionsLive={state.input.trim().length === 0}
                    onShowFileCardFiles={onShowFileCardFiles}
                    onUndoFileCard={onUndoFileCard}
                    onReviewFileCard={onReviewFileCard}
                  />
                  {/* inline subagent spawn cards. The host
                    also calls onOpen to switch the active
                    transcript to the subagent via loadSession
                    + the viewSubagent reducer action. */}
                  <SubagentSpawnCards
                    cards={Object.entries(state.subagentSpawnCards).map(([eventId, card]) => ({
                      eventId,
                      card,
                    }))}
                    onOpen={(subagentId) => {
                      void client
                        .request("loadSession", { sessionId: subagentId })
                        .then(() => dispatch({ type: "viewSubagent", jobId: subagentId }))
                        .catch((e) =>
                          dispatch({
                            type: "pushToast",
                            kind: "err",
                            text: `loadSession(${subagentId}) failed: ${e?.message ?? e}`,
                          }),
                        );
                    }}
                    onDismiss={(subagentId) => {
                      const eid = Object.entries(state.subagentSpawnCards).find(
                        ([, c]) => c.subagentId === subagentId,
                      )?.[0];
                      if (eid) dispatch({ type: "removeSubagentSpawnCard", eventId: eid });
                    }}
                    width={Math.max(
                      36,
                      Math.min(
                        72,
                        Math.floor(
                          (typeof process.stdout.columns === "number"
                            ? process.stdout.columns
                            : 120) * 0.6,
                        ),
                      ),
                    )}
                  />
                  {state.showSearch ? (
                    <SearchBar
                      turns={state.turns}
                      initial={state.searchQuery}
                      onClose={() => dispatch({ type: "showSearch", show: false })}
                      /* ★ R421: THE QUERY, NOT THE INDICES ★ The
                         parent used to receive the matching turn
                         indices and file them in a state field that
                         nothing read — while the query it sent back
                         was the state's own old value, so the field
                         never changed either. The bar's match count is
                         the bar's business; the parent keeps the
                         text. */
                      onCommit={(query) => dispatch({ type: "setSearchQuery", query })}
                    />
                  ) : null}
                  {/*
                  R362 — the queued-prompt strip.
                  Claude Code's contract is explicit: it "lists the queued
                  entries in the conversation until it sends them". A queue
                  the user cannot see is a queue they will not trust — they
                  will assume their prompt was lost and retype it. So the
                  strip sits directly above the input box, shows position and
                  a truncated preview, and offers a way to drop one.
                */}
                  {/*
                  R363 — the interrupt affordance.
                  Claude Code's contract: "Esc explicitly stops the
                  current response or tool call mid-turn so you can
                  redirect." A stop control that exists only in a
                  help screen is not a stop control — the user has to
                  SEE that the turn is interruptible at the moment
                  they might want to interrupt it.

                  Two states, because the R721 cancel is asynchronous:
                  `cancelRequested` means the RPC is in flight and the
                  daemon is interrupting the worker thread. Showing
                  "esc to interrupt" then would be a lie (Esc is
                  latched) and showing nothing would look broken.
                */}
                  {state.submitting && !state.pendingPrompts.length ? (
                    <Box paddingX={1}>
                      <Text color={state.cancelRequested ? t.warn : t.dim}>
                        {state.cancelRequested
                          ? "stopping... (interrupt sent)"
                          : "esc to interrupt"}
                      </Text>
                    </Box>
                  ) : null}
                  {state.submitting && state.pendingPrompts.length > 0 ? (
                    <Box paddingX={1}>
                      <Text color={state.cancelRequested ? t.warn : t.dim}>
                        {state.cancelRequested
                          ? "stopping... (interrupt sent)"
                          : "esc to interrupt (press again to drop the queue)"}
                      </Text>
                    </Box>
                  ) : null}
                  {state.pendingPrompts.length > 0 ? (
                    <Box flexDirection="column" paddingX={1}>
                      {state.pendingPrompts.map((p, i) => (
                        <Box key={`${i}-${p.slice(0, 12)}`} flexDirection="row">
                          <Text color={t.dim}>
                            {i === 0 ? "queued next" : `queued ${i + 1}`}
                            {"  "}
                          </Text>
                          <Text color={t.accent} bold>
                            {truncateForQueue(p)}
                          </Text>
                          <Box flexGrow={1} />
                          {i === 0 ? <Text color={t.dim}>{"  (esc drops the queue)"}</Text> : null}
                        </Box>
                      ))}
                    </Box>
                  ) : null}
                  <InputBox
                    state={state}
                    /* R388o: the pill is laid out for the SAME width the
                       rest of the frame uses. */
                    width={cols}
                    onChange={(t) => dispatch({ type: "setInput", text: t })}
                    onSubmit={handleSubmit}
                    // R388l: while the permission comment box is open
                    // this input box is the COMMENT FIELD, so its text
                    // editing is routed into the comment instead of the
                    // prompt.
                    onCommentChange={(text) =>
                      dispatch({
                        type: "setCommentBox",
                        state: {
                          ...(state.commentBox ?? { armed: DEFAULT_ARMED_DECISION }),
                          text,
                        },
                      })
                    }
                  />
                  {state.layout === "full" ? (
                    <StatusBar
                      state={state}
                      /* R388o: the bar lays out for the SAME width the rest
                         of the frame uses. */
                      width={cols}
                      onContinue={() => {
                        // R375: the real thing. Before this, all three
                        // buttons called `task/resume` / `task/pause` /
                        // `task/kill` — none of which this daemon
                        // registers — and the rejection was swallowed, so
                        // the buttons did nothing.
                        void pauseAutoContinue(false);
                      }}
                      onPause={() => {
                        void pauseAutoContinue(true);
                      }}
                      onStop={() => {
                        void stopActiveRun();
                      }}
                    />
                  ) : null}
                </Box>
                {/* T-6-15: right column with session details +
                  todo board + tokens. Toggleable with Ctrl+D.
                  R362: hidden while a panel is open — it mounts a
                  second TodoBoard whose keys would fight the panel's. */}
                {state.rightPanelVisible ? (
                  /* R362: the `activePanel` guard is nested inside the
                   pinned ternary — see the note on the sidebar. */
                  state.activePanel ? null : (
                    <Box
                      flexDirection="column"
                      width={Math.max(
                        28,
                        Math.min(
                          46,
                          Math.floor(
                            (typeof process.stdout.columns === "number"
                              ? process.stdout.columns
                              : 120) * 0.25,
                          ),
                        ),
                      )}
                      borderStyle="single"
                      borderColor="gray"
                    >
                      <SessionDetailsPanel
                        details={{
                          id: state.sessionId,
                          title: state.sessionId,
                          cwd: currentCwd,
                          model: state.model,
                          // Use 0 as the sentinel for "unknown /
                          // not started yet" so the panel's
                          // formatTimeAgo() returns "—"
                          // instead of chasing Date.now() on
                          // every parent re-render. The
                          // startedAt / lastActiveAt fields
                          // are stamped by the daemon's
                          // session/show RPC; until that
                          // lands, the panel shows "—".
                          startedAt: 0,
                          lastActiveAt: 0,
                          state: state.status,
                          tokensIn: state.inputTokens ?? 0,
                          tokensOut: state.outputTokens ?? 0,
                          messageCount: state.turns.length,
                        }}
                        todoSummary={summaryOf(state.todos)}
                      />
                      <Text dimColor>{"─".repeat(20)}</Text>
                      <TodoBoard
                        todos={state.todos}
                        currentTodoId={state.currentTodoId}
                        maxRows={8}
                      />
                    </Box>
                  )
                ) : null}
              </Box>
            </Box>
          </Box>
        )}
      </ThemeProvider>
    </Box>
  );
};

/**
 * R344: /demo canned conversation.
 *
 * Dispatches a scripted sequence of reducer actions that exercise
 * every visual surface: a user prompt, an assistant stream with
 * markdown, two tool calls (one auto-allowed, one user-decided),
 * a permission modal that the user must dismiss, a status change,
 * and an error path. Each step is gated by a 600 ms timer so the
 * user can watch each surface paint in turn — the goal is to let
 * the user evaluate the visuals without burning tokens or waiting
 * on a real model round-trip.
 *
 * The `client` is accepted for API symmetry with the rest of the
 * TUI helpers but not actually used — the demo dispatches
 * directly into the reducer. Real conversation is at /prompt.
 *
 * R350 (PM P1-4): the demo's permission step is now a REAL
 * wait — we poll `stateRef.current.permissionAsk` and only
 * continue once the user has pressed 1/2/3/4 (or A/Y/D/N) on
 * the inline permission card. Earlier rounds faked the answer
 * via a `setTimeout` 700ms after the ask, which made the demo
 * useless as a UX reference (the user could never see the
 * prompt stay open). The 60s demo ceiling matches the inline
 * card's own "wait 5 min → deny" default compressed for the
 * demo so a user walking away doesn't hang the TUI indefinitely.
 */
async function runDemo(
  dispatch: (a: Action) => void,
  client: JsonRpcClient,
  stateRef: React.MutableRefObject<State>,
): Promise<void> {
  void client;

  const sleep = (ms: number) => new Promise<void>((r) => setTimeout(r, ms));
  /**
   * Resolve when `stateRef.current.permissionAsk` becomes null
   * (i.e. the user answered, or the 5-min daemon timeout
   * cleared it). The 60s demo ceiling matches the inline
   * card's 5-min ceiling compressed for the demo so a user
   * walking away doesn't hang the TUI indefinitely.
   */
  const waitForPermissionAnswer = (timeoutMs: number): Promise<"answered" | "timeout"> => {
    return new Promise((resolve) => {
      const start = Date.now();
      const id = setInterval(() => {
        if (stateRef.current.permissionAsk == null) {
          clearInterval(id);
          resolve("answered");
          return;
        }
        if (Date.now() - start > timeoutMs) {
          clearInterval(id);
          resolve("timeout");
        }
      }, 60);
    });
  };

  // Step 1: announce + assistant stream_start.
  dispatch({ type: "log", message: "(demo) starting canned conversation" });
  dispatch({ type: "streamStart" });
  await sleep(400);

  // Step 2: a tool call begins (file_read — low risk, daemon
  // would auto-allow in real use; we just render the running card).
  dispatch({
    type: "streamToolStart",
    name: "file_read",
    args: JSON.stringify({ file_path: "package.json" }),
  });
  await sleep(500);

  // Step 3: tool completes with a result preview.
  dispatch({
    type: "streamToolEnd",
    name: "file_read",
    isError: false,
    result: '{ "name": "aethercode-tui", "version": "0.2.1", ... }',
  });
  await sleep(500);

  // Step 4: streaming text — short reply with markdown.
  dispatch({
    type: "streamText",
    text:
      "Sure — let me read the manifest and check the build pipeline.\n\n" +
      "The TUI is built on **Ink 5** (React for CLI) and bundles into a single " +
      "~2.3 MB ESM file. The desktop side ships a Tauri shell.",
  });
  await sleep(800);

  // Step 5: another tool call — file_write (medium risk).
  dispatch({
    type: "streamToolStart",
    name: "file_write",
    args: JSON.stringify({ file_path: "package.json", content: "{ /* ... */ }" }),
  });

  // Step 6: surface a real permission_request. The inline card
  // renders; the user picks 1/2/3/4 (or A/Y/D/N). We poll
  // stateRef.current.permissionAsk until it goes null, then
  // mirror the real reply logic — allow → ok, deny → tool
  // error.
  dispatch({
    type: "permissionAsk",
    ask: {
      requestId: "demo-perm-1",
      runId: "demo-run",
      tool: "file_write",
      input: { file_path: "package.json", content: "{ /* ... */ }" },
      reason: "file_write requires approval",
      riskLevel: "medium",
      // R388m: the demo's ask carries a DEADLINE, exactly as a real
      // `permission_request` does — the daemon publishes `expiresAtMs`
      // so the client's countdown runs on the same clock the daemon
      // enforces. Without it the demo shows a card with NO countdown,
      // which is honest (never guess a deadline) but does not
      // demonstrate the feature the demo exists to show.
      expiresAtMs: Date.now() + PERMISSION_COUNTDOWN_MS,
      timeoutMs: PERMISSION_COUNTDOWN_MS,
    },
  });
  dispatch({
    type: "log",
    message:
      "(demo) permission card is live — press 1/2/3/4 or A/Y/D/N to dismiss it " +
      `(it auto-denies after ${Math.round(PERMISSION_COUNTDOWN_MS / 1000)}s with no answer)`,
  });
  // R388m: the demo waits for the SAME window the countdown shows, plus a
  // little slack for the auto-deny to land. The old 60s ceiling was
  // shorter than the 120s countdown, so the demo would cut the
  // countdown short — the demo would show a feature it then truncated.
  const permOutcome = await waitForPermissionAnswer(PERMISSION_COUNTDOWN_MS + 5_000);
  if (permOutcome === "timeout") {
    dispatch({
      type: "log",
      message: "(demo) permission timed out — treating as deny",
    });
    dispatch({
      type: "streamToolEnd",
      name: "file_write",
      isError: true,
      result: "denied by user (demo timeout)",
    });
  } else {
    // Step 7: tool completes with the user's choice. Without
    // the permission `ask` payload we don't know the exact
    // decision (the inline card sends `permissionResponse`
    // straight to the daemon via `replyPermission`); we
    // default to "ok" because demo asks are mostly Allow.
    // A future round could mirror the real `allow` /
    // `always_allow` / `deny` decision into the
    // `streamToolEnd` result text.
    dispatch({
      type: "streamToolEnd",
      name: "file_write",
      isError: false,
      result: "wrote 47 bytes to package.json (demo: user answered)",
    });
  }

  // Step 8: final assistant prose + run_end with usage stats.
  dispatch({
    type: "streamText",
    text: "\n\nUpdated the manifest and bumped the patch version. Ready for review.",
  });
  dispatch({
    type: "streamEnd",
    stopReason: "end_turn",
    usage: { input: 1200, output: 240, costUsd: 0.012 },
  });
  await sleep(500);

  // Step 9: post-conversation toast.
  dispatch({
    type: "pushToast",
    kind: "info",
    text: "(demo) conversation complete — restart to clear",
  });
}

export async function runTui(opts: TuiOptions): Promise<number> {
  const jar = opts.jar || findJar();
  const client = new JsonRpcClient({
    jarPath: jar,
    cwd: opts.cwd,
    javaBinary: opts.javaBin,
    jvmArgs: opts.jvmArgs,
    onNotification: () => {},
    onExit: (code) => {
      process.stderr.write(`\n[ac-tui] daemon exited (code=${code})\n`);
    },
    // enable auto-reconnect. The user explicitly asked
    // for the daemon to stop "经常断连" — the client now
    // respawns the JVM up to 10 times with exponential
    // backoff (capped at 30s) before giving up. The status
    // bar surfaces the state via process events the App
    // component listens for.
    autoReconnect: true,
    maxReconnectAttempts: 10,
    onConnectionState: (state, info) => {
      // emit on process so the App component's
      // useEffect can dispatch into the reducer. process
      // is the simplest cross-cutting channel that doesn't
      // require restructuring the constructor.
      (process as any).emit(
        "aethercode:connectionState",
        state,
        info?.attempt ?? 0,
        info?.lastError ?? null,
      );
    },
  });
  const stateRef: React.MutableRefObject<State> = {
    current: INITIAL,
  } as React.MutableRefObject<State>;
  let app: InkInstance | undefined;
  try {
    await client.request("ping", undefined, { timeoutMs: 30_000 });
    app = render(<App client={client} cwd={opts.cwd} stateRef={stateRef} />, {
      exitOnCtrlC: false,
    });
    await app.waitUntilExit();
  } catch (e) {
    process.stderr.write(`ac-tui: daemon failed to start: ${(e as Error).message}\n`);
  } finally {
    await client.stop().catch(() => undefined);
    app?.unmount();
  }
  return 0;
}
