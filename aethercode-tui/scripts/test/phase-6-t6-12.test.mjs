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

// T-6-12 / spec.md §10 / design.md §5.1: the TUI's ModelSelector.
//
// R458 rewrote this gate.  It used to assert that the component exported
// a HAND-WRITTEN catalog (`MODELS`) with `contextWindow` / `priceIn` /
// `priceOut` / `priceCached` and a `ModelCapabilities` bag -- i.e. it
// pinned the SECOND COPY of a list the daemon already publishes over
// `model/list`.  A gate that pins a second copy is a gate that keeps the
// copy alive.
//
// Now the gate asserts the opposite: there is NO built-in catalog, the
// rows are the daemon's own, and the badges are things the daemon says.
//
// 5 tests:
//   1. file exists + exports the picker + the pure helpers (and NOT the
//      hand-written catalog)
//   2. pure: the reader turns the daemon's ANSWER into rows; the price
//      conversion is the one the wire implies
//   3. pure: groupModelsByProvider sorts and groups
//   4. source: no hand-written catalog in the component; the keyboard is
//      bound; the badges come from the daemon's fields
//   5. tsc: ModelSelector.tsx compiles cleanly

import { test } from "node:test";
import assert from "node:assert/strict";
import { existsSync, readFileSync } from "node:fs";
import { spawnSync } from "node:child_process";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { compileShim, importCompiled } from "./shim-compile.mjs";

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, "..", "..");

// ----- 1. File exists + public API -------------------------------------

test("T-6-12: ModelSelector.tsx exports the picker + pure helpers, and NO built-in catalog", () => {
  const path = join(root, "src", "components", "models", "ModelSelector.tsx");
  assert.ok(existsSync(path), `expected ${path}`);
  const src = readFileSync(path, "utf-8");
  assert.match(src, /export const ModelSelector/);
  assert.match(src, /export default ModelSelector/);
  // Pure-helper exports.
  assert.match(src, /export function groupModelsByProvider/);
  assert.match(src, /export function formatPrice/);
  assert.match(src, /export function formatContext/);
  assert.match(src, /export function formatMaxOutput/);
  assert.match(src, /export function badgesFor/);
  // R458: the hand-written catalog is GONE, and so is the client-shaped
  // row type it needed.  A second copy of a list the daemon owns is a
  // second vocabulary.
  assert.doesNotMatch(src, /export const MODELS/);
  assert.doesNotMatch(src, /export interface ModelProfile/);
  assert.doesNotMatch(src, /export interface ModelCapabilities/);
  // The tier was GUESSED from the model name -- another invented field.
  assert.doesNotMatch(src, /export function deriveTier/);
  // The rows are the daemon's.
  assert.match(src, /from "\.\.\/\.\.\/modelRows\.js"/);
});

// ----- 2. Pure: the reader + the formatters -----------------------------

// R388d: the shim is compiled in a TEMP MIRROR of `src/`, not
// in the checked-in tree. See `./shim-compile.mjs` -- fifteen gates
// used to overwrite a TRACKED source file with a generated one-liner
// and never restored it, so every run of this suite silently
// stripped the licence header from it.
const tmp = join(root, "tmp-t6-12-tsc");
const shimRel = ["components", "models", "_t6_12_helpers.ts"];
const shim = [
  `export {`,
  `  groupModelsByProvider,`,
  `  formatPrice,`,
  `  formatContext,`,
  `  formatMaxOutput,`,
  `  badgesFor,`,
  `} from "./ModelSelector.js";`,
  `export { readModelRows, currentModelName, pricePerMillion } from "../../modelRows.js";`,
  "",
].join("\n");
const compiledShim = compileShim({
  root,
  tmp: join(root, "tmp-t6-12-tsc"),
  shimRel: shimRel.join("/"),
  body: shim,
  extraArgs: [],
});
const helpers = await importCompiled(compiledShim);
// R388d: the SECOND compile -- the REAL component, read-only. It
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

const {
  groupModelsByProvider,
  formatPrice,
  formatContext,
  formatMaxOutput,
  badgesFor,
  readModelRows,
  currentModelName,
  pricePerMillion,
} = helpers;

/**
 * The daemon's REAL answer shape -- `AetherCodeMethods.listAvailableModels`.
 * The prices are dollars per 1K tokens, which is the unit the wire uses.
 */
const daemonAnswer = {
  ok: true,
  models: [
    {
      id: "glm-4.6",
      name: "glm-4.6",
      provider: "glm",
      apiKeyEnv: "GLM_API_KEY",
      hasApiKey: true,
      inputPer1k: 0.0007,
      outputPer1k: 0.0021,
      context: 128000,
      maxOutput: 128000,
      default: true,
      compact: { contextWindow: 128000, compactAt: 115000, preserveTail: 4, strategy: "summary8" },
    },
    {
      id: "glm-4.6-air",
      name: "glm-4.6-air",
      provider: "glm",
      apiKeyEnv: "GLM_API_KEY",
      hasApiKey: false,
      inputPer1k: 0.0002,
      outputPer1k: 0.0006,
      context: 64000,
      maxOutput: 32000,
      default: false,
    },
  ],
  providers: [{ name: "glm", apiKeyEnv: "GLM_API_KEY", hasApiKey: true, defaultModel: "glm-4.6" }],
  currentProvider: "glm",
  currentModel: "glm-4.6-air",
  currentVariant: "medium",
};

test("T-6-12: the reader turns the daemon's ANSWER into rows, in the daemon's words", () => {
  const rows = readModelRows(daemonAnswer);
  assert.equal(rows.length, 2);
  assert.equal(rows[0].name, "glm-4.6");
  assert.equal(rows[0].provider, "glm");
  assert.equal(rows[0].context, 128000, "the wire says `context`, not `contextWindow`");
  assert.equal(rows[0].maxOutput, 128000);
  assert.equal(rows[0].inputPer1k, 0.0007, "the wire says `inputPer1k`, not `priceIn`");
  assert.equal(rows[0].default, true);
  assert.equal(rows[0].hasApiKey, true);
  assert.equal(rows[0].compact?.compactAt, 115000);
  // The current model is the daemon's `currentModel` -- not a name the
  // TUI remembered.
  assert.equal(currentModelName(daemonAnswer), "glm-4.6-air");
  // An answer with no rows yields an empty list, never a crash.
  assert.deepEqual(readModelRows({ ok: true, models: [] }), []);
  assert.deepEqual(readModelRows(null), []);
});

test("T-6-12: the price conversion is the one the wire implies (per 1K -> per M)", () => {
  assert.equal(pricePerMillion(0.0007), 0.7);
  assert.equal(pricePerMillion(0.0021), 2.1);
  assert.equal(pricePerMillion(0), 0);
  // formatPrice
  assert.equal(formatPrice(0), "-");
  assert.equal(formatPrice(-1), "-");
  assert.equal(formatPrice(0.5), "$0.50");
  assert.equal(formatPrice(3), "$3.0");
  assert.equal(formatPrice(75), "$75");
  // formatContext
  assert.equal(formatContext(200_000), "200k");
  assert.equal(formatContext(1_000_000), "1.0M");
  assert.equal(formatContext(0), "-");
  // formatMaxOutput
  assert.equal(formatMaxOutput(8_192), "8k");
  assert.equal(formatMaxOutput(16_384), "16k");
});

test("T-6-12: the badges are things the DAEMON says", () => {
  const rows = readModelRows(daemonAnswer);
  // The provider's default model; it has a key, and the daemon says where
  // it compacts.
  assert.deepEqual(badgesFor(rows[0]), ["default", "compact@115k"]);
  // No key -- the daemon says so.
  assert.deepEqual(badgesFor(rows[1]), ["no key"]);
  // The daemon publishes no capabilities, so there is no "vision" badge.
  const badges = badgesFor(rows[0]).join(" ");
  assert.doesNotMatch(badges, /vision|tools|json|reasoning/);
});

// ----- 3. Pure: groupModelsByProvider -----------------------------------

test("T-6-12: groupModelsByProvider sorts by provider and by name within", () => {
  const rows = readModelRows(daemonAnswer);
  const grouped = groupModelsByProvider(rows);
  const providers = grouped.map((g) => g.provider);
  const sorted = [...providers].sort();
  assert.deepEqual(providers, sorted);
  for (const g of grouped) {
    const names = g.items.map((m) => m.name);
    assert.deepEqual(names, [...names].sort());
  }
  const total = grouped.reduce((s, g) => s + g.items.length, 0);
  assert.equal(total, rows.length);
});

// ----- 4. Source: ModelSelector wiring ----------------------------------

test("T-6-12: ModelSelector.tsx has NO hand-written catalog, binds the keys, shows daemon fields", () => {
  const src = readFileSync(join(root, "src", "components", "models", "ModelSelector.tsx"), "utf-8");
  // Grouping.
  assert.match(src, /groupModelsByProvider/);
  // Keyboard.
  assert.match(src, /useInput/);
  assert.match(src, /key\.upArrow/);
  assert.match(src, /key\.downArrow/);
  assert.match(src, /key\.return/);
  assert.match(src, /key\.escape/);
  // onSelect + onCancel callbacks.
  assert.match(src, /onSelect/);
  assert.match(src, /onCancel/);
  // ★ NO hand-written catalog ★ a model name typed into the component is
  // a row the daemon may not have.  The gate looks for the SHAPE of
  // such a list (a named array of model records), not for one model id.
  assert.doesNotMatch(src, /export const \w*MODELS\w*\s*:/);
  assert.doesNotMatch(src, /contextWindow\s*:/);
  assert.doesNotMatch(src, /priceIn\s*:/);
  assert.doesNotMatch(src, /priceOut\s*:/);
  assert.doesNotMatch(src, /priceCached\s*:/);
  // The badges read the daemon's fields.
  assert.match(src, /model\.default/);
  assert.match(src, /model\.hasApiKey/);
  // The prices go through the ONE conversion.
  assert.match(src, /pricePerMillion/);
  // The current marker.
  assert.match(src, /\[current\]/);
});

// ----- 5. tsc: ModelSelector.tsx compiles cleanly ---------------------

test("T-6-12: TypeScript compile of ModelSelector.tsx is clean", () => {
  const r = spawnSync(
    `"${tscBin}"`,
    [...tscArgs, '"' + join(root, "src", "components", "models", "ModelSelector.tsx") + '"'],
    { encoding: "utf-8", shell: true },
  );
  if (r.status !== 0) {
    console.error("tsc failed:\n" + r.stdout + "\n" + r.stderr);
  }
  assert.equal(r.status, 0, "tsc compile failed for T-6-12 ModelSelector");
});
