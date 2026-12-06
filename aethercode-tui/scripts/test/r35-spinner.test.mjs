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

// R35: per-category spinner + line mode per-category icon/colour.
//
// We test:
//   1. Ink TUI's ToolCard maps each ToolCategory to a distinct spinner type
//   2. line mode's tool_use_start + tool_result use per-category icon + colour
//   3. Source code: ToolCard uses Spinner with CATEGORY_SPINNER
//   4. line.ts: categorizeLine + CAT_ICON + CAT_COLOR are present
//   5. Build smoke test (bundle compiles)

import { test } from "node:test";
import assert from "node:assert/strict";
import { existsSync, readFileSync } from "node:fs";
import { spawnSync } from "node:child_process";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, "..", "..");

// ----- 1-4. Source code assertions -----------------------------------

test("R35: ToolCard.tsx has CATEGORY_SPINNER with all 6 categories", () => {
  const tc = readFileSync(join(root, "src", "components", "ToolCard.tsx"), "utf-8");
  // The type comes from cli-spinners' SpinnerName, not the Spinner component.
  assert.match(tc, /const CATEGORY_SPINNER: Record<ToolCategory, SpinnerName>/);
  assert.match(tc, /import type \{ SpinnerName \} from "cli-spinners"/);
  for (const c of ["read", "write", "search", "run", "agent", "other"]) {
    assert.match(tc, new RegExp(`\\b${c}:\\s*"`), `missing CATEGORY_SPINNER entry for ${c}`);
  }
});

test("R35: ToolCard uses Spinner with CATEGORY_SPINNER[cat] in 3 places", () => {
  const tc = readFileSync(join(root, "src", "components", "ToolCard.tsx"), "utf-8");
  const matches = tc.match(/<Spinner type=\{CATEGORY_SPINNER\[cat\]\} \/>/g) || [];
  assert.ok(matches.length >= 3, `expected >=3 Spinner usages, got ${matches.length}`);
});

test("R35: line.ts has categorizeLine + CAT_ICON + CAT_COLOR", () => {
  const line = readFileSync(join(root, "src", "line.ts"), "utf-8");
  assert.match(line, /function categorizeLine/);
  assert.match(line, /const CAT_ICON: Record<LineCategory/);
  assert.match(line, /const CAT_COLOR: Record<LineCategory/);
  // All 6 categories in CAT_ICON.
  for (const c of ["read", "write", "search", "run", "agent", "other"]) {
    assert.match(line, new RegExp(`\\b${c}:\\s*"`), `missing CAT_ICON entry for ${c}`);
  }
});

// ★ THE PIN NAMES THE FUNCTION, NOT A LOCAL VARIABLE ★ the two pins
// below used to look for `categorizeLine(currentTool)` and for a
// `resultIcon` variable. A later refactor renamed the local to `t.name`
// and inlined the ✓/✗ mark — the BEHAVIOUR never changed, but the pins
// turned red. ⇒ ★ a pin on a NAME turns red when the name changes,
// while the thing it protects is still there ⇒ pin the RESPONSIBILITY
// (which function draws this line) and the BEHAVIOUR (what it draws),
// not the spelling of a local.
function functionBody(src, header) {
  const i = src.indexOf(header);
  assert.ok(i >= 0, `${header} is not in the source any more`);
  const body = src.slice(i);
  const end = body.indexOf("\n}\n");
  return end > 0 ? body.slice(0, end) : body;
}

test("R35: line.ts uses categorizeLine in tool_use_start", () => {
  const line = readFileSync(join(root, "src", "line.ts"), "utf-8");
  // The line that STARTS a tool carries that tool's category icon and
  // colour ⇒ pin the function that draws it, not a local's name.
  const fn = functionBody(line, "function toolStartLine");
  assert.match(fn, /categorizeLine\(/);
  assert.match(fn, /CAT_ICON\[cat\]/);
  assert.match(fn, /CAT_COLOR\[cat\]/);
});

test("R35: line.ts tool_result line uses CAT_ICON + resultIcon", () => {
  const line = readFileSync(join(root, "src", "line.ts"), "utf-8");
  // The completion line keeps the category icon so the user can match
  // start vs end ⇒ again, pin the function that draws it.
  const fn = functionBody(line, "function toolDoneLine");
  assert.match(fn, /categorizeLine\(/);
  assert.match(fn, /CAT_ICON\[cat\]/);
  // The ✓ / ✗ mark for ok / error (it used to be a `resultIcon` local).
  assert.match(fn, /isErr \? "\\u2717" : "\\u2713"/);
});

// ----- 5. Compile + bundle check -------------------------------------

test("R35: dist/ac-tui.js is fresh and includes CATEGORY_SPINNER", () => {
  const dist = join(root, "dist", "ac-tui.js");
  assert.ok(existsSync(dist), "dist/ac-tui.js missing");
  const content = readFileSync(dist, "utf-8");
  // The bundle should have the per-category spinner types referenced.
  // ink-spinner has known types like "dots", "triangle", "arc", "star".
  // We just check that "triangle" appears (it's a R35 specific pick).
  assert.ok(
    content.includes("triangle") || content.includes("CATEGORY_SPINNER"),
    "bundle doesn't include R35 per-category spinner code",
  );
});

test("R35: TypeScript compile of the TUI source is clean", () => {
  const tscBin = join(
    root,
    "node_modules",
    ".bin",
    process.platform === "win32" ? "tsc.cmd" : "tsc",
  );
  const tmp = join(root, "tmp-r35-tsc");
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
  const sources = [
    "Pill.tsx",
    "Header.tsx",
    "StatusBar.tsx",
    "InputBox.tsx",
    "Scrollback.tsx",
    "HelpOverlay.tsx",
    "PermissionModal.tsx",
    "Markdown.tsx",
    "PlanList.tsx",
    "ToolCard.tsx",
    "Welcome.tsx",
  ].map((f) => '"' + join(root, "src", "components", f) + '"');
  const r = spawnSync(`"${tscBin}"`, [...tscArgs, ...sources], {
    encoding: "utf-8",
    shell: true,
  });
  if (r.status !== 0) {
    console.error("tsc failed:\n" + r.stdout + "\n" + r.stderr);
  }
  assert.equal(r.status, 0, "tsc compile failed for R35 components");
});
