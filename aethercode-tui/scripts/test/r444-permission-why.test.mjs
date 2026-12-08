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

// R444 — WHY the daemon is asking.
//
// ## The promise that was not kept
//
// The engine has carried a rule table since T-233/T-234: it knows which rules
// fired for a call and which categories they emit. The `permission_request`
// payload carried only `riskLevel` — so the user was told "high" and never
// told which rule made it high.
//
// The TUI even had a component rendering a "Matched rules" section
// (`src/components/ConsentPrompt.tsx`) — from a field that never arrived, in
// a component nothing imports. The card that IS mounted
// (`src/components/Scrollback.tsx`'s `PermissionCard`) had no such section at
// all.
//
// ## Three states, not two
//
// The daemon publishes the fields only when it classified the call, and an
// EMPTY list is an answer of its own:
//
//   - absent → nobody classified this call (or the daemon predates R444)
//     → the card shows NO explanation, because an empty "why" would read as
//     "no rule matched" for a call nobody looked at;
//   - present and empty → the table ran and no rule fired;
//   - present and non-empty → the rules that fired.
//
// ## The gate reads the REAL module
//
// The decision of what the card says lives in `src/permissionWhy.ts` — a pure
// module, so this gate can import the shipping code instead of
// re-implementing it (a second implementation is a second truth, and it is
// exactly what drifts).

import { test } from "node:test";
import assert from "node:assert/strict";
import { existsSync, readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";
import { codeOf } from "./strip-comments.mjs";

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, "..", "..");

const read = (rel) => readFileSync(join(root, rel), "utf8");
const readCode = (rel) => codeOf(read(rel));
const readRepo = (rel) => readFileSync(join(root, "..", rel), "utf8");

/** Load a REAL module out of `src/` (the gate must not re-implement it). */
const loadTs = async (name) => {
  const { build } = await import("esbuild");
  const { mkdtempSync, rmSync } = await import("node:fs");
  const { tmpdir } = await import("node:os");
  const dir = mkdtempSync(join(tmpdir(), `r444-${name}-`));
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

const why = await loadTs("permissionWhy");
// ★ REACHABILITY IS MEASURED ★ the module that walks the import graph
// from the entry points — "is this component in the app?" is a
// measurement, not a claim.
const { analyzeReachability } = await import("./reachability.mjs");
const reach = analyzeReachability();
const inApp = (rel) => reach.reachable.has(join(reach.srcRoot, rel));

/* ================================================================== *
 * The three states.
 * ================================================================== */

test("R444: a payload with rules yields the rules and the categories", () => {
  const w = why.readPermissionWhy({
    matchedRules: ["shell.destructive"],
    categories: ["shell.command", "shell.destructive"],
  });
  assert.deepEqual(w.matchedRules, ["shell.destructive"]);
  assert.deepEqual(w.categories, ["shell.command", "shell.destructive"]);
});

test("R444: ★ an ABSENT field stays UNDEFINED (nobody classified the call)", () => {
  // ★ NOT [] ★ an empty list says "the table ran and matched nothing" —
  // a different fact, and the card draws a different sentence for each.
  const w = why.readPermissionWhy({});
  assert.equal(w.matchedRules, undefined);
  assert.equal(w.categories, undefined);
  assert.equal(why.readPermissionWhy(null).matchedRules, undefined);
});

test("R444: a published but EMPTY list stays an empty list", () => {
  const w = why.readPermissionWhy({ matchedRules: [], categories: [] });
  assert.deepEqual(w.matchedRules, []);
  assert.deepEqual(w.categories, []);
  // and it is NOT the same as "not published"
  assert.notEqual(w.matchedRules, undefined);
});

test("R444: a payload that is not a list of strings is NOT published", () => {
  // a rule id that is not a string is not a rule id — and a payload whose
  // field is not a list is a protocol violation, not a verdict.
  assert.equal(
    why.readPermissionWhy({ matchedRules: "shell.destructive" }).matchedRules,
    undefined,
  );
  assert.equal(why.readPermissionWhy({ matchedRules: [1, 2] }).matchedRules, undefined);
});

/* ================================================================== *
 * The sentence.
 * ================================================================== */

test("R444: no verdict means NO line at all", () => {
  assert.equal(why.permissionWhyLine({ matchedRules: undefined }), null);
});

test("R444: an empty list says 'no specific rule matched'", () => {
  assert.equal(why.permissionWhyLine({ matchedRules: [] }), "no specific rule matched");
});

test("R444: the line names the rules AND the categories", () => {
  const line = why.permissionWhyLine({
    matchedRules: ["shell.destructive"],
    categories: ["shell.command", "shell.destructive"],
  });
  assert.match(line, /shell\.destructive/);
  assert.match(line, /shell\.command/);
});

/* ================================================================== *
 * The DAEMON publishes it.
 * ================================================================== */

test("R444: the daemon publishes the rules and the categories on the ask", () => {
  const java = readRepo(
    "aethercode/aethercode-protocol/src/main/java/org/aethercode/protocol/methods/AetherCodeMethods.java",
  );
  assert.match(java, /payload\.put\("categories"/, "the ask must publish the categories");
  assert.match(java, /payload\.put\("matchedRules"/, "the ask must publish the matched rules");
});

test("R444: ★ the verdict travels through a field the ask CONSUMES", () => {
  const java = readRepo(
    "aethercode/aethercode-protocol/src/main/java/org/aethercode/protocol/methods/AetherCodeMethods.java",
  );
  // ★ READ-AND-CLEAR ★ a field that is only SET would leak into the next
  // ask — and the next ask would be told it matched rules it never ran.
  assert.match(
    java,
    /pendingExplanation\.getAndSet\(null\)/,
    "the ask must READ-AND-CLEAR the verdict — a field that is only set " +
      "would leak into the next ask",
  );
});

test("R444: the prompter asks through the wrapper that carries the verdict", () => {
  const java = readRepo(
    "aethercode/aethercode-protocol/src/main/java/org/aethercode/protocol/permissions/JsonRpcPermissionPrompter.java",
  );
  const methods = readRepo(
    "aethercode/aethercode-protocol/src/main/java/org/aethercode/protocol/methods/AetherCodeMethods.java",
  );
  // ★ NOT A DIFFERENT OVERLOAD ★ calling an overload of askPermission
  // directly bypasses every stub that overrides the five-argument one, and
  // the only symptom is a timeout (R388m's Lesson 1350).
  const call = java.slice(java.indexOf("methods.askPermission"));
  const args = call.slice(0, call.indexOf(");"));
  assert.match(
    args,
    /askPermissionWithConsentOptions\(/,
    "the prompter must ask through the ONE wrapper — R477 made it the wrapper " +
      "that carries the consent matrix too — calling a different overload " +
      "silently bypasses every stub",
  );
  assert.match(args, /why/, "the prompter must hand the rule table's verdict to the ask");
  // ★ AND THE CHAIN MUST STILL END AT THE OVERRIDABLE METHOD ★ R444 pinned
  // the ENTRY of the chain.  R477 added a wrapper ABOVE it (the consent
  // matrix), so the entry alone no longer says the ask reaches the stub —
  // the END of the chain is the property, and it is now pinned too.
  assert.match(
    methods,
    /return askPermissionWithDeadline\(runId, toolName, input, reason, riskLevel, timeoutMs\);/,
    "the consent wrapper must delegate to the deadline wrapper",
  );
  assert.match(
    methods,
    /return askPermission\(runId, toolName, input, reason, riskLevel\);/,
    "the wrapper chain must END at the five-argument askPermission — that is " +
      "the method every stub overrides",
  );
});

test("R444: the prompter consults the rule table", () => {
  const java = readRepo(
    "aethercode/aethercode-protocol/src/main/java/org/aethercode/protocol/permissions/JsonRpcPermissionPrompter.java",
  );
  const owner = readRepo(
    "aethercode/aethercode-permission/src/main/java/org/aethercode/permission/CategoryMatcher.java",
  );
  // ★ R477: THE TABLE HAS ONE OWNER ★ the prompter used to hold its own
  // static RiskCategorizer; the table now lives in the permission module
  // (CategoryMatcher) and everybody asks THAT one.
  assert.match(
    java,
    /CategoryMatcher\.categorize\(/,
    "the prompter must consult the ONE rule table, through its owner",
  );
  assert.doesNotMatch(
    java,
    /new RiskCategorizer\(\)/,
    "the prompter must not build a rule table of its own — two tables would " +
      "answer two different questions",
  );
  assert.match(owner, /new RiskCategorizer\(\)/, "the owner must hold the ONE rule table");
});

/* ================================================================== *
 * The LIVE surface shows it.
 * ================================================================== */

test("R444: the mounted card shows the why", () => {
  const code = readCode("src/components/Scrollback.tsx");
  assert.match(
    code,
    /from "\.\.\/permissionWhy\.js"/,
    "the card must import the ONE sentence — a private copy would be a second truth",
  );
  assert.match(code, /permissionWhyLine\(/, "the card must render the why line");
  // and the LINE it renders is the one the module owns
  assert.match(
    code,
    /whyLine\s*\?\s*\(?\s*<Text/,
    "the card must show the why line when there is one",
  );
});

test("R444: the TUI reads the verdict off the payload", () => {
  const code = readCode("src/tui.tsx");
  assert.match(code, /from "\.\/permissionWhy\.js"/, "tui.tsx must import the reader");
  assert.match(code, /readPermissionWhy\(/, "tui.tsx must read the verdict");
  assert.match(code, /matchedRules:\s*why\.matchedRules/, "the ask must carry the rules");
  assert.match(code, /categories:\s*why\.categories/, "the ask must carry the categories");
});

test("R444: ★ the card that shows it is the MOUNTED one", () => {
  // `src/components/ConsentPrompt.tsx` has a "Matched rules" section —
  // but the component is not in the app's import graph, so it never
  // renders. The mounted card is the one in `Scrollback.tsx`.
  //
  // ★ REACHABILITY IS MEASURED, NOT CLAIMED ★ `reachability.mjs` walks
  // the import graph from the entry points; the two `_t7_14_*` helper
  // files import the dead consent modal, so a raw "who imports it" scan
  // would report an importer and conclude the opposite. What matters is
  // whether the APP can reach it.
  const inApp = (rel) => reach.reachable.has(join(reach.srcRoot, rel));

  // ★ R477: THE DEAD ONES ARE GONE ★ they used to be "not reachable",
  // which is a WEAKER statement: a file that is not reachable is still
  // there, still exported, and still a promise nobody keeps.  R477
  // deleted them -- the daemon publishes the consent matrix now, and
  // the card that renders it is the mounted one.
  for (const dead of [
    "components/ConsentPrompt.tsx",
    "components/PermissionModal.tsx",
    "components/consent/ConsentModal.tsx",
  ]) {
    assert.equal(
      existsSync(join(reach.srcRoot, dead)),
      false,
      `${dead} is back -- it is a component no user can open`,
    );
  }

  // and the card the user actually sees IS in the app
  assert.equal(
    inApp("components/Scrollback.tsx"),
    true,
    "the scrollback must be reachable from the entry points — that is the " +
      "surface the explanation lands on",
  );
});
