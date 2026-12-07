#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""★ COUNT A MAVEN REACTOR RUN'S TEST CASES — THE CORRECT WAY ★

This script exists because a number that gets written into a report and into a
message to another team must be **recomputable**, and because the obvious way
to recompute it is quietly wrong.

★ THE PITFALL THIS SCRIPT EXISTS FOR ★ surefire prints its per-class summary
line as::

    [INFO] Tests run: 7, Failures: 0, Errors: 0, Skipped: 0, Time elapsed: … -- in com.acme.FooTest

but as::

    [WARNING] Tests run: 7, Failures: 0, Errors: 0, Skipped: 1, Time elapsed: … -- in com.acme.FooTest

when that class had **skipped** tests — and the same happens to the module's
aggregate line when the module had any skip.  A counting script that anchors on
``[INFO]`` therefore drops **exactly the classes that have skips**: the reported
number gets *smaller* precisely when there is something noteworthy to report.
In this repository that mistake cost two wrong numbers (795/7152 instead of
800/7187, and a "total" that added the module aggregates to the per-class
lines and so counted every fact twice).

★ TWO WAYS TO COUNT, ONE IS RIGHT ★ surefire prints the per-class lines AND a
module aggregate that is their sum.  Adding the two counts every case twice.
This script reports the **per-class sum** as the number, and prints the module
aggregates only as a **cross-check**.

★ THE CROSS-CHECK ★ every module's class-sum must appear among the module
aggregates.  A module whose classes do not add up to a printed aggregate means
the log was read wrong (or the run was interleaved) — that is reported as a
failure, not as a number.

Usage:

    python scripts/count_reactor_tests.py <maven-log> [<maven-log> ...]

Exit codes: ``0`` counted and consistent, ``1`` inconsistent, ``2`` unreadable.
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
import re
import sys
from pathlib import Path

# ★ MATCH THE PAYLOAD, NOT THE LOG LEVEL ★ the whole point of this script.
_PER_CLASS = re.compile(
    r"Tests run:\s*(\d+),\s*Failures:\s*(\d+),\s*Errors:\s*(\d+),\s*Skipped:\s*(\d+)"
    r".*?--\s+in\s+(\S+)\s*$")
_AGGREGATE = re.compile(
    r"Tests run:\s*(\d+),\s*Failures:\s*(\d+),\s*Errors:\s*(\d+),\s*Skipped:\s*(\d+)\s*$")
_BUILDING = re.compile(
    r"^\[INFO\] Building AetherCode (.+?)\s+[\d.]+-SNAPSHOT\s+\[(\d+)/(\d+)\]")


def read_lines(path):
    """The log's lines, decoded for however the shell redirected it.

    PowerShell 5.1 writes ``>`` redirection as UTF-16LE; a shell that writes
    UTF-8 is also common.  Try both, and accept whichever yields a log.
    """
    raw = Path(path).read_bytes()
    for enc in ("utf-16", "utf-8-sig", "utf-8"):
        try:
            text = raw.decode(enc)
        except UnicodeDecodeError:
            continue
        if "Tests run" in text or "BUILD" in text:
            return text.splitlines()
    return raw.decode("utf-8", errors="replace").splitlines()


def count(path):
    """(ok, report) for one Maven log."""
    lines = read_lines(path)
    per_class = []        # (cases, failures, errors, skipped, fqcn)
    aggregates = []       # (cases, failures, errors, skipped)
    per_module = {}       # module label -> [rows]
    current = None

    for line in lines:
        m = _BUILDING.match(line)
        if m:
            current = "%s [%s/%s]" % (m.group(1), m.group(2), m.group(3))
            per_module.setdefault(current, [])
            continue
        m = _PER_CLASS.search(line)
        if m:
            row = (int(m.group(1)), int(m.group(2)), int(m.group(3)), int(m.group(4)))
            per_class.append((row, m.group(5)))
            if current:
                per_module[current].append(row)
            continue
        m = _AGGREGATE.search(line)
        if m:
            aggregates.append(tuple(int(x) for x in m.groups()))

    if not per_class and not aggregates:
        return False, "no surefire output found (is this a Maven log?)"

    cases = sum(r[0] for r, _ in per_class)
    failures = sum(r[1] for r, _ in per_class)
    errors = sum(r[2] for r, _ in per_class)
    skipped = sum(r[3] for r, _ in per_class)

    # Cross-check: each module's class-sum must be one of the printed aggregates.
    aggregate_cases = {a[0] for a in aggregates}
    unmatched = sorted(
        (mod, sum(r[0] for r in rows))
        for mod, rows in per_module.items()
        if rows and sum(r[0] for r in rows) not in aggregate_cases)

    text = "\n".join(lines)
    lines_out = [
        "log                     : %s" % path,
        "test classes            : %d" % len(per_class),
        "distinct class names    : %d" % len({n for _, n in per_class}),
        "TESTS RUN               : %d" % cases,
        "failures / errors       : %d / %d" % (failures, errors),
        "skipped                 : %d" % skipped,
        "module aggregate lines  : %d (sum %d — the SAME cases, do NOT add)"
        % (len(aggregates), sum(a[0] for a in aggregates)),
        "modules in reactor      : %d" % len(per_module),
        "BUILD SUCCESS / FAILURE : %s / %s"
        % ("BUILD SUCCESS" in text, "BUILD FAILURE" in text),
    ]
    if unmatched:
        lines_out.append(
            "INCONSISTENT            : %d module(s) whose classes do not add up to a "
            "printed aggregate: %s" % (len(unmatched), unmatched))
    with_skips = sorted(n for (r, n) in per_class if r[3] > 0)
    if with_skips:
        lines_out.append("classes with skips      : %s" % ", ".join(with_skips))
    return (not unmatched), "\n".join(lines_out)


def main():
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass

    ap = argparse.ArgumentParser()
    ap.add_argument("logs", nargs="+", help="Maven log file(s) to count")
    args = ap.parse_args()

    status = 0
    for path in args.logs:
        try:
            ok, report = count(path)
        except OSError as exc:
            print("log                     : %s\n  UNREADABLE: %s\n" % (path, exc))
            status = 2
            continue
        print(report)
        print()
        if not ok:
            status = 1
    return status


if __name__ == "__main__":
    sys.exit(main())
