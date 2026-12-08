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
 * R379/R381 — the key tables of the PANELS.
 *
 * ## Why this file exists
 *
 * R378 made the app-level help GENERATED: one registry (`src/keybindings.ts`)
 * feeds the help overlay, the welcome screen and `--help`, and the gate
 * cross-checks it against the handler that actually binds the keys.
 *
 * The panels were left out of that round, and they have the same shape of
 * problem. Every panel owns a `useInput` handler AND renders a hand-written
 * key hint:
 *
 *     <Text dimColor> ↑/↓ (j/k): navigate Enter: select Esc: close</Text>
 *
 * That string is a SECOND COPY of what the handler binds, and the two
 * drift. Measured on 2026-10-25 (R379):
 *
 *   - `GrantsManager` binds `j` / `k` but its hint says only "↑/↓
 *     navigate" — the vim keys are invisible to the user;
 *   - `MemoryPanel` binds Tab, Shift+Tab and ←/→ to switch tabs, and
 *     its hint does not mention them AT ALL;
 *   - `CwdSwitcher`'s hint promises "Enter: switch", but its `useInput`
 *     binds only Escape — the Enter belongs to the text field.
 *
 * The fix is the same as R378's: there must not be a second copy. The
 * key table lives HERE, the panel renders the hint from it, and the gate
 * checks the table against the handler in BOTH directions.
 *
 * ## R381: the scope is what the user can actually OPEN
 *
 * R379's own list of "reachable components" was wrong: it counted
 * `NotificationSettings` and `NotificationDetail`, which no user can
 * reach (the first is imported only for its toggle REGISTRY; the
 * second is imported by nobody at all).
 *
 * So the scope is MEASURED now — `scripts/test/reachability.mjs` walks
 * the import graph from the entry points and resolves every JSX tag to
 * the file it really comes from. A component nobody can open cannot
 * mislead anybody, so it does not belong in a table of what the user
 * sees.
 *
 * ## The vocabulary
 *
 * A "token" is one key primitive, in the SAME words the handler's
 * `key.*` properties use. `KEY_PROP_TOKEN` maps the React/Ink property
 * names onto the short tokens the tables are written in, and the gate
 * imports THAT map — so the vocabulary has one definition, not two.
 *
 * A key that a panel's TEXT FIELD handles (Enter in the cwd switcher)
 * is declared `via: "input"`: the panel's own `useInput` does not bind
 * it, and the gate does not pretend otherwise.
 *
 * A PROSE hint (R381) is a sentence rather than a list of keys — the
 * input box's "type a prompt — Enter to send, shift+Enter for newline,
 * / for commands, …" is one sentence that names keys handled by three
 * different places. A prose hint names its keys, and each one says who
 * binds it: the component's own handler, or the app-level registry
 * (`src/keybindings.ts`) for the keys the application handles.
 */

/**
 * How a key is bound.
 *
 * <p>"handler" — the component's own `useInput` binds it.
 * <p>"input"   — the component's text field binds it (its `onSubmit`).
 * <p>"global"  — the APPLICATION binds it (the app-level registry,
 *                `src/keybindings.ts`). Used by the components that
 *                have no handler of their own: the command palette,
 *                the search bar, the sub-agent panel and the welcome
 *                screen all show chords that the app-level handler
 *                owns.
 */
export type KeyBinding = "handler" | "input" | "global";

/** Who binds a key named in a PROSE sentence. */
export type ProseBinding = "handler" | "global";

/** One key a panel offers. */
export interface ComponentKey {
  /** A stable id — the label may be rewritten, the id may not. */
  id: string;
  /** The user-visible fragment, e.g. "↑/↓ (j/k): navigate". */
  label: string;
  /** The key primitives this entry binds. */
  tokens: string[];
  /**
   * "handler" — the panel's own `useInput` binds it.
   * "input"   — the panel's text field binds it (its `onSubmit`).
   */
  via: KeyBinding;
  /**
   * Show this entry only when the predicate holds.
   *
   * <p>Used where the panel's affordance depends on its state — the
   * log viewer only offers "[/] switch tab" when there IS a second
   * tab to switch to.
   */
  when?: (ctx: Record<string, unknown>) => boolean;
}

/** One key named in a prose sentence, and who binds it. */
export interface ProseToken {
  /** The key primitive, in the registry's vocabulary. */
  token: string;
  /**
   * "handler" — the component's own `useInput` binds it.
   * "global"  — the APPLICATION binds it (the app-level registry,
   *             `src/keybindings.ts`).
   */
  via: ProseBinding;
}

/**
 * A free-form sentence that names keys.
 *
 * <p>Used where the hint is a sentence rather than a list — the input
 * box's "type a prompt — Enter to send, shift+Enter for newline, / for
 * commands, @ for files, ↑/↓ for history, Tab to accept, Ctrl-? for
 * help" is one sentence about seven keys handled by three different
 * places.
 */
export interface ProseHint {
  /** A stable id — the text may be rewritten, the id may not. */
  id: string;
  /** The sentence itself. */
  text: string;
  /** The keys the sentence names. */
  tokens: ProseToken[];
}

/** One panel's key table. */
export interface ComponentKeyTable {
  /** The component's path relative to `src/`, e.g. "components/EffortPicker.tsx". */
  component: string;
  /** What joins two labels. Panels disagree on this; the table records it. */
  separator: string;
  /** The keys, in the order they are shown. */
  keys: ComponentKey[];
  /**
   * Free-form sentences, by id. A panel renders one with `proseFor`.
   */
  prose?: ProseHint[];
  /**
   * A dynamic tail that is NOT a key binding (e.g. "3 presets
   * available"). Optional — most panels have none.
   */
  suffix?: (ctx: Record<string, unknown>) => string;
  /**
   * A note shown when there is nothing to act on, which may itself
   * name keys ("no grant focused — use ↑/↓ to pick one"). Optional.
   */
  emptyNote?: string;
}

/**
 * The Ink `key.*` properties, mapped onto the short token names the
 * tables are written in. ONE definition: the gate imports it, so the
 * vocabulary cannot drift between the product and the check.
 */
export const KEY_PROP_TOKEN: Readonly<Record<string, string>> = {
  escape: "esc",
  return: "return",
  upArrow: "up",
  downArrow: "down",
  leftArrow: "left",
  rightArrow: "right",
  tab: "tab",
  shift: "shift",
  ctrl: "ctrl",
  backspace: "backspace",
  delete: "delete",
};

/**
 * The chord that reconnects an MCP server.
 *
 * <p>It lives HERE because the McpViewer's hint renders it, and a
 * second copy of a chord is a second copy of a truth.
 */
export const RECONNECT_KEY_LABEL = "Ctrl+R";

/**
 * The panels' key tables.
 *
 * <p>Ordered by component path so the file reads like a directory.
 */
export const COMPONENT_KEYS: readonly ComponentKeyTable[] = [
  {
    component: "components/AgentSelector.tsx",
    separator: " ",
    keys: [
      { id: "filter", label: "type to filter", tokens: [], via: "input" },
      { id: "nav", label: "↑/↓ (j/k): navigate", tokens: ["up", "down", "j", "k"], via: "handler" },
      { id: "select", label: "Enter: select", tokens: ["return"], via: "handler" },
      {
        id: "set-default",
        label: "Ctrl+S: set default",
        // ★ R388n: the token is the CHORD, not the modifier. ★
        //
        // The table used to declare `["ctrl", "s"]` — two tokens for
        // one chord. "ctrl" is a MODIFIER, not a key the user presses
        // on its own, and the extractor now agrees: it emits
        // "ctrl+s" for `key.ctrl && input === "s"`.
        //
        // The two lists disagreed about what a chord IS — one said
        // "ctrl + s", the other said "ctrl+s" — and the gate compared
        // them literally, so it could never have passed. It passed
        // before only because the extractor emitted the bare modifier
        // too. That was the extractor agreeing with itself (Lesson
        // 1215).
        tokens: ["ctrl+s"],
        via: "handler",
      },
      { id: "close", label: "Esc: close", tokens: ["esc"], via: "handler" },
    ],
  },
  {
    component: "components/CommandPalette.tsx",
    separator: " ",
    // R381: the palette has no handler of its own — the APPLICATION
    // binds Esc and Enter while the palette is open.
    keys: [
      { id: "close", label: "Esc: close", tokens: ["esc"], via: "global" },
      { id: "select", label: "Enter: select", tokens: ["return"], via: "global" },
    ],
  },
  {
    // R388k: `/help` as a LIST. The filter is a text field, so the
    // letters belong to it and the ARROWS navigate — one key cannot mean
    // two things, and the earlier pickers' `j`/`k` would have been
    // swallowed by the filter box.
    component: "components/CommandHelpPanel.tsx",
    separator: " ",
    keys: [
      { id: "filter", label: "type to filter", tokens: [], via: "input" },
      { id: "nav", label: "↑/↓: navigate", tokens: ["up", "down"], via: "handler" },
      { id: "select", label: "Enter: run", tokens: ["return"], via: "handler" },
      { id: "close", label: "Esc: close", tokens: ["esc"], via: "handler" },
    ],
  },
  {
    component: "components/CheckpointMenu.tsx",
    separator: " ",
    keys: [
      { id: "nav", label: "↑/↓: move", tokens: ["up", "down"], via: "handler" },
      { id: "switch", label: "Tab: switch list", tokens: ["tab"], via: "handler" },
      { id: "quick", label: "1-6: action", tokens: ["1", "2", "3", "4", "5", "6"], via: "handler" },
      { id: "choose", label: "Enter: choose", tokens: ["return"], via: "handler" },
      { id: "cancel", label: "Esc: cancel", tokens: ["esc"], via: "handler" },
    ],
  },
  {
    component: "components/CwdSwitcher.tsx",
    separator: " ",
    keys: [
      // Enter belongs to the text field, not to the panel's useInput.
      { id: "switch", label: "Enter: switch", tokens: ["return"], via: "input" },
      { id: "cancel", label: "Esc: cancel", tokens: ["esc"], via: "handler" },
    ],
  },
  {
    component: "components/EffortPicker.tsx",
    separator: " ",
    keys: [
      { id: "nav", label: "↑/↓ (j/k): navigate", tokens: ["up", "down", "j", "k"], via: "handler" },
      { id: "select", label: "Enter: select", tokens: ["return"], via: "handler" },
      { id: "close", label: "Esc: close", tokens: ["esc"], via: "handler" },
    ],
  },
  {
    component: "components/InputBox.tsx",
    separator: " ",
    // R381: the input box's hint is a SENTENCE, not a list. It names
    // keys handled by three different places, so each key says who
    // binds it.
    keys: [],
    prose: [
      {
        id: "prompt",
        text: "type a prompt — Enter to send, shift+Enter for newline, / for commands, @ for files, ↑/↓ for history, Tab to accept, Ctrl-? for help",
        tokens: [
          { token: "return", via: "handler" },
          { token: "shift", via: "handler" },
          { token: "up", via: "handler" },
          { token: "down", via: "handler" },
          { token: "tab", via: "handler" },
          // The application handles the help chord…
          { token: "ctrl+?", via: "global" },
          // …and the two TEXT triggers, which are not keys at all:
          // they are what the user TYPES.
          { token: "/", via: "global" },
          { token: "@", via: "global" },
        ],
      },
      {
        id: "decision",
        text: "waiting for permission decision — press A / T / P / U / D / N, Tab to attach a comment (or collapse the card with Esc)",
        tokens: [
          { token: "esc", via: "handler" },
          // The decision keys are answered by the APPLICATION's
          // handler, not by this component's.
          { token: "a", via: "global" },
          { token: "t", via: "global" },
          { token: "p", via: "global" },
          { token: "u", via: "global" },
          { token: "d", via: "global" },
          { token: "n", via: "global" },
          // R388l: Tab opens the permission COMMENT BOX. It is
          // bound by the APPLICATION's handler (the same one that
          // owns the decision keys), so it is a global token —
          // but it is NOT bound by this component's own
          // useInput, because while the comment box is open the
          // plain keys are text.
          { token: "tab", via: "global" },
        ],
      },
      {
        id: "comment",
        text: "comment to the model — Ctrl+A/T/P/U/D/N to change what it is sent with, Enter to send, Esc to cancel",
        tokens: [
          { token: "return", via: "global" },
          { token: "esc", via: "global" },
          { token: "ctrl+a", via: "global" },
          { token: "ctrl+t", via: "global" },
          { token: "ctrl+p", via: "global" },
          { token: "ctrl+u", via: "global" },
          { token: "ctrl+d", via: "global" },
          { token: "ctrl+n", via: "global" },
        ],
      },
    ],
  },
  {
    component: "components/LogViewer.tsx",
    separator: " · ",
    keys: [
      {
        id: "tab",
        label: "[/] switch tab",
        tokens: ["[", "]"],
        via: "handler",
        // Only offer the switch when there IS a second tab.
        when: (ctx) => Boolean(ctx.hasGrants),
      },
      { id: "close", label: "Esc: close", tokens: ["esc"], via: "handler" },
    ],
  },
  {
    component: "components/McpViewer.tsx",
    separator: " ",
    keys: [
      { id: "nav", label: "↑/↓ (j/k): navigate", tokens: ["up", "down", "j", "k"], via: "handler" },
      { id: "sign-in", label: "Enter: sign in", tokens: ["return"], via: "handler" },
      {
        id: "reconnect",
        label: `${RECONNECT_KEY_LABEL}: reconnect`,
        // ★ R388n: the token is the CHORD. ★ The modifier alone is
        // not a key the user can press, and the extractor now agrees
        // (see the AgentSelector entry for the same change).
        tokens: ["ctrl+r"],
        via: "handler",
      },
      { id: "close", label: "Esc: close", tokens: ["esc"], via: "handler" },
    ],
  },
  {
    component: "components/MemoryPanel.tsx",
    separator: " · ",
    keys: [
      { id: "nav", label: "↑/↓ (j/k): select", tokens: ["up", "down", "j", "k"], via: "handler" },
      { id: "edit", label: "Enter/e: edit", tokens: ["return", "e"], via: "handler" },
      { id: "compact", label: "c: compact", tokens: ["c"], via: "handler" },
      {
        id: "tab",
        label: "Tab/←/→: switch tab",
        tokens: ["tab", "shift", "left", "right"],
        via: "handler",
      },
      { id: "scope", label: "1/2/3: scope", tokens: ["1", "2", "3"], via: "handler" },
      { id: "close", label: "Esc: close", tokens: ["esc"], via: "handler" },
    ],
  },
  {
    // R385: the Ink half of `/mode`. Same six keys as every other
    // picker in the app — the panel is a list, and a list is navigated
    // and confirmed the same way everywhere.
    component: "components/ModePicker.tsx",
    separator: " ",
    keys: [
      { id: "nav", label: "↑/↓ (j/k): navigate", tokens: ["up", "down", "j", "k"], via: "handler" },
      { id: "select", label: "Enter: select", tokens: ["return"], via: "handler" },
      { id: "close", label: "Esc: close", tokens: ["esc"], via: "handler" },
    ],
  },
  {
    // R458: the model picker. Same three keys as every other list picker
    // in the app — a list is navigated and confirmed the same way
    // everywhere.
    component: "components/models/ModelSelector.tsx",
    separator: " ",
    keys: [
      { id: "nav", label: "↑/↓ (j/k): navigate", tokens: ["up", "down", "j", "k"], via: "handler" },
      { id: "select", label: "Enter: select", tokens: ["return"], via: "handler" },
      { id: "close", label: "Esc: close", tokens: ["esc"], via: "handler" },
    ],
  },
  {
    component: "components/NotificationCenter.tsx",
    separator: " ",
    keys: [
      { id: "nav", label: "↑/↓ (j/k): navigate", tokens: ["up", "down", "j", "k"], via: "handler" },
      { id: "select", label: "Enter: select", tokens: ["return"], via: "handler" },
      { id: "settings", label: "Tab: settings", tokens: ["tab"], via: "handler" },
      { id: "close", label: "Esc: close", tokens: ["esc"], via: "handler" },
    ],
  },
  {
    // R482: the profile picker. Same keys as the effort picker — it is
    // the same shape of control (a list, one Enter, one Esc).
    component: "components/ProfilePicker.tsx",
    separator: " ",
    keys: [
      { id: "nav", label: "↑/↓ (j/k): navigate", tokens: ["up", "down", "j", "k"], via: "handler" },
      { id: "select", label: "Enter: select", tokens: ["return"], via: "handler" },
      { id: "close", label: "Esc: close", tokens: ["esc"], via: "handler" },
    ],
  },
  {
    component: "components/SearchBar.tsx",
    separator: " ",
    // The search bar has no handler of its own — the APPLICATION binds
    // Esc while the bar is open.
    keys: [{ id: "close", label: "Esc: close", tokens: ["esc"], via: "global" }],
  },
  {
    component: "components/StatusBar.tsx",
    separator: " ",
    // The stale-session banner's re-attach affordance.
    keys: [{ id: "reattach", label: "Enter: re-attach", tokens: ["return"], via: "handler" }],
  },
  {
    component: "components/SubagentPanel.tsx",
    separator: " · ",
    // The panel has no handler of its own — the APPLICATION binds these
    // chords while the panel is open.
    keys: [
      { id: "select", label: "↑/↓: select", tokens: ["up", "down"], via: "global" },
      { id: "insert", label: "Enter: insert", tokens: ["return"], via: "global" },
      { id: "cancel", label: "c: cancel", tokens: ["c"], via: "global" },
      { id: "close", label: "Esc: close", tokens: ["esc"], via: "global" },
    ],
  },
  {
    component: "components/ThreadSelector.tsx",
    separator: " ",
    keys: [
      { id: "filter", label: "type to filter", tokens: [], via: "input" },
      { id: "nav", label: "↑/↓ (j/k): navigate", tokens: ["up", "down", "j", "k"], via: "handler" },
      { id: "select", label: "Enter: select", tokens: ["return"], via: "handler" },
      { id: "cancel", label: "Esc: cancel", tokens: ["esc"], via: "handler" },
      // R388j: `a` widens the scope from "this cwd" to "every session".
      // It is bound by the panel's OWN handler, so it belongs in this
      // table — the hint must not promise keys the panel does not
      // bind, nor hide the ones it does.
      { id: "widen", label: "a: every session", tokens: ["a"], via: "handler" },
      // R388n: the Claude Code `/resume` chords.
      {
        id: "pick",
        label: "1–9: pick row",
        tokens: ["1", "2", "3", "4", "5", "6", "7", "8", "9"],
        via: "handler",
      },
      { id: "preview", label: "Space: preview", tokens: ["space"], via: "handler" },
      { id: "rename", label: "Ctrl+R: rename", tokens: ["ctrl+r"], via: "handler" },
      { id: "branch", label: "Ctrl+B: this branch", tokens: ["ctrl+b"], via: "handler" },
      { id: "all-projects", label: "Ctrl+A: every project", tokens: ["ctrl+a"], via: "handler" },
      { id: "all-worktrees", label: "Ctrl+W: every worktree", tokens: ["ctrl+w"], via: "handler" },
      // The rename field's own editing keys. They are bound by the
      // SAME handler (the rename branch lives inside it), so the table
      // must name them — a key the handler binds but the table hides
      // is the other half of the same defect.
      { id: "edit", label: "Backspace: delete", tokens: ["backspace", "delete"], via: "handler" },
    ],
  },
  {
    component: "components/UpdatePanel.tsx",
    separator: " ",
    keys: [
      { id: "changelog", label: "Enter: changelog", tokens: ["return"], via: "handler" },
      { id: "close", label: "Esc: close", tokens: ["esc"], via: "handler" },
    ],
  },
  {
    component: "components/Welcome.tsx",
    separator: " ",
    // The welcome screen has no handler of its own — the APPLICATION
    // binds Enter.
    keys: [],
    prose: [
      {
        id: "prompt",
        text: "· type a prompt and press Enter",
        tokens: [{ token: "return", via: "global" }],
      },
    ],
  },
  {
    component: "components/WorkflowPicker.tsx",
    separator: " ",
    keys: [
      { id: "nav", label: "↑/↓ (j/k): navigate", tokens: ["up", "down", "j", "k"], via: "handler" },
      { id: "run", label: "Enter: run", tokens: ["return"], via: "handler" },
      { id: "cancel", label: "Esc: cancel", tokens: ["esc"], via: "handler" },
    ],
  },
  {
    // R388c: the git worktree lifecycle.
    //
    // The panel's OWN `useInput` binds Esc (close) and Enter
    // (merge the selected row); its two TEXT FIELDS bind Enter
    // (submit the name / the merge target). The letters — n, m, d
    // — are the panel's action keys.
    //
    // This table exists because the panel used to hand-write its
    // hint, which the R381 gate flagged as "a second copy of the
    // truth" — and it had already drifted: the hand-written line
    // promised "↑/↓ select", and the handler bound no arrow keys
    // at all.
    component: "components/WorktreePanel.tsx",
    separator: " · ",
    keys: [
      { id: "create", label: "n: new", tokens: ["n"], via: "handler" },
      { id: "merge-target", label: "m: merge target", tokens: ["m"], via: "handler" },
      { id: "remove", label: "d: remove", tokens: ["d"], via: "handler" },
      { id: "merge", label: "Enter: merge", tokens: ["return"], via: "handler" },
      { id: "close", label: "Esc: close", tokens: ["esc"], via: "handler" },
    ],
    prose: [
      // The create form's Enter is SUBMITTED by the text field, and
      // the panel's own `useInput` also binds Enter (it merges the
      // selected row). Both are "handler" for this table's
      // vocabulary: the panel DOES branch on `key.return`.
      {
        id: "create-form",
        text: "Enter to create · Esc to cancel",
        tokens: [
          { token: "return", via: "handler" },
          { token: "esc", via: "handler" },
        ],
      },
      // The merge-target form is the same shape.
      {
        id: "merge-form",
        text: "Enter to merge · Esc to cancel",
        tokens: [
          { token: "return", via: "handler" },
          { token: "esc", via: "handler" },
        ],
      },
      {
        // The panel says WHICH worktree the next session binds to.
        // That sentence names Enter, and Enter merges — it is the
        // panel's own handler.
        id: "selected",
        text: "the next session binds to it. Enter merges it.",
        tokens: [{ token: "return", via: "handler" }],
      },
    ],
  },
  {
    component: "components/chat/SubagentSpawnCard.tsx",
    separator: " ",
    keys: [{ id: "dismiss", label: "x: dismiss", tokens: ["x"], via: "handler" }],
  },
  {
    component: "components/permissions/GrantsManager.tsx",
    separator: " · ",
    keys: [
      { id: "nav", label: "↑/↓ (j/k): navigate", tokens: ["up", "down", "j", "k"], via: "handler" },
      { id: "revoke", label: "r: revoke", tokens: ["r"], via: "handler" },
      { id: "scope", label: "1-4: scope filter", tokens: ["1", "2", "3", "4"], via: "handler" },
    ],
    suffix: (ctx) =>
      `${Number(ctx.presets ?? 0)} preset${Number(ctx.presets ?? 0) === 1 ? "" : "s"} available`,
    // The EMPTY-STATE note also names keys, so it is part of the same
    // table. A second copy of "use ↑/↓ to pick one" is a second copy
    // of the truth.
    emptyNote: "(no grant focused — use ↑/↓ to pick one)",
  },
  {
    component: "components/permissions/PresetSelector.tsx",
    separator: " · ",
    keys: [
      {
        id: "nav",
        label: "←/→ (h/l): navigate",
        tokens: ["left", "right", "h", "l"],
        via: "handler",
      },
      { id: "apply", label: "Enter: apply", tokens: ["return"], via: "handler" },
      // R459: the "1/2/3: quick-select" row is GONE.  It claimed the
      // catalogue has three entries -- a fact the DAEMON owns, and the
      // client no longer has a catalogue to claim it from.  Worse: this
      // component is rendered inside `GrantsManager`, whose handler
      // binds "1".."4" for the scope filter, so one keystroke both
      // filtered the list AND applied a permission preset.  A filter
      // key must not change the permission posture.
    ],
    prose: [
      // The narrow-terminal variant repeats one line under EVERY
      // preset, so it stays short.
      {
        id: "compact",
        text: "Enter to apply",
        tokens: [{ token: "return", via: "handler" }],
      },
      {
        id: "card-hi",
        text: "[ Enter to apply ]",
        tokens: [{ token: "return", via: "handler" }],
      },
      {
        id: "card-idle",
        text: "Enter to apply",
        tokens: [{ token: "return", via: "handler" }],
      },
      { id: "card-applied", text: "[ applied ]", tokens: [] },
    ],
  },
  {
    component: "components/session/SessionControl.tsx",
    separator: " · ",
    keys: [
      { id: "act", label: "c/p/s: act", tokens: ["c", "p", "s"], via: "handler" },
      { id: "focus", label: "Tab/←/→: focus", tokens: ["tab", "left", "right"], via: "handler" },
      { id: "confirm", label: "Enter/Space: confirm", tokens: ["return", "space"], via: "handler" },
    ],
  },
  {
    component: "components/ThemePicker.tsx",
    separator: " ",
    keys: [
      { id: "nav", label: "↑/↓ (j/k): navigate", tokens: ["up", "down", "j", "k"], via: "handler" },
      { id: "select", label: "Enter: select", tokens: ["return"], via: "handler" },
      { id: "close", label: "Esc: close", tokens: ["esc"], via: "handler" },
    ],
  },
];

/** The table for a component, or undefined. */
export function keyTable(component: string): ComponentKeyTable | undefined {
  return COMPONENT_KEYS.find((t) => t.component === component);
}

/**
 * The hint a panel renders.
 *
 * @param component the component's path relative to `src/`
 * @param ctx the dynamic bits (the preset count, the log viewer's tabs)
 */
export function hintFor(component: string, ctx: Record<string, unknown> = {}): string {
  const table = keyTable(component);
  if (!table) return "";
  const parts = table.keys.filter((k) => (k.when ? k.when(ctx) : true)).map((k) => k.label);
  if (table.suffix) {
    const tail = table.suffix(ctx);
    if (tail) parts.push(tail);
  }
  return parts.join(table.separator);
}

/**
 * A prose sentence a panel renders.
 *
 * @param component the component's path relative to `src/`
 * @param id the sentence's id
 */
export function proseFor(component: string, id: string): string {
  return keyTable(component)?.prose?.find((p) => p.id === id)?.text ?? "";
}

/**
 * The note a panel shows when there is nothing to act on, if it names
 * keys.
 *
 * @param component the component's path relative to `src/`
 */
export function emptyNoteFor(component: string): string {
  return keyTable(component)?.emptyNote ?? "";
}

/**
 * The key primitives a component's OWN `useInput` binds, per the table.
 *
 * <p>The gate compares this with what the handler actually branches on.
 *
 * <p>R381: a PROSE sentence can name keys too, and its "handler" ones
 * count — the input box's sentence names Enter, shift+Enter, ↑/↓ and
 * Tab, all of which its own handler binds.
 */
export function handlerTokens(component: string): string[] {
  const table = keyTable(component);
  if (!table) return [];
  const out = new Set<string>();
  for (const k of table.keys) {
    if (k.via !== "handler") continue;
    for (const t of k.tokens) out.add(t);
  }
  for (const p of table.prose ?? []) {
    for (const t of p.tokens) {
      if (t.via !== "handler") continue;
      out.add(t.token);
    }
  }
  return [...out].sort();
}

/**
 * The keys a component's PROSE sentences name, split by who binds them.
 *
 * <p>The gate checks the "global" ones against the app-level registry
 * (`src/keybindings.ts`) — a sentence that names a chord the app does
 * not offer is a promise nobody keeps.
 */
export function proseTokens(component: string): { handler: string[]; global: string[] } {
  const table = keyTable(component);
  const handler: string[] = [];
  const global: string[] = [];
  for (const p of table?.prose ?? []) {
    for (const t of p.tokens) {
      (t.via === "global" ? global : handler).push(t.token);
    }
  }
  return { handler: [...new Set(handler)].sort(), global: [...new Set(global)].sort() };
}

/**
 * The chords a component shows that the APPLICATION binds.
 *
 * <p>From the key LIST as well as from the prose: the command palette
 * has no handler of its own, and every chord it shows belongs to the
 * app-level handler.
 *
 * <p>The gate checks these against `src/keybindings.ts` — the one
 * app-level list — so a component cannot advertise a chord the
 * application does not handle.
 */
export function globalTokens(component: string): string[] {
  const table = keyTable(component);
  const out = new Set<string>();
  for (const k of table?.keys ?? []) {
    if (k.via !== "global") continue;
    for (const t of k.tokens) out.add(t);
  }
  for (const t of proseTokens(component).global) out.add(t);
  return [...out].sort();
}
