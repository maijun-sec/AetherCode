# 2501.07278 Lifelong Learning of Large Language Model based Agents: A Roadmap

**作者**: Junhao Zheng、Chengming Shi、Xidi Cai、Qiuke Li（共同一作）、Duzhen Zhang、Chenxing Li、Dong Yu、Qianli Ma（通讯作者）
**机构**: South China University of Technology（华南理工大学，广州）；Mohamed bin Zayed University of Artificial Intelligence（MBZUAI，阿布扎比）；Tencent AI Lab（北京 / Bellevue, WA）
**日期**: 2026-01-11
**PDF**: 1,587,337 字节 · 46 页 · `arXiv:2501.07278v2 [cs.AI] 11 Jan 2026`

**评审状态**: 预印本，PDF 未标注评审状态。全文使用 IEEE 期刊模板（页眉为 "JOURNAL OF LATEX CLASS FILES, JANUARY 2025"），但没有录用声明、没有版权行、没有卷期页码。需要注意的是 PDF 首页脚注写的是「Version: v1 (major update on January 13, 2025)」，与 arXiv 水印的 v2 / 2026-01-11 不一致——前者是作者未清理的 LaTeX 源码残留，后者才是这份存档的真实版本号。

**核心**: 第一份把「终身学习」系统性地装进 **LLM 智能体**的路线图综述——把智能体的核心组件拆成**感知、记忆、行动**三个模块，围绕七个研究问题铺开，并在记忆模块内给出**工作记忆 / 情景记忆 / 语义记忆 / 参数化记忆**四分法。

## 问题

论文从一组对照切入：**传统 LLM 部署之后就是静态的**——知识固定，不重新训练就整合不了新信息，在动态真实场景里适用范围受限。而 **LLM 智能体**是更高级的形态：能感知多模态数据、把它存进记忆、采取动作影响环境，并从交互与经验中学习、随时间改进决策。

论文因此提出一个**具体缺口**：目前关于 LLM 的终身学习研究，大多只处理「不断变化的数据分布」而**不与环境交互**——例如持续微调以适应特定领域的指令。这些做法仍然把 LLM 当作**静态黑箱**，没有解决「LLM 在真实环境中交互式地学习」这一实际需求。

论文还指出一个常被忽略的场景约束：在真实应用里，LLM 智能体应当能适应游戏、网页浏览、购物、家务任务、操作系统等多样环境，**而不需要为每个新上下文单独设计一个智能体**。

论文用 Table 1 给出自己的定位：把本文与既有综述在「LLMs / LL（终身学习）/ NLP / Agents」四个维度上逐一对照，论文主张自己是**第一份同时覆盖这四个维度**的综述。

### 七个研究问题

| 编号 | 问题 | 对应章节 |
|---|---|---|
| RQ1 | 为终身学习设计的 LLM 智能体，其核心概念、开发流程与基本架构是什么？ | 第 3 节 |
| RQ2 | LLM 智能体如何持续感知并处理单模态与多模态数据，以适应新环境与新任务？ | 第 4、5 节 |
| RQ3 | 哪些策略能缓解灾难性遗忘、保住已学知识？ | 第 6、7、8、9 节 |
| RQ4 | LLM 智能体如何在动态环境中执行锚定、检索、推理等各类动作？ | 第 10、11、12 节 |
| RQ5 | 评估 LLM 智能体终身学习表现用什么指标与基准？ | 第 13 节 |
| RQ6 | 终身学习 LLM 智能体的真实应用与用例是什么，它们如何从持续适应中获益？ | 第 14 节 |
| RQ7 | 发展 LLM 智能体的终身学习有哪些关键挑战、局限与开放问题？ | 第 15 节 |

## 核心机制

### 环境的形式化：目标条件 POMDP

论文把 LLM 智能体的环境建模为一个**目标条件部分可观测马尔可夫决策过程（POMDP）**，形式化为一个 **8 元组** `E = ⟨S, A, G, T, R, Ω, O, γ⟩`：

| 成分 | 含义 | 论文给的例子 |
|---|---|---|
| `S` 状态集合 | 每个 `s ∈ S` 可含多模态信息：文字描述、图像、结构化数据 | 电商网站上一个商品页，含文本、图片与商品规格 |
| `A` 动作集合 | 智能体可发出的指令或命令，通常是自然语言 | 「把这个商品加入购物车」 |
| `G` 可能目标集合 | 每个 `g ∈ G` 指定一个具体目标 | 「买一台笔记本电脑」 |
| `T` 状态转移概率 | 给定 `(s, a)`，`T` 定义下一状态 `s'` 上的概率分布 | 智能体点了商品链接，`T` 建模跳转到商品详情页的概率 |
| `R` 目标条件奖励 | 给定三元组 `(s, a, g)`，`R` 可返回数值或文本反馈 | 「干得好！」——表示动作 `a` 在状态 `s` 下对目标 `g` 的推进程度 |
| `Ω` 观察集合 | 每个 `o' ∈ Ω` 可为文本、视觉或二者结合，代表智能体对底层状态的局部视图 | 网页上可见的内容 |
| `O` 观察概率 | 给定已转移到 `s'`、动作为 `a`，`O` 定义观察到 `o'` 的概率 | 导航到商品页时，观察到某张商品图片与描述的概率 |
| `γ` 折扣因子 | 平衡即时奖励与长期奖励；在 LLM 智能体语境下**仅当奖励是数值时使用** | — |

论文接着给出**定义 3.2（LLM-based Agent）**：LLM 智能体是策略与决策过程依赖大语言模型的智能体；策略 `π` 把观察映射到动作，`π(o_t) ∈ A` 表示每个时间步依据观察 `o_t` 选出的动作。

### 三大模块

论文把智能体的核心组件归为三个模块：

| 模块 | 职责 | 覆盖章节 |
|---|---|---|
| **感知模块（perception）** | 多模态输入整合 | §4 单模态感知（网页与图表环境、游戏环境）；§5 多模态感知设计（新知识感知、旧知识感知——后者正对应「避免灾难性遗忘」） |
| **记忆模块（memory）** | 存储并检索不断演化的知识 | §6 工作记忆、§7 情景记忆、§8 语义记忆、§9 参数化记忆 |
| **行动模块（action）** | 与动态环境的扎根式交互（grounded interactions） | §10 锚定行动、§11 检索行动、§12 推理行动 |

### 记忆模块的四分法

| 类型 | 定位 | 关键内容 |
|---|---|---|
| **工作记忆** | 智能体的短期记忆，负责处理即时上下文——提示、用户输入、相关工作区信息；让智能体实时依据当下上下文行动，是短期推理与决策的基础 | §6：提示压缩、长上下文理解、角色扮演、自我纠正、提示优化 |
| **情景记忆** | 存储长期经验与事件——用户交互、过往任务结果、多轮对话；帮助智能体回忆过往经验以改进未来动作，同时维持长期行为的一致性 | §7：数据/特征回放、持续强化学习、自我经验 |
| **语义记忆** | 充当外部知识库，帮助智能体获取并更新世界知识；通过持续知识图谱学习与持续文档学习，把新知识整合进智能体的内部框架 | §8：持续知识图谱学习、持续文档学习 |
| **参数化记忆** | 与「过往事件的显式记忆」不同，它**存在于模型内部参数之中**；参数的改变（微调或训练更新）反映长期知识，构成智能体的通用知识库，使智能体无需存储显式事件细节即可跨任务保留知识 | §9：持续指令微调、持续知识编辑、持续对齐 |

### 行动模块的三分法

| 行动类型 | 角色 | 关键内容 |
|---|---|---|
| **锚定行动** | 把抽象落到具体动作 | 输入侧与输出侧的锚定挑战；跨模态锚定、长期一致性、不同环境下的解决方案；工具环境、网页环境、游戏环境各自的方案 |
| **检索行动** | 拉取相关信息 | 从语义记忆检索、从情景记忆检索；缺背景知识、缺示范等情形 |
| **推理行动** | 多步决策 | 情景内推理（CoT / ToT / ReAct）、跨情景推理 |

### 历史发展的四个阶段

| 阶段 | 内容 |
|---|---|
| **1980s–至今：基础概念** | 自适应控制、增量学习；关键概念是**灾难性遗忘**与**稳定性—可塑性两难**；早期方法是回放先前示例、调整架构 |
| **2010–至今：深度终身学习** | 深度学习兴起；关键技术是 **EWC（弹性权重整合）** 与 **LwF（学习无遗忘）**；形成**五大方法学家族**：排练式（rehearsal-based，回放旧数据）、正则化式（regularization-based，参数约束）、架构式（architecture-based，动态架构）、表示式（representation-based，鲁棒表示）、提示式（prompt-based，提示／辅助输入） |
| **2020–至今：LLM 终身学习** | 持续预训练（领域语料整合）、持续指令微调（跨任务指令适应）、持续对齐（维持人类价值）、持续知识编辑（修复过时或错误信息） |
| **2023–至今：LLM 智能体终身学习** | 动态任务适应、多模态整合、记忆与知识管理、强化学习整合、外部知识整合、更广泛的真实世界应用 |

## 实验

**这篇综述没有实验章节。** 它是一份路线图式的文献综述，全文的「证据」是**分类、公式与文献对照**，不是新的实验数据。能逐条核对的是这些结构性事实：

| 可核对项 | 来自 PDF | 性质 |
|---|---|---|
| 顶层章节数 | 16 节：1 引言、2 相关工作、3 构建终身学习 LLM 智能体、4 单模态感知、5 多模态感知设计、6–9 四类记忆设计、10–12 三类行动设计、13 评估、14 应用、15 实践洞察与未来方向、16 结论 | 结构事实 |
| 研究问题数 | 7 个（RQ1–RQ7），与章节的对应关系见上表 | 结构事实 |
| 智能体组件模块数 | 3 个（感知 / 记忆 / 行动） | 结构事实 |
| 记忆类型数 | 4 种（工作 / 情景 / 语义 / 参数化） | 结构事实 |
| 行动类型数 | 3 类（锚定 / 检索 / 推理） | 结构事实 |
| 环境形式化 | 目标条件 POMDP，8 元组 `⟨S, A, G, T, R, Ω, O, γ⟩` | 形式化定义（定义 3.1） |
| 历史阶段数 | 4 个阶段 | 结构事实 |
| 深度终身学习的教学法家族 | 5 个（排练 / 正则化 / 架构 / 表示 / 提示） | 结构事实 |
| 评估指标 | 5 个：AP、AIP、FGT、BWT、FWT（式 14 到式 18） | 形式化定义（§13.1） |
| 图数 | 16 张（Fig. 1 到 Fig. 16） | 结构事实 |
| 表数 | 7 张（TABLE 1 到 TABLE 7） | 结构事实 |
| 篇幅 | 46 页 | 结构事实 |
| 配套资源 | `https://github.com/qianlima-lab/awesome-lifelong-llm-agent` | 论文自述 |

### 评估指标的公式（§13.1，可直接引用）

论文假设智能体的性能可以被聚合成一个标量，记智能体在第 i 个任务上的表现为 `J_{t;i}`（完成 t 个任务之后）。

**整体准确率视角** —— 平均表现与平均增量表现：

```
AP_t = (1/t) · Σ_{i=1..t} J_{t,i}          (14)
AIP  = (1/T) · Σ_{t=1..T} AP_t             (15)
```

两者的区别是：AIP 捕捉了**经历每个任务时的历史变化**。

**稳定性视角** —— 遗忘度量与后向迁移：

```
FGT_t = (1/(t−1)) · Σ_{i=1..t−1} ( max_{j>i, i+1, …, t} J_{j,i} − J_{t,i} )   (16)
BWT_t = (1/(t−1)) · Σ_{i=1..t−1} ( J_{t,i} − J_{i,i} )                        (17)
```

`FGT` 评估每个旧任务的平均准确率下降量，代表有用经验是否被成功保住；`BWT` 评估每个旧任务的平均准确率提升量，代表智能体在遇到某任务之后获得的经验是否惠及了该任务。

**可塑性视角** —— 前向迁移：

```
FWT_t = (1/(t−1)) · Σ_{i=2..t} ( J_{i,i} − J̃_i )                              (18)
```

其中 `J̃_i` 是**没有任何经验**的 LLM 智能体的表现。

## AetherCode 关联

| 论文侧能力 | AetherCode 对应物 | 实现状态 | 依据与差距 |
|---|---|---|---|
| 工作记忆（短期上下文管理） | `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/WorkingMemoryBuffer.java` | ✅ 已实现 | 在 `MemoryLifecycle` 里构造，另被 `SharedContext`、`StreamingToolExecutor`、`WorkingMemoryTools` 与 CLI `Main` 引用；条目种类为 `TEXT` / `KEY_VALUE` / `REFERENCE` / `PLAN_STEP` / `EVIDENCE` / `TODO` |
| 情景记忆（长期经验与事件） | `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/ExperienceRecord.java` 与 `ExperienceStore.java` | ✅ 已实现 | `ExperienceRecord` 的构造点在 `LayeredMemoryStore` 与 `MemoryLifecycle`（均生产在跑）；`ExperienceStore` 由 `LayeredMemoryStore` 构造 |
| 语义记忆（外部知识库） | `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/LayeredMemoryStore.java` 与 `FileBackedMemory.java` | ✅ 已实现 | 项目级与用户级的事实条目由 `LayeredMemoryStore` 持有，`FileBackedMemory` 由它构造；`LayeredMemoryStore` 被 `DaemonRunner`、`AetherCodeMethods`、`MemoryMethods`、`AetherCodeEngine` 引用 |
| 参数化记忆（模型内部参数） | 无 | ❌ 没有 | AetherCode 不训练也不改动模型参数；这一类记忆在系统里不存在 |
| 记忆模块的四个类型划分 | `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/MemoryScope.java` | ⚠️ 部分实现 | 我们有 USER / PROJECT / SESSION / LOCAL / AUTO 五个**作用域**，划分的是「可见范围」，不是论文的「记忆性质」；语义与情景两类有对应物，参数化没有，工作记忆归在 `WorkingMemoryBuffer` 而不在 scope 里 |
| 感知模块（多模态输入） | `aethercode/aethercode-tools/src/main/java/org/aethercode/tools/vision/ImageUnderstandTool.java`、`AudioUnderstandTool.java`、`VideoUnderstandTool.java` | ❌ 没有 | 三个类都在，但全仓没有生产调用方，也没被 `StandardTools.all()` 注册；属「类存在但不在生产路径上」 |
| 感知模块（TypeScript 侧多模态） | `aethercode-memory/src/image-hash.ts` 与 `aethercode-memory/src/embedding/image-bytes-embedding.ts` | ✅ 已实现 | 图像哈希与图像字节嵌入都在记忆模块里，是生产在跑的 TS 侧多模态能力 |
| 锚定行动（把抽象落到具体动作） | `aethercode/aethercode-tools/src/main/java/org/aethercode/tools/StandardTools.java` | ✅ 已实现 | `StandardTools.all()` 被 `aethercode-sdk/.../AetherCodeEngine.java` 与 CLI `Main.java` 调用，工具池在生产在跑 |
| 检索行动（从语义/情景记忆检索） | `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/MemoryRecall.java` 与 `aethercode-memory/src/vec-store.ts` | ✅ 已实现 | Java 侧走词法打分 + 旁路 LLM 消歧，TS 侧走稠密向量检索 |
| 推理行动（多步决策） | `aethercode/aethercode-sdk/src/main/java/org/aethercode/sdk/PlanExecutor.java` 与 `DagPlan` | ✅ 已实现 | `PlanExecutor` 被 `CachedStepExecutor`、`PlanEvent`、`PlanStats` 引用；`DagPlan` 被 `GlobalPlan` 与 `PlanExecutor` 引用 |
| 缓解灾难性遗忘（回放 / 正则化 / 架构） | `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/ForgettingPolicy.java` | ⚠️ 部分实现 | 被 `DaemonRunner`、`MemoryLifecycle`、`LayeredMemoryStore`、`AetherCodeEngine` 引用，生产在跑；但它是 recency/frequency/utility 加权打分，不是论文说的回放、正则化或架构级手段 |
| 缓解灾难性遗忘（严格版） | `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/SelectiveForgettingPolicy.java` | ❌ 没有 | 类在（权重 0.4/0.3/0.3、阈值 0.2、带 `prune` 与 `topK`），但全仓没有生产调用方，只有它自己的单测 |
| 持续知识整合（语义记忆更新） | `aethercode-memory/src/evolution.ts` | ✅ 已实现 | TS 侧提供整合（相似条目合并成一行，源行标记 `consolidated_into`）与遗忘（按策略软删除，保留期后 vacuum 硬删）两套操作 |
| 持续知识图谱学习 | `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/GraphMemoryStore.java` | ❌ 没有 | 类在，但全仓没有生产调用方，也没有随知识更新而演化的机制 |
| 评估指标 AP / AIP / FGT / BWT / FWT | `aethercode-evals/` | ❌ 没有 | 全仓没有计算遗忘、后向迁移或平均增量表现的评测代码；现有能力测试是单点的功能测试，不是终身学习的连续序列评测 |
|  lifelong 的连续序列评测（先训后测、跨任务） | `aethercode/aethercode-evals/src/test/java/org/aethercode/evals/capability/memory/MemoryCapabilityTest.java` | ⚠️ 部分实现 | 有记忆能力的测试入口，但不组织成「任务序列 → 逐段评测 → 汇总 FGT/BWT」的流程 |
| 角色扮演（§6.3）与提示优化（§6.5） | `aethercode/aethercode-core/src/main/java/org/aethercode/core/skill/SkillRegistry.java` 的 `renderSystemPromptBlock` 与 `aethercode-prompts/` | ⚠️ 部分实现 | 技能块能进系统提示、提示有渲染管线；但没有「角色扮演」这一独立机制，也没有针对提示质量的在线优化回路 |
| 自我纠正（§6.4） | `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/selfcorrect/SelfCorrectionLoop.java` | ❌ 没有 | 类与 `LoopResult` 都在，但全仓唯一的构造调用在 `aethercode-evals` 的测试与 e2e 里，生产代码没有构造点 |
| 环境不重置的持续运行 | `aethercode/aethercode-cli/src/main/java/org/aethercode/cli/DaemonRunner.java` | ✅ 已实现 | 守护进程按周期跑记忆生命周期（回收、抽取、审计），跨轮次保留记忆；`DaemonRunner` 是生产入口 |

## 兼容实现候选

| 类 | 用途 | 大致位置 |
|---|---|---|
| `ContinualEvalHarness` | 把 AP / AIP / FGT / BWT / FWT 五个指标落成可复算的评测流水线，输入是「任务序列 + 逐段评测记录」 | `aethercode-evals` |
| `MemoryKindTaxonomy` | 把记忆条目按「工作 / 情景 / 语义 / 参数化」的性质分类，而不是只按可见范围分 scope | `aethercode-memory` |
| `ReplayBuffer` | 回放式抗遗忘：保留少量代表性旧样本，在新知识写入时一并复习 | `aethercode-memory` |
| `PerceptionToolRegistry` | 把视觉／音频／视频理解工具接进生产工具池，并给感知结果加记忆，使智能体能回忆此前见过的模态 | `aethercode-tools` |
| `CrossModalMemory` | 跨模态记忆：把感知到的图像／页面结构编码后存入记忆，供后续推理引用 | `aethercode-memory` |

## 教训

- **先定「记忆的性质」，再定「记忆的可见范围」。** 论文的记忆四分法按**性质**划分（工作／情景／语义／参数化），我们的 `MemoryScope` 按**可见范围**划分（USER／PROJECT／SESSION／LOCAL）。两者是正交的两维：同一个项目记忆条目可以是情景的（一次故障的经过），也可以是语义的（一条配置事实）。只按 scope 分，语义与情景在存储层就分不开。
- **参数化记忆这条线我们整条都没有。** 论文把「参数化记忆」列为四类之一，并对应到持续指令微调、持续知识编辑、持续对齐三条路线。我们不改模型参数，所以这一类天然缺席——这不一定是缺陷，但引用这篇综述谈「记忆」时必须说清覆盖的是哪三类。
- **评估指标这块是最大的缺口。** 论文给了五个可以直接抄的公式（式 14–18）。我们目前没有任何地方计算 FGT 与 BWT，意味着「我们的记忆系统到底有没有让旧任务变差」这个问题**在数据上无法回答**——只能靠个案观察。
- **「旧知识感知」是感知模块里最容易被漏掉的一半。** 论文 §5 专门分出「旧知识感知」，对应正则化式与回放式两条抗遗忘路径。多模态输入做得再好，如果旧模态的知识在适应中被冲掉，整体仍然是退步的。
- **连续序列评测比单点能力测试更接近问题本身。** 论文强调「在任务序列上逐段评测」才能看出遗忘与迁移；我们的能力测试是一次性验证功能在不在，两者回答的是不同问题，不能互相替代。
- **路线图的价值在「结构」不在「结论」。** 这篇综述没有新实验，它的贡献是把一个模糊领域切成 16 节、三个模块、四类记忆、三类行动与七组研究问题。引用它时应当引用这个结构，而不是引出一个并不存在的实验结论。
