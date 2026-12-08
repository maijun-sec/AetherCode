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

// R459 - THE PERMISSION PRESET MUST BE THE DAEMON'S, AND THE POLICY DOCUMENT
// MUST NOT LOSE HALF OF ITSELF.
//
// ## The defect this gate was born from
//
// `grants/setPreset` wrote `{"version":1,"preset":"strict"}` into the policy
// document with ONE `Files.writeString` -- and the document's other half IS
// the user's "always allow" list (`{"version":1,"rules":[...]}`).  So
// choosing a preset ERASED every rule the user had, and the writer on the
// other side (adding an "always allow" rule) erased the preset.  Two
// writers, one file, each dropping the other's half.  And NOTHING ever read
// the `preset` key back, so the preset had no effect either.
//
// The catalogue was a hand-written copy too: the TUI's `PresetSelector.tsx`
// carried `PRESETS` whose `toolCategories` named `fs.read`, `fs.glob`,
// `search.*`, `shell.command.*` and `fs.write` -- NOT ONE of which is a tool
// name the product has (they are `file_read`, `glob`, `grep`, `bash`,
// `file_write`, `file_edit`, `notebook_edit`).  The desktop kept a second
// copy, and a THIRD copy of the current preset in `localStorage`.
//
// ## The rule
//
//   1. every tool the daemon's catalogue names is a tool the product HAS
//      (reconciled against the tools module's own `NAME` constants);
//   2. the daemon publishes `activePreset` and `presets`, and the clients
//      read them -- no client carries a catalogue of its own;
//   3. the policy document's two writers KEEP each other's half;
//   4. `grants/setPreset` has an applier: a preset that records the choice
//      without installing anything is a fake success.
//
// ## Why the CLIENTS are measured with the COMPILER'S OWN PARSER
//
// The first version of this gate measured the TypeScript side with a
// Java-flavoured "strip the comments" scanner.  That scanner has no notion
// of a REGEX LITERAL, so the backticks in `line.ts`'s fence regex opened a
// "template literal" that swallowed two thousand lines of code -- and the
// gate reported "the line renderer does not call grants/setPreset" about
// code that was sitting right there.
//
// ⇒ the CLIENT side is measured with `typescript`'s own parser (`ts`), so
// the answer does not depend on a hand-written scanner guessing where a
// string ends.  The Java side keeps its own scanner (Java has no regex
// literals in these files) and THAT scanner has a self-check.
//
// ## Reverse checks
//
// The reverse checks run THIS gate's OWN comparison against a mutated COPY of
// an input.  A second, approximate implementation would prove nothing.

import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync, readdirSync, statSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import tsCompiler from "typescript";
import { loadTsModule } from "./load-ts-module.mjs";

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, "..", "..");
const repo = join(root, "..");

const java = (...parts) =>
  join(
    repo,
    "aethercode",
    "aethercode-permission",
    "src",
    "main",
    "java",
    "org",
    "aethercode",
    "permission",
    ...parts,
  );
const javaSdk = (...parts) =>
  join(
    repo,
    "aethercode",
    "aethercode-sdk",
    "src",
    "main",
    "java",
    "org",
    "aethercode",
    "sdk",
    ...parts,
  );
const javaTasks = (...parts) =>
  join(
    repo,
    "aethercode",
    "aethercode-tasks",
    "src",
    "main",
    "java",
    "org",
    "aethercode",
    "tasks",
    ...parts,
  );
const javaProtocol = (...parts) =>
  join(
    repo,
    "aethercode",
    "aethercode-protocol",
    "src",
    "main",
    "java",
    "org",
    "aethercode",
    "protocol",
    ...parts,
  );

const presetsPath = java("preset", "PermissionPresets.java");
const documentPath = java("policy", "PermissionDocument.java");
const enginePath = javaSdk("AetherCodeEngine.java");
const handlersPath = javaTasks("rpc", "GrantHandlers.java");
const grantMethodsPath = javaProtocol("methods", "GrantMethods.java");

const toolsDir = join(
  repo,
  "aethercode",
  "aethercode-tools",
  "src",
  "main",
  "java",
  "org",
  "aethercode",
  "tools",
);

const desktop = (...parts) => join(repo, "aethercode-desktop", "src", ...parts);

/**
 * The PRODUCT's client files.
 *
 * <p>The two `MockRpcServer.ts` files are NOT in this list: a mock is a
 * test double, and mirroring the daemon's published data is what a mock is
 * FOR.  What must not carry a copy is the code the user runs.
 */
const CLIENT_FILES = [
  { name: "src/presetRows.ts", rel: ["presetRows.ts"] },
  {
    name: "src/components/permissions/PresetSelector.tsx",
    rel: ["components", "permissions", "PresetSelector.tsx"],
  },
  {
    name: "src/components/permissions/GrantsManager.tsx",
    rel: ["components", "permissions", "GrantsManager.tsx"],
  },
  { name: "src/tui.tsx", rel: ["tui.tsx"] },
  { name: "src/line.ts", rel: ["line.ts"] },
  { name: "src/state.ts", rel: ["state.ts"] },
  { name: "src/componentKeys.ts", rel: ["componentKeys.ts"] },
  { name: "src/rpc.ts", rel: ["rpc.ts"] },
  {
    name: "aethercode-desktop/src/pages/SettingsPage.tsx",
    rel: null,
    abs: desktop("pages", "SettingsPage.tsx"),
  },
  { name: "aethercode-desktop/src/rpc/queries.ts", rel: null, abs: desktop("rpc", "queries.ts") },
  {
    name: "aethercode-desktop/src/rpc/mutations.ts",
    rel: null,
    abs: desktop("rpc", "mutations.ts"),
  },
  { name: "aethercode-desktop/src/rpc/types.ts", rel: null, abs: desktop("rpc", "types.ts") },
  {
    name: "aethercode-desktop/src/state/AppContext.tsx",
    rel: null,
    abs: desktop("state", "AppContext.tsx"),
  },
];

function readClient(file) {
  const path = file.abs ?? join(root, "src", ...file.rel);
  return { name: file.name, src: readFileSync(path, "utf-8") };
}

// =====================================================================
// the TypeScript scanner -- the compiler's own parser
// =====================================================================

/**
 * Parse a TS/TSX source.
 *
 * @param {string} src
 * @param {string} fileName the name the parser uses to pick TSX vs TS
 */
export function tsParse(src, fileName) {
  return tsCompiler.createSourceFile(
    fileName,
    src,
    tsCompiler.ScriptTarget.Latest,
    true,
    fileName.endsWith(".tsx") ? tsCompiler.ScriptKind.TSX : tsCompiler.ScriptKind.TS,
  );
}

/**
 * The names of the TOP-LEVEL exported VARIABLES.
 *
 * <p>A catalogue the product could use has to be reachable -- an exported
 * one.  A mock's private fixture is not, and a mock is allowed to mirror
 * the daemon.
 */
export function tsExportedNames(src, fileName) {
  const sf = tsParse(src, fileName);
  const out = [];
  for (const stmt of sf.statements) {
    const exported = (stmt.modifiers ?? []).some(
      (m) => m.kind === tsCompiler.SyntaxKind.ExportKeyword,
    );
    if (!exported) continue;
    if (!tsCompiler.isVariableStatement(stmt)) continue;
    for (const d of stmt.declarationList.declarations) {
      if (tsCompiler.isIdentifier(d.name)) out.push(d.name.text);
    }
  }
  return out;
}

/**
 * The string-literal members of every EXPORTED type.
 *
 * <p>The desktop's copy of the catalogue was not a const: it was a TYPE
 * (`"permissive" | "cautious" | "strict"`).  A check that only looked for
 * exported consts would have walked past it.
 */
export function tsExportedTypeLiterals(src, fileName) {
  const sf = tsParse(src, fileName);
  const out = [];
  for (const stmt of sf.statements) {
    const exported = (stmt.modifiers ?? []).some(
      (m) => m.kind === tsCompiler.SyntaxKind.ExportKeyword,
    );
    if (!exported) continue;
    if (!tsCompiler.isTypeAliasDeclaration(stmt) && !tsCompiler.isInterfaceDeclaration(stmt))
      continue;
    const visit = (node) => {
      if (tsCompiler.isLiteralTypeNode(node) && tsCompiler.isStringLiteral(node.literal)) {
        out.push(node.literal.text);
      }
      tsCompiler.forEachChild(node, visit);
    };
    visit(stmt);
  }
  return out;
}

/** Every string literal in the file. */
export function tsStringLiterals(src, fileName) {
  const sf = tsParse(src, fileName);
  const out = [];
  const visit = (node) => {
    if (tsCompiler.isStringLiteral(node) || tsCompiler.isNoSubstitutionTemplateLiteral(node)) {
      out.push(node.text);
    } else if (tsCompiler.isTemplateExpression(node)) {
      out.push(node.head.text);
      for (const span of node.templateSpans) out.push(span.literal.text);
    }
    tsCompiler.forEachChild(node, visit);
  };
  visit(sf);
  return out;
}

/** The names of the functions the file CALLS. */
export function tsCalledNames(src, fileName) {
  const sf = tsParse(src, fileName);
  const out = new Set();
  const visit = (node) => {
    if (tsCompiler.isCallExpression(node) && tsCompiler.isIdentifier(node.expression))
      out.add(node.expression.text);
    tsCompiler.forEachChild(node, visit);
  };
  visit(sf);
  return out;
}

/** The names the file DECLARES at the top level (functions and consts). */
export function tsDeclaredNames(src, fileName) {
  const sf = tsParse(src, fileName);
  const out = [];
  for (const stmt of sf.statements) {
    if (tsCompiler.isFunctionDeclaration(stmt) && stmt.name) out.push(stmt.name.text);
    else if (tsCompiler.isVariableStatement(stmt)) {
      for (const d of stmt.declarationList.declarations) {
        if (tsCompiler.isIdentifier(d.name)) out.push(d.name.text);
      }
    }
  }
  return out;
}

/**
 * Does this literal NAME one of these tools?
 *
 * <p>Token-wise, not by substring: `fs.readFileSync` (Node's `fs`) is not
 * the tool `fs.read`, and a check that cannot tell those apart reports a
 * defect that is not there.
 */
export function literalNamesTool(literal, tool) {
  return literal.split(/[^A-Za-z0-9_.*-]+/).includes(tool);
}

// =====================================================================
// the Java scanners
// =====================================================================

/**
 * Strip the comments out of a JAVA source file.
 *
 * <p>★ A source-shape gate must measure the CODE, not the prose around it.
 * The daemon's own javadoc NAMES the old client vocabulary (`fs.read` and
 * friends) while explaining that those names were wrong -- and a gate that
 * matched the raw text would report the EXPLANATION as the defect.  (The
 * same rule R458 learned on the model picker.)
 *
 * <p>String literals are left alone, so a real name inside a string counts.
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

/**
 * The tool names the daemon's catalogue names.
 *
 * <p>Read off the `new RuleSpec("tool", "decision")` calls -- the ONE place
 * the catalogue is written.
 */
export function catalogueRuleSpecs(src) {
  const out = [];
  const code = stripComments(src);
  for (const m of code.matchAll(/new\s+RuleSpec\(\s*"([^"]+)"\s*,\s*"([^"]+)"\s*\)/g)) {
    out.push({ tool: m[1], decision: m[2] });
  }
  return out;
}

/**
 * The preset ids the daemon publishes.
 *
 * <p>Read off the catalogue CONSTRUCTION (`new Definition(PERMISSIVE, …)`)
 * and resolved against the constants -- NOT off every `public static final
 * String`, because that list also holds the reason prefix, which is not an
 * id.
 */
export function catalogueIds(src) {
  const code = stripComments(src);
  const consts = new Map();
  for (const m of code.matchAll(
    /public\s+static\s+final\s+String\s+([A-Z_][A-Z0-9_]*)\s*=\s*"([^"]*)"/g,
  )) {
    consts.set(m[1], m[2]);
  }
  const out = [];
  for (const m of code.matchAll(/new\s+Definition\(\s*([A-Z_][A-Z0-9_]*)\s*,/g)) {
    const v = consts.get(m[1]);
    if (v !== undefined) out.push(v);
  }
  return out;
}

/**
 * Every tool name the PRODUCT has.
 *
 * <p>Read off the `NAME` constants of the tools in aethercode-tools -- the
 * product's own table, NOT the client's copy (the client's copy is the
 * thing under test).
 */
export function productToolNames(dir) {
  const out = new Set();
  for (const rel of toolSources(dir)) {
    const src = readFileSync(rel, "utf-8");
    for (const m of stripComments(src).matchAll(
      /public\s+static\s+final\s+String\s+NAME\s*=\s*"([^"]+)"/g,
    )) {
      out.add(m[1]);
    }
  }
  return [...out].sort();
}

/** The java sources of the tools module (one level of packages deep). */
function toolSources(dir) {
  const files = [];
  for (const pkg of readdirSafe(dir)) {
    const pkgDir = join(dir, pkg);
    if (!isDir(pkgDir)) continue;
    for (const f of readdirSafe(pkgDir)) {
      if (f.endsWith(".java")) files.push(join(pkgDir, f));
    }
  }
  return files;
}

function readdirSafe(dir) {
  try {
    return readdirSync(dir);
  } catch {
    return [];
  }
}

function isDir(p) {
  try {
    return statSync(p).isDirectory();
  } catch {
    return false;
  }
}

/**
 * The keys the daemon's `grants/list` envelope publishes.
 *
 * <p>Read off the `out.put("...")` calls inside `list` -- the envelope the
 * client reads.
 */
export function envelopeKeys(src) {
  const body = javaMethodBody(src, "list");
  if (!body) return null;
  const keys = new Set();
  for (const m of body.matchAll(/\bout\.put\(\s*"([^"]+)"/g)) keys.add(m[1]);
  return [...keys].sort();
}

/**
 * The fingerprint of the P0: a hand-built policy document body.
 *
 * <p>The bug was a writer that spelled the document out by hand --
 * `"{\"version\":1,\"preset\":\""` -- and wrote it with ONE
 * `Files.writeString`, which REPLACES the document.  The fingerprint is
 * searched across the daemon's modules, because the bug had already
 * appeared TWICE by the time it was found: once in
 * `GrantMethods.defaultPresetWriter`, and once in a dead copy in
 * `SupervisorService` that had NO CALLER AT ALL.
 *
 * <p>⇒ a dead path that still holds a copy of a writer is not a
 * harmless leftover: it is the copy somebody will call one day, and it
 * is the copy that loses data.
 */
export function presetWriterFingerprints(dirs, extraSources = []) {
  const hits = [];
  for (const dir of dirs) {
    for (const file of javaFilesUnder(dir)) {
      const src = readFileSync(file, "utf-8");
      if (/preset\\":\\"/.test(src)) hits.push(file);
    }
  }
  // the in-memory copies count too -- otherwise a reverse check that
  // injects the body into a source it PASSES IN would not be seen, and
  // the check could never fire.
  for (const { name, src } of extraSources) {
    if (/preset\\":\\"/.test(src)) hits.push(name);
  }
  return hits;
}

/** Every java file under a module directory. */
function javaFilesUnder(dir) {
  const out = [];
  const walk = (d) => {
    for (const entry of readdirSafe(d)) {
      const p = join(d, entry);
      if (isDir(p)) walk(p);
      else if (entry.endsWith(".java")) out.push(p);
    }
  };
  if (isDir(dir)) walk(dir);
  return out;
}

/**
 * The body of a Java method, located by its DECLARATION.
 *
 * <p>The declaration must carry a modifier, so a CALL site of the same name
 * can never be mistaken for the definition.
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

// =====================================================================
// the comparison -- ONE implementation, used by the test AND the reverse
// =====================================================================

/** The tool names the OLD client catalogues used -- none of them real. */
const INVENTED_TOOL_NAMES = ["fs.read", "fs.glob", "fs.write", "shell.command", "search.*"];

/**
 * Compare the daemon's SOURCE with the clients' SOURCE.
 *
 * @returns {string[]} the problems; empty means the two agree
 */
export function agreementProblems(input) {
  const {
    presetsSrc,
    documentSrc,
    handlersSrc,
    grantMethodsSrc,
    engineSrc,
    toolsDir: tools,
    clients,
    ts: mod,
  } = input;
  const problems = [];

  // ---- 1. the catalogue names tools the product HAS --------------------
  const specs = catalogueRuleSpecs(presetsSrc);
  if (specs.length === 0) {
    problems.push(
      "could not read the catalogue's rules out of PermissionPresets.java - the gate could not MEASURE it",
    );
  } else {
    const real = new Set(productToolNames(tools));
    for (const spec of specs) {
      if (!real.has(spec.tool)) {
        problems.push(
          `the catalogue names the tool "${spec.tool}" and the product has no such tool ` +
            `(the product's names: ${[...real].join(", ")})`,
        );
      }
      if (spec.decision !== "allow" && spec.decision !== "deny") {
        problems.push(
          `the catalogue's rule for "${spec.tool}" has the decision "${spec.decision}"`,
        );
      }
    }
  }

  // ---- 2. the daemon publishes the envelope the client reads -----------
  const keys = envelopeKeys(handlersSrc);
  if (!keys) {
    problems.push("could not locate GrantHandlers.list - the gate could not MEASURE the envelope");
  } else {
    for (const key of ["grants", "activePreset", "presets"]) {
      if (!keys.includes(key)) {
        problems.push(`the daemon's grants/list envelope does not publish "${key}"`);
      }
    }
  }

  // ---- 3. the two writers of the document KEEP each other's half ------
  if (!/writeRules\s*\(/.test(stripComments(documentSrc))) {
    problems.push(
      "the document has no writeRules - nothing can keep the preset when a rule is added",
    );
  }
  if (!/writePreset\s*\(/.test(stripComments(documentSrc))) {
    problems.push(
      "the document has no writePreset - nothing can keep the rules when a preset is set",
    );
  }
  const docCode = stripComments(documentSrc);
  if (/Files\.writeString\s*\(/.test(docCode)) {
    problems.push(
      "the policy document is written with a single Files.writeString - that REPLACES the whole document, " +
        "so writing one half erases the other",
    );
  }

  // ---- 3b. the P0's fingerprint is nowhere in the daemon --------------
  // The bug had already appeared TWICE: in GrantMethods' writer, and in
  // a DEAD copy in SupervisorService that had no caller at all.  A dead
  // path that still holds a copy of a writer is the copy somebody will
  // call one day -- and it is the copy that loses data.
  const fingerprints = presetWriterFingerprints(input.daemonDirs ?? [], [
    { name: "GrantHandlers.java", src: handlersSrc },
    { name: "GrantMethods.java", src: grantMethodsSrc },
    { name: "PermissionDocument.java", src: documentSrc },
  ]);
  if (fingerprints.length > 0) {
    problems.push(
      "a hand-built policy document body still exists in the daemon: " +
        fingerprints.map((f) => f.split(/[\\/]/).pop()).join(", ") +
        " - writing the document by hand REPLACES it, so that copy erases the user's rules",
    );
  }

  // ---- 4. the preset has an applier -----------------------------------
  const methodsCode = stripComments(grantMethodsSrc);
  if (!/presetApplier/.test(methodsCode)) {
    problems.push(
      "GrantMethods takes no preset applier - the preset would be recorded and never installed " +
        "(a fake success)",
    );
  }
  if (
    !/presets\.apply\s*\(|presetSource\.apply\s*\(|\.apply\(name\)/.test(stripComments(handlersSrc))
  ) {
    problems.push("grants/setPreset does not hand the preset to an applier");
  }
  if (!/applyPermissionPreset/.test(stripComments(engineSrc))) {
    problems.push("the engine cannot apply a preset - the preset has no effect");
  }
  if (!/swapPolicy/.test(stripComments(engineSrc))) {
    problems.push("the engine never swaps the live policy - the preset would change no behaviour");
  }

  // ---- 5. the client keeps no copy -------------------------------------
  const daemonIds = catalogueIds(presetsSrc);
  for (const file of clients) {
    for (const name of tsExportedNames(file.src, file.name)) {
      if (name === "PRESETS" || name === "PRESET_IDS") {
        problems.push(
          `${file.name} exports its own preset catalogue (${name}) - the daemon publishes the real one over ` +
            "`grants/list`",
        );
      }
    }
    // A TYPE that spells out every id the daemon publishes is a copy of
    // the catalogue too (the desktop's copy was exactly that).
    if (
      daemonIds.length > 0 &&
      daemonIds.every((id) => tsExportedTypeLiterals(file.src, file.name).includes(id))
    ) {
      problems.push(
        `${file.name} spells out the daemon's preset ids as a type - that is a copy of the catalogue`,
      );
    }
    for (const literal of tsStringLiterals(file.src, file.name)) {
      for (const invented of INVENTED_TOOL_NAMES) {
        if (!literalNamesTool(literal, invented)) continue;
        problems.push(
          `${file.name} still names "${invented}" - that is not a tool name the product has ` +
            `(the product's names: ${productToolNames(tools).join(", ")})`,
        );
      }
    }
  }

  // ---- 6. both renderers claim the wire --------------------------------
  for (const file of clients.filter((c) => c.name === "src/tui.tsx" || c.name === "src/line.ts")) {
    const label = file.name === "src/tui.tsx" ? "the Ink renderer" : "the line renderer";
    if (!tsCalledNames(file.src, file.name).has("readActivePreset")) {
      problems.push(
        `${label} does not read the daemon's active preset - the "(current)" badge cannot light up`,
      );
    }
    if (!tsStringLiterals(file.src, file.name).includes("grants/setPreset")) {
      problems.push(`${label} does not call grants/setPreset - the preset card would do nothing`);
    }
  }
  const leaf = clients.find((c) => c.name === "src/presetRows.ts");
  if (leaf && !tsDeclaredNames(leaf.src, leaf.name).includes("readPresetRows")) {
    problems.push("the preset leaf module does not read the daemon's catalogue");
  }
  if (mod && typeof mod.readPresetRows === "function") {
    const rows = mod.readPresetRows({
      activePreset: "strict",
      presets: [{ id: "strict", summary: "s", rules: [{ tool: "bash", decision: "deny" }] }],
    });
    if (!Array.isArray(rows) || rows.length !== 1 || rows[0].id !== "strict") {
      problems.push("the reader does not read the daemon's catalogue");
    }
    if (mod.readActivePreset({ activePreset: "strict" }) !== "strict") {
      problems.push("the reader does not read the daemon's active preset");
    }
    if (mod.readActivePreset({}) !== null) {
      problems.push("the reader must report NO active preset as null, not as a guess");
    }
  }

  return problems;
}

// =====================================================================
// 1. the behaviour of the reader
// =====================================================================

const presetRowsMod = await loadTsModule(root, "src/presetRows.ts");

test("R459: the reader reads the daemon's catalogue and the preset on record", () => {
  const answer = {
    grants: [],
    activePreset: "strict",
    presets: [
      {
        id: "permissive",
        summary: "reading and searching never ask; everything else asks",
        rules: [{ tool: "file_read", decision: "allow" }],
      },
      { id: "cautious", summary: "s", rules: [] },
      { id: "strict", summary: "s", rules: [{ tool: "bash", decision: "deny" }] },
    ],
  };
  const rows = presetRowsMod.readPresetRows(answer);
  assert.equal(rows.length, 3, "the catalogue comes from the daemon");
  assert.equal(rows[0].id, "permissive");
  assert.deepEqual(rows[0].rules, [{ tool: "file_read", decision: "allow" }]);
  assert.equal(presetRowsMod.readActivePreset(answer), "strict");
  // an answer with no catalogue is empty, not a crash
  assert.deepEqual(presetRowsMod.readPresetRows({}), []);
  assert.deepEqual(presetRowsMod.readPresetRows(null), []);
  assert.equal(presetRowsMod.readActivePreset({}), null);
});

// =====================================================================
// 2. the cross-language agreement
// =====================================================================

const presetsSrc = readFileSync(presetsPath, "utf-8");
const documentSrc = readFileSync(documentPath, "utf-8");
const handlersSrc = readFileSync(handlersPath, "utf-8");
const grantMethodsSrc = readFileSync(grantMethodsPath, "utf-8");
const engineSrc = readFileSync(enginePath, "utf-8");

const clients = CLIENT_FILES.map(readClient);

const base = {
  presetsSrc,
  documentSrc,
  handlersSrc,
  grantMethodsSrc,
  engineSrc,
  toolsDir: toolsDir,
  daemonDirs: [
    join(repo, "aethercode", "aethercode-permission"),
    join(repo, "aethercode", "aethercode-protocol"),
    join(repo, "aethercode", "aethercode-tasks"),
    join(repo, "aethercode", "aethercode-sdk"),
    join(repo, "aethercode", "aethercode-cli"),
  ],
  clients,
  ts: presetRowsMod,
};

test("R459: the clients and the daemon agree about the preset", () => {
  const problems = agreementProblems(base);
  assert.deepEqual(
    problems,
    [],
    "the clients and the daemon disagree about the preset:\n  - " + problems.join("\n  - "),
  );
});

// =====================================================================
// 3. the gate's own measuring instrument -- a self-check
// =====================================================================

test("SELF-CHECK: a comment naming a tool does not change what the gate measures", () => {
  // The daemon's own javadoc NAMES the old client vocabulary while
  // explaining that it was wrong.  A gate that measured the raw text
  // would report that explanation as the defect -- so the scanner strips
  // comments, and this case proves it.
  const withComment = presetsSrc + "\n// fs.read / fs.glob / fs.write are not tool names\n";
  assert.deepEqual(
    catalogueRuleSpecs(withComment),
    catalogueRuleSpecs(presetsSrc),
    "a comment changed what the scanner measured - the scanner is measuring prose",
  );
});

test("SELF-CHECK: a regex literal with a backtick inside does not change what the TS scanner measures", () => {
  // This is the bug the first version of this gate had: the scanner it
  // used to measure the CLIENTS read the backticks of a regex literal
  // as the opening of a template literal, swallowed two thousand lines
  // of `line.ts`, and reported "the line renderer does not call
  // grants/setPreset" about code that was there.
  //
  // The clients are measured with the compiler's own parser now, so the
  // proof belongs here.
  const line = clients.find((c) => c.name === "src/line.ts");
  const withRegex = line.src + "\nconst fence = /^(```|~~~)/.test(line);\n";
  assert.deepEqual(
    [...tsCalledNames(withRegex, "src/line.ts")].sort(),
    [...tsCalledNames(line.src, "src/line.ts")].sort(),
    "a regex literal changed what the scanner measured - the scanner is measuring prose",
  );
  assert.ok(
    tsStringLiterals(withRegex, "src/line.ts").includes("grants/setPreset"),
    "a regex literal made the scanner lose the RPC name",
  );
});

test("SELF-CHECK: an apostrophe in prose does not change what the TS scanner measures", () => {
  const tui = clients.find((c) => c.name === "src/tui.tsx");
  const withApostrophe = tui.src + "\n// the daemon's answer\n";
  assert.deepEqual(
    [...tsCalledNames(withApostrophe, "src/tui.tsx")].sort(),
    [...tsCalledNames(tui.src, "src/tui.tsx")].sort(),
    "prose changed what the scanner measured",
  );
});

// =====================================================================
// 4. the reverse checks -- they run THIS gate's own comparison
// =====================================================================

test("REVERSE: the catalogue naming a tool the product does not have turns the gate RED", () => {
  const mutated = presetsSrc.replace(
    'new RuleSpec("file_read", "allow")',
    'new RuleSpec("fs.read", "allow")',
  );
  assert.notEqual(mutated, presetsSrc, "the probe did not change the source - re-anchor it");
  const problems = agreementProblems({ ...base, presetsSrc: mutated });
  assert.ok(
    problems.some((p) => p.includes("fs.read")),
    "a catalogue naming a tool that does not exist was not reported: " + JSON.stringify(problems),
  );
});

test("REVERSE: the daemon dropping activePreset turns the gate RED", () => {
  const mutated = handlersSrc.replace('out.put("activePreset", presets.active());', "");
  assert.notEqual(mutated, handlersSrc, "the probe did not change the source - re-anchor it");
  const problems = agreementProblems({ ...base, handlersSrc: mutated });
  assert.ok(
    problems.some((p) => p.includes("activePreset")),
    "a daemon that stopped publishing activePreset was not reported: " + JSON.stringify(problems),
  );
});

test("REVERSE: a client that carries its own catalogue turns the gate RED", () => {
  const mutated = clients.map((c) =>
    c.name === "src/components/permissions/PresetSelector.tsx"
      ? {
          ...c,
          src:
            c.src + '\nexport const PRESETS = [{ id: "fs.read", toolCategories: ["fs.read"] }];\n',
        }
      : c,
  );
  const problems = agreementProblems({ ...base, clients: mutated });
  assert.ok(
    problems.length > 0,
    "a client with its own catalogue was not reported: " + JSON.stringify(problems),
  );
});

test("REVERSE: a client that spells the ids out as a TYPE turns the gate RED", () => {
  const mutated = clients.map((c) =>
    c.name === "src/rpc.ts"
      ? {
          ...c,
          src: c.src + '\nexport type PresetName = "permissive" | "cautious" | "strict";\n',
        }
      : c,
  );
  const problems = agreementProblems({ ...base, clients: mutated });
  assert.ok(
    problems.some((p) => p.includes("copy of the catalogue")),
    "a client that spelled the ids out as a type was not reported: " + JSON.stringify(problems),
  );
});

test("REVERSE: a document writer that replaces the whole file turns the gate RED", () => {
  const mutated = documentSrc.replace(/Files\.writeString\(/, "Files.writeString(");
  const injected = mutated.replace(
    "public static void write(",
    "public static void writeLegacy(Path file, String body) throws IOException { Files.writeString(file, body); }\n\n    public static void write(",
  );
  const problems = agreementProblems({ ...base, documentSrc: injected });
  assert.ok(
    problems.some((p) => p.includes("Files.writeString")),
    "a whole-file writer was not reported: " + JSON.stringify(problems),
  );
});

test("REVERSE: a second hand-built document writer turns the gate RED", () => {
  // The dead copy in SupervisorService is the shape: it had the
  // hand-built body and NO CALLER.  The probe puts the body back into a
  // module the gate scans and the gate must notice.
  const mutated = handlersSrc.replace(
    "public Map<String, Object> setPreset(Object params) {",
    "public Map<String, Object> setPreset(Object params) {\n" +
      '        String body = "{\\"version\\":1,\\"preset\\":\\"" + "strict" + "\\"}";\n',
  );
  assert.notEqual(mutated, handlersSrc, "the probe did not change the source - re-anchor it");
  const problems = agreementProblems({
    ...base,
    handlersSrc: mutated,
    daemonDirs: [join(repo, "aethercode", "aethercode-tasks")],
  });
  assert.ok(
    problems.some((p) => p.includes("hand-built policy document body")),
    "a second hand-built document writer was not reported: " + JSON.stringify(problems),
  );
});

test("REVERSE: a preset applier that goes missing turns the gate RED", () => {
  const mutated = grantMethodsSrc.replace(/presetApplier/g, "unusedApplier");
  assert.notEqual(mutated, grantMethodsSrc, "the probe did not change the source - re-anchor it");
  const problems = agreementProblems({ ...base, grantMethodsSrc: mutated });
  assert.ok(
    problems.some((p) => p.includes("applier")),
    "a missing applier was not reported: " + JSON.stringify(problems),
  );
});

test("REVERSE: one renderer dropping the preset wire turns the gate RED", () => {
  const mutated = clients.map((c) =>
    c.name === "src/line.ts"
      ? { ...c, src: c.src.replace(/readActivePreset\s*\(/g, "readSomethingElse(") }
      : c,
  );
  const problems = agreementProblems({ ...base, clients: mutated });
  assert.ok(
    problems.some((p) => p.includes("line renderer")),
    "a renderer that dropped the preset wire was not reported: " + JSON.stringify(problems),
  );
});
