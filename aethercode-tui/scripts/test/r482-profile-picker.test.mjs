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

// R482 - THE TUI MUST HAVE A PROFILE OVERRIDE, AND IT MUST SHOW THE DAEMON'S
// CATALOGUE.
//
// ## The gap this gate was born from
//
// The daemon owns the profile registry (`ProfileRegistry` in aethercode-core)
// and PUBLISHES it: `getState` carries `profiles` (the wire description of
// every profile) beside `profileOverride` (the override in force, null =
// "let the intent classifier decide"), and `setProfile` answers with the
// profile it applied plus the same catalogue.  The method is registered on
// BOTH transports.
//
// The TUI had NEITHER.  `setProfile` had **zero** occurrences in the whole
// TUI source tree, and `profiles` had zero too -- so the profile override
// was a feature only the desktop had, while the daemon's registry grew from
// five profiles to nine.
//
// ⇒ A feature one renderer has and the other does not is not a feature of
// the product; it is a feature of that renderer.
//
// ## The rule
//
//   1. the fields the reader consumes are EXACTLY the fields the daemon's
//      profile row publishes -- nothing invented, nothing silently dropped;
//   2. the picker carries NO built-in catalogue: none of the daemon's
//      profile NAMES may appear in it;
//   3. the daemon really serves what the TUI calls: `setProfile` is
//      registered, the HTTP dispatch switch carries it, `getState`
//      publishes the catalogue and the override, and `setProfile` accepts
//      the "auto" the client sends;
//   4. BOTH renderers claim the picker's sentinel, read the daemon's rows
//      and call `setProfile` -- a feature only one renderer has is the
//      defect this gate exists for.
//
// ## Why the checks are SHAPE checks
//
// A gate that measures "the call appears in the source" cannot fail: the
// picker could call `setProfile` and still show a hand-written list.
//
// ## Reverse checks
//
// The reverse checks run THIS gate's OWN comparison against a mutated COPY
// of an input.  A second, approximate implementation of the comparison
// would prove nothing.
//
// ★ AND ONE OF THEM MUST STAY GREEN ★ re-wording the client's own copy
// must NOT turn the gate red: the gate is about WIRING, not about prose.

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { loadTsModule } from "./load-ts-module.mjs";

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, "..", "..");
const repo = join(root, "..");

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
const httpPath = join(
  repo,
  "aethercode",
  "aethercode-protocol",
  "src",
  "main",
  "java",
  "org",
  "aethercode",
  "protocol",
  "http",
  "HttpJsonRpcServer.java",
);
const registryPath = join(
  repo,
  "aethercode",
  "aethercode-core",
  "src",
  "main",
  "java",
  "org",
  "aethercode",
  "core",
  "profile",
  "ProfileRegistry.java",
);
const pickerPath = join(root, "src", "components", "ProfilePicker.tsx");
const profileRowsPath = join(root, "src", "profileRows.ts");
const commandsPath = join(root, "src", "commands.ts");
const tuiPath = join(root, "src", "tui.tsx");
const linePath = join(root, "src", "line.ts");
const intentsPath = join(root, "src", "panelIntents.ts");

const ts = await loadTsModule(root, "src/profileRows.ts");

// =====================================================================
// the Java scanners
// =====================================================================

/**
 * The body of a Java method, located by its DECLARATION.
 *
 * <p>The declaration must carry a modifier, so a CALL site of the same
 * name can never be mistaken for the definition.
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

/** The keys a map is filled with inside a method body. */
export function publishedRowKeys(body) {
  const keys = new Set();
  for (const m of body.matchAll(/\.put\(\s*"([^"]+)"/g)) keys.add(m[1]);
  return [...keys].sort();
}

/** The RPC names the daemon registers. */
export function registeredNames(src) {
  const out = new Set();
  for (const m of src.matchAll(/dispatcher\.register\(\s*"([^"]+)"/g)) out.add(m[1]);
  return out;
}

/** The profile NAMES the daemon's registry owns. */
export function daemonProfileNames(src) {
  const out = new Set();
  for (const m of src.matchAll(/new Profile\(\s*\n\s*"([a-z]+)"/g)) out.add(m[1]);
  return [...out].sort();
}

/**
 * Strip the comments out of a TypeScript source.
 *
 * <p>★ A source-shape gate must measure the CODE, not the prose around
 * it.  The picker's docstring explains that the catalogue is the daemon's
 * -- and a gate that matched the raw text would report the explanation as
 * the defect.
 *
 * <p>String literals are left alone, so a real field name inside a
 * string still counts.
 */
export function stripComments(src) {
  let out = "";
  let i = 0;
  const n = src.length;
  while (i < n) {
    const ch = src[i];
    const next = src[i + 1];
    if (ch === "/" && next === "/") {
      while (i < n && src[i] !== "\n") i++;
      continue;
    }
    if (ch === "/" && next === "*") {
      i += 2;
      while (i < n && !(src[i] === "*" && src[i + 1] === "/")) i++;
      i += 2;
      continue;
    }
    if (ch === '"' || ch === "'" || ch === "`") {
      const quote = ch;
      out += ch;
      i++;
      while (i < n) {
        if (src[i] === "\\") {
          out += src[i] + (src[i + 1] ?? "");
          i += 2;
          continue;
        }
        out += src[i];
        if (src[i] === quote) {
          i++;
          break;
        }
        i++;
      }
      continue;
    }
    out += ch;
    i++;
  }
  return out;
}

// =====================================================================
// the comparison -- ONE implementation, used by the test AND the reverse
// =====================================================================

/**
 * Compare the daemon's SOURCE with the TUI's reading of it.
 *
 * @returns {string[]} the problems; empty means the two agree
 */
export function agreementProblems(input) {
  const {
    javaSrc,
    httpSrc,
    registrySrc,
    pickerSrc,
    profileRowsSrc,
    commandsSrc,
    tuiSrc,
    lineSrc,
    intentsSrc,
    ts: mod,
  } = input;
  const problems = [];

  // ---- 1. the fields --------------------------------------------------
  const describeBody = javaMethodBody(registrySrc, "describeAll");
  if (!describeBody) {
    problems.push(
      "could not locate ProfileRegistry.describeAll in the source - the gate could not MEASURE it",
    );
  } else {
    const javaKeys = publishedRowKeys(describeBody);
    const readerKeys = Object.values(mod.PROFILE_WIRE_FIELDS ?? {});
    const missing = javaKeys.filter((k) => !readerKeys.includes(k));
    const invented = readerKeys.filter((k) => !javaKeys.includes(k));
    if (missing.length > 0) {
      problems.push(
        `the daemon's profile row publishes ${missing.join(", ")} and the reader neither reads nor ` +
          `names them - a dropped field has to be named`,
      );
    }
    if (invented.length > 0) {
      problems.push(
        `the reader reads ${invented.join(", ")} but the daemon's profile row does not publish them - ` +
          `the reader is reading a field that does not exist`,
      );
    }
  }

  // ---- 2. the RPCs the daemon serves ----------------------------------
  const registered = registeredNames(javaSrc);
  for (const rpc of ["setProfile", "getState"]) {
    if (!registered.has(rpc)) {
      problems.push(`the daemon does not register "${rpc}" - the picker would die on -32601`);
    }
  }
  if (!/case "setProfile"/.test(httpSrc)) {
    problems.push(
      'the HTTP dispatch switch does not carry "setProfile" - the TUI speaks HTTP on some hosts, ' +
        "and a method the stdio daemon serves but the HTTP one does not is a method that works in " +
        "one renderer and not the other",
    );
  }

  // ---- 3. getState publishes the catalogue and the override -----------
  const stateBody = javaMethodBody(javaSrc, "getState");
  if (!stateBody) {
    problems.push("could not locate AetherCodeMethods.getState in the source - not MEASURED");
  } else {
    if (!/put\(\s*"profiles"/.test(stateBody)) {
      problems.push(
        'getState no longer publishes "profiles" - the picker has nothing to show and the rows it ' +
          "shows would be the client's own guess",
      );
    }
    if (!/put\(\s*"profileOverride"/.test(stateBody)) {
      problems.push(
        'getState no longer publishes "profileOverride" - the "(current)" badge would have nothing ' +
          "to light up on",
      );
    }
  }

  // ---- 4. setProfile accepts the "auto" the client sends --------------
  const setBody = javaMethodBody(javaSrc, "setProfile");
  if (!setBody) {
    problems.push("could not locate AetherCodeMethods.setProfile in the source - not MEASURED");
  } else if (!/"auto"/.test(stripComments(setBody))) {
    // ★ The COMMENTS are stripped first.  The method's body explains
    // that `"auto" / "" / null` all mean "let the classifier decide" --
    // and a check that counted that sentence would still be green after
    // the CODE stopped accepting the word.  A gate that measures prose
    // cannot fail.
    problems.push(
      'the daemon\'s setProfile no longer accepts "auto" - the client sends that word to mean ' +
        '"no override", so the row that hands the decision back to the classifier would be a ' +
        "button that lies",
    );
  }

  // ---- 5. NO built-in catalogue in the picker -------------------------
  const code = stripComments(pickerSrc);
  const names = daemonProfileNames(registrySrc);
  if (names.length === 0) {
    problems.push(
      "could not read the daemon's profile names out of ProfileRegistry - the catalogue check " +
        "could not MEASURE anything",
    );
  }
  for (const name of names) {
    if (!new RegExp(`\\b${name}\\b`).test(code)) continue;
    problems.push(
      `the picker mentions the profile name "${name}" - the daemon publishes the catalogue over ` +
        "`getState`, so a name written in the client is a second copy of a list the daemon owns",
    );
  }

  // ---- 6. both renderers claim the sentinel ---------------------------
  if (!/case "__PICK_PROFILE__":/.test(lineSrc)) {
    problems.push(
      "the line renderer does not claim __PICK_PROFILE__ - bare `/profile` would work in one " +
        "renderer and report a FALSE FAILURE in the other",
    );
  }
  if (!/ProfilePicker/.test(tuiSrc)) {
    problems.push(
      "the Ink renderer does not mount the ProfilePicker - the picker is unreachable there",
    );
  }
  if (!/id:\s*"profile-picker"/.test(intentsSrc) || !/__PICK_PROFILE__/.test(intentsSrc)) {
    problems.push("the sentinel has no owner in the panel-intent registry");
  }
  if (!/if \(rest\.length === 0\) return \{ local: "__PICK_PROFILE__" \};/.test(commandsSrc)) {
    problems.push(
      "bare `/profile` does not open the picker - the user gets a usage line for a feature that exists",
    );
  }
  if (!/readProfilePickerRows\(/.test(tuiSrc)) {
    problems.push("the Ink renderer does not read the daemon's profile rows");
  }
  if (!/readProfilePickerRows\(/.test(lineSrc)) {
    problems.push("the line renderer does not read the daemon's profile rows");
  }
  if (
    !/client\.request\(\s*"setProfile"/.test(tuiSrc) ||
    !/client\.request\(\s*"setProfile"/.test(lineSrc)
  ) {
    // ★ The check is the CALL, not the WORD.  "setProfile" appears in a
    // renderer that merely names the method -- and a mutation that
    // renames the call to "setProfileXX" still leaves the word behind,
    // so a substring check would stay green over a renderer that calls
    // nothing.
    problems.push("a renderer does not call setProfile - the pick would change nothing");
  }

  return problems;
}

// =====================================================================
// 1. the behaviour of the reader
// =====================================================================

test("R482: the reader reads the daemon's answer, not a copy of it", () => {
  const answer = {
    ok: true,
    profileOverride: "researcher",
    profiles: [
      { name: "builder", label: "写代码", description: "实现需求" },
      { name: "researcher", label: "查资料", description: "先查后答" },
    ],
  };
  const rows = ts.readProfileRows(answer);
  assert.equal(rows.length, 2);
  assert.equal(rows[0].name, "builder");
  assert.equal(rows[0].label, "写代码");
  assert.equal(rows[1].description, "先查后答");
  assert.equal(ts.readProfileOverride(answer), "researcher");
  // an answer with no rows is empty, not a crash
  assert.deepEqual(ts.readProfileRows({ ok: true, profiles: [] }), []);
  assert.deepEqual(ts.readProfileRows(null), []);
});

test("R482: the picker's rows start with the daemon's own word for 'auto'", () => {
  const answer = {
    profiles: [{ name: "builder", label: "写代码", description: "实现需求" }],
  };
  const rows = ts.readProfilePickerRows(answer);
  assert.equal(rows.length, 2);
  assert.equal(rows[0].name, ts.AUTO_PROFILE);
  assert.equal(ts.AUTO_PROFILE, "auto");
  // and the daemon's rows follow, unchanged
  assert.equal(rows[1].name, "builder");
  // an answer with no catalogue still offers "auto" -- it is the absence
  // of an override, and it is always available
  assert.equal(ts.readProfilePickerRows(null).length, 1);
});

test("R482: the override is read under BOTH names the daemon publishes it", () => {
  // `getState` says `profileOverride`; `setProfile`'s answer says
  // `profile`.  Reading only one would make half the answers look like
  // "no override".
  assert.equal(ts.readProfileOverride({ profileOverride: "analyst" }), "analyst");
  assert.equal(ts.readProfileOverride({ profile: "analyst" }), "analyst");
  // null = auto, in both shapes
  assert.equal(ts.readProfileOverride({ profileOverride: null }), null);
  assert.equal(ts.readProfileOverride({ profile: null }), null);
  assert.equal(ts.readProfileOverride({}), null);
  assert.equal(ts.readProfileOverride(null), null);
});

test("R482: a row with no name is dropped -- it could not be sent back", () => {
  const rows = ts.readProfileRows({ profiles: [{ label: "写代码" }, { name: "builder" }] });
  assert.equal(rows.length, 1);
  assert.equal(rows[0].name, "builder");
});

// =====================================================================
// 2. the cross-language agreement
// =====================================================================

const javaSrc = readFileSync(methodsPath, "utf-8");
const httpSrc = readFileSync(httpPath, "utf-8");
const registrySrc = readFileSync(registryPath, "utf-8");
const pickerSrc = readFileSync(pickerPath, "utf-8");
const profileRowsSrc = readFileSync(profileRowsPath, "utf-8");
const commandsSrc = readFileSync(commandsPath, "utf-8");
const tuiSrc = readFileSync(tuiPath, "utf-8");
const lineSrc = readFileSync(linePath, "utf-8");
const intentsSrc = readFileSync(intentsPath, "utf-8");

const BASELINE = {
  javaSrc,
  httpSrc,
  registrySrc,
  pickerSrc,
  profileRowsSrc,
  commandsSrc,
  tuiSrc,
  lineSrc,
  intentsSrc,
  ts,
};

test("R482: the picker agrees with the daemon's source", () => {
  const problems = agreementProblems(BASELINE);
  assert.deepEqual(
    problems,
    [],
    "the picker and the daemon disagree about the profile:\n  - " + problems.join("\n  - "),
  );
});

test("R482: the daemon really owns the names the gate measures", () => {
  // The gate's catalogue check is only meaningful if the daemon's names
  // were actually READ -- otherwise "no name appeared in the picker"
  // would be true because the list was empty.
  const names = daemonProfileNames(registrySrc);
  assert.ok(names.length >= 5, "the daemon's registry should publish several profiles: " + names);
  assert.ok(names.includes("builder"), "the registry must publish the builder profile");
});

// =====================================================================
// 3. the reverse checks -- they run THIS gate's own comparison
// =====================================================================

test("REVERSE: a new field on the daemon's profile row turns the gate RED", () => {
  const mutated = registrySrc.replace(
    'm.put("description", p.description());',
    'm.put("description", p.description());\n                m.put("tools", p.tools());',
  );
  assert.notEqual(mutated, registrySrc, "the probe did not change the source - re-anchor it");
  const problems = agreementProblems({ ...BASELINE, registrySrc: mutated });
  assert.ok(
    problems.some((p) => p.includes("tools")),
    "an unnamed field was not reported: " + JSON.stringify(problems),
  );
});

test("REVERSE: the daemon withdrawing `setProfile` turns the gate RED", () => {
  const mutated = javaSrc.replace(
    'dispatcher.register("setProfile",            this::setProfile);',
    'dispatcher.register("setProfileXX",          this::setProfile);',
  );
  assert.notEqual(mutated, javaSrc, "the probe did not change the source - re-anchor it");
  const problems = agreementProblems({ ...BASELINE, javaSrc: mutated });
  assert.ok(
    problems.some((p) => p.includes("does not register")),
    "a withdrawn RPC was not reported: " + JSON.stringify(problems),
  );
});

test("REVERSE: the HTTP switch dropping `setProfile` turns the gate RED", () => {
  const mutated = httpSrc.replace('case "setProfile" -> methods.setProfile(params);', "");
  assert.notEqual(mutated, httpSrc, "the probe did not change the source - re-anchor it");
  const problems = agreementProblems({ ...BASELINE, httpSrc: mutated });
  assert.ok(
    problems.some((p) => p.includes("HTTP dispatch switch")),
    "a transport gap was not reported: " + JSON.stringify(problems),
  );
});

test("REVERSE: `getState` dropping the catalogue turns the gate RED", () => {
  // ★ The SAME line is published by TWO methods (`engineHealth` and
  // `getState`), so a single-string replace would have removed the
  // OTHER one and left `getState` intact -- the mutation would have
  // been caught for the wrong reason (or not at all).
  const mutated = javaSrc.replaceAll(
    'r.put("profiles", org.aethercode.core.profile.ProfileRegistry.describeAll());',
    "",
  );
  assert.notEqual(mutated, javaSrc, "the probe did not change the source - re-anchor it");
  const problems = agreementProblems({ ...BASELINE, javaSrc: mutated });
  assert.ok(
    problems.some((p) => p.includes('publishes "profiles"')),
    "a missing catalogue was not reported: " + JSON.stringify(problems),
  );
});

test('REVERSE: the daemon dropping the word "auto" turns the gate RED', () => {
  const mutated = javaSrc.replace('raw.equalsIgnoreCase("auto")', "raw.isEmpty()");
  assert.notEqual(mutated, javaSrc, "the probe did not change the source - re-anchor it");
  const problems = agreementProblems({ ...BASELINE, javaSrc: mutated });
  assert.ok(
    problems.some((p) => p.includes('accepts "auto"')),
    "a withdrawn vocabulary word was not reported: " + JSON.stringify(problems),
  );
});

test("REVERSE: a built-in catalogue in the picker turns the gate RED", () => {
  const mutated = pickerSrc + '\nconst PROFILES = ["builder", "researcher"];\n';
  const problems = agreementProblems({ ...BASELINE, pickerSrc: mutated });
  assert.ok(
    problems.some((p) => p.includes("second copy of a list the daemon owns")),
    "a built-in catalogue was not reported: " + JSON.stringify(problems),
  );
});

test("REVERSE: the line renderer dropping the sentinel turns the gate RED", () => {
  const mutated = lineSrc.replace('case "__PICK_PROFILE__":', 'case "__PICK_PROFILE_XX__":');
  assert.notEqual(mutated, lineSrc, "the probe did not change the source - re-anchor it");
  const problems = agreementProblems({ ...BASELINE, lineSrc: mutated });
  assert.ok(
    problems.some((p) => p.includes("line renderer")),
    "a renderer that dropped the sentinel was not reported: " + JSON.stringify(problems),
  );
});

test("REVERSE: bare `/profile` going back to a usage line turns the gate RED", () => {
  const mutated = commandsSrc.replace(
    'if (rest.length === 0) return { local: "__PICK_PROFILE__" };',
    'if (rest.length === 0) return { local: "usage: /profile <name>" };',
  );
  assert.notEqual(mutated, commandsSrc, "the probe did not change the source - re-anchor it");
  const problems = agreementProblems({ ...BASELINE, commandsSrc: mutated });
  assert.ok(
    problems.some((p) => p.includes("usage line")),
    "a `/profile` that no longer opens the picker was not reported: " + JSON.stringify(problems),
  );
});

test("REVERSE: a renderer that stops reading the daemon's rows turns the gate RED", () => {
  // ★ EVERY occurrence has to go: the reader is called twice in the Ink
  // renderer (the startup read and the apply), and a mutation that
  // removed only the first would have left the gate green over a
  // renderer that still reads a catalogue -- from somewhere else.
  const mutated = tuiSrc.replaceAll("readProfilePickerRows(", "localProfileRows(");
  assert.notEqual(mutated, tuiSrc, "the probe did not change the source - re-anchor it");
  const problems = agreementProblems({ ...BASELINE, tuiSrc: mutated });
  assert.ok(
    problems.some((p) => p.includes("Ink renderer does not read")),
    "a renderer with a private catalogue was not reported: " + JSON.stringify(problems),
  );
});

test("REVERSE: a renderer that stops calling setProfile turns the gate RED", () => {
  const mutated = lineSrc.replace('client.request("setProfile"', 'client.request("setProfileXX"');
  assert.notEqual(mutated, lineSrc, "the probe did not change the source - re-anchor it");
  const problems = agreementProblems({ ...BASELINE, lineSrc: mutated });
  assert.ok(
    problems.some((p) => p.includes("does not call setProfile")),
    "a renderer that calls nothing was not reported: " + JSON.stringify(problems),
  );
});

test("MUST STAY GREEN: re-wording the client's own copy does not turn the gate RED", () => {
  // ★ The gate is about WIRING, not about prose.  A round that rewrites
  // the picker's title must not have to fight this gate.
  const mutated = intentsSrc.replace(
    'title: "Pick the intent profile (or auto — let the classifier decide)",',
    'title: "Choose a working profile",',
  );
  assert.notEqual(mutated, intentsSrc, "the probe did not change the source - re-anchor it");
  const problems = agreementProblems({ ...BASELINE, intentsSrc: mutated });
  assert.deepEqual(
    problems,
    [],
    "the gate reacted to a change of wording:\n  - " + problems.join("\n  - "),
  );
});
