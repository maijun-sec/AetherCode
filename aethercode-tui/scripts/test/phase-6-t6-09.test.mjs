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

// T-6-09 (Phase 6.2) -- the consent flow has ONE owner.
//
// ## WHAT THIS FILE PINS NOW
//
// T-6-09 pinned a TUI component: `components/consent/ConsentModal.tsx`,
// a ten-option modal with a category-aware wildcard pair, plus the pure
// helpers `buildOptions` / `shouldShowWildcard` /
// `deriveWildcardSubCategory`.
//
// R477 deleted it, because it was a SECOND COPY of one fact:
//
//   - the daemon had carried the ten-option consent matrix since
//     T-250..T-255, and it had NO production caller;
//   - the TUI kept its own key map and the desktop kept its own list of
//     labels, and the two had already drifted -- the TUI had no
//     scope-aware DENY and no wildcard pair at all, so the answers the
//     daemon published were UNREACHABLE in both clients.
//
// The daemon now publishes the matrix and the clients render it.  So the
// invariant this file used to test ("the modal builds the right ten
// options") now lives in TWO places:
//
//   - the BUILDER is the daemon's -- `ConsentOptionMatrix` (Java), pinned
//     by `ConsentOptionMatrixTest` and `ConsentMatrixR477Test`;
//   - the CLIENT renders what it was given and keeps NO builder of its
//     own -- THAT is what this file pins.
//
// ★ WHY "NO LOCAL BUILDER" IS A GATE AND NOT A COMMENT ★ the defect was
// never a bug report; it was two copies of one list that had drifted.
// A comment saying "do not build your own" is a promise; a gate that
// says "there is no builder in src/" is a fact.

import { test } from "node:test";
import assert from "node:assert/strict";
import { existsSync, readFileSync, readdirSync, statSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { codeOf } from "./strip-comments.mjs";

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, "..", "..");

const srcDir = join(root, "src");
const permissionDir = join(
  root,
  "..",
  "aethercode",
  "aethercode-permission",
  "src",
  "main",
  "java",
  "org",
  "aethercode",
  "permission",
);

/** Every `.ts` / `.tsx` file under `src/`. */
function sourceFiles(dir) {
  const out = [];
  for (const name of readdirSync(dir)) {
    const p = join(dir, name);
    if (statSync(p).isDirectory()) {
      out.push(...sourceFiles(p));
    } else if (/\.tsx?$/.test(name)) {
      out.push(p);
    }
  }
  return out;
}

/** Every `.java` file under the permission module. */
function javaFiles(dir) {
  const out = [];
  for (const name of readdirSync(dir)) {
    const p = join(dir, name);
    if (statSync(p).isDirectory()) {
      out.push(...javaFiles(p));
    } else if (name.endsWith(".java")) {
      out.push(p);
    }
  }
  return out;
}

// ----- 1. The component is gone --------------------------------------

test("T-6-09: the TUI's ConsentModal.tsx is GONE (R477)", () => {
  const path = join(srcDir, "components", "consent", "ConsentModal.tsx");
  assert.equal(
    existsSync(path),
    false,
    "src/components/consent/ConsentModal.tsx is back — it was a SECOND copy of " +
      "the daemon's consent matrix, and the two had already drifted",
  );
});

// ----- 2. The client keeps NO builder of its own ----------------------

test("T-6-09: the TUI has NO local consent-matrix builder", () => {
  // The three helpers the deleted component exported.  A client that
  // builds the answers itself is a client that can offer answers the
  // daemon never published.
  const BUILDERS = ["buildOptions", "shouldShowWildcard", "deriveWildcardSubCategory"];
  const offenders = [];
  for (const file of sourceFiles(srcDir)) {
    const code = codeOf(readFileSync(file, "utf-8"), file);
    for (const name of BUILDERS) {
      if (code.includes(name)) {
        offenders.push(`${file.replace(root + "\\", "")}: ${name}`);
      }
    }
  }
  assert.deepEqual(
    offenders,
    [],
    "the TUI must NOT build the consent matrix itself — the daemon publishes " +
      "it and the client renders it (a second copy is how the two drifted): " +
      offenders.join(", "),
  );
});

test("T-6-09: the client reads the published matrix through ONE module", () => {
  const path = join(srcDir, "permissionOptions.ts");
  assert.ok(existsSync(path), "missing src/permissionOptions.ts");
  const src = readFileSync(path, "utf-8");
  assert.match(src, /export function readPermissionOptions/);
  assert.match(src, /export function findOptionByHotkey/);
  // and the card asks THAT module -- not a private reader of its own.
  const card = readFileSync(join(srcDir, "components", "Scrollback.tsx"), "utf-8");
  assert.match(card, /from "\.\.\/permissionOptions\.js"/);
});

// ----- 3. The daemon's builder is the only one ------------------------

test("T-6-09: ONE class in the permission module builds the matrix", () => {
  // ★ THE SINGLE OWNER ★ the builder is a fact about the ANSWERS, and
  // there must be exactly one place that decides what the answers are.
  const builders = [];
  for (const file of javaFiles(permissionDir)) {
    const src = readFileSync(file, "utf-8");
    if (/(List|Collection)\s*<\s*ConsentOption\s*>/.test(src) && /\breturn\b/.test(src)) {
      builders.push(file.replace(permissionDir + "\\", ""));
    }
  }
  // ★ R493: TWO OWNERS, TWO QUESTIONS ★ the consent matrix answers
  // "may this tool call happen" (ten answers about a tool rule); the plan
  // matrix answers "is this the plan you want" (three answers about one
  // plan).  ★ Two builders are acceptable ONLY because they answer
  // DIFFERENT questions -- and "different" is not taken on faith below: the
  // answers themselves are compared.
  assert.deepEqual(
    [...builders].sort(),
    ["prompt\\ConsentOptionMatrix.java", "prompt\\PlanOptionMatrix.java"].sort(),
    "exactly two classes may hand out ConsentOption lists -- the consent " +
      "answers (ConsentOptionMatrix) and the plan answers (PlanOptionMatrix); " +
      "a third builder is a second answer set: " +
      builders.join(", "),
  );

  // ★ AND THE TWO SETS REALLY ARE DIFFERENT ★ measured on the CODE
  //   (the comments are stripped), so a javadoc that merely mentions a plan
  //   cannot satisfy this.
  const labelsOf = (file) => {
    const src = codeOf(readFileSync(file, "utf-8"), file);
    // ★ ONLY SINGLE-LINE LITERALS ★ Java's string concatenation
    //   ("a" + x + "b") makes the naive quote pairing swallow the code
    //   BETWEEN two literals, so a raw scan yields giant multi-line
    //   "labels" that are really source code.  Those are dropped here:
    //   what this check is about is the ANSWERS, and an answer is one
    //   literal.
    return [...src.matchAll(/"([^"]+)"/g)].map((m) => m[1]).filter((l) => !l.includes("\n"));
  };
  const planLabels = labelsOf(join(permissionDir, "prompt", "PlanOptionMatrix.java"));
  const consentLabels = labelsOf(join(permissionDir, "prompt", "ConsentOptionMatrix.java"));
  assert.ok(
    planLabels.some((label) => /plan/i.test(label)),
    "the plan matrix must publish answers that are about plans",
  );
  assert.ok(
    !consentLabels.some((label) => /plan/i.test(label)),
    "the consent matrix answers about tool rules -- a 'plan' answer in there " +
      "would mean the two matrices answer the same question",
  );
});
