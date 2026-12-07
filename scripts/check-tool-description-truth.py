#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""★ CHECK THAT EVERY DEFAULT A TOOL ADVERTISES IS COMPUTED, NOT RESTATED ★

A tool's description and its parameter schema are **the only two things the
model reads**. When the number in that text is a *literal*, it is a SECOND
COPY of the number the code uses — and the copy that drifts is the one
nobody reads twice, because nobody re-reads a description when the constant
under it changes.

⇒ That is not hypothetical. The bash tool's description said
``Default timeout 30s`` while the code used ``180 000`` (R139 raised the
timeout and left the sentence behind) ⇒ **the model was told a sandbox
boundary that did not exist**.

⇒ This gate checks the SHAPE, so the shape cannot regress:

  1. **a default that a description STATES is expressed by a named
     constant** — a bare literal in the code plus the same literal in the
     description is two copies by construction;
  2. **no description restates the value of a constant used as a default**
     — the description must COMPUTE it from the constant.

★ THE COMMENTS ARE STRIPPED FIRST ★ a javadoc that quotes the old number
("the default used to be 30s") is HISTORY, not a contract; a scanner that
reads it reports a defect that was fixed three rounds ago. Stripping
comments first is what makes this gate answer about the product rather than
about the archaeology.

★ THREE STATES, NOT TWO ★ ``0`` OK, ``1`` BROKEN, ``2`` NOT MEASURED (a file
could not be read — **that is not a pass**).

★ IT REPORTS HOW MANY IT CHECKED ★ a gate that cannot say "I measured N
things" is a gate that may be measuring nothing.

Usage:
    python scripts/check-tool-description-truth.py [--root <repo>]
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

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

# `instanceof Number n ? n.intValue() : EXPR`
_DEFAULT_TERNARY = re.compile(
    r"instanceof\s+Number\s+\w+\s*\?\s*\w+\s*\.\s*intValue\s*\(\s*\)\s*:\s*"
    r"(-?\d+|[A-Z_][A-Z0-9_]*)")
# `intVal(input, "name", EXPR)` — the other shape a default takes
_DEFAULT_HELPER = re.compile(r"\b(?:intVal|intOr)\s*\([^)]*?,\s*(-?\d+|[A-Z_][A-Z0-9_]*)\s*\)")
# a constant's own value
_CONST = re.compile(r"\b(?:int|Integer|long)\s+([A-Z][A-Z0-9_]*)\s*=\s*(-?[\d_]+)\s*;")
# "Default 5." / "Defaults to 200." / "default 30000" inside a string
# ★ A NUMBER MAY BE WRITTEN WITH A THOUSANDS SEPARATOR ★ "180 000" and
# "180_000" and "180000" are the same number ⇒ the pattern has to see all
# three, or a description can restate a constant in the French spelling and
# slip past. (A reverse fixture caught exactly that.)
_STATES_DEFAULT = re.compile(r"(?i)defaults?\s+(?:to\s+)?(-?\d[\d_]*(?:[  ]\d+)*)")
# any standalone number inside a string literal
_ANY_NUMBER = re.compile(r"(?<![\w.])(\d[\d_]*(?:[  ]\d+)*)(?![\w])")


def strip_comments(src: str) -> str:
    """Remove block and line comments; leave string literals untouched."""
    out = []
    i = 0
    n = len(src)
    while i < n:
        c = src[i]
        if c == '"':
            out.append(c)
            i += 1
            while i < n:
                out.append(src[i])
                if src[i] == "\\" and i + 1 < n:
                    out.append(src[i + 1])
                    i += 2
                    continue
                if src[i] == '"':
                    i += 1
                    break
                i += 1
            continue
        if c == "'":
            out.append(c)
            i += 1
            while i < n:
                out.append(src[i])
                if src[i] == "\\" and i + 1 < n:
                    out.append(src[i + 1])
                    i += 2
                    continue
                if src[i] == "'":
                    i += 1
                    break
                i += 1
            continue
        if c == "/" and i + 1 < n and src[i + 1] == "/":
            while i < n and src[i] != "\n":
                i += 1
            continue
        if c == "/" and i + 1 < n and src[i + 1] == "*":
            i += 2
            while i + 1 < n and not (src[i] == "*" and src[i + 1] == "/"):
                i += 1
            i += 2
            continue
        out.append(c)
        i += 1
    return "".join(out)


def literals(t: str):
    """The double-quoted literals of a Java source."""
    out = []
    i = 0
    n = len(t)
    while i < n:
        if t[i] == '"':
            j = i + 1
            buf = []
            while j < n:
                if t[j] == "\\":
                    buf.append(t[j:j + 2])
                    j += 2
                    continue
                if t[j] == '"':
                    break
                buf.append(t[j])
                j += 1
            out.append("".join(buf))
            i = j + 1
            continue
        i += 1
    return out


def digits(value: str) -> str:
    """`180_000` / `180 000` -> `180000`; the form a literal may spell it in."""
    return value.replace("_", "").replace(" ", "").replace("\u00a0", "")


def main():
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass

    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=None, help="path to the repository root")
    args = ap.parse_args()
    root = Path(args.root) if args.root else _DEFAULT_ROOT
    modules = root / "aethercode"

    files = sorted(modules.glob("*/src/main/java/**/*.java"))
    if not files:
        print("NOT MEASURED: no Java sources under %s" % modules)
        return 2

    fail = []
    checked_files = 0
    examined_literals = 0
    examined_constants = 0

    for path in files:
        try:
            raw = path.read_text(encoding="utf-8")
        except OSError as exc:
            print("NOT MEASURED: %s is not readable: %s" % (path, exc))
            return 2
        src = strip_comments(raw)
        lits = literals(src)
        consts = dict((name, digits(val)) for name, val in _CONST.findall(src))

        # ---- the defaults this file actually uses --------------------
        exprs = list(_DEFAULT_TERNARY.findall(src)) + list(_DEFAULT_HELPER.findall(src))
        if not exprs:
            continue
        checked_files += 1

        # ---- 1. a stated default must be a named constant ------------
        for expr in exprs:
            if not expr.lstrip("-").isdigit():
                continue
            # a bare literal default: does a description state it?
            examined_literals += 1
            val = digits(expr)
            for lit in lits:
                m = _STATES_DEFAULT.search(lit)
                if m and digits(m.group(1)) == val:
                    fail.append("%s: the default %s is stated in a description AND written as a "
                                "bare literal in the code ⇒ two copies of one number "
                                "(%r)" % (path.name, expr, lit.strip()[:70]))
                    break

        # ---- 2. no description may restate a constant's value --------
        for expr in exprs:
            if expr.lstrip("-").isdigit():
                continue
            val = consts.get(expr)
            if not val:
                continue
            examined_constants += 1
            for lit in lits:
                for num in _ANY_NUMBER.findall(lit):
                    if digits(num) != val:
                        continue
                    fail.append("%s: the constant %s holds %s, and a description restates it "
                                "as a literal (%r) ⇒ two copies of one number"
                                % (path.name, expr, val, lit.strip()[:70]))
                    break
                else:
                    continue
                break

    print("root: %s" % root)
    print()
    print("java files scanned            : %d" % len(files))
    print("files with parameter defaults: %d" % checked_files)
    print("defaults examined            : %d (of which %d are bare literals, %d are constants)"
          % (examined_literals + examined_constants, examined_literals, examined_constants))
    print("violations                   : %d" % len(fail))
    print()
    if fail:
        for f in fail:
            print("  X " + f)
        print("BROKEN: %d problem(s)" % len(fail))
        return 1
    if examined_literals + examined_constants == 0:
        print("★ NOTHING WAS MEASURED — the scan found no default to check.")
        print("  A gate that measured nothing is not a green gate.")
        return 2
    print("OK: every default the tools advertise is computed from the code's own value.")
    print("    (the POSITIVE half — that the advertised number really is the")
    print("     default — is pinned by the runtime test, not by this source scan.)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
