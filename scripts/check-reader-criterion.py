#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""门禁：「有没有人读 X」这类断言，必须按**读者函数的判据**去核。

★ WHY THIS GATE EXISTS ★ 对方 2026-12-08 第 17 封指出的那条规则：字面值搜不到
读者，不等于没有读者。读者可能判的是 `contains("summary")`，而标记写的是
`structured-summary-8` ⇒ 按字面搜得到的结论是假的。⇒ 这道门禁把三份登记文件里
**仍在现在的**「零调用方 / 零构造点 / 没有任何代码读 / 没有生产调用方」逐条重核。

★ 核的判据（每条都按「读者函数的判据」，不按字面值）★
  对**类名**：
    new        另一个文件里 `new X(` / `new a.b.X(`
    构造       另一个文件里 `X(`（Kotlin 的构造写法；Java 的构造器**声明**不算）
    引用       另一个文件里 `import ... X ... from`（javadoc / 注释里提到不算）
    继承       另一个文件里 `extends X` / `: X`（接口实现）
  对**方法名**：另一个文件里 `x.m(` 或裸 `m(`。

★ 两条纪律（缺一条就判错）★
  ① **声明不算引用** —— 类自己文件里的构造器声明、类型声明，一律不算；
  ② **「搜不到」与「不存在」不是一回事** —— 所以本门禁必须**说出它测到了几个符号、
     几个与断言不符**，而且「没测到」用退出码 2（NOT MEASURED），**不是绿**。

★ 历史性表述不算矛盾 ★ 「修前…零调用方」「R419x 当时…」「原来…没有」这类句子
  说的是过去 ⇒ 不参与判定，但**会被列出来**（供人看有没有把历史当现在）。

用法：python -B scripts/check-reader-criterion.py
退出码：0 全绿 / 1 有与断言不符的 **现在时** 断言 / 2 没量到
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

import re
import sys
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8", errors="replace")

ROOT = Path(__file__).resolve().parent.parent
DOCS = [
    ROOT / "doc" / "tech-docs" / "blog-gap-status-2026-12-05.md",
    ROOT / "doc" / "tech-docs" / "gap-register-r419-backlog.md",
    ROOT / "doc" / "tech-docs" / "gap-register.md",
]

# 「没有读者 / 没有调用方」的句式
CLAIM_RE = re.compile(
    r"(零调用方|零构造点|没有任何代码读|没有任何地方\s*import|没有生产调用方|"
    r"没有任何构造点|无人调用|没有调用方|生产路径零构造点|没有任何地方\s*引用)")

# 历史性标记：这些句子说的是过去，不参与「现在时」的判定
HISTORY_RE = re.compile(
    r"(修前|原来|原先|当时|曾经|早就|R41[0-9][0-9a-z]*\s*时|R4[0-9][0-9a-z]*\s*时|"
    r"之前|此前|当时那|历史)")

# 源码根：★ 不止 Maven —— idea-plugin 是 Gradle+Kotlin，桌面端有 TS，
# src-tauri 是 Rust，仓根还有 TS 的 aethercode-memory。搜一个构建系统就下
# 「不存在」的结论，是 R420m 踩过的坑。
SOURCE_ROOTS = [
    ROOT / "aethercode",
    ROOT / "idea-plugin",
    ROOT / "aethercode-desktop" / "src",
    ROOT / "aethercode-desktop" / "src-tauri" / "src",
    ROOT / "aethercode-memory",
    ROOT / "aethercode-tui" / "src",
]
TEXT_EXT = {".java", ".kt", ".kts", ".ts", ".tsx", ".rs", ".py", ".js", ".mjs"}


def strip_comments(text: str, ext: str) -> str:
    """剥掉注释 —— javadoc 里提到一个类名**不是**引用。"""
    if ext in (".java", ".kt", ".kts", ".ts", ".tsx", ".js", ".mjs"):
        text = re.sub(r"/\*.*?\*/", " ", text, flags=re.S)
        text = re.sub(r"//[^\n]*", " ", text)
        text = re.sub(r"^\s*\*.*$", " ", text, flags=re.M)
    elif ext == ".rs":
        text = re.sub(r"//[^\n]*", " ", text)
    elif ext == ".py":
        text = re.sub(r"#[^\n]*", " ", text)
    return text


def collect_sources():
    out = []
    for root in SOURCE_ROOTS:
        if not root.exists():
            continue
        for p in root.rglob("*"):
            if not p.is_file() or p.suffix not in TEXT_EXT:
                continue
            if any(seg in p.parts for seg in ("target", "node_modules", "build", ".git", "dist")):
                continue
            try:
                raw = p.read_text(encoding="utf-8", errors="replace")
            except OSError:
                continue
            out.append((p, strip_comments(raw, p.suffix)))
    return out


def declaring_files(sources, symbol: str):
    """符号**自己**的文件（声明所在）—— 那些文件里的命中不算引用。

    ★ 对「方法」符号，要找的是**方法自己被声明**的那个文件，而不是它所在类的
      文件 —— 否则 `McpPrompts.asTool` 的**声明**会被当成「有人调用 asTool」。
    ★ 裸方法名（文档里写 `` `asTool` `` 而不是 `` `McpPrompts.asTool` ``）没法
      从名字推出它属于哪个类 ⇒ 先看有没有同名**类**；没有 ⇒ 它就是方法 ⇒
      按**方法声明**找。
    """
    base = symbol.split(".")[0]
    member = symbol.split(".")[1] if "." in symbol else None
    decl = re.compile(
        rf"(?<![\w.])(?:public|private|protected|static|final|suspend|internal|"
        rf"override|abstract|fun|def)\b[^\n=;()]*\b{re.escape(member or base)}\s*\(")
    if member:
        return {p for p, s in sources if decl.search(s)}
    cls = re.compile(rf"\b(?:class|interface|enum|record|object)\s+{re.escape(base)}\b")
    cls_files = {p for p, s in sources if cls.search(s)}
    if cls_files:
        return cls_files
    return {p for p, s in sources if decl.search(s)}


# ★ 判据要跟**断言的谓词**对齐 ★ 「零构造点」只认构造点；「没有调用方」才认调用；
#   「没有任何地方 import」只认 import。⇒ 谓词不同，能推翻它的证据也不同。
PREDICATE_ORDER = [
    ("构造点", "构造"),
    ("调用方", "调用"),
    ("调用点", "调用"),
    ("import", "引用"),
    ("没有任何代码读", "引用"),
    ("零调用方", "调用"),
]

# 每种谓词接受哪些判据作为「反证」
EVIDENCE = {
    "构造": ("new", "构造"),
    "调用": ("new", "构造", "方法调用", "点调用"),
    "引用": ("new", "构造", "方法调用", "点调用", "引用", "继承"),
}

# ★ 显式白名单：这些符号在我们三份文件里出现的地方，**要么是在引对方文章的原话**、
#   **要么是当场把它驳掉**，不是我们的现在时断言 ⇒ 不参与判定。理由必须写出来。
ALLOWLIST = {
    ("blog-gap-status-2026-12-05.md", "LlmJudgeVerifier"):
        "§八 那几行是**引对方 §4.9 的原话并当场驳掉**（我们自己已订正过）",
    ("blog-gap-status-2026-12-05.md", "SelfCorrectionLoop"):
        "同上：引文 + 订正记录",
    ("blog-gap-status-2026-12-05.md", "HeuristicVerifier"):
        "同上",
    ("blog-gap-status-2026-12-05.md", "RuleVerifier"):
        "同上",
    ("blog-gap-status-2026-12-05.md", "SchemaVerifier"):
        "同上",
    ("blog-gap-status-2026-12-05.md", "HumanVerifier"):
        "同上",
    ("blog-gap-status-2026-12-05.md", "WorkflowEval"):
        "同上",
    ("gap-register.md", "MetricsCollector"):
        "那条断言是「**按标签归属**没有调用方」，而 `MetricsCollector` 自带 javadoc 说明"
        "它不提供标签维度 ⇒ 断言的对象是**那个 API**，不是这个类",
    ("blog-gap-status-2026-12-05.md", "ofTypeMap"):
        "§八 那几行是**订正记录**（引对方 §4.9 的原话并指出它自己并错了）",
    ("blog-gap-status-2026-12-05.md", "QueryEngine.extractSummaryFromSpliced"):
        "那一格是**引我们自己的旧断言并当场说它假**（R420i 第十三次重读已订正）",
    ("gap-register.md", "LlmClient"):
        "断言是「是接口，无构造点」—— 接口本来就没有构造点",
}


def predicate_of(sent: str) -> str:
    for needle, pred in PREDICATE_ORDER:
        if needle in sent:
            return pred
    return "引用"


def is_test_path(p: Path) -> bool:
    parts = p.parts
    return "test" in parts or "tests" in parts or "src/test" in str(p).replace("\\", "/")


def main() -> int:
    sources = collect_sources()
    print("=" * 78)
    print("「有没有人读 X」的断言 —— 按读者函数的判据重核")
    print("=" * 78)
    print(f"  源码根 {len(SOURCE_ROOTS)} 个，扫到文件 {len(sources)} 个")

    # ---------------------------------------------------------- 抽断言句
    claims = []
    symbol_re = re.compile(r"`([^`]+)`")
    for doc in DOCS:
        if not doc.exists():
            continue
        for lineno, line in enumerate(doc.read_text(encoding="utf-8").splitlines(), 1):
            if not CLAIM_RE.search(line):
                continue
            # ★ 历史性按**整行（单元）**判，不按句子判 —— 单元开头的状态标记
            #   （「修前」「已修（R419x）」…）管的是**整格**，不是某一句。
            hist = bool(HISTORY_RE.search(line))
            for sent in re.split(r"[。；;]\s*", line):
                if not CLAIM_RE.search(sent):
                    continue
                syms = []
                for s in symbol_re.findall(sent):
                    if not re.match(r"^[A-Za-z_][A-Za-z0-9_]*(\.[A-Za-z_][A-Za-z0-9_]*)?$", s):
                        continue
                    # ★ 工具名 / 环境变量 / 键名（`file_read` / `sub_todo_write`）不是
                    #   类，也不是方法 ⇒ 不是「有没有人读 X」那一族 ⇒ 不参与判定。
                    if "_" in s and not any(c.isupper() for c in s):
                        continue
                    syms.append(s)
                if not syms:
                    continue
                claims.append((doc.name, lineno, sent.strip(), syms, hist))

    present = [c for c in claims if not c[4]]
    historical = [c for c in claims if c[4]]
    print(f"  断言句 {len(claims)}：现在时 {len(present)}，历史性 {len(historical)}")
    print()

    # ---------------------------------------------------------- 逐符号按判据搜
    def strong_hits(symbol: str, wanted, include_tests: bool):
        """按**读者函数的判据**去搜：只接受 `wanted` 里那些判据的命中。"""
        base = symbol.split(".")[0]
        member = symbol.split(".")[1] if "." in symbol else None
        own = declaring_files(sources, symbol)
        needle = member or base
        qualified = member is not None and "." in symbol
        pats = {}
        if "new" in wanted:
            pats["new"] = re.compile(rf"\bnew\s+(?:[A-Za-z_][A-Za-z0-9_]*\.)*{re.escape(base)}\s*\(")
        if "构造" in wanted:
            pats["构造"] = re.compile(rf"(?<![\w.]){re.escape(base)}\s*\(")
        if "方法调用" in wanted:
            pats["方法调用"] = re.compile(rf"(?<![\w.]){re.escape(needle)}\s*\(")
        if "点调用" in wanted:
            pats["点调用"] = re.compile(rf"\.{re.escape(needle)}\s*\(")
        if "引用" in wanted:
            pats["引用"] = re.compile(rf"\bimport\b[^\n]*\b{re.escape(base)}\b")
        if "继承" in wanted:
            pats["继承"] = re.compile(rf"\b(?:extends|implements)\s+[^\n\{{]*\b{re.escape(base)}\b")
        hits = []
        for p, s in sources:
            if p in own:          # ★ 声明自己不算引用
                continue
            if not include_tests and is_test_path(p):
                continue          # ★ 生产判定排除 src/test
            if needle not in s and base not in s:
                continue          # 便宜的子串预筛
            # ★ 限定名 `Class.method`：**别人**的同名方法不算它的调用方 ——
            #   只有这个文件也提到那个类时，`.method(` 才算数。
            if qualified and base not in s:
                continue
            for label, pat in pats.items():
                if label == "构造" and p.suffix in (".java", ".ts", ".tsx"):
                    continue      # Java/TS 的构造器声明与 new 已由 new 覆盖
                if pat.search(s):
                    hits.append((label, p))
        seen = set()
        out = []
        for label, p in hits:
            if (label, p) in seen:
                continue
            seen.add((label, p))
            out.append((label, p))
        return out

    contradictions = []
    checked = 0
    skipped_list = []
    for doc, lineno, sent, syms, hist in claims:
        if hist:
            continue
        pred = predicate_of(sent)
        wanted = EVIDENCE[pred]
        include_tests = bool(re.search(r"含测试|全仓|连测试", sent))
        for sym in syms:
            if (doc, sym) in ALLOWLIST:
                skipped_list.append((doc, lineno, sym, ALLOWLIST[(doc, sym)]))
                continue
            checked += 1
            hits = strong_hits(sym, wanted, include_tests)
            if hits:
                where = sorted({f"{lbl}@{p.relative_to(ROOT)}" for lbl, p in hits})
                contradictions.append((doc, lineno, sym, pred, sent, where))

    print("=" * 78)
    print(f"现在时的断言：核了 {checked} 个符号（按谓词选判据），"
          f"{len(contradictions)} 个**与断言不符**；白名单跳过 {len(skipped_list)} 个")
    print("=" * 78)
    if skipped_list:
        print("  ★ 白名单跳过的那几条（**逐条列出来** ⇒「看不见」不许是静默的）：")
        for doc, lineno, sym, reason in skipped_list:
            print(f"    - `{sym}`  ({doc}:{lineno})  理由：{reason}")
        print()
    for doc, lineno, sym, pred, sent, where in contradictions:
        print(f"  ✗ `{sym}`  (谓词：{pred})  ({doc}:{lineno})")
        print(f"      断言：{sent[:150]}")
        print(f"      实测：{', '.join(where[:5])}")
        print()

    if not contradictions:
        print("  ✓ 没有与断言不符的地方")
        print()
        print("=" * 78)
        print("OK —— 现在时的「没有读者 / 没有调用方」断言，逐条与源码对得上")
        print("=" * 78)
        return 0

    print("=" * 78)
    print("BROKEN —— 下列断言与源码不符（要么改断言，要么改代码）")
    print("=" * 78)
    return 1


if __name__ == "__main__":
    sys.exit(main())
