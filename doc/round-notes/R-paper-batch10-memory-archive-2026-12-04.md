# R-paper-batch10-memory-archive-2026-12-04

## 目标

把博客文章《Agent 记忆》引用的 10 篇论文**下载并留档**到 `reference/papers/`，
每篇配一份中文摘要 + 一份全文中文翻译，让读者点开的每个引用在仓里都有对应的原文。

这批的主题集中在 **agent 记忆机制**（记忆流 / 反思 / 长期记忆 / 遗忘 / 评测），
与 2026-09 那几批（46 篇的广撒网）不同，是**为一篇文章定向补齐**。

## 实际产出 (10 篇 × 3 个文件 = 30 个文件)

| arXiv | slug | PDF | 摘要 | 全文翻译 | 评审状态 |
|---|---|---:|---:|---:|---|
| 2410.10813 | `longmemeval` | 749,169 B | 10,969 B | 40,810 B | **ICLR 2025**（同行评审） |
| 2307.03172 | `lost-in-the-middle` | 747,542 B | 12,388 B | 39,921 B | **TACL**（已接收，2023 发表） |
| 2601.22528 | `darwinian-memory` | 2,253,761 B | 14,277 B | 39,861 B | 预印本 |
| 2303.11366 | `reflexion` | 591,097 B | 11,645 B | 61,052 B | 预印本 |
| 2304.03442 | `generative-agents` | 11,947,867 B | 26,093 B | 60,460 B | **ACM UIST '23 论文集**（同行评审） |
| 2310.08560 | `memgpt` | 663,708 B | 20,509 B | 59,393 B | 预印本 |
| 2305.10250 | `memorybank` | 516,536 B | 17,623 B | 53,224 B | 预印本 |
| 2504.19413 | `mem0` | 1,144,031 B | 21,080 B | 59,950 B | 预印本 |
| 2504.15965 | `from-human-memory-to-ai-memory` | 1,240,733 B | 29,677 B | 83,764 B | 预印本 |
| 2604.03571 | `selective-forgetting-for-reasoning-models` | 733,175 B | 20,990 B | 61,303 B | 预印本 |

- PDF 合计 **20,587,619 B (19.6 MB)**; 中文合计 **744,989 B (727.5 KB)**
- 评审状态分布: **同行评审 3 篇 / 预印本 7 篇**
- PDF 全部从 arXiv 下载并校验 `%PDF-` magic bytes; 文本用 PyMuPDF 抽取后交给子代理
- 每篇的 arXiv 元数据 (`version` / `published` / `updated` / `comment` / `journal_ref`) 都取自 arXiv API

## 做法 (与前几批不同)

前几批是「单脚本 + 固定 8 章节模板」批量翻。这一批**每篇配一个子代理**，
同时产出两份文件:

- **中文摘要** (`_摘要.md`): 六节 —— 问题 / 核心机制 / 实验 / AetherCode 关联 /
  兼容实现候选 / 教训。第 4 节是一张表, 每行一个「论文机制 ↔ AetherCode 对应物」,
  实现状态列只允许 `✅ 已实现` / `⚠️ 部分实现` / `❌ 没有` 三档。
- **全文翻译** (`_全文翻译.md`): 逐节三段式 —— **原文** / **原文 (摘译)** / **译文**;
  数字、表格、超参逐字照抄; 参考文献列表保留条目不翻译。

## 校验 (三层)

1. **机械检查** (20 个 md): 内部迭代编号 / 行号引用 / U+FFFD / 控制字符 / 占位符 /
   混合换行 / BOM / 尾换行 / 最小体积 / PDF magic bytes —— **PROBLEMS=0**
   (唯一告警是 `WorkingMemoryBuffer.Kind.TODO`, 是真实枚举名)
2. **符号交叉检查**: 把 10 篇摘要里「AetherCode 关联」表的每一行状态引用到的符号,
   拿去和源码树里实际存在的类/方法对撞 —— **131 行状态, 0 处引用到不存在的符号**
   (`✅ 31` / `⚠️ 52` / `❌ 48`)
3. **独立核验子代理**: 逐行判定「这个能力在生产路径上真的跑起来」, 而不是
   「这个类存在」; 并区分 **Java 侧** 与 **TypeScript 侧** 两套记忆实现

### 核验判 FAIL 与修正

第 3 层的第一次判定是 **FAIL**: 137 行里 **1 行不成立 + 20 行部分成立**。
缺陷集中在两个模式上, 都已修掉:

- **同一个类在不同笔记里被不同对待。** `SelfCorrectionLoop` 在 Reflexion 那篇标
  `✅ 已实现`, 但它的构造点**全在 `src/test`**; 而同批笔记对完全同类的情况
  (`MemoryCriticAgent` / `GraphMemoryStore` / `DynamicLinker`) 写的是「❌ 没有（生产）」。
  同源的还有 `MemoryPromptBuilder.build` 与 `MemoryTools.forMemoryScope` ——
  两者都被当作生效中的机制, 实际 `src/main` 零引用。
- **模块名撞车导致的字面假命题。** Java 模块在 `aethercode/aethercode-memory/`,
  TS 模块在**仓库根的 `aethercode-memory/`** —— 后者**恰恰有**完整稠密向量栈。
  三篇笔记写的「`aethercode-memory` 里没有向量库也没有 embedding」按字面是假的。

修正共 **24 增 / 21 删** (行级局部改动, 没有整段重写), 覆盖 14 条必修/建议修
+ 4 处同源修正 + 3 条加进「教训」节的新发现。改完重跑第 1、2 层: 仍全绿。

修正过程本身有两处值得记: ① 修正工发现**修正清单里有一条「改成」文本写错了**
(`force=true` 的软计数门槛是 `effectiveTomb × 4`, 不是 `effectiveTomb` 本身),
按源码事实落笔而不是照抄清单; ② 修正工发现**清单第 1 条的「改成」块与「口径」句
自相矛盾** (前者写 `⚠️ 部分实现`, 后者要求与同批其它笔记统一写成「❌ 没有（生产）」),
按口径句落笔。**清单本身也是待核验的事实, 不是命令。**


## 关键发现

1. **仓库里有两套记忆实现, 能力已分叉一代。** Java 侧在
   `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/`;
   TypeScript 侧在仓库根的 `aethercode-memory/src/`。TS 侧的遗忘能力明显更完整 ——
   可配策略 (expired / inactive / lowValue)、软删列 `trashed_at`、
   带撤销窗口的 `vacuumForgottenChanges` 硬删, 以及 `memory/consolidate` /
   `memory/forget` / `memory/stats` 三个 RPC。Java 类的注释多处写着「照着 TS 实现写」。
   **哪一套是实际交付路径, 本轮没有核实。**
2. **Java 侧 `.trash/` 目录根本不存在。** `ForgettingPolicy` 的注释写「低于墓碑阈值后
   移到 `.trash/`、满 `tombstoneDays` 才动」, 但 `runDecayPass` 一旦低于阈值就直接
   `FileBackedMemory.remove` **物理删除**; `tombstoneDays` 常量**从头到尾没被读过**。
3. **删除动作不留痕。** `MemoryAudit.Action` 定义了 `DELETE` / `TOMBSTONE` / `PRUNE`,
   但 `src/main` 下**没有任何记录点** —— 生产里只记 `WRITE` / `RECALL` / `DECAY`;
   删除走 `deleteMemory` RPC, 不经过审计, 于是「谁被删了」查不到。
4. **「类存在」≠「在跑」。** `GraphMemoryStore`、`MemoryCriticAgent`、`RetrievalBandit`、
   `MemoryDeduplicator`、`MemoryConsolidator`、`DynamicLinker` 在 `src/main` 下都只有
   自身源文件与各自的测试引用, **没有生产调用方**。
5. **`MemoryRecall.score` 是纯词面的。** 文件名 +2.0 / manifest +1.0 / 工具名 +1.5 /
   mtime 30 天线性衰减; 类注释自己写着 no embeddings, no vector store。
   `ExperienceStore.topK` 的排序键是 `utility` (被召回过几次), 与「有多相关」不是一回事。
   Generative Agents 的三项加权 (relevance + recency + importance) **一项都没有对应物**。
6. **论文自己的数字也得复算。** 三处口径问题被逐条核出来:
   - Mem0 的「token 省 90% 以上」只对 `Mem0` 成立 (1764 vs 26031 ≈ 省 93%),
     `Mem0g` 实际是 3616 ≈ 省 86%, **不到 90%**;
   - Mem0 结论自报「temporal 类相对提升 11%」, 按 Table 1 复算是约 +17.9%, 论文未给口径;
   - Selective Forgetting 的 **UE 是相似度指标不是准确率指标** —— 全文只报 ROUGE 差异,
     那组 0.0067/0.0133 → 0.4472/0.5932 的数字是**微调流程核对**, 不是遗忘成绩, 容易被误引。
7. **训练期遗忘与运行期条目删除不是一回事**（`2604.03571` 的核心边界）:
   AetherCode 全仓搜不到任何训练 / 反向传播 / 参数更新代码, 只调用外部 LLM 的推理接口。
   论文的 CoT 段定位、RAG 辅助分析、占位替换、feature replacement loss 四项核心机制
   全部 `❌ 没有`; 唯一 `✅` 的一行是运行期的物理删除 —— **删掉一条条目 ≠ 模型不再能生成同样的内容**。

## 教训

1. **体积上限压得太紧, 损失的是保真度。** 第一批子代理给的是 40 KB 上限,
   结果 Darwinian Memory 与 LongMemEval 为了压进上限**删掉了部分英文摘译块并把表格
   改成节选** (已在文件里注明原表行数与保留范围)。同目录既有同类文件有 30–224 KB,
   后两篇放宽到 100 KB 后没有再出现这类取舍。**上限设得比产物的自然体积低,
   逼出来的是「删内容」而不是「写得紧」。**
2. **子代理有系统性地往好里写的倾向。** 「✅ 已实现」容易被写成「类存在」、
   「⚠️ 部分实现」容易被写成「基本实现」。必须派独立核验子代理逐行判定,
   判据是「生产路径上跑不跑得起来」, 不是「有没有这个类」。
   —— 但**核验子代理自己也会看漏**: 它的第一次判定仍然是 FAIL。
   **一次核验不够, 核验结论也要被核。**
3. **同一个概念在同一个仓里有两套实现时, 任何「整个模块没有 X」的断言都要限定侧。**
   限定语漏三个字, 断言就可能反了 —— 而且反得理直气壮: 字面上确实有个同名模块。
4. **同一篇论文的结论与表格可以互相矛盾, 两边都要写出来。** 论文的摘要/结论里的
   百分比与它自己表格里的数字对不上时, **不要替论文补一个算法**, 两处数字都如实写
   并标注差异。
5. **「修正清单」也是待核验的事实, 不是命令。** 本轮修正工发现清单里有一条
   「改成」文本写错了, 还有一条自相矛盾 —— 两处都是按源码落笔、按口径落笔,
   而不是照抄。**照抄清单会把错误搬进最终产物, 而且错误会带着「已核验」的口气。**


## 文件清单

### 新增 (30 个文件)

- `reference/papers/<id>-<slug>.pdf` × 10
- `reference/papers/<id>-<slug>_摘要.md` × 10
- `reference/papers/<id>-<slug>_全文翻译.md` × 10

### 改动 (1 个文件)

- `doc/R-PAPER-EVIDENCE-INDEX.md` —— 新增 10 条索引 (按主题归入 Memory & Continual
  Learning 7 篇 / Tool Use & Reflection 1 篇 / Survey / Holistic Review 1 篇 /
  Evaluation & Benchmark 1 篇); 论文总数 56 → **66**; 修正了表头「46 篇」与表体
  「56 篇」互相打架的老问题; 新增 §12.1 记录这一批的做法与教训

### 轮次笔记 (1 个文件)

- `doc/round-notes/R-paper-batch10-memory-archive-2026-12-04.md`
