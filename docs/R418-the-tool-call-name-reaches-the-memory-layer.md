# R418 — The tool-call name reaches the memory layer

## The ask

> **The memory lifecycle's Tier 0 has no production caller.** The
> executor's tool-call observer is the only production source of tool
> names; the engine's `onToolCallObserved` stopped at the session-stats
> bump and never forwarded. The lifecycle's `toolNamesInCurrentQuery`
> stayed empty, and two things died with it:
>
> - **Tier 2 (case extraction)** — its threshold is "tool calls in this
>   query ≥ 1", so an always-empty list meant **no case experience was
>   ever written in production**. The experience store held Strategy
>   records only.
> - **Tier 3's "the same tool was called ≥ 3 times" gate** — dead code,
>   because the list it reads was always empty.

## The defect

Two entry points, almost the same shape:

| | signature | who calls it |
|---|---|---|
| the engine's observer | `AetherCodeEngine.onToolCallObserved(String, double)` | `StreamingToolExecutor`, twice — after each tool result |
| the lifecycle's hook | `MemoryLifecycle.onToolCall(String)` | **nobody** |

The lifecycle's hook is documented as *「Hook called by the tool
executor (or by the engine's tool-name tracker) for every tool
invocation」*. The engine **is** the engine's tool-name tracker. It had
the name in hand and simply did not pass it on.

The observer's body was:

```java
void onToolCallObserved(String toolName, double costUsd) {
    if (sessionStats != null) {
        sessionStats.recordToolCall(toolName);
    }
    if (phaseTracker == null) return;
    ...
}
```

⇒ **The name stopped one line above the memory layer.**

What made this survivable for so long is that the failure has **no
symptom**. Nothing throws, nothing warns, the audit log keeps growing.
The only trace is a number in it:

```json
{"action":"write","kind":"query-end","meta":{"stopReason":"end_turn","toolCalls":"0",...}}
```

`toolCalls` is `toolNamesInCurrentQuery.size()`. It was `0` forever —
not because no tools ran, but because the list was never filled. That
zero is the whole diagnosis: a counter that cannot move is not a
counter, it is a constant.

## The fix — one forward, in the right place

```java
if (memoryLifecycle != null) {
    try {
        memoryLifecycle.onToolCall(toolName);
    } catch (Throwable t) {
        LOG.debug("memory lifecycle tool-call forward failed for {}: {}", toolName, t.toString());
    }
}
if (phaseTracker == null) return;
```

Two decisions inside those seven lines of code:

1. **It sits BEFORE the phase-tracker early return.** The observer's
   first statement after the stats bump was `if (phaseTracker == null)
   return;`. A forward placed after it would make the memory layer's
   behaviour depend on whether a **budget** feature was installed —
   a memory function depending on an unrelated budget function. The
   lifecycle must not care whether this engine tracks phases.
2. **It is wrapped in `try/catch`.** The observer is called from the
   executor's tool loop; a throw here would propagate into the tool
   execution path. The memory layer is best-effort and must not be
   able to break a turn. (The catch mirrors the executor's own
   `toolCallObserver` guard.)

## Where the truth lives

Not in the counters. The counters are downstream of the list.

- `MemoryLifecycle.onToolCall` appends the name to
  `toolNamesInCurrentQuery` and writes an audit row of kind
  `tool-call` carrying `meta.tool`.
- `MemoryLifecycle.onQueryEnd` writes an audit row of kind
  `query-end` carrying `meta.toolCalls` = the list's size.

⇒ **The audit log is the instrument.** If `toolCalls` in a `query-end`
row is `0` on a turn that ran tools, the forward is broken — and the
instrument has been reading `0` the whole time, which is how the
defect was found.

## The gates

### The tests

`aethercode-sdk` `MemoryToolCallWiringTest` — five cases, each driving
the **production entry point** (the engine's observer) and then ending
the query:

| case | asserts |
|---|---|
| `toolCallReachesTheLifecycle` | exactly one CASE experience, body contains `## Tools used`, `file_read × 2`, `grep × 1` |
| `queryWithoutToolCallsProducesNoCase` | **no** case, and the audit's `toolCalls` is `0` — the negative control |
| `nullToolNameDoesNotBreakTheWiring` | a null name is ignored and does not count towards the threshold |
| `engineWithoutPhaseTrackerStillFeedsTheLifecycle` | an engine with **no** phase tracker still feeds the memory layer — pins the ordering |
| `theAuditTrailCountsTheToolCalls` | one `tool-call` row per call, and the `query-end` row's `toolCalls` is the real count, not `0` |

The negative control matters more than the positive case: without it,
the first case would also pass if the threshold had stopped working.

### The revert witness

The tests were run against the tree **with the forward removed**:

```
Tests run: 5, Failures: 3, Errors: 0, Skipped: 0
```

The three cases that depend on the forward went red; the two negative
controls stayed green. ⇒ The suite is **not** vacuously green, and it
pins behaviour rather than implementation.

### The suite

`mvn -o -pl aethercode-sdk,aethercode-memory -am test` — 16 modules,
`BUILD SUCCESS`. `aethercode-core` 1988 tests, `aethercode-sdk` 342,
`aethercode-memory` 352, `aethercode-tools` 516, all green.

## What is still open

The forward was one of **five** places where a comment promised more
than the code did. Four remain:

| promise | reality |
|---|---|
| Tier 3: "at most one LLM call per session" | no per-session one-shot flag exists; `strategyExtractions` is a counter, not a gate ⇒ one successful query can trigger one LLM distillation |
| soft delete: "move to `.trash/`" | the implementation deletes outright; no `.trash` code exists in the module |
| "tombstone after 7 days" | `DEFAULT_TOMBSTONE_DAYS` is stored and has a getter; `runDecayPass` never reads it |
| "throttle by item count" | `Config.decayMaxItems` is never read by the periodic task |

⇒ **A list of promises, checked one by one against the implementation,
is worth more than any single fix** — the four remaining entries cost
nothing to keep and they are all still true.

## Lessons

- **Lesson 1649 — 两个形状几乎一样的入口，一个被调用另一个一次都没有时，
  先查「谁持有名字」而不是「谁应该持有名字」。** 引擎的观测钩子和生命周期的
  钩子签名几乎相同（`onToolCallObserved(String, double)` /
  `onToolCall(String)`），注释还明说生命周期那个是给「引擎的工具名跟踪器」
  调的。⇒ 形状对得上不是接线的证据，**调用图才是**。
- **Lesson 1650 — 一个永远等于 0 的计数器不是计数器，是常量。** `toolCalls`
  在审计里恒为 `"0"`：它不抛异常、不告警、审计照写，**唯一的症状就是那个
  数字本身**。⇒ 「这个计数恒为 0」是断线的最强信号，而「它没变」在没有人
  去看的时候什么都不是。
- **Lesson 1651 — 转发要放在提前返回之前：一个功能不能依赖另一个不相干的
  功能。** `if (phaseTracker == null) return;` 挡在前面时，转发放在它后面就
  让「记不记工具名」取决于「装没装阶段预算跟踪器」。⇒ **记忆层不该知道
  预算器的存在**；守卫的顺序就是依赖的方向。
- **Lesson 1652 — 静默的失败只有一条硬证据：它自己写下来的那个数字。**
  这个洞里没有任何异常、没有警告、没有日志，只有审计行里的一个 0。⇒
  **审计日志是量具**：它记下来的东西恒定，本身就是一个待查的信号。
- **Lesson 1653 — 正向用例旁边必须放一条负对照，并且整套测试要做回退
  验证。** 撤掉转发后 3 红 2 绿（两个负对照本来就该绿）⇒ 红的正是依赖接线
  的那三条。**两次都绿的测试不是证人。**
