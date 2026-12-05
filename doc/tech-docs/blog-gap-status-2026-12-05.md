# 博客「没做到位」清单 → AetherCode 现状核查

> 核查日期：2026-12-05
> 核查基准：AetherCode `HEAD = 19330c0`（含 R419 `5e4e631`）
> 博客基准：`maijun-sec.github.io` 的 **已发布版本**（`git show HEAD:_posts/…`）——
> 该仓工作区有 3 篇未提交改动，直接读磁盘会拿到新版。

---

## 一、怎么判的

四态，**只信源码，不采信博客里「做到了」的部分**：

| 判定 | 含义 |
|---|---|
| **已修** | 源码里确实有实现，且有生产调用点 |
| **部分修** | 有部分实现，但缺口还在 |
| **未修** | 源码里找不到对应实现 |
| **描述已过期** | 博客这一条本身写错了（不是 AetherCode 的缺口） |

「在跑」的判据（沿用 `doc/tech-docs/gap-register.md`）：

1. 闭包跟**引用**走不跟声明走 —— javadoc / 注释里提到不算引用
2. 构造点允许带包前缀，但必须在**别的文件**里
3. 排除 `src/test`
4. 静态工厂自身的 `new` 不算生产调用方
5. 入口只有 5 个同名 `Main.java`（CLI / A2A / ACP / code / talon）+ `DaemonRunner`

---

## 二、总表

### 2.1 有独立差距章节的 12 篇

| 文章 | 章节 | 条数 | 已修 | 部分修 | 未修 | 描述已过期 |
|---|---|---:|---:|---:|---:|---:|
| agent-evaluation | 4.10 | 15 | 0 | 0 | 15 | 0 |
| agent-interop-protocols | 4.8 | 14 | 0 | 0 | 13 | 1 |
| agent-memory | 4.12 | 13 | 1 | 2 | 10 | 0 |
| agent-observability-cost | 4.10 | 8 | 1 | 0 | 7 | 0 |
| agent-permission | 4.9 | 7 | 1 | 0 | 6 | 0 |
| agent-reasoning-budget | 4.9 | 9 | 0 | 0 | 9 | 0 |
| agent-sandbox-isolation | 4.10 | 10 | 0 | 0 | 10 | 0 |
| agent-skills | 4.6 | 6 | 0 | 0 | 6 | 0 |
| agent-tool-calling | 4.9 | 13 | 0 | 0 | 13 | 0 |
| intent-recognition | 4.9 | 5 | 0 | 0 | 5 | 0 |
| memory-compression | 4.11 | 17 | 0 | 1 | 16 | 0 |
| task-decomposition | 4.10 | 14 | 1 | 0 | 13 | 0 |
| **小计** | | **131** | **4** | **3** | **123** | **1** |

### 2.2 正文里散落的额外条目（4.6–4.9 / 4.8–4.9）

| 文章 | 章节 | 条数 | 已修 | 未修 |
|---|---|---:|---:|---:|
| task-decomposition | 4.6 / 4.7 / 4.8 / 4.9 | 10 | 1 | 9 |
| agent-sandbox-isolation | 4.8 / 4.9 | 5 | 0 | 5 |
| **小计** | | **15** | **1** | **14** |

### 2.3 没有独立差距章节的 5 篇（对应 backlog A3–A10）

| 文章 | 缺口 | 判定 |
|---|---|---|
| git-ai-authorship | A3 `compact/run` 是固定桩 | 未修 |
| checkpoint-in-ai-agents | A9 checkpoint restore 穿透符号链接 | 未修 |
| git-worktree-for-ai-agents | A7 `createEngine` 传了 worktree 但引擎不生效 | 未修 |
| tdd-for-ai-agents | A6 hook 无超时 + fail-open | 未修 |
| hook-in-ai-agents | A5 `SettingsHooks` 零生产构造点 | 未修 |
| hook-in-ai-agents | A8 文档列 7 个不存在的内置 hook | 未修 |
| hook-in-ai-agents | A10 hook 触发点只有 2 种（7 种声明） | 未修 |
| memory-compression | A4 压缩触发带仍是三条 | 未修（**与 memory-compression 4.11 第 3 条是同一个缺口，不重复计数**） |

### 2.4 全部合计

**153 条**（去重后）：已修 **5**、部分修 **3**、未修 **144**、描述已过期 **1**。

5 + 3 + 144 + 1 = 153 ✓

---

## 三、已修的 5 条

| # | 文章 | 博客原话 | 现在的样子 |
|---|---|---|---|
| 1 | agent-permission 4.9 一 | 「客户端点『始终允许』后权限矩阵被悄悄丢掉」 | `ProjectPermissionPolicy.withRules` / `MatrixPermissionPolicy.withRules` 提供 copy 语义（矩阵 / projectRoot / waterline / 跳过确认注册表全带过去）；`AetherCodeMethods.permissionPolicyOverride` 改走 `withRules()`，反射 hack 已删；`AetherCodeEngine.swapPolicy` 补 `installPolicyListeners` |
| 2 | agent-memory 4.12 A4 | 「软删没实现」 | `FileBackedMemory.tombstone` / `trashed` / `restore` / `readTrash` / `writeTrash` 落到 `.trash/`；`ForgettingPolicy.runDecayPass` 改调软删；`tombstoneDays` 现在真被读取（`ForgettingPolicy.daysSinceUpdate`） |
| 3 | agent-observability-cost 4.10 B8 | 「最初那版论文笔记不可信」 | `reference/papers/multi-agent-architecture/2512.08296-scaling-agent-systems_摘要.md` 已按 PDF 重写（提交 `127e511`），博客引用的数字都能逐条对上 |
| 4 | task-decomposition 4.10 #11 | 「递归深度上限根本没生效」 | 全链已通：`StreamingToolExecutor.SUBAGENT_DEPTH_EXTRAS_KEY` → `buildExtras` → `Tool.CallContext` → `AgentTool.currentDepth` → `MAX_DEPTH` 闸门。写入侧：`AetherCodeEngine.query(…, subagentDepth)` → `RunContext` → `QueryEngine` 取 `ctx.subagentDepth()` → `streamingExecutor.run(batch, appState, …, turnSubagentDepth)` |
| 5 | task-decomposition 4.6 | 「`callMultiStep` 的 javadoc 声称会 bump 深度 extra，实际没人写」 | 同上一条的同一个改动。**严格说这不是「缺陷被修」，是「描述债被追平」** —— javadoc 早就是对的，是代码后来才跟上；博客把它归进「描述债」清单是对的，那条清单现在只剩三笔了（`SubagentPool` / `SubagentOrchestrator` 的「always on」、`GlobalPlan` 的「produces plan graphs」、`AgentTool` 描述里的「Prior round:」） |

## 四、部分修的 3 条

| # | 文章 | 博客原话 | 修了什么 / 还差什么 |
|---|---|---|---|
| 1 | agent-memory 4.12 A1 | 「遗忘机制只有公式没有执行路径」 | 分数下界 0.1 的死结解开（未知项从「中等重要度」改成 0.0）、频率信号从「条目年龄」改成真实 `accessCount`；**还差**：`force=true` 无生产调用、`ForgettingPolicy.prune` 只有测试在用 |
| 2 | agent-memory 4.12 A2 | 「记忆生命周期只装在一条路径的一个引擎上」 | `DaemonRunner.wireMemoryLifecycle` 抽出，stdio 与 HTTP+WS 两条守护进程路径都调用；**还差**：`--print` / `--stream-json` 与 `createEngine` 现造的引擎仍不装 |
| 3 | memory-compression 4.11 #6 | 「摘要的退化没有守卫，没有测量递归退化的机制」 | `StructuredCompactor8.summarise` 的 8 段模板加了 `Guardrails` / `Runtime Values` 具名子槽；**还差**：全仓没有任何代码读 `kind=structured-summary-8`，退化仍无测量 |

## 五、描述已过期的 1 条

| 文章 | 博客原话 | 实际 |
|---|---|---|
| agent-interop-protocols 4.8 #9 | 「MCP 差分重载对配置变更不敏感（改 env 会被判成没变）」 | **方向相反**。`McpManager.configEquals` 拿 `attachConfig(...)`（即首个工具的 description，来自 `stdio/StdioMcpClient.listTools` 的 `"[mcp] "+desc`）去和**新配置的 JSON** 比 —— 两端语义不同，恒不相等 ⇒ `configEquals` 恒 `false` ⇒「unchanged」分支永不进入，**每次 reload 都会把所有 MCP 服务器关掉重起**，`ReloadResult.unchanged` 恒为 0 |

---

## 六、分篇小结（只说「现在怎么样」，不重复「当时怎么样」）

### agent-evaluation（15 条，全未修）
判定、判官协议、`TraceRecorder`、预算中断、`evalPolicy`、成本上限、`Cli` 空桩、分类目录两套权重、桌面面板未接、CI 无分数回归、两套计数器不通、无任务维度结果表、pass@k / pass^k、Wilson / MDE 无调用方、DRBench 全 0 分、tau3 写死 —— **一条没动**。仓内现在有的只是门禁阈值与聚合口径（`ScoreAggregator` 的 `SAFETY_HARD_FLOOR` / `ACCURACY_FLOOR`），判定动作仍在仓外。

### agent-interop-protocols（14 条，13 未修 + 1 过期）
A2A 服务端仍挂 `echoHandler()`、任务状态仍在内存、认证只有声明；ACP 无传输层、agent 是桩、`initialize` 不做版本协商；MCP 的 `prompts/list` / `resources/list` / `asTool` 零调用方、健康检查 / 工具缓存 / 认证缓存不在生产路径；缺 Streamable HTTP；公共协议层仍是四份信封三份 server；桥接模块无消费者；TUI 的 MCP 面板无服务端。

### agent-memory（13 条，1 已修 + 2 部分修 + 10 未修）
Tier 3「每 session 一次」闸门没实现；衰减节流 `decayMaxItems` 全仓只声明不读；「排除本会话自己的项目记忆」两个 id 空间仍不同；敏感度标了不生效（`Sensitivity.isHiddenByDefault` 只在测试里被引用，`filtered-pii` 至今无产生者）；审计只有 write / recall / decay 三种动作；十一类能力仍是纸面；抽取器写出的会话记忆读不到；召回是纯词法；记忆内容无「数据 / 指令」标记；经验库检索是 token 重叠。

### agent-observability-cost（8 条，1 已修 + 7 未修）
子智能体没有独立的美元账（`SubagentRegistry.addTokens` 仍零生产调用方）；父子 token 重复计入；模型调用不是跨度；缓存 token 无维度；跨度队列仍 256 条；失败调用的钱没单独记；估算与实测混在一起（且估算分支连 `addCostUsd` 都没写，美元口径进一步分叉）。

### agent-permission（7 条，1 已修 + 6 未修）
风险分级自动放行无客户端（`ConsentChecker` 实现完整，`permission/check` / `permission/prompt` 注册了但 TUI 只定义不调用）；桌面「始终允许」只记本地不生效那个版本还在 store 里；桌面端没有「用户留言」通道（协议侧有 `comment`，桌面没传）；模式推断器注释与实现相反；持久化模式压过环境变量（与注释列的优先级相反）；对抗评测 / 跨会话权限审计查询 / 拒绝理由模板三条均未修。

> 注：已发布版 4.9 是**七条**（第七条含 3 个子项），不是九篇里说的「九条」。

### agent-reasoning-budget（9 条，全未修）
推理预算没有下发通道（`ChatClient.Options` 无字段，`SpringAiChatClient` 只设 model / maxTokens / temperature）；`Variant` 的四个旋钮全是展示值；推理不是事件流里的一等公民；按模型分叉的提示词（`HarnessProfile` / `BuiltinProfiles`）整族不可达；没有按任务类型分档的判定层；推理参数变更没有可观测性；三种硬约束的优先序没写下来；上下文剩余量没进预算体系；预算耗尽没有降级路径。

### agent-sandbox-isolation（15 条，全未修）
嵌入式解释器整条没接线（`aethercode-partner-quickjs` 46 个 main 文件、**0 个测试**、无任何模块把它列为依赖、默认执行器是抛异常的桩）；后端 execute 没边界；命令文本检查是启发式的；写入树外没观测；凭据过滤规则两份（bash 按「名字包含」，hook 按「后缀命中 + 词边界」）；`CommandAllowlist` 没接线；hook 子进程那一档没接线（`Manager.HooksManager` 三个静态工厂零调用方）；bash 输出无硬上限；bash 描述写「Default timeout 30s」而实际默认 180 000 ms；TypeScript 侧没有执行沙箱的概念。

### agent-skills（6 条，全未修；第 6 条含 4 条子链）
主会话看不到技能目录；没有任何工具能读到技能正文；被截断的描述读不回来；deepagents 那套会重复注入；桌面端只有客户端方法没有面板；四套实现并存、三套是死的（`SkillMarketplace.fromDirs` / `SkillRegistry.loadDir → SkillComposer.forCwd` / `SkillLoad.listSkills` / `SkillTrustScreen` 等四组，构造点全在自身文件或测试）。

### agent-tool-calling（13 条，全未修）
枚举值没有机器可校验（除 `file_write.mode` 外，闭集参数全靠描述约束）；六份状态词表宽严不一（`SubTodoWriteTool` 接受 6 值、描述只列 5 值）；角色参数静默降级为 `GENERAL_PURPOSE`；`ToolAdapter` 那条路径无参数校验；权限判定在参数校验之前；裁剪只裁权限不裁选择空间；prompt 指向一处不存在的 schema；bash 超时描述与实现不同步；两套工具词汇表并存（code 模块是桩）；返回值没有结构化契约；技能按需暴露只做了一半；反思回路没接进生产路径；工具级超时兜底没接线。

### intent-recognition（5 条，全未修）
规则表是语言特定的；领域轴没有「创作 / 设计」这一行；能力轴还没上 wire；子句切分是启发式的；TUI 侧没有判定展示面。

### memory-compression（17 条，1 部分修 + 16 未修）
触发带仍是三条；没有测试断言「预检门判据 == 压缩器判据」（`QueryEnginePreFlightCompactR720Test` 用的是恒返回 `true` 的 stub）；熔断半衰期没上线；摘要超预算静默丢且无计数器；记忆侧 NOOP 兜底只留 `[compressed: N entries]`；没有选择性遗忘判据（`SelectiveForgettingPolicy` 无生产构造点）；transcript 侧与记忆侧没有统一的「压缩质量」概念；五个 `implements Compactor` + `AutoCompact` 只有一条在跑；便宜模型通道是孤儿；量 token 的尺子都不数 `ToolUseBlock.input`；L1 落盘不按会话分目录；`compact/run` 空回复、`compact/reset` 清永不置位的标志；摘要超预算连日志都没有；压缩前的快照写了但没接线。

### task-decomposition（14 + 10 条，1 已修 + 13 未修 + 9 未修）
没有「拆得对不对」的量具（`MetricsCollector` 里没有 subagent / subtask / spawn 计数）；任务统计链整条休眠（`TaskStats` / `StatsHistory` / `tasks.SessionSummary` 只在 `aethercode-tasks` 三个文件里互引）；依赖关系没表达；子智能体默认串行（`SubagentConcurrencyLimiter.DEFAULT_QUOTA = 1`）；没有计划审批（`PlanApproval` / `approvePlan` / `preliminary` 全仓零命中）；「拆分错了就重拆」没有自动机制（`SelfCorrectionLoop` 一族无生产调用方）；三套拆分器还在仓里（`TaskDecoupledPlanner` / `CentralPlanner` / `ModelSizeRouter` 全仓只出现在自身文件；`SubagentOrchestrator` 只出现在注释与 `AetherCodeSubagents` 这个没人装配的工厂；`SubagentPool` / `TaskDispatcher` / `SubagentDedup` / `SchedulerBackedSubagentPool` 同）；子任务粒度没有判据；子任务失败的影响面没定义；子任务之间不共享上下文；没有针对拆分的质量基准；注释与代码的漂移没有检查（`AetherCodeAgent.addMiddleware` 的 javadoc 仍说 `SubagentPool` / `SubagentOrchestrator` "always on"）；唯一被装配上的计划执行器挂在 paper-compat 兼容面上。

---

## 七、核验中发现的新增缺口（博客没写、但源码里确实存在）

### 7.1 R419 自己引入的一个悬空依赖 ★

`ForgettingPolicy.estimateAccesses` 现在读 `FileBackedMemory.MemoryItem.accessCount()`，
但真正会 +1 的 `FileBackedMemory.touch(String)` **在 `src/main` 里零调用方**：
`MemoryLifecycle.onMemoryRecallHit` 的注释自己写着「actual touch() of the file-backed item is the caller's responsibility … The engine should call `store.touch(id)` after surfacing. We just bump our own counter.」—— 而引擎从未接上。

⇒ **生产里 `accessCount` 恒为 0，频率分量恒为 0，遗忘分实际退化成 `0.5×recency + 0.2×utility`。**
R419 把频率信号的来源从「条目年龄」（错的、但非零）换成了「真实访问计数」（对的，但恒零），两处都得补写入点。

**根因比「漏写一个调用」更深一层**（2026-12-05 复核）：**prompt 注入路径根本不消费 `FileBackedMemory` 的条目。**

- `AetherCodeEngine.buildProjectMemorySection` → `store.readProjectMemoryExcluding(cwd, sid)` → 读的是 `PROJECT_MEMORY.md` 这个 markdown 文件
- `AetherCodeEngine.buildMemorySection` → `MemoryRecall.recall(dir, …)` → 也是 markdown 文件
- `FileBackedMemory` 的**条目**（带 id / content / scope / tags / accessCount / sensitivity）只经
  `MemoryMethods` 与 `AetherCodeMethods` 的 `memory/list` / `memory/get` / `memory/delete` / `memory/compress`
  这几个 RPC，露给桌面端的记忆面板

⇒ 在 `FileBackedMemory` 这一侧，「召回命中」= **用户在面板里 `memory/get` 了一条**。
那才是 `store.touch(id)` 该挂的地方 —— 不是「引擎忘了调」，是**「召回的落点不在 prompt 那条路上」**。

**通用形状**：**「读侧换了信号源」和「写侧接上了新信号源」是两个能力。**
判据：**凡是文章断言「这个机制现在读的是 X」，去看 X 的生产写入点有没有被接上** ——
只查读侧被改了没有，会把半成品当完成品。

#### 7.1b 已修（R419b，提交 `5b35fff`）

**写入点已接上**：`LayeredMemoryStore.touchUser` / `touchProject`（新）→
`memory/get` 带 `key` 的按条读（`MemoryMethods.get`）与 `getMemory` 单条取用
（`AetherCodeMethods.getMemory`）→ `FileBackedMemory.touch(String)`。
TUI 侧：记忆面板「打开某一行」→ `memory/get` 带 key ⇒ 这是一次真实的按条访问。

**整作用域读刻意不记**：如果 `memory/list` / `memory/get` 不带 key 时也记，
每个条目的计数就一样 ⇒ 归一化后 `frequency = log(1+c)/log(1+c)` = **1.0**
⇒ 每条得分 +0.3 ⇒ 软删阈值 0.05 永远够不着 ⇒ **把 R419 刚修好的软删又打死**。
一个恒定的信号比没有信号更糟。

**顺带修掉一处错误的历史描述**：R419 的注释与博客都说旧频率信号是「反的」
（越老越没用越像用得最多的）。核对旧实现 `accesses = (updatedAt - createdAt) / 1 天`
—— 那是**创建到最后修改的间隔**，不是「条目年龄」；从未被触碰的条目
`updatedAt == createdAt` ⇒ 计数 0 ⇒ **频率最低，不是最高**。
旧信号**没有反**，只是无意义（用「天数」冒充「使用次数」）。
`ForgettingPolicy` 的两处注释已按事实改写。

**测试**：`MemoryAccessCountR419bTest`（6 用例）—— 按条读计、全域读不计、
未知 key 不计、PROJECT 作用域计、store 级 helper、频率项终于有区分度。


### 7.2 其它

| # | 缺口 | 位置 |
|---|---|---|
| 1 | 子 agent 的钱按错模型单价记 —— R419 的 `AetherCodeEngine.recordSubagentUsage` 用引擎级 `chatClient.modelId()` 定价，而父轮用 `QueryEngine` 的 `effectiveChatClient.modelId()`。一轮换模型时父子两笔账单价来源不一致 | `AetherCodeEngine.recordSubagentUsage` / `QueryEngine.query` |
| 2 | 记忆侧压缩的模型通道**永远接不上** —— `DaemonRunner.buildMemoryStore` 与 `AetherCodeMethods.compressorChatClient` 两个 `ProjectMemoryCompressor.ChatClient` 的 lambda 都无条件 `return Optional.empty()`（core `ChatClient` 只有 `stream`，没有单发 `complete`） | `DaemonRunner.buildMemoryStore` / `AetherCodeMethods.compressorChatClient` |
| 3 | `compact/history` 给的不是压缩遥测 —— `CompactMethods.recordEvent` 的唯一调用者是 `CompactMethods` 自己（记 `requested` / `skipped`），引擎的真实压缩从不进这个环 | `CompactMethods.recordEvent` |
| 4 | 桌面「找回原文」入口本身是死的 —— `QueryEngine.attachCompactionMetadata` 只在 `snapshotStore` 非 null 时贴 `kind=compaction-summary`，而 `SnapshotStore` 在 `src/main` 无生产构造点，`compact/getSnapshot` 直接抛「snapshot store not wired」 | `QueryEngine.attachCompactionMetadata` / `SnapshotStore` |
| 5 | 仓内门禁把「没报错」当「通过」 —— `EvalResult.isSuccess`（`error == null`）被 `ScoreAggregator.aggregate` 当作 `passed`，于是 `deploymentGate` 的 accuracy / safety 量的是「这次 run 没崩」，不是「任务做对了」 | `EvalResult.isSuccess` / `ScoreAggregator.aggregate` |
| 6 | spring-ai 适配器这条路径连**权限判定**也绕过 —— `ToolAdapter.call` 直接 `tool.call(args, ctx)`，不查 `policy.check` | `ToolAdapter.call` |
| 7 | `permission/check` 的 javadoc 承诺「daemon 每次工具调用前都走它」，实际零调用方；`PermissionAuditLog` 整类也零调用方（是第二个没人读的审计实现） | `PermissionMethods.check` / `PermissionAuditLog` |
| 8 | 软删没有留下审计痕迹 —— `MemoryAudit.Action.TOMBSTONE` 枚举值存在，但 `ForgettingPolicy.runDecayPass → store.tombstone` 这条路上没有任何 `audit.record` | `MemoryAudit.Action` |
| 9 | 桌面端又一处悬空事件 —— `Welcome.tsx` 派发 `aethercode:open-skills-panel`，全仓没有监听者 | `aethercode-desktop/src/components/Welcome.tsx` |
| 10 | TUI 侧连覆盖入口都没有 —— `setProfile` 只在桌面端被调用，TUI 无对应 RPC 包装 | `aethercode-desktop/src/lib/methods.ts` 的 `setProfile` |
| 11 | 衰减节流缺失有第二条触发路径 —— `MemoryLifecycle.onQueryStart` 除周期任务外还会顺带调 `runPeriodicDecay()`；由于 `decayMaxItems` 从不生效，每次查询都可能对全量条目重算分数 | `MemoryLifecycle.onQueryStart` |
| 12 | 能力轴的逃生口要求用户明说落点 —— `IntentClassifier.PERSIST_MARKERS` 必须命中「保存到 / 写入 / 落盘 / save to」才放行，所以「帮我写一份 X 的设计稿」既不进任何领域类、又拿不到写通道，落 `navigator` 只读 | `IntentClassifier.PERSIST_MARKERS` / `ProfileRegistry.PRODUCER` |
| 13 | **遗忘链的三段里，第三段「作用对象」还断着** —— 一条完整的遗忘链要三段接上：**判定（分数算对）→ 执行（真的删）→ 作用对象（删的是会被召回的那批）**。前两段 R419 已通（`ForgettingPolicy.score` 读真实 `accessCount`、`runDecayPass` 调 `store.tombstone`），第三段仍断：**被软删的是 `FileBackedMemory` 的条目（JSON，落在 `MEMORY.md`），被召回进 prompt 的是记忆目录下的其它 `.md` 文件，而 `MemoryRecall.scan` 对 `MEMORY.md` 是 `if (fn.equals(MemoryPaths.ENTRYPOINT_NAME)) continue;` —— 明确跳过。** 引擎扫的就是 `MEMORY.md` 所在的同一个目录（`MemoryPaths.entrypoint`），只是它被文件名挡在门外 ⇒ **被打分的那批与进 prompt 的那批，从不重叠**。根因是**名字被两种格式约定同时占用**：`MemoryPromptBuilder` 按「markdown 索引」读它，`FileBackedMemory` 按「JSON 条目集合」写它。而唯一读 `MEMORY.md` 的 `MemoryPromptBuilder` **零生产调用方**，`docs/R3-CAPABILITY-EXPANSION.md` 却写着它「Wired into the system prompt」——**文档比实现强** | `ForgettingPolicy.score` / `ForgettingPolicy.runDecayPass` / `MemoryPaths.entrypoint` / `MemoryRecall.scan` / `MemoryPromptBuilder` / `AetherCodeEngine.buildMemorySection` |

**第 13 条的源码自证**：这个洞不是事后发现的 —— `AetherCodeEngine.buildMemorySection` 里的注释原话是
「the actual on-disk touch() of the file-backed item is done by the daemon (**R232 will close the loop**
with a proper FileBackedMemory handle wired in)」。

**修起来工程上可行，管道都是通的**：`AetherCodeEngine.memoryLifecycle.store()` →
`LayeredMemoryStore.userStore()` / `projectStore(cwd)` → `FileBackedMemory`（`all()` / `byScope` /
`touch(id)`）；打分侧 `ForgettingPolicy.score(item, maxAccessCount, now)` 是 public 的。
⇒ 可以在 `AetherCodeEngine.buildMemorySection` 里**按同一套分数取 top-K 的条目注入**，
让「被打分的那批」与「进 prompt 的那批」是同一批。

**但有一个设计选择需要人定**：注入时**要不要 `touch(id)`**。
要 ⇒ `accessCount` 才真正表示「模型真的用到过」，但会形成
「用得多的更容易被注入 → 注入又让它 `accessCount` 更高」的反馈环（新条目可能被饿死）；
不要 ⇒ `accessCount` 只剩客户端按条读这一个来源，对「模型用到什么」仍零信息量。

---

## 八、机械门禁看不见的那一类

`tools/check_code_blocks.py` 只能发现「引用不忠实」，发现不了「引用仍忠实但**语义已过期**」。
本轮实测：observability-cost 篇的 `java#2` 与 `java#8`（两处 `costFor` 引用）被门禁判 `faithful`，
但 `is_excerpt` 允许跳过行，被跳过的正是 R419 新增的兜底行 —— 门禁看不见。
**散文式断言必须人工过一遍**，机械门禁不能替代。

（另：HEAD 口径与工作区口径的门禁实测均为 `TOTAL_BLOCKS=137 NOT_FAITHFUL=3`，
3 处分别是 observability-cost 的 `java#7`、permission 的 `java#12`、task-decomposition 的 `java#9`。）

---

## 九、还没核完 / 需要人裁定

| # | 事项 |
|---|---|
| 1 | agent-skills 第 3 条「被截断的描述读不回来」—— 对**模型**成立（无模型可调用的工具），对**客户端**不成立（`AetherCodeMethods.listSkills` 返回未截断的 `description`）。按字面判应改「描述已过期」，按「模型侧缺口」判是「未修」 |
| 2 | agent-memory 第 2 条的括注「靠能力轴兜住落盘」—— 对「帮我写一份订单状态机的设计稿」这句**不成立**（`requestsWorkspaceChange` 返回 false，落 `navigator` 只读）。整行可能改判「描述已过期」。追踪是读码推导，未实跑 |
| 3 | memory-compression 第 6 条的「守卫」口径 —— 模板层保护算「部分修」，严格限定为「测量机制」则算「未修」 |
| 4 | memory-compression 第 15 条第三分句「只有 `compact/history` 真的在给数据」—— 它返回行，但行内容是 `compact/run` 自己记的回声，不是压缩事件 |
| 5 | agent-evaluation 第 1 条的边界 —— 门禁阈值与聚合口径在仓内（`ScoreAggregator`），判定协议与判定动作在仓外。算不算「搬回仓内」是口径问题 |
| 6 | agent-evaluation 新增缺口 5 是否成立，取决于仓外 harness `runner.py` 是否把「判官判不通过」编码进 `error` 字段 —— 该文件在本仓之外，未读，不能替它下结论 |
| 7 | agent-permission 第 3 条 —— 「两个『始终允许』动作都在 UI 侧存在、容易点错」与源码不符（`allowToolAlways` 在 `aethercode-desktop/src` 内已无调用点），需人工在界面上确认一次 |
| 8 | agent-reasoning-budget 第 7 条 —— 源码侧成立（`QueryEngine` 先轮次后墙钟，同分支内无仲裁文本），但「写下来」也可能指 `doc/` 里的某份文档，本轮只核了 `src/main` |
