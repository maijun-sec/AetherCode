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

// R501 - the checkpoint KIND reaches every client.
//
// ## What was missing
//
// The daemon publishes a checkpoint's `kind` ("turn" / "cancel") on the
// wire - `AetherCodeMethods.checkpointsList` has done so since R403.
// The desktop renders it (`checkpoint-kind-<id>` badge). The TUI did
// not, and it could not:
//
//   * the row shape was declared TWICE - once in
//     `components/CheckpointMenu.tsx`, once inline in `state.ts`;
//   * NEITHER declaration had a `kind` field;
//   * so the TUI could not tell "a new turn starts here" from "the run
//     was stopped here", and a cancel point looked like an ordinary one.
//
// The peer's review named three places (the row type, the store's
// inline shape, the normaliser). There were FOUR: the line-mode
// renderer builds its rows straight from the daemon's raw payload, so
// it never went through the normaliser either.
//
// ## The root cause, and the fix's shape
//
// Two declarations of one shape drift - that is R373's lesson, and
// R373 already fixed this exact shape of bug for the workflow list by
// moving the row into a LEAF module (`workflowRows.ts`) that both sides
// import. R501 does the same thing for the checkpoint row: the shape,
// the rule for reading the kind, and the wording all live in
// `checkpointRows.ts`.
//
// The pure parts are tested BEHAVIOURALLY - the leaf module is
// compiled and imported, then run. A source pin can only see that the
// code mentions a field; running it shows that the value survives.
//
// ## What this gate pins
//
//   * the kind survives the normaliser;
//   * an ABSENT kind means "turn" (an older daemon only had turn
//     points) - that is a fact, not a guess;
//   * an UNKNOWN kind is carried VERBATIM and shown as unknown - it is
//     never quietly mapped to "turn";
//   * the row shape is declared ONCE;
//   * BOTH renderers show the kind, with the SAME wording;
//   * the daemon publishes it and the desktop shows it too.

import { test } from "node:test";
import assert from "node:assert/strict";
import { existsSync, mkdirSync, readFileSync } from "node:fs";
import { spawnSync } from "node:child_process";
import { dirname, join } from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";
import { codeOf } from "./strip-comments.mjs";
import { javaCode } from "./java-strip.mjs";

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, "..", "..");
const repo = join(root, "..");
const tmp = join(root, "tmp-r501-checkpoint-kind");

const readSrc = (...parts) =>
  codeOf(readFileSync(join(root, "src", ...parts), "utf-8"), parts.join("/"));

const rowsSrc = readSrc("checkpointRows.ts");
const stateSrc = readSrc("state.ts");
const tuiSrc = readSrc("tui.tsx");
const lineSrc = readSrc("line.ts");
const menuSrc = readSrc("components", "CheckpointMenu.tsx");

// ★ R502: the RAW sources, comments included ★ `codeOf` strips comments,
// so a pin about WHERE A COMMENT LIVES cannot be written against it - it
// would pass no matter what the comment said.
const rowsRaw = readFileSync(join(root, "src", "checkpointRows.ts"), "utf-8");
const tuiRaw = readFileSync(join(root, "src", "tui.tsx"), "utf-8");

const methodsPath = join(
  repo,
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
const storePath = join(
  repo,
  "aethercode",
  "aethercode-core",
  "src",
  "main",
  "java",
  "org",
  "aethercode",
  "core",
  "transcript",
  "CodeCheckpointStore.java",
);
const methodsCode = javaCode(readFileSync(methodsPath, "utf-8"));
const storeCode = javaCode(readFileSync(storePath, "utf-8"));

const desktopMenu = codeOf(
  readFileSync(
    join(repo, "aethercode-desktop", "src", "components", "CheckpointMenu.tsx"),
    "utf-8",
  ),
  "CheckpointMenu.tsx",
);

/**
 * Bounded extraction by BRACE MATCHING - never a character window.
 *
 * A loose needle over a whole file matches the WRONG function: `line.ts`
 * has three panels with a column headed "kind", and a check that reads
 * the whole file passes on a tree where the checkpoint panel lost its
 * column. That hole was real - the first version of this gate was green
 * with the column deleted.
 */
function fnBody(src, header) {
  const at = src.search(header);
  assert.notEqual(at, -1, `fnBody(): header not found: ${header}`);
  const open = src.indexOf("{", at);
  assert.notEqual(open, -1, `fnBody(): no opening brace after ${header}`);
  let depth = 0;
  for (let i = open; i < src.length; i++) {
    if (src[i] === "{") depth++;
    else if (src[i] === "}" && --depth === 0) return src.slice(open, i + 1);
  }
  throw new Error(`fnBody(): unbalanced braces after ${header}`);
}

// --- compile the leaf module so it can be RUN ------------------------------

if (existsSync(tmp)) {
  if (process.platform === "win32") spawnSync("cmd", ["/c", "rmdir", "/s", "/q", tmp]);
  else spawnSync("rm", ["-rf", tmp]);
}
mkdirSync(tmp, { recursive: true });

const tscBin = join(root, "node_modules", ".bin", process.platform === "win32" ? "tsc.cmd" : "tsc");
const compile = spawnSync(
  `"${tscBin}"`,
  [
    "--outDir",
    join(tmp, "out"),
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
    `"${join(root, "src", "checkpointRows.ts")}"`,
  ],
  { encoding: "utf-8", shell: true },
);
if (compile.status !== 0) {
  console.error("tsc failed:\n" + compile.stdout + "\n" + compile.stderr);
  process.exit(1);
}

const rowsMod = await import(pathToFileURL(join(tmp, "out", "checkpointRows.js")).href);
const { checkpointKindOf, checkpointKindLabel, checkpointKindIsKnown, normalizeCheckpointRow } =
  rowsMod;

/* ================================================================== *
 * 1. The pure parts - run them.
 * ================================================================== */

test("the kind survives the normaliser", () => {
  const cancel = normalizeCheckpointRow({ id: "cp-1", kind: "cancel", summary: "s" });
  assert.equal(cancel.kind, "cancel", "a cancel point must stay a cancel point");
  const turn = normalizeCheckpointRow({ id: "cp-2", kind: "turn", summary: "s" });
  assert.equal(turn.kind, "turn", "a turn point must stay a turn point");
});

test("an ABSENT kind means 'turn' - an older daemon only had turn points", () => {
  // The store's own pre-R403 constructor defaults the kind to "turn",
  // so "turn" is the truthful reading of an absent kind, not a guess.
  assert.equal(checkpointKindOf({}), "turn");
  assert.equal(checkpointKindOf({ kind: null }), "turn");
  assert.equal(checkpointKindOf({ kind: "  " }), "turn");
  assert.equal(checkpointKindOf(null), "turn");
});

test("an UNKNOWN kind is carried verbatim - never quietly mapped to 'turn'", () => {
  // A newer daemon may send a kind this build does not know. Mapping it
  // to "turn" would claim "a new turn starts here" about a point that
  // is something else.
  assert.equal(checkpointKindOf({ kind: "checkpoint" }), "checkpoint");
  assert.equal(checkpointKindOf({ kind: "future" }), "future");
  assert.equal(checkpointKindIsKnown("future"), false);
  assert.equal(checkpointKindIsKnown("turn"), true);
  assert.equal(checkpointKindIsKnown("cancel"), true);
});

test("the label says 'unknown' rather than lying", () => {
  assert.equal(checkpointKindLabel("turn"), "turn");
  assert.equal(checkpointKindLabel("cancel"), "stopped here");
  // A sentence - not a blank (which reads as "nothing to say") and not
  // "turn" (which is a lie).
  const unknown = checkpointKindLabel("future");
  assert.ok(unknown.includes("unknown"), "an unknown kind must say so: " + unknown);
  assert.ok(unknown.includes("future"), "the unknown label must name the kind: " + unknown);
  assert.notEqual(unknown, "turn");
});

/* ================================================================== *
 * 2. The row shape is declared ONCE.
 * ================================================================== */

test("the leaf module owns the row type", () => {
  assert.match(rowsSrc, /export interface CheckpointRow/);
  assert.match(rowsSrc, /kind:\s*string/);
});

test("the Ink component does NOT declare its own row type", () => {
  // Two declarations of "a checkpoint" drifted, and the drift was the
  // defect: the daemon's kind reached neither of them.
  assert.doesNotMatch(
    menuSrc,
    /export interface CheckpointRow/,
    "the row type must live in checkpointRows.ts, not in the component",
  );
});

test("the store does NOT declare an inline row shape", () => {
  assert.doesNotMatch(
    stateSrc,
    /checkpoints:\s*Array<\s*\{/,
    "state.ts must not declare a second shape of 'a checkpoint'",
  );
  assert.match(
    stateSrc,
    /checkpoints:\s*CheckpointRow\[\]/,
    "the store must use the shared row type",
  );
  assert.match(stateSrc, /from "\.\/checkpointRows\.js"/);
});

test("the normaliser lives in the leaf module, not in tui.tsx", () => {
  assert.doesNotMatch(
    tuiSrc,
    /function normalizeCheckpointRow\(/,
    "the normaliser must live in checkpointRows.ts",
  );
  assert.match(tuiSrc, /normalizeCheckpointRow/);
  assert.match(tuiSrc, /from "\.\/checkpointRows\.js"/);
});

test("the note that explains the move went WITH the function", () => {
  // ★ R502: R501 moved the normaliser to the leaf module and LEFT ITS
  // JAVADOC BEHIND ★ the explanation stayed in `tui.tsx`, where it ended
  // up documenting the NEXT function in the file - a grant-row normaliser
  // whose comment talked about checkpoints. A comment that stays behind
  // when its subject moves does not stay harmless: it describes the
  // wrong function, and nothing says so.
  assert.doesNotMatch(
    tuiRaw,
    /the checkpoint row's normaliser MOVED HERE/,
    "the explanation of the move must live with the normaliser, not above the next function",
  );
  assert.match(
    rowsRaw,
    /the checkpoint row's normaliser MOVED HERE/,
    "the explanation must live in the leaf module, next to the function it explains",
  );
});

/* ================================================================== *
 * 3. BOTH renderers show the kind.
 * ================================================================== */

test("the Ink panel shows the kind", () => {
  // ★ THE NEEDLE IS THE CALL, NOT THE NAME ★ A check that only looks for
  // `checkpointKindLabel` is satisfied by the IMPORT line - and a panel
  // that imports the helper and never calls it passes. That hole was
  // real: the reverse check that empties the badge stayed GREEN.
  assert.match(
    menuSrc,
    /checkpointKindLabel\(c\.kind\)/,
    "the panel must BUILD the badge from the shared wording",
  );
  assert.match(menuSrc, /\$\{kindBadge\}/, "the panel must RENDER the badge");
  assert.match(menuSrc, /from "\.\.\/checkpointRows\.js"/);
});

test("the badge comes BEFORE the summary", () => {
  // fitRow clips from the RIGHT. A badge at the end would be the first
  // thing clipped away - and the badge is the part that tells the user
  // WHICH point they are looking at.
  //
  // ★ The check is on the TEMPLATE, not on the order the two values are
  // BUILT in. ★ A row that builds the badge first and then appends it
  // AFTER the summary passes a "built before" check and still clips the
  // badge away - which is the defect this pin exists to catch.
  const badge = menuSrc.indexOf("${kindBadge}");
  assert.ok(badge > 0, "the panel must render the badge");
  const summary = menuSrc.indexOf("c.summary || ");
  assert.ok(summary > 0, "the panel must still render the summary");
  assert.ok(badge < summary, "the badge must be rendered BEFORE the summary");
});

test("the LINE renderer shows the kind too - it is the FOURTH place", () => {
  // The line renderer builds its rows straight from the raw payload, so
  // it never went through the Ink side's normaliser.
  //
  // ★ THE CHECK IS SCOPED TO THIS PANEL ★ `line.ts` has three panels
  // with a column headed "kind" (memory, checkpoints, worktrees) - a
  // loose needle matches the other two and the check passes on a tree
  // where the checkpoint panel lost its column. That hole was real: the
  // first version of this check was green with the column deleted.
  const panel = fnBody(lineSrc, /async function panelCheckpoints\(/);
  assert.match(panel, /checkpointKindOf/);
  assert.match(panel, /checkpointKindLabel/);
  assert.match(panel, /header:\s*"kind"/, "the checkpoint panel needs a column for the kind");
});

test("both renderers use the SAME wording", () => {
  // One copy of the wording: a point cannot be described one way in the
  // Ink panel and another way in the line renderer.
  assert.doesNotMatch(
    menuSrc,
    /kind\s*===\s*["']cancel["']\s*\?/,
    "the panel must not spell the wording out again",
  );
  assert.doesNotMatch(
    lineSrc,
    /kind\s*===\s*["']cancel["']\s*\?/,
    "the line renderer must not spell the wording out again",
  );
});

/* ================================================================== *
 * 4. The daemon publishes it; the desktop shows it.
 * ================================================================== */

test("the daemon puts the kind on the wire", () => {
  assert.match(methodsCode, /row\.put\("kind"/, "checkpointsList must publish the kind");
});

test("the daemon has exactly two kinds", () => {
  assert.match(storeCode, /KIND_TURN\s*=\s*"turn"/);
  assert.match(storeCode, /KIND_CANCEL\s*=\s*"cancel"/);
});

test("the desktop shows the kind - and does not claim an unknown one is a turn", () => {
  // ★ THE NEEDLE IS THE CALL ★ see the note on the Ink panel's check.
  assert.match(desktopMenu, /checkpointKindLabel\(p\.kind\)/);
  assert.doesNotMatch(
    desktopMenu,
    /p\.kind\s*===\s*['"]cancel['"]\s*\?/,
    "the desktop must not spell the wording out again",
  );
  assert.match(
    desktopMenu,
    /return\s+['"]未知类型['"]/,
    "an unknown kind must be labelled as unknown, not as a turn",
  );
});
