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

// R169-b (Phase 5 R3): pure-function tests for the new component helpers.
//
// We use `node --test` with a runtime compile of just the helper files
// (no React/Ink deps needed for these pure functions). The helpers are:
//   - makeStatValidator  (CwdSwitcher.tsx)
//
// R450: the other four helpers (formatAgentLabel, formatEffortLabel,
// formatThemeLabel, filterThemes) were deleted.  They produced ONE flat
// string, while the components render the markers as separate styled
// <Text> nodes -- so the suite was asserting a label grammar the product
// never printed.
//
// The tests are runtime assertions, not source-code grep, so we get
// real coverage of the validator's edge cases.

import { test } from "node:test";
import assert from "node:assert/strict";
import { existsSync, mkdirSync, writeFileSync } from "node:fs";
import { spawnSync } from "node:child_process";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { compileShim, importCompiled } from "./shim-compile.mjs";

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, "..", "..");

// ----- Compile the helpers to plain ESM -----------------------------
// R388d: the shim is compiled in a TEMP MIRROR of `src/`, not
// in the checked-in tree. See `./shim-compile.mjs` — fifteen gates
// used to overwrite a TRACKED source file with a generated one-liner
// and never restored it, so every run of this suite silently
// stripped the licence header from it.
const shimRel = ["components", "_r169_helpers.ts"];
const shim = [`export { makeStatValidator } from "./CwdSwitcher.js";`, ""].join("\n");
const compiledShim = compileShim({
  root,
  tmp: join(root, "tmp-r169b-tsc"),
  shimRel: shimRel.join("/"),
  body: shim,
  extraArgs: [],
});
const helpers = await importCompiled(compiledShim);

const { makeStatValidator } = helpers;

// ----- 1. makeStatValidator ---------------------------------------

test("R169-b: makeStatValidator — empty path", () => {
  const v = makeStatValidator(() => null);
  const r = v("");
  assert.equal(r.ok, false);
  assert.equal(r.kind, "empty");
});

test("R169-b: makeStatValidator — non-absolute path", () => {
  const v = makeStatValidator(() => null);
  const r = v("relative/dir");
  assert.equal(r.ok, false);
  assert.equal(r.kind, "not-absolute");
});

test("R169-b: makeStatValidator — path does not exist", () => {
  const v = makeStatValidator(() => null);
  const r = v("/no/such/dir");
  assert.equal(r.ok, false);
  assert.equal(r.kind, "not-found");
});

test("R169-b: makeStatValidator — path is a file, not a directory", () => {
  const v = makeStatValidator(() => ({ isDirectory: () => false, isFile: () => true }));
  const r = v("/etc/hosts");
  assert.equal(r.ok, false);
  assert.equal(r.kind, "not-directory");
});

test("R169-b: makeStatValidator — happy path", () => {
  const v = makeStatValidator(() => ({ isDirectory: () => true, isFile: () => false }));
  const r = v("/work");
  assert.equal(r.ok, true);
  assert.equal(r.kind, undefined);
});

test("R169-b: makeStatValidator — Windows absolute path", () => {
  const v = makeStatValidator(() => ({ isDirectory: () => true, isFile: () => false }));
  const r = v("C:\\work");
  assert.equal(r.ok, true);
});

test("R169-b: makeStatValidator — Windows relative path rejected", () => {
  const v = makeStatValidator(() => null);
  const r = v("work\\proj");
  assert.equal(r.ok, false);
  assert.equal(r.kind, "not-absolute");
});

// ----- Cleanup -----------------------------------------------
// Remove the temporary shim file so it doesn't ship in the src tree.
import { unlinkSync } from "node:fs";
try {
  unlinkSync(shimPath);
} catch {
  /* ignore */
}
