# 2510.25445 Agentic AI: A Comprehensive Survey of Architectures, Applications, and Future Directions

**作者**: Mohamad Abou Ali、Fadi Dornaika

**机构**: 巴斯克大学（University of the Basque Country）/ IKERBASQUE / 黎巴嫩国际大学（Lebanese International University）/ 国际贝鲁特大学（The International University of Beirut）

**日期**: 2025-10-29

**PDF**: 5,035,926 字节 · 46 页 · v1（首页水印 `arXiv:2510.25445v1 [cs.AI] 29 Oct 2025`）

**评审状态**: 预印本，PDF 未标注评审状态（全文无期刊或会议抬头，无录用自述）。

## 问题

智能体化 AI 的快速推进带来了一种**碎片化的理解**：人们习惯把现代的神经 LLM 系统与过时的符号模型混为一谈，论文把这种做法称为「**概念回溯**」（conceptual retrofitting）。它造成三个具体后果：

- 现代 LLM 编排智能体（AutoGen、CrewAI、LangGraph、LlamaIndex 等）的真实运行机制被掩盖——它们其实靠提示链式与对话编排达成目标，而非符号规划。
- 经典符号框架（BDI、PPAR 循环、MDP/POMDP）的术语被错配到 LLM 驱动的系统上。
- 学术讨论与系统设计在错误前提下展开。

论文的核心论点是：**必须区分两条截然不同的技术脉络**——符号/经典（Symbolic/Classical，靠算法规划与持久状态）与神经/生成式（Neural/Generative，靠随机生成与提示驱动编排）。二者的理论基础、状态管理方式、决策过程、可验证性与风险形态都不同，混用会让治理与评估都失去着力点。

## 核心机制

论文提出并施加一个**双范式分类法**，沿两条独立脉络对智能体化系统分类：

| 维度 | 符号/经典脉络 | 神经/生成式脉络 |
|---|---|---|
| 理论基础 | 算法规划、确定性状态机、显式逻辑 | 统计学习、随机生成、提示驱动编排 |
| 代表技术 | MDP/POMDP、BDI、SOAR、规则引擎、专家系统 | LLM 编排（AutoGen、CrewAI、LangGraph、LlamaIndex、Semantic Kernel） |
| 状态管理 | 显式、中心化、可追溯 | 隐式、在 LLM 上下文窗口中管理 |
| 决策过程 | 确定性或概率性，基于显式规则 | 下一动作/响应的随机性生成 |
| 灵活性 | 低；为预期场景设计 | 高；可适应未编程的新模式 |
| 可验证性 | 高；逻辑可被形式化验证 | 低；涌现路径不透明难追溯 |
| 主要优势 | 安全性、可审计性、可靠性 | 适应性、模式识别、非结构化数据处理 |
| 主要弱点 | 脆弱性、扩展受限 | 幻觉、不可解释、归因困难 |

**全文结构（十章）**：引言（含「现有综述的空白与本文贡献」「全文结构」）→ 理论基础：智能体智能的双脉络映射 → 方法论（综述设计、数据源与检索策略、纳入与排除标准、筛选与选择流程、数据分析、局限）→ 文献综述：双范式分析 → 领域特定应用分析 → 智能体化 AI 文献的综合分类法 → 伦理与治理挑战：范式特定分析（含「面向智能体化 AI 的政策」）→ 研究空白：范式特定路线图 → 未来方向：通往混合智能之路 → 结论。

**第 2 章的双脉络映射**：符号一侧自 MDP 与 POMDP（Erol 等，1994；Ghallab 等，1998）出发，经 BDI 与 SOAR 认知架构；神经一侧自深度强化学习（DRL）出发，经 LLM 基底与范式转变，收束于多智能体编排。编排是神经脉络的顶点。

**第 6 章的分类法**（表 8）以范式为轴组织 2018–2025 的全部文献，Figure 8 给出同一分类的可视化版本（蓝＝符号/经典，橙＝神经/生成式，紫＝混合/通用）。

## 实验

论文没有跑模型实验，实验性产出是**一次可复现的系统性综述**与基于它的编码分析。

**筛选流程（第 3.4 节，Figure 7 为 PRISMA 2020 流程图）**：

- 初始池 165 条 = 数据库检索 157 条 + 补充来源 8 条；
- 去重后 120 条唯一记录；
- 标题/摘要筛选排除 42 条；
- 全文评估确认 78 篇符合全部纳入标准；
- 按 PRISMA「需要奠基性上下文」的指引，补充阶段加入符号范式的 12 篇奠基性理论论文（如 MDP 奠基工作）。

复算：157 + 8 = 165；120 − 42 = 78；78 + 12 = 90。全文正文与摘要均以 **90 项研究**为口径，与 Table 8「全部 90 项研究」及第 6 章结论「对全部 90 项研究的成功分类验证了本框架的覆盖度与效用」一致。

**方法学参数（第 3 章）**：PRISMA 2020 框架；数据源为 IEEE Xplore、ACM Digital Library、arXiv、SpringerLink、ScienceDirect、Google Scholar；时间窗为 2018 年 1 月至 2025 年 3 月；排除标准含非英文、博客/评论等非同行评审来源、仅做生成式 AI 而无智能体特征的研究、跨库重复记录。分析链条为：范式分类 → 框架映射 → 跨范式对比 → 领域聚类 → 伦理编码（论文称用 NVivo 支持）。

**范式与领域匹配（表 6）**：医疗由符号/确定性范式主导，约束是安全、隐私（HIPAA）、可解释性与高可靠性，代表实现是 MEDITECH 的 AI 赋能 EHR；金融由神经/编排范式主导，约束是实时吞吐、欺诈模式与合规；机器人/制造为混合范式，约束是物理安全、实时响应与具身性；教育由神经/对话范式主导，约束是个性化与学生参与；法律/合规由 RAG 密集的神经范式主导，约束是精度与幻觉缓解。论文据此得出「范式选择是战略性的」：符号系统主导安全攸关领域，神经系统主导自适应、数据丰富的环境。

**神经侧编排机制（表 3）**：LangChain 是提示链式（编排线性 LLM 调用与 API 工具序列）；AutoGen 是多智能体对话（结构化对话循环，涌现式问题求解）；CrewAI 是基于角色的工作流（动态角色驱动的过程管理）；Semantic Kernel 是插件/函数组合（LLM 连接预写代码函数）；LlamaIndex 是 RAG（按需检索外部上下文）。

**多智能体协调机制（表 5）**：符号一侧的主要机制是算法协议（合同网、黑板系统）；神经一侧是结构化对话与提示编排。

**伦理与治理（表 9）**：论文提出六类范式特定的伦理挑战，每类在两个范式下的表现形式与缓解策略不同——问责与责任（符号侧因逻辑缺陷而失败、可追溯；神经侧弥漫难归因）、透明度、偏见与公平、安全与失准、自主性与控制、安全与韧性。符号侧的风险形态是「邪恶实例化」（literal 目标）与逻辑炸弹、传感器欺骗；神经侧是提示破解、目标漂移、提示注入与数据中毒。

**主体性等级（表 10）**：辅助型（AI 给出建议，最终决策全由人做）、共享型（共同决策）、委托型（AI 自主执行），每级对应不同的治理与政策要求。

**研究空白（表 11）与战略轨迹（表 12）**：9 个范式特定的研究空白，论文指出其分化揭示的最紧迫挑战是符号系统治理模型的严重欠缺；四条战略方向为神经-符号集成作为关键基石、生态系统中的范式专门化角色、治理的双轨方法、融合作为放大。

## AetherCode 关联

| 论文侧能力 | AetherCode 对应物 | 实现状态 | 依据与差距 |
|---|---|---|---|
| 神经范式：LLM 编排式多智能体框架 | `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/multiagent/MultiAgentOrchestrator.java` 的 `MultiAgentOrchestrator` | ⚠️ 部分实现 | 类存在，但 `new MultiAgentOrchestrator` 只出现在 `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/runtime/AgentRuntime.java` 的 `runEnsemble` 内部；`AgentRuntime` 只能由自身 Builder 构建，唯一接收它的生产类 `aethercode-evals` 的 `DeepAgentsSystem` 通过 setter 注入，而生产代码中无人调用该 setter，因此整条 ensemble 路径不可从守护进程触达 |
| 多智能体候选生成与先到者胜出聚合 | `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/multiagent/FirstToAheadByKVoting.java` 的 `FirstToAheadByKVoting` | ✅ 已实现 | 生产在跑：`new FirstToAheadByKVoting` 出现在 `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/papercompat/PaperCompatRpc.java`，该 RPC 类由 `aethercode/aethercode-cli/src/main/java/org/aethercode/cli/DaemonRunner.java` 构造 |
| 神经范式：结构化对话与提示编排式协调 | `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/multiagent/VoteStrategy.java` 的 `VoteStrategy`，同包 `DebateStrategy`、`CritiqueStrategy` | ⚠️ 部分实现 | 类存在，但 `new VoteStrategy` 只出现在 `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/planner/AgentArchitectureSelector.java` 的 `buildStrategy` 方法内，而该方法在生产代码中无调用方（只有 `src/test` 调用），未找到生产调用方；同包的 `IndependentStrategy`、`HybridStrategy`、`DebateStrategy`、`CritiqueStrategy` 同样只有测试构造点 |
| 神经范式：状态在上下文窗口中隐式管理 | `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/WorkingMemoryBuffer.java` 的 `WorkingMemoryBuffer` | ✅ 已实现 | 生产在跑：`new WorkingMemoryBuffer` 出现在 `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/MemoryLifecycle.java`，而 `MemoryLifecycle` 由 `aethercode/aethercode-cli/src/main/java/org/aethercode/cli/DaemonRunner.java` 构造并装进引擎 |
| 神经范式：工具调用与外部能力集成 | `aethercode/aethercode-mcp/src/main/java/org/aethercode/mcp/McpManager.java` 的 `McpManager` | ✅ 已实现 | 生产在跑：`new McpManager` 出现在 `aethercode/aethercode-cli/src/main/java/org/aethercode/cli/Main.java` |
| 过程级可追溯（补神经范式的可验证性短板） | `aethercode/aethercode-core/src/main/java/org/aethercode/core/eval/TraceRecorder.java` 的 `TraceRecorder` | ✅ 已实现 | 生产在跑：`new TraceRecorder` 出现在 `aethercode/aethercode-core/src/main/java/org/aethercode/core/eval/AgentRunner.java`，后者经 `AetherCodeMethods` ← `DaemonRunner` 可达 |
| 符号范式：黑板式共享状态 | `aethercode/aethercode-bridge/src/main/java/org/aethercode/bridge/Blackboard.java` 的 `Blackboard`、`InMemoryBlackboard`、`SqliteBlackboard` | ⚠️ 部分实现 | 类存在，但**这些类本身**在 aethercode-bridge 模块之外没有生产调用方（唯一的引用在 `aethercode-evals/src/test`）；★ **不要写成「整个包零引用」**：同包的 `BridgeClient` 那条腿是真的 —— 仓根 `idea-plugin`（Gradle + Kotlin，不在 Maven reactor 里）的 `RemoteAgentService.ensureConnected()` 实际构造它 |
| 符号范式：合同网/市场式协调 | `aethercode/aethercode-bridge/src/main/java/org/aethercode/bridge/SwarmCoordinator.java` 的 `SwarmCoordinator` | ⚠️ 部分实现 | 类存在，但**这个类**全仓零构造点（连测试也没有）⇒ 群协作那一半仍在引擎外 |
| 符号范式：显式、中心化、可追溯的计划表示 | `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/plan/GlobalPlan.java` 的 `GlobalPlan` | ⚠️ 部分实现 | 类存在，但 `new GlobalPlan` 仅出现在其自身文件，未找到生产调用方 |
| 符号范式：中心化规划器 | `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/planner/CentralPlanner.java` 的 `CentralPlanner` | ⚠️ 部分实现 | 类存在，但 `new CentralPlanner` 仅出现在其自身的 Builder，未找到生产调用方 |
| 动态能力发现与检索 | `aethercode/aethercode-a2a/src/main/java/org/aethercode/a2a/AgentCardDiscovery.java` 的 `AgentCardDiscovery` | ⚠️ 部分实现 | 类存在，但主代码中 `new AgentCardDiscovery` 为 0 处，未找到生产调用方 |
| 自我纠正回路（用文本反馈补可验证性） | `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/selfcorrect/SelfCorrectionLoop.java` 的 `SelfCorrectionLoop` | ⚠️ 部分实现 | 类存在，但主代码中 `new SelfCorrectionLoop` 为 0 处，未找到生产调用方 |
| 神经-符号混合推理（论文主张的核心路线） | 无对应类 | ❌ 没有 | 全仓没有把 LLM 编排与符号引擎或约束求解耦合起来的推理路径 |
| 三级主体性治理模型（辅助/共享/委托） | 无对应类 | ❌ 没有 | 全仓没有按主体性等级区分决策权与审批点的机制 |
| TypeScript 侧 | `aethercode-tui/src/rpc/client.ts` 的 RPC 客户端 | ❌ 没有 | `aethercode-tui/src` 中 `multiagent`、`multi-agent` 命中 0 次，无多智能体编排或双范式对照的界面实现 |

## 兼容实现候选

| 候选类 | 用途 | 落点 |
|---|---|---|
| `SymbolicConstraintChecker` | 把可形式化验证的约束检查挂在神经编排之后，作为「混合智能」的符号侧 | `aethercode-orchestration` 的 `org.aethercode.orchestration.verifier` 包 |
| `ParadigmTag` | 给每条编排路径打上符号/神经/混合标签，支撑「按领域选范式」的路由 | `aethercode-orchestration` 的 `org.aethercode.orchestration.planner` 包 |
| `AgencyLevelGuard` | 按辅助/共享/委托三级主体性检查点约束决策权，审批点随等级变化 | `aethercode-orchestration` 的 `org.aethercode.orchestration.security` 包 |
| `BlackboardBridge` | 把 `aethercode-bridge` 的黑板实现接入生产路径，补齐符号侧共享状态 | `aethercode-bridge` 的 `org.aethercode.bridge` 包 |
| `PrismaFlowReport` | 复刻 PRISMA 2020 流程图口径，产出 AetherCode 自身文献/能力的可复现筛选报告 | `aethercode-evals` |

## 教训

- **「类存在」和「生产在跑」必须分开写，这是这篇论文的方法论要求，也是本仓库代码判据的要求。** 论文把符号侧的强项定义为「显式、中心化、可追溯」，而 AetherCode 里最典型的符号构件——`Blackboard`、`SwarmCoordinator`、`GlobalPlan`、`CentralPlanner`——恰好全部停在「类存在、未找到生产调用方」。这不是小事：按论文的范式匹配逻辑，安全攸关场景需要的正是这一侧。
- **双范式的划分可以直接当路由策略用，而不只是分类学。** 论文的结论是「符号系统主导安全攸关领域，神经系统主导自适应、数据丰富环境」；落到工程上就是：先用领域约束选范式，再选框架。反过来做（追最新框架）正是论文批评的「概念回溯」。
- **治理必须范式特定。** 把神经系统的灵活标准套到符号系统上会漏掉关键风险，反之会扼杀创新——这解释了为什么表 9 和表 10 要按范式各写一列。
- **RAG 是神经-符号集成最轻量的入口。** 论文明确把 LlamaIndex 在金融与法律的成功归因于「用结构化检索为随机性生成提供事实锚点」，这与 AetherCode 已有 `RetrievalBandit` 的方向一致。
- **笔记里的引用编号必须回原文核对。** 上一版笔记把医疗代表实现 MEDITECH 的引用记作 `[66]`，而 PDF 表 6 中它是 `[102]`；正文其他表号也需逐个核（表 3 编排机制、表 5 协调机制、表 6 部署模式、表 8 文献分类、表 9 伦理挑战、表 10 主体性等级、表 11 研究空白、表 12 战略轨迹）。
