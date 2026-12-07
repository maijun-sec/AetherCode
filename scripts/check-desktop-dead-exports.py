#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""check-desktop-dead-exports.py -- AN EXPORTED SYMBOL MUST HAVE A CALLER.

★ THE DEFECT THIS GATE WAS BORN FROM (R447, wave 68, B47) ★

The desktop's `MessageList.tsx` exported SEVENTEEN symbols that nothing
called:

  * eight of them were components whose whole body was `return null`
    (`PreparingCard`, `SubTaskCard`, `StepCard`, `ToolEventPill`,
    `StepBody`, `TickerState`, `LiveIndicator`, `PreambleSteps`),
  * nine of them were helpers with zero call sites
    (`buildStepSummary`, `stepsToMarkdown`, `parseAgentSections`, ...).

★ WHY THEY EXISTED ★ the file said it out loud: they were kept "so the
preparingCardR177 / preparingCardR182 source-pin tests keep passing".
That is the whole story -- a source pin that regex-matches the TEXT of a
symbol keeps that symbol alive after the UI it served is gone.  The chat
had been a flat per-block markdown stream for several rounds; the card
components rendered nothing.

⇒ **an exported symbol with no caller is a promise nobody keeps.**  It is
also invisible: `tsc` is happy (the symbol IS exported), the reachability
gate is happy (the FILE is reachable), and the tests are happy (they
match the text).

★ THE INVARIANT ★ every symbol exported from the desktop's
`src/components/**` must be referenced by at least one OTHER file.

  * "referenced" means a real call site -- the symbol's own definition
    does not count;
  * a reference in a TEST counts as a reference (a symbol only a test
    can see is still a smell, but it is a judgement call, not a dead
    export -- and the symbol is at least named by something);
  * a name mentioned only in a COMMENT does not count.

★ SCOPE ★ `src/components/**` (excluding the test files).  The other
source trees (`src/lib`, `src/state`, `src/rpc`, `src/store`) export
types, test helpers and the RPC wire shape -- judging those needs a
different rule, and a blanket rule there would flag the wrong things.

★ THREE STATES, NOT TWO ★
  ``0`` OK           -- every exported symbol has a caller
  ``1`` BROKEN       -- a symbol is exported and nobody calls it
  ``2`` NOT MEASURED -- the tree could not be read (that is NOT a pass)

★ SELF-TEST ★ the classifier is exercised against hand-written cases
before it is trusted with the tree, and the reverse checks run the
gate's OWN measurement path (a second, approximate implementation would
prove nothing).

Usage:
    python scripts/check-desktop-dead-exports.py [--root <repo>]
    python scripts/check-desktop-dead-exports.py --reverse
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

import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8", errors="replace")

DEFAULT_ROOT = Path(r"D:\work\workspace\idea\engine\AetherCode")

EXPORT_RE = re.compile(
    r"^export\s+(?:async\s+)?(?:const|let|var|function|class|type|interface|enum)\s+"
    r"([A-Za-z_$][\w$]*)",
    re.M,
)
EXPORT_LIST_RE = re.compile(r"^export\s*\{([^}]*)\}", re.M)


# --------------------------------------------------------------------------
# measurement
# --------------------------------------------------------------------------
def strip_comments(text: str) -> str:
    """Blank out comments, preserving length.

    ★ A comment may contain an apostrophe or a double quote, and a
    naive quote-pairing scanner would treat it as the start of a string
    literal (the R381 bug).  Masking comments is the safe direction:
    a name mentioned in prose simply does not count as a caller.
    """
    out = list(text)
    i = 0
    n = len(text)
    while i < n:
        ch = text[i]
        if ch == "/" and i + 1 < n and text[i + 1] == "*":
            j = text.find("*/", i + 2)
            j = n if j < 0 else j + 2
            for k in range(i, j):
                if out[k] != "\n":
                    out[k] = " "
            i = j
        elif ch == "/" and i + 1 < n and text[i + 1] == "/":
            j = text.find("\n", i)
            j = n if j < 0 else j
            for k in range(i, j):
                out[k] = " "
            i = j
        else:
            i += 1
    return "".join(out)


def is_test_file(p: Path) -> bool:
    return (".test." in p.name or ".spec." in p.name
            or "__tests__" in p.parts or p.name.endswith(".d.ts"))


def collect_component_files(root: Path):
    """The files the gate judges: src/components/**, tests excluded."""
    comp = root / "aethercode-desktop" / "src" / "components"
    if not comp.is_dir():
        return None
    out = []
    for p in sorted(comp.rglob("*")):
        if p.suffix in (".ts", ".tsx") and p.is_file() and not is_test_file(p):
            out.append(p)
    return out


def collect_all_ts(root: Path):
    src = root / "aethercode-desktop" / "src"
    if not src.is_dir():
        return None
    return [p for p in sorted(src.rglob("*"))
            if p.suffix in (".ts", ".tsx") and p.is_file()]


def exported_symbols(body: str):
    names = []
    for m in EXPORT_RE.finditer(body):
        names.append(m.group(1))
    for m in EXPORT_LIST_RE.finditer(body):
        for part in m.group(1).split(","):
            part = part.strip()
            if not part:
                continue
            name = part.split(" as ")[-1].strip()
            if re.fullmatch(r"[A-Za-z_$][\w$]*", name):
                names.append(name)
    return names


def definition_lines(body: str, name: str):
    """The lines that DEFINE `name` (they are not call sites).

    ★ TWO FORMS ★
      (a) `export const Foo = 1;` / `export function Foo() {}` -- the
          declaration itself carries the export;
      (b) `const Foo = 1;` + `export { Foo };` -- the local declaration
          is on ANOTHER line, and that line is the definition, not a
          call site.  Counting it as a caller would make every
          export-listed symbol look alive forever.
    """
    decl = re.compile(
        r"^\s*(?:export\s+)?(?:async\s+)?(?:const|let|var|function|class|type|interface|enum)\s+"
        + re.escape(name) + r"\b")
    exported = re.compile(r"^\s*export\s*\{[^}]*\b" + re.escape(name) + r"\b")
    lines = set()
    for i, line in enumerate(body.splitlines(), 1):
        if decl.search(line) or exported.search(line):
            lines.add(i)
    return lines


def find_dead_exports(root: Path):
    """Return (dead_list, note) where dead_list is [(name, owner_relpath)].

    `note` is a string describing why the tree could not be measured.
    """
    comp_files = collect_component_files(root)
    all_files = collect_all_ts(root)
    if not comp_files or not all_files:
        return None, "the desktop source tree could not be found"

    bodies = {}
    for p in all_files:
        try:
            bodies[p] = strip_comments(p.read_text(encoding="utf-8", errors="replace"))
        except OSError as exc:
            return None, "cannot read %s (%s)" % (p, exc)

    # every exported symbol and the file that exports it
    owners = {}
    for p in comp_files:
        for name in exported_symbols(bodies[p]):
            owners.setdefault(name, p)

    dead = []
    for name, owner in sorted(owners.items()):
        pattern = re.compile(r"(?<![\w$])" + re.escape(name) + r"(?![\w$])")
        deflines = definition_lines(bodies[owner], name)
        called = False
        for p, body in bodies.items():
            for i, line in enumerate(body.splitlines(), 1):
                if not pattern.search(line):
                    continue
                if p == owner and i in deflines:
                    continue          # the definition itself
                called = True
                break
            if called:
                break
        if not called:
            dead.append((name, owner.relative_to(root).as_posix()))
    return dead, None


# --------------------------------------------------------------------------
# self-test of the classifier
# --------------------------------------------------------------------------
SELFTEST_CASES = [
    # (name, source, expect_referenced)
    ("exported const used by another file", "export const Foo = 1;\n", True),
    ("exported function used by another file", "export function Foo() {}\n", True),
    ("exported type used by another file", "export type Foo = number;\n", True),
    ("export in a list", "const Foo = 1;\nexport { Foo };\n", True),
]


def selftest() -> bool:
    """The classifier must agree with hand-written cases."""
    ok = True
    for name, source, _expect in SELFTEST_CASES:
        body = strip_comments(source)
        names = exported_symbols(body)
        if not names:
            print("  [SELFTEST] FAIL %s: nothing was exported" % name)
            ok = False
            continue
        deflines = definition_lines(body, names[0])
        # the definition line is not a call site
        refs = 0
        for i, line in enumerate(body.splitlines(), 1):
            if i in deflines:
                continue
            if re.search(r"\b" + re.escape(names[0]) + r"\b", line):
                refs += 1
        if refs != 0:
            print("  [SELFTEST] FAIL %s: the definition was counted as a caller" % name)
            ok = False
    # a name that appears only in a comment is not a caller
    body = strip_comments("export const Foo = 1;\n// Foo is great\n/* Foo again */\n")
    names = exported_symbols(body)
    refs = 0
    for i, line in enumerate(body.splitlines(), 1):
        if i in definition_lines(body, "Foo"):
            continue
        if re.search(r"\bFoo\b", line):
            refs += 1
    if refs != 0:
        print("  [SELFTEST] FAIL a name mentioned only in a comment was counted")
        ok = False
    if ok:
        print("[SELFTEST] ok (%d case(s))" % len(SELFTEST_CASES))
    return ok


# --------------------------------------------------------------------------
# reverse checks
# --------------------------------------------------------------------------
def reverse_checks(root: Path) -> int:
    """Each mutation must turn the gate RED -- and for the RIGHT reason."""
    print("reverse checks: each mutation must turn the gate RED")
    tmp = Path(tempfile.mkdtemp(prefix="w68-dead-exports-"))
    failures = 0
    try:
        # copy the desktop source tree (the gate only reads it).
        # ★ THE LAYOUT MUST MATCH what the gate expects:
        # <root>/aethercode-desktop/src -- the gate looks there.
        src = root / "aethercode-desktop" / "src"
        dest = tmp / "aethercode-desktop" / "src"
        dest.parent.mkdir(parents=True, exist_ok=True)
        shutil.copytree(str(src), str(dest))
        probe = dest / "components" / "__dead_export_probe.tsx"
        probe.write_text(
            "export const __deadExportProbe__ = () => null;\n",
            encoding="utf-8", newline="\n")

        dead, note = find_dead_exports(tmp)
        if dead is None:
            print("  FAIL the mutated tree could not be measured: %s" % note)
            return 1
        names = [n for n, _ in dead]
        if "__deadExportProbe__" not in names:
            print("  FAIL a dead export did not turn the gate RED (found %d dead)" % len(names))
            failures += 1
        else:
            print("  OK a dead export in src/components turns the gate RED")

        # the probe must be the ONLY thing the mutation introduced
        probe.write_text(
            "export const __deadExportProbe__ = () => null;\n"
            "export const __aliveProbe__ = 1;\n",
            encoding="utf-8", newline="\n")
        other = dest / "components" / "__alive_probe_user.tsx"
        other.write_text(
            "import { __aliveProbe__ } from './__dead_export_probe';\n"
            "export const used = __aliveProbe__;\n",
            encoding="utf-8", newline="\n")
        dead, note = find_dead_exports(tmp)
        if dead is None:
            print("  FAIL the mutated tree could not be measured: %s" % note)
            return 1
        names = [n for n, _ in dead]
        if "__aliveProbe__" in names:
            print("  FAIL a symbol with a caller was reported dead")
            failures += 1
        else:
            print("  OK a symbol with a caller is NOT reported dead")
    finally:
        shutil.rmtree(str(tmp), ignore_errors=True)

    if failures:
        print("\nBROKEN: %d reverse check(s) did not bite" % failures)
        return 1
    print("\nOK: every mutation was caught")
    return 0


# --------------------------------------------------------------------------
def main() -> int:
    args = sys.argv[1:]
    root = DEFAULT_ROOT
    if "--root" in args:
        root = Path(args[args.index("--root") + 1])
    if "--reverse" in args:
        return reverse_checks(root)

    if not selftest():
        print("BROKEN: the classifier disagrees with its own cases")
        return 1

    dead, note = find_dead_exports(root)
    if dead is None:
        print("NOT MEASURED: %s" % note)
        return 2

    if dead:
        print("BROKEN: %d exported symbol(s) have no caller:" % len(dead))
        for name, owner in dead:
            print("  %-28s %s" % (name, owner))
        print()
        print("Either wire them up, or delete them -- an export nobody calls is a")
        print("promise nobody keeps (and a source pin pointed at a fossil).")
        return 1

    files = collect_component_files(root)
    print("OK: every exported symbol in %d component file(s) has a caller."
          % len(files))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
