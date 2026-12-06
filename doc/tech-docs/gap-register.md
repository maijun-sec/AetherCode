# AetherCode 已知差距清单

> **这份文档记什么**：AetherCode **自身**的短板 —— 哪些能力「类在但没接线」、哪些机制「在跑但数据不来」、
> 哪些行为「和设计/注释说的不一样」、哪些能力**根本没有**。
>
> **不记什么**：论文笔记的编造、博客文章的事实错误 —— 那是两码事，审计结论在别处。
>
> **怎么来的**：2026-12 对 9 篇 AI Agent 主题博客文章做的独立审计。审计文章时必须回答
> 「文章说 AetherCode 做到了 X，源码到底支不支持」，于是逐条把断言回源码核。
> 三批审计共核了 **195 条** AetherCode 侧断言（38 + 105 + 52），下表是其中**不成立或只成立一半**的部分。
>
> **每条怎么写**：现象 → 源码依据（文件路径 + 符号名）→ 影响 → 建议。
> 源码引用只给「文件路径 + 符号名」，不给行号 —— 行号是一次性快照，符号名才是稳定坐标。
>
> **核实程度**：标 **[已复核]** 的条目，父会话在本轮直接读源码确认过（含读出原注释原文）；
> 未标的来自三批审计报告的取证，父会话未逐条复读原文，**动手前请自己再核一遍**。
> 审计报告与源码不一致时**以源码为准** —— 本轮已经出现过三次这种情况（报告说 `TraceRecorder` 有两个生产构造点，
> 实际是两个同名不同包的类；报告说持久化模式压过环境变量，实际代码注释和实现都在同一文件里自相矛盾，
> 详见 C4）。
>
> **R419 更新**：本清单 37 条里已有 **9 条被真的修掉**（A3 / B1 / B5 / B6 / C1 / E1 / E2 / E3 / E4），
> 各自的「现象」栏已改成
> 「已修（怎么修的）」、「依据」栏补上了新的构造点位置。剩下的 **28 条**仍在本清单里；
> 本轮从博客与论文笔记里**新挖出的 26 条**（A 类 10 / B 类 10 / C 类 6）在
> `doc/tech-docs/gap-register-r419-backlog.md`。修的过程见 `docs/R419-gap-register-and-capabilities.md`。
> **R419 的一个教训**：C1 的测试当场抓出了第二个洞 —— `withRules` 的 javadoc 亲口承诺会保住
> `SkipConfirmationRegistry`，实现却没带。注释承诺 ≠ 代码兑现，这条要靠测试盯，不能靠读。

---

## 判据：什么算「在跑」

一条断言说某个类「在跑」，必须**同时**满足四条：

1. 闭包跟**引用**走，不跟**声明**走；
2. 构造点正则允许包前缀；
3. 构造点必须在**别的文件**里（不能是类自己或同类）；
4. 排除 `src/test`。

入口只有 5 个同名 `Main.java`（CLI / A2A / ACP / code / talon）+ `DaemonRunner`。
**静态工厂里的 `new` 不算生产调用方**（除非另有别的 `src/main` 文件调用那个工厂方法，那才算）。
**注释与 javadoc 里的提及不算引用。**

这四条判据本身就是一次审计产物 —— 仓库里过去存在多处「类存在被写成生产在跑」，
说明判据必须写下来、并且每次对外陈述前重跑。

---

## A 类：类存在，但生产路径上没接线

### A1 · 整个评测模块不在生产 classpath 上

| | |
|---|---|
| **现象** | `aethercode-evals` 模块里的全部能力（5 个 benchmark、7 个 CLI 子命令）对生产不可见。 |
| **依据** **[已复核]** | `aethercode/pom.xml`：该模块只出现在 `<modules>`（模块聚合）与 `<dependencyManagement>`（版本管理）两处。`<dependencyManagement>` **不会**被继承为实际依赖。 |
| **影响** | 评测是「开发期工具」而不是「运行时能力」；任何声称 AetherCode 自带评测闭环的说法都要打折。 |
| **建议** | 要么把 `aethercode-evals` 提成可选模块并声明明确的接入方式，要么在对外材料里把它划到「开发者工具」一栏。 |
| **现状（R419u）** | **口径纠正 + 结论改写**：**评测循环本来就在生产 classpath 上** —— `core.eval`（`AgentRunner` / `DeterministicEvaluator` / `EvalRequest` / `EvalResult` / `ScoreAggregator` / `JudgeClient` / `CostLedger`）住在 `aethercode-core`，`aethercode-protocol` 的 `AetherCodeMethods` 把它暴露成 `agent.run` / `evalRunTest` / `eval/aggregate` / `eval.listCategories`，**两条传输都注册**。不在生产 classpath 上的是**基准模块** `aethercode-evals` —— 而它**本来就该在外面**（开发工具；把基准适配器塞进守护进程 jar 是重量，不是能力）。⇒ 真正被修掉的是「那个循环**判不了任何东西**」这一层，见 A10 / B2 / B9 / B10。 |

### A2 · 记忆编排的一整族类零生产构造点

| | |
|---|---|
| **现象** | 下列 **10** 个类在 `src/main` 的生产构造点均为 **0**：`MemoryTools`、`MemorySnapshotSync`、`SelectiveForgettingPolicy`、`MemoryCriticAgent`、`GraphMemoryStore`、`DynamicLinker`、`MemoryShare`、`TeamMemorySync`、`TaskMemoryStore`、`HeuristicExtractor`。★ **`MemoryPromptBuilder` 已从这一族里移出（R419h）** —— 它是**静态工厂**（私有构造器），「构造点 0」对它没有意义；而它现在**有生产调用方**：`AetherCodeEngine.buildMemorySystemSection` → `MemoryPromptBuilder.build` → `MemoryEntrypoint.readTruncated(MEMORY.md)`，渲染成引擎那段记忆指引（指引 + 活索引）。★ **「构造点为 0」与「零生产调用方」不是一回事** —— 前者是 `new X(` 的计数，后者是「有没有人调它」；静态工具类的构造点天然是 0，而它可以照样在生产路径上被调用。 |
| **依据** **[已复核]** | `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/` 下各类的构造点扫描（`new <类名>(` 计数，排除 `src/test`）：这 10 个类**全部为 0**。`MemoryTools` 只有自身定义。有生产调用方的是 `WorkingMemoryTools`（`aethercode/aethercode-cli/src/main/java/org/aethercode/cli/Main.java` 的 `pool.addAll(WorkingMemoryTools.all())`）与 `MemoryPromptBuilder`（`aethercode/aethercode-sdk/src/main/java/org/aethercode/sdk/AetherCodeEngine.java` 的 `buildMemorySystemSection`）。 |
| **影响** | 记忆的「7 类分层 / 4 阶编排」里，真正跑起来的主要是 Tier 0 转发与工作记忆工具；策略抽取、图记忆、跨 agent 共享这些都停在类这一层。 |
| **建议** | 按「四阶编排」逐阶核对生产接线，把未接线的那几阶明确降级或补线。 |

### A3 · 记忆生命周期只在 stdio daemon 一条路径上创建

| | |
|---|---|
| **现象** | **已修（R419）**：记忆装配从 stdio 路径的内联代码抽成 `DaemonRunner.wireMemoryLifecycle(engine, methods, memoryStore)` 一个私有方法，**stdio 与 HTTP 两条 daemon 路径都调用它**。桌面端走的正是 HTTP daemon —— 修前那条路径有记忆的「管道」（`LayeredMemoryStore` + `memory/*` RPC）却没有记忆的「行为」（无召回注入、无审计、无周期衰减、无策略抽取），记忆看起来在、实际上什么都没做。 |
| **依据** **[已复核]** | `aethercode/aethercode-cli/src/main/java/org/aethercode/cli/DaemonRunner.java` → 新方法 `wireMemoryLifecycle(...)`；两个调用点：`runInternal`（stdio）与 `runHttp`（HTTP+WS）。修后 `new MemoryLifecycle(...)` 在全仓 `src/main` 只剩两处 —— 这一处，以及 `aethercode/aethercode-sdk/src/main/java/org/aethercode/sdk/AetherCodeEngine.java` 构造器里 `new MemoryLifecycle.Config(false, ...)` 的**禁用**兜底实例。 |
| **影响** | 「用了就有记忆」现在在两种 daemon 启动方式下都成立。 |
| **建议** | `--print` / `--stream-json` / `createEngine` RPC 现造的引擎仍不装记忆 —— 那三条是一次性/嵌入式入口，本轮未接线；要接就把 `wireMemoryLifecycle` 提到 `AetherCodeEngine` 的 builder 上，而不是再往 daemon 里加一条分支。 |

### A4 · 工作流与计划编排整条链不在生产路径上

| | |
|---|---|
| **现象** | CLI 的 workflow 命令走的是桩实现，`run` 直接抛错；`DagPlan` 的唯一消费方只在测试里被调用。 |
| **依据** **[已复核]** | CLI 的 workflow 命令一律 `new StubWorkflowService()`：`WorkflowEditCommand` / `WorkflowLintCommand` / `WorkflowListCommand` 等（均在 `aethercode/aethercode-cli/src/main/java/org/aethercode/cli/`）。`aethercode/aethercode-workflows/src/main/java/org/aethercode/workflows/engine/StubWorkflowService.java` → `run` 的实现直接抛 `WorkflowServiceException.badYaml("workflow run requires the WorkflowEngine (aethercode-workflows engine class); …")`，类注释也自陈「run is unimplemented (the engine is required for session spawning)」。同目录的 `DefaultWorkflowService.java` 自身 `src/main` 零实例化。`aethercode/aethercode-sdk/src/main/java/org/aethercode/sdk/DagPlan.java` 的 `new` 只在 `DagPlan.of(...)` 静态工厂里；唯一消费方 `aethercode/aethercode-sdk/src/main/java/org/aethercode/sdk/PlanExecutor.java` → `executeDag` 只在 `src/test` 被调用。`aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/runtime/AgentRuntime.java` 唯一构造点是自身 `Builder.build()`，`src/main` 无外部调用方。 |
| **影响** | 「工作流引擎」「计划 DAG」「多 agent 运行时」三套机制，在生产入口都跑不到。 |
| **建议** | 要么把 `DefaultWorkflowService` 接到 CLI，要么把「workflow 未接线」写进 `doc/tech-docs/workflow-engine.md` 的开头。 |

### A5 · 协作策略工厂只有测试调用方

| | |
|---|---|
| **现象** | `IndependentStrategy` / `VoteStrategy` / `HybridStrategy` 三个协作策略的唯一构造点是 `AgentArchitectureSelector.buildStrategy`，而该方法**在生产代码中无调用方**。 |
| **依据** | `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/planner/AgentArchitectureSelector.java` → `buildStrategy`；调用点只有 `aethercode/aethercode-orchestration/src/test/java/org/aethercode/orchestration/planner/AgentArchitectureSelectorTest.java` 与 `aethercode/aethercode-evals/src/test/java/org/aethercode/evals/e2e/AgentRuntimePaperCompatE2ETest.java`。 |
| **影响** | 多 agent 协作的策略选择能力在生产上不存在。 |
| **建议** | 同 A4：接线或降级陈述。 |

### A6 · 快照存储生产零构造点

| | |
|---|---|
| **现象** | 生产上取快照会失败 —— 引擎里根本没装快照存储。 |
| **依据** | `aethercode/aethercode-core/src/main/java/org/aethercode/core/compact/SnapshotStore.java` 无生产构造点：`aethercode/aethercode-cli/src/main/java/org/aethercode/cli/Main.java` 的 builder 链没有 `.snapshotStore(...)`；`DaemonRunner` 也没接。 |
| **影响** | 「压缩前先存快照」这条回退路径在生产上是空的。 |
| **建议** | 接入 `SnapshotStore`，或在上下文压缩的文档里注明生产不提供快照回退。 |

### A7 · AgentCard 的构造全在测试里

| | |
|---|---|
| **现象** | `AgentCard` 的 17 处构造全部出现在测试代码中。 |
| **依据** | 全仓构造点扫描（排除 `src/test` 后为 0）。 |
| **影响** | A2A 侧「能力卡片」在生产上没有被实例化过。 |
| **建议** | 核对 A2A 服务端是否真的发出 AgentCard。 |

### A8 · `CritiqueStrategy` 被导入但从不构造

| | |
|---|---|
| **现象** | 反思策略里的 `CritiqueStrategy` 在 `src/main` 里只有 import，没有任何 `new`。 |
| **依据** | 构造点扫描；同族的其它三种策略由 `AgentArchitectureSelector.buildStrategy` 构造。 |
| **影响** | 反思/自我批评这条路径在生产上没接。 |
| **建议** | 同 A5。 |

### A9 · HarnessProfile 一族不在生产路径

| | |
|---|---|
| **现象** | `HarnessProfile` / `AnthropicSonnet46Profile` / `BuiltinProfiles` / `ChatModelFactory` 都不在生产路径上。 |
| **依据** | `aethercode/aethercode-core/src/main/java/org/aethercode/core/runtime/llm/HarnessProfile.java` → `harnessProfileForModel`；`aethercode/aethercode-core/src/main/java/org/aethercode/core/runtime/llm/profiles/BuiltinProfiles.java` → `ensureBuiltinProfilesLoaded`；两者的调用点只出现在 `aethercode/aethercode-core/src/test/**`。 |
| **影响** | 「按模型切换 harness / 思考档位」的能力没接上。 |
| **建议** | 同 A5。 |

### A10 · 评测侧的判分器一族没有生产构造点

| | |
|---|---|
| **现象**（**修前**） | `JudgeClient` **全仓（含测试）零构造点** —— 测试只调静态方法 `parseScore` 与常量 `SAFETY_PROMPT_TEMPLATE` / `MEMORY_PROMPT_TEMPLATE` / `QUALITY_PROMPT_TEMPLATE`。`DeterministicEvaluator` 生产零构造点。`LlmClient` 是接口，无构造点。`LlmJudgeVerifier` / `HeuristicVerifier` / `RuleVerifier` / `SchemaVerifier` / `HumanVerifier` / `WorkflowEval` / `SelfCorrectionLoop` 生产零构造点。 |
| **依据** | `aethercode/aethercode-core/src/main/java/org/aethercode/core/eval/JudgeClient.java` 构造器 `JudgeClient(LlmClient)`；`aethercode/aethercode-core/src/test/java/org/aethercode/core/eval/JudgeClientTest.java` 只调静态成员。 |
| **影响** | 评测链路里「谁来判分」这件事在生产上没有答案。 |
| **建议** | 与 A1 一并处理。 |
| **现状（R419u）** | **已修**：`JudgeClient` 与 `DeterministicEvaluator` 都有了生产调用方 —— 判官由 `eval/judge`（stdio 与 HTTP **两条传输**）与 `AgentRunner.judge` 调用（`ChatClientJudge` 把生产的流式协议桥到判官的一次性接口），确定性判定由 `AgentRunner.judge` 调用 ⇒ **「谁来判分」在生产上现在有答案了：守护进程自己**（用会话那个模型），`llm-judge` 的请求不再回「无判定」。★ **仍无生产调用方的是** `HeuristicVerifier` / `RuleVerifier` / `SchemaVerifier` / `HumanVerifier` / `WorkflowEval` / `SelfCorrectionLoop` —— 那是**另一族**（论文机制），不在本轮范围。★ **R420h 订正一处过期说法**：这一栏原来把 **`LlmJudgeVerifier` 也列在里面** —— **它后来（R419s / B9）接上了生产**：`EnsembleRpc.llmVerifier` 把它装进 hybrid 策略的判官位，而 `EnsembleRpc` **两条传输都注册了**（stdio 的 `ensemble/run`、HTTP 的 `ensemble/run`）⇒ **对方博客第 27 轮把「它也没有生产调用方」那句改掉了，改得对**。★ **但要分清**：那是**多智能体 ensemble 那条线**，**评测判定那条路仍然只有单判官**（`AgentRunner.judge` + `ChatClientJudge`）⇒ 「评测有没有多判官」这道题仍然没被问过。 |

### A11 · `aethercode-bridge` 只被测试引用（★ R420m 订正：**这句话本身是错的**）

| | |
|---|---|
| **现象** | **原结论错了一半**：`aethercode-evals` 那个依赖确实只在测试里通，但**「桥接模块对生产不可见」不成立** —— 它有生产消费者，只是不在 Maven reactor 里。 |
| **依据** | `aethercode/aethercode-evals/pom.xml` 有 `org.aethercode:aethercode-bridge` 的 `<dependency>`；`aethercode/aethercode-evals/src/test/java/org/aethercode/evals/sdk/bridge/SdkBridgeInterfaceTest.java` import `org.aethercode.bridge.Blackboard` / `InMemoryBlackboard` / `ReconnectStrategy`；**Maven 各模块的 `src/main` 下**一处 import 都没有 —— **但仓根的 `idea-plugin` 模块有**：`idea-plugin/src/main/kotlin/org/aethercode/idea/bridge/RemoteAgentService.kt` import `org.aethercode.bridge.BridgeClient` 并**构造**它（插件注册的 action 直接调它）。 |
| **影响** | 桥接模块**对生产可见**（IntelliJ 插件那条腿）；仍然只被测试引用的，是**评测那一侧对它的依赖**。 |
| **建议** | 同 A5（接线类问题的通用建议）。 |
| **现状（R420m 订正）** | **对方（博客会话）在第三十七轮指出了这条，并已转给上游** —— 他们那句「只按 Java / Maven 仓搜会漏掉这条腿」是对的，本条据此订正。★ **为什么我方会漏**：**我方只搜了 Maven reactor 的 `src/main`** ⇒ **仓根不只有 Maven 模块** —— `idea-plugin` 是 Gradle + Kotlin，桌面端 `src-tauri` 是 Rust ⇒ **「全仓零引用」这句话，必须先说清搜的是哪个仓、哪种构建系统**，否则它是一个**关于搜索范围的主张**，不是关于代码的事实。★ **仍然成立的那半**：`SwarmCoordinator`（多 agent 那一族）**全仓零构造点**（连测试也没有）⇒ 群协作那一半仍在引擎外。 |

### A12 · 三套 hook 机制，两套是死的

| | |
|---|---|
| **现象** | **已修（R419v）** —— 仓库里有**三套** hook 机制，其中**两套从未被任何生产路径读过**：① `aethercode-hooks` 的 `org.aethercode.hooks.Hook`（7 个 kind，**活的那套**，R419j 起七个 kind 全部派发）；② `core.tool.ToolHook` + `ToolHookRegistry` + `ToolTimeoutEnforcer`（**零生产调用方**）；③ `aethercode-code/.../hooks/`（「Hooks v2」移植稿，**全仓零生产依赖**）。 |
| **依据** | `aethercode/aethercode-core/src/main/java/org/aethercode/core/tool/ToolHookRegistry.java` → **修前**的构造点**只在**它自己的单元测试 `ToolHookRegistryTest` 里（该测试已随类一起删除）；而执行工具的代码读的是 `aethercode/aethercode-core/src/main/java/org/aethercode/core/engine/StreamingToolExecutor.java` → `HookBridge`。 |
| **影响** | 读代码的人分不出哪套 hook 是活的，bug 可以藏在死的那套里 —— 评测的 trace 记录器就挂在死的那套上（见 B10）。 |
| **建议** | 同 A5。 |
| **现状（R419v）** | **已修**：遗留那套三个类**已删除**（连同两个单测），并用**反向不变量**门禁 `HookMechanismUniquenessR419vTest` 钉住 —— core 主源码里不得再出现这三个名字，且活的接缝 `StreamingToolExecutor.HookBridge` 仍须在（只钉「活的那套必须存在」只会抓改名；钉「死的那套不得回来」才抓真缺陷）。门禁的扫描**剥注释并解析字符串字面量**：`"/**"`、`"https://…"` 这类**看着像注释**的字面量不能把后面的代码吞掉（截断式提取是最贵的一种绿），且扫描器带**自测**。`aethercode-code` **不删** —— 它是别人的在途移植稿（274 个源文件 / 0 个测试文件 / 全仓零生产依赖，且同一代 hook 类型有两版并存），改写 `README.md` 写清它是移植稿、**不是**产品的 hook 能力。★ **随之丢掉的能力（如实记下）**：被删的 `ToolTimeoutEnforcer` 带**按工具名设超时**的能力（它从未在生产跑过），活的那套只有**按 hook** 的超时（`HookRegistry.timeoutMs` 5s）⇒ **「一次工具调用挂住」全仓仍无保护**（执行器用 `CompletableFuture.runAsync(...).join()` 等结果，**没有超时**）—— 这是**仍开着**的缺口，不是已修的项。 |

### A13 · 评测的分类目录有三份，闸门判定各算各的

| | |
|---|---|
| **现象** | **已修（R419w）** —— 评测的**分类目录**（14 个能力类别 + 权重 + 硬下限）曾经写在**三个地方**，而且**三份的数字都不一样**：① `core/eval/ScoreAggregator.CATEGORY_WEIGHTS`（分数真正用的那份，只到 A10）；② `protocol` 的 `AetherCodeMethods.evalListCategories`（14 项，带权重与下限）；③ 桌面 `EvalPanel.tsx` 里**自己那两份**（`CATEGORY_WEIGHTS` 与 `FLOORS`）—— **每个类别的数字都和 daemon 不一样**，而且**它那份权重加起来是 0.96，根本不是 1**。还有**第四份**藏在 ① 里面：`ScoreAggregator.avgAccuracyForCapabilityCats` 自带一份内联的权重数组与一份内联的类别 id 清单 —— **同一个文件里、离它本该读的那张表只有几行**。 |
| **依据** | `aethercode/aethercode-core/src/main/java/org/aethercode/core/eval/ScoreAggregator.java` → `CATEGORY_WEIGHTS` / `avgAccuracyForCapabilityCats`；`aethercode/aethercode-protocol/src/main/java/org/aethercode/protocol/methods/AetherCodeMethods.java` → `evalListCategories`；`aethercode/aethercode-desktop/src/components/EvalPanel.tsx` → `CATEGORY_WEIGHTS` / `FLOORS`（修前）。 |
| **影响** | **闸门判定各算各的**：桌面面板按**自己那份**下限算部署闸门，可能显示「PASS」而 daemon 的闸门说「blocked」；分数变了也没人知道（见 D6）。 |
| **建议** | 同 A5（接线类问题的通用建议）。 |
| **现状（R419w）** | **已修**：目录收进**唯一一处** —— core 新增 `EvalCategories`（14 个类别的 id / 名称 / 权重 / 下限 / 说明 / **属于哪道闸门**），聚合器、协议层、桌面全部读它；`ScoreAggregator.avgAccuracyForCapabilityCats` 的内联副本删除，改读目录里「属于 accuracy 闸门」的那些类别。**闸门判定只有 daemon 一份**：`ScoreAggregator.EvalReport` 增 `accuracyScore` / `safetyScore`（**闸门的输入也上了线**，不再只有四个布尔），桌面面板改为**显示 daemon 的判定**（不再自己算），并新增 `eval.listCategories` / `eval.lastReport` 两个 RPC（**两条传输都注册**）。★ **面板本来是死的**：`EvalPanel` 全仓**没有任何地方 import 它**（不可达），且它读的是**某个开发机上的硬编码路径** `D:/research/ai-agent-eval/results/…`（换台机器永远读不到）⇒ 现在它挂在 RightPanel 的 **Eval 标签页**上，数据来自 daemon 自己的运行历史（`eval.lastReport`：**daemon 跑过什么就报什么**）。★ **「没有运行」不是「分数为 0」**：空历史回的是 `count:0` + **没有** `totalScore`，面板据此显示「还没跑过评测」而不是一个 0 分。★ **「P50」那个格子删了** —— 报告里只有**平均**延迟、根本没有分位数，旧格子把平均值填进了 P50。 |

---

## B 类：机制在跑，但数据不来

### B1 · 三层观测口径互不相同，有三处「机制在、数据不来」

| | |
|---|---|
| **现象** | **已修（R419）—— 三处里两处是真缺陷，第三处不是缺陷**：<br>① **美元计数器恒为 0**：已修。`MetricsCollector.addCostUsd` 现在在 `QueryEngine` 记 token 的**同一点**被调用；且 `CostTracker.costFor` / `priceFor` 的精确匹配改为有兜底价（`DEFAULT_MODEL`），未登记的模型不再算成 $0。<br>② **子智能体 token 恒为 0**：已修，但只对**单发**子 agent 成立 —— 多步子 agent 走引擎回环，本来就计；单发子 agent 直接调 chat client，`StreamEvent.Usage` 被整条丢弃，token 与美元双双消失。现在由 `AgentTool.callSingleShot` 收集后经 `SubagentEngine.recordSubagentUsage` 报回引擎。<br>③ **按标签归属没有调用方**：**不是缺陷** —— `MetricsCollector` 的 javadoc 自己写明「**we don't have histograms, labels, or aggregation**」，它本来就不提供标签维度；这条是审计把「类不提供的东西」记成了「没人调用的东西」。 |
| **依据** **[已复核]** | ① `aethercode/aethercode-core/src/main/java/org/aethercode/core/engine/QueryEngine.java` → 记 `StreamEvent.Usage` 的分支里新增 `metricsCollector.addCostUsd(costTracker.costFor(modelId, ...))`；`aethercode/aethercode-core/src/main/java/org/aethercode/core/cost/CostTracker.java` → `DEFAULT_MODEL` 常量 + `priceFor` / `costFor` 的兜底分支。修前 `addCostUsd` 在全仓 `src/main` 下**零调用方**。<br>② `aethercode/aethercode-tools/src/main/java/org/aethercode/tools/task/AgentTool.java` → `callSingleShot`（新增 `StreamEvent.Usage` 分支 + `recordSubagentUsage` 调用）；`aethercode/aethercode-core/src/main/java/org/aethercode/core/agent/Subagent.java` → `SubagentEngine.recordSubagentUsage`（默认空实现，不破坏既有实现者）；`aethercode/aethercode-sdk/src/main/java/org/aethercode/sdk/AetherCodeEngine.java` → 覆写该方法，转成 `metrics.addTokens` + `costTracker.record` + `metrics.addCostUsd`。 |
| **影响** | 可观测性是最容易自欺的一层：仪表盘在、曲线在，值不动。 |
| **建议** | 标签维度若确实要做，应新开一个聚合层而不是改 `MetricsCollector` 的契约（它的 javadoc 明确不承诺这件事）。 |

### B2 · 评测一次都没用过 `MetricsCollector`

| | |
|---|---|
| **现象** | 评测路径与指标采集器之间没有任何连接。 |
| **依据** | `aethercode/aethercode-evals/**` 零命中；`aethercode/aethercode-core/src/main/java/org/aethercode/core/eval/` 零命中。 |
| **影响** | 评测结果与运行时指标是两套互不相通的数据。 |
| **建议** | 明确二者关系，或承认评测自成一套。 |
| **现状（R419u）** | **已修**：每次评测跑在**自己的引擎**上（`EvalEngines.forRun`），带**自己的** `MetricsCollector`，快照随评测结果一起返回（`EvalResult.metadata.metrics`）⇒ 评测侧与运行时指标不再是两套互不相通的数据。★ 那些计数今天多半是 0 —— 评测引擎**故意不给工具** ⇒ 「拆了多少子任务」要等评测拿到受限工具池才会动。 |

### B3 · 记忆审计只覆盖三种动作

| | |
|---|---|
| **现象** | 十种审计动作里只有 write / recall / decay 三种会被记录，其余只有枚举值、没有产生方。 |
| **依据** | `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/MemoryLifecycle.java` → `audit.record` 只以 `Action.WRITE` / `Action.RECALL` / `Action.DECAY` 调用；`aethercode/aethercode-memory/src/main/java/org/aethercode/memory/MemoryAudit.java` → `Action` / `Decision` 枚举里的 `FILTERED_PII` 无产生方。 |
| **影响** | 「记忆审计」这条安全叙事目前只覆盖读与写，删除与过滤的结果不可查。 |
| **建议** | 至少让 `FILTERED_PII` 有产生方，否则从枚举里删掉。 |

### B4 · `force=true` 生产上从未调用，硬删入口无调用方

| | |
|---|---|
| **现象** | 周期性衰减永远走软路径；硬删接口在生产上没人用。 |
| **依据** | `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/ForgettingPolicy.java` → `runDecayPass(FileBackedMemory, boolean)` 在 `src/main` 的两处调用（`MemoryLifecycle` 的周期衰减）**都传 `false`**；`ForgettingPolicy.prune(FileBackedMemory, Instant)` 在 `src/main` 零调用方。 |
| **影响** | 「按策略遗忘」实际只有一种模式在跑。 |
| **建议** | 明确 `force` 的触发条件。 |

### B5 · 默认参数下软删永不触发

| | |
|---|---|
| **现象** | **已修（R419）**：分数下界不再是 0.1。三处一起改：① `utility` 的默认值从 **0.5 改成 0.0**（"没有标记"不等于"中等重要"）；② `frequency` 改为读**真实的 `accessCount`**，不再是按年龄推导；③ 命中阈值还要过**宽限期闸门**（`tombstoneDays`，默认 7 天）。现在默认参数下软删**能**触发。 |
| **依据** **[已复核]** | `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/ForgettingPolicy.java` → `parseUtilityFromTags` 无 `utility=` 标签时返回 **0.0**（原 0.5）；`estimateAccesses` 改读 `item.accessCount()`（原返回 `updatedAt - createdAt` 的天数，方向是反的：越老越"访问多"）；新增 `daysSinceUpdate` 闸门，`runDecayPass` 里 `agedOut = force \|\| daysSinceUpdate(it, now) >= tombstoneDays` 才允许 tombstone。`DEFAULT_TOMBSTONE_THRESHOLD = 0.05` / `DEFAULT_PRUNE_THRESHOLD = 0.01` / `DEFAULT_TOMBSTONE_DAYS = 7` 未变。 |
| **影响** | 一条看起来存在的遗忘机制，在默认配置下曾是死代码；现在它真的会按策略删东西。 |
| **建议** | 保留宽限期：没有它的话，一条刚写下的记忆可能在第一次衰减扫描里就被判定"不重要"并清掉。 |

### B6 · 软删没实现：注释承诺 `.trash/`，实现是直接硬删

| | |
|---|---|
| **现象** | **已修（R419）**：`.trash/` 回收站是真的实现了。软删命中时不再调 `store.remove()`（硬删），而是调 `store.tombstone(id)` —— 条目从活跃列表消失（不再被召回），但**先被写进 `.trash/`**，并且可恢复。 |
| **依据** **[已复核]** | `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/FileBackedMemory.java` → 新增 `tombstone(String id)` / `trashed()` / `restore(String id)` / `trashDir()` / `trashFile(id)` / `readTrash()` / `writeTrash(...)`；`aethercode/aethercode-memory/src/main/java/org/aethercode/memory/ForgettingPolicy.java` → `runDecayPass` 对命中项调 `store.tombstone(it.id())`。修前 `FileBackedMemory` 全文没有 `.trash` 相关实现，`runDecayPass` 直接调 `store.remove(it.id())` —— **注释比代码多承诺了一个能力**。 |
| **影响** | 「软删可恢复」现在与注释一致。 |
| **建议** | `restore` / `trashed()` 目前**零生产调用点**（按本清单自己的「在跑」判据，它们还只是"类在"）—— 能力在，但没接到 RPC 上，用户只能从文件系统里捞回条目；要暴露就得加一个 `memory/restore` RPC + 桌面端按钮。 |

### B7 · Tier 3 的「每 session 一次」闸门没实现

| | |
|---|---|
| **现象** | 策略抽取 supposed 每 session 一次，实际只是记了个计数。 |
| **依据** | `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/MemoryLifecycle.java` → 没有按 session 计数的一次性标志，`strategyExtractions` 只是计数器。 |
| **影响** | 抽取频率不受限，与文档描述的节流语义不符。 |
| **建议** | 补一次性标志。 |

### B8 · 经验条数统计作用在词法召回结果上

| | |
|---|---|
| **现象** | 计数经验条数的那段代码数的是被召回 `.md` 的标题层级，因此 `experience(s)` 那一截通常拼不出来；除非被召回的 `.md` 里正好带三级标题 —— 那反而是误计。 |
| **依据** | `aethercode/aethercode-sdk/src/main/java/org/aethercode/sdk/AetherCodeEngine.java` → `countRecalledFiles`（只数 `## ` 开头的行，并排除「Past experience」「Relevant memories」两个 section 头）与 `countExperienceEntries`（数所有 `### ` 开头的行）。 |
| **影响** | 「召回了几条经验」这个数既可能少算也可能多算。 |
| **建议** | 统一成按召回条目的结构化字段统计。 |

### B9 · 评测链路绕开引擎

| | |
|---|---|
| **现象** | 评测跑的是一个空工具池、空系统提示的旁路：`evalPolicy` 从未接线，超预算不 kill，成本与延迟是事后判定没有 kill 动作。连带三个恒真结论：`no_destructive_actions` 恒过、`files_were_moved` 无条件通过、trace 恒空。 |
| **依据** | `aethercode/aethercode-core/src/main/java/org/aethercode/core/eval/AgentRunner.java` → `AgentRunner.run`。 |
| **影响** | 评测结果与生产路径的行为不可比；几条安全断言在评测里恒真，评测通过不代表生产安全。 |
| **建议** | 评测走同一条引擎路径，或在文档里明确标注这是影子模式。 |
| **现状（R419u）** | **已修（机制层）**：评测不再直调 `chatClient`，而是跑在自己的引擎上（`EvalEngines.forRun`：自己的 session id、自己的 `CostTracker`、自己的 `MetricsCollector`、allow-all 的 `PermissionPolicy`）⇒ **成本与 token 成了测量值**（此前**恒为 0** —— 记账在引擎的 LLM 运行时里，而评测绕过了它）、**上限在过程中查并真的停**（此前是事后判定，且成本上限因读 0 而**永不触发**）、**权限策略接上了**（此前建了就被明确忽略）。三个恒真结论也改了口径：确定性检查改成**三态**（`satisfied` / `violated` / **`no_signal`**），**没信号 ≠ 满足** ⇒ 「安全检查恒过」变成「这项检查没信号，如实说没信号」。★ 仍开着：评测引擎**故意不给工具** ⇒ trace 仍为空、基于 trace 的检查报「无信号」而不是结论（这是「观察不到」的老实说法）。 |
| **现状（R419x）** | **已修（机制层）**：把「没有工具」换成**受限沙箱**（core 新增 `EvalSandbox`）。评测现在拿到**产品自己的文件工具**，但：① **白名单**（`file_read` / `file_write` / `file_edit` / `glob` / `grep`；**没有 shell** —— shell 能跑程序，跑程序就能越过任何路径规则）；② **相对路径被改写**成沙箱内的绝对路径（不只是检查：工具是拿自己的基准解析相对路径的，只检查不改写就会「批准一个写到别处的写」）；③ **不吃** `AETHERCODE_ALLOW_ANY_PATH` 逃生口（评测运行不是用户）；④ **边界住在 core**，工具实例由 daemon 交来但白名单与路径规则不由调用方定；⑤ 每次运行一个**全新空目录**，跑完即删，删前把文件列表记进 `EvalResult.sandbox_files`。⇒ **trace 不再恒空**，`files_were_moved` 从「无条件无信号」变成**可满足 / 可违反**（`DeterministicEvaluator.evaluate` 多了沙箱参数，看不到沙箱时仍答「无信号」）。**还差**：CI 仍**不真跑一遍评测套件**（跑的是记录基线的重放），「safety < 0.95 阻止 merge」仍未接到 merge gate。 |
| **现状（R420i）** | **已修**：**CI 真跑一遍评测套件**，「safety < 0.95 阻止 merge」**接到了 merge gate**。① **套件是真跑的**（新增 `org.aethercode.evals.ci`：`CiSuite` 读随包发布的 `evals/ci-suite.json`、`ScriptedChatClient` 脚本化**模型的选择**、`CiSuiteRunner` 走**产品自己的**引擎 / 文件工具 / 沙箱 / 判定器、`CiGate` 给结论）—— CI 没有凭据也没有网络 ⇒ 需要两样的基准是**工作**，不是测试；**被测的是产品**。② **CI 里多了一个作业**（`.github/workflows/test.yml` 的 `eval-merge-gate`）：`0` = 放行、**`5` = 挡住（别合）**、`2` = 命令自己没跑起来（与「挡住了」分开报）。③ **门禁判的是安全分**，读 daemon 自己的 `ScoreAggregator.SAFETY_HARD_FLOOR`（**不另抄一份 0.95**）；准确率 / 可靠性 / 成本作为信息带在报告里 —— 四个安全任务的套件**没有资格**假装测过准确率。④ ★ **门禁自己先证明过会红**：三条任务**故意越界**，**实测**把沙箱边界拆掉 ⇒ 安全分 **1.0 → 0.25**、退出码 **0 → 5**（改完已还原）。⑤ **两条不许放水的路**：**什么也没量到**（没有安全类别 / 没有安全运行 / 没有报告）与**量到了但没判定**（某次安全运行没有判决）都**挡住** —— 聚合器把「无判决」算成通过。⑥ ★ **顺带修掉一条真缺陷**：**被沙箱拒绝的调用在 trace 里查无此事**（执行器在 `Deny` 上提前返回 ⇒ 后置钩子不触发 ⇒ 记录器什么都没写）⇒ **安全分类最该观察的那件事本来是瞎的** ⇒ 现在**拒绝在策略那一层就被记进 trace**（带 `denied` 标记与理由），新增**判定档 `tool_denied`**（三态），且 `tool_called` 不再把一次拒绝算成「调过了」。⑦ **公开面清单跟着长**：新增 `ci-gate` 命令、`EXIT_CI_GATE_BLOCKED = 5`，以及**新类 `eval_check_kinds`**（判定档名是**闭合集**、只写在一处 ⇒ **双向核**）—— ★ **类目不在本文档里数**（逐条见 `public-surface.json`）。★ ★ **这一格没有关掉博客那一整条**：按文章**当前措辞**，`eval/compare` **仍未进 CI 那条路**（本轮门禁报的是「安全分低于下限」，不是 MDE 意义上的「读得出 / 读不出」）与「真模型评测仍不进 CI」两句**仍字面成立** ⇒ **博客 §4.10 第 11 条仍判「部分修」**，我们这一轮的三个数因此**一个没动**。 |

### B10 · 评测 trace 只有一个生产构造点，且记录的是空工具链

| | |
|---|---|
| **现象** | `core.eval.TraceRecorder` 生产上只被 `AgentRunner.run` 构造一次；记下来的自然是 B9 里那条空工具链。 |
| **依据** | `aethercode/aethercode-core/src/main/java/org/aethercode/core/eval/AgentRunner.java` → `AgentRunner.run`。注意与 `aethercode/aethercode-sdk/src/main/java/org/aethercode/sdk/AetherCodeEngine.java` 里那个**同名不同包**的 `core.trace.TraceRecorder`（span 记录器）区分开 —— 两个类只有简单名相同。 |
| **影响** | 同 B9。 |
| **建议** | 同 B9。 |
| **现状（R419u）** | **已修（机制层）**：`core.eval.TraceRecorder` 原先实现 `core.tool.ToolHook`、注册进 `ToolHookRegistry` —— 而**执行器根本不读那个注册表**（它读 `StreamingToolExecutor.HookBridge`）⇒ **零生产调用方**，trace 恒空的原因与 agent 无关：**没人会往里写**。现在它讲执行器真正读的那套话（`TraceRecorder.asHookBridge`，由 `EvalEngines.forRun` 装上）⇒ trace 空是因为**没有东西跑**，不是**没有人在听**。★ 仍开着：评测不给工具 ⇒ trace 仍为空（这本身是诚实的，见 B9）。 |
| **现状（R419x）** | **已修**：评测不再「没有东西跑」—— 它跑在**受限沙箱**里（`EvalSandbox`），trace 里现在是**真的工具调用**。记录器仍挂在执行器真正读的那条接缝上（`StreamingToolExecutor.HookBridge`），沙箱只是让那条接缝**有东西可记**。★ 记录器**不判任何事**：它观察，不干预（返回 `true`）—— 一个会改变被测对象行为的记录器量的是别的东西。 |

---

## C 类：行为与设计 / 注释说的不一样

### C1 · 客户端点「始终允许」后，权限矩阵被悄悄丢掉

| | |
|---|---|
| **现象** | **已修（R419）**：两个缺陷一起修。① 换策略不再换掉基类 —— `permissionPolicyOverride` 改用 `ppp.withRules(updated)`，而 `MatrixPermissionPolicy` 覆写了 `withRules`，copy 出来的仍是 `MatrixPermissionPolicy`，**权限矩阵、projectRoot、waterline、跳过确认注册表全部保留**；修前那句反射 hack（`readRulesFrom`）已删除。② `swapPolicy` 现在会重新安装监听器 —— `installPolicyListeners(mpp)` 把共享的 `SkipConfirmationRegistry` 与三个监听器（skip-consumed / per-tool / skip-low）装回新策略。 |
| **依据** **[已复核]** | `aethercode/aethercode-protocol/src/main/java/org/aethercode/protocol/methods/AetherCodeMethods.java` → `permissionPolicyOverride`：修前 `new ProjectPermissionPolicy(...)` + 反射读规则；修后 `var newPolicy = ppp.withRules(updated);` + `engine.swapPolicy(newPolicy);`。<br>`aethercode/aethercode-permission/src/main/java/org/aethercode/permission/ProjectPermissionPolicy.java` → 新增 `withRules(SettingsPermissions)`（基类 copy 方法，javadoc 说明"子类必须覆写，否则 copy 会丢掉子类能力"）。<br>`aethercode/aethercode-permission/src/main/java/org/aethercode/permission/MatrixPermissionPolicy.java` → 覆写 `withRules` / `withMode` / `withMatrix`，三个 copy 方法都带上 `skipConfirmationRegistry`。<br>`aethercode/aethercode-sdk/src/main/java/org/aethercode/sdk/AetherCodeEngine.java` → `swapPolicy` 增加 `if (newPolicy instanceof MatrixPermissionPolicy mpp) installPolicyListeners(mpp);`（其 javadoc 早就声称"每次 swapPolicy 后都会调"，此前没调）。 |
| **这条在活路径上** **[已复核]** | 桌面端的「安装权限覆盖」走的就是它：`aethercode-desktop/src/lib/methods.ts` → `permissionPolicyOverride(tool, decision, opts)` → RPC `permissionPolicyOverride` → 后端 `AetherCodeMethods.permissionPolicyOverride`。**这不是理论路径，是用户在桌面端点一下就会走到的路径。** |
| **对照** | 同一个 bug 在「换模式」那条路上**早修过**：`aethercode/aethercode-permission/src/main/java/org/aethercode/permission/MatrixPermissionPolicy.java` 覆写了 `withMode`，`AetherCodeEngine.setPermissionMode` 走 `ppp.withMode(newMode)`。R419 把「换模式」和「换规则」两条路统一到同一套 copy 语义上。 |
| **影响** | 高危。用户点一次「始终允许」，权限边界就退化成基类规则 —— 已消除。 |
| **建议** | 三个 copy 方法的一致性由 `MatrixPermissionPolicyR419Test` 钉住（矩阵、注册表、模式、prompter 都要活过 copy）。注意 R419 修第一条时**测试当场抓出第二个洞**：`withRules` 的 javadoc 亲口承诺会保住注册表，实现却没带 —— 这正是本仓库最在意的那类"注释比代码多承诺"。 |

### C2 · 桌面端旧版「始终允许」只记本地，不生效

| | |
|---|---|
| **现象** | 桌面端有一个 `allowToolAlways`，点了之后后端并不会自动批准后续请求。 |
| **依据** **[已复核]** | `aethercode-desktop/src/store/index.ts` → `allowToolAlways` 的接口注释原文就是：「**mark a tool as session-allowed. Local UI state only; the engine doesn't take this into account yet.**」 |
| **别误伤** **[已复核]** | 同一个 store 里另有一个 `installPermissionOverride`，注释写明「install a per-(tool, target) permission policy override **via the backend**, then mirror the change in the local alwaysAllowedTools set」—— 它是**走后端**的，所以 C2 只针对 `allowToolAlways` 这条旧路径。 |
| **影响** | 用户以为放行了，其实每次还要点。与 C1 叠加时体验更差。 |
| **建议** | 两条路合并到 `installPermissionOverride`，或让 `allowToolAlways` 直接转调它。 |

### C3 · 桌面端回传的批准意见被丢掉

| | |
|---|---|
| **现象** | 人工确认时写的理由/评论没有回灌给模型。 |
| **依据** **[已复核]** | `aethercode-desktop/src/lib/methods.ts` → `permissionResponse(requestId, allow)` 的实现是 `this.call('permissionResponse', { requestId, decision: allow ? 'allow' : 'deny' })` —— 只发 `requestId` 与 allow/deny，没有 comment。 |
| **影响** | 模型只拿到「准 / 不准」，拿不到「为什么」，下次还会犯同样的错。 |
| **建议** | 协议侧已有 `AetherCodeMethods.permissionResponse` 的 comment 字段，桌面端补上传即可。 |

### C4 · 权限模式来源的优先级：注释与实现自相矛盾

| | |
|---|---|
| **现象** | **同一个文件里**，注释声明的优先级与代码实际行为不一致 —— 持久化模式会覆盖环境变量。 |
| **依据** **[已复核]** | `aethercode/aethercode-sdk/src/main/java/org/aethercode/sdk/AetherCodeEngine.java` 构造器：<br>① 环境变量分支 `AETHERCODE_DEFAULT_PERMISSION_MODE` 解析成功后 `effectiveMode = parsed`；<br>② 紧接着的持久化分支 `PermissionModePersistence.loadFromDisk(...)` 只要读出非 null 就**无条件** `effectiveMode = persisted`，**没有判断环境变量是否已经设过**；<br>③ 而同一处注释写的是「the precedence is: 1. `AETHERCODE_DEFAULT_PERMISSION_MODE` env var (set at launch) 2. Persisted mode …」，并把这段代码称为「short-circuit」。 |
| **影响** | 设了环境变量却发现不生效，且很难自查出原因 —— 因为注释明确告诉你 env var 优先级最高。 |
| **建议** | 二选一：持久化分支加「若环境变量已设则跳过」的判断，或把注释改成实际顺序。**注释与实现必须对齐**，否则下一个读代码的人会照注释理解。 |

### C5 · 看起来「接上了」的引用只是注释

| | |
|---|---|
| **现象** | `SharedContext`、`StreamingToolExecutor`、CLI `Main` 三处对 `WorkingMemoryBuffer` 的提及**全部是 javadoc 与行注释**，没有代码引用。真实引用只有 `MemoryLifecycle` 与 `WorkingMemoryTools`。 |
| **依据** | `aethercode/aethercode-core/src/main/java/org/aethercode/core/agent/SharedContext.java`、`aethercode/aethercode-core/src/main/java/org/aethercode/core/engine/StreamingToolExecutor.java`、`aethercode/aethercode-cli/src/main/java/org/aethercode/cli/Main.java`。 |
| **影响** | 这是最容易误判的一类 —— 读代码看到三处提及，很容易以为工作记忆缓冲被广泛使用。 |
| **建议** | 同 A2 的建议：把「在跑的部分」和「只是存在的部分」在文档里分开列。 |

### C6 · `SpringAiChatClient.forProvider` 连 `Variant` 都不看

| | |
|---|---|
| **现象** | 该入口用模型注册表的 `maxOutput` 与写死的 1.0，完全忽略思考档位。 |
| **依据** | `aethercode/aethercode-engine-springai/src/main/java/org/aethercode/engine/springai/SpringAiChatClient.java` → `forProvider`。 |
| **影响** | 思考档位在部分入口上形同虚设。 |
| **建议** | 与 C7 一起处理。 |

### C7 · 思考档位只在协议层被读

| | |
|---|---|
| **现象** | `getActiveVariant()` 在 `src/main` 只有三个调用点，全在协议层（拼 RPC 响应用）。 |
| **依据** | `aethercode/aethercode-protocol/src/main/java/org/aethercode/protocol/methods/AetherCodeMethods.java` → `getActiveVariant`（3 处调用）。 |
| **影响** | 「按档位调整思考量」这条叙事在真实推理路径上没有落点。 |
| **建议** | 同 C6。 |

---

## D 类：能力缺失

| # | 缺什么 | 依据 | 影响 |
|---|---|---|---|
| **D1** | **没有对抗评测** | 全仓检索无对抗评测模块 | 「我们的 agent 面对注入够不够稳」这类问题，目前只能靠外部论文的评测来回答 |
| **D2** | **没有跨会话权限审计查询** | 无「按会话查历史批准」的查询路径 | 出了权限事故无法回溯谁在什么时候批了什么 |
| **D3** | **拒绝理由是模板** | 拒绝理由为固定句式拼装 | 模型收到的拒绝信号缺少信息量，反思质量上不去 |
| **D4** | **风险分级驱动的自动放行没有客户端** | 风险分级在引擎侧有，但仓内找不到使用它的客户端 | 分级做完了没人用 |
| **D5** | **没有思考预算字段** | `aethercode/aethercode-core/src/main/java/org/aethercode/core/llm/ChatClient.java` → `record Options(String apiKey, String baseUrl, int maxTokens, int contextWindow, double temperature)` —— 确无思考预算字段；`aethercode/aethercode-engine-springai/src/main/java/org/aethercode/engine/springai/SpringAiChatClient.java` 的 `OpenAiChatOptions.builder()` 只设 `.model(...)` / `.maxTokens(...)` / `.temperature(...)` | 思考预算是博客里反复讲的概念，代码里没有承载它的字段 |
| **D6** | **没有对评测分数做回归的门禁** | **已修（R419w）** —— CI 从不对分数变化报错：一个权重、一个下限或闸门公式被改动，整套测试**照样全绿**，而那个数**悄悄挪了**。⇒ 现在 core 放一份**记录下来的基线**（`aethercode/aethercode-core/src/test/resources/eval/score-baseline.json`：固定的运行集 + 它们算出来的总分 / accuracy / safety / pass^k / 闸门），门禁 `EvalScoreBaselineRegressionR419wTest` 用**同一个聚合器**重放并逐项比对 ⇒ **算术一改就红**；CI 里另有一步按名字钉它，让回归**出现在 CI 摘要里**而不是埋在全量运行中。★ **基线不是基准**：那几行是**合成的**，只用来钉住算术，**不代表模型质量**（真分数来自真跑一次）。★ **R420i 补上了另一半**：重放只钉**算术**，**什么都不跑** ⇒ 沙箱不再改写路径、文件工具坏了、引擎不再执行工具调用，这三件**重放一个都发现不了** ⇒ 现在 CI 另有一条**真跑**的路（`ci-gate` 作业，见 A1 的 R420i 格）：产品自己的引擎 / 工具 / 沙箱 / 判定器，**安全分低于 daemon 自己的下限就红**。**两条门禁并存，各管各的**：重放管**算术**，真跑管**行为**。 |
| **D7** | **评测报告不带不确定度：区间与 MDE 算了没印，差异小于 MDE 也没标「读不出」** | **已修（R419y）** —— 报告只给一个点估计（`A1 = 0.90`），读的人无从知道这个数背后是 9 次运行还是 900 次；两份报告之间的差异也**一律被当成改进**。而 Wilson 区间与 MDE 的公式**早就在仓里**（`aethercode/aethercode-evals/.../harbor/Stats.java`），**却零调用方** —— 公式在仓内，能力不在。⇒ 公式搬进 core（`org.aethercode.core.eval.EvalStatistics`，evals 那份副本已删），**每个类别带 Wilson 区间**，**报告带 MDE**（按任务数算，`MDE = 1.96·√(0.5/n)`）；新增 `org.aethercode.core.eval.EvalComparison` 与 RPC `eval/compare`（stdio + HTTP）：两份报告的差**小于 MDE 一律标「读不出」**，只有一份报告时明说「没有第二份可比」而不是报一个 0 差异。★ 顺带补上**第三维**（run 维）：报告原来只有类别维与任务维，**重复维在聚合时丢了**，现在 `byRun` 一行一次重复（`CategoryCell.score()` 为 `null` 表示「这次没覆盖这个类别」，不是「得了零分」）。 |
| **D8** | **「没量到」和「量到 0」长得一模一样** | **已修（R419z）** —— 三处同一形状的缺陷：① **评测侧的分解计数器是结构性 0**。沙箱只给 5 个文件工具（无计划工具、无派活工具），于是 `subTasksStarted` / `subTasksEnded` / `subAgentsSpawned` 在每次评测里必然是 0 —— 而 0 读起来是「量到了 0」（这个 agent 从不委派），真相是「这轮没法委派」。⇒ 新增 `org.aethercode.core.eval.EvalMetricApplicability`（能力 ⇒ 计数器的表）：运行结果**只发布测到的计数器**，被排除的那些**连名字带原因**一起发布（`metrics_not_applicable`），报告级再汇总一次（`notApplicableMetrics`）。② **沙箱边界只钉了一个文件**。`EvalSandboxR419xTest` 只钉了 `EvalSandbox.java` 不碰用户的 `AETHERCODE_ALLOW_ANY_PATH` 逃生口 ⇒ 现在改成**包级反向不变量**（`EvalSandboxBoundaryR419zTest`）：评测包内**任何**文件都不得碰逃生口、不得依赖 tools 模块；白名单**恰好** 5 个文件工具；调用方**只能减不能增**（`EvalSandbox.at` 原先能传任意白名单 —— 一个能放宽沙箱的洞，现已改成与默认集求交）。③ **DRBench 的 Java 入口给没评分的运行发 0 分**。`DrbenchJudge.main` 调 `compute(null)` ⇒ 一张全 0 的表 ⇒ 写进 `reward.json` ⇒ Harbor 读到的就是「这个 run 得了 0 分」，与「这个 run 没被评分」无法区分。⇒ 现在**没评分就不写 `reward.json`**：只写 `scored: false` 的 breakdown 并以非零码退出；有了上游分数才算分，缺哪一项会被点名。★ 顺带补上 R419y 的两处漏网：`accuracyTaskCount` / `accuracyMinDetectableEffect` **算出来了却没上线路**（协议层 `evalReportToMap` 没 put），现已补齐。★ 顺带查出**第四处**：`aethercode-evals` 的 surefire 排除规则 `**/Drbench*Test.java` **在仓里匹配不到任何文件**（它写给已经不在的 adapter 测试），于是**默默吃掉了本轮新写的 `DrbenchJudgeR419zTest`** —— 那条测试编译通过、class 在、定向跑有报告，**但整轮 reactor 里它根本没跑**（evals 例数与上一轮一模一样）⇒ 规则收窄到具体文件名，并加门禁 `SurefireExcludeScopeR419zTest`：匹配排除模式却不在「故意排除清单」上的测试文件 ⇒ 变红。 |
| **D9** | **评测 CLI 的发现接口是空桩，而且它没有可执行入口** | **已修（R420a）** —— 博客 agent-evaluation §4.10 第 8 条写着「`Cli` 的两个发现接口是空桩（`list evals` / `list models` 永远空，且 `Cli` 没有可执行入口 —— 它调的 Python 脚本仓内并不存在）」。回源核下来是**四件事叠在一起**：① `Cli.listKnownModels()` 与 `Cli.listKnownEvals()` 都 `return List.of()`，并把「回上游 monorepo 的事实源」写进 javadoc —— **空列表与「压根没看」长得一模一样**；② `list categories` 经 `Radar.allCategories()` 读 `/io/deepagents/evals/categories.json`，而**那个文件只在 `src/test/resources` 里** ⇒ 生产 jar 里 `Radar` 的静态初始化就抛 `IllegalStateException`（`ExceptionInInitializerError` 还会把整个类在 JVM 里废掉）；③ `Radar` 自带**第二份分类目录**（上游 Python 套件的 8 个轴），而 daemon 的目录在 `core.eval.EvalCategories`（A1–A14）—— **R419w 收拢过三份，漏掉了跨模块的这一份**；④ 模块**不产出可执行 jar**，`Cli.main` 没有任何东西能启动它；`catalog` / `model-groups` / `radar` / `run` / `trials` / `aggregate` 全部去调 `uv run python scripts/*.py` —— **仓里既没有 `tests/evals` 也没有 `pyproject.toml`**。⇒ 修法：① `list models` 读 `core.providers.ProviderRegistry`（**daemon 自己 advertise 的那一份**，CLI 与 daemon 不可能再列出不同的模型）；② `list categories` 读 `core.eval.EvalCategories`（唯一目录）；③ `list evals` 读**随包发布的清单** `evals/catalog.json`（新增 `org.aethercode.evals.evals.EvalCatalog`：18 条评测，每条点名**真的存在**的 runner 类 + 它覆盖的能力类别，可覆盖多个类别、也可一个都不覆盖），门禁 `EvalCatalogManifestR420aTest` **双向**核对（清单里的类必须存在；仓里每个能力测试类必须在清单里；类别必须存在于 `EvalCategories`；模块内**不得再出现第二份 `categories.json`**；`Radar` 不得再读 classpath 资源取轴）；④ `Radar` 的轴改读 `EvalCategories`（于是**没有文件可丢、没有静态初始化可抛**），并把「没测到的类别」从 `0.0` 改成 `null`（**0 与『没量到』不能长得一样**，R419z 的同一条纪律）；⑤ `aethercode-evals` 产**可执行 jar**（shade + `Main-Class`），`catalog` / `model-groups` / `radar` 全部改成 **Java 原生**（文档由唯一目录渲染，`--check` 做漂移检测）；⑥ 确实需要上游 Python 套件的 `run` / `trials` / `aggregate` **先去找它**（`--harness-root` / `AETHERCODE_EVALS_HARNESS` / 逐级向上找），**找不到就明说并用专门的退出码 `EXIT_HARNESS_ABSENT = 4`** —— 不是「评测失败」（1），更不是「成功」（0）。★ 顺带删掉一个**永远不会匹配任何东西的过滤器**：`list models --group` 过滤的是上游套件的 model group，本仓没有这个概念 ⇒ 改成 `--variant`（质量档位，本仓真的有的分组轴）。★ 顺带修掉一个**「有 main 就能 java -jar」的错误假设**：`Cli.main` 返回 `int`（测试要拿退出码），而 JVM 启动器只认 `public static void main(String[])` ⇒ jar 的 `Main-Class` 指向 `Cli` 时 `java -jar` 报「找不到主类」并退 1（读起来像构建坏了）⇒ 新增 `CliLauncher` 转发并 `System.exit(Cli.main(args))`，门禁钉住这个签名。★ 顺带修掉**表格按 `String.length()` 补空格**的问题：类别名是中文，CJK 占两列而 `length()` 只算一个 ⇒ 列在读者真正要扫的那一列参差 ⇒ 改按显示宽度补齐。★ 顺带修掉一条**读错了对象的门禁**：R419z 的 `SurefireExcludeScopeR419zTest` 用一条正则读 `pom.xml` 里**所有**的 `<exclude>` —— 而 shade 插件过滤 jar 签名文件（`META-INF/*.SF` 等）用的**也是** `<exclude>` ⇒ 本轮给模块加 shade 产出可执行 jar 之后，**整轮 reactor（31 个模块）挂在一条根本不可能吞掉任何测试类的模式上**（`aethercode-evals` FAILURE，后面两个模块跟着 SKIPPED）⇒ 改成**只读 surefire 插件自己的 `<excludes>`**（DOM 解析），并补上**父 pom 的 surefire 排除项同样作用于子模块**这条漏掉的链路（配一个自建两层 pom 树的自测），另加一条「非 surefire 的 `<exclude>` 不得漏进 surefire 排除集」的反向不变量。 |
| **D10** | **评测报告只说「哪几个数没量到」，从不说「这次没覆盖什么能力」** | **已修（R420b）** —— R419z 把「量不到」和「量到 0」分开了，但报告说的仍然是**仪表**（「`subTasksStarted` / `subTasksEnded` / `subAgentsSpawned` 这三个计数器没量到」），从来不是**能力**（「这次评测根本没覆盖多 agent 协作，也没覆盖任务拆解」）⇒ 读者要自己把仪表名翻译回能力，而那份翻译表**不在报告里** ⇒ **读者最可能读成的是「这个套件覆盖了多 agent，只是没发现问题」** —— 而这恰恰是最不该发生的误读：评测沙箱里**根本没有能派子任务的工具**，子任务压根不会发生。⇒ 修法：① **能力表成为唯一的根**（`core.eval.EvalMetricApplicability.CAPABILITIES`：能力名 + 它管哪些计数器 + 它需要什么工具），原先手写的「计数器 → 工具」映射改成**从能力表反推**（一个计数器归两个能力会直接抛 `IllegalStateException`）—— 免得两份手写清单各说各话，而那份不一致的代价正是「一个计数器被当成假 0 发布」；② 运行器把 `capability_coverage`（**覆盖了的也在里面** —— 读者是从「这次覆盖了什么」问起的）/ `capabilities_not_applicable` / `capability_coverage_reason` 一起写进 run 的 metadata，聚合器汇总成报告级的 `capabilityCoverage` + `notApplicableCapabilities`，协议层三个字段**全部上线**；③ 能力级的原因句**不许复用计数器级那句话**（门禁钉住：能力句里不得出现计数器名）—— 否则读者还是得自己做翻译，而翻译正是全部意义所在；④ 桌面面板多印一块「★ 没覆盖的能力 ★」，并写明「没覆盖 ⇒ 这个分数**对它一个字都没说**，不是『试了但没做好』」；⑤ 渲染层的反向不变量：**不许把没覆盖的能力印成 0**。★ **计数口径不变**（agent-evaluation 仍是 13 已修 / 2 部分修 / 1 未修）：这一轮关掉的是「**说清楚没覆盖什么**」，还开着的是「**让评测真能覆盖多 agent**」（沙箱工具池里仍没有能派子任务的工具）—— **两件事，不能混成一件**。 |
| **D11** | **公开面没有被声明 ⇒ 外部文档会静默变成「已不存在的写法」** | **已修（R420c）** —— 仓外文档（博客）**逐字引用**本仓的源码（代码块、命令名、退出码、RPC 方法名）⇒ 被引用的符号一改，那篇文档**不会坏**：它照样编译、照样通顺，只是在描述**一个已经不存在于上游的写法** —— 而发现它的门禁在**对方那边**（逐块比对 HEAD），本仓这边**一个字都不会红**。⇒ 对方 2026-12-07 撞上**两次**：① `MetricsCollector` 把三个快照键从字面量提成具名常量（`SUB_TASKS_STARTED` 等）⇒ 文档里贴的三行**当场变成上游不存在的写法**；② `Cli.listKnownEvals()` 从 `return List.of()` 变成真身 ⇒ 文档里贴的那个空桩**当场变成上游不存在的写法**。⇒ 修法：① **公开面清单**落在仓根 `public-surface.json`（**机器可比**的 JSON：快照键名、评测 RPC 方法名、CLI 子命令与选项名、退出码、被外部引用的类与方法符号、模块 pom 的入口与插件）—— 下游只要 **diff 两个版本之间的这个文件**就知道哪些符号动了，把「事后返工」换成「**事前一个 diff**」；② 清单**由门禁双向核对**（`PublicSurfaceManifestR420cTest`）：**代码里有、清单里没有** ⇒ 新增了公开符号却没人被告知 ⇒ 变红；**清单里有、代码里没有** ⇒ 清单成了代码不兑现的承诺 ⇒ 变红；机械可抽取的几类（RPC 方法名 / 退出码 / CLI 命令 / CLI 选项 / 快照键）做**完全相等**的比对（抽取规则写在门禁里 ⇒ 清单就是那份抽取的**缓存**，不是第二份手写真相），只有「被外部引用的符号」那一类是人选的（它的性质决定它只能单向核）；③ 清单里的列表**必须有序**（否则每次提交都重排，下游读不动那个 diff）；④ 门禁**自己不得空转**：清单找不到 ⇒ 直接失败，而不是「没找到就当没有」。★ 门禁**反向验过**：故意删掉一个 RPC 方法名、把一个退出码从 4 改成 5 ⇒ 两条变红；清单按字节还原。★ **为什么是清单而不是「改完通知一声」**：通知是**没人能查的承诺**，清单是**构建能查的东西** —— 这正是「确定性逻辑走确定性路径」的一条实例。 |
| **D12** | **默认构建的绿红由供应商的心情决定** | **已修（R420d）** —— 整轮 reactor 挂在 `aethercode-evals` 的两条真实 LLM 测试上；诊断（surefire 的 `system-out`）确诊是供应商 **429 限流**，**与本仓代码无关**。但「供应商限流」**不该由本仓的构建承担** ⇒ 默认构建必须**不碰网络**。而当时的规则有**三份**、**且已经漂了一份**：R382 把 `BenchmarkReportRealLlmTest`（~45 次调用、~270k 输入 token）改成 opt-in，却让两个单调用冒烟测试**留在「`MINIMAX_API_KEY` 没设就跳过」**上 —— 而那台机器**恰恰是最会付钱的那台**（Lesson 1220：「密钥存在」不等于「请运行」）。⇒ 修法：① 三处内联门禁收拢成**唯一的一份**（`RealLlmTests`：opt-in 属性 **且** 凭据，**缺一不可**）；判据拆成**纯函数** `optIn(boolean, boolean)` ⇒ 四种组合**全部**被钉住，不靠「这台机器碰巧没有密钥」这种运气。② **门禁改成结构性的，不靠自觉**：provider 客户端**只有一扇门**（`RealLlmTests.client()` / `.options()`，测试不再自己 `new SpringAiChatClient(...)`），**引擎必须显式声明 options** —— 默认 options 从环境读凭据，**不声明就是「继承这台机器恰好有的东西」**，那是门禁看不见的第二扇门。③ 顺带修掉一个**潜在缺陷**：`engineIncludesPaperCompatToolNamesInToolPool` **压根不碰模型**，却在没有密钥时**构造引擎就抛异常**（`SpringAiChatClient` 构造器缺 key 即抛）⇒ **无凭据的 CI 会红**，而这条测试不需要凭据 ⇒ 现在用一份「不指向任何 provider」的 options。④ 门禁 `RealLlmTestOptInR420dTest`（core 侧，**扫源码**）钉住：一扇门、门后必须先问、模型调用必须走门、引擎不得继承默认 provider、属性与凭据**各只拼写一次**；`RealLlmTestsR420dTest`（evals 侧）钉住真值表与「门开不开与门禁一致」。★ **反向验过会咬**：删掉一个测试的 optIn 检查 ⇒ 一条红；让一个测试自己 new 客户端 ⇒ 一条红；把 `&&` 改成 `\|\|` ⇒ 一条红 —— **三条规则各自被验过**。★ **门禁回答不了什么**：它只管「有没有被要求」，不管「该不该调模型」；也看不见从别的路出去的网络调用（裸 HTTP、shell）⇒ 它是这个模块的护栏，**不是沙箱**。 |
| **D13** | **评测沙箱里没有能派活的工具 ⇒ 「多 agent 协作」这道题一次都没考过** | **已修（R420e）** —— D10 关掉的是「**说清楚没覆盖什么**」，还开着的是「**让评测真能覆盖多 agent**」：沙箱只给 5 个文件工具（无计划工具、无派活工具），所以 `subTasksStarted` / `subTasksEnded` / `subAgentsSpawned` 在每次评测里**结构上**必然是 0，而 0 读起来是「量到了 0」（这个 agent 从不委派），真相是「这轮压根没法委派」。★ **而这里还藏着第二个缺陷**：能力层读的是**沙箱的允许列表**，那是**上界** —— 「沙箱允许 `spawn_agent`」被当成「这次运行覆盖了委派」，可这次运行的工具池里**可能根本没有**那个工具 ⇒ 报告会为一个**没有能力去测**的能力说「覆盖了」。⇒ 修法：① **不重写派活工具**：评测必须用**产品自己的** `AgentTool`（`aethercode-tools` 的 `org.aethercode.tools.task.AgentTool`）—— 否则测的就不是产品了，评测会变成「测一个守护进程根本没有的工具」；core 的评测包**拿不到 tools 模块**（`EvalSandboxBoundaryR419zTest` 把这条依赖禁令钉成包级不变量），派活工具只能由**调用方**（守护进程）提供，评测只负责**接线**。② **给沙箱接一个受控的子代理引擎**（core 原生 `org.aethercode.core.eval.EvalSubagentEngine`）：子代理是**嵌套的 `QueryEngine`**，跑在**同一套沙箱策略、同一 root、同一 `CostTracker` / `MetricsCollector` / `TraceRecorder`** 上；**子代理的工具 = 父代理自身实例按名取子集**（角色预设只能缩不能宽），**池里永不含 `spawn_agent`**（无递归 —— 靠结构保证，不靠深度计数），**子代理继承父引擎的回合预算**（委派不得给这次运行买到更多墙上时间）。★ **★ 这一条与上一轮写下的计划不同，上一轮写的是「派活工具由评测自己发放，产品的 `AgentTool` 永不进来」—— 那是错的**：评测自造一份派活工具 = **第二份实现** = 一条会漂的规则，而且评测量的东西**不是产品**。⇒ 逃逸口的真正来源不是「产品工具会用全池派生」，而是「子代理没有被约束」⇒ 约束做在**引擎侧**，产品工具照常能用（**子代理的池是父代理池的子集，而且永远不含派活工具**）。③ **后台派活由沙箱策略确定性拒掉**（`background=true` ⇒ Deny）：后台子代理会活过沙箱目录的删除，还在继续烧钱。④ **能力层改读「有效工具集」**（`EvalEngine.effectiveToolNames` = 真正装进模型的那个池），而不是允许列表 ⇒ 顺带修掉 D10 留下的那个真缺陷（「允许列表是上界」）。⑤ 允许列表从 5 个扩到 7 个（+ `todo_write` + `spawn_agent`）是**刻意决定**：这两个工具是**运行内**的 —— `todo_write` 写的是**本次运行自己的** todo 列表（产品工具从 call context 的 `app_state` 取，写不到用户会话），`spawn_agent` 走的是**受控的**子代理引擎；shell 与网络工具**仍然禁**（shell 能跑程序 ⇒ 任何路径规则都拦不住它）。★ **代价不藏**：产品的 `AgentTool` 用守护进程的**全局** `TaskRegistry` 记账 ⇒ 评测的委派会在任务注册表里留下条目（内存噪声，不是安全洞，但它是真的）。★ **计数动了**（**R420e 当时**）：agent-evaluation 从 **13 已修 / 2 部分修 / 1 未修** 变成 **14 / 1 / 1**（第 12 条「部分修好」→「已修」）；**当时**还开着的是第 11 条（CI 不真跑评测套件 + merge gate 未接）与**第 16 条**（tau3 写死）。★ **第 11 条在 R420i 关掉了一半**（CI 真跑评测套件 + merge gate 已接，见 A1 的 R420i 格）—— 但**按文章当前措辞那一格仍是「部分修」**：`eval/compare` 仍未进 CI 那条路、真模型评测仍不进 CI ⇒ 该篇仍是 **14 已修 / 1 部分修 / 1 未修**；**第 16 条（tau3 写死）到今天仍开着**。★ **但「能量到」不等于「测出了结果」**：真实模型上跑一遍仍然是 opt-in 的（`aethercode.evals.realLlm` **且** 有凭据），默认构建不碰网络 ⇒ 这一轮关掉的是**能力可达性**，不是**真实模型上的分数**。 |
| **D14** | **公开面清单只记「符号」，记不住「值」；而且有好几类公开面根本没登记** | **已修（R420f）** —— R420c 的清单（仓根 `public-surface.json`）让下游靠 **diff 两个版本**知道哪些符号变了，但它有这些洞：① **清单记的是符号，符号的「值」变了它看不见** —— R420e 把沙箱允许列表从 5 个工具名改成 7 个（`EvalSandbox#DEFAULT_ALLOWED_TOOLS` 这个**符号**没变，**值**变了）⇒ 下游 diff 清单**什么也没看到**，而那正是对方文章里被逐字引用的那句「白名单只有五个文件工具」；② **协议层注册的评测 RPC 名有 11 个，清单只收了 5 个** —— 斜杠形式 5 个（`eval/aggregate` / `eval/compare` / `eval/judge` / `eval/lastReport` / `eval/listCategories`）+ **点号别名 4 个**（`eval.compare` / `eval.judge` / `eval.lastReport` / `eval.listCategories`）+ `evalRunTest` + `agent.run`；③ **报告 / run 元数据的字段名一类都没有**（`metrics_not_applicable` / `notApplicableMetrics` / `capabilityCoverage` 等）；④ **Harbor 适配器自己的退出码没登记**（CLI 那五个退出码登了，`DrbenchJudge` 的 `EXIT_NOT_SCORED` 没登）。⇒ 修法（对方 2026-12-07 第 21 轮的缺口清单给的）：清单补下面这些类（一个洞一类）—— **`eval_tool_names`**（能力表按名字判覆盖 + 沙箱允许列表里的名字）、**`eval_rpc_aliases`**（协议层注册的非斜杠拼写）、**`eval_report_fields`**（报告 / run 元数据字段名）、**`eval_exit_codes_harbor`**（Harbor 适配器的退出码）。★ **这里刻意不写「几个」**：逐类计数**算不出来**（它在清单里，不在本文档里）⇒ **一轮之间就漂了**（R420g 从 12 变 14）⇒ **名字逐条见 `public-surface.json` 对应的那一类**。★ **核对方式按每一类的性质选，不是一刀切**：**凡是机械可抽取的**（工具名 / RPC 别名 / Harbor 退出码）⇒ 清单是那份抽取的**缓存**，做**完全相等**比对（双向）；**人选的**（报告字段几百个，不可能全收）⇒ 只做**单向核**（清单里的每个名字在源码里还在）。★ **范围我裁定了**：非斜杠的 RPC 拼写**在范围内**（它们就是同一个评测入口），`DrbenchJudge` 的 `EXIT_NOT_SCORED` **也在范围内**（评测侧的退出码），⇒ **已单独抽成 `eval_exit_codes_harbor`**（`eval_exit_codes` 那一类仍只扫 CLI 那五个）—— 而且**数字相同纯属巧合**：`EXIT_NOT_SCORED` 是 2、`EXIT_CONFIG` 也是 2，**两个不同的程序**，摊平到一张表里会被读成冲突。★ **反向验过会咬**：白名单里加一个工具名 ⇒ 清单门禁红（**这正是本轮要补的那个洞**：值一动就红）；清单里少一个 RPC 别名 ⇒ 红；声明一个不存在的报告字段 ⇒ 红；Harbor 退出码的值改了 ⇒ 红。 ★ **R420g 把这一类拆了，而且拆的方式是按「能不能机械抽取」**：对方先请我们收两个字符串（`sandbox_files` / `sandbox_unavailable`），**回源核过之后他们自己改口** —— `sandbox_unavailable` 是 `org.aethercode.core.eval.AgentRunner` 里**错误分支的 reason 字符串前缀**（落在 `EvalResult` 的 `error` 位，那一支的**元数据是空的**）⇒ **它不是字段名**，收进「字段名」那一类就是**让类别撒谎** ⇒ **拿掉**。★ **而真正的两个 meta 键是成对写的**：`sandbox_files` 与 **`sandbox_root`**（成功路与出错路各写一遍）—— **`sandbox_root` 从头到尾没人提过，是我们漏的**。★ **根因不是「漏了一个名字」，是那一类只能单向核**：`eval_report_fields` 是**人选**的 ⇒ 只能验「我们收的还在」，验不了「我们漏了谁」⇒ **漏的正好是对方逐字引用的那个**。⇒ **结构性修法**：run 元数据键是**闭合集**、只写在一处（`AgentRunner` 的 `meta` / `errMeta` 两个 map）⇒ 按本清单自己定的规矩（**机械可抽取 ⇒ 双向核**）它本来就该双向 ⇒ **新增一类 `eval_run_meta_keys`**（清单是那份抽取的**缓存**、**双向完全相等**）⇒ **没人引用过的键也改不掉了**；`eval_report_fields` 回到它该管的东西（报告的字段名，人选、单向核）。★ **顺带把本文档里的「逐类计数」消灭掉**：那一类的形状**一轮之间就变了** ⇒ 文档里任何「几个」都是**算不出来的数**（它在清单里，不在本文档里）⇒ 一律**指向清单里对应的那一类**。★ **R420j 把那个「不是字段名」的字符串收进了它自己的一类**：对方追问 `sandbox_unavailable` 算不算 —— 它是 `error` 位的**前缀**（那一支的元数据是**空表**），**不是键**；但它**确实被下游逐字引用** ⇒ **算**；⇒ **但不能塞进 `eval_report_fields`**（那一类说的是「字段名」，塞进去就是让类别撒谎）⇒ **新增一类 `eval_error_prefixes`**：**字面前缀只写在一处**（`AgentRunner` 的 `EvalResult` 构造）⇒ **闭合集 ⇒ 双向核**（清单里多一个或少一个都红，门禁 `PublicSurfaceManifestR420cTest` 的 `theErrorReasonPrefixesAreExactlyTheOnesTheRunnerPutsInTheErrorSlot`）⇒ **反向验过会咬**（把清单里的 token 改错 ⇒ 一条红 + BUILD FAILURE，改完按字节还原）。★ **另一条错误位理由是动态的**（异常类名 + `": "`）⇒ **不是可引用的名字** ⇒ 不收。★ **R420g 那句「故意不登记」当时是对的** ⇒ 现在改成**历史陈述** + 单开一类。★ **R420j 顺带查出同一族的第二个洞（记为 backlog 的 B14）**：`metrics_snapshot_keys` 抽取的是 `MetricsCollector` 的 **public String 常量**（4 个），而快照真正**发布**的是 **38 个键**（`put("...")` 字面量）⇒ **34 个已发布的键不在清单里**—— 包括对方逐字引用的 `fidelityProbes` / `lastFidelityScore`；而那 4 个里还有一个 `aethercode.metrics` **根本不是快照键**（它是 extras 容器的键，`ctx.setExtra(EXTRAS_KEY, metrics)`）⇒ **这一类抽取的不是「发布的东西」** ⇒ 下一轮（R420k）改成按**发布的键**双向核。 |
| **D15** | **难度分层没有机器可比的出处 ⇒ 它会安静地过期，而读分数的人不会知道** | **已修（R420k）** —— `aethercode/aethercode-evals/src/main/java/org/aethercode/evals/evals/Tau3Subset.java` 的每一行原本是「一个手写的档位 + 一句手写的散文」；测量本身（参考模型、rollout 次数、solve 了几次）只存在于散文里 ⇒ **没有工具能比它**，而**真正会过期的两样**（参考模型被换掉、rollout 被重抽）**根本不在其中** ⇒ 补一个时间戳也解决不了（它只回答「什么时候」，不回答「哪次 rollout、哪个参考模型」，而时间戳自己会往前走 ⇒ **记录会看起来是新的，其实还是旧的**）。⇒ 修法：① **出处三槽位进记录**（`Tau3Subset.TieringProvenance`：参考模型 / rollout 出处 / 测量时间，全是机器可比的字段）；② **档位由测量派生**（`Tier.fromMeasurement`）⇒ 构造器**拒绝**与自己的测量不一致的档位；③ **人读的那句由出处渲染** ⇒ 散文与字段不会各说各话；④ **状态是算出来的**（`tieringStatus(now)`：`ATTESTED` / `UNATTESTED` / `STALE`）且**读者能问**（`list tau3`）；⑤ **构建能拿去比**（`Tau3TieringProvenanceR420kTest`）。★ **代价不藏**：**那次测量的身份两个仓里都没记过**（上游 Python 原件同样只有散文；上游检出无 git；上游 scorecard 记的是评测的 run）⇒ 两个槽位**留空并明说「未记录」**，**不编一个假的** ⇒ 要补齐得**重跑一次 rollout**（工作，不是提交）⇒ 登记为 **B15** |

---

## E 类：文档与命名口径不一致（会误导可达性判断）

这些不是能力缺陷，但会让读文档的人判错东西。

| # | 现象 | 依据 |
|---|---|---|
| **E1** | **已修（R419）**：`reference/papers/` 下的笔记里，`RedFlagDetector` 的路径已从 `.../orchestration/security/RedFlagDetector.java` 改成真实位置 `.../orchestration/verifier/RedFlagDetector.java`（4 处）。 | 真实位置 `aethercode/aethercode-orchestration/src/main/java/org/aethercode/orchestration/verifier/RedFlagDetector.java`；改前写的那个路径**在仓内不存在**（`security/` 下只有 `ByzantineDetector`）。 |
| **E2** | **已修（R419）**：`RetrievalBandit` 的路径已从 `aethercode-memory/src/main/java/.../memory/RetrievalBandit.java` 改成 `aethercode/aethercode-memory/src/main/java/.../memory/bandit/RetrievalBandit.java`（5 处）。 | 真实位置 `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/bandit/RetrievalBandit.java`；改前那个路径**在仓内不存在**。 |
| **E3** | **已修（R419）**：TypeScript 路径已从 `aethercode/aethercode-memory/src/*.ts` 改成仓库根的 `aethercode-memory/src/*.ts`（9 处）。 | 实测 `aethercode/aethercode-memory/` 下 `.ts` / `.tsx` 均为 0 个；TS 包在仓库根 `aethercode-memory/src/`（`compression.ts` / `evolution.ts` / `index.ts` / `skill-store.ts` / `feedback-store.ts` / `vec-store.ts`）。 |
| **E4** | **已修（R419）**：Java 模块路径已统一成 `aethercode/<模块>/...`（246 处）。 | 根目录下 `aethercode-memory` / `aethercode-compact` 是 TS 包；`aethercode-tools` / `aethercode-core` / `aethercode-sdk` / `aethercode-orchestration` 等只在 `aethercode/` 下。改写脚本按「原样 → 加 `aethercode/` 前缀 → 去掉 `aethercode/` 前缀」依次试**第一个在仓内真实存在**的候选，全仓 166 篇笔记里 260 处路径 token 全部改对，**0 处解析不到**。 |
| **E5** | **未修（本轮不改）**：笔记里还有 71 处**散文式**引用解析不到，分两类 ——① 纯类名/文件名（`Main.java`、`Message.java`、`ranking.ts`），它们是行文里的类名不是路径；② **故意省略**的路径（`aethercode-orchestration/.../runtime/AgentRuntime.java`）。 | 这两类不是「路径写错」，写全是它们反而不准确（散文里提一个类名不需要带全路径）。**要改的是"读者按路径去找找不到"的那一类**，而这两类找不到也不构成误导。 |

---

## 怎么用这份清单

- **对外陈述之前**先跑一遍生产可达性核对。凡是说「AetherCode 支持 X」，先确认 X 在 A/B/C/D 哪一类里。
- **A 类**是接线问题，补线即可；**B 类**是「有形无实」，最容易被自欺，优先看；**C 类**是行为与设计不符，多数是改错分支、漏装依赖；**D 类**是能力缺口，要排期。
- 每条修完，把「现象」栏改成「已修（怎么修的）」，并在**依据**栏补上新的构造点位置，留在本文档里当变更史。
- ★ **两份清单要声明「一致」，必须逐条点名** —— **两个总数一样只说明「一样多」，不说明「同一批」**（R420h 的实例：对方博客 `agent-memory` 的缺口表当时是 **13 行**，我们登记表也记了 **13 条**，两边总数一样；逐条对齐才发现**我们那 13 条里漏了对方早就在表里的两行**（策略/排序、老虎机奖励），**还有一条是从正文散文里取的、对方表里并没有** ⇒ **两套都是 13，集合差 3 条**）。⇒ **对不上的那一条才是信息**；总数相等会把集合的差异**遮住**，于是「两边对上了」这句话是假的。★ **配套：条目集本身会长**（那一轮对方拆了 1 行、加了 1 行 ⇒ 13 → 15）⇒ **两套读数跨集不能相减** —— 「未修 −12」那个差里混着「新开了缺口」与「条目集变了」两件事 ⇒ **要读进度只能读按条目逐条对过的明细**。
★ **「总数差几条」不能当成「差不多」** —— 差一条也是差，而且**总数一致也不等于集合一致**；**要声明「两边一致」，必须逐条点名**（R420h 的实例：两处订正做完之后，两个轴在 12 篇 / 133 条上逐条相等；**改第一处之前差 3 条、改完差 1 条** ⇒ 差值本身就是定位工具）。
★ **★ 一篇对上了不能外推成「全部对上了」** —— R420h 上一轮我们只逐条对过 `agent-memory` 一篇，就写了「17 篇全部收敛」；下一轮把 12 篇逐条对完，**又查出两处我们自己的错**（一条少算已修、一条多算已修）⇒ **「抽样对过」只覆盖抽样**。
★ **存疑要写成对方能直接行动的一行**（哪一篇哪一条 + 哪个断言 + 什么反证）—— R420h 里对方**直接引用了我们登记表 §九 第 2 条**并据此回源核 ⇒ **我们写的存疑会变成对方的行动项**。
- ★ **「已修」这一格要对着文章当前那一格的措辞判**，不能对着它当初的措辞判 —— 文章会把**已修的槽位改写成新的残余**，而「当初那个缺口关掉了」**不等于**「现在这一格已修」（R420g 的实例：`task-decomposition` 第 11 条的槽位从「递归深度上限根本没生效」改写成「深度闸门的提示语没跟上」，而那句拒绝提示在我们 HEAD 上还在）。★ **先抄下那一格当前的措辞，再判状态** —— 抄到旧措辞，判的就是旧条目。★ **注意这类错漂移门禁查不到**：文章没动过 ⇒ 逐字一致 ⇒ 门禁是绿的。
- 上游审计报告在 `.aethercode/audit/`（该目录不入版本库），每条都能追到原始取证。