#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""门禁：桌面端的 RPC 调用面必须落在 daemon 真正服务的面上。

★ WHY THIS GATE EXISTS ★ B20 的形状是「客户端里的一个方法名，不是产品里的一个
方法」。桌面端当时有 17 个名字 daemon 从不应答，而 mock 恰好把它们都实现了 ⇒
桌面自己的 e2e 全绿，生产里全是错的。
⇒ 门禁把这条不变量钉住：**桌发出去的每个方法名，daemon 都得会**；
**mock 实现的每个方法名，产品也得有**。

★ 三层，各自从源码抽，互不抄 ★
  SERVED = HTTP 面的 case 标签 ∪ stdio 接线层的 register 名
           （stdio 只算「生产代码真的实例化了这个声明类」的）
  CALLS  = 桌面 `client.call('X')` 的字面方法名（生产代码；测试里的单列）
  MOCK   = MockRpcServer `this.handle('X')` 的方法名
  UNION  = src/rpc/types.ts 的 `RpcMethod` union 成员（桌面的方法清单）

★ 九个小节：八条自动判定 + 一条人工判 ★
  ① CALLS ⊆ SERVED      桌面不许发明方法名
  ② MOCK  ⊆ SERVED      mock 不许替产品补出产品没有的那一面
  ③ UNION == CALLS      清单不许漂（两个方向都核）
  ④ （R420n 追加）EVERY MODULE IN rpc/ HAS A PRODUCTION IMPORTER
     —— 这一层的每个模块都得被生产代码引用（mock 豁免：它是测试
        替身，本来就只该被测试用）⇒ 一段没人调的代码留在这里，就
        是一片「看着像在跑、其实没人要」的地面
  ⑤ （R420n 追加）UNION IS REFERENCED BY PRODUCTION CODE
     —— `RpcMethod` 这份清单必须被生产代码 **import**。一份没人
        引用的类型声明既会漂，又抓不到任何东西（R420n 实测：修完
        24 个真名字之后，它仍然全仓零 import）
  ⑥ （模板拼接的调用点）—— **人工判**：拼出来的名字要靠调用点的
     约定，门禁判不了 ⇒ 它**不算**一条会自动红的不变量
  ⑦ （R420w 追加）EVERY MUTATION HOOK HAS A RENDERED CONSUMER
     —— 「用户点得到吗」是可达性的第四层：前三层（有构造点 /
        构造点有调用方 / 从入口出发的可达闭包）都过，仍可能**按钮
        压根没被挂载**（互操作篇 §4.8 第 15 条的第三半）。
        ⇒ 对 `src/rpc/mutations.ts` 的每一个 mutation hook，至少
           要有一个**用了它的组件**被生产入口可达的界面渲染出来。
        ⇒ ★ 判据量的是「实现者有没有被渲染」，不是「这个动作有没有
           别的实现」—— 后者量的是能力，而博客抱怨的是按钮没挂载
           （★ 第一版按能力量，反向验时把按钮从界面上摘掉，门禁
           照样绿：store 的倒计时通知里本来就有一个「停止自动续跑」
           的按钮，能力一直是可达的）。
  ⑧ （R420w 追加）THE SECOND RPC LAYER IS SERVED
     —— 桌面端有**两层** RPC 调用：`src/rpc/client.ts` 的
        `client.call('X')`（门禁一直在量这一层）与 `src/lib/
        methods.ts` 的 `this.call('X')`（store 用的那一层，**95**
        个方法）⇒ 门禁此前一个字都没看到它。
  ⑨ （R439 追加）THE MEASUREMENT ITSELF IS SOUND
     —— 取 union 的那一步原来用的是**朴素的引号配对** ⇒ union 体里
        一行注释就能把解析带偏（注释里的撇号让后面的成员全被吞进
        垃圾串）⇒ 门禁报出来的方向是**任意的**（既可能是「多了」
        也可能是「少了」）⇒ 量具自己坏掉时，没有人查得出来 ⇒ 改成
        剥注释再取，并留一条**自检**：在 union 体里塞一行带撇号、
        带分号的注释，解析结果必须一模一样。
  ★ ★ ★ 这份清单是**小节号的第二份拷贝** ⇒ 改小节的时候两处都要改 ★ ★ ★

★ 失败模式分级 ★
  0  OK           全部成立
  1  BROKEN       有名字对不上（打印名字与出处）
  2  NOT MEASURED 某一层没抽到东西 —— **不是「没问题」，是「没量到」**
     （两种绿要分开：「没发生」与「看不见」，后者更坏）

用法：
  python -B scripts/check-desktop-rpc-surface.py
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

import os
import re
import sys
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8", errors="replace")

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "aethercode"
DESK = ROOT / "aethercode-desktop" / "src"

# ★ 测试里**故意**去调不存在的方法，用来证明「未知方法会被拒」。
#   这一张表是**显式**的：测试文件里出现而不在表里的名字，门禁会报
#   「未分类的测试调用点」并变红 ⇒ 新增一个负向用例必须先在这里登记理由。
DELIBERATE_UNKNOWN_PROBES = {
    "boom": "MockRpcServer.test.ts：证明 mock 对未知方法抛 -32601",
    "echo": "MockRpcServer.test.ts：同上（一个看起来像真方法的名字）",
    "not-a-method": "MockRpcServer.test.ts：同上（名字本身就自证是负向用例）",
}


def fail(msg):
    print(f"  ✗ {msg}")


def strip_ts_comments(src: str) -> str:
    """去掉 TS/TSX 的注释（保留字符串内容）。

    ★ 为什么正向扫描也要剥 ★ 一次反向验逮到的：注释里写着
    `<RunControlBar />`，朴素的 JSX 扫描就把它当成了渲染点 ⇒
    「按钮被摘掉了」这件事在门禁眼里根本没发生。
    ★ 也不能把字符串里的 `//` 当成注释 ⇒ 走状态机。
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
                out.append("  ")
                i += 2
                continue
            out.append("\n" if c == "\n" else " ")
            i += 1
            continue
        # 字符串 / 模板串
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


def union_methods(src: str) -> set:
    """从 `src/rpc/types.ts` 的原文取 `RpcMethod` union 的成员名。

    ★ 剥注释再取 ★ union 体里的一行注释能把朴素的引号配对带偏：
    注释里的撇号（`ts's`）会让后面的成员全被吞进垃圾串 ⇒ 门禁报出来
    的是「清单里没有这几个名字」而不是「清单里多了」—— 量具自己坏掉时，
    报出来的方向是任意的。剥掉注释后 union 体只剩成员行。
    """
    body = strip_ts_comments(src)
    m = re.search(r"export\s+type\s+RpcMethod\s*=(.*?);", body, re.S)
    if not m:
        return set()
    return set(re.findall(r"['\"]([^'\"]+)['\"]", m.group(1)))


def main() -> int:
    # ---------------------------------------------------------- daemon 的 SERVED
    main_java = [p for p in sorted(SRC.rglob("*.java"))
                 if re.search(r"[\\/]src[\\/]main[\\/]", str(p))]
    texts = {p: p.read_text(encoding="utf-8", errors="replace") for p in main_java}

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

    served = http_cases | stdio_wired

    # ---------------------------------------------------------- 桌面的三层
    ts_files = sorted(list(DESK.rglob("*.ts")) + list(DESK.rglob("*.tsx")))
    call_re = re.compile(r"""client\.call(?:<[^>]*>)?\(\s*['"]([^'"]+)['"]""")
    tpl_re = re.compile(r"""client\.call(?:<[^>]*>)?\(\s*`([^`]+)`""")

    prod_calls = {}       # method -> [files]
    test_calls = {}       # method -> [files]
    templates = {}        # template -> [files]
    prod_files = []       # 生产代码文件（判可达性用）
    for p in ts_files:
        s = p.read_text(encoding="utf-8", errors="replace")
        rel = str(p.relative_to(ROOT))
        is_test = ("__tests__" in rel or rel.endswith(".test.ts") or rel.endswith(".test.tsx")
                   or rel.endswith(".e2e.test.tsx"))
        if not is_test:
            prod_files.append(p)
        bucket = test_calls if is_test else prod_calls
        for m in call_re.finditer(s):
            bucket.setdefault(m.group(1), []).append(rel)
        for m in tpl_re.finditer(s):
            templates.setdefault(m.group(1), []).append(rel)

    mock_path = DESK / "rpc" / "MockRpcServer.ts"
    mock_methods = set()
    if mock_path.exists():
        mock_methods = set(re.findall(
            r"""this\.handle\(\s*['"]([^'"]+)['"]""",
            mock_path.read_text(encoding="utf-8", errors="replace")))

    union_path = DESK / "rpc" / "types.ts"
    union = set()
    union_src = ""
    if union_path.exists():
        union_src = union_path.read_text(encoding="utf-8", errors="replace")
        union = union_methods(union_src)

    # ---------------------------------------------------------- ④⑤ 可达性
    # 这一层的每个模块都得被生产代码引用；`RpcMethod` 这份清单也得
    # 被生产代码 import —— 一份没人引用的类型声明会漂，且抓不到任何东西。
    def norm_module(p: Path) -> str:
        """模块坐标：去掉扩展名、大小写归一（Windows）。"""
        return os.path.normcase(str(p.with_suffix("")))

    rpc_dir = DESK / "rpc"
    rpc_modules = sorted(
        p for p in rpc_dir.rglob("*.ts")
        if "__tests__" not in p.parts and not p.name.endswith(".test.ts")
    )
    # mock 是测试替身：它本来就只该被测试用，不算「死模块」。
    mock_exempt = {p.name for p in rpc_modules if p.name == "MockRpcServer.ts"}

    import_re = re.compile(r"""from\s+['"]([^'"]+)['"]""")
    importers = {}          # 模块坐标 -> [生产文件]
    for p in prod_files:
        s = p.read_text(encoding="utf-8", errors="replace")
        for m in import_re.finditer(s):
            spec = m.group(1)
            if not spec.startswith("."):
                continue
            try:
                target = (p.parent / spec).resolve()
            except OSError:
                continue
            importers.setdefault(norm_module(target), []).append(p)

    dead_modules = []
    for m in rpc_modules:
        if m.name in mock_exempt:
            continue
        if norm_module(m) not in importers:
            dead_modules.append(m)

    union_ref_re = re.compile(r"import[^;]*\bRpcMethod\b[^;]*from\s+['\"][^'\"]+['\"]")
    union_refs = []
    for p in prod_files:
        s = p.read_text(encoding="utf-8", errors="replace")
        if union_ref_re.search(s):
            union_refs.append(p)

    # ---------------------------------------------------------- ⑦⑧ 可达性
    # ★ 这一层量的是「用户点得到吗」 ★
    #   L1 有构造点 · L2 构造点有调用方 · L3 从入口出发的可达闭包 ——
    #   这三层都过，仍可能「用户点不到」：**组件被 import 了、被渲染了，
    #   可它挂在生产代码里没人打开的界面上**（互操作篇 §4.8 第 15 条
    #   的第三半：`SessionControl` 在生产代码里零渲染点）。
    #
    #   ⇒ 桌面端的 RPC 面有**两层**，门禁此前只量了第一层：
    #     · `src/rpc/client.ts` 的 `client.call('X')`（25 个名字）；
    #     · `src/lib/methods.ts` 的 `this.call('X')`（**94** 个名字，
    #       store 用的就是这一层）⇒ 门禁一个字都没看到它。
    import_re = re.compile(r"""(?:^|\n)\s*import\s+(?!type\s)([^;]*?)\s*from\s+['"]([^'"]+)['"]""")
    jsx_tag_re = re.compile(r"<([A-Z][A-Za-z0-9_]*)")

    def resolve_spec(base: Path, spec: str):
        """相对 import 的目标文件（补扩展名、归一化）。"""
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

    prod_resolved = [p.resolve() for p in prod_files]
    prod_set = set(prod_resolved)

    graph, local_components, file_imports = {}, {}, {}
    for p in prod_resolved:
        # ★ 剥掉注释再扫 ★ 被注释掉的 import 不是依赖。
        s = strip_ts_comments(p.read_text(encoding="utf-8", errors="replace"))
        deps, local, imported_names = [], {}, {}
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
            imported_names.setdefault(target, []).extend(names)
        graph[p] = deps
        local_components[p] = local
        file_imports[p] = imported_names

    entry = (DESK / "main.tsx").resolve()
    reachable = set()
    stack = [entry] if entry.exists() else []
    while stack:
        cur = stack.pop()
        if cur in reachable:
            continue
        reachable.add(cur)
        for d in graph.get(cur, []):
            if d not in reachable:
                stack.append(d)

    # ★ 「import 了」不等于「渲染了」 ★ import 只说明代码被打包进来；
    #   渲染才是「用户点得到」。（R381 的教训：`Welcome.tsx` 渲染了一个
    #   `<Pill>`，可那个 `<Pill>` 是它自己定义的 ⇒ 看着像渲染了别人。）
    #
    # ★ 而且「被可达文件渲染」也不等于「用户看得到」 ★ 可达只说明那个
    #   文件被打包进来了。真正要的是**沿渲染链传递**的闭包：
    #     main.tsx ─renders→ App.tsx ─renders→ RunControlBar ─renders→ SessionControl
    #   把中间那一环摘掉 ⇒ 链就断了 ⇒ SessionControl 不再是活的。
    #   （★ 这是反向验第二次逮到的：第一版按「能力」量、第二版按
    #   「被可达文件渲染」量，两次都没红。）
    def renders_of(p: Path):
        # ★ 剥掉注释 ★ 注释里的标签不是渲染点。
        s = strip_ts_comments(p.read_text(encoding="utf-8", errors="replace"))
        local = local_components.get(p, {})
        out = []
        for m in jsx_tag_re.finditer(s):
            name = m.group(1)
            tgt = local.get(name)
            if tgt is not None:
                out.append(tgt)
        return out

    live = set()
    rendered_by = {}
    stack = [entry] if entry.exists() else []
    while stack:
        cur = stack.pop()
        if cur in live:
            continue
        live.add(cur)
        for tgt in renders_of(cur):
            rendered_by.setdefault(tgt, []).append(cur)
            if tgt not in live:
                stack.append(tgt)

    # ---- 两个 RPC 层的方法名
    def layer_methods(path: Path, call_pat: str):
        """一个文件里直接调用的方法名。"""
        if not path.exists():
            return set()
        s = path.read_text(encoding="utf-8", errors="replace")
        return set(re.findall(call_pat, s))

    mutations_path = (DESK / "rpc" / "mutations.ts").resolve()
    methods_path = (DESK / "lib" / "methods.ts").resolve()
    client_call_pat = r"""client\.call(?:<[^>]*>)?\(\s*['"]([^'"]+)['"]"""
    this_call_pat = r"""this\.call(?:<[^>]*>)?\(\s*['"]([^'"]+)['"]"""

    # `src/rpc/mutations.ts`：hook → 方法
    hook_methods = {}
    if mutations_path.exists():
        ms = mutations_path.read_text(encoding="utf-8", errors="replace")
        for part in re.split(r"(?=\n?export\s+function\s+use[A-Za-z0-9_]+)", ms):
            hm = re.match(r"\s*export\s+function\s+(use[A-Za-z0-9_]+)", part)
            if not hm:
                continue
            calls = set(re.findall(client_call_pat, part))
            if calls:
                hook_methods[hm.group(1)] = calls

    # `src/lib/methods.ts`：方法名 → RPC 名（store 用的那层）
    rpc_of = {}
    if methods_path.exists():
        ls = methods_path.read_text(encoding="utf-8", errors="replace")
        for m in re.finditer(r"^\s{2}([a-zA-Z][A-Za-z0-9_]*)\s*\(", ls, re.M):
            name = m.group(1)
            tail = ls[m.end(): m.end() + 1500]
            calls = set(re.findall(this_call_pat, tail))
            if calls:
                rpc_of[name] = calls

    def methods_of(p: Path):
        """这个文件用到的所有 RPC 方法名。"""
        s = strip_ts_comments(p.read_text(encoding="utf-8", errors="replace"))
        out = set(re.findall(client_call_pat, s))
        out |= set(re.findall(this_call_pat, s))
        for target, names in file_imports.get(p, {}).items():
            if target == mutations_path:
                for n in names:
                    out |= hook_methods.get(n, set())
            if target == methods_path:
                for n in names:
                    out |= rpc_of.get(n, set())
        # store 直接写 `rpc.cancel(...)` 这种调用点
        for n in re.findall(r"\brpc\.([a-zA-Z][A-Za-z0-9_]*)\s*\(", s):
            out |= rpc_of.get(n, set())
        return out

    # ★ 「会改状态」的集合 ★ = mutation 层声明的那些方法
    #   （`src/rpc/mutations.ts` 的 13 个 hook）。它是桌面端**自己声明**
    #   的变更面，不是 daemon 的全部 API。
    mutating = set().union(*hook_methods.values()) if hook_methods else set()

    ui_roots = ((DESK / "components").resolve(), (DESK / "pages").resolve())

    def under_ui(p: Path) -> bool:
        ps = str(p)
        return any(ps.startswith(str(r) + os.sep) for r in ui_roots)

    # ★ 每个 mutation hook 的消费者组件 ★
    #   「谁用了这个 hook」⇒ 这些组件就是该动作的**实现者**。
    #   判据是「实现者有没有被渲染」，不是「动作有没有别的实现」——
    #   后者量的是能力，而博客抱怨的是**按钮没被挂载**。
    hook_consumers = {}
    for p in prod_resolved:
        if not under_ui(p):
            continue
        used = []
        for target, names in file_imports.get(p, {}).items():
            if target == mutations_path:
                for n in names:
                    if n in hook_methods:
                        used.append(n)
        for h in used:
            hook_consumers.setdefault(h, []).append(p)

    # 没有任何消费者的 hook：死代码（另一类问题，本条不变量不管它，
    # 但门禁把它列出来，让人看见）。
    dead_hooks = sorted(h for h in hook_methods if h not in hook_consumers)

    # ★ 一个 hook 的消费者**全都没有被渲染** ⇒ 这个动作的界面
    #   用户根本点不到（R420n 那一层）。
    orphaned_controls = []
    for h, consumers in sorted(hook_consumers.items()):
        if any(c in rendered_by for c in consumers):
            continue
        orphaned_controls.append((h, sorted(set(consumers))))

    # ⑧ 第二层：store 用的那 94 个方法，daemon 都得会
    layer2_methods = layer_methods(methods_path, this_call_pat)
    bad_layer2 = sorted(layer2_methods - served)

    # ---------------------------------------------------------- 测到了几条
    print("=" * 74)
    print("桌面 RPC 面 vs daemon 实服务面")
    print("=" * 74)
    print(f"  SERVED  daemon 真正服务的名      : {len(served)}"
          f"   (HTTP {len(http_cases)} + stdio 接线 {len(stdio_wired)})")
    print(f"  CALLS   桌面生产代码调用的名      : {len(prod_calls)}")
    print(f"  CALLS   桌面测试代码调用的名      : {len(test_calls)}")
    print(f"  TPL     模板拼接的调用点          : {len(templates)}")
    print(f"  MOCK    mock 实现的名             : {len(mock_methods)}")
    print(f"  UNION   RpcMethod union 的成员    : {len(union)}")
    print(f"  MODULES rpc/ 下的模块（mock 除外）: {len(rpc_modules) - len(mock_exempt)}")
    print(f"  DEAD    没人引用的模块            : {len(dead_modules)}")
    print(f"  UNIONREF 引用 union 的生产文件     : {len(union_refs)}")
    print(f"  LAYER2   store 那层的方法          : {len(layer2_methods)}")

    # ★ 没量到 ⇒ 不是「没问题」
    if not served:
        print()
        print("  NOT MEASURED: daemon 的服务面没抽到任何名字（抽取器坏了，不是没问题）")
        return 2
    if not union:
        print()
        print("  NOT MEASURED: `RpcMethod` union 一个成员都没抽到"
              "（读不到 src/rpc/types.ts，或抽取器坏了 —— 不是「桌面没调任何方法」）")
        return 2
    if not prod_calls and not test_calls:
        print()
        print("  NOT MEASURED: 桌面一个 `client.call('X')` 都没抽到")
        print("               （抽取器坏了，或桌面已经不用这一层了 —— 后者也要人说一声）")
        return 2
    if not mock_methods:
        print()
        print("  NOT MEASURED: mock 一个方法都没抽到")
        return 2
    if not rpc_modules:
        print()
        print("  NOT MEASURED: rpc/ 下的模块一个都没抽到（抽取器坏了，不是「这一层是空的」）")
        return 2
    if not prod_files:
        print()
        print("  NOT MEASURED: 桌面生产代码一个文件都没抽到")
        return 2

    broken = False

    # ---------------------------------------------------------- ① CALLS ⊆ SERVED
    print()
    print("-" * 74)
    print("① 桌面发出去的每个名字，daemon 都会答？")
    print("-" * 74)
    bad_prod = sorted(set(prod_calls) - served)
    if bad_prod:
        broken = True
        for n in bad_prod:
            fail(f"{n}  <- {', '.join(sorted(set(prod_calls[n])))}")
    else:
        print(f"  ✓ 生产调用点 {len(prod_calls)} 个，全部在 daemon 的服务面里")

    # 测试里的调用点：负向探针要显式登记，其余一律算未分类
    bad_test = sorted(set(test_calls) - served)
    unclassified = [n for n in bad_test if n not in DELIBERATE_UNKNOWN_PROBES]
    stale_probes = [n for n in DELIBERATE_UNKNOWN_PROBES
                    if n not in set(test_calls) and n in served]
    if unclassified:
        broken = True
        for n in unclassified:
            fail(f"测试里的 {n}  <- {', '.join(sorted(set(test_calls[n])))}"
                 f"  （未登记的负向探针）")
    if stale_probes:
        broken = True
        for n in stale_probes:
            fail(f"登记的负向探针 {n} 现在 daemon 居然会答了 —— 登记该撤")
    if not unclassified and not stale_probes:
        print(f"  ✓ 测试调用点 {len(test_calls)} 个：负向探针 {len(DELIBERATE_UNKNOWN_PROBES)} 个已登记，"
              f"其余全部可服务")

    # ---------------------------------------------------------- ② MOCK ⊆ SERVED
    print()
    print("-" * 74)
    print("② mock 实现的每个名字，产品真的有？")
    print("-" * 74)
    bad_mock = sorted(mock_methods - served)
    if bad_mock:
        broken = True
        for n in bad_mock:
            fail(f"{n}")
    else:
        print(f"  ✓ mock 的 {len(mock_methods)} 个方法全部是产品真有的")

    # ---------------------------------------------------------- ③ UNION == CALLS
    print()
    print("-" * 74)
    print("③ 桌面的方法清单（RpcMethod union）与真实调用点一致？")
    print("-" * 74)
    prod_set = set(prod_calls)
    only_union = sorted(union - prod_set)
    only_calls = sorted(prod_set - union)
    if only_union:
        broken = True
        for n in only_union:
            fail(f"清单里有、桌面没调：{n}")
    if only_calls:
        broken = True
        for n in only_calls:
            fail(f"桌面调了、清单里没有：{n}")
    if not only_union and not only_calls:
        print(f"  ✓ 清单 {len(union)} 个 == 生产调用点 {len(prod_set)} 个")

    # ---------------------------------------------------------- ④⑤ 可达性
    print()
    print("-" * 74)
    print("④ rpc/ 下的每个模块都被生产代码引用了？")
    print("-" * 74)
    if dead_modules:
        broken = True
        for m in dead_modules:
            fail(f"{m.relative_to(ROOT)}  <- 没有任何生产文件 import 它")
    else:
        print(f"  ✓ {len(rpc_modules) - len(mock_exempt)} 个模块全部有生产 import 方"
              f"（mock {len(mock_exempt)} 个按测试替身豁免）")

    print()
    print("-" * 74)
    print("⑤ RpcMethod 清单被生产代码引用了？（没人用的清单会漂）")
    print("-" * 74)
    if not union_refs:
        broken = True
        fail("`RpcMethod` 没有被任何生产文件 import —— 这是一份没人用的类型声明")
    else:
        print(f"  ✓ 被 {len(union_refs)} 个生产文件引用："
              f"{', '.join(sorted(str(p.relative_to(ROOT)) for p in union_refs))}")

    # ---------------------------------------------------------- 模板拼接
    print()
    print("-" * 74)
    print("⑥ 模板拼接的调用点（字面抽不到，必须人工判）")
    print("-" * 74)
    if templates:
        for t, files in sorted(templates.items()):
            print(f"  ? `{t}`  <- {', '.join(sorted(set(files)))}")
            print("    ★ 这一条门禁判不了：拼出来的名字要靠调用点的约定")
    else:
        print("  ✓ 没有模板拼接的调用点")

    # ---------------------------------------------------------- ⑦⑧
    print()
    print("-" * 74)
    print("⑦ 会改状态的动作，用户点得到吗？（L4 界面可达）")
    print("-" * 74)
    if not hook_methods:
        print("  NOT MEASURED: src/rpc/mutations.ts 一个 hook 都没抽到")
        return 2
    if not hook_consumers:
        print("  NOT MEASURED: 没有任何界面组件用过 mutation hook")
        return 2
    if not entry.exists():
        print("  NOT MEASURED: 找不到生产入口 src/main.tsx")
        return 2
    print(f"  入口可达 {len(reachable)} 个文件；被渲染的组件 {len(rendered_by)} 个")
    print(f"  mutation hook {len(hook_methods)} 个；被界面用到的 {len(hook_consumers)} 个")
    if orphaned_controls:
        broken = True
        for h, consumers in orphaned_controls:
            fail(f"{h}  <- 用它的组件没在渲染链上："
                 + ", ".join(str(c.relative_to(ROOT)) for c in consumers)
                 + " ⇒ 用户在界面上找不到这个动作")
    else:
        print(f"  ✓ 每个 mutation hook 都有一个被渲染的消费者")
    if dead_hooks:
        print(f"  · 没有任何消费者的 hook（死代码，不是「按钮没挂载」）："
              f"{', '.join(dead_hooks)}")

    print()
    print("-" * 74)
    print("⑧ store 用的那一层 RPC 面，daemon 都得会？")
    print("-" * 74)
    if not layer2_methods:
        print("  NOT MEASURED: src/lib/methods.ts 一个方法都没抽到")
        return 2
    if bad_layer2:
        broken = True
        for n in bad_layer2:
            fail(f"{n}  <- src/lib/methods.ts 声明了，daemon 不会答")
    else:
        print(f"  ✓ src/lib/methods.ts 的 {len(layer2_methods)} 个方法全部在 daemon 的服务面里")

    # ---------------------------------------------------------- ⑨ 量具自检
    print()
    print("-" * 74)
    print("⑨ 量具自检：union 里塞一行注释，解析结果会变吗？")
    print("-" * 74)
    # ★ 反向验 ★ 在 union 体里塞一行带撇号、带分号的注释（内存副本，
    #   磁盘一个字节不落笔）⇒ 解析结果必须一模一样。
    #   ⇒ 这条问的是「量具自己坏没坏」：union 体里本来是可以写注释的，
    #   而朴素的引号配对会被注释里的撇号带偏 ⇒ 门禁报出来的方向是
    #   任意的（既可能是「多了」也可能是「少了」）—— 那种坏法没人查得出来。
    probe = union_src.replace(
        "export type RpcMethod =",
        "export type RpcMethod =\n"
        "  // probe's comment; with an apostrophe (layer's) and a semicolon;",
        1)
    if probe == union_src:
        broken = True
        fail("没找到 `export type RpcMethod =` ⇒ 探针没插进去，这条自检等于没做")
    elif union_methods(probe) != union:
        broken = True
        fail("union 里加一行注释就改变了解析结果 ⇒ 量具自己坏着")
    else:
        print(f"  ✓ union 体里塞注释后仍解析出 {len(union)} 个成员")

    # ---------------------------------------------------------- 结论
    print()
    print("=" * 74)
    if broken:
        print("BROKEN —— 桌面的 RPC 面与产品对不上")
        print("=" * 74)
        return 1
    print("OK —— 桌面的 RPC 面全部落在产品真正服务的方法上")
    print("=" * 74)
    return 0


if __name__ == "__main__":
    sys.exit(main())
