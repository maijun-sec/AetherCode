# 基于大语言模型的智能体的终身学习：一份路线图 — 全文中文翻译（第 2/4 卷）

> **译者按**: 本卷承接第 1/4 卷。底本仍是本地存档的 `lifelong-learning-llm-agents-2501.07278.pdf`（1,587,337 字节，46 页，首页水印 `arXiv:2501.07278v2 [cs.AI] 11 Jan 2026`）。「原文（摘译）」按 PDF 原文重新抽取，「译文」为本次规范翻译中逐节核对 PDF 后写定的中文，早期稿 `lifelong-learning-llm-agents-2501.07278_中文翻译.md` 与 `lifelong-learning-llm-agents-2501.07278_全文翻译.md` 的内容已并入本规范译稿。**本卷为第 2/4 卷，含 §4–§7；第 3/4 卷 含 §8–§10；第 4/4 卷 含 §11–§16 与参考文献**
>
> 完整译者按（含早期稿与 PDF 不符之处清单、公式与表格的核对方式）见第 1/4 卷。

- **ArXiv**: 2501.07278v2 [cs.AI]
- **作者**: Junhao Zheng\*, Chengming Shi\*, Xidi Cai\*, Qiuke Li\*, Duzhen Zhang, Chenxing Li, Dong Yu, Qianli Ma
- **机构**: 华南理工大学（School of Computer Science and Engineering, South China University of Technology）· MBZUAI（Mohamed bin Zayed University of Artificial Intelligence）· 腾讯 AI Lab（Tencent AI Lab）
- **发表**: 2026-01-11（arXiv v2；PDF 未标注同行评审状态）
- **PDF**: 1,587,337 字节 · 46 页

---

## 4 感知设计：单模态感知

**原文（摘译）**

```text
The single-modal perception of LLM-based agents primarily involves the reception of textual information. Throughout the process of
lifelong learning, the sources of textual information that agents encounter may originate from various structures and environments. In
natural text environments, current LLM-based systems have demonstrated the fundamental capability to communicate with humans through
text input and output [12], [63]. Building on this foundation, the agent needs to acquire text information from non-natural text
environments to better simulate information perception in the real world. Therefore, in this section, we present methods for
single-modality perception in environments such as web and game environments.

4.1 Web Pages and Charts Environment
Certain methods have been developed to extract structured text that adheres to standardized formats [21], [64]–[67], thereby
transforming complex information into a format accessible to LLM-based agents. The mainstream approaches can be broadly classified into
two categories: HTML manipulation and screenshot. For instance, Synapse [65] and AgentOccam [64] simplify HTML elements from web pages
and selectively incorporate them into prompts, while WebAgent [66] summarizes HTML documents and breaks instructions down into multiple
sub-instructions, proposing an enhanced planning strategy. Additionally, to effectively harness the information provided by images, several
studies [68]–[72] have converted screenshots into textual formats for alignment with LLMs.

4.2 Game Environment
LLM-based agents can perceive their surroundings through textual mediums [73]–[75], recognizing elements such as characters, time,
location, events, and emotions [76], and can perform corresponding actions based on the feedback from these gaming elements using textual
instructions. For example, JARVIS-1 [73] improves its understanding of the environment through self-reflection and self-explanation,
incorporating previous plans into its prompts. VillagerAgent [74] utilizes a dedicated state manager module to filter task-relevant
environmental information from the global context. By interfacing with graphical user interfaces (GUIs), LLM-based agents can enhance their
ability to extract textual information from visual data [69], [72], [77], [78], thus facilitating a better understanding of the graphics and
elements within user interfaces.

In conclusion, a human-like LLM-based agent should possess strong text perception and adaptability across a variety of complex
environments. As related research continues to grow, exploring how agents perceive text input in broader and more diverse environments
holds significant promise for future advancements.
```

**译文**

基于 LLM 的智能体的单模态感知主要涉及文本信息的接收。在整个终身学习过程中，智能体遇到的文本信息可能来自各种结构与环境。在自然文本环境中，当前基于 LLM 的系统已展现出通过文本输入输出与人类交流的基本能力 [12], [63]。在此基础上，智能体还需要从非自然文本环境中获取文本信息，以更好地模拟真实世界中的信息感知。因此本节介绍网页与游戏等环境中的单模态感知方法。

### 4.1 网页与图表环境

已经有一些方法被开发出来，用以抽取符合标准化格式的结构化文本 [21], [64]–[67]，从而把复杂信息转成基于 LLM 的智能体可访问的格式。主流做法大致可归为两类：HTML 操作与截图。例如 Synapse [65] 与 AgentOccam [64] 简化网页中的 HTML 元素并有选择地纳入提示；WebAgent [66] 摘要 HTML 文档并把指令拆成多个子指令，提出一种增强的规划策略。此外，为有效利用图像所提供的信息，若干研究 [68]–[72] 把截图转换为文本格式，以便与 LLM 对齐。

### 4.2 游戏环境

基于 LLM 的智能体可以通过文本媒介感知周遭环境 [73]–[75]，识别角色、时间、地点、事件与情绪等元素 [76]，并依据这些游戏元素通过文本指令给出的反馈执行相应动作。例如 JARVIS-1 [73] 通过自我反思与自我解释改进对环境的理解，把先前的计划纳入提示；VillagerAgent [74] 使用专门的状态管理模块，从全局上下文中过滤出与任务相关的环境信息。通过与图形用户界面（GUI）交互，基于 LLM 的智能体可以增强从视觉数据中抽取文本信息的能力 [69], [72], [77], [78]，从而更好地理解用户界面中的图形与元素。

总而言之，一个类人的基于 LLM 的智能体应当在多种复杂环境中具备强大的文本感知力与适应力。随着相关研究不断增长，探索智能体如何在更广更多样的环境中感知文本输入，对未来的进展具有重要意义。

---

## 5 感知设计：多模态感知

**原文（摘译）**

```text
The real world comprises diverse data modalities, making unimodal perception methods insufficient to address its complexity. With the
explosive growth of image, text, and video content on online platforms, developing LLM-based agents capable of continuously perceiving
multimodal information has become crucial. These agents must effectively integrate information from different modalities while maintaining
the accumulation and adaptation of prior knowledge. This enables them to better emulate the lifelong learning process of humans in
multimodal environments, thereby enhancing their overall perceptual and cognitive capabilities. In this section, we categorize the
lifelong learning methods for the agent’s perception of multimodal information into new knowledge perception and old knowledge
perception. A comparison and summarization of the related methods in provided in Table 2.
```

**译文**

真实世界由多样的数据模态构成，这使得单模态感知方法不足以应对其复杂性。随着在线平台上图像、文本与视频内容的爆发式增长，开发能够持续感知多模态信息的基于 LLM 的智能体变得至关重要。这类智能体必须有效整合来自不同模态的信息，同时维持对既有知识的积累与适配，从而更好地模拟人类在多模态环境中的终身学习过程，提升其整体感知与认知能力。本节把智能体感知多模态信息的终身学习方法归为新知识感知与旧知识感知两类，相关方法的对比与汇总见表 2。

### 5.1 新知识感知

**原文（摘译）**

```text
In lifelong learning scenarios involving the perception of various modalities, agents must focus on the interaction between different
modalities and the perception and processing of new modalities to better handle the rapidly evolving forms of information in the real
world. Many studies explore how an agent can maintain stability on tasks involving existing modalities while improving its capability to
handle new tasks when encountering those with new modalities. We categorize new knowledge perception into the following two scenarios:
Modality-Complete Learning and Modality-Incomplete Learning.

5.1.1 Modality-Complete Learning
Modality-Complete Learning assumes that all data has the same modality during both the training and inference stages. In this scenario,
the agent’s lifelong learning for multimodal perception focuses on how to perceive data from multiple modalities and achieve
cross-modal knowledge transfer in new tasks.

Some studies [79]–[82] have explored Modality-Agnostic Models, which can perceive any modality as input. Perceiver [79] utilizes an
iterative attention mechanism to dynamically encode any modality of data and generate a unified high-dimensional representation. VATT [80]
adopts a shared transformer architecture and learns cross-modal correlations effectively from raw video, audio, and text through multimodal
self-supervised learning tasks. Omnivore [81] introduces a multimodal feature aggregation mechanism, using shared convolutional layers and
an adaptive feature fusion strategy to achieve a unified representation of various visual modalities such as images, videos, and depth maps.
ModaVerse [82] leverages LLMs as the core to build an efficient modality transformer framework, enabling fast information fusion across
different modalities and improving the processing efficiency of multimodal tasks.

On the other hand, Cross-Modal Knowledge Transfer refers to the effective application of knowledge acquired in one modality to improve
performance on tasks involving another modality [83], [84], [87], [89], [90], [112]. Some methods achieve knowledge transfer between
different modalities by feeding connected unimodal features into linear layers [87], [89], [90]. In visual-language tasks, some studies
[83], [84], [112] focus on transferring visual knowledge into language models. For example, Vokenization [83] introduces “visual tokens”
and performs text-to-image retrieval using contextual images, embedding visual information into the training of language models to enhance
language understanding. VidLanKD [84] uses contrastive learning to train a teacher model on video datasets and distills the extracted
visual features into the language model, improving its performance on text tasks related to video.

Additionally, by combining knowledge distillation [85], [113] and regularization methods, some studies [84], [86], [88], [102], [103] leverage
the high-performance capability of the teacher model in one modality to transfer its knowledge to the student model through
constraint-based mapping. For example, the CTP [103] method employs a distillation strategy that incorporates compatible momentum contrast
and topology-preserving techniques, achieving a balance between old and new task knowledge in visual-language continual pretraining,
effectively alleviating catastrophic forgetting. Mod-X [102] uses contrastive matrix alignment of off-diagonal information and spatial
distribution distillation to maintain alignment of the representation space across old data domains from different modalities.

5.1.2 Modality-Incomplete Learning
Modality-Incomplete Learning involves the challenge of how the agent can dynamically adapt to effectively learn and infer when
encountering incomplete or missing modality information during lifelong learning (See Figure 8). By utilizing the MoE [114] module,
PathWeave [92] introduces a novel Adapter in Adapter (AnA) framework, enabling the seamless integration of single-modal and cross-modal
adapters, allowing for incremental learning of new modal knowledge. Similarly, DDAS [93] can automatically route inputs within and outside
the training data distribution to the MoE adapter and the original CLIP model, respectively, to achieve efficient dynamic modality
adaptation.

Some studies [91], [94]–[96] have utilized available modality information to predict the representation of the missing modality.
Specifically, SMIL [91] proposes an adaptive modality weighting mechanism, enhancing robustness to severely missing modalities through
multimodal fusion. MMIN [94] uses conditional generative adversarial networks to generate imagined features for the missing modality,
improving performance in sentiment recognition tasks. DiCMoR [95] introduces a generative model to minimize the difference between
available modalities and the true feature distribution, thereby enabling accurate modality recovery. The latest research [96] projects the
multi-dimensional features of different modalities into a shared space and uses pseudo-supervision to indicate the reliability of modality
prediction, enabling generalization to unseen modality combinations.

Other studies improve the representation of input data by learning shared and modality-specific features [97], [98], which helps
demonstrate better robustness when handling missing modalities. Similarly, Ma et al. [99], based on the sensitivity of transformer models to
missing modalities, constructed a robust transformer optimized through multi-task learning. They also developed an algorithm to
automatically search for the optimal fusion strategy across different datasets to optimize test-time robustness.
```

**译文**

在涉及多种模态感知的终身学习场景中，智能体必须聚焦于不同模态之间的交互，以及对新模态的感知与处理，才能更好地应对真实世界中迅速演化的信息形态。许多研究考察智能体如何在涉及既有模态的任务上保持稳定、同时在遇到含新模态的任务时提升处理能力。我们把新知识感知归为两种情形：模态完整学习与模态不完整学习。

#### 5.1.1 模态完整学习（Modality-Complete Learning）

模态完整学习假定在训练与推理两个阶段所有数据都具有相同模态。在这一情形下，智能体面向多模态感知的终身学习聚焦于如何感知来自多种模态的数据，以及如何在新任务中实现跨模态知识迁移。

一些研究 [79]–[82] 探索了模态无关模型（Modality-Agnostic Models），它们可以把任意模态当作输入来感知。Perceiver [79] 使用迭代注意力机制动态编码任意模态的数据，生成统一的高维表示。VATT [80] 采用共享的 Transformer 架构，通过多模态自监督学习任务从原始视频、音频与文本中有效学习跨模态相关性。Omnivore [81] 引入多模态特征聚合机制，用共享卷积层与自适应特征融合策略，实现图像、视频、深度图等不同视觉模态的统一表示。ModaVerse [82] 以 LLM 为核心构建高效的模态 Transformer 框架，实现跨模态的快速信息融合，提升多模态任务的处理效率。

另一方面，跨模态知识迁移（Cross-Modal Knowledge Transfer）指的是把在一种模态中习得的知识有效应用于改善涉及另一种模态的任务表现 [83], [84], [87], [89], [90], [112]。一些方法通过把相连的单模态特征送入线性层来实现跨模态知识迁移 [87], [89], [90]。在视觉—语言任务中，部分研究 [83], [84], [112] 专注于把视觉知识迁入语言模型。例如 Vokenization [83] 引入"视觉 token"，用上下文图像做文本到图像检索，把视觉信息嵌入语言模型的训练以增强语言理解；VidLanKD [84] 用对比学习在视频数据集上训练教师模型，并把抽取的视觉特征蒸馏进语言模型，提升其在与视频相关的文本任务上的表现。

此外，通过结合知识蒸馏 [85], [113] 与正则化方法，一些研究 [84], [86], [88], [102], [103] 利用教师模型在某一模态上的高性能能力，经由基于约束的映射把知识迁移给学生模型。例如 CTP [103] 采用一种融合兼容动量对比与拓扑保持技术的蒸馏策略，在视觉—语言持续预训练中取得旧任务知识与新任务知识之间的平衡，有效缓解灾难性遗忘。Mod-X [102] 用对比矩阵的非对角信息对齐与空间分布蒸馏，维持来自不同模态的旧数据域之间表示空间的对齐。

#### 5.1.2 模态不完整学习（Modality-Incomplete Learning）

模态不完整学习涉及的挑战是：终身学习过程中遇到不完整或缺失的模态信息时，智能体如何动态适应以有效学习与推断（见图 8）。借助 MoE [114] 模块，PathWeave [92] 提出新颖的"适配器中的适配器（Adapter in Adapter，AnA）"框架，实现单模态适配器与跨模态适配器的无缝整合，允许增量学习新的模态知识。类似地，DDAS [93] 能自动把落在训练数据分布内外的输入分别路由到 MoE 适配器与原始 CLIP 模型，从而实现高效的动态模态适配。

一些研究 [91], [94]–[96] 利用可获得的模态信息来预测缺失模态的表示。具体而言，SMIL [91] 提出自适应模态加权机制，通过多模态融合增强对严重缺失模态的鲁棒性。MMIN [94] 使用条件生成对抗网络为缺失模态生成想象特征，提升情感识别任务的表现。DiCMoR [95] 引入生成模型，最小化可得模态与真实特征分布之间的差异，从而实现准确的模态恢复。最新研究 [96] 把不同模态的多维特征投影到共享空间，并用伪监督指示模态预测的可靠性，使模型能泛化到未见过的模态组合。

另一些研究通过学习共享特征与模态专属特征来改进输入数据的表示 [97], [98]，这有助于在处理缺失模态时表现出更好的鲁棒性。类似地，Ma 等人 [99] 基于 Transformer 模型对缺失模态的敏感性，构建了经多任务学习优化的鲁棒 Transformer；他们还开发了一种算法，在不同数据集上自动搜索最优融合策略，以优化测试时的鲁棒性。

**图 8**。智能体感知多模态信息的对比：(a) 传统智能体需要跨模态数据做联合训练；(b) 终身学习智能体增量学习新模态信息，无需跨模态重训。

### 5.2 旧知识感知

**原文（摘译）**

```text
In the process of lifelong learning, the agent not only needs to leverage existing modality experiences to complete tasks involving
new modalities, but also must maintain the stability of old knowledge after receiving new information. In this section, we present a
classification of representative multimodal perception lifelong learning methods aimed at addressing the problem of catastrophic
forgetting.

5.2.1 Regularization-based Approach
The regularization-based Approach aims to mitigate the phenomenon of catastrophic forgetting by introducing regularization terms that
limit the changes in model parameters during the learning of new tasks. Based on the method of constraint application, the
Regularization-based Approach can be subdivided into two directions: weight Regularization and function Regularization.

Weight Regularization directly applies penalty terms to the model’s weights, restricting their changes when learning new tasks. For
example, TIR [100] and Model Tailor [101] utilize existing importance measurement methods like EWC [41] to calculate the importance of
parameters for old tasks, thereby applying penalties.

Function Regularization focuses on constraining the intermediate or final outputs of the model, ensuring that the model retains the
output features of old tasks while learning new tasks. Function Regularization often uses knowledge distillation strategies, where the
previously learned model serves as the teacher, and the model learning the new task serves as the student [86], [88], [102], [103]. For
example, the CTP [102] method achieves a balance between old and new task knowledge in visual-language continual pretraining through
momentum contrast and topology-preserving distillation strategies, effectively reducing catastrophic forgetting. Mod-X [88] aligns
non-diagonal information in the contrastive matrix and distills spatial distribution to maintain the alignment of the representation
space across modalities for old data domains.

5.2.2 Replay-based Approach
The Replay-based Approach is a method that alleviates catastrophic forgetting by preserving and reusing previously learned experiences.
In multimodal continual perception learning, depending on the specific content of the replay, the method can be divided into Experience
Replay and Generative Replay.

Due to storage space limitations, Experience Replay focuses on how to store more representative old training samples in a limited
memory space. Some studies [104], [105] randomly select multimodal samples for replay. TAM-CL [106] and KDR [107] combine experience
replay with knowledge distillation strategies to constrain distribution shifts, thus reducing catastrophic forgetting.

Generative Replay requires training an additional generative model to replay generated data [108]–[111], which effectively reduces storage
requirements. IncCLIP [108] enhances continuous visual-language pretraining by generating negative sample texts, thus improving the
model’s robustness when facing new tasks. SGP [109] uses scene graphs as prompts and integrates them with language models to enhance
continual learning in visual question answering tasks.

Existing studies also include projection-based and architecture-based methods. Projection-based methods map data from different
modalities (e.g., images, text, and audio) to a unified feature space [94], [96], [115]–[118], enabling the model to process information
from multiple modalities. The architecture-based approach is a strategy that supports lifelong learning by adjusting the model’s
structure. This approach divides the model into task-shared and task-specific components, ensuring relative isolation between tasks to
reduce the impact of learning new tasks on the retention of old knowledge [119].

In conclusion, old knowledge perception focuses on the agent’s ability to retain and perceive old knowledge as it continually receives
multimodal information during lifelong learning. By incorporating existing lifelong learning methods, the agent can significantly
mitigate the issue of catastrophic forgetting.
```

**译文**

在终身学习过程中，智能体不仅要利用既有模态经验去完成涉及新模态的任务，还必须在接收新信息之后维持旧知识的稳定性。本节给出一类旨在应对灾难性遗忘问题的代表性多模态感知终身学习方法的分类。

#### 5.2.1 基于正则化的方法

基于正则化的方法通过引入正则项，限制学习新任务时模型参数的变化，从而缓解灾难性遗忘。按施加约束的方式，该方法又可细分为两个方向：权重正则化与函数正则化。

权重正则化直接对模型权重施加惩罚项，限制其在学习新任务时的变化。例如 TIR [100] 与 Model Tailor [101] 利用 EWC [41] 之类的既有重要性度量方法计算参数对旧任务的重要性，据此施加惩罚。

函数正则化关注约束模型的中间输出或最终输出，确保模型在学习新任务的同时保留旧任务的输出特征。函数正则化常用知识蒸馏策略：先前学好的模型充当教师，学习新任务的模型充当学生 [86], [88], [102], [103]。例如 CTP [102] 通过动量对比与拓扑保持的蒸馏策略，在视觉—语言持续预训练中取得旧任务知识与新任务知识的平衡，有效降低灾难性遗忘。Mod-X [88] 对齐对比矩阵中的非对角信息并蒸馏空间分布，以维持旧数据域跨模态的表示空间对齐。

#### 5.2.2 基于重放的方法

基于重放的方法通过保留并复用先前学到的经验来缓解灾难性遗忘。在多模态持续感知学习中，按重放内容的不同，该方法可分为经验重放与生成式重放。

受存储空间限制，经验重放关注如何在有限记忆中存下更具代表性的旧训练样本。一些研究 [104], [105] 随机挑选多模态样本用于重放。TAM-CL [106] 与 KDR [107] 把经验重放与知识蒸馏策略结合，以约束分布漂移，从而降低灾难性遗忘。

生成式重放需要额外训练一个生成模型来重放生成的数据 [108]–[111]，这有效降低了存储需求。IncCLIP [108] 通过生成负样本文本增强持续的视觉—语言预训练，提升模型面对新任务时的鲁棒性。SGP [109] 把场景图作为提示并与语言模型整合，以增强视觉问答任务中的持续学习。

既有研究还包含基于投影与基于架构的方法。基于投影的方法把来自不同模态（如图像、文本、音频）的数据映射到统一特征空间 [94], [96], [115]–[118]，使模型能处理来自多种模态的信息。基于架构的策略则通过调整模型结构来支撑终身学习：它把模型划分为任务共享部分与任务专属部分，保证任务之间的相对隔离，以降低学习新任务对旧知识保留的影响 [119]。

总而言之，旧知识感知关注的是智能体在终身学习过程中持续接收多模态信息时，保留并感知旧知识的能力。通过引入既有的终身学习方法，智能体可以显著缓解灾难性遗忘问题。

**表 2**：终身智能体的多模态感知。"Focus"一列中：MA 表示处理模态无关输入，CKT 表示跨模态知识迁移，DA 表示对多模态的动态适配，MCF 表示缓解灾难性遗忘；"Modality"一列中 `!` 表示该方法涉及的模态。

| Method | Focus | Contribution | Code | Language | Vision | Audio | Video | Other |
|---|---|---|:---:|:---:|:---:|:---:|:---:|:---:|
| **New Knowledge Perception** | | | | | | | | |
| **Modality-Complete** | | | | | | | | |
| Perceiver [79] | MA | 利用非对称注意力机制处理多模态数据。 | ! | ! | ! | ! | ! | Link |
| VATT [80] | MA | 采用自监督多模态学习方法。 | ! | ! | ! | | | Link |
| Omnivore [81] | MA | 引入多模态特征聚合机制。 | ! | ! | ! | | | Link |
| ModaVerse [82] | MA | 构建用于快速多模态整合的模态转换框架。 | ! | ! | ! | ! | | Link |
| Vokenization [83] | CKT | 把视觉信息整合进语言模型的训练。 | ! | ! | | | | Link |
| VidLanKD [84] | CKT | 利用跨模态知识蒸馏实现跨模态知识迁移。 | ! | ! | | | | Link |
| Gupta et al. [85] | CKT | 把从一种模态学到的特征作为监督信号迁移到另一种模态。 | ! | ! | ! | | | Link |
| ZSCL [86] | CKT, MCF | 通过知识蒸馏匹配图文相似度分布。 | ! | ! | | | | Link |
| SoundSpaces [87] | CKT | 整合音频与视觉信息以促进三维环境中的导航。 | ! | ! | ! | | | Link |
| LMC [88] | CKT, MCF | 构建多模态知识图谱以增强模态之间的信息。 | ! | ! | ! | ! | | Link |
| EPIC-Fusion [89] | CKT | 利用视听时序绑定增强第一视角动作识别。 | ! | ! | ! | | | Link |
| Zhang et al. [90] | CKT | 结合视觉与听觉线索改进重复活动的计数。 | ! | ! | ! | | | Link |
| **Modality-Incomplete** | | | | | | | | |
| SMIL [91] | DA | 采用自适应模态加权机制增强鲁棒性。 | ! | ! | ! | | | Link |
| PathWeave [92] | DA, CKT | 引入新颖的"适配器中的适配器"框架实现模态对齐。 | ! | ! | ! | | | Link |
| DDAS [93] | DA, CKT | 通过路由处理分布内与分布外的模态数据。 | ! | ! | ! | | | Link |
| MMIN [94] | DA | 用条件生成对抗网络生成缺失模态的想象特征。 | ! | ! | ! | | | Link |
| DiCMoR [95] | DA | 用生成模型最小化特征差异以实现模态恢复。 | ! | ! | ! | | | Link |
| Zhang et al. [96] | DA | 通过投影与伪监督泛化到未见过的模态组合。 | ! | ! | ! | ! | ! | Link |
| ShaSpec [97] | DA | 用共享特征与专属特征表示处理缺失模态。 | ! | ! | ! | | | Link |
| MissModal [98] | DA | 引入约束以对齐缺失模态数据的表示。 | ! | ! | ! | | | Link |
| Ma et al. [99] | DA | 通过自动寻找最优数据融合策略提升鲁棒性。 | ! | ! | ! | | | - |
| **Old Knowledge Perception** | | | | | | | | |
| **Regularization** | | | | | | | | |
| TIR [100] | MCF | 依据新旧任务相似度自适应加权正则。 | ! | ! | | | | Link |
| Model Tailor [101] | MCF | 识别关键参数以进行组合正则。 | ! | ! | | | | - |
| Mod-X [102] | CKT, MCF | 在对比矩阵上蒸馏以保持模态间的空间分布。 | ! | ! | | | | - |
| CTP [103] | CKT, MCF | 用知识蒸馏维持图像与文本之间的相似度分布。 | ! | ! | | | | Link |
| **Replay** | | | | | | | | |
| Vqacl [104] | MCF | 随机重放过往任务样本以维持旧任务表现。 | ! | ! | | | | Link |
| SAMM [105] | CKT, MCF | 把随机选取的训练样本存入记忆缓冲区以避免遗忘。 | ! | ! | | | | Link |
| TAM-CL [106] | CKT, MCF | 结合知识蒸馏与重放，把旧任务的知识迁移过来。 | ! | ! | | | | Link |
| KDR [107] | MCF | 结合知识蒸馏重放旧任务模型输出的图文相似度矩阵。 | ! | ! | | | | - |
| IncCLIP [108] | CKT, MCF | 生成负样本文本重放并做多模态知识蒸馏。 | ! | ! | | | | - |
| SGP [109] | MCF | 通过随机采样的场景图关系重放过往知识。 | ! | ! | | | | Link |
| FGVIRs [110] | MCF | 存储旧知识以构造用于训练分类器的伪表示。 | ! | ! | | | | - |
| AID[38] [111] | MCF | 通过增强模型的表示能力保留旧知识。 | ! | ! | | | | - |

---

## 6 记忆设计：工作记忆

**原文（摘译）**

```text
Working Memory is primarily manifested as the short-term memory of the agent, encompassing elements such as prompts, workspace
memory, and context provided by users. Agents utilize these prompts or contextual inputs as their working memory to generate responses or
to proceed with planning and actions. Working memory serves as the operational memory of the agent, facilitating real-time interactions
and decision-making processes. In short, working memory is the active workspace of the agent, where immediate information is processed and
manipulated to produce responses or to guide subsequent actions. We discuss working memory from five main perspectives: prompt compression,
long context comprehension, role playing, self correction, and prompt optimization, as illustrated in Figure 9.
```

**译文**

工作记忆主要体现为智能体的短期记忆，包含提示、工作区记忆与用户提供的上下文等要素。智能体把这些提示或上下文输入当作工作记忆，用来生成响应，或继续进行规划与行动。工作记忆是智能体的"操作记忆"，支撑实时交互与决策过程。简言之，工作记忆是智能体的活动工作区：即时信息在这里被处理和加工，以产出响应或引导后续行动。我们从五个主要视角讨论工作记忆：提示压缩、长上下文理解、角色扮演、自我纠正与提示优化，如图 9 所示。

**图 9**。工作记忆的潜在技术。

### 6.1 提示压缩

**原文（摘译）**

```text
In terms of working memory, agents can include more contextual content within the limited length of prompts by compressing prompt words
that users input. This process not only increases the efficiency of information processing, but also allows agents to effectively avoid
catastrophic forgetting of historical information when integrating old prompts into new ones. In this way, agents can retain memories of
previous experiences while continuously learning new information, achieving the goal of lifelong learning. The techniques for prompt
compression are classified mainly into two categories: soft compression and hard compression.

Soft compression learns alternative forms of embeddings by optimizing a small number of soft prompt tokens to compress the original
prompts, preserving the abstract sentiment or key information. AutoCompressors [120] can process the prompts input to the model by
recursively generating summary vectors that are passed as soft prompts to all subsequent prompt segments. It is ingenious to fine-tune the
existing model structure by increasing the vocabulary and utilizing summary tokens and summary vectors to refine a large amount of prompt
information. Mu et al. [121] propose gisting to compress prompts into a smaller set of gist tokens by training the language model.
Considering that gist tokens are much shorter than the length of the original input prompts, these tokens can be cached and reused, thus
improving computational efficiency.

In contrast, hard compression focuses on directly compressing prompts by filtering out redundant or non-essential tokens based on various
scores computed by a pre-trained model. Selective Context [122] employs a mini-language model to compute the self-information values of
individual lexical units (e.g., sentences, phrases, or words) in a given prompt. By retaining only the higher self-information values,
Selective Context provides a more concise and efficient prompt representation for large language models. LLMLingua [123] argues that
Selective Context often ignores the intrinsic connection between compressed content and the synergy between LLMs and small language
models used for prompt compression. To solve the problem, LLMLingua utilizes a budget controller to dynamically assign different
compression rates to the components of the original prompt (e.g., demo samples and questions). At the same time, it adopts a coarse-grained
demonstration-level compression strategy and introduces a fine-grained Iterative Token-level Prompt Compression algorithm to further optimize
the prompt compression process. However, the problem with LLMLingua is that it ignores the questions posed by the user during the
compression process, which may lead to some irrelevant information being unnecessarily retained. To address this shortcoming, LongLLMLingua
[124] innovatively incorporates the consideration and processing of user questions in the compression process. The LongLLMLingua framework
introduces four new features, including question-aware coarse-grained and fine-grained compression, document reordering mechanism,
dynamic compression ratio, and subsequence recovery algorithm to improve the ability of the large language model to recognize key
information. In general, soft compression outputs compressed summary vectors or tokens, while hard compression outputs filtered text.
```

**译文**

就工作记忆而言，智能体可以通过压缩用户输入的提示词，在提示长度受限的情况下装入更多上下文内容。这一过程不仅提升了信息处理效率，也让智能体在把旧提示并入新提示时能有效避免历史信息的灾难性遗忘。这样一来，智能体既能保留过往经验的记忆，又能持续学习新信息，达到终身学习的目标。提示压缩技术主要分为两类：软压缩与硬压缩。

软压缩通过优化少量软提示 token 来学习替代性的嵌入表示，以压缩原始提示，同时保留其中的抽象情感或关键信息。AutoCompressors [120] 通过递归生成摘要向量来处理送入模型的提示，这些摘要向量随后续所有提示片段作为软提示传递。通过扩充词表、引入摘要 token 与摘要向量来精炼大量提示信息、微调既有模型结构，这一做法颇具巧思。Mu 等人 [121] 提出"要略（gisting）"，通过训练语言模型把提示压缩成更小的一组 gist token。由于 gist token 远短于原始输入提示，这些 token 可以被缓存复用，从而提升计算效率。

与此相对，硬压缩专注于依据预训练模型计算出的各种分数，直接过滤掉冗余或非必要的 token 来压缩提示。Selective Context [122] 用一个小型语言模型计算给定提示中各个词汇单元（如句子、短语或单词）的自信息值；只保留自信息值较高的部分，从而为大语言模型提供更简洁高效的提示表示。LLMLingua [123] 认为 Selective Context 往往忽视了被压缩内容之间的内在联系，以及大语言模型与用于提示压缩的小语言模型之间的协同。为解决该问题，LLMLingua 使用一个预算控制器，为原始提示的各个组成部分（如示例与问题）动态分配不同的压缩率；同时采用粗粒度的示例级压缩策略，并引入细粒度的迭代式 token 级提示压缩算法，以进一步优化压缩过程。不过 LLMLingua 的问题在于压缩过程中忽略了用户提出的问题，这可能导致某些无关信息被不必要地保留。为弥补这一短处，LongLLMLingua [124] 创新性地把用户问题的考量与处理纳入压缩过程。LongLLMLingua 框架引入四项新特性：问题感知的粗粒度与细粒度压缩、文档重排机制、动态压缩率以及子序列恢复算法，用以提升大语言模型识别关键信息的能力。总体而言，软压缩输出的是被压缩的摘要向量或 token，而硬压缩输出的是被过滤后的文本。

### 6.2 长上下文理解

**原文（摘译）**

```text
It is a common scenario that longer text inputs occur frequently in working memory. When processing long text inputs from working
memory, the agent not only improves its comprehension of the long text but also realizes the effect of continuously adapting to new text
in lifelong learning as it continuously processes the long text. There are two main approaches for long text processing, context
selection and context aggregation.

Context selection splits long text into multiple paragraphs and selects specific paragraphs based on predefined criteria. CogLTX [125]
proposes MemRecall for extracting key blocks. This process requires the input of strides to indicate how many new chunks are to be retained
at each step. MemRecall evaluates the relevance of each chunk based on the sequence of key chunks that have been currently selected and
queries by calculating a relevance score and then selects the chunk with the highest score. This process involves score calculation across
attention and after comparison, as well as review and decay after retaining a certain number of chunks. MCS [126] evaluates the importance
of sentences by ranking them with an extraction-based labeling module [127] and an attention-based module [128] to determine which sentences
should be included in the final summary.

Context aggregation is a technique for efficiently aggregating neighborhood or context information in neural networks. It enhances the
richness of feature representation by integrating feature information from different regions and the ability of the model to understand
local and global context. Container [129] is a generic building block for multi-head context aggregation. It is able to exploit the
long-distance interactions in the Transformer model while maintaining the inductive preference for local convolutional operations to achieve
faster convergence. Container combines static and dynamic affinity aggregation through learnable mixing coefficients, allowing it to handle
long textual information. Traditional Transformer-based pre-trained language models cannot be applied to long sequences due to their
quadratic complexity. To address this problem, SLED [130] handles long text comprehension tasks by segmenting the input into overlapping
chunks, encoding each chunk using a short text language model encoder, and fusing information between the chunks (fusion-in-decoder) using a
pre-trained decoder. PCW [131] decomposes long text into small chunks that can be processed by the LLM by splitting the long text into
multiple consecutive chunks (windows). Within each window, the attentional mechanism of LLMs is applied only to tokens within that window,
while positional embeddings are reused across windows, which maintains information about the sequence order and allows the model to process
long text beyond the limits of a single context window.
```

**译文**

更长的文本输入在工作记忆中频繁出现，是很常见的场景。处理来自工作记忆的长文本输入时，智能体不仅提升了自身对长文本的理解力，也借由持续处理长文本实现了终身学习中"持续适应新文本"的效果。长文本处理主要有两条路线：上下文选择与上下文聚合。

上下文选择把长文本切分为多个段落，并按预设标准挑选特定段落。CogLTX [125] 提出 MemRecall 来抽取关键块。该过程需要输入步长（stride）以指示每一步保留多少个新块。MemRecall 根据当前已选中的关键块序列与查询，通过计算相关性分数评估每个块的相关性，然后选出分数最高的块。这个过程既包含跨注意力的分数计算与事后比较，也包含在保留一定数量块之后的复查与衰减。MCS [126] 用一个基于抽取的标注模块 [127] 与一个基于注意力的模块 [128] 对句子排序，以评估句子的重要性，决定哪些句子应纳入最终摘要。

上下文聚合是在神经网络中高效聚合邻域或上下文信息的技术。它通过整合不同区域的特征信息、以及模型理解局部与全局上下文的能力，来增强特征表示的丰富性。Container [129] 是多头上下文聚合的通用构件：它能利用 Transformer 模型中的长程交互，同时保持对局部卷积运算的归纳偏置，以实现更快的收敛。Container 通过可学习的混合系数把静态与动态的亲和度聚合结合起来，从而能够处理长文本信息。传统的基于 Transformer 的预训练语言模型因其二次复杂度而无法用于长序列。为解决该问题，SLED [130] 把输入切分为相互重叠的块，用短文本语言模型编码器编码每个块，再用预训练解码器在块之间做信息融合（fusion-in-decoder）以处理长文本理解任务。PCW [131] 把长文本切分为多个连续块（窗口），分解成 LLM 可处理的小块；在每个窗口内，LLM 的注意力机制只作用于该窗口内的 token，而位置嵌入在窗口之间复用，从而保留序列顺序信息，使模型能够处理超出单个上下文窗口限制的长文本。

### 6.3 角色扮演

**原文（摘译）**

```text
In working memory, agents are designed to respond to user commands and assume specific roles within these directives. These roles are
not just functional; they also come with distinct personalities and character traits, enabling agents to exhibit richer and more
multidimensional communication with users. As agents play these roles, they continuously learn from each interaction, absorbing new
knowledge and adjusting their behaviors to provide more precise and personalized services. This ongoing learning and adaptation is the
core mechanism by which agents achieve lifelong learning. Considering the process of role-playing, there are two primary forms:
single-agent role-playing and multi-agent collaborative role-playing, as illustrated in Figure 10.

In role-playing with a single agent, the focus is on constructing an agent that can simulate a specific character [132], [133]. Attributes
of the character are first defined, including personality traits and backstory. Data related to the character is then collected, which may
include text, conversation history, and character-specific behavioral patterns. Next, a large language model is used to build the agent so
that it can generate language and behavior based on the definition of the character. Afterwards, the agent interacts with the user to
simulate the conversations and behaviors of the character. Finally, the performance of the agent is evaluated to ensure that its behavior
and language are consistent with the definition of the character.

Character-LLM [134] extracts scenes based on these personal experiences as memory flashbacks by collecting character-specific experiences with
the help of LLMs. These scenes are then expanded by the LLM agent into complete scenarios containing details of fabrication so that
Character-LLM can learn to form roles and emotions from detailed experiences.

Compared to previous role-playing models that only mimic through style, Character-LLM provides a deeper level of character understanding by
simulating the mental activities and physical behaviors of a character.

In role-playing with multiple agents, multiple agents work together. The user assigns specific roles and tasks to each agent to enable more
complex interactions. MetaGPT [135] uses an assembly line paradigm and encodes Standardized Operating Procedures into prompt sequences. It
introduces a metaprogramming approach to human workflows to efficiently decompose collaborative software engineering tasks into
sub-tasks to be performed by multiple agents. This ultimately enables agents with human domain expertise to validate results and minimize
errors. IBSEN [136] is a framework for generating controlled and interactive theater scripts through the collaboration of director agents and
actor agents. The director agent is responsible for writing the outline of the plot that the user would like to see, and directing the actor
agents to role-play according to the plot development. In a multi-agent cooperative text game with theory of mind inference tasks, Li et al.
[137] form a team of three embodied agents in the experiment. In each round, the three agents of the team interact with the environment in
turn, receive observations and perform actions through natural language. In addition, the implementation of multi-agent communication enables
the LLM-based agents to share text messages within the team. Magentic-One [138] employs a coordinator agent (orchestrator) working in concert
with four specialized agents. The orchestrator is responsible for task decomposition, planning, subtask assignment, progress tracking and
error correction. The other four specialized agents include webSurfer (web browser manipulation), filesurfer (local file handling), coder
(code writing and execution) and computerterminal (terminal access).
```

**译文**

在工作记忆中，智能体被设计为响应用户命令，并在这些指令中扮演特定角色。这些角色不只是功能性的，还带有鲜明的人格与角色特征，使智能体能与用户进行更丰富、更多维度的交流。当智能体扮演这些角色时，它从每一次交互中持续学习，吸收新知识并调整行为，以提供更精准、更个性化的服务。这种持续的学习与适应正是智能体实现终身学习的核心机制。就角色扮演的过程而言，主要有两种形式：单智能体角色扮演与多智能体协同角色扮演，如图 10 所示。

在单智能体角色扮演中，重点是构造一个能够模拟特定角色的智能体 [132], [133]。首先要定义角色的属性，包括人格特质与背景故事；随后收集与该角色相关的数据，可能包含文本、对话历史与角色专属的行为模式；接着用大语言模型构建智能体，使其能依据角色定义生成语言与行为；之后智能体与用户交互，模拟该角色的对话与行为；最后评估智能体的表现，确保其行为与语言符合角色定义。

Character-LLM [134] 借助大语言模型收集角色专属经验，把基于这些个人经验的场景作为记忆闪回抽取出来；这些场景再由 LLM 智能体扩展成包含虚构细节的完整情景，使 Character-LLM 能从细致经验中学习塑造角色与情绪。与以往仅靠风格模仿的角色扮演模型相比，Character-LLM 通过模拟角色的心理活动与身体行为，提供了更深层的角色理解。

在多智能体角色扮演中，多个智能体协同工作，由用户为每个智能体分派特定角色与任务以实现更复杂的交互。MetaGPT [135] 采用流水线范式，把标准作业流程编码进提示序列，引入一种面向人类工作流的元编程方法，高效地把协作式软件工程任务分解为多个智能体执行的子任务，最终让具备人类领域专长的智能体得以校验结果并把错误降到最低。IBSEN [136] 是一个通过导演智能体与演员智能体协作来生成受控且可交互的剧场剧本的框架：导演智能体负责写出用户想看的剧情大纲，并指挥演员智能体按剧情发展进行角色扮演。在一项带心智理论推断任务的多智能体协作文字游戏中，Li 等人 [137] 在实验里组建了一个由三个具身智能体组成的队伍；每一轮中三名队员轮流与环境交互，接收观测并以自然语言执行动作。此外，多智能体通信机制让基于 LLM 的智能体能在队内共享文本消息。Magentic-One [138] 采用一个协调者智能体（orchestrator）与四个专用智能体协同工作：协调者负责任务分解、规划、子任务分派、进度跟踪与错误纠正；四个专用智能体分别是 webSurfer（网页浏览器操作）、filesurfer（本地文件处理）、coder（代码编写与执行）与 computerterminal（终端访问）。

**图 10**。单智能体角色扮演与多智能体协同角色扮演之对比。

### 6.4 自我纠正

**原文（摘译）**

```text
In the working memory of the agent, the user inputs specific prompts to instruct the agent to review and evaluate its previous responses
to identify and correct any potential errors, enabling the self-correction function of the agent. This process optimizes the output of
the model by requiring the agent not only to identify errors, but also to rethink and provide a corrected answer. In this way, the agent
is able to continuously learn and improve from the prompts, enabling lifelong learning. The main strategies for self-correction include
the following: relying on feedback from the output of other models [139], assessing one’s own confidence level [140], and resorting to
external tools [141].

In terms of relying on feedback from the output of other models, N-CRITICS [139] utilizes several different generic LLMs as critics that
evaluate the output generated by the primary LLM model and provide feedback. It uses an iterative feedback mechanism and does not require
supervised training. The initial output is evaluated by a collection of critics and the collected criticisms are used to guide the primary
LLM model to iteratively correct its outputs until specific stopping conditions are met. With regard to assessing one’s own confidence
level, Li et al. [140] propose an If-or-Else prompting framework to guide LLMs in assessing their own confidence and facilitate intrinsic
self-corrections. Considering resorting to external tools, CRITIC [141] guides large language models to self-correct by interacting with
external tools. The core idea of this framework is to mimic human behavior in using external tools (e.g., a search engine for fact-checking or
a code interpreter for debugging) to verify and correct initial content.
```

**译文**

在智能体的工作记忆中，用户输入特定提示，指示智能体复查并评估自己此前的回答，识别并纠正潜在错误，从而实现智能体的自我纠正功能。这一过程要求智能体不仅要识别错误，还要重新思考并给出修正后的答案，从而优化模型输出。智能体由此得以从提示中持续学习与改进，实现终身学习。自我纠正的主要策略包括：依赖其他模型输出的反馈 [139]、评估自身置信水平 [140]、以及借助外部工具 [141]。

在依赖其他模型输出反馈这一方向上，N-CRITICS [139] 用若干不同的通用 LLM 充当评审者，评估主 LLM 生成的回答并给出反馈；它采用迭代式反馈机制，不需要有监督训练。初始输出由一组评审者评估，收集到的批评意见用于引导主 LLM 迭代修正输出，直至满足特定停止条件。在评估自身置信水平方面，Li 等人 [140] 提出"If-or-Else"提示框架，引导 LLM 评估自身置信度并促成内在的自我纠正。在借助外部工具方面，CRITIC [141] 引导大语言模型通过与外部工具交互来自我纠正；其核心思想是模仿人类使用外部工具的行为（例如用搜索引擎做事实核查，或用代码解释器做调试）来验证并修正初始内容。

### 6.5 提示优化

**原文（摘译）**

```text
In working memory, agents often need to process prompt words input by users, which can sometimes be too broad or vague, and even lead to
misunderstandings. To address this challenge and enhance the quality and accuracy of the response to these instructions, prompt
optimization technology is introduced to refine and clarify the commands of the user. Through this technology, agents can gain a deeper
understanding of user intentions and provide more precise and expected responses. In this process, agents continuously learn from each
interaction, gradually improving their comprehension and generation capabilities, achieving lifelong learning effects, and maintaining
adaptability and effectiveness in the ever-changing linguistic environment.

Research in this field primarily focuses on developing theoretical algorithms to systematically enhance the prompts of agents, which include
but are not limited to evolutionary algorithms [142] and Monte Carlo Tree Search algorithms [143].

EvoPrompt [142] draws on the idea of evolutionary algorithms to generate new prompt candidates using LLMs and improve the prompt population
based on the performance of the development set. Starting from an initial prompt population, EvoPrompt iteratively uses LLMs to generate new
prompts based on evolutionary operators and selects better prompts based on the performance of the development set. In each iteration,
EvoPrompt uses LLMs as evolutionary operators to generate new prompts based on several parent prompts selected from the current population.
Apart from evolutionary algorithms, Monte Carlo Tree Search algorithms also work for prompt optimization. The core of PromptAgent [143] lies
in its view of prompt optimization as a strategy planning problem and its use of the Monte Carlo Tree Search algorithm to strategically
navigate the expert-level prompt space. By simulating the human trial-and-error exploration process, PromptAgent is able to iteratively check
and optimize intermediate prompts by reflecting on model errors and generating constructive error feedback.
```

**译文**

在工作记忆中，智能体经常需要处理用户输入的提示词，这些提示词有时过于宽泛或含糊，甚至引发误解。为应对这一挑战、提升对这些指令的响应质量与准确性，引入了提示优化技术，用来精炼并澄清用户的命令。借助这一技术，智能体能更深入地理解用户意图，给出更精准、更符合预期的回答。在这一过程中，智能体从每次交互中持续学习，逐步改进其理解与生成能力，实现终身学习效果，并在不断变化的语言环境中保持适应性与有效性。

该领域的研究主要聚焦于开发理论算法以系统性地增强智能体的提示，包括但不限于进化算法 [142] 与蒙特卡洛树搜索算法 [143]。

EvoPrompt [142] 借鉴进化算法的思路，用 LLM 生成新的候选提示，并依据开发集表现改进提示种群。从一个初始提示种群出发，EvoPrompt 反复用 LLM 依据进化算子生成新提示，再依据开发集表现挑选更好的提示；每一轮迭代中，EvoPrompt 以 LLM 充当进化算子，基于当前种群中选出的若干父代提示生成新提示。除进化算法外，蒙特卡洛树搜索算法同样适用于提示优化。PromptAgent [143] 的核心在于把提示优化视为策略规划问题，并用蒙特卡洛树搜索算法在专家级提示空间中策略性地导航。通过模拟人类试错的探索过程，PromptAgent 能够通过反思模型错误并生成建设性的错误反馈，反复检查与优化中间提示。

### 6.6 小结

**原文（摘译）**

```text
Working memory is the short-term memory of the agent, including prompts, workspace memory, and user-provided context. Agents use this
information to generate responses or for planning and action. In order to include more textual content within a limited prompt length, the
agent compresses the prompt words that users input. This helps to improve the efficiency of information processing and avoids forgetting
historical information when integrating old prompts into new ones. In addition, the need for intelligent agents to process long text inputs
in working memory not only improves comprehension of long text, but also achieves the effect of adapting to new text while continuously
processing long text. In terms of role-playing, agents are designed to play specific roles in user commands, which have different
personalities and characteristics, enabling richer and multidimensional communication between the agent and the user. Considering self
correction, the agent reviews and evaluates previous responses in working memory based on specific prompts entered by the user, identifying
and correcting potential errors and realizing self-corrective functions. In order to improve the quality and accuracy of the response of the
agent to the commands of the user, a prompt optimization technique is introduced to refine and clarify the commands of the user. This helps
the agent to understand the intent of the user more deeply and provide more precise and expected responses.
```

**译文**

工作记忆是智能体的短期记忆，包含提示、工作区记忆与用户提供的上下文。智能体利用这些信息生成响应，或用于规划与行动。为了在受限的提示长度内容纳更多文本内容，智能体压缩用户输入的提示词，这既提升了信息处理效率，也避免了把旧提示并入新提示时的历史信息遗忘。此外，智能体在工作记忆中处理长文本输入的需要，不仅提升了其对长文本的理解，也实现了在持续处理长文本的同时适应新文本的效果。在角色扮演方面，智能体被设计为在用户命令中扮演具有不同人格与特征的具体角色，使智能体与用户之间能进行更丰富、更多维度的交流。在自我纠正方面，智能体依据用户输入的特定提示复查并评估工作记忆中的既有回答，识别并纠正潜在错误，实现自我纠正功能。为提升智能体对用户命令的响应质量与准确性，引入提示优化技术来精炼并澄清用户命令，帮助智能体更深入地理解用户意图，给出更精准、更符合预期的回答。

---

## 7 记忆设计：情景记忆

**原文（摘译）**

```text
Episodic memory is the repository of the agent for past experiences. It is the memory of specific events, encounters, and interactions
that the agent has been a part of. This form of memory is essential for learning from past interactions and for developing a historical
understanding that can inform future actions. It enables the agent to recall previous conversations, learn from past mistakes, and build
on successes, thereby improving its performance over time. Next, we will delve into the concept of episodic memory from the perspectives
of data replay and feature replay, continual reinforcement learning, and self experiences, as illustrated in Figure 11.
```

**译文**

情景记忆是智能体过往经验的存放处，是智能体参与过的具体事件、遭遇与交互的记忆。这种记忆形式对从过往交互中学习、对形成能指导未来行动的历史性理解都至关重要。它让智能体能够回忆此前的对话、从过往错误中学习、在既有成功之上继续构建，从而随时间提升表现。下面我们从数据重放与特征重放、持续强化学习、自我经验三个视角深入情景记忆的概念，如图 11 所示。

**图 11**。情景记忆的潜在技术。

### 7.1 数据重放与特征重放

**原文（摘译）**

```text
Replay is a method that reuses information from old tasks when training new tasks. It mainly utilizes samples from episodic memory and
replays these samples during the training of a new task to help the model not to forget the old task when facing a new task, thus
achieving the goal of lifelong learning.

Data replay mainly involves two types of replay techniques, experience replay and generative replay. Experience replay involves keeping
a small portion of old training samples in the model so that these samples can be replayed while training a new task as a way of
maintaining the memory of the old task. The key challenge with this approach is how to select and utilize these stored samples. Some
early work used fixed principles to select samples, such as Reservoir Sampling [144] which randomly retains a certain number of old
training samples from each training batch. On this basis, gradient-based or optimizable strategies are more feasible, such as selecting
samples by maximizing sample diversity [145]. To improve storage efficiency, some methods such as AQM [146] online continuously compress
the data and save the compressed data for replay. In addition, experience replay can be used in conjunction with knowledge distillation.
For example, iCaRL [147] and EEIL [148] can transfer knowledge between old and new tasks by performing knowledge distillation on old and
new training samples, which improves the ability of the model to generalize to old tasks.

Generative replay, also known as pseudo-rehearsal, is a technique where an extra generative model is trained to generate data for the purpose
of replay, which creates a correlation with the incremental updates of the generative model. For example, MeRGAN [149] enforces the
consistency of sampling between the old and new generative models through replay alignment. Besides, DGR [150] utilizes a cooperative dual
model architecture consisting of a deep generative model (generator) and a task solving model (solver). The generated data are coupled with
the associated responses from the previous task solver to represent the old tasks. In addition, other lifelong learning strategies can be
integrated into the work of alleviating catastrophic forgetting of generative models, such as weight regularization [151] and experience replay
[152].

Feature replay [153] is a strategy that focuses on preserving the distribution of features rather than the data itself, which offers
significant advantages in terms of efficiency and privacy. This approach is distinct from data-level replay in that it addresses the
challenge of representation shift, a phenomenon where the sequential updating of feature extractors leads to a loss of previously learned
features, akin to feature-level catastrophic forgetting. RER [154] takes a direct approach to estimate the shifts in representation, allowing
for the updating of preserved old features to align with new ones.
```

**译文**

重放是一种在训练新任务时复用旧任务信息的方法。它主要利用情景记忆中的样本，在训练新任务期间重放这些样本，帮助模型在面对新任务时不忘记旧任务，从而达成终身学习的目标。

数据重放主要涉及两类重放技术：经验重放与生成式重放。经验重放指在模型中保留一小部分旧训练样本，以便训练新任务时重放这些样本，维持对旧任务的记忆。这一做法的关键挑战在于如何挑选并利用这些被存储的样本。一些早期工作用固定原则挑选样本，例如蓄水池抽样（Reservoir Sampling）[144]，它从每个训练批次中随机保留一定数量的旧训练样本。在此基础上，基于梯度或可优化的策略更为可行，例如通过最大化样本多样性来挑选样本 [145]。为提升存储效率，一些方法如 AQM [146] 在线持续压缩数据并保存压缩后的数据用于重放。此外，经验重放可与知识蒸馏结合使用：例如 iCaRL [147] 与 EEIL [148] 通过在旧样本与新样本上做知识蒸馏来在旧任务与新任务之间迁移知识，提升模型对旧任务的泛化能力。

生成式重放又称伪排练，是一种额外训练生成模型来生成数据用于重放的技术，这会与生成模型的增量更新形成关联。例如 MeRGAN [149] 通过重放对齐来强制旧生成模型与新生成模型之间的采样一致性。DGR [150] 则采用协作式双模型架构，由一个深度生成模型（生成器）与一个任务求解模型（求解器）组成；生成的数据与前一任务求解器给出的关联回答耦合，用以表示旧任务。此外，其他终身学习策略也可以整合进来缓解生成模型的灾难性遗忘，如权重正则化 [151] 与经验重放 [152]。

特征重放 [153] 关注的是保留特征的分布而非数据本身，这在效率与隐私方面有明显优势。该方法不同于数据层面的重放：它针对的是表示漂移这一挑战——特征提取器的序列式更新导致先前学到的特征流失，类似于特征层面的灾难性遗忘。RER [154] 采取直接做法来估计表示漂移，使被保留的旧特征在更新后与新特征对齐。

### 7.2 持续强化学习

**原文（摘译）**

```text
The collected experiences in the data buffer are an important manifestation of episodic memory. We focus on the experience replay
technique commonly used in continual reinforcement learning for the reason that it allows agents to learn from early historical
memories, accelerate the learning process and break poor temporal correlations. The main idea of experience replay is to enhance the
stability of training and improve learning efficiency by repeatedly presenting experiences stored in the replay buffer. These experiences
are composed of tuples, with the tuple of each time step including a state, an action taken, the next state, and a reward. Experience
replay mitigates the problem of catastrophic forgetting by sampling from the buffer during training and storing observed samples in the
experience pool, ultimately achieving the goal of lifelong learning.

Lin [155] proposes the concept of Experience Replay in 1992, which significantly contributed to the development of many reinforcement
learning algorithms. Schaul et al. [156] propose Prioritized Experience Replay in 2015, where the frequency of replay is determined based
on the importance of the experiences (usually their magnitude of temporal differential error), as a way to allow agents to learn more
frequently those experiences that are most helpful for current strategy improvement. Based on PER, subsequent studies have made a variety
of improvements, as illustrated in Figure 12.

For example, Ramicic et al. [157] use state entropy as a prioritization criterion and Li et al. [158] propose and prioritize three
experience-based value measures.

In addition to prioritized replay, a variety of other replay strategies have emerged, such as DCRL [159], ReF-ER [160], AER [161] and CER
[162]. DCRL [159] proposes an importance criterion for samples in terms of difficulty and diversity of experience, where difficulty is
positively correlated with temporal differential error and diversity is correlated with the number of replaying times. ReF-ER, AER, and CER
rely on higher computational resources. Specifically, ReF-ER [160] penalizes policy updates via Kullback-Leibler divergence to accelerate
convergence. CER [162] analyzes competitive exploration by setting competition between a pair of agents. AER [161] selects experiences based
on the similarity between the states in past transitions and the current state of the agent, prioritizing to the similar transitions.
```

**译文**

数据缓冲区中收集到的经验是情景记忆的一项重要体现。我们聚焦于持续强化学习中常用的经验重放技术，因为它让智能体得以从早期历史记忆中学习、加速学习过程并打破不良的时间相关性。经验重放的主要思路是通过反复呈现重放缓冲区中存储的经验来增强训练的稳定性并提升学习效率。这些经验由元组构成，每个时间步的元组包括一个状态、所采取的动作、下一个状态与一个奖励。经验重放通过在训练期间从缓冲区采样、并把观测到的样本存入经验池来缓解灾难性遗忘问题，最终达成终身学习的目标。

Lin [155] 在 1992 年提出"经验重放"这一概念，对众多强化学习算法的发展作出了重要贡献。Schaul 等人 [156] 在 2015 年提出优先经验重放（Prioritized Experience Replay，PER），按经验的重要性（通常用其时序差误差的幅度衡量）决定重放频率，让智能体更频繁地学习那些对当前策略改进最有帮助的经验。基于 PER，后续研究又作出了各种改进，如图 12 所示。

例如 Ramicic 等人 [157] 用状态熵作为优先级判据；Li 等人 [158] 提出并优先使用三种基于经验的价值度量。

除优先重放之外，还涌现出其他多种重放策略，如 DCRL [159]、ReF-ER [160]、AER [161] 与 CER [162]。DCRL [159] 从经验难度与多样性两个角度提出样本重要性判据：难度与时序差误差正相关，多样性则与重放次数相关。ReF-ER、AER 与 CER 依赖更高的计算资源。具体而言，ReF-ER [160] 通过 KL 散度惩罚策略更新以加速收敛；CER [162] 通过在两个智能体之间设置竞争来分析竞争性探索；AER [161] 依据过往转移中的状态与智能体当前状态之间的相似度来挑选经验，优先处理相似的转移。

**图 12**。持续强化学习中的经验重放。

### 7.3 自我经验

**原文（摘译）**

```text
Episodic memory is an essential component of the long-term memory of the agent, enabling it to store and revisit experiences, including
the outcomes of those experiences, whether successful or not, and the feedback from the external environment regarding its actions.
These memories form the repository of self experiences, which the agent can leverage to retrieve relevant information and enhance its
decision-making processes and action plans. By doing so, the agent not only learns from past experiences but also anticipates and adapts to
future scenarios, achieving lifelong learning.

This capability makes the agent more agile and effective in complex and changing environments, continually learning and evolving from
interactions. When constructing the self experiences of LLM agents, we meticulously categorize the data types stored in the memory.
These data types primarily include four categories: triplets, databases, documents, and conversations, as illustrated in Table 3.

In terms of triplets, RET-LLM [163] proposes a generalized read and write memory module that stores knowledge in the form of triplets. It
is inspired by the Davidsonian semantics theory, which describes concepts as ⟨first argument, relation, second argument⟩ structures. The
memory module stores triplets and their vector representations. During retrieval, the query text is first searched for exact matches, and
if none are found, a fuzzy search is performed based on the vector representations.

In terms of databases, ChatDB [60] uses a database as a symbolic memory module to support abstract, scalable and precise manipulation of
historical information. It allows complex reasoning and querying of stored memories using SQL statements. In terms of documents, DelTA
[179] is designed to overcome the challenge of maintaining translation consistency and accuracy while processing an entire document. This
multi-level memory structure includes proper noun records, bilingual summary, long-term memory, and short-term memory. For instance,
long-term memory stores a wider range of contextual information and assists LLMs in retrieving the most relevant sentence pairs to the
current source sentence as a small sample learning demonstration.

Conversations are a vital form of information storage within episodic memory. When users engage in prolonged multi-turn conversations with
agents, these agents must be able to recall and reference previous exchanges to maintain the coherence and depth of the conversation. By
meticulously managing these conversations, agents can not only cite historical information in future responses but also learn from them,
optimizing their reaction patterns to better meet user needs. This mechanism of reviewing and learning from historical conversations is
central to agents achieving lifelong learning and continuously improving their conversational skills, enabling them to progress with each
interaction, ultimately achieving more natural and precise conversation outcomes. MemoChat [57] allows agents to dynamically retrieve and
utilize past conversational information in long conversations through the construction and use of dynamic memory banks. In this way, this
information is utilized to maintain the consistency of the conversation. Inspired by ReAct [194], RAISE [186] enhances the capabilities of
conversational agents by incorporating scratchpad, which is similar to short-term memory and processes the information about recent
interactions. It provides a flexible way to augment the capabilities of conversational AI, and allows humans to customize and control the
behavior of the conversational AI system.
```

**译文**

情景记忆是智能体长期记忆的重要组成部分，使智能体能够存储并重访经历，包括这些经历的结果（无论成功与否），以及外部环境对其行动给出的反馈。这些记忆构成自我经验的存放库，智能体可以利用它检索相关信息、增强决策过程与行动方案。借此，智能体不仅从过往经验中学习，还能预判并适应未来场景，实现终身学习。

这一能力让智能体在复杂多变的环境中更敏捷、更有效，从交互中持续学习与演化。在构造 LLM 智能体的自我经验时，我们细致地把记忆中所存的数据类型加以归类，主要包括四类：三元组、数据库、文档与对话，如表 3 所示。

在三元组方面，RET-LLM [163] 提出一个通用的读写记忆模块，以三元组形式存储知识。其灵感来自戴维森语义学（Davidsonian semantics）理论，该理论把概念描述为 ⟨首个论元, 关系, 第二个论元⟩ 的结构。该记忆模块存储三元组及其向量表示；检索时先对查询文本做精确匹配，若未命中则基于向量表示做模糊搜索。

在数据库方面，ChatDB [60] 把数据库用作符号记忆模块，支持对历史信息的抽象、可扩展且精确的操作，允许用 SQL 语句对已存记忆进行复杂推理与查询。在文档方面，DelTA [179] 旨在克服处理整篇文档时维持翻译一致性与准确性的挑战；这一多层级记忆结构包含专有名词记录、双语摘要、长期记忆与短期记忆。例如长期记忆存储更广范围的上下文信息，并帮助 LLM 检索与当前源句最相关的句对，作为小样本学习演示。

对话是情景记忆中一种至关重要的信息存储形式。当用户与智能体进行长时间的多轮对话时，智能体必须能够回忆并引用此前的交流，以维持对话的连贯性与深度。通过细致管理这些对话，智能体不仅能在后续回答中引用历史信息，还能从中学到东西，优化其反应模式以更好满足用户需求。这种回顾并从历史对话中学习的机制，是智能体实现终身学习、持续提升对话技能的核心，使其在每次交互中都取得进步，最终达成更自然、更精准的对话结果。MemoChat [57] 通过构建并使用动态记忆库，让智能体能在长对话中动态检索并利用过往对话信息，从而维持对话一致性。受 ReAct [194] 启发，RAISE [186] 引入类似短期记忆的 scratchpad 来处理近期交互信息，提升对话智能体的能力；它为增强对话式 AI 提供了灵活途径，并允许人类定制与控制对话 AI 系统的行为。

**表 3**：LLM 智能体记忆模块中所存数据类型的归类。

| Data Type | Method |
|---|---|
| Triplets | RET-LLM [163], GEM [164], DiCGRL [165], LKGE [166], SSRM [167], EARL [168], FastKGE [169] |
| Databases | ChatDB [60], LangChain [170], LlamaIndex [171], PrivateGPT [172], BINDER [173], SQL-PALM [174], P2SQL [175], LECSP [176], On et al. [177], DB-GPT [178] |
| Documents | DelTA [179], DSI++ [180], IncDSI [181], PromptDSI [182], CorpusBrain [183], CorpusBrain++ [184], CLEVER [88], LangChain [170], LlamaIndex [171], D-BOT [185] |
| Conversations | MemoChat [57], RAISE [186], CHATS [187], AutoGen [188], PPDPP [189], MindDial [190], PLATO-LTM [191], Memory Sandbox [192], Bae et al. [193] |

### 7.4 小结

**原文（摘译）**

```text
Working memory serves as the operational memory and the active workspace of the agent, facilitating real-time interactions. Compared to
working memory, episodic memory is a repository where agents store past experiences, including memories of specific events, encounters,
and interactions. Data Replay and Feature Replay trains new tasks by reusing data or feature distributions from old tasks. Continual
Reinforcement Learning accelerates the learning process and breaks bad temporal associations by allowing the agent to learn from early
historical memories through experiences collected in a data buffer. The agent utilizes the results of the experience and the feedback from
the external environment on its actions to constitute a self experience repository in which relevant information is eventually retrieved
to enhance the decision-making process and action plan.
```

**译文**

工作记忆充当智能体的操作记忆与活动工作区，支撑实时交互；相较之下，情景记忆是智能体存放过往经验的仓库，包含对具体事件、遭遇与交互的记忆。数据重放与特征重放通过复用旧任务的数据或特征分布来训练新任务。持续强化学习让智能体借助数据缓冲区中收集的经验从早期历史记忆中学习，从而加速学习过程并打破不良的时间关联。智能体利用经验的结果以及外部环境对其行动的反馈，构成自我经验仓库，并从中检索相关信息以增强决策过程与行动方案。

---
