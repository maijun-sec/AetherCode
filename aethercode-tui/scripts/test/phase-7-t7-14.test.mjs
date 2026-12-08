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

// T-7-14 (Phase 7) -- the WILDCARD PAIR is the daemon's.
//
// ## WHAT THIS FILE PINS NOW
//
// This file used to test the TUI's own `buildOptions`: a shell command
// produced ten options, a non-shell category produced eight, and the
// wildcard pair (options 9/10) appeared only for `shell.command.*`.
//
// That was a SECOND COPY of the daemon's matrix -- and it had drifted:
// the TUI's copy understood ONE category vocabulary (`shell.command.*`),
// while the daemon's categorizer knows many.  A client that decides for
// itself which categories deserve a wildcard pair would show a pair the
// daemon never published, and hide a pair it did.
//
// R477 moved the matrix to the daemon: it publishes the answers, the
// client renders them.  So the invariant now lives in two places:
//
//   - the daemon decides WHICH categories get a wildcard pair, and what
//     the pair's SUBJECT is (`ConsentOptionMatrix`, Java -- pinned by
//     `ConsentOptionMatrixTest` and `ConsentMatrixR477Test`);
//   - the client shows the subject the daemon published, whatever it is.
//
// THAT is what this file pins.  The interesting part is the SECOND half:
// a client that special-cased `shell.command.*` would still pass the
// old tests and still be wrong.

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, "..", "..");

const permissionModule = join(
  root,
  "..",
  "aethercode",
  "aethercode-permission",
  "src",
  "main",
  "java",
  "org",
  "aethercode",
  "permission",
);

/** Load a REAL module out of `src/` (the gate must not re-implement it). */
const loadTs = async (name) => {
  const { build } = await import("esbuild");
  const { mkdtempSync, rmSync } = await import("node:fs");
  const { tmpdir } = await import("node:os");
  const dir = mkdtempSync(join(tmpdir(), `t7-14-${name}-`));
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

// ----- 1. The daemon decides the wildcard pair ------------------------

test("T-7-14: the WILDCARD PAIR is built by the daemon, not by the client", () => {
  const matrix = readFileSync(
    join(permissionModule, "prompt", "ConsentOptionMatrix.java"),
    "utf-8",
  );
  // the pair exists, and it is the daemon's builder that makes it
  assert.match(matrix, /OptionKind\.WILDCARD/, "the daemon must publish the wildcard pair");
  assert.match(
    matrix,
    /wildcardCategory\(/,
    "the daemon must decide which categories get the pair — a client that " +
      "decides for itself shows answers the daemon never published",
  );
  // and the pair's SUBJECT rides on the wire, named the same way the
  // client reads it
  assert.match(
    matrix,
    /m\.put\("wildcardSubCategory"/,
    "the published matrix must carry the wildcard's subject",
  );
  const client = readFileSync(join(root, "src", "permissionOptions.ts"), "utf-8");
  assert.match(client, /wildcardSubCategory/, "the client must read the published subject");
});

// ----- 2. The client shows the subject the daemon published ------------

test("T-7-14: the client shows the PUBLISHED subject, not one it recognises", () => {
  // ★ THE POINT OF THIS FILE ★ the old client knew ONE vocabulary
  // (`shell.command.*`).  The daemon's categorizer knows many, so a
  // client that only renders `shell.command.*` would print a subject
  // the daemon never published -- or none at all.
  for (const subject of [
    "shell.package_install",
    "code.python_run",
    "fs.write",
    "mcp.tool_invocation",
  ]) {
    const label = options.permissionOptionLabel({
      index: 9,
      kind: "wildcard",
      label: "Allow all " + subject,
      hotkey: "w",
      scope: "project",
      decision: "allow",
      wildcardSubCategory: subject,
    });
    assert.equal(label, "allow all " + subject, `the label must carry the published subject`);
  }
});

test("T-7-14: a STANDARD answer shows no subject — the subject is not invented", () => {
  const label = options.permissionOptionLabel({
    index: 5,
    kind: "standard",
    label: "Allow for this project, future sessions",
    hotkey: "p",
    scope: "project",
    decision: "allow",
    wildcardSubCategory: null,
  });
  assert.equal(label, "allow for this project");
  assert.equal(label.includes("shell."), false, "a standard answer must not name a category");
});

// ----- 3. The client derives no subject of its own ---------------------

test("T-7-14: the client does not DERIVE a subject from the command text", () => {
  // The old helper `deriveWildcardSubCategory` stripped a
  // `shell.command.` prefix off the tool's command text.  A client that
  // still did that would show a subject derived from a STRING, while
  // the daemon's subject comes from the CATEGORIZER -- the two are
  // different things, and the daemon's is the one that is installed.
  const src = readFileSync(join(root, "src", "permissionOptions.ts"), "utf-8");
  for (const gone of ["deriveWildcardSubCategory", "shouldShowWildcard", "buildOptions"]) {
    assert.equal(
      src.includes(gone),
      false,
      `${gone} is back in the client — the subject comes from the daemon's ` +
        "categorizer, not from a string the client splits",
    );
  }
  // and the card renders the published label rather than composing one
  const card = readFileSync(join(root, "src", "components", "Scrollback.tsx"), "utf-8");
  assert.match(card, /permissionOptionLabel\(o\)/);
});
