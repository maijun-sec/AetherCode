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

// T-6-11 (Phase 6.2): PresetSelector — the preset cards.
//
// 5 tests:
//   1. file exists + exports the picker (and carries NO catalogue)
//   2. R459: the catalogue is read from the DAEMON's answer
//   3. R454: the two helpers that had NO caller are gone
//   4. source: the cards come from the `presets` prop + onApply + Enter/←/→
//   5. tsc: PresetSelector.tsx compiles cleanly
//
// R459: the component used to carry a HAND-WRITTEN catalogue (`PRESETS`)
// whose tool categories named `fs.read`, `shell.command.*` and friends --
// not one of which is a tool name the product has.  The daemon publishes
// the real catalogue over `grants/list`, so the cards now ARRIVE from the
// host and this component renders what it is given.
//
// The digit quick-select ("1/2/3 picks the n-th preset") is gone with it:
// it claimed a catalogue size the client no longer knows, and it collided
// with the scope filter of the panel that renders these cards -- one
// keystroke both filtered the list AND applied a permission preset.

import { test } from "node:test";
import assert from "node:assert/strict";
import { existsSync, readFileSync } from "node:fs";
import { spawnSync } from "node:child_process";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { loadTsModule } from "./load-ts-module.mjs";

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, "..", "..");

// ----- 1. File exists + public API -------------------------------------

test("T-6-11: PresetSelector.tsx exists, exports the picker, and carries NO catalogue", () => {
  const path = join(root, "src", "components", "permissions", "PresetSelector.tsx");
  assert.ok(existsSync(path), `expected ${path}`);
  const src = readFileSync(path, "utf-8");
  assert.match(src, /export const PresetSelector/);
  assert.match(src, /export default PresetSelector/);
  // R459: the catalogue and the preset-id union are GONE.  The daemon
  // publishes the catalogue over `grants/list`; the client keeps no
  // copy of it, and a preset-id union in a client is a copy that
  // cannot be right.
  assert.doesNotMatch(src, /export const PRESETS/);
  assert.doesNotMatch(src, /export type PresetId/);
  assert.doesNotMatch(src, /export interface PresetDefinition/);
});

// ----- 2. Pure: the catalogue is the DAEMON's ----------------------------

// R459: the catalogue is not in this package any more.  The reader
// lives in `src/presetRows.ts` -- ONE reader, two renderers -- and it
// is compiled out of `src/` into a temp dir; the checked-in tree is
// never written to.  See `./load-ts-module.mjs`.
const presetRows = await loadTsModule(root, "src/presetRows.ts");

test("T-6-11: the preset catalogue is read from the daemon's answer", () => {
  const answer = {
    grants: [],
    activePreset: "strict",
    presets: [
      {
        id: "permissive",
        summary: "reading never asks",
        rules: [{ tool: "file_read", decision: "allow" }],
      },
      {
        id: "strict",
        summary: "the shell is denied",
        rules: [{ tool: "bash", decision: "deny" }],
      },
    ],
  };
  const rows = presetRows.readPresetRows(answer);
  assert.deepEqual(
    rows.map((r) => r.id),
    ["permissive", "strict"],
  );
  assert.deepEqual(rows[0].rules, [{ tool: "file_read", decision: "allow" }]);
  assert.equal(presetRows.readActivePreset(answer), "strict");
  // No catalogue, no preset -- and NO guess.
  assert.deepEqual(presetRows.readPresetRows({}), []);
  assert.deepEqual(presetRows.readPresetRows(null), []);
  assert.equal(presetRows.readActivePreset({}), null);
});

// ----- 3. R454: the two helpers that had NO caller are gone ------------

test("T-6-11: the preset selector exports no helper without a caller", () => {
  // R454: `isValidPreset` and `formatPresetLine` were exported and
  // called by NOTHING -- their only "caller" was a checked-in shim
  // that re-exported them.  The DAEMON validates the preset name
  // itself (`GrantHandlers.setPreset` throws on an unknown preset),
  // and the compact column already prints the summary under the name,
  // so both promises were kept somewhere else and the helpers were the
  // vestigial copies.
  const src = readFileSync(
    join(root, "src", "components", "permissions", "PresetSelector.tsx"),
    "utf-8",
  );
  assert.doesNotMatch(src, /export function isValidPreset/);
  assert.doesNotMatch(src, /export function formatPresetLine/);
});

// ----- 4. Source: PresetSelector wiring -------------------------------

test("T-6-11: PresetSelector.tsx renders the cards it is GIVEN + onApply + Enter/←/→", () => {
  const src = readFileSync(
    join(root, "src", "components", "permissions", "PresetSelector.tsx"),
    "utf-8",
  );
  // The cards come from the prop -- there is no catalogue in this file.
  assert.match(src, /presets\.map/);
  assert.doesNotMatch(src, /PRESETS/);
  // Active marker.
  assert.match(src, /\(current\)/);
  // onApply.
  assert.match(src, /onApply/);
  // Keyboard.
  assert.match(src, /useInput/);
  assert.match(src, /key\.return/);
  assert.match(src, /key\.leftArrow/);
  assert.match(src, /key\.rightArrow/);
  // R459: NO digit quick-select.  "1".."4" are the scope filter of the
  // panel that renders these cards, and two live handlers on one key
  // meant a filter keystroke also APPLIED a permission preset.
  assert.doesNotMatch(src, /input === "1"/);
  assert.doesNotMatch(src, /input === "2"/);
  assert.doesNotMatch(src, /input === "3"/);
  // compact prop for the GrantsManager integration.
  assert.match(src, /compact\?/);
});

// ----- 5. tsc: PresetSelector.tsx compiles cleanly ---------------------

const tmp = join(root, "tmp-t6-11-tsc");
const tscBin = join(root, "node_modules", ".bin", process.platform === "win32" ? "tsc.cmd" : "tsc");
const tscArgs = [
  "--outDir",
  join(tmp, "out2"),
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

test("T-6-11: TypeScript compile of PresetSelector.tsx is clean", () => {
  const r = spawnSync(
    `"${tscBin}"`,
    [...tscArgs, '"' + join(root, "src", "components", "permissions", "PresetSelector.tsx") + '"'],
    { encoding: "utf-8", shell: true },
  );
  if (r.status !== 0) {
    console.error("tsc failed:\n" + r.stdout + "\n" + r.stderr);
  }
  assert.equal(r.status, 0, "tsc compile failed for T-6-11 PresetSelector");
});
