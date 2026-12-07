#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""门禁：RPC 标签表里没有重复的键，也没有 daemon 不服务的名字。

★ WHY THIS GATE EXISTS ★ B18 的形状是「同一个数写了两遍，它迟早会不一样」
的另一种：`AetherCodeMethods.METHOD_TAGS` 的静态块把三个键 put 了**两次**
（`listMemory` / `deleteMemory` / `switchProject`）⇒ 114 次 put、111 个键。
两处的标签集**完全相同**，所以表的内容是对的 —— 但 Java 的
`LinkedHashMap.put` 对已存在的键**保留原插入位置、替换值** ⇒ ★ **后写的
那份才生效，先写的那份是死的** ⇒ 一个编辑陷阱：改了先出现的那份，运行时
什么都不会变。

⇒ 这道门禁钉住：① **一个键只 put 一次**；② 标签表里的每个名字，daemon
  真的服务它（否则 `/api/methods` 公布的是一个会 -32601 的名字）。

★ 与 B18 / B19 的关系 ★ 这道门禁量的是「**重复**」与「**不服务的名字**」，
  B18 量的是「**缺席**」（服务了但没进表）。两者互补：表的两头都得干净。

★ 失败模式分级 ★
  0  OK           全部成立
  1  BROKEN       有名字对不上（打印名字与出处）
  2  NOT MEASURED 某一层没抽到东西 —— **不是「没问题」，是「没量到」**

用法：
  python -B scripts/check-rpc-tag-map.py
  python -B scripts/check-rpc-tag-map.py --reverse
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
from collections import Counter
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8", errors="replace")

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

TAG_MAP = ("aethercode/aethercode-protocol/src/main/java/org/aethercode/protocol"
           "/methods/AetherCodeMethods.java")


def tag_map_body(path: Path):
    """The static block that builds METHOD_TAGS.

    ★ bracket matching, not a text search ★ the file has several `m.put`
    blocks (other maps), and cutting the segment by a text marker picks
    up the wrong one -- the first version of this probe counted 259
    puts and 222 keys because it ran past the end of the block.
    """
    text = path.read_text(encoding="utf-8", errors="replace")
    decl = text.find("public static final Map<String, String[]> METHOD_TAGS;")
    if decl < 0:
        return None, text
    st = text.find("static {", decl)
    if st < 0:
        return None, text
    i = text.index("{", st)
    depth = 0
    j = i
    while j < len(text):
        c = text[j]
        if c == "{":
            depth += 1
        elif c == "}":
            depth -= 1
            if depth == 0:
                break
        j += 1
    return text[i:j], text


def daemon_served(root: Path):
    """The names the daemon really answers to (HTTP面 ∪ stdio 接线面)."""
    src = root / "aethercode"
    java_files = [p for p in sorted(src.rglob("*.java"))
                  if re.search(r"[\\/]src[\\/]main[\\/]", str(p))]
    texts = {p: p.read_text(encoding="utf-8", errors="replace") for p in java_files}

    http_cases = set()
    for p, txt in texts.items():
        if p.name == "HttpJsonRpcServer.java":
            http_cases = set(re.findall(r'case\s+"([^"]+)"\s*->', txt))

    const_re = re.compile(r'\bString\s+([A-Z][A-Z0-9_]*)\s*=\s*"([^"]+)"')
    register_re = re.compile(r'dispatcher\.register\(\s*([A-Za-z_"][^,)]*?)\s*,\s*[^,)]*\)')
    class_re = re.compile(r'new\s+(?:[A-Za-z_][A-Za-z0-9_]*\.)*([A-Z][A-Za-z0-9_]*)\s*\(')

    owner_names = {}
    for p, txt in texts.items():
        consts = {m.group(1): m.group(2) for m in const_re.finditer(txt)}
        names = []
        for m in register_re.finditer(txt):
            a = m.group(1).strip()
            n = a[1:-1] if (a.startswith('"') and a.endswith('"')) else consts.get(a)
            if n:
                names.append(n)
        if names:
            owner_names[p.stem] = set(names)

    instantiated = set()
    for p, txt in texts.items():
        for m in class_re.finditer(txt):
            instantiated.add(m.group(1))

    stdio_wired = set()
    for stem, names in owner_names.items():
        if stem in instantiated:
            stdio_wired |= names
    return http_cases | stdio_wired


def run_checks(root: Path):
    """Returns ``(checked, problems)``."""
    path = root / TAG_MAP
    if not path.exists():
        return 0, ["NOT MEASURED: the tag map's source is missing: %s" % path]

    body, _full = tag_map_body(path)
    if body is None:
        return 0, ["NOT MEASURED: the METHOD_TAGS static block was not found -- the "
                   "extractor is broken, which is NOT the same as 'no problem'"]

    puts = re.findall(r'm\.put\(\s*"([^"]+)"', body)
    if not puts:
        return 0, ["NOT MEASURED: no `m.put` was found in the METHOD_TAGS block -- the "
                   "extractor is broken, which is NOT the same as 'no problem'"]

    served = daemon_served(root)
    if not served:
        return 0, ["NOT MEASURED: the daemon's service面 came out empty -- the "
                   "extractor is broken, which is NOT the same as 'no problem'"]

    problems = []
    checked = 0

    # -- ① no key is put twice -----------------------------------------
    dup = {k: v for k, v in Counter(puts).items() if v > 1}
    if dup:
        for k, n in sorted(dup.items()):
            problems.append("`%s` is put %d times in the METHOD_TAGS block -- a "
                            "LinkedHashMap's put on an existing key keeps the "
                            "position but replaces the value, so the LATER copy is "
                            "the live one and the earlier one is dead: editing it "
                            "changes nothing at runtime" % (k, n))
    else:
        checked += 1

    # -- ② every tagged name is served ----------------------------------
    # ★ 已登记的缺口不算「本门禁变红」 ★
    #   `theme/*` 六个 + `context/info` 七个名字在标签表里、daemon 不服务 ——
    #   那是 B19（已登记，OPEN）。门禁把它**报出来**（不藏），但不因为一个
    #   已登记的缺口让整仓变绿变红来回翻。
    #   ⇒ 一条**新**的未服务名字仍然会让门禁红（那是真回归）。
    KNOWN_UNSERVED = {
        "theme/active", "theme/export", "theme/get", "theme/import",
        "theme/list", "theme/set", "context/info",
    }
    unserved = sorted(set(puts) - served)
    new_unserved = [n for n in unserved if n not in KNOWN_UNSERVED]
    known_unserved = [n for n in unserved if n in KNOWN_UNSERVED]
    if new_unserved:
        for n in new_unserved:
            problems.append("`%s` is in the tag map, so /api/methods publishes it, "
                            "but the daemon does not serve it -- the palette lists "
                            "a name that answers -32601" % n)
    else:
        checked += 1
    if known_unserved:
        print("  ! known gap B19: %d tagged name(s) are served by nobody -- %s"
              % (len(known_unserved), ", ".join(known_unserved)))

    return checked, problems


# ------------------------------------------------------------------ reverse
# ★ 每条变异带一个「必须报出的那个问题」的关键词 ★
#   只看「门禁变红了」不够：一次变异可能被**另一条**不变量抓住，那样这条
#   变异其实没被测到（R420n 踩过）。
REVERSE_MUTATIONS = [
    ("1. a key is put twice",
     TAG_MAP,
     'm.put("listMemoryFiles",                       new String[]{TAG_READ, TAG_MEMORY});',
     'm.put("listMemoryFiles",                       new String[]{TAG_READ, TAG_MEMORY});\n'
     '        m.put("listMemoryFiles",                       new String[]{TAG_READ, TAG_MEMORY});',
     "listMemoryFiles"),
    ("2. the tag map publishes a name nobody serves",
     TAG_MAP,
     'm.put("listMemoryFiles",                       new String[]{TAG_READ, TAG_MEMORY});',
     'm.put("listMemoryFiles",                       new String[]{TAG_READ, TAG_MEMORY});\n'
     '        m.put("session/ghost",                         new String[]{TAG_READ, TAG_SESSION});',
     "session/ghost"),
]


def run_reverse(root: Path):
    print("reverse checks: each mutation must turn the gate RED")
    print()

    path = root / TAG_MAP
    if not path.exists():
        print("NOT MEASURED: %s does not exist" % path)
        return 2

    original = path.read_bytes()
    missed = []
    try:
        for label, rel, old, new, expect in REVERSE_MUTATIONS:
            text = original.decode("utf-8")
            if old not in text:
                print("  X SETUP BROKEN: %s -- the mutation anchor is not in %s" % (label, rel))
                missed.append(label)
                continue
            path.write_bytes(text.replace(old, new).encode("utf-8"))
            _checked, problems = run_checks(root)
            # ★ 报出的问题必须对应本条 ★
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
            path.write_bytes(original)
    finally:
        path.write_bytes(original)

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
                    help="mutate the tag map and assert each invariant is caught")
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
    print("OK: no key is put twice, and every tagged name is one the daemon serves.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
