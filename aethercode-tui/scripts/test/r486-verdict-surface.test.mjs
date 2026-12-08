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

// R486 - THE TUI SHOWS THE DAEMON'S VERDICT, AND THE PIN IS READ CORRECTLY.
//
// ## The gap this gate was born from
//
// The daemon decides, for every turn, what the turn is ABOUT and what the
// agent MAY do, and it publishes that decision -- on the `run_start` frame
// and in `getState`. The desktop showed it. The TUI showed NOTHING:
// `intentLabel`, `intentReason` and `profileLabel` had zero occurrences in
// the whole TUI source tree.
//
// => A verdict one renderer shows and the other does not is not a feature of
// the product; it is a feature of that renderer.
//
// ## The second gap: `profile` means TWO THINGS
//
// `getState` publishes `profile` = the RESOLVED profile (the classifier's
// choice) and `profileOverride` = the user's pin. `setProfile`'s answer
// publishes `profile` = the PIN and no `profileOverride` at all.
//
// The reader that R482 shipped read `profile` whenever `profileOverride` was
// missing OR null -- so on a `getState` answer it reported "you pinned
// builder" for a session where the classifier had merely chosen builder.
// A lock on a profile nobody pinned is a claim the daemon never made.
//
// ## What is measured here
//
//   1. the reader reads the daemon's six fields, from either answer;
//   2. an answer that is not verdict-shaped yields NO verdict;
//   3. the pin is read from the KEY that carries it, never from the
//      resolved profile;
//   4. the chip says what the daemon said -- and says nothing when the
//      daemon said nothing;
//   5. the pin has ONE owner in the client state.
//
// The cross-language wiring (the daemon publishing the six fields, both
// renderers rendering the chip) is held by
// `scripts/check-verdict-surface.py` -- a repo-level gate, because it reads
// the Java source as well.

import { test } from "node:test";
import assert from "node:assert/strict";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { loadTsModule } from "./load-ts-module.mjs";

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, "..", "..");

const verdict = await loadTsModule(root, "src/verdictRows.ts");
const profiles = await loadTsModule(root, "src/profileRows.ts");
const stateMod = await loadTsModule(root, "src/state.ts");

/** The daemon's `getState` answer, with a verdict and a pin. */
function stateAnswer(over = {}) {
  return {
    sessionId: "s1",
    model: "m",
    intent: "code_change",
    intentLabel: "代码生成",
    intentReason: "implementation verb: create the",
    profile: "builder",
    profileLabel: "写代码",
    profileOverride: null,
    ...over,
  };
}

/** The daemon's `run_start` frame -- the same six names. */
function runStartFrame(over = {}) {
  return {
    type: "run_start",
    runId: "r1",
    model: "m",
    intent: "code_change",
    intentLabel: "代码生成",
    intentReason: "implementation verb: create the",
    profile: "builder",
    profileLabel: "写代码",
    profileOverride: null,
    ...over,
  };
}

// =====================================================================
// 1. the reader
// =====================================================================

test("R486: the reader reads the daemon's six fields", () => {
  const v = verdict.readVerdict(stateAnswer());
  assert.equal(v.intent, "code_change");
  assert.equal(v.intentLabel, "代码生成");
  assert.equal(v.intentReason, "implementation verb: create the");
  assert.equal(v.profile, "builder");
  assert.equal(v.profileLabel, "写代码");
  assert.equal(v.profileOverride, null);
});

test("R486: ONE reader reads both answers -- the frame and the state agree", () => {
  // The daemon publishes the same six names in both places (R486 added
  // `profileOverride` to the frame for exactly this reason). A reader per
  // answer would be two readers and two chances to drift.
  const fromState = verdict.readVerdict(stateAnswer());
  const fromFrame = verdict.readVerdict(runStartFrame());
  assert.deepEqual(fromFrame, fromState);
});

test("R486: an answer that is not a verdict yields NO verdict", () => {
  // `setProfile`'s answer carries a `profile` key -- and there it means
  // "the pin you just set", not "the profile the classifier resolved".
  const setProfileAnswer = { ok: true, profile: "researcher", profiles: [] };
  assert.equal(verdict.isVerdictAnswer(setProfileAnswer), false);
  assert.deepEqual(verdict.readVerdict(setProfileAnswer), verdict.EMPTY_VERDICT);
  // and the reader must not mistake the pin for the resolved profile
  assert.equal(verdict.readVerdict(setProfileAnswer).profile, null);
});

test("R486: a verdict-shaped answer with nulls is still a verdict-shaped answer", () => {
  // The daemon publishes `intent: null` when a run started outside the
  // main loop. The KEY is what makes the answer verdict-shaped, not the
  // value.
  const v = verdict.readVerdict({
    type: "run_start",
    intent: null,
    intentLabel: null,
    intentReason: null,
    profile: null,
    profileLabel: null,
    profileOverride: null,
  });
  assert.equal(v.intent, null);
  assert.equal(v.intentLabel, null);
  assert.equal(verdict.hasVerdict(v), false);
});

test("R486: nothing is not a crash", () => {
  assert.deepEqual(verdict.readVerdict(null), verdict.EMPTY_VERDICT);
  assert.deepEqual(verdict.readVerdict(undefined), verdict.EMPTY_VERDICT);
  assert.deepEqual(verdict.readVerdict("nonsense"), verdict.EMPTY_VERDICT);
  assert.deepEqual(verdict.readVerdict(42), verdict.EMPTY_VERDICT);
  assert.equal(verdict.hasVerdict(null), false);
});

// =====================================================================
// 2. the pin -- the reader that R482 shipped was wrong
// =====================================================================

test("R486: the RESOLVED profile is not a pin", () => {
  // This is the defect R486 found in R482's reader: on a `getState`
  // answer, `profile` is what the CLASSIFIER chose and `profileOverride`
  // is the pin. Reading `profile` as the pin reported a pin nobody set.
  const answer = stateAnswer({ profile: "builder", profileOverride: null });
  assert.equal(profiles.readProfileOverride(answer), null);
});

test("R486: the pin is read from the key that carries it", () => {
  // `getState` -> `profileOverride`
  assert.equal(profiles.readProfileOverride({ profileOverride: "researcher" }), "researcher");
  // `setProfile`'s answer -> `profile` (there is no `profileOverride` key)
  assert.equal(profiles.readProfileOverride({ ok: true, profile: "researcher" }), "researcher");
  // and when BOTH are there, the key that names the pin wins
  assert.equal(
    profiles.readProfileOverride({ profileOverride: "analyst", profile: "builder" }),
    "analyst",
  );
  // null means "auto" in both shapes
  assert.equal(profiles.readProfileOverride({ profileOverride: null }), null);
  assert.equal(profiles.readProfileOverride({ profile: null }), null);
  assert.equal(profiles.readProfileOverride({}), null);
  assert.equal(profiles.readProfileOverride(null), null);
});

// =====================================================================
// 3. the chip
// =====================================================================

test("R486: the chip says what the daemon said", () => {
  const v = verdict.readVerdict(stateAnswer());
  const chip = verdict.verdictChipText(v, true);
  assert.ok(chip.includes("代码生成"), "the intent label is the daemon's: " + chip);
  assert.ok(chip.includes("写代码"), "the profile label is the daemon's: " + chip);
  assert.ok(chip.includes("implementation verb"), "the reason is the daemon's: " + chip);
});

test("R486: the pin marker appears only when a pin is in force", () => {
  const pinned = verdict.readVerdict(stateAnswer({ profileOverride: "builder" }));
  assert.ok(verdict.verdictChipText(pinned, false).includes(verdict.PROFILE_PIN_MARK));
  const auto = verdict.readVerdict(stateAnswer({ profileOverride: null }));
  assert.ok(!verdict.verdictChipText(auto, false).includes(verdict.PROFILE_PIN_MARK));
});

test("R486: the reason can be left out -- the chip is fitted, not squeezed", () => {
  const v = verdict.readVerdict(stateAnswer());
  const withReason = verdict.verdictChipText(v, true);
  const without = verdict.verdictChipText(v, false);
  assert.ok(withReason.includes("reason:"));
  assert.ok(!without.includes("reason:"));
  // the label survives either way -- the reason is the part that goes
  assert.ok(without.includes("代码生成"));
  assert.ok(without.length < withReason.length);
});

test("R486: no verdict means no chip", () => {
  assert.equal(verdict.verdictChipText(verdict.EMPTY_VERDICT, true), "");
  assert.equal(verdict.verdictChipText(verdict.readVerdict({ intent: null }), true), "");
});

// =====================================================================
// 4. the state -- ONE owner for the pin
// =====================================================================

test("R486: the verdict lands in the state", () => {
  const v = verdict.readVerdict(stateAnswer());
  const next = stateMod.reducer(stateMod.INITIAL, { type: "setVerdict", verdict: v });
  assert.equal(next.verdict.intentLabel, "代码生成");
  assert.equal(next.verdict.profileLabel, "写代码");
});

test("R486: the pin has ONE owner in the client state", () => {
  // The pin used to be a SECOND field on the state (`profileOverride`)
  // next to the verdict's own copy. Two fields for one fact is two
  // copies that drift -- and the R482 reader could not tell which one
  // was the pin.
  assert.equal(
    "profileOverride" in stateMod.INITIAL,
    false,
    "the state still carries a second copy of the pin",
  );
  const v = verdict.readVerdict(stateAnswer({ profileOverride: "researcher" }));
  const next = stateMod.reducer(stateMod.INITIAL, { type: "setVerdict", verdict: v });
  assert.equal(next.verdict.profileOverride, "researcher");
});
