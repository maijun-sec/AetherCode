#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""CHECK THE DEFAULT COMPACTION CAP -- ONE NUMBER, ONE HOME.

★ THE GAP THIS COMES FROM ★ the peer's gap analysis found three
implementations of the compaction role that the live path never touches
(``AutoCompact`` / ``AutoCompactAdapter`` / ``CompactGate``).  Reading
what pointed at them turned up something sharper: the live path's
DEFAULT CONTEXT WINDOW was written in three places.

  * ``AutoCompact.DEFAULT_EFFECTIVE_CAP_TOKENS`` -- a constant in a class
    the live path never constructs;
  * the engine's default-build fallback -- the literal ``200_000``;
  * the pre-flight gate's fallback -- the literal ``200_000`` again.

The two live copies were kept in step by a COMMENT that pointed at the
orphan's copy.  And the pointer was not even usable: ``aethercode-core``
does not depend on ``aethercode-compact``, so the core-side reader could
not NAME the constant it was told to match.  A number that a reader has to
take on trust is a number that will drift.

⇒ The owner is now ``CompactConfig.DEFAULT_EFFECTIVE_CAP_TOKENS``, in a
module every reader already depends on, and this gate holds it there:

  1. ``CompactConfig`` declares the constant (the one home).
  2. ``AutoCompact`` does NOT declare a second copy of it.
  3. the engine's default-build fallback READS the constant -- no literal.
  4. the pre-flight gate's fallback READS the constant -- no literal.
  5. the constant has exactly ONE declaration in the whole production tree.

THREE STATES, NOT TWO: ``0`` OK, ``1`` BROKEN, ``2`` NOT MEASURED (and
NOT MEASURED is not a pass).

Usage:

    python scripts/check-compact-default-cap.py [--root <repo>]
    python scripts/check-compact-default-cap.py --reverse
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
import shutil
import sys
import tempfile
from pathlib import Path

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

CONFIG = ("aethercode/aethercode-core/src/main/java/org/aethercode/core/compact/"
          "CompactConfig.java")
AUTO_COMPACT = ("aethercode/aethercode-compact/src/main/java/org/aethercode/compact/"
                "AutoCompact.java")
ENGINE = ("aethercode/aethercode-sdk/src/main/java/org/aethercode/sdk/"
          "AetherCodeEngine.java")
QUERY_ENGINE = ("aethercode/aethercode-core/src/main/java/org/aethercode/core/"
                "engine/QueryEngine.java")

ALL_FILES = (CONFIG, AUTO_COMPACT, ENGINE, QUERY_ENGINE)

CONST = "DEFAULT_EFFECTIVE_CAP_TOKENS"
OWNER = "CompactConfig." + CONST
DECL = "public static final int %s = 200_000;" % CONST


def strip_comments(src: str) -> str:
    """Remove block and line comments, leaving string literals alone."""
    out = []
    i = 0
    n = len(src)
    in_block = False
    in_line = False
    in_str = False
    in_chr = False
    while i < n:
        c = src[i]
        nxt = src[i + 1] if i + 1 < n else ""
        if in_line:
            if c == "\n":
                in_line = False
                out.append(c)
            else:
                out.append(" ")
            i += 1
            continue
        if in_block:
            if c == "*" and nxt == "/":
                in_block = False
                out.append("  ")
                i += 2
                continue
            out.append("\n" if c == "\n" else " ")
            i += 1
            continue
        if in_str:
            out.append(c)
            if c == "\\" and i + 1 < n:
                out.append(src[i + 1])
                i += 2
                continue
            if c == '"':
                in_str = False
            i += 1
            continue
        if in_chr:
            out.append(c)
            if c == "\\" and i + 1 < n:
                out.append(src[i + 1])
                i += 2
                continue
            if c == "'":
                in_chr = False
            i += 1
            continue
        if c == "/" and nxt == "*":
            in_block = True
            out.append("  ")
            i += 2
            continue
        if c == "/" and nxt == "/":
            in_line = True
            out.append("  ")
            i += 2
            continue
        if c == '"':
            in_str = True
            out.append(c)
            i += 1
            continue
        if c == "'":
            in_chr = True
            out.append(c)
            i += 1
            continue
        out.append(c)
        i += 1
    return "".join(out)


def read(root: Path, rel: str):
    p = root / rel
    try:
        return p.read_text(encoding="utf-8")
    except Exception as exc:  # pragma: no cover
        return None, str(exc)


def flat_of(code: str) -> str:
    """One line, one space, no package prefix -- for call-shaped predicates.

    A predicate that spans two source lines cannot be matched by a plain
    ``in`` check, and a predicate that names the package cannot be read.
    """
    flat = re.sub(r"\s+", " ", code)
    return flat.replace("org.aethercode.core.compact.", "")


def run_checks(root: Path):
    problems = []
    checked = 0
    texts = {}
    for rel in ALL_FILES:
        raw = read(root, rel)
        if raw is None:
            problems.append("NOT MEASURED: %s could not be read: %s" % (rel, raw[1]))
            continue
        texts[rel] = raw
    if len(texts) != len(ALL_FILES):
        return checked, problems

    code = {rel: strip_comments(t) for rel, t in texts.items()}

    # -- 1. the one home --------------------------------------------------
    checked += 1
    if DECL not in code[CONFIG]:
        problems.append("1. CompactConfig does not declare %s -- the default cap has "
                        "no owner" % CONST)

    # -- 2. the orphan does not keep a second copy -------------------------
    checked += 1
    if "public static final int %s" % CONST in code[AUTO_COMPACT]:
        problems.append("2. AutoCompact declares its own %s -- the number has two homes "
                        "again, and the second one is in a class the live path never "
                        "constructs" % CONST)

    # -- 3. the engine reads the constant ----------------------------------
    checked += 1
    if OWNER not in code[ENGINE]:
        problems.append("3. the engine's default-build fallback does not read %s -- it "
                        "writes the number itself, and the two copies drift"
                        % OWNER)

    # -- 4. the pre-flight gate reads the constant -------------------------
    # ★ THE ARGUMENT OF THAT CALL, NOT "THE FILE MENTIONS IT" ★ the
    # first mention of the constant is in the log line, so a file-wide
    # search would stay green even after the fallback went back to the
    # literal.  The predicate is therefore the CALL: its argument has to
    # BE the constant.
    checked += 1
    flat = flat_of(code[QUERY_ENGINE])
    if "CompactConfig.forContextWindow( 200_000" in flat:
        problems.append("4. the pre-flight gate's fallback writes the cap as a literal "
                        "-- one number, one home")
    elif "CompactConfig.forContextWindow( CompactConfig.DEFAULT_EFFECTIVE_CAP_TOKENS)" \
            not in flat:
        problems.append("4. the pre-flight gate's fallback does not read %s -- it "
                        "writes the number itself" % OWNER)

    # -- 5. exactly ONE declaration in the tree ----------------------------
    # ★ COUNT THE DECLARATIONS, NOT THE FILES ★ a second copy INSIDE
    # the owner is still a second copy.
    checked += 1
    decls = []
    total = 0
    for rel, text in code.items():
        n = len(re.findall(r"\bint\s+%s\s*=" % CONST, text))
        if n:
            decls.append("%s x%d" % (rel, n))
            total += n
    if total != 1:
        problems.append("5. the constant %s is declared %d time(s) (%s) -- one number, "
                        "one home" % (CONST, total, ", ".join(decls)))

    return checked, problems


REVERSE_MUTATIONS = [
    ("1. the owner declares it",
     CONFIG, DECL, "public static final int %s = 160_000;" % CONST,
     "does not declare"),
    ("2. the orphan keeps a second copy",
     AUTO_COMPACT,
     "public AutoCompact(ChatClient chatClient) {",
     "public static final int %s = 200_000;\n\n    public AutoCompact(ChatClient chatClient) {" % CONST,
     "declares its own"),
    ("3. the engine reads the constant",
     ENGINE, "org.aethercode.core.compact.CompactConfig.%s;" % CONST,
     "200_000;", "does not read"),
    ("4. the pre-flight gate reads the constant",
     QUERY_ENGINE, "org.aethercode.core.compact.CompactConfig.%s);" % CONST,
     "200_000);", "writes the cap as a literal"),
    ("5. one declaration in the tree",
     CONFIG, DECL, DECL + "\n    private static final int %s = 200_000;" % CONST,
     "is declared 2 time(s)"),
]


def run_reverse(root: Path):
    print("reverse checks: each mutation must turn the gate RED")
    print()
    missed = []
    with tempfile.TemporaryDirectory(prefix="cap-gate-rev-") as tmp:
        base = Path(tmp) / "tree"
        for rel in ALL_FILES:
            dst = base / rel
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(root / rel, dst)

        for label, rel, old, new, expect in REVERSE_MUTATIONS:
            path = base / rel
            text = path.read_text(encoding="utf-8")
            if old not in text:
                print("  X SETUP BROKEN: %s -- the mutation anchor is not in the file"
                      % label)
                missed.append(label)
                continue
            path.write_text(text.replace(old, new, 1), encoding="utf-8")
            _checked, problems = run_checks(base)
            if not problems:
                print("  X %-52s -> NOT CAUGHT (the mutation survived)" % label)
                missed.append(label)
            elif not any(expect in p for p in problems):
                print("  X %-52s -> caught, but for the WRONG reason (%s)"
                      % (label, problems[0][:90]))
                missed.append(label)
            else:
                print("  OK %-52s -> %d problem(s): %s"
                      % (label, len(problems), problems[0][:90]))
            path.write_text(text, encoding="utf-8")

    print()
    if missed:
        print("REVERSE BROKEN: %d mutation(s) survived" % len(missed))
        return 1
    print("OK: every mutation was caught by the rule it claims to test (%d reverse check(s))"
          % len(REVERSE_MUTATIONS))
    return 0


def main():
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass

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
    for p in problems:
        print("  X " + p)
    print()
    print("checked %d invariant(s)" % checked)
    if problems:
        print("BROKEN: %d problem(s)" % len(problems))
        return 1
    print("OK: the default compaction cap has one home, and the live path reads it.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
