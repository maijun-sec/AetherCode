#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""门禁：桌面端的「会话生命周期面」必须真的接上，不是「层看着能改名」。

★ WHY THIS GATE EXISTS ★ B42 的形状是「机制在产品里，入口不在渲染器里」：
守护进程两条传输都服务 `session/rename`，CLI 与 TUI 都有调用方，而桌面端
一个调用点都没有 —— 于是 `rpc/mutations.ts` 里那个 `useRenameSession` hook
「看起来」是能改名的，实际零消费者；R432 把它删掉之后，这个洞才**可见**。

⇒ 这道门禁量的是**桌面端有没有真的调用那个 RPC**，不是「有没有一个叫改名
  的函数」。★ 一个方法名的存在 ≠ 一个入口的存在 ★（R433 的 B41 是同一族：
  TUI 的 `todos` 状态有消费方、有渲染器，唯独没有产生者。）

★ 三层，各自从源码抽，互不抄 ★
  SERVED   = 守护进程 HTTP 面的 case 标签 ∪ stdio 接线层的 register 名
  CALLERS  = 桌面生产代码里的 RPC 调用点（两层：`client.call('X')` 与
             `lib/methods.ts` 的 `this.call('X')`）
  CAPABLE  = 别的客户端（CLI / TUI）在用的会话生命周期方法名

★ 不变量 ★
  ① 每个 CAPABLE 名字都在桌面端的 CALLERS 里
     —— 「产品能做、CLI 能做、TUI 能做，桌面不能做」就是 B42。
  ② 每个 CALLERS 名字都在 daemon 的 SERVED 面里
     —— 桌面不许发明方法名（与 check-desktop-rpc-surface.py 互补：那边量
        的是 `client.call` 那一层，这边把 `lib/methods.ts` 那层也算上）。
  ③ 桌面端为改名准备的「入口组件」真的被生产界面渲染
     —— 入口存在 ≠ 用户点得到（R420w 的教训：按钮没被挂载）。

★ 失败模式分级 ★
  0  OK           全部成立
  1  BROKEN       有名字对不上（打印名字与出处）
  2  NOT MEASURED 某一层没抽到东西 —— **不是「没问题」，是「没量到」**

用法：
  python -B scripts/check-desktop-session-entry.py
  python -B scripts/check-desktop-session-entry.py --reverse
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
import os
import re
import shutil
import sys
import tempfile
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8", errors="replace")

_DEFAULT_ROOT = Path(__file__).resolve().parent.parent

# ★ 「别的客户端在用」的能力 ★ 这一张表是**显式**的：它记的是「产品做得到、
#   CLI / TUI 用得到、桌面端本该也做得到」的那些会话生命周期方法。
#   每一行都带一句「谁在用」——这样这张表不会变成一张没人能审的名单。
#   ⇒ 新增一个会话生命周期能力时，往这里加一行，桌面端接不上就会红。
CAPABLE = {
    "session/rename": "CLI 的 `ac session rename`；TUI 的 ThreadSelector 改名框",
    "session/softDelete": "TUI 的回收站；桌面端的 Trash 页",
    "session/restore": "桌面端的 Trash 页",
    "session/tokens": "桌面端的 token 面板",
    "listSessions": "桌面端的会话列表；TUI 的会话选择器",
}

# ★ 桌面端的「改名入口组件」 ★ ③ 要量的是「它被生产界面渲染了」。
RENAME_ENTRY = "components/session/SessionRenameButton.tsx"


def fail(msg):
    print("  ✗ " + msg)


def strip_ts_comments(src: str) -> str:
    """去掉 TS/TSX 注释（字符串内容保留）。

    ★ 为什么正向扫描也要剥 ★ 一次反向验逮到的：注释里写着
    `<SessionRenameButton />`，朴素的 JSX 扫描就把它当成了渲染点 ⇒
    「入口被摘掉了」这件事在门禁眼里根本没发生。
    """
    out = []
    i, n = 0, len(src)
    state = "code"       # code | line | block | sq | dq | tpl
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
                out.append(c)
            else:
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


def daemon_served(root: Path):
    """守护进程真正服务的方法名（HTTP 面 ∪ stdio 接线面）。"""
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


def desktop_callers(desk: Path):
    """桌面生产代码里的 RPC 调用点（两层）。

    第一层：`src/rpc/client.ts` 的 `client.call('X')`
    第二层：`src/lib/methods.ts` 的 `this.call('X')`（store 用的那一层）
    """
    calls = {}
    for p in sorted(desk.rglob("*.ts")) + sorted(desk.rglob("*.tsx")):
        rel = p.relative_to(desk).as_posix()
        if is_test_file(rel):
            continue
        text = strip_ts_comments(p.read_text(encoding="utf-8", errors="replace"))
        for pat in (r"""client\.call(?:<[^>]*>)?\(\s*['"]([^'"]+)['"]""",
                    r"""this\.call(?:<[^>]*>)?\(\s*['"]([^'"]+)['"]"""):
            for m in re.finditer(pat, text):
                calls.setdefault(m.group(1), set()).add(rel)
    return calls


def rendered_components(desk: Path):
    """从入口出发的「渲染链」闭包：哪些组件真的被生产界面渲染出来。

    ★ import ≠ 渲染 ★ import 只说明代码被打包进来；渲染才是「用户点得到」
    （R381 的教训：`Welcome.tsx` 渲染了一个 `<Pill>`，可那个 `<Pill>` 是它
    自己定义的 ⇒ 看着像渲染了别人）。
    ★ 沿渲染链传递 ★ main.tsx ─renders→ App.tsx ─renders→ … ─renders→ X
    把中间那一环摘掉 ⇒ 链就断了 ⇒ X 不再是活的。
    """
    import_re = re.compile(r"""(?:^|\n)\s*import\s+(?!type\s)([^;]*?)\s*from\s+['"]([^'"]+)['"]""")
    jsx_tag_re = re.compile(r"<([A-Z][A-Za-z0-9_]*)")

    def resolve_spec(base: Path, spec: str):
        if not spec.startswith("."):
            return None
        cand = base / spec
        for ext in (".tsx", ".ts", ".jsx", ".js"):
            p = cand.with_name(cand.name + ext)
            if p.exists():
                return p.resolve()
        for ext in (".tsx", ".ts"):
            p = cand / ("index" + ext)
            if p.exists():
                return p.resolve()
        return None

    prod = []
    for p in sorted(desk.rglob("*.ts")) + sorted(desk.rglob("*.tsx")):
        rel = p.relative_to(desk).as_posix()
        if not is_test_file(rel):
            prod.append(p.resolve())
    prod_set = set(prod)

    graph, local_components = {}, {}
    for p in prod:
        s = strip_ts_comments(p.read_text(encoding="utf-8", errors="replace"))
        deps, local = [], {}
        for m in import_re.finditer(s):
            clause, spec = m.group(1), m.group(2)
            target = resolve_spec(p.parent, spec)
            if target is None or target not in prod_set:
                continue
            deps.append(target)
            names = []
            braces = re.search(r"\{(.*?)\}", clause, re.S)
            if braces:
                for part in braces.group(1).split(","):
                    part = part.strip()
                    if not part or part.startswith("type "):
                        continue
                    alias = part.split(" as ")[-1].strip()
                    names.append(alias)
                    if target.suffix in (".tsx", ".jsx"):
                        local[alias] = target
            dm = re.match(r"([A-Za-z_$][\w$]*)\s*(?:,|$)", clause.strip())
            if dm:
                names.append(dm.group(1))
                if target.suffix in (".tsx", ".jsx"):
                    local[dm.group(1)] = target
        graph[p] = deps
        local_components[p] = local

    entry = (desk / "main.tsx").resolve()
    live = set()
    stack = [entry] if entry.exists() else []
    while stack:
        cur = stack.pop()
        if cur in live:
            continue
        live.add(cur)
        for d in graph.get(cur, []):
            if d not in live:
                stack.append(d)

    rendered_by = {}
    stack = list(live)
    while stack:
        cur = stack.pop()
        s = strip_ts_comments(cur.read_text(encoding="utf-8", errors="replace"))
        for m in jsx_tag_re.finditer(s):
            tgt = local_components.get(cur, {}).get(m.group(1))
            if tgt is not None:
                rendered_by.setdefault(tgt, []).append(cur)
                if tgt not in live:
                    live.add(tgt)
                    stack.append(tgt)
    return rendered_by


def run_checks(root: Path, desk: Path = None):
    """Returns ``(checked, problems)``.

    ★ `desk` 可覆盖 ★ the reverse check copies the desktop tree into a
    temp dir and mutates THAT copy -- so the check must read the copy,
    not the original. (Reading the original is why the first version of
    this gate's reverse pass reported "NOT CAUGHT" for every mutation:
    it measured the untouched tree.)
    """
    if desk is None:
        desk = root / "aethercode-desktop" / "src"
    if not desk.exists():
        return 0, ["NOT MEASURED: the desktop source tree is missing: %s" % desk]

    served = daemon_served(root)
    if not served:
        return 0, ["NOT MEASURED: the daemon's service面 came out empty -- the "
                   "extractor is broken, which is NOT the same as 'no problem'"]

    calls = desktop_callers(desk)
    if not calls:
        return 0, ["NOT MEASURED: the desktop has no RPC call site at all -- the "
                   "extractor is broken, which is NOT the same as 'no problem'"]

    problems = []
    checked = 0

    # -- ① every CAPABLE name has a desktop call site ------------------
    missing = sorted(n for n in CAPABLE if n not in calls)
    if missing:
        for n in missing:
            problems.append("`%s` is in the session-lifecycle surface (%s) and the "
                            "daemon serves it, but the desktop has NO production call "
                            "site -- the product can do it, the CLI can do it, the TUI "
                            "can do it, and the desktop cannot"
                            % (n, CAPABLE[n]))
    else:
        checked += 1

    # -- ② every desktop call site is served ----------------------------
    unserved = sorted(n for n in calls if n not in served)
    if unserved:
        for n in unserved:
            problems.append("`%s` is called by the desktop (%s) but the daemon does "
                            "not serve it -- the desktop invented a method name"
                            % (n, ", ".join(sorted(calls[n]))))
    else:
        checked += 1

    # -- ③ the rename entry is RENDERED ---------------------------------
    # ★ 判据是「同一个名字既被 import 又被渲染」 ★
    #   只查「文件被 import 过」不够：把 import 留着、把 JSX 标签摘掉，
    #   那个组件在树上却不在屏幕上（R420w 的教训：按钮没被挂载）。
    #   ⇒ 两处都要在，而且它们得是**同一个名字** —— 把标签改名而留着
    #     import（或者反过来）都不是渲染点。
    entry_path = desk / RENAME_ENTRY
    if not entry_path.exists():
        problems.append("the rename entry component (%s) does not exist -- the "
                        "desktop has no way to rename a session" % RENAME_ENTRY)
    else:
        rendered_by = rendered_components(desk)
        reachable = set(rendered_by)
        # the component itself must be on the render chain
        target = entry_path.resolve()
        hosts = rendered_by.get(target, [])
        # AND some production file must import it under the name it renders
        stem = entry_path.stem
        importers = []
        for p in sorted(desk.rglob("*.tsx")) + sorted(desk.rglob("*.ts")):
            rel = p.relative_to(desk).as_posix()
            if is_test_file(rel) or p.resolve() == target:
                continue
            s = strip_ts_comments(p.read_text(encoding="utf-8", errors="replace"))
            if not re.search(r"import\s*\{[^}]*\b%s\b[^}]*\}\s*from" % re.escape(stem), s):
                continue
            if not re.search(r"<%s[\s/>]" % re.escape(stem), s):
                # imported but never rendered with that name
                continue
            importers.append(p.resolve())
        if not hosts:
            problems.append("%s exists but NOTHING renders it -- the button is in "
                            "the tree, not on the screen (R420w's lesson: an import "
                            "is not a render)" % RENAME_ENTRY)
        elif not importers:
            problems.append("%s is on the render chain, but no production file "
                            "imports it under the name it renders -- the entry "
                            "point is not wired to the screen" % RENAME_ENTRY)
        elif not any(i in reachable or i in set(rendered_by) for i in importers):
            problems.append("%s is imported and rendered by %s, but that file is "
                            "not itself reachable from the entry point -- the button "
                            "lives on a screen the user never opens"
                            % (RENAME_ENTRY, ", ".join(
                                sorted(p.relative_to(desk).as_posix() for p in importers))))
        else:
            checked += 1

    return checked, problems


# ------------------------------------------------------------------ reverse
# ★ 每条变异带一个「必须报出的那个问题」的关键词 ★
#   只看「门禁变红了」是不够的：一次变异可能被**另一条**不变量抓住，
#   那样这条变异其实没被测到（R420n 踩过：删的是同一个文件里另一个
#   union 的成员，门禁当然会红 —— 而「没红」会被误判成「门禁坏了」）。
REVERSE_MUTATIONS = [
    ("1. the desktop's rename call site",
     "lib/methods.ts",
     "return this.call('session/rename', { id, title });",
     "return this.call('session/rename-not-a-method', { id, title });",
     "session/rename"),
    ("2. a desktop call site the daemon does not serve",
     "lib/methods.ts",
     "return this.call('session/rename', { id, title });",
     "return this.call('session/rename', { id, title });\n  }\n\n  gone(): void {\n    return this.call('session/ghost', {});",
     "session/ghost"),
    ("3. the rename entry component is not rendered",
     "components/SessionList.tsx",
     "<SessionRenameButton",
     "<SessionRenameButtonX",
     "NOTHING renders it"),
]


def run_reverse(root: Path):
    print("reverse checks: each mutation must turn the gate RED")
    print()
    desk = root / "aethercode-desktop" / "src"
    if not desk.exists():
        print("NOT MEASURED: %s does not exist" % desk)
        return 2

    missed = []
    with tempfile.TemporaryDirectory(prefix="desktop-session-entry-rev-") as tmp:
        base = Path(tmp) / "src"
        shutil.copytree(desk, base)

        for label, rel, old, new, expect in REVERSE_MUTATIONS:
            path = base / rel
            text = path.read_text(encoding="utf-8")
            if old not in text:
                print("  X SETUP BROKEN: %s -- the mutation anchor is not in %s" % (label, rel))
                missed.append(label)
                continue
            # ★ 替换**全部**出现处 ★ 只改第一处的话，同一个文件里的第二处
            #   仍然渲染着那个组件 ⇒ 变异没被真正摘掉 ⇒ 门禁当然抓不住。
            path.write_text(text.replace(old, new), encoding="utf-8")
            _checked, problems = run_checks(root, desk=base)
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
    print("OK: the desktop really calls every session-lifecycle capability the "
          "product serves, and its rename entry is rendered.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
