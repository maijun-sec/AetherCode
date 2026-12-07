#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""门禁：仓里的每个第一方文本文件都必须是「一个能严格解码的 UTF-8 文件」，
而且里面不得残留任何「UTF-8 被按 GBK（cp936）解过一遍」的痕迹。

★ WHY THIS GATE EXISTS ★ 波次 66 / R445（B46）量到的事实：

  PowerShell 5.1 的 `Get-Content` / `Set-Content`（不带 `-Encoding UTF8`）按系统
  ANSI 代码页读写文件 —— 这台机器上是 cp936 ⇒ 一个 UTF-8 文件被按 GBK 解一遍、
  再按 GBK 写回去 ⇒ **中文被重新配对**（字还在，字节变了），而落在 ASCII 边界
  上的那两个字节被 .NET 的解码器**整段吃掉、只吐一个 ASCII '?'** ⇒ 那一处永久
  丢字（不是「显示难看」，是**原文没了**）。

  ★ 实测口径（本机 .NET 自己导出的 cp936 映射表 + 8016 例差分测试，0 不一致）：
    · 原文的一段 = [3 字节 UTF-8 字符 b0 b1 b2] + [一个 ASCII 字节 A]
    · cp936 把 (b0,b1) 解成**一个**「前导字」；(b2,A) 是非法跨度 ⇒ 整段被吞，
      只吐一个 '?'（**不是 U+FFFD**）
    · ⇒ 每个损坏位在观测文本里**恰好两个字符宽**，原文**恰好四字节宽**
    · ⇒ 损坏位可以**逐字节复原**：把 (b0,b1,b2,A) 放回去就对了

★ 本门禁核什么（每一条都可证明，不是「看起来像」）★
  ① 每个受跟踪的第一方文本文件都能**严格**按 UTF-8 解码（不许有替换符）
  ② 文件里没有 U+FFFD（Unicode 的替换字符 —— 没人会故意写它，除了「举例」）
  ③ 文件里没有私用区字符 U+E000..U+F8FF（cp936 误解码的产物）
  ④ 文件里没有 U+20AC 这个码点 —— cp936 把字节 0x80 解成它
  ⑤ 文件里没有「前导字 + 半角 ?」的相邻对 —— 这**就是**损坏位本身
     （前导字 = 恰好由 (E0-EF, 80-BF) 这一对字节解出来的那个字。表在下面，
      来自 .NET 自己导出的 cp936 映射表，16 行 × 64 字）

★ 「故意举例乱码」怎么办 ★ 精确到**字符串**的放行表（不是按文件放行）：
  按文件放行 = 一个洞；按字符串放行 = 只放过那一处。
  而且放行表**会过期**：表里的字符串一旦不在文件里了，门禁会报「过期条目」
  ⇒ 放行表不会变成一份没人兑现的承诺清单（AGENTS.md 的老教训）。

★ 本门禁自己的自检（量具的量具）★
  「注入一个标点，解析结果必须一样」：把一个半角 `?` 放在**非**前导字后面
  ⇒ 判定必须**不变**（不许误报）；把一个前导字后面接 `?` ⇒ 必须报出来。
  自检不过 ⇒ 退出码 2（NOT MEASURED），**不是绿**。

★ 排除范围 ★ `reference/benchmarks/**` 是第三方数据集的**原样拷贝**
  （它的字节就是上游的字节：里面有私用区图标、有 CP1252 误解码出来的 `â` + U+20AC + 引号）
  ⇒ 不核 —— 改它就是改数据集。

用法：python -B scripts/check-repo-encoding.py
退出码：0 全绿 / 1 有残留 / 2 没量到（含自检不过）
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

import subprocess
import sys
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8", errors="replace")

ROOT = Path(__file__).resolve().parent.parent
# 本门禁自己的仓内路径（相对 ROOT）—— 「我扫了我自己」这条不变量要用它
SELF_REL = "scripts/check-repo-encoding.py"

# ---------------------------------------------------------------- 前导字表
# 16 行 × 64 字：第 i 行第 j 字 = cp936_decode(bytes([0xE0+i, 0x80+j]))
# （.NET 自己导出的 cp936 映射表；「能解出前导字」的那 1024 个配对全在这儿）
LEAD_ROWS = (
    "\u911d\u911f\u9120\u9121\u9124\u9125\u9126\u9127\u9128\u9129\u912a\u912b\u912c\u912d\u912e\u9130\u9132\u9133\u9134\u9135\u9136\u9137\u9138\u913a\u913b\u913c\u913d\u913e\u913f\u9140\u9141\u9142\u9144\u5537\u5556\u5575\u5576\u5577\u5533\u5530\u555c\u558b\u55d2\u5583\u55b1\u55b9\u5588\u5581\u559f\u557e\u55d6\u5591\u557b\u55df\u55bd\u55be\u5594\u5599\u55ea\u55f7\u55c9\u561f\u55d1\u55eb"
    "\u91bc\u91bd\u91be\u91bf\u91c0\u91c1\u91c2\u91c3\u91c4\u91c5\u91c6\u91c8\u91cb\u91d0\u91d2\u91d3\u91d4\u91d5\u91d6\u91d7\u91d8\u91d9\u91da\u91db\u91dd\u91de\u91df\u91e0\u91e1\u91e2\u91e3\u91e4\u91e5\u5e37\u5e44\u5e54\u5e5b\u5e5e\u5e61\u5c8c\u5c7a\u5c8d\u5c90\u5c96\u5c88\u5c98\u5c99\u5c91\u5c9a\u5c9c\u5cb5\u5ca2\u5cbd\u5cac\u5cab\u5cb1\u5ca3\u5cc1\u5cb7\u5cc4\u5cd2\u5ce4\u5ccb\u5ce5"
    "\u9225\u9226\u9227\u9228\u9229\u922a\u922b\u922c\u922d\u922e\u922f\u9230\u9231\u9232\u9233\u9234\u9235\u9236\u9237\u9238\u9239\u923a\u923b\u923c\u923d\u923e\u923f\u9240\u9241\u9242\u9243\u9244\u9245\u72fb\u7317\u7313\u7321\u730a\u731e\u731d\u7315\u7322\u7339\u7325\u732c\u7338\u7331\u7350\u734d\u7357\u7360\u736c\u736f\u737e\u821b\u5925\u98e7\u5924\u5902\u9963\u9967\u9968\u9969\u996a"
    "\u9286\u9287\u9288\u9289\u928a\u928b\u928c\u928d\u928f\u9290\u9291\u9292\u9293\u9294\u9295\u9296\u9297\u9298\u9299\u929a\u929b\u929c\u929d\u929e\u929f\u92a0\u92a1\u92a2\u92a3\u92a4\u92a5\u92a6\u92a7\u606a\u607d\u6096\u609a\u60ad\u609d\u6083\u6092\u608c\u609b\u60ec\u60bb\u60b1\u60dd\u60d8\u60c6\u60da\u60b4\u6120\u6126\u6115\u6123\u60f4\u6100\u610e\u612b\u614a\u6175\u61ac\u6194\u61a7"
    "\u92e9\u92ea\u92eb\u92ec\u92ed\u92ee\u92ef\u92f0\u92f1\u92f2\u92f3\u92f4\u92f5\u92f6\u92f7\u92f8\u92f9\u92fa\u92fb\u92fc\u92fd\u92fe\u92ff\u9300\u9301\u9302\u9303\u9304\u9305\u9306\u9307\u9308\u9309\u6d39\u6d27\u6d0c\u6d43\u6d48\u6d07\u6d04\u6d19\u6d0e\u6d2b\u6d4d\u6d2e\u6d35\u6d1a\u6d4f\u6d52\u6d54\u6d33\u6d91\u6d6f\u6d9e\u6da0\u6d5e\u6d93\u6d94\u6d5c\u6d60\u6d7c\u6d63\u6e1a\u6dc7"
    "\u934a\u934b\u934c\u934d\u934e\u934f\u9350\u9351\u9352\u9353\u9354\u9355\u9356\u9357\u9358\u9359\u935a\u935b\u935c\u935d\u935e\u935f\u9360\u9361\u9362\u9363\u9364\u9365\u9366\u9367\u9368\u9369\u936b\u6fc9\u6fa7\u6fb9\u6fb6\u6fc2\u6fe1\u6fee\u6fde\u6fe0\u6fef\u701a\u7023\u701b\u7039\u7035\u704f\u705e\u5b80\u5b84\u5b95\u5b93\u5ba5\u5bb8\u752f\u9a9e\u6434\u5be4\u5bee\u8930\u5bf0\u8e47"
    "\u93ac\u93ad\u93ae\u93af\u93b0\u93b1\u93b2\u93b3\u93b4\u93b5\u93b6\u93b7\u93b8\u93b9\u93ba\u93bb\u93bc\u93bd\u93be\u93bf\u93c0\u93c1\u93c2\u93c3\u93c4\u93c5\u93c6\u93c7\u93c8\u93c9\u93cb\u93cc\u93cd\u5997\u59ca\u59ab\u599e\u59a4\u59d2\u59b2\u59af\u59d7\u59be\u5a05\u5a06\u59dd\u5a08\u59e3\u59d8\u59f9\u5a0c\u5a09\u5a32\u5a34\u5a11\u5a23\u5a13\u5a40\u5a67\u5a4a\u5a55\u5a3c\u5a62\u5a75"
    "\u940e\u940f\u9410\u9411\u9412\u9413\u9414\u9415\u9416\u9417\u9418\u9419\u941a\u941b\u941c\u941d\u941e\u941f\u9420\u9421\u9422\u9423\u9424\u9425\u9426\u9427\u9428\u9429\u942a\u942b\u942c\u942d\u942e\u7ead\u7eb0\u7ebe\u7ec0\u7ec1\u7ec2\u7ec9\u7ecb\u7ecc\u7ed0\u7ed4\u7ed7\u7edb\u7ee0\u7ee1\u7ee8\u7eeb\u7eee\u7eef\u7ef1\u7ef2\u7f0d\u7ef6\u7efa\u7efb\u7efe\u7f01\u7f02\u7f03\u7f07\u7f08"
    "\u9470\u9471\u9472\u9473\u9474\u9475\u9476\u9477\u9478\u9479\u947a\u947b\u947c\u947d\u947e\u947f\u9480\u9481\u9482\u9483\u9484\u9491\u9496\u9498\u94c7\u94cf\u94d3\u94d4\u94da\u94e6\u94fb\u951c\u9520\u741b\u741a\u7441\u745c\u7457\u7455\u7459\u7477\u746d\u747e\u749c\u748e\u7480\u7481\u7487\u748b\u749e\u74a8\u74a9\u7490\u74a7\u74d2\u74ba\u97ea\u97eb\u97ec\u674c\u6753\u675e\u6748\u6769"
    "\u95ab\u95ac\u95ad\u95ae\u95af\u95b0\u95b1\u95b2\u95b3\u95b4\u95b5\u95b6\u95b7\u95b8\u95b9\u95ba\u95bb\u95bc\u95bd\u95be\u95bf\u95c0\u95c1\u95c2\u95c3\u95c4\u95c5\u95c6\u95c7\u95c8\u95c9\u95ca\u95cb\u6924\u68f0\u690b\u6901\u6957\u68e3\u6910\u6971\u6939\u6960\u6942\u695d\u6984\u696b\u6980\u6998\u6978\u6934\u69cc\u6987\u6988\u69ce\u6989\u6966\u6963\u6979\u699b\u69a7\u69bb\u69ab\u69ad"
    "\u9658\u9659\u965a\u965c\u965d\u965e\u9660\u9663\u9665\u9666\u966b\u966d\u966e\u966f\u9670\u9671\u9673\u9678\u9679\u967a\u967b\u967c\u967d\u967e\u967f\u9680\u9681\u9682\u9683\u9684\u9687\u9689\u968a\u8f8d\u8f8e\u8f8f\u8f98\u8f9a\u8ece\u620b\u6217\u621b\u621f\u6222\u6221\u6225\u6224\u622c\u81e7\u74ef\u74f4\u74ff\u750f\u7511\u7513\u6534\u65ee\u65ef\u65f0\u660a\u6619\u6772\u6603\u6615"
    "\u96ec\u96ed\u96ee\u96f0\u96f1\u96f2\u96f4\u96f5\u96f8\u96fa\u96fb\u96fc\u96fd\u96ff\u9702\u9703\u9705\u970a\u970b\u970c\u9710\u9711\u9712\u9714\u9715\u9717\u9718\u9719\u971a\u971b\u971d\u971f\u9720\u643f\u64d8\u8004\u6bea\u6bf3\u6bfd\u6bf5\u6bf9\u6c05\u6c07\u6c06\u6c0d\u6c15\u6c18\u6c19\u6c1a\u6c21\u6c29\u6c24\u6c2a\u6c32\u6535\u6555\u656b\u724d\u7252\u7256\u7230\u8662\u5216\u809f"
    "\u9772\u9775\u9777\u9778\u9779\u977a\u977b\u977d\u977e\u977f\u9780\u9781\u9782\u9783\u9784\u9786\u9787\u9788\u9789\u978a\u978c\u978e\u978f\u9790\u9793\u9795\u9796\u9797\u9799\u979a\u979b\u979c\u979d\u81c1\u81a6\u6b24\u6b37\u6b39\u6b43\u6b46\u6b59\u98d1\u98d2\u98d3\u98d5\u98d9\u98da\u6bb3\u5f40\u6bc2\u89f3\u6590\u9f51\u6593\u65bc\u65c6\u65c4\u65c3\u65cc\u65ce\u65d2\u65d6\u7080\u709c"
    "\u97e4\u97e5\u97e8\u97ee\u97ef\u97f0\u97f1\u97f2\u97f4\u97f7\u97f8\u97f9\u97fa\u97fb\u97fc\u97fd\u97fe\u97ff\u9800\u9801\u9802\u9803\u9804\u9805\u9806\u9807\u9808\u9809\u980a\u980b\u980c\u980d\u603c\u605d\u605a\u6067\u6041\u6059\u6063\u60ab\u6106\u610d\u615d\u61a9\u619d\u61cb\u61d1\u6206\u8080\u807f\u6c93\u6cf6\u6dfc\u77f6\u77f8\u7800\u7809\u7817\u7818\u7811\u65ab\u782d\u781c"
    "\u984e\u984f\u9850\u9851\u9852\u9853\u9854\u9855\u9856\u9857\u9858\u9859\u985a\u985b\u985c\u985d\u985e\u985f\u9860\u9861\u9862\u9863\u9864\u9865\u9866\u9867\u9868\u9869\u986a\u986b\u986c\u986d\u986e\u7762\u7765\u777f\u778d\u777d\u7780\u778c\u7791\u779f\u77a0\u77b0\u77b5\u77bd\u753a\u7540\u754e\u754b\u7548\u755b\u7572\u7579\u7583\u7f58\u7f61\u7f5f\u8a48\u7f68\u7f74\u7f71\u7f79\u7f81"
    "\u98e5\u98e6\u98e9\u98ea\u98eb\u98ec\u98ed\u98ee\u98ef\u98f0\u98f1\u98f2\u98f3\u98f4\u98f5\u98f6\u98f7\u98f8\u98f9\u98fa\u98fb\u98fc\u98fd\u98fe\u98ff\u9900\u9901\u9902\u9903\u9904\u9905\u9906\u9907\u94e9\u94eb\u94ee\u94ef\u94f3\u94f4\u94f5\u94f7\u94f9\u94fc\u94fd\u94ff\u9503\u9502\u9506\u9507\u9509\u950a\u950d\u950e\u950f\u9512\u9513\u9514\u9515\u9516\u9518\u951b\u951d\u951e\u951f"
)
LEAD_CHARS = frozenset("".join(LEAD_ROWS))

# ---------------------------------------------------------------- 放行表
# 「故意举例乱码」的**精确字符串**。按文件放行 = 一个洞；按字符串放行 = 只放过
# 那一处。表里的字符串一旦不在文件里了 ⇒ 门禁报「过期条目」（放行表不许变成
# 一份没人兑现的承诺清单）。
ALLOWED = [
    # AGENTS.md：讲「控制台会骗你」时举的例子（U+FFFD 是它要展示的现象）
    ("AGENTS.md",
     "\u8bfb\u51fa\u6765\u5168\u662f `\ufffd`"),
    # AGENTS.md：讲「提交信息被当成 GBK 解过」时举的例子（那个 U+20AC 就是证据）
    ("AGENTS.md",
     "\u300cR420k\u951b\u6b75au3 \u9428\u52eb\u578e\u705e\u20ac\u2026\u2026\u300d"),
    # docs/R382：讲「破折号双重编码」时给的那对码点（9225 003F）
    ("docs/R382-the-build-was-never-green.md",
     "`\u9225?`\uff08\u7801\u70b9 `9225 003F`\uff0c\u672c\u8be5\u662f `\u2014`\uff09"),
    # R178：那份 e2e 记录里**照抄**了当时控制台上看到的乱码输出（它记录的就是
    # 「中文显示成乱码」这件事本身）⇒ 故意，不是缺陷
    ("aethercode-desktop/docs/R178-SETCWD-BUG-FIX-2026-09-01.md",
     "abc_1 \ufffd\ufffd"),
]

# ---------------------------------------------------------------- 范围
TEXT_EXT = {
    ".md", ".java", ".ts", ".tsx", ".mjs", ".js", ".css", ".json", ".jsonl",
    ".yaml", ".yml", ".txt", ".py", ".ps1", ".xml", ".html", ".toml", ".sql",
    ".csv", ".properties", ".kt", ".gradle", ".sh", ".bat", ".svg", ".cfg",
    ".ini", ".rst", ".svelte", ".vue", ".go", ".rs", ".c", ".h", ".cpp",
}
NO_EXT_OK = {
    "LICENSE", "README", "Makefile", "Dockerfile", "NOTICE", "COPYING",
    ".gitignore", ".gitattributes", ".editorconfig", "CODEOWNERS",
}
# 第三方数据集的**原样拷贝**（它的字节就是上游的字节）
EXCLUDE_PREFIX = ("reference/benchmarks/",)


def tracked_files():
    out = subprocess.run(["git", "-C", str(ROOT), "ls-files", "-z"],
                         capture_output=True, check=True).stdout
    return [p.decode("utf-8") for p in out.split(b"\0") if p]


def is_text_candidate(rel):
    if rel.startswith(EXCLUDE_PREFIX):
        return False
    p = Path(rel)
    return p.suffix.lower() in TEXT_EXT or p.name in NO_EXT_OK


def scan_text(text):
    """-> [(kind, start, end)]  损坏位的区间"""
    hits = []
    for i, c in enumerate(text):
        o = ord(c)
        if c == "\ufffd":
            hits.append(("fffd", i, i + 1))
        elif 0xE000 <= o <= 0xF8FF:
            hits.append(("pua", i, i + 1))
        elif c == "\u20ac":
            hits.append(("euro", i, i + 1))
        elif c in LEAD_CHARS and i + 1 < len(text) and text[i + 1] == "?":
            hits.append(("lead", i, i + 2))
    return hits


def allowed_spans(rel, text):
    spans = []
    for f, s in ALLOWED:
        if f != rel:
            continue
        start = 0
        while True:
            i = text.find(s, start)
            if i < 0:
                break
            spans.append((i, i + len(s)))
            start = i + 1
    return spans


def covered(span, spans):
    s, e = span
    for a, b in spans:
        if a <= s and e <= b:
            return True
    return False


def self_test():
    """量具的量具：注入样本，判定必须逐条符合预期。"""
    cases = [
        ("ascii only", b"plain ascii text", []),
        ("halfwidth ? after ascii", b"what? really", []),
        ("fullwidth ? after cjk", "\u4e2d\uff1f".encode("utf-8"), []),
        ("halfwidth ? after cjk (not a lead char)", "\u4e2d?".encode("utf-8"), []),
        ("lead char + ?", "\u9225?".encode("utf-8"), ["lead"]),
        ("lead char alone", "\u9225".encode("utf-8"), []),
        ("U+FFFD", b"a\xef\xbf\xbdb", ["fffd"]),
        ("PUA", "\ue21c".encode("utf-8"), ["pua"]),
        ("euro sign", "\u20ac".encode("utf-8"), ["euro"]),
    ]
    bad = []
    for name, raw, want in cases:
        try:
            t = raw.decode("utf-8")
        except UnicodeDecodeError:
            got = ["non-utf8"]
        else:
            got = sorted({k for (k, _, _) in scan_text(t)})
        if got != sorted(want):
            bad.append((name, want, got))
    return bad


def main():
    st = self_test()
    if st:
        print("[SELFTEST] 量具坏了 —— 门禁的判定不可信：")
        for name, want, got in st:
            print("   %-46s want=%s got=%s" % (name, want, got))
        return 2
    print("[SELFTEST] ok (9 cases)")

    files = tracked_files()
    problems = []
    stale = []
    checked = 0
    # ★ 本门禁必须扫到**它自己**。一个还没被 git 跟踪的门禁从未检查过自己的
    # 源码 ⇒ 它自己的源码里的损坏形态要等到入库那一刻才第一次被检查（而那一次
    # 就是红的）。所以「我扫了我自己」是一条不变量，不是顺手。
    if SELF_REL not in files:
        print("[SELFTEST] \u91cf\u5177\u6ca1\u91cf\u5230\u81ea\u5df1"
              " (self not in the scanned set): %s" % SELF_REL)
        return 2
    for rel in files:
        if not is_text_candidate(rel):
            continue
        p = ROOT / rel
        if not p.exists():
            continue
        data = p.read_bytes()
        if b"\x00" in data[:4096]:
            continue
        checked += 1
        try:
            text = data.decode("utf-8")
        except UnicodeDecodeError as e:
            problems.append((rel, "non-utf8", str(e), ""))
            continue
        spans = allowed_spans(rel, text)
        for (kind, s, e) in scan_text(text):
            if covered((s, e), spans):
                continue
            ctx = text[max(0, s - 30): s + 30].replace("\n", "\\n")
            problems.append((rel, kind, ctx, ""))
    # 放行表过期检查
    for (f, s) in ALLOWED:
        p = ROOT / f
        if not p.exists():
            stale.append((f, s, "file missing"))
            continue
        try:
            text = p.read_bytes().decode("utf-8", errors="replace")
        except OSError as e:
            stale.append((f, s, str(e)))
            continue
        if s not in text:
            stale.append((f, s, "string no longer present"))

    print("[SCAN] %d tracked text files checked" % checked)
    if problems:
        print("[FAIL] %d damage sites:" % len(problems))
        for rel, kind, ctx, _ in problems:
            print("   %-72s %-9s %s" % (rel, kind, ctx[:90]))
    if stale:
        print("[STALE] %d allow-list entries no longer match:" % len(stale))
        for f, s, why in stale:
            print("   %-60s %s" % (f, why))
    if problems or stale:
        return 1
    print("[OK] no mis-decoded text in the first-party tree")
    return 0


if __name__ == "__main__":
    sys.exit(main())
