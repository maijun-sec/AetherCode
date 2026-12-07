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

// R421 (B30) — the state surface must have a consumer for everything it holds.
//
// WHY THIS GATE EXISTS
//
// The B30 census measured the TUI's state and found fifteen fields the
// reducer wrote that nothing read, plus two that were internally
// consistent but externally inert. R421 disposed of them; this gate is
// the part that keeps them gone.
//
// ★ THE INVARIANT ★ **A field the reducer writes must have a reader.**
// Not "must be read by a component" — that is a stronger rule and this
// is not it: a field can be reducer-internal working state (the
// history cursor, the panel's saved input). What must never happen is
// a field nobody reads AT ALL, or a field the interface DECLARES that
// nobody writes and nobody reads — the same drift seen from the other
// side.
//
// ★ THE INSTRUMENT ★ **The TYPE CHECKER, not the spelling.**
//
// Three holes were found in the earlier probes, and each one hid a
// real defect:
//
//   1. A REGEX cannot tell `state.foo` (a read) from `foo:` (a write),
//      and it cannot see a destructured read at all. The first census
//      was a regex and counted the KEYS OF NESTED OBJECTS as state
//      fields;
//   2. An AST that counts only `PropertyAssignment` misses a SHORTHAND
//      write — `{ ...state, todos, currentTodoId }` writes
//      `currentTodoId`, and the probe said nothing was written;
//   3. An AST that matches by NAME mistakes a same-named LOCAL for a
//      state field. `ConsentPrompt.tsx` has its own `showHelp`, and
//      that local made the state's dead `showHelp` field look alive.
//
// ⇒ So the reader side is resolved with the compiler's own symbol
//   resolution: a read counts only when the identifier really is the
//   State's property. A field's fate is decided by what it IS, not by
//   what it is called.
//
// ★ WHY THE ALLOWLIST IS EXPLICIT ★ A field read only INSIDE the
// reducer is legitimate working state — but "legitimate" is a
// judgement, so the judgement is written down here, per field, with a
// reason. A new internal field must be added here WITH its reason; a
// field that nobody reads must not be added at all.

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync, readdirSync } from "node:fs";
import { dirname, join, relative } from "node:path";
import { fileURLToPath } from "node:url";
import ts from "typescript";

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, "..", "..");
const SRC = join(root, "src");
// ★ THE PATH SEPARATOR ★ The compiler hands back FORWARD-slash paths
// (`D:/…/src/components/StatusBar.tsx`) while `join` builds
// BACK-slash ones on Windows. Comparing them with `startsWith` fails
// for EVERY file — and the read scan then silently sees nothing, so
// the census reports "no field has a reader" without ever looking.
// (It failed the gate here, which is the only reason it was found.)
const SRC_NORM = SRC.replace(/\\/g, "/");

function walk(dir, out) {
  for (const e of readdirSync(dir, { withFileTypes: true })) {
    const p = join(dir, e.name);
    if (e.isDirectory()) walk(p, out);
    else if (/\.(ts|tsx)$/.test(e.name)) out.push(p);
  }
  return out;
}

const files = walk(SRC, []).sort();

// ---------------------------------------------------------------------
// the program + the checker
// ---------------------------------------------------------------------
const program = ts.createProgram(files, {
  target: ts.ScriptTarget.Latest,
  module: ts.ModuleKind.ESNext,
  moduleResolution: ts.ModuleResolutionKind.Bundler,
  jsx: ts.JsxEmit.ReactJSX,
  skipLibCheck: true,
  noEmit: true,
  allowJs: false,
});
const checker = program.getTypeChecker();

const statePath = join(SRC, "state.ts");
const stateFile = program.getSourceFile(statePath);
assert.ok(stateFile, "the gate must find src/state.ts");

// 1. the State interface's property signatures.
const stateMembers = new Set(); // the PropertySignature nodes
let stateInterface = null;
(function findInterface(node) {
  if (ts.isInterfaceDeclaration(node) && node.name && node.name.text === "State") {
    stateInterface = node;
  }
  ts.forEachChild(node, findInterface);
})(stateFile);
assert.ok(stateInterface, "the gate must find the State interface");
for (const m of stateInterface.members) {
  if (m.name && ts.isIdentifier(m.name)) stateMembers.add(m);
}
const declared = new Set([...stateMembers].map((m) => m.name.text));

/** Is this symbol one of the State's own properties? */
function isStateMember(symbol) {
  if (!symbol) return false;
  const decls = symbol.declarations || [];
  return decls.some((d) => stateMembers.has(d));
}

// 2. which arm writes which field. A write is a property assignment (or
//    a SHORTHAND) in an object literal that spreads the previous state.
const writtenBy = new Map();
let arm = null;
let inReducer = false;
(function walkReducer(node) {
  if (ts.isFunctionDeclaration(node) && node.name && node.name.text === "reducer") inReducer = true;
  if (inReducer) {
    if (ts.isCaseClause(node)) arm = node.expression.getText(stateFile);
    if (ts.isObjectLiteralExpression(node)) {
      const spreads = node.properties.some(
        (x) =>
          ts.isSpreadAssignment(x) && /(^|\W)state(\W|$)/.test(x.expression.getText(stateFile)),
      );
      if (spreads) {
        for (const x of node.properties) {
          let f = null;
          if (ts.isPropertyAssignment(x) && ts.isIdentifier(x.name)) f = x.name.text;
          else if (ts.isShorthandPropertyAssignment(x)) f = x.name.text;
          if (f === null) continue;
          if (!writtenBy.has(f)) writtenBy.set(f, new Set());
          writtenBy.get(f).add(arm || "?");
        }
      }
    }
  }
  ts.forEachChild(node, walkReducer);
})(stateFile);

// 3. every READ of a State field, resolved by the CHECKER.
const reads = new Map(); // field -> [{file, line, kind}]
function record(field, sf, node, kind) {
  if (!reads.has(field)) reads.set(field, []);
  reads.get(field).push({
    file: relative(SRC_NORM, sf.fileName.replace(/\\/g, "/")).replace(/\\/g, "/"),
    line: sf.getLineAndCharacterOfPosition(node.getStart(sf)).line + 1,
    kind,
  });
}

for (const sf of program.getSourceFiles()) {
  if (!sf.fileName.replace(/\\/g, "/").startsWith(SRC_NORM)) continue;
  (function visit(node) {
    if (ts.isIdentifier(node) && declared.has(node.text)) {
      const parent = node.parent;
      // X.foo — the property symbol must BE the State's property.
      if (ts.isPropertyAccessExpression(parent) && parent.name === node) {
        if (isStateMember(checker.getSymbolAtLocation(node))) {
          record(node.text, sf, node, "prop-read");
        }
      } else if (ts.isElementAccessExpression(parent) && parent.argumentExpression === node) {
        const t = checker.getTypeAtLocation(parent.expression);
        if (isStateMember(checker.getPropertyOfType(t, node.text))) {
          record(node.text, sf, node, "elem-read");
        }
      } else if (ts.isBindingElement(parent) && parent.propertyName === node) {
        if (isStateMember(checker.getSymbolAtLocation(node))) {
          record(node.text, sf, node, "destructure-read");
        }
      } else if (ts.isBindingElement(parent) && parent.name === node) {
        // `{ foo } = state` — the LOCAL's name is not the field's name;
        // ask the type of the binding pattern.
        const decl = parent.parent && parent.parent.parent;
        if (decl && ts.isVariableDeclaration(decl)) {
          const t = checker.getTypeAtLocation(decl.name);
          if (isStateMember(checker.getPropertyOfType(t, node.text))) {
            record(node.text, sf, node, "destructure-read");
          }
        }
      } else if (ts.isShorthandPropertyAssignment(parent) && parent.name === node) {
        const t = checker.getTypeAtLocation(parent.parent);
        if (isStateMember(checker.getPropertyOfType(t, node.text))) {
          record(node.text, sf, node, "shorthand-read");
        }
      }
    }
    ts.forEachChild(node, visit);
  })(sf);
}

const written = [...writtenBy.keys()].sort();
const orphans = written.filter((f) => (reads.get(f) || []).length === 0);
const internalOnly = written.filter((f) => {
  const all = reads.get(f) || [];
  return all.length > 0 && all.every((r) => r.file === "state.ts");
});

// ★ THE REDUCER-INTERNAL FIELDS, WITH THEIR REASON ★
// A field the reducer reads itself is working state. Each entry says
// WHY that is the right thing for THIS field — a new internal field
// has to earn its place here.
const INTERNAL_WITH_REASON = {
  currentSubTaskId: "the reducer needs to know which sub-task is open to stamp the next turn",
  historyCursor: "the prompt-history cursor walks the history array inside the reducer",
  panelInputBefore: "openPanel parks the input here so closePanel can put it back",
  streamingMode: "the text_delta parser needs to know whether the next delta is reply or thinking",
  tagLookahead: "the tag parser needs the tail of the previous delta to catch a split <think>",
  viewingSubagentId: "the view stack needs to know WHICH view is current to push the previous one",
};

// ----- 1. the census ----------------------------------------------------

test("R421: every field the reducer writes has a reader", () => {
  assert.deepEqual(
    orphans,
    [],
    "the reducer writes fields that nothing reads: " +
      orphans.map((f) => `${f} (by ${[...writtenBy.get(f)].join(", ")})`).join("; "),
  );
});

test("R421: the reducer-internal fields are the ones with a stated reason", () => {
  assert.deepEqual(
    internalOnly.slice().sort(),
    Object.keys(INTERNAL_WITH_REASON).sort(),
    "the set of reducer-internal fields changed — add the field WITH its reason here, " +
      "or wire it up",
  );
  for (const [field, reason] of Object.entries(INTERNAL_WITH_REASON)) {
    assert.ok(reason.length > 20, `the reason for "${field}" must say WHY`);
    assert.ok((reads.get(field) || []).length > 0, `${field} must have at least one read site`);
  }
});

test("R421: the state declares no field nobody writes AND nobody reads", () => {
  // ★ THE MIRROR DIRECTION ★ B30 asked "who reads what the reducer
  // writes?". This asks the same question the other way round: a
  // field the interface DECLARES that no arm writes and nobody reads
  // is a promise nobody keeps.
  //
  // A field written ONCE — by INITIAL — is a CONSTANT, not a promise:
  // `maxReconnectAttempts` is 10 and nothing changes it.
  const promises = [...declared]
    .filter((f) => !writtenBy.has(f) && (reads.get(f) || []).length === 0)
    .sort();
  assert.deepEqual(
    promises,
    [],
    "the State interface declares fields nobody writes and nobody reads: " + promises.join(", "),
  );
});

test("R421: the census instrument itself is not lying", () => {
  // ★ A count taken with the wrong instrument is a number nobody can
  // defend ★ The census must see the fields the product declares, it
  // must see a PROPERTY read in another file (`costBudget` in the
  // StatusBar), and it must NOT be fooled by a same-named local.
  //
  // ★ THE TRAP THAT MATTERS ★ `ConsentPrompt.tsx` has a local of its
  // own called `showHelp`, and that local is what made the state's
  // DEAD `showHelp` field look alive for a whole census — the field
  // was written by nobody and read by nobody, and the name-based
  // probe counted the local as its reader. The census resolves
  // symbols now, so a local is a local.
  assert.ok(declared.has("costBudget"), "the census must see the declared fields");
  assert.ok(
    (reads.get("costBudget") || []).some((r) => r.file.includes("StatusBar")),
    "the census must see a property read",
  );
  const readSites = [...reads.values()].flat();
  assert.ok(readSites.length >= 20, "the census must see a real number of read sites");
  assert.ok(
    !readSites.some((r) => r.file.includes("ConsentPrompt")),
    "a same-named LOCAL must never count as a reader of a state field",
  );
});

// ----- 2. the checkpoint menu: "empty" and "the fetch failed" ----------

test("R421: the checkpoint menu can say WHY the list is empty", () => {
  const menu = readFileSync(join(SRC, "components", "CheckpointMenu.tsx"), "utf8");
  assert.match(menu, /error\?:\s*string\s*\|\s*null/, "the menu must accept an error");
  const emptyBranch = menu.slice(menu.indexOf("checkpoints.length === 0"));
  assert.match(emptyBranch.slice(0, 600), /error\s*\?/, "the empty branch must render the error");
});

test("R421: the host passes the checkpoint failure to the menu", () => {
  const tui = readFileSync(join(SRC, "tui.tsx"), "utf8");
  assert.match(tui, /error=\{state\.checkpointsError\}/, "tui.tsx must hand the error to the menu");
});

// ----- 2b. the daemon's disconnect reason is shown ----------------------

test("R421: the status bar shows WHY the link died", () => {
  const bar = readFileSync(join(SRC, "components", "StatusBar.tsx"), "utf8");
  // `lastStderrTail` was the reducer's capture of the daemon's last
  // error, and NOTHING read it: the badge said "reconnecting (2/10)"
  // without saying what went wrong. The state's own documentation
  // promised the reason, so this pins the promise.
  assert.match(bar, /state\.lastStderrTail/, "the bar must render the daemon's last error");
});

// ----- 3. Ctrl+Shift+B actually goes back --------------------------------

test("R421: Ctrl+Shift+B loads the session it pops", () => {
  const tui = readFileSync(join(SRC, "tui.tsx"), "utf8");
  const at = tui.indexOf('key.ctrl && key.shift && (input === "b" || input === "B")');
  assert.ok(at > 0, "the Ctrl+Shift+B binding must exist");
  const branch = tui.slice(at, at + 2000);
  assert.match(
    branch,
    /\.request\(\s*"loadSession"/,
    "the popped view must reach the wire as a loadSession call",
  );
  assert.match(
    branch,
    /type:\s*"viewHistoryPop"/,
    "the stack must be popped once the load succeeds",
  );
  assert.match(
    branch,
    /kind\s*===\s*"subagent"\s*\?\s*\w+\.jobId\s*:\s*state\.sessionId/,
    "the session to load must come from the popped entry",
  );
});

// ----- 4. the notification hub offers no switch that suppresses nothing --

test("R421: the notification hub renders no switch for a host with no warnings", () => {
  const center = readFileSync(join(SRC, "components", "NotificationCenter.tsx"), "utf8");
  assert.match(
    center,
    /const hasSettings = toggleList\.length > 0;/,
    "the settings section must be gated on there BEING warning kinds",
  );
  assert.match(
    center,
    /hasSettings\s*&&\s*settingsExpanded/,
    "the toggle rows must not render without warning kinds",
  );
});

test("R421: the TUI supplies no warning kinds — it raises none", () => {
  const tui = readFileSync(join(SRC, "tui.tsx"), "utf8");
  assert.match(
    tui,
    /toggles=\{\[\]\}/,
    "the TUI must pass an empty toggle list: the four registered warning kinds " +
      "have no producer in the TUI, and the daemon has no notification RPC",
  );
  assert.doesNotMatch(tui, /setNotificationToggle/, "nothing may write a suppression switch");
});
