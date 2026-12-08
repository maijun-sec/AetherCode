#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""门禁：桌面端 `src/components/**` 里的每个文件都必须从入口**可达**。

★ WHY THIS GATE EXISTS ★ B31 的形状是「一个写完的组件，零生产导入方」——
三个控制面板（`PresetSelector` / `TrashList` / `WorkflowPicker`）都是**已经
发布的能力的重复品**：`pages/SettingsPage.tsx` 有自己的预设 UI、
`pages/TrashPage.tsx` 有自己的回收站列表、设置页自己读 `useWorkflowList` ⇒
**用户从来没看见过那三个组件**，而它们的文件、样式、测试全都在仓里。

★ 判据是「可达」，不是「被导入」 ★ 两条不同的理由：

1. **要传递**：一个只被**另一个死文件**导入的文件，同样是死的。
   ⇒ 所以判据是**从入口出发的可达性**，不是「有没有人 import 它」。
2. **import ≠ 使用**：桌面端**曾经**在 `LeftPanel.tsx` 里有两行
   `import { ProjectList as _ProjectListUnused } from './ProjectList';` ——
   ★ **那是一个「假装被用」的导入**：名字带下划线前缀、正文里一次也没出现。
   按「被导入」判，它是活的；按「可达」判，它是死的。⇒ 一条边只有在**被
   导入的名字真的在代码里出现**时才算数（注释先剥掉 —— 注释里提到一个名字
   不构成使用）。
   ★ **R440：这两行已经删掉了** —— 它们存在的理由是「让一条源码 pin 测试
   继续匹配到名字」，而**一个为了留住测试而存在的导入不是接线** ⇒ 那一类
   形状现在由本门禁本身兜住（新的假导入 ⇒ 门禁红）。

★ 已登记的缺口照实报出但不让门禁翻红 ★ `KNOWN_UNREACHABLE` 是**还开着
的那一批**（B43）：它们被逐条量过、被登记在册。⇒ 一条**新的**不可达文件
仍然会让门禁红（那是真回归），而那一批会在每次运行时被点名。

★ 失败模式分级 ★
  0  OK           全部成立
  1  BROKEN       有一个不在名单里的文件不可达（打印它与它的可达性缺口）
  2  NOT MEASURED 桌面端源码树读不到 —— **不是「没问题」，是「没量到」**

用法：
  python -B scripts/check-desktop-reachability.py
  python -B scripts/check-desktop-reachability.py --reverse
退出码：0 / 1 / 2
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

sys.stdout.reconfigure(encoding="utf-8", errors="replace")

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

DESKTOP = "aethercode-desktop"
SRC = "src"
ENTRY = "main.tsx"

# ★ THE STILL-OPEN SET (B43) ★ each one was measured, not guessed: no
# production file imports it, and nothing reachable reaches it either.
# The register names the gap; this list is the ONE copy of the names.
#
# ★ R443: THE LIST IS EMPTY ★ the last three entries were not deleted
#   -- they were WIRED. The grants filter is rendered by the live settings
#   page (it used to be mounted only by a component that was never mounted,
#   so the live page listed every grant with no way to narrow them down).
#   The grants list was a duplicate of that page's own list, so it went. The
#   session row's agent-activity summary moved onto the live row (the daemon
#   has filled `lastAgentEvent` since R270; the live list never drew it), so
#   that row went too.
#
#   ⇒ THE RULE IS NOW UNCONDITIONAL: every file under `src/components/**`
#   must be reachable from the entry point. A new dead component turns this
#   gate red with no list to consult -- which is the point: the list was
#   where dead code went to hide, and every entry in it was a promise nobody
#   had to keep.
KNOWN_UNREACHABLE = set()

IMPORT_RE = re.compile(r"import\s+([^;]*?)\s+from\s*['\"]([^'\"]+)['\"]", re.S)
SIDE_EFFECT_RE = re.compile(r"import\s*['\"]([^'\"]+)['\"]")
DYNAMIC_RE = re.compile(r"import\(\s*['\"]([^'\"]+)['\"]\s*\)")
WORD_RE = re.compile(r"[A-Za-z_$][\w$]*")


def strip_ts_comments(src: str) -> str:
    """Remove block and line comments; string literals survive."""
    out = []
    i = 0
    n = len(src)
    while i < n:
        c = src[i]
        if c in ('"', "'", "`"):
            quote = c
            j = i + 1
            while j < n:
                if src[j] == "\\":
                    j += 2
                    continue
                if src[j] == quote:
                    j += 1
                    break
                j += 1
            out.append(src[i:j])
            i = j
            continue
        if src.startswith("//", i):
            j = src.find("\n", i)
            i = n if j == -1 else j
            continue
        if src.startswith("/*", i):
            j = src.find("*/", i + 2)
            i = n if j == -1 else j + 2
            out.append(" ")
            continue
        out.append(c)
        i += 1
    return "".join(out)


def is_test(rel: str) -> bool:
    return "__tests__" in rel or ".test." in rel or ".e2e." in rel


class Tree:
    """The desktop's ``src`` tree, with an in-memory overlay for the reverse checks."""

    def __init__(self, root: Path, overrides=None):
        self.root = root
        self.overrides = dict(overrides or {})

    def rel(self, p: Path) -> str:
        return p.relative_to(self.root).as_posix()

    def read(self, p: Path) -> str:
        r = self.rel(p)
        if r in self.overrides:
            return self.overrides[r]
        return p.read_text(encoding="utf-8", errors="replace")

    def code(self, p: Path) -> str:
        return strip_ts_comments(self.read(p))

    def files(self):
        base = self.root
        out = list(base.rglob("*.tsx")) + list(base.rglob("*.ts"))
        return sorted(out)


def resolve(base: Path, spec: str):
    """The file an import specifier points at, or None.

    ★ R471: AN ESM SPEC MAY CARRY THE COMPILED SUFFIX ★ the TUI writes
    its imports as ``./StatusBar.js`` while the source file is
    ``StatusBar.tsx`` (ESM's "the specifier names the build output"
    convention).  ⇒ resolving ``Foo.js`` by trying ``Foo.js.tsx`` finds
    nothing ⇒ **the edge silently disappears** ⇒ a file that IS imported
    looks unreachable ⇒ the gate reports a live component as dead weight.
    ⇒ the peer hit exactly this in their own gate; ours had the same hole
    and merely did not bite, because the desktop's imports carry no suffix
    today.  ⇒ "does not bite today" is not "cannot bite".
    """
    if spec.endswith(".js"):
        spec = spec[:-3]
    cand = (base.parent / spec)
    for ext in (".tsx", ".ts"):
        if cand.with_name(cand.name + ext).exists():
            return cand.with_name(cand.name + ext)
    for ext in (".tsx", ".ts", ".css"):
        if (cand / ("index" + ext)).exists():
            return cand / ("index" + ext)
    return None


def imported_names(clause: str):
    """The LOCAL names a static import binds."""
    out = []
    clause = clause.strip()
    if clause.startswith("type "):
        clause = clause[5:].strip()
    if clause.startswith("*"):
        m = re.match(r"\*\s+as\s+([A-Za-z_$][\w$]*)", clause)
        return [m.group(1)] if m else []
    # `A, { B, C as D }, E` -- the braces are a group, the rest are defaults
    for part in re.split(r"[{},]", clause):
        part = part.strip().replace("type ", "").strip()
        if not part:
            continue
        if " as " in part:
            part = part.split(" as ")[-1].strip()
        if re.fullmatch(r"[A-Za-z_$][\w$]*", part):
            out.append(part)
    return out


def edges(tree: Tree):
    """The import edges that really USE their target.

    ★ A SIDE-EFFECT IMPORT (no bound name) is always an edge. ★ A NAMED
    import is an edge only when the name occurs in the importing file's CODE
    (comments stripped) somewhere OTHER than the import clause itself -- the
    `_Unused` trick (`import { ProjectList as _ProjectListUnused }`) binds a
    name nobody mentions, and it must not keep a dead file alive.
    """
    out = {}
    for p in tree.files():
        code = tree.code(p)
        for m in IMPORT_RE.finditer(code):
            clause, spec = m.group(1), m.group(2)
            names = imported_names(clause)
            target = resolve(p, spec)
            if target is None:
                continue
            if not names:
                out.setdefault(p, set()).add(target)
                continue
            for nm in names:
                # the name must occur in the code OUTSIDE the import clause
                occurrences = len(re.findall(r"\b%s\b" % re.escape(nm), code))
                bound = len(re.findall(r"\b%s\b" % re.escape(nm), clause))
                if occurrences > bound:
                    out.setdefault(p, set()).add(target)
                    break
        for rx in (SIDE_EFFECT_RE, DYNAMIC_RE):
            for m in rx.finditer(code):
                target = resolve(p, m.group(1))
                if target is not None:
                    out.setdefault(p, set()).add(target)
    return out


def reachable(tree: Tree):
    entry = tree.root / ENTRY
    if not entry.exists():
        return None
    graph = edges(tree)
    seen = set()
    stack = [entry]
    while stack:
        p = stack.pop()
        rp = p.resolve()
        if rp in seen:
            continue
        seen.add(rp)
        for t in graph.get(p, ()):  # noqa: E501
            if t.resolve() not in seen:
                stack.append(t)
    return seen


def component_files(tree: Tree):
    out = []
    for p in tree.files():
        rel = tree.rel(p)
        if not rel.startswith("components/"):
            continue
        if is_test(rel):
            continue
        out.append(p)
    return out


def run_checks(root: Path, overrides=None):
    """Returns ``(checked, problems, notes)``."""
    src = root / DESKTOP / SRC
    if not src.exists():
        return 0, ["NOT MEASURED: the desktop source tree is missing: %s" % src], []

    tree = Tree(src, overrides)
    reach = reachable(tree)
    if reach is None:
        return 0, ["NOT MEASURED: the entry point %s is missing -- the scan is looking "
                   "at the wrong tree" % (src / ENTRY)], []

    comps = component_files(tree)
    if not comps:
        return 0, ["NOT MEASURED: no component files under %s" % src], []

    unreachable = sorted(tree.rel(p) for p in comps
                         if p.resolve() not in reach)

    problems = []
    notes = []
    checked = 0

    new_dead = [r for r in unreachable if r not in KNOWN_UNREACHABLE]
    known_dead = [r for r in unreachable if r in KNOWN_UNREACHABLE]
    stale = sorted(KNOWN_UNREACHABLE - set(unreachable))

    if new_dead:
        for r in new_dead:
            problems.append("`%s` is under src/components/ and NOTHING reachable reaches it "
                            "-- the file is dead weight in the product" % r)
    else:
        checked += 1

    if known_dead:
        notes.append("%d known-unreachable file(s) (gap B43, still open): %s"
                     % (len(known_dead), ", ".join(known_dead)))
    if stale:
        problems.append("the known-unreachable list names %d file(s) that ARE reachable now "
                        "(-- %s) -- the list is stale, so it no longer describes the gap"
                        % (len(stale), ", ".join(stale)))

    return checked, problems, notes


# ------------------------------------------------------------------ reverse
REVERSE_MUTATIONS = [
    ("1. a live component stops being reachable",
     "App.tsx",
     "import { MessageList } from './components/MessageList';",
     "",
     "MessageList"),
    ("2. a second live component stops being reachable",
     "App.tsx",
     "import { Header } from './components/Header';",
     "",
     "Header"),
]

# ★ R471: THE INVERSE SHAPE ★ a mutation that must NOT turn the gate RED.
#   Writing a REAL import in the ESM `.js` form is not a change in the
#   product -- the edge is still there, the component is still on screen --
#   ⇒ the gate must stay GREEN.  ⇒ before the `.js` fix this mutation
#   turned the gate RED ("nothing reachable reaches TokenUsage.tsx"), i.e.
#   the resolver was REPORTING A LIVE COMPONENT AS DEAD WEIGHT.
#   ⇒ "the mutation must turn the gate red" cannot express that, so this
#   second list exists: it probes for FALSE POSITIVES.
REVERSE_FALSE_POSITIVES = [
    ("a real import written in the ESM `.js` form",
     "components/RightPanel.tsx",
     "import { TokenUsage } from './TokenUsage';",
     "import { TokenUsage } from './TokenUsage.js';"),
]


def run_reverse(root: Path):
    print("reverse checks: each mutation must turn the gate RED")
    print()

    src = root / DESKTOP / SRC
    if not src.exists():
        print("NOT MEASURED: %s does not exist" % src)
        return 2

    missed = []
    for label, rel, old, new, expect in REVERSE_MUTATIONS:
        path = src / rel
        text = path.read_text(encoding="utf-8")
        if old not in text:
            print("  X SETUP BROKEN: %s -- the mutation anchor is not in %s" % (label, rel))
            missed.append(label)
            continue
        mutated = text.replace(old, new, 1)
        # ★ the override key is relative to `src` -- that is the tree's own
        #   base, so a key built from the repo root would never match and the
        #   mutation would silently not apply (the gate would then report
        #   "NOT CAUGHT" for a mutation that never happened).
        _c, problems, _n = run_checks(root, {rel: mutated})
        if not problems:
            print("  X %-52s -> NOT CAUGHT (the mutation survived)" % label)
            missed.append(label)
        elif not any(expect in p for p in problems):
            print("  X %-52s -> caught, but for the WRONG reason (%s) -- the "
                  "mutation was not measured" % (label, problems[0][:90]))
            missed.append(label)
        else:
            print("  OK %-52s -> %d problem(s): %s"
                  % (label, len(problems), problems[0][:100]))

    print()
    # ── the inverse shape: mutations that must NOT turn the gate RED ──
    print("false-positive probes: each mutation must leave the gate GREEN")
    print()
    false_positives = []
    for label, rel, old, new in REVERSE_FALSE_POSITIVES:
        path = src / rel
        if not path.exists():
            print("  X SETUP BROKEN: %s does not exist" % rel)
            false_positives.append(label)
            continue
        text = path.read_text(encoding="utf-8")
        if old not in text:
            print("  X SETUP BROKEN: %s -- the mutation anchor is not in %s" % (label, rel))
            false_positives.append(label)
            continue
        mutated = text.replace(old, new, 1)
        _c, problems, _n = run_checks(root, {rel: mutated})
        if problems:
            print("  X %-52s -> turned the gate RED (%s) -- the gate reports a "
                  "live component as dead" % (label, problems[0][:90]))
            false_positives.append(label)
        else:
            print("  OK %-52s -> the gate stayed GREEN" % label)

    print()
    if missed:
        print("REVERSE BROKEN: %d mutation(s) survived" % len(missed))
        return 1
    if false_positives:
        print("FALSE-POSITIVE PROBE BROKEN: %d mutation(s) turned the gate red"
              % len(false_positives))
        return 1
    print("OK: every mutation was caught (%d reverse check(s)) and every "
          "false-positive probe stayed green (%d probe(s))"
          % (len(REVERSE_MUTATIONS), len(REVERSE_FALSE_POSITIVES)))
    return 0


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=None, help="path to the repository root")
    ap.add_argument("--reverse", action="store_true",
                    help="cut an import edge and assert the gate catches it")
    args = ap.parse_args()
    root = Path(args.root) if args.root else _DEFAULT_ROOT

    if args.reverse:
        return run_reverse(root)

    print("root: %s" % root)
    print()
    checked, problems, notes = run_checks(root)
    for n in notes:
        print("  - %s" % n)
    for p in problems:
        print("  X " + p)
    print()
    print("checked %d invariant(s)" % checked)
    if problems:
        print("BROKEN: %d problem(s)" % len(problems))
        return 1
    print("OK: every component file is reachable from %s." % ENTRY)
    return 0


if __name__ == "__main__":
    sys.exit(main())
