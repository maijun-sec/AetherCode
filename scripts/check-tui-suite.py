#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Gate: the TUI's OWN test suite is part of the gate set.

★ WHY THIS GATE EXISTS ★

★ A GATE SET THAT THE MANIFEST DOES NOT KNOW IS A GATE SET NOBODY RUNS ★
The TUI package has its own suite -- 147 test files under
``aethercode-tui/scripts/test/`` -- and for a long time the manifest
(``scripts/run-all-gates.py``) did not contain it, did not exclude it, and
did not mention it.  That is the worst of the three states the manifest's
own doctrine names: "an exclusion that cannot explain itself is
indistinguishable from a gate that nobody runs".

★ AND IT COST SOMETHING REAL ★ R474 retired two ``permission/*`` RPCs and
deleted ``aethercode-tui/src/permissionRpc.ts``.  Two TUI gate files still
pinned the deleted module and the retired method names -- so the TUI suite
was RED -- and the commit shipped with the manifest reporting every gate
green.  The suite had been red since that commit; the manifest could not
see it.

⇒ **"every gate in the manifest is green" is NOT evidence that the TUI
suite is green.**  It is evidence about the manifest.  This gate closes
that gap: the TUI suite is now IN the manifest.

★ WHY ONLY PART OF THE SUITE ★ the mutation batteries (``*-mutation.test.mjs``)
bundle and render the WHOLE APP once per case -- ~2-5 minutes each.  They
are the entire reason the suite takes half an hour, and the entire reason
it could not run on every change.  They are listed in the manifest's
EXCLUDED list WITH THAT REASON, and they are run by
``npm --prefix aethercode-tui run test:mutations``.

★ THE RUNNER CANNOT GET THE CWD WRONG ★ several TUI gates load a module
relative to the process's working directory, so running the suite from the
repository root makes ~18 of them go red on PATHS -- on the ENVIRONMENT,
not on the product.  ``aethercode-tui/scripts/test/run-suite.mjs`` resolves
the package directory from its own location, so "run it from the package
directory" stops being a rule a reader has to remember.

★ A SUITE THAT RAN NOTHING IS NOT GREEN ★ if the runner reports no test
files, or node is missing, this gate exits 2 -- "NOT MEASURED" -- and the
manifest reports that separately from a failure.  A gate that cannot say
"I measured N things" may be measuring nothing.

Usage:
    python -B scripts/check-tui-suite.py
Exit code: 0 (green) / 1 (red) / 2 (not measured)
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
# The above copyright notice and this permission notice shall be included in
# all copies or substantial portions of the Software.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
# OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
# SOFTWARE.

import os
import re
import shutil
import subprocess
import sys
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8", errors="replace")

_HERE = Path(__file__).resolve().parent
_ROOT = _HERE.parent

PKG = _ROOT / "aethercode-tui"
RUNNER = PKG / "scripts" / "test" / "run-suite.mjs"

# ★ THE FLOOR ★ the suite is a SET of files, and a run that collected a
# handful of them is a broken enumeration, not a small suite.  The floor
# is well below the real count so that it only fires when the run itself
# misbehaved.
MIN_FILES = 50


def main():
    problems = []

    if not RUNNER.exists():
        print("NOT MEASURED: the TUI suite runner %s is not there" % RUNNER)
        return 2

    node = shutil.which("node")
    if not node:
        print("NOT MEASURED: node is not on PATH -- the TUI suite cannot be run")
        return 2

    cmd = [node, str(RUNNER), "--exclude-mutations"]
    try:
        proc = subprocess.run(
            cmd,
            cwd=str(PKG),
            capture_output=True,
            timeout=3600,
        )
    except subprocess.TimeoutExpired:
        print("NOT MEASURED: the TUI suite timed out after 3600s")
        return 2

    out = proc.stdout.decode("utf-8", "replace") + proc.stderr.decode("utf-8", "replace")

    # ★ THE INSTRUMENT CHECKS ITSELF FIRST ★ did the runner actually
    # collect the suite?  A runner that silently selected nothing would
    # exit 0 and this gate would report GREEN while measuring nothing.
    m = re.search(r"TUI suite:\s*(\d+)\s+of\s+(\d+)\s+file", out)
    if not m:
        print("NOT MEASURED: the runner did not report how many files it collected")
        print(out[-2000:])
        return 2
    ran, total = int(m.group(1)), int(m.group(2))
    print("the TUI suite: %d of %d file(s) (the mutation batteries are excluded)" % (ran, total))
    if ran < MIN_FILES:
        print("NOT MEASURED: only %d file(s) were collected -- the enumeration is broken" % ran)
        return 2

    if proc.returncode != 0:
        problems.append("the TUI suite is RED (exit code %d)" % proc.returncode)

    # the failing test names, so the report says WHICH gates are red
    failing = re.findall(r"^✖\s+(.+?)\s*\(\d", out, re.M)
    for name in failing[:40]:
        problems.append("  ✖ %s" % name)
    if len(failing) > 40:
        problems.append("  ... and %d more" % (len(failing) - 40))

    if problems:
        print("")
        for p in problems:
            print(p)
        print("")
        print("--- the tail of the suite's own output ---")
        print(out[-4000:])
        return 1

    print("the TUI suite is green")
    return 0


if __name__ == "__main__":
    sys.exit(main())
