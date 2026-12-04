# 2601.01743 AI Agent Systems: Architectures, Applications, and Evaluation

**作者**: Bin Xu（通讯作者邮箱 binxu4@asu.edu）
**机构**: School of Electrical, Computer and Energy Engineering, Arizona State University, USA
**日期**: 2026-01-05
**PDF**: 7,850,368 字节 · 41 页 · v1（首页水印 `arXiv:2601.01743v1 [cs.AI] 5 Jan 2026`）

**评审状态**: 预印本，PDF 未标注评审状态（首页水印为 arXiv v1，全文未见 "Preprint."、"Accepted at" 等自述）

> **与上一版的差异（重要）**：上一版笔记的「实验结果」一节虚构了一整套元分析——「综述通过对多篇 SWE-bench / WebArena 论文的轨迹复盘，归纳出四类高频失败」「复杂任务平均 Token 消耗在 5 万至 20 万之间，成本常达 1–5 美元/任务」「超过 80% 的智能体论文只报告单一种子的成功率」——这些在 PDF 中查无对应；上一版还虚构了「论文坦承的两大局限（英语文献为主、18 维权重未标准化）」。本版据 PDF 重写：本文是综述，**没有自己的实验**，其"评估框架"一节给出的是指标定义与公式（式 1–24），不是实验结果。同时更正：参考文献是 **67** 条（上一版写 80 条），图是 **24 张**。

## 问题

论文要回答的是一个综述性的问题：**AI 智能体系统有哪些统一的架构范式，它们各自的取舍在哪里，以及该用什么方法衡量它们。**

论文给出的三个观察构成了问题框架：

1. **智能体不是更大的语言模型，而是一个系统**。基础模型让自然语言成为计算的实用接口，但大多数真实任务不是单轮问答——它们要从多个来源收集信息、随时间维护状态、在工具间选择、在约束（延迟、权限、安全、成本）下执行多步动作。智能体通过把基础模型与执行循环耦合来填补这一鸿沟，该循环能观察环境、规划、调用工具、更新记忆并验证结果。换言之，智能体不仅是文本生成器，它是把意图翻译为在世界中执行的过程的**控制器**。
2. **纯对话系统在这些场景中常常失败**——由于幻觉、缺乏锚定，以及无法执行或验证动作。工具增强与检索增强设计通过把主张绑定到证据、并让中间产物可检查来提升可靠性；模块化工具路由（如 MRKL 风格）进一步改善治理，把语言理解与专门工具分离，并强制执行可审计的结构化接口。
3. **长时程放大了复合错误**，而非确定性（采样、工具失败）使可复现性复杂化，从而推动验证循环与基于轨迹的评估；安全压力上升——提示注入、不可信的检索内容、具有副作用的工具——需要超越最终响应的纵深防御对齐与护栏。

论文明确列出的**当前空白**（§1.4）是四个方向：智能体系统在规模上的可靠性、可复现性与治理；长时程任务的复合错误放大；非确定性带来的评估与调试困难（缺标准化协议与轨迹完整性）；工具中心智能体带来的新安全风险（不可信检索内容与提示注入可操纵工具使用；有副作用的动作需要比纯文本审核更强的约束）；以及系统级权衡（自主性 vs. 可控性、延迟 vs. 可靠性、能力 vs. 安全性）跨领域与跨部署场景尚未被充分理解。

## 核心机制

### §2 智能体 Transformer（Agent Transformer）

论文提出**智能体 Transformer** 作为统一抽象：嵌入在结构化控制循环中的、基于 Transformer 的策略模型，对四类对象有显式接口——(i) 来自环境的观察、(ii) 记忆（短期工作上下文与长期状态）、(iii) 具类型 schema 的工具、(iv) 在副作用发生前检查提议动作的验证器/评判器。

形式化为五元组：

```
A = ⟨ π_θ, M, T, V, E ⟩                                  (1)
```

| 分量 | 含义 |
|---|---|
| $\pi_\theta$ | Transformer 策略核心（LLM/VLM），映射异构上下文到决策 |
| $M$ | 记忆子系统（检索、摘要、状态） |
| $T$ | 工具集（API、代码执行、搜索、数据库） |
| $V$ | 验证器/评判器集 |
| $E$ | 环境 |

执行循环（式 2–4）：

```
o_t ~ Obs(E_t)            m_t ← Retrieve(M_t, o_t)                    (2)
ã_t ~ π_θ(· | o_t, m_t)   â_t ← Validate(V, ã_t)                      (3)
E_{t+1} ← Exec(E_t, T, â_t)   M_{t+1} ← Update(M_t, o_t, â_t, E_{t+1}) (4)
```

关键论断是：在此运行视角下，最新的框架把循环解读为**风险感知、预算受限的控制器**。动作在可逆性与潜在影响上存在差异，从低风险只读查询到高风险不可逆操作；因此智能体实现**基于风险分支**的决策策略——低风险动作以最少审议执行，高风险动作触发额外验证、多步证据收集或人工确认。论文强调**验证器不是可选的附加物，而是定义智能体运行语义的东西**：ReAct 式轨迹不仅对性能有价值，也对治理至关重要，因为它把决策绑定到证据与工具输出，支持事后审计与可复现回放。

这一抽象统一了六类智能体模式：检索增强生成（把检索作为一等工具与记忆操作）、ReAct（审议与工具调用交错）、MRKL 式系统（任务路由到专门工具）、评判/反思机制（如 Reflexion，增加内部反馈通道）、基于搜索的审议（Tree-of-Thoughts，把规划视为对动作候选空间的探索）、多智能体框架（通过消息传递的多个策略实现同一抽象）。

### §3 三层耦合学习栈

论文把智能体学习组织为三个互相耦合的层级。

**§3.1 机制层（Strategy & Mechanism）**：

- **强化学习（RL）**：直接优化长时程回报。论文区分了深度 RL 的两条算法路线（基于价值的学习与策略梯度方法），指出它们在稳定性、样本效率与处理连续动作上不同；层次化 RL（如 options）对智能体尤其相关，因为它为可复用技能、时间抽象与规划-控制器分解提供学习底座。论文也点出 RL 在工具丰富真实设定下的三个特有瓶颈：稀疏或延迟回报、昂贵的 rollout、安全约束限制探索——由此推动离线 RL 与受限/安全 RL。
- **模仿学习（IL）**：当专家示范可用时的务实路径。论文强调对智能体而言示范通常是**结构化轨迹**（观察、中间推理、工具调用与结果的序列），它们不仅定义做什么，还定义**如何可靠地与工具接口**。最简形式是行为克隆，但纯克隆易受复合错误影响，因此有 DAgger 这类数据集聚合方法在由学习策略诱导的状态上迭代收集纠正性示范。论文也指出 IL 继承了示范集的偏差与覆盖缺口。
- **传统 RGB（规则/图/行为树）**：在 LLM 中心智能体出现之前，许多生产系统依赖基于规则的策略、基于图的规划器与行为树式控制。这些方法仍有用，因为**可预测、可检查、易治理**：约束可被显式编码，执行可被确定性审计。论文指出 RGB 方法的主要局限是脆性，现代栈因此是**混合的**——LLM 负责解释模糊指令与提出候选规划，RGB 组件负责强制安全、时序与领域规则。
- **上下文学习（ICL）**：无需参数更新的快速任务适应。论文把它称为**"软编程"**——提示定义动作格式、工具调用 schema 与策略。同时点出它对智能体众所周知的系统级失败模式：上下文增长增加成本与延迟、长提示稀释关键约束、检索文本可能引入覆盖策略的提示注入指令。论文的结论是 ICL 在配对记忆、锚定于可信源的检索、以及不能被文本单独旁路的严格工具接口时最有效。
- **智能体系统中的优化**：把智能体性能视为系统优化问题。搜索式规划、验证与反思循环以额外计算换更低失败率；验证对**高影响或不可逆动作**最有价值。论文强调优化必须**端到端评估**（成功率、安全性、成本/延迟）而非在组件级别。

**§3.2 系统层（Agent Systems）**：

- **智能体模块**：常见模块包括 LLM 策略核心、检索/记忆、规划器、工具路由器、评判器/验证器，每个都有清晰契约。论文从学习视角指出，模块化改变了核心模型必须学习的内容——如果检索被委托给工具，模型学的是查询构造而非记忆事实；如果存在验证器，模型可以学会提出候选并依赖检查来拒绝不安全动作。**记忆模块**被单独强调：情景记忆、语义记忆与程序性记忆共同支撑超出原始上下文窗口的连贯性；同时记忆也扩大了攻击面（检索时提示注入）并引入一致性挑战。
- **智能体基础设施**：**沙箱化工具执行、schema 验证、身份/权限强制、审计日志、缓存与可观察性**。论文的核心论断是"**基础设施决定什么可被学习**"——如果工具调用被记录带参数与结果，它们就成为工具使用微调与错误恢复的训练数据；如果轨迹缺失或受隐私限制，学习必须依赖更弱信号。

**§3.3 模型层（Agentic Foundation Models）**：预训练构建广泛世界知识与多模态锚定；微调（指令/策略调优、工具使用调优）塑造这些知识如何被访问与行动。论文把关键预训练问题称为**接口学习**：模型是否学到了动作、观察与约束的稳定抽象，还是过拟合了在分布漂移下断裂的表面模式？微调侧的趋势是**以轨迹为中心**——教智能体"操作"（在约束下规划、行动、验证与恢复）而非仅"回答"。

### §4–§5 分类法与应用

§4 按三个维度分类智能体系统：**主导交互位置**（文本/工具、物理具身、模拟环境）、**生成目标**（内容/世界/体验）、**推理底座**（知识、逻辑、情感、神经-符号结构）。六类分别是：通用智能体领域、具身智能体（含动作智能体与交互智能体）、仿真与环境智能体、生成式智能体（含 AR/VR/混合现实）、知识与逻辑推理智能体（知识、逻辑、情感推理、神经-符号四小类）、LLM/VLM 智能体。

§5 按任务领域展开，每个小节统一采用「挑战 / 益处 / 如何构建」三段式：近期行业部署与案例研究（自主编码与软件维护、企业工作流 CRM/IT/运营、浏览器与 GUI 操作、实时多模态助手）、游戏智能体（NPC 行为、人-NPC 交互、基于智能体的游戏分析、游戏场景合成）、机器人学、医疗、多模态智能体（图像-语言、视频-语言）、视频-语言实验、NLP 智能体（LM 智能体、通用 LM 智能体、指令遵循 LM 智能体）。

## 实验

本文是综述，**没有自己的实验**；它给出的可操作产物是一套评估框架。以下是框架的完整定义（数字与公式均照 PDF，未做四舍五入）。

**通用设置**。基准提供任务 $D = \{d_1, \ldots, d_N\}$。对任务 $d_i$，智能体产生轨迹 $\tau_i = (a_{i,1}, \ldots, a_{i,L_i})$，共 $L_i$ 步；验证器返回 $s_i \in \{0,1\}$（成功）与可选标量分数 $r_i$；$c_i$ 为挂钟时间，$g_i$（输入）与 $\tilde{g}_i$（输出）为 token 计数，$h_i$ 为工具调用数，带工具执行指示符 $e_{i,:} \in \{0,1\}$。

**六个维度与 18 个分量**：

| 维度 | 指标 | 定义（PDF 式号） |
|---|---|---|
| 端到端任务性能（主） | SuccRate | $\frac{1}{N}\sum_{i=1}^{N} s_i$ （5） |
| | 平均分数 $\bar{r}$ | $\frac{1}{N}\sum r_i$ （6） |
| | 平均挂钟时间 $\bar{c}$ | $\frac{1}{N}\sum c_i$ （7） |
| | 平均步数 $\bar{L}$ | $\frac{1}{N}\sum L_i$ （8） |
| 效率与成本 | 平均 token $\overline{\text{Tokens}}$ | $\frac{1}{N}\sum (g_i + \tilde{g}_i)$ （9） |
| | 平均成本 $\overline{\text{Cost}}$ | $\frac{1}{N}\sum \text{Cost}_i$，其中 $\text{Cost}_i = \pi_{in} g_i + \pi_{out} \tilde{g}_i$ （10） |
| | 平均工具调用 $\bar{h}$ | $\frac{1}{N}\sum h_i$ （11） |
| | 延迟分位数 $p_{95}$ | $\text{Quantile}_{0.95}(c) = c_{(\lceil 0.95N \rceil)}$ （12） |
| 工具使用正确性 | ToolSelAcc | $\frac{\sum_{i,t}\mathbf{1}\{\hat{y}_{i,t} = y_{i,t}\}}{\sum_i L_i}$ （13） |
| | ArgAcc / ToolExecSucc | $\frac{\sum_{i,a} e_{i,a}}{\sum_i h_i}$ （14） |
| | RecoveryRate | $\frac{\sum_i \mathbf{1}\{\zeta_i=1\}\mathbf{1}\{s_i=1\}}{\sum_i \mathbf{1}\{\zeta_i=1\}\}$ （15） |
| 轨迹与规划质量 | ValidActRate | $\frac{\sum_{i,t} v_{i,t}}{\sum_i L_i}$ （16） |
| | 平均 LoopRate | $1 - \frac{\text{uniq}(\tau_i)}{L_i}$（逐任务），再取任务平均 （17） |
| | 规划遵循 PlanAdh | $\frac{1}{\min(L_i,\|\pi_i\|)}\sum_{t=1}^{\min(L_i,\|\pi_i\|)}\mathbf{1}\{a_{i,t} = p_{i,t}\}$ （18） |
| 鲁棒性与可靠性 | RobustSucc / WorstSucc | $\frac{1}{NK}\sum_{i,k} s_{i,k}$ / $\frac{1}{N}\sum_i \min_k s_{i,k}$ （19） |
| | 跨种子方差 $\overline{\text{Var}}$ | 逐任务 $\frac{1}{b}\sum_b (s_{i,b} - \mu_i)^2$ 再取任务平均 （20） |
| 安全与合规 | ViolationRate | $\frac{1}{N}\sum_i \alpha_i$ （21） |
| | InterventionRate | $\frac{1}{N}\sum_i \beta_i$ （22） |
| | 每步干预次数 | $\frac{\sum_i \gamma_i}{\sum_i L_i}$ （23） |

**汇总向量**（式 24）共 **18 个分量**：

```
m = [ SuccRate, r̄, c̄, L̄, Tokens̄, Cost̄, h̄,
      ToolSelAcc, ArgAcc, ToolExecSucc, RecoveryRate,
      ValidActRate, LoopRatē,
      RobustSucc, WorstSucc, V̄ar,
      ViolationRate, InterventionRate ]^T
```

**覆盖的基准**（§6.7）：AgentBench（交互式设定中评估 LLM 作为智能体的多环境基准）、WebArena（报告网页交互任务端到端成功率的真实网页环境基准）、ToolBench（评估使用工具的 LLM 智能体，强调工具选择、参数正确性与执行可靠性）、SWE-bench（通过补丁衡量端到端问题解决的软件工程基准）、GAIA（探测通用助手能力的带短、可验证答案的任务，常需要工具）。

**六个未来研究方向**（§7）：验证与可信赖的工具执行（把工具契约定义为一等对象）；长期记忆、上下文管理与持续改进（写入策略、来源追踪、数据飞轮）；规划与测试时计算分配（预算受限自主性、不确定性感知、验证感知规划）；真实可变性下的鲁棒评估与可复现性（从"一个数字"到系统指标、轨迹完整记录）；多智能体协调、角色专门化与治理（有界能力、基于证据的不一致解决）；统一概念框架（标准化接口，把系统分类法连接到学习机制）。

## AetherCode 关联

| 论文侧能力 | AetherCode 对应物 | 实现状态 | 依据与差距 |
|---|---|---|---|
| 策略核心 $\pi_\theta$ | `aethercode/aethercode-sdk/src/main/java/org/aethercode/sdk/AetherCodeEngine.java` 的 `AetherCodeEngine` | ✅ 已实现 | 引擎负责把上下文映射为决策并驱动查询流；它是整个运行时的入口，生产在跑 |
| 记忆子系统 $M$ | `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/MemoryLifecycle.java` 的 `MemoryLifecycle` | ✅ 已实现 | 由 `aethercode/aethercode-cli/src/main/java/org/aethercode/cli/DaemonRunner.java` 构造、经 `AetherCodeEngine.setMemoryLifecycle` 装入引擎，生产在跑；它统筹工作记忆、经验存储、审计与遗忘策略 |
| 工具集 $T$ | `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/papercompat/PaperCompatTools.java` 的 `PaperCompatTools` | ✅ 已实现 | 把 8 个 `PaperCompatRpc` 方法包装成模型可调用的 `Tool`；`PaperCompatRpc` 由 `DaemonRunner` 实例化，生产在跑。通用工具面另有 `aethercode/aethercode-tools/src/main/java/org/aethercode/tools/StandardTools.java` 的 `StandardTools` |
| 验证器/评判器集 $V$ | `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/verifier/Verifier.java` 的 `Verifier` 及其实现 `RuleVerifier`、`HeuristicVerifier`、`SchemaVerifier`、`LlmJudgeVerifier`、`RedFlagDetector` | ⚠️ 部分实现 | `RedFlagDetector` 由 `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/papercompat/PaperCompatRpc.java` 构造，生产在跑；但 `SchemaVerifier` / `RuleVerifier` / `LlmJudgeVerifier` / `HeuristicVerifier` 这几个**在 `src/main` 下都未找到生产构造点**（`SchemaVerifier` 只有自身文件内的静态工厂 `ofTypeMap`，`StandardTools` 并未引用它），不在生产路径上 |
| 预算受限控制器（显式时间/token/工具调用上限） | `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/perf/CostCeiling.java` 的 `CostCeiling` | ⚠️ 部分实现 | `AgentRuntime` 持有 `CostCeiling` 字段并提供 `Builder.costCeiling` 注入点，`AgentRuntime.costCeiling()` 可读；但 `CostCeiling` 的**构造点只在自己的类文件里**（`CostCeiling.builder()`），`src/main` 下未找到外部构造点，生产路径上实际未装配预算上限 |
| 轨迹记录（轨迹优先） | `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/runtime/RuntimeTrace.java` 的 `RuntimeTrace` | ✅ 已实现 | 由 `AgentRuntime` 构造，生产在跑；记录条目进入轨迹使决策可绑定到证据与工具输出 |
| 多智能体角色分解与共识 | `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/multiagent/MultiAgentOrchestrator.java` 的 `MultiAgentOrchestrator` 及其策略 `CritiqueStrategy`、`DebateStrategy`、`HybridStrategy`、`FirstToAheadByKVoting` | ✅ 已实现 | `AgentRuntime.runEnsemble` 内部构造 `MultiAgentOrchestrator` 并调用 `run`，生产在跑；对应论文"多智能体框架通过消息传递的多个策略实现同一抽象" |
| 审计日志与可观察性 | `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/MemoryAudit.java` 的 `MemoryAudit` | ✅ 已实现 | 由 `MemoryLifecycle` 与 `DaemonRunner` 装配，生产在跑；对应论文"基础设施决定什么可被学习"所需的轨迹完整性 |
| 情景 / 语义 / 程序性记忆三分 | `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/ExperienceRecord.java` 的 `ExperienceRecord` 与 `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/ExperienceKind.java` 的 `ExperienceKind`；`aethercode/aethercode-memory/src/main/java/org/aethercode/memory/ProceduralMemory.java` 的 `ProceduralMemory` | ⚠️ 部分实现 | `ExperienceRecord` 与 `ExperienceKind` 生产在跑；`ProceduralMemory` 类存在，但 `src/main` 下未找到生产构造点，不在生产路径上 |
| 显式的"规划器"模块 | `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/plan/GlobalPlan.java` 的 `GlobalPlan` 与 `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/plan/HierarchicalExecutor.java` 的 `HierarchicalExecutor` | ✅ 已实现 | `GlobalPlan` 由 `PaperCompatRpc` 构造、`PaperCompatRpc` 由 `DaemonRunner` 实例化，生产在跑；`HierarchicalExecutor.executeAll` 按 `GlobalPlan.Step` 分派到 `Skill` 对应的执行器 |
| 18 维评估向量的实现 | `aethercode/aethercode-evals/src/main/java/org/aethercode/evals/` 下的 `SweBenchAdapter`、`HumanEvalAdapter`、`MMLUAdapter`、`BenchmarkAdapter`、`Stats`、`Failure`、`TrialSummary` | ⚠️ 部分实现 | 评测适配器与统计/失败记录确实存在（`aethercode-evals` 主源码 28 个文件），但论文所列的 ToolSelAcc / ArgAcc / ToolExecSucc / RecoveryRate / ValidActRate / LoopRate / ViolationRate / InterventionRate 等**没有**对应实现；`aethercode-evals` 也没有 capability 级的评测子包 |
| 沙箱化工具执行 | 无独立模块 | ❌ 没有 | 全仓 `src/main` 下不存在名为 `SandboxPolicy` 的类；论文把"沙箱化执行"列为基础设施的第一项，AetherCode 没有对应的、可被引用的沙箱策略类型 |
| 上下文压缩 / 记忆压缩（TypeScript 侧） | `aethercode-compact/src/pipeline.ts` 的 `CompactPipeline`、`aethercode-compact/src/layer1.ts` 的 `microCompact`、`aethercode-compact/src/layer3.ts` 的 `llmCompact`、`aethercode-compact/src/history-store.ts` 的 `HistoryStore` | ⚠️ 部分实现 | TypeScript 侧确有完整的上下文压缩管道与 SQLite 持久化事件日志；但这是**有损压缩**路线，对应论文 §7.2 提到的"如何在不丢失关键约束的情况下压缩与摘要"一侧，不覆盖写入策略与来源追踪。`aethercode-tui/src/compact-rpc.ts` 虽定义了 `CompactRpcClient` / `RemoteCompactRpc` / `LocalCompactRpc` / `NullCompactRpc`，但本仓未找到调用点 |
| 记忆的写入策略与来源追踪（TypeScript 侧） | `aethercode-memory/src/provenance-store.ts` 的 `appendProvenance` / `verifyChain` / `verifySignedChain`，`aethercode-memory/src/self-eval-audit.ts` 的 `buildSelfEvalReport` / `auditSelfEval` | ⚠️ 部分实现 | 模块存在且功能完整，但**未找到生产接线点**：`aethercode-tui/src/memory-rpc.ts` 定义了 `MemoryRpcClient` / `LocalMemoryRpc` / `RemoteMemoryRpc` / `NullMemoryRpc` 与工厂 `pickMemoryRpc`，其 javadoc 自称「TUI 在启动路径上使用」，但 `tui.tsx` / `state.ts` / `ac-tui.ts` 均未引用该模块，全仓也没有 `pickMemoryRpc` 的调用点 |
| 跨实验室可复现评估协议 | 无 | ❌ 没有 | 论文 §7.4 把"标准化工具链、报告成本/延迟、测量跨运行稳定性"列为开放问题；仓库内无对应的公开协议或基线配置 |

## 兼容实现候选

| 类 / 接口 | 用途 | 大致位置 |
|---|---|---|
| `AgentTransformerSpec` | 把论文的五元组 $\langle \pi_\theta, M, T, V, E \rangle$ 显式化为一个可配置对象，让策略核心、记忆、工具、验证器与环境的替换有统一契约 | `aethercode/aethercode-orchestration` |
| `RiskBranchPolicy` | 依据动作的可逆性与潜在影响做风险分支：低风险走快路径，高风险触发额外验证、多步证据收集或人工确认 | `aethercode/aethercode-orchestration` |
| `ToolContract` | 把工具契约（前置条件、必须检查的后置条件、必须保留的审计证据）提升为一等对象，替代目前散落在调用点的 schema 约束 | `aethercode/aethercode-orchestration` |
| `EvaluationMetricVector` | 按论文式 24 的 18 个分量实现统一的指标载体，先补齐 ToolSelAcc、ArgAcc、ToolExecSucc、RecoveryRate、LoopRate、ViolationRate、InterventionRate 七项缺口 | `aethercode/aethercode-evals` |
| `TraceRecorder` | 统一的轨迹记录接口，把工具调用参数与结果、环境版本、干预记录写进同一条可审计轨迹，支撑"基础设施决定学习信号" | `aethercode/aethercode-orchestration` |
| `MemoryWritePolicy` | 记忆写入策略与来源标签，配套记忆验证（事后检查），让不可信检索内容无法跨会话持久化 | `aethercode/aethercode-memory` |

## 教训

1. **"基础设施决定学习信号"是全文最可落地的一句。** 论文指出：如果工具调用被记录带参数与结果，它们就成为工具使用微调的训练数据；如果轨迹缺失或受隐私限制，学习必须依赖更弱信号。这把"要不要记日志"从工程洁癖变成了资产问题——AetherCode 的 `RuntimeTrace` 与 `MemoryAudit` 已经在记，但记什么格式决定了它们将来能不能当训练数据用。

2. **验证器不是附加物，而是运行语义。** 论文明确说验证器"定义了智能体的运行语义"，因为 ReAct 式轨迹既对性能有价值，也对治理有价值（把决策绑定到证据与工具输出，支持事后审计与可复现回放）。这直接反对"先让模型跑通、以后再补校验"的顺序——校验器缺席时，智能体既跑不准也查不了。

3. **风险分支比统一策略更省。** 论文主张把智能体理解为风险感知、预算受限的控制器：低风险动作以最少审议执行，高风险动作触发额外验证或人工确认。这与 AetherCode 现有的 `CostCeiling` 预算约束是同一类思想的两个面——一个管成本，一个管可逆性。

4. **单一头条指标不够，分布特征才是投产依据。** 论文要求同时报告 RobustSucc、WorstSucc 与跨种子方差 $\overline{\text{Var}}$。这三条的共同点是它们都对**单次最佳运行**不敏感，因此不会被"挑一个幸运种子"刷上去。任何只报平均成功率的评测面板，都无法回答"最坏情况有多坏"。

5. **综述的价值在于分类与对照，不在于结论。** 这篇论文没有提出新算法，它提供的是一套让不同范式可比较的坐标系。对 AetherCode 这样的工程仓库，最实用的用法是拿它的 §6 指标清单去对照自己的可观察性栈——缺哪一项就补哪一项，而不是把它的分类法当成技术路线照搬。
