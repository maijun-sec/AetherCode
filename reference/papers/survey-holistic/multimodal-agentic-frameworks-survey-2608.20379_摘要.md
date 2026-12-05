# 2608.20379 A Survey on Foundations and Frontiers of Multimodal Agentic Frameworks: Techniques and Applications

**作者**: Neel Mokaria（核心贡献者）、Rishie Raj（核心贡献者）、Dheeraj Baiju（核心贡献者）、Xiaoqian Shen、Shraman Pramanick、Kevin Qinghong Lin、Arda Senocak、Mike Zheng Shou、Philip Torr、Mohamed Elhoseiny、Yapeng Tian、Ruohan Gao、Salman Khan、Sayan Nag、Sanjoy Chowdhury（核心指导者）、Dinesh Manocha

**机构**: University of Maryland, College Park / IISc Bangalore / KAUST / Johns Hopkins University / University of Oxford / Ulsan National Institute of Science and Technology / National University of Singapore / University of Texas at Dallas / MBZUAI / University of Toronto

**日期**: PDF 首页无日期；文件名所示编号 2608.20379 对应的月份为 2026 年 8 月

**PDF**: 4,517,888 字节 · 60 页 · 无版本号可读（首页无 arXiv 水印，正文也无期刊或会议抬头自述）

**评审状态**: PDF 未标注评审状态。文档为 60 页会议论文版式（双栏、页眉含章节名与页码），但没有任何自述性的录用或投稿说明，因此只能记为「PDF 未标注评审状态」。

## 问题

基于 LLM 的智能体综述已经不少，但**多模态在塑造主体性中的角色**在近年没有被系统性地检视。论文指出当代综述的两条共同局限：(i) 大多数只讨论基于 LLM 的智能体化框架；(ii) 没有一篇讨论多模态在智能体化框架中的演化，以及它如何影响架构。现有综述要么狭窄地聚焦具身 AI、网页智能体、工具编排等特定领域，要么把多模态当作边缘特性而非核心组织原则。

更缺的是一种统一分析，能把模态融合策略、记忆机制这类**基础架构选择**，与效率—能力权衡、安全脆弱性、评估方法这类**实际考量**连起来。

论文的核心问题因此是：**多模态如何改造智能体化框架的整个架构栈**——从感知与推理，到记忆与行动。

## 核心机制

论文以**多模态**为主轴，把智能体化框架拆成「编排器 + 感知 + 行动」三大组件（Figure 1），再加一组模态说明。

**第 2 章 智能体化框架的基础**

- 2.1 编排器：承担推理、规划、记忆管理三项核心功能，分别对应人类认知中的执行控制、目标分层分解与三分记忆结构。2.1.1 推理（上下文学习、思维链、零样本「一步步思考」、自洽采样）；2.1.2 规划（把高层任务分解为低层子任务并与观测交织推进）；2.1.3 记忆（情景记忆、确定性外部数据库、强化—遗忘原则、交互式记忆、RAG 与层级式多模态记忆检索）。
- 2.2 感知：从**委派感知**（纯文本 LLM 调用 CLIP/SAM/Whisper 等工具，转成字幕、边界框、转写文本）→ **晚期融合**（模态专用编码器 + 投影层，融合进 LLM 嵌入空间）→ **原生多模态处理**（基础模型自身直接处理多模态输入）三阶段演化。
- 2.3 行动：工具/API 调用、代码生成、网页/UI 导航与机器人操作。
- 2.4 模态：文本、图像、视频、音频各自的方法与代表系统。

**第 3 章 分类法**：以模态为中心的分类法，把架构选择与智能体能力挂钩。

- 3.1 感知策略三分类（委派 / 晚期融合 / 早期融合），3.1.1–3.1.3 逐一展开。
- 3.2 推理与规划三分类（基于语言 / 视觉锚定 / 跨模态），3.2.1–3.2.3 展开。
- 3.3 记忆架构四子类（模态特定 / 统一记忆 / 时序上下文管理 / 带宽管理），3.3.1–3.3.4 展开。
- 3.4 行动空间三分类（语言驱动 / 视觉锚定 / 具身多模态），3.4.1–3.4.3 展开。
- 3.5 评估方法学：把评估方式归为五类。

**第 4 章 应用**：覆盖**五个**应用方向——4.1 纯文本应用（问答与自我纠正、多智能体协作与软件开发、通用工具与 API 调用）、4.2 机器人与物理具身、4.3 GUI 与网页导航、4.4 多媒体内容生成与编辑、4.5 长视频理解与检索。每个方向用一张框架表（表 2–5）按委派融合、晚期融合、早期融合（含基于 API 的框架）三组列出模型主干、工具/API、训练策略与融合策略。

**第 5–9 章**分别是性能分析、效率、可扩展性、延迟、可靠性，每章按同样四个应用领域分小节；**第 10 章**列七项局限；**第 11 章**给五条未来方向；**第 12 章**为结论。

## 实验

论文是综述，没有自建实验；量化产出是**跨框架基准对比**（表 6–8）与**工程指标**（延迟、吞吐、内存、训练成本）。

**评估方法学的总体分布（3.5 节）**：LLM-as-a-Judge 评估只占所调研框架的约 **5%**，且完全局限于 GUI 与网页导航领域；机器人与物理具身领域的所有代表性框架都只用任务完成度或成功率，没有 LLM 评审；长视频理解智能体统一采用确定性评估；多媒体生成只有部分框架使用人工评估。WebVoyager 引入自动评估协议，用 GPT-4V 评估任务轨迹，报告与人工评审者**85.3%** 的一致率。

**机器人与物理具身（5.1 节，表 6）**

- SayCan 通过可供性评分为 LLM 输出提供锚定，取得 **84% 规划成功率与 74% 执行成功率**。
- PaLM-E 把连续传感嵌入注入 **5620 亿参数**的语言模型。
- RT-2 把机器人动作与视觉—语言 token 一起词元化，在新颖物体任务上取得 **62%**，而 RT-1 为 **32%**——复算：62 − 32 = **30 个百分点**；在 Language Table 仿真上达到 **90%**。
- OpenVLA 在 **97 万条**机器人演示上训练，**70 亿参数**，在 **29 项**评估任务上的绝对成功率比 **550 亿参数**的 RT-2-X 高 **16.5%**，并超过 Diffusion Policy **20.4%**。
- Octo 在 **80 万条**轨迹上训练，跨本体迁移。
- π0 以 **30 亿参数**主干达到 **50 Hz** 控制频率；π0.5 用异构联合训练执行 **10 到 15 分钟**的操作序列。

表 6（基准 × 框架）原样抄录：

| 基准 | Octo（93M）由 OpenVLA 报告 | Octo（93M）由 Octo 报告 | RT-2-X（55B） | OpenVLA（7B） | π0.5（3B） |
|---|---|---|---|---|---|
| Google Robot | 26.7% | ∼80% | 78.3% | 85.0% | - |
| BridgeData V2 WidowX | 20% | ∼50% | 50.6% | 70.6% | - |
| LIBERO Simulation | 75.1% | - | - | 76.5% | 96.8% |

论文特别提示：Octo 的分数随来源不同差异显著（26.7% 与 ∼80% 之差），引用时必须带来源。

**GUI 与网页导航（5.2 节，表 7）**

- WebGPT 在 ELI5 问答上取得相对人类示范者 **56%** 的偏好、相对 Reddit 最高票回答 **69%** 的偏好。
- CogAgent 处理 **1120×1120** 分辨率图像。
- WebArena 上基于 GPT-4 的智能体成功率为 **14.41%**，人类表现为 **78.24%**——复算：78.24 − 14.41 = **63.83 个百分点**。
- VisualWebArena 上采用 Set-of-Marks 表示的 GPT-4V 成功率为 **16.4%**，人类表现为 **88.7%**——复算：88.7 − 16.4 = **72.3 个百分点**；论文把这一类差距概括为持续的 **60–70 个百分点**。
- UI-TARS-2 达到 OSWorld 上 **47.5%**、Online-Mind2Web 上 **88.2%**；Agent S2 在 OSWorld 50 步评估上 **34.5%**，相对单体基线提升 **32.7%**（相对提升，复算：34.5 / (1 − 0.327) ≈ 51.3% 的单体基线）。
- OpenCUA 提供跨操作系统 **22,600 个任务**的数据集，**OpenCUA-72B 在 OSWorld-Verified 上 45.0%**。
- GUI-Genesis 用可验证的代码原生奖励合成轻量环境，相对在真实应用上训练把环境延迟降低 **10 倍**、每个 epoch 的训练成本降低超过 **28,000 美元**。

表 7 原样抄录：

| 基准 | GPT-4 基线 | WebAgent | AutoWebGLM | CogAgent | SeeClick |
|---|---|---|---|---|---|
| Mind2Web | 30.9% | 46.7% | 59.5% | 58.2% | 20.9% |
| MiniWob++ | 32.1% | 85.6% | 89.3% | - | 67.0% |
| AITW | 50.54% | - | - | 76.88% | 66.4% |
| ScreenSpot | 16.2% | - | - | 47.4% | 53.4% |

**长视频理解（5.3 节，表 8）**

- LLoVi 的两阶段分解在 EgoSchema 上取得 **52.2%**，比此前尝试完整视频编码的方法高 **18.1 个百分点**。
- VideoAgent 在 LLM 编排循环中做基于 CLIP 的检索，EgoSchema 上 **54.1%**，平均只处理 **8.4 帧**，相对稠密采样取得 **2–30 倍**效率增益。
- VideoMind 的 Chain-of-LoRA 设计让 **2B 参数**模型超过 **78B 参数**的替代方案——规模相差 **39 倍**。
- VLog 通过生成式检索把时序搜索复杂度从线性降到对数，取得 **10–20 倍**加速；**124M 参数**模型匹敌 **LLaMA-2-7B**（大 **56 倍**）。
- VideoAgent 处理的帧数比稠密采样少 **20 倍**；DVD 在 LVBench 上达到 **74.2%**；VideoDeepResearch 在 MLVU 上比先前最优高 **9.6%**，并胜过 GPT-4o 与 Gemini 1.5 Pro。

表 8 原样抄录：

| 基准 | DoraemonGPT | VLog | LLoVi | VideoAgent |
|---|---|---|---|---|
| EgoSchema | - | 43.1% | 52.2% | 54.1% |
| NExT-QA | 55.7% | - | 73.8% | 71.3% |

复算与一处不一致：论文正文写「相对 LLoVi 提升 **3.8 个百分点**」，但表 8 中 VideoAgent 为 54.1%、LLoVi 为 52.2%，差值为 54.1 − 52.2 = **1.9 个百分点**。此处论文正文与自身表格不一致，引用时应以表 8 的数字为准并注明这一差异。

**多媒体内容生成与编辑（5.4 节）**：GenArtist 用 GPT-4V 感知生成图像并通过规划树做自我纠正，相对 DALL-E 3 在 T2I-CompBench 上的**空间关系准确率提升 20% 以上**，其中另有 **7–10%** 可归因于相对简单链式方法所采用的层级规划树。

**效率指标（第 6 章）**

- 机器人：RT-2 的 550 亿参数模型需多 TPU 云推理才能达到 **1–3 Hz**，较小 5B 变体约 **5 Hz**；OpenVLA 用 70 亿主干加 4 位量化在单块消费级 GPU 上达到约 **6 Hz**；Octo 提供 **2700 万与 9300 万**参数检查点；GPTArm 任务执行时间平均 **33–110 秒**；EMMA 推理速度约 **3 Hz**；π0 最高 **50 Hz**。
- GUI：WebGPT 每次查询约 **52 秒**（175B 模型）；WebGLM 平均约 **5.36 秒**（近 **10 倍**更快）；AutoDroid 把 token 数减少近一半；AutoDroid 的合并与快捷方式把推理延迟降低 **21.3%**；CogAgent 的交叉注意力让计算成本降约 **25 倍**；WebGLM 用并行异步爬取把网页检索从约 **2 分钟**降到 **5 秒**。
- 延迟（第 8 章）：GPTArm 的自适应反馈频率使推理延迟降约 **50%**，代价是复杂任务成功率降约 **9%**；EMMA 跳过思维链生成使推理延迟改善 **67%**；OpenVLA 用 4 位量化在单块 NVIDIA A5000 上约 **3 Hz**。
- 长视频：Video-MME 显示即便强大的商用 MLLM 也只达约 **75%** 准确率；Gemini 1.5 的长上下文检索在至少 **1000 万** token 上仍 **>99%**，带来 **26–75%** 的真实世界时间节省；GPT-4o 音频响应延迟约 **232 毫秒**，服务成本比 GPT-4 Turbo 低约 **50%**；VideoLLM-online 在单块 GPU 上超过 **10 FPS**；VideoLLM-MoD 节省约 **42%** 时间与 **30%** 内存。

**可扩展性指标（第 7 章）**：OpenVLA 预训练耗费 **21,500 A100 小时**；Magma 使用约 **3900 万**条精选样本；CogAgent 在 LAION-2B、COYO-700M 上预训练 **60,000 次**迭代；CogAgent-18B 与 GUI-Owl-7B 在 GUI 任务上优于大得多的通用模型。

**图表规模**：Figure 1–4 与 Table 1–8。

## AetherCode 关联

| 论文侧能力 | AetherCode 对应物 | 实现状态 | 依据与差距 |
|---|---|---|---|
| 编排器的推理与提示渲染（2.1.1） | `aethercode/aethercode-core/src/main/java/org/aethercode/core/engine/TurnPromptRenderer.java` 的 `TurnPromptRenderer` | ⚠️ 部分实现 | 类存在，但主代码中 `new TurnPromptRenderer` 为 0 处，未找到生产调用方 |
| 编排器的规划（2.1.2） | `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/planner/CentralPlanner.java` 的 `CentralPlanner` | ⚠️ 部分实现 | 类存在，但 `new CentralPlanner` 仅出现在其自身的 Builder，未找到生产调用方 |
| 编排器的记忆（2.1.3） | `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/WorkingMemoryBuffer.java` 的 `WorkingMemoryBuffer` | ✅ 已实现 | 生产在跑：`new WorkingMemoryBuffer` 出现在 `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/MemoryLifecycle.java`，而 `MemoryLifecycle` 由 `aethercode/aethercode-cli/src/main/java/org/aethercode/cli/DaemonRunner.java` 构造并装进引擎 |
| 语言驱动的行动——工具/API 调用（3.4.1） | `aethercode/aethercode-mcp/src/main/java/org/aethercode/mcp/McpManager.java` 的 `McpManager` | ✅ 已实现 | 生产在跑：`new McpManager` 出现在 `aethercode/aethercode-cli/src/main/java/org/aethercode/cli/Main.java` |
| 代码驱动的行动——脚本执行（3.4.1） | `aethercode/aethercode-tools/src/main/java/org/aethercode/tools/task/AgentTool.java` 的 `AgentTool` | ⚠️ 部分实现 | 类存在，但主代码中 `new AgentTool` 为 0 处，未找到生产调用方；该类当前承担的是子智能体派生职责 |
| 委派感知（2.2、3.1.1，工具读取模态并转成自然语言） | `aethercode/aethercode-mcp/src/main/java/org/aethercode/mcp/McpManager.java` 的 `McpManager` | ✅ 已实现 | 生产在跑：`new McpManager` 出现在 `aethercode/aethercode-cli/src/main/java/org/aethercode/cli/Main.java`；论文所指的委派感知即「工具调用把非文本信息转成文本」 |
| 晚期融合式记忆检索（3.3.2 统一记忆中的检索一侧） | `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/bandit/RetrievalBandit.java` 的 `RetrievalBandit` | ⚠️ 部分实现 | 类存在，但主代码中 `new RetrievalBandit` 为 0 处，未找到生产调用方 |
| 视觉锚定的行动——GUI 元素定位（3.4.2） | 无对应类 | ❌ 没有 | 全仓没有截图解析、坐标预测或 Set-of-Marks 叠加的实现 |
| 多模态感知（2.2 的晚期融合与早期融合、4.4 的图像生成与编辑） | 无对应类 | ❌ 没有 | 全仓没有图像、音频或视频的编码器、投影层或原生多模态主干 |
| 具身多模态行动（3.4.3） | 无对应类 | ❌ 没有 | 全仓没有电机指令、关节速度或夹爪位姿这类连续值输出通路 |
| 跨模态推理（3.2.3） | 无对应类 | ❌ 没有 | 全仓没有把多种模态绑定到统一嵌入空间的实现 |
| TypeScript 侧 | `aethercode-tui/src/components/McpReconnect.tsx` 与 `components/McpViewer.tsx` | ❌ 没有 | `aethercode-tui/src` 中 `multimodal`、`perception` 命中 0 次，无多模态相关前端实现 |

## 兼容实现候选

| 候选类 | 用途 | 落点 |
|---|---|---|
| `DelegatedPerceptionTool` | 把委派感知做成标准工具契约：读取模态并返回自然语言描述 + 结构化元数据 | `aethercode-mcp` 的 `org.aethercode.mcp` 包 |
| `ModalityEmbeddingProjector` | 模态专用编码器 + 可训练投影层，把图像/音频/视频映射进 LLM 嵌入空间（晚期融合） | `aethercode-core` 的 `org.aethercode.core.engine` 包 |
| `SetOfMarksOverlay` | 在截图上叠加编号标记与边界框，为视觉锚定行动提供坐标候选 | `aethercode-code` 的 `org.aethercode.code.integrations` 包 |
| `ModalityBudgetPlanner` | 按模态带宽与延迟预算分配检索与推理预算，对应 3.3.4 带宽管理 | `aethercode-orchestration` 的 `org.aethercode.orchestration.perf` 包 |
| `UnifiedMultimodalMemory` | 把分散在各模态的记忆投影到统一嵌入空间，支持跨模态检索 | `aethercode-memory` 的 `org.aethercode.memory` 包 |
| `FusionStrategyBenchmark` | 在委派/晚期/早期三种融合策略之间做可复现的对比评测 | `aethercode-evals` |

## 教训

- **融合策略的取舍可以量化，不要凭直觉。** 论文在四个领域各给出可复算的对照：机器人领域 7B 的 OpenVLA 比 55B 的 RT-2-X 高 16.5% 绝对成功率（架构整合 > 参数规模）；视频领域 2B 的 VideoMind 超过 78B（39 倍规模差）、124M 的 VLog 匹敌 7B（56 倍）；内容生成领域 GenArtist 相对 DALL-E 3 提升 20% 以上，其中 7–10% 单独来自层级规划树。选型时应先问「融合层级带来多少」，再问「模型换多大」。
- **「用工具读模态」和「原生多模态」不是同一档能力，但都能起步。** 委派感知把模态信息转成自然语言交给 LLM，工程成本极低；代价是空间与时序细节的永久损失。论文在 GUI 方向给出的结论是：原生多模态虽免去领域训练，却仍因空间锚定弱点而需要视觉标记叠加与显式自我反思作为辅助流水线——这恰好说明了委派与原生之间是互补关系而非替代关系。
- **效率账要按「每步时间」算，不能只看单次调用。** 论文对 GUI 方向的结论很直接：原生多模态智能体免训练但延迟高、token 成本高，微调模型（GUI-Owl、CogAgent）在实际部署上反而更优。GPTArm 的数据给出了取舍的量级——延迟降约 50%，代价是复杂任务成功率降约 9%。
- **可扩展性的瓶颈通常在训练侧，不在调用侧。** OpenVLA 的 21,500 A100 小时、CogAgent 的 60,000 次迭代说明「微调路线」的前期成本量级；而委派路线把成本转移到每次调用的 token 费用上。两者的取舍点决定了产品形态。
- **上下文窗口解决的是输入瓶颈，不是推理瓶颈。** 这是论文对长视频方向最凝练的一条判断：即便有百万 token 的窗口，仍需要外部的智能体式结构显式跟踪状态与因果。对应到工程实践，就是「加窗口」和「加结构」是两种不同的投入，不能互相替代。
- **PDF 内部的数字也要复算。** 本文正文称 VideoAgent 相对 LLoVi 提升 3.8 个百分点，而表 8 的 54.1% 与 52.2% 之差为 1.9 个百分点；表 6 中 Octo 的分数随来源不同从 26.7% 到 ∼80%，引用时必须带来源。综述类论文的结论句与表格之间也可能不一致。
- **外部标识与文档内可核实信息要分开。** 该 PDF 首页无 arXiv 水印、无期刊或会议抬头，版本号与评审状态都无从从文档内部读出；文件名所示编号只能当外部标识，不能写成「v1」或「已被某会议录用」。
