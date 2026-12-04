# 基于大语言模型的智能体的终身学习：一份路线图 — 全文中文翻译（第 1/4 卷）

> **译者按**: 本译文以本地存档的 `lifelong-learning-llm-agents-2501.07278.pdf`（1,587,337 字节，46 页，首页水印 `arXiv:2501.07278v2 [cs.AI] 11 Jan 2026`）为底本，逐节对照 PDF 原文翻译。**本卷是本篇的首次规范翻译**：仓库里此前存在两份早期稿——`lifelong-learning-llm-agents-2501.07278_全文翻译.md`（14,610 字节，实为中文解读提纲而非翻译）与 `lifelong-learning-llm-agents-2501.07278_中文翻译.md`（21,278 字节，节译）。两份早期稿已并入本规范译稿，其正文内容逐节重新核对 PDF 后改写。早期稿中未予保留的内容主要是：早期稿指向 `images/lifelong-learning-llm-agents-2501.07278/` 的图片链接（该图片目录在本仓中并不存在，属失效链接，故只保留图注文本）、早期稿末尾的「关于图表说明」表（本译文改为在各节相应位置保留图注），以及早期稿的「工程解读」「译者后记」等原创段落。
>
> 早期稿与 PDF 不符之处已在改写中修正：早期稿把第 15 节标题写成「关键挑战、限制与未来方向」，而 PDF 实际标题是 `PRACTICAL INSIGHTS AND FUTURE DIRECTIONS`（实践洞见与未来方向），该节讲的是四个方向上的研究展望而非挑战清单；早期稿把第 13 节概括为「任务成功率 / 灾难性遗忘率 / 知识迁移率 / 学习效率 / 长期一致性」五项，与 PDF §13.1 实际给出的五个指标（平均性能 AP、平均增量性能 AIP、遗忘度量 FGT、后向迁移 BWT、前向迁移 FWT）不是同一套东西；早期稿称三模块划分「遵循先前工作 [14] 的框架……我们采用『记忆』模块（[14] 中提出）而非『脑』模块」，而 PDF 原文是沿用 [14] 的三分框架、只把其中的 Brain 模块换成 Memory 模块。
>
> 本篇是综述，全文十六章：§1 Introduction、§2 Related Work、§3 Building Lifelong Learning LLM Agents、§4 Perception Design: Single-Modal Perception、§5 Perception Design: Multimodal Perception、§6 Memory Design: Working Memory、§7 Memory Design: Episodic Memory、§8 Memory Design: Semantic Memory、§9 Memory Design: Parametric Memory、§10 Action Design: Grounding Actions、§11 Action Design: Retrieval Actions、§12 Action Design: Reasoning Actions、§13 Evaluation of Lifelong LLM Agents、§14 Application of Lifelong LLM Agents、§15 Practical Insights and Future Directions、§16 Conclusion。因篇幅超过单文件上限（102,400 字节），译文按章分为四卷：**本卷为第 1/4 卷**，含标题页信息、摘要与 §1–§3；第 2/4 卷含 §4–§7；第 3/4 卷含 §8–§10；第 4/4 卷含 §11–§16 与参考文献。
>
> 公式 (1)–(18) 的符号按 PDF 排版还原；PDF 文本抽取会丢失希腊字母与加粗数学字体，个别符号（如观测集合 Ω、策略 π、经验回放的轨迹符号 τ）已依据 PDF 页面渲染图逐一核对。表 1（既有综述四维对照）已渲染 PDF 第 4 页核对每行的 `!` 标记落位；表 4（偏好优化损失函数）的公式在 PDF 第 23 页渲染核对；§13.1 的五个指标公式在 PDF 第 30 页渲染核对。

- **ArXiv**: 2501.07278v2 [cs.AI]
- **作者**: Junhao Zheng\*, Chengming Shi\*, Xidi Cai\*, Qiuke Li\*, Duzhen Zhang, Chenxing Li, Dong Yu, Qianli Ma
- **机构**: 华南理工大学（School of Computer Science and Engineering, South China University of Technology）· MBZUAI（Mohamed bin Zayed University of Artificial Intelligence）· 腾讯 AI Lab（Tencent AI Lab）
- **发表**: 2026-01-11（arXiv v2；PDF 未标注同行评审状态）
- **PDF**: 1,587,337 字节 · 46 页

---

## 标题页与元信息

**英文原题**：Lifelong Learning of Large Language Model-based Agents: A Roadmap

**作者**：Junhao Zheng\*, Chengming Shi\*, Xidi Cai\*, Qiuke Li\*, Duzhen Zhang, Chenxing Li, Dong Yu (ID, Fellow, IEEE), Qianli Ma† (Member, IEEE)

- 带 \* 者为共同第一作者：Junhao Zheng、Chengming Shi、Xidi Cai、Qiuke Li、Qianli Ma
- † 为通讯作者：Qianli Ma

**机构**（按 PDF 作者脚注）：

| 作者 | 机构 | 邮箱 |
|---|---|---|
| Junhao Zheng、Chengming Shi、Xidi Cai、Qiuke Li、Qianli Ma | School of Computer Science and Engineering, South China University of Technology, Guangzhou 510006, China | junhaozheng47@outlook.com；cscmshi@mail.scut.edu.cn；xidicai067@gmail.com；lqk867543@gmail.com；qianlima@scut.edu.cn |
| Duzhen Zhang | Mohamed bin Zayed University of Artificial Intelligence, Abu Dhabi, UAE | bladedancer957@gmail.com |
| Chenxing Li | Tencent, AI Lab, Beijing, China | chenxingli@tencent.com |
| Dong Yu | Tencent, AI Lab, Bellevue, WA 98004 USA | dyu@global.tencent.com |

**Index Terms**：Lifelong Learning, Continual Learning, Incremental Learning, Large Language Model, AI Agent, AGI

**配套资源**：https://github.com/qianlima-lab/awesome-lifelong-llm-agent

**出版形式**：IEEE 期刊模板投稿件（页眉 `JOURNAL OF LATEX CLASS FILES, JANUARY 2025`），PDF 未标注同行评审状态，也未标注会议或期刊名称。

---

## 摘要

**原文**

```text
Abstract—Lifelong learning, also known as continual or incremental learning, is a crucial component for advancing Artificial General
Intelligence (AGI) by enabling systems to continuously adapt in dynamic environments. While large language models (LLMs) have
demonstrated impressive capabilities in natural language processing, existing LLM agents are typically designed for static systems and
lack the ability to adapt over time in response to new challenges. This survey is the first to systematically summarize the potential
techniques for incorporating lifelong learning into LLM-based agents. We categorize the core components of these agents into three
modules: the perception module for multimodal input integration, the memory module for storing and retrieving evolving knowledge,
and the action module for grounded interactions with the dynamic environment. We highlight how these pillars collectively enable
continuous adaptation, mitigate catastrophic forgetting, and improve long-term performance. This survey provides a roadmap for
researchers and practitioners working to develop lifelong learning capabilities in LLM agents, offering insights into emerging trends,
evaluation metrics, and application scenarios. Relevant literature and resources are available at
https://github.com/qianlima-lab/awesome-lifelong-llm-agent.
Index Terms—Lifelong Learning, Continual Learning, Incremental Learning, Large Language Model, AI Agent, AGI
```

**译文**

终身学习（lifelong learning，也称持续学习 continual learning 或增量学习 incremental learning）是通过让系统能够在动态环境中持续适应，从而推进人工通用智能（Artificial General Intelligence，AGI）的关键部件。尽管大语言模型（large language model，LLM）在自然语言处理上展现出令人印象深刻的能力，现有的 LLM 智能体通常仍被设计成静态系统，缺乏随时间响应新挑战而适应的能力。本综述是首篇系统总结"把终身学习引入基于 LLM 的智能体"这一潜在技术的工作。我们把这些智能体的核心部件划分为三个模块：负责多模态输入整合的**感知模块**（perception module），负责存储与检索演化中知识的**记忆模块**（memory module），以及负责与动态环境做锚定交互的**行动模块**（action module）。我们强调这三大支柱如何共同促成持续适应、缓解灾难性遗忘（catastrophic forgetting）、并提升长期性能。本综述为致力于在 LLM 智能体中开发终身学习能力的研究者与实践者提供路线图，并给出新兴趋势、评估指标与应用场景方面的洞见。相关文献与资源见 https://github.com/qianlima-lab/awesome-lifelong-llm-agent 。

**索引词**：终身学习、持续学习、增量学习、大语言模型、AI 智能体、AGI

---

## 1 引言

### 1 引言（原文）

```text
“Intelligence is the ability to adapt to change.”
—Stephen Hawking

LIFELONG learning [1], [2], also known as continual or incremental learning [3], [4], has become a key focus in the development of
intelligent systems. As shown in Figure 1, lifelong learning has attracted increasing research attention in recent years. It plays a
crucial role in allowing these systems to continuously adapt and improve over time. As noted by Legg et al. [5], human intelligence is
fundamentally about fast adaptation to a wide range of environments, highlighting the need for AI systems to exhibit this same level
of adaptability. Lifelong learning refers to a system’s ability to acquire, integrate, and retain knowledge while avoiding the
forgetting of previously learned information. This ability is particularly important for systems that operate in dynamic, complex
environments, where new tasks and challenges frequently arise. In contrast to traditional machine learning models, which are
typically trained on fixed datasets and optimized for specific tasks, lifelong learning systems are designed to evolve. They
accumulate new knowledge and continuously refine their capabilities as they encounter new situations.

Despite its potential, there remains a significant gap between advancements in AI and the practical application of lifelong learning.
While humans can naturally integrate new knowledge while retaining the old, current AI systems face two main challenges in lifelong
learning: catastrophic forgetting [6] and loss of plasticity [7], [8]. These challenges form the stability-plasticity dilemma [9]. On
one hand, catastrophic forgetting occurs when systems forget previously learned information as they learn new tasks, which is
particularly problematic when the environment changes. On the other hand, the loss of plasticity refers to the system’s inability to
adapt to new tasks or environments. These two issues represent opposing ends of the learning spectrum: static systems avoid
forgetting but lack the ability to adapt, while systems focused on adaptation are at risk of forgetting past knowledge. Overcoming
this dilemma is key to advancing artificial intelligence and is a foundational challenge on the path to Artificial General Intelligence
(AGI) [5].
```

**图 1**。终身学习与 LLM 智能体相关论文的发表数量（数据来自 Google Scholar）。近三年该领域论文数量快速增长。

### 1.1 构建终身学习 LLM 智能体的动机

**原文**

```text
The recent advancements in large language models (LLMs) [11], [12] have significantly transformed the field of natural language
processing. Models like GPT-4 [12] are designed to process and generate human-like text by learning from vast amounts of textual
data. They excel in tasks such as text generation, machine translation, and question answering due to their ability to understand
complex language patterns. However, traditional LLMs [11], [12] are static after training, meaning they cannot adapt to new tasks or
environments once deployed. Their knowledge remains fixed, and they struggle to integrate new information without retraining, limiting
their applicability in dynamic real-world scenarios.

In contrast, LLM agents represent a more advanced form of artificial intelligence. Unlike standard LLMs, which process input text and
generate output based on prior training, LLM agents [13], [14] are autonomous entities capable of interacting with their environment.
These agents can perceive multimodal data (e.g., text, images, sensory data), store this information in memory, and take actions to
influence or respond to their surroundings [15]–[17]. Designed to continuously adapt to new contexts, LLM agents learn from their
interactions and experiences, improving their decision-making capabilities over time. Illustrations are provided in Figure 2 and
Figure 3.

The motivation for incorporating lifelong learning into LLM agents arises from the need to develop intelligent systems that can not
only adapt to new tasks but also retain and apply prior knowledge across a wide range of dynamic environments, aligning with Legg et
al.’s [5] view of intelligence as fast adaptation to a wide range of environments. Currently, existing LLM agents are typically
developed as static systems, limiting their ability to evolve in response to new challenges. Moreover, most lifelong learning
research on LLMs [1], [4] focuses on handling ever-changing data distributions without interacting with an environment. For example,
continual fine-tuning of LLMs to adapt to instructions from specific domains [1]. However, these approaches still treat LLMs as
static black-box systems and do not address the practical need for LLMs to learn interactively within real-world environments.
Figure 2 compares the traditional lifelong learning paradigm with the novel paradigm of LLM agents that interact with dynamic
environments, as discussed in this survey.

In real-world applications, LLM agents are expected to adapt to diverse environments such as gaming, web browsing, shopping,
household tasks, and operating systems without the need to design separate agents for each new context. By incorporating lifelong
learning capabilities, these agents can overcome such limitations. They continuously learn and store knowledge from multiple
modalities (e.g., visual, textual, sensory data), enabling real-time adaptation and decision-making as environments change
[18]–[21]. Integrating lifelong learning into LLM agents unlocks their full potential for dynamic real-world applications [22], [23].
Consequently, these agents can evolve continuously, acquire new knowledge, and preserve critical information, enhancing their
adaptability and versatility. This ongoing learning process is essential for environments where new challenges regularly emerge, such
as in autonomous robotics, interactive assistants, and adaptive decision-support systems [14]. An illustration of a lifelong learning
LLM agent is provided in Figure 4.
```

**译文**

大语言模型近期的进展显著改变了自然语言处理领域。GPT-4 这类模型被设计成通过从海量文本数据中学习来处理与生成类人文本；凭借理解复杂语言模式的能力，它们在文本生成、机器翻译、问答等任务上表现优异。然而传统 LLM 在训练之后是静态的——一旦部署便无法适应新任务或新环境。其知识保持固定，难以在不重训练的情况下整合新信息，从而限制了它在动态真实场景中的适用性。

与之相对，LLM 智能体代表了人工智能的一种更高级形态。与"处理输入文本并依据既有训练生成输出"的标准 LLM 不同，LLM 智能体是能够与所处环境交互的自主实体。这类智能体可以感知多模态数据（如文本、图像、传感数据），把信息存入记忆，并通过采取行动来影响或响应周遭环境。它们被设计为持续适应新语境，从交互与经验中学习，随时间提升决策能力。图 2 与图 3 给出了示意。

把终身学习引入 LLM 智能体的动机，来自这样一种需求：不仅要开发能适应新任务的智能系统，还要能在广泛的动态环境中保留并运用既有知识，这与 Legg 等人对智能"快速适应广泛环境"的定义相一致。当前 LLM 智能体通常被开发成静态系统，限制了它们随新挑战演化的能力；而多数针对 LLM 的终身学习研究聚焦于在不与环境交互的前提下处理不断变化的数据分布，例如为适配特定领域指令而对 LLM 做持续微调。然而这类方法仍把 LLM 当作静态黑盒系统，没有回应"LLM 在真实环境中交互式学习"这一实际需求。图 2 对比了传统终身学习范式与本综述讨论的、与动态环境交互的 LLM 智能体这一新范式。

在真实应用中，人们期望 LLM 智能体能够适应游戏、网页浏览、购物、家居任务、操作系统等多种环境，而不必为每一种新语境单独设计一个智能体。引入终身学习能力后，这些智能体可以突破上述限制：它们从多种模态（如视觉、文本、传感数据）持续学习并存储知识，从而在环境变化时做到实时适应与决策。把终身学习引入 LLM 智能体，解锁了它们在动态真实应用中的全部潜力。于是这些智能体能够持续演化、获取新知识并保全关键信息，增强适应性与通用性。这种持续学习过程对于新挑战经常出现的环境至关重要，例如自主机器人、交互式助手与自适应决策支持系统。图 4 给出了一个终身学习 LLM 智能体的示意。

**图 2**。LLM 的终身学习与 LLM 智能体的终身学习之对比。(a) LLM 的传统终身学习范式：LLM 被视为没有环境反馈的静态黑盒系统；(b) 本综述聚焦的 LLM 智能体终身学习新范式：智能体与不断变化的环境交互。细节参见图 4。

**图 3**。一个终身学习 LLM 智能体可以通过交互适应环境并实现行为演化（改编自 AWM）。

**图 4**。基于大语言模型的智能体中的终身学习示意。在真实应用中，LLM 智能体被期望适应游戏、网页浏览、购物、家居任务、操作系统等多种环境，而不必为每个新环境单独设计专用智能体。

### 1.2 本综述的范围

**原文**

```text
This survey provides a comprehensive overview of the key concepts, techniques, and challenges involved in developing lifelong
learning systems for LLM-based agents. As the first survey to systematically summarize potential techniques for lifelong learning
in LLM agents, it addresses the following research questions (RQs):

RQ1: What are the core concepts, development processes, and fundamental architectures of LLM agents designed for lifelong learning?
(Section 3)
RQ2: How can LLM agents continuously perceive and process single-modal and multi-modal data to adapt to new environments and tasks?
(Sections 4, 5)
RQ3: What strategies can mitigate catastrophic forgetting and enable the retention of previously learned knowledge? (Sections 6, 7, 8, 9)
RQ4: How can LLM agents perform various actions, such as grounding, retrieval, and reasoning, in dynamic environments? (Sections 10, 11, 12)
RQ5: What evaluation metrics and benchmarks are used to assess the performance of lifelong learning in LLM agents? (Section 13)
RQ6: What are the real-world applications and use cases of lifelong learning LLM agents, and how do they benefit from continuous
adaptation? (Section 14)
RQ7: What are the key challenges, limitations, and open problems in the development of lifelong learning for LLM-based agents?
(Section 15)

By addressing these research questions, this survey serves as a step-by-step guide for understanding the design, challenges, and
applications of lifelong learning in LLM agents. It reviews state-of-the-art techniques and highlights emerging trends and future
directions for research in this rapidly evolving field.
```

**译文**

本综述全面介绍了为基于 LLM 的智能体开发终身学习系统所涉及的关键概念、技术与挑战。作为首篇系统总结 LLM 智能体终身学习潜在技术的综述，它要回答以下研究问题（research question，RQ）：

- **RQ1**：为终身学习设计的 LLM 智能体，其核心概念、开发过程与基础架构是什么？（第 3 节）
- **RQ2**：LLM 智能体如何持续感知并处理单模态与多模态数据，以适应新环境与新任务？（第 4、5 节）
- **RQ3**：哪些策略可以缓解灾难性遗忘并实现既有知识的保留？（第 6、7、8、9 节）
- **RQ4**：LLM 智能体如何在动态环境中执行锚定、检索、推理等各类行动？（第 10、11、12 节）
- **RQ5**：有哪些评估指标与基准被用于评估 LLM 智能体中终身学习的性能？（第 13 节）
- **RQ6**：终身学习 LLM 智能体的真实世界应用与用例是什么，它们如何从持续适应中获益？（第 14 节）
- **RQ7**：基于 LLM 的智能体终身学习在发展中有哪些关键挑战、局限与开放问题？（第 15 节）

通过回答这些研究问题，本综述充当了一份理解 LLM 智能体终身学习之设计、挑战与应用的循序指南。它回顾了当前最先进的技术，并强调这一快速演进领域的新兴趋势与未来方向。

### 1.3 本综述的贡献

**原文**

```text
To the best of our knowledge, this is the first survey that systematically reviews the latest advancements at the intersection of
lifelong learning and LLM agents. The main contributions of this survey are as follows:

Foundational Overview: Provides a thorough overview of the foundational concepts and architectures essential for implementing
lifelong learning in LLM agents.
In-Depth Component Analysis: Examines key components, including perception, memory, and action modules, that enable adaptive behavior
in LLM agents.
Comprehensive Discussion: Discusses real-world applications, evaluation metrics, benchmarks, as well as key challenges and future
research directions in the domain of lifelong learning for LLM agents.
```

**译文**

据我们所知，本综述是首篇系统考察终身学习与 LLM 智能体交叉领域最新进展的综述。主要贡献如下：

- **基础概览**：全面介绍了在 LLM 智能体中实现终身学习所必需的基础概念与架构。
- **深入的部件分析**：考察了使 LLM 智能体具备自适应行为的关键部件，包括感知、记忆与行动三个模块。
- **全面讨论**：讨论了 LLM 智能体终身学习领域的真实世界应用、评估指标、基准，以及关键挑战与未来研究方向。

### 1.4 综述结构

**原文（摘译）**

```text
This survey is organized as follows. Section 2 reviews related surveys and literature on LLM agents and lifelong learning.
Section 3 introduces the foundational concepts, development processes, and overall architecture of LLM agents designed for lifelong
learning. Sections 4 and 5 discuss the design of lifelong learning LLM agents from a perceptual perspective, focusing on single-modal
and multi-modal approaches, respectively. Sections 6, 7, 8, and 9 examine the design of LLM agents from a memory perspective, covering
working memory, episodic memory, semantic memory, and parametric memory. Sections 10, 11, and 12 explore the design of LLM agents from
the action perspective, including grounding actions, retrieval actions, and reasoning actions. Section 13 presents evaluation metrics
and benchmarks for assessing lifelong learning in LLM agents. Section 14 delves into real-world applications and use cases of lifelong
learning LLM agents. Section 15 offers practical insights and outlines future research directions. Finally, Section 16 concludes the
survey.
```

**译文**

本综述的组织方式如下：第 2 节回顾与 LLM 智能体和终身学习相关的综述与文献；第 3 节介绍为终身学习设计的 LLM 智能体的基础概念、开发过程与整体架构；第 4、5 节从感知角度讨论终身学习 LLM 智能体的设计，分别聚焦单模态与多模态方法；第 6、7、8、9 节从记忆角度考察 LLM 智能体的设计，涵盖工作记忆、情景记忆、语义记忆与参数化记忆；第 10、11、12 节从行动角度探讨 LLM 智能体的设计，包括锚定行动、检索行动与推理行动；第 13 节给出评估 LLM 智能体终身学习的评估指标与基准；第 14 节深入讨论终身学习 LLM 智能体的真实世界应用与用例；第 15 节给出实践洞见并勾勒未来研究方向；最后第 16 节对全文作结。

**表 1**：本文工作与既有综述之间的联系与差异汇总。"Scope"一列中：LLMs 指大语言模型，LL 指终身学习，NLP 指自然语言处理；`!` 表示该综述明确涉及对应领域。

| Survey | Contribution | LLMs | LL | NLP | Agents |
|---|---|:---:|:---:|:---:|:---:|
| Zheng et al. [1] | A survey on lifelong learning methods for LLMs. | ! | ! | ! | |
| Wu et al. [24] | A survey on continual learning stage for LLMs. | ! | ! | | |
| Shi et al. [25] | A survey on LLMs within the context of continual learning. | ! | ! | | |
| Ke and Liu [26] | A survey on continual learning of natural language processing tasks. | | ! | ! | |
| Zhou et al. [27] | A survey on continual Learning with pre-trained models. | | ! | | |
| Wang et al. [4] | A survey on settings, foundations, methods and applications of continual learning. | | ! | | |
| Biesialska et al. [28] | A survey on continual lifelong learning in natural language processing. | | ! | ! | |
| Parisi et al. [29] | A review on continual lifelong learning with neural networks. | | ! | | |
| Wang et al. [13] | A survey on LLM based autonomous agents. | ! | | | ! |
| Xi et al. [14] | A survey on LLM based agents. | ! | | | ! |
| Li et al. [30] | A survey on personal large language model agents. | ! | | | ! |
| Cheng et al. [31] | An overview of LLM based intelligent agents within single-agent and multi-agent systems. | ! | | | ! |
| Li et al. [32] | A survey on LLM based multi-agent systems. | ! | | | ! |
| Zhang et al. [33] | A survey on LLM-brained GUI agents. | ! | | | ! |
| **Our Work** | **A survey on lifelong learning of LLM based agents.** | **!** | **!** | **!** | **!** |

---

## 2 相关工作

### 2.1 终身学习方面的综述

**原文（摘译）**

```text
In recent years, the rapid growth of lifelong learning has received a great deal of academic attention. In order to summarize the
research in this area, researchers have written a large number of surveys. In this subsection, we will briefly review these surveys and
summarize their main contributions in order to better highlight our research, as illustrated in Table 1.

Some surveys involve presenting research advances in lifelong learning in the field of natural language processing. For instance,
Zheng et al. [1] systematically summarize lifelong learning methods for LLMs for the first time by considering them from the
perspective of 12 scenarios, which are classified into two categories: internal and external knowledge. In the section on internal
knowledge, this survey presents scenarios about continual finetuning in natural language processing. Ke and Liu [26] first introduce
the settings and learning modes of continual learning and summarize the natural language processing problems in continual learning.
Then, they propose that existing continual learning techniques are mainly used to solve the two challenges of catastrophic forgetting
and knowledge transfer. On this basis, this survey analyzes approaches for catastrophic forgetting prevention and knowledge transfer.
Besides, Biesialska et al. [28] classify continual learning methods into three main categories: rehearsal, regularization, and
architectural as well as a few hybrid categories. This survey also explores the application of continual learning to several tasks in
natural language processing, including question answering, sentiment analysis, and text classification.

Other surveys present progress in lifelong learning from a variety of perspectives. For instance, Wu et al. [24] describe the different
training stages of LLMs, including continual pre-training, continual instruction tuning, and continual alignment. In addition, this survey
presents benchmarks and evaluations on continual learning. Shi et al. [25] present the general picture of continually learning LLMs from
vertical continuity and horizontal continuity. In addition, this survey introduces the evaluation protocols and datasets for continually
learning large language models. Starting from the motivation of solving the learning problem, Zhou et al. [27] group pre-trained
models-based continual learning studies into three categories, i.e., prompt-based methods, representation-based methods, and model
mixture-based methods. In addition, this survey analyzes the experimental results of ten algorithms of the above three categories of
methods on seven benchmark datasets. Wang et al. [4] classify continual learning methods into five main categories: regularization-based
approach, replay-based approach, optimization-based approach, representation-based approach and architecture-based approach, where each
category is analyzed in detail for its typical implementations and empirical properties. From the biological perspective of lifelong
learning, Parisi et al. [29] analyze lifelong learning and catastrophic forgetting in neural networks. In addition, they summarize
well-established and emerging neural network approaches driven by interdisciplinary research introducing findings from neuroscience,
psychology, and cognitive sciences for the development of lifelong learning autonomous agents.

However, prior to this paper, little work has focused specifically on the rapidly emerging and highly promising field about lifelong
learning of LLM-based Agents. In this survey, we collate the extensive literature about lifelong learning of LLM-based Agents, covering
their construction, application, and evaluation processes.
```

**译文**

近年来终身学习的快速增长引起了学术界的大量关注。为总结该领域的研究，研究者撰写了大量综述。本小节将简要回顾这些综述并归纳其主要贡献，以便更好地凸显本文工作（见表 1）。

部分综述着眼于自然语言处理领域的终身学习进展。例如，Zheng 等人 [1] 首次从 12 个场景的角度系统总结 LLM 的终身学习方法，这些场景被分为内部知识与外部知识两类；在内部知识部分，该综述给出了自然语言处理中持续微调的若干场景。Ke 与 Liu [26] 首次引入持续学习的设定与学习模式，并总结持续学习中的自然语言处理问题，随后提出既有持续学习技术主要用于解决灾难性遗忘与知识迁移这两个挑战，并在此基础上分析防止灾难性遗忘与实现知识迁移的方法。此外，Biesialska 等人 [28] 把持续学习方法分为三大类：排练（rehearsal）、正则化（regularization）与架构（architectural），以及若干混合类别，并探讨了持续学习在问答、情感分析、文本分类等自然语言处理任务上的应用。

另一些综述从多种角度呈现终身学习的进展。例如 Wu 等人 [24] 描述了 LLM 的不同训练阶段，包括持续预训练、持续指令微调与持续对齐，并给出持续学习的基准与评估。Shi 等人 [25] 从纵向连续性与横向连续性两个视角呈现持续学习 LLM 的整体图景，并引入相应的评估协议与数据集。从解决学习问题的动机出发，Zhou 等人 [27] 把基于预训练模型的持续学习研究归为三类：基于提示的方法、基于表示的方法与基于模型混合的方法，并分析了上述三类中十种算法在七个基准数据集上的实验结果。Wang 等人 [4] 把持续学习方法分为五个主类：基于正则化、基于重放、基于优化、基于表示与基于架构，并逐一详析其典型实现与经验性质。Parisi 等人 [29] 从终身学习的生物学视角分析神经网络中的终身学习与灾难性遗忘，并总结了由神经科学、心理学、认知科学的跨学科发现所推动的成熟与新兴神经网络方法，用于开发终身学习智能体。

然而在本文之前，几乎没有工作专门聚焦于"基于 LLM 的智能体的终身学习"这一快速涌现且极具前景的领域。本综述汇总了关于基于 LLM 的智能体终身学习的大量文献，覆盖其构建、应用与评估流程。

### 2.2 基于大语言模型的智能体方面的综述

**原文（摘译）**

```text
With the boom of LLM-based Agents, a wide variety of surveys have emerged that systematically summarize the research in this area.
In this subsection, we briefly review these surveys, presenting their main contributions, as illustrated in Table 1.

From the perspective of agent architecture design, Wang et al. [13] propose a unified framework including four parts, namely profiling
module, memory module, planning module and action module for the first time. In addition, this survey summarizes the applications,
evaluations and challenges of LLM-based autonomous agent. Similarly, Xi et al. [14] introduce the three main components of the agent
from the perspective of construction: brain, perception and action. In addition, this survey also investigates the practical
applications of agents in different scenarios and the personal and social behaviors of agents.

Additionally, different focus and categorization produce a diverse understanding of the field. Some other papers review specific
aspects of LLM-based agents. For example, Li et al. [30] present the background and technological advances of intelligent personal
assistants and introduce the concept of personal LLM agents. This survey delves into the issues of fundamental capabilities and
efficiency of personal LLM agents. Finally, it analyzes the challenges regarding security and privacy. Cheng et al. [31] consider the
LLM-based agent system framework and analyze the single agent system and multi-agent system in detail. Similarly, this survey discusses
the performance evaluation and prospect applications of LLM-based agent. Li et al. [32] propose a unified framework of the general
multi-agent system, which includes five modules, namely profile, perception, self-action, mutual interaction and evolution. In
addition, this survey also analyzes the application and some key open issues of multi-agent systems. Besides, Zhang et al. [33] define
the concept of LLM-brained GUI agents and analyze the architecture and progress of LLM-brained GUI agents.

These surveys analyze important progress in building LLM-based agents, covering everything from personal LLM agents to multi-agent
systems. However, they fall short in their connection to lifelong learning. Lifelong learning emphasizes the ability of agents to
continuously learn and adapt in changing environments, whereas these surveys mainly focus on current technology implementations and
application scenarios. In contrast to them, our survey provides an in-depth summary of how to equip LLM-based agents with the ability
to learn and evolve in the long term, and how to optimize their performance as they continue to accumulate experience.
```

**译文**

随着基于 LLM 的智能体蓬勃发展，涌现出大量系统总结该领域研究的综述。本小节简要回顾这些综述并列出其主要贡献（见表 1）。

从智能体架构设计的角度，Wang 等人 [13] 首次提出包含四个部分（画像模块、记忆模块、规划模块与行动模块）的统一框架，并总结了基于 LLM 的自主智能体的应用、评估与挑战。类似地，Xi 等人 [14] 从构建角度引入智能体的三个主要部件：脑、感知与行动，并考察了智能体在不同场景中的实际应用以及其个人与社会行为。

不同的关注点与分类方式带来对该领域多样的理解，另有一些论文综述了基于 LLM 的智能体的特定侧面。例如 Li 等人 [30] 介绍智能个人助理的背景与技术进展并提出个人 LLM 智能体的概念，深入讨论其基本能力与效率问题，最后分析安全与隐私方面的挑战。Cheng 等人 [31] 考察基于 LLM 的智能体系统框架，详细分析单智能体系统与多智能体系统，并讨论性能评估与前景应用。Li 等人 [32] 提出通用多智能体系统的统一框架，包含画像、感知、自行动、互交互与演化五个模块，并分析其应用与若干关键开放问题。Zhang 等人 [33] 则定义了"LLM 驱动的 GUI 智能体"这一概念，并分析其架构与进展。

这些综述分析了构建基于 LLM 的智能体的重要进展，覆盖从个人 LLM 智能体到多智能体系统的方方面面，但在与终身学习的关联上存在不足。终身学习强调智能体在变化环境中持续学习与适应的能力，而这些综述主要关注当前的技术实现与应用场景。与之相对，本综述深入总结了如何为基于 LLM 的智能体配备长期学习与演化的能力，以及如何在其持续积累经验的过程中优化性能。

---

## 3 构建终身学习 LLM 智能体

### 3.1 基于 LLM 的智能体终身学习的形式化定义

**原文（摘译）**

```text
Definition 3.1 (Environment of LLM Agents). We model the environment of an LLM-based agent as a goal-conditional partially
observable Markov decision process (POMDP). Formally, a POMDP is defined as an 8-tuple:

  E = ⟨S, A, G, T, R, Ω, O, γ⟩          (1)

where:
● S is a set of states. Each s ∈ S can include multimodal information such as textual descriptions, images, or structured data
(e.g., a product page on an e-commerce website containing text, images, and product specifications).
● A is a set of actions. Each a ∈ A represents an instruction or command that the agent can issue, often expressed in natural
language (e.g., “add this item to the cart”).
● G is a set of possible goals. Each g ∈ G specifies a particular objective (e.g., “purchase a laptop”).
● T(s′|s,a) is the state transition probability function. For each state-action pair ⟨s,a⟩, T defines a probability distribution over
next states s′ ∈ S. For example, if the agent clicks on a product link, T models the probability of transitioning to the product’s
detail page.
● R : S × A × G → R is the goal-conditional reward function. For each triplet ⟨s,a,g⟩, R may return a numeric value or textual
feedback (e.g., “Good job!”) indicating how well the action a taken in state s advances the objective g. This allows the environment to
interactively provide user feedback aligned with the chosen goal.
● Ω is a set of observations. Each o′ ∈ Ω can be textual, visual, or a combination thereof. Observations represent the agent’s
partial view of the underlying state (e.g., the content visible on a webpage).
● O(o′|s′,a) is the observation probability function. Given that the environment transitioned to state s′, and action a was taken, O
defines the probability of receiving observation o′. For instance, upon navigating to a product page, O might model the probability of
observing a particular product image and description.
● γ ∈ (0,1) is the discount factor, which balances immediate versus long-term rewards. In the context of LLM agents, the discount
factor is used only when the reward is numeric.

This framework captures the complexities of real-world scenarios. For instance, a virtual shopping assistant (the agent) interacts
with a complex, multimodal website (the environment) to achieve a goal such as completing a purchase. The assistant receives partial
observations (e.g., product listings), takes actions (e.g., clicking a link), and obtains feedback (numeric or textual) reflecting
progress toward the goal.

Definition 3.2 (LLM-based Agent). An LLM-based agent is an agent whose policy and decision-making process rely on a large language
model. The agent interacts with an environment E = ⟨S, A, G, T, R, Ω, O, γ⟩ as defined above. The agent’s policy π is a mapping from
its observations to actions, where π(o_t) ∈ A represents the action selected at each time step based on the observation o_t ∈ Ω.
At each time step t:
● The agent receives an observation o_t ∈ Ω, which may include text, images, or other structured data.
● The agent selects an action a_t ∈ A, typically by generating a textual command or query through its LLM-based policy π(o_t).
● The environment returns a reward r_t ∈ R(s_t, a_t, g), potentially numeric or textual, guiding the agent towards achieving the
goal g.

The agent’s policy π maps histories of observations and actions to a probability distribution over A. By employing language
understanding and generation capabilities, the agent can handle complex, real-world tasks where purely numeric feedback is
insufficient.

Definition 3.3 (Task). A task T(i) is given by:

  T(i) = ⟨E(i), o_0(i), g(i)⟩          (2)

where:
● E(i) = ⟨S(i), A(i), G(i), T(i), R(i), Ω(i), O(i), γ⟩ is the environment of the i-th task.
● o_0(i) ∈ Ω(i) is the initial observation. For example, the agent might start on a homepage of an e-commerce site.
● g(i) ∈ G(i) is the specific goal for this task (e.g., “buy a laptop under $1000”).

To solve T(i), the agent must select actions that lead from an initial observation toward states fulfilling g(i), with rewards
computed according to R(i)(s,a,g(i)).

Definition 3.4 (Trajectory). For a given task T(i), a trajectory of length T_i is:

  τ_Ti(i) = ⟨o_0, a_0, r_0, o_1, a_1, r_1, …, o_Ti, a_Ti, r_Ti⟩          (3)

where o_t ∈ Ω(i), a_t ∈ A, and r_t ∈ R(s_t, a_t, g(i)). Each trajectory captures one sequence of interactions, starting from the
initial observation and continuing until termination.

Definition 3.5 (Trial). A trial is one complete attempt by the agent to solve a given task T(i). Each trial corresponds to one
trajectory τ_Ti. In a real-world setting, a trial might represent one entire session of trying to complete a purchase. Multiple trials
may differ due to stochastic environment dynamics or policy variability.

Definition 3.6 (Trajectory-Level and Step-Level Rewards). Rewards can be offered at different granularities:
● Trajectory-Level Rewards: Only the final outcome yields informative feedback. For example, the agent receives a positive reward
(or a textual confirmation) only upon successfully completing the purchase.
● Step-Level Rewards: Intermediate actions also yield meaningful feedback (e.g., navigating to a more relevant product page might
produce a positive textual hint).
Because R(i) : S(i) × A(i) × G(i) → R, each reward depends on the current goal g(i). In practical applications, this allows the
environment to provide goal-aligned feedback, guiding the agent’s actions in pursuit of that objective.

Definition 3.7 (Lifelong Learning Tasks). Lifelong learning considers a set of tasks:

  U = {T(1), T(2), …, T(n)}          (4)

Tasks may vary in terms of states, actions, goals, and rewards. Lifelong learning can be:
● Intra-environment: All tasks share the same underlying environment structure, but differ in initial conditions or goals (e.g.,
different products to purchase on the same website).
● Inter-environment: Tasks arise from distinct environments, requiring the agent to adapt and transfer knowledge across different
domains (e.g., switching from an e-commerce site to a travel booking platform).
In real-world scenarios, agents continuously face new tasks and must accumulate knowledge without forgetting previous solutions,
improving efficiency and competence over time.

Definition 3.8 (Objective of Lifelong Learning). Define a numeric mapping R̃(i)(o_t, a_t, g(i)) that converts the (possibly textual)
reward R(i)(s_t, a_t, g(i)) into a scalar value. The performance of a policy π on task T(i) is the expected cumulative reward:

  J(T(i), π) = E[ Σ_{t=0}^{T_i} R̃(i)(o_t, a_t, g(i)) ]          (5)

The objective of lifelong learning is to find a policy π that maximizes the expected performance across all tasks in U:

  max_π Σ_{i=1}^{n} J(T(i), π)          (6)
```

**译文**

**定义 3.1（LLM 智能体的环境）**。我们把基于 LLM 的智能体的环境建模为目标条件部分可观察马尔可夫决策过程（goal-conditional partially observable Markov decision process，POMDP）。形式化地，一个 POMDP 定义为 8 元组：

$$\mathcal{E} = \langle \mathcal{S}, \mathcal{A}, \mathcal{G}, T, R, \Omega, O, \gamma \rangle \tag{1}$$

其中：

- $\mathcal{S}$ 是状态集合。每个 $s \in \mathcal{S}$ 可以包含多模态信息，例如文本描述、图像或结构化数据（如电商网站上的一个商品页，含文本、图片与商品规格）。
- $\mathcal{A}$ 是动作集合。每个 $a \in \mathcal{A}$ 表示智能体可以发出的一条指令或命令，通常以自然语言表达（如"把这个商品加入购物车"）。
- $\mathcal{G}$ 是可能的目标集合。每个 $g \in \mathcal{G}$ 指定一个特定目标（如"购买一台笔记本电脑"）。
- $T(s' \mid s, a)$ 是状态转移概率函数。对每个状态—动作对 $\langle s, a \rangle$，$T$ 定义下一状态 $s' \in \mathcal{S}$ 上的概率分布。例如若智能体点击了一个商品链接，$T$ 就刻画了转移到该商品详情页的概率。
- $R : \mathcal{S} \times \mathcal{A} \times \mathcal{G} \to \mathbb{R}$ 是目标条件奖励函数。对每个三元组 $\langle s, a, g \rangle$，$R$ 可以返回一个数值或文本反馈（如"干得好！"），用以说明在状态 $s$ 下采取动作 $a$ 对目标 $g$ 的推进程度。这让环境能够交互式地给出与所选目标对齐的用户反馈。
- $\Omega$ 是观测集合。每个 $o' \in \Omega$ 可以是文本、视觉，或二者的组合。观测表示智能体对底层状态的部分视图（如网页上可见的内容）。
- $O(o' \mid s', a)$ 是观测概率函数。在环境已转移到状态 $s'$、且采取了动作 $a$ 的条件下，$O$ 定义观测到 $o'$ 的概率。例如导航到商品页时，$O$ 可以刻画观察到某张商品图片与描述的概率。
- $\gamma \in (0,1)$ 是折扣因子，用于平衡即时奖励与长期奖励。在 LLM 智能体的语境下，只有当奖励是数值形式时才使用折扣因子。

该框架刻画了真实场景的复杂性。例如，一个虚拟购物助理（智能体）与一个复杂的多模态网站（环境）交互，以完成一次购买之类的目标。助理接收部分观测（如商品列表），采取行动（如点击某个链接），并获得反映目标推进程度的反馈（数值或文本）。

**定义 3.2（基于 LLM 的智能体）**。基于 LLM 的智能体是指其策略与决策过程依赖大语言模型的智能体。智能体与上述定义的环境 $\mathcal{E} = \langle \mathcal{S}, \mathcal{A}, \mathcal{G}, T, R, \Omega, O, \gamma \rangle$ 交互。智能体的策略 $\pi$ 是从观测到动作的映射，其中 $\pi(o_t) \in \mathcal{A}$ 表示在每个时间步基于观测 $o_t \in \Omega$ 所选出的动作。在每个时间步 $t$：

- 智能体接收一个观测 $o_t \in \Omega$，其中可能包含文本、图像或其他结构化数据；
- 智能体选择一个动作 $a_t \in \mathcal{A}$，通常通过其基于 LLM 的策略 $\pi(o_t)$ 生成文本命令或查询；
- 环境返回奖励 $r_t \in R(s_t, a_t, g)$，可能是数值也可能是文本，引导智能体达成目标 $g$。

智能体的策略 $\pi$ 把观测与动作的历史映射为 $\mathcal{A}$ 上的概率分布。借助语言理解与生成能力，智能体能够处理那些纯数值反馈并不充分的复杂真实任务。

**定义 3.3（任务）**。任务 $T^{(i)}$ 给出为：

$$T^{(i)} = \langle E^{(i)}, o_0^{(i)}, g^{(i)} \rangle \tag{2}$$

其中：

- $E^{(i)} = \langle \mathcal{S}^{(i)}, \mathcal{A}^{(i)}, \mathcal{G}^{(i)}, T^{(i)}, R^{(i)}, \Omega^{(i)}, O^{(i)}, \gamma \rangle$ 是第 $i$ 个任务的环境；
- $o_0^{(i)} \in \Omega^{(i)}$ 是初始观测。例如智能体可能从某电商网站的主页开始；
- $g^{(i)} \in \mathcal{G}^{(i)}$ 是该任务的具体目标（如"买一台 1000 美元以下的笔记本电脑"）。

要解出 $T^{(i)}$，智能体必须选择一串动作，把初始观测引向满足 $g^{(i)}$ 的状态，奖励按 $R^{(i)}(s,a,g^{(i)})$ 计算。

**定义 3.4（轨迹）**。对给定任务 $T^{(i)}$，长度为 $T_i$ 的轨迹为：

$$\tau_{T_i}^{(i)} = \langle o_0, a_0, r_0, o_1, a_1, r_1, \ldots, o_{T_i}, a_{T_i}, r_{T_i} \rangle \tag{3}$$

其中 $o_t \in \Omega^{(i)}$、$a_t \in \mathcal{A}$、$r_t \in R(s_t, a_t, g^{(i)})$。每条轨迹记录一段完整的交互序列，从初始观测开始直至终止。

**定义 3.5（试验）**。试验是智能体为解决给定任务 $T^{(i)}$ 所做的一次完整尝试。每次试验对应一条轨迹 $\tau_{T_i}$。在真实场景中，一次试验可以代表完成一次购买的整个会话。由于环境动力学的随机性或策略的变动，多次试验可能互不相同。

**定义 3.6（轨迹级奖励与步骤级奖励）**。奖励可以在不同粒度上给出：

- **轨迹级奖励**：只有最终结果才产生有信息量的反馈。例如智能体只有在成功完成购买时才收到正奖励（或一段文本确认）。
- **步骤级奖励**：中间动作同样产生有意义的反馈（例如导航到更相关的产品页可能产生一条正面的文本提示）。

由于 $R^{(i)} : \mathcal{S}^{(i)} \times \mathcal{A}^{(i)} \times \mathcal{G}^{(i)} \to \mathbb{R}$，每个奖励都依赖当前目标 $g^{(i)}$。在实际应用中，这让环境能够提供与目标对齐的反馈，引导智能体朝该目标行动。

**定义 3.7（终身学习任务）**。终身学习考虑一组任务：

$$\mathcal{U} = \{T^{(1)}, T^{(2)}, \ldots, T^{(n)}\} \tag{4}$$

任务在状态、动作、目标与奖励上都可以不同。终身学习可以是：

- **环境内（intra-environment）**：所有任务共享相同的底层环境结构，但初始条件或目标不同（如在同一网站上购买不同商品）。
- **跨环境（inter-environment）**：任务来自彼此不同的环境，要求智能体跨领域适应与迁移知识（如从电商网站切换到旅行预订平台）。

在真实场景中，智能体持续面对新任务，必须在不遗忘此前解法的前提下积累知识，随时间提升效率与能力。

**定义 3.8（终身学习目标）**。定义数值映射 $\tilde{R}^{(i)}(o_t, a_t, g^{(i)})$，把（可能是文本的）奖励 $R^{(i)}(s_t, a_t, g^{(i)})$ 转换为标量值。策略 $\pi$ 在任务 $T^{(i)}$ 上的性能是期望累积奖励：

$$J(T^{(i)}, \pi) = \mathbb{E}\Big[ \sum_{t=0}^{T_i} \tilde{R}^{(i)}(o_t, a_t, g^{(i)}) \Big] \tag{5}$$

终身学习的目标是找到在 $\mathcal{U}$ 中所有任务上最大化期望性能的策略 $\pi$：

$$\max_\pi \sum_{i=1}^{n} J(T^{(i)}, \pi) \tag{6}$$

这一形式促使智能体不断改进，借助过往经验与知识在当下与未来的任务上表现出众，就像一个面对日益困难目标的人类学习者。

### 3.2 AI 系统终身学习的背景与历史

**原文（摘译）**

```text
Lifelong learning, also referred to as continual or incremental learning, is grounded in the idea that intelligent systems should
continually acquire, refine, and retain knowledge over extended periods—much like humans. Unlike traditional machine learning
approaches that assume access to a fixed, stationary dataset, lifelong learning frameworks confront the reality that data and tasks
evolve over time, and that models must adapt without forgetting previously mastered skills. A illustration of the development of
lifelong learning is provided in Figure 5.

Human and Neuroscience Perspectives: The principles of lifelong learning draw inspiration from human cognitive development. Humans
do not train on a fixed dataset; instead, we accumulate knowledge from diverse and changing experiences [34]. Memory consolidation in
the human brain, involving complex interactions between the hippocampus and neocortex, ensures that new learning does not completely
overwrite old memories. Studies of synaptic plasticity and learning in neuroscience help inform algorithms that attempt to preserve and
integrate previously acquired representations while adapting to new information.
```

**译文**

终身学习（也称持续学习或增量学习）的立足点在于：智能系统应当像人一样，在漫长时间里持续获取、改进并保留知识。传统机器学习方法假定可以访问固定且平稳的数据集，而终身学习框架直面的事实是数据与任务会随时间演化，模型必须在不遗忘既有技能的前提下适应。终身学习的发展脉络见图 5。

**人类与神经科学视角**：终身学习的原理从人类认知发展中获得启发。人并不是在固定数据集上训练的；相反，我们从多样且不断变化的经验中积累知识 [34]。人脑中的记忆巩固涉及海马体与新皮层之间的复杂交互，确保新学习不会完全覆盖旧记忆。神经科学中对突触可塑性与学习的研究，有助于启发那些试图在适应新信息的同时保留并整合既有表示的算法。

**图 5**。AI 系统中终身学习的发展，凸显四个关键阶段：(1) 自 1980 年代起的基础概念确立；(2) 2010 年至今深度终身学习的进展；(3) 2020 年起终身学习融入大语言模型；(4) 面向 LLM 智能体终身学习的最新发展。随着发展推进，终身学习的实用性显著提升，使更多样、更具适应性的 AI 系统能够服务不同的真实应用。

#### 3.2.1 基础概念（1980 年代至今）

**原文（摘译）**

```text
The origins of lifelong learning research can be traced back to early adaptive control and incremental learning studies in the 1980s
and 1990s. Researchers recognized that many real-world environments are non-stationary: the distribution of data changes over time,
and models must adapt accordingly. During this period, foundational concepts such as catastrophic forgetting and the stability-plasticity
dilemma were first identified. Catastrophic forgetting describes the tendency of neural networks to lose previously acquired knowledge
when trained on new data [6], [38], while the stability-plasticity dilemma [34], [39] addresses the need to balance retaining old
knowledge (stability) with acquiring new information (plasticity).

Throughout the 1990s and into the 2000s, catastrophic forgetting became a central research focus. Early attempts to mitigate forgetting
relied on replaying previously encountered examples, adjusting network architectures to accommodate new tasks, or using heuristics to
preserve existing representations [9]. As neural networks became more widely adopted across domains, more sophisticated methods for
lifelong learning were developed. Researchers introduced structured approaches, such as dynamically expanding architectures that allocate
new network capacity for novel tasks, dual-memory frameworks inspired by the interplay between short-term and long-term memory in the
brain, and early forms of regularization and parameter isolation techniques to reduce interference with older knowledge [29], [40].
```

**译文**

终身学习研究的源头可以追溯到 1980 年代与 1990 年代的早期自适应控制与增量学习研究。研究者认识到许多真实环境是非平稳的：数据分布随时间变化，模型必须相应适应。在这一时期，灾难性遗忘与稳定性—可塑性两难（stability-plasticity dilemma）等基础概念被首次提出。灾难性遗忘描述的是神经网络在新数据上训练时丢失既有知识的倾向 [6], [38]；稳定性—可塑性两难 [34], [39] 则处理了在保留旧知识（稳定性）与获取新信息（可塑性）之间取得平衡的需求。

从 1990 年代到 2000 年代，灾难性遗忘成为核心研究焦点。早期抑制遗忘的尝试依赖重放此前见过的样本、调整网络架构以容纳新任务，或使用启发式规则来保全既有表示 [9]。随着神经网络在各领域被更广泛地采用，更精细的终身学习方法被提出：研究者引入了结构化做法，例如为新任务动态扩容的架构、受大脑中短期记忆与长期记忆交互启发的双记忆框架，以及早期的正则化与参数隔离技术，用以减少对旧知识的干扰 [29], [40]。

#### 3.2.2 深度终身学习（2010 至今）

**原文（摘译）**

```text
The rise of deep learning in the early 2010s significantly expanded the capabilities of neural networks. However, these initial
breakthroughs often assumed a stationary training dataset. Incorporating incremental learning into deep networks required new
strategies. Techniques like Elastic Weight Consolidation (EWC) [41] and Learning without Forgetting (LwF) [42] became popular, using
careful parameter adjustments to preserve previously learned representations. These methods [2] leveraged deep learning’s powerful
representational ability while addressing the core issue of catastrophic forgetting, pushing lifelong learning closer to practical
real-world applicability.

During this period, various approaches were categorized based on their methodologies:
Rehearsal-Based Methods: Involve replaying or retraining on a subset of previously seen data to retain past knowledge [43].
Regularization-Based Methods: Apply constraints or penalties to the loss function to prevent significant changes to important
parameters [41].
Architecture-Based Methods: Dynamically modify the network architecture to accommodate new tasks without interfering with existing ones [44].
Representation-Based Methods: Focus on learning robust and transferable representations that facilitate knowledge retention and transfer [45].
Prompt-Based Methods: Utilize prompts or auxiliary inputs to guide the model in retaining and utilizing past knowledge [46].
```

**译文**

2010 年代初深度学习的兴起显著扩展了神经网络的能力。然而这些最初的突破往往假定训练数据是平稳的。把增量学习纳入深层网络需要新策略。弹性权重整合（Elastic Weight Consolidation，EWC）[41] 与学习无遗忘（Learning without Forgetting，LwF）[42] 等技术变得流行，它们通过对参数做审慎调整来保全已学到的表示。这些方法 [2] 借助深度学习强大的表示能力，同时处理灾难性遗忘这一核心问题，把终身学习推向更贴近真实世界的实用阶段。

在这一时期 Various 方法按其方法论被归为几类：

- **基于排练的方法（Rehearsal-Based Methods）**：重放或在先前见过的数据子集上重新训练，以保留过往知识 [43]。
- **基于正则化的方法（Regularization-Based Methods）**：对损失函数施加约束或惩罚，阻止重要参数发生显著变化 [41]。
- **基于架构的方法（Architecture-Based Methods）**：动态修改网络架构以容纳新任务，同时不干扰既有任务 [44]。
- **基于表示的方法（Representation-Based Methods）**：专注于学习鲁棒且可迁移的表示，以促进知识保留与迁移 [45]。
- **基于提示的方法（Prompt-Based Methods）**：利用提示或辅助输入引导模型保留并利用过往知识 [46]。

#### 3.2.3 LLM 终身学习（2020 至今）

**原文（摘译）**

```text
With the advent of large-scale pre-training, especially in language models, the landscape of AI has been reshaped. LLMs like GPT-3 [11]
introduced context-aware word representations, enabling models to perform a wide range of Natural Language Processing (NLP) tasks with
high efficiency. Lifelong learning in LLMs initially focused on conventional NLP tasks such as text classification, machine translation,
and instruction following. Techniques developed during this period include parameter-efficient fine-tuning [11], [47],
retrieval-augmented learning [48], and prompt-based adaptation [11]. These approaches allow LLMs to continuously integrate new
linguistic knowledge and adapt to evolving language patterns without extensive retraining, thereby enhancing their performance on
established NLP benchmarks.

Key applications and methods in this period include:
Continual Pretraining: Continual pretraining of models on domain-specific corpora or newly available datasets, such as Wikipedia, to
incorporate the most up-to-date knowledge or adapt to additional languages [49].
Continual Instruction Tuning: Incremental fine-tuning of the model to improve its ability to follow a diverse set of instructions,
enhancing its performance across various tasks such as summarization, translation, and instruction following [50], [51].
Continual Alignment: Ensuring that the model’s outputs remain aligned with human values, ethical guidelines, and user preferences as
it learns new tasks, thereby maintaining trustworthiness and relevance [52].
Continual Knowledge Editing: Addressing outdated or incorrect information within LLMs, effectively mitigating the risk of hallucinated or
inaccurate outputs [53], [54].
```

**译文**

随着大规模预训练（尤其是语言模型上的预训练）的到来，AI 版图被重塑。GPT-3 [11] 这类 LLM 引入了上下文相关的词表示，使模型能以高效率完成广泛的自然语言处理任务。LLM 中的终身学习最初聚焦于文本分类、机器翻译、指令遵循等常规自然语言处理任务。这一时期发展出的技术包括参数高效微调 [11], [47]、检索增强学习 [48] 与基于提示的适配 [11]。这些方法让 LLM 无需大规模重训练就能持续整合新的语言知识、适应演化的语言模式，从而提升其在既有自然语言处理基准上的表现。

这一时期的主要应用与方法包括：

- **持续预训练（Continual Pretraining）**：在领域专属语料或新出现的数据集（如维基百科）上继续预训练模型，以纳入最新知识或适配额外语言 [49]。
- **持续指令微调（Continual Instruction Tuning）**：对模型做增量微调以提升其遵循多样指令的能力，改善其在摘要、翻译、指令遵循等各类任务上的表现 [50], [51]。
- **持续对齐（Continual Alignment）**：在模型学习新任务的过程中确保其输出始终与人类价值、伦理准则和用户偏好保持对齐，从而维持可信性与相关性 [52]。
- **持续知识编辑（Continual Knowledge Editing）**：处理 LLM 内部过时或不正确的信息，有效降低幻觉输出或不准确输出的风险 [53], [54]。

#### 3.2.4 基于 LLM 的智能体的终身学习（2023 至今）

**原文（摘译）**

```text
Starting around 2023, the focus of lifelong learning has expanded from conventional NLP tasks to more realistic and complex
applications embodied by LLM-based agents. Unlike LLMs, which primarily handle tasks such as text generation and classification,
LLM-based agents are designed to interact with dynamic environments and perform intricate tasks like online shopping, household
management, operating system operations, and more. These agents require advanced lifelong learning capabilities to manage multimodal
inputs, execute sequential decision-making processes, and maintain coherent performance across diverse and evolving tasks.

Key advancements in this period include:
Dynamic Task Adaptation: Developing models that can seamlessly switch between varied tasks without compromising performance on
previously learned ones [21]–[23].
Multimodal Integration: Enhancing agents’ abilities to process and integrate information from multiple modalities (e.g., text, images,
and sensor data) to perform complex real-world tasks [18]–[20].
Memory and Knowledge Management: Implementing sophisticated memory systems that allow agents to retain and efficiently retrieve past
experiences, facilitating better decision-making and knowledge transfer [55]–[57].
Reinforcement Learning Integration: Combining lifelong learning with reinforcement learning techniques to enable agents to learn
optimal policies in interactive environments continuously [15], [33], [58].
External Knowledge Integration: Enabling agents to utilize external tools and databases to enhance their capabilities, as well as
integrating retrieval mechanisms to access relevant information on-the-fly [48], [59].
Broader Real-world Applications: Developing chatbots and interactive agents that can sustain long-term dialogues, adapt to user
preferences, and perform tasks within web or gaming environments [60]–[62].

These advancements empower LLM-based agents to operate in more interactive and unpredictable settings, reflecting real-world
complexities. For example, an online shopping assistant must not only understand and generate natural language but also navigate
product databases, handle user preferences, and adapt to new product categories over time. Similarly, a household management agent
must integrate visual inputs from cameras, interpret voice commands, and learn to manage various home devices, all while retaining
knowledge from previous interactions.
```

**译文**

自 2023 年前后，终身学习的焦点从常规自然语言处理任务扩展到由基于 LLM 的智能体所体现的、更贴近现实也更复杂的应用。LLM 主要处理文本生成与分类之类任务，而基于 LLM 的智能体被设计成与动态环境交互，执行在线购物、家居管理、操作系统操作等精细任务。这些智能体需要更先进的终身学习能力，以管理多模态输入、执行序贯决策过程，并在多样且不断变化的任务上保持连贯表现。

这一时期的关键进展包括：

- **动态任务适应（Dynamic Task Adaptation）**：开发能在不同任务间无缝切换、同时不损害此前已学任务表现的模型 [21]–[23]。
- **多模态整合（Multimodal Integration）**：增强智能体处理并整合多种模态（如文本、图像、传感数据）信息的能力，以完成复杂的真实任务 [18]–[20]。
- **记忆与知识管理（Memory and Knowledge Management）**：实现精细的记忆系统，让智能体得以保留并高效检索过往经验，促进更好的决策与知识迁移 [55]–[57]。
- **强化学习整合（Reinforcement Learning Integration）**：把终身学习与强化学习技术结合，使智能体能在交互环境中持续学到最优策略 [15], [33], [58]。
- **外部知识整合（External Knowledge Integration）**：让智能体利用外部工具与数据库来增强能力，并整合检索机制以即时获取相关信息 [48], [59]。
- **更广泛的真实世界应用（Broader Real-world Applications）**：开发能维持长期对话、适应用户偏好、在网页或游戏环境中执行任务的聊天机器人与交互式智能体 [60]–[62]。

这些进展让基于 LLM 的智能体得以在更具交互性、更不可预测的环境中运行，反映真实世界的复杂性。例如在线购物助理不仅要理解并生成自然语言，还要浏览商品数据库、处理用户偏好，并随时间适应新增的商品类目。同样，家居管理智能体必须整合摄像头的视觉输入、解读语音指令、学会管理各种家用设备，同时保留此前交互中的知识。

#### 3.2.5 小结

**原文（摘译）**

```text
In summary, the evolution of lifelong learning in AI systems is a story of increasing sophistication—moving from foundational
concepts aimed at mitigating forgetting to advanced, principled methods informed by cognitive science and neuroscience. The advent of
LLMs has further propelled the field, initially enhancing conventional NLP tasks and now expanding into the realm of LLM-based agents
that tackle complex, real-world applications. As LLMs and other large-scale models become integral to real-world applications, lifelong
learning stands at the forefront, driving innovation toward systems that improve continuously and gracefully over their operational
lifetimes.
```

**译文**

总之，AI 系统中的终身学习是一段不断精细化的历程：从旨在抑制遗忘的基础概念，走向受认知科学与神经科学启发的先进而有原则的方法。LLM 的出现进一步推动了这一领域——先是在常规自然语言处理任务上取得提升，如今扩展到应对复杂真实应用的基于 LLM 的智能体领域。随着 LLM 及其他大规模模型成为真实应用的组成部分，终身学习站在前沿位置，驱动创新走向那些能在整个运行生命周期内持续而平稳改进的系统。

### 3.3 整体架构

**原文（摘译）**

```text
The architecture of a lifelong learning LLM-based agent is designed to continually adapt, integrate, and optimize its behavior across
a range of tasks and environments. In this subsection, we identify three essential modules—Perception, Memory, and Action—that enable
lifelong learning. This division follows the framework introduced in prior work [14], with one notable difference: rather than
retaining the “Brain” module, we adopt a “Memory” module as proposed in [14], offering clearer functionality and improved modularity.

Each module interacts with the others to ensure that the agent can process new information, retain valuable knowledge, and select
contextually appropriate actions. The rationale for these three modules stems from the agent’s need to (i) perceive and interpret
evolving data, (ii) store and manage knowledge from past experiences, and (iii) perform tasks that adapt to changing circumstances.

These modules form a dynamic feedback loop: the Perception module delivers new information to the Memory module, where it is stored and
processed. The Memory module then guides the Action module, influencing the environment and informing future perception. Through this
continuous cycle, agents progressively refine their knowledge and improve their adaptability, ultimately enhancing their performance in
complex, dynamic environments.

In what follows, we describe each module in detail, examining how its design contributes to the agent’s lifelong learning capabilities.
Figure 6 provides an illustration of this overall architecture, while Figure 7 summarizes the organization of the subsequent sections.
```

**译文**

终身学习 LLM 智能体的架构被设计成能在一系列任务与环境上持续适应、整合并优化自身行为。本小节识别出三个使其得以进行终身学习的关键模块——感知、记忆与行动。这一划分沿用先前工作 [14] 提出的框架，但有一处显著差异：不再保留其中的"脑（Brain）"模块，而改用同样在 [14] 中提出的"记忆（Memory）"模块，从而提供更清晰的功能划分与更好的模块化。

各模块相互协作，确保智能体能处理新信息、保留有价值的知识并选择与情境相符的行动。这三个模块的设立理由，来自智能体自身的三项需要：(i) 感知并解释不断演化的数据；(ii) 存储与管理过往经验中的知识；(iii) 执行能适应变化情形的任务。

这些模块构成一个动态反馈回路：感知模块把新信息送交记忆模块，在那里被存储与处理；记忆模块随后引导行动模块，影响环境并为未来的感知提供依据。通过这一持续循环，智能体逐步精炼知识、提升适应性，最终在复杂的动态环境中改善性能。

下文将详细描述每个模块，考察其设计如何支撑智能体的终身学习能力。图 6 给出整体架构的示意，图 7 汇总后续各节的组织结构。

**图 6**。基于大语言模型的终身学习智能体的整体架构，由感知、记忆、行动三个关键模块构成。感知模块持续从环境中收集并整合信息；记忆模块存储并管理过往经验中的知识；行动模块依据智能体当前目标与已存知识来引导交互与决策。三者共同构成动态反馈回路，使智能体能在多样任务与环境上适应、学习并优化行为。该设计替换了先前框架中的"脑"模块，对终身学习所需功能给出了更清晰的分解。

**图 7**。本综述各节的层次组织，凸显终身学习 LLM 智能体架构的每个部件及其关键功能。图中给出的章节树为：§3.3.1 感知设计（§4 单模态感知：§4.1 网页与图表环境、§4.2 游戏环境；§5 多模态感知：§5.1 新知识感知、§5.2 旧知识感知）、§3.3.2 记忆设计（§6 工作记忆：§6.1 提示压缩、§6.2 长上下文理解、§6.3 角色扮演、§6.4 自我纠正、§6.5 提示优化；§7 情景记忆：§7.1 数据重放与特征重放、§7.2 持续强化学习、§7.3 自我经验；§8 语义记忆：§8.1 持续知识图谱学习、§8.2 持续文档学习；§9 参数化记忆：§9.1 持续指令微调、§9.2 持续知识编辑、§9.3 持续对齐）、§3.3.3 行动设计（§10 锚定行动：§10.1 锚定行动的挑战、§10.2 不同环境的解决方案；§11 检索行动：§11.1 从语义记忆检索、§11.2 从情景记忆检索；§12 推理行动：§12.1 情景内推理行动、§12.2 情景间推理行动）。

#### 3.3.1 感知模块

**原文（摘译）**

```text
The perception module of a lifelong learning LLM-based agent is responsible for acquiring and integrating information from the
environment. Similar to humans, who continuously update their understanding through sensory input, agents must perceive and process
diverse data sources to remain effective across varying tasks. This module plays a crucial role in adapting the agent’s behavior based
on new or evolving contexts.

We divide the perception module into two primary categories: single-modal perception and multimodal perception.
Single-modal perception: This refers to the agent’s ability to continuously learn from a single modality, typically textual
information. This allows the agent to develop deep domain-specific knowledge, such as understanding webpages or engaging in textual
interactions within games or other specialized tasks.
Multimodal perception: This expands the agent’s ability to integrate information from multiple modalities—such as visual, auditory,
and text data—into a unified understanding of the environment. By combining these different sensory inputs, multimodal perception enables
the agent to form a more comprehensive, robust understanding, which is essential for tasks requiring context from various sources (e.g.,
robotic control, multimedia analysis).

The integration of both single-modal and multimodal perception allows LLM-based agents to continuously learn and adapt to diverse,
ever-changing environments.
```

**译文**

终身学习 LLM 智能体的感知模块负责从环境中获取并整合信息。就像人类通过感官输入持续更新对世界的理解一样，智能体必须感知并处理多样的数据源，才能在不同任务上都保持有效。该模块在让智能体行为随新的或不断演化的情境而调整方面起关键作用。

我们把感知模块划分为两个主要类别：

- **单模态感知**：指智能体从单一模态（通常是文本信息）持续学习的能力。这让智能体能够形成深厚的领域专属知识，例如理解网页，或在游戏等专门任务中进行文本交互。
- **多模态感知**：扩展智能体把多种模态（如视觉、听觉与文本数据）整合为对环境的统一理解的能力。通过组合这些不同的感官输入，多模态感知让智能体形成更全面、更鲁棒的理解，这对需要来自各种来源的情境的任务（如机器人控制、多媒体分析）是不可或缺的。

单模态与多模态感知的整合，使基于 LLM 的智能体能够持续学习并适应多样且不断变化的环境。

#### 3.3.2 记忆模块

**原文（摘译）**

```text
The memory module in a lifelong learning LLM agent allows the agent to store, retain, and recall information—essential for both
learning from past experiences and improving decision-making. Memory is the foundation for an agent’s ability to develop coherent
long-term behavior, make informed decisions, and interact meaningfully with other agents or humans. The memory module thus supports
the agent’s ability to learn from experience, avoid catastrophic forgetting, and enable collaborative behaviors.

We categorize the memory module into four key types: Working Memory, Episodic Memory, Semantic Memory, and Parametric Memory.
These four types work together to provide a comprehensive memory system:
Working Memory: This represents the agent’s short-term memory, responsible for handling immediate context, such as prompts, user
inputs, and relevant workspace information. It enables the agent to act upon the present context in real-time, providing the foundation
for short-term reasoning and decision-making.
Episodic Memory: This type of memory stores long-term experiences and events, such as user interactions, previous task outcomes, or
multi-turn dialogues. Episodic memory helps the agent recall past experiences to improve its future actions, while maintaining
consistency in long-term behavior and learning.
Semantic Memory: This type of memory functions as an external knowledge store, helping the agent acquire and update world knowledge.
Through mechanisms like continual knowledge graph learning and continual document learning, semantic memory facilitates the integration
of new knowledge into the agent’s internal framework. By leveraging external databases such as knowledge graphs or dynamic document
corpora, semantic memory ensures the agent can stay current with evolving information, improving both its ability to answer queries and
enhance long-term learning.
Parametric Memory: Unlike the explicit memory of past events, parametric memory resides within the internal parameters of the model.
Changes in these parameters—such as through fine-tuning or training updates—reflect long-term knowledge and contribute to the agent’s
general knowledge base. This memory type allows the agent to retain knowledge across tasks without storing explicit event details.

The synergy between these memory types supports the agent’s ability to continuously learn, adapt, and avoid catastrophic forgetting,
making it capable of lifelong learning.
```

**译文**

终身学习 LLM 智能体的记忆模块让智能体得以存储、保留并召回信息——这对从过往经验中学习与改善决策都不可或缺。记忆是智能体形成连贯长期行为、做出有据决策、与其他智能体或人类进行有意义的交互的基础。记忆模块因此支撑着智能体从经验中学习、避免灾难性遗忘并实现协作行为的能力。

我们把记忆模块归为四个关键类型：工作记忆、情景记忆、语义记忆与参数化记忆。四者协同构成一个完备的记忆系统：

- **工作记忆（Working Memory）**：代表智能体的短期记忆，负责处理即时上下文，如提示、用户输入与相关工作区信息。它让智能体得以实时依据当前上下文行动，为短期推理与决策提供基础。
- **情景记忆（Episodic Memory）**：存储长期经验与事件，如用户交互、以往任务结果或多轮对话。情景记忆帮助智能体回忆过往经验以改进未来行动，同时在长期行为与学习上保持一致性。
- **语义记忆（Semantic Memory）**：充当外部知识存储，帮助智能体获取并更新世界知识。通过持续知识图谱学习与持续文档学习等机制，语义记忆促进新知识被整合进智能体的内部框架。借助知识图谱或动态文档语料这类外部数据库，语义记忆确保智能体与演化中的信息保持同步，既提升其回答查询的能力，也增强长期学习。
- **参数化记忆（Parametric Memory）**：与对过往事件的显式记忆不同，参数化记忆驻留在模型的内部参数之中。这些参数的改变（如通过微调或训练更新）反映长期知识，并构成智能体通用知识库的一部分。这一记忆类型让智能体无需存储显式的事件细节，也能跨任务保留知识。

这些记忆类型之间的协同，支撑着智能体持续学习、适应并避免灾难性遗忘的能力，使其具备终身学习潜质。

#### 3.3.3 行动模块

**原文（摘译）**

```text
The action module enables the agent to interact with its environment, make decisions, and execute behaviors that shape the course of its
learning. In a lifelong learning framework, actions are crucial for closing the feedback loop: actions influence the environment, and
the environment provides feedback that is used to refine future actions.

We categorize actions into three main types: Grounding Actions, Retrieval Actions, and Reasoning Actions:
Grounding Actions: These are the primary means by which the agent interacts with the environment. Grounding actions involve physically
or digitally affecting the environment, whether through manipulating objects, generating text, or triggering specific behaviors. The
effects of these actions may persist, influencing future behavior and feedback loops.
Retrieval Actions: These actions enable the agent to access and retrieve relevant information from its memory, whether from semantic
memory (e.g., general knowledge) or episodic memory (e.g., past experiences). Retrieval actions help the agent maintain consistency,
acquire new insights, and enhance decision-making.
Reasoning Actions: These involve the agent using its working memory, past experiences, and external data to perform complex reasoning,
planning, or decision-making tasks. Reasoning actions are essential for tasks that require long-term planning, multi-step decision-making,
or the integration of diverse sources of information.

As illustrated in Figure 3, these three action types allow the agent to continuously interact with, learn from, and adapt to its
environment, supporting a lifelong process of improvement and behavioral evolution.
```

**译文**

行动模块让智能体得以与环境交互、做出决策，并执行塑造其学习历程的行为。在终身学习框架中，行动对闭合反馈回路至关重要：行动影响环境，环境再提供用于改进未来行动的反馈。

我们把行动归为三大类：

- **锚定行动（Grounding Actions）**：智能体与环境交互的主要手段。锚定行动以物理或数字方式影响环境，或操纵物体，或生成文本，或触发特定行为。这些行动的效果可能被保留下来，影响后续行为与反馈回路。
- **检索行动（Retrieval Actions）**：让智能体从记忆中获取并检索相关信息，来源既可以是语义记忆（如一般知识），也可以是情景记忆（如过往经验）。检索行动帮助智能体保持一致性、获得新洞见并增强决策。
- **推理行动（Reasoning Actions）**：指智能体利用工作记忆、过往经验与外部数据执行复杂的推理、规划或决策任务。推理行动对于需要长期规划、多步决策或整合多种信息来源的任务是不可或缺的。

如图 3 所示，这三类行动让智能体能够持续与环境交互、从环境中学习并适应环境，支撑起一个持续改进与行为演化的终身过程。

---
