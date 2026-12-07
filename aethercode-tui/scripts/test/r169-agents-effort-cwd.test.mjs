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

// R169 (Phase 5 R3): tests for AgentSelector, EffortPicker, CwdSwitcher,
// ThemePicker enhancements, and the corresponding /agent-pick,
// /effort-pick, /cwd-pick slash commands.
//
// The TUI tests use source-code assertions (the same pattern as
// r42-themes.test.mjs / r166-themes.test.mjs) — the components
// are React/Ink modules that need ink-testing-library to render,
// and the existing test infra is `node --test`. Source assertions
// catch regressions in the *contract* (props, state, commands)
// without pulling ink-testing-library into the harness.

import { test } from "node:test";
import assert from "node:assert/strict";
import { existsSync, readFileSync } from "node:fs";
import { stripComments } from "./strip-comments.mjs";
import { spawnSync } from "node:child_process";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, "..", "..");

// ----- 1. Source existence + shape ---------------------------------

test("R169: AgentSelector.tsx exists and exports the picker", () => {
  const path = join(root, "src", "components", "AgentSelector.tsx");
  assert.ok(existsSync(path), `expected ${path}`);
  const src = readFileSync(path, "utf-8");
  assert.match(src, /export interface AgentEntry/);
  assert.match(src, /export interface AgentSelectorProps/);
  assert.match(src, /export const AgentSelector/);
  // 1:1 port of deepagents-code's AgentSelectorScreen.java — the
  // current + default markers must be present.
  assert.match(src, /\(current\)/);
  assert.match(src, /\(default\)/);
  // Type-to-filter UX.
  assert.match(src, /TextInput/);
  // Ctrl+S to set default.
  assert.match(src, /ctrl.*s|ctrl \+ s/);
});

test("R169: EffortPicker.tsx exists and exports the picker", () => {
  const path = join(root, "src", "components", "EffortPicker.tsx");
  assert.ok(existsSync(path));
  const src = readFileSync(path, "utf-8");
  assert.match(src, /export interface EffortEntry/);
  assert.match(src, /export interface EffortPickerProps/);
  assert.match(src, /export const EffortPicker/);
  // 1:1 port of EffortSelectorScreen.java — current + default markers.
  assert.match(src, /\(current\)/);
  assert.match(src, /\(default\)/);
  // The label column is padded to 12 CELLS (the JTable column width).
  //
  // ★ R388m MOVED THE PADDING ★ it used to be String.padEnd, and it is
  // now the shared cell-aware helper — a CJK glyph is two cells wide, so
  // padding by characters made the column ragged. ⇒ the pin follows the
  // DUTY (pad the label to 12) and not the old spelling.
  assert.match(src, /pad\w+\(\s*e\.label\s*,\s*12\s*\)/);
});

test("R169: CwdSwitcher.tsx exists and exports the picker + makeStatValidator", () => {
  const path = join(root, "src", "components", "CwdSwitcher.tsx");
  assert.ok(existsSync(path));
  const src = readFileSync(path, "utf-8");
  assert.match(src, /export interface CwdSwitcherProps/);
  assert.match(src, /export const CwdSwitcher/);
  assert.match(src, /export function makeStatValidator/);
  // Pure-function validator with injectable `stat` so tests don't
  // touch the filesystem.
  assert.match(src, /stat: \(p: string\)/);
  // Path-input UX (TextInput) + reload notice.
  assert.match(src, /TextInput/);
  assert.match(src, /reloads project-specific config/);
});

// ----- 2. ThemePicker enhancements ---------------------------------

// R450: formatThemeLabel and filterThemes are gone -- the picker never
// filtered (it has no query prop) and it renders the origin tag itself,
// as a styled node rather than as the flat string the helper produced.
// The live question is the tag the user actually sees.
test("R169: ThemePicker.tsx renders the origin tag", () => {
  const path = join(root, "src", "components", "ThemePicker.tsx");
  const src = readFileSync(path, "utf-8");
  assert.match(src, /t\.origin === "user" \? "\(user\)/);
  assert.match(src, /"\(built-in\)"/);
  // Live preview hook stays — the (Round 2) onPreview prop.
  assert.match(src, /onPreview\?/);
  assert.match(src, /onPreview\(t\.name\)/);
});

// ----- 3. /agent-pick, /effort-pick, /cwd-pick in commands.ts -----

test("R169: commands.ts exposes agent-pick / effort-pick / cwd-pick", () => {
  const src = readFileSync(join(root, "src", "commands.ts"), "utf-8");
  // SLASH_COMMANDS list (line-shifted from r166, but the entries
  // are still in there).
  assert.match(src, /"agent-pick"/);
  assert.match(src, /"effort-pick"/);
  assert.match(src, /"cwd-pick"/);
  // SLASH_HELP strings.
  //
  // R362: SLASH_HELP is no longer a hand-written literal. It is rendered at
  // module-eval time from SLASH_COMMANDS_DETAILED + SLASH_COMMAND_GROUPS, so
  // "/agent-pick" never appears as a source literal — the slash is added by
  // the renderer at runtime. The assertion that actually matters is that each
  // command is in the catalog AND assigned to a group, because that pair is
  // exactly what renderSlashHelp walks.
  //
  // R380: the group table is gone; the group is a field on the entry. So
  // "in the catalog AND in a group" is now just "in the catalog" — and
  // a command can no longer be in the catalog and missing from /help.
  const catalog = src.slice(
    src.indexOf("export const SLASH_COMMANDS_DETAILED"),
    src.indexOf("];", src.indexOf("export const SLASH_COMMANDS_DETAILED")),
  );
  for (const cmd of ["agent-pick", "effort-pick", "cwd-pick"]) {
    assert.ok(catalog.includes(`name: "${cmd}"`), `${cmd} missing from the /help catalog`);
  }
  // The cases themselves.
  assert.match(src, /case "agent-pick":/);
  assert.match(src, /case "effort-pick":/);
  assert.match(src, /case "cwd-pick":/);
});

test("R169: commands.ts wires agent-pick / effort / cwd-pick to RPCs", () => {
  const src = readFileSync(join(root, "src", "commands.ts"), "utf-8");
  // /agent-pick-set-default forwards to agent/setDefault RPC.
  assert.match(src, /case "agent-pick-set-default":/);
  assert.match(src, /rpcMethod:\s+"agent\/setDefault"/);
  // R377: /effort forwards to the daemon's REAL method for the
  // capability. The daemon calls it a variant (`switchVariant`), and
  // the param is `variant` — not `effort`.
  assert.match(src, /case "effort":/);
  assert.match(src, /rpcMethod:\s*EFFORT_METHOD/);
  assert.match(src, /rpcParams:\s*\{\s*variant:/);
  // /agent-pick /effort-pick /cwd-pick use the local token pattern
  // (the App mounts the modal).
  assert.match(src, /__AGENT_PICK__/);
  assert.match(src, /__EFFORT_PICK__/);
  assert.match(src, /__CWD_PICK__/);
});

// ----- 4. State integration ----------------------------------------

test("R169: the agent / effort / cwd pickers are ONE panel id, not three booleans", () => {
  const src = readFileSync(join(root, "src", "state.ts"), "utf-8");
  // ★ R421: the three `*PickerOpen` booleans are GONE ★ They were a
  // SECOND answer to "which panel is open", sitting next to
  // `activePanel` — and their actions were never even dispatched, so
  // nothing ever read them. The one holder of that fact is
  // `activePanel`, and the three pickers are entries in its
  // vocabulary. (The B30 census found all three: written by the
  // reducer, read by nobody.)
  assert.match(src, /activePanel: PanelId \| null;/);
  // ★ ON THE CODE, NOT THE PROSE ★
  const code = stripComments(src);
  assert.doesNotMatch(code, /agentPickerOpen/);
  assert.doesNotMatch(code, /effortPickerOpen/);
  assert.doesNotMatch(code, /cwdSwitcherOpen/);
  assert.doesNotMatch(code, /setAgentPickerOpen/);
  assert.doesNotMatch(code, /setEffortPickerOpen/);
  assert.doesNotMatch(code, /setCwdSwitcherOpen/);
  // ★ AND THE THREE PICKERS ARE STILL REACHABLE ★ The pin used to
  // say "a boolean exists"; now it says "the panel can still be
  // opened", which is the duty the boolean was standing in for.
  const panelIds = src.slice(
    src.indexOf("export type PanelId"),
    src.indexOf("export type PanelId") + 1200,
  );
  for (const id of ["agents", "effort", "cwd"]) {
    assert.match(panelIds, new RegExp(`"${id}"`), `PanelId must include "${id}"`);
  }
  // Catalog + default-agent + default-effort fields.
  assert.match(src, /agents: Array<\{ name: string/);
  // ★ R421: `efforts` is GONE ★ The daemon publishes the ACTIVE
  // preset, not the list of available ones — so there is no catalog
  // to keep. The picker is given the four canonical levels, which is
  // the truth (and the truth lives in ONE vocabulary: `EFFORT_LEVELS`).
  assert.doesNotMatch(stripComments(src), /efforts:/);
  assert.match(src, /defaultAgent: string \| null/);
  // ★ R421: `defaultEffort` is GONE ★ The daemon has no persisted
  // "default effort" — `switchVariant` sets the current one, which
  // the picker already marks as current. The state used to promise a
  // default that no action ever set, and the picker was handed a
  // hard-coded "medium" instead of it.
  assert.doesNotMatch(stripComments(src), /defaultEffort/);
});

// ----- 5. Compile smoke -----------------------------------------

test("R169: TypeScript compile of the new components is clean", () => {
  const tscBin = join(
    root,
    "node_modules",
    ".bin",
    process.platform === "win32" ? "tsc.cmd" : "tsc",
  );
  const tmp = join(root, "tmp-r169-tsc");
  if (existsSync(tmp)) {
    spawnSync(
      process.platform === "win32" ? "cmd" : "rm",
      process.platform === "win32" ? ["/c", "rmdir", "/s", "/q", tmp] : ["-rf", tmp],
    );
  }
  const tscArgs = [
    "--outDir",
    tmp,
    "--target",
    "ES2022",
    "--module",
    "ES2022",
    "--moduleResolution",
    "bundler",
    "--jsx",
    "react",
    "--esModuleInterop",
    "true",
    "--skipLibCheck",
    "true",
    "--rootDir",
    join(root, "src"),
  ];
  const files = [
    "components/AgentSelector.tsx",
    "components/EffortPicker.tsx",
    "components/CwdSwitcher.tsx",
    "components/ThemePicker.tsx",
    "commands.ts",
    "state.ts",
  ];
  const r = spawnSync(
    `"${tscBin}"`,
    [...tscArgs, ...files.map((f) => '"' + join(root, "src", f) + '"')],
    {
      encoding: "utf-8",
      shell: true,
    },
  );
  if (r.status !== 0) {
    console.error("tsc failed:\n" + r.stdout + "\n" + r.stderr);
  }
  assert.equal(r.status, 0, "tsc compile failed for R169");
});
