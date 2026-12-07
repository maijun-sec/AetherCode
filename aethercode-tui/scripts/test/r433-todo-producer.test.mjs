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

// R433: the TUI's todo board HAS A PRODUCER.
//
// ★ THE GAP ★ B41: the Ink renderer received the daemon's `task_state`
// notification and treated EVERY one of them as a task transition ⇒
// a plan update toasted "task ? → ?" and the TodoBoard (Ctrl+D) stayed
// empty. The line renderer had already learned the distinction (R362)
// and kept its own copy of the normaliser.
//
// ★ WHAT THIS GATE PINS ★
//   ① the snapshot is a SNAPSHOT: `kind=todo_update` on `task_state`;
//   ② the Ink renderer dispatches `setTodos` on it, and does NOT fall
//      into the task-transition branch;
//   ③ the row shape and the normaliser exist in ONE place, and both
//      renderers use that one.
//
// Three layers, like the other TUI gates:
//   1. source-grep assertions (the wiring is in the source);
//   2. the normaliser exercised at runtime (the daemon's real wire
//      shape → the board's rows);
//   3. tsc --strict compile of the module.

import { test } from "node:test";
import assert from "node:assert/strict";
import { existsSync, mkdirSync, readFileSync, readdirSync } from "node:fs";
import { spawnSync } from "node:child_process";
import { dirname, join } from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, "..", "..");

const tscBin = join(root, "node_modules", ".bin", process.platform === "win32" ? "tsc.cmd" : "tsc");

const read = (rel) => readFileSync(join(root, rel), "utf-8");

// ----- 1. Source-grep assertions ---------------------------------

test("R433: the shared todo module exists and exports both helpers", () => {
  assert.ok(existsSync(join(root, "src/todoSnapshot.ts")));
  const src = read("src/todoSnapshot.ts");
  assert.match(src, /export\s+function\s+normaliseTodoSnapshot\b/);
  assert.match(src, /export\s+function\s+todoSnapshotFromNotification\b/);
  assert.match(src, /export\s+interface\s+TodoItemData\b/);
});

test("R433: the Ink renderer dispatches setTodos on the snapshot", () => {
  const src = read("src/tui.tsx");
  // it uses the SHARED normaliser, not a private copy
  assert.match(
    src,
    /import\s*\{[^}]*todoSnapshotFromNotification[^}]*\}\s*from\s*"\.\/todoSnapshot\.js"/,
  );
  // and it dispatches the action the reducer knows
  assert.match(src, /todoSnapshotFromNotification\([^)]*\)/);
  assert.match(src, /dispatch\(\{\s*type:\s*"setTodos"/);
});

test("R433: the snapshot branch comes BEFORE the task-transition branch", () => {
  // ★ the ORDER is the behaviour ★ the daemon multiplexes two things
  // onto `task_state`. If the snapshot check comes after the
  // transition code, the toast comes back and the board stays empty
  // — which is exactly the bug.
  const src = read("src/tui.tsx");
  const at = src.indexOf('case "task_state"');
  assert.ok(at > 0, "the task_state case is gone");
  const branch = src.slice(at, at + 4000);
  const snapshotAt = branch.indexOf("todoSnapshotFromNotification");
  const sideNoteAt = branch.indexOf('type: "sideNote"');
  const toastAt = branch.indexOf('type: "pushToast"');
  assert.ok(snapshotAt > 0, "the task_state case has no snapshot branch");
  assert.ok(sideNoteAt > 0, "the task-transition branch is gone — was it deleted by mistake?");
  assert.ok(toastAt > 0, "the task-transition toast is gone — was it deleted by mistake?");
  assert.ok(
    snapshotAt < sideNoteAt && snapshotAt < toastAt,
    "the snapshot must be handled BEFORE the task-transition side note / toast",
  );
});

test("R433: the line renderer uses the SAME normaliser", () => {
  const src = read("src/line.ts");
  assert.match(
    src,
    /import\s*\{[^}]*todoSnapshotFromNotification[^}]*\}\s*from\s*"\.\/todoSnapshot\.js"/,
  );
  // ★ ONE implementation ★ the line mode's private copy of the
  // derivation is gone.
  assert.doesNotMatch(src, /asRows\(p\.params\?\.todos\)/);
});

test("R433: the row shape is declared in ONE place", () => {
  // ★ a second copy of the shape is a second answer ★ the four
  // statuses used to be spelled out in four files.
  const needle = '"pending" | "in_progress" | "completed" | "cancelled"';
  const hits = [];
  const walk = (dir) => {
    for (const e of readdirSync(dir, { withFileTypes: true })) {
      if (e.name === "node_modules" || e.name === "dist") continue;
      const p = join(dir, e.name);
      if (e.isDirectory()) walk(p);
      else if (/\.(ts|tsx)$/.test(e.name)) {
        if (readFileSync(p, "utf-8").includes(needle)) hits.push(p);
      }
    }
  };
  walk(join(root, "src"));
  assert.deepEqual(
    hits.map((h) =>
      h
        .slice(root.length + 1)
        .split(/[\\/]/)
        .join("/"),
    ),
    ["src/todoSnapshot.ts"],
    "the todo row shape must be declared exactly once",
  );
});

test("R433: the state and the board both take the shape from the shared module", () => {
  const state = read("src/state.ts");
  assert.match(state, /import\s+type\s*\{\s*TodoItemData\s*\}\s*from\s*"\.\/todoSnapshot\.js"/);
  assert.match(state, /todos:\s*TodoItemData\[\]/);

  const item = read("src/components/todo/TodoItem.tsx");
  assert.match(item, /export\s+type\s*\{\s*TodoItemData\s*,\s*TodoStatus\s*\}/);
  assert.doesNotMatch(item, /export\s+interface\s+TodoItemData\b/);
});

// ----- 2. the normaliser, at runtime ----------------------------

// ★ the throwaway compile dir follows the package's naming shape, so
// `aethercode-tui/.gitignore` (`tmp-*-tsc/`) already covers it.
const tmpTsc = join(root, "tmp-r433-tsc");

function build() {
  if (existsSync(tmpTsc)) {
    spawnSync(
      process.platform === "win32" ? "cmd" : "rm",
      process.platform === "win32" ? ["/c", "rmdir", "/s", "/q", tmpTsc] : ["-rf", tmpTsc],
      { shell: process.platform === "win32" },
    );
  }
  mkdirSync(tmpTsc, { recursive: true });
  const args = [
    "--outDir",
    tmpTsc,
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
    "--strict",
    "true",
    "--rootDir",
    join(root, "src"),
    join(root, "src", "todoSnapshot.ts"),
  ];
  const r = spawnSync(`"${tscBin}"`, args, { encoding: "utf-8", shell: true });
  if (r.status !== 0) {
    throw new Error("tsc compile failed for todoSnapshot:\n" + r.stdout + "\n" + r.stderr);
  }
}
build();

const mod = await import(pathToFileURL(join(tmpTsc, "todoSnapshot.js")).href);
const { normaliseTodoSnapshot, todoSnapshotFromNotification } = mod;

// ★ the daemon's real wire shape ★ `AetherCodeMethods` publishes
// `params = { kind: "todo_update", sessionId, params: { todos: [...] } }`
// and a row is the ENGINE's `{ content, status, active_form }`.
const DAEMON_NOTIFICATION = {
  kind: "todo_update",
  sessionId: "s-1",
  params: {
    todos: [
      { content: "Read the README", status: "completed", active_form: "reading" },
      { content: "Write the patch", status: "in_progress", active_form: "patching" },
    ],
  },
};

test("R433: the daemon's snapshot becomes the board's rows", () => {
  const rows = todoSnapshotFromNotification("task_state", DAEMON_NOTIFICATION);
  assert.ok(rows, "the snapshot must be recognised");
  assert.equal(rows.length, 2);
  // the engine calls the text `content` — the board calls it `title`
  assert.equal(rows[0].title, "Read the README");
  assert.equal(rows[0].status, "completed");
  // the engine's `active_form` is the board's `detail`
  assert.equal(rows[0].detail, "reading");
  assert.equal(rows[1].title, "Write the patch");
  assert.equal(rows[1].status, "in_progress");
  // the rows have no id of their own ⇒ the board's handle is the
  // position in the snapshot
  assert.equal(rows[0].id, "1");
  assert.equal(rows[1].id, "2");
});

test("R433: an ordinary task transition is NOT a snapshot", () => {
  // ★ this is the distinction the Ink renderer was missing ★ the
  // daemon multiplexes two things onto `task_state`.
  assert.equal(todoSnapshotFromNotification("task_state", { taskId: "t-1", status: "done" }), null);
  assert.equal(todoSnapshotFromNotification("log", { message: "hi" }), null);
  assert.equal(todoSnapshotFromNotification("cwd_changed", { newCwd: "/tmp" }), null);
});

test("R433: an unknown status falls back to a status we can render", () => {
  const rows = normaliseTodoSnapshot([{ content: "x", status: "weird" }]);
  assert.equal(rows.length, 1);
  assert.equal(rows[0].status, "pending");
});

test("R433: an empty snapshot is an empty board, not an error", () => {
  const rows = todoSnapshotFromNotification("task_state", {
    kind: "todo_update",
    params: { todos: [] },
  });
  assert.deepEqual(rows, []);
});

// ----- 3. tsc --strict compile of the module ---------------------

test("R433: the module compiles under tsc --strict", () => {
  // build() already failed the run if it did not; this asserts the
  // artefacts are where the runtime import expects them.
  assert.ok(existsSync(join(tmpTsc, "todoSnapshot.js")));
});
