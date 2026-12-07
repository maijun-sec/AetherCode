#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""★ CHECK THAT THE DAEMON'S TWO TRANSPORTS SERVE THE SAME METHODS ★

The daemon answers on TWO transports:

  * **stdio** -- a {@code JsonRpcDispatcher} the daemon fills with
    {@code dispatcher.register("<name>", …)} calls;
  * **HTTP+WS** -- {@code HttpJsonRpcServer}, which routes by a
    hand-rolled {@code switch} over the method name.

They are maintained in parallel and they DRIFT.  Measured before R429:
the stdio dispatcher served **166** names, the HTTP switch served
**158**, and the eight that only stdio answered were exactly the eight
{@code paperCompat.*} names -- so the desktop, the TUI and every other
HTTP client got {@code -32601 method not found} for a capability that
existed in the product.

★ WHY A GATE AND NOT A FIX ★ the fix adds the missing arms; the gate is
what stops the next one from being added only to one transport.  The
R420m {@code compact/probe} and the R720 {@code memory/*} gaps are the
same disease, and both were found by hand, months apart.

★ THE MEASUREMENT RULES ARE THE MANIFEST'S ★ the public-surface manifest
({@code PublicSurfaceManifestR420cTest}) already computes "which names
does the daemon serve" from the sources, using two rules that matter:

  1. a name registered by a class that PRODUCTION never instantiates
     registers nothing at all (it is dead on BOTH transports);
  2. a constant reference is resolved against the constants of the
     declaring file.

This gate uses the same two rules, so the numbers it prints and the
numbers the manifest publishes cannot disagree.

★ WHY THE COMMENTS ARE STRIPPED ★ every check asks "does this code CALL
X".  A comment that says {@code dispatcher.register("x", …)} would
answer yes while the code does not.

Exit codes: 0 OK, 1 BROKEN, 2 NOT MEASURED (could not read the tree).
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
import json
import os
import re
import shutil
import sys
import tempfile
from collections import defaultdict
from pathlib import Path

try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
except Exception:
    pass

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

HTTP_REL = ("aethercode/aethercode-protocol/src/main/java/org/aethercode/protocol/"
            "http/HttpJsonRpcServer.java")
PORT_REL = ("aethercode/aethercode-protocol/src/main/java/org/aethercode/protocol/"
            "methods/PaperCompatPort.java")
MANIFEST_REL = "public-surface.json"

# --------------------------------------------------------------- comment strip
def strip_comments(src: str) -> str:
    """Remove block and line comments, leaving string literals alone.

    Newlines are preserved so line-based patterns still work.
    """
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
            out.append(c if c == "\n" else " ")
            i += 1
            continue
        if in_str:
            out.append(c)
            if c == "\\" and i + 1 < n:
                out.append(nxt)
                i += 2
                continue
            if c == '"':
                in_str = False
            i += 1
            continue
        if in_chr:
            out.append(c)
            if c == "\\" and i + 1 < n:
                out.append(nxt)
                i += 2
                continue
            if c == "'":
                in_chr = False
            i += 1
            continue
        if c == "/" and nxt == "/":
            in_line = True
            out.append("  ")
            i += 2
            continue
        if c == "/" and nxt == "*":
            in_block = True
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


# ------------------------------------------------------------------ the sources
REGISTER_RE = re.compile(r"dispatcher\.register\(\s*([A-Za-z_\"][^,)]*?)\s*,")
CONST_RE = re.compile(r"\bString\s+([A-Z][A-Z0-9_]*)\s*=\s*\"([^\"]*)\"")
NEW_RE = re.compile(r"new\s+((?:[A-Za-z_][A-Za-z0-9_]*\.)*)([A-Za-z_][A-Za-z0-9_]*)\s*\(")
CASE_RE = re.compile(r"case\s+\"([^\"]+)\"\s*->")
PORT_METHOD_RE = re.compile(r"\bObject\s+([A-Za-z_][A-Za-z0-9_]*)\s*\(Object params\)\s*;")
PAPER_ARM_RE = re.compile(
    r"case\s+\"([^\"]+)\"\s*->\s*routePaperCompat\(\s*p\s*->\s*p\.([A-Za-z_][A-Za-z0-9_]*)\(params\)\s*\)\s*;")
SET_PORT_RE = re.compile(r"\.setPaperCompatPort\s*\(")


def production_sources(root: Path):
    """{relative posix path: code} for every production .java under aethercode/."""
    out = {}
    aether = root / "aethercode"
    if not aether.is_dir():
        return None
    for dirpath, dirs, files in os.walk(aether):
        dirs[:] = [d for d in dirs if d not in ("target", "node_modules", ".git")]
        for f in files:
            if not f.endswith(".java"):
                continue
            p = Path(dirpath) / f
            s = str(p).replace("\\", "/")
            if "/src/main/java/" not in s:
                continue
            rel = str(p.relative_to(root)).replace("\\", "/")
            try:
                out[rel] = p.read_text(encoding="utf-8")
            except OSError:
                return None
    return out


def stdio_surface(files):
    """(served names, dead names, name -> owning classes) with the manifest's rules."""
    declared = defaultdict(set)
    instantiated = set()
    for rel, code in files.items():
        code = strip_comments(code)
        stem = Path(rel).stem
        constants = dict(CONST_RE.findall(code))
        for arg in REGISTER_RE.findall(code):
            arg = arg.strip()
            if arg.startswith('"') and arg.endswith('"'):
                name = arg[1:-1]
            else:
                name = constants.get(arg)
            if name:
                declared[name].add(stem)
        for _qual, simple in NEW_RE.findall(code):
            instantiated.add(simple)
    served = {n for n, owners in declared.items() if owners & instantiated}
    dead = {n for n, owners in declared.items() if not (owners & instantiated)}
    return served, dead, declared


def run_checks(root: Path):
    problems = []
    checked = 0

    files = production_sources(root)
    if files is None:
        return 0, ["NOT MEASURED: cannot read the production sources under %s" % (root / "aethercode")]

    # the keys of `files` are posix-style relative paths
    http_rel = HTTP_REL
    port_rel = PORT_REL
    for rel in (http_rel, port_rel):
        if rel not in files:
            return 0, ["NOT MEASURED: %s is missing" % rel]

    http_code = strip_comments(files[http_rel])
    port_code = strip_comments(files[port_rel])

    stdio_served, stdio_dead, _declared = stdio_surface(files)
    http_names = set(CASE_RE.findall(http_code))

    manifest_path = root / MANIFEST_REL
    if not manifest_path.is_file():
        return 0, ["NOT MEASURED: %s is missing" % MANIFEST_REL]
    try:
        manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
        listed = list(manifest["categories"]["rpc_method_names"])
        listed_dead = list(manifest["categories"]["rpc_method_names_not_served"])
    except Exception as e:
        return 0, ["NOT MEASURED: cannot read the manifest: %s" % e]

    # ---- I6: the gate must see something (no vacuous truth) --------------
    checked += 1
    if not stdio_served or not http_names:
        problems.append(
            "the gate sees nothing: stdio=%d http=%d -- a gate that measures "
            "an empty set is green for the wrong reason" % (len(stdio_served), len(http_names)))

    # ---- I1: the two transports serve the SAME names ----------------------
    checked += 1
    stdio_only = sorted(stdio_served - http_names)
    http_only = sorted(http_names - stdio_served)
    if stdio_only:
        problems.append(
            "served on STDIO but DEAD on HTTP (-32601 for the desktop): %s -- "
            "add the arm to HttpJsonRpcServer's dispatch switch" % ", ".join(stdio_only))
    if http_only:
        problems.append(
            "served on HTTP but DEAD on stdio: %s -- register it on the "
            "dispatcher as well" % ", ".join(http_only))

    # ---- I2: the published surface is served on BOTH transports ------------
    checked += 1
    for name in listed:
        if name not in stdio_served:
            problems.append(
                "%s is published as served but the stdio dispatcher does not "
                "serve it" % name)
        if name not in http_names:
            problems.append(
                "%s is published as served but the HTTP transport does not "
                "route it" % name)

    # ---- I2b: the published surface is COMPLETE ---------------------------
    # ★ THE OTHER HALF ★ I2 catches a name that is published but not served.
    # This catches the opposite: a name the daemon DOES serve but nobody
    # was told about. Without this half, dropping one name from the
    # manifest would look like a clean-up and not like a silent hole.
    checked += 1
    unlisted = sorted((stdio_served | http_names) - set(listed))
    if unlisted:
        problems.append(
            "the daemon serves %d name(s) the published surface does not "
            "name: %s -- a client that reads the manifest would never call "
            "them" % (len(unlisted), ", ".join(unlisted[:12])))

    # ---- I3: the published dead surface is dead on BOTH --------------------
    checked += 1
    for name in listed_dead:
        if name in stdio_served or name in http_names:
            problems.append(
                "%s is published as NOT served, but a transport serves it -- "
                "the two published lists and the code disagree" % name)

    # ---- I4: the paper-compat port and the arms agree ---------------------
    checked += 1
    port_methods = set(PORT_METHOD_RE.findall(port_code))
    arms = PAPER_ARM_RE.findall(http_code)
    arm_methods = [m for _n, m in arms]
    arm_names = [n for n, _m in arms]
    if not port_methods:
        problems.append(
            "PaperCompatPort declares no method -- the contract is empty, so "
            "the gate below would pass vacuously")
    dup = {m for m in arm_methods if arm_methods.count(m) > 1}
    if dup:
        problems.append(
            "the HTTP switch routes the same port method twice: %s" % ", ".join(sorted(dup)))
    missing = sorted(port_methods - set(arm_methods))
    if missing:
        problems.append(
            "PaperCompatPort declares methods the HTTP switch never routes: %s"
            % ", ".join(missing))
    extra = sorted(set(arm_methods) - port_methods)
    if extra:
        problems.append(
            "the HTTP switch routes port methods the contract does not declare: %s"
            % ", ".join(extra))
    dup_names = sorted({n for n in arm_names if arm_names.count(n) > 1})
    if dup_names:
        problems.append(
            "the HTTP switch routes the same paper-compat name twice: %s"
            % ", ".join(dup_names))

    # ---- I5: production installs the port on the HTTP transport -----------
    checked += 1
    installers = []
    for rel, code in files.items():
        if SET_PORT_RE.search(strip_comments(code)):
            installers.append(rel)
    if not installers:
        problems.append(
            "no production code installs the paper-compat port -- the HTTP "
            "route would answer 'not configured' on every daemon")

    return checked, problems


# --------------------------------------------------------------- reverse checks
REVERSE_MUTATIONS = [
    ("1. the HTTP transport loses a paper-compat arm",
     HTTP_REL,
     '            case "paperCompat.redflag.inspect"        -> routePaperCompat(p -> p.redflagInspect(params));\n',
     ""),
    ("2. the stdio path loses a paper-compat registration",
     "aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/papercompat/PaperCompatRpc.java",
     '        dispatcher.register("paperCompat.redflag.inspect", this::redflagInspect);\n',
     ""),
    ("3. the daemon stops installing the port",
     "aethercode/aethercode-cli/src/main/java/org/aethercode/cli/DaemonRunner.java",
     "        http.setPaperCompatPort(new PaperCompatRpc());\n",
     ""),
    ("4. an unrelated HTTP arm disappears (the gate is not paper-compat-specific)",
     HTTP_REL,
     '            case "compact/probe"                      -> routeCompact(m -> m.probe(params));\n',
     ""),
    ("5. the published surface forgets a served name",
     MANIFEST_REL,
     '      "ping",\n',
     ""),
    ("6. the published surface invents a name nobody serves",
     MANIFEST_REL,
     '      "ping",\n',
     '      "ping",\n      "totally/notAMethod",\n'),
]


def run_reverse(root: Path):
    print("reverse checks: each mutation must turn the gate RED")
    print()
    missed = []
    with tempfile.TemporaryDirectory(prefix="parity-gate-rev-") as tmp:
        base = Path(tmp) / "tree"
        for rel in [r.replace("/", os.sep) for r in (HTTP_REL, PORT_REL, MANIFEST_REL)]:
            dst = base / rel
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(root / rel, dst)
        # the whole production tree, so the mutation is measured against the
        # same sources the real run measures
        src_aether = root / "aethercode"
        for dirpath, dirs, files in os.walk(src_aether):
            dirs[:] = [d for d in dirs if d not in ("target", "node_modules", ".git")]
            for f in files:
                if not f.endswith(".java"):
                    continue
                p = Path(dirpath) / f
                s = str(p).replace("\\", "/")
                if "/src/main/java/" not in s:
                    continue
                rel = str(p.relative_to(root))
                dst = base / rel
                dst.parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(p, dst)

        for label, rel, old, new in REVERSE_MUTATIONS:
            path = base / rel.replace("/", os.sep)
            text = path.read_text(encoding="utf-8")
            if old not in text:
                print("  X SETUP BROKEN: %s -- the mutation anchor is not in the file" % label)
                missed.append(label)
                continue
            path.write_text(text.replace(old, new, 1), encoding="utf-8")
            _checked, problems = run_checks(base)
            if problems:
                print("  OK %-62s -> %d problem(s): %s"
                      % (label, len(problems), problems[0][:100]))
            else:
                print("  X %-62s -> NOT CAUGHT (the mutation survived)" % label)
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
    print("OK: the daemon's two transports serve the same methods, and the "
          "paper-compat surface is installed on the HTTP one.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
