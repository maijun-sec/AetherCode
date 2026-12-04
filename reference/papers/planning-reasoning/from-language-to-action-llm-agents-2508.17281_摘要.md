# From Language to Action: A Review of Large Language Models as Autonomous Agents and Tool Users

**作者**: Sadia Sultana Chowa\*、Riasad Alvi、Subhey Sadi Rahman、Md Abdur Rahman、Mohaimenul Azam Khan Raiaan\*†、Md Rafiqul Islam、Mukhtar Hussain、Sami Azam\*†（\* 通讯作者；† 同等指导）

**机构**: ¹ 达卡国际机场大学（Daffodil International University）计算机科学与工程系；² 达卡联合国际大学（United International University）计算机科学与工程系；³ 澳大利亚查尔斯达尔文大学（Charles Darwin University）科学与技术学院

**日期**: 2025-10-28（v2）

**PDF**: 4,283,675 字节 · 38 页 · arXiv:2508.17281v2 [cs.CL] 28 Oct 2025

**配套材料**: https://github.com/mak-raiaan/LLMAgentsReview（108 篇入选论文的完整主题评分见补充材料表 S1）

**评审状态**: 预印本，PDF 未标注评审状态。

**核心**: 一篇**七个研究问题驱动**的系统综述，把 2023–2025 年间 A*/A 级会议与 Q1 期刊上的 **108 篇**论文系统梳理为「基座模型 → 工具集成 → 智能体框架 → 认知机制 → 优化手段 → 评估体系」六层结构，并给出**十个未来方向**。

## 问题

综述要回答的不是「LLM 能不能做智能体」，而是**这一领域目前长成什么样、卡在哪里**。论文把切入口定在三个观察上：

- **LLM 已从「工具」变成「智能体」**（§1）：少样本提示、思维链、自问提示让 LLM 的潜力可被提示设计释放；如今 LLM 作为自主智能体与智能工具嵌入越来越复杂的工作流，在研究辅助、软件开发、药物发现、多机器人系统、临床支持、游戏仿真与科学仿真等场景里做规划、决策与工具交互。
- **单智能体与多智能体的分野**（§1）：Reflexion、Toolformer、ReAct 等单智能体系统展示了「规划—记忆—工具使用」决策循环，但在**同时需要上下文跟踪、外部记忆集成与自适应工具使用**的动态环境里常常力不从心。多智能体系统让多个 LLM 作为专门化智能体协作，展现出共识构建、不确定性感知规划与自主工具交互等能力。
- **评估是自指的**（§1、§10）：论文指出既有基准与数据集「在简化、静态的环境中测试性能，无法反映真实世界的复杂性」，往往**优先主观的语言层评估，而不是考察智能体对达成目标的客观、行动层影响**；只看最终成功率，对实际推理过程几乎没有洞见。

论文声明的**四项贡献**（§1）：① 用显式分类法综述 LLM 作为智能体与工具使用者的最新进展；② 考察推理、规划、记忆能力，以及提示、微调、记忆增强如何提升智能体化性能；③ 批判性综述现有评估方法与基准；④ 识别对齐、可靠性与泛化等根本挑战，并勾勒提升 LLM 智能体健壮性与智能性的研究路径。

## 核心机制

综述本身没有「机制」，它的机制是**一套可复核的方法论 + 一套分类法**。

### 方法论：七个研究问题（§3.1）

| RQ | 原文问题 | 覆盖章节 |
|---|---|---|
| RQ1 | 什么核心架构与训练机制让 LLM 表现出类智能体行为？ | §4、§6 |
| RQ2 | LLM 如何与外部工具接口，由哪些框架或范式支配这种交互？ | §5 |
| RQ3 | 用 LLM 构建单智能体或多智能体生态有哪些关键框架与系统？ | §6 |
| RQ4 | LLM 智能体如何展现推理、规划、记忆与自我反思，与经典智能体相比如何？ | §7 |
| RQ5 | 提示技术、微调策略与记忆增强如何影响 LLM 智能体对工具的使用与自主性？ | §8 |
| RQ6 | LLM 智能体的性能如何被评估，衡量智能体智能的关键基准、指标与方法学是什么？ | §9 |
| RQ7 | 与 LLM 智能体的开发和部署相关的主要挑战、局限与伦理关切是什么？ | §10、§11 |

论文对每个 RQ 的分工也给了说明：RQ1 看让 LLM 从被动语言模型变成主动智能体的基础结构与训练方法；RQ2 考察智能体如何与所处环境交互，聚焦**指导其行动的工具集成方法**；RQ3 盘点创建与使用 LLM 智能体的软件框架与系统；RQ4 考察与经典智能体类似的认知功能；RQ5 探索优化方法如何影响智能体的独立性与有效性；RQ6 处理评估这个关键领域，调研用于验证智能体能力、并对照既定标准或人类表现衡量其有效性的基准与指标；RQ7 提供批判视角，考察伴随自主智能体兴起的内在挑战、风险与伦理考量（可靠性、安全、潜在滥用）。

### 检索与筛选（§3.2、§3.3、图 2）

- **检索来源**：面向 AI、机器学习与自然语言处理领域的高影响力期刊与会议论文集，主要来源包括 **NeurIPS、ICML、ICLR、ACL、EMNLP、AAAI、EAAI、CVPR、ICCV、ACM、Nature Machine Intelligence、NPJ Digital Medicine、ACM Transactions、IEEE Transactions 以及 AI 类期刊**；检索范围为 **2023 年至当前**。
- **检索词**：一组聚焦「LLM × 自主智能体」交叉点的术语——"Large Language Model agents"、"LLM-based agents"、"multi-agent LLM systems"、"tool-augmented LLMs"、"LLM planning and reasoning"、"LLM self-reflection"、"autonomous LLM agents"、"communicative LLM agents"、"LLM agent frameworks"、"embodied LLM agents"、"LLM tool integration"；术语随后根据文献中的关键词与新出现的趋势逐步精炼。
- **纳入标准（IC1–IC6）**：① 涉及用 LLM 做推理、规划或决策的智能体／多智能体系统的设计、实现或评估；② 发表在声誉良好的 AI、计算机科学或领域相关期刊／会议，或被广泛引用的 arXiv 预印本；③ **发表于 2023 与 2025 年之间**；④ 展示至少一项核心智能体能力；⑤ 可通过开放获取来源或学术数据库获得全文；⑥ 以英文撰写。
- **排除标准（EC1–EC5）**：① 仅把 LLM 用于基础 NLP 任务、没有自主智能体框架或环境交互；② 非学术来源或落在 AI／LLM／计算机科学领域之外；③ 纯理论工作，缺少实证评估、框架实现或系统细节；④ 研究聚焦 LLM 架构或预训练，而非其在智能体行为中的应用；⑤ 不引入 LLM 的传统 AI 智能体研究。

### 分类法与章节结构（§2、表 2、图 1）

论文用一张**四层分类表（表 2）**把 108 篇论文归位：1 核心方法学与智能体架构（多智能体系统与协作框架／训练范式／高级推理与规划机制）；2 智能体能力与增强（工具与 API 集成、具身与物理交互、推理与规划、工具集成、沟通与协商、个性化与用户理解）；3 领域特定应用（科学与工程、医疗与生物医学、软件代码与 IT 运营、经济金融与城市规划、交互系统与用户界面）；4 评估、安全与稳健性（基准测试与评估框架、安全安保与鲁棒性）。

### 各章要点（§4–§9）

- **§4 基座 LLM**：智能体的架构与功能**根本上取决于其底层语言模型**，所选基座最终决定智能体可达到的性能水平、相关成本与适配灵活性。**GPT-4 是当前占主导的基座模型，被 55 项研究引用**，GPT-3.5 被 23 项研究引用——尽管有成本与访问限制，GPT 变体承担三种角色：黄金标准的消融参照、与开源模型协作的多智能体伙伴、以及智能体栈中的主要推理模块。闭源阵营里 Anthropic 的 Claude 3 系列是突出的专有替代品，Google 的 Gemini 在超长上下文推理与文档级规划上见长；Mistral-medium-2312、Chinchilla-LM (70B)、HyperCLOVA (82B) 也在综述范围内。开源侧 LLaMA-2/3、Mistral、Qwen、DeepSeek、Vicuna、WizardLM、GLM-4 越来越多被用于编码、规划与对话；CodeLLaMA、ToolLLaMA 这类专用衍生模型说明**任务特定预训练可以不完整重训就产生领域专长**；Phi-2、Phi-3.5 Mini、Gemini-2B、Mistral-7B 更适合受限环境；CLIP、Stable Diffusion XL、VQ-GAN 带来的多模态让 LLM 智能体超越文本走向视觉与界面自动化。
- **§5 外部工具集成**：作者判定**集成外部工具是 LLM 自主性的主要驱动力**。三类范式——知识锚定与网页搜索与结构化检索（知识图谱、向量数据库、网页搜索）；代码生成、API 使用与系统级集成（Tool-LLM 引入 ToolBench，含**超过 16,000 个真实世界 API** 的指令微调数据集，并配自动评估器 **ToolEval**）；交互与具身环境（AI2-THOR、ALFWorld、SMAC，经 ROS 2 与 Gazebo 等平台接入）。
- **§6 智能体框架**：典型 LLM 智能体架构包含 LLM 核心、记忆系统、规划模块、工具接口、执行循环与反思机制等组件；框架层面单智能体由 **ReAct 与 Reflection 主导**，多智能体侧有 **MetaGPT、CAMEL、AgentVerse、AutoGen、Chain-of-Agents（CoA）** 等。
- **§7 推理、规划与记忆**：推理分基础（CoT、自一致性、Zero-shot CoT）、高级（ToT、GoT、CoT-SC）、结构化（逻辑、因果、对比）与工具增强四类；规划分任务分解（HTN、ToT）、子目标生成、规划—执行循环（Plan-and-Execute、ReAct）、反思式重规划（Reflexion、Self-Refine）与多智能体规划；记忆分短期（上下文窗口）、长期（外部向量库、知识图谱）、情景、语义与程序性五类，另有 REMEMBERER（用 RL 更新长期经验记忆）、AVATAR 的 "Memory Bank"、Star-Agents 的 "Instruction Memory Bank" 等实现。
- **§8 提示、微调与记忆增强**：提示工程覆盖基础提示、推理提示、结构化提示与元提示；微调覆盖 SFT、RLHF、DPO、工具使用微调与轨迹微调；记忆增强覆盖 RAG、长上下文模型、外部记忆系统（MemGPT 等）与分层记忆；§8.4 讨论三者的**协同集成**。
- **§9 评估与基准**：评估范式**从静态语言指标转向聚焦复杂环境下任务表现与交互性的动态基准**（§9.1）；指标从准确率/成功率扩展到 LLM-as-a-Judge 与人类专家的偏好判断、多智能体系统的团队分数与完成时间、协作群体与单体智能体的对比、故障或恶意智能体加入时的性能衰减，以及 **token 消耗、工具调用效率、成本与质量的平衡**和推理过程质量（数学错误分类、ToM 准确率、形式图上的逻辑一致性）（§9.2）；§9.3 汇总**表 7 的 68 个公开数据集**，并列出它们的已知局限（语言多样性不足、任务多样性有限、含文化偏置、时序覆盖有限、安全维度不足、工具特定偏置等）。

### 旧笔记与 PDF 的偏差（本版已修正）

- **旧稿的七个 RQ 与 PDF 不一致**。旧稿写的是「RQ1 最新进展／RQ2 认知机制／RQ3 提示微调记忆／RQ4 工具策略／RQ5 评估／RQ6 真实应用／RQ7 挑战」，而 PDF §3.1 的原文是上表那七问，**编号对应关系完全不同**（例如 PDF 的 RQ2 问的是外部工具接口，RQ4 才问推理规划记忆）。本版按 PDF 原文。
- **旧稿的检索来源与 PDF 不一致**。旧稿写「IEEE Xplore、ACM Digital Library、arXiv、SpringerLink、ScienceDirect、Scopus 与 Google Scholar」，PDF §3.2 实际列的是 **NeurIPS、ICML、ICLR、ACL、EMNLP、AAAI、EAAI、CVPR、ICCV、ACM、Nature Machine Intelligence、NPJ Digital Medicine、ACM Transactions、IEEE Transactions 与 AI 类期刊**。
- **旧稿说表 3 是「15 个国家」，实际是 13 个**（中国 46、美国 42、德国 5、英国 3、加拿大 3、新加坡 2、奥地利 1、韩国 1、丹麦 1、爱尔兰 1、瑞典 1、意大利 1、瑞士 1）。
- 旧稿的纳入／排除标准各少列一条（PDF 为 IC1–IC6、EC1–EC5），旧稿把 8 个主题维度压成了「8 个预定义维度」但把评分制写成「0/1/2 = 无/部分/是」却漏掉「每维满分 8、四人独立打分」的细节；本版按 PDF 补全。
- 旧稿的 §9 大量条目**在 PDF 中查不到**（详见译稿「译者按」的省略清单）。

## 实验

综述没有自己的模型实验，它的「实验」是**一套可复核的文献筛选与评分程序**，以及在这套程序下得到的**基准与数据集量化结论**。

### 筛选程序与产出（§3.4、§3.5、图 2、图 3）

- **108 篇**入选：**A\* 会议 75 篇 + A 级会议 4 篇 + Q1 期刊 29 篇**。
- **年份分布**：2023 年 11 篇、2024 年 49 篇、2025 年 15 篇（图 3B 另给出逐月柱状分布）。

**表 3：智能体化 LLM 研究的出版物地理分布**

| 国家 | 论文数 | 国家 | 论文数 |
|---|---|---|---|
| 中国 | 46 | 奥地利 | 1 |
| 美国 | 42 | 韩国 | 1 |
| 德国 | 5 | 丹麦 | 1 |
| 英国 | 3 | 爱尔兰 | 1 |
| 加拿大 | 3 | 瑞典 | 1 |
| 新加坡 | 2 | 意大利 | 1 |
| | | 瑞士 | 1 |

合计 **13 个国家 / 地区**（表 3 左右两栏并列）。论文据此指出中国与美国贡献了绝大多数。

- **主题评分框架**：108 篇论文全部按**八个预定义维度**打分——聚焦 LLM 智能体化行为；自主性训练机制；与外部工具或环境的交互；单／多智能体系统框架；推理、规划、记忆或自我反思；提示、微调或记忆增强；智能体化性能的评估指标与基准；挑战、局限与伦理考量。每个维度由 **4 位合著者**独立按 0/1/2 评分（0 = 无，1 = 部分，2 = 是），每维满分 8，**总分满分 64**，**纳入门槛为总分 ≥ 48**；评分分歧通过讨论达成共识。完整评分见补充材料表 S1。

### 基准与数据集的量化结论（§9）

- **基准形态**：论文点名的高价值基准包括 TIME-ARENA（含时间动力学与约束的多任务文本仿真）、AndroidArena（通用操作系统环境，考应用间协作与用户约束遵从）、RE-Bench（开放式机器学习研究任务，可与人类专家直接对比）、Overcooked-AI / ALFRED / WebShop（零样本协调、指令跟随、网页导航）、**ToolBench**（超过 **16,000 个真实世界 API** 的指令微调数据集 + 自动评估器 **ToolEval**）、IN3（考智能体是否会问澄清问题以理解用户意图）、OEDD（考能否在忽略误导信息的前提下理解各种经验）、**SOTOPIA-π**（配 SOTOPIA-EVAL，用人类与 LLM 双评覆盖目标达成与可信度）、**AgentBoard**（**九个**多轮、部分可观测任务，含具身 AI、游戏、网页导航，并给出比成功率更细的进度指标）、TRIAGE AGENT（首个公开的临床分诊基准，用不一致率与漏诊率对照人类专家）。
- **指标体系**：从准确率／成功率，扩展到 LLM-as-a-Judge 与人类专家的 win/tie/lose 或偏好率；多智能体侧用团队分数、完成时间、协作群体与单体智能体的对比；鲁棒性侧测量**故障或恶意智能体加入协作流程时的性能衰减**；过程侧测量 **token 消耗、工具调用效率、成本与质量的平衡**，以及数学错误分类检测、协作博弈中的 ToM 准确率、形式图上的推理序列逻辑一致性。
- **数据集盘点（表 7，68 个公开数据集）**：论文按任务类型与引用逐条列出，并**为每个数据集标注已知局限**——GAIA（缺少语言多样性）、BIG-bench（任务多样性有限）、MMLU（含文化偏置）、CAMEL（多智能体对话，时序覆盖有限）、SOTOPIA-PI（社会仿真，安全维度不足）、ToolBench（工具使用，工具特定偏置）、Mind2Web（网页智能体，评估偏置与范围有限）、RoboNet（轨迹，任务模态有限）、SKEMPI（蛋白结合亲和力，结构多样性不足）、PubMed（科学摘要，索引不一致）、PKU-SafeRLHF（安全，规模与危害粒度有限）、HarmfulQA（合成提示偏置）、HH-RLHF（对齐，泛化范围有限）、BeaverTails（对齐，危害类别窄）、LLM Attacks（对抗，攻击多样性有限）、R2R / REVERIE / Touchdown（具身，上下文多样性或标注稀疏）。

### 讨论与未来方向（§10、§11）

§10 讨论逐条回扣 RQ：GPT-4 主导且在三种角色上被复用；外部工具集成是自主性的主要驱动力；单智能体由 ReAct 与 Reflection 主导、多智能体聚焦协调与角色分工，**这一区分具有领域敏感性**（在需要社交智能、协作问题求解与高风险决策支持的领域优势明显）；评估正从静态准确率转向动态过程导向方法。同时指出的局限包括**安全风险与后门攻击、长时程动态环境中的失败、动态或个性化设置下的适应性、信任与可解释性难以追踪决策路径、以及多智能体共进化可能产生意外行为**。

§11 给出**十个未来方向**，分三节：§11.1 朝向**可验证推理与鲁棒自我改进**（FG-PRM 式的错误分类与奖励模型、自验证与对抗性测试、结构化证明；以及 Reflexion、CORY、COPPER、AgentOptimizer、AVATAR 等自我改进框架）；§11.2 朝向**可扩展、自适应、协作**的智能体系统（基础设施改进、多智能体协作增强、协商密集型仿真、开源基础、应用扩展）；§11.3 **深化人机共生**（长期个性化、意图识别与共创交互、伦理与社会风险、安全防护、持续优化）。

## AetherCode 关联

| 论文侧能力 | AetherCode 对应物 | 实现状态 | 依据与差距 |
|---|---|---|---|
| 外部工具集成：网页搜索与抓取（§5.1、§5.2） | `aethercode/aethercode-tools/src/main/java/org/aethercode/tools/net/WebSearchTool.java` 的 `WebSearchTool`、`aethercode/aethercode-tools/src/main/java/org/aethercode/tools/net/WebFetchTool.java` 的 `WebFetchTool` | ✅ 已实现 | 由 `StandardTools.all()` 装配，而 `StandardTools.all()` 在 `aethercode/aethercode-cli/src/main/java/org/aethercode/cli/Main.java`（CLI 入口）与 `AetherCodeEngine` 中被调用，**是生产在跑的**；`WebSearchTool` 运行时可在 Serper 与 Brave 两个搜索客户端间选择 |
| 外部工具集成：代码执行与系统级集成（§5.2） | `aethercode/aethercode-tools/src/main/java/org/aethercode/tools/shell/BashTool.java` 的 `BashTool`；`aethercode/aethercode-tools/src/main/java/org/aethercode/tools/StandardTools.java` 的 `StandardTools` | ✅ 已实现 | `BashTool.build()` 在 `StandardTools` 里被装配，`StandardTools` 由 CLI 入口与 `AetherCodeEngine` 加载；与论文「代码生成 + API 使用使智能体从文本响应者变成行动执行者」正面对应 |
| 工具调用智能体框架（§6.2、§6.3） | `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/multiagent/MultiAgentOrchestrator.java` 的 `MultiAgentOrchestrator` | ⚠️ 部分实现 | 类存在并提供 `IndependentStrategy` / `HybridStrategy` / `DebateStrategy` / `CritiqueStrategy` 等策略；但 `new MultiAgentOrchestrator` 只出现在 `AgentRuntime` 里，而 `AgentRuntime` 只被 `aethercode-evals` 的 `DeepAgentsSystem` 使用，**不在五个同名 `Main.java` 与 `DaemonRunner` 这些入口上** |
| 执行循环：观察 → 思考 → 行动 → 反思（§6.1） | `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/runtime/AgentRuntime.java` 的 `AgentRuntime` | ⚠️ 部分实现 | 有运行时的步数上限与迭代概念，但同上的可达性限制：**生产入口上跑不到这条链路** |
| 规划模块（§6.1、§7.2） | `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/plan/GlobalPlan.java` 的 `GlobalPlan`、`aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/plan/HierarchicalExecutor.java` 的 `HierarchicalExecutor` | ✅ 已实现 | 由 `PaperCompatRpc` 构造、经 `DaemonRunner` 注册的 `paperCompat.plan.executeSequence` 暴露，**是生产在跑的**；`GlobalPlan.of` 在构造时校验末位必须是 `Skill.FINISH`，与论文「规划先于行动」的分工一致 |
| 记忆系统：短期／长期／情景／语义（§6.1、§7.3） | `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/LayeredMemoryStore.java` 的 `LayeredMemoryStore`；`aethercode/aethercode-memory/src/main/java/org/aethercode/memory/SessionMemoryStore.java` 的 `SessionMemoryStore` | ✅ 已实现 | 在 `DaemonRunner.buildMemoryStore` 里构造并挂到 `MemoryLifecycle` 与 `AetherCodeMethods`；会话级（短期）、项目级（长期）与经验条目（情景）三层都有对应接口 |
| 记忆增强：压缩与演化（§8.3） | `aethercode/aethercode-memory/src/compression.ts` 的 `shouldTriggerCompression`、`buildCompressionPrompt`、`applyCompression`；`aethercode/aethercode-memory/src/evolution.ts` 的 `consolidateProjectChanges`、`forgetProjectChanges` | ✅ 已实现 | `aethercode/aethercode-memory/src/index.ts` 统一 re-export，TUI 通过 `await import("aethercode-memory")` 动态引入，**生产可达**；这正对应论文「记忆增强弥补上下文窗口局限」 |
| 评估与基准适配（§9.1、§9.2） | `aethercode/aethercode-evals/src/main/java/org/aethercode/evals/benchmarks/BenchmarkAdapter.java` 的 `BenchmarkAdapter` | ❌ 没有 | 接口与若干实现（MMLU、HumanEval、SWE-bench、AgentInstruct 适配器）**都在仓库里**，但 `src/main` 内**未找到生产构造点**；且这些是**静态基准适配器**，没有论文强调的「交互式、多轮、部分可观测」评测编排 |
| 过程导向指标：token 消耗与工具调用效率（§9.2） | `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/perf/TokenCounter.java` 的 `TokenCounter` | ⚠️ 部分实现 | 有 token 计数组件，但**没有「按方法分组」的效率对比报表**，也没有工具调用效率与成本／质量平衡这两类论文指标 |
| 可验证推理与自我纠错（§11.1） | `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/verifier/RedFlagDetector.java` 的 `RedFlagDetector` | ✅ 已实现 | 在 `PaperCompatRpc` 里构造、由 `DaemonRunner` 注册的 `paperCompat.redflag.inspect` 暴露，**是生产在跑的**；但它判的是**代码红旗**，不是论文意义上的「推理过程可验证性」 |
| TypeScript 侧 | `aethercode/aethercode-memory/src/evolution.ts`、`aethercode/aethercode-memory/src/skill-store.ts`、`aethercode/aethercode-memory/src/feedback-store.ts` | ✅ 已实现 | `aethercode-memory/src/index.ts` 统一 re-export 且被 TUI 动态引入，**生产可达**；覆盖了论文 §8.3 记忆增强与 §7.3 程序性记忆的一部分 |

## 兼容实现候选

| 候选类 / 接口 | 用途 | 建议位置 | 现状 |
|---|---|---|---|
| 交互式评测任务的适配层 | 论文 §9.1：评测需要多轮、部分可观测、含时间动力学的环境，而不是静态问答集 | `aethercode/aethercode-evals/src/main/java/org/aethercode/evals/benchmarks/BenchmarkAdapter.java` 的 `BenchmarkAdapter` | 接口**已存在**，现有实现面向静态基准；**缺的是「环境状态 + 多轮交互 + 时间约束」这一层抽象** |
| 过程导向指标的聚合器 | 论文 §9.2：token 消耗、工具调用效率、成本与质量平衡 | `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/perf/TokenCounter.java` 的 `TokenCounter` | 计数组件**已存在**，**缺的是把这些量与成功率放在同一张报表里的聚合器** |
| 数据集缺口的登记表 | 论文 §9.3 的表 7 逐个标注了每个公开数据集的已知局限（语言多样性不足、含文化偏置、安全维度不足等） | `aethercode/aethercode-evals/src/main/java/org/aethercode/evals/benchmarks/BenchmarkTask.java` 的 `BenchmarkTask` | 任务载体**已存在**，**缺的是「这个数据集的已知短板」这一字段**——它决定了能不能拿它当回归基线 |
| 自我改进循环的挂载点 | 论文 §11.1：把失败反思写回提示／工具描述 | `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/verifier/MirrorReflector.java` 的 `MirrorReflector` | 反思类组件**已存在**，但 `new MirrorReflector` 只出现在其自身文件，**未找到生产调用方** |

## 教训

- **综述的价值在「方法论可复核」，不在结论醒目**——这篇最值得抄的是 §3.5：八个预定义维度 × 四位作者独立 0/1/2 打分 × 门槛 ≥48 × 分歧讨论到共识，**把「我读了 108 篇」变成可审计的流程**。
- **数字要自己数一遍**——旧稿写「15 个国家」，表 3 实为 13 个；旧稿的七个 RQ 编号对应关系与 PDF 完全不同。抄综述时**编号是最容易出错的地方**。
- **评估范式的迁移是硬趋势**：静态问答基准正在让位于「多轮、部分可观测、带时间动力学」的交互式基准；同理，指标正从最终成功率扩展到**过程量**（token、工具调用效率、成本／质量平衡、推理内部一致性）。只报成功率的评测会越来越没有说服力。
- **工具集成是自主性的主驱动力**——论文对 RQ2 的结论很直接：没有外部工具，LLM 智能体就只是语言模型。
- **基准数据集自带「已知短板」，选型时要连短板一起看**——论文为 68 个数据集逐个标注局限（语言多样性不足、任务多样性有限、含文化偏置、时序覆盖有限、安全维度不足、工具特定偏置……），这是一份可以直接照搬的**数据集选型清单**。
- **专用衍生模型是性价比最高的路线**——CodeLLaMA、ToolLLaMA 说明**任务特定预训练可以不完整重训就换来领域专长**，不必从头训。
- **综述的「未来方向」要当成待办清单读**——本文的十个方向里，「可验证推理」「自我改进」「人机共生」三条与本仓的工作直接相关，可以直接当路线图用。
