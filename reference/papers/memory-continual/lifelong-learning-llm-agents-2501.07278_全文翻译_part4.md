# 基于大语言模型的智能体的终身学习：一份路线图 — 全文中文翻译（第 4/4 卷）

> **译者按**: 本卷承接第 3/4 卷。底本仍是本地存档的 `lifelong-learning-llm-agents-2501.07278.pdf`（1,587,337 字节，46 页，首页水印 `arXiv:2501.07278v2 [cs.AI] 11 Jan 2026`）。「原文（摘译）」按 PDF 原文重新抽取，「译文」为本次规范翻译中逐节核对 PDF 后写定的中文，早期稿 `lifelong-learning-llm-agents-2501.07278_中文翻译.md` 与 `lifelong-learning-llm-agents-2501.07278_全文翻译.md` 的内容已并入本规范译稿。**本卷为第 4/4 卷，含 §11–§16 与参考文献**
>
> 完整译者按（含早期稿与 PDF 不符之处清单、公式与表格的核对方式）见第 1/4 卷。

- **ArXiv**: 2501.07278v2 [cs.AI]
- **作者**: Junhao Zheng\*, Chengming Shi\*, Xidi Cai\*, Qiuke Li\*, Duzhen Zhang, Chenxing Li, Dong Yu, Qianli Ma
- **机构**: 华南理工大学（School of Computer Science and Engineering, South China University of Technology）· MBZUAI（Mohamed bin Zayed University of Artificial Intelligence）· 腾讯 AI Lab（Tencent AI Lab）
- **发表**: 2026-01-11（arXiv v2；PDF 未标注同行评审状态）
- **PDF**: 1,587,337 字节 · 46 页

---

## 11 行动设计：检索行动

**原文（摘译）**

```text
LLM agent needs external information to generate high quality grounding actions and reasoning actions. For grounding actions, LLM’s
generation can be parsed into actions only if it matches the patterns specified by the environment. Simply fine-tuning LLM to force it
generate outputs that conform to environmental constraints is impractical, as this approach not only incurs significant resource costs but
also fails to adapt to the continuously changing action space. Moreover, directly including all possible action descriptions in the prompt
is unfeasible due to the unacceptable context length and the lost in the middle problem [281]. For reasoning actions, comprehensive
external knowledge from semantic memory and accurate historical trajectory from episodic memory are key factors in making correct decisions.
However, text at the scale of the internet cannot be fully included in the context length of an LLM. The lengths of action history and
observation history will also gradually increase with the agent’s activities, eventually exceeding the context length of LLM.

These challenges highlight the critical importance of retrieval actions for lifelong LLM agents. With the retrieval actions, LLM agent can
handle the continuously growing actions history and observation history, which helps maintain the long-term consistency of the LLM’s
behavior. It can also gain real-time knowledge by retrieving from continuously refreshed knowledge sources, leading to better performance
in environment changing continuously [282].

From the lifelong learning perspective, the agent can also retrieval the knowledge gained in previous task to improve its performance on
current task. Moreover, Retrieval action can also improve the interpretability of the agent and its performance on knowledge-intensive task
[283]. We classify the work that allow the agent to retrieval from memory into two parts based on the retrieval source, which are semantic
memory and episodic memory. The retrieval and utilization process of semantic memory can be formulated as bellow.

LLM agent can perform the retrieval action only at the beginning of a trial or before generating each action. Here, we assume that the LLM
agent performs the retrieval action only at the beginning of a trial, which is a common practice in existing research [62], [273].

  m_{T(i)} = retrieve(T(i), M(i))          (8)
  (r^a(i)_t, a(i)_t) = G(E(i), m_{T(i)}, g(i), t)          (9)

where:
● retrieve denotes the retrieval process.
● M is the pre-defined, static database.
● m_{T(i)} is the retrieval memory item corresponding to task T(i), which can be background knowledge or demonstrations.

The retrieval and utilization process of episodic memory is similar to that of semantic memory, while the updating process for episodic memory
can be outlined as follows.

  φ(i) = proces(E(i), τ_{T_i}(i))          (10)
  M(i+1) = update(M(i), φ(i))          (11)

where:
● M(i) is the dynamic database up to task T_i.
● proces denotes the abstraction and transformation of the agent’s trajectory, which can be performed by either an LLM [65] or a human
[260].
● φ(i) represents the processed memory with diverse forms. It could be a corrected or simplified trajectory or a textual summary of the
task.

In Table 6, we summarize the classification results.
```

**译文**

LLM 智能体需要外部信息才能生成高质量的锚定行动与推理行动。就锚定行动而言，LLM 的生成结果只有在符合环境所规定模式时才能被解析为动作。单纯微调 LLM 以迫使其生成符合环境约束的输出并不现实：这种做法不仅带来巨大的资源成本，也无法适应持续变化的动作空间。此外，把所有可能的动作描述直接放进提示也不可行，因为这会导致不可接受的上下文长度以及"中间迷失（lost in the middle）"问题 [281]。就推理行动而言，来自语义记忆的全面外部知识与来自情景记忆的准确历史轨迹，是做出正确决策的关键因素。然而互联网规模级别的文本无法完全装入 LLM 的上下文长度；动作历史与观察历史的长度也会随智能体的活动不断增长，最终超过 LLM 的上下文长度。

这些挑战凸显了检索行动对终身 LLM 智能体的关键重要性。借助检索行动，LLM 智能体可以应付不断增长的动作历史与观察历史，这有助于维持 LLM 行为的长期一致性；它还可以通过从持续刷新的知识源中检索来获得实时知识，从而在持续变化的环境中取得更好的表现 [282]。

从终身学习的视角看，智能体还可以检索此前任务中获得的知识来改善当前任务的表现。此外，检索行动还能提升智能体的可解释性及其在知识密集型任务上的表现 [283]。我们按检索来源把允许智能体从记忆中检索的工作分为两部分：语义记忆与情景记忆。语义记忆的检索与利用过程可形式化如下。

LLM 智能体只可以在一次试验开始时，或在生成每个动作之前执行检索行动。这里我们假设 LLM 智能体只在一次试验开始时执行检索行动，这是既有研究中的常见做法 [62], [273]。

$$m_{T^{(i)}} = \operatorname{retrieve}(T^{(i)}, M^{(i)}) \tag{8}$$

$$(r^a{}^{(i)}_t, a^{(i)}_t) = G(E^{(i)}, m_{T^{(i)}}, g^{(i)}, t) \tag{9}$$

其中：

- $\operatorname{retrieve}$ 表示检索过程；
- $M$ 是预先定义的静态数据库；
- $m_{T^{(i)}}$ 是与任务 $T^{(i)}$ 对应的检索记忆项，可以是背景知识或示例。

情景记忆的检索与利用过程与语义记忆类似，而情景记忆的更新过程可概述如下：

$$\phi^{(i)} = \operatorname{proces}(E^{(i)}, \tau_{T_i}^{(i)}) \tag{10}$$

$$M^{(i+1)} = \operatorname{update}(M^{(i)}, \phi^{(i)}) \tag{11}$$

其中：

- $M^{(i)}$ 是截至任务 $T_i$ 的动态数据库；
- $\operatorname{proces}$ 表示对智能体轨迹的抽象与变换，可由 LLM [65] 或人工 [260] 完成；
- $\phi^{(i)}$ 表示形态多样的已处理记忆，可以是被修正或简化的轨迹，也可以是任务的文本摘要。

表 6 汇总了分类结果。

### 11.1 从语义记忆检索

**原文（摘译）**

```text
Pretrained LLM is often insufficient as an agent’s brain due to two key limitations: the lack of background knowledge and the lack of
demonstrations. These two limitations can be addressed through retrieving from semantic memory, which is an external memory mechanism
storing world knowledge. See Section 8 for further explanation.

11.1.1 Lack of Background Knowledge
The lack of background knowledge is typically manifested in LLM’s inability to select the correct action from all possible actions or to
generate actions that can be understood by the environment. To address this issue, GITM [62] retrieves relevant text from Minecraft Wiki to
provide LLM with the Minecraft world knowledge, enabling LLM to execute actions in a correct order. Both SwiftSage [267] and ToolLLM [245]
use SentenceBERT [285] to retrieve possible actions from a database, helping LLM select the appropriate actions by narrowing the action
space. When the parameters of the action are finite, SentenceBERT can further be used to transform action parameters generated by LLM, which
cannot be understood by the environment, into valid parameters [263], [266].

11.1.2 Lack of Demonstrations
The lack of demonstrations can diminish the quality of the agent’s grounding actions and planning actions. Demonstrations have been proved
to play an important role in LLM performance [11]. However, including irrelevant or outdated demonstrations in the prompt may greatly
compromise the LLM agent’s performance [271]. To verify relevant issues, Re-Prompting [273] and STE [249] use SentenceBERT to select most
similar demonstrations from a demonstrations set.
```

**译文**

预训练 LLM 作为智能体的大脑往往不够用，原因在于两个关键限制：缺少背景知识与缺少示例。这两个限制都可以通过从语义记忆检索来应对——语义记忆是一种存储世界知识的外部记忆机制。更多解释参见第 8 节。

#### 11.1.1 缺少背景知识

缺少背景知识通常表现为 LLM 无法从所有可能动作中选出正确动作，或无法生成环境能理解的动作。为解决该问题，GITM [62] 从 Minecraft Wiki 检索相关文本，为 LLM 提供 Minecraft 世界知识，使其能按正确顺序执行动作。SwiftSage [267] 与 ToolLLM [245] 都使用 SentenceBERT [285] 从数据库中检索可能的动作，通过收窄动作空间帮助 LLM 选择恰当动作。当动作参数是有限取值时，SentenceBERT 还可进一步把 LLM 生成的环境无法理解的动作参数转换为合法参数 [263], [266]。

#### 11.1.2 缺少示例

缺少示例会削弱智能体锚定行动与规划行动的质量。示例已被证明对 LLM 表现有重要作用 [11]。然而把无关或过时的示例放进提示，可能严重损害 LLM 智能体的表现 [271]。为解决相关问题，Re-Prompting [273] 与 STE [249] 使用 SentenceBERT 从示例集中挑选最相似的示例。

### 11.2 从情景记忆检索

**原文（摘译）**

```text
While retrieving from semantic memory can improve agent’s ability by providing additional background knowledge and demonstrations, it can
neither address the lack of ability to leverage past experiences, nor the lack of long-term consistency in LLM. However, these two
limitations can be addressed through retrieving from episodic memory. Different from semantic memory, episodic memory mainly stores past
experience. See Section 7 for further explanation.

11.2.1 Lack of Ability to Leverage Past Experiences
Overcoming the lack of ability to leverage past experiences is a key characteristic of a lifelong LLM agent. Leveraging past experience,
LLM agent can gradually improve itself during interactions with the environment. Current research utilizing past experiences can be broadly
classified into two categories, both aimed at enhancing the agent’s capabilities from a lifelong learning perspective. The first category
involves storing the agent’s trajectory in a database after it completes a task successfully [62], [260]. When a new task arises, the agent
retrieves similar task trajectories from the database and incorporates them into the prompt. This category of research improve the quality of
agent’s reasoning actions. The second category focuses on representing the agent’s task-solving steps as executable programs [61], [73],
[251], [262]. These programs are primarily composed of the acceptable actions defined by the environment and can be seen as high-level
actions generated by the agent. When facing a new task, the agent can either directly reuse these programs or combine them to address the new
challenge. This category research expands the action space of the environment and improves the grounding ability of agents.

11.2.2 Lack of Long-Term Consistency
The lack of long-term consistency primarily arises from the fact that the context length of LLMs is finite, preventing them from
incorporating the entire observation and action history into the prompt. Improving the long-term consistency can make the agent more similar
to humans. MemoryBank [55] not only retrieve the summary of past conversations to keep current consistent with the chatting history,
improving the performance of LLM in lifelong interaction scenarios.

11.3 Summary
In this subsection, we discuss the crucial role of retrieval actions for lifelong LLM agents. Most existing LLM agent research only focuses
on retrieval from either semantic memory or episodic memory. However, it is worth noting that retrieving from both semantic and episodic
memory can further improve the agent’s performance. This approach mirrors how humans use long-term and short-term memory. Additionally,
lifelong LLM agent can also leverage well-established techniques from the RAG field, such as iterative retrieval [286]–[288] or constructing
higher-quality retrieval sources continuously [289], to improve the quality of the retrieved content.
```

**译文**

从语义记忆检索可以通过提供额外的背景知识与示例来提升智能体能力，但它既不能解决"无法利用过往经验"的问题，也不能解决 LLM 缺乏长期一致性的问题。而这两个限制都可以通过从情景记忆检索来应对。与语义记忆不同，情景记忆主要存放过往经验，更多解释参见第 7 节。

#### 11.2.1 缺少利用过往经验的能力

克服"无法利用过往经验"这一缺陷，是终身 LLM 智能体的一项关键特征。借助过往经验，LLM 智能体可以在与环境交互的过程中逐步自我改进。当前利用过往经验的研究大致可分为两类，二者都以终身学习视角提升智能体能力。第一类是在智能体成功完成任务后，把其轨迹存入数据库 [62], [260]；当新任务出现时，智能体从数据库中检索相似的任务轨迹并纳入提示。这类研究提升了智能体推理行动的质量。第二类则把智能体解决问题的步骤表示为可执行程序 [61], [73], [251], [262]：这些程序主要由环境定义的可接受动作构成，可视为智能体生成的高层动作；面对新任务时，智能体既可直接复用这些程序，也可将其组合起来应对新挑战。这类研究扩展了环境的动作空间，并提升了智能体的锚定能力。

#### 11.2.2 缺少长期一致性

缺乏长期一致性主要源于 LLM 的上下文长度有限，无法把完整的观察历史与动作历史纳入提示。提升长期一致性可以让智能体更接近人类。MemoryBank [55] 不仅检索过往对话的摘要，使当前回复与聊天历史保持一致，还提升了 LLM 在终身交互场景中的表现。

#### 11.3 小结

本小节讨论检索行动对终身 LLM 智能体的关键作用。多数既有 LLM 智能体研究只关注从语义记忆或从情景记忆二者之一检索。但值得注意的是，同时从语义记忆与情景记忆检索可以进一步提升智能体表现，这与人类同时使用长期记忆与短期记忆的方式相呼应。此外，终身 LLM 智能体还可以借用 RAG 领域成熟的技术，如迭代检索 [286]–[288]，或持续构建更高质量的检索源 [289]，以提升所检索内容的质量。

**表 6**：聚焦于增强 LLM 智能体检索行动的研究汇总。该表按检索来源与主要关注点对研究分类。面向语义记忆的检索，研究主要为补充环境信息提供额外的背景知识或示例；面向情景记忆的检索，关注点是提升智能体利用过往经验的能力与增强其长期一致性。

| Retrieval Source | Focus | Research |
|---|---|---|
| Semantic Memory | Background Knowledge | GITM [62], SwiftSage [267], ToolLLM [245], Huang et al. [263], LLM-MCTS [266], AMOR [284] |
| Semantic Memory | Demonstrations | Re-Prompting [273], STE [249] |
| Episodic Memory | Ability to leverage past experiences | ICAL [260], GITM [62], Voyager [61], LATM [251], JARVIS-1 [73], Cradle [262], ART [247], Xu et al. [248], Synapse [65] |
| Episodic Memory | Long-Term Consistency | MemoryBank [55], Cradle [262] |

---

## 12 行动设计：推理行动

**原文（摘译）**

```text
The final category of actions is reasoning actions. An LLM agent can gain deeper insights from the content loaded into its working memory.
After pretraining, the LLM is capable of performing basic reasoning using techniques such as chain-of-thought [218]. However, its reasoning
ability is insufficient to handle more complex reasoning tasks within the agent’s environment. There are two primary reasons for this
limitation. First, the environment in which the LLM operates is relatively complex, making it difficult for the LLM to perform high-quality
reasoning based solely on the knowledge acquired during pretraining. Second, the reasoning capabilities of the LLM itself are inherently
limited. For instance, a pretrained LLM is unlikely to recognize errors in prior reasoning steps without techniques like reflection,
resulting in incorrect conclusions.

To address these challenges, numerous research on LLM agents have focused on improving the quality of reasoning actions through carefully
designed prompts or novel frameworks. Some of this research addresses the issue from the perspective of lifelong learning, allowing the LLM
to refine its current reasoning behavior by building upon prior reasoning outcomes or trajectories. These approaches enable the agent to
improve its reasoning ability gradually across different trials within a single episode, or over longer periods across multiple episodes.
Based on this, we classify the agent’s reasoning actions into intra-episodic reasoning actions and inter-episodic reasoning actions. We
summary the classification result in Table 7.
```

**译文**

行动的最后一类是推理行动。LLM 智能体可以从装载进工作记忆的内容中获得更深的洞见。预训练之后，LLM 已能借助思维链（chain-of-thought）等技术 [218] 执行基础推理。然而其推理能力尚不足以处理智能体环境内更复杂的推理任务，原因主要有二。其一，LLM 所处的环境相对复杂，仅凭预训练期间获得的知识难以完成高质量推理。其二，LLM 自身的推理能力存在内在上限：例如一个预训练 LLM 若没有反思（reflection）之类的技术，通常无法识别先前推理步骤中的错误，从而得出错误结论。

为应对这些挑战，LLM 智能体领域的大量研究通过精心设计的提示或新框架提升推理行动的质量。其中一些研究从终身学习的视角切入，让 LLM 在既有推理结果或轨迹之上继续精炼当前的推理行为。这些方法使智能体能够在单一情景内的不同试验之间、或跨多个情景的更长时间跨度上逐步提升推理能力。据此，我们把智能体的推理行动划分为情景内推理行动与情景间推理行动，分类结果汇总于表 7。

### 12.1 情景内推理行动

**原文（摘译）**

```text
Intra-episodic reasoning actions refer to reasoning actions that leverage the experiences within the same episode. Based on whether these
research stimulate the LLM’s intrinsic reasoning ability within the same trial or progressively enhance its reasoning ability across
different trials, we further categorize the articles into two groups.

12.1.1 Single Trial
On the one hand, nearly all research encourages the LLM agent to perform reasoning in the ReAct [194] style within a single trial. ReAct
allows the LLM to continuously refine its reasoning process based on real-time feedback from the environment, ultimately leading to more
accurate plans or decisions. On the other hand, many research break down reasoning into several key steps, assigning different LLMs to handle
each step. For instance, $\pi$-UMi [255] fine-tunes two LLMs, with one responsible for planning and the other for summarization. Similarly,
API-Bank [268] employs five LLMs to handle each state of the reasoning process, ultimately generating high-quality tool-learning training data.
These research improve the reasoning action quality of an agent or an agent system.

Additionally, many research enhance the reasoning ability of LLM agents in complex environments by introducing environment-specific strategies.
For example, LASER [259] models the process as state-space exploration and reduces the difficulty of reasoning by only allowing the LLM to
transition between adjacent states. Similarly, SteP [256] enhances the LLM’s reasoning ability in complex environments by dynamically
composing handcrafted policies, with each policy serving as a method for extracting information from a specified complex environment.

12.1.2 Across Trials
Many research further improve the agent reasoning ability across different trials by mimicking human reasoning process. These research
enable agent to make use of experience not only from current trial, but also from previous trials. Agents are also instructed to perform
reasoning in ReAct style. Reflexion [58] is one of the most representative research. It enables LLM to engage in self-reflection by reviewing
past failed trials. This reflective process helps the agent refine its reasoning, ultimately leading to more accurate results in future trials.
The action generation process when Reflexion is applied can be formulated as bellow. LLM agent will reflect on its past trajectories at the
start of each new trial, repeating this process as needed until it successfully achieves the given goals.

  reflection = reflect(τ′)          (12)
  (r^a_t, a_t) = G(E, g, reflection, t)          (13)

where:
● τ′ is the previous full-length trajectories of the past trials.
● reflect denotes the process of extracting valuable insights from past trials.
● reflection is the verbal experience feedback for past trials.

Another line of research make use of the incomplete trails. These research typically use tree structures to manage each incomplete trial.
During the reasoning process, each path from the root node to a leaf node can be viewed as an incomplete trial. With the help of the tree
structure, LLM agent can perform higher-level operations such as lookahead and backtracking, continuously improving the quality of reasoning
actions across multiple trials [264], [270]. Also thanks to the tree structure, many classical tree search algorithms, such as Breadth-first
search, Depth-first search [264], and Best-first search [290], can be seamlessly integrated into the reasoning process. Furthermore, many
research use Monte Carlo Tree Search (MCTS) to enhance the reasoning ability of agents operating in complex environments [257], [265], [266],
[271]. MCTS enables the agent to more effectively explore and exploit the complex environment, ultimately leading to the formulation of a
correct plan through reasoning actions.
```

**译文**

情景内推理行动是指利用同一情景内部经验的推理行动。根据这些研究是激发 LLM 在同一次试验内的内在推理能力，还是跨不同试验逐步增强其推理能力，可进一步分成两组。

#### 12.1.1 单次试验

一方面，几乎所有研究都鼓励 LLM 智能体在单次试验内以 ReAct [194] 的方式进行推理。ReAct 让 LLM 基于环境的实时反馈不断精炼其推理过程，最终给出更准确的计划或决策。另一方面，许多研究把推理拆解为若干关键步骤，指派不同的 LLM 承担每一步。例如 $\pi$-UMi [255] 微调两个 LLM，一个负责规划，另一个负责摘要；API-Bank [268] 则用五个 LLM 处理推理过程的各个状态，最终生成高质量的工具学习训练数据。这些研究提升了智能体或智能体系统的推理行动质量。

此外，许多研究通过引入环境专属策略来增强 LLM 智能体在复杂环境中的推理能力。例如 LASER [259] 把过程建模为状态空间探索，只允许 LLM 在相邻状态之间转移，从而降低推理难度；类似地，SteP [256] 通过动态组合手工策略来增强 LLM 在复杂环境中的推理能力，每个策略都是从某个特定复杂环境中提取信息的方法。

#### 12.1.2 跨多次试验

许多研究进一步通过模仿人类推理过程，提升智能体跨不同试验的推理能力。这些研究让智能体不仅利用当前试验的经验，也利用此前试验的经验；智能体同样被要求以 ReAct 方式进行推理。Reflexion [58] 是最具代表性的工作之一：它让 LLM 通过复盘过往失败试验进行自我反思，这一反思过程帮助智能体精炼推理，最终在未来试验中取得更准确的结果。应用 Reflexion 时的动作生成过程可形式化如下。LLM 智能体在每次新试验开始时反思其过往轨迹，按需重复该过程，直至成功达成给定目标。

$$\operatorname{reflection} = \operatorname{reflect}(\tau') \tag{12}$$

$$(r^a_t, a_t) = G(E, g, \operatorname{reflection}, t) \tag{13}$$

其中：

- $\tau'$ 是过往试验的完整长度轨迹；
- $\operatorname{reflect}$ 表示从过往试验中提取有价值洞见的过程；
- $\operatorname{reflection}$ 是针对过往试验的语言化经验反馈。

另一条研究路线利用不完整轨迹。这类研究通常用树结构管理每一次不完整试验：在推理过程中，从根节点到某个叶节点的每条路径都可视为一次不完整试验。借助树结构，LLM 智能体可以执行前瞻（lookahead）与回溯（backtracking）等更高层操作，跨多次试验持续提升推理行动的质量 [264], [270]。同样得益于树结构，许多经典树搜索算法——如广度优先搜索、深度优先搜索 [264] 与最佳优先搜索 [290]——可以无缝整合进推理过程。此外，许多研究使用蒙特卡洛树搜索（MCTS）来增强在复杂环境中运行的智能体的推理能力 [257], [265], [266], [271]。MCTS 让智能体更有效地探索与利用复杂环境，最终通过推理行动制定出正确的计划。

### 12.2 情景间推理行动

**原文（摘译）**

```text
Inter-episodic reasoning actions refer to reasoning actions that use the experiences from different episodic. These experiences
accumulate gradually as the LLM agent interacts with the lifelong environment. Experiences can take many forms, such as successful
reasoning trajectories [62], [260], [273], executable code [61], or textual summary [55], [262]. These experiences are typically stored in
an additional database. When encountering a new task, the LLM agent first retrieves the most relevant experiences and add them to the
working memory, then uses these experiences to inform its reasoning process. Specially, AMOR [284] leverages feedback from previous
tasks to fine-tune the model, improving its reasoning actions quality under specific environments.

Additionally, some research focus on how to enable LLM agent to explore complex environment employs curriculum learning to arrange
different tasks. Additionally, some research focus enabling LLM agent to explore complex environment employ curriculum learning to better
make use of the past experiences. These research [61], [261] arrange the task from easy to difficult, providing a steady stream of new
tasks or challenges. Through curriculum learning, LLM agent can gradually master reasoning action techniques throughout the lifelong
exploration process.
```

**译文**

情景间推理行动是指使用来自不同情景的经验的推理行动。随着 LLM 智能体与终身环境交互，这些经验逐渐累积。经验可以有多种形态，例如成功的推理轨迹 [62], [260], [273]、可执行代码 [61] 或文本摘要 [55], [262]，通常存放在一个额外的数据库中。遇到新任务时，LLM 智能体先检索最相关的经验并加入工作记忆，再用这些经验来指导其推理过程。特别地，AMOR [284] 利用此前任务的反馈微调模型，提升其在特定环境下的推理行动质量。

此外，一些研究关注如何让 LLM 智能体探索复杂环境，采用课程学习（curriculum learning）来安排不同任务；还有一些研究关注如何让 LLM 智能体探索复杂环境、更好地利用过往经验。这些研究 [61], [261] 把任务由易到难地排列，提供持续不断的新任务或挑战。通过课程学习，LLM 智能体能在整个终身探索过程中逐步掌握推理行动技巧。

### 12.3 小结

**原文（摘译）**

```text
In this subsection, we discuss the primary method of improve the reasoning ability of LLM agent in lifelong environment. Current research
mostly employ experience from previous trails or episodic to improve the reasoning ability of agent continuously. However, existing research,
particularly that which uses tree structures [264], [270], [286], [290], often overlooks the dynamic nature of complex environments and
assumes that any state in the online reasoning process is retraceable. We would like to point out that this is unrealistic in practice. For
instance, in a web environment, payments can be irreversible. Future research should explore how to facilitate the lifelong accumulation of
reasoning techniques in more realistic settings, such as those characterized by irreversible actions.
```

**译文**

本小节讨论在终身环境中提升 LLM 智能体推理能力的主要方法。当前研究大多利用此前试验或情景中的经验来持续提升智能体的推理能力。然而既有研究——尤其是使用树结构的研究 [264], [270], [286], [290]——往往忽视了复杂环境的动态本质，并假定在线推理过程中的任何状态都可回溯。我们想指出，这在实践中并不现实：例如在网页环境中，支付可能是不可逆的。未来研究应当探索如何在更贴近现实的设定中（如存在不可逆动作的场景）促成推理技巧的终身积累。

**表 7**：聚焦于增强 LLM 智能体推理行动的研究汇总。该表按时间跨度分类。对在单个情景内提升智能体推理能力的研究，又分为两类：在同一次试验内激发 LLM 内在推理能力的，以及跨多次试验逐步增强推理能力的。

| Focus | Research |
|---|---|
| Intra-Episodic — Single Trial | ReAct [194], $\pi$-UMi [255], API-Bank [268], LASER [259], SteP [256] |
| Intra-Episodic — Across Trials | Reflexion [58], Tree of Thoughts [264], Tree-planner [270], RAP [265], LLM-MCTS [266], WebPilot [257], ToolEVO [271] |
| Inter-Episodic | ICAL [260], GITM [62], Raman et al. [273], Voyager [61], Cradle [262], MemoryBank [55], STEVE [261] |

---

## 13 终身 LLM 智能体的评估

**原文（摘译）**

```text
Evaluation metrics, datasets, and benchmarks are critical components of research on lifelong LLM agents. Compared to traditional LLM
agents, lifelong LLM agents can retain useful historical experiences through interactions with the environment. These experiences enable
LLM agents to achieve better performance on both past and future tasks. As a result, many evaluation metrics are designed to demonstrate
the superiority of lifelong learning methods by measuring the LLM’s performance on tasks. However, to effectively compare different
lifelong learning methods, having robust evaluation metrics alone is insufficient. Reliable datasets and highly realistic and reproducible
benchmarks also indispensable. In this section, we will briefly introduce the widely used evaluation metrics in one subsection, followed by a
discussion of the datasets and benchmarks in another.
```

**译文**

评估指标、数据集与基准是终身 LLM 智能体研究的关键组成。与传统 LLM 智能体相比，终身 LLM 智能体能够通过与环境的交互保留有用的历史经验，这些经验让 LLM 智能体在过往任务与未来任务上都取得更好的表现。因此许多评估指标被设计为通过测量 LLM 在任务上的表现来展示终身学习方法的优势。然而要有效比较不同的终身学习方法，仅有稳健的评估指标还不够，可靠的数据集与高度真实且可复现的基准同样不可或缺。本节先在一个小节中简要介绍广泛使用的评估指标，再在另一个小节中讨论数据集与基准。

### 13.1 评估指标

**原文（摘译）**

```text
The evaluation metrics of lifelong LLM agents primarily assess their lifelong learning ability from three perspectives: (1) the overall
accuracy of all tasks, (2) the stability of history tasks (3) the plasticity of future tasks. The performance of LLM agent can be measured
by different metrics from different aspects, such as accuracy, pass rate, and win rate [245]. Here, we assume that the agent’s performance
can be converted into a scalar obtained by aggregating various metrics. Following 3.1, we denote the performance of the LLM agent on
task i as J_{i;t} after completing t tasks [1].

There are two evaluation metrics that measure the lifelong learning ability of LLM agent from the first perspective, which are average
performance (AP) and average incremental performance (AIP). The difference between AP and AIP is that, AIP captures the historical variation
when experiencing each task.

  AP_t = (1/t) Σ_{i=1}^{t} J_{t;i}          (14)
  AIP = (1/T) Σ_{t=1}^{T} AP_t          (15)

Other two metrics, forgetting measure (FGT) and backward transfer (BWT) measure lifelong learning ability of LLM agent from the
perspective of stability. FGT evaluates the average accuracy drop of each old task, representing that whether useful experience are
maintained successfully. BWT evaluates the average accuracy improvement of each old tasks, representing whether the experience gained after
the LLM agent encountered a given task benefits that task.

  FGT_t = (1/(t-1)) Σ_{i=1}^{t-1} ( max_{j ∈ {i,i+1,…,t}} (J_{j;i} - J_{t;i}) )          (16)
  BWT_t = (1/(t-1)) Σ_{i=1}^{t-1} (J_{t;i} - J_{i;i})          (17)

There is also a metric called forward transfer (FWT) that calculate lifelong learning ability of LLM agent from the third perspective. It
represents whether the gained experience is useful to future tasks.

  FWT_t = (1/(t-1)) Σ_{i=2}^{t} (J_{i;i} - J̃_i)          (18)

where J̃_i is the performance of a LLM agent that has no experience.
```

**译文**

终身 LLM 智能体的评估指标主要从三个视角衡量其终身学习能力：(1) 全部任务上的总体准确率，(2) 历史任务的稳定性，(3) 未来任务的可塑性。LLM 智能体的表现可以用不同方面的不同指标衡量，如准确率、通过率与胜率 [245]。这里我们假定智能体的表现可以转换为由各种指标聚合得到的标量。沿用 3.1 节的记法，我们把 LLM 智能体在完成任务 $t$ 个之后于任务 $i$ 上的表现记为 $J_{i;t}$ [1]。

从第一个视角衡量终身学习能力的指标有两个：平均性能（average performance，AP）与平均增量性能（average incremental performance，AIP）。AP 与 AIP 的差别在于，AIP 捕捉了经历每个任务时的历史变化。

$$AP_t = \frac{1}{t} \sum_{i=1}^{t} J_{t;i} \tag{14}$$

$$AIP = \frac{1}{T} \sum_{t=1}^{T} AP_t \tag{15}$$

另外两个指标——遗忘度量（forgetting measure，FGT）与后向迁移（backward transfer，BWT）——从稳定性的视角衡量终身学习能力。FGT 评估每个旧任务的平均准确率下降幅度，代表有用经验是否被成功保持；BWT 评估每个旧任务的平均准确率提升幅度，代表 LLM 智能体在遇到某个任务之后获得的经验是否对该任务有益。

$$FGT_t = \frac{1}{t-1} \sum_{i=1}^{t-1} \left( \max_{j \in \{i, i+1, \cdots, t\}} \left( J_{j;i} - J_{t;i} \right) \right) \tag{16}$$

$$BWT_t = \frac{1}{t-1} \sum_{i=1}^{t-1} \left( J_{t;i} - J_{i;i} \right) \tag{17}$$

还有一个指标叫前向迁移（forward transfer，FWT），从第三个视角计算终身学习能力，代表所获得的经验对未来任务是否有用。

$$FWT_t = \frac{1}{t-1} \sum_{i=2}^{t} \left( J_{i;i} - \tilde{J}_i \right) \tag{18}$$

其中 $\tilde{J}_i$ 是没有任何经验的 LLM 智能体的表现。

### 13.2 数据集与基准

**原文（摘译）**

```text
In this subsection, we introduce the benchmarks and datasets commonly used to evaluate the lifelong learning capabilities of LLM agents.
We categorize these benchmarks and datasets into two groups: the first focuses on assessing the ability of LLM agents to perform continual
learning in isolated, simple scenarios, while the second evaluates their performance in more integrated and complex scenarios.

The first group of datasets and benchmarks is typically used to evaluate the lifelong learning ability of LLMs in simple scenarios.
During the pretraining process, LLMs not only acquire knowledge but also develop specific skills, such as instruction following, machine
translation, question answering, and code generation, through targeted corpora. Since the benchmarks and datasets in simple scenarios
typically focus only on changes in a specific skill during the lifelong learning process, LLM agents only need to achieve lifelong learning
in that skill to perform well on these benchmarks and datasets.

Many traditional continual learning benchmarks and datasets belong to the first group. For example, CITB [51], GLUE [291], SuperGLUE [292],
NaturalInstruction [293] and SuperNI [294] mainly concern the instruction following ability of LLM agent. WMT [295], TED Talks [296] and CLLE
[297] concern the machine translation aspect. There also exists benchmarks and datasets that concern the change of internal knowledge of LLM
during the lifelong learning process, such as zsRE [298], FEVER [299], CounterFact [300], Concept-1K [301] and Biography [302].

The second groups of datasets and benchmarks used to evaluation the lifelong learning ability of LLMs in complex scenarios. These
benchmarks and datasets closely reflect real-world scenarios, assessing the performance of LLM agents based on their ability to fulfill
practical user requests. To succeed, LLM agents must achieve lifelong learning across multiple skills, effectively utilize knowledge from
previous tasks, and seamlessly integrate capabilities such as reasoning, planning, multi-turn dialogue, knowledge retrieval, and tool usage.

Many benchmarks and datasets that evaluate the performance of LLM agent under special environment belong to the second group. For example,
ToolBench [245], [248], StableToolBench [275], APIBench [276], ToolAlpaca [277], API-Bank [268] evaluate LLM agent’s performance in tool
environment. WebArena [21], WebShop [278], WorkArena [23], VisualWebArena [19], VideoWebArena [18], AgentBench [22], Visualagentbench [20]
evaluate its performance under more challenge environment, such as web environment and game environment.
```

**译文**

本小节介绍常用于评估 LLM 智能体终身学习能力的基准与数据集。我们把它们归为两组：第一组聚焦于评估 LLM 智能体在孤立、简单场景中执行持续学习的能力；第二组评估其在更集成、更复杂场景中的表现。

第一组数据集与基准通常用于评估 LLM 在简单场景中的终身学习能力。在预训练过程中，LLM 不仅获取知识，也通过有针对性的语料培养出指令遵循、机器翻译、问答、代码生成等具体技能。由于简单场景下的基准与数据集通常只关注终身学习过程中某一具体技能的变化，LLM 智能体只需在该技能上实现终身学习，就能在这些基准与数据集上取得好成绩。

许多传统持续学习基准与数据集属于第一组。例如 CITB [51]、GLUE [291]、SuperGLUE [292]、NaturalInstruction [293] 与 SuperNI [294] 主要关注 LLM 智能体的指令遵循能力；WMT [295]、TED Talks [296] 与 CLLE [297] 关注机器翻译方面。此外还有一些基准与数据集关注 LLM 内部知识在终身学习过程中的变化，如 zsRE [298]、FEVER [299]、CounterFact [300]、Concept-1K [301] 与 Biography [302]。

第二组数据集与基准用于评估 LLM 在复杂场景中的终身学习能力。这些基准与数据集紧密贴合真实场景，依据 LLM 智能体完成实际用户请求的能力来评估其表现。要取得成功，LLM 智能体必须在多种技能上实现终身学习，有效利用来自此前任务的知识，并无缝整合推理、规划、多轮对话、知识检索与工具使用等能力。

许多在特殊环境下评估 LLM 智能体表现的基准与数据集属于第二组。例如 ToolBench [245], [248]、StableToolBench [275]、APIBench [276]、ToolAlpaca [277]、API-Bank [268] 评估 LLM 智能体在工具环境中的表现；WebArena [21]、WebShop [278]、WorkArena [23]、VisualWebArena [19]、VideoWebArena [18]、AgentBench [22]、VisualAgentBench [20] 评估其在更具挑战性的环境（如网页环境与游戏环境）中的表现。

---

## 14 终身 LLM 智能体的应用

**原文（摘译）**

```text
In the digital age, LLM-based agents play an increasingly significant role in both everyday life and professional settings. Driven by
advances in the lifelong learning paradigm, these agents continuously adapt and optimize their functionalities to meet users’ evolving
needs. The applications of these lifelong agents can be broadly categorized into two areas: daily application and domain-specific
application. A summary of the related research appears in Figure 16.
```

**译文**

在数字时代，基于 LLM 的智能体在日常生活与专业场景中扮演着越来越重要的角色。在终身学习范式推进的驱动下，这些智能体持续调整并优化自身功能，以满足用户不断演进的需求。这些终身智能体的应用大致可分为两大类：日常应用与领域专属应用。相关研究汇总见图 16。

### 14.1 日常应用

**原文（摘译）**

```text
In the context of human daily life, LLM agents significantly enhance people’s work, life, and entertainment experiences through continuous
learning and adaptation. These intelligent agents not only comprehend user needs but also dynamically adjust their functionalities to
better serve users’ everyday activities. Specifically, daily applications can be categorized into several key scenarios as follows:

In work scenarios. Agents play a variety of key roles that significantly enhance work and learning efficiency. For example, on web pages
[21], [64]–[67], [69], [278], [303], agents continuously optimize search algorithms and content recommendations through lifelong
learning, helping users find relevant information and resources more efficiently. In knowledge management, LLM-based agents effectively
organize and retrieve information [55], [62], [245], [267], [285]–[289], assisting users in quickly accessing the knowledge they need,
promoting information sharing, and supporting decision-making.

In life scenarios. Lifelong agents have the potential to enhance the convenience and comfort of daily life. In terms of communication,
LLM-based agents, integrating lifelong learning approaches such as role-playing [134], [307]–[310] and long-context text understanding
[193], [336]–[340], can engage in continuous interactions with users, gradually comprehending their personalities and preferences. This
enables the provision of a more natural and emotionally resonant conversational experience [187]–[189], [191], [304]–[306]. As
personalized assistants, these agents can also assist users in completing daily household tasks based on their environments [311]–[313],
such as automatically adjusting air conditioning, lighting, and cleaning, thereby improving the overall user experience.

In entertainment scenarios. Agents also play a significant role. For instance, in gaming, Minecraft, as an open-world simulation game, has
emerged as a primary choice for testing agents within the gaming environment [61], [62], [73], [75], [261], [314], [315]. Specifically,
Voyager [61], which is the first lifelong agent in Minecraft, is capable of autonomous exploration of unknown worlds without human
intervention, utilizing a feedback mechanism. JARVIS-1 [73] enhances its understanding of the environment through self-reflection and
self-explanation, incorporating previous plans into its prompts. Additionally, the entertainment media industry is undergoing an
intelligent transformation. By continuously gathering the latest information from users, it recommends relevant high-quality movies and
music to them [316]–[318].
```

**译文**

在人类日常生活语境下，LLM 智能体通过持续学习与适应显著提升人们在工作、生活与娱乐中的体验。这些智能体不仅理解用户需求，还动态调整自身功能，以更好地服务用户的日常活动。具体而言，日常应用可分为以下若干关键场景：

**工作场景**。智能体扮演多种关键角色，显著提升工作与学习效率。例如在网页上 [21], [64]–[67], [69], [278], [303]，智能体通过终身学习持续优化搜索算法与内容推荐，帮助用户更高效地找到相关信息与资源。在知识管理上，基于 LLM 的智能体有效地组织并检索信息 [55], [62], [245], [267], [285]–[289]，帮助用户快速获取所需知识，促进信息共享并支撑决策。

**生活场景**。终身智能体有潜力提升日常生活的便利性与舒适度。在交流方面，整合了角色扮演 [134], [307]–[310] 与长上下文文本理解 [193], [336]–[340] 等终身学习方法的 LLM 智能体，能与用户持续交互，逐步理解其个性与偏好，从而提供更自然、更富情感共鸣的对话体验 [187]–[189], [191], [304]–[306]。作为个性化助理，这些智能体还可以依据用户所处环境协助完成日常家务 [311]–[313]，如自动调节空调、照明与清洁，从而改善整体用户体验。

**娱乐场景**。智能体同样扮演重要角色。例如在游戏领域，Minecraft 作为开放世界模拟游戏，已成为在游戏环境中测试智能体的主要选择 [61], [62], [73], [75], [261], [314], [315]。具体而言，Voyager [61] 作为 Minecraft 中第一个终身智能体，借助反馈机制能够自主探索未知世界而无需人工干预；JARVIS-1 [73] 通过自我反思与自我解释增强对环境的理解，把先前的计划纳入提示。此外，娱乐媒体产业正在经历智能化转型：通过持续收集用户的最新信息，为其推荐相关的高质量影视与音乐 [316]–[318]。

### 14.2 领域专属应用

**原文（摘译）**

```text
In domain-specific applications, lifelong agents demonstrate remarkable adaptability and expertise, providing customized solutions across
various industries. These intelligent agents continuously accumulate industry knowledge and user feedback through lifelong learning, thereby
enhancing their effectiveness in specific fields.

In the education domain, LLM-based agents facilitate deep understanding of knowledge by simulating classroom environments and
teacher-student interactions [319], [321]–[323], [341], as well as offering personalized learning support and resources [322], [342]. For
teachers, the introduction of agents can assist in grading assignments, collecting class materials, and acting as an assistant to address
students’ questions [343], [344]. For students, one of the main advantages of using large language models like ChatGPT in education is their
ability to help students complete assignments more efficiently and provide personalized learning experiences [320], [345]–[347]. Additionally,
a lifelong agent can also serve as a teacher to instruct other models [311], [348], [349].

In the law domain, these agents can analyze legal documents and cases to provide users with legal advice and compliance recommendations
[326], as well as assist in legal decision-making and drafting [324], [325], [350]–[352].

In the medical domain, LLM-based agents also have broad applications [329], [353]–[356]. Some methods assist doctors in diagnostic and
treatment decision-making [327], [328], [331]. By using tools [330], [357], agents enable the system to interact with patients, enhancing
the quality and efficiency of healthcare services.

Furthermore, in other industries, lifelong agents can adapt to new real-world tasks through continuous learning, thereby reducing labor
costs [332]–[335].
```

**译文**

在领域专属应用中，终身智能体展现出卓越的适应性与专业能力，为各行各业提供定制化解决方案。这些智能体通过终身学习持续积累行业知识与用户反馈，从而增强其在特定领域中的效能。

在教育领域，基于 LLM 的智能体通过模拟课堂环境与师生互动 [319], [321]–[323], [341] 促进对知识的深入理解，也提供个性化学习支持与资源 [322], [342]。对教师而言，引入智能体可以协助批改作业、收集课堂资料，并充当助手回答学生提问 [343], [344]。对学生而言，在教育中使用 ChatGPT 这类大语言模型的主要优势之一，是能帮助学生更高效地完成作业并提供个性化学习体验 [320], [345]–[347]。此外，终身智能体还可以充当教师去指导其他模型 [311], [348], [349]。

在法律领域，这些智能体可以分析法律文书与案件，为用户提供法律建议与合规建议 [326]，并辅助法律决策与文书起草 [324], [325], [350]–[352]。

在医疗领域，基于 LLM 的智能体同样有广泛应用 [329], [353]–[356]。一些方法协助医生进行诊断与治疗决策 [327], [328], [331]。通过使用工具 [330], [357]，智能体使系统得以与患者交互，提升医疗服务的质量与效率。

此外，在其他行业，终身智能体可以通过持续学习适应新的现实任务，从而降低人力成本 [332]–[335]。

**图 16**。终身学习 LLM 智能体的主要应用领域概览。这些应用大致分为日常用例（涵盖工作、生活与娱乐场景）与领域专属实现（如教育、法律与医疗）。通过持续适应用户需求并调用积累的知识，终身智能体在多种语境中改善用户体验、决策过程与运营效率。

**图 16 中的应用分类明细**（按 PDF 图内文字照录）：

| 分类 | 子类 | 代表工作 |
|---|---|---|
| Daily Application（日常应用） | Work Scenarios（工作场景）— Web Applications | WebAgent [66], Mind2Web [67], WebArena [21], Webgum [69], WebShop [278], WebGPT [303], Synapse [65], Agentoccam [64] 等 |
| Daily Application | Work Scenarios — Knowledge Management（知识管理） | SWIFTSAGE [267], ToolLLM [245], Sentence-BERT [285], Memorybank [55], GITM [62], Kim et al. [286], Feng et al. [287], Ye et al. [288] 等 |
| Daily Application | Life Scenarios（生活场景）— Chat Agents（聊天智能体） | ChatLLM [304], AutoGen [188], Caire [305], Cheerbots [306], PPDPP [189], Xu et al. [191], Mitsui et al. [187] 等 |
| Daily Application | Life Scenarios — Role Playing（角色扮演） | ChatEval [307], RoleLLM [308], Character-LLM [134], MMRole [309], ECHO [310] 等 |
| Daily Application | Life Scenarios — Personalized Assistants（个性化助理） | PET [311], Gramopadhye et al. [312], chen et al. [313] 等 |
| Daily Application | Entertainment Scenarios（娱乐场景）— Game | Voyager [61], GITM [62], DEPS [75], Plan4MC [314], Jarvis-1 [73], STEVE [261], Nottingham et al. [315] 等 |
| Daily Application | Entertainment Scenarios — Media（媒体） | Mediagpt [316], Databricks [317], Steck et al. [318] 等 |
| Domain-Specific Application（领域专属应用） | Education（教育） | Cgmi [319], IDEE [320], AgentVerse [321], Math Agents [322], Dona [323] 等 |
| Domain-Specific Application | Law（法律） | Blind Judgement [324], Legal prompting [325], shui et al. [326] 等 |
| Domain-Specific Application | Medical（医疗） | Huatuogpt [327], Zhongjing [328], GMAI [329], Ada [330], Ali et al. [331] 等 |
| Domain-Specific Application | Other Domain（其他领域） | Bloomberggpt [332], Gao et al. [333], north et al. [334], bonabeau et al. [335] 等 |

---

## 15 实践洞见与未来方向

**原文（摘译）**

```text
Building lifelong learning LLM agents involves a tight integration of perception, memory, and action modules, each playing a distinct yet
interdependent role in enabling continuous adaptation to evolving tasks and environments [13], [14]. Although the progress in each module
is substantial, several practical insights and future research directions remain.

15.1 Perception Module: Enhancing Robustness and Multimodality
The perception module has evolved from handling primarily textual inputs to addressing complex, multimodal inputs, including web
content, images, and game environments [21]. Current approaches often rely on handcrafted prompt-engineering [61], compression
strategies [123], or pretrained vision-language alignment models [15] to incorporate new modalities. However, a key challenge is ensuring
that the perception module continues to function reliably when confronted with novel data distributions or modalities absent during
initial training.

Adaptive Perception Architectures. Developing methods for automatic modality selection and integration that scale to newly introduced
data types without extensive human intervention is essential for enhancing adaptability.
Domain-Agnostic Perception. Approaches that utilize universal, modality-agnostic encoders can handle arbitrary input formats,
continuously learning cross-modal alignment strategies to maintain versatility across different domains.
Contextualized Perception Memory. Implementing mechanisms to store and retrieve perception-related knowledge enables the agent to recall
representations of previously encountered modalities or domains, facilitating more efficient adaptation.

15.2 Memory Module: Balancing Stability, Plasticity, and Scalability
The memory module—comprising working, episodic, semantic, and parametric memory—forms the backbone of an agent’s ability to learn over
time. While current strategies mitigate catastrophic forgetting and integrate new knowledge, managing the ever-growing volume of
information remains a significant challenge. Existing solutions often rely on replay buffers [43], knowledge distillation [113], [199],
[358], or architectural modifications [44], [46] to store and recall old knowledge.

Memory Architecture Specialization. Designing hierarchical memory structures that differentiate between short-term context (working memory),
long-term events (episodic memory), structured knowledge (semantic memory), and learned weights (parametric memory) can enhance memory
efficiency and retrieval accuracy.
Optimized Retrieval Mechanisms. Incorporating sophisticated retrieval strategies beyond naive nearest-neighbor approaches allows for the
dynamic selection of the most relevant past experiences, scaling effectively with task complexity and the agent’s lifetime.
Dynamic Memory Management. Investigating techniques that proactively prune or summarize outdated or less relevant knowledge is crucial for
balancing memory growth with the retention of critical information.
Neuro-inspired Consolidation. Drawing inspiration from human cognition for memory consolidation processes ensures that new memories
integrate or coexist with existing ones without overwriting them, promoting long-term knowledge retention.
Transfer Learning for Rapid Adaptation. Incorporating transfer learning techniques allows agents to quickly learn new tasks by leveraging
previously acquired knowledge, enhancing learning speed and efficiency in dynamic environments [359].
Scalable Memory Architectures. Developing memory systems that are infinitely expandable while ensuring fast storage and retrieval is
essential for handling the growing knowledge base of lifelong learning agents. Techniques such as scalable indexing and distributed memory
systems can achieve this balance.

15.3 Action Module: Complex Reasoning and Efficient Adaptation
The action module enables LLM agents to interact with their environment, perform grounding actions, retrieve knowledge, and reason
effectively. While existing methods have successfully integrated tool usage [59], [245], [246], web navigation [21], [303], and game-based
tasks [61], the complexity of real-world environments calls for more advanced action design principles.

Hierarchical Action Spaces. Structuring action policies into hierarchies allows for flexible and scalable control, enabling agents to break
down complex tasks into subtasks and reuse previously acquired skills.
Continuous Self-improvement. Leveraging reasoning trajectories, retrieval actions, and reflection-based methods can refine decision-making
across trials and episodes, allowing the agent to improve its actions over its entire operational lifetime.
Task-Agnostic Action Generalization. Developing frameworks that promote the transferability of action policies across different tasks and
environments reduces the need for environment-specific tuning or retraining.
Human-in-the-Loop Fine-tuning. Involving end-users or domain experts to provide corrective feedback and demonstrations guides the agent
toward more robust and human-aligned action policies.
Reinforcement Learning for Self-Learning and Evolution. Integrating reinforcement learning approaches enables agents to self-learn and evolve
through interactions with the environment, promoting autonomous adaptation and improvement over time [360].

15.4 Integrative Approaches and Long-Horizon Planning
The interplay between perception, memory, and action modules is crucial [14]. As lifelong LLM agents must continuously integrate new
modalities, knowledge, and action repertoires, future research should emphasize integrative approaches. Developing unified frameworks where
each module can inform and refine the others is key to unlocking the full potential of lifelong adaptation.

Perception-Memory-Action Feedback Loops. Structuring an agent’s architecture to enable direct feedback across modules ensures that
perception outputs are informed by memory state, and action decisions are guided by both perception and memory cues.
Curriculum and Continual Curriculum Learning. Introducing curricula that incrementally increase task complexity helps the agent’s evolving
perception, memory, and action modules develop robust long-horizon planning capabilities.
Tool and Knowledge Graph Integration. Seamlessly incorporating external tools and knowledge bases improves both memory recall and action
precision, enabling agents to leverage external resources for long-term skill acquisition.
Collaborative Learning Frameworks. Encouraging agents to learn collaboratively can enhance knowledge sharing and accelerate the learning
process, leading to more efficient long-horizon planning and decision-making.

The field of lifelong LLM agents is poised for transformative growth [13]. By focusing on robust perception designs that adapt to new
modalities, memory architectures that efficiently handle ever-growing knowledge, and action modules that continually refine
decision-making, future research can foster agents that not only excel in their initial domains but also adapt gracefully to emerging tasks.
Long-term, the goal is to create LLM agents that resemble human-like learners, capable of genuine lifelong learning—forever perceiving,
reasoning, and acting in increasingly complex, dynamic worlds.
```

**译文**

构建终身学习 LLM 智能体需要感知、记忆与行动三个模块的紧密集成；每个模块都在促成对不断演进的任务与环境的持续适应方面扮演着独特而又相互依存的角色 [13], [14]。虽然每个模块都已取得实质进展，但仍有一些实践洞见与未来研究方向有待处理。

### 15.1 感知模块：增强鲁棒性与多模态能力

感知模块已从主要处理文本输入，发展到应对复杂的多模态输入，包括网页内容、图像与游戏环境 [21]。当前做法常依赖手工提示工程 [61]、压缩策略 [123] 或预训练的视觉—语言对齐模型 [15] 来引入新模态。但一个关键挑战是：面对训练初期未曾出现的新数据分布或新模态时，如何保证感知模块仍能可靠工作。

- **自适应感知架构（Adaptive Perception Architectures）**：开发能够自动完成模态选择与整合、无需大量人工干预即可扩展到新引入数据类型的方法，对提升适应性至关重要。
- **领域无关感知（Domain-Agnostic Perception）**：采用通用、模态无关编码器的方法可以处理任意输入格式，并持续学习跨模态对齐策略，以在不同领域间保持通用性。
- **上下文化感知记忆（Contextualized Perception Memory）**：实现存储与检索感知相关知识的机制，使智能体能回忆此前遇到的模态或领域的表示，从而更高效地适应。

### 15.2 记忆模块：平衡稳定性、可塑性与可扩展性

记忆模块——由工作记忆、情景记忆、语义记忆与参数化记忆构成——构成了智能体随时间学习能力的骨干。当前策略虽能缓解灾难性遗忘并整合新知识，但管理不断增长的信息量仍是重大挑战。既有方案常依赖重放缓冲区 [43]、知识蒸馏 [113], [199], [358] 或架构改造 [44], [46] 来存储与召回旧知识。

- **记忆架构专用化（Memory Architecture Specialization）**：设计区分短期上下文（工作记忆）、长期事件（情景记忆）、结构化知识（语义记忆）与习得权重（参数化记忆）的层次化记忆结构，可提升记忆效率与检索准确率。
- **优化的检索机制（Optimized Retrieval Mechanisms）**：引入比朴素最近邻更精细的检索策略，可动态挑选最相关的过往经验，并随任务复杂度与智能体寿命有效扩展。
- **动态记忆管理（Dynamic Memory Management）**：研究主动裁剪或摘要过时、低相关知识的技术，对在记忆增长与关键信息保持之间取得平衡至关重要。
- **受神经科学启发的巩固（Neuro-inspired Consolidation）**：从人类认知中的记忆巩固过程获得启发，确保新记忆与既有记忆整合或共存而不相互覆盖，促进长期知识的保持。
- **面向快速适应的迁移学习（Transfer Learning for Rapid Adaptation）**：引入迁移学习技术，让智能体借助既得知识快速学习新任务，在动态环境中提升学习速度与效率 [359]。
- **可扩展的记忆架构（Scalable Memory Architectures）**：开发可无限扩展、同时保证快速存取的记忆系统，对驾驭终身学习智能体日益增长的知识库至关重要；可扩展索引与分布式记忆系统等技术可实现这一平衡。

### 15.3 行动模块：复杂推理与高效适应

行动模块让 LLM 智能体得以与环境交互、执行锚定行动、检索知识并进行有效推理。虽然既有方法已成功整合工具使用 [59], [245], [246]、网页导航 [21], [303] 与基于游戏的任务 [61]，但真实环境的复杂性要求更先进的行动设计原则。

- **层次化动作空间（Hierarchical Action Spaces）**：把动作策略组织成层次结构，可实现灵活且可扩展的控制，使智能体能拆解复杂任务为子任务并复用既有技能。
- **持续自我改进（Continuous Self-improvement）**：利用推理轨迹、检索行动与基于反思的方法，可跨试验与情景精炼决策，使智能体在整个运行生命周期内不断改进其行动。
- **任务无关的行动泛化（Task-Agnostic Action Generalization）**：开发能促进动作策略在不同任务与环境间迁移的框架，可减少针对环境专门调优或重训练的需要。
- **人在回路微调（Human-in-the-Loop Fine-tuning）**：让终端用户或领域专家提供纠正性反馈与示例，可引导智能体走向更鲁棒、更符合人类意图的行动策略。
- **面向自学习与演化的强化学习（Reinforcement Learning for Self-Learning and Evolution）**：整合强化学习方法，使智能体通过与环境的交互自我学习与演化，促进随时间的自主适应与改进 [360]。

### 15.4 整合式方法与长程规划

感知、记忆与行动模块之间的相互作用至关重要 [14]。由于终身 LLM 智能体必须持续整合新模态、新知识与新的动作 repertoire，未来研究应强调整合式方法。开发统一框架、让每个模块都能启发并精炼其他模块，是释放终身适应全部潜能的关键。

- **感知—记忆—行动反馈回路（Perception-Memory-Action Feedback Loops）**：把智能体架构组织成支持模块间直接反馈的形式，确保感知输出受记忆状态影响，行动决策同时受感知与记忆线索引导。
- **课程学习与持续课程学习（Curriculum and Continual Curriculum Learning）**：引入逐步提升任务复杂度的课程，帮助智能体不断演化的感知、记忆与行动模块发展出稳健的长程规划能力。
- **工具与知识图谱整合（Tool and Knowledge Graph Integration）**：无缝纳入外部工具与知识库，既提升记忆召回也提升行动精度，使智能体得以借助外部资源获取长期技能。
- **协同学习框架（Collaborative Learning Frameworks）**：鼓励智能体协同学习，可增强知识共享并加速学习过程，带来更高效的长程规划与决策。

终身 LLM 智能体这一领域正蓄势待发，将迎来变革性增长 [13]。通过聚焦于能够适应新模态的鲁棒感知设计、能高效处理日益增长知识的记忆架构，以及持续精炼决策的行动模块，未来研究可以培育出不仅在初始领域表现出色、也能从容适应新涌现任务的智能体。长期来看，目标是创造出类人学习者般的 LLM 智能体，具备真正的终身学习能力——在越来越复杂、动态的世界中永远地感知、推理与行动。

---

## 16 结论

**原文（摘译）**

```text
In this survey, we examine the evolving landscape of lifelong learning for LLM-based agents. We begin by highlighting the motivation and
foundational definitions of lifelong LLM agents, underscoring their capacity not only to adapt to changing tasks and environments but also
to continuously improve from past experiences. Through a systematic exploration of perception, memory, and action modules—each playing a
critical role in enabling lifelong learning—we showcase how state-of-the-art methods and frameworks address the challenges of integrating
and retaining knowledge over extended periods.

We further discuss evaluation metrics, benchmarks, and application scenarios that underscore the practical significance of lifelong LLM
agents in both everyday and specialized domains. Finally, we offer insights and directions for future research, aiming to inspire the
development of agents that more closely mirror the adaptability, resilience, and learning capabilities seen in human intelligence. As LLM-based
agents continue to evolve, the pursuit of robust lifelong learning methods remains a vital frontier, promising increasingly capable,
adaptable, and context-aware solutions to complex, real-world challenges.
```

**译文**

在本综述中，我们考察了面向基于 LLM 的智能体的终身学习这一不断演进的图景。我们先强调终身 LLM 智能体的动机与基础定义，凸显其不仅能适应变化中的任务与环境，还能从过往经验中持续改进的能力。通过系统考察感知、记忆与行动三个模块——它们在促成终身学习方面各自扮演关键角色——我们展示了当前最先进的方法与框架如何应对在漫长时间里整合与保留知识的挑战。

我们进一步讨论了评估指标、基准与应用场景，凸显终身 LLM 智能体在日常领域与专业领域中的实际意义。最后，我们给出面向未来研究的洞见与方向，力求启发开发出更贴近人类智能中所见适应性、韧性与学习能力的智能体。随着基于 LLM 的智能体持续演化，追求稳健的终身学习方法仍将是一个关键前沿，有望带来对复杂真实挑战愈发有能、愈发适应、愈发情境感知的解决方案。

---

## 参考文献

PDF 参考文献共 360 条，编号 [1]–[360]，按正文引用顺序排列，完整条目见原 PDF 第 34–46 页。本译稿只保留正文中的引用编号，不逐条翻译参考文献条目。
