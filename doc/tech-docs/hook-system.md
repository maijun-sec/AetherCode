# Hook System

> 工具调用生命周期的拦截点。**本文档描述两套并存的 hook 机制**，
> 它们的接口、调度语义、装配位置完全不同 —— 读这份文档前先看第 0 节。

---

## 0. ★ 两套 hook 机制，别混用 ★

| | **A. 生命周期 hook（活的）** | **B. 工具链 hook（遗留）** |
|---|---|---|
| 接口 | `org.aethercode.hooks.Hook` | `org.aethercode.core.tool.ToolHook` |
| 注册表 | `org.aethercode.hooks.HookRegistry` | `org.aethercode.core.tool.ToolHookRegistry` |
| 所在模块 | `aethercode-hooks` | `aethercode-core` |
| 触发点 | 引擎的**生命周期**（工具调用前后，以及若干引擎级事件） | **一次工具调用**的 pre / deny / post 三段 |
| 装配位置 | `AetherCodeEngine` 构造器 → `Hooks.asPreBridge` / `asPostBridge` → `StreamingToolExecutor` | `AgentRunner`（评测链路）、`ToolTimeoutEnforcer` |
| 用户配置 | `settings.json` 的 `hooks` 块（`SettingsHooks.loadFrom`） | 无 |
| 失败策略 | **超时 5s + 默认 fail-closed**（`HookRegistry.timeoutMs` / `failClosed`） | 无（异常由调用方 catch） |
| 内置 hook | `WriteExistingFileGuardHook`、`PhaseBudgetHook`、`EditErrorRecoveryHook` | **无** |

★ **B 没有任何内置 hook** ★
本文档旧版列过「7 个内置 hook」（`PathSanitizerHook` / `BashSafetyHook` / `PermissionCheckHook` /
`AuditLoggingHook` / `TelemetryHook` / `RedactionHook` / `TruncationHook`）——
**这七个类名在 `src/main` 里一个都不存在**，它们的测试类也不存在。
那些行是凭空写的，本文档在 R419j 把它们删掉，并补上真正存在的东西。

---

## 1. 核心设计（A：生命周期 hook）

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

## 5. ⚠️ 声明了但引擎不派发的 Kind（A10）

`Hook.Kind` 声明 7 个，**引擎实际只派发 2 个**：

| Kind | 引擎是否通过 `HookRegistry` 派发 | 说明 |
|---|---|---|
| `PRE_TOOL_USE` | ✅ | `Hooks.asPreBridge` |
| `POST_TOOL_USE` | ✅ | `Hooks.asPostBridge` |
| `USER_PROMPT_SUBMIT` | ❌ | `SettingsHooks` 能注册，但没人触发 |
| `STOP` | ❌ | 同上 |
| `SESSION_IDLE` | ❌ | 引擎确实有「会话空闲」事件，但走的是 `AppState.fireSessionIdle` / `AppState.SessionIdleEvent`，**不是** `HookRegistry` ⇒ 注册一个 `SESSION_IDLE` 的 hook 不会收到任何东西 |
| `PRE_MODEL_QUERY` | ❌ | 同上 |
| `POST_STREAM_END` | ❌ | 同上 |

★ `Hook.Kind` 上那几段 javadoc 写着「fired by AetherCodeEngine after every
StreamEvent.RunEnd」「fired by the engine just before the chat client is invoked」——
**那是假的**。注释承诺 ≠ 代码兑现（R419j 已改正注释）。

⇒ 用户在 `settings.json` 里声明 `UserPromptSubmit` / `Stop` / `SessionIdle` /
`PreModelQuery` / `PostStreamEnd`，**目前不会触发任何东西**。
`SettingsHooks` 允许注册它们，所以症状是「静默无效」而不是报错。

---

## 6. 遗留的 B：工具链 hook（`ToolHook`）

```java
public interface ToolHook {
    record Context(String toolName, Map<String, Object> input, Map<String, Object> attributes) {}
    record Result(Object output, boolean isError) {
        public static Result ok(Object o)   { return new Result(o, false); }
        public static Result error(Object o){ return new Result(o, true); }
    }

    default List<String> toolFilter() { return List.of(); }       // 空 = 全部
    default Context pre(Context ctx)  { return ctx; }              // 前置
    default Result post(Context ctx, Result result) { return result; }  // 后置
    default Result deny(Context ctx)  { return null; }             // 拒绝 (短路径)
}
```

**3 个回调**：
- `pre(ctx)` — 调用前，可改 ctx.input（返回新 Context）
- `deny(ctx)` — 拒绝调用，返回非 null Result 即短路径，工具不跑
- `post(ctx, result)` — 调用后，可改 result

**调度顺序**（`ToolHookRegistry`）：

| 阶段 | 顺序 | 行为 |
|---|---|---|
| **pre** | 注册顺序 (FIFO) | 第一个 hook 先跑，后续看到前一个的 ctx 变化 |
| **deny** | 注册顺序 (FIFO) | **第一个**非 null deny 短路径，工具不跑 |
| **post** | **反序** (LIFO) | 最后注册的 hook 先看到 result |

**2 个工厂 helper**：`denyIf(predicate, resultFor)`、`transformInput(fn)`。

**约束**：
- Hook 是**纯函数**（无 I/O），可干净组合
- `Context.input` 不可变（构造时 copy），但可被 `pre` 返回新 Context 替换
- `Context.attributes` 可变 — hook 间可传 facts

**谁在用**：`AgentRunner`（评测链路，`aethercode-core/.../eval/AgentRunner`）、
`ToolTimeoutEnforcer`（`aethercode-core/.../tool/ToolTimeoutEnforcer`，**生产零构造点**）。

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
| `ToolHook` | `aethercode-core/.../core/tool/ToolHook.java` | 遗留工具链 hook 接口 |
| `ToolHookRegistry` | `aethercode-core/.../core/tool/ToolHookRegistry.java` | 遗留工具链调度 |

---

## 8. 关键测试

```
aethercode-hooks/src/test/.../HookRegistryR419gTest.java        (超时 + fail-closed)
aethercode-hooks/src/test/.../SettingsHooksR419gTest.java       (settings.json 加载)
aethercode-cli/src/test/.../MainSettingsHooksR419gTest.java     (装配到引擎)
aethercode-core/src/test/.../tool/ToolHookRegistryTest.java     (pre/post 顺序 + filter + deny)
```

---

## 9. 已知 trade-off

| 决策 | 优点 | 缺点 |
|---|---|---|
| Hook 纯函数（A 侧的 `Hook` 允许有 I/O，B 侧不允许） | 可重现，易测 | B 侧不能直接 I/O（要 outside 包装） |
| pre 正序 / post 反序 | middleware onion | 调试栈深 |
| `CopyOnWriteArrayList` | 读无锁 | 写 O(N) 复制 |
| `deny` 短路径 | 0 cost | 必须 `pre` 跑完才能 deny |
| `attributes` mutable | 跨 hook 通信 | 易滥用（耦合） |
| Hook 异常吞掉 | 不破循环 | 调试难 —— R419g 起 PRE 侧改为 fail-closed，不再吞 |
| 一个 kind 只取第一个 `ContinueWithResult` | 无歧义 | 多个 hook 想改写结果时只有先注册的那个生效 |

---

## 10. 关键 round 引用

- **R141**: 引入 `ToolHook` + `ToolHookRegistry`（B 侧）
- **R151**: RedactionHook + TruncationHook —— ★ **这两个类从未存在**，文档 R419j 已删
- **R89**: `Hook.Kind` 加 `SESSION_IDLE`
- **R419g**: `HookRegistry` 加超时与 fail-closed；`SettingsHooks` 接到引擎
- **R419j**: 本文档重写 —— 删掉 7 个虚构的内置 hook，补上真实存在的两套机制
