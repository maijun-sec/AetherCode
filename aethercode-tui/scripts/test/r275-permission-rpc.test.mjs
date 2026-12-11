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

// R275 / T-275 -- the TUI's permission RPC surface.
//
// ## WHAT THIS FILE PINS NOW
//
// R275 gave the TUI a typed wrapper module for the daemon's `permission/*`
// RPCs: `src/permissionRpc.ts`, with one exported function per method.
//
// R474 retired two of the five methods it wrapped -- `permission/check`
// and `permission/prompt`, the consent VERDICT RPCs, which had no
// consumer and answered a second, LOOSER version of the question the
// live path already answers.  And the module had ZERO importers: the
// TUI called `permission/list` and `permission/revoke` by name, inline,
// in two different files.
//
// So the module was deleted.  This file no longer pins a wrapper module.
// It pins the two facts that made the deletion right, and it keeps the
// deletion visible:
//
//   1. the module is GONE -- a resurrection would bring back a second,
//      unused copy of the permission surface;
//   2. the daemon's `permission/*` surface is exactly the methods that
//      are really wired, and the two retired ones are served by NEITHER
//      transport.
//
// ## ★ WHY THE RETIREMENT NEEDS A PIN ★
//
// "not in the list" and "not in the product" look identical on a report.
// A name that simply stops appearing is indistinguishable from a name
// nobody ever listed.  The explicit negative assertion is what keeps
// the gap countable instead of invisible.
//
// ## ★ THE ORIGINAL INTENT SURVIVED ★
//
// R275's real subject was never the wrapper module -- it was "the TUI
// sends method names the daemon actually registers".  That is still
// checked below, against the CALL SITES, which is where it always had
// to be read from (R366's whole point: check the registration point,
// not the call site -- and then check the call site too).

import { test } from "node:test";
import assert from "node:assert/strict";
import { existsSync, readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, "..", "..");

const protocolDir = join(
  root,
  "..",
  "aethercode",
  "aethercode-protocol",
  "src",
  "main",
  "java",
  "org",
  "aethercode",
  "protocol",
);
const permissionPath = join(protocolDir, "methods", "PermissionMethods.java");
const httpPath = join(protocolDir, "http", "HttpJsonRpcServer.java");

const permissionSrc = readFileSync(permissionPath, "utf-8");
const httpSrc = readFileSync(httpPath, "utf-8");

/** The `permission/*` names the daemon's PermissionMethods registers. */
function registeredPermissionMethods() {
  const consts = new Map(
    [...permissionSrc.matchAll(/String\s+(METHOD_[A-Z_]+)\s*=\s*"([^"]+)"/g)].map((m) => [
      m[1],
      m[2],
    ]),
  );
  const out = [];
  for (const m of permissionSrc.matchAll(/dispatcher\.register\(\s*(METHOD_[A-Z_]+)\s*,/g)) {
    out.push(consts.get(m[1]) ?? m[1]);
  }
  return out;
}

test("R275: the TUI's permissionRpc.ts wrapper module is GONE (R474)", () => {
  const file = join(root, "src", "permissionRpc.ts");
  assert.equal(
    existsSync(file),
    false,
    "src/permissionRpc.ts is back — it wrapped five method names, two of which " +
      "R474 retired, and the TUI imported it ZERO times",
  );
});

test("R275: the daemon registers exactly the FOUR LIVE permission/* methods", () => {
  // ★ R492 ADDED THE FOURTH ★ `permission/audit` (the read-only query
  // path for the permission trail) joined the three the GRANT store owns.
  // ★ THIS PIN IS A CLOSED SET ★ that is the point of it: a method added
  //   to one transport only, or a name nobody serves, is exactly what it
  //   is here to catch -- so a NEW name has to be added here on purpose.
  assert.deepEqual(
    registeredPermissionMethods().slice().sort(),
    ["permission/audit", "permission/clear", "permission/list", "permission/revoke"],
    "the daemon's permission/* surface changed — update this test AND the TUI's " +
      "call sites (a name the daemon does not serve is -32601)",
  );
});

test("R275: the two retired permission/* methods are served by NEITHER transport", () => {
  for (const retired of ["permission/check", "permission/prompt"]) {
    assert.equal(
      permissionSrc.includes(`"${retired}"`),
      false,
      `${retired} is back in PermissionMethods — it had no consumer, and it ` +
        "answered a second, looser verdict than the live path",
    );
    assert.equal(
      httpSrc.includes(`case "${retired}"`),
      false,
      `${retired} is back in HttpJsonRpcServer's switch`,
    );
  }
});

test("R275: every permission/* method the TUI calls is one the daemon serves", () => {
  // ★ THE ORIGINAL INTENT, READ FROM THE CALL SITES ★ there is no
  // wrapper module any more, so the call sites name the daemon's
  // methods themselves -- and those names must be names the daemon
  // really serves.  A name it does not serve is -32601, and the
  // /consents panel renders an EMPTY list with no error at all.
  const tui = readFileSync(join(root, "src", "tui.tsx"), "utf-8");
  const called = [...tui.matchAll(/\.request\(\s*"(permission\/[a-z]+)"/g)].map((m) => m[1]);
  assert.ok(called.length > 0, "the TUI must call a permission/* method somewhere");
  const served = new Set(registeredPermissionMethods());
  for (const name of called) {
    assert.ok(served.has(name), `the TUI calls ${name}, which the daemon does not serve (-32601)`);
  }
});
