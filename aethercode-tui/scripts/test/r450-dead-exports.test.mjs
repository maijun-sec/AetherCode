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

// R450 — AN EXPORTED SYMBOL MUST HAVE A CALLER.
//
// ## The defect this gate was born from
//
// The TUI's component layer carried TWENTY-TWO exported symbols that no
// product code called.  They were kept alive by the TEST SUITE: the
// suites compile a shim that re-exports the helper and then assert on it.
// So `tsc` was happy (the symbol IS exported), the reachability analysis
// was happy (the FILE is reachable), and the suite was happy (it matched
// the text) -- while the product never called any of them.
//
// ★ AND THE SUITE WAS WRONG ABOUT THE PRODUCT ★
//
//   * `r169-pure-helpers.test.mjs` asserted twenty runtime cases about
//     `formatAgentLabel` / `formatEffortLabel` / `formatThemeLabel` /
//     `filterThemes`.  Every one of those helpers produced ONE flat
//     string; the components render the same information as SEPARATE
//     styled <Text> nodes, and in a different order.  ⇒ the suite was
//     green about a label grammar the user never saw.
//   * `r196-threads.test.mjs` asserted the exact row string
//     `"  t-1234  code-reviewer  5 msgs"`, while the picker renders a
//     row carrying the id tail, the updated-at stamp and the size.
//   * `t6-todo-board.test.mjs` "tested" `summaryOf` / `sortTodos` /
//     `clampFocus` by defining LOCAL COPIES of them inside the test
//     file.  A test of a copy passes even when the product's function
//     is broken -- and `summaryOf` was called by NO product code at all
//     (the host handed the panel `todoSummary={null}`).
//
// ⇒ **an exported symbol with no caller is a promise nobody keeps**, and
// a test that only the test can see is a test of the test's own idea of
// the product.
//
// ## The rule
//
// Every symbol exported from `src/components/**` must be referenced by
// another file in `src/**`.  The definition itself does not count, and a
// name that only appears in a comment does not count.
//
// ## The exemption, and why it needs an expiry
//
// A component that NOBODY can open cannot mislead anybody (R381's
// lesson), so the exports of the sixteen never-rendered components are
// exempt -- and the exemption is a LIST, not a blanket.  Each entry has
// to still be there: wire one of these up and this gate goes red and
// says the exemption is stale.  A silently-forgotten exception is worse
// than no exception at all.
//
// ## Three states, not two
//
//   0  OK           -- every exported symbol has a caller
//   1  BROKEN       -- a symbol is exported and nobody calls it
//   2  NOT MEASURED -- the tree could not be read (that is NOT a pass)
//
// ★ `node --test` collapses a failing FILE's exit code to 1, so the state
// is read from the gate's OWN output line (`NOT MEASURED: ...`), never from
// the runner's exit code.  What matters either way: a tree that could not
// be read FAILS the suite; it never comes back green.
//
// ## Self-test + reverse checks
//
// The classifier is exercised against hand-written cases, and the
// reverse checks run the gate's OWN measurement path against a mutated
// COPY of the tree (a second, approximate implementation would prove
// nothing).

import { test } from "node:test";
import assert from "node:assert/strict";
import {
  cpSync,
  existsSync,
  mkdirSync,
  readdirSync,
  readFileSync,
  rmSync,
  writeFileSync,
} from "node:fs";
import { dirname, join, relative, sep } from "node:path";
import { fileURLToPath } from "node:url";
import { analyzeReachability } from "./reachability.mjs";
import { stripComments } from "./strip-comments.mjs";

const HERE = dirname(fileURLToPath(import.meta.url));
const ROOT = join(HERE, "..", "..");
const SRC = join(ROOT, "src");

/**
 * The components nobody can open.
 *
 * <p>Measured on 2026-12-10 (R450) by `analyzeReachability`: thirteen
 * files that nothing imports, and three that are imported for their
 * registry but whose COMPONENT is never rendered.
 *
 * <p>— R453: the list is SHRINKING, one batch at a time — -- five of
 * the sixteen were the previous generation of a surface that is live
 * today (`components/UpdatePanel.tsx` + `src/updateInfo.ts`, and
 * `components/McpViewer.tsx`) and were kept alive by a test suite that
 * only they could satisfy.  The exemption list is not a place to park
 * a component forever: every entry here is waiting for its own round.
 *
 * <p>★ R381's `NOT_REACHABLE_BUT_IN_SCOPE` is a DIFFERENT list ★ -- it is
 * scoped to the components that carry a key hint or sit in the key
 * registry, so it is deliberately shorter (it misses
 * `PermissionModal.tsx`, which carries neither).  Two lists, two scopes,
 * no contradiction.
 *
 * <p>★ R457: this list is SHRINKING again ★ -- four of the eight were
 * deleted with the round that found each one's LIVE counterpart
 * (`TaskPanel` / `WelcomeBanner` / `StaleWarning` / `NotificationDetail`).
 * What is left is the consent trio (B49's).  The model picker used to
 * be on this list too -- it was the one exemption that was not a
 * consent dialog: the daemon published the catalog (`model/list`) and
 * served the write (`setModel`), and the renderer simply did not draw
 * it.  R458 wired it up, so it is gone from here.
 */
// ★ R477: THE LIST IS EMPTY ★ the consent trio was the last of it:
// three components nobody could open, each with a hand-written key
// hint.  R477 deleted them -- the daemon publishes the consent matrix
// now, and the mounted card (`Scrollback.tsx`'s `PermissionCard`)
// renders it.  ⇒ there is NO component left that a user cannot open,
// and this gate now says so.
const KNOWN_UNREACHABLE = [];

const EXPORT_DECL =
  /^\s*export\s+(?:async\s+)?(?:const|let|var|function|class|type|interface|enum)\s+([A-Za-z_$][\w$]*)/gm;
const EXPORT_LIST = /^\s*export\s*\{([^}]*)\}/gm;

/** The symbols a file exports. */
export function exportedSymbols(body) {
  const names = [];
  for (const m of body.matchAll(EXPORT_DECL)) names.push(m[1]);
  for (const m of body.matchAll(EXPORT_LIST)) {
    for (const part of m[1].split(",")) {
      const name = part
        .trim()
        .split(/\s+as\s+/)
        .pop()
        .trim();
      if (/^[A-Za-z_$][\w$]*$/.test(name)) names.push(name);
    }
  }
  return names;
}

/** The lines that DEFINE `name` -- they are not call sites. */
export function definitionLines(body, name) {
  const decl = new RegExp(
    "^\\s*(?:export\\s+)?(?:async\\s+)?(?:const|let|var|function|class|type|interface|enum)\\s+" +
      name.replace(/[$]/g, "\\$&") +
      "\\b",
  );
  const listed = new RegExp("^\\s*export\\s*\\{[^}]*\\b" + name.replace(/[$]/g, "\\$&") + "\\b");
  const lines = new Set();
  body.split("\n").forEach((ln, i) => {
    if (decl.test(ln) || listed.test(ln)) lines.add(i + 1);
  });
  return lines;
}

/** The `src/**` files, and their comment-stripped bodies. */
function readTree(srcRoot) {
  const files = [];
  const walk = (dir) => {
    for (const e of readdirSync(dir, { withFileTypes: true })) {
      const p = join(dir, e.name);
      if (e.isDirectory()) walk(p);
      else if (/\.tsx?$/.test(e.name)) files.push(p);
    }
  };
  walk(srcRoot);
  const bodies = new Map();
  for (const f of files) {
    bodies.set(f, stripComments(readFileSync(f, "utf-8")));
  }
  return bodies;
}

/**
 * Measure the dead exports of a tree.
 *
 * @param {string} srcRoot the `src/` directory to measure
 * @returns {{dead: Array<{name: string, owner: string}>, note: string|null}}
 */
export function findDeadExports(srcRoot) {
  if (!existsSync(srcRoot)) {
    return { dead: [], note: `the source tree ${srcRoot} could not be found` };
  }
  const bodies = readTree(srcRoot);

  // the component files the rule judges
  const compRoot = join(srcRoot, "components");
  if (!existsSync(compRoot)) {
    return { dead: [], note: `the component directory ${compRoot} could not be found` };
  }
  const compFiles = [...bodies.keys()]
    .filter((p) => p.startsWith(compRoot + sep))
    // the suites drop a `_...` shim into `src/` while they run
    .filter((p) => !p.split(sep).some((seg) => seg.startsWith("_")));

  const owners = new Map();
  for (const p of compFiles) {
    for (const name of exportedSymbols(bodies.get(p))) {
      if (!owners.has(name)) owners.set(name, p);
    }
  }

  const dead = [];
  for (const [name, owner] of [...owners.entries()].sort()) {
    const pattern = new RegExp("(?<![\\w$])" + name.replace(/[$]/g, "\\$&") + "(?![\\w$])");
    const defs = definitionLines(bodies.get(owner), name);
    let called = false;
    for (const [p, body] of bodies) {
      const lines = body.split("\n");
      for (let i = 0; i < lines.length; i++) {
        if (!pattern.test(lines[i])) continue;
        if (p === owner && defs.has(i + 1)) continue;
        called = true;
        break;
      }
      if (called) break;
    }
    if (!called) {
      dead.push({ name, owner: relative(srcRoot, owner).split(sep).join("/") });
    }
  }
  return { dead, note: null };
}

/** The component files that no user can open (measured, not claimed). */
export function unreachableComponents(root = ROOT) {
  const analysis = analyzeReachability(root);
  const rendered = new Set(analysis.reachableComponents.map((c) => c.rel));
  const imported = new Set(
    [...analysis.reachable].map((f) => relative(join(root, "src"), f).split(sep).join("/")),
  );
  const all = analysis.components.map((c) => c.rel);
  const out = [];
  for (const rel of all) {
    if (rendered.has(rel)) continue;
    out.push({ rel, imported: imported.has(rel) });
  }
  return out;
}

// =====================================================================
// 1. the classifier's own cases
// =====================================================================

test("R450: the classifier agrees with its hand-written cases", () => {
  const cases = [
    ["export const Foo = 1;\n", "Foo", false],
    ["export function Foo() {}\n", "Foo", false],
    ["export type Foo = number;\n", "Foo", false],
    ["const Foo = 1;\nexport { Foo };\n", "Foo", false],
    ["export const Foo = 1;\n// Foo is great\n", "Foo", false],
    ["export const Foo = 1;\nexport const Bar = Foo;\n", "Foo", true],
  ];
  for (const [source, name, hasCaller] of cases) {
    const body = stripComments(source);
    const defs = definitionLines(body, name);
    let called = false;
    body.split("\n").forEach((ln, i) => {
      if (called) return;
      if (defs.has(i + 1)) return;
      if (new RegExp("(?<![\\w$])" + name + "(?![\\w$])").test(ln)) called = true;
    });
    assert.equal(
      called,
      hasCaller,
      `case "${source.trim()}" -> expected called=${hasCaller}, got ${called}`,
    );
  }
});

// =====================================================================
// 2. the tree
// =====================================================================

test("R450: every exported symbol in the TUI's component layer has a caller", () => {
  const { dead, note } = findDeadExports(SRC);
  if (note) {
    console.error("NOT MEASURED: " + note);
    process.exit(2);
  }
  const exempt = new Set(KNOWN_UNREACHABLE);
  const offenders = dead.filter((d) => !exempt.has(d.owner));
  assert.deepEqual(
    offenders,
    [],
    "an exported symbol with no caller is a promise nobody keeps -- wire it up, or delete it",
  );
});

test("R450: the exemption list has no stale entry", () => {
  const measured = unreachableComponents(ROOT)
    .map((c) => c.rel)
    .sort();
  const listed = [...KNOWN_UNREACHABLE].sort();
  assert.deepEqual(
    measured,
    listed,
    "the set of components nobody can open has changed -- wire one of them up and remove it " +
      "from KNOWN_UNREACHABLE; if a new one appeared, register it (gap B52) or delete it",
  );
});

// =====================================================================
// 3. the reverse checks -- they run the gate's OWN measurement path
// =====================================================================

test("R450: reverse check -- a dead export turns the gate RED", () => {
  const tmp = join(ROOT, "tmp-r450-dead-exports");
  try {
    rmSync(tmp, { recursive: true, force: true });
    mkdirSync(tmp, { recursive: true });
    const src = join(tmp, "src");
    cpSync(SRC, src, { recursive: true });
    const probe = join(src, "components", "r450_dead_probe.tsx");
    writeFileSync(probe, "export const r450DeadProbe = () => null;\n", "utf-8");

    const { dead, note } = findDeadExports(src);
    assert.equal(note, null, "the mutated tree could not be measured: " + note);
    const names = dead.map((d) => d.name);
    assert.ok(
      names.includes("r450DeadProbe"),
      "a dead export did not turn the gate RED (measured " + names.length + " dead)",
    );

    // ... and a symbol WITH a caller must NOT be reported
    const user = join(src, "components", "r450_dead_probe_user.tsx");
    writeFileSync(
      user,
      "import { r450DeadProbe } from './r450_dead_probe';\n" +
        "export const used = r450DeadProbe;\n",
      "utf-8",
    );
    const second = findDeadExports(src);
    assert.equal(second.note, null);
    assert.ok(
      !second.dead.map((d) => d.name).includes("r450DeadProbe"),
      "a symbol with a caller was reported dead",
    );
  } finally {
    rmSync(tmp, { recursive: true, force: true });
  }
});
