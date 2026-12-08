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

// R477 -- the CONSENT MATRIX the daemon publishes.
//
// The daemon has carried a ten-option consent matrix since T-250..T-255
// and it had NO production caller: the TUI kept its own key map
// (`DECISION_KEYS`) and the desktop kept its own list of labels -- two
// copies of one fact, and they had already drifted (the TUI had no
// scope-aware DENY and no wildcard pair at all).
//
// Now the daemon publishes the answers (`options` in the
// `permission_request` payload) and the client renders THEM. This gate
// pins the pure part (the reader, the hotkey lookup, the key hint) plus
// the wiring (the ask carries the matrix, the card renders it, the
// answer carries the scope) and the deletions (the three consent
// components nobody could open are gone).

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync, existsSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, "..", "..");
const read = (rel) => readFileSync(join(root, rel), "utf8");

/** Load a REAL module out of `src/` (the gate must not re-implement it). */
const loadTs = async (name) => {
  const { build } = await import("esbuild");
  const { mkdtempSync, rmSync } = await import("node:fs");
  const { tmpdir } = await import("node:os");
  const dir = mkdtempSync(join(tmpdir(), `r477-${name}-`));
  const outfile = join(dir, `${name}.mjs`);
  try {
    await build({
      entryPoints: [join(root, "src", `${name}.ts`)],
      bundle: true,
      outfile,
      platform: "node",
      format: "esm",
      loader: { ".ts": "ts" },
    });
    return await import(pathToFileURL(outfile).href);
  } finally {
    try {
      rmSync(outfile, { force: true });
    } catch {
      /* best effort */
    }
  }
};

const options = await loadTs("permissionOptions");
const comment = await loadTs("permissionComment");

/** The ten options, as the daemon publishes them. */
const MATRIX = [
  {
    index: 1,
    kind: "once",
    label: "Allow (this once)",
    hotkey: "a",
    scope: "session",
    decision: "allow",
    wildcardSubCategory: null,
  },
  {
    index: 2,
    kind: "once",
    label: "Deny (this once)",
    hotkey: "d",
    scope: "session",
    decision: "deny",
    wildcardSubCategory: null,
  },
  {
    index: 3,
    kind: "standard",
    label: "Allow for the rest of this session",
    hotkey: "A",
    scope: "session",
    decision: "allow",
    wildcardSubCategory: null,
  },
  {
    index: 4,
    kind: "standard",
    label: "Deny for the rest of this session",
    hotkey: "D",
    scope: "session",
    decision: "deny",
    wildcardSubCategory: null,
  },
  {
    index: 5,
    kind: "standard",
    label: "Allow for this project, future sessions",
    hotkey: "p",
    scope: "project",
    decision: "allow",
    wildcardSubCategory: null,
  },
  {
    index: 6,
    kind: "standard",
    label: "Deny for this project, future sessions",
    hotkey: "P",
    scope: "project",
    decision: "deny",
    wildcardSubCategory: null,
  },
  {
    index: 7,
    kind: "standard",
    label: "Allow for me, in all projects",
    hotkey: "u",
    scope: "user",
    decision: "allow",
    wildcardSubCategory: null,
  },
  {
    index: 8,
    kind: "standard",
    label: "Deny for me, in all projects",
    hotkey: "U",
    scope: "user",
    decision: "deny",
    wildcardSubCategory: null,
  },
  {
    index: 9,
    kind: "wildcard",
    label: "Allow all shell.package_install (this project)",
    hotkey: "w",
    scope: "project",
    decision: "allow",
    wildcardSubCategory: "shell.package_install",
  },
  {
    index: 10,
    kind: "wildcard",
    label: "Deny all shell.package_install (this project)",
    hotkey: "W",
    scope: "project",
    decision: "deny",
    wildcardSubCategory: "shell.package_install",
  },
];

/* ================================================================== *
 * The reader.
 * ================================================================== */

test("R477: the published matrix is read off the wire", () => {
  const got = options.readPermissionOptions({ options: MATRIX });
  assert.equal(got.length, 10);
  assert.equal(got[0].kind, "once");
  assert.equal(got[8].wildcardSubCategory, "shell.package_install");
});

test("R477: an ABSENT matrix is undefined -- the card falls back", () => {
  assert.equal(options.readPermissionOptions({}), undefined);
  assert.equal(options.readPermissionOptions({ options: "nope" }), undefined);
  assert.equal(options.readPermissionOptions(null), undefined);
});

test("R477: ONE malformed entry makes the WHOLE matrix unreadable", () => {
  // The answers are a SET: a set with a hole in it is not the
  // daemon's set, and rendering half of it would offer the user
  // answers the daemon never published.
  const broken = MATRIX.map((o) => (o.index === 5 ? { ...o, scope: "forever" } : o));
  assert.equal(options.readPermissionOptions({ options: broken }), undefined);
  const noIndex = MATRIX.map((o) => (o.index === 5 ? { ...o, index: "5" } : o));
  assert.equal(options.readPermissionOptions({ options: noIndex }), undefined);
});

/* ================================================================== *
 * The hotkeys are the daemon's.
 * ================================================================== */

test("R477: the hotkey lookup uses the daemon's hotkeys", () => {
  const got = options.readPermissionOptions({ options: MATRIX });
  assert.equal(options.findOptionByHotkey(got, "w").index, 9);
  assert.equal(options.findOptionByHotkey(got, "W").index, 10);
  // the scope-aware DENY the TUI never had
  assert.equal(options.findOptionByHotkey(got, "P").decision, "deny");
  assert.equal(options.findOptionByHotkey(got, "P").scope, "project");
  assert.equal(options.findOptionByHotkey(got, "U").decision, "deny");
  assert.equal(options.findOptionByHotkey(got, "U").scope, "user");
  assert.equal(options.findOptionByHotkey(got, "q"), undefined);
  assert.equal(options.findOptionByHotkey(undefined, "w"), undefined);
});

test("R477: the key hint is a VIEW of the published answers", () => {
  const got = options.readPermissionOptions({ options: MATRIX });
  const line = options.permissionOptionLine(got);
  assert.ok(line.includes("w=allow all shell.package_install"));
  assert.ok(line.includes("P=deny for this project"));
  assert.equal(options.permissionOptionLine(undefined), null);
});

/* ================================================================== *
 * The answer carries its scope.
 * ================================================================== */

test("R477: the scope travels with the answer", () => {
  // Before R477 `permissionResponseParams` ACCEPTED a scope and never
  // put it on the wire -- so the "from now on" half of the answer
  // never reached the runtime.
  const params = comment.permissionResponseParams(
    "perm-1",
    "always_allow",
    "project",
    undefined,
    "TUI",
  );
  assert.equal(params.scope, "project");
  assert.equal(params.requestId, "perm-1");
});

test("R477: the index of the published answer travels too", () => {
  const params = comment.permissionResponseParams(
    "perm-1",
    "deny",
    undefined,
    undefined,
    "TUI",
    undefined,
    undefined,
    10,
  );
  assert.equal(params.optionIndex, 10);
  // ... and an answer with neither carries neither (a daemon that
  // predates R477 sees byte-identical params).
  const plain = comment.permissionResponseParams("perm-1", "deny", undefined, undefined, "TUI");
  assert.equal("scope" in plain, false);
  assert.equal("optionIndex" in plain, false);
});

/* ================================================================== *
 * The wiring.
 * ================================================================== */

test("R477: the ask carries the published matrix", () => {
  const tui = read("src/tui.tsx");
  assert.match(tui, /readPermissionOptions/);
  assert.match(tui, /findOptionByHotkey/);
  assert.match(tui, /options,/);
});

test("R477: the card renders the published answers", () => {
  const scrollback = read("src/components/Scrollback.tsx");
  assert.match(scrollback, /permissionOptionLabel/);
  assert.match(scrollback, /permissionOptionLine/);
  assert.match(scrollback, /ask\.options/);
});

test("R477: the three consent components nobody could open are GONE", () => {
  for (const rel of [
    join("src", "components", "ConsentPrompt.tsx"),
    join("src", "components", "PermissionModal.tsx"),
    join("src", "components", "consent", "ConsentModal.tsx"),
  ]) {
    assert.equal(existsSync(join(root, rel)), false, `${rel} is back`);
  }
});
