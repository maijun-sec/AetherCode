#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""★ CHECK THE DESKTOP'S UI PROMISES — EVERY EVENT HAS A LISTENER, EVERY HOOK HAS A USER ★

Three classes of defect that look fine in a screenshot and are invisible to
every other gate in this repository:

  ① **a dispatched event with no listener** — the user clicks, the code
     runs, the promise is made ("已请求聚焦 Memory 面板") and NOTHING
     happens. The downstream's letter #25 named one of these
     (`aethercode:open-skills-panel`); measuring the whole tree found
     three more.

  ② **an exported hook with no consumer** — the RPC layer offers a
 *     reader nobody reads, so the same truth can be read two ways and
 *     the two answers drift. `useTaskList` was one: the desktop's task
 *     surfaces read the STORE, and the store is what calls `listTasks`.
 *     ★ A RE-EXPORT IS NOT A USE ★ `rpc/queries.ts` re-exported the
 *     mutation hooks, and counting that block as a consumer is how
 *     four hooks with zero production callers survived one pass.

  ③ **a vocabulary written down more than once** — the right panel's tab
     list lived in three files, and the three had already drifted (one
     of them named three tabs the panel does not have, and was dead
     state nobody read).

★ WHY THE COMMENTS ARE STRIPPED FIRST ★ ① and ② ask "does the CODE do
X"; a comment that says "the SkillsPanel listens for it" answers the
question while the code does not. The stripper removes block and line
comments while leaving string literals alone (the event NAME lives in a
string literal, so it must survive).

★ THREE STATES, NOT TWO ★
  ``0`` OK — every invariant holds.
  ``1`` BROKEN — at least one invariant does not hold.
  ``2`` NOT MEASURED — the desktop tree could not be read. **That is
  not a pass** ("没发生" and "看不见" must not be confused).

Usage:
    python scripts/check-desktop-ui-promises.py [--root <repo>]
    python scripts/check-desktop-ui-promises.py --reverse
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

try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
except Exception:
    pass

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent


# --------------------------------------------------------------- comment strip
def strip_ts_comments(src: str) -> str:
    """Remove block and line comments; string literals survive.

    ★ WHY ★ the checks ask "does the CODE dispatch / listen / call X".
    A comment that says "the SkillsPanel listens for it" would answer
    the question while the code does not.
    """
    out = []
    i, n = 0, len(src)
    state = "code"
    while i < n:
        c = src[i]
        nxt = src[i + 1] if i + 1 < n else ""
        if state == "code":
            if c == "/" and nxt == "/":
                state = "line"
                out.append("  ")
                i += 2
                continue
            if c == "/" and nxt == "*":
                state = "block"
                out.append("  ")
                i += 2
                continue
            if c == "'":
                state = "sq"
            elif c == '"':
                state = "dq"
            elif c == "`":
                state = "tpl"
            out.append(c)
            i += 1
            continue
        if state == "line":
            if c == "\n":
                state = "code"
                out.append(c)
            else:
                out.append(" ")
            i += 1
            continue
        if state == "block":
            if c == "*" and nxt == "/":
                state = "code"
                out.append("  ")
                i += 2
                continue
            out.append("\n" if c == "\n" else " ")
            i += 1
            continue
        out.append(c)
        if c == "\\" and i + 1 < n:
            out.append(src[i + 1])
            i += 2
            continue
        if (state == "sq" and c == "'") or (state == "dq" and c == '"') \
                or (state == "tpl" and c == "`"):
            state = "code"
        i += 1
    return "".join(out)


def is_test_file(rel: str) -> bool:
    return ("__tests__" in rel or rel.endswith(".test.ts") or rel.endswith(".test.tsx")
            or rel.endswith(".e2e.test.tsx"))


def source_files(desk: Path):
    out = []
    for p in sorted(desk.rglob("*.ts")) + sorted(desk.rglob("*.tsx")):
        out.append(p)
    return out


def read_stripped(p: Path) -> str:
    return strip_ts_comments(p.read_text(encoding="utf-8", errors="replace"))


DISPATCH_RE = re.compile(r"dispatchEvent\s*\(\s*new\s+CustomEvent\s*\(\s*['\"]([^'\"]+)['\"]")
LISTEN_RE = re.compile(r"addEventListener\s*\(\s*['\"]([^'\"]+)['\"]")
HOOK_DECL_RE = re.compile(r"export\s+function\s+(use[A-Za-z0-9_]+)")
TAB_TYPE_RE = re.compile(r"type\s+RightPanelTab\s*=")
IMPORT_FROM_RE = re.compile(r"from\s+['\"]([^'\"]+)['\"]")

# ★ A RE-EXPORT IS NOT A USE ★ `export { useSpawnSession } from
#   './mutations'` only passes a name along — it never calls it. The
#   desktop's `rpc/queries.ts` re-exported four mutation hooks, and
#   counting that block as a consumer is exactly how four hooks with
#   ZERO production consumers survived the first pass of this gate.
REEXPORT_RE = re.compile(
    r"export\s+(?:type\s+)?(?:\{[^}]*\}|\*)\s*(?:as\s+[A-Za-z_$][\w$]*\s*)?"
    r"from\s*['\"][^'\"]+['\"]\s*;?",
    re.S)


def usage_text(src: str) -> str:
    """The part of a file that counts as USING a name.

    ★ A re-export is not a use ★ an `export { X } from '...'` clause
    only forwards the name; the file that forwards it does not call
    it. Import clauses stay, because importing a name IS using it.
    """
    return REEXPORT_RE.sub(" ", src)


def run_checks(desk: Path):
    """Run every invariant against the desktop's ``src`` tree.

    Returns ``(checked, problems)``.
    """
    if not desk.exists():
        return 0, ["NOT MEASURED: the desktop source tree is missing: %s" % desk]

    files = source_files(desk)
    if not files:
        return 0, ["NOT MEASURED: no source files under %s" % desk]

    prod = []
    prod_text = {}
    for p in files:
        rel = p.relative_to(desk).as_posix()
        try:
            text = read_stripped(p)
        except OSError as exc:
            return 0, ["NOT MEASURED: %s is not readable: %s" % (rel, exc)]
        if is_test_file(rel):
            continue
        prod.append(p)
        prod_text[p] = text

    problems = []
    checked = 0

    # -- ① every dispatched aethercode:* event has a listener ---------
    dispatched = {}
    listened = {}
    for p, text in prod_text.items():
        rel = p.relative_to(desk).as_posix()
        for m in DISPATCH_RE.finditer(text):
            dispatched.setdefault(m.group(1), []).append(rel)
        for m in LISTEN_RE.finditer(text):
            listened.setdefault(m.group(1), []).append(rel)

    dangling = sorted(n for n in dispatched if n not in listened)
    if not dispatched:
        problems.append("1. no custom event is dispatched anywhere — the scan is "
                        "looking at the wrong tree")
    elif dangling:
        for name in dangling:
            problems.append("1. `%s` is dispatched (%s) and NOTHING listens for it — "
                            "the user's click runs, the promise is made, and nothing happens"
                            % (name, ", ".join(sorted(set(dispatched[name])))))
    else:
        checked += 1

    # -- ② every exported rpc hook has a production consumer ---------
    rpc_dir = desk / "rpc"
    dead_hooks = []
    hook_count = 0
    if not rpc_dir.exists():
        problems.append("2. the desktop's rpc/ directory is missing — the hook scan "
                        "measured nothing")
    else:
        for layer in ("queries.ts", "mutations.ts"):
            path = rpc_dir / layer
            if not path.exists():
                continue
            text = read_stripped(path)
            for m in HOOK_DECL_RE.finditer(text):
                hook = m.group(1)
                hook_count += 1
                pat = re.compile(r"\b%s\b" % re.escape(hook))
                users = [p for p in prod
                         if p != path and pat.search(usage_text(prod_text.get(p, "")))]
                if not users:
                    dead_hooks.append((hook, layer))
        if hook_count == 0:
            problems.append("2. no exported hook was found in rpc/ — the scan is "
                            "looking at the wrong tree")
        elif dead_hooks:
            for hook, layer in dead_hooks:
                problems.append("2. `%s` (rpc/%s) has NO production consumer — the RPC "
                                "layer offers a reader nobody reads, so the same truth can "
                                "be read two ways" % (hook, layer))
        else:
            checked += 1

    # -- ③ the tab vocabulary is written down ONCE -------------------
    declarers = [p for p in prod if TAB_TYPE_RE.search(prod_text[p])]
    if not declarers:
        problems.append("3. no file declares the right-panel tab vocabulary — "
                        "the scan is looking at the wrong tree")
    elif len(declarers) > 1:
        problems.append("3. the right-panel tab vocabulary is written down in %d files "
                        "(%s) — a second union is a second answer, and the two answers "
                        "disagree the first time somebody adds a tab to one of them"
                        % (len(declarers), ", ".join(
                            sorted(p.relative_to(desk).as_posix() for p in declarers))))
    else:
        owner = declarers[0]
        owner_rel = owner.relative_to(desk).as_posix()
        # the two places that USE the vocabulary must import it from there
        users = []
        for p in prod:
            rel = p.relative_to(desk).as_posix()
            if p == owner:
                continue
            text = prod_text[p]
            if "RightPanelTab" not in text:
                continue
            specs = set(IMPORT_FROM_RE.findall(text))
            # resolve the relative specifier back to the owner file
            resolved = set()
            for spec in specs:
                if not spec.startswith("."):
                    continue
                cand = (p.parent / spec)
                for ext in (".tsx", ".ts"):
                    if cand.with_name(cand.name + ext).exists():
                        resolved.add(cand.with_name(cand.name + ext).resolve())
                    if (cand / ("index" + ext)).exists():
                        resolved.add((cand / ("index" + ext)).resolve())
            if owner.resolve() not in resolved:
                users.append(rel)
        if users:
            problems.append("3. %s uses the tab vocabulary but does not import it from "
                            "%s — the one declaration is not the one in use (%s)"
                            % (", ".join(sorted(users)), owner_rel, ", ".join(users)))
        else:
            checked += 1

    return checked, problems


# ------------------------------------------------------------------ reverse
REVERSE_MUTATIONS = [
    ("1. the listener for `aethercode:show-help`",
     "components/MessageInput.tsx",
     "window.addEventListener('aethercode:show-help', onHelp);",
     "window.addEventListener('aethercode:show-help-nope', onHelp);"),
    ("2. a hook with no consumer",
     "rpc/queries.ts",
     "export function useGrantsList(",
     "export function useADeadHook("),
    ("3. a second declaration of the tab vocabulary",
     "components/RightPanel.tsx",
     "export function RightPanel(",
     "type RightPanelTab = 'telemetry' | 'plan';\n\nexport function RightPanel("),
]


def run_reverse(root: Path):
    """Mutate a COPY of the desktop tree once per invariant and assert it is caught."""
    print("reverse checks: each mutation must turn the gate RED")
    print()

    desk = root / "aethercode-desktop" / "src"
    if not desk.exists():
        print("NOT MEASURED: %s does not exist" % desk)
        return 2

    missed = []
    with tempfile.TemporaryDirectory(prefix="desktop-ui-promises-rev-") as tmp:
        base = Path(tmp) / "src"
        shutil.copytree(desk, base)

        for label, rel, old, new in REVERSE_MUTATIONS:
            path = base / rel
            text = path.read_text(encoding="utf-8")
            if old not in text:
                print("  X SETUP BROKEN: %s -- the mutation anchor is not in %s" % (label, rel))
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
                    help="mutate a copy of the desktop tree and assert each invariant is caught")
    args = ap.parse_args()
    root = Path(args.root) if args.root else _DEFAULT_ROOT

    if args.reverse:
        return run_reverse(root)

    desk = root / "aethercode-desktop" / "src"
    print("root: %s" % root)
    print("desktop: %s" % desk)
    print()
    checked, problems = run_checks(desk)
    for p in problems:
        print("  X " + p)
    print()
    print("checked %d invariant(s)" % checked)
    if problems:
        print("BROKEN: %d problem(s)" % len(problems))
        return 1
    print("OK: every dispatched event has a listener, every rpc hook has a user, "
          "and the tab vocabulary is written down once.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
