# 10.1007/s11831-026-10675-8 A Holistic Review of Agentic AI Frameworks, Applications, and Research Trajectories

**作者**: Pejman Peykani、Sanly Ghanidel、Iman Javadi-Sisi、Vaclav Snášel、Seyedali Mirjalili

**机构**: Khatam University（德黑兰）/ 伊斯兰阿扎德大学德黑兰科学与研究分校 / VSB-Technical University of Ostrava（捷克俄斯特拉发）/ Torrens University Australia（布里斯班）/ Óbuda University（布达佩斯）

**日期**: 2026（期刊版；收稿 2025-11-15，修订 2026-05-19，录用 2026-05-26）

**PDF**: 4,388,603 字节 · 35 页 · 期刊排版版（无 arXiv 水印，首页标注 Received / Revised / Accepted 三行日期）

**评审状态**: 已通过同行评审并录用的期刊论文，刊于 Springer 的 *Archives of Computational Methods in Engineering*，DOI `10.1007/s11831-026-10675-8`，PDF 首页明确标注 Accepted 26 May 2026。

## 问题

智能体化 AI（Agentic AI）已被大量综述覆盖，但存在四类具体空白：

- **缺少统一框架**：已有综述多提出架构分类法，却没有把核心架构组件（感知、角色指定、分层记忆、规划与推理、行动与工具使用、在线学习）、支撑基础设施与评估方法论整合到一处统一处理。
- **概念边界模糊**：文献中 Agentic AI、AI Agents、Generative AI 与经典多智能体系统的界线经常被混淆；这种术语含混在近期工作里被称为「概念回溯」（conceptual retrofitting），它阻碍了标准化评估协议与基准的形成。
- **评估方法论碎片化**：多数现有综述要么只看最终任务准确率，要么只看孤立的能力维度，缺少把客观指标、主观评估、过程级评估与长程交互基准整合起来的视角。
- **基础设施被忽视**：以架构为中心的综述经常忽略状态管理、编排、ModelOps、token 成本控制与工具安全——而这些对智能体系统的真实部署至关重要；近期行业报告也确认，常规的云与安全模型并不适配智能体工作负载。

论文的解法是给出一份**同时统一架构、基础设施与评估三个维度**的结构化综述。

## 核心机制

**第 2 章 概念与边界**：区分生成式 AI 与经典智能体（记忆、目标设定、环境行动能力三处根本差异），刻画从生成式 AI → 生成式智能体 → 智能体化 AI 的三阶段演进，给出智能体化 AI 的**四大核心特征**——多步推理、持久记忆、工具使用、主动交互——并用表 1 对照 AI 智能体与智能体化 AI 在架构、任务、记忆、自主性、协作、工具与应用上的差别。

**第 3 章 架构框架**：提出**六大核心组件**构成的架构，并在 Figure 4 的纵向流程中依次展开——感知（文本与多模态）、角色、记忆、规划/搜索/反思、行动与工具使用或创建、在线学习与自我改进。论文明确说明 Figure 4 除这六个组件外还包含**两层**：反馈环与基础设施层；第 3.6 节交代反馈环，第 5 章交代基础设施层，合起来才是完整的统一架构。全文用一个贯穿的例子——**科学报告助手**——把每个组件落到具体系统：它读完并总结新论文、抽取并组织相关数据与图表、管理文献引用，最终产出完整准确的报告；论文随后每一节都会说明科学报告助手如何用到该组件、它在提升系统效率与可靠性中扮演什么角色。

- 3.2 角色：静态角色、对齐架构（HADA）、动态角色发现（R3DM）、自演化角色（MorphAgent）四条路线。
- 3.3 记忆：类型学（参数记忆、情景/瞬态记忆、检索式记忆、层次化记忆、混合记忆）与记忆管理策略（存储、摘要、删除、重索引、敏感数据清除）。
- 3.5 行动与工具使用：ReAct、Toolformer、WebGPT、GUI 智能体、SWE-agent、Voyager 等方案，并给出工具安全约束。

**第 4 章 评估**：分客观指标（任务完成率、规划准确性、执行时间、资源消耗）与主观指标（结果清晰性、相关性、连贯性、用户体验），再评功能性、交互式与长时程基准（WorkArena++、WebArena、FieldWorkArena、OSWorld、OdysseyBench、HeroBench、TeamCraft），并对基准方法论做批判性分析。

**第 5 章 基础设施**：状态与可扩展记忆管理（活动/中期/长期三层记忆结构与多智能体状态同步）、编排与 ModelOps（按任务难度选模型的决策树、LangSmith 与 Arize AI 等 ModelOps 工具、动态 token 预算策略）、工具安全与沙箱化（TRiSM 框架、DRIFT、最小特权原则、威胁模型）。

**第 6 章 应用**：十个跨领域方向——科学发现与研究、教育与学习、医疗、电子商务与推荐系统、客户服务与支持、金融服务、供应链管理、网络安全、自动驾驶、机器人与具身系统。

**第 7 章 挑战**：涌现与不可预测行为、可扩展性与调试与可解释性、安全风险与对抗性攻击、伦理挑战与公平与价值对齐、法律责任与问责、资源消耗与环境冲击。

**第 8 章 未来工作**：按短期（1–2 年）、中期（3–5 年）、长期（5 年以上）三个尺度给出路线图，表 4 汇总。

## 实验

论文是综述，没有自建实验；实验性产出是**基准批判与量化结论**。可核对的数字如下：

- **WebArena 的人机差距**：在最新的 WebArena 论文中，人类表现约为 **78%**，而最好的基于 GPT-4 的智能体约为 **14%**。复算：78 − 14 = 64 个百分点。
- **OSWorld 的系统性低估**：一项研究表明 OSWorld 依赖过时的网站版本与已废弃的 CSS 选择器，因而存在系统性评估错误，**28% 的智能体表现被低估**——智能体可能正确完成了任务，却因网站结构变化而被评估器记为失败。
- **GUI 基准的视觉条件单一**：论文引用 Chen 等人关于 GUI 智能体基准的研究指出，多数数据集（包括 OSWorld）建立在静态虚拟机上，配置固定（默认主题、单一语言、特定分辨率）；而在真实场景中，智能体表现会因颜色主题、窗口大小或系统语言的变化而**波动达十倍**（up to tenfold）。论文由此指出：OSWorld 上的成功不一定等于能在真实用户个性化配置的电脑上有效操作。
- **OdysseyBench 的规模**：覆盖 Word、Excel、PDF、邮件与日历软件中的长时长工作流，共 **602 个任务**，分两部分——300 个真实任务与 302 个困难复合任务；初步结果显示，即便顶级模型在多应用协调与记忆管理上仍面临挑战。
- **OSWorld 的任务量**：相关文献中 OSWorld 提供 **369 个任务**。
- **Med-Flamingo 的医疗多模态增益**：Med-Flamingo 是一个具备上下文学习能力的多模态基础模型，在视觉—文本医疗数据上重训；它在标准基准的生成式视觉问答上取得显著增益，并配套发布了把患者病历与图像结合的新数据集 **Visual USMLE 618**；人类医师评估报告相对基线**最高 20% 的提升**，且能生成与图像中目标对象一致的推理。论文同时强调该研究明确指出错误与幻觉风险，需要临床谨慎。

**长期规划基准的现状**：HeroBench 在虚拟 RPG 风格世界中以成功率与进度分衡量长程规划；对包括 GPT-5 系列在内的高级模型的早期评测仍显示分层规划上存在明显差距。Minecraft 平台（MINDCraft、TeamCraft）被用于评估多步规划。

**图表规模**：全文 9 张图（Figure 1–9）与 4 张表（Table 1–4）。

**未来工作路线图的三档优先级**：短期把持久记忆与层次化记忆框架、过程导向基准与提示注入防御、沙箱化与智能体认证列为最高优先级；中期聚焦多步推理与反思同小语言模型的集成、可扩展多智能体架构与形式化威胁模型、透明度和审计；长期展望自主智能体在科学发现与材料/药物设计中的完全自主系统，以及能源可持续性与价值对齐议题。

## AetherCode 关联

| 论文侧能力 | AetherCode 对应物 | 实现状态 | 依据与差距 |
|---|---|---|---|
| 角色指定与能力描述（3.2） | `aethercode/aethercode-a2a/src/main/java/org/aethercode/a2a/schema/AgentCard.java` 的 `AgentCard`，以及 `aethercode/aethercode-tools/src/main/java/org/aethercode/tools/task/SubagentRegistry.java` 的 `SubagentRegistry` | ✅ 已实现 | 生产在跑：`new AgentCard` 出现在 `aethercode/aethercode-a2a/src/main/java/org/aethercode/a2a/Main.java` 与同模块的 `AgentCardMapper.java`；`SubagentRegistry.instance()` 出现在 `aethercode/aethercode-protocol/src/main/java/org/aethercode/protocol/methods/AetherCodeMethods.java` 与同模块的 `AgentTool` |
| 持久记忆与分层记忆（3.3、5.1） | `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/WorkingMemoryBuffer.java` 的 `WorkingMemoryBuffer` | ✅ 已实现 | 生产在跑：`new WorkingMemoryBuffer` 出现在 `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/MemoryLifecycle.java`，而 `MemoryLifecycle` 由 `aethercode/aethercode-cli/src/main/java/org/aethercode/cli/DaemonRunner.java` 构造并装进引擎 |
| 按偏好条件检索记忆（3.3 的 RAG 式记忆） | `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/bandit/RetrievalBandit.java` 的 `RetrievalBandit` | ⚠️ 部分实现 | 类存在，但主代码中 `new RetrievalBandit` 为 0 处，未找到生产调用方 |
| 规划与反思（3.4） | `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/planner/CentralPlanner.java` 的 `CentralPlanner` | ⚠️ 部分实现 | 类存在，但 `new CentralPlanner` 仅出现在其自身的 Builder，未找到生产调用方 |
| 自我纠正与失败反思（3.4） | `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/selfcorrect/SelfCorrectionLoop.java` 的 `SelfCorrectionLoop` | ⚠️ 部分实现 | 类存在，但主代码中 `new SelfCorrectionLoop` 为 0 处，未找到生产调用方 |
| 行动与工具使用（3.5） | `aethercode/aethercode-mcp/src/main/java/org/aethercode/mcp/McpManager.java` 的 `McpManager` | ✅ 已实现 | 生产在跑：`new McpManager` 出现在 `aethercode/aethercode-cli/src/main/java/org/aethercode/cli/Main.java` |
| 工具创建（3.5 的「使用或创建」中的创建一侧） | 无对应类 | ❌ 没有 | 全仓没有让智能体在运行时自动构造并注册新工具的机制 |
| 在线学习与自我改进（3.6） | 无对应类 | ❌ 没有 | 全仓没有从交互反馈中在线更新策略或权重的路径；`aethercode-deepagents` 的自我改进模块不属于生产编排路径 |
| 感知的多模态一侧（3.1） | 无对应类 | ❌ 没有 | 全仓没有图像、音频或视频输入的感知通路 |
| 过程级评估与留痕（4.1） | `aethercode/aethercode-core/src/main/java/org/aethercode/core/eval/TraceRecorder.java` 的 `TraceRecorder` 与同目录的 `AgentRunner` | ✅ 已实现 | 生产在跑：`new TraceRecorder` 出现在 `aethercode/aethercode-core/src/main/java/org/aethercode/core/eval/AgentRunner.java` |
| 状态管理（5.1） | `aethercode/aethercode-protocol/src/main/java/org/aethercode/protocol/server/JsonRpcDispatcher.java` 的 `JsonRpcDispatcher` 与同包的 `JsonRpcServer` | ✅ 已实现 | 生产在跑：`new JsonRpcDispatcher` 出现在 `aethercode/aethercode-protocol/src/main/java/org/aethercode/protocol/server/JsonRpcServer.java` |
| 编排（5.2） | `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/multiagent/MultiAgentOrchestrator.java` 的 `MultiAgentOrchestrator` | ⚠️ 部分实现 | 类存在，但 `new MultiAgentOrchestrator` 只出现在 `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/runtime/AgentRuntime.java` 的 `runEnsemble` 内部；`AgentRuntime` 只能由自身 Builder 构建，唯一接收它的生产类 `aethercode-evals` 的 `DeepAgentsSystem` 通过 setter 注入，而生产代码中无人调用该 setter，因此整条 ensemble 路径不可从守护进程触达 |
| 多智能体候选生成与先到者胜出聚合 | `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/multiagent/FirstToAheadByKVoting.java` 的 `FirstToAheadByKVoting` | ✅ 已实现 | 生产在跑：`new FirstToAheadByKVoting` 出现在 `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/papercompat/PaperCompatRpc.java`，该 RPC 类由 `aethercode/aethercode-cli/src/main/java/org/aethercode/cli/DaemonRunner.java` 构造 |
| ModelOps 与 token 成本（5.2） | `aethercode/aethercode-core/src/main/java/org/aethercode/core/cost/CostTracker.java` 的 `CostTracker`、`CostBudget`、`CostAttribution` | ✅ 已实现 | 生产在跑：`new CostTracker` 出现在 `aethercode/aethercode-sdk/src/main/java/org/aethercode/sdk/AetherCodeEngine.java`，`CostBudget` 与 `CostAttribution` 在同包内消费该跟踪器 |
| 工具安全与沙箱化（5.3） | `aethercode/aethercode-code/src/main/java/org/aethercode/code/integrations/SandboxRegistry.java` 的 `SandboxRegistry` 与 `SandboxFactory` | ⚠️ 部分实现 | 类存在，但主代码中 `new SandboxRegistry` 与 `new SandboxFactory` 均为 0 处，未找到生产调用方 |
| 最小特权与权限策略（5.3、7.5） | `aethercode/aethercode-core/src/main/java/org/aethercode/core/engine/PermissionPolicy.java` 的 `PermissionPolicy` | ✅ 已实现 | 生产在跑：`new PermissionPolicy` 出现在 `aethercode/aethercode-core/src/main/java/org/aethercode/core/eval/AgentRunner.java` |
| 涌现行为与异常智能体检测（7.1） | `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/security/ByzantineDetector.java` 的 `ByzantineDetector`，以及 `verifier/RedFlagDetector.java` 的 `RedFlagDetector` | ✅ 已实现 | 生产在跑：`new ByzantineDetector` 与 `new RedFlagDetector` 出现在 `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/papercompat/PaperCompatRpc.java` |
| 对抗性攻击与提示注入防护（7.3） | `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/security/LfmSafetyChecker.java` 的 `LfmSafetyChecker` | ⚠️ 部分实现 | 类存在，但主代码中 `new LfmSafetyChecker` 为 0 处，未找到生产调用方 |
| 资源消耗计量（7.6） | `aethercode/aethercode-core/src/main/java/org/aethercode/core/cost/CostTracker.java` 的 `CostTracker` | ⚠️ 部分实现 | 生产在跑，但只覆盖 token 与美元成本，没有能耗或环境影响维度的计量 |
| 法律责任与问责（7.5） | 无对应类 | ❌ 没有 | 全仓没有把决策留痕映射到责任认定的机制 |
| TypeScript 侧 | `aethercode-tui/src/components/McpReconnect.tsx` | ❌ 没有 | `aethercode-tui/src` 中没有评估面板或问责视图的实现 |

## 兼容实现候选

| 候选类 | 用途 | 落点 |
|---|---|---|
| `BeliefRevisionMemory` | 在记忆写入时识别冲突知识、追溯来源并连贯更新信念，对应论文对记忆系统的要求 | `aethercode-memory` 的 `org.aethercode.memory` 包 |
| `ProcessLevelEvaluator` | 把过程级评估（而非只看最终成功率）做成标准评测维度 | `aethercode-evals` |
| `ConfigSensitivityReport` | 对 GUI/桌面类基准做主题、语言、分辨率敏感性扫描，避免在固定配置上得出不可复现的结论 | `aethercode-evals` |
| `ThreatModelChecklist` | 把 TRiSM/DRIFT 式的威胁建模与最小特权检查做成可执行清单 | `aethercode-permission` 的 `org.aethercode.permission` 包 |
| `AccountabilityLedger` | 把 `TraceRecorder` 的留痕转成按主体分列的责任认定记录 | `aethercode-core` 的 `org.aethercode.core.eval` 包 |
| `ToolCreationSandbox` | 允许运行时创建工具，但把新工具的注册与能力限定在沙箱与审批流程内 | `aethercode-code` 的 `org.aethercode.code.integrations` 包 |

## 教训

- **评估结论必须附带环境配置，否则不可复现。** 这是论文最有工程价值的一条：OSWorld 因网站结构变化与废弃选择器而**系统性低估 28%** 的智能体表现；GUI 基准普遍建立在固定配置的静态虚拟机上，而真实场景中表现会因主题、窗口大小、系统语言**波动达十倍**。任何一次基准跑分，如果不记录这些配置，结论都不能跨环境引用。
- **「模型 + 提示」不是完整架构。** 论文的架构是六个组件加两层（反馈环、基础设施），并用一个贯穿例子逐节演示每个组件的落地方式。对照工程实现，最容易被漏掉的恰恰是反馈环与基础设施这两层。
- **评估要分三层而不是只看任务成功率。** 客观指标、主观指标、过程级评估各自回答不同问题；只报任务成功率会把「过程不可审计」这个最该修的问题掩盖掉。
- **记忆系统要能修正信念，而不只是追加。** 论文要求记忆系统能依据新证据识别冲突知识、追溯冲突来源并连贯更新自身信念——这比「更多检索」难得多，也是多数实现停在检索增强的原因。
- **工具安全与沙箱化属于基础设施，不是功能开关。** 论文把最小特权与威胁建模放在基础设施章而不是功能章，位置本身就是结论。
- **上一版笔记的一条「无据」判断需要更正。** 此前的工作记录认为「性能波动高达 10 倍」在 PDF 中无据（检索 `ten-fold` 未命中）；实际 PDF 用的是连写形式 **tenfold**，该说法确实存在，但语境是「GUI 基准固定配置与真实场景配置之间的表现波动」，而不是「智能体表现本身不稳定」。写进笔记时必须带上这个限定。
