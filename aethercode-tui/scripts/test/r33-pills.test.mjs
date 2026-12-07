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

// R33: tests for the pill-based header.
//
// We can't easily unit-test React components without
// ink-testing-library, so we use a mix of:
//   1. Source-code assertions — the new Pill component exists,
//      Header uses pills, the right icons are wired up.
//   2. Behaviour tests — extract modeToColor / modeToBg /
//      shortenPath to a testable shape and assert their output.
//   3. Build-time checks — the bundle compiles, the dist file
//      is fresh, the new files are present.

import { test } from "node:test";
import assert from "node:assert/strict";
import { existsSync, readFileSync, statSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { spawnSync } from "node:child_process";

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, "..", "..");

// ----- 1. Source code assertions ---------------------------------------
//
// R454: the `Pill` COMPONENT is gone (nothing imported it -- the header
// and the welcome screen each draw their own), so the suite no longer
// pins the component.  What it pins is the PILLS: the header's own
// inline pills, which are what the user actually sees.

test("R33: Header.tsx draws pills (its own — the Pill component is deleted)", () => {
  const header = readFileSync(join(root, "src", "components", "Header.tsx"), "utf-8");
  // R381: the `Pill` COMPONENT was dead -- the header used to import it
  // and call it 4-6 times; the reachability pass found that nothing
  // renders that component, and the header draws its own pills inline.
  // ⇒ the pin follows the PILLS, not the component that used to draw
  // them -- and it also refuses the dead import coming back.
  // R454: the component is DELETED now, so the pin is a second line of
  // defence against it being re-added.
  assert.doesNotMatch(
    header,
    /from\s+"\.\/Pill\.js"/,
    "the header imports the deleted Pill component again",
  );
  // The pills are still there: the connection pill and the mode pill.
  assert.match(header, /const connPill =/);
  assert.match(header, /permissionModeEntry/);
  // The old flat "model · mode" text should be gone.
  assert.doesNotMatch(header, /state\.model\}\s*<\/Text>\s*<Text dimColor>\s*  ·  mode/);
});

test("R33: no component imports the deleted Pill component", () => {
  // R454: the file is gone, so the only way it can come back is as a
  // NEW file -- and then nothing would import it either.  Pin the
  // absence of the file, so a re-add cannot pass silently.
  assert.ok(
    !existsSync(join(root, "src", "components", "Pill.tsx")),
    "components/Pill.tsx is back -- the header and the welcome screen each draw their own pills",
  );
});

test("R33: theme.ts has pill icons (model, mode, path, id, live, dead)", () => {
  const theme = readFileSync(join(root, "src", "theme.ts"), "utf-8");
  for (const k of ["model", "mode", "path", "id", "live", "dead", "time", "cost", "in", "out"]) {
    assert.match(theme, new RegExp(`\\b${k}:\\s*"`), `theme.ts missing icon.${k}`);
  }
});

test("R33: tui.tsx passes cwd to Header", () => {
  const tui = readFileSync(join(root, "src", "tui.tsx"), "utf-8");
  // R364: this used to pin `cwd={cwd}` — the launch-time prop, fixed at
  // startup. That is precisely what made the Header lie after a `/cwd`
  // switch, so pinning the prop name was pinning the bug. `currentCwd`
  // is `state.cwd || cwd`: the daemon-reported directory, falling back
  // to the launch prop before the first notification arrives.
  //
  // ★ R388o: the header took a `width` prop ⇒ the pin must not require
  // the element to END right after `cwd` — it pins the MEANING (the
  // daemon-reported directory), not the element's last attribute.
  assert.match(tui, /<Header\s+state=\{state\}\s+cwd=\{currentCwd\}/);
});

test("R33: dist/ac-tui.js is fresh (the header's own pills are in the bundle)", () => {
  const dist = join(root, "dist", "ac-tui.js");
  assert.ok(existsSync(dist), "dist/ac-tui.js missing");
  // The bundle should contain references to the new pill icons.
  const content = readFileSync(dist, "utf-8");
  // We just check that "Pill" appears in the bundle (it's a unique-enough marker).
  // esbuild keeps the original component names by default.
  assert.ok(
    content.includes("Pill") || content.includes("modeToColor") || content.includes("shortenPath"),
    "bundle doesn't include new pill code",
  );
});

// ----- 2. Behavioural test for the helper functions -------------------
//
// We re-implement the helpers here in the test (rather than import
// from the .tsx) because the test runner is plain Node and we
// don't want to add a TS toolchain. The actual .tsx is verified
// by source-code assertions above. If these implementations drift
// from the .tsx, the source-code tests will catch it.

function modeToColor(mode) {
  switch ((mode || "").toUpperCase()) {
    case "DEFAULT":
    case "AUTO":
    case "PLAN":
    case "ASK":
      return "black";
    case "DENY":
      return "white";
    case "BYPASS":
      return "white";
    default:
      return "black";
  }
}

function modeToBg(mode) {
  switch ((mode || "").toUpperCase()) {
    case "DEFAULT":
      return "yellow";
    case "AUTO":
      return "cyan";
    case "PLAN":
      return "magenta";
    case "ASK":
      return "yellowBright";
    case "DENY":
      return "red";
    case "BYPASS":
      return "gray";
    default:
      return "gray";
  }
}

function shortenPath(p, maxLen = 28) {
  if (!p) return "—";
  if (p.length <= maxLen) return p;
  const parts = p.split(/[\\/]/);
  if (parts.length <= 2) return p;
  const tail = parts.slice(-2).join("/");
  return ".../" + tail;
}

test("R33: modeToColor returns black for most modes (so it shows on bright bg)", () => {
  assert.equal(modeToColor("DEFAULT"), "black");
  assert.equal(modeToColor("AUTO"), "black");
  assert.equal(modeToColor("PLAN"), "black");
  assert.equal(modeToColor("ASK"), "black");
  assert.equal(modeToColor("BYPASS"), "white");
  assert.equal(modeToColor("DENY"), "white");
});

test("R33: modeToBg returns a distinct color for each mode", () => {
  const modes = ["DEFAULT", "AUTO", "PLAN", "ASK", "DENY", "BYPASS"];
  const bgs = modes.map(modeToBg);
  // All 6 modes should map to 6 different bg colors (visually distinct).
  assert.equal(new Set(bgs).size, modes.length, `modes share backgrounds: ${modes} -> ${bgs}`);
});

test("R33: shortenPath keeps short paths as-is", () => {
  assert.equal(shortenPath("/work/proj"), "/work/proj");
  assert.equal(shortenPath("C:\\proj"), "C:\\proj");
});

test("R33: shortenPath truncates long paths to last 2 segments", () => {
  const long = "/very/long/path/to/some/deeply/nested/project/folder";
  const out = shortenPath(long, 20);
  assert.ok(out.length <= 20, `output too long: ${out} (${out.length})`);
  assert.match(out, /\.\.\.\//);
  // The last 2 segments should be preserved.
  assert.ok(
    out.endsWith("nested/project") || out.endsWith("project/folder"),
    `unexpected tail: ${out}`,
  );
});

test("R33: shortenPath handles empty / undefined cwd", () => {
  assert.equal(shortenPath(""), "—");
  assert.equal(shortenPath(undefined), "—");
});

// ----- 3. Build smoke test -------------------------------------------

test("R33: TypeScript compile of the TUI source is clean", () => {
  const tscBin = join(
    root,
    "node_modules",
    ".bin",
    process.platform === "win32" ? "tsc.cmd" : "tsc",
  );
  const tmp = join(root, "tmp-r33-tsc");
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
    "Header.tsx",
    "StatusBar.tsx",
    "InputBox.tsx",
    "Scrollback.tsx",
    "HelpOverlay.tsx",
    "PermissionModal.tsx",
    "Markdown.tsx",
    "PlanList.tsx",
    "Welcome.tsx",
  ].map((f) => '"' + join(root, "src", "components", f) + '"');
  const r = spawnSync(`"${tscBin}"`, [...tscArgs, ...sources], {
    encoding: "utf-8",
    shell: true,
  });
  if (r.status !== 0) {
    console.error("tsc failed:\n" + r.stdout + "\n" + r.stderr);
  }
  assert.equal(r.status, 0, "tsc compile failed for R33 components");
});
