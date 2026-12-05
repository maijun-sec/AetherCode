# AetherCode Eval Module

> 配套 `D:\research\ai-agent-eval\` 的 agent 测评框架，提供 agent.run / llm.complete 的 Java 侧实现。

## 模块组成

```
org.aethercode.core.eval
├── EvalRequest.java          测试定义（来自 JSON）
├── EvalResult.java           单次运行结果（含 trace + cost + latency）
├── TraceRecorder.java        捕获 tool 调用 + token 用量
├── AgentRunner.java          跑一个 test，收集 trace
├── JudgeClient.java          LLM-as-judge（含 3 个 prompt 模板）
├── DeterministicEvaluator.java  不依赖 LLM 的确定性检查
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

## 测试覆盖

- `EvalRequestTest` — 6 个 test（safety/memory 标记、tag null 安全、scoring method 匹配）
- `JudgeClientTest` — 7 个 test（prompt 模板、score 解析、边界）
- `DeterministicEvaluatorTest` — 11 个 test（files/no-destruct/output-contains/equals/tool-called）
- `ScoreAggregatorTest` — 6 个 test（empty/perfect/safety-block/cost-block/weight-sum/category-extract）
- `EvalCategoriesR419wTest` — 5 个 test（目录自身的不变量 + 「别处不得再有一份」的反向不变量）
- `EvalScoreBaselineRegressionR419wTest` — 2 个 test（记录基线重放 + 基线资源必须在）

## 集成到 R375 dashboard

原计划（"增加 Eval 标签页 / 每次 PR 跑 eval suite / safety 分数 < 0.95 时阻止 merge"）—— **R419w 落地的部分**：

- ✅ **Eval 标签页**：`aethercode-desktop` 的 RightPanel 多一个 Eval 标签页，挂 `EvalPanel`（★ R419w 之前那个组件**全仓没人 import**，是死的）。
- ✅ **数据来自 daemon**：`eval.listCategories`（目录）+ `eval.lastReport`（**这个 daemon 跑过什么**）—— 不再读某台机器上的硬编码路径。
- ✅ **PR 分数回归**：CI 有一步 `Pin eval score regression` 跑 `EvalScoreBaselineRegressionR419wTest`。
- ⏳ **「每次 PR 跑 eval suite」还没做**：CI 跑的是**记录基线的重放**（离线、确定性），不是**真跑一遍评测套件**（那要模型、要钱、要 API 配额）。
- ⏳ **「safety < 0.95 阻止 merge」还没做**：闸门判定与 `blocker` 已经在报告与线上了，但**还没接到 merge gate**（需要一条线上的真实评测运行才有分数可拦）。

## 关联文件

- `D:\research\ai-agent-eval\evaluation-framework.md` — 顶层框架设计（★ **仓外**路径：只在本机存在，仓内没有这份文档）
- `D:\research\ai-agent-eval\harness\runner.py` — Python harness (本模块的 client)
- `D:\research\ai-agent-eval\tests\A*_*/` — 测试用例 JSON (4 个样例)
- `D:\research\ai-agent-eval\harness\judges.py` (in runner.py) — 与 JudgeClient 对应的 Python prompt 模板