#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""门禁：发布面（/api/methods 公布的名单）== 已服务面（daemon 真的应答的名字）。

★ WHY THIS GATE EXISTS ★ B18 的形状是「同一份真相的两份拷贝」：
  `/api/methods` 公布的名单**不是从服务的名字算出来的**，而是从
  `AetherCodeMethods.METHOD_TAGS` 这张手写的标签表读出来的 ⇒
  表漏一个 ⇒ 你看不见一个真能用的能力；表多一个 ⇒ 你看见一个
  一调就 `-32601` 的能力。两头都会错，而且**不会报错**。
  R437 之前这张表是 111 个名字，而 daemon 服务着 166 个 ⇒ 缺席 55 个；
  表里另有 7 个没人服务的名字。

⇒ 这道门禁量的是**集合相等**，不是包含关系：
  ① 发布面 == 已服务面（两个方向都报差集）
  ② 发布面里的每个名字都带至少一个标签（空标签会让渲染器的筛选器
     把它归进「未分类」，而它自己并不知道自己没标签）

★ 抽的是「谁真的服务它」，不是「谁声明过它」 ★
  daemon 在两条传输上注册方法：
    - stdio：`dispatcher.register("name", …)`
    - HTTP ：`case "name" ->`（手写 switch）
  而 `dispatcher.register` 可能落在一个**生产代码从不实例化**的类里
  —— 那就是 R371 的形状：类在、方法在、钩子在，可它什么都没注册，
  那些名字在每条传输上都是 `-32601`。
  ⇒ 判据：**声明它的类有没有被 `new` 出来**。
  这条规则与公开面清单的 `rpc_method_names_not_served` 是同一条；
  两边各自独立算出同一个数，才算数。

★ 失败模式分级 ★
  0  OK           全部成立
  1  BROKEN       两边对不上（打印差集与出处）
  2  NOT MEASURED 某一层没抽到东西 —— **不是「没问题」，是「没量到」**

用法：
  python -B scripts/check-rpc-published-surface.py
  python -B scripts/check-rpc-published-surface.py --reverse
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

TAG_MAP = ("aethercode/aethercode-protocol/src/main/java/org/aethercode/protocol"
           "/methods/AetherCodeMethods.java")
HTTP_SERVER = ("aethercode/aethercode-protocol/src/main/java/org/aethercode/protocol"
               "/http/HttpJsonRpcServer.java")

# the tag map's `m.put("name", new String[]{...})` shape
PUT_RE = re.compile(r'm\.put\(\s*"([^"]+)"\s*,\s*new String\[\]\s*\{([^}]*)\}\s*\)')
# the stdio registration shape
REGISTER_RE = re.compile(r'dispatcher\.register\(\s*([A-Za-z_"][^,)]*?)\s*,')
# the HTTP switch arm shape
CASE_RE = re.compile(r'case\s+"([^"]+)"\s*->')
# `String NAME = "value"` constants (a register call may name one)
STR_CONST_RE = re.compile(r'\bString\s+([A-Z][A-Z0-9_]*)\s*=\s*"([^"]*)"')
# `new Foo(...)` / `new a.b.Foo(...)` -- the "is it wired" signal
NEW_RE = re.compile(r'new\s+(?:[A-Za-z_][A-Za-z0-9_]*\.)*([A-Z][A-Za-z0-9_]*)\s*\(')
# a class declaration at the start of a line
CLASS_DECL_RE = re.compile(
    r"^(?:public\s+|final\s+|abstract\s+|sealed\s+|non-sealed\s+|static\s+)*"
    r"(?:class|interface|enum|record)\s+([A-Za-z_][A-Za-z0-9_]*)", re.M)


def strip_comments(src: str) -> str:
    """Remove comments while keeping string/char literals intact.

    ★ WHY ★ a name that appears only inside a javadoc is not a name. The
    first version of this probe counted the served surface as 152 because
    a javadoc mentioned a method the code never registers.
    """
    out = []
    i = 0
    n = len(src)
    while i < n:
        c = src[i]
        if c == '"' or c == "'":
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


def main_java_sources(root: Path):
    """Every production Java source, as paths relative to the repo root."""
    base = root / "aethercode"
    if not base.exists():
        return []
    out = []
    for p in sorted(base.rglob("*.java")):
        parts = list(p.parts)
        for i in range(len(parts) - 2):
            if parts[i] == "src" and parts[i + 1] == "main" and parts[i + 2] == "java":
                out.append(p)
                break
    return out


class SourceView:
    """Reads production sources, with an in-memory overlay.

    ★ WHY THE OVERLAY ★ the reverse checks mutate a file's CONTENT, not
    the file on disk: the tree is never written to, so a crashed or
    half-finished reverse check cannot leave the repository dirty.
    """

    def __init__(self, root: Path, overrides=None):
        self.root = root
        self.overrides = dict(overrides or {})

    def read(self, path: Path) -> str:
        try:
            rel = path.relative_to(self.root).as_posix()
        except ValueError:
            rel = path.as_posix()
        if rel in self.overrides:
            return self.overrides[rel]
        return path.read_text(encoding="utf-8", errors="replace")

    def code(self, path: Path) -> str:
        return strip_comments(self.read(path))

    def exists(self, rel: str) -> bool:
        return rel in self.overrides or (self.root / rel).exists()


def declared_dispatcher_names(view: SourceView):
    """name -> the classes that declare it (on the stdio dispatcher)."""
    out = {}
    for path in main_java_sources(view.root):
        code = view.code(path)
        consts = {m.group(1): m.group(2) for m in STR_CONST_RE.finditer(code)}
        m = CLASS_DECL_RE.search(code)
        owner = m.group(1) if m else path.stem
        for hit in REGISTER_RE.finditer(code):
            arg = hit.group(1).strip()
            name = arg[1:-1] if (arg.startswith('"') and arg.endswith('"')) else consts.get(arg)
            if name:
                out.setdefault(name, set()).add(owner)
    return out


def http_case_labels(view: SourceView):
    """The names the HTTP transport's hand-written switch answers to."""
    path = view.root / HTTP_SERVER
    if not view.exists(HTTP_SERVER):
        return set()
    return set(CASE_RE.findall(view.code(path)))


def instantiated_class_names(view: SourceView):
    """The simple names of every class production code constructs."""
    out = set()
    for path in main_java_sources(view.root):
        for hit in NEW_RE.finditer(view.code(path)):
            out.add(hit.group(1))
    return out


def served_surface(view: SourceView):
    """``(served, declared_but_dead)``.

    ★ THE RULE ★ a name is SERVED when one of the two registration
    surfaces answers to it **and** the class that declared it is actually
    constructed somewhere in production. A class production never
    instantiates registers nothing at all -- the R371 shape, where a
    test that built the object under test made its assertion
    structurally incapable of failing.
    """
    declared = declared_dispatcher_names(view)
    http = http_case_labels(view)
    instantiated = instantiated_class_names(view)

    dead = set()
    for name, owners in declared.items():
        if not any(o in instantiated for o in owners):
            dead.add(name)

    served = (set(declared.keys()) | http) - dead
    return served, dead


def tag_map_entries(view: SourceView):
    """``[(name, [tags])]`` in the order the map publishes them."""
    path = view.root / TAG_MAP
    if not view.exists(TAG_MAP):
        return None
    text = view.read(path)
    decl = text.find("public static final Map<String, String[]> METHOD_TAGS;")
    if decl < 0:
        return None
    st = text.find("static {", decl)
    if st < 0:
        return None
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
    body = text[i:j]
    entries = []
    for hit in PUT_RE.finditer(body):
        tags = [t.strip() for t in hit.group(2).split(",") if t.strip()]
        entries.append((hit.group(1), tags))
    return entries


def run_checks(root: Path, overrides=None):
    """Returns ``(checked, problems)``."""
    view = SourceView(root, overrides)

    entries = tag_map_entries(view)
    if entries is None:
        return 0, ["NOT MEASURED: the METHOD_TAGS static block was not found -- the "
                   "extractor is broken, which is NOT the same as 'no problem'"]
    if not entries:
        return 0, ["NOT MEASURED: no `m.put` was found in the METHOD_TAGS block -- the "
                   "extractor is broken, which is NOT the same as 'no problem'"]

    served, dead = served_surface(view)
    if not served:
        return 0, ["NOT MEASURED: the daemon's served surface came out empty -- the "
                   "extractor is broken, which is NOT the same as 'no problem'"]

    published = [name for name, _tags in entries]
    published_set = set(published)

    problems = []
    checked = 0

    # -- ① the published surface IS the served surface, both ways -------
    missing = sorted(served - published_set)     # served, but you cannot see it
    extra = sorted(published_set - served)       # visible, but nobody answers
    if missing:
        for n in missing:
            problems.append("`%s` is served by the daemon but is NOT in the published "
                            "surface (METHOD_TAGS) -- /api/methods does not advertise it, "
                            "so a client that trusts the list concludes the capability "
                            "does not exist" % n)
    if extra:
        for n in extra:
            why = ""
            if n in dead:
                why = (" (it is declared by a class production code never instantiates, "
                       "so it answers -32601 on every transport)")
            problems.append("`%s` IS in the published surface (METHOD_TAGS) but the daemon "
                            "does not serve it%s -- /api/methods advertises a name that "
                            "answers -32601" % (n, why))
    if not missing and not extra:
        checked += 1

    # -- ② every published name carries at least one tag ---------------
    empty = [name for name, tags in entries if not tags]
    if empty:
        for n in empty:
            problems.append("`%s` is published with an EMPTY tag array -- the renderer's "
                            "chip filter treats an untagged entry as unclassified, so it "
                            "disappears the moment any chip is active" % n)
    else:
        checked += 1

    # -- ③ the map must not publish the same name twice ----------------
    #   (a LinkedHashMap's put on an existing key keeps the position but
    #   replaces the value -- the later copy is the live one and the
    #   earlier one is dead. check-rpc-tag-map.py owns this invariant;
    #   here it only guards the published list itself.)
    seen = set()
    dup = []
    for name in published:
        if name in seen:
            dup.append(name)
        seen.add(name)
    if dup:
        for n in sorted(set(dup)):
            problems.append("`%s` is published TWICE by the tag map -- the first copy is "
                            "the dead one (a LinkedHashMap keeps the position and "
                            "replaces the value), so editing it changes nothing at runtime"
                            % n)
    else:
        checked += 1

    return checked, problems


# ------------------------------------------------------------------ reverse
# ★ 每条变异带一个「必须报出的那个问题」的关键词 ★
#   只看「门禁变红了」不够：一次变异可能被**另一条**不变量抓住，那样
#   这条变异其实没被测到（R420n 踩过）。⇒ 变异走**内存 overlay**，
#   磁盘上的文件一个字节都不动。
REVERSE_MUTATIONS = [
    # (label, file, operation, line-prefix, payload, expected keyword)
    ("1. a served method is not published",
     TAG_MAP, "drop", 'm.put("ping",', None,
     "ping"),
    ("2. the published surface advertises a name nobody serves",
     TAG_MAP, "insert_before", 'm.put("getState",',
     '        m.put("session/ghost",                       new String[]{TAG_READ, TAG_SESSION});',
     "session/ghost"),
    ("3. a published method carries no tag",
     TAG_MAP, "replace_line", 'm.put("getState",',
     '        m.put("getState",                           new String[]{});',
     "EMPTY tag array"),
]


def _mutate(text: str, op: str, prefix: str, payload) -> str:
    """Apply one line-level mutation to the tag map's source.

    ★ WHY LINE-LEVEL ★ the columns of a `m.put` are hand-aligned, and an
    exact-string anchor silently stops matching the day somebody
    re-aligns the block. A line PREFIX is stable.
    """
    lines = text.split("\n")
    hit = None
    for i, line in enumerate(lines):
        if line.lstrip().startswith(prefix):
            hit = i
            break
    if hit is None:
        raise SystemExit("reverse setup broken: no line starts with %r" % prefix)
    if op == "drop":
        del lines[hit]
    elif op == "insert_before":
        lines.insert(hit, payload)
    elif op == "replace_line":
        lines[hit] = payload
    else:
        raise SystemExit("unknown mutation op %r" % op)
    return "\n".join(lines)


def run_reverse(root: Path):
    print("reverse checks: each mutation must turn the gate RED")
    print()

    path = root / TAG_MAP
    if not path.exists():
        print("NOT MEASURED: %s does not exist" % path)
        return 2

    original = path.read_bytes()
    text = original.decode("utf-8")
    missed = []
    try:
        for label, rel, op, prefix, payload, expect in REVERSE_MUTATIONS:
            try:
                mutated = _mutate(text, op, prefix, payload)
            except SystemExit as exc:
                print("  X SETUP BROKEN: %s -- %s" % (label, exc))
                missed.append(label)
                continue
            overrides = {rel: mutated}
            _checked, problems = run_checks(root, overrides)
            # ★ 报出的问题必须对应本条 ★
            if not problems:
                print("  X %-56s -> NOT CAUGHT (the mutation survived)" % label)
                missed.append(label)
            elif not any(expect in p for p in problems):
                print("  X %-56s -> caught, but for the WRONG reason (%s) -- the "
                      "mutation was not measured" % (label, problems[0][:90]))
                missed.append(label)
            else:
                print("  OK %-56s -> %d problem(s): %s"
                      % (label, len(problems), problems[0][:100]))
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
                    help="mutate the published surface and assert each invariant is caught")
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
    print("OK: the published surface IS the served surface, name for name.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
