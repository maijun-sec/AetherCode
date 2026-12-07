#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""★ CHECK THAT THE MEMORY WIRING REACHES EVERY ENGINE THE CLI BUILDS ★

The downstream's memory article (§4.12) carries the row "the memory
lifecycle is not installed on three paths": the headless ``--print`` run,
the headless ``--stream-json`` run, and the engines the ``createEngine``
RPC materialises for a new session.  Measured before R430: those engines
carried the engine's DEFAULT lifecycle -- a disabled no-op with no store
-- so they recalled nothing, audited nothing, decayed nothing and
extracted nothing, while the daemon's own engine had a real one.

⇒ This gate measures the wiring, not the feature:

  1. every engine the CLI builds gets the memory wiring (the one place
     that builds engines installs it);
  2. the store is built in ONE place (two stores over one database file
     are two truths that drift);
  3. the lifecycle is built in ONE place;
  4. the daemon does not build its own -- it reuses what is there;
  5. the install is idempotent (an engine that already carries a real
     lifecycle keeps it: one lifecycle per engine);
  6. the gate sees something (no vacuous truth).

Exit codes: 0 OK, 1 BROKEN, 2 NOT MEASURED.
"""

# Copyright (c) 2026 maijun
#
# Permission is hereby granted, free of charge, to any person obtaining a copy
# of this software and associated documentation files (the "Software"), to deal
# in the Software without restriction, including without limitation the rights
# to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
# copies of the Software, and to permit persons to whom the Software is
# furnished to do so, subject to the following conditions:
#
# The above copyright notice and this permission notice shall be included in all
# copies or substantial portions of the Software.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
# OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
# SOFTWARE.

import argparse
import os
import re
import shutil
import sys
import tempfile
from pathlib import Path

try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
except Exception:
    pass

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

CLI_MAIN = ("aethercode/aethercode-cli/src/main/java/org/aethercode/cli/")
MAIN_REL = CLI_MAIN + "Main.java"
RUNNER_REL = CLI_MAIN + "DaemonRunner.java"
WIRING_REL = CLI_MAIN + "MemoryWiring.java"

STORE_NEW = re.compile(r"new\s+(?:org\.aethercode\.memory\.)?LayeredMemoryStore\s*\(")
LIFECYCLE_NEW = re.compile(r"new\s+(?:org\.aethercode\.memory\.)?MemoryLifecycle\s*\(")


def cli_main_sources(root: Path):
    """{relative posix path: code} for the CLI module's production sources."""
    out = {}
    base = root / "aethercode" / "aethercode-cli" / "src" / "main" / "java"
    if not base.is_dir():
        return None
    for dirpath, dirs, files in os.walk(base):
        dirs[:] = [d for d in dirs if d not in ("target", "node_modules", ".git")]
        for f in files:
            if not f.endswith(".java"):
                continue
            p = Path(dirpath) / f
            rel = str(p.relative_to(root)).replace("\\", "/")
            try:
                out[rel] = p.read_text(encoding="utf-8")
            except OSError:
                return None
    return out


def method_body(text: str, signature: str) -> str:
    """the body of a method, located by its declaration (not by a call
    site -- a call site would find the wrong method)."""
    i = text.find(signature)
    if i < 0:
        return ""
    j = text.find("{", i)
    if j < 0:
        return ""
    depth = 0
    k = j
    while k < len(text):
        if text[k] == "{":
            depth += 1
        elif text[k] == "}":
            depth -= 1
            if depth == 0:
                break
        k += 1
    return text[j:k + 1]


def run_checks(root: Path):
    problems = []
    checked = 0

    files = cli_main_sources(root)
    if files is None:
        return 0, ["NOT MEASURED: cannot read the CLI module's production sources"]

    for rel in (MAIN_REL, RUNNER_REL, WIRING_REL):
        if rel not in files:
            return 0, ["NOT MEASURED: %s is missing" % rel]

    main_code = files[MAIN_REL]
    runner_code = files[RUNNER_REL]
    wiring_code = files[WIRING_REL]

    # ---- I1: the one place that builds engines installs the wiring -------
    checked += 1
    builder_body = ""
    for sig in ("AetherCodeEngine buildEngineForSession(",
                "AetherCodeEngine buildEngineForSession(org.aethercode.sdk.SessionSpec"):
        candidate = method_body(main_code, sig)
        if candidate and "AetherCodeEngine.builder()" in candidate:
            builder_body = candidate
            break
    if not builder_body:
        problems.append("the method that BUILDS the engine was not found in Main -- "
                        "the gate cannot check a method it cannot locate")
    elif "MemoryWiring.installOn(" not in builder_body:
        problems.append(
            "the method that builds the engine does NOT install the memory wiring -- "
            "every engine the CLI builds (the headless --print / --stream-json runs and "
            "the engines the createEngine RPC materialises) would carry the engine's "
            "default no-op lifecycle: no recall, no audit, no decay, no extraction")

    # ---- I2: the store is built in ONE place ------------------------------
    checked += 1
    store_sites = sorted(rel for rel, code in files.items() if STORE_NEW.search(code))
    if len(store_sites) != 1:
        problems.append(
            "the memory store is built in %d place(s) %s -- two stores over one "
            "database file are two truths that drift" % (len(store_sites), store_sites))

    # ---- I3: the lifecycle is built in ONE place --------------------------
    checked += 1
    lifecycle_sites = sorted(rel for rel, code in files.items() if LIFECYCLE_NEW.search(code))
    if len(lifecycle_sites) != 1:
        problems.append(
            "the memory lifecycle is built in %d place(s) %s -- one engine, one "
            "lifecycle" % (len(lifecycle_sites), lifecycle_sites))

    # ---- I4: the daemon REUSES what is there ------------------------------
    checked += 1
    if STORE_NEW.search(runner_code):
        problems.append(
            "DaemonRunner builds its own memory store -- it must reuse the shared one "
            "(the HTTP path used to build a second store over the same database file)")
    if LIFECYCLE_NEW.search(runner_code):
        problems.append(
            "DaemonRunner builds its own memory lifecycle -- it must reuse the one the "
            "engine already carries (two lifecycles on one engine are two truths)")

    # ---- I5: the install is idempotent ------------------------------------
    checked += 1
    install = method_body(wiring_code, "static MemoryLifecycle installOn(")
    if not install:
        problems.append("MemoryWiring.installOn was not found -- the gate cannot check "
                        "a method it cannot locate")
    elif "existing.store() != null" not in install.replace(" ", " "):
        problems.append(
            "MemoryWiring.installOn does not keep an engine's existing real lifecycle "
            "-- installing twice would put two lifecycles (two truths) on one engine")

    # ---- I6: the gate sees something --------------------------------------
    checked += 1
    if not files:
        problems.append("the gate saw no CLI production sources")
    if len(files) < 5:
        problems.append("the gate saw only %d CLI production source(s) -- the search "
                        "scope is wrong" % len(files))

    return checked, problems


REVERSE_MUTATIONS = [
    ("1. the CLI stops installing the memory wiring",
     MAIN_REL,
     "        MemoryWiring.installOn(engine, MemoryWiring.memoryBase());\n",
     ""),
    ("2. the daemon builds its own store again",
     RUNNER_REL,
     "    static org.aethercode.memory.LayeredMemoryStore buildMemoryStore(",
     "    static org.aethercode.memory.LayeredMemoryStore buildMemoryStore(\n"
     "            // a second store over the same database file\n"
     "            ) { new org.aethercode.memory.LayeredMemoryStore(); return null; }\n"
     "    static org.aethercode.memory.LayeredMemoryStore buildMemoryStore2("),
    ("3. the daemon builds its own lifecycle again",
     RUNNER_REL,
     "    private static void wireMemoryLifecycle(",
     "    private static void wireMemoryLifecycle2(\n"
     "            org.aethercode.sdk.AetherCodeEngine e) {\n"
     "        new org.aethercode.memory.MemoryLifecycle();\n"
     "    }\n\n"
     "    private static void wireMemoryLifecycle("),
    ("4. the install stops being idempotent",
     WIRING_REL,
     "        if (existing != null && existing.store() != null) {",
     "        if (false) {"),
]


def run_reverse(root: Path):
    print("reverse checks: each mutation must turn the gate RED")
    print()
    missed = []
    with tempfile.TemporaryDirectory(prefix="memory-wiring-gate-rev-") as tmp:
        base = Path(tmp) / "tree"
        src = root / "aethercode" / "aethercode-cli" / "src" / "main" / "java"
        for dirpath, dirs, files in os.walk(src):
            dirs[:] = [d for d in dirs if d not in ("target", "node_modules", ".git")]
            for f in files:
                if not f.endswith(".java"):
                    continue
                p = Path(dirpath) / f
                rel = p.relative_to(root)
                dst = base / rel
                dst.parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(p, dst)

        for label, rel, old, new in REVERSE_MUTATIONS:
            path = base / rel
            text = path.read_text(encoding="utf-8")
            if old not in text:
                print("  X SETUP BROKEN: %s -- the mutation anchor is not in the file" % label)
                missed.append(label)
                continue
            path.write_text(text.replace(old, new, 1), encoding="utf-8")
            _checked, problems = run_checks(base)
            if problems:
                print("  OK %-52s -> %d problem(s): %s"
                      % (label, len(problems), problems[0][:100]))
            else:
                print("  X %-52s -> NOT CAUGHT (the mutation survived)" % label)
                missed.append(label)
            path.write_text(text, encoding="utf-8")

    print()
    if missed:
        print("REVERSE BROKEN: %d mutation(s) survived" % len(missed))
        return 1
    print("OK: every mutation was caught (%d reverse check(s))" % len(REVERSE_MUTATIONS))
    return 0


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=None, help="path to the repository root")
    ap.add_argument("--reverse", action="store_true",
                    help="mutate a copy of the tree and assert each invariant is caught")
    args = ap.parse_args()
    root = Path(args.root) if args.root else _DEFAULT_ROOT

    if args.reverse:
        return run_reverse(root)

    print("root: %s" % root)
    print()
    checked, problems = run_checks(root)
    if checked == 0:
        for p in problems:
            print("  X " + p)
        return 2
    for p in problems:
        print("  X " + p)
    print()
    print("checked %d invariant(s)" % checked)
    if problems:
        print("BROKEN: %d problem(s)" % len(problems))
        return 1
    print("OK: every engine the CLI builds carries the memory wiring, the store is "
          "built in one place, and the daemon reuses it.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
