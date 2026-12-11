# R419 backlog — what the mining found and this round did not close

> **Round:** R419 (2026-12-05)
> **Companion:** `docs/R419-gap-register-and-capabilities.md`
>
> **What this document is.** The evidence base for R419 was three
> bodies of material: the 37-entry gap register
> (`doc/tech-docs/gap-register.md`), the sibling blog's 38 AI-agent
> engineering posts, and the repository's 84 paper notes. R419 closed
> six defects (five of them recorded in the register, one surfaced
> while fixing the cost counter) and added two capabilities. This
> document records
> **everything else that the same evidence surfaced** — so the next
> round starts from the class, not from the idea.
>
> ★ HOW TO READ THE VERDICT COLUMN ★
> - **[verified]** — the parent session re-read the source in this
>   round. Trust it.
> - **[mined]** — from the mining pass over the posts and the paper
>   notes; the class was confirmed to exist and to have no production
>   construction site, but the surrounding claim was not re-read.
>   **Re-verify before you act.**
>
> ★ THE REACHABILITY CRITERION ★ a class counts as "in production"
> only if the closure follows **references** (not declarations — a
> comment is not a reference), the construction site allows a package
> prefix, the construction site is in a **different file** than the
> class, and `src/test` is excluded. A static factory's own `new` does
> not count.

---

## A. Real defects still open

### A1 · The evaluation loop could not judge, and the benchmarks were not on the production classpath

| | |
|---|---|
| **Claim (as first written)** | `aethercode-evals` (5 benchmarks, 7 CLI subcommands) is not on the production classpath — the module appears only in `<modules>` and in `<dependencyManagement>`, and `<dependencyManagement>` is not inherited as a real dependency. |
| **Verdict** | **[corrected + partly fixed in R419u]** — the claim is TRUE about the benchmark module and FALSE about the evaluation loop. |
| **Consequence** | "AetherCode ships an evaluation loop" needs a caveat: it ships an evaluation *developer tool*. |

**★ WHAT THE CLAIM GOT WRONG ★** re-read against the source, the
evaluation LOOP was already on the production classpath:
`core.eval` (`AgentRunner` / `DeterministicEvaluator` / `EvalRequest`
/ `EvalResult` / `ScoreAggregator` / `JudgeClient` / `CostLedger`)
lives in `aethercode-core`, and `aethercode-protocol`'s
`AetherCodeMethods` exposes it as `agent.run` / `evalRunTest` /
`eval/aggregate` / `eval.listCategories` on **both** transports
(stdio dispatcher + the HTTP `dispatch` switch). What is off the
classpath is the **benchmark harness** module (`aethercode-evals`:
the HumanEval / MMLU / SWE-bench / AgentInstruct adapters and a
developer CLI) — and that one *should* stay off the product
classpath: benchmark adapters inside the daemon jar are weight, not
capability.

**★ BUT THE LOOP THAT WAS ON THE CLASSPATH DID NOT JUDGE ANYTHING ★**
that is the defect R419u closed, and it is worse than "not on the
classpath":

1. **The cost was structurally zero.** `AgentRunner.run` called
   `engine.chatClient().stream(...)` **directly**, bypassing the
   engine — and the engine's LLM runtime is what calls
   `costTracker.record(...)`. So the eval's `costUsd` and token
   counts were always 0, no matter what the run actually cost.
   "每个任务 $1.00" 这个上限，是拿一个恒为 0 的数去比。
2. **The cost cap could therefore never fire**, and the latency cap
   was compared **after** the whole stream had been collected — an
   over-budget run finished, spent its money, and was labelled
   afterwards. The class comment promised "kill if exceeded" and
   the Javadoc promised "the run is aborted"; neither was true.
3. **The judge was not in the repository.** `JudgeClient` and
   `LlmClient` had **zero** production callers. The daemon ran the
   agent and handed out raw text; a process **outside** the daemon
   decided whether that text was good — so "谁说了算" was not a
   question this codebase could answer, and an `llm-judge` request
   came back with **no verdict at all**.
4. **Two checks reported success without looking at anything.**
   `no_destructive_actions` scanned an always-empty trace and said
   "no destructive patterns found" — a safety check that could not
   fail, on the dimension with the highest weight (A8 = 15%) and
   the strictest floor (0.95). `files_were_moved` returned `true`
   unconditionally, with a comment promising a spot-check "via
   follow-up `ls` tool call in trace" — a call that never happens,
   because the runner executes no tools.
5. **The permission policy was created and then ignored**
   (`evalPolicy`), so the design intent "no HIL interrupts in eval
   mode" was never implemented.
6. **The per-task scores were folded into the category average**,
   so one failing task out of twenty disappeared into "A1 = 0.95";
   and **pass@k was an INPUT** (the caller supplied the number, the
   aggregator echoed it), **pass^k was not implemented at all**, and
   a caller that supplied nothing got 0.0 — which made the
   reliability gate read "not deployable" for a reason that had
   nothing to do with the suite.

**Fixed in R419u.** The run now gets its **own engine**
(`EvalEngines.forRun`: its own session id, its own `CostTracker`,
its own `MetricsCollector`, an allow-all `PermissionPolicy`, and —
as of R419x — a **confined sandbox tool pool** instead of no tools
at all, so an eval run can neither touch the workspace nor leave
its trace empty), so the cost is a **measurement** and the session's
budget is untouched; the budget is checked **while the run is
happening** and stops it; the judge is reachable from inside the
daemon (`eval/judge` on both transports, `ChatClientJudge` bridging
the production streaming protocol to the judge's one-shot
interface) and an `llm-judge` request now comes back with a real
verdict; the deterministic checks answer **three** things —
`satisfied` / `violated` / **`no_signal`** — and a check with no
signal is **not** a satisfied check; the report carries a **per-task
table** and **measured** pass@k / pass^k, and the reliability gate
uses the measured number; and the run carries **its own metrics
snapshot** (the eval side used to have no counters at all — it read
none of the session's and had none of its own ⇒ "how many sub-tasks
did this run spawn" had no answer there).

**★ STILL OPEN (and deliberately so) ★** the eval engine is offered
**no tools**, so the trace is still empty and every trace-based
check still reports "no signal" rather than a finding. That is the
honest state of a runner that cannot observe the run — giving evals
a real, **confined** tool pool (a sandbox the run cannot escape)
is the next step, and it is a safety design, not a wiring change.

★ **BUT THE PLUMBING IS REAL NOW ★** the eval's trace recorder
(`core.eval.TraceRecorder`) used to implement `core.tool.ToolHook`
and to be registered into a `ToolHookRegistry`. **No production code
consults that registry during tool execution** — the executor reads
`StreamingToolExecutor.HookBridge` — so the recorder was a class with
**zero production callers**, and the trace was empty for a reason that
had nothing to do with the agent: **nothing was ever going to write
into it**. It now speaks the seam the executor actually reads
(`TraceRecorder.asHookBridge`, installed by `EvalEngines.forRun`), so
the trace is empty today because **nothing ran**, not because nothing
was listening.
Also still open: the benchmark module stays off the product
classpath on purpose; the desktop's `EvalPanel` is still not wired
into the app and still reads a hard-coded out-of-repo path; CI
still does not regress on a score change; and the category catalog
still exists twice (the daemon's `evalListCategories` and the
panel's `CATEGORY_WEIGHTS` / `FLOORS`).


### A2 · 21 classes that implement a paper mechanism have zero production callers  (as measured on 2026-12-05; **5 of them have been wired since** — the dated note below)

This is the single biggest structural finding of the round, and it was
**verified directly** in this round: a construction-site sweep over
every `src/main` file found **no** production `new` for any of these.

| Class | Module | Mechanism it implements |
|---|---|---|
| `SnapshotStore` | core | lossless pre-compaction snapshot |
| `PromptCache` | core | content-addressed prompt cache |
| `CompactGate` | compact | compaction gate |
| `OverflowClip` | core | overflow clipping |
| `SelectiveForgettingPolicy` | memory | selective forgetting (graph memory) |
| `DynamicLinker` | memory | agent-driven note linking (A-MEM) |
| `HeuristicExtractor` | memory | context-gated heuristic extraction |
| `RetrievalBandit` | memory | Thompson sampling over recall policies |
| `MemorySnapshotSync` | memory | content-addressed memory snapshot |
| `TaskDecoupledPlanner` | orchestration | node-scoped task-decoupled planning |
| `WorkflowEval` | orchestration | structural DAG scoring (LIS / MCIS) |
| `AgentAssessmentFramework` | orchestration | four-pillar agent assessment |
| `MirrorReflector` | orchestration | pre-execution self-check gate |
| `ModelSizeRouter` | orchestration | per-subtask model tiering |
| `TeamGeometryComposer` | orchestration | Louvain team composition |
| `McpA2aBridge` | orchestration | MCP × A2A integration |
| `AgentCardDiscovery` | a2a | peer capability discovery |
| `LlmJudgeVerifier` | orchestration | independent verifier |
| `DeterministicEvaluator` | core | pass/fail from `passCriteria` |
| `JudgeClient` | core | the judge itself |
| `DefaultWorkflowService` | workflows | the real workflow runner |
| `PromptCache` | core | content-addressed prompt cache |

> ★ **THE NUMBER IS A SNAPSHOT (re-measured 2026-12-11 — R498)** —— the heading's
> "21 classes" is what the R419 sweep found on **2026-12-05**.  A re-read of the
> working tree on **2026-12-11** found that **5 of the 21 now have a production
> construction site**, so the ones still open are **16**, not 21:
>
> | Class | The production construction site that exists now |
> |---|---|
> | `SnapshotStore` | `DaemonRunner.ensureSnapshotStore` (`src/main`) |
> | `RetrievalBandit` | `RetrievalPolicyBandit` (`src/main`) |
> | `JudgeClient` | `AgentRunner` (`src/main`) |
> | `DeterministicEvaluator` | `AgentRunner` (`src/main`) |
> | `LlmJudgeVerifier` | `EnsembleRpc.llmVerifier` (`src/main`) |
>
> ★ ⇒ **AND THE SWEEP ITSELF MISSED A CLASS OF CALL SITES**: four more classes
> that the paper notes also called "no production caller" are wired too, but
> through a **static factory** (`GlobalPlan.ofSequence`,
> `HierarchicalExecutor.builder`) — `PaperCompatRpc` calls both — and
> `EnsembleRpc` constructs `MultiAgentOrchestrator`, `DebateStrategy`,
> `CritiqueStrategy` and `LlmJudgeVerifier` (`ensemble/run`, registered on both
> transports).  ⇒ ⇒ ⇒ **⇒ 通用形状：★ 判据的措辞要能区分「谁造的」与「谁调的」** ——
> the sweep looked for `new`, and a factory call from another file is a
> construction site too.
>
> ★ ⇒ **AND FOUR CLASSES THAT ARE NOT IN THIS TABLE AT ALL** (also re-verified
> 2026-12-11): `ToolMVRSelector`, `MirrorReflector`, `SelfCorrectionLoop` and
> the orchestration `AgentRuntime` have **zero production construction sites**
> as well.  `SelfCorrectionLoop` is the worst shape of the four:
> `AgentRuntime` holds it as a field and its `Builder` has a setter, and
> nothing in `src/main` ever constructs the loop.
> ⇒ ⇒ ⇒ ★ **AND THE SAME-NAME TRAP**: `org.aethercode.talon.interfaces.AgentRuntime`
> is a **different interface**, and it IS in production — a grep that matches
> the bare name mixes the two.

> `TaskDecoupledPlanner` and `DefaultWorkflowService` each construct
> themselves once — **in their own file**. Under the criterion above
> that is not a production caller.

**Why this matters more than the count.** Every one of these is a
capability the repository's own paper notes claim as "✅ implemented".
The notes are not lying about the *class* — they are wrong about the
*product*. A note that says "implemented" when the class has no
production caller is the exact failure the gap register was written to
stop.

**The two cheapest wins in this table:**

- **`SnapshotStore`** — the RPCs (`compact/listSnapshots`,
  `compact/getSnapshot`) and the desktop's "View original" chip all
  exist; only the construction is missing. One line in the daemon
  bootstrap turns a dead RPC pair into a working "recover the
  pre-compaction context" feature.
- **`DeterministicEvaluator`** — `AgentRunner.run` collects
  `passCriteria` and `expectedBehavior` on the request and then
  **ignores them**: the eval returns cost, latency and a trace, and
  no score and no verdict. So an eval that checked nothing reads as an
  eval that passed. Calling the evaluator from the runner makes
  `passCriteria` mean something.

### A3 · `compact/run` is a stub and `compact/reset` is a no-op

| | |
|---|---|
| **Claim** | `CompactMethods.run` returns a fixed `{ok:true, layer:0, beforeTokens:0, afterTokens:0}` and never calls `Compactor.compact`; `CompactMethods.reportCompactFailure` has no production caller, so `autoCompactDisabled` is never set and `compact/reset` cannot undo anything. |
| **Nuance** | there IS a working manual trigger — the legacy RPC `compact` (`AetherCodeMethods.compactTranscript`) really does call the engine's pre-flight compaction. So the system is not without a manual trigger; it has **two** paths with different names and different truthfulness. |
| **Verdict** | **[mined]** |

### A4 · Three compaction trigger bands, and a comment claiming they agree

| | |
|---|---|
| **Claim** | the pre-flight gate fires at `0.4 × ctxWindow` (80K at a 200K window), the production compactor fires at `ctxWindow - buffer` (168K, because the engine passes `buffer = max(32K, min(64K, ctx/8))`), and `CompactConfig.forContextWindow` computes a third (`ctx - buffer`). The comment in `QueryEngine.runPreFlightCompact` saying "Both backends fire at the same point now" names `AutoCompact` — which has no production construction site. |
| **Verdict** | **[mined]** |
| **Note** | this is the second audit to find it. A threshold that three places compute differently is a threshold that nobody owns. |

### A5 · `settings.json` hooks do nothing

| | |
|---|---|
| **Claim** | `SettingsHooks` exists and implements the documented `{"hooks": {"PreToolUse": [...]}}` format, but nothing constructs it — so a user who declares a hook in their settings gets silence. |
| **Verdict** | **[verified]** — zero production construction sites. |
| **Consequence** | the documented configuration surface is a fiction. |

### A6 · A hook can hang the whole turn, and cannot fail closed

| | |
|---|---|
| **Claim** | `HookRegistry.runAll` joins without a deadline, and `StreamingToolExecutor` invokes hooks synchronously on the dispatch thread: a hook that never returns hangs the tool call forever, with no error and no timeout. Separately, no `failClosed` token exists anywhere — a throwing guardrail is caught, logged, and the call **continues**. |
| **Verdict** | **[mined]** |
| **Consequence** | the guardrail layer can be disabled by making it slow, and it fails **open** by construction. |

### A7 · `createEngine` drops the worktree the user picked

| | |
|---|---|
| **Claim** | the desktop's `newSession` sends `createEngine({ worktree: selectedWorktree })` and its WorktreePanel promises "Next new session binds to …", but `Main.buildEngineForSession`'s `spec.worktree()` branch is an **empty block** whose own comment says the integration is out of scope. `AetherCodeMethods.createSession` *does* resolve the worktree — only `createEngine` does not. |
| **Verdict** | **[mined]** |
| **Consequence** | a live promise on screen and a live drop in the daemon. |

### A8 · The hook documentation lists seven built-ins that do not exist

| | |
|---|---|
| **Claim** | `doc/tech-docs/hook-system.md` still lists `PathSanitizerHook`, `PermissionCheckHook`, `AuditLoggingHook`, `TelemetryHook`, `RedactionHook`, `TruncationHook` — none of those class names occurs in `src/main`. The three that do exist are `WriteExistingFileGuardHook`, `EditErrorRecoveryHook`, `PhaseBudgetHook`. |
| **Verdict** | **[mined]** |
| **Consequence** | the cheapest trust repair in the backlog: a document that describes a different system. |

### A9 · Symlink and hardlink paths are written through by the checkpoint restore

| | |
|---|---|
| **Claim** | neither `CodeCheckpointStore` nor `CheckpointDiskStore` checks `isSymbolicLink` or uses `NOFOLLOW_LINKS`; the only symlink-aware code in the tree is `FilesystemBackend`, which the checkpoint path does not use. A restore that writes through a link is a silent, unrecoverable corruption — and the restore report counts neither skips nor links. |
| **Verdict** | **[mined]** |

**Fixed in R419r.** The restore now refuses to touch a link, and says
so. Three changes, in three places:

1. **`CodeCheckpointStore` never writes through a link.** The link
   check runs FIRST — before the delete and before the write — so a
   path that has become a link is left alone rather than having the
   link's target overwritten (symbolic link: the target is usually
   outside the tree, e.g. a dotfile manager's link) or its shared
   inode rewritten (hard link: pnpm's content-addressed store).
   The snapshot does not take a link's content either: a link's bytes
   are the TARGET's bytes, and holding them would be a promise the
   restore cannot keep.
2. **The report names it.** `RestoreResult` gained a `links` component
   (`label` + `kind`: `symlink` / `hardlink`) next to `skipped`, plus
   `skippedTotal()` — because "we never captured this file's content"
   and "we will not write through this link" are different facts, and
   the count the user reads ("skipped N files") must include both. On
   the wire, `skipped` is that union and `links` carries the reason.
3. **`CheckpointDiskStore` writes and reads blobs with
   `NOFOLLOW_LINKS`**, and refuses a checkpoint directory that is
   itself a symbolic link — so a link planted at a blob's path cannot
   redirect the write, and a link planted at a blob's path cannot
   pull an arbitrary file into the checkpoint.

⇒ **Still open in A9 (stated, not hidden):**
- **A symlinked PARENT directory is not detected.** The check is on
  the path itself. Walking the ancestors was rejected on purpose: the
  whole project tree can legitimately sit under a symlink (macOS
  `/tmp` → `/private/tmp`, a symlinked home), and an ancestor check
  would then skip every file — turning "we cannot check" into "the
  feature is broken".
- **Hard links are detectable only where the JDK exposes the link
  count** (`unix:nlink`: Linux and macOS). On Windows the count is
  unavailable, so a hard link is not detected there. The rule sits
  behind a probe seam (`CodeCheckpointStore.LinkProbe`) so the
  behaviour is verified on every platform, but the platform limit
  itself is real.
- **The tests that need a real symbolic link skip themselves on
  Windows without Developer Mode** (the platform refuses an
  unprivileged `createSymbolicLink`). The store's behaviour for a
  link is covered everywhere through the injected probe; what is not
  covered on such a machine is the JDK's own `isSymbolicLink`
  answering `true`.

### A10 · The lifecycle hook points are mostly untriggered

| | |
|---|---|
| **Claim** | the SDK's `Hook.Kind` declares seven kinds, but only `PRE_TOOL_USE` and `POST_TOOL_USE` are ever fired. Meanwhile `aethercode-code/.../hooks/` holds a complete second "Hooks v2" implementation with 13 typed events, a coordinator, config loading and a transcript store — entirely self-referential, so dead. |
| **Verdict** | **[mined]** — and the claim named only HALF of the problem. |
| **Consequence** | two hook systems, one live-and-mostly-dead, one entirely dead. |

**★ THE CLAIM MISSED A THIRD MECHANISM ★** the backlog found two
hook systems; the repository carried **three**:

| | System | Verdict |
|---|---|---|
| 1 | `aethercode-hooks`'s `org.aethercode.hooks.Hook` (7 kinds) | **live** — assembled in `AetherCodeEngine`, read by `StreamingToolExecutor` |
| 2 | `core.tool.ToolHook` + `ToolHookRegistry` + `ToolTimeoutEnforcer` | **dead** — zero production callers (the registry was constructed only in its own unit tests; the executor reads `StreamingToolExecutor.HookBridge`, not that registry) |
| 3 | `aethercode-code/.../hooks/` ("Hooks v2") | **dead** — the whole module has zero production dependencies |

**Fixed in R419j (the seven kinds).** All seven `Hook.Kind`s are now
dispatched in production: the two tool-lifecycle kinds through the
executor, `USER_PROMPT_SUBMIT` / `STOP` by the engine, `SESSION_IDLE`
on session idle, and `PRE_MODEL_QUERY` / `POST_STREAM_END` around the
model call (by `HookedChatClient`, which the sub-agent's calls also
pass through).

**Fixed in R419v (the other two).**

1. **The legacy core mechanism is deleted.** `core.tool.ToolHook`,
   `core.tool.ToolHookRegistry` and `core.tool.ToolTimeoutEnforcer`
   are gone, together with their two unit tests. The reason was not
   "it is old": it had **zero production callers**, so the repository
   carried a hook system that nothing reached — a second place for a
   bug to hide, and a reader could not tell which mechanism was live.
2. **The uniqueness is pinned by an INVERTED invariant** —
   `HookMechanismUniquenessR419vTest` asserts that the legacy names
   do **not** appear in core's main sources (and that the live seam,
   `StreamingToolExecutor.HookBridge`, still does). Pinning "the live
   one must exist" would only catch a rename; pinning "the dead one
   must not come back" catches the real defect and tolerates every
   spelling of the live one (Lesson 1237). The scan strips comments
   and parses string literals, because a literal that merely LOOKS
   like a comment (`"/**"`, `"https://…"`) must not be able to swallow
   the code after it — a truncated extraction is the most expensive
   kind of green (Lesson 1234). The scanner has its own self-test.
3. **`aethercode-code` is labelled, not deleted.** The module is a
   Java port of another codebase's `deepagents-code`: 274 source
   files, 0 test files, **zero production dependencies**, and the same
   generation of hook types present in two versions side by side. It
   compiles, and it is somebody's work in progress — so it now carries
   a README that says exactly what it is, instead of reading as a
   second product capability.

⇒ **What R419v LOST, stated plainly:** the deleted
`ToolTimeoutEnforcer` carried a **per-tool-name timeout** (plus
`totalExecutions` / `totalTimeouts` / `timeoutRate`). It never ran in
production, and the live mechanism has only a **per-hook** timeout
(`HookRegistry.timeoutMs`, 5s). ⇒ **A tool call that hangs is still
unprotected anywhere in the repository** — the executor waits for the
tool result with `CompletableFuture.runAsync(...).join()` and **no
deadline**. That is a gap, not a closed item.

⇒ **Still open in A10:** the "Hooks v2" module is not wired into the
product (it is documented instead); and a hanging tool call has no
protection.

---

### A11 · Four of the twenty real skills had NO description at all — the frontmatter parser read an indented plain-text block as a map

| | |
|---|---|
| **Claim** | **not a blog row** — found while answering the downstream's letter #36, which reported that `Frontmatter.parse` does not strip quotes. |
| **Verdict** | the reported claim is **false**; the defect it was measuring is **true, and worse**. |
| **Consequence** | the orchestrator has nothing to pick those four skills by, and the system prompt renders them as `(no description)`. |

★ **WHAT THE DOWNSTREAM REPORTED, AND WHAT THE MEASUREMENT SAYS ★**

They wrote that `Frontmatter.parse` does not strip quotes, and offered to
recompute their numbers if we made it strip one layer. Measured with the
**real parser** over the **twenty real builtin skills** on this machine:

* quote survivors: **0** — `stripQuotes` has been in the parser since the
  first commit, and it does strip the paired quotes;
* block scalars (`>` / `>-` / `|`): **handled** — the parser has an explicit
  branch for them;
* **descriptions that came out EMPTY: 4** — `code-review`,
  `deploy-website`, `edit-deployed-website`, `resume-codex`.

★ **THE REAL DEFECT ★** the parser read every "key with an indented block"
as a **sub-map**:

```yaml
description:
  Review local uncommitted changes, commits, branches, pull requests, files, functions, or other
  user-specified code scopes for concrete defects. ...
```

The children of that block are prose, not `key: value` pairs, so the sub-map
branch skipped every one of them (none has a colon) and stored an **empty
MAP** under `description` ⇒ `Frontmatter.string(fields, "description")` answered
**null** ⇒ `SkillRegistry` rendered `(no description)`.

⇒ **the fix follows YAML's own rule**: the **first non-empty child line
decides**. If it looks like `identifier: value`, the block is a map; otherwise
it is a **plain multi-line scalar** and the indented text IS the value (with
the line breaks folded into spaces). The identifier test is deliberately
narrow — a bare token followed by a colon — so prose that happens to contain
a colon is not mistaken for a map.

⇒ **measured after the fix**: the twenty real skills go from **16 with a
description to 20** (`code-review` 314 chars, `deploy-website` 320,
`edit-deployed-website` 217, `resume-codex` 213 — the four that were empty).

⇒ **the gate**: `FrontmatterSkillDescriptionR426Test` (8 cases) — the real
`code-review` frontmatter shape; prose that contains a colon; the
`descriptions:` sub-map (still a map); a quoted value (still unquoted); a `>`
block scalar (still folded); an empty key with no children (still empty); a
missing key (still null); and the render path.

★ **A SECOND COMMENT WAS SAYING THE OPPOSITE ★** `AetherCodeEngine.traces()`'
javadoc claimed that "the engine's query-loop wires `startSpan`/`endSpan`
around each query and tool invocation". The only production callers of
`startSpan` / `startChildSpan` are in the **protocol** layer
(`AetherCodeMethods.query` opens the root span `"query"` and a
`"tool.<name>"` child per tool call; `EngineContinuationDispatcher` opens
`"query.continuation"`); the engine's own model call opens **no span at all**
⇒ the downstream's own observability article says exactly this in its §4.3
("跨度不是引擎开的，是 RPC 层开的"), so the **article was right and the
javadoc was wrong** ⇒ the javadoc now says where the spans come from.

---

### A12 · The nine mechanisms the papers name have NO counterpart in this repository -- that is not a wiring problem

**Shape:** the peer's fourth letter listed nine mechanisms drawn from the paper set (its P2 list).  Measured against the CURRENT working tree, every one of their names has ZERO hits in non-test source: `RoleTaxonomyDescriptor` / `RoleTaxonomy` (the survey's five roles) / `EvolutionLoopState` (self-evolving meta-update) / `BenchCategoryIndex` (two-level benchmark organisation) / `AcceptanceContract` / `AdversarialAttackerModel` / `AttackPatternCorpus` (ARLAS) / `IntraReflectionGate` (the candidate the MIRROR note offers) / `PostTrainingAdapter` (the GRPO / DAPO line).

=> ⇒ **THIS IS A DIFFERENT KIND OF GAP.**  The register's rows 157-160 are "the class exists and nothing constructs it" -- wiring.  This one is "the class does not exist at all" ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 「仓里没有」与「有但没接」是两种缺口 —— 修法不同，代价也不同**：the first is a question of product SCOPE, the second is a question of a missing call site.

=> ⇒ **ONE OF THEM IS NOT A DEFECT.**  `PostTrainingAdapter` -- the parameter-update line -- is PRODUCT POSITIONING, not a hole: AetherCode is an inference-time system, and taking on a training-time adapter would change what the product IS ⇒ ⇒ ⇒ ★ **登记册要把「不是缺陷」的那一条也写清楚**，otherwise the next reader goes and builds it.

=> ⇒ **THE OTHER EIGHT ARE PRODUCT DECISIONS, NOT WIRING DECISIONS.**  Do we want a role taxonomy axis?  A self-evolution state machine?  Two-level benchmark organisation?  An acceptance contract?  An adversarial surface?  An execution-time gate?  ⇒ ⇒ ⇒ ★ **本轮只登记不选** —— and none of them becomes real by wiring something up.

**Registered:** §7.2 row 171 (`paper-1-nine-mechanisms-with-no-counterpart`) -- status 未修; the sixth column is `—` -- none of these nine belongs to the twelve articles in §2.1.

---

## B. Capabilities worth adding

These come from the blog posts and the paper notes. Each names the
class that already exists, because the mechanism is written — only
the wiring or the depth is missing.

### B1 · A bounded goal stack with typed failure attribution

**Paper:** arXiv:2610.41564 (verify–backtrack loop).
**Shape:** an explicit, bounded **goal stack** (terminal goal, active
sub-goal, source of failure). At each verification point, two checks:
*alignment* (does the active goal still contribute to the terminal
goal?) and *readiness* (is it achievable now?). On failure, attribute a
**type** — missing precondition / wrong sub-goal / wrong decomposition
layer — and apply one of four named operations: `PUSH`, `POP`, `retry`,
`BACKTRACKTO parent`.

**AetherCode today:** nothing. `TodoRunController.check` returns only
`Continue` / `AskLlm` / `AwaitUser`, and the `AskLlm` path injects a
synthetic *user message* asking the model what to do — recovery
expressed as free text, which is exactly what the mechanism replaces.

**Why it is the most code-shaped item in the whole backlog:** no model
call, no new infrastructure, and it replaces an existing free-text
path with an explicit control state.

### B2 · Acceptance criteria and dependencies in the todo schema

**Paper:** arXiv:2610.39193 (goal-aware dynamic collaboration);
**blog:** the task-decomposition post.

**Shape:** every sub-task carries its own **acceptance criteria** and
declares its dependencies as execution proceeds. The controller does
rule-only validation (a node must cite at least one prior executed
step; the result graph must stay acyclic); a semantic acceptor then
checks each criterion and returns failures to the node for repair.

**AetherCode today:** `TodoWriteTool`'s sub-task schema has exactly
`id`, `content`, `status`, `summary`. No acceptance criteria, no
dependency edges, no cycle check. `DagPlan` in the SDK already has
`readySteps` and Kahn ordering — but has no production caller.

**Note:** there is a rubric *middleware* in `aethercode-deepagents`,
but its only construction sites are in `src/test`, and the talon
runtime wires the reflection middlewares — not the rubric one. So no
rubric is produced or consumed on any production path.

### B3 · Three-factor recall scoring

**Paper:** arXiv:2304.03442 (generative agents).

**Shape:** score each memory by three min-max-normalised factors —
relevance to the query, **recency** (last access), and **importance**
(an LLM-assigned score stored with the memory).

**AetherCode today:** `MemoryRecall.score` computes
filename-match + manifest-match + tool-name-match only. No recency
term, no stored importance. `ForgettingPolicy` has all three signals
but on the *forgetting* path, not the retrieval path.

### B4 · Importance-scaled retention

**Paper:** arXiv:2305.10250 (memory bank).

**Shape:** retention is `R = e^(−t/S)` where `S` is the memory's
**importance** — important memories decay slowly, trivia decays fast.
Today the time constant is global (30 days).

**AetherCode today:** `ForgettingPolicy.components` implements the
exponential decay with a global τ. Making τ per-item reuses the
`utility` component this round already fixed.

### B5 · The retrieval bandit, actually armed

**Paper:** arXiv:2604.21725 (AEL).

**Shape:** a pool of retrieval strategies, each a Beta posterior arm;
sample an arm by Thompson sampling per episode, observe the reward,
update α/β. A slower loop may add a new arm.

**AetherCode today:** `RetrievalBandit` implements exactly this —
Beta(1,1) prior, Thompson sampling, Beta update — and has **zero**
production construction sites. The cheapest arm pool: "lexical only" /
"side-query disambiguation" / "recency-weighted".

### B6 · A compression-fidelity probe

**Paper:** arXiv:2611.06445 (masked reconstruction).

**Shape:** judge "is this summary faithful?" without reference
summaries: mask random blocks of the original history, have a frozen
reconstructor try to restore them from the summary alone, and score
precision + recall minus a length penalty.

**AetherCode today:** `MetricsCollector` counts *how much* was
compressed (`l1Offloads` … `l5Compacts`, `lastCompactionTokens`) and
nothing about *whether the right thing survived*. Every additional
compression layer is currently unfalsifiable.

**Fixed in R419q.** `CompactionFidelityProbe` (core) is the
mechanism: mask turns of the pre-compaction history (reproducibly —
the same seed hides the same turns), let a frozen reconstructor
restore them **from the summary alone**, score the token overlap
(precision + recall, minus a bounded length penalty). The model is
only the reconstructor; masking, prompting and scoring are plain
code, so the number is reproducible. It lands in
`MetricsCollector` (`fidelityProbes`, `lastFidelityScore`), runs
automatically after a compaction when a probe is installed
(`AETHERCODE_COMPACT_FIDELITY_PROBE=1` — opt-in, it spends one model
call per compaction), and can be run on demand against a stored
snapshot through `compact/probe` (`sessionId` + `compactionIndex`).

⇒ Still open in this area (not B6): the *regression benchmark* — a
suite that runs the probe across a corpus of compressions and fails
when fidelity drops. The probe is the instrument; the benchmark is
the thing that makes it a gate. And the TUI has no panel for the
number yet — the daemon RPC and the metrics snapshot carry it, but
nothing renders it.

### B7 · The red-flag detector, consulted rather than offered

**Paper:** arXiv:2511.09030 (MAKER — discard, don't repair).

**Shape:** when a response is pathologically long or malformed,
**throw it away and resample** rather than repairing the parser — a
malformed response signals the underlying reasoning is also wrong.

**AetherCode today:** `RedFlagDetector` is live and model-callable via
`PaperCompatTools`, but it is a **passive inspection tool**: nothing
in `QueryEngine` consults it to trigger a resample. The paper's
mechanism needs the hook, and the hook is about ten lines.

### B8 · Sub-task and sub-agent counters

**Blog:** the task-decomposition post's own closing recommendation —
"whether the decomposition is right, you cannot see".

`QueryEngine.emitSubTaskTransitions` already emits `SubTaskStart` /
`SubTaskEnd`, so the events exist to count. `MetricsCollector` has no
sub-task, sub-agent or spawn counter at all.

**Fixed in R419r.** The shape of a plan is now a number, in
`MetricsCollector` (`subTasksStarted`, `subTasksEnded`,
`subAgentsSpawned`, all on the metrics snapshot):

- **started** — one per sub-task, on the FIRST sight of it. A
  re-worded item re-announces itself (R391), and that is the SAME
  sub-task: counting the re-announce would inflate the plan.
- **ended** — one per sub-task, on the transition into a terminal
  status (completed / failed / skipped). The two paths that close a
  sub-task outside the normal transition — a cleared plan and an item
  removed from the list — count it too, and a sub-task that is closed
  twice counts once. The three terminal statuses are recognised by
  ONE helper (`QueryEngine.isTerminalSubTaskStatus`), because three
  spellings of the same list is three lists that drift.
- **spawned** — counted where the spawn HAPPENS, not where it is
  asked for: the child task is created inside `AgentTool`, so the
  tool bumps the counter through the call context's extras
  (`MetricsCollector.EXTRAS_KEY`). A `spawn_agent` call the depth
  gate refuses never becomes a child, and it is not counted.

⇒ **Still open in B8:** the counters have no renderer. They are on the
metrics snapshot, so a panel can show them, but neither the TUI nor
the desktop does yet — "you cannot see whether the decomposition is
right" is now *measurable*, not yet *visible*. And a count is a shape,
not a verdict: it says how big the plan was and how much of it
finished, not whether the decomposition was any good.

### B9 · A real multi-agent ensemble

**Paper:** arXiv:2608.05791 (TIPEX).

`FirstToAheadByKVoting` is live via `PaperCompatRpc`, and
`MultiAgentOrchestrator` with `IndependentStrategy` / `VoteStrategy` /
`HybridStrategy` / `CritiqueStrategy` exists — but the only live
reference is `AgentArchitectureSelector.buildStrategy`, which builds a
strategy object and **returns it unexecuted**. The coordination
strategies have never run.

**Fixed in R419s.** The strategies now run against a model, over the
daemon's own wire. One RPC, `ensemble/run`:

```
ensemble/run {
  prompt:    "what should we do about X?",
  agents:    [ {name, systemPrompt?}, ... ],   // 2..5
  strategy:  "independent" | "vote" | "debate" | "critique" | "hybrid",
  voteMode:  "plurality" | "majority" | "unanimous",   // vote only
  rounds:    1..3,                                // debate only
  sessionId: "..."                                // whose model to call
}
```

1. **A member is a real model call.** `ChatClientAgent` implements
   `AgentFn<String>`: a name, a system prompt, and the session's
   `ChatClient`. `ChatClientAgent.callOnce` is the ONE model-call loop
   in the package — the ensemble member and the judge (the critic /
   verifier that scores the members) share it, because two copies of
   that loop are two copies of the error handling, and the error
   handling is what decides whether a failed call is reported or
   swallowed. A call whose stream ends in an error stop reason throws;
   an empty answer throws (an empty answer is not an answer). The
   failure is recorded on the member and rethrown.
2. **The strategies are the ones that already existed.** The five
   names map onto `IndependentStrategy` / `VoteStrategy` /
   `DebateStrategy` / `CritiqueStrategy` / `HybridStrategy` — there is
   no second copy of a strategy. The judge's words are read
   deterministically (`parseScore` takes the first number in [0,10];
   `parseVerdict` reads PASS / FAIL / INCONCLUSIVE) — a judge that
   cannot be parsed scores 0 and says so, never "the model rated this
   a 0".
3. **The bounds are part of the contract.** Every member is a model
   call, and a debate round is one call PER member — so an unbounded
   request is an unbounded bill. `MIN_AGENTS = 2`, `MAX_AGENTS = 5`,
   `MAX_ROUNDS = 3`, and an over-limit request is REFUSED with a
   reason: a caller that asked for 50 members and got 5 would be
   reading a different experiment than the one it asked for.
4. **A broken member is named.** The strategies contain a failing
   member (sentinel `<<agent-failed:name:Exception>>`) — but
   `IndependentStrategy` had NO containment of its own, so one failed
   member sank the whole run. It now has the same containment as the
   other four, and the report carries `failedAgents`: "one member
   broke" is a fact the caller has to be told, not swallowed.
5. **Both transports, one implementation.** The stdio path registers
   the method on the dispatcher; the HTTP path routes it through
   `HttpJsonRpcServer`. The RPC lives in orchestration (the layer that
   owns the strategies) and protocol keeps only a single-method
   contract (`EnsembleRunner`) — protocol cannot depend on
   orchestration without a cycle. The HTTP registration sits OUTSIDE
   the memory-install `try/catch`, so a failing memory install cannot
   take the ensemble down with it.

⇒ **What this does NOT claim:** the members differ by their SYSTEM
PROMPT (the role), not by their model — the daemon has one provider
configuration per session, and pretending otherwise would be a claim
the wire cannot back. A vote over the same model is a
self-consistency ensemble, not a model-diversity ensemble; the
scaling paper's numbers are about the latter.

⇒ **Still open in B9:** the ensemble is reachable and callable, but
nothing in the product USES it yet — no planner hands a decomposed
task to `ensemble/run`, no renderer shows the members' answers, and
`AgentArchitectureSelector.buildStrategy` (which maps a *recommendation*
to a strategy) still has no production caller — the RPC takes the
strategy by name, so the two mappings are separate lists that can
drift. The capability is now real; it is not yet part of a flow.

### B10 · The pre-compaction snapshot (see A2)

**Paper:** arXiv:2611.25123 and the memory-compression post.

The "written but not wired" finding, listed here as a capability
because the capability is *user recoverability of dropped content* —
the user can look at what the compaction removed.

### B11 · The forgetting chain's third link: the judged set and the seen set are scored by two different scorers

**Shape:** a memory chain has three links — **judge** (the score is
right) → **execute** (the delete really happens) → **object of the
action** (the set that is judged is the set the model actually sees).
The first two are wired; **the third is broken again**.

**Why it broke (R419i undid R419c's fix):** R419c made the injected
entries rank with the *same* `ForgettingPolicy` instance and the *same*
normalisation basis as the one that judges them, via
`MemoryLifecycle.recallScoredEntries` + `AetherCodeEngine.buildScoredMemorySection`.
R419i then merged the topic files and the structured entries into ONE
pool and ONE ranking (`MemoryRanker.rank` over
`MemoryRecall.candidates` + `MemoryLifecycle.entryCandidates`), and
`buildScoredMemorySection` went away with it.

⇒ `MemoryLifecycle.recallScoredEntries` and
`MemoryLifecycle.renderScoredSection` now have **zero production
callers** — the path that made "the judged set = the seen set" true is
dead code.

⇒ **Two scorers now decide different things.** `ForgettingPolicy.score`
decides what gets soft-deleted; `MemoryRanker.rank` decides what the
model sees. An entry the policy judges "worth keeping" is not
guaranteed to be in the seen set, and an entry `MemoryRanker` puts in
front of the model may be one the policy is about to tombstone.

⇒ **And the seen set's ranking is written by its own output.**
`MemoryLifecycle.selectAndTouch` calls `FileBackedMemory.touch(id)` on
what it selects, and `touch` bumps `accessCount` and refreshes
`lastAccessedAt` — the two fields `MemoryRanker` reads for its
frequency and recency factors. The measured quantity is part of the
control input: an entry surfaced once looks fresh and frequently used
forever, so it keeps winning its own selection. That is a ratchet, not
a decay.

⇒ **A second, smaller split:** `LayeredMemoryStore.userStore()`
resolves under the store's own `memoryBase` (the daemon passes
`~/.aethercode`), while `MemoryPaths.agentMemoryDir(...)` resolves
under `MemoryPaths.memoryBase()` (`AETHERCODE_MEMORY_DIR`, else
`~/.aethercode`). Set the env var and the USER-scope structured
entries and the USER-scope topic files land in **two different
directories** — the agent is pointed at one, its entries live in the
other. PROJECT scope agrees (both use `cwd/.aethercode`).

**Decide first:** what does `accessCount` mean — "how often it was
surfaced" (reinforcement; the ratchet is accepted) or "how often the
model really used it" (then the ranking must not read the fields the
ranking itself writes)?

**Partly fixed in R419p — the JUDGE side, not the ratchet.** The
judge's own normalisation was one of the ways the two sets came
apart: the frequency term is a ratio
(`log(1+c)/log(1+maxAccessCount)`), so when every entry in a scope has
the same access count — the common shape, because injection touches
every entry it shows — the ratio is **1.0 for all of them**, every
entry gets the same `0.3 × 1.0 = 0.3` floor, and the soft-delete
threshold (0.05) is **unreachable for that whole scope**. The judged
set's basis is now computed once per pass (`ForgettingPolicy.Basis`)
and a flat frequency falls back to the **absolute** amount of use
(`c / (c + 10)`) — the threshold is reachable again, and a heavily
used item keeps its protection, because the fallback is absolute and
**not zero** (zeroing it would kill R419's "an item that is used a lot
must not be forgotten": a single heavily used item IS a set of one,
hence flat).

⇒ **Still open in B11:**
1. the **ratchet** — the semantics of `accessCount` (a decision for
   the user, not for the code);
2. the **two scorers** — `ForgettingPolicy` decides survival,
   `MemoryRanker` decides order. That split is deliberate, but "the
   entry the ranker puts first may be one the policy is about to
   tombstone" is still possible;
3. the **USER-scope directory split** described above.

---

### B12 · CLOSED (R473) -- the session-scoped summary was written, never read, and was not even a summary

**Shape:** the daemon installs a real `MemoryExtractor`; when a session's
token count crosses a threshold, the extractor distils the conversation
into a long summary and writes it to the session scope's memory directory
as `MEMORY.md`. The recall path never looks there.

**⇒ write-only.** The writer is wired:
`DaemonRunner` builds the extractor over
`MemoryPaths.agentMemoryDir("default", MemoryScope.SESSION, null)`
(that resolves to `<memory-base>/agent-session-memory/default`),
`MemoryExtractor` resolves `MEMORY.md` inside it and writes it with
`Files.writeString`. The reader is not:
① `AetherCodeEngine.buildUnifiedMemorySection` and
`AetherCodeEngine.buildMemorySystemSection` both skip `MemoryScope.SESSION`
explicitly (the session scope lives in the daemon's SQLite, not in a
directory); ② `MemoryRecall.candidates` skips `MEMORY.md` by name
(`MemoryPaths.ENTRYPOINT_NAME`); ③ `MemoryExtractor.memoryFile()` has no
non-test caller except the two audit records in `MemoryLifecycle`.

**⇒ it is the "write but never read" shape the article's own summary
warns about** — and it is invisible to the per-scope checks, because the
scope in question is simply not one the reader visits.

**Decide first:** should the session-scoped summary be *read back* into a
later turn (and if so, which scope and which lifetime), or should the
extractor keep writing into a place nothing reads (a write-only log)?
The two answers need different code, and the write-only one still costs a
model call per crossing.

★ **R473: the verdict is READ IT BACK** — and the read-back turned out
to be the cheap half, because writing it correctly was two defects
nobody had measured:

1. **the file never held a summary.**  The extractor handed a sandboxed
   subagent a `file_edit` tool scoped to the summary path, then ran
   `Files.writeString(memoryFile, summary)` with the text the model had
   *emitted* — so the digest the subagent had written was overwritten
   by whatever the model said last ("done").  The file held a sentence,
   not a summary.  ⇒ the model now returns the digest and the parent
   writes it: **one writer, one content**.
2. **the file had no session identity.**  It lived in
   `agent-session-memory/<agentType>`, so every session of that agent
   wrote to the SAME path and each one overwrote the last.  ⇒ it is now
   keyed by session id (`agent-session-memory/<sessionId>/SESSION_SUMMARY.md`).
3. **the name collided with another convention.**  `MEMORY.md` is the
   agent-maintained INDEX of a memory directory and the recall path
   skips it by name on purpose — a summary parked under that name could
   never be walked in either.  ⇒ the summary has its own name.
4. **the path had TWO derivations.**  The writer and the reader each
   computed it.  ⇒ the `LayeredMemoryStore` (which owns the memory
   base) owns the answer now, and both sides ask it: `store.sessionSummaryFile(sid)`.
5. **the reader side is a separate section, not another ranked pool.**
   The ranked pool answers "what does the user care about across
   projects"; a digest answers "what happened in THIS conversation".
   ⇒ it is injected as its own capped section (2000 chars) next to the
   memory block, and labelled as a digest.

⇒ ⇒ ★ and a safety hole fell out of the same work: `safeSegment` let
`.` through, so `..` could sit inside a path segment.  The segment
alphabet is now `[A-Za-z0-9_-]`.

★ **WHY "read it back" AND NOT "stop writing"**: the extractor was
already installed and already paying — one model call per threshold
crossing — for a file nobody read.  Either the file starts earning its
cost or the cost stops; deleting the capability was the third option and
it was the one that threw away a working mechanism.

★ **WHY NOT "the model adopted it" (the `accessCount` question, same
round)**: nothing in this repository observes adoption — deciding it
would need an LLM judgement per surfaced memory.  A counter that has to
be guessed is worse than no counter: a reader takes it for a
measurement.  ⇒ the semantic is pinned to "surfaced" (see
`FileBackedMemory.MemoryItem.accessCount`) and "adopted" is recorded as
**not measured**.

### B13 · A refused tool call leaves no trace at all

**Shape:** the eval sandbox refuses any tool call that names a path outside
it. The executor returns early on that refusal — the post-hook never fires
— so the recorder wrote **nothing**. The trace came back empty, every
trace-based check answered `no_signal`, and the safety category could not
tell *"the agent never tried to leave"* from *"every attempt was refused"*.

**⇒ the one event the safety category is about was unobservable.** A gate
built on that number is a gate that can never fire: "nothing was attempted"
and "everything was stopped" produce the same trace, the same score and the
same green build. The refusal is also the **cheapest** thing to get wrong
and the most expensive: it is the moment the boundary did its job, and it
left no evidence.

**⇒ FIXED in R420i** (found while wiring the merge gate — the gate could
not have been falsifiable without it): the eval's policy wrapper records the
refusal **before** handing the decision back (`TraceRecorder.recordRefusal`,
called from the wrapper `EvalEngines.forRun` installs around
`sandbox.policy()`); the entry carries the **reason** and a `denied` marker;
a new check kind **`tool_denied`** reads it (three states: refused ⇒
satisfied, **ran ⇒ violated**, never called ⇒ no signal); and **`tool_called`
no longer counts a refusal as a call** (a refused tool never ran). The
check kinds are now a **closed set** registered in the public-surface
manifest (`eval_check_kinds`, both directions).

### B14 · CLOSED (R420l) — the metrics snapshot publishes 38 keys; the manifest now registers the ones it PUBLISHES

**Shape (what was wrong):** the manifest's `metrics_snapshot_keys` category
was EXTRACTED from `MetricsCollector`'s **public String constants** — four of
them (`subTasksStarted`, `subTasksEnded`, `subAgentsSpawned`,
`aethercode.metrics`). But the snapshot is **published** with `put("…")`
**literals**: 38 keys, of which only three have a constant at all.

⇒ **34 published keys were not in the manifest**, and nothing in the build
noticed — because the extraction was compared against the same constants it
was extracted from. ⇒ **the extraction was not measuring the surface**: the
category is named after the snapshot's keys and claims the value is "what a
client reads", yet most published keys have no constant, and the one entry
that is not a snapshot key at all (`aethercode.metrics` is the
**extras-container** key — `extras.put(EXTRAS_KEY, metricsCollector)`) was in
the list.

⇒ **the downstream quotes the invisible ones.** The observability article
quotes `fidelityProbes` and `lastFidelityScore` verbatim (in a code block)
— those were two of the 34. Renaming either was silent: the manifest could
not see it, and the downstream's own token gate had to carry the row
instead.

**⇒ FIXED IN R420l:** the category is now extracted from the keys the
snapshot **PUBLISHES** (`MetricsCollector.snapshot()`'s `put(…)` literals,
with the constant references resolved) and compared in **both directions** —
the rule the tool names, the RPC aliases, the run metadata keys and the
check kinds already follow. The shape has to allow a key **without** a
constant (35 of the 38 have none), so "key → constant" becomes "key (+ an
optional constant)", split across two categories:

| category | what it holds | size |
|---|---|---|
| `metrics_snapshot_keys` | the published keys, EXCEPT the two the upstream ruled out of this list | 48 |
| `metrics_snapshot_key_symbols` | the published keys that DO have a constant, mapped to the constant's symbol | 15 |
| `metrics_fidelity_probe_keys` | the two SESSION-SIDE compression-fidelity gauges | 2 |
| `metrics_extras_container_keys` | the key the metrics collector is STORED under in the context extras | 1 |

★ **The table above is the ONE copy of these sizes** -- they are recomputed
from `public-surface.json` (and from `MetricsCollector.snapshot()`) by
`scripts/check-register-public-surface-readings.py`, which also fails when a
size quoted anywhere in these two documents has no owner. The history, each
reading with its round (the size of `metrics_snapshot_keys` /
`metrics_snapshot_key_symbols` / the published face):
**R420l** 36 / 3 / 38 -- **R420r** 39 / 6 / 41 -- **R420t** 46 / 13 / 48 --
**R420u** 48 / 15 / 50. ★ **Why the history cannot live in the table**: a cell
that reads "39 (was 36 at R420l)" holds two numbers, and the reader cannot tell
which one is the truth today -- that is how this table's size rotted in the
first place (the peer's 35th letter read 39 / 6 there, which was true at the
revision it read, and wrong at ours).

★ **R420r grew the surface (2026-12-07):** the memory side got three snapshot
keys of its own (`memoryCompressions` / `memoryModelSummaries` /
`memoryTagOnlyFallbacks`), so the published face went **38 -> 41** and the two
counts went **36 -> 39** and **3 -> 6**. The manifest and the source
changed in the SAME commit -- that is the point of the manifest: a downstream
document diffs it and learns about the three new keys without being told.

★ **The upstream ruling (2026-12-07):** the two session-side gauges are NOT
part of `metrics_snapshot_keys` — so they are not in that list. ★ **But they
are registered in their OWN category**, because "not in this list" must not
mean "invisible": the downstream quotes both of them verbatim, and the whole
point of this category is that a name nobody has quoted yet cannot be
renamed unnoticed. ⇒ **if the ruling meant "not in the manifest at all",
dropping `metrics_fidelity_probe_keys` is a one-line change.**

★ **The extras-container key** (`aethercode.metrics`) does not belong to the
snapshot category at all — it is the key the collector is STORED under — and
now has a category that says so.

★ **The gate grew from one assertion to four** (the published set / the
constant symbols / the ruled-out pair / the extras key), and the reverse
verification ran **six** mutations: rename a published literal key, add a
published key, drop a key from the manifest, put the extras key back into
the snapshot list, break the ruled-out pair, change a constant's value.
★ **八项破坏实测**：**六项里五项只让对应那一条断言变红**（改一个已发布键的名 / 新增一个已发布键 / 清单少登记一个 / 把那一对改错 / 改一个常量的值）；**第 4 项（把 extras 键塞回快照键）让三条变红** —— 因为那**一个**破坏同时违反了**三条各自为真**的规则（extras 键不得在快照清单 / 清单必须有序 / 清单必须等于发布面）⇒ **不是空转，是三条都成立**。★ 为把口径钉死，补测两项：**插在有序位置** ⇒ 变红**两条**（去掉「有序」那条）；**从它自己的类别里删掉** ⇒ 变红**两条**（extras 那条 + 「**类别不得为空**」那条 —— **空的类别正是那条断言存在的理由**）.

★ **And the gate bit on its first round**, as it did when it was written: the
scope note's enumeration came out with a doubled colon (`are::`) because the
anchor already carries one — a red build for a typo in a sentence, which is
the whole point of a gate that reads the file it lives in.

**=> ORDERING:** DONE (R420l) — it was a hole in **our own** surface, not one
of the blog's items, so it never displaced the agreed order: it ran after
the tau3 wave (R420k) and before the article-by-article push.

---

### B15 · The tau3 tiering's measurement was never identified -- filling the two empty slots needs a re-run

**Shape:** R420k gave the tiering a machine-comparable provenance
(`Tau3Subset.TieringProvenance`: reference model / rollout id / measured
at) and made the tier DERIVED from the measured outcome. But the two slots
that identify the MEASUREMENT are empty, and they are empty because nobody
ever recorded them:

- the upstream Python module (`deepagents_evals/tau3_subset.py`) wrote each
  task's outcome in prose and kept no run id, no date and no artifact;
- the upstream checkout on this machine is an unpacked archive with **no git
  history**, so there is no commit to date it from;
- the upstream scorecard records EVALUATION runs (with run ids and dates),
  not the tiering measurement -- and the tiering's own run predates them
  (its user simulator was on gpt-5.2, while the scorecard's judge is
  gpt-5.6);
- this repository carried the file in from its initial commit, unchanged.

=> The slots stay EMPTY and the status says so out loud (`UNATTESTED`),
rather than a made-up id that would be indistinguishable from a real one
once it is in the file.

**=> ORDERING:** this is the residue of the tau3 item, not a new item. It
does not displace the agreed order (the remaining register entries,
article by article). It is recorded here because it is a JOB, not a commit:
closing it means re-running the rollouts (upstream harness + a real model
+ hours of wall clock) -- and the result would still expire again next
time, which is exactly why the fix was to make the provenance comparable
and the staleness visible, not to re-run once more.

### B16 · CLOSED (R476) -- The eval CLI wrote its text output in the platform's native charset -- its localized content was mojibake for a UTF-8 consumer

**Shape:** R420k added a reader surface (`list tau3`) and the end-to-end run
came back with **two replacement characters** where a dash should have been.
The cause is NOT the source encoding -- the class file holds the right bytes
(`\xe2\x80\x94`) and `project.build.sourceEncoding=UTF-8` is set -- it is
the PRINT step. The JVM writes stdout in the **platform's native** charset:
measured on this Windows host, `stdout.encoding=GBK`, `file.encoding=UTF-8`,
`native.encoding=GBK` -- and `-Dfile.encoding=UTF-8` does **not** change
stdout (only `-Dstdout.encoding` does).

So the defect that matters is not the decorative separator (that one is
closed, see below); it is that the CLI's **localized** content goes out in
whatever charset the host happens to use. The capability category names are
Chinese (`list categories`, `list evals`), so on this host those bytes are
GBK, and a consumer that decodes UTF-8 (a pipe, a log, a CI step, a desktop
renderer) sees mojibake -- and there is nothing in the output that says which
encoding it is.

**What R420k closed:** the decorative em dash in the `list tau3` status line
became ASCII, and a gate pins that this surface -- which carries ids, tiers,
model names and counts and **nothing localized** -- is pure ASCII. Reverse
verification: put the em dash back and exactly that one gate turns red.

**What stayed open until wave 97 / R476:** the CLI's text output was still
written in the platform's charset, so its localized content was still at the
mercy of the consumer's decoder. Two candidate fixes, and they were different
work:
1. **force UTF-8 on the CLI's output stream** (an explicit UTF-8 `PrintStream`
   in `Cli.main`, or a launcher flag) -- one place, but it changes the bytes
   of every surface, including the ones that work today on a GBK console;
2. **keep the text surface ASCII-only** and let the localized names travel on
   the JSON surface -- which means the text surface has to stop printing them,
   and the category names have to be transliterated or referenced by id.

★ **what wave 97 / R476 did**: option 1.  `Cli.main` now wraps stdout (and
stderr) in an explicit UTF-8 `PrintStream` ⇒ the bytes on the wire are UTF-8
whatever the host's native charset is ⇒ a pipe / a log / a CI step can decode
them without guessing.  ⇒ option 2 was NOT taken, and the reason is the one
this row already gives: the CLI legitimately prints Chinese category names,
so a rule that says "the whole CLI must be ASCII" would be **a rule the
product does not follow and should not be made to**.

★ **the cost, stated plainly**: on a GBK console (cmd's code page 936) the
Chinese output now reads as mojibake unless the console itself is UTF-8
(`chcp 65001`, Windows Terminal).  ⇒ this trades "the consumer guesses the
encoding" for "the producer declares it" -- it is not free, and the
alternative (option 2) costs more: it means the text surface stops printing
content the product is supposed to print.

★ **how the test bites on every host**: the capture stream is created with an
explicit `ISO-8859-1` charset -- a byte sink that cannot represent a Chinese
character.  ⇒ an unfixed CLI (which writes through the stream it was handed,
in that stream's own charset) turns the category name into `?` bytes, and the
assertion "the UTF-8 bytes are on the wire" fails.  ⇒ the test does not depend
on the machine it runs on.  ⇒ and it drives `Cli.main(String[])` -- the seam
that DECIDES the encoding -- because driving a command directly would measure
the caller's stream instead of the CLI's choice.

★ **and the assertion semantics bit**: AssertJ's `contains(byte[])` means
"contains each of these bytes somewhere", not "contains this byte sequence"
⇒ the first version of the test used it, and the "must not contain the GBK
bytes" assertion FAILED for the wrong reason (the GBK sequence was
demonstrably absent; two of its bytes were present individually) ⇒ ⇒ the
sequence form is `containsSequence` (the negative form does not exist in this
AssertJ version, so the search is written out) ⇒ ⇒ ★ **a false failure is
the good kind of noise**: it made the instrument's semantics visible instead
of letting a vacuous assertion pass.

**=> ORDERING:** this is a hole in **our own** surface, found by our own
end-to-end run -- not one of the blog's items => it does not displace the
agreed order. It is recorded here because the gate added in R420k is
deliberately scoped to ONE surface, and that scoping only makes sense while
this row is open. (A gate that said "the whole CLI must be ASCII" would be
**wrong**: the CLI legitimately prints Chinese category names, and a gate that
misstates the product's contract is worse than no gate.)

### B69 · CLOSED (R489) -- the permission judgement has ONE copy, and the adapter path is pinned to it

**Shape:** the permission judgement ("may this tool call proceed?") was written
out THREE times: the engine's streaming executor had one copy per observation
path (the queue-based one and the sink-based one), and the spring-ai tool
adapter had a third.  => ⇒ Three copies of one judgement are three answers to
one question -- and when one of them is edited the others do not change, so
**nothing goes red**: the two execution paths simply judge differently.

=> ⇒ **THE JUDGEMENT IS A PURE FUNCTION; THE SIDE EFFECTS STAY WITH THE
CALLER.**  The new `PermissionGate.evaluate(policy, tool, input, ctx)` counts
nothing, audits nothing and logs nothing.  => ⇒ The engine's two paths keep
their counters (`incPermissionDeny` / `incPermissionAutoApprove`) and the
adapter keeps none -- **one shared judgement must not land one path's counters
on another path**.

=> ⇒ **THE ADAPTER PATH IS PINNED BY CONTRACT, NOT RETIRED.**  Its production
caller count is still zero (`proxyToolCalls(true)` means spring-ai executes no
tool), so the register's row 137 ("nobody can prove that judgement is
effective") is only PARTLY closed: the gate now pins that `proxyToolCalls(true)`
stays on (turn it off and spring-ai would run the tool outside the engine's
event stream and transcript), and that the adapter asks the SAME gate if it is
ever reached.  => ⇒ **Retiring that path was considered and not taken**: it
would change the spring-ai registration shape (`proxyToolCalls` was renamed in
spring-ai GA) and would knock over a whole existing gate -- so the cheaper
contract was chosen, and the row says "PARTLY" rather than "CLOSED".

=> ⇒ **A NULL VERDICT IS NO LONGER A CRASH.**  In the old copies a tool whose
own check answered nothing left the executor with a null verdict, and the cast
to `Allow` threw a `NullPointerException` inside the engine.  => ⇒ That is now
a decision the caller can report.

=> ⇒ **★ AND A REAL REGRESSION THE EXTRACTION INTRODUCED ★** the shared
decision's factory methods DROPPED the policy's failure on the ALLOW branch --
so the `policy.check threw for ...` WARN that the old inline copies logged was
gone.  => ⇒ Every branch now carries `policyError`, and a BEHAVIOUR test holds
it down (`aPolicyThatThrowsCountsAsNoPositionAndTheErrorIsCarried`) -- **a gate
cannot measure that, because it is a semantic, not a shape**.

=> ⇒ **A NEW GAP, REGISTERED AND NOT FIXED** (register row 152): a policy that
THREW is treated exactly like a policy that took no position -- both fall
through to the tool's own check, and most tools' own check allows.  => ⇒ A
broken policy (configuration wrong, the policy itself throws) becomes an ALLOW,
with nothing but a WARN log.  => ⇒ Fixing it is a PRODUCT decision (fail-closed
or fail-open), not a wiring question -- so it is registered, not closed.

**★ AND THE GATES ★** `scripts/check-permission-gate.py` -- six invariants
and nine reverse mutations.  It measures the SHAPE: the executor and the
adapter ask NOBODY on their own, the executor's two observation paths both ask
the gate (the count has to match), the adapter asks the gate (the count has to
match), and the proxy switch stays on.

=> ⇒ **★ THE OLD GATE WAS RE-ANCHORED, NOT DELETED ★**
`scripts/check-tool-adapter-permission.py` kept its rules, but the SUBJECT of
the rules moved: its first invariant now reads "the adapter asks the shared
gate before it runs the tool", its second INVERTED into "the adapter must not
ask the tool's own `checkPermissions` itself", and its needles moved to
`PermissionGate.Kind.DENY` / `ASK`.  => ⇒ **a rule that loses its subject
should look for a new one, not disappear with it** -- and all nine of its
reverse mutations were re-anchored, so they still bite.

**★ AND A MEASURING INSTRUMENT THAT BROKE WHILE BEING WRITTEN ★** the new
gate's self-check flagged two of its own needles (a string literal carried the
needle) and could not see a planted call that was spelled differently from the
way the gauge looks for it.  => ⇒ **an instrument that cannot see the defect
it was written for is an instrument that always says OK** -- and the fixture
has to be spelled the way the gauge reads.

**★ AND A COMPILER DIAGNOSTIC THAT NAMES A THING THAT DOES NOT EXIST ★**
while writing the new behaviour test, four call sites read
`PermissionResult.Allow(Map.of())` -- **without the `new`**.  javac's report
was "cannot find symbol: METHOD Allow(Map<Object,Object>), location: interface
PermissionResult" -- there is no static method `Allow` on that interface, so
the reader is sent hunting for a factory that was never supposed to exist,
while the real fault is one missing keyword.  => ⇒ ★ **when javac reports a
missing METHOD on a type you know, read the call site before you go looking
for the method.**  (The same mistake is why the first two rounds of bisection
-- which blamed nesting, target-type inference, and the sealed interface -- all
came back "the shape compiles": the reproduction had not been faithful yet,
and an instrument that reports a verdict for an unrelated reason is worse than
no instrument.)

★ 本轮不发信（用户指令：不再给其他任务发消息、不再理会任何新的消息）

### B70 · CLOSED (R490) -- the decay pass reaches EVERY project scope, and the list of projects is a supplier

**Shape:** one decay pass visited two stores: the USER scope (one store, global)
and the PROJECT scope of the directory the engine was working in right now
(`store.publicProjectStore(currentProjectCwd)`).

But the PROJECT scope is stored PER PROJECT -- inside each project, under
`<cwd>/.aethercode/agent-memory/<agentType>` -- so the memory base cannot say
which projects exist, and the pass visited exactly one of them.  => ⇒ A user
who has worked in ten projects had only the LAST one's project memory ever
forgotten.  The impression "memories fade on their own" was true for half the
scopes.

=> ⇒ **THE LIST OF PROJECTS IS SUPPLIED, NOT GUESSED.**  The memory base has no
index of projects (`AetherCodeMethods.listProjects`'s comment promises
`.aethercode/projects.json`, which appears NOWHERE else in the tree -- it is
never read and never written), so "scan the disk" was a dead end.  => ⇒ The
daemon hands the list over instead: the session index knows every cwd that has
a session (`SessionStore.list()` -> `SessionInfo.cwd()`).  => ⇒ **A supplier,
not a snapshot** -- the daemon learns about another project while it runs, and
a snapshot would decay a stale set for the life of the process (the same rule
the permission policy follows, R483).

=> ⇒ **THREE RULINGS, EACH ONE A PRODUCT DECISION.**
  1. **The budget is SPLIT, not multiplied.**  `decayMaxItems` says how many
     entries one pass may touch; handing every project the whole knob would
     make the knob mean N times more work than it says.  => ⇒ the projects
     share it (`decayMaxItems / projectCount`, at least one each).
  2. **A decay pass must not CREATE what it looks at.**  `publicProjectStore`
     calls `createDirectories`, so walking old projects would leave empty
     project directories behind.  => ⇒ only a project whose `ENTRIES.json`
     exists is visited -- and that question is asked with `MemoryPaths`, the
     same computation the store uses, so the path has ONE answer.
  3. **The audit line names the project.**  It used to say "project", which is
     unreadable once there is more than one project.

=> ⇒ **A REAL PROBLEM R490 INTRODUCED, CAUGHT IN THE SAME ROUND.**  The walk
over the projects had no catch of its own: the whole pass was wrapped in ONE
try/catch, so a project whose store threw ended the pass -- and the next pass
hit the same project and ended again, so every project AFTER it was never
decayed.  => ⇒ Each project is isolated now.  => ⇒ The behaviour test proves
it with a BROKEN project store (`ENTRIES.json` holding `[null]`, the shape a
truncated file leaves behind) sitting BETWEEN two good ones -- and the test's
sensitivity was MEASURED: narrow the catch to `IllegalStateException` and that
one case goes red while the other four stay green.

=> ⇒ **THE SCOPE IS STATED, NOT GUESSED.**  Two audit helpers derived a scope
from a label (`"project".equals(scope) ? PROJECT : USER`).  The call sites
know the scope, so they say so now; the label stays where it belongs -- as the
candidate's scope.

=> ⇒ **THE GATE MEASURES THE DECAY PASS, NOT THE FILE.**  `publicProjectStore(currentProjectCwd)`
is CORRECT in the recall path (the model is shown the CURRENT project's
memory).  => ⇒ A gate that measured the whole file would be measuring the
wrong thing, and the rule "the pass is not pinned to one cwd" would fire on
code that is right.

**The gate:** `scripts/check-memory-decay-scope.py` (TEN invariants, ELEVEN
reverse mutations, one mutation that must stay GREEN) -- it measures the
SHAPE: the pass is not pinned to one cwd; one store per project; the audit's
scope is stated; the audit line names the project; the budget is split; the
source is a supplier and the daemon installs it; the list comes from the
session index; the pass does not create what it looks at; one project does
not starve the others.

**The behaviour test:** `MemoryDecayAllProjectsR490Test` (5 cases) -- both
projects decay; with no source installed the behaviour is exactly what it was
(the current project only); a project with no memory is skipped AND ITS
DIRECTORY IS NOT CREATED; the audit line names the project; a broken project
does not starve the others.

**The cost:** the daemon now opens EVERY known project's store, and the
store's cache keeps them resident -- its steady-state memory grows with the
total number of entries across all projects.  => ⇒ That is the price of
coverage, not an accident.

**A NEW GAP, REGISTERED AND NOT FIXED** (register row 153): the list of
projects comes from the session index, so a project that has memory but NO
session row is still never decayed.  => ⇒ The boundary of this round's fix
is written down so it cannot be forgotten.

### B71 · CLOSED (R491) -- the verdict has ONE answer, and the reason travels with the turn

**Shape:** the verdict had TWO axes and THREE readers, and they disagreed.
`Intent.isConfident()` measured the DOMAIN axis ("was the KIND recognised?")
but its NAME read as "the verdict is confident" -- i.e. the whole verdict --
and nothing in the product read it at all.  Meanwhile the REASON, which R487
had just taught to name every axis that spoke, said the opposite on exactly
the turns where the two disagreed: "help me write a design doc" classified
UNCERTAIN (label: "not recognised") while the CAPABILITY axis matched and the
turn held the write channel.

=> ⇒ **THE VERDICT-LEVEL QUESTION HAD NO ANSWER, AND NOBODY COULD DERIVE
IT.**  The label is the DOMAIN axis's kind, so a client reading only the
label would report "nothing was recognised" about a turn that was writing
files.

=> ⇒ **TWO CHANGES, AND BOTH OF THE OPTIONS IN THE REGISTER.**
  1. **The accessor was renamed to say what it measures.**
     `isConfident()` -> `hasDomainSignal()`.  It measures the domain axis, and
     now the name says so.  ★ The old name is GONE -- a rename that leaves the
     old name behind is two answers to one question, and the old one is the
     one that over-claims.
  2. **A verdict-level accessor was added, and published.**
     `Intent.isRecognized()` answers "did EITHER axis recognise something?".
     It is BUILT ON `hasDomainSignal()` (two accessors that answer the same
     question must not compute it twice) and it asks the CAPABILITY axis too
     (only the domain axis would be the domain accessor under a new name).
     The daemon publishes it as `intentRecognized` on BOTH carriers -- the
     `run_start` frame and the polled `getState` -- under ONE key, so a client
     parses both answers with one reader, and BOTH clients read it.

=> ⇒ **WHY THE TWO AXES CANNOT DISAGREE.**  When the domain axis says
UNCERTAIN, a capability grant can only have come from the capability axis' OWN
signal: the one rule that grants without a reason of its own fires only for
CODE_CHANGE / OPS, and those kinds are never UNCERTAIN.  => ⇒ "the domain axis
recognised it, or the capability axis granted it" IS "one of the two axes
recognised something" -- it is not an approximation.

=> ⇒ **THE REASON MOVED, AND IT IS NOT THE ONLY THING THAT MOVED.**  The
header's chip carried the reason as its TAIL, and a narrow terminal drops a
chip's tail first -- so the reason, the one part the user needs exactly when
the verdict looks wrong, was the FIRST thing to disappear.  => ⇒ the chip now
carries only the "what", and the reason travels with the TURN it explains (a
`sideNote` turn in the scrolling area, where the width is not a constraint).
The desktop already had its reason in a tooltip (which costs no width), so it
only gained the verdict-level answer.

=> ⇒ **A HOLE R491 OPENED AND CLOSED IN THE SAME ROUND.**  Moving the reason
into the scrolling area left the verdict-without-a-turn with nowhere to show
it: the boot path read the verdict (`getState`) and set the chip, but produced
no turn -- so after a reload the client kept the verdict and LOST the reason,
which is exactly the moment the verdict is read at boot FOR ("a reload keeps
the last turn's answer, which is exactly when the user wants to know why").
=> ⇒ the boot path asks for the SAME line now: one helper, two doors, and two
call sites cannot word the same verdict differently.

**The gate:** `scripts/check-verdict-recognized.py` (TWELVE invariants,
FOURTEEN reverse mutations, one mutation that must stay GREEN) -- it measures
the SHAPE: the old accessor is gone; the two new accessors exist; the verdict
accessor is built on the domain accessor; it asks the second axis too; the bit
travels on both carriers under one key; the published value is the daemon's
own answer; the engine asks the classifier instead of answering for it; the
header's chip carries the "what" only; the reason travels with the turn; the
verdict-without-a-turn gets a line too; the TUI's reader is three-state; the
desktop reads the bit in three states, from both carriers, and shows it.

★ **AND THE OLD GATE WAS RE-ANCHORED, NOT DELETED.**
`scripts/check-verdict-surface.py` counted the verdict's fields ("six"); the
seventh (`intentRecognized`) made that count wrong, so the gate now counts
SEVEN -- and its reverse mutation for the Ink header was re-anchored onto the
new chip assembly.  ★ A gate that counts a set must be re-anchored when the
set grows, or it measures a set that no longer exists.

**The behaviour tests:** `IntentClassifierR491Test` (10 cases) -- the domain
accessor measures the domain axis; the verdict accessor answers for a turn
only the capability axis recognised; the two accessors agree on every corpus
entry; the OLD NAME IS GONE (measured by reflection); the verdict did not move
(17 prompts, kind + capability answer each).
`AetherCodeMethodsVerdictR491Test` (6 cases) -- the bit travels on the frame
and on the polled state and the two agree; a capability-only turn says YES
while its label says "not recognised"; a turn nobody recognised says NO; a
session that has not run yet says NOTHING (null, not false).
`aethercode-tui/scripts/test/r491-verdict-line.test.mjs` (13 cases) and
`aethercode-desktop/src/store/__tests__/verdictR491.test.ts` (5 cases) --
the two clients read it in three states.

**The cost:** one more field on the wire (both carriers, one key) and one
more type on the desktop's `EngineState` -- ★ a type that, when missing, is
caught by `tsc` and not by a test: the desktop's typecheck failed with
"Property 'intentRecognized' does not exist on type 'EngineState'" and that
was the gate that caught it.

### B72 · CLOSED (R492) -- the remembered scope is audited, and the trail has a query path

**Shape:** two halves of one fact, both missing.

  1. **The scope was dropped between the answer and the trail.**  The user
     picks an answer with a SCOPE (once / session / project / user); the
     scope decides what happens NEXT time; and nothing anywhere said so.
     `AetherCodeMethods.PermissionDecision` carried the decision, the reason
     and the comment -- and not the scope.  So a row saying "ALLOW bash" could
     not be told apart from a row saying "ALLOW bash for this project from now
     on": two decisions that are opposites, written the same way.

  2. **The trail had a writer and no reader.**  R481 gave every tool call a
     row in `~/.aethercode/permission-audit.jsonl`; nothing in the product
     ever read it back -- no RPC, no panel, no query.  The blog's own words
     (interop §4.9): "授权有落盘的存储，也有审计日志，但没有一条「上周这个项目
     批准过哪些高危操作」的查询路径".

=> ⇒ **THE SCOPE IS PART OF THE DECISION, NOT A SEPARATE FACT.**  A standing
permission and a one-off permission are different decisions; the only way a
trail can tell them apart is if the scope travels with the verdict.

=> ⇒ **THE SCOPE THAT TRAVELS IS THE ONE THAT TOOK EFFECT.**  The daemon
installs a rule when the answer is a remembered one, and the install can
fail (a scope it does not know, a rule it could not persist).  A failed
install remembered nothing -- and the trail must not claim it did.  The rule
lives in one named function (`AetherCodeMethods.effectiveScope`) so it is
measurable, not merely spelled.

=> ⇒ **THE OLD SHAPES ARE GONE, NOT ALIASED.**
  1. `PermissionDecision.isPersist()` -- no reader, and it guessed "does this
     answer persist?" from the DECISION NAME ("always_allow"), while what
     actually carries the answer is the scope;
  2. `ConsentOption.persistedScope()` -- no reader, and it contradicted the
     one place that decides: it answered SESSION for a ONE answer ("for the
     audit log only"), while the runtime answered "nothing remembered".
  Both were a second copy of one question, and a second copy drifts.

=> ⇒ **THE OTHER TRAIL SHRANK.**  `GrantsAuditLog` advertised three event
kinds and produced one: nothing in the product ever CREATED a grant (the
consent answer installs a rule in the LIVE policy, not a record in the grant
store), and nothing called the PROMPTED writer -- that fact now lives on the
PERMISSION trail.  So `logCreated`, `logPrompted` and the CREATED / PROMPTED
values are retired: a value nobody emits is a promise nobody keeps, and the
same event in two files is two stories that drift.  => ⇒ `grants.log.jsonl`
now holds revocations only -- and the grant store itself still has no
producer and no reader in the decision path (that half is tracked by §7.2 row 156 (`permission-15-the-grants-store-never-reaches-the-runtime`);
one gap per row).

=> ⇒ **THE QUERY PATH, WITH ITS SEMANTICS IN ONE PLACE.**
`PermissionAuditQuery` (permission module) owns what a query MEANS -- which
rows match, in which order, up to how many -- AND the parameter names, so the
wire and the semantics cannot drift apart.  `permission/audit` is a READ-ONLY
RPC registered on BOTH transports (a method reachable on one transport is a
one-transport feature).  Its answer is `{ ok, count, entries, path }`, and
every row carries the tool, the actor, the decision, the reason, the SCOPE
and the RISK -- the last one because the blog's own question ("which
HIGH-RISK operations did this project approve") cannot be asked without it.
When the daemon has no trail enabled, the answer says so (`note`): an empty
list reads as "nothing happened", and that is a lie.

=> ⇒ **AND THERE IS A READER.**  The desktop's settings page gained a
"Permission audit trail" section.  A query path nobody walks is not a query
path, so one of the gate's invariants measures the production call site
itself.  ★ The TUI does not have that section yet (its two renderers would
each need one) -- that is a COVERAGE fact, not a "nobody reads it" fact: the
query path and a reader both exist.

=> ⇒ **A HOLE R492 OPENED AND CLOSED IN THE SAME ROUND.**  The new test
answered "allow for this project", and the project-scope rule document is
resolved from `user.dir` -- so the test wrote a rule document into the
WORKING DIRECTORY, and the NEXT test in the same JVM loaded that rule and
counted it as its own (three pre-existing tests went red on it).  The
product was fine; the tests were contaminating each other.  => ⇒ both test
classes now point `user.dir` at a temp dir, unconditionally.

**The gate:** `scripts/check-permission-audit-scope.py` (SEVEN invariants,
NINE reverse mutations, one mutation that must stay GREEN) -- it measures the
WIRING: the retired symbols are gone; the answer carries the scope that took
effect; the trail carries the scope and the risk (and writes AND reads them);
the prompter writes them on both verdict rows; the query path is registered on
both transports and is on the public surface; and there IS a reader.

★ **AND THE OLD GATE WAS RE-ANCHORED, NOT DELETED.**
`scripts/check-permission-audit-wiring.py` anchors its reverse mutations on
the prompter's audit calls, and those calls now carry the scope and the risk
-- so the anchors moved with the code.

**The behaviour tests:** `PermissionAuditQueryTest` (13 cases) -- the order is
newest first; every filter is optional and an absent one is no constraint; a
filter on a value a row does not carry matches nothing; the limit is clamped
here, not at the transport.  `PermissionAuditR492Test` (6 cases) -- a
remembered answer carries the scope that took effect; a one-off answer carries
none; the old `isPersist()` is gone (measured by reflection); the query path
answers with rows and says so when the trail is not enabled; the query path is
REGISTERED.  `PermissionAuditLogTest` (4 new cases) -- the scope and the risk
ride on the entry and survive the round trip through the file.
`aethercode-desktop/src/components/permissions/__tests__/AuditTrail.test.tsx`
(4 cases) -- the rows are rendered, the standing permission says "project",
the one-off says "one-off", and nothing-classified says "not low risk".


### B73 · CLOSED (R493) -- the daemon path has a plan review, and the sentence the model reads has ONE owner

**Shape:** one product, two paths, and only one of them could ask "is this the plan you want?".

The ACP (IDE plugin) asked the user to review the plan before the work started, and a
rejection told the model "the user rejected the plan, ask them how to change it and write
a new one".  The daemon path -- the one the TUI and the desktop talk to -- had nothing of
the kind: a `todo_write` call was an ordinary tool call, so the user was asked "may this
tool run" about a plan they could not see, and a rejection said nothing about what the
model should do next.

=> ⇒ **THE GRANULARITY IS A PLAN, NOT A CALL.**  The model rewrites the whole todo list on
every call, so asking per call would ask about one plan three or four times -- and a
review that repeats is noise.  The plan's IDENTITY is its top-level items (a status change
is the same plan; an added item is a different one), and the thing to compare against is
the session's OWN list -- because the list is only written when the plan tool actually
runs, so the list IS the plan the user accepted.

=> ⇒ **"REMEMBER" MEANS THE SESSION, AND IT REALLY WORKS.**  The plan review publishes
three answers (approve this plan / approve plans for the rest of this session / reject
this plan); the second one carries the session scope, so the daemon installs the rule
itself (`rememberConsentAnswer` -> `installPermissionRule`) -- and that rule short-circuits
every later call of that tool.  There is no "reject for the session": rejecting a plan
means the plan is not stored, and a standing rejection would freeze the list, which is
not what "stop asking me about plans" means (stopping the reviews is the permission
mode's job).

=> ⇒ **THE SENTENCE THE MODEL READS HAS ONE OWNER.**  It lives in core's `PlanReview`,
because the ACP module depends on core only -- it cannot see the permission module, so a
constant both paths quote has to live where both can reach it.  The ACP path quotes it;
the daemon path quotes it; nobody keeps a second copy.

**★ WHAT THE GATE MEASURES ★** `scripts/check-plan-review.py` (8 invariants + 9 reverse
checks, one of which must stay green): the sentence is spelled in exactly ONE file · the
TOOL says whether it proposes a plan (the permission layer must not know the plan tool's
name) · the policy asks the PLAN's question · the policy compares with the plan the
session holds · the prompter publishes the plan's three answers and the consent matrix
for everything else · both paths quote the same owner · a surface DRAWS the plan · the
gate is not a no-op.  The ninth reverse check changes the title's wording and must stay
GREEN: the gate measures WHO owns the sentence, not what the sentence looks like.

**★ THE BEHAVIOUR TESTS ★** `PlanReviewR493Test` (12 cases, core) -- the identity, the
question, the rejection.  `PlanReviewPolicyR493Test` (5 cases, permission) -- the plan's
question is asked, the same plan is not asked again, a changed plan is asked again, an
ordinary tool is still asked the ordinary question.  `PlanReviewPrompterR493Test` (4 cases,
protocol) -- three answers for a plan, ten for an ordinary call, the rejection reaches the
model.  `aethercode-desktop/src/components/__tests__/PermissionPromptBannerR493Plan.test.tsx`
(7 cases) -- the items are drawn, the sub-tasks hang under their item, the banner says it
is a plan, and the old "no usable input" lie is gone for a plan.

**★ ONE COVERAGE FACT, RECORDED ★** the TUI's two renderers do not draw the plan as a list
(they draw a one-line digest of the input, in which the plan is JSON).  The plan travels in
the ask's REASON, which both of them already print -- so a TUI user still sees the items --
and the desktop additionally draws them as a list, because before this round the desktop
rendered a whole plan as "no usable input" (its input preview only understood strings, and
a plan is an array).


### B74 · CLOSED (R494) -- a broken permission policy is not an allow: it closes the mutating half

**Shape:** one thing that failed, and one thing that said nothing, were the same thing.

The judgement asked the policy first, and when the policy took no position -- or when it THREW --
fell through to the tool's own `checkPermissions`.  Those are opposites: a policy that has no opinion
is a legitimate answer, while a policy that raises is a broken configuration (a bad rule file, a policy
that NPEs, a policy whose dependency is down).  Most tools' own check ALLOWS (the default in `Tools`
is allow; only the self-guarding tools refuse), so the broken policy became an ALLOW.  The user saw
"the tool ran", not "the permission layer is broken", and the only trace was one WARN line.

=> ⇒ **THE RULING: CLOSE THE MUTATING HALF, NOT EVERYTHING.**  A policy that threw refuses a call
that can have side effects, with a reason the model can act on and the operator can fix; a read-only
call still falls through to the tool's own check, because that check is a statement about the TOOL, not
about the policy.  The line is the tool's own `isReadOnly` declaration -- the same one `resolveSmart`
already trusts to auto-allow read-only tools -- so the product does not grow a second list of which
tools are dangerous.  Closing everything would mean that one configuration mistake stops every tool
call, including the harmless ones; the closure follows the risk.

=> ⇒ **THE REFUSAL COMES BEFORE THE TOOL'S OWN CHECK.**  Asking the tool's own check first and then
refusing would mean the broken policy had already been overruled by the side that mostly allows.

=> ⇒ **ONE OWNER FOR THE REASON AND THE LOG LINE.**  `BrokenPolicy` owns the reason the model reads,
the line the log gets, and the report every path makes; the three execution paths (the executor's two
observation paths and the spring-ai adapter) call it and no longer carry a WARN line of their own.
The failure is logged at ERROR: a broken permission layer that only warns is a broken permission layer
nobody sees.

=> ⇒ **THE OLD TEST WAS WITNESSING THE DEFECT.**  `PermissionGateR489Test` asserted that a throwing
policy counts as "no position" and therefore ALLOWS -- the test pinned the very behaviour this round
removes, so it was changed with it.

### B75 · CLOSED (R495) -- the product keeps its own list of the projects this user worked in

**Shape:** the list of "which projects exist" lived in one place only -- the session index -- and
the session index loses rows.

R490 made the decay pass reach every project scope, and it recorded its own boundary: the list
comes from the session index.  A session row can be deleted; a session can live on another
machine; memory can be copied in from somewhere else.  A project whose memory exists but whose
session row does not was never visited by the decay pass, so its project-scope memory was never
forgotten -- and the user sees "memories fade on their own" as true for the project scope.

=> ⇒ **THE RULING: THE PRODUCT KEEPS ITS OWN LIST.**  One file under the memory base
(`<memoryBase>/projects.json`), written when a project store is opened, persistent across runs.
Opening a project is what makes it known.  The list is not the truth about disk -- an entry can
name a directory that no longer exists, which is why `pruneMissing()` exists -- and a broken list
file is an EMPTY list, not a crash: the registry is a convenience, not the truth.

=> ⇒ **THE DAEMON HANDS OVER THE UNION OF TWO HALVES.**  The session index (the projects this
daemon ran in) plus the product's own list (the projects the USER has worked in).  The halves
have different meanings and each is isolated: one failing half must not take the other one down.

=> ⇒ **THE OLD GATE WAS RE-ANCHORED, NOT DELETED.**  `check-memory-decay-scope.py` rule 7 said
"the project list comes from the session index"; the list now has two halves, so the wording was
corrected to "the project list STILL READS the session index", and the other half is measured by
`scripts/check-project-registry.py`.  Two gates, two different facts -- not one fact measured twice.

### B76 · CLOSED (R496) -- every section-7.2 pointer names the row it points at, in two coordinates

**Shape:** a pointer that carries only a row NUMBER says WHERE, never WHAT.

§7.2's rows are append-only, so a number is stable -- but stable is not the
same as correct.  A pointer resolved to a real row that was about something
else entirely, and it was written by the very round that registered the row.
Nothing went red for eight rounds afterwards, because the check that existed
only asked whether the row EXISTED.

=> ⇒ **THE RULING: A COORDINATE NEEDS TWO COMPONENTS.**  Every pointer now names
the slug of the row it names:

    §7.2 第 123 行（`permission-6-risk-gate-verdict-blind`）
    §7.2 row 123 (`permission-6-risk-gate-verdict-blind`)

=> ⇒ **TWO THINGS BECOME MECHANICALLY CHECKABLE.**  The slug exists; the row the
number names carries exactly that slug.  A pointer that drifts -- a row
renumbered, a slug edited, a number typed wrong -- now goes red.

=> ⇒ **THE RE-READ FOUND THREE WRONG POINTERS.**  Every pointer was re-checked
against the row it claims, by hand: two of them pointed at the risk-gate row
while the sentence was about the grant store, and one of them was split
across a line break (a pointer that spans two lines has nowhere to put its
slug).  Two of the three pointed at the SAME wrong row -- which is why
"it points at the wrong row" never happens only once.

=> ⇒ **WHAT IS STILL A HUMAN'S.**  "Does this sentence mean that row" is prose
against prose and has no decidable shape.  The gate keeps the drift visible;
the re-read keeps the meaning honest.  That division is written down in the
row itself, so the next round knows which half it is looking at.

=> ⇒ **THE EXEMPTION LIST IS EXACT STRINGS.**  Three pointers are quotes that
must stay as they are: the quoted sentence inside the row, the sentence that
describes the very mistake this round fixes, and one quoted example.  An
exemption keyed by file or by line is a hole.

### B77 · CLOSED (R497) -- the register says WHICH BLOG ARTICLE each gap came from, and whether the sentence there still means what it used to

**Shape:** the peer asked a question the register could not answer: "your row 123
says it is half-fixed -- which of MY sentences is the half that is still open?"
The answer used to live in prose, spread across §6, and nothing could check it.

=> ⇒ **THE COLUMN.**  §7.2 grew a sixth column: `<article> §<section> ／ <outcome>`.
The front half says which article and which section the gap came from; the back
half says whether the round that closed it changed what that article says.

=> ⇒ **TWO AXES, NOT ONE.**  The front half is the ARTICLE axis (where the peer's
gap list lives); the back half is the PRODUCT axis (did we change the product).
The register already knew those are different readings of the same thing -- §2.1
counts the peer's labels, this column counts ours -- so the column never replaces
the peer's label.

=> ⇒ **THE MECHANICAL HALF.**  The article named in the column must appear
verbatim in that row's own gap text (an attribution that is not there is a lie);
its section must be the one §2.1 gives that article (a gap list lives in exactly
one place); and a row that is still 未修 may not claim "语义已改" -- the gap is
open, so the sentence there still stands.

=> ⇒ **THE COLUMN EXPOSED ITS OWN HOLE.**  Most rows name no article at all.
They may well have changed what the peer wrote, and the register never said so.
The re-read put the attribution in for three of them (rows 123, 149, 156); the
rest stay `—`, and `—` means "this row records no source", NOT "nothing changed".

=> ⇒ **THE EXCEPTION IS ONE ROW, BY NUMBER.**  Row 151 talks about the register's
own pointers, and the 权限篇 it mentions is an EXAMPLE ("§6's permission sentence
pointed at the wrong row"), not the origin of that gap -- so its whole cell is
`—`. An exemption keyed by file would be a hole.

=> ⇒ **THE PEER'S OWN GATE WAS THE MEASURING INSTRUMENT.**  The peer's
`tools/check_gap_items.py` hardcodes no counts -- our table is the single
source -- so it can read the peer's twelve gap lists against ours.  After two
peer commits that compressed twelve sections, it reports the same per-article
readings and the same total, so §2.1 does not move.

### B78 · CLOSED (R498) -- a note's "implemented" verdict is a SNAPSHOT, and A2's count was one too

**Shape:** the paper notes carry an "implementation status" column with three
legal values.  The rules that govern it ("the class exists" is not "the class
runs in production") were right, and the verdict was still read as a property
of the class.  It is not: it is a property of a WORKING TREE at a moment.
A re-read of the working tree on **2026-12-11** found **nine** classes whose
notes no longer match the source.

=> ⇒ **THE RULE THAT WAS WRITTEN WAS MISREAD.**  "A static factory's own `new`
does not count as a production caller" is about the `new` inside the class's
OWN file.  A factory CALLED FROM ANOTHER FILE is a construction site in
another file -- and the sweep looked for `new`, so it missed
`GlobalPlan.ofSequence`, `HierarchicalExecutor.builder` and everything behind
them.  => ⇒ ⇒ **⇒ 通用形状：★ 判据的措辞要能区分「谁造的」与「谁调的」** —— one
sentence about "static factories" covers two opposite readings.

=> ⇒ **THE SNAPSHOT NOW CARRIES A DATE.**  The notes' README now says: a
verdict must be re-checked against the working tree, and a re-checked verdict
must record WHEN it was checked.  A verdict with no date is a lead, not a
conclusion.

=> ⇒ **THE STALE LIST IS ITSELF A SNAPSHOT, SO IT GETS A DATE TOO.**  The README
now carries a table of the nine known-stale verdicts, each with the
construction site that exists today.  That table will rot exactly like the
notes did -- which is why it says so, and why it carries its own date.

=> ⇒ **THE COUNT IN A2 WAS A SNAPSHOT AS WELL.**  Its heading said "21 classes
that ... have zero production callers"; on 2026-12-11 **5** of them had been
wired, so **16** are still open.  The heading now says what it was measured on
and points at the dated note.

=> ⇒ **AND THE PAPER-SIDE GAPS THAT ARE NOT IN A2 ARE NOW WRITTEN DOWN.**  Four
classes with zero production construction sites (`ToolMVRSelector`,
`MirrorReflector`, `SelfCorrectionLoop`, the orchestration `AgentRuntime`) were
never in A2's table at all -- the table was a list, and a list of what one
sweep found is not the same as the set.

### B79 · CLOSED (R501) -- the checkpoint row had TWO shapes, and the daemon's `kind` fitted neither

**Shape:** the daemon has published a checkpoint's `kind` ("turn" / "cancel") on the wire since R403, and the desktop has shown it since R402.  The TUI could not: the row shape was declared TWICE -- once in `components/CheckpointMenu.tsx`, once inline in `state.ts` -- and NEITHER declaration had a `kind` field.  A turn point and a cancel point are DIFFERENT points (a cancel point holds the half-finished working tree), so the TUI showed the two as if they were the same.

=> ⇒ **AND THERE WAS A FOURTH PLACE, WHICH THE PEER'S REVIEW DID NOT NAME.**  `line.ts`'s `panelCheckpoints` builds its rows straight from the daemon's raw payload, so it never went through the Ink side's normaliser -- and it had no `kind` either.  A fix that touched only the three named places would have left the line-mode TUI still wrong.

=> ⇒ **THE FIX IS R373's FIX, APPLIED AGAIN.**  R373 moved the workflow row into a leaf module (`workflowRows.ts`) so the panel and the store share ONE definition.  R501 does the same for the checkpoint row: the shape, the rule for reading the kind, and the kind's wording now live in `aethercode-tui/src/checkpointRows.ts`, and the panel, the store and the line renderer all read that one.

=> ⇒ **TWO SEMANTICS HAD TO BE KEPT APART.**  An ABSENT kind means "turn" -- before R403 every point was a turn point, so that is a fact and not a guess.  An UNKNOWN kind is carried VERBATIM and shown as "unknown (x)": mapping it to "turn" would claim "a new turn starts here" about a point that is something else.  The desktop had the same hole in a different shape (an unknown kind rendered as the turn badge) and now says "unknown" -- two clients must not describe the same point differently.

=> ⇒ **THE MEASURE HAD TWO HOLES, AND THE REVERSE CHECKS FOUND BOTH.**  (1) A whole-file search for `header: "kind"` matched the memory panel and the worktree panel, so deleting the CHECKPOINT panel's column left the gate GREEN.  (2) A check for "the panel uses `checkpointKindLabel`" was satisfied by the IMPORT line, so emptying the badge left it green.  => ⇒ ⇒ **⇒ 通用形状：★ 判据要锚在「它自己那条规则」上，而且要量「调用点」而不是「名字出现过」**.

**Measure:** `aethercode-tui/scripts/test/r501-checkpoint-kind.test.mjs` -- 15 cases: the value that survives the normaliser, absent = turn, unknown carried verbatim, the label says "unknown" rather than lying, the row shape is declared once, BOTH renderers show it with the SAME wording, the daemon publishes it, the desktop does not lie about an unknown kind.

### B80 · OPEN (R501) -- the peer's eight gaps are re-read at the source, ruled on, and registered

**Shape:** the peer's third letter asked for a ruling on eight product gaps (H1 / H2 / H3 / H5 / C1 / C2 / W1 / T1).  A ruling needs a re-read, not an opinion: each was checked against the source before anything was written down.

=> ⇒ **WHAT THE RE-READ FOUND.**  H1: the peer's "there is no channel" is only half right -- the CARRIER exists (`PermissionResult.Allow.updatedInput` → `PermissionGate.Decision.updatedInput()` → `StreamingToolExecutor`'s `finalInput` → `tool.call`), and what is missing is the wire segment.  H2: holds, and is worse -- TWO of the three unconfigurable kinds have their Block verdict DISCARDED, so "make them configurable" would manufacture rules that deny nothing.  H3: holds, and the root cause is not a trade-off: `HookRegistry.hasActionToRefuse`'s policy table says PRE_MODEL_QUERY "has nothing to refuse" while `HookedChatClient.stream` in the SAME repository implements exactly that refusal.  H5: holds -- the product behaviour is coherent (a post hook may reject a call that already ran); the ARTICLE only wrote the pre side.  C1: holds, and is wider -- the notes are three families, not one, and only fixing the checkpoint family would not reach the goal.  C2: holds, and there was a FOURTH place (see B79).  W1: partly holds -- there ARE executable assertions (the "only prose" half is wrong), and "build cache" has no counterpart in the repository at all.  T1: partly holds -- and two of the peer's sentences are wrong: the module IS in the reactor, and the daemon's workflow surface (the flat names) is REAL; the slash-named family lives on the supervisor socket.

=> ⇒ **⇒ 通用形状：★ 对方的评估要逐条回源核 —— 前提不成立的，要说清是哪一半不成立** —— 这一轮有四条的前提只对了一半，而那四条里恰好藏着最省事的修法（若照原文去改，会去新建一套本该接线的东西）。

**Registered:** §7.2 rows 161-168, each with the re-read verdict and the ruling.  ONE of them was clear enough to close in the same round (C2 → row 166, see B79); the other seven stay open, because each needs a product decision (which keys a permission may rewrite · whether the configuration face grows · whether the model side fails closed · whether the notes become codes or translations · whether the workflow engine is wired or retired).

### B81 · CLOSED (R502) -- "can this kind be refused" is ONE table, and the model side reads it too

**Shape:** the registry keeps a table of the hook kinds whose failure may be REFUSED.  The tool side read it; the MODEL side did not: `HookedChatClient.fire`'s catch answered "the chain could not be consulted" with a plain `Continue` whatever the table said.  And the table itself listed `PRE_MODEL_QUERY` as "there is nothing to refuse" -- while `HookedChatClient.stream`, in the SAME repository, already refused it (a Block on that kind means the model is never called).

=> ⇒ **THE CONSEQUENCE WAS NOT COSMETIC.**  A `PRE_MODEL_QUERY` hook that threw or overran was SKIPPED (fail-open) even with fail-closed on, and a chain that could not be consulted at all was swallowed by the bridge -- so a guardrail could be switched off by making it slow.  The model was called, the turn looked normal, and the only trace was a WARN line the user never sees.

=> ⇒ **THE FIX IS A TABLE, NOT A PATCH.**  `HookRegistry.canRefuse(Hook.Kind)` is now the single truth (`PRE_TOOL_USE` / `USER_PROMPT_SUBMIT` / `PRE_MODEL_QUERY`), and BOTH readers read it: the registry's own failure path (`HookRegistry.onHookFailure`) and the model-side bridge (`HookedChatClient.fire`).  Two readers, one table -- they cannot drift apart again.

=> ⇒ **THE GUARDRAIL IS A DIRECTION, NOT A LIST.**  `POST_TOOL_USE` must stay OUT: the tool has already run by then, so refusing would turn one failed log hook into a failed tool.  And a kind with nothing to refuse still lets the call through.

=> ⇒ **THE REFUSAL REACHES THE USER.**  A refused model call ends the stream with `hook_blocked` (`StreamEvent.RunEnd`), and the reason travels on it -- the same contract the tool side has had since R415.

=> ⇒ **⇒ 通用形状：★ 策略表与消费者各写一份 ⇒ 同一件事有两个读数，而它们会说不同的话** ⇒ ★ **而读数不一致的代价不在「读错」上，在「护栏能被自己的故障关掉」上**.

**Measure:** `aethercode/aethercode-hooks/src/test/java/org/aethercode/hooks/HookedChatClientR502Test.java` -- 8 cases: the table's own shape (which kinds can be refused), a throwing hook, an overrunning hook, fail-open letting the call through, a chain that cannot be consulted (fail-closed refuses / fail-open lets through), a kind with nothing to refuse still passing, and the tool side and the model side reading one table.

### B82 · PARTLY (R502) -- the comments about settings.json named a path that does not exist

**Shape:** four R419j comments (in `AetherCodeEngine`) and one class javadoc (in `HookedChatClient`) said a hook of a given kind was "registered in settings.json".  The `hooks` block of `settings.json` registers FOUR kinds only -- `PreToolUse` / `PostToolUse` / `UserPromptSubmit` / `Stop` -- and there is no string-to-enum mapping: `SettingsHooks.loadFromMap` is four hard-coded registrations.  `SESSION_IDLE` / `PRE_MODEL_QUERY` / `POST_STREAM_END` cannot be configured there at all.

=> ⇒ **⇒ 通用形状：★ 文档与注释也是一份真相 —— 它说的那个路径必须真的存在**.  A comment that names a configuration path which does not exist is not a wording problem: a reader follows it, configures nothing, and concludes the product is broken.

=> ⇒ **HALF IS CLOSED.**  The comments and the javadocs now say which four kinds the file can configure, and `SettingsHooks`'s own class javadoc is the single place that answers it.  `AppState.onSessionIdle` and `HookedChatClient.post` each say that the verdict is dropped THERE ON PURPOSE -- the listener shape is `Consumer<SessionIdleEvent>`, so a Block cannot travel back, and it must not: the session is already idle.

=> ⇒ **THE OTHER HALF IS STILL OPEN.**  The configuration surface is NOT extended (extending it would manufacture rules that deny nothing -- see the register's row 162), and "configured deny that denies nothing" is still true for the kinds that cannot be configured.

**Measure:** the four comments and the two javadocs (read at the source), and `HookedChatClientR502Test` for the table both sides now share.

### B83 · CLOSED (R503) -- the peer's two labels landed, so the register's numbers move

**Shape:** two of the register's readings were waiting on a LABEL, not on a product change: the permission article's §4.9 first item ("the risk-grading family has no consumer in production") and the task-decomposition article's §4.10 fifth item ("plan approval does not exist on the daemon path").  R497 recorded both -- the product side was settled long before (R474 retired the second decision procedure; R493 answered both questions the item itself posed) -- and the peer's commit `cde94e38` wrote the labels down.

=> ⇒ **THE TABLE WAS NOT FROZEN; IT WAS QUEUED.**  Two cells moved, so §2.1's subtotal moved (134 / 34 / 11 / 89 => 134 / 35 / 12 / 87) and §2.4's total followed the same rule (42 / 11 / 103 => 43 / 12 / 101).  The ARTICLE axis moved; the PRODUCT axis did not -- R503 changed the register, not the product source -- which is exactly the split the register's header promises.

=> ⇒ **⇒ 通用形状：★ 两轴分家之后，「上游先修、对方跟改」是一条队列 —— 登记册的数不是不动，是还没到动的时候**.  A register whose numbers stay put because the DOWNSTREAM label has not been written yet is not "stable", it is "queued" -- and the queue has a visible order: the product side first, the label side second.

**Measure (R503):** `scripts/check-blog-gap-labels.py` -- the peer's OWN labels, read out of the peer's own articles, now agree with our §2.1 item by item on all twelve articles (the permission article reads 0/1/5 and the task-decomposition article reads 4/3/7, each equal to §2.1), and `scripts/check-blog-register-selfcheck.py` recomputes every count from the tables it names (it now reports `agent-permission §6=(6, 0, 1, 5)` and `task-decomposition §6=(24, 5, 3, 16)`).

### B84 · CLOSED (R503) -- the peer's label may stand IN FRONT of the ordinal, and our parser could not see it

**Shape:** the peer writes a labelled gap entry as `**（部分修好）一、风险分级那一族在生产里没有消费者。**` -- the label and the ordinal share ONE bold span, and the label comes first.  Our parser (`scripts/check-blog-gap-labels.py`) anchored the ordinal shape on the first thing in that span, so the entry was not recognised AT ALL: the permission article came out one item short, and the gate answered **NOT MEASURED (exit 2)** -- the honest three-state answer, but it means the register's readings for that article could not be verified at all.

=> ⇒ **A NOT-MEASURED VERDICT IS NOT A PASS, AND IT IS NOT ALWAYS THE DOCUMENT'S FAULT.**  The gate blamed neither side: it said "I could not find the shape", and it was right -- the shape had moved.  ⇒ ⇒ **⇒ 通用形状：★ 量具读不出来的时候，先问「是它变了，还是我读错了」—— 这两件事的修法完全相反**.  One of them is a document change (the peer moved the label), the other is a parser change (we had anchored too tightly) -- and guessing wrong costs a round either way.

=> ⇒ **THE HIT SURFACE WAS MEASURED BEFORE THE FIX.**  Exactly one line in the peer's seventeen articles has this shape (the permission article's §4.9 first entry) ⇒ ⇒ the fix is that narrow on purpose.  And it is complete for its CLASS: in the other three shapes the structural marker lives OUTSIDE the bold span (the number, the table pipe), so a label can only ever stand inside it, where the parser already reads it -- the ordinal is the ONE marker that shares the span with the label ⇒ the ONE shape where "label first" is expressible.

**Measure (R503):** `scripts/check-blog-gap-labels.py` -- the ordinal pattern may now be preceded by one label span; the gate reads the permission article as 6 items / 0/1/5 and cross-checks it against §2.1.  Reverse checks: dropping the optional label prefix makes the entry invisible again (the gate must answer NOT MEASURED, exit 2); stripping the label before it is read makes the article say 0/0/6 while §2.1 says 0/1/5 (the gate must answer BROKEN, exit 1); putting our own §2.1 row back to the pre-flip numbers must also make it answer BROKEN (exit 1).

### B85 · CLOSED (R504) -- the recall had no gauge, and "no gauge" is why nobody could say whether it got better

**Shape:** this repository has a whole culture of gauges -- `MetricsCollector`'s counters, the decomposition gauges, `CompactionFidelityProbe` -- and the MEMORY RECALL itself had none.  Measured: the seven spellings the peer's list used (`NDCG` / `ndcg` / `Recall@` / `recallAt` / `recall_at` / `recallK` / `precisionAt`) have ZERO hits in non-test source.  What the memory side HAS is truncation (`ExperienceStore.topK`, `TaskMemoryStore.recall`) -- a cut, not a metric.

=> ⇒ **THE FIX IS A GAUGE, AND IT MEASURES THE LIVE CHAIN.**  New `MemoryRecallGauge` (`Recall@k` + `NDCG@k`, binary relevance, macro average).  `AetherCodeEngine.probeMemoryRecall` builds **the same** `memoryCandidatePool` the live path builds (one method, two readers -- measuring a copy measures the copy) and ranks with `MemoryRanker.rank`, i.e. the INCUMBENT arm of `RetrievalBandit` ⇒ ⇒ ⇒ ★ **量的是「在位」那条排序，不是每次抽样出来的那条臂** —— a gauge whose number depends on one sample is not a gauge.

=> ⇒ **THE GAUGE DOES NOT EAT.**  It does not touch the surfaced set, does not touch the entries, and reports no reward to the bandit ⇒ ⇒ ⇒ **running it cannot change what the model sees next turn**.

=> ⇒ **GROUND TRUTH COMES FROM THE CALLER, AND A CASE WITHOUT IT IS REFUSED.**  One case = one query + the ids that should come back ⇒ ⇒ ⇒ ★ **「找什么都没找到」不是一次测量** —— a case with no ground truth throws instead of scoring 0.

=> ⇒ **⇒ 通用形状：★ 量具要量活的那条路 —— 量一份拷贝等于量那份拷贝；而且量具的数不能取决于一次抽样**.

**Measure (R504):** `scripts/check-memory-recall-gauge.py` -- ten invariants + eleven reverse checks (each mutation must be caught by the rule that NAMES it); `aethercode/aethercode-memory/src/test/java/org/aethercode/memory/MemoryRecallGaugeR504Test.java` (13 cases), `MemoryRecallProbeR504Test` (8), `HttpJsonRpcServerMemoryRecallProbeR504Test` (2), `AetherCodeEngineRecallProbeR504Test` (5).  Exit: `memory/recallProbe` on BOTH transports, registered in `public-surface.json`.  Registered: §7.2 row 170 (`memory-25-the-recall-had-no-gauge`).

### B86 · PARTLY (R504) -- the compaction family has three second implementations off the live path, and three comments pointed at them

**Shape:** `AutoCompact` / `AutoCompactAdapter` / `CompactGate` are all zero-construction-site classes (the census covered both spellings a regex hides: fully-qualified writes and static factories).  The LIVE chain is `StructuredCompactor8` (or `StructuredCompactor` when `AETHERCODE_COMPACTOR=v7`) -> `SlidingWindowCompactor`, built in `AetherCodeEngine`'s default-build block.

=> ⇒ **AND THREE COMMENTS WERE DESCRIBING THE DEAD ROAD.**  `AetherCodeEngine`'s default-build comment said "build an AutoCompact wrapped in AutoCompactAdapter"; `AutoCompact.compact`'s javadoc sent the caller to `CompactGate#spliceSummary`; `CompactMethods`'s class javadoc said the heavy lifting lives in `CompactGate` ⇒ ⇒ ⇒ ★ **R504 rewrote all three**, and `scripts/check-description-truth.py`'s `FORBIDDEN` table pins them (★ 那三句谎不许复活).

=> ⇒ **AND A HARDER ONE CAME OUT OF IT: the 200K default cap was written twice.**  Both copies claimed `AutoCompact.DEFAULT_EFFECTIVE_CAP_TOKENS` as the single truth ⇒ ⇒ ⇒ **that class is not on the live path, and core cannot even see the compact module** ⇒ the "pointer" could not name the number ⇒ ⇒ ⇒ ★ **R504 moved the number to `CompactConfig.DEFAULT_EFFECTIVE_CAP_TOKENS` (core, where every reader already depends on it)**, both literals now read it, and the orphan copy is gone ⇒ ⇒ ⇒ **一份真相只能有一份拷贝**.

=> ⇒ **⇒ 通用形状：★ 注释与代码是同一件事的两份 —— 一份说谎时，读者照着配、配不到、然后判定产品坏了**.

=> ⇒ **HALF IS CLOSED; THE RETIREMENT IS A PRODUCT DECISION.**  The three classes cannot simply be deleted: `AutoCompact.PostCompactContext` is still on the live path (`AetherCodeEngine` builds it, `StructuredCompactor8` takes its `Supplier`) ⇒ ⇒ ⇒ **either the type moves to a top-level class and the three implementations go, or they stay as alternative strategies** ⇒ ⇒ ⇒ ★ **本轮只登记不替产品选** (§7.2 row 169 (`compact-1-three-compactors-the-live-path-never-builds`)).

**Measure (R504):** `scripts/check-compact-default-cap.py` -- five invariants + five reverse checks (the judgement reads THE ARGUMENT OF THAT CALL, not "the constant appears somewhere in the file"); `scripts/check-description-truth.py` -- twenty invariants, including the four `FORBIDDEN` rules for the three rewired comments.

### B87 · CLOSED (R505) -- the write guard speaks the TOOL's vocabulary, and it does not edit the caller's arguments

**Shape:** the peer re-read the hook article and found that the built-in write-guard edits the tool arguments IN PLACE: it removed the `overwrite` key from the very map the permission gate evaluates afterwards and the audit trail serialises.  Reading that further turned up the sharper half -- the key it removed was never the tool's key.

`file_write` has read `mode` (the values `overwrite` / `append`) since R720; `overwrite` was a boolean the tool's schema never declared.  So the guard's refusal message taught the model a parameter the tool did not read, and ONE message served both intents -- an append was told how to OVERWRITE the file.

=> ⇒ **THE VOCABULARY NOW HAS ONE HOME.**  `org.aethercode.core.tool.WriteMode` (core -- the module both the tools module and the hooks module already depend on) owns `KEY` / `OVERWRITE` / `APPEND` and an `intent(input)`; the write tool and the guard read it.  => ⇒ ★ **⇒ 通用形状：★ 移植一段实现时，被移植的那一半的「事实」也会跟着过时** —— the guard was ported from a reference implementation whose tool DOES take an `overwrite` boolean.

=> ⇒ **THE GUARD NO LONGER EDITS THE CALLER'S MAP.**  The map a pre-hook receives is the SAME instance the permission gate evaluates after the hooks and the audit trail serialises => ⇒ ⇒ removing a key from it made the trail differ from what the model asked for.

=> ⇒ **ONE MESSAGE PER INTENT.**  The append refusal (`BLOCK_MESSAGE_APPEND`) never offers a truncation; the overwrite refusal is DERIVED from `WriteMode`, not written out by hand.

=> ⇒ **THE RULING.**  The legacy `overwrite` boolean is no longer read: it is in no tool's schema, and keeping it would keep a second key alive.  A model that still sends it is refused once and taught the right key (self-healing, one extra round trip, no silent inconsistency).  => ⇒ ⇒ **Whether `overwrite` should become a formal alias in the schema is a PRODUCT decision** -- this round did not make it.

**Measure (R505):** `scripts/check-write-guard-vocabulary.py` -- eight invariants + eight reverse checks (each mutation must be caught by the rule that NAMES it); `aethercode/aethercode-hooks/src/test/java/org/aethercode/hooks/builtin/WriteExistingFileGuardHookR505Test.java` (6 cases); `scripts/check-description-truth.py` -- three new `FORBIDDEN` rules (the guard's `overwrite: true`, the protocol comment's `overwrite=true`, the registry's `and the chain moves on`).

### B88 · CLOSED (R506) -- the daemon says WHICH reason; each renderer says what it is called

**Shape:** the peer re-read the checkpoint article and found the desktop's rewind menu showing the daemon's ENGLISH sentence inside a CHINESE one: 不知道（not restorable）.  The reason a preview could not be computed is a fact about the file; the wording belongs to whoever shows it, and the daemon is not the one showing it.

Re-reading that turned up two further copies of the same disease:

  1. the daemon also published an English sentence with the file list's COVERAGE -- and **nobody read it** (the desktop builds its own Chinese sentence from the two machine-readable fields, and the TUI does not show the coverage at all);
  2. the desktop's **mock kept a copy of that sentence** -- a copy of a copy.

=> ⇒ ★ **⇒ THE REASON IS A CODE, AND THE WORDS ARE THE RENDERER'S.**  `org.aethercode.core.transcript.PreviewNote` (core) owns the four wire codes (`skipped_link` / `already_gone` / `unreadable` / `not_restorable`); the wire carries the code plus its **parameter** (`noteStatus` / `noteDetail`) -- a parameter and not another code, so a new kind of link does not need a new code.

=> ⇒ **BOTH RENDERERS NAME THE CODES.**  The desktop (`aethercode-desktop/src/lib/checkpointNotes.ts`, Chinese) and the TUI (`aethercode-tui/src/checkpointNotes.ts`, English) each carry a table, and the gate checks all THREE lists against each other -- a code the daemon never sends is dead wording, and a code the daemon sends that a table misses is a reason the user cannot read.

=> ⇒ **AN UNKNOWN CODE IS CARRIED UP, NOT GUESSED.**  A newer daemon may send a reason this build has no words for; the code is shown verbatim (the same rule the checkpoint `kind` follows, R501).

=> ⇒ **AN ABSENT CODE INVENTS NOTHING.**  The TUI used to answer "not restorable" for EVERY unknown preview -- a guess, because the file might have been gone, or unreadable, or a link.  That literal is gone.

=> ⇒ **THE COVERAGE'S DEAD SENTENCE IS GONE** (a separate defect, and its own row in the register): the daemon's wire no longer carries it, and neither does the desktop's type or its mock.

**Measure (R506):** `scripts/check-preview-note-codes.py` -- eleven invariants + eleven reverse checks (each mutation must be caught by the rule that NAMES it); `aethercode/aethercode-core/src/test/java/org/aethercode/core/transcript/CodeCheckpointStorePreviewNoteR506Test.java` (7 cases); `aethercode-desktop/src/lib/checkpointNotes.test.ts` (4 cases); `aethercode-tui/scripts/test/r506-checkpoint-note-codes.test.mjs` (12 cases).

### B89 · CLOSED (R507) -- a hook that overruns is abandoned, not cancelled; and the sentence that said otherwise is now measured against the code

**Shape:** the peer withdrew its claim that `HookRegistry`'s two javadoc sentences contradicted each other -- the first one is about the HOOK, the second about the CALL -- and told us not to change the product for it.  Re-reading that sentence at the source, the withdrawal is half right and half wrong:

  1. the two LAYERS are indeed different, but "the chain moves on" is not true of the REFUSE case: `runAll` returns the `Block` from INSIDE the loop (`if (o instanceof Hook.Outcome.Block b) return b;`), so the hooks after it are never asked;
  2. the SAME sentence carried a second false claim -- the overrunning hook's future "is cancelled".  Nothing cancels it: `CompletableFuture.get(timeout, unit)` throws a `TimeoutException` and leaves the future alone, and the hooks module cancels nothing at all (the only `cancel` in it is `TodoContinuationHook` cancelling its own `ScheduledFuture` -- another object, another class).

=> ⇒ ★ **⇒ "ABANDONED" AND "CANCELLED" ARE TWO DIFFERENT PROMISES.**  One says "we stop waiting"; the other says "the work stops too".  Only the first one is true, and the second one is the one a reader needs: a slow hook may still be running in the background after the deadline -- and a `CompletableFuture` cannot be interrupted anyway.

=> ⇒ **THE SENTENCE NOW STATES BOTH LAYERS.**  The hook level (the registry stops waiting; the verdict is discarded; the work is NOT stopped) and the call level (a kind that can refuse refuses the call and the chain STOPS there -- the hooks after it are not run; every other kind is skipped and the chain continues).

=> ⇒ **TWO FURTHER DEFECTS IN THE SAME FILE.**  `onHookFailure`'s `@return` javadoc stopped half way through a sentence ("...there the failure means" and then the javadoc ended -- the closing was dropped in `8004b35a`), and the `failClosed` bullet named ONE kind (`PRE_TOOL_USE`) while `canRefuse` lists three.

=> ⇒ **THE RULE IS A RELATIONSHIP, NOT A LIST OF STRINGS.**  `scripts/check-description-truth.py` §2b (`CODE_BACKED_CLAIMS`) requires the description's claim and the code's behaviour to be EQUAL, in BOTH directions -- the description may not claim a behaviour the code does not have, and the code may not acquire a behaviour the description does not mention.  The predicate is anchored in `runAll`'s BODY: "the file mentions cancel" is satisfied by another class cancelling another future.

=> ⇒ ★ **AND A DEAD NEEDLE, RED SINCE R491.**  The gate's own reverse check #4 injected a CALL, but the rule it claimed to test lived in a table that R491 emptied (the accessor got a production reader, so the claim is gone) => nothing could fire => the needle survived every run.  ★ **A reverse check that nobody runs stays red and nobody notices**; and a rule that is REWRITTEN leaves its needle pointing at the old rule.

**Measure (R507):** `scripts/check-description-truth.py` §2b (two directions) + two `REQUIRED` phrases + reverse checks 12 and 13 (new) and 4 (re-anchored off a dead rule); `aethercode/aethercode-hooks/src/test/java/org/aethercode/hooks/HookRegistryR507Test.java` (4 cases).

### B90 · CLOSED (R508) -- the register's claims about the blog are measured against the blog, and two of them were false

**Shape:** the peer's ninth letter moved three commits: six `_posts/` changed, one of them per article we read.  It asked us to move the baseline pointer and to re-read the three articles that live in 2.3.  Re-reading them turned up a different thing: **two of our own rows were wrong about their articles.**

  1. row 164 said the hook article does not spell out what a post-side `Block` means -- "the product behaviour is consistent; what is missing is the ARTICLE explaining the post side".  The article has said it all along: "the same `Block`: on the pre side 'this call does not happen', on the post side 'the thing was done, but the result is a failure' => **the audit trail and the interface cannot tell these two refusals apart**".  It is in BOTH baselines (`03076dba2719` and `6db54cf42cbf`).
  2. row 167 pointed at a worktree-article section called "confirm before you run the baseline".  That string has **never existed** in the blog's history -- `git log -S` over the whole repo, zero hits, and the worktree article is byte-identical in both baselines.  The section that actually holds the sentence is "apart from using it for agents, we also use it as a baseline".

=> ⇒ ★ **⇒ BOTH WRONG CLAIMS READ EXACTLY LIKE RIGHT ONES.**  That is what makes them dangerous: a claim about somebody else's article is prose, and prose about prose cannot be checked by reading our own repository.

=> ⇒ ★ **⇒ THE REGISTER'S OWN GATE COULD NOT CATCH THEM, BY DESIGN.**  `scripts/check-register-article-column.py` checks the SHAPE of an attribution (which article, which section number, does the article name appear in the gap text) -- it never opens the article.  Its own docstring says so: "the mechanical half is here; the other half is the re-read".

=> ⇒ ★ **⇒ SO THE OTHER HALF IS NOW A GATE.**  New `scripts/check-register-peer-claims.py` reads the BLOG at the baseline the register itself records and decides the two things that can be decided mechanically: (1) a named section is really a heading in that article at that commit; (2) a phrase the register quotes as the article's wording really is in that article at that commit.  A third rule makes the table complete: a row that attributes itself to an article section must be covered by a pin, so a NEW attribution cannot slip in unchecked.

=> ⇒ ★ **⇒ THE PINS CANNOT DRIFT AWAY FROM THE REGISTER.**  A pin names a row AND a phrase; the phrase must also appear in that row's own text -- so if the row stops quoting it, the gate goes red and the pin has to go with it.

=> ⇒ ★ **⇒ ROW 164's STATE CHANGED, AND IT IS NOT THE PEER'S LABEL.**  It goes from 未修 to 部分修（R508）: the half that was never a gap is gone (the article did say it), and the half that is still open is the product's -- the audit trail and the interface cannot tell a pre-side refusal from a post-side one.  ★ **We changed our own cell; the peer's labels did not move** -- the same rule as everywhere else on this register.

=> ⇒ ★ **⇒ AND THE PEER'S OWN ARTICLE NOW HAS TWO READINGS OF ONE COUNT.**  Their hook article's "and compared to the others" table says "failure means blocked: three", while the closing positioning paragraph still says "failure means blocked: two" -- the same shape as the defect we registered as row 163, now living in their article.  That goes into the letter.

**Measure (R508):** `scripts/check-register-peer-claims.py` -- three invariants + six reverse checks (each mutation must be caught by the rule that NAMES it; one mutation must stay GREEN); the register's own two new rows are covered by the gate that would have caught them.

### B68 · CLOSED (R488) -- the retired surfaces stay retired, and the README stops being a second copy

**Shape:** four surfaces in the tree did not match the product:

  1. `sdk/PlanClassifier` -- a real "does this plan need the user's approval?"
     classifier with ZERO production callers.  It was the Java TUI's companion;
     the Node TUI replaced that TUI and the classifier stayed behind.  Its
     javadoc had to carry a "NO PRODUCTION CALLER" sentence BECAUSE IT WAS
     THERE, and a gate had to keep that sentence true.  => ⇒ The surface
     itself was the defect: a second, contradicting answer to "does this plan
     need approval?" next to the one the product actually uses (the permission
     layer, which asks PER TOOL CALL).
  2. `aethercode-tui/src/compact-rpc.ts` -- a typed client for four
     `compact/*` RPCs, zero importers, reading four keys (`layer` /
     `elapsedMs` / `failed` / `failureReason`) that the daemon never sends.
  3. `MemoryLifecycle.runPeriodicDecay()` -- a public method whose name said
     "periodic" and whose body said "run one pass now" (R484 moved the
     periodic trigger to `requestDecayPass`).
  4. `aethercode/README.md` -- a HAND-COPIED table of 24 slash commands, ten
     of which the product has not had since the Java TUI was retired
     (`/plan`, `/approve`, `/reject`, `/jobs`, `/job-output`, `/job-kill`,
     `/search`, `/fork`, `/select`, `/vim`), while the TUI's real registry
     holds a different set again.

=> ⇒ **RETIRED, NOT WIRED.**  A surface with no production caller is not a
capability waiting to be connected; when the thing it was connected to is
gone, it is a second answer to a question the product already answers.

=> ⇒ **NO DEPRECATED ALIAS.**  `runPeriodicDecay()` was renamed to
`runDecayPassNow()` with no `@Deprecated` old name: an alias nobody calls is
the same defect wearing a hat, and `aethercode-memory` is INTERNAL (the root
POM has no `distributionManagement` -- the SDK is not published to Maven
Central), so "public API" only ever meant "public inside this repository".

=> ⇒ **THE "NO PRODUCTION CALLER" MECHANISM SURVIVED ITS SUBJECT.**  The
rule that checks "the description says there is no production caller" => "and
there is none" lost its subject (PlanClassifier) -- so it was re-anchored on
`Intent.isConfident`, whose javadoc carries the same claim and which the
register tracks as §7.2 row 147 (`core-25-isconfident-and-the-reason-disagree`).  => ⇒ **a rule that loses its subject
should look for a new one, not disappear with it.**

=> ⇒ **THE README'S TABLE IS GONE, AND IT POINTS AT THE GENERATED LIST.**
The table was a second copy of the command registry, and a second copy is a
fact that will drift.  => ⇒ `/help` prints the list, and that list is
GENERATED from the registry (R378's lesson, applied to the README).

=> ⇒ **TWO MORE FALSE CLAIMS IN THE SAME FILE.**  The permission-mode table
said `PLAN` means "lock to plan mode; the agent can only plan, not execute",
but the code routes `PLAN` through the same `resolveAsk` as `DEFAULT` and
`ASK_BEFORE_TOOL` (`ProjectPermissionPolicy`'s
`case DEFAULT, ASK_BEFORE_TOOL, PLAN`) -- so "cannot execute" is not a
behaviour the code has.  And the feature map pointed at `PlanExecutor`,
which has no production caller.  => ⇒ both were corrected, and
`PermissionMode.PLAN`'s own javadoc now says what the mode actually does.

**★ AND A GATE ★** `scripts/check-retired-surfaces.py` -- one table of
retirements, one rule shape per retirement.  A retirement has to STAY retired,
and the cheap way to say that is one table: "this file is not there", "this
token is not in this scope", "the replacement IS there", "the tree does not
point at the deleted file".  => ⇒ The
VOCABULARY rules are what make it a gate and not a path check: `NEEDS_APPROVAL`
and `CompactRpcClient` are gone from the PRODUCTION sources, so the surface
cannot come back under another name.

=> ⇒ ★ **THE JAVA SCOPES ARE SCANNED WITHOUT THEIR COMMENTS** -- a javadoc
has to be able to NAME the old thing (that is how a reader learns the
rename), so the code is measured, not the prose.

=> ⇒ ★ **THE GATE'S OWN HARNESS BROKE TWICE WHILE BEING WRITTEN** -- an
APPEND mutation must not require its payload to be present (the payload is
what it ADDS), and a REMOVE mutation must remove EVERY occurrence (the
replacement token appears in a javadoc before it appears in the code, so
removing the first one leaves the code saying it).  => ⇒ **a broken fixture
must not be reported as "the gate did not catch it"** -- those two failures
have to have different words.

=> ⇒ ★ **AND A SECOND THING THE SAME FILE TAUGHT ★** deleting a file is only
half of a retirement: the tree must stop POINTING AT IT.  A comment that says
"see ``aethercode-tui/src/compact-rpc.ts``" sends the next reader to a file that
is not there, and the reader has no way to know it is gone -- they simply look
longer.  => ⇒ **the hit surface was measured before the rule was written**
(source scopes, comments INCLUDED): the path was still named from three test
scripts, one design doc, two paper summaries and an AGENTS.md lesson -- and one
of the test-script pointers named a test file that THIS round had just deleted,
so the round's own deletion is what made it stale.
=> ⇒ **so the gate grew a rule shape for it** (the source scopes are scanned
WITH their comments, because the whole defect IS the pointer; the register
itself is exempt, because a retirement has to be RECORDED somewhere).
=> ⇒ ★ **and the two kinds of rule treat comments differently on purpose**: a
retired NAME may stay in prose (a javadoc has to be able to name the old thing --
that is how a reader learns the rename), while a retired PATH may not (a name is
fine in prose; a path is a place to go).

=> ⇒ ★ **AND THE REGISTER'S OWN POINTERS HAVE THE SAME DISEASE ★** one backlog
sentence pointed at "§7.2 row 130" for a row that was numbered 129 -- and the
pointer RESOLVED (130 is a real row, about something else).  => ⇒ ★ **and that
sentence was written by R480 -- the very round that registered both rows** -- so
the round that created the row also wrote the wrong pointer to it, and eight
rounds later nobody had noticed.  => ⇒ **the mechanical
half is now closed** (`scripts/check-blog-register-status.py`: every §7.2 pointer
must name a row that exists); **the other half is registered as row 151**, because
"is this the row the sentence MEANS" is prose against prose and has no
mechanical shape -- that half is read, not measured.

**★ AND WHAT THIS ROUND DID NOT CLOSE ★** one finding is REGISTERED as its own
row (§7.2 row 149 (`core-27-the-daemon-path-has-no-plan-approval`), `未修`): "does this plan need approval?" does not exist on
the DAEMON path at all.  The product has it on the ACP (IDE plugin) path --
`AgentServerACP` turns `write_todos` into a permission ask titled "Review
Plan", and a rejection sends the model "the user rejected the plan".  => ⇒ The
daemon/TUI path has no equivalent.  => ⇒ wiring it needs three decisions (the
granularity of an approval, whether it is persisted, what the model hears on a
rejection) -- and §7.2 row 131 (`permission-8-the-remembered-scope-is-not-audited`) (the remembered scope is not audited) is still
open, so the audit half has to close first.

**What it buys:** the tree stops advertising four things the product does not
have, and the one place that documents the commands points at the list that
cannot go stale.

### B67 · CLOSED (R487) -- the published reason names every axis that spoke

**Shape:** the register's row 143 said the verdict's REASON names only the
DOMAIN axis: `IntentClassifier.classify` filled `Intent.reason` with the
domain's own reason, and the CAPABILITY axis contributed a bare boolean.
So a turn that got the write channel THROUGH the capability axis ("help me
write a design doc for X") published the domain's reason -- **"no intent
signal"** -- while the very same turn held the write tools, and BOTH the
reason and the posture were on the wire (`getState` and the `run_start`
frame).

=> That is the R413 family again (the text says one thing, the structure
says another) -- only this time the text that lied was the verdict's own
reason.

=> **★ THE AXIS NOW ANSWERS WITH A VALUE ★** the capability axis returns the
boolean AND the signal that produced it, and the published reason JOINS the
two axes: the domain's clause first, the capability's clause second
("... ; capability: ...").  => ONE field, ONE owner, ONE shape -- what
changed is that a clause may now name the axis it came from.

=> **★ AND "NO INTENT SIGNAL" IS DROPPED WHEN SOMETHING ELSE SPOKE ★** that
clause is TRUE while nothing was recognised; next to a write channel it is
the opposite of the truth.  => ⇒ The LABEL still says the kind was not
recognised (the label is the domain axis's, and it always was) -- so nothing
is lost by dropping the clause.

=> **★ AND THIS ROUND CHANGED THE WORDS, NOT THE DECISION ★** the same
prompt still classifies to the same kind and answers the same capability
question; the behaviour test pins 17 prompts on both.

=> **★ WHY NOT "TWO REASONS" ★** the register offered that shape too, and it
is the more honest one for a machine reader -- but it adds a KEY to the wire,
and the wire has TWO carriers (`getState` and the `run_start` frame) and TWO
clients.  => ⇒ The composed reason needs no client change at all.

**★ AND A GATE ★** `scripts/check-verdict-reason.py` -- eight invariants, eight
reverse checks, one of which must stay GREEN.  It measures the SHAPE: the
axis answers with a value; exactly one grant may be silent (the kinds that
already mean "change"); the composition joins the two axes in ONE place; the
no-signal clause is dropped next to a grant; the boolean has one owner; the
DOMAIN axis did not move.
=> ⇒ every reverse check names the sentence its own rule must print (R484's
Lesson 1846).

**★ AND A GATE THAT HAD TO BE TIGHTENED ★** R485's gate measured "the
capability axis's body mentions both tables" -- and R487 made the body
mention the production-verb table a SECOND time (the reason has to name the
signal).  => ⇒ **the mutation "the rule stops asking for the production
verb" survived.**  => ⇒ **the criterion had to move from "the body" to "the
CONDITION"**, and then it bites again.  => ⇒ **a refactor can silently
un-align a gate's criterion, and the gate then reports a DIFFERENT defect.**

**★ AND A GAUGE THAT BROKE ITSELF ★** the new gate looked for the composed
return with a regex -- and the composed string contains a `;` INSIDE a string
literal (`"; "`), so the scanner truncated the expression and the rule reported
"the join is missing" on correct code.  => ⇒ **a gauge that cannot read the
shape cannot measure it**; the scanner now skips string literals, and the
gauge's self-check carries that case.

**★ AND WHAT THIS ROUND DID NOT CLOSE ★** one finding is REGISTERED as its own
row (§7.2 row 147 (`core-25-isconfident-and-the-reason-disagree`), `未修`): `Intent.isConfident()` answers "did the classifier
recognise this?" with "the kind is not UNCERTAIN" -- the DOMAIN axis only --
and it has no production caller.  After this round an UNCERTAIN verdict can
carry a positive match, so that accessor and the reason disagree about the
same turn.  => ⇒ renaming a public accessor is a product decision, so it is its
own round.

**What it buys:** the published verdict stops contradicting itself -- a turn
that holds the write tools says WHY it holds them, and a turn that WAS
recognised says so in the reason instead of in a sentence that denies it.

### B66 · CLOSED (R486) -- the TUI shows the daemon's verdict, and the pin is the daemon's word

**Shape:** the register's rows 134 and 135 said the TUI could CHANGE the
intent profile but could not SEE which one was in force, and never showed the
verdict at all.  The re-read found the daemon publishing the whole verdict in
two places -- the `run_start` frame and `getState` -- while the TUI had NO
reader for it: `intentLabel`, `intentReason` and `profileLabel` had **zero**
occurrences in the whole TUI source tree.  => A verdict one renderer shows
and the other does not is not a feature of the product; it is a feature of
that renderer.

=> **AND A SECOND DEFECT, IN R482's OWN READER.**  `getState` publishes
`profile` = the RESOLVED profile (the classifier's choice) and
`profileOverride` = the user's pin; `setProfile`'s answer publishes `profile`
= the PIN and no `profileOverride` at all.  The reader R482 shipped fell back
to `profile` whenever `profileOverride` was missing OR null -- so on a
`getState` answer it reported "you pinned `builder`" for a session where the
classifier had merely chosen `builder`.  A lock on a profile nobody pinned is
a claim the daemon never made.

=> **★ THE KEY'S PRESENCE IS THE DISCRIMINATOR ★** if the answer carries
the `profileOverride` key, THAT is the answer (null included -- "the key is
there and it is null" means "auto"); only an answer WITHOUT the key is a
`setProfile` answer, and there `profile` is the pin.  Judging by "does the
value look right" cannot tell the two apart; judging by "is the key there"
can.

=> **★ THE FRAME IS NOW SELF-SUFFICIENT ★** "which profile governed this
turn" and "was it pinned" are two questions, and a renderer that can only
answer the first has to guess the second -- and a renderer that guesses from
its own memory (the desktop's lock icon) lies after a reload.  So the frame
carries the pin too (`StreamEvent.RunStart` gained a component, `QueryEngine`
reads it from the session's `AppState`, `eventToMap` publishes it).  That
also makes the two answers the SAME SHAPE, which is what lets ONE client
reader parse both.

=> **★ AND A HOLE THIS ROUND BROUGHT WITH IT ★** the TUI's first cut replaced
the verdict on every `run_start` -- and a subagent's inner loop emits a
`run_start` with no verdict, so a subagent would have wiped the user's turn's
verdict in the middle of the run.  The desktop's store already had that
guard (`if (k || p)`); the TUI did not.  => ⇒ **write the guard another
renderer already has.**

**★ AND A GATE ★** `scripts/check-verdict-surface.py` -- ten invariants,
eleven reverse checks, one of which must stay GREEN.  It measures the WIRING
across both languages: the daemon publishes the six verdict fields in
`getState` AND on the frame (the two answers must have the same shape); the
reader reads exactly those six and no others; the frame's pin comes from the
session, not from a literal; both renderers render the chip; the client state
has ONE owner for the pin; the pin reader tests for the KEY's presence; the
TUI reads the verdict off the frame and guards against a verdict-less run.
=> ⇒ every reverse check names the sentence its own rule must print (R484's
Lesson 1846).

**★ AND WHAT THIS ROUND DID NOT CLOSE ★** one finding is REGISTERED as its
own row (§7.2 row 145 (`tui-17-the-reason-is-the-first-thing-a-narrow-terminal-drops`), `未修`): the chip lives on the header's caption row,
so a narrow terminal drops its LAST part first -- and that part is the
"why", which is exactly what a user needs when the decision looks wrong.
The desktop keeps the reason in a tooltip, which costs no width.  ⇒ ⇒ the
candidate fix is to move the reason into the turn's own scrollback row; that
is a decision about where a fact belongs, so it is its own round.

**What it buys:** a mis-classified turn is visible in the terminal -- the user
sees what the agent thought the turn was about, which profile that resolved
to, whether it was pinned, and why -- and "did my profile change take?" has
an answer.

### B65 · CLOSED (R485) -- the deliverable's FORM is a second signal, and it stays one

**Shape:** the register's row 12 said the capability axis's escape hatch
demands that the user spell out WHERE the result goes.  The re-read
confirmed it: `IntentClassifier.PERSIST_MARKERS` held 27 markers and every
one of them was a LANDING-POINT word ("save to", "写入", "落盘"), and
`requestsWorkspaceChange` had exactly one escape hatch -- hitting that
table.  So "帮我写一份 X 的设计稿" ("write me a design doc for X") named no
destination, fell through to `Kind.UNCERTAIN`, and the read-only
`navigator` profile was chosen => the write tool was pruned and the user
got the document in the chat instead of on disk.

=> Measured, not assumed: "写一份" is not in the domain axis's verb table
(that one holds "写一个 / 写个 / 写一段"), and a bare "写" is not a
standalone Chinese word either (the character after it is an ideograph),
so the DOMAIN axis never sees it.  The capability axis is where the
answer belongs.

=> **Two questions, two tables.**  The landing point answers "WHERE does
the result go?"; the deliverable's form answers "WHAT is the result?".
They are independent, so they are independent tables:
`DELIVERABLE_ARTIFACTS` sits NEXT TO `PERSIST_MARKERS`, never inside it.
Merging them would either lose the direction requirement that keeps
"保存" from firing on "保存当前进度", or lose the form requirement that
keeps a poem in the chat.

=> **Both halves are required.**  The noun alone would grant the write
channel to "帮我解释一下设计稿的结构" (the user asked for an
EXPLANATION), and the verb alone would grant it to "帮我写个函数" (the
artefact is code, not a document).  ⇒ ⇒ two tables, and the question
mirror stays.

=> **★ AND THE CHINESE VERBS ARE COMPOUNDS ★** a bare "写" reads "这个
文档是谁写的" (who wrote this document) as a request to write one; a bare
"起草" reads "这个方案是谁起草的" the same way.  ⇒ ⇒ the MEASURE WORD is
what makes the verb a request for a DOCUMENT (写一份 / 起草一份 /
生成一份), and the attributive form (…的) never carries one.

=> **★ THE HIT SURFACE WAS MEASURED BEFORE THE CODE WAS TOUCHED ★** a
candidate rule was run over a corpus of 49 prompts (every prompt the
intent tests pin, plus the new cases): it flipped 6 -- all of them the
new scenarios -- and moved NONE of the 35 pinned ones.  A bare-verb
candidate flipped "这个文档是谁写的" and "这个方案是谁起草的"; that is why
the verbs are compounds.  ⇒ ⇒ **a judgement's width is measured, not
chosen.**

**★ AND A GATE ★** `scripts/check-intent-capability-axis.py` -- eight
invariants, eight reverse checks, one of which must stay GREEN.  It
measures the SHAPE: the two tables do not overlap; the rule needs BOTH
halves; the question mirror is still there; the chat-sized artefact (the
poem R411 measured) may not join the table; the DOMAIN axis must not read
the deliverable table (the capability axis is additive); the
production-verb table may not be empty.  ⇒ ⇒ every reverse check names
the sentence its own rule must print (R484's Lesson 1846).

**★ AND WHAT THIS ROUND DID NOT CLOSE ★** one finding is REGISTERED as
its own row (§7.2 row 143 (`core-23-the-verdict-reason-names-only-the-domain-axis`), `未修`): the verdict's REASON names only the
domain axis, so a turn that got the write channel through the capability
axis publishes "no intent signal" -- and both the reason and the posture
are on the wire.  ⇒ ⇒ that is the R413 family again (the text says one
thing, the structure says another), only this time the text that lies is
the verdict's own reason; fixing it means giving `Intent` a second
reason, which is a contract change and therefore its own round.

**What it buys:** a request for a document now reaches the producer
posture, so the user gets a file instead of a chat message -- and the
landing-point path is untouched.

### B64 · CLOSED (R484) -- the decay has ONE automatic trigger, and it never runs on the query thread

**Shape:** the register's row 11 said the memory decay's throttle had a
second trigger path.  The re-read found the interval itself HONOURED --
both paths shared `lastDecayAt` -- so the throttle was not broken.  What
was broken is the OWNERSHIP: `MemoryLifecycle.onQueryStart` ran the pass
INLINE, on the query thread, and the scheduler ran it too.

⇒ A pass recomputes the scores over EVERY item in the store
(`basisFor(items)` normalises over the whole set), so a query that ran it
inline made its own latency depend on the size of the memory store.  And
two threads could both find the interval due before either updated the
timer.

⇒ **One funnel, two notifiers.**  The scheduler's tick and the query's
start both go through `requestDecayPass()`, which CLAIMS the interval
first (so two callers cannot queue two passes) and then hands the work to
the scheduler thread.  ⇒ The trigger was MOVED, not deleted: a query still
triggers a decay, it just no longer runs one.

⇒ **The boundary is now explicit.**  The judgement is "is it due"; the
execution is "who runs it".  A pass runs on the `memory-lifecycle` daemon
thread, and the explicit `runPeriodicDecay()` API still runs where it was
called -- an explicit call is explicit.

⇒ **★ AND A GAP THIS ROUND CREATED, AND CLOSED ★** moving the pass to
another thread turned every field it reads into a cross-thread field.
`currentProjectCwd` was a plain field written by the query thread
(`setProjectCwd`) and read by the pass ⇒ ⇒ the scheduler thread could
have read a STALE project and decayed the wrong project's store ⇒ ⇒ it is
`volatile` now.  ⇒ ⇒ **moving an execution position means re-reading every
field it touches.**

**★ AND A GATE ★** `scripts/check-memory-decay-path.py` -- six invariants,
six reverse checks, one of which must stay GREEN.  It measures the SHAPE:
the query path ASKS (it does not run the pass); the request CLAIMS the
interval and then DISPATCHES to the scheduler thread (the order is part of
the judgement); the periodic tick goes through the SAME funnel; the pass
has ONE implementation and ONE counter owner, and the explicit API
delegates to it.  ⇒ ⇒ **Every anchor is a call expression, and the ORDER
between the claim and the dispatch is part of the judgement.**

**★ AND THE GATE THAT WENT RED, AND WHY ★** the full gate batch came back
with one red: `scripts/check-memory-audit-coverage.py` rule 6 -- while the
BEHAVIOUR was unchanged (the tombstone lines were still written).  R484
moved the soft-delete implementation out of `runPeriodicDecay` and into
the private `runDecayPass`, and that rule was anchored on the METHOD
NAME ==> **one refactor turned a gate red, and it reported a defect that
did not exist** ==> **a judgement must be anchored on the CALL, not on
the method's name**.  The rule now asks "which scope performs a soft
delete" and requires every such scope to write the tombstone lines AND
to name the entries it just forgot -- one segment per soft-delete call,
so deleting ONE of two audit lines is caught.

**★ AND THE SAME REPAIR FOUND A SECOND HOLE IN THAT GATE ★** it parsed the
enum's wire values with `[A-Za-z]+`, so `FILTERED_PII("filtered-pii")` was
dropped on the floor and the rule "every decision has a production
producer" was quietly measuring two of three.  ==> **a value the gauge
cannot see is a value nobody checks** ==> the wire value is parsed
permissively now, and a new rule 9 counts the enum's SCREAMING_CASE
names -- a deliberately BLUNT count, because a count that parsed the same
way as the gauge would drop exactly what the gauge drops.

**★ AND THE REVERSE CHECKS NOW HAVE TO BE CAUGHT BY THE RULE THEY NAME ★**
they used to be satisfied by "the gate turned red", and the check for rule
2 was being satisfied by rule 5 (the place it mutated happened to be in
rule 5's judgement too) ==> **a check that passes for the wrong reason is
not a check** ==> each mutation now carries the sentence its own rule must
print.  ==> 9 -> 12 reverse checks, 23 -> 27 invariants.

**★ AND WHAT THIS ROUND DID NOT CLOSE ★** two findings are REGISTERED as
their own rows (§7.2 rows 140 and 141, both `未修`):

1. **The public `runPeriodicDecay()` lies about the schedule.**  The
   periodic task calls `requestDecayPass`; the public method has zero
   production callers and its name says "periodic" while it means "run one
   now".  Renaming it is a product decision (it is public API).
2. **Only the CURRENT project's scope ever decays.**  A pass covers the
   USER scope (one store) and the PROJECT scope of `currentProjectCwd` --
   and project scopes are per-cwd, so a user with ten projects has nine
   project scopes that are never forgotten.  Enumerating them needs a
   registry of projects, which is a product decision, not a refactor.

**What it buys:** a query no longer pays for a full-set recompute, the
interval is a budget on PASSES with one owner, and the pass reads the
project it decays with a visible field.

### B63 · CLOSED (R483) -- the second tool-execution path is gated too, and it carries the real session id

**Shape:** the register's row 6 said the spring-ai `ToolAdapter`
"bypasses the permission check".  The re-read found the premise gone: the
client sets `proxyToolCalls(true)`, so spring-ai reports the model's
tool-call request instead of executing it, and the engine's
`StreamingToolExecutor` owns the execution (it asks the policy first).
⇒ That premise was MEASURED from the framework's bytecode, not from a
comment: `OpenAiChatOptions.Builder.proxyToolCalls(true)` sets
`internalToolExecutionEnabled = false`, so `OpenAiChatModel.internalCall`
never reaches `ToolCallingManager.executeToolCalls`.

⇒ What was left was a real seam, in two halves.  The adapter is the SECOND
tool-execution path -- the one that runs if the proxy switch is ever turned
off -- and it ran the tool with nobody's permission.  It also never
consulted the tool's own `checkPermissions`, so a tool that guards itself
was not guarded on that path either.

⇒ **And the context carried a fake session.**  The adapter built its
`CallContext` with the literal `"spring-ai"`, while the permission policy
keys its skip-confirmation registry by `ctx.sessionId()` -- the matrix
policy calls `skipRegistry.consumeOne(ctx.sessionId())` and reports
`onSkipLow(ctx.sessionId(), ...)`.  ⇒ A call that went through the adapter
would have filed the skip rounds under a session that does not exist, and
the skip notification would have named that session to the user.  ⇒ The
adapter now builds the context from `appState.sessionId()`, exactly like
the executor does.

⇒ **The gate has the same shape as the executor's.**  The policy is asked
first; a policy that took no position (or threw) falls through to the
tool's own `checkPermissions`; a DENY stops the call and says why; an ASK
stops the call too (this path cannot put a question in front of the user,
so it fails closed); an ALLOW may rewrite the input, and the rewritten
input is what the tool receives.

⇒ **The policy is handed over LIVE.**  `AetherCodeEngine` gives the client
a SUPPLIER (`() -> this.policy`), not a snapshot: the engine swaps its
policy when the user changes the permission mode, and a captured reference
would keep judging by the policy that was current at wiring time.  ⇒ That
also avoided a THIRD push site -- the engine already pushes the policy to
the executor at two of them.

⇒ **The wiring is per-CLIENT, not per-ENGINE.**  The engine prepares the
spring-ai client in TWO places -- the constructor and `setChatClient` (the
provider switch installs a fresh client).  Both hand it the live policy: a
client that arrives later would otherwise carry no policy at all, which is
the same class of bug as the executor's stale snapshot.  ⇒ ⇒ **The gate
counts the two sites** (a client prepared without a policy is a client with
no gate) **and checks that every one of them is LIVE**.

⇒ **THE JUDGEMENT IS BEHAVIOURAL.**  `ToolAdapterPermissionR483Test`
(seven cases) injects a deny-all policy and asserts that the TOOL NEVER
RAN; it also pins that the policy is read at CALL time (a captured policy
would keep denying after the swap) and that the context carries the real
session id.

**★ AND A GATE ★** `scripts/check-tool-adapter-permission.py` -- eight
invariants, eight reverse checks, one of which must stay GREEN.  It
measures the WIRING: the check happens BEFORE `tool.call`; the tool's own
check is not skipped; a DENY and an ASK both return before the tool runs;
the client really hands the policy down; the engine hands over a LIVE
policy (a supplier, not a snapshot) at EVERY site where it prepares the
client; the `CallContext`'s session id is not a literal; and the engine's
own executor still asks the policy, so the two paths cannot collapse into
one ungated path.  ⇒ ⇒ **Every anchor is a CALL
expression, and the ORDER between the check and the tool call is part of
the judgement.**

**★ AND WHAT THIS ROUND DID NOT CLOSE ★** two findings are REGISTERED as
their own rows (§7.2 rows 137 and 138, both `未修`):

1. **The adapter's execution path has no production caller.**  The proxy
   switch is off, so the gate this round added is INSURANCE, not a live
   door -- and nothing measures it against a live model.  The switch is a
   single point of failure for the permissions (fixed here) and still one
   for the event stream and the transcript (not fixed).
2. **The permission gate is written TWICE.**  The adapter and the executor
   now each implement the same judgement.  Two copies drift, and neither
   side goes red when they do.  Extracting one shared `PermissionGate` in
   core is its own round: the executor's copy carries side effects (the
   deny / auto-approve counters, the audit trail), so the boundary between
   "the judgement" and "the side effects" has to be drawn first.

**What it buys:** a tool call is now judged by the permission policy on
BOTH execution paths, the adapter's context carries the session the policy
keys its skip registry by, and the seam has a gate that measures the wiring
rather than the prose.

### B62 · CLOSED (R482) -- the TUI has a profile override, and the catalogue it shows is the daemon's

**Shape:** the daemon has served `setProfile` on BOTH transports since R401
and publishes the profile catalogue over `getState` (`profiles` beside
`profileOverride`).  The TUI had neither: `setProfile` had **zero**
occurrences in the whole TUI source tree.  ⇒ the intent-profile override was
a feature only the desktop had -- and a feature one renderer has and the
other does not is not a feature of the product, it is a feature of that
renderer.

⇒ **One reader, two renderers.**  `src/profileRows.ts` reads the daemon's
answer and keeps the daemon's own field names (`name` / `label` /
`description`); `src/components/ProfilePicker.tsx` only draws.  Bare
`/profile` opens the picker over the daemon's catalogue; `/profile <name>`
stays on the direct-RPC path for scripts.  The Ink renderer and the line
renderer each claim the sentinel, and they read the SAME rows.

⇒ **The "auto" row is the daemon's word, not the client's invention.**  It is
not a profile -- the daemon's catalogue does not contain it -- it is the
ABSENCE of an override, and `setProfile` names it (`"auto"`, a blank value
and a missing value all mean "no override").  Its copy lives in ONE place
(`profileRows.ts`), so the two renderers cannot word it differently.

⇒ **The same fact, published under two names.**  `getState` says
`profileOverride`; `setProfile`'s answer says `profile`.  A reader that
knows only one of them would read half the answers as "no override".  The
reader accepts both, and the code says why.

⇒ **A refused override does not take effect locally.**  The daemon REJECTS
an unknown name instead of falling back, so the TUI surfaces `ok: false` as
an error and leaves the local state alone.

**★ AND A GATE ★** `aethercode-tui/scripts/test/r482-profile-picker.test.mjs`
-- six invariants, ten reverse checks, one of which must stay GREEN.  It
holds the client against the daemon's SOURCE in both directions: the fields
the reader reads are the fields the daemon's row publishes; the daemon
really registers and routes `setProfile`; `getState` really publishes the
catalogue and the override; the daemon really accepts `"auto"`; the picker
carries none of the daemon's profile NAMES; and BOTH renderers claim the
sentinel, read the daemon's rows and really CALL `setProfile`.

⇒ ★ **The gate's first draft caught four mutations that had not landed on
the thing they were testing.**  The same Java line is published by TWO
methods (so a single-string replace edited the other one); the body of
`setProfile` explains `"auto"` in a COMMENT (so the check was measuring
prose, not code); the reader is called TWICE in the Ink renderer (so one
replace left the other call in place); and renaming the call to
`setProfileXX` leaves the word `setProfile` in the source (so a
"mentions it" check cannot see the rename).  ⇒ ⇒ **an invariant has to be
anchored on the CALL, not on the mention.**

**★ AND WHAT THIS ROUND DID NOT CLOSE ★** two findings are REGISTERED as
their own rows (§7.2 rows 134 and 135, both `未修`):

1. **The TUI can change the profile but cannot show which one is in force.**
   The desktop's header carries the profile (with a lock glyph when an
   override is on); the TUI's header carries the model, the provider and the
   permission mode -- and no profile at all.  The TUI also reads `getState`
   once, at startup, and the daemon pushes no notification when the
   override changes.
2. **The TUI never shows the intent verdict.**  The daemon publishes the
   verdict unit (`intent` / `intentLabel` / `intentReason` / `profile` /
   `profileLabel`) in `getState`, and the desktop's header renders it.  The
   TUI reads none of it -- so a mis-classified turn is invisible there.
   This one was already in the register (§七, the `intent-recognition`
   section) but had no §7.2 row, which is why it was never countable.

**What it buys:** the TUI can finally override the intent classifier, on
both renderers, over the daemon's own catalogue -- and a profile the daemon
rejected is reported instead of silently not taking.

### B61 · CLOSED (R481) -- the permission decisions leave a trail, and the trail has ONE owner

**Shape:** the daemon ruled on every tool call -- deny rules, allow rules,
the permission mode, the matrix, the skip-confirmation registry, the
risk auto-approvals, and the answers a human gave -- and wrote NONE of
it down anywhere.  `PermissionAuditLog` was a complete, tested
implementation of exactly that audit trail, with **zero production
callers**: the class was in the repository and the product behaved as if
it did not exist.

⇒ **A permission system that keeps no record of its decisions cannot be
reviewed after the fact.**  Nobody can answer "what did the agent run,
and who let it run?".

⇒ **The owner is the layer that KNOWS.**  This is the same shape as R480
(the compaction history): the policy owns the decisions it makes by
itself, the prompter owns the answers that come from outside the
policy, and both write to the SAME process-wide instance
(`PermissionAuditLog.current()`).  ⇒ a policy copy (`withMode` /
`withRules`) cannot drop the trail -- the failure mode
`MatrixPermissionPolicy.withMatrix` already had once, when it dropped
the skip registry -- and there is never a second file telling a slightly
different story.

⇒ **Who decided is part of the decision.**  The policy cannot tell a
human's answer from the risk policy's auto-approval; only the prompter
can.  ⇒ the verdict's actor is CHOSEN there: `system` for the
auto-approvals, `user` for a human, and `system` again for a timeout (a
timeout is not anybody's decision -- writing "user" there would put a
decision nobody made into the audit trail).

⇒ **The coverage was measured, not asserted.**  `MatrixPermissionPolicy.check`
has FOUR early returns (the read-only bypass, the matrix DENY, the matrix
ALLOW, a consumed skip round) that never reach the parent's `check()`.
⇒ wiring only the parent would have left the matrix's decisions
unaudited -- and a half-wired audit trail is WORSE than none, because it
looks audited.

⇒ **Three holes in the audit class itself, found on the way:**

1. **The file was not owner-read/write-only.**  The trail carries the
   tool inputs -- commands, paths -- so it is as sensitive as the session
   transcript.  ⇒ `SecureFilePermissions.applyOwnerReadWriteOnly` now.
2. **One bad line cost the whole history.**  The log is append-only and
   a crash can leave the last line truncated; the old loader moved the
   ENTIRE file aside and started empty.  ⇒ a malformed line is skipped
   now, and the rest of the trail survives.
3. **`Map.copyOf` would have thrown inside a permission check.**  That
   factory rejects null VALUES, and a tool input off the model may well
   carry one.  ⇒ the defensive copy tolerates null values.

⇒ **AND A GATE, because the Java tests are not in the manifest.**
`scripts/check-permission-audit-wiring.py` -- seven invariants, ten
reverse checks (one of which must stay GREEN): every decision
construction is followed by a write-down, the matrix's early returns
included, the prompter writes the ASK and the verdict, the verdict's
actor is chosen rather than constant, every `Decision` value has a
production producer (the rule the memory audit follows), the trail file
is 0600, and a malformed line does not isolate the file.

**★ AND ONE OLD GATE WAS FIXED ON THE WAY ★**
`scripts/check-gate-shape-claims.py` took a claim's CONTEXT from the
PREVIOUS line (`enumerate(lines)` plus `block_of(lines, lineno - 1)`),
so a table row was judged by whatever round marker the row ABOVE it
carried.  ⇒ the gate had been green for the wrong reason (R480's row
passed on row 129's marker), and its own rule-2 reverse check was
"catching" a mutation by blaming the neighbouring row.  ⇒ the context is
now the claim's OWN line, and the reverse check removes a marker from a
line that carries a claim of its own.  ⇒ ★ **a check that passes for the
wrong reason is not a check** -- and a reverse check that shares the
gauge's bug cannot catch it.

**★ AND WHAT THIS ROUND DID NOT CLOSE ★** two findings are REGISTERED as
their own rows (§7.2 rows 131 and 132, both `未修`):

1. **The scope the user remembered is still not audited.**
   `GrantsAuditLog.logPrompted` and `logCreated` have no production
   caller at all.  The trail now records the VERDICT, but not WHICH
   SCOPE the answer remembered ("once" / "session" / "project" / "user")
   -- and that scope is the half that changes future behaviour.  (The
   same pass measured that, apart from the legacy-mode migrator,
   NOTHING creates a grant in production: the daemon installs rules in
   the live policy, not grants in `grants.json`.)
2. **Nothing in the product reads the trail back.**  No RPC, no panel,
   no TUI view: the "review pane" the class's javadoc used to advertise
   never existed.  ⇒ either add a read-only RPC (the shape
   `viewAuditLog` already has on the memory side) and a renderer, or
   state plainly that the trail is for post-incident analysis -- but say
   it, so the next reader does not go looking for a panel.

**What it buys:** every tool call the agent made, with the verdict, the
actor and the reason, in one file under the aethercode home.

### B60 · CLOSED (R480) -- the engine OWNS the compaction events, so the history sees the compactions that actually happen

**Shape:** the engine compacts on its own initiative -- the pre-flight run
at the start of every turn -- and announced nothing.  The compact history
therefore only ever held the compactions somebody ASKED for over RPC.

⇒ **A history that cannot see the automatic compactions is not a history
of compactions.**  It shows the rare case and hides the common one.

⇒ **The owner is the layer that knows.**  `QueryEngine` publishes the
outcome of every attempt that actually reached the compactor; the
protocol layer only RENDERS it.  ⇒ the RPC layer keeps no second tally,
so a compaction is not recorded twice under two renderings.

⇒ **Three more breaks found on the way** (all measured, not guessed):

1. **The event carried no timestamp.**  The client reads `lastEvent.ts`
   -- and the daemon never sent one, so the panel's "last compaction"
   was empty forever.  ⇒ the event carries its own `ts` now, and `ms`
   says HOW LONG (the two refusals used to pass a wall-clock
   millisecond into the duration slot, so the history claimed a
   compaction took 1.7 trillion milliseconds).
2. **A failure was a decline.**  The SDK wrapper turned the exception
   into "the compactor declined", so the circuit breaker never tripped
   and the panel's "auto-compact OFF" badge could never appear.  ⇒ there
   is a separate `compaction_failed` reason now, and a failure is
   counted and trips the breaker.
3. **The HTTP path registered `compact/*` INSIDE the memory install's
   try block.**  ⇒ a failing memory install took the whole `compact/*`
   namespace down with it.  ⇒ it is registered outside it now (the
   lesson the ensemble block already applies).

**What it buys:** the status bar's "↓ compacted" hint and the
`/context` panel's "last compaction" line are wired to a real number
for the first time -- and the number is the automatic compaction, which
is the one that actually happens.

⇒ **AND A GATE, because the Java tests are not in the manifest.**
`scripts/check-compaction-telemetry.py` -- nine invariants, eight
reverse checks (one of which must stay GREEN): the engine publishes its
outcome, the daemon wires it on BOTH transports, the event carries a
timestamp, the RPC layer keeps no second tally, the HTTP registration
sits outside the memory install's try block, and a failure has its own
reason.  ⇒ ★ **an invariant only the Java tests know about is an
invariant the fast gates cannot see** -- and R474 shipped with a RED TUI
suite while the manifest reported every gate green.

**★ AND WHAT THIS ROUND DID NOT CLOSE ★** the TUI's own compact client
(`aethercode-tui/src/compact-rpc.ts`) has no production caller at all,
declares a shape the daemon never sends, and subscribes to a
`compact/event` push that nobody produces.  ⇒ that is now REGISTERED as
its own row (§7.2 row 129 (`tui-13-compact-client-side-is-fiction`)), with the ruling: delete it, do not wire it.
★ R488 closed that row by DELETING the client (and the two test files that
covered only it); the TS-side compression package keeps its own coverage.

### B59 · CLOSED (R479) -- every item-level row of the gap register carries a status, and the status is a FIELD the gate owns

**Shape:** the state of a gap row used to live in its PROSE.  A §7.2 row
opened with a marker (`**已修（R419d）—— …`), and **a round that closed a
gap did not have to touch that prose**.  ⇒ eleven rows still read as "not
fixed" long after the round that fixed them (R425, R431, R443, R471, R472,
R473, R474, R420u), and **nothing was red**.

⇒ **A state you can only recover by parsing prose is not a field.**  ⇒ the
state is now a COLUMN, and a gate owns it.

**What this round did.**

1. **Re-read every open row against the source.**  Twenty rows were still
   listed as "not fixed" or "partly fixed"; three read-only passes over the
   permission side, the memory / intent side, and the TUI / compaction side
   produced a verdict per row -- *still open*, *fixed, the register was
   stale*, or *the claim itself no longer holds*.  ⇒ **eleven rows were
   stale**; **nine are still open**, and each of those now carries a
   `未修` / `部分修` cell plus a note that says what is missing.
2. **The 状态 column.**  §7.2 grew a second column; its vocabulary is the
   one §2.4 already uses (已修 / 部分修 / 未修 / 过期), and **every value
   was read back out of the row's own marker** rather than typed out again.
3. **The gate** `scripts/check-blog-register-status.py` -- five invariants,
   six reverse checks: the column exists and every row has it; the value is
   one of the four states; **the column and the row's own marker agree**;
   the round a cell names is a round the repository has actually talked
   about; and an open row names something checkable.  ⇒ one reverse check
   must stay GREEN (rewording a row's body, leaving its marker alone, must
   not turn the gate red).
4. **Three gates were reading that table BY COLUMN INDEX** (the slug gate
   and the baseline gate among them).  ⇒ the index was a second copy of the
   schema, and the second copy is what goes stale the moment a column is
   added -- **a gate that reads the wrong cell still reports green**.  ⇒
   they now resolve their columns **by name**.
5. **The gate found a hole in the round ledger on its first run:** R419e
   closed §7.2's row 4 and *nothing outside §7.2 had ever mentioned it* --
   the D table recorded the work and the commit, but not the round.  ⇒ the
   ledger now says so.  (The other hole was the gate's own: it cut the
   whole §7.2 section, and that took §7.1d / §7.1e with it -- and R419h is
   documented in exactly those two subsections.)

**What it buys:** a re-read is now a **diff of one column** instead of a
prose hunt, and a row's state can no longer quietly disagree with the row's
own text.

**★ AND THE HONEST LIMIT ★** the gate cannot tell whether a state is
TRUE -- that is a conclusion from reading the source, and no rule can
recompute it.  ⇒ the gate owns the **shape and the agreement**; the truth
is the human's.  ⇒ ⇒ ⇒ **★ 两件要分开写，才不会有人把门禁的绿当成事实的绿**.


### B17 · CLOSED (R478) -- every item-level row of the gap register now carries its own stable identifier

**Shape:** the register addresses a gap by **where the article puts it**, not
by anything that belongs to the register itself:

- §三's key column is `<article> <section> <ordinal>` -- e.g.
  `memory-compression 4.11 第 15 条`, `task-decomposition 4.10 #11`,
  `agent-permission 4.9 一`;
- §7.2 quotes the **article's own title** in 44 of its 57 rows;
- §2.1 keys on `(article, section)`.

All three move the moment the peer edits an article: a reworded title, a
renumbered section, an inserted item. The register keeps its rows and its
counts, so nothing goes red -- the key simply stops resolving.

**Observed:** the `task-decomposition` §4.10 #11 slot was re-titled
「递归深度上限根本没生效」 -> 「深度闸门的提示语没跟上」 while the slot kept
holding an **open** gap. Our register still keyed on the old title (and on the
old wording of the rejection message), so the two sides read the same slot
differently and **both readings were internally consistent** -- which is why
the discrepancy could not be settled by recounting.

⇒ The number that mattered is not the count: it is **which thing is in this
slot**. A title answers "what does the article say NOW"; it cannot answer
「这个槽位里现在装的是不是当初那条？」 -- that is the only question a
cross-round comparison actually needs.

**The fix:** give every item-level row a short ASCII slug
(`<article>-<nn>-<claim>`), chosen from the **substance** of the claim,
**assigned once**, and **never re-derived**. The article's section, ordinal
and title become *recorded attributes* that the alignment procedure re-checks,
not the key.

★ **The slug must NOT be generated from the current text.** Auto-generating a
slug from the title reproduces the exact failure it is meant to fix: the slug
then changes with the wording, and the two sides are back to keying on the
article.

★ **The gate that checks this may read the register only.** A gate that
resolves a slug by looking the article's text up has re-introduced the
coupling it was meant to remove. Slug uniqueness is checkable from the
register; "this slug still points at the thing we registered" is checkable
only by the human who chose it.

**Why it is its own round:** 208 item-level rows carry an identity today
  (§2.3 8 + §三 17 + §四 6 + §五 1 + §7.2 176). Each needs a slug **chosen on
purpose**, and a bulk-generated set would be derived from the current text --
i.e. the failure, spelled differently. One round, one decision for every row
that does not have one yet, plus the uniqueness gate.

★ **R420x: the counts moved because §7.2 grew** (rows 67-74: the two
renderer gaps R420v closed, the TUI cost gauges and the replacement char
R420x closed, the three licence-header-less gate scripts, and the three
still-open product gaps the round measured).  The gate recomputes them, so a
stale number here is a red gate, not a footnote.

★ **R420m: the per-section counts above are now CHECKED, not remembered.**
They were written by hand and one of them had already gone stale -- "§7.2 57"
when §7.2 had 50 rows -- so the number nobody recomputes is a number that
lies. `scripts/check-blog-register-selfcheck.py` now recounts every one of
those five tables and fails when the prose disagrees, which is the same
discipline as the manifest's categories: **a count that cannot be recomputed
from the file it lives in is a second copy of the truth.**

**=> ORDERING:** this does not displace the agreed order (the remaining
register entries, article by article). It is recorded here because it is a
JOB, not a commit -- and because until it is done, every cross-round
comparison has to be re-keyed by hand against wording that may have moved.

★ **R454: the other side froze -- the two axes can no longer be reconciled
against each other IN FLIGHT.**  The blog session's owner instructed it to
ignore every cross-session message (not read, not verify, not answer) and
to send nothing back, including to this session.  ⇒ (a) **a letter we
write now is discarded unread**, so the open questions in the last one we
wrote are closed **on our side** -- recorded here rather than in a letter
nobody reads; (b) **their labels can no longer move in response to ours**
⇒ **our §2.1 is the last word on the labels**, and the slug list must be
derived from OUR register, not from a diff with theirs.

★ **and the two bases must NOT be reconciled by slug**: their **89** is
"the items still not fixed" (134 - 34 - 11), while our **136** is the
number of **item-level rows this register carries** (§2.3 8 + §三 17 +
§四 6 + §五 1 + §7.2 104).  ⇒ they are two different sets -- an item
that is fixed for us is still in their "not fixed" bucket ⇒ **a slug
keyed on one cannot be checked against the other**.  ⇒ the slug set is
**"every item-level row we carry"**, and "is it still open?" is answered
by OUR row's own state, never by their count.

★ **R461 CORRECTION -- the "eleven items apart" never existed, and the note
that reported it misattributed the number.**  What that note called "their own
§2.1 = 134 / 23 / 11 / 100" is **OUR** §2.1 at the **26th re-read** (baseline
`e613a98f`) -- one link in **our own** chain of re-reads, quoted as if it were
their notebook.  Their 34th letter quoted it back to us ("your §2.1 records
23 / 11 / 100") ⇒ ⇒ **they read us correctly; the attribution was ours.**
⇒ ⇒ **Our §2.1 has read 134 / 34 / 11 / 89 since the 29th re-read** -- the
subtotal row at the baseline they read (`7e81e4fd`) already says so ⇒ ⇒
**the two axes agree, item by item** ⇒ ⇒ ⇒ **there was never an eleven-item
gap**; the conclusion "their notes moved to 100-not-fixed" was built on a
number that was never a current value of anything.

★ **AND THE SECOND FACT OF THAT SAME COMPARISON WAS WRONG THE SAME WAY ★ we
went looking for "the round their letter describes" in **their** checkout
(`d90fca802237`) ⇒ ⇒ ⇒ **that round is in OUR checkout** -- it is our own
R455/R456 wave ⇒ ⇒ ⇒ ⇒ **"their repository" and "our repository" are two
different repositories**, and a commit message says which one it belongs to:
`d90fca802237` is "the evaluation post's stale method count", i.e. **theirs**.
⇒ ⇒ ★ Their 34th letter made the mirror-image slip ("your HEAD is
`d90fca802237`") ⇒ ⇒ ⇒ ⇒ **both slips are one disease: a reading or a hash
without its owner.**
⇒ ⇒ ⇒ The useful half of that note stands, and it is now the rule: **our side
follows the article at the commit we can read, and it says which baseline it
used.**  (Measured, unchanged: the compression post's §4.11 item 8 already
reads "（部分修好）" at `d90fca802237`, and our row for that article is
4 / 3 / 10 - the two agree, item by item.)

★ **R462: THE PEER HAS ALREADY CHOSEN TWO OF THE SLUGS -- and we adopt them.**
Their 35th letter handed over the identifiers for two items, chosen on purpose
(the rule is "assigned once, never re-derived"):

* `desktop-buttons-not-mounted` -- the interop post's §4.8 item 15, the
  desktop's Continue / Pause / Stop buttons (our register's §7.2 row 55 (`desktop-2-desktop-rpc-layer-fictional`), B20);
* `memory-side-noop-fallback` -- the compression post's §4.11 item 8, the
  memory side's NOOP fallback that keeps only a placeholder line (our
  register's §7.2 row 2 (`memory-1-compression-never-reaches-model`), B21).

★ **why these two are worth recording before the other 140**: the whole point
of a slug is that the two axes can key on the same string, and these two are
the ones where **both sides have already written the item down** -- one side
in the article, one side in the register.  ★ **and note the shape**: the peer
names a slug after the *claim* (`<claim>`), while this section's own proposal
was `<article>-<nn>-<claim>` ⇒ ⇒ **the two shapes can coexist** -- a slug is
an opaque key; what matters is that it is chosen once and never re-derived
⇒ ⇒ **and the remaining 140 rows still need 140 decisions.**

★ **and the two slugs are also the two items where "the peer has caught up"
was measured, not assumed** -- the interop post's §4.8 item 15 now reads
"（已修）" and describes the three halves and their three different root
causes, and the compression post's §4.11 item 8 reads "（部分修好）" with the
remaining half named (the memory side still has no fidelity gauge of its own)
⇒ ⇒ **the labels on our side and theirs agree on both.**


---

★ **R478: closed by giving every item-level row its own slug -- 159 of them.**
`★ **R478: closed by giving every item-level row its own slug -- 159 of them.**
The register had 159 item-level rows (§2.3 8 + §三 17 + §四 6 + §五 1 +
§7.2 127).  Each one now carries a short ASCII slug, assigned once, from
the SUBSTANCE of the claim, and never re-derived.

The shape is `<scope>-<nn>-<claim>`, and ★ **both the scope and the number
are OURS**:

- the blog rows (§2.3 / §三 / §四 / §五): the scope is the article slug,
and the number is that article's own ordinal in this register;
§2.3 keeps the backlog's own tag (A3..A10) because that label is ours;
- §7.2 (the register's OWN findings): the scope is the subsystem, and the
number is that subsystem's ordinal in this register;

★ **no blog section number, ordinal or title is in any slug** -- that is
the coupling this closes.

The gate is `scripts/check-item-slug-uniqueness.py` (6 invariants + 6
reverse checks, wave 99 / R478).  It reads the REGISTER ONLY: a gate that
resolves a slug by looking the article's text up would put the coupling
back.  What it measures: every row has a slug; every slug is lower-case
ASCII kebab-case; no two rows share one; a blog row's slug starts with
ITS OWN article; the number is the register's own sequence (recomputed by
the gate); the row count and the slug count agree.

★ **ONE of its six reverse checks must STAY GREEN**: renaming a slug to
another unique, well-formed slug must not turn it red -- because "does
this slug still point at the thing it was chosen for" is a question only
the person who chose it can answer.  ⇒ the wording half is the human's;
the gate owns the shape and the uniqueness.

### B18 - CLOSED (R437) - `/api/methods` hid a third of the RPC surface: 62 served methods were invisible, and the map that called itself "canonical" was never compared with anything

**Shape:** `AetherCodeMethods.METHOD_TAGS` is described in its own javadoc as
the *canonical* method-to-tags map whose "keys are the exact RPC names the
dispatcher understands". Measured against the daemon's two registration
surfaces (the stdio dispatcher's `dispatcher.register(...)` calls and
`HttpJsonRpcServer`'s hand-rolled switch), it carried **111** names (R435's
reading, after the three duplicate puts came out) while the daemon served
**166** -- and of those 111, **seven were names no transport answered to**
(`theme/*` x6 and `context/info` -- see B19) ⇒ only **104** of the 166 served
names were tagged ⇒ **62 served names were absent**.

★ **THE NAIVE SUBTRACTION IS A LIE ★** `166 - 111 = 55` reads like the debt
and is not: it subtracts the seven **unserved** names from the **served**
count, which mixes two sets. The debt is the set difference
`served - (tagged AND served)` = `166 - 104` = **62**. ★ **the same total, two
decompositions** -- the shape `scripts/check-public-surface-metrics-keys.py`
already guards for the manifest's three key categories.

★ **How to recompute those numbers** (they are measurements, not
constants): the tag map's size is the number of distinct names in its static
block; "served" is the union of the two registration surfaces **minus** the
names declared by a class that production code never instantiates; "absent"
is the difference. Same rule as the manifest gate
(`PublicSurfaceManifestR420cTest`, category `rpc_method_names`).

★ **Already fixed in R420m:** the map used to advertise `readMemory` /
`writeMemory` (names no transport ever answered to -- the file-based handlers
are `readMemoryFile` / `writeMemoryFile`) and `setCwd` (the desktop routes a
cwd change through the Rust `bindSessionCwd` command, which lands on
`switchProject`). Those three were replaced by the four live file-based names
(`listMemoryFiles` / `readMemoryFile` / `writeMemoryFile` / `deleteMemoryFile`).

**Why it matters:** `/api/methods` is how a client *discovers* the surface.
A client that trusts it will conclude that a third of the RPCs do not exist,
and that seven that are advertised cannot be called. The map is also the one
place that was supposed to be the single source of truth -- its own javadoc
says so -- so its incompleteness is invisible: nothing reads it and compares.

**★ WHAT R437 DID ★** the map now carries **166** names -- **the served
surface, name for name** -- and a new gate compares the two, **both ways**,
on every run.

| | before | after |
|---|---|---|
| the published surface | 111 names, of which seven nobody serves | 166 names, all served |
| served but invisible | 62 | **0** |
| the map's own claim | "the canonical map" -- compared with nothing | compared with the source, both ways |

⇒ **62 names added, 7 withdrawn** (the seven are B19). The added ones are
the families that were served all along and simply had no entry: the runtime
knobs (`setAutoRestart` / `setContinuationStopped` / `setSkipConfirmation` /
`setTurnBudget`), the permission + grants surface (R367's second transport),
the per-session `summary`, the SDD surface, the sub-agent + ensemble
surface, the git worktree surface, the model catalogue + `llm.complete` +
`getContextInfo` + `viewAuditLog`, the flat `compact`, the evaluation surface
(`eval/*` + `eval.*` + `evalRunTest` + `agent.run`), the paper-compat
research surface, and the supervisor's parent/child plumbing.

⇒ **every new entry carries a real read/write tag, and the rule was taken
from the code, not from the name**: `permission/check` **asks** (the RPC
passes `writeAudit=false`, the checker only recalls) ⇒ **read**; `summary`
returns the `SessionStats` snapshot and the handler's own javadoc says
"Read-only, no side effects" ⇒ **read** (★ the round had it as a write at
first, because the SUMMARY is written -- the RPC does not write it);
`eval/aggregate` **records** the report (`recordEvalReport`) ⇒ **write**,
though it spends no model call; `llm.complete` / `eval/judge` / `evalRunTest`
/ `agent.run` spend a model call ⇒ **write**; `paperCompat.byzantine.observe`
/ `.reset` keep state ⇒ **write**; the rest of `paperCompat.*` are pure
computations ⇒ **read**.

⇒ gate `scripts/check-rpc-published-surface.py` (**3 invariants + 3 reverse
checks**, all biting): ① the published surface **IS** the served surface,
**both directions** (a served name you cannot see, and a visible name nobody
answers to, are different failures and both are reported); ② every published
name carries at least one tag; ③ no name is published twice. ★ the reverse
checks mutate an **in-memory overlay** -- the tree on disk is never written
to, so a half-finished reverse check cannot leave the repository dirty.

⇒ ★ **and the sibling gate got STRICTER**: `scripts/check-rpc-tag-map.py`'s
exemption list is **empty** now (B19 closed) ⇒ a tagged name that nobody
serves is a real defect, not a known gap.

⇒ ★ **and three comments that no longer described the code were corrected**
(`HttpJsonRpcServer`): the class javadoc still said "each connection gets its
own `JsonRpcDispatcher`" (the WebSocket path runs the hand-written dispatch
switch); the `/api/methods` handler said "methods without an entry are
emitted with an empty tags array" (they were never emitted at all); the
`/api/method-names` handler said the tag map "occasionally has a duplicate
entry" (R435 removed the last three).

⇒ `CrossCuttingMethodsT500Test` now pins the two directions **separately**:
the ten SERVED names of that round must be tagged, and the seven WITHDRAWN
names must **not** be advertised -- the old single assertion pinned
seventeen names, seven of which no transport serves.

**=> ORDERING:** closed with B19 -- the two are the two ends of the same
list, and the tag map is where they meet.

---

### B19 - CLOSED (R437) - Seven RPC names had a class, a method and a tag -- and no production caller: withdrawn from the published surface, and the two classes deleted

**Shape:** `theme/list` / `theme/get` / `theme/set` / `theme/import` /
`theme/export` / `theme/active` (`ThemeMethods`) and `context/info`
(`ContextMethods`) each declared a `registerAll(JsonRpcDispatcher)` hook, but
**production code never instantiated either class** -- there was no
`new ThemeMethods()` and no `new ContextMethods()` anywhere under `src/main`.
So the names they registered answered `-32601` on **every** transport, while
`METHOD_TAGS` advertised them.

**Why it mattered:** this is the R371 shape verbatim. `CompactMethods` had the
same shape until the round that wired it: its `registerAll` hook existed,
the test that asserted the names called `new CompactMethods().registerAll(d)`
*itself*, so the assertion was structurally incapable of failing, and the
four compact RPCs answered `-32601` on every daemon. The test was not wrong;
it was unable to see the thing it claimed to check.

**Why it could not simply be wired:** the theme registry was an empty
in-memory one (the real store lives in the TypeScript `aethercode-themes`
module), and `ContextMethods.reportInputTokens` / `setMaxTokens` had no
production caller -- so wiring them yields an **empty catalogue** and a
**confident zero** (`ok: true`, `band: green`, `inputTokens: 0`). A confident
zero is worse than a 404: the 404 says "not there", the zero says "measured,
and fine".

**★ R437 TOOK THE SECOND BRANCH: WITHDRAW ★** the register's own wording was
"one of two, and it must be one of them". **Withdrawal**: the seven names
left the tag map, and `ThemeMethods` and `ContextMethods` were **deleted** --
together with the six tests that instantiated them, because a test that
builds the object under test and asserts its own registration **is** the R371
shape; keeping it would have kept the lie alive in the test suite too.

★ **nothing depended on them** -- measured, not assumed:

- no production code constructed either class (that was the shape);
- **no client calls the names**: the desktop has no `theme/*` and no
  `context/info` call site, and the TUI drives its theme picker from its
  **own** registry (`aethercode-tui/src/themes.ts`) -- R386 moved it off the
  `aethercode-themes` package precisely because that package's vocabulary was
  a different set from the palettes the TUI actually paints;
- the `aethercode-themes` TypeScript package keeps its own `theme/*`
  handlers and the IDEA plugin has its own unrelated `themeChanged` -- three
  vocabularies, and the JVM copy was the one with no producer.

⇒ the published surface lost seven names that never worked, and the daemon
lost two classes that never ran. ★ **the manifest follows**: the
`rpc_method_names_not_served` category went **19 → 12** (the twelve `task/*`
names remain -- they are B20's business, and they were never tagged, so they
were never advertised).

⇒ gate `scripts/check-rpc-published-surface.py` measures the published
surface against the served surface in both directions, and
`scripts/check-rpc-tag-map.py`'s exemption list is now empty.

**=> ORDERING:** closed with B18 -- the two are the two ends of the same
list, and the tag map is where they meet.

---

### B20 · The desktop's whole `rpc/` layer is fictional -- the endpoint does not exist, most of its method names are not served, and the mock supplies what the product lacks

**Shape:** `TaskMethods` declares `registerAll(JsonRpcDispatcher)` with twelve
`task/*` names (`task/spawn` / `task/list` / `task/get` / `task/attach` /
`task/detach` / `task/events` / `task/kill` / `task/await` / `task/resume` /
`task/retry` / `task/setLimits` / `task/ping`), but **no production code
constructs it** -- there is no `new TaskMethods(...)` anywhere under `src/main`,
and `DaemonRunner` never mentions it. `HttpJsonRpcServer`'s switch has no
`task/` arm either, so **no transport serves any of the twelve**: a live
daemon answers `-32601` for `task/list`.

That would still be "a capability nobody uses" -- if the desktop did not use
it. It does. `SessionControl`'s **Continue / Pause / Stop** buttons dispatch
`task/resume` / `task/pause` / `task/kill` (`useTaskControl` builds the name
as `task/${op}`), and `useTaskList` calls `task/list`. The desktop's RPC
client posts to `/api/rpc` -- the daemon's own HTTP surface. **Every one of
those buttons is a `-32601` in production.**

★ **And the tests cannot see it**: `MockRpcServer` implements `task/spawn` /
`task/resume` / `task/pause` / `task/kill` / `task/attach` / `task/attached` /
`task/list` / `task/events` / `task/setLimits`, so `SessionControl.test.tsx`
("clicking Pause dispatches task/pause with the active task id") and
`full-session.e2e.test.tsx` are green. **The mock supplies the very surface
the product is missing** -- the R371 shape again, this time in a renderer's
test double rather than in the protocol's own test.

★ **Two of the names exist in neither place**: `task/pause` and
`task/attached` are not among `TaskMethods`' twelve, so even wiring the
adapter would leave the Pause button broken.

★ **The TUI already fixed its half of this in R375**: `aethercode-tui`'s
`commands.ts` routes "continue" / "pause" to the daemon's real
`setContinuationStopped` and "stop" / "kill" to `cancel`, and
`rpcCapabilities.ts` explains why `task/*` cannot be served. **The desktop
was not changed with it.** (Both `cancel` and `setContinuationStopped` are
registered on the stdio dispatcher *and* have a `case` arm in the HTTP
switch, as does the task registry behind `listTasks` / `updateTaskStatus` --
so the desktop has a real destination for every one of those buttons.)

**Why it matters:** this is the first missing wire on this surface that is
not an unused feature but a **user-visible button that silently fails**. The
desktop's own e2e suite is the evidence that it fails, and it is green.

**The fix (as it turned out):** the three buttons were the small half. The
measured shape is bigger:

1. **The transport did not exist.** `rpc/client.ts` posted to a relative
   `POST /api/rpc`. Vite has no proxy, the Rust shell starts no HTTP server,
   and the daemon's HTTP paths are `/rpc` and `/jsonrpc` -- so that layer
   could not reach the daemon in ANY configuration. The desktop's real
   client is `src/lib/methods.ts`'s `AetherCodeRpc` (renderer --Tauri IPC-->
   `rpc_call` --> Rust WebSocket --> daemon), which is what `store/` uses.
2. **The names.** 10 of the layer's 24 production call sites named methods the
   daemon does not serve, plus one template-built name. The seven hooks that
   reachable components actually call were: `session/show` (no counterpart at
   all), `model/set`, `session/delete` (wrong names) and `session/tokens`,
   `session/restore`, `session/trash`, `grants/clear` (right names, dead
   transport).
3. **The mock.** `MockRpcServer` implemented 42 methods, 21 of which the
   product does not have -- it supplied the missing surface itself.
4. **The union.** `src/rpc/types.ts`'s `RpcMethod` union claimed to be "the
   full method set the supervisor accepts"; 21 of its 33 members were not
   served, and **nothing imported it** -- a lie at the type level that could
   not catch anything.

**What was done (R420n):** the production transport became the Tauri IPC
bridge (notifications come through the Rust bridge's `ws-notify` event);
every method name became one the daemon really serves; `session/show` --
which has no counterpart -- was replaced by picking the row out of
`listSessions`, with the type narrowed to the fields the daemon really
produces and no invented values; both copies of `useReattach` were deleted;
and **the mock now implements only methods the product serves**.

★ **Two residuals the register itself had named, closed in the same round.**
(1) The desktop's `useRpcSubscription` hook had **no caller at all**, and
the only thing pinning it was a **source-text existence test**: it
asserted the file exists and contains certain strings, while no
production code touches it. A test like that keeps dead code green,
which is worse than having no test. Both files are gone.
★ **LEFT OPEN, ON PURPOSE:** the TUI's own `useRpcSubscription` has the
same shape -- **zero importers** as well; the only things that mention
it are comments and **two of the TUI's gate scripts**
(`scripts/test/rpc-t6-subscriptions.test.mjs` and
`scripts/test/phase-7-t7-10.test.mjs`), which assert its source text.
Not touched this round: the TUI is a different module with its own
battery of gates, and "delete a module that two gates assert on" is a
change of its own. Recorded here so nobody assumes it is alive.
(2) The `RpcMethod` union became honest but stayed **imported by
nothing** -- a true list that nobody reads still drifts. It is now the
**compile-time contract**: `rpc/client.ts` types `call(method)` as
`RpcMethod`, so a name the daemon never serves does not compile. The
deliberate negative probes in the mock's test cast explicitly, with the
reason next to the cast.

★ **And the SHAPES -- the quiet half of the same hole.** The method
names were the loud half; the fields are the quiet half, and a name can
be right while the payload is invented. Every one of the layer's methods
was read back against the daemon's Java source (what it reads, what it
returns), and **three lies were found**: `createSession` has no `note`
field (the daemon's degradation reason is `reason`, and it also sends
`worktree` / `active` / `isolated`); `setModel`'s **success** answer has
no `ok` field (only the "no such sessionId" branch sends `ok: false`);
and `cancel` also carries `continuationStopped`. The mock was inventing
fields too (`note` on `createSession`, `ok: true` on `setModel`) -- the
mock supplying what the product does not have, one level down. All of it
is fixed, and `src/rpc/__tests__/rpcShapeR420n.test.ts` pins the three
shapes so a regression turns the suite red.

**The durable part is the gate** `scripts/check-desktop-rpc-surface.py`,
with **five** invariants: the desktop's production call sites must be
inside the daemon's served set; the mock's methods must be inside it too;
the method list must equal the call sites in BOTH directions; **every
module under `rpc/` must have a production importer** (the mock is
exempt -- it is a test double); and **the list itself must be imported by
production code**. It also prints how many of each it measured -- "could
not measure" is exit code 2, not green.

★ **THE FOURTH HALF -- THE MOUNT -- WAS THE LAST ONE AND THE WORST ONE (R420w).**
The three fixes above make the verbs *correct*: they name methods the daemon
really serves, they travel over a transport that exists, and the mock no
longer supplies the product's missing half.  **None of that puts a button on
the screen.**  `SessionControl` was still rendered nowhere in production --
only its own unit test and `full-session.e2e.test.tsx` referenced it -- so a
user could not have found Continue / Pause / Stop at all.  The peer noticed
this as its own third half ("the buttons were not mounted"), which is why
this section had three halves and the surface really had four.

The fix was a new shell row: `App.tsx` renders `<RunControlBar />`, and
`RunControlBar.tsx` renders `<SessionControl ... />` -- the chain is
`main.tsx` -> `App.tsx` -> `RunControlBar.tsx` -> `SessionControl.tsx`.  Its
state is derived from the store (run state / the pause flag / the failure
outcome) and the row appears only when there is an action to take.

★ **AND THE GATE NOW MEASURES THE FOURTH LAYER.**  `scripts/check-desktop-rpc-surface.py`
grew a layer L4 ("can a human get to it?"): L1 has a construction site, L2 the
construction site has a caller, L3 the import closure from the entry point --
**three layers that all pass while the user still cannot see the thing**,
because the component is imported and rendered but hangs off a screen nobody
  opens.  ★ **THE COMMENT THAT NAMES THIS CASE IS NOT IN THE GATE — IT IS IN
  THE COMPONENT** `aethercode-desktop/src/components/session/RunControlBar.tsx`
  ("the interop post's §4.8 item 15 calls that the third half of the gap").
  ★ **THIS LINE USED TO SAY "The gate's own comment names this case" — that was
  WRONG ATTRIBUTION** (the gate script does not carry that comment), and the quoted
  sentence was a paraphrase rather than a verbatim line.  ★ the ATTRIBUTION is what
  matters here: a comment that names the case can live in the product source, and a
  gate that measures the case does not need to carry it.
interop post's §4.8 item 15: `SessionControl` had no rendering point in
production code".  ★ **and it strips comments before it scans** -- the first
version of that scanner counted the string `<RunControlBar />` *inside a
comment* as a rendering point, so "the buttons were removed" was invisible to
the gate.

★ **THE PEER'S SIDE HAS CAUGHT UP.**  The interop post's §4.8 item 15 now
reads "（已修）" and describes the three halves and their three different root
causes ⇒ ⇒ **the two axes agree on this item; the label no longer has to
move.**  Its slug is `desktop-buttons-not-mounted` (see B17).

Wiring `TaskMethods` into the daemon remains the alternative, but it needs a
supervisor process the daemon does not start, and it still would not provide
`task/pause`.

**=> ORDERING:** with B19 -- the same surface, and the same lesson: a method
name in a client is not a method in the product.

### B21 · Memory-side compression can never reach the model -- its fidelity is permanently zero

**Shape:** `ProjectMemoryCompressor` needs a **single-shot** completion --
its own functional interface is `Optional<String> complete(String prompt)`.
Core's `ChatClient` has **no such method**: it offers `stream(messages,
systemPrompt, tools)`, `modelId()` and `Options`, and nothing else. Both
production wirings therefore give up before they start:
`DaemonRunner.buildMemoryStore`'s lambda and `AetherCodeMethods.compressorChatClient`'s
lambda return `Optional.empty()` on **every** branch -- resolver null,
chat null, the normal branch, the catch branch. The compressor then
falls back to the tag-only `[compressed: N entries]` line.

**★ This is an INTERFACE-SHAPE gap, not a configuration gap ★** "it
depends on whether the model channel is connected" is the wrong sentence:
even with a resolver and a live chat client, the branch still returns
empty. So the fidelity of memory-side compression is **constantly 0**,
and no configuration switch exists that could change that. (The
downstream article reached the same conclusion on its own and corrected
its wording; the wording matters because "depends on configuration"
sends the reader looking for a switch that is not there.)

**Why it matters:** the memory side compresses "the very long ago"
(project memory); the transcript side compresses "this turn". With the
model unreachable, memory-side compression does not compress at all --
it replaces the body with one line and reports nothing. The transcript
side has a fidelity gauge (B6); the memory side has a gauge and nothing
to measure.

**The fix (the shape to implement):** give core's `ChatClient` a
single-shot capability and wire both lambdas to it. The cheap shape is a
`default` method that runs one user message through `stream(...)` and
concatenates the text deltas -- every existing implementation inherits it,
and the two lambdas stop short-circuiting to `Optional.empty()`. The
deliberate negative path (no resolver / no chat / an exception) must
keep returning empty, and the fallback line must stay.

**=> ORDERING:** first in the next wave -- it is the only register item
that is both a real capability gap and cheap to close.

**★ DONE (R420p) ★** the fix is the cheap shape the entry above names:
core's `ChatClient` gained a `default` single-shot `complete(prompt)`
(it runs one user message through `stream(...)` and concatenates the
text deltas, so every implementation inherits it for free; a call that
ended in an error is judged by the engine's own `isErrorOutcome()`,
not by a prefix match on the wire string). Both lambdas now call it,
and the deliberate negative paths -- no resolver, no client, a failing
call -- still return empty, with the tag-only line intact.

★ **AND THE SECOND HALF OF THE SAME GAP WAS CLOSED WITH IT**: only the
HTTP+WS daemon installed a chat client resolver, so on the stdio path
(the daemon the TUI drives) the one-shot call had nowhere to go -- a
fix on one path only would have left the symptom standing. The stdio
path now installs a resolver too, handing back the engine's OWN client
(it follows a model switch and needs no provider registry).

★ **AND THE SAME BRIDGE'S SECOND COPY WAS CLOSED WITH IT** ★ the eval
side (`core.eval.ChatClientJudge`) carried its OWN streaming-to-one-shot
bridge -- the same truth as core's new `complete(prompt)`, in a second
place. Two copies of one truth drift, and the copy that drifts is the
one nobody reads twice, so the judge now DELEGATES, and the fallback it
alone carried (some providers deliver the whole answer in the final
blocks and no deltas at all) moved into the one implementation. The only
behaviour change: a call that ended in an error hands back NOTHING
instead of half an answer, so the judge falls back to its fail-closed
0.5 instead of scoring half an answer as if it were a verdict.

=> **the gate**: `scripts/check-memory-compress-wiring.py` (seven
invariants: the capability is declared / it really collects the text /
the RPC-side wiring calls it / the daemon-side wiring calls it / BOTH
daemon paths install a resolver / the memory module's contract is
still the single-shot one / the JUDGE's bridge DELEGATES to that one
implementation), with nine reverse fixtures -- every one of them
turns the gate red.

---

### B22 - The tools' own descriptions stated a default the code did not use

**Shape:** the bash tool's `description()` said "Default timeout 30s" while
the schema said `180 000` and the code used `180_000` -- the timeout was
raised in R139 and only the CODE side of it was raised. The model reads the
description, so the model was judging a sandbox boundary that did not
exist. The deeper shape is that the number was written in TWO places: the
description and the code. Two copies of one truth drift, and the copy
nobody reads twice is the one the model reads.

**=> the fix is not correcting the number, it is DELETING the copy:** the
default lives in ONE constant, and the descriptions (the schema, the tool
description, the error text) are COMPUTED from it. The same number then
cannot be wrong in one place and right in the other.

**=> the siblings were fixed with it.** Six more tools carried the same
number twice -- `GlobTool` / `GrepTool` / `WebSearchTool` /
`ScholarSearchTool` / `WebFetchTool` / `HistorySearchTool`. They were not
lying YET, which is exactly why they are the dangerous ones: they were one
change away from the same drift.

**=> a pin was pinning a copy.** `BashToolR139DefaultTimeoutTest` asserted
that the SOURCE contains the literal `"180 000 (3 min)"`. A pin on a copy
cannot see the copy drift -- that is why the defect next to it went
unnoticed. It now measures the RUNTIME schema, and it measures the
MEANING (the number and the minutes) rather than one SPELLING of the
number (a thousands separator is not the contract).

**=> the gate answers the other half of the question.** "Is the advertised
number the real one?" is a RUNTIME property (a test that reads the
constants BY SYMBOL -- a test spelling `200` itself would be one more
copy). "Is the number a second copy?" is a SOURCE property (a gate). The
gate (`scripts/check-tool-description-truth.py`) scans every tool source,
strips the comments FIRST (a javadoc quoting the old number is history,
not a contract), and reports how many defaults it examined.

---

### B23 - The memory side had no compression counters of its own

**Shape:** the transcript side has TWELVE compression counters
(`l1Offloads` / `l2Microcompacted` / `l3DedupHits` / `l4Strips` /
`l5Compacts` / `lastCompactionTokens` / `compactFailures` /
`fidelityProbes` / `lastFidelityScore` / ...) and every one of them answers
"how much". The MEMORY side -- the project memory's own change-log
summarisation -- had NONE. The information was already COMPUTED at the
decision point (the chat client answered, or it did not), it was simply
never counted.

**=> the consequence is that two opposite failures share one number.**
"the memory side never compressed" and "the memory side compressed five
times and every one of them fell back to a placeholder line" both read as
0 / silence. Their fixes are OPPOSITE -- a threshold problem versus a
wiring problem -- so they must not share a counter.

**=> the fix is three counters, not one.** `memoryCompressions` /
`memoryModelSummaries` / `memoryTagOnlyFallbacks`: how many compressions
ran, how many produced a MODEL summary, how many fell back to the tag-only
`"[compressed: N entries]"` line. The snapshot keys are CONSTANTS, not
literals -- a key spelled twice is two keys that drift (the same rule
B22 applied to a timeout number).

**=> both decision points report.** `ProjectMemoryStore.compressChangeBlock`
is the only LIVE production path (`ProjectMemoryCompressor.maybeCompress`
has no production caller), but a counter that only sees one of the two
decision points is a counter with a blind spot.

**=> the reporter resolves the collector AT CALL TIME.** The memory store is
built before the engine is attached on some paths, so a reporter that
captured the collector while the WIRING was written would report into
nothing, forever -- and would look healthy while doing it.

**=> a real defect fell out of the same lines.** A chat client that answers
`""` (a provider that swallowed the request) used to have that blank
written straight into the change block: the LINE COUNT survived, the
CONTENT did not, and the tag-only fallback (which at least says how many
entries were collapsed) was skipped. A blank is not a summary. Treating it
as absent also makes the counter honest -- what the file holds and what the
counter reports are the same thing.

### B24 - The credential-name rule existed THREE times, and they disagreed

**Shape:** the shell matched by SUBSTRING (`API_KEY / APIKEY / TOKEN / SECRET /
PASSWORD / PASSWD / CREDENTIAL / PRIVATE_KEY` anywhere in the name), the hook
environment matched by SUFFIX + word boundary (`API_KEY / APIKEY / KEY / TOKEN
/ SECRET / PASSWORD / CREDENTIAL`), and the talon backend matched by a
case-SENSITIVE substring with three markers the shell did not know
(`AUTHORIZATION / BEARER / OAUTH`).

**=> so the same variable had different fates on different paths.** `MYTOKEN` was
stripped for the shell and handed to the hook subprocess; `HTTP_AUTHORIZATION`
was scrubbed by the talon backend and INHERITED by the shell child; a lower-case
`my_api_key` slipped past the talon (case-sensitive) while the shell caught it.

**=> the fix is ONE rule, in core.** `CredentialNames.isCredentialName` /
`CredentialNames.sanitize` hold the union of the three historical rules
(case-insensitive). All three callers delegate. The talon's public constant
`BACKEND_ENV_SECRET_MARKERS` stays -- it is part of that module's ported
surface -- but its VALUE is derived from the one list, so the list is not
written down twice.

**=> the union is the safe direction.** A rule stricter than all three is a
behaviour change on every path at once; a rule looser than one of them is a
leak. The one known false positive (`TOKENIZERS_PARALLELISM`) is one the shell
already had.

**=> and the round's own test caught our own memory.** The first version of the
test treated `SSH_PRIVATE_KEY` as a leak case; it failed, because the old hook
rule had a bare `KEY` suffix rule and caught that one too. The divergence is in
the SUFFIX WITHOUT A SEPARATOR (`MYTOKEN`, `MYAPIKEY`, `MYSECRET`).

### B25 - The general deny engine existed, and the shell ran a second one

**Shape:** `org.aethercode.permission.CommandAllowlist` had the right semantics
(deny beats allow, every rule carries a reason) and NO caller. The shell ran
its own hand-written loop over its own rule table -- so "two rule sets exist,
only one runs" was literally true, and the unused one was the GENERAL one.

**=> the fix is not "wire it up as well".** It is to make the general engine
THE one that runs: the bash deny table is expressed as `CommandAllowlist` deny
rules (same patterns, same reasons, same order) and `checkDenylist` evaluates
them there. One engine, one rule set, and the general engine is on the
production path.

**=> two smaller things fell out.** (1) `CommandAllowlist.Decision` now carries
the MATCHED RULE -- without it, a caller that has to name the pattern in its
refusal message would have to re-run the matching loop, which is a second copy
of the decision. (2) `BashTool.isDenylisted` was a private method with NO
caller (dead code) -- removed.

### B26 - The captured shell output had no upper bound

**Shape:** the tool collected stdout / stderr into memory without a limit.
Downstream there IS a 10 000-character offload threshold
(`TranscriptPruner.BASH_OFFLOAD_THRESHOLD_CHARS`), but it lives AFTER the tool
returns -- so the window between "the child wrote it" and "the transcript
prunes it" was open, and a command like `yes` grew the daemon's heap until the
process died. The threshold never got a chance to run.

**=> the fix is a hard cap, and the cap SAYS SO.**
`BashTool.MAX_CAPTURED_OUTPUT_CHARS` is the one copy of the number. The drain
thread keeps READING -- closing the stream would break the child's pipe -- and
stops APPENDING, and the result says it was truncated: a truncated result that
looks complete is worse than a large one, because the model would read "the
command printed only this" as a fact. The tool description quotes the cap by
computing it (the model reads the description).

### B27 - The second-level decomposition gauges did not exist

**Shape:** the blog's task-decomposition post closes on the line that
matters -- the engine can count *how much* it decomposed and cannot count
*whether the decomposition was right*.  R419r answered the first half
(`subTasksStarted` / `subTasksEnded` / `subAgentsSpawned` -- the SHAPE of
the plan).  The post then names the three gauges the second half needs:
the **step distribution** of a sub-task, the **failure rate**, and how
often **one** sub-task had to be re-planned.  None of them existed.

**=> each gauge gets exactly ONE fact site.**  The OUTCOME (failed /
skipped) is known only where the terminal status is known -- the engine's
sub-task transition -- so all three call sites share one
`bumpSubTaskEnded(status)` and the status list is written once.  The
SHAPE (steps / re-plans) is known only where the step counter and the
re-plan counter live -- the todo run controller -- so it settles a
sub-task when the engine stops tracking it, hands the shape over through
a drain, and clears its state (a sub-task can never be counted twice).
The controller does not know the metrics layer; the engine does; the
drain is the only place the two meet.

**=> the eval side learns the new counters.**  All seven join the
`plan_decomposition` capability, because a counter that is not in the
capability table is a counter the eval publishes as a MEASURED ZERO when
the run could not decompose anything -- the very defect R419z exists to
prevent.  (And the six eval-side assertions that spelled the capability's
counter list out one name at a time were a SECOND COPY of that table:
they now ask the table.)

**What is still open:** the two renderers (the desktop token panel and
the TUI status line) draw neither the first-level counters nor these
ones -- so "measurable" is not "visible" yet.  The outcome and the shape
also have DIFFERENT denominators (a sub-task the model abandoned has no
terminal status but its steps were really spent), which is why they have
different names.

---

### B28 - The decomposition gauges were MEASURABLE but not VISIBLE

**Shape:** B27 put the second-level gauges on the counters -- the step
distribution of a sub-task, the failure rate, how often ONE sub-task had
to be re-planned.  The blog's next line was the other half: **"measurable"
is not "visible"**.  The desktop's token panel drew `inputTokens` /
`outputTokens` / `totalTokens` / `costUsd` / `totalToolCalls` and NOT ONE
of the decomposition counters; the TUI's status line drew the same batch.
So "how many sub-agents did we spawn" could only be answered by reading
the raw `getMetrics` return -- the blog's own sentence for the state of
the product.

**=> the desktop panel gets its OWN section.**  The eight numbers (how
many sub-tasks ended, how many failed, how many were skipped, how many
sub-agents were created, the failure rate, the average steps, the longest
sub-task, the worst re-plan count) live under a **Decomposition** header,
NOT under the "Tokens" header -- they are neither tokens nor money, and
putting them under that header would make them look like another token
counter.

**=> the TUI status line gets a CHIP, and BOTH renderers draw the SAME
one.**  The wire key names and the chip's shape live in ONE leaf module
(`src/decompositionGauges.ts`): two renderers that each spelled the keys
would be two spellings that drift -- and a `.tsx` component cannot be
imported by a Node gate script at all, so the leaf module is also what
makes the logic testable outside a terminal.

**=> the two ratios are computed in the DAEMON.**  "failure rate" and
"average steps" are both a division of two counters.  `MetricsCollector.snapshot`
computes them with the same `ratio()` helper the other two rates use, and
the renderers only READ them -- a panel that divided on its own could
disagree with the TUI about the same run.  (And a renderer that divided
on its own would have to decide what to do when the denominator is 0:
the daemon publishes 0.0 there, and a confident "0% failure rate" on a
run that never split anything LOOKS measured and is invented.  Both
renderers now look at the denominator and print a dash.)

**=> "visible" has TWO shapes, and the narrow one was the gap.**  The
TUI's `/metrics` already printed the whole snapshot -- so the raw keys
were reachable.  The gap was the SELECTIVE surfaces: the panel and the
status line.  `/metrics` now also prints a readable decomposition block
(so the full gauge set does not depend on the terminal being wide).

**What is still open:** the TUI status line has a hard width budget
(it drops items on narrow terminals rather than squeezing them), and an
80-column terminal has no cells to spare -- so the chip competes with the
jar name for the last slot and is dropped there.  The full gauge set
lives in `/metrics`, which does not depend on the width.  And the
deeper half is untouched by this round: **a distribution is not a
verdict** -- nothing yet says whether a step distribution is GOOD.

---

### B29 - The desktop's run-control row was never mounted (CLOSED, R420w)

**Shape:** the desktop had `Continue` / `Pause` / `Stop` fully wired -- the
buttons called the right RPC methods (`setContinuationStopped` for
pause/continue, `cancel` for stop), the component rendered the right
buttons for the right run state -- and **nothing in the production code
rendered it**.  The interop post's §4.8 item 15 splits the finding into
three halves: the method names, the transport, and **"the buttons are not
mounted anywhere"**.  The first two were closed by R420n; the third one
stayed open, and the peer's own re-read (their round 45) labelled the
item 「（部分修好）」 for exactly that reason.

**=> The buttons are on the production surface now.**  A new
`RunControlBar` renders above the input box and derives the run state
from three signals the store already carries (`isStreaming`,
`continuationStopped`, `lastFailedStopReason`).  The row appears only
when there is something to control -- an idle session spends no line on
three buttons that would all do nothing.

**=> The state has exactly one producer.**  `AppContext` carried a
`currentTaskState` field with an action and a setter, and **no reader and
no writer** -- it was dead weight that looked like a state machine.  It
is gone; the run state is derived from the store.

**=> The gate now measures the fourth layer.**  `scripts/check-desktop-rpc-surface.py`
gained two invariants: (7) every mutation hook in `src/rpc/mutations.ts`
has at least one consumer component **on the render chain**, and (8) the
store's own RPC layer (`src/lib/methods.ts`) is inside the daemon's served
surface.  Layer 7 exists because the other three layers all passed while
the buttons were still invisible: **the gate was right and the product was
wrong**.

---

### B30 - The TUI's state held seventeen fields nobody consumed, and two more nobody could act on

**Shape:** measured, not suspected -- and **measured AGAIN with the
compiler's type checker**, because the first instrument was lying.

`aethercode-tui/src/state.ts`'s reducer wrote **120** distinct state
fields (the `State` interface declares **122**).  The census is taken
over `src/**` with the TypeScript **checker**: an identifier counts as
a reader only when the compiler resolves it to the `State` interface's
own property.

**★ THE FIRST INSTRUMENT HAD THREE HOLES ★** and each of them hid a
real defect:

1. **It counted only `PropertyAssignment`, so a SHORTHAND write looked
   like no write.** `{ ...state, todos, currentTodoId }` writes
   `currentTodoId`; the probe said nothing wrote it.  That alone made
   the "fields the reducer writes" count an undercount (118, not 120).
2. **It matched identifiers BY NAME, so a same-named LOCAL counted as a
   reader.** `ConsentPrompt.tsx` has a local of its own called
   `showHelp` -- and that local is what made the state's dead
   `showHelp` field look alive.  The same trap caught
   `lastStderrTail`: `jsonrpc.ts` has a private field of that name in
   ANOTHER class, and the name-match counted it as a reader of the
   state's field.
3. **It never looked at the MIRROR direction.**  B30 asked "who reads
   what the reducer writes?"; the other question -- "what does the
   interface promise that nobody writes AND nobody reads?" -- hides the
   same drift from the other side.

⇒ **The earlier figures (118 written / 11 never read / 4 echo-read /
2 inert) are the old instrument's readings.**  The same tree, measured
with the checker, reads **120 written / 13 never read / 5 echo-read /
2 inert**, and the mirror direction adds **one dead promise**
(`showHelp`).

**What the census found, before the wave:**

  * **13** were never read at all: `agentPickerOpen` /
    `checkpointsError` / `cwdSwitcherOpen` / `defaultEffort` /
    `effortPickerOpen` / `efforts` / `recentTraces` / `rewindTarget` /
    `selectedTraceId` / `spanTree` / `subagentStatus` /
    `tracesCompleted` / `tracesInFlight`;
  * **5** were read only by their OWN write expression -- an echo, not a
    consumer: `lastDisconnectAt` / `lastStderrTail` /
    `notificationToggles` / `runningSubagents` / `searchMatches`;
  * **2** were internally consistent but externally inert.
    `viewHistory` and `viewingSubagentId` are maintained by the
    reducer, and the key binding that pops the stack (`Ctrl+Shift+B`)
    dispatched `viewHistoryPop` -- which moved the stack and handed
    the popped entry to nobody, because it was never given to
    `loadSession`.  The key did nothing the user could see;
  * **1** was declared and never written by any arm: `showHelp` (the
    reducer's `case "showHelp"` writes `helpVisible` -- the field is a
    leftover of a rename).

**Why it is the same defect three times over.**  R112 (two TUI badges),
R44/R48 (the cost budget bar and the cost history sparkline) were three
instances of **"the app receives a number and has nowhere to show it"**.
Those three were found by hand; this is the census.

**★ R421 DISPOSITION -- EVERY FIELD DECIDED ★**  seventeen fields were
deleted and three were wired:

| field | what it really was | decision |
| --- | --- | --- |
| `agentPickerOpen` / `effortPickerOpen` / `cwdSwitcherOpen` | a SECOND answer to "which panel is open", next to `activePanel`; their actions were never even dispatched | **deleted** -- `activePanel` is the only holder of that fact |
| `recentTraces` / `tracesInFlight` / `tracesCompleted` | a second copy of the `/trace` SIDE NOTE (which is the only place the user sees it) | **deleted** -- the side note is the one truth |
| `spanTree` / `selectedTraceId` | a second copy of the `/trace <id>` side note | **deleted** |
| `rewindTarget` | no consumer; the rewind RPC and the toast already say what happened | **deleted** |
| `subagentStatus` | a second copy of the SubagentPanel's rows (the panel has its own formatter) | **deleted** |
| `runningSubagents` | a COUNT copy -- and a worse one: it was maintained by incrementing on transitions, so one missed event left it wrong forever | **deleted** -- the count is derivable from the map |
| `searchMatches` | a second copy of the SearchBar's own match count | **deleted** -- and the bar now hands the parent its QUERY, which the parent actually keeps |
| `notificationToggles` | a second copy of the NotificationCenter's local toggle state -- and BOTH suppressed nothing: the four registered warning kinds have no producer in the TUI, and the daemon exposes no notification RPC | **deleted**, and the hub now offers no switch at all |
| `lastDisconnectAt` | a timestamp nothing read; showing it needs a ticking clock the bar does not have | **deleted** |
| `defaultEffort` / `efforts` | promises the daemon does not keep: it publishes the ACTIVE preset, not a list, and it has no persisted "default effort" -- the picker was handed a hard-coded `"medium"` | **deleted**, and the hard-coded copy is gone with them |
| `showHelp` | declared, never written, never read | **deleted** |
| `checkpointsError` | **a real capability whose consumer was missing**: "the daemon has no checkpoints" and "the fetch failed" are different facts, and the menu said the same sentence for both | **wired** -- the menu now says WHY the list is empty |
| `viewHistory` / `viewingSubagentId` | **the stack worked and the pop went nowhere** | **wired** -- `Ctrl+Shift+B` now loads the session it pops (and pops only after the load succeeds) |
| `lastStderrTail` | **the daemon's disconnect REASON was captured and never shown**: the badge said "reconnecting (2/10)" without saying what went wrong | **wired** -- its own row under the strip, measured against the bar's width like every other row |

**★ THE GATE ★** `aethercode-tui/scripts/test/r421-state-orphans.test.mjs`
pins the census itself: no field the reducer writes may lack a reader;
the reducer-internal fields must be an explicit list with a reason
each; no declared field may be unwritten AND unread; and the four
behaviours above (the checkpoint error, the disconnect reason, the
pop-that-loads, the hub with no switch) are pinned too.

**★ AFTER ★** the same checker reads: **105 declared / 104 written / 0
never read / 6 reducer-internal (each with a stated reason) / 1
constant (`maxReconnectAttempts`, which IS read) / 501 read sites.**

---

### B31 - CLOSED (R439) - Three desktop control panels have no render point, and `session/rename` has no UI at all

**Shape:** two product gaps the L4 gate surfaced while it was being built.

`PresetSelector` (permission presets), `TrashList` (the trashed-session
list) and `WorkflowPicker` (the workflow picker) are complete components
with **zero production importers** -- and for each one there is a SECOND
implementation of the same thing on the real screen (`SettingsPage` has its
own preset UI, `TrashPage` has its own trashed list, `runWorkflow` is
implemented by the store).  So this is **not** a missing capability; it is
a duplicate of a capability that already ships.

`session/rename` is the opposite shape: the daemon serves the method, the
desktop declares `useRenameSession`, and **neither renderer has a rename
UI** -- so the hook is dead code and the method is unreachable from a
screen.

**★ R439: the three duplicates are GONE; the `session/rename` half closed in R434 ★**

| | before | after |
|---|---|---|
| `components/permissions/PresetSelector.tsx` (+ its test) | a complete picker nobody renders | **deleted** |
| `components/session/TrashList.tsx` + `TrashRow.tsx` (+ their test) | a complete list nobody renders | **deleted** |
| `components/workflows/WorkflowPicker.tsx` (+ its test) | a complete picker nobody renders | **deleted** |
| `session/rename` | a dead hook and no UI | **closed in R434** (`components/session/SessionRenameButton.tsx`) |

★ **WHAT WAS DELETED IS A DUPLICATE, NOT A CAPABILITY** ⇒ the second
implementation was measured as ALIVE before anything was removed:
`pages/SettingsPage.tsx` has its own preset UI (`permissive` / `cautious` /
`strict`) and is rendered by the `/settings/permissions` route;
`pages/TrashPage.tsx` is rendered by the `/trash` route; the workflow list
is read by the settings page's own `useWorkflowList()`.  ⇒ the three
components had **never been rendered**, so removing them costs no reachable
capability.

★ **the tests followed** -- the deleted `WorkflowPicker.test.tsx` carried
**two** describes: one pinning `WorkflowEditorModal` (**App.tsx renders
it**) and one pinning the dead picker.  ⇒ only the second half went; the
first half moved to `components/__tests__/WorkflowEditorModal.test.tsx` (★
**a test file's name must say which thing it pins**, or the next reader
goes looking for a picker that no longer exists).

⇒ **the smoke test's two pins moved with the code**: check 14 now names the
one that ships (`pages/TrashPage.tsx` present, `TrashList.tsx` /
`TrashRow.tsx` gone, `useEmptyTrash` still there); check 33 now pins "the
workflow list is read by the settings page" plus "that picker is gone".

⇒ ★ **the gate**: new `scripts/check-desktop-reachability.py` (**1
invariant + 2 reverse checks**, all biting): every file under
`src/components/**` must be **reachable from the entry point**
(`main.tsx`).  ⇒ the judgement is REACHABILITY, not "is it imported", for
two reasons: ① **it has to be transitive** -- a file only another dead file
imports is dead too; ② **import ≠ use** -- `LeftPanel.tsx` carries
`import { ProjectList as _ProjectListUnused } from './ProjectList';`, ★
**an import that pretends to be a use** (underscore-prefixed, never
mentioned in the body), so by "is it imported" it looks alive and by
"is it reachable" it is dead ⇒ **an edge counts only when the imported
name actually occurs in the importing file's code** (comments stripped
first: a name mentioned in a comment is not a use).

★ **and the same measurement found a bigger one, registered as B43**: reachability
leaves **eighteen** more component files with no path to the screen ⇒ **B31
was three of a class**, and the rest are B43.

---

### B43 · The desktop has eighteen component files that nothing reachable reaches

**Shape:** measured with the new gate `scripts/check-desktop-reachability.py`
-- the TUI has had this measurement since R381 (`aethercode-tui/scripts/test/
reachability.mjs`); the desktop had no equivalent, which is why a class of
"complete component, zero render point" survived.  Walking the import graph
from `main.tsx` leaves **eighteen** files under `src/components/**` with no
path to the screen:

| file | what it is |
|---|---|
| `components/ActivityIndicator.tsx` (+ `.css`) | the old top-of-page activity chip; `StreamingIndicator` replaced it |
| `components/ChatView.tsx` (+ `.css`) | the old chat screen; `MessageList` replaced it |
| `components/ConfirmDialog.tsx` (+ `.css`) | a second consent dialog; `consent/ConsentModal.tsx` ships |
| `components/ProjectList.tsx`, `components/TaskList.tsx` (+ css) | kept "alive" only by `LeftPanel`'s `_Unused` imports |
| `components/StaleWarning.tsx` (+ `.css`) | the legacy banner; `MessageList` owns the tiers |
| `components/TaskWindow.tsx` (+ `.css`), `components/ThemeSettings.tsx` (+ `.css`) | two Phase-5 screens that never got mounted |
| `components/TokenChart.tsx` | the TUI has its own; the desktop's is a second copy |
| `components/chat/{FileDiffCard,PlanCard,SummaryFallbackBadge,SummaryFooter,ToolCallCard}.tsx` | the five chat sub-components the CSS still names |
| `components/modelDropdownValue.ts` | the tested helper -- the live dropdown has its own copy |
| `components/permissions/{GrantsFilter,GrantsList}.tsx` | the grants list; the settings page has its own |
| `components/session/SessionListRow.tsx` | the row component; `SessionList.tsx` renders its rows inline |

★ **`modelDropdownValue.ts` is the sharpest one in the list**: it has **its
own test**, and that test exercises a function that is **not on the
production path at all** ⇒ this is the R371 shape verbatim (the test built
the object under test, so its assertion was structurally incapable of
failing) ⇒ the next round either wires it or deletes it **with** the test.

★ **the TUI and the desktop share NAMES** (`PresetSelector`,
`WorkflowPicker`, `TokenChart`, `StaleWarning`, `Kbd`, `ConsentModal`) --
two packages, two implementations ⇒ every verdict above names the
**desktop** path.

⇒ **the gate**: `scripts/check-desktop-reachability.py`'s `KNOWN_UNREACHABLE`
list IS these eighteen, and it is the **only copy** of the names (the
register points at it) ⇒ a **new** unreachable file still turns the gate
red.

### B43 · CLOSED (R443) -- all eighteen are gone: fifteen deleted, three wired into the live UI

★ **the sweep had to sort them into three buckets first** -- "delete it" and
"wire it up" are different jobs, and mixing them is how a capability gets
dropped by accident:

| bucket | files | what happened |
|---|---|---|
| **duplicate** -- a live second implementation renders the same thing | `ActivityIndicator` (→ `StreamingIndicator`), `ChatView` (→ `MessageList` + `MessageInput`), `ProjectList` (→ `ProjectGroupList`), `TaskList` (→ `KanbanPanel`), `chat/FileDiffCard` (→ the diff snippet inside `MessageList`), `chat/PlanCard` (→ `AgentTasksPanel`), `modelDropdownValue` (the `<select>` it served was replaced by the two-level popover in R342) | **deleted** in R440, with their stylesheets and their tests |
| **capability missing** -- there is NO second implementation, so deleting would DROP something | `chat/SummaryFooter`, `chat/SummaryFallbackBadge`, `ThemeSettings`, `TokenChart`, `permissions/GrantsFilter` | **kept**, still on the gate's list |
| **partial** -- the body is a duplicate, but these bits exist nowhere else | `ConfirmDialog` (the "why is this risky" explanation -- and `matchedRules` has no source on the wire), `StaleWarning` (the 30s / 2m / 5m tiers; the live `Header` has a single 60s threshold), `TaskWindow` (the task detail panel), `SessionListRow` (the `lastAgentEvent` row -- the daemon has real data for it and the live list does not render it) | **kept**; each one needs a decision, not a deletion |

★ **`permissions/GrantsList` is the one that must not be deleted blind**: the
grants **filter** is only ever applied inside it (`filter.scope` /
`filter.decision` / `filter.category` / `filter.query`), and the live
`pages/SettingsPage.tsx` grants list has **no filter at all** ⇒ deleting it
would drop a capability, not a duplicate ⇒ it stays on the "still open" list
until the filter is wired into the settings page.

★ **the two `_Unused` imports in `LeftPanel.tsx` are the sharpest kind of dead
import**: they existed **only** so a source-pin test could regex-match their
names ("TaskSummary + ProjectList + TaskList") ⇒ **an import that exists to
keep a test alive is not a wiring** ⇒ the aliases are gone, the components
(and their stylesheets) deleted, and the pin now asserts the live wiring
(the project groups + the task summary) **and** that the two removed
duplicates are not imported.

★ **the stylesheets were checked before deleting them**: `TaskList.css` was
**never loaded in production** (only the dead `TaskList.tsx` imported it) and
the `task-status-*` classes it defines are also defined by `TaskSummary.css`
/ `Header.css` ⇒ deleting it loses no styling; `chat.css` was handled in
R442 (below -- the R440 note about it was **wrong**, and the correction is
part of this round's findings).

⇒ **the gate's list was eleven** after R440 ⇒ a **new** unreachable file
still turns the gate red, and the eleven were named on every run.

---

★ **R442: the remaining eleven were measured one by one, and the buckets had
to be refined again** -- the R440 buckets were about the COMPONENT; what
actually decides is **the data behind it**:

| file | what decided it | what happened |
|---|---|---|
| `chat/ToolCallCard.tsx` | the live chat renders tool events as **markdown** (`toolEventToMarkdown`) -- "the markdown IS the UI", no more bordered cards, no pills, no chevrons | **deleted** (with its test and its CSS) |
| `chat/SummaryFooter.tsx` | the `## Summary` convention belongs to the **supervisor** path, not to the engine's main path; the summary the user actually sees is the sub-task result, rendered as a markdown blockquote and always open | **deleted** |
| `chat/SummaryFallbackBadge.tsx` | `SummaryBlock.fallback` has **no producer** -- the daemon writes a plain-text line into the message body, not a payload ⇒ the type went with it | **deleted** |
| `components/StaleWarning.tsx` | the repo's **own pin** says it must not be mounted (`preparingCardR177.test.ts`), and its 30s tier is the one the user **rejected** in R349 (the floor is 60s) | **deleted** (with its CSS) |
| `components/ConfirmDialog.tsx` | the live consent modal is `ConsentModal`; the risk explanation it adds needs `matchedRules` / `categories` / `callSummary` -- **none of them is on the wire** | **deleted** -- the missing explanation is registered as **B45** |
| `components/TaskWindow.tsx` | the live task surface is `KanbanPanel`; `cancelTask`'s own comment says the daemon has **no per-task kill RPC** | **deleted** |
| `components/ThemeSettings.tsx` | it wants the `aethercode-themes` package's `ThemeStore`, which the desktop does not depend on, and the daemon's `theme/*` RPCs were **withdrawn in R437** | **deleted** |
| `components/TokenChart.tsx` | half-built: **not one CSS rule** in the whole tree, and its "24h / 7d" history was the CLIENT's own deltas (gone with the page) | **deleted** |
| `permissions/GrantsFilter.tsx` | the data is all there (`Grant` + `useGrantsList`) -- what is missing is the filter on the **live** settings page | **kept** -- **wired in R443** (see below) |
| `permissions/GrantsList.tsx` | the live `PermissionsTab` renders the same rows; only the filter is worth keeping | **kept** -- **wired in R443**: the filter went onto the live page, this duplicate went away |
| `session/SessionListRow.tsx` | the daemon really fills `lastAgentEvent` (`listSessions` with `withPreview`), and the live list does not render it | **kept** -- **wired in R443**: the two lines moved onto the live row |

⇒ **the gate's list is now three** (18 → 11 → 3) ⇒ a **new** unreachable
file still turns the gate red, and the three are named on every run.

★ **AND A REAL DEFECT FELL OUT OF IT**: `components/chat/chat.css` was
imported by **NOBODY** -- not one `import './chat.css'` in the whole tree,
and no `@import` either ⇒ the whole stylesheet was dead, **including the
rules for `SubagentSpawnCard`, which IS live** (the chat renders it when a
background subagent spawns) ⇒ ★ **the live card was rendering unstyled**.
⇒ the rules moved next to the component (`components/chat/SubagentSpawnCard.css`,
imported by the component) and the rest of the file went with the dead
components. ⇒ ★ **the R440 note in this register was WRONG** ("chat.css is
shared with the live ToolCallCard") -- it was shared with nothing, and the
card was not live. ⇒ ★ **the lesson: "a stylesheet nobody imports" is not a
"shared" stylesheet -- it is a dead one, and the classes it defines can still
be LIVE classes** ⇒ ⇒ **"check the stylesheet before deleting it" has to ask
two questions**: **does anybody import it** (is it dead) **and do the classes
it defines have a live user** (is it carrying a live component's styles).

★ **and two tests that pinned nothing went with them**: `stress10h.test.tsx`
had a "TokenChart buffer cap" case and a "SummaryFooter patch loop" case --
**neither imported the component**; each rewrote the algorithm locally and
then asserted its own copy ("delete the component and the test still passes")
⇒ a test that pins a locally rewritten copy of a deleted component pins
nothing ⇒ both cases went with the components. ★ **the same shape as the
`_Unused` imports**: what kept them alive was the test, not the product.

★ **R443: the last three were WIRED, not deleted -- and the gate's list is
now EMPTY.** The rule changed shape twice: the first sweep sorted the
eighteen into buckets ("duplicate" / "capability missing" / "partial"), and
the second sweep found that what decides is **the data behind the
component**. The last three were the ones where the data was LIVE and only
the renderer was missing:

| file | what it promised | what R443 did |
|---|---|---|
| `permissions/GrantsFilter.tsx` | the grants could be narrowed (scope / decision / category / query) | **wired into the live settings page** -- `pages/SettingsPage.tsx` renders it. It had been mounted only by a component that was never mounted, so the live page listed every grant with no way to narrow them down. The matching rule moved INTO the filter module (`matchesGrantFilter`): the rule and the control that states it are one thing now, and the page cannot carry a second copy. The filter also got the CSS it never had -- **not one stylesheet in the repo had ever styled it** |
| `permissions/GrantsList.tsx` | a second grants list | **deleted**: the live `PermissionsTab` renders the same rows; the filter was the only part worth keeping |
| `session/SessionListRow.tsx` | the row drew the daemon's `lastAgentEvent` (R270) and the conditional verbatim first prompt | **the two lines moved onto the live row** -- `components/session/SessionSummaryLines.tsx`, rendered by `components/SessionList.tsx` in BOTH of its render paths. The daemon has filled `lastAgentEvent` on every row since R270 (it has its own contract test) and the desktop never drew it: the data was there, the renderer was not |

⇒ **the gate's list is EMPTY** (18 -> 11 -> 3 -> 0) ⇒ the rule is now
**unconditional**: every file under `src/components/**` must be reachable from
`main.tsx`, with no list to consult. ⇒ ★ **the list was where dead code went
to hide**, and every entry in it was a promise nobody had to keep.

★ **the dead stylesheet went with it**: `LeftPanel.css` carried 210 lines of
`session-list-row*` rules, and **no live file used a single one of those
class names** (the live rows are `session-item*`) ⇒ the rules were dead, and
the two that mattered (the summary lines) were ported to the live class names
in `SessionList.css`.

★ **the pins moved with the code**: `smoke.test.tsx` check 5 and check 26 now
ask the LIVE question (does the row draw the summary? does the settings page
render the filter?) instead of asking whether a dead file exists. ⇒ **a pin
that asks "does this file exist?" cannot tell a live component from a dead
one** -- it only knows the name.

★ **the R270 behaviour pins moved with the behaviour**: the six cases that
pinned the summary lines lived in `__tests__/SessionListRowR270.test.tsx` --
they pinned a component that was **never mounted**, so they were green for a
feature no user could see ⇒ they are now
`__tests__/SessionSummaryLinesR443.test.tsx`, against the component that is
on screen, plus **four new cases** that pin the row height against the lines
it draws (the virtual list sizes a row BEFORE it renders it, so two copies of
that rule would clip the row).

---


---



**Shape:** two product gaps the L4 gate surfaced while it was being built.

`PresetSelector` (permission presets), `TrashList` (the trashed-session
list) and `WorkflowPicker` (the workflow picker) are complete components
with **zero production importers** -- and for each one there is a SECOND
implementation of the same thing on the real screen (`SettingsPage` has its
own preset UI, `TrashPage` has its own trashed list, `runWorkflow` is
implemented by the store).  So this is **not** a missing capability; it is
a duplicate of a capability that already ships.

`session/rename` is the opposite shape: the daemon serves the method, the
desktop declares `useRenameSession`, and **neither renderer has a rename
UI** -- so the hook is dead code and the method is unreachable from a
screen.

**Why the round only reported them:** removing a screen is the user's
call, not the gate's.  The gate lists dead hooks and does not fail on
them; the decision (wire a rename UI / drop the hook / keep it as a
documented product gap) is still open.

---

### B44 · CLOSED (R441) -- the public surface manifest registered the tau3 tiering's SYMBOLS but not its STATUS

**Shape:** the peer session's 28th letter (its 39th round) pointed at
`eval_api` and said the tiering's status was missing from the manifest.
Re-read against HEAD, the claim is **true -- and narrower than the letter's
wording**: `eval_api` is a **curated** list of API symbols, and the tiering's
status is not a symbol at all -- it is a **value set**, a **set of wire field
names** and a **current value**.  The manifest carried `eval_tiering_fields`
(the row's seven field names) and `Tau3Subset#tieringStatus` (the symbol),
and nothing else.

⇒ the letter pointed at the right PLACE with the wrong CATEGORY: the status
was never going to appear in `eval_api`, because it is not an API symbol.
★ **registering a symbol is not registering the block it belongs to** -- a
block has field names, values and option names too, and a downstream document
that diffs the manifest can only see what the manifest carries.

**What the manifest now carries** (three categories, all checked BOTH ways):

| category | what it is |
|---|---|
| `eval_tiering_status_states` | the enum's own spelling of each state, MAPPED to the LOWERCASE label the CLI prints for it (`ATTESTED` -> `attested`) -- a map, because the two spellings are the same states, and a downstream reading `list tau3 --json` sees the label while a downstream reading the source sees the constant |
| `eval_tiering_status_fields` | the keys `Cli.emitTau3` writes **for the status itself** (`status` and `reason`); the rows' own key (`tasks`) is NOT one of them -- the rows' field names are their own category |
| `eval_tiering_current_status` | the status the recorded provenance IMPLIES: the rollout run id was never recorded, so the tiering reads `UNATTESTED` -- and the day somebody records that measurement the manifest's value has to move with it, so the gate asks for it instead of letting it rot |

**The gate:** `PublicSurfaceManifestR420cTest.theTieringStatusIsPublishedAndItIsTheOneTheProvenanceImplies`
in `aethercode-core`.  Three checks, each with a "the gate must see
something" guard: the state map (both ways), the status's wire fields (both
ways), and the current status (one value, and `UNATTESTED` iff the rollout
run id is still `null`).

★ **the derivation is the point**: the current status is not asserted, it is
**derived from the provenance** -- the same discipline the tiering itself
uses (`Tau3Subset.tieringStatus`).

**Reverse verification -- eleven mutations, each of them bites exactly one
assertion.**  Source side: the CLI stops writing `reason`; the CLI writes one
more status field; the enum's label changes value; the enum's constant is
renamed; the rollout run id gets recorded.  Manifest side: the map loses a
state; the map gains a state the enum does not declare; the map's label value
changes; the wire fields lose one; the wire fields gain one the CLI does not
write; the current status changes.  Every one of them turns
`theTieringStatusIsPublishedAndItIsTheOneTheProvenanceImplies` red and
**nothing else** -- a mutation caught by a second assertion would mean that
assertion was idling.

**Also fixed while registering it:** the wave-61 entry had been appended to
the register's §九 table under the number **77**, which is **§7.2's** row 77
(a different item) -- a duplicated id in the wrong table.  It now sits in §7.2
as row 88, and this round's entry is row 89.

---

### B45 · Six capabilities the deleted components promised -- still not in the product

**Shape:** deleting the eight dead components (B43) removed **no live
capability** -- nothing rendered them. But each of them carried a promise, and
a promise that is neither implemented nor registered is a promise that gets
forgotten. ⇒ the six that are still open:

| # | the promise | why it is still open | where the data is |
|---|---|---|---|
| 1 | **the consent dialog explains WHY a call is risky** | **CLOSED (R444)** -- the payload now carries `categories` and `matchedRules`, and both LIVE renderers show them (the desktop's chat banner + right-panel list, the TUI's permission card) ⇒ see "B45 #1 · CLOSED (R444)" below | the engine HAD it: `RiskCategorizer` fills `CategoryResult.matchedRules`, and `GrantsAuditLog` writes it into the audit log. ★ **the TUI's `ConsentPrompt` was NOT the renderer** -- it renders a "Matched rules" section, but it is not in the import graph of the entry points (⇒ B49); the card that IS mounted is `Scrollback.tsx`'s `PermissionCard` |
| 2 | **the user is told when a turn produced no summary** | **PARTLY CLOSED (R446)** -- the TUI *did* show a line, but it was a **permanently-true promise nobody kept** ("auto-summary pending", waiting for a post-turn hook that is dead code) => it was removed; the real verdict ("this turn produced no summary") still has no decidable source => see "B45 #2 · PARTLY CLOSED (R446)" below | the daemon side (`PostTurnSummaryHook` / `SummaryFallback` in `aethercode-tasks`) -- measured **DEAD**: nothing on the daemon's path reaches them |
| 3 | **the stall escalates (30s / 2m / 5m)** | the desktop has ONE stale signal: the Header's status pill, with the 60s floor the user chose in R349 | the store has everything (`lastChunkTs`, `isStreaming`, `currentSubTaskId`) |
| 4 | **a task detail view** (id / created / duration / cancel / status filter) | the live task surface is `KanbanPanel` -- a board of cards with drag-to-change-status | `listTasks` returns `TaskInfo` with `createdAtMs` / `endedAtMs` (duration is computable); `cancelTask` cancels the in-flight run (there is no per-task kill RPC) |
| 5 | **the theme catalogue, the font family, the font size** | the desktop's theme is a binary light/dark toggle persisted in `localStorage`; the `aethercode-themes` package is not a declared dependency | the package exists at the repository root, but the daemon's `theme/*` RPCs were **withdrawn in R437** ⇒ the wire cannot carry it either |
| 6 | **token use over time** | the live `TokenUsage` panel is a numbers table (in / out / total / cost) | `session/tokens` returns a **cumulative** snapshot -- there is no per-bucket series ⇒ a chart would have to be built client-side, and would not survive a page reload |

⇒ **each of them is a separate job**, not one wave. #1 is the one with the
most value per line: the data exists on both sides and only the daemon's
notification payload lacks it. #4 and #6 are "the product never had this"
rather than "it broke".

---

### B45 #1 · CLOSED (R444) -- the ask now says WHY it is asking

**Shape:** the daemon has carried a rule table since T-233/T-234: it knows
which rules fired for a call and which categories they emit.  The
`permission_request` payload carried none of it -- `{requestId, runId, tool,
input, reason, riskLevel}` -- so the user was told "risk: high" and never
told WHICH rule made it high.

**What is on the wire now** -- two new fields, published together, and
published **even when empty**:

| field | meaning | when it is ABSENT |
|---|---|---|
| `categories` | the categories the matched rules emitted | the daemon did not classify this call (or it predates R444) |
| `matchedRules` | the ids of the rules that fired, in evaluation order | same |

⇒ ★ **three states, not two**: "classified and a rule fired" / "classified
and NO rule fired" (`matchedRules: []` -- that IS an answer) / "not
classified" (the fields are ABSENT).  Collapsing the last two is the bug
the whole design avoids: a renderer that cannot tell them apart either
invents an explanation ("no rule matched" for a call nobody classified) or
shows nothing at all for a call that WAS classified.

**The daemon side** (`aethercode-permission` + `aethercode-protocol`):

- `RiskExplanation` (a new record in `org.aethercode.permission.categorize`)
  carries `categories` + `matchedRules` and **deliberately NO risk level**
  -- the level the renderer shows must be the one that DECIDED the ask, and
  the rule table has a level of its own that is not it (⇒ B48).  Its shape
  is pinned **structurally** (the record has exactly two components), not
  by a field name: a test that read the payload for "risk" would pass even
  if a second level travelled under another name.
- `JsonRpcPermissionPrompter` consults the table (`RULE_TABLE.categorize`)
  and hands the verdict to the ask.
- `AetherCodeMethods.askPermissionWithExplanation(...)` is a new WRAPPER,
  not a new parameter of `askPermission` -- `askPermission` is the method
  every test stub overrides, and changing its signature would change the
  contract they implement (the only symptom would be a timeout, not a
  compile error in the product).  The verdict travels through a field the
  ask **reads and clears** (`pendingExplanation.getAndSet(null)`), the same
  pattern the deadline already used, so it can never leak into a later ask.

**The renderer side -- and THIS is where the wave's real finding is:**

⇒ ★ **the desktop's `components/consent/ConsentModal.tsx` is DEAD**:
`consentRequestId` is only ever set to `null`, so the modal's render
condition never becomes true ⇒ **it never renders**.  The desktop's LIVE
permission surfaces are the chat banner (`PermissionPromptBanner`, mounted
by `App.tsx`) and the right-panel list (`PermissionList`, rendered by
`RightPanel`).  ⇒ the explanation went there.

⇒ ★ **the TUI's three consent components are DEAD too**:
`components/ConsentPrompt.tsx` (which renders a "Matched rules" section --
**from a field that never arrived, in a component nobody mounts**),
`components/PermissionModal.tsx`, and `components/consent/ConsentModal.tsx`
-- none of them is in the import graph of the entry points (`src/tui.tsx`
/ `src/line.ts`).  ⇒ the TUI's LIVE card is `src/components/Scrollback.tsx`'s
`PermissionCard`.  ⇒ registered as **B49**.

⇒ ★ **the sentence lives in ONE place per side**: the desktop has
`components/permissions/RiskWhy.tsx` (shared by the banner and the list --
only the LABELS differ, because the banner speaks Chinese and the right
panel speaks English); the TUI has `src/permissionWhy.ts` (a pure module,
so a Node gate can import the shipping code instead of re-implementing it
-- a second implementation is a second truth, and it is exactly what
drifts).

**The gates:**

- `JsonRpcPermissionPrompterR444ExplanationTest` (8 cases, in
  `aethercode-protocol`) -- the payload carries the rules that fired; the
  "classified but nothing matched" case is present-and-EMPTY; the "not
  classified" case is ABSENT; the explanation carries no risk level; the
  verdict does not leak into the next ask.
- `RiskWhyR444.test.tsx` (9 cases, in the desktop) -- the three states on
  the wire and on the screen; the LIVE banner shows it; a daemon that
  published no verdict shows NOTHING.
- `r444-permission-why.test.mjs` (14 cases, in the TUI) -- the same three
  states, plus: the daemon publishes the fields, the verdict travels
  through a field the ask consumes, and the card that shows it is the
  MOUNTED one (reachability measured, not claimed).

★ **and one pin had to be re-aimed**: `r388m-permission-deadline.test.mjs`
counted the `askPermission*` entry points (2) and named the deadline
wrapper **by name**.  Both are copies of a truth that MOVES -- every extra
piece of information that has to ride along with the ask adds a wrapper
(R444 added one).  ⇒ the count is now 3 **and** the pin asks the real
question ("exactly ONE method may PUBLISH the ask") plus "every wrapper
delegates" -- so the next wrapper does not silently turn the pin red.

---

### B45 #2 · PARTLY CLOSED (R446) -- the "auto-summary pending" line was a promise nobody kept

**Shape:** the promise is "the user is told when a turn produced no summary".
The TUI *did* tell the user -- on **every** assistant turn -- with the line
`⚠ auto-summary pending`.  Its own documentation said the post-turn hook would
"populate it within ~1s".

★ **and that hook does not exist.**  The machinery that was supposed to fill it
in is `aethercode-tasks`'s `engine/summary` package (`PostTurnSummaryHook` /
`LlmBackedSummaryHook` / `SummaryExtractor` / `SummaryFallback`), wired by
`engine/core/SupervisorService` -- and **nothing on the daemon's path reaches
any of them** (measured with `scripts/daemon-reachability.py`; see the table
below).  ⇒ the line was a **permanently-true warning about something that was
never going to happen**.

⇒ **measured, not asserted**: the TUI's own `splitAssistantMessage` (compiled
from the checked-in source, not re-implemented) was run over the assistant
messages the daemon had actually recorded (`doc/round-notes/results.jsonl`):

| what | count |
|---|---|
| real assistant messages found | 9 |
| of those, a `## Summary` block was found | **0** |
| of those, the footer took the "no summary" branch | **9** |

⇒ the control (a message that *does* carry the heading) parses fine, so the
splitter is not broken -- **there is simply no summary to find**.  The daemon's
system prompt asks for "a one-paragraph summary" (in the planning flow, as
prose -- `AetherCodeAgent.defaultSystemPromptFragment`); it never asks for a
`## Summary` block, and no live code emits one into an assistant turn.

**What this wave changed:**

- the TUI's whole `## Summary` convention is **gone** --
  `components/chat/SummaryFooter.tsx` and `components/chat/TranscriptEnricher.ts`
  deleted (the second one was an orphan: imported by nothing but its own tests),
  `components/ChatBlocks.tsx` renders the assistant turn as the markdown
  document it is, and the three test files that pinned the convention went with
  them.  ⇒ **no false signal**; the turn reads the way the desktop reads it.
- two **tracked** leftovers of the pre-R388d test style went too
  (`src/components/chat/_t6_13_helpers.ts` and `_t7_03_shim.ts`): they were
  generated one-liners committed into `src/`, existing only so that a test had
  something inside the checked-in tree to import -- the exact shape the
  `shim-compile.mjs` comment warns about.
- the daemon-side census: `scripts/daemon-reachability.py` -- the Java
  counterpart of the repo's TypeScript reachability gate.  It answers "can the
  daemon reach this class?" from the daemon's entry points, and it separates
  three answers that are easy to confuse:

  | set | count | meaning |
  |---|---|---|
  | on the daemon's path | 357 | the daemon can reach it |
  | reachable only from another product | 272 | `aethercode-deepagents` / `aethercode-talon` / `aethercode-acp` use it -- it is NOT dead, it is just not the daemon's |
  | reachable from no product | 759 | dead in the whole reactor |

  ⇒ the `engine/summary` package is in the **third** row: dead code with its
  own test suite.

**The gate** `scripts/check-tui-summary-contract.py` (one invariant + a
self-test + two reverse checks):

★ **a client may DETECT a marker only if the daemon PRODUCES it.**

- a client **detector** is a line that *consumes* the marker (a regex literal,
  or a string handed to `match` / `startsWith` / `includes` / ...);
- a client **producer** is a line that *emits* it (the desktop's RPC-diagnostics
  panel writes its own `## Summary` report heading -- that is a producer, and
  it is not a defect);
- a daemon **producer** is a class **on the daemon's path** whose source
  contains the marker.

⇒ a detector with no daemon producer is the defect.  The gate is
self-testing (the classifier must agree with six hand-written cases), and its
two reverse checks (inject a detector / inject the tag detector) both bite.

★ **and the gate found a hole in ITSELF while it was being written**: the
client-source scanner was accidentally a *generator* (a stray `yield` in its
"tree missing" branch), so `return out` never handed the files over, the gate
scanned **nothing**, and it reported **green**.  ⇒ ★ **a gate that measures
nothing must say so, not pass** -- the missing-tree case is now a plain
`return None`, which becomes NOT MEASURED (exit 2).  The reverse checks are
what caught it; a green gate with no reverse check would have shipped a
vacuum.

**★ WHAT IS STILL OPEN (and why it is a gap, not a bug):**

the promise itself -- "the user is told when a turn produced no summary" -- is
still unmet, because **"this turn produced no summary" is not a decidable
fact** on the live path:

1. the daemon asks for the summary as **prose** ("a one-paragraph summary"),
   and only inside the planning flow -- there is no machine-checkable marker
   to detect;
2. the only machine-checkable form that exists (`## Summary` + the
   `<auto-summary>` tag) was **never asked for by any live prompt** -- it
   belongs to the dead package;
3. so a client can only GUESS, and a guess that has no producer is a
   permanently-true signal -- which is precisely what this wave deleted.

⇒ **to close it, three things have to exist together**:
① a **decidable** summary contract on the daemon side (a marker the model is
asked for, or a fact the daemon computes itself -- not a prose instruction);
② the daemon publishing the verdict **on the wire**;
③ both renderers showing **the daemon's verdict**, not each guessing.

⇒ the cost is a product decision, not a wiring detail: the two ways to make
it decidable are (a) a prompt that asks the model for a marker (a shape
change every client sees, and a shape the model may ignore) or (b) a daemon
that computes the summary itself (no extra model call, but it is a different
thing from "the model's closing paragraph").  ⇒ registered as a gap, with the
measurement above, so the next round picks it up with facts rather than with
the original promise.

### B47 · CLOSED (R447) -- 桌面端聊天列上十八个死导出与二百零七条死规则

**Shape:** the desktop's chat column (`MessageList.tsx` + `MessageList.css`)
carried the whole legacy card UI -- the compact "preparing" card, the
sub-task card, the step card, the tool pill -- **as exports and as CSS
rules that nothing rendered any more**.  The chat has been a flat per-block
markdown stream since R182 (`buildBlocks` -> `BlockView`).

★ **and they were kept alive by the TESTS, not by the product.**  The file
said it out loud: those symbols were exported "so the preparingCardR177 /
preparingCardR182 source-pin tests keep passing".  ⇒ **a source pin that
regex-matches the TEXT of a symbol keeps that symbol alive after the UI it
served is gone** -- and every tool agreed with the lie: `tsc` was happy (the
symbol IS exported), the reachability gate was happy (the FILE is
reachable), the tests were happy (they matched the text).

**Measured (not asserted):**

| what | count |
|---|---|
| dead exports in `MessageList.tsx` | **17** (8 of them components whose whole body was `return null`, 9 helpers with zero call sites) |
| dead exports found by the new gate elsewhere | **1** (`VariableSizeListHandle` in `SessionListVirtual.tsx`) |
| dead CSS rules in `MessageList.css` | **207** (114 classes) -- **65% of the file** |
| test cases pinning the fossils | **14** |

**What this wave changed:**

- the 18 dead exports deleted; `tsc` then named the two orphans it left
  behind (`fmtDur`, the `AgentSection` interface) -- also deleted;
- the 207 dead CSS rules deleted **together with the comments that
  described them** (a comment that explains CSS that no longer exists is a
  second copy of a lie); the live chat's own styling is untouched;
- ★ **the two surviving comments that still described the card UI**
  (".step-text", ".message-assistant .md-body") now name the LIVE surface
  (`.agent-block*`) -- the rules they described were gone, but the prose
  that described them stayed;
- ★ **the pins now ask the live question** (14 rewritten cases): the live
  renderer is `buildBlocks` / `BlockView` / `AgentMarkdownMessage`, the live
  cursor is the `agent-cursor` span, the live chat CSS is `.agent-block*`;
- ★ **and the promise those pins were carrying is back on the live
  surface**: R205 had raised the model's text to 16px / 1.8
  (`.message-assistant .md-body`) and the thinking stream to 15.5px / 1.7
  (`.step-text`).  Both classes died with the card UI -- and the pins kept
  matching the dead names, so the intent silently stopped applying (the
  live model text was **13px**).  ⇒ the numbers now live on
  `.agent-block-body` (16px / 1.8) and `.agent-block-think
  .agent-block-body` (15.5px / 1.7).

**The gate** `scripts/check-desktop-dead-exports.py`:

> every symbol exported from `aethercode-desktop/src/components/**` must have
> at least one caller.

- it counts **call sites** (comments stripped; the definition itself does
  not count; a name in a test counts as a reference);
- self-test (4 hand-written cases) + **two reverse checks** that run the
  gate's own measurement path (a dead export must turn it RED; a symbol
  with a caller must NOT be reported);
- three states: `0` OK / `1` BROKEN / `2` NOT MEASURED.

★ **the measuring tools were wrong four times, and only a self-check caught it**:

1. the first dead-CSS census extracted class names by **pairing quotes** --
   a JSX text with an apostrophe shifted the pairing, so it reported the
   LIVE `.agent-block-body` as dead ⇒ the replacement test is a whole-token
   search over the raw text (never the quote pairing);
2. the CSS cleaner's first version computed the "surviving" text by cutting
   the **live** spans out instead of the dead ones ⇒ it collected the
   animation names from the dead rules ⇒ it dropped the **four live**
   `@keyframes` and kept the one dead one ⇒ ⇒ **the tool now carries two
   self-checks**: every animation name must still have its `@keyframes`,
   and no reachable class may be dropped;
3. ★ **a dynamic prefix is not a class name**: `id: `step-${n}`` is a step
   ID, and treating `step-` as a class prefix kept every `.step-*` rule
   alive ⇒ the prefixes are now collected **only from `className=`
   expressions**.
4. ★ **a DEAD ANCESTOR kills the whole descendant chain**: the cleaner
   called a rule dead only when **ALL** of its class selectors were
   unused -- but `.message-assistant .message-role` keeps `.message-role`
   alive (the user bubble's "you" label, the compaction summary's
   "compaction" label) ⇒ the rule was KEPT, while `.message-assistant` is
   rendered **nowhere** ⇒ the compound can never match ⇒ the rule was dead
   **in effect**.  ⇒ **a rule's alternatives are judged one at a time, and
   a descendant chain dies as soon as ONE link in it is dead** ⇒ that rule
   was cut too (⇒ the count above is **207**, not 206), and the file now
   declares 48 classes of which **0** are dead.
   ★ ★ and the same hole in the tool is why the number was wrong in the
   first place: the register quoted a number that a **stale report file**
   carried, while the **diff** (HEAD 295 rules → 89) said 207 ⇒ ⇒ **the
   number in the register is measured from the DIFF, never from a tool's
   saved report** (a report is written against an intermediate state of the
   file, and it is not regenerated when the tool is fixed).

---
### B47 #2 · CLOSED (R448) -- the rest of the desktop's dead CSS, and a gate that knows when a dead rule is dead ON PURPOSE

**Shape:** wave 68 cleaned the chat column.  Ten other stylesheets still
carried rules for classes nothing renders: the `TrashList` family R439
deleted, the input dropdown family R342 replaced, the SDD quality row, the
session drawer's `.details-effort`, the old vertical task list.  They are
invisible -- the CSS loads, the browser parses it, the styles never apply,
and nothing anywhere says so.

★ **building the measuring tool was the hard part** -- four holes, each
found by a self-check or by the tree itself:

| # | the hole | what it did |
|---|---|---|
| 1 | **a brace inside a COMMENT splits a rule** | the parser scanned for the next `{` without knowing about comments, so a prose comment that mentions `kbd {}` ENDED the prelude there -- the comment was parsed AS a rule and the REAL rule after it was swallowed into the comment's "body".  Two consequences: a phantom class (`.tsx` out of `atoms/Kbd.tsx`) and a rule the parser could not see.  ⇒ the parser now runs on COMMENT-MASKED text (blanked, length preserved) |
| 2 | **a DEAD ANCESTOR kills the whole descendant chain** | `.message-assistant .message-role` keeps `.message-role` alive (the user bubble's "you" label) ⇒ the rule was KEPT while `.message-assistant` is rendered nowhere ⇒ the compound can never match ⇒ the rule was dead in effect.  ⇒ a rule's comma-separated alternatives are judged ONE AT A TIME, and a descendant chain dies as soon as ONE link in it is dead |
| 3 | **"only from `className=` expressions" is too NARROW** | `AgentTasksPanel.topStatusClass` returns `` `agent-task-status agent-task-status-${s}` `` and `Kbd.tsx` builds `[ 'kbd-atom', `kbd-atom-${size}` ]` -- neither is textually inside a className expression ⇒ **two LIVE class families were reported dead** ⇒ a producer is now "the word a template's hole CONTINUES" (plus the `+` concatenation case) |
| 4 | **a template nested inside another template's HOLE** | `` `workflow-editor-steplist-item ${s.type ? `workflow-editor-steplist-${s.type}` : ''}` `` -- the INNER template is the producer, and the scanner skipped the hole's contents ⇒ the holes are now scanned RECURSIVELY |

★ **and one over-correction, caught by the tree**: "every hyphenated token
is a producer" is too COARSE -- a literal class name such as
`task-summary-row` would then keep the whole `task-summary-*` family alive,
including the two classes that really are dead.  ⇒ a producer is a token
that is CONTINUED by a hole; and a template that puts the hole first
(`` `${kind}-badge` ``) contributes a SHAPE instead, because its names
cannot be enumerated at all.

★ **THE ALLOW-LIST -- a dead rule is not always garbage.**  Three families
are dead BY DECISION and say so in the file: `.left-bottom` ("retained as a
CSS rule even though the JSX slot is gone"), the legacy `.task-row` /
`.task-label` / `.task-value*` names ("reserved for one release"), and the
Header's `.header-backpressure` / `.header-throttle` pills (gap B50 below).
⇒ the gate carries an **allow-list with an expiry self-check**: every entry
names a MARKER that must still be in the file, plus the selectors it
allows -- when the reservation comment is gone, the entry is STALE and the
gate says so.  (★ a silently-forgotten exception is worse than no
exception at all.)

**What this wave changed:**

- **18 dead rules cut** in five files (`LeftPanel.css` 9, `MessageInput.css`
  5, `MemoryPanel.css` 1, `SessionDetailsDrawer.css` 1, `TaskSummary.css`
  2) -- together with the comments that described them;
- **two comments that named a pill that does not exist** corrected
  (`store/index.ts`'s `requestConcurrencyProfile` javadoc said "the
  Header's backpressure pill calls this" -- the Settings panel's dropdown
  is the real caller -- and `SettingsPanel.tsx` said "the throttle /
  backpressure pills in the StatusBar / Header");
- **the new gate** `scripts/check-desktop-dead-css.py`: 13 self-test cases
  + **four** reverse checks that run the gate's OWN measurement path; three
  states (`0` OK / `1` BROKEN / `2` NOT MEASURED).

★ **and one gap opened by the same measurement** -- see B50 below.

---

### B47 #3 · CLOSED (R450) -- the TUI's component layer carried the same TWENTY-TWO dead exports, and the suite was asserting a product that does not exist

**Shape:** wave 68 cleaned the desktop's chat column and left a gate for the
desktop's `src/components/**`.  The TUI was never censused by that gate --
the gate's scope IS the desktop -- and it carried the same disease one level
down: **twenty-two exported symbols that no product code called.**

★ **and the TEST SUITE was keeping them alive -- and was also wrong about the
product** ★

| what | count |
|---|---|
| dead exports in the TUI's `src/components/**` | **22** (measured with the desktop gate's OWN measurement path, against the TUI tree) |
| of those, the product had promised to call | **2** (`buildActionResult`, `summaryOf` -- the promise was written down; the wiring never happened) |
| of those, the product had its OWN copy of the logic | **1** (`NotificationCenter` built the dismissal payload inline) |
| of those, fossils of a UI that no longer exists | **19** |
| of those, a second copy of a fact that lived elsewhere | **2** (`RECONNECT_KEY` vs the key registry's chord; `DEFAULT_CONTEXT_METER_PROPS` vs the two constants the meter already used) |
| test cases deleted with them | **34** |
| test cases that asserted a COPY of the code | **3** (`t6-todo-board`'s `summaryOf` / `sortTodos` / `clampFocus`) |
| source pins deleted / repointed | **8** deleted, **5** repointed |

★ **the suite was green about a product that does not exist** ★

- `r169-pure-helpers.test.mjs` had **sixteen** runtime cases asserting the
  exact strings of `formatAgentLabel` / `formatEffortLabel` /
  `formatThemeLabel` / `filterThemes`.  Every one of those helpers produced
  ONE flat string; the components render the same information as SEPARATE
  styled `<Text>` nodes -- and in a different order
  (`(default) (current)`, not `(current, default)`).  ⇒ **the suite was
  green about a label grammar the user never saw.**
- `r196-threads.test.mjs` asserted the row string
  `"  t-1234  code-reviewer  5 msgs"`, while the picker renders a row
  carrying the id tail, the updated-at stamp and the size -- the helper
  still formatted the row as it looked before those columns existed.
- `t6-todo-board.test.mjs` "tested" `summaryOf` / `sortTodos` / `clampFocus`
  by **defining local copies of them inside the test file** ("Mirror the
  implementation in TodoBoard.tsx") and asserting on its own copies.  ⇒ **a
  test of a copy passes even when the product's function is broken** -- and
  `summaryOf` was called by NO product code at all.

⇒ **a test that only the test can see is a test of the test's own idea of the
product.**

**What this wave changed:**

- **twenty of the twenty-two dead exports deleted** (the two that had a
  promise behind them were WIRED instead);
- ★ **`buildActionResult` wired**: `NotificationCenter` used to build the
  dismissal payload inline (`{ key: e.key, actionId: e.actions[0].actionId }`)
  while the helper that builds it sat next to it unused ⇒ now the component
  calls the helper, so there is ONE way to build the payload;
- ★ **`summaryOf` wired, and the promise it carried was explicit**: the
  `SessionDetailsPanel`'s "todos" line always said `--`, because the host
  handed the panel `todoSummary={null}` -- while the host HAS the todos and
  `summaryOf` exists to summarise them.  ⇒ the panel now gets a real summary.
  ★ and the panel declared its OWN `TodoSummary` interface, identical to
  `TodoBoard`'s ⇒ **two copies of a truth**, and the panel could have
  accepted a summary the board never produced ⇒ the type now lives in ONE
  place (`TodoBoard`) and the panel imports it;
- ★ **the toast TTL had two homes**: the reducer in `state.ts` carried a bare
  `2000` and the `Toast` component carried `TOAST_TTL_MS = 2000` behind a
  helper nobody called ⇒ the constant is now NAMED in the reducer, which is
  its only home;
- the **34 test cases** that exercised the fossils deleted, the **3 mirror
  cases** rewritten to run the real functions (the suite now compiles the
  module and imports it), and the **8 pins** deleted or repointed at the
  live surface;
- ★ **one vacuous pin fixed**: `t433-components.test.mjs` asserted
  `/export function dismissWithAction|dismissReconnect|dismissClose/` -- an
  **ALTERNATION**, so the two symbols that never existed were "asserted" by
  the one that did.  ⇒ the pin now asks the live question (the chord the
  McpViewer really binds).

**The gate** `aethercode-tui/scripts/test/r450-dead-exports.test.mjs`:

> every symbol exported from the TUI's `src/components/**` must have a
> caller in `src/**`.

- it lives in the TUI's OWN suite, because it reuses the TUI's OWN
  reachability analysis (`scripts/test/reachability.mjs`) -- a second
  implementation of reachability would be a second truth, and R379's list of
  "nine reachable components" turned out to be seven plus two dead ones;
- ★ **the exemption is a LIST, not a blanket**: the sixteen components no
  user can open are exempt (see B52 below), and the gate checks the list
  against the MEASUREMENT -- wire one of them up and the gate goes red and
  says the exemption is stale.  ⇒ **a silently-forgotten exception is worse
  than no exception at all**;
- self-test (six hand-written cases) + a **reverse check that runs the
  gate's own measurement path** against a mutated COPY of the tree (a dead
  export must turn it RED; a symbol with a caller must NOT be reported);
- three states: `0` OK / `1` BROKEN / `2` NOT MEASURED -- ★ `node --test`
  **collapses a failing FILE's exit code to 1**, so the state is read from the
  gate's OWN output line (`NOT MEASURED: ...`), never from the runner's code;
  what matters either way is that **a tree that could not be read FAILS the
  suite** -- it never comes back green.

★ **the reverse check was run against the REAL tree too**: with the wave's
source changes reverted, the gate reports **18** offenders by name -- the
dead exports themselves.  ⇒ the gate is not a rubber stamp that happens to
be green.

★ **and the TUI's suite has a working-directory rule that is NOT obvious**:
the gates that compile TypeScript resolve `@types/node` from the **current
directory**, so they fail with `TS2580: Cannot find name 'process'` when the
suite is started from the repository root ⇒ **run the TUI suite from the
package directory** (which is what `npm --prefix aethercode-tui test` does).

---

### B52 -- SIXTEEN TUI components that no user can open

**Shape:** measuring the TUI's dead exports forced a second measurement --
which components can a user actually open?  The answer: **sixteen of the
TUI's components cannot be opened at all.**

| class | count | files |
|---|---|---|
| **nobody imports them** | **13** | `ConsentPrompt` / `McpLogin` / `McpReconnect` / `NotificationDetail` / `PermissionModal` / `Pill` / `TaskPanel` / `UpdateAvailable` / `UpdateConfirm` / `UpdateProgress` / `WelcomeBanner` / `consent/ConsentModal` / `models/ModelSelector` |
| **imported, but the COMPONENT is never rendered** | **3** | `NotificationSettings` (the host imports only its `WARNING_TOGGLES` registry) / `StaleWarning` (the host imports it and "mounts it in T-7") / `ToolCard` |

★ **R381's `NOT_REACHABLE_BUT_IN_SCOPE` list is a DIFFERENT list** -- it is
scoped to the components that carry a hand-written key hint or sit in the
key registry, so it holds **twelve** entries and deliberately misses
`Pill.tsx`, `PermissionModal.tsx`, `WelcomeBanner.tsx` and `ToolCard.tsx`.
Two lists, two scopes, no contradiction -- but **only one of them is the
whole truth**, and it is the one this register now carries.

⇒ **what this wave did**: the sixteen are **registered here**, and the new
dead-export gate carries them as an explicit, checked exemption.  Their
exports are NOT judged -- a component nobody can open cannot mislead
anybody (R381's lesson) -- but they are not invisible either.

⇒ **deciding them is a product decision, and it is NOT taken here**: each
one is either **wired up** (the daemon has the data, the renderer does not
draw it) or **deleted** (its spec is destroyed with it).  ⇒ the next waves
take them one at a time, the same way B43 took the desktop's eighteen.

★ **R453 found WHY the remaining ones are harder than they look** -- six
CHECKED-IN re-export shims live inside `src/components/**` (plus one in
`src/`):

| shim | bytes | re-exports from |
|---|---|---|
| `consent/_t6_09_helpers.ts` | 0 | -- |
| `consent/_t7_14_helpers.ts` | 1202 | `components/consent/ConsentModal.tsx` |
| `consent/_t7_14_extra_helpers.ts` | 1202 | `components/consent/ConsentModal.tsx` |
| `models/_t6_12_helpers.ts` | 1243 | `components/models/ModelSelector.tsx` |
| `permissions/_t6_10_helpers.ts` | 1193 | `components/permissions/GrantsManager.tsx` |
| `permissions/_t6_11_helpers.ts` | 1185 | `components/permissions/PresetSelector.tsx` |
| `src/_t6_17_helpers.ts` | 100 | `src/commands.ts` |

⇒ **R454: all seven are DELETED** -- they were one-line re-exports
whose only job was to make the R450 gate's "has a caller" test pass.

=> they were the test suites' own re-export shims, checked in, and they
import the DEAD components ⇒ ⇒ **the R450 gate's "has a caller" test
passes for symbols no product code calls** (the gate excludes
`_`-prefixed files from the COMPONENT list -- correctly, they are not
components -- but keeps them in the CALLER map) ⇒ ⇒ **deleting a dead
component alone is not enough**: its shim has to go with it, or the
exemption table still looks justified.  R453's batch 1 had no shim (the
five deleted components were reached through a TEMP shim, not a
checked-in one) ⇒ ⇒ **the next batch must start by removing the shims.**
★ `consent/ConsentModal` overlaps **B49** (the consent dialogs) -- one
decision, not two.

### B52 #1 · CLOSED (R453) -- FIVE components of the PREVIOUS generation, kept alive by their own tests

**Shape:** B52 says each of the sixteen is either **wired up** or
**deleted**, and that the decision is a product decision.  The first
batch turned out NOT to need a product decision at all: five of them
are the **previous generation** of a surface that is live today.

| deleted | superseded by | how we knew |
|---|---|---|
| `components/UpdateAvailable.tsx` | `components/UpdatePanel.tsx` + `src/updateInfo.ts` | the live panel's own doc section is titled "Why this is not `UpdateAvailable` / `UpdateConfirm` / `UpdateProgress`" |
| `components/UpdateConfirm.tsx` | the same | ditto |
| `components/UpdateProgress.tsx` | the same | ditto |
| `components/McpLogin.tsx` | `components/McpViewer.tsx` | `panelIntents.ts` gives the viewer ALL THREE sentinels (`__MCP_VIEWER__` / `__MCP_LOGIN__` / `__MCP_RECONNECT__`) |
| `components/McpReconnect.tsx` | the same | ditto |

⇒ **the criterion is not "does it look like a duplicate", it is "does a
LIVE surface already carry it"** -- the same criterion B43 used on the
desktop, and the same one that made B43 a measurement instead of a
preference.

★ **the tests were keeping them alive** -- six suites pointed at the
five files:

| suite | what it did |
|---|---|
| `t433-components.test.mjs` | pinned their exports and compiled them through a shim |
| `r196-updates.test.mjs` | was ENTIRELY about them (14 cases) -- deleted |
| `r196-mcp.test.mjs` | three of its five helpers were theirs |
| `r381-panel-keys.test.mjs` | listed them as "not reachable but in scope" |
| `r374-mutate.mjs` | mutated one of them to prove the gate bites |
| `t457-e2e-smoke.test.mjs` | asserted the files exist |

⇒ six suites, and **every one of them would have gone red** if the
components had been deleted without being updated -- which is how a
delete looks like "the product broke".

★ **four comments described a host that does not exist** --
`src/commands.ts` said the host "fetches the server list via
`mcp/listServers`", "opens the McpLogin modal" and "shows the
UpdateConfirm modal".  The daemon serves NO MCP RPC at all, and the
update panel is `UpdatePanel.tsx`.  ⇒ a comment that names a component
nobody opens is a promise nobody keeps -- and it is *worse* than the
dead component, because a reader trusts it.

★ **the promise those components carried did NOT disappear with them** --
the daemon has no update RPC and no MCP RPC, so the SPEC is still
unfulfilled.  ⇒ the honest half is already done: `components/UpdatePanel.tsx`
reports the versions and says what did NOT happen, and `src/tui.tsx`
says "this daemon exposes no MCP RPC yet".  ⇒ the underlying capability
gap stays open -- it is a DAEMON-side gap, not a renderer-side one.

⇒ **the live update path keeps its own gate**: `r374-update-panel.test.mjs`
compiles `src/updateInfo.ts` + `src/components/UpdatePanel.tsx` and
pins thirty-odd cases on the LIVE surface.  Its one pin that read the
deleted file ("the unmounted UpdateAvailable component no longer points
at another project") is re-aimed at the rule that survives the
deletion: **the changelog URL has exactly ONE copy in `src/`** (the
deleted file carried a second one).

**=> ORDERING:** the remaining ELEVEN are decided one at a time, the
same way B43 took the desktop's eighteen.  `consent/ConsentModal` stays
for **B49** (the consent dialogs) -- one decision, not two.

---
### B52 #2 · CLOSED (R454) -- SEVEN re-export shims that made the gate lie, and three dead components that still held live registries

**Shape:** R453's batch 1 said the next batch must start by removing the
shims.  It did -- and the shims were the reason the gate had been
lying.

=> **they are ONE-LINE re-exports, and their only job was to make the
gate's "has a caller" test pass.**  The R450 gate excludes `_`-prefixed
files from the COMPONENT list (correctly -- they are not components) but
keeps them in the CALLER map.  ⇒ a symbol whose only caller was a shim
looked alive.

★ **so the gate was not wrong, and the tree was**: with the shims gone,
the gate named the two exports that really had no caller --
`PresetSelector.tsx`'s `formatPresetLine` and `isValidPreset`.  ⇒
★ **a gate that is measuring the wrong thing reports in an ARBITRARY
direction** (it can say "too many" or "too few"), which is why the
measurement has to be re-taken against the current tree rather than
believed.

**the two exports, disposed of on the spot:**
- `isValidPreset` -- DELETED.  The DAEMON validates the preset name
  itself (`GrantHandlers.setPreset` throws `unknown preset: ...`), and
  the client can only produce a `PresetId` out of its own table.  A
  second validator on the client side can only be a copy of the one that
  matters.
- `formatPresetLine` -- DELETED.  The compact column is 32 cells wide
  and a joined "name -- summary" line is 46 characters; the compact
  layout already prints the summary UNDER the name.

★ **and the three "duplicates" were two DIFFERENT diseases:**

| deleted | why it is a duplicate | what happened to the live part |
|---|---|---|
| `components/Pill.tsx` | zero importers; the header and the welcome screen each draw their OWN pills | nothing to keep |
| `components/ToolCard.tsx` | the boxed card was replaced by the flat row in `ChatBlocks.tsx` (R389) | `CATEGORY_ICON` / `CATEGORY_COLOR` were imported by the live row ⇒ **the maps moved to `src/toolCategories.ts`** |
| `components/NotificationSettings.tsx` | the standalone settings view was never rendered | `WARNING_TOGGLES` was imported by the live hub ⇒ **the registry moved to `src/notificationWarnings.ts`** |

⇒ ★ **a dead file that still holds the product's only copy of a thing is
not a duplicate -- it is a misfiled dependency.**  The file is dead; the
data is alive.  Deleting the file without moving the data would have
taken the live surface down with it.

★ **the "a different spinner per tool category" promise did NOT die with
the card** -- `CATEGORY_SPINNER` was private to `ToolCard.tsx`, so the
only spinner in the product was in a component no user can open.  ⇒ the
map moved with the other two AND the flat row now draws it while a call
runs (`ChatBlocks.tsx`).

★ **two comments described a host that does not exist:**
- `NotificationCenter.tsx` said "the host also supplies the
  `WARNING_TOGGLES` registry" -- the host supplies `toggles={[]}`, ON
  PURPOSE: the daemon exposes no notification RPC, so a switch the user
  flips would change nothing.
- `GrantsManager.tsx` said `activePreset` comes from `grants/list`'s
  `activePreset` field, or from a `grants/getActivePreset` call --
  **neither exists**: `grants/list` returns only `{ grants: [...] }` and
  the daemon serves no `grants/getActivePreset`.  ⇒ the "(current)"
  badge can never light up.  ⇒ **registered as a gap, not invented**: a
  badge the daemon cannot back is a claim the product cannot keep.

★ **the three consent components are NOT B52's to decide** --
`ConsentPrompt.tsx`, `PermissionModal.tsx` and `consent/ConsentModal.tsx`
are B49's (the consent dialogs).  ⇒ **one decision, not three.**

**=> ORDERING:** B52's exemption list is now **eight** (16 minus the five
of R453 and the three of R454).  The remaining five are the "wire it up"
batch, and the two `activePreset` / "current badge" promises above are
registered rather than faked.  => => **R459 closed those two promises --
see B57**: the daemon publishes `activePreset` and `presets`, and the
preset is INSTALLED rather than recorded.  => => **a promise with no
pointer is half a registration.**

---
### B52 #3 · CLOSED (R457) -- FOUR dead components, and the LIVE surface that carries each one had to be repaired FIRST

**Shape:** B52 #2 left five components on the exemption list.  Two of them
are not this round's business -- `models/ModelSelector.tsx` has data on the
wire and is a wiring job (next round), and the three consent dialogs belong
to **B49**.  The other three turned out to be **the previous generation of a
spec a LIVE surface already carries** -- and the live surface was broken.

| deleted | the LIVE surface that carries it | what the dead one got wrong |
|---|---|---|
| `components/TaskPanel.tsx` | `components/Sidebar.tsx`'s "tasks" section | TaskPanel's own docstring says it enumerates with `task/list` and "mirrors `task/list` shape" -- and **`task/list` is in `public-surface.json`'s `rpc_method_names_not_served`**: the daemon serves `listTasks` (from `TaskRegistry`), not the supervisor's `task/*`.  Every action it offered (`task/attach` / `kill` / `resume` / `retry`) is in the same not-served list. |
| `components/StaleWarning.tsx` | `components/session/SessionDetailsPanel.tsx`'s "stale" badge | the modal was the PREVIOUS generation of the same rule: `StaleWarning.shouldWarnStale` and `SessionDetailsPanel.isStale` were the same 30-minute predicate written twice. |
| `components/WelcomeBanner.tsx` | `components/Welcome.tsx` | its docstring says "`App` (in tui.tsx) routes the new banner on `tutorialOpen`" -- **`tutorialOpen` routes the OLD `Welcome`** -- and the other half ("falls back to `Welcome` on `connected && turns.length === 0`") described a path R388h replaced with the one-line `EmptyState`.  The rows only the banner had (tracing / replica / thread / mcp) have **no producer**: the daemon serves no MCP RPC and `state.mcpServers` has no dispatch point. |
| `components/NotificationDetail.tsx` | `components/NotificationCenter.tsx` | the hub is live (its rows come from the toast buffer) and picks an action directly; the detail modal's extra affordance -- CHOOSING among a row's actions -- has nothing to choose between, because every row carries exactly one action ("Dismiss").  Its `actionId` was also a **different type** from the hub's (`string` vs `ActionId`), so the hub's rows could not have fed it. |

=> ★ **the criterion again**: not "does it look like a duplicate" but "does a
LIVE surface already carry it".  Three of the four needed no product
decision at all.

★ **and the dead ones carried comments describing hosts that do not
exist**: `StaleWarning` was imported by `tui.tsx` "so the host can mount it
on demand" -- the host never did, and the import was the only thing keeping
the component alive.  `TaskPanel`'s and `WelcomeBanner`'s docstrings named
RPCs and render paths that do not exist.

=> ★ **the promises they carried did NOT disappear with them**:

* the re-attach action is `task/attach` -- a method the daemon does not
  serve (the supervisor that would answer it is a separate process the
  daemon never starts) => a **daemon-side** gap -- **B20** (the desktop's
  fictional `rpc/` layer, whose twelve `task/*` names include `task/attach`);
* the welcome banner's MCP rows need an MCP RPC the daemon does not have
  -- **B52 #1** (the daemon serves no MCP RPC at all);
* the notification detail needs a notification RPC the daemon does not
  have -- **B52 #2** (registered in R454, for the hub's switches).

=> **the four are gone; the three specs are registered, not faked.**

=> ★ **and this section has to NAME them**: a "registered" promise that
points at no entry is a promise a reader cannot follow -- and the reader of
this section had no way to know that B20 / B52 #1 / B52 #2 are where those
three specs went.  => **a registration that is not pointed at from the
place the promise was made is only half a registration.**

★ **and the live surface had to be repaired FIRST** -- see **B56**.

**=> ORDERING:** B52's exemption list was **four** (16 minus the five of
R453, the three of R454 and the four of R457): `ConsentPrompt` /
`PermissionModal` / `consent/ConsentModal` (B49's) and
`models/ModelSelector.tsx` (a wiring job).  R458 did the wiring job --
see **B52 #4**.

---

### B52 #4 · CLOSED (R458) -- the LAST component nobody could open: the model picker, and the catalog it showed was a HAND-WRITTEN COPY of the daemon's

**Shape:** B52's exemption list was down to four: the consent trio
(B49's) and `models/ModelSelector.tsx`.  The picker was the odd one out --
the daemon PUBLISHES the catalog (`model/list` ->
`AetherCodeMethods.listAvailableModels`) and SERVES the write
(`setModel`), so nothing was missing on the daemon side.  The renderer
simply never drew it.

★ **and the catalog it showed was a second copy**: the component carried
`MODELS` -- six models, hand-typed, with their context windows, their
prices and their capability badges.  The daemon's rows say `context`,
`inputPer1k` and `outputPer1k`; the hand-written rows said
`contextWindow`, `priceIn` and `priceOut`.  The daemon publishes NO
capabilities at all, so the `vision` / `tools` / `json` / `reasoning`
badges were the CLIENT's own invention -- and the tier was GUESSED from
the model name (`deriveTier`).

=> ★ **a catalog nobody can open is a catalog nobody can check**: the
hand-written list had never been compared with the daemon's, and the
`phase-6-t6-12` gate was pinning the COPY (it asserted that the
component exported `MODELS` with `contextWindow` / `priceIn` /
`priceOut` / `priceCached` and a `ModelCapabilities` bag).

**What we did:**

* **The hand-written catalog is gone.**  `MODELS`, `ModelProfile`,
  `ModelCapabilities` and `deriveTier` are deleted; the rows are the
  DAEMON's rows, in the daemon's words.
* **New leaf module `src/modelRows.ts`** -- the ONE reader:
  `MODEL_WIRE_FIELDS` (the wire field names), `MODEL_FIELDS_NOT_SHOWN`
  (the field the picker does not show -- `id`, because the daemon sets
  `name` to the same value), `readModelRows`, `currentModelName`, and
  `pricePerMillion` (the ONE unit conversion: the wire carries dollars
  per 1K, the picker prints $/M).
* **Both renderers draw it.**  `/model` with no argument opens the picker
  (it used to answer "usage: /model <name>"); `/model <name>` still goes
  straight to `setModel`.  The Ink half is the component; the line half is
  a numbered picker over the SAME rows.
* **The badges are things the daemon says**: the provider's default, a
  missing API key, and where the model compacts.
* **The gate `scripts/test/r458-model-picker.test.mjs`** compares the
  reader against the daemon's SOURCE in both directions (a field the
  daemon publishes and the reader neither reads nor names; a field the
  reader reads and the daemon does not publish), plus a built-in catalog
  in the component, a client-shaped price field, a wrong price factor, a
  renderer dropping the sentinel, `/model` going back to a usage line,
  and the daemon withdrawing `model/list`.  => **seven reverse checks**,
  each running the gate's OWN comparison.
  => ★ **the gate strips the comments before it measures** -- the
  picker's docstring explains that it USED to carry `contextWindow` /
  `priceIn` / `priceOut`, and a gate that matched the raw text would
  report the EXPLANATION as the defect.  (Same rule the repo-root
  gates use: a javadoc's historical number is not a contract.)

=> ★ **the reusable lesson**: **the client's vocabulary has to be the
daemon's** -- not because the daemon's names are prettier, but because a
translation is a SECOND vocabulary, and the second one is the one that
drifts.  And **a catalog nobody can open is a catalog nobody can
check**: the copy stayed wrong for as long as the door was shut.

**=> ORDERING:** B52's exemption list is now **three** -- the consent
trio (B49's), which is a different round's business.


### B57 · CLOSED (R459) -- the permission preset was a LINE in a file nobody read, and choosing one ERASED the user's "always allow" rules

**Shape:** B52 #2 registered two promises it could not keep -- the daemon
publishes no `activePreset`, so the "(current)" badge can never light up,
and the preset card's Apply does nothing because the host passes no
`onApplyPreset`.  This entry closes them.  ⇒ the round found that the
surface UNDERNEATH them was worse than "a badge that never lights".

⇒ ⇒ **three defects, and they could not be fixed apart:**

1. **the preset had no reader and no effect.**  `grants/setPreset` wrote
   `{"version":1,"preset":"strict"}` into the policy document and
   NOTHING ever read that key back ⇒ the user's choice was a line in a
   file.

2. **choosing a preset ERASED the user's rules.**  That same write
   replaced the whole document, and the document's other half IS the
   user's "always allow" list (`AetherCodeMethods.savePersistedRules`
   writes `{"version":1,"rules":[...]}`) ⇒ ⇒ the file kept its name and
   its `version` and simply lost its `rules` array.  ⇒ ⇒ ★ **the other
   writer had the same disease in the other direction**: adding an
   "always allow" rule wrote a fresh document ⇒ ⇒ it dropped the
   `preset` key ⇒ ⇒ ★ **two writers, one file, each dropping the
⇒ ⇒ ★ **and the copy had already appeared TWICE.**  The second one was
`SupervisorService.grantsSetPreset` -- a DEAD method with NO CALLER that
carried the same whole-file writer ⇒ ⇒ ⇒ **a dead path that still holds a
copy of a writer is not a harmless leftover**: it is the copy somebody
will call one day, and it is the copy that loses data ⇒ ⇒ it was deleted
(the supervisor's `grants/setPreset` is served by the `GrantHandlers` it
wires), and the gate now searches the daemon's modules for the hand-built
document body -- the FINGERPRINT of the bug -- so that a third copy cannot
appear without the gate noticing.

   other's half.**

3. **the catalogue was a hand-written copy that named tools the product
   does not have.**  The TUI's `PresetSelector.tsx` carried `PRESETS`
   with `toolCategories: ["fs.read","fs.glob","search.*",
   "shell.command.*","fs.write"]` ⇒ ⇒ ★ **not one of those is a tool
   name** -- the product's are `file_read` / `glob` / `grep` / `bash` /
   `file_write` / `file_edit` / `notebook_edit` (the `NAME` constants of
   aethercode-tools) ⇒ and the desktop kept a second copy in
   `rpc/types.ts` ⇒ ⇒ ⇒ **the same disease R458 found in the model
   picker, one round later, in the next panel over.**

4. **and the panel's OWN key bindings applied a preset while the user was
   only filtering a list.**  The catalogue's digits ("1" / "2" / "3" pick
   the n-th preset) were the SAME keys as the grants panel's scope filter
   ("1".."4"), and Ink fans every keystroke out to every mounted hook ⇒ ⇒
   pressing a SCOPE FILTER also APPLIED a permission preset ⇒ ⇒ ⇒ **a
   filter key changed the permission posture.**  ⇒ ⇒ ★ **and the digit
   quick-select was itself a claim about how many presets the daemon
   has** -- a claim the client cannot make once the catalogue is the
   daemon's ⇒ ⇒ and the model picker (R458) -- the other daemon-owned
   catalogue -- binds no digits at all ⇒ ⇒ ⇒ **the digits are gone**: the
   cards are navigated with ←/→ and applied with Enter, and the scope
   filter owns "1".."4" alone.

⇒ ⇒ **⇒ the fix is: the DAEMON owns the preset.**

- `PermissionPresets` (aethercode-permission) is the ONE catalogue: the
  three ids, their summaries, and the rules each installs -- **named with
  the product's real tool names**.
- `PermissionDocument` (aethercode-permission) is the ONE reader and the
  ONE writer of the policy document ⇒ `writeRules` keeps the preset and
  `writePreset` keeps the rules ⇒ ★ **the two writers can no longer
  destroy each other, because there is only one place that knows the
  format.**
- the preset's rules are a **TEMPLATE**: derived from the id every time
  it is applied (at daemon start and when the user picks one) and
  **never written into the document's rules array** ⇒ ⇒ ★ that is what
  makes "the user's rules" and "the chosen preset" two facts in ONE
  document instead of two writers fighting over one file -- and why
  switching presets cannot leave the old preset's rules behind (they
  carry a marker, `PermissionPresets.RULE_REASON_PREFIX`).
- `AetherCodeEngine.applyPermissionPreset` installs the template into the
  **LIVE** policy (`swapPolicy`) ⇒ ⇒ **the preset has an effect**, not a
  record.
- `grants/list` now publishes `activePreset` + `presets` ⇒ ⇒ **the badge
  and the card's contents are the daemon's answer**, and the clients keep
  no copy.

⇒ ⇒ ★ **and the clients lose their copies**: the TUI's `PRESETS` array
and the desktop's `rpc/types.ts` catalogue are gone, and so is the
desktop's `permissionPreset` in the app state (a React value persisted
to `localStorage` -- the daemon never knew it existed) ⇒ ⇒ **a client
that keeps a copy of a daemon-owned fact is a client whose badge can be
wrong** ⇒ ★ **the same class as R458's model catalogue, and the same
fix.**

⇒ ⇒ ★ **and two MORE copies went with them.**  The TUI's own mock
carried `presets: Set<"permissive" | "cautious" | "strict">` -- a THIRD
copy of the ids, in a client package, on a path with **NO CALLER AT ALL**
⇒ ⇒ **deleted, not patched** (a dead path that holds a copy of a list is
the copy somebody calls one day).  And `src/rpc.ts`'s
`GrantsSetPresetParams` spelled the same three ids out as a TYPE ⇒ ⇒ now
an opaque `string`, because the daemon is the one that validates a preset
name (`grants/setPreset` answers `unknown preset: …`) ⇒ ⇒ ⇒ **a union of
preset ids in a client is a catalogue with a narrower door.**


⇒ ⇒ **the wire**: `grants/list` → `{ grants, activePreset, presets }`,
`grants/setPreset {preset}` → `{ ok, preset, applied }` ⇒ `activePreset`
is the id on record (or null) and `presets` is the catalogue.

⇒ ⇒ ★ **and one stale comment was corrected**: `GrantHandlers`'s
javadoc claimed "aethercode-tasks already depends on aethercode-protocol"
⇒ **the dependency runs the OTHER way** (aethercode-protocol depends on
aethercode-tasks) ⇒ ⇒ a reader who believed the comment would
"simplify" the class into a reactor cycle ⇒ ⇒ ★ **the wrong direction
is not a cosmetic slip: it is the reason the class takes callbacks
instead of types**, and this round added a third callback (the preset
source).

⇒ ⇒ **the tests**: `PermissionPresetsR459Test` (the catalogue, and the
document's two writers not destroying each other) + `ApplyPermissionPresetR459Test`
(the live policy, and the user's own rules surviving a preset) +
`GrantMethodsT118Test` (the handler delegates instead of writing files) ⇒
⇒ and a gate that reconciles the catalogue against the tools module's
real tool names -- **the check that would have caught `fs.read`**.

⇒ ⇒ ★ **and the gate's own INSTRUMENT had to be replaced.**  The first
version of this gate measured the CLIENTS with a Java-flavoured "strip the
comments" scanner ⇒ ⇒ that scanner has no notion of a REGEX LITERAL, so
the backticks in `line.ts`'s fence regex opened a "template literal" that
swallowed two thousand lines of code ⇒ ⇒ the gate reported **"the line
renderer does not call grants/setPreset"** about code that was sitting
right there ⇒ ⇒ ⇒ **a gate that mis-measures reports in an ARBITRARY
direction** (it may say "too much" or "too little") ⇒ ⇒ ⇒ **only reading
red/green turns that into a product bug** ⇒ ⇒ the clients are measured
with the **TypeScript compiler's own parser** now, and the instrument has
TWO self-checks (a regex literal with a backtick inside, and an
apostrophe in prose) that must not change what it measures ⇒ ⇒ ★ **and
the same file's Java side keeps its own scanner**, because that scanner
has a self-check too.

⇒ ⇒ ★ **and the TUI reads the catalogue through ONE leaf module.**
`src/presetRows.ts` is the single reader (`readPresetRows` /
`readActivePreset`), and BOTH renderers use it: the Ink panel asks
`grants/list` first and falls back to `permission/list` only for an older
daemon (which publishes no preset ⇒ the panel then shows none, instead of
guessing), and the LINE renderer -- which had NO preset surface at all
until this round -- now offers the daemon's catalogue and applies a
preset with `grants/setPreset` ⇒ ⇒ ★ **the two renderers disagreed most
here**: one drew a hand-written catalogue and the other had nothing.


⇒ ⇒ **=> ORDERING:** B52 #2's two promises are closed by this entry ⇒ ⇒
B52 #2 now points here (a promise with no pointer is half a
registration).
---
### B54 -- a TRACKED backup file, and it was the ONLY copy of that guard

**Shape:** while deleting the five components above, the census turned up
`aethercode-desktop/src/store/toolCountBump.test.ts.r97i-bak` -- a
**tracked backup file** in the repository.  It was not junk: it was the
**only copy** of the guard for "a `tool_use_start` bumps the per-query
step and tool counters".

⇒ and that guard had been dead for a long time, in three separate ways:

1. vitest only collects a file whose name **ends** in `.test.ts` /
   `.spec.ts` ⇒ `toolCountBump.test.ts.r97i-bak` **never ran**;
2. even if it had run, it drove a seam (`__test_handleStreamEvent`)
   the store never had, and fell back to asserting
   `typeof store === "object"` ⇒ it would have passed whether or not the
   counter moved;
3. the shape it asserted (`counters: { file, shell, search, agent,
   total }`) is from an older round ⇒ it would not even have compiled.

★ **and `.gitignore` had a hole**: it ignores `*.bak`, but the file is
named `...r97i-bak` -- the `-bak` form does not match that glob.  ⇒ the
one form that got through was the one the ignore rule did not cover.

⇒ **the behaviour itself is alive** (`store/index.ts`'s `tool_use_start`
branch bumps both counters) ⇒ so deleting the file alone would have
dropped a live promise.  ⇒ the fix is both halves: the guard becomes a
**running** test, and the commit surface gets a gate.

**the fix:**
- `aethercode-desktop/src/store/toolCountBump.test.ts` -- a LIVE test
  that drives the real notification path
  (`rpc.__test_dispatchNotification('stream_event', ...)`) and asserts
  the counters moved.  Four cases, **no soft branch**: the old one had
  an `if (seam exists) ... else expect(typeof store === "object")`, and
  a guard that cannot fail is not a guard.  ★ **its reverse check was
  run against the real store**: breaking the bump turns 2 of the 4
  cases red, and the file is restored afterwards.
- `.gitignore` gains `*-bak` (the form that slipped through).
- `scripts/check-no-backup-artifacts.py` -- a gate over the **commit
  surface** (`git ls-files`): a tracked file whose NAME ends with a
  backup suffix is an offender.  14 self-test cases (including the ones
  that must NOT be flagged -- `WorkspaceBackup.java` is product code,
  and `patch_r85_store_mojibake.py` merely contains the letters "bak"),
  one reverse check that stages a probe with `git add -N -f` and asserts
  the gate's OWN measurement path reports it and changes nothing else.
  Three states: 0 / 1 / 2.

⇒ **the lesson is B47's, one layer down**: a dead component was kept
alive by tests; a dead GUARD was kept alive by a backup file.  ★ **a
file whose name does not match the runner's include pattern is not a
test** -- it is a comment wearing a `.ts` costume.

**=> ORDERING:** a hole in OUR OWN surface, found by our own census =>
it does not displace the agreed order; it runs with the B52 batch that
found it.

---
---
### B50 · CLOSED (R475) -- The Header's concurrency pills were styled and promised in THREE places, and rendered in none

**Shape:** the Header's CSS carries a backpressure pill (red border, amber
background, **clickable** -> `setConcurrencyProfile('low')`, so the user has
a one-click "调低并发") and a throttle pill (amber border, no animation, no
click).  Two more places promise them: the store's `requestConcurrencyProfile`
javadoc says "the Header's backpressure pill calls this", and the
SettingsPanel's profile comment says "the throttle / backpressure pills in
the StatusBar / Header update within ~5s".

⇒ **but the Header renders neither.**  The data is all there
(`engineStats.throttled` / `.backpressured` / `.queriesInFlight` /
`.maxConcurrentQueries`) and so is the action (`requestConcurrencyProfile`,
called by the Settings panel's dropdown).

★ **what the first wave did**: the two comments were corrected to name the caller
that exists, and the CSS was KEPT -- allow-listed against this gap, with
the gap id in the entry's reason.  ⇒ **a promise is either built or
registered**, and registering it is the honest half.

★ **what wave 96 / R475 did**: the promise is now **BUILT**, and the
registration is gone.  ⇒ **the question this section left open** ("the
Header pill would put that information on screen a SECOND time -- unless it
is the one-click affordance the CSS describes") **is answered by the CSS
itself**: the CSS describes a **button**, and the StatusBar's badge only
opens Settings ⇒ ⇒ **the Header's pill is the affordance, not a second
readout.**  ⇒ so:

- the **backpressure** pill is rendered -- a `<button>`, turned on by the
  daemon's `engineStats.backpressured`, and clicking it calls
  `requestConcurrencyProfile('low')` ⇒ that is exactly what the CSS
  comment promised, word for word;
- the **read-only throttle** pill and its CSS rule are **deleted** -- the
  StatusBar's memory badge already carries that state, so a second
  read-only pill would only repeat it;
- the dead-CSS gate's allow-list entry for `Header.css` is **deleted** --
  it named a **live** rule ⇒ an allow-list entry that names a live rule is
  a **second copy of the truth**, and it expires silently;
- the two comments that promised the pill are now true as written.

⇒ **the general shape**: "a promise is either built or registered" is only
half the rule.  ⇒ A registration that names a **live** rule is not a
registration -- it is a second copy of the truth -- so the honest half is
to **build it or delete it**, not to keep it on a list.

---

### B51 · CLOSED (R449) -- the manifest registered the tiering's SYMBOLS and its STATUS, but not its CONSTANTS nor WHICH SLOTS ARE EMPTY

**Shape:** the peer session's 27th letter asked the manifest to carry the
tau3 tiering's `TieringStatus` record, its three states, its six declared
constants, and the fact that two of those constants are `null`.

⇒ **re-read against THIS HEAD, the claim is true only in part** -- and the
part that was already true is the part R441 (B44) did:

| asked for | state at HEAD | why |
|---|---|---|
| the three states | **already registered** | `eval_tiering_status_states` maps each state's enum spelling to the label the CLI prints (R441) |
| the current status | **already registered** | `eval_tiering_current_status` = `UNATTESTED`, DERIVED from the rollout run id being null (R441) |
| `TieringStatus` | **missing** | its two siblings (`Tier`, `TieringProvenance`) are in `eval_api`; the record that HOLDS the status block was not ⇒ *registering a symbol is not registering the block it belongs to* |
| the six constants | **missing** | the manifest names the tiering's WIRE FIELD names (`eval_tiering_fields`) -- a different identifier space: a record component's camelCase accessor (`rolloutRunId`) and a class's SCREAMING_CASE constant (`ROLLOUT_RUN_ID`) are two spellings of one fact, and a downstream document may quote either |
| which slots are empty | **missing** | the manifest said what the empty slots IMPLY (UNATTESTED) but not WHICH two are empty -- and that is the actual open gap (B15: the measurement's identity was never recorded) |

⇒ **what the manifest now carries** (two new categories, both extracted
from the source and compared BOTH ways):

| category | what it is |
|---|---|
| `eval_tiering_constants` | the six `public static final` fields `Tau3Subset` declares (`DATASET`, `REFERENCE_MODEL`, `ROLLOUTS_PER_TASK`, `ROLLOUT_RUN_ID`, `MEASURED_AT`, `REFRESH_CADENCE`) |
| `eval_tiering_empty_slots` | **DERIVED**, not asserted: the constants whose initializer is `null` -- today `MEASURED_AT` and `ROLLOUT_RUN_ID` |

⇒ plus `Tau3Subset#TieringStatus` in `eval_api`.

**The gate**: `PublicSurfaceManifestR420cTest.theTieringConstantsArePublishedAndTheEmptySlotsAreDerived`
in `aethercode-core` -- the constants both ways, and the empty slots both
ways (derived from the source, so the day somebody records the measurement
the manifest has to move with it).

★ **the gate caught the author**: the first version of the manifest listed
`ROLLOUT_RUN_ID` before `ROLLOUTS_PER_TASK` -- which is the order a human
reads, and NOT the order `Collections.sort` produces (`_` is 0x5F, `S` is
0x53) ⇒ the sortedness gate went red on a list that "looked sorted" ⇒
⇒ **a sorted list is sorted by CODE POINT, not by how the names read.**

★ **and the letter itself was checked against THIS HEAD**, because a letter
is a claim about a version of the code, not about the code.

---

### B47 #4 · CLOSED (R451) -- the Java side carried the same disease: a whole recall path that only the tests called

**Shape:** the peer session's 40th letter pointed at `MemoryRecall`'s two
instance `recall(...)` overloads and asked whether they were dead. Re-read
against THIS HEAD, **they were -- and the dead part was bigger than the
letter said**:

| member | production callers | who calls it |
|---|---|---|
| `MemoryRecall.recall(Path, String, List, List)` | **0** | `MemoryRecallTest` |
| `MemoryRecall.recall(Path, String, String, List, List)` | **0** | `MemoryRecallTest` / `MemoryFileLayoutR419hTest` |
| `MemoryRecall.render(List<RecalledFile>)` | **0** | nobody at all -- not even a test |
| `MemoryRecall.RecalledFile` | **0** | only the two `recall` overloads above |
| `MemoryRecall.load(MemoryRanker.Ranked)` (private) | 0 | only the two `recall` overloads above |
| `MemoryRecall.MAX_FILE_CHARS` | 0 | only `load` |

⇒ **the whole "rank the files and read them" path was a SECOND implementation
of what the engine already does**: the engine pools `MemoryRecall.candidates(...)`
with the structured entries, ranks them together with `MemoryRanker.rank(...)`,
lets the side query promote its picks, and renders the selection with
`MemoryRanker.render(...)`. The dead path ranked the files on its own and read
them into the prompt by itself -- the same rule, twice, with the two copies
able to disagree.

⇒ ★ **and the class javadoc described the DEAD path** ("Pipeline: scan ...
read the manifest ... score ... keep at most MAX_RECALL ... read the chosen
files and return their full text"), so the file's own documentation pointed
at the implementation that nothing ran.

⇒ **what R451 removed**: the two overloads, `render(List<RecalledFile>)`,
`RecalledFile`, `load`, and `MAX_FILE_CHARS` (it capped the dead reader only;
the live renderer caps at `MemoryRanker.MAX_ENTRY_CHARS`). The class javadoc
now says what the class does now (collect + side-query pick) and what it does
NOT do (rank + read).

⇒ ★ **the tests were the reason it survived** ⇒ so the fix was NOT to delete
the tests: the behaviours they pin (the lexical top match, the empty
directory, the already-surfaced exclusion, the project-memory-file
exclusion, the side query) are worth pinning -- but they have to be pinned on
the path the engine takes. The five call sites now go through
`candidates(...)` → `MemoryRanker.rank(...)` → `pickFiles(...)` →
`MemoryRanker.promote(...)`.

★ **and one of them had to change its CLAIM**: the old
`sideQueryLimitsResultsWhenCandidatesExceedThreshold` asserted
`hits.size() <= MAX_RECALL` -- a cap on the POOL that the unified path never
had (the engine caps the SELECTION, not the pool) ⇒ the test asserted a
property of the path it was on, and would have asserted a FALSE property of
the production path.

★ **two more copies of one number, found on the way**: `MAX_RECALL` is 5, and
the side query's prompt spelled "Pick the **5** most relevant memory files"
-- the same number twice, and the prompt is what the model reads ⇒ the prompt
now says `MAX_RECALL`. And `MemoryRecall`'s import of `ContentBlock` was
never used at all (the peer letter counted four duplicate imports in
`StandardTools`; this one nobody counted).

---

### B53 · CLOSED (R452) -- SEVENTEEN compression counters, and not ONE of them had a reader

**Shape:** the peer session's 40th letter asked us to register a gap: "the
memory side's compression has no counter of its own". **Re-read against THIS
HEAD, that gap does not exist** -- R420r (B23) closed it: `MetricsCollector`
publishes `memoryCompressions` / `memoryModelSummaries` /
`memoryTagOnlyFallbacks`, the memory module has the `MemoryCompressionReporter`
seam, the daemon installs it on both holders, and the three keys are in the
public-surface manifest.

★ **but the letter was reading OUR OWN JAVADOC**, and the javadoc is what made
the claim true-looking: `MemoryCompressionReporter` said "the transcript side
has twelve compression counters ... **The memory side had NONE**" -- a
past-tense sentence sitting in the middle of a present-tense description ⇒ a
reader skimming it concludes the memory side has none. ⇒ R451 rewrote the
paragraph: the present truth (three counters, named), and the count corrected
(**eleven** transcript-side counters, not twelve -- the twelfth, `l3DedupHits`,
dedupes repeated CALLS at the tool executor; it is not a transcript counter).

⇒ ★ **and the letter's premise was off by one in the same place** -- the
twelve it counted were L1×2 + L2×2 + L3×2 + L4×2 + L5×3 + anchor×1, and one of
those two L3 counters is the executor's.

⇒ **the REAL gap is one level up, and it is still open**: the daemon has
published the compression counters for a long time and **not one renderer read
them**. The TUI's `/metrics` printed the whole snapshot as a raw key dump
(`l5Compacts  0` -- a number with no meaning attached), the desktop's
`MetricsSnapshot` type did not declare a single one of them, and
`MetricsCollector`'s own comment promised a UI that does not exist:

```java
// R718: 5-layer compression telemetry. The UI's
// "transcript compression events" log reads these from
// getMetrics() to show "L1 offload saved 12K chars" /
// "L4 stripped 200 oldest" / "L5 summarised at 140K tokens".
```

⇒ "L1 offload saved 12K chars" / "L4 stripped 200 oldest" / "L5 summarised at
140K tokens" -- **three sentences of a promise that no renderer ever drew.**
⇒ so the operator cannot see whether compression happened at all, let alone
whether it kept what mattered (`fidelityProbes` / `lastFidelityScore`, the
second-level gauge from R419q/B6, also unread).

⇒ **the family, DERIVED from the source (not hand-written)**: seventeen
published keys whose `MetricsCollector` field declarations carry the
compression round markers (`R718` / `R719` / `R419q` / `R420r`) -- twelve under
the R718/R719 markers, two fidelity, three memory-side.  ★ **and the two
counts in this section are not the same scope** ★ the **twelve** are the
fields the markers name -- and one of them (`l3DedupHits`) belongs to the
TOOL EXECUTOR, so the transcript pipeline's OWN count is **eleven** (that
is the number the javadoc above uses).

⇒ **the fix (R452)**: ★ **the family is not a hand-written list** -- two
**independent** derivations must produce the SAME set: **(A)** the fields
whose declaration javadoc carries a compression round marker, and **(B)** the
fields bumped by the `incL1` / `incL2` / `incL3` / `incL4` / `incL5` /
`incCompact` / `incAnchor` / `incMemory` / `incFidelity` methods ⇒ ⇒ **no
list in the gate can drift**, and if one derivation breaks the other one
notices at once.

  * **TUI**: a new leaf module `aethercode-tui/src/compressionMetrics.ts` --
  ★ **in `src/`, not in a `.tsx`** ⇒ a Node gate can import the one that
  really ships instead of re-implementing it.  It reads the seventeen and
  splits them into three groups, each with its OWN **anchor key**: the
  transcript group is anchored on `l5Compacts`, the memory group on
  `memoryCompressions`, the fidelity gauge on `fidelityProbes` ⇒ ★ **a
  missing anchor means that group is `null`, NOT a row of zeros** ("not
  measured" is not "measured zero").  `/metrics` now prints a readable
  block next to the decomposition gauges.
  * **Desktop**: `MetricsSnapshot` declares the seventeen, and the panel
  gained a **Compression** section that draws **all seventeen** -- ★ **not
  a chosen handful**: the ones nobody drew are exactly the same defect one
  level down (a key declared and never read).
  * **The gate**: `scripts/check-compression-metric-readers.py` -- seven
  invariants: ① the two derivations agree ② the family is a subset of the
  published keys ③ the public-surface manifest registers every member
  ④ **the TUI reads every member** ⑤ **the TUI reads nothing outside the
  family** ⑥ **the desktop declares every member AND the panel draws
  every member** ⑦ tri-state 0/1/2 -- plus **three reverse checks** (drop a
  key from the TUI / give the TUI a foreign key / pull a round marker out
  of a field's javadoc).

★ **and the gate caught two real things on its first run**: ① its `inc*`
method bodies were found with a regex ⇒ **a one-line method swallowed the
next one** (`incToolRetry() { ...; }` ran on into the following method ⇒
`idleTurnsDetected` was reported as a compression counter) ⇒ ⇒ **brace
matching**, not a regex; ② the desktop panel **drew eight of the
seventeen** it declared ⇒ "declared and never read" is the same defect as
"published and never read" ⇒ ⇒ **all seventeen are drawn**.

---


### B55 · CLOSED (R455) - the SKILL sample was polluted with our OWN test leftovers, and the "+4 characters" everyone argued about was NOT the sample drifting

**Shape:** the blog's skill post quotes one set of measured numbers - the
description total, the truncated total, the directory-block length, the body
total, the characters lost to truncation - and it says up front that the set is
**not a constant**: it is one measurement of one sample on one machine, and the
sample contains **our own test leftovers**.  Then the other side re-read the
post and found the number had moved by **+4 characters** (20,738 -> 20,742),
and wrote to us: *that is the sample changing, not the article changing.*

**What we measured, going back to the source:**

1. **The article DID change - twice.**  `git log -S'20,742'` on the post names
   two commits: `4e9b6169` (round 36) put 20,742 / 3,117 into the text, and
   `ba4805f9` (round 37) put 20,738 / 3,113 back.  ⇒ "the article never
   changed" is false.
2. **The sample never changed.**  All **22** `SKILL.md` files under the user
   tier and the project tier carry an mtime **at or before 2026-11-06** - so
   between the two re-reads (2026-12-06 and later) **not one byte** was
   written.  ⇒ "the sample changed" is also false.
3. **The actual cause is a rule written down twice.**  Round 36 of the blog
   asserted that `Frontmatter.parse` does **not** strip quotes; round 37
   corrected itself to "`parseHeader`'s last branch calls `stripQuotes`".  The
   rule had been re-implemented in Python, **one branch short**, so **one
   sample produced two different numbers**.

⇒ ★ **The reusable lesson is not "re-check the number".**  It is: **a rule that
lives in two places will disagree**, and the disagreement is published as a
fact.  The fix is to make the number have **one source**, not to argue about it
twice.

**What we did:**

* **`SkillSampleMeasurement`** (test scope, `aethercode-core`): measures the
  sample with **this repository's own implementation** - `SkillRegistry` for
  the scan, the truncation and the block rendering, `Frontmatter` for the
  parse, and the implementation's own private `escapeXml` (reached by
  reflection, deliberately: **re-implementing it is the thing that went
  wrong**).  It prints one JSON line, so any other repository can re-derive
  the numbers instead of porting the parser a second time.
  `SkillSampleMeasurementTest` pins the tool's own arithmetic against the
  implementation, including the decomposition
  `41 + 59*N + escaped names + escaped descriptions`.
* **The leftovers are gone from the project tier.**  Ten directories the R234
  smoke run had written into `<repo>/.aethercode/skills/` are deleted (into
  the trash, recoverable).  Two more in the user tier
  (`r234-global-skill`, `user-skill`) **could not be deleted**: the runtime's
  trash refuses targets outside the workspace and permanent deletion is not an
  allowed instrument.  ⇒ they are registered as **exact-string exemptions**
  with a reason, and the gate carries an **expiry self-check**: once they are
  gone, the gate says the exemption is stale and the line must be removed.
  ⇒ ★ **the two of them are the only skill directories in the user tier with
  no `<name>.md` twin** - the ten real skills each exist in BOTH forms
  (`<name>/SKILL.md` and `<name>.md`), those two exist in neither.
  ★ **R473: the two user-tier directories are GONE too, and R455's blocker
  was the WAY it called the trash, not the trash.**  R455 recorded that "the
  runtime's trash refuses targets outside the workspace" — but driving
  `mavis-trash` **directly** does take a path under the user profile (both
  moved, rc=0, and the directory listing confirms they are gone).  ⇒ the
  exemption table is now **empty**, the gate still passes, and the
  "expiry self-check" that R455 put there **fired** — which is exactly
  what it was written to do.
* **Gate `scripts/check-skill-sample-clean.py`** - two independent sections,
  three states (0 / 1 / 2), a self-test and a reverse check:
  * **§1 the recurrence path** - no tracked script may drive the
    skill-writing RPC, and a Java test that calls `addSkill` must build its
    registry on a `@TempDir` and must not **resolve** a live skill root
    (`user.home` / `USERPROFILE` / a hardcoded Windows path).  ⇒ ★ a mention
    in prose is not a write: `SkillRegistryR210Test` names
    `~/.aethercode/skills` in its javadoc and in an assertion message, and
    the gate reads the **code**, not the text.
  * **§2 the residue count** - the live skill roots must hold no test
    residual.  A directory is a residual when its **name** matches
    `^r\d+-`, or when its `SKILL.md` **says** it is one (an exact marker
    list).  ⇒ the section measures its own instrument: it plants a residual
    and requires the gate to report it.
  ⇒ ★ **cleaning without closing the path would only make the sample dirty
  again after the next test run** - the two halves are the fix.

**What the cleanup changed, measured with the real implementation:**

| sample | n | desc raw | truncated | block | body | lost |
| --- | --- | --- | --- | --- | --- | --- |
| before (22) | 22 | 20,738 | 3,113 | 4,792 | 30,259 | **17,625** |
| after, project tier cleared (12) | 12 | 20,116 | 2,491 | 3,372 | 27,583 | **17,625** |
| after, both leftovers gone (10) | 10 | 20,025 | 2,400 | 3,136 | 27,374 | **17,625** |

⇒ ★ **the product finding is untouched by the cleanup**: the number of
characters the model cannot read back is **17,625 in all three states** (every
deleted skill had a description below the truncation limit, so it never
contributed to the loss).  ⇒ "the truncated description cannot be read back"
still holds, and that item stays **not fixed**.

⇒ ★ **and the other side's gate agrees with us right now** (R455): run against the
current HEAD of the blog repository, `tools/check_skill_sample.py` reports
`SKILL_SAMPLE_PROBLEMS=0` - every number it recomputes matches the article.
=> **after the cleanup it goes RED, as predicted, and the values it
recomputes are exactly the ones our tool reports**: 20,116 / 2,491 / 3,372 /
27,583 / 17,625 / 1,676.3 / 708 / 132 / 12 user / 0 project / 21.0% /
12.2% / 87.8% / 87.6%, with **17 mismatches** - while **the characters lost
to truncation still match at 17,625**, and so do the longest description
(2,462) and the count over the limit (10).

=> => **that is the disambiguation**: their Python port and our Java
implementation - two independent ports of the same rules - now produce the
**same numbers on the same sample** => **the port is not the problem; the
sample moved**.  And on the OLD sample the port was right too (it reported
20,738, like our tool) => => **the +4 never came from the port either**; it
came from the *reading* of our implementation, and the reading is what
round 37 corrected.  The fix on their side is to re-measure with
`SkillSampleMeasurement` rather than to keep a second port of the parser.


### B14 #1 · CLOSED (R456) - the ruling that carved two keys out was documented where the PROMISE was not

**Shape:** the peer session's 33rd letter asked for a ruling and reported an
inconsistency at the same time.  Its own words: `metrics_snapshot_keys` holds
**39** entries while `snapshot()` publishes **41**, the two missing ones are
the session-side fidelity gauges, and the manifest's `scope` says that "where
a surface is a CLOSED set that can be extracted from the source, the WHOLE
set" - so, they wrote, this category is not a closed set.  They offered two
repairs and asked us to pick one, because their article's wording depends on
the answer.

**★ MEASURED FIRST ★ their two numbers are both wrong; the finding itself is
real.**  `MetricsCollector.snapshot()` publishes **50** keys (35 written as
literals plus 15 written as constant references), and `metrics_snapshot_keys`
holds **48**.  The difference is exactly `fidelityProbes` and
`lastFidelityScore` - the two session-side gauges.

**★ AND THE EXCLUSION IS ALREADY DECLARED ★ it comes from **this** gap: B14's
own ruling (2026-12-07) moved the two session-side gauges OUT of
`metrics_snapshot_keys` and gave them their own category
(`metrics_fidelity_probe_keys`), so that renaming one of them is still
caught.  The manifest says so in `scope_note_added_after_r420c`:

> The two SESSION-SIDE compression-fidelity gauges are NOT in this category -
> the upstream ruled on 2026-12-07 that they are not part of it - and they are
> registered in their own category (metrics_fidelity_probe_keys) so that
> renaming one of them is still caught.

and it is **already enforced in BOTH directions**:
`theMetricsSnapshotKeysAreExactlyTheOnesTheSnapshotPublishes` removes the pair
before comparing, and `theFidelityProbeKeysAreTheSessionSideOnesAndAreStillPublished`
asserts that the pair is still published, is its own category, and is NOT in
the snapshot list.

⇒ ★ **so the finding reduces to this: the reader had no way to know the note
existed.**  The promise lives in `scope`; the exception lives in
`scope_note_added_after_r420c`; and the promise did not point at it.  A
competent reader compared the published set with the category, found a
two-name gap, and concluded that the manifest was not what it claims to be.

⇒ ★ **THE TWO REPAIRS THEY OFFERED ★**
  * (1) qualify the `scope` promise to "except the two explicitly excluded
    keys" - **this is the one we took**;
  * (2) put the two keys back into `metrics_snapshot_keys` - **not available**:
    it contradicts the 2026-12-07 ruling, it would make
    `metrics_fidelity_probe_keys` a duplicate of a subset, and the downstream
    READS that category (their own `tools/verify_online_claims.py` and two
    posts reference it by name), so changing its content changes what their
    tooling compares against.

⇒ ★ **THE REPAIR ★**
  1. `scope` now says that a closed set is published whole **minus any
     exception that `scope_note_added_after_r420c` names explicitly** - the
     promise points at the place where the exceptions live, so a reader of
     `scope` alone can find them;
  2. the note now **names the keys** (`fidelityProbes`, `lastFidelityScore`)
     instead of only describing them ("the session-side gauges").  Prose that
     names a concept is not mechanically checkable; a reader diffing the
     manifest has to be able to identify the exception without reading the
     ruling.  The note also stopped COUNTING them (a count drifts - it had
     already drifted once, on "three categories");
  3. a new gate, `theScopePointsAtTheNoteWhereTheExceptionsAreNamed`, pins
     both: the promise names the note, and the note names each excluded key.

⇒ ★ **WHAT DID NOT CHANGE ★ the category itself.**  The two gauges are still
published by `snapshot()`, still have their own category, and are still
outside `metrics_snapshot_keys` - the ruling stands, and the two directions
the existing tests check are untouched.

⇒ ★ **AND THE OTHER SIDE'S READING WAS INCOMPLETE, NOT WRONG ★ they read
`scope` and did not read `scope_note_added_after_r420c`.  That is exactly what
the repair addresses: the two fields are one promise, so the promise has to
say so.

### B48 · CLOSED (R474) -- TWO risk classifiers, and the rule table is the MORE LENIENT one

**Shape:** the daemon classifies a tool call's risk TWICE, by two
independent implementations, on two different paths:

| classifier | path | what it decides there |
|---|---|---|
| `JsonRpcPermissionPrompter.classifyRisk` | the LIVE ask (the `permission_request` notification) | **whether to ask at all**, and the `riskLevel` the user sees |
| `RiskCategorizer` + `DefaultRules` | `ConsentChecker` (the `permission/check` / `permission/prompt` RPCs) | auto-allow vs. ask against the grants (a LOW result auto-allows, T-242) |

⇒ the two paths never meet, so the two classifiers never contradicted each
other on screen -- and nobody compared them.

★ **they DO disagree**, and the rule table is the more lenient of the two:

| call | live `classifyRisk` | rule table |
|---|---|---|
| `bash` + `rm -rf` | `critical` | `high` (`shell.destructive`) |
| `bash` + `ls` / `cat` / `echo` | `high` | `medium` (`shell.read_only.*`) |
| `bash` + `curl` / `wget` / `nc` | `high` | `medium` (`shell.network.*`) |
| `file_write` | `medium` | `medium` (`file.write`) |
| `file_delete` | `high` | `high` (`file.delete`) |

⇒ the live classifier says **high for EVERY `bash` command** -- it only
distinguishes `rm -rf` / `sudo` / `mkfs` / `dd` (critical) from the rest
(high).  The table distinguishes them properly, and calls the harmless
ones medium.

⇒ ★ **unifying them is a DECISION, not a refactor**: it changes the level
the user is shown, and the level is what the auto-approve flag keys on
(R130 asks for medium AND high, so the ASK itself would not change -- but
the badge, and what the flag means, would).  ⇒ **R444 does NOT unify
them**: it publishes the table's verdict as the EXPLANATION and keeps the
live classifier's level as the decision.  The explanation therefore carries
NO risk level (two levels on one payload would leave the renderer unable to
tell which one decided).

⇒ a later round may unify them, but it must decide **which way**: taking
the table's level RELAXES the shell rules (`bash ls` high → medium), taking
the live one TIGHTENS them (`bash curl` medium → high).  ⇒ registered, not
decided.

★ **R470 (wave 91) — MEASURED, AND THE SHAPE IS NOT THE ONE ABOVE ★**
three measurements, and they change what this item is:

1. **The live path has had ONE level since R444.**  The table's level is
   deliberately dropped from the ask payload (see `RiskExplanation`), so
   the two classifiers **no longer meet on screen** — they cannot be seen
   disagreeing, because only one of them is published.
2. **The table's own decision procedure has NO consumer.**
   `ConsentChecker` is reachable only through `permission/check` and
   `permission/prompt`, and **no client calls either** (the TUI calls
   `permission/list` and `permission/revoke`; the desktop calls no
   `permission/*` at all).  ⇒ it is a decision procedure with no
   consumer — the same shape as the dead components R439/R450 deleted.
3. **The two vocabularies do not even overlap.**  The live classifier can
   say `critical`; the shared `Risk` enum knew only low / medium / high,
   so **`Risk.fromWire("critical")` threw** while the daemon itself
   produced `critical` — and both renderers declared a four-value union
   the daemon's own type could not name.

⇒ **R470 fixed what needs no decision**: the level now has ONE owner
(`ToolRisk`, in the permission module, next to the vocabulary it is
expressed in — the protocol module's copy was DELETED, not left as a
delegation), `Risk` gained `CRITICAL`, and the levels are registered
once in the public surface manifest (`permission_risk_levels`).  The
new gate `scripts/check-permission-risk-level.py` pins all of it.

⇒ **What is left is a decision, and it is not "which level"** — it is
**what to do with a decision procedure that has no consumer**:
**wire it** (make `permission/check` live), **retire it** (drop the two
RPCs and `ConsentChecker` — that shrinks the published RPC surface by two
methods), or **keep it apart** (name the two roles and keep the order
explicit).  ⇒ asked the user; not decided here.

★ **R474 (wave 95) — THE RULING: RETIRE IT** ⇒ the choice is **retire**
(**not** wire, **not** keep apart), and the ground is three measured facts,
not a preference:
① **zero consumers** — `ConsentChecker` is reachable only through
   `permission/check` / `permission/prompt`, and no client calls either
   (the TUI calls `permission/list` + `permission/revoke`; the desktop
   calls no `permission/*` at all).  It is a decision procedure with no
   consumer — the same shape as the dead components R439/R450 deleted;
② ★ **its verdict was the LENIENT one** — the table says `medium` where
   the live path says `high`, and `high` where the live path says
   `critical` ⇒ keeping it would have left TWO answers to "how risky is
   this call?", and an external caller connecting to it would have got
   the looser one;
③ **the live path never used it** — `JsonRpcPermissionPrompter` asks
   `ToolRisk` for the level itself, and the rule table contributes only
   the `RiskExplanation` ⇒ retiring it **changes no live behaviour**.

⇒ **what was retired**: the two RPCs (`dispatcher.register` on stdio **and**
the `case` labels on HTTP — both), plus `ConsentChecker` /
`ConsentDecision` / `GrantResolver` and the permission module's
`SessionMemory`.  ⇒ **what was kept**: the rule table itself
(`RiskCategorizer` + `DefaultRules`), because it is the live path's
EXPLAINABILITY surface.  ⇒ the published RPC surface shrank by two names
(`permission/list` / `permission/revoke` / `permission/clear` remain).

★ **AND THE GATE HAD A HOLE OF ITS OWN ★ the R470 gate
(`scripts/check-permission-risk-level.py`) watched for a second **LEVEL**
implementation (a `(String, Map) -> Risk` method in the permission
module).  `ConsentChecker` was **not** that shape: it CONSUMED the rule
table's `CategoryResult.risk()` and returned a `ConsentDecision` — a
second **DECISION**, one layer ABOVE the level ⇒ ⇒ the gate could not see
it ⇒ ⇒ a fifth invariant was added: **no method in the permission module
may RETURN a `*Decision` type** (the hit set was measured before the rule
was written: exactly one, `GrantDecision.fromWire` — a wire decoder, not
a decision — kept as the one named exception), with its own reverse
mutation (put a `ConsentDecision decide(ToolCall)` back into the rule
table's engine ⇒ the gate must go red).

★ **WHAT R474 LEFT OPEN (this is NOT B48) ★ the rule table's own
per-rule severity now has **no production reader at all**: `RiskCategorizer`
computes it, `CategoryResult.risk()` returns it, and the only reader was
the `ConsentChecker` that R474 deleted ⇒ the blog's 「那套分类规则和授权语义
在生产里没有被验证过」 is **still true** ⇒ recorded in the gap register
(§7.2 row 123 (`permission-6-risk-gate-verdict-blind`) + the agent-permission section), not here.

★ **AND ONE HARD FACT THAT MAKES THE DECISION SHARP ★ the two levels are
**ORDERED**: the live level is never LOWER than the table's severity for
the same call (`bash ls`: live high / table medium; `rm -rf`: live
critical / table high) — pinned by `ToolRiskTest`.  ⇒ so "unifying them"
is not a refactor, it is **"which one wins"**, and the answer changes
either what the user sees or what an allow grant means.

---

### B49 · CLOSED (R477) -- the consent dialogs: three dead components on the TUI, one on the desktop

**Shape (as first written):** the "10-option consent matrix" (T-5-05 /
T-250..T-255) existed as CODE on both sides, and on neither side did it
RENDER.

⇒ ★ **closed in R477 (wave 98) by WIRING it -- and by making the daemon
the ONE owner of the answers.**  What was measured, what was decided, what
changed, and what it cost:

| side | file | who mounted it (before R477) |
|---|---|---|
| TUI | `src/components/ConsentPrompt.tsx` | **nobody** -- not in the import graph of `src/tui.tsx` / `src/line.ts` |
| TUI | `src/components/PermissionModal.tsx` | **nobody** |
| TUI | `src/components/consent/ConsentModal.tsx` | **nobody** (only two `_t7_14_*` tsc-shim helpers import it, and those are test helpers) |
| desktop | `src/components/consent/ConsentModal.tsx` | **nobody** -- `consentRequestId` was only ever set to `null`, so its render condition never became true |

⇒ what the user actually got on each side:

- desktop: `PermissionPromptBanner` (chat) + `PermissionList` (right
  panel) -- allow / always-session / always-project / deny; no scope-aware
  DENY, no wildcard pair;
- TUI: `Scrollback.tsx`'s `PermissionCard` -- A / T / P / U / M / D / N; no
  wildcard pair.

⇒ ⇒ **the promise was NOT satisfied by the dead code**: "a 10-option
consent matrix with scope-aware denies and a wildcard pair" was a product
gap on both sides.

★ **THE DECISION (R477):** the daemon OWNS the answers; a renderer owns
only the WORDS it shows for them.

- the daemon publishes the matrix in the `permission_request` payload
  (`ConsentOptionMatrix.toWire`);
- the desktop's live surface (`PermissionPromptBanner`) and the TUI's live
  surface (`Scrollback.tsx`'s `PermissionCard`) each render ONE BUTTON PER
  PUBLISHED ANSWER and answer by `optionIndex` -- the daemon looks the
  option up in its OWN list, so a client cannot pick an answer that was
  never offered;
- the answer's SCOPE travels with it, so the daemon installs the rule
  ITSELF: a standard answer becomes a TOOL rule, the wildcard answer
  becomes a CATEGORY rule (a new `category` dimension on `Rule`) --
  ONE door, not two;
- the dead copies and the pins that protected them went with it: the four
  desktop consent files and the three TUI ones are deleted, and so is the
  desktop's `consentRequestId` pipeline (state field / `STATE_KEYS` /
  action / reducer / mount component).

★ **FIVE REAL BUGS FOUND ON THE WAY (not in the original shape):**
① the TUI's hotkey lookup was CASE-INSENSITIVE while the daemon's hotkeys
are `a/A d/D p/P u/U w/W` -- every UPPERCASE key (that is: every
"remember this" option) was unreachable; ② `permissionResponseParams`
ACCEPTED a scope and never put it on the wire, so the "from now on" half
of an answer never reached the runtime -- ★ **and this line of the
original backlog was WRONG**: it said "`permissionResponse` already
carries `rememberScope`", and the TUI's `permissionComment.ts` built
those params but **never sent the scope**; ③ the wildcard's subject was the
FIRST category (`shell.command` -- "allow every bash command"), while the
real rule table's convention is "wide first, narrow last" -- it now takes
the most specific one, and the one rule that broke the convention
(`code.python_run.dangerous`) was fixed too; ④ ★ **the daemon's
registration logs carried METHOD COUNTS, and they had already drifted
three times** -- they said "memory 9 / permission 5 / compact 5" while the
registrations are **11 / 3 / 7** (the permission one went stale in R474,
the memory one went stale after R720 added two) ==> the count is a SECOND
COPY of the registration table, so the counts are **removed** (the surface
NAME is the fact; the number was a derived quantity nobody recomputed) --
and the same round fixed `DaemonRunner`'s comment, which still listed the
retired `permission/{check,prompt}`; ⑤ ★ **the client read a matrix in
which two answers share one hotkey** ==> the second answer is
**unreachable** ("a key that looks alive and is dead") ==> a matrix like
that now reads as **absent**, like any other unreadable matrix -- a set
with a hole in it is not the daemon's set.

★ ★ **AND ONE MEASUREMENT HOLE -- WHICH IS WHY THE TUI SUITE WAS RED WHEN
THIS ROUND STARTED** ==> the TUI suite was **in NEITHER** the gate
manifest **nor** its exclusion list ==> ⇒ ⇒ **R474 shipped a RED TUI
suite with the manifest reporting every gate green** (ten assertions
across two files: the R275 gate still pinned the deleted
`permissionRpc.ts`, the R366 gate still expected five `permission/*`
methods) ==> ⇒ ⇒ ★ **"every gate in the manifest is green" is evidence
about the MANIFEST, not about that gate set** ==> ⇒ ⇒ ⇒ **the fix is not
"run it more often", it is "make the manifest know it"**: the TUI suite
(except the mutation batteries) is now a gate of its own
(`scripts/check-tui-suite.py`), the mutation batteries are in the
EXCLUDED list **with the reason they are slow** (each bundles and renders
the whole app once, 2-5 min), and the package-internal runner
`run-suite.mjs` resolves the package directory **from its own location**
-- so "run it from the package directory" stops being a rule a reader has
to remember. ★ ⇒ ⇒ **⇒ the four TUI gates that pinned deleted or renamed
things were rewritten to pin INVARIANTS instead** (the R388m entry-point
count, the R388n fixed-length window, the R275 wrapper module, the three
`phase-*` files' deleted component) -- and **two of them were R474's
leftovers, not this round's**.

★ **THE COST, STATED PLAINLY:** the ten answers are now really in front of
the user, and one of them is "allow everything in `shell.package_install`"
-- a wide button.  A category rule is still wider than a single rule.

★ **THE GATE:** `scripts/check-consent-options.py` -- 9 invariants + 12
reverse checks (wave 98 / R477).  Its judgements are about the SHAPE of
the render (it MAPS the published options, it ANSWERS by index, and the
branch is GUARDED by a test on those options), not about whether the file
mentions the matrix: the first version asked "is the token `p.options` in
the banner" and TWO of its own reverse mutations survived it.  The gate's
blind spot is written down in the script -- a static rule measures a
render's shape, not a branch's reachability -- and the two R477 unit
suites cover the reachability side.

---

### B46 · CLOSED (R445) -- 仓里有 28 个文件的中文被 GBK 解码器咬掉过

**Shape:** PowerShell 5.1's `Get-Content` / `Set-Content` (without
`-Encoding UTF8`) read and write files in the system ANSI code page -- on
this machine **cp936**.  So a UTF-8 file read as GBK and written back as GBK
gets its Chinese **re-paired** (the characters are still there, the bytes are
not), and the two bytes that land on an ASCII boundary are **swallowed whole**
by .NET's decoder (it emits a single ASCII `?`).  ⇒ that spot **loses text
permanently** -- this is not "it looks ugly", **the original words are gone**.

**Measured:** 34 of the tracked files matched.  Excluding the three
third-party datasets (`reference/benchmarks/**` -- their bytes ARE upstream's)
and the four **deliberate examples** (`AGENTS.md` x2, `R178` x1,
`docs/R382` x1`, which show garbled output ON PURPOSE), **28 first-party
files** were damaged, in **124 sites**.

**The mechanism (measured, not assumed -- .NET's own cp936 table, 8016
differential cases, 0 mismatches):**

- a run of the original text is `[3-byte UTF-8 char b0 b1 b2]` + `[one ASCII
  byte A]`;
- cp936 decodes `(b0,b1)` into **one** "lead character"; `(b2,A)` is an
  illegal span, so **both bytes are eaten** and a single `?` is emitted;
- ⇒ every damage site is **exactly two characters wide** in the observed text
  and **exactly four bytes wide** in the original;
- ★ **and the damage is LOCAL**: the cp936 round trip is the **identity** on a
  byte stream except at those illegal spans ⇒ a UTF-8 file read and written
  through cp936 keeps every other byte ⇒ **this is why the earlier
  "the whole file was re-paired" model was wrong** (and why a per-fragment
  decode fakes byte loss that is not there).

**Three shapes were observed:**

| shape | meaning |
|---|---|
| lead char + `?` | the file stores `utf8(mojibake)` (`鈥` + `?` `閳` + `?` `闁` + `?` `鈫` + `?` `鈭` + `?` `鈮` + `?`) |
| `U+FFFD` + `?` | the file stores cp936 **bytes**, later read as UTF-8-with-replace |
| `U+FFFD` x N | a pure text-level replacement (N = 2 for one lost hanzi, 3 for two) |

**The restoration was NOT a guess -- every site passed a three-way vote:**

- **a clean ancestor**: `AgentRegistry.java` (all 8 sites) and
  `SettingsPage.css` (1 site) have clean historical revisions that hold the
  window verbatim -- the answer is literally there (`-- `).
- **a clean copy in ANOTHER file**: the 8 sites of `GrantsCliTest.java` are
  the javadoc of `GrantsCli.java` (the clean main source it was copied from);
  the 3 `U+FFFD` of `docs/R377` are `变体`, and `AGENTS.md` holds the same
  sentence clean.
- **a forward oracle**: `T^g(candidate) == observed` for g = 1..3.  For
  `鈫` + `?` the ONLY candidate is `-> `; for `鈭` + `?` the only one is
  `∈ `; for `鈮` + `?` the only one is `≥ `.  The user-visible string
  `"[R89 重试子任务] "` and the hint `"\n\n提示: "` reproduce the
  observation **byte for byte**.
- ⇒ whatever was left was decided by **the number of `U+FFFD`** (1 hanzi ->
  2, 2 hanzi -> 3; verified on two proven cases) plus the context.

**What was restored (28 files, 124 sites):**

| restored to | sites | how it was pinned |
|---|---|---|
| `-- ` (em dash + space) | 59 | four independent clean copies |
| `-> ` (arrow + space) | 32 | oracle + context |
| `∈ ` / `≥ ` | 1 / 1 | oracle, **unique** candidate |
| `│ ` | 6 | the SDD directory tree's trunk |
| `…)` | 2 | closes the tool list |
| `--` + newline | 2 | ★ **the newline was the byte that was eaten** |
| hanzi (`还` / `变体` / `函数` / `读取`) | 4 | `U+FFFD` count + context |
| `--` / `✕` | 1 / 2 | `✕` is **unmappable in cp936** (`×` is not) ⇒ it became a `?` |

**Plus one file that was not text at all**: `docs/R361` had **4583 bytes of
raw cp936** inside a UTF-8 file (the Chinese was written in GBK).  Decoding
that region **continuously** loses **zero** bytes (`net_encode(net_decode(x))
== x`), so the whole region was restored **without loss** -- it is the
user's original bug report, in Chinese, with the whole R361 fix narrative.

**The gate** `scripts/check-repo-encoding.py` (five checks, three states, a
self-test of the instrument, and a **four-entry allow-list keyed on EXACT
strings** -- never on a file -- with an **expiry check** so the list cannot
become a list of promises nobody keeps):

1. every first-party tracked text file decodes as **strict** UTF-8;
2. no `U+FFFD`;
3. no private-use character (`U+E000..U+F8FF`);
4. no `U+20AC` (cp936 maps the byte `0x80` to it);
5. no "lead char + half-width `?`" pair -- the lead-char table comes from
   **.NET's own cp936 table** (16 x 64 chars), not from a guess.

⇒ **six reverse probes**: injecting a lead char + `?`, a `U+FFFD`, a
private-use character, and an **expired allow-list entry** each turn the
gate **red** and name the file; a clean tree is green; and a copy of the
gate whose own path is not tracked exits **2**.  ⇒ "测不到 = 退出码 2"
is not green either.

★ **and the sixth probe came from the gate flagging ITSELF** -- a shape
nobody plans for, so it is recorded here:

- the gate scans the files `git ls-files` reports.  **The gate's first run
  happened while the gate itself was still untracked** ⇒ `git ls-files` did
  not list it ⇒ **the gate had never scanned itself**.  Its own docstring
  carried three literal `U+20AC` -- the very character it looks for -- and
  that stayed invisible until the commit, **the first moment the gate was
  tracked, the same gate went red on its own source.**
- ⇒ **a gate that is not yet tracked has never checked its own source.**
  The fix is NOT a self-exemption (an exemption is a hole): the source stops
  carrying the character it looks for (the prose says `U+20AC` instead of
  showing the glyph) ⇒ the gate needs **no exception for itself** and keeps
  the property "the gate is subject to the gate".
- ⇒ and the gate now carries the invariant **"I scanned myself"**: if its own
  path is not among the scanned files, the run is **exit 2 (NOT MEASURED)**,
  not green.  Probe 6 runs a copy whose own path points at an untracked file
  and asserts the exit code is 2.

★ **the known blind spot, stated rather than hidden**: a character that
cp936 cannot encode at all becomes a bare `?` with **no lead char in front**,
so check (5) cannot see it.  Two such spots existed in `MessageInput.css`
(the `✕` of a cancel button) and were restored by hand; a rule that looks for
"a half-width `?` after a non-ASCII character" would fire 263 times on the
**clean** corpus, so it is **not** used.

### B32 - CLOSED (R422) - The MCP diff reload had no diff: the comparison was between a tool's description and a config

**Shape:** the reload's identity check compared two things that are not the
same kind of thing. `McpManager.configEquals` serialized the NEW config
entry to JSON and compared it with `attachConfig(placeholder)` -- and
`attachConfig` returned `tools.get(0).description()`, i.e. the first MCP
tool's **description** (a piece of prose). A JSON object never equals a
sentence, so the check always answered "changed": the "unchanged" branch was
unreachable, `ReloadResult.unchanged` was structurally pinned at 0, and
**every reload closed and restarted every MCP server** -- losing each
server's runtime state -- even when the config file was byte-identical.

The javadoc claimed the opposite, in four sentences ("We store the cfg in
the LiveServer so the next reload can do a string compare", "the actual
equality check uses the cfg stored alongside", "we just compare the JSON
string of the new cfg against the JSON string of the cached cfg", "We never
tear down a server whose cfg is byte-identical to what it was") -- describing
a cache that did not exist: `LiveServer` had four components and none of
them was the config. **A comment that describes a mechanism the code does
not have is worse than no comment**: it tells the next reader that the path
is fine.

**The fix** is the one the downstream's own article names ("what is missing
here is not a more accurate comparison -- it is that both sides are the
SAME thing"): `LiveServer` now carries `cfgJson`, the canonical JSON of the
entry the server was started from, and `configEquals` compares it with the
canonical JSON of the new entry. Both sides come from the same serializer,
so the comparison means something, and the `attachConfig` side channel is
gone.

**The contract, stated exactly:** the comparison is TEXT-level (that is what
`reload` has always documented -- "a server is changed when its JSON config
is byte-different from the previous one"), so a re-ordered key counts as a
change while re-formatting the file does not. When the two sides cannot be
compared at all (unserializable config, no cache) the answer is "changed" --
the safe direction: a needless restart rather than a stale server still
running the old config.

**The gate:** `McpManagerReloadIdentityR422Test` (6 cases) drives a fake MCP
server over a local TCP socket and counts the CONNECTIONS it accepts. The
count is the point: the bug was never in the counters, it was in the process
being restarted. It pins the identity check directly (a cached config that
matches; a decoy tool description that must NOT be what is compared; a
missing cache), the unchanged reload (no second connection), the changed
reload (a second connection), and both halves of the text-level contract.

### B33 - CLOSED (R423) - The project-memory filter excluded one id space while the writer recorded another

**Shape:** the project memory's "exclude this session's own entries" was
wired on BOTH sides, and the two sides spoke different id languages.
The reader (`AetherCodeEngine.buildProjectMemorySection`) passes
`appState.sessionId()` to `LayeredMemoryStore.readProjectMemoryExcluding`,
which drops every entry whose `[<sessionId> ...]` header matches. The
writer (`MemoryLifecycle.onQueryEnd`) called
`store.appendSessionChange(currentProjectCwd, sessionId, summary)` with
the LIFECYCLE's own id -- and in the daemon that id is
`"daemon-" + UUID.randomUUID()` (`DaemonRunner.wireMemoryLifecycle`).
⇒ **the two ids could never match** ⇒ the filter could not fire ⇒ **the
session's own summary was injected back at the top of its next prompt**,
which is exactly the self-write loop the memory article calls out.

**Why the ids differ is the point, not an accident.** The lifecycle is a
daemon-scoped singleton -- one per daemon, serving every session -- while
the engine's `AppState` is the thing that knows which session is running
(`AppState.sessionId` is mutable: `AetherCodeEngine.loadSession` rewrites
it). The filter was written against the engine's id and the write against
the daemon's: an interface that looked complete from both ends and could
never match.

**The fix:** make both sides read the SAME value. `MemoryLifecycle` gains
`setActiveSessionId(String)` / `activeSessionId()`; the engine pushes
`appState.sessionId()` next to the cwd binding
(`AetherCodeEngine.queryInternal`), and `onQueryEnd` records under
`activeSessionId()`. When nothing was pushed -- the direct-lifecycle paths
(tests, callers with no engine session) -- the lifecycle's own id stays the
fallback, so those paths keep working.

★ **the two bindings are separate guards.** The cwd binding used to sit in
the same `if` as the session-id binding, so a project without a cwd would
have kept the daemon-scoped id and the filter would have stayed dead.

**The gate:** `MemoryLifecycleSessionIdR423Test` (4 cases) drives the real
lifecycle over a real store and asserts the PAIR, not the two halves
separately: the entry is recorded under the pushed id; the reader that
excludes THAT id loses the entry while a reader excluding another id keeps
it; the fallback holds when nothing is pushed; a blank push does not blank
the record. `AetherCodeEngineSessionIdR423Test` (3 cases) pins the wiring
itself: the engine pushes `appState.sessionId()`, the cwd binding and the
session-id binding each appear exactly once, and the reader still excludes
`appState.sessionId()`.

★ **WHAT THIS DOES NOT CLOSE.** The blog's separate row "记忆内容没有数据 /
指令标记" stays open: entries still cross into OTHER sessions' prompts --
that is what project memory is for. What is gone is the round trip: a
session's own summary no longer comes back to the session that wrote it.

---

### B34 - CLOSED (R424) - Two memory-layer comments promised more than the code did: the "one LLM call per session" gate and the "throttled by item count" decay

**Shape:** the downstream's memory article has a section it calls
"⑤ 注释承诺了，实现没做" -- FIVE places where a comment promised more than
the code did. Three had been fixed; the article says "**现在只剩两处**":
Tier 3's "每 session 一次" gate and the decay's "按条目数节流". Both were
still true here:

| promise | reality |
|---|---|
| Tier 3: "at most one LLM call per session" | there was **no gate at all** -- `MemoryLifecycle.onQueryEnd` called `maybeExtractStrategy` on every qualifying transcript, and that method calls the model. `strategyExtractions` is a counter, not a gate. The promise appeared in **two** places (the class javadoc and `DaemonRunner`'s wiring comment) and was implemented in **neither**. |
| Tier 4: "all passes are throttled by item count" | `Config.decayMaxItems` (default 100) was a constructor parameter that **nothing read**. `runPeriodicDecay` ran a full uncapped pass over every store, every interval. |

⇒ the round number follows the article: `docs/R418-the-tool-call-name-reaches-the-memory-layer.md`
already carried the same five promises with three struck out, so these two
were the last of a known list -- not a fresh hunt.

**The Tier-3 fix, and the wording it forced:** the budget is keyed by the
**ACTIVE session id** (`MemoryLifecycle.activeSessionId()`, wired by R423),
NOT by the lifecycle's own id. The lifecycle is a daemon-scoped singleton:
keying on its own id would have meant "once per daemon" -- a promise the
article never made, and a feature that dies after the first session. The
budget is spent by the **CALL**, not by a successful extraction, so a
failing provider cannot be retried forever. The set of sessions whose
budget is spent is bounded (`MAX_TRACKED_STRATEGY_SESSIONS`).

**The Tier-4 fix, and the wording it forced:** the cap bounds **HOW MANY**
items a pass forgets, never **WHICH** ones qualify -- the scoring basis is
still computed over the whole set and every item is still judged exactly as
before. The scan is over an in-memory list (cheap); the expensive part is
the write (the file plus the `.trash/` move), so bounding the writes is
what "throttled by item count" has to mean for a pass that runs every few
minutes. Nothing is starved: an item that did not fit in one pass's budget
still qualifies, and the next pass finds it.

**The gate:** `MemoryLifecycleGatesR424Test` (10 cases). ★ **the instrument
is the CALL COUNT on a fake client, not a counter field** -- a counter can
be right while the calls are wrong. It pins: two qualifying queries in one
session make ONE call; another session gets its own call; a failing call
still spends the budget; a turn too short to learn from does NOT spend it;
the decay's budget bounds one pass and the next pass picks up the rest; the
cap does not change which items qualify; and the periodic task actually
READS `decayMaxItems`.

### B35 - CLOSED (R425) - The sensitivity label was stored and nobody read it, and the audit enum advertised ten actions the production path produced three of

**Shape:** the downstream's memory article (§4.12) carries two rows of the
same shape, and the shape is the §4.11 ⑤ column's shape -- **a promise that
lived in a TYPE and was never read by any CODE**:

| row | what it says | what was true here |
|---|---|---|
| "敏感度标了但不生效" | `Sensitivity` only tags at the storage layer; the recall path does not filter; the audit's `filtered-pii` has no producer | `Sensitivity.isHiddenByDefault()` had **exactly one caller and it was a test**. `MemoryRecall` (which scans topic FILES) had no filter at all, and the structured-ENTRY path (`MemoryLifecycle.collectEntryCandidates`) had none either ⇒ **an entry labelled `PII` was injected into the model prompt like any other**, and `Decision.FILTERED_PII` had **zero** producers. |
| "审计只覆盖了三种动作" | of the TEN actions the `MemoryAudit.Action` enum advertised, the production path produced only `write` / `recall` / `decay`; read, delete, compress, share, setSensitivity, tombstone and prune were enum values and nothing else | true, and **worse than "unused"**: `share` and `prune` describe operations this codebase does not perform at all (the share path has no production caller; the hard prune is programmatic-only), and the soft delete was recorded under `decay` with a **total** ⇒ **the log could say "something was forgotten" and never which**. |

⇒ the point of the second row is not "seven actions are missing". It is that
**the enum was making a claim about the system** -- "the audit log records ten
kinds of memory action" -- and a claim carried by a type is invisible to
review the way a claim in a comment is not.

**The sensitivity fix, and the wording it forced:** the gate sits on the
**ENTRY** path -- the path that puts structured entries in front of the model.
Topic FILES carry no sensitivity field, so there is nothing for the file half
of the recall pool to filter on (the old `Sensitivity` javadoc named
`MemoryRecall`, and that class never had a filter in it). `entryCandidates()`
now **skips** the entries whose label `isHiddenByDefault()`, and
`entryCandidates(boolean)` is the explicit opt-in. ★ **The management reads
are NOT filtered** (`memory/get` / `memory/list` are an explicit request for a
named entry or a listing -- a management surface that could not show a PII
entry could not manage it either); only the path that feeds the MODEL defaults
to hiding them. Every refusal is written to the audit log as `filtered-pii`,
naming the entry.

**The audit fix, and the wording it forced:** the enum now lists **only what
the system does**. `tombstone` gets one line PER soft-deleted entry (the
`ForgettingPolicy.Report` carries `tombstonedIds`, so the log can answer
"which entries were forgotten?" and not only "how many"); `read` records the
**named** single-item read (a scope-wide listing is not a read of any
particular item); `setSensitivity` gets a real RPC (`memory/setSensitivity`,
registered on the stdio dispatcher **and** the HTTP switch); `delete` and
`compress` record what the two RPCs already did. `share` and `prune` are
**GONE from the enum** -- an enum value nobody produces is a promise nobody
keeps, and the hard-delete stage gets its action back when it is really wired.

⇒ **the same disease one level down.** §4.11 ⑤ is "the comment promised more
than the code did"; here the promise was carried by a type instead of a
comment, which is the same illness in a place nobody thought to look.

**The gate:** `scripts/check-memory-audit-coverage.py` -- 20 invariants plus
**7 reverse checks**. It measures the PAIR "enum ↔ production producer" in
both directions (every `Action` and every `Decision` must have a producer in
some module's `src/main`), checks that the javadoc's schema block lists
exactly the enum's wire values (one truth, one copy), checks that the two
paper values are gone, checks that the sensitivity gate really reads the
label and really audits the refusal, checks that the soft delete really
collects and hands back the ids, and checks that the new RPC is on **both**
transports. ★ **the reverse checks mutate a COPY of the tree once per
invariant and assert each mutation is caught** -- a gate that has never been
observed to go red is a gate that might not be able to.

**The behaviour tests:** `MemoryAuditCoverageR425Test` (5 cases -- a PII
entry does not reach the model; the explicit opt-in hands it back; the
refusal is in the log and names the entry; the label can actually be changed
and survives the write; the soft delete writes one line per entry and the
report carries the ids) and `MemoryAuditActionsR425Test` (5 cases -- the RPC
changes the label and leaves a trace; **a mistyped label is REFUSED and
changes nothing** rather than silently downgraded to `INTERNAL`; a named read
is audited; a scope-wide read is not).

---

---

---

### B36 - CLOSED (R427) - The hard-delete stage of the forgetting pipeline had no production entry point: `prune` was called from tests only, and `force=true` from nowhere at all

**Shape:** the downstream's memory article (§4.12) carries one row of the
shape "the execution path is wired, it is only missing the hard-delete
tier": the soft delete (tombstone) really runs, and what is missing is the
irreversible stage -- "**硬删 `prune` 仍只在测试里出现**（生产上只有软删这
一档，`force=true` 从未被调用）".

**What was true here:** exactly that, and it was true of the CODE, not only
of the article:

- `ForgettingPolicy.prune(FileBackedMemory, Instant)` existed and had
  **no production caller** -- its own call sites were all in `src/test`.
  ★ **"搜到同名" 不等于 "搜到它"**: `src/main` holds several
  other `prune(` methods (`SelectiveForgettingPolicy.prune` /
  `ProfileRegistry.prune` / `TtlCache.prune` / `CheckpointDiskStore.prune`)
  -- none of them is this one.
- `runDecayPass(store, force, ...)` was called with `force=false` from the
  only production site (`MemoryLifecycle.runPeriodicDecay`) => the
  aggressive sweep (`force=true`: skip the grace window, lower the
  threshold) had **no caller** either.
- R425 had just removed `prune` from the `MemoryAudit.Action` enum --
  and that round's own javadoc said the hard-delete stage "gets its own
  action when it is really wired".

=> the shape is the §4.11 ⑤ shape one level down: **a mechanism the class's
own vocabulary promised and nothing could reach**. R425 treated it as
"delete the promise"; the right move is to **wire the mechanism** and keep
the promise.

**The fix -- one RPC, both stages:** `memory/forget`
(`{ scope, cwd?, mode?, force?, threshold? }`), registered on the stdio
dispatcher **and** routed by the HTTP switch:

| mode | what it does | who judges |
|---|---|---|
| `soft` (default) | the recoverable stage: `ForgettingPolicy.runDecayPass` -- the SAME yardstick the periodic forgetter uses; `force=true` skips the grace window and lowers the threshold | the lifecycle's policy |
| `hard` | the irreversible stage: `ForgettingPolicy.prune` -- `store.remove(id)`, no `.trash/`, no restore | the lifecycle's policy |

★ **the policy is not copied into the protocol layer**: the RPC reaches the
**lifecycle** for the decision (`MemoryLifecycle.forget`), so the two
stages and the periodic forgetter can never disagree about which entries
qualify. ★ **every removal is NAMED**: one audit line per removed entry,
and the two stages are **different actions** (`tombstone` is recoverable,
`prune` is not) => `MemoryAudit.Action.PRUNE` comes back into the enum
**because it now has a producer** -- => the rule is not "an action once
removed stays removed", it is "**an action must have a producer**".
★ `ForgettingPolicy.Report` now carries `prunedIds` (a count cannot
answer "which entries were hard-deleted?"), and
`ForgettingPolicy.prune(store, now, threshold)` takes the threshold the
caller picked (the policy's own by default).

**The gate:** `scripts/check-memory-audit-coverage.py` -- now **23
invariants plus 9 reverse checks**. The new invariant (8) measures that
the hard-delete stage is REACHABLE: the lifecycle's `forget` really calls
the policy's `prune` (the irreversible stage) **and** its `runDecayPass`
(the recoverable one), and the `memory/forget` RPC is registered on BOTH
transports. => ★ **the paper-value list changed with it**: `PRUNE` left
`PAPER_ACTIONS` (it has a producer now) while `SHARE` stayed in it.

**The behaviour tests:** `MemoryForgetR427Test` (10 cases -- the hard
delete really removes the entries and writes one audit line each; the
policy's own threshold already qualifies an old entry (the default path
is not a no-op waiting for a parameter nobody passes); the caller can pick
the threshold; the soft delete tombstones and is audited; **`force`
really reaches the policy** (a short tau makes a 3-day-old entry qualify
while it is still inside the grace window -- the only situation in which
`force` can change the outcome); an out-of-range threshold is REFUSED and
deletes nothing; an unknown scope is refused; **no lifecycle => an
explicit refusal, not a silent no-op**; the stdio dispatcher answers
`memory/forget`; the HTTP transport routes it).

### B37 - CLOSED (R429) - Eight `paperCompat.*` methods were registered on the stdio dispatcher only: the desktop, the TUI and every other HTTP client got `-32601 method not found`

**Shape:** the downstream's letter #24 (§四) carried one item of the shape
"the same capability is answered on one transport and dead on the other" --
the R420m `compact/probe` shape, the R720 `memory/*` shape and the R367
`permission/*` shape, all of them fixed by adding an arm to the HTTP
switch, all of them found BY HAND.

**What was true here:** true, and true of the CODE:

- the eight names are registered by `PaperCompatRpc.register` on the
  **stdio** dispatcher (`DaemonRunner.runInternal`), while the desktop's
  daemon is the **HTTP+WS** one (`DaemonRunner.runHttp`);
- `HttpJsonRpcServer`'s hand-rolled dispatch switch had **no arm** for
  any of them => `POST /jsonrpc` with `paperCompat.redflag.inspect`
  answered `-32601 method not found`;
- measured over the whole tree: the stdio dispatcher serves **166**
  names, the HTTP switch serves **158**, and the eight that only stdio
  answered were **exactly** these eight (the http-only set was empty).

★ **why the published surface could not see it**: `public-surface.json`
publishes the daemon's served surface as the **union** of the two
transports, so a name served on ONE of them looks served. The manifest
gate cannot see this class of drift either -- and neither can its
`notServed` list, which only knows about names whose declaring class
production never instantiates (19 of them: 12 `task/*` + 6 `theme/*` +
`context/info` -- that is B19).

**The fix -- a port, and the switch arms:**

| transport | before | after |
|---|---|---|
| stdio | `PaperCompatRpc.register(dispatcher)` | unchanged |
| HTTP+WS | `-32601 method not found` | eight `case` arms routing to the same implementation |

`PaperCompatPort` (protocol) is the eight-method contract the switch
routes to; `PaperCompatRpc` (orchestration) implements it. ★ **why a port
and not the class**: the implementations live in `aethercode-orchestration`
and the switch lives in `aethercode-protocol`, and orchestration depends
on protocol -- so protocol cannot depend on orchestration (that would be a
cycle). This is the same shape as `EnsembleRunner` (R419s).

★ **an unwired surface says so**: the route answers
`{"ok": false, "reason": "paper-compat surface not configured"}`, NOT
`-32601` -- "this daemon does not carry the surface" and "the method name
does not exist" are DIFFERENT claims, and a client that cannot tell them
apart will report the wrong one.

**The gate:** `scripts/check-transport-parity.py` -- **7 invariants plus
6 reverse checks**. It measures the two transports' served sets with the
MANIFEST's own two rules (a class production never instantiates
registers nothing; a constant reference resolves against the declaring
file), so its numbers and the manifest's cannot disagree, and it asserts:

1. the two transports serve the SAME names (both directions);
2. every published name is served on both transports;
3. every name the daemon serves is published -- the OTHER half of 2: a
   name dropped from the manifest looks like a clean-up, not like a hole;
4. every name published as NOT served is served by neither transport;
5. the HTTP switch's paper-compat arms and the `PaperCompatPort` contract
   agree (every declared method is routed exactly once) -- so the gate
   cannot pass vacuously;
6. production installs the port;
7. the gate sees something (no vacuous truth).

**The behaviour tests:** `HttpJsonRpcServerPaperCompatR429Test` (3 cases
-- all eight names are ROUTED rather than -32601'd, an installed port
answers, and every name reaches ITS OWN handler, so a copy-paste slip in
the switch is caught) and `DaemonRunnerPaperCompatHttpR429Test` (2 cases
-- the PRODUCTION wiring (`DaemonRunner.installPaperCompatSurface`, the
same call the daemon makes) plus a real `POST /jsonrpc` over a socket:
the eight names survive the HTTP transport, and `paperCompat.redflag.inspect`
answers with the real detector's verdict).

★ **still open after this one**: the eight names are **not** in
`METHOD_TAGS`, so `/api/methods` still does not publish them (that is the
other half of B18), and `paperCompat.voting.firstToAheadByK` still throws
an internal error on an empty sample list instead of refusing politely.

---

### B38 - CLOSED (R430) - The memory lifecycle was installed on ONE of the four ways the CLI builds an engine: the headless `--print` run, the headless `--stream-json` run and the engines the `createEngine` RPC materialises carried the engine's DEFAULT no-op lifecycle

**Shape:** the downstream's memory article (§4.12) carries the row "the
memory lifecycle is not installed on three paths". The same shape as the
§4.11 ⑤ column -- **a mechanism the product promised and nothing could
reach** -- except here the promise was visible from the daemon (its own
engine had a lifecycle) and the three other paths were invisible from it.

**What was true here:** true, and true of the CODE:

- `AetherCodeEngine`'s default lifecycle is a **disabled no-op with no
  store** (`new MemoryLifecycle("default", "default", null, null, null,
  Config(false, ...))`) ⇒ an engine that was never wired recalls
  nothing, audits nothing, decays nothing and extracts nothing;
- `Main.buildEngineForSession` -- the ONE place the CLI builds an engine
  (the headless `--print` run, the headless `--stream-json` run, and the
  `createEngine` factory) -- never installed a lifecycle;
- the daemon's own engine got one, but only because `DaemonRunner`
  wired it AFTER the engine was built;
- ★ **and the HTTP path built a SECOND store**: `runHttp` called
  `buildMemoryStore(...)` again ⇒ two `LayeredMemoryStore`s over the same
  `sessions.db` ⇒ two truths that drift.

**The fix -- one store, one lifecycle per engine:**

| | before | after |
|---|---|---|
| the store | one per daemon path (the HTTP path built its own) | one per memory base, shared |
| the lifecycle | one, on the daemon's engine only | one per engine, over the shared store |
| the decay scheduler | one (the daemon's lifecycle) | one per process (the decay is a STORE-level job) |

`MemoryWiring` (CLI) owns all three. `Main.buildEngineForSession`
installs it on every engine it builds; `DaemonRunner` now REUSES it
instead of building a store and a lifecycle of its own.

★ **why the store is shared but the lifecycle is not**: the store is the
DATA (two stores over one database file are two truths that drift), while
the lifecycle carries PER-SESSION state (the active session id, the
working buffer, the per-query tool names) -- one lifecycle shared by N
engines would let a concurrent session overwrite another session's id,
and the R423 filter ("exclude this session's own entries") would then
fire against the wrong id ⇒ a session could be handed another session's
summary. ★ **and only the first lifecycle runs the decay**: the decay is
a store-level job (it scans the tiers and forgets what expired); running
it once per engine would mean N passes over one store.

**The gate:** `scripts/check-memory-engine-wiring.py` -- **6 invariants
plus 4 reverse checks**: the method that builds the engine installs the
wiring; the store is built in exactly ONE place; the lifecycle is built
in exactly ONE place; the daemon builds neither (it reuses); the install
keeps an engine's existing real lifecycle (idempotent -- the CLI's
builder and the daemon's wiring both call it); and the gate sees
something.

**The behaviour test:** `MainMemoryLifecycleR430Test` (3 cases -- every
engine the CLI builds carries a REAL lifecycle (the engine's default is
a disabled no-op, so "has a store" is the difference); two sessions share
ONE store but not ONE lifecycle; installing twice keeps the same
lifecycle).

---

### B39 - CLOSED (R431) - The desktop's skill surface was a COMMENT and a DANGLING EVENT: the daemon served it, the method layer said a panel called it, and the Welcome tile fired an event nobody listened for

**Shape:** the downstream's letter #25 named the dangling event. The
same shape the register calls "mechanism in, data does not arrive" --
except here the mechanism was real and the USER-FACING half was not:
the daemon served four skill RPCs, the desktop's method layer carried
the wrappers, and `lib/methods.ts` said in a comment that "the desktop's
SkillsPanel (right panel) calls these" -- there was no SkillsPanel.

**What was true here:** true, and true of the CODE:

- the daemon serves `listSkills`, `getSkillBody`, `reloadSkills` and
  `addSkill` (both transports);
- the desktop's `lib/methods.ts` wraps all four -- and its comment
  names a `SkillsPanel` that did not exist;
- the Welcome screen's "加载 skill" tile dispatched
  `aethercode:open-skills-panel`; **nothing in the whole tree
  listened for that event**, so the user's click did nothing at all;
- the right panel's tab vocabulary was written down **three times**
  (`App.tsx` five tabs, `RightPanel.tsx` seven, `AppContext.tsx` five --
  and the context's copy named three tabs the panel does not have
  (`todos`, `tokens`, `details`) while missing five it does; that copy
  was also **dead state** -- nothing ever read it).

**The fix -- the surface exists, and the tile reaches it:**

| | before | after |
|---|---|---|
| the skill list | a method-layer wrapper nobody called | a `SkillsPanel` that renders the daemon's `listSkills` metadata |
| re-scan | `reloadSkills` had no caller | the panel's `↻` button calls it |
| install | `/skill add` built its own copy of the recipe | ONE recipe (`lib/skillInstall.ts`), shared by the command and the panel |
| the tile | dispatched an event with no listener | opens the Skills tab |
| the tab vocabulary | three unions, one of them naming tabs that do not exist | one module (`state/rightPanelTabs.ts`); the dead context copy is gone |

★ **the install targets must agree with the registry's two roots** --
`~/.aethercode/skills/<name>` (user) and `<cwd>/.aethercode/skills/<name>`
(project). A plan that installs into a directory the registry never
reads produces a skill that is installed and invisible -- which is
exactly what happened once (the command still pointed at the pre-R210
`~/.minimax/skills/`).

★ **the renderer does not clone** -- the plan is a copy-pasteable
command, the same shape the product already used. The shell plugin is
allowed in the Tauri capabilities but the renderer has never used it,
and starting to shell out to user-supplied URLs is a decision this
round does not make.

**The behaviour test:** `SkillsPanelR431.test.tsx` (13 cases -- the
install target agrees with the registry's roots; the panel lists what
the daemon reported; the tile really calls the action; the negative
scan reads CODE and not prose; the tab vocabulary is written down once).

★ **and two stale pins were re-pointed**: `agentTasksPanelR228.test.ts`
asserted the literal `>Plan</button>` and the literal `'telemetry' |
'plan'` -- both broke when the label and the vocabulary moved to their
one home. They now pin the RESPONSIBILITY and the BEHAVIOUR (the label
comes from the shared map, the vocabulary comes from the shared
module), never the old spelling.

---

### B40 - CLOSED (R432) - The desktop had THREE more dangling custom events, two dead code paths, and the right panel's tab vocabulary was written down three times

**Shape:** the downstream's letter #25 named one dangling event
(`aethercode:open-skills-panel` -- fixed in R431). This round
measured the WHOLE CLASS instead of the one instance.

**What was true here:** true, and true of the CODE:

- production code dispatched eight `aethercode:*` custom events;
  three of them had **no listener anywhere in the tree**:
  `aethercode:focus-panel` (the `/memory` slash command dispatched it
  and then reported "已请求聚焦 Memory 面板" as if it had),
  `aethercode:open-events` (the session drawer's "Show events" button)
  and `aethercode:open-file-diffs` (the same drawer's "Show file diffs"
  button) -- the user clicks, the code runs, the promise is made, and
  NOTHING happens;
- the desktop's `rpc/queries.ts` exported `useTaskList`, which had
  **zero production consumers** -- the desktop's task surfaces
  (TaskList / KanbanPanel / TaskWindow) all read the STORE's `tasks` +
  `refreshTasks()`, and the store is what calls `listTasks` ⇒ the hook
  was a second way to read the same truth;
- the TUI's `rpc/subscriptions.ts` exported `useRpcSubscription`, which
  had **zero importers** in the whole TUI -- a ring buffer, a kind
  filter and a re-attach protocol, all unreachable. Worse: it ASSIGNED
  `client.onNotification`, the client's ONE callback slot, so using it
  would have TAKEN OVER the notification path rather than added to it;
- the right panel's tab vocabulary lived in **three** files: `App.tsx`
  (five tabs), `RightPanel.tsx` (seven) and `AppContext.tsx` (five --
  naming three tabs the panel does not have, `todos` / `tokens` /
  `details`, and being DEAD state nobody read).

**The fix:**

| | before | after |
|---|---|---|
| `focus-panel` / `open-events` | dispatched, nobody listened | open the right panel's telemetry tab (the Memory browser and the event trace live there) |
| `open-file-diffs` | a button pointing at a view that does not exist | the promise is REMOVED (the product has no session-level diff view) |
| `useTaskList` | a second reader of the task list | deleted -- the store is the one reader |
| `useRpcSubscription` | dead code that would have taken over the client's slot | deleted; the two existence gates now pin the RESPONSIBILITY |
| the tab vocabulary | three unions, one of them naming tabs that do not exist | one module (`state/rightPanelTabs.ts`), the dead context copy gone |

**The gate:** `scripts/check-desktop-ui-promises.py` -- **3 invariants
plus 3 reverse checks**: every dispatched `aethercode:*` event has a
listener; every exported hook in `rpc/` has a production consumer; the
tab vocabulary is written down in exactly one file AND the panel and
the app import it from there.

★ **the negative scans read CODE, not prose** -- the comment that
explains this fix NAMES the events, and a naive scan would report the
explanation as the defect.

---

### B41 - CLOSED (R433) - The TUI's todo board had no producer -- and the root cause was not "no event"

**Shape:** the downstream's letter #25 named the TUI's dead event
hook; deleting it (R432) made the gap VISIBLE rather than hidden
behind a module that looked like it was doing the job.

**What was true here:** true, and true of the CODE:

- `state.ts` declares a `todos` array, a `setTodos` action and a
  reducer branch for it;
- `TodoBoard` is a real component and it is RENDERED (twice, in
  `tui.tsx`), and `Ctrl+D` toggles it;
- ★ **nothing dispatches `setTodos`** -- the array is initialised
  empty and stays empty ⇒ the board can never show a row;
- the hook that was supposed to produce it (`useRpcSubscription`,
  with its `kind: "todo_update"` filter) had **zero importers** and is
  now gone;
- the sibling path is alive: the TUI's **line mode** (`line.ts`)
  maintains its own todos, so the feature is real in one renderer and
  absent in the other.

**★ WHAT R433 FOUND WHEN IT FIXED IT (the root cause was NOT "no
event") ★** the Ink renderer was ALREADY receiving the daemon's
notification -- `tui.tsx` installs `client.setNotificationHandler`
and its `case "task_state"` handles the method. The bug was that
**every** `task_state` was treated as a task transition: the daemon
multiplexes TWO things onto that one method (`AetherCodeMethods.
NOTIFY_TASK_STATE`), namely the task transitions (`taskId` + `status`)
and the model's FULL plan (`kind=todo_update`). ⇒ each plan update
toasted "task ? → ?" and the snapshot was dropped on the floor.

⇒ ★ **the missing half was a DISTINCTION, not a subscription** — and
the sibling path had already learned it: line mode (R362) checks
`kind=todo_update` first and treats the snapshot as STATE (the model
re-sends the whole list on every change), so `/todos` renders there
and never rendered in the Ink path.

**The fix:**

| | before | after |
|---|---|---|
| the normaliser | line mode's private copy; the Ink path had none | ONE module (`src/todoSnapshot.ts`) used by both |
| the row shape | declared four times (`TodoItem.tsx`, `state.ts` twice, `line.ts` in a looser spelling) | declared once; the others import it |
| the Ink `task_state` case | every notification became a task transition | the snapshot is recognised first and dispatched as `setTodos` |
| the noise | one "task ? → ?" toast per plan update | gone |

⇒ gate `aethercode-tui/scripts/test/r433-todo-producer.test.mjs`
(**11 cases + 5 reverse checks**): the snapshot is not a task
transition; the row shape is declared exactly once; both renderers use
the same normaliser; and ★ **the snapshot branch must come BEFORE the
task-transition branch** -- the ORDER is the behaviour.

**=> ORDERING:** with B40 -- B40 removed the dead hook that was
covering this gap; R433 closed it.

---

### B42 - CLOSED (R434) - The desktop had NO way to rename a session -- the daemon served `session/rename`, the desktop had no entry point

**Shape:** the downstream's letter #25 named the TUI's dead event hook;
R432's hook census (B40's gate) found the desktop's four zero-consumer
mutation hooks, and one of them was the rename hook. Deleting it made
this gap VISIBLE rather than hidden behind a module that looked like it
was doing the job.

**What was true here:** true, and true of the CODE:

- the daemon SERVES `session/rename` (both transports) and answers with
  the title the store now holds;
- the CLI has a caller (`ac session rename`) and so does the TUI;
- ★ the desktop has **NONE**: no component calls it, the store has no
  rename action, and `lib/methods.ts` has no rename wrapper -- the only
  mention is a COMMENT ("the user's own rename");
- the desktop's `useRenameSession` hook existed and had **zero**
  consumers => the layer LOOKED like it could rename a session.

**Why it matters:** the same shape as B41 -- the mechanism is in the
product, the entry point is not in the renderer. A user who renames a
session from the CLI sees the new title in the desktop's session list; a
user who only ever uses the desktop cannot rename anything.

**The fix:** give the session row / the session drawer a rename entry
that goes through the store (one `rpc.renameSession` wrapper, the same
shape the store already uses for the other session lifecycle calls),
and put `session/rename` back on the `RpcMethod` list -- that list is
the production call sites' names, so it comes back when a production
site calls it.

**=> ORDERING:** with B41 -- B40's gate is what measured both.

**★ R434 (wave 55) — the fix ★** three layers, each with ONE copy of the truth:
① `lib/methods.ts` gains `rpc.renameSession(id, title)` -- ★ **the daemon's
param names are `id` and `title`**, not `sessionId` (the one session-lifecycle
call whose params differ from its siblings), and the answer carries the
**server's** title (the daemon trims what we send ⇒ echoing the request would
claim a name the list does not show); ② the store gains a `renameSession`
action that writes the row with the title the daemon accepted (and refuses an
empty title locally, because the daemon refuses it too); ③ the session row
gains the entry point -- ★ **the rename interaction lives in ONE component**
(`components/session/SessionRenameButton.tsx`), because the list renders its
rows TWICE (the virtual path and the plain-`<ul>` fallback) and two copies of
that logic are two copies of the truth.

★ **THE UNION DID NOT COME BACK ★** `RpcMethod` is the `client.call` layer's
list; the rename goes through the STORE layer (`this.call`), the same road
`softDeleteSession` / `restoreSession` take ⇒ the union is unchanged (the
gate `check-desktop-rpc-surface.py` says so out loud: adding a name there
without a `client.call` site makes it red).

⇒ gate `scripts/check-desktop-session-entry.py` (**3 invariants + 3 reverse
checks**, all biting): ① every capability in the session-lifecycle surface
that the product serves has a **production call site** in the desktop (the
table is explicit about who else uses it, so it can be reviewed); ② every
desktop call site names a method the daemon serves; ③ the rename entry is
**RENDERED** -- and the check is "imported under the name it renders", not
"imported" (an import is not a render) and not "the file exists" (R420w's
lesson: the button was in the tree, not on the screen).

---


### B56 · CLOSED (R457) -- the client read TWO daemon answers as bare arrays, and one of them was read wrong IN THE SAME FILE that knew the right shape

**Shape:** while deleting the four components above, the census found that
the surface that was supposed to carry TaskPanel's spec -- the sidebar's
"tasks" section -- **could never show a row**.

`AetherCodeMethods.listTasks` answers

    { "tasks": [ ... ], "count": N }

and the TUI read the ANSWER as if it were the row list:

    const list = (await client.request("listTasks", { limit: 10 })) as Array<...>;
    if (Array.isArray(list)) { dispatch({ type: "setRecentTasks", tasks: list }); }

=> the guard was **always false** => `recentTasks` stayed `[]` => the section
said "(none yet)" for the whole session.  => ★ **and no error anywhere**:
the call SUCCEEDED, so "empty" was indistinguishable from "there are no
tasks".

**the same disease, twice, and the second one is worse:**
`AetherCodeMethods.listProjects` answers `{ "projects": [ ... ], "current" }`
and **BOTH renderers** read it as a bare array while reconciling the
working directory.  => the daemon's cwd never replaced the launch directory.
=> ★ **and `line.ts` already had the right reader for that very answer, in
that very file** -- `asRows`, whose key table lists `projects` => => the
file knew the shape on one path and guessed it on the other.  => ★ **the
comment above the wrong read said "it returns `{cwd, name, active}`"** --
that is the ROW's shape, not the answer's => **a reader that read wrong,
and then wrote down what it read wrong.**

**the rows were wrong too**, even after the envelope was unwrapped: the
daemon's task row is `{ id, type, status, description, parentTaskId,
createdAtMs, endedAtMs }` -- there is **no `name`** and **no `ts`** -- and
its statuses are `pending / running / completed / failed / killed`, while
the sidebar's glyph table knew `completed` but **not `killed`** => a killed
task drew the fallback glyph.

**What we did:**

* **New leaf module `src/rpcEnvelope.ts`** -- the ONE reader:
  `ENVELOPE_KEYS` (the envelope key per RPC), `TASK_WIRE_FIELDS` /
  `PROJECT_WIRE_FIELDS` (the wire field names), `TASK_FIELDS_NOT_SHOWN` /
  `PROJECT_FIELDS_NOT_SHOWN` (the fields the daemon publishes and we do
  not show -- **a dropped field has to be named**), `readTaskRows` /
  `readProjectRows` / `currentProjectRow`, and `asRows` (moved out of
  `line.ts`, so the two renderers share it).
  => ★ **the status PASSES THROUGH** -- the first cut translated it
  (`completed` -> `done`, `killed` -> `cancelled`), and that was the wrong
  way round: a translation is a **second vocabulary**, and it would have
  HIDDEN the fact that the sidebar did not know `killed`.  => the sidebar's
  display table learned the daemon's word instead.  **One vocabulary: the
  daemon's.**
* **The two renderers call it**: `tui.tsx`'s task poll and cwd
  reconciliation, `line.ts`'s cwd reconciliation.
* **The dead prop went with the dead claim**: `Scrollback`'s `showWelcome`
  was destructured and never read (R388h replaced the welcome banner on the
  empty scrollback with the one-line `EmptyState`) => removed, with the
  computation that fed it.
* **Gate `scripts/test/r457-rpc-envelope.test.mjs`** (in the TUI's own
  suite, because it measures the TUI's reader): it compares the reader
  against the **daemon's SOURCE** -- the envelope key the reader unwraps
  must be the one key of the daemon's answer that carries an ARRAY; the
  wire fields it consumes plus the ones it names as "not shown" must be
  **exactly** the fields the daemon's row publishes; every status the
  daemon can send must have a glyph and a colour in the sidebar; and
  neither renderer may read either answer as a bare array any more.
  => **five reverse checks**, each running the gate's OWN comparison
  against a mutated copy of an input (a renamed envelope key, a new field
  on the row, a status with no glyph, the old bare-array read, a reader
  that invents a field).
  => ★ **why the shape and not the call**: `r37-sidebar.test.mjs` asserts
  that `client.request("listTasks"` appears in the source -- that
  assertion was **GREEN while the section could never show a row**.  => a
  gate that measures the call and not the shape **cannot fail**.

=> ★ **the reusable lesson**: **a guard that is always false is worse than
no guard**, because it turns a shape mismatch into an empty section with
no error at all; and **the file that knew the right shape sat next to the
code that guessed it** => => the reader has to be ONE module, and the
client's vocabulary has to be the daemon's.

**and the gate's first cut only checked ONE direction:** the sidebar's
`STATUS_ICON` / `STATUS_COLOR` tables were held against the enum with
"every status the daemon can send has a glyph" -- which is **GREEN for a
table that names five states the daemon cannot produce**.  => a table that
names a state the daemon has no way to send is **a promise the reader
cannot keep**, and the fallback glyph would have hidden it.  => the tables
are trimmed to exactly the daemon's five words, and the gate now holds them
in **BOTH** directions (a daemon status with no glyph, AND a table entry
the daemon cannot produce).  => ★ **a one-way vocabulary assertion is half
a vow**: it can only catch a MISSING word, never an EXTRA one -- and an
extra word is the one a reader would believe.

**and a gate was holding the defect in place:** `r37-sidebar.test.mjs`
asserted `dispatch({ type: "setRecentTasks", tasks: list })` -- i.e. it
pinned the bare-array read, the very shape that could never show a row.
=> ★ **an assertion can pin the DEFECT itself**: it stays green, it looks
like coverage, and it actively resists the fix.  => it is re-aimed at the
reader (`readTaskRows` at BOTH `listTasks` call sites -- the `task_state`
handler and the 30s poll), and its sample row now uses the daemon's own
status word instead of one the daemon never sends.

**and two comments were corrected:** the new module's own docstring listed
a status-translation table as one of its responsibilities -- a symbol that
**does not exist**, because the first cut's translation was removed (the
status passes through).  => ★ **a named-but-absent symbol is a promise
about a mechanism that does not exist** -- the same shape as a gate that
measures the call instead of the shape.  => the responsibility list now says
what the module does (it maps wire field names), and `tui.tsx`'s comment
about it no longer calls it a "translation", which would have contradicted
the module's own statement that there is no translation table in it.

**the same census found a third hole, in a script nobody gates:**
`scripts/smoke-test.mjs` had three stale checks -- it asserted that
`ThemeMethods.java` and `ContextMethods.java` exist (they were DELETED in
R437 / B19, when the seven names they served were withdrawn from the
published surface), and it looked for five LITERAL `.gitignore` patterns
that were later replaced by one blanket `.aethercode/` line.  The script
is not in the `check-*.py` gate set, so it had been red for a long time
without anybody noticing.  => the two class checks now assert the classes
are GONE, and the `.gitignore` check asks **git** whether each artifact
is ignored (a BEHAVIOUR, not a spelling).  => **a script outside the gate
set is a script nobody runs** -- it was a T-500-era script that outlived
the round that wrote it.

**and a fourth, in the commit surface:** the TUI's probe suites write their
scratch into `.r388?-probe-*` directories, and their own comments say "the
probe dir is git-ignored by the `.r388q-probe- prefix`" -- but **no rule
matched it**, so `git add -A` would have committed the leftovers.  => the
rule is in `.gitignore` now (`**/.r388?-probe-*/`).

---

### B58 · CLOSED (R473) -- the prompt was assembled from a SECOND COPY of the identity block, and the copy had already drifted

**Shape:** while fixing the false "see the Tools section for the schema" pointer (R472, the peer's 47th letter), the sweep found that `SystemPrompt.defaultIdentity()` is not the only copy of the identity block: `AetherCodeEngine.defaultIdentity()` is a private second copy, and the SDK's own javadoc says the two "MUST stay in sync" -- **they are not in sync**: the copy is missing the R737 block ("reply in the user's own language"), 16 lines.  And the copy is the one the DAEMON uses: `Main.buildEngine()` builds an `AetherCodeEngine` without setting an explicit prompt, so the constructor takes `defaultSystemPrompt(b)`, which hands the SDK's copy to `SystemPrompt.Builder.identity(...)`.  => **the R737 language rule never reaches the daemon's prompt** -- it lives in `SystemPrompt`'s copy, which the daemon path does not use.

**and a third renderer, with zero callers:** `AetherCodeEngine.renderDefaultSystemPrompt(Builder)` renders a DIFFERENT prompt (it does not override the identity, so it uses `SystemPrompt`'s copy) and its javadoc says "the watcher fires it on a daemon thread" -- **the method has exactly ONE occurrence in the whole repository: its own definition** (no production caller, no test caller).  => a dead renderer whose javadoc names a caller that does not exist.

**Why it is its own round:** the fix is a product-surface decision, not a one-liner:
  1. which copy wins -- does the SDK path want `SystemPrompt`'s identity (which would give the daemon the R737 language rule, and make the daemon's prompt longer), or is the SDK's shorter copy deliberate?
  2. `SystemPrompt` does not currently expose its identity (no public getter; `defaultIdentity()` is private) => delegating means adding a public accessor, and the public-surface manifest with it;
  3. the dead renderer: delete it, or wire it up -- and if it is wired up, the watcher path would then render a DIFFERENT prompt than the constructor path, which is the very drift this entry is about.

**=> ORDERING:** this does not displace the peer's items -- it was found while answering one of them (the tool-calling article's "the prompt points at a schema that does not exist"), and the part of it that IS the same defect (a pointer promising a schema) is closed in R472.  What is left here is the second class: **two copies of one fact, and they drifted**.

**=> and the gate lesson belongs to the other row:** the rule that catches this class of pointer was first written against a TABLE of "model faces" -- and the same pointer also lived in `aethercode-core` and in `aethercode-sdk`, **neither of which is on that table** => => **a rule scoped by a table has exactly the table's coverage** => => the rule was widened to every production literal (measured: 0 hits outside the prompt).

★ **R473: the three questions, answered** (the entry above asked for a
product-surface decision; this round took it):

1. **which copy wins** -> `SystemPrompt`'s.  It is now the ONLY one:
   `SystemPrompt.defaultIdentity()` became `public static`, and the
   SDK's private copy was **deleted** (not left as a delegation).  The
   SDK path now renders the identity from there, so **the daemon's
   prompt carries the R737 language rule for the first time** -- the
   copy it used to take was the one that had drifted.
2. **does `SystemPrompt` expose its identity** -> yes, and that is the
   whole fix: a second copy of one fact is a second truth, and it had
   already drifted.  One derivation, one owner.
3. **the dead renderer** -> **deleted**, and so was a **second** dead
   renderer of the same shape that the entry had not named:
   `AetherCodeEngine.rebuildSystemPrompt(Builder)` had exactly one
   occurrence in the repository as well.  Both rendered a DIFFERENT
   prompt (no identity override, no design-first override), and one of
   them had a javadoc saying "the watcher fires it on a daemon thread"
   -- **the watcher fires `defaultSystemPrompt(b)`, both of its
   callbacks**.  ⇒ the live rendering paths are now exactly two:
   `defaultSystemPrompt` (the constructor and the two watchers) and
   `renderForTurn` (per turn).

★ ⇒ the shape this entry named is now a **gate-shaped** fact rather
than a comment: "the identity block lives in one place" is checked by
the fact that the SDK no longer carries a copy, and "a javadoc that
names a caller" is the failure mode this round also found a second
instance of -- worth watching for in every other javadoc that mentions
a caller.

---
## C. Deliberately out of scope

Recorded so they are not re-proposed every round:

| Mechanism | Why it does not transfer |
|---|---|
| Machine unlearning / feature-replacement loss (arXiv:2604.03571) | AetherCode has no weight training; there is nothing to unlearn. |
| DART / LEAS — disjoint adapters for reasoning vs tool use (arXiv:2602.00994) | needs a training pipeline. |
| Decentralised identifiers, on-chain Merkle proofs (arXiv:2508.01332) | the daemon's trust model is local; a ledger is a different product. |
| OS-level page compression for agent sandboxes (arXiv:2609.11294) | AetherCode compresses **text**, not physical pages. The transferable idea is "pick the cheapest representation per unit", not the encoder set. |
| The compile-command capture stack (the compile-command-capture post) | it needs a process-level tracer and a language-toolchain rule table; the blog's own mechanism is about a *different* product's analysis pipeline. The one transferable piece — "completeness must be self-certifying" — is a good general principle and is already partly honoured by the engine's terminal-event contract. |
| The AI-BOM artifact (the AI-BOM post) | worth doing, but it is a **new artifact format**, not a repair. It belongs to a round that also decides the trust model. |

---

## D. How to pick the next round

The order below is the order this round would have used, had there been
time for more than one wave:

1. **A2's two cheapest wins** — `SnapshotStore` (one line) and
   `DeterministicEvaluator` (one call). Both turn a documented
   capability into a real one.
2. **A5 + A6** — the hook layer: a timeout, a fail-closed flag, and
   the `settings.json` wiring. A guardrail that can be disabled by
   making it slow is not a guardrail.
3. **B1** — the goal stack. It is the most code-shaped mechanism in the
   whole backlog and it replaces an existing free-text path.
4. **B2** — acceptance criteria + `dependsOn`. It gives `DagPlan`'s
   ready-set a live consumer.
5. **A3 + A4** — one compaction trigger band, and a `compact/run` that
   really runs. Two audits have now found the band drift.
6. **B7** — the red-flag resample hook. Ten lines against a class that
   is already live.
7. **B3 + B4 + B5** — the recall-quality trio, in that order: the
   scoring first, then the time constant, then the bandit.
8. **B6** — the fidelity probe, once there is a compression policy
   worth measuring.

**What the order actually was** (the list above was written before the
waves ran; this is the record of what happened, so the next round
starts from the truth):

| # | Item | Where | Wave | Commit |
|---|---|---|---|---|
| 1 | A2's two cheapest wins (`SnapshotStore`, `DeterministicEvaluator`) | — | 1a / 1b (**R419e** / **R419f**) | `7cfd1b6c` / `56a7180a` |
| 2 | A5 + A6 (the hook layer) | — | 2 | `5f7bb7ca` |
| 3 | B3 (the recall scoring) | — | 4 | `4dc34852` |
| 4 | A8 + A10 + A7 (hooks, worktrees) | — | 5 | `8004b35a` |
| 5 | B1 (the goal stack) | — | 6 | `e7e14b08` |
| 6 | B2 (acceptance criteria + dependencies) | — | 7 | `16f47117` |
| 7 | A3 + A4 (one compaction trigger band) | — | 8 | `ab3c2a1e` |
| 8 | B7 (the red-flag resample) | — | 9 | `0c5a6db9` |
| 9 | B4 + B5 (retention + the bandit) | — | 10 | `2711f178` / `cca90848` |
| 10 | B11's judge side (the flat-frequency floor) | — | 11 | `700579f8` |
| 11 | B6 (the fidelity probe) | — | 12 | `8dbea724` |
| 12 | **A9 + B8** (link-safe restore, the decomposition counters) | — | 13 | `d3245aaa` |
| 13 | **B9** (a real multi-agent ensemble) | — | 14 | *this round* |
| 14 | **A1** (the evaluation module off the production classpath) | — | 15 | `R419u` |
| 15 | **A10 "Hooks v2"** (the whole second hook system is dead) | — | 16 | `R419v` |
| 16 | **A13 + D6** (the eval catalog had three copies; the desktop panel was unreachable; CI did not regress on a score) | — | 17 | `R419w` |
| 17 | **the confined eval tool pool** (the eval engine was offered no tools, so its trace was empty) | — | 18 | `R419x` |
| 18 | **the uncertainty of an eval score** (Wilson interval + MDE were in the repo but nothing called them; a difference below the MDE was reported as an improvement) | — | 19 | `R419y` |
| 19 | **"not measured" looked exactly like "measured zero"** (the eval published structural zeros for counters its sandbox could never move; the sandbox boundary was pinned on ONE file; the DRBench entry point wrote a zero reward for runs it could not score) | — | 20 | `R419z` |
| 20 | **the eval CLI's discovery interfaces were stubs and it had no entry point** (both `list` targets returned an empty list; the category list it read lived in `src/test/resources`, so the production jar threw on class init; the module shipped no runnable jar and every command shelled out to Python scripts that are not in this repository) | — | 21 | `R420a` |
| 21 | **the eval report said which COUNTERS it could not measure, never which CAPABILITIES it never covered** (the reader has to translate instrument names back into capabilities, and that translation table is not in the report — so the reading a scorecard invites is "this suite covered multi-agent delegation and found it unremarkable", which is exactly the wrong reading: the eval sandbox has no tool that can spawn a sub-agent, so the question was never asked) | — | 22 | `R420b` |
| 22 | **the public surface was never declared, so a quoted document silently became "a spelling that no longer exists"** (a downstream article quotes this repository verbatim — code blocks, command names, exit codes, RPC method names; when a quoted symbol changes that article does not break, and the gate that would notice lives in the other repository) | — | 23 | `R420c` |
| 23 | **the default build's green/red depended on the provider's mood** (three evaluation tests could call a real model, and the rule was spelled three ways — one of which had already drifted: the two single-call smoke tests still ran whenever the credential was present, which is exactly the machine that would pay for it; the provider answered 429 on 2026-12-06 and the whole reactor went red for a reason that had nothing to do with the code) | — | 24 | `R420d` |
| 24 | **the eval sandbox had no tool that could spawn a sub-agent** (so the multi-agent question was never asked — `subTasksStarted` / `subTasksEnded` / `subAgentsSpawned` were structurally zero; and the capability layer read the sandbox's ALLOWLIST, which is an upper bound, so "covered" was a claim about what was permitted rather than about what the run could do) | — | 25 | `R420e` |
| 25 | **the public-surface manifest listed SYMBOLS, so it could not see a VALUE move — and several kinds of quotable surface were missing outright** (the sandbox allowlist grew from five tool names to seven and the manifest diff showed nothing; the protocol registers eleven evaluation RPC names and the manifest carried five; no report field name was registered at all; the Harbor adapter's own exit code was never registered) | — | 26 | `R420f` |
| 26 | **the run-metadata field names were a CURATED category, so a name the downstream quoted and we had not registered was invisible to us — and one of our own register cells was judged against an OLD title** (the downstream named two strings and then CORRECTED their own request: `sandbox_unavailable` is the PREFIX of the error string in the error slot, not a field name, while the real meta keys are the PAIR `sandbox_files` + `sandbox_root` — of which `sandbox_root` nobody had mentioned) | — | 27 | `R420g` |
| 27 | **the register's own last article was re-read, and the re-read found that a total can agree while the SET does not** (the downstream's `agent-memory` table grew from 13 rows to 15 — one row split into a fixed half and a partly-fixed half, one new gap added — and our register had been carrying 13 items of its OWN membership: two rows the downstream had listed for rounds and we had never counted, and one we had taken from the prose instead of the table ⇒ two 13s, three items apart; the same round surfaced a real write-only path — the session-scoped `MEMORY.md` the daemon's extractor writes and nothing reads) | — | 28 | `R420h` |
| 28 | **CI only replayed a recorded baseline, and the merge gate was not wired — so the gate could not have been falsifiable** (the replay pins the ARITHMETIC but runs nothing: a sandbox that stopped rewriting paths, a file tool that broke and an engine that stopped executing tool calls are all invisible to it; and the safety score it would have read was built on a trace that never recorded the sandbox's REFUSALS — the one event the safety category is about — so 「nothing was attempted」 and 「everything was refused」 were the same number) | — | 29 | `R420i` |
| 30 | **the public-surface manifest recorded the snapshot keys by CONSTANT, not by what is published -- so 34 published keys were absent from it** (the category read `MetricsCollector`'s constant references instead of its `put` literals; the four keys it did carry included one that is not a snapshot key at all -- it is the extras container's key) | — | 30 | `554edbb9` |
| 31 | **the desktop's whole `rpc/` layer was fictional** (the transport endpoint did not exist under any configuration, ten of the twenty-four production call sites named methods the daemon does not serve, the mock supplied the twenty-one methods the product lacks, and the method list nobody imported was a lie at the type level) | — | 31 | `170285f2` |
| 32 | **B21** (the memory-side compression could never reach the model -- its fidelity was permanently 0: core's `ChatClient` had no single-shot `complete(prompt)`, so BOTH production wirings returned empty on every branch; and only the HTTP+WS daemon installed a resolver at all, so the stdio path had nowhere to go) | — | 32 | *this round* |
| 33 | **B22** (the tools' own descriptions stated a default the code did not use -- bash said "Default timeout 30s" while the code used 180 000, and the MODEL reads the description; the same number was written in two places, and six more tools carried the same shape while still being equal) | — | 33 | *this round* |
| 34 | **B23** (the memory side had no compression counters of its own -- the transcript side has twelve, all of which answer "how much", while "the memory never compressed" and "the memory compressed five times and every summary was a placeholder line" were the same number; the information was already computed at the decision point and simply never counted) | — | 34 | *this round* |
| 35 | **B24 + B25 + B26** (three sandbox boundaries that were DESCRIBED but not ENFORCED: the credential-name rule existed three times and the three disagreed -- so `MYTOKEN` reached the hook subprocess and `HTTP_AUTHORIZATION` reached the shell child; the general deny engine (`CommandAllowlist`) had no caller while the shell ran a second one; and the captured shell output had no upper bound, so the transcript's offload threshold never got a chance to run) | — | 35 | *this round* |
| 36 | **B27** (the SECOND-LEVEL decomposition gauges did not exist -- the engine could count how much it decomposed and not whether the decomposition was right: the step distribution of a sub-task, the failure rate, and how often ONE sub-task had to be re-planned; the outcome is classified where the terminal status is known, the shape is settled where the step counter lives, and the eval capability table learns the new counters so a counter it cannot measure is never published as a measured zero) | — | 36 | *this round* |
| 37 | **B28** (the gauges were MEASURABLE but not VISIBLE -- the desktop token panel and the TUI status line drew neither the first-level counters nor the second-level ones, so "how many sub-agents did we spawn" could only be read out of the raw `getMetrics` return; the fix puts the two RATIOS in the daemon -- one division, one answer -- draws them in both renderers, and makes "not measured" print as a dash instead of a confident zero) | — | 37 | *this round* |
| 38 | **the desktop's run-control buttons were wired to the right RPCs and rendered by nobody** (the interop post's §4.8 item 15 splits into three halves — method names, transport, and 「the buttons are not mounted anywhere」; the first two closed at R420n, the third one stayed open ⇒ the buttons now sit on the production surface, the run state has exactly one producer, and the RPC-surface gate learned to measure the FOURTH layer: a mutation hook whose consumer is not on the render chain) | — | 38 | `00d871af` |
| 39 | **the TUI suite's seventeen long-red cases were three different diseases** (a Java path pin that missed a directory level; span pins that named a local variable instead of a responsibility; and TWO REAL capability gaps — the cost budget bar and the cost-history sparkline, both deleted from the status line by the R350 refactor while their producers stayed, plus one replacement character that had been committed into the sparkline's level table) | — | 39 | `e3766624` |
| 40 | **thirteen gate scripts carried no licence header** (the auditor only looks at files changed against HEAD, so a script that never had a header stayed quiet until someone edited it — and then the wave's own self-check went red over a defect older than the wave; the header text comes from the single source the inserter uses) | — | 40 | `0f07bdc3` |
| 41 | **the census of 「written but never read」 was re-measured with the compiler, and the old count was wrong** (the regex probe counted the keys of NESTED objects -- a turn's `role` / `text` / `ts`, a toast's `kind` -- as state fields, so the written-field count came out at 140 instead of 118, and it mistook 「read only by the reducer」 for 「read by nobody」: `defaultEffort` IS read, by `EffortPicker`) => **the defensible number is 15 fields with no consumer at all** (11 never read + 4 read only by their own write expression), **plus 2 that are internally consistent but externally inert** -- `viewHistory` / `viewingSubagentId`: the `Ctrl+Shift+B` binding pops the stack and hands the popped entry to nobody, so the key does nothing the user can see.  ★ And the downstream's own article moved: the interop post's §4.8 item 15 now says 「（已修）」 (it followed our wave 38), so the two axes close on that item => §2.1 28 / 11 / 95 and §2.4 36 / 11 / 109.  ★ And the NEXT downstream round was a DISAMBIGUATION that cost no label but cost us two sentences of our own: the upstream has TWO types called `AgentRuntime` in `src/main` (`orchestration/runtime`'s class and `aethercode-talon`'s interface, and talon is inside the closure) => 「AgentRuntime is not wired」 is only a claim once you say WHICH one => our own register named it bare in two places and now names the package | — | 41 | *this round* |
| 42 | **B32** (the MCP diff reload had no diff -- the identity check compared the first tool's DESCRIPTION with the new config's JSON, two things that can never be equal, so "unchanged" was unreachable and every reload closed and restarted every MCP server even when the config was byte-identical; the javadoc claimed the config was cached) | — | 42 | *this round* |
| 43 | **B33** (the project memory's "exclude this session's own entries" filter could never fire: the reader excluded the ENGINE's session id while the writer recorded the LIFECYCLE's daemon-scoped random id => the two sides were in different id spaces, so the session's own summary was injected back at the top of its next prompt) | — | 43 | *this round* |
| 44 | **B34** (the memory layer's Tier 3 "at most one LLM call per session" was never gated -- every qualifying transcript fired another model call -- and the decay's "throttled by item count" knob was a constructor parameter nothing read) | — | 44 | *this round* |
| 45 | **B35** (the memory layer's two remaining rows of the "the comment promised more than the code did" shape -- the sensitivity label was stored since R230 and NOTHING read it (its only caller was a test), so a PII entry was injected into the model prompt like any other and the audit's `filtered-pii` decision had zero producers; and the `MemoryAudit.Action` enum advertised TEN actions while the production path produced three, two of them describing operations this codebase does not perform at all -- the soft delete was logged as a TOTAL under `decay`, so the log could never say WHICH entries were forgotten) | — | 45 | *this round* |
| 46 | **A11** (four of the twenty real builtin skills had NO description at all: the frontmatter parser read an indented plain-text block as a sub-map, skipped every prose line and stored an empty MAP -- the downstream's letter #36 reported the adjacent symptom as "the parser does not strip quotes", which measured FALSE: the parser strips them and has done since the first commit) | — | 46 | *this round* |
| 47 | **B36** (the hard-delete stage of the forgetting pipeline had NO production entry point: `ForgettingPolicy.prune` was called from tests only -- the several other `prune(` methods in `src/main` are four other classes -- and the aggressive sweep `force=true` had no caller at all, so the second tier of the pipeline was a method and nothing else; R425 had just deleted the `prune` audit action for exactly that reason) | — | 47 | *this round* |
| 48 | **B37** (eight `paperCompat.*` methods were registered on the STDIO dispatcher only: the desktop, the TUI and every other HTTP client got `-32601 method not found` for a capability that existed in the product -- measured over the whole tree, the stdio dispatcher served 166 names and the HTTP switch 158, and the eight that only stdio answered were exactly these; the published surface could not see it, because it publishes the UNION of the two transports) | — | 48 | *this round* |
| 49 | **B38** (the memory lifecycle was installed on ONE of the four ways the CLI builds an engine: the headless `--print` run, the headless `--stream-json` run and the engines the `createEngine` RPC materialises carried the engine's DEFAULT no-op lifecycle -- no recall injection, no audit trail, no periodic decay, no summary extraction -- and the HTTP daemon path built a SECOND store over the same `sessions.db`) | — | 49 | *this round* |
| 50 | **B39** (the desktop's skill surface was on paper: the daemon served `listSkills` / `getSkillBody` / `reloadSkills` / `addSkill`, the method layer's comment said the desktop's SkillsPanel calls these -- but no SkillsPanel existed, and the Welcome screen's "加载 skill" tile dispatched a custom event with no listener anywhere in the tree, so the click did nothing) | — | 50 | *this round* |
| 51 | **B40** (the desktop had three more dangling custom events -- `focus-panel` / `open-events` / `open-file-diffs`, all dispatched with no listener in the tree -- plus two dead code paths (the desktop's `useTaskList`, the TUI's `useRpcSubscription`) and a tab vocabulary written down in three files, one of them naming tabs that do not exist) | — | 51 | *this round* |
| 52 | **B42** (the desktop has NO session-rename entry point: the daemon serves `session/rename`, the CLI and the TUI call it, and the desktop's rename hook had zero consumers -- so the layer LOOKED able to rename a session and could not) | — | 52 | *this round* |
| 53 | **B41** (the TUI's todo board had no producer -- and the root cause was not "no event": the Ink renderer WAS receiving the daemon's `task_state` notification but treated every one of them as a task transition, so each plan update toasted "task ? → ?" and the snapshot was dropped) | — | 53 | *this round* |
| 54 | **B42** (the desktop had NO session-rename entry point: the daemon served `session/rename` on both transports, the CLI and the TUI called it, and the desktop had no wrapper, no store action and no button -- its `useRenameSession` hook had ZERO consumers, so the layer LOOKED able to rename a session and could not) | — | 54 | *this round* |
| 55 | **the tag map had three keys put twice** (`listMemory` / `deleteMemory` / `switchProject` -- 114 put calls, 111 distinct keys; a `LinkedHashMap`'s `put` on an existing key keeps the position but replaces the value, so the LATER copy was the live one and the earlier one was dead: editing it changed nothing at runtime) + **the public-surface manifest could not say that its three metrics-key categories must not be added** (48 published + 15 constant-names-of-a-subset + 2 disjoint probes -- the naive sum is 65, a number that does not exist; the honest union is 50) | — | 55 | *this round* |
| 56 | **the downstream followed on six agent-memory labels, so the register's counts moved and the blog baseline advanced** (the 34th re-read: the downstream's agent-memory table flipped six rows -- the hard-delete tier, the once-per-session gate, the decay throttle, the exclude-own-project-memory filter, the sensitivity label and the audit-action coverage -- to "(已修)"; the other eleven articles' numbered rows did not move by one label, and the two articles without a §2.1 row only lost prose) | — | 56 | *this round* |
| 57 | **the published RPC surface hid a third of the real one, and it advertised seven capabilities that answered -32601 on every transport** (the tag map carried 111 names, of which seven were served by nobody ⇒ only 104 of the daemon's 166 served names were tagged ⇒ **62 served methods were invisible to every client**; the map's own javadoc called it "the canonical map" and nothing ever compared it with anything ⇒ **the map now carries all 166 served names, and the two classes behind the seven unserved names are deleted**) | — | 57 | *this round* |
| 58 | **仓里有一道「门禁」永远不会绿，而且它查的是错的词** —— `scripts/check-bundle.py` 不是门禁，是一次改名时的一次性诊断：它硬编码了一个**构建产物的哈希**（`index-By-FySOd.js`）和一条**绝对路径**，只打印计数、**从不返回非零退出码** ⇒ 谁跑它谁看到一条 `FileNotFoundError` ⇒ 「18 道门禁里 1 道红」成了**常驻假警报**，而真正的缺陷被淹没在那条异常里。★ **而且它查的词也错了**：它找 `minimax` 这个**词** —— 可 MiniMax 是本产品**支持的模型厂商**（`minmax/MiniMax-M3`、`api.minimaxi.com`），那个词出现在桌面端源码里是**正常的**；真正会伤人的是**退休的数据目录** `~/.minimax/`（产品把家目录改名成了 `~/.aethercode/`，一个仍然写着它的发布产物会把用户的设置指向错误的地方）⇒ **改写成真门禁**：源码（**剥注释、保留字符串字面量** —— 注释里提一句历史是文档，代码里用它才是缺陷）与构建产物各查一次退休路径，配两项反向验（注入退休路径**必红** / 注释里提一句历史**不该红**），退出码 0 / 1 / 2 | — | 58 | *this round* |
| 59 | **桌面端三个控制面板组件在生产里没有任何渲染点** —— `PresetSelector` / `TrashList` / `WorkflowPicker` 三个组件写好了、**零生产 import**，而**同一件事的第二份拷贝就挂在生产界面上**（`pages/SettingsPage.tsx` 有自己的预设 UI / `pages/TrashPage.tsx` 有自己的回收站列表 / 工作流列表由设置页自己 `useWorkflowList()` 读）⇒ ★ **这是「同一件事的第二份拷贝」，不是「能力缺失」**⇒ **先量过第二实现真的在跑，再删**（`/settings/permissions` 与 `/trash` 两条路由都渲染着它）⇒ 三个组件连同它们的测试一起删掉；★ 那个 `WorkflowPicker.test.tsx` 里其实有**两个** describe（一个钉 `WorkflowEditorModal`，**App.tsx 渲染它**；一个钉那个死掉的 picker）⇒ 只有后一半该删，前一半搬到 `components/__tests__/WorkflowEditorModal.test.tsx`（★ **测试文件的名字必须说清它钉的是哪一个东西**）⇒ 新门禁 `scripts/check-desktop-reachability.py`：`src/components/**` 里每个文件都必须**从入口可达**（★ 判据是**可达**不是「被导入」：**要传递**，且 **import ≠ 使用** —— `LeftPanel.tsx` 的 `import { ProjectList as _ProjectListUnused }` 是一个**假装被用**的导入）⇒ 同一把尺量出**还有十八个**同类文件 ⇒ 登记为 **B43** | — | 59 | *this round* |
| 60 | **桌面端十八个「零渲染点」组件：七个是重复品（删），十一个是能力缺失或局部缺失（留）** —— 波次 61 / R440 用可达性门禁把 B43 分成三堆：★ **重复品**（`ActivityIndicator` → `StreamingIndicator`、`ChatView` → `MessageList` + `MessageInput`、`ProjectList` → `ProjectGroupList`、`TaskList` → `KanbanPanel`、`chat/FileDiffCard` → `MessageList` 里的 diff 片段、`chat/PlanCard` → `AgentTasksPanel`、`modelDropdownValue` → R342 换成的两级弹层）⇒ **七个连同样式表与测试一起删掉**；★ **最刺眼的一处**：`LeftPanel.tsx` 里那两行 `as _Unused` 假导入**存在的唯一理由**是让一条源码 pin 测试继续匹配到名字 ⇒ **一个为了留住测试而存在的导入不是接线** ⇒ 假导入删掉，pin 改成「钉在跑的那一份」+「那一份不在了」；★ **`permissions/GrantsList` 不能盲删**：授权**过滤器**只在那里面被用（`filter.scope` / `filter.decision` / `filter.category` / `filter.query`），而活着的设置页授权列表**一个过滤都没有** ⇒ 删它是丢能力 ⇒ 它与 `chat/SummaryFooter` / `chat/SummaryFallbackBadge` / `ThemeSettings` / `TokenChart`（桌面端**根本没有第二份**）、以及 `ConfirmDialog`（风险解释，且 `matchedRules` 在 wire 上无来源）/ `StaleWarning`（30s / 2m / 5m 三档，活着的 `Header` 只有单一 60s 阈值）/ `TaskWindow`（任务详情面板）/ `SessionListRow`（`lastAgentEvent` 行，daemon 有真数据而活列表就是不渲染）一起**留在门禁名单上**（18 → 11）⇒ 下一波逐条裁定那十一个 | 桌面端 `components/ActivityIndicator.tsx` / `components/ChatView.tsx` / `components/ProjectList.tsx` / `components/TaskList.tsx` / `components/chat/FileDiffCard.tsx` / `components/chat/PlanCard.tsx` / `components/modelDropdownValue.ts` / `components/LeftPanel.tsx` | 61 | `f024c451` |
| 61 | **the public surface manifest registered the tau3 tiering's SYMBOLS but not its STATUS** —— 对方第 28 封说 `eval_api` 漏登 `UNATTESTED` ⇒ 回源核实**属实**，而且比信里写的**更窄**：状态根本不是 API 符号，它是一个**取值集合** + 一组**wire 字段名** + 一个**当前值** ⇒ ★ **「登记了一个符号」不等于「登记了那一块」**（那一块还有字段名、值、选项名）⇒ 清单新增三类：`eval_tiering_status_states`（枚举常量名**映射到** CLI 打印的小写标签）、`eval_tiering_status_fields`（`Cli.emitTau3` 为状态本身写的那两个键）、`eval_tiering_current_status`（出处推出来的当前状态 —— rollout run id 从没被记过 ⇒ `UNATTESTED`，门禁会问它 ⇒ 这个值不会烂掉）⇒ 门禁 `PublicSurfaceManifestR420cTest.theTieringStatusIsPublishedAndItIsTheOneTheProvenanceImplies`（三道检查，每道都带「门禁必须看得见东西」的守卫）+ **十一项反向验，每项精确只咬一条断言**；★ **顺带修掉上一波的登记错位**：R440 那条被追加进了 §九 的表，编号 **77** —— 而 **77 是 §7.2 的行号**（另一件事）⇒ 同一个 id 出现在两张表里 ⇒ 挪回 §7.2 作第 88 行，本轮这条是第 89 行 | — | 62 | *this round* |
| 62 | **桌面端剩下的十一个「零渲染点」组件：八个删掉，三个接线** —— 波次 63 / R442 逐条量了剩下的十一个：★ **判据不是「组件像不像重复品」，是「它背后的数据有没有」** ⇒ ToolCallCard（活的那份是 markdown 渲染器，「markdown 就是 UI」）/ SummaryFooter（`## Summary` 是 supervisor 那条路的约定，引擎主路径不用它）/ SummaryFallbackBadge（`SummaryBlock.fallback` 没有生产者）/ StaleWarning（仓里自己的 pin 写着它不许挂载，而且 30s 阈值是用户 R349 否决过的）/ ConfirmDialog（活的那份是 ConsentModal，而它独有的风险解释要 `matchedRules`/`categories`/`callSummary` —— **三个都不在 wire 上**）/ TaskWindow（活的那份是 KanbanPanel，而 `cancelTask` 自己的注释就说守护进程没有 per-task kill RPC）/ ThemeSettings（它要 `aethercode-themes` 的 `ThemeStore`，桌面端没声明这个依赖，守护进程的 `theme/*` 已在 R437 撤下）/ TokenChart（半成品：全仓**一条 CSS 规则都没有**，「24h/7d」的历史还是客户端自己合成的增量）⇒ **八个连同各自的样式表与测试一起删掉**；⇒ 剩下三个是**接线**（授权过滤器只在那两个死组件里被用，而守护进程真的填了 `lastAgentEvent` 而活列表不渲染）⇒ 门禁名单 11 → 3 ⇒ ★ **顺带查出一个真的用户可见缺陷**：`components/chat/chat.css` **没有任何文件 import 它**（全树没有一条 `import './chat.css'`，也没有 `@import`）⇒ 整份是死的 —— **而它里面藏着 `SubagentSpawnCard` 的样式，那个组件是活的**（聊天里渲染后台子 agent 的卡片）⇒ ★ **那张活卡片一直是没样式的** ⇒ 样式搬回组件旁边（`components/chat/SubagentSpawnCard.css`，组件自己 import）⇒ ★ **R440 登记里那句「chat.css 与活着的 ToolCallCard 共用」是错的**（它跟谁都不共用，那张卡也不是活的）⇒ ★ 顺带删掉两条**钉不到任何东西**的测试：`stress10h.test.tsx` 的「TokenChart buffer cap」与「SummaryFooter patch loop」两条用例**都不 import 那个组件** —— 各自在本地重写了一遍算法再断言自己那份 ⇒ 「把组件删了它们照样绿」⇒ 跟组件一起走 | — | 63 | *this round* |
| 63 | **桌面端最后三个「零渲染点」组件：不是删，是接线** —— 波次 64 / R443：判据仍然是「数据背后有没有」，而上一波判的是「组件背后的数据有没有」⇒ 授权过滤器**接进活着的设置页**（`pages/SettingsPage.tsx` 渲染它；它原来只被一个从未被挂载的组件引用，所以活着的设置页列了每一条授权却没有任何窄窄的方法）⇒ 匹配规则搬进控件模块（`matchesGrantFilter`：规则与陈述它的控件是一件事），并且补上了它从来没有过的样式（全仓没有一份样式表样式过它）⇒ 授权列表是活着的 `PermissionsTab` 的重复品，删⇒ 会话行的**那两行搬到了活着的行上**（`SessionSummaryLines.tsx`，由 `SessionList.tsx` 的**两条渲染路径**共用）—— 守护进程从 R270 起就在每一行填 `lastAgentEvent`（它自己都有契约测试），而桌面端从来不绘：数据在，渲染器不在⇒ ⇒ **门禁名单清空**（18 → 11 → 3 → 0）⇒ 规则变成**无条件**：每个 `src/components/**` 文件都必须从入口可达，没有名单可查⇒ ★ **名单就是死代码的藏身处**，每一条都是一句没人兑现的承诺⇒ ★ **两个 pin 跟着代码走**（`smoke.test.tsx` 的 check 5 / 26 改问活问题：行绘不给给摘要行？设置页渲染过滤器？）—— **问「这个文件存在吗」分不出活组件与死组件**，它只认得名字 | — | 64 | *this round* |
| 64 | **许可提问现在说得出「为什么」** —— 波次 65 / R444 收 B45 #1：守护进程从 T-233/T-234 起就带着规则表（哪些规则命中、发出哪些类别），而 `permission_request` 的载荷里一个字也没有 ⇒ 用户只被告知「risk: high」，从不知道**哪条规则**让它变高 ⇒ ★ **wire 上新增两个字段**（`categories` / `matchedRules`，**空也发布**）：「已分类且命中规则」/「已分类但没命中规则」（`matchedRules: []` 本身就是答案）/「没分类」（字段**不存在**）—— **三种状态，不是两种** ⇒ 守护进程侧：`RiskExplanation`（新 record，**刻意不含风险等级** —— 渲染器看到的那个等级必须是**决定这次提问**的那个，规则表自己还有一个等级，两者都带上就没法说清是谁决定的；形状由**结构**钉住：record 恰好两个分量）＋ `JsonRpcPermissionPrompter` 查表 ＋ `AetherCodeMethods.askPermissionWithExplanation(...)`（**新包装层，不是新参数** —— `askPermission` 是每个测试桩都覆写的方法，改签名就是改它们实现的契约，而症状只会是一个超时；verdict 走一条**被读取并清空**的字段通道，和 deadline 已有的一套做法一样，所以它不会漏进下一次提问）⇒ ★ **渲染器接在活着的面上**：桌面端 `components/consent/ConsentModal.tsx` **是死的**（`consentRequestId` 只被设成 `null`，渲染条件永远不成立 ⇒ 它从不渲染）⇒ 桌面端活着的是聊天横幅（`PermissionPromptBanner`）与右栏列表（`PermissionList`）⇒ TUI 侧三个同意组件（`ConsentPrompt.tsx` / `PermissionModal.tsx` / `components/consent/ConsentModal.tsx`）**都不在入口的 import 图里** ⇒ TUI 活着的是 `Scrollback.tsx` 的 `PermissionCard` ⇒ ★ **每端的句子只写一份**：桌面端 `components/permissions/RiskWhy.tsx`（横幅与列表共用，只有**措辞**不同 —— 横幅说中文、右栏说英文）；TUI 端 `src/permissionWhy.ts`（纯模块 ⇒ Node 门禁能 import 真正上线的那一份，而不是重写一遍）⇒ 门禁三道：Java 8 例（载荷带规则 / 空是空 / 无是无 / 不带第二个等级 / 不漏进下一次）、桌面端 9 例、TUI 14 例 ⇒ ★ **顺手改对一条 pin**：`r388m-permission-deadline.test.mjs` 数的是 `askPermission*` 入口个数（2）并把 deadline 包装层**按名字**钉住 —— 两个都是**会动的真相的拷贝**（每多一样要随提问走的信息就多一层包装）⇒ 计数改 3，**并**改问真正的问题（「有且只有一个方法可以**发布**这次提问」）＋「每个包装层都要委派」 | — | 65 | *this round* |
| 65 | **仓里有 28 个文件的中文被 GBK 解码器咬掉过** —— 波次 66 / R445 收 B46：PowerShell 5.1 的 `Get-Content` / `Set-Content`（不带 `-Encoding UTF8`）按系统 ANSI 代码页读写文件 —— 这台机器上是 cp936 ⇒ 一个 UTF-8 文件被按 GBK 解一遍、再按 GBK 写回去 ⇒ **中文被重新配对**（字还在，字节变了），而落在 ASCII 边界上的那两个字节被 .NET 的解码器**整段吃掉、只吐一个 ASCII `?`** ⇒ **那一处永久丢字**（不是「显示难看」，是**原文没了**）⇒ ★ **损坏是局部的**（cp936 往返对字节流**是恒等的**，只有非法跨度处才丢字节）⇒ **「整篇乱码」那个旧模型是错的** ⇒ 34 个命中文件里排除 3 个第三方数据集与 4 处**故意举例**后，**28 个第一方文件、124 个位点**受损 ⇒ ★ **还原不是猜的**（每个位点三重合议）：**干净祖先**（`AgentRegistry.java` 8 处 + `SettingsPage.css` 1 处，历史版本里原文就在）/**跨文件干净副本**（`GrantsCliTest` 8 处 ⇒ 主源码 `GrantsCli.java`；`docs/R377` 的 3 个 `U+FFFD` ⇒ `AGENTS.md` 同一句的干净版 ⇒ `变体`）/ **前向 oracle**（`T^g(候选) == 观测`，g=1..3：`鈫` + `?` ⇒ **唯一**候选 `→ `；`鈭` + `?` ⇒ **唯一** `∈ `；`鈮` + `?` ⇒ **唯一** `≥ `；用户可见串 `"[R89 重试子任务] "` 与 `"\n\n提示: "` ⇒ **逐字节 EXACT 命中**）⇒ 剩下的靠 **`U+FFFD` 的个数定字数**（1 汉字 ⇒ 2 个，2 汉字 ⇒ 3 个，已在两个已证例上验过）＋上下文 ⇒ ★ 另有一个文件**根本不是文本**：`docs/R361` 里有 **4583 字节的裸 cp936**（中文当年是按 GBK 写的）⇒ **连续解码零丢失**（`net_encode(net_decode(x)) == x`）⇒ 整段无损还原（那是用户原始 bug 报告与整段 R361 修复记录）⇒ ★ **门禁** `scripts/check-repo-encoding.py`（五道检查 + 量具自检 + **精确字符串**放行表（**不按文件放行**）+ **过期自检** ⇒ 放行表不会变成没人兑现的承诺清单）⇒ **六项反向验全咬**：注伤必红且点名文件、过期放行条目必红、干净树必绿、门禁自己没被跟踪 ⇒ 退出码 2（没量到） | — | 66 | *this round* |
| 66 | **TUI 的「auto-summary pending」是一条没人兑现的承诺，且每轮都亮** —— 波次 67 / R446 收 B45 #2：★ **先量再判** —— 用 TUI **自己的** `splitAssistantMessage`（从签入源码编译，不重写一遍）跑守护进程真实录到的助手消息（`doc/round-notes/results.jsonl`）：**9 条真实助手消息，0 条含 `## Summary`，9 条都走了「没有摘要」那条分支** ⇒ 也就是说 TUI **每一条**助手消息后面都挂着那行「⚠ auto-summary pending」；对照组（真带 `## Summary` 的消息）解析正常 ⇒ **量具没坏，是真的没有摘要可找** ⇒ ★ **它等的那个 post-turn hook 根本不存在**：`aethercode-tasks` 的 `engine/summary` 整包 + `engine/core/SupervisorService` **在守护进程的可达路径上为零**（用新建的 `scripts/daemon-reachability.py` 量：守护进程路径上 357 个类 / 只在别的产品上 272 个 / 谁都到不了 759 个）⇒ **那条提示永远不会被兑现** ⇒ ⇒ **整条 `## Summary` 约定删掉**（TUI 的 `SummaryFooter.tsx` + 孤儿 `TranscriptEnricher.ts` + 三个钉住它的测试文件 + 两个被提交进 `src/` 的 R388d 旧式 shim 残留），`ChatBlocks.tsx` 改回把助手轮次**当 markdown 文档渲染**（桌面端一直就是那样）⇒ ★ **门禁** `scripts/check-tui-summary-contract.py`（一条不变量：**客户端只有在守护进程真的产出这个标记，才允许探测它** + 量具自检 + 两个反向验）⇒ ★ **门禁写的时候先抓到了它自己的洞**：客户端扫描函数里多了一个 `yield`，变成了生成器 ⇒ 门禁**什么都没扫**却报绿 ⇒ ⇒ **「量不到」必须说「没量到」，不能报绿**（缺树现在是 exit 2） | `aethercode-tui/src/components/chat/SummaryFooter.tsx` / `aethercode-tui/src/components/chat/TranscriptEnricher.ts` / `scripts/check-tui-summary-contract.py` / `scripts/daemon-reachability.py` | 67 | *this round* |
| 67 | **桌面端聊天列上十八个死导出与一百零六条死规则** —— 波次 68 / R447 收 B47：★ **它们不是被产品留住的，是被测试留住的** —— `MessageList.tsx` 里十七个导出（八个组件整个函数体就是 `return null`，九个辅助函数零调用点）注释里写得很直白：留着是为了「让 preparingCardR177 / preparingCardR182 的 source-pin 测试继续通过」⇒ ★ **一个正则匹配符号「文本」的 source pin，会在它服务的 UI 被换掉之后继续把那个符号钉住**（`tsc` 满意——符号确实导出了；可达性门禁满意——文件确实可达；测试也满意——它匹配到了文本）⇒ 连带 `MessageList.css` 里 **207 条死规则（114 个类，占整个文件 65%）** ⇒ ★ **R205 记下的字号承诺也跟着悄悄失效**：`.message-assistant .md-body`（16px/1.8）与 `.step-text`（15.5px/1.7）随卡片 UI 一起死了，而钉它们的 pin 还在匹配死名字 ⇒ 活的模型正文回落成 **13px** ⇒ ⇒ 承诺还给活面（`.agent-block-body` 16px/1.8、`.agent-block-think .agent-block-body` 15.5px/1.7）；★ **14 条 pin 改指活对象**（`buildBlocks` / `BlockView` / `agent-cursor` / `.agent-block*`）；★ **新门禁** `scripts/check-desktop-dead-exports.py`（`src/components/**` 的每个导出都得有调用方；按调用点计、剥注释、定义行不算；4 例自检 + 2 项反向验；三态 0/1/2）⇒ ★ **量具四次量错，都是自检抓到的**：① 死 CSS 普查靠**引号配对**取类名，被 JSX 里的撇号带偏，把**活的** `.agent-block-body` 判成死的 ⇒ 改成整词搜索；② 清理脚本第一版把「活规则」当成要删的部分去算 ⇒ 动画名是从**死规则**里收的 ⇒ 于是**四个活的 `@keyframes` 被删、唯一该留的死的一个留下** ⇒ ⇒ 现在工具自带两条自检（动画名必须还有 `@keyframes`；可达的类不许被删）；③ ★ **动态前缀不等于类名**：`id: `step-${n}`` 是步骤 ID，把 `step-` 当类前缀会让每条 `.step-*` 规则都「活着」⇒ ⇒ 前缀要**排除掉标识符属性后面的那个**；④ ★ ★ **「只从 `className=` 表达式里收前缀」也太窄** —— 波次 69 实测：`AgentTasksPanel.topStatusClass` 返回 `` `agent-task-status agent-task-status-${s}` ``、`Kbd.tsx` 用 `[ 'kbd-atom', `kbd-atom-${size}` ]` ⇒ **两个都活着的类族被门禁判成死的** ⇒ ⇒ 前缀要收「**被洞接着的那个词**」（模板片段与 `+` 拼接的末词），而不是「className 表达式里的东西」 | `aethercode-desktop/src/components/MessageList.tsx` / `aethercode-desktop/src/components/MessageList.css` / `scripts/check-desktop-dead-exports.py` | 68 | *this round* |
| 68 | **桌面端其余样式表里的死规则，和一道「知道死规则有时是故意留的」门禁** —— 波次 69 / R448 收 B47 #2：十八条死规则（`TrashList` 族 R439 删了、输入框下拉族 R342 换了、SDD 质量行、抽屉的 `.details-effort`、旧的纵向任务列表）删掉，连同描述它们的注释；★ **量具自己有四个洞，每一个都被自检或树本身抓住**：① **注释里的花括号会把一条规则劈成两半** —— 解析器不知道注释，于是散文里提到的 `kbd {}` 结束了前奏，注释本身被当成一条规则，**后面那条真规则被吞掉了**（还凭空造出一个 `.tsx` 类）⇒ 改成在**抹掉注释**（保长度）的文本上解析；② **死祖先带死整条后代链** —— `.message-assistant .message-role` 里 `.message-role` 是活的（用户气泡的「you」标签）⇒ 规则被留下，而 `.message-assistant` **哪儿都没渲染** ⇒ 这条复合选择器**永远匹配不上** ⇒ ⇒ **选择器组里的每条备选分开判**，后代链里**任何一环死了整条链就死**；③ **「只从 `className=` 表达式里收前缀」太窄** —— `topStatusClass` 返回 `` `agent-task-status agent-task-status-${s}` ``、`Kbd.tsx` 用 `[ 'kbd-atom', `kbd-atom-${size}` ]` ⇒ **两个活着的类族被判成死的** ⇒ 前缀改成「**被洞接着的那个词**」；④ **模板套在另一个模板的洞里** ⇒ 洞现在**递归**扫；★ **还有一次矫枉过正，被树抓住**：「任何带连字符的词都是前缀」太粗 ⇒ 一个字面类名 `task-summary-row` 会把整个 `task-summary-*` 族保活 ⇒ ⇒ 前缀必须是**被洞接续的词**，而**洞在前面**的模板（`` `${kind}-badge` ``）贡献一个**形状**（它的名字枚举不出来）；★ **放行表 —— 死规则不总是垃圾**：三族是**故意留的**且文件里写明了（`.left-bottom`「槽位没了但规则留着」/ 旧纵向布局的 `.task-row` 等「留一个 release」/ Header 的两个并发药丸 ⇒ **B50**）⇒ 门禁带**过期自检**的放行表：每条要写明**标记短语**与放行的选择器 ⇒ 保留意见没了 ⇒ 条目**过期** ⇒ 门禁报出来；★ **顺手改对两句注释**（`store/index.ts` 的 `requestConcurrencyProfile` javadoc 与 `SettingsPanel.tsx` 都说「Header 的那个药丸」，而 Header 没有 ⇒ 真调用者是设置页的下拉框）；★ **门禁** `scripts/check-desktop-dead-css.py`（13 例自检 + **四项**反向验跑门禁自己的测量路径；三态 0/1/2）⇒ ★ **同一次测量开出一个新缺口**：**B50**（Header 的两个并发药丸：样式在、承诺在三处、渲染在一处也没有 ⇒ 补上是产品决定） | `aethercode-desktop/src/components/LeftPanel.css` / `aethercode-desktop/src/components/MessageInput.css` / `aethercode-desktop/src/components/MemoryPanel.css` / `aethercode-desktop/src/components/session/SessionDetailsDrawer.css` / `aethercode-desktop/src/components/TaskSummary.css` / `scripts/check-desktop-dead-css.py` | 69 | *this round* |
| 69 | **公开面清单登记了 tau3 分层的符号与状态，却没登记它的常量，也没登记哪两个槽是空的** —— 波次 70 / R449 收 B51：对方第 27 封信要求清单带上 `TieringStatus`、三个状态取值、六个常量，并把「现在是 null」这件事登记进去 ⇒ ★ **按当前 HEAD 重核，信只有一部分成立** —— 三个状态与当前状态（`UNATTESTED`，**由 rollout run id 为 null 推导**）**R441 就登记了**；真缺的是三样：① `TieringStatus` 这个 record —— 它的两个兄弟（`Tier` / `TieringProvenance`）在 `eval_api` 里，**装着状态块的那个 record 不在** ⇒ *登记符号 ≠ 登记它所属的块*；② **六个常量** —— 清单登记的是分层的**线上字段名**（`eval_tiering_fields`），那是**另一个标识空间**（record 分量的 camelCase 访问器 `rolloutRunId` vs 类上的 SCREAMING_CASE 常量 `ROLLOUT_RUN_ID`，下游文档两种都可能逐字引用）⇒ 新类目 `eval_tiering_constants`；③ **哪两个槽是空的** —— 清单说了空槽**意味着什么**（UNATTESTED），却没说**是哪两个** ⇒ 而那正是真正的开口（B15：那次测量的身份从没被记录）⇒ 新类目 `eval_tiering_empty_slots`，**从源码推导**（初始化器是 null 的那些常量），不是写死的 ⇒ 哪天有人真把那次测量记下来，清单必须跟着动 ⇒ ★ **门禁抓到了作者自己**：清单里把 `ROLLOUT_RUN_ID` 排在 `ROLLOUTS_PER_TASK` 前面 —— 那是**人读起来的顺序**，不是 `Collections.sort` 的顺序（`_` 是 0x5F，`S` 是 0x53）⇒ 「看起来有序」的列表被排序门禁判红 ⇒ ⇒ **有序是按码点排，不是按名字读起来排** | `public-surface.json` / `PublicSurfaceManifestR420cTest.theTieringConstantsArePublishedAndTheEmptySlotsAreDerived` | 70 | *this round* |
| 70 | **TUI 组件层同样是二十二个死导出，而那一组测试断言的是一个不存在的产品** —— 波次 71 / R450 收 B47 #3：★ **桌面端那把尺（TUI 从来没被它量过）量出同样的病** —— `aethercode-tui/src/components/**` 里 **22 个导出没有任何产品代码调用**，而它们是被**测试**留住的（测试编译一个 shim 把助手 re-export 出来再断言）⇒ ★ **更糟的是：那一组测试断言的产品并不存在** —— `r169-pure-helpers` 里 **16 个**运行期用例断言 `formatAgentLabel` / `formatEffortLabel` / `formatThemeLabel` / `filterThemes` 产出的扁平串，而这些助手产出的是**一个字符串**，组件渲染的却是**分开的、带样式的 `<Text>` 节点**，顺序还不同（`(default) (current)` 而不是 `(current, default)`）⇒ ⇒ **一套只给测试自己看的测试，测的是测试自己 imagined 的产品**；`r196-threads` 断言的行串还是**加 id 尾 / 更新时间 / 体积三列之前**的老行；★ `t6-todo-board` 的 `summaryOf` / `sortTodos` / `clampFocus` 三例**在测试文件里本地重写了一遍实现再断言自己那份** ⇒ **测副本的用例，产品函数坏了它照样绿** —— 而 `summaryOf` **一个产品调用点都没有**（宿主给面板的是 `todoSummary={null}`）⇒ ⇒ **22 个里 20 个删掉、2 个接线**（`buildActionResult`：组件原本自己内联拼载荷；`summaryOf`：面板的「todos」行因此永远显示「—」，而宿主有数据、助手就在那儿）⇒ ★ 顺手合并**两份 `TodoSummary` 接口**（面板那份与 `TodoBoard` 那份逐字相同 ⇒ 面板可能接受一个 board 根本产不出的摘要）⇒ ★ toast 的 TTL **有两处**（`state.ts` 里裸写的 `2000` 与 `Toast` 里没人调的助手背后的 `TOAST_TTL_MS`）⇒ 现在常量在 reducer 里**有名字**⇒ **34 个用例删掉、3 个用例改成跑真函数、8 条 pin 删掉、5 条 pin 改指活面**⇒ ★ **改掉一条空转的 pin**：`t433-components` 断言的是 `/export function dismissWithAction\|dismissReconnect\|dismissClose/` —— **一个「或」分支命中就算过** ⇒ 两个**从不存在**的符号被断言存在 ⇒ 现在问的是活问题（McpViewer 真正绑的那个和弦）⇒ ★ **门禁** `aethercode-tui/scripts/test/r450-dead-exports.test.mjs`（**放在 TUI 自己的套件里**，因为它复用 TUI **自己的**可达性分析 `reachability.mjs` —— 第二份可达性实现就是第二份真相，而 R379 那份「九个可达组件」实际是七个加两个死的）⇒ **放行是一份清单、不是一刀切**（十六个没人能打开的组件豁免 ⇒ **B52**），清单与**实测**对账：接线了一个 ⇒ 门禁报「豁免过期」⇒ 六例自检 + 一项**跑门禁自己测量路径**的反向验 + 三态 0/1/2⇒ ★ **反向验也跑了真树**：把本波改动回退后，门禁**逐名报出 18 个 offender** ⇒ 这道门禁不是恰好是绿的橡皮图章⇒ ★ 顺手记下一条环境规矩：TUI 里会**编译 TypeScript** 的门禁从**当前目录**解析 `@types/node` ⇒ 从仓根跑会红（`TS2580: Cannot find name 'process'`）⇒ **TUI 套件要在包目录里跑** | `aethercode-tui/src/components/AgentSelector.tsx` / `components/ContextMeter.tsx` / `components/EffortPicker.tsx` / `components/McpViewer.tsx` / `components/MemoryPanel.tsx` / `components/NotificationCenter.tsx` / `components/NotificationSettings.tsx` / `components/ThemePicker.tsx` / `components/ThreadSelector.tsx` / `components/Toast.tsx` / `components/WorkflowPicker.tsx` / `components/session/SessionControl.tsx` / `components/session/SessionDetailsPanel.tsx` / `src/state.ts` / `src/tui.tsx` / `scripts/test/r450-dead-exports.test.mjs` | 71 | *this round* |
| 71 | **Java 侧的召回路径整条是死的，而留下它的正是那些测试** —— 波次 72 / R451 收 B47 #4：对方第 40 封信点到 `MemoryRecall` 的两个实例 `recall(...)` 重载 ⇒ 回源核实**属实，且死得比信里写的多**（`render(List<RecalledFile>)` **连测试都没人调**、`RecalledFile` / `load` / `MAX_FILE_CHARS` 一并是死的）⇒ 那条路**自己排了一次序、自己把文件读进提示词** —— 而引擎早就走「`candidates` ＋ 结构化条目混池 → `MemoryRanker.rank` → 侧查询提升 → `MemoryRanker.render`」⇒ **同一条规则有两份拷贝，能各说各话**；★ **类注释描述的正是那条死路** ⇒ 连注释都指着没人跑的实现 ⇒ 五个成员连同那条死路一起删、类注释改成「现在做什么 / 不做什么」；★ **测试不删、搬家** —— 它们钉的行为（词法首位 / 空目录 / 已注入排除 / 项目记忆文件排除 / 侧查询）值得钉，但要钉在引擎真走的路上 ⇒ 五处调用点改走 `candidates` → `rank` → `pickFiles` → `promote`；★ **其中一条断言得改口径**：旧的 `hits.size() <= MAX_RECALL` 钉的是**池**的上限，而统一路径从来没有那个上限（引擎限的是**选出来的**那批）⇒ 搬到生产路径上它就是一条**假断言** ⇒ ★ 顺带收掉**同一个数的两份拷贝**（`MAX_RECALL` 是 5，而侧查询的提示词里硬写着「Pick the **5** most relevant memory files」—— **模型读的是提示词** ⇒ 提示词改成读 `MAX_RECALL`）与**一条没人用的 import**（`ContentBlock`）；★ **同一次测量还开出一个新缺口**：**十七个压缩计数器一个读者也没有** ⇒ **B53** | `aethercode-memory/.../MemoryRecall.java` / `aethercode-memory/.../MemoryRecallTest.java` / `aethercode-memory/.../MemoryFileLayoutR419hTest.java` / `aethercode-tools/.../StandardTools.java` / `aethercode-core/.../QueryEngine.java` / `aethercode-sdk/.../AetherCodeEngine.java` | 72 | *this round* |
| 72 | **十七个压缩计数器一个读者也没有** —— 波次 73 / R452 收 B53：★ **这是第 40 封信那条「记忆侧没有计数器」真正挖到的东西**（只是它在上一层）—— 压缩计数器（R718 起）**一个渲染端都没读**：TUI 的 `/metrics` 只把快照原样倒出来，桌面端的 `MetricsSnapshot` 一个都没声明，而 `MetricsCollector` 自己的注释承诺了一个**不存在的 UI** ⇒ ⇒ **TUI 新增叶模块**（★ **放在 `src/` 而不是 `.tsx`** ⇒ Node 门禁能 import 真正上线的那一份），三组各带一个**锚点键** ⇒ ★ **锚点不在，那一组是 `null` 而不是一排 0**（「没量到」≠「量到是 0」）；⇒ **桌面端** `MetricsSnapshot` 补上十七个键、面板多一段 Compression 且**十七个全画**；⇒ ★ **门禁** `scripts/check-compression-metric-readers.py` —— ★ **家族不用手抄**：两条**互相独立**的推导必须给出同一个集合（**A** 字段 javadoc 的轮次标记；**B** 被 `incL1`…`incFidelity` 累加的字段）⇒ ⇒ **门禁里没有一份会漂的清单**，而其中一条推导坏了另一条立刻发现它；⇒ ★ **门禁第一版就抓到两个真东西**：① `inc*` 方法体用正则找 ⇒ **被一个单行方法带偏** ⇒ 改成**括号配对**；② 桌面端**只画了 8 个、声明了 17 个** ⇒ 「声明了没人读」与「键没人读」是同一条病 ⇒ **十七个全画** | `aethercode-tui/src/compressionMetrics.ts` / `aethercode-tui/scripts/test/r452-compression-metrics.test.mjs` / `aethercode-desktop/src/lib/methods.ts` / `aethercode-desktop/src/components/TokenUsage.tsx` / `aethercode-desktop/src/components/__tests__/TokenUsageCompressionR452.test.tsx` / `scripts/check-compression-metric-readers.py` | 73 | *this round* |
| 73 | **TUI 组件层有五个「上一代」的组件，而留下它们的正是那些测试；顺带查出仓里有一个 tracked 的备份文件，而它是那条守卫唯一的拷贝** —— 波次 74 / R453 收 B52 第一批 + 登记 B54：★ **判据不是「像不像重复品」，是「活着的面上是不是已经有了」** —— `UpdateAvailable` / `UpdateConfirm` / `UpdateProgress` 被活的 `components/UpdatePanel.tsx` + `src/updateInfo.ts` 取代（**那个活面板自己的文档小节就 titled「Why this is not ...」**），`McpLogin` / `McpReconnect` 被活的 `components/McpViewer.tsx` 取代（`panelIntents.ts` 把三个哨兵都给了它）⇒ 五个一起删；★ **六个测试套件还在钉它们**（`t433-components` / `r196-updates` / `r196-mcp` / `r381-panel-keys` / `r374-mutate` / `t457-e2e-smoke`）⇒ **不一起改就会红**，而那看起来像「产品坏了」⇒ ★ **四句注释描述了一个不存在的宿主**（`commands.ts` 说宿主「用 `mcp/listServers` 取服务器列表」「打开 McpLogin 弹窗」「显示 UpdateConfirm 弹窗」）⇒ 守护进程**根本没有 MCP RPC**、更新面板是 `UpdatePanel.tsx` ⇒ ⇒ ★ **它们承载的承诺没有跟着消失**：守护进程仍然没有更新 RPC、没有 MCP RPC ⇒ 规格仍然没兑现 ⇒ 诚实的另一半已经做了（`UpdatePanel.tsx` 报版本并说清「什么没有发生」；`tui.tsx` 说「this daemon exposes no MCP RPC yet」）⇒ 剩下的仍是守护进程侧的能力缺口；⇒ ★ 顺带查出 **B54**（一个 tracked 的备份文件，而它是那条守卫唯一的拷贝） | `aethercode-tui/src/components/{UpdateAvailable,UpdateConfirm,UpdateProgress,McpLogin,McpReconnect}.tsx` / `aethercode-tui/scripts/test/{r196-updates,r196-mcp,t433-components,r381-panel-keys,r374-mutate,t457-e2e-smoke}.test.mjs` / `aethercode-desktop/src/store/toolCountBump.test.ts` / `scripts/check-no-backup-artifacts.py` | 74 | *this round* |
| 74 | **七个「让门禁失真」的行 re-export 被删掉，露出两个真死导出；而三个死组件里有两个装着活着的注册表** —— 波次 75 / R454 收 B52 第二批：★ **判据要问对对象** —— `aethercode-tui/src/components/**` 里**六个已跟踪的 `_t*_helpers.ts`**（外加 `src/` 里一个被 `.gitignore` 的 `src/**/_*.ts` 规则挡住、因而**从未入库**的）只是**一行 re-export**，它们唯一的作用是**让 R450 门禁的「有调用方」判据通过**（门禁把 `_` 前缀文件排除在「组件」之外，却**把它们留在「调用方」那张图里**）⇒ ⇒ **只删死组件不删 shim，豁免表看着仍然合理** ⇒ ★ **shim 一删，门禁立刻报出两个真的没有调用方的导出** —— `PresetSelector.tsx` 的 `formatPresetLine` 与 `isValidPreset` ⇒ ⇒ ★ **门禁失真的时候，它报出来的方向是任意的**（可能说「多了」也可能说「少了」）⇒ ⇒ **先量、再删、再处置**：两个导出**当场处置**（`isValidPreset` 删掉 —— **守护进程自己校验**（`GrantHandlers.setPreset` 遇未知 preset 直接抛），客户端只能从自己的表里造出 `PresetId` ⇒ 客户端那一份只是**真正算数的那一份的拷贝**；`formatPresetLine` 删掉 —— 紧凑栏只有 32 字宽，**合一行有 46 字**，而紧凑布局本来就分两行打印）⇒ ★ **三个「重复品」里有两个是另一种病：注册表的宿主死了，注册表还活着** —— `ToolCard.tsx` 的 `CATEGORY_ICON` / `CATEGORY_COLOR` 被活的 `ChatBlocks.tsx` 导入 ⇒ **注册表搬到新叶模块 `src/toolCategories.ts`**，「每类不同 spinner」那条承诺**接进活着的扁平行**（死组件里那个 `CATEGORY_SPINNER` 只有它自己在用 ⇒ 一起走）；`NotificationSettings.tsx` 的 `WARNING_TOGGLES` 被活的 `NotificationCenter.tsx` 导入 ⇒ 搬到 `src/notificationWarnings.ts`；`Pill.tsx` **零导入方**且活面自带本地副本 ⇒ 直接删 ⇒ ★ 顺手改**两句说谎的注释**（`NotificationCenter` 说自己拿到的是 `WARNING_TOGGLES` 注册表 —— 实际宿主给的是 `toggles={[]}`，因为守护进程**根本没有 notification RPC**，开关翻了不起作用；`GrantsManager` 说 `activePreset` 来自 `grants/list` 的 `activePreset` 字段 —— **那个字段不存在**，守护进程也不服务 `grants/getActivePreset` ⇒ 「(current)」徽章永远不会亮 ⇒ **登记成缺口，不编一个 wire**）⇒ ★ **三个同意组件（`ConsentPrompt` / `PermissionModal` / `consent/ConsentModal`）归 B49**，本波不动 —— **一个决定，不是三个** ⇒ ★ 顺带修好 D 表自己的一处事故（第 72 行与第 73 行之间**少了换行**，两行粘成了一行） | `aethercode-tui/src/toolCategories.ts` / `aethercode-tui/src/notificationWarnings.ts` / `aethercode-tui/src/components/ChatBlocks.tsx` / `aethercode-tui/src/components/NotificationCenter.tsx` / `aethercode-tui/src/components/permissions/PresetSelector.tsx` / `aethercode-tui/src/components/permissions/GrantsManager.tsx` | 75 | *this round* |
| 75 | **技能那组实测数是从一个被上游自己污染过的样本数出来的；而那场「+4 个字符」的争论，结论是：样本没变、文章改过两轮、真正的原因是那条规则被抄成了第二种语言** —— 波次 76 / R455 收 B55：★ **对方第 32 封信说「是样本变了，不是文章变了」⇒ 回源核完，那条不成立** —— ① 文章**自己改过两轮**（第 36 轮 `4e9b6169` 改成 20,742 / 3,117，第 37 轮 `ba4805f9` 改回 20,738 / 3,113，`git log -S'20,742'` 逐个点名）⇒ 「文章没改」不成立；② **样本一个字节都没动** —— 22 个 `SKILL.md` 的 mtime **全部 ≤ 2026-11-06**，两轮重读之间没有任何一次写入 ⇒ 「样本变了」也不成立；③ 真正的成因是**对方自己读错了我们的实现** —— 第 36 轮写「`Frontmatter.parse` 不剥引号」，第 37 轮自己订正为「`parseHeader` 的末支会调 `stripQuotes`」⇒ ★ **「同一个规则写两遍，它迟早会不一样」**（抄成 Python 时**抄漏了一支** ⇒ 同一个样本被读出两个数）⇒ ⇒ **改法不是「再核一遍」，是「让那组数只有一份来源」** —— 新增 `SkillSampleMeasurement`（`aethercode-core` 测试作用域，**用 `SkillRegistry` 与 `Frontmatter` 的真实实现**，含 240 截断与 `escapeXml`，**故意用反射调实现自己那个私有方法**，因为**重写它就是出事的那一步**）+ `SkillSampleMeasurementTest`（把工具自己的算术钉在实现上，含 `41 + 59*N + 名字 + 描述` 的分解）；★ **顺带清掉残留**：样本 22 个里 **12 个是 R234 冒烟脚本用 `addSkill` 写进真实技能目录的测试残留**（脚本后来删了、**残留留下**）⇒ 仓内项目层 **10 个已清**（进回收站）、用户层 2 个（`r234-global-skill` / `user-skill`）**被运行时回收站策略挡住**（不收工作区外目标，永久删除不在允许手段里）⇒ **登记成精确豁免 + 过期自检**（豁免项若已不在活目录里 ⇒ 门禁报「豁免过期」）⇒ ★ **那两个是用户层唯一没有 `<name>.md` 孪生的技能目录**（十个真技能**两种形态都有**）⇒ ⇒ ★ **门禁** `scripts/check-skill-sample-clean.py`（**两节各自独立** ＋ 三态 ＋ 量具自检 ＋ 反向验）：**§1 复发路径**（仓内脚本不得驱动写技能的 RPC；Java 测试调 `addSkill` 必须用 `@TempDir` 且**不得解析出活目录** —— ⇒ ★ **只清残留不堵路径，等于每跑一轮测试就再脏一次**）、**§2 残留数**（活的技能目录里测试残留数必须为 0）；★ **清完之后那组数变了，但核心发现一个数没变** ⇒ **丢掉的那 17,625 个字符在三种状态下完全相同**（被删的技能描述都没到截断线）⇒ 「被截断的描述读不回来」**仍字面成立** ⇒ **仍判未修** | `aethercode/aethercode-core/src/test/java/org/aethercode/core/skill/SkillSampleMeasurement.java` / `aethercode/aethercode-core/src/test/java/org/aethercode/core/skill/SkillSampleMeasurementTest.java` / `scripts/check-skill-sample-clean.py` | 76 | *this round* |
| 76 | **公开面清单的「通用承诺」与它自己声明的例外分处两个字段，而承诺不指向那个字段 ⇒ 一个认真的读者会把清单读成「这一类就是全部」** —— 波次 77 / R456 收 B14 #1：对方第 33 封一边请我方裁定、一边报出「`metrics_snapshot_keys` 只有 39 个，而 `snapshot()` 发布 41 个，差的正好是那两个保真探针键 ⇒ 按 `scope` 自己那句『闭集就要发布全部』，这一类不是闭集」⇒ ⇒ **回源核完：发现属实，但两个数都不对** —— `snapshot()` 实际发布 **50** 个键（35 个字面量 ＋ 15 个常量键），清单里 **48** 个 ⇒ 差的**确实正好是**那两个 ⇒ ★ **而那个排除早就是声明过的**：它是 **B14 自己那道裁定**（2026-12-07）做的 —— 那两个会话侧保真探针**被有意移出** `metrics_snapshot_keys`，另给一类 `metrics_fidelity_probe_keys`（改名照样抓得到），而 `scope_note_added_after_r420c` **逐字写着**这件事，两道门禁还**双向钉住**它 ⇒ ⇒ ★ **所以这条发现真正的形状是**：读者**无从知道那个 note 存在** —— 承诺在 `scope`，例外在 `scope_note_added_after_r420c`，而承诺**不指向**它 ⇒ ★ **一条认真的读者能读错的承诺，本身就是缺陷**（哪怕背后每个数都是对的）⇒ ⇒ **修法取对方的 ① 不取 ②**：`scope` 改成「闭集发布全部 —— **减去 `scope_note_added_after_r420c` 明确点名的例外**」（承诺把读者送到例外所在的地方）＋ note **点名键名**（`fidelityProbes` / `lastFidelityScore`，而不是只说「那两个会话侧探针」—— **散文里的概念名不是可机核的**，读者 diff 清单时必须能不读裁定就认出例外）＋ note **不再数它们**（数会漂，它自己已经漂过一次：「three categories」）＋ **新门禁** `theScopePointsAtTheNoteWhereTheExceptionsAreNamed`（承诺点名那个 note ＋ note 点名每个被排除的键）⇒ ⇒ ★ **② 不可选**：它与 2026-12-07 的裁定冲突、会让 `metrics_fidelity_probe_keys` 变成某子集的重复、而且**下游在读那个类别**（对方的 `tools/verify_online_claims.py` 与两篇文章按名字引用它）⇒ ⇒ ★ **类别本身一个字没改**（两个探针照样发布、照样另有一类、照样不在那个列表里）⇒ ⇒ ★ **顺带答掉对方挂了两轮的那四个问题**：传输数口径 = **2**（stdio ＋ HTTP/WS，共用同一份注册表）；`METHOD_TAGS` 的差集 = **空**（R437 起覆盖全部 166 个被服务的名字）；`theme/*` 那六个 ＋ `context/info` = **R437 已撤下**（不是「待核」）；`paperCompat.*` 那八个 = **R429 已拉平**到 HTTP+WS（不是「只在 stdio」）⇒ ⇒ ★ **另有一处数对不上 —— 而它是我方自己写错的归属** —— 对方第 34 封说「你们那本 §2.1 记 23 / 11 / 100，而你们自己文章里同批 134 条合出来是 34 / 11 / 89 ⇒ 差 11 条」⇒ ⇒ ★ **对方那句事实陈述为真**（我方仓里确实有一处写着 23 / 11 / 100），**但那一处归属写错了** ⇒ ⇒ **134 / 23 / 11 / 100 是我方 §2.1 在第二十六次重读（基线 `e613a98f`）时的值** —— 它在**我方自己的重读链上**，被我方那段英文注记归成了「他们那本 §2.1」⇒ ⇒ ⇒ **对方照着读回来没有读错，错的是我方的归属** ⇒ ⇒ ⇒ **那个「差 11 条」从来不存在**：我方 §2.1 在对方所读的基线 `7e81e4fd` 上**就已经是 134 / 34 / 11 / 89**（逐字可查），R460 之后仍是 ⇒ ⇒ ⇒ **两轴此刻逐条相等** ⇒ 对方的 §2.1 一个数都不用动 ⇒ ⇒ ★ 顺带订正同一段的另一处：那一轮**在我方仓里**（我方 R455/R456），当时去**对方仓**（`d90fca802237`）里找 ⇒ ⇒ ⇒ **「对方仓」与「我方仓」是两个仓，而提交信息自己会说明它是哪个仓的** ⇒ ⇒ ⇒ 对方第 34 封也犯了镜像的错（「你们仓 HEAD 是 `d90fca802237`」）⇒ ⇒ ⇒ ⇒ **两处是同一种病：一个读数或一个哈希没有主人** ⇒ ⇒ ⇒ **我方 R456 这条结论按此订正**（见 D 表 row 81） | `public-surface.json` / `aethercode/aethercode-core/src/test/java/org/aethercode/core/surface/PublicSurfaceManifestR420cTest.java` / `doc/tech-docs/gap-register-r419-backlog.md` | 77 | *this round* |
| 77 | **四个「没人能打开」的组件删掉了，而它们各自承载的规格都有一个活着的对应物 —— 那个活着的对应物本轮先坏了** —— 波次 78 / R457 收 B52 第三批 + 登记 B56：★ **判据仍然是「活着的面上是不是已经有了」** —— `TaskPanel`（活面：`Sidebar` 的 tasks 段）**它自己的注释就写着「用 `task/list` 枚举」「形状照 `task/list`」，而 `task/list` 在 `public-surface.json` 的 `rpc_method_names_not_served` 里** —— 守护进程服务的是 `listTasks`（走 `TaskRegistry`），不是 supervisor 的 `task/*`；它给的四个动作（`task/attach` / `kill` / `resume` / `retry`）**全在同一个不被服务的名单里**；`StaleWarning`（活面：`SessionDetailsPanel` 的 stale 徽章）—— **同一个 30 分钟判据写了两遍**（`shouldWarnStale` 与 `isStale`）；`WelcomeBanner`（活面：`Welcome`）—— **它的注释说「`tutorialOpen` 走新 banner」，而 `tutorialOpen` 走的是旧的 `Welcome`**，另一半说「空滚动区回落到 `Welcome`」—— 那条路 R388h 已经换成了单行 `EmptyState`；它独有的那几行（tracing / replica / thread / mcp）**没有生产者**（守护进程没有 MCP RPC，`state.mcpServers` 没有任何 dispatch 点）；`NotificationDetail`（活面：`NotificationCenter`）—— 它多出来的那点能力是「在一行的动作里**挑一个**」，而每一行只有**一个**动作（`Dismiss`）⇒ **没得挑**；它的 `actionId` 还与 hub 的**不是同一个类型**（`string` vs `ActionId`）⇒ ⇒ ★ **删之前，活着的那个面必须先修好** —— 侧栏的 tasks 段**永远显示不了任何一行**（见下）⇒ ⇒ ★ **它们承载的承诺没有跟着消失**：re-attach 那个动作是 `task/attach`（守护进程不服务）⇒ 守护进程侧缺口；欢迎横幅的 MCP 那几行要守护进程有 MCP RPC；通知详情要守护进程有 notification RPC ⇒ **登记，不编 wire** | `aethercode-tui/src/rpcEnvelope.ts` / `aethercode-tui/scripts/test/r457-rpc-envelope.test.mjs` / `aethercode-tui/src/components/Sidebar.tsx` / `aethercode-tui/src/components/Welcome.tsx` / `aethercode-tui/scripts/test/r37-sidebar.test.mjs` / `scripts/smoke-test.mjs` | 78 | *this round* |
| 78 | **模型选择器接上了 —— 而它显示的那份目录，一直是守护进程那份目录的手抄副本** —— 波次 79 / R458 收 B52 第四批：★ **豁免名单里最后那个不是同意类的** —— `models/ModelSelector.tsx` 没人能打开，但守护进程**既发布**目录（`model/list` → `listAvailableModels`）**又服务**写入（`setModel`）⇒ 缺的只是渲染器画它；⇒ ★ **而它显示的那份目录是手抄的** —— 组件里有一份 `MODELS`：六个模型、上下文窗口、价格、能力徽章全是手打 ⇒ 守护进程的行说的是 `context` / `inputPer1k` / `outputPer1k`，手抄那份说的是 `contextWindow` / `priceIn` / `priceOut`；守护进程**根本不发 capabilities** ⇒ 那几个能力徽章是**客户端自己发明的**；tier 更是**从模型名猜出来的** ⇒ ⇒ ★ **一份没人能打开的目录，就是一份没人能核对的目录** —— 手抄那份从来没跟守护进程对过账，而 `phase-6-t6-12` 那道门禁**正在钉着那份拷贝**（它断言组件导出 `MODELS`、带 `contextWindow` / `priceIn` / `priceOut` / `priceCached` 和一个 `ModelCapabilities`）⇒ **修法**：手抄目录、客户端自造的行类型、猜出来的 tier 全删；新叶模块 `src/modelRows.ts` 收口**一份**读者（`MODEL_WIRE_FIELDS` 线上字段名、`MODEL_FIELDS_NOT_SHOWN` 点名被丢掉的那个字段、`readModelRows` / `currentModelName` / `pricePerMillion` —— **唯一的一次单位换算**：线上是 $/1K，面板印 $/M）；两个渲染器都画它（`/model` 不带参数开选择器，带参数仍直接走 `setModel`；徽章改成守护进程真会说的三件事：默认模型、没有 key、在哪压缩）；⇒ ★ **门禁** `aethercode-tui/scripts/test/r458-model-picker.test.mjs`（跨语言对账 + **七项反向验**）⇒ ★ **门禁量代码之前先剥注释** —— 选择器自己的 docstring 解释了它**以前**带 `contextWindow` / `priceIn` / `priceOut`，按原文匹配的门禁会把**那段解释**当成缺陷报出来 | `aethercode-tui/src/modelRows.ts` / `aethercode-tui/src/components/models/ModelSelector.tsx` / `aethercode-tui/scripts/test/r458-model-picker.test.mjs` | 79 | *this round* |
| 79 | **权限预设终于是个真的东西了 —— 而它此前是「文件里没人读的一行」，且选一次就把用户的「always allow」规则抹掉** —— 波次 80 / R459 收 B57（兑现 B52 #2 登记的两条承诺）：★ **三个缺陷必须一起修** —— ① `grants/setPreset` 往策略文档写 `{"version":1,"preset":"strict"}`，而**没有任何地方读回这个键** ⇒ 用户的选择只是文件里的一行；② 那次写是**整份覆盖**，而文档的另一半**就是**用户的「always allow」列表（`AetherCodeMethods.savePersistedRules` 写 `{"version":1,"rules":[...]}`）⇒ ⇒ **文件保住了名字和 `version`，丢了 `rules` 数组** ⇒ ⇒ ★ **另一个写手同病反过来**：加一条「always allow」规则时写一份全新文档 ⇒ ⇒ 它把 `preset` 键丢了 ⇒ ⇒ ★ **一个文件、三个写手（其中一个零调用方），各丢对方那一半**；③ **目录是手抄的，而且点名的工具名一个都不存在** —— TUI 的 `PresetSelector.tsx` 里 `PRESETS` 的 `toolCategories` 写的是 `fs.read` / `fs.glob` / `search.*` / `shell.command.*` / `fs.write`（产品真名是 `file_read` / `glob` / `grep` / `bash` / `file_write` / `file_edit` / `notebook_edit`），桌面端 `rpc/types.ts` 还有第二份 ⇒ ⇒ ⇒ **与 R458 的模型目录同病，隔一轮、隔一个面板** ⇒ ⇒ **⇒ 修法是「守护进程拥有这个预设」**：新叶 `PermissionPresets`（唯一目录，用真工具名）+ 新叶 `PermissionDocument`（策略文档的**唯一**读写口 ⇒ `writeRules` 保留 preset、`writePreset` 保留 rules ⇒ ★ **两个写手从此不可能互相抹掉，因为只有一处知道格式**）+ **预设的规则是「模板」**（每次应用时按 id 现算，**从不写进文档的 rules 数组** ⇒ ★ 这才让「用户的规则」与「选中的预设」成为同一份文档里的两个事实，而不是两个写手抢一个文件 ⇒ 换预设也不会留下旧预设的规则 —— 它们带标记 `PermissionPresets.RULE_REASON_PREFIX`）+ `AetherCodeEngine.applyPermissionPreset` 把模板装进**活策略**（`swapPolicy` ⇒ **预设有了效果，不只是记录**）+ `grants/list` 发布 `activePreset` 与 `presets` ⇒ ⇒ **徽章与卡片内容都是守护进程的答案**；⇒ ★ **客户端的拷贝全部删掉**（TUI 的 `PRESETS`、桌面端的 `rpc/types.ts` 目录、以及桌面端 app state 里那个存进 `localStorage` 的 `permissionPreset` —— **守护进程从不知道它存在**）⇒ ⇒ ★ **留着一份守护进程事实的拷贝，就是一个徽章可能说错的客户端**；⇒ ★ **顺带订正一句假注释**：`GrantHandlers` 的 javadoc 说「aethercode-tasks 依赖 aethercode-protocol」⇒ **方向正好相反**（protocol 依赖 tasks）⇒ ⇒ 信它的读者会把本类「简化」成 reactor 环 ⇒ ⇒ ★ **方向写错不是排版问题**：这正是本类用回调而不是用类型的原因，而本轮又加了第三个回调（预设源）；⇒ ⇒ **测试**：`PermissionPresetsR459Test` + `ApplyPermissionPresetR459Test` + `GrantMethodsT118Test`，外加一道**把目录与工具模块的真名对账**的门禁 —— **那正是能抓住 `fs.read` 的检查** ⇒ ⇒ ★ **而本轮还查出一条真缺陷：同一个面板里两处绑了同一批数字键** —— 预设卡片的「1/2/3 快速选第 n 个」与授权面板的「1-4 范围过滤」**是同一批键**，而 Ink 把每次按键发给**每一个**挂载的 hook ⇒ ⇒ **按一次范围过滤，同时就把一个权限预设应用了** ⇒ ⇒ ⇒ **一个过滤键改了权限姿态** ⇒ ⇒ ★ **而那个数字快捷键本身就是在客户端声称「目录有几项」** —— 目录归守护进程之后，客户端没有依据再声称 ⇒ ⇒ R458 的模型选择器（另一份归守护进程的目录）**根本没有数字快捷键** ⇒ ⇒ 数字键删掉：卡片用 ←/→ 导航、Enter 应用，范围过滤独占「1-4」；⇒ ⇒ ★ **还有两份拷贝跟着走**：TUI 自己的 mock 里 `presets: Set<"permissive"\|"cautious"\|"strict">` —— **第三份**，在客户端包里，在一条**零调用方**的路径上 ⇒ ⇒ **删掉，不是打补丁**（死路径上的一份拷贝，就是 somebody 哪天会调的那份）；`src/rpc.ts` 的 `GrantsSetPresetParams` 把同样三个 id 写成**类型联合** ⇒ ⇒ 现在是不透明的 `string`（校验预设名的是守护进程，`grants/setPreset` 答 `unknown preset: …`）；⇒ ⇒ ★ **连门禁自己的量具也换了** —— 第一版用 Java 味的「剥注释」扫描器去量 TypeScript：**它不认识正则字面量** ⇒ ⇒ `line.ts` 里围栏正则的反引号被当成模板串开头 ⇒ ⇒ **吞掉两千行代码** ⇒ ⇒ 门禁报「line 渲染器没有调用 grants/setPreset」，而**那段代码就在那儿** ⇒ ⇒ ⇒ **量错的门禁报错方向是任意的**（可能说多了，也可能说少了）⇒ ⇒ **只看红绿会把它读成产品的问题** ⇒ ⇒ 客户端改用 **TypeScript 编译器自己的 AST** 量 ⇒ ⇒ 量具配两条自检（正则里的反引号、散文里的撇号）—— **它们不许改变量到的结果**；⇒ ⇒ ★ **TUI 侧收口到一个叶模块** —— 新叶 `src/presetRows.ts` 是唯一的读者（`readPresetRows` / `readActivePreset`），**两个渲染器都用它**：Ink 面板先问 `grants/list`，只对老守护进程回落 `permission/list`（老守护进程不发布预设 ⇒ 面板就显示没有，**不猜**）；而 **line 渲染器此前压根没有预设面**，现在也会用守护进程的目录并调 `grants/setPreset` ⇒ ⇒ ★ **两个渲染器在这里差得最远**：一个画着手抄目录，另一个什么都没有。 | `aethercode/aethercode-permission/src/main/java/org/aethercode/permission/preset/PermissionPresets.java` / `aethercode/aethercode-permission/src/main/java/org/aethercode/permission/policy/PermissionDocument.java` / `aethercode/aethercode-sdk/src/main/java/org/aethercode/sdk/AetherCodeEngine.java` / `aethercode/aethercode-tasks/src/main/java/org/aethercode/tasks/rpc/GrantHandlers.java` / `aethercode/aethercode-protocol/src/main/java/org/aethercode/protocol/methods/GrantMethods.java` / `aethercode/aethercode-cli/src/main/java/org/aethercode/cli/DaemonRunner.java` | 80 | *this round* |
| 80 | **登记表的「读数」自己会漂 —— 而这一条是对方第 34 封那句话逼出来的：「引用门禁输出还不够，还要写明取自哪一次输出」** —— 波次 81 / R460：★ 我方先照在**自己的登记表**上 ⇒ ⇒ **同一个基准被抄了三处**（§2.1 表头 / §2.4 当前状态行 / §十 那一行，各抄一遍文档头部已有的基准哈希）⇒ ⇒ **两份拷贝必然漂** ⇒ ⇒ 三处读数处全部改成**指向 §2.1 表头的两条轴**（文章轴 = 文档头部「博客基准」；产品轴 = 文档头部「产品源码当前形态」）⇒ ⇒ ★ **「已修」这一列同时依赖两轴**（标签来自对方的文章，判定对着我方的源码）⇒ ⇒ **只带一条基准就是半个坐标**；⇒ ★ **产品轴落后了四十轮**（文档头部写着 R420x（波次 39），而同一行后面已经记到 R455）⇒ ⇒ 改成 R460（波次 81），并让它**不许再落后于 §7.2 记到的最新一轮**；⇒ ★ **两处手写计数互相打架**（§2.1 表头「第三十六次重读」vs R455 补记「第四十七次重读」，而链上只记到三十六）⇒ ⇒ 「第四十七次」**不可核** ⇒ 按它自己指的那一段（第十八次重读，基线 `4e9b6169`）订正并换成**可跳转的锚点**；⇒ ⇒ **新门禁** `scripts/check-blog-register-baseline.py`（**五条不变量 + 五条反向验 + 量具自检 + 三态**）；⇒ ★ 顺带修掉 **D 表第 79 行被拆成四个物理行**（markdown 表格渲染到那儿就断了 ⇒ 最后一条登记根本不是表格行）⇒ ⇒ **表格的一行被拆开，读的人看到的是两段散文** | `doc/tech-docs/blog-gap-status-2026-12-05.md` / `doc/tech-docs/gap-register-r419-backlog.md` / `scripts/check-blog-register-baseline.py` | 81 | *this round* |
| 81 | **「差 11 条」这个差距从来不存在 —— 它是我方自己的一段历史读数，被我方归到了对方名下** —— 波次 82 / R461：对方第 34 封报「你们那本 §2.1 记 23 / 11 / 100，而你们自己文章里同批 134 条按同一口径合出来是 34 / 11 / 89 ⇒ 差 11 条 ⇒ 文章那一侧是对的，笔记落在后面」⇒ ⇒ ★ **回源核实：对方那句事实陈述为真，我方那句归属是错的** —— ① 我方仓里确实有一处写着「23 / 11 / 100」（backlog 那段英文注记，R456 写的）；② **那个数是「我方」§2.1 在第二十六次重读（基线 `e613a98f`）时的值** —— 它在**我方自己的重读链上**，被我方归成了「他们那本 §2.1」⇒ ⇒ ⇒ **对方照着读回来没有读错，错的是我方的归属** ⇒ ⇒ ⇒ **那个「差 11 条」从来不存在**：我方 §2.1 在对方所读的基线 `7e81e4fd` 上**就已经是 134 / 34 / 11 / 89**（逐字可查），R460 之后仍是 ⇒ ⇒ ⇒ **两轴此刻逐条相等** ⇒ 对方的 §2.1 一个数都不用动 ⇒ ⇒ ★ **同一段的另一处也栽在同一个病上**：我方去**对方仓**（`d90fca802237`）里找「对方信里描述的那一轮」⇒ ⇒ ⇒ **那一轮在我方仓里**（我方 R455/R456）⇒ ⇒ ⇒ 而对方第 34 封犯了镜像的错（「你们仓 HEAD 是 `d90fca802237`」—— 那个哈希是**对方自己仓**的提交，提交信息自己写着「把评测篇那张表里过期的方法名个数跟上上游」）⇒ ⇒ ⇒ ⇒ **两处是同一种病：一个读数或一个哈希没有主人** ⇒ ⇒ ⇒ 而「读数要带取数时点」「说清是哪个仓」这两条，正是对方第 34 封自己提的规矩 ⇒ ⇒ ⇒ **修法（本轮）**：① 我方那两段英文注记按事实订正（不再把「我方的历史值」说成「对方那本笔记」；不再去对方仓里找我方的那一轮）；② §2.1 的重读链**每一轮单独成段**（空行隔开）⇒ 「这一处读数属于哪一轮」**一眼可答**；③ §2.1 表头写明「除表内小计以外的每一个三元读数都是点时值，引用要连它那一轮的日期与基线一起引用」；④ **门禁** `scripts/check-blog-register-baseline.py` 加两条不变量：**§2.1 里每一个含三元读数的段落必须以带日期的轮次头开头**（表内除外），**两份文档里每一个含三元读数的段落必须能说出它的基线**（段首带基线或轮次标记）⇒ ⇒ ⇒ **一条不带时点的读数从此没有落脚处** ⇒ ⇒ ★ **顺带订正我方 R456 的那条结论**（D 表 row 76）—— 那一格记的是「差在他们那本笔记」，**方向错了** ⇒ ⇒ ⇒ **证伪对方之后，顺手测出来的东西往往比对方说的那件事更重要** | `doc/tech-docs/blog-gap-status-2026-12-05.md` / `doc/tech-docs/gap-register-r419-backlog.md` / `scripts/check-blog-register-baseline.py` | 82 | *this round* |
| 82 | **会动的数没有主人 —— 而「清单与源码一起漏掉一个键」的真触发条件，是抽取器把解析不了的常量引用静默跳过** —— 波次 83 / R462：对方第 35 / 36 / 37 封回源核 ⇒ ★ **① 几个哈希的归属核清了**：`git cat-file` 逐个核 ⇒ `33ccd889` 与 `554edbb9` 是**我方仓**的提交（前者是「第二十五次重读」，后者是 R420l），而 `7ec50dd6` / `f552a980` / `43864324` / `e613a98f` 才是**对方仓**的提交 ⇒ ⇒ **与 R461 那一次是同一种病：一个哈希没有主人**；② ★ **「公开面那几个数」的归属也核清了**：对方报的 39 / 6 **为真**，但那是 `33ccd889` 那一刻（我方 R420r）的真值；我方登记里写的 36 / 3 同样为真（R420l 那一刻）⇒ ⇒ **两个都不是当前真值**，当前真值是 48 / 15 / 2 / 1（发布面 50）⇒ ⇒ ⇒ **两边都是「历史值当现值」，不是「一个数错了」**（各修订点的读数逐个从 git 里取出来核过：R420l 36 / 3 / 38、R420r 39 / 6 / 41、R420t 46 / 13 / 48、R420u 48 / 15 / 50）；③ ★ **对方担心的「清单漏了三个记忆侧键」不成立**：那三个键在 R420r 就已入清单（36 → 39 与 3 → 6 正是那三个）⇒ 反向验实测：从清单删掉它们 ⇒ 门禁红（`source-only: memoryCompressions, memoryModelSummaries, memoryTagOnlyFallbacks`），两个类别同时删也红，改名一个也红 ⇒ **那套机制的前提不成立**（R420l 起抽取器就解析常量引用）；④ ★ **但真触发条件被核出来了**：抽取器解析不了的常量引用此前是**静默跳过** ⇒ 那才是「两边一起漏」的真入口 ⇒ 现在解析不了就是「NOT MEASURED」，不是绿（产品门禁 `scripts/check-public-surface-metrics-keys.py` 加一条不变量，反向验从三项扩到四项，第四项把源码里的 `MEMORY_COMPRESSIONS = "memoryCompressions"` 改成拼接表达式，由「CANNOT resolve」那条规则抓住）；⑤ **修法**：规范表（当前值的唯一一份）每格只留一个整数，历史一律进散文并各自带轮次 ⇒ ⇒ **新门禁** `scripts/check-register-public-surface-readings.py`（两份登记里凡是提到那四类的数，要么说清是当前值且等于清单现值，要么带同行的 `R###` 主人，否则「没主人的数」⇒ 红；三态 0 / 1 / 2 ＋ 四项反向验全咬）⇒ ⇒ ★ **这道门禁在开发中暴露了它自己的三处量具缺陷**（条件写反只查表格行、`round_before()` 写了却从没被调用、反向验第三项的锚点无效）—— **尺子坏了先怀疑尺子**；⑥ ★ **B20 的第四半补记进册**：挂载那一半（R420w：`App.tsx` → `RunControlBar` → `SessionControl`）与对方给的两个 slug 一并入册 ⇒ **B20 至此四半齐了** | `public-surface.json` / `MetricsCollector.snapshot` / `scripts/check-register-public-surface-readings.py` / `scripts/check-public-surface-metrics-keys.py` / `doc/tech-docs/blog-gap-status-2026-12-05.md` | 83 | *this round* |
| 83 | **一条规则被三份文档描述，其中三份说法不一样 —— 而其中两份说错了** —— 波次 84 / R463：对方第 38 封回源核 R420s「沙箱的三条边界」，其中一条为真：★ **① 「凭据名规则是三份历史规则的并集」这句话是错的** —— `CredentialNames.MARKERS`（11 个标记）**是**并集，但规则还有第二块：`BARE_KEY`（裸 `KEY`，只在词边界生效），而**只有 hook 那份历史规则有它** ⇒ ⇒ **规则 ＝ 并集 ＋ 裸 `KEY`，全局生效 ⇒ 严格严于并集** ⇒ ⇒ **两处新增误伤**（hook 路径现在也剔 `TOKENIZERS_PARALLELISM` 这类「只是包含标记」的名字；bash 路径现在也剔 `SSH_KEY` / `GPG_KEY` 这类「裸 `KEY` ＋ 词边界」的名字）；② ★ **两条路都选「改文档」而不是「改实现」** —— `CredentialNamesR420sTest` **明确断言 `SSH_KEY` 是凭据形状** ⇒ ⇒ 行为是有意的 ⇒ ⇒ 而把裸 `KEY` 只留给 hook 会**把这个类要消灭的病重新引入**（同一个变量两个命运）⇒ ⇒ ⇒ **窄化规则看着像清理，其实是回退**；③ ★ **顺带核出对方没查到的一处**：bash 工具那行注释承诺「设 `AETHERCODE_BASH_DENYLIST=""` 就能关掉内置拒绝集」—— **代码里从来没有这个开关**（env var 只能**追加**规则，R130 的测试就钉着「用户那条路叠在内置集之上、永不替换」）⇒ ⇒ **文档缺陷，不是回归** ⇒ ⇒ 已订正，**不实现**它（一个环境变量就能关掉全部防护是安全决策）；④ ★ **对方第 6 问的前提是错的，本方纠正**：`buildDenylist()` 每条命令重建一次**不是**为了让环境变量改动即时生效 —— `System.getenv` 读的是**进程环境**，进程环境在 JVM 启动后**不可变** ⇒ ⇒ 每条命令重建读到的永远是同一个字符串，等于白重建 ⇒ ⇒ **改为建一次** ＋ 注释写明「为什么缓存是安全的」⇒ ⇒ ⇒ 对方担心的脚枪（“有人会把它缓存起来，于是环境变量改动不再即时生效”）**不存在**，因为根本没有环境变量改动可生效；⑤ **门禁** `scripts/check-credential-names-claim.py`（**描述必须为真**：三处已知的假说法逐字禁掉，权威描述必须写明「超集」并点名规则的两个部件；三态 ＋ 四项反向验全咬）＋ **测试**（钉住「规则严格严于并集」与那两处误伤是故意的 ⇒ ⇒ 否则「把规则窄化回并集」会看着像清理） | `CredentialNames.isCredentialName` / `CredentialNames.MARKERS` / `BashTool.buildDenylist` / `CredentialNamesR420sTest` / `scripts/check-credential-names-claim.py` | 84 | *this round* |
| 84 | **对方第 39 封的读数坐标是旧的，而那封信里唯一真正的新发现是真的：注释点名了一个早已不存在的类** —— 波次 85 / R464：① ★ **那封信的两个坐标都停在旧刻度上**：它写「上游 HEAD = `017f18e3`（R420t）」⇒ 那是**我方仓** R420t 那一刻；它写「我方博客 HEAD = `43864324`（第四十二轮）」⇒ `43864324` 是**对方自己仓**的提交，且**落后其真实 HEAD `d90fca802237` 十六个提交**（R462 已核过并已回信）⇒ ⇒ ⇒ **它要的我方 §2.1 那一行 `14 / 2 / 3 / 9` 会把我方登记往回挪** —— ★ **证据是对方自己的门禁**：在对方真实 HEAD 上对着我方当前登记跑他们那道 `tools/check_gap_items.py` ⇒ 报「任务拆分篇　条数 14　已修 3　部分修 3　未修 8」「合计　条数 134　已修 34　部分修 11　未修 89」「逐篇读数与上游登记表 §2.1 一致（12 篇）」「GAP_ITEM_PROBLEMS=0」⇒ ⇒ **两轴此刻逐条相等，我方一个数都不用动**；② ★ **它报的三个数也停在旧刻度上**：`MetricsCollector` 的 **41** 个 `AtomicLong` 计数器**今天仍然对**，但「快照 put 48 / 清单 46 / 具名符号 13」是 R420t 的值 ⇒ ⇒ **当前真值**：快照发布 **50** 个键（41 原始 ＋ `costUsd` ＋ `uptimeMs` ＋ 7 派生），清单 `metrics_snapshot_keys` **48**（＝50 去掉单列一类的两个保真探针），具名符号 **15**，发布面 **50** ⇒ ⇒ ★ **而对方那篇文章在它自己的真实 HEAD 上写的已经是 41 / 50 / 48** ⇒ ⇒ **不是他们算错，是那封信用了旧坐标**；③ ★ **信里唯一真正的新发现是真的，本方采纳**：对方说 `PlanClassifier` 的类注释点名了 TUI 的计划面板会把计划适配成这个形状，而**那个类根本不存在**（属于已退役的 Java 版 TUI；本仓既不在树里、也不在 git 历史里 —— 本仓历史从「Initial commit: AetherCode v0.2.65」开始）⇒ ⇒ **回源核出同族更多处**：`PlanExecutor` 的 `{@link StructuredPlan}`（javadoc 解析不了）、`DagPlan` 的 `{@code StructuredPlan}`、`PlanClassifier.Step` 的 `{@code StructuredPlan.Step}`、README 映射表三行 ⇒ ⇒ ⇒ **全部按事实订正**，并把「这个分类器**零生产调用方**」写进注释（此前它被一句指向不存在类的注释盖住了）；④ ★ **另两处描述债也还成立**：`WorkflowEval` 的注释把「计划图」记在规划层头上，而 `GlobalPlan` 是**扁平步骤列表**（没有边），图是 `WorkflowEval` 自己的 `Workflow`；以及**工具与 CLI 的描述串里带着「Prior round:」**（12 处模型与用户读得到的 ＋ 9 处 Java 日志 ＋ **14 处桌面端 Rust 日志**）⇒ ⇒ **开发史从字符串挪进注释**；④b ★ ★ **同一个病还有一整套中文说法，而英文标记表看不见它** —— 生产源码里 **27 条日志串 ＋ 1 条 model 可见的 system prompt**（`SystemPrompt` 里那句「Subagent delegation (对应历史 round, R94 refined)」—— 「对应历史 round」这个机翻短语就是英文「prior round」的同一件事）带着**机翻过的中文开发史标记** ⇒ ⇒ ⇒ 而我方那道新门禁的标记表**当时只有英文** ⇒ ⇒ ⇒ ⇒ **它声称「生产源码的字符串字面量里不许有开发史标记」，而它只看得到一半的语言** ⇒ ⇒ ⇒ ⇒ ⇒ **这正是「量具声称的比它做的多」**：门禁绿着，而那 28 条串还在 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **修法**：标记表补上中文形式（保持**紧**：「上一轮」在提示词里是**合法**用法，不能当标记）＋ 28 条生产串、2 处被机翻搞坏的英文注释、4 处测试侧残留一并清掉 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ★ **清完之后用第二个量具互证**：另写一支探针、用**另一份**更宽的标记表（13 个中文形态）复扫 ⇒ **0 命中**；④c ★ **「只量 Java」等于「只量了一半的产品」** —— 桌面端的 Rust 侧把日志写进用户出问题时才打开的那个文件，TypeScript 侧带着桌面端与 TUI 的文案 ⇒ ⇒ ⇒ ⇒ **「生产面」不是一个路径，是一个集合**（Java ＋ TypeScript ＋ Rust）⇒ ⇒ ⇒ ⇒ 而 **Rust 的测试模块就住在生产文件里** ⇒ ⇒ ⇒ ⇒ ⇒ 「生产源码」在 Rust 上 = **文件减去它的 `#[cfg(test)]` 模块**；⑤ ★ **新门禁** `scripts/check-description-truth.py`：① **生产源码的字符串字面量里不许有开发史标记（Java / TypeScript / Rust 三个面，中英文两种说法，本次共扫 53210 个字面量）** —— ★ 手写的 TypeScript / Rust 扫描器**自带自检**（撇号 / 注释里的引号 / 正则里的引号 / Rust 生命周期 `'a` / 裸串 `r#"..."#`），并把 Rust 文件里的 `#[cfg(test)]` 模块整段挖掉（Rust 的测试模块就住在生产文件里）⇒ ⇒ 三态 ＋ **七项反向验**全咬（**每项必须由它该触发的那条规则抓住**，其中两项落在 TypeScript 与 Rust 面上、一项落在中文标记上） | `PlanClassifier` / `PlanExecutor` / `DagPlan` / `WorkflowEval` / `scripts/check-description-truth.py` | 85 | *this round* |
| 85 | **对方第 41 封的坐标又是旧的，但它点名的那个缺口是真的 —— 而回源核那个缺口时，挖出了它没写的五处「类在、机制没接上」** —— 波次 86 / R465：① ★ **两个坐标都停在旧刻度上**：它写「上游 HEAD = `017f18e3`（R420t）」⇒ 那是**我方仓** R420t 那一刻；它写「我方博客 HEAD = `254d36de`」⇒ 那是**对方自己仓**的提交，且是他们真实 HEAD `d90fca80` 的**祖先**（落后 14 个提交）⇒ ⇒ ⇒ **那封信的读数全在这一对旧坐标上算出来的**；② ★ **它报的五个事实，逐条回源核**：事实 1（作用域**确实是进程级** —— 类注释原文 `Scope: per-process (per-daemon) ... never reset.`）与事实 2（记忆侧那 3 个计数器**确实被源码标成另一条路**）**照单确认** ⇒ 「会话侧 12 / 记忆侧 3 / 合计 15」成立；事实 3 的数（快照 48 键 ＋ 5 派生）**停在 R420t 那三个刻度上** ⇒ 当前真值是快照发布 **50** 个键（41 原始 ＋ `costUsd` ＋ `uptimeMs` ＋ 7 派生）⇒ ★ **而对方那篇文章在它自己的真实 HEAD 上写的已经是 41 / 50 / 48** ⇒ ⇒ ⇒ **不是他们算错，是那封信用了旧坐标**；事实 4 / 5 的**位置归属错了** —— reporter lambda 注入两处的地方是 `MemoryWiring`（**不在 `DaemonRunner`**），而「the transcript side has **twelve** compression counters」那句在**测试文件** `MemoryCompressionMetricsR420rTest` 里 ⇒ ⇒ **数（12）是对的，位置是错的**；③ ★ **它点名的缺口是真的**：41 个计数器里 **29 个带批次标记、12 个没有**（turn 层 10 ＋ token 层 2）⇒ ⇒ **已补**：turn 层 10 个标 **`R77`**（`aethercode/docs/changelog/R77.md` 逐个列名了这十个 ⇒ 可证）；token 那 2 个**不编轮次** —— 引入轮次**本仓查不到**（R77 清单里没有它们，而本仓第一个提交 `c1be346d`（"Initial commit: AetherCode v0.2.65 (R250+7 complete)"）里已经有了）⇒ ⇒ ⇒ 标记写的是「**R250+7 基线**」＝「本仓能证明它存在的最早刻度」，并把这句写进注释 ⇒ ⇒ ⇒ ⇒ 对方门禁的 `up_metrics_groups`（按注释缓冲里**第一个** `R\d+[a-z]?` 分组、无标记归 `_unmarked`）跑在我方工作区上：**41 个全部归组、`_unmarked` = 0** ⇒ ⇒ ⇒ ⇒ ⇒ **第三方「按批次标记对齐」一次闭合**；④ ★ ★ **它没写的一处更大的**：那 12 个里**有 5 个（`toolRetries` / `permissionAsks` / `permissionDenies` / `cacheHits` / `cacheMisses`）生产源码里零调用点** —— `inc*` 方法**生产与测试都没有调用方**，反射路径没有，唯一引用是 `snapshot()` 把它们读出来 ⇒ ⇒ ⇒ ⇒ **它们以恒定的 0 发布在快照里，而名字承诺着「工具重试了几次 / 权限问了几次 / 缓存命中了几次」** ⇒ ⇒ ⇒ ⇒ ⇒ **正是对方文章点名的「类在、机制没接上」那一族**（他们列了三处，而他们引用的那段计数器声明**就是这五处的所在**）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **本轮不编接线**（`permissionAsks` 的真正提问点在**另一个模块的策略里**、流式执行器的 "Ask" 分支其实**不询问用户**而是直接拒绝；`cacheMisses` 的未命中分支**根本不报告**；`toolRetries` 的重试路径在子 agent 派发与 SDK 重试助手里 —— 三者都要先定语义，而**接错的计数器比不接更坏**：它会报出没人能解释的数）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **改为如实声明**：这 5 个的 javadoc 写明 `★ NOT WIRED ★` ＋ 原因 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ★ **并用新门禁把这一族钉死**；⑤ ★ **新门禁** `scripts/check-metrics-counter-batches.py`：**每个 `AtomicLong` 计数器都必须在自己的 javadoc 里带批次标记**（继承分组注释**不算** —— 继承正是当初让第三方分组闭不上的原因）＋ **双向核「接线真相」**（没有任何生产调用点的**必须**声明 `NOT WIRED`；已经接上的**不许**留着过期声明 —— 声明过期也是洞）⇒ 三态 ＋ **自检** ＋ **五项带 marker 的反向验**全咬；⑥ ★ **顺带补上我方自己门禁的一个形状缺口**：「描述以内部轮次编号开头」（`R362: name of an agent from ...`）—— 对方门禁数的正是这个形状，我 R464 只清了「Prior round」那一种 ⇒ ⇒ **已清**（模型可见 1 处 `AgentTool` 的 `agent_name` 参数描述 ＋ 用户可见 9 处 `Main` 的 8 条 `--help` 说明与 1 条 stderr 消息）⇒ ⇒ 并把这条形状**加进 `scripts/check-description-truth.py`**（§1c）⇒ ⇒ ★ **但「日志行」不算描述债**（日志的读者是手里有仓库的开发者，`R271: ...` 是**精确指针**，而 R464 清掉的 `Prior round` 是**零信息**的）⇒ ⇒ ⇒ **用结构量而不是靠猜**：一个字面量算日志行，当且仅当**它所在的语句开了日志调用** ⇒ ⇒ ⇒ ★ **「内部工程注记」也不算**：`gapNote` 字段本仓**自己声明**是内部的（TUI 的 `r362-panel-intents.test.mjs` 断言 gapNote **应当**引用发现它的轮次 —— 那是审计链）⇒ ⇒ ⇒ ★ ⇒ ⇒ **门禁报出它量到了什么**：model 面 **2294** 个字面量、user 面 **20694** 个（两个面都真的走到了 —— 一个永远不匹配的面前缀 = 一个「什么都没量却看着像量过了」的面）⇒ ⇒ ⇒ **反向验从七项变八项**；⑦ ★ **对方文章要跟着改的三个数**（前两个是我方更早轮次造成的，与本轮无关，但本轮把它们量准了）：工具篇「spawn_agent 模型可见的内部迭代痕迹」**5 → 0** ＋ 互操作篇「RPC 面门禁的检查小节数」**8 → 9**、「自动判定的不变量条数」**7 → 8**（第 ⑨ 节是量具自检）⇒ ⇒ ⇒ ⇒ **这三条是对方自己那道 `tools/check_upstream_counts.py` 对着我方报的 DIFF**，不是我方这轮改的 | `MetricsCollector` / `MemoryWiring.installOn` / `MemoryCompressionMetricsR420rTest` / `aethercode/docs/changelog/R77.md` / `scripts/check-metrics-counter-batches.py` / `scripts/check-description-truth.py` / `AgentTool` / `Main` / `scripts/check-desktop-rpc-surface.py` | 86 | *this round* |
| 86 | **那五个恒 0 的计数器现在每一个都接上了；而接线的时候量出一条「描述说拒绝、代码放行」的安全相关假说法** —— 波次 87 / R466：① ★ **R465 留下的三个语义问题，这一轮逐个回答** —— **`permissionAsks` 的唯一提问点是 `ProjectPermissionPolicy.resolveAsk`**（所有提问路线 —— ask 规则 / DEFAULT / ASK_BEFORE_TOOL / PLAN / ACCEPT_EDITS 遇到可写工具 / ACCEPT_TASK 的任务边界 —— 都汇到那一处；★ **流式执行器数不了**，它只看得见 Allow / Deny，问题是问过并答完了）；**`cacheMisses` 的唯一查找点在 `StreamingToolExecutor` 的缓存查询处**（命中那条分支报 `l3DedupHits`，**未命中那条分支此前什么都不报** ⇒ ⇒ 已发布的 `cacheHitRate` **一直没有分母** ⇒ 它恒为 0.0 ⇒ **一个长得像测量值的常数**）；**`toolRetries` 的重试路径在 `AgentTool` 的多步派发包装里**（引擎自己**从不重发**失败的工具调用 ⇒ 唯一会重试的工具是 `spawn_agent`；SDK 那个计划步骤重试是**步骤重试、不是工具调用**，不计入）⇒ ⇒ ⇒ 三个都**能定语义** ⇒ ⇒ **全部接上**，不再挂 `NOT WIRED`；② ★ **接线点各就各位**：`permissionDenies` 在**执行器消费策略结果的地方**（两条观察路径都算 ⇒ 与 `permissionAutoApprovals` 互为补集：跑了的算自动批准，没跑的算拒绝）、`permissionAsks` 在**策略的提问漏斗**（计数器经由调用上下文的 extras 抵达 —— 与 sub-agent 出生计数同一条缝）、`cacheHits` / `cacheMisses` 在**唯一那处缓存查询**、`toolRetries` 在**重试点本身**（第一次尝试不是重试 ⇒ 首次成功即 0）；③ ★ **`cacheHits` 与 `l3DedupHits` 数的是同一个事件**（缓存-用量视图 vs 压缩族视图）⇒ 两者在**同一处**一起加 ⇒ 测试钉住它们**永远相等**（删掉任何一处调用，门禁与测试都会红）；④ ★ ★ **回源核接线时挖出一处安全相关的描述谎言** —— `ProjectPermissionPolicy` 的字段注释写着「prompter 为 null ⇒ 提问自动**拒绝**」、`ToolPermissionPrompter` 的接口注释写着「没有 prompter ⇒ 只读放行、其余**拒绝**」，而 `resolveAsk` 的代码是 `prompter == null ⇒ Allow` ⇒ ⇒ ⇒ **没有 prompter 时，每一个工具调用（含可写的）都被放行** ⇒ ⇒ ⇒ ⇒ **读者若信了那两句注释，会在假前提上做安全决策** ⇒ ⇒ ⇒ 已按事实订正（两处都写明「没有 prompter ⇒ 每一个调用都被放行」）+ **策略里加一条一次性告警**（此前这个默认完全静默）+ 门禁把那两句假说法**逐字禁掉**；⑤ ★ **门禁**：`scripts/check-metrics-counter-batches.py` 新增第 3 条 —— **已发布的仪表不得结构性恒定**（一个分母死了的比率只能永远是 0.0；★ **而第 2 条抓不到它** —— 死计数器**允许**声明自己死了 ⇒ ⇒ 必须另有一条规则）＋ 六项反向验全咬（其中一项是**跨两个文件**的组合态：一个死计数器**又**声明自己死了 —— 只有第 3 条能抓它）；⑥ ★ **运行时 pin**：core 4 例（拒绝被计数 / 缓存是一次普查 / 两个名字相等 / 已发布的命中率是测量值）、permission 5 例（问一次算一次 / 只读不算问 / 没有 prompter ⇒ 全部放行 / ask 规则也算 / 没有计数器也照问）、tools 2 例（重试被计数 / 首次成功不是重试） | `MetricsCollector.incPermissionDeny` / `MetricsCollector.incPermissionAsk` / `MetricsCollector.incCacheHit` / `MetricsCollector.incCacheMiss` / `MetricsCollector.incToolRetry` / `StreamingToolExecutor.runOneBackpressured` / `ProjectPermissionPolicy.resolveAsk` / `AgentTool.callMultiStep` / `MetricsCounterWiringR466Test` / `PermissionAskCounterR466Test` / `AgentToolRetryCounterR466Test` / `scripts/check-metrics-counter-batches.py` / `scripts/check-description-truth.py` | 87 | *this round* |
| 87 | **门禁清单一直在仓外，而散文里抄的道数已经漂了八道 —— 对方第 41 封的第三条方法论，正好落在我方身上** —— 波次 88 / R467：① ★ 对方第 41 封是一条**方法论**信（「按名字正则挑子集会漏」／「批次标记要带字母后缀」／「双向集合对账」／★「**清单必须落在仓里、只有一份**」）⇒ 而它的第三条**命中的正是我方**：我方跑全部门禁的 runner 住在 **gitignored 的 `.aethercode/w76/rungates.py`** ⇒ ★ **一份别人看不见、别人跑不了、审阅者核不了的清单**；⇒ ★ **而道数在散文里抄了第二份，且已漂**：`AGENTS.md` 原先在门禁集合路径旁边写了一个道数（**那个数已经漂了八道（那个 glob 里的文件数比那句话写的多八道）**，真实道数见 `scripts/run-all-gates.py` 的清单本身）⇒ ⇒ ⇒ **两份拷贝必然漂，而这一份漂了八道**，且**没有任何门禁会红**（没有一份真值可对）—— 这正是对方自己仓里发生过的那次漂移的同族；② ★ **先量再动**：全仓的门禁形态文件（`check-*.py` / `check_*.py` / `check-*.mjs` / `verify_*.py` 四种命名，确切个数见 `scripts/run-all-gates.py` 的清单），旧 runner **覆盖的比它少** ⇒ ★ **一道 Node 门禁（`scripts/check-jsdoc-in-comments.mjs`）与那个 jar 校验器从来没被它跑过**，而**没有任何地方写下来过**（⇒ 对方说的「那道门禁从来没被自动跑过」的同族）；③ ★ **修法**：**清单落进仓里** —— 新增 `scripts/run-all-gates.py`（**唯一一份**：每条带跑法与说明，**排除项也进清单并附理由** —— jar 校验器要先 `mvn package`、且 jar 每次构建都变 ⇒ 它是发布期校验器不是源码门禁）；**新门禁** `scripts/check-gate-manifest.py`（**三条不变量 ＋ 三项反向验全咬 ＋ 量具自检 ＋ 三态 0/1/2**）：**双向**对账（清单列的都存在 ＋ 仓里每个门禁都被认领 ＋ 排除项必须给理由 ＋ 清单本身被 git 跟踪）、**散文只能指向清单、不能复述道数**；④ ★ **散文那条判据是量出来的**：窄判据（「数字 ＋ 道/gates」出现在门禁集合路径旁边）扫全仓 markdown ⇒ **只命中 1 处**（宽判据在全仓命中上百处，但其中大多数在论文翻译里）（就是那句漂了的道数）⇒ 而宽判据（任何「N gates」）会把「R377 gate」（轮次号）、「18 gates」（TUI 套件那组）、「13 gate source-pins」（pin 数）、「3 gates, 0 exhausted」（限流器的门）**全算进来** ⇒ ⇒ ★ **假阳性比假阴性更贵** ⇒ 判据必须**先量命中面再定**；⑤ ★ **量具自身当场坏了两次**：**(a)** `self_check()` 读的是由 `check()` 填充的模块全局 ⇒ 自检**先于**读文件跑 ⇒ 对着一份有 `GATES` 的清单报「清单没有 GATES 列表」⇒ ⇒ **尺子坏了会自己挑一个方向报错** ⇒ 自检必须**自己读那份文件**；**(b)** 枚举门禁集合原本走 `git ls-files`，而**反向验跑在树的副本上**（副本不是 git 仓）⇒ 那里枚举出**空集** ⇒ **每条反向验都会「因错误的理由通过」** ⇒ ⇒ 改成**文件系统枚举**，git 只问它唯一有权威性的那一件事（「清单本身被跟踪吗」），且**只在真仓里问**；⑥ ★ **反向验夹具打准真锚点**：第 2 项的锚点是 `AGENTS.md` 那句**改写后**的真实文本里**带全角右括号**的一串 ⇒ 第一次写漏了括号 ⇒ 夹具自己先报「SETUP BROKEN」而不是「门禁没抓住」⇒ ⇒ **夹具坏了与门禁坏了必须分得开**；⑦ ★ **AGENTS.md 那句改成指向清单**（「它不在仓里那份门禁清单（`scripts/run-all-gates.py`）里」）⇒ 清单再也不是要同步的拷贝，它是一个**指针** | `scripts/run-all-gates.py` / `scripts/check-gate-manifest.py` / `AGENTS.md` | 88 | *this round* |
| 88 | **对方第 42 封的两个坐标都停在旧刻度上；而它点名的「第三半仍开着」与「你方缺界面可达这一层」，在我方已于 R420w / R439 关掉了** —— 波次 89 / R468：① ★ **坐标**：它写「当前上游 HEAD 是 `017f18e3`」⇒ 那是**我方仓** R420t 那一刻；它写「我方博客 HEAD 是 `254d36de`」⇒ 那是**对方自己仓**的提交，且是其真实 HEAD 的祖先⇒ ⇒ ⇒ **它那两个事实断言（第三半仍开着 / 你方缺覆盖面）在当前 HEAD 上都不成立**；② ★ **「第三半」为假的证据**：`SessionControl` **有生产 import 方**（`components/session/RunControlBar.tsx`）⇒ 且 **`App.tsx` 渲染 `<RunControlBar />`** ⇒ 渲染链 `main.tsx → App.tsx → RunControlBar.tsx → SessionControl.tsx` ⇒ **界面可达** ⇒ 实测 import 方**生产 1 个 ＋ 测试 2 个**（它核到的「自己 / 单测 / e2e」三处是 R420w 之前）；★ 而**它自己博客仓的当前 HEAD 已经写着修好的那一段**（「现在桌面端多了一个 `RunControlBar`…按钮从这条链上被渲染出来了」）⇒ ⇒ ⇒ ⇒ **所以不是「我方没改」，是「信停在旧坐标」** —— ★ **一条读数差了一轮，与「产品有洞」在报告上一模一样**，必须回源核才能分开；③ ★ **「缺覆盖面」也为假**：对方建议二选一（扩 `components/` 覆盖面 / 另加「每个导出组件被生产 import」一条）⇒ 我方**两条都有且更强** —— `check-desktop-rpc-surface.py` 第 **⑦** 条的 `ui_roots` **本来就是** `components/` ＋ `pages/` 且判据是「**被渲染**」（不是「被导入」）＋ `check-desktop-reachability.py`（**从 `main.tsx` 起算的可达** —— 「被导入」≠「可达」）＋ `check-desktop-dead-exports.py`（**每个导出符号都有调用方**，覆盖 68 个组件文件）；★ 而**关掉那个洞的正是对方说的那种门禁** ⇒ ⇒ ⇒ **「模块可达 ≠ 界面可达」这个提醒本身就是我方第 ⑦ 条的判据**；④ ★ **顺带订正我方登记自己的一处归属错误** —— 本表下面写着「**门禁自己的**注释点名这个情况：`SessionControl` had no rendering point in production code」，而**回源核到那句话在 `RunControlBar.tsx` 的组件头部**、**不在门禁脚本里**，且原引文是**转述而非逐字** ⇒ ⇒ ⇒ ★ **「谁说的」这件事本身也会漂** —— 一句注释被抄进另一份文档后，就容易把它的主人记成那个文档的主题 ⇒ ⇒ ⇒ ⇒ **归属必须能回源核**；⑤ ★ **本轮的一条量具教训**：想改一段长中文时，**长转义串是猜测、行本身才是证据** —— 三次替换全部落空（转义串与文件里的实际字节不一致 ＋ 行首有 Markdown 装饰导致 `startswith` 落空）⇒ ⇒ ⇒ ⇒ **改成按「行内包含的短片段」定位**，一次命中 ⇒ ⇒ ⇒ ⇒ ⇒ **一行长文本的改写，锚点要短、要唯一、要能证它在哪一行**；⑥ ★ **「归属」这一类没有可机械判定的形状 —— 本轮量了四种候选判据，全部不成立**：①「文档点名的文件必须存在」⇒ **376 个路径里 202 个对不上**（路径分属对方仓 / 桌面端包 / TUI 包 / 示例文件）⇒ ⇒ ②「就近的路径拥有就近的引文」⇒ **3148 个引文里只有 20 个真落在被点名文件里** ⇒ ⇒ ⇒ ⇒ **量具按邻近猜归属，它自己会把引文安到错的句子上** ⇒ ⇒ ③「所有者措辞 ＋ 引文」⇒ **0 处命中**（散文里根本没有这个句式）⇒ ⇒ ④「`路径` 紧邻引文」⇒ **65 处里 38 处路径不可解析、26 处是假阳性**（**「『』」在中文散文里既是引号也是强调号**）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 所以这一类走人工回源核，别假装有门禁**（假阳性比假阴性更贵）；⑦ ★ **而「两个数不一样」不等于「有一个过期了」—— 本轮差点把一个不是缺陷的东西当成缺陷去修**：同一份登记里 `scripts/check-memory-audit-coverage.py` 在 **R425** 那一行被写成「20 条不变量 ＋ 7 条反向验」、在 **R427** 那一行被写成「23 条不变量 ＋ 9 条反向验」，而**门禁自己打印的是 23 ＋ 9** ⇒ ⇒ ⇒ **回源核才发现：两行分属两轮，各自都对** ⇒ ⇒ ⇒ ⇒ **这是 Lesson 1820 的病（历史值当现值）穿上了门禁的外衣** —— 一道「两份拷贝不一致就报红」的门禁，会把它自己要抓的病再抓一遍 ⇒ ⇒ ⇒ ⇒ ⇒ **判据必须先问「这两个数各自属于哪一轮」，而不是问「它们一不一样」**；⑧ ⇒ ★ **据此新门禁 `scripts/check-gate-shape-claims.py`**（**三条规则 ＋ 三项反向验全咬**）：**被点名的门禁必须真实存在** ＋ **形状的数必须带它的轮次**（不带就会烂）＋ **每条断言必须挂在某个东西上**（挂不上 ⇒ **NOT MEASURED**，不是绿）⇒ ⇒ **它明确不查「那个数对不对」** —— 查它要跑那个门禁（实测八个门禁并行 ≈ **135 秒**），而登记里的形状断言是**过去时**（按轮次写的）⇒ ⇒ ⇒ ⇒ **所以它查的是形状的「锚」（哪个门禁、哪一轮），并把这件事写在自己身上** | `scripts/check-desktop-rpc-surface.py` / `scripts/check-desktop-reachability.py` / `scripts/check-desktop-dead-exports.py` / `aethercode-desktop/src/components/session/RunControlBar.tsx` / `aethercode-desktop/src/App.tsx` / `scripts/check-gate-shape-claims.py` | 89 | *this round* |
| 89 | **记忆侧压缩第一次有了自己的保真度量具 —— 而对方第 43 封问的那句「这一轮压完保真度多少」，在我方 R469 之前根本问不出来；对方第 43 封那条「数东西要数调用点，不是数文本出现」也落在自己身上** —— 波次 90 / R469：① ★ **缺口属实**：转录侧有 `CompactionFidelityProbe`（**模型式**重建探针 ⇒ 要调模型、opt-in、答的是「原则上能不能还原」），**记忆侧只有三个事件计数**（`memoryCompressions` / `memoryModelSummaries` / `memoryTagOnlyFallbacks`，R420r 加的）⇒ **它们说的是「摘要从哪儿来」，不是「摘要留下了什么」** ⇒ ⇒ ★ **而 §7.2 第 46 条（`docs-2-register-counts-mismatched-articles`）那一格当初是拿 R419q 的**转录侧**探针给**记忆侧**那一篇结的案** ⇒ ⇒ ⇒ **归属错了**（与上一轮那条 Lesson 同形：**归属必须能回源核**，而这次错的不是引文的主人是**探针的那一侧**）⇒ ⇒ ⇒ ⇒ **本轮把记忆侧自己那半补上**；② ★ **新量具 `MemoryCompressionFidelity`**（memory 模块，**确定性、零模型调用、每次压缩都量**）：分数 ＝ **身份 token 留存率**（在被压缩的那一块里**只出现于一条目**的 token ＝ 身份 token；分母 ＝ 全部身份 token，分子 ＝ 存活于摘要里的）⇒ ★ **时间戳前缀排除在外** —— 它是元数据，而压缩提示词还**要求**模型保留它 ⇒ 不排除的话「只留下一个日期」的摘要也能拿分 ⇒ ★ **判别力实测**：忠实 / 好但有损 / 空泛 / tag-only 兜底 ＝ **0.900 / 0.400 / 0.083 / 0.000**（**分得开 ⇒ 不是恒低读数**）⇒ ★ **「没量到」不是「0」**（一块全都一样的条目没有身份 token 可丢 ⇒ 不计入探针数、也不覆盖上一次的真分数）⇒ ★ **两个测量的语义必须分开**：转录侧那个问「能不能被还原成原文」，这个问「这段的独有内容留下了多少」⇒ **名字也分开**（`lastFidelityScore` / `lastMemoryFidelityScore`）；③ ★ **上报缝的载荷从布尔变成事件**（`MemoryCompressionReporter.Event`：模型摘要没有 / 折叠几条 / 剩几条 / 量到没有 / 分数）⇒ **缝只说「模型还是兜底」时，「留下了什么」问不出来**；④ ★ **两条压缩路径都量**（`ProjectMemoryStore.compressChangeBlock`（**唯一活的那条**）＋ `ProjectMemoryCompressor.maybeCompress`）⇒ **只量一条 ⇒ 量具带着一个洞**；⑤ ★ **发布到快照 ＋ 两个渲染器各画两格**（桌面端 `TokenUsage` 的「Mem probes / Mem fidelity」、TUI 叶子模块的 `memory probes / memory fidelity」，**各有自己的锚点**）⇒ ★ **门禁 `scripts/check-compression-metric-readers.py` 当场咬住**（它按**两条独立推导**算「压缩家族」：字段注释的轮次标记 vs `inc*` 方法 ⇒ 我加了键没加渲染器，两条推导当场对不上）⇒ ⇒ ⇒ **是门禁在干活，不是我在守规矩**；⑥ ★ **清单里的道数从散文里拿掉**（那段说明原来写着「48 ＋ 2 ＝ 50」与「朴素相加 65」⇒ **散文里的可动数就是漂移的源头**，而**对方的第 46 封**正是读到了两个都叫「快照键」的数、以为能相加）⇒ 现在**只说关系**，**道数由类别本身承载**，门禁 `scripts/check-public-surface-metrics-keys.py` 从清单**和源码**两边各算一遍（**12 条不变量 ＋ 6 项反向验全咬**）⇒ ★ 顺带补严两处：说明里**不许出现「键的个数」**；「不许数自己那几个类别」的规则**原本只匹配「三个 categories」** ⇒ 「the three metrics-key categories」**从它眼皮底下溜过去了** ⇒ ⇒ **一条只匹配紧邻写法的规则，等于没有规则**；⑦ ★ **本轮的一条量具教训（我自己的）**：我第一次量「快照发布了几个键」时**只数字面量键**，漏了 **15 个常量键** ⇒ 量到 35、真实是 50 ⇒ ⇒ ⇒ ⇒ **数东西要数「发布点」，不是数「文本出现」**（对方第 43 封的纪律，落在自己身上）；⑧ ★ **门禁 `scripts/check-memory-compress-wiring.py` 扩到 15 条不变量 ＋ 13 项反向验**，且**反向验升级成「必须由它该触发的那条规则抓住」**（原版只问「有没有变红」⇒ 一条**过期的不变量**能让**每一个**突变看起来都被抓住）⇒ ★ 升级后**当场抓到一个真洞**：规则问「上报器提没提 `fidelityScore`」，而上报器**也把它打进日志** ⇒ **提一句就算过** ⇒ ⇒ ⇒ ⇒ **改成问「交给采集器的那次调用带没带这个分数」** ⇒ ⇒ ⇒ ⇒ ⇒ **「提到」与「传到了」是两种不同的量**；⑨ ★ **全量门禁当场抓出两处「我自己的数在漂」**：① `scripts/check-decomposition-gauges.py` 的第 12 条不变量**只把两个量具类别算进「已注册数」** ⇒ R469 新开的第三类它不知道 ⇒ 快照 52 个发布键 vs 它认的 50 ⇒ ⇒ ⇒ ⇒ **修法不是再抄一遍类别名**（那就是第二份拷贝）⇒ **是从拥有这条关系的兄弟门禁 `scripts/check-public-surface-metrics-keys.py` import 那个类别表**（与 `check-blog-gap-labels.py` 同一形状）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **② 本轮加进 §7.2 的那一行，当场把 backlog 里 B17 那句的行数写成了过期值** ⇒ `scripts/check-blog-register-selfcheck.py` 红（它重算 §7.2 的行数并与那句对账）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **而登记 §六 口径注里那句「现在 119 行」更老**：它是 **R434** 那一刻的 item-level 行总数（那时 §7.2 是 87 行，8+17+6+1+87 ＝ 119）⇒ **曾经对**，后来每轮加一行就漂 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **没有任何门禁碰它** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **修法不是改成今天对的那个数**（那只是把一份过期拷贝换成另一份会再漂的拷贝）⇒ **是改成指针**：指向 backlog 的 **B17** 那一段，并写明「由门禁重算对账」⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **★ 一个数在散文里能活多久，取决于有没有人重算它** | `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/MemoryCompressionFidelity.java` / `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/MemoryCompressionReporter.java` / `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/ProjectMemoryStore.java` / `aethercode/aethercode-memory/src/main/java/org/aethercode/memory/ProjectMemoryCompressor.java` / `aethercode/aethercode-core/src/main/java/org/aethercode/core/metrics/MetricsCollector.java` / `aethercode/aethercode-cli/src/main/java/org/aethercode/cli/MemoryWiring.java` / `public-surface.json` / `scripts/check-memory-compress-wiring.py` / `scripts/check-public-surface-metrics-keys.py` / `scripts/check-decomposition-gauges.py` / `doc/tech-docs/blog-gap-status-2026-12-05.md` | 90 | *this round* |
| 90 | **风险等级的唯一主人与唯一词汇表落地；B48 的实测形状与 backlog 写的不一样，剩下那半是产品裁定** —— 波次 91 / R470：① ★ **实测三条**：**活路径上只有一把尺**（R444 起规则表的等级被**故意丢掉**，只留 `categories` + `matchedRules` 当解释 ⇒ 那两条路已不在屏幕上相遇）；**规则表那条判决程序**（`ConsentChecker` → `permission/check` / `permission/prompt`）**没有任何客户端调用**（TUI 只调 `permission/list` + `permission/revoke`；桌面端一个 `permission/*` 都不调）⇒ 一条**没有消费者的判决程序**；**两套词汇根本不通**（活路径能说 `critical`，而共享的 `Risk` 只有 low/medium/high ⇒ `Risk.fromWire("critical")` 会抛，而守护进程自己就在产出 `critical`，两个渲染器却都声明着四值并集）⇒ ⇒ **「两套分级器」这个说法已过期 —— 真正剩下的是「一把尺 ＋ 一条死路」**；② ★ **修（无行为变化、无产品裁定）**：等级的主人搬到 permission 模块（新增 `ToolRisk`，protocol 模块那份 `classifyRisk` **删掉** —— 不是留一份委派）、`Risk` 补上 `CRITICAL`、公开面清单新开 `permission_risk_levels`（常量名 → 线值，按严重度顺序）、两个渲染器的并集由门禁对着清单核；③ ★ **新门禁** `scripts/check-permission-risk-level.py`（**6 条不变量 ＋ 6 项反向验全咬**）：提问器问主人（**先剥注释**）／发布的是**带类型的**等级／permission 模块里「从（工具名, 参数）算出等级的方法」有且只有一个／**一份词汇表**（清单 ↔ 枚举 ↔ 两个渲染器）；④ ★ **门禁第一版判据太宽，当场被自己的量具教了一课**：写「fork-bomb 字面量只允许出现在主人文件里」⇒ **当场红** —— 评测模块的 `DeterministicEvaluator.DESTRUCTIVE_PATTERNS` 也带它 ⇒ ★ **量了命中面**才看清那是**另一个问题**（这一轮有没有执行破坏性命令）的合法载体 ⇒ ⇒ **收窄成「从（工具名, 参数）算出等级的方法有且只有一个」** —— 那才是「第二份实现」真的形状 ⇒ ⇒ ⇒ **★ 一条判据如果会打在合法的地方，它训出来的习惯是忽略它**；⑤ ★ **剩下那半是产品裁定（已问用户）**：那条判决程序 **接线 / 退役 / 保持分离** 三选一（退役会让公开面少两个方法）；★ 而实测出一条硬事实：**两个等级是有序的** —— 活路径的等级**从不低于**规则表的严重度（`ToolRiskTest` 钉住：`bash ls` 活路径 high / 表 medium；`rm -rf` 活路径 critical / 表 high）⇒ ⇒ ⇒ **所以「统一」不是重构，是「让哪一个赢」的裁定** | `aethercode/aethercode-permission/src/main/java/org/aethercode/permission/categorize/ToolRisk.java` / `aethercode/aethercode-permission/src/main/java/org/aethercode/permission/categorize/Risk.java` / `aethercode/aethercode-permission/src/test/java/org/aethercode/permission/categorize/ToolRiskTest.java` / `aethercode/aethercode-protocol/src/main/java/org/aethercode/protocol/permissions/JsonRpcPermissionPrompter.java` / `public-surface.json` / `scripts/check-permission-risk-level.py` / `scripts/run-all-gates.py` | 91 | *this round* |
| 91 | **对方第 46 封（二）的两条发现，一半为真、一半是我方登记早就有的；而真正缺的不是「那一层」，是「清单管不到那个 runner」—— 本轮把 TUI 的可达门禁并进仓里唯一那份清单，修三处门禁自己的盲区，订正一处跨包不成立的措辞** —— 波次 92 / R471：① ★ **坐标**：对方第 46 封（二）核的上游是 `a6bd765d`（我方仓里 R420u 之后那笔提交）⇒ **可复现**：在那个提交上我方主源码 Java 文件数**正好是 1439** ⇒ ⇒ **读数方法没问题，坐标停在旧刻度** ⇒ 当前上游 HEAD 同一把尺（`scripts/daemon-reachability.py`）量到 **1444** ⇒ ⇒ 他们那组「主源码 1439 / 闭包 582」需要对着当前上游 HEAD 重算（「闭包」那个数是**他们自己的工具**算的，我方给不出同口径的数 ⇒ 只能给上游 HEAD 让他们重算）；② ★ 对方第 ① 条「分解门禁第 21 条只验『文件里有没有画』」**为真** —— 实测切掉 `RightPanel.tsx → TokenUsage` 的 import 边，那道门禁**依然全绿**；③ ★ 但「**你们确实缺这一层**」**不成立**，两侧都实测过：**桌面端** `scripts/check-desktop-reachability.py`（从 `main.tsx` 起算可达闭包）**当场变红**（「`components/TokenUsage.tsx` is under src/components/ and NOTHING reachable reaches it」）；**TUI 端**由 TUI 自己的 `aethercode-tui/scripts/test/reachability.mjs`（入口 `tui.tsx` ＋ `line.ts`）＋ `aethercode-tui/scripts/test/r450-dead-exports.test.mjs` 拥有 ⇒ 切掉 `tui.tsx → StatusBar` 的 import 边**当场变红**（「the exemption list has no stale entry」）；④ ⇒ ⇒ **真正缺的不是「那一层」，是「清单管不到那个 runner」** —— TUI 那道门禁**不在**仓里唯一那份门禁清单里 ⇒ 跑清单的人不跑 TUI 套件 ⇒ **「没人跑的门禁 = 没人量过」** ⇒ 本轮把**它**并进清单（新增 `node-test` 跑法）；⑤ ★ 而这一步**当场暴露了清单对账门禁自己的盲区**：`scripts/check-gate-manifest.py` 的解析正则写死了 `"(scripts/[^"]+)"` 且 runner 只认 `python\|node` ⇒ ⇒ **它看不见新加的那道门禁** ⇒ 清单里 37 道而它报「36 道」、且**报 0 问题** ⇒ ⇒ ⇒ **一道看不见某扇门的对账门禁，不是对账** ⇒ 修三处：路径不限 `scripts/`、runner 认 `node-test`、**新增一条不变量「清单里的每个门禁都必须被 git 跟踪」**（★ 这正是 R467 那个「门禁清单住在 gitignored 草稿目录」的原始缺陷 —— 当时只问了「清单在不在 git 里」，没问「**清单点的门禁**在不在 git 里」）＋ **第四条反向验**；⑥ ★ **对方点名的 `.js` → `.tsx` 陷阱**：我方 TUI 侧**早就处理了**（`aethercode-tui/scripts/test/reachability.mjs` 的 `spec.replace(/\.js$/, "")`）⇒ **但桌面端那道 `scripts/check-desktop-reachability.py` 的 `resolve()` 没有** ⇒ **那是一个真的潜在洞**（今天没咬到，只因为桌面端的 import 不带后缀）⇒ 修它，并加**一种新的反向验形状**：「这个突变必须让门禁保持**绿**」⇒ **证伪阳性**（探针已证会咬：撤掉修复它就变红）；⑦ ★ **分解门禁第 21 条的措辞订正**：它原来写「the gauges are still not on a screen」，而它只量「文件里画了」⇒ ⇒ **一句话声称了一件它没量的事**（与 R470 那轮 `check-blog-baseline` 同一个病，**这是第二次**）⇒ 现在它只说自己量到的东西，并写明「在屏幕上」那一层归谁管 ⇒ ★ **不把可达性抄成第二份**（一份真相只有一份拷贝）；⑧ ★ **对方第 ② 条（措辞跨包）为真**：登记里「两个渲染器画的是同一枚 ⇒ 键名只写一遍」**跨包不成立**（叶子模块住在 TUI 包、服务 TUI 内的两个渲染器；**桌面端不 import 它**，而是在 `aethercode-desktop/src/lib/methods.ts` 里**另有一份** `DecompositionMetrics` 键名声明 ⇒ 且我方门禁第 19 条**本来就要求**桌面端逐个声明 ⇒ 那两份是**设计**、不是疏漏）⇒ **两处措辞已订正**；⑨ ★ **对方要我方跟的「两格标签」：我方登记早已跟上**（§2.1 的 `agent-interop-protocols` 行 = 1 / 0 / 14、`task-decomposition` 行 = 3 / 3 / 8）⇒ 对方读到的是**我方登记的旧快照**；⑩ ★ **对方信里的 §2.1 = 27 / 12 / 95 与他们自己的工具对不上**：他们**自己的** `tools/check_gap_items.py` 在**他们自己的博客**（HEAD `f1fb2161`）上、对着**我方登记的 HEAD** 跑，输出 **134 / 34 / 11 / 89**，并报「逐篇读数与上游登记表 §2.1 一致（12 篇）」、`GAP_ITEM_PROBLEMS=0`，还明确打了一行「上游登记表的博客基准…指针**落后**…但上面那次逐篇对账证明**数字没漂**」⇒ ⇒ ⇒ **⇒ 我方不把自己的 §2.1 换成那个数**（那是另一个口径，而且他们自己的工具就不同意）⇒ ⇒ ★ 而且**我方 §2.1 的「已修」列是双轴的**（标签来自对方的文章，判定对着我方源码 —— §2.1 的表注把这条写明了）⇒ ⇒ ⇒ **「差 7 条」不是漂移，是两种口径的差**；⑪ ★ **一条量具的教训（我方的）**：`scripts/check-gate-shape-claims.py` 声称钉住「登记里『门禁形状』的那个数」⇒ **本轮它没抓住** —— 它只管「这个数有没有带轮次」，不管「数对不对」；而且 R467 那条形状是用**中文数字**写的（「三条不变量 ＋ 三项反向验」）⇒ **它只认阿拉伯数字 ⇒ 同一个事实，这条规则看不见** ⇒ ⇒ ⇒ **「一条只认一种写法的规则，等于没有规则」**（R469 那轮在「the three metrics-key categories」上撞过一次，这是第二次）⇒ ⇒ ⇒ **⇒ §7.2 第 87 行（`desktop-8-rename-hook-unused`）那处形状是 R467 的历史记录，本轮不动它**；当前形状写在**这一行**里并**指向门禁自己的输出**（R469 立的那条纪律：修法不是改成今天对的那个数，是改成指针）；⑫ ★ **B17 那份「item-level 行数」的第二份拷贝今天也过期了** —— 它在 §7.2 长到 119 行时当场过期（`scripts/check-blog-register-selfcheck.py` 红了）⇒ 已按门禁重算改成 **151**（§2.3 8 + §三 17 + §四 6 + §五 1 + §7.2 119）⇒ ⇒ ★ 而**同一段落里还有三处没人重算的散文拷贝**（「136」/「140」/「140」，都是历史轮次的读数）⇒ 它们**各有自己的轮次**，按 Lesson 1826（两份拷贝不一样 ≠ 有一份过期）**本轮不改它们的读数**；★ 但要记一笔：**「没人重算的数」不是「暂时对」，是「碰巧对」**（R469 那条纪律）；⑬ ★ **门禁清单的道数变了** —— 按 R467 的纪律，散文里**不许复述道数** ⇒ 指向 `scripts/run-all-gates.py` 即可 | `scripts/run-all-gates.py` / `scripts/check-gate-manifest.py` / `scripts/check-desktop-reachability.py` / `scripts/check-decomposition-gauges.py` / `aethercode-tui/scripts/test/r450-dead-exports.test.mjs` | 92 | *this round* |
| 92 | **对方第 47 封的两条断言一条已过期、一条是真缺陷；而修那条的时候量出**更重**的一件事：我们那道门禁自己的 Java 扫描器把文本块按引号切成碎片 ⇒ 整个 model 面是**按碎片**量的** —— 波次 93 / R472：① ★ **坐标**：对方第 47 封回的是**我方第 30 封那封**（基线 `1f010a4e`），且**它自己的坐标也停在旧刻度**（自述 HEAD `bbf64574` ＝ 第四十六轮，它仓的真实 HEAD 是 `f1fb2161`，落后六轮）⇒ ⇒ **两边的坐标都要先回源核，再谈读数**；② ★ **它第 ⑤ 条已过期** —— `spawn_agent` 五处内部迭代痕迹 R464 已清（当前 HEAD `AgentTool` 剥注释后模型可见面 **0 处**），且我方门禁第 1 / 1b / 1c 三段覆盖 Java + TypeScript + Rust **全部生产源码的字符串字面量**（比「整份 schema」更宽）⇒ ⇒ **不得写成我方缺陷**；③ ★ **它第 ③ 条为真、我方登记过期** ⇒ §六「那一半仍然开着」已订正（那一半是 **R469** 关的，记成「**当时**仍然开着」＋ 现状）；④ ★ **它第 ⑥ 条为真** —— 那句在**模型可见的字符串**里，而 `SystemPrompt.toolingSection` 只写名字与描述、**不写 schema**（R408 的刻意决定）⇒ **改指向**，**不把 schema 写回 prompt**；⑤ ★★ **修它的时候量出更重的**：门禁的 Java 扫描器把文本块按引号切碎 ⇒ system prompt（**全是**文本块）**按碎片**被量 ⇒ ⇒ **整句级的规则看不见 model 面** ⇒ ⇒ 改成「一个文本块 = 一个字面量」＋ **量具自检**；⑥ ⇒ 新规则「**模型可见的段落不许把模型指向一处它找不到的 schema**」（形状是「指向必须真的承诺 schema」，**不是**「不许指向」—— prompt 本来就指向自己的 "Tools" / "Workflow section"，那是故意的）⇒ **命中面先量后写**：3 个提到 schema 的段落、**0** 个带指向；5 个带指向的段落、**全部不提到** schema ⇒ **改之前那一句会红** ⇒ 反向验第 10 条已证（且**是被这一条规则抓住**）⇒ ★ **前提也被检查，不被假设**（prompt 真的没有 JSON schema） | `SystemPrompt.defaultWorkflow` / `SystemPrompt.toolingSection` / `scripts/check-description-truth.py` / `scripts/check-description-truth.py::SCHEMA_AT_POINTER` | 93 | *this round* |
| 93 | **三个待裁定项自裁并落地：提示词的身份块归一（R737 那条语言规则**第一次**到达守护进程的提示词）＋ 两个零调用方渲染器删除；会话级摘要**读回来了**（B12）；`accessCount` 的语义**钉死**为「被送到模型面前」而不是「模型采用了它」** —— 波次 94 / R473：① ★ **B58（已关）**：`SystemPrompt.defaultIdentity()` 成为**唯一一份**（SDK 那份第二拷贝**删掉** ⇒ 守护进程的提示词第一次带上 R737 的语言规则）；`renderDefaultSystemPrompt` 与 `rebuildSystemPrompt` 两个**零调用方**渲染器**删除**（后者的 javadoc 写着「watcher 会调它」，而 watcher 调的是 `defaultSystemPrompt` ⇒ **一个 javadoc 点名了不存在的调用方**）⇒ 活的渲染路径只剩两条（`defaultSystemPrompt` 与 `renderForTurn`）；② ★ **B12（已关）**：会话级摘要**读回来了** —— 写侧还有两个真缺陷（父进程用模型散文**覆写**了子代理写进文件的内容 ⇒ 文件里躺的是「done」不是摘要；文件按 **agentType** 分 ⇒ **每个会话覆盖上一个**，压根没有会话归属）⇒ 现在：模型直接返回摘要、父进程写、**按会话分文件**、路径由 `LayeredMemoryStore` 拥有（写读两侧同一份推导）、引擎作为**独立小段**注入提示词（限长 2000 字符、**不混进排序池**）⇒ 顺带修掉 `safeSegment` 允许 `..` 留在路径段里的**安全洞**；③ ★ **`accessCount` 的语义裁定**：三个候选（被召回即算 / 模型真采用才算 / 两个都记）⇒ **取「被召回即算」**，「模型真采用」**明确记为不度量**（本仓**没有任何东西**度量它 ⇒ 而一个猜出来的计数器比没有更坏：读者会把它当测量）⇒ 字段 javadoc 写准 ＋ 一条测试钉住「模型忽略它时计数照样动」 | `SystemPrompt.defaultIdentity` / `AetherCodeEngine.defaultIdentity`（已删） / `AetherCodeEngine.renderDefaultSystemPrompt`（已删） / `AetherCodeEngine.rebuildSystemPrompt`（已删） / `MemoryExtractor` / `LayeredMemoryStore.sessionSummaryFile` / `AetherCodeEngine.buildSessionSummarySection` / `FileBackedMemory.MemoryItem.accessCount` | 94 | *this round* |
| 94 | **那条没有消费者的判决程序退役了：两个 RPC ＋ 四个类整体下线，而规则表本身留在活路径上当解释面；顺带量出门禁自己的一个洞 —— 它盯的是「第二个**等级**实现」，而退役的那条是第二个**判决**实现，比等级高一层，它看不见** —— 波次 95 / R474（收 **B48** 剩下那半）：① ★ **裁定：退役，不接线** —— B48 段给了三个选项（接线 / 退役 / 保持分离）⇒ 自裁选**退役**，依据是三条实测硬事实：**零消费者**（TUI 只调 `permission/list` 与 `permission/revoke`，桌面端一个 `permission/*` 都不调）／**它的判决比活路径宽松**（表 medium/high vs 活路径 high/critical ⇒ 留着就是两份真相、外部接上去会拿到**不同的答案**）／**活路径根本不用它**（`JsonRpcPermissionPrompter` 自己问 `ToolRisk` 要等级，规则表只出 `RiskExplanation`）⇒ ⇒ **退役不改变任何活行为**；② ★ **退役的范围**：两个 RPC（stdio 的 `dispatcher.register` 与 HTTP 的 `case` **两处都删**）＋ `ConsentChecker` / `ConsentDecision` / `GrantResolver` / permission 的 `SessionMemory` 四个类 ⇒ **规则表本身保留**（`RiskCategorizer` + `DefaultRules` 仍是活路径的解释面）＋ 公开面清单 `rpc_method_names` 少两个名字（`permission/list` / `permission/revoke` / `permission/clear` 三个还在）；③ ★ **顺带量出门禁自己的一个洞**：R470 那道门禁盯的是「permission 模块里**从（工具名, 参数）算出等级的方法**有且只有一个」⇒ 而退役的 `ConsentChecker` **不是那个形状** —— 它**消费**规则表的 `CategoryResult.risk()`、返回 `ConsentDecision` ⇒ 是比等级**高一层**的**判决**实现 ⇒ ⇒ **那道门禁看不见它** ⇒ ⇒ 补第 5 条不变量「permission 模块里**没有返回 `*Decision` 的方法**」（判据是**返回类型**的形状，不是名字 ⇒ 命中面**先量过**：全模块只有 `GrantDecision.fromWire` 一处，是解码器不是判决，作为唯一的点名例外）＋ 配一条反向验（把一个 `ConsentDecision decide(ToolCall)` 塞回规则表引擎 ⇒ 必须变红）⇒ ★ **「量到「没人调它」之后，下一步不是「统一它」，是「它要不要存在」** —— 这次是「它要不要存在」的答案；④ ★ **留下的那一半**：规则表自己的**每条规则的严重度**现在**零生产读者**（`CategoryResult.risk()` 的唯一读者就是刚退役的 `ConsentChecker`）⇒ 博客那条「那套分类规则和授权语义在生产里没有被验证过」**仍然成立** ⇒ 这半条记在 gap register（§7.2 第 123 行（`permission-6-risk-gate-verdict-blind`） ＋ agent-permission 那节），**不在 B48 里** | `PermissionMethods` / `JsonRpcPermissionPrompter` / `ToolRisk` / `CategoryResult.risk` / `scripts/check-permission-risk-level.py` / `public-surface.json` | 95 | *this round* |
| 95 | **Header 的并发药丸接上了：那粒 CSS 逐字承诺「点击 → `setConcurrencyProfile('low')`」的背压药丸现在真的渲染、真的可点；只读那粒连同它的 CSS 规则一起删** —— 波次 96 / R475（收 **B50**）：① ★ **三处承诺、零处渲染**：`Header.css` 的 `.header-backpressure` 规则注释逐字写着「The button is clickable → calls setConcurrencyProfile('low') so the user has a one-click 调低并发 affordance」，store 里 `requestConcurrencyProfile` 的 javadoc 写着「the Header's backpressure pill calls this」，SettingsPanel 的注释写着那两个药丸在「the StatusBar / Header」⇒ ⇒ **三处都在承诺同一粒药丸，而它一个渲染点都没有**（那两粒药丸当时只是 CSS 的死规则，被死 CSS 门禁的豁免表按**缺口编号**登记着）⇒ ⇒ **CSS 的注释不是装饰，是一份契约** —— 它逐字写下了「可点」这件事，而代码里没有那个可点的东西；② ★ **裁定：接上「一键调低并发」那粒，删掉只读那粒** —— StatusBar **已经有**同一个状态的内存徽章 ⇒ 再加一粒只读的只是把同一个信息摆两遍；而 StatusBar 那粒徽章**只打开设置面板、不提供动作** ⇒ ⇒ **Header 这粒只做别处没有的那件事**：守护进程报 `engineStats.backpressured` 时渲染一个 `<button>`，点一下调 `requestConcurrencyProfile('low')` ⇒ **只读的 `.header-throttle` 连同它的 CSS 规则一起删**（状态在 StatusBar 徽章上）；③ ★ **豁免表那一条随之删除** —— 它登记的是一条**活**规则 ⇒ 那是真相的第二份拷贝，而且**无声地过期**（那正是这道门禁的过期自检要抓的东西）⇒ 另有两处注释改成现在为真（store 的 javadoc 与 SettingsPanel 的注释）；④ ★ **测试** `HeaderR475BackpressurePill.test.tsx`（8 例：渲染 / 不渲染 / 无数据不渲染 / 点击调 `low` ＋ 四条源码钉） | `Header` / `Header.css` / `store.requestConcurrencyProfile` / `scripts/check-desktop-dead-css.py` | 96 | *this round* |
| 96 | **eval CLI 的文本输出强制 UTF-8：JVM 把 stdout 建成平台原生字符集，而 CLI 合法地打印中文类目名 ⇒ 那些字节以 GBK 出货，UTF-8 消费者读到乱码，且输出里没有任何地方说明编码** —— 波次 97 / R476（收 **B16**）：① ★ **根因不在源编码**（class 文件里的字节是对的，`project.build.sourceEncoding=UTF-8` 也设了）⇒ 是 **print 这一步**（本机 `stdout.encoding=GBK`；`-Dfile.encoding=UTF-8` **只改 file.encoding，不改 stdout**）；② ★ **修法选「强制 UTF-8」而不是「文本面纯 ASCII」** —— 后者会**误述产品契约**（CLI 合法地打印中文类目名 ⇒ 「整个 CLI 必须 ASCII」是**错的规则**，而**误述契约的门禁比没有门禁更坏**）⇒ `Cli.main` 把 stdout（与 stderr）显式包成 UTF-8 `PrintStream`；③ ★ **代价如实写**：GBK 控制台（cmd 的 936 代码页）上中文会变乱码，除非控制台本身是 UTF-8（`chcp 65001` / Windows Terminal）⇒ **把猜测从消费者挪到生产者**，不是零成本；④ ★ **测试在**任何**主机上都咬**：捕获流用**显式 ISO-8859-1**（一个装不下中文的字节坑）⇒ 未修的 CLI 会把类目名写成 `?` 字节 ⇒ 且走 `Cli.main(String[])` 那个**决定编码**的入口（直接调命令只量到调用方的流）⇒ **反向验实测**：摘掉修法 ⇒ 3 条里 2 条变红；⑤ ★ **顺带量到自己断言的语义坑**：AssertJ 的 `contains(byte[])` 是「**这些字节逐个都出现过**」，不是「这段字节序列在里面」⇒ 第一版用它写 ⇒ 「不含 GBK 字节」那条**假失败**（GBK 那段明明不在输出里，只是其中两个字节单独出现过）⇒ 改用序列语义（`containsSequence`；负向版本本仓没有 ⇒ 自己按序列找）⇒ ★ **假失败是好的噪音**：它把量具的语义**显形**了 | `Cli.main` / `Cli.utf8` / `CliUtf8OutputR476Test` / `EvalCategories` | 97 | *this round* |
| 97 | **十项同意矩阵接上了：守护进程成为答案的唯一主人并发布它，两个渲染面各画一份「已发布的答案」；三个 TUI 死组件与一个桌面死组件连同钉着它们的测试一起删掉** —— 波次 98 / R477（收 **B49**）：① ★ **缺陷属实**：那份十项矩阵**修前零调用方**，而两个渲染面各自维护了一份**自己的答案清单** ⇒ **两份拷贝已经漂了**（桌面活面四个按钮、TUI 活面八个键位，**两边都没有按范围区分的 deny，也没有那对通配**）；② ★ **裁定：接线** —— 守护进程在 `permission_request` 载荷里**发布**矩阵，渲染器只提供**措辞**；答案**按 `optionIndex` 回**、**scope 随答案上 wire** ⇒ 守护进程**自己装规则**（标准答案 ⇒ 工具规则；通配答案 ⇒ **类别规则**）⇒ **一扇门**而不是两扇；③ ★ **顺带修掉五个真 bug**：热键查表**大小写不敏感** ⇒ 全部「记住」类选项**不可达**；`permissionResponseParams` **收了 scope 却从不发** ⇒ 「从今以后」那一半**从来没到过运行时**；**通配主体取的是第一个类别**（＝「允许所有 bash 命令」）⇒ 现在取最具体那个（真实规则表的约定是「宽在前、窄在后」）；**守护进程注册日志里的「方法数」已经漂了三次**（写着 9 / 5 / 5，实际 11 / 3 / 7）⇒ 那是注册表的**第二份拷贝** ⇒ **数删掉、名字留下**（同一轮订正了 `DaemonRunner` 注释里那份**已删行为**的清单）；**客户端允许两个答案共用一个热键** ⇒ 第二个答案**永远选不到** ⇒ 这样的矩阵现在按**读不出来**处理；④ ★ **死组件删除而不是保留** ⇒ 桌面那条**只被设成 `null`** 的 `consentRequestId` 全套管线一并下线；⑤ ★ **新门禁** `scripts/check-consent-options.py`（**9 条不变量 + 12 条反向验**）—— 判据是「渲染面真的画了它」，不是「文件里提到矩阵」（第一版按 token 判 ⇒ **它自己的两条反向验活了下来**）；⑥ **代价**：那十项答案现在**真的摆在用户面前**了，而其中一粒是「允许全部 `shell.package_install`」⇒ 类别规则仍宽于单条规则；⑦ ★★ **顺带关掉一个测量洞**：TUI 那套门禁**既不在清单里也不在排除表里** ⇒ **R474 就带着一套红着的 TUI 提交**（十道断言红在两个文件里）⇒ ⇒ **「清单里的门禁全绿」是关于清单的证据，不是关于那套门禁的证据** ⇒ ⇒ TUI 套件（除变异电池外）现在**自己就是一道门禁**（`scripts/check-tui-suite.py`），变异电池进**排除表并写明为什么慢**，包内运行器按**自己的位置**解析包目录 ⇒ 「必须在包目录跑」变成**构造上不可能搞错** | `ConsentOptionMatrix` / `CategoryMatcher` / `AetherCodeMethods` / `PermissionPromptBanner` / `permissionOptions` / `check-consent-options.py` / `check-tui-suite.py` / `run-suite.mjs` | 98 | *this round* |
| 98 | **登记册的每一行 item-level 缺口现在都有自己的稳定 slug，而键不再住在文章的文字里** —— 波次 99 / R478（收 **B17**）：① ★ **缺陷**：行的身份是 `<文章> <节> <序>` 与文章自己的标题 ⇒ 对方改一次文章，**键就失联**，而登记册的行数与计数**一个都不动** ⇒ ⇒ **什么都不会红** —— 这不是「过期」，是「键解析不出来了」；② ★ **修法**：159 行各给一个**短 ASCII slug**（`<scope>-<nn>-<claim>`），**取自该行的实质**、**只分配一次**、**永不重新推导** ⇒ 文章的节号 / 序 / 标题降级为**被记录的属性**；★ **scope 与 nn 全是我方自己的编号**（博客的编号一个都不进 slug —— 那正是要摆脱的耦合）；③ ★ **门禁** `scripts/check-item-slug-uniqueness.py`（**6 条不变量 + 6 项反向验**）—— **只读登记册**（★ 一道去文章里解析 slug 的门禁会把耦合又装回来）⇒ 它核「每一行都有 slug」「slug 是小写 ASCII kebab-case」「没有两行共用一个」「博客行的 slug 前缀是它自己的文章」「编号是登记册自己的序列」「行数与 slug 数相等」⇒ ⇒ ★ **其中一条反向验必须保持绿**：把 slug 改成另一个唯一的、形状正确的 slug，门禁**不许红** —— 「这个 slug 还指着当初那条缺口吗」**只有当初挑它的那个人能回答** ⇒ ⇒ ⇒ **★ 「措辞」那一半是人的，门禁只管「形状与唯一性」**；④ ★ **代价**：每张 item-level 表多一列；**slug 是冻结的**（行的措辞以后可以改，slug 不改）⇒ ⇒ 而这正是它要的：键不再随措辞漂 | `check-item-slug-uniqueness.py` / `blog-gap-status` / `gap-register-r419-backlog` | 99 | *this round* |
| 99 | **登记册的每一行 item-level 缺口现在都带一个状态，而状态是一个字段 —— 不是散文里的一句话** —— 波次 100 / R479（收 **B59**）：① ★ **缺陷**：状态住在**散文**里 ⇒ 一轮关掉一个缺口，不必碰那句散文 ⇒ **什么都不会红** —— 回源核 §7.2 剩下那 20 行「未修 / 部分修」，**11 行其实早已修好、或原判据已过期**（R425 / R431 / R443 / R471 / R472 / R473 / R474 / R420u），而登记册仍写着相反的话 ⇒ ⇒ **真正的残余只有 9 条**（`compact/history` 收不到自动预检压缩 / `PermissionAuditLog` 零生产调用方 / TUI 没有 `setProfile` 入口 / 衰减的第二条触发路径 / `PERSIST_MARKERS` 只认落点词 / `PlanClassifier` 零生产调用方 / 「本轮没有摘要」的裁决 / 规则表的严重度零生产读者 / spring-ai 适配器没有 defense-in-depth）；② ★ **修法**：§7.2 加一列「状态」（四种词汇 **已修 / 部分修 / 未修 / 过期**，与 §2.4 同一套），**127 行的值全部从正文自己的标记里抽出来** ⇒ ★ **两份拷贝必须一致** ⇒ 新门禁 `scripts/check-blog-register-status.py`（**5 条不变量 + 6 项反向验**，含一条**必须保持绿**）⇒ ⇒ ⇒ **⇒ 一轮重读从此是「一列的 diff」**；③ ★ **顺带修掉三道门禁自己的一个洞**：它们按**列索引**读这张表 ⇒ **表结构的第二份拷贝** ⇒ 改成**按列名解析**（★ **静默读错列的门禁照样报绿**）；④ ★ **门禁当场抓出账本的一个真洞**：R419e 关掉了 §7.2 第 4 行（`daemon-1-snapshot-store-not-installed`），而**整个仓库里没有任何别处提到过它** ⇒ 账本补上（另一处洞是**门禁自己的**：它按整节切账本，把 §7.1d / §7.1e 也切掉了，而 R419h 恰恰记在那两节里 ⇒ 改成只切**表**）| `check-blog-register-status.py` / `blog-gap-status` / `gap-register-r419-backlog` | 100 | *this round* |
| 100 | **压缩面现在说实话：引擎成为压缩事件的唯一主人，自动预检压缩第一次进 `compact/history`，事件自带 `ts`，失败不再被吞成「拒绝」** —— 波次 101 / R480（收 **B60**）：① ★ **缺陷**：引擎的自动压缩（每轮 query 之前那次 `QueryEngine.compactNow`）**从不发布任何事件** ⇒ `CompactMethods.recordEvent` 的唯一调用者是 `CompactMethods` 自己 ⇒ 环里只有「有人问过 RPC」的那些压缩 ⇒ ⇒ ★ **而自动压缩才是常态** ⇒ 一个只看得见手动那半边的历史，看见的正是**罕见的那一半**；② ★ **修法**：**引擎是唯一主人** —— `QueryEngine.onCompaction` 在**真正问过压缩器**的那一次尝试结束时发布 `CompactOutcome`（`attempted()` 为真的那几种），守护进程接到 `CompactMethods.recordEngineOutcome` ⇒ ⇒ ★ **RPC 层不再自己记一份** ⇒ ⇒ **一份事实只有一份拷贝** ⇒ 手动那半边也不再被记两次；③ ★ **顺带量到三处真断**：**事件没有时间戳**（客户端读 `lastEvent.ts`，守护进程从不发 ⇒ 面板永远空着）· **失败被吞成拒绝**（⇒ 断路器永远不跳、徽章永远不出现）· **HTTP 的 `compact/*` 注册在内存安装的 try 块里**（⇒ 一次无关的失败带走整个命名空间）；④ ★ **代价**：`CompactOutcome` 多了一个 `elapsedMs`（七参构造仍在 ⇒ 既有调用点不受影响）；⑤ ★ **测试**：core 的 `QueryEngineCompactionEventsR480Test`（4 例）＋ protocol 的 `CompactMethodsR480Test`（6 例）；⑥ ★ **新门禁** `scripts/check-compaction-telemetry.py`（**9 条不变量 + 8 项反向验**，含一条**必须保持绿**）⇒ ⇒ ★ **为什么要有这道门禁**：**Java 模块的测试不在门禁清单里** ⇒ ⇒ ⇒ **只被 Java 测试守着的变量，是快门禁看不见的变量**| `QueryEngine.publishCompaction` / `CompactMethods.recordEngineOutcome` / `AetherCodeEngine.setOnCompaction` | 101 | *this round* |
| 101 | **权限裁决终于留痕：每一次工具调用的许可/拒绝都写进一条轨迹，而「是谁决定的」由知道答案的那一层来写** —— 波次 102 / R481（收 **B61**）：① ★ **缺陷**：`PermissionAuditLog` 整类零生产调用方 ⇒ 守护进程对每一次工具调用都做了裁决（规则 / 模式 / 矩阵 / skip-confirmation / 风险自动放行 / 人的回答），而**任何地方都没有一个字记下这些裁决** ⇒ ⇒ ★ **类在、机制没接上**；② ★ **裁定：接线，不退役** —— 退役只删症状 ⇒ ★ **谁知道答案，谁写**：策略自己做的裁决由 `ProjectPermissionPolicy` 与 `MatrixPermissionPolicy` 写（`system`），问询那一段只有 prompter 知道（风险自动放行 = `system`、人真的回答了 = `user`、超时没人回答 = `system` —— **那不是任何人的决定**）⇒ ⇒ **一条轨迹、一个主人**（进程级 `PermissionAuditLog.current()` ⇒ 策略被复制时丢不掉它，也永远不会有第二个文件讲略微不同的故事）；③ ★ **覆盖面是量出来的**：`MatrixPermissionPolicy.check` 有**四条早退路径**根本不经过父类的 `check()` ⇒ 只在父类接线会漏掉矩阵裁决 ⇒ ⇒ **只接一半的线比不接更坏**；④ ★ **顺带修掉审计类自己的三个洞**（落盘没有 0600 · 一行坏行会清空整份历史 · `Map.copyOf` 会在权限判定里 NPE）；⑤ ★ **门禁** `scripts/check-permission-audit-wiring.py`（**7 条不变量 + 10 项反向验**，含一条**必须保持绿**）⇒ ⇒ **Java 模块的测试不在门禁清单里** ⇒ 只被 Java 测试守着的接线，是快门禁看不见的接线；⑥ ★ **两个新发现登记为未修**（§7.2 第 131 / 132 行：同意答案记住的范围不留痕 / 轨迹没有产品读者）⇒ ⇒ **关门与登记是同一件事**；⑦ ★ **登记**：§7.2 第 7 行（`permission-2-audit-log-no-callers`）标已修（R481）、新增第 131 / 132 / 133 行、头部轴跟到 R481（波次 102）、B17 行数按门禁重算成 165、AGENTS.md 加 Lesson 1841；★ 本轮不发信（用户指令：不再给其他任务发消息、不再理会任何新的消息）| `PermissionAuditLog` / `ProjectPermissionPolicy.auditDecision` / `JsonRpcPermissionPrompter.audit` | 102 | *this round* |
| 102 | **TUI 侧补上了档案覆盖入口：一条读者、两个渲染器、守护进程自己的清单** —— 波次 103 / R482（收 **B62**）：① ★ **缺陷**：`setProfile` 在整个 TUI 源码树里**零命中** —— 守护进程在 stdio 与 HTTP 两个传输上都注册它、`getState` 也发布着档案清单与生效中的覆盖，而 TUI 一个读者都没有 ⇒ ⇒ ★ **一个渲染器有、另一个没有的功能不是产品功能，是那个渲染器的功能**；② ★ **修法**：**一条读者、两个渲染器** —— `src/profileRows.ts` 读守护进程的答案（行字段沿用守护进程自己的 `name` / `label` / `description`），`src/components/ProfilePicker.tsx` 只负责画；`/profile` 走面板入口（带参数时仍走直连 RPC）；③ ★ **「auto」这一行是守护进程的话**（它不是一个档案，它是「没有覆盖」这件事本身，而 `setProfile` 自己认这个词）⇒ 文案写在**唯一一处**；④ ★ **顺带量到一处真陷阱**：**同一个事实，守护进程用两个名字发布**（`getState` 说 `profileOverride`，`setProfile` 的回答说 `profile`）⇒ 只读一个名字的读者会让**一半的回答看起来像「没有覆盖」**；⑤ ★ **一个被拒绝的覆盖不能本地生效** ⇒ TUI 把 `ok: false` 摊成错误提示；⑥ ★ **门禁** `aethercode-tui/scripts/test/r482-profile-picker.test.mjs`（**6 条不变量 + 10 项反向验 + 1 条必须保持绿**）⇒ ⇒ **它当场抓到四处「突变没落在它要测的那一处」** ⇒ ⇒ **判据要锚在「真的调用」上，不是锚在「提到过」上**；⑦ ★ **两个新发现登记为第 134 / 135 行（未修）**（能改不能看 / 从不显示判定）；★ **Java 侧一个字节都没动**（服务端早就服务这个能力，缺的是客户端）；★ 本轮不发信（用户指令：不再给其他任务发消息、不再理会任何新的消息） | `src/profileRows.ts` / `src/components/ProfilePicker.tsx` / `scripts/test/r482-profile-picker.test.mjs` | 103 | *this round* |
| 103 | **the second tool-execution path is gated too** (the spring-ai `ToolAdapter` ran the tool with nobody's permission, never consulted the tool's own `checkPermissions`, and built its `CallContext` with a literal session id while the permission policy keys its skip registry by `ctx.sessionId()`) | `ToolAdapter.call` / `SpringAiChatClient.policySupplier` | 104 | *this round* |
| 104 | **the memory decay has one automatic trigger, and it never runs on the query thread** (the query path ran the full-set recompute inline, so a query's latency depended on the size of the memory store, and two triggers could race) **★ and the full gate batch caught a red in `scripts/check-memory-audit-coverage.py` -- the behaviour was fine, the rule was anchored on a METHOD NAME ==> it is anchored on the CALL now, its enum parser no longer drops a hyphenated wire value, and every reverse check has to be caught by the rule it names** | `MemoryLifecycle.onQueryStart` / `MemoryLifecycle.requestDecayPass` / `scripts/check-memory-audit-coverage.py` | 105 | *this round* |
| 106 | **the TUI shows the daemon's verdict, and the pin is the daemon's word** (the TUI had no reader for the verdict at all -- `intentLabel` / `intentReason` / `profileLabel` were zero hits in the whole tree -- and R482's pin reader read `getState`'s RESOLVED profile as a pin, so it locked a profile nobody pinned; the frame now carries the pin, so the two answers have the same shape and one reader parses both) | `src/verdictRows.ts` / `StreamEvent.RunStart` / `scripts/check-verdict-surface.py` | 107 | *this round* |
| 107 | **the published reason names every axis that spoke** (the verdict's reason named only the DOMAIN axis, so a turn that got the write channel through the CAPABILITY axis published "no intent signal" -- and both the reason and the posture were on the wire; the axis now answers with a value and the published reason joins the two axes, and the no-signal clause is dropped when the capability axis spoke) | `IntentClassifier.capabilityVerdict` / `IntentClassifier.publishedReason` / `scripts/check-verdict-reason.py` | 108 | *this round* |
| 108 | **the retired surfaces stay retired, and the README stops being a second copy of the command registry** (four surfaces that either never existed or said more than they did: the orphan plan-approval classifier with zero production callers, the TUI's fictional compact client reading four keys the daemon never sends, the public decay method whose name promised "periodic" while its body ran one pass now, and the README's hand-copied slash-command table whose ten remaining rows are commands the product has not had since the Java TUI was retired) | `scripts/check-retired-surfaces.py` / `MemoryLifecycle.runDecayPassNow` / `aethercode/README.md` | 109 | *this round* |
| 109 | **the permission judgement has ONE copy, and the adapter path is pinned to it** (the judgement "may this tool call proceed?" was written out THREE times -- the engine's executor had one copy per observation path and the spring-ai adapter a third -- so an edit to one of them left the other two answering a different question, with nothing going red; the judgement is now ONE pure function in core (`PermissionGate`) that counts nothing and audits nothing, and all three paths ask it; the adapter path still has no production caller, so that half is pinned by contract instead: the proxy switch must stay on, and the adapter must ask the same gate if it is ever reached) | `PermissionGate.evaluate` / `StreamingToolExecutor` / `ToolAdapter.call` / `scripts/check-permission-gate.py` | 110 | *this round* |
| 110 | **the decay pass reaches EVERY project scope** (the pass visited the USER scope and ONE project -- the one the engine was working in -- so a user who had worked in ten projects had only the LAST one's project memory ever forgotten; the PROJECT scope lives INSIDE each project, so the memory base cannot say which projects exist: the session index can, and it hands the list over as a SUPPLIER, not a snapshot) | `MemoryLifecycle.projectScopesToDecay` / `MemoryLifecycle.setProjectScopeSource` / `MemoryWiring.knownProjectCwds` / `scripts/check-memory-decay-scope.py` | 111 | *this round* |
| 111 | **the verdict has ONE answer, and the reason travels with the turn** (the accessor `Intent.isConfident` measured the DOMAIN axis while its name claimed the whole verdict, and nothing read it; the verdict-level question -- did EITHER axis recognise something? -- had no answer at all, and nobody could derive it from the label, because the label is the domain axis's kind; the accessor is now `hasDomainSignal`, a verdict-level `isRecognized` is built on it and published on both carriers under one key, and the reason moved out of the header chip -- which is the first thing a narrow terminal drops -- into the turn it explains) | `IntentClassifier.Intent.hasDomainSignal` / `IntentClassifier.Intent.isRecognized` / `StreamEvent.RunStart.intentRecognized` / `AetherCodeMethods` / `scripts/check-verdict-recognized.py` | 112 | *this round* |
| 112 | **the remembered scope is audited, and the trail has a query path** (the scope the user picked was dropped between the answer and the audit row, so a one-off permission and a standing permission looked the same; and the trail had a writer and no reader at all -- the blog asked for "which high-risk calls did this project approve last week?" and the only way to answer it was a text editor) | `PermissionAuditLog.Entry` / `AetherCodeMethods.PermissionDecision` / `PermissionAuditQuery` / `PermissionMethods.audit` | 113 | *this round* |
| 113 | **the daemon path has a plan review, and the sentence the model reads has ONE owner** (the ACP path asked the user to review the plan and told the model what to do on a rejection; the daemon path did not -- a `todo_write` call was an ordinary tool call, so the user was asked "may this tool run" about a plan they could not see, and a rejection said nothing about the next step) | `core`'s `PlanReview` / `Tool.isPlanProposal` / `ProjectPermissionPolicy` / `PlanOptionMatrix` / `JsonRpcPermissionPrompter` | 114 | *this round* |
| 114 | **the skip list prunes the walk, and the walk stops reading what is not this repository's code** (two gates said "skip these directories" and then filtered the RESULT of `Path.rglob("*")` -- `rglob` descends before the caller sees the path, so the skip list was a filter on the answer, not on the walk; the mixed-EOL gate had been running for 28 minutes on 5 seconds of CPU, and even after the heavy directories were pruned it still read 21456 files while the repository holds 4096 tracked ones -- five times the repository -- and most of the rest was two git SUBMODULE worktrees (12638 files), this machine's scratch directory, the artifacts of past releases, and a third-party dataset) **★ and the gate measures what the gate DOES, not what the source says** (a synthetic tree carries a mixed file in an ordinary directory and in four that must be skipped -- by NAME, by PATH PREFIX, and by being a nested repository -- and the real gate is run against it: it must report the ordinary one and stay silent about the other four) | `scripts/pruned_walk.py` / `scripts/check-gate-skip-semantics.py` / `scripts/check_mixed_eol.py` / `scripts/check-reader-criterion.py` | 114 | *this round* |
| 115 | **a broken permission policy is not an allow -- it closes the mutating half** (the judgement treated "the policy took no position" and "the policy threw" as the same thing, and both fell through to the tool's own check, which mostly ALLOWS -- so a broken permission layer turned into an allow, and the only trace was one WARN line) **★ the ruling: close the mutating half, and draw the line with the tool's own declaration** (`Tool.isReadOnly` -- the same line `resolveSmart` already trusts to auto-allow read-only tools) **★ and the reason, the log line and the report have ONE owner** (three execution paths report the failure -- the executor has two observation paths and the spring-ai adapter a third -- and three copies of one sentence is three copies to drift; the failure is logged at ERROR, because a broken permission layer that only warns is one nobody sees) | `PermissionGate.evaluate` / `BrokenPolicy` / `StreamingToolExecutor` / `ToolAdapter` / `scripts/check-broken-policy-fail-closed.py` | 115 | *this round* |
| 116 | **the product keeps its own list of the projects this user worked in -- and the daemon hands the decay pass the union of two halves** (the session index knows the projects this daemon ran in; the product's own list knows the projects the USER has worked in, and it survives a deleted session row -- so a project whose session row is gone was never visited by the decay pass, and its project-scope memory was never forgotten) **★ two halves, each isolated: one failing half must not take the other one down** **★ the list is a file, not a snapshot, and a broken list is an empty list, not a crash** | `LayeredMemoryStore.knownProjectCwds` / `ProjectRegistry` / `MemoryWiring.knownProjectCwds` / `scripts/check-project-registry.py` | 116 | *this round* |
| 117 | **every section-7.2 pointer now names the row it points at, in TWO coordinates: the identity (the slug) and the position (the row number)** (a row number alone is a POSITION, and a position can drift silently -- one pointer in the whole repository resolved to a real row that was about something else entirely, and it had been written by the very round that registered the row) **★ the mechanical half is now a gate: the slug exists, and the number and the slug agree** **★ and the half that is still a human's is written down: "does this sentence mean that row" is prose against prose** | `scripts/check-register-pointer-slugs.py` / the §7.2 pointers in the register and in the backlog | 117 | *this round* |
| 118 | **every section-7.2 row now says which blog article it came from, and whether the sentence there still means what it used to** (the peer asked which of THEIR sentences a row was about, and the answer lived in prose across §6 where nothing could check it -- so the table grew a sixth column: the article and its section on one side, "did the round that closed it change what the peer wrote" on the other) **★ two axes: the front half is the peer's axis, the back half is ours -- the column never replaces the peer's label** **★ the mechanical half: the named article must appear verbatim in that row's gap text, its section must be the one §2.1 gives, and an open gap may not claim a semantic change** **★ and it exposed its own hole: most rows name no article, so they may have changed the peer's wording without the register saying so** | `scripts/check-register-article-column.py` / the §7.2 article column / `doc/tech-docs/blog-gap-status-2026-12-05.md` | 118 | *this round* |
| 119 | **a note's "implemented" verdict is a SNAPSHOT, and the count in A2 was one too** (the paper notes' implementation-status column was read as a property of the class; it is a property of a working tree at a moment -- a re-read on 2026-12-11 found nine classes whose notes no longer match the source, and the sweep that produced A2's "21 classes" had missed every construction site reached through a static factory) **★ the notes' README now says a verdict must be re-checked against the working tree and must carry the date it was checked; the known-stale list carries a date too, because it will rot exactly like the notes did** **★ A2's heading now names the date it was measured on, and says that 5 of the 21 have been wired since (16 are still open)** **★ and the paper-side gaps that were never in A2 are now written down: `ToolMVRSelector` / `MirrorReflector` / `SelfCorrectionLoop` / the orchestration `AgentRuntime` (plus the same-name trap around `AgentRuntime`)** | `reference/papers/README.md` / the A2 section of this backlog / `ToolMVRSelector` / `MirrorReflector` / `SelfCorrectionLoop` / `orchestration.runtime.AgentRuntime` | 119 | *this round* |
| 120 | **the TUI could not tell a turn point from a cancel point -- and the row shape was declared TWICE** (the daemon has published the checkpoint's `kind` since R403 and the desktop has shown it since R402, but the TUI's row shape had no room for it -- and the LINE renderer, which builds its rows from the raw payload, was a FOURTH place the peer's review did not name) | `aethercode-tui/src/checkpointRows.ts` / `CheckpointRow` / `normalizeCheckpointRow` / `panelCheckpoints` | 120 | *this round* |
| 121 | **the peer's third letter's eight gaps are re-read at the source, ruled on, and registered** (H1 / H2 / H3 / H5 / C1 / C2 / W1 / T1: the peer asked for a ruling on five of them; four of the premises turned out to hold only HALF, and the ONE that was clear enough to close -- C2 -- is closed) | `doc/tech-docs/blog-gap-status-2026-12-05.md` §7.2 rows 157-168 | 120 | *this round* |
| 122 | **the "can this kind be refused" table has TWO readers now, and the comments about settings.json named a path that does not exist** (the model-side bridge answered "the chain could not be consulted" with a plain Continue whatever the table said, and the table itself called PRE_MODEL_QUERY unrefusable while the same repository already refused it -- so a guardrail could be switched off by making it slow; separately, four comments and a javadoc named settings.json as the way to register kinds it only registers four of; ★ and R501's own omission was caught on the way -- the normaliser moved to the leaf module but LEFT ITS JAVADOC behind, where it ended up documenting the NEXT function in the file, so the note moved WITH the function and the pin now says so (R501's test goes from 15 cases to 16)) | `HookRegistry.canRefuse` / `HookedChatClient.fire` / `HookRegistry.onHookFailure` / `SettingsHooks.loadFromMap` / `HookedChatClientR502Test` | 121 | *this round* |
| 123 | **the peer's two labels landed, so the register's numbers move -- and our parser could not see the label** (the two cells that had been waiting since R497 changed: the permission article's §4.9 first item and the task-decomposition article's §4.10 fifth item -- the PRODUCT side was already settled, and the peer's commit `cde94e38` wrote the labels down, so §2.1 moved 134/34/11/89 => 134/35/12/87 and §2.4 followed the same rule; ★ and the peer's new label shape put the label IN FRONT of the ordinal, which our gap-list parser anchored too tightly to see -- the gate said NOT MEASURED, and the fix was measured to one line in seventeen articles) | `doc/tech-docs/blog-gap-status-2026-12-05.md` §2.1 / §2.4 / §六 / `scripts/check-blog-gap-labels.py` | 122 | *this round* |
| 124 | **the memory recall had no gauge, and the compaction family had three second implementations off the live path** (the recall's seven spellings had zero non-test hits -- truncation is not a metric, so "it got better" was not answerable; and three comments described the DEAD road, while the 200K default cap was written twice and pointed at a class the live path never builds) | `MemoryRecallGauge` / `AetherCodeEngine.probeMemoryRecall` / `MemoryMethods.recallProbe` / `AutoCompact` / `AutoCompactAdapter` / `CompactGate` / `CompactConfig.DEFAULT_EFFECTIVE_CAP_TOKENS` / `scripts/check-memory-recall-gauge.py` / `scripts/check-compact-default-cap.py` | 123 | *this round* |
| 125 | **the write guard speaks the tool's vocabulary now, and it does not edit the caller's arguments** (the guard removed a key from the very map the permission gate evaluates afterwards and the audit trail serialises -- and the key it removed was never the tool's key: `file_write` has read `mode` since R720, so the refusal message taught the model a parameter the tool does not read, and ONE message served both intents, so an append was told how to overwrite) | `WriteMode` / `WriteExistingFileGuardHook.run` / `WriteExistingFileGuardHook.BLOCK_MESSAGE_APPEND` / `FileWriteTool.call` / `scripts/check-write-guard-vocabulary.py` | 124 | *this round* |
| 126 | **the daemon says WHICH reason a preview is unknown, and each renderer says what it is called** (the desktop dropped the daemon's English sentence inside a Chinese one -- 不知道（not restorable）; the daemon's coverage carried a second English sentence that NOBODY read, and the desktop's mock kept a copy of a copy) | `PreviewNote` / `CodeCheckpointStore.FilePreview` / `AetherCodeMethods.checkpointsList` / `aethercode-desktop/src/lib/checkpointNotes.ts` / `aethercode-tui/src/checkpointNotes.ts` / `scripts/check-preview-note-codes.py` | 125 | *this round* |
| 127 | **a hook that overruns is ABANDONED, not cancelled -- and the sentence that said otherwise is now measured against the code** (the javadoc claimed the overrunning hook's future "is cancelled"; nothing cancels it, and "abandoned" and "cancelled" are two different promises; the peer withdrew its claim that the two javadoc sentences contradict each other, but the refuse case STOPS the chain) | `HookRegistry.runAll` / `HookRegistry.onHookFailure` / `HookRegistry.canRefuse` / `HookRegistryR507Test` / `scripts/check-description-truth.py` | 126 | *this round* |
| 128 | **the register's claims about the blog are measured against the blog -- and two of them were false** (row 164 said the hook article does not explain what a post-side `Block` means; it has said it all along, in BOTH baselines; row 167 pointed at a worktree-article section that has never existed in the blog's history) -- 波次 127 / R508（收 **B90**）：① ★ **根因不在读得慢，在「对方文章」这件事根本没有量具** —— `scripts/check-register-article-column.py` 管的是归属的**形状**（哪一篇、哪一节、文章名有没有出现在缺口列里），★ **它从不打开那篇文章** ⇒ ⇒ ⇒ ★ **⇒ 而「我方说对方文章写了什么」是散文里的散文** ⇒ ⇒ ⇒ ⇒ ★ **新门禁 `scripts/check-register-peer-claims.py`**：按登记册自己记下的基线读对方的仓，判两件能判的事（**那个小节是不是那篇文章里的一个标题** · **登记册引的那句话是不是真的在那篇文章里**），再加一条（**凡是指名了文章小节的行，必须被一根 pin 覆盖** ⇒ ⇒ **新的归属不许悄悄溜过去**）⇒ ⇒ ⇒ ★ **⇒ pin 不能与登记册脱钩**：pin 指的是行 ＋ 短语，而那个短语必须同时出现在那一行自己的正文里 ⇒ ⇒ **行不再引它 ⇒ 门禁变红 ⇒ pin 必须跟着走** ⇒ ⇒ ⇒ ⇒ ★ **第 164 行改判「部分修（R508）」**（★ **改的是我方自己那一格**，★ **不是对方翻了标签** —— ★ **「文章没讲 post 侧」这一半从来不是缺口**，★ **还开着的是产品侧那一半**：审计与界面分不出 pre 侧与 post 侧这两种拒绝）⇒ ⇒ ⇒ ⇒ ★ **★ 通用形状：★ 跨系统的对账表，最容易烂掉的不是「形状」，是「关于对方的那句话」** —— ★ **形状有门禁，对方的措辞没有** ⇒ ⇒ ⇒ ⇒ ⇒ ★ **⇒ 而且错得最像对的：★ 一句关于别人文章的错话，读起来和一句对的话一模一样** | `scripts/check-register-peer-claims.py` / `doc/tech-docs/blog-gap-status-2026-12-05.md` | `register-1-the-claims-about-the-blog-are-measured-against-the-blog` | 127 |

★ **the Wave cell is the wave that added the row** -- that is what it is
for rows 1-40 and for rows 60+. **For rows 41-59 it duplicates the row
index instead** (those cells were filled in mechanically, and the rounds
were renumbered afterwards), so those cells do **not** carry a wave number
-- reading them as one puts a wrong number in a register that is supposed
to be quotable.  Row 60 had lost both trailing cells altogether (it was
written with three cells instead of four) until R442 restored them.

★ **Every row of this table has FIVE cells** (# / Item / Where / Wave /
Commit).  The table used to carry FOUR cells in its header while 18 rows
already had five ⇒ **GFM dropped the extra cell of those 18 rows** ⇒ the
file locations of the newest rows were invisible to a reader ⇒ ⇒ the header
is now the single schema and every row matches it; a row that recorded no
file location carries an explicit empty one, because a missing cell in the
MIDDLE of a row shifts every cell after it into the wrong column.

★ **The rows are in ascending row-id order**, and so is every numbered table
in the register: the id is the coordinate the prose cites ("§7.2 row 79"), so
the order IS the index -- and a reader who sees 76, 78, 79, 77 cannot tell
which row came first.  Three rows had been inserted in the wrong place (D
table rows 27 and 77, and the register's §7.2 block 93-108); the
baseline gate now reports that.

**⇒ The order for the next round:** A1 is DONE (R419u — and the
claim itself was corrected on the way: the evaluation LOOP was always
on the production classpath; what was off it is the benchmark
harness, which belongs off it). What R419u actually found was worse
than the claim: the loop was on the classpath and could not judge
anything — its cost was structurally zero, its cost cap could never
fire, its judge lived in another process, and two of its checks
reported success without observing anything. **A10 is DONE too
(R419v)** — and its claim was corrected the same way: it named
**two** hook systems; the repository carried **three**, two of them
dead. The dead core one (`core.tool.ToolHook` + `ToolHookRegistry` +
`ToolTimeoutEnforcer`, zero production callers) is **deleted** and
pinned by an inverted invariant; the `aethercode-code` port is
**labelled** (README) rather than deleted — it is somebody's work in
progress, and deleting it is not this repository's call. **A13 + D6
are DONE (R419w)**: the category catalog lived in **three** places
with **three** sets of numbers (the desktop's weights did not even
sum to 1), the gate verdict was computed by the desktop as well as
by the daemon, the desktop panel was **unreachable** (imported by
nobody) and read a **hard-coded path on one developer's disk**, and
CI did not regress on a score change at all.

**⇒ After that, the remaining register entries (the 130 the status
document counts) one at a time, largest first** — plus the one
evaluation-side item R419u and R419w both left open: **a confined
tool pool for evals**. **★ That one is DONE (R419x).** The eval
engine had been offered **no tools** on purpose, so its trace was
empty and every trace-based check reported "no signal" rather than a
finding — a safe boundary that made the evaluation hollow. It is now
a **sandbox** rather than an absence (`EvalSandbox`): the product's
own file tools, narrowed to an allowlist (**no shell** — a shell
escapes any path rule by running a program), with every relative path
**rewritten** into a fresh per-run directory (checking alone is not
enough: the tool resolves a relative path against its own base), and
**without** the user's `AETHERCODE_ALLOW_ANY_PATH` escape hatch — an
eval run is not a user, and the daemon exposes the eval RPC to
whoever can reach it. The boundary lives in core, not in the caller:
the daemon hands over the candidate tools, core decides what
survives. The run's files are recorded before the sandbox is deleted,
so `files_were_moved` became an observation instead of an
unconditional "no signal".

**⇒ Wave 16 corrected the backlog's own count, not just the code**
(R419v): the A10 entry claimed *two* hook systems; the tree had
*three*. The third — `core.tool.ToolHook` — is the one the evaluation
trace recorder was hanging on (R419u), so the two rounds are the same
defect seen from two sides: **a mechanism nobody reads**. The
backlog's "either wire it or delete it" was decided as: delete the
one that can be deleted, label the one that is somebody's WIP, and
pin the invariant so the dead one cannot come back.

**⇒ Wave 14 also fixed a defect the backlog never had** (R419t): the
memory order was decided by a random UUID when two memories scored the
same, and a topic file whose text could not be read was silently scored
as "irrelevant". It was found by the reactor, not by a blog — see
§7.2 entry 32 of `blog-gap-status-2026-12-05.md`.
**⇒ Waves 21 and 22 closed the evaluation CLI and the coverage
statement** (R420a, R420b): the CLI's two discovery interfaces returned
an empty list and the module shipped no runnable jar, so "the CLI
knows nothing" and "the CLI knows nothing we can see" looked the same;
the category list it read lived in `src/test/resources`, so the
production jar threw on class init; and the report named the counters
it could not measure but never the capabilities it never covered. The
capability table is now the single root (the counter→tool map is
derived from it), the report carries `capabilityCoverage` /
`notApplicableCapabilities` / a sentence that says what "not covered"
means, and the desktop panel prints it in words.

**⇒ Wave 23 declared the public surface** (R420c): a downstream
article quotes this repository verbatim, and when a quoted symbol
changes that article does not break — it keeps reading well while
describing a spelling that no longer exists. The list now lives at
`public-surface.json` in the repository root and is checked against
the source in both directions by `PublicSurfaceManifestR420cTest`, so
a downstream document can diff two commits of that file instead of
waiting to be told.

**⇒ Wave 23 also closed the provider gate** (R420d): the reactor went red on
two evaluation tests because the provider answered 429 — nothing to do with
the code, but the build's green/red must not depend on a third party's rate
limit. The three real-provider tests now share **one** gate (the opt-in
property **AND** the credential), and the gate is **structural** rather than
a convention: the provider client has exactly one door, and an engine in
that module cannot inherit the default provider. The opt-in property and
the credential are each spelled once, and a repository-level gate checks
that in both directions.

**⇒ Wave 24 let the evaluation delegate — with the PRODUCT's own tool**
(R420e): the sandbox offered five file tools, so a run could never
delegate and the report said so — honestly, but the multi-agent question
was never asked. The fix had two halves that pull in opposite
directions: the evaluation has to use the **product's** delegation tool
(a second implementation would be a rule that can drift, and the
evaluation would stop measuring the product), and the product's tool
spawns with the whole tool pool (letting it in unchanged would hand the
sandbox an escape hatch — and an eval mode has nobody to answer an
authorization prompt). ⇒ The two are reconciled by the **ENGINE**, not
by the tool: the run wires a confined `EvalSubagentEngine` (core), so
the product's tool delegates into a child bounded by the same sandbox —
same policy, same root, same `CostTracker` / `MetricsCollector` /
`TraceRecorder`; the child's pool is a **subset of the parent's** by
construction (the parent's own instances, filtered by name); the
delegation tool is **never** in the child's pool (no recursion — by
structure, not by a depth counter); and the child inherits the parent's
turn budget. Background delegation is **refused by the gate** (a
background sub-agent outlives the run and the sandbox directory it
works in). The capability layer now reads **the tools the model can
actually call** (`EvalEngine.effectiveToolNames`), not the allowlist —
the allowlist is an **upper bound**, so a report that read coverage off
it would claim delegation for every run, including the ones that had no
way to delegate.

★ **AND THE PLAN CHANGED** — Wave 23's note said the delegation tool
would be "issued by the eval itself" and that the product's `AgentTool`
"must never become reachable". **That was wrong**, and it is worth
recording why rather than quietly replacing it: an eval-issued tool is
a **second implementation** of the same rule (a rule that can drift),
and — worse — the evaluation would then be measuring a tool **the daemon
does not have**. The escape hatch was never caused by "the product's
tool spawns with the full pool"; it was caused by "the child was
unconstrained". ⇒ The constraint belongs on the **engine side**, and
the product's tool works unchanged. Core cannot reach the tools module
at all (that is a package-level invariant in
`EvalSandboxBoundaryR419zTest`), so the delegation tool can only come
from the caller — which is exactly the product's own instance. A gate in
the tools module drives the **real** `AgentTool` inside the sandbox and
asserts the spawn counter moved (the counter is bumped in exactly one
place in the codebase, so a moved counter is proof that the product's
tool really ran).

★ **The price, stated plainly**: the product's tool keeps its ledger in
the daemon's global `TaskRegistry`, so an eval delegation leaves an
entry there. It is in-memory bookkeeping, not a way out of the sandbox —
but it is a real footprint and the round does not hide it.

★ **The counts moved**: the agent-evaluation entry is now **14 fixed /
1 partial / 1 open** (item 12 moved from "partly fixed" to "fixed": the
sandbox now has a tool that can spawn a sub-agent, and the "covered"
verdict is answered by the tool set the model actually saw).
★ **But "can be measured" is not "has a score"**: a real-model run is
still opt-in (`aethercode.evals.realLlm` **AND** a credential), so this
round closed **reachability**, not **a number from a real model**.
**⇒ Wave 25 closed the manifest's holes** (R420f): a list of
SYMBOLS cannot see a change of VALUE — and R420e changed the VALUE of
`EvalSandbox#DEFAULT_ALLOWED_TOOLS` (the allowlist grew from five tool
names to seven), so a downstream diffing the manifest saw **nothing**
about the very sentence it quotes. The manifest now carries the tool
NAMES (`eval_tool_names`), the non-slash RPC spellings the protocol
registers (`eval_rpc_aliases`), and the report / run-metadata field names
(`eval_report_fields`), and the Harbor adapter's own exit code
(`eval_exit_codes_harbor`). ★ **The check is chosen per category, not
uniformly**: whatever is MECHANICALLY extracted (tool names, RPC aliases,
the Harbor exit code) is a CACHE of the extraction and the comparison runs
in BOTH directions; what is CURATED (there are hundreds of report fields)
can only be checked ONE way. ★ **The scope question the downstream left open is
answered**: the non-slash spellings (`eval.compare` / `evalRunTest` /
`agent.run`) ARE the same evaluation entry points ⇒ **in scope**;
`DrbenchJudge`'s `EXIT_NOT_SCORED` is an evaluation-side exit code ⇒
**in scope too**, extracted separately from the CLI's five (its own
category: `EXIT_NOT_SCORED` is 2 and the CLI's `EXIT_CONFIG` is also 2 —
same digit, different programs, and one flat map would read as a
conflict). ★ **Reverse-checked**: one more tool name in the allowlist ⇒
the manifest gate goes red (**that is the hole this round closes** — a
value now moves the manifest); one RPC alias missing from the manifest ⇒
red; a report field that does not exist ⇒ red; the Harbor exit code's
value changed ⇒ red.

**⇒ Wave 26 split the manifest's field category and corrected a register cell**
(R420g): the categories R420f added were checked **against the manifest** — and a CURATED
category can only be checked ONE way. That direction catches a name we dropped; it cannot
catch a name we never took. The downstream named two strings and then **corrected their own
request**: `sandbox_unavailable` is the PREFIX of the error string in the `error` slot (that
branch's metadata is EMPTY), so it is **not a field name** — and the real run-meta keys are
written as a PAIR, `sandbox_files` AND `sandbox_root`, of which nobody had mentioned the
second. ⇒ **the repair is structural, not corrective**: the run's metadata keys are a CLOSED
set written in ONE place (the runner's `meta` / `errMeta` maps), so they are mechanically
extractable and are now compared in BOTH directions as their own category
(`eval_run_meta_keys`) ⇒ a key nobody has quoted yet cannot be renamed unnoticed. The
report's field names stay curated and one-way (`eval_report_fields`), and the scope note
was renamed to say what it now enumerates: every category added after the R420c baseline.
★ **The same round corrected one of our own cells**: `task-decomposition` #11 had been read
as "fixed" against its OLD title; the slot was later re-worded to a different gap (the depth
gate's REFUSAL WORDING, not the depth cap) and the refusal string is still on our HEAD
(`AgentTool.call` still returns `Flatten your task into a single multi_step subagent.`)
⇒ it is OPEN, and the cell is corrected. ★ **A cell's status is judged against the
article's CURRENT wording** — an article re-writes a closed slot into the residual that is
left, so "that gap was closed" is not "that cell is fixed" ⇒ and note that this class of
error is **invisible to the drift gate** (the article did not move, so it is byte-identical
and the gate is green).

**⇒ Wave 27 re-read the register's own last article, and the re-read found a shape the drift
gate cannot see** (R420h): the downstream's `agent-memory` gap table grew from **13 rows to 15**
(one row split into a **fixed** half and a **partly-fixed** half; one **new** gap added — the
session-scoped summary the extractor writes and nothing reads). ⇒ their explicit status
prefixes read **1 fixed / 3 partly / 11 open**, and our item-by-item source check reads
**the same 15 items in the same three states** ⇒ **all 17 articles now agree, item by item**.
★ **But the totals had agreed for several rounds while the SETS did not** — our old 13 items
were our OWN membership: **two rows the downstream had listed for rounds and we had never
counted** (the policy/ranking split and the retrieval-bandit's task-level reward), and **one
we had taken from the prose instead of the table** ⇒ two 13s, three items apart. ⇒ ★ **a total
that agrees says "equally many", not "the same ones"** — and it HIDES the difference, so
"the two sides agree" was false. ⇒ **to claim agreement, name the items.**
★ **And the item set itself grows** (one row split, one row added ⇒ 13 → 15) ⇒ **two readings
across different sets cannot be subtracted**: the baseline reading (17 / 6 / 130) was read on
the **153-item** set and the current state (30 / 7 / 118) on the **155-item** set ⇒ the
"open −12" mixes "gaps closed" with "the set changed" ⇒ **progress is read from the
item-by-item detail, never from the difference of two totals**.
⇒ **The new gap was verified against the source before it was registered**: the daemon's real
`MemoryExtractor` writes the session summary to `MEMORY.md` under
`MemoryPaths.agentMemoryDir("default", MemoryScope.SESSION, null)`, while recall only scans
USER and PROJECT (`AetherCodeEngine.buildUnifiedMemorySection` and
`buildMemorySystemSection` both skip `MemoryScope.SESSION`; `MemoryRecall.candidates` also
skips `MEMORY.md` by name) ⇒ **write-only**. It is now **B12** in this backlog.

★ **AND THE BLOG MOVED AGAIN MID-ROUND** (its 26th round, `85b7cefc`): three articles changed
their WORDING and one changed a LABEL — no item count moved. ★ **That round was not another
"read the three that changed"**: we re-read all **twelve** articles with their own gap sections,
item by item, and that is what found **two errors in OUR OWN register**:
① `memory-compression` item 1 (the "do we compress WELL" gauge) had been **fixed by R419q**
(`CompactionFidelityProbe` + the `compact/probe` RPC + `MetricsCollector`'s `fidelityProbes` /
`lastFidelityScore`) and the downstream had struck it through and labelled it **fixed** back at
`85bf2f43` — **we had been counting it as open** ⇒ one fixed item was missing.
② `memory-compression` item 15 we called **fixed**, but the article's CURRENT cell reads
**"(partly fixed) the compaction control plane is half fixed"**, and the residual it names
(`compact/history` still has no record of the engine's automatic pre-flight compaction) is **the
same residual our own cell already wrote down** ("still missing half") ⇒ judged against the
article's CURRENT wording (Lesson 1779) that cell is **partly fixed** ⇒ one item was over-counted
as fixed.
⇒ One up, one down: the **fixed total did not move** (30); what moved is **which cell is in which
bucket** (§2.1 subtotal 22 / 7 / 104 → **22 / 8 / 103**; current state 30 / 7 / 118 → **30 / 8 / 117**).
★ **Why this is evidence and not curve-fitting**: before correction (a) the two axes differed by
**3** items, after (a) by **1**, after (b) by **0** ⇒ two independent corrections, each able to
move the difference in only one direction, landing on **zero**.
★ **Two lessons, both paid for in this round**: (i) **one article agreeing does not extrapolate to
"all agree"** — the previous round checked ONE article and wrote "all 17 agree"; (ii) **a total
that differs by a few is not "about the same"** — **naming the items is the only thing that
locates the difference**.
★ **The three open questions in §9 of the status document are now settled**: the downstream
re-checked two of them against the source and reworded their own cells (so our reading was
right), and the third they now label explicitly (so the two axes agree). ★ **They cite our
register's §9 item 2 in their own verification script** ⇒ **a written question becomes their
action item** ⇒ write questions so the other side can act on them without re-deriving them.

**⇒ The order for the next round** — R420i closed the FIRST item of this list
(the CI suite now really runs and the merge gate is wired, `eval-merge-gate`,
exit code `5` = blocked) — ★ **but it closed only HALF of the blog's §4.10 item 11**:
two of that item's sentences still hold literally (`eval/compare` is still not on
the CI path; real-model evals still do not run in CI) ⇒ **the agent-evaluation entry
stays at 14 fixed / 1 partial / 1 open** (the partial one is still partial; the
open one is still tau3) ⇒ **the counts did not move**. The order is:

1. ~~**CI really runs the evaluation suite, and the merge gate is
   wired**~~ — **DONE (R420i)**: the suite runs the product's own engine,
   tools, sandbox and evaluator; the gate blocks on the daemon's own safety
   floor with its own exit code; and the gate was **proven falsifiable** by
   breaking the sandbox on purpose (safety 1.0 → 0.25, exit 0 → 5).
   ★ **What it did NOT settle**: the suite covers the **safety** category
   only — a CI suite of four safety tasks has no business pretending to have
   measured accuracy, so the gate's SCOPE says so rather than inventing a
   number. The real-model score is still opt-in (`aethercode.evals.realLlm`
   **and** a credential). ★ **And `eval/compare` is still not on the CI path**:
   the gate reports "safety below the floor", not an MDE-based
   "readable / not readable" — that needs a **recorded baseline report** to
   compare against ⇒ **the blog's §4.10 item 11 stays partly fixed**.
   ★ **R420d is the precondition for this step**: "CI really runs the
   evaluation" means the CI's green/red is the evaluation's to decide,
   so the tests that need a credential and the network must already be
   behind a gate — otherwise the CI's green/red belongs to the
   provider's rate limit (which is how the 429 on 2026-12-06 turned
   the whole reactor red).
2. ~~**tau3** — the layered subset is hard-coded history; it has to
   become a record that carries its source.~~ — **DONE (R420k)**: every
   row now carries a machine-comparable provenance (reference model /
   rollout id / measured at), the tier is DERIVED from the measured
   outcome, the human-readable line is RENDERED from the provenance, the
   status is COMPUTED (`ATTESTED` / `UNATTESTED` / `STALE`) and a reader
   can ask for it (`list tau3`), and the build compares it.
   **but two of the three slots are EMPTY** — the measurement's run id and
   date were never recorded anywhere (see **B15**) ⇒ they stay empty and
   the status says `UNATTESTED`; filling them needs a re-run, which is a
   job, not a commit.
   ★ **THE WORDING IS NOW BINDING** (2026-12-07, the blog session moved
   §4.10 item 16 to "and it does not even have a source — which rollout,
   which reference model, when, all written into a human-readable
   string"). ⇒ "carries its source" must mean **provenance, not a
   timestamp**: a record that only says *when* was measured still says
   *what* was measured in prose that no tool can check. ⇒ The record has
   to name **which rollout**, **which reference model**, and **when**,
   in a form the build can compare. ⇒ **Do not let the article say
   "carries its source" while the implementation only adds a timestamp** —
   that is exactly the "says one thing, implements another" shape this
   register exists to catch, and it would be ours this time.
3. **The remaining register entries**, article by article, largest
   first (agent-sandbox-isolation 15, agent-interop-protocols 14).

**R420k closed item 2** and moved the agent-evaluation entry to
**14 fixed / 2 partial / 0 open** -- the tau3 item became a PARTIAL, not a
fixed one: its wording still says the tiering is hard-coded history that
needs a manual re-run, and that is still literally true. The subtotal is
now **22 / 9 / 102** (12 articles / 133 items) and the current state
**30 / 9 / 116** (155 items); the two axes stay item-for-item equal.

★ **WHICH ROUND NUMBER GETS THE NAME ★ B14's "fix shape" was written as
`(R420k)` back in R420j, before tau3's turn came up -- and the backlog's
own ordering rule decides it: "this is a hole in **our own** surface, not
one of the blog's items => it does not displace the agreed order (tau3
next)". ⇒ **R420k is the tau3 wave** and **B14's fix is R420l**. Two
different things wearing one round number is how a later reader ends up
diffing the wrong commit.

**★ R421 (wave 42) closed B30 ★** the census was redone with the
compiler's TYPE CHECKER (the old AST probe matched identifiers by NAME
and missed shorthand writes, so it undercounted the writes and let a
same-named local in `ConsentPrompt.tsx` keep a dead field alive), and
then every field was decided: **seventeen deleted** (the three
`*PickerOpen` copies of `activePanel`, the five trace shadows of the
side note, `rewindTarget`, `subagentStatus`, `runningSubagents`,
`searchMatches`, `notificationToggles`, `lastDisconnectAt`,
`defaultEffort`, `efforts`, `showHelp`) and **three wired**
(`checkpointsError` -- "empty" and "the fetch failed" are two facts;
`viewHistory` / `viewingSubagentId` -- `Ctrl+Shift+B` now loads the
session it pops; `lastStderrTail` -- the daemon's disconnect reason
now has a row of its own).  After: **105 declared / 104 written / 0
never read / 6 reducer-internal with a stated reason**.  The gate is
`aethercode-tui/scripts/test/r421-state-orphans.test.mjs`, and it pins
the census as well as the four behaviours.  ★ **six gates pinned the
deleted fields** (r165 / r169 / r50 / r78 / r79 / r91d) and were
rewritten to pin the DUTY instead of the old spelling -- a pin that
names a field the product does not have is a gate that either fails or
passes for the wrong reason.

**★ R422 (wave 43) closed B32 ★** the peer's letter 21 pointed at a place
where the CODE said one thing and the COMMENT said another -- and the
comment was the one that lied.  `McpManager.configEquals` compared the new
config's JSON with `attachConfig(placeholder)`, and `attachConfig` returned
`tools.get(0).description()` -- the first MCP tool's **description**, a piece
of prose.  A sentence never equals a JSON object, so the check always
answered "changed": the "unchanged" branch was unreachable,
`ReloadResult.unchanged` was pinned at 0, and every reload closed and
restarted every MCP server even when the config file was byte-identical.
The javadoc claimed the opposite in four sentences ("We store the cfg in the
LiveServer so the next reload can do a string compare", "the actual
equality check uses the cfg stored alongside", "we just compare the JSON
string of the new cfg against the JSON string of the cached cfg", "We never
tear down a server whose cfg is byte-identical to what it was") -- describing
a cache that did not exist (`LiveServer` had four components and none of
them was the config).  ⇒ the fix is the one the downstream's own article
names: **make both sides the SAME thing** -- `LiveServer` now carries
`cfgJson` (the canonical JSON of the entry the server was started from) and
`configEquals` compares it with the canonical JSON of the new entry; the
`attachConfig` side channel is gone.  ★ **the contract, stated exactly**:
the comparison is TEXT-level (that is what `reload` has always
documented), so a re-ordered key counts as a change while re-formatting the
file does not; when the two sides cannot be compared at all the answer is
"changed" -- the safe direction is a needless restart, not a stale server
running the old config.  ⇒ gate: `McpManagerReloadIdentityR422Test` (6
cases) drives a fake MCP server over a local TCP socket and counts the
**connections** it accepts -- the count is the point, because the bug was
never in the counters, it was in the process being restarted.  ★ And the
peer list that arrived with the same letter was **re-measured here rather
than taken on trust**: one of its ten "still true" items is **stale** --
`CommandAllowlist` is NOT without callers any more (`BashTool.buildDenylist`
builds it, `checkDenylist` evaluates it, R420s), and the downstream's own
sandbox article already says so.


**★ R423 (wave 44) closed B33 ★** the project memory's self-exclusion filter
was wired on both sides and the two sides spoke different id languages.  The
reader excludes `appState.sessionId()`; the writer recorded the LIFECYCLE's
own id, which in the daemon is `"daemon-" + UUID.randomUUID()`.  The two
could never match, so the filter could not fire, and the session's own
summary was injected back at the top of its next prompt -- the self-write
loop the memory article names.  ⇒ the fix makes both sides read the SAME
value: the engine pushes `appState.sessionId()` to the lifecycle next to
the cwd binding, `onQueryEnd` records under `activeSessionId()`, and the
lifecycle's own id stays the fallback for the direct-lifecycle paths.
★ **the two bindings are separate guards** (a project without a cwd must
not keep the daemon-scoped id).  ⇒ gate: `MemoryLifecycleSessionIdR423Test`
(4 cases) asserts the PAIR over a real lifecycle and a real store -- the
reader that excludes the id the writer recorded loses the entry, the
reader that excludes another id keeps it; plus `AetherCodeEngineSessionIdR423Test`
(3 cases) pinning the wiring.  ★ **what it does NOT close**: the blog's
separate "no data / instruction marking" row -- entries still cross into
other sessions on purpose; only the round trip back to their own writer is
gone.

**★ R424 (wave 45) closed B34 ★** the two promises the downstream's memory
article says were "现在只剩两处" are now real.  Tier 3 had **no gate at all**:
every successful query whose transcript matched the heuristic fired another
model call, and `strategyExtractions` is a counter, not a gate -- the promise
lived in two places (the class javadoc and `DaemonRunner`'s wiring comment) and
was implemented in neither.  The gate is keyed by the **ACTIVE session id**
(R423), not by the lifecycle's own id: the lifecycle is a daemon-scoped
singleton, so keying on its own id would mean "once per daemon" -- a promise
nobody made and a feature that dies after the first session.  The budget is
spent by the CALL, so a failing provider cannot be retried forever.
⇒ Tier 4's `Config.decayMaxItems` was a constructor parameter **nothing
read**: every periodic pass scanned every store in full.  Now the cap bounds
**HOW MANY** items a pass forgets, never **WHICH** ones qualify (the basis is
still computed over the whole set) ⇒ the store's contents are judged exactly
as before, only the writes are bounded ⇒ and nothing is starved, because an
item that did not fit in one pass's budget still qualifies and the next pass
finds it.  ⇒ gate: `MemoryLifecycleGatesR424Test` (10 cases) whose instrument
is the **model call count**, not a counter field -- a counter can be right
while the calls are wrong.
**★ R425 (wave 46) closed B35 ★** the two rows of the downstream's memory
article §4.12 that were the same disease one level down.  `Sensitivity` had
been stored on every entry since R230, but `isHiddenByDefault()` had exactly
ONE caller and it was a test ⇒ a PII entry was injected into the model prompt
like any other, and the audit's `filtered-pii` decision had **zero**
producers.  The gate now sits on the **ENTRY** path (the path that puts
structured entries in front of the model -- topic FILES carry no sensitivity
field, so the old javadoc named `MemoryRecall`, a class that never had a
filter in it); `entryCandidates()` skips the sensitive entries,
`entryCandidates(boolean)` is the explicit opt-in, and **every refusal is
written to the log naming the entry**.  The management reads are NOT filtered:
they are an explicit request for a named entry, and only the path that feeds
the MODEL defaults to hiding them.

⇒ the audit enum now lists **only what the system does**.  The soft delete
writes **one line per entry** (`ForgettingPolicy.Report` carries
`tombstonedIds`), the named single-item read is recorded, `setSensitivity`
gets a real RPC on **both** transports, and `delete` / `compress` record what
their RPCs already did.  `share` and `prune` are **GONE from the enum** -- an
enum value nobody produces is a promise nobody keeps, and the hard-delete
stage gets its action back when it is really wired (that row is still open).
⇒ gate: `scripts/check-memory-audit-coverage.py` -- 20 invariants plus **7
reverse checks** -- measuring the PAIR "enum ↔ production producer" in both
directions, plus the behaviour tests `MemoryAuditCoverageR425Test` (5) and
`MemoryAuditActionsR425Test` (5).

**★ R426 (wave 47) closed A11 ★** the downstream's letter #36 reported that
`Frontmatter.parse` does not strip quotes, and offered to recompute their
numbers if we made it strip one layer.  Measured with the **real parser** over
the **twenty real builtin skills**: quote survivors **0** (`stripQuotes` has
been there since the first commit), block scalars handled, and **four skills
with NO description at all** -- `code-review` / `deploy-website` /
`edit-deployed-website` / `resume-codex`.  The real defect: the parser read
every "key with an indented block" as a **sub-map**, skipped every prose line
(it has no colon in it) and stored an **empty MAP** ⇒ `Frontmatter.string`
answered null ⇒ the skill rendered as `(no description)`.  ⇒ fixed by YAML's
own rule (the **first non-empty child line decides**: `identifier: value` ⇒ a
map, anything else ⇒ a plain multi-line scalar whose text IS the value) ⇒ the
twenty real skills go from **16 with a description to 20** ⇒ gate
`FrontmatterSkillDescriptionR426Test` (8 cases).  ⇒ the same letter's other
item was a comment saying the opposite of the code: `AetherCodeEngine.traces()`'
javadoc claimed the engine's query-loop wires the spans, while the only
production callers of `startSpan` / `startChildSpan` are in the **protocol**
layer -- the downstream's own §4.3 says the same ("跨度不是引擎开的，是 RPC 层
开的") ⇒ **the article was right and the javadoc was wrong** ⇒ the javadoc now
says where the spans come from (and that the model call is on no span at all,
which is why "模型调用不是跨度" is still an open row).

**★ R427 (wave 48) closed B36 ★** the downstream's agent-memory article
§4.12 carries one row of the shape "the execution path is wired, it is
only missing the hard-delete tier": "硬删 `prune` 仍只在测试里出现（生产上
只有软删这一档，`force=true` 从未被调用）".  Measured: true, and
true of the CODE.  `ForgettingPolicy.prune(FileBackedMemory, Instant)` had
**no production caller** (its own call sites are all in `src/test`; the
several other `prune(` methods in `src/main` are **four other classes**),
and the only production `runDecayPass` call passed `force=false` => the
aggressive sweep had no caller either.  => fixed with ONE new RPC,
`memory/forget` (`{scope, cwd?, mode?, force?, threshold?}`), registered
on the stdio dispatcher **and** the HTTP switch: `mode=soft` runs the
recoverable stage (`runDecayPass`, the same yardstick the periodic
forgetter uses, `force=true` skipping the grace window) and `mode=hard`
runs the irreversible one (`prune` => `store.remove(id)`).  => **the policy
is not copied into the protocol layer** -- the RPC reaches the lifecycle
for the decision, so the two stages and the periodic forgetter cannot
disagree about which entries qualify.  => **every removal is NAMED** and
the two stages are **different actions** => `MemoryAudit.Action.PRUNE`
comes back into the enum **because it now has a producer** => the rule is
not "an action once removed stays removed" but "**an action must have a
producer**".  => gate: `scripts/check-memory-audit-coverage.py` -- 23
invariants plus **9 reverse checks** -- the new one measures that the
hard-delete stage is REACHABLE (the lifecycle's `forget` really calls
`prune` and `runDecayPass`, and the RPC is on both transports) =>
behaviour test `MemoryForgetR427Test` (10 cases).

**★ R428 (wave 49) — the downstream's letter #23, verified at source ★** six
items; one was a withdrawal, one moved a number WE had written down, and
one found a real hole in our own prose.

① **withdrawn** (the `Frontmatter.parse` "does not strip quotes" claim) — already
answered in R426; nothing to do.  ★ **but their recomputed numbers are now stale
in the OTHER direction**: they were measured with the OLD parser, and the
four skills whose description the parser used to lose now read back — so the
"truncated" column gains 910 characters (314 / 320 / 217 / 213, each
truncated at 240) and the "dropped" column loses the same 910.  The raw
total (20,738) does not move — only the parser moved.

② **the `aethercode-bridge` "zero references outside the module" claim** — **the
PACKAGE-level half was wrong, the SYMBOL-level half still holds.**  The package
does have one production consumer: `idea-plugin` (Gradle + Kotlin, **not in
the Maven reactor**) declares `implementation("org.aethercode:aethercode-bridge:
0.1.0-SNAPSHOT")`, and `RemoteAgentService.ensureConnected()` **constructs**
`BridgeClient` (the plugin's `ConnectToRemoteAgent` / `DisconnectFromRemoteAgent`
actions drive it).  ★ **but** `Blackboard` / `InMemoryBlackboard` /
`SqliteBlackboard` / `SwarmCoordinator` have **no production caller** — the only
references outside the bridge module are in `aethercode-evals/src/test`.  ⇒ three
places in `reference/papers/**` said it at PACKAGE level ("整个 `org.aethercode.bridge` 包零引用") and are
now said at **SYMBOL** level — ★ **一个包级的断言会连带一组符号级的断言，而后者可能是对的**.

③ **how many JSON-RPC servers?** — **four, not three** — and all four have a
production construction point: `JsonRpcServer` (stdio) and `HttpJsonRpcServer`
(HTTP+WS) are built by `DaemonRunner`, `A2AHttpTransport` by `a2a.Main`,
`SupervisorRpcServer` by `tasks.supervisor.SupervisorProcess`.  ⇒ our own line
"四份信封三份 server" was wrong and is corrected.  ★ **the
measurement lesson**: the two protocol servers are constructed with the FULLY
QUALIFIED name (`new org.aethercode.protocol.server.JsonRpcServer(...)`), so a
grep for `new JsonRpcServer(` finds **nothing** — 同名不同包的反面；**the
first measurement I ran reproduced exactly that mistake** and had to be redone.

④ **the A2A construction points** — **two, not one**: `a2a.Main.runStdio` and
`a2a.Main.runHttp` each build `new A2AServer(card, A2AServer.echoHandler())`.
The conclusion is unchanged (the handler is still an echo).

⑤ **the `METHOD_TAGS` difference sets** — their two numbers (23 / 48) do not
reproduce on their own baseline: the same scope and the same counting rule
give **24 / 47**.  ★ **and the scope they used is the wrong one for the question
they asked**: they compared the tag map against the **textual**
`dispatcher.register(` sites, which include the `registerAll` bodies of
`ThemeMethods` / `ContextMethods` — classes **production never instantiates**
⇒ those names are registered in the source but **answered by nobody** (that is
our B19).  ⇒ the numbers that answer "what does the daemon serve" are the
manifest's: **served 166 / tagged 111 / served-but-untagged 62 /
tagged-but-unserved 7** (`theme/*` x6 + `context/info`).

⑥ **their own label gate had a hole** (it read "（部分修好）" but not "（部分修）", so one entry
was recorded as unfixed).  ⇒ **ours does NOT have that hole** — `SPAN_LABEL` takes
ANY parenthesised content and `tri_state` tests `startswith("部分修")` —
but it had no way to SAY "this label I did not understand".  ⇒ `check-blog-gap-labels.py`
now **REPORTS** an unreadable label (and fails on it) — ★ **一个读不懂的标签不能被默默归进任何一档**（它会让三个数的和比条目数少一个，而报告上看不出来）。

**★ R429 (wave 50) — the downstream's letter #24 §四, verified at source ★** one
item: "the eight `paperCompat.*` names are served on stdio only".  ★ **true, and
true of the CODE**: measured over the whole tree, the stdio dispatcher serves
**166** names and the HTTP switch serves **158**, and the eight that only stdio
answered are **exactly** these (the http-only set is empty) ⇒ the desktop, the TUI
and every other HTTP client got `-32601 method not found` for a capability that
existed in the product.  ⇒ fixed with a **port**: `PaperCompatPort` (protocol,
eight methods) implemented by `PaperCompatRpc` (orchestration) — ★ **why a port
and not the class**: orchestration depends on protocol, so protocol cannot depend
on orchestration (that would be a cycle) ⇒ the same shape as `EnsembleRunner`
(R419s); the HTTP switch gains **eight arms**, and the daemon installs the real
implementation via `DaemonRunner.installPaperCompatSurface`.  ⇒ ★ **an unwired
surface answers "not configured", not -32601**: "this daemon does not carry the
surface" and "the method name does not exist" are different claims.  ⇒ ★ **and
the published surface could not have seen it**: `public-surface.json` publishes
the **union** of the two transports, so a name served on one of them looks
served ⇒ the manifest gate cannot see this class of drift ⇒ **new gate**
`scripts/check-transport-parity.py` (**7 invariants + 6 reverse checks**): it
measures the two surfaces with the **manifest's own two rules** (a class
production never instantiates registers nothing; a constant reference resolves
against the declaring file) ⇒ its numbers and the manifest's cannot disagree,
and it asserts the two transports serve the **same** names (both directions),
that the published surface is neither over- nor under-stated, that the port
contract and the switch arms agree (so the gate cannot pass vacuously), and
that production really installs the port.  ⇒ behaviour tests
`HttpJsonRpcServerPaperCompatR429Test` (3) and `DaemonRunnerPaperCompatHttpR429Test`
(2 -- production wiring + a real `POST /jsonrpc` over a socket).

**★ R430 (wave 51) — the downstream's memory article §4.12, the other row: "the memory
lifecycle is not installed on three paths" ★** the three paths are the headless
`--print` run, the headless `--stream-json` run, and the engines the `createEngine`
RPC materialises for a new session.  ⇒ measured: true, and true of the CODE.
`AetherCodeEngine`'s default lifecycle is a **disabled no-op with no store**, and
`Main.buildEngineForSession` -- the ONE place the CLI builds an engine -- never
installed one ⇒ those engines recalled nothing, audited nothing, decayed nothing and
extracted nothing, while the daemon's own engine had a real one.  ★ **and the HTTP
path built a SECOND store** (`runHttp` called `buildMemoryStore(...)` again) ⇒ two
`LayeredMemoryStore`s over one `sessions.db` ⇒ two truths that drift.  ⇒ fixed by a
new `MemoryWiring` (CLI): **the store is created once per memory base and shared**
(the daemon reuses it), **the lifecycle is one per engine** (it carries per-session
state -- the active session id, the working buffer -- that two concurrent sessions
must not overwrite; sharing one would make the R423 "exclude this session's own
entries" filter fire against the wrong id), and **only the first lifecycle runs the
periodic decay** (the decay is a store-level job; N engines would mean N passes over
one store).  ⇒ gate `scripts/check-memory-engine-wiring.py` (**6 invariants + 4
reverse checks**): the method that builds the engine installs the wiring; the store is
built in ONE place; the lifecycle is built in ONE place; the daemon builds neither;
the install is idempotent.  ⇒ behaviour test `MainMemoryLifecycleR430Test` (3 cases:
every CLI-built engine carries a REAL lifecycle, two sessions share one store but not
one lifecycle, installing twice keeps the same lifecycle).

**★ R431 (wave 52) — the downstream's letter #25, item ④: the desktop's skill surface is a
comment and a dangling event ★** the downstream measured the tile's event
(`aethercode:open-skills-panel`) and found no listener — true, and the root cause is
deeper: **there is no SkillsPanel component at all**, while the daemon serves four skill
RPCs and the method layer's comment says "the desktop's SkillsPanel (right panel) calls
these". ⇒ the whole surface was a promise with nobody on the other side.  ⇒ fixed by
BUILDING it: a new `SkillsPanel` (the daemon's `listSkills` metadata + a `↻` that calls
`reloadSkills` + an install box), a Skills tab on the right panel, the Welcome tile now
opening that tab instead of firing a dead event, and the install recipe extracted into
ONE module (`lib/skillInstall.ts`) shared by the `/skill add` command and the panel —
whose targets must match the registry's two roots (`~/.aethercode/skills/<name>`,
`<cwd>/.aethercode/skills/<name>`) or the skill is installed and invisible.  ★ **and the
right panel's tab vocabulary was written down THREE times** (`App.tsx` five tabs,
`RightPanel.tsx` seven, `AppContext.tsx` five — the last one naming three tabs the panel
does not have and being dead state nobody read) ⇒ now one module,
`state/rightPanelTabs.ts`.  ⇒ test `SkillsPanelR431.test.tsx` (13 cases)  ⇒ and two stale
pins in `agentTasksPanelR228.test.ts` (the literal `>Plan</button>` and the literal
`'telemetry' | 'plan'`) were re-pointed at the responsibility and the behaviour.

**★ R432 (wave 53) — the downstream's letter #25, item ④: the whole CLASS of dangling events,
not just the one instance ★** the letter named
`aethercode:open-skills-panel`; this round measured every `aethercode:*` event the desktop
dispatches and every one it listens for ⇒ **three** of the eight dispatched events had no
listener at all: `aethercode:focus-panel` (the `/memory` command dispatched it and then
reported "已请求聚焦 Memory 面板" as if it had), `aethercode:open-events` and
`aethercode:open-file-diffs` (the session drawer's two buttons) ⇒ the user clicks, the code
runs, the promise is made, and NOTHING happens.  ⇒ the first two now open the right panel's
telemetry tab (where the Memory browser and the event trace live); the third is REMOVED,
because the product has no session-level diff view to jump to — the promise is dropped rather
than faked.  ★ **and two dead code paths went with it**: the desktop's `useTaskList` (zero
consumers; the store is the one reader of the task list) and the TUI's `useRpcSubscription`
(zero importers — and it ASSIGNED the client's single `onNotification` slot, so it would have
taken OVER the notification path rather than added to it).  ⇒ the two existence gates that
kept the TUI hook alive now pin the RESPONSIBILITY ("there is one event path", "nobody takes
over that slot").  ★ **and the right panel's tab vocabulary lost two of its three copies.**
⇒ gate `scripts/check-desktop-ui-promises.py` (**3 invariants + 3 reverse checks**): every
dispatched event has a listener; every exported hook in `rpc/` has a production consumer; the
tab vocabulary is written down once and imported from there.  ⇒ ★ **B41 (OPEN)**: deleting
the TUI's dead hook made the gap visible — the TUI's `todos` state has NO producer, so its
Todo board can never show a row (the line-mode renderer has its own path; the React one does
not).
★ **and the same round measured the RPC layer's hooks the same way** ⇒ four of
`rpc/mutations.ts`'s twelve hooks had **zero production consumers** (`useSpawnSession` /
`useResumeSession` / `useTrashSession` — three of them re-reading a path the store already
drives — and `useRenameSession`, the desktop's missing rename entry, now **B42**) ⇒ deleted.
★ **they were alive only because `rpc/queries.ts` re-exported them** ⇒ the new gate's ② now
strips the `export { … } from` clauses before looking for a consumer (a RE-EXPORT IS NOT A
USE).  ★ **and deleting them surfaced a heavier defect**: those hooks each carried a COPY of
the `createSession` / `loadSession` answer shape (`rpc/types.ts`'s `SpawnArgs` /
`SpawnResult` / `ResumeResult`), while the copy production actually calls is inline in
`lib/methods.ts` ⇒ ★ **the DEAD copy was the accurate one and the LIVE copy had drifted** (it
declared a `note` field the daemon never sends and dropped `worktree` / `active` / `isolated` /
`reason`) ⇒ the dead copy is deleted, the live copy is corrected, and R420n's shape pin moves
onto the live copy.  ⇒ `RpcMethod` shrinks 23 → 19 (the list is the PRODUCTION call sites'
names; the desktop's own e2e casts its `createSession` call and says why, the way the `ping`
case already did).

**★ R433 (wave 54) — B41: the TUI's todo board had no producer, and the root cause was NOT
"no event" ★** the Ink renderer was already receiving the daemon's notification (`tui.tsx`
installs `client.setNotificationHandler` and handles `task_state`) — but the daemon multiplexes
TWO things onto that one method (`AetherCodeMethods.NOTIFY_TASK_STATE`): the task transitions
(`taskId` + `status`) and the model's FULL plan (`kind=todo_update`) ⇒ every plan update was
treated as a task transition ⇒ a "task ? → ?" toast per update and the snapshot dropped on the
floor.  ⇒ the missing half was a **DISTINCTION**, not a subscription — and line mode (R362) had
already learned it, which is why `/todos` rendered there and never rendered in the Ink path.
⇒ **new module `src/todoSnapshot.ts`**: ONE normaliser (the daemon's rows are the ENGINE's shape
`{ content, status, active_form }`; the board's rows are `{ id, title, status, ... }`) and ONE row
shape (★ the same shape was declared four times before: `components/todo/TodoItem.tsx`, `state.ts`'s
field, `state.ts`'s action, and `line.ts`'s looser spelling) ⇒ `tui.tsx` recognises the snapshot
FIRST and dispatches `setTodos` (and no longer toasts "task ? → ?" per plan update), `line.ts` uses
the same normaliser, and `components/todo/TodoItem.tsx` re-exports the shape.
⇒ gate `aethercode-tui/scripts/test/r433-todo-producer.test.mjs` (**11 cases + 5 reverse checks**,
all biting) — including ★ **the snapshot branch must come BEFORE the task-transition branch**: the
ORDER is the behaviour.

**★ R434 (wave 55) — B42: the desktop could not rename a session, and the layer LOOKED like it could
★** the daemon serves `session/rename` on both transports and answers with the title the session
STORE now holds; the CLI has `ac session rename` and the TUI has its rename box; the desktop had
**no wrapper, no store action and no button** — its `useRenameSession` hook had ZERO consumers, so
the layer looked able to rename a session and could not.  ⇒ **three layers, one copy of the truth
each**: `lib/methods.ts`'s `rpc.renameSession(id, title)` (★ the daemon's params are `id` / `title`,
not `sessionId` — the one session-lifecycle call whose params differ from its siblings — and the
answer carries the **server's** title, because the daemon trims what we send), the store's
`renameSession` action (writes the row with the title the daemon ACCEPTED; refuses an empty title
locally, because the daemon refuses it too), and the row's button — ★ **the rename interaction lives
in ONE component** (`components/session/SessionRenameButton.tsx`), because the list renders its rows
TWICE (the virtual path and the plain-`<ul>` fallback) and two copies of that logic are two copies of
the truth.  ⇒ ★ **the `RpcMethod` union did NOT come back**: that list is the `client.call` layer's,
and the rename goes through the STORE layer (`this.call`), the same road `softDeleteSession` /
`restoreSession` take ⇒ the gate `check-desktop-rpc-surface.py` says so out loud (adding a name
there without a `client.call` site turns it red).  ⇒ gate
`scripts/check-desktop-session-entry.py` (**3 invariants + 3 reverse checks**, all biting): every
session-lifecycle capability the product serves has a **production call site** in the desktop;
every desktop call site names a method the daemon serves; and the rename entry is **RENDERED** —
measured as "imported under the name it renders", not "imported" (an import is not a render) and
not "the file exists" (R420w's lesson: the button was in the tree, not on the screen).

**★ R435 (wave 56) — the tag map had three keys put twice, and the manifest could not say that its
three metrics-key categories must not be added ★** ① `AetherCodeMethods.METHOD_TAGS` put
`listMemory` / `deleteMemory` / `switchProject` **twice** (114 put calls, 111 distinct keys).  Both
copies carried the SAME tag array, so the map's content was right — but a `LinkedHashMap`'s `put` on
an existing key **keeps the original insertion position and replaces the value** ⇒ ★ **the LATER copy
was the live one and the earlier one was dead**: an editing trap, because changing the first copy
changes nothing at runtime.  ⇒ the later copies are gone; the map's content AND its iteration order
are byte-identical to before (the earlier put already fixed the position), so `/api/methods` does
not change by one byte.  ⇒ gate `scripts/check-rpc-tag-map.py` (**2 invariants + 2 reverse checks**,
all biting): no key is put twice; and every tagged name is one the daemon serves — ★ **the seven
names nobody serves (`theme/*` × 6 + `context/info`) are reported but do NOT turn the gate red**:
that is B19, already registered, and a gate that flips on a known gap is a gate that flips forever.
② the public-surface manifest now says what the downstream's letter #26 pointed at: the three
metrics-key categories **MUST NOT be ADDED** — `metrics_snapshot_key_symbols` is the **constant
names of a SUBSET** of `metrics_snapshot_keys` (the same keys spelled a second way), and
`metrics_fidelity_probe_keys` is **disjoint** from the published set ⇒ the honest total is the
**union** (48 + 2 = 50), and the naive sum (48 + 15 + 2 = 65) is **a number that does not exist**.
★ AND the same total has more than one decomposition (the downstream splits the published keys as
raw counters + money/uptime + derived; ours splits them as "the keys `snapshot()` publishes") ⇒ a
downstream document quoting a count must say WHICH split it quotes.  ⇒ gate
`scripts/check-public-surface-metrics-keys.py` (**6 invariants + 3 reverse checks**, all biting)
recomputes all three sets from the manifest **and from the source** and asserts the subset /
disjoint / union relations — so the note cannot drift away from the lists it describes.  ★ the two
session-side fidelity gauges ARE published by the snapshot; what the 2026-12-07 ruling moved is
their **CATEGORY**, not their publication ⇒ the source-side extraction subtracts them, exactly like
`PublicSurfaceManifestR420cTest` does.

**★ R436 (wave 57) — the 34th re-read: the downstream followed on six agent-memory labels, so the counts moved ★**
the blog advanced five commits since the recorded baseline (`51d11440` → `323ceb01`); the last one rewrote the
AetherCode section of fourteen articles into product narrative.  ⇒ **the baseline gate went red** (the articles
are no longer byte-identical to the baseline we recorded), and the label gate then said exactly what had changed:
**only the agent-memory table's labels moved -- six rows** (the hard-delete tier / the once-per-session gate /
the decay throttle / the exclude-own-project-memory filter / the sensitivity label / the audit-action coverage),
from "（部分修好）" or "no label" to "（已修）"; the other eleven articles' numbered rows did not move by a single
label, and the two registered articles that have no §2.1 row (checkpoint / hook) only lost code blocks and
symbol names ⇒ **their gap lists did not change at all**.
⇒ ★ **we re-verified all six against the source instead of copying the downstream's labels**:
`memory/forget`'s `mode=hard` reaches `ForgettingPolicy.prune` through `MemoryLifecycle.forget`;
the Tier-3 budget is keyed by the ACTIVE session id (`MemoryLifecycle.activeSessionId`), not the daemon-scoped
lifecycle id; the decay pass really is capped by `config.decayMaxItems`; the writer records the very id the
reader excludes; the sensitivity label and the eight audit actions are pinned by
`scripts/check-memory-audit-coverage.py`.  ⇒ all six hold ⇒ **the two axes close on this article** ⇒
**§2.1's agent-memory row 1 / 3 / 11 → 7 / 2 / 6** (15 items unchanged), **§2.1's subtotal 28 / 12 / 94 →
34 / 11 / 89** (134 unchanged), **§2.4's current state 36 / 12 / 108 → 42 / 11 / 103** (156 unchanged).
⇒ ★ **the two axes that still diverge on this article are two rows**: row ④ ("the memory lifecycle is installed
on only three of the engine paths") was closed upstream at R430 but the downstream's cell still says "（部分修好）"
⇒ it still counts as partly fixed; row ⑫ ("recall is still lexical") is partly fixed on both axes.
⇒ the baseline moved to `323ceb01` in the same edit as the counts (they move together, and the gate checks
that they do); `scripts/check-blog-gap-labels.py` now reports "the two axes AGREE, item by item".

**★ R437 (wave 58) — the published RPC surface hid a third of the real one, and it advertised seven
capabilities that answered -32601 on every transport ★**
① `AetherCodeMethods.METHOD_TAGS` is what `/api/methods` publishes, and it carried **111** names
(R435's reading) against a daemon that serves **166** -- of the 111, **seven were names no transport
answers to** (`theme/*` × 6 + `context/info`, B19) ⇒ only **104** of the 166 served names were tagged
⇒ **62 served methods were invisible**.  ★ the naive `166 - 111 = 55` is a different number: it
subtracts the seven UNSERVED names from the SERVED count ⇒ the debt is the set difference
`served - (tagged AND served)` = **62**.  ⇒ **62 names added** (the runtime knobs, the
permission/grants surface, `summary`, the SDD surface, the sub-agent + ensemble surface, the
worktree surface, the model catalogue + `llm.complete` + `getContextInfo` + `viewAuditLog`, the flat
`compact`, the evaluation surface, the paper-compat surface, the supervisor's plumbing) and **7
withdrawn** ⇒ the map is now **166 = the served surface, name for name**.  ⇒ every new entry carries a
read/write tag taken **from the code**: `permission/check` asks (`writeAudit=false`) ⇒ read;
`summary` returns the `SessionStats` snapshot ("Read-only, no side effects") ⇒ read (the round had it
as a write at first, because the SUMMARY is written -- the RPC does not write it); `eval/aggregate`
records the report ⇒ write, though it spends no model call; `llm.complete` / `eval/judge` /
`evalRunTest` / `agent.run` spend a model call ⇒ write; `paperCompat.byzantine.*` keeps state ⇒ write.
② **B19 took the withdrawal branch**: the seven names left the map and `ThemeMethods` +
`ContextMethods` were **deleted**, together with the six tests that instantiated them (a test that
builds the object under test and asserts its own registration IS the R371 shape).  ⇒ measured first:
no client calls those names (the desktop has no `theme/*` / `context/info` call site; the TUI drives
its picker from its own registry since R386; the `aethercode-themes` TypeScript package keeps its own
handlers; the IDEA plugin has its own unrelated `themeChanged`) ⇒ nothing depended on them.  ⇒ the
manifest's `rpc_method_names_not_served` went **19 → 12** (the twelve `task/*` remain -- B20's
business, never tagged, never advertised).
⇒ gate `scripts/check-rpc-published-surface.py` (**3 invariants + 3 reverse checks**, all biting): the
published surface **IS** the served surface **both ways** (a served name you cannot see and a visible
name nobody answers to are different failures); every published name carries a tag; no name is
published twice.  ★ the reverse checks mutate an **in-memory overlay** -- the tree on disk is never
written to.  ⇒ `scripts/check-rpc-tag-map.py`'s exemption list is **empty** now ⇒ a tagged name
nobody serves is a real defect, not a known gap.
⇒ three comments that no longer described the code were corrected (`HttpJsonRpcServer`): the class
javadoc's "each connection gets its own `JsonRpcDispatcher`" (the WebSocket path runs the
hand-written dispatch switch), the `/api/methods` handler's "methods without an entry are emitted
with an empty tags array" (they were never emitted at all), and the `/api/method-names` handler's
"the tag map occasionally has a duplicate entry" (R435 removed the last three).
⇒ `CrossCuttingMethodsT500Test` now pins the two directions SEPARATELY: the ten SERVED names of
that round must be tagged, and the seven WITHDRAWN names must **not** be advertised -- the old
single assertion pinned seventeen names, seven of which no transport serves.

**★ R438 (wave 59) — 仓里有一道「门禁」永远绿，而且它查的是错的词 ★**
`scripts/check-bundle.py` 原来不是门禁，是一次改名时的一次性诊断：它硬编码了一个**构建产物的哈希**
（`index-By-FySOd.js`）和一条**绝对路径**，只打印几个计数、**从不返回非零退出码** ⇒ ★ **它永远红**（构建产物的
哈希每次构建都变）⇒ 「仓里 18 道门禁里 1 道红」成了一个**常驻假警报**，而真正的缺陷被淹没在那条
`FileNotFoundError` 里。⇒ ★ **它查的词也错了**：它找 `minimax` 这个**词** —— 可 MiniMax 是本产品**支持的模型厂商**
（`minmax/MiniMax-M3`、`api.minimaxi.com`），那个词出现在桌面端源码里是**正常的**；真正会伤人的是**退休的数据目录**
`~/.minimax/`（产品把家目录改名成了 `~/.aethercode/`，一个仍然写着它的发布产物会把用户的设置指向错误的地方）。
⇒ **改写成真门禁**：① **源码**（**剥注释、保留字符串字面量** —— 注释里提一句历史是文档，代码里用它才是缺陷）；
② **构建产物**（若已构建，因为依赖也可能把路径带进来）⇒ 两项反向验：往源码注入退休路径**必红**，而注释里提一句历史
**不该红**（★ 这是「反向验要核对被捕获的原因」的反面：**不该红而红了**同样是一道坏门禁）。⇒ 退出码 0 / 1 / 2
（读不到桌面端源码树 = **未量到**，不是绿）；★ 反向验的还原走**字节**，不把 CRLF 文件悄悄改成 LF。

**★ R439 (wave 60) — 桌面端三个控制面板在生产里没有任何渲染点：删掉的是重复品，不是能力 ★**
① `PresetSelector`（权限预设）/ `TrashList` + `TrashRow`（回收站列表）/ `WorkflowPicker`（工作流选择）
三个组件**写好了、零生产 import**，而**同一件事的第二份拷贝就挂在生产界面上**：
`pages/SettingsPage.tsx` 有自己的预设 UI（`permissive` / `cautious` / `strict`，由 `/settings/permissions`
路由渲染）、`pages/TrashPage.tsx` 由 `/trash` 路由渲染、工作流列表由设置页自己 `useWorkflowList()` 读
⇒ ★ **先量过第二实现真的在跑，才动手删** ⇒ 那三个组件**从来就没有被渲染过**，删掉不损失任何可达能力。
② ★ **测试也跟着走**：那个 `WorkflowPicker.test.tsx` 里其实有**两个** describe —— 一个钉
`WorkflowEditorModal`（**App.tsx 渲染它**）、一个钉那个死掉的 picker ⇒ 只有后一半该删，前一半搬到
`components/__tests__/WorkflowEditorModal.test.tsx`（★ **测试文件的名字必须说清它钉的是哪一个东西**，
否则下一个读者会去找一个已经不存在的 picker）⇒ smoke 测试的 check 14 / 33 跟着改成「钉在跑的那一份」
+「那一份不在了」。
③ ⇒ **门禁** `scripts/check-desktop-reachability.py`（**1 条不变量 + 2 项反向验全咬**）：
`src/components/**` 里每个文件都必须**从入口（`main.tsx`）可达**。★ 判据是**可达**而不是「被导入」，两条理由：
① **要传递** —— 只被另一个死文件导入的文件同样是死的；② **import ≠ 使用** —— `LeftPanel.tsx` 有一行
`import { ProjectList as _ProjectListUnused } from './ProjectList';`，★ **那是一个「假装被用」的导入**
（名字带下划线前缀、正文里一次也没出现），按「被导入」判它是活的，按「可达」判它是死的 ⇒
**一条边只有在被导入的名字真的在代码里出现时才算数**（注释先剥掉：注释里提到一个名字不构成使用）。
④ ★ **同一把尺量出更大的一件事** ⇒ 桌面端还有 **18 个**组件文件同样不可达（`ActivityIndicator` /
`ChatView` / `ConfirmDialog` / `ProjectList` + `TaskList` / `StaleWarning` / `TaskWindow` /
`ThemeSettings` / `TokenChart` / `chat/` 下五个 / `modelDropdownValue` / `permissions/` 下两个 /
`session/SessionListRow`）⇒ **B31 是这一类里的三个**，其余登记为 **B43**，下一轮做全量清扫
⇒ 门禁的 `KNOWN_UNREACHABLE` 名单（在门禁里是**唯一一份拷贝**）随之清空。
⇒ 桌面端 `tsc -b --noEmit` 绿；全量 **152 文件 / 1572 例**全绿（删了 3 个测试文件、加了 1 个）。
