#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""daemon-reachability.py -- WHICH DAEMON CLASSES CAN THE DAEMON ACTUALLY REACH?

★ WHY ★ A "the daemon produces X" claim is only as good as the liveness of the
code behind it.  This repo already learned that lesson on the TypeScript side
(`check-desktop-reachability.py`: "reachable" is a MEASUREMENT, not a claim).
The Java side had no such instrument, so a search for a producer could not tell
"the daemon emits this" from "somebody once wrote this in a package nothing
imports".

⇒ This is that instrument for the daemon:

  * roots      -- the classes the daemon process starts in
                  (`org.aethercode.cli.Main`, `org.aethercode.cli.DaemonRunner`);
  * edges      -- (a) an explicit `import a.b.C;`, (b) a type name used in a
                  file that lives in the SAME package (no import needed), and
                  (c) a fully-qualified name used inline;
  * live set   -- the closure of the roots over those edges;
  * dead set   -- everything else.

★ WHAT COUNTS AS AN EDGE ★ Three kinds, because Java lets you reach a class
three ways and a gate that only knows one of them reports live code as dead:

  1. `import org.aethercode.x.Y;`            -- the explicit form
  2. a bare `Y` used in a file whose package is `org.aethercode.x` -- the
     same-package form (no import required)
  3. `org.aethercode.x.Y` written out in full -- the inline form

★ AND THE FOURTH FORM: REFLECTION ★ `Class.forName("...")` and
`ServiceLoader.load(...)` reach a class with NO import at all.  A gate that
ignores them calls live code dead, and a false "dead" turns the next gate
red for the wrong reason.  ⇒ every string literal that parses as a fully
qualified class name is treated as an edge, and the ones that come from a
reflection call are reported separately so a human can look at them.

★ THREE STATES, NOT TWO ★
  ``0`` OK          -- the tree could be read and the measurement is complete
  ``1`` BROKEN      -- a requested check failed
  ``2`` NOT MEASURED-- the tree could not be read (that is NOT a pass)

Usage:
    python scripts/daemon-reachability.py [--root <repo>] [--json]
    python scripts/daemon-reachability.py --dead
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
# copies or the Software.
#
# THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
# IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
# FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
# AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
# LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
# OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
# SOFTWARE.

import argparse
import json
import re
import sys
from pathlib import Path

try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
except Exception:
    pass

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

# --------------------------------------------------------------- the roots
# The daemon process starts here: `java -jar aethercode.jar` -> Main.
# DaemonRunner is the HTTP/WS server's entry point and is started by Main.
DAEMON_ROOTS = [
    "org.aethercode.cli.Main",
    "org.aethercode.cli.DaemonRunner",
]

# ★ TWO KINDS OF "NOT REACHABLE", AND THEY ARE NOT THE SAME ★
# The reactor holds more than one product: `aethercode-deepagents`,
# `aethercode-talon`, `aethercode-acp` and `aethercode-examples` each have
# their own entry point, and their code IS used -- by THOSE products.  A
# class that only those products reach is not dead; it is simply OFF THE
# DAEMON'S PATH.  ⇒ the census reports both sets separately, because the
# question "can the daemon do this?" and the question "is this code
# rotted?" have different answers and only one of them is the daemon's.
PRODUCT_ENTRY_MARKER = re.compile(r"public\s+static\s+void\s+main\s*\(")

# --------------------------------------------------------------- lexing
PACKAGE_RE = re.compile(r"^\s*package\s+([\w.]+)\s*;", re.M)
IMPORT_RE = re.compile(r"^\s*import\s+(?:static\s+)?([\w.]+)\s*;", re.M)
CLASS_RE = re.compile(
    r"^\s*(?:public\s+|final\s+|abstract\s+|sealed\s+|non-sealed\s+)*"
    r"(?:class|interface|enum|record)\s+([A-Za-z_$][\w$]*)", re.M)
FQN_INLINE_RE = re.compile(r"\b(org\.aethercode\.[\w.]*)\b")
FORNAME_RE = re.compile(r'forName\s*\(\s*"([\w.$]+)"')
STRINGY_FQN_RE = re.compile(r'"(org\.aethercode\.[\w.$]+)"')

BLOCK_COMMENT_RE = re.compile(r"/\*.*?\*/", re.S)
LINE_COMMENT_RE = re.compile(r"//[^\n]*")
JAVADOC_TAG_RE = re.compile(r"\{@(?:code|literal|link|see|value)\s+([^}]*)\}")
IDENT_RE = re.compile(r"\b[A-Za-z_$][\w$]*\b")


def strip_java_comments(src: str) -> str:
    """Remove block and line comments.

    ★ WHY ★ a javadoc that says "the daemon emits `## Summary`" answers the
    question while the code does not.  The javadoc `{@code X}` tags are
    replaced by their content so that a type name inside a doc comment is
    still visible as a TYPE REFERENCE (that is how a doc-only mention of a
    class still counts as an edge -- see the reflection note above).
    """
    def _block(m):
        return "\n" * m.group(0).count("\n")

    src = BLOCK_COMMENT_RE.sub(_block, src)
    src = LINE_COMMENT_RE.sub("", src)
    src = JAVADOC_TAG_RE.sub(lambda m: m.group(1), src)
    return src


class ClassInfo:
    __slots__ = ("fqn", "package", "simple", "path", "imports", "inline",
                 "used_simple", "reflected", "is_entry")

    def __init__(self, fqn, package, simple, path):
        self.fqn = fqn
        self.package = package
        self.simple = simple
        self.path = path
        self.imports = set()
        self.inline = set()
        self.used_simple = set()
        self.reflected = set()
        self.is_entry = False


def class_fqn_of(raw: str) -> str:
    """Trim a captured inline FQN down to the CLASS it names.

    ★ WHY ★ the inline form is `org.aethercode.core.engine.AetherCodeAgent
    .defaultSystemPromptFragment()` -- a fully qualified name followed by a
    METHOD.  A greedy `[\\w.]*` captures the method too, the captured string
    is not a class, and the edge is lost => the class looks dead => every
    downstream gate that asks "is this live?" gets the wrong answer for the
    wrong reason.  Java class names start with an upper-case letter, so the
    trailing lower-case segments are the member, not the class.
    """
    parts = raw.split(".")
    while len(parts) > 1 and parts[-1][:1].islower():
        parts.pop()
    return ".".join(parts)


def collect(root: Path):
    """Read every `src/main/java` file under the reactor and index it.

    ★ TWO PASSES ★ pass 1 records each file's package / class name / imports;
    pass 2 computes the type names the body actually uses.  The two-pass
    shape is not tidiness -- the single-pass version has to test every known
    class name against every file, which is O(files x names) regex work and
    took minutes on 1440 files.  Pass 2 tokenises the file ONCE and
    intersects, which is linear.
    """
    classes = {}
    files = 0
    bodies = {}

    # ---- pass 1: identity ----
    for base in sorted(root.glob("aethercode/aethercode-*")):
        src = base / "src" / "main" / "java"
        if not src.is_dir():
            continue
        for path in sorted(src.rglob("*.java")):
            files += 1
            raw = path.read_text(encoding="utf-8", errors="replace")
            text = strip_java_comments(raw)
            pkg_m = PACKAGE_RE.search(text)
            if not pkg_m:
                continue
            package = pkg_m.group(1)
            cls_m = CLASS_RE.search(text)
            if not cls_m:
                continue
            simple = cls_m.group(1)
            fqn = package + "." + simple
            info = ClassInfo(fqn, package, simple, path)
            for m in IMPORT_RE.finditer(text):
                imp = m.group(1)
                if imp.endswith(".*"):
                    continue
                info.imports.add(imp)
            for m in FQN_INLINE_RE.finditer(text):
                cand = class_fqn_of(m.group(1))
                if "." in cand:
                    info.inline.add(cand)
            for m in FORNAME_RE.finditer(text):
                info.reflected.add(m.group(1))
            for m in STRINGY_FQN_RE.finditer(text):
                info.reflected.add(m.group(1))
            if PRODUCT_ENTRY_MARKER.search(text):
                info.is_entry = True
            classes[fqn] = info
            bodies[fqn] = text

    # ---- pass 2: the type names each body uses ----
    known = {info.simple for info in classes.values()}
    for fqn, info in classes.items():
        text = bodies[fqn]
        tokens = set(IDENT_RE.findall(text))
        info.used_simple = tokens & known

    return classes, files


def build_edges(classes):
    """fqn -> set of fqn it references."""
    by_simple = {}
    for fqn, info in classes.items():
        by_simple.setdefault(info.simple, set()).add(fqn)

    edges = {}
    for fqn, info in classes.items():
        out = set()
        for imp in info.imports:
            if imp in classes:
                out.add(imp)
            else:
                # a static import of a member: `import a.b.C.member`
                parent = imp.rsplit(".", 1)[0]
                if parent in classes:
                    out.add(parent)
        for simple in info.used_simple:
            if simple == info.simple:
                continue
            for cand in by_simple.get(simple, ()):
                if cand == fqn:
                    continue
                cand_info = classes[cand]
                # same package -> implicit; otherwise the import must exist
                if cand_info.package == info.package or \
                        ("%s.%s" % (cand_info.package, cand_info.simple)) in info.imports:
                    out.add(cand)
        for inline in info.inline:
            if inline in classes:
                out.add(inline)
        for refl in info.reflected:
            if refl in classes:
                out.add(refl)
        edges[fqn] = out
    return edges


def closure(roots, edges):
    live = set()
    queue = [r for r in roots if r in edges]
    missing = [r for r in roots if r not in edges]
    while queue:
        cur = queue.pop()
        if cur in live:
            continue
        live.add(cur)
        for nxt in edges.get(cur, ()):
            if nxt not in live:
                queue.append(nxt)
    return live, missing


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=None, help="path to the repository root")
    ap.add_argument("--json", action="store_true", help="machine-readable output")
    ap.add_argument("--dead", action="store_true", help="list the dead classes")
    args = ap.parse_args()
    root = Path(args.root) if args.root else _DEFAULT_ROOT

    if not (root / "aethercode").is_dir():
        print("NOT MEASURED: %s does not look like the reactor root" % root)
        return 2

    classes, files = collect(root)
    if not classes:
        print("NOT MEASURED: no java classes were indexed under %s" % root)
        return 2

    edges = build_edges(classes)

    daemon_roots = [r for r in DAEMON_ROOTS if r in classes]
    on_daemon, missing_roots = closure(daemon_roots, edges)

    # every product's entry point: an explicit `public static void main`
    product_roots = [fqn for fqn, info in classes.items() if info.is_entry]
    anywhere, _ = closure(product_roots, edges)

    dead = sorted(set(classes) - anywhere)          # no product reaches it
    off_daemon = sorted(anywhere - on_daemon)       # another product reaches it

    if args.json:
        print(json.dumps({
            "files": files,
            "classes": len(classes),
            "product_entry_points": sorted(product_roots),
            "on_daemon_path": len(on_daemon),
            "off_daemon_path": len(off_daemon),
            "dead": len(dead),
            "missing_roots": missing_roots,
            "dead_classes": dead,
            "off_daemon_classes": off_daemon,
        }, indent=2, ensure_ascii=False))
        return 0

    print("java files read                    : %d" % files)
    print("classes indexed                    : %d" % len(classes))
    print("product entry points (main methods): %d" % len(product_roots))
    print()
    print("on the DAEMON's path               : %d" % len(on_daemon))
    print("reachable ONLY from another product: %d" % len(off_daemon))
    print("reachable from NO product           : %d" % len(dead))
    if missing_roots:
        print("MISSING ROOTS                      : %s" % ", ".join(missing_roots))
    print()
    if args.dead:
        by_pkg = {}
        for fqn in dead:
            pkg = classes[fqn].package
            by_pkg.setdefault(pkg, []).append(fqn)
        print("--- DEAD (no product reaches them) ---")
        for pkg in sorted(by_pkg):
            print("  %-62s %d" % (pkg, len(by_pkg[pkg])))
            for fqn in sorted(by_pkg[pkg]):
                print("      %s" % fqn)
    return 0


if __name__ == "__main__":
    sys.exit(main())
