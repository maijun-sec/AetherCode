# From Language to Action: A Review of Large Language Models as Autonomous Agents and Tool Users — 全文中文翻译

> **译者按**: 本译文以 `reference/papers/planning-reasoning/from-language-to-action-llm-agents-2508.17281.pdf`（4,283,675 字节，38 页，首页水印 `arXiv:2508.17281v2 [cs.CL] 28 Oct 2025`）为底本。
>
> **早期稿已并入本规范译稿**。本目录下原有的 `from-language-to-action-llm-agents-2508.17281_中文翻译.md`（30,810 字节）内容更完整，已作为**译文素材**逐节并入本文件的「原文（摘译）+ 译文」结构；并入后**逐节确认覆盖面不少于早期稿**，随后该早期稿已按可恢复方式移除（移除动作见交付报告）。
>
> **早期稿中 PDF 查不到的内容不予保留**，具体省略如下：
>
> 1. **§3.1 的七个研究问题**：早期稿写的是「RQ1 最新进展／RQ2 认知机制／RQ3 提示微调记忆／RQ4 工具策略／RQ5 评估／RQ6 真实应用／RQ7 挑战」，与 PDF 原文**编号对应关系完全不同**，已按 PDF 原文替换。
> 2. **§3.2 的检索来源**：早期稿写「IEEE Xplore、ACM Digital Library、arXiv、SpringerLink、ScienceDirect、Scopus 与 Google Scholar」，PDF 实际列的是 NeurIPS、ICML、ICLR、ACL、EMNLP、AAAI、EAAI、CVPR、ICCV、ACM、Nature Machine Intelligence、NPJ Digital Medicine、ACM Transactions、IEEE Transactions 与 AI 类期刊，已替换。
> 3. **§3.3 的纳入／排除标准**：早期稿各少列一条（PDF 为 IC1–IC6、EC1–EC5），已补全。
> 4. **表 3 的国家数**：早期稿写「15 个国家」，表 3 实为 **13 个国家 / 地区**，已订正。
> 5. **§7.3 的 G-Memory 与 CAIM**：PDF 全文**没有**这两个名字；该节实际讨论的是 REMEMBERER、AVATAR 的 "Memory Bank"、Star-Agents 的 "Instruction Memory Bank"、STEVE-EYE 的情节式重提示、AGENTBENCH 的扩展历史、CogAgent 的外部截图与潜在权重集成、机器人滚动日志、上下文中的先前工具输出、协商本体等，已改写。
> 6. **§9.1 的基准表**：早期稿表中的 WebArena、SWE-bench、MINT、GAIA、τ-bench、AgentBench 等在 PDF 中**查不到**（PDF 用的是 AgentBoard 而非 AgentBench）；PDF 实际点名的基准是 TIME-ARENA、AndroidArena、RE-Bench、Overcooked-AI、ALFRED、WebShop、ToolBench + ToolEval、IN3、OEDD、SOTOPIA-π + SOTOPIA-EVAL、AgentBoard、TRIAGE AGENT，已替换。
> 7. **§9.2 的指标表与「论文公式 5-23」**：PDF 中**没有任何编号公式**，也没有 SuccessRate / ToolSelAcc / RecoveryRate / WorstSuc 这些指标名，指标是以散文方式描述的，已改为 PDF 原意。
> 8. **§9.3 的数据集分类清单**：早期稿那份「推理／问答／工具／代码／多模态／个性化／安全」七类清单（含 HARP、LogiQA、TriviaQA、CoQA、QuAC、SQuAD、API-Bank、ToolQA、Glaive、CodeContests、APPS、RepoBench、MMMU、MM-Vet、SEED-Bench、MathVista、Video-MME、PersonalDialog、PERSONA-CHAT、AdvBench 等名目）在 PDF 中**多数查不到**；PDF 的表 7 是逐条带「已知局限」标注的 68 个数据集，本版按表 7 呈现，并注明该表为节选。
> 9. **§5、§6.3 的若干框架名**：SayCan、RT-2、Cicero、MRKL、Agentic RAG、Codex、AutoGPT、BabyAGI、CrewAI、MedAgents、AgentClinic、MEDCO、TradingGPT、StockAgent、Alpha-GPT、Gemini Robotics、PitchQuest 等在 PDF 中**均无对应**（PaLM-E 只作为参考文献 [136] 出现），已删除或替换为 PDF 实际列举的系统。
> 10. **补充图表小节的图片链接**：早期稿引用的 `images/from-language-to-action-llm-agents-2508.17281/*.png` **在本仓并不存在**，本版不保留这些失效链接，改为保留 PDF 的图题与图注文字。>
> 章节结构照 PDF 目录：一、引言；二、相关工作；三、方法论（3.1–3.5）；四、基座 LLM（4.1–4.2）；五、外部工具集成（5.1–5.3）；六、智能体框架（6.1–6.3）；七、推理、规划与记忆（7.1–7.3）；八、提示、微调与记忆增强（8.1–8.4）；九、评估与基准（9.1–9.3）；十、讨论；十一、未来方向（11.1–11.3）；十二、结论。表 1–表 4 与图 1–图 7 的标题、图注与数字按 PDF 保留，未作四舍五入。

- **ArXiv**: 2508.17281v2 [cs.CL]
- **作者**: Sadia Sultana Chowa\*、Riasad Alvi、Subhey Sadi Rahman、Md Abdur Rahman、Mohaimenul Azam Khan Raiaan\*†、Md Rafiqul Islam、Mukhtar Hussain、Sami Azam\*†（\* 通讯作者；† 同等指导）
- **机构**: ¹ 达卡国际机场大学计算机科学与工程系；² 达卡联合国际大学计算机科学与工程系；³ 澳大利亚查尔斯达尔文大学科学与技术学院
- **发表**: 2025 年 10 月 28 日（v2）。PDF 未标注录用状态
- **PDF**: 4,283,675 字节 · 38 页
- **配套材料**: https://github.com/mak-raiaan/LLMAgentsReview（108 篇入选论文的完整主题评分见补充材料表 S1）
- **关键词**: Large Language Models; Multi-Agents; Reasoning; Evaluation; Generative AI

---

## 摘要 (Abstract)

**原文**:

> The pursuit of human-level artificial intelligence (AI) has significantly advanced the development of autonomous agents and Large Language Models (LLMs). LLMs are now widely utilized as decision-making agents for their ability to interpret instructions, manage sequential tasks, and adapt through feedback.
>
> This review examines recent developments in employing LLMs as autonomous agents and tool users and comprises seven research questions. We only used the papers published between 2023 and 2025 in conferences of the A* and A-ranked and Q1 journals. A structured analysis of the LLM agents' architectural design principles, dividing their applications into single-agent and multi-agent systems, and strategies for integrating external tools is presented. In addition, the cognitive mechanisms of LLMs, including reasoning, planning, and memory, and the impact of prompting methods and fine-tuning procedures on agent performance are also investigated. Furthermore, we have evaluated current benchmarks and assessment protocols and provided an analysis of 68 publicly available datasets to assess the performance of LLM-based agents in various tasks. In conducting this review, we have identified critical findings on verifiable reasoning of LLMs, the capacity for self-improvement, and the personalization of LLM-based agents. Finally, we have discussed ten future research directions to overcome these gaps.

**译文**:

追求人类水平人工智能（AI）的进程显著推进了自主智能体与大语言模型（LLM）的发展。由于具备解释指令、管理序列化任务、并通过反馈适应的能力，LLM 如今被广泛用作决策智能体。

本综述考察把 LLM 用作自主智能体与工具使用者的最新进展，包含**七个研究问题**。我们只采用 **2023 至 2025 年间**发表于 **A\* 与 A 级会议以及 Q1 期刊**的论文。文中给出了对 LLM 智能体**架构设计原则的结构化分析**，把其应用划分为**单智能体与多智能体系统**，并讨论**集成外部工具的策略**。此外，还研究了 LLM 的**认知机制**（包括推理、规划与记忆），以及**提示方法与微调流程对智能体性能的影响**。进一步地，我们评估了当前的基准与评估协议，并对 **68 个公开可用的数据集**做了分析，以评估基于 LLM 的智能体在各类任务中的表现。在本次综述中，我们识别出关于 LLM **可验证推理**、**自我改进能力**以及**基于 LLM 的智能体个性化**的关键发现。最后，我们讨论了**十个未来研究方向**，以弥补这些空白。

---

## 1 引言 (Introduction)

**原文**:

> Large language models (LLMs) have become central in artificial intelligence (AI) research due to their strong human-like ability to understand, generate, and reason in natural language [1,2]. LLMs were used primarily as tools to serve as text generators or understanding modules within a larger application. However, further techniques such as few-shot prompting [3], chain-of-thought (CoT) prompting [4], and self-ask prompting [5] demonstrated how the potential of LLMs could be improved through smart prompting and input pattern design. Beyond conventional natural language processing (NLP) tasks, LLMs are now serving as autonomous agents and intelligent tools. They are embedded into increasingly complex workflows where they perform planning, decision making, and tool interaction in various real-world applications, including research assistance [6], software development [7], drug discoveries [8], multi-robot systems [9], clinical support [10], game simulation [11] and scientific simulations [12].
>
> LLMs as agents can observe their environment, make decisions, and take actions. Within this paradigm, single-agent LLM systems have demonstrated promising performance in decision-making tasks. Single-agent systems such as Reflexion [13], Toolformer [14], and ReAct [15] showed how models can operate in decision loops that involve planning, memory, and tool use. However, they often struggle in dynamic environments that require simultaneous context tracking, external memory integration, and adaptive tool usage [16,17].
>
> To address these limitations, the concept of multi-agent LLM systems has gained increasing attention. In such systems, multiple LLMs interact as specialized agents, each with distinct roles or goals, collaborating to solve more complex tasks than a single agent can manage. Through structured communication, reflective reasoning, and explicit role assignments in simulated settings, multi-agent LLMs exhibit capabilities such as consensus building, uncertainty-aware planning, and autonomous tool interaction [18–20]. Examples such as MetaGPT [21], CAMEL [22], AgentBoard [23], AutoAct [24], and ProAgent [25] showcase how cooperative agents execute role-specific instructions and coordinate plans, while Generative Agents [12] simulate human-like behaviors in interactive environments.
>
> Moreover, LLMs as agents and tools now demonstrate massive potential in AI, and the demand to understand their evolving roles has intensified. Therefore, a systematic review of its recent advancement, a discussion of the remaining gaps, and a research direction for future advancements are essential to advance the field. With this focus, this survey provides a comprehensive and structured overview of current capabilities and system designs. We investigate the architectural foundations that enable agent-like behavior in LLMs, analyze how they interact with external tools, discuss the key limitations of current approaches, and highlight the remaining open challenges. Through this survey, our objective is to map the landscape of this emerging field and to offer a solid foundation for future research and development.
>
> Our key contributions are summarized as follows.
>
> • We conduct a comprehensive review of recent advancements in using LLMs as agents and tool users, with an explicit taxonomy that describes their architectures, frameworks, and interaction paradigms.
>
> • We examine LLM reasoning, planning, and memory capabilities, and analyze how prompting, fine-tuning, and memory enhancement enhance agentic performance.
>
> • We critically review current evaluation methods and benchmarks for LLM agents and tool users.
>
> • We identify fundamental challenges, including alignment, reliability, and generalization, and outline promising research avenues to advance the robustness and intelligence of LLM agents.
>
> The rest of the review is organized as follows. Section 2 presents related works, identifying gaps in existing surveys and situating our contribution. Section 3 outlines the methodology, including research questions, selection criteria, and search strategies. Section 4 explores the baseline LLMs used in agentic LLM systems. Section 5 focuses on tool integration across LLM agent workflows. Section 6 reviews frameworks for building LLM agents. Section 7 examines the cognitive mechanisms of reasoning, planning, and memory. Section 8 analyzes the impact of prompting, fine-tuning, and memory augmentation. Section 9 reviews evaluation methods, benchmarks, and datasets. Section 10 discusses the key findings. Section 11 outlines future research directions. Section 12 concludes the review.

**图 1**：本综述所用分类法总览（12 个章节 + 7 个 RQ 的树状图）。

**表 1**：现有 LLM 智能体与工具使用综述按关键研究问题（RQs）的对比分析。

| Papers | RQ1 | RQ2 | RQ3 | RQ4 | RQ5 | RQ6 | RQ7 |
|---|---|---|---|---|---|---|---|
| Ferrag et al. [26] | ✗ | ✓ | ✓ | ✓ | ✗ | ✓ | ✓ |
| Li et al. [27] | ✗ | ✓ | ✓ | ✓ | ✗ | ✗ | ✓ |
| Xu et al. [28] | ✓ | ✓ | ✗ | ✓ | ✗ | ✓ | ✓ |
| Xi et al. [29] | ✓ | ✓ | ✓ | ✓ | ✗ | ✗ | ✓ |
| Wang et al. [30] | ✗ | ✓ | ✓ | ✓ | ✗ | ✓ | ✓ |
| Guo et al. [31] | ✗ | ✓ | ✓ | ✗ | ✗ | ✓ | ✓ |
| Cheng et al. [32] | ✗ | ✓ | ✓ | ✓ | ✗ | ✓ | ✓ |
| **Ours** | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |

**译文**:

由于具备强大的类人自然语言理解、生成与推理能力，大语言模型（LLM）已成为人工智能（AI）研究的重心 [1,2]。LLM 最初主要作为工具，充当更大应用中的文本生成器或理解模块。然而，少样本提示 [3]、思维链（CoT）提示 [4] 与自问（self-ask）提示 [5] 等技术表明，通过巧妙的提示与输入模式设计可以进一步释放 LLM 的潜力。超越常规的自然语言处理（NLP）任务，LLM 如今正作为自主智能体与智能工具发挥作用：它们被嵌入越来越复杂的工作流，在研究辅助 [6]、软件开发 [7]、药物发现 [8]、多机器人系统 [9]、临床支持 [10]、游戏仿真 [11] 与科学仿真 [12] 等各类真实应用中执行规划、决策与工具交互。

作为智能体的 LLM 能够观察环境、做出决策并采取行动。在这一范式内，单智能体 LLM 系统在决策任务上展现了可观的性能。Reflexion [13]、Toolformer [14] 与 ReAct [15] 等单智能体系统展示了模型如何在涉及规划、记忆与工具使用的决策循环中运转。然而，在**同时要求上下文跟踪、外部记忆集成与自适应工具使用**的动态环境中，它们常常力不从心 [16,17]。

为应对这些局限，多智能体 LLM 系统的概念获得了越来越多的关注。在这类系统中，多个 LLM 作为专门化智能体交互，各自拥有不同的角色或目标，协作解决单个智能体难以驾驭的更复杂任务。通过结构化通信、反思推理以及在模拟环境中的显式角色分配，多智能体 LLM 展现出共识构建、不确定性感知规划与自主工具交互等能力 [18–20]。MetaGPT [21]、CAMEL [22]、AgentBoard [23]、AutoAct [24] 与 ProAgent [25] 等例子展示了协作型智能体如何执行角色特定指令并协调计划；Generative Agents [12] 则在交互环境中模拟类人行为。

此外，LLM 作为智能体与工具如今在 AI 中展现出巨大潜力，理解其不断演变的角色的需求也随之加剧。因此，对近期进展做系统综述、讨论尚存的空白、并为未来进展指出研究方向，对推进这一领域是必要的。以此为重点，本综述提供了对当前能力与系统设计的全面、结构化概览：我们考察使 LLM 具备类智能体行为的架构基础，分析它们如何与外部工具交互，讨论当前方法的关键局限，并突出尚存的开放挑战。通过本综述，我们的目标是绘制这一新兴领域的版图，并为未来的研究与开发提供坚实基础。

**本文的关键贡献**概括如下：

- 对把 LLM 用作智能体与工具使用者的近期进展做了全面综述，并给出一套明确的分类法，描述它们的架构、框架与交互范式。
- 考察 LLM 的推理、规划与记忆能力，并分析提示、微调与记忆增强如何提升智能体化性能。
- 批判性综述 LLM 智能体与工具使用的当前评估方法与基准。
- 识别出对齐、可靠性与泛化等根本性挑战，并勾勒出可提升 LLM 智能体健壮性与智能性的研究路径。

全文结构如下：第 2 节相关工作，识别既有综述的空白并定位本文贡献；第 3 节方法论，涵盖研究问题、选择标准与检索策略；第 4 节考察智能体化 LLM 系统所用的基座 LLM；第 5 节聚焦 LLM 智能体工作流中的工具集成；第 6 节回顾构建 LLM 智能体的框架；第 7 节考察推理、规划与记忆这些认知机制；第 8 节分析提示、微调与记忆增强的影响；第 9 节回顾评估方法、基准与数据集；第 10 节讨论关键发现；第 11 节勾勒未来研究方向；第 12 节总结全文。

---

## 2 相关工作 (Related Work)

**原文 (摘译)**: 本节回顾七篇既有综述并指出其缺口。Ferrag et al. [26] 给出基于 LLM 的智能体基础分类法，描述推理、规划与工具使用能力，编目超过 60 个基准并系统回顾框架；Li et al. [27] 把智能体架构模块化为「大脑、感知与行动」，包含推理、规划与工具交互；Wang et al. [30] 组织了整合推理、记忆、规划与行动控制等核心模块的统一智能体框架，其综述评述能力获取策略并讨论 LLM 智能体如何与外部工具交互；Guo et al. [31] 考察基于 LLM 的多智能体系统，分类常见架构与通信策略、工具集成，并通过基准评估智能体交互；Cheng et al. [32] 分析单智能体与多智能体环境中的推理、规划、记忆与工具使用机制，探索架构选择、提示与微调技术、基准方法学，并指出适应性、鲁棒性与评估保真度方面的局限。
论文的判断是：既有综述虽在理解 LLM 智能体（尤其在工具使用与架构上）上进展显著，但在**多智能体框架中基座 LLM 的选择**、**提示与微调的影响**以及**推理、记忆与评估的统一处理**上仍有明显空白。表 1 按七个 RQ 结构化呈现了这个对比。论文进一步指出：既有研究多强调「在 LLM 智能体工作流中集成外部工具」（即 RQ2），而**基座 LLM 使用**、**提示／微调／记忆增强的影响**这类基础维度得到的关注相对有限。为此作者提出自己的分类法（表 2），把领域组织为核心方法学、智能体能力、领域特定应用、评估与安全，以及人机交互。

**译文**:

本节回顾并定位既有综述。Ferrag 等给出基于 LLM 的智能体基础分类法；Li 等把智能体架构模块化为「大脑、感知与行动」；Wang 等组织了整合推理、记忆、规划与行动控制的统一框架；Guo 等考察基于 LLM 的多智能体系统并分类其架构与通信策略；Cheng 等分析单／多智能体环境中的推理、规划、记忆与工具使用机制。

论文的判断是：既有综述在理解 LLM 智能体上进展显著，但在**多智能体框架中基座 LLM 的选择**、**提示与微调的影响**、**推理、记忆与评估的统一处理**三处仍有明显空白。表 1 按七个 RQ 结构化呈现对比（RQ1 基座 LLM、RQ2 外部工具集成、RQ3 智能体框架、RQ4 推理规划记忆、RQ5 提示与微调、RQ6 评估与基准、RQ7 关切与局限）。既有研究多强调 RQ2，而基座 LLM 使用、提示／微调／记忆增强这类基础维度关注有限。为此作者提出表 2 的分类法，把领域组织为**核心方法学、智能体能力、领域特定应用、评估与安全，以及人机交互**五块。

---

## 3 方法论 (Methodology)

**原文 (摘译)**: 本研究用一套清晰而组织化的方法论探索 LLM 智能体这一不断演进的领域。分析由有针对性的 RQ 驱动，用以阐明这些智能体的基本结构、能力与环境。文献选择过程纳入了广泛的研究，聚焦基础结构、新方法与实践实现路径；入选文献的组织方式使人们能细致考察让 LLM 具备类智能体行为的新趋势、系统设计与机制。

**译文**:

本研究用一套清晰而组织化的方法论探索 LLM 智能体这一不断演进的领域。分析由有针对性的研究问题驱动，用以阐明这些智能体的基本结构、能力与环境。文献选择过程纳入了广泛的研究，聚焦基础结构、新方法与实践实现路径；入选文献的组织方式使人们能细致考察让 LLM 具备类智能体行为的新趋势、系统设计与机制。

---

### 3.1 研究问题 (Research questions)

**原文 (摘译)**: 本综述的主要目标是通过考察基本原理与真实应用来综合 LLM 智能体的当前状态。为此提出以下研究问题：

- **RQ1**: What core architectures and training mechanisms enable LLMs to exhibit agent-like behavior?
- **RQ2**: How do LLMs interface with external tools, and what frameworks or paradigms govern this interaction?
- **RQ3**: What are the key frameworks and systems for building single- or multi-agent ecosystems using LLMs?
- **RQ4**: In what ways can LLM agents demonstrate reasoning, planning, memory, and self-reflection, and how do they compare with classical agents?
- **RQ5**: How do prompting techniques, fine-tuning strategies, and memory augmentation impact the use and autonomy of tools in LLM agents?
- **RQ6**: How is the performance of LLM agents evaluated, and what are the key benchmarks, metrics, and methodologies for measuring agent intelligence?
- **RQ7**: What are the main challenges, limitations, and ethical concerns associated with the development and deployment of LLM-based agents?

论文随后逐条解释：RQ1 看重让 LLM 从被动语言模型成长为主动智能体的基础结构与训练方法；RQ2 考察 LLM 智能体如何与环境交互，聚焦**引导其行动的工具集成方法**；RQ3 盘点创建与使用 LLM 智能体的软件框架与系统，提供实践应用方面的信息；RQ4 考察与 LLM 智能体类似的认知功能（推理、规划、记忆）；RQ5 探索提示、微调与记忆增强等优化方法如何影响智能体的独立性与有效性；RQ6 处理评估这一关键领域，调研用于验证智能体能力、并对照既定标准或人类表现衡量其有效性的基准与指标；最后 RQ7 通过考察伴随自主智能体兴起的可靠性、安全与潜在滥用等内在挑战、风险与伦理考量，提供批判性视角。

**译文**:

本综述的主要目标是通过考察基本原理与真实应用来综合 LLM 智能体的当前状态。为此提出七个研究问题：

- **RQ1**：什么核心架构与训练机制让 LLM 展现出类智能体行为？
- **RQ2**：LLM 如何与外部工具对接，由哪些框架或范式支配这种交互？
- **RQ3**：用 LLM 构建单智能体或多智能体生态的关键框架与系统有哪些？
- **RQ4**：LLM 智能体以哪些方式展现推理、规划、记忆与自我反思，与经典智能体相比如何？
- **RQ5**：提示技术、微调策略与记忆增强如何影响 LLM 智能体对工具的使用与自主性？
- **RQ6**：LLM 智能体的性能如何被评估，衡量智能体智能的关键基准、指标与方法学是什么？
- **RQ7**：与 LLM 智能体的开发部署相关的主要挑战、局限与伦理关切是什么？

这些 RQ 意在提供对该领域的多面分析：RQ1 看让 LLM 从被动语言模型成长为主动智能体的基础结构与训练方法；RQ2 考察智能体如何与环境交互，聚焦**引导其行动的工具集成方法**；RQ3 盘点创建与使用 LLM 智能体的软件框架与系统；RQ4 考察与经典智能体类似的认知功能；RQ5 探索优化方法如何影响智能体的独立性与有效性；RQ6 处理评估这一关键领域，调研用于验证智能体能力并对照既定标准或人类表现的基准与指标；RQ7 通过考察可靠性、安全与潜在滥用等内在挑战、风险与伦理考量，提供批判性视角。

---

### 3.2 检索策略 (Search strategies)

**原文 (摘译)**: **检索来源**——文献检索聚焦 AI、机器学习与自然语言处理领域高影响力期刊与会议论文集中的同行评议出版物，主要来源包括 NeurIPS、ICML、ICLR、ACL、EMNLP、AAAI、EAAI、CVPR、ICCV、ACM、Nature Machine Intelligence、NPJ Digital Medicine、ACM Transactions、IEEE Transactions 以及 AI 类期刊。这些场所被选中是因为它们对 LLM 与基于智能体的系统的近期进展有可靠的覆盖。检索范围为 **2023 年至当前**，以捕捉这一快速变动领域的最新进展。**检索词**——一组聚焦 LLM 与自主智能体交叉点的检索词："Large Language Model agents"、"LLM-based agents"、"multi-agent LLM systems"、"tool-augmented LLMs"、"LLM planning and reasoning"、"LLM self-reflection"、"autonomous LLM agents"、"communicative LLM agents"、"LLM agent frameworks"、"embodied LLM agents"、"LLM tool integration"。这些词随后依据文献中找到的关键词与文献中显现的新趋势逐步精炼。

**译文**:

**检索来源**：文献检索聚焦 AI、机器学习与自然语言处理领域高影响力期刊与会议论文集中的同行评议出版物，主要来源包括 NeurIPS、ICML、ICLR、ACL、EMNLP、AAAI、EAAI、CVPR、ICCV、ACM、Nature Machine Intelligence、NPJ Digital Medicine、ACM Transactions、IEEE Transactions 以及 AI 类期刊。检索范围为 2023 年至当前。

**检索词**：一组聚焦 LLM 与自主智能体交叉点的检索词——"Large Language Model agents"、"LLM-based agents"、"multi-agent LLM systems"、"tool-augmented LLMs"、"LLM planning and reasoning"、"LLM self-reflection"、"autonomous LLM agents"、"communicative LLM agents"、"LLM agent frameworks"、"embodied LLM agents"、"LLM tool integration"；这些词随后依据文献中找到的关键词与新出现的趋势逐步精炼。

---

### 3.3 选择标准 (Selection criteria)

**原文 (摘译)**: 为编制本综述的最终文章清单，作者设立了一套严格的纳入与排除标准检查表，关键的纳入／排除标准见图 2。

- **纳入标准（IC）**：IC1——研究涉及用 LLM 做推理、规划或决策的智能体或多智能体系统的设计、实现或评估；IC2——发表于声誉良好的 AI、计算机科学或领域相关期刊／会议，或被广泛引用的 arXiv 预印本；IC3——发表于 **2023 至 2025 年**之间，以确保捕捉到近期进展；IC4——展示至少一项核心智能体能力；IC5——可通过开放获取来源或学术数据库获得全文；IC6——文章以英文撰写。
- **排除标准（EC）**：EC1——仅把 LLM 用于基础 NLP 任务，没有自主智能体框架或环境交互；EC2——非学术来源，或落在 AI／LLM／计算机科学领域之外；EC3——纯理论工作，缺少实证评估、框架实现或系统细节；EC4——研究聚焦 LLM 架构或预训练，而非其在智能体行为中的应用；EC5——不引入 LLM 的传统 AI 智能体研究。

**图 2**：文章选择的纳入与排除标准流程。

**译文**:

为编制最终文章清单，作者设立了一套严格的纳入与排除标准检查表（图 2）：

- **纳入标准**：涉及用 LLM 做推理、规划或决策的智能体／多智能体系统的设计、实现或评估；发表于声誉良好的 AI、计算机科学或领域相关期刊／会议，或被广泛引用的 arXiv 预印本；发表于 2023 至 2025 年之间；展示至少一项核心智能体能力；可通过开放获取来源或学术数据库获得全文；以英文撰写。
- **排除标准**：仅把 LLM 用于基础 NLP 任务而没有自主智能体框架或环境交互；非学术来源或落在 AI／LLM／计算机科学领域之外；纯理论工作，缺少实证评估、框架实现或系统细节；研究聚焦 LLM 架构或预训练而非其在智能体行为中的应用；不引入 LLM 的传统 AI 智能体研究。

---

### 3.4 文章选择 (Article selection)

**原文 (摘译)**: 作者系统回顾了智能体化 LLM 系统及这类系统中集成工具所扮演的角色。文章从 A\* 与 A 级会议以及一线 Q1 期刊中选出。图 3(a) 给出所选文章在会议与期刊间的分布，图 3(b) 给出 2023 至 2025 年的逐月发表趋势：**108 篇**入选，其中 **A\* 会议 75 篇、A 级会议 4 篇、Q1 期刊 29 篇**；按年为 **2023 年 11 篇、2024 年 49 篇、2025 年 15 篇**。表 3 给出地理分布，显示中国与美国贡献了绝大多数。

**表 3：智能体化 LLM 研究的出版物地理分布**

| Country | Number of papers | Country | Number of papers |
|---|---|---|---|
| China | 46 | Austria | 1 |
| USA | 42 | Korea | 1 |
| Germany | 5 | Denmark | 1 |
| UK | 3 | Ireland | 1 |
| Canada | 3 | Sweden | 1 |
| Singapore | 2 | Italy | 1 |
| | | Switzerland | 1 |

**译文**:

作者系统回顾了智能体化 LLM 系统以及这类系统中集成工具所扮演的角色，文章从 A\* 与 A 级会议以及一线 Q1 期刊中选出。图 3(a) 给出所选文章在会议与期刊间的分布，图 3(b) 给出 2023 至 2025 年的逐月发表趋势。**108 篇**入选：A\* 会议 75 篇、A 级会议 4 篇、Q1 期刊 29 篇；按年为 2023 年 11 篇、2024 年 49 篇、2025 年 15 篇。表 3 的地理分布显示中国与美国贡献了绝大多数——合计 **13 个国家 / 地区**。

---

### 3.5 文章选择的主题评分 (Thematic scoring for article selection)

**原文 (摘译)**: 本综述共纳入 **108 篇**论文。为保证选择过程系统而客观，每篇论文都用一套结构化的主题评分框架评估，量化其在**八个预定义维度**上的覆盖：聚焦 LLM 智能体化行为；自主性训练机制；与外部工具或环境的交互；单／多智能体系统框架；推理、规划、记忆或自我反思；提示、微调或记忆增强；智能体化性能的评估指标与基准；挑战、局限与伦理考量。每个维度按 0、1 或 2 打分（0 表示「无」，1 表示「部分」，2 表示「是」），由每位合著者给出，**每个问题的分数是四位合著者的累积分，每题最高 8 分**（例如一位给 2、一位给 1、一位给 0、一位给 2，则该题主题分为 5）。随后把八个维度的分数求和得到每篇论文的总分，**最高可能为 64 分**；总分越高被视为覆盖越全面，**所有入选论文都满足最低纳入门槛（总分 ≥ 48）**。评分由**四位在 LLM 与自主系统方面有专长的合著者独立完成**，评分分歧通过讨论直至达成共识，从而保证高可靠性与可复现性。这种结构化做法使文献综合透明而客观，并能凸显方法学趋势、关键贡献与研究空白。全部 108 篇论文的完整主题评分见补充材料表 S1。

**译文**:

本综述共纳入 108 篇论文。为保证选择过程系统而客观，每篇论文都用一套结构化的主题评分框架评估，量化其在**八个预定义维度**上的覆盖：聚焦 LLM 智能体化行为；自主性训练机制；与外部工具或环境的交互；单／多智能体系统框架；推理、规划、记忆或自我反思；提示、微调或记忆增强；智能体化性能的评估指标与基准；挑战、局限与伦理考量。

每个维度按 0／1／2 打分（无／部分／是），由每位合著者给出，每个维度的分数是四位合著者的累积分、满分 8 分；八个维度求和得到总分，满分 **64**，**入选门槛为总分 ≥ 48**。评分由四位在 LLM 与自主系统方面有专长的合著者**独立完成**，分歧通过讨论直至共识。全部 108 篇的完整评分见补充材料表 S1。

---

## 4 智能体框架的基座 LLM (Baseline LLMs for agent frameworks)

**原文 (摘译)**: LLM 智能体的架构与功能**根本上与其底层语言模型相关** [10, 32, 123]；所选的基座模型最终决定智能体**可达到的性能水平、相关成本与适配灵活性** [31,105,123]。作者的发现揭示了**专有模型的广泛使用**与**竞争性开源模型日益增长的使用** [41, 68, 87, 95, 104]。

**译文**:

LLM 智能体的架构与功能根本上与其底层语言模型相关；所选的基座模型最终决定智能体可达到的性能水平、相关成本与适配灵活性。作者的发现揭示了专有模型的广泛使用与竞争性开源模型日益增长的使用。

---

### 4.1 专有 LLM (Proprietary LLMs)

**原文 (摘译)**: **GPT 家族**（特别是 GPT-4 及其变体）仍是智能体实现中**最广泛采用的基础** [104]——作为核心决策组件或评估新技术的参考基线。综述统计：GPT-4 或其变体被约 **55 项研究**使用，GPT-3.5 被约 **23 项研究**使用；其他变体包括 Text-DaVinci-003、GPT-2、o1-preview、o1-mini 等。GPT 变体承担三种角色：第一，作为**黄金标准的消融参照**；第二，作为与开源模型协作的**多智能体伙伴**；第三，作为智能体栈中的**主要推理模块**。除 OpenAI 模型外，Anthropic 的 **Claude 3 系列**是突出的专有替代品 [23, 40, 59, 90]，以超长上下文、安全优先的强指令遵循著称；Google 的 **Gemini** 在**超长上下文推理与文档级规划**上表现突出。此外，Mistral-medium-2312 [101]、Chinchilla-LM (70B) [122] 与 HyperCLOVA (82B) [78] 也在本综述的 LLM 智能体范围内。

**表 4：智能体化 LLM 研究的专有 LLM 概览**

| 提供方 | 模型变体 | 主要应用 | 关键差异 |
|---|---|---|---|
| OpenAI | GPT-4、GPT-3.5、GPT-2、Text-DaVinci-003、Code-DaVinci-002、o1-preview、o1-mini | 核心推理、规划、基准参考、多智能体协作、具身智能体 | 多模态、工具使用／智能体、高级推理 |
| Anthropic | Claude 1、2、3 Opus、3.5、3.7 Sonnet、3 Haiku | 基准测试、时序学习、幻觉检测、研发对比、行为引出 | 超长上下文、安全优先对齐、强指令遵循 |
| Google DeepMind | Gemini 1.0 Pro、Gemini 1.5 Pro、PaLM 2、FLAN-T5 | 智能体开发、注意力分散推理、比较评估、企业智能体基础 | 原生多模态、百万 token 上下文、Google 生态集成 |
| 其他 | Mistral-medium-2312、Chinchilla-LM (70B)、HyperCLOVA (82B) | 基准任务、协作智能体、大规模智能体框架 | 推理高效小模型、数据高效扩展 |

**译文**:

GPT 家族（特别是 GPT-4 及其变体）仍是智能体实现中最广泛采用的基础——作为核心决策组件或评估新技术的参考基线。综述统计：GPT-4 或其变体被约 55 项研究使用，GPT-3.5 被约 23 项研究使用；其他变体包括 Text-DaVinci-003、GPT-2、o1-preview、o1-mini 等。GPT 变体承担三种角色：黄金标准的消融参照、与开源模型协作的多智能体伙伴、智能体栈中的主要推理模块。

除 OpenAI 模型外，Anthropic 的 Claude 3 系列是突出的专有替代品，以超长上下文与安全优先的强指令遵循著称；Google 的 Gemini 在超长上下文推理与文档级规划上表现突出。Mistral-medium-2312、Chinchilla-LM (70B) 与 HyperCLOVA (82B) 也在综述范围内（表 4）。

---

### 4.2 开源 LLM (Open-sourced LLMs for agentic applications)

**原文 (摘译)**: 用于智能体研究与开发的开源 LLM 格局正在**快速多样化**，得益于**可访问性、可复现性、成本效率与本地部署可行性**。LLaMA-2/3 [56, 58, 71, 83, 124]、Mistral [47,48,63,68,87,93,127]、Gemini [80,90]、Qwen、DeepSeek、Vicuna、WizardLM 与 GLM-4 越来越多地被用于**编码、规划与对话**。像 CodeLLaMA 与 ToolLLaMA 这样的**专用衍生模型**表明，**任务特定预训练可以在不完全重训的前提下产生领域专长**。对于受限环境，Phi-2、Phi-3.5 Mini [104]、Gemini-2B 与 Mistral-7B 更高效。此外，通过 CLIP、Stable Diffusion XL 与 VQ-GAN 实现的**多模态**让 LLM 智能体得以从文本走向视觉与界面自动化。

**译文**:

用于智能体研究与开发的开源 LLM 格局正在快速多样化，得益于可访问性、可复现性、成本效率与本地部署可行性。LLaMA-2/3、Mistral、Gemini、Qwen、DeepSeek、Vicuna、WizardLM 与 GLM-4 越来越多地被用于编码、规划与对话。像 CodeLLaMA 与 ToolLLaMA 这样的专用衍生模型表明，任务特定预训练可以在不完全重训的前提下产生领域专长。受限环境更适合 Phi-2、Phi-3.5 Mini、Gemini-2B 与 Mistral-7B。此外，通过 CLIP、Stable Diffusion XL 与 VQ-GAN 实现的多模态让 LLM 智能体得以从文本走向视觉与界面自动化。

---

## 5 跨 LLM 智能体的外部工具集成 (External Tool Integration Across LLM Agent)

**原文 (摘译)**: 工具的运用是**缓解 LLM 固定内部知识局限**的基本手段之一。这些工具让智能体得以取回实时数据并访问领域特定的专门知识库 [37,38,61,72,73]。

**译文**:

工具的运用是缓解 LLM 固定内部知识局限的基本手段之一——它们让智能体得以取回实时数据并访问领域特定的专门知识库。

---

### 5.1 知识锚定、网页搜索与结构化检索 (Usage of tools across knowledge grounding, web search, and structured retrieval)

**原文 (摘译)**: **集成网页搜索 API** 是为智能体配备实时数据检索能力、克服 LLM 知识局限**最常见也最标准的策略**；研究常使用 **Bing Search API、Google Search 与 DuckDuckGo** 来扩展智能体对最新在线内容的访问 [34,43,63,88]。这些工具常与结构化的外部知识源搭配：生物医学智能体接入 **PubMed 与 UMLS** 知识库，也有使用**急诊严重度指数（ESI）手册**获取专门医疗信息 [37]；**FinBERT** 用于分类金融文本情感；**Wikipedia Web API** 是通用百科信息的常用来源 [37,43,51,88,98]。**MedRAG** 这类框架显式采用**检索增强生成（RAG）**方法，确保医疗智能体的回答在经过验证的临床知识上有事实依据 [38]。Bran et al. [54] 提出 **ChemCrow** 以克服 LLM 在化学上的局限，它结合 **GPT-4、RoboRXN 与 18 个专家工具**，自主规划并执行有机合成、药物发现与材料设计中的复杂化学任务 [54]。

**译文**:

集成网页搜索 API 是为智能体配备实时数据检索能力、克服 LLM 知识局限最常见也最标准的策略；研究常使用 Bing Search API、Google Search 与 DuckDuckGo。它们常与结构化的外部知识源搭配：生物医学智能体接入 PubMed 与 UMLS 知识库，也有使用急诊严重度指数手册获取专门医疗信息；FinBERT 用于分类金融文本情感；Wikipedia Web API 是通用百科信息的常用来源。MedRAG 这类框架显式采用检索增强生成方法，确保医疗智能体的回答在经过验证的临床知识上有事实依据。ChemCrow 结合 GPT-4、RoboRXN 与 18 个专家工具，自主规划并执行有机合成、药物发现与材料设计中的复杂化学任务。

---

### 5.2 代码生成、API 使用与系统级集成 (Usage of tools across code generation, API use, and system-level integration)

**原文 (摘译)**: **代码的生成与执行**是智能体行为的关键机制，使智能体得以执行精细计算、处理复杂数据操作，并与各类软件环境交互。智能体系统中广泛使用的工具是多项研究中开发的**各类 Code Interpreter** [34,105]；这与数据科学智能体尤为相关，它们在 Excel、Copilot、Power BI、Jupyter AI、Chapyter 与 CoML 等平台与工具的集成上被评估 [105]。一些研究还纳入 **AutoGen**——一个通过多智能体交互构建智能体 AI 系统、并改进 LLM 推理能力的框架 [33,37,66,74]。这类智能体常常生成代码去与文件系统 [63]、命令行工具 [63] 以及领域特定库（如用于化学信息学的 **RDKit** [131] 与用于机器学习的 **Scikit-learn**）交互。Qin et al. 发现，利用 **ChatGPT 的函数调用机制**，LLM 可以借助神经 API 检索器与结构化 API 文档，与来自 **RapidAPI 的 16,464 个 RESTful API** 交互 [50]。在 EDA 领域，**ChatEDA** 智能体通过基于 Python 封装器与 **OpenROAD** 平台的交互展示了这一能力 [71]；Cuadra et al. 则使用 **Speechly** 支持语音转文本任务，以便录入健康数据 [110]。

**译文**:

代码的生成与执行是智能体行为的关键机制，使智能体得以执行精细计算、处理复杂数据操作并与各类软件环境交互。智能体系统中广泛使用的工具是多项研究中开发的各类 Code Interpreter；这与数据科学智能体尤为相关，它们在 Excel、Copilot、Power BI、Jupyter AI、Chapyter 与 CoML 等平台与工具的集成上被评估。一些研究还纳入 AutoGen——一个通过多智能体交互构建智能体 AI 系统、并改进 LLM 推理能力的框架。这类智能体常常生成代码去与文件系统、命令行工具以及领域特定库（如 RDKit 与 Scikit-learn）交互。利用 ChatGPT 的函数调用机制，LLM 可以借助神经 API 检索器与结构化 API 文档，与来自 RapidAPI 的 **16,464 个 RESTful API** 交互。在 EDA 领域，ChatEDA 智能体通过基于 Python 封装器与 OpenROAD 平台的交互展示了这一能力；另有工作用 Speechly 支持语音转文本任务，以便录入健康数据。

---

### 5.3 交互与具身环境中的工具使用 (Usage of tools across interactive and embodied environments)

**原文 (摘译)**: 为考察复杂与交互式行为，智能体常被投放到模拟或真实环境中；这些环境作为**工具**，对智能体的交互给出细致、随状态而变的反馈。Zhu et al. [45] 使用 **AI2THOR**——一个支持逼真 3D 环境、物理交互与动态视觉状态的仿真平台——在家庭环境中评估具身智能体。在人机交互中，Frering et al. [99] 使用 **ROS 2 与 Gazebo 仿真器**，配合 Clearpath Husky 这样的模型。智能体研究中使用的交互环境包括 Minecraft（经 **MineDojo**）[56,118]、**MarioAI** 平台 [46] 等虚拟世界，以及 **ALFWorld** [13] 这样的文本仿真。在多智能体语境中，常用基准包括 **StarCraft Multi-Agent Challenge（SMAC）** 与协作游戏 **Overcooked-AI** [25,104]。**DeCoAgent** 框架是一个尤其有创意的例子：LLM 智能体借助**智能合约**自主协调，克服了静态、封闭的多智能体环境的局限 [36]。

**译文**:

为考察复杂与交互式行为，智能体常被投放到模拟或真实环境中；这些环境作为工具，对智能体的交互给出细致、随状态而变的反馈。AI2THOR 这样的仿真平台被用于在家庭环境中评估具身智能体；人机交互方向则使用 ROS 2 与 Gazebo 仿真器。智能体研究中的交互环境包括 Minecraft（经 MineDojo）、MarioAI 等虚拟世界，以及 ALFWorld 这样的文本仿真。多智能体语境中的常用基准包括 SMAC 与协作游戏 Overcooked-AI。DeCoAgent 框架是尤其有创意的例子：LLM 智能体借助智能合约自主协调，克服了静态、封闭的多智能体环境的局限。

---

## 6 构建 LLM 智能体的框架 (Frameworks for building LLM agents)

**原文 (摘译)**: LLM 与 AI 中智能体的核心属性高度契合，使其成为智能体基础的强候选：它们通过无需细粒度指令即可执行任务、让响应适配输入、并独立生成创造性内容来展示**自主性** [132–134]；就**反应性**而言，LLM 如今能处理多模态输入，并通过具身与工具集成与环境交互，尽管文本推理阶段会带来延迟 [14,135–137]；其**主动性**体现在被要求时能推理与规划，包括在动态场景中设定目标与分解任务 [29]。

**译文**:

LLM 与 AI 中智能体的核心属性高度契合，使其成为智能体基础的强候选：它们通过无需细粒度指令即可执行任务、让响应适配输入、并独立生成创造性内容来展示自主性；就反应性而言，LLM 如今能处理多模态输入并通过具身与工具集成与环境交互，尽管文本推理阶段会带来延迟；其主动性体现在被要求时能推理与规划，包括在动态场景中设定目标与分解任务。

---

### 6.1 LLM 智能体的基本架构 (Basic architecture of an LLM agent)

**原文 (摘译)**: 构建基于 LLM 的智能体需要一套系统化的架构设计，使 LLM 能自主与环境交互、召回相关信息、策略性地规划并执行恰当的动作。与传统问答模型不同，这类智能体**持续感知、推理并适配**各类任务。被广泛采用的架构主要包含四个核心组件：**画像定义（profiling）、记忆（memory）、规划（planning）与行动执行（action execution）**，共同构成一个**反馈驱动的系统**——记忆塑造规划，行动修改记忆，并更新智能体的运行画像。

- **画像（Profiling）**：画像模块定义智能体的**运行人格**（如开发者、顾问或任务特定角色），通过专家定义的静态画像或动态生成机制来约束其行为与角色策略 [21,138]。静态画像编码领域知识与角色特定行为；动态画像则通过提示工程或参数采样生成多样的智能体人格，以模拟类人的变异性 [102]。画像可能包含人口统计数据、人格特质与社会关系，**显著影响记忆召回、规划策略与动作选择**等下游决策。
- **记忆（Memory）**：记忆让智能体通过**短期（基于提示）**与**长期（外部存储）**两种形式跨交互维持上下文。短期记忆通过保存对话历史与环境信号支撑当下一刻的推理，但**受 LLM 上下文窗口限制** [30]。长期记忆捕捉过往交互中可复用的技能、模式或工具。记忆的格式从自然语言、嵌入、数据库（如 SQL）到结构化列表不等，按任务需求选择。常见操作包括**读取**（按新近度、相关性与重要性排序）、**写入**（处理重复与溢出）与**反思**（把过往经验总结为高层洞见）。
- **规划（Planning）**：规划模块用 CoT [4] 与思维树（ToT）[139] 等策略分解复杂任务。规划可以有反馈也可以没有：无反馈策略常用逐步提示（如 CoT、ToT）；基于反馈的迭代则让智能体用来自环境、人类输入或记忆反思的信号动态调整计划。
- **行动执行（Action Execution）**：行动模块把计划翻译为可执行输出，行动可以依据召回的记忆或预先计算好的计划。此外，智能体可能进入反馈循环——行动结果反过来影响后续的记忆更新、计划修订或行为适应，并同时影响环境与智能体自身 [140]。这个模块对把智能体锚定在真实或模拟环境中至关重要。

**图 4：LOMAR 框架示意图**。单智能体 LLM 框架常在泛化、推理与任务执行上更优，且无需额外模型训练。单个 LLM 智能体可用**五核心组件（LOMAR）** [32] 刻画：LLM、Objective（目标）、Memory、Action 与 Rethink（反思）。LLM 是智能体的核心，让它能基于当前输入、记忆与反馈做任务规划与决策 [141]；Objective 定义目标并指导如何分解复杂任务以形成策略；Memory 是过往交互与相关情境信息的动态仓库，使智能体能有心地调整行为 [142,143]；Action 指智能体的操作能力，执行命令、与工具交互或输出结果 [14]；Rethink 则通过评估过往行动与环境反馈来支撑反思式学习，指导未来决策 [15]。这类智能体被设计成从持续交互中学习，并通过记忆系统长期保持行为的一致性；与依赖协作动态的多智能体架构不同，单智能体系统自主独立地完成任务。

**图 5：多智能体 LLM 系统总览**。多智能体 LLM 系统为协同协作而设计，多个智能体相互通信、适应并共同解决问题。各智能体依据分配的角色在模拟、物理或抽象环境中运行，这一层让智能体得以察觉情境变化、执行环境特定动作并对反馈做动态适应。**通信结构**方面，主流范式有**合作式**（共同朝向共享目标）、**辩论式**（就对立观点辩论以达成共识）与**竞争式**（追求各自目标）；通信可以是**中心化、去中心化或基于共享记忆**（智能体发布并订阅共享消息池）。**通过反馈自适应学习**方面，智能体依据环境反馈以及与其他智能体、与人类的交互来学习适应，通过调整策略或吸收人类纠正来精炼行为。**动态角色**方面，多智能体框架支持实时的智能体生成或画像更新，包括生成具有特定角色的新智能体、或在任务中途修改目标；但随着智能体群体规模增长，维持协调对整体系统性能愈发关键。

**译文**:

构建基于 LLM 的智能体需要一套系统化的架构设计，使 LLM 能自主与环境交互、召回相关信息、策略性地规划并执行恰当的动作。与传统问答模型不同，这类智能体持续感知、推理并适配各类任务。被广泛采用的架构主要包含四个核心组件——**画像定义、记忆、规划与行动执行**，共同构成一个反馈驱动的系统：记忆塑造规划，行动修改记忆，并更新智能体的运行画像。

- **画像**定义智能体的运行人格（开发者、顾问或任务特定角色），通过专家定义的静态画像或动态生成机制约束其行为与角色策略。静态画像编码领域知识与角色特定行为；动态画像通过提示工程或参数采样生成多样人格，模拟类人的变异性。画像可能包含人口统计数据、人格特质与社会关系，显著影响记忆召回、规划策略与动作选择等下游决策。
- **记忆**让智能体通过短期（基于提示）与长期（外部存储）两种形式跨交互维持上下文。短期记忆支撑当下一刻的推理但受上下文窗口限制；长期记忆捕捉过往交互中可复用的技能、模式或工具。格式从自然语言、嵌入、数据库（如 SQL）到结构化列表不等。常见操作是读取（按新近度、相关性与重要性排序）、写入（处理重复与溢出）与反思（把过往经验总结为高层洞见）。
- **规划**用 CoT 与 ToT 等策略分解复杂任务，可有反馈也可没有：无反馈策略常用逐步提示；基于反馈的迭代让智能体用环境、人类输入或记忆反思的信号动态调整计划。
- **行动执行**把计划翻译为可执行输出；智能体可能进入反馈循环——行动结果反过来影响记忆更新、计划修订或行为适应，并同时影响环境与智能体自身。这个模块对把智能体锚定在真实或模拟环境中至关重要。

**图 4（LOMAR）**：单智能体 LLM 框架常在泛化、推理与任务执行上更优，且无需额外模型训练。单个 LLM 智能体可用五核心组件（LOMAR）刻画：LLM、Objective、Memory、Action 与 Rethink。LLM 是核心，让它基于当前输入、记忆与反馈做规划与决策；Objective 定义目标并指导任务分解；Memory 是过往交互与相关情境信息的动态仓库；Action 指执行命令、与工具交互或输出结果的操作能力；Rethink 通过评估过往行动与环境反馈支撑反思式学习。

**图 5（多智能体）**：各智能体依据分配的角色在模拟、物理或抽象环境中运行，可察觉情境变化、执行环境特定动作并对反馈做动态适应。通信范式有合作式、辩论式与竞争式；通信可以是中心化、去中心化或基于共享记忆。智能体依据环境反馈与交互来学习适应，可调整策略或吸收人类纠正。框架还支持实时的智能体生成或画像更新，但群体规模增长后维持协调愈发关键。

---

### 6.2 常见的 LLM 智能体框架 (Common LLM agent frameworks)

**原文 (摘译)**: 已有多款框架被用于实现 LLM 智能体，在单智能体与多智能体语境下促成推理、决策、记忆管理与行动执行。图 6 按其在单／多智能体系统中的应用给出分类总览。其中 **ReAct 与 Reflexion** 是单智能体 LLM 架构中使用最突出的框架；二者的选择取决于任务性质：ReAct 通过把结构化推理与行动（规划或工具使用）交错，实现有效且上下文感知的执行；Reflexion 则让智能体**回溯评估自己先前的输出、从反馈中学习并精炼后续决策**。两者结合可在复杂任务中兼顾即时执行效率与迭代式自我改进。**AutoGen 与 CAMEL** 广泛用于多智能体环境：AutoGen 面向构建可定制的复杂工作流，强调结构化的角色协调与任务编排；CAMEL 关注**自主角色扮演与目标驱动的协作**，因而特别适合对话密集或基于仿真的环境。**LangChain** 同样被认可为一个多面手，既用于单智能体也用于多智能体范式；它为 LLM 应用提供了灵活、模块化的基础设施，但**相对「不持立场」的设计会限制其在某些任务上的适用性**，因为关键架构决策的责任大多落在开发者身上。

**图 6：单智能体与多智能体中常用的 LLM 智能体框架**

| 框架 | 单 / 多 | 引用 |
|---|---|---|
| Generative Agent | Multi | [61] |
| AIDE | Single | [86] |
| BDI | Single | [99, 124] |
| MetaGPT | Multi | [35, 91, 105] |
| CAMEL | Multi | [22, 35, 82, 102, 124] |
| AutoGen | Multi | [37, 66, 74, 75, 82] |
| LangChain | Single | [54, 61, 84, 112, 115] |
| LangChain | Multi | [102] |
| Reflexion | Single | [13, 49, 64, 65, 87, 96, 98, 109, 111] |
| ReAct | Single | [13, 23, 52, 64, 65, 87, 96, 98, 108] |
| ReAct | Multi | [49, 54, 77, 106, 109, 112] |

**译文**:

已有多款框架被用于实现 LLM 智能体。图 6 按单／多智能体归类：Generative Agent（多）、AIDE（单）、BDI（单）、MetaGPT（多）、CAMEL（多）、AutoGen（多）、LangChain（单与多）、Reflexion（单）、ReAct（单与多）。

其中 ReAct 与 Reflexion 是单智能体架构中使用最突出的框架，选择取决于任务性质：ReAct 把结构化推理与行动交错，实现有效且上下文感知的执行；Reflexion 让智能体回溯评估先前的输出、从反馈中学习并精炼后续决策。两者结合可在复杂任务中兼顾即时执行效率与迭代式自我改进。AutoGen 与 CAMEL 广泛用于多智能体环境：AutoGen 面向构建可定制的复杂工作流，强调结构化角色协调与任务编排；CAMEL 关注自主角色扮演与目标驱动的协作，适合对话密集或基于仿真的环境。LangChain 是多面手，既用于单智能体也用于多智能体；但其相对不持立场的灵活模块化设计会把关键架构决策的责任推给开发者，从而限制在某些任务上的适用性。

---

### 6.3 领域特定框架 (Domain-Specific Frameworks)

**原文 (摘译)**: 基于 LLM 的智能体研究按**领域特定应用**分类，每个领域再分为单智能体与多智能体架构。作者把综述组织为**九个专门领域**，并对每个领域内的相关工作做了全面分析。

**表 2：基于 LLM 的智能体化系统分类法**

| 类别 | 子类别 | 参考文献 |
|---|---|---|
| **1. 核心方法学与智能体架构** | 1.1 多智能体系统与协作框架（1.1.1 通用协作架构 / 1.1.2 领域特定协作架构） | [33–37] |
| | 1.2 训练与学习范式（1.2.1 强化与自演化学习 / 1.2.2 离线与自我改进方法 / 1.2.3 模块化与统一训练架构 / 1.2.4 从 LLM 知识引导） | [29, 41–46] |
| | 1.3 高级推理与规划机制（1.3.1 结构化与逻辑推理 / 1.3.2 带世界知识的规划 / 1.3.3 面向优化的对比推理） | [47–49] |
| **2. 智能体能力与增强** | 2.1 工具与 API 集成（2.1.1 工具掌握的框架 / 2.1.2 特定领域的工具增强推理） | [50–53] |
| | 2.2 具身智能体与物理／虚拟交互（2.2.1 具身导航与具身代理 / 2.2.2 具身感知与动作 / 2.2.3 多模态代理） | [54–57] |
| | 2.3 推理与规划（2.3.1 推理增强 / 2.3.2 规划增强 / 2.3.3 规划与推理中的自我纠错） | [58–62] |
| | 2.4 个性化与用户理解（2.4.1 隐式意图识别 / 2.4.2 个性化智能体行为） | [63, 64] |
| **3. 领域特定应用** | 3.1 科学与工程（3.1.1 科学研究与发现 / 3.1.2 工业与基础设施管理 / 3.1.3 电子设计自动化 EDA） | [33, 65–71] |
| | 3.2 医疗与生物医学（3.2.1 医疗诊断与决策支持 / 3.2.2 临床试验与药物发现 / 3.2.3 医疗数据生成与计算） | [37, 53, 72–76] |
| | 3.3 软件、代码与 IT 运营（3.3.1 代码生成与精炼 / 3.3.2 测试用例生成 / 3.3.3 云根因分析 RCA） | [39, 46, 52] |
| | 3.4 经济、金融与城市规划（3.4.1 宏观经济与市场仿真 / 3.4.2 城市知识图谱构建） | [81–83] |
| | 3.5 交互系统与用户界面 | [84–87] |
| **4. 评估、安全与对齐** | 4.1 基准测试与评估框架（4.1.1 通用智能体评估平台 / 4.1.2 领域特定基准） | [23, 88–96] |
| | 4.2 安全、安保与鲁棒性（4.2.1 安全威胁与后门攻击 / 4.2.2 隐私保护 / 4.2.3 对故障智能体的韧性 / 4.2.4 防护与护栏机制） | [97–101] |
| | 4.3 对齐与行为控制（4.3.1 价值对齐与社会规范 / 4.3.2 引出与缓解不良行为 / 4.3.3 自动化准则生成） | [102–104] |
| | 4.4 理解智能体局限与弱点（4.4.1 失效模式探测） | [105–107] |
| **5. 人机交互与社会动态** | 5.1 人在回路与协作（5.1.1 协同解题 / 5.1.2 与符号 AI 集成以获得可解释性） | [108–110] |
| | 5.2 模拟人类与社会现象（5.2.1 社会认知与亲社会行为建模 / 5.2.2 用户行为与经济动态仿真） | [111–116] |

**译文**:

基于 LLM 的智能体研究按领域特定应用分类，每个领域再分为单智能体与多智能体架构；作者把综述组织为九个专门领域并逐域分析。表 2 的分类法分五块：**核心方法学与智能体架构**、**智能体能力与增强**、**领域特定应用**、**评估安全与对齐**、**人机交互与社会动态**。

---

## 7 推理、规划与记忆 (Reasoning, Planning, and Memory)

**原文 (摘译)**: 推理、规划与记忆机制的整合（RQ4）塑造了 LLM 智能体的发展。

**译文**:

推理、规划与记忆机制的整合（RQ4）塑造了 LLM 智能体的发展。

---

### 7.1 推理 (Reasoning)

**原文 (摘译)**: 基础推理能力通过 **CoT** 等提示策略增强；更高级的形式包括 **ToT**（思维树，允许多分支探索）、**GoT**（思维图，支持信息聚合与验证）与 **CoT-SC**（自一致性，多路径采样后投票）。论文把 ToT 描述为一种**多智能体协作**式的推理：它模拟溯因、演绎与归纳推断，把输出组装成一张形式化的**推理图**并校验其一致性 [47]。论文指出，这类方法在未来的工作中可用于检测金融欺诈或安全入侵——产出一张推理图，提供透明、逐步的逻辑链条，供监管方追溯与验证。**MechAgents** [33] 用一队智能体应对复杂工程挑战，并自纠基于物理的仿真代码，把智能体的推理对照既定科学模型进行验证；作者认为该策略未来可用于探索药物相互作用——建模其组合的分子效应。把 LLM 与传统符号 AI 方法（如 **BDI 智能体**）结合，可以实现可验证的决策并提升安全性 [99]。

**译文**:

基础推理能力通过 CoT 等提示策略增强；更高级的形式包括思维树（ToT）、思维图（GoT）与自一致性（CoT-SC）。论文把 ToT 描述为一种多智能体协作式推理：模拟溯因、演绎与归纳推断，把输出组装成形式化的推理图并校验一致性；这类方法未来可用于检测金融欺诈或安全入侵，产出可供监管方追溯的透明逻辑链条。MechAgents 用一队智能体应对复杂工程挑战并自纠基于物理的仿真代码，把推理对照既定科学模型验证；作者认为该策略可用于探索药物相互作用。把 LLM 与传统符号 AI 方法（如 BDI 智能体）结合，可实现可验证决策并提升安全性。

---

### 7.2 规划 (Planning)

**原文 (摘译)**: 规划是**把复杂目标分解为可执行步骤**的过程。论文提到单智能体的规划策略，如 **ReHAC** [98] 与 **RAFA** [129]，强调**主动的多步预测**与启发式目标分解；多智能体系统如 **DeCoAgent** [36] 与 **SMART-LLM** [59] 则通过基于提示的分解等方式处理协调问题 [87,98]。

**译文**:

规划是把复杂目标分解为可执行步骤的过程。单智能体的规划策略（如 ReHAC 与 RAFA）强调主动的多步预测与启发式目标分解；多智能体系统（如 DeCoAgent 与 SMART-LLM）则通过基于提示的分解等方式处理协调问题。

---

### 7.3 记忆 (Memory)

**原文 (摘译)**: 记忆从早期形式演进为**更有组织、更持久**的记忆系统。**REMEMBERER** [65] 通过强化学习更新智能体的**长期经验记忆**；**AVATAR** [49] 维护一个 "Memory Bank" 以存放高性能的动作序列与指令；**Star-Agents** [42] 用 "Instruction Memory Bank" 持续改进数据生成策略。记忆还包括情境式重提示（**STEVE-EYE** [56]）所支持的透明性与连续性；专门化记忆则包括道德对齐提示 [128]、**AGENTBENCH** [141] 中的扩展历史、以及 **CogAgent** [57] 中对外部截图与潜在权重的集成。其他方法涉及机器人的滚动日志 [99]、上下文中的先前工具输出 [113]、用以防止重复的协商本体等。

**译文**:

记忆从早期形式演进为更有组织、更持久的记忆系统。REMEMBERER 通过强化学习更新长期经验记忆；AVATAR 维护 "Memory Bank" 以存放高性能动作序列与指令；Star-Agents 用 "Instruction Memory Bank" 持续改进数据生成策略。记忆还包括情境式重提示（STEVE-EYE）所支持的透明性与连续性；专门化记忆包括道德对齐提示、AGENTBENCH 中的扩展历史，以及 CogAgent 中对外部截图与潜在权重的集成。其他方法涉及机器人的滚动日志、上下文中的先前工具输出，以及用以防止重复的协商本体等。

---

## 8 提示、微调与记忆增强 (Prompting, Fine-Tuning and Memory Augmentation)

**原文 (摘译)**: 本节考察提示、微调与记忆增强如何影响 LLM 智能体对工具的使用与自主性（RQ5）。

**译文**:

本节考察提示、微调与记忆增强如何影响 LLM 智能体对工具的使用与自主性（RQ5）。

---

### 8.1 提示工程 (Prompt Engineering)

**原文 (摘译)**: 提示工程是**无需重训**即可在推理期施加控制的主要手段。论文以零样本／少样本基础提示、推理型提示（CoT、自问、ReAct）与模板化的结构化提示为骨架，并讨论**元提示**——让 LLM 自行生成或优化提示。

**译文**:

提示工程是无需重训即可在推理期施加控制的主要手段。论文以零样本／少样本基础提示、推理型提示（CoT、自问、ReAct）与模板化的结构化提示为骨架，并讨论元提示——让 LLM 自行生成或优化提示。

---

### 8.2 微调：嵌入领域专长与核心行为特征 (Fine-tuning)

**原文 (摘译)**: 提示工程允许推理期的快速控制，而**微调**提供了另一种把专门知识与重要特质嵌入智能体设计的方法 [35,38,56]：它用精选数据集更新模型权重，是开发**更小、更高效**、能模仿更大模型能力的智能体，或教会单靠提示难以获得的复杂技能的关键 [37]；微调也是让基于 LLM 的智能体**适应新领域、获得新技能、改进基础推理与交互能力**的主要途径 [58, 65, 71]。开发智能体时的常见做法是把微调用于**知识蒸馏**。论文还指出：**用 LUMOS 框架把高质量标注与 LLM 结合，能改进其规划与锚定能力**；Wang et al. [93] 在 **SOTOPIA-π** 中用提示式社交交互的数据微调一个 7B 模型，使其达到远大于它的 GPT-4 智能体的社交智能水平，这一技术在具身 AI 中尤其实用；Yang et al. [119] 展示了一个经反思式提示增强的 LLM 专家可以生成蒸馏数据来微调视觉语言模型（VLM），教它导航并与视觉世界交互——**提示提供动态的实时控制，微调则能把更稳健、更专门的能力嵌入智能体**。

**译文**:

提示工程允许推理期的快速控制，而微调提供了另一种把专门知识与重要特质嵌入智能体设计的方法：它用精选数据集更新模型权重，是开发更小、更高效、能模仿更大模型能力的智能体，或教会单靠提示难以获得的复杂技能的关键；微调也是让基于 LLM 的智能体适应新领域、获得新技能、改进基础推理与交互能力的主要途径。

开发智能体时的常见做法是把微调用于知识蒸馏。用 LUMOS 框架把高质量标注与 LLM 结合能改进规划与锚定能力；有工作在 SOTOPIA-π 中用提示式社交交互的数据微调一个 7B 模型，使其达到远大于它的 GPT-4 智能体的社交智能水平，这一技术在具身 AI 中尤其实用；还有工作展示了一个经反思式提示增强的 LLM 专家可以生成蒸馏数据来微调视觉语言模型，教它导航并与视觉世界交互。论文的结论是：**提示提供动态的实时控制，微调则能把更稳健、更专门的能力嵌入智能体。**

---

### 8.3 记忆增强 (Memory Augmentation)

**原文 (摘译)**: 记忆增强用**外部存储**弥补上下文窗口的固有限制：包括检索增强生成（RAG）、长上下文模型，以及 MemGPT 一类的外部记忆系统与分层记忆结构。

**译文**:

记忆增强用外部存储弥补上下文窗口的固有限制：包括检索增强生成、长上下文模型，以及 MemGPT 一类的外部记忆系统与分层记忆结构。

---

### 8.4 提示、微调与记忆的协同集成 (Synergistic Integration of Prompting, Fine-Tuning, and Memory)

**原文 (摘译)**: 三者并非互斥：提示提供即时控制，微调提供稳健能力，记忆提供跨交互的持续性；论文把它们视为现代 LLM 智能体性能最大化的关键组合。

**译文**:

三者并非互斥：提示提供即时控制，微调提供稳健能力，记忆提供跨交互的持续性；论文把它们视为现代 LLM 智能体性能最大化的关键组合。

---

## 9 评估与基准 (Evaluation and Benchmarks)

**原文 (摘译)**: 本节回答 RQ6：LLM 智能体的性能如何被评估，衡量智能体智能的关键基准、指标与方法学是什么。

**译文**:

本节回答 RQ6：LLM 智能体的性能如何被评估，衡量智能体智能的关键基准、指标与方法学是什么。

---

### 9.1 任务导向与交互式基准 (Task-oriented and interactive benchmarks)

**原文 (摘译)**: 评估 LLM 智能体的能力，需要**从静态语言指标转向聚焦复杂环境下任务表现与交互性的动态基准**。一个显著趋势是创建**模拟环境**，让智能体在其中进行多步推理与行动：**TIME-ARENA** [87] 引入含**时间动力学与约束**的文本仿真，用烹饪、家务与实验室工作等**多任务场景**挑战智能体；**AndroidArena** [109] 提供通用操作系统环境，评估智能体在需要**应用间协作**且**遵从用户约束**的复杂任务上的表现；**RE-Bench** 提供高要求、开放式的机器学习研究任务，可让 AI 智能体与人类专家直接比较；**Overcooked-AI、ALFRED 与 WebShop** 分别是测试零样本协调、指令跟随与网页导航的成熟环境 [25,35,114]。智能体功能的重要一环是与外部工具和 API 交互与操作：**Tool-LLM** 引入 **ToolBench**——一个含**超过 16,000 个真实世界 API**的详细指令微调数据集，并配自动评估器 **ToolEval** 以评估通过率与解答质量 [50]；**EASYTOOL** 等框架把冗长的工具文档转成简短清晰的指令以提升智能体在这些基准上的表现 [51]。工具使用的评估还包括专门的科学领域：**ChemCrow 与 Coscientist** 是在规划并执行复杂化学合成方面被评估的智能体系统 [54,67]；工业界则有 **RCAagent**——一个用于云根因分析的工具增强智能体，用专有系统日志数据评估 [52]。除执行任务外，研究者还在创建基准来评估更细微的类人与社交行为：**IN3** 关注智能体通过**主动提出澄清问题**来理解用户意图的能力 [63]；**OEDD** 语料给出需要智能体在**忽略误导信息**的前提下理解各种经验的场景 [97]。评估协作与社会智能是另一个关键领域：**SOTOPIA-π** 提供交互式学习方法与评估套件 **SOTOPIA-EVAL**，后者在目标达成与可信度等方面同时采用人工与基于 LLM 的评估 [93]；另有框架创建 LLM 智能体的「社会」以观察其在 MMLU、MATH 与 Chess 数据集任务上的协作行为；还有些框架用 **Trust Games** 比较智能体决策与公认的人类模式。若干**元评估框架**被创建来汇总并分析智能体在各类任务上的表现：**AgentBoard** [23] 提供一个评估面板，包含**九个**来自具身 AI、游戏与网页导航等领域的**多轮、部分可观测任务**，并提供比基本成功率更细的进度指标；医疗领域则涌现出新的基准以确保临床安全与有效性：**TRIAGE AGENT** [37] 发布了**首个公开的临床分诊基准**，使用不一致率与漏诊率对照人类专家表现；其他研究评估智能体使用既有医学计算器执行临床计算，或基于多模态患者数据做出复杂肿瘤学决策的能力 [53,73]。这些交互式基准对培养更强、更可靠、更对齐的 LLM 智能体至关重要。

**译文**:

评估 LLM 智能体的能力，需要从静态语言指标转向聚焦复杂环境下任务表现与交互性的动态基准。一个显著趋势是创建模拟环境，让智能体在其中进行多步推理与行动：TIME-ARENA 引入含时间动力学与约束的文本仿真，用多任务场景挑战智能体；AndroidArena 提供通用操作系统环境，评估智能体在需要应用间协作且遵从用户约束的复杂任务上的表现；RE-Bench 提供开放式机器学习研究任务，可让 AI 智能体与人类专家直接比较；Overcooked-AI、ALFRED 与 WebShop 分别是测试零样本协调、指令跟随与网页导航的成熟环境。

智能体功能的重要一环是与外部工具和 API 交互：Tool-LLM 引入 ToolBench——含超过 16,000 个真实世界 API 的指令微调数据集，并配自动评估器 ToolEval；EASYTOOL 等框架把冗长工具文档转成简短清晰的指令。工具使用的评估还包括专门的科学领域：ChemCrow 与 Coscientist 在规划并执行复杂化学合成方面被评估；工业界有 RCAagent 这一用于云根因分析的工具增强智能体。

除执行任务外，研究者还在创建基准评估更细微的类人与社交行为：IN3 关注智能体通过主动提出澄清问题来理解用户意图的能力；OEDD 语料给出需要智能体在忽略误导信息的前提下理解经验的场景。评估协作与社会智能方面，SOTOPIA-π 提供交互式学习方法与评估套件 SOTOPIA-EVAL，在目标达成与可信度等方面同时采用人工与 LLM 评估；另有框架创建 LLM 智能体的「社会」，并用 Trust Games 比较智能体决策与公认的人类模式。

若干元评估框架被创建来汇总并分析智能体表现：AgentBoard 提供评估面板，包含九个来自具身 AI、游戏与网页导航的多轮、部分可观测任务，并提供比基本成功率更细的进度指标；医疗领域涌现出新的基准，TRIAGE AGENT 发布了首个公开的临床分诊基准，用不一致率与漏诊率对照人类专家表现。

---

### 9.2 评估方法学与指标 (Methodologies and metrics for evaluation)

**原文 (摘译)**: LLM 智能体的评估正在**从基本准确率检查转向关注任务表现、推理质量与交互动态的更复杂方法** [23,93,100]。一个关键方向仍是**任务导向的性能指标**：用智能体达成特定目标的能力来衡量其成功 [37,50]——这通常通过在既有基准上的准确率或成功率来评估，例如代码领域的 HumanEval、数学推理数据集 GSM8K 与 MATH，以及具身 AI 任务环境 ALFRED 与 Overcooked-AI [25,34,41,114]；此外，面向特定领域的评估常定制指标，如临床分诊中的不一致率与漏诊率、经济仿真中宏观经济规律的涌现、科学发现中材料性质的改进 [53,73,81]。对成功更主观或质量有层次的任务，研究者转向**人类专家与 "LLM-as-a-Judge" 框架**——这对于评估旅行计划质量、合成医疗对话的真实感与共情度、复杂工具使用指令的解答质量至关重要；这类指标常涉及**比较性判断**，如与基线模型的胜／平／负率，或由评估者在两个输出中选优的偏好率；SOTOPIA-EVAL 就在可信度与关系发展等多个维度上同时使用人工与 LLM 判断 [93]。评估多智能体系统引入了捕捉团队协作、社会动态与系统级属性复杂性的指标 [33,93]：常用团队分数、完成时间，以及协作群体与单体智能体之间的对比 [34,87]；方法还探索新兴的社会行为，如智能体社会中的从众与达成共识，或在经济博弈中模拟人类信任行为的能力 [19,81]。这些系统的**韧性**是另一大关注点，一些评估测量**故障或恶意智能体加入协作流程时的性能衰减** [91]。除这些结果外，越来越多的研究关注智能体的**效率与内部推理过程**：token 消耗、工具调用效率，以及成本与质量之间的平衡等指标用于评估智能体解决方案的资源利用效率 [35,51]；同时也有新方法考察智能体推理的质量，包括对数学问题中不同类型错误的细致检测、协作博弈中 ToM 准确率的评估，以及用**形式图**评估推理序列的逻辑一致性 [78,100]——这种对内部过程的关注对打造更可靠、更可解释的智能体至关重要。为在不同任务间建立标准评估，若干元评估框架被提出：AgentBoard 提供综合评估平台，组合九个独特的多轮任务并引入更细的进度率指标；ToolEval 等专门评估器针对工具使用能力，在数千个真实世界 API 上测量通过率与解答质量等指标。

**译文**:

LLM 智能体的评估正在从基本准确率检查转向关注任务表现、推理质量与交互动态的更复杂方法。一个关键方向仍是任务导向的性能指标——用智能体达成特定目标的能力衡量成功，通常通过在既有基准上的准确率或成功率来评估，如代码领域的 HumanEval、数学推理数据集 GSM8K 与 MATH，以及具身 AI 任务环境 ALFRED 与 Overcooked-AI；面向特定领域的评估常定制指标，如临床分诊中的不一致率与漏诊率、经济仿真中宏观经济规律的涌现、科学发现中材料性质的改进。

对成功更主观或质量有层次的任务，研究者转向人类专家与 "LLM-as-a-Judge" 框架——这对于评估旅行计划质量、合成医疗对话的真实感与共情度、复杂工具使用指令的解答质量至关重要；这类指标常涉及比较性判断，如与基线模型的胜／平／负率，或由评估者选优的偏好率；SOTOPIA-EVAL 就在可信度与关系发展等多个维度上同时使用人工与 LLM 判断。

评估多智能体系统引入了捕捉团队协作、社会动态与系统级属性的指标：常用团队分数、完成时间，以及协作群体与单体智能体的对比；方法还探索智能体社会中的从众与达成共识，或在经济博弈中模拟人类信任行为的能力。这些系统的韧性是另一大关注点，一些评估测量故障或恶意智能体加入协作流程时的性能衰减。

除这些结果外，越来越多的研究关注智能体的效率与内部推理过程：token 消耗、工具调用效率，以及成本与质量之间的平衡用于评估资源利用效率；也有新方法考察推理质量，包括对数学问题中不同类型错误的细致检测、协作博弈中 ToM 准确率的评估，以及用形式图评估推理序列的逻辑一致性。为在不同任务间建立标准评估，若干元评估框架被提出：AgentBoard 组合九个独特的多轮任务并引入更细的进度率指标；ToolEval 针对工具使用能力，在数千个真实世界 API 上测量通过率与解答质量。

---

### 9.3 智能体训练与锚定数据集 (Datasets for agent training and grounding)

**原文 (摘译)**: 有效 LLM 智能体的发展**高度依赖多样、高质量的数据集**用于训练与特定领域的锚定。这些数据集正在快速变化，**从传统的静态文本集合转向动态、交互式与领域特定的资源**；这一转变帮助智能体习得复杂技能，并强调把能力锚定在真实世界的任务、工具与社会情境中。**表 7** 给出了 **68 个公开可用数据集**的概览，这些数据集被用于训练、评估或对 LLM 智能体建模作基准，按任务类型与引用组织。一个关键策略是**使用并改造既有公开基准**以构建核心推理与指令跟随技能：数学（GSM8K、MATH）、问答（HotPotQA、StrategyQA）与代码（HumanEval）类数据集常用于微调模型，并作为评估逻辑与问题求解能力的基线 [13,43,91]；Alpaca 一类的指令微调数据集用于在针对特定智能体任务裁剪之前改进模型的整体能力 [42]。智能体训练的重大进展是创建**为复杂数字空间中的工具使用与交互而设计的数据集与模拟环境**：ToolBench 提供含超过 16,000 个真实世界 API 的指令微调数据集，让模型学会执行高级指令并适应新工具 [89]；在交互式设定中，WebShop 与 ALFRED 分别是训练与测试网页导航、具身指令跟随的成熟基准 [35,114]；更复杂的环境如 AndroidArena 评估需要应用间协作的复杂任务，TIME-ARENA 在模拟家庭与实验室场景中引入时间动力学与多任务挑战；AgentBoard 把九个来自具身 AI、游戏与网页导航的多轮、部分可观测任务合并到一个评估框架中。为了把智能体锚定到专门的高风险领域，研究者策划与生成领域特定数据集：医疗领域包括源自临床分诊手册的（TRIAGE AGENT）、公共数据等。

论文接着指出这些数据集的**共同问题**：它们虽然显著推进了强化学习、代码生成、医疗与城市规划等领域，但仍存在阻碍泛化与真实世界应用的重大局限——许多既有数据集构建于**模拟或合成环境**（ALFRED、Overcooked AI、Sociodojo），这类设定往往**无法捕捉真实环境固有的噪声、不可预测性与多模态复杂性**，导致过拟合与性能不佳 [48,58,109]；机器人与导航数据集（如 Street View、AndroidArena）常常**缺乏用户行为、场景变化与环境动态的多样性**，产生有偏且鲁棒性有限的模型 [64,113]；HumanEval、MBPP、GSM8K、MATH 与 WebShop 等标准基准**仍然任务特定，跨领域与多语言覆盖有限** [13,39,41,212]。既有基准与数据集**在简化、静态的环境中测试性能，无法反映真实世界的复杂性**，往往**优先主观的语言层评估，而不是考察智能体对达成目标的客观、行动层影响** [95]；对最终成功率这类指标的依赖**对实际推理过程几乎没有洞见** [23]，并忽略了在动态动作空间中导航这类关键挑战 [109]。此外，这些基准经常 overlooks 诸如**时间动态**这类关键现实约束——而时间动态对评估智能体高效规划与多任务处理能力是必要的 [87]。

**表 7：用于智能体训练与锚定的公开数据集（节选，PDF 完整表含 68 条）**

| 数据集 | 领域 | 已知局限 |
|---|---|---|
| GAIA | 通用 AI 助手 | 缺少语言多样性 |
| BIG-bench | 通用评估 | 任务多样性有限 |
| MMLU | 通用评估 | 含文化偏置 |
| CAMEL | 多智能体对话 | 时序覆盖有限 |
| SOTOPIA-PI | 社会仿真 | 安全维度不足 |
| ToolBench | 工具使用 | 工具特定偏置 |
| Mind2Web | 网页智能体 | 评估偏置与范围有限 |
| RoboNet | 轨迹 | 任务模态有限 |
| SKEMPI | 蛋白结合亲和力 | 缺少结构多样性 |
| PubMed | 科学摘要 | 索引不一致 |
| PKU-SafeRLHF | 安全 | 规模与危害粒度有限 |
| HarmfulQA | 安全 | 合成提示偏置 |
| HH-RLHF | 对齐 | 泛化范围有限 |
| BeaverTails | 对齐 | 危害类别窄 |
| LLM Attacks | 对抗 | 攻击多样性有限 |
| R2R | 具身 AI | 上下文多样性有限 |
| REVERIE | 具身 AI | 物体标注稀疏 |
| Touchdown | 具身 AI | 任务描述受限 |

**译文**:

有效 LLM 智能体的发展高度依赖多样、高质量的数据集用于训练与特定领域的锚定。这些数据集正在快速变化，从传统的静态文本集合转向动态、交互式与领域特定的资源；这一转变帮助智能体习得复杂技能，并强调把能力锚定在真实世界的任务、工具与社会情境中。表 7 给出 68 个公开可用数据集的概览，按任务类型与引用组织（本表为节选，PDF 完整表含 68 条）。

一个关键策略是使用并改造既有公开基准以构建核心推理与指令跟随技能：数学（GSM8K、MATH）、问答（HotPotQA、StrategyQA）与代码（HumanEval）类数据集常用于微调模型并作为评估基线；Alpaca 一类的指令微调数据集用于在针对特定智能体任务裁剪之前改进模型的整体能力。智能体训练的重大进展是创建为复杂数字空间中的工具使用与交互而设计的数据集与模拟环境：ToolBench 提供含超过 16,000 个真实世界 API 的指令微调数据集；WebShop 与 ALFRED 分别是训练与测试网页导航、具身指令跟随的成熟基准；AndroidArena 评估需要应用间协作的复杂任务，TIME-ARENA 引入时间动力学与多任务挑战；AgentBoard 把九个多轮、部分可观测任务合并到一个评估框架中。为了把智能体锚定到专门的高风险领域，研究者策划与生成领域特定数据集：医疗领域包括源自临床分诊手册的 TRIAGE AGENT 与公共数据等。

论文接着指出这些数据集的共同问题：它们虽然显著推进了强化学习、代码生成、医疗与城市规划等领域，但仍存在阻碍泛化与真实世界应用的重大局限——许多既有数据集构建于模拟或合成环境（ALFRED、Overcooked AI、Sociodojo），这类设定往往无法捕捉真实环境固有的噪声、不可预测性与多模态复杂性，导致过拟合与性能不佳；机器人与导航数据集（如 Street View、AndroidArena）常常缺乏用户行为、场景变化与环境动态的多样性，产生有偏且鲁棒性有限的模型；HumanEval、MBPP、GSM8K、MATH 与 WebShop 等标准基准仍然任务特定，跨领域与多语言覆盖有限。

既有基准与数据集在简化、静态的环境中测试性能，无法反映真实世界的复杂性，往往优先主观的语言层评估，而不是考察智能体对达成目标的客观、行动层影响；对最终成功率这类指标的依赖对实际推理过程几乎没有洞见，并忽略了在动态动作空间中导航这类关键挑战。此外，这些基准经常忽略诸如**时间动态**这类关键现实约束——而时间动态对评估智能体高效规划与多任务处理能力是必要的。

---

## 10 讨论 (Discussion)

**原文 (摘译)**: 本综述探索了把 LLM 用作智能体与工具去完成复杂自主任务的迅速普及，对既有基于 LLM 的框架做了全面检视，并讨论了智能体智能所必需的认知与运行组件。通过分析广泛的前人工作，作者识别出这些系统如何被架构化、支撑其自主性的能力，以及当前限制其可扩展性的约束；把最常用的方法及其在各类应用领域中、跨单智能体与多智能体系统的实现做了归类。总体而言，本综述为理解 LLM 智能体与工具的发展轨迹提供了连贯的基础，可用于指引这一快速演变领域的未来进展。

- **基座 LLM（RQ1）**：近期研究显示 **GPT-4 是当前占主导的基座模型，被 55 项研究引用**，其次是 **23 项研究引用 GPT-3.5**；尽管存在成本与访问限制，它仍确立了性能基准。GPT 变体承担三种角色：第一，作为黄金标准的消融参照；第二，作为与开源模型协作的多智能体伙伴；第三，作为智能体栈中的主要推理模块。除 OpenAI 模型外，Anthropic 的 **Claude 3 系列**是突出的专有替代品 [23,40,59,90]；Google 的 **Gemini** 在超长上下文推理与文档级规划上见长。与此同时，开源生态正在快速推进，缩小性能差距：LLaMA-2/3、Mistral、Gemini、Qwen、DeepSeek、Vicuna、WizardLM 与 GLM-4 越来越多地被用于编码、规划与对话；CodeLLaMA 与 ToolLLaMA 这样的专用衍生模型表明，**任务特定预训练可以在不完全重训的前提下产生领域专长**；对于受限环境，Phi-2、Phi-3.5 Mini、Gemini-2B 与 Mistral-7B 更高效；最后，CLIP、Stable Diffusion XL 与 VQ-GAN 带来的多模态让 LLM 智能体从文本走向视觉与界面自动化。
- **外部工具集成（RQ2）**：作者发现，**集成外部工具是 LLM 自主性的主要驱动力**。与丰富的计算资源、Web API、知识图谱、代码执行、RESTful 服务库 [50] 与高保真仿真器搭配的 LLM 提升了智能体能力。来自领域特定来源的实时数据检索提升 RAG 准确率，而 Speechly 这样的语音识别工具支持真实世界交互。AI2-THOR、ALFWorld 与 SMAC 这样的环境，经 ROS 2 与 Gazebo 之类的平台接入，证明 LLM 能在动态与交互式设定中感知状态、推理并行动 [13,42,99,104,118]。总体而言，这些模式强烈表明**外部工具访问是获取最新知识、支撑现代 LLM 智能体感知、行动与推理的基本机制**。
- **智能体框架（RQ3）**：分析显示单智能体场景由 **ReAct 与 Reflection 主导**，优先精简的推理—行动整合与迭代式自我改进：ReAct 的思维—动作序列支撑动态任务适应，Reflexion 则通过基于记忆的学习与反馈精炼表现 [13]；这些框架擅长需要适应性、低基础设施与自我引导纠错的任务。多智能体实现偏好 **AutoGen 与 CAMEL**，适合交互、角色区分与集体规划 [213]：AutoGen 的会话编程支持异步、模块化的通信工作流；CAMEL 的角色条件框架让智能体通过结构化的多轮对话协作解题。这些能力对多步推理、分布式系统设计或协作式创造力至关重要——此时智能体半独立地运行，同时保持群体目标。**LangChain** 在单智能体与多智能体设定中都兼容，涵盖链式推理步骤、记忆访问与工具使用 [35,112]；**MetaGPT** 把软件工程惯例整合进较少被提及的框架，而 **AIDE** [86] 与 **BDI** [99] 聚焦可解释性与逻辑行为，在**规则受限领域**发挥作用。趋势正从**指令绑定式架构转向自适应、角色感知与协调驱动的系统**；ReAct、Reflexion、LangChain 与 AutoGen 的广泛使用表明，**推理、记忆整合与协作执行**已成为核心能力的收敛点。
- **推理、规划与记忆（RQ4）**：这些机制的整合塑造了 LLM 智能体的发展。
- **提示、微调与记忆增强（RQ5）**：见第 8 节。
- **评估与基准（RQ6）**：见第 9 节。

**译文**:

本综述探索了把 LLM 用作智能体与工具去完成复杂自主任务的迅速普及，对既有基于 LLM 的框架做了全面检视，并讨论了智能体智能所必需的认知与运行组件。作者把最常用的方法及其在各类应用领域中、跨单智能体与多智能体系统的实现做了归类。总体而言，本综述为理解 LLM 智能体与工具的发展轨迹提供了连贯的基础。

**基座 LLM（RQ1）。**GPT-4 是当前占主导的基座模型，被 55 项研究引用，其次是 23 项研究引用 GPT-3.5；它承担三种角色：黄金标准的消融参照、与开源模型协作的多智能体伙伴、智能体栈中的主要推理模块。Claude 3 系列是突出的专有替代品；Gemini 在超长上下文推理与文档级规划上见长。开源生态正在快速推进并缩小性能差距，CodeLLaMA 与 ToolLLaMA 说明任务特定预训练可以在不完全重训的前提下产生领域专长；Phi-2、Phi-3.5 Mini、Gemini-2B 与 Mistral-7B 更适合受限环境；CLIP、Stable Diffusion XL 与 VQ-GAN 带来的多模态让 LLM 智能体从文本走向视觉与界面自动化。

**外部工具集成（RQ2）。**集成外部工具是 LLM 自主性的主要驱动力：丰富的计算资源、Web API、知识图谱、代码执行、RESTful 服务库与高保真仿真器提升智能体能力；来自领域特定来源的实时数据检索提升 RAG 准确率，Speechly 这样的语音识别工具支持真实世界交互；AI2-THOR、ALFWorld 与 SMAC 经 ROS 2 与 Gazebo 之类的平台接入，证明 LLM 能在动态与交互式设定中感知状态、推理并行动。总体而言，这些模式强烈表明**外部工具访问是获取最新知识、支撑现代 LLM 智能体感知、行动与推理的基本机制**。

**智能体框架（RQ3）。**单智能体场景由 ReAct 与 Reflection 主导；多智能体实现偏好 AutoGen 与 CAMEL，LangChain 在单／多设定中都兼容，MetaGPT 整合软件工程惯例，AIDE 与 BDI 聚焦可解释性与逻辑行为、在规则受限领域发挥作用。趋势正从指令绑定式架构转向自适应、角色感知与协调驱动的系统；ReAct、Reflexion、LangChain 与 AutoGen 的广泛使用表明，推理、记忆整合与协作执行已成为核心能力的收敛点。

---

## 11 未来方向 (Future Directions)

**原文 (摘译)**: 本节给出**十个未来方向**，分三小节展开。

**译文**:

本节给出十个未来方向，分三小节展开。

---

### 11.1 朝向可验证推理与鲁棒的自我改进 (Towards verifiable reasoning and robust self-improvement)

**原文 (摘译)**: 未来研究应聚焦两个关键目标：**使智能体推理透明且可验证**，以及**开发不损害安全的可靠自我改进方法**——这两项能力对**错误可能产生严重后果的高风险环境**至关重要。

- **可验证推理**：把 LLM 与传统符号 AI 方法（如 BDI 智能体）结合，可实现可验证的决策并提升安全性 [99]。可验证性的一个关键方面是**识别并处理推理过程中的缺陷**——**FG-PRM** 的研究 [212] 通过对数学推理中的错误做分类并训练奖励模型来识别与惩罚这些错误，做得可靠。
- **强自我改进**：目标是让智能体**无需重训**也能从经验中学习。通过 **Reflexion** 等策略，智能体可以反思自身表现、从错误中学习，用**口头强化学习（verbal RL）**并建立这些反思的记忆以指导后续尝试 [13]；**RISE** [29] 运用**递归式内省**通过持续的自我纠错过程微调模型，随时间改进其输出；后续工作可把这些策略用于开发**生物医学图像分割**智能体——它迭代式自我改进、减少对持续大规模人工标注的依赖，并适应患者特定的图像差异。**多智能体动态**也是推动自我改进的稳健方法：**CORY** 框架 [41] 把模型拆成**开拓者与观察者**两类智能体，通过协作式强化学习共同演化，提升了韧性并避免了传统 RL 微调中常见的策略失败；**COPPER** [107] 等框架设有专门的**反思者智能体**，向其他智能体提供有针对性的建设性反馈，通过系统化的自我改进循环改善团队协作；**AgentOptimizer** [108] 建议把**智能体工具当作可学习参数**，通过改进工具实现任务适应；**AVATAR** [49] 则用**比较器模块**对正反例同时推理，自动化了工具使用的提示优化。把结构化推理、内省式学习与自适应能力结合起来，正推动 LLM 智能体走向更可靠、更透明、更持续改进。

**译文**:

未来研究应聚焦两个关键目标：使智能体推理透明且可验证，以及开发不损害安全的可靠自我改进方法——这两项能力对错误可能产生严重后果的高风险环境至关重要。

**可验证推理**方面，把 LLM 与传统符号 AI 方法（如 BDI 智能体）结合可实现可验证决策并提升安全性；可验证性的关键 aspect 是识别并处理推理过程中的缺陷——FG-PRM 通过对数学推理中的错误做分类并训练奖励模型来识别与惩罚这些错误。

**强自我改进**方面，目标是让智能体无需重训也能从经验中学习：通过 Reflexion 等策略，智能体可反思自身表现、从错误中学习，用口头强化学习建立反思记忆以指导后续尝试；RISE 运用递归式内省通过持续的自我纠错过程微调模型——后续工作可把这些策略用于开发生物医学图像分割智能体，迭代式自我改进并适应患者特定的图像差异。多智能体动态也是推动自我改进的稳健方法：CORY 把模型拆成开拓者与观察者两类智能体，通过协作式强化学习共同演化，提升韧性并避免传统 RL 微调中常见的策略失败；COPPER 设有专门的反思者智能体，向其他智能体提供有针对性的建设性反馈；AgentOptimizer 建议把智能体工具当作可学习参数；AVATAR 则用比较器模块对正反例同时推理，自动化了工具使用的提示优化。

---

### 11.2 朝向可扩展、自适应与协作的 LLM 智能体系统 (Towards scalable, adaptive, and collaborative LLM-based agent systems)

**原文 (摘译)**: 未来研究应增强 LLM 智能体的**可扩展性、适应性与实时运行能力**，以支撑在多模态与领域特定环境中的部署 [72,77,85,102]。在内部智能体推理与学习之外，还需**基础设施层面的改进**（KV 缓存与优化解码器、面向边缘硬件的轻量级智能体部署、流式交互的低延迟架构）、**多智能体协作增强**（人类启发的社会基础对话策略、上下文感知与意图推断、用于交通／仓储／无人机的轻量级智能体）、**协商密集型仿真**（Lewis 式协调游戏、Diplomacy 的战略协商与欺骗检测、多智能体紧急情况下的推理评估）、**开源基础**（LLaMA-2-70B 这样可访问、可扩展、可复现的开源基础，集体开发安全有效的社会对齐智能体系统）与**应用扩展**（基于手势的接口、EHR 预测、协作游戏、持续学习与协同进化训练、提示精炼方法）。

**译文**:

未来研究应增强 LLM 智能体的可扩展性、适应性与实时运行能力，以支撑在多模态与领域特定环境中的部署。除内部智能体推理与学习之外，还需：基础设施层面的改进（KV 缓存与优化解码器、边缘硬件上的轻量级智能体、流式交互的低延迟架构）；多智能体协作增强（人类启发的社会基础对话策略、上下文感知与意图推断、用于交通／仓储／无人机的轻量级智能体）；协商密集型仿真（Lewis 式协调游戏、Diplomacy 的战略协商与欺骗检测、多智能体紧急情况下的推理评估）；开源基础（LLaMA-2-70B 这样可访问、可扩展、可复现的开源基础，集体开发安全有效的社会对齐智能体系统）；以及应用扩展（基于手势的接口、EHR 预测、协作游戏、持续学习与协同进化训练、提示精炼方法）。

---

### 11.3 深化人机共生 (Deepening the human-agent symbiosis)

**原文 (摘译)**: 未来研究应增强 LLM 智能体在**复杂、动态、开放、高风险环境**中的自主性、对齐性与实际可部署性，在**建设性自主与安全约束之间取得平衡**。重点包括：**长期个性化**——构建随时间持久演化的用户模型，同时处理记忆与隐私问题（如 PrivacyAsst [90] 所述），这类个性化需要整合多模态能力并把交互模态对齐到用户偏好；**意图识别与共创交互**；**伦理与社会风险**（拟人化与过度信任、儿童与老人等弱势群体的敏感信息保护、道德责任归属的「问责鸿沟」）；**安全防护**（抵抗越狱攻击、检测由环境信号触发的后门攻击、多轮对话与多源信息下的鲁棒性）；**持续优化**（协同解码、轻量级模块化执行、高效缓存机制），最终目标是**技术熟练 + 伦理对齐 + 情感感知 + 隐私保护**的综合集成能力。论文的最终愿景是：智能体在复杂工作流中的**有意义整合**——超越纯粹的技术能力。

**译文**:

未来研究应增强 LLM 智能体在复杂、动态、开放、高风险环境中的自主性、对齐性与实际可部署性，在建设性自主与安全约束之间取得平衡。重点包括：长期个性化——构建随时间持久演化的用户模型，同时处理记忆与隐私问题，这类个性化需要整合多模态能力并把交互模态对齐到用户偏好；意图识别与共创交互；伦理与社会风险（拟人化与过度信任、儿童与老人等弱势群体的敏感信息保护、道德责任归属的「问责鸿沟」）；安全防护（抵抗越狱攻击、检测由环境信号触发的后门攻击、多轮对话与多源信息下的鲁棒性）；持续优化（协同解码、轻量级模块化执行、高效缓存机制）。最终目标是**技术熟练 + 伦理对齐 + 情感感知 + 隐私保护**的综合集成能力——论文的最终愿景是智能体在复杂工作流中的有意义整合，超越纯粹的技术能力。

---

## 12 结论 (Conclusion)

**原文 (摘译)**: 本文对基于 LLM 的智能体以及这类系统内部的工具集成做了全面概览。我们通过回答**七个聚焦的研究问题**，考察了提示工程、微调、记忆增强与工具使用如何促成 LLM 智能体的构建。

作者观察到**单智能体系统优先考虑自主性与内省式决策**，而**多智能体系统聚焦协调、角色分配与协作式规划**；**关键在于这一区分具有领域敏感性**——多智能体配置在需要社交智能、协作式问题求解与高风险决策支持的领域展现出显著优势。**集成外部工具、实时数据源与多模态系统**已成为使 LLM 智能体能够执行**超越预训练模型局限的任务**的关键。与此同时，这些智能体的**评估正从静态准确率基准转向动态的过程导向方法**。

作者还考察了 LLM 智能体部署于敏感环境时的**关键局限与安全顾虑**：安全风险、性能局限、在动态或个性化设置中的适应性，以及信任、可解释性与智能体共进化的挑战。**应对这些挑战将确保未来应用中的可靠性、信任与效率**。未来工作应聚焦两个关键目标：(1) 使智能体推理透明且可验证，(2) 开发不损害安全的可靠自我改进方法——在错误可能产生严重后果的高风险环境中尤其关键。**确保 LLM 智能体值得信任、有韧性、且与领域特定要求对齐，将是其跨学科负责任部署的核心。**

**译文**:

本文对基于 LLM 的智能体以及这类系统内部的工具集成做了全面概览。我们通过回答七个聚焦的研究问题，考察了提示工程、微调、记忆增强与工具使用如何促成 LLM 智能体的构建。

作者观察到单智能体系统优先考虑自主性与内省式决策，而多智能体系统聚焦协调、角色分配与协作式规划；关键在于这一区分具有领域敏感性——多智能体配置在需要社交智能、协作式问题求解与高风险决策支持的领域展现出显著优势。集成外部工具、实时数据源与多模态系统已成为使 LLM 智能体能够执行超越预训练模型局限的任务的关键。与此同时，这些智能体的评估正从静态准确率基准转向动态的过程导向方法。

作者还考察了 LLM 智能体部署于敏感环境时的关键局限与安全顾虑：安全风险、性能局限、在动态或个性化设置中的适应性，以及信任、可解释性与智能体共进化的挑战。作者的结论是：未来工作应聚焦两个关键目标——使智能体推理透明且可验证，以及开发不损害安全的可靠自我改进方法；这些能力在错误可能产生严重后果的高风险环境中至关重要。确保 LLM 智能体值得信任、有韧性、且与领域特定要求对齐，将是其跨学科负责任部署的核心。

---

## 参考文献 (References)

**原文 (摘译)**: PDF 第 28–38 页为参考文献列表，共 **216 条**，按 arXiv 会议模板编号 [1]–[216]，正文引用编号与之一一对应。本译文不逐条翻译文献条目。

**译文**:

参考文献共 216 条，按原文编号 [1]–[216] 列出，正文中的引用标记与之一一对应。
