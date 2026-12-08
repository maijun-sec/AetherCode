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

// THE TUI SUITE RUNNER.
//
// ★ WHY THIS FILE EXISTS ★ the suite used to be run as
//
//     node --test scripts/test/*.test.mjs
//
// from the PACKAGE DIRECTORY, and that "from the package directory" was a
// rule a reader had to remember.  It was not: several gates load a module
// relative to the CWD, so running the same command from the repository
// root made ~18 gates go red on PATHS -- on the ENVIRONMENT, not on the
// product.  A rule that can be got wrong in a way that produces a red
// suite is a rule that trains people to ignore red.
//
// This runner cannot be got wrong: it resolves the package directory from
// its own location, and it runs node there.
//
// ★ WHY IT TAKS A `--only-mutations` / `--exclude-mutations` FLAG ★ the
// mutation batteries bundle and render the WHOLE APP once per case --
// ~2-5 minutes each, and there are several of them.  They are the whole
// reason the suite takes half an hour, and they are the reason it cannot
// run on every change.  The split is explicit here (and visible in
// package.json) instead of being folklore.

import { spawnSync } from "node:child_process";
import { readdirSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
// scripts/test -> the package directory
const pkg = join(here, "..", "..");

const args = process.argv.slice(2);
const onlyMutations = args.includes("--only-mutations");
const excludeMutations = args.includes("--exclude-mutations");
if (onlyMutations && excludeMutations) {
  console.error("--only-mutations and --exclude-mutations are mutually exclusive");
  process.exit(2);
}

const testDir = join(pkg, "scripts", "test");
const all = readdirSync(testDir)
  .filter((n) => n.endsWith(".test.mjs"))
  .sort()
  .map((n) => join(testDir, n));

/** The mutation batteries are the slow ones: they bundle and render the app. */
const isMutation = (p) => p.includes("-mutation.test.mjs");

let files = all;
if (onlyMutations) files = all.filter(isMutation);
else if (excludeMutations) files = all.filter((n) => !isMutation(n));

if (files.length === 0) {
  console.error("no test files selected");
  process.exit(2);
}

console.log(
  `TUI suite: ${files.length} of ${all.length} file(s)` +
    (onlyMutations
      ? " (mutation batteries only)"
      : excludeMutations
        ? " (everything but the mutation batteries)"
        : ""),
);

const res = spawnSync(process.execPath, ["--test", ...files], {
  cwd: pkg,
  stdio: "inherit",
  shell: false,
});
process.exit(res.status === null ? 2 : res.status);
