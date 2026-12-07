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

// R458 - THE MODEL PICKER MUST SHOW THE DAEMON'S CATALOG, NOT A COPY OF IT.
//
// ## The defect this gate was born from
//
// `components/models/ModelSelector.tsx` carried a HAND-WRITTEN catalog
// (`MODELS`): six models with their context windows, their prices and
// their capability badges, all typed in by hand.  The daemon publishes
// the real catalog over `model/list`
// (`AetherCodeMethods.listAvailableModels`), so the hand-written one was
// a SECOND COPY of a list the daemon already owns -- and it could not be
// right: the daemon's rows carry `context`, `inputPer1k` and
// `outputPer1k`, while the hand-written rows carried `contextWindow`,
// `priceIn` and `priceOut`.  The daemon publishes NO capabilities at all,
// so the `vision` / `tools` / `json` / `reasoning` badges were the
// client's own invention.
//
// The component was also unreachable: no user could open it.
//
// ## The rule
//
//   1. the fields the reader consumes are EXACTLY the fields the
//      daemon's model row publishes -- nothing invented, nothing silently
//      dropped (a dropped field is named in `MODEL_FIELDS_NOT_SHOWN`);
//   2. the component carries NO built-in catalog;
//   3. the price shown is the daemon's price, converted by the ONE
//      factor the wire implies (dollars per 1K -> per million);
//   4. both renderers claim the picker's sentinel, and the slash command
//      with no argument opens the picker.
//
// ## Why the checks are SHAPE checks
//
// A gate that measures "the call appears in the source" cannot fail: the
// picker called `model/list` and still showed a hand-written list.
//
// ## Reverse checks
//
// The reverse checks run THIS gate's OWN comparison against a mutated
// COPY of an input.  A second, approximate implementation of the
// comparison would prove nothing.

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
const selectorPath = join(root, "src", "components", "models", "ModelSelector.tsx");
const modelRowsPath = join(root, "src", "modelRows.js".replace(".js", ".ts"));
const commandsPath = join(root, "src", "commands.ts");
const tuiPath = join(root, "src", "tui.tsx");
const linePath = join(root, "src", "line.ts");
const intentsPath = join(root, "src", "panelIntents.ts");

const ts = await loadTsModule(root, "src/modelRows.ts");

// =====================================================================
// the Java scanner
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

/**
 * The keys the MODEL row publishes.
 *
 * <p>Collected from the `mm.put("...")` calls in the body.  The handler
 * also builds a PROVIDER row (`pm.put(...)`), and that row is a
 * different thing -- mixing the two would make the gate report a field
 * the model row does not publish.
 */
export function publishedRowKeys(src, body) {
  const keys = new Set();
  for (const m of body.matchAll(/\bmm\.put\(\s*"([^"]+)"/g)) keys.add(m[1]);
  return [...keys].sort();
}

/** The RPC names the daemon registers. */
export function registeredNames(src) {
  const out = new Set();
  for (const m of src.matchAll(/dispatcher\.register\(\s*"([^"]+)"/g)) out.add(m[1]);
  return out;
}

/**
 * Strip the comments out of a TypeScript source.
 *
 * <p>★ A source-shape gate must measure the CODE, not the prose around
 * it.  The picker's own docstring explains that it USED to carry
 * `contextWindow` / `priceIn` / `priceOut` -- and a gate that matched
 * the raw text would report the explanation as the defect.  (The same
 * rule the repo-root gates use: a javadoc's historical number is not a
 * contract.)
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
 * Compare the daemon's SOURCE with the reader's DECLARED shape.
 *
 * @returns {string[]} the problems; empty means the two agree
 */
export function agreementProblems(input) {
  const {
    javaSrc,
    selectorSrc,
    modelRowsSrc,
    commandsSrc,
    tuiSrc,
    lineSrc,
    intentsSrc,
    ts: mod,
  } = input;
  const problems = [];

  // ---- 1. the fields -------------------------------------------------
  const body = javaMethodBody(javaSrc, "listAvailableModels");
  if (!body) {
    problems.push(
      "could not locate AetherCodeMethods.listAvailableModels in the source - the gate could not MEASURE it",
    );
  } else {
    const javaKeys = publishedRowKeys(javaSrc, body);
    const readerKeys = Object.values(mod.MODEL_WIRE_FIELDS ?? {});
    const notShown = [...(mod.MODEL_FIELDS_NOT_SHOWN ?? [])];
    const missing = javaKeys.filter((k) => !readerKeys.includes(k));
    const invented = readerKeys.filter((k) => !javaKeys.includes(k));
    if (missing.length > 0) {
      problems.push(
        `the daemon's model row publishes ${missing.join(", ")} and the reader neither reads nor names ` +
          `them - a dropped field has to be named in the "not shown" list`,
      );
    }
    if (invented.length > 0) {
      problems.push(
        `the reader reads ${invented.join(", ")} but the daemon's model row does not publish them - ` +
          `the reader is reading a field that does not exist`,
      );
    }
    for (const f of notShown) {
      if (!javaKeys.includes(f)) {
        problems.push(
          `the reader names "${f}" as a field it does not show, but the daemon's row does not publish it`,
        );
      }
    }
  }

  // ---- 2. the RPCs the daemon serves ---------------------------------
  const registered = registeredNames(javaSrc);
  for (const rpc of ["model/list", "setModel"]) {
    if (!registered.has(rpc)) {
      problems.push(`the daemon does not register "${rpc}" - the picker would die on -32601`);
    }
  }

  // ---- 3. NO built-in catalog in the component ------------------------
  // The CODE, not the prose: the picker's docstring explains that it
  // USED to carry `contextWindow` / `priceIn` / `priceOut`, and that
  // explanation is not the defect.
  const code = stripComments(selectorSrc);
  if (/export const \w*MODELS\w*\s*:/.test(code)) {
    problems.push(
      "the picker carries a built-in catalog - the daemon publishes the real one over `model/list`, " +
        "so a hand-written list is a second copy of a list the daemon owns",
    );
  }
  for (const invented of ["contextWindow", "priceIn", "priceOut", "priceCached"]) {
    if (!new RegExp(`\\b${invented}\\b`).test(code)) continue;
    problems.push(
      `the picker still uses "${invented}" - the daemon's row says ` +
        `\`context\` / \`inputPer1k\` / \`outputPer1k\`, and the client must speak those words`,
    );
  }
  if (/capabilities\s*[:=]/.test(code)) {
    problems.push(
      "the picker still renders capability badges - the daemon publishes NO capabilities",
    );
  }

  // ---- 4. the price conversion ---------------------------------------
  const perMillion = mod.pricePerMillion?.(0.0007);
  if (perMillion !== 0.7) {
    problems.push(
      `the price conversion is wrong: 0.0007 per 1K is 0.7 per million, the reader says ${perMillion}`,
    );
  }

  // ---- 5. both renderers claim the sentinel ---------------------------
  if (!/case "__PICK_MODEL__":/.test(lineSrc)) {
    problems.push(
      "the line renderer does not claim __PICK_MODEL__ - bare `/model` would work in one renderer and " +
        "report a FALSE FAILURE in the other",
    );
  }
  if (!/ModelSelector/.test(tuiSrc)) {
    // The Ink renderer claims the sentinel through the intent REGISTRY
    // (`panelIntents.ts` -> `INTENT_PANEL`), so the sentinel's text does
    // not have to appear here -- but the COMPONENT does.
    problems.push(
      "the Ink renderer does not mount the ModelSelector - the picker is unreachable there",
    );
  }
  if (!/id:\s*"model-picker"/.test(intentsSrc) || !/__PICK_MODEL__/.test(intentsSrc)) {
    problems.push("the sentinel has no owner in the panel-intent registry");
  }
  if (!/if \(rest\.length === 0\) return \{ local: "__PICK_MODEL__" \};/.test(commandsSrc)) {
    problems.push(
      "bare `/model` does not open the picker - the user gets a usage line for a feature that exists",
    );
  }
  if (!/readModelRows\(/.test(tuiSrc)) {
    problems.push("the Ink renderer does not read the daemon's model rows");
  }
  if (!/readModelRows\(/.test(lineSrc)) {
    problems.push("the line renderer does not read the daemon's model rows");
  }
  if (!/setModel/.test(tuiSrc) || !/setModel/.test(lineSrc)) {
    problems.push("a renderer does not call setModel - the pick would change nothing");
  }

  return problems;
}

// =====================================================================
// 1. the behaviour of the reader
// =====================================================================

test("R458: the reader reads the daemon's answer, not a copy of it", () => {
  const answer = {
    ok: true,
    models: [
      {
        id: "m-1",
        name: "m-1",
        provider: "acme",
        apiKeyEnv: "ACME_KEY",
        hasApiKey: true,
        inputPer1k: 0.0007,
        outputPer1k: 0.0021,
        context: 128000,
        maxOutput: 32000,
        default: true,
        compact: {
          contextWindow: 128000,
          compactAt: 115000,
          preserveTail: 4,
          strategy: "summary8",
        },
      },
    ],
    providers: [],
    currentProvider: "acme",
    currentModel: "m-1",
  };
  const rows = ts.readModelRows(answer);
  assert.equal(rows.length, 1);
  assert.equal(rows[0].context, 128000, "the wire says `context`");
  assert.equal(rows[0].inputPer1k, 0.0007, "the wire says `inputPer1k`");
  assert.equal(rows[0].default, true);
  assert.equal(rows[0].compact?.compactAt, 115000);
  assert.equal(ts.currentModelName(answer), "m-1");
  // an answer with no rows is empty, not a crash
  assert.deepEqual(ts.readModelRows({ ok: true, models: [] }), []);
  assert.deepEqual(ts.readModelRows(null), []);
});

test("R458: the price conversion is the one the wire implies", () => {
  assert.equal(ts.pricePerMillion(0.0007), 0.7);
  assert.equal(ts.pricePerMillion(0.0021), 2.1);
  assert.equal(ts.pricePerMillion(0), 0);
});

test("R458: the reader names the fields it does not show", () => {
  const notShown = [...(ts.MODEL_FIELDS_NOT_SHOWN ?? [])];
  assert.ok(Array.isArray(notShown), "the reader must name the fields it drops");
  assert.ok(
    notShown.includes("id"),
    "the id is not shown (the daemon sets `name` to the same value)",
  );
});

// =====================================================================
// 2. the cross-language agreement
// =====================================================================

const javaSrc = readFileSync(methodsPath, "utf-8");
const selectorSrc = readFileSync(selectorPath, "utf-8");
const modelRowsSrc = readFileSync(modelRowsPath, "utf-8");
const commandsSrc = readFileSync(commandsPath, "utf-8");
const tuiSrc = readFileSync(tuiPath, "utf-8");
const lineSrc = readFileSync(linePath, "utf-8");
const intentsSrc = readFileSync(intentsPath, "utf-8");

test("R458: the picker agrees with the daemon's source", () => {
  const problems = agreementProblems({
    javaSrc,
    selectorSrc,
    modelRowsSrc,
    commandsSrc,
    tuiSrc,
    lineSrc,
    intentsSrc,
    ts,
  });
  assert.deepEqual(
    problems,
    [],
    "the picker and the daemon disagree about the model row:\n  - " + problems.join("\n  - "),
  );
});

// =====================================================================
// 3. the reverse checks -- they run THIS gate's own comparison
// =====================================================================

test("REVERSE: a new field on the daemon's row turns the gate RED", () => {
  // The daemon starts publishing a field the reader neither reads nor names.
  // The anchor is `mm.put("compact", ...)` -- it occurs ONLY inside
  // `listAvailableModels` (`maxOutput` occurs in the legacy `listModels`
  // too, and a probe that edits the wrong method proves nothing).
  const mutated = javaSrc.replace(
    'mm.put("compact", compactRow);',
    'mm.put("compact", compactRow);\n                    mm.put("tier", m.tier());',
  );
  assert.notEqual(mutated, javaSrc, "the probe did not change the source - re-anchor it");
  const problems = agreementProblems({
    javaSrc: mutated,
    selectorSrc,
    modelRowsSrc,
    commandsSrc,
    tuiSrc,
    lineSrc,
    intentsSrc,
    ts,
  });
  assert.ok(
    problems.some((p) => p.includes("tier")),
    "an unnamed field was not reported: " + JSON.stringify(problems),
  );
});

test("REVERSE: a built-in catalog in the picker turns the gate RED", () => {
  const mutated =
    selectorSrc +
    '\nexport const MODELS: ModelRow[] = [{ name: "claude-opus-4-1", provider: "anthropic" }];\n';
  const problems = agreementProblems({
    javaSrc,
    selectorSrc: mutated,
    modelRowsSrc,
    commandsSrc,
    tuiSrc,
    lineSrc,
    intentsSrc,
    ts,
  });
  assert.ok(
    problems.some((p) => p.includes("built-in catalog")),
    "a built-in catalog was not reported: " + JSON.stringify(problems),
  );
});

test("REVERSE: a client-shaped price field turns the gate RED", () => {
  const mutated = selectorSrc.replace("pricePerMillion(m.inputPer1k)", "m.priceIn");
  assert.notEqual(mutated, selectorSrc, "the probe did not change the source - re-anchor it");
  const problems = agreementProblems({
    javaSrc,
    selectorSrc: mutated,
    modelRowsSrc,
    commandsSrc,
    tuiSrc,
    lineSrc,
    intentsSrc,
    ts,
  });
  assert.ok(
    problems.length > 0,
    "a client-shaped price field was not reported: " + JSON.stringify(problems),
  );
});

test("REVERSE: a wrong price factor turns the gate RED", () => {
  const mutated = modelRowsSrc.replace("per1k * 1000", "per1k");
  assert.notEqual(mutated, modelRowsSrc, "the probe did not change the source - re-anchor it");
  // The gate calls the REAL module, so the factor cannot be mutated from
  // the source text here -- the probe below replaces the module's own
  // function with a wrong one and re-runs the same comparison.
  const problems = agreementProblems({
    javaSrc,
    selectorSrc,
    modelRowsSrc: mutated,
    commandsSrc,
    tuiSrc,
    lineSrc,
    intentsSrc,
    ts: { ...ts, pricePerMillion: () => 0.0007 },
  });
  assert.ok(
    problems.some((p) => p.includes("price conversion")),
    "a wrong price factor was not reported: " + JSON.stringify(problems),
  );
});

test("REVERSE: the line renderer dropping the sentinel turns the gate RED", () => {
  const mutated = lineSrc.replace('case "__PICK_MODEL__":', 'case "__PICK_MODEL_XX__":');
  assert.notEqual(mutated, lineSrc, "the probe did not change the source - re-anchor it");
  const problems = agreementProblems({
    javaSrc,
    selectorSrc,
    modelRowsSrc,
    commandsSrc,
    tuiSrc,
    lineSrc: mutated,
    intentsSrc,
    ts,
  });
  assert.ok(
    problems.some((p) => p.includes("line renderer")),
    "a renderer that dropped the sentinel was not reported: " + JSON.stringify(problems),
  );
});

test("REVERSE: bare `/model` going back to a usage line turns the gate RED", () => {
  const mutated = commandsSrc.replace(
    'if (rest.length === 0) return { local: "__PICK_MODEL__" };',
    'if (rest.length === 0) return { local: "usage: /model <name>" };',
  );
  assert.notEqual(mutated, commandsSrc, "the probe did not change the source - re-anchor it");
  const problems = agreementProblems({
    javaSrc,
    selectorSrc,
    modelRowsSrc,
    commandsSrc: mutated,
    tuiSrc,
    lineSrc,
    intentsSrc,
    ts,
  });
  assert.ok(
    problems.some((p) => p.includes("usage line")),
    "a `/model` that no longer opens the picker was not reported: " + JSON.stringify(problems),
  );
});

test("REVERSE: the daemon withdrawing `model/list` turns the gate RED", () => {
  const mutated = javaSrc.replace(
    'dispatcher.register("model/list",             this::listAvailableModels);',
    'dispatcher.register("model/listXX",          this::listAvailableModels);',
  );
  assert.notEqual(mutated, javaSrc, "the probe did not change the source - re-anchor it");
  const problems = agreementProblems({
    javaSrc: mutated,
    selectorSrc,
    modelRowsSrc,
    commandsSrc,
    tuiSrc,
    lineSrc,
    intentsSrc,
    ts,
  });
  assert.ok(
    problems.some((p) => p.includes("model/list")),
    "a withdrawn RPC was not reported: " + JSON.stringify(problems),
  );
});
