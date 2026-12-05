# R419 — the gap register, closed where it can be closed; the insights, turned into capabilities

> **Round:** R419 (2026-12-05)
> **Predecessor:** R418 closed the last of the R416–R418 repairs. The
> repository then carried a document it had never acted on —
> `doc/tech-docs/gap-register.md` — listing **37 known deficiencies**
> (A class 11 / B class 10 / C class 7 / D class 5 / E class 4) that a
> prior audit had recorded but nobody had fixed.
>
> The same round the user pointed at the sibling blog
> (`maijun-sec.github.io` — 38 AI-agent engineering posts) and the
> repository's own **84 paper notes** (`reference/papers/`, 12 topics,
> Chinese summaries + full translations), asking for the identified
> gaps to be **corrected** and the capabilities to be **filled in**.
>
> ★ WHAT THIS ROUND IS NOT ★ it is not "add every mechanism the papers
> mention". The papers describe a hundred mechanisms; the gap register
> describes what is *wrong here*. This round fixes the wrong things
> first — the ones that are security boundaries and dead code — and
> then adds the capabilities that the insights and the papers say are
> load-bearing, chosen because AetherCode's own shape makes them
> cheap and self-contained.

---

## 1. Where the evidence came from

Three independent bodies of evidence, each checked before anything was
changed:

| Source | What it is | How it was used |
|---|---|---|
| `doc/tech-docs/gap-register.md` | 37 recorded deficiencies, from a 2026-12 audit of 9 blog posts (195 AetherCode-side assertions) | every entry **re-verified against source** before acting — the register itself warns that its reports and the source had already diverged three times |
| `maijun-sec.github.io/_posts/` (38 posts) | the user's AI-agent engineering writing: checkpointing, worktrees, TDD, hooks, AI-BOM, the model production line, compile-command capture, intent recognition, memory compression, task decomposition | mined for **implementable capability requirements**, then each requirement checked against AetherCode's production reachability |
| `reference/papers/` (84 notes, 12 topics) | Chinese summaries + translations of the AI-agent papers | mined for **concrete mechanisms** (algorithms, loop shapes, data structures) rather than taxonomies |

★ THE REACHABILITY CRITERION ★ the gap register's own definition of "in
production" was used throughout, because a class existing is **not** the
same as it running, and that distinction is the single most common
error in this repository's history:

1. the closure follows **references**, not declarations — a mention in a
   comment or javadoc is not a reference;
2. the construction site allows a package prefix;
3. the construction site is in a **different file** than the class;
4. `src/test` is excluded; a static factory's own `new` is not a
   production caller.

★ NOTE RELIABILITY ★ the paper notes are treated as **unverified
input**: at least five of them do not match their own PDF. No numeric
claim from a note is repeated here as fact.

---

## 2. What was actually broken (and is now fixed)

Six of the seven fixes below are **not** new features. They are
defects the gap register had recorded and nobody had closed: a
security boundary that was silently dropped, a counter that was
always zero, a mechanism that could never fire, and a mechanism that
fired in the wrong direction. The sixth — the single-shot subagent's
unaccounted usage — was **not** in the register: it surfaced while the
cost counter was being fixed, which is the usual way a second hole in
the same area turns up.

### 2.1 The permission matrix vanished when the user said "always allow"

`AetherCodeMethods.permissionPolicyOverride` — the desktop's
"always allow this tool" button — appends one rule by **rebuilding the
live policy**. The rebuild constructed a plain
`ProjectPermissionPolicy`, which silently dropped everything the
subclass carried:

- the **`PermissionMatrix`** from `.aethercode/config.json` — so a
  path the user had explicitly **denied** there became **allowed**;
- the **`SkipConfirmationRegistry`** — so the skip-rounds escape hatch
  stopped working.

A second, related defect: `AetherCodeEngine.swapPolicy` never called
`installPolicyListeners`, although that method's own javadoc claimed
it was called "once after every `swapPolicy`". So even a correctly
typed policy arrived without its skip registry.

**The fix** is a copy-method pair, mirroring the existing `withMode`:
`ProjectPermissionPolicy.withRules(SettingsPermissions)` and a
`MatrixPermissionPolicy` override that keeps the matrix, the project
root and the waterline. `swapPolicy` now reinstalls the listeners.
The reflection hack that reached into the policy's private `rules`
field is gone.

**The test found a second hole, which is the whole point of writing
one.** `MatrixPermissionPolicy.withRules` carried the matrix but **not**
the `SkipConfirmationRegistry` — while its own javadoc promised the
registry. The engine reinstalled the registry on `swapPolicy`, so the
live path happened to be saved; the *policy* was still wrong, and any
check performed on the copy would not have short-circuited. All three
copy methods (`withRules` / `withMode` / `withMatrix`) now carry the
registry, and the javadoc that made the promise is true.

**Lesson.** *A rebuild of a policy is a reconstruction of every
capability the policy had — not just the one being changed.* The mode
path had already been fixed for exactly this reason; the rule path had
not. **Lesson 1233 applies: the test pins the invariant ("a copy keeps
the matrix"), not the method's name** — a rename must not turn the
gate red.

### 2.2 The cost counter was a hard zero

`MetricsCollector.addCostUsd` had **zero production call sites** — the
counter existed, the dashboard rendered it, and it was always `0.00`.
Underneath, `CostTracker` had a catch-all "default" price since it
was written, but the lookup was an **exact match** on the model id, so
the catch-all was unreachable and every unlisted model priced at
exactly zero. A dashboard reading "free" for a model that is not free
is worse than no dashboard.

**The fix:** the price lookup falls back to the default price, and the
engine writes the computed cost into the metrics collector at the same
place it writes the tokens.

A quieter hole sat in the same area and was only visible once the first
one was closed. The **single-shot subagent** talks to the chat client
*directly*, so its `Usage` event never reached the engine's turn loop:
the multi-step subagent goes through that loop and was counted, but
every "just summarise this file" delegation was not — its tokens and
its dollars never reached the dashboard. `AgentTool.callSingleShot` now
collects the usage and reports it through
`SubagentEngine.recordSubagentUsage` (a default no-op, so an engine
that does not care about subagent accounting keeps working).

### 2.3 The forgetting policy could never forget — and what it forgot was gone

`ForgettingPolicy` had **three** defects stacked:

| # | Defect | Consequence |
|---|---|---|
| a | the "utility" term defaulted to `0.5` for items with no utility tag, which put a **floor of 0.1** under the composite score — above both thresholds (tombstone `0.05`, prune `0.01`) | the soft delete **could never fire**; a mechanism that existed and was dead code |
| b | the "frequency" signal was derived from the item's **age** (`updatedAt - createdAt`), so the oldest never-touched item looked like the *most-used* one | the signal pointed the **wrong way** — stale items scored highest |
| c | the pass called `store.remove(...)` — a **hard delete** — while the class javadoc promised the item is "moved to `.trash/`" and stays recoverable | a **comment promising more than the code did** |

`FileBackedMemory` had no `.trash` implementation at all, and
`tombstoneDays` — documented as the grace window — was never read, so
an item created ten minutes ago could be tombstoned on the first
decay pass.

**The fix:** unknown is no longer "medium" (an item with no recorded
utility and no recorded access scores 0 on those two signals; the
recency signal carries the "is this still relevant?" question); the
frequency signal reads the store's **real** access counter; the grace
window is honoured; and the pass **tombstones** into `.trash/` next to
the store's file, with `restore()` to put an item back.

### 2.4 The memory had plumbing and no behaviour

The HTTP+WS daemon — **the transport the desktop actually uses** —
built a `LayeredMemoryStore` and registered the `memory/*` RPCs, but
never created a `MemoryLifecycle`. So on that transport the memory
recalled nothing, the audit log stayed empty, and the periodic decay
never ran. The stdio path had had this since R231.

**The fix:** both transports now go through **one** helper
(`DaemonRunner.wireMemoryLifecycle`). A source-pin test asserts that
there is exactly one helper and exactly two callers — two copies of
the wiring are two answers to one question, and they drift.

### 2.5 The subagent depth gate was not armed

`AgentTool.MAX_DEPTH` refuses a spawn once the delegation is too
deep. The gate read the depth from the call context's
`subagent_depth` extra — and **nothing ever wrote that extra**, so the
depth was always 0, the gate never fired, and nested delegation was
**unbounded**. The real limit was the turn budget, not the depth.

**The fix, and why it is shaped this way:** the depth has to travel
with the **turn**, and the engine **re-enters itself** — `spawn_agent`
calls back into `query()` on the same `QueryEngine` instance. A field
would be clobbered by the child's turn and the parent's remaining
turns would run under the child's depth. So the depth became a
component of the turn's existing `RunContext` **value** — the same
carrier the posture already uses, for the same reason.

The executor publishes it into every call context. It is captured at
**partition time** (eagerly, on the calling thread), because a batch's
calls run concurrently on a pool thread and a nested query changes the
depth while they are in flight.

### 2.6 The history was kept but could not be reached

The transcript is **append-only** — every message and every tool
result stays on disk, even after a compaction drops it from the
context window. But nothing in the tool surface let the model *look*
at that history, so the agent had exactly two states: **in the window**
(expensive) or **gone** (must be re-derived by redoing the work).

This is the "forget freely, grep later" mechanism (arXiv:2611.25123):
a compaction that throws context away is only safe if the dropped
content stays *reachable*.

**The fix:** a new `history_search` tool. It searches the session's
own transcript with a regex, with the two knobs that make the decision
cheap enough to take — `count_only` (probe whether something is there
at all, without paying for the content) and `offset`/`max_results`
(pagination). Each match carries its provenance: the message index,
the role, the timestamp, and the tools that message used.

The transcript path is **published, not derived**: it is a daemon-level
fact (`--sessions-dir`, `AETHERCODE_SESSIONS_DIR`, or
`<cwd>/.aethercode/sessions`) and is *not* the session's cwd — a
daemon started in project A holds the transcripts of sessions whose
cwd is project B. A tool that re-derived the path would look in the
wrong place exactly when the session had moved. So the engine — which
owns the store — publishes it in the call context, and the tool reads
it. When no store is wired, the tool says so instead of guessing.

### 2.7 The compaction summary had no place for what it kept losing

The eight sections all describe **what happened** and **what is next**.
Two kinds of state are neither, and both were lost in every
compaction:

- **Runtime Values** — the live values the next turn needs before it
  can act (a request id, a page cursor, an offset);
- **Guardrails** — what was already tried and must not be tried again.

The contrastive-feedback work on context compression
(arXiv:2510.00615) isolates exactly these two failure classes and
gives them fixed slots in the summary template. The template now asks
for both, by name, and says they are not optional.

They are named slots **inside** the existing eight headings, not two
new top-level headings: the section contract — and the class's name —
stay true, and the compaction output is still the 8-section Markdown.

---

## 3. What was found and NOT fixed

The mining produced far more than one round can close. The rest is
recorded — with evidence — in
**`doc/tech-docs/gap-register-r419-backlog.md`**, split into:

- **A — real defects still open** (the dead paper-derived classes, the
  unwired `SnapshotStore`, the three compaction trigger bands, the
  `compact/run` stub, the unwired `SettingsHooks`, the hook timeout
  and fail-closed policy, the `createEngine` worktree gap);
- **B — capabilities worth adding** (the goal stack with typed failure
  attribution, the acceptance-criteria todo schema, the `dependsOn`
  field and ready-set scheduling, the Generative-Agents three-factor
  recall scoring, the MemoryBank per-item time constant, the
  `RetrievalBandit` over recall strategies, the compression-fidelity
  probe, the red-flag resample hook, the subtask counters, the
  multi-agent ensemble RPC);
- **C — deliberately out of scope** (training-time unlearning, ledger
  identity, OS-level page compression — mechanisms that do not
  transfer to this repository's shape).

★ The backlog is a WORKING LIST, not a promise ★ each entry names the
class that already exists, so the next round starts from the class, not
from the idea.

---

## 4. Tests

Every fix has a test that fails without it:

| Test | Pins |
|---|---|
| `MatrixPermissionPolicyR419Test` | a copy keeps the matrix and the skip registry; the matrix still denies after a rule rebuild |
| `CostTrackerR419Test` | an unknown model is not free |
| `AgentToolUsageR419Test` | a single-shot subagent reports the usage it consumed; a caller without an engine still gets the text back |
| `ForgettingPolicyR419Test` | a stale item is **tombstoned, not deleted**, and is **recoverable**; a fresh item survives; a used item survives; a hard prune stays a hard delete |
| `DaemonRunnerMemoryLifecycleR419Test` | both transports call **one** helper |
| `SubagentDepthR419Test` | the executor publishes the turn's depth; the depth travels per turn, not per engine |
| `HistorySearchToolR419Test` | a match is found; `count_only` returns no content; the tool is read-only; an unwired transcript **says so** instead of guessing |
| `StructuredCompactor8R419Test` | the prompt asks for `Guardrails` and `Runtime Values`; the eight sections are still the eight |

★ THE TESTS PIN INVARIANTS ★ per Lesson 1233, none of them names a
method. A rename does not turn a gate red; a rebuild that drops the
matrix does.

---

## 5. Lessons

- **Lesson 1654 — a rebuild of a policy reconstructs every capability
  the policy had.** The "always allow" path rebuilt the policy from the
  BASE class and dropped the matrix — so the user's "no" in
  `config.json` became a "yes". The mode path had been fixed for
  exactly this reason in an earlier round; the rule path had not.
  *Two copies of the same operation drift.*
- **Lesson 1655 — "unknown" is not "medium".** Two signals defaulted
  their missing value to `0.5`, which put a floor of 0.1 under a
  composite score and made both thresholds unreachable. A default that
  protects the mechanism can also make it unable to fire.
- **Lesson 1656 — a mechanism that exists but cannot fire is worse than
  one that does not exist**, because the documentation, the dashboard
  and the review all count it. The forgetting policy, the cost counter
  and the depth gate were all in this shape.
- **Lesson 1657 — a value that belongs to a TURN must travel with the
  turn.** The engine re-enters itself, so any per-turn fact stored in a
  field is clobbered by the nested query. The `RunContext` value
  already existed for exactly this reason; the depth joined it.
- **Lesson 1658 — "append-only storage" is not "reachable history".**
  The transcript kept everything and the model could look at none of it.
  Keeping and reaching are two capabilities.
- **Lesson 1659 — a derived path is a second answer.** The transcript
  directory is a daemon-level fact, not the session's cwd. A tool that
  re-derived it would look in the wrong place for exactly the sessions
  that had moved.
- **Lesson 1660 — a path that bypasses the loop bypasses the
  accounting.** The multi-step subagent went through the engine's turn
  loop and was counted; the single-shot subagent called the chat client
  directly, and its `Usage` event had no listener at all. Same shape as
  R418's forwarding-order lesson: **the accounting lives where the
  event is consumed, so every consumer needs its own hook.**
- **Lesson 1661 — a test that pins one property of a copy will find the
  next property of the same copy.** `MatrixPermissionPolicyR419Test`
  was written for the matrix; the first run failed on the *registry* —
  the javadoc of `withRules` promised it and the implementation did not
  carry it. Fixing the matrix alone would have left a policy whose own
  documentation was false. *A copy method is a contract with several
  clauses; test them together.*
