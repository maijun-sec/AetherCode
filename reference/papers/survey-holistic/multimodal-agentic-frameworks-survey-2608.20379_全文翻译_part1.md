# A Survey on Foundations and Frontiers of Multimodal Agentic Frameworks: Techniques and Applications — 全文中文翻译（第 1 卷）

> **译者按**: 本译文以本地存档的 `multimodal-agentic-frameworks-survey-2608.20379.pdf`（4,517,888 字节，60 页）为底本。该 PDF **首页没有 arXiv 水印**，正文也没有任何期刊或会议抬头自述，因此版本号与评审状态都无法从文档内部读出；文件名所示编号 2608.20379 只能作为外部标识，不能当作 PDF 内可核实的版本信息。
> 同目录的早期稿 `multimodal-agentic-frameworks-survey-2608.20379_中文翻译.md`（15,632 字节）作为译文素材并入本规范译稿。本版按 PDF 目录重建章节结构：早期稿第 6、7、8、9 章按「训练成本／推理成本／延迟／部署约束」与「跨任务泛化／跨模态扩展／跨规模扩展」等分析维度组织，与 PDF 目录按应用领域（机器人与物理具身、GUI 与网页导航、多媒体内容生成与编辑、长视频理解与检索）组织不一致，本版一律以 PDF 目录为准，并补齐 PDF 中 6.1–6.4、7.1–7.4、8.1–8.2、9.1–9.2 各小节。早期稿的图片链接指向仓库中并不存在的 `images/` 目录，本版保留图注文字而去掉损坏链接。
> PDF 编号图表为 Figure 1–4 与 Table 1–8（第 5 章的性能对比表为 Table 6–8）。本卷收录 Figure 1（整体智能体化架构）、Figure 2（感知融合的类型）与 Table 1（各代表性框架所用评估指标汇总）的图注与表格；Figure 3 与 Table 2–8 见第 2 卷，Figure 4 见第 3 卷。
> **早期稿中未予采用的条目**（按简报「早期稿里若有 PDF 查不到的内容，不要保留」处理）：第 6 章的「训练成本／推理成本／延迟／部署约束」四分小节标题与第 7 章的「跨任务泛化／跨模态扩展／跨规模扩展」三分条目、第 9 章的「错误恢复／对抗鲁棒性／失败模式分析」三条泛化条目，在 PDF 中都没有对应的小节或条目，已按 PDF 目录改为按应用领域组织，相关实体（RT-2、OpenVLA、GPTArm、EMMA、π0、WebGLM、CogAgent、VideoAgent、LLoVi、VLog、VideoMind 等）与指标（1–3 Hz、6 Hz、50 Hz、21,500 A100 小时、2700 万与 9300 万参数检查点等）均按 PDF 原文补入。第 10 章早期稿列出的「训练数据偏差」与「跨文化泛化」两条，在 PDF 第 10 章的七条局限中不存在，未采用；第 11 章早期稿的六条泛化方向改为 PDF 实际的五条方向（统一多模态表示与推理、终身学习的可扩展记忆架构、化解权衡的混合架构、超出视觉—语言的多模态整合、多模态多智能体通信）。早期稿第 4 章提到的 `AndroidWorld`、`Sora`、`MusicLM` 在 PDF 全文中命中 0 次，未采用；相应位置按 PDF 补入 `AppAgent`、`Mobile-Agent`、`GenArtist`、`MusicGen`、`Bark`、`AudioLDM` 等实际出现的系统。早期稿的「配套图表（按论文页码顺序）」一节只是指向仓库中不存在的 `images/` 目录的图片链接，本版改为在正文相应位置保留 Figure 1–4 的图注文本。
> 论文自身有一处图号不一致：第 3.1 节正文写「如 Figure 4 所示的三个类别」，但展示委派／晚期融合／早期融合三类感知融合的图是 Figure 2，Figure 4 是第 6 章的「智能体化框架的演化」图。译文照抄原文的「Figure 4」不作改动，在此说明。
> 本篇为首次翻译。

- **ArXiv**: 文件名标识 2608.20379（PDF 首页无 arXiv 水印，编号未经文档内部核实）
- **作者**: Neel Mokaria、Rishie Raj、Dheeraj Baiju、Xiaoqian Shen、Shraman Pramanick、Kevin Qinghong Lin、Arda Senocak、Mike Zheng Shou、Philip Torr、Mohamed Elhoseiny、Yapeng Tian、Ruohan Gao、Salman Khan、Sayan Nag、Sanjoy Chowdhury、Dinesh Manocha
- **机构**: University of Maryland, College Park / IISc Bangalore / KAUST / Johns Hopkins University / University of Oxford / Ulsan National Institute of Science and Technology / National University of Singapore / University of Texas at Dallas / MBZUAI / University of Toronto
- **发表**: PDF 未标注期刊或会议，无自我评述
- **PDF**: 4,517,888 字节 · 60 页

> **本卷为第 1/3 卷**：本卷含摘要、第 1 章至第 3 章；第 4 章至第 12 章见 `multimodal-agentic-frameworks-survey-2608.20379_全文翻译_part2.md` 与 `multimodal-agentic-frameworks-survey-2608.20379_全文翻译_part3.md`。

---

## 摘要 (Abstract)

**原文**:

> Advances in large language models (LLMs) have fueled a wave of research into agency: the ability to reason, plan, and act. This effort has produced agentic frameworks that orchestrate perception, memory, and decision-making around powerful LLM backbones.
>
> With the advent of large multimodal models (LMMs), these systems can process and integrate diverse modalities, including images, audio, and video, thereby improving their real-world applicability. Yet, while surveys of LLM-based agents exist, the role of multimodality in shaping agency has not been systematically examined in recent years.
>
> This survey fills the gap by analyzing the impact of multimodality across the core functional modules of the agentic framework: perception, reasoning, planning, memory, and action. Using this lens, we trace the evolution from text-centric agents to multimodal frameworks, examine how modalities are integrated through delegated, late-fusion, and early-fusion architectures, and assess the emergence of agentic behaviors enabled by grounded perception and multimodal reasoning. We organize existing work through a modality-centric taxonomy that links architectural design choices to agent capabilities. Moreover, we review multimodal agentic systems across various application domains, including Robotics, GUI & Web Navigation, Multimedia Content Generation & Editing, and Long-form Video Understanding & Retrieval. Beyond capabilities, we analyze performance across these settings and discuss efficiency-scalability trade-offs, including training and inference costs, latency, and deployment constraints. By focusing on the impact of multimodality in agentic design, we aim to identify key gaps and chart a roadmap toward robust and general-purpose intelligent systems.

**译文**:

大语言模型（LLM）的进展催生了一波关于**主体性**（agency）的研究浪潮——即推理、规划与行动的能力。这一努力产生了围绕强大 LLM 主干的智能体化框架，它们编排感知、记忆与决策。

随着大型多模态模型（LMM）的出现，这些系统能够处理并整合包括图像、音频与视频在内的多种模态，从而提升其真实世界适用性。然而，虽然基于 LLM 的智能体已有综述，但多模态在塑造主体性方面的角色在近年没有被系统性地检视。

本综述通过分析多模态在智能体化框架核心功能模块——感知、推理、规划、记忆与行动——中的影响来填补这一空白。以此为视角，我们追溯从文本中心智能体到多模态框架的演进，检视模态如何通过**委派感知**（delegated perception）、**晚期融合**（late-fusion）与**早期融合**（early-fusion）三种架构被整合，并评估由锚定于环境的感知（grounded perception）与多模态推理所催生的智能体化行为的出现。我们通过一个以模态为中心的分类法组织现有工作，该分类法把架构设计选择与智能体能力直接关联起来。此外，我们综述了跨多个应用领域的多模态智能体化系统，包括机器人、GUI 与网页导航、多媒体内容生成与编辑、长视频理解与检索。超越能力本身，我们还分析这些设定下的性能，并讨论效率—可扩展性的权衡，包括训练与推理成本、延迟以及部署约束。通过聚焦多模态在智能体化设计中的影响，我们旨在识别关键空白，并规划通往鲁棒、通用智能系统的路线图。

---

## 1 引言 (Introduction)

**原文**:

> The concept of agents predates the creation of artificial neural networks. They have historically been used to refer to computer systems capable of autonomy in complex environments (Wooldridge & Jennings, 1995). A more mature definition was provided by (Wooldridge, 1999), which characterized an intelligent agent not only by autonomy but also by flexibility: the ability to be reactive, proactive, and socially capable. To replicate this flexibility artificially, researchers have long sought to decompose intelligence into functional cognitive modules. Contemporary multimodal frameworks now mirror this cognitive architecture, as illustrated in Figure 1: employing an orchestrator for executive function and memory, a perception module for grounding sensory inputs (Mesulam, 1998), and an action interface that executes decisions through tool use or embodiment, reflecting the sensorimotor loop essential for learning (Lave & Wenger, 1991; Barsalou, 2008).
>
> However, early AI systems attempted to implement these components in isolation. Symbolic or logic-based agents, such as CONGOLOG (Lespérance et al., 1995) and METATEM (Barringer et al., 1990), focus on deduction and theorem proving but struggle to remain tractable in complex environments. To address this, researchers proposed reactive agents based on hierarchical stimulus-response rules (Brooks, 1985), yet these lacked long-term planning capabilities. Even with the advent of deep learning, progress remained compartmentalized: computer vision models (Krizhevsky et al., 2012; He et al., 2015) focused solely on recognition, planning algorithms (Erol et al., 1994; Ghallab et al., 1998) operated in symbolic states without sensory grounding, and reinforcement learning agents (Mnih et al., 2013; Silver et al., 2016) learned policies without explicit reasoning. The rise of foundational models has finally led to the integration of these disjoint research areas. When augmented with perception modules and action interfaces, these models develop a complete cognitive loop, moving from static knowledge engines to interactive agents.
>
> This integration was primarily driven by the emergence of Large Language Models (LLMs). These models possessed extensive open-world knowledge (Brown et al., 2020; Wei et al., 2022a) and demonstrated emergent reasoning abilities (Wei et al., 2022b) due to their large-scale unsupervised pre-training. These capabilities enable them to serve as a powerful alternative to symbolic and rule-based planning observed in earlier agents.
>
> At this point, it is essential to clearly distinguish between foundational models, such as LLMs, and end-to-end agents, which are the primary focus of this survey. A foundational model can act as the reasoning and perception component of a framework, while an E2E agent is the complete framework built around this model to impact agency. This class of LLM-based agents (Reiichiro Nakano et al., 2021; Yao et al., 2022b; Tanmay Gupta, 2022; Shen et al., 2023; Ahn et al., 2022) has demonstrated a wide range of agentic tasks, such as web browsing, image editing, and robotic manipulation. However, it was found that their greatest strength is also their greatest limitation. Although LLMs are effective tools for reasoning and planning in the language domain, a significant loss of information occurs when converting various input modalities into language (Rohrbach et al., 2018; Petryk et al., 2024).
>
> This limitation in LLMs gave rise to large multimodal models (LMMs), which are essentially foundational models with multimodal understanding rather than text-only models. The initial approach was to augment LLMs with multimodal capabilities using modality-specific encoders (Radford et al., 2021b; Elizalde et al., 2022; Girdhar et al., 2023) to encode various modalities into the word embedding space of the LLM (Tsim-poukelli et al., 2021; Zhang et al., 2023b; Alayrac et al., 2022; Li et al., 2023a; Bai et al., 2025b). We refer to such adapter-style models as having late-fusion multimodal perception. Examples of representative agentic frameworks that use this class of foundational models as their backbone include LLaVA-Plus (Liu et al., 2024), MiniGPT-4 (Zhu et al., 2023), PaLM-E (Danny Driess et al., 2023), and Magma (Yang et al., 2025).
>
> Subsequent approaches tried to integrate multimodal perception into the foundational model rather than encoding it externally and independently. This gave rise to end-to-end multimodal models such as (OpenAI, 2023; 2024; Gemini Team, 2024; Bai et al., 2024; Xu et al., 2025a; Chen et al., 2025c). The idea behind this approach was that natively multimodal models enabled true cross-attention between modalities for a deeper, more organic fusion whereas adapter models tried to externally fuse embeddings from the final projection layers of the unimodal encoders. This leads to stronger perception and reasoning in end-to-end models. We refer to this as early-fusion multimodal perception. We are starting to see the use of such models as the backbone of several agentic frameworks, particularly those that operate in complex digital and physical environments such as web/UI navigation (He et al., 2024a;b; Zheng et al., 2024) and robotics (Hu et al., 2023b; Wake et al., 2024). Both these fusion strategies have been explained in detail in Figure 2.
>
> Based on this evolution, we establish a clear definition for the systems surveyed in this paper. We define a multimodal agent as a framework that utilizes an LMM as its core backbone to perceive, reason, and plan across multiple modalities simultaneously. This is the primary component of the larger cognitive loop of perceive → reason → remember → plan → act that the agent has to follow. This definition stands in direct contrast to earlier LLM-based agents, which are limited to reasoning over text-only inputs and suffer from information loss when converting other modalities into language. A true multimodal agent, by our definition, natively ingests and reasons over rich, multimodal representations to generate complex, grounded plans. These plans are then used to take actions, often by orchestrating a set of specialized tools, to interact with complex digital or physical environments. This category is further divided into agents built on late-fusion (adapter-style) LMMs and those that leverage the deeper, cross-modal understanding of early-fusion (end-to-end) LMMs. While the former has the advantage of being lightweight and faster for inference, the latter is better suited to fine-grained understanding and reasoning tasks.
>
> Note: While the term Agentic Framework might be interpreted as an engineered system built around a base LLM, modern MLLMs are capable of agentic tasks by themselves. Therefore, in this paper, we use the term above to refer to all systems capable of agency.
>
> Several surveys (Wu et al., 2024c; Huang et al., 2024; Xi et al., 2023; Chen et al., 2024b; Wang et al., 2024d; Ferrag et al., 2025; Zheng et al., 2025) have investigated agentic frameworks from different lenses, including architecture, reasoning, planning, continual learning, application, and evaluation. (Wang et al., 2024d) proposed a unified framework for autonomous agents comprising four key modules: profiling, memory, planning, and action. Similarly, (Xi et al., 2023) categorizes agentic architecture by separating brain, perception, and action modules, inspired by cognitive science. Focusing on systems that enable continuous adaptation, surveys such as (Zheng et al., 2025) first discussed lifelong learning methods for LLMs across 12 scenarios involving internal and external knowledge of the agent. Surveys more aligned with multimodal agents (Wu et al., 2024c) chart the landscape of large multimodal agents, detailing architectures that fuse perception modules with language reasoning and action execution, and cataloging applications in web/OS automation, vision-language interaction, and embodied control. In the domain of multi-agent systems (MAS), (Guo et al., 2024) traced the evolution from single-agent LLM reasoning to collaborative MAS, detailing how profiling and communication protocols enhance collective problem-solving.
>
> Despite there being a wide variety of surveys in this space, contemporary survey works primarily have two limitations: (i) most surveys only discuss LLM-based agentic frameworks, and (ii) none of them discuss the evolution of multimodality in agentic frameworks and how it has impacted their architecture. Existing surveys either focus narrowly on specific domains such as embodied AI (Ma et al., 2024b), web agents (Ning et al., 2025), and tool orchestration (Xu et al., 2025b) or treat multimodality as a peripheral feature rather than a central organizing principle (Wu et al., 2024c; Xi et al., 2023; Huang et al., 2024; Ferrag et al., 2025). Furthermore, there is a lack of unified analysis that connects foundational architectural choices, such as modality fusion strategies and memory mechanisms, with practical considerations, including efficiency and capability trade-offs, safety vulnerabilities, and evaluation methodologies.
>
> This survey addresses these gaps by providing a systematic examination of how multimodality has transformed agentic frameworks across their entire architectural stack, from perception and reasoning to memory and action. The major contributions of our survey can be summarized as follows:
>
> 1. Modality-Based Taxonomy and Architectural Analysis: We provide a detailed analysis of how the introduction of multimodality has impacted the architecture of agentic systems. This includes a new taxonomy centered on the impact of multimodal integration across perception, reasoning, planning, memory, and action modules.
> 2. Classification of Perception Fusion Strategies: We categorize and formalize the evolution of perception into three distinct strategies: Delegated, Late-fusion, and Early-fusion perception. Our analysis demonstrates that frameworks that fuse multimodal information generally outperform those relying on language as an intermediate representation.
> 3. Comprehensive Cross-Domain Performance Evaluation: We correlate specific architectural choices with quantitative performance gains across four primary application domains: robotics and physical embodiment, GUI and web navigation, multimedia content generation, and long-form video understanding.
> 4. Efficiency and Scalability Trade-off Mapping: We offer a detailed comparison of fusion strategies based on resource usage, task completion time, and deployment costs. This analysis identifies a critical roadmap for future research, highlighting the economic and latency advantages of fine-tuned, domain-specific architectures over proprietary, token-heavy APIs.

**译文**:

智能体的概念早于人工神经网络的诞生。历史上，它一直用来指称那些能在复杂环境中保持自主性的计算机系统（Wooldridge & Jennings, 1995）。Wooldridge（1999）给出了更成熟的定义：智能体不仅以自主性为特征，还以灵活性为特征——即能够反应、主动发起并具备社交能力。为了在人工层面复现这种灵活性，研究者长期试图把智能分解为若干功能性的认知模块。今天的多模态框架正好映射了这一认知架构（见 Figure 1）：用**编排器**（orchestrator）承担执行功能与记忆，用**感知模块**把感官输入锚定到真实世界（Mesulam, 1998），用**行动接口**通过工具调用或具身化执行决策，呼应了学习所必需的感知—运动闭环（Lave & Wenger, 1991; Barsalou, 2008）。

**图 1：整体智能体化架构**：本图展示受上文讨论的认知原理启发而形成的三组件架构。该框架由三个相互连通的模块构成：感知（Perception）模块处理各种输入模态，为智能体提供信息；编排器（Orchestrator）规划目标并存储交互经验；行动（Action）模块与环境交互以达成既定目标。这三个组件之间的信号流构成了使智能体行为成为可能的认知闭环。

然而，早期 AI 系统是孤立实现这些组件的。符号或基于逻辑的智能体，如 CONGOLOG（Lespérance et al., 1995）与 METATEM（Barringer et al., 1990），专注演绎与定理证明，但在复杂环境中难以保持可解性。为应对这一点，研究者提出了基于分层刺激—反应规则的反射型智能体（Brooks, 1985），但它们缺乏长期规划能力。即使深度学习到来，进展仍然是割裂的：计算机视觉模型（Krizhevsky et al., 2012; He et al., 2015）只做识别，规划算法（Erol et al., 1994; Ghallab et al., 1998）在没有感官锚定的符号状态中运作，强化学习智能体（Mnih et al., 2013; Silver et al., 2016）学到的策略没有显式推理。**基础模型**（foundational model）的兴起终于把这些彼此分散的研究领域整合到了一起。当它们被加上感知模块与行动接口之后，便形成了完整的认知闭环，从静态的知识引擎变成了交互式智能体。

这一整合主要由大语言模型（LLM）的出现所推动。这些模型拥有广泛的开放世界知识（Brown et al., 2020; Wei et al., 2022a），并因大规模无监督预训练而展现出涌现的推理能力（Wei et al., 2022b）。这些能力使它们成为早期智能体中符号化、规则化规划的一个有力替代方案。

此处必须明确区分**基础模型**（如 LLM）与**端到端智能体**（E2E agent）——后者是本综述的主要关注对象。基础模型可以充当一个框架中的推理与感知组件，而 E2E 智能体则是围绕这一模型构建的完整框架，用以真正产生主体性。这一类基于 LLM 的智能体（Nakano et al., 2021; Yao et al., 2022b; Gupta, 2022; Shen et al., 2023; Ahn et al., 2022）已展示出广泛的智能体化任务，如网页浏览、图像编辑与机器人操作。然而人们发现：它们最大的优势恰恰也是它们最大的限制。LLM 虽然是在语言域中做推理与规划的有效工具，但把各种输入模态转换成语言时会丢失大量信息（Rohrbach et al., 2018; Petryk et al., 2024）。

LLM 的这一局限催生了大型多模态模型（LMM）——本质上就是具备多模态理解能力的基础模型，而非纯文本模型。最早的做法是用模态专用编码器（Radford et al., 2021b; Elizalde et al., 2022; Girdhar et al., 2023）把各种模态编码进 LLM 的词嵌入空间（Tsim-poukelli et al., 2021; Zhang et al., 2023b; Alayrac et al., 2022; Li et al., 2023a; Bai et al., 2025b），从而给 LLM 加上多模态能力。本文把这类适配器式（adapter-style）模型称为具有**晚期融合多模态感知**。以这类基础模型为主干的代表性智能体化框架包括 LLaVA-Plus（Liu et al., 2024）、MiniGPT-4（Zhu et al., 2023）、PaLM-E（Danny Driess et al., 2023）与 Magma（Yang et al., 2025）。

后续路线则尝试把多模态感知**整合进基础模型内部**，而不是在外部独立编码，由此产生了端到端多模态模型（OpenAI, 2023; 2024; Gemini Team, 2024; Bai et al., 2024; Xu et al., 2025a; Chen et al., 2025c）。其思路是：原生多模态模型能在模态之间实现真正的交叉注意力，从而得到更深、更自然的融合；而适配器模型只能在单模态编码器的最后投影层之外做外部嵌入融合。端到端模型由此获得更强的感知与推理。本文把这种形式称为**早期融合多模态感知**。目前已经开始看到这类模型被用作若干智能体化框架的主干，尤其是运行在复杂数字与物理环境中的那一类，例如网页/UI 导航（He et al., 2024a;b; Zheng et al., 2024）与机器人（Hu et al., 2023b; Wake et al., 2024）。这两种融合策略在 Figure 2 中有详细说明。

基于上述演化，本文为所考察的系统给出明确定义：**多模态智能体**是指以 LMM 为核心主干、能够同时跨多种模态进行感知、推理与规划的框架。它是智能体必须遵循的更大认知闭环——感知 → 推理 → 记忆 → 规划 → 行动——的主要组件。这一定义与早期的 LLM 智能体形成直接对照：后者只能在纯文本输入上推理，并在把其他模态转成语言时遭受信息损失。按本文定义，一个真正的多模态智能体原生地摄入并推理于丰富的多模态表示之上，从而生成复杂且锚定于环境的计划；这些计划随后用于采取行动，通常通过编排一组专用工具，与复杂的数字或物理环境交互。这一类别还可进一步分为建立在晚期融合（适配器式）LMM 之上的智能体，以及利用早期融合（端到端）LMM 更深层跨模态理解的智能体。前者的优势是轻量、推理更快，后者则更适合细粒度的理解与推理任务。

> 注：术语「智能体化框架」可能被理解为围绕某个基础 LLM 搭建的工程系统，但现代 MLLM 自身就能胜任智能体化任务。因此本文用该术语指称一切具备主体性的系统。

已有多篇综述（Wu et al., 2024c; Huang et al., 2024; Xi et al., 2023; Chen et al., 2024b; Wang et al., 2024d; Ferrag et al., 2025; Zheng et al., 2025）从不同视角研究智能体化框架，包括架构、推理、规划、持续学习、应用与评估。Wang 等（2024d）提出了一个由剖析、记忆、规划与行动四个关键模块组成的自主智能体统一框架。Xi 等（2023）受认知科学启发，把智能体架构拆分为大脑、感知与行动模块来分类。聚焦于可持续适应系统的综述，如 Zheng 等（2025），最早讨论了 LLM 在涉及智能体内部与外部知识的 12 种场景下的终身学习方法。更贴近多模态智能体的综述（Wu et al., 2024c）梳理了大型多模态智能体的全景，详述把感知模块与语言推理、行动执行融合起来的架构，并整理了网页/OS 自动化、视觉—语言交互与具身控制方面的应用。在多智能体系统（MAS）方向，Guo 等（2024）追溯了从单智能体 LLM 推理到协作式 MAS 的演化，详细说明剖析与通信协议如何增强集体问题求解。

尽管这一领域已有大量综述，当代综述工作主要有两个局限：(i) 大多数综述只讨论基于 LLM 的智能体化框架；(ii) 没有一篇讨论多模态在智能体化框架中的演化，以及它如何影响其架构。现有综述要么狭窄地聚焦于具身 AI（Ma et al., 2024b）、网页智能体（Ning et al., 2025）、工具编排（Xu et al., 2025b）等特定领域，要么把多模态当作边缘特性而非核心组织原则（Wu et al., 2024c; Xi et al., 2023; Huang et al., 2024; Ferrag et al., 2025）。此外，还缺少一种统一分析，把模态融合策略、记忆机制等基础架构选择，与效率—能力权衡、安全脆弱性、评估方法等实际考量连接起来。

本综述通过系统考察多模态如何在整个架构栈上——从感知与推理到记忆与行动——改造智能体化框架，来填补这些空白。本文的主要贡献可归纳为：

1. **基于模态的分类法与架构分析**：详细分析多模态的引入如何影响智能体系统的架构，提出一个以多模态整合对感知、推理、规划、记忆、行动各模块的影响为中心的新分类法。
2. **感知融合策略的分类**：把感知的演化归类并形式化为三种彼此不同的策略——委派感知、晚期融合感知、早期融合感知。分析表明，直接融合多模态信息的框架普遍优于把语言当作中间表示的框架。
3. **跨领域综合性能评估**：把具体的架构选择与四个主要应用领域中的量化性能提升对应起来——机器人与物理具身、GUI 与网页导航、多媒体内容生成、长视频理解。
4. **效率与可扩展性的权衡图谱**：基于资源占用、任务完成时间与部署成本，对融合策略做细致比较。该分析指明了未来研究的关键路线图，凸显微调后的领域专用架构相对专有、吃 token 的 API 在成本与延迟上的优势。

---

## 2 智能体化框架的基础

**原文（摘译）**: 本节说明现代智能体化框架遵循认知科学确立的基本认知闭环（Figure 1），并逐个介绍框架的基本组件：编排器、感知、行动与模态。编排器承担推理、规划与记忆管理三项核心功能，分别对应人类认知中的执行控制、目标分解与三分记忆结构；感知模块把原始多模态输入转换为有锚定的抽象；行动模块闭合感知—行动闭环；模态一节按文本、图像、视频、音频梳理各框架的模态处理方式。

**译文**:

如前所述，现代智能体化框架遵循认知科学所确立的基本认知闭环（Figure 1），并以基础模型作为该闭环的核心组件。本节将介绍智能体化框架的基本组件，并讨论它们各自扮演的角色——如何帮助智能体达成目标；同时也会简要考察这些智能体主要工作的模态，以及相应的应用与用例。

### 2.1 编排器（Orchestrator）

**原文（摘译）**: 本节说明编排器是智能体化框架的中央决策单元，承担推理、规划与记忆管理三项核心功能，并解释这三项功能各自对应人类认知的哪一面：执行控制、目标分层分解、以及神经科学中的三分记忆结构。本节同时回顾早期符号系统（逻辑推理引擎、分层任务网络）因依赖手工规则而脆弱的教训，以及基础模型兴起带来的范式转变——从脆弱的符号系统转向可学习、可适应的编排器。

**译文**:

编排器是智能体化框架的中央决策单元，负责推理、规划与记忆管理。这一设计直接对应认知架构中由执行功能协调下层过程以达成目标的模式。在人类认知中，前额叶皮层充当执行控制器：它操作内部表示以作出推断，把复杂目标分解为可执行的子任务，并同时维持短期工作记忆与长期知识存储。早期符号 AI 系统曾试图通过基于逻辑的推理引擎与分层任务网络（Erol et al., 1994; Ghallab et al., 1998）来复现这些认知功能，但由于依赖手工规则且无法处理不确定性，它们始终脆弱。范式转变来自基础模型（Bommasani et al., 2022）的兴起，尤其是大语言模型——它们通过大规模自监督学习展现出涌现的认知能力。第一代基础模型如 GPT-3（Brown et al., 2020）是纯文本 LLM，其在海量文本语料上的预训练赋予了它们若干涌现能力（Wei et al., 2022b）：(1) 少样本学习，可从极少示例中适配新任务；(2) 多步推理，可把复杂问题分解为逻辑链；(3) 指令跟随，允许用自然语言控制智能体行为。这些能力与人类执行控制功能直接对应，标志着从脆弱的符号系统向灵活的学习型编排器的转变。

编排器的三项核心功能各自取材于人类认知的不同侧面。**推理**对应于操作内部表示以作出推断的过程，这启发了 LLM 中的思维链提示（Wei et al., 2022c）与思维树搜索（Shunyu Yao et al., 2023）。**规划**反映把目标分层分解为可执行子任务的做法，在认知架构中亦有体现，由此在智能体化系统中发展出工具编排（Qin et al., 2024）与元编程（Hong et al., 2023）框架。**记忆**涵盖神经科学中识别出的三分结构：用于扩充智能体上下文窗口的工作记忆（Zhu et al., 2024; Zihang Dai et al., 2019; Charles Packer et al., 2023）、用于存储并反思过往经验的情景记忆（Shinn et al., 2023b; Park et al., 2023; Wang et al., 2023a），以及用于结构化知识检索的语义记忆（Patrick Lewis et al., 2020; Speer et al., 2018）。三者合在一起，使编排器得以超越反应式的刺激—响应模式，走向目标导向、可适应、能在长程交互中持续的行为。

#### 2.1.1 推理（Reasoning）

LLM 的涌现能力之一，是通过自然语言提示中的上下文学习，在未曾显式训练过的任务上也能做得相当好。这种上下文学习能力催生了 LLM 中的推理，最早由思维链（CoT）（Wei et al., 2022c）展示：通过逐步推理的示例引导模型，这一路径在算术、常识与符号推理上解锁了新的能力。在此基础上，Kojima 等（2023）后来表明：LLM 的预训练知识中可能本就包含逐步推理能力，并不一定需要上下文示例——像「让我们一步步思考」这样简单的触发语，就能在零样本设定下诱导出逐步推理，性能可与少样本 CoT 相当。这类推理能力也被证明会随模型规模增大而显著提升。Wang 等（2023）进一步改进为：采样多条推理路径并选取最一致的答案，以取代贪心解码。

#### 2.1.2 规划（Planning）

推理能力直接带来了生成任务分步计划的能力。LLM 用其世界知识与推理能力，把复杂的高层任务分解成更简单的低层子任务。这一点既体现在提示策略中（如 Wang et al., 2023b），也体现在 ReAct、ToolLLM、Tree-of-Thoughts 等智能体化框架中。在这些做法里，模型先分解任务，再把这些规划步骤与观测（可能是知识检索，也可能是环境反馈）交织推进，并随着证据到来不断修订计划。已有多种改进方案，例如把数学计算委派给解释器、把计划生成为可执行代码（Chen et al., 2023; Gao et al., 2023c）。Dwivedi-Yu 等（2023）把任务委派与工具调用推得更远，训练 LLM 使用 API/工具调用来求解任务。对于具身任务，SayCan（Ahn et al., 2022）等框架通过物理可供性与价值模型，把计划生成锚定在真实世界中。

#### 2.1.3 记忆（Memory）

要让 LLM 构建知识并形成能力，就必须用记忆加以增强。这要求生成并存储能够记录先前输入与经验的轨迹，建立可超越上下文窗口的持久状态，以及一个可由 LLM 按需查询的检索增强知识库。Shinn 等（2023b）是基于情景记忆的框架设计的代表：智能体在每个回合之后存储简短的反思，并在下一次行动中复用它们。另一方面，更具确定性的设计如 Hu 等（2023a）维护一个外部数据库，LLM 通过 SQL 查询访问。也有框架如 Zhong 等（2023）支持长期记忆框架，并以「强化—遗忘」原则作为支撑。交互式记忆框架也被探索过，如 Huang 等（2023c）允许用户通过交互界面控制 LLM 的记忆状态与记忆对象，不过这一思路始终没有广泛普及。最后，RAG（Patrick Lewis et al., 2020）已成为 LLM 流行的记忆框架：它让 LLM 能够依据用户偏好有条件地检索过往经验的特定部分，使 LLM 不必关注整个记忆状态，而是只取回当前规划行动所需的那部分。Zhang 等（2025b）更进一步，支持对存放在向量、图与网络数据库等异构记忆状态中的多模态记忆对象做层级式检索。

### 2.2 感知（Perception）

**原文（摘译）**: 本节说明感知模块把原始多模态输入转换为有锚定的抽象，使编排器得以推理并制定计划，同时让记忆得以存储多模态状态。本节按整合程度给出三种演进展开：委派感知（纯文本 LLM 调用 CLIP、SAM、Whisper 等专用工具，再把结果转成字幕、边界框或转写文本）、晚期融合（模态专用编码器配可训练投影层，把输入嵌入合并进 LLM 的嵌入空间）、原生多模态处理（基础模型自身通过早期融合机制直接处理输入，避免信息损失并保留细粒度细节）。

**译文**:

感知模块是把多模态能力赋予智能体化框架的关键组件。它把原始多模态输入转换为有锚定的抽象，使编排器得以推理并制定执行用户指令的计划。多模态感知单元还让记忆得以存储多模态状态，从而支撑多模态推理与规划。生物感知系统中观察到的分层处理（Hubel & Wiesel, 1962; Mesulam, 1998）直接启发了用于视觉学习的卷积神经网络（Krizhevsky et al., 2012; He et al., 2015），以及基于 Transformer（Vaswani et al., 2017）的多模态架构中的交叉注意力机制。感知模块的演化，反映出从委派式工具处理到原生多模态理解的推进：

**委派感知（Delegated Perception）**：最早也最流行的形式是委派感知（Gupta, 2022; Yang et al., 2023; Yujia Li et al., 2022; Shen et al., 2023; Chowdhury et al., 2025d; Galougah et al., 2025a; Chowdhury et al., 2026; 2025b;c）——编排器（纯文本 LLM）调用多模态感知工具处理非文本输入。这些工具可以是专用的动作模型，如用于视觉—语言对齐的 CLIP（Radford et al., 2021b）、用于音频理解的 CLAP（Elizalde et al., 2022）、用于图像分割的 SAM（Kirillov et al., 2023）、用于语音识别的 Whisper（Radford et al., 2022）；也可以是完整的基础模型，如 LLaVA（Zhang et al., 2023b）与 InstructBLIP（Li et al., 2023b）。这种做法提供了模块化与专业化，但在把多模态输入翻译为文本表示的过程中会遭受信息损失（Rohrbach et al., 2018; Petryk et al., 2024）。

**晚期融合多模态感知（Late-fusion Multimodal Perception）**：为解决上述方案的信息损失问题，研究者开始使用模态融合技术，把输入嵌入合并到 LLM 的嵌入空间中（Zhang et al., 2023b; Alayrac et al., 2022; Li et al., 2023a; Chowdhury et al., 2024a;b; 2025a）。由此诞生了 WebGUM、CogAgent、Ferret-UI、RT-2、PaLM-E、OpenVLA 等智能体化框架——它们把图像、视频、音频等多模态输入融合进基础 LLM，并在领域与任务特定数据上微调。这些模型的一大优势是开源，因此可以本地部署，并在针对特定应用微调后蒸馏成更小的模型以加快推理。

**原生多模态处理（Native Multimodal Processing）**：随着具备强推理与智能体化能力的多模态模型（OpenAI, 2024; Gemini Team, 2024; Xu et al., 2025a; Meta AI, 2024; Chowdhury et al., 2023b;a; 2021a;b）兴起，该领域正经历一次根本性转向：从委派式感知转向原生多模态感知——输入处理由基础模型自身直接完成，而不再委派给外部工具。这些模型通过早期融合机制整合感知，使模态间可直接交叉注意力，从而避免大量信息损失，并保留诸如图像中的空间关系、视频中的时序动态、语音中的韵律特征等细粒度细节。这一从工具编排到原生多模态的转变，对需要精确视觉锚定的任务（如图形界面导航与具身控制）至关重要。

> 注：感知策略从委派式（模块化工具调用 + 文本化推理）走向晚期融合（编码器特征的嵌入投影）与早期融合（原生处理原始多模态 token），输入从文本抽象走向深度统一的多模态推理。

### 2.3 行动（Action）

**原文（摘译）**: 本节说明行动模块如何闭合感知—行动循环，把计划锚定为可执行操作；在多模态智能体中，行动通常涉及工具/API 调用、UI 与网页导航、代码执行或物理具身，并用得到的观测更新记忆。本节区分工具调用型智能体与代码生成型智能体两类，并指出近期工作更聚焦于网页/UI 导航与机器人操作这类具身行动。

**译文**:

有了分步计划之后，智能体转向行动模块去执行任务、与环境交互，并可能同时接收反馈。遵循第 1 节阐述的具身认知原则——智能从真实世界的经验与交互中涌现（Lave & Wenger, 1991; Pavlov, 2010）——现代行动模块通过把计划锚定为可执行操作来闭合感知—行动循环。在多模态智能体的语境中，行动通常涉及工具/API 调用、UI/网页导航、代码执行或物理具身，同时用得到的观测更新记忆。

工具调用型智能体（Yao et al., 2022b; Dwivedi-Yu et al., 2023; Xu et al., 2023）以纯文本 LLM 为基础，根据用户指令与待完成任务生成合适的工具调用。输入处理与输出生成都属于智能体行动模块的组成部分。更通用的智能体是代码生成型智能体（Chen et al., 2023; Liang et al., 2023; Yujia Li et al., 2022; Gupta, 2022），它执行脚本来完成动作，可用于计算、数据变换与工具链编排。近期的智能体更聚焦于具身行动，如网页/UI 导航与机器人操作。

### 2.4 模态（Modalities）

**原文（摘译）**: 本节按文本、图像、视频、音频四类模态梳理各框架的处理方式：文本作为推理、代码生成与工具编排的基础载体；图像是与文本并列的丰富上下文来源，对具身智能体与 GUI 导航尤为关键；视频因引入时序依赖与高计算成本而需要专门的检索与抽象策略；音频则同时关注细粒度推理与高保真生成。本节末尾指出文本与音频转写可提供稳定语义抽象，而稠密模态需要原生多模态处理才能保住细节。

**译文**:

智能体化框架运行在多样的环境中，从数字界面到物理具身。取决于所用基础模型，这些模态既可以通过委派工具处理，也可以通过嵌入融合原生处理。下面按模态归纳代表性框架与任务。

**文本**。文本是智能体化系统的基础模态，是推理、代码生成与工具编排的主要载体。WebGPT 与 ReAct 等早期框架表明，智能体可以仅通过语言与外部环境交互——或解析 HTML 浏览网页，或把推理轨迹与文本动作交织。这一基于文本的范式也延伸到工具使用：ToolFormer 让模型学会通过字符串模式调用 API；并延伸到复杂软件开发：MetaGPT 等多智能体框架用自然语言协议在专门的角色之间编排编码任务。此外，文本常常是运行在数字环境中的系统的重要抽象层：AutoWebGLM、WebAgent、AutoDroid 把丰富的 GUI 转换为简化的 HTML 或 XML 表示，从而在不需要笨重视觉编码器的前提下实现高效导航与交互。

**图像**。图像是与文本并列的主要模态，为感知与推理提供丰富上下文。早期框架借助 LLM 编排专用视觉工具，例如 VisProg 与 MM-ReAct 通过代码生成与提示工程组合字幕器、检测器等工具来完成视觉理解与编辑任务；ViperGPT 进一步合成 Python 程序去查询视觉 API 以完成复杂推理。介于工具使用与端到端学习之间的框架，如 LLaVA-Plus，专门训练模型去调用视觉工具，从而更有效地进行图像操作与细粒度分析。除了静态分析，图像模态对具身智能体与 GUI 导航同样关键——模型必须通过摄像头画面或截图来感知并与视觉环境交互：SayCan 用从视觉观测导出的价值函数把高层计划锚定到物理可供性上；RT-2、OpenVLA 等视觉—语言—动作（VLA）模型则直接从视觉输入输出机器人动作。在数字领域，AppAgent、SeeAct、Agentic-DRS、WebVoyager 等框架利用 MLLM 的视觉理解来感知屏幕元素并在网页与移动界面上执行复杂工作流。

**视频**。视频引入了时序依赖与高计算成本，需要面向长程理解的专门策略。VideoAgent 用迭代帧检索高效回答关于小时级视频的问题；LLoVi 采用两阶段分解，生成片段的文本描述以在不进行繁重训练的前提下完成时序推理。对于更复杂的推理，VideoMind 用角色专用适配器在规划与校验模式之间切换，VLog 把视频叙述视为词表单元以实现对语义事件的快速生成式检索；LVAgent 支持长视频理解中的多轮智能体动态协作；Vgent 把视频表示为图，并引入带信息聚合的结构化推理来增强长视频分析。

**音频**。音频领域的智能体化框架同时关注细粒度推理与生成。WavCraft 与 WavJourney 借助 LLM，用外部工具规划并执行音频编辑与创作流水线。为实现高保真生成，SonicRAG 引入检索增强生成框架，用数据库检索来条件化音效合成。近期的 ReelWave 等多智能体系统被开发出来处理包括视频转音频合成在内的复杂任务，由智能体协作生成并把音轨与视觉内容同步。工具调用框架已在 Wijngaard 等（2025）中得到验证，它通过一个 LLM 编排器协调多个音频—语言模型作为专用工具。也有多智能体系统（如 Rong et al., 2025）把感知与认知解耦，把音频推理重述为基于文本的理解任务。

> 注：文本与音频转写可以为处理这些模态提供稳定的语义抽象，且上下文损失极小；但图像与视频这类稠密模态需要原生多模态处理，才能捕获在文本转换中丢失的空间与时序细节。

---

## 3 分类法（Taxonomy）

**原文（摘译）**: 本节提出本文用于分析这些系统的术语体系。感知策略按编码器与推理主干之间的整合程度分为委派、晚期融合、早期融合三类；推理与规划按推理过程与文本信息的耦合程度分为基于语言、视觉锚定、跨模态三类；多模态记忆架构分为模态特定、统一记忆、时序上下文管理与带宽管理四个子项；多模态行动空间分为语言驱动、视觉锚定与具身多模态三类；最后给出评估方法学，把评估方式归为五类，并指出 LLM 评审只占约 5%。

**译文**:

在确立了智能体化系统的基础架构及其所工作的模态之后，下面考察它们的核心组件如何演化以适应多模态。从纯文本智能体到多模态系统的转变并非简单地「外挂一个感知模块」的加法过程，它要求根本性的架构改造，以确保信息在不同感官输入、推理过程与可执行动作之间的翻译中不被丢失。以下各节将详细讨论全文用于分析这些系统的术语，以多模态视角理解智能体化框架。

### 3.1 多模态感知策略

**原文（摘译）**: 本节按感官编码器与推理主干之间的整合程度，把感知策略分为委派、晚期融合、早期融合三类，并指出即便在原生感知内部，编排器接收的要么是独立多模态编码器产出的嵌入、要么是原始输入 token。随后逐一给出三类的代表框架与机制差异：HuggingGPT、Visual ChatGPT、Chameleon 一类走工具编排路线；Flamingo、LLaVA-Plus、Magma 与 VLA 模型走编码器投影路线；GPT-4o、Gemini 1.5、Chameleon(FAIR)、Fuyu-8B、Transfusion、Show-o、Janus-Pro 走原生 token 路线。

**译文**:

多模态智能体化框架的第一个挑战，是把原始感官数据转换为编排器可处理的格式。本文按感官编码器与推理主干之间的整合程度对感知策略分类。广义上，多模态输入要么被转换成模型可理解的某种模态，要么被原生处理。即便在原生感知内部，编排器要么接收经编码的输入（由独立的多模态编码器产生），要么直接使用原始输入 token。随着智能体化系统研究的演进，我们在 Figure 4 所示的三个类别中都观察到了相应框架。

**图 2：感知融合的类型**：本图展示把不同模态的信息合并到一起所采用的三种融合技术。本文用这三类来区分所考察的各种框架。委派感知（Delegated Perception）通过工具调用读取各种模态，并把信息转换为自然语言以供 LLM 理解；晚期融合感知（Late-fusion Perception）用模态专用编码器把不同模态转换到语言嵌入空间，需要领域专用训练；早期融合感知（Early-fusion Perception）则原生使用原始多模态输入做感知。

#### 3.1.1 委派感知（通过工具调用）

最早也最具模块化的做法，是把感知视作一次外部工具调用。在这一范式中，纯文本 LLM 充当控制器，编排专用的现成视觉或音频模型。LLM 生成计划以确定所需数据，调用专用 API，再把得到的文本读入。这些专家模型把非文本模态转换为自然语言描述——如字幕、边界框或转写文本——再回传给 LLM。HuggingGPT（Shen et al., 2023）与 Visual ChatGPT（Wu et al., 2023）是这一策略的典型：从模型库中动态挑选模型来处理传入的感官数据。MM-ReAct、VISPROG、CLOVA 进一步扩展了这一点，让 LLM 能够主动决定何时把特定视觉任务（如人脸识别）委派给外部服务（如 Azure Cognitive Services），而不是自己原生完成。Chameleon（Lu et al., 2023）则通过组合一套即插即用的工具清单来精炼这一做法，以支持混合模态推理。

#### 3.1.2 晚期融合感知

这一机制通常涉及一个冻结的视觉编码器（如 CLIP 或视觉 Transformer ViT），它抽取特征后再经由可训练的投影层传递。EgoVLP（Lin et al., 2022）提出第一人称视频—文本对比预训练，EgoVLPv2（Pramanick et al., 2023）通过在主干中做跨模态融合强化表示，产出适合充当下游晚期融合任务感知器的编码器。Flamingo（Alayrac et al., 2022）以其 Perceiver Resampler 为这一路线确立了奠基性范式：把多样视觉特征压缩为固定数量的视觉 token，使冻结的 LLM 能在无需大量重训练的情况下对图文交错序列进行推理。这一架构后来演化到支持复杂的智能体化行为：LLaVA-Plus 扩展了基础架构，训练模型直接从像素输入主动调用外部视觉工具；Magma 则通过训练适配器处理 Set-of-Marks 提示，为这种感知风格增加了空间与时间感知能力。类似地，面向视频的晚期融合模型 LongVLM、Video-XL、MovieChat 采用同样原理，用冻结的视频编码器配合简单投影器。

这种把视觉 token 注入语言主干的晚期融合策略已被证明足够稳健，可作为 RT-2、OpenVLA 等具身控制器的感知引擎——后者把视觉 token 直接翻译成电机指令。PaLM-E 采用类似的晚期融合方案做机器人感知。GUI/导航智能体如 Pix2Act、WebGUM、CogAgent、Ferret-UI 也采用可比设计，同样依赖冻结编码器配轻量投影层，把界面图像映射到 LLM 空间。

#### 3.1.3 早期融合感知

当前感知的前沿是原生的端到端整合。早期融合模型通过统一架构处理所有模态，通常是单个 Transformer 主干，从头训练或在混合模态序列上做重度适配。在这一机制下，来自不同模态的输入——无论是文本、像素块还是音频波形——都被词元化进统一词表，并通过共享的自注意力层处理。这使原生交叉注意力成为可能，捕获翻译中丢失的细微差别，例如音频中的语调、视频中的时序微表情。GPT-4o 与 Gemini 1.5 使用原生多模态注意力无缝处理交错的文本、音频与视频输入，为这一范式树立了标准。这一做法又被 Chameleon 进一步普及——它把图像与文本词元化为单一离散流，不用独立编码器即可对多模态数据套用标准的语言建模技术；Fuyu-8B 更进一步，直接把原始图像块投影进 Transformer，几乎把像素当作文本字符来对待；ViLa（Chen et al., 2024c）同样把图像块直接嵌入共享 token 空间。

该领域正在向「不只理解、还要在感知闭环内生成」的架构推进：Transfusion 与 Show-o 展示了单个 Transformer 能同时预测下一个文本 token 与对连续图像表示做扩散。为了应对这种统一化的工程挑战，Janus-Pro 在统一的自回归 Transformer 内引入解耦的视觉编码策略，解决了「视觉生成所需的粒度」与「高层视觉理解所需的抽象度」之间的矛盾。

### 3.2 多模态推理与规划

**原文（摘译）**: 本节说明多模态规划要求编排器维持一个涵盖跨模态空间、时序与语义关系的连贯内部状态，并按推理过程与文本信息的耦合程度把推理分为三类：基于语言的推理（思维链、思维树、ReAct、Reflexion）、视觉锚定的推理（坐标、视觉指针与 Set-of-Marks 叠加，SeeAct、WebVoyager、RT-2、OpenVLA、Magma、VideoAgent）、以及跨模态推理（ImageBind、PandaGPT、NExT-GPT、CoDi-2、ReelWave、AudioAgent）。

**译文**:

这一阶段构成智能体化框架的编排器，把多模态输入转换为合乎逻辑的子目标序列。与纯文本的推理与规划不同，多模态规划要求编排器维持一个连贯的内部状态，涵盖跨模态的空间、时序与语义关系。本文按推理过程与文本信息的耦合程度对这些推理策略分类，从纯符号逻辑一直到深度锚定的跨模态推理。

#### 3.2.1 基于语言的推理

在这一做法中，推理完全发生在语言空间内。即便输入是一张图像，推理过程也是作用在感知模块生成的该图像的文本抽象之上。智能体把观测转换为文本形式的思考轨迹，用标准逻辑推断把任务拆解为「思考 → 行动 → 观测」循环。这一范式植根于那些最早在 LLM 中解锁系统性类认知行为的提示策略，如思维链（Wei et al., 2022c）——它证明诱导出逐步推理轨迹能让模型通过逻辑分解解决多跳问题。思维树（Shunyu Yao et al., 2023）进一步扩展了这一能力：它让编排器探索多条候选解分支，并在察觉可能失败时回溯，从而把模型变成具备非线性规划能力的审慎求解器。ReAct 框架依赖这些策略，把推理与行动执行交织起来。Reflexion 把这一方法用于记忆，把失败的多模态尝试转化为文本教训，智能体在后续回合中据此避免重复犯错。

#### 3.2.2 视觉锚定的推理

为克服语言固有的抽象性，视觉锚定的推理策略在推断时直接引用视觉表示。推理过程引入空间坐标、视觉指针或 Set-of-Marks（SoM）叠加层，把逻辑锚定到具体像素或区域。这对涉及空间关系的任务（如数字导航与物理操作）至关重要。在数字领域，SeeAct 与 WebVoyager 通过在截图上叠加编号标签或边界框来推理具体屏幕坐标与网页元素功能，以引导编排器决策。在机器人领域，RT-2 与 OpenVLA 等视觉—语言—动作模型通过统一词元化，把网络规模的语义知识直接映射到电机控制来实现视觉锚定；Magma 则专门处理基于 SoM/ToM 的提示以实现锚定。在视频领域，VideoAgent 等智能体化框架维持主动的推理链来跟踪视频中的时序动态，在包括 EgoSchema 在内的长程推理基准上取得当前最优表现。

#### 3.2.3 跨模态推理

跨模态推理是智能体推断最高级的形式，编排器必须同时整合离散的、通常是异步的感官输入，以消解环境歧义或相互冲突的指令。这一能力根本上锚定于 ImageBind 这类架构——它把六种不同模态绑定到统一嵌入空间，使智能体无需显式两两训练即可推断信号之间的联系。在此之上，PandaGPT 利用这些联合表示执行复杂指令，例如仅凭声学特征定位某个物体。NExT-GPT 等「任意到任意」模型进一步扩展了这一范式：用 LLM 内核连接模态专用编码器与解码器，使智能体能够跨文本、图像、视频与音频的任意组合进行推理与生成。CoDi-2 引入了可组合的扩散方法，使编排器能够进行上下文内多模态推理，并遵循复杂指令生成语义高度对齐的交错多模态内容。ReelWave 与 AudioAgent 等智能体化框架则运用跨模态推理，把音轨与动态视觉内容同步，确保异构媒体类型之间的时序与语义对齐。

### 3.3 多模态记忆架构

**原文（摘译）**: 本节按工作记忆、情景记忆、语义记忆三个认知时间尺度组织多模态记忆架构，并分成四个子类讨论：模态特定记忆（工具执行历史 + 文件引用的类 JSON 状态、两步检索）、统一记忆（跨模态向量库与概念级语义空间）、时序上下文管理（Mobile-Agent-v2 的持续摘要、Reflexion 的回合反思、AppAgent-v2 的 RAG 化、GUI-Owl 的窗口上限），以及带宽管理（稀疏选择性检索、符号化时空记忆、生成式检索）。

**译文**:

要在长程上运作，智能体必须在三个不同的认知时间尺度上保留信息。**工作记忆**是智能体的主动推理缓冲区，管理即时上下文与当前任务状态以支撑实时决策。**情景记忆**是过往经验与交互历史的存储系统，使智能体能够回忆先前回合中的具体事件、序列与结果。**语义记忆**存放与具体经历无关的通用世界知识，为智能体提供关于环境的静态信息基础。这些记忆功能的具体实现，取决于智能体是分别处理各模态，还是采用统一表示。

#### 3.3.1 模态特定记忆

在这一架构中，智能体为不同数据类型维护各自独立的存储系统，并用基于文本的索引或符号指针来弥合模态之间的差距。这一范式下的工作记忆通常仍以文本为中心：视觉或听觉输入不直接留在活跃上下文中，而是被转换成文本描述或日志条目（例如「用户上传了 image.jpg」），从而把沉重的感知负载挡在认知核心之外。HuggingGPT 与 Visual ChatGPT 正是这一做法：智能体状态以工具执行与文件引用的类 JSON 历史形式维护。情景记忆同样被分区，过去经验存放在结构化数据库中，把原始媒体文件与其文本叙述分开。检索是一个两步过程：智能体先查询文本日志以确定相关的时间戳或帧 ID，再取回对应的视觉数据。VideoAgent 为长视频理解实现了这一策略，把视频视为由时间相连的离散视觉事件数据库，而非连续流。

语义记忆则涉及查询彼此独立的领域专用数据库，例如用于事实的文本知识图谱与用于视觉示例的独立图像检索系统，再手工聚合结果。这种晚期融合的检索策略常被系统采用以优化速度：在专用文本索引中查找事实，同时把沉重的媒体资产放在冷存储中，直到被显式请求。

#### 3.3.2 统一记忆

统一架构把来自所有模态的信息投影到共享的语义嵌入空间，从而消解数据类型之间的边界并支持流畅的跨模态关联。这类系统的工作记忆天然是多模态的，使用可接受文本、图像、音频与视频 token 交错序列的上下文窗口。这让 Gemini 1.5 与 GPT-4o 这样的模型能够在活跃推理缓冲区中直接处理并关注特定的图像块或音频片段。情景记忆则利用跨模态向量库，把经验存为统一嵌入，从而支持基于内容的检索：智能体可以从一段文本描述中取回一段过往的视觉经历，或从某个视觉线索中取回一段对话。HM-RAG 明确地把这一结构化为层级式，使智能体能够取回封装了过往事件整体状态的多模态记忆对象，而非零散片段。

最后，语义记忆按概念而非数据格式组织，把不同模态绑定到固定嵌入空间。ImageBind 这类架构为这种记忆奠定基础，创造出一个共享空间，在其中对概念做算术运算能产出语义一致的结果。SonicRAG 把这一点扩展到音频领域，允许智能体从语义数据库中检索音效，以生成与叙述在上下文上对齐的音频输出。

#### 3.3.3 时序上下文管理

随着交互状态随时间累积，时序上下文会不断增长。之所以成为一个问题，是因为随着步数、回合与所存经验数量的增加，维持连贯的任务上下文会变得代价高昂。管理膨胀的时序上下文有多种方法，在多模态交互中尤为如此。基础的一种是上下文压缩，Mobile-Agent-v2 是其典型：由一个专门的规划智能体持续把完整交互历史改写成一份滚动更新的、基于文本的任务进度摘要。Reflexion 在回合之间应用了类似策略——每次失败试验结束时，智能体把失败蒸馏成一段简短的口头反思存入情景记忆，并在后续回合开头前置。AppAgent-v2 把内容管理转化为检索问题：在离线探索阶段构建一份静态参考文档，并在推断时通过 RAG 访问它。这消除了会话长度问题，因为上下文现在由检索片段的大小决定。GUI-Owl 则对上下文长度施加硬限制，只保留最近 1–3 张交互截图。所有这些策略的共同局限是：上下文压缩会导致损失，而在多模态智能体化系统中，这种损失比在基于文本的智能体中更为显著。

#### 3.3.4 带宽管理

上下文管理对控制智能体系统的真实部署很重要；而智能体交互的带宽衡量的是流经框架与编排器的信息量。高带宽意味着每步到达的信息是稠密的，这也就是模型上下文会迅速被填满的另一个原因。为控制通信带宽，VideoAgent（Fan et al., 2024）开创了一种常用策略——稀疏选择性检索：在内存中维护覆盖所有视频帧的 CLIP 嵌入索引，每次查询平均只取回 8.4 帧，相比稠密采样减少 20 倍的处理帧数。LLoVi 采用更简单的变体：稀疏地采样一组固定帧、并行为其生成字幕，然后完全基于所得文本推理，从而消除 LLM 推理步骤的视觉编码开销。DoraemonGPT 走的是另一条路线，把连续视频流转换为对象状态与事件时间戳的时空符号记忆，使内存占用随语义上不同的事件数量而非原始帧数增长。VLog 则把视频内容映射为紧凑的叙述，把检索复杂度从帧数降到词表规模，相对基线实现 10–20 倍加速。

### 3.4 多模态行动空间

**原文（摘译）**: 本节说明从基于文本到多模态智能体的转变根本性地扩展了可执行行动的范围，智能体不仅要推理该做什么动作，还要把动作翻译成环境所需的领域专用、非语言模态。据此把行动空间分为三类：语言驱动的行动（ToolFormer、Gorilla、MLLM-Tool、ToolLLM）、视觉锚定的行动（AppAgent、CogAgent、DOM 锚定、Magma、VoxPoser）、以及具身多模态行动（RT-2、OpenVLA、SayCan、PaLM-E）。

**译文**:

从基于文本到多模态智能体的转变，根本性地扩展了可执行行动的范围，需要智能体与环境交互方式的新范式。早期智能体只能生成文本或合成代码，而多模态框架必须把决策锚定到多样的输出模态——从像素坐标、电机控制信号到直接的多模态操作。这一转变迫使智能体不仅要推理「该做什么动作」，还要把该动作翻译成环境所需的领域专用、非语言模态。

#### 3.4.1 语言驱动的行动

在这一范式中，智能体的行动是生成一条结构化文本命令，例如一个 JSON 对象、一次 Python 函数调用或一个 API 请求，再交由外部解释器执行。这把智能体的推理与物理或数字执行的复杂性解耦。ToolFormer 开创了这一路径，证明 LLM 可以通过自监督学习学会使用工具。Gorilla 显著推进了这一方向：在大规模 API 文档语料上微调模型，减少幻觉并为复杂函数调用生成精确参数。超越纯文本工具，MLLM-Tool 探索了如何教会多模态 LLM 使用接受或产生非文本数据的工具（如生成图像或处理音频），从而经由语言中介把行动空间扩展到多模态领域。为规模化这些能力，ToolLLM 提出了在大规模 ToolBench 数据集上对 LLM 做指令微调的框架，使智能体掌握超过 16,000 个真实 RESTful API 并泛化到未见工具——这是迈向开放式主体性的关键一步。

#### 3.4.2 视觉锚定的行动

为弥合语义意图与像素级交互之间的差距，运行在数字与创意环境中的智能体依赖视觉锚定的行动，即在场景中定位特定坐标或视觉元素。在数字领域，AppAgent 让智能体通过模拟点击与滑动等人手势来操作智能手机应用；CogAgent 则专攻高分辨率 GUI 感知，以交互桌面界面中典型的密集小尺寸元素。这些行动通常锚定在文档对象模型（DOM）上，如 WebVoyager 与 Mobile-Agent，它们需要精确定位才能与动态网页内容有效交互。除数字导航之外，视觉锚定对精确的物理交互同样必不可少，这在机器人领域尤为明显。如第 3.2 节所述，Magma 采用 SoM 策略把推理锚定到具体视觉点，从而能把指令映射到代表某个物体的确切像素，实现精确操作。类似地，VoxPoser 合成代码生成 3D 价值图，依据环境的空间几何引导机器人轨迹。

#### 3.4.3 具身多模态行动

最高级的行动空间涉及与真实世界的物理交互，要求多模态感知与连续电机控制紧密整合。与前面离散坐标点击不同，具身行动往往要求编排器输出连续数值（如关节速度或夹爪位姿），或调用在恒定视觉反馈上运行的高层运动原语。视觉—语言—动作（VLA）模型是这一范式的代表：RT-2 把机器人动作词元化并由基础模型直接生成，借助网络规模的预训练泛化到全新的物理任务。OpenVLA 通过提供可针对特定具身微调的开源策略进一步普及了这一做法。为这些高层计划提供锚定的往往是价值函数，如 SayCan 依据当前视觉观测评估计划的物理可行性。PaLM-E 等其他框架则把多传感器数据直接注入模型的嵌入空间，使智能体内化世界知识，并在复杂的真实操作序列中维持连贯状态。

### 3.5 评估方法学

**原文（摘译）**: 本节审查所调研的全部代表性框架所采用的评估方法，把评估方式归为五类：基于环境的任务完成、程序化功能正确性、确定性自动化指标、人工评估、以 LLM 充当评审。分析显示 LLM-as-a-Judge 只占约 5% 且完全局限于 GUI 与网页导航领域，机器人与物理具身领域全部依赖任务完成度或成功率，长视频理解统一采用确定性评估，多媒体生成则混合确定性基准与人工评估。

**译文**:

为整理出各智能体化应用领域所用策略的完整清单，本文审查了所调研的全部代表性框架所采用的评估方法。结果整理于 Table 1，把评估方式归为五类：(1) 基于环境的任务完成；(2) 程序化功能正确性；(3) 确定性自动化指标；(4) 人工评估；(5) 以 LLM 充当评审。尽管考虑到智能体任务输出的特性，我们对偏好非确定性指标持审慎态度，但分析显示：LLM-as-a-Judge 评估只占所调研框架的约 5%，且完全局限于 GUI 与网页导航领域。在机器人与物理具身领域，所有代表性框架（Ahn et al., 2022; Ichter et al., 2023; Kim et al., 2024; Octo Model Team et al., 2024）都只依赖在仿真或物理环境中实时执行测得的任务完成度或成功率，没有涉及任何基于 LLM 的评审者。同样，VideoAgent、LLoVi、VideoMind 等长视频理解智能体统一采用确定性评估。

**表 1**：各代表性框架所用评估指标汇总；同时显示多数框架更偏好任务成功率、锚定准确率等确定性指标，而非基于 LLM 的判断。

| 应用领域 | 评估类别 | 主要指标 | 代表性框架 |
|---|---|---|---|
| 机器人与物理具身 | 仿真/真实任务完成 | 任务成功率、规划成功率 | SayCan、Inner Monologue、Code as Policies、PaLM-E、RT-2、OpenVLA、Octo、Magma |
| 机器人与物理具身 | 领域特定驾驶指标 | L2 距离、碰撞率 | EMMA |
| GUI 与网页导航 | 程序化功能正确性 | 状态校验、精确/子串匹配 | WebAgent、AutoDroid、AssistGUI、AutoWebGLM、SeeAct |
| GUI 与网页导航 | 确定性基准准确率 | 元素准确率、锚定准确率、步骤成功率 | CogAgent、SeeClick、GUI-Owl、Ferret-UI、Pix2Act、WebGUM |
| GUI 与网页导航 | 人工评估 | 人类偏好、任务完成 | WebGPT、AppAgent、Mobile-Agent、MM-Navigator |
| GUI 与网页导航 | LLM-as-a-Judge | GPT-4V 轨迹评估；GPT-4 模糊匹配（部分） | WebVoyager；WebArena（仅信息检索子集） |
| 长视频理解 | 确定性自动化指标 | 选择题准确率、时序 IoU、检索指标 | VideoAgent、LLoVi、DoraemonGPT、VideoMind、VLog |
| 多媒体内容生成与编辑 | 确定性基准分数 | T2I-CompBench、FID、CLIP Score、客观音频指标 | VISPROG、GenArtist、CoSTA*、FaSTA*、NExT-GPT |
| 多媒体内容生成与编辑 | 人工评估 | MOS、人类偏好研究 | AudioGPT、WavCraft、WavJourney、LAVE、CLOVA |

在多媒体内容生成中，GenArtist、AudioGPT、WavCraft 等框架同时依赖确定性基准（T2I-CompBench、FID、CLIP Score）与人工评估研究。唯一采用基于 LLM 的评估的领域是 GUI 与网页导航，即便如此其使用也很受限：WebVoyager 引入了一套自动评估协议，用 GPT-4V 评估任务轨迹，报告与人工评审者的一致率为 85.3%；WebArena 把 GPT-4 模糊匹配用作若干评估函数之一，仅施加于信息检索类任务（这些任务的智能体回复格式多样，精确字符串匹配不够用），WebArena 的大部分评估依赖程序化状态校验器与精确/子串匹配。本文调研框架中所评估的其他 GUI 基准，包括 VisualWebArena 与 Mind2Web，主要采用程序化功能正确性检查。

