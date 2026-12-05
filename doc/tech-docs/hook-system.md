# Hook System

> 工具调用生命周期的拦截点。**仓库里只有一套 hook 机制**（R419v 删掉了遗留的那套）——
> 读这份文档前先看第 0 节。

---

## 0. ★ 只有一套 hook 机制 ★

| | |
|---|---|
| 接口 | `org.aethercode.hooks.Hook` |
| 注册表 | `org.aethercode.hooks.HookRegistry` |
| 所在模块 | `aethercode-hooks` |
| 触发点 | 引擎的**生命周期**（工具调用前后，以及若干引擎级事件） |
| 装配位置 | `AetherCodeEngine` 构造器 → `Hooks.asPreBridge` / `asPostBridge` → `StreamingToolExecutor` |
| 用户配置 | `settings.json` 的 `hooks` 块（`SettingsHooks.loadFrom`） |
| 失败策略 | **超时 5s + 默认 fail-closed**（`HookRegistry.timeoutMs` / `failClosed`） |
| 内置 hook | `WriteExistingFileGuardHook`、`PhaseBudgetHook`、`EditErrorRecoveryHook` |

### ★ R419v：第二套机制已删除 ★

本文档旧版第 0 节写的是「**两套并存的 hook 机制**」，B 是遗留的
`core/tool/ToolHook`（接口 + `ToolHookRegistry` + `ToolTimeoutEnforcer`，住在 `aethercode-core`）。
R419v 把它们删了 —— 回源核过，**B 的生产调用方为 0**：注册表只在它自己的单元测试里被构造，
而执行工具的代码读的是 `StreamingToolExecutor.HookBridge`（上表那套的接缝），
**B 从来没被任何生产路径读过**。留着它 = 仓库里有两套 hook 机制，其中一套是死的 ——
而读者分不出哪套是真的。

⇒ 现在仓库里**只有一套 hook 机制**。`HookMechanismUniquenessR419vTest` 钉住这一点：
core 的主源码里不得再出现 `core.tool.ToolHook` / `ToolHookRegistry` / `ToolTimeoutEnforcer`。

### ★ 随之丢掉的一个能力（如实记下，这是仍开着的缺口） ★

被删的 `ToolTimeoutEnforcer` 里有一个**按工具名设置超时**的能力，外加
`totalExecutions` / `totalTimeouts` / `timeoutRate` 三个计数。它**从未在生产里跑过**，
而活的这套只有**按 hook** 的超时（`HookRegistry.timeoutMs`，默认 5s）。

⇒ 「**一次工具调用挂住**」目前**全仓没有保护**：执行器用 `CompletableFuture.runAsync(...).join()`
等工具结果，**没有超时**。这跟「hook 超时」是两件事（前者是工具本身，后者是 hook 回调）。
**这是缺口，不是已修的项。**

### ★ 内置 hook 只有三个 ★

本文档旧版列过「7 个内置 hook」（`PathSanitizerHook` / `BashSafetyHook` / `PermissionCheckHook` /
`AuditLoggingHook` / `TelemetryHook` / `RedactionHook` / `TruncationHook`）——
**这七个类名在 `src/main` 里一个都不存在**，它们的测试类也不存在。
那些行是凭空写的，本文档在 R419j 把它们删掉，并补上真正存在的东西。

---

## 1. 核心设计（生命周期 hook）

```java
public interface Hook {
    enum Kind {
        PRE_TOOL_USE, POST_TOOL_USE, USER_PROMPT_SUBMIT, STOP,
        SESSION_IDLE, PRE_MODEL_QUERY, POST_STREAM_END
    }
    Kind kind();
    CompletableFuture<Outcome> run(HookContext ctx);

    sealed interface Outcome {
        record Continue() implements Outcome {}
        record Block(String reason) implements Outcome {}
        record ContinueWithResult(String newOutput, Boolean newIsError,
                                   List<Tool.Attachment> newAttachments) implements Outcome {}
        record Async(CompletableFuture<Outcome> future) implements Outcome {}
    }
}
```

**4 种判定**：
- `Continue` — 放行
- `Block` — 拒绝（只有 `PRE_TOOL_USE` 有「可拒绝的动作」）
- `ContinueWithResult` — 改写工具结果（`newOutput` / `newIsError` / `newAttachments`，
  每个字段独立 nullable，`null` = 保留原值）
- `Async` — 动作先走，判定稍后到达

**关键约束**：
- Hook 返回 `CompletableFuture`，**注册表负责超时**（`HookRegistry.timeoutMs`，默认 5000ms）
- 一个 kind 的链按**注册顺序**执行；第一个 `Block` 直接短路
- `ContinueWithResult` 只取**第一个**（后注册的不会再被调用 —— 两个结果体谁覆盖谁无法判定）

---

## 2. ⭐ `HookRegistry` —— 调度 + 超时 + fail-closed

```java
public class HookRegistry {
    public static final long DEFAULT_TIMEOUT_MS = 5_000L;

    public HookRegistry timeoutMs(long ms);      // 单个 hook 的截止时间
    public HookRegistry failClosed(boolean b);   // 默认 true
    public HookRegistry register(Hook h);
    public boolean registerIfAbsent(Hook h);
    public List<Hook> snapshot();
    public CompletableFuture<Hook.Outcome> runAll(Hook.Kind kind, Hook.HookContext ctx);
}
```

### 2.1 ★ 超时与 fail-closed（R419g）★

`runAll` 过去是 `h.run(ctx).join()` —— **无截止时间、无失败策略**：
- 永不返回的 hook 挂死整个 turn（调度线程等它，没有超时也没有报错）；
- 抛异常的 hook 被上层 catch 后**调用照常继续** —— 这是**构造意义上的 fail-open**：
  守卫可以靠「变慢」被关掉，守卫崩了也只会静默放行。

现在：

| 情形 | 结果 |
|---|---|
| hook 超时 | 该 hook 被放弃（future 被 cancel，结果丢弃），走失败策略 |
| hook 抛异常 | 同上 |
| `failClosed = true`（默认） | `PRE_TOOL_USE` ⇒ **拒绝这次调用**；其它 kind ⇒ 跳过该 hook |
| `failClosed = false` | 跳过该 hook，调用继续 |

★ **只有 `PRE_TOOL_USE` 会「关闭」★ post hook 观察/改写的是一个**已经存在**的结果，
没有动作可拒 —— 跳过它与 fail-open 的结果一致。规则只在 `HookRegistry.onHookFailure`
一处声明，不在每个调用点各写一遍。

### 2.2 装配点

```java
// AetherCodeEngine 构造器
this.streamingToolExecutor.withPreHook(Hooks.asPreBridge(this.hookRegistry));
this.streamingToolExecutor.withPostHook(Hooks.asPostBridge(this.hookRegistry));
```

`Hooks.asPreBridge` / `asPostBridge` 把 `HookRegistry` 适配成
`StreamingToolExecutor.HookBridge`（core 侧的接口，避免 core 依赖 hooks 模块）。

---

## 3. ⭐ 用户配置：`settings.json` 的 `hooks` 块

```json
{
  "hooks": {
    "timeoutMs": 5000,
    "failClosed": true,
    "PreToolUse": [
      { "matcher": "bash", "action": "deny", "reason": "no shell from this project" }
    ],
    "PostToolUse": [
      { "matcher": "*", "action": "log", "path": "~/.aethercode/audit.log" }
    ]
  }
}
```

`SettingsHooks.loadFrom(settingsFile, hooks)` 把它读成一组 `Hook`。
一条规则有四个字段：`matcher`（工具名，`"*"` 或空 = 全部）、`action`、
`reason`（`deny` 用）、`path`（`log` 用）。

★ `timeoutMs` / `failClosed` 是 `hooks` 块里的**兄弟键** ★
它们与 `PreToolUse` / `PostToolUse` 这些规则列表**平级**，**不是**规则对象内部的字段 ——
一条规则里写 `timeoutMs` 不会有任何效果：

| 键 | 位置 | 含义 |
|---|---|---|
| `timeoutMs` | `hooks` 块的直接子键 | **整条链**里单个 hook 的截止时间（`HookRegistry.timeoutMs`） |
| `failClosed` | `hooks` 块的直接子键 | 整条链的失败策略（`HookRegistry.failClosed`，默认 true） |

`action` 支持三种：`deny`（`Block`）、`log`（追加一行到 `path`，仅 PostToolUse 有意义）、
`allow`（显式放行，对引擎是 no-op，留给文档用）。

★ `SettingsHooks` 曾有**零生产构造点** ⇒ 用户声明的 hook 得到沉默（R419g 已修：
`Main.buildEngineForSession` 现在真的装配它）。

---

## 4. ⭐ 真正存在的内置 hook（3 个）

| Hook | 作用 | Kind |
|---|---|---|
| `WriteExistingFileGuardHook` | 覆写已存在文件前要求确认 | `PRE_TOOL_USE` |
| `PhaseBudgetHook` | 单阶段预算闸 | `PRE_TOOL_USE` |
| `EditErrorRecoveryHook` | 编辑失败后补一条可操作的提示 | `POST_TOOL_USE` |

★ `TodoContinuationHook` **不是 `Hook`** ★
它是一个独立类（`TodoContinuationHook` 不实现 `Hook`，没有 `kind()`），
通过 `ContinuationDispatcher` 与协议层通信，由 `AetherCodeMethods` 逐会话装配。
把它算进「内置 hook 清单」是错的。

---

## 5. ✅ 七个 Kind 全部在派发（R419j 起）

`Hook.Kind` 声明 7 个，**现在七个全部由生产路径派发**：

| Kind | 派发点 | 说明 |
|---|---|---|
| `PRE_TOOL_USE` | ✅ `Hooks.asPreBridge` | 工具调用前；**唯一**有「可拒绝的动作」的 kind |
| `POST_TOOL_USE` | ✅ `Hooks.asPostBridge` | 工具调用后 |
| `USER_PROMPT_SUBMIT` | ✅ 引擎（查询开始） | R419j 补的派发点 |
| `STOP` | ✅ 引擎（流结束） | R419j 补的派发点 |
| `SESSION_IDLE` | ✅ `AppState.onSessionIdle` 监听器 | R419j 把它接到引擎的会话空闲事件上 |
| `PRE_MODEL_QUERY` | ✅ `HookedChatClient` 包装器 | 模型调用**之前**；包装器装在引擎与执行器拿到的 client 上 ⇒ **子 agent 的模型调用也走它** |
| `POST_STREAM_END` | ✅ `HookedChatClient` 包装器 | 响应被消费**之后** |

★ 修之前的口径 ★ 本文档旧版这一节叫「**声明了但引擎不派发的 Kind**」，写的是「只派发 2 个」，
并把 `Hook.Kind` 上那几段 javadoc（"fired by AetherCodeEngine after every StreamEvent.RunEnd"、
"fired by the engine just before the chat client is invoked"）指为**假注释**。
那是 R419j 之前的事实 —— 五个 kind 有声明、没有派发点 ⇒ 用户在 `settings.json` 里声明它们，
症状是「**静默无效**」（不报错、不记日志、不发事件）。R419j 把派发点补齐了，注释也改正了。

---

## 6. ★ 遗留的那套已删除（R419v）★

本文档旧版第 6 节叫「**遗留的 B：工具链 hook（`ToolHook`）**」，里面抄了 `ToolHook` 的接口
（`pre` / `deny` / `post` 三个回调）、`ToolHookRegistry` 的调度顺序（pre 正序 / deny 正序 /
post 反序）与 `ToolTimeoutEnforcer` 的**按工具名设超时**。

**那三个类已在 R419v 删除**（连同两个单测）：`core.tool.ToolHook`、
`core.tool.ToolHookRegistry`、`core.tool.ToolTimeoutEnforcer`。

理由不是「它们旧」，而是**它们从未被任何生产路径读过**：注册表只在它自己的单元测试里被构造，
而执行工具的代码读的是 `StreamingToolExecutor.HookBridge`（上面那套的接缝）。
一个没人读的机制留在仓里 = 读者分不出哪套是真的 + bug 可以藏在死的那套里。

⇒ 删除之后**唯一**的 hook 机制是第 0 节那张表。旧版本节抄的那套语义
（`pre` 改 ctx / `deny` 短路径 / `post` 反序 / 按工具名超时）**已随类一起消失**，
**不要**把它当成当前行为来读本仓库。

★ **随之丢掉的能力（如实记下，这是仍开着的缺口）** ★
被删的 `ToolTimeoutEnforcer` 带**按工具名设置超时**的能力（外加 `totalExecutions` /
`totalTimeouts` / `timeoutRate` 三个计数），它**从未在生产里跑过**；活的这套只有**按 hook**
的超时（`HookRegistry.timeoutMs`，默认 5s）。
⇒ **「一次工具调用挂住」目前全仓没有保护**：执行器用 `CompletableFuture.runAsync(...).join()`
等工具结果，**没有超时**。这跟「hook 超时」是两件事（前者是工具本身，后者是 hook 回调）。
**这是缺口，不是已修的项。**

---

## 7. 关键类索引

| 类 | 文件 | 作用 |
|---|---|---|
| `Hook` | `aethercode-hooks/.../hooks/Hook.java` | 生命周期 hook 接口（7 个 Kind） |
| `HookRegistry` | `aethercode-hooks/.../hooks/HookRegistry.java` | 调度 + 超时 + fail-closed |
| `Hooks` | `aethercode-hooks/.../hooks/Hooks.java` | `asPreBridge` / `asPostBridge` 适配 |
| `SettingsHooks` | `aethercode-hooks/.../hooks/SettingsHooks.java` | `settings.json` 的 `hooks` 块加载 |
| `WriteExistingFileGuardHook` | `aethercode-hooks/.../hooks/builtin/` | 覆写守卫（PRE） |
| `PhaseBudgetHook` | `aethercode-hooks/.../hooks/builtin/` | 阶段预算（PRE） |
| `EditErrorRecoveryHook` | `aethercode-hooks/.../hooks/builtin/` | 编辑失败提示（POST） |
| `TodoContinuationHook` | `aethercode-hooks/.../hooks/builtin/` | **不是 Hook**：独立的会话续跑器 |

---

## 8. 关键测试

```
aethercode-hooks/src/test/.../HookRegistryR419gTest.java        (超时 + fail-closed)
aethercode-hooks/src/test/.../SettingsHooksR419gTest.java       (settings.json 加载)
aethercode-cli/src/test/.../MainSettingsHooksR419gTest.java     (装配到引擎)
aethercode-core/src/test/.../tool/HookMechanismUniquenessR419vTest.java
                                   (仓库里只有一套 hook 机制 —— 反向不变量 + 扫描器自测)
```

---

## 9. 已知 trade-off

| 决策 | 优点 | 缺点 |
|---|---|---|
| Hook 可有 I/O | 守卫能查文件、读状态 | 单测要准备外部状态 |
| 一个 kind 按注册顺序执行 | 可预测 | 后注册的 hook 看不到前一个的改写结果 |
| `ContinueWithResult` 只取第一个 | 无歧义 | 多个 hook 想改写结果时只有先注册的那个生效 |
| `CopyOnWriteArrayList` | 读无锁 | 写 O(N) 复制 |
| `Block` 短路径 | 0 cost | 必须前面的 hook 跑完才轮得到拒绝 |
| `HookContext` 可传 facts | 跨 hook 通信 | 易滥用（耦合） |
| hook 异常吞掉 | 不破循环 | 调试难 —— R419g 起 PRE 侧改为 fail-closed，不再吞 |

---

## 10. 关键 round 引用

- **R141**: 引入 `ToolHook` + `ToolHookRegistry` —— ★ **已在 R419v 删除**（零生产调用方）
- **R151**: RedactionHook + TruncationHook —— ★ **这两个类从未存在**，文档 R419j 已删
- **R89**: `Hook.Kind` 加 `SESSION_IDLE`
- **R419g**: `HookRegistry` 加超时与 fail-closed；`SettingsHooks` 接到引擎
- **R419j**: 本文档重写 —— 删掉 7 个虚构的内置 hook，补上真实存在的两套机制
- **R419v**: 遗留那套（`core.tool.ToolHook` 一族）**删除**；本文档改成「只有一套机制」；
  §5 改成「七个 kind 全部在派发」；门禁 `HookMechanismUniquenessR419vTest` 钉住唯一性
