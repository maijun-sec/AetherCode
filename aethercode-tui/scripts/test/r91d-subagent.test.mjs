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

// R91-D: tests for the subagent lifecycle reducer + helpers.
//
// The test setup mirrors state.test.mjs — we compile state.ts
// to a tmp JS file via the locally-installed tsc binary, then
// import it. The "transport" (aethercode-protocol daemon) is
// out of scope here; we test only the pure reducer logic.
//
// ★ R421: WHERE THE SUBAGENT STATE LIVES ★ The lifecycle lives in
// `state.subagentJobs` — a map of jobId → row, which the
// SubagentPanel renders. The `subagentStatus` line and the
// `runningSubagents` count that used to sit beside it were a SECOND
// copy of that map: written by the reducer, read by nobody (the B30
// census found both). The count was worse than a copy — it was
// maintained by incrementing on transitions, so one missed event
// left it permanently wrong.
//
// We test:
//   1. INITIAL state has an empty subagentJobs map
//   2. subagentEvent with RUNNING status: adds the row, RUNNING
//   3. subagentEvent with COMPLETED: the row becomes COMPLETED
//   4. subagentEvent with FAILED: the row becomes FAILED
//   5. subagentEvent with CANCELLED: the row becomes CANCELLED
//   6. formatSubagentPanelRow renders the expected strings
//   7. A pair of RUNNING + COMPLETED events: both rows survive

import { test } from "node:test";
import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { existsSync, readFileSync, rmSync } from "node:fs";
import { stripComments } from "./strip-comments.mjs";
import { fileURLToPath } from "node:url";
import { dirname, join } from "node:path";

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, "..", "..");
const tmp = join(root, "tmp-test-r91d");
if (existsSync(tmp)) rmSync(tmp, { recursive: true, force: true });

// Compile state.ts to JS.
const tscBinAbs = join(
  root,
  "node_modules",
  ".bin",
  process.platform === "win32" ? "tsc.cmd" : "tsc",
);
const tscArgs = [
  "--outDir",
  tmp,
  "--target",
  "ES2022",
  "--module",
  "ES2022",
  "--moduleResolution",
  "bundler",
  "--esModuleInterop",
  "true",
  "--skipLibCheck",
  "true",
  "--rootDir",
  join(root, "src"),
];
const tsc = spawnSync(
  '"' + tscBinAbs + '"',
  [...tscArgs, '"' + join(root, "src", "state.ts") + '"'],
  {
    encoding: "utf-8",
    shell: true,
  },
);
if (tsc.status !== 0) {
  console.error(
    "tsc failed (status=" + tsc.status + "):\nSTDOUT:\n" + tsc.stdout + "\nSTDERR:\n" + tsc.stderr,
  );
  process.exit(1);
}
if (!existsSync(join(tmp, "state.js"))) {
  console.error("tsc exited 0 but state.js was not produced");
  process.exit(1);
}

const mod = await import("file:///" + join(tmp, "state.js").replace(/\\/g, "/"));
const { reducer, INITIAL, formatSubagentPanelRow } = mod;

// ----- 1. INITIAL defaults ----------------------------------------------

test("INITIAL.subagentJobs is empty", () => {
  assert.deepEqual(INITIAL.subagentJobs, {});
});

test("the state keeps NO second copy of the subagent lifecycle (R421)", () => {
  const state = readFileSync(join(root, "src", "state.ts"), "utf-8");
  // ★ R421 ★ The one-line status and the running count are gone: the
  // map is the truth, and the panel renders the map.
  // ★ ON THE CODE, NOT THE PROSE ★
  const code = stripComments(state);
  assert.doesNotMatch(code, /subagentStatus/);
  assert.doesNotMatch(code, /runningSubagents/);
});

// ----- 2. RUNNING transition --------------------------------------------

test("reducer: subagentEvent RUNNING adds the row", () => {
  const s1 = reducer(INITIAL, {
    type: "subagentEvent",
    jobId: "sag-1",
    role: "explore",
    status: "RUNNING",
    elapsedMs: 0,
    atMs: 1000,
    summary: "starting",
  });
  assert.equal(s1.subagentJobs["sag-1"].status, "RUNNING");
  assert.equal(s1.subagentJobs["sag-1"].role, "explore");
});

// ----- 3. COMPLETED transition ------------------------------------------

test("reducer: subagentEvent COMPLETED closes the row", () => {
  const running = reducer(INITIAL, {
    type: "subagentEvent",
    jobId: "sag-1",
    role: "explore",
    status: "RUNNING",
    elapsedMs: 0,
    atMs: 1000,
    summary: "",
  });
  const done = reducer(running, {
    type: "subagentEvent",
    jobId: "sag-1",
    role: "explore",
    status: "COMPLETED",
    elapsedMs: 1400,
    atMs: 2400,
    summary: "ok",
  });
  assert.equal(done.subagentJobs["sag-1"].status, "COMPLETED");
  assert.equal(done.subagentJobs["sag-1"].elapsedMs, 1400);
});

// ----- 4. FAILED transition ---------------------------------------------

test("reducer: subagentEvent FAILED closes the row", () => {
  const running = reducer(INITIAL, {
    type: "subagentEvent",
    jobId: "sag-2",
    role: "explore",
    status: "RUNNING",
    elapsedMs: 0,
    atMs: 1000,
    summary: "",
  });
  const failed = reducer(running, {
    type: "subagentEvent",
    jobId: "sag-2",
    role: "explore",
    status: "FAILED",
    elapsedMs: 800,
    atMs: 1800,
    summary: "boom",
  });
  assert.equal(failed.subagentJobs["sag-2"].status, "FAILED");
  assert.equal(failed.subagentJobs["sag-2"].elapsedMs, 800);
});

// ----- 5. CANCELLED transition ------------------------------------------

test("reducer: subagentEvent CANCELLED closes the row", () => {
  const running = reducer(INITIAL, {
    type: "subagentEvent",
    jobId: "sag-3",
    role: "explore",
    status: "RUNNING",
    elapsedMs: 0,
    atMs: 1000,
    summary: "",
  });
  const cancelled = reducer(running, {
    type: "subagentEvent",
    jobId: "sag-3",
    role: "explore",
    status: "CANCELLED",
    elapsedMs: 0,
    atMs: 2000,
    summary: "",
  });
  assert.equal(cancelled.subagentJobs["sag-3"].status, "CANCELLED");
});

// ----- 6. formatSubagentPanelRow ----------------------------------------
//
// ★ R421: THE PANEL'S OWN FORMATTER ★ `formatSubagentStatus` rendered
// the one-line status the StatusBar used to show, and it died with
// that copy. The panel's formatter is the one that survives — it is
// what draws the row the user actually reads.

/** a row as the reducer builds it. */
const job = (over) => ({
  jobId: "sag-1",
  role: "explore",
  status: "RUNNING",
  startedAtMs: 1000,
  elapsedMs: 0,
  summary: "",
  ...over,
});

test("formatSubagentPanelRow: running", () => {
  assert.equal(formatSubagentPanelRow(job({}), 1000), "[sag-1] explore · running 0ms");
});

test("formatSubagentPanelRow: completed with elapsed", () => {
  assert.equal(
    formatSubagentPanelRow(job({ status: "COMPLETED", elapsedMs: 1500, endedAtMs: 2500 }), 2500),
    "[sag-1] explore · done 1.5s",
  );
});

test("formatSubagentPanelRow: failed", () => {
  assert.equal(
    formatSubagentPanelRow(job({ status: "FAILED", elapsedMs: 0, endedAtMs: 1000 }), 1000),
    "[sag-1] explore · failed 0ms",
  );
});

test("formatSubagentPanelRow: cancelled", () => {
  assert.equal(
    formatSubagentPanelRow(job({ status: "CANCELLED", elapsedMs: 0, endedAtMs: 1000 }), 1000),
    "[sag-1] explore · cancelled",
  );
});

test("formatSubagentPanelRow: empty role falls back to general-purpose", () => {
  assert.equal(
    formatSubagentPanelRow(job({ role: "" }), 1000),
    "[sag-1] general-purpose · running 0ms",
  );
});

// ----- 7. the lifecycle (lifecycle) ---------------------------------------

test("reducer: full lifecycle keeps the map consistent", () => {
  let s = INITIAL;
  assert.deepEqual(s.subagentJobs, {});

  s = reducer(s, {
    type: "subagentEvent",
    jobId: "sag-1",
    role: "r",
    status: "RUNNING",
    elapsedMs: 0,
    atMs: 1,
    summary: "",
  });
  assert.equal(s.subagentJobs["sag-1"].status, "RUNNING");

  s = reducer(s, {
    type: "subagentEvent",
    jobId: "sag-2",
    role: "r",
    status: "RUNNING",
    elapsedMs: 0,
    atMs: 2,
    summary: "",
  });
  assert.equal(Object.keys(s.subagentJobs).length, 2);

  s = reducer(s, {
    type: "subagentEvent",
    jobId: "sag-1",
    role: "r",
    status: "COMPLETED",
    elapsedMs: 800,
    atMs: 3,
    summary: "",
  });
  // Both rows survive: the map keeps the terminal one AND the
  // in-flight one (the panel shows both).
  assert.equal(s.subagentJobs["sag-1"].status, "COMPLETED");
  assert.equal(s.subagentJobs["sag-2"].status, "RUNNING");

  s = reducer(s, {
    type: "subagentEvent",
    jobId: "sag-2",
    role: "r",
    status: "FAILED",
    elapsedMs: 1500,
    atMs: 4,
    summary: "boom",
  });
  assert.equal(s.subagentJobs["sag-2"].status, "FAILED");
});

// ----- 8. R92-D: per-session filter ------------------------------------
// The TUI's getState() sets state.sessionId. Subagent
// events from other sessions must be dropped so the
// StatusBar / toast don't show noise from a sibling
// session in a multi-session daemon. Pre-R92-D events
// carry no sessionId — those are accepted as ours when
// state.sessionId is still the "—" placeholder (a fresh
// TUI before getState returns) so the user doesn't lose
// events they fired before the session id loaded.

test("reducer: foreign session event is dropped (no state change)", () => {
  const sessA = { ...INITIAL, sessionId: "sess-A" };
  const r = reducer(sessA, {
    type: "subagentEvent",
    jobId: "sag-other",
    role: "explore",
    status: "RUNNING",
    elapsedMs: 0,
    atMs: 1000,
    summary: "",
    sessionId: "sess-B",
  });
  // No state change at all — same reference, same fields.
  assert.equal(
    r,
    sessA,
    "reducer should return the same state when the event is from another session",
  );
  assert.deepEqual(r.subagentJobs, {});
});

test("reducer: matching session event updates normally", () => {
  const sessA = { ...INITIAL, sessionId: "sess-A" };
  const r = reducer(sessA, {
    type: "subagentEvent",
    jobId: "sag-1",
    role: "explore",
    status: "RUNNING",
    elapsedMs: 0,
    atMs: 1000,
    summary: "",
    sessionId: "sess-A",
  });
  assert.equal(r.subagentJobs["sag-1"].status, "RUNNING");
});

test("reducer: empty event sessionId is accepted (legacy / pre-init)", () => {
  // Legacy daemon (no sessionId on the payload) and
  // a TUI whose state.sessionId is still "—" — both
  // should see the event. The reducer only filters
  // when BOTH sides have a non-empty sessionId.
  const preInit = { ...INITIAL, sessionId: "—" };
  const r = reducer(preInit, {
    type: "subagentEvent",
    jobId: "sag-legacy",
    role: "explore",
    status: "RUNNING",
    elapsedMs: 0,
    atMs: 1,
    summary: "",
  });
  assert.equal(r.subagentJobs["sag-legacy"].status, "RUNNING");
});
