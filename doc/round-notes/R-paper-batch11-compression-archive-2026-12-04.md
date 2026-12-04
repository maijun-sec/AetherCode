# R-paper-batch11-compression-archive-2026-12-04

## 目标

把博客文章《记忆压缩》引用的 10 篇论文**下载并留档**到 `reference/papers/`，
每篇配一份中文摘要 + 一份全文中文翻译。

这批与上一批（agent 记忆主题）不同：**10 篇全部直接讲压缩机制本身**，覆盖八条路线轴 ——
摘要式（SumOne）、结构化（EDU / 8 段）、换出与指针（MemGPT / GrepMem / L1 offload）、
学习型（ACON / MEM1）、因果式（FOCUS / When Can Agents Forget）、
折叠式（Context-Folding）、渐进合并（MemForest）、沙盒专用（AgentZip）。
加上已在库的 MemGPT 与 Lost in the Middle，构成该文的引用集。

## 实际产出 (10 篇 × 3 个文件 = 20 个文件)

| arXiv | slug | PDF | 摘要 | 全文翻译 | 版本 | 评审状态 |
|---|---|---:|---:|---:|---|---|
| 2609.11294 | `memory-compression-high-fanout-agent-sandboxes` | 1,193,064 B | 30,350 B | 68,409 B | v1 | 预印本，未见同行评审 |
| 2611.06445 | `sumone-summarizer-agent-memory` | 1,731,296 B | 38,993 B | 56,082 B | v1 | 预印本，未见同行评审 |
| 2510.00615 | `acon-context-compression-long-horizon` | 1,320,568 B | 30,061 B | 76,273 B | **v1**（存档）· latest v3 | arXiv comment 标注 **ICML 2026**；latest v3 才是 camera-ready |
| 2609.37590 | `focus-decision-preserving-context-compression` | 970,750 B | 23,292 B | 99,996 B | v1 | 预印本（comment: "Preprint. Under Review"） |
| 2609.29875 | `when-can-agents-forget-their-reasoning` | 1,102,760 B | 34,083 B | 95,688 B | v1 | 预印本，未见同行评审 |
| 2611.25123 | `forget-freely-grep-later-lossless-memory` | 562,720 B | 26,956 B | 80,903 B | v1 | 预印本，未见同行评审 |
| 2512.14244 | `from-context-to-edus` | 1,399,570 B | 27,443 B | 81,614 B | **v1**（存档）· latest v4 | 预印本，未见同行评审 |
| 2510.11967 | `context-folding-long-horizon-agent` | 3,064,656 B | 28,211 B | 67,414 B | v1 | 预印本，未见同行评审 |
| 2506.15841 | `mem1-memory-reasoning-long-horizon` | 4,492,356 B | 38,925 B | 98,733 B | v2 | 预印本，未见同行评审 |
| 2609.08273 | `memforest-eventtree-progressive-merging` | 17,031,115 B | 42,938 B | 79,113 B | v2 | arXiv comment 标注 NeurIPS 2026（journal_ref 为空） |

- PDF 合计 **32,868,855 B (31.3 MB)**; 中文合计 **1,125,477 B (1099.1 KB)**
- PDF 全部从 arXiv 下载并校验 `%PDF-` magic bytes; 文本用 PyMuPDF 抽取后交给子代理
- 每篇的 arXiv 元数据 (`version` / `published` / `updated` / `comment` / `journal_ref`) 都取自 arXiv API
- **「版本」列是实测的，不是抄元数据的**：逐份读 PDF 首页侧栏的水印戳
  （`arXiv:2510.00615v1 [cs.AI] 1 Oct 2025` 这类）。arXiv 元数据给的是 **latest**，
  两者会不一致 —— 本批有 2 篇不一致，已按「留档对齐翻译所依据的版本」处理（见「关键发现」1）

## 做法

与上一批同构: 每篇配一个子代理，同时产出两份文件 ——
**中文摘要** (`_摘要.md`, 六节: 问题 / 核心机制 / 实验 / AetherCode 关联 /
兼容实现候选 / 教训) 与**全文翻译** (`_全文翻译.md`, 逐节 原文 / 原文 (摘译) / 译文)。
体积上限 100 KB/篇。实现状态列只允许 `✅ 已实现` / `⚠️ 部分实现` / `❌ 没有` 三档。

## 校验 (三层)

1. **机械检查** (20 个 md): 内部迭代编号 / 行号引用 / U+FFFD / 控制字符 / 占位符 /
   混合换行 / BOM / 尾换行 / 最小体积 / 100 KB 上限 / PDF magic bytes —— **PROBLEMS=0**
2. **符号交叉检查**: 把 10 篇摘要里「AetherCode 关联」表的每一行状态引用到的符号,
   拿去和源码树里实际存在的类/方法/字段对撞 —— 0 处引用到不存在的符号
   (8 个「未命中」逐个查过: `dict_id` / `grep_history` 是论文自己的符号,
   `compression_wal` / `wm_get` / `wm_list` / `AETHERCODE_SESSIONS_DIR` 是真实标识符)
3. **独立核验子代理**: 核博客文章与论文数字 —— 12 篇论文的数字逐条比对原文，
   以及 AetherCode 侧的 29 条硬事实断言逐条对源码

### 两轮核验都判出问题，且都判对

博客那一轮: **PARTIAL** —— 29 条里 24 条成立、5 条部分成立，**4 处硬错**:
L1 落盘路径 (javadoc 写带 sessionId、代码不拼)、把孤儿类 `AutoCompact` 的日志当成了生产 L5 的证据、
`compact/run` 的能力写反了 (它其实不触发压缩)、事故一的修法描述与现状不符。
**这 4 处全部已改**，改完又派了第二轮核验盯新增与改写的部分。

论文这一轮: 逐篇读出了 4 篇论文**自身的数据不一致** ——
`2611.25123` 的「有损基线最高 21%」只对得上 SUPO 与 Masking 两栏，
同一张表里 MemGPT 在 ContextBench KV 上是 99.9%、比 GrepMem 自己的 97.4% 还高;
`2611.06445` 有四处正文数字与它自己的表对不上;
`2510.00615` 的摘要写降 26-54% 而 Figure 1 上标的是 -26% / -24% / -31%;
`2506.15841` 的摘要与引言把 3.5× 与 3.7× 的含义说反了;
`2512.14244` 的 Table 3 有 9 行的 Δ 列按表头公式复算不符，附录 A 还混进了另一篇论文的正文。

**博客正文因此加了两处「照实说」**: ACON 的 26–54% 与 Figure 1 对不上、
MEM1 的两个倍数在摘要与引言之间互换。

## 关键发现

1. **留档的 PDF 版本要对齐翻译所依据的版本，而不是对齐 arXiv 的 latest。**
   本批有 2 篇的 latest 不是存档版: `2512.14244` 的 latest 是 v4 (与 v1 的抽取文本相似度 0.48),
   `2510.00615` 的 v3 是 ICML 2026 的 camera-ready (PMLR 306)。
   **留档对齐的是翻译所依据的版本**, 并在两份文件里写明「arXiv latest 是哪一版、差在哪里」。
   理由: 仓里 PDF / 摘要 / 全文翻译这三件套对不上号，比留一个旧版本更糟。
2. **笔记之间要互相校对。** 一篇笔记把 Java 侧 `ForgettingPolicy` 判成「没有生产调用方」，
   另一篇读源码时发现它其实由 `MemoryLifecycle.runPeriodicDecay` 调用、由 `DaemonRunner` 装配 ——
   **错的是先写的那篇**，而且与仓库里更早批次的笔记结论相反。
3. **「类存在」与「生产在跑」的差别，本批又出了三例:**
   `AutoCompact` / `AutoCompactAdapter` / `CompactGate` 三个孤儿压缩实现、
   `StructuredCompactor8` 的独立摘要 `ChatClient`（引擎传 `null`，便宜模型通道没启用）、
   压缩前的 `SnapshotStore`（`src/main` 下没有一处 `new SnapshotStore(...)`，快照一次都不会写）。
4. **Java 侧与 TypeScript 侧是两套实现。** TS 侧除了更完整的遗忘与巩固，
   还有一个自己的 `aethercode-compact` 包（`layer1` / `layer3` / `pipeline` / `circuit-breaker`）。
   **任何「我们有 N 种压缩实现」的说法都必须先说是哪一侧**，否则两边一拼就自相矛盾。
5. **同一个 transcript，两处算出来的 token 可以不是同一个数。**
   触发门与压缩器的估算都漏掉工具调用入参，而 L4 裁剪用的 `messageCharLength` 算入参。
   token 数不是客观量，是某个函数的输出。

## 教训

1. **版本要对齐的是「三件套的一致性」，不是「最新」。** 论文归档的价值在于
   PDF / 摘要 / 全文翻译三者对得上号；拿最新的 PDF 配最旧的翻译，读者一翻就穿帮。
2. **子代理之间会互相污染，也会互相纠错。** 同一批里先写的笔记把一个类判成孤儿，
   后写的笔记读源码时推翻了它 —— 而且推翻后者的那个结论与仓库更早批次一致。
   **批内交叉校对必须有，且要以源码为准。**
3. **一个数字要读到最窄的那一层口径。** 「有损基线最高 21%」是对的，
   但它只对得上两栏两种策略；同一张表里还有一行不是有损基线的，数字更高。
   **引用一个上界之前，先问「这个上界是在哪个子集上取的」。**
4. **论文自己的摘要、图、表三者可以互相矛盾。** ACON 的 26–54% 在 Figure 1 上找不到，
   MEM1 的两个倍数在摘要与引言里互换。**照抄论文的摘要 ≠ 引用正确。**
5. **评论里的「已接上」要单独验一次。** 快照那件事的注释写着「daemon wires the store on startup」，
   而生产代码里没有这个调用 —— 描述的是一个**计划中的接线**。

## 文件清单

### 新增 (20 个文件)

- `reference/papers/<id>-<slug>.pdf` × 10
- `reference/papers/<id>-<slug>_摘要.md` × 10
- `reference/papers/<id>-<slug>_全文翻译.md` × 10

### 改动 (1 个文件)

- `doc/R-PAPER-EVIDENCE-INDEX.md` —— 新增第 14 节「Context & Memory Compression (10 篇)」;
  论文总数 66 → **76**; 主题数 10 → **11**; 中文全文翻译覆盖 49/66 → **59/76**

### 轮次笔记 (1 个文件)

- `doc/round-notes/R-paper-batch11-compression-archive-2026-12-04.md`
