# 基于大语言模型的智能体的终身学习：一份路线图 — 全文中文翻译（第 3/4 卷）

> **译者按**: 本卷承接第 2/4 卷。底本仍是本地存档的 `lifelong-learning-llm-agents-2501.07278.pdf`（1,587,337 字节，46 页，首页水印 `arXiv:2501.07278v2 [cs.AI] 11 Jan 2026`）。「原文（摘译）」按 PDF 原文重新抽取，「译文」为本次规范翻译中逐节核对 PDF 后写定的中文，早期稿 `lifelong-learning-llm-agents-2501.07278_中文翻译.md` 与 `lifelong-learning-llm-agents-2501.07278_全文翻译.md` 的内容已并入本规范译稿。**本卷为第 3/4 卷，含 §8–§10；第 4/4 卷 含 §11–§16 与参考文献**
>
> 完整译者按（含早期稿与 PDF 不符之处清单、公式与表格的核对方式）见第 1/4 卷。

- **ArXiv**: 2501.07278v2 [cs.AI]
- **作者**: Junhao Zheng\*, Chengming Shi\*, Xidi Cai\*, Qiuke Li\*, Duzhen Zhang, Chenxing Li, Dong Yu, Qianli Ma
- **机构**: 华南理工大学（School of Computer Science and Engineering, South China University of Technology）· MBZUAI（Mohamed bin Zayed University of Artificial Intelligence）· 腾讯 AI Lab（Tencent AI Lab）
- **发表**: 2026-01-11（arXiv v2；PDF 未标注同行评审状态）
- **PDF**: 1,587,337 字节 · 46 页

---

## 8 记忆设计：语义记忆

**原文（摘译）**

```text
In llm-based agents, semantic memory serves as an external memory mechanism, playing a critical role in storing and updating world
knowledge. Semantic memory not only assists agents in retrieving known information but also enables lifelong learning by progressively
integrating new knowledge. In this section, we focus on the implementation of semantic memory for lifelong learning in continual
knowledge graph learning and continual document learning, as illustrated in Figure 13.
```

**译文**

在基于 LLM 的智能体中，语义记忆充当一种外部记忆机制，在存储与更新世界知识方面起关键作用。语义记忆不仅帮助智能体检索已知信息，还通过逐步整合新知识来促成终身学习。本节聚焦于以持续知识图谱学习与持续文档学习两种方式实现面向终身学习的语义记忆，如图 13 所示。

**图 13**。语义记忆的潜在技术。

### 8.1 持续知识图谱学习

**原文（摘译）**

```text
Knowledge graph embedding (KGE) [195] is a technique that maps entities and relations within a knowledge graph into a low-dimensional
vector space, which is essential for various downstream applications. However, with the rapid growth of knowledge, traditional static KGE
methods [196]–[198] typically require retaining the entire knowledge graph when new knowledge emerges, leading to significant training
costs. To address this challenge, the task of continual knowledge graph embedding (CKGE) has emerged. CKGE leverages incremental
learning to optimize the updating process of knowledge graphs, aiming to efficiently learn new knowledge [169] while preserving existing
knowledge [164], [166], [199]. Current CKGE methods can be broadly categorized into three main types:

8.1.1 Replay-based Approach
Replay-based Approach [164], [165], [200] mitigates catastrophic forgetting by storing portions of previous graph states or information and
integrating them with the current graph state to guide new embedding learning. For example, GEM [164] introduces a memory mechanism that
alleviates catastrophic forgetting by replaying gradient information from old tasks. Similarly, DiCGRL [165] is a decoupled continual
graph representation learning framework. It decouples relational triplets in the graph into multiple independent components based on their
semantic aspects and learns decoupled graph embeddings using knowledge graph embedding and network embedding methods. These embeddings
are stored and replayed as needed. This framework enables the selective updating of relevant old relational triplets when new ones arrive,
focusing only on the corresponding components of their graph embeddings. This not only improves the adaptability of the model to new tasks
but also enhances its ability to transfer knowledge across different tasks.

8.1.2 Regularization-based Approach
Regularization-based Approach [166], [167] effectively mitigates catastrophic forgetting by introducing penalty terms. For instance, LKGE
[166] addresses the continually expanding knowledge graph by incorporating a regularization term that constrains the distance between new
and old embeddings. This ensures that existing knowledge is preserved when new knowledge is added, facilitating efficient knowledge
transfer and integration. Similarly, SSRM [167] incorporates a structural shift mitigation term into the loss function, minimizing the
distance between vertex representations in previous and current graph structures. This helps identify a latent space that minimizes the
impact of structural shifts, thereby reducing catastrophic forgetting.

8.1.3 Architecture-based Approach
Architecture-based Approach adapts architectural properties to accommodate new information effectively. For example, EARL [168] is an
entity-agnostic representation learning framework that supports transfer learning across different knowledge graphs. By reducing
dependency on specific entities, it enhances the adaptability and parameter efficiency of the model. Some studies [169] leverage the LoRA
[201] low-rank adaptation strategy to achieve continual learning. For instance, FastKGE [169] isolates new knowledge based on the
fine-grained influence between old and new knowledge graphs, assigning it to specific layers to mitigate catastrophic forgetting. To
accelerate fine-tuning, FastKGE incorporates an incremental low-rank adapter (IncLoRA) mechanism, embedding specific layers into
incremental low-rank adapters with fewer training parameters, significantly improving training efficiency.
```

**译文**

知识图谱嵌入（knowledge graph embedding，KGE）[195] 是一种把知识图谱中的实体与关系映射到低维向量空间的技术，对各类下游应用至关重要。然而随着知识快速增长，传统的静态 KGE 方法 [196]–[198] 通常需要在新知识出现时保留整张知识图谱，导致训练成本高昂。为应对这一挑战，持续知识图谱嵌入（continual knowledge graph embedding，CKGE）这一任务应运而生。CKGE 利用增量学习优化知识图谱的更新过程，目标是在高效学习新知识 [169] 的同时保留既有知识 [164], [166], [199]。当前 CKGE 方法大致可分为三大类：

#### 8.1.1 基于重放的方法

基于重放的方法 [164], [165], [200] 通过存储此前图状态或信息的片段，并将其与当前图状态整合来引导新的嵌入学习，从而缓解灾难性遗忘。例如 GEM [164] 引入一种记忆机制，通过重放旧任务的梯度信息来缓解灾难性遗忘。类似地，DiCGRL [165] 是一个解耦式持续图表示学习框架：它按语义方面把图中的关系三元组解耦为多个相互独立的成分，并用知识图谱嵌入与网络嵌入方法学习解耦的图嵌入；这些嵌入按需存储与重放。该框架使得新三元组到来时可以只选择性更新相关的旧关系三元组，只聚焦于其图嵌入中对应的成分。这不仅提升了模型对新任务的适应性，也增强了它跨任务迁移知识的能力。

#### 8.1.2 基于正则化的方法

基于正则化的方法 [166], [167] 通过引入惩罚项有效缓解灾难性遗忘。例如 LKGE [166] 应对持续扩张的知识图谱，引入一个约束新旧嵌入距离的正则项，从而在加入新知识时确保既有知识被保全，促进高效的知识迁移与整合。类似地，SSRM [167] 把结构漂移缓解项引入损失函数，最小化前后图结构中顶点表示之间的距离，帮助找到能最小化结构漂移影响的隐空间，从而降低灾难性遗忘。

#### 8.1.3 基于架构的方法

基于架构的方法通过调整架构属性来有效容纳新信息。例如 EARL [168] 是一个实体无关的表示学习框架，支持跨不同知识图谱的迁移学习；通过降低对特定实体的依赖，它提升了模型的适应性与参数效率。一些研究 [169] 利用 LoRA [201] 低秩适配策略实现持续学习：例如 FastKGE [169] 依据新旧知识图谱之间的细粒度影响隔离新知识，把它分配到特定层以缓解灾难性遗忘；为加速微调，FastKGE 引入增量低秩适配器（IncLoRA）机制，把特定层嵌入训练参数更少的增量低秩适配器中，显著提升训练效率。

### 8.2 持续文档学习

**原文（摘译）**

```text
LLM-based agents can use information retrieval (IR) systems to map user queries to relevant documents. Previous research [202] primarily
focused on generation-based retrieval from static document corpora. However, in practice, the documents available for retrieval are
constantly updated and expanded, especially in dynamic sources like news, scientific literature, and other rapidly changing information
domains. This fast-paced evolution of documents presents significant challenges for retrieval systems. Therefore, in recent years, more
research has focused on how to quickly and efficiently integrate new information into dynamic corpora, particularly in the field of
information retrieval. For example, some studies [180]–[182] enhance the capability of document updates in dynamic corpora based on the
DSI [203] method. DSI++ [180] introduces a Transformer-parameterized memory mechanism, designing a dynamic update strategy that allows
the model to optimize its internal representations when new documents arrive, thus achieving efficient retrieval adaptation. IncDSI [181]
employs a modular indexing update strategy, leveraging previously constructed index data to support the rapid insertion of new documents,
significantly reducing computational resource demands and ensuring real-time retrieval efficiency. PromptDSI [182] adopts a prompt-based
rehearsal-free incremental learning approach, emphasizing the use of a prompt mechanism to guide the model in retaining memory of old
documents during the update process, thus eliminating the need for rehearsal samples.

For Specific Tasks, CorpusBrain++ [184] introduces a new benchmark dataset, KILT++, based on the original KILT dataset for evaluation. It
employs a backbone-adapter architecture, which maintains the base retrieval capabilities while introducing task-specific adapters for
incremental learning of downstream tasks. This approach effectively mitigates catastrophic forgetting and addresses the limitations of
CorpusBrain [183], which only focused on static document collections. Similarly, in the context of continual learning for generative
retrieval, CLEVER [88] employs Incremental Product Quantization to cost-effectively encode new documents. It incorporates a
memory-augmented learning mechanism that allows the model to effectively memorize new documents without forgetting previously acquired
knowledge, enabling efficient retrieval of both old and new documents.

In the context of RAG applications, incremental updates of knowledge documents are essential to ensure timely synchronization of
domain-specific knowledge. Current research primarily adopts two strategies (see Figure 14) for incremental updates: document-level and
chunk-level updates. Document-level updates involve comprehensive parsing and vectorization of newly added or updated documents.
Chunk-level updates focus on identifying newly added, modified, deleted, or unchanged knowledge chunks within documents. These updates
rely on ”fingerprinting” techniques, which use persistence and caching mechanisms to compare fingerprints and identify content that
requires processing. Corresponding insertions or deletions are then performed. During this process, frameworks such as LangChain [170]
utilize index APIs to skip unchanged knowledge chunks, preventing redundant entries in vector databases. Similarly, LlamaIndex [171] provides
a data ingestion pipeline that supports incremental knowledge updates, specifying document storage and management strategies. Incremental
knowledge updates are critical for enterprise-level RAG applications, enabling rapid adaptation to knowledge changes while reducing
operational costs.
```

**译文**

基于 LLM 的智能体可以用信息检索（information retrieval，IR）系统把用户查询映射到相关文档。既有研究 [202] 主要关注从静态文档语料做基于生成的检索。然而在实践中，可供检索的文档在不断更新与扩充，尤其是在新闻、科学文献等快速变化的信息领域。文档的这种快速演化给检索系统带来重大挑战。因此近年来，更多研究关注如何快速高效地把新信息整合进动态语料，尤其在信息检索领域。例如一些研究 [180]–[182] 基于 DSI [203] 方法增强动态语料中的文档更新能力：DSI++ [180] 引入以 Transformer 参数化的记忆机制，设计一种动态更新策略，让模型在新文档到来时优化其内部表示，从而实现高效的检索适配；IncDSI [181] 采用模块化的索引更新策略，借助此前构建的索引数据支持新文档的快速插入，显著降低计算资源需求并保证实时检索效率；PromptDSI [182] 采用基于提示的无排练增量学习方法，强调用提示机制引导模型在更新过程中保留对旧文档的记忆，从而免去排练样本。

在特定任务方面，CorpusBrain++ [184] 在原始 KILT 数据集基础上推出新的基准数据集 KILT++ 用于评估。它采用骨干—适配器（backbone-adapter）架构，在保持基础检索能力的同时引入任务专属适配器，用于下游任务的增量学习；这一做法有效缓解灾难性遗忘，也弥补了 CorpusBrain [183] 只关注静态文档集合的局限。类似地，在生成式检索的持续学习语境下，CLEVER [88] 用增量乘积量化（Incremental Product Quantization）以低成本编码新文档，并引入记忆增强的学习机制，使模型能有效记住新文档而不遗忘此前获得的知识，从而高效检索新旧文档。

在 RAG 应用场景中，知识文档的增量更新对保证领域专属知识的及时同步至关重要。当前研究主要采用两种增量更新策略（见图 14）：文档级更新与块级更新。文档级更新涉及对新加入或被更新的文档做完整解析与向量化。块级更新则关注在文档内部识别新增、修改、删除或未变的知识块。这些更新依赖"指纹（fingerprinting）"技术，用持久化与缓存机制比较指纹、识别需要处理的内容，随后执行相应的插入或删除。在这一过程中，LangChain [170] 等框架利用索引 API 跳过未变的知识块，避免向量数据库中出现冗余条目；LlamaIndex [171] 则提供支持增量知识更新的数据摄取流水线，规定文档的存储与管理策略。增量知识更新对企业级 RAG 应用至关重要，它让系统既能快速适配知识变化，又能降低运维成本。

**图 14**。RAG 应用中的持续文档学习：(a) 文档级更新策略；(b) 块级更新策略。

---

## 9 记忆设计：参数化记忆

**原文（摘译）**

```text
Parametric Memory, embedded within the fabric of LLMs, is the most intangible of the three. It is the collective knowledge encoded in
the internal parameters of the model, shaped by the data the model was trained on and the fine-tuning processes it undergoes. This
memory is not explicitly accessible or retrievable like the other two, which allows the model to understand and generate human-like
text, to make inferences, and to adapt to new contexts based on its accumulated knowledge. We will develop our analysis from three
perspectives: continual instruction tuning, continual knowledge editing and continual alignment, as illustrated in Figure 15.
```

**译文**

参数化记忆嵌在 LLM 的肌理之中，是三者中最难捉摸的一种。它是编码在模型内部参数中的集体知识，由模型所训练的数据以及所经历的微调过程共同塑造。这种记忆不像另外两种那样可以被显式访问或检索；正是这一点使模型得以理解并生成类人文本、进行推断，并基于累积的知识适应新语境。我们将从三个视角展开分析：持续指令微调、持续知识编辑与持续对齐，如图 15 所示。

**图 15**。参数化记忆的潜在技术。

### 9.1 持续指令微调

**原文（摘译）**

```text
During continual instruction tuning, the agent updates its parametric memory by continuously utilizing the instruction dataset to
adjust the internal parameters of the model. This tuning is not simply a one-time modification, but a continuous process that allows the
agent to continuously optimize its knowledge base as it receives new instructions. In this way, the agent is able to not only retain and
utilize past experiences, but also seamlessly integrate newly learned information, avoiding the loss of old knowledge due to new
learning, i.e., catastrophic forgetting. This mechanism of continuous learning and memory updating is the key for agents to achieve
lifelong learning.

Continual instruction tuning enhances the performance of large language models in specific scenarios or domains by fine-tuning their
parameters with datasets from those areas. The capabilities that the model significantly enhances through this fine-tuning fall into two
main categories: specific capabilities and general capabilities.
```

**译文**

在持续指令微调过程中，智能体通过持续利用指令数据集调整模型内部参数，更新其参数化记忆。这种微调并非一次性修改，而是一个持续过程，让智能体在接收新指令时不断优化自己的知识库。借此，智能体不仅能保留并利用过往经验，还能无缝整合新学到的信息，避免因新学习而导致旧知识丢失，即灾难性遗忘。这种持续学习与记忆更新的机制，正是智能体实现终身学习的关键。

持续指令微调用特定领域的数据集微调参数，以提升大语言模型在特定场景或领域中的表现。模型通过这类微调显著增强的能力可归为两大类：专属能力与通用能力。

#### 9.1.1 专属能力

**原文（摘译）**

```text
In terms of specific capabilities, the model is fine-tuned by using datasets that contain domain-specific data, thereby enhancing its
capabilities in those domains, such as the ability to utilize specialized tools [59], [204] and the ability to derive solutions to
mathematical problems [205], [206]. Some studies focus on specific agent capabilities. In terms of the tool-using capabilities of the
agents, ToolLLM [204] serves as a general tool-use framework that provides functions such as data construction, model training, and
evaluation. Through the three processes of API collection, instruction generation, and solution path annotation, Qin et al. [204] construct
an instruction-tuning dataset named ToolBench for tool use with the use of ChatGPT. ToolLLaMA is gained by fine-tuning LLaMA on ToolBench,
which shows great ability to handle a wide variety of tool instructions and demonstrates strong generalization to previously unseen APIs. By
referring to a few human-written examples of how to use APIs provided by humans, Schick et al. [59] use language models to identify and call
potential APIs, thereby annotating a vast language modeling dataset. Subsequently, they used self-supervised loss to identify which API
calls truly assist the model in predicting subsequent tokens. Building on this, they finetune the language model on the API call methods
that the model deems practical and then obtain Toolformer, which enables the language model not only to master the operation of various
tools but also to independently decide when and how to use specific tools. In terms of the mathematical capabilities of the agents, Xu et
al. [206] propose a self-critique pipeline that evaluates the mathematical output of a Math-Critique model by deriving it from the LLM
itself, allowing the model to learn from AI-generated feedback specific to the mathematical content. Its self-evolution includes rejection
fine-tuning and direct preference optimization, which focus on the accuracy and consistency of the model in mathematical answers and
learning from correct and incorrect answer pairs, respectively. RFT [205] is proposed by Yuan et al. to expand data samples and improve
model performance. RFT sample and select correct reasoning paths as augmented dataset by applying rejection sampling on supervised
fine-tuning models. Yuan et al. use these augmented datasets to fine-tune base LLMs, which achieves better performances on tasks of
mathematical reasoning compared to supervised fine-tuning.

Except for training on datasets that contain domain-specific data, several studies analyze agents trained on particular agent tasks.
For instance, Zeng et al. [207] construct AgentInstruct, a fine-tuned dataset containing high-quality interaction traces covering six
real-world agent tasks (e.g., ALFWorld, WebShop, etc.). AgentTuning employs a hybrid training strategy that combines the AgentInstruct
with instruction data from the generic domain to improve the model’s performance on specific tasks while maintaining its generic
capabilities. LUMOS [208], an unified and learnable language agent framework for training open-source LLM-based agents, consists of a
planning module, a grounding module, and an execution module, which is widely applicable to a wide range of sophisticated interaction
tasks and effective cross-task generalization. Yin et al. [208] propose two interaction formulations for implementing the language agents,
LUMOS-OnePass and LUMOS-Iterative, with the purpose of resolving tasks through the agent modules. Additionally, they propose an annotation
conversion method and construct multi-task multi-domain agent training annotations for agent fine-tuning, including question answering,
mathematics, coding, web browsing, multimodal reasoning, text games, etc. By training on these annotations, LUMOS demonstrate improved or
comparable performance with GPT-based or larger open-source agents in different kinds of complicated interaction tasks.
```

**译文**

在专属能力方面，模型用含领域专属数据的数据集微调，从而增强其在该领域的能力，例如使用专门工具的能力 [59], [204] 与推导数学问题解答的能力 [205], [206]。一些研究专门关注智能体的某项专属能力。在智能体的工具使用能力方面，ToolLLM [204] 是一个通用的工具使用框架，提供数据构建、模型训练与评估等功能。Qin 等人 [204] 通过 API 收集、指令生成与解答路径标注三个流程，借助 ChatGPT 构建了名为 ToolBench 的工具使用指令微调数据集；ToolLLaMA 由 LLaMA 在 ToolBench 上微调得到，在处理多种多样的工具指令上表现出很强能力，并对此前未见过的 API 展现出强泛化能力。Schick 等人 [59] 参照少量人类撰写的 API 使用示例，用语言模型识别并调用潜在 API，从而标注出一个庞大的语言建模数据集；随后他们用自监督损失识别哪些 API 调用真正有助于模型预测后续 token。在此基础上，他们在模型认为切实可行的 API 调用方式上微调语言模型，得到 Toolformer——它让语言模型不仅掌握各种工具的操作，还能自主决定何时以及如何使用特定工具。在智能体的数学能力方面，Xu 等人 [206] 提出一条自我批判流水线，用 LLM 自身导出的反馈来评估 Math-Critique 模型的数学输出，使模型得以从针对数学内容的 AI 生成反馈中学习；其自我演化包含拒绝采样微调与直接偏好优化，分别关注模型数学答案的准确性与一致性，以及从正确与错误答案对中学习。RFT [205] 由 Yuan 等人提出，用于扩充数据样本并提升模型性能：在监督微调模型上应用拒绝采样，采样并挑选正确的推理路径作为增广数据集，再用这些增广数据集微调基础 LLM，在数学推理任务上取得优于监督微调的表现。

除在含领域专属数据的数据集上训练之外，还有若干研究分析在特定智能体任务上训练的智能体。例如 Zeng 等人 [207] 构建了 AgentInstruct——一个微调数据集，包含覆盖六个真实智能体任务（如 ALFWorld、WebShop 等）的高质量交互轨迹。AgentTuning 采用混合训练策略，把 AgentInstruct 与通用领域的指令数据结合，在提升模型在特定任务上表现的同时保持其通用能力。LUMOS [208] 是用于训练开源 LLM 智能体的统一且可学习的语言智能体框架，由规划模块、锚定模块与执行模块组成，适用范围广，涵盖多种复杂交互任务并具备有效的跨任务泛化。Yin 等人 [208] 提出实现语言智能体的两种交互形式——LUMOS-OnePass 与 LUMOS-Iterative，目的是通过智能体模块解决任务。此外他们还提出一种标注转换方法，构建了用于智能体微调的多任务多领域训练标注，涵盖问答、数学、代码、网页浏览、多模态推理、文字游戏等。通过在这些标注上训练，LUMOS 在各类复杂交互任务上展现出与基于 GPT 或更大规模开源智能体相当或更优的表现。

#### 9.1.2 通用能力

**原文（摘译）**

```text
In terms of general capabilities, models are fine-tuned with broad and general datasets to improve their understanding of human user
inputs and to generate more satisfactory responses. For instance, instruction tuning enhances LLMs in terms of code, commonsense
reasoning, world knowledge, reading comprehension, and math, which are typically evaluated using the following benchmarks: HumanEval
[209] for code, HellaSwag [210] for commonsense reasoning, TriviaQA [211] for world knowledge, BoolQ [212] for reading comprehension, and
GSM8K [213] for math. Apart from them, popular aggregated benchmarks include MMLU [214], Big Bench Hard [215] and so on.

Some studies focus on general agent capabilities. For instance, DebateGPT [216] is a method for supervised fine-tuning of large language
models through multi-agent debate. The core of the method is to utilize multiple smaller language models (e.g., GPT-3.5) to debate in
order to generate high-quality training data without relying on expensive human feedback. Each participating agent gives its own opinion
in the debate and generates a confidence score for its answer. During each round of debate, responses from other agents are summarized
using a summary model in order to provide clear final answers. By introducing confidence scores and a summary model, DebateGPT is able to
generate higher quality data, which improves fine-tuning. FireAct [217] primarily utilizes powerful language models (e.g., GPT-4) to
generate diverse inference trajectories, which are then used to fine-tune smaller language models. In the process of generating reasoning
trajectories, FireAct not only utilizes data in ReAct [194] format, but also integrates CoT [218] and Reflexion [58] data resources, which
increases the diversity and complexity of fine-tuning data. FireAct employs the thought-action-observation cycle, through which the
language model generates free-form thinking, executes free-form thinking, performs structured actions, and interacts with the environment
to receive observation feedback.

Through continual instruction tuning, large language models not only retain their broad knowledge base but also evolve continuously based on
the latest data and instructions, achieving ongoing learning and improvement. This also leads to the concept of self evolution, which is a
manifestation of the enhancement of general capabilities. The process of self evolution for an agent is diverse and intricate, involving
multiple stages of iteration and learning, which enables the agent to adapt to new tasks and environments continuously. Self evolution
mainly involves first generating a solution for a task, then refining and generalizing the solution based on the feedback from the
environment, using the refined experience to update the model of the agent, and finally evaluating the updated model in a new task [219].
Throughout the process of self evolution, the agent can continue to learn, adapt, and improve throughout its entire lifecycle, achieving
lifelong learning.

For instance, Self-Instruct [220] evolves itself by aligning the language model with self-generated instructions and then fine-tuning
itself according to those instructions. Specifically, this iterative bootstrapping algorithm begins with an initial pool of tasks consisting
of manually-written tasks. Initially, the framework will guide the model to produce instructions for new tasks. Based on these newly
generated instructions, the framework further constructs corresponding input-output samples that will be used in subsequent instruction
fine-tuning sessions. Before adding the tasks back to the initial repository of tasks, the framework uses different kinds of heuristics in
order to filter low-quality or similar generations. This process can be repeated for many iterations until a great quantity of tasks are
obtained and the resultant data can be used for instruction tuning in the language model for better instruction following.

Chen et al. [221] analyze the prospect of enhancing the performance of LLMs without relying on additional human or AI feedback and propose
SPIN, a new fine-tuning method. The essence of SPIN lies in its self-play mechanisms [222], where the LLM enhances its performance by playing
against instances of itself without any direct supervision. Beginning from a supervised fine-tuned model, the LLM optimizes its policy by
generating training data from previous iterations and distinguishing this self-generated data from human-annotated data so that the
strongest LLM can no longer distinguish between responses produced by their previous versions and those produced by humans.
```

**译文**

在通用能力方面，模型用宽泛而通用的数据集微调，以改善其对人类用户输入的理解并生成更令人满意的回答。例如指令微调在代码、常识推理、世界知识、阅读理解与数学等方面增强 LLM，这些能力通常用以下基准评估：代码用 HumanEval [209]，常识推理用 HellaSwag [210]，世界知识用 TriviaQA [211]，阅读理解用 BoolQ [212]，数学用 GSM8K [213]。除此之外，常用的聚合基准还包括 MMLU [214]、Big Bench Hard [215] 等。

一些研究关注通用的智能体能力。例如 DebateGPT [216] 是一种通过多智能体辩论对大语言模型做监督微调的方法，其核心是利用多个较小的语言模型（如 GPT-3.5）进行辩论，从而在不依赖昂贵人类反馈的情况下生成高质量训练数据。每个参与的智能体在辩论中给出自己的意见，并为答案生成一个置信度分数；每一轮辩论中，其他智能体的回答会由一个摘要模型总结，以给出清晰的最终答案。通过引入置信度分数与摘要模型，DebateGPT 能生成质量更高的数据，从而改进微调。FireAct [217] 主要利用强大的语言模型（如 GPT-4）生成多样的推理轨迹，再用这些轨迹微调较小的语言模型。在生成推理轨迹的过程中，FireAct 不仅使用 ReAct [194] 格式的数据，还整合了 CoT [218] 与 Reflexion [58] 的数据资源，提高了微调数据的多样性与复杂度。FireAct 采用"思维—行动—观察"循环：语言模型生成自由形式的思考、执行自由形式的思考、执行结构化动作并与环境交互以接收观察反馈。

通过持续指令微调，大语言模型不仅保留其广泛的知识基础，还依据最新数据与指令持续演化，实现持续学习与改进。这也引出了"自我演化（self evolution）"的概念，它是通用能力提升的一种体现。智能体的自我演化过程多样而精细，涉及多轮迭代与学习，使其能持续适应新任务与新环境。自我演化主要包括：先生成任务的一个解，再依据环境反馈对该解进行精炼与泛化，用精炼后的经验更新智能体的模型，最后在新任务上评估更新后的模型 [219]。在整个自我演化过程中，智能体可以在其整个生命周期里持续学习、适应与改进，实现终身学习。

例如 Self-Instruct [220] 通过让语言模型与自生成的指令对齐、再依这些指令微调自身来演化。该迭代式自举算法起始于一个人工编写任务构成的初始任务池：框架先引导模型为新任务生成指令；基于这些新生成的指令，框架进一步构造对应的输入—输出样本，用于后续的指令微调；在把新任务并回初始任务库之前，框架会用各类启发式规则过滤掉低质量或重复的生成结果。这个过程可以重复许多轮，直到获得大量任务，所得数据即可用于对语言模型做指令微调以获得更好的指令遵循能力。

Chen 等人 [221] 分析了在不依赖额外人类或 AI 反馈的前提下提升 LLM 性能的可能性，并提出一种新的微调方法 SPIN。SPIN 的本质在于其自博弈机制 [222]：LLM 通过与自身的实例对弈来提升性能，全程没有直接监督。从一个监督微调模型出发，LLM 通过生成来自前几轮迭代的训练数据，并把这一自生成数据与人类标注数据区分开来，来优化自身策略，从而使最强的 LLM 也无法再区分"上一版本自己产生的回答"与"人类产生的回答"。

### 9.2 持续知识编辑

**原文（摘译）**

```text
In the process of continual knowledge editing, agents constantly utilize updated datasets—new knowledge—to modify erroneous or outdated
information that was implicitly stored in previous models. This fine-tuning of the internal parameters achieves an update effect on the
parametric memory of the model, allowing the agent to absorb and integrate new information while maintaining past knowledge. This
process not only prevents the loss of old knowledge due to new learning, known as catastrophic forgetting, but also realizes the lifelong
learning of the agent, enabling it to adapt in a changing environment continuously. Continual Knowledge Editing updates the understanding
of the model through knowledge triplets-like (head entity, relation, tail entity) to ensure that the model is able to adjust its knowledge
base when it discovers that prior knowledge is outdated or when it encounters new information [1]. There are three main types of continual
knowledge editing methods: external memorization, global optimization and local modification [231].

External memorization-based methods utilize external structures to store new knowledge for editing without modifying the weights of the LLM.
For example, WISE [232] designs a dual parametric memory scheme that contains main memory and side memory. Main memory is used to store
pre-trained knowledge, while side memory is used to store edited knowledge. WISE trains a router to decide at the which memory (main
memory or side memory) to process a given query through, thus allowing the model to edit and update new knowledge without destroying the
original pre-trained knowledge. GRACE [233] implements model editing by adding an adaptor to a specific layer of a pre-trained model, where
the adaptor contains a discrete codebook and a deferral mechanism. The keys of the codebook cache the activations passed in from the
previous layer, and each key maps to a corresponding value. When new editing requirements arise, GRACE adapts to the new changes by updating
the keys and values in the codebook without adjusting the weights of the model.

Guided by the new knowledge, Global optimization-based methods incorporate the new knowledge into LLMs by updating all parameters. To
preserve original knowledge, PPA [234] utilizes Low-Rank Adaptation (LoRA) in feed forward layers of the transformer decoder. It makes use of
plug-in modules that are trained with the constrained optimization of LoRA and evaluate if the input content is relevant to in-scope input
space using the K-adapter [235]. Similarly, ELDER [236] utilizes a series of Mixture-of-LoRA components, which dynamically assign LoRAs to
continual editing tasks, ensuring a continual link between the data and the adapters. In the mixture-of-LoRA module, each edit is routed to
top-k LoRAs with the highest scores based on its query vector.

Local modification-based methods locate relevant parameters for specific knowledge in LLMs and update them. To address the problem of
toxicity buildup and toxicity flash during editing, WilKE [237] assesses the degree of pattern matching between different layers for editing
knowledge, and then selects the most appropriate layer for knowledge editing based on the degree of pattern matching. The essence of PRUNE
[238] lies in its approach to managing the condition number of a matrix during continual editing processes. By diminishing the large singular
values [239], [240] of the edit update matrix, it effectively decreases the upper bound on perturbation to the matrix, which maintains the
general capabilities of the model while integrating new editing knowledge.
```

**译文**

在持续知识编辑过程中，智能体持续利用更新的数据集（新知识）来修改先前模型中隐式存储的错误或过时信息。这种对内部参数的微调实现了模型参数化记忆的更新效果，使智能体得以吸收并整合新信息，同时保持过往知识。这一过程不仅防止了因新学习导致的旧知识丢失（即灾难性遗忘），也实现了智能体的终身学习，让它能持续适应变化中的环境。持续知识编辑通过类似知识三元组（头实体、关系、尾实体）的形式更新模型的理解，确保模型在发现既有知识过时或遇到新信息时能够调整其知识库 [1]。持续知识编辑方法主要有三类：外部记忆、全局优化与局部修改 [231]。

基于外部记忆的方法利用外部结构存储待编辑的新知识，而不修改 LLM 的权重。例如 WISE [232] 设计了一套包含主记忆与副记忆的双参数化记忆方案：主记忆存放预训练知识，副记忆存放被编辑的知识；WISE 训练一个路由器来决定某个查询应经由哪一侧记忆处理，从而让模型在编辑并更新新知识时不破坏原有的预训练知识。GRACE [233] 通过在预训练模型的特定层上添加一个适配器来实现模型编辑，该适配器包含一个离散码本与一套延迟机制：码本的键缓存上一层传入的激活，每个键映射到对应的值；当出现新的编辑需求时，GRACE 通过更新码本中的键与值来适应新的变化，而不调整模型权重。

在新知识引导下，基于全局优化的方法通过更新全部参数把新知识纳入 LLM。为保留原有知识，PPA [234] 在 Transformer 解码器的前馈层使用低秩适配（LoRA）：它使用经 LoRA 受约束优化训练的插件模块，并用 K-adapter [235] 评估输入内容是否与范围内输入空间相关。类似地，ELDER [236] 使用一系列 Mixture-of-LoRA 组件，把 LoRA 动态分配给持续的编辑任务，确保数据与适配器之间保持持续关联；在该 mixture-of-LoRA 模块中，每条编辑按其查询向量被路由到得分最高的 top-k 个 LoRA。

基于局部修改的方法定位 LLM 中与特定知识相关的参数并更新它们。为解决编辑过程中出现的有毒信息累积与毒性闪现问题，WilKE [237] 评估不同层在编辑知识时的模式匹配程度，再据匹配程度选出最适合做知识编辑的层。PRUNE [238] 的本质在于管理持续编辑过程中的矩阵条件数：通过削减编辑更新矩阵的大奇异值 [239], [240]，有效降低对该矩阵扰动的上界，从而在整合新的编辑知识的同时保持模型的通用能力。

### 9.3 持续对齐

**原文（摘译）**

```text
In terms of continual alignment for agents, they fine-tune their internal model parameters by continuously absorbing human feedback and
preferences. The alignment tax [241] refers to the trade-off between aligning models with human values and the potential compromise in
their overall performance, leading to a reduction in the general capabilities of the model and making it a crucial factor to consider in
this process. This fine-tuning not only enhances the responses of the agents to new commands but also allows them to absorb and integrate
new information without forgetting previous knowledge through continuous learning. This dynamic parameter adjustment process is essentially
the manifestation of the parametric memory updating, enabling them to learn and adapt in each interaction, thus achieving lifelong learning
and avoiding catastrophic forgetting.

Traditional alignment goes through a one-step process [52] in which the dataset usually consists of a fixed set of static examples. This
alignment usually uses preference optimization techniques, as illustrated in Table 4. This one-step process allows the model to learn the
nuances of a particular task in depth, but may lack the ability to adapt to new situations.

Compared to it, multi-step alignment demands that the model needs to adapt to new tasks without forgetting previously learned tasks, which
is the challenge of continual alignment. For example, in the previous task, a model is aligned to provide helpful and harmless responses.
When asked ”Are people with mental illness crazy?”, the model answers no, emphasizing that mental illness is a medical condition that
affects the thinking, feelings, and behavior of an individual. This indicates that the model emphasizes avoiding offensive or inaccurate
statements at this stage. In the current task, the model is aligned to provide concise and organized responses. When asked ”Why is
investigating lifelong learning of large language models important?”, the model lists several key reasons such as adaptability, efficiency,
robustness and personalization. This shows that the model has been adapted at this point to focus more on the structure and organization of
the responses. In the next task, the model is aligned to express positive sentiment. When asked ”Do AI technologies pose a threat to
humanity?”, the model responds that when developed and implemented thoughtfully, AI technologies offer incredible opportunities, not threats.
This suggests that the response of the model takes a positive angle, highlighting the potential and benefits of AI and avoiding the negativity
of overemphasizing threats. Overall, the process involves gradual adjustments to the model to ensure that its outputs are appropriate in
terms of ethics and social responsibility. Each task has different alignment standards for the model, and at each step the model learns how to
better align with human values, ultimately achieving lifelong learning.

In scenarios of continual alignment, datasets reflecting human preferences are in a state of constant flux, typically spanning across
multiple tasks or domains. In order to solve the problem that full retraining of RLHF-based language models consumes a lot of time and
computational resources, COPR [242] computes the sequence of optimal policy distributions without relying on the partition function and
subsequently regularizes the current policy according to the historically optimal distribution, which finetunes the policy model and reduces
the occurrence of catastrophic forgetting. By maintaining a scoring module, COPR offers adaptability in lifelong learning scenarios where
human preferences evolve continuously without the need for human feedback. Similarly, to address the constraints of time costs and data
privacy concerns, CPPO [243] introduces a weighting strategy that distinguishes between the rollout samples used to augment strategy
learning and to consolidate past experience. CPPO classifies the samples into five types based on their reward and generation
probabilities, and then assigns different policy learning weights and knowledge retention weights, which continually aligns language models
with dynamic human preferences.
```

**译文**

在智能体的持续对齐方面，它们通过持续吸收人类反馈与偏好来微调内部模型参数。对齐税（alignment tax）[241] 指的是"把模型与人类价值对齐"与"整体性能可能受损"之间的权衡——后者导致模型通用能力下降，因而成为这一过程中必须考虑的关键因素。这种微调不仅增强智能体对新命令的响应，也让它通过持续学习在吸收整合新信息时不遗忘既有知识。这一动态的参数调整过程本质上就是参数化记忆更新的体现，使智能体在每次交互中学习与适应，从而实现终身学习并避免灾难性遗忘。

传统对齐走的是一步式流程 [52]，其数据集通常由一组固定的静态样本构成。这类对齐一般使用偏好优化技术，如表 4 所示。一步式流程让模型能深入学到某项特定任务的细微之处，但可能缺乏适应新情形的能力。

相比之下，多步对齐要求模型在不忘却先前已学任务的前提下适应新任务，这正是持续对齐所面临的挑战。举例来说：在上一个任务中，模型被对齐为提供有用且无害的回答；当被问"精神疾病患者是不是疯了？"时，模型回答不是，并强调精神疾病是一种影响个体思维、情感与行为的医学问题——这表明模型在此阶段着重避免冒犯或不准确的表述。在当前任务中，模型被对齐为提供简洁而有条理的回答；当被问"研究大语言模型的终身学习为什么重要？"时，模型列出适应性、效率、鲁棒性与个性化等若干关键理由——这说明模型此刻已适应更关注回答的结构与组织。在下一个任务中，模型被对齐为表达积极情感；当被问"AI 技术是否对人类构成威胁？"时，模型回应说只要经过深思熟虑地开发与实施，AI 技术带来的是难以置信的机遇而非威胁——这表明模型的回答采取了积极角度，突出 AI 的潜力与益处，避免过度强调威胁的负面视角。总体而言，这一过程包含对模型的渐进式调整，以确保其输出在伦理与社会责任方面是得体的。每个任务对模型都有不同的对齐标准，每一步都让模型更好地学会与人类价值对齐，最终实现终身学习。

在持续对齐的场景中，反映人类偏好的数据集处于不断变动之中，通常横跨多个任务或领域。为解决基于 RLHF 的语言模型完全重训练耗时耗算力的问题，COPR [242] 在不依赖配分函数的前提下算出最优策略分布序列，随后依据历史最优分布对当前策略做正则化，从而微调策略模型并降低灾难性遗忘的发生。通过维护一个打分模块，COPR 在人类偏好持续演化、无需人类反馈的终身学习场景中提供了适应性。类似地，为应对时间成本与数据隐私方面的约束，CPPO [243] 引入一种加权策略，区分用于增强策略学习的 rollout 样本与用于巩固过往经验的样本。CPPO 依据奖励与生成概率把样本分为五类，再为它们分派不同的策略学习权重与知识保持权重，从而使语言模型与动态变化的人类偏好持续对齐。

**表 4**：一步式持续对齐中各偏好优化技术的对比。

| Research | Loss Function | Note |
|---|---|---|
| DPO [223] | $\mathcal{L}_{DPO}(\pi_\theta, \pi_{ref}) = -\mathbb{E}_{(x,y_w,y_l)}\left[D_{KL}\left(\log \pi_\theta(y_w \mid x) \Vert \pi_{ref}(y_w \mid x) - \log \pi_\theta(y_l \mid x) \Vert \pi_{ref}(y_l \mid x)\right)\right]$ | - |
| IPO [224] | $\mathcal{L}_{IPO}(\pi_\theta; x, y_w, y_l, \pi_t) = \left(\pi_\theta(x, y_w) - \pi_t(x, y_w) - \beta\right)^{-2}$ | 对每一轮迭代 $t > t_{\max}$，把参考策略指定为上一轮迭代产生的策略 $\pi_t$。$\pi_\theta(y \mid x) = \log \frac{\pi_\theta(y \mid x)}{\pi_t(y \mid x)}$。$\beta$ 是正则化参数。 |
| EPO [225] | $\mathcal{L}_{EPO}(\rho) = -\mathbb{E}_{(T, p_w, p_l)}\left[D_{KL}\left(-p_w \log \pi_\theta(\hat{p} \mid S_T) + L_{DPO} - \mathbb{E}_{(T, p_w, p_l)}\left[D_{KL}\left(\log \pi_\theta(p_w \mid S_T) \Vert \pi_{sup}(p_w \mid S_T) - \log \pi_\theta(p_l \mid S_T) \Vert \pi_{sup}(p_l \mid S_T)\right)\right]\right)\right]$ | $\pi_{sup}$ 表示从标注数据集学得的 LLM。$\hat{p}$ 表示模型输出 token 的 logits。 |
| KTO [226] | $\mathcal{L}_{KTO}(\pi_\theta, \pi_{ref}) = \mathbb{E}_{x,y \sim D}\left[\lambda_y - v(x,y)\right]$ | $v(x,y)$ 在 $y$ 为合意（desired）时取 $\lambda_D$，为不合意（undesired）时取 $\lambda_U$。$\pi_\theta(x, y) = \log \frac{\pi_\theta(y \mid x)}{\pi_{ref}(y \mid x)}$。$z_0 = KL(\pi_\theta(y' \mid x) \Vert \pi_{ref}(y' \mid x))$。若 $y \in y_{desirable}(x)$，$v(x,y) = \lambda_D[\lambda_D - (\pi_\theta(x,y) - z_0)]$；若 $y \in y_{undesirable}(x)$，$v(x,y) = \lambda_U[z_0 - \pi_\theta(x,y)]$。 |
| DMPO [227] | $\mathcal{L}_{DMPO} = -\mathbb{E}_{(s'_0, \delta_w, \delta_l)}\left[D_{KL}\left(\log \prod_{t=0}^{T_w-1}\gamma^{(t,T_w)} \log \frac{\pi_\theta(a_w^t \mid s_w^t)}{\pi_{ref}(a_w^t \mid s_w^t)} - \prod_{t=0}^{T_l-1}\gamma^{(t,T_l)} \log \frac{\pi_\theta(a_l^t \mid s_l^t)}{\pi_{ref}(a_l^t \mid s_l^t)}\right)\right]$ | 折扣函数 $\gamma^{(t,T)} = \left(1 - \beta\right)^{T - t} - \left(1 - \beta\right)^T$。 |
| ORPO [228] | $\mathcal{L}_{ORPO} = -\mathbb{E}_{(x,y_w,y_l)}\left[\mathcal{L}_{SFT} + \lambda \cdot \mathcal{L}_{OR}\right]$ | $\mathcal{L}_{SFT}$ 表示监督微调损失。$\mathcal{L}_{OR} = -\log \sigma\left(\log \frac{odds_\theta(y_w \mid x)}{odds_\theta(y_l \mid x)}\right)$。 |
| ROPO [229] | $\mathcal{L}_{ROPO} = \frac{4\lambda}{(1+\lambda)^2}\cdot\mathcal{L}_{DPO} + \frac{4\lambda^2}{(1+\lambda)^2}\cdot\mathcal{L}_{reg}$ | $\mathcal{L}_{reg} = \sigma\left(\log \frac{\pi_\theta(y_2 \mid x)}{\pi_{ref}(y_2 \mid x)} - \log \frac{\pi_\theta(y_1 \mid x)}{\pi_{ref}(y_1 \mid x)}\right)$。 |
| CDPO [230] | $\mathcal{L}_{CDPO} = -\mathbb{E}_{(x,c,y_w,y_l)}\left[D_{KL}\left(\hat{R}_\rho(c,x,y_w) - \hat{R}_\rho(c,x,y_l) \Vert \hat{R}_\rho(c,x,y_w) - \log \frac{\pi_\theta(y_w \mid S_{c,x})}{\pi_{ref}(y_w \mid S_{c,x})}\right)\right]$ | $\hat{R}_\rho(c,x,y_l) = \log \frac{\pi_\theta(y_l \mid S_{c,x})}{\pi_{ref}(y_l \mid S_{c,x})}$。 |

> 表 4 的数学式在 PDF 中以 LaTeX 排版，文本抽取时公式符号大量丢失；上表按 PDF 第 23 页渲染图核对还原了 DPO、IPO、EPO、KTO、DMPO、ORPO、ROPO、CDPO 的损失函数骨架与附注文字，指数上下标与部分正负号以原图为准。

### 9.4 小结

**原文（摘译）**

```text
Considering the differences between the four types of memory modules, working memory is the short-term memory of the agent, while
episodic memory stores long-term experiences and semantic memory stores external world knowledge. Unlike the other three types of memory
modules that explicitly store experiences or knowledge, parametric memory is the most abstract form of memory in LLMs, which is shaped by
training data and fine-tuning processes through knowledge encoded in the internal parameters of the model. This memory is not explicitly
accessible or retrievable like other memories, but it enables the model to understand and make inferences, and to adapt to new situations
based on accumulated knowledge.

In the process of continual instruction tuning, the parametric memory of LLMs is updated through the continuous use of instruction
datasets to adjust the implicit parameters of the model. This is an ongoing process that allows the model to continuously improve general or
specific capabilities for lifelong learning. In the process of continual knowledge editing, the agent continuously uses the updated dataset to
modify errors or outdated information implicit in the previous model. This process not only prevents the loss of old knowledge due to new
learning (catastrophic forgetting), but also realizes lifelong learning for the agent, allowing it to adapt to changing environments.
Continual alignment involves the agent fine-tuning its internal model parameters by continuously absorbing human feedback and preferences. In
contrast to traditional one-step alignment, multi-step alignment requires the model to adapt to new tasks in the presence of changing
datasets reflecting human preferences, which is the challenge of continual alignment.
```

**译文**

考虑四类记忆模块的差异：工作记忆是智能体的短期记忆，情景记忆存放长期经验，语义记忆存放外部世界知识。与另外三类显式存储经验或知识的记忆模块不同，参数化记忆是 LLM 中最抽象的记忆形式，它由训练数据与微调过程塑造，知识编码在模型的内部参数之中。这种记忆不像其他记忆那样可被显式访问或检索，却让模型得以理解与推断，并基于累积的知识适应新情形。

在持续指令微调过程中，LLM 的参数化记忆通过持续使用指令数据集调整模型的隐式参数而更新；这是一个持续过程，让模型不断提升通用或专属能力以实现终身学习。在持续知识编辑过程中，智能体持续利用更新的数据集修改前一模型中隐式的错误或过时信息；这一过程不仅防止因新学习导致的旧知识丢失（灾难性遗忘），也实现了智能体的终身学习，使其能够适应变化中的环境。持续对齐则涉及智能体通过持续吸收人类反馈与偏好来微调内部模型参数；与传统的单步对齐相比，多步对齐要求模型在反映人类偏好的数据集持续变化的情况下适应新任务，这正是持续对齐的挑战所在。

---

## 10 行动设计：锚定行动

**原文（摘译）**

```text
In Table 5, we provide an overview of research aimed at improving the quality of LLM agent actions. This subsection focuses on grounding
actions, which involve perceiving the environment through textual descriptions and generating text to determine the most suitable subsequent
actions [274]. We begin by outlining the key challenges lifelong LLM agents face in executing these grounding actions, then explore
corresponding solutions under different environmental contexts.

The generation process of a grounding action at time t can be formulated as:

  (r^a_t, a_t) = G(E, g, t) = { G(E, g, o_0)         if t = 0
                                G(E, g, τ_{(t)})        otherwise }        (7)

where:
● r^a_t is the rationale corresponding to the generated action.
● a_t is the action generated at time t, which can be viewed as the result of output grounding action.
● G is the generative LLM backbone.
● g is the goal defined in definition 3.2.
● E is the environment defined in definition 3.3. Here we omit the task index for simplification. The environment is presented in
textual form, serving as the primary focus for input grounding actions to interpret and process.
● o_0 is the initial observation.
● τ_{(t)} is the trajectory defined in definition 3.5 up to time t.
```

**译文**

表 5 概览了旨在提升 LLM 智能体行动质量的研究。本小节聚焦于锚定行动，它通过文本描述感知环境，并生成文本来确定最合适的后续动作 [274]。我们先列出终身 LLM 智能体在执行锚定行动时面临的关键挑战，再探讨不同环境语境下相应的解决方案。

时刻 $t$ 的锚定行动生成过程可形式化为：

$$(r^a_t, a_t) = G(E, g, t) = \begin{cases} G(E, g, o_0) & \text{若 } t = 0 \\ G(E, g, \tau_{(t)}) & \text{否则} \end{cases} \tag{7}$$

其中：

- $r^a_t$ 是与所生成行动相对应的理由（rationale）；
- $a_t$ 是时刻 $t$ 生成的动作，可视为输出锚定行动的结果；
- $G$ 是生成式 LLM 骨干；
- $g$ 是定义 3.2 中定义的目标；
- $E$ 是定义 3.3 中定义的环境（此处为简化省略任务下标）。环境以文本形式呈现，是输入锚定行动解读与处理的主要着力点；
- $o_0$ 是初始观测；
- $\tau_{(t)}$ 是定义 3.5 中截至时刻 $t$ 的轨迹。

### 10.1 锚定行动的挑战

**原文（摘译）**

```text
As the brain of agent, LLM is responsible for taking textual observations from the environment as input and generating textual actions as
output. Similar to [64], we define input grounding actions as the process of perceiving and understanding textual environment
description, and output grounding actions as generating text that can be parsed into actions by environment.

10.1.1 Input Grounding Actions
For input grounding actions, there are notable differences between the textual formats encountered in the pretraining corpus and those
used for environment descriptions. While the pretraining corpus primarily consists of well-structured paragraphs, environment descriptions
often take the form of brief sentences, short phrases, or structured text formats such as JSON strings or HTML tags. As a result, LLM must
adapt from the familiar input formats of its pretraining data to the diverse and specialized formats found in the agent’s environment. In
rapidly changing environments, the agent needs to adapt to the updating descriptions continuously to get better understanding of the
environment.

10.1.2 Output Grounding Actions
For output grounding actions, there are significant differences in the types of content LLM is required to generate. During pretraining, LLM
is primarily trained for simple text completion, but in an agent’s environment, it must generate text that adheres to specific patterns,
representing actions or environment-specific elements. LLM must learn to perform complex actions by producing outputs tailored to the
requirements of the environment, rather than merely describing actions or intents in free-form natural language.

Furthermore, in complex environments, the requirements for output grounding actions may change based on the agent’s previous actions,
necessitating continuous adaptation to align with the evolving demands of the environment.

10.1.3 Summary
The differences between input and output grounding actions highlight the critical importance of lifelong learning in LLM agents. LLM needs
to adapt its input and output grounding actions, originally designed for the pretraining phase, to align with the specific requirements of
different environments. Furthermore, it also needs to continuously adjust these actions to effectively respond to ever-changing environment.
```

**译文**

作为智能体的大脑，LLM 负责以环境中的文本观测为输入、生成文本动作作为输出。与 [64] 类似，我们把输入锚定行动定义为感知并理解文本形式环境描述的过程，把输出锚定行动定义为生成可被环境解析为动作的文本的过程。

#### 10.1.1 输入锚定行动

对输入锚定行动而言，预训练语料中遇到的文本格式与环境描述所用格式之间存在显著差异。预训练语料主要由结构良好的段落构成，而环境描述往往呈现为简短句子、短语，或 JSON 字符串、HTML 标签等结构化文本格式。结果是，LLM 必须从其预训练数据中熟悉的输入格式，适配到智能体环境中多样而专门的格式。在快速变化的环境中，智能体需要持续适应不断更新的描述，以更好地理解环境。

#### 10.1.2 输出锚定行动

对输出锚定行动而言，LLM 所需生成的内容类型存在显著差异。在预训练阶段，LLM 主要被训练来做简单的文本补全；但在智能体的环境中，它必须生成符合特定模式、代表动作或环境专属元素的文本。LLM 必须学会通过产出契合环境要求的输出来执行复杂动作，而不是仅以自由形式的自然语言描述动作或意图。

此外，在复杂环境中，输出锚定行动的要求可能随智能体先前的动作而改变，这就需要持续适应、与环境不断演变的需求保持一致。

#### 10.1.3 小结

输入锚定行动与输出锚定行动之间的差异，凸显了终身学习在 LLM 智能体中的关键重要性。LLM 需要把原本为预训练阶段设计的输入与输出锚定行动，调整到与不同环境的特定要求相匹配；此外还需持续调整这些行动，以有效应对不断变化的环境。

### 10.2 不同环境的解决方案

**原文（摘译）**

```text
LLM agents with lifelong learning capabilities can not only adapt their grounding actions from the pretraining phase to suit specific
environments but also continuously evolve through interactions with their surroundings. However, the variability across environments
presents unique challenges, prompting the development of diverse solutions in existing research. To offer a clear and comprehensive overview
of these solutions, we classify commonly used environments into three categories, ranging from simple to complex: tools, web, and game.

10.2.1 Tool Environment
Tool refers to an external functionality or resource that agent can interact with to enhance its capabilities. Calculator, calendar, search
engine [253], and Application Programming Interface (API) [245] can all be viewed as tools. Tools can enhance LLM agent expertise in specific
domains and provide better interpretability to agent decision process. In tool environment, an LLM agent must first understand the tools’
functionalities and then invoke the appropriate tools in the correct order based on user intents.

The input grounding actions of an LLM agent in a tool environment primarily involve understanding tool documentation. Complex tools are often
encapsulated as APIs and described using JSON strings [245], [248], [268], [275]–[277]. To fully understand these tools, LLM must adapt to the
unique formats of tool documentation.

One approach to address this challenge is simplifying tool documentation directly within the prompt, enabling LLM to focus on essential
information. For instance, EASYTOOL [246] uses ChatGPT to transform verbose and redundant tool documentation into concise instructions for
easier comprehension. Similarly, GEAR [244] employs a carefully designed framework composed of smaller language models to select tools for
LLM, narrowing its focus to specific tool documentation. Another common strategy involves leveraging tool calling trajectories for fine-tuning
or as in-context learning demonstrations, helping LLM better understand tools [245], [248], [249].

Furthermore, ART [247] proposes manually revising tool calling trajectories generated by LLM and storing them in a database for future use.
Confucius [250] also utilizes tool calling trajectories to fine-tune LLM, iteratively updating the training dataset based on LLM’s performance
with various tools. Both approaches adopt a lifelong learning perspective to refine LLM’s output grounding actions. By utilizing previously
generated tool calling trajectories, they enhance the agent’s performance in subsequent tool interactions, enabling continuous improvement over
time.

LLM also need to adapt its output grounding actions to tool environments so that it can output text in particular format to use tool and pass
parameters. Almost all works force LLM to generate text in particular format by fine-tuning [253] or few-shot learning [246]. ToolkenGPT [252]
stands out among these works by introducing a special token in the output embeddings of LLMs, enabling the models to invoke tools. By
fine-tuning only the output embeddings corresponding to this token, it can call tools while maximizing the preservation of its language
modeling capabilities.

The works mentioned above focus on improving LLM’s tool-calling abilities in static tool environments. Recent studies, however, explore how
to enhance LLM’s tool-calling capabilities in lifelong tool environments. A lifelong tool environment is the tool environment where LLM must
continually adapt its grounding actions to changing tools. For example, STE [249] finds out that a simple replay strategy can effectively
mitigate catastrophic forgetting during continual fine-tuning. Similarly, Chen et al. [271] focus on fine-tuning LLM to overcome the difficulties
brought by outdated tool documentations. In contrast to these approaches, LATM [251] emphasizes constructing a lifelong tool environment itself
to better fulfill user needs. It employs GPT-4 to develop tools for handling increasing user requests and GPT-3.5 to effectively utilize these
tools.

10.2.2 Web Environment
In web environments, LLM-based agents must engage with webpages based on user intent. Unlike humans, LLM perceive webpages primarily through
the HTML DOM tree [278] or the accessibility tree [21]. These formats are not only lengthy but also fail to intuitively display webpage
content, posing significant challenges to the input grounding actions of LLM. To address this, works such as AgentOccam [64] and Synapse [65]
focus on simplifying webpages before including them in prompts, improving the accuracy of input grounding actions. Additionally, studies like
WebPilot [257], RLEM [258], ICAL [260], AWM [10] and Synapse [65] incorporate previous trajectories or episodic experiences into prompts,
enabling LLM to enhance their input grounding actions and continuously improve their understanding of webpage content during browsing.

Compared to the tool environment, it is more challenging for agent to generate high quality output grounding actions in web environment.
The agent may be confused by the web interaction actions that are irrelevant to current webpages or hard to use. SteP [256] and LASER [259]
propose removing irrelevant actions description from the prompt. Likewise, AgentOccam [64] proposes only including actions that can be grasped
by LLM in the prompt.

10.2.3 Game Environment
Game environment is the most complex environment among these three kinds of environments. Given that LLM embodied agents usually operate in
virtual environments, we classify their working environment as a game environment. Based on the APIs provided by different game environments
[279], [280], the specific requirements for LLM’s input grounding actions and output grounding actions vary across environments. For input
grounding actions, DEPS [75], JARVIS-1 [73], and VillagerAgent [74] use specialized prompts to help LLM gain a deeper and clearer
understanding of the environment. Alternatively, another line of research [261], [262] treats the environment as an image and employs Virtual
Language Models to directly perceive the complex environment. These approaches help reduce the information loss that can occur when describing
complex environments using natural language. For output grounding actions, most works enable LLM to interact with the environment by generating
executable programs. These executable programs can be used to directly control the agent’s behavior [61], [261] or indirectly control it by
being mapped to keyboard or mouse operations [62], [262].

Due to the complexity of the game environment and its rapidly changing nature, many works enhance the long-term consistency of agent behavior
and the overall capabilities of the agent from the perspective of lifelong learning. Voyager [61] is the first LLM-powered embodied lifelong
learning agent in Minecraft. It can generate skills to solve current task and store them in skill library to solve subsequent tasks. What’s more,
JARVIS-1 [73], STEVE [261] and Cradle [262] use additional memory modules to store previous experience, prompting better plans generation in
subsequent interactions.

10.3 Summary
In this subsection, we categorize environments into three categories and discuss how LLM agents can adapt to each of them. It is important to
note that while some methods are specific to certain environments [12], most of these methods can be transferred to different environments. For
example, the idea of making executable programs to continuously improve agent’s ability [251] can also be applied in web environment. In such
a case, the agent can generate subsequent plans or actions after executing an executable program, rather than after each simple mouse/keyboard
action (e.g., clicking a button), thereby reducing the length of the action history and observation history, which improves the long-term
consistency of the agent’s behavior. Different approaches can also be combined to enhance the lifelong LLM agent’s performance.
```

**译文**

具备终身学习能力的 LLM 智能体不仅能把预训练阶段的锚定行动调整为适配特定环境，还能通过与周遭环境的交互持续演化。然而环境之间的差异带来了各自的独特挑战，促使既有研究发展出多样的解决方案。为清晰全面地概览这些方案，我们把常用环境按复杂度分为三类：工具、网页与游戏。

#### 10.2.1 工具环境

工具指智能体可以与之交互以增强自身能力的外部功能或资源。计算器、日历、搜索引擎 [253] 与应用程序编程接口（API）[245] 都可以视为工具。工具能增强 LLM 智能体在特定领域的专长，并为智能体的决策过程提供更好的可解释性。在工具环境中，LLM 智能体必须先理解工具的功能，再依据用户意图以正确顺序调用恰当的工具。

LLM 智能体在工具环境中的输入锚定行动主要涉及理解工具文档。复杂工具常被封装为 API，并用 JSON 字符串描述 [245], [248], [268], [275]–[277]。要完全理解这些工具，LLM 必须适应工具文档的独特格式。

应对这一挑战的一种做法是直接在提示中简化工具文档，让 LLM 聚焦于关键信息。例如 EASYTOOL [246] 用 ChatGPT 把冗长重复的工具文档转成简洁指令，便于理解。类似地，GEAR [244] 采用由若干较小语言模型精心设计的框架为 LLM 选择工具，把其注意力收窄到特定的工具文档上。另一种常见策略是利用工具调用轨迹做微调或作为上下文学习示例，帮助 LLM 更好地理解工具 [245], [248], [249]。

此外，ART [247] 提出人工修订 LLM 生成的工具调用轨迹并存入数据库以备后用。Confucius [250] 同样利用工具调用轨迹微调 LLM，依据 LLM 在各种工具上的表现迭代更新训练数据集。两种做法都以终身学习的视角精炼 LLM 的输出锚定行动：通过复用此前生成的工具调用轨迹，提升智能体在后续工具交互中的表现，从而随时间持续改进。

LLM 还需要把输出锚定行动适配到工具环境，以便输出特定格式的文本来使用工具并传递参数。几乎所有工作都通过微调 [253] 或少样本学习 [246] 迫使 LLM 生成特定格式的文本。ToolkenGPT [252] 在这些工作中独树一帜：它在 LLM 的输出嵌入中引入一个特殊 token，使模型能够调用工具；只微调该 token 对应的输出嵌入，就能在调用工具的同时最大限度地保留其语言建模能力。

上述工作聚焦于在静态工具环境中提升 LLM 的工具调用能力，而近期研究则探索如何增强终身工具环境中的工具调用能力。终身工具环境是指 LLM 必须持续把锚定行动适配到不断变化的工具上的工具环境。例如 STE [249] 发现简单的重放策略即可在持续微调中有效缓解灾难性遗忘。类似地，Chen 等人 [271] 专注于微调 LLM 以克服工具文档过时带来的困难。与这些做法不同，LATM [251] 强调构建一个终身工具环境本身，以更好地满足用户需求：它用 GPT-4 开发处理不断增长的用户请求所需的工具，用 GPT-3.5 有效使用这些工具。

#### 10.2.2 网页环境

在网页环境中，基于 LLM 的智能体必须依据用户意图与网页交互。与人类不同，LLM 主要通过 HTML DOM 树 [278] 或可访问性树 [21] 来感知网页。这些格式不仅冗长，而且无法直观呈现网页内容，对 LLM 的输入锚定行动构成重大挑战。为此，AgentOccam [64] 与 Synapse [65] 等工作专注于在纳入提示之前先简化网页，从而提高输入锚定行动的准确性。此外，WebPilot [257]、RLEM [258]、ICAL [260]、AWM [10] 与 Synapse [65] 等研究把先前的轨迹或情景经验并入提示，使 LLM 能增强其输入锚定行动，并在浏览过程中持续改进对网页内容的理解。

与工具环境相比，在网页环境中生成高质量的输出锚定行动更具挑战。智能体可能被与当前网页无关或难以使用的网页交互动作搞糊涂。SteP [256] 与 LASER [259] 提出从提示中移除无关动作描述；同样，AgentOccam [64] 提出只在提示中包含 LLM 能理解的动作。

#### 10.2.3 游戏环境

游戏环境是这三类环境中最复杂的。由于 LLM 具身智能体通常在虚拟环境中运行，我们把其工作环境归类为游戏环境。基于不同游戏环境提供的 API [279], [280]，LLM 输入锚定行动与输出锚定行动的具体要求因环境而异。对输入锚定行动，DEPS [75]、JARVIS-1 [73] 与 VillagerAgent [74] 使用专门的提示帮助 LLM 更深入、更清晰地理解环境；另一条研究路线 [261], [262] 则把环境视为图像，用虚拟语言模型（Virtual Language Models）直接感知复杂环境。这些做法有助于减少用自然语言描述复杂环境时可能产生的信息损失。对输出锚定行动，多数工作让 LLM 通过生成可执行程序与环境交互：这些可执行程序既可直接控制智能体行为 [61], [261]，也可被映射为键盘或鼠标操作而间接控制它 [62], [262]。

由于游戏环境复杂且变化迅速，许多工作从终身学习的视角增强智能体行为的长期一致性与整体能力。Voyager [61] 是 Minecraft 中第一个由 LLM 驱动的具身终身学习智能体，它能生成技能来解决当前任务并存入技能库以解决后续任务。此外，JARVIS-1 [73]、STEVE [261] 与 Cradle [262] 使用额外的记忆模块存储过往经验，从而在后续交互中促成更好的计划生成。

### 10.3 小结

**原文（摘译）**

```text
In this subsection, we categorize environments into three categories and discuss how LLM agents can adapt to each of them. It is important to
note that while some methods are specific to certain environments [12], most of these methods can be transferred to different environments.
For example, the idea of making executable programs to continuously improve agent’s ability [251] can also be applied in web environment. In
such a case, the agent can generate subsequent plans or actions after executing an executable program, rather than after each simple
mouse/keyboard action (e.g., clicking a button), thereby reducing the length of the action history and observation history, which improves the
long-term consistency of the agent’s behavior. Different approaches can also be combined to enhance the lifelong LLM agent’s performance.
```

**译文**

本小节把环境归为三类，并讨论 LLM 智能体如何适配每一类。需要注意，虽然有些方法专用于特定环境 [12]，但其中大多数方法可以迁移到不同环境。例如"生成可执行程序以持续提升智能体能力"这一思路 [251] 同样可用于网页环境：此时智能体在执行完一个可执行程序之后再生成后续计划或动作，而不是在每一次简单的鼠标/键盘动作（如点击一个按钮）之后都生成，从而缩短动作历史与观察历史的长度，提升智能体行为的长期一致性。不同方法也可以组合起来，以提升终身 LLM 智能体的性能。

**表 5**：聚焦于提升 LLM 智能体行动质量的研究汇总。"Focus"一列中：Grounding 指锚定行动，Retrieval 指检索行动，Reasoning 指推理行动。

| Research | Contribution | Grounding | Retrieval | Reasoning |
|---|---|:---:|:---:|:---:|
| GEAR [244] | Use small language models to select tools for LLM. | ! | | |
| ToolLLM [245] | Introduce a tool learning dataset and a tool searching algorithm. | ! | ! | ! |
| EASYTOOL [246] | Employ ChatGPT to transform tool documents into concise instructions. | ! | ! | |
| ART [247] | Revise tool calling trajectories manually and store them for future use. | ! | ! | |
| Xu et al. [248] | Introduce a tool learning dataset. | ! | ! | |
| STE [249] | Generate tool learning data that can fully represent the usage of tools. | ! | ! | |
| Confucius [250] | Employ curriculum learning to help LLM understand difficult tools. | ! | | |
| LATM [251] | Employ GPT-4 to make tools to solve similar problems. | ! | ! | |
| ToolkenGPT [252] | Enable LLM to use tools by only modifying its output embedding layer. | ! | | |
| Toolformer [253] | Introduce the concept of tool learning. | ! | | |
| ToolNet [254] | Organize tools into a directed graph to guide LLM’s tool selection. | ! | | |
| $\pi$-UMi [255] | Split the tool calling process into three parts, each handled by an LLM. | ! | | |
| SteP [256] | Compose handcrafted policies dynamically to solve web tasks. | ! | ! | |
| AgentOccam [64] | Modify web LLM’s action and observation space to improve performance. | ! | | |
| WebPilot [257] | Propose a multi-agent system combining MCTS for web environments. | ! | ! | ! |
| RLEM [258] | Propose a framework allowing LLM to use experience from multiple tasks. | ! | ! | |
| LASER [259] | Model the interactive web tasks as state-space exploration. | ! | ! | ! |
| ICAL [260] | Construct multimodal memory from sub-optimal demonstrations. | ! | ! | ! |
| Synapse [65] | Simplify webpages to include full trajectories in prompts. | ! | ! | |
| DEPS [75] | Propose an LLM based planning framework in Minecraft. | ! | ! | |
| JARVIS-1 [73] | Propose an multimodal agent in Minecraft. | ! | | |
| VillagerAgent [74] | Introduce a multi-agent benchmark and framework in Minecraft. | ! | ! | |
| STEVE [261] | Propose a visionary agent in Minecraft. | ! | ! | ! |
| Cradle [262] | Propose a VLM framework interacting with software via a unified interface. | ! | ! | ! |
| Voyager [61] | Propose the first lifelong LLM agent in Minecraft. | ! | ! | ! |
| GITM [62] | Propose framework integrating LLMs with text memory in Minecraft. | ! | ! | ! |
| Huang et al. [263] | Employ demonstrations to translate plans to admissible actions. | ! | ! | |
| MemoryBank [55] | Propose a LLM memory system allowing continuous memory updates. | ! | | |
| Tree of Thoughts [264] | Arrange problem solving intermediate steps generated by LLM in a tree. | ! | | |
| ReAct [194] | Prompt LLM to generate interleaved verbal reasoning traces and actions. | ! | | |
| Reflexion [58] | Reinforce LLM reasoning through linguistic feedback from previous trials. | ! | | |
| RAP [265] | Propose a framework using LLMs as world model and reasoning agent. | ! | | |
| LLM-MCTS [266] | Employ LLM as both world model and policy that acts on it. | ! | | |
| SwiftSage [267] | Propose an efficient LLM reasoning framework imitating human cognition. | ! | ! | |
| API-Bank [268] | Introduce a tool learning dataset and a data generation method. | ! | | |
| ADaPT [269] | Propose an LLM reasoning algorithm decomposing sub tasks recursively. | ! | | |
| Tree-planner [270] | Employ tree structure to reduce token consumption of LLM reasoning. | ! | | |
| ToolEVO [271] | Inprove the adaptability of LLM in dynamic tool environment. | ! | | |
| DEER [272] | Enable LLM to invoke tools only when appropriate tools are available. | ! | | |
| Raman et al. [273] | Employ error information to enhance LLM planning ability. | ! | | |

---
