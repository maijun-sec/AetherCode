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

// T-6-11 (Phase 6.2): PresetSelector — 3 preset cards.
//
// 4 tests:
//   1. file exists + exports the public API
//   2. pure: PRESETS catalog has permissive/cautious/strict
//   3. R454: the two helpers that had NO caller are gone
//   4. source: PresetSelector renders 3 cards + onApply + Enter/1/2/3
//   5. tsc: PresetSelector.tsx compiles cleanly

import { test } from "node:test";
import assert from "node:assert/strict";
import { existsSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { spawnSync } from "node:child_process";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { compileShim, importCompiled } from "./shim-compile.mjs";

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, "..", "..");

// ----- 1. File exists + public API -------------------------------------

test("T-6-11: PresetSelector.tsx exists and exports the picker + PRESETS", () => {
  const path = join(root, "src", "components", "permissions", "PresetSelector.tsx");
  assert.ok(existsSync(path), `expected ${path}`);
  const src = readFileSync(path, "utf-8");
  assert.match(src, /export const PresetSelector/);
  assert.match(src, /export default PresetSelector/);
  // The catalog is the one export that has a caller.
  assert.match(src, /export const PRESETS/);
  assert.match(src, /export type PresetId/);
});

// ----- 2. Pure: PRESETS catalog ----------------------------------------

// R388d: the shim is compiled in a TEMP MIRROR of `src/`, not
// in the checked-in tree. See `./shim-compile.mjs` — fifteen gates
// used to overwrite a TRACKED source file with a generated one-liner
// and never restored it, so every run of this suite silently
// stripped the licence header from it.
const tmp = join(root, "tmp-t6-11-tsc");
const shimRel = ["components", "permissions", "_t6_11_helpers.ts"];
const shim = [`export { PRESETS } from "./PresetSelector.js";`, ""].join("\n");
const compiledShim = compileShim({
  root,
  tmp: join(root, "tmp-t6-11-tsc"),
  shimRel: shimRel.join("/"),
  body: shim,
  extraArgs: [],
});
const helpers = await importCompiled(compiledShim);
// R388d: the SECOND compile — the REAL component, read-only. It
// writes to its own out dir so it cannot collide with the shim
// compile's output, and it never writes into the checked-in tree.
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

const { PRESETS } = helpers;

test("T-6-11: PRESETS catalog has permissive/cautious/strict with tool categories", () => {
  const ids = PRESETS.map((p) => p.id);
  assert.deepEqual(ids, ["permissive", "cautious", "strict"]);
  for (const p of PRESETS) {
    assert.ok(p.name && p.description && p.summary);
    assert.ok(Array.isArray(p.toolCategories) && p.toolCategories.length > 0);
  }
  // Permissive covers read tools.
  assert.ok(PRESETS[0].toolCategories.some((c) => c.includes("read") || c.includes("glob")));
  // Strict mentions shell + write.
  assert.ok(PRESETS[2].toolCategories.some((c) => c.includes("shell")));
  assert.ok(PRESETS[2].toolCategories.some((c) => c.includes("write")));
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

test("T-6-11: PresetSelector.tsx renders 3 cards + onApply + Enter/1/2/3", () => {
  const src = readFileSync(
    join(root, "src", "components", "permissions", "PresetSelector.tsx"),
    "utf-8",
  );
  // 3 cards.
  assert.match(src, /PRESETS\.map/);
  // Active marker.
  assert.match(src, /\(current\)/);
  // onApply.
  assert.match(src, /onApply/);
  // Keyboard.
  assert.match(src, /useInput/);
  assert.match(src, /key\.return/);
  assert.match(src, /key\.leftArrow/);
  assert.match(src, /key\.rightArrow/);
  // 1/2/3 quick-select.
  assert.match(src, /input === "1"/);
  assert.match(src, /input === "2"/);
  assert.match(src, /input === "3"/);
  // compact prop for the GrantsManager integration.
  assert.match(src, /compact\?/);
});

// ----- 5. tsc: PresetSelector.tsx compiles cleanly ---------------------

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
