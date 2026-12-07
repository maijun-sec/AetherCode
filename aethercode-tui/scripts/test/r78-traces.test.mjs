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

// R78: trace recorder (backend + TUI command).

import { test } from "node:test";
import assert from "node:assert/strict";
import { existsSync, readFileSync } from "node:fs";
import { stripComments } from "./strip-comments.mjs";
import { spawnSync } from "node:child_process";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, "..", "..");

// ----- 1. Pure test: format a traces snapshot for the TUI -----------

/** Format a traces snapshot the same way tui.tsx does. The
 *  logic is reproduced here so we can unit-test the shape of the
 *  output without spinning up a full TUI. */
function formatTraces(r) {
  const traces = Array.isArray(r?.traces) ? r.traces : [];
  const inFlight = typeof r?.inFlight === "number" ? r.inFlight : 0;
  const completed = typeof r?.completed === "number" ? r.completed : 0;
  const lines = [`traces (${traces.length} shown, ${completed} total, ${inFlight} in flight)`];
  for (const t of traces) {
    const name = String(t.name ?? "?");
    const status = String(t.status ?? "?");
    const dur = typeof t.durationMs === "number" ? t.durationMs : 0;
    const durStr = dur < 1000 ? `${dur}ms` : `${(dur / 1000).toFixed(2)}s`;
    const icon = status === "ok" ? "✓" : status === "error" ? "✗" : "·";
    lines.push(`  ${icon} ${name.padEnd(20, " ")}  ${durStr.padStart(8, " ")}  ${status}`);
  }
  if (traces.length === 0) {
    lines.push("  (no traces yet — run a query to populate)");
  }
  return lines.join("\n");
}

test("R78: formatTraces prints header with in-flight + completed", () => {
  const out = formatTraces({ inFlight: 1, completed: 7, traces: [] });
  assert.match(out, /traces \(0 shown, 7 total, 1 in flight\)/);
  assert.match(out, /no traces yet/);
});

test("R78: formatTraces shows ok icon for ok spans", () => {
  const out = formatTraces({
    inFlight: 0,
    completed: 1,
    traces: [{ name: "query", status: "ok", durationMs: 250 }],
  });
  assert.match(out, /✓ query\s+250ms\s+ok/);
});

test("R78: formatTraces shows error icon for error spans", () => {
  const out = formatTraces({
    inFlight: 0,
    completed: 1,
    traces: [{ name: "tool.bash", status: "error", durationMs: 12 }],
  });
  assert.match(out, /✗ tool\.bash\s+12ms\s+error/);
});

test("R78: formatTraces converts long durations to seconds", () => {
  const out = formatTraces({
    inFlight: 0,
    completed: 1,
    traces: [{ name: "query", status: "ok", durationMs: 3500 }],
  });
  assert.match(out, /3\.50s/);
});

test("R78: formatTraces handles missing fields gracefully", () => {
  // Defensive: even with weird / partial input, we render without throwing.
  const out = formatTraces({});
  assert.match(out, /traces \(0 shown/);
  assert.match(out, /no traces yet/);
  // Empty array.
  const out2 = formatTraces({ inFlight: 0, completed: 0, traces: [] });
  assert.match(out2, /no traces yet/);
});

// ----- 2. Source code assertions -----------------------------------

test("R78: backend TraceRecorder.java exists", () => {
  const path = join(
    root,
    "..",
    "aethercode",
    "aethercode-core",
    "src",
    "main",
    "java",
    "org",
    "aethercode",
    "core",
    "trace",
    "TraceRecorder.java",
  );
  assert.ok(existsSync(path), "TraceRecorder.java missing in aethercode-core");
  const src = readFileSync(path, "utf-8");
  assert.match(src, /public final class TraceRecorder/);
  assert.match(src, /public String startSpan/);
  assert.match(src, /public synchronized void endSpan/);
  assert.match(src, /public Map<String, Object> snapshot/);
  // FIFO cap is part of the contract — make sure it's still there.
  assert.match(src, /CAPACITY = 256/);
});

test("R78: AetherCodeMethods registers getTraces", () => {
  const path = join(
    root,
    "..",
    "aethercode",
    "aethercode-protocol",
    "src",
    "main",
    "java",
    "org",
    "aethercode",
    "protocol",
    "methods",
    "AetherCodeMethods.java",
  );
  const src = readFileSync(path, "utf-8");
  assert.match(src, /dispatcher\.register\("getTraces",\s+this::getTraces\)/);
  assert.match(src, /public Object getTraces\(Object params\)/);
  assert.match(src, /engine\.traces\(\)\.snapshot\(limit\)/);
});

test("R78: AetherCodeMethods.query() opens and closes spans", () => {
  const path = join(
    root,
    "..",
    "aethercode",
    "aethercode-protocol",
    "src",
    "main",
    "java",
    "org",
    "aethercode",
    "protocol",
    "methods",
    "AetherCodeMethods.java",
  );
  const src = readFileSync(path, "utf-8");
  // The root span is opened at the top of the worker thread and
  // closed on RunEnd (or in the catch block). R79: the tool
  // spans are now opened with startChildSpan(queryTraceId, ...)
  // so the parent linkage is recorded.
  // ★ THE RECEIVER'S NAME IS NOT THE CONTRACT ★ the worker used to
  // call `engine.traces()`; it calls `target.traces()` now ⇒ a pin
  // that named the receiver was pinning a local variable's name.
  // ⇒ pin the RESPONSIBILITY (who opens which span), not the name.
  assert.match(src, /\w+\.traces\(\)\.startSpan\("query"/);
  assert.match(src, /\w+\.traces\(\)\.startChildSpan\(\s*queryTraceId/);
  assert.match(src, /\w+\.traces\(\)\.endSpan\(toolTraceId/);
  assert.match(src, /\w+\.traces\(\)\.endSpan\(queryTraceId/);
});

test("R78: AetherCodeEngine has a traces() method", () => {
  const path = join(
    root,
    "..",
    "aethercode",
    "aethercode-sdk",
    "src",
    "main",
    "java",
    "org",
    "aethercode",
    "sdk",
    "AetherCodeEngine.java",
  );
  const src = readFileSync(path, "utf-8");
  assert.match(src, /public org\.aethercode\.core\.trace\.TraceRecorder traces\(\)/);
  assert.match(src, /this\.traces = new org\.aethercode\.core\.trace\.TraceRecorder\(\)/);
});

test("R78: TUI commands.ts has /trace", () => {
  const cmds = readFileSync(join(root, "src", "commands.ts"), "utf-8");
  assert.match(cmds, /case "trace":/);
  assert.match(cmds, /rpcMethod: "getTraces"/);
  // /trace <N> should pass the limit through.
  assert.match(cmds, /Math\.min\(256, Math\.floor\(n\)\)/);
});

test("R78: tui.tsx pretty-prints traces into the side note", () => {
  const tui = readFileSync(join(root, "src", "tui.tsx"), "utf-8");
  assert.match(tui, /slash\.rpcMethod === "getTraces"/);
  // ★ R421: THE SIDE NOTE IS THE ONE COPY ★ The state used to keep
  // the same table (the spans, the in-flight count, the completed
  // count) — and nothing read it. The pin now says where the table
  // is DRAWN, which is the duty the dead fields were standing in for.
  assert.match(tui, /kind: "trace"/);
  assert.doesNotMatch(tui, /setRecentTraces/);
  assert.match(tui, /traces \(/);
  // Status icon for ok.
  assert.match(tui, /status === "ok" \? "✓"/);
  // Status icon for error.
  assert.match(tui, /status === "error" \? "✗"/);
});

test("R78: TUI state.ts keeps NO second copy of the trace table (R421)", () => {
  const state = readFileSync(join(root, "src", "state.ts"), "utf-8");
  // ★ R421 ★ The state used to carry the spans, the in-flight count
  // and the completed count, all written by the reducer and read by
  // nobody (the B30 census found all three). The side note is the
  // only place the /trace output lives now.
  // ★ ON THE CODE, NOT THE PROSE ★
  const code = stripComments(state);
  assert.doesNotMatch(code, /recentTraces/);
  assert.doesNotMatch(code, /tracesInFlight/);
  assert.doesNotMatch(code, /tracesCompleted/);
  assert.doesNotMatch(code, /TraceSummary/);
  assert.doesNotMatch(code, /setRecentTraces/);
});

test("R78: SLASH_COMMANDS includes 'trace'", () => {
  const cmds = readFileSync(join(root, "src", "commands.ts"), "utf-8");
  // R380: the flat array is DERIVED from the catalog now, so the
  // literal this used to look for ("trace",) lives in the CATALOG.
  // The property is unchanged — "trace" must be a registered command
  // the user can type — but it is now expressed against the one list.
  //
  // The stronger form of the same property is in the R380 gate: the
  // compiled SLASH_COMMANDS must contain "trace", i.e. the command is
  // actually completable, not merely present in the source.
  const catalog = cmds.slice(
    cmds.indexOf("export const SLASH_COMMANDS_DETAILED"),
    cmds.indexOf("];", cmds.indexOf("export const SLASH_COMMANDS_DETAILED")),
  );
  assert.match(catalog, /name: "trace"/, 'expected "trace" as a SLASH_COMMANDS_DETAILED entry');
});

// ----- 3. Build smoke test ------------------------------------------

test("R78: TypeScript compile of the new TUI code is clean", () => {
  const tscBin = join(
    root,
    "node_modules",
    ".bin",
    process.platform === "win32" ? "tsc.cmd" : "tsc",
  );
  const tmp = join(root, "tmp-r78-tsc");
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
  const r = spawnSync(
    `"${tscBin}"`,
    [
      ...tscArgs,
      '"' + join(root, "src", "tui.tsx") + '"',
      '"' + join(root, "src", "commands.ts") + '"',
    ],
    { encoding: "utf-8", shell: true },
  );
  if (r.status !== 0) {
    console.error("tsc failed:\n" + r.stdout + "\n" + r.stderr);
  }
  assert.equal(r.status, 0, "tsc compile failed for R78");
});

// ----- 4. E2E presence test -----------------------------------------

test("R78: e2e-r78-traces.mjs exists and asserts traces after a real query", () => {
  // Same intent test as R77: confirm the E2E file is present and
  // asserts what we expect, so a future accidental removal is
  // caught by the unit test suite.
  const e2e = join(root, "scripts", "test", "e2e-r78-traces.mjs");
  assert.ok(existsSync(e2e), "e2e-r78-traces.mjs missing");
  const src = readFileSync(e2e, "utf-8");
  assert.match(src, /getTraces/);
  // At least one of the post-query assertions is required.
  assert.match(src, /traces\.length|completed\s*>=\s*1|inFlight/);
});
