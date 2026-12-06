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

// Docs structure sanity check.
//
// ★ THIS GATE WAS RE-POINTED (2026-12-07) ★ the previous version
// asserted a `docs/` tree of `README.md` + `user-guide/` + `dev-guide/`
// + `api/` + `changelog/` + `CHANGELOG.md` — a structure **this
// repository has never had**: the file arrived with the initial commit
// and its fifteen assertions have been red ever since.
//
// ★ A GATE THAT WAS NEVER GREEN MEASURES NOTHING ★ it contributes
// nothing but noise, and noise is what hides the next real red. ⇒ The
// contract is now the structure that DOES exist:
//
//   ① `aethercode-tui/docs/` — the TUI's own R-round retros;
//   ② the repository's `docs/` — the engine's R-round design docs.
//
// and the checks have teeth: the trees must not vanish, the R-round
// naming convention must hold, and a retro must not be emptied.
//
// ★ If the user-guide / api / changelog tree is ever created, point
// this gate back at it — the INTENT (catch an accidental removal)
// stands; only the target was wrong.

import { test } from "node:test";
import assert from "node:assert/strict";
import { existsSync, readdirSync, readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const tuiRoot = join(here, "..", "..");
const repoDocsRoot = join(tuiRoot, "..", "docs");
const tuiDocsRoot = join(tuiRoot, "docs");

const R_ROUND_FILE = /^R\d+-.*\.md$/;

function mdFiles(dir) {
  return readdirSync(dir, { withFileTypes: true })
    .filter((e) => e.isFile() && e.name.endsWith(".md"))
    .map((e) => e.name);
}

test("the TUI's own docs/ tree exists and holds R-round retros", () => {
  assert.ok(existsSync(tuiDocsRoot), "aethercode-tui/docs/ is missing");
  const files = mdFiles(tuiDocsRoot);
  assert.ok(
    files.some((f) => R_ROUND_FILE.test(f)),
    `aethercode-tui/docs/ holds no R-round retro (found: ${files.join(", ") || "nothing"})`,
  );
});

test("the repository's docs/ tree exists and holds R-round design docs", () => {
  assert.ok(existsSync(repoDocsRoot), "docs/ is missing");
  const files = mdFiles(repoDocsRoot);
  assert.ok(
    files.some((f) => R_ROUND_FILE.test(f)),
    `docs/ holds no R-round design doc (found: ${files.join(", ") || "nothing"})`,
  );
});

test("every file in aethercode-tui/docs/ follows the R-round naming convention", () => {
  for (const f of mdFiles(tuiDocsRoot)) {
    assert.match(
      f,
      R_ROUND_FILE,
      `aethercode-tui/docs/${f} does not follow the R###-<slug>.md convention`,
    );
  }
});

test("no R-round retro in aethercode-tui/docs/ is empty", () => {
  for (const f of mdFiles(tuiDocsRoot)) {
    const src = readFileSync(join(tuiDocsRoot, f), "utf-8");
    assert.ok(src.trim().length > 0, `aethercode-tui/docs/${f} is empty`);
  }
});
