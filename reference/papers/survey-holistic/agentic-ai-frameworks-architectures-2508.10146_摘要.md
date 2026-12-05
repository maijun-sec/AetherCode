# 2508.10146 Agentic AI Frameworks: Architectures, Protocols, and Design Challenges

**作者**: Hana Derouiche、Zaki Brahmi、Haithem Mazeni

**机构**: 凯鲁万大学（University of Kairouan）SMART Lab / 苏斯大学（University of Sousse）Riadi Lab / 杰姆杜巴大学（University of Jandouba），均在突尼斯

**日期**: 2025-08-13

**PDF**: 400,679 字节 · 8 页 · v1（首页水印 `arXiv:2508.10146v1 [cs.AI] 13 Aug 2025`；页脚含 IEEE 2025 版权与会议论文使用许可声明）

**评审状态**: 预印本；PDF 载 IEEE 2025 版权与许可声明，但未标注具体会议名称与录用信息，故按未标注评审状态处理。

## 问题

智能体化 AI 框架在两年内大量涌现，但**缺乏系统性的理解**：这些框架在设计哲学、技术组件与实际能力上究竟差在哪里，文献里少有正面回答。同时，一个更具体的缺口在通信侧——智能体之间怎么说话，至今没有统一的答案。

论文围绕四个研究问题组织：

- **RQ1**：智能体如何从传统 AI 智能体演化为现代 LLM 驱动的智能体？
- **RQ2**：有哪些框架可用于开发智能体化系统，它们如何实现核心智能体概念、MAS 范式（谈判、协作、组织）与通信？
- **RQ3**：这些框架在通信、记忆、编排、模块化与护栏上如何比较？智能体通信协议近来的进展是什么？
- **RQ4**：现代智能体化框架在多大程度上已准备好融入服务计算生态？

## 核心机制

**第 2 章 智能智能体**：用表 I 对比传统 AI 智能体与现代智能体化系统，维度为定义、自主性、目标管理、架构、适应性、决策、学习机制、上下文处理、通信、工具使用、记忆。关键差异：现代智能体从「固定感知/行动循环、受静态规则限制」变为「以 LLM 为中心的模块化架构，含记忆、工具、上下文注入与角色组件」，从「确定性或规则化逻辑」变为「上下文敏感的、概率性的推理并带自适应规划与自我反思」，上下文从「静态或手写状态与规则」变为「通过 MCP、A2A 等协议做动态上下文注入并具运行时感知」。

**第 3 章 智能体通信协议**：追溯从 FIPA ACL、SOAP/WSDL 到 MCP、ACP、A2A、ANP、Agora 的演化，并用表 II 做五协议 × 七特征对比：

| 特征 | MCP | ACP | A2A | ANP | Agora |
|---|---|---|---|---|---|
| 消息格式 | JSON-RPC | JSON-LD | JSON-RPC/HTTP/SSE | JSON-LD + 自然语言 | 协议文档（PD）+ 自然语言 |
| 语义 | 自定义述语（performatives） | 面向目标的消息（goal、action 等） | 自定义述语 | 协议文档 | 协议文档 |
| 发现方式 | 手工 | 智能体元数据（agent.yml）与注册表 | Agent Card | 以 JSON-LD 描述智能体 | 交换自然语言协议文档 |
| 采用框架 | LangChain、OpenAgents、Agno | AutoGen、LangGraph、CrewAI | AutoGen、CrewAI、LangGraph | AGORA、CrewAI、Semantic Kernel Agent | — |
| 传输层 | HTTP、Stdio、SSE | HTTP | HTTP、可选 SSE | 带 JSON-LD 的 HTTP | 带协议文档的 HTTP |
| 典型用例 | LLM 与工具集成 | 跨智能体协作 | 企业级智能体编排 | 去中心化智能体市场 | 多智能体环境 |

补充要点：ANP 引入去中心化标识符（DID）与 JSON-LD 语义，围绕「创建、运行、更新、终止」的生命周期组织通信，并兼容 Web3 环境；Agora 是更高抽象层的**元协调层**，整合 MCP、ANP、ACP 等多种协议，引入**协议文档**（Protocol Documents，PD）——一种机器可解释的规格，用于指导智能体选择或构造通信协议。ACP 始于 IBM，允许智能体通过 RESTful API、用结构化 JSON 消息编码动作/目标/意图。

论文对协议现状的判断（Key Findings）：现代协议体现的是向服务化互操作的转向，JSON-LD/PD 语义使动态发现与组合成为可能；但碎片化依然存在——HTTP 主导传输层，而语义异质（自定义述语 vs 面向目标/PD 消息）限制了无缝集成。AutoGen 这类框架能跨域桥接，但面向智能体的标准化服务契约（类似 WSDL）尚处早期，阻碍了大规模的「智能体即服务」落地。

**第 4 章 智能体化 AI 框架**：本节是全文主体。4.A 综合概览逐一介绍 AutoGen、CrewAI、MetaGPT、SmolAgents、PydanticAI、OpenAI Agents SDK、LangGraph、Semantic Kernel、Agno、LlamaIndex 与 Google ADK，并归纳出共享的四类核心组件。4.B 把记忆分为短期与长期，再细分语义记忆、程序性记忆与情景记忆。4.C 比较各框架在安全护栏上的支持程度。4.D 列举代表性应用。4.E 回答 RQ4：用表 IV 评估各框架在动态发现、组合与编排等面向服务能力上的成熟度，用表 V 对照 W3C 规范的采用情况（WSDL 描述智能体函数契约、WS-Coordination/WS-Agreement 支撑协调与达成；论文的判断是「受 W3C 启发的特性正在出现，但标准化的、可互操作的采用仍然缺失」）。

## 实验

论文没有跑对比实验，产出是**两套结构化的比较矩阵**与一组定性判断。

**协议比较（表 II）**：5 个协议 × 6 个可比较特征（消息格式、语义、发现、采用框架、传输层、用例）。表 II 中「语义」一列的差异最本质——MCP 与 A2A 用自定义述语，ACP 用面向目标的消息，ANP 与 Agora 用协议文档。论文由此指出：即便传输层统一为 HTTP，语义层的异质仍让「无缝集成」难以成立。

**传统 vs 现代智能体比较（表 I）**：11 个维度。几个可复算的对照：自主性由「依赖人类输入或预定义指令」升为「能独立完成复杂且长程的任务」；学习机制由「规则化或监督学习、有限更新」升为「自监督与强化学习，可持续微调」；工具使用由「有限或预定义」升为「基于上下文的动态工具调用、链式调用与 API 调用」。

**服务计算成熟度（表 IV）**：以动态发现、组合、编排等面向服务能力为维度评估各框架。论文点出两条正例：Semantic Kernel 与 Google ADK 通过技能规划器与云集成在服务组合上支持较强；MetaGPT 在表格中以「× / × / ∼」的混合标记出现，说明它能以代码生成编排器与工作流，但缺少运行时执行支持。

**W3C 规范采用（表 V）**：WSDL、WS-Coordination、WS-Agreement 等规范在智能体语境下的角色与集成收益。论文明确其现状是「标准化、可互操作的采用仍然缺失」。

**结论章给出的三个关键方向**（非实验结果，但属论文的结论性主张）：建立标准化基准以支持客观比较与可复现；开发通用智能体通信协议以增强跨框架互操作性与可扩展性；把 MAS 范式（谈判、协调、自组织）纳入既有框架。

**第 5 章列出的四项关键局限**：

1. **架构刚性**：多数框架强制静态角色（planner、executor、coder），限制在动态或演进任务中的适应性；在 MetaGPT 或 CrewAI 中，智能体一旦被赋予预定义角色，执行期间就难以改变行为。
2. **无运行时发现**：许多系统的智能体在运行时无法动态发现或与同伴协作，所有交互都必须静态定义，限制了可扩展性与涌现式协作。论文给出的解法是实现**智能体或技能注册表**——一个中央目录，智能体可在其中发布与查询能力，新智能体据此动态加入并形成协作。
3. **代码安全**：MetaGPT 与 AutoGen 中常见生成代码的执行带来严重安全风险——生成的 Python 代码可能包含文件系统访问、shell 命令或不安全导入。论文给出两条缓解路径：部署能力受限的沙箱环境（如 Docker 容器），或把执行限制在已批准的、无副作用或外部依赖的纯函数上。
4. **互操作差距**：各框架各成孤岛，对智能体、任务、工具、记忆使用互不兼容的抽象——CrewAI 的任务模型无法被 AutoGen 智能体直接解释，SmolAgent 的规划器也无法在没有大量翻译的情况下调用 LangGraph 工作流。论文提出的架构方向是采用 SOA 原则，把 AI 智能体包装成服务、以 RESTful API 暴露能力；但 REST 缺乏表达复杂智能体交互所需的表达力，因此未来方向是把 RESTful 暴露与协议级消息结合起来。

## AetherCode 关联

| 论文侧能力 | AetherCode 对应物 | 实现状态 | 依据与差距 |
|---|---|---|---|
| MCP 协议（JSON-RPC 消息格式，LLM 与工具集成） | `aethercode/aethercode-mcp/src/main/java/org/aethercode/mcp/McpManager.java` 的 `McpManager` | ✅ 已实现 | 生产在跑：`new McpManager` 出现在 `aethercode/aethercode-cli/src/main/java/org/aethercode/cli/Main.java` |
| MCP 侧的注册表式能力管理 | `aethercode/aethercode-mcp/src/main/java/org/aethercode/mcp/McpRegistry.java` 的 `McpRegistry` | ⚠️ 部分实现 | 类存在，但主代码中 `new McpRegistry` 为 0 处，未找到生产调用方 |
| A2A 协议与 Agent Card 发现 | `aethercode/aethercode-a2a/src/main/java/org/aethercode/a2a/schema/AgentCard.java` 的 `AgentCard` | ✅ 已实现 | 生产在跑：`new AgentCard` 出现在 `aethercode/aethercode-a2a/src/main/java/org/aethercode/a2a/Main.java` 与同模块的 `AgentCardMapper.java` |
| 运行时动态能力发现与技能注册表（论文对「无运行时发现」给出的解法） | `aethercode/aethercode-tools/src/main/java/org/aethercode/tools/task/SubagentRegistry.java` 的 `SubagentRegistry` | ✅ 已实现 | 生产在跑：`SubagentRegistry.instance()` 出现在 `aethercode/aethercode-protocol/src/main/java/org/aethercode/protocol/methods/AetherCodeMethods.java` 与同模块的 `AgentTool` 等生产类中 |
| 智能体发现与能力检索 | `aethercode/aethercode-a2a/src/main/java/org/aethercode/a2a/AgentCardDiscovery.java` 的 `AgentCardDiscovery` | ⚠️ 部分实现 | 类存在，但主代码中 `new AgentCardDiscovery` 为 0 处，未找到生产调用方 |
| 长期与短期记忆（4.B 记忆分类） | `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/WorkingMemoryBuffer.java` 的 `WorkingMemoryBuffer` | ✅ 已实现 | 生产在跑：`new WorkingMemoryBuffer` 出现在 `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/MemoryLifecycle.java`，而 `MemoryLifecycle` 由 `aethercode/aethercode-cli/src/main/java/org/aethercode/cli/DaemonRunner.java` 构造并装进引擎 |
| 安全护栏（4.C） | `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/verifier/RedFlagDetector.java` 的 `RedFlagDetector` | ✅ 已实现 | 生产在跑：`new RedFlagDetector` 出现在 `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/papercompat/PaperCompatRpc.java` |
| 生成代码的沙箱化执行（论文对「代码安全」给出的缓解路径） | `aethercode/aethercode-code/src/main/java/org/aethercode/code/integrations/SandboxRegistry.java` 的 `SandboxRegistry` 与 `SandboxFactory` | ⚠️ 部分实现 | 类存在，但主代码中 `new SandboxRegistry` 与 `new SandboxFactory` 均为 0 处，未找到生产调用方 |
| 面向服务的智能体暴露（RESTful 暴露能力，4.E / RQ4） | `aethercode/aethercode-a2a/src/main/java/org/aethercode/a2a/Main.java` 的 A2A 入口 | ✅ 已实现 | 生产在跑：`aethercode-a2a` 是五个同名 `Main.java` 入口之一 |
| ACP 协议 | `aethercode/aethercode-acp/src/main/java/org/aethercode/acp/AcpAgent.java` 的 `AcpAgent` | ⚠️ 部分实现 | 类存在，但主代码中 `new AcpAgent` 为 0 处，未找到生产调用方；`AgentServerACP` 的构造点只在 `aethercode-acp` 模块的 `TestAgentFactory` 与 `examples/DemoAgent` 中 |
| ANP（去中心化标识符 DID 与 JSON-LD 语义） | 无对应类 | ❌ 没有 | 全仓没有去中心化标识符、JSON-LD 语义或智能体市场相关实现 |
| Agora 元协调层与协议文档 | 无对应类 | ❌ 没有 | 全仓没有协议文档（PD）规格或跨协议的元协调层 |
| 面向智能体的标准化服务契约（类似 WSDL） | 无对应类 | ❌ 没有 | 全仓没有描述智能体能力契约的 WSDL 式规格 |
| TypeScript 侧 | `aethercode-tui/src/components/McpReconnect.tsx` 与 `components/McpViewer.tsx` | ⚠️ 部分实现 | `aethercode-tui/src` 中 `mcp` 命中 160 次、MCP 前端已具备；但 `acp`、`agentcard` 命中 0 次，ACP 与 A2A 侧无前端实现 |

## 兼容实现候选

| 候选类 | 用途 | 落点 |
|---|---|---|
| `AgentCapabilityRegistry` | 把论文建议的「智能体/技能注册表」做成可发布与查询能力的中央目录，支持运行时发现 | `aethercode-a2a` 的 `org.aethercode.a2a` 包 |
| `ProtocolDocumentSpec` | 定义 Agora 式协议文档（PD）的机器可读结构，用于跨协议协商 | `aethercode-protocol` 的 `org.aethercode.protocol` 包 |
| `AgentContractDescriptor` | WSDL 式智能体能力契约，作为跨框架互操作的最小接口面 | `aethercode-a2a` 的 `org.aethercode.a2a.schema` 包 |
| `RoleRebindPlanner` | 让已分配角色的智能体在执行期间按任务演进重绑角色，缓解架构刚性 | `aethercode-orchestration` 的 `org.aethercode.orchestration.planner` 包 |
| `CodeExecutionGuard` | 在代码执行入口强制「已批准纯函数」白名单或沙箱能力集 | `aethercode-code` 的 `org.aethercode.code.integrations` 包 |
| `FrameworkInteropAdapter` | 把 CrewAI 式任务模型与 AutoGen/LangGraph 式工作流互转，填补互操作差距 | `aethercode-orchestration` 的 `org.aethercode.orchestration.multiagent` 包 |

## 教训

- **协议之争的本质是语义之争，不是传输之争。** 五种协议全部跑在 HTTP 上，差异全在「消息怎么解释」：自定义述语、面向目标的消息、还是协议文档。任何自建协议的决策都要先回答「语义层对齐到哪一类」，否则只是又造一个 HTTP 端点。
- **运行时发现是当前框架最共同的短板。** 论文给的解法（能力注册表 + 动态发布查询）恰好是最容易落地的架构改动——它不需要改模型、不需要改提示，只需要在注册表里加一层发布/查询。仓库里 `SubagentRegistry` 已经承担了子智能体这一侧，但「能力发现」这一侧仍停在 `AgentCardDiscovery` 未接入生产。
- **代码安全的两条缓解路径成本差很大。** 沙箱（Docker 容器、能力受限）解决的是「代码能做什么」，纯函数白名单解决的是「代码允许写什么」；前者更彻底但运维成本高，后者便宜但覆盖面窄。
- **RESTful 暴露与协议级消息是互补而非替代。** 论文明确指出 REST 缺乏表达复杂智能体交互的表达力——这与仓库现状一致：A2A 侧已有 HTTP 入口，而 ACP 侧只有类没有生产接入。
- **上一版笔记的协议描述必须按 PDF 表 II 校正。** 旧笔记把 ACP 写成「RESTful + 结构化 JSON」，而 PDF 表 II 中 ACP 的消息格式是 **JSON-LD**、语义是面向目标的消息；ANP 的 JSON-LD + 自然语言、Agora 的协议文档 + 自然语言也都与旧笔记不同。这类逐格对照表最容易记错位。
