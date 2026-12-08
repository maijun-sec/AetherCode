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

// T-7-14-extra (Phase 7) -- the published matrix is a SET.
//
// ## WHAT THIS FILE PINS NOW
//
// This file used to test the TUI's own option list: that options 3/4
// were session scope, 5/6 project, 7/8 user, that the eight standard
// hotkeys were distinct, and that `buildOptions` was deterministic.
//
// All of that is the daemon's business now.  What is LEFT on the client
// side -- and what this file pins -- is the one thing a client can get
// wrong about a set it was handed:
//
//   1. a set with a HOLE in it is not the daemon's set.  Two answers on
//      one hotkey leave the second unreachable; a matrix that is present
//      but unreadable must be treated as ABSENT, not as a shorter list;
//   2. the ORDER is the daemon's.  The hotkey a user presses has to
//      point at the answer the daemon meant, so the client must not sort
//      or re-rank;
//   3. the card shows EXACTLY the published answers -- never a merge with
//      the client's own legacy list.  A merge would show eighteen
//      answers for a ten-answer matrix, and the extra eight are ones
//      the daemon never published.
//
// ★ WHY "EITHER/OR" MATTERS ★ a client that shows the published matrix
// AND its legacy list would offer every answer twice, with two
// different keys for the same meaning.  The user would press one and
// get the other.

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, "..", "..");

/** Load a REAL module out of `src/` (the gate must not re-implement it). */
const loadTs = async (name) => {
  const { build } = await import("esbuild");
  const { mkdtempSync, rmSync } = await import("node:fs");
  const { tmpdir } = await import("node:os");
  const dir = mkdtempSync(join(tmpdir(), `t7-14x-${name}-`));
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

/** A ten-answer matrix, as the daemon publishes it. */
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

// ----- 1. The set has no holes ----------------------------------------

test("T-7-14: TWO answers on one hotkey make the whole matrix unreadable", () => {
  // ★ THE HOLE ★ the hotkey is how the user PICKS an answer, so two
  // answers sharing one leaves the second unreachable — a key that looks
  // alive and is dead.  The daemon never publishes such a matrix, and a
  // client that accepted one would offer an answer nobody can pick.
  const clash = MATRIX.map((o) => (o.index === 7 ? { ...o, hotkey: "p" } : o));
  assert.equal(
    options.readPermissionOptions({ options: clash }),
    undefined,
    "a matrix with two answers on one key must read as ABSENT, not as a " +
      "shorter list — half of it is not the daemon's set",
  );
});

test("T-7-14: the ten published answers read back WHOLE, with their scopes", () => {
  const got = options.readPermissionOptions({ options: MATRIX });
  assert.equal(got.length, 10);
  // the scopes the daemon assigned, unchanged
  assert.deepEqual(
    got.map((o) => o.scope),
    [
      "session",
      "session",
      "session",
      "session",
      "project",
      "project",
      "user",
      "user",
      "project",
      "project",
    ],
    "the client must not re-scope the daemon's answers",
  );
  assert.deepEqual(
    got.map((o) => o.decision),
    ["allow", "deny", "allow", "deny", "allow", "deny", "allow", "deny", "allow", "deny"],
    "the client must not re-decide the daemon's answers",
  );
});

// ----- 2. The ORDER is the daemon's ------------------------------------

test("T-7-14: the client preserves the daemon's ORDER", () => {
  // The hotkey a user presses has to point at the answer the daemon
  // meant.  Sorting the matrix by index would silently re-pair the
  // labels with the keys.
  const got = options.readPermissionOptions({ options: MATRIX });
  assert.deepEqual(
    got.map((o) => o.index),
    [1, 2, 3, 4, 5, 6, 7, 8, 9, 10],
    "the client must not re-order the published matrix",
  );
  // and a matrix published in ANOTHER order stays in that order
  const shuffled = [MATRIX[4], MATRIX[0], MATRIX[9], MATRIX[2]];
  const gotShuffled = options.readPermissionOptions({ options: shuffled });
  assert.deepEqual(
    gotShuffled.map((o) => o.index),
    [5, 1, 10, 3],
    "the client's order must be the daemon's order, not the client's idea of it",
  );
});

// ----- 3. The card shows EXACTLY the published answers ------------------

test("T-7-14: the card shows the published answers INSTEAD OF the legacy list", () => {
  // ★ EITHER/OR, NEVER BOTH ★ a merge would show eighteen answers for
  // a ten-answer matrix, and the extra eight are ones the daemon never
  // published.  Two keys for the same meaning is worse than one key
  // that is missing.
  const card = readFileSync(join(root, "src", "components", "Scrollback.tsx"), "utf-8");
  assert.match(
    card,
    /published\s*\?\s*\(/,
    "the card must render the published matrix through a branch, not add to it",
  );
  assert.match(card, /published\.map\(/, "the card renders the published answers one by one");
  // the legacy list is the ELSE branch — the fallback for a daemon that
  // publishes no matrix
  assert.match(card, /\)\s*:\s*\(/, "the legacy list must be the fallback branch");
  const hint = card.indexOf("permissionOptionLine(ask.options)");
  assert.ok(hint > 0, "the collapsed card must show the published key hint");
});
