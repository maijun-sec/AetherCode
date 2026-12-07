#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""门禁：桌面端不得再指向那个已经退休的数据目录。

★ WHY THIS GATE EXISTS ★ 这份脚本原来不是门禁，是一次改名时的**一次性
诊断**：它硬编码了一个**构建产物的哈希**（`index-By-FySOd.js`）和一条**绝
对路径**，只打印几个计数，从不返回非零退出码 ⇒ ★ **它永远红**：构建产物的
哈希每次构建都变 ⇒ 谁跑它谁看到一条 `FileNotFoundError` ⇒ 于是「18 道门禁
里 1 道红」成了一个**常驻假警报**，而真正的缺陷反倒被淹没。

★ AND IT WAS CHECKING THE WRONG WORD ★ 它找的是 `minimax` 这个**词** ——
可 MiniMax 是本产品**支持的模型厂商**（`minmax/MiniMax-M3`、
`api.minimaxi.com`），那个词出现在桌面端源码里是**正常的**。真正会伤人的是
**退休的数据目录** `~/.minimax/`：产品把自己的家目录改名成了
`~/.aethercode/`，而一个仍然写着 `~/.minimax/` 的发布产物会把用户的设置
指向错误的地方。

⇒ 于是这道门禁量的是**退休路径**，不是厂商名：
  ① **源码**（剥掉注释、保留字符串字面量）：不许出现退休的数据目录路径
     —— 注释里提一句历史是可以的，**代码里用它**才是缺陷；
  ② **构建产物**（若已构建）：同一判据，因为依赖也可能把路径带进来。

★ 失败模式分级 ★
  0  OK           全部成立
  1  BROKEN       退休路径出现在源码或产物里（打印出处）
  2  NOT MEASURED 桌面端源码树读不到 —— **不是「没问题」，是「没量到」**

用法：
  python -B scripts/check-bundle.py
  python -B scripts/check-bundle.py --reverse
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
import glob
import os
import re
import sys
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8", errors="replace")

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

DESKTOP = "aethercode-desktop"
BUNDLE_DIR = os.path.join(DESKTOP, "dist", "assets")

# ★ THE DEFECT ★ the retired home directory. The bare word `minimax` is NOT
# on this list: MiniMax is a model provider the product supports.
RETIRED = (
    "~/.minimax",
    ".minimax/skills",
    ".minimax/agents",
    ".minimax/sessions",
    "/.minimax/",
)

# the files that ship into the bundle
SOURCE_GLOBS = ("src/**/*.ts", "src/**/*.tsx", "src/**/*.js", "src/**/*.mjs",
                "src/**/*.json", "src/**/*.cjs", "index.html", "vite.config.ts")

def strip_ts_comments(src: str) -> str:
    """Remove comments; KEEP string literals (a path in a literal is the defect).

    ★ WHY ★ the desktop's own comments mention the retired directory when
    they explain the rename -- that is documentation, not a defect. A path
    inside a string literal is what the code would actually use.
    """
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


def desktop_sources(root: Path):
    base = root / DESKTOP
    if not base.exists():
        return None
    out = []
    for pattern in SOURCE_GLOBS:
        out.extend(sorted(base.glob(pattern)))
    return [p for p in out if p.is_file()]


def newest_bundle(root: Path):
    """The most recently built bundle, or None."""
    pattern = os.path.join(str(root), BUNDLE_DIR, "index-*.js")
    hits = sorted(glob.glob(pattern), key=os.path.getmtime)
    return Path(hits[-1]) if hits else None


def scan_text(text: str, where: str, problems: list):
    for needle in RETIRED:
        n = text.count(needle)
        if n:
            problems.append("%s: the retired home directory path %r appears %d time(s) "
                            "-- the product's home dir is ~/.aethercode, so this "
                            "points a user's settings at the wrong place"
                            % (where, needle, n))


def run_checks(root: Path, overrides=None):
    """Returns ``(checked, problems, notes)``."""
    overrides = dict(overrides or {})
    problems = []
    notes = []
    checked = 0

    sources = desktop_sources(root)
    if sources is None:
        return 0, ["NOT MEASURED: the desktop source tree is missing: %s"
                   % (root / DESKTOP)], notes

    # -- ① the source (comments stripped) ------------------------------
    for path in sources:
        rel = path.relative_to(root).as_posix()
        if rel in overrides:
            text = overrides[rel]
        else:
            try:
                text = path.read_text(encoding="utf-8", errors="replace")
            except OSError as exc:
                return 0, ["NOT MEASURED: cannot read %s: %s" % (rel, exc)], notes
        scan_text(strip_ts_comments(text), rel, problems)
    checked += 1

    # -- ② the bundle, when one has been built -------------------------
    bundle = newest_bundle(root)
    if bundle is None:
        notes.append("the bundle half was NOT MEASURED (no %s/index-*.js -- dist/ is "
                     "gitignored; run `npm --prefix %s run build`)" % (BUNDLE_DIR, DESKTOP))
    else:
        rel = bundle.relative_to(root).as_posix()
        try:
            raw = bundle.read_bytes().decode("utf-8", errors="replace")
        except OSError as exc:
            return 0, ["NOT MEASURED: cannot read %s: %s" % (rel, exc)], notes
        scan_text(raw, rel, problems)
        checked += 1
        notes.append("bundle checked: %s" % rel)

    return checked, problems, notes


# ------------------------------------------------------------------ reverse
# ★ 每条变异带一个「必须报出的那个问题」的关键词 ★
#   只看「门禁变红了」不够：一次变异可能被另一条不变量抓住。
#   变异走**内存 overlay**，磁盘上的文件一个字节都不动。
REVERSE_COUNT = 2


def run_reverse(root: Path):
    print("reverse checks: each mutation must turn the gate RED")
    print()

    sources = desktop_sources(root)
    if not sources:
        print("NOT MEASURED: the desktop source tree is missing")
        return 2

    # a file that exists in every build and is small
    anchor_rel = None
    for rel in ("aethercode-desktop/src/lib/skillInstall.ts",
                "aethercode-desktop/src/store/index.ts"):
        p = root / rel
        if p.exists():
            anchor_rel = rel
            break
    if anchor_rel is None:
        anchor_rel = sources[0].relative_to(root).as_posix()

    original = (root / anchor_rel).read_bytes()
    text = original.decode("utf-8", errors="replace")
    missed = []
    try:
        # ① a retired path in the source
        mutated = text + '\nexport const LEGACY_HOME = "~/.minimax/skills";\n'
        _c, problems, _n = run_checks(root, {anchor_rel: mutated})
        if problems and any(".minimax/skills" in p for p in problems):
            print("  OK %-56s -> %d problem(s): %s"
                  % ("1. the retired path reaches the source", len(problems), problems[0][:100]))
        else:
            print("  X %-56s -> NOT CAUGHT (the mutation survived)"
                  % "1. the retired path reaches the source")
            missed.append("1")

        # ② a retired path in a COMMENT -- that is documentation, not a defect
        mutated = text + '\n// the old build looked in ~/.minimax/skills\n'
        _c, problems, _n = run_checks(root, {anchor_rel: mutated})
        if problems:
            print("  X %-56s -> caught, but a COMMENT is documentation, not a defect"
                  % "2. the retired path in a comment")
            missed.append("2")
        else:
            print("  OK %-56s -> not flagged (a comment is documentation)"
                  % "2. the retired path in a comment")
    finally:
        # ★ byte-level restore ★ a text-mode write would translate a CRLF file
        # into LF and leave a change the author never made.
        (root / anchor_rel).write_bytes(original)

    print()
    if missed:
        print("REVERSE BROKEN: %d mutation(s) survived" % len(missed))
        return 1
    print("OK: every mutation was caught (%d reverse check(s))" % REVERSE_COUNT)
    return 0


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=None, help="path to the repository root")
    ap.add_argument("--reverse", action="store_true",
                    help="inject the retired path and assert the gate catches it")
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
    print("OK: nothing points at the retired home directory.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
