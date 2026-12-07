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

// R457 - THE CLIENT MUST READ THE ANSWER THE DAEMON ACTUALLY SENDS.
//
// ## The defect this gate was born from
//
// The TUI read TWO daemon answers as if they were bare arrays:
//
//   * `listTasks`   - the daemon answers `{ tasks: [...], count: N }`
//                     (`AetherCodeMethods.listTasks`). The sidebar's "tasks"
//                     section cast the ANSWER to an array and asked
//                     `Array.isArray` - so the guard was always false and the
//                     section said "(none yet)" for the whole session.
//   * `listProjects` - the daemon answers `{ projects: [...], current }`
//                     (`AetherCodeMethods.listProjects`). BOTH renderers
//                     cast the answer to an array while reconciling the
//                     working directory - and `line.ts` already had the
//                     right reader for the very same answer in the very same
//                     file.
//
// The rows were wrong too, even after the envelope was unwrapped: the
// daemon's task row has no `name` and no `ts`.
//
// ## The rule
//
// The reader in `src/rpcEnvelope.ts` is checked against the daemon's SOURCE:
//
//   1. the envelope key the reader uses is the one key of the daemon's
//      answer that carries an ARRAY (the others are scalars: `count`,
//      `current`);
//   2. the wire fields the reader consumes, plus the fields it names as
//      "not shown", are EXACTLY the fields the daemon's row publishes -
//      nothing invented, nothing silently dropped;
//   3. the sidebar's glyph tables hold EXACTLY the daemon's status
//      vocabulary - every status the daemon can send has a glyph and a
//      colour, and the tables name no state the daemon cannot produce
//      (the status PASSES THROUGH - the reader does not translate it, so
//      the sidebar has to speak the daemon's words, and only those);
//   4. neither renderer reads these two answers as bare arrays any more.
//
// ## Why the checks are SHAPE checks and not "the call exists" checks
//
// `r37-sidebar.test.mjs` asserts that `client.request("listTasks"` appears
// in the source. That assertion was GREEN while the section could never
// show a row. A gate that measures the call and not the shape is a gate
// that cannot fail.
//
// ## Reverse checks
//
// The reverse checks run this gate's OWN comparison against a mutated COPY
// of an input. A second, approximate implementation of the comparison would
// prove nothing.

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { loadTsModule } from "./load-ts-module.mjs";

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, "..", "..");
const repo = join(root, "..");

const javaDir = join(
  repo,
  "aethercode",
  "aethercode-protocol",
  "src",
  "main",
  "java",
  "org",
  "aethercode",
  "protocol",
);
const methodsPath = join(javaDir, "methods", "AetherCodeMethods.java");
const taskStatusPath = join(
  repo,
  "aethercode",
  "aethercode-tasks",
  "src",
  "main",
  "java",
  "org",
  "aethercode",
  "tasks",
  "TaskStatus.java",
);
const sidebarPath = join(root, "src", "components", "Sidebar.tsx");
const tuiPath = join(root, "src", "tui.tsx");
const linePath = join(root, "src", "line.ts");

const ts = await loadTsModule(root, "src/rpcEnvelope.ts");

// =====================================================================
// the Java scanner
// =====================================================================

/**
 * The body of a Java method, located by its DECLARATION.
 *
 * <p>The declaration must carry a modifier (`public` / `private` / ...), so
 * a CALL site of the same name can never be mistaken for the definition -
 * `taskToMap(t)` is called before it is defined, and the call site sits at
 * a deeper indentation.
 */
export function javaMethodBody(src, name) {
  const re = new RegExp(
    "\\n {4}(?:(?:public|private|protected|static|final|synchronized)\\s+)+[^\\n]*?\\b" +
      name +
      "\\s*\\(",
  );
  const m = re.exec(src);
  if (!m) return null;
  const open = src.indexOf("{", m.index + m[0].length - 1);
  if (open < 0) return null;
  let depth = 0;
  for (let i = open; i < src.length; i++) {
    if (src[i] === "{") depth++;
    else if (src[i] === "}") {
      depth--;
      if (depth === 0) return src.slice(open + 1, i);
    }
  }
  return null;
}

/** The local variables the body declares as a List. */
function listVars(body) {
  const out = new Set();
  for (const m of body.matchAll(/\bList\s*<[^;=]*>\s+(\w+)\s*=/g)) out.add(m[1]);
  return out;
}

/**
 * The keys of the map the handler RETURNS, and which one carries the rows.
 *
 * <p>The answer is an envelope: one key holds the array, the others are
 * scalars (`count`, `current`).  The array key is found by looking at the
 * VALUE expression: a local List variable, or a `List.of(...)` literal.
 */
export function envelopeOf(body) {
  const m = /return\s+Map\.of\(([^;]*)\)\s*;/.exec(body);
  if (!m) return null;
  const args = m[1];
  const vars = listVars(body);
  const keys = [];
  const arrayKey = [];
  const parts = [];
  let depth = 0;
  let current = "";
  for (const ch of args) {
    if (ch === "(" || ch === "[") depth++;
    else if (ch === ")" || ch === "]") depth--;
    if (ch === "," && depth === 0) {
      parts.push(current);
      current = "";
    } else {
      current += ch;
    }
  }
  parts.push(current);
  for (let i = 0; i + 1 < parts.length; i += 2) {
    const key = (parts[i].trim().match(/^"([^"]+)"$/) || [])[1];
    if (!key) return null;
    const value = parts[i + 1].trim();
    keys.push(key);
    if (vars.has(value) || /^List\.of\(/.test(value)) arrayKey.push(key);
  }
  return { keys, arrayKey };
}

/**
 * The fields the row publishes.
 *
 * <p>Collected from the `put("...")` calls in the body AND in the local
 * helpers it calls - `listTasks` builds its rows in `taskToMap`, which is a
 * separate method.
 */
export function rowKeysOf(src, body) {
  const keys = new Set();
  const put = (b) => {
    for (const m of b.matchAll(/\.put\(\s*"([^"]+)"/g)) keys.add(m[1]);
  };
  put(body);
  for (const m of body.matchAll(/\b([a-z]\w*)\s*\(/g)) {
    const helper = javaMethodBody(src, m[1]);
    if (helper && /\.put\(\s*"/.test(helper)) put(helper);
  }
  return [...keys].sort();
}

/**
 * The enum constants of a Java enum, lowercased (the wire spelling).
 *
 * <p>An enum is not a method, so it gets its own reader: the constants sit
 * between the brace and the first `;`.
 */
export function enumValues(src, name) {
  const m = new RegExp("\\benum\\s+" + name + "\\s*\\{").exec(src);
  if (!m) return null;
  const open = m.index + m[0].length;
  const semi = src.indexOf(";", open);
  const close = src.indexOf("}", open);
  const end = semi >= 0 && (close < 0 || semi < close) ? semi : close;
  const body = src.slice(open, end < 0 ? undefined : end);
  return body
    .split(",")
    .map((s) => s.trim())
    .filter((s) => /^[A-Z][A-Z0-9_]*$/.test(s))
    .map((s) => s.toLowerCase());
}

/** The keys of a TypeScript `Record<string, ...>` object literal. */
export function recordKeys(src, name) {
  const start = src.indexOf("const " + name);
  if (start < 0) return null;
  const open = src.indexOf("{", start);
  const close = src.indexOf("}", open);
  if (open < 0 || close < 0) return null;
  const body = src.slice(open + 1, close);
  return [...body.matchAll(/^\s*([A-Za-z_$][\w$]*)\s*:/gm)].map((m) => m[1]);
}

// =====================================================================
// the comparison -- ONE implementation, used by the test AND the reverse
// =====================================================================

/**
 * Compare the daemon's SOURCE with the reader's DECLARED shape.
 *
 * @param {{javaSrc: string, taskStatusSrc: string, sidebarSrc: string,
 *          tuiSrc: string, lineSrc: string, ts: object}} input
 * @returns {string[]} the problems; empty means the two agree
 */
export function agreementProblems(input) {
  const { javaSrc, taskStatusSrc, sidebarSrc, tuiSrc, lineSrc, ts: mod } = input;
  const problems = [];

  const rpcs = [
    {
      rpc: "listTasks",
      javaMethod: "listTasks",
      envelopeKey: mod.ENVELOPE_KEYS?.listTasks,
      wireFields: Object.values(mod.TASK_WIRE_FIELDS ?? {}),
      notShown: [...(mod.TASK_FIELDS_NOT_SHOWN ?? [])],
    },
    {
      rpc: "listProjects",
      javaMethod: "listProjects",
      envelopeKey: mod.ENVELOPE_KEYS?.listProjects,
      wireFields: Object.values(mod.PROJECT_WIRE_FIELDS ?? {}),
      notShown: [...(mod.PROJECT_FIELDS_NOT_SHOWN ?? [])],
    },
  ];

  for (const rpc of rpcs) {
    const body = javaMethodBody(javaSrc, rpc.javaMethod);
    if (!body) {
      problems.push(
        `could not locate AetherCodeMethods.${rpc.javaMethod} in the source - the gate could not MEASURE it`,
      );
      continue;
    }
    const envelope = envelopeOf(body);
    if (!envelope) {
      problems.push(
        `AetherCodeMethods.${rpc.javaMethod} does not answer with a Map.of(...) envelope - ` +
          `the reader's shape could not be measured`,
      );
      continue;
    }
    if (envelope.arrayKey.length !== 1) {
      problems.push(
        `AetherCodeMethods.${rpc.javaMethod} answers with ${envelope.arrayKey.length} array keys ` +
          `(${envelope.arrayKey.join(", ") || "none"}) - the reader must name exactly one`,
      );
      continue;
    }
    if (rpc.envelopeKey !== envelope.arrayKey[0]) {
      problems.push(
        `the reader unwraps "${rpc.envelopeKey}" but ${rpc.javaMethod} carries its rows under ` +
          `"${envelope.arrayKey[0]}" - the section would be empty with no error`,
      );
    }

    const javaRow = rowKeysOf(javaSrc, body);
    const readerRow = [...rpc.wireFields, ...rpc.notShown].sort();
    const missing = javaRow.filter((k) => !readerRow.includes(k));
    const invented = readerRow.filter((k) => !javaRow.includes(k));
    if (missing.length > 0) {
      problems.push(
        `the daemon's ${rpc.rpc} row publishes ${missing.join(", ")} and the reader neither reads ` +
          `nor names them - a dropped field has to be named in the "not shown" list`,
      );
    }
    if (invented.length > 0) {
      problems.push(
        `the reader reads ${invented.join(", ")} but the daemon's ${rpc.rpc} row does not publish ` +
          `them - the reader is reading a field that does not exist`,
      );
    }
  }

  // the status vocabulary: the daemon's words, and the sidebar's tables
  const statuses = enumValues(taskStatusSrc, "TaskStatus");
  if (!statuses || statuses.length === 0) {
    problems.push("could not read the TaskStatus enum - the status vocabulary was NOT MEASURED");
  } else {
    const icons = recordKeys(sidebarSrc, "STATUS_ICON");
    const colors = recordKeys(sidebarSrc, "STATUS_COLOR");
    if (!icons || !colors) {
      problems.push("could not read the sidebar's STATUS_ICON / STATUS_COLOR tables");
    } else {
      for (const s of statuses) {
        if (!icons.includes(s)) {
          problems.push(
            `the daemon can send the status "${s}" and the sidebar's STATUS_ICON has no entry for it - ` +
              `the row would draw the fallback glyph`,
          );
        }
        if (!colors.includes(s)) {
          problems.push(
            `the daemon can send the status "${s}" and the sidebar's STATUS_COLOR has no entry for it - ` +
              `the row would draw the fallback colour`,
          );
        }
      }
      // the OTHER direction: a word the daemon cannot produce must not be
      // named.  A glyph table that promises a state the daemon has no way to
      // send is a promise the reader cannot keep, and the fallback glyph
      // would have hidden it.
      for (const s of icons) {
        if (!statuses.includes(s)) {
          problems.push(
            `the sidebar's STATUS_ICON names the status "${s}" but the daemon's TaskStatus cannot ` +
              `produce it - the table promises a state that does not exist`,
          );
        }
      }
      for (const s of colors) {
        if (!statuses.includes(s)) {
          problems.push(
            `the sidebar's STATUS_COLOR names the status "${s}" but the daemon's TaskStatus cannot ` +
              `produce it - the table promises a state that does not exist`,
          );
        }
      }
    }
  }

  // the old defect: reading the answer as a bare array
  for (const [name, src] of [
    ["tui.tsx", tuiSrc],
    ["line.ts", lineSrc],
  ]) {
    if (/Array\.isArray\(\s*(list|projects|tasks)\s*\)/.test(src)) {
      problems.push(
        `${name} still reads a daemon answer as a bare array (Array.isArray(list|projects|tasks)) - ` +
          `that guard is always false for an envelope`,
      );
    }
  }
  if (!/readTaskRows\s*\(/.test(tuiSrc)) {
    problems.push("tui.tsx does not call readTaskRows - the sidebar's tasks section has no reader");
  }
  if (!/currentProjectRow\s*\(/.test(tuiSrc) || !/currentProjectRow\s*\(/.test(lineSrc)) {
    problems.push(
      "the cwd reconciliation does not call currentProjectRow in both renderers - the daemon's cwd " +
        "never replaces the launch directory",
    );
  }

  return problems;
}

// =====================================================================
// 1. the behaviour of the reader
// =====================================================================

test("R457: the reader unwraps the daemon's envelope, not the envelope itself", async () => {
  // The daemon's REAL answer shape (AetherCodeMethods.listTasks).
  const answer = {
    tasks: [
      {
        id: "t-1",
        type: "user",
        status: "running",
        description: "explain the diff",
        parentTaskId: null,
        createdAtMs: 1700000000000,
        endedAtMs: 0,
      },
    ],
    count: 1,
  };
  const rows = ts.readTaskRows(answer);
  assert.equal(rows.length, 1, "the reader must see the one row the daemon sent");
  assert.equal(rows[0].id, "t-1");
  assert.equal(rows[0].name, "explain the diff", "the wire field is `description`, not `name`");
  assert.equal(rows[0].status, "running", "the status passes through unchanged");
  assert.equal(rows[0].ts, 1700000000000, "the wire field is `createdAtMs`, not `ts`");
});

test("R457: the reader is not fooled by the envelope (the old bug)", async () => {
  // The OLD reader asked `Array.isArray(answer)` - false for an envelope -
  // so the section stayed empty. The new reader must see the row.
  const answer = {
    tasks: [{ id: "t-1", status: "pending", description: "x", createdAtMs: 5 }],
    count: 1,
  };
  assert.ok(!Array.isArray(answer));
  assert.equal(ts.readTaskRows(answer).length, 1);
  // and an answer with no rows is empty, not a crash
  assert.deepEqual(ts.readTaskRows({ tasks: [], count: 0 }), []);
  assert.deepEqual(ts.readTaskRows(null), []);
  assert.deepEqual(ts.readTaskRows(undefined), []);
  // an older daemon answered with a bare array - the reader still copes
  assert.equal(ts.readTaskRows([{ id: "t-2", description: "y", createdAtMs: 7 }]).length, 1);
});

test("R457: the reader picks the ACTIVE project, and the row's fields are the wire ones", async () => {
  const answer = {
    projects: [
      { cwd: "/a", name: "a", active: false },
      { cwd: "/b", name: "b", active: true },
    ],
    current: "/b",
  };
  const rows = ts.readProjectRows(answer);
  assert.equal(rows.length, 2);
  assert.equal(rows[0].cwd, "/a");
  assert.equal(rows[0].active, false);
  const current = ts.currentProjectRow(answer);
  assert.equal(current.cwd, "/b", "the active row wins");
  // a list with no active row still has a row
  assert.equal(
    ts.currentProjectRow({ projects: [{ cwd: "/c", name: "c" }], current: "/c" }).cwd,
    "/c",
  );
});

test("R457: the generic reader still unwraps every envelope the panels use", async () => {
  for (const key of ["projects", "workflows", "grants", "sessions", "agents", "entries", "items"]) {
    assert.equal(ts.asRows({ [key]: [1, 2] }).length, 2, `asRows must know "${key}"`);
  }
  assert.deepEqual(ts.asRows({ nothing: [] }), []);
});

// =====================================================================
// 2. the cross-language agreement
// =====================================================================

const javaSrc = readFileSync(methodsPath, "utf-8");
const taskStatusSrc = readFileSync(taskStatusPath, "utf-8");
const sidebarSrc = readFileSync(sidebarPath, "utf-8");
const tuiSrc = readFileSync(tuiPath, "utf-8");
const lineSrc = readFileSync(linePath, "utf-8");

test("R457: the reader agrees with the daemon's source", () => {
  const problems = agreementProblems({ javaSrc, taskStatusSrc, sidebarSrc, tuiSrc, lineSrc, ts });
  assert.deepEqual(
    problems,
    [],
    "the reader and the daemon disagree about the wire shape:\n  - " + problems.join("\n  - "),
  );
});

// =====================================================================
// 3. the reverse checks -- they run THIS gate's own comparison
// =====================================================================

test("REVERSE: a renamed envelope key turns the gate RED", () => {
  // The daemon renames "tasks" to "taskz".
  const mutated = javaSrc.replace(
    'Map.of("tasks", out, "count", out.size())',
    'Map.of("taskz", out, "count", out.size())',
  );
  assert.notEqual(mutated, javaSrc, "the probe did not change the source - re-anchor it");
  const problems = agreementProblems({
    javaSrc: mutated,
    taskStatusSrc,
    sidebarSrc,
    tuiSrc,
    lineSrc,
    ts,
  });
  assert.ok(
    problems.some((p) => p.includes("taskz")),
    "a renamed envelope key was not reported: " + JSON.stringify(problems),
  );
});

test("REVERSE: a new field on the daemon's row turns the gate RED", () => {
  // The daemon starts publishing a field the reader neither reads nor names.
  const mutated = javaSrc.replace(
    'out.put("endedAtMs", t.endedAtMs());',
    'out.put("endedAtMs", t.endedAtMs());\n        out.put("owner", t.owner());',
  );
  assert.notEqual(mutated, javaSrc, "the probe did not change the source - re-anchor it");
  const problems = agreementProblems({
    javaSrc: mutated,
    taskStatusSrc,
    sidebarSrc,
    tuiSrc,
    lineSrc,
    ts,
  });
  assert.ok(
    problems.some((p) => p.includes("owner")),
    "an unnamed field was not reported: " + JSON.stringify(problems),
  );
});

test("REVERSE: a status the sidebar cannot draw turns the gate RED", () => {
  const mutated = taskStatusSrc.replace("    KILLED;", "    KILLED,\n    SUSPENDED;");
  assert.notEqual(mutated, taskStatusSrc, "the probe did not change the enum - re-anchor it");
  const problems = agreementProblems({
    javaSrc,
    taskStatusSrc: mutated,
    sidebarSrc,
    tuiSrc,
    lineSrc,
    ts,
  });
  assert.ok(
    problems.some((p) => p.includes("suspended")),
    "a status with no glyph was not reported: " + JSON.stringify(problems),
  );
});

test("REVERSE: a status the daemon cannot send turns the gate RED", () => {
  // The sidebar's table grows a word the daemon has no way to produce.
  const mutated = sidebarSrc.replace(
    '  pending: "\u25CB",',
    '  pending: "\u25CB",\n  suspended: "\u25CF",',
  );
  assert.notEqual(mutated, sidebarSrc, "the probe did not change the table - re-anchor it");
  const problems = agreementProblems({
    javaSrc,
    taskStatusSrc,
    sidebarSrc: mutated,
    tuiSrc,
    lineSrc,
    ts,
  });
  assert.ok(
    problems.some((p) => p.includes("suspended")),
    "a status the daemon cannot send was not reported: " + JSON.stringify(problems),
  );
});

test("REVERSE: the old bare-array read turns the gate RED", () => {
  const mutated = tuiSrc.replace(
    'const tasks = readTaskRows(await client.request("listTasks", { limit: 10 }));',
    'const list = (await client.request("listTasks", { limit: 10 })) as Array<any>;\n' +
      "        const tasks = Array.isArray(list) ? list : [];",
  );
  assert.notEqual(mutated, tuiSrc, "the probe did not change the renderer - re-anchor it");
  const problems = agreementProblems({
    javaSrc,
    taskStatusSrc,
    sidebarSrc,
    tuiSrc: mutated,
    lineSrc,
    ts,
  });
  assert.ok(
    problems.some((p) => p.includes("bare array")),
    "the old bare-array read was not reported: " + JSON.stringify(problems),
  );
});

test("REVERSE: a reader that invents a field turns the gate RED", () => {
  const mutatedTs = {
    ...ts,
    TASK_WIRE_FIELDS: { ...ts.TASK_WIRE_FIELDS, name: "title" },
  };
  const problems = agreementProblems({
    javaSrc,
    taskStatusSrc,
    sidebarSrc,
    tuiSrc,
    lineSrc,
    ts: mutatedTs,
  });
  assert.ok(
    problems.some((p) => p.includes("title")),
    "an invented field was not reported: " + JSON.stringify(problems),
  );
});
