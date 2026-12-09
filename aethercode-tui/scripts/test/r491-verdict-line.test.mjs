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

// R491 - THE REASON TRAVELS WITH THE TURN, AND THE VERDICT-LEVEL BIT IS READ.
//
// ## The two gaps
//
// 1. The register's row 145: the header's verdict chip carried the REASON as
//    its TAIL, and a narrow terminal drops a chip's tail first -- so the
//    reason, the one part the user needs exactly when the verdict looks
//    wrong, was the FIRST thing to disappear.
//
// 2. The register's row 147: the daemon's answer to "did EITHER axis
//    recognise something?" was not on the wire at all, and a client cannot
//    derive it: the LABEL is the DOMAIN axis's kind, so a turn the
//    CAPABILITY axis recognised while the domain axis did not still reads
//    "未识别" -- while it holds the write channel.
//
// => The reason moves into the scrolling area, where it belongs to the turn
//    it explains, and the daemon's own verdict-level bit travels with it.
//
// ## What is measured here
//
//   1. the reader reads the bit in THREE states (absent / yes / no);
//   2. the turn's line carries the reason AND the bit;
//   3. the chip carries the "what" only -- the reason is no longer its tail;
//   4. the line and the chip word the same verdict from ONE source.
//
// The cross-language wiring (the daemon publishing the bit, the TUI asking
// for the turn's line) is held by `scripts/check-verdict-recognized.py`.

import { test } from "node:test";
import assert from "node:assert/strict";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { loadTsModule } from "./load-ts-module.mjs";

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, "..", "..");

const verdict = await loadTsModule(root, "src/verdictRows.ts");
const stateMod = await loadTsModule(root, "src/state.ts");

/** The daemon's answer, with a verdict. */
function answer(over = {}) {
  return {
    intent: "code_change",
    intentLabel: "代码生成",
    intentReason: "implementation verb: create the",
    intentRecognized: true,
    profile: "builder",
    profileLabel: "写代码",
    profileOverride: null,
    ...over,
  };
}

// =====================================================================
// 1. the reader -- THREE states, not two
// =====================================================================

test("R491: the reader reads the verdict-level bit", () => {
  const v = verdict.readVerdict(answer());
  assert.equal(v.intentRecognized, true);
});

test("R491: the daemon's NO is a NO, not an absence", () => {
  const v = verdict.readVerdict(answer({ intentRecognized: false }));
  assert.equal(v.intentRecognized, false);
});

test("R491: an ABSENT bit stays absent -- an older daemon is not a 'no'", () => {
  // ★ THREE STATES ★ absent means "the daemon did not say", which is NOT
  // the same answer as "the daemon said no". A reader that turns an absent
  // bit into a "no" tells the user "nothing was recognised" about a daemon
  // that never spoke.
  const v = verdict.readVerdict(answer({ intentRecognized: undefined }));
  assert.equal(v.intentRecognized, null);
  // and a bit of the wrong TYPE is absent too -- not coerced.
  const w = verdict.readVerdict(answer({ intentRecognized: "true" }));
  assert.equal(w.intentRecognized, null);
});

test("R491: an empty verdict has no bit", () => {
  assert.equal(verdict.EMPTY_VERDICT.intentRecognized, null);
});

// =====================================================================
// 2. the turn's own line -- the reason travels WITH the turn
// =====================================================================

test("R491: the turn's line carries the reason", () => {
  // ★ THE PART THAT WAS DROPPED FIRST ★ the reason used to be the chip's
  // tail, and a narrow terminal drops the tail. It now belongs to the turn.
  const v = verdict.readVerdict(answer());
  const line = verdict.verdictTurnLine(v);
  assert.ok(line, "the turn must have a line: " + line);
  assert.ok(line.includes("implementation verb"), "the reason is missing: " + line);
});

test("R491: the turn's line carries the verdict-level answer", () => {
  const v = verdict.readVerdict(answer({ intentRecognized: false }));
  const line = verdict.verdictTurnLine(v);
  assert.ok(line.includes("recognized: no"), "the answer is missing: " + line);
});

test("R491: the turn's line says YES when the daemon said yes", () => {
  const v = verdict.readVerdict(answer({ intentRecognized: true }));
  const line = verdict.verdictTurnLine(v);
  assert.ok(line.includes("recognized: yes"), "the answer is missing: " + line);
});

test("R491: a verdict with nothing to say has NO line", () => {
  assert.equal(verdict.verdictTurnLine(verdict.EMPTY_VERDICT), null);
  // a verdict-shaped answer whose only content is the bit still has a line
  // -- the bit IS something to say.
  const onlyBit = verdict.readVerdict({ intent: null, intentRecognized: true });
  assert.equal(onlyBit.intentRecognized, true);
  const line = verdict.verdictTurnLine(onlyBit);
  assert.ok(line && line.includes("recognized: yes"), "the bit alone is a line: " + line);
});

test("R491: an ABSENT bit does not become a 'no' in the line", () => {
  const v = verdict.readVerdict(answer({ intentRecognized: undefined }));
  const line = verdict.verdictTurnLine(v);
  assert.ok(line, "the line still has the reason: " + line);
  assert.ok(!line.includes("recognized:"), "an absent bit was spoken: " + line);
});

// =====================================================================
// 3. the chip carries the "what" -- the reason is no longer its tail
// =====================================================================

test("R491: the chip's short form carries no reason", () => {
  // ★ THE NARROW-TERMINAL CASE ★ the chip used to be fitted by trying the
  // full form first and falling back to the brief one -- and the brief one
  // is the one that lost the reason.
  const v = verdict.readVerdict(answer());
  const brief = verdict.verdictChipText(v, false);
  assert.ok(!brief.includes("implementation verb"), "the brief chip kept the reason: " + brief);
  // and the "what" is still there -- dropping the reason is not dropping the
  // verdict.
  assert.ok(brief.includes("代码生成"), "the chip lost the intent: " + brief);
  assert.ok(brief.includes("写代码"), "the chip lost the profile: " + brief);
});

test("R491: the chip's long form still exists -- the line renderer uses it", () => {
  // `src/line.ts` prints the chip WITH the reason on its own status row,
  // which is not width-constrained the way the caption row is. R491 did not
  // touch that renderer.
  const v = verdict.readVerdict(answer());
  const full = verdict.verdictChipText(v, true);
  assert.ok(full.includes("implementation verb"), "the long chip lost the reason: " + full);
});

// =====================================================================
// 4. ONE source -- the line and the chip cannot word a verdict differently
// =====================================================================

test("R491: the line and the chip word the verdict the same way", () => {
  const v = verdict.readVerdict(answer());
  const parts = verdict.verdictChipParts(v);
  const line = verdict.verdictTurnLine(v);
  const chip = verdict.verdictChipText(v, false);
  assert.ok(line.includes(parts.intent), "the line lost the intent part: " + line);
  assert.ok(chip.includes(parts.intent), "the chip lost the intent part: " + chip);
  assert.ok(line.includes(parts.reason), "the line lost the reason part: " + line);
});

// =====================================================================
// 5. the line lands in the transcript as a SYSTEM turn
// =====================================================================

test("R491: the turn's line lands in the scrolling area", () => {
  // The line is a `sideNote` -- a system turn -- so it belongs to the
  // transcript and not to the caption row, which is the whole point: the
  // caption row is what a narrow terminal trims.
  const v = verdict.readVerdict(answer());
  const next = stateMod.reducer(stateMod.INITIAL, {
    type: "sideNote",
    kind: "verdict",
    message: verdict.verdictTurnLine(v),
  });
  assert.equal(next.turns.length, 1);
  assert.equal(next.turns[0].role, "system");
  assert.ok(
    next.turns[0].text.includes("implementation verb"),
    "the reason is gone: " + next.turns[0].text,
  );
});
