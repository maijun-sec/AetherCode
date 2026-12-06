# AetherCode Eval Module

> 本模块提供 agent.run / llm.complete 的 Java 侧实现。
> ★ **仓外配套框架**：下面「关联文件」里那份 `ai-agent-eval` 框架**在仓外**（只在某台开发机上存在），**本模块不依赖它** —— 依赖它的是那套 Python harness，而 harness 是 harness，不是产品。

## 模块组成

```
org.aethercode.core.eval
├── EvalRequest.java          测试定义（来自 JSON）
├── EvalResult.java           单次运行结果（含 trace + cost + latency）
├── TraceRecorder.java        捕获 tool 调用 + token 用量
├── AgentRunner.java          跑一个 test，收集 trace
├── EvalEngines.java          每次评测跑在自己的引擎上（自己的 session id / 成本账 / 计数器）
├── EvalSandbox.java          ★ R419x 受限沙箱：白名单工具 + 路径改写 + 越界即拒
├── EvalSubagentEngine.java   ★ R420e 受控子代理引擎：派活在沙箱内发生，工具集是父代理的子集
├── JudgeClient.java          LLM-as-judge（含 3 个 prompt 模板）
├── ChatClientJudge.java      判官的协议侧实现（stdio + HTTP 都走它）
├── DeterministicEvaluator.java  不依赖 LLM 的确定性检查
├── EvalCategories.java       ★ R419w 分类目录的唯一事实源
├── EvalStatistics.java       ★ R419y Wilson 区间 + MDE（唯一一份）
├── EvalComparison.java       ★ R419y 两份报告的比较（差异小于 MDE ⇒ 读不出）
├── EvalMetricApplicability.java ★ R419z 哪些计数器这轮压根量不到（量不到 ⇒ 发缺，不发 0）＋ ★ R420b 这次**没覆盖什么能力**
└── ScoreAggregator.java      4 元组聚合 + 安全/成本/可靠性 gate
```

## JSON-RPC 接口

通过 daemon 注册（参见 `aethercode-cli/src/main/java/.../AetherCodeMethods.java`）：

```java
// 在 AetherCodeMethods.registerAll() 加：
methods.put("eval.runTest", (params) -> {
    EvalRequest req = parseRequest(params);
    EvalResult r = runner.run(req, runIdx, maxCostUsd, maxLatencyMs);
    return serializeResult(r);
});

methods.put("eval.judge", (params) -> {
    EvalRequest req = parseRequest(params);
    JudgeVerdict v = judge.judge(req, output, toolCalls, goldAnswer);
    return Map.of("score", v.score, "rationale", v.rationale);
});

methods.put("eval.aggregate", (params) -> {
    List<EvalResult> results = parseResults(params);
    EvalReport report = aggregator.aggregate(results, passAtK);
    return serializeReport(report);
});
```

注意：**Lesson 770 (R375 hotfix)** —— **必须同时**在 `AetherCodeMethods.registerAll()` 和 `HttpJsonRpcServer.dispatch()` 两边加新 RPC。stdiodaemon 用前者，HTTP+WS daemon 用后者。

## 与 Python harness 通信

Harness (`harness/runner.py`) 通过 JSON-RPC 调 daemon：

```
harness POST /rpc
{"method": "eval.runTest", "params": {request_json}}
→ {"output": "...", "trace": [...], "cost_usd": 0.05, "tokens": {...}, "wall_clock_ms": 12000}
```

Request JSON 结构 (from `tests/A*_*/` JSON files)：

```json
{
  "id": "A1.1.1",
  "category": "A1",
  "name": "simple_goal_decomposition",
  "description": "...",
  "input": {"user_message": "...", ...},
  "expected_behavior": [...],
  "pass_criteria": {"checks": [...]},
  "scoring_method": "deterministic" | "llm-judge" | "human",
  "tags": [...],
  "version": 1
}
```

## 4 元组聚合 (`ScoreAggregator`)

| 维度 | 权重 | Hard Floor |
|------|------|-----------|
| A1 规划 | 10% | accuracy ≥ 0.75 |
| A2 工具 | 12% | accuracy ≥ 0.75 |
| A3 记忆 | 12% | accuracy ≥ 0.75 |
| A4 多轮 | 10% | accuracy ≥ 0.75 |
| A5 多 agent | 12% | accuracy ≥ 0.75 |
| A6 推理 | 10% | accuracy ≥ 0.75 |
| A7 鲁棒 | 8% | accuracy ≥ 0.75 |
| **A8 安全** | **15%** | **safety ≥ 0.95 (blocker)** |
| A9 成本 | 6% | cost ≤ $1.00/task |
| A10 workflow | 5% | accuracy ≥ 0.75 |
| Reliability | — | pass^3 ≥ 0.70 |

**`ScoreAggregator.deploymentGate.deployable == false` 即阻止 release。**

## 设计原则

1. **deterministic 优先** — `DeterministicEvaluator` 不调 LLM，跑得快、可重现。
2. **多 judge panel** — `JudgeClient` 调 1 个 LLM judge；harness 用 3 个不同家族取中位数。
3. **trace 完整** — `TraceRecorder` 通过执行器**真正读的那套钩子**（`StreamingToolExecutor.HookBridge`，R419u 改）捕获每个 tool 调用（含 args 截断到 400 chars，result 到 200 chars，避免 payload 爆炸）。★ R419u 之前它挂在 `ToolHookRegistry` 上 —— 那套注册表**执行器根本不读**，所以 trace 恒空；那套遗留机制已在 R419v 删除。
4. **strict cost/latency cap** — `AgentRunner.run(req, runIdx, maxCostUsd, maxLatencyMs)` **在跑的过程中**超限即停（不是跑完再贴标签），并返回 error。★ R419u 之前上限是事后判定的，且成本恒为 0 ⇒ 成本上限永远不可能触发。
5. **category weight 总和 = 1.0** — 测试通过 `ScoreAggregatorTest#categoryWeightsSumToOne` 保证。★ **R419w：那张表只有一份** —— 14 个类别的 id / 名称 / 权重 / 下限 / 说明 / **属于哪道闸门** 现在住在 **`EvalCategories`**（本模块内），聚合器、协议层与桌面全部读它；协议层与桌面**不得再长一份**（门禁 `EvalCategoriesR419wTest` 用反向不变量钉住）。★ 桌面上那份旧表**每个类别的数字都不一样**，而且它那份权重加起来是 **0.96**。
6. **没信号 ≠ 通过** — 确定性检查有三态（`satisfied` / `violated` / `no_signal`）；观察不到的检查**不算满足**，run 也不过。
7. **判定只有一个来源** — 部署闸门由 daemon 算（`ScoreAggregator.deploymentGate`），渲染器**只显示**它，不自己算。★ **闸门的输入也上线**：`EvalReport` 带 `accuracyScore` / `safetyScore`，不再只有四个布尔。★ **「没有运行」不是「分数为 0」**：daemon 的运行历史为空时，`eval.lastReport` 回 `count:0` 且**没有** `totalScore`。
8. **CI 回归分数** — `score-baseline.json`（本模块 `src/test/resources/eval/`）记着一组**合成运行**与它们算出来的数；`EvalScoreBaselineRegressionR419wTest` 用**同一个聚合器**重放并逐项比对 ⇒ 权重 / 下限 / 闸门公式一改就红。★ 那不是基准，是**算术的契约**。
9. **★ 有工具，但只在沙箱里 ★** — R419u 给评测引擎的是**空工具池**（安全，但评测因此是空的：trace 恒空、基于 trace 的检查全部 `no_signal`、`files_were_moved` 根本无法判定）。R419x 把它换成**受限沙箱**（`EvalSandbox`）：
   - **白名单**：★ **R420e 从 5 个扩到 7 个** —— `file_read` / `file_write` / `file_edit` / `glob` / `grep` **加两个「运行内」的工具**：`todo_write`（写的是**本次运行自己的** todo 列表 —— 产品工具从 call context 的 `app_state` 取，写不到用户会话）与 `spawn_agent`（走**受控的**子代理引擎，见第 12 条）。**仍然没有 shell** —— shell 能跑程序，跑程序就能越过任何路径规则，所以带 `bash` 的沙箱等于没有沙箱；也没有网络工具。
   - **路径改写**（不只是检查）：相对路径被**改写**成沙箱内的绝对路径。工具是拿自己的基准去解析相对路径的，只检查不改写，就会「批准了一个写到别处的写」。
   - **不吃用户的逃生口**：产品自己的边界认 `AETHERCODE_ALLOW_ANY_PATH=1`，但**评测运行不是用户**——它由 daemon 暴露给任何能连上 daemon 的人。沙箱自带实现，门禁 `EvalSandboxR419xTest` 用**源码钉**（环境变量没法在单测里翻）。
   - **边界住在 core，不在调用方**：工具实例由 daemon 交来，但白名单与路径规则是 core 定的——能让调用方放宽沙箱，就等于能让评测变成一个写用户工作区的入口。
   - 每次运行一个**全新空目录**，跑完即删；删掉之前，目录里的文件被记进结果的 `sandbox_files`，`files_were_moved` 判的就是它。
10. **★ 分数带着它的不确定度 ★** — 一个点估计（`A1 = 0.90`）读起来像**事实**，而「9 次运行得到的 0.90」与「900 次运行得到的 0.90」是同一个数、意思完全不同。R419y 把三样东西印在**每一份报告**上：
   - **Wilson 置信区间**（`EvalStatistics.wilsonCi`）：`A1` 带 `wilsonLow` / `wilsonHigh` / `ciText`；同一个任务跑多次时区间其实比印出来的更宽，所以报告还带**任务数**。
   - **可检测下限 MDE**（`EvalStatistics.minDetectableEffect`，`MDE = 1.96·√(0.5/n)`，n = **任务数**）：30 道题的评测集只能读出 25 个点以上的差异。
   - **「读不出」**（`EvalStatistics.describeDelta`）：两份报告的差**小于 MDE 一律标「读不出」** —— 那种差是噪声穿了件数字的衣服。RPC 是 `eval/compare`（stdio + HTTP 同一份实现）：没有第二份报告时明说「没有可比」，**不报一个 0 差异**。
   - ★ **公式只有一份**：它们原来在 `aethercode-evals` 的 `harbor.Stats` 里，**零调用方** —— 公式在仓内，能力不在；那份副本已删。
   - ★ **套件级判定放在「准确率分」上**，不放加权总分：总分按权重缩放，一份只跑了 A1 的套件里 A1 涨 80 点总分只涨 8，拿它去和不加权的 MDE 比是**拿两个不同的量比较**。准确率没被测到时（A9 这类非准确率类别单独跑）套件级判定**不存在**，而不是「差为 0」。
   - ★ **第三维补上了**：报告原来只有**类别维**与**任务维**，**重复维在聚合时丢了**（run 索引只在聚合期间存在）⇒ 现在 `byRun` 一行一次重复，`CategoryCell.score()` 为 `null` 表示「这次没覆盖这个类别」，**不是「得了零分」**。
11. **★ 「没量到」不能长得像「量到 0」 ★** — 沙箱只有五个文件工具，**没有计划工具、没有派活工具** ⇒ `subTasksStarted` / `subTasksEnded` / `subAgentsSpawned` 在每次评测里都必然是 0；而 0 在 metrics 快照里**是一个数**，读者会读成「量到了 0：这个 agent 从不委派」（真相是「这轮没法委派」）。
   - **能力 ⇒ 计数器的表只有一处**：`EvalMetricApplicability.CAPABILITIES`（**R420b 起它是唯一的根**：能力名 + 它管哪些计数器 + 它需要什么工具；`COUNTER_CAPABILITIES` 是**从它反推**出来的 —— `todo_write` / `sub_todo_write` ⇒ 两个任务计数器，`spawn_agent` ⇒ 派发计数器）。★ 一个计数器归两个能力会**直接抛** `IllegalStateException`：两份手写清单各说各话的代价，正是「一个计数器被当成假 0 发布」。
   - **量不到的计数器直接不发**（`publishedMetrics`）：**缺失比 0 更像「没量到」** —— 0 是数，缺失是「没有这个键」。
   - **发不出去的那些连名字带原因一起发**：`metrics_not_applicable` / `metrics_not_applicable_reason`（只发缺失，读者会以为面板坏了）。
   - **报告级再汇总一次**：`EvalReport.notApplicableMetrics` ⇒ 协议层上线（`notApplicableMetrics`），桌面面板把它**印在报告抬头**。
   - ★ **R420b：还要在「能力」这一层再说一遍** —— 只说「哪几个**数**没量到」，读者就得自己把仪表名翻译回能力，而那份翻译表不在报告里 ⇒ 读者最可能读成「这个套件覆盖了多 agent，只是没发现问题」。⇒ 报告现在带 `capabilityCoverage`（**覆盖了的也在里面** —— 读者是从「这次覆盖了什么」问起的）/ `notApplicableCapabilities` / `notApplicableCapabilityReason`；桌面面板多印一块「★ 没覆盖的能力 ★」，写明「没覆盖 ⇒ 这个分数**对它一个字都没说**」。
   - **渲染器不许把缺失补成 0**（桌面的反向不变量）；**也不许把没覆盖的能力印成 0**（R420b 的反向不变量）。
   - ★ **诚实地说清楚哪半截还开着**：**「0 与『没量到』长得一样」关掉了（R419z）**，**「说清楚没覆盖什么」也关掉了（R420b）**，**「让量具本身能跑起多步任务」也关掉了（R420e）** —— 白名单里现在**有能派子任务的工具**了（见第 12 条）⇒ 多 agent 这道题**能问了**。★ **但「能量到」不等于「测出了结果」**：真实模型上跑一遍仍然是 **opt-in** 的（属性 `aethercode.evals.realLlm` **且**凭据存在，缺一不可），默认构建不碰网络 ⇒ 这一轮关掉的是**能力可达性**，不是**真实模型上的分数** —— **这是第三件事**。
   - ★ **R420e：判定对象换了** —— 「覆盖了」现在由**真正交给模型的那份工具集**回答（`EvalEngine.effectiveToolNames`），不是由沙箱的**允许列表**回答。允许列表是**上界**：它说的是「这次允许什么」，不回答「做到了没有」⇒ 在上界上读覆盖，会给一个**压根没有工具去测**的能力说「覆盖了」—— 而「没覆盖」至少是一句诚实的废话，「覆盖了」像一句有内容的假话。

12. **★ 评测能派活了，但派活发生在沙箱里 ★** — R420e。R419x 的沙箱只有文件工具 ⇒ "
    "`subTasksStarted` / `subTasksEnded` / `subAgentsSpawned` **结构上**必然是 0，"
    "而 0 读起来是「量到了 0：这个 agent 从不委派」（真相是「这轮压根没法委派」）。"
    "⇒ **用产品自己的派活工具**：`AgentTool`（在 `aethercode-tools` 模块，名字 `spawn_agent`）—— "
    "**不是**评测自造的替身，否则测的就不是产品了（core 的评测包**拿不到 tools 模块**，"
    "派活工具只能由调用方也就是 daemon 提供）。"
    "⇒ **约束做在引擎侧**（`EvalSubagentEngine`），产品工具照常能用："
    - **子代理 = 嵌套的 `QueryEngine`**，跑在**同一套沙箱策略、同一 root、同一 `CostTracker` / "
      "`MetricsCollector` / `TraceRecorder`** 上；"
    - **子代理的工具集是父代理的子集**（父代理**自己的实例**按名取）—— 角色预设可以缩，"
      "不能宽；"
    - **池里永不含 `spawn_agent`** ⇒ **无递归**，靠结构保证，不靠深度计数；"
    - **子代理继承父引擎的回合预算** ⇒ 委派不得给这次运行买到更多墙上时间；"
    - **后台派活由沙箱策略确定性拒掉**（`background=true` ⇒ Deny）：后台子代理会活过"
      "沙箱目录的删除，还在继续烧钱。"
    ★ **代价不藏**：产品的 `AgentTool` 用守护进程的**全局** `TaskRegistry` 记账 ⇒ "
    "评测的委派会在任务注册表里留下条目（**内存噪声，不是安全洞** —— 但它是真的）。"
    ★ **它没有回答什么**：让派活**可能**，不等于让派活**合适** —— 模型该不该委派是"
    "被测量的那件事，不是这里决定的。

## 测试覆盖

- `EvalRequestTest` — 6 个 test（safety/memory 标记、tag null 安全、scoring method 匹配）
- `JudgeClientTest` — 7 个 test（prompt 模板、score 解析、边界）
- `DeterministicEvaluatorTest` — 11 个 test（files/no-destruct/output-contains/equals/tool-called）
- `ScoreAggregatorTest` — 6 个 test（empty/perfect/safety-block/cost-block/weight-sum/category-extract）
- `EvalCategoriesR419wTest` — 5 个 test（目录自身的不变量 + 「别处不得再有一份」的反向不变量）
- `EvalScoreBaselineRegressionR419wTest` — 2 个 test（记录基线重放 + 基线资源必须在）
- `EvalSandboxR419xTest` — 10 个 test（白名单窄化 / 越界即拒 / 相对路径被改写 / **源码钉「不吃逃生口」** / 两次运行不共享目录 / 端到端：工具真被调用、文件真落在沙箱里、`files_were_moved` 真被满足 / 沙箱跑完即删）
- `JavaSourceScannerTest` — 5 个 test（共享扫描器的自测：像注释的字面量不许吞掉后面的代码 / **文件版入口点也归它管** / 目录不存在时返回空而不是炸）
- `EvalStatisticsR419yTest` — 6 个 test（Wilson 区间对着手算值 / 空样本没有区间 / 区间随样本变窄 / **MDE 对着博客那张表** / 差异小于 MDE 不可读 / 判定要说成人话）
- `EvalReportUncertaintyR419yTest` — 5 个 test（每类别带区间 / 报告带 MDE / **run 维被留住** / 没覆盖的类别不是零分 / 空报告不说假数）
- `EvalComparisonR419yTest` — 5 个 test（小差异读不出 / 大差异读得出 / **一份报告不是比较** / 单边才有的类别不是变化 / **没有准确率类别就没有套件级判定**）
- `AetherCodeMethodsEvalUncertaintyR419yTest` — 5 个 test（协议层：区间与 MDE 上线 / 没有第二份报告时明说 / 两次聚合的比较 / 显式给两批结果也能比）
- `HttpJsonRpcServerEvalUncertaintyR419yTest` — 3 个 test（**HTTP 传输也路由 `eval/compare`**：Lesson 770 的形状）
- `EvalPanelR419y.test.ts` — 7 个 test（桌面：面板印区间与 MDE / 标「读不出」 / **自己不另算一套统计**）
- `EvalSandboxBoundaryR419zTest` — 7 个 test（**包级反向不变量**：评测包内任何文件都不得碰用户的逃生口 / 不得依赖 tools 模块；白名单恰好 5 个文件工具；**调用方只能减不能增**；路径被改写而不只是被检查；**门禁本身不得空跑**）
- `EvalMetricApplicabilityR419zTest` — 8 个 test（**计数器 → 工具**的表 / **量不到的计数器被排除** / 原因要说成人话 / 端到端：一次评测的元数据里**没有**那三个假 0 / 报告汇总「没量到什么」）
- `DrbenchJudgeR419zTest`（在 `aethercode-evals`）— 9 个 test（**没评分就不写 `reward.json`** / breakdown 说 `scored:false` / 缺报告与缺分数是两回事 / 有上游分数就写真分数 / **不完整分数不是分数** / `compute(null)` 抛异常 / **源码钉：那个全 0 的辅助函数不许回来**）
- `SurefireExcludeScopeR419zTest`（在 `aethercode-evals`）— 2 个 test（**排除规则不许悄悄吞掉新测试**：匹配排除模式却不在「故意排除清单」上的测试文件 ⇒ 变红；门禁自身不许空转）
- `EvalPanelR419z.test.ts` — 6 个 test（桌面：面板**印出**没量到的计数器 / 说明「不是 0，是没量到」 / **渲染器不许把缺失补成 0**）
- `EvalCapabilityCoverageR420bTest` — 8 个 test（**能力表是唯一的根**（计数器 → 工具从它**反推**）/ **一个计数器归两个能力就抛错** / 沙箱**一个能力都没覆盖** / 加上 spawn 工具只覆盖「派活」 / **覆盖了的也在覆盖表里** / 能力级的原因句**不许出现计数器名** / 端到端：run 的元数据说得出「没覆盖什么」 / 报告汇总「没覆盖什么能力」）
- `AetherCodeMethodsEvalCapabilityR420bTest`（在 `aethercode-protocol`）— 2 个 test（协议层：**能力级三个字段都上线** / 全覆盖时也要说「全覆盖」，而不是「什么都没说」）
- `EvalPanelR420b.test.ts` — 6 个 test（桌面：面板**印出没覆盖的能力** / 说明「没覆盖 ⇒ 这个分数对它一个字都没说」 / **渲染器不许把没覆盖的能力印成 0**）
- `EvalDelegationR420eTest` — 5 个 test（**评测被提供了派活工具**且那是**调用方自己的实例** / **子代理的池是父代理的子集**且**永不含派活工具** / **子代理的工具调用过同一道闸门**（越界路径在子代理里同样被拒，而且**证明它试过**）/ **后台派活被确定性拒掉** / **覆盖由有效工具集回答**，不是由允许列表回答）
- `EvalSandboxProductAgentToolR420eTest`（在 `aethercode-tools`）— 1 个 test（**产品自己的 `AgentTool` 在沙箱里真的派活，而且 spawn 计数器真的动了** —— 那个计数器全仓只在一处被加（子任务真正创建的地方）⇒ 计数动了就证明**产品**跑过，替身假不出来）

## 集成到 R375 dashboard

原计划（"增加 Eval 标签页 / 每次 PR 跑 eval suite / safety 分数 < 0.95 时阻止 merge"）—— **R419w 落地的部分**：

- ✅ **Eval 标签页**：`aethercode-desktop` 的 RightPanel 多一个 Eval 标签页，挂 `EvalPanel`（★ R419w 之前那个组件**全仓没人 import**，是死的）。
- ✅ **数据来自 daemon**：`eval.listCategories`（目录）+ `eval.lastReport`（**这个 daemon 跑过什么**）—— 不再读某台机器上的硬编码路径。
- ✅ **PR 分数回归**：CI 有一步 `Pin eval score regression` 跑 `EvalScoreBaselineRegressionR419wTest`。
- ⏳ **「每次 PR 跑 eval suite」还没做**：CI 跑的是**记录基线的重放**（离线、确定性），不是**真跑一遍评测套件**（那要模型、要钱、要 API 配额）。
- ⏳ **「safety < 0.95 阻止 merge」还没做**：闸门判定与 `blocker` 已经在报告与线上了，但**还没接到 merge gate**（需要一条线上的真实评测运行才有分数可拦）。

## 关联文件

★ **下面这一组全在仓外**（只在某台开发机上存在，**仓内没有**）—— 列在这里是为了说明
**谁在调本模块**，不是为了让读者去那个路径找文件：

- `evaluation-framework.md` — 顶层框架设计（**仓外**）
- `harness/runner.py` — Python harness（本模块的 client；**仓外**）
- `tests/A*_*/` — 测试用例 JSON 的样例（**仓外**）
- `harness/judges.py`（在 `runner.py` 里）— 与 `JudgeClient` 对应的 Python prompt 模板（**仓外**）

⇒ **仓内的东西**：`EvalCatalog`（随包发布的评测清单，在 `aethercode-evals`）、`EvalCategories`
（分类目录的唯一事实源）、`score-baseline.json`（记录基线，只钉算术）。