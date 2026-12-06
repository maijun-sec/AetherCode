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

★ 三条不变量 ★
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

★ 失败模式分级 ★
  0  OK           全部成立
  1  BROKEN       有名字对不上（打印名字与出处）
  2  NOT MEASURED 某一层没抽到东西 —— **不是「没问题」，是「没量到」**
     （两种绿要分开：「没发生」与「看不见」，后者更坏）

用法：
  python -B scripts/check-desktop-rpc-surface.py
退出码：0 / 1 / 2
"""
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
    if union_path.exists():
        s = union_path.read_text(encoding="utf-8", errors="replace")
        m = re.search(r"export\s+type\s+RpcMethod\s*=(.*?);", s, re.S)
        if m:
            union = set(re.findall(r"['\"]([^'\"]+)['\"]", m.group(1)))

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

    # ★ 没量到 ⇒ 不是「没问题」
    if not served:
        print()
        print("  NOT MEASURED: daemon 的服务面没抽到任何名字（抽取器坏了，不是没问题）")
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
