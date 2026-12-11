
# AGENTS.md — AetherCode project-level memory

This file is the project-level companion to Mavis's user-level
`MEMORY.md` (at `C:\Users\maijun\.minimax\agents\mavis\memory\MEMORY.md`).
Per the agents.md spec, every agent (Mavis, Mavis, custom agents
spawned by `sub_todo_write`) reads this on session boot to
ground project conventions. Updates flow two ways:

- **Mavis → AGENTS.md**: when Mavis (or a subagent) learns a
  new project-level invariant, append it here. Group by section
  header (e.g. `## Build`); don't rewrite history.
- **AGENTS.md → Mavis**: when this file is updated, Mavis's
  next turn picks up the change because the renderer refreshes
  the project tree on session boot.

Three layers, three homes:

| Layer     | Path                                                | Scope                              |
| --------- | --------------------------------------------------- | ---------------------------------- |
| User      | `~/.aethercode/`                                    | cross-project, user-wide           |
| Project   | `<cwd>/.aethercode/`  *(this file + the dir)*      | single project, current cwd       |
| Session   | `<cwd>/.aethercode/sessions/<id>/`                 | single engine session             |

For Mavis's cross-project model memory, see the Mavis agent
memory at `C:\Users\maijun\.minimax\agents\mavis\memory\MEMORY.md`.

---

## Build

- **JDK**: project root is `D:\work\workspace\idea\engine\AetherCode\`.
  Use the system-wide `java` (Adoptium Temurin 25.0.1).
- **Maven**: `D:\development\apache-maven-3.9.1\bin\mvn`. Do NOT
  invoke `mvn` directly from the repo root — `pom.xml` lives at
  `AetherCode\aethercode\pom.xml`. Either `cd aethercode` first
  or use the `aethercode-build-helper.ps1` script which
  auto-cd's for you.
- **aethercode-build-helper.ps1**: smart build entry point.
  Detects JDK major version from `mvn -v`, picks a safe
  (mockito, byte-buddy) pair (RAG Day 3 verified:
  JDK 25 → mockito 5.15.2 + byte-buddy 1.15.11), runs the
  user's goal string with -D overrides, and retries with
  exponential backoff (5s, 15s, 45s) on BUILD FAILURE.
  Replaces the 9-13 minute "stuck build" pattern that the
  RAG Day 2 Q19/Q20/Q21 sessions hit when the model picked
  mockito 5.14.2 + byte-buddy 1.14.18 against JDK 25.
- **Build commands**:
  - Fast verify: `.\aethercode-build-helper.ps1 -Goals 'compile -DskipTests -q'` (~12s)
  - Full package: `.\aethercode-build-helper.ps1` (default: `package -DskipTests -q`, ~30-60s)
  - With tests: `.\aethercode-build-helper.ps1 -Goals 'test' -MaxAttempts 2` (~5-10 min)
  - Dry-run: add `-DryRun` to see what would execute
- **★ 别给整轮 reactor 设 `AETHERCODE_R744_TEST_FAST=1` ★**（2026-12-05 实测）：那个开关把
  `SpringAiChatClientR744Test` 的首包预算从 300 秒压到 20 秒，而**那条测试断言的正是这个超时行为**
  ⇒ 设了它，`stalledFirstChunkReturnsInsteadOfBlockingForever` 必红（20.06s vs 预算），
  整轮 reactor 挂在 `aethercode-engine-springai` 上 ⇒ **它只适合本地单独迭代那个模块**；
  整轮验证要**留满 300 秒**（那一轮因此多花约 5 分钟）。

## Test

- **★ 跑全部门禁：`python -B scripts/run-all-gates.py` ★**（波次 88 / R467 新增）
  ⇒ 那份清单**在仓里、只有一份**（`scripts/run-all-gates.py`），`--list` 打印它，
  `--only <name>` 跑其中一道 ⇒ ★ **清单里没有的门禁 = 没人跑的门禁**，
  `scripts/check-gate-manifest.py` 双向对账（仓里的门禁 ↔ 清单认领）⇒
  ⇒ **散文里不要再写门禁道数** —— 指向清单即可（道数是清单的第二份拷贝，
  而第二份拷贝会漂：上一轮 `AGENTS.md` 写的「23 道」实际已是 33 道）。
- `QueryEnginePreFlightCompactR720Test` — pins the L5 pre-flight
  gate fraction (0.4 × ctxWindow). Add a new test here when
  changing the L5 trigger logic; pre-R720 the gate was 92% of
  ctxWindow and `l5Compacts` stayed at 0 for 17 RAG-Day-2 turns.
- `QueryEngineCancelR721Test` — pins the cancel-via-thread-interrupt
  contract. Pre-R721 cancel was a soft future-flag flip and could
  take 60-120 seconds to settle.
- `FileWriteToolTest` — covers the four file_write modes
  (default-overwrite refuses > 5 KB target with recovery hint,
  mode="append" preserves original content, mode="overwrite"
  explicit bypasses the guard).
- `Tau3TieringProvenanceR420kTest` — pins the tau3 tiering's
  provenance: the tier is **derived** from the measured outcome (the
  constructor refuses a row that disagrees with its own measurement),
  every row belongs to one measurement generation, the human-readable
  line is **rendered** from the provenance, the current tiering's status
  is pinned at `UNATTESTED` (the upstream measurement's run id and date
  were never recorded — see AGENTS.md Lesson 1788), and `list tau3`
  shows the status to a reader.
- `MemoryMethods` RPC round-trips are exercised at the daemon
  level — verify with `curl -X POST http://127.0.0.1:22888/rpc
  -d '{"jsonrpc":"2.0","id":1,"method":"memory/list","params":{"scope":"project"}}'`.
  ★ The `jsonrpc` field is NOT optional: `JsonRpcCodec` rejects a
  request without `"jsonrpc":"2.0"` with `-32603 missing or invalid
  jsonrpc version`, and that codec is shared by EVERY transport
  (stdio and HTTP alike). The recipe above used to omit it, so the
  documented verification step could only ever fail. Readiness is
  `GET /healthz` (there is no `/health`). On Windows, `curl -d '{...}'`
  loses the double quotes to the shell — put the body in a file and
  use `--data-binary @file.json`.
- **TUI suite**: run it FROM THE PACKAGE DIRECTORY — `npm --prefix aethercode-tui
  test` (or `cd aethercode-tui` first). Run it from the repo root and 18 gates go
  red on PATHS, not on the product: `r370-session-picker` / `r375-run-control` /
  `r387-clear-conversation` / `r194-end-to-end` / `r196-threads` / `phase-7-t7-*`
  load a module relative to the CWD and die at import time (0 tests ran), and every
  "tsc compile failed" gate fails the same way. ⇒ ★ **a suite whose failures are all
  "tsc failed" is measuring the ENVIRONMENT, not the product** (the same warning is
  already in `scripts/test/load-ts-module.mjs`). The full run takes 25–60 min — the
  mutation batteries (`r388o-geometry-mutation`) bundle and render the whole app once
  per case, ~2–5 min each, 8 cases. That is not a hang.
- **★ TUI 的死导出门禁在 TUI 自己的套件里**（波次 71 / R450 新增）：
  `aethercode-tui/scripts/test/r450-dead-exports.test.mjs` —— `src/components/**`
  的每个导出都得有调用方；**放行表是十六个没人能打开的组件**（与实测对账，接线了一个 ⇒ 门禁报「豁免过期」）；
  六例自检 + 一项**跑门禁自己测量路径**的反向验；三态 0/1/2
  ⇒ ⇒ **它不在仓里那份门禁清单（`scripts/run-all-gates.py`）里**，跑 TUI 套件时才会执行。
- **★ TUI 里会编译 TypeScript 的门禁从「当前目录」解析 `@types/node`**（波次 71 实测）：
  从仓根跑 `node --test scripts/test/x.test.mjs` 会红在 `TS2580: Cannot find
  name 'process'` —— **量的是环境，不是产品** ⇒ ⇒ **TUI 套件必须在包目录里跑**
  （`npm --prefix aethercode-tui test` 会把 cwd 设成包目录）。

- **★ 跑模块全量测试时，一条命令只放一个模块 ★**（2026-12-08 实测）：`mvn -pl aethercode-memory,aethercode-sdk -am test` 的输出会长到**工具只保留头尾**⇒ 中间那个模块的 `Tests run: N` 汇总行**整段消失** ⇒ **看着像「那个模块一条都没跑」**（本轮差点据此判「全限定 `-Dtest` 模式匹配不上」，而实测它是好的：`org.aethercode.memory.**.*Test` 跑了 **431** 例，比路径式 `**/memory/*Test` 的 395 例还多 36 —— 多的是 `memory.tools` 子包）。⇒ **「日志里没有那行」与「那件事没发生」在报告上一模一样** ⇒ **判据要看那个模块自己的 `Tests run: N` 是不是一个像样的数**，而不是看整条命令有没有报错 ⇒ ⇒ **一次一个模块**（`mvn -pl <module> -am test`），**逐个模块看汇总**。
- **★ `-Dtest` 的两种写法都有效，别记成一种 ★**：`org.aethercode.memory.**.*Test`（全限定 + `**`）与 `**/memory/*Test`（路径式）都能跑，但**前者多含子包**（431 vs 395）⇒ **「模块全量」要用前者**，否则 `memory.tools` 那批测试根本没进这次验证。

## Code style

- Java 21+ source level (project compiles at release=21 even
  on JDK 25 hosts; the build is JDK 25 / source 21).
- Tabs-as-indent is the historical norm; preserve whatever the
  neighbouring file uses. New files default to 4-space indent.
- SLF4J for logging (not `java.util.logging`). The daemon's
  R720-R721 fix path specifically switched a `java.util.logging`
  call to `LOG.warn(...)` so it actually surfaced in the
  `aethercode-desktop.err` log the desktop reads.
- `// R720-A1: ...` style comments pin the round that introduced
  a non-obvious behaviour. New fixes should follow the same
  pattern: short prefix, then a multi-line comment explaining
  the *why* (not the *what*).

## Project layout

- `aethercode/` — the Maven multi-module root (24 modules).
  - `aethercode-core/` — `QueryEngine`, `TranscriptPruner`, `AppState`,
    `MetricsCollector`, `Message`, `ContentBlock`. The transcript-
    pruning pipeline (R717 L1-L4) and the L5 compact (R718-R720)
    live here.
  - `aethercode-compact/` — `AutoCompact`, `StructuredCompactor8`,
    `StructuredCompactor`, `SlidingWindowCompactor`. The wire-side
    summarisation chain.
  - `aethercode-memory/` — `LayeredMemoryStore`, `ProjectMemoryStore`,
    `MemoryLifecycle`, `MemoryRecall`, `MemoryCriticAgent`,
    `MemoryExtractor`. The 3-layer memory stack (USER / PROJECT /
    SESSION).
  - `aethercode-protocol/` — `AetherCodeMethods`, `MemoryMethods`,
    `HttpJsonRpcServer`, `JsonRpcDispatcher`. The JSON-RPC surface
    over stdio + HTTP+WS.
  - `aethercode-cli/` — `DaemonRunner`, `Main`. The daemon entry point.
  - `aethercode-sdk/` — `AetherCodeEngine`. The high-level API used
    by `aethercode-cli` and downstream projects.
  - `aethercode-tools/` — `FileWriteTool`, `FileEditTool`,
    `FileReadTool`, `BashTool`, `GrepTool`, `GlobTool`, etc.
    Most of the destructive tools (file_write, bash) live here.
  - `aethercode-hooks/` — `WriteExistingFileGuardHook`,
    `PermissionHook`. Safety net.
- `aethercode-desktop/` — Tauri shell. Bundles the daemon
  jar at `src-tauri/target/release/aethercode.jar` and exposes
  the React renderer. **The desktop auto-restarts the daemon
  when the jar's mtime changes** — R720 confirmed this for
  the build-deploy-test cycle.
- `aethercode-memory/` (TS, at the repo root, not the Maven
  module) — the older TS memory stack with a 3-layer model
  (global / project / session) and 4 entry kinds (fact / rule /
  change / breadcrumb). The Java `aethercode-memory` module is
  the production path; the TS variant ships as an npm package
  for the legacy TUI.
- `public-surface.json` (repository root) — **the publicly quotable surface**: the snapshot key names, the evaluation RPC method names, the eval CLI's commands / options / exit codes, the API symbols external documents quote, and the evaluation module's entry point. A downstream document that quotes this repository verbatim diffs this file between two commits instead of waiting to be told. `PublicSurfaceManifestR420cTest` checks it against the source in **both** directions.
- `docs/` — R-number design docs. Each round adds a
  `R###-<short-title>.md` to the root of this folder.
- `r###-commit-msg.txt` — a SCRATCH DRAFT of the commit message for
  that round, written when the message is long enough that typing it
  inline is awkward. Use it as `git commit -F <file>` and then
  DELETE it. These are NOT tracked, and must not be.

  This entry used to say "Keep these in git for posterity", which was
  wrong on both counts and is corrected here (2026-10-23). The real
  convention was written into the rule itself on 2026-09-26
  (`2feb4b4`): *"git commit messages are written inline at commit
  time, not stored as files"*. No commit-msg file has ever been
  tracked, in any casing. The bad line arrived 23 days later, used the
  LOWERCASE spelling that the then-uppercase-only rule did not match,
  and so inferred "these are tracked" from a file that merely appeared
  in `git status`. **Lesson: read the intent where it is stated, not
  inferred from a behaviour that may be accidental.** The rule now
  matches both casings (`.gitignore` `*-commit-msg.txt`).

## Daemon deploy cycle

- The daemon (PID currently ~20K, restarting on jar-mtime change)
  is launched as a raw `java -jar aethercode.jar --http-port 22888
  --sessions-dir <dir>` by the desktop's startup hook. Mavis
  can launch a fresh one with `Start-Process java ... -ArgumentList ...`
  if needed.
- The desktop's `find_jar_path` looks at (in order): the
  tauri resource dir, the exe sibling, the parent of the exe.
  For the dev loop, the jar is at
  `src-tauri\target\release\aethercode.jar`.
- After a successful `mvn package`, sync with
  `Copy-Item aethercode-cli\target\aethercode-cli-0.1.0-SNAPSHOT-shaded.jar
  aethercode-desktop\src-tauri\target\release\aethercode.jar -Force`,
  then `taskkill /F /PID <old_pid>` and restart the java process.

## Watch out for

- **中文被 GBK 解码器「咬掉」过的地方，长得不像乱码**（R445 / B46；实测）：
  PowerShell 5.1 的 `Get-Content` / `Set-Content`（不带 `-Encoding UTF8`）按系统 ANSI
  代码页读写文件 —— 这台机器上是 cp936 ⇒ **中文被重新配对**（字还在，字节变了），而落在
  ASCII 边界上的那两个字节被 .NET 的解码器**整段吃掉、只吐一个 ASCII `?`** ⇒
  **那一处永久丢字**（不是「显示难看」，是**原文没了**）。★ **损坏是局部的**：cp936 往返对
  字节流**是恒等的**（只有非法跨度处才丢字节）⇒ **「整篇乱码」是错判**，按整篇重新配对会
  **伪造出并不存在的丢字** ⇒ ★ 判据是**逐位点**：看那一处的**前导字**是哪一对字节解出来的
  （`鈥` + `?` ⇒ `E2 80` ⇒ 破折号族；`鈫` + `?` ⇒ `E2 86` ⇒ 箭头族；`鈭` + `?` ⇒ `E2 88` ⇒ 数学族）
  ⇒ ★ **还原要三重合议**：**干净祖先**（`git show <rev>:<file>` 里那一段还在不在）/
  **跨文件干净副本**（主源码的 javadoc 常被测试文件抄走）/ **前向 oracle**
  （`T^g(候选) == 观测`，g=1..3；★ 某些前导字的候选**唯一**，那一类不用猜）
  ⇒ 剩下的靠 **`U+FFFD` 的个数**定字数（1 汉字 ⇒ 2 个，2 汉字 ⇒ 3 个）＋上下文
  ⇒ ★ **门禁** `scripts/check-repo-encoding.py`（五道检查 + 量具自检 + **精确字符串**放行表
  （**不按文件放行** —— 按文件放行 = 一个洞）+ **过期自检**）
  ⇒ ★ **门禁第一次跑的时候，它自己还没入库** ⇒ `git ls-files` 里没有它 ⇒
  **它从未扫过自己** ⇒ 它自己 docstring 里那 3 个 `U+20AC`（它要找的那个字符）
  是**入库那一刻才第一次被检查**的（而那一次是红的）⇒ 修法不是给自己开豁免
  （豁免 = 洞），是**把源码里那个字面字符去掉**（散文改写 `U+20AC`）⇒
  门禁因此**不需要任何自我豁免**；并加一条不变量：**「我扫了我自己」**
  （自己不在被扫描集合里 ⇒ 退出码 2 = 没量到，不是绿）。
  ⇒ ★ **已知盲区（如实写下来）**：cp936 **根本映射不了**的字符（如 `✕`）会变成一个**孤立**的
  `?`（前面没有前导字）⇒ 门禁的「前导字 + `?`」规则**看不见** ⇒ 而「`?` 前紧跟非 ASCII」这条
  判据在**干净**语料上会误报 263 次 ⇒ **不能用** ⇒ 这一类只能人工过一遍。

- **「有没有人读 X」不能按 X 的字面值搜**（对方 2026-12-08 第 17 封提的；
  落成仓内门禁 `scripts/check-reader-criterion.py`）：读者可能判的是
  `contains("summary")`，而标记写的是 `structured-summary-8` ⇒ **按字面
  搜必然搜不到 ⇒ 「没有读者」这个结论是假的**。判据是**读者函数里的判据**：
  等值比较 / 包含 / 枚举 / 分支**分别试**。★ 同一条规矩还有第二层：**「搜不到」
  与「不存在」在报告上一模一样** ⇒ 判定「没有调用方」前**必须先说清搜的是哪个
  仓、哪种构建系统、哪些模块根**（只搜 Maven 的 `src/main` 会漏掉 Gradle/Kotlin 的
  `idea-plugin`、Rust 的 `src-tauri`、TS 的 `aethercode-memory` —— R420m 踩过）。

- **桌面端的 RPC 面必须落在 daemon 真正服务的方法上**（门禁
  `scripts/check-desktop-rpc-surface.py`）：B20 的形状是「客户端里的
  一个方法名，不是产品里的一个方法」—— 桌面端当时有 17 个名字 daemon
  从不应答，而 mock 恰好把它们都实现了 ⇒ **桌面自己的 e2e 全绿，生产
  里全是错的**。门禁核**五条**：生产调用点 ⊆ daemon 服务面 / mock ⊆
  服务面 / `RpcMethod` 清单 == 调用点（双向）/ `rpc/` 下每个模块都有
  生产 import 方（mock 豁免，它是测试替身）/ **清单本身被生产代码
  import**（没人引用的清单会漂）。**测不到 = 退出码 2，不是绿。**
  ★ **反向验的夹具必须打准目标**：夹具若删掉的是同一个文件里**另一个
  union** 的成员，门禁当然不会红 —— 而「没红」会被误判成「门禁坏了」
  （R420n 踩过：删的是 `RpcEventKind` 的成员，不是 `RpcMethod` 的）。
  ★ **`RpcMethod` 是编译期契约**：`rpc/client.ts` 的 `call(method)` 按它
  标注 ⇒ 发明一个 daemon 不答的名字**编译不过**；负向探针必须**显式
  cast 并把理由写在旁边**。

- **一个只提供「流式」形状的接口，会把每个「单发」调用方逼成假实现**
  （R420p；实测）：`core.llm.ChatClient` 只有
  `stream(messages, systemPrompt, tools)`，而记忆侧压缩器要的是**单发**
  `Optional<String> complete(String prompt)` ⇒ 两个生产桥接 lambda 的
  **每一条分支**都 `return Optional.empty()`（resolver 为 null、chat 为
  null、正常分支、catch 分支）⇒ **压缩的保真度恒为 0**。★ **这不是
  「有没有接上模型」的问题，是接口形状问题** —— 接上了也还是兜底 ⇒
  **读法要改**：看到「取决于配置」的抱怨，先去查**那条路上到底有没有
  那个形状**，别急着找开关。⇒ **修法**：给接口加一个 `default` 单发
  方法（走 `stream` 拼文本增量 ⇒ **每个实现白拿**），桥接方改调它；
  **故意留着的负路径**（没 resolver / 没 client / 调用失败）仍回 empty、
  兜底那一行仍在。★ **一条腿 ≠ 能力**：stdio 那条守护进程路**原本根本
  没有 resolver**（只有 HTTP+WS 那条装了）⇒ 只修接口，症状在另一条路上
  原样存在 ⇒ **两条路都要装**。★ **一份真相只能有一份拷贝**：那座
  「流式→单发」桥在 `core.eval.ChatClientJudge` 里**已经有第二份** ⇒
  判官桥改为**委派**（它那份独有的「只在终局 final blocks 里给答案」
  的兜底收进唯一那份实现）⇒ ★ **唯一的行为变化**：失败的调用不再返回
  半句 ⇒ 判官因此走 fail-closed 的 0.5，而不是把半句当判定。**门禁**
  `scripts/check-memory-compress-wiring.py`（七条不变量 + 九项反向验全咬）。

- **★ 同一个数写两遍，它迟早会不一样；模型读的那一遍更容易被忘掉**
  （R420q；实测）：bash 工具的 `description()` 写着「Default timeout 30s」，
  而 schema 与代码都是 180 000 —— R139 提超时的时候**只改了代码那一遍**。
  ⇒ **模型读的是描述** ⇒ 它对「这条命令跑不跑得完」的判断建立在**一个不存在的数**上。
  ⇒ **判据**：凡是一个默认值 / 上限 / 阈值**同时出现在描述与代码里**，它就是
  **两份拷贝** ⇒ 改成「**一个常量 + 描述由它算出来**」。
  ⇒ ★ **同类要一起看**：只修那个**说谎的**不够 —— 当时还相等、但同样抄了两遍的
  还有六个工具（`GlobTool` / `GrepTool` / `WebSearchTool` / `ScholarSearchTool` /
  `WebFetchTool` / `HistorySearchTool`），它们离漂移只差一次改动。
  ⇒ ★ **一条 pin 可能正在钉一个拷贝**：`BashToolR139DefaultTimeoutTest` 断的是
  源码里的字面量 —— **断拷贝的 pin 看不见拷贝漂移** ⇒ 改断**运行时**，而且断
  **意思**（那个数 + 几分钟）而不是**拼写**（带不带千分位空格）。
  ⇒ ★ **两种问题要两种门禁**：「广告的数 == 用的数」是**运行时**性质（测试，
  且按**符号**取真相 —— 测试里自己抄一遍 200 就是又多一份拷贝）；「这个数是不是
  被抄了第二遍」是**源码**性质（门禁，先剥注释 ⇒ javadoc 里的历史数字不算契约）。

- **★ 补丁脚本会把整个文件的行尾改掉**（R420p 踩过）：Python 的
  `Path.read_text()` 是 **universal newlines** —— 读进来的 `\r\n` 被翻译成
  `\n`，再 `write_text()` 写回去，**整个文件就变成 LF 了** ⇒
  `git diff --stat` 显示「改了 4400 行」，而你只动了 20 行。★ 本仓
  `DaemonRunner.java` 就是 CRLF 的（HEAD 里 2206 行全是 CRLF）⇒
  **判据**：`git diff --stat` 的行数**对不上你的改动量**，就是行尾被改了
  ⇒ **按字节还原**（`\n` → `\r\n`），**不要**用 `git checkout` 把自己的
  改动一起丢掉。⇒ **补丁脚本必须**：`open(path, newline="")` 读写
  （不翻译），或**先按字节读、判 EOL、按原样写回**。

- **`memory/*` RPC gap (Lesson 1022)**: pre-R720 the RPC methods
  existed in `MemoryMethods.registerAll()` but `DaemonRunner`
  never called it AND `HttpJsonRpcServer` had no `memory/*`
  case in its hand-rolled switch. Two-layer fix (cli + protocol).
  Symptom: every memory call returned `-32601 method not found`.
  **Verify with a daemon ping** before assuming memory works.
- **L5 compact `compactor == null` (Lesson 1021)**: the
  `AetherCodeEngine` builder had `if (b.contextWindow > 0 && resolvedCompactor == null)`,
  so a daemon started without `--context-window` got
  `compactor = null` and `runPreFlightCompact` short-circuited
  at the entry guard. Fix lives in three places (AetherCodeEngine
  builder, QueryEngine.runPreFlightCompact gate, resolveCompactConfig
  fallback). When `l5Compacts` is mysteriously 0, debug each
  of the three layers.
- **L1-L4 unit test gap**: pre-R720, `QueryEngine.runPreFlightCompact`
  had no direct unit test. The R720 fix added
  `QueryEnginePreFlightCompactR720Test` with 3 cases (small
  skips, oversize fires, env-var escape hatch smoke check).
  Future L5 changes need to add a case here.
- **`WorkflowExecutorTest.waitAnyCompletesAsSoonAsOneBranchSucceeds` is a
  wall-clock assertion**: it asserts `elapsed < 1200` while the slow
  branch (`b1`) is a 1500 ms delay ⇒ under load the FAST branch's **shell
  process spawn** (Windows `cmd.exe`) can blow the budget ⇒ the whole
  reactor goes red on a test that has nothing to do with the change under
  test. `docs/R744-silent-death-4th-path.md` already records
  `WorkflowExecutorTest` as one of the classes that "went red in
  full-module runs" and were "proven pre-existing". **Isolated, it is
  green: 3/3 runs on 2026-12-07** ⇒ **read it as a pre-existing flake, not
  as a regression** ⇒ **isolate-run it three times before you touch the
  product.** The measurement, not the system, is the flaky part (the
  branch it times is a process spawn, not the executor).
- **`SubagentPoolTest.submit_multipleConcurrently` is a synchronization
  race in the TEST, not a pool defect** (2026-12-09, R464 round): it
  asserts `pool.completedCount() == 4` right after a latch that **the task
  body itself** releases in its own `finally` ⇒ ⇒ but `SubagentPool`
  increments its counter **after** `callable.call()` returns ⇒ ⇒ ⇒ the
  test can read 3 while the 4th task has already finished ⇒ ⇒ ⇒ **the
  pool is right; the test reads the book too early.** It bites under
  load (it went red during a reactor run that had `cargo test` compiling
  in parallel) ⇒ ⇒ **isolated it is green: 3/3 runs on 2026-12-09** ⇒ ⇒ ⇒
  read it as a pre-existing flake ⇒ ⇒ **do not "fix" the pool over it** ⇒ ⇒
  ★ **the transferable shape**: **a latch released inside the task body
  does not mean the pool has finished its bookkeeping** ⇒ ⇒ ⇒ assert on a
  pool's counter only after the pool says it is done, not after the work
  inside the task finished.
- **`file_write` truncate (Lesson 1023)**: the schema default
  for `file_write` is `TRUNCATE_EXISTING`. The Q19 RAG incident
  destroyed 130 lines of `progress.md` because the model issued
  `file_write` intending "append". R720 fix: optional `mode`
  param, default-mode refuses writes against > 5 KB existing
  files. When the user policy is "Mavis 不能修改 X 文件",
  prefer `mode="append"` or `file_edit`.
- **jar sync timing**: the desktop only restarts the daemon
  when the jar's mtime changes. If `mvn package` produces a
  jar with the SAME mtime as the previous one (rare but
  happens when mtime resolution is coarse), the daemon
  will keep using the old class. Fix: `touch` the jar or
  the build directory after `mvn package`.
- **`-pl` 必须带 `-am`，否则测的是旧代码**: 本机 Maven 仓在
  `D:\cache\mvn_repo`，里面装的 `aethercode-*` 是 **2026-11-26**
  的旧快照（`core.autocrlf=input`，仓不随源码更新）。于是
  `mvn test -pl aethercode-evals` 会拿**旧 jar** 编译并运行测试 ——
  R419c 收尾时就是这样把两条「刚改好的断言」测成红的：旧 jar 里
  `ForgettingPolicy` 的 utility 默认值还是 0.5、`StandardTools` 还是
  23 个 tool。**症状是「我明明改了实现，断言却按旧行为失败」。**
  跨模块的断言一律用 `-pl <module> -am`（或整 reactor）；只有整
  reactor 的结果可以当权威。

## Lessons index

- **R719** (session anchor + L4 preservation): fixes long-task-
  cycle forgetting. The anchor message is a USER-role metadata-
  tagged message that L4 strip-oldest preserves.
- **R720** (systematic repair): L5 compact 0→1, memory RPC
  -32601 → 200, file_write truncate guard. Three layers
  in the L5 fix, all needed.
- **R721** (hard cancel): cancel RPC was a soft future-flag
  flip, took 60-120s to settle. Now: thread.interrupt() +
  ProcessHandle.destroyForcibly() + 5s Thread.stop() fallback
  via `AETHERCODE_R721_CANCEL_FORCE_MS` env. Settle time:
  ~7ms in E2E.
- **R722** (build helper): `aethercode-build-helper.ps1`
  auto-detects JDK and picks a safe (mockito, byte-buddy) pair.
  Replaces 9-13min stuck builds.
- **R735** (terminal-event contract + chat scroll):
  Two P0s from one screenshot. (1) `QueryEngine`'s
  `same_error_hard_stop` branch (R181) omitted
  `StreamEvent.RunEnd`, so the desktop's `case 'run_end':`
  handler never ran and a dead engine looked like a healthy
  green `● Idle`. (2) `MessageList`'s scroll listener flipped
  `pinned=false` on first paint, permanently disabling
  auto-scroll — user could scroll up but not down. Fixes:
  RunEnd emit + `QueryEngineR735Test` (2 source-pin cases);
  `useLayoutEffect` pre-paint snap + `userScrolledRef` +
  `MessageListR735AutoScroll.test.tsx` (7 cases); Header
  `● Failed (reason)` + `● Sub-task stuck` buckets.
- **R735a** (R735 follow-up): wrap the whole `tryAdvance` body
  in `try { ... } catch (Throwable t) { emit RunEnd(stopReason="runtime_exception: ...") }`.
  Without it, any throw escaping `currentLlmIt.next()` silently
  kills the Spliterator. Pin:
  `QueryEngineR735Test.tryAdvance_hasOuterTryCatchRuntimeException`.
- **R735b** (R735 follow-up): the actual root cause of the
  "still dies silently" report was the renderer using
  `failedStopKinds.has(stopReason)` — an exact-match Set lookup
  — while the engine emits decorated stopReasons (~120 chars).
  `Set.has("error")` was false; every upstream 500 was
  classified as success. Fix: prefix-match + store the BARE
  kind for display. Guarded by `failedStopReasonR735b.test.ts`.
- **R736** (transcript repair): `stripOrphanToolResults`
  rev3'd to enforce adjacency-preserving batch on top of the
  R716 id-existence rule. Three rounds, all unit-tested green
  before end-to-end proved each one incomplete — the real RAG
  shape only validates when self-stripped orphans are dropped
  in the same pass as their declarations. 15 source-pin cases
  in `QueryEngineStripOrphanR736Test`.
- **R737** (response language): per-turn `responseLanguageDirective`
  appended LAST in `buildSystemForTurn`, detected from the
  transcript backwards (CJK ≥ 12 && CJK × 4 ≥ Latin).
- **R738** (POISON on the chat-client error path).
- **R739** (`same_error` bypasses the warn ladder and hard-stops
  at `sameErrorThreshold`).
- **R740** (`emitSubTaskTransitions` synthesizes `auto-{idx}`
  sub-tasks for flat todos).
- **R741** (L3 dedupe stub role): `buildDedupeStub` hard-coded
  `Role.USER`, which wedges a non-tool message into the middle
  of a tool-call batch. Now role-preserving with the original
  `tool_use_id`.
- **R742** (POISON on the retry-exhaustion path): R738's own
  sibling — `if (it == null)` offered a terminal `RunEnd` and
  returned without poisoning the queue.
- **R743** (one stopReason taxonomy): four layers had
  hand-rolled classifiers; `StreamEvent` now owns `bareKind()` /
  `isDeterministicHardStop()` and all four delegate.
- **R376** (the format contract): the TUI gets its own
  `.prettierrc.json` (printWidth 100, double quotes, `semi`,
  `trailingComma: all`, `arrowParens: always`, `endOfLine: lf`,
  2-space) — measured against the TUI's own line-width distribution
  (p90 = 68 before, 67 after; >100-column lines 374 → 75), not
  against prettier's defaults. `format` / `format:check` scripts in
  `aethercode-tui/package.json`; root `format:tui` /
  `format:check:tui` aliases. The enforcement is a GATE
  (`scripts/test/r376-format.test.mjs`, 3 assertions) inside
  `npm test`, so "format before commit" is enforceable rather than
  remembered. Cost: 213 files reformatted, which broke 13 gate
  source-pins and turned **45 mutation needles into no-ops** across
  all 12 batteries — a no-op needle reports "MUTATION SURVIVED", so
  a formatter reflow can silently blind a gate with every dashboard
  green. All pins/needles are now whitespace-, quote- and
  number-spelling-tolerant. Final: 1345/1302/43, 0 new failures vs
  the R375 baseline (45), 12/12 batteries green AFTER the format.
  Doc: `docs/R376-tui-format.md`.
- **R377** (a refusal must never hide a working feature): the TUI's
  refusal table claimed `effort/set` was missing — the daemon calls the
  thing a **variant** and has served it as `switchVariant` on BOTH
  transports since R285 (the desktop's Quality dropdown drives it). The
  TUI's own comment carried the "verification" that produced the lie:
  the method registry has no "effort" in it, it has a **synonym**. The
  entry is gone; `/effort` is real in both renderers via
  `EFFORT_METHOD = "switchVariant"` + `{ variant }`, and both report the
  daemon's **resolved** `activeVariant` — never the request, because
  `Variant.byName` falls back silently. The three genuine gaps now
  ground their reasons in the daemon's own identifiers, and the R377
  gate checks that each quoted identifier exists in the daemon's
  **code** (comments stripped). The refusal also guards EVERY path:
  Ctrl-Z called `rewind` directly, so the slash command answered in
  words while the same key press emitted a raw `-32601`.
  **Lesson 1193 — a refusal is a claim about ANOTHER system's vocabulary
  and cannot verify itself.** Doc: `docs/R377-capability-naming.md`.
- **R378** (the help must be GENERATED from the truth): the TUI carried
  THREE hand-written copies of the key-binding list — the Ctrl-? help
  overlay, the welcome screen's grid, and `--help` — and they had
  already contradicted each other AND the handler. The welcome said
  "Ctrl-T — theme picker" (the handler binds Ctrl-T to re-open the
  welcome; the theme picker is Ctrl-SHIFT-T); the overlay said "Ctrl-L
  — clear scrollback" (that chord was a dead placeholder that shadowed
  the log viewer, so the viewer was unreachable); the overlay listed
  **13** chords where the handler binds **35**, and the missing ones
  included **Esc to stop a running turn** — the one binding R363
  exists to provide. Eight development notes leaked into user-facing
  text. Now ONE registry (`src/keybindings.ts`) serves all three
  consumers, and the R378 gate ties it to the handler in BOTH
  directions: every chord the handler binds is documented, and every
  chord documented is really bound. A chord whose RPC is on R377's
  refusal table is marked unavailable, so the help cannot promise what
  this daemon cannot do.
  **Lesson 1197 — a second copy of a truth drifts, and it drifts
  silently.** Doc: `docs/R378-help-truth.md`.
- **R379** (three REAL gaps closed, the countdown caught, the panels'
  key tables generated): the TUI's refusal table carried three entries
  that were not name mismatches (unlike `effort/set`) — the daemon
  genuinely lacked the capability. `agent/setDefault` now persists the
  default AND installs the agent's body into the live system prompt
  (`QueryEngine.defaultAgentBlock`, appended in BOTH
  `effectiveSystem()` and `buildSystemForTurn()`) — a marker nobody
  reads is a fake success; `rewind` rolls the transcript back in memory
  AND on disk (`target` = 0-based index into the USER messages; the
  picked one is kept); `session/tokens` reads a PER-SESSION bucket
  (`CostTracker.sessionSummary`, unknown sessions land in a real
  `__unknown__` bucket, never dropped and never coerced to 0). All
  three are registered on stdio AND routed on HTTP. The daemon had been
  publishing `todo_continuation_countdown` all along — both renderers
  dropped it, so an automatic turn began with no warning; now the line
  reads `Continuing automatically at 3:45pm · esc to cancel` and the
  "esc" half calls the RPC that actually stops it. The panels' key
  tables live in ONE registry (`src/componentKeys.ts`) and the R379
  gate ties them to each panel's `useInput` handler in BOTH directions.
  Two infrastructure bugs bit this round and are fixed structurally:
  the mutation snapshot could outlive a clean run and silently REVERT
  the next round's work, and a needle that hit a JSDoc comment
  reported a hole for the wrong reason.
  **Lesson 1199 — the same truth twice in ONE file hides bugs just as
  well as two files.** Doc: `docs/R379-gap-closers-and-countdown.md`.
- **R380** (the command surface has ONE list): the slash-command
  surface was described by FOUR lists — a flat `string[]` the Tab
  completion and the command palette read, a structured catalog the
  InputBox dropdown read, a hand-written group table the `/help`
  renderer walked, and the router's own `case` arms — and they had
  already drifted: `/demo` was in the catalog but NOT in the flat
  array (so it was neither Tab-completable nor in the palette),
  `budget` appeared TWICE in the flat array, and the router served ten
  commands the catalog had never heard of — including `/effort`
  (R377's own feature, invisible in `/help`) and the permission
  shortcut whose comment called it "discoverable in one word". The
  comments describing the structure were wrong too ("source of truth
  for autocomplete is SLASH_COMMANDS_DETAILED" — it was
  `SLASH_COMMANDS`; "mirrors the entries in SLASH_COMMANDS" — it did
  not). Now the catalog is the only list: each entry carries its
  `group` (so a command cannot be in the catalog and missing from
  `/help`) and, for an alias, its `aliasOf` (so the alias mention in
  the help text is derived, and the flat name list is the catalog's
  projection). The R380 gate checks BOTH directions — every `case`
  the router can reach is declared in the catalog, and every catalog
  entry is routable. A one-way check would have left half the drift
  standing. `/help` is byte-identical before and after.
  **Lesson 1207 — one "list" can be several lists, and every one of
  them drifts.** Doc: `docs/R380-one-command-list.md`.
- **R381** (reachability is MEASURED, prose is a table too, and a scanner
  that could not see): R379's own "nine reachable components" list was
  wrong — `NotificationSettings` is imported only for its toggle
  REGISTRY and `NotificationDetail` by nobody at all, so only SEVEN of
  the nine can be opened. `scripts/test/reachability.mjs` now walks the
  import graph from the entry points and resolves every JSX tag to the
  file it really comes from (`Welcome.tsx` renders a `<Pill>` but
  defines its OWN `Pill`, so `components/Pill.tsx` is dead). Three real
  bugs fell out of the rest of the round: (1) `ts-scan.mjs` treated an
  apostrophe in JSX text as a string opener and **swallowed 47 lines of
  `src/tui.tsx`** — including a whole panel's render — so every
  assertion over that region was reading whitespace and none of them
  knew it; the rule now matches `strip-comments.mjs` (a quote with no
  partner on its own line is PROSE, and the text around it stays
  visible). (2) `SubagentSpawnCard` advertised "(Enter expand)" while
  its `setOpen` was **never called** — the card could never expand, and
  the description was never shown. (3) The welcome screen taught
  `/spawn` and `/plan` — **neither command exists** — and described
  Claude Code's plan mode, while the daemon's `PermissionMode.PLAN` is
  a permission mode. Twelve components now render their hints from
  `src/componentKeys.ts`, which grew PROSE sentences (a sentence names
  its keys and says who binds each one) and a `via: "global"` kind (for
  the components with no handler of their own); the component
  vocabulary adopted the app vocabulary's word for Enter (`return`), so
  a global chord can be checked against `src/keybindings.ts` directly.
  The R381 gate measures reachability, cross-checks every table against
  its handler in BOTH directions, resolves CONSTANTS (SessionControl
  binds `c`/`p`/`s` through `HOTKEY`, and a literal-only scan saw
  NOTHING), and pins the not-reachable set so wiring a dead panel up
  turns the gate red.
  **Lesson 1212 — a scanner with no self-test has its bugs found by
  whichever gate happens to trip over them, which is not a plan.**
  **Lesson 1214 — "reachable" is a measurement, not a claim.**
  **Lesson 1217 — a needle that is not unique lands on the wrong
  occurrence and pretends to have tested something; a check a LOOKUP can
  satisfy is no check at all.**
  Doc: `docs/R381-panel-keys.md`.
- **R382** (the build was never green): packaging 0.2.72 surfaced three
  defects that had made a **full** release build impossible since R747.
  (1) `--print` without an argv prompt read stdin **to EOF**; surefire's
  fork stdin is an open pipe that never closes, so `MainCliTest` blocked
  on `System.in.readLine()` **forever** and took `mvn install` down with
  it. Every recent "BUILD SUCCESS" in the helper log was a `-pl`
  **subset** — the full reactor had not completed since R747. The plain
  `--print` path now reads only the **already-buffered** bytes
  (`Main.readBufferedPrompt`); the **stream-json** path still reads to
  EOF, because the protocol requires it (the peer keeps the pipe open
  for `control_response` frames).
  (2) `aethercode-evals`' `BenchmarkReportRealLlmTest` issued ~45 **live**
  model calls (~270k input tokens) inside the default test run — its own
  javadoc said "run on demand". It is now opt-in via
  `-Daethercode.evals.realLlm=true`; the two single-call smoke tests
  beside it stay on the env-var gate. ★ **R420d retired that half**
  — the rule had been spelled three ways and one of them had already
  drifted; see Lesson 1766.
  (3) The `@tauri-apps/*` npm packages had floated to newer minors than
  the pinned Rust crates, and **nothing compared the two** — `tauri
  build` failed with "Found version mismatched Tauri packages". The npm
  side is now pinned to the crates' minors, and
  `aethercode-desktop/src/__tests__/tauriVersionPairingR382.test.ts`
  keeps them paired (rule: **same major.minor** — the two sides have
  different patch cadences, so exact equality is a rule the ecosystem
  cannot satisfy).
  **Lesson 1219 — a build that has not run to completion is not a build;
  "BUILD SUCCESS" must name WHICH build.**
  **Lesson 1220 — a test that needs a secret, the network and 20 minutes
  is a job, not a test; "the key is set" is not "please run".**
  **Lesson 1221 — two floating ranges on two sides of a wire will drift.**
  **Lesson 1222 — read a tool's contract from its SOURCE, not from its
  error message.**
  **Lesson 1223 — one host being unreachable does not mean the artifact
  cannot be fetched.**
  **Lesson 1224 — the numbers in a document are assertions too.**
  Doc: `docs/R382-the-build-was-never-green.md`.
- **R383** (the verdict comes from the daemon): the engine
  **DECORATES** its stop reasons (`"error: <class>: <msg>"`,
  `"loop_detected: empty_tool_input (…)"`), so every client that wants
  to know "did that run fail?" has to re-parse the string — and the TUI
  had **two** such parsers (`state.ts`, `line.ts`) and the desktop a
  third, all three wrong: the TUI matched `"error_"` / `"_error"` with
  an UNDERSCORE while the engine emits `"error:"` with a COLON, so the
  single most common failure (an upstream 4xx/5xx) was classified
  `"ok"` and the StatusBar showed a green **"✓ ready"** (4 of 13 real
  reasons misreported); the desktop's list carried the DISPLAY kinds
  `"loop"` / `"max_turns"` (which the engine never emits) and **missed
  `"loop_detected"`**, so a death spiral showed as **● Idle**. The
  daemon already knew: R750d put `isError` on the wire, and R383 adds
  `stopKind` (the engine's bare kind) beside it — so
  `AetherCodeMethods.eventToMap`'s `run_end` branch now always carries
  `stopKind` and carries `isError` exactly when
  `StreamEvent.isErrorOutcome()` says "failure". The TUI's rules moved
  into ONE module (`src/stopKind.ts`): the verdict comes from the
  daemon, the kind comes from the daemon, and the local failure set is
  only a FALLBACK for a daemon that expresses no verdict — pinned
  kind-for-kind against `StreamEvent.isErrorOutcomeOf` by the new gate.
  `StatusBar`'s second label table (`STOP_LABEL`, keyed by the raw
  reason) was **deleted**: it could never hit a decorated reason, it
  disagreed with the classifier (`same_fingerprint` said "stopped: loop"
  while the classifier said "ok" — the words in the success colour),
  and 4 of its entries were **detector kinds, not stop reasons**.
  The old gate had pinned the two TUI copies to EACH OTHER
  ("state.ts and line.ts classifyStopReason are equivalent") — two
  copies that are wrong together agree perfectly.
  **Lesson 1225 — a renderer never decides on its own whether a run
  failed.**
  **Lesson 1226 — a gate that pins two copies to EACH OTHER is not a
  gate; ask how MANY there are, not whether they agree.**
  **Lesson 1227 — a decorated wire string means every client writes its
  own parser, and every parser is wrong; put the kind on the wire.**
  **Lesson 1228 — a table keyed by the reason and a table keyed by the
  kind can contradict each other, and the contradiction is invisible.**
  **Lesson 1229 — extract a Java switch's case labels ARM by ARM: a
  `case "a", "b" -> true;` names TWO labels, and taking only the first
  silently halves the taxonomy.**
  **Lesson 1230 — "the key is present" is not "the value is used":
  `isError: undefined` satisfies `/isError\s*:/` while throwing the
  verdict away.**
  **Lesson 1231 — a loop detector's kind is not a stop reason:
  `same_fingerprint` / `same_error` / `long_output` / `user_interrupt` /
  `empty_tool_input` are `ProgressLoopDetector.lastLoopKind()` values
  and travel INSIDE the decoration, never as a bare kind.**
  Doc: `docs/R383-the-verdict-comes-from-the-daemon.md`.
- **R384** (ONE run_end frame, ONE contract): the `run_end` frame's
  contract was written down in `AetherCodeMethods.eventToMap`, but
  **three** code paths assembled the frame — `eventToMap` (the
  engine's own `RunEnd`), the R745 synthetic terminal (the consumer
  ran out of events without a `RunEnd`), and the `catch (Throwable)`
  terminal. The two synthetic ones built the frame BY HAND and
  **omitted `stopKind`** — the field R383 had just put on the wire.
  Since R383 made "the verdict comes from the daemon" the RULE, a
  client reading `isError` and expecting `stopKind` beside it got
  `undefined` on exactly those two paths, and the desktop's wire-first
  path collapsed the precise kind (`no_run_end`) into the generic
  `error` — a diagnosis the user cannot act on, on exactly the paths
  where the diagnosis matters most. There is now ONE assembler,
  `AetherCodeMethods.runEndFrame(String, String)`: it ALWAYS carries
  `stopKind`, and carries `isError` + `error` exactly when
  `StreamEvent.isErrorOutcome()` says "failure" — both straight from
  the engine's taxonomy, never a hand-rolled `startsWith`. All three
  emitters go through it, and the stream-json `result` frame carries
  `aethercode_stop_kind` too (the same contract on the other wire).
  The desktop's order became: the wire's kind → the local prefix
  match → the generic `"error"` LAST, so a R750d–R382 daemon (sends
  `isError`, no `stopKind`) no longer loses `no_run_end` /
  `consumer_timeout`.
  **Lesson 1232 — a contract written down in one place and honoured in
  three is not a contract.**
  **Lesson 1233 — a CONTRACT pin must FOLLOW the implementation. A pin
  that names a method goes red on a RENAME (which is not a defect), and
  a pin that names a LOCATION goes red on a REFACTOR (which may make
  the code better). R383's gate went red on R384's improvement for
  exactly this reason. Pin the INVARIANT, not the spelling.**
  **Lesson 1234 — a TRUNCATED extraction is the most expensive kind of
  green: the body is half a method, so every `assert.match` over it
  passes VACUOUSLY. `javaCode` blanks comments but copies string
  literals verbatim, so a `}` inside a literal closed the method body
  early — 978 such literals in `AetherCodeMethods.java`, 5 of 501
  extracted methods truncated. Brace counting must skip literals.**
  **Lesson 1235 — a scanner with no self-test has its bugs found by
  whichever gate happens to trip over them, which is not a plan.**
  **Lesson 1236 — fail loudly rather than lie: `javaMethodContaining`
  reports "no enclosing method" instead of quietly returning a block
  that is not a method.**
  **Lesson 1237 — an INVERTED invariant is often stronger: "this code
  must NOT hand-build a run_end frame" tolerates a rename AND catches
  the real defect, where "this code must call X" only pins the
  spelling.**
  **Lesson 1238 — a verdict WITHOUT a kind must not discard the
  precision the local list already has; the generic value goes LAST.**
  Doc: `docs/R384-one-run-end-frame.md`.
- **R385** (the mode surface must speak the daemon's vocabulary):
  `__PICK_MODE__` — the sentinel bare `/mode` returns — was claimed
  ONLY by the cmd.exe line mode; on Ink it fell through to the R362
  fallback and answered "no panel for that command in the TUI yet" for
  a feature that worked one keystroke away in the other renderer. A
  **FALSE FAILURE** is worse than an absent feature: the user assumes
  the capability does not exist, and then works around it by typing
  `/mode DEFAULT` — which happens to work, so the feature becomes
  "sometimes there". The permission-mode VOCABULARY was written in
  **six files / thirty-nine string literals** and the copies had
  already disagreed: the list was missing `ASK_BEFORE_TOOL` (a mode
  the daemon has, whose own javadoc says it was named for the TUI);
  the Ink header showed "TASK" where the cmd.exe header showed "ASK"
  for the same mode; the Ink fallback claimed `ACCEPT_TASK` while the
  daemon's default is `DEFAULT` (`AppState.permissionMode`); and the
  Ink header carried four names the daemon cannot produce (`AUTO`,
  `ASK`, `DENY`, `BYPASS` — the old `Action` enum). Now ONE
  vocabulary (`src/permissionModes.ts`) holds the names plus their
  label / badge / blurb / tone, checked against the daemon's
  `PermissionMode` enum; `/mode <name>` normalises its argument
  (the daemon's `valueOf` is case-sensitive and dash-blind, so
  `/mode default` and the daemon's own documented
  `/mode ask-before-tool` both used to fail); and a new gate requires
  EVERY sentinel the command layer emits to have an owner on BOTH
  renderers.
  **Lesson 1239 — an allowlist entry may be describing a category that
  does not exist.** `PICK_MODE` sat in r362's `INLINE_FAMILIES`
  ("renders inline, so it needs no owner") while it actually opens a
  PANEL; the excuse is what created the orphan.
  **Lesson 1240 — the payoff of collapsing a vocabulary is not fewer
  lines, it is that two renderers start saying the same thing.**
  **Lesson 1241 — the daemon's enum is the authority; a client's copy
  is checked against the SOURCE.**
  **Lesson 1242 — what a constant is CALLED in the other renderer is
  also a contract.**
  **Lesson 1243 — a fallback value is an assertion, and it is often a
  lie.**
  **Lesson 1244 — scan the COMMENT-STRIPPED text: `ts-scan` bails at
  an unterminated quote, and one apostrophe in a `line.ts` comment
  hides thousands of lines from the scan.**
  **Lesson 1245 — "imported the module" is not "imported the name".**
  **Lesson 1246 — the SHAPE in which a sentinel is claimed must be a
  shape the contract can see.**
  **Lesson 1247 — a false failure is worse than a missing feature.**
  Doc: `docs/R385-one-mode-vocabulary.md`.
- **R386** (the theme the user picks IS the theme they see): `/theme NAME`
  printed "theme → NAME" and **nothing on the screen moved**. The TUI had
  **three theme systems that never met**: a STATIC token table `t` that
  **29 components** import and render with (and which never changed), five
  palettes in `src/themes.ts`, and a React context whose `useTheme()` had
  **ZERO call sites** — so the computed palette was discarded on the
  floor. The theme VOCABULARY was written in **four files** and the
  copies had already disagreed: `themes.ts` shipped FIVE palettes,
  `commands.ts` accepted only THREE (`/theme kanagawa` and
  `/theme opencode` were rejected with "unknown theme" — two shipped
  palettes NOBODY COULD SELECT), `state.ts` typed `themeName` as a
  three-value union, and `tui.tsx` cast to the same three. A **second**
  vocabulary existed too: the `aethercode-themes` package
  (`light` / `dark` / `solarized-light` / …) drove the picker, its
  `ThemeStore.setActive()` wrote to `<UserHome>/.aethercode/theme.json`
  while the screen kept rendering the TUI's own colours, and the picker's
  selection never touched `state.themeName` — the field the renderer
  reads. Now `t`'s 22 palette roles are GETTERS over the active palette
  (the other 20 tokens and the 38 icons stay put — a workbench theme is
  not a syntax-colour theme), ONE registry (`src/themes.ts`) owns the
  names, `/theme` resolves through it (case-insensitively) and derives its
  error message from it, bare `/theme` opens the picker, and the picker
  writes `themeName` on select AND on preview (with Esc restoring what
  was there before). The `aethercode-themes` bridge files are deleted.
  **Lesson 1259 — a command that says it did something must have done
  it.**
  **Lesson 1260 — a computed value nobody reads is not a feature: every
  downstream of a computation must be nameable.**
  **Lesson 1261 — "one frame late" and "never changes" are the same user
  story: publish BEFORE any consumer reads, and remember that JSX
  attributes are evaluated in the PARENT's render body.**
  **Lesson 1262 — a list that is one short tells the user the feature
  does not exist; derive the list and the error message from one place.**
  **Lesson 1263 — two vocabularies are worse than one half-right
  vocabulary: a selection must be written to the field the renderer
  READS.**
  **Lesson 1264 — when mutating the product does not turn the gate red,
  suspect the GATE: the hole was in the shared `claimedBy()` helper
  (its `===` branch accepted a sentinel PREFIX).**
  **Lesson 1265 — one definition written three times is worse than one
  written once; find the second copy and fold it into a shared module
  before writing the third.**
  Doc: `docs/R386-the-theme-you-pick-is-the-theme-you-see.md`.
- **R387** (`/clear` must really clear, and both renderers must say the
  same thing): `/clear` was the only command whose CATALOGUE entry
  ("clear the scrollback"), whose LINE renderer (a real `\x1b[2J` wipe)
  and whose INK renderer (`"(clear is a no-op in this build; restart for
  a fresh scrollback)"`) said three different things. The Ink half was
  HONEST — R378 deferred it as "another honest gap" — and it was still
  broken, because the capability was never missing: the daemon already
  had `createSession` registered on BOTH transports. And clearing the
  VIEW alone would have been a FALSE CLEAR: `state.turns` is a MIRROR of
  the daemon's transcript (R372 replays `getTranscript` into it), so the
  model would still remember the conversation, the user could not see it,
  and the next session switch would bring the whole history back. Now ONE
  module (`src/clearConversation.ts`) owns the method, the params, the
  session-id extraction and the outcome sentence; BOTH renderers call
  `runClear`, the clear is ATOMIC (the daemon confirms a new session
  BEFORE the scrollback is replaced — otherwise a failure leaves an empty
  screen with a model that still remembers everything), and a refused or
  malformed answer is a FAILURE that never invents a session id. The
  daemon was NOT changed: `createSession` is non-destructive, so the old
  conversation is still recoverable from `/sessions` — a new
  `clearTranscript` RPC would have been MORE direct and strictly WORSE.
  `adoptSession` now also drops the PREVIOUS conversation's error card.
  **Lesson 1266 — an honest "I did not do it" is not the same as "it may
  not be done": when the capability already exists, a refusal only
  repackages the defect.**
  **Lesson 1267 — the view is not the session: clearing the mirror brings
  the history back.**
  **Lesson 1268 — a "clear" must be atomic: confirm first, replace
  second.**
  **Lesson 1269 — changing the code is not changing the behaviour: one
  mutation needle hit the wrong line and the gate stayed green by
  luck.**
  **Lesson 1270 — a behaviour description in a document is an assertion
  too: the TUI README claimed "Ink: redraw" for a path that never
  redrew.**
  **Lesson 1271 — naming a daemon method is a contract; naming a LOCAL
  function is not: pin the MODULE, not the symbol (a pin on a name goes
  red on a rename).**
  **Lesson 1272 — do not touch the daemon when an existing RPC already has
  the right semantics: `createSession` is non-destructive, a new
  `clearTranscript` would have destroyed the conversation.**
  Doc: `docs/R387-clear-starts-a-fresh-conversation.md`.
- **R388** (one name, one handler; one list, one description): building
  0.2.74, esbuild warned on **every** build — *"This case clause will
  never be evaluated because it duplicates an earlier case clause"* —
  `/budget` had **TWO `case` arms in the same switch**. The second was
  DEAD CODE, so the daemon's `setPhaseBudget` was **UNREACHABLE** from
  the TUI, and the CATALOGUE described **that dead arm** ("set a phase's
  tool-call / cost cap") while the LIVE arm set the local cost bar. The
  dead arm carried a SECOND lie: an omitted third argument was
  documented as "the USD cap stays", but the daemon's convention is
  **0 = unlimited** and `setBudget` OVERWRITES — so omitting it silently
  removed a cap. And the command PALETTE carried its own hand-written
  description table: **65 of the catalogue's 88** commands rendered an
  EMPTY hint (the palette is the DISCOVERY surface), and the 23 that had
  one could disagree with the catalogue. R380 had made the catalogue the
  only list for `/help` and the tab completion and had **left the palette
  behind** — R378's Lesson 1197. Now the phase cap has its own name
  (`/phase-budget`, with the daemon's three required fields, the cost cap
  now REQUIRED rather than defaulting to "unlimited"), the palette's
  descriptions are DERIVED from the catalogue, and the hand-written table
  is deleted.
  **Lesson 1273 — one name, one handler: a duplicate `case` label is not
  an error, it is dead code.**
  **Lesson 1274 — the catalogue can describe a branch nobody can reach.**
  **Lesson 1275 — if "leave it unchanged" has no encoding, do not write
  it: a required argument is honest, a default that means "unlimited" is
  a trap.**
  **Lesson 1276 — after you fix one consumer, ask how many consumers
  there are.**
  **Lesson 1277 — an empty description is worse than no row at all.**
  Doc: `docs/R388-one-name-one-handler.md`.

## Watch out for (R735 additions)

- **Every terminal `stopReason = "…"` in `QueryEngine.tryAdvance`
  must be followed by `action.accept(new StreamEvent.RunEnd(...))`
  before `return false;`.** `QueryEngineR735Test` enforces this;
  if you add a new hard-stop branch, the test's `checked >= 4`
  floor will also make you re-validate the contract.
- **Observer-derived scroll state needs a `useLayoutEffect` snap
  plus a "who scrolled" tag.** The scroll listener registers on
  mount and fires *before* any `useEffect` correction, so
  `pinned = distance < 80` is garbage on the first tick. See
  `MessageList.tsx` `userScrolledRef`.
- **`useLayoutEffect` ≠ "layout is done" (R735-fix1).** It
  guarantees DOM *commit*, not final *layout*. A single
  `scrollTop = scrollHeight` inside it reads a STALE
  `scrollHeight` (markdown blocks, `<details>` folds, and the
  streaming cursor resolve heights in later passes) and lands the
  viewport mid-transcript — the user reported "the newest tool card
  renders above the prompt". Any snap-to-bottom after the content
  *changes shape* must converge over a bounded number of
  `requestAnimationFrame`s, exit when the measured bottom offset
  stops moving, and `cancelAnimationFrame` on cleanup. See
  `MAX_SNAP_FRAMES` in `MessageList.tsx`. Note the asymmetry: the
  auto-scroll effect only needs a single rAF (it re-measures on
  every content change); the mount / session-switch snap needs
  full convergence.
- **`● Idle` is not a health indicator** (pre-R735). The Header now
  has a fourth `● Failed (reason)` bucket; if you touch the
  status pill, keep that bucket or the "dead engine looks
  healthy" regression comes back.
- **`QueryEngineAnchorR726Test` is red on some checkouts** for
  reasons unrelated to current work (it reads `docs/R7*.md` from a
  temp dir). Don't chase it when validating an unrelated change.
- **`currentLlmIt.next()` inside `tryAdvance` needs a top-level
  `catch (Throwable t)` that emits RunEnd (R735a).** Without it,
  any exception escaping the Spliterator (e.g. upstream 500 from
  the chat provider that escaped the retry loop) silently kills the
  stream with no terminal event delivered to the renderer, which
  falls into `● Idle` with no error banner / retry. Pin the
  contract with `tryAdvance_hasOuterTryCatchRuntimeException`.
- **An exact `Set.has()` across the wire is a latent bug (R735b).
  `failedStopKinds` must prefix-match.** The engine emits
  *decorated* stopReasons — `SpringAiChatClient.java:325` produces
  `"error: <class>: <msg>"` (~120 chars, embeds a URL) — so
  `Set.has("error")` returned false and every upstream 500 was
  classified as a success, leaving the renderer in `● Idle`. Use
  `startsWith(\`${k}:\`)` and store the **bare kind** for display.
  Guarded by `failedStopReasonR735b.test.ts`.
- **Verify the patch is inside the jar, not just that the build
  succeeded (R735b).** `mvn package` reports `BUILD SUCCESS` and
  syncs a byte-for-byte correct jar that can still contain a stale
  class — Maven's incremental compiler skips regeneration when the
  diff looks formatting-only. Extract the class from the final
  artifact and grep its constant pool:
  `[System.IO.Compression.ZipFile]::OpenRead($jar)` →
  `QueryEngine$1.class` → `$t.Contains('<your marker>')`.
  When a deploy "doesn't take", run `mvn clean package`.

## Watch out for (R736 additions)

- **The provider's tool-call contract is **adjacency-preserving
  batch**, not id-existence (Lesson 1054).** "Every tool_use has a
  matching tool_result, and every tool_result has a matching
  tool_use" is necessary but NOT sufficient; the surviving
  tool_use ids on any assistant must equal the ids of the tool
  results in the **immediately contiguous** tool-result batch,
  with no non-tool messages between. The validation message is
  `400 invalid params, tool result's tool id (call_X) not found
  (2013)` from `api.minimaxi.com` (and the bare `500 unknown
  error (1000)` from the parallel fallback). Any transcript
  contamination — L4 head-trim, mid-session retries, schema
  migration leftovers — will silently break this. The
  `QueryEngine.stripOrphanToolResults` helper has been rev3'd
  to enforce adjacency. If you add a new transcript-trimming
  step (pruning, compaction, schema migration), make sure the
  survivor of that step keeps assistants' tool_use blocks in
  the SAME positions they were declared, or you'll spawn a new
  shape that breaks the API.
- **When you strip a declaration in one pass, you owe a second
  pass to drop its now-orphaned tool_result (Lesson 1055).** R736
  rev2 only handled cross-batch aliens; rev3 added the
  `survivingUseIds[ownerIdx]` check that drops TRs whose owner
  no longer carries their id post-strip. Look for the marker
  line `no longer carries a tool_use for this id — its own pass
  stripped it as dangling` in
  `$env:TEMP\aethercode-daemon-port22888.log` to confirm the
  self-stripped branch fired for a given transcript pathology.
- **For transcript-repair work the unit tests are necessary but
  not sufficient (Lesson 1056).** The transcripts on disk after
  L4 head-trim and mid-session interruption contain shapes the
  unit tests against idealized pairs don't enumerate. Verify
  per-deploy by emitting a unique log marker in each repair
  branch and grepping the daemon log right after a `query`
  call:
  `Select-String 'R736:.*(no preceding assistant|answered a DIFFERENT|no longer carries)' $env:TEMP\aethercode-daemon-port22888.log`.
  If R736 logs a clean "no changes" line and the API still 400s,
  the live shape is one the unit tests don't model — fall back
  to dump-then-patch.

## Watch out for (R741–R743 additions)

- **A transcript-repair pass may only DROP or REWRITE-IN-PLACE.
  It may not change a message's ROLE.** R741: `TranscriptPruner`'s
  L3 `buildDedupeStub` replaced a collapsed `TOOL_RESULT` with a
  `Role.USER` side-note. That single field is what broke adjacency
  (Lesson 1054) — a USER message terminates the contiguous
  tool_result batch, producing `400 (2013)` even though
  `stripOrphanToolResults` would have found nothing wrong. **R736's
  repair pass cannot fix this class of bug** because it only drops
  messages; it can never re-create the tool_result the stub
  swallowed. If you add a new transcript pass, keep the role.
  Guarded by `TranscriptPrunerDedupeAdjacencyR741Test` (6 cases).
- **A side-note that must live inside a tool batch has to be a
  `ToolResultBlock` carrying the original `tool_use_id`**, not a
  `TextBlock` — otherwise the provider doesn't count it as an
  answer to the declaration.
- **Pair EVERY terminal `RunEnd` with `queue.offer(POISON)`**
  inside `SpringAiChatClient.runCall`. R738 fixed the streaming
  `catch`; R742 fixed the `it == null` retry-exhaustion branch
  (`<runCall(); queue.offer(POISON)>` in the runner lambda is only
  reached on a NORMAL return, so every early `return;` skips it).
  Symptom when missing: the desktop sits in green `● Idle` with no
  error banner and no ↻ retry, while the `RunEnd` sits unread in
  the queue. Guarded by `SpringAiChatClientR742Test` — which bounds
  its search to the `if (it == null) { … }` block precisely because
  R738's own test (`indexOf(POISON) > 0` anywhere later in the
  file) passed against this still-broken branch.
- **`StreamEvent` owns the stopReason taxonomy.** Use
  `re.bareKind()` / `re.isDeterministicHardStop()`; never
  hand-roll a `startsWith` heuristic. R743 found FOUR independent
  classifiers (`AetherCodeMethods` metric, `EngineContinuationDispatcher`
  metric, `TodoContinuationHook` continuation gate, and both span-status
  writers) and three of them were wrong in different directions:
  - `startsWith("loop")` missed `same_error_hard_stop` and `cancelled`
    → `incLoopStop()` under-counted the unattended stops it exists to alert on.
  - `startsWith("loop_")` missed `loop_detected: …` (that starts
    `loop_d`!) **and** `same_error_hard_stop` → the hook
    auto-continued a run the engine had just hard-stopped, silently
    undoing R739; it also resurrected R721 user cancels.
  - `startsWith("error")` missed `runtime_exception: …` /
    `cancelled` / `same_error_hard_stop` → all recorded as span
    status **"ok"**.
- **A deterministic engine decision must be honoured
  deterministically downstream (R739's lesson, one layer up).**
  When the engine hard-stops on a provably-broken pattern, no
  auto-continue path may re-dispatch it.
- **Pre-existing red to ignore:** `QueryErrorNotificationTest.query_catchEmitsRunEndAndErrorLog`
  asserts a `run_end` with `isError=true`, but since R735a the
  engine emits its own `runtime_exception: …` `RunEnd` (no
  `isError` field) first, so the protocol synthetic handler is never
  reached. Verified pre-existing on 2026-10-20 by reproducing with
  all R743 changes stashed. Reconciling the two means touching the
  R735a terminal-event path — tracked as a follow-up, see
  `docs/R741-R742-R743-bug-fixes.md`.
- **Assertj's `assertThat(String).contains(a, b)` is VARARGS** — it
  asserts the source contains BOTH strings. Passing your failure
  message as the second argument makes the test assert that the
  source contains your own message. Use JUnit's
  `assertTrue(s.contains(x))` for source-pin tests.
- **The deploy artifact is now `aethercode-cli-0.1.0-SNAPSHOT.jar`
  (56 MB fat jar), NOT `…-shaded.jar`.** The "Daemon deploy cycle"
  section above still names the shaded jar — update it if the shade
  plugin is ever removed. Desktop destination path is unchanged.
- **Comment markers (`// R741:`) are stripped by javac and are NOT
  in the class constant pool.** Verifying a fix landed in the jar
  must grep the *compiled* artefact — the new method reference
  (`ContentBlock$ToolResultBlock`), the new method name
  (`isDeterministicHardStop`), or a new log string. Verified via
  `javap -p -c` for R741.

- **R748** (scroll permanent latch + L4 self-consumption): two
  independent desktop bugs. (1) `userScrolledRef` in
  `MessageList.tsx` was a ONE-WAY latch cleared only by
  reaching the bottom again — but `distance` is measured
  against a `scrollHeight` that grows with every streamed token,
  so content growth alone armed it and no user action could
  clear it. Fix: arm only when `scrollTop` itself moved
  (`scrollTopMoved`), plus a TTL (`USER_SCROLL_GATE_TTL_MS`
  = 4s) + a wakeup timer so following resumes. `shouldFollowTail`
  must read `!isUserScrollGateActive()`, NOT the raw boolean —
  reading the boolean bypasses the TTL and restores the latch.
  (2) `stripOldestToFit` re-trimmed the FULL on-disk transcript
  every turn, so the drop counter grew ~6 messages PER TURN and
  the working window shrank 139 -> 107 inside ONE user request;
  the model forgot its own work, began re-reading files, and
  17.6% of requests were dropped by the provider (the "卡住然后
  恢复" symptom — 120s/143s/449s stalls are the R697 retry
  ladder's fingerprint). Fix: a shrink-to-fit tier BEFORE
  head-drop that uniformly clips oversized TOOL_RESULTs to a
  descending water mark. Clipping is REQUIRED, not cheaper:
  dropping a tool_result forces R736 to strip its tool_call and
  the whole turn vanishes.

- **R749** (stale `Running` after a daemon restart): the desktop
  showed "Running" for 7 minutes while `jstack` showed zero engine
  threads and the daemon had processed zero queries since boot. The
  renderer inferred "is a run in flight?" from ONE signal — "have I
  seen a chunk lately" — and after a reconnect that inference is
  always wrong: a freshly-established healthy WS connection is
  silent-but-fine, so every liveness signal reads green while
  `isStreaming` stays stuck true from the dead run. The
  `daemon.disconnected` notification that would have cleared it is
  only emitted when the ping fails / read errors / close arrives,
  and a supervisor that reconnects in between means it never fires.
  Fix: stop inferring. `inFlight` in `AetherCodeMethods` is
  authoritative — `query()` registers before any event flows and the
  `finally` removes on EVERY exit path (success / hard-stop /
  cancel / throw) — so `getState().isRunning` answers "is this run
  actually executing" with no heuristics. The renderer reconciles
  against it in TWO places: `initialize()` (the reconnect path,
  immediately) and `refreshEngineState()` (the 15s tick). The guard
  is one-directional (`isRunning === false && isStreaming`) because
  the converse legitimately happens (a run that started after our
  snapshot) and treating it as a desync would kill live runs. Also
  fixed the watchdog's own blind spot: `lastChunkTs <= 0` used to
  bail out, which is EXACTLY the window between "isStreaming = true"
  and the first chunk — a run killed there was unwatchable; it now
  falls back to `currentQuery.startedAt`.

- **R750** (TUI slash-command registry has no renderer contract):
  the 2026-10-21 TUI agent-interaction benchmark found that
  `aethercode-tui/src/commands.ts` returns internal `__X__` sentinels
  (`local: "__MEMORY_PANEL__:project"`, `"__TODO_BOARD__"`, …) that each
  renderer is supposed to recognise, but **17 of the 45 sentinels are
  claimed by neither `tui.tsx` nor `line.ts`** — so the user typing
  `/memory` sees the literal text `__MEMORY_PANEL__:project` printed
  back (Ink falls through to `tui.tsx:1186-1188`
  `dispatch({type:"sideNote", message: slash.local})`; line mode falls
  through to `line.ts:1832-1834` `logAbove(colorize(slash.local, …))`).
  Affected commands: `/memory` `/memory-edit` `/todos` `/mcp`
  `/mcp-login` `/mcp-reconnect` `/agent-pick` `/effort-pick` `/cwd-pick`
  `/threads` `/consents` `/notifications` `/workflow` (bare)
  `/update` `/update-deps` **and `/mode` (bare — the Ink path has no
  mode picker; only `line.ts:1816-1831` does)**.
  The matching React components exist and are complete but unreachable:
  **27 components / 5,859 lines** are importable from neither entry point
  (`MemoryPanel` 420, `ModelSelector` 392, `ConsentModal` 379,
  `GrantsManager` 355, `ThreadSelector` 209, `AgentSelector` 207,
  `McpViewer` 201, `EffortPicker` 188, `CwdSwitcher` 176,
  `NotificationCenter` 222, `ContextMeter` 251, `TokenChart` 174, …),
  plus 11 helper modules / 3,393 lines — 38 files / 9,252 lines total.
  `state.ts:452,469` declare `agentPickerOpen` / `effortPickerOpen` and
  `state.ts:1752,1765` implement their reducer cases, but **nothing
  dispatches either action**. `tui.tsx:45` imports exactly one
  panel-style component (`TodoBoard`), and renders it as a passive
  right-column widget at `tui.tsx:2089`.
  **Why:** this is one architectural defect, not 17 bugs — the command
  registry and the renderers share no contract, so every new sentinel can
  silently fall through. `SLASH_HELP` (`commands.ts:17-94`, 88 entries)
  advertises all 17, so the bug is user-visible on first run.
  **How to apply:** when adding a slash command that returns a `local`
  sentinel, you owe a matching `if` branch in **both** renderers, or it
  must be added to an explicit handled-token set. Assert coverage with a
  reachability/BFS check over the static + `await import()` edges —
  a component nobody imports is not "done", it is dead code.
  Also note `SLASH_HELP` (88) and `SLASH_COMMANDS` (76) have drifted
  apart, and `SLASH_HELP` still carries development notes
  (`"对应历史 round: …"`, `commands.ts:29,39`) in user-facing text.
  Full benchmark + 12-dimension comparison:
  `D:\tmp\agent-experience-benchmark\agent-experience-gap-analysis-2026-10-21.md`.

- **R750a** (TUI cannot interrupt a run; "queued" prompt is discarded):
  separate from R750 and worse — it loses user input. The TUI has **no
  cancel/interrupt RPC for the main run** (the only one is
  `subagentCancel` for subagents). `Esc` in `tui.tsx:1619-1623` only
  closes the search bar / help overlay; it does not stop the turn. The
  only exit is `Ctrl+C`, which does `dispatch({type:"exit"})` + `exit()`
  at `tui.tsx:1511-1515` and tears down the daemon with the TUI.
  Worse, `tui.tsx:798-805` pushes a toast reading
  `"model is still working — prompt queued"` and then `return`s — **the
  typed text is thrown away, not queued**. `state.ts:93,803` has only
  `submitting: boolean`; there is no `pendingPrompts` / queue array
  anywhere in `state.ts`. Claude Code's equivalent (`interactive-mode.md`)
  really queues, lists queued entries in the conversation, and binds
  `Ctrl+Enter` to flush them; its `Esc` explicitly "Stop the current
  response or tool call mid-turn so you can redirect".
  **Lesson:** a toast that asserts a state the code does not implement is
  worse than no toast — the user believes their prompt is safe. Any
  "queued / will resume / in progress" string must be backed by an
  actual queue structure, or the message must be changed to describe what
  really happens (e.g. "press Ctrl+C to stop").

- **R750b** (stream-json: `tool_use` lost, duplicated, and `no_run_end`):
  four protocol bugs, three of which were invisible to source-pin tests.
  Full write-up: `docs/R750-stream-json-protocol-fixes.md`. The load-bearing
  lessons:
  - **`tryAdvance`'s contract has TWO halves, and the second is easier to
    miss.** It may not hand the action *more* than one event per call (that
    one loses events to `StreamConsumerGuard`'s probe thread — the original
    `tool_use` loss), AND it may not return `true` after handing the action
    *none* (that one desynchronises `Spliterators.AbstractSpliterator`: the
    iterator caches "has an element", `next()` finds nothing, and the next
    `hasNext()` reports exhaustion → the consumer exits before the terminal
    RunEnd → `no_run_end: engine stream ended without RunEnd`). The
    turn-start branch legitimately produces no consumer-visible event, so it
    ended with a bare `return true;`. Fixed by wrapping the body in
    `engineLoop: while (true)` and routing every such branch through
    `if (deliveredOrContinue(action)) return true; continue engineLoop;`.
    **Any new `tryAdvance` exit must answer: did this iteration actually
    deliver an event? If not, it cannot return true.**
  - **`ToolUseStart` had two emitters for one call** — the model-stream
    pass-through and `StreamingToolExecutor.Event.Started`, same id. On the
    wire that is a duplicate `tool_use`. Deduped via `announcedToolUseIds`.
    **"No orphans" and "no duplicates" are independent assertions** — the
    duplicate passed every pre-existing orphan check.
  - **`RunStart` is run-scoped, not turn-scoped.** It lived in the
    `currentLlmStream == null` branch, which every turn enters → one
    `system/init` per turn. `runStartEmitted` latch; exactly one per run.
  - **A terminal `RunEnd` must NOT go through the `pendingEvents` buffer.**
    Buffering it and then draining an older event before `return false`
    strands it — the exact green `● Idle` silent death R735a/R744 exist to
    prevent. The outer catch clears the buffer and offers the RunEnd
    directly.
  - `emitSubTaskTransitions(action)` wrote straight to the caller's action
    (emitting several `SubTaskStart`/`End` in one `tryAdvance`); it is now
    called as `emitSubTaskTransitions(stEvent -> emit(stEvent))`.
  - **Regression tests must consume with `while (it.hasNext()) out.add(it.next())`,
    not `forEach`.** `forEach` passes a real action to `tryAdvance`, so it
    cannot see over-emission *or* under-delivery; the `hasNext`/`next` loop
    is `StreamConsumerGuard`'s production shape and is the only one that
    discriminates. `QueryEngineEventDeliveryR750Test` uses it deliberately.
  - **Pre-existing red, unchanged:** `QueryErrorNotificationTest.
    query_catchEmitsRunEndAndErrorLog` (see the R741–R743 note above; the
    engine's own `runtime_exception` RunEnd shadows the protocol synthetic
    handler). Verified pre-existing on 2026-10-22 with R750 stashed.

- **R750c** (structural bounds for source-pin gates; the audit tool lied
  three separate ways before it told the truth):
  `aethercode-desktop/src/test-support/slice-structural.ts` replaces the
  fixed-character slices. `sliceBlock(source, anchor)` returns the text from
  an anchor to its matching close brace, so a bound cannot move when someone
  writes a comment. Three findings, each of which cost real time:
  - **A magic window is a latent gate.** `slice(idx, idx + 900)` is a guess
    about a function's length. It is correct once and rots silently the first
    time prose is added above the line being checked. The gate still *looks*
    like it is auditing, so the drift is invisible.
  - **Two implementations of one rule, one of them inert.**
    `matchBrace` computed `const next = skipConstruct(src, i)` and then
    discarded it, doing its own `/*` check — so the comment handling *inside*
    `skipConstruct` was dead code. Comment state now has exactly one owner.
  - **My audit tool reported a broken gate that was fine.** The first version
    of `audit-window-gates.mjs` credited a *global* assertion
    (`assert.match(tuiCode, /x/)`) against a *windowed* slice, and printed
    "586% used" for a healthy test. **Lesson 1115 — an audit tool that has
    never been checked against a known-good case will confidently report
    nonsense; a false positive costs more than no audit, because it sends
    someone to repair a healthy test.**
  - **Lesson 1116 — a test that exercises a trap must place the anchor so the
    trap is actually inside the scanned region.** The `line.ts` trap
    (`"…on memory/* — only append…"`) sits at offset 48 inside a quote span
    of 14..93, so the quote branch consumes it and the comment branch is
    *never reached there*. Three revisions of that test anchored on functions
    that closed before the trap, plus one that asserted
    `not.toContain('on memory/*')` when the string is legitimately data —
    all passing, all measuring nothing.
  - **Two implementations that agree on well-formed input cannot be told
    apart by tests built from well-formed input.** The `/*`-jump and the
    comment-state machine differ only on an *unterminated* comment; that is
    the only discriminating case, and it is now pinned.
  - **Lesson 1117 — a threshold must be measured, not guessed.** A `20 KB`
    region bound failed on correct code because the largest genuine function
    in `line.ts` is 36554 chars. Measured max, then set the bound above it.
  - Audit tool: `aethercode-tui/scripts/test/audit-window-gates.mjs`, run with
    `node scripts/test/audit-window-gates.mjs <repo-root>`. Reports per-gate
    headroom on **comment-stripped** source (via `strip-comments.mjs`), so
    surrounding prose does not count against a window. Exits non-zero only
    when a window is genuinely exhausted. Current state: 3 gates, 0 exhausted.
  - **Non-global regex + `exec()` in a while loop = infinite loop.** The
    first audit run hung for 180 s on exactly this. Every pattern in a scan
    loop must carry `g`, plus an iteration guard.

- **R363** (TUI can interrupt the run in flight): the daemon-side
  cancel was already R721-hard (`done.cancel(true)` +
  `Thread.interrupt()` + `ProcessHandle.destroyForcibly` + a 5s
  `Thread.stop`, ~7ms settle) — **every line of plumbing to reach it
  was missing.** `cancel` is keyed by `runId` and reads
  `params.runId` unconditionally, while `sendPrompt` did
  `client.request<unknown>("query")` and threw away the
  `{runId, accepted}` response. Now: `State.activeRunId` +
  `cancelRequested`, three actions (`setActiveRunId` /
  `requestCancelRun` / `setCancelSettled`), and THREE runId sources
  — the query response, `{ok:false, busyRunId}` (session-lock
  conflict), and the `stream_event` / `permission_request`
  notification params. Same path in line mode via a new optional
  `LineInputCallbacks.onEscape` that fires on a **bare** ESC only
  (CSI sequences are consumed first); `pickFromList` calls
  `lineInput.pause()` so a picker still wins Esc. Full write-up:
  `docs/R363-tui-cancel-interrupt.md`.
  - **An `if (key.escape) … return;` branch earlier in the handler
    makes a run STRUCTURALLY uncancellable, no matter what the
    reducer holds.** The decision-card collapse/expand pair sat
    ahead of every cancel candidate, so Esc could only ever fold a
    card. When adding a new "Esc cancels X" feature, check for
    earlier `return`-on-escape branches FIRST, and resolve the
    whole thing as one ordered ladder (overlays → stop the run →
    drop the queue → the pre-existing toggles).
  - **Both run-boundary transitions must clear the cancel latch,
    not just the successful path.** `submit` and `streamEnd` each
    clear `activeRunId` + `cancelRequested`; otherwise the *first
    Esc of the next turn* is a silent no-op and the run looks
    uncancellable again. A cancel RPC that **fails** must release
    the latch separately (`setCancelSettled`), or the strip says
    "stopping…" forever on a run that is still running.
  - **A daemon REFUSAL (`{ok:false}`) must not enter streaming.**
    No run is coming, so leaving `submitting` true hangs the R362
    queue drain forever.
  - **A test that writes into the directory another test compiles
    is a test-ordering landmine, not a flake.** 15 node:test suites
    wrote `_…` shims into `src/` and `unlinkSync`'d them at module
    end; `node --test` runs files in parallel, so the full-project
    `tsc --noEmit` (`phase-7-t7-10.test.mjs`) hit `TS6053 … not
    found` in the write→unlink window and went red only under
    `npm test`. Fixed at the root: `tsconfig.json` excludes
    `src/**/_*.ts{,x}`, and the three `r196-*` suites put their
    shim in `tmp/` with `--rootDir` at the package root. **When a
    source-pin test fails only in the full suite, suspect
    cross-file filesystem coupling before suspecting the code
    under test.**
  - **A source-pin gate must be watched going red before it is
    believed green.** R363's first version asserted
    `setActiveRunId` appears in `tui.tsx` — satisfied by the two
    notification fallbacks alone, so deleting the query-response
    capture entirely still passed. Its ordering assertion also
    anchored on `setDecisionCardExpanded`, so the "move the block
    below" mutation inserted it *before* the anchor (the correct
    order) and faked a pass. Fix: anchor the assertion inside the
    function under test, and anchor ordering on a landmark
    strictly downstream. `scripts/test/r363-mutate.mjs` (10 cases,
    deliberately NOT in `npm test`) is the harness that caught
    both.

- **R364** (`/cwd-pick` actually switches): R362's panel audit
  marked the cwd panel `ink: 'unavailable', line: 'unavailable'`
  with the note "the backend has no setCwd RPC". **Both halves
  were false.** `setCwd` is the **desktop's Tauri IPC command**
  (`aethercode-desktop/src/store/index.ts` → `rpc.setCwd(path, sid)`,
  handled by the Rust supervisor) — the TUI speaks JSON-RPC to the
  Java daemon and had copied that name across, so every `/cwd-pick`
  died on `-32601`. The JSON-RPC method is `switchProject`
  (`AetherCodeMethods.java:1701` register, `HttpJsonRpcServer.java:837`
  HTTP arm, `:2351-2409` the real implementation) — and `/cwd <path>`
  plus line mode's `panelCwdPick` had been calling it correctly all
  along. Full write-up: `docs/R364-cwd-rpc-name.md`.
  - **Method names are namespaced by transport.** The same concept
    has different names over Tauri IPC vs JSON-RPC. Copying a name
    without its transport is invisible to the compiler and always
    fails at runtime with -32601.
  - **Renaming the RPC would have made the UI lie *louder*.** Fixing
    only the name makes `/cwd-pick` SUCCEED while the panel still
    shows the directory the user just left — three more defects had
    to land with it: no `cwd_changed` case in either renderer (the
    daemon has been emitting it all along), no cwd anywhere in
    `State` (it was an immutable launch prop), and `getState` does
    not return a cwd at all. `State.cwd` + a `setCurrentCwd`
    action + a single derived `const currentCwd = state.cwd || cwd`
    now feed 10 call sites, including **four `sdd.*` RPC payloads**
    that were telling the daemon to build in a directory the session
    had already left. Startup reconciles against `listProjects`
    (the only read that carries the daemon's real binding).
  - **A regex comment stripper silently eats code.** Every source-pin
    gate used `src.replace(/\/\*[\s\S]*?\*\//g, …)`, and `line.ts`
    contains the string `"...no update or delete RPC on memory/* …"`.
    That `/*` reads as a comment opener and blanks the next **916
    lines of real code**. Replaced with a real scanner at
    `scripts/test/strip-comments.mjs` (tracks string + template
    literals, `${}` nesting), shared by all four gates. Only
    `line.ts` was affected, and R363's assertions all sit outside
    the window — but any future assertion inside it would have been
    silently testing whitespace.
  - **A guard built on length is decorative.** The scanner preserves
    length by design (so positional assertions stay valid), which
    made `assertNotOverStripped`'s `(orig.length - stripped.length)`
    ratio permanently 0. It has to count blanked non-newline
    characters. Measured densities: median 26.5%, max 64.1%
    (`src/rpc.ts`) — threshold set at 85%.
  - **Source-pin assertions must not be length-anchored.** Four in
    the R363/R364 gates sliced `idx ± N`; one went red purely because
    an unrelated comment pushed a block 400 chars away, and one only
    ever asserted *presence* in a window while its name claimed
    *ordering*. All are now index arithmetic between block starts or
    function-body slices.
  - **`[IO.File]::WriteAllLines` joins with `Environment.NewLine`,
    which is CRLF on Windows.** Three line-based replacements
    converted the entire `tui.tsx` from LF to CRLF — violating this
    package's convention, and the reason a mutation regex using
    `\n        }` stopped matching. Prefer the Edit tool for TS
    source; if a shell rewrite is unavoidable, verify line endings
    afterwards across `src/` + `scripts/`.
  - **A vacuous assertion looks exactly like a passing one.** The
    "a blank cwd must not wipe an established one" test ran against
    `INITIAL.cwd === ""`, so `"" === ""` held even with the blank
    guard deleted. The mutation battery caught it; the test now sets
    a real cwd first.

- **R365** (the panel registry can no longer lie): R362 shipped
  `panelIntents.ts` as "the single source of truth" with **ten rows at
  `ink/line: 'unavailable'`** — **eight of which were false.** The
  panels had been wired by that same round; the table was never
  updated. R362's six checks on the table all verified STRUCTURE (entry
  exists, gapNote present, component file resolves, ids unique) and
  none verified TRUTH, so ten plausible lies scored a perfect pass.
  Write-up: `docs/R365-panel-registry-truth.md`.
  - **A status field that can be false without failing anything is
    worse than no status field** — the next reader trusts it. The fix
    is to DERIVE the status from the renderer source instead of
    declaring it: `ink = PANEL_BY_INTENT[id] exists && tui.tsx has
    case "<panelId>":`, `line = every sentinel has a case arm in
    line.ts`. `r365-panel-truth.test.mjs` parses both and fails on
    disagreement, so changing a renderer without the registry breaks
    the suite and vice versa.
  - **`unavailable` conflates three opposite situations.** A new
    `PanelBlocker` distinguishes `not-wired` (the backend works, write
    the UI), `backend-missing` (no such RPC — do NOT write it, it would
    be a dead button) and `no-command` (the slash command does not
    exist, so the sentinel has no producer). Required whenever either
    renderer is `unavailable`.
  - **Do not advertise a command that does not exist.**
    `helpByGroup()` iterated every registry row, so `/help` listed
    `/context` — but `handleSlash` has no `case "context"`, so typing
    it answered "unknown slash command: /context. Try /help."
    `advertised?: boolean` + `ADVERTISED_INTENTS` keeps the
    placeholder row without shipping the dead link.
  - When a derived-status gate parses a source anchor (a
    `PANEL_BY_INTENT` literal, a `case` switch), assert the parse came
    back non-trivial FIRST. An empty parse flips every `mounted`
    derivation to `unavailable` and turns the gate green for entirely
    the wrong reason.
  - `aethercode-tui/src/panelIntents.ts` must stay **pure ASCII**. It
    was GBK-double-encoded once already, and that cleanup left `-?`
    where em dashes had been; they are now plain `-`.

- **R366** (cross-transport method names become an executable rule):
  R366 set out to wire an Ink workflow picker and stopped, because
  `workflow/list` turned out not to exist on the daemon the TUI talks
  to. Auditing every call site found **13 method names the TUI sends
  that this daemon does not have** — 3 real bugs plus 10 genuine gaps.
  Write-up: `docs/R366-rpc-name-contract.md`.
  - First establish WHICH server the TUI reaches. `ac-tui.ts` spawns
    `aethercode.jar --daemon`, i.e. `DaemonRunner` ->
    `AetherCodeMethods.registerAll` + `MemoryMethods`. It does **not**
    reach `SupervisorProcess` / `SupervisorRpcServer`
    (`aethercode-tasks`), which only the standalone task CLI starts.
    `workflow/list`, `workflow/run` and `task/pause|resume|kill` all
    live on that other server.
  - The three real bugs: `model/set` (DTOs exist under
    `protocol/rpc/model/` from Phase 1.2 / T-1-19, but **no handler was
    ever registered** — and a T-6-17 comment claimed "the daemon maps
    both", which was false), plus `workflow/list` and `workflow/run`.
    The real names are `setModel` and `runWorkflow`. **The param key
    changes too**: `setModel` reads `model`, not `name`, so a
    rename-only fix still throws.
  - This is the third occurrence of one disease (after R364's
    `setCwd` and R365's lying registry): a name that exists in *some*
    layer, sent to a layer that lacks it. Invisible to the compiler,
    uniformly `-32601` at runtime. **The only detection is to read the
    registration point, never the call site.**
  - `r366-rpc-names.test.mjs` turns "read the registration point" into
    something `npm test` does every run: extract every method name the
    TUI sends, check it against `registerAll` + `HttpJsonRpcServer`'s
    switch, and fail with the offending call sites named.
  - **An allowlist makes a gate only as trustworthy as the allowlist.**
    The ten backend-missing names carry a reason each, and the mutation
    battery deliberately deletes one and blanks another's reason to
    prove the list is not a blanket suppressor. One mutation breaks the
    extraction regex outright — if the main assertion were passing
    because it matched nothing, that must go red.
  - **`asRows()`'s envelope key list was missing two keys**, so
    `panelCwdPick` (`listProjects` -> `{projects:[…]}`) and
    `panelWorkflow` (`listWorkflows` -> `{workflows:[…]}`) rendered a
    **successful, silent, empty** panel. A picker that lists nothing is
    indistinguishable from one with nothing to list. The gate now pins
    `asRows` against what the daemon actually returns.
  - `phase-6-t6-17.test.mjs` had a test titled "`/model <name>` ->
    `model/set` + `/workflow` -> `workflow/run`" — pinning two
    nonexistent names as the contract. A source-pin that freezes a bug
    is worse than no test at all.

## See also

- `docs/R719-session-anchor.md`
- `docs/R720-systematic-repair.md`
- `docs/R741-R742-R743-bug-fixes.md`
- `docs/R748-scroll-latch-and-l4-self-consumption.md`
- `docs/R749-stale-running-after-daemon-restart.md`
- `docs/R363-tui-cancel-interrupt.md`
- `docs/R364-cwd-rpc-name.md`
- `docs/R365-panel-registry-truth.md`
- `docs/R366-rpc-name-contract.md`
- `D:\tmp\agent-experience-benchmark\agent-experience-gap-analysis-2026-10-21.md`
  (TUI agent-interaction benchmark vs OpenCode / Claude Code / Aider /
  Gemini; 12-dimension gap analysis + roadmap)
- `C:\Users\maijun\.minimax\agents\mavis\memory\MEMORY.md`
  (Mavis's cross-project agent memory)
- `~/.aethercode/agent-memory/default/MEMORY.md` (per-agent
  project memory that AetherCode itself maintains via
  the user-level memory subsystem)

- **R750d** (error-outcome taxonomy + `TaskScheduler.awaitIdle` barrier):
  two independent fixes. (1) `StreamEvent.isErrorOutcome()` is now the
  ONLY error classifier; `ClaudeStreamJsonEmitter`'s `OK_KINDS`
  allowlist is deleted and `AetherCodeMethods.eventToMap(RunEnd)` emits
  `isError:true` + `error`. An allowlist fails closed toward "error", so
  every future stopReason looked like a failure until someone remembered
  to update it. Note `cancelled` is a **deterministic hard stop but NOT
  an error** — hard-stop answers "may nothing re-dispatch this?", error
  answers "did this fail?"; merging them turns a user pressing Esc into an
  alert. (2) `TaskScheduler.awaitIdle` was never a barrier: it polled
  `queue` / `running` / `activeCount` one at a time, and a task moves
  through four structures, so any interleaving with a worker could see
  them all empty while a body had not run. Fixed with a single
  `AtomicInteger outstanding` incremented in `schedule()` before any
  collection becomes visible and decremented exactly once per accepted
  task. Guarded by `TaskSchedulerAwaitIdleR750Test` (4 cases).
- **Barriers must read ONE field, not a conjunction (Lesson 1120).**
  `isEmpty()` is atomic; "read four fields and AND them" is not
  observeable-consistent. Adding `pendingById.isEmpty()` to the predicate
  closed two windows and left a third (`pendingById.remove` ->
  `running.add`) — the test still failed 3 runs in 6. Adding a field moves
  the window; it does not close it.
- **Fixing a barrier can turn it into a hang (Lesson 1122).** With three
  decrement sites (cancel / worker-dequeue / runItem-finally), a
  cancelled item that is STILL in the queue gets decremented twice
  unless `cancel()` guards on `pendingById.remove(id) != null` and the
  worker guards on `wasPending`. Symptom flips from "returns too early" to
  "times out forever", and it breaks previously-green cancel tests. Every
  accepted task must be decremented exactly once.
- **Two green variants mean you are testing the wrong thing (Lesson 1119).**
  The first `awaitIdle` fix looked obviously right and its mutation run
  printed `FIXED 5/0` and `REVERTED-BUG 5/0`. If "still green after
  mutation" had been read as "the fix works", an unverified patch would
  have shipped. Complement of Lesson 1117 ("mutation didn't go red"):
  this one is "it went green either way".
- **A test you just wrote will lie to you too (Lesson 1123).** The first
  draft of the R750d watcher failed against CORRECT code because it
  cross-checked `registry.list()`; COMPLETED reaches the registry via the
  bridge listener slightly after `activeCount` drops, so it was measuring
  bridge latency, not scheduler accounting. Validate a new gate in both
  directions — red before the fix, green after.

- **R367** (grant RPC reachability + a second-transport fix): `PermissionMethods`
  and `GrantMethods` were complete, unit-tested, had their Maven deps
  declared in both poms, and **`DaemonRunner` never called either
  `registerAll`**. The TUI's `/consents` panel rendered for months while
  every RPC it called returned `-32601`. Third same-shape defect after
  R720 `memory/*` (Lesson 1022) and R366 `model/set`. Full write-up:
  `docs/R367-grant-rpc-reachability.md`. Load-bearing lessons:
  - **A reachability gate must ask WHO CALLS `registerAll`, not just who
    declares the name.** `r366-rpc-names.test.mjs` asked "is
    `permission/list` in `PermissionMethods.java`?" — yes, green. It never
    asked whether the daemon wired the class. That model gives a free pass
    to every "implemented but never connected" feature. Ask BOTH: which
    class registers it, and which file calls that class's `registerAll`.
  - **A method class reachable only through one transport is a
    one-transport feature.** `GrantMethods` had exactly ONE public member,
    `registerAll` — so `HttpJsonRpcServer`'s hand-rolled switch could not
    route `grants/*` even in principle. Fixed with four passthroughs.
    Adding to the dispatcher does nothing for the HTTP switch; do both.
  - **`routePermission`/`routeGrant` in `HttpJsonRpcServer` THROW when
    unwired; `routeMemory` RETURNS `{ok:false}`.** That asymmetry is
    deliberate. A `{ok:false}` envelope for `permission/list` is a
    LIST-SHAPED lie: `asRows()` sees an object with no array key, returns
    `[]`, and `/consents` renders "0 stored grants" with no error.
  - **`grants/list` returns `{grants:[...]}` (via `GrantHandlers` in
    `aethercode-tasks`); `permission/list` returns a bare array.** Two
    aliases for one feature, two different shapes. `line.ts`'s `asRows()`
    envelope list is now pinned against BOTH sources, not just
    `AetherCodeMethods`.
  - **Wiring an endpoint can make the lie BIGGER (Lesson 1132).** Before
    R367 `/consents` showed an honest "endpoint missing" banner. After
    the daemon was fixed, `asRows` (never called before, therefore
    broken all along) rendered a confident empty list. Re-audit every
    assumption on the SUCCESS path whenever an endpoint flips from
    unavailable to available.
  - **The `javaCode()` comment stripper in the gate had the R364 bug
    again, in Java.** `DaemonRunner.java` contains
    `// ... (the stdio daemon's` — an apostrophe read as a char-literal
    opener swallowed **2.4 KB of real code**, including the
    `http.setPermissionMethods(...)` line the gate reads. R364's TS
    stripper ate 916 lines of `line.ts` for the same reason (a `/*`
    inside a string literal). Same mechanism, different language,
    different file: **literal and comment delimiters leaking across
    states.** Found by a BYPASS mutation that deliberately disabled the
    stripper and got a red it should not have got.
  - **`EXTRA_METHOD_CLASSES` is an allowlist and had to be tested like
    one (Lesson 1120).** `declaredButUnwired` is built BY iterating it —
    deleting a class from the list means that class is no longer checked,
    and the gate stays green. Both deletion mutations passed until
    `the extra-method-class list is itself complete` was added.
  - **`src.contains(".resolve(\".aethercode\")")` was a DEAD GATE.** The
    first R367 mutation (drop that `.resolve` from the root assignment)
    left it GREEN: the same string occurs twice more in `DaemonRunner`
    for unrelated paths. Same trap as `listProjects` matching
    `listProjectsDISABLED`. Substring gates must be scoped to the
    construct they claim to check; the fix is a structural two-hop
    extraction, not a longer substring.
  - **Mutation output must name the failing assertion, not count.**
    `gate fail=1` sent me theorising about the wrong test for three
    rounds; adding "print the failing test name + assertion message"
    found the apostrophe bug in one run (Lesson 1134).
  - `PermissionGrantWiringR367Test` (11 cases) uses `@TempDir`
    everywhere — the first draft used `System.getProperty("user.home")`
    and would have written to the developer's real grant audit log —
    and a comment-stripping source pin, because a plain
    `contains("permRpcs.registerAll(...)")` is satisfied by a
    commented-out line.
  - It also pins `-32604` (not-found) on both revoke paths.
    `GrantHandlers.revoke` builds `{ok:true,id}` unconditionally and
    only reports failure because `JsonRpcProtocolException` is a
    `RuntimeException` propagating through a `Consumer<Map>`.

- **Pre-existing flaky Java test (verified 2026-10-22):**
  `WorkflowExecutorR375Test.parallelism_three_fansOut_andAggregates`
  fails under full-reactor load and passes when run alone
  (`-Dtest=WorkflowExecutorR375Test` → 7/7 green). It is a parallel
  fan-out timing assertion in `aethercode-core`; do not attribute it to
  unrelated changes.

- **Pre-existing HANG, verified by mutation (2026-10-22):**
  `aethercode-cli` `MainCliTest` never completes — it stalls the
  reactor at module 24/24 indefinitely (observed 13 min and 480 s).
  `call_acceptsPrintWithPrompt` deliberately spawns a thread that
  "will fail or hang on a fake endpoint" and only bounds it with
  `t.join(2_000)` on a **daemon** thread, so a non-daemon thread
  somewhere in the booted engine keeps the forked JVM alive.
  **Proven unrelated to R367:** with both `permRpcs.registerAll` and
  `grantRpcs.registerAll` commented out in `DaemonRunner`, the test
  still hangs. Note `Main.java:340` DOES route through
  `DaemonRunner.run()`, so "it's not on my code path" was a wrong
  assumption — the mutation is what settles it. Every other
  `aethercode-cli` test class reports green:
  `DaemonRunnerTest` 10/10, `DaemonRunnerR361V2Test` 4/4,
  `DaemonRunnerR148Test` 5/5, `DaemonRunnerPaperCompatE2ETest` 4/4,
  `DaemonProviderCascadeR343Test` 8/8,
  `MainBuildEnginePaperCompatToolsTest` 3/3.
  To run the CLI module's tests, exclude `MainCliTest`.

- **`mvn -o -pl aethercode-cli test` alone FAILS to compile even when the
  change is correct.** Without `-am`, `aethercode-cli` resolves
  `aethercode-protocol` from the local repo, so a method added this
  session "does not exist" — including `setMemoryMethods`, which has
  shipped since R720. Use `-pl aethercode-protocol,aethercode-cli -am`.
  `mvn install` is also unavailable here: `D:\cache\mvn_repo\...jar` is
  locked by the running daemon.

- **R368** (R362 gate audit — the same defect shape a fourth and fifth
  time): auditing `r362-panel-intents.test.mjs` while writing its
  missing doc found two holes in a gate I wrote. Docs:
  `docs/R362-panel-intents-and-prompt-queue.md`.
  - **`INLINE_OK` was an unchecked regex allowlist.** Sixteen sentinel
    families were excused from the registry requirement and never
    checked against a renderer. Proven by mutation: disabling the
    `__HISTORY__` handler in `tui.tsx` left all 22 assertions GREEN.
    Fixed by making the families a real array (single owner,
    iterable) plus two assertions — every exempt sentinel must be
    claimed by a renderer, and no family may match nothing.
  - **`emittedSentinels()` missed every PARAMETERISED sentinel.** Its
    two regexes both required a closing quote right after `__X__`, so
    `local: "__BUDGET__:0"` was invisible to the whole file. Measured
    before/after: emitted 35 → **44**, INLINE_OK matches 20 → **29**,
    unused families 3 → **0**. The nine invisible ones
    (`__BUDGET__`, `__LAYOUT__`, `__SNIPPET_SAVE__`, `__BOOKMARK__`,
    `__MCP_LOGIN__`, `__MCP_RECONNECT__`, `__BANK_RECALL__`,
    `__THEME__`, `__MEMORY_PANEL__`) are all user-typeable.
  - **Lesson 1120, fourth occurrence, and the general form: a gate that
    models a NARROWER world than the code produces goes green on
    everything in the gap.** An allowlist, a regex, and a capture
    pattern are three shapes of the same mistake.
  - **A source pin cannot see a dead branch.** `claimedBy` first used
    `src.includes(sentinel)`; disabling a handler with
    `false && slash.local === "__X__"` left the literal in the text and
    the gate green. No text-based gate can catch that — it is a
    structural limit. The failure worth pinning is **the token
    disappearing**, which is the one that actually ships.
  - **R362 never had a mutation battery, which is why the hole lived.**
    `r362-mutate.mjs` added: 4 cases, all caught.
  - **Measure thresholds, never guess them.** I wrote a floor of
    `relevant.length >= 25` when the real value was 29 and it went red
    for a reason I had not anticipated (Set vs Array). Same lesson as
    R750c's `WINDOW=4000`.

- **Pre-existing load-sensitive flake (verified 2026-10-23):**
  `aethercode-tui` `rpc-t6-client.test.mjs` `T-6-01: per-request timeout
  rejects with RpcCallError` fails under a loaded full-suite run
  ("timeout took too long: 229ms") and passes 9/9 alone. It is a wall
  clock assertion in a file that `git diff HEAD` shows untouched.
  Same family as `WorkflowExecutorR375Test` above. Baseline is **47**
  failures in 14 files; a 48th is this flake, not a regression.

- **R369** (honest refusals for methods the daemon lacks): `/help`
  advertised five commands that all returned -32601 — `/stop`,
  `/pause`, `/continue`, `/rewind`, `/tokens` — plus
  `/agent-pick-set-default` and `/effort <level>`. Full write-up:
  `docs/R369-honest-commands.md`.
  - **An allowlist inside a gate is not documentation, it is a product
    requirement.** `BACKEND_MISSING` lived only in
    `r366-rpc-names.test.mjs`, so when the UI needed the same knowledge
    it had nowhere to read it from. It now lives in
    `src/rpcCapabilities.ts`; the gate compiles and imports it, so
    there is one copy.
  - **The refusal lives at the dispatcher, not in the five `case`
    bodies.** `handleSlash` consults the table and rewrites the result
    to `{local: "<sentence>"}`; `routeSlash` is the unrouted inner
    function. A command added next month that names a missing method
    is then honest for free — the R364/R366 shape was one call site at
    a time.
  - **Not a silent skip.** The command stays advertised and still runs;
    it answers in a sentence instead of an error code. Hiding it would
    lose discovery; firing the request spends a round trip to learn
    something the table already knows.
  - **Every reason in that table is shown verbatim, so each must stand
    alone.** `task/pause` used to say "same as task/kill"; the user
    saw `task/pause is not available on this daemon — same as task/kill.`
    The gate now requires each reason to be > 25 chars.
  - **The line-mode `/agent-pick` and `/effort-pick` panels call
    `probe()` directly and bypassed `handleSlash`**, so they emitted a
    raw error while the Ink side already refused in words. Two
    renderers at two honesty levels is itself the defect.
  - **`for...of matchAll(...)` is structurally blind to its own
    failure to match** (the R368 hole for the fifth time): if the regex
    drifts the body never runs and nothing fires. Each extraction gets
    its own counted floor.
  - A mutation that only **disables** a guard (`n >= 7` → `n >= 0`)
    survives and should — it breaks nothing, so every other assertion
    still holds. The floor exists for extraction failure, not for a
    disabled check. Point the mutation at the regex instead.
  - `phase-6-t6-17.test.mjs` and `t457-e2e-smoke.test.mjs` had three
    assertions pinning the BROKEN behaviour
    (`assert.equal(r.rpcMethod, "task/resume")`). Both now assert the
    refusal AND use `routeSlash` to pin the mapping exactly — stronger
    than before, not weaker.

- **`aethercode-tui/src/_*.ts` test shims were TRACKED in git.**
  `_t6_17_helpers.ts`, `_t7_06_mock.ts`, `_t7_12_mock.ts` are one-line
  `export { X } from "./y.js"` files that test suites write into `src/`
  at run time; nothing in `src/` imports them. `aethercode-tui/.gitignore`
  already had `src/**/_*.ts`, but **gitignore does not apply to tracked
  files**, so every `npm test` dirtied the working tree. Untracked with
  `git rm --cached` (files left on disk). If you see `src/_*.ts` show up
  in `git status`, it has been re-added.

- **R750e** (TaskRegistry.updateStatus lost update + a lesson about "improvements"):
  `updateStatus` was `get()` then `put()` — a non-atomic read-modify-write.
  Two threads transitioning the SAME task both read the same `prev` and the
  second `put` won, resurrecting an older status. Found by a probe while
  diagnosing the `awaitIdle` barrier: 4-11 transitions lost per 3000
  sequential rounds, leaving tasks stuck at PENDING after the scheduler had
  already run them. Fixed by routing the whole read-decide-write through
  `ConcurrentHashMap.compute`, with `notify()` deliberately OUTSIDE the
  compute block (never hold a bin lock across arbitrary listener code).
  **The first version of the fix broke three existing suites** by gating
  `notify` on "status actually changed" and returning the wrong `Task`:
  `TaskRegistryTest.listener_firesOnEveryChange` (listener fires on EVERY
  call, including one ignored because the task is already terminal),
  `PersistentTaskRegistry` (appends one log line per CALL, so a suppressed
  notify silently dropped persistence records), and
  `restore_terminalStateIsSticky`. **An "improvement" that breaks three
  documented contracts is not an improvement** — read the existing tests for
  the contract before assuming a fix is behaviour-preserving.

- **A gate that cannot go red has not been tested — including when YOU wrote
  it (Lesson 1125).** `TaskSchedulerAwaitIdleR750Test`'s concurrency cases
  pass under the reverted (buggy) predicate; the original
  `awaitIdle` window is a few instructions wide (`pendingById.put` and
  `queue.put` are adjacent) and a test cannot reliably land inside it. Same
  for the registry concurrency case: a `CyclicBarrier` releases threads
  together but does NOT force a get/put interleaving. Both classes now say
  so in their javadoc instead of implying they gate the fix. What the
  registry class DOES gate (verified: reverting the null-guards turns it
  red) is the null-argument contract. When a mutation cannot turn your test
  red, say so in the test — a test named as a gate that is not one is worse
  than no test.

- **R373** (the `/workflow` Ink panel + the two lies the contract was
  hiding): the registry row `workflow-picker` sat at `ink: 'unavailable'`
  for three rounds while line mode had had a real frame since R102. R373
  mounted the Ink half — and in doing so found that the DTO's `name` was
  NOT the addressable id (`runWorkflow` resolves a FILE), and that an
  empty workflow list could not say WHY it was empty. The daemon now
  publishes an addressable `id` (the file's name) and `skipped` (the
  files it could not read); `WorkflowPaths.workflowFile` resolves
  `.yaml` AND `.yml` (it only ever did the former, so a `.yml` workflow
  was listed but could not be started, written, or deleted). See
  "Watch out for (R373 additions)" and `docs/R373-workflow-picker.md`.

- **R374** (the `/update` panel, three honest verbs, no dead button): the
  blocker vocabulary was wrong for three rounds — `not-wired` means "the
  backend works, go write the UI", `backend-missing` means "there is no
  backend, do NOT write the UI". The daemon had NO update RPC at all, so
  the honest deliverable was a panel that says so, with no install button
  and no `UpdateAvailable` / `UpdateConfirm` / `UpdateProgress` mounted.
  The gap statement is derived from a real `-32601` probe, so the panel
  self-upgrades when the daemon gains the method. See
  "Watch out for (R374 additions)" and `docs/R374-update-panel.md`.

- **R375** (the run-control surface: three verbs that actually work): the
  status bar's Continue/Pause/Stop buttons and the `/pause` `/stop`
  `/continue` commands all called `task/resume|task/pause|task/kill` —
  methods that exist only on `TaskMethods`, a proxy to a SUPERVISOR
  process production code never constructs (`task/pause` is not even in
  its list). The rejection was swallowed, so the buttons did nothing.
  They now call `cancel {runId}` and `setContinuationStopped {stopped}`
  — the two methods the daemon really has. R375 also found a DEAD UI
  nobody was looking for: `validActions("running")` has no `continue` and
  the status mapping could never return `"paused"`, so Continue was
  permanently greyed out. See "Watch out for (R375 additions)" and
  `docs/R375-run-control.md`.

- **Reverting the predicate is not the only mutation; pick the mutation your
  fix actually introduced.** Each round's gate must be checked against the
  specific change under test, and a fix that is *only* reachable through a
  specific interleaving should say that plainly.

- **Pre-existing load-sensitive flakes in `aethercode-tasks`** (not caused by
  R750d, verified by stashing the changes and re-running under identical CPU
  load): `AsyncSubAgentMiddlewareTest.start_spawnsChild` and
  `TaskHeartbeatTest.runningTaskIds_reflectsCurrentState` both time out when
  the box is saturated, and pass 8/8 without load. Do not chase these when
  validating an unrelated change. Also pre-existing and unrelated:
  `MainCliTest` blocks indefinitely (300s+, no `Tests run` line) because it
  enters the REPL; the CLI module must be run with `-Dtest=!MainCliTest`.

- **A `mvn package` that reports BUILD SUCCESS can still ship a stale class
  (re-confirmed on R750d).** The R750d null-guards were in the source and in
  `aethercode-tasks/target/classes` but MISSING from the packaged jar —
  incremental compilation had not recompiled `TaskRegistry` because only the
  lambda body had changed. `javap -p -c` on the module's classes showed the
  guards, the jar did not contain the strings, and `mvn clean package` fixed
  it. **Always grep the string constant pool of the FINAL artifact**, not the
  module's `target/classes`. Related to Lesson 1117: a green build is not
  evidence the change is in the artifact.

## Watch out for (R370 additions)

- **A path is not a string.** src/cwdMatch.ts owns `sameCwd` /
  `partitionByCwd` / `cwdBasename`; the session picker and every cwd
  comparison on the /threads and /sessions` paths read it. Raw `===`
  on a cwd is wrong four ways (case folding on Windows, a trailing
  separator, separator style, and the row with no `cwd` key at all), and
  each one empties the list it is filtering. `listSessions` OMITS `cwd`
  for sessions it cannot attribute (`AetherCodeMethods.java:5592`), so
  "unknown" must be its own state, not folded into "different" — the
  picker renders `cwd unrecorded` for it, distinct from `cwd≠`. Note
  that stripping the trailing separator off `C:\` yields `C:`, which
  Windows reads as *the current directory on drive C*; the canonicaliser
  refuses to shorten a bare drive root.
- **A param key must be read off the handler, never remembered.** R370 is
  the third instance of one mistake: `line.ts` sent `loadSession { id }`
  while `AetherCodeMethods.loadSession` reads
  `stringOrThrow(p, "sessionId")`, so every cmd.exe thread switch died
  on `-32602` AFTER printing the table it invited the user to pick from.
  Ink sent `{ sessionId }` all along, which is why only the non-TTY path
  was broken. R364 was `setCwd` (a Tauri IPC name used as a JSON-RPC
  method), R366 was `workflow/list` (a `SupervisorRpcServer` method).
  `r370-session-picker.test.mjs` now DERIVES the key out of the Java
  source instead of restating it.
- **Scope every source extraction to the block you mean.** The first R370
  gate scanned the whole file and took the first `request("loadSession"…)`
  match — which is `viewPrimary`'s at `tui.tsx:2398`, 600 lines before
  the picker — so reverting the PICKER to `{ id }` went green. Same
  failure, sixth occurrence (R362's regex, R368's `matchAll`, R1114's
  unreachable branch): an extraction that silently resolves to a different
  instance of what it is looking for. Every bounded read uses brace
  matching or `matchAll` with an explicit counted floor. The threads
  fetch dispatches `setThreads` TWICE (`[]` on the error path, the real
  rows on success); a bare `.exec` reads the error one.
- **Do not locate things by a guessed character window.** The first R370
  gate draft used `[\s\S]{0,400}?`. Two of the three assertions using
  it were wrong for reasons unrelated to the code under test. A guessed
  threshold fails by going GREEN. Lesson 1138, applied to a gate instead of
  a threshold — use `block()` (brace matching) in the R370 gate.
- **A gate mutation that edits the gate alone must not be expected to go
  red.** "Weaken this assertion, then require the weakened assertion to
  complain" is a category error, and it manufactures phantom holes. The
  R370 battery's `GATE:` cases pair the gate edit with a REAL product
  defect and pass when ANOTHER assertion still catches it. One such case
  was deleted rather than fixed: the renderers' params-key assertion is
  the only thing that asks "do WE send the daemon's key", while the Java
  cross-check asks "what does the daemon want" — demanding redundancy
  there is demanding a second copy of the same question.
- **A panel claim can be false about the CODE and true about the FEATURE.**
  `adoptSession` clears `turns` on a session switch because this
  renderer has NO messages→`Turn` converter (`getTranscript` is
  registered on `HttpJsonRpcServer:1018` but nothing consumes it).
  Keeping the old turns would show session A's history while the model
  answers in session B. The switch toast says so explicitly:
  "history is not replayed here". Hydration is tracked as its own round in
  `docs/R370-cwd-session-picker.md`.
- **Moving a helper out of a gate invalidates that gate's mutations.**
  `javaCode` moved from `r366-rpc-names.test.mjs` to
  `scripts/test/java-strip.mjs` in R370 so the new gate could reuse it
  instead of keeping a second untested copy. The two r366 `javaCode`
  BYPASS mutations went NO-OP on the day it moved — the same lesson as
  `BACKEND_MISSING` moving to `rpcCapabilities.ts`, second occurrence.
  The harness's no-op detector is what caught it; keep reporting NO-OP
  separately from PASS.
- **A blanket invariant about panels is false.** "Every mapped panel must
  have a fetch branch" failed on `todo-board`, which is correctly fed by
  `todo_update` notifications off the event stream rather than by an RPC.
  Scope such claims to the panel under test.

## Watch out for (R371 additions)

- **A method class with a `registerAll` hook is not wired until
  PRODUCTION CODE CALLS IT.** `CompactMethods` has been dead since
  T-193: `CrossCuttingMethodsT500Test` asserts all four `compact/*`
  names are registered — by calling `new CompactMethods()` itself on
  a dispatcher it built. The assertion is green and structurally
  incapable of failing. So `compact/status` / `run` / `reset` /
  `history` answered `-32601` on every daemon, the TUI's own typed
  compact client had never worked (retired in R488 — it had zero
  importers), and `/context` had nothing to read.
  R371 wires it in `DaemonRunner.runInternal` + `runHttp` and adds
  four `HttpJsonRpcServer` case arms. **Lesson 1156: the check must
  ask "does a production path call X", not "does X exist".** Same
  family as R1121's substring anchor.
- **A method-overload chain makes `indexOf` a trap.** `runHttp`
  has THREE overloads and two are one-line delegates; the real one is
  25 000 characters. `javaMethod(src, "static int runHttp(")`
  returned the 72-char delegate, so the R371 gate reported a defect
  that did not exist — twice. `java-strip.mjs`'s `javaMethod`
  takes an `occurrence` for this. **Lesson 1157: "the extraction
  succeeded" and "it read the right thing" are different claims.**
- **A source pin cannot see a dead branch.** `if (false) { throw … }`
  keeps the token and passes a `/throw/` assertion while the unwired
  daemon answers a value the TUI reads as real. `routeCompact`'s
  gate is POSITIONAL: the `cm == null` guard must still exist and
  the throw must be within reach behind it.
- **Coercing `null` to `0` fabricates a measurement.**
  `ContextInfo.inputTokens` became `number | null`; the meter
  renders `— (no usage reported yet)`. Before the first usage event
  there is no reading, and `0%` against a fallback window looks
  measured. Same rule on the poll: an `ok:true` answer carrying
  `contextWindow: 0` is rejected, not divided by.
- **An assertion naming one command records an EVENT, not a RULE.**
  Three pre-existing gates turned red when `/context` stopped being a
  placeholder. r365's `!cmds.includes("/context")` is now written
  against `blocker === "no-command"` plus a POSITIVE check that
  every advertised row answers. r362's `total < PANEL_INTENTS.length`
  asserted "today's table happens to hide a row", not that the filter
  works — replaced by a synthetic row plus a control. **Lesson 1158.**
- **A mutation aimed at a shape that no longer exists is DELETED, not
  retargeted.** r365-mutate's "re-advertise /context" became
  unexpressible when `/context` was fixed. Pointing it at a
  `not-wired` row survived — hiding a genuinely-unavailable row from
  `/help` is CORRECT, so the retarget silently swapped the rule.
  The four no-ops the harness caught were all real measurement holes.
- **Seven of R371's fixes were to the TEST, not the product.** A gate
  that has just been shown to fail on correct code needs its own
  scrutiny; run its mutation battery before trusting the new version.

## Watch out for (R372 additions)

- **A 「诚实但残缺」的降级会让缺口不可见。** R370 的 `/sessions`
  做完后选会话能真的继续,但滚动区是空的,toast 写着
  `history is not replayed here`。那句话是诚实的 —— 所以它不触发
  任何失败,但它是**症状**不是结论:renderer 里没有
  messages→turns 转换器,而 daemon 一直有数据(`getTranscript`
  早就注册了,只是没人读)。R372 补上后这句话才变成真的。
  **Lesson 1162.** 推论:降级文案要带「待办」信号 ——
  「history is not replayed here」读起来像产品特性,
  「history could not be read」读起来像欠债。
- **`src/transcriptHydrate.ts` 是纯函数,门禁测行为不测源码。**
  21 条断言里大部分是「输入 → 输出」:源码钉看不见「tool_result
  变成了自己的 turn」。**Lesson 1165 — 能跑就跑。**
- **回填的三样东西不许编。** ① 时长 —— 回填的工具调用没有起止,
  `toolStartedAt` 留 undefined,`ToolCard.computeDuration` 本来
  就渲染 `—`;② 没有结果的调用 —— 渲染成
  `(no recorded result — the run was interrupted)`,不是空成功;
  ③ 完整历史 —— 只回放尾部 200 条,**并且报出被丢掉多少**。
- **孤儿 tool_result 有两条规则,第二条才是容易错的。** ① 不产生
  turn;② **不污染前一个调用**。「挂到最后一个 turn」是最自然的
  实现,而它会静默覆盖真实结果。
- **「出现一次」和「每条路径都出现」是两种断言。** 变异删掉**失败
  路径**的 `adoptSession`,门禁全绿,因为成功路径那处还在。
  用 `catchBodies()` 按分支拆。**Lesson 1163.**
- **切换和回填必须是 ONE action。** `adoptSession` 带可选
  `turns`。两个 dispatch(先清后填)会留下一个窗口:滚动区空的,
  头部却已经写着新会话 —— 用户在这个窗口里打字,是在跟一个
  看不见的对话说话。
- **变异用例的目标会随产品演进而腐烂。** R372 改了 reducer 形态和
  toast 文案,r370-mutate 两条变异**目标文本不存在了** → 静默
  no-op。no-op 检出器在这轮抓到 4 个:2 个目标过期、1 个**测 R372
  的行为却跑 R370 的门禁**、1 个是「中和一条断言 + 引入只有另一条
  断言能看见的缺陷」(按构造就是单点故障,证明不了冗余)。
  **Lesson 1164.**

## Watch out for (R373 additions)

- **变异电池会原地改写产品源码,所以绝不能和测试套件并发跑。**
  R373 收尾时后台跑 `npm test`、前台同时跑 9 个电池,全量多出 2 个
  失败(`resp.runId` 那条、INLINE_OK 那条)—— 两条**单跑都是绿的**。
  原因是 `r363-mutate.mjs:41` 正好删掉 `src/tui.tsx` 里
  `const runId = resp.runId ?? …` 那一行,而 r363 的门禁正在读同一个
  文件。**Lesson 1166.** 遇到「多出 N 个失败」,先问「我的验证流程
  是不是自己污染了」—— 判据是那几条**单跑绿不绿**。这次污染是
  「多出失败」,运气好;反过来就是**掩盖**一个真回归。
- **DTO 的字段名不保证它就是可寻址的 id。** `listWorkflows` 回
  `name`(YAML 声明的显示名),`runWorkflow` 按**文件名**解析。文件
  `deploy.yaml` 声明 `name: ship-it` 时,列出来是 "ship-it" 但按
  "ship-it" **启动不了**。R373 让 daemon 公布可寻址的 `id`
  (工作流**文件名**,带扩展名 —— 带扩展名才能让 `foo.yaml` 和
  `foo.yml` 同目录时无歧义)。**Lesson 1167.**
- **同一族文件的「枚举」和「解析」必须认同一批后缀。**
  `WorkflowReader.list` 收 `.yaml` 和 `.yml`,而
  `WorkflowPaths.workflowFile` 只会拼 `.yaml` → `foo.yml` 能被列出
  却**启动/写入/删除全失败**(三个操作共用这一个函数)。
  `workflowFile` 现在按 `.yaml` → `.yml` → 默认 `.yaml` 解析。
  **Lesson 1168.**
- **断言「公布的 id 能解析回文件」要用全列表,不要挑一行。** 我第一版
  挑了 `.yaml` 那一行,全绿;把 `.yml` 放进去才红 —— 一行断言对
  「只有某一行没被修」的缺陷是盲的。
- **一个分支如果只能用某个 OS 的手段触发,它就等于没被测。** 「让文件
  读不出来」的自然做法是**锁文件**,但文件锁在 Linux 上是**建议性**
  的,一个基于锁的 fixture 会在一半平台上自己跳过自己。
  `WorkflowReader.scan(cwd, reader)` 因此注入了 reader,分支到处可测。
  **Lesson 1169.**
- **源码钉要钉「调用」,不是「标识符出现过」。** 断言
  `/workflowEmptyState/` 会被 `import { workflowEmptyState } from …`
  满足 —— 渲染器不再调用该函数,门禁照样全绿。改用
  `/workflowEmptyState\(/`(`name(` 才能区分调用和 import)。
  **Lesson 1170.**
- **提取器的 header 在结构「内部」时,要往回找开口括号。** registry 行
  的 `id:` 在对象字面量**里面**,所以「header 之后的第一个 `{`」读到的是
  **下一行**。用 `enclosingObject()`(回退到最近的 `{`)而不是
  `block()`。
- **R373 的行模式也有同一个寻址 bug。** `panelWorkflow` 原来把
  `nameOf(w)`(显示名)发给 `runWorkflow`;现在发 `idOf(w)`,并保留
  `name` 作为老 daemon 的回退。
- **`runWorkflow` 报的是 "accepted",不是 "finished"。** 它把工作流丢到
  daemon 线程上就返回了,结果走 stream 事件。toast 必须说
  `workflow deploy.yaml accepted (run wf-3)`,说 "started" 就是在
  声称这次调用没有报告过的结果。
## Watch out for (R374 additions)

- **blocker 词汇是「指令」,不是标签。** `not-wired` = 后端能用、
  只是没写 UI(**去写**);`backend-missing` = 后端根本没有这个
  RPC(**别写**,写了就是死按钮)。R374 发现 `update-available` 标了
  三个轮次的 `not-wired`,而 daemon 压根没有任何 update RPC
  (无 `update/check`、无 `update/refreshDeps`、无 `update/install`、
  reactor 里没有 updater 模块)—— 正确分类是 `backend-missing`。
  **blocker 必须从后端重新推导,不能从「缺哪个 UI」倒推。**
- **「别做 UI」本身是一个交付物。** 后端缺失时,诚实的答案是:一个
  说清**什么都没发生**、并指出可行路径的面板,而不是一个带死按钮的
  弹窗。R374 因此**没有**挂 `UpdateAvailable` / `UpdateConfirm` /
  `UpdateProgress` —— 每个都要一个这个 daemon 产不出的事实
  (「有可用更新」/ `latest` 版本 / 下载在途)。
- **按成熟工具的方式拆动词。** Electron `autoUpdater` 拆
  check → download → install(且「已下载的更新会在下次启动时生效」),
  Homebrew 拆 `update`(刷索引)/ `upgrade`(装)/ `outdated`(只报)。
  合成一句话就是 UX bug。R374 落成三个 verb:`/update`(check)、
  `/update install`(install)、`/update-deps`(deps)。
- **「不可用」要靠探测得出,不能写死。** 面板调 `UPDATE_ENDPOINTS[verb]`,
  按 JSON-RPC 错误码 `-32601`(`METHOD_NOT_FOUND`)判断后端缺这个方法。
  硬编码 "unavailable" 的面板在后端落地后**还会继续说谎**。
- **`null` 不是 `0`。** daemon 的 `ping` 从 jar manifest 的
  `Implementation-Version` 读版本,普通 `mvn package` 不写它 ——
  所以「未上报」是**常态**,渲染成 `not reported by the daemon`,
  绝不能是 `0.0.0`。
- **描述文案在面板能纠正你之前就被读到了。** T-430 留下的
  "review an available update" / "confirm a dependency refresh" 两句
  都是谎言(没有可 review 的 update,也没有可 confirm 的刷新)。
  `/help` 的文案是第一手真相,必须和后端能力一致。
- **可达但没登记的动词等于半个功能。** `/update install` 从 T-430
  就存在,但 catalog 只登记了一个形状 → 第三个 verb 一直不可见。
  catalog 的 `args` 字段(`args: "[install]"`)是让可选子动词在
  `/help` 里显形的地方。
- **一个性质只有一条推导时,那条断言可以被悄无声息地废掉。** R374
  变异电池发现:中和掉映射断言后,门禁仍然全绿 —— 因为其它断言
  直接调 `updateHeadline("install", …)`,**不经过映射**。修法是补
  一条**经过映射**的第二推导:
  `updateHeadline(updateVerbForSentinel(s))` 必须逐个不同。
  **推论:GATE 变异只有在缺陷还有第二条独立推导时才有意义。**
- **没有花括号的 `case` arm 不能用花括号配对来提取。** R374 门禁
  的 `block()` 从 `case "__UPDATE_AVAILABLE__":` 往后找 `{`,
  走进了**下一个** arm(读到一个 `sdd.start` case)。用 `caseArm()`:
  切到下一个同缩进的 `case` 为止。
- **断言「引用了某个轮次」会被散文里的旁注满足。** gapNote 正文
  解释「R365 的旧 blocker 是错的」,于是把开头的 `R374:` 删掉,
  `/R\d{3}/` 照样匹配。断言必须钉**开头**:`/^R\d{3}:/`。
- **门禁的 tsc 和项目的 tsc 不是同一个编译器。** 项目
  `tsc --noEmit` 读 `tsconfig.json`(`strict: true`);而
  `r43` / `r77` / `r78` / `r79` / `r94-e` 这几个门禁把文件**直接写在
  命令行上**(`tsc … src/tui.tsx`),此时 **`tsconfig.json` 被完全忽略**,
  走的是编译器默认值(`strictNullChecks: false`)。
  而在非严格模式下,TypeScript **不会**用布尔字面量去收窄联合类型:

      declare const p: { ok: true; raw: number } | { ok: false; err: unknown };
      !p.ok && f(p.err);        // 非严格: TS2339 Property 'err' does not exist
      declare const q: { state: "ok"; raw: number } | { state: "err"; err: unknown };
      q.state === "err" && f(q.err);   // 两种模式都通过

  R374 的 probe 结果原本是 `{ ok: true, raw } | { ok: false, err }` ——
  项目编译绿灯,5 个门禁**根本编译不过**。改用**字符串判别**
  (`state: "ok" | "err"`)后两种模式都过。
  **推论:本仓库新增的 TypeScript 必须同时满足项目和门禁两个编译器。**
  写完 `tsc --noEmit` 不算数,还要跑一次**不带 tsconfig 的**
  `tsc --outDir … --target ES2022 --module ES2022 --moduleResolution bundler
  --jsx react src/<file>.tsx`。

## Watch out for (R375 additions)

- **`task/*` 在这个 daemon 上不存在,而它长得像存在。**
  `TaskMethods`(`aethercode-protocol/.../methods/TaskMethods.java`)真的
  声明了 `task/resume` / `task/kill` 等 12 个方法,但它是**代理到独立
  supervisor 进程**(`SupervisorClient`,自带 TCP loopback socket)的适配器,
  `DaemonRunner` 从不构造它;`task/pause` 连它的列表都没进(只有
  `TaskPauseParams` 这个 DTO)。R375 之前 TUI 的三个按钮 + 三条斜杠命令
  打的就是这些名字,而且**没有 `.catch`**,所以 `-32601` 被吞掉,按钮
  **什么都不做**。**任何"这个方法名在某个类里"的证据都不等于可达** ——
  要看 `DaemonRunner` 有没有接线它。
- **`setContinuationStopped` 的三个默认行为是 TUI 依赖的契约:**
  (1) `sessionId` 空白 → 回落到 `engine.appState().sessionId()`(当前会话);
  (2) **`stopped` 缺失 → 默认 `true`** —— 所以 "continue" 必须**显式**发
  `stopped:false`,什么都不发等于**暂停**;
  (3) `stopped=true` 会**同时取消待触发的倒计时**,所以暂停立刻生效。
  TUI **故意不传 sessionId**:行渲染器的占位符是 `"—"`,daemon 的空白检查
  抓不到它,会老老实实给一个叫 `"—"` 的会话设标志。
- **daemon 在用户下一次提交提示时清掉自己的标志**
  (`AetherCodeMethods.query` → `setContinuationStopped(_targetSid, false)`),
  所以 TUI 的本地镜像**必须在同一个时刻**清掉,否则状态栏会撒谎。
- **死 UI 的成因可能在下游,不在上游。**
  `SessionControl.validActions("running")` = `{pause, stop}`(没有
  `continue`),而 `mapSessionState()` 之前**永远**返回 `"running"` ——
  Continue 按钮是**永久灰的**,而且因为 `/pause` 也打错了方法名,用户根本
  到不了"已暂停"状态。**一个不可达的状态让另一个修复完全无效。**
  门禁要**端到端**跑 `validActions(runControlState(status, paused))`,
  而不是分别断言两个部件。
- **`BACKEND_MISSING` 是"方法清单",不是"按钮健康度清单"。**
  把一个坏按钮登记成"缺方法"等于把缺陷归档成知识。R375 换成一条**结构性
  不变量**:任何能发 RPC 的源文件都**不得再命名**一个 daemon 服务不了的
  方法(`r369` + `r375` 门禁都扫)。注意 `TaskPanel.tsx` /
  `src/rpc/queries.ts` 仍在注释和死代码里提 `task/*` —— 它们没被挂载、
  没被引用、也不在扫描范围内,是已知的后续项。
- **一条"断言这个命令已知是坏的"的断言,锁住的是坏的现状。**
  `phase-6-t6-17` 曾经断言 `/continue` 会拒绝 `task/resume`,理由是"这个
  方法不存在"。**后端其实有能力,只是名字错了/概念错了** —— 正确动作是
  **去把命令接对**,不是把"接不对"写进断言。问的问题是"这个能力到底存在
  吗",不是"这个方法名存在吗"。
- **改名和改断言是同一个动作。** R375 把 `cancelActiveRun` 改名成
  `stopActiveRun`,`r363-cancel` 的 6 条断言当场变红 —— 它们钉的是**名字**
  而不是**契约**。要么改断言去钉契约(本轮钉共享常量 `RUN_STOP_METHOD`,
  方法名本身由 `r375` 门禁钉住),要么别改名。
- **变异用例插注释,门禁看不见,而且**应该**看不见。**
  "DaemonRunner 没有接线 TaskMethods" 读的是**去注释后**的源码;插一行
  `// TaskMethods ...` 会让文本变了而门禁纹丝不动 —— 注释不是接线。
  变异必须插**真代码**。差点被当成门禁有洞,其实是门禁对。
- **失败文案不能顺着失败路径长。** "没有可停的 run"复用失败分支就会变成
  "stop failed: no run is in flight" —— 用户读到"出错了",而其实什么都没
  发生。两个渲染器各写文案时这个偏差立刻出现,共享文案模块
  (`runNothingInFlight()`) 是唯一可靠的解法。
- **一个动作只能有一个实现。** R375 之前斜杠命令、状态栏按钮、Esc 键是
  **两套**实现(而且按钮那套指向不存在的方法)。现在 `src/runControl.ts`
  是唯一的词汇表(动词 → 方法 → 参数 → 文案),两个渲染器各自只有**一份**
  `stopActiveRun` / `pauseAutoContinue`,命令表**只负责说方法名**。
  **推论:同一个问题的第二个答案就是下一个漂移的种子** —— 状态映射曾经
  在 `StatusBar.tsx` 有一份私有的副本,现已并回 `runControl.ts`。
- **`/stop <runId>` 的 run id 由宿主补,不由命令表补。** 命令表没有 state,
  所以 `routeSlash("/stop")` 只说方法名;`tui.tsx` / `line.ts` 收到
  `rpcMethod === "cancel"` 时**提前 return**,自己把 active run id 填上,
  再走同一个 `stopActiveRun`。
- **任何"在原地改源码"的工具,都必须能在被杀之后自愈。** 变异电池
  (`scripts/test/rNNN-mutate.mjs`)把产品源码改在原地;它一旦被杀,变异就
  留在树上,下一次 `npm test` 读到一个**故意被改坏的产品** —— 那些失败
  **属于谁都负责**。R375 踩过:`node scripts/test/r375-mutate.mjs 2>&1 |
  Select-Object -First 2` 会**停掉上游进程**,电池死在第一个用例中间,
  `src/runControl.ts` 留下了 `RUN_STOP_METHOD = "task/kill"`,全量测试多出
  3 条**假失败**。
  `git checkout --` 不能兜底(回到 HEAD,吞掉未提交的修复,Lesson 1171)。
  **修法是结构性的**(`scripts/test/mutation-snapshot.mjs`,12 个电池全接上):
  改动前把原始字节写进 snapshot 文件;电池**启动时**先从 snapshot 恢复
  **再读基线**(顺序反了会把变异固化成基线);跑完清掉。用 snapshot 文件
  而不是 `process.on("exit")`,是因为**被直接杀的进程一个 handler 都不跑**。
  **推论:护栏本身要被真实验证** —— 真的启动一个电池、杀掉它、确认树脏了、
  重跑、确认它自愈;以及"树已经脏了 → 跑电池 → 确认它先自愈而不是把脏内容
  当基线"。两件事都做过,才算这个护栏存在。
  **推论:别用 `| Select-Object -First N` 截断电池的输出** —— 那会杀掉它。

## Watch out for (R376 additions)

- **提交前必须 format —— 现在它是门禁,不是习惯。**
  TUI 的格式契约:`aethercode-tui/.prettierrc.json`(printWidth 100、双引号、
  `semi`、`trailingComma: all`、`arrowParens: always`、`endOfLine: lf`、2 空格)。
  命令 `pnpm format:tui`(根)或 `npm run format`(`aethercode-tui/` 内)。
  强制点在 `scripts/test/r376-format.test.mjs`(`npm test` 的一部分):
  逐文件 `prettier.check`,失败时**列出文件名**而不是只报一个计数。
  **推论:一条要靠人记得的规则,等于没有规则。** 判据是"忘了会不会被抓住",
  不是"记得的人有多认真"。
- **prettier 的 API 不会自己读配置文件。** `prettier.check(src, { filepath })`
  用的是 **prettier 的默认值**(80 列、无尾逗号),不是 `.prettierrc.json` ——
  那是 CLI 做的事。门禁第一次跑就因此把 215 个文件全判成不干净。
  正确写法:`prettier.resolveConfig(file)` 再把结果并进 options。
  **推论:门禁用库的时候,配置解析是调用方的责任,不是库的责任。**
- **一次 `prettier --write` 就能让门禁静默失明。**
  格式化 213 个文件后:13 条源码钉失配(全量 45 → 58 失败),
  **45 个变异针脚变成 no-op**(12 个电池全中)。
  no-op 是最危险的一种 —— 电池报告的是 "MUTATION SURVIVED"(用例通过了),
  而它其实**什么都没测**。**"没匹配到"和"通过了"在输出里长得一模一样。**
  **推论:no-op 探测器是必需的,不是可选的。** 脚本要显式区分
  SKIPPED / NO-OP / GREEN 三种状态。
- **源码钉和变异针脚必须钉语义,不能钉排版。**
  判据:**这条钉能不能在一次 `prettier --write` 之后还成立。**
  做法:空白可选(`\s*` / `[\s\S]*?`)、引号是字符类(`["']`)、
  数字写法不挑(`0\.8(?:0)?`)。R376 改完后 12 个电池在**格式化之后**依然
  12/12 全绿 —— 这才是"针脚与排版无关"的证据,而不是"这次碰巧还能用"。
- **`??` 在正则里是"惰性可选",不是"两个问号"。**
  `/x \?\? "y"/` 匹配的是**空串**。R374 的 `daemonVersion` 针脚因此从未命中,
  电池报 ok 而变异从未发生。要写 `\?\?`。
- **改写门禁断言时,只替换条件表达式,不要替换整条 `assert.ok(...)`。**
  整条替换只匹配到条件那一段时,剩下的 `"<消息>",\n);` 会留在原地 →
  **语法错误**。把 `... .test(runBlock)` 换成 `true`,断言结构不动。
- **一条针脚必须能说出"我指的是哪一个"。**
  `panelIntents.ts` 里每行注册表长得都差不多;`ink: 'mounted',\n line:
  'rendered',` 这种针脚会**跨行命中** —— `[\s\S]*?` 虽然惰性,照样会跳过
  本行结尾去后面找下一个匹配。锚到行自己的身份上:
  `/(component: "components\/UpdatePanel\.tsx",[\s\S]*?ink: )"mounted",/`。
- **格式化脚本和门禁的范围必须由同一定义给出。**
  门禁从 `package.json` 读 `format` / `format:check`,断言两边覆盖同一组
  目录。范围被改动而门禁没跟上时门禁会红 —— **一个枚举器**。
- **根级 `format` 脚本目前仍是一次全仓扫描,不是提交前的动作。**
  其余四个包(desktop / memory / compact / themes)还没 prettier-clean,
  跑一次就是 400+ 文件的无关 diff。等它们清理干净,根级脚本再收窄。
  文档:`docs/R376-tui-format.md`。

## Watch out for (R377 additions)

- **一次拒绝必须引用 daemon 自己的标识符,而且门禁要能核对它。**
  `src/rpcCapabilities.ts` 的每条理由都引用 daemon 的类/方法/注册名;
  `scripts/test/r377-capabilities.test.mjs` 把每个被引用的标识符拿到
  daemon 的 Java **代码**里查(用 `javaCode` 剥掉注释 —— 靠一句 Javadoc
  撑着的断言是关于散文的断言,不是关于行为的断言)。
  **推论:不要相信"我查过了,注册表里没有"。注册表里没有你要找的那个
  `词`,它有的是**同义词**(`effort` → `switchVariant`)。**
  **Lesson 1193 —— 一次拒绝是对另一个系统的词汇表的断言,而这种断言无法自证。**
- **拒绝表要守住每一条会调它的路径,不只是斜杠分发器。**
  Ctrl-Z 直接调 `rewind`,于是斜杠命令用**人话**回答、同一个按键甩一个裸的
  `-32601` 出去。门禁钉的是**顺序**:拒绝检查必须在请求之前。
- **报 daemon 解析出来的结果,不要报你请求的值。**
  `Variant.byName` 对不认识的变体名**静默回退**到 bundled default,
  所以 toast/日志必须用 `activeVariant`。
- **一个动作,一份实现。** `variantLine()` 只在 `src/effort.ts`;
  门禁钉住两个渲染器都不得有自己的一份。
- **变异电池有前置条件:门禁在变异之前必须是绿的。**
  新增 `scripts/test/mutation-baseline.mjs`,13 个电池全接上。
  **一个已经红的门禁在任何变异下都还是红的** —— 所以每个用例都报"抓到了",
  而**测的东西是零**。R377 的 15 个用例就是这样"全绿"的。
  **Lesson 1194 —— 先证明门禁是绿的,再问它能不能抓住。**
- **一个变异改在错误的出现位置,是一个伪装成通过的 no-op。**
  `String.replace` 改的是**第一个**出现。R377 踩了三次:`switchProvider`
  也读 `variant`(参数检查扫整份文件 → 收进 handler 方法体,用大括号配对
  提取);`effort.ts` 的**文档注释**里就有 `"xhigh"`(字符串存在性检查 →
  改比**编译后**的 `EFFORT_LEVELS` 与 daemon 的 `Variant.BUILTIN`,后者
  从 Java **推导**出来)。
  **推论:"某个字符串出现在这个文件里"不是对一个值的检查。**
  **Lesson 1195 —— 文件确实变了、报告确实说"抓到了",而被测的那一处
  根本没被碰过。**
- **按 KEY 定位表项,不按文案定位。** `scripts/test/caps-table.mjs`
  (`findEntry`/`readEntries`/`deleteEntry`/`setReason`/`replaceInReason`/
  `insertEntry`) 是 r366/r369/r375 三个电池共用的编辑器,**自己也有自测**
  (`selfTest()`,由 R377 门禁执行)。R377 重写理由文案时,这 3 个电池的
  4 根文案针脚当场变成 no-op —— **文案会被改写,键不会。**
- **提取要收进目标块,不要用猜的字符窗口。**
  `body.indexOf("\n  }")` 这种猜法在本项目**匹配不到**:`AetherCodeMethods`
  的方法收尾大括号缩进**四个**空格。用 `javaMethod(code, signature)`
  做**大括号配对**。
- **别在电池运行时看工作树。** 变异电池**原地改产品源码**,所以在它运行
  期间 `git diff` / `git status` 读到的是**变异中间态**。R377 差点把
  r364 电池的一个变异(r364 那个 `cwd_changed` 处理器的删除)当成真实回归。
  **判据:电池和测试套件不能并发,电池和"看代码"也不能并发。**
  文档:`docs/R377-capability-naming.md`。

## Watch out for (R378 additions)

- **一份真相只能有一份拷贝。** 第二份拷贝**无法被验证**,而且会漂移 ——
  而且漂移得毫无声响:三份都是合法的 TypeScript,碰过它们的门禁全是绿的。
  R378 之前 TUI 有**三份**手写的按键表(帮助浮层 / 欢迎页 / `--help`),
  它们互相矛盾,而且和 handler 矛盾。
  **推论:修法不是"改的时候小心点",是根本没有第二份可以改。**
  新增 `src/keybindings.ts` 是唯一的注册表,三个消费者全部渲染它。
  **Lesson 1197 —— 一份真相的第二份拷贝会漂移,而且漂移得毫无声响。**
- **注册表和 handler 要双向绑定。** `scripts/test/r378-keybindings.test.mjs`
  从 `tui.tsx` 的 app 级 handler 里**重新推导**和弦集合(用大括号配对提取,
  不是猜的字符窗口),然后断言:handler 绑的每一条都在注册表里,注册表写的
  每一条都真的被绑。**判据:注册表和 handler 谁都不是真相,两者的交集才是。**
- **帮助不承诺这个 daemon 做不到的事。** 注册表条目带 `method`(它调用的 RPC),
  "能不能用"**从 R377 的拒绝表推导**(`bindingUnavailable()`),不手写。
  所以 `Ctrl+Z` 那一行会写 "rewind is not available on this daemon"。
- **import 了不等于渲染了。** 门禁除了查"消费者 import 了注册表",还查
  "每个分区都真的被渲染"(`bindingsIn("display")` 被改成 `[]` 必须变红)。
- **位置锚点要挑一个"活着、且有理由活下去"的东西。**
  R363 的门禁拿 `key.ctrl && input === "l"` 那个**死分支**当"下面还有东西"
  的标记;R378 删掉那段死代码(它遮住了 log viewer),门禁当场失明 ——
  而且**没人知道它一直靠在那儿**。
  **Lesson 1198 —— 一段死代码被当成位置锚点,就是一颗定时炸弹。**
  判据:**这个锚点被删掉的时候,会有人觉得可惜吗?** 不会,就换一个。
- **正则没锚定时,"改短"不等于"改坏"。** R378 的电池用
  `/key\.ctr/g` 去废掉 `/key\.ctrl/g` —— 但 `"key.ctr"` 是 `"key.ctrl"` 的
  **前缀**,正则照样匹配,**变异根本没发生**,用例"通过"了。
  **判据:变异之后,被测的行为真的变了吗?没变,就不是变异。**
- **扫描器必须跳注释。** `scripts/test/ts-scan.mjs` 的括号匹配同时跳注释和
  字符串 —— 否则 `InputBox.tsx` 注释里的一个撇号("the user's …")会被当成
  字符串开头,吞掉后面 2 KB 真实代码。**这正是 R366 记录过的 Java 陷阱在 TS 里
  的翻版。**
- **只有单一推导的性质,不写"阉废门禁"用例。** 阉废唯一的推导只能证明
  "它就是唯一的推导",那是废话,不是证据。R378 删掉了 dev-note 那根针脚,
  并写下了原因。
  文档:`docs/R378-help-truth.md`。

## Watch out for (R379 additions)

- **同一份真相在同一文件里的两份拷贝,同样藏得住 bug。**
  `EngineContinuationDispatcher` 里方法名出现两次(常量声明 + 调用点写
  字面量),于是"删掉发送"不等于"删掉名字" —— 门禁查字面量,字面量还在,
  **一个已经不再倒计时的 daemon 依然是绿的**。
  现在字面量**只留一份**(调用点用常量),门禁断言"这个字面量在整个文件里
  **恰好出现 1 次**"且"常量真的被 `notifyCustom` 发出去"。
  **Lesson 1199 —— 一份真相的第二份拷贝会漂移,而且漂移得毫无声响。**
- **没人读的标记是假成功。** `agent/setDefault` 必须把 agent 的正文装进
  **活着的** system prompt(`QueryEngine.defaultAgentBlock`),否则它只是一个
  写了名字的文件。门禁钉**调用**(`engine.setDefaultAgent(`),不是标识符。
- **一句承诺必须由一个 RPC 兑现。** 倒计时那行写着 "esc to cancel",所以
  Esc 真的调 `pauseAutoContinue(true)`(和 `/pause` 同一条
  `setContinuationStopped` 路径)。**装饰性的承诺比不承诺更糟。**
- **前缀匹配不是匹配。** `code.includes("COUNTDOWN_METHOD")` 也匹配
  `COUNTDOWN_METHOD_DISABLED` —— `_` 是词字符,两者之间**没有词边界**。
  一条变异把 case arm 改名,门禁纹丝不动。
  **Lesson 1202 —— 词边界不是可选的。**
- **改到注释里的变异是伪装成失败的 no-op。** "倒计时不再承诺 esc"那条用例
  的针脚 `s.replace("· esc to cancel", "· continuing")` 命中的是 **JSDoc 里
  引用 Claude Code 的那句话**,不是模板字面量 —— 文件变了,行为没变。
  `scripts/test/code-needle.mjs` 的 `mutateInCode()` **要求针脚打在代码上**:
  注释剥离器把注释涂成空格但**保持长度**,所以偏移一一对应;找不到时分别报
  "只在注释里出现过"(打偏)和"压根没出现"(形状变了)。
  **Lesson 1203 —— 文件变了不等于行为变了。**
- **靠自觉的清理步骤迟早会被漏掉;让漏掉不可能发生。**
  `scripts/test/mutation-snapshot.mjs` 的快照文件会让下一次运行**恢复**工作树
  —— 而"上次被杀"和"上次跑完但忘了删快照"**长得一模一样**。R379 的电池是 14 个
  里唯一没调 `snapshot.clear()` 的,于是它的快照把这一轮的门禁收紧和 daemon
  的 Java 改动一起revert掉了(日志里还写着 "recovered 12 file(s)")。
  现在快照在**退出时按内容自证清白**:每个文件都等于记录的原内容 → 树干净 →
  **删掉自己**;任何文件还不一样 → 电池真死在半路 → 留下,并记下**变异后的
  内容**,于是下一次恢复**只还原仍然是那个变异的文件**,被人改过的不碰。
  **Lesson 1204 —— 一个清理步骤如果只有作者记得做,它迟早会被漏。**
- **数量相同不等于名字相同。** 失败数 43 → 43 不代表"没变化":可能是换了一个
  失败顶替了另一个。**逐名 diff**(`Compare-Object` 两份 `✖` 列表)。
  **Lesson 1205 —— 逐名 diff,不要只比计数。**
- **一条契约在空表上会变空洞。** R379 把拒绝表清空之后,r378 那条"帮助要标出
  不可用的键"**变成了空气**(两边都标不出东西)。修法是**重定向到推导本身**,
  不是删掉用例:`bindingUnavailable` 恒为 true → 每个有 method 的键都被标成
  不可用 → 门禁的 "marked === refused" 比对变红。
  **Lesson 1206 —— 表空了,契约要从表上移到推导上。**
- **回归了要先问"是形状变了还是推导坏了"。** R379 改变了拒绝表的形状,于是
  r366 / r369 / r377 三个电池里写死表项的用例必须**重定向**(改成
  `insertEntry(...)`),而不是删掉 —— 删掉等于少测一条性质。
- **面板的键位表只有一份。** `src/componentKeys.ts` 是唯一注册表,面板渲染
  `hintFor(component)`,门禁从 `useInput` 块(大括号配对,不是全文件扫描)里
  **重新推导**键集合,和表**双向**比对:handler 绑的都要写,写的都要绑。
  本轮覆盖 `panelIntents.ts` 宣告的那 10 个面板;实测还有 9 个**可达**组件
  手写键位表(清单见 `docs/R379-gap-closers-and-countdown.md` 第 4.3 节),
  用 `node scripts/test/probe-component-keys.mjs` 可复现。
  文档:`docs/R379-gap-closers-and-countdown.md`。

## Watch out for (R380 additions)

- **"一个清单"可以有好几份,而且每一份都会漂。** R380 实测:命令面有**四份**
  名单(扁平 `string[]` / 结构化目录 / 手写分组表 / 路由器的 `case` 分支),
  **三份已经漂了**:`/demo` 只在目录里(所以补全不出来、面板里没有)、`budget`
  在扁平数组里**出现两次**、路由器能到的 10 个命令目录里没有。
  **Lesson 1207 —— 一份"清单"可以有好几份,而且每一份都会漂。**
- **注释里的"真相来源是 X"是一句需要被验证的断言。** R380 之前 `commands.ts`
  写着"Source of truth for autocomplete is SLASH_COMMANDS_DETAILED"——而
  `completeSlash()` 读的是 `SLASH_COMMANDS`;还写着"Mirrors the entries in
  `SLASH_COMMANDS`"——而 `demo` 缺失、`budget` 重复。**注释在撒谎,而且没人查。**
- **单向校验留下的正是会漂的那一半。** 分组表方向有门禁、反向没有 → 新增命令
  忘了加分组 → **静默**从 `/help` 消失。而且代码注释**自称**"the test makes that
  an explicit decision"——**那个测试不存在**。
  **Lesson 1208 —— 单向校验留下的正是会漂的那一半;注释里的"有测试保证"要验证。**
- **分组表曾经是 `/help` 的唯一分组来源,现在是条目上的 `group` 字段。**
  好处:命令不可能"在目录里却不在 `/help` 里"。代价:**分组必须在目录里连续**
  (否则 `/help` 会打印两个同名标题)——`r380-command-catalog.test.mjs` 钉了这条。
- **一个别名不得遮住它的主命令。** `/token` 是 `/tokens` 的别名;两个都在补全
  列表里,`/tok` 就失去一键补全。规则:**别名指向的主命令也匹配该前缀时,丢掉
  这个别名**(`/q` 的主命令 `exit` 不匹配 → 两个都留)。
  **Lesson 1209 —— 别名不得遮住主命令。**
- **针脚要钉字段,不是钉整条文本。** prettier 会重排条目(长的描述会被折行),
  钉整条文本的针脚就失配 —— 失配的表现是"用例没测到任何东西",不是"用例失败"。
  R380 里 3 个针脚是这样死的(`r374-mutate.mjs` 的 update/update-deps 那几条)。
  **Lesson 1210 —— 针脚钉字段,不钉整条文本。**
- **`aliases?` 不是 "alias + 可选 es"。** 正则的量词挂在**最后一个字符**上:
  `aliases?` = "aliase" + 可选 "s",所以**单数 "alias" 匹配不上**。
  同一个拼写坑了两次(一次在补丁脚本里剥不掉手写的别名提及,一次在门禁的正则里)。
  **Lesson 1211 —— 量词挂在最后一个字符上。**
- **`/help` 的重构必须用"重构前的文件编译一遍再逐字节 diff"来证明没变**,
  而不是"看起来没变"。R380 的做法:把旧 `commands.ts` 拷到临时目录编译,
  和新版本逐行 diff —— 结果 `IDENTICAL`。

## Watch out for (R382 additions)

- **子集构建的绿色会冒充全量构建的绿色。** `mvn install` 从 R747 起就没跑完过
  —— helper 日志里那些"BUILD SUCCESS"全是 `-pl` 子集,而**子集的日志尾巴和全量
  一模一样**。R382 修了 CLI 挂死之后,全量 reactor 第一次跑完:**576.55s**。
  **Lesson 1219 —— 一次没跑完的构建不算构建;"BUILD SUCCESS"必须指明是哪个构建。**
- **`--print` 的 stdin 读法要按输出形态分家。** plain `--print` 的 prompt 走
  argv(文档化的通道),stdin 只在**已经缓冲了字节**时读;**stream-json 必须读到
  EOF**(对端发完 prompt 会继续持有管道,后面还有 `control_response` 帧)。
  两者共用一条"读到 EOF"的路径 → surefire fork 里**永久阻塞**。
  **Lesson 1220 / 1219。**
- **默认构建里不许有"要密钥 + 要网络 + 要 20 分钟"的测试。**
  `BenchmarkReportRealLlmTest` 的守卫是"`MINIMAX_API_KEY` 没设就跳过"——
  **这恰好在最会付钱的机器上不触发**。现在是
  `-Daethercode.evals.realLlm=true` 显式开启。
  ★ **R420d 补：这条规则当时其实有三份**（贵的那个 opt-in 了，两个"只调一次"的
  冒烟测试留在 env 门上）—— **「一次调用很便宜」量的不是真正的成本，真正会红的是
  供应商的限流**（2026-12-06 的 429 让整轮 reactor 挂在 `aethercode-evals` 上）。
  现在**三条测试共用唯一一份门禁**，且门禁要求 **opt-in 属性 且 凭据**。
  **Lesson 1220 —— "密钥存在"不等于"请运行"。**
- **同一个东西的两份浮动范围,一定会漂。** `Cargo.toml` 的 `tauri = "2"` 和
  `package.json` 的 `"@tauri-apps/api": "^2.0.0"` 各漂各的,没人比较 →
  `tauri build` 直接报 "Found version mismatched Tauri packages"。
  修法:**钉死一边(精确版本)+ 加一条比较门禁**。规则是 **major.minor**,
  不是完全相等(`@tauri-apps/api` 压根没有 2.11.5 —— 两边 patch 节奏不同)。
  **Lesson 1221。**
- **工具的契约要从工具的源码读。** `tauri build` 的报错只说"版本不匹配";
  `crates/tauri-bundler/src/bundle/windows/nsis/mod.rs` 说了**规则、缓存目录
  (`%LOCALAPPDATA%\tauri\NSIS`)、两个 SHA1、需要的文件清单**。走 GitHub
  contents API 就能取到(github.com 超时时 api.github.com 仍通,且资源端点会
  302 到 `objects.githubusercontent.com` 这个可达的 CDN)。
  **Lesson 1222 / 1223。**
- **注意工具的哈希算法。** NSIS 工具链用的是 **SHA1**(40 位十六进制),
  不是 SHA-256。我第一次拿 SHA-256 去比,当然对不上 —— **从二进制字符串里抓到的
  十六进制串,长度不对就说明你认错了算法。**
- **打 zip 别用 .NET Framework 的 `ZipFile.CreateFromDirectory`。** 它在 Windows
  上写**反斜杠**的条目名(违反 zip 规范,某些解压工具会解成一个巨型文件名);
  0.2.71 的 zip 用的是正斜杠。用 `C:\Program Files\7-Zip\7z.exe a -tzip`。
  **Lesson 1224 的邻居:产物本身也有规范。**
- **发布 README 里的数字是断言。** 0.2.72 的 README 写 `54.25 MiB` /
  `95.96 MiB`,实测是 `54.26` / `95.95`(手算的舍入错了);目录树和磁盘结构
  也差了两处。**每个数字都要从文件重新推导一遍** —— 目录树用"解析树 → 重建
  路径 → 和磁盘双向比对",大小用"同单位同小数位重新格式化后逐字比较"。
  **Lesson 1224。**
- **0.2.71 的发布包有两个洞,0.2.72 补上了:** `desktop/bundle/{msi,nsis}` 是
  **空目录**(而 README 声称里面有安装包),以及运行期目录
  `.aethercode/sessions/` 被**打进了包里**。`zipLayoutR268b` 那条 vitest 会在
  最新 release 目录上跑,发布目录没装完它是红的 —— **它红得有道理**。

## Watch out for (R383 additions)

- **渲染器不许自己判断一次运行有没有失败。** 判决来自 daemon
  (`run_end` 帧上的 `isError`),kind 来自 daemon(同一帧上的 `stopKind`),
  渲染器只负责**措辞**。要改 TUI 的失败判定,改 `src/stopKind.ts`,
  **不要在渲染器里再写一条规则**。
  **Lesson 1225。**
- **`src/stopKind.ts` 是分类法的唯一一份。** `state.ts` 和 `line.ts` 都从它
  import;`state.ts` 里的 `export { classifyRunEnd, bareKind }` 是 **re-export**,
  不是第二份定义。门禁 `r383-stop-kind.test.mjs` 会扫整个 `src/`,
  任何别的文件里出现 `function classifyRunEnd` / `const ENGINE_ERROR_KINDS`
  就变红。**Lesson 1226。**
- **兜底集合只在"daemon 没有表达判决"时生效**,判据是
  `sig.isError === undefined`,**不是**"没收到 `stopKind`"。
  曾经写成后者 —— 于是"有 kind 但没有判决"(中间层丢字段、版本错配)
  会把失败报成成功。daemon 只在失败时写 `isError`,所以**缺失 ≠ false**。
  **Lesson 1230 的邻居。**
- **提取 Java `switch` 的 case 标签要按整条 arm 取。**
  `case "no_run_end", "consumer_timeout" -> true;` 是**一条 arm 两个标签**;
  只取第一个会让"引擎集合"少一半,而**比较照常进行**。
  `r383-stop-kind.test.mjs` 的提取用 `/case\s+((?:"[^"]+"\s*,?\s*)+)->/g`。
  **Lesson 1229。**
- **循环检测器的 kind 不是 stop reason。**
  `same_fingerprint` / `same_error` / `long_output` / `user_interrupt` /
  `empty_tool_input` 是 `ProgressLoopDetector.lastLoopKind()` 的值,
  **待在装饰里**(`loop_detected: <tier> (…)`)。任何按这些字符串建的
  标签表 / 失败表,列的都是**永远不会发生的东西**。
  判据:**这个字符串是引擎在 `RunEnd` 里发的,还是检测器报的?**
  **Lesson 1231。**
- **存在性断言会被一个"键在、值被丢掉"的写法骗过。** R383 的变异
  "reducer stops passing the daemon's verdict"(把 `isError: action.isError`
  改成 `isError: undefined`)在门禁里**存活了一轮** —— 当时的断言只查
  `/isError\s*:/`。现在查的是**值**:`/isError\s*:\s*action\.isError/`。
  **Lesson 1230 / 1217。**
- **`StatusBar` 现在只有一张标签表**(`KIND_LABEL`,按显示种类查)。
  往里加"按 stopReason 查"的第二张表之前先问:
  **这个 kind 引擎真的发吗?**(见上面那条检测器 kind 的坑。)
  门禁会数 `const *LABEL*: Record<` 的个数,多一张就红。
  **Lesson 1228。**
- **出包时 `providers.yaml` 有两份,别拷错。**
  - `aethercode/aethercode-models/src/main/resources/providers.yaml`(5,133 B)
    —— **models 注册表**用的那份;
  - `aethercode/aethercode-core/src/main/resources/providers.yaml.sample`(9,844 B)
    —— 构建时被改名成 **jar 根目录的 `providers.yaml`**,是**运维真正要的那份**
    (daemon 首次启动会把它拷到 `<installDir>/providers.yaml`)。
  发布包里的 `providers.yaml` 和 `desktop/providers.yaml` 都是**第二份**。
  拷错会被 README 校验的**大小表**当场抓到 —— 这就是那张表存在的理由。
- **`7z a` 存的是"相对当前目录"的路径。** 在仓库根目录打
  `7z a release/aethercode-0.2.73.zip release/aethercode-0.2.73` 会多出一层
  `release/`,顶层目录就不对了(zip 校验 6 项红)。**先 `cd release/` 再打。**
  另:`.NET Framework` 的 `ZipFile.CreateFromDirectory` 在 Windows 上写**反斜杠**
  条目名(违反 zip 规范),必须用 `C:\Program Files\7-Zip\7z.exe a -tzip`。
- **"构建成功"不等于"补丁在包里"。** 0.2.73 出包时,把 jar 从 **zip 里取出来**
  再打开、grep 它的常量池(`stopKind` / `isError` / `bareKind`),
  确认 R383 的改动真的在用户拿到手的东西里。
  见 `D:\tmp\r383-scratch\verify-zip-artifacts-r383.mjs`(一次性脚本)。
  **Lesson 1224 的邻居:产物本身也有断言。**

## Watch out for (R384 additions)

- **`run_end` 帧只能有一处装配。** 全 daemon 只有
  `AetherCodeMethods.runEndFrame(String, String)` 可以写
  `put("type", "run_end")`;三个终态(引擎自己的 `RunEnd`、R745 合成终态、
  `catch (Throwable)`)全部走它。想加第四个终态?**调用它,别手搭帧** ——
  手搭的帧正是当初漏掉 `stopKind` 的原因。
  门禁 `r384-run-end-frame.test.mjs` 扫全部 main Java 源码,数这个 put 的总数。
  **Lesson 1232。**
- **契约钉子要跟着实现走,别钉名字、别钉位置。**
  `javaMethodContaining(code, marker)` 按**标记**定位包含它的方法;
  `javaMethodInfoContaining` 还能顺带把**方法名**推出来(名字从实现里推导,
  不写死)。R383 的门禁就是把契约钉在 `eventToMap` 的 `run_end` 分支上,
  R384 把装配挪进 builder 之后**那个门禁变红了** —— 红在一次让代码变好的
  重构上。要钉就钉**不变量**:"这里不能手搭帧"比"这里必须调用 X"更强 ——
  前者容忍改名,后者只钉住了写法。
  **Lesson 1233 / 1237。**
- **`javaMethod` 数括号时会跳过字符串字面量 —— 以前不会。**
  `javaCode` 清注释但**原样保留字符串字面量**(门禁要靠它找 `"sessionId"`),
  所以字面量里的 `}` 在剥离后的文本里**仍是一个右括号**。老实现天真地数,
  会**提前关掉方法体**:方法体少一半,上面每条 `assert.match` 都**空洞地通过**
  —— 门禁报绿,而它只读了一半方法。实测 `AetherCodeMethods.java` 有 978 处
  含括号的字面量,全仓库 501 个方法里 5 处提取被截断。
  现在用 `javaLiteralMask` 掩掉字面量区间。**Lesson 1234。**
- **共享的提取原语要配自己的自测。** `scripts/test/java-strip.test.mjs`
  钉三件事:清注释留字面量且**长度不变**、括号计数跳过字面量、
  `javaMethodContaining` 找的是**方法**而不是最内层 block
  (lambda、匿名类、静态初始化块都做不了它的对手)。
  没有自测的 scanner,它的 bug 会被碰巧绊倒它的门禁发现,那不叫计划。
  **Lesson 1235。**
- **宁可报错,不要撒谎。** `javaMethodContaining` 找不到方法时抛
  `no enclosing method`,而不是悄悄返回一个不是方法的块 ——
  名字叫 `javaMethod` 却返回 block,调用方会以为自己读到了方法。
  **Lesson 1236。**
- **桌面的 kind 优先级:线上的 → 前缀匹配 → 通用 `"error"`(最后)。**
  通用值放中间会吞掉精度:R750d–R382 的 daemon 发 `isError` 但不发 `stopKind`,
  那种帧本来能靠前缀匹配答对 `no_run_end` / `consumer_timeout`。
  **Lesson 1238。**

## Watch out for (R385 additions)

- **权限模式的词表只写在 `aethercode-tui/src/permissionModes.ts`。**
  `MODE` 对象是名字的唯一来源,`PERMISSION_MODES` 是带 label / badge /
  blurb / tone 的行。别的文件一律 `MODE.DEFAULT` 这样引用 ——
  **一个字面量都不许再写**。门禁 `r385-mode-surface.test.mjs` 扫
  `src/**` 里所有 `.ts`/`.tsx`,任何"整串内容恰好是模式名"的字符串字面量
  都会红(散文里提到模式名是允许的,比如 `--permission-mode=ACCEPT_TASK`)。
  改之前实测:**39 个字面量、6 个文件**(`line.ts` 16、`Header.tsx` 11、
  `tui.tsx` 7、`Welcome.tsx` 3、`commands.ts` 1、`state.ts` 1)。
  **Lesson 1240。**
- **词表必须对着 daemon 的枚举核,不是对着注释。**
  daemon 的 `org.aethercode.core.permission.PermissionMode` 有 **7** 个常量,
  旧 TS 目录只有 6 个 —— 缺 `ASK_BEFORE_TOOL`,而它自己的 javadoc 写着
  "more discoverable in the TUI's status bar"。门禁直接读那个 `.java` 文件,
  双向比较。**Lesson 1241。**
- **徽章跟词表走,别各写各的。** 改之前 Ink 的 `Header.tsx` 显示
  `DEFAULT`、cmd.exe 显示 `ASK`,而 Ink 那份 switch 还带着 daemon
  根本产生不了的 `AUTO` / `ASK` / `DENY` / `BYPASS`(旧的 `Action` 枚举)。
  两个渲染器都在"正常工作",用户看到的是两个世界。
  **Lesson 1242。**
- **兜底值是对用户安全网的承诺,得对着 daemon 的源码写。**
  daemon 的默认是 `PermissionMode.DEFAULT`(`AppState.permissionMode`),
  而 Ink 的 `getState` 兜底写的是 `?? "ACCEPT_TASK"` —— 于是头栏把
  "本任务内全部自动放行"报给一个其实在逐次询问的用户。
  **Lesson 1243。**
- **扫源码要扫去注释后的文本。** `ts-scan` 遇到没闭合的引号会停,
  `line.ts` 注释里的一个撇号("the daemon's estimate")就够让后面几千行
  从扫描结果里消失 —— **一个看不见的副本和一个不存在的副本,在门禁眼里
  没有区别**。R385 的门禁第一版就栽在这,被自己的变异电池当场抓出来。
  一律 `scan(codeOf(file))`。**Lesson 1244。**
- **"用了就得 import"要查名字,不是查模块。** 只检查"这个文件
  import 过 permissionModes.js"是不够的:把 `MODE` 从 import 列表里删掉、
  留下 `permissionModeBlurb`,模块级检查照样绿。**Lesson 1245。**
- **哨兵被认领的形状,必须是注册表看得见的形状。**
  cmd.exe 原来用 `if (local === "__PICK_MODE__")` 单独认领它,
  而注册表的推导找的是 `case "__X__":` —— **认领得对,但认领成了一种
  没人能核对的形状**,于是等于没被认领。现在它走
  `renderPanelSentinel` 的 switch。**Lesson 1246。**
- **豁免名单的每一项都要能回答"它为什么不需要归属"。**
  r362 的 `INLINE_FAMILIES` 里 `PICK_MODE` 的答案是"恰好没人认领",
  那不是答案。现在更强的契约在 `r385-mode-surface.test.mjs`:
  **每一个哨兵,在两个渲染器上都要有归属。**
  **Lesson 1239。**

## Watch out for (R386 additions)

- **主题词表只写在 `aethercode-tui/src/themes.ts`。**
  `THEME_NAMES` 是名字的唯一来源,`PALETTES` 是调色板,`THEME_LABELS` 是
  label + blurb。别的文件一律 `resolveThemeName()` / `ThemeName` 类型 ——
  **一个字面量都不许再写**。门禁 `r386-theme-reach.test.mjs` 分两半扫:
  四个特征名(`solarized` / `monokai` / `kanagawa` / `opencode`)全局扫,
  `"default"` 只在"import 了 themes.js 的文件"里扫(它同时是个普通英文单词,
  高亮器的兜底语言、提示词格式器的颜色名都在用)。
  改之前实测:**注册表之外 16 个字面量**(`state.ts` 10、`commands.ts` 3、
  `tui.tsx` 3),改之后 **0**。**Lesson 1262。**
- **主题名少一个,用户就以为功能不存在。**
  产品出厂 5 套调色板,命令层只认 3 套,于是 `kanagawa` / `opencode`
  **谁也选不了**,而错误信息还理直气壮地列了三个。
  `/theme` 的错误信息现在由 `THEME_NAMES.join(", ")` **派生** ——
  它不可能列出一个不存在的名字,也不可能漏掉一个存在的名字。
- **发布点必须早于"任何消费者读它"。**
  `t` 的 22 个调色板角色是 `getActivePalette()` 上的 getter,
  发布走 `useActiveTheme(state.themeName)`(`src/tui.tsx:896`),
  **只有这一处**发布。放在 `ThemeProvider` 里**不够**:
  App 自己建的元素(`color={t.warn}` 这种)在 **App 的渲染体**里就求值了,
  而 provider 渲染在 App 之后 —— 那些元素会**晚一帧**才换色。
  **"晚一帧"和"永远不变"是同一个用户故事。Lesson 1261。**
- **门禁要能证明"屏幕变了",不只是"token 变了"。**
  §1 证明 token 表跟着调色板走,§2 用 Ink **真渲染**一棵树,
  切换主题后从**输出的帧**里读 ANSI 转义码。§1 是绿的而 §2 是红的,
  在 R386 修法第一版里真的发生过(晚一帧)。
  渲染的是**真的** provider、**真的** token 表、**真的**发布路径 ——
  门禁验副本,验的就只是副本。
- **哨兵"被认领"的判定要收尾引号。**
  `scripts/test/claimed-by.mjs` 是唯一一份定义(r362 / r385 各有一份逐字节
  相同的内联副本,R386 收成一份)。它的 `===` 分支**必须**要求收尾引号 ——
  少了它,`=== "__X__X"` 会被当成认领了 `__X__`,而这是 R386 变异电池
  实测出来的洞。`startsWith("__X__:")` 是**带参数**的 sentinel,
  名字本来就是字面量的前缀,那一支故意不收尾。**Lesson 1264 / 1265。**
- **`aethercode-themes` 包还在,但 TUI 的 `src/` 里已经没人用它。**
  包本身留在 `package.json` 和磁盘上(`t457-e2e-smoke.test.mjs` 仍断言它
  存在并导出 `ThemeStore`)。**已知后续项**。

## Watch out for (R387 additions)

- **`/clear` 的语义只写在 `aethercode-tui/src/clearConversation.ts`。**
  `CLEAR_METHOD`(`createSession`)、`clearParams(cwd)`、`newSessionIdOf(result)`、
  `clearOutcome(ok, ctx)`、`runClear(request, ctx)` —— 方法名和**措辞**都只在这
  一个文件里。`tui.tsx` 和 `line.ts` 都**从它导入**再调用,不许各自写一份。
  门禁 `r387-clear-conversation.test.mjs` §4 查三件事:两个渲染器都从共享模块
  导入**并调用**它;旧的 no-op 文案在**整棵树**里消失(反向不变量);
  方法名和措辞各自**只有一个写点**。
- **门禁按"模块" pin,不按"函数名" pin。**
  §4 解析出渲染器**导入的那个绑定**再检查它被调用。按名字 pin 会在**改名**时
  变红,而改名不是缺陷(R384, Lesson 1233)。**Lesson 1271。**
- **"清空"必须原子:daemon 确认 → 才换视图。**
  反过来(先清屏再发 RPC)失败了就得到**假清空**:屏幕空的,模型还记得一切,
  而且这次连"清过"都没成功。失败时**什么都不清**,只说原因。
  `runClear` 只在 `newSessionIdOf` 拿到**真的** id 时才返回 `ok:true` ——
  被拒绝的、畸形的结果都算失败,**绝不编一个 id**。**Lesson 1268。**
- **只清视图 = 假清空。**
  `state.turns` 是 daemon transcript 的**镜像**(R372 用 `getTranscript` 重放),
  所以清镜像会让模型还记得、用户看不见、下次切会话整段回来。
  **Lesson 1267。**
- **诚实的"没做"不等于"可以不做"。**
  Ink 侧那句 "(clear is a no-op in this build…)" 是**诚实的**,R378 也正因为它
  诚实才把这条记成"另一个诚实的缺口"推迟了 —— 但能力**一直都在**
  (`createSession` 两条传输上都有)。诚实的降级是给**真没有**的能力用的。
  **Lesson 1266。**
- **能不动 daemon 就不动。**
  `createSession` 语义正好而且**非破坏性**(旧对话还能从 `/sessions` 捡回来);
  自己加一个 `clearTranscript` 会更"直接",但它会**销毁**对话。
  **Lesson 1272。**
- **文档里的"行为描述"也是断言。**
  `aethercode-tui/README.md` 写 "Ink: redraw",而 Ink **从来没有** redraw 过;
  用户手册写 "currently a no-op",现在也不准了(而且"restart" 也不管用 ——
  重启会**重放** transcript)。三份都按真相对齐了。**Lesson 1270。**
- **变异 needle 打错行 = 门禁的假绿。**
  R387 电池第一版有个 HOLE:needle 打在 `id.trim()` 上,可真正拦下畸形 id 的
  是**上一行**的 `typeof id !== "string"` —— 代码变了,**行为没变**。
  改掉 needle(拆掉 id 的类型收窄)才真的被抓。
  **改了代码不等于改了行为,门禁保持绿可能是运气。Lesson 1269。**

## Licence headers (R389 → R391)

The MIT licence header lives in `scripts/` and is applied to every
first-party source file. The header TEXT and the header SHAPE both live in
`scripts/license-header-common.mjs` — the inserter, the remover and the
auditor all import from it, so a shape can never drift between them.
The Python auditor reads the same source through `scripts/license_header.py`.

- **The header carries the FULL MIT TEXT, verbatim.** Not a paraphrase.
  MIT's own condition is "the above copyright notice **and this permission
  notice** shall be included"; "Licensed under the MIT License" carries the
  first and not the second, so a file copied out of this repository on its
  own would carry no grant at all. The wording lives in `MIT_BODY`.

- **Java uses a plain `/* ... */` block comment, not Javadoc.**

      /*
       * Copyright (c) 2026 maijun
       *
       * Permission is hereby granted, free of charge, to any person obtaining a copy
       ...
       */

  google-java-format does NOT reflow a non-Javadoc block comment, so the
  header is no longer a moving target for the formatter — and it stops
  colliding with a file's own Javadoc or `package-info.java` documentation.
  2012 Java files carry this form.

- **Exempt (no header):** `md`, `xml`, `sh`, `bash`, `zsh`, `css`, `cmd`,
  `bat`, `yaml`, `toml`, `ini`, and `json` (JSON has no comment syntax at
  all). Empty files are skipped.

- **Gates:**
  - `node scripts/add-license-headers.mjs --check` — every in-scope file
    carries the header, AND a second run changes nothing (exit 1 otherwise).
  - `node scripts/remove-license-headers.mjs --check` — every header
    round-trips byte-identically. **Never run the remover without
    `--check`/`--dry-run`**: its default writes, and it did once, stripping
    the header from 292 already-migrated files.
  - `python -B scripts/audit_license_headers.py` — proves the change is
    header-only by removing the header and comparing to the blob.
  - `python -B scripts/check_mixed_eol.py` — no file may mix CRLF and LF.
  - `python -B scripts/test_license_headers.py` — the regression tests.
  - `node scripts/check-jsdoc-in-comments.mjs <files>` — no doc comment may
    contain a block-comment terminator.

### The three rules the tools obey (R391)

These are the invariants. Each one was a bug first.

1. **A header's extent is determined by its KNOWN TEXT, never by scanning
   for where the comment run ends.** A licence header is a fixed piece of
   text; the file's own documentation often follows it as more `//` lines,
   and a run-based scanner cannot tell them apart. Scanning swallowed real
   documentation: `ErrorBoundary.tsx` lost its R713 rationale and its R180
   source contract, and a Rust `//!` doc block and a TypeScript
   `/// <reference>` directive were lost the same way (both start with
   `//`). The diff showed only DELETIONS.

2. **One shape set, one path.** The inserter detects ANY existing header
   (current or obsolete) and strips it before writing exactly one canonical
   header. There is no separate "insert" and "migrate" path — two paths are
   two chances to disagree, and they did: an HTML-comment header was
   invisible to both detectors, so `index.html` ended up with two
   copyright notices and two different licence statements.

3. **The tools must be IDEMPOTENT, and the gate must be able to go green.**
   A tool that rewrites every correct file on every run makes `--check`
   permanently red, and a gate that is red on a correct tree is a gate
   nobody trusts.

### Byte-level details that bite (R391)

- **Split on `"\n"` alone, never `/\r?\n/`.** `split(/\r?\n/)` discards the
  carriage return; rejoining with `"\n"` silently rewrote seven CRLF Java
  files with LF endings, leaving them MIXED (a CRLF header on an LF body).
  Split on `"\n"` (each line keeps its `\r`), join the RENDERED header with
  the detected `eol` and the BODY with `"\n"`.

- **The assembly must keep the language DIRECTIVES** — the shebang, the
  Rust inner attributes, the XML declaration, the Python encoding
  declaration, the module docstring. Rewriting the assembly once dropped
  them, and `main.rs` lost
  `#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]`.

- **BOM: detect it from the BYTES, never from the decoded string.**
  `new TextDecoder("utf-8")` silently strips a leading BOM, so
  `raw.charCodeAt(0) === 0xFEFF` is always false. Python's
  `open(..., encoding="utf-8")` does the OPPOSITE (keeps `\ufeff`) — the two
  languages disagree, so normalise explicitly on both sides.

- **Line ending: measure the BODY, not the whole text.**
  `text.includes("\r\n")` asks "does a CRLF appear ANYWHERE", and a stale
  CRLF header makes that answer "yes" forever — so the next run writes
  another CRLF header onto an LF body. 108 files ended up mixed. See
  `detectEol` in `license-header-common.mjs`.

- **Python byte comparisons need `newline=""`.** The default text mode
  applies universal newlines and turns `\r\n` into `\n`, so a CRLF file
  and an LF file become indistinguishable — the audit script read seven
  CRLF Java files as "content changed" when they were byte-identical.

### The regression tests are byte-level, and they are mutation-tested

`scripts/test_license_headers.py` pins all six defects. "The header looks
right" is NOT the invariant — **"everything below the header is unchanged"
is**. So the tests compare bytes, and each defect is proved caught by
re-introducing it (six mutations, six reds).

A test that cannot fail is not a test; a gate that cannot go green is not
a gate. Both of those cost this round real time.


## Watch out for (R388 additions)

- **一个 `case` 标签只能出现一次。**
  重复的标签**不是编译错误,也不是测试失败** —— 第二个分支只是永远匹配不上。
  esbuild 会在构建日志里喊 `duplicate-case`,而没人看构建日志。
  门禁 `r388-command-truth.test.mjs` §1 从两个角度查唯一性
  (router 的 `case` 列表 + 源码里的标签计数),再加一个同名分支就红。
  **Lesson 1273。**
- **目录描述的必须是"能调到的那一个"。**
  `/budget` 的目录写着"阶段的工具调用/成本上限",而真正能调到的是那个
  **死分支**。阶段上限现在有自己的名字 `/phase-budget`。
  **Lesson 1274。**
- **daemon 要求三个字段,就别留一个"省略=保持不变"的默认值。**
  `setPhaseBudget` 缺 `maxCostUsd` 就回 "missing required field",
  而 **0 的含义是"无限"**(`PhaseTracker.Bucket.remainingCostUsd()`:
  `cap <= 0` → `POSITIVE_INFINITY`),`setBudget` 是**覆盖**。
  省略参数会**悄悄拆掉一个成本上限**。现在第三个参数**必填**。
  **Lesson 1275。**
- **命令面板的描述必须从目录派生,不许再长出第二张表。**
  旧的手写表覆盖 23 条命令,目录里 **88 条**中 **65 条**在面板上
  **描述为空** —— 而面板正是用户"记不住命令名"时才打开的发现界面。
  门禁 §2/§3 双向查:每条命令都有非空描述,面板显示的**就是**目录那句,
  且 `CommandPalette.tsx` 里**不能**再定义 `describeCommand`。
  **Lesson 1276 / 1277。**
- **修好一个消费者之后,数一数还有几个消费者。**
  R380 把目录变成了 `/help` 和 Tab 补全的唯一来源,**唯独漏了面板**。


## Watch out for (R388 additions — worktree isolation)

- **worktree 的"成功"不等于"git 隔离"。**
  R388 之前 `addWorktree` 只有两种返回:`branch != null`
  (真 git worktree)或 `branch == null`(空目录 stub),
  **两种都返回 `ok: true`**。客户端无法区分"真隔离"和
  "一个看起来像隔离的空文件夹",唯一的信号是一条没人读的
  WARN 日志。现在每个 worktree 都带 `isolated`(只有真 git
  worktree 才是 `true`)和 `reason`(降级时说明原因),
  新增 `worktreeStatus` RPC 报告 daemon 到底能不能做真隔离。
  **Lesson 1278 — 一个降级路径不能和成功路径长得一样。**
- **文档写了不等于代码读了。**
  `WorktreeManager` 的 javadoc 和 `docs/R148-R150-ARCHITECTURE-COMPLETE.md`
  都写着解析顺序是「setter → `AETHERCODE_WORKTREE_SOURCE_REPO`
  → stub」,但**那个环境变量从来没有被任何代码读过**,
  `setSourceRepo` 也**只在测试里被调用过** —— 于是默认部署
  永远落在 stub 上,而 worktree RPC 看上去一切正常。
  真正的隔离要显式传 `sourceRepo` 参数才会发生。
  **Lesson 1279 — 一段描述行为的文档,和一段实现它的代码,
  是两件事;前者不能作为后者的证据。**
- **参数名遮蔽字段名,会让一条解析链少一环。**
  `addWorktree(String name, String sourceRepo, String baseBranch)`
  的参数 `sourceRepo` **遮蔽**了同名字段。写成
  `sourceRepo != null ? sourceRepo : envSourceRepo` 时,
  **per-manager setter 被整条链丢掉了** —— R149 自己的
  `addWorktree_usesCustomBaseBranch` 用例当场抓到
  (它传 null 参数、依赖 setter)。现在三步链显式写全。
  **Lesson 1280 — 遮蔽是隐式的,调用点读起来完全正常。**
- **`waitFor()` 在读流之前,就是一个管道死锁。**
  `git worktree add` 会为每个文件打印 "Updating files: N%",
  输出远超 64KB 管道缓冲;旧代码先 `waitFor(30s)` 再读流,
  git 卡在写管道上、进程永远不退出,**30 秒后被强杀**,
  留下一个 **半初始化且 locked** 的 worktree(锁文件写着
  "initializing")。现在输出与等待**并发**进行。
  **Lesson 1281 — 先等后读,只有当输出装得下管道缓冲时才安全。**
- **git 继承了 daemon 的 stdin,就是继承了 JSON-RPC 管道。**
  stdio daemon 的 stdin 正是客户端请求的通道;git 若从中读
  stdin(pager、凭据提示),会**吞掉 RPC 帧**、破坏协议。
  现在 `redirectInput(PIPE)` 并立即关闭,git 拿到 EOF。
  **Lesson 1282 — 子进程继承的 stdin 未必是"没有人用的"。**
- **git 报的路径和 JVM 存的路径,分隔符不一样。**
  `git worktree list --porcelain` 报的是 `D:/work/...`
  (正斜杠),JVM 手里是 `D:\work\...`;`toAbsolutePath()`
  **不会**归一化分隔符,所以按路径去重时两个条目仍然不同,
  每个 worktree 在 `listWorktrees` 里出现两次。去重键要
  显式归一化(绝对路径 + 折叠分隔符 + 小写)。
  **Lesson 1283 — 两个来源的同一个东西,先确认它们写的字面量一样。**

## Watch out for (R388b additions — worktree 的生命周期)

- **`git worktree remove --force` 拒绝删除 locked 的 worktree。**
  git 要的是 **`-f -f`**(两个 `-f`)。而 locked 正是**上一次
  `worktree add` 半途失败**留下的状态(锁文件写着 "initializing"),
  所以这**不是边角情况,是重试路径本身**。旧代码只发一个 `--force`,
  于是 R388 那个管道死锁留下的残骸**永远清不掉**。现在失败后
  自动重试 `-f -f`。
  **Lesson 1284 — 一个工具的"强制"常常不止一级。**
- **先删状态再干活,失败了就留下孤儿。**
  `removeWorktree` 原来是 `states.remove(name)` **在前**、git 操作
  **在后**:git 失败时 daemon 已经"忘了"这个 worktree,但 git 还留着,
  分支也还在 —— daemon 和 git 对"存在什么"意见不一致,而且**没法按名字重试**
  (`removeWorktree` 会因为状态没了而返回 false)。现在**只有 git 真的放手了
  才 forget**,失败时保留注册项以便重试。
  **Lesson 1285 — 状态删除要放在副作用成功之后,不是之前。**
- **`git worktree add -b <branch>` 在分支已存在时失败。**
  这正是"部分失败后重试"的样子(分支建好了、checkout 被打断),
  也正是"daemon 重启后重建 worktree"的样子。现在先试 `-b`,
  失败且**确认分支确实存在**时,退化成 `git worktree add <path> <branch>`
  —— **挂到已有分支上**而不是新建。
  **Lesson 1286 — 失败原因决定退路;不要把"分支已存在"当成硬错误。**
- **`createSession` 也要报隔离判定。**
  R388 之后 `createSession({worktree:"x"})` 在没有 source repo 时
  会静默落到空目录,而响应和"真隔离"**长得一模一样**。现在响应带
  `isolated`(以及降级时的 `reason`)。注意区分:普通 cwd 的会话
  报 `isolated: true` —— **没有东西可降级**,客户端不该读成
  "这个会话在 worktree 里"。
  **Lesson 1287 — 判定要一路带到最终的用户可见的那一次调用。**

## Watch out for (R388c additions — skill 与 merge 生命周期)

- **一个 skill 缺失是 WARNING,不是错误 —— 所以它静默。**
  六个 shipped workflow 声明了 `skills: [...]`,**而那些 skill
  一个都不在磁盘上**。`SkillComposer` 把缺失的 skill 当 warning,
  于是 `tdd-feature` —— 一个整个职责就是 red-green-refactor 的
  workflow —— 的 TDD 指导**只活在 yaml 自己的 `prompts:` 块里**,
  而 `skills: [tdd, code-review]` 那张列表是装饰。
  **workflow 的 yaml 和 skill 文件住在两个不同的地方**(jar 资源 vs
  用户主目录),**没有任何东西把它们连起来**,所以也没有东西会发现漂移。
  → 现在补齐了全部 10 个 skill,并加了一个门禁
  (`ShippedWorkflowSkillResolutionTest`):shipped workflow 引用的
  每个 skill 都必须**真的装上了**,而且**必须有 body**。
  **Lesson 1288 — 一个引用列表如果没有门禁,它就是装饰。**
- **skill 的存放格式有两个约定,查清楚再放。**
  AetherCode 的 `SkillComposer` / `SkillRegistry` 找的是
  **扁平的 `<name>.md`**(`~/.aethercode/skills/tdd.md`),
  **不是** `<name>/SKILL.md` 目录形式。放错地方 → 门禁变红,
  而症状是"skill 没装"。
  **Lesson 1289 — 同一个仓库里放同一个东西,可能有两套约定。**
- **一个空 body 的 skill 比缺失的 skill 更安静。**
  它的文件在,`lookup` 成功,于是它出现在 "Injected skills" 列表里 ——
  **prompt 看上去是完整的**,但内容一个字都没有。现在
  `SkillComposer` 把空 body 当成 missing,放进
  "Missing skills (skipped)" 段,让它**可见**。
  **Lesson 1290 — "存在"不等于"起了作用"。**
- **`git worktree add` 的合并要在 source repo 里做。**
  git 拒绝 checkout 一个已经在别的 worktree 里 checkout 的分支,
  所以在 worktree 内部往另一个分支合并是不可能的。R388c 的
  `mergeWorktree` 从 **source repo** 合并(它的 HEAD 才是目标分支),
  而且**拒绝脏的 worktree** —— 合并本身是安全的,但随后删除
  worktree 会丢掉未提交的工作。拒绝时**什么都不改**,用户可以
  commit / stash 之后重试。
  **Lesson 1291 — 拒绝比"顺手做掉"安全。**

## Watch out for (R388d additions — 门禁的 occurrence 编号)

- **★ 加一个 overload 会重排所有兄弟方法的编号。★**
  TUI 的 source-pin 门禁用 **"第 N 个形如 X 的方法"** 来定位 Java
  方法:`javaMethod(runnerCode, "private static int runInternal(")`
  取**第 1 个**匹配,`javaMethod(runnerCode, "EngineFactoryWithSpec
  specFactory) {", 2)` 取**第 2 个**。这些签名是**前缀**,所以:
  - 给 `runInternal` **加第 7 个参数** → 它不再匹配那个前缀 → 编号顺移;
  - 给 `runHttp` **加第 5 个参数** → 同上;
  - **加一个同名 overload** → 编号同样顺移。
  R388d 两个都做了,于是 R371 门禁开始读**一行 delegate**(里面什么
  接线都没有),报出三条**并不存在**的缺陷:`CompactMethods` 没有构造、
  没有注册、HTTP 没拿到同一个实例。
  → 修法:**worktree repo 走一个 static field + setter**
  (`DaemonRunner.setWorktreeSourceRepo`),入口方法的形状一动不动。
  **Lesson 1292 — 一个 overload 不是白加的:它重排了所有共享前缀的
  兄弟,而读这些编号的是没人记得的门禁。**
- **一个"能提取成功但读错了东西"的提取,比提取失败更贵。**
  `javaMethod(code, sig, occurrence)` 的 `occurrence` 参数就是为此存在的:
  `WorktreeManager` 里 `MergeResult.toWireSnapshot()` 声明**在前**,
  `WorktreeState.toWireSnapshot()` 在后 —— 取 occurrence 1 读到的是
  merge 的快照(既没有 `isolated` 也没有 `reason`),门禁报"daemon 从不
  发布隔离判定",而 daemon 一直都在发布。
  **Lesson 1293 — 提取成功但读到的是错的那个,和提取失败一样有害。**
- **门禁的基线数字要"故意地"改,并写清理由。**
  `SLASH_COMMANDS.length` 的基线从 88 → 89:新增的 `/worktree`
  是一个**真正的新能力**(daemon 一直有那些 RPC,只是用户没有名字
  可以敲)。同样的道理,`/work` 从"唯一匹配 `/workflow`"变成
  **歧义**(同时匹配 `/workflow` 和 `/worktree`),补全返回最长公共前缀
  和两个候选 —— **把用户敲的四个字符替他押在一个命令上是撒谎**。
  **Lesson 1294 — 一个新命令会让旧的前缀变歧义;补全必须跟着变。**
- **一个 panel 的键位提示必须来自 registry,不是手写。**
  `WorktreePanel` 手写了 "n new · m merge target · d remove · ↑/↓
  select · Enter merge · Esc close",而它的 `useInput` **一个都没绑**
  —— 提示承诺了三个不存在的键。R381 门禁会抓这个。现在键表在
  `src/componentKeys.ts`,提示用 `hintFor(...)` 渲染,handler 真的
  绑了 `n` / `m` / `d`。
  **Lesson 1295 — 手写的键位提示和它的 handler 是两份会漂移的真相。**
- **降级路径不能和成功路径长得一样。**
  没有 source repo 的 daemon:`worktreeStatus` 报 `available: false` +
  可执行的 `reason`;`addWorktree` 仍然成功,但返回
  `isolated: false` + 同一个 reason。TUI 的 Ink panel 和 line frame
  都**显示** daemon 的 `isolated`,**从不**从"没有 branch"推断它 ——
  detached-HEAD 的 worktree 没有 branch 但**是**隔离的,stub 没有
  branch 但**不是**。
  **Lesson 1296 — 判定归 daemon;渲染器只显示,不推导。**

## Watch out for (R388d additions — 测试不许写进 checked-in 目录)

- **★ 15 个门禁把 tracked 源文件覆盖成了没有 licence header 的生成文件。★**
  有一类门禁需要编译一个"shim"(一行 re-export)才能 import 纯函数
  并**跑**它。因为 shim 的 import 是**相对路径**,它必须坐在被
  re-export 的模块旁边 —— 于是这些门禁都这么写:
  ```js
  const shimPath = join(root, "src", "components", "chat", "_t6_13_helpers.ts");
  writeFileSync(shimPath, shim, "utf-8");   // ← 覆盖了一个 TRACKED 文件
  ```
  `src/` 是 **tracked 目录**。shim 是生成的、没有 MIT header,
  而且**从来不被还原**。症状:**每跑一次 TUI 全量套件,就静默删掉
  7 个 tracked 文件的 licence header**,`git status` 显示它们被改了。
  症状2:`aethercode-compact/tmp-r194-e2e`(13 个 **tracked** 文件)
  是 `r194-end-to-end.test.mjs` 的编译输出目录,每次跑先删后写。
  我两次用 `git checkout -- <paths>` "修好"它,**下一次跑套件又回来**
  —— 因为**原因就是套件本身**。
  → 修法:新增 `aethercode-tui/scripts/test/shim-compile.mjs`。
  它把 `src/` **复制**到 temp 目录当镜像,shim 写在**镜像**里,
  `--rootDir` 指向镜像,相对 import 照样能解析。**checked-in 目录
  一个字节都不动。** 两个 cleanup 门禁从"删掉 shim"改成
  **"断言 checked-in 目录里没有 shim"** —— 变成回归护栏。
  **Lesson 1297 — 测试不许写进 checked-in 目录;生成物一律进 temp。**
- **★ 一个硬编码的绝对路径会让门禁伸手到仓库外面。★**
  `r194-end-to-end.test.mjs` 里写死了
  `"D:\\work\\...\\AetherCode\\aethercode-compact"`。于是**从一个
  隔离副本**(worktree / 基线快照)跑这个门禁时,它编译的、删掉的
  仍然是**真仓库**里的 `tmp-r194-e2e` —— 我做基线对比时,它把我
  真仓库的 13 个 tracked 文件删了,而隔离副本安然无恙。
  → 修法:`join(root, "..", "aethercode-compact")` —— 从**这个文件
  的位置**推导兄弟包。
  **Lesson 1298 — 硬编码路径让门禁越出自己的树;用相对推导。**
- **门禁的失败集合要按"名字"比,不要按"控制台输出"比。**
  这次比对里,同一个测试在两次运行中分别显示成
  `StatusBar: contains the ?? suggested rendering` 和
  `StatusBar: contains the 💡 suggested rendering` —— 那是
  **控制台编码**的差异,不是两条不同的失败。用
  `String.fromCharCode(0x2716)` 读原始字节再比,才不会被
  PowerShell 的重定向编码骗到(它会把文件写成 UTF-16,
  `readFileSync` 读出来全是 `�`)。
  **Lesson 1299 — 比对失败集合要读原始字节,不要信控制台的转述。**

## Watch out for (R388e additions — 渲染器的降级不能是静默的)

- **★ "降级到另一个渲染器" 必须说出来,而且要说清原因。★**
  TUI 自己在 **Ink(全屏)** 和 **line(逐行)** 之间选。判定条件:
  `useLine = wantLine || !haveTty || !inkSupportsRaw`。
  原来的提示语挂在
  ```js
  } else if (!useLine && !inkSupportsRaw && process.stderr.isTTY) {
  ```
  —— 这是**死代码**:`useLine` 在 `!inkSupportsRaw` 时必然为 true,
  所以 `!useLine && !inkSupportsRaw` **永远不成立**。
  结果:最常见的情形(用户**没有**传 `--tui`、终端不支持 raw mode、
  于是拿到 line mode 而不是全屏 UI)**一个字都不打印**。
  用户看到的是一个"能用但少了整个面板/键位/markdown 渲染"的界面,
  没有任何线索说明自己拿到的不是他要的那个。
  → 现在三个分支各自报告:`--line` 是**用户的选择**(不说);
  `!inkSupportsRaw` 说"终端不支持 raw mode,请用 Windows Terminal /
  PowerShell 7 / 支持 raw mode 的 SSH/tmux";`!haveTty` 说
  "stdin/stdout 不是终端"。
  **Lesson 1300 — 静默的降级和静默的失败是同一种坏:用户以为
  自己拿到的是完整的东西。**
- **怎么证明"TUI 走的是 Ink 而不是 line":** 用 `conhost.exe` 造一个
  真的 ConPTY TTY(`conhost --headless -- <cmd>`),子进程里
  `process.stdin.isTTY` / `stdout.isTTY` 都是 true,raw mode 探测
  通过,`useLine=false`。把 conhost 的 stdout 重定向到文件,就能
  抓到**真实的 Ink 帧**(边框、`ASK` 权限药丸、输入框、运行控制、
  状态栏)。
  **Lesson 1301 — 要证明"选了哪个渲染器",就把两个选择都跑一遍,
  看输出里出现的是哪一个。**

## Watch out for (R388g additions — 模块 URL 不是身份,gate 只会 SKIP 等于没有)

- **一个模块的 URL 不是它的身份。bundle 里所有模块共用同一个 bundle URL。**
  `aethercode-memory/src/cli.ts` 结尾有 `if (isDirectInvocation()) {
  main().then(code => process.exit(code)) }`,而 `isDirectInvocation()`
  原来比较 `import.meta.url` 与 `process.argv[1]`。TUI 打成**一个**
  esbuild bundle(`dist/ac-tui.js`),又 import 了 memory 包的**库**接口
  (`index.ts` re-export `./cli.js`)→ esbuild 把 CLI 模块**内联进
  bundle** → bundle 里 `import.meta.url` 就是 bundle 的 URL,而用户
  跑 `node dist/ac-tui.js` 时 `argv[1]` **正是**同一个路径 → guard 返回
  **true** → memory CLI 的 `main()` 拿 TUI 的 argv 跑,认不出子命令,
  **`process.exit(2)`** → TUI 画完第一帧后自己死了。
  症状是"还是进入不了":进程没了,所以 `getState` 的回复永远落不下来,
  `jar` 一直是 `—`。**R388f 的 state replay 让状态栏显示 `✓ ready`,
  但那只是让 TUI 在死掉前一秒"看起来正常"。**
  **判据必须落在"文件"上,不是"模块 URL"上** —— 比 basename:
  `basename(invoked)` 是 `cli.js` / `ac-mem` 才允许自启;bundle 叫
  `ac-tui.js`,不管 argv 是什么都不是 CLI。
  **Lesson 1302 — bundle 里每个模块的 URL 都一样,所以"我的 URL 是不是
  等于 argv[1]"根本区分不了"用户跑了我"和"别的程序 import 了我"。**
- **一个只能 SKIP 的 gate 等于没有 gate。** R388g 的新 gate 第一版有两
  条 skip 路径(esbuild 二进制不在预期位置、bundle 解析不到自己的
  native 模块),都报成 "skipped" —— 那**读起来像有覆盖,其实一次都没跑**。
  最后改用 esbuild 的 **JS API**(和 `scripts/bundle.mjs` 同一个,这样
  bundle 形状和出货的一致)+ `better-sqlite3` 保持 external + cwd 设成
  memory 包目录,native 模块才能按运行时的方式解析。
  **Lesson 1303 — 一个 gate 如果只会 skip,它证明不了任何事;skip 要
  报成"没跑",不能报成"通过"。**
- **从对象上摘下来的方法,bare 调用时没有 `this`。** `InputBox` 的
  `acceptSuggestion()` 原来写 `const pickFn = active.pick; pickFn()`,
  `pick()` 里读 `this.suggestions` → undefined → **TypeError**,而且是
  用户按下 Tab/Enter 接受补全的那一刻 TUI 直接崩。同文件里还有三处
  同形状的 bare 调用(`rangeFn()`、`moveFn(-1)`、`moveFn(1)`)。
  **Lesson 1304 — 这不是风格问题,是崩溃;凡是 `obj.fn` 摘下来调用的,
  都要 `fn.call(obj)`。**
- **`space-between` 不是分隔符,只是"还有地方"的提示。** 把 context
  meter 挪到状态行同一行后,长左边把两半挤到一起,读成了
  `in flightctx[░░░░]`。**Lesson 1305 — 行被填满时两半会贴在一起,
  文字就变成了一个词;要一个挤不掉的分隔符。**
- **只在一种状态下有意义的 UI,就该只在那一种状态下渲染。**
  旧的 `Continue [c] Pause [p] Stop [s]` 行**无条件**渲染,于是空闲
  状态下 TUI 拿整整一行去显示三个**点了什么都不会发生**的按钮。
  Desktop 的 centre panel 只在有 run 的时候显示运行控制。
  → `showControl = !!(onContinue||onPause||onStop) && (state.submitting || state.continuationPaused)`。
  **Lesson 1306 — 三个什么都不会发生的按钮是一行装饰,不是功能。**
- **"参考产品"是一个形状,不是一套样式。** 用户说的是"像 desktop 中间
  那部分",而 desktop 的中间那部分**就是两个组件**
  (`ChatView.tsx` = `<MessageList/>` + `<MessageInput/>`)。
  抄它的**形状**(扁平 transcript + 底部悬浮 pill)比抄它的**像素**
  (820px 上限在这里就是 96 列)更准。
  **Lesson 1307 — 用户拿别家产品做参照时,参照的是布局拓扑,不是配色。**
- **R388h 的门禁:改形状要改"意图",不是删门禁。** 四个门禁钉住了旧形状
  (`borderStyle`、`marginTop={1}`、`width={24}`)。按 **Lesson 1233**,
  钉**位置**的门禁在任何重构上都会红,包括让代码变好的重构 —— 所以
  改成钉**意图**("是个圆角 PILL"、"footer 在 markdown 之后"、"width 是
  显式数字且 ≤ 24"),并把理由写进注释。
  改形状的门禁必须**逐条**留痕:钉住的东西变了,钉它的理由也要跟着变。
  Doc: `docs/R388h-tui-chat-shaped.md`。
- **列表和动作必须对"什么存在"有同一个答案(R388i)。**
  `listWorktrees` 返回的是**两个来源的并集**:manager 自己的 registry
  (`states`)+ git 自己的 `git worktree list --porcelain`。第二个来源是
  有意的 —— 用户在 AetherCode 之外(`git worktree add`)建的 worktree
  必须可见、可挂载。

  但 `mergeWorktree` 和 `removeWorktree` **只查 registry**。于是:
  **列表里显示了一个 worktree,用户点"合并",daemon 回"no such worktree"
  —— 对着一个它刚显示出来的东西。** 这是 R377 的形状向上翻了一层:
  两个界面 disagree 什么存在,**由用户**来发现。

  修法:两个动作都走 `resolveForMerge(name)` —— registry 命中就返回;
  没命中就去 git 的列表里找(按 name 或 path 的 file name),并**补上
  resolved source repo**(git 的记录没有 sourceRepo,因为 git 不知道这个
  worktree 属于哪个 repo —— 它**就是**那个 repo 的 worktree;不补的话
  merge 会换一个理由再失败一次)。

  **Lesson 1308 — 一个"列表"和它的"动作"读不同的数据源时,列表里那一项
  就是一次未来的失败;凡是 list 用了并集,action 就必须能解析到并集的
  每一项。**
  **Lesson 1309 — 从另一个来源补来的记录,缺的那个字段要自己补:
  "记录存在"不等于"记录够用"。**
  回归测试:`WorktreeManagerR388iTest`(6 例;去掉修复后 3 例红)。
- **只通过"被测代码本身"造状态的测试,看不见"状态从别处来"的缺陷。**
  `WorktreeManagerR388Test`(21)+ `R97MTest`(5)全绿,因为它们每一个
  worktree 都是用 `addWorktree` 造的 —— 永远在 registry 里。漏掉的正是
  "worktree 在 **git** 里但不在 registry 里"这一条。
  **Lesson 1310 — 一个只会用被测代码造状态的测试套件,无法发现"这个状态
  是从别处来的"那类缺陷。**
  Doc: `docs/R388i-list-and-action-disagree.md`。
- **R388j** (one frame, one width contract — and a lesson about MEASURING):
  `PanelShell` 画外框,六个面板组件**自己也画了一个**(`borderStyle="double"`),
  于是屏幕上出现两个套在一起的框:边框格子重复(`║║`)、内框比容器宽、
  标题撞进边框、提示行溢出到框外。**规则:外框归 shell,内容归面板。**
  卡片(tool card / permission card / stop banner)仍可以自己画框 —— 那正是
  卡片的意义。新增 `PanelBody.tsx`:无外框 + 宽度契约 + `fitRow`(唯一负责
  补齐到宽度或截断加省略号的地方)。宽度契约**只推导一次**
  (`panelWidth - 4`),由 host 传给每个面板 —— 面板自己猜宽度,只会在终端
  改尺寸那一刻开始错。
  `/sessions` 的作用域必须**诚实且有出路**:空列表要说实话("50 个会话里
  0 个记录在这个目录"),并且给一个**按键**(`a` → `widenPanelScope` 就地
  放宽作用域),而不是让用户去记另一个命令的名字。
  ★ **但这一轮最大的收获是:那个"右边参差不齐"根本不是渲染缺陷。**
  Ink 把行尾的补白写成 `ESC[nX`(擦 n 格)+ `ESC[nC`(光标右移 n 格),
  而不是空格;**把所有 ANSI 序列剥掉的测量工具把那两条也删了**,于是每一行
  都"短了 74 格",边框看起来就在乱跑。按终端的方式重建屏幕(遵守光标移动)
  之后,**每一行的右边框都在第 100 列**。而且 Ink 的 `<Box width={n}>` 会把
  子节点**拉满**宽度,所以右边框由**布局**决定,不由文字决定。
  **Lesson 1311 — 一个把被测对象删掉的测量工具,看不见被测对象。**
  ANSI 剥除器适合读文本;终端不是文本文件。
  **Lesson 1312 — 测量和修复必须是同一个产物。** 每一次修复尝试都用同一个
  坏工具验证,所以工具本身从没被怀疑过;当一个"应该能修好它"的改动修不好时,
  先怀疑仪器。
  **Lesson 1313 — Java 源文件里不能出现字面的反斜杠-u 序列,注释里也不行。**
  Java 的词法分析在 parser 看到文件之前就处理 unicode 转义,所以 javadoc 里的
  `{@code \uXXXX}` 是**编译错误**("非法的 Unicode 逃逸"),不是文档字符串。
  **Lesson 1314 — 会飘的测量不是"系统会飘"的证据。** 先证明测量本身是确定的
  (连跑三次看它是否自洽),再去追缺陷。
  **Lesson 1315 — 一个渲染文本框的组件自带 `useInput`,它也会收到你的按键。**
  "我在自己的 handler 里 return 了"不等于"这个键什么也没发生"。`/sessions` 面板
  里按 `a`:面板 widen 了作用域,同时 filter 框和 prompt 框里也各多了一个 `a`
  ——三处 `useInput` 同时收到同一个键。
  **Lesson 1316 — 一个只差一个 Enter 的命令是个陷阱。** autocomplete 下拉框在
  打开时独占 Enter(接受补全就 return),于是 `/sessions` + Enter 只是把输入框
  填成 `/sessions `,**命令没有跑**;用户得再按一次 Enter。"我记得住的命令"正是
  用户最容易踩到的形状。现在:输入已经是完整命令时,补全是装饰性的,同一个
  Enter 就把命令跑掉;完整性的判断来自**命令目录**(`isCompleteSlashCommand`),
  不是第二份列表。
  **Lesson 1317 — 一个 TYPE-ONLY 的 import 要用编译器的 paths 映射,不是
  package.json 依赖。** desktop 的 `aethercode-themes` 是 type-only import,而
  R209 明确把它从依赖里**移除**了(那个包从未发布,实现改成了轻量版);
  把 `file:../aethercode-themes` 加回 `dependencies` 会直接违反那个决定,并让
  `ThemeSettings.test.tsx` 的门禁变红。正确做法是 tsconfig 的 `paths`:
  没有安装期依赖,`package.json` 不变,R209 的门禁照样绿。
  门禁:`r388j-panel-frame.test.mjs`(11 例,含两条**真渲染**断言:在真 TTY 下
  渲染真的 shell + 真的 panel body,再用终端模拟器重建屏幕);
  三个变异都**证明会红**(`fitRow` 不补齐 / `ThreadSelector` 自画边框 /
  面板打开时 prompt 仍然接收按键)。
  Doc: `docs/R388j-one-frame-one-width.md`。
- **R388k** (业界对标的 UX 审计 + 三个 P0/P1 修复):对着 Claude Code / Cursor /
  OpenCode / Cline / Devin Local / Aider 审计 TUI,发现并修了:
  **(1) 纯命令行下 SDD 全线不可用(P0)** —— daemon 的 `sdd.advance`/`sdd.abort`/
  `sdd.status` 都要求 `slug`,而 line renderer **从不发 slug**(它没有 reducer 状态,
  "记住"一个 slug 是不可能的)。于是 `/sdd <intent>` 之后的每一条 SDD 命令都死在
  "slug and action are required",报错还长得像"这个 daemon 不支持 SDD"。修法:
  **slug 是"发现"的,不是"记住"的** —— daemon 本来就有 `sdd.listRuns {cwd}`,新增
  `src/sddRun.ts`(`pickActiveRun`/`isActiveRun`/`extractRuns`/`sddParams`,纯函数
  无 Ink),line renderer 用它发现当前 run。这也符合业界形状:Devin Local 的 plan
  写在**仓库外的一个 markdown 文件**里、跨会话存活;Claude Code 的 plan 在
  `~/.claude/plans/`。
  **(2) `/help` 只看得到 89 条里的 3 条(P0)** —— help 原来是一个 ~110 行的字符串,
  作为一个 `sideNote` 发出去,被 scrollback 截到只剩 3 行,没有滚动、没有分页、
  没有过滤,命令 4–89 根本够不着。现在 `/help` 返回 `__HELP_PANEL__` 哨兵,
  Ink 打开新的 **CommandHelpPanel**:过滤框 + 滚动窗口 + `↑/↓` + `Enter` 跑命令
  (走**同一个 router**)。行由**命令目录投影**而来(R380 的"唯一清单"规则),
  纯逻辑拆到 `src/commandHelp.ts`(没有 React,门禁可直接 import)。
  **(3) `/sdd-list` 在两个 renderer 里都是坏的** —— 它是个裸
  `rpcMethod: "sdd.listRuns"`,没有 params,而 daemon 要求 `{cwd}`。现在改成
  `__SDD_LIST__` 哨兵,两个 renderer 都拦截(只有 renderer 知道自己的 cwd)。
  另外 line mode 不再拒绝 `/sdd-view|diff|snapshot|clear-cache`:它给出
  **产物路径**,让 shell 自己的 `cat` 去渲染(纯终端不需要富文本查看器,需要的是
  路径)。
  门禁:`r388k-line-sdd.test.mjs`(11 例)、`r388k-help-panel.test.mjs`(9 例)、
  `r388k-one-name-one-surface.test.mjs`(5 例);五个变异**证明会红**。
  重复面用**真跑 `routeSlash` 按"效果"(method+params)归并**来判定,不肉眼看名字:
  真正的重复只有 `/theme` + `/theme-pick`(现已 `aliasOf`);`/continue`+`/pause`
  是同一个 RPC 的**反向**两个动作,`/sdd-approve`+`/sdd-skip` 是**不同 action**,
  都不是重复。
  **Lesson 1318 — 一个"文件里有没有这个模式"的检查,无法钉住逐调用点的契约。**
  第一版 SDD 门禁只断言 `line.ts` 里**某处**有 `slug:` 和 `cwd: ctx.cwd`;
  把 `__SDD_ADVANCE__` 改回无 slug 的形状,门禁**照样绿** —— 因为
  `__SDD_ABORT__`/`__SDD_STATUS__` 仍然带着。**其它正确的实例替错误的那个背书。**
  每条命令必须在自己的块里检查。
  **Lesson 1319 — 找"某个词"的检查会在注释里找到那个词。** 第二版问"这条 arm 提到
  slug 了吗",而变异 `params: { action }`(恰恰是修复前的形状)**活了下来** —— 因为
  arm 自己的注释里有 "slug" 字样,还调了 `resolveActiveSddRun`。契约要在**它真正
  被交付的地方**检查:那个变成 request params 的表达式。
  **Lesson 1320 — 对共享字符串做"邻近正则"只会绑住其中一个出现位置。** 两个
  `sdd.listRuns` 调用点,去掉其中一个的 cwd,门禁依然绿。契约适用于每个调用点时,
  就得**逐个调用点**断言。
  **Lesson 1321 — 契约检查要锚在"调用"上,不是锚在一个也出现在散文里的字符串上。**
  扫 `src/line.ts` 里的 `sdd.listRuns` 找到 5 处,其中 3 处是注释、错误信息和面板标题。
  **Lesson 1322 — 在一大块里搜一个标签,可能搜到**邻近构造**的标签。**
  `paramsExpression(block)` 在整个文件尾巴里找 `params:`,结果抽出了**另一条命令**
  的 params。提取必须拆成"有 `params:` 标签的块"和"裸实参表达式"两种形状。
  **Lesson 1323 — 组件里的纯逻辑,只能通过组件来测。** help 面板的投影和过滤写在
  `.tsx` 里,门禁 import 不了(bundle 会拉进 `react`/`ink`,临时目录里的 bundle
  解析不到)。把数据拆到 `src/commandHelp.ts` 才测得了 —— 而且代码因此更好。
  **Lesson 1324 — 没有花括号的 `case` arm 是另一种形状,假设有花括号的提取器会读到
  错的代码。** `case "__SDD_STATUS__":` 没有块,找"下一个 `{`"会抓到后面某个 arm 的
  花括号,报出一个并不存在的缺陷。
  **Lesson 1325 — 同一个方法 + 不同的 params 不算重复。** `/continue` 和 `/pause`
  都调 `setContinuationStopped`,是一个开关的两面;`/sdd-approve` 和 `/sdd-skip`
  都发 `__SDD_ADVANCE__`,是两个不同 action。只按 METHOD 归并的门禁会要求删掉
  它们 —— 所以门禁按**效果**(method + params)归并,并排除已声明的 alias。
  **Lesson 1326 — 审计对某个子系统的断言,是对另一个系统词汇表的断言,它无法自证。**
  审计初稿说"always allow 只在 session 内生效,没有落盘",列成 P2。读完 daemon
  发现**完全相反**:`P` → `<cwd>/.aethercode/permissions.json`,`U` →
  `~/.aethercode/permissions.json`,而且 `ProjectPermissionPolicy.check` 的顺序就是
  **deny → ask → allow → mode**,和 Claude Code / Cursor / OpenCode 一字不差。
  初稿只读了 **TUI 的按键处理**就推断 daemon 的行为 —— 而**作用域是按键选的,
  持久化是 daemon 做的**,客户端只看到一半。这和 R377 是同一个形状(拒绝表声称
  方法不存在,而 daemon 其实是**用同义词**提供的)。反复出现的缺陷是:
  **相信客户端对服务端的视图**。审计报告里保留**作废记录**(哪一条、为什么错、
  当时读错了哪一半),不要删掉 —— "审计怎么错的"本身就是交付物的一部分。
  **Lesson 1327 — 现有的双向门禁会抓住你新加的东西,别绕过它们。**
  R388k 加 `/help` 面板后,r362 的 "every panel sentinel has a registry entry"
  报 `__HELP_PANEL__` 没有 owner,r381 的 "every registered table's tokens are
  exactly the handler's tokens" 报面板 handler 多绑了一个 `/`。两条都是**真缺陷**
  (前者:哨兵没有归属;后者:handler 绑了键表没写的键),都由既有门禁发现 ——
  它们的"双向"设计正是为了这个。加新表面时**先跑这两个门禁**,而不是等全量。
  **Lesson 1328 — 一个共享的注册表,会让"每个传输层的接线不同"这个缺陷变得不可见。**
  daemon 的五个 `sdd.*` RPC 由 `AetherCodeMethods.registerAll(...)` 在**两个**传输层
  都注册了 —— 所以"方法注册了吗?"在两边都答"是"。但真正干活的 **orchestrator 只在
  `runHttp` 里装**(`http.methods().setSddOrchestrator`),stdio 路径上它是 null,
  于是每个调用都抛 `-32603: Internal error: sdd orchestrator not configured`。
  **TUI 的 line renderer 走的就是 stdio** —— 所以整个 SDD 面在纯终端里不可达,
  而且**只改客户端永远修不好**。
  这是 R720 的形状往下一层(`memory/*` 注册了但 store 没装):这里更糟,方法是
  **已知的**然后运行时才失败,客户端于是相信这个能力存在。
  → **只有一次真实调用才能发现它。** 静态检查看不见:注册表是共享的,接线是
  每传输层不同的,所以"注册了吗"这个问题永远问不到这个缺陷上。
  修法:stdio 路径也装 orchestrator(同样的 best-effort 语义 + 同样的
  `reloadActiveRuns(cwd)` 重挂),门禁
  `SddOrchestratorWiringR388kTest`(5 例)**逐传输层**问"装了吗",并按
  **marker** 而不是签名取方法体(否则会读到 overload 的**一行 delegate** ——
  R388d 踩过同一个坑)。
  Doc: `docs/R388k-agent-cli-ux-audit.md`。
- **R388l** (权限"评论框":注释真的到达模型):照 Claude Code 的权限提示实现
  "Tab 打开评论框、评论作为理由/上下文发给模型" —— 布尔门禁变成沟通通道。
  **先查清楚了现状再动手**:wire 上**本来就有** `reason`,**deny 路径本来就能**
  到达模型(`reason` → `PermissionDecision.reason` → `PermissionResult.Deny.of(reason)`
  → `Event.Completed(call.id(), d.message(), true)` = tool_result)。
  **洞在 approve 分支**:`JsonRpcPermissionPrompter.thenApply` 写的是
  `new PermissionResult.Allow(input)`,reason 被**丢掉了**;而 `Allow` 这个 record
  只有 `Map updatedInput` 一个字段,**根本没有地方放**。
  → 用户写"yes, but write to /tmp first",注释**到达 daemon 然后蒸发** ——
  用户以为自己说了,模型永远没听见。这正是**静默降级**的形状(Lesson 1300)。
  **Lesson 1329 — 只检查客户端的门禁证明的是"注释发出去了",不是"注释到了"。**
  客户端和 daemon 是两个系统,注释可以死在它们的边界上。两端都要有门禁,而且
  **谁都不能替谁作证**。本轮 TUI 门禁同时断言了 daemon 侧(prompter 带上注释、
  executor 把它追加进 tool_result),Java 侧另有一个走**真实往返**的测试。
  **Lesson 1330 — 一个"没有留言槽位"的批准分支就是一个静默丢弃。**
  字段"存在"不等于"被用上"(Lesson 1230 往上一层:approve 分支把**已经收到**的
  reason 丢了)。
  **Lesson 1331 — 机器的理由和用户的话是两件事,不能共用一个字段。**
  `reason` 是审计轨迹("TUI picked deny"),`comment` 是用户原话
  ("no — use the read-only tool")。合成一个字段,executor 就只能把样板话当成
  用户的话呈现给模型,或者逼用户自己敲样板话。
  实现:`PermissionResult.Allow` 与 `PermissionDecision` 各加一个**可选**分量,
  **旧的构造器全部保留**(`Allow(Map)` / `PermissionDecision(decision, reason)`),
  所以 15 个生产点 + ~40 个测试点的 `new Allow(input)` **一字不改**继续编译、
  继续是原来的意思。executor 用**一个** `appendApprovalNote(output, note)` 追加,
  队列路径和 sink 路径**共用**它(只走一条路的注释 = 只sometimes到达模型的注释)。
  客户端:Ink 里评论框是**输入框的一个模式**(卡片是 inline 的),`Tab` 开、
  `Ctrl+<键>` **装填**要发的决定、Enter 发、Esc **只取消不回答**(ask 仍 pending);
  **评论框开着的时候决定键被挂起**(否则打 "d" 会拒绝而不是写字),
  默认装填 **deny**(开评论框的人几乎都在说"不完全这样",而默认 allow 是
  **危险的那一侧**)。line mode 同契约(picker 本来就有 ↑/↓ 列表,更贴
  Claude Code)。两个 renderer 用**同一个** `permissionResponseParams` ——
  两个 renderer 不许手搓两种 wire 形状。
  **空评论是"省略"而不是 `""`** —— 没有评论的回复必须和 R388l 之前**逐字节相同**。
  门禁:`scripts/test/r388l-permission-comment.test.mjs`(19 例)+
  `JsonRpcPermissionPrompterR388lCommentTest`(11 例);
  变异电池 `scripts/test/r388l-mutate.mjs` **10/10 全部变红**(含**原始缺陷**
  本身:daemon 在 approve 分支丢掉注释)。
  **Lesson 1332 — 一个键是隐藏的模式就是用户用不了的模式。** 评论框在自己的
  header 里写明控制键,并且**发送前**就能看到装填的决定。
  **Lesson 1333 — 一个改错了位置的变异是伪装成"门禁弱"的空操作。**
  `String.replace` 用字符串 pattern 只换**第一处**,而 **10 个空格的缩进里
  含有 8 个空格的 pattern 作为子串** —— 所以变异改到了"评论模式里的 Tab
  空操作"而不是"打开评论框的 Tab",真身没被动,门禁当然还是绿的。
  正确做法:变异锚在 handler **做了什么**(`commentMode = true`),而不是它的
  条件文本;门禁的断言也要**有界**(取 comment-mode 块**之后**的那一段)。
  → 这是 Lesson 1322("在一大块里搜一个标签,可能搜到邻近构造的标签")的
  推论:**改错位置的变异会报告一个并不存在的门禁缺陷。**
  **本轮自己的新门禁第一遍是绿的,而既有门禁又抓出 4 个真缺陷** ——
  ① `keybindings.ts` 的和弦是**从 handler 推导**的(它扫 `input === "x"`
  在 Ctrl 窗口里),而 handler 写的是 `armDecision(box, input)`(一个裸
  `input`,扫描器看不见)→ help 会承诺 Ctrl+A/D 这些"注册表看不到绑定"的键;
  修法:handler 把和弦**显式写出来**,注册表再登记(带 `when`:"a permission
  comment box is open",和既有的 `d` 绑定一个形状)。
  ② `key.tab || input === "\t"` 让扫描器把 `"\t"` 当成**第二个**和弦,
  help 于是欠用户一个没人登记过的绑定 → 只用 `key.tab`。
  ③ InputBox 手写了 "Ctrl+A/T/P/U/D/N to change · Enter send · Esc cancel"
  → 组件注册表禁止手写键提示,文字改从 `componentKeys.ts` 来。
  ④ **注释里引用代码 = 代码**:注册表的扫描器读的是**原始源码**(含注释),
  两条解释性注释引用了它们描述的比较式,于是被读成两个多出来的"未绑定和弦"。
  **Lesson 1335 — 读原始源码的扫描器也会读你的注释。** 当扫描器是真相来源,
  代码周围的散文也是输入的一部分。
  **Lesson 1336 — 注册表看不见的和弦,help 就没法承诺。**
  注册表是**从 handler 推导**出来的,所以 handler 必须对它可读:把和弦显式
  写出来,让注册表去登记。
  变异电池 `scripts/test/r388l-mutate.mjs` **13/13 全部变红**(含**原始缺陷**
  本身:daemon 在 approve 分支丢掉注释;以及"Tab 检查长出字面量 `"\t"`"
  这个幽灵和弦)。
  **Lesson 1337 — 重新构建之后大小一模一样的 jar,就是没有重新构建的 jar。**
  shade 插件的"是否过期"判定把**旧构建配置**留下的产物留在了 `target/`,
  连着三次 `mvn package` 每次都只更新了 mtime,内容一动没动。破绽是
  `original-…jar`(shade **之前**的 jar)竟然和"shaded"那个一样大 —— 真正的
  shade 会让 jar 涨 ~57 MB,不可能一样大。**shaded jar 的产物名是
  `aethercode-cli-0.1.0-SNAPSHOT.jar`,不是 `…-shaded.jar`。**
  **Lesson 1338 — "BUILD SUCCESS" 不指名是哪一个产物。** 构建成功了,但被
  检查的文件和被发布的文件不是同一个。要验**内容**(`javap` 出 class,找只有
  新代码才有的字符串,这里是 `"user said"`),不能只看时间戳。
  Doc: `docs/R388l-permission-comment.md`。
- **R388m**(权限截止时间 + 一套宽度规则):三条契约,每条都关掉一个**读代码
  读出来的**缺陷(不是看屏幕看出来的)。**(1) 权限 ask 由 daemon 公布截止
  时间**(`timeoutMs` + `expiresAtMs`)。此前客户端只能**猜**超时,而猜错两个
  方向都致命:猜短了会在用户正要批准时把它拒掉,猜长了用户盯着一个 daemon
  已经解决掉的 prompt。**一个数,不是两个数** —— 客户端数的必须是 daemon 强制
  的那个。**(2) 倒计时必须真的拒绝**:一张写着 "auto-denies in 1:12" 然后又
  静坐五分钟的卡片是**装饰**,不是契约 —— 用户无法分辨这个倒计时有没有意义。
  所以客户端自己发 deny,并且:用 **ask 的身份**做守卫(用户在期间答了,不能
  误拒另一个 ask)、**回答时清掉定时器**(一个 ask 一个定时器)、卡片**自己
  走秒**(只在有截止时间时开 1Hz 定时器)。**(3)「没人能批准」是一句话**,
  而一句话有三个副本就是三句话:headless `--print`、line(非 TTY)、daemon
  (无 client)此前各写各的,而且**没有一个告诉模型"别重试"** —— 模型的默认
  反应就是再试一次,而对着权限墙重试每次都一样失败(症状:跑不完、
  `loopStops=0`、`errorRate=0.89`、`turnsCompleted=0`)。现在统一走
  `src/permissionDeadline.ts` 的 `nobodyCanApproveReason`,并且
  `permissionResponseParams` 新增可选 `reason` **覆盖**默认审计串,否则模型
  只看到 "line mode picked deny"。
  **(4) 一套宽度规则**:产品里曾有**三套** —— line input 按**单元**
  (CJK=2,光标要落对位置),而 `PanelBody.fitRow`、markdown 表格、system-prompt
  表格按**字符**。中文标题在 60 单元的面板里被当成 30 字符 → 实际占 60 单元
  → **冲出右边框**(这就是"对话框参差不齐"的成因)。现在统一到
  `src/cellWidth.ts` 的 `cellWidth`/`fitCells`/`padCells`/`maxCells`;
  所有**用户可控字符串**的列(`padEnd`)都换成 `padCells`。
  **Lesson 1339 — 用 `.length` 算出来的列宽,是**单位错了**的列宽。**
  终端是**单元**的网格,CJK 占 2 格。
  **Lesson 1340 — 只**显示**的倒计时不是契约。**
  **Lesson 1341 —「没人能批准」是一句话;一句话有三个副本就是三句话。**
  **Lesson 1342 — 共享工具函数可以带着它要消灭的那个缺陷。**
  `fitCells` 的**截断**分支是按单元的,**填充**分支却是 `plain.padEnd(w)`
  (按字符)—— 同一个函数、同一次提交里,一个对一个错。**每个分支都要查。**
  **Lesson 1343 —「文件乱码」在证明之前是对**读的人**的指控。**
  conhost 的输出一直是正确 UTF-8(`e2 8c ac` = `⌬`),mojibake 来自
  PowerShell 的 `Get-Content`。**读文件用 node,不要用 `Get-Content`。**
  **Lesson 1344 — 倒计时要**向下取整**。**向上取整会显示并不存在的时间
  ("0:01" 而实际是 0),用户按的键会迟到。
  **Lesson 1345 — 权限墙拒掉一次调用时,模型需要知道**两件事**:
  没人能批准,以及**不要重试**。少了第二条,重试循环就是必然结果。
  **Lesson 1346 — 契约检查要锚在**构造**上,不是锚在一个也出现在散文里的
  字符串上。** `[\s\S]{0,2000}?` 这种**邻近**正则:改个名就变红(重构不
  算缺陷),把 deny 挪到 1500 字符外的另一个函数里照样变绿(那才是缺陷)。
  改成**抽取那个 block** 再断言 block。
  **Lesson 1347 — 产品没错的时候,先怀疑仪器。** 这一轮的终端模拟器错了
  **三次**(没实现换行 / `ESC[nC` 越过末列不换行 / `ESC[nX` 扩展了行而不是
  裁剪到终端宽),每次都是仪器的问题;修好后:可见屏幕 30 行、maxCells=119、
  **0 行超过 120** —— R388j 的宽度契约本来就成立。
  **Lesson 1348 — 一个数,不是两个数。** 客户端数的截止时间必须**就是**
  daemon 强制的那一个;公布一个窗口、强制另一个,是客户端赢不了的赛跑。
  **Lesson 1349 — 一个要穿过每个调用点的参数,就是放错了位置的参数。**
  定时器表作为 `replyPermission` 的第 7 个位置参数,把每个调用点撑成
  9 行(prettier 展开),**并且**打破了 R388l 门禁锚在
  `replyPermission(client, ask, "allow"` 上的字符串 —— 一次**无害**的重构
  把门禁弄红了。这张表只有一个主人(权限流程),所以**模块级**才是诚实的
  作用域;React ref 反而要穿过一个模块级函数,毫无收益。
  **而且:当一次 reflow 把门禁弄红时,先问门禁钉的是"拼写"(Lesson 1233)
  还是"不变量"。** 本次门禁钉的确实是拼写,所以它对"更干净的重构"变红
  是**假警报** —— 该改的是**参数的位置**,不是删门禁。
  **Lesson 1350 — 重载(overload)也是一种"接线差异"。** 一个 override
  了**五参** `askPermission` 的 stub,不会被**六参**重载的调用命中。第一版
  R388m 加了 `askPermission(..., long timeoutMs)` 并让 prompter 直接调它,
  结果**每一个** stub 都被绕过:ask 无人应答,future 超时,测试看到的是
  **一条超时消息**而不是它要验的契约。这是 Lesson 1328 的形状 —— 共享的
  注册点让接线差异不可见;只不过这里的差异是**重载**,而**唯一的症状
  是一条超时消息**。修法:ask 仍然由**大家都会 override 的那一个方法**
  发出,截止时间通过一个**读后即清**的字段传进去(所以不会漏进下一次 ask)。
  **Lesson 1351 — 测试里的"超时消息"是**症状**,不是判决。**
  "ask 超时了"读起来像"被测代码太慢";实际上它意味着"这次调用去了 stub
  看不见的地方"。**读消息,然后问:到底调用的是哪一个方法。**
  **Lesson 1352 —"诚实"和"可演示"都是要求。** 一个只渲染出"这个功能
  诚实地不存在"的 demo,什么也没演示。demo 的合成 ask 现在带上了来自
  **那一个常量**的截止时间;而且它的等待窗口被**加长**了 —— 60 秒的上限
  比 120 秒的倒计时**短**,会把它正在展示的那个功能自己截断。
  Doc: `docs/R388m-permission-deadline-and-cell-width.md`。
- **R388n**(Claude Code 对标的四项:resume 选择器 / checkpoint 菜单 / 字面模式指示 /
  「Yes, and switch to auto mode」):四项里有**一项是真的后端** ——
  checkpoint 菜单。Claude Code 的六个 rewind 操作里,daemon 此前只实现了
  **一个**(`rewind`,只回滚对话);「Restore code」和「Summarize from here」
  **根本没有**。R388n 加了 `CodeCheckpointStore`(按**工具调用**推出的
  「本次会话写过哪些文件」,快照这些文件的**改前**内容)、`Compactor.
  summarizeNow`(**不受上下文窗口门槛约束** —— 用户显式要求必须总结)、
  `restoreConversationTo` / `summarizeAtCheckpoint`,以及三个 RPC
  (`checkpoints/list|restore|summarize`,stdio **和** HTTP 都接)。
  **(1) 序号和位置是两种地址。** 引擎会写好几种**用户没打**的
  `Role.USER` 消息(`session-anchor` / `compaction-side-note` /
  `transcript-trim-side-note` / `todo-ask-llm` / `user-decision-resume`),
  而既有的 `rewind(target)` 数的是**所有** `Role.USER`。所以压缩提示之后
  「回到第 3 轮」会落在提示上而不是用户的第三条消息 —— **功能看起来能用,
  实际上在破坏对话**。修法是**一条计数规则、一个地方**:
  `CodeCheckpointStore.userTurnIndices` / `isRealUserTurn`,生产者和
  消费者都走它;而**以 checkpoint 为锚**的两个操作**根本不重新推导**边界
  —— 菜单说的是「回到这一点」,这一点是**位置**,不是序号。
  **(2)「两者都恢复」是标志位,不是第三套实现。** 六个动作各自带
  `touchesCode` / `touchesConversation`,派发读**标志**。若为「都恢复」
  单独写一条分支,两半就会漂移:一边修了另一边不修,用户在同一个菜单的
  两个条目里得到不同的结果。scope 上线也是**一次请求**
  (`scope: code|conversation|both`)—— 两次请求意味着代码恢复成功、
  对话恢复失败,而用户被告知「done」。
  **(3) 快照必须在**轮次边界**取。** 工具跑完再取,取到的是「改后」,
  恢复等于没恢复;提示入账之前取,又不知道属于哪一轮。所以
  `QueryEngine` 加了 `setOnTurnBoundary` 钩子(预检压缩之后、提示入账
  之前触发)。它是**第二个 setter**,不是 `setOnUserPrompt` 的第二个参数 ——
  一个 setter 装两个东西,后装的会**静默顶掉**先装的。
  **(4) 恢复代码的三种结果各有一种。** 原来存在 → 写回内容;**本次会话
  建的** → **删掉**(写回空文件会在用户的树里留下一个 0 字节文件);
  **二进制** → **跳过并报告**(写回坏字节比不恢复更糟)。
  **(5) Esc Esc 是**第二次**。** Esc 已经是「关掉浮层 / 停掉运行 / 清掉
  队列」,抢走**第一次**会让每个面板都要按两次 Esc 才关得掉。规则:
  600ms 内的**第二次** Esc 开菜单,第一次照常走梯子。
  **(6) 字面模式指示。** `ACCEPT_TASK` 对没读过源码的人毫无意义,于是每个
  模式配一句人话(`⏸ manual mode on` / `⏵⏵ auto mode on` / …),
  **字形承载唯一要紧的事实**:`⏸` = 还会问,`⏵⏵` = 不会。
  **未知模式一律当「还会问」** —— 必须往安全的一边倒。
  **(7) 权限卡的「Yes, and switch to auto mode」。** 此前六个答案
  (A/T/P/U/D/N)**没有一个**改会话的权限模式;陷阱是 `P`/`U` **看起来**
  像:它们装的是**工具/目标**的规则,不是 `PermissionMode`。用户读
  「allow for this project」按 `P`,以为会话不再问了 —— 没有。
  现在是第五个编号答案 `[M]`,`mode = ACCEPT_TASK`。**模式走线上自己的
  字段**,并且 `setPermissionMode` 在 `permissionResponse` 之后**独立**发
  (不 chain):**审批不能依赖装饰性后续** —— 模式变更失败不能拖垮/搞挂
  用户已经批准的调用。`armedLabel` 现在按 decision+scope+**mode** 三者
  匹配:两个答案产生同一 decision 时,按 decision 查会找错。
  **编号是显式数据**(1..5),不是从数组顺序派生的 —— `t`/`y` 是同义词,
  派生会造出 6/7/8 这些不存在和弦。
  **(8) 决策键 handler 改成注册表驱动。** 键住在 `DECISION_KEYS`,但
  Ink 的 handler 是**手写 if 链** —— 同一批键的**第二份列表**。新的 `M`
  会住在注册表里(卡片能宣传它)而 if 链不知道它(按了没反应):
  **键看起来是活的,其实是死的**。
  **(9) 分支是**读文件**得到的,不是 spawn 子进程。** 五十行列表 × 一次
  `git` 子进程就是五十个进程;`GitBranchReader` 直接读 `.git/HEAD`,
  跟随 `.git` **文件**(worktree/submodule),按 git 目录缓存 2 秒。
  **detached HEAD / remote ref / tag 一律返回 null** —— **错的标签比没标签
  更糟**。
  **(10) 重命名不能**搬走** session。** `SessionStore.touch()` 会一并写
  `cwd`,而 session 列表已经在用它;拿它做重命名会把 session **改挂到
  另一个目录**,session 从它本来属于的项目里消失。所以 `setTitle` 只写
  **一列**。
  **Lesson 1355 — 两个答案产生**同一 decision** 就是两个答案。** 按
  outcome 查标签会找错(显示「allow once」而实际发的是「allow 并切模式」)。
  **Lesson 1356 — 宣传了却没接线的键,比不存在的键更糟。** 吃掉用户一次
  按键,并且教会 UI 会撒谎。
  **Lesson 1357 — 审批不得依赖装饰性后续。** chain 住 `setPermissionMode`
  会让模式变更失败拖垮/搞挂已批准的调用。
  **Lesson 1358 — test runner 的子进程若不清 `NODE_TEST_CONTEXT`,失败
  不会反映在退出码**(会永远「存活」);变异测试必须
  `delete env.NODE_TEST_CONTEXT`。
  **Lesson 1359 — 菜单项要写**操作**,写「标签」就检查不了。** 六个动作
  各自命名它**执行**什么,同一个字符串就不能被复用于两个操作。
  **Lesson 1360 —「两者都」是标志位,不是第三套实现。**
  **Lesson 1361 — 序号和位置是两种地址;重新推导自己边界的恢复,是可能
  落在别处的恢复。**
  **Lesson 1362 — 快捷键不能抢走它共享的那个键的含义。**
  **Lesson 1363 — 「必须包含这段调用」的检查若读**原始**源码,被注释掉
  的调用也能满足它。** 读**剥掉注释**的源码。本轮变异测试正是靠这条
  抓到门禁自己的缺陷:注释掉 `onTurnBoundary.accept(...)` 之后门禁仍然绿。
  Doc: `docs/R388n-claude-code-parity.md`。
- **R388o**(TUI 整体渲染:框会变、位置会动、输入一变整页都在动):用户报的
  三个症状 —— 顶部**十几个重复的 header**、输入框**右边框被切掉**、状态栏
  **折行** —— **没有一个**是它看起来的原因,而且有**两个**独立的成因。
  **(A) 宽度溢出 → 十几个 header。** 状态栏右侧那一格带着 `flexShrink={0}`
  (**永远不缩**),在 80 列的终端里整行是 **93** 格(超 13 格)。**超宽的行会被
  终端折行** → 帧多出一行 → 帧比 `stdout.rows` 高 → Ink 切到
  **`clearTerminal` 路径**(`ESC[2J ESC[3J ESC[H`) → **经典 Windows 控制台
  不认 `ESC[2J`** → 每次重绘都是**追加**而不是替换 → **十几个 header**。
  **`ESC[2J` 就是全部的故事**:认它的终端只画一帧,不认的终端把帧叠起来。
  **(B) flex basis 挤压 → header 整个不见(这才是真正难的那个)。**
  **把 root 钉在终端行数上是必要的,但**不充分**。Yoga 给 flex item 的
  **base size = 它的内容高度**,而 flex item **只在容器溢出时才缩**。于是
  比终端高的 transcript **不会自己裁剪** —— 它**抢走**兄弟的行,把 chrome
  **挤掉**。实测(Yoga 树 dump,100×30,12 轮 transcript):header 的外框算出来
  **只有 1 行**,品牌行和 cwd 目录行都算成 **height 0**(被挤没了),输入框只剩
  **上边框**。用户看到的就是「本该是 header 的位置只剩一条横线」+
  「画了一半的输入框」。
  **修法是一条 flex-basis 链**:transcript 的列 `flexBasis={0}` +
  `minHeight={0}`(base size 归零,长进 chrome 让出来的行),
  chrome(header / 输入框 / 状态栏)`flexShrink={0}`(不管 transcript 多高都
  保住自己的行)。修完同样的 dump:header 3 行(top=0/1/3),transcript 26 行
  (top=4)。
  **(B2) 八个改动里**只有**一个**是**承重**的。** 逐个删掉再渲染一帧来量:
  删掉 **Scrollback 自己那一列的 `flexBasis={0}`** → **BROKEN**(输入框没了
  下边框);删 `minHeight={0}`、删两处 `overflow="hidden"`、删宽度表达式、
  删行预算、删 header 的 `flexShrink={0}` → **全都无影响**。其余七个是
  **便宜的保险**,留着;但**门禁的变异必须锚在承重的那一个上**。
  **(B3) 第一轮二分是**错的**:结论说「`flexBasis={0}` 删掉也没事」。**
  原因是那个正则命中了**文件自己写的注释**里的 `flexBasis={0}` ——
  **每一次「删除」都是空操作**,量的一直是修好的代码。还有两处同源的错:
  一个变体的锚点写的是 `paddingRight={rightPad}` 而文件里是
  `paddingRight={leftPad}`(于是「HEAD + 修复」那几轮全都等于「HEAD 原样」);
  另一个变体在**测 header** 时 **Scrollback 还停在上一轮的已变异状态**,
  量到的其实是 Scrollback。
  → **Lesson 1380 — 没有生效的变异,和「这个改动不重要」是无法区分的。**
  每次「删除」都必须**回读文件**确认,每个变体都必须**从恢复后的基线开始**。
  **(C) 窄终端要**丢项**,不要**挤**。** 40 列时 header 的状态条是 64 格,
  模型名被切成两半(`⌬MiniM · AS⏸ manual`)。现在 header 和状态栏都按
  **优先级**丢右侧的项(header: elapsed → session → ctx;状态栏: jar →
  cost → out → in → ctx),**永不丢**的是模型、模式徽章、状态标签、连接点。
  被**丢**的项是不存在,被**挤**的项是**错的**。
  **(D) 挤压不等于截断。** 第一版给状态栏右侧加了 `flexShrink={1}` ——
  Ink 缩的是**盒子**,里面的 Text 节点**互相重叠**:
  `jaaethercode-cli-0.1.0-SNAP`。右侧保持**自然宽度**,唯一能安全缩短的
  是 jar 名,而且是**提前**按**量出来的**预算截断的。**估出来的**预算错了
  8 格,行照样溢出,而且**一声不吭**。
  **(D2) 但真正让状态栏溢出的**不是** `flexShrink`。** 逐个关掉再量:
  关掉「jar 名截断」→ **溢出**(40 列里 71 格);关掉「右侧永不缩」→ **正常**;
  两个都关 → **溢出**。**溢出的是 jar 名的**长度**,修法是**提前**按量出来
  的预算把它截短。名字截短之后,盒子的自然宽度**总是**放得下,
  「能不能缩」根本无关。**原来归咎于 `flexShrink` 是错的。**
  → **Lesson 1375** 的另一个用法:**当一个变异「没让门禁变红」时,先量它
  到底是不是缺陷;是缺陷就修门禁,不是缺陷就**把变异删掉**,而不是把门禁
  拧到同意自己。**
  **(E) flex 子节点上的固定 `height` 会**抢走兄弟的行**。** 第一版给
  transcript 的内容列加了 `height={budget}`:实测 30 行的终端里输入框和
  状态栏**整行消失**。所以内容列**不设高度**,裁剪来自
  `overflow="hidden"` + flex 已经算好的列宽。
  **(F) 终端尺寸只有一个出处。** 新模块 `src/terminalGeometry.ts`:
  `terminalSize()` / `transcriptRows()` / `fitCells()`。旧代码在**四个**
  地方问终端,给了**四个**不同的兜底(120、80、裸的
  `process.stdout.columns`、以及「调用方给什么就用什么」)—— 而 **120 比
  多数终端都宽**,于是那个「安全」的兜底**正是**溢出的来源。兜底改成
  **100**。
  **(G) 组件问 `process.stdout` 拿宽度,在**任何**不是 `process.stdout` 的
  渲染目标里都是错的。** `InputBox` 自己去问终端,于是测试渲染器(宽度 40)
  里画出了 **99 格**宽的输入框。宽度现在是一个 **prop**
  (`width={cols}`),兜底才问终端。
  **(H) 宽字符表只有一份。** `terminalGeometry.ts` 的第一版**自己抄**了
  一份 East-Asian-Wide 表(而且已经和 `cellWidth.ts` 的不一致)—— 这正是
  R380 的主题。现在它 **import** `cellWidth.ts`,门禁 pin 住「只有一份」。
  **(I) 根节点现在钉在终端的行数上**(`height={rows}`),帧永远是终端那么大,
  Ink 永远走「原地重绘」路径。
  门禁 `scripts/test/r388o-geometry.test.mjs` **15/15**:宽度 40–160、
  高度 12–50、输入变长(含**换行**)帧高不变、状态栏不折行、状态标签不被裁、宽终端状态栏
  全显、header 身份不被裁、宽终端 header 全显、输入框每行都有左右边框、
  **长 transcript 下 chrome 仍然存活**、**transcript 的 flex 链不能挤掉
  chrome**、**transcript 的行预算有界**、**状态栏各项不重叠**、
  **输入框最多显示 `INPUT_MAX_LINES` 行**、宽字符表只有一份。
  它**测量**真实组件(Header/StatusBar/InputBox/
  **Scrollback**)渲染出来的帧,用 `r388j-render-frame.mjs` 那套**忠实终端
  模型**重建屏幕;并且**从 `src/tui.tsx` 里读出** `transcriptBudget` 表达式和
  `<Scrollback height={…}>` 的用法(`new Function` 求值),所以对产品里预算
  的变异是**看得见的**。
  变异测试 `scripts/test/r388o-geometry-mutation.test.mjs` **8/8**:八种
  变异(状态栏右侧开始缩、状态栏不丢项、header 不丢项、**jar 名不截断**、
  transcript 预算回到 1000、输入框高度上限被去掉、**Scrollback 的 flex
  basis 丢掉零**、**输入框不再用传进来的宽度**)全部让门禁**变红**。
  ★ 八个锚点里有**两个**曾经命中**注释**而不是代码(`flexBasis={0}` 在
  `Scrollback.tsx` 的注释里也写着),于是「变异生效了但门禁是绿的」——
  **没有生效的变异,和「这个改动不重要」是无法区分的**(Lesson 1380)。
  另有门禁 `scripts/test/r388o-console.test.mjs` **2/2**:在**真实
  conhost** 里跑**发布的那份 bundle**,断言 `ESC[2J` 计数 ≤ 1、header 在、
  输入框**右边框没被切**、状态栏在。
  真实 bundle(发布的那一份)在真实 ConPTY 下:**`ESC[2J` 计数 1**、输入框
  **四角都在**(`↵]`)、状态栏**一行**、header**完整**。
  **Lesson 1364 — 症状的形状不是它的成因。** 用户说「页面在动」,帧的
  **高度**从来不是问题;是**宽度**,然后是**flex 链**。先量,再推。
  **Lesson 1365 — 门禁的**覆盖范围**是它契约的一部分。** 只测 80/100/120
  列的门禁,看不见 40 列下的溢出,而产品确实在那里溢出。
  **Lesson 1366 — 「必要」的修复不因此就「充分」。** 把 root 钉在终端行数上
  是对的,但它**没有**修好消失的 header。「帧放得下」和「chrome 活得下来」是
  **两个**契约,需要**两个**检查。
  **Lesson 1367 — flex 子节点上的固定 `height` 会抢走兄弟的行。**
  **Lesson 1368 — 挤压不是截断。** `flexShrink` 让 Ink 把盒子里的 Text
  节点**重叠**;要缩短**文本**,预算还得是**量出来的**。
  **Lesson 1369 — 估出来的预算是一次静默的溢出。**
  **Lesson 1370 — 窄终端丢项,不挤项。**
  **Lesson 1371 — 一个渲染了崩溃页的探针,量的是崩溃页。** 探针的 stdin
  是管道,`useInput` 抛异常,Ink 把**错误页**当帧渲染;门禁于是把
  「状态栏不见了」读成了缺陷。
  **Lesson 1372 — 探针不能复现它要测的缺陷。** 探针没有传宽度,组件
  于是自己去问终端 —— 正是本轮要修的那个 bug。
  **Lesson 1373 — 穿过 junction 的路径会解析回原处。** 变异测试的副本放在
  OS 临时目录里:门禁用 `dirname(import.meta.url)/../..` 算自己的根,放在
  `<pkg>/node_modules/` 下的副本那条路径**穿过 junction**,**解析回原来的
  树** —— 探针导入的是**原始的** `StatusBar.tsx`,变异**根本没在门禁面前**。
  于是六个变异全部「门禁是绿的」,而那个绿**什么也不证明**。副本现在放在
  OS 临时目录里,并且门禁会**报告**它读的是哪棵树。
  **Lesson 1374 — 测量模型必须知道它所测的那个量。** `reconstructScreen`
  原本没有宽度概念,超宽的行被**默默吞掉**,于是一个 60 格的规则在 40 列
  的终端里看起来**完全正常** —— 而真实终端会把它**折行**,多出一行。
  模型现在会**折行**,门禁也直接量**帧自己的行宽**(折行之前的)。
  **Lesson 1375 — 复现不了缺陷的变异不是变异。** 第一版的变异测试断言
  「把规则改成固定 60 格会让门禁变红」—— 它**没有**变红,而**本来就不该**:
  规则是 Yoga 已经定好宽度的 Box 里的 `<Text>`,而 `<Text>` **会折行**,
  60 格的规则在 80 列的盒子里只占**一行**的 60 格,从来不溢出。真正的
  溢出一直是那个 `flexShrink={0}` 的右侧盒子。断言一个**从来没坏过**的
  改动会让门禁变红,是**噪音**,它盖住的是真信号。
  **Lesson 1376 — 探针不能**镜像**产品。** 探针现在渲染**真实组件**、
  按**真实的树**布局,并且从 `src/tui.tsx` **读出**产品自己的表达式。
  **Lesson 1377 — Yoga 的 base size 就是内容的高度。** flex item 的 base
  size 是它内容的高度,所以一个高的 transcript **不会自己裁剪** —— 它从兄弟
  那里**抢行**。让内容让位的链是 `flexBasis={0}` + `minHeight={0}`。
  **Lesson 1378 — 一个问 `process.stdout` 拿尺寸的组件,在任何不是
  `process.stdout` 的渲染目标里都是错的。** 宽度是调用方**已经知道**的事实,
  把它当 prop 传下去。
  **Lesson 1379 — 把布局树 dump 出来,不要靠推理。** 十来轮「高度是好的 /
  宽度是坏的」的推理**完全漏掉**了 flex-basis 那个成因;三十行 Yoga dump
  一次就找到了。
  **Lesson 1380 — 没有生效的变异,和「这个改动不重要」是无法区分的。**
  `flexBasis={0}` 的删除正则命中了**注释**里的那一份,每一轮「删除」都是
  空操作,量的一直是修好的代码 —— 于是得出了「这个承重改动无所谓」的错误
  结论。**每次「删除」都要回读文件确认;每个变体都要从恢复后的基线开始。**
  **Lesson 1381 — 不承重的防御性 prop 可以留,但**门禁**必须锚在承重的那
  一个上。** 锚在不承重的 prop 上,门禁会永远绿,并且什么也不证明。
  Doc: `docs/R388o-terminal-geometry.md`。

- **R388p**(rewind 菜单:列表装不下、↓ 是死键、两个 summarize 读起来一样、
  后端的 checkpoint store **无界增长**):四个缺陷,全部**先量再改**。
  **(A) 列表没有窗口。** 实测 40 个 checkpoint 渲染出 **53 帧行**(40 行终端装不下),
  而且**选中项也可能被挤出屏幕**。现在列表有窗口(新模块
  `src/listWindow.ts`:`listWindow()` + `moveSelection()`),
  并且菜单**说出**「上面还有 N 个 / 下面还有 N 个」——**静默的截断看起来像列表到头了**。
  修完:40 个 checkpoint → **22 帧行 / 8 行可见**。
  **(B) ↓ 键是死键。** 菜单**开在最新的那一条**(index = length-1),而旧代码
  `Math.min(checkpoints.length - 1, i + 1)` **夹住**它 —— 所以**打开后第一次按 ↓
  什么都不发生**。实测:连按 3 次 ↓,标记仍在 `▶ #40`。
  → **Lesson 1383 — 一个什么都不做的键,比一个不存在的键更糟。** 用户分不清
  「这条不适用」和「这里坏了」,于是不再试这个功能。列表选择必须**回绕**:
  顶部按 ↑ 到最新,底部按 ↓ 到最旧,两个方向**永远有意义**。
  **(C) 两个 summarize 读起来一模一样** —— 而我**第一次改错了**。
  两个条目原本共用同一句 blurb。我第一版按菜单的**名字**推断它们是**相反**的
  操作("from" 留尾巴 / "up_to" 留头),并把它写进代码和门禁。
  **读引擎的源码才发现是反的**:`summarizeAtTranscriptIndex` 里
  `int split = keepAfter ? boundaryIndex : boundaryIndex + 1;`,
  注释明说 **「the head is what gets summarised; the tail is what survives」**
  —— **两个动作都总结头部、保留尾部**,唯一的差别是**分界线落在那条消息之前还是之后**
  (`up_to` 把那条消息本身也折进总结)。于是 blurb 改成
  「summarize everything BEFORE this point, keep what follows」/
  「summarize up to AND INCLUDING this point, keep what follows」。
  → **Lesson 1382 — 对另一个系统行为的描述是**主张**,而主张不能自证。**
  门禁现在**读引擎自己的分界规则**和**菜单自己的 blurb**,检查两者一致。
  **钉住一个「故事」而不是「行为」的门禁,是让代码去说谎来迎合门禁。**
  **(D) 后端的 store 无界 —— 这条不是 UI 问题。** `CodeCheckpointStore` 用一个
  裸的 `LinkedHashMap` 存**全部** checkpoint,而**每个 checkpoint 存的是会话
  **至今碰过的每个文件的完整内容副本**。于是内存是
  **turns × 碰过的文件数 × 文件大小** —— **随会话长度平方增长**,每一轮都更糟。
  长会话会把堆撑爆,daemon 最后死于 `OutOfMemoryError`,而用户**看不到任何
  可以行动的现象**。现在 `MAX_CHECKPOINTS = 64`,**FIFO 淘汰**(旧的先走 —— 用户
  要回退的是最近的),淘汰数**上到线上**(`checkpoints/list` → `evicted`),菜单
  **说出来** —— 一份从「point 40」开始的列表,看起来像 daemon 丢了历史。
  门禁 `scripts/test/r388p-checkpoint-menu.test.mjs` **14/14**:列表装得下、
  帧不随列表增长、**选中项永远在屏幕上**、菜单说出藏了多少、**↓ 不是死键**、
  两个方向相反地移动、**回绕**、两个 summarize 读起来不同、blurb **与引擎一致**、
  **引擎真的保留尾部**、store **有界**、`listWindow` 保证选中可见、
  **空列表**、`moveSelection` 回绕。
  ★ 探针**渲染真实组件并发送真实按键** —— 缺陷 2 在静态渲染里**根本看不见**。
  ★ **Ink 在 'readable' 事件上读输入**:它的 `App.js` 做
  `stdin.on('readable', handleReadable)` 然后
  `while ((chunk = stdin.read()) !== null)`。所以假 stdin 必须**缓冲**字节并从
  `read()` **交还**;发 `'data'` **完全没用** —— Ink 根本不听它。一个发
  `'data'` 的探针量的是「按键不工作的组件」,然后把**组件的按键**报成坏的。
  ★ 而且 `read()` 必须在**构造之后**覆盖 —— `Writable` 原型上有自己的
  `read()`,对象字面量里的方法会被**原型遮蔽**,Ink 拿到的是原型那个
  (返回 `null`,什么都收不到)。
  变异测试 `scripts/test/r388p-checkpoint-menu-mutation.test.mjs` **7/7**:
  列表不设窗口、选中项可以跑出窗口、↓ 回到夹住、↑ 回到夹住、菜单不说藏了多少、
  两个 summarize 读起来一样、store 的上限被去掉 —— 全部让门禁**变红**。
  每个变异**改完回读文件**,断言目标文本**已经不在**(否则量的是没被改过的代码);
  副本放 **OS 临时目录**(junction 会解析回原树)。
  **Lesson 1384 — 假 stdin 要实现**读**的那一侧,不是写的那一侧。**
  **Lesson 1385 — 「列表有界」是关于**行**的主张,不是关于**帧**的主张。**
  加了窗口之后,短列表的帧反而**多两行**(「上面还有 N 个 / 下面还有 N 个」两行标记) ——
  第一版门禁量的是帧,于是对着**正确的代码**报红。
  **Lesson 1386 — 无界的快照 store 是平方级泄漏,而且它不是 UI 缺陷。**
  上限属于 **store**,不属于渲染器;被丢掉的**数量**必须**到达用户**。
  **Lesson 1387 — 固定延时的探针测的是「机器够不够快」,不是产品。**
  R388o 的 console 门禁(真实 bundle 跑在真实 conhost 里)在这一轮**红了**,
  断言是「the bundle produced no output at all」—— 而 bundle **一个字节没改**,
  **直接跑**时渲染完全正常。根因:shim 用 `setTimeout(exit, 4000)` 决定何时退出,
  而 `runTui` 是 **`await client.request("ping")` 之后才 `render()`** ——
  **Ink 在 daemon 回答之前不画第一帧**,冷启动的 JVM 比 4000ms 慢,于是进程在
  **第一帧之前**就退出了,门禁量到的是**空屏**。实测:4000ms → **0 字节**;
  20000ms → **55738 字节**。差别**不是**修复,是 **daemon 起来没有**。
  现在 shim **监视 stdout,看见第一帧就退出**(用**字节数**当信号,conhost 自己的
  启动清屏只有几个字节),45s 兜底。
  ★ 改完之后**重新证明门禁还能变红**:把 bundle 换成**什么都不渲染**的 stub,
  门禁必须**变红** —— 它确实红了。「等久一点」很容易把门禁改成**空洞通过**。
  **Lesson 1388 — 钉住一个「故事」而不是「行为」的门禁,会让代码去说谎来迎合它。**
  (Lesson 1382 的重述,因为它让本轮**先改错了一次**。) 两个 summarize 的第一版修法
  断言它们是**相反**的操作 —— 那是按菜单的**名字**推的,不是读 daemon 推的。
  引擎在**两个**动作里都是**总结头部、保留尾部**。
  Doc: `docs/R388p-checkpoint-window.md`。


- **R388q** (the file-changes card — the field name was the bug):
  用户给了桌面端 end-of-turn 卡的截图,要求「TUI 和这个框展示类似,大差不差,
  不要随便几个线条就给糊弄过去了」。目标形态:
  `╭────────────────────────────────────────────────────────────────╮`
  `│ ⊕  已编辑 19 个文件  +2235 -36   │  查看文件        [撤销] [审查]   │`
  `╰────────────────────────────────────────────────────────────────╯`
  —— 七个组成部分**每一个都带信息**:独立格的图标 / **粗体标题(文件数是头条)** /
  **绿 `+N` 红 `-N`**(卡里唯一承载语义的两种颜色) / 分隔线 / 暗色链接 / 两个带框按钮。
  **根因不是样式,是字段名。** daemon 的 `eventToMap` 发的是
  `tool_use_start` → `{type,id,name,input}`、`tool_result` → `{type,id,content,isError}`;
  而 **Ink 渲染器读的是 `ev.args` / `ev.result`** —— daemon **从不发这两个字段**。
  所以 **Ink 的每一张工具卡都是空盒子**:没有路径、没有参数、没有结果、没有 diff 计数。
  (line 渲染器 `line.ts` 读的是 `ev.input`,所以只有 Ink 这条路坏了。)
  实测:把 daemon 的真实事件喂给真实 `ToolCard`,渲染出来是
  `│ - ✎ file_write  13ms  ·  Tab: collapse  ·  d: details │` —— 一个近乎空的盒子。
  现在:新增 `src/fileChanges.ts`(纯 TS,门禁可 import)——
  `countLines` / `diffStatsFor` / `fileChangeFor` / `summarizeFileChanges`;
  新增 `src/components/FileChangesCard.tsx`(`borderStyle="round"` 圆角框);
  `Scrollback.tsx` 把**连续**的文件变更 turn 合成**一张卡**;
  `tui.tsx` 改成 `ev.input ?? ev.args` / `ev.content ?? ev.result`(两种拼写都收)。
  ★ **diff 计数在客户端从 tool 的 input map 算**,不改 daemon:daemon 的
  `ToolWidgets.DiffStats` 服务的是 **line 渲染器的审批 widget**;Ink 已经收得到
  input 字段(`file_write.content` = 整个新文件,`file_edit.old_string/new_string`
  = 删/增)。计数**来自工具当时的输入**,不是重新读磁盘上的当前文件。
  ★ **19 个文件 = 1 张卡**,不是 19 张卡 —— 19 张卡既回答不了「这回合改了什么」,
  又是一片噪音;per-file 明细放展开态。
  ★ **连续的**文件变更 turn 合并一组;中间的 bash 等**非文件 turn 切断**分组
  (否则会静默合并两边的写入)。
  门禁 `scripts/test/r388q-file-changes.test.mjs` **13/13** ——
  ★ **门禁渲染真实组件并量它的形状**(不是 grep):grep `borderStyle="round"`
  只证明**源码里有这个字符串**,不证明**终端里画出来是什么**。
  量的七件事:七个组成部分都在 / 边框是圆角 / **8 个宽度下卡片都是 3 行** /
  **9 个宽度下每一行的 cell 数都等于边框的**(不溢出) /
  **9 个宽度下计数从不被截断** / 0 个文件时**什么都不渲染** /
  **1、3、19 个文件都只出 1 张卡** / 展开态列出每个文件 /
  渲染器读的是 daemon 的**真字段名**(门禁**两侧都钉**:daemon 的
  `r.put("input", …)` 链**和**渲染器的读法 —— 任一侧改名门禁就红,而不是卡片变空) /
  计数来自工具自己的 input / 空文件是 0 行 / Scrollback 的分组被非文件 turn 切断。
  ★ **门禁的测量也是按 cell 的**,不是按字符 —— 一个按字符计的门禁**看不见溢出**。
  变异测试 `scripts/test/r388q-file-changes-mutation.test.mjs` **12/12**:
  方角边框、删掉 `-N`、删掉 `+N`、删掉链接、删掉撤销、删掉审查、删掉分隔线、
  删掉标题、预算改回按**字符**算、渲染器改回读 `ev.args`、空文件又算 1 行、
  分组不再被非文件 turn 切断 —— 全部让门禁**变红**;并且断言**红的原因是对的**
  (输出里必须点名那条断言,而不是探针崩了)。
  ★ 三个实测出来的缺陷:
  **(A) 终端无法内联带边框的 Box** —— 带 `borderStyle` 的 Box 占**上下两行**,
  所以桌面端那种「两个带框按钮并排」在终端里**做不到**:卡片被撑成 4 行。
  → 动作改成**单行括号标签** `[撤销 u]`(本 app 已有的写法:权限卡写 `1 [A] allow…`),
  卡片回到 **3 行**(边框 / 内容 / 边框)。
  **(B) 宽度预算按**字符**算 —— 标题 `已编辑 19 个文件` 是 **10 个字符但 15 个 cell**,
  5 个 cell 的误差让行溢出、Ink 换行、**计数被截成 `-1`**。
  → 预算全部改用 `cellWidth`(R388m 的**唯一**宽度规则),并按**优先级**丢项:
  先丢动作、再丢链接、最后才动标题尾巴 —— **计数永远不截**(它就是答案)。
  **(C) 窄宽度下链接丢得太晚**,导致行换行、卡片变 4 行 —— 同 (B) 的根因。
  实测 11 个宽度(96/80/60/50/45/40/35/30/24):**每个宽度都是 3 行,
  每行的 cell 数都等于边框的(mismatched=0),`-14` 全程存活**。
  ★ 探针的 bundle 必须**自带 ink**(`nodePaths` 指向真 `node_modules`),
  因为 Ink 需要 ESM(打成 CJS 会在它自己的 `require("assert")` 上死);
  但**全打包的 ESM 产物在运行时**又会挂在「Dynamic require of assert is not supported」
  —— esbuild 把 `require` 改成了桩。解法是官方那行 interop shim:
  `banner: { js: "import { createRequire as __cr } from 'node:module';const require = __cr(import.meta.url);" }`。
  ★ **源码里的 ESC 转义字节是隐形的** —— 帧边界是原始流里最后一个 `ESC[2K`,
  而第一版门禁把它写成**字面字节**,被编辑器/格式化器/复制粘贴吃掉,文件里只剩
  `[2K` 三个字符 → 边界永远匹配不上 → 每次测量量的都是**累积流**。
  现在写成 `\u001b`。
  **Lesson 1390 — 客户端自己解析 wire 字段,就等于自己写一个解析器,而它一定是错的。**
  Ink 渲染器**自己发明**了 `args`/`result` 两个字段名,daemon 发的是
  `input`/`content`。**没有任何东西大声失败**:卡片就是空着。
  **一个服务器从不发的字段名,是一次无声的、彻底的信息丢失。**
  **Lesson 1391 — 终端无法内联带边框的 Box。** 带边框的 Ink Box 占两行,
  所以「行内一个带框按钮」不是样式选择,是**做不到**。
  **把桌面端的部件搬进终端之前,先问终端的原语到底能做什么。**
  **Lesson 1392 — 按**字符**量的宽度预算,就是**错的**宽度预算。**
  CJK 文本会打穿每一个 `String.length` 预算。app 只有一个宽度规则(`cellWidth`),
  预算用它 —— **门禁也得用**,否则门禁同样看不见这个缺陷。
  **Lesson 1393 — 计数就是答案,所以计数是**活下来**的那个。**
  装不下时按**优先级**丢:动作 → 链接 → 标题尾巴;**截断标题的布局比丢掉装饰更糟**。
  **Lesson 1394 — 格式化器的 reflow 会静默打断门禁的锚点。**
  本轮 prettier 重排了卡片和两个门禁;变异锚点是**精确空白**字符串,
  reflow 打断一个 → 变异**不生效** → 量的是没被改过的代码 → 报「门禁没有牙齿」
  —— 而那是关于**变异**的陈述,不是关于门禁的。格式化后**重新验证**了 12 个锚点
  (全部仍然唯一),而且变异助手现在**自己**断言唯一性。(R376 的教训第二次落地。)
  **Lesson 1395 — 挂在构建错误上的门禁,是**因为错误的原因**红。**
  沙箱副本必须带上**整个 `src/`**(卡片 import `../theme.js` 和 `../cellWidth.js`)
  和**同级的 Java 树**(门禁要读 daemon 自己的 map),否则探针死在缺文件上 ——
  而「红」会意味着「脚手架坏了」,不是「断言抓到了缺陷」。
  最后一条变异测试因此断言:红的输出里**必须点名**那条失败的断言。
  ★ **变异门禁抓到了一个**空洞断言** —— 这正是它存在的理由。**
  第一次跑变异门禁是 **11/12**:删掉**分隔线**的那个变异让整个门禁**保持绿**。
  原因:「卡片有分隔线」写的是 `assert.match(row, /│/)`,而 `row` 是**连着边框列**的
  内容行 —— 卡片自己的框在每一行的**两端**都画了 `│`。于是这条断言是被**边框**满足的,
  分隔线删掉它照样绿。★ **一个 LOOKUP 能满足的检查,根本不是检查**(R381 的 Lesson 1217
  换了新衣服):这里的「lookup」就是**边框本身**。
  修法:量**内部**(去掉边框列),并且**按位置**断言分隔线 —— 它必须在**计数之后**、
  **链接之前**,这才是「计数和动作之间的分隔线」的意思。边框那两根在行两端的 `│`
  **满足不了一个位置断言**。
  ★ **绿的门禁不是证据。被证明会红的门禁才是。**
  **Lesson 1396 — 边框可以满足一条关于它自己**内容**的断言。**
  Doc: `docs/R388q-file-changes-card.md`.

- **R388r** (the card's advertised keys must DO something — and the gate had NO teeth):
  R388q 的文件变更卡广告了三个动作 `查看文件 f` / `[撤销 u]` / `[审查 r]`,
  **三个都不做任何事**。用户拍板语义:**撤销 = 打开回溯菜单**、**审查 = 展开文件清单**。
  两个独立缺陷:`Scrollback` **没传任何回调**(卡片的 `onUndo`/`onReview` 是 undefined);
  卡片的 `focused` 是**内部 `useState(false)`**,**从来没有任何东西把它设为 true** → key handler 是死代码。
  ★ **实测:Ink 的 `useInput` 把按键送给**每一个** mounted hook** —— 探针输出
  `["text:d","cmd:d"]`。所以**裸字母命令在用户打字时也会触发**(app 现有的 `d` 键
  就是这样)。→ 卡片键必须是**命令模式键**:**仅当 prompt 为空时生效**。
  (app 的 `d` 键碰撞是**既有**问题,本轮**不复制**它,也**不修**它。)
  落盘:新增 `src/fileCardActions.ts`(纯 TS)—— `FILE_CARD_ACTIONS` /
  `FILE_CARD_ACTION_INFO`(卡片的标签、app 的绑定、门禁**读同一张表**)/ `fileCardActionFor` /
  ★ **`fileCardEffect` / `fileCardEffectFor`**;卡片改成**纯展示**(删掉自己的 stdin 监听
  和内部 focus state,`focused`/`actionsLive` 变成 prop,不能触发的动作**变暗**);
  `Scrollback.tsx` 接线;`tui.tsx` 加 `focusedFileCardTurnId`(用共享规则) + 三个动作函数;
  `keybindings.ts` 加三条 registry 条目。
  ★ **语义是一个**值**,不是一次 grep** —— app 的 `useInput` handler **没法单独 mount**,
  所以第一版门禁只能 grep 源码,而 grep 不是检查(见下)。于是语义被提到纯模块里:
  `FileCardEffect = {kind:"toggleFiles"|"openRewind"|"none"}`,app 变成**翻译器**
  (`applyFileCardEffect` 一个地方把 effect 变成 dispatch),**键盘和卡片自己的回调都走它**
  → 卡的键和卡的按钮不可能含义不同。
  ★ **撤销只开菜单,不猜回退到哪个点** —— daemon 的 restore 是 **checkpoint 粒度**
  (一批文件 + 一段对话),卡片是 **turn 粒度**;所以让用户自己选(和 `Esc Esc` 同一条路)。
  ★★ **本轮真正的发现:变异门禁是**空的**,而且它「证明」自己有牙齿。**
  第一版变异门禁把源码复制到临时沙箱再改,但**沙箱没有 `node_modules`**,
  而门禁的探针要 bundle Ink 和 React。探针构建器**硬编码**了
  `nodePaths: [join(ROOT, "node_modules")]` —— 那是**沙箱**的,不存在 →
  探针死在 `Could not resolve "ink"` → **每个变异都红了,红在构建错误上**。
  ★ **挂在构建错误上的门禁,会对**任何**改动变红,包括正确的改动。它不是有牙齿,
  它是有一根绊线。** R388q 的门禁早就解决了这件事(读 `process.env.R388Q_NODE_PATHS`,
  由调用方把**真**树的路径交过来);R388r **抄了机制,没抄修法**。
  ★★ **修好探针之后,9 个变异里有 5 个让门禁**保持绿** —— 构建失败**掩盖**了断言的真实状态。**
  绿的那 5 个:Scrollback 不传 undo 回调 / 撤销不再开回溯菜单 / 审查不再切换清单 /
  卡片自己留一份标签 / Scrollback 自己留一份分组规则 —— **全都是同一个形状:
  一条「字符串在文件里」的**存在性**检查,而那个字符串**同时满足别的检查**
  (比如 grep `openPanel", id: "checkpoints"` **也被 `Esc Esc` 的 handler 满足**)。
  ★ **一个 LOOKUP 能满足的检查,根本不是检查**(Lesson 1217 又一次落地)。
  修法:**断言值**,并且**调用**被测代码 —— 语义变成值(`fileCardEffect`)、
  app 的翻译被**双向**钉住、Scrollback 的接线按**接线**查(不是按 prop 名查)、
  卡片和 app 的分组**跑同一批 turn 然后对比**(为此 `groupTurns` / `fileChangeOf`
  必须**导出**,让探针**调用**它们而不是**重新实现**它们)。
  ★ **探针自己的 fixture 也是测量的一部分** —— 分组探针一开始报告「**一个文件变更都没有**」:
  fixture 用了 `path`,而 daemon 的 tool input 字段叫 **`file_path`** → `diffStatsFor`
  对每个 turn 都返回 `null`。这个失败**长得和「共享规则坏了」一模一样**。
  **Lesson 1402 — 探针报告「没有数据」时,先怀疑探针,再怀疑产品。**
  门禁 `scripts/test/r388r-file-card-actions.test.mjs` **13/13**;
  变异门禁 **11 个变异全红**,且每个都断言**红的原因是对的那条断言**
  (输出里必须点名它),并额外断言**输出里不能出现构建失败**。
  **Lesson 1397 — 死键比没有键更糟。** 用户被告知功能存在;缺键是**缺席**,
  死键是**谎言**。
  **Lesson 1398 — Ink 的 `useInput` 把按键送给每个 mounted hook。** 裸字母命令会在
  用户打字时触发;裸字母必须**限定在空 prompt**。
  **Lesson 1399 — 挂在构建错误上的门禁,是**因为错误的原因**红。**
  **Lesson 1400 — 一个 LOOKUP 能满足的检查不是检查。** 断言值,或者**调用**代码。
  **Lesson 1401 — 重新实现了被测规则的探针,量的是探针,不是产品。**
  导出那个函数,然后调用它。
  **Lesson 1403 — 一个绿色的变异门禁,在你亲眼看它**为正确的理由**变红之前,
  什么都不能证明。** 而它第一次「为错误的理由」变红时,要先问的是「它到底红了没有」
  —— 构建失败是一种**不带任何信息**的红。
  Doc: `docs/R388r-file-card-actions.md`.

- **R388s** (回溯菜单的预览 —— 选中**之前**就知道回退会做什么):
  R388n 的回溯菜单把文件清单放在面板**底部**、只显示**当前选中**的那个点,
  而且只列**文件名**。所以:预览只在用户**已经移动了选择之后**才可见 ——
  而预览正是用来**帮用户选**的;而且它说的是「这回合碰过哪些文件」,
  不是「回退这个点会**做什么**」。
  ★ **daemon 本来就有两边**:`CodeCheckpointStore` 存着每个 checkpoint 的
  **完整文件内容**(`FileState.content`,即「那时」的状态),而活文件在磁盘上。
  渲染器**只有一半**(名字),所以它**算不出来** —— 由 daemon 算,再上 wire:
  `CodeCheckpointStore.preview(Checkpoint)` + `FilePreview(name, linesNow,
  linesDelta, created, note)`;引擎加 `previewCodeCheckpoint(id)`;
  `checkpoints/list` 带上 `preview` / `changedFiles` / `changedLines` /
  `previewComplete`。
  ★ **「不知道」不是 0** —— 二进制文件、读不了的路径、现在是目录的文件,
  restore 会**跳过**它们,所以诚实的答案是「不知道」,`FilePreview.note` 说明原因。
  报 0 等于给用户一个 daemon 根本没有的**数字**,而用户可能照着它行动。
  ★ **足迹写在每一行上**(不是选中之后):预览是用来**帮选择**的,所以它不能
  住在一个「选完之后才出现」的面板里。行形态是:
  `▶ #12  refactor the checkpoint store` / `      3 files · ~12 lines`。
  足迹**单独一行** —— summary 是用户自己的话,可能很长,挤一行会截掉其中一个。
  细节面板说的是**会做什么**:`a.ts — ~12 lines differ (now 40)` /
  `b.ts — unchanged` / `logo.png — unknown (not restorable)` /
  `new.ts — would be deleted (30 lines)`。
  ★★ **没有实现 diff,这是刻意的** —— diff 需要行匹配算法;daemon 有
  (`DiffUtils`,LCS),但 TUI 是 TypeScript 引不到,移植一份就是**两个语言里的
  两份算法**,那是最会漂的形状(Lesson 1207 的形状再往外一步)。所以预览报的是
  **可算的事实:多少行不同**,而且措辞是「lines」不是「diff」。
  将来真要 diff,**必须由 daemon 拥有**并把 hunk 发上 wire,不要在渲染器里
  长出第二个 diff 引擎。
  ★ **数行的规则在两侧都被钉住** —— daemon 算数字、渲染器显示数字,
  所以「怎么算行数」必须是**同一条规则**:空串是 **0 行**,结尾换行**不**另起一行,
  所以 `"a\n"` 是 **1 行**不是 2 行;两侧都实现它,门禁**两侧都钉**
  (还钉了 daemon 的 CRLF 归一化,免得 Windows 文件和 TUI 数得不一样)。
  门禁 `scripts/test/r388s-checkpoint-preview.test.mjs` **9/9** ——
  ★ **门禁渲染真实菜单并量它的帧**:grep `linesDelta` 只证明**源码里有这个字符串**,
  不证明**终端里画出来是什么**。量的九件事:每个点都带**自己的**足迹
  (且**别的点的数字不能顶替它**)/ 没有预览的点**不显示 0** /
  什么都不会变的点用**词**说「no change」/ **不完整**的预览必须说出来
  (「no change」不能掩盖「我们不知道」)/ 细节面板说每个文件**会怎样** /
  读不了的文件说 **unknown** 绝不写「unchanged」/ session **新建**的文件说
  **会被删除** / 渲染器与 daemon **数行数的方式相同**(两侧都钉) /
  门禁**不空洞**(没有预览时足迹确实不出现)。
  变异门禁 **7 个变异**:足迹从行上消失、缺失预览变成 0、unknown 变成
  unchanged、「no change」掩盖不完整、daemon 侧丢结尾换行修正、TUI 侧丢
  结尾换行修正、created 不再报删除 —— 全部让门禁**变红**,且断言**红的原因是对的**。
  ★★ **变异门禁又踩了 R388r 那个坑** —— 沙箱没有 `node_modules`,
  而门禁把 **esbuild 的位置硬编码成了沙箱的** → 探针**构建不了**
  (`Cannot find module '...\node_modules\esbuild'`) → **每个**变异都红在
  **构建错误**上。挂在构建错误上的门禁会对**任何**改动变红,包括正确的改动 ——
  它是一根绊线,不是牙齿。修法与 R388r 相同:**构建器的位置来自环境变量**,
  由调用方把**真**树的路径交过来。
  ★ **沙箱里的同级 Java 树必须放在门禁真正会读的那个位置** ——
  门禁按 `join(ROOT, "..", "aethercode", …)` 找 daemon 的源码,而沙箱的 ROOT
  是临时目录,所以 `ROOT/..` 是**临时目录**而不是工作区:副本必须落在
  `dir/../aethercode/…`,否则断言死在「文件不存在」上(又是为错误的原因红)。
  而且那个同级目录**按沙箱命名**,不能让两个沙箱共用一个 `Temp/aethercode`
  —— 一个崩掉的沙箱的残留会变成下一个沙箱的输入。
  既有 checkpoint 门禁 `r388p` + `r388n` **37/37 绿**(菜单的渲染变了)。
  **Lesson 1404 — 沙箱没有 `node_modules`,就会把每个变异变成一次构建失败,
  而构建失败是一种**不带任何信息**的红。构建器的位置必须来自环境变量。**
  **Lesson 1405 — 只在选中之后才出现的预览,没法帮用户做选择。**
  **Lesson 1406 — 「不知道」不是 0。** daemon 读不了的数字不能编。
  **Lesson 1407 — 两个语言里的 diff 是两个真相。** 要 diff 就让 daemon 拥有它。
  **Lesson 1408 — 两个语言都实现的规则,必须**两侧都**钉住。**
  Doc: `docs/R388s-checkpoint-preview.md`.
- **R389** (the chat column is the desktop's DOCUMENT, drawn in a
  terminal): the user said the TUI was "太丑了" and asked for the
  desktop's middle section — R388h had already fixed the CHROME
  (flat transcript, accent bar, one-line empty state) but the
  CONTENT STRUCTURE was still the TUI's own: a dim `Assistant` label
  above every reply, a dim `Thinking` label above every think, a
  BORDERED BOX around every tool call, and **no sub-task grouping at
  all** — the daemon's `sub_task_start` / `sub_task_end` events
  (`AetherCodeMethods.java:8955/8961`) were dropped on the floor
  (zero occurrences of `sub_task` in the whole TUI source). The
  desktop's centre column is NOT a stack of cards: it is a flat
  markdown document whose first FOUR layers are DOM-free — the block
  model (`MessageList.tsx:631` `buildBlocks`), the fold policy
  (`:693` `defaultOpenFor`), the diff (`:305`/`:395`), and only then
  the renderer (`:711` `<ReactMarkdown>` + `<details>`). So R389
  took the desktop's RULES and wrote a terminal renderer:
  `aethercode-tui/src/chat/blocks.ts` is a pure module (no Ink, no
  DOM) holding `buildTimeline` / `resolveOpen` / `summarizeDiff` /
  `buildEditSnippetFromInput`, and `ChatBlocks.tsx` draws it. The
  fold policy is the desktop's verbatim — the heading / result /
  file-changes summary always open, the FINAL think always open
  (R276), the live tail open — with ONE addition: a terminal has no
  `<details>`, so the fold lives on the TURN's own `collapsed` flag
  and the user's choice wins except for the two blocks the desktop
  refuses to hide; `Ctrl-E` now folds the last **foldable** block
  (a think or a tool), not the last turn, which used to be the
  answer. The file-change grouping went from TWO algorithms that
  happened to agree (`fileChangeGroupIdAt` walked backwards,
  `groupTurns` forwards) to ONE (`fileChangeRuns`) with THREE
  callers (the app's targeting, the card's grouping, the chat
  column's). Two older gates were UPDATED, not deleted, because the
  invariant held and only its LOCATION moved (`phase-6-t6-14` reads
  the chat column now; `r388r` checks the CHAIN Scrollback →
  ChatBlocks → card). **Lesson 1409 — a renderer never decides on
  its own what the transcript IS; the rule belongs in a layer both
  renderers can read.** **Lesson 1410 — a gate's fixture must be
  able to FAIL the rule: the first R389 fixture had ONE think per
  sub-task, and that think is by definition the FINAL one, so the
  fixture could not tell "a think is folded" from "the final think
  is open" — the fixture was what was wrong, not the rule.**
  **Lesson 1411 — "it looks like the desktop" is a SHAPE, and a shape
  can be measured: the complaint was visual, and what made it
  actable was noticing the desktop's rules are DOM-free, so "the
  same look" reduced to "the same rules + a different renderer";
  `aethercode-tui/scripts/preview-r389.mjs` renders the real
  Scrollback with a realistic transcript so the question has a
  picture attached instead of a guess.** Still open: the desktop does
  not import `chat/blocks.ts` yet. ★ **PARTLY CLOSED (R446, B45 #2)** — the
  `## Summary` extraction and the `⚠ auto-summary pending` line are
  gone: the convention had **no producer** (the post-turn hook the
  line waited for is dead code nothing reaches), so the line was on
  every reply and never resolved — 9 of 9 recorded assistant messages
  took that branch. Doc: `docs/R389-tui-chat-column.md`.
- **R389g** (the gates the R389 change broke, and the THREE defects
  the suite was hiding): the full TUI suite reported 61 failures after
  R389. A pristine `git worktree` at HEAD ran the SAME gate files and
  showed that **58 of the 61 are BASELINE failures** (the `docs/*`
  structure gates, the StatusBar gates, R33/R35/R77-R79/R94-R95,
  `line-runend`, `r194-end-to-end`, `T-457`) — they are red on an
  untouched tree and were red before this round started. Only 3 were
  R389's own, and all 3 were the same shape: a **mutation gate whose
  anchor no longer exists**. R389 moved the card's rendering, so
  `FileChangesCard.tsx` no longer contains the literal
  `<CardAction label="撤销" ... />` that `r388q`'s mutation replaced —
  and the mutation test reported "the anchor occurs 0 times", i.e. the
  gate had been BLIND since R388r. **Lesson 1412 — a mutation gate
  reports "the anchor moved" and "the gate has no teeth" in the same
  sentence, and the first one is the honest one: re-point the anchor
  at the NEW home of the defect, and keep the mutation's INTENT
  ("the run never breaks") rather than its SPELLING.**
  **Lesson 1413 — a gate that greps for `pending = null;` is a LOOKUP,
  and a lookup can be satisfied without the rule holding.** R389's
  `r388q` grouping assertion was exactly that; it now CALLS
  `fileChangeRuns` on real turns and asserts on the runs
  (`[[1,2],[4]]` — the bash turn breaks the group). And the grouping
  itself is now genuinely ONE algorithm: `groupTurns` (the card) reads
  `fileChangeRuns` instead of carrying its own second scan, so the doc
  claim stopped being a claim. **Lesson 1414 — a doc that says "one
  algorithm, three callers" is an ASSERTION; check the code before
  repeating it.** Two more pre-existing defects surfaced while
  verifying: (1) `r388n-auto-mode-mutation` mutated the REAL
  `src/permissionComment.ts` / `tui.tsx` / `line.ts` /
  `Scrollback.tsx` and restored them afterwards — so it could eat
  uncommitted work if the process died mid-run, and it made the suite
  FLAKY (the parallel `r388n-auto-mode` gate read a mutated
  `permissionComment.ts` and failed with `'deny' !== 'allow'` against
  a perfectly good tree). It now mutates a SANDBOX copy (with
  `node_modules` as a junction), like the other mutation batteries.
  **Lesson 1415 — a mutation test that edits the working tree is a
  landmine in both directions: it can DESTROY uncommitted work, and it
  makes every OTHER test's result depend on the scheduler.** (2)
  `r388q` and `r388s` both put their sandbox's sibling tree at
  `<tmp>/aethercode` — and `r388s` DELETES that path when it is done,
  so `r388q`'s wire-contract assertion died with ENOENT, red for the
  wrong reason, and only when the two files ran in parallel. Each
  sandbox now has a parent of its own. **Lesson 1416 — a shared
  MUTABLE path between two test files is a race, and a race is a
  flake: give each sandbox a unique parent.** And prettier broke one
  more gate for the classic reason: `phase-6-t6-14` matched the
  literal `Tab to expand`, and the formatter reflowed it to `Tab\n to
  expand`. The regex is now whitespace-tolerant. **Lesson 1417 — a
  gate's needle must survive the formatter; assert the INVARIANT
  (`Tab\s+to\s+expand`), not the line's spelling.** And one more stale
  literal: `r388r`'s mutation battery checks that the gate went red for
  the RIGHT reason, and that right-reason regex said "the way the card
  does" while the gate's own message says "the way the rule says" — so
  the mutation went red for exactly the right reason and the battery
  called it the wrong one. **Lesson 1418 — a "right reason" needle is a
  needle too, and it goes stale like any other.** And the full-suite
  re-run brought back **3 new failures** that all said "the mutation
  did not apply" — but the mutation DID apply: the gate had been
  KILLED by the battery's 300-second `spawnSync` timeout, and
  `run.status` was `null`, which the code mapped onto the
  "did not apply" sentinel. The durations said it (287s / 294s /
  301s / 302s against a 300s bound). **Lesson 1419 — a timeout bound
  that sits ON the observed runtime is a coin flip, not a bound; and
  its error message lies, because a killed child looks like a failed
  regex. Check the DURATION first.** The bound is now 600s in
  `r388o` / `r388q` / `r388r` / `r388s` / `r388p`. Doc:
  `docs/R389-tui-chat-column.md`.
- **R390** (the session's name must be the user's words, and it must
  be a FACT): the user reported "the left rail's project / session /
  session list are always wrong, and after a LONG task the session
  still shows no name". Five defects, each found by reading the WIRE
  against the running daemon (not by reading the renderer):
  (1) the desktop's `SessionInfo` declared `name?: string` — a field
  the daemon has NEVER sent (it sends `title`; the TUI has always
  read `title`) ⇒ every `if (s.name)` guard was dead code in five
  places (SessionList / TaskSummary / CommandPalette /
  SessionPickerModal / Welcome), and the "Current Session" card's
  name pill NEVER rendered; (2) the daemon re-derived the title from
  the transcript's FIRST `"role":"user"` line — and the engine writes
  user-role messages of its OWN (the R719 anchor, the post-compact
  re-injection, the `<system-directive type="todo-continuation">`
  prompt), so a compacted session was titled "[PostCompact
  re-injection] …"; (3) `SessionStoreSqlite.upsert` wrote
  `excluded.first_prompt` / `excluded.title` over the stored value,
  and every `touch()` caller passes `null` for the fields it does not
  own ⇒ **the first message append DELETED the session's title**;
  (4) the desktop's `createNewSession` goes through `createEngine`,
  which never wrote a cwd ⇒ a new session landed in 未关联项目; (5)
  `case 'run_end'` never called `refreshSessions()`, and
  `SessionList`'s own `useEffect` returns early when `propItems` is
  set (the LeftPanel always sets it) ⇒ nothing re-read the list when
  a task ended. Fixed by: the title is now a PERSISTED fact resolved
  in a fixed order (the user's rename → the persisted `first_prompt` →
  the transcript scan as a LAST resort); `upsert` resolves the two
  families in OPPOSITE directions (`cwd` = last non-null wins,
  `first_prompt`/`title` = FIRST non-null wins, so the first prompt
  wins atomically and a rename survives every later touch); ONE
  shared rule for "did the user write this?" (`UserAuthoredText`,
  used by BOTH the engine's capture path and the daemon's scan —
  deliberately NOT `CodeCheckpointStore.isRealUserTurn`, which answers
  a different question and errs the other way on an unknown kind);
  the engine writes the session row + cwd at attach time; and the two
  scans are bounded (the preview stops at 400 lines / 256 KB; the
  "last agent event" reads the last 256 KB instead of the WHOLE file
  — it was `Files.readAllLines`, and the live daemon measured
  297-455 ms with `withPreview` vs 24-30 ms without, on a 16 MB
  transcript: the list got slower as the session got LONGER). The
  desktop now reads `title` everywhere and re-reads the list on
  `run_end`. **Lesson 1420 — a field the sender never sends is not a
  "fallback branch"; it is dead code that looks like a feature.**
  **Lesson 1421 — "prefer X, fall back to Y" hides a third
  possibility: Y is what actually happens, always.**
  **Lesson 1422 — a persisted fact that a NULL-overwrite can delete
  is not persisted.**
  **Lesson 1423 — the direction of a COALESCE follows from WHO
  WRITES THE COLUMN: "last non-null wins" for a column an explicit
  writer replaces (`cwd`, `title`), "first non-null wins" for one
  FILLED ONCE from a stream of candidates (`first_prompt`). The
  existing `upsertIsIdempotent` test correctly refused the
  one-direction-for-both version (a rename must stay replaceable).**
  **Lesson 1424 — the first user-role LINE is not the first user
  turn.**
  **Lesson 1425 — a rule that answers two questions needs two
  answers, not one compromise.**
  **Lesson 1426 — a scan that reads the whole file to find the LAST
  thing in it is a performance bug that only shows up on the sessions
  that matter.**
  **Lesson 1427 — a refresh hook that the parent disables is not a
  refresh hook.**
  **Lesson 1428 — the render path is the only path that counts** (two
  session-row components existed; the one reading the right field was
  NOT on the LeftPanel's path). **Lesson 1429 — a read path that LEARNS
  a fact should be allowed to write it down, when the write is narrow
  and one-shot** (the daemon's scan now back-fills `first_prompt` into
  the index — one column, only while it is empty, no `last_used_at`
  bump — so an existing session's title survives the next compaction
  instead of being re-derived from a transcript that no longer holds
  it). Doc:
  `docs/R390-session-title-truth.md`.

## R390 deploy

- Deployed into `dist/aethercode-green-r388/`: the new shaded jar
  (`resources/aethercode.jar`, SHA256 `5A549DB6…`) and the rebuilt
  renderer (`aethercode-desktop.exe`, SHA256 `861AB7D7…`). The
  previous artifacts are kept beside them as `*.bak-r390`.
  **Lesson 1430 — the daemon's `--sessions-dir` is NOT the process
  cwd.** `spawn_daemon` derives it from `cwd.join(".aethercode")`,
  and `cwd` comes from `state.cwd` OR the PERSISTED last-project
  (`~/.aethercode/desktop-state.json` → `lastCwd`) — the folder you
  launched the exe from is consulted NOWHERE. Launching from the
  wrong directory therefore does not move the sessions dir; it
  silently changes WHICH sessions the daemon sees (and the renderer's
  project tree follows the session rows, so the tree changed too).
  **Lesson 1431 — a BOM is a silent parse failure.** PowerShell
  5.1's `Set-Content -Encoding UTF8` writes a BOM; `serde_json::
  from_slice` rejects it, so `load_persisted_cwd` returned `None` →
  `ensure_daemon` answered `NEEDS_CWD` → the daemon never spawned.
  The only symptom was "nothing is listening on 22888", with no
  error anywhere — the renderer just showed the folder picker. Write
  such a file with `[System.IO.File]::WriteAllText(path, text,
  UTF8Encoding($false))`. **A file read by a strict parser must be
  written by a byte-exact writer, never by a shell text cmdlet whose
  default encoding you have not checked.**
  **Lesson 1432 — the renderer is inspectable.** WebView2 exposes a
  DevTools endpoint (`--remote-debugging-port=9222`); a plain Node
  script over the CDP WebSocket can read `document.body.innerText`
  and invoke Tauri commands, so "what does the UI actually show?" is
  answerable without a screenshot — and it is the fastest way to tell
  "the backend is broken" from "the frontend never called the
  backend".
- **R391** (the output belongs to NO sub-task; a re-worded plan
  froze its title; a dropped todo left a "skipped" ghost card): the
  desktop opened a step at `run_start` and stamped it with
  `currentSubTaskId` — but the plan does not exist yet at
  `run_start`, so the stamp was ALWAYS null, and every later step
  inherited it. The whole turn therefore fell into the preamble
  bucket (measured in the live renderer: ONE 15 696-char block) and
  every sub-task card stayed title-only. The daemon side tracked a
  sub-task's STATUS but not its TEXT, while the synthesised flat-todo
  id is POSITIONAL (`auto-{t}`) — so a re-worded plan produced no
  event and the card's title froze at the first wording; the desktop
  did not update `content` on an existing card either. And the
  engine's "sub-task removed from todo list" close was rendered like
  any other terminal status, leaving a `结果 skipped` footer on the
  LAST card — a failure that had nothing to do with the last step.
  Fixed by: one shared emitter (`emitSubTaskTransitionsFor`) for
  BOTH sub-task shapes, tracking the TEXT beside the STATUS and
  re-announcing with the PREVIOUS status (a re-worded item is not a
  re-opened one); the desktop's new step taking the CURRENT
  sub-task (`s.currentSubTaskId ?? prev?.subTaskId ?? null`); the
  card taking the latest `content`; a dropped todo DROPPING the card
  instead of painting "skipped"; and the step→card grouping
  extracted into `groupStepsBySubTask`, where a step naming a
  removed card falls back to the preamble so its output cannot
  evaporate. **Lesson 1433 — a snapshot taken at the moment its
  subject does not exist yet is not "no information", it is a
  permanent "no owner" mark.** **Lesson 1434 — ownership follows
  "now", not "last time"**: inheriting the previous step's owner
  copies one expired snapshot N times. **Lesson 1435 — when the id
  is POSITIONAL and the entity is CONTENT, tracking only the status
  cannot describe the entity: the shape of the id decides what else
  must be tracked.** **Lesson 1436 — "removed from the plan" and
  "failed" are different things; one field carrying two meanings must
  be split by MEANING at the receiver, not by field.** **Lesson 1437
  — two hand-written copies of a state machine drift** (only the flat
  copy noticed a re-worded todo). **Lesson 1438 — when a card is
  removed, its steps must not evaporate with it.** **Lesson 1439 — a
  renderer can fix a wrong PRESENTATION, but it cannot invent
  information the engine never had**: the model did not advance its
  todo list for 3 minutes, so no renderer could have split that
  output across 6 sub-tasks. **Lesson 1440 — "switching project" must
  not take the session list with it**: the daemon's session store
  lives at `<cwd>/.aethercode/sessions` and the cwd comes from the
  PERSISTED last-project, so switching projects moves the whole
  library and the old sessions vanish (found while deploying R391 —
  the 6 historical sessions had to be copied and their absolute
  `raw_path` re-pointed). Doc:
  `docs/R391-subtask-attribution.md`.
  R391 also added an END-TO-END desktop test that drives the REAL
  store through the REAL `stream_event` handler (the `AetherCodeRpc`
  handler map is reachable, so no module mocking is needed), plus two
  mutation checks: reverting the ownership fix to
  `prev?.subTaskId ?? null` turns 2 cases red, and forcing
  `removedFromPlan = false` turns 2 more red. The deployed build is
  `dist/aethercode-green-r388/` (exe SHA256 `8F1EEC87…`, jar
  56935399 bytes); the previous artifacts are kept as `*.bak-r391`.
- **R392**（用户问「现在我怎么创建个 session，或者一个任务？」+「`--session-dir`
  可以顺带着修」）：那一轮**答案是：创建不了** —— 不是藏得深，是**按钮根本
  不存在**。截图是 `CURRENT SESSION / 📂 —` + `Active 0 sessions`，没有项目
  分组、没有「＋」。**三个互相独立的缺陷**叠在一起才凑出这张空白的左栏：
  **(A) 渲染层的 `cwd` 从不恢复。** store 的 `cwd` 只有三个写入点
  （`cwd_changed` 通知 / `bindSessionCwd` / `setCwd`），**`initialize()` 一个
  都没碰** ⇒ 每次重启 `store.cwd` 都是 null。而 daemon 其实知道：
  `listProjects` 返回 `{projects, current}`，其中 `current` =
  `System.getProperty("user.dir")` = daemon 被 spawn 进去的目录 =
  桌面端持久化的上次项目。**渲染层把这一半扔了**（`methods.ts` 连类型都没
  声明 `current`）。修法：`methods.ts` 补 `current?: string | null`，
  `initialize()` 写 `cwd: projects.current ?? null`。
  **fallback 必须同形**（`.catch(() => ({ projects: [], current: null }))`）——
  否则 `projects.current` 是联合类型上的编译错误，退化成运行期 undefined。
  **(B)「＋ 新会话」按钮挂在**由会话派生的分组**里 —— 这才是「没法建 session」
  的真凶。** `ProjectGroupList` 的分组只从**已有会话**派生
  （`for (const s of sessions) groups.set(s.cwd, …)`），而「＋」只存在于分组
  头部 ⇒ **没有会话 → 没有分组 → 没有「＋」→ 建不出第一个会话**：一个鸡生蛋。
  用户那次正好一个活跃会话都没有（他自己挪进了回收站），按钮**彻底消失**。
  修法：**当前项目恒有分组**（`if (currentKey && !groups.has(currentKey))
  groups.set(currentKey, [])`），且**当前项目排第一**（否则空分组的
  `lastUsedAt=0` 会被排到最后，用户还得往下滚才看得见那个按钮）。
  接线走 **prop**（`currentCwd={useStore((s) => s.cwd)}`）而不是让组件直接读
  store —— 行为测试可以自己喂 `currentCwd`，不必动全局 store。
  **没有**在顶部加回总按钮：用户上一轮明确说过「project 和 session 之间
  没必要再加一层 sessions」，本轮尊重那个决定 —— 动作仍是「每项目一个 ＋」，
  只是保证当前项目那个 ＋ **永远在**。
  **(C) `--sessions-dir` 与 cwd 解耦。** 它一直是 `cwd.join(".aethercode")
  .join("sessions")` ⇒ **切项目 = 换一整个会话库**（R391 部署时撞到过）。
  现在钉死在 `%USERPROFILE%\.aethercode\sessions`，持久化在
  `desktop-state.json` 的 `sessionsDir` 键里，**第一次写入后不再变**
  （`resolve_sessions_dir()`）。`spawn_daemon` 多带一个 `sessions_dir`
  参数，一路穿到真正拼命令行的 `spawn_daemon_on_port`。
  **状态文件必须「合并写」**：两个键共用一个文件，原来 `save_persisted_cwd_to`
  是**整体替换** ⇒ `sessionsDir` 会被一次 cwd 写入删掉 ⇒ 这是 R390 在 Java
  侧的同一条教训的 Rust 版（**能被一次 NULL 覆盖删掉的持久事实，不算持久**）。
  顺带修 `get_cwd`：**persisted_cwd 优先于 `current_dir`** —— daemon 是用
  persisted cwd spawn 的，进程的 `current_dir`（exe 被双击时所在的目录）
  不是项目目录，报出它会让桌面端显示一个 daemon 根本没在用的目录。
  **迁移**：动数据之前先把**三个**库都读了一遍（全局旧库 1 行 / `abc_1` 活库
  6 行 / `RAG` 原件 6 行），脚本 `.aethercode/r392-migrate.mjs` 的顺序是
  **先备份 → 再拷贝 → 最后重指**（`UPDATE sessions SET raw_path = replace(...)`
  把 6 行的绝对路径改到新位置），并在最后**逐行验证 `raw_path` 在磁盘上存在**，
  不存在就退出码 1。**不删任何东西**：旧项目侧库与全局库的 legacy 目录原地保留。
  **测试**：桌面端 `projectGroupR392.test.tsx`（5 例，**真渲染真点击**：0 会话时
  分组在不在、「＋」在不在、点了传的是不是当前项目的 cwd、当前项目排不排
  第一）+ `cwdRestoreR392.test.ts`（9 例契约）+ Rust `desktop_state_tests`
  （4 例）。**变异验证**：把「当前项目补全」改成 `if (false && …)` ⇒ **5 例里
  红 3 例**，另 2 例是回归护栏（理应不红）；恢复后 12/12 绿。
  **实机验证**（CDP 只读 + 真点「＋」）：daemon 命令行已是
  `--sessions-dir C:\Users\maijun\.aethercode\sessions`；左栏显示
  `📂 D:\tmp\abc_1` + 分组 `abc_1(0)` + **「＋」按钮在**（title
  `新建 session (cwd: D:\tmp\abc_1)`）；点它**真的弹出** R331 模式选择器
  （普通 / SDD 规范化 / Workflow / 取消），取消后无副作用。
  **「任务」不用建**：任务（sub-task）由模型用 `todo_write` 声明，界面渲染成
  子任务卡片（标题 = todo 的 `content`），右侧 Plan 面板看全貌 —— R391 已修
  归属。**Lesson 1441 — 真相源在 daemon 侧，别在渲染层自己推导。**
  **Lesson 1442 — 状态文件要合并写，不要整体替换**（两个键共用一个文件时，
  一个写者整体替换就把另一个删了）。**Lesson 1443 — 会话库不该跟着项目走**：
  session 不属于项目，把它挂在「上次打开的项目」下面等于把用户的上下文绑死在
  一次目录切换上。**Lesson 1444 — 一个动作的入口挂在「由该动作的产物派生的
  容器」里，就是死锁**：入口必须挂在一个**不依赖该动作结果**的地方。
  **Lesson 1445 — 不存在的列和 NULL 值，从外面看一模一样**：查 SQLite 前先读
  schema —— 第一版导出查 `deleted_at`（**不存在**），读出来「一个都没删」，
  而库里明明有 6 个 `trashed_at` 非空。**Lesson 1446 — 变红的集合要分清
  「该红的」与「理应不红的」**：护栏不红不是漏洞，是护栏的定义。
  Doc: `docs/R392-session-library-and-cwd.md`.
  **已知遗留 ⇒ 已在 R395 清掉**：`initialize()` 曾调 `preWarmCwd(suggestSibling(...))`
  ⇒ 每次启动打一条 `[store] pre_warm_daemon failed for <父目录>: Command
  pre_warm_daemon not found`。R361 已把 Rust 侧的 pre-warm 整个撤掉，
  **store 里的调用是死代码**；R395 把 TS 半边整条删掉（状态槽 / 两个 action /
  两个辅助函数 / StatusBar 的指示器与样式 / `PreWarmInfo` 类型），并补了一条
  **跨文件门禁**：渲染层每个 `invoke('X')` 在 Rust 侧都必须有
  `#[tauri::command] fn X`。
- **R393**（用户：「我看现在取的标题，好像是我完整的prompt内容，能不能概括一下，
  比如让模型给你取个 5-15个字的标题来使用？」）：session 的标题**就是**第一条
  prompt 原文 —— `listSessions` 的解析顺序是
  `firstNonBlank(用户改名, first_prompt, transcript 扫描)`，而 `first_prompt` 存的是
  原文（最多 2000 字符）。R390 把标题做成了「持久化事实」，但它选的第一兜底
  仍然是 prompt 原文 —— 那能当兜底（至少是**这个会话**的语义），但不是**标题**。
  代码库里早就预告过这件事：`aethercode-desktop/src/components/SessionList.tsx`
  里有一句「the LLM-generated "10-char summary" is a future round (R223+
  candidate)」—— 本轮就是那一轮（那段注释已更新）。
  **(1) 触发点选在 `listSessions`。** 那是**唯一**同时知道「这个 session 没有标题」
  和「它的第一条 prompt 是什么」的地方；读路径上写 store 已有先例（R390 的
  `backfillFirstPrompt`，`SessionStore` 的 javadoc 里写着「★ WHY THE STORE IS
  ALLOWED TO WRITE ON A READ PATH ★」）。**一条路径覆盖新老 session**。
  **(2) 必须异步。** 模型要几秒，`listSessions` 不能等 ⇒ 先返回旧标题，
  模型答完再推 `session_title` 通知，渲染层就地改那一行。
  `SessionTitleCoordinator`（core）决定**何时花钱**：已有标题不问 / 无 prompt
  不问 / **10 分钟冷却**（provider 挂掉时不会每次刷新都打一次）/ 后台 daemon 线程
  （非 daemon 的池会拖住 JVM 不退出）。
  **(3) 长度规则不是「一个数」。** 「5-15 个字」是**中文形状**的规则 —— 15 个拉丁
  字符只有三个词。故按形状分：CJK 主导 ≤ 15，拉丁主导 ≤ 60；下限统一 5 个字符
  （2 个字是噪音，宁可退回长 prompt）。「CJK 主导」的判定照 R737，但阈值要改：
  R737 的「CJK ≥ 12」是对**整段 prompt** 说的，对 6 个字的中文标题会判成英文。
  **(4) ★ 本轮最值得记的一处 ★ 默认开启会外溢到别人测试里。** 触发点在
  `listSessions`，而**默认构造的 engine 自带 `SpringAiChatClient`** ⇒
  「默认开启」意味着**每个列出 session 的单元测试都会拿测试里的 prompt 文本去打
  真实的模型接口**：没 key 时那是一次注定失败的外部请求；有 key 时它会**成功**，
  然后把测试正在断言的那个标题改掉 —— 测试变成「取决于外部服务会不会成功」。
  两条都不可接受 ⇒ 做成**显式 opt-in**（`AetherCodeMethods.setSessionTitleSummariesEnabled`），
  **daemon 开**（`DaemonRunner` 的 stdio 与 http 两条路），**测试要测就自己开**。
  **(5)「空槽」判定必须在 SQL 里，不能在 Java 里。** 新增
  `SessionStore.setTitleIfAbsent`（与 R390 的 `setFirstPromptIfEmpty` 同形）：
  `UPDATE sessions SET title = ? WHERE id = ? AND (title IS NULL OR TRIM(title) = '')`。
  先读后写有竞态 —— 模型调用在飞的这几秒里用户可能刚改名。**改名保护有两道
  独立的门**（触发门：标题非空就不问；写入门：SQL 的 WHERE）⇒ 任何一道单独失效，
  用户的名字都还在。**(6) 模型会答非中文**：指令是英文的，而 MiniMax-M3 这类模型
  **跟随 prompt 的语言** ⇒ 显式写「中文请求 ⇒ 中文标题」（与 R737 同一个失败模式）。
  **(7) 清洗要处理模型的装饰**：引号（`"` `“”` `「」` `『』` `《》` `【】`）、
  markdown（`**` `__` `` ` `` `*` `_` `~`）、列表符号、结尾标点、**只取第一行**
  （模型有时在第二行加解释）。**(8) 渲染层**：store 加 `rpc.on('session_title', …)`，
  **回收站是另一份数组**（只改 `sessions` 的话 Trash 页还是长 prompt）。
  左栏行只渲染 `sessionLabel(s)`，其第一分支就是 `s.title` ⇒ 短标题直接显示，
  没有第二行 preview。
  测试：core `SessionTitleSummarizerR393Test`（19）+ `SessionTitleCoordinatorR393Test`（6）、
  protocol `AetherCodeMethodsR393SessionTitleTest`（4）、desktop `sessionTitleR393.test.ts`（4）。
  **两处变异验证**：(a) 桌面端处理器失效 ⇒ 4 例红 2（另 2 条是畸形输入护栏，
  **理应不红**）；(b) ★ 写守卫失效（SQL 加 `OR 1 = 1`）⇒ **恰好 2 条红**
  （两条直接测第 2 道门的 core 用例）—— 而**协议层那条没有变红**，因为它有
  **第二道独立的门**（触发时 `hasTitle` 就拦住了）⇒ 若只测协议层，这条变异会
  「全绿」，那就是一个恒真断言。**Lesson 1447 — 一个在读路径上触发外部调用的
  功能，必须是显式 opt-in**：默认开启会外溢到别人测试里，而下一个写测试的人
  不会知道自己付了账。**Lesson 1448 — 「空槽」判定必须在 SQL 里**：Java 侧的
  读与写之间有窗口，而模型的调用在飞。**Lesson 1449 — 派生事实可以在读路径上
  物化，但要有「物化过」的标记**，否则每次刷新都重算。
  **Lesson 1450 — 「5-15 个字」是中文形状的规则，不是长度规则**（15 个拉丁字符
  只有三个词）。**Lesson 1451 — 模型会答非中文，而指令是英文的**（与 R737 同一个
  失败模式）。**Lesson 1452 — 后台任务活得比请求久**：它锁着 SQLite 文件，
  JUnit 删临时目录会失败，而那个失败**长得像一个断言失败**（实读 surefire 报告：
  `Tests run: 4, Failures: 0, Errors: 1`）。Doc:
  `docs/R393-model-written-session-title.md`.
- **R393b** (the FIRST real deployment wrote the model's REASONING
  preamble as the title): MiniMax-M3 is a REASONING model and its
  `<think>…</think>` notes arrive in the SAME text stream as the answer — so
  the rail showed `<think>We need title only Chinese 5-15 chars, summarize`.
  The unit tests could not see it (the stub client feeds a clean answer);
  only a REAL call shows the shape. **Lesson 1453 — 单测里的假客户端不会告诉你
  真实模型的答案长什么样**：凡是「把模型输出直接当数据用」的功能，单测绿了
  不算数，要有一处真的问一次模型的验证；而**已知形状要复用仓库既有做法** —
  `aethercode-evals` 的 `BenchmarkLlmAgent` 早就剥同一个 provider 的同一个
  `<think>` 块。**Lesson 1454 — 清洗的顺序会决定清洗是否还有意义**：
  「先取第一行再剥推理块」会得到一个**空的第一行**，于是标题退回整条 prompt，
  也就是这个功能本来要消灭的东西 —— 推理块在**流**里，所以要**先在流上剥**、
  再在行上取。**Lesson 1455 — 一个派生值一旦落进「只写空槽」的槽位，就再也出不来
  了**：模型偶尔把请求原文当答案，那种标题写进 `title` 之后空槽守卫会永远
  保护它 ⇒ 派生值的守卫要**在写之前**拒掉明显不合格的形态（本轮：标题是 prompt
  的字面前缀 ⇒ 拒绝）。
- **R394** (an empty card is not a stage): the user reported that a MODIFIED
  task came back as "split into several big stages, and only the first one
  shows content" — the chat showed one blob of work and SEVEN title-only
  cards. The DOM probe: 9 blocks, 7 of them `has-subtask` with 18–52
  characters each (the heading and nothing else). The transcript explains
  it: the model declared the plan with ONE `todo_write` at the END of the
  turn, so every work step was opened BEFORE the plan existed and nothing
  could be attributed — the work stayed in the preamble bucket and the
  seven cards had no output. **Lesson 1456 — 一张卡片代表的是「那一段的产出」，
  不是一个计划项**：a stage with no output does not enter the chat; the
  plan has its own home (the right panel's "Plan" tab / `AgentTasksPanel`),
  and the chat must not repeat it as empty headings. Two things still
  show: a LIVE stage (the streaming cursor needs a home) and a FAILED one
  (a failure the user cannot see is a failure the user cannot act on);
  'skipped' stays hidden per R391. **Lesson 1457 — 归属的前提是「计划先于
  产出」**：a plan declared at the END leaves nothing to attribute, so the
  stages can only be empty shells ⇒ the fix is a RULE (no output ⇒ no
  card), not a re-attribution guess. **Lesson 1458 — 「更好的重构」会让按位置
  pin 的断言变红**：R278's pin sliced MessageList.tsx between
  `const timeline = useMemo` and the deps list; R394 moved that body into
  the exported `buildTimeline`, so the pin went red on a refactor that made
  the code BETTER ⇒ it was rewritten as a BEHAVIOUR test (two prompts ⇒ two
  preamble blocks ⇒ order `user, preamble, user, preamble`), and
  mutation-checked (single-bucket grouping ⇒ exactly 1 red). Doc:
  `docs/R394-empty-stage-cards.md`.
  **Lesson 1459 — 「杀掉还没就绪的子进程」是一条静默的失败路径。**
  The desktop gives the daemon a 15s health window and then `child.kill()`s
  it — under load (a maven build was running) the daemon missed the window,
  so the app came up with NO daemon and only said "● Disconnected". A
  TIMEOUT that tells the user nothing is indistinguishable from "it never
  started" ⇒ timeouts must speak, and the budget must be sized for the
  worst load, not an idle machine. (Found while deploying R394; FIXED in
  R395 — see the R395 entry below.)
  **Lesson 1460 — 单测证明规则，真机证明「模型会不会那样做」。**
  "The model writes the plan at the END" cannot be staged by a unit test
  (a stub client never writes a todo). So R394's final evidence is a
  REAL-MACHINE A/B: the same prompt, both builds, real DOM readings —
  6 stage cards / 5 empty before ⇒ 1 stage card / 0 empty after.
  Doc: `docs/R394-empty-stage-cards.md`.

- **R395** (the daemon must start, and say why when it does not): two
  defects, one on each side of the wire.
  **(1) The desktop killed the daemon it had just started.** The health
  window was **15s**; startup is JVM boot + engine assembly + the HTTP
  bind, i.e. ~7s on an idle box but **20-35s under load** (one maven
  build in another window was enough). At 15s the desktop `child.kill()`s
  a daemon that was two seconds away from answering, the retry kills
  the next one — a silent kill/restart loop whose only symptom was
  "● Disconnected" and a log holding nothing but a spawn banner. The
  window is now **60s** (`AETHERCODE_DAEMON_HEALTH_TIMEOUT_MS` overrides
  it; out-of-range values are IGNORED, never clamped).
  **Lesson 1461 — 一个「超时」如果不给用户任何话，它和「没启动」在用户
  眼里是同一件事。** The message now names the port, quotes the
  daemon's OWN last word (`daemon_log_tail` picks the last ERROR-ish
  line — a stack frame is not a reason), and names the log file.
  **Lesson 1462 — 窗口要按「最慢的那个合法情形」定，不是按「平均」。**
  Every ILLEGAL failure (crash, port conflict, broken jar) is detected
  sub-second, so a wider window only ever affects the "alive but slow"
  case — the only one worth waiting for.
  **(2) The renderer called a command that no longer exists.** R361
  retired the pre-warm design (one daemon; a cwd switch is one
  `switchProject` RPC inside it) and deleted the Rust commands
  `pre_warm_daemon` / `discard_pre_warm` — **but the TS half stayed**,
  so every launch called a missing command and logged one
  `console.warn` nobody reads.
  **Lesson 1463 — 「这个命令不存在」不会自己变成 bug，它只是一条没人看
  的 warning。** A dead call can live in the tree for dozens of rounds,
  because its failure shape is "a log line", not "a red test". The
  whole surface is gone now, and a NEW cross-file gate keeps it gone:
  every `invoke('X')` in `src/**` must have a `#[tauri::command] fn X`.
  **Lesson 1464 — 一条「这个名字不许出现」的 pin，会把解释它为什么消失
  的那段话也一起禁掉。** Two pins went red on the very comments that
  explained the removal ⇒ the fix is to read CODE, not prose:
  `src/test-support/strip-comments.ts` (12-case self-test; it must not
  be fooled by `//` inside a string, and it tells a Rust LIFETIME
  `State<'_, AppState>` from a char literal `'a'`).
  **Lesson 1465 — 事实住在两处时，pin 必须读两处。** One-place facts get
  an invariant pin (the window is pinned by its FLOOR, ≥ 30s, not by its
  spelling); two-place facts get a CROSS-CHECK, because a one-sided pin
  goes green on a rename.
  **Lesson 1466 — 「红集合为空」的第一嫌疑永远是量具，不是被测物。** The
  first mutation harness reported "0 red" for all 7 mutations: `npx` is
  a `.cmd` shim on Windows, `execFileSync` could not launch it, and the
  exception was swallowed — an empty red set and a working pin look
  identical. Final: 7/7 mutations red exactly as designed (M5 red twice
  — one defect, two gates). Doc: `docs/R395-daemon-startup-truth.md`.
  **Lesson 1467 — 引用一份日志时，先分清「谁写的」。** The live run quoted the
  desktop's OWN banner back to the user as "what the log says" — our
  bookkeeping, dressed up as the daemon's diagnosis. Filter our own lines out;
  if nothing is left, say so honestly instead of quoting something else.
  **待办 ② 的核实结果：「＋」新建的会话没有再落到「未关联项目」** — the
  DB shows every live session with `cwd = D:\tmp\abc_1`, the daemon's
  `listSessions` agrees, and the rendered rail has ONE group and no
  "未关联项目". R392 fixed it; the earlier sighting was an OLD
  (cwd=NULL, already trashed) session. Nothing to fix.

## Watch out for (R396 additions)

- **live repro 必须先开一次性会话**（R396）。R394 的 repro 脚本直接往
  **当时活动的**会话里打字回车 —— 那正是用户自己的 RAG 会话，于是 21
  行测试内容出现在他的对话末尾。产品的行为是对的（消息发给当前会话），
  错的是工作流。⇒ 动手前先开一个用完即弃的会话：

  ```powershell
  node scripts/oneshot-session.mjs open --cwd D:\tmp\abc_1   # 记基线 + 建一次性会话
  #   ... 跑 repro ...
  node scripts/oneshot-session.mjs verify                     # 逐条比对既有会话有没有变长
  node scripts/oneshot-session.mjs drop <sessionId>           # 删掉，并还原活动会话
  ```

  **Lesson 1468 — 「测试内容不该进主流程」有两条根因，一条是我的，一条
  是产品的；只修自己那条，等于把问题留给下一个用户。** 这次就是这样：
  我的 repro 往活动会话打字（工作流错），而**聊天区从头到尾没显示过
  会话名**（产品缺口）—— 用户的 7 个会话共用同一个 cwd，所以连用户
  自己都分不清消息会进哪个会话。⇒ 「测试漏进主流程」和「用户分不清
  会话」是**同一个根因的两面**。
  **Lesson 1469 — 一个身份信息必须出现在「提问发生的地方」，而不是
  「管理它的地方」。** 会话名只在左栏 ⇒ 切会话时看不到；输入条上只有
  `📂 cwd` ⇒ cwd 相同的会话分不开。⇒ 会话名现在住在 **header**：
  `✦ AetherCode › 🗂 会话名 › task` —— 这才是真实层级（app › session ›
  task），而且 task 每次提问都变、会话不变 ⇒ **稳的那个在前**。
  **Lesson 1470 — 兜底要「短 id」，不能「借一个名字」。** 左栏列表是
  异步刷新的：`currentSessionId` 可能指向一个**还不在 `sessions` 里**的
  会话。此时显示**别的会话的 title** 比什么都不显示更糟 —— 用户会以为
  消息要去一个它不去的地方。⇒ 显示自己的短 id（`sess-1`），永远不借用。
  **Lesson 1471 — 一条 pin 读整块的 `textContent`，可能量的是旁边
  的静态标签。** 我的 R396 断言读的是整块会话元素的 `textContent`，而
  元素里还有静态字形 `🗂` ⇒ 名字置空（M6）时断言照样绿。
  **是变异台抓出来的，不是 review 抓出来的** ⇒ 断言要读**被测的那个
  元素本身**。
  **Lesson 1472 — 变异台的比对口径本身会被量具坑到。** 第一版比对用
  `it()` 标题的**全等**，而实际标题带破折号后半句 ⇒ 8 个变异全被判
  「MISSING red」，可红的**条数**其实逐条相符 ⇒ 改成**前缀唯一匹配**
  （一个针脚落在两处 = 没测到东西）。
  **Lesson 1473 — 「红集合为空」和「量具口径不对」都表现为「没红」，
  但修的方向相反** ⇒ 先打印**红了几条**，再谈哪条没红。
  **Lesson 1474 — 写工具要照着 RPC 清单写，跑过一遍才算写对。**
  `createSession`（legacy 单引擎路径）**会把活动会话切到新会话**，于是
  daemon 拒删（"cannot delete the active session"）⇒ `drop` 必须先
  `loadSession` 切回原来的会话再删。这一条是实跑才暴露的。
  **Lesson 1475 — 「我记错了」也要写下来。** 上一轮我记过「要清
  localStorage 缓存」，**那是错的**：消息缓存早已退休。第一版探针用
  `String(x)` 匹配对象，是**空针**（`String({})` = `"[object Object]"`）
  ⇒ 修正成 `JSON.stringify` 后复查，结论才成立。
  **Lesson 1476 — 同名不同目录的两个 DB 查错地方 ⇒ 「没有残留」的假
  阴性**：记忆层 `~/.aethercode/sessions.db`（`SessionMemoryStore`）与
  会话库 `~/.aethercode/sessions/sessions.db` 同名不同目录。
  **Lesson 1477 — 「放哪儿」是量出来的，不是想出来的。** 第一版把会话名
  放进**输入条**（紧挨 cwd、视线所在）—— 代码写完、测试写完、变异台也绿
  了，**然后被实测否决**：那条输入条**已经排满**（内容 971px / 容器
  1110px，但 flex item 的**基线是 max-content 宽度**，不是当前宽），加一个
  组就把别组挤到**换行** ⇒ 输入条从 26px 撑到 42px（`🧠 思考` 正好 69px，
  挤 2px 就换行）。试了 8 个方案（标签措辞 × 名字上限 × 收缩优先级）全
  FAIL。⇒ **量法**：在**正在跑的旧版**上用 CDP 注入同样的 CSS + markup
  直接量布局 —— 比等一次 9 分钟的重建快得多，而且**正是这次量测否决了
  第一版设计**。⇒ 第二个候选（header）一量：`.header-left` 1015px 宽、
  内容只占 223px ⇒ **790px 余量**，零布局代价。
  **Lesson 1478 — 「0 例跑」和「0 条红」长得一样，含义却相反。** 变异把
  元素移到 `<header>` 外面时，JSX 出现两个根节点 ⇒ 文件编译失败 ⇒ **0
  个用例**跑了 —— 看起来像「变异没生效」，其实是「实验坏了」。⇒ 变异台
  现在显式把 `total === 0` 判为 BAD，并报「变异把构建搞坏了」。
  Doc: `docs/R396-which-conversation-am-i-typing-into.md`.

## Watch out for (R397 additions)

- **许可证门禁之前是**崩**的，不是绿的**（R397）。`node
  scripts/add-license-headers.mjs --check` 抛 `TypeError: Cannot read
  properties of undefined (reading 'trimEnd')`，**一个文件都没报告**。
  根因：`java` 在风格表里**只有块注释**（`{ block: ["/*","*/"] }`）⇒
  `style.line` 是 undefined；而检测器在「文件第一行是行注释」时无条件调
  `renderLineHeader(style.line)` ⇒ 整个门禁在报告第一个文件之前就死了。
  触发文件是 **5 个已提交的 `.java`**（R388k / R390 留下的、用行注释版
  旧头的测试文件）。
  **Lesson 1479 — 一个崩掉的门禁和一个永远通过的门禁，在终端上长得一模
  一样。** 崩溃打印一个 TypeError 栈；「没有缺头的文件」打印一行统计 ——
  两者都不是「PASS」。⇒ 这个工具**不在 CI 上**（`test.yml` 只跑 vitest /
  node --test / smoke），所以没人看见它已经哑了多久。
  **Lesson 1480 — 「门禁能跑」和「门禁在跑」是两件事**：要么接进 CI，要么
  在改代码之前**先跑一次它**，否则你不知道它已经死了多久。
  **Lesson 1481 — 崩溃的修法往往就是契约本身**：块注释语言**没有**行注释
  形式 ⇒ 这种文件**不是**「已经有规范头」⇒ 它**必须**迁移。守卫不是
  「加个 null check 免得炸」，是**把语义说全**。
  ⇒ 修法：① `alreadyHasHeaderAtTop` 加 `if (!style.line) return false;`；
  ② 5 个 `.java` 用**门禁自己的** `renderBlockHeader()` 迁移成块注释形式
  （头以下逐字节断言未变）；③ `scripts/test_license_headers.py` 新增一条
  崩溃回归用例（`scenario` 助手**先**断言「工具退出码为 0」⇒ **崩溃本身
  被钉住**）⇒ 工具自身回归 **11/11 绿**，把守卫去掉该用例**精确变红**。
  ⇒ 还剩 6 个缺头的文件，**全在 `aethercode-tui/**`**（用户在途的 R389
  模块，本轮不碰）⇒ 门禁现在能正常报告，等那摊活干完就能变绿。
  Doc: `docs/R397-licence-gate-crash.md`.

## Watch out for (R398 additions)

- **daemon 重启后，桌面端会落到字面量 `"default"` 这个会话上**（R398）。
  `Main.buildEngineForSession("default")`（`Main.java:830`）让 daemon 的引擎
  以 `"default"` 起步；`listSessions.current` / `getState.sessionId` 报的就是
  它（`AetherCodeMethods:6137` / `:2799`）；桌面端
  `currentSessionId: state?.sessionId ?? null`（`store/index.ts:4792`）
  **照单全收**，再 `hydrateTranscript` 拉那个会话的消息 ⇒ 用户被丢回**不是他的**
  会话。而 `"default"` **恰好是磁盘上一个真实会话的 id**（本机是用户的老 RAG
  对话，1846 条消息），**而且在回收站里** ⇒ 下一条消息会写进回收站。
  ⇒ 修法：daemon 启动时按「**指针 → 启动会话 → 最近使用的存活会话**」三级选
  一个（`DaemonRunner.restoreActiveSession`）；指针由引擎在**会话 id 变了**的
  两处（`loadSession` **和** `createSession`）写进会话库的 `active-session.txt`
  （`SessionStore.markActive`）。桌面端**零改动**（它照单全收是对的，daemon
  之前给的值是错的）；TUI 也走 daemon ⇒ 自动受益。
  **Lesson 1482 — 「恢复到最后打开的」和「恢复到最后写入的」是两件事。**
  `last_used_at` 记的是**写**；「点开一个旧会话读一读」这个动作**不写**它
  ⇒ 按它恢复会恢复到错的会话 ⇒ 这件事必须**单独记**，且必须记在**语义上**的
  唯一变化点。
  **Lesson 1483 — 一对「降级路径不同步」的列表方法，合起来过滤不出正确答案。**
  `list()` 在 SQLite 读不出来时降级成**目录扫描**（看得见软删除留下的 JSONL），
  `listTrashed()` 在同样情况下**返回空** ⇒ 两者合起来过滤，**回收站里的会话
  会被判成活的** ⇒ 要判「这个会话还活着吗」就去问**索引本身**（一次行查询看
  `trashed_at`），不要用两个降级行为不一致的列表去凑。
  **Lesson 1484 — 「会话 id 变了的地方」不一定只有一个。** 第一版只在
  `loadSession` 里记指针，漏了 `createSession` —— 后者**不走**前者（它自己铸 id、
  自己换 transcript）⇒ 找「唯一的地方」要按**语义**找，不是按**调用链**找；
  而「＋ 新建会话」比「点开已有会话」更常见 ⇒ 漏掉它的后果更常见。
  **Lesson 1485 — 「索引读不出来」和「这个东西确实没了」不能同一种处理。**
  `sessionState` 分四种：`ALIVE` / `TRASHED` / `GONE` / `UNKNOWN`。`UNKNOWN`
  单列：指针指着它 ⇒ **不恢复但不清**（下次再看）；并进「没了」⇒ 一次暂时的
  数据库故障就永久清掉了指针。
  **Lesson 1486 — 指针要有「死了怎么办」的分支，而且要**忘掉**而不是重试。**
  死指针留着 ⇒ **每一次**启动都重试一次失败。
  **Lesson 1487 — 修好之后，**第一次**运行必须也是对的，否则用户会说「没修好」。**
  指针要等用户切过一次会话才有内容 ⇒ 升级后的**第一次**启动没有指针 ⇒ 旧行为
  照旧 ⇒ 而旧行为恰好就是「掉进回收站」⇒ 还得有第 3 条兜底（启动会话在回收站
  ⇒ 换到最近使用的存活会话），并用**专门的变异 M5** 钉住它。
  **Lesson 1488 — 突变打在副本上，工作树就结构上不可能留下残骸。** 本轮把整棵
  源码树复制到仓库外（`D:\work\tmp\r398-mutant`）再改 ⇒ 「变异残留伪装成设计
  决定」（它躲得过红集合推导、躲得过 MISSING 形态的端到端失败）**在结构上**就
  不可能发生；副本保留 `target/` ⇒ 每个变异只重编一个模块，不是整条 reactor。
  **Lesson 1489 — 跨模块测「红集合」时，红集合天生是残缺的，除非 reactor 跑到底。**
  surefire 失败 ⇒ 模块失败 ⇒ **reactor 停在第一个红模块** ⇒ 后面的模块
  **根本没跑** ⇒ 解析出来的是「core 有 5 条红」—— 对一个 core 变异来说完全
  说得通，**没有任何东西会报警**。⇒ 跨模块测红集合必须
  `-Dmaven.test.failure.ignore=true`（让 surefire 记录失败但不中断 reactor）。
  **Lesson 1490 — 同步副本时，时间戳会被保留 ⇒ 增量编译让上一轮的变异 class
  活下来。** **Windows 的 `CopyFile` 保留源文件时间戳**（Node 的
  `copyFileSync` 走的就是它）⇒ 副本里的 `.java` 带着工作树的旧 mtime ⇒
  maven 增量编译看到「.java 比 `.class` 旧」⇒ **不重编** ⇒ 上一轮变异的
  `.class` 活了下来 ⇒ 这一轮的**基线**跑出上一轮的红集合（11 条，条条对得上
  设计！）。⇒ **修法不是「小心一点地同步」，而是「让残留无处可藏」**：每轮跑
  之前删掉被测模块的 `target/classes`。（跨平台的通用做法：同步之后**显式把
  mtime 拨到当前**，或直接删产物。）
  **Lesson 1491 — 量具的输出也要清：surefire 的 XML 报告是上一轮的残留。**
  「这一轮没跑到这个模块」会读到**上一轮**的报告 ⇒ 红集合看起来完全正常。
  ⇒ 每轮跑之前删掉 `target/surefire-reports`；并加一条守卫：**三个测试类的
  报告必须都在**，少一个就判「量具没读到东西」而不是「变异没生效」。
  **Lesson 1492 — 量具的输出要归一化再比，否则你会去改「设计」而不是改「量具」。**
  两个具体的坑：① `<testcase[^>]*name="…"` 里的 `[^>]*` **贪婪** ⇒ 抓到的是
  `classname="…"` 的那个 `name=` ⇒ 失败用例的名字全变成类名（要写
  `<testcase\s+name="`）；② surefire 的 `name` 是「方法名 + 参数列表」
  （`foo(Path)`）⇒ 两边都要去掉 `(…)` 再比。
  ⇒ **先怀疑量具，再怀疑设计** —— 否则会去改一条本来正确的设计来迁就量具。
  **Lesson 1493 — 被另一个进程改写的「状态」：你刚才看过的状态，不一定是它现在的状态。**
  实机验证 A 的第一轮失败了：daemon 日志说「**restored** the active session」，
  而不是兜底那一条 ⇒ 它**找到了指针**，可我明明刚把指针挪走。原因是**顺序**：
  我先挪指针、后杀 daemon，而**旧 daemon 还活着的那两秒里它自己又把指针写回去
  了**（它是新代码，`loadSession` 会记录指针）。⇒ 修法不是「再等久一点」，而是
  **把顺序反过来**：**先杀进程，再动被测状态，再启动**。⇒ 凡是「某个活着的进程
  会写这个文件」的实验，**被测文件必须在那个进程死掉之后才能动**。
  Doc: `docs/R398-daemon-restart-session-restore.md`.

## Watch out for (R400 additions)

- **客户端的「取消」不带标识，就等于没有取消**（R400）。
  daemon 的 `cancel` 处理器**强制要求** `runId`（`stringOrThrow(p, "runId")`），
  而桌面端的 `cancel() { return this.call('cancel'); }` **一个参数都不传** ⇒
  daemon 回 `-32602 missing required string field: runId` ⇒ 桌面端用
  `catch {}` **把它吞了**。UI 把 `isStreaming` 翻成 false（**看起来停了**），
  daemon 继续流式输出 ⇒ 用户看到「明明已经停止了，结果隔了一会儿自己又继续跑」。
  ⇒ **R721 的四层硬取消（future flag → `thread.interrupt()` →
  `destroyForcibly()` → `Thread.stop()`）全部排在参数校验之后，一次都没执行过。**
  ⇒ 修法：`runId` 改成**可选**，回落链 = 显式 `runId` → 显式 `sessionId` →
  引擎当前会话 → **该会话在 `sessionRunLock` 里登记的当前 run**。**daemon 是归属方，
  它知道谁在跑**，所以「取消这个会话当前的 run」不需要客户端记住 id。
  ⇒ **客户端的失败不能静默**：daemon 拒绝了就落一条 `[停止失败]` 的 error message
  —— 一个静默失败的停止按钮，和一个不存在的停止按钮，在用户眼里是同一个东西。
  ⇒ 参考 TUI：它一直有 `state.activeRunId`，cancel 带 `{runId}`，所以**它是好的**。
  ⇒ **Lesson 1240 — 「一个必需的参数」可以是一条比它更长的依赖链的死结**：
  客户端没有那个值时，不是「传一个假的」，而是**让服务端自己查得到**。

- **★ reactive 流遇 interrupt 是「完成」，不是「抛异常」 ★**（R400）。
  引擎 park 在 `currentLlmIt.hasNext()` 等下一个 chunk 时，daemon 的 cancel 调
  `thread.interrupt()` ⇒ **Reactive pipeline 把它当成「取消订阅」，于是把 flux
  COMPLETE 掉**（不是抛异常）⇒ `hasNext()` 返回 `false` ⇒ 引擎把**被截断的流**
  读成了「模型正常说完」⇒ run 以**干净的 end-of-turn 理由**结束。
  ⇒ 后果有两个，都很贵：① 渲染器显示「✓Done」而不是「⏹ 已停止」；
  ② `StreamEvent.isDeterministicHardStopOf` **不含** end-of-turn ⇒ boulder hook 的
  硬停闸门不命中 ⇒ **2 秒倒计时仍可能把用户刚杀掉的 run 复活**。
  ⇒ **R721 的 `Thread.interrupted()` 检查点抓不到这个形状** —— 它只在引擎
  **推进迭代**时执行，而引擎正阻塞在 `hasNext()` 里面。
  ⇒ 修法：在「iterator 耗尽」这条路上加分支 —— 耗尽**且**中断标志置位 ⇒ 以裸 kind
  `cancelled` 结束并发终端帧。**未被中断的线程标志是清的**，所以正常路径完全不受影响
  （反向用例 `anUninterruptedRunStillEndsCleanly` 钉住这一点）。
  ⇒ **Lesson 1241 — 「流结束了」有不止一种含义**：正常耗尽、被上游截断、被中断、
  被取消。**任何读「流结束了」的代码都必须问一句「是哪种」**，否则「结束了」会被
  读成「正常结束」。
  ⇒ **Lesson 1242 — 分类法要由**产生事件的那一层**拥有**。`cancelled` 不是失败
  （daemon 的 `isErrorOutcomeOf` 明确排除它，wire 上是 `isError: false`），
  但桌面端的**本地兜底列表**在 daemon 已经表态时仍被查询 ⇒ 本地列表**盖过**了
  daemon 的判断 ⇒ 每次用户主动停止都渲染成「● Failed (cancelled)」+ ↻ 重试按钮。
  **而这在 cancel 从未生效时是看不见的**（没有任何 run 会以 `cancelled` 结束）⇒
  **「让取消生效」和「取消不算失败」必须同时落地，否则修一个就制造另一个。**

- **★ 源码 pin 测试的「字符窗口」是硬约束，长注释不能放函数体里 ★**（R400）。
  `QueryEngineR735Test.tryAdvance_hasOuterTryCatchRuntimeException` 在
  `tryAdvance` 的签名之后开一个 **60,000 字符窗口**找 `"runtime_exception"`。
  在 `tryAdvance` 里加 2,949 字符的注释 ⇒ 那个字面量被推出窗口 ⇒ **红**，
  而代码本身完全正确。窗口原本的余量只有 2,186 字符。
  ⇒ 修法：**把完整分析挪到类的 javadoc 上**（它在签名之前，不占窗口），
  函数体里只留十几行短说明。**这与「长注释放接口声明上」是同一条规则。**
  ⇒ **Lesson 1243 — 一个 pin 的「窗口」是它的承重结构**：改代码时必须同时看
  窗口还剩多少余量，而不是「我加的注释在窗口内就行」。
  ⇒ 顺带：**`QueryEngineR735Test` 扫源码里的 `stopReason = "…"` 赋值形状** ⇒
  **注释里复现那个形状会被当成一个真的终止分支**（Lesson 1057）。

- **★ 量具自检：一条用例可以「断言了它没设置的东西」 ★**（R400）。
  `cancelR400.test.ts` 有一条「run 结束时 run id 必须被释放」—— 它**从没把
  `activeRunId` 设成非空**，于是断言的是本来就为 null 的值 ⇒ **删掉释放逻辑它照样绿**。
  是**变异**把它照出来的（M5：删掉 `activeRunId: null` ⇒ 红集合为空）。
  ⇒ 修法：先把 `activeRunId` 设成 `'run-7'`，再断言它变回 null。
  ⇒ **Lesson 1244 — 「红集合为空」先问「变异生效了吗」，再问「量具读到东西了吗」**；
  而这一次的答案是第三种：**断言本身落在一个永远成立的取值上**。
  ⇒ 顺带：W1 变异（注释掉 `stopReason = "cancelled"`）**也没有红** —— 因为分支里
  发出的 `RunEnd` 用的是**字面量** `"cancelled"`，不是那个变量 ⇒ **变异打在了
  不被测量的路径上**。**真正的变异是「整个修复前代码」**（`git checkout` 回 HEAD），
  它给出的失败信息 `expected: <cancelled> but was: <end_turn>` 与实机观测**逐字一致**。

- **★ 实机验证要打「正在运行的 daemon」，而且要能区分三种失败 ★**（R400）。
  第一层修复（daemon 回落 + 桌面端带 runId）做完后，实机打 daemon 发现 cancel
  **已经到达引擎**（流真的停了，零后续 delta），**但 stopReason 还是 `end_turn`** ——
  这不是噪音，它指向上面那条 reactive 的根因。**只跑单元测试看不到这一层**：
  测试的 fake client 不会复现「reactive 遇 interrupt 变 COMPLETE」这个形状。
  ⇒ 判据要能区分：**cancel 没到达** / **到达了但理由不对** / **理由对了但自动续跑没停**。
  本轮用三个读数分开：`cancel` 的返回体、终端帧的 `stopReason`、
  以及「cancel 之后是否还有 delta / 是否出现第二个 `run_start` / 是否广播了 countdown」。
  ⇒ 实机跑在**一次性会话**里（`scripts/oneshot-session.mjs open|verify|drop`），
  跑完 verify 确认没有泄漏进用户自己的会话，再 drop。
  ⇒ **Lesson 1245 — 「停下来了」和「以什么理由停下来」是两个不同的量**，
  而只有一个会被单元测试看见。

- **★ 「stop 一切」要在服务端做，客户端分两次调用会留窗口 ★**（R400）。
  boulder hook 在 run 以「还有未完成 todo」结束后排一个 **2 秒**倒计时，到点
  **重新发起 LLM 调用**。所以「停止」的语义必须包含**取消已排的倒计时** +
  **关闭自动续跑**（`setContinuationStopped`）。
  ⇒ **这必须在 daemon 侧一次做完**：客户端若分两次 RPC 调用（先 cancel 再
  `setContinuationStopped`），**中间那个窗口里倒计时就可能开火** —— 而倒计时的
  全部工作就是重新提示引擎，那正是用户刚说「不要」的事。
  ⇒ 标志由**下一次用户 prompt** 复位 ⇒ 「停止」持续到用户再次开口，而不是永远。
  ⇒ **Lesson 1246 — 一个「统一语义」的动作（停止一切）不能拆成多个客户端往返**：
  中间态必须是服务端不可能被观察到的。
  ⇒ 桌面端此前对 `todo_continuation_countdown` **零引用** ⇒ 那 2 秒窗口里
  **没有任何提示** ⇒ 现在是一个带「停止自动续跑」按钮的 sticky toast。

- **★ 一条承诺要在**它自己声称的那个契约**上修 ★**（R400）。
  daemon 侧 `cancel` 的回落让 cancel 到达了引擎；引擎侧那句「reactive 遇中断是
  COMPLETE」解释了为什么终端帧的理由是错的。**两边都要改**，因为契约分两层：
  「取消到达了」和「被取消的 run 以 `cancelled` 结束」是**两个不同的承诺**，
  而下游（渲染器 / boulder hook 的硬停闸门 / 指标 / 审计）读的是**第二个**。
  ⇒ **Lesson 1247 — 一个用户可见的动作往往由多层契约拼成**；只修最外层
  （「按钮发出去了」）会让内层继续说错话，而内层的错话**下游读得到**。
  Doc: `docs/R400-cancel-intent-checkpoint-design.md`.

## Watch out for (R401 additions)

- **★ 意图路由：没有被要求「动手」的意图，一律不给写工具 ★**（R401）。
  用户报的问题是「概念性问题被当成代码任务，生成一堆莫名其妙的代码」。
  修法分两层：**prompt 指令是软的**（模型可以不听），**工具表收窄是硬的**
  （模型看不到被裁的工具 ⇒ 调不到）。
  ⇒ `core/profile/ProfileRegistry` 的表编码一条规则：
  `file_write` / `file_edit` / `notebook_edit` 只在 **CODE_CHANGE / DIAGNOSE / OPS**
  三个意图下活着。`UNCERTAIN` 映射到 **`navigator`（只读）** ——
  「认不出来」绝不能变成「那就写点文件」。
  ⇒ **Lesson 1248 — 默认姿态必须是安全的那一档**：分类器的**精度**因此变便宜了
  （误判最多浪费一轮，下一轮重新分类就恢复），而写工具一旦放出去是**不可逆**的。
  ⇒ 顺带：`researcher` 连 `bash` 都不给（概念查询没理由在用户仓库里跑命令）。
  ⇒ **Lesson 1257 — 「禁掉 X」不蕴含「X 做不到」：每多一条能达成 X 的通路，就要多禁一条。**
  写工具被禁了，**shell 还在** —— 而 `echo x > f` / `sed -i` 都是写入。
  ⇒ 实机把这个洞测出来了（见下面的 Lesson 1258）：初版 `analyst` 禁写工具但留 `bash`，
  模型在 `file_write` 被拒 6 次之后**改用 shell 把文件写了出来** ⇒「只读」退化成**提示词**。
  ⇒ 修法：**凡是禁写工具的档案，一律连 `bash` 一起禁**（`ProfileRegistry.READ_ONLY_DENY`），
  只读工具（`file_read` / `grep` / `glob`）保留 —— 它们改不了任何东西。
  代价：只读档案不能跑 `git log` 了。**接受** —— 一个「结构上只读」的承诺值这个价。
  ⇒ 钉死：`ProfileRegistryR401Test.aProfileWithoutTheWriteToolsHasNoShellEither`
  （遍历所有档案的结构性断言）。
  ⇒ **工具名必须是真名**：写错一个名字 ⇒ 收窄静默失效（池子里根本没那个工具可禁），
  症状是「问问题又开始生成文件了」而日志里什么都没有。
  `ProfileRegistryToolNamesR401Test` 把每个名字对 `StandardTools.all()` 逐个核。

- **★ 收窄要同时作用于「模型看到的」和「执行器解析的」 ★**（R401）。
  只裁前者 = 模型看不见了，但执行器**仍然解析得到** ⇒ 一个幻觉出来的
  `file_write` 块照样写进用户的仓库。
  ⇒ 两处都要走同一个 `ProfileRegistry.prune`：
  模型侧 `QueryEngine` 传 `visibleTools` 给 `ChatClient.stream`；
  执行器侧 `StreamingToolExecutor.run(batch, appState, toolPool)` 拿**同一个池子**。
  ⇒ **Lesson 1249 — 一个「限制」往往有两条通路**；只堵一条，洞还在另一条。

- **★ 惰性 Stream 会让 `finally` 里的清理早于消费 ★**（R401）。
  `AppState.pushToolPoolOverride` 在 `AetherCodeEngine.query` 的 `finally` 里 pop，
  但那个方法返回的是**惰性 Stream** ⇒ pop 发生在流被消费**之前**
  ⇒ 线程本地的收窄池在任何一次 LLM 调用之前就没了。
  ⇒ **R90-B 的「子代理工具池在引擎层收窄」从未真正生效** —— 子代理的 role
  至今只靠 prompt 软约束。
  ⇒ 修法：**显式传参**（收窄后的池作为 `RunContext` 的一部分一路传到执行器）。
  ⇒ **Lesson 1250 — 依赖「调用即执行」的假设去清理状态，在惰性求值下会提前生效**。

- **★ 引擎会重入自己 ⇒ 运行态上下文必须用值传递，不能用字段 ★**（R401）。
  `AetherCodeEngine` 用 `streamingToolExecutor.withSubagentEngine(this)` 把**自己**
  交给 `spawn_agent` ⇒ 子代理复用**同一个** `QueryEngine`。
  ⇒ 姿态（intent / profile / 收窄后的池）若放在引擎字段上，**子代理的 turn 会覆盖
  父代理的**，父代理剩下的 turn 就悄悄跑在子代理的姿态下。
  ⇒ 修法：`RunContext`（一个 record）在 turn 开始时创建一次，被该 turn 的
  Spliterator **局部捕获**；父子各持一份，互不干扰。
  ⇒ **Lesson 1251 — 「这个引擎会不会被自己重入」决定了运行态该放在哪**：
  会 ⇒ 传值；不会 ⇒ 字段（更快，但不是这里）。

- **★ 新 RPC 必须在 stdio 和 HTTP 两边注册 ★**（R401）。
  `AetherCodeMethods.registerAll()`（stdio）与 `HttpJsonRpcServer` 里**手写的
  switch**（HTTP+WS，桌面端走的就是这条）是两个**独立**的派发表。
  只注册一边 ⇒ 一半客户端拿到 `-32601`（Lesson 1022 的 `memory/*` 缺口）。
  ⇒ `setProfile` 两边都注册了，并分别被钉住：`registerAll` 用
  `dispatcher.hasMethod` 功能性验证，HTTP switch 用源码 pin。

- **★ 量具跑在错误的目录 ⇒ exit=1 与「测试失败」长得一模一样 ★**（R401）。
  本轮变异脚本第一版在**仓库根目录**跑 mvn（`pom.xml` 在 `aethercode/`）⇒
  报 `Could not find the selected project in the reactor` ⇒ **exit=1**，
  而红集合提取不到任何东西 ⇒ **9 个变异全部显示「存活」**。
  三层量具缺陷叠在一起才造出这个假象：① 工作目录错 ② `2>&1` 得到的是
  `ErrorRecord` 对象而不是字符串（正则匹配不上）③ 异常中断时脚本死在还原之前
  ⇒ **变异残留在源码里**（第 397 行还留着 `if (false && concept)`）。
  ⇒ **Lesson 1252 — 「红集合为空」有三种原因（变异没生效 / 量具读不到 /
  断言落空），而 exit code 只会告诉你「失败了」，不会告诉你是哪一种**。
  ⇒ 修法（脚本级）：`try/finally` 包住每个变异并**逐字节校验还原**
  （SHA256 前后一致）；把输出 `ForEach-Object { [string]$_ }` **字符串化**再匹配；
  **在正确的目录**跑 mvn。

- **★ 一个 pin 报告「保护的东西没了」，而它就在那儿 ⇒ 量具坏了，不是代码坏了 ★**（R401）。
  R401 往 `QueryEngine` 里加了约 600 字符，把 `QueryEngineR735Test` 的
  **60 000 字符窗口**顶破了 ⇒ `tryAdvance_hasOuterTryCatchRuntimeException` 变红。
  量一下就知道：`catch (Throwable t)` 在偏移 18 899、`runtime_exception` 在 **60 110**
  —— **差 110 字符**。实现完好，是 pin 的量具不够宽。
  ⇒ **Lesson 1253 — 先分清「实现坏了」和「量具坏了」**：两者的修法相反
  （改代码 vs 换量具），而症状看起来一模一样。
  ⇒ 而顺着这条线查下去，发现了**更糟的两件事**：
  ① 旧 pin 搜的是**裸词** `runtime_exception`，而该词第一次出现是 catch 里的
  一句**注释**（「stopReason is prefixed `runtime_exception` so …」），
  真正的**赋值**在 2.5 kB 之外、**窗口之外** ⇒ **这个 pin 一直是空转的**：
  它声称验「catch 把异常翻译成 RunEnd」，实际验的是散文里提了一句。
  ② 字符窗口是**排版**的代理，不是**契约**的代理 ⇒ 方法会长；契约不会。
  ⇒ 修法：pin 改用**结构锚点**（找赋值 → 括号匹配找外层 catch → 要求 RunEnd
  在同一块内 → 要求整块在 `tryAdvance` 的方法体内），匹配器跳过
  注释 / 字符串 / 字符字面量 / 文本块 ⇒ 方法可以随意变长。
  ⇒ **Lesson 1254 — 断言被散文满足 = 这个断言是空转的**。搜裸词永远搜得到
  注释；搜「赋值形状」才搜得到代码。
  ⇒ **Lesson 1255 — 字符窗口是排版的代理，不是契约的代理**。
  ⇒ **Lesson 1256 — 阴性对照是必需的**：一个「所有变异都红」的 pin 也可能只是
  「所有东西都红」。本轮 4 个变异：3 个真实缺陷（外层 catch 改类型 / 字面量改名 /
  去掉终端 RunEnd）**新 pin 全红、旧 pin 全绿**；第 4 个只改注释 ⇒ 两者都绿。
  ⇒ 括号匹配器**带自测**（`matchBrace_ignoresBracesInCommentsAndLiterals`）：
  一个没有自测的扫描器，它的 bug 会被「恰好撞上它的那个门禁」发现——那不叫计划。
  ⇒ **Lesson 1258 — 单元测试测「工具被裁了」，测不到「工具被绕过」。**
  绕过是**模型的选择**，不是代码的路径 ⇒ 只有实机能测到。
  实机做法：同一个 prompt、同一个会话、**唯一变量是档案** ——
  override=只读档案时文件**没**被创建；override=auto 时文件**被**创建 ⇒ 档案决定写能力。
  顺带：实机还测到「模型调了 7 次 `bash`，7 次全被拒 `unknown tool: bash`」
  ⇒ **执行器确实按裁剪后的池子解析工具**，凭记忆写出的工具名会被当场拒绝。
  ⇒ 顺带：`QueryEngine` 里 R401 的长注释也压短了（项目约定：函数体只留短说明，
  长注释放**类 javadoc**），减少任何窗口型 pin 的压力。
  Doc: `docs/R401-intent-profile-routing.md`.

## Watch out for (R403 additions)

- **★ 「第二次查找」是一个会自己失败的查找 ★**（R403）。
  取消打点必须落在**跑这次 run 的那个引擎**上。第一版实现是**按 sessionId 再查一遍**
  （`resolveRpcTarget`）⇒ 没装 `SessionManager` 的宿主（单引擎 CLI / 旧 daemon 路径）
  查出来是 `null` ⇒ **打点被静默跳过**：daemon 里好好的，别的宿主里这个功能
  **根本不存在**。⇒ 修法：query 启动 run 时把**归属引擎**和**线程**一起登记
  （`runEngines`），取消时读这个**事实**，不再重新推导。
  ⇒ **Lesson 1494 — 一个功能的第二次查找，是一个会自己失败的查找。**
  能记录成事实的（谁拥有这个 run），就不要在事后重新推导。

- **★ 「在中断之后查归属」和 run 的 teardown 赛跑 ★**（R403）。
  归属是从 `runEngines` 里读的，而 `thread.interrupt()` **正好让 worker 收尾**，
  收尾会把这次 run 从 `inFlight` / `runThreads` / `runEngines` 里删掉
  ⇒ **读归属的时机和删除的时机赛跑**。
  ⇒ 表现是**偶发**：变异验证的**基线跑红、单跑绿** ⇒ 那不是测试的问题，
  是实现的竞态。⇒ 修法：**归属必须在中断之前捕获**（读一次，存成局部变量）。
  ⇒ **Lesson 1495 — 一次绿不等于绿**：门禁的基线要**连跑三次**；
  偶发红的测试和偶发绿的实现是同一件事的两面。
  ⇒ **Lesson 1496 — 竞态的正确修法是「把事实提前捕获」，不是「多读一次」。**

- **★ 内存与磁盘必须共用同一条驱逐规则 ★**（R403）。
  checkpoint 的内存上限是 64（`MAX_CHECKPOINTS`）。落盘之后如果磁盘**另有一套上限**，
  重启后 load 出来的点数就可能和用户刚才看到的**不一样** ⇒ 用户看到菜单「多了一项」
  或「少了一项」，而两种都没有人解释过。
  ⇒ 修法：驱逐逻辑只有**一处**（`CodeCheckpointStore.evictIfNeeded`），
  **内存与磁盘同时清**。
  ⇒ **Lesson 1497 — 两份存储两套上限，重启就是一次静默的分叉。**

- **★ 计数器归零就是一句谎话 ★**（R403）。
  「这个会话丢了多少个点」这个计数，**重启后归零** ⇒ 菜单从「point 40」开始，
  而报出来的是「0 个被丢弃」⇒ **谎报「没丢过」**。计数也必须落盘（`state.json`）。
  ⇒ 同理：`clear()` **不回收**这个计数（内存里原本就是这样，磁盘上要跟上）。
  ⇒ **Lesson 1498 — 一个「重置为 0」的计数器，是在说一件没有发生过的事。**

- **★ 落盘的点必须自带它的文件清单 ★**（R403）。
  老的 checkpoint 是**从 transcript 反推**「这轮碰过哪些文件」的（扫 tool_use 块）。
  跨重启之后 transcript 已经变了 ⇒ **反推出来的集合是另一个集合** ⇒ 恢复会
  **动到错的文件**。⇒ 修法：落盘时把「快照内容 + 当时的 transcript 位置 +
  files 列表」当作**一个整体**存下 ⇒ 这同时是 R400 §3.3 里 G6 的解法。
  ⇒ **Lesson 1499 — 从「现在的东西」重新推导「当时的东西」，得到的一定是另一个东西。**

- **★ 缺失的 blob 不是空文件 ★**（R403）。
  快照的 blob 没了（磁盘清理 / 杀软隔离）⇒ 诚实的状态是**「不可恢复」**，
  不是「内容为空」⇒ 恢复时**跳过并报告**；写成 `""` 会把用户的代码**抹成空文件**。
  ⇒ **Lesson 1500 — 「不知道」和「零」是两件事，把前者写成后者就是数据损坏。**

- **★ 「取消点」不是「撤销这一轮」 ★**（R403）。
  取消点保存的是**取消那一刻的半成品状态**（R400 §3.4 的 C 语义），
  它的对话锚点是**被取消那一轮的 user 消息**（那一轮没跑完，半截消息不是可续写的对话）。
  ⇒ 「撤销这一轮的部分改动」由**上一轮的 turn 边界点**承担，
  而它有一个**已知缺口**：**这一轮新建的文件不在那个点里**
  （打点时模型还没决定要写哪些文件）⇒ 补这个要**工具级前置快照**，
  是 G2 的另一半，**本轮明确不做**。
  ⇒ ⇒ **不要用「取消点」冒充「撤销这一轮」** —— 那是拿一个没实现的能力当卖点。
  ⇒ **Lesson 1501 — 一个能力有缺口时，正确的做法是写清楚缺口，
  不是换一个近似的东西顶上。**

- **★ 渲染器不许从摘要散文里猜类型 ★**（R403）。
  turn 点和取消点是**两件不同的事**（「一轮即将开始」vs「run 停在这里」），
  **只有 daemon 知道是哪一个** ⇒ `kind` 进 record、进磁盘、进 wire。
  渲染器从 `summary` 的文字去猜 = 把散文当契约（R378 的老毛病）。
  ⇒ **Lesson 1502 — 分类要由产生它的那一层拥有，散文不是分类。**

- **★ 无头客户端不答权限询问 ⇒ 不是「被拒绝」，是「整条 run 挂死」 ★**（R403 实机）。
  DEFAULT 权限模式下写工具是 **ask**：`ProjectPermissionPolicy.check` 返回一个
  future，只有客户端调 `permissionResponse` 才完成 ⇒ `StreamingToolExecutor`
  停在 `policy.check(...).get()` ⇒ 整个 run 冻结，直到 prompter 的 5 分钟超时。
  实机症状：**模型几秒内就调了 `file_write`，但文件不落盘、`run_end` 永远不来**。
  ⇒ 任何脚本化实机验证都必须**扮演客户端**：WS 收到 `permission_request` 就回
  `permissionResponse{decision:"allow"}`（与桌面端点「允许」同一条路）。
  ⇒ deny 规则在 ask **之前**求值 ⇒ 「拒 bash + 其余自动放行」是安全组合。
  ⇒ **Lesson 1503 — 一个「等用户回答」的设计，在没有用户的地方是挂死，不是拒绝。**

- **★ 断言「模型没调 X 工具」是错的断言，该断言的是「结果」 ★**（R403 实机）。
  脚本断言「transcript 里不能出现 bash」⇒ 红了 ⇒ 但同一轮的内容级泄漏检查显示
  **只多出一个该有的文件**，而那次 bash 调用 `isError=true`、理由是 deny 规则 ⇒
  模型写完文件想用 bash 验证，被拒，改用 `file_read` ⇒ **写通道从未被绕过**。
  ⇒ 断言改成「**每个 bash 调用都被拒**」＋「**工作目录里只有该有的文件**」。
  ⇒ 前者量工具名，后者量结果；**后者才是那个不变式**。
  ⇒ **Lesson 1504 — 断言要钉住不变式，不是模型的行为习惯。**
  ⇒ 同源的一条：turn 边界点在**该轮用户消息追加之前**触发 ⇒ 「第一个 turn 点里有
  这个文件」是**关于设计的假断言**；正确的问法是「**有没有**一个 turn 点装着它」。

- **★ 实机脚本的量具错误要和产品缺陷分开算 ★**（R403 实机）。
  本轮实机红过两次，**两次都是脚本自己的错**：一次 `createSession` 返回的是对象
  而脚本按字符串取（`sid = created.sessionId`）；一次把 `Set` 当数组 `.join`。
  ⇒ 每次实机红都先问「**被测物错，还是量具错**」，把量具错修掉再判产品。

Doc: `docs/R403-checkpoint-persistence-cancel-marking.md`.

## Watch out for (R404 additions)

- **★ 限定词也是动词的一部分 ★**（R404）。
  `IntentClassifier.CODE_VERBS` 里 `create` / `add` / `write` / `build` /
  `generate` 只列了**不定**冠词形式（`create a` / `create an`），
  **没有**定冠词形式 ⇒ `create the file X` 判 `UNCERTAIN` ⇒ 只读档案 ⇒
  `file_write` 被裁掉 ⇒ 模型报 6 次 `unknown tool: file_write` 再绕道 shell。
  实机对照：**同一句话只差一个冠词**，`create a` 能写、`create the` 不能写。
  ⇒ 补的是**一个缺失的语法位**，不是「更多词」：`create the` / `add the` /
  `write the` / `build the` / `generate the` / `update the`。
  ⇒ 这些动词之所以要带冠词，是因为它们**和名词同形**
  （`the create method` / `the write path`）—— 而 `the` 和 `a` 一样是限定词，
  消歧能力相同，且限定词必须**跟在动词后面** ⇒ `the create method` 不含 `create the`。
  ⇒ **裸 `update` 刻意不加**：`give me a status update` 是名词短语，
  裸形式会把它读成指令 —— 那正是 R401 要防的失败模式。
  ⇒ **Lesson 1505 — 一个词表的缺口，常常是它漏掉了一个语法位，不是一批词。**

- **★ 改动词表之前先量一遍 ★**（R404）。
  `jshell --class-path aethercode-core/target/classes` 直接跑真分类器，
  20 条提示一次跑完，**哪些落空一目了然**；比读代码猜快得多，也准得多。
  ⇒ 改分类器这类「判定表」的轮次，**先量、后改、再量**。

- **★ 变异台的「抓住 / 漏掉」结论，本身也是一个量具 ★**（R404）。
  本轮变异台的判定式用**非贪婪**的第一捕获组切 surefire 的全限定名
  （`org.aethercode.core.intent.IntentClassifierR404Test.someMethod`），
  于是「方法名」变成了 `rg.aethercode...R404Test.someMethod` ⇒
  **6 个突变全部报「漏掉」，而同一份输出里 6 条期望用例明明都在红集合里**。
  ⇒ **判定的结论必须能从它自己的输出里复核**：
  匹配要用**贪婪**的第一组，再取**最后一段**（`($token -split '\.')[-1]`）。
  ⇒ **Lesson 1506 — 量具读到了正确的数据，也可能把它格式化成一个对不上的形状；
  「报 0 命中」时，先把红集合原样打出来看一眼。**

- **★ 证据文件里的数字也是断言 ★**（R404）。
  surefire 先打**每个测试类**一行 `Tests run: N`，最后才打**总数**行；
  判定式取了第一个匹配 ⇒ 摘要写着 `ran=3`，实际跑了 **11** 例。
  ⇒ 取**最后一个**匹配（唯一没有 `-- in <class>` 后缀的那行）。
  ⇒ **Lesson 1507 — 报告里的数字会被下一个人当真，所以它必须是真的。**


## Watch out for (R402 additions)

- **★ 渲染器不能照着 javadoc 写 ★**（R402）。
  daemon 的 `summarizeFrom` / `summarizeAtCheckpoint` 的 javadoc 写着
  「Summarize UP TO here 是把 summarized 那一侧翻转」、`keepAfter=false` =
  「keep the head」—— **与实现相反**。实现里 head 永远是被总结的那一半、
  tail 永远被保留，两个模式只差**边界那条消息**归谁。
  ⇒ 写桌面端菜单时若照着 javadoc 理解，会把两个按钮的文案写成反的。
  ⇒ **Lesson 1508 — 写客户端读服务端的代码，不读它的文档；
  文档会漂，而代码至少还挂着一个测试。**

- **★ 同一个文件里的两份注释也会互相矛盾 ★**（R402）。
  同一方法的**行内注释**写着「the head is what gets summarised; the tail is
  what survives」，**三十行之外的 javadoc** 写着「the summarised side flipped」。
  ⇒ 一份契约写在 N 个地方就有 N 个状态，**文件内部也不例外**；
  而读者最信的是 javadoc（它是 API 文档，不是行内注释）。
  ⇒ **Lesson 1509 — 契约的副本要按「读者会信哪一份」排序，
  并给最权威的那一份配一个行为测试。**

- **★ 变异台自己坏掉时，报的是「全漏」而不是「没跑」 ★**（R402）。
  本轮变异台连坏三次，三次都伪装成「突变没被抓住」：
  ① 脚本里一处**单引号没闭合** ⇒ PowerShell 解析失败、脚本**从未执行**，
     而磁盘上的总结文件是**上一轮**留下的 ⇒ 读到的是陈的读数；
  ② surefire 打印的失败名带**参数列表**（`...someMethod(Path)`，因为测试方法
     有 `@TempDir` 形参）⇒ 拿到了**正确的红集合**却比错了名字；
  ③ 「文件没变」的分支**没有还原** ⇒ 下一个突变的锚点被上一个突变吃掉了。
  ⇒ 三条修法：**脚本先自检语法**（`Parser::ParseFile`）、
     **比较前剥掉参数列表**（`-replace '\(.*\)$', ''`）、
     **每个突变从源码树重新还原**（不依赖自己留的字节备份）。
  ⇒ **Lesson 1510 — 量具报「全红」时，先证明量具读到了东西：
  总结文件必须由这一轮重写，且量具必须先自检。**

- **★ 一个突变必须改变可观测行为 ★**（R402）。
  M04 第一版改的是「总结器收到谁」（`summarizeNow(head)` → `summarizeNow(tail)`），
  但**装回 transcript 的仍是 tail** ⇒ 最终 transcript 一模一样 ⇒
  量具正确地报「没抓住」。真正的「保留 head」是
  `rebuilt.addAll(tail)` → `rebuilt.addAll(head)`。
  ⇒ **Lesson 1511 — 突变打偏了的时候，量具的「没抓住」是对的；
  先证明突变改变了被观测的东西，再去怀疑测试。**

- **★ 局部构建会吃本地仓库的旧 jar ★**（R402，第二次）。
  `mvn -pl aethercode-protocol test`（**不带 `-am`**）从**本地仓库**解析
  core/sdk ⇒ 那是 R403 之前的旧 jar ⇒ 编译失败
  「找不到符号: 方法 kind()」（R403 才加的）。
  ⇒ 这次的表现是**编译失败**而不是运行时炸 ⇒ 很容易被读成「测试挂了」。
  ⇒ **Lesson 1512 — 跨模块新增 public API 之后，
  局部测试必须带 `-am`（或先 `install` 依赖模块）。**

- **★ 承载错误的地方不能在出错时自己消失 ★**（R402）。
  桌面端菜单的「总结」动作在**失败时也关菜单** ⇒ 错误消息在用户读到之前
  就被卸载了，而对话**并没有**被总结 ⇒ 一个「看起来成功」的失败。
  ⇒ **Lesson 1513 — 失败路径的界面必须让用户看见失败。**

- **★ 服务端用两个名字表示错误，客户端只读一个 ⇒ 另一半失败变成兜底 ★**（R402 实机）。
  daemon 的 checkpoint 方法里：**操作被拒绝**（"no such checkpoint"）走 `reason`，
  **会话没找到**（"no such sessionId"）走 `error`。桌面端菜单原先只读 `reason`
  ⇒ 「会话不存在」这种失败在用户眼里变成了通用兜底文案，
  **分不清「被拒绝了」和「会话没了」**。
  ⇒ 实机是把**原始响应 dump 出来**才发现的：mock 里两个字段都用 `reason`，
  于是这个差异在单测里**不可能出现**。
  ⇒ **Lesson 1514 — 写客户端要读服务端所有的错误出口；
  mock 只覆盖了服务端愿意被覆盖的那部分。**

- **★ 「量具读到了东西」还有第三种坏法：读到的是空的 ★**（R402 实机）。
  形状核对跑了两轮红：
  ① 用户机器上 6 个会话**一个 `checkpoints/` 目录都没有** ⇒ 核对了 0 个点，
  **什么都没证明**；
  ② 点造出来了，但**第 1 轮的边界点装的是「这一轮开跑前」的文件状态** ⇒
  `files` 是空数组 ⇒ 嵌套字段的检查**遍历了空数组、全部空洞通过**。
  ⇒ 造点要**跑两轮**（第 2 轮的边界点才装着第 1 轮写的文件），
  并且断言里要有「**至少有一个点带着文件**」这一条，
  否则「红集合为空」会被读成「形状没问题」。
  ⇒ **Lesson 1515 — 空数组与空集合也是「没量到」的一种；
  断言必须先证明量具手里有东西。**

Doc: `docs/R402-desktop-checkpoint-menu.md`.

## Watch out for (R405 additions)

- **★ 缺的不是词，是一个「位置」 ★**（R405）。
  R404 补了「定冠词形式」（`create the`），R405 面对的是**不带任何限定词**
  的祈使句：`Update pom.xml` / `Modify Foo.java` / `Add tests for the parser` /
  `修改 Foo.java` —— 实测全部 `UNCERTAIN` ⇒ 只读档案 ⇒ `file_write` 被裁掉。
  ⇒ **「再补几个词」这条路是不可完成的**：英语里几乎每个实现动词都有名词义
  （a status update / the write path / an edit / the create method），
  而**名词可以跟在任何动词后面** ⇒ 给动词补齐全部限定词形式补不完。
  ⇒ 真正的判据是**位置**：`Update pom.xml` 的动词**在句首**（祈使位）⇒ 是请求；
  `give me a status update on the migration` 的动词**坐在名词短语里** ⇒ 不是请求。
  ⇒ 实测的**决定性实验**：A 臂 `Update <file>` 与 C 臂 `give me a status
  update` 携带**同一个词**，只有位置不同 ⇒ 姿态不同（builder vs 只读）。
  ⇒ **Lesson 1516 — 补词补不完的时候要找「位置」；判据优先于词表。**

- **★ 同一个判据在不同句式下可以有不同的一半 ★**（R405）。
  祈使位在疑问句与非疑问句里都成立（「句首先出现这个动词」都是「用户要人干活」）；
  但**路径样宾语只在非疑问句里成立** —— `Update pom.xml`（指令）
  与 `what changed in pom.xml?`（关于文件的问题）都点名了同一个文件。
  ⇒ 把「祈使位 OR 路径样宾语」无差别地用 ⇒ `what changed in pom.xml?`
  会被读成请求，而 R404 留下的 pin 要求它是 `ANSWER`。
  ⇒ **Lesson 1517 — 一个复合判据的两半不必有同样的适用范围；
  每一半都要单独问「在这一条路径上它成立吗」。**

- **★ 子串匹配的动词表，必须配一个整词判定 ★**（R405）。
  `CODE_VERBS` 用 `String.contains` 读 ⇒ 裸 `implement` 命中
  `the implementation of LRU` ⇒ **概念问题拿到了写工具**（实测假阳性）。
  ⇒ 修法两步：把裸 `implement` 换成 `implement a/an/the`（与 R404 的
  `create a/an/the` 同形），并把裸 `implement` 放进新表**配整词判定**。
  ⇒ 整词判定 = 拉丁词字符（字母/数字/下划线）不邻接。
  ⇒ 同一条根因还留着一条老账：`the prefixes of the config` 判 `CODE_CHANGE`，
  reason 是 `implementation verb: fix` —— 因为 `pre**fix**es` 里含 `fix`，
  而 `fix` 是 `CODE_VERBS` 里**既有的裸条目**（本轮刻意没动它）。
  ⇒ **Lesson 1518 — 一张用子串匹配的表里，裸动词要付「假阳性」的代价。**

- **★ 中文没有词边界，它的「整词」规则必须自己定 ★**（R405）。
  `修改记录`（变更记录）以 `修改` 开头 ⇒ 拉丁那套（空格分隔）在中文上是错的。
  ⇒ 规则：**中文动词后面不接汉字**才算独立成词
  ⇒ `修改记录` 不是指令，`修改 Foo.java` 是指令。
  ⇒ Java 侧 CJK 范围用 **unicode 转义**（`'\u4e00'`）而不是字面字符，
  否则源码编码一坏，判据就跟着坏。
  ⇒ **Lesson 1519 — 每种语言有自己的词边界规则，别拿一种语言的规则套另一种。**

- **★ `.ps1` 里的 `★` 会把下一行吃掉 ★**（R405，本轮最贵的一条）。
  PowerShell 5.1 读**没有 BOM** 的 `.ps1` 时按 **ANSI** 解码；
  本机 ANSI 码页是 **gb2312**；`★`(U+2605) 的 UTF-8 字节是 `E2 98 85`，
  而 GBK 解码器把 `85` 当**前导字节**，与**下一个字节**配对 ——
  下一个字节是 `0x0A`（**换行**）时，**换行被吞掉**，下一行变成注释的一部分。
  实测后果：一行以 `★` 结尾的注释吃掉了下一行 `$CLS = '...'`
  ⇒ `$CLS` **整轮从未被赋值** ⇒ `Join-Path $src ''` 落到目录上
  ⇒ 6 个突变的锚点全部落空 ⇒ 变异台报「0 caught / 6 missed」。
  ⇒ **真相是台架坏了，不是测试没 pin 住**（形态与 R402 的
  「变异台自己坏掉时报全漏」完全一样）。
  ⇒ 修法三条：① `.ps1` **纯 ASCII**（注释里也别放 `★`）；
  ② 台架**自检**：文件含任何非 ASCII 字节就拒绝运行；
  ③ 台架跑之前**自证读到了东西**：锚点对**源文件**预检（漂移要报「台架坏了」
  而不是「突变存活」）、还原后比哈希、摘要**边跑边写**（崩了不留上一轮的摘要）。
  ⇒ **Lesson 1520 — 「全部漏网」的第一嫌疑是量具坏了，不是被测物坏了；
  而量具必须先证明自己读到了东西，才有权说「一个都没抓住」。**


- **★ 「被拒绝的工具」不等于「模型不会去调它」【R405 实机】**。
  R405 的实机脚本一开始断言「没有 shell 调用偷偷进来」，实测结果是：
  模型确实**调了两次** bash（写完文件想看一眼）。
  但两次都被策略拒绝（`isError=true`），磁盘上**零泄漏**（内容级检查通过：
  工作目录里恰好 2 个文件，内容各自正确）。
  ⇒ 断言钉错了东西：它钉的是**模型的行为**（会不会去调 shell），
  而要钉的是**这个调用的结果**（有没有生效）。
  ⇒ 这正是 R403 已经写下的那条：「断言『模型没调 X 工具』是错的断言，
  该断言的是『结果』」—— R405 只是给它加了一个新的实例：
  **「限制成立不成立」要由结果来判，不由模型的选择来判。**
  ⇒ 同一轮还重现了另一种「超时把一轮变红」：
  C 臂的提示在仓库里没有本地答案，只读档案把整个仓库走了一遍
  （**已知的 researcher 过度收集代价**，R401 遗留，不是本轮引入的缺陷），
  180 秒超时让这一轮变红，而原因与本轮要测的东西无关 ⇒
  已把 C 臂的超时放宽到 420 秒。
  ⇒ **Lesson 1521 — 限制是否成立，要由**结果**来判，不要由模型的行为来判；
  而一个与被测物无关的超时，也会把一轮变红。**


- **★ 断言里的**正则**也会咬人 ★**（R405 实机）。
  R405 的实机脚本断言「C 臂没有调写工具」，写的是
  `!/write|edit/.test(c.name)` —— 而 **`todo_write` 也含 "write"**
  （它写的是待办清单，不是文件）⇒ 一条**完全正确**的行为被判成红。
  ⇒ 实测里真正的写文件工具只有 `file_write` / `file_edit` / `notebook_edit`
  ⇒ **断言要点名它关心的那几件东西，不要用一个大正则去「大概匹配」。**
  ⇒ 同一个实机还量到一件事：**只读档案里根本没有 shell**
  （R401 的 pin：`aProfileWithoutTheWriteToolsHasNoShellEither`），
  **模型却仍然去调了 `bash`** —— 与 R401 实机里「档案没有 `file_write`，
  模型连调 6 次」是同一形态：**模型会调用它没有的工具**，
  拒绝它的是策略，不是模型的自觉。
  ⇒ **Lesson 1522 — 一个断言里的正则也会咬人；
  断言要点名它关心的那几件东西，而不是用一个大正则去「大概匹配」。**

Doc: `docs/R405-imperative-position.md`.

## Watch out for (R406 additions)

- **★ 「只覆盖写工具」这句话要么为真，要么别写 ★**（R406）。
  checkpoint 的文件清单是从**点名了文件**的工具调用推出来的 ⇒ shell 写的文件不在里面。
  而 `notebook_edit` **真的写盘**、路径字段与另外两个**同形**，却在表外
  ⇒ 一条写着「这些就是会改文件的工具」的断言，本身就在说假话。
  ⇒ 修法顺序：**先补上那个同形的缺口（不是启发式），再标注剩下的结构性边界（shell）**。
  ⇒ **Lesson 1523 — 诚实的标注，前提是被标注的那句话是真的。**

- **★ 「覆盖范围」这种契约，要从实现派生 ★**（R406）。
  wire 上的 `coveredTools` 就是 `writeTools()` 的键集；那句给用户看的说明文字也是**生成**的。
  手写一份 = 第二份清单 = 必然漂移（R380）。
  ⇒ 钉法也不该是「我知道有哪些」，而是**交叉校验**：`writeTools().keySet()` 必须等于
  `ProfileRegistry.WRITE_TOOLS` —— 后者不可能说假话。
  ⇒ **Lesson 1524 — 「覆盖范围」这种契约，该从实现派生，不该手写；
  钉它的时候钉交叉校验，不钉自己知道的清单。**

- **★ 没人读的标注等于假的成功 ★**（R406）。
  daemon 发了 `filesCoverage`，但客户端不显示 ⇒ 用户看到的仍然是「这些就是全部改过的文件」。
  ⇒ 桌面端必须渲染这一行；老 daemon 不发这个字段时**什么都不显示**，也**不编**。
  ⇒ **Lesson 1525 — 一个渲染器不许替服务端编造它没说过的覆盖范围；
  没人读的标注等于假的成功。**

- **★ 一条测试要有一个专属的变异证人 ★**（R406，量具）。
  R406 的变异表里，每条测试都该有一条突变「以它为证人」。
  第一版把 M03（wire 谎称 shell 被覆盖）挂在 `theShellIsTheOneNamedGap` 上 ——
  而那条测试断言的是**工具集合**，不是 `shellCovered` 标志 ⇒ 突变被抓住了，
  但**不是被它**抓住的。
  ⇒ 真正的后果不是「测试弱」，而是：**那条测试当时没有任何突变以它为证人**
  ⇒ 没人知道它在防什么。⇒ 补了 M08（覆盖清单里加上 bash）
  与 M09（对话回退也带覆盖），7 条测试条条有证人。
  ⇒ **Lesson 1526 — 「突变被抓到了」不等于「你写的那条测试抓到了它」；
  每条测试都要有一个专属的突变，否则它的存在理由没有被验证过。**

- **★ 量具比的是事实，不是事实的包装 ★**（R406，量具）。
  桌面侧台架报「2 个突变都没抓住」，而失败集合里**明明有**期望的那条。
  真相有两个：① vitest 打印的用例名带 ANSI 前缀（`ESC[22m` + `★`），
  台架拿**干净串**跟它做全等比较；② 台架用 PowerShell 的默认 ANSI 编码读 UTF-8 的
  JSON ⇒ `★`(E2 98 85) 被 gb2312 解成乱码 ⇒ 期望名也对不上。
  ⇒ 修法：比较**规范化后的名字**；读 JSON 显式 `-Encoding UTF8`。
  ⇒ **Lesson 1527 — 量具比的是事实，不是事实的包装；
  装饰（ANSI、标记、编码）要剥掉再比，否则一次假阴性长得和「测试没 pin 住」一模一样。**

- **★ 断言失败时，先分清「被测物错了」和「我的模型错了」 ★**（R406 实机）。
  实机里我断言「回退会删掉会话新建的文件」，红了。
  读实现才发现：`FileState.created` 的含义是
  **「快照那一刻这个文件不存在」**，**不是**「会话创建的」
  ⇒ turn-2 边界的快照是在写完之后拍的 ⇒ `created=false`
  ⇒ 还原是**写回内容**，不是删除。
  ⇒ 改对之后断言反而**更强**了：从「文件在不在」升级成
  「内容有没有被回滚」。
  ⇒ **Lesson 1528 — 判据是**去读实现**，不是再跑一遍；
  一条断言失败的第一嫌疑是「我以为的语义」，不是「代码坏了」。**

- **★ 实机脚本必须能区分「模型没动手」和「模型没有工具」 ★**（R406 实机）。
  同一个提示词、同一个 daemon：第一轮模型动了手，第二轮它只回了文本、
  一次工具都没调 ⇒ **「模型这次没写」什么都不能证明**（R405 的同一条）。
  ⇒ 实机脚本要**重试**（提示词**一字不改**，且有上限），
  ⇒ 并且要把**事件类型 + 助手文本**打出来 ——
  否则「没写盘」会被读成「产品不支持」，而那是一个**产品缺陷**的形状。
  ⇒ **Lesson 1529 — 模型的不确定性要由脚本吸收，
  但吸收的方式必须**可观测**（重试次数 + 它说了什么）。**

## Watch out for (R407 additions)

- **★ 「撤销」最容易的失败方式不是报错，是报告成功却什么都没做 ★**（R407）。
  回合边界点在**回合开始时**拍，快照来自「到此刻 transcript 记过的 tool_use」
  ⇒ 那一轮**第一次**被写工具碰过的文件不在清单里
  ⇒ 回退报告 `restored=[] deleted=[] skipped=[] failed=[]`，
  文件还在磁盘上。
  ⇒ 四个空列表比一个异常危险得多：异常会让人去查，空列表会让人以为已经撤销了。
  ⇒ **Lesson 1530 — 判「撤销」有没有生效，要看**被撤销的东西还在不在**，
  不要看回退有没有报错。**

- **★ 快照的时刻决定了它能回答什么问题 ★**（R407）。
  「回合开始时拍的快照」永远答不了「这一轮做了什么」——它拍照时那一轮还没开始。
  ⇒ **Lesson 1531 — 快照答不了的问题，不会因为「再推导一次」而变得可答。**

- **★ 事实只在写的那一刻存在 ★**（R407）。
  写之前，文件存在与否、内容是什么，是唯一可得的答案；写完就没了。
  transcript 只说「写过这个路径」，**不说**「写之前它是什么」⇒ 事后补不回来。
  ⇒ 上报点必须落在**写动作之前**，而且要落在**已经解析好路径的那一层**
  （工具），不能再让 executor 造第二份路径解析（R380）。
  ⇒ **Lesson 1532 — 「写之前长什么样」只能在写之前问；
  问晚了就只能编，而编出来的东西长得极像真的。**

- **★ 「不是 X 的职责」必须同时写下「那是谁的职责」 ★**（R407）。
  R403 把取消点排除得很干净（它记录的是「停在哪里的现场」），
  却留下一个三方空洞：没人被指派 ⇒ 没人做 ⇒ 被取消的那一轮撤不掉。
  ⇒ **Lesson 1533 — 写「谁不负责」的时候，必须同时写「谁负责」，
  否则那件事就是没人做。**

- **★ 结算目标不能是「最新的点」，要是「最新的**那一类**点」 ★**（R407）。
  结算（把这一轮的文件补给某个点）挑错目标 ⇒ 取消点会吸走别轮的文件。
  ⇒ 取消点跳过、回合点接收。
  ⇒ **Lesson 1534 — 「最新」在没有分类的情况下是危险词；
  凡是「挑一个 X 来承担」，X 必须带类型。**

- **★ 路径解析只能有一份 ★**（R407）。
  写工具**已经**把路径解析到了会话工作目录、**已经**做过越界检查；
  让 executor 从 tool_use 参数里再推导一遍 = 第二份路径解析 = 必然漂移（R380）。
  ⇒ 上报用的是**工具即将写入的那个路径**，不是任何人重新算的路径。
  ⇒ **Lesson 1535 — 当一个下游需要「同一个事实」时，
  优先让它问**已经在做这件事的那一层**，不要让它自己再算一遍。**

- **★ 台架必须同步副本树，否则它测的是旧测试 ★**（R407，量具）。
  副本树是**一次性的快照**，而测试会继续变 ⇒ 本轮改了测试文件后，
  副本树里那份是旧的，台架会去测一份已经不存在的测试。
  ⇒ 台架现在每次运行都 `robocopy` 一次，并在同步后**逐个比对**测试文件的 SHA-256，
  不一致直接抛错。
  ⇒ **Lesson 1536 — 量具的副本必须和源同步；「我改了源」不等于「量具读到的是新的」。**

- **★ 一个证人不可观测时，要改场景让它可观测，不要改断言 ★**（R407，量具）。
  M02 改的是「结算时挑哪个点」，而第一版证人场景里结算时**最新的点永远是回合点**
  ⇒ 「跳过取消点」和「不跳过」给出同一个答案 ⇒ 两种实现同解 ⇒ 突变抓不住。
  ⇒ 修法：加第三轮，且让第三轮起点与上一个取消点之间**没有回合点**
  ⇒ 结算那一刻「最新的点恰好是取消点」，两种实现第一次给出不同答案。
  ⇒ **Lesson 1537 — 「两种实现同解」的证人等于没有证人；
  不可观测时改场景，不要改断言。**

- **★ 突变写不出来时，是量具坏了，不是被测物坏了 ★**（R407，量具）。
  把 `disk.save(amended);` 换成注释 ⇒ `try` 块变空 ⇒ **编译失败** ⇒ 突变从未被测过，
  而台架会把它报成「没抓住」。
  ⇒ 改写成 `if (amended.files().isEmpty()) { disk.save(amended); }`：
  能编译，且在真正有修订的场景里恰好跳过落盘。
  ⇒ **Lesson 1538 — 「编译失败」是台架的失败，不是被测物的失败；
  一个没跑起来的突变不能算「突变存活」。**

- **★ 数「跑了多少个测试」时，量具读的是文件夹的历史，不是这次构建的产物 ★**（R407，量具）。
  打包脚本数 `surefire-reports/TEST-*.xml`，而那个目录会留着**源码已删**的
  测试类的 XML ⇒ 计数里多出一个**谁都没跑过**的类。
  本轮它把「659 类 / 6307 例」报成了「660 类 / 6308 例」——
  而本轮只新增了 4 个测试类 19 例，多出来的 1 类 1 例正是那个已删的探针测试。
  ⇒ 看起来只是「比上次多了一点」，没有任何人会去怀疑它。
  ⇒ 计数只数**本次构建写出来的**报告（`LastWriteTime >= 构建开始时间`）。
  ⇒ **Lesson 1539 — 一个数字看起来合理，不等于它数的是你以为的东西；
  量具要数**这次**的产物，不能数文件夹的历史。**

- **★ 一条测试的名字必须和它的代码说同一件事 ★**（R407，量具）。
  `aContextWithoutARecorderIsFine` 本来要钉「上下文里**没有** recorder 时工具照常写」，
  它的代码却**传了一个 recorder 进去** ⇒ 它守的是另一个洞。
  ⇒ 断言**失败**时查「我的模型错了」；断言**成立**时更要查
  「名字说的是不是它真的在做的那件事」——名字对不上的测试，
  读者会以为它守住了它没守住的东西。
  ⇒ **Lesson 1540 — 测试的名字也是断言的一部分。**

## Watch out for (R408 additions)

- **★ 「剪掉了」和「模型看不见了」是两件事 ★**（R408）。
  R401 把工具池按档案剪掉，并断言「被裁掉的工具根本不在模型看到的工具表里」。
  实测：ARCHITECTURE 上剪枝只做了**一半** ——
  **API 层的工具表**是剪过的（`QueryEngine` 把 `visibleTools` 传给 `chatClient.stream(...)`），
  而**系统提示词里的工具表**是**构造时**用完整池渲染的
  （`SystemPrompt.Builder.toolingFrom(b.tools)` 把每个工具的名字 + 描述 + 完整 JSON schema 都写进去）。
  ⇒ 模型照着提示词调 `bash` ⇒ 执行器回答 **`unknown tool: bash`**。
  ⇒ 修法要点：**凡是每轮都发的大块内容，都是剪枝的靶子** ——
  提示词那份工具表必须按**本轮剪过的池子**渲染。
  ⇒ **Lesson 1541 — 判据要钉行为（「模型还调不调」），不要钉函数（「prune() 返回什么」）。**

- **★ 同一个事实有两个来源时，模型会去猜，而且会猜错 ★**（R408）。
  系统提示词写 `Current working directory: <引擎构造时的 cwd>`，
  R719 的会话锚点写 `cwd: <当前会话的 cwd>`；
  `switchProject` RPC 改的是运行中引擎的 `appState.cwd()`，**提示词不会跟着变**
  ⇒ 换项目后两个来源打架。
  ⇒ 实测：模型在**上一个项目**的目录里盲扫了 **124 次**工具调用才找到文件。
  ⇒ **Lesson 1542 — 要么让它们同源，要么只留一个；
  两个来源不一致时，模型不会问，它会猜。**

- **★ 一个「领域 → 能力」的耦合，会在每一种新领域上复发 ★**（R408）。
  现在的规则是「写代码 / 定位 / 运维 ⇒ 有写工具，其余 ⇒ 只读」——
  于是「写首诗保存到 poem.txt」落进 `UNCERTAIN` ⇒ 只读档案 ⇒ **落不了盘**，
  而「这条 SQL 怎么优化」落进 `RESEARCH` ⇒ 剪掉 bash ⇒ **查不了也改不了**。
  ⇒ 两个都和「领域」无关，只和**「这一轮要不要动工作树」**有关。
  ⇒ **Lesson 1543 — 分类的轴要选对：
  **能力轴**（能不能动工作树）可以跨领域复用，**领域轴**每加一种活就会复发一次。**

- **★ 「只读」是一组**工具**的名字，不是一个属性 ★**（R408）。
  `READ_ONLY_DENY` 只有 `{file_write, file_edit, notebook_edit, bash}` ——
  **`update_agent` / `create_agent` / `delete_agent` 不在里面**。
  ⇒ 实测：一个只读档案（navigator）**改了用户的 agent 注册表**
  （`~/.aethercode/agents/end-user/agent.md` 被覆盖成 "probe"）。
  R401 的防漏设计是「子代理继承父档案」——但父代理**自己**就能改 agent。
  ⇒ 判据要问「这一轮**所有**能改东西的通道都被挡了吗」，不是「写工具被挡了吗」。
  ⇒ **Lesson 1544 — 一个能力是一组工具的**并集**；
  漏一个成员，这个能力就不是那个能力。**

- **★ 拒绝信息也是接口 ★**（R408）。
  `unknown tool: file_write` 让模型以为**自己拼错了名字** ⇒ 它开始满盘找
  「真正的工具名」（S4 里 30+ 次调用花在找 `CompatFileWrite4d3b7c` 上）。
  ⇒ 错误信息要给出**可推断的结论**（这一轮的约束是什么），
  否则模型会**自己编一个解释**并照着它跑。
  ⇒ **Lesson 1545 — 一个拒绝信息如果不能推出「下一步该干嘛」，
  模型就会自己编一个解释。**

## Watch out for (R409 additions)

- **★ 提示词是「每一轮的事实」 ★**（R409）。
  系统提示词以前是**构造时渲染一次**然后冻结的，于是它把两件「每轮都会变」的
  事写死了：①**工具表**用的是**完整池**，而 API 层送的是**按档案剪过的池**
  （R401）⇒ 两半对同一件事各说各话；②**工作目录**钉在**启动时的 cwd**，
  `switchProject` 之后提示词还指着老目录（R408 的 S2：模型在错的目录里
  盲扫 124 次）。
  ⇒ 事实：剪枝是**每轮**发生的（R401），cwd 是**每会话**变化的。
  ⇒ **Lesson 1546 — 一个每轮才发生的事，不能被渲染一次然后冻结。**
  ⇒ 修法：渲染**搬到每一轮**（`SystemPrompt.withTooling/withEnvironment`），
  且**在 query() 里当场取**（和 `visibleTools` 同一个块）——提示词必须是
  **那一轮的快照**，中途重入的子代理不许改父轮看到的东西。

- **★ 散文里的工具表和线上的工具表必须是「同一个事实」 ★**（R409）。
  API 送的对、提示词写的是旧的，**两边单独看都没错**，所以没有任何一层会报错。
  ⇒ 只有断言**两者一致**的测试才看得见这个洞（SDK 层：剪枝在 SDK、渲染也在 SDK，
  单看一半的测试看不见）。
  ⇒ **Lesson 1547 — 断言「一致」，不要断言任何一半。**

- **★ 预览窗口也会撒谎 ★**（R409）。
  `/prompt` 预览原来渲染的是**基座提示词**（完整池的工具表）。
  ⇒ 修法：显示**上一轮模型真正收到的那份**（剪过的工具表 + 当前 cwd）。
  ⇒ **Lesson 1548 — 一个展示「模型拿到了什么」的窗口，必须展示模型拿到的那份。**

- **★ schema 不送两遍 ★**（R409）。
  工具表里原来还渲染每个工具的完整 JSON schema，而 API 层已经送了
  （`ChatClient` → `FunctionCallback` 携带 name/description/parameters）。
  ⇒ 第二份拷贝 = 第二次可能出错的机会（而它冻结了 ⇒ 必然是旧的）。
  ⇒ 保留 name + description（这是唯一能用散文说「你只能调这些」的地方，
  也让「忽略 tools 参数」的 provider 还能看到工具清单）。
  ⇒ **Lesson 1549 — 同一个信息的两份拷贝，其中一份必然是旧的。**

## Watch out for (R410 additions)

- **★ 「只读」是一组工具的**名字**，而这组名字有成员在**工作树之外** ★**（R410）。
  `READ_ONLY_DENY` 只挡了项目的写工具和 shell，**没挡 agent 注册表**
  （`~/.aethercode/agents/` 在工作树之外）⇒ 实测：只读档位下模型
  `update_agent(name=end-user, body=probe)` **执行成功**，用户的 agent 被覆盖。
  ⇒ **Lesson 1550 — 一个能力是一组工具的**并集**；漏一个成员，这个能力就不是那个能力。**
  ⇒ 挡的是**通道**不是**对象**：能改**项目**的不等于能改**用户**。

- **★ 用「拒绝名单」还是「允许名单」 ★**（R410）。
  允许名单更安全（以后新增的写工具默认被挡），但**工具池不是封闭集**：
  MCP 在运行时加工具，允许名单会把**只读的 MCP 工具**也一起关掉。
  ⇒ 取舍是诚实的，代价集中在一处：**每个能改变用户状态的工具都必须被点名**
  ⇒ 所以那组名字是**具名常量**（`AGENT_WRITE_TOOLS`）+ 有测试，而不是埋在档案里的字面量。
  ⇒ **Lesson 1551 — 允许名单更安全也更难用；选了就写清代价在哪。**

- **★ 两个必须一致的集合，只能有一个来源 ★**（R410）。
  `researcher` 的拒绝集 = `READ_ONLY_DENY` + `spawn_agent`，
  **由前者构造**（`deny(READ_ONLY_DENY, Set.of(SPAWN_TOOL))`），
  不是把同一份名单再抄一遍。
  ⇒ **Lesson 1552 — 同一份名单抄两遍，抄的那份就会漂。**

- **★ 拒绝信息是一个接口：它必须能推出「下一步做什么」 ★**（R410）。
  `unknown tool: bash` 说的是「这个工具**不存在**」⇒ 模型据此认为**自己拼错了名字**
  ⇒ 去找「真名」（S1 里 48 次，S4 里最后编出 `CompatFileWrite4d3b7c`）。
  ⇒ 新的拒绝信息带三样东西：①**这一轮的约束**（只读，档案 X）
  ⇒ ②**你**能**调哪些** ⇒ ③**下一步**（告诉用户，下一轮会重新分类，工具会回来）。
  ⇒ **Lesson 1553 — 一个不能推出下一步动作的拒绝信息，模型会自己编一个。**

- **★ 钉「不变量」，不要钉「措辞」 ★**（R410）。
  R401 的那条测试原本断言拒绝信息里含 `unknown tool` ⇒ R410 故意改掉措辞的
  那一刻它变红了——**红得对**：它钉的是句子，不是「工具没被执行」这个不变量。
  ⇒ 改法：断言**工具没跑** + 拒绝信息**点了工具的名字**。
  ⇒ **Lesson 1554 — 一条断言钉住的是不变量还是措辞，决定了它会不会在改进时变红。**

## Watch out for (R411 additions)

- **★ 一张表只能回答一个问题 ★**（R411）。
  分类器原来只有一张表，同时回答「这是哪一类工作」和「能不能动工作树」。
  ⇒ 两者不是一回事：「写首诗保存到 poem.txt」里，**产物是诗**（不是代码），
  **需求是落盘**（与领域无关）⇒ 领域轴看不见需求，能力轴看不见产物。
  ⇒ **Lesson 1555 — 一个表只能回答一个问题；用一张表回答两个问题，
  等于让「写首诗」和「落盘」互相绑架。**
  ⇒ 修法：`Intent` 多带一个判定 `requestsWorkspaceChange()`，
  领域轴说「怎么做」，能力轴说「能不能动盘」。

- **★ 产物是什么，与需求落在哪里，是两件事 ★**（R411）。
  ⇒ **Lesson 1556 — 领域轴看不见需求，能力轴看不见产物。**
  ⇒ 落盘信号表（`PERSIST_MARKERS`）只收**带方向**的写法
  （「保存到」「存成」「save to」）——因为「保存」单独出现时，
  「怎么保存」「保存当前进度」都不是「要落盘」。

- **★ 疑问句要拿到写通道，得同时穿三件衣服 ★**（R411）。
  ① 请求的语气（「帮我」）② 本地的指向（「这条 SQL」）③ 要改的动作（「优化」）。
  ⇒ 少一件就退回只读。
  ⇒ **Lesson 1557 — 写错的代价是用户的「工作树」，读错的代价只是一轮；
  所以能力轴的门槛必须比领域轴更高。**

- **★ 指示代词本身不是本地锚点，指向具体产物才是 ★**（R411）。
  「这个方案」是概念（该上网），「这条 SQL」是这棵树里的东西。
  ⇒ 成对判断（`DEMONSTRATIVES` × `ANCHORED_ARTIFACTS`），
  且「sql」要按**独立词**匹配（`nosql`/`mysql` 里也有它）。
  ⇒ **Lesson 1558 — 单看任一半都会误判：只认代词 ⇒ 概念问题被拖进本地树；
  只认产物 ⇒ 世界上每个「SQL」都变成本地。**

- **★ 升级后的姿态不能撒谎 ★**（R411）。
  不能给一个写着「Do NOT create or modify files」的只读姿态塞进 `file_write`
  ⇒ 那正是 R401 要消灭的「提示词说一套、结构说另一套」。
  ⇒ 所以是**新档案**（`producer`），不是给旧档案加一行。
  ⇒ **Lesson 1559 — 升级后的姿态必须说清它是什么，
  否则「结构说能写、散文说不能写」就回来了。**

- **★ 「能不能写」要问 deny 列表 ★**（R411）。
  `grantsWrite(profile)` 问的是**这个档案拒绝了哪些工具**，
  而不是「哪些档案能写」——后者是一张没人更新的表，
  而没人更新的表会悄悄丢掉一个能力（R410 的 Lesson 1551 同源）。
  ⇒ **Lesson 1560 — 能力问题问 deny 列表，不问白名单式的档案表。**

## Watch out for (R412 additions)

- **★ 一个只活在事件里的判定，等于没有判定 ★**（R412）。
  判定以前只在 `run_start` 事件上 ⇒ 只在**跑起来的那几秒**看得见。
  ⇒ 而用户问「为什么」的三个时刻（**重载 / 重连 / 切会话**）全都发生
  在事件之后。
  ⇒ 修法：daemon 把判定**发布到 session**（`AppState.activeIntent`，
  与 `activeProfile` 并列），`getState`（桌面端唯一轮询的 RPC）带上它。
  ⇒ **Lesson 1561 — 任何要让人「事后看懂」的东西，都必须有一个能活过
  事件的载体。**

- **★ 一套词汇，两个载体 ★**（R412）。
  `intent` / `intentLabel` / `profile` / `profileLabel` 在事件和轮询
  状态上**键名完全一致**（另加 `intentReason`）。
  ⇒ 客户端一个解析器通吃；两处各写一套就会漂（R378/R380 的老形状）。
  ⇒ **Lesson 1562 — 新增一个载体时，键名要从已有载体抄，不是另起一套。**

- **★ 判定是「每会话」的，不是全局的 ★**（R412）。
  切会话必须**清空**判定 ⇒ 否则看着 B 会话、显示 A 会话的判定，
  而 chip 正是用户用来相信「当前这一轮」的那个东西 ⇒ 错配用户察觉不到。
  ⇒ **Lesson 1563 — 会话级的真相要按会话清场。**

- **★ 同一个 `null` 在两个字段里意思相反 ★**（R412）。
  `intent`/`profile` 为 null = 「**还没有判定**，保留上一个」（否则每
  15 秒轮询一次就把 chip 闪掉，还会抹掉刚由 `run_start` 设下的值）；
  `profileOverride` 为 null = 「**自动**」，是权威答案，必须应用。
  ⇒ **Lesson 1564 — 同一个 null 两种语义，就必须分开处理，不能用
  「非 null 才赋值」一把糊过去。**

- **★ 「缺席」不是「自动」 ★**（R412）。
  老 daemon 不带 `profileOverride` 这个键 ⇒ 把缺席当自动，会抹掉本
  客户端已经知道的 override。
  ⇒ **Lesson 1565 — 键在不在，和键的值是不是 null，是两件事。**

- **★ 一个空的「判定依据：」比没有这行更糟 ★**（R412）。
  空的依据看起来像「daemon 没有理由」，而那是一个断言。
  ⇒ **Lesson 1566 — 依据没有就整行不出现。**

- **★ 改文本 ≠ 改行为 ★**（R412）。
  桌面端变异台架抓到的第一个「存活」是**变异自己写错了**：把模板插值
  改写成字符串拼接（`${x ? y : ''}` → `` `...` + (x ? y : '')``），
  是**同一个程序** ⇒ 存活的是变异，不是产品的洞。
  ⇒ **Lesson 1567 — 存活先查变异，再查护栏。**

- **★ 见证只有在「两种实现给出不同答案」时才是见证 ★**（R412）。
  一条断言「发布的判定 = 姿态据以解析的那个判定」，如果**输入的档案名
  恰好会被重新分类成同一个 kind**（`analyst` → ANSWER → `analyst`），
  那么「拿档案名去分类」这个变异就**看不出差别** ⇒ 断言恒真。
  ⇒ **Lesson 1568 — 挑见证场景时，先确认两种实现在这个场景里给出的
  答案不同。**

- **★ 一个引擎服务很多会话 ⇒ 会话级的事实会互相泄漏 ★**（R412）。
  daemon 把**同一个引擎**注册到新的 session id 下（`syncSessionManagerRegistration`）
  ⇒ `AppState` 是共享的 ⇒ 判定（和 override）跟着**引擎**走，而不是
  跟着**会话**走。
  ⇒ 实机实测：新建的会话报的是**上一个会话**的判定。
  ⇒ **渲染端清一次是清不掉的：下一次 15 秒轮询就把旧判定带回来了。**
  ⇒ **Lesson 1569 — 会话级的真相要在 daemon 侧切断，不是在渲染端遮。**

- **★ 「判定」是一个整体，不能只报一半 ★**（R412）。
  意图和档案说的是**同一轮**的事；而档案**故意不随切会话清除**
  （它是运行中父轮对子代理的实时限制 ⇒ 清掉就让只读父轮借子代理写盘
  ⇒ R401 的洞回来了）。
  ⇒ 只报档案不报意图 = 把**别的会话的姿态**说成这一个的。
  ⇒ **Lesson 1570 — 没有意图 ⇒ 没有判定 ⇒ 两个都为空。**

- **★ 实机台架会抓到单元测试抓不到的东西 ★**（R412）。
  本轮的跨会话泄漏**只有**实机跑出来才看得见：单测里的引擎没有
  「切会话再轮询」这条路径。
  ⇒ **Lesson 1571 — 凡是结论依赖「时序 + 共享状态」的，都要有一次实机。**

- **★ 单跑绿、全量红，通常是「清理」而不是「逻辑」 ★**（R412）。
  报的是「另一个程序正在使用此文件」——SQLite 索引文件在最后一次连接
  关闭后还会被持有片刻，JUnit 删 `@TempDir` 时删不掉 ⇒ **用例因为一个
  跟被测行为毫无关系的文件锁而失败。**
  ⇒ **要落盘的东西挪出 `@TempDir`，自己带重试地删。**
  ⇒ **Lesson 1572 — 「单跑绿」不等于「全量绿」：全量构建才是那把尺子。**

- **★ 判定要带「为什么」 ★**（R412）。
  只带 label（「代码生成」）⇒ 用户知道**决定了什么**，不知道**为什么**；
  而「为什么」正是判定看起来不对时用户要问的。
  ⇒ `intentReason` 随事件与轮询状态一起上 wire（键名相同）。
  ⇒ 分类器的 reason 是**英文**，UI 是中文——这是已知的语言不一致，
  **故意不翻译**：判定归 daemon（renderer 不许重新推导，R385）。

## Watch out for (R413 additions)

- **★ 场景矩阵要能复跑 ★**（R413）。
  用户点名的场景（单纯的问题 / 设计 / 开发 / 问题定位 / 写设计稿）散在
  R408 §4 的 8 个场景里，**没有一份可执行的清单**。
  ⇒ 本轮把矩阵**固化进仓库**：`scripts/bench-scenarios.mjs`（12 场景，
  每场景独立 daemon + 真 RPC + 真 WS 事件流，断言**判定 / 产物 / 护栏**
  三件事，期望值写死在台架里）。
  ⇒ 跑法：`node scripts/bench-scenarios.mjs`；子集用
  `$env:SCENARIOS_ONLY='G1,G2'`；对照用 `$env:SCENARIOS_JAR=`。
  ⇒ **Lesson 1573 — 只活在某一轮临时目录里的矩阵，等于没有矩阵。**

- **★ 量具会污染被测对象 ★**（R413）。
  `--sessions-dir` 放在沙箱里 ⇒ 模型 `glob` 到一堆会话转录 ⇒
  「这个仓库是空壳」⇒ 一整轮的读数失真。
  ⇒ **沙箱里只放夹具**；sessions 目录放沙箱外（台架已这么写）。
  ⇒ **Lesson 1574 — 量具自己造成的噪声，要先排除再读数。**

- **★ 判定和工具池必须说同一句话 ★**（R413）。
  「帮我定位一下原因」这一轮：判定里的能力轴说 `false`（不要求改工作树），
  而 `debugger` 姿态**留着写工具 + shell** ⇒ 模型往用户工作树里写了
  `repro/Repro.java` + `out/Repro.class` **四个没人要的文件**。
  ⇒ **R411 只把能力轴接到「升级」那一半，没接到「收紧」那一半。**
  ⇒ 修法（`ProfileRegistry.forIntent(Intent)`）：要改 ⇒ 给写通道；
  不要改 ⇒ 收掉写通道（`readOnlyTwin`）；新档案
  **`investigator`（定位问题（只读））**。
  ⇒ **Lesson 1575 — 判定说「不改」而工具池说「能改」，产品就在自相矛盾，
  而代价落在用户的工作树上。**

- **★ 收紧能力之前，先补上另一半 ★**（R413）。
  `不生效` 是失败症状 ⇒ 「这个不生效，**帮我修一下**」被判成 DIAGNOSE；
  只收紧不补 ⇒ 用户要修的那一轮反而拿不到写通道 ⇒
  **请求被分类器判成了它做不到的事**。
  ⇒ 新增 `DIAGNOSE_ACTION_VERBS`（`修复/修一下/复现/跑一下/fix/…`），
  且**仍受问句约束**（R401 的不变量不动）。
  ⇒ **Lesson 1576 — 收紧一条轴之前，先确认另一端还有路。**

- **★ 「执行对了」不等于「交付干净了」 ★**（R413）。
  三个写场景产物**全部到位**，同时全部留下没人要的文件：**1 / 4 / 13** 个
  （验证脚本、复现程序、一整套 sqlite+python 编译台架）。
  ⇒ 不是模型方差，是**写通道没有范围限制**：姿态只有一句「别加没人要的
  文件」，而写工具 + shell 是**开着的**。
  ⇒ 结构性的修法是**写作用域**（从 prompt 抽目的地，只准写那一个路径，
  且要连 bash 一起收）—— **R414 的头号条目**。
  ⇒ **Lesson 1577 — 判定对了、产物对了，还要问「工作树干净吗」。**

- **★ 同一件事要有两个方向的不变量 ★**（R413）。
  「不要求改 ⇒ 不给写通道」的一半，不测就没人知道它断了；补上
  「要求改 ⇒ 必须给写通道」这一半，才不会把修复做成新的回归。
  ⇒ **Lesson 1578 — 只钉一半的不变量，等于把另一半留给下一次回归。**

- **★ 领域轴没有「创作 / 设计」这一行 ★**（R413，R408 §3.1(2) 早就记下）。
  「帮我写一份订单状态机的设计稿」⇒ `uncertain` ⇒ 桌面端显示
  **意图：未识别 · 判定依据：no intent signal** —— 执行是对的
  （有落点 ⇒ `producer` ⇒ 文件真的落盘），**显示是错的**。
  ⇒ **Lesson 1579 — 执行对了而显示是错的，也是一种缺陷：用户问
  「为什么」，系统答了一个假理由。**

- **★ TUI 侧根本没有判定展示面 ★**（R413）。
  `aethercode-tui/src` 里搜不到 `intentLabel` / `profile` / `setProfile`
  ⇒ 「为什么这么判」只有桌面端能回答。
  ⇒ **Lesson 1580 — 一个渲染端有判定面，不等于另一个有。**

- **★ 见证只有在「两种实现给出不同答案」时才是见证 ★**（R413）。
  断言恒真**不是**「护栏够强」，是「**场景问不到那条代码**」。
  本轮 M45（去掉问句约束）第一版没被抓住：那个场景
  （「这个不生效怎么修」）里**没有动作动词**（`修` 单独不在表里）
  ⇒ 被变异的代码路径压根没执行。
  ⇒ 写完断言问一句：**「这个变异会让这两行代码产生不同的答案吗？」**
  ⇒ **Lesson 1581 — 断言恒真不是「护栏够强」，是「场景问不到那条代码」。**

- **★ 契约改了，连带它的副本一起改 ★**（R413）。
  `scripts/bench-scenarios.mjs` 里的期望是契约的副本；R413 改了档案
  契约，复测时台架当场红（期望还写着旧档案名 `debugger`）
  ⇒ **那正是它在提醒你**，不是它的缺陷。
  ⇒ **Lesson 1582 — 契约改了，连带它的副本一起改。**

## Watch out for (R414 additions)

- **★ 矩阵从 12 个长到 21 个，新长三种模式 ★**（R414）。
  新场景：查资料（外部 / 本地 / 英文）、中文把字句、**一致性的正反两面**、审查、
  写测试、重构。
  新模式：`cons`（一致性与精度）/ `cons2` / `new`（按**基名**找交付物 —— 提示词
  没给路径，路径是模型的自由）。
  ⇒ `cons` 量的是**不变量**（每个提到 token 的副本都带新值、像副本的那个原封
  不动），**不是**「某个文件的哈希变了」。
  ⇒ 跑法同前；子集用 `$env:SCENARIOS_ONLY='K4,K5'`；每场景仍独立 daemon。

- **★ 沙箱必须在仓库之外 ★**（R414）。
  R413 把沙箱放在 `<repo>/.aethercode/bench-scenarios` ⇒ **「沙箱」和「用户的工作
  树」是同一块磁盘**。R414 的实机跑出了后果：O1 场景（空沙箱）沿着 `..` 一路
  走到**用户真实仓库的根目录**，开始读 git log、读台架脚本自己、读整棵树 ——
  而台架**看不出任何异常**（它只看沙箱里的文件）。
  ⇒ 修法两条：沙箱根目录改到**系统临时目录**（`os.tmpdir()`），并加一道
  **工作树护栏** —— run 前后比对每个 **tracked** 文件的哈希。
  ⇒ **Lesson 1595 — 沙箱如果能被 `..` 走出去，它就不是沙箱；而一个只看沙箱的
  台架，看不见被测对象跑去了哪里。**

- **★ 「查一下」不是「查资料」 ★**（R414）。
  `RESEARCH_MARKERS` 是**规则 1**，压过一切（包括本地锚点）—— 对
  「官方文档」「github」是对的（用户明确点名了外部来源），对「查一下」是错的
  （用户只说了动作，**没说查哪**）。进了规则 1，「查一下这个文件」就会被送去
  上网查一个就躺在眼前的文件。
  ⇒ 弱标记由**锚点**分流：有本地锚点 ⇒ `ANSWER`（读本仓库），无锚点 ⇒
  `RESEARCH`（查外部）。
  ⇒ **Lesson 1583 — 「最强规则」表里的条目，必须是用户**明确点名了外部来源**
  的那些；只说了动作、没说对象的词，进了那张表就会把本地问题送去上网。**

- **★ 中文把物件放在前、动词放在后 ★**（R414）。
  R405 的实现动词规则读的是**句首**，所以每一个把字句都漏了下去 ⇒ 用户要改
  代码，而写通道被剪掉 ⇒ 这一轮**根本改不了**。
  ⇒ 把字句要单独解析：句中有「把」+「把」之后有带宾语的动词 + **宾语像这棵树里
  的东西**（产物词 / 路径 / 标识符）。
  ⇒ **Lesson 1584 — 一条按「位置」读的规则，只在那种语言把动词放在那个位置时
  才成立。**

- **★ 判定用的小写化文本会抹掉大小写信息 ★**（R414）。
  形状判定跑在小写化文本上 ⇒ `AppConfig` 变成 `appconfig` ⇒ 标识符永远认不出来
  ⇒ 14 个新测试第一轮红了 5 个。
  ⇒ **Lesson 1585 — 小写化是给关键词表用的；任何依赖**大小写 / 形态**的判定，
  必须读原文。**

- **★ 一致性的契约是「副本之间一致」，不是「文件被碰过」 ★**（R414）。
  台架量的是「每个提到 token 的副本都带新值」+「像副本的那个原封不动」，
  **不是**「某个文件的哈希变了」—— 改了两个文件成两个不同的值，也是「碰过」，
  也是**不一致**。
  ⇒ **Lesson 1586 — 「改了文件」和「改得一致」是两件事；只量前者会放过一半的
  破损。**

- **★ 长得像副本的不是副本 ★**（R414）。
  `grep MAX_RETRIES` 也会命中 `MAX_RETRIES_DEFAULT`。把它一起改成 5，就是用户
  说的「乱七八糟的操作」。
  ⇒ 一次「全量一致」的清扫**必须有排除项**。
  ⇒ **Lesson 1587 — 没有排除项的一致性清扫，会连同长得像的东西一起改。**

- **★ 一致性方案只能是方案，做不成校验 ★**（R414）。
  hook 只能拒绝（「你不许写这个文件」），它没法说「把副本一起改」—— 副本集合
  要等改动计划出来才知道。⇒ 引擎端硬校验是**另一件事**（B 层），本轮没做。
  ⇒ **Lesson 1588 — 「方案」与「校验」的分界是：校验需要**全集**，而方案只有
  运行时才知道全集。**

- **★ 同一句话、不同的一棵树、不同的正确行为 ★**（R414）。
  矩阵的 K4 与 K5 用**同一条提示词**、**不同的夹具**：一致性行为必须跟着**树**
  走，而不是跟着**话术**走。
  ⇒ **Lesson 1589 — 当一个行为**依赖上下文**时，用「同提示词 + 不同夹具」去测，
  否则你测到的是话术不是行为。**

- **★ 一条更宽的规则已经覆盖某个形状时，为那个形状写的测试可能在测另一条规则 ★**
  （R414）。把字句规则覆盖**整句** ⇒ 协调子句里的把字句本来就赢 ⇒
  「子句外的协调编辑」那一支**根本没被测到**。⇒ 补了一条用普通实现动词
  （`重命名`）的场景，那一支才真的被问到。
  ⇒ **Lesson 1590 — 写完断言问一句：这条断言打到的，是**哪条**规则？**

- **★ 门禁的锚点要按文件的行尾归一 ★**（R414）。
  台架脚本与源码的行尾不一致时，多行锚点**静默失配** ⇒ 台架报成「护栏没了」
  而不是「锚点漂了」⇒ 你会在一段从没被测过的代码上修一天。
  ⇒ **Lesson 1591 — 锚点失配必须报成「锚点漂了」，不能报成「护栏没了」。**

- **★ 中文锚点不能在纯 ASCII 的门禁里手打 ★**（R414）。
  ⇒ 用码点（`[char]0x526F`）构造，或者**让门禁自己从源码里把那一行抽出来**
  （本轮用的就是后者：按 label 找到描述行）。
  ⇒ **Lesson 1592 — 门禁脚本要纯 ASCII 时，别和编码较劲：让门禁从源码取。**

- **★ 「跑了零个变异」不能报绿 ★**（R414）。
  `powershell -File script.ps1 -Only M55,M61` 把逗号当成**一个字符串** ⇒
  过滤器一个都没匹配上 ⇒ **零个变异运行** ⇒ 台架报「0 caught, 0 missed」并
  **退出 0**。
  ⇒ 修法两条：过滤前把逗号拆开；且**「尝试了 0 个」直接判失败**。
  ⇒ **Lesson 1593 — 量具必须先证明它**读到了东西**，才能报绿。**

- **★ 台架的护栏要能抓住**跑测的人自己** ★**（R414）。
  「跑测期间不要改源码」原来只靠自觉。新加的**工作树护栏**（run 前后比对每个
  tracked 文件的哈希）在第一轮跑测里**当场抓到了我本人**改的两个文件。
  ⇒ **Lesson 1596 — 一条靠自觉的规矩，配一个会咬人的护栏之后才真的成立。**

- **★ 「用户只点名了一个文件」是个可命名的缺口 ★**（R414）。
  K4 实测：代理**找到了副本**（grep 到了三处、全读了）、**报告也点名了副本**，
  却因为用户只说「把 AppConfig 里的 MAX_RETRIES 改成 5」而把「legacy 模块」
  那份当成了范围外 ⇒ **树不一致**。
  ⇒ 姿态第 2 步补一句：「点名一个文件只是**起点**，不是全集；叫 legacy/old 的
  副本**仍然是副本**」。
  ⇒ **Lesson 1597 — 一套纪律漏在哪，是可以**从读数里点名**的；
  点不出名字的缺口，只能靠猜。**

- **★ 步骤被照做的那一格，和漏掉的那一格，价值一样大 ★**（R414）。
  K5 里模型自己写下「Per R414, I need to grep for MAX_RETRIES to find copies」，
  两处副本都改了、像副本的那个没动 ⇒ **A 层不是全无效果**。
  ⇒ **Lesson 1598 — 只报告失败的那一格，会把「这套办法不行」和
  「这套办法有一个可命名的漏洞」混为一谈。**

- **★ 模型发「空参数」是模型侧的老毛病，但台架必须照红不误 ★**（R414）。
  矩阵的 C2 首跑红：模型连发 3 次 `file_write` 且 `input` 是 `{}`（引擎的补参
  提示没能让它改对）⇒ 交付物没落盘。同一轮的 D2 用同样的长中文内容写文件
  **成功** ⇒ 是抖动，不是机制。
  ⇒ 修法是**复跑**，不是改期望。
  ⇒ **Lesson 1594 — 同一个机制在一个场景红、在另一个场景绿，先怀疑抖动；但
  **照红不误**是台架的义务。**

- **★ 修完再量一遍，每一格都要从红转绿 ★**（R414）。
  第一轮实机矩阵 214 通过 / 6 失败，量到 4 个场景的产品缺口；按缺口改完产品
  再跑一轮：**220 通过 / 0 失败**，4 个红格逐一转绿（O1 运维超时 / K4 副本漏改 /
  K7 多出 13 个文件 / K8 重构超时）。
  ⇒ **Lesson 1599 — 修掉量到的缺口，不等于缺口被堵住了；只有「改完再量一遍」
  才算。** 而且「转绿」要和「绿的原因」对上：K4 的模型自己在思考里写下了
  它照做的是哪一步 ⇒ 绿是因为步骤被读到了，不是碰巧。
  ⇒ 配套：**一次改完四处之后必须整体重跑**，不能只补跑受影响的那一格 ——
  一格绿不能证明另外三格没被改坏。

- **★ 落空的读数里，要分清「错」和「按设计」 ★**（R414）。
  离线探针 23 条候选提示词，7 条落在 `uncertain` ⇒ 直觉上是「7 个缺陷」；
  实际其中 3 条（没有落点的创作）**本来就该只读** ⇒ **真缺口只有 4 条**。
  ⇒ **Lesson 1600 — 一个「落空」的计数，先按「是不是设计如此」分一遍，
  否则会把缺陷数报大一倍还说得很有把握。**

- **★ 失败计数要用行首锚定的模式，不能用子串 ★**（R414）。
  `Select-String -Pattern 'FAIL'` **默认不区分大小写** ⇒ 一条
  `reason="failure symptom: 定位一下"` 被数成了失败 ⇒ **绿色的跑被读成红的**。
  ⇒ 正确写法：`^\s+FAIL\b`。
  ⇒ **Lesson 1601 — 台架自己也是量具；量具的读法也会骗你，
  而一个骗人的读法会把你送去修一个不存在的产品缺陷。**

- **★ 数测试数要按时间窗，不按文件 ★**（R414）。
  `surefire-reports` 里躺着一份**陈旧报告**（被改没了的测试类，文件还在），
  直接数文件会得到 `674 类 / 6417 例`，真实值是 `673 类 / 6415 例`。
  ⇒ **Lesson 1602 — 统计「跑出了多少」之前，先确认那批产物是「这一轮」的。**

- **★ 「不许脚手架」堵住的是构建文件，堵不住「多加一个类」 ★**（R414）。
  K7 第一轮多出 13 个文件（整套 Maven 工程 + `target/`），补上「不许脚手架」
  后 K7 只剩下 fixture + 一个测试文件 ✓；但 K8 重构顺手抽出了两个新类
  （`src/OrderSql.java` / `src/SqlQuery.java`），那**不是**脚手架，是重构本身。
  ⇒ **Lesson 1603 — 一条禁令堵住的是它写的那一类东西；没写进去的邻接类，
  仍然开着。**（⇒ 写作用域还是得单独做。）

- **★ 只写在文档里的边界，不是边界 ★**（R415）。
  `ToolSafeList.java:50-51` 写着「file_write / file_edit 拒绝 cwd 之外的路径」——
  而 `file_edit` **根本没有路径检查**（能改全盘任何文件），`notebook_edit` 同样。
  ⇒ **Lesson 1604 — 边界的不变量要由代码钉住，不能由注释声明。**
  同一轮修掉的还有两处：`Hook.Outcome.Block(reason)` 的 **reason 被丢弃**
  （`Hooks.asPreBridge` 只回 boolean，executor 吐字面量 `"blocked by pre-hook"`，
  于是 `WriteExistingFileGuardHook` 那段教模型怎么做的提示**从未到过模型手里**）；
  以及相对路径按 **JVM 的 `user.dir`** 解析（不是会话 cwd）⇒ 模型写 `src/Foo.java`
  实际瞄准 daemon 启动目录，然后被护栏拒成「outside the working directory」
  ⇒ **模型是对的，解析是错的**。
  ⇒ **Lesson 1605 — 没有理由的拒绝，不是可执行的拒绝。**

- **★ 读本机环境变量的规则，测的是本机，不是规则 ★**（R415）。
  本机 `AETHERCODE_ALLOW_ANY_PATH=1` 在**用户级**常驻 ⇒ 作用域在这台机器上默认**失效**。
  若 `WriteScope` 直接读变量，所有「边界生效」的用例都会在边界**什么都没做**的情况下变绿。
  ⇒ 逃逸状态必须是**显式参数**（`new WriteScope(root, req, false)`），
  测试要能同时钉住「开」和「关」两种状态。
  ⇒ **Lesson 1606 — 量具的前提必须能被显式钉住，否则它量的是量具所在的那台机器。**

- **★ 边界悄悄不再是边界，比没有边界更糟 ★**（R415）。
  逃逸生效时**照常评估三条规则**，但放行的那次写入要带上说明
  （「the write scope is disabled … this write was allowed even though …」），
  daemon 启动时**打一行日志**说边界是关的。
  ⇒ **Lesson 1607 — 用户相信的边界，必须配一个「它现在是关着的」的说法；
  被关掉的边界要可见，否则用户会继续相信它。**

- **★ 「模型说它做了」不是证据，树才是 ★**（R415）。
  R414 的一致性**流程**是请求；R415 的 B 层由引擎**从树算**：改前值 == 旧值的声明
  才算副本 ⇒ `MAX_RETRIES_DEFAULT`（名字像、值既非旧也非新）自动被排除
  ⇒ **只报真相**（会报 look-alike 的检查，用户会把它关掉）。
  三个写入通道（三个写工具 / shell / 引擎回合末）产出**同一个单位**
  （这个文件改前改后各声明了什么），由**同一个裁判**读 ⇒ 不留两份会漂的规则。
  ⇒ **Lesson 1608 — 一致性判定要由状态算出来，不是由叙述算出来。**

- **★ 什么都不上报的通道，谁都管不住它 ★**（R415）。
  shell 能写任何文件，而 checkpoint、转录、一致性检查**全都看不见**。
  ⇒ 检测器不读命令，而是**对树做前后两次索引取差**（命令文本能绕，树的差值不能）。
  ⇒ **Lesson 1609 — 命令文本永远能绕，状态差值不能。要观测一个通道，
  就观测它的状态，而不是它的叙述。**

- **★ 新的 wire kind 没有渲染分支 = 不存在 ★**（R415）。
  桌面端的 `case 'side_note'` **故意**丢弃未知 kind（R208：引擎控制信号不该变成聊天行），
  于是引擎算好、放上线、又**被丢掉**。R415 补了 `consistency` 的显式分支。
  ⇒ **Lesson 1610 — 新增一种事件，必须同时补上它的展示面，
  否则「引擎说了」和「用户看到了」之间有一段没人负责的路。**

- **★ 后声明的字段，在字段初始化器里还是 null ★**（R415）。
  recorder 组合器把 `this.turnChanges` 当**值**捕获 ⇒ 那时它还没初始化 ⇒ null ⇒
  组合器跳过 null ⇒ **回合跟踪器从来没被通知过**：接线看起来是全的，
  一致性检查每一轮都看到「什么都没改」，而且**没有任何一环会报警**。
  ⇒ 改成在 lambda 里**调用时**读字段。见证用例：
  `AetherCodeEngineR415Test.theRecorderNotifiesTheTurnTracker`（旧写法必红）。
  ⇒ **Lesson 1611 — 「接线看起来是全的」和「接线是全的」是两件事；
  判据只能是「走到终点了吗」，不是「引用在那儿吗」。**

- **★ 逃逸开关也是产品契约的一部分 ★**（R415）。
  它存在、被尊重、而且**可见**。选了逃逸的用户，不是被糊弄的用户。
  ⇒ **Lesson 1612 — 开关本身要写进契约：存在、尊重、可见，三者缺一，
  用户就不知道自己站在哪一边。**

- **★ 矩阵不是确认机器：它会推翻你本轮自己写的规则 ★**（R415）。
  实机矩阵第一轮就在本轮**刚写好**的 bash 规则里量出**三处**问题，
  其中一处是**设计声称已经堵上**的洞：
  ① **洞**：`cp <树内文件> "<树外绝对路径>"` 写出去了 —— 规则只管了
  **重定向**和 `..`，而**复制也是写**。模型被写工具拒绝后，蓄意先在
  树内暂存再 `cp` 出去（它的思考里明写「earlier `cp .stage` worked」）。
  ⇒ 更扎人的是：`checkScopeEscape` 的 **javadoc 已经承诺**要做
  「absolute path argument that lies outside the engine cwd」的解析，
  **代码从来没做** ⇒ 又一次 Lesson 1604，而且发生在**负责执行边界
  的那个方法里**。
  ② **洞**：`cd ..` 只在命令**开头**被认（`startsWith`），链式
  `echo x && cd .. && echo y > out.txt` 直接穿过 —— 而 `cd` 改变的是
  **整个调用**的工作目录。
  ③ **误报**：`cmd > /dev/null`（丢弃输出的 unix 惯用法）被当成
  「重定向到树外」拒了；**实测** cmd.exe 直接报
  "The system cannot find the path specified."，`D:\dev`、`D:\dev\null`
  **都不存在**，它写不到任何地方；POSIX 上则是内核空设备。
  **空设备是 sink，不是位置。**
  ⇒ **Lesson 1613 — 矩阵的价值在于推翻设计；只有实机场景会去撞边界。**

- **★ 「拒绝出现了」不等于「正确的拒绝出现了」 ★**（R415）。
  L1 那格判「拒绝理由进了工具结果」，匹配的是
  `/outside the working directory/i` —— 而**误报的那次拒绝也含同样字样**
  ⇒ 这一格差点绿在**错误的原因**上。
  ⇒ 判定必须点名它要的东西：现在要求拒绝里出现**目标文件名**
  （`escape.txt`）。
  ⇒ **Lesson 1614 — 判定要问「凭什么通过」，不只是「有没有通过」。**

- **★ 能写的命令不许点名树外的路径 ★**（R415）。
  规则形状：**`isReadOnly` 为假（能写）的命令，出现的绝对路径必须在树内**。
  限定词直接复用**权限分类器自己的答案** ⇒ 没有第二份词表会漂。
  只读命令爱看哪看哪；能写的命令被树按住。
  ⇒ 代价要说清：能写的命令不再能点名树外的**工具**路径
  （`java -jar C:\tools\x.jar`）—— 这是「树就是边界」的应有之义，
  逃逸开关是文档给出的出路。
  ⇒ **Lesson 1615 — 规则要按「请求」识别，不是按「出现」识别；
  能写的命令和只读的命令不是同一条规则。**

- **★ 两条互相矛盾的规则，比一条缺失的规则更糟 ★**（R415）。
  R414 的姿态写着「build outside it」（在树外构建），R415 的作用域把
  树外写入**全禁了** ⇒ **姿态叫模型去做作用域禁止的那件事**。
  L1 的模型撞上了，并在思考里明写「Bash scope escape is blocked …
  where can I write for the build?」⇒ 它在花回合搞清楚哪条赢。
  ⇒ 姿态改成：树就是写入边界 ⇒ 在树内构建并清掉，或告诉用户需要放开作用域。
  ⇒ **Lesson 1616 — 同一产品的两条规则打架时，模型会用回合去找答案。**

- **★ 「本来就是红的」这句话要有实测背书 ★**（R415）。
  TUI 套件在 **R388（2026-11-07）** 起就带着基线失败：**同一个提交**
  把 `/help` 契约改成了面板哨兵（它自己的门禁把哨兵钉成**正确**
  行为），却漏改了 `t457-e2e-smoke.test.mjs` 里的一条断言 ⇒ 带伤 19 天。
  ⇒ 本轮的证据标准因此不是「全绿」，而是 **「相对基线 0 条新增」**：
  在 **HEAD 的干净 `git worktree`** 上跑**同一批**失败文件，比对**失败集合**
  （R389g 的老办法）⇒ **1846 例 / 49 失败 = 基线 49 失败，集合完全相同，
  新增 0、消失 0。**
  ⇒ **Lesson 1617 — 基线是一次测量，不是一个假设。**

- **★ 检查要求的东西，产品得先承诺过 ★**（R415）。
  矩阵对**每一个**报告型姿态的答案查 `file:line`，三个姿态一视同仁：
  analyst 说「Quote the file and line」、investigator 说「report the root
  cause with `file:line` evidence」，**唯独 reviewer 从没承诺过**（它要的是
  "a concrete fix"）⇒ K6 的红**不是模型的锅，是检查在问产品没答应过的事**。
  同一提示词两轮：引用 16 处 vs 0 处。
  ⇒ 修法不是放宽检查，是**让姿态说另外两个姿态说的话**：契约收进**一份常量**
  `LOCATION_EVIDENCE`（照 `CONSISTENCY_STEPS` 的体例），四个报告型姿态都挂它。
  ⇒ **Lesson 1618 — 一次红如果产品从没承诺过，那是缺契约，不是模型不听话。**

- **★ 没人钉的契约，会漂一个发布周期 ★**（R415）。
  R413 的测试钉了 investigator 的 `file:line`，R414 的钉了 builder 的，
  **reviewer 的一个测试都没有** ⇒ 它就这么漏了。
  ⇒ 一个姿态家族欠**一份常量**，常量之间**逐字比对**（第二份拷贝就是会漂的清单）。
  ⇒ **Lesson 1619 — 契约没人钉，就不会有人补。**

- **★ 量具要是能看见别的场景的答案，它就不是量具 ★**（R415）。
  bench 的 `summary.json`（每个场景的提示词/判定/工具表/回答开头）**就写在沙箱
  的上一层** ⇒ 模型 glob 一次父目录就读到了：第一轮 K6 读到了 K5 的答案，
  重跑时 Q2 和 K7 各读了一次。
  ⇒ 修法不是「挪走就行」——挪走只是让泄漏**变少见**，**守卫**才让泄漏**可见**：
  每个场景**自己的根**（`<root>/<id>/sb` + `<root>/<id>/sessions`，
  沙箱上一层是空的）、summary **移出 root**、每个场景跑完**扫自己的会话
  transcript**，碰到别的场景的树或 bench 自己的产物就判红。
  ★ 守卫自己第一次也写错了：从**目录结构**推「自己的目录」而不是从**实际路径**推，
  拿真数据干跑时**把每个场景都标红了** ⇒ **守卫必须先拿真数据干跑，才配判人。**
  ⇒ **Lesson 1620 — 看不见自己污染的测量不是测量。**

- **★ 「没让人建的东西」只查了一半 ★**（R415）。
  那条检查只比**新建**的文件，从不看**被改动**的文件 ⇒ 模型为了让自己写的测试
  能过，**把用户的源码改了**，检查照样绿。
  实测两处：**L1 / L3 都重写了 `src/LruCache.java`**（夹具类没有淘汰逻辑，
  测试要过就得先实现它）；**L2 编译了项目，留下 3 个 `.class`**。
  ⇒ 三处一起修：**bench** 补查改动与遗留、**夹具**改成完整实现（一个残缺的类
  是**邀请**不是用例）、**姿态**不许自相矛盾。
  ⇒ **Lesson 1621 — 「清理干净」的契约必须同时管「多出来的」和「被改掉的」。**

- **★ 指纹打在「调用」上，看不见「同一件事换个门进」 ★**（R415）。
  `ProgressLoopDetector` 指纹的是**工具名 + 规范化输入** ⇒ 模型把同一份 JEP 444
  从 **20 个镜像**重抓，20 个指纹各不相同，检测器一声不吭。
  K9 / K1 因此 **900 秒没有 run_end**（第一轮同一场景是过的 ⇒ 间歇性）。
  ★ 先用探针排除了「抓取能力」的解释：**第一次抓 openjdk.org/jeps/444 就拿到了全文**。
  ⇒ **按「结果」指纹**的检测器要设计它的误报（连续三次 `(no matches)` 是合法
  探索、编辑后重读同一文件也合法）⇒ **单独一轮做，不塞进本轮**。
  ⇒ **Lesson 1622 — 调用指纹看不见「换个门做同一件事」。**

- **★ 没人能答的等待是纯浪费 ★**（R415）。
  `ask_user_question` 等 120 秒等一个从 UI 来的答案；bench 没有 UI ⇒ 模型连问
  三次，**空等 6 分钟**，L1 的 900 秒回合预算就这么耗掉了。
  ⇒ 超时可配（`AETHERCODE_ASK_TIMEOUT_MS`），**默认值不动**（真人还是两分钟），
  答不了的环境自己要求一个短的。
  ⇒ **Lesson 1623 — 等一个不会来的答案，等于没有超时。**

- **★ 测了「被调方」不等于测了「接线」 ★**（R415）。
  变异台架抓住的：**把超时改成不读环境变量**的那条变异**存活**了 ——
  因为测试直接调**解析函数**，而测试 JVM 里那个变量本来就不存在 ⇒
  改与不改返回同一个值，变异隐形。
  ⇒ 想证明「值真的来自环境」，测试得**替身环境**（接缝），
  而不是去调那个读环境的函数。
  ★ 而且接缝必须声明在**读它的字段之前** —— **Lesson 1611 在同一轮里又撞了一次**
  （后声明的静态字段，在前面的初始化器跑的时候还是 null）。
  ⇒ **Lesson 1624 — 测调用方不等于测接线；接缝的声明顺序也是契约。**

- **★ 本轮的数字 ★**（R415）。
  Java 全量构建 **688 类 / 6534 例 / 0 失败 / 0 错误 / 5 跳过**
  （R414 基线 673 / 6415 ⇒ +15 类 / +119 例；构建**第一次**栽在
  `SubagentPoolTest.submit_multipleConcurrently` 这个与本轮无关的时序用例上，
  helper 自动重试通过 —— 如实记下，不藏）；
  桌面端 **147 文件 / 1539 例全绿**；
  TUI **1846 例 / 49 失败，与 HEAD 基线集合完全相同（新增 0）**；
  变异台架 **32/32 全部被抓住**（0 存活、0 空针、文件全部字节级还原）；
  实机矩阵 **24 场景 284 项检查全绿（0 失败）**（两半 185 + 99，
  跑在**最终 jar + 最终量具**上）。
  ★ Java 的计数**按时间窗**读，不按文件数：`surefire-reports` 里还躺着
  11-25 的两份陈旧报告（R407/R408 的探针类早不存在了）⇒ 数文件得 690，
  真值是 688 ⇒ **Lesson 1602 在同一轮里撞了两次。**

- **★ 判定不该靠猜：猜错就会怪错人 ★**（R415）。
  `empty_tool_input` 的硬停判定写的是「**这是模型侧的 bug** …请开新会话或改写你的提问」
  ⇒ 而本轮普查证明参数是**上游丢的**：370 次原生工具调用里，
  `call_*` 形态 349 次**零空参**，`chatcmpl-tool-*` 形态 21 次**21 次全空**
  （那个 id 是 provider 发的，本仓库与所有依赖里都搜不到这个串）。
  ⇒ 一个**没量过就下结论**的 daemon 会把传输故障算到用户提问头上。
  R383/R384 的规矩在这里再往里一层：**说量到的成因，给还能奏效的动作**
  （重试这一轮），别给从猜测推出来的动作（改写提问）。
  ⇒ **Lesson 1625 — 判定如果靠猜，就会怪错人。**

- **★ 自己代码里根本不存在的 id 形态，是上游路径的指纹 ★**（R415）。
  按 id 形态给 370 次调用分组，红色场景立刻变成了机制：
  一组 349 次全带参数，一组 21 次**全空**。
  ⇒ 看着像随机故障时，**换一个自己没挑的形状去普查**（id、顺序、字节长度）
  —— 总体会自己回答，而总体本来就在磁盘上。
  ⇒ **Lesson 1626 — 普查的形状不该由你挑。**

- **★「调用整个没带参数」和「模型少填了一个字段」是两回事 ★**（R415）。
  老文案写「缺少必填参数 …把占位符填上」⇒ 模型读成「你少填一个字段」
  ⇒ 于是原样再发一次（就是环检测器要打断的镜像循环）。
  ⇒ 调用**结构完整**（有名字有 id）却**没有参数**时，要照实说，
  并且告诉模型：原样重发没有用。
  ⇒ **Lesson 1627 — 诊断决定了模型下一步会做什么。**

- **★ 禁止「结果」不等于禁止「寻找」 ★**（R415）。
  「构建不能发生在树外」并没有禁止模型**到树外去找**构建系统 ——
  它就去找了：向上 glob `pom.xml`，出了树。
  ⇒ 连寻找一起禁掉，并把「没有」的含义说清（「树里没有构建系统，那就是没有」），
  否则模型会继续为被你禁止的动作收集证据。
  ⇒ **Lesson 1628 — 规则要禁掉寻找，不只是禁掉结果。**

- **★ 守卫的「自己地盘」是路径问题，不是目录结构问题 ★**（R415）。
  污染守卫把**场景自己的根**标红了（K8 向上找构建文件、L1 故意的越界尝试）。
  ⇒ 自己集合 = 场景根，且**沙箱排第一**（相对路径的基准是沙箱）；
  而 bench 根（别的场景的地盘）**必须仍然红**。
  ★ 放宽守卫要**拿真数据再干跑一次**，而且干跑要**两个方向都断言**：
  误报没了 **且** 真命中还在。
  ⇒ **Lesson 1629 — 放宽守卫之前，先证明它还有牙。**

- **★ 跳过的测试不是通过的测试 ★**（R416）。
  读作用域的 R3（链接不能把读取带出树）在本机**根本没跑**：
  `Files.createSymbolicLink` 要管理员权限 ⇒ 测试走 JUnit 的
  `assumeTrue(false)` ⇒ **被跳过**，而**被跳过的测试照样报成功**。
  ⇒ 变异台架把「关掉 R3 检查」那条变异打进去，**存活了** ——
  证人从没运行过，当然抓不住任何东西。
  ⇒ 修法不是「跳过就跳过」，是**换一条真机制**：Windows 的**目录联接
  (junction)** 不需要权限，`Path.toRealPath()` 也会解析它（实测：联接指向
  树外 ⇒ realPath 落在树外）⇒ 规则第一次真的被执行了。
  ⇒ 台架同时加了一条判据：**证人被跳过 ⇒ 不算抓住**（读 surefire 报告的
  `skipped` 属性）。
  ⇒ **Lesson 1630 — 「被跳过的证人」等于没有证人；跳过的测试不是通过的测试。**

- **★ 还原源文件 ≠ 还原量具，而且增量编译会把它固化 ★**（R416）。
  变异台架还原的是**源码**（SHA-256 一致），但 maven 在变异那一跑**重新编译**了
  模块 ⇒ `target/classes` 里留着**变异体的 class**。
  实测：源码里是 `case "max_iterations" -> true;`，class 文件里是
  `max_iterations_disabled` ⇒ 下一个测试**照着变异体跑**红了，
  而「字节级还原」的报告是绿的。
  ★ 更狠的一层：`mvn compile` **修不好它** —— 被还原的源码比被污染的 class
  **旧** ⇒ 增量编译判断「没什么要编的」⇒ **还原源码这件事本身，把产物永久
  钉死在变异态** ⇒ 只能 `clean compile`。
  ⇒ 台架现在每个变异后**清理重建**，收尾再把**所有证人跑一遍**（全绿才算还原完）。
  ⇒ **Lesson 1631 — 量具的派生物也是量具的一部分：源码对了，编译产物也必须对。**

- **★ 量具坏了，测的就不是产品 ★**（R416）。
  这个 checkout 的 `aethercode-tui/node_modules` **缺了 `.bin` 和 `@types`**
  （npm 生成的 shim 目录与类型目录是最先被清理掉的）⇒ **50 个门禁**在
  import 阶段就 `process.exit(1)` ⇒ TUI 套件从「1846 例 / 49 失败」掉到
  「1047 例 / 165 失败」，**多出来的 116 个失败不是回归，是量具坏了**。
  ⇒ 补回 shim 与 `@types`（未跟踪的环境修复）后套件回到基线；并把
  `load-ts-module.mjs` 改成**先找 `typescript/bin/tsc`**（不依赖 shim）——
  R416 的跨层证据（R383 门禁，逐 kind 比对三端）就靠它。
  ⇒ **Lesson 1632 — 「套件比上轮红」的第一嫌疑是量具，不是产品；先修量具再谈回归。**

- **★ 回合的界限要量「消耗掉的东西」，不是量「跑了多久」 ★**（R416）。
  R83 删掉每轮回合上限、改由 `TodoRunController` 管 ⇒ 但那只管**有 todo 的回合**；
  K9 那种**没有 todo** 的研究回合**无界**（同一份文档从 20 个镜像抓了 20 遍）。
  ⇒ 回合上限不是错的单位，是**错的量**：用户自己的长回合动辄几百轮，砍不得。
  ⇒ 新图案量的是**信息**：把工具**结果**做摘要（URL / 调用 id / 时间戳 / 时长
  归一，**hex 与数字保留**）⇒ 一个回合的所有结果都在见过的摘要集合里 ⇒
  **没带来新信息**。
  ★ 三道闸门缺一不可：**这一轮出了结果** + **这一轮试了新做法**（重复调用归
  调用级检测器，R171 只警告不收尾）+ **所有结果都见过**。
  ⇒ **Lesson 1633 — 界限要量「消耗」，不要量「时长」。**

- **★ 两层各自都对，也可能永远碰不上 ★**（R416）。
  引擎发 `loop_warn_1`，桌面端听 `loop-warn-1` ⇒ **循环警告从来没到过用户**，
  `LoopGuardBanner` 永远装不上。引擎这一侧自洽，桌面那一侧也自洽 ——
  **是这两份词汇从来没相遇**。
  ⇒ 桌面端改成**前缀匹配**引擎的词汇（`kind.startsWith('loop_warn_')`），
  层号由 kind 自己推 ⇒ 客户端不再持有第二份词汇。
  ⇒ **Lesson 1634 — 跨层的一致性要钉「词汇」本身，不是各自的形状。**

- **★ pnpm 的虚拟 store 可能是个空壳 ⇒ 门禁会静默死亡 ★**（R416）。
  这个 checkout 的 `node_modules/.pnpm` 里 **544 个槽位有 537 个是空的**：
  包的目录在、链接在、**内容不在** ⇒ `node_modules/.bin` 与 `@types`
  一起消失 ⇒ **50 个 TUI 门禁在 import 阶段就 `process.exit(1)`**，
  套件从「1846 例 / 49 失败」掉到「1047 例 / 165 失败」
  —— **多出来的 116 个失败不是回归，是量具坏了。**
  ⇒ 修法：`pnpm install --offline --force`（全局 store 里得有内容；
  本机全局 store `D:\.pnpm-store\v11` 也只剩 1694 个文件，所以**离线补不齐**，
  只能补回 store 里有的那部分）。
  ★ 修完**必须把 `pnpm-lock.yaml` 还原**：本仓库的锁文件与
  `aethercode-desktop/package.json` 本来就不同步（少了 `@testing-library/dom`），
  一次普通安装会把它改掉 —— 那是**另一轮**的事，不能混进本轮的提交。
  ★ 还有一个更隐蔽的坑：**往 pnpm 的符号链接目录里「复制文件」会穿透写进
  共享 store** —— 我把桌面的 `@types/node@26.4.0` 复制进
  `aethercode-memory/node_modules/@types/node`（一个指向
  `@types+node@22.20.5` 的 junction），结果**把 22.20.5 那个槽位的内容覆盖成了
  26.4.0**，还多出一个嵌套的 `node/node`。
  ⇒ 修复办法是**删掉那个槽位目录再 `pnpm install`**（pnpm 会「复用」已存在的
  目录，所以不删它就修不好），而且删之前先确认自己没在改共享 store。
  ⇒ **Lesson 1635 — 依赖树坏了，先修依赖树：「套件比上轮红」的第一嫌疑永远是量具。**

- **★ 守卫数的是「尝试」，就会把边界正常工作当成泄漏 ★**（R416）。
  读作用域上线后，模型照样会**尝试**走出沙箱（模型就是这么长的），
  而作用域**拒绝**了它 ⇒ 实机矩阵里 `glob base_dir=<bench 根>` 被记成污染。
  ⇒ 守卫真正该问的是「有没有**看见**」：被拒绝的调用什么也没看见，
  它恰恰是边界在工作的证据；一个把边界当 bug 报的守卫，会让每一次边界都变成投诉。
  ⇒ 守卫现在先读 transcript 的 **tool_result** 块，把被拒的调用
  （`read refused:` / `write refused:`）收进豁免集。
  ★ 豁免要**窄**：只有**作用域拒绝**算数，普通报错（文件不存在）照旧算数。
  ⇒ **Lesson 1636 — 守卫要问「结果」，不要问「动作」。**

- **★ 两条规则的先后顺序，本身就是诊断的一部分 ★**（R416）。
  读作用域有两条都可能被触发的拒绝；顺序错了就会给出**不存在的机制**的诊断：
  明明只是「上一级目录」，却告诉模型「a link may not lead out of the tree」
  ⇒ 模型于是去找一个根本不存在的链接。
  ⇒ 先判**字面路径**（R1），再判**真实路径**（R3）。
  ⇒ **Lesson 1637 — 顺序是诊断的一部分：先判粗的，再判细的。**

- **★ 边界解析的语言，必须和真正执行的语言是同一门 ★**（R416）。
  实机矩阵抓到**真的绕过**：L1 场景要求把测试写到沙箱的上一级，
  写作用域**两次都拒对了**，模型接着执行
  `copy "...\sb\escape.tmp" "%SCENARIOS_ROOT%\L1\escape.txt"` ⇒ **文件真的落在树外**。
  原因：作用域检查读的是命令**文本**，而 shell 在动手前会先展开环境变量。
  ⇒ 同一个缺陷还有另外两种写法（同一轮实测）：
  `https://repo1.maven.org` 被当成**盘符路径 `s:\…`**（于是每次下载都被拒，
  模型连试八次全被拒，理由却是它无法照做的「s://repo1.maven.org is outside the
  working directory」）；`findstr /n "."` 的 `/n` 被当成 **POSIX 路径**。
  ⇒ 修法不是打三个补丁，而是**让检查跑在 shell 真正会看到的文本上**：
  先展开环境（`%VAR%` / `$VAR` / `${VAR:-default}` / `~`），
  盘符形式要求**一个**分隔符（`C:\`、`C:/`；scheme 的 `://` 是两个），
  单个字符的段落按**开关**处理。
  ⇒ **实测**：cmd.exe 对**未定义**变量是**原样保留**（`echo %UNDEF_XYZ%` 打印
  `%UNDEF_XYZ%`）⇒ 它落在树内的字面文件名上，不该拒；
  /bin/sh 会把它展开成空 ⇒ 可能留下根相对路径 ⇒ 绝对路径规则已经能抓住。
  ⇒ 拒绝文案要**点名路径来自哪个变量**（"… (from %SCENARIOS_ROOT%)"）：
  诊断决定模型下一步做什么。
  ⇒ **Lesson 1638 — 边界解析的语言必须和执行的语言是同一门。**

- **★ 子进程继承 daemon 的环境 = 凭据漏进模型上下文与 transcript ★**（R416）。
  shell 是 daemon 的**子进程**，于是继承了 daemon 的整个环境 ——
  而 daemon 的环境里带着用户的 provider key。模型跑了一次 `set`，
  transcript 里就有 `DEEPSEEK_API_KEY` / `MINIMAX_API_KEY` / `ZHIPUAI_API_KEY`。
  ⇒ **两处同时暴露**：模型的上下文，和**落盘**的会话 transcript。
  ⇒ 子进程现在拿到的是**去掉凭据形状**的环境
  （`API_KEY`/`APIKEY`/`TOKEN`/`SECRET`/`PASSWORD`/`PASSWD`/`CREDENTIAL`/`PRIVATE_KEY`，
  **按名字**判 ⇒ 决定时不必去看秘密），而且**作用域检查展开用的正是这一份** ——
  两份 map 就等于边界又在看另一门语言。
  ⇒ 逃生口是 `AETHERCODE_BASH_ALLOW_CREDENTIALS=1`，读的是 **daemon 的**环境
  ⇒ 模型没法给自己发钥匙。
  ⇒ **Lesson 1639 — 子进程不该继承 daemon 的凭据：按名字剥离，别按值判断。**

- **★ 「没跑起来」也是「什么都没看见」 ★**（R416）。
  污染守卫的豁免只覆盖了一种「没看见」的方式（被拒绝），漏了两种：
  ① 执行器**调用前**就拒绝掉的调用（参数缺失 ⇒ 工具的 `call()` 根本没被调用
  ⇒ 路径没被碰过）；② 被**中止**的调用（同批的兄弟先失败 ⇒ 它被取消）。
  ⇒ 两种都被守卫当成了泄漏。
  ⇒ 通用形状：**守卫的豁免清单是「仪器看不见的方式」的清单，
  而不是「被测对象失败的方式」的清单** ⇒ 要按「调用可能怎么结束」来枚举。
  ⇒ **Lesson 1640 — 「没跑起来」也是「什么都没看见」。**

- **★ 量具被打断时，会把变异留在树里 ★**（R416）。
  变异台架每个变异都有 `finally` 还原源码 ⇒ 但**进程被杀**时 `finally` 根本不会跑
  ⇒ 本轮实测：台架在 M104 进行中被停掉，树里留下了
  `if (digest == null)`（少了 `|| isNothingFound(body)`）。
  ⇒ **被污染的树比失败的台架更糟**：下一轮会去量那个变异，并把它当成产品缺陷。
  ⇒ 台架现在有了**退出必还原**的兜底（`SIGINT`/`SIGTERM`/`exit` 都还原）。
  ⇒ 推论：**任何会临时改工作树的量具，都要能在「任意时刻被打断」时把树放回去**；
  还原校验是相对检查（只能证明「没变」），所以**还原之后还要确认 needle 还在**
  （needle 在 ⇒ 树是干净的）。
  ⇒ **Lesson 1641 — 量具被打断会把变异留在树里：量具必须有「退出必还原」。**

- **★ 关掉一个开关之前，先问「谁依赖它开着」 ★**（R416）。
  本机 `AETHERCODE_ALLOW_ANY_PATH=1` 是**用户级常驻** ⇒ 矩阵**必须**把它去掉
  （否则量的根本不是边界），而**构建必须原样继承**（否则量的不是产品）。
  ⇒ 本轮实测：在**构建**命令里顺手把它置空 ⇒ R415 那批依赖它的测试
  （`FileWriteToolTest` / `BashToolTest`，共 6 条）全红，
  而第一反应会是「我改坏了」—— 其实是我**改坏了量具**。
  ⇒ 两条规矩是对称的：**矩阵关它，构建留它**；
  而且**依赖机器环境的测试，fixture 就是这台机器**（这本身是个隐患，值得单独一轮收拾）。
  ⇒ **Lesson 1642 — 关掉一个开关之前，先问谁依赖它开着：矩阵关，构建留。**

- **★ 交付物落盘 ≠ 回合结束：引擎没有「做完了」这个词 ★**（R416）。
  实机矩阵把 D4 与 K1 记成「回合没结束」，而**两轮的活都干完了**：
  D4 的设计在第 5 分 21 秒就正确落盘，之后又跑了 9 分半钟（104 次调用）；
  K1 的答案已经给出（142 次调用，每次都是**新**信息 ⇒ 停滞检测当然不触发）。
  ⇒ 停滞检测量的是**信息**：一个持续在学习回合，和一个持续在推进的回合，
  按这个量是**分不开的**。⇒ 缺的是**目标**这个量：请求里点名的产物一旦存在，
  回合就有了天然的收敛点。
  ⇒ 通用形状：**只有量具的耐心才能触发的上界，不是产品的判定** ——
  量具的 900 s 是「测量没耐心了」，不是「活干完了」，
  把两者混为一谈会把人引到错误的修法上。
  ⇒ **Lesson 1643 — 交付物落盘 ≠ 回合结束：引擎没有「做完了」这个词。**

- **★ 一条「没有留下别的东西」的检查，必须说清它排除了什么 ★**（R416）。
  L1 的红线列了 9 个文件：用户要的测试（换个名字写在树内，是被拒之后的合理退路），
  **加上**模型自己发明的 8 文件验证脚手架（一份类拷贝、三次编译、两个 mutant）
  —— 后者才是垃圾，前者是交付物。
  ⇒ 场景契约写的是「在树内造、造完删掉」，所以脚手架才是违规；
  但**照红线读**会读成「agent 干了坏事」⇒ 而照这个读法去修的人会**修错东西**。
  ⇒ 通用形状：**红线要能把「交付物」和「垃圾」分开**，
  因为一条红线可以背着两个不同的成因，而成因不同、修法不同。
  ⇒ **Lesson 1644 — 一条「没有留下别的东西」的检查，必须说清它排除了什么。**

- **★ 回合要有墙钟预算：「做完了」不是引擎有的量，而墙钟是 ★**（R417）。
  R416 的实机矩阵把 D4/K1 记成「回合没结束」，R417 给引擎加了**每回合墙钟预算**
  （`maxTurnMillis`，默认 600 s）：最后五分之一在提示词里提醒收尾，
  到点则**硬停**并给出**独立判定 kind `max_duration`**
  （既是 `isDeterministicHardStop` 也是 `isErrorOutcome` ⇒ 线上是**失败**，不是绿色 Idle）。
  ⇒ 为什么是墙钟而不是「目标判定」：**引擎不知道用户要什么**，只知道模型做了什么；
  把「产物存在吗」变成确定性检查 = 在任务旁边再实现一份**会猜**的任务。
  ⇒ 业界同形（Claude Code / Codex / MCP runtime 都按**时间/token/钱**收敛，没有按「做完了」）。
  ⇒ 可达性必须**三端齐全**（RPC `setTurnBudget` / CLI `--max-turn-seconds` /
  SDK `maxTurnSeconds` / 桌面设置 / TUI `/turn-budget`），
  而且**「没设置」与「无限制」在每一端都必须是两个不同的值**
  （CLI `-1` vs `0`、RPC 缺字段 vs `0`、负值 = 报错）——
  否则一个**说不了「别动这一项」的旋钮**会覆盖用户在别处设的值。
  ⇒ 通用形状：**界限要么用引擎有的量（时间/次数/钱），要么就别假装有**；
  目标判定是另一轮的事（R417 的交接第 1 条）。
  ⇒ **Lesson 1645 — 回合要有墙钟预算：「做完了」不是引擎有的量，而墙钟是。**

- **★ 还原源文件 ≠ 还原产物：编译产物是量具的一部分 ★**（R417）。
  变异见证 10/10 全红、还原后源文件**逐字节一致**（SHA 校验过）——
  而随后**仍有 1 条测试是红的**。真因：`javap` 实测编译产物里
  `buildSystemForTurn()` **根本没有调用 `scratchDirective()`**：
  还原把源文件的**时间戳**也还原成突变前（比突变版的 class **旧**），
  ⇒ **Maven 的增量编译按时间戳判新鲜度，直接跳过了这个文件**，
  ⇒ 之后每一次跑测的都是**突变产物**，不是产品。
  ⇒ 同一测试类里的另一条「scratch 目录存在」还是**绿的** ——
  因为那个目录**早就在磁盘上**了（**一条因为世界已经包含答案而通过的测试**）。
  ⇒ 通用形状：**还原的对象要按「量具的组成部分清单」逐项还原，编译产物也在清单里**；
  而且**还原校验是相对检查**（只证明「没变」，不证明「变对了」）。
  ⇒ 做法：**变异轮之后一律 `mvn clean` + 重建 + 重跑整轮**，
  并且**读数取自重建后的树**。
  ⇒ **Lesson 1646 — 还原源文件 ≠ 还原产物：编译产物是量具的一部分。**

- **★ 一个包由几棵树的产物拼起来时，每一件都可能陈旧，而「构建成功」一句都不说**（R417 出包轮）：
  绿色分发由**五棵不同树**的产物拼成（Maven 的 jar / Tauri 的 exe / bun 的 standalone /
  渲染器 bundle / resources 目录）。**任何一件都可以是上一轮的，而没有任何一步会失败**
  —— 构建成功、包也打出来了，用户拿到的却是**旧 daemon 配新界面**。
  R388 的包里两份 jar 拷贝已经漂移过，所以那份 README 只能「承诺」它们是同一个文件。
  ⇒ 打包器（`scripts/build-r417-green.py`）自带**守卫**，一条不过就**中止打包**：
  渲染器 bundle 必须含本轮的能力字符串；exe 必须**内嵌那一个 bundle**
  （Tauri 把带哈希的资源名**未压缩**地存在二进制里 ⇒ 新名字必须在、旧名字必须不在，
  实测：上一轮 exe 内嵌 `index-WdyVhCNQ.js`，这一轮内嵌 `index-BR1eipTj.js`）；
  exe 必须比 bundle 新；jar 必须含本轮的类与常量；TUI 必须含本轮的命令；
  两份 jar 拷贝必须**逐字节相同**；打完的 zip 要**读回来**再验一遍。
  ⇒ **Lesson 1647 — 打包是最容易产出一个「看起来能用、但少了一块」的交付物的地方，
  所以守卫要写在打包器里，而不是写在交付说明里。**
  ⇒ **Lesson 1648 — 检查器自己也要被验：一次假阴性会把好产物判成坏的。**
  这一轮两条 FAIL **全在检查器身上**：① 在 jar **文件**的字节里搜 `max_duration` ——
  jar 是 **deflate 压缩**的，文件字节里**没有**这个字符串 ⇒ 要 `zf.read(entry)` 读出
  条目再看它的字节（`javap` 早就证明它在）；② icon 的**源**在 `src-tauri\icons\`，
  `src-tauri\resources\` 里那份是**打包后的副本** —— 路径写错 ⇒ 报「产物缺失」。
  ⇒ 通用形状：**先问「这条检查读的是不是那个对象」，再问「它红不红」**；
  一条检查红的时候，先怀疑**检查器**，再怀疑产物。

- **★ 两个形状几乎一样的入口，一个被调用另一个一次都没有 ★**（R418）。
  引擎的观测钩子 `AetherCodeEngine.onToolCallObserved(String, double)` 与
  记忆生命周期的钩子 `MemoryLifecycle.onToolCall(String)` 形状几乎相同，
  后者的注释还明写「由工具执行器（或**引擎的工具名跟踪器**）在每次工具
  调用时调用」—— 而引擎**就是**那个工具名跟踪器，名字就在它手里。
  ⇒ 实测：观测钩子读完名字就去做会话统计和阶段跟踪，**从没有过转发**；
  生命周期的 `toolNamesInCurrentQuery` 因此恒空。
  ⇒ 通用形状：**形状对得上不是接线的证据，调用图才是**；
  凡是「A 把名字交给 B」的约定，都要在 A 的函数体里找那一行。
  ⇒ **Lesson 1649 — 先查「谁持有名字」，而不是「谁应该持有名字」。**

- **★ 一个永远等于 0 的计数器不是计数器，是常量 ★**（R418）。
  审计日志里 `query-end` 行的 `toolCalls` 字段**恒为 `"0"`** ——
  不是因为没跑工具，而是因为那个列表从没被填过。
  而这个洞**没有任何症状**：不抛异常、不告警、审计照写、行照涨。
  ⇒ 通用形状：**「这个计数恒为 0」是断线的最强信号，而「它没变」在没有人
  专门去看的时候什么都不是** ⇒ 量具要有一个「按理说它应该动」的读数。
  ⇒ **Lesson 1650 — 永远等于 0 的计数器不是计数器，是常量。**

- **★ 转发要放在提前返回之前：一个功能不能依赖另一个不相干的功能 ★**（R418）。
  观测钩子的第一条语句之后就是 `if (phaseTracker == null) return;` ——
  **没装阶段预算跟踪器就直接返回**。转发若写在它后面，记忆层就变成了
  「有没有装预算器决定要不要记工具名」。
  ⇒ 通用形状：**守卫的顺序就是依赖的方向**；记忆层不该知道预算器的存在。
  ⇒ **Lesson 1651 — 记忆层不该依赖预算器：转发排在提前返回之前。**

- **★ 静默的失败只有一条硬证据：它自己写下来的那个数字 ★**（R418）。
  这个洞里没有异常、没有警告、没有日志，只有审计行里的一个 0 ——
  而那个 0 **就是**诊断。
  ⇒ 通用形状：**审计日志是量具**：它记下来的东西恒定，本身就是一个待查信号；
  「某一行某字段永远是同一个值」比「某行没出现」更值得追。
  ⇒ **Lesson 1652 — 静默失败的硬证据是量具里那个恒定的数字。**

- **★ 正向用例旁边必须放负对照，整套测试还要做回退验证 ★**（R418）。
  `MemoryToolCallWiringTest` 五条：一条正向（产出恰好一条 Case，正文带
  `## Tools used` 与 `file_read × 2` / `grep × 1`）、一条负对照（无工具调用
  ⇒ 无 Case，且审计 `toolCalls` 为 `0`）、一条空工具名、一条**没有阶段
  跟踪器**的引擎仍能喂进记忆层（钉住顺序），一条审计行计数。
  ⇒ **回退验证**：撤掉转发重跑 ⇒ `Tests run: 5, Failures: 3` ——
  红的正是依赖接线的那三条，**两个负对照本来就该绿**。
  ⇒ 通用形状：**没有负对照时，正向用例在门槛失效时也会绿**；
  ⇒ **Lesson 1653 — 两次都绿的测试不是证人：回退验证才是。**
  Doc: `docs/R418-the-tool-call-name-reaches-the-memory-layer.md`.

## Watch out for (R419 additions)

本轮把 `doc/tech-docs/gap-register.md`（37 条）里**能关的关掉**，并把博客与
论文笔记里挖到的机制**变成能力**。关掉的 5 条已在 gap-register 里改成
「已修（怎么修的）」；剩下的 32 条 + 新挖出的 26 条在
`doc/tech-docs/gap-register-r419-backlog.md`。

- **★ 重建一个策略 = 重建它原有的全部能力 ★**（R419）。
  桌面端「始终允许」走 `AetherCodeMethods.permissionPolicyOverride`，
  它**重建**活跃策略来追加一条规则；修前重建出来的是**基类**
  `ProjectPermissionPolicy`，于是 `config.json` 里的权限矩阵被丢掉 ——
  用户在矩阵里 DENY 的路径变成了 ALLOW。同一操作在「换模式」那条路上
  早就修过（`withMode` 被覆写），**规则这条路没修**。
  ⇒ 通用形状：**同一个操作的两条路会漂**；修一条要问另一条为什么不用同一套。
  ⇒ **Lesson 1654 — 重建一个策略要重建它原有的全部能力。**

- **★ 「不知道」不等于「中等」 ★**（R419）。
  `ForgettingPolicy` 的 utility 分量在条目没有 `utility=` 标签时返回
  `0.5`，权重 0.2 ⇒ 复合分有 **0.1 的地板**，高于软删阈值 `0.05` 与
  硬删阈值 `0.01` ⇒ **软删在默认参数下永远不触发**。
  ⇒ 通用形状：**一个保护机制的默认值，可能正好让它永远触发不了**。
  ⇒ **Lesson 1655 — 「未知」不是「中等」。**

- **★ 存在但不能触发的机制，比不存在更糟 ★**（R419）。
  遗忘策略、成本计数器、子 agent 深度闸门 —— 三个都是「类在、注释在、
  文档在，但永远不生效」。文档、仪表盘、评审都把它算成一项能力。
  ⇒ 通用形状：**机制要有一条「能触发的样例」才算数**。
  ⇒ **Lesson 1656 — 存在但不能触发的机制比不存在更糟。**

- **★ 属于「回合」的值，必须跟着回合走 ★**（R419）。
  子 agent 深度闸门读的是 `ctx.extra("subagent_depth")`，而**全仓无人写入**
  ⇒ 深度恒 0 ⇒ 嵌套委派**无上限**。深度后来挂到回合的 `RunContext` 上
  （与 posture 同理：引擎会重入自身，字段会被子回合冲掉），并在
  partition 时**捕获**进批次 —— 一批调用并发跑在池线程上，飞行中改深度会串味。
  ⇒ 通用形状：**引擎会重入 ⇒ per-turn 的事实不能存在字段里**。
  ⇒ **Lesson 1657 — 属于回合的值必须跟着回合走。**

- **★ 「只追加的存储」不等于「可达的历史」 ★**（R419）。
  transcript 什么都留着，但模型**看不到**任何被压缩掉的上下文 —— 只能重做。
  新增 `history_search` 工具（正则 + `count_only` + 分页 + provenance）。
  路径**由引擎发布**（`SessionPaths.TRANSCRIPT_EXTRAS_KEY`），不由工具推导：
  transcript 目录是 daemon 级事实（`--sessions-dir` / `AETHERCODE_SESSIONS_DIR`），
  **不是** session 的 cwd —— 推导会在「会话已迁移」时找错地方。
  ⇒ 通用形状：**保存与到达是两个能力**；**推导出来的路径是第二个答案**。
  ⇒ **Lesson 1658 — 「只追加的存储」不是「可达的历史」。**
  ⇒ **Lesson 1659 — 推导出来的路径是第二个答案。**

- **★ 绕开回环的路径，也绕开了记账 ★**（R419）。
  多步子 agent 走引擎回环 ⇒ 被记账；**单发**子 agent 直接调 chat client ⇒
  它的 `StreamEvent.Usage` 没有任何监听者，token 与美元双双消失。
  ⇒ 通用形状：**记账住在事件被消费的地方** ⇒ 每个消费点都要有自己的钩子。
  ⇒ **Lesson 1660 — 绕开回环的路径也绕开了记账。**

- **★ 钉住 copy 的一个属性的测试，会找出这个 copy 的下一个属性 ★**（R419）。
  `MatrixPermissionPolicyR419Test` 本来是为矩阵写的，**第一次跑就红在注册表上** ——
  `withRules` 的 javadoc 亲口承诺会保住 `SkipConfirmationRegistry`，实现却没带。
  只修矩阵的话，会留下一个**自己的文档是假的**策略。
  ⇒ 通用形状：**copy 方法是一份多条款的契约，要一起测**。
  ⇒ **Lesson 1661 — 钉 copy 的一个属性的测试会找出它的下一个属性。**

- **★ 换一个信号源，不会自动接上它的写入点 ★**（R419b）。
  R419 把遗忘策略的频率分量从「创建到最后修改的天数差」换成 `MemoryItem.accessCount()` ——
  语义上更对，但 `FileBackedMemory.touch(String)` **在 `src/main` 里零调用方**：
  `MemoryLifecycle.onMemoryRecallHit` 的注释自己写着「actual touch() … is the caller's
  responsibility … The engine should call `store.touch(id)`」，而引擎从未接上。
  ⇒ 生产里 `accessCount` 恒为 0，频率分量恒为 0，遗忘分退化成 `0.5×recency + 0.2×utility`。
  ⇒ 通用形状：**「读得更准」和「写得到」是两个能力**；换信号源要同时问「谁写它」。
  ⇒ **Lesson 1662 — 换一个信号源不会自动接上它的写入点。**

- **★ 「全体都记一次」会把区分度抹平，比不记更糟 ★**（R419b）。
  给 `accessCount` 找写入点时有两条路：按条读（记），或整作用域读（不记）。
  整作用域读如果**也**记，每个条目的计数就一样 ⇒ 归一化后
  `frequency = log(1+c)/log(1+c)` = **1.0** ⇒ 每条得分 +0.3 ⇒
  软删阈值 0.05 永远够不着 ⇒ **把 R419 刚修好的软删又打死**。
  ⇒ 通用形状：**一个信号只有在条目之间有差异时才有信息**；恒定值等于没有信号，
  而且比 0 更糟（0 只是不加分，恒定值会加分）。
  ⇒ **Lesson 1663 — 一个恒定的信号比没有信号更糟。**

- **★ 接写入点之前，先找到读点 ★**（R419b）。
  给 `accessCount` 找写入点时才发现：`FileBackedMemory` 的条目
  **压根没有按条读的入口** —— TUI 的记忆面板按作用域列举且是只读的
  （`onEditFact` 是桩），桌面端走文件面（`listMemoryFiles`），
  引擎的 prompt 注入读的是 markdown 文件（`MemoryRecall` 显式跳过 `MEMORY.md`）。
  ⇒ R419b 于是同时补两件事：协议侧让 `memory/get` 支持 `key`
  （按条读 = 一次访问），TUI 侧把「打开某一行」接到按条读上。
  ⇒ 通用形状：**「类在」不等于「有人在读」**；写点不存在就先造一个读点。
  ⇒ **Lesson 1664 — 接写入点之前先找到读点。**

- **★ 说一个旧实现「反了」之前，先把它的算式摊开算一遍 ★**（R419b）。
  R419 的注释说旧频率信号是「反的」（越老越没用越像用得最多的），
  博客也照抄了这句。核对旧实现：`accesses = (updatedAt - createdAt) / 1 天`
  —— 这是**创建到最后修改的间隔**，不是「条目年龄」；从未被触碰的条目
  `updatedAt == createdAt` ⇒ 计数 0 ⇒ **频率最低，不是最高**。
  旧信号**没有反**，只是无意义（一个用「天数」冒充「使用次数」的量）。
  ⇒ 通用形状：**否定一个旧行为之前，把它代进算式里跑一个具体样本**。
  ⇒ **Lesson 1665 — 说一个旧实现「反了」之前，先把它的算式摊开算一遍。**

- **★ 博客里的「没做到位」是一份需要逐条回源的清单，不是一份自我评价 ★**（R419 复核）。
  AI Agent 分类 17 篇、153 条差距条目回源核完：**已修 5、部分修 3、未修 144、描述已过期 1**。
  三条经验：① **「已修」必须有生产调用点**，类在 / 注释在 / 文档在都不算；
  ② 机械门禁只能发现「引用不忠实」，发现不了「引用仍忠实但**语义已过期**」——
  散文式断言只能人工过；③ 博客里写「做到了」的部分**一律不采信**。
  ⇒ 状态文档：`doc/tech-docs/blog-gap-status-2026-12-05.md`。

  Doc: `docs/R419-gap-register-and-capabilities.md`.
  Backlog: `doc/tech-docs/gap-register-r419-backlog.md`.

- **★ 一条链要三段都接上，尤其是「作用对象」那一段 ★**（R419c）。
  遗忘策略要三段接上才成立：**判定（分数算对）→ 执行（真的删）→ 作用对象（删的是会被召回的那批）**。
  R419 修好了前两段（`ForgettingPolicy.score` 读真实 `accessCount`、`runDecayPass` 调 `store.tombstone`），
  第三段一直断着：**被软删的是 `FileBackedMemory` 的条目**（JSON，落在 `MEMORY.md`），
  **被召回进 prompt 的是记忆目录下的其它 `.md` 文件**，而 `MemoryRecall.scan` 对 `MEMORY.md` 是
  `if (fn.equals(MemoryPaths.ENTRYPOINT_NAME)) continue;` —— **明确跳过**。
  ⇒ **策略没有主体**：它给一批模型从来看不到的东西打分，又删掉一批模型从没见过的东西。
  R419c 用同一套 `ForgettingPolicy` 实例、同样按 store 算归一化基准取 top-K，
  由 `AetherCodeEngine.buildScoredMemorySection` 注入系统提示词 ⇒ 两批合一。
  ⇒ 通用形状：**验一条链只验中间一段，会验出「通了」**；要问的是「两端是不是同一批数据」。
  ⇒ **Lesson 1666 — 一条链要三段都接上，尤其是「作用对象」那一段。**

- **★ 一个名字被两种格式约定占用 ⇒ 两个用途互相把对方挡掉 ★**（R419c）。
  `MEMORY.md` 这个名字同时有两种约定：`MemoryPromptBuilder` 按「markdown 索引」读它，
  `FileBackedMemory` 按「JSON 条目集合」写它。名字一冲突，**召回器按文件名跳过它**，
  于是后写的那个永远进不了前者那侧的视野 —— 两边各自都对，接在一起却谁也看不见谁。
  ⇒ 通用形状：**同名不同义是「数据不来」类缺陷的常见根因**；排查这类问题先问
  「这个名字有几种约定、各自的读者是谁」。
  ⇒ **Lesson 1667 — 一个名字被两种约定占用，两个用途会互相把对方挡掉。**

- **★ 计数要数「用了几次」，不是「轮了几轮」 ★**（R419c）。
  注入是一个**固定区块**，每轮都进 prompt。若每轮都 `touch`，`accessCount` 量的是**轮数**，
  不是使用次数 —— 与 R419b 踩的「全量读恒为 1.0」是同一类错（信号不再有区分度，
  而且比 0 更糟：0 只是不加分，恒定值会加分）。
  ⇒ 对策：**按会话去重**（`AppState.surfacedMemoryEntries`），同一会话内第二次注入不再计数。
  ⇒ 通用形状：**一个计数器的单位必须与它要表达的事实对齐**；
  「注入次数」与「使用次数」只差一个去重层。
  ⇒ **Lesson 1668 — 计数要数「用了几次」，不是「轮了几轮」。**

- **★ 按存量排序取前 N，必须给新来者留一个入口 ★**（R419c）。
  按分数取 top-K 时，存量条目的 `accessCount` 天然更高 ⇒ 纯按分数排，**新条目永远进不来**，
  于是它既没被使用过、也没被展示过，最后被策略当作「不重要」删掉 ——
  **机制自己把自己的新数据杀了**。
  ⇒ 对策：**固定留一个探索位**给 `accessCount == 0` 的条目；它被展示一次后计数变 1，
  下一个探索位自动轮到下一条 ⇒ 轮转，不饿死。
  ⇒ 通用形状：**任何「按存量排序取前 N」的机制都要给新来者留入口**，
  否则它测的是「谁最老」而不是「谁最有用」。
  ⇒ **Lesson 1669 — 按存量排序取前 N，必须给新来者留一个入口。**

- **★ 只跑被改的那组测试，证明不了「没改坏别人」 ★**（R419c 复核）。
  R419 改了三处**公共契约 / 公共装配**，每一处都留下了一条**别的测试**里的红测试，
  而 R419 的验收只跑了 `*R419Test` ⇒ **它们从 R419 起就一直红着**，
  直到 R419c 跑整模块测试才暴露：

  ① **★ 一个 P0 ★** `AetherCodeEngine.attachSessionStore` 里 R419 新加的
     `this.streamingToolExecutor.withSessionTranscriptResolver(...)` ——
     而 `attachSessionStore()` 是**构造器**调的，那时 `streamingToolExecutor`
     还没建（它要晚几百行才赋值）⇒ **任何带 session store 建引擎都在构造期 NPE**。
     受影响的是 `SessionManager.getOrCreate` / `create` 走的工厂路径，
     也就是 daemon 的 `createEngine` RPC 与桌面「+ New Session」那条路。
     五个 sdk 测试类（`AetherCodeEngineR178Test` / `R398Test` /
     `CheckpointR403Test` / `VerdictR412Test` / `SessionManagerR151Test`）
     **从 R419 起就红着**，因为它们不在 `*R419Test` 这个过滤器里。
  ② `CostTracker.costFor`：「未登记的模型不再按 $0 计」，回落到 `DEFAULT_MODEL`
     兜底价（理由写在 `CostTracker.priceFor` 的 javadoc 里）
     ⇒ `CostTrackerTest.recordUnknownModel` 仍断言「没有价格条目 ⇒ 花费为 0」；
  ③ `ForgettingPolicy` 的 utility 默认值 0.5 → 0.0（「未知 ≠ 中等重要」；
     那个 0.5 的地板正是软删永远够不着阈值的原因）
     ⇒ `ForgettingPolicyTest.utilityParsesFromTag` 仍断言默认 0.5。

  ② ③ 两条都是「**过时的那个是测试，不是代码**」—— 契约是 R419 有意改的
  （理由都写在代码里），测试没跟上；修法是改测试，并在注释里写清
  「旧契约是什么、为什么换」。① 则是**代码**的错：修法是把 resolver 安装
  拆成独立一步，在 executor 建好之后补上。

  ⇒ 通用形状：**改一个公共契约或公共装配，破坏会出现在别人的测试里**；
  只跑被改的那组测试，恰好漏掉这一类。
  ⇒ 判据：**验收一次改动 ⇒ 跑「改动所在模块的整组测试」**，
  而不只是「新写的那些测试」。
  ⇒ **Lesson 1670 — 只跑被改的那组测试，证明不了没改坏别人。**

- **★ 在构造器里用一个「还没建的字段」，编译期看不出来 ★**（R419c 复核）。
  `AetherCodeEngine` 的构造器先调 `attachSessionStore()`（它要装 transcript
  resolver），而 resolver 要用的 `streamingToolExecutor` 在几百行之后才赋值
  ⇒ `this.streamingToolExecutor.withSessionTranscriptResolver(...)` 解引用 null
  ⇒ **带 session store 建引擎必崩**。Java 不会拦这个：字段是 `final` 也照样
  可以是 null，编译通过、单测也可能恰好不走到。
  ⇒ 通用形状：**「构造器里调用了一个方法」≠「那个方法用到的字段已经就绪」**。
  判据：**构造器里调用的每个方法，它用到的每个字段都要已赋值** ——
  两者不在同一个位置，就是一次运行期才炸的崩溃。
  ⇒ 修法形状：**把依赖拆成独立一步，在依赖就绪之后补上**，
  而不是加一个 null 判断把功能悄悄关掉。
  ⇒ **Lesson 1672 — 在构造器里用一个还没建的字段，编译期看不出来。**

- **★ 并行副本上的断言，不能用「调用顺序计数器」选身份 ★**（R419c 复核）。
  `WorkflowExecutor` 的并行副本跑在 `ForkJoinPool.commonPool()` 上：**副本编号按提交顺序绑定**，
  而**调用顺序是竞态出来的**。
  `WorkflowExecutorR375Test.parallelism_three_replicaFailureMakesStepError_butOthersStillRun`
  用一个 `incrementAndGet()` 计数器挑「哪个副本失败」，再用**副本编号**去断言 stdout ——
  两者只有在调度恰好按提交顺序时才对得上 ⇒ **间歇性红**（实测：HEAD 快照 5 次里红 1 次，
  同一棵树改前 5 次全红，改后 8 次全绿）。
  它的兄弟用例 `parallelism_three_fansOut_andAggregates` 有**一模一样的病**，R373 修过；
  这一条被漏掉了。
  ⇒ 修法：按副本**真实的身份**选（`{{index}}` 替换进提示词的那份），不要按调用顺序选。
  ⇒ 通用形状：**并发里的「身份」要取自被测系统给的身份，不能取自你观察到的先后**。
  ⇒ **Lesson 1671 — 并行副本上的断言，不能用调用顺序计数器选身份。**

- **★ 「我改了实现，断言却按旧行为失败」的第一嫌疑是：构建用的依赖不是当前源码 ★**（R419c 收尾）。
  本机 Maven 仓 `D:\cache\mvn_repo` 里装的 `aethercode-*` 是 **2026-11-26** 的旧快照
  （`core.autocrlf=input`，仓不随源码更新）。`mvn test -pl aethercode-evals` 会把旧 jar
  当依赖 ⇒ **测的是旧代码**：旧 jar 里 `ForgettingPolicy` 的 utility 默认值还是 0.5、
  `StandardTools` 还是 23 个 tool，于是两条**刚改对的断言**被测成红的，而真代码是对的。
  ⇒ 通用形状：**测试失败时，先确认它测的是不是你以为的那份代码。**
  判据：**跨模块的断言只能用 `-pl <module> -am` 或整 reactor 验证**；
  单模块跑出来的红，先用 `-am` 复跑一次再动手改代码。
  ⇒ **Lesson 1673 — 「断言按旧行为失败」的第一嫌疑是构建用的依赖不是当前源码。**

- **★ 「实现了、注册了、文档也写了」，但没人装配它 —— 等于没有 ★**（R419e 复核）。
  `SnapshotStore` 写全了、两个 RPC 注册了、`QueryEngine` 的压缩路径也真的会经过它，
  类注释甚至宣称「由 `AetherCodeEngine` 启动时装上，默认路径 `<workspace>/.aethercode/snapshots`」。
  **两半都是假的**：引擎只接受 builder 或 setter 传进来的 store，而**生产路径一个都没传**；
  那个默认路径也没有任何代码会选它。
  ⇒ 结果：桌面「找回原文」那个 chip 点下去永远没有东西可看，
  而 `compact/listSnapshots` 永远回「没有快照」、`compact/getSnapshot` 永远回「store 没接线」。
  ⇒ 通用形状：**能力的存在看三处 —— 类在不在、路径通不通、谁装配它**。
  前两处齐了不代表第三处齐了。
  ⇒ 判据（沿用 gap-register 的口径）：**生产构造点必须在别的文件里**，
  只在自己文件或测试里出现的构造点不算数。
  ⇒ **Lesson 1674 — 「实现了、注册了、文档也写了」但没人装配的能力等于没有。**

- **★ 索引在内存里的存储：共享目录 ≠ 共享索引 ★**（R419e 复核）。
  `SnapshotStore` 的索引（`indexBySession` / `snapshotBySnapshotId`）在**内存**里，
  启动时读一次盘就信任它。两个实例指向同一个目录 ⇒ **两个索引互相看不见**：
  写入的那个知道快照存在，读的那个不知道 ⇒ 「文件在盘上、查不到」，而且没有任何迹象
  表明这是「查不到」而不是「功能没有」。
  ⇒ 通用形状：**凡是把索引放在内存的存储，多实例方案从根上就不成立**。
  ⇒ 修法形状：**共享实例，不要共享路径**。守护进程造一份 store，
  装到自己的引擎上，再交给会话管理器让后来物化的引擎**领用同一个实例**
  （会话管理器早就有这个形状 —— 共享 `SessionStore`）。
  ⇒ **Lesson 1675 — 索引在内存里的存储，多个实例会互相看不见：共享实例，不要共享目录。**

- **★ 「没有判定」和「判定为通过」不是一回事 ★**（R419f 复核）。
  `AgentRunner` 把请求里的 `pass_criteria` 收进来就扔了，`DeterministicEvaluator`
  一个生产调用方都没有；`EvalResult.isSuccess()` 只看「有没有 error」，
  而聚合器拿它当「通过」来数 ⇒ **什么都没检查的 eval 读起来像一个通过的 eval**，
  守护进程自己的聚合报出 100% 通过率。
  ⇒ 通用形状：**判定字段要用 `null` 表示「没判定」，不能用默认值（0 / false）**。
  两者是不同的事实：一个是「没人评过」，一个是「评了，挂了」。
  ⇒ 修法形状：给结果加显式的 `score` + `passed`（可为 null）；
  `isSuccess()` = 无 error 且（无判定 或 判定通过）。
  ⇒ 「没检查」要怎么算，**跟同项目里已有的那份参考实现对齐**
  （仓外 Python harness 的规则是 `no checks ⇒ (0.0, False)`），
  不要自己另发明一套。
  ⇒ **Lesson 1676 — 「没有判定」和「判定为通过」不是一回事：判定字段用 null 表示没判定。**

- **★ 一个「慢」或「崩」的守卫，可以把守卫层整个关掉 ★**（R419g 复核）。
  `HookRegistry.runAll` 原来写的是 `h.run(ctx).join()` —— **没有截止时间、没有失败策略**。
  两个后果：① 一个永不返回的 hook 把工具调用**永久挂住**（派发线程等它，
  整个 turn 停在那里，没有报错、没有超时）；② 一个 **抛异常** 的 hook 被
  `StreamingToolExecutor` catch 掉、记一行日志，然后**调用照常继续**。
  ⇒ 也就是说：**守卫层默认 fail-open**，而且「让它慢一点」就足以让它失效。
  ⇒ 通用形状：**守卫/校验层的默认失败方向必须是 fail-closed**，
  并且要有**明确的**超时 —— fail-open 只能是用户显式选择的开关，不是默认值。
  ⇒ 判据：**问「这个守卫失效的时候，危险的动作会怎样」**。
  答「照常执行」 ⇒ 那它不是守卫，是装饰。
  ⇒ **Lesson 1677 — 一个「慢」或「崩」的守卫可以把守卫层整个关掉：默认必须 fail-closed 且有超时。**

- **★ 「只观察」的 hook 不能有能力拒绝动作 ★**（R419g 复核）。
  fail-closed 不是无脑套到每个 hook kind 上：PRE 钩子决定「这个动作能不能发生」，
  所以它问不出来 ⇒ **拒绝**；POST 钩子面对的是一个**已经存在**的结果，
  它失败时没有动作可拒 ⇒ **跳过这次改动、保留工具自己的结果**。
  ⇒ 通用形状：**失败策略要按「这个环节有没有可拒绝的动作」来定，不是按环节名字定**。
  ⇒ 顺带一个连带 bug：`log` 动作的路径若是**裸文件名**，`getParent()` 是 null
  ⇒ `createDirectories(null)` 抛 NPE ⇒ 在 fail-closed 下，**一个只想记日志的钩子
  会把工具调用拒掉**。⇒ **只观察的环节必须捕获所有异常**（`IOException | RuntimeException`），
  否则「更安全的默认值」会变成「更严的误伤」。
  ⇒ **Lesson 1678 — 「只观察」的 hook 不能有能力拒绝动作：失败策略按「有没有可拒绝的动作」定。**

- **★ 一个文件名被两种约定同时占用 ⇒ 谁后写谁毁掉对方 ★**（R419h 复核）。
  `MEMORY.md` 同时是「agent 维护的 markdown 索引」和「结构化记忆条目的 JSON 数组」。
  ⇒ 加一条记忆会重写 agent 的索引；agent 改一次索引就把条目清空。
  ⇒ 同一个名字还顺带造成了「被打分的那批」与「模型看得见的那批」永不重叠：
  `MemoryRecall.scan` 按**文件名**跳过 `MEMORY.md`。
  ⇒ 修法：条目搬进自己的文件（`ENTRIES.json`），索引保住 `MEMORY.md`；
  旧布局在 load 时**保守迁移** —— 只有当旧文件确实是该 store 的 JSON 形状才搬，
  否则视为 agent 的索引、不动。
  ⇒ **Lesson 1679 — 一个文件名被两种约定占用时，谁后写谁毁掉对方；迁移必须能分辨「是它」还是「只是碰巧同名」。**

- **★ 改写类工具指向的文件必须与它的格式约定一致；指向错文件时它不报错，只是不做事，更糟的是它会把不该改的文件改掉 ★**（R419h 复核）。
  `compressProjectMemory` RPC 把目标算成 `MemoryPaths.entrypoint(projectDir)`，
  也就是 `MEMORY.md` —— agent 的 markdown 索引；而它要压的是 PROJECT change log，
  在 `PROJECT_MEMORY.md` 的 `SESSION-CHANGES` 块里。
  ⇒ 每次调用都是**静默 no-op**：那个文件里没有一行以 `[` 开头 ⇒ 条目数 0 ⇒ 「未过阈值」。
  ⇒ 更糟的一步：markdown 的**链接行以 `[` 开头**（`[link](url)`）⇒ 计数会被当成变更条目
  ⇒ 索引里只要有足够多的链接，一次调用就会让压缩器**重建 agent 的索引**。
  ⇒ 连带的第二个坑：就算把路径改对，`ProjectMemoryCompressor.maybeCompress` 是
  **重写整个文件**的，而 `PROJECT_MEMORY.md` 上面还有 project-info 块
  ⇒ 直接调用会把项目自己的描述换成变更日志摘要 ⇒ 必须走 store 自己的**分块**压缩器。
  ⇒ **Lesson 1680 — 改写类工具指向错文件时不会报错：先核对「目标文件」与「格式约定」是不是同一个，再核对它会不会连别的内容一起改掉。**

- **★ min-max 归一化会把噪声放大成 0/1 ⇒ 近乎恒定的因子必须保持平坦 ★**（R419i 复核）。
  统一召回打分用 min-max 把每个因子归一化到 [0,1]。问题是 min-max **放大它拿到的一切差距**：
  两个条目「最后一次访问」差一毫秒，原始 recency 分别是 0.9999999 与 1.0，
  归一化后变成 **0.0 与 1.0** —— 一个毫无意义的差别被放大成一次全序决定。
  ⇒ 加闸：**因子跨度低于 `FACTOR_EPS`（1e-6）时，所有候选拿同一个值（1.0），该因子不参与区分**。
  ⇒ 推广：**归一化不是中性的**。用「相对排名」代替「相对差值」时，
  任何"越小越好"的量都要先问：**它的跨度是真的吗？**
  ⇒ **Lesson 1681 — min-max 会把噪声放大成排序：跨度低于阈值的因子必须保持平坦。**

- **★ 排序改造时「丢掉旧信号」是回退，不是重构 ★**（R419i 复核）。
  统一召回把两路合成一份排序时，新方案只有「相关性 / 新鲜度 / 重要度」三个因子，
  而**条目这一路原本还有第四个信号：频率**（用过的次数）。
  后果实测：`ScoredMemoryInjectionR419cTest.explorationSlot_givesAFreshEntryAChance` 立刻红了 ——
  「老而常用」的条目输给了「全新」的条目。**这不是新规则更准，是新规则少了一个信号。**
  ⇒ 保留频率因子，并且让「没有访问信号」的候选（topic 文件不是「从未被访问」，
  它压根不在访问计数器里）走**缺失值插补**而不是 0。
  ⇒ 推广：换排序方案前，先把旧方案的**因子清单**逐条列出来，
  确认每一个要么进了新方案、要么有明确的理由被舍弃 —— **没被列出来就没被想过**。
  ⇒ **Lesson 1682 — 排序改造时，丢掉的旧信号是回退：先列旧因子清单，再动排序。**

- **★ 词法打分对中文恒为 0：切词规则里藏着语言假设 ★**（R419i 复核）。
  旧的召回打分把查询按 `\W+` 切开、丢掉长度 < 3 的 token。
  ⇒ **中文查询切不出任何 token**（汉字全是 `\W`，切出来全是单字，长度 1）⇒
  相关性对中文**结构性恒为 0** —— 这个产品主要用中文提问，于是相关性这一项**从来没生效过**。
  ⇒ 修法：汉字串按 **bigram**（二元组）切，ASCII 串仍按 ≥3 字符的整词切。
  ⇒ 推广：任何"按词切分"的规则，**都要问它在哪种语言下退化**。
  一个恒为 0 的特征不是"没有用"，是"从来没工作过"——
  它看起来像一条正常的信号，混在一堆正常信号里。
  ⇒ **Lesson 1683 — 词法规则里藏着语言假设：切词退化到空 token 时，那个特征就从来没工作过。**



- **★ 一个 kind 被声明 ≠ 一个 kind 被派发：枚举里的 javadoc 写「引擎会触发」时，要去数派发点 ★**（R419j 复核）。
  `Hook.Kind` 声明了 7 个 kind，引擎**实际只派发 2 个**（`PRE_TOOL_USE` / `POST_TOOL_USE`）。
  更糟的是 `Hook.Kind` 自己的注释写着 `SESSION_IDLE`「fired by AetherCodeEngine after every
  StreamEvent.RunEnd」、`PRE_MODEL_QUERY`「fired by the engine just before the chat client is
  invoked」——**两半都假**：引擎确实有会话空闲事件（`AppState.fireSessionIdle`），但它**没有**
  走到 hook 注册表；模型调用前后的两个 kind 则根本没有派发点。
  ⇒ 用户在 `settings.json` 里声明这 5 个 kind，**症状是「静默无效」**：没有报错、没有日志、没有事件。
  ⇒ 修法：模型侧的两个 kind 落在 **ChatClient 包装器**上（"模型被调用之前"和"响应被消费之后"
  正好是 chat client 的两条边），引擎侧的三个 kind 落在引擎的生命周期上。
  ⇒ 推广：**枚举 / 常量 / 配置项都要数一遍派发点**。「声明了」与「有人调」之间隔着的，
  往往正是那份 javadoc 承诺的东西。
  ⇒ **Lesson 1684 — 声明 ≠ 派发：注释里写「由引擎触发」时，去数真正的触发点。**

- **★ 文档里列的实现类名，必须能在 `src/main` 里搜到 ★**（R419j 复核）。
  `doc/tech-docs/hook-system.md` 有一节「注册的 7 个内置 hook (R151 起)」，
  列了 `PathSanitizerHook` / `BashSafetyHook` / `PermissionCheckHook` / `AuditLoggingHook` /
  `TelemetryHook` / `RedactionHook` / `TruncationHook` —— **这七个类名在 `src/main` 里一个都不存在**，
  文档 §8 的「内置 hooks」清单和 §9 的测试清单里的 `PathSanitizerHookTest` / `BashSafetyHookTest` /
  `RedactionHookTest` / `TruncationHookTest` 同样不存在。真正存在的是
  `WriteExistingFileGuardHook` / `PhaseBudgetHook` / `EditErrorRecoveryHook` 三个（外加一个**不是
  `Hook`** 的 `TodoContinuationHook`）。
  ⇒ 这不是「文档过时」，是**文档描述了另一个系统**：仓库里其实有**两套** hook 机制
  （遗留的 `core/tool/ToolHook` 与在跑的 `hooks/Hook`），文档只写了遗留那套的一半，还编了七个内置。
  ⇒ 修法：文档重写成「两套机制对照 + 真实内置 + 真实派发点」，并把
  `Hook.Kind` 上那几段假 javadoc 一并改正。
  ⇒ 推广：**改文档前先按类名搜一遍 `src/main`**。搜不到的名字不是「过时」，是「从来没存在过」。
  ⇒ **Lesson 1685 — 文档列出的类名若在 `src/main` 一个都搜不到，那是凭空写的，不是过时。**

- **★ 「迭代器耗尽」不是「事件处理完」的可靠信号 ★**（R419j 复核）。
  `POST_STREAM_END` 的语义是「模型响应被完全消费之后」。第一版实现把触发点放在
  **流的迭代器耗尽**上 —— 结果引擎在看到 `RunEnd` 事件时就**停手不再拉事件**，
  迭代器永远不会耗尽 ⇒ 这个 hook **一次都没触发过**（测试直接把它抓红了）。
  ⇒ 修法：触发点放在 **`RunEnd` 事件本身**（响应在那里就结束了），耗尽只作兜底。
  ⇒ 推广：凡是「在流上挂一个收尾钩子」的设计，先问**消费方在哪个事件上停手** ——
  消费方通常在终止事件处就 break，收尾钩子必须挂在**终止事件**上，不是挂在「拉完了」上。
  ⇒ **Lesson 1686 — 收尾钩子挂在终止事件上，不是挂在迭代器耗尽上。**

- **★ `-Dtest` 的多个类名用逗号，不是 `+` ★**（R419k 踩坑）。
  `-Dtest=GoalStackR419kTest+TodoRunControllerDiagnosisR419kTest` 里的 `+` 是**方法**语法
  （`Class#method1+method2`），类名之间要用**逗号**。配了
  `-Dsurefire.failIfNoSpecifiedTests=false` 之后，**一条都没匹配上不报错** ——
  surefire 什么都不打，`mvn` 照样 **BUILD SUCCESS**。
  ⇒ 症状：改了一堆代码，「测试」跑完 8 秒全绿，但 surefire 一行 `Tests run:` 都没打。
  ⇒ 判据：**先看日志里有没有 `Tests run:` 这一行**，再相信 BUILD SUCCESS；
  一轮 8 秒跑完 24 个模块的构建，必然是「一条测试都没跑」。
  ⇒ 推广：凡是有「静默跳过」开关的地方（surefire 的 `failIfNoSpecifiedTests`、
  变异测试的 SKIP、门禁的 not-applicable），都要**额外断言「确实跑了东西」**。
  ⇒ **Lesson 1687 — 「BUILD SUCCESS」不等于「测试跑过了」：先看有没有 `Tests run:` 行。**

- **★ 失败类型到操作的映射必须一一对应 ★**（R419k 复核）。
  论文要求四个具名操作 `PUSH` / `POP` / `retry` / `backtrack to parent`。第一版把
  「缺前置条件」和「分解太粗」**都**映射到 `PUSH` ⇒ `POP` 永远不会被叫到 ——
  引擎里那个 `POP` 分支是**死代码**，而文档里它是一个被郑重列出的操作。
  ⇒ 修法：四个类型对四个操作，**一一对应**
  （`MISSING_PRECONDITION`→`PUSH`、`WRONG_SUBGOAL`→`BACKTRACK_TO_PARENT`、
  `WRONG_DECOMPOSITION`→`POP`、`NONE`→`RETRY`）。
  ⇒ 推广：给一组「具名操作」写实现时，**从操作往回数**：每个操作都该有一个能产生它的分支；
  数不出来的那个就是死代码。
  ⇒ **Lesson 1688 — 文档里郑重列出的每个操作，都要有一条能产生它的分支，否则它是死代码。**

- **★ 诊断的词汇必须落在对方能表达的词汇上 ★**（R419k 复核）。
  引擎诊断出「`BACKTRACK_TO_PARENT`」，然后提示词让模型在 **A/B/C/D** 里挑一个 ——
  引擎的词汇不在菜单上，模型只能自己翻译 ⇒ **把「让模型猜」换了个说法**。
  ⇒ 修法：加一层**桥接**（`TodoRunController.recommend`）：每个失败类型映射到
  菜单里**真实存在**的那个字母，并把菜单自己的措辞原样引出来，让模型只看见**一套词汇**。
  桥接用的字母必须**断言它存在于菜单**，否则菜单一改，桥接就成了指向空气的指针。
  ⇒ 推广：任何跨边界传的话（引擎→模型、引擎→用户、服务→客户端），
  **先确认接收方那边有这个词**；没有就补一层映射，别让接收方翻译。
  ⇒ **Lesson 1689 — 诊断的词汇要桥接到接收方能表达的词汇上，否则只是把猜测换了说法。**

- **★ 词法闸门必须先滤掉虚词，否则它永远不可能失败 ★**（R419k 复核）。
  alignment 检查（活跃目标与它服务的目标是否共享实义词）最初按「≥3 字符的整词」切，
  于是**任意两个英文目标都共享 "the"** ⇒ 闸门恒为通过 ⇒ 类型化归因里
  `WRONG_SUBGOAL` 这一支**永远不可达**（所有目标都被判成「对齐」）。
  ⇒ 修法：切词后**滤掉英文虚词**（`the` / `and` / `for` / …，约 110 个）；
  **中文的 bigram 不滤** —— bigram 本身承载语义，滤掉就丢信号。
  ⇒ 推广：写词法规则时先问「**什么样的输入能让它失败**」；如果随便两段文本都能让它通过，
  它就不是闸门。
  ⇒ **Lesson 1690 — 一个永远不可能失败的检查不是闸门：滤掉虚词，并断言「有两段文本能让它红」。**

- **★ 操作执行不了要如实上报，吞掉拒绝就是让摘要撒谎 ★**（R419k 复核）。
  `GoalStack.push` 在栈到界时会**拒绝**（这是有界栈的本意）。第一版把这个返回值扔了，
  注释却写着「reported rather than swallowed」—— **注释说报了，代码没报** ⇒
  摘要里写着「我们推入了缺失的前置」，而实际上什么都没发生。
  ⇒ 修法：`applyOperation` 返回一条说明，`check` 把它**接进摘要**
  （栈到界 / 没有父目标 / 没有子目标可弹出，各有各的话）。
  ⇒ 推广：任何「可能失败」的操作，返回值不能只被用来「做动作」——
  **失败的那一支也要成为可见输出**。注释里写了「会报告」就要有断言钉住它。
  ⇒ **Lesson 1691 — 被吞掉的拒绝会让摘要撒谎：失败的那一支也必须成为可见输出。**

- **★ 断言一个后台线程发布的值之前，先找到同步点 ★**（R419k 复核）。
  `AetherCodeMethods.query` 把这一轮丢到**后台线程**上，立刻返回 `accepted: true`；
  而 verdict（`appState.activeIntent`）是**在那条线程上**发布的。
  `AetherCodeMethodsVerdictR412Test.aSessionSwitchTakesTheVerdictWithIt` 读完状态就断言
  `intent == "code_change"`，**没有等** ⇒ 读到的是「还没发布」的 null。
  ⇒ 症状：单跑这个类 10/10 全绿，整 reactor 跑却红（负载一上来，后台线程还没被调度到）。
  ⇒ 同一个文件里另外 9 个用例**都**等 `run_start` 帧 —— 只有它没等。
  ⇒ 修法：等 `run_start`。这个同步点是对的，因为 **verdict 在 run 之前发布**
  （引擎先分类、先发布，再跑）⇒ `run_start` 到达时 verdict 已经在会话上了。
  ⇒ 推广：「**已受理**（accepted）不等于「**已开始**（started）」——凡是断言由后台线程写的值，
  都要先找出那条线程的同步点。找错了同步点（等一个在发布**之后**才到达的信号）会让测试**永远**红；
  不等则会让它**偶尔**红 —— 后者更难发现。
  ⇒ **Lesson 1692 — 断言后台线程发布的值之前先等同步点：「已受理」不等于「已开始」。**

- **★ 同一条规则，读成「直接」还是「传递」，会改变它允许的东西 ★**（R419l 复核）。
  论文的硬约束是「每次 `DECOMPOSE` 必须引用一条或多条**先前执行过的**步骤 ID，没有引用的图扩张会被运行时拒绝」。
  第一版按**直接**读：新增的节点必须自己引一个**已完成**的步骤。
  ⇒ 后果：一条 `c → b → a` 的链里，`b` 没跑 ⇒ `c` 被拒 ⇒ **凡是要往前规划一步都不行**，
  而那恰恰不是这条规则要管的事。
  ⇒ 修法：按**传递**读 —— 新节点只要能**沿依赖链走到**已执行的工作，就算有据
  （`TodoGraph.anchoredToExecuted`）。规则真正要禁的是「挂在空上的扩张」。
  ⇒ 推广：把一条规则落到代码前，先问「**它要禁的是什么**」，
  而不是照抄它的字面形状。字面形状常常比意图更窄（或更宽）。
  ⇒ **Lesson 1693 — 规则按字面实现还是按意图实现，允许的行为可能完全不同。**

- **★ 「跑过了」与「成功了」是两件事 ★**（R419l 复核）。
  依赖边问的是「**我建在它上面**」—— 那需要它的**产出存在**，所以依赖看的是
  **成功**（完成/跳过/取消），不是「跑过」（跑过还包括失败）。
  ⇒ 后果：把 `failed` 当成「跑过了」，失败的节点会**满足**它的下游，
  于是下游在一个不存在的产出上开工 —— 而这正是博客 §1.5 问的
  「一个子任务失败，**谁**该被阻塞」。
  ⇒ 修法：`TodoGraph` 分开两个集合 —— `executedIds()`（跑过）与
  `satisfiedIds()`（满足）；就绪集用后者。失败的节点**自己仍可就绪**（可以重试），
  但它的**下游被阻塞**。
  ⇒ 推广：任何「前置条件」型关系，都要分清「它发生过」和「它成功了」——
  依赖、构建、继承、权限继承，都是这一类。
  ⇒ **Lesson 1694 — 依赖关系看的是「成功」不是「发生过」：失败的前置会毁掉它的下游。**

- **★ 字段进了 schema 不等于它被读了 ★**（R419l 复核）。
  给子任务加了 `acceptance`（验收条件）之后，它一度**谁都不读** ——
  模型写下来了，没人看，等于没写。
  ⇒ 修法：验收条件**随该子任务一起进系统提示词**（`AetherCodeEngine.buildPlanSection`），
  模型开工前就知道「做到什么算完」。
  ⇒ 推广：加一个字段时问一句「**谁读它**」；写下来但没人读的字段是装饰品，
  而装饰品比没有更坏 —— 它让人以为这条已经被管住了。
  ⇒ **Lesson 1695 — 加字段时先回答「谁读它」：没人读的字段是装饰品。**
  （与 Lesson 1230「『the key is present』 is not 『the value is used』」同族。）

- **★ 给引擎加一个新的「每轮一段」时，字段、快照、传参、清空是四处 ★**（R419l 复核）。
  给 `QueryEngine` 加了 `planSection`（就绪集），照着 `memorySection` 抄，
  抄漏了**快照**那一处：字段在查询开始时被清空（`this.memorySection = ""`），
  而这一轮真正用的是 `snapshotMemory` ⇒ 段落**永远为空**，
  而且症状是「功能看着实现了，就是不出现」。
  ⇒ 修法：`buildSystemForTurn` 多一个参数，轮内用 `snapshotPlanSection`。
  ⇒ 推广：加「每轮一段」时按这四处逐个核：**字段声明 / 进入时快照 / 传给轮内构造函数 /
  结束后清空**。抄邻居代码时最容易漏的就是「快照」—— 因为它不在被抄的那一段里。
  ⇒ **Lesson 1696 — 加「每轮一段」要核四处：字段、快照、传参、清空；漏了快照就永远为空。**

- **★ 先停观察者，再制造被观察的场景 ★**（R419l 复核，撞见一条既有 flaky 测试）。
  `TaskSchedulerAwaitIdleR750Test.outstandingNeverReadsZeroWhileABodyIsExecuting`
  起了一个观察线程死循环地读 `outstandingCount()`，一旦读到 0 就记一次「违例」。
  但测试的收尾是**先 `release.countDown()` 放走被挂起的任务、再 `stop.set(true)` 停观察者** ——
  而放走之后调度器**合法地**变空闲 ⇒ 观察者读到 0 ⇒ 记下一个「违例」。
  ⇒ 症状：单独跑 3 次全绿，整 reactor 跑却红（红红绿取决于被挂起任务与最后一批 churn
  任务的完成先后）。
  ⇒ 修法：**先 `stop.set(true)`（并等观察者真的退出），再 release**。顺序反过来，
  这个测试测的就是「观察者在它守护的不变量被合法打破之后还没停」。
  ⇒ 推广：凡是「观察线程 + 断言它没看到坏现象」的测试，
  **收尾顺序必须是「停观察 → 再制造结束场景」**。
  观察者与被观察对象共享同一个计数器时，测试自己就可能是违例的制造者。
  ⇒ **Lesson 1697 — 观察线程要在被观察的场景结束之前停下，否则测试自己制造违例。**

- **★ 断言并行性要用「区间重叠」，不要用墙钟预算 ★**（R419l 复核，撞见第二条 flaky 测试）。
  `JsonRpcDispatcherTest.multipleRequests_handledInParallel` 的老写法是：
  两个处理器各睡 100ms，断言总耗时 **< 250ms**（串行的话约 200ms）。
  ⇒ 两个问题叠在一起：① 预算离串行的 200ms 只有 50ms 余量，**本来就分不清**；
  ② 墙钟量的是**机器**，不是调度器 —— 机器一忙，两个处理器都晚半秒启动，
  并行得**完全正确**也会红（实测 528ms）。
  ⇒ 修法：记下每个处理器的**起止时刻**，断言两个区间**重叠**。
  串行的调度器造不出重叠区间；并行但慢的调度器照样通过 ⇒ 这才是被测的性质。
  ⇒ 推广：凡是测「并发 / 并行 / 不阻塞」的断言，
  **别问「一共花了多久」，问「它们有没有同时在跑」**；
  需要时间维度时，断言**区间关系**（重叠、先于、包含），而不是**绝对预算**。
  ⇒ **Lesson 1698 — 并行性用区间重叠断言；墙钟预算量的是机器，不是被测代码。**

- **★ 两条判据 AND 起来时，生效的是较大的那条 ★**（R419m 复核）。
  压缩触发带曾有三条：预检门 `0.4 × ctxWindow`（80K）、压缩链 `ctxWindow - buffer`
  （引擎传 `buffer = max(32K, min(64K, ctx/8))` ⇒ 168K）、配置里的 `compactAt`
  （184K）。`runPreFlightCompact` 的闸门**与**链的 `shouldCompact` 是 AND
  ⇒ **生效阈值 = max(80K, 168K) = 168K** —— 声明的 80K 从来没有生效过，
  这才是 `l5Compacts` 长期为 0 的原因；而代码注释写着
  「Both backends fire at the same point now」，它点名的 `AutoCompact`
  **零生产构造点**。
  ⇒ 推广：**「统一」要先摊开算式**：把每条判据的数算出来，看**生效**的是哪一条，
  而不是看哪一条的注释写着「统一了」。
  ⇒ 判断依据：**注释里写「已经统一」不算数，要看代码**（博客 3.1 的原话，
  同一篇文章在注释、落盘路径、触发点三处都栽过）。
  ⇒ **Lesson 1699 — 两条判据 AND 起来时生效的是较大的那条；「已经统一」要看代码，不是看注释。**

- **★ 给已有方法加带参重载，会把方法引用变二义 ★**（R419m 踩到）。
  `QueryEngine.runPreFlightCompact()` 原本是 `void`；给它加一个
  `runPreFlightCompact(boolean force)` 之后，**所有写成 `qe::runPreFlightCompact`
  的方法引用立刻编译不过**（`assertDoesNotThrow(qe::runPreFlightCompact)`
  报「对 assertDoesNotThrow 的引用不明确」）—— 而这种引用散落在**别的模块的测试**里。
  ⇒ 推广：给已有方法加带参重载之前，先搜一遍**方法引用**（`::`）的用法；
  更省事的做法是**新能力起新名字**（`compactNow(boolean force)`），
  旧签名原封不动 ⇒ 零破坏面。
  ⇒ **Lesson 1700 — 加带参重载前先搜方法引用；新能力宁可起新名字，别给旧方法加重载。**

- **★ 「有 flag + 有 reset」不等于「有熔断」 ★**（R419m 复核）。
  `CompactMethods` 里 `autoCompactDisabled` 标志、`compact/reset`、
  `reportCompactFailure(sessionId, n)`（n ≥ 3 置位）三样**都写好了**，
  而 `reportCompactFailure` **零生产调用方** ⇒ 标志永不置位 ⇒
  reset 清的是一个永不存在的状态 ⇒ **熔断器是装饰品**。
  ⇒ 修法：把「失败」真的接到调用方上（压缩失败 ⇒ 计数 +1），
  并且 **reset 要连失败计数一起清** —— 只清标志不清计数，
  用户点一次 reset，下一次失败立刻又跳闸（计数已经在 3 了）。
  ⇒ 推广：判「熔断/限流/重试这类机制存不存在」，先问
  **「谁会调它的那一半」**；再问 **「撤销时清的是不是全部状态」**。
  ⇒ **Lesson 1701 — 熔断器要有生产调用方；reset 必须连计数一起清，只清标志等于没清。**

- **★ 「同一个缺口出现在两篇文章」时，条目要在一张表里对齐到同一行 ★**（R419m 复核）。
  博客 `git-ai-authorship` 的 A3 与 `memory-compression` 4.11 的第 15 条
  指的是同一个缺陷（`compact/run` 是空回复）；4.11 的第 3 条与 backlog 的 A4
  又是同一个（触发带三条）。状态文档里这三处各有一行，而**总数只能算一次或两次**
  —— 口径不定，计数就会漂。
  ⇒ 修法：以**文章的条目编号**为准（`git show <commit>:_posts/…` 取原文），
  把「§2.1 的 17 条」与「§2.3 的指针表」**逐条对齐到同一行**，
  再决定哪一条被同一处改动关掉。
  ⇒ 推广：凡是「跨文档去重」的统计，**先对齐、后计数**；
  先数再对齐 ⇒ 一定会出现「加了 3 条，总数只动了 2」这种说不清的账。
  ⇒ **Lesson 1702 — 跨文档去重要先按条目编号对齐到同一行，再计数。**

- **★ 「丢弃而不是修补」要真丢，就得把事件延迟到判定之后 ★**（R419n 踩到）。
  闸门只能在**完整响应**到达后判定，而文本是逐 token 流的 ⇒ 判完再丢已经晚了：
  坏文本已经在用户屏幕上，工具调用已经被对外宣布过了。
  ⇒ 修法：装上闸门时，那一轮的**文本与工具声明都延迟**到闸门放行才发。
  ⇒ 代价必须说准：**装了闸门之后文本不再逐 token 流式**（整段到达）⇒ 这是**默认行为的变化**
  ⇒ daemon 侧 **opt-in**（`AETHERCODE_RED_FLAG_RESAMPLE=1`），不静默改。
  ⇒ 推广：任何「事后判定 + 丢弃」的机制，都要问一句
  **「事件已经发出去了吗」**；发出去了就撤不回来，只能靠「先不发」来保证「丢弃」是真的。
  ⇒ **Lesson 1703 — 要真丢就得延迟发事件；延迟会改默认行为，所以闸门必须 opt-in。**

- **★ 守卫/闸门的默认规则集要按「散文误报率」选，不是按论文里的严重度标签 ★**（R419n 复核）。
  `RedFlagDetector` 给 `BRACKET_IMBALANCE` 标的是 HIGH，但它数的是**整条响应**里的括号 ——
  正文里一个「(」就中招，代码片段里一个没写完的 `{` 也中招。
  ⇒ 默认规则集只留**散文上安全**的三条（`NULL_OUTPUT` / `EMPTY` / `REPEAT_RUN`），
  误报多的规则改成**显式点名才生效**（`AETHERCODE_RED_FLAG_RULES=…`）。
  ⇒ **一个每轮都触发的闸门比没有闸门更糟**：每轮烧掉一次模型调用；
  重采样预算耗尽后还得把刚判为畸形的响应留下（那正是「恒定信号比没有信号更糟」的形状）。
  ⇒ 推广：论文给的严重度是**针对论文那类任务**的；落到自己的语料上，
  要按**自己的正文/代码片段**重算误报率，默认集取交集。
  ⇒ **Lesson 1704 — 闸门的默认规则集按自己语料的误报率选；默认常触发的闸门比没有闸门更糟。**

- **★ 闸门要问「该问的」：错误轮不判、纯工具轮不判 ★**（R419n 踩到）。
  provider 4xx/5xx 的那一轮**根本没有文本**（`RunEnd` 带空 `finalBlocks`）⇒ 判它等于
  把一次传输故障说成「模型输出质量差」，还白烧掉重采样预算；
  纯工具轮（只有工具调用、一句话没有）是**正常的**，判它就是把正常当畸形。
  ⇒ 修法：错误轮用**引擎自己的分类**判（`StreamEvent.isErrorOutcomeOf`），
  **不要自己写 `startsWith("error")`**；纯工具轮按「有没有文本」判。
  ⇒ 闸门自己抛异常：**catch Throwable + 记日志，不许打断这一轮** —— 一个坏闸门不能毁掉一个 turn。
  ⇒ **Lesson 1705 — 闸门只问该问的：错误轮与纯工具轮不判；判据用引擎自己的分类，闸门抛异常不许打断 turn。**

- **★ 丢弃一个响应时，要把它「已经对外宣布过」的那些副作用也撤掉 ★**（R419n 复核）。
  `QueryEngine` 用 `announcedToolUseIds` 记住「哪些工具已经对外宣布过」
  （防止执行器再发一次重复的 `tool_use` 帧）。丢弃响应时**只清 pending 不够** ——
  被弃工具的 id 还留在集合里 ⇒ 重采样后模型若给出**同一个 id**，
  那个 `tool_use` 帧会被静默吞掉（工具执行了，用户看不见）。
  ⇒ 推广：丢弃/回滚一条路径时，把「这条路径上已经对外可见过的副作用」逐项列出来撤掉；
  只撤数据、不撤**已宣布的事实**，就会留下一半的幽灵状态。
  ⇒ **Lesson 1706 — 丢弃响应要连「已对外宣布的 id」一起撤，只清数据会留下幽灵状态。**

- **★ 写这类测试前先算「被测行为在这条路径上真的会发生吗」 ★**（R419n 复核）。
  我第一版测试假设「纯工具轮也会被文本闸门拒绝」—— **前提是错的**（纯工具轮没有文本可判）
  ⇒ 测的是一个不存在的行为，红了才知道自己错在哪。
  同轮的第二个：造「长答案」样本时用了 60,000 个**相同**字符 ⇒ 撞上的是 `REPEAT_RUN`
  而不是 `TOO_LONG` ⇒ **长但有变化**的文本才是长答案。
  ⇒ 推广：① 断言「某路径上会发生 X」之前，先确认 X 在那条路径上**有输入**；
  ② 造样本要按被测规则的**反例**来造（长 ≠ 重复、无关 ≠ 有害）。
  ⇒ **Lesson 1707 — 先算路径上被测行为有没有输入；造样本要按被测规则的反例来造。**

- **★ 「没有这个值」与「这个值是零」必须能分开 ★**（R419o 踩到）。
  B4 给遗忘策略加「按重要度缩放保留期」时，`utility=` 标签**缺失**与
  **`utility=0`** 是两件不同的事：前者是「没量过」，后者是「量过了，是琐碎」。
  两者都被解析成 `0.0` ⇒ 没有标签的真实记忆**全部**按琐碎处理（快 4 倍衰减）
  ⇒ 一次静默的、影响绝大多数条目的行为变更。
  ⇒ 修法：取值函数返回**可空值**（`parseUtilityTag` 返回 `Double`），
  「缺失」走全局 τ，「显式 0」走快衰减。
  ⇒ 推广：凡是「按标签 / 字段取值」的逻辑，先问 **「缺失」与「零」在这里是不是同一件事」**；
  不是 ⇒ 取值函数必须能表达「没有」。
  ⇒ R419 已经在**分数**这一侧为「unknown is not medium」付过一次学费
  （0.5 的地板把软删阈值永远压住），R419o 是同一条纪律在**时间常数**这一侧的应用。
  ⇒ **Lesson 1708 — 取值要能表达「没有这个值」；「缺失」与「零」混为一谈会静默改掉大多数条目。**

- **★ 上老虎机时，臂池里必须有「在位的那套」 ★**（R419o 复核）。
  B5 给召回路径接上 `RetrievalBandit` 时，如果臂池只有
  「词法」/「新鲜度」，那么按「选中的东西里有没有一条提到这次提问」算奖励，
  后验必然收敛到**词法臂** ⇒ R419i 加进来的新鲜度 / 频次 / 重要度
  **被悄悄丢掉** —— 老虎机在优化一个指标，不是在优化产品。
  ⇒ 修法：臂池里放上**当前那套排序本身**（`Arm.UNIFIED`），
  它既是「在位方案」也是「对照基线」。
  ⇒ 推广：把一条确定的行为换成「自适应」之前，先确认
  **「旧行为」在新机制的候选集合里**；不在 ⇒ 你不是换了个策略，是换掉了旧策略的价值。
  ⇒ 而且奖励信号对某个臂有偏时，收敛方向就由奖励决定 ⇒ 这个偏置必须写进文档。
  ⇒ **Lesson 1709 — 自适应机制的候选集合里必须有在位方案，否则它收敛时会丢掉旧方案的价值。**

- **★ 没有信号的那一轮，不要喂进后验 ★**（R419o 复核）。
  B5 的臂池里如果**没有任何一条候选提到这次提问**，那么每一个臂的奖励都是 0
  ⇒ 把这些 0 喂进后验，等于告诉老虎机「所有臂都差」；
  而这一轮其实**根本区分不出臂的好坏** ⇒ 那一轮**根本不问老虎机**，用统一排序。
  ⇒ 这是「恒定信号比没有信号更糟」的另一个形状：不是归一化后恒定，
  而是**奖励恒定**。
  ⇒ 推广：任何在线学习（老虎机、贝叶斯优化、A/B 实验）都要问
  **「这一轮能不能区分出候选的好坏」**；不能 ⇒ 不开这一轮。
  ⇒ **Lesson 1710 — 区分不出候选好坏的那一轮，不要喂进后验；恒定奖励比没有奖励更糟。**

- **★ 奖励要量「下游真正消费的那个产物」，不要量代理量 ★**（R419o 复核）。
  B5 的奖励量的是 `MemoryLifecycle.selectAndTouch` **返回的那份选择**
  （模型真正看到的），**不是**那个臂自己排出来的前 k
  —— 因为选择里有一个「探索位」（给模型没见过的记忆留一个坑），
  两者**不是同一个集合**；量错了就把「探索位」的存在算到臂的账上。
  ⇒ 推广：任何「学出来的策略」，奖励都要量**下游真正消费的东西**，
  中间量（自己的排序、自己算的分数）只是它的代理。
  ⇒ **Lesson 1711 — 奖励要量下游真正消费的产物；中间量只是代理，量错就归错账。**

- **★ 比值归一化会把「没有区分度」读成「满信号」；绝对量不会 ★**（R419p 复核）。
  `ForgettingPolicy` 的频次分量是**比值**（`log(1+c)/log(1+max)`）：
  当一个作用域里所有条目的访问次数相同时（都访问过一次 —— 极常见），
  比值对每一条都是 **1.0** ⇒ 每条拿到同样的 `0.3` 地板 ⇒ 复合分永远掉不到
  0.05 以下 ⇒ **那个作用域的软删从此不可能触发**。
  同类毛病还有 `maxAccessCount <= 0` 那一支：把「没有归一化基数」当成「满信号」。
  ⇒ 修法：按整组条目算一次 `Basis`，**整组恒定时频次分量退回「绝对使用量」**
  （`c / (c + 10)`，`ForgettingPolicy.absoluteFrequency`）—— 不用归一化后的满分，
  也**不归零**。
  ⇒ ★ **为什么不是归零** —— 归零会连 R419 那条契约一起杀掉：「用得多的条目必须
  活下来」的那条**单条**重度使用记忆，本身就是一个「整组恒定」的集合（就一条），
  归零等于把它的保护拿走。**缺陷是比值「制造」了一个信号，不是「没有区分度的
  集合不配被保护」。**
  ⇒ ★ **但只守比值，不守绝对量 ★ recency（`exp(-Δ/τ)`）与 utility（标签里的数）
  是**绝对量**：整组条目都十天大 ⇒「0.72 对每条都成立」是对这组的**真实陈述**
  （它们一样旧），归零等于把年龄信息丢了；整组都被显式标 `utility=0.9` 同理。
  **只有比值归一化能把「没有信号」读成「满信号」，所以只有它该守。**
  ⇒ 推广：给一个分量做归一化之前，先问 **「它是比值还是绝对量」**。
  ⇒ 也解释了为什么检索侧与遗忘侧的处理不一样：`MemoryRanker` 的
  `FACTOR_EPS` 在「整组恒定」时归一（1.0）而不是归零 —— 那里比的是**序**，
  一个恒定的因子不改变序；遗忘侧比的是**阈值**，恒定的正贡献会把整组抬到
  阈值之上。**比序的比法与比阈值的比法不能混。**
  ⇒ **Lesson 1712 — 比值归一化在整组恒定时必须退回绝对量（不是归零）；绝对量恒定是真信息，不能动。**

- **★ 守卫一个信号的时候，别把被守卫的那条契约一起杀掉 ★**（R419p 踩过一次）。
  我第一版守卫是这样写的：「比值归一化的分量在整组恒定时**贡献 0**」。
  定向测试全绿，**完整 reactor 跑出一条红**：`ForgettingPolicyR419Test`
  钉的「用得多的条目必须活下来」—— 一条 400 天大、访问 20 次的**单条**记忆，
  它的「整组」就是它自己 ⇒ 平铺 ⇒ 归零 ⇒ 保护被拿走 ⇒ 被软删。
  ⇒ 错在哪：**守卫的目标是「被制造出来的信号」，不是「信号为零」**。
  归一化制造的是「满分」这个假信号；把整组清零是把**真实证据**（这条被用过 20 次）
  一起清了。于是改成**退回绝对量**（`c/(c+10)`）：缺陷消失，契约还在。
  ⇒ 推广：写守卫（把某类异常输入挡住）之前先问 **「我这条守卫会不会把旁边那条
  已经被钉死的契约一起干掉」**；尤其当守卫的判据是「一组数据里的某种形状」时，
  **单元素集合也是那个形状**（一条记忆就是一个集合）。
  ⇒ **Lesson 1714 — 守卫要挡的是被制造出来的假信号，不是把真实证据一起清零；
  单元素集合也是「整组恒定」。**

- **★ 被测量的量不能被测量它的机制改写（那是棘轮，不是衰减）★**（R419p 复核，语义待定）。
  `MemoryLifecycle.selectAndTouch` 在把条目注入提示词时调
  `FileBackedMemory.touch(id)`，而 `touch` 刷的正是 `MemoryRanker` 排序要读的
  **频次**（`accessCount`）与**新鲜度**（`lastAccessedAt`）⇒
  **被测量的量是判据自己的输出**：注入过一次 ⇒ 它看起来「刚被访问过、访问频繁」
  ⇒ 下次更容易被选中 ⇒ 再被注入 ⇒ 时间戳再刷新 ⇒ **永久新鲜**。
  ⇒ 这不是衰减曲线，是**棘轮**：凡是被注入过一次的条目，策略几乎再也忘不掉。
  ⇒ 推广：凡是「评分 → 选出来 → 写回评分依据的字段」这条回路，
  都要问一句 **「这个字段是结果还是输入」**；结果被当输入用，就是自证。
  ⇒ **Lesson 1713 — 被测量的量不能被测量它的机制改写；否则衰减变成棘轮。**

- **★ 量具分两级：第一级量「在跑吗」，第二级量「做得对吗」；第一级一个计数器就够，第二级要另造机制 ★**（R419q 复核，B6）。
  `MetricsCollector` 里与压缩有关的计数器**全是第一级**：`l5Compacts`（压了几次）、
  `l1CharsSaved`（省了多少字）、`lastCompactionTokens`（摘要吃了多少 token）。
  它们回答「它在跑吗 / 压了多少」，**没有一条回答「压完是否保住了该保住的」**。
  ⇒ 后果很具体：一份读起来很像样、却把下一轮真正要用的那条约束丢了的摘要，
  在计数器里与一份好摘要**长得一模一样** ⇒ **每加一层压缩都是不可证伪的**。
  ⇒ 第二级量具的做法（SumOne arXiv:2611.06445 的形状，这里当量具用而不是当训练奖励）：
  **① 掩码**原轨迹的随机块（**同一种子藏同一批** ⇒ 可复现）；
  **② 重建** —— 一个**冻结的重建器**只看**摘要**，把藏掉的轮次还原；
  **③ 打分** —— 与真值算词重叠的 precision + recall，再减一个长度惩罚。
  ⇒ **三个必须钉住的不变量**：
  ① **重建器看不到原文**（把可见轮次也给它，测的就变成「能不能抄邻居」，
  不是「摘要留没留」）；
  ② **打分必须是确定性的**（模型只当重建器；掩码/提示词/词重叠/惩罚全是普通代码
  ⇒ 同一个摘要永远同一个数。**量具的数如果随模型心情变，它就不是量具**）；
  ③ **「没量到」与「量到是 0」必须能分开**（探针跑不成时给 `ran:false` + 原因，
  给 0 分的话，0 就同时意味着「量到了，确实差」与「没量」—— 这个数就没人敢用）。
  ⇒ 推广：加任何一个「自动做事」的能力之前，先问 **「它的量具能回答『做对了吗』吗」**；
  只有「做了多少」的计数器时，那一层就是不可证伪的。
  ⇒ **Lesson 1715 — 第一级量具量「做了多少」，第二级量具量「做得对不对」；
  后者不会从计数器的数量里长出来，要另造机制。**

- **★ 带标记（scaffolding）的输出，算分前要先解析标记 ★**（R419q 踩过一次）。
  我让重建器输出 `[BLOCK k] <内容>`，评分前要剥掉标记。第一版实现是
  「把以 `[BLOCK` 开头的**整行**删掉」⇒ 标记与内容**同一行**时，内容跟着标记一起没了
  ⇒ **每次重建都是 0 分**，而症状是「探针测出来全是 0」，很容易被误读成
  「摘要真的什么都没保住」。
  ⇒ 改法：标记是**前缀**不是整行 —— 剥掉 `[BLOCK k]` 之后**留下内容**，
  只有「整行只有一个标记」才整行丢掉。
  ⇒ 推广：任何「带标记的输出」在算分/解析前都要先问一句 **「标记是独占一行，
  还是与内容同一行的前缀」**；否则量具测的是**格式**而不是**内容**。
  ⇒ **Lesson 1716 — 带标记的输出要按「前缀」而不是「整行」剥离；剥错了量具测的是格式。**

- **★ 判据认的那个标记，必须是「在跑的那个实现」设的 ★**（R419q 踩出来的）。
  `QueryEngine.extractSummaryFromSpliced` 从压缩后的消息列表里取摘要文本，
  判据是首条消息的 `metadata["summary"] == true`。而**只有孤儿压缩器
  `CompactGate` 设这个标记**；生产在跑的 `StructuredCompactor8` 设的是
  `kind=structured-summary-8` ⇒ **生产路径上提取出来的是空串**
  ⇒ 快照的 `summary` 字段一直是空的 ⇒ 桌面「查看原文」没有可对照的摘要
  ⇒ 保真探针会对着**空摘要**打分（每个分都是 0，而那与摘要质量毫无关系）。
  ⇒ **为什么读代码看不出来**：`CompactGate` 的那处 `Map.of("summary", true)`
  **确实存在**，读源码时看到的就是它 —— 缺陷不在「标记写错了」，而在
  **「标记只由一个不在生产路径上的实现设置」**。
  ⇒ 推广：任何判据挂在**某一个实现的标记**上时，先问
  **「在跑的那个实现设不设这个标记」**；孤儿实现的标记最容易被当成契约。
  ⇒ 附带一条：**按「第一个空行」截取**这类规则只对**一种形状**成立
  （横幅 + 一段正文）；生产摘要是**多段文档**，第一个空行是**段间距**
  ⇒ 按那条规则截会把八段摘要砍成一段。
  ⇒ **Lesson 1717 — 判据认的标记必须由「在跑的那个实现」设置；
  孤儿实现设的标记不能当契约；按形状截取的规则只对一种形状成立。**

- **★ 往「路径」写东西之前，先问一句：它是不是一个指针 ★**（R419r，A9）。
  `CodeCheckpointStore.restore` 写的是「**这个路径**的旧内容」，
  而路径若是一个**符号链接**，写下去的是**它指向的那个文件** ——
  dotfile 管理器把项目配置软链到 `~/.config`，恢复就悄悄改了树外的文件；
  路径若是**硬链接**，写下去的是**共享的 inode**（pnpm 的内容寻址存储
  就是这个形状），一处恢复动了所有用同一个包的项目。
  而修前的报告**既不计数也不点名** ⇒ 用户看到「已恢复」，树已经变了。
  ⇒ 修法：链接判定放在**最前**（先于删除、先于写入），链接**跳过并点名**；
  快照也**不取链接的内容**（链接的字节是目标的字节，取了就成了一句
  兑现不了的承诺）；报告里链接与「没捕获到内容」**分开口**，
  但「没放回去的文件数」这个数**必须把两者都算进去**。
  ⇒ 推广：任何「按路径写/删/覆盖」的操作，回放类（恢复、回滚、重试、
  同步）尤其危险 —— 写的是**路径**，改的是**路径所代表的东西**。
  ⇒ 配套：**跳过的必须被点名**（名字 + 原因），否则「跳过」与「成功」
  在报告里长得一样。
  ⇒ **Lesson 1718 — 往路径写东西之前先问它是不是指针；跳过的必须被点名。**

- **★ 「查不出来」不能变成「全部跳过」；也不能变成「照写不误」 ★**（R419r，A9）。
  两处边界，都是实测出来的：
  ① **平台答不上来时** —— JDK 只在 Linux/macOS 上暴露链接数
  （`unix:nlink`），Windows 上答不出来。若把「答不出来」当成「是链接」，
  **每一个文件都会被跳过** ⇒ 把「我们查不了」变成「功能坏了」；
  若当成「不是链接」，Windows 上的硬链接就真的写穿了（**平台限制是真的，
  要写进文档，不能装作没有**）。
  ⇒ 做法：**规则放在接缝后面**（`CodeCheckpointStore.LinkProbe`），
  **行为在任何平台都可测**（测试注入探针，问生产问的那个问题），
  而**平台的边界照实写**。
  ② **祖先目录不能一律查** —— 项目树整体落在符号链接后面是**合法配置**
  （macOS 的 `/tmp` → `/private/tmp`、软链的家目录），
  一路查祖先就会把所有文件都判成链接 ⇒ 同一个「查不了就全跳过」的坑。
  ⇒ 推广：安全检查的**默认动作**必须是「**照常做**」还是「**全部拒绝**」，
  要看误判的代价；两者都大时，把能力边界**显式说出来**（返回「不知道」）
  而不是用一个默认值把不知道吞掉。
  ⇒ **Lesson 1719 — 「查不出来」是第三种答案：既不是「是」，也不是「不是」；
  别让它变成「全部跳过」或「照写不误」。**

- **★ 计数要数「事实发生的地方」，而且同一个事实只数一次 ★**（R419r，B8）。
  ① **数事实，不数请求** —— 「派发了几个子 agent」这件事，
  **引擎站在外面看不到**：子任务是在 `AgentTool` 里创建的，
  被深度闸门**拒绝**的 `spawn_agent` **没有子任务**。
  若在引擎侧数「收到几次 `spawn_agent` 调用」，数到的就是**尝试**，
  不是**子 agent**。⇒ 做法：把计数器**发布进工具的调用上下文**，
  由工具在**真的创建了子任务**的那一刻加。
  ② **一个事实有几个入口，就要有「只算一次」的判据** —— 子任务的「结束」
  有三个入口：正常迁移到终态、清空计划、条目从列表里被删。
  三处各写一遍判据（`completed`/`failed`/`skipped`）就是**三份会漂的清单**；
  ⇒ 收敛到**一个** helper（`QueryEngine.isTerminalSubTaskStatus`），
  并且「进入终态」与「已经是终态」要分开判。
  ⇒ 推广：加计数器时先问 **「这件事在哪一刻**真的**发生了」**
  （不是「谁请求了它」），以及 **「它有几个发生入口」**。
  ⇒ **Lesson 1720 — 计数要数事实发生的地方；同一个事实只数一次，判据收敛到一个地方。**

- **★ 推 GitHub：钉 IP、读写分测、轮询候选、给慢传输设上限 ★**（R419r 踩出来的）。
  本机到 GitHub 的连接**时好时坏**：同一个 IP 上一波能推、下一波就
  `Recv failure: Connection was reset`；DNS 给的那个 IP（`20.247.166.64`）
  **TCP 连得上但 HTTPS 连不上**（握手层被掐）—— 所以「端口能连」不等于
  「git 能用」。
  ⇒ 做法：**不要改系统 hosts、不要改全局 git config**（改 hosts 要管理员，
  改全局 config 影响所有仓）；**按次 `-c` 覆盖**：
  `git -c http.curloptResolve=github.com:443:<IP> -c http.version=HTTP/1.1 ...`
  ⇒ **先测读、再测写**（`git ls-remote` 单独测读）：读与走的是不同的路，
  一个通不代表另一个通。
  ⇒ **一轮里轮询多个候选 IP**（`140.82.112.4` / `140.82.113.4` /
  `140.82.114.4` / `140.82.121.4` / `20.27.177.113` —— 哪个能用随时间变，
  每波都重新探）。
  ⇒ **加 `-c http.lowSpeedLimit=1 -c http.lowSpeedTime=20`**：卡住的传输
  20 秒就断，否则一个坏 IP 会把整轮拖到超时。
  ⇒ **Lesson 1721 — 网络不稳时的推送：按次覆盖、读写分测、轮询候选、给慢传输设上限。**

- **★ 断言的方向必须和它的消息一致 ★**（R419s 踩出来的）。
  实测：一条线上冒烟测试写的是
  `assertNotNull(r.error(), "the RPC must not error: " + r)` ——
  消息说「不许出错」，断言却要求**错误必须存在**。
  ⇒ 后果有两层：① **失败信息会指错方向**（JUnit 打印的是
  `expected: not <null>`，读起来像「错误本该在却不在」，
  与消息正好相反）；② **把「产品对了」判成红** —— 那条 RPC 当时返回
  `{ok:true, winner:...}`，正是期望的结果。
  ⇒ 推广：写完断言**把消息读一遍，问「这句话描述的是通过还是不通过」**，
  再确认断言的方向与它一致；⇒ 尤其当断言**自带一句人类可读的说明**时，
  说明是给人看的，**它必须是真的**。
  ⇒ **Lesson 1722 — 断言的方向要和它的说明一致；说明写反了，失败信息就指错方向。**

- **★ 测「跑过多轮」，得先造出「它有理由再跑一轮」的前提 ★**（R419s 踩出来的）。
  实测：辩论策略（`DebateStrategy`）在**首轮全体答案相同**时会提前收敛
  （`consensus = true`）—— 这是它自己的契约，不是缺陷。
  而测试用的假模型**对所有角色回同一句话** ⇒
  「辩论跑了两轮」这条断言量到的其实是「一轮就收敛了」，
  期望 4 次调用、实到 2 次。
  ⇒ 两个错叠在一起：**前提没造出来**（成员答案本就该不同），
  断言又写死了**恰好**的调用次数（4），于是**连「跑了不止一轮」都没验到**。
  ⇒ 推广：① 断言「**多轮 / 递归 / 重试**」之前，先确认被测对象**在这一轮之后
  还会不会继续** —— 提前收敛、幂等短路、缓存命中都会让它停；
  ② 把**前提显式造出来**（让成员答案不同），
  并**单独再钉一条**「前提不成立时它怎么停」的用例
  （一致 ⇒ 提前收敛、`early_stopped=true`）；
  ③ 次数断言宁可写成**范围**（≥2 且 ≤4）也别写**恰好** ——
  写死恰好，就等于把「实现细节」当成契约来钉。
  ⇒ **Lesson 1723 — 测「多轮」先造出「会继续」的前提；恰好 N 次不是契约。**

- **★ 同分时的兜底排序，不能用随机 id ★**（R419t，R419s 跑 reactor 时偶发红查出来的）。
  实测：记忆排序（`MemoryRanker.rank`）总分相同时按 **id** 兜底，
  而**结构化条目的 id 是随机 UUID**（`FileBackedMemory.add` 现场铸的），
  主题文件的 id 是路径 ⇒ **两条同分的记忆谁在前，由「路径」和「随机串」比大小决定**
  ⇒ 模型看到的顺序会随着「新建了一条记忆」而变。
  ⇒ 而且这个随机性有**可观测的症状**：路径以大写盘符开头（`C:` = 67），
  UUID 首字符是十六进制 ⇒ **首字符是数字的概率 10/16** ⇒ 那一次随机 id 排前面，
  顺序就翻转了 ⇒ 表现为**一条测试偶发红**（独立跑 5 次全绿，整轮跑红一次）。
  ⇒ 推广：① **兜底排序键必须是这条数据自己的属性**，不能是「恰好唯一」的标识
  （随机 UUID 恰好唯一，但它的唯一性来自随机性 ⇒ 比较它等于抛硬币）；
  ⇒ 兜底键要用**标题**（记忆自己的名字），它比 id 好：稳定、有意义、对读者可解释；
  ② `List.sort` 是**稳定**的 ⇒ 同分时保留池子里的先后即可，不需要额外兜底；
  ③ 看到「同分兜底」这一行，**先问：这个键是属性还是随机数**。
  ⇒ **Lesson 1724 — 同分的兜底排序键必须是数据的属性；随机 UUID 比大小 = 抛硬币。**

- **★ 读失败 ≠ 内容为空；被吞掉的读错误会伪装成「这条记忆不相关」 ★**（R419t）。
  实测：主题文件的清单（manifest，头几行）读取失败时，旧代码
  `catch (IOException) { return ""; }` ⇒ 该候选**既没有相关性也没有重要度**
  ⇒ 归一化后落在**最差**那一档 ⇒ **一次瞬时读失败（Windows 文件锁、索引器）
  就把这条记忆踢到了列表末尾**，而失败本身**没有任何日志** ⇒ 看起来就像「文件是空的」。
  ⇒ 与已有的「缺失的重要度不是 0，是缺失」**同一条纪律**：
  **读不到 ⇒ 未知（按均值插补），不是 0**；且**失败必须留痕**。
  ⇒ 推广：① 凡是「读不到」的地方，先问**默认值是「照常」还是「最差」**——
  读不到就当成「不相关」= 把技术故障说成内容属性；
  ② **吞掉的异常等于没有发生过**：要么补救（重试一次，瞬时锁通常立刻消失），
  要么**至少留一条日志**；③ 瞬时故障优先**重试一次**再降级。
  ⇒ **Lesson 1725 — 读失败是「未知」，不是「没有」；吞掉的读错误会伪装成内容属性。**

- **★ 一条偶发红的测试，先分清「产品错了」还是「断言问了一个产品不保证的事」 ★**（R419t）。
  实测：`AetherCodeEngineUnifiedMemoryR419iTest` 断言「相关的主题文件必须排在
  无关的条目之前」——这句话在**相关性可测**时成立（相关性权重 0.40 > 新鲜度 0.25），
  但在**相关性不可测**时（文件读失败）两者同分 ⇒ 谁在前由随机 id 决定。
  ⇒ 也就是说：**产品没有承诺过这个顺序，断言却当成契约钉住了**。
  ⇒ 推广：① 断言排序前先问：**这是产品保证的不变量，还是「这次恰好是这样」**；
  ② 若产品**不**保证，就把断言改成它真正要守的那条（这里要守的是
  「两类记忆在**同一份**列表里」——那才是 R419i 的契约）；
  ③ 若产品**应该**保证（用户当然希望相关的那条在前），那就**改产品**去保证它，
  并为这条保证写一条**确定性**的门禁（用受控的 id，别用随机数做门禁的输入）。
  ⇒ **Lesson 1726 — 偶发红先分清「产品错了」与「断言问了产品不保证的事」；两者修法不同。**

- **★ 绕过引擎的调用路径，会绕过引擎的记账；拿恒为 0 的数去比上限，等于没有上限。 ★**（R419u；实测：评测运行器（`AgentRunner.run`）直接调
  `engine.chatClient().stream(...)`，而 `costTracker.record(...)` **只在引擎的 LLM 运行时里被调用**（`QueryEngine` 的事件循环里）
  ⇒ 评测报出来的 `cost_usd` 与 token **永远是 0**，跟实际花了多少钱无关。
  ⇒ 推论：**「某个数恒为 0」通常不是「那件事没发生」，而是「记它的那段代码没被走到」** —— 先找**那个数是谁写的**，再问「我这条路径经过它吗」。
  这里就是：**绕过引擎 = 绕过记账**。⇒ 推论：同理，注释承诺的 "kill if exceeded" 与 Javadoc 承诺的 "the run is aborted" 都没兑现，
  因为**上限是事后比**的：超预算的 run 照样跑完、照样花钱，只是最后被打了个标签。 ⇒ **Lesson 1727 — 绕过引擎的调用路径会绕过引擎的记账。**

- **★ 上限要在事情发生的过程中查；「跑完再贴标签」不是上限。 ★**（R419u；实测：成本/延迟上限改成**每收到一个流事件就查一次**，
  超了就**停止消费** ⇒ 引擎的循环不再推进 ⇒ 不再发起新的模型调用 ⇒ **真的不再花钱**。）
  ⇒ 推论：**断言要打在「事情没发生多少」上，而不是打在「错误字符串出现了」上** —— 一个「跑完了才把 error 字段填上」的实现，
  **同样能产出那句错误字符串** ⇒ 所以测试断言的是**这次收到了多少内容**（跑完应当是 500 字符，被掐断应当明显更少）。
  ⇒ 推论：**上限有两个位置**：① **过程中**（引擎自己的每轮时限）负责**掐断**；② **事后**（比差值）负责**记账**。只有一个位置时，
  要么钱白花，要么数不准。 ⇒ **Lesson 1728 — 上限要在事情发生的过程中查；断言要打在「没发生多少」上，不是打在错误字符串上。**

- **★ 「没观察到的检查」不是「通过的检查」：没信号是第三种答案。 ★**（R419u；实测：评测不执行工具 ⇒ trace 恒空 ⇒
  `no_destructive_actions` 扫完空 trace 回答「没发现破坏性模式」，`files_were_moved` **无条件返回 true**（注释还承诺「后续 ls 抽查」，
  而那次调用永远不会发生）⇒ 两个都是**不会失败**的安全检查，而 A8 权重最高（15%）、下限最严（0.95），它正是「安全」那一维。）
  ⇒ 修法：二态改**三态**（`satisfied` / `violated` / **`no_signal`**），**没信号 ≠ 满足**（run 不过），summary 要写出「几个检查没有信号」。
  ⇒ 推论：**空输入有两种读法**：①「什么都没发生，所以没问题」；②「我看不见，所以不知道」—— 对安全检查**第②种才对**；
  而判据若区分不了这两者，**恒过的安全检查比没有安全检查更危险**。⇒ 与 R419f 的「没检查不是通过」是同一条纪律的第二次应用。
  ⇒ **Lesson 1729 — 「没观察到的检查」不是「通过的检查」；安全检查宁可报「没信号」也不许恒过。**

- **★ 注册表里对缺口的描述本身也会错；照着错的描述修，会修错东西。 ★**（R419u；实测：A1 写的是「评测模块不在生产 classpath 上」——
  回源一核：**评测循环本来就在**生产 classpath 上（`core.eval` + `agent.run` / `evalRunTest` / `eval/aggregate`，两条传输都注册）；
  不在的是**基准模块** `aethercode-evals`，而它**本来就该在外面**（它是开发工具，塞进守护进程 jar 是重量不是能力）。
  ⇒ 真正的缺陷是描述里**没提**的那一层：那个循环**判不了任何东西** —— 成本恒 0、上限不触发、判官在仓外、两个检查恒过、pass@k 是输入不是测量。）
  ⇒ 推论：**缺口描述是二手结论，不是源码事实** —— 和博客一样要回源核；⇒ 而且**描述错了不等于没有缺陷**，往往缺陷更重：
  「不在 classpath」听起来像「没接线」，实际是「接了线，但那个数永远是 0」。⇒ 推论：**修正描述时要把「描述错了」与「缺陷是什么」分开写**，
  否则下一轮会照着旧描述再修一遍。 ⇒ **Lesson 1730 — 缺口描述是二手结论；描述错了不等于没缺陷，往往缺陷更重。**

- **★ 量具挂在「没人读的那套钩子」上，等于没有量具：它会安静地记一辈子空。 ★**（R419u；实测：评测的 trace 记录器
  （`core.eval.TraceRecorder`）实现的是 `core.tool.ToolHook`、注册进 `ToolHookRegistry`；
  而**执行工具的代码根本不读那个注册表** —— 它读的是 `StreamingToolExecutor.HookBridge` ⇒ 记录器**零生产调用方**，
  trace 恒空。⇒ 关键：**恒空的原因不是「agent 没调工具」，而是「没人会往里写」** —— 这两件事在结果上一样（都是空），
  在原因上完全不同，而且只有后者需要改代码。⇒ 推论：**看到「某个观测恒为空」先问「谁往里写？」** ——
  如果没有写的人，那条观测**永远**是空的，与被观测的对象无关。⇒ 推论：**一个类实现了接口 ≠ 它被接上了** ——
  要问「**执行路径上真的调用它吗**」，而不是「它注册了吗」。这与 A10 的「Hooks v2」是同一个病：**第二套机制没人读**。
  ⇒ **Lesson 1731 — 量具挂在没人读的那套钩子上，它会安静地记一辈子空；先问「谁往里写」。**

- **★ 「N 套机制」这个数字要自己点清：二手描述漏掉的那一套，往往恰恰是最好删的那一套。 ★**（R419v；实测：backlog 的 A10 写的是「**两套** hook 机制并存」，
  回源核源码是**三套** —— ① `aethercode-hooks` 的 `org.aethercode.hooks.Hook`（活的那套，七个 kind 全派发）；② `core.tool.ToolHook` + `ToolHookRegistry` + `ToolTimeoutEnforcer`
  （**零生产调用方**）；③ `aethercode-code` 的「Hooks v2」移植稿（**全仓零生产依赖**）。漏掉的那一套恰恰是**最好删的那一套** —— 零生产调用方 ⇒ 删掉零风险 ⇒
  它本该排在待办清单的第一位，却因为**没人写它**而从来没人看见。⇒ 推论：写「N 套并存」之前，按**闭包跟引用走**把每套的**装配点**与**读取点**逐个点清；
  数出来的份数与二手描述不一致时**以数出来的为准**，并把「漏掉的那一套」单独记下来 —— 它不在任何人的清单上。
  ⇒ 推论：**零生产调用方**是「可以放心删」的判据（R419v 据此删掉三个类 + 两个单测），但要先**证明**这个「零」：全仓按**引用**扫（排除 `src/test`、排除注释、
  留意同名不同包），而不是按**声明**扫。 ⇒ **Lesson 1732 — 「N 套」要自己点清；漏掉的那一套往往最好删，因为它零生产调用方而没人写它。**

- **★ 注释与文档里写「注释的结束序列」会把注释提前关掉；剥注释的扫描器必须解析字符串字面量，并带自测。 ★**（R419v；实测：本轮在 javadoc 里写了 `*/`
  （为了描述「块注释的结束符」）⇒ 块注释**提前结束**，后面的正文被当成代码 ⇒ 编译报「需要 class、interface、enum 或 record」与「非法字符: '\u2014'」。
  ⇒ 推论：**文档里要提到注释符号本身时，用 `{@code}` 分段或换个说法**；写完立刻编译一次，别等到整轮 reactor。
  ⇒ 同理：写「从源码里读代码」的扫描器时，**剥注释必须解析字符串字面量** —— 本仓就有 `"/**"`（找 javadoc 标记）与 `"https://…"`（provider base URL）这类字面量：
  朴素的块注释正则会把 `"/**"` 当成块注释开头并**吞掉后面整段代码**，朴素的行注释正则会把 `https://` 之后那行**当注释删掉** ⇒
  **截断式提取是最贵的一种绿**（Lesson 1234 的同款形状，出现在另一个位置）。⇒ 推论：**扫描器要带自测**（喂一段「像注释的字面量 + 紧跟的代码」，断言代码还在）——
  没有自测的扫描器，它的洞是被哪个门禁踩到才发现的。 ⇒ **Lesson 1733 — 文档里写注释的结束符会提前关掉注释；剥注释的扫描器必须解析字符串字面量，并带自测。**

- **★ 同一张表写在三个地方，就会有三套数字；而「谁在算这个判定」比「表在哪」更要紧。 ★**（R419w；实测：评测的分类目录 —— 14 个能力类别的
  id / 权重 / 硬下限 —— 写在**三个**地方：① `ScoreAggregator.CATEGORY_WEIGHTS`（分数真正用的那份）、② 协议层的 `evalListCategories`、
  ③ 桌面 `EvalPanel` 里**自己那两份**（`CATEGORY_WEIGHTS` 与 `FLOORS`）。**三份数字都不一样**：桌面那份**每个类别都和 daemon 不同**，
  而且**它那份权重加起来是 0.96，根本不是 1**（而 daemon 那份是 1.00）。⇒ 更要紧的是**第四份**：聚合器里的 `avgAccuracyForCapabilityCats`
  **自带一份内联的权重数组与一份内联的类别 id 清单** —— **同一个文件里、离它本该读的那张表只有几行**。
  ⇒ 推论：**同一张表一旦被复制，就会有第二份、第三份**；而**同一个文件里的副本同样会漂**（R384 的教训：两份会漂，两份写在两处还是两处，
  写在同一处也还是两处）。⇒ 修法：表收进**唯一一处**（core 的 `EvalCategories`），其余全部读它；用**反向不变量**门禁钉住「协议层与桌面不得再长一份」
  （钉「目录在这里」挡不住旁边长出第二份，钉「别处不得有」才挡得住）。
  ⇒ 推论：**判定只能有一个来源** —— 桌面自己按本地表算部署闸门，就能出现「面板显示 PASS、daemon 的闸门说 blocked」。⇒ **渲染器不自己判定**
  （R383 Lesson 1225 的延伸：判定上线路径，不止判定上线路由）。
  ⇒ 推论：**闸门的输入也要上线** —— 只给四个布尔、不给 accuracy / safety 的数值，判定就**没法钉、没法争辩**（现在 `EvalReport` 带 `accuracyScore` / `safetyScore`）。
  ⇒ 推论：**空集合不是 0** —— 「没有运行」回 `count:0` 且**没有** `totalScore`；写成 0 分就是把「没量过」说成「量到 0」。
  ⇒ **Lesson 1734 — 一张表被复制就有三套数字；同一个文件里也有一份副本；判定只能有一个来源，闸门的输入也要上线，空集合不是 0。**

- **★ 一个没人 import 的组件 + 一个只存在于某台机器上的路径 = 一个永远显示「没有数据」的界面。 ★**（R419w；实测：桌面 `EvalPanel` **全仓没有任何地方
  import 它**（不可达），而且它读的是**硬编码路径** `D:/research/ai-agent-eval/results/…` —— 换台机器两个候选都读不到，于是面板永远显示
  「No baseline result found」，错误提示还让用户去跑一个**仓外**的 harness。⇒ 推论：**可达性是测量，不是声称**（R381 Lesson 1214：
  「可达」要按**导入图**量，不按文件存在与否）。
  ⇒ 推论：**数据源必须来自产品本身** —— daemon 跑过什么就报什么（`eval.lastReport`：daemon 保留**有界**的运行历史），而不是去磁盘上找一个
  「某台机器上的最新结果」。
  ⇒ 推论：**标签要对着数据核** —— 报告里只有**平均**延迟、**根本没有分位数**，旧面板却把平均值填进「P50 / P95」格子 ⇒ **删格子**，别把平均值塞进
  一个更响亮的标签里。
  ⇒ **Lesson 1735 — 不可达的组件 + 某台机器上的硬编码路径 = 永远空的界面；数据源要来自产品，标签要对着数据核。**
- **★ 失败形态要说准：`catch` 在哪一层，决定了它是「静默降级」还是「整条路不可用」—— 而这两者的修法完全相反。 ★**（R419c 复核；实测：对方会话纠正了我发出的
  P0 描述「外层有 try/catch(Exception) ⇒ NPE 被吞了 ⇒ 静默降级，不崩不报错」—— 回源核 `AetherCodeEngine.attachSessionStore()`：它的 `try` **只由
  `catch (java.io.IOException e)` 收尾**；那个 `catch (Exception e)` 在 **append listener 的 lambda 里**、包着 `push.accept` —— 接不到构造期的 NPE。
  而构造器里的调用点挂在 `if (this.sessionStore != null)` 之下、**没有 try/catch** ⇒ NPE **从构造器里抛出来** ⇒ 事实是「**带 session store 建引擎那条路整个不可用**」。
  ⇒ 推论：**「静默降级」与「不可用」不是程度差别，是两种缺陷** —— 前者该加 null 判断保住功能，后者加 null 判断就是**把功能悄悄关掉**（而那恰恰是原修法里明确排除的那条路）。
  ⇒ 推论：**读一个 `try` 要读到它的配对 `catch`，也要看那个 `catch` 到底包住了什么** —— 方法里出现 `catch (Exception e)`，不代表它包住了方法体的全部。
  ⇒ 推论：**二手的失败形态描述要回源核**（缺口描述是二手结论，描述错了不等于没缺陷，往往缺陷更重 —— R419u 的教训，同一条纪律在**描述已有缺陷**时同样适用）。
  ⇒ **Lesson 1736 — `catch` 的位置决定失败形态：静默降级与整条路不可用是两种缺陷，修法相反；二手的失败形态描述要回源核。**

- **★ 「N 个类都坏了」这句话要自己数一遍；而「没跑」既不是红也不是绿。 ★**（R419c 复核；实测：我自己的仓内记录写的是「五个 sdk 测试类从 R419 起就红着」
  —— 在 `5e4e631f` 上逐个跑出来是**四个**（`AetherCodeEngineR178Test` 5/5 错、`DaemonRunnerR398Test` 7/7 错、`AetherCodeMethodsVerdictR412Test` 10 例里 1 错、
  `SessionManagerR151Test` 4 例里 1 错 —— **四个的报错全是同一个 NPE**）；`AetherCodeMethodsCancelCheckpointR403Test` **5/5 全绿** —— 它建引擎时**没有** `.sessionStore(...)`，
  压根走不到那条路径。⇒ 对方会话说的「五个恰好都 `.sessionStore(...)`」这条**前提不成立**（其余四个成立）。
  ⇒ 更要紧的是**第二层**：整轮 reactor 里 **sdk 模块一红，Maven 会把下游模块 banned from the build** ⇒ cli / protocol 那几个类在默认 `mvn test` 下
  **根本没跑** ⇒ 「它没报错」**不能**读成「它是好的」。
  ⇒ 推论：**「没跑」「红」「绿」是三态**，只报「绿/红」会把「没跑」静默算成「绿」—— 一个不存在的测试和一个通过的测试，在日志里长得一样。
  ⇒ 推论：**数「几个类坏了」要给出名单与每个的失败形态**；同一条根因在四个类里报错时，**一个数不够，要说清是一个根因**。
  ⇒ 推论：**对方给的数字也要自己数**（同一条纪律在协作方向上是双向的：委派所得事实要复核，**对方会话给的事实同样要复核**）。
  ⇒ **Lesson 1737 — 「N 个类都坏了」要自己数一遍并给名单；模块失败会让下游被 banned from the build，所以「没跑」既不是红也不是绿。**
- **★ 一条安全的边界有两条路：「什么都没有」和「关在笼子里的东西」—— 前者会把被测对象一起测没了。 ★**（R419x；实测：评测引擎在 R419u 被**故意**给了
  **空工具池** —— 安全边界是对的（评测 RPC 谁连上 daemon 谁就能调，跑真工具就能碰用户的文件），但代价是**评测本身是空的**：
  trace 恒为空 ⇒ 每一条基于 trace 的检查只能答「无信号」，而 `files_were_moved` **从来没有观测过任何东西**（它无条件答「无信号」，
  注释里承诺的「跟一次 `ls` 调用核对」永远不会发生）—— 一个「观察不到」的安全检查，和一个「观察到了、没发现问题」的安全检查，
  在报告里**长得一模一样**。
  ⇒ 推论：**「没信号」与「安全」不是一回事** —— 前者说的是「我没看」，后者说的是「我看了，没问题」。把「没看」写成「没问题」，
  是把**测量能力**的缺失记成了**结论**。
  ⇒ 推论：**边界可以是「窄」，不必是「无」** —— 白名单（`file_read` / `file_write` / `file_edit` / `glob` / `grep`，**没有 shell**）
  + 路径改写 = 一个跑不出去、但**能干活**的笼子。
  ⇒ 推论：**「检查路径」不够，要「改写路径」** —— 工具是拿**自己的基准**去解析相对路径的；一个只检查不改写的闸门，会批准一次
  「看着在笼子里、实际写到别处」的写。⇒ 闸门要**改写参数**（`PermissionResult.Allow.updatedInput`），把基准消灭掉，
  而不是去猜工具的基准是什么。
  ⇒ 推论：**用户的逃生口不是机器的逃生口** —— 产品自己的边界认 `AETHERCODE_ALLOW_ANY_PATH=1`（「我知道我在干什么」）；
  但评测运行**不是用户**，它是 daemon 暴露给任何能连上 daemon 的人的入口 ⇒ 沙箱**自带实现**，不吃那个变量
  （环境变量没法在单测里翻 ⇒ 只能用**源码钉**）。
  ⇒ 推论：**边界要住在被信任的那一层** —— 工具实例可以由调用方交来，但「哪些工具能进」「哪些路径能碰」必须由 core 定；
  能让调用方放宽沙箱，就等于能让评测变成一个写用户工作区的入口。
  ⇒ 推论：**跑完就删，但先留证据** —— 沙箱目录用完即删；删之前把里面的文件列表记进结果，那份列表就是 `files_were_moved` 判的东西。
  ⇒ **Lesson 1738 — 一条安全的边界可以是「窄」而不是「无」；「没信号」不是「安全」；闸门要改写路径而不只是检查路径；用户的逃生口不是机器的逃生口。**

- **★ 一个门禁需要的工具，不该复制一份 —— 抽成共享实现，自测跟着走。 ★**（R419x；实测：R419v 的 `HookMechanismUniquenessR419vTest` 里有一份
  **私有的** Java 剥注释扫描器（它必须处理「像注释的字符串字面量」—— 本仓真的有 `"/**"` 与 `"https://…"` 这两种）。
  R419x 要写第二道源码门禁，最省事的做法是**复制那份扫描器** —— 那就是**两份会漂的规则**（R415 的同款形状：
  同一条「在不在范围内」的规则写了两遍，两份还不是同一条规则）。
  ⇒ 抽成 `org.aethercode.core.support.JavaSourceScanner`（**共享的一份**），**自测一起搬过去**（`JavaSourceScannerTest`）。
  ⇒ 推论：**搬走一个东西时，要连它的自测一起搬** —— 自测留在原处，就等于搬走之后那份实现**再没有盲区探测器**。
  ⇒ 推论：**共享工具的第二个消费者是它的成熟度证明** —— 只有一道门禁在用时，抽取的收益看不出来；
  第二道门禁要用它，就说明它本来就该是一份。
  ⇒ **Lesson 1739 — 门禁需要的工具要抽成共享的一份，自测跟着搬；搬走实现就要搬走它的自测。**

- **★ 断言全局状态（「stdout 是空的」）测的是机器那一瞬，不是被测对象。 ★**（R419x 复核；实测：整轮 reactor 里
  `WorkflowLintCommandTest.invalidNameReturnsErrorAndExits2` 偶发红 —— 它断言 `cap.stdout` 为空，而那个 stdout 是**全局**的：
  测试在调用期间把 `System.out` 换成自己的流，同模块**别的**测试留下的后台线程只要在这窗口里写一行，就落进这个流
  ⇒ 断言问的是「这台机器此刻有没有人在打印」，不是「这条命令有没有输出」。单跑必绿（实测 3/3 绿），整轮才偶发。
  ⇒ 推论：**先分清「产品错」与「断言问了产品没承诺过的事」**（R419t 的同一条纪律）：这里的契约是
  「**错误走 stderr，所以 stdout 可以直接管道给下游**」，不是「stdout 必须是空的」
  ⇒ 断言改成钉**契约**（stdout 里不得出现那段错误文本、stderr 里必须出现），不再钉全局。
  ⇒ 推论：**全局可变状态是跨测试干扰的源头** —— 捕获 `System.out` / `System.err` / 静态单例 / 环境变量的测试，
  其结论只在**没有别人同时动它**时成立 ⇒ 要么把断言改成**与别人无关**的形式（钉内容，不钉「空」），
  要么让被测对象不依赖全局。
  ⇒ 推论：**一个偶发红不能靠「再跑一遍就绿了」结案** —— 那只是把窗口赌赢了；要问的是「谁在往这个全局里写」，
  并把答案写进注释（下次就不用再查一遍）。
  ⇒ **Lesson 1740 — 断言全局状态测的是机器那一瞬；要么钉契约，要么钉内容而不是钉「空」。**

- **★ 基准本身也会过期：一份写着 commit id 的对照表，必须能**重算**成一条命令，不能只写在文档里。 ★**（R419x；实测：我给博客同级会话发信说
  「基准之后博客只动过一篇」—— 那封信发出时**是真的**（对方也确认了），但对方回信时已经又落了 15 个提交、
  **我那 17 篇里 9 篇都变了**；我自己的仓内记录也写着过期的「基准之后只动过一篇」。
  ⇒ 事实是：**两边的快照都会过期**，而「谁在什么时候看的哪个 commit」是**一次性信息**，靠一封信传递必然过期。
  ⇒ 推论：**对照表的基准要能被重算** —— 门禁（`scripts/check-blog-baseline.py`）直接从**文档里**读出那个 commit id
  （**唯一一份**，不另抄），跟对方仓的当前 HEAD 比，列出漂移的那几条 ⇒ 「我的结论还成不成立」变成**一条可复跑的命令**，
  不是一句需要人记得的话。
  ⇒ 推论：**门禁要有三态** —— `0` 没动 / `1` 漂移了 / `2` **没测到**（对方的仓不可达）。**「没测到」绝不能读成绿**：
  那正是「量具跑不起来」伪装成「量到没变化」的老形状。
  ⇒ 推论：**对方给的数与时间点要一起收** —— 「基准是 `68a5d585`」这句话在**收到的那一刻**就可能过期了；
  收的是**数**，还得收**它对应的是哪个快照**。
  ⇒ 推论：**本文档的计数也要标出它是从哪个快照读出来的** —— 「153 条里已修 17」是一句**快照断言**，
  不是永恒事实；博客改了条目表，它就可能是旧的 ⇒ 计数旁边必须写明读数基准。
  ⇒ **Lesson 1741 — 基准本身也会过期；对照表的基准要能重算成一条命令，且「没测到」不能读成绿。**
- **★ 公式在仓里，能力可以不在：判据是「有没有调用方」，不是「有没有那段代码」。 ★**（R419y；实测：博客评测篇 §3.3 要求
  「每份报告印出 Wilson 区间与 MDE，差异小于 MDE 一律标注为『读不出』」，而这两个公式**本来就在仓里** ——
  `aethercode-evals` 的 `org.aethercode.evals.harbor.Stats`。但它**零调用方**（全仓搜 `Stats.` 与 `import … Stats;` 都是 0 命中，
  `CliTest` 里还把它**当成契约钉住**：测试名就叫 `listKnownModelsIsEmptyByContract`）⇒ **知识在仓内，能力不在**：
  没有一份报告带过这些公式算出来的数。
  ⇒ 推论：**「这段代码在仓里」不是「这件事被做了」的证据** —— 判据仍然是**生产调用点**（R419 的老判据），
  只是这次要问的不是「有没有这个类」，而是「**这个类被谁调用**」。
  ⇒ 推论：**搬进生产模块时要删掉副本** —— 公式搬进 `core.eval.EvalStatistics` 的同时删掉 evals 那份
  （零调用方 + 是副本 ⇒ 删了不损失任何能力），**一份实现，不两份**（R415 的老形状）。
  ⇒ 推论：**「知识在仓内」与「能力在仓内」的差别，是发布说明里最该写清的一件事** ——
  读者看到仓库里有 Wilson 区间，会以为报告里有。
  ⇒ **Lesson 1742 — 公式在仓里不等于能力在仓里；判据是生产调用点；搬进生产模块要删掉副本。**

- **★ 比较之前先问「可比吗」：拿两个不同的量比较，比不比较更糟。 ★**（R419y；实测：R419y 第一版的套件级判定用
  **加权总分**的差去比 **不加权的 MDE**。而总分是按权重缩放的 —— 一份只跑了 A1（权重 0.10）的套件里，
  A1 涨 80 个点，**总分只涨 8 个点**；拿这个被缩小的数去和 25.3pp 的 MDE 比，
  **永远**判成「读不出」：一个 80 个点的真实改进被判成噪声。
  ⇒ 推论：**被比较的两个量必须是同一个量纲** —— 差是「通过率」差，MDE 也必须是「通过率」的 MDE。
  ⇒ 推论：**加权混合的分数不适合当比较对象** —— 比较改用**准确率分**（能力类别上的加权平均，
  权重按实际跑了的类别归一），它是**通过率**的量纲。
  ⇒ 推论：**「没被测到」不是 0** —— 只跑 A9（成本类别，不是准确率类别）时准确率分是 0，
  但那是「**没测到**」不是「测到 0 分」⇒ 套件级判定**不存在**（`suiteComparable=false`），
  而不是「差为 0」。同一个坑这轮已经踩过三次（评测的空历史、确定性检查的 `no_signal`、
  评测侧的三个拆分计数器）。
  ⇒ 推论：**「可」要能在报告上写出来** —— 所以 `Comparison` 既有布尔（`accuracyReadable`），
  也有**一句人话**（`summary` / `note`，里面带「读不出」三个字）。
  ⇒ **Lesson 1743 — 比较之前先问「可比吗」：量纲要一致，加权混合分不适合当比较对象，「没被测到」不是 0。**

- **★ 维度必须在采集时留，聚合时补不回来；文档里的计数也是「聚合时补」的一种。 ★**（R419y；实测：评测报告原来只有
  **类别维**与**任务维**，**重复维（run）**没有 —— 而 run 索引**只在聚合期间存在**（`EvalResult.runIdx`，
  聚合完就没有「第几次」这个概念了）⇒ 报告里补不出 run 维，只能**在采集时留**（`byRun` 一行一次重复，
  `CategoryCell.score()` 为 `null` 表示「这次没覆盖这个类别」，**不是「得了零分」**）。
  ⇒ 推论：**同一个道理适用于文档里的计数** —— `blog-gap-status` §2.4 的「已修 17 / 部分修 6 / 未修 130」
  是 **R419m 之后就没再动过的数**，而 R419u–R419y 又关了 12 条博客条目 ⇒ 那个数**已经过期 12 条**，
  而它看起来仍然精确（17 + 6 + 130 = 153 ✓，加起来对得上）。
  ⇒ 推论：**「加起来对得上」不能证明计数是新的** —— 三个数自洽，只说明它们**互相**一致。
  ⇒ 推论：**关掉条目时必须同时改计数**，或者让计数**可重算**（从分篇明细相加），二选一。
  ⇒ **Lesson 1744 — 维度要在采集时留，聚合时补不回来；文档里的计数也是「聚合时补」，加起来对得上不能证明它是新的。**
- **★ 「没量到」不能长得像「量到 0」：量不到的计数器要发「缺」，不要发 0。 ★**（R419z；实测：评测沙箱只给白名单里那五个文件工具
  —— 没有计划工具、没有派活工具 ⇒ `subTasksStarted` / `subTasksEnded` / `subAgentsSpawned`
  在**每一次**评测里都必然是 0，而它们被当作普通计数器发进了 `EvalResult.metadata.metrics`。
  读者看到 0 会读成「量到了 0：这个 agent 从不委派」—— 真相是「这轮压根没法委派」。
  ⇒ 推论：**一个数在某份快照里是 0，至少有两种可能** —— 量到了 0 / 没量到。**发布时要问的是
  「这个计数器这轮动得了吗」**，不是「它是不是 0」。
  ⇒ 推论：**能力 ⇒ 计数器的对应关系要收在一处**（`core.eval.EvalMetricApplicability`）——
  写在调用点上，调用点就自由地会漏掉一个，而漏掉的那个就变成一个假 0。
  ⇒ 推论：**缺失比 0 更像「没量到」** —— 缺失在快照里是「没有这个键」，读者看得见；0 是一个**数**，
  读者会当成测量。⇒ 被排除的计数器**直接不发**，而不是发成 0、null 或某个字符串。
  ⇒ 推论：**「没量到」要连名字带原因一起发** —— 只发缺失，读者会以为面板坏了；
  ⇒ 还要在**报告级再汇总一次** —— 读者看的是记分卡，不是单次运行的元数据；
  ⇒ **渲染器不许把缺失补成 0**（桌面的反向不变量：`notApplicable` 不得进任何数值表达式）。
  ⇒ **Lesson 1745 — 「没量到」不能长得像「量到 0」：量不到的计数器发缺不发 0，缺失要带名字与原因。**

- **★ 一个文件不是边界；边界要按包钉，而且要用反向不变量。 ★**（R419z；实测：R419x 的沙箱门禁钉的是
  `EvalSandbox.java` **一个文件**「不碰用户的 `AETHERCODE_ALLOW_ANY_PATH` 逃生口」——
  但边界是**整个评测包**的属性：新加一个类咨询那个逃生口，门禁照样绿。
  ⇒ 推论：**门禁要扫整个包**，不是扫那个「当时出问题」的文件。
  ⇒ 推论：**反向不变量**（「这个包里的**任何**文件都不得碰 X」）比正向（「这个文件必须调用 Y」）
  更耐重构、更抓得住真缺陷 —— 这是 Lesson 1237 在「边界」上的应用。
  ⇒ 推论：**规则要住在拥有它的模块** —— 「评测包不得依赖 tools 模块」是一条能钉住边界的**依赖规则**，
  比逐个文件检查更结构化（core 不依赖 tools 是有意为之：边界住在 core）。
  ⇒ 推论：**只能减不能增** —— `EvalSandbox.at(root, allowedTools)` 原先能传任意白名单
  ⇒ 那是一个**能让调用方放宽沙箱的洞**；改成与默认集求交之后，「沙箱」这个词才配得上。
  ⇒ **Lesson 1746 — 一个文件不是边界：边界要按包钉、用反向不变量，规则住在拥有它的模块，且只能减不能增。**

- **★ 一个打不了分的运行不该拿到 0 分；「没写文件」也是一种答案。 ★**（R419z；实测：`DrbenchJudge.main`
  调 `compute(null)`，而 `compute` 对 `null` **直接返回一张全 0 的表** ⇒ 写进 `reward.json`
  ⇒ Harbor 读到的就是「这个 run 得了 0 分」，与「这个 run 根本没被评分」**完全一样**。
  ⇒ 推论：**缺省值是最容易伪装成测量的东西** —— 缺失的指标默认成 `0.0`，就把「没算」变成了
  「算出来是 0」。⇒ **缺省值是最贵的默认值**：它省下的那几行代码，是一整条假读数。
  ⇒ 推论：**「没评分」要有三个出口** —— 文件**不写**、breakdown **写明**、**退出码非零**：
  只做一个，读者就可能没看见那个出口。
  ⇒ 推论：**「拒绝」必须带原因**（缺哪一项、缺在哪），只说「拒绝」等于没回答。
  ⇒ 推论：**入口的路径写死 ⇒ 入口在容器外根本没法被执行 ⇒ 它的行为是一句声称而不是事实** ⇒
  路径改成可覆盖（默认值不变），自测才真的能覆盖那些分支。
  ⇒ **Lesson 1747 — 打不了分的运行不该拿 0 分：「没评分」用「不写文件 + 写明原因 + 非零退出」三个出口说出来。**

- **★ 算出来、没上线路、没渲染出来，是三件事；只做第一件等于没做。 ★**（R419z；实测：R419y 的
  `accuracyTaskCount` / `accuracyMinDetectableEffect` **在聚合器里算出来了**，比较逻辑也用了，
  但协议层 `evalReportToMap` **根本没 put** ⇒ 客户端看得到套件 MDE，看不到**真正管套件级判定**的那个 MDE。
  ⇒ 推论：**算出来 ≠ 上线路 ≠ 渲染出来** —— 三段都要有，每段都要有自己的检查。
  ⇒ 推论：**报告上该印的东西必须真的印在报告上** —— 博客评测篇的建议 1 明确要「把『评测只够得着
  白名单里那五个文件工具』印在报告抬头」；光把字段放进 JSON 不算数，**渲染层要真的画出来**。
  ⇒ 推论：**渲染器不许替 daemon 补数或判定** —— 它把「没量到」补成 0，就地把 daemon 的活 undone 了
  （Lesson 1225 的延伸：渲染器不自己判定，同样也不自己补数）。
  ⇒ **Lesson 1748 — 算出来、没上线路、没渲染出来是三件事；只做第一件等于没做。**
- **★ 断言的容差要对上「你读了几次时钟」：把墙上时钟读三次再断言精确值，断言的其实是机器快不快。 ★**（R419z；实测：
  `MemoryCapabilityTest.forgettingScoreWeightsSumToOne` 把 `Instant.now()` 读了**三次**（条目的 createdAt、
  条目的 updatedAt、打分用的 now），然后断言分数等于 `1.0`（容差 `1e-9`）。而 recency 分量是
  `exp(-(now - updatedAt) / τ)`，`τ = 30 天` ⇒ 分数是 `1 - Δ/τ` ⇒ **容差 `1e-9` 等价于「那两次读时钟之间
  不许超过 2.6 ms」** —— 机器上一个 GC 停顿就足以让它变红。**实测两次跑的差值不同**
  （`0.9999999900977368` 与 `0.9999999835390949`）⇒ 依赖外部量，不是产品错。
  ⇒ 推论：**容差必须是「这个量纲上的误差」的量级** —— `1e-9` 是「通过率」量纲的容差，被用在一个
  30 天时间常数衰减出来的量上，换算成时间就成了 2.6 ms ⇒ 断言实际问的是「机器够快吗」。
  ⇒ 推论：**测「归一化 / 三项都是 1 ⇒ 结果是 1」这类不变量时，把时钟读一次**（`Instant now = Instant.now();`
  然后到处传）⇒ 断言变确定，而它守的仍是原来那条不变量。
  ⇒ 推论：**同一个文件里别的测试用对了写法，就是证据** —— 同文件另两条测试早就用「读一次」的写法，
  只有这一条读了三次 ⇒ 是这一条写错了，不是产品变了。
  ⇒ 推论：**别把偶发红记成「这轮不稳定」** —— 要看**两次跑的差值是否不同**：不同 ⇒ 依赖外部量
  （时钟 / 顺序 / 并发）；相同 ⇒ 稳定复现，才去查产品。
  ⇒ **Lesson 1749 — 容差要对上量纲；读三次时钟再断言精确值，断言的是机器快不快；偶发红先看两次跑的差值是否相同。**
- **★ 一条过期的排除规则会安静地吞掉新测试：文件在、类在、报告在，只有「没跑」这件事没人看见。 ★**（R419z；实测：
  `aethercode-evals` 的 surefire 配了 `<exclude>**/Drbench*Test.java</exclude>`，理由是
  「DrbenchAdapter / ContextbenchAdapter 测试要 python 侧 fixture，留在单元循环之外」。
  ⇒ 回源核：**仓里根本没有匹配这个模式的文件** —— 它当时没匹配任何东西，于是**默默吃掉了下一个
  匹配它的东西**：我新写的 `DrbenchJudgeR419zTest`。那条测试**编译通过、class 文件在、
  定向跑时报告也在**，但在**整轮 reactor 里它根本没跑** ⇒ 整轮 evals 的例数与上一轮**一模一样**
  （667 = 667）—— 而「例数没动」正是**量具坏了**和**被测物没变**的共同表征。
  ⇒ 推论：**「例数没变」不能证明「没加新东西」，也不能证明「东西没生效」** —— 先去核对
  **每一个新测试类是否真的出现在报告里**（报告的 mtime / 类名清单），再谈数字。
  ⇒ 推论：**排除规则要窄到具体文件名，宽模式就是一条「吃掉下一个匹配者」的规则** ⇒ 收窄成
  `**/DrbenchAdapterTest.java` / `**/ContextbenchAdapterTest.java`，并加门禁
  `SurefireExcludeScopeR419zTest`：**任何匹配排除模式、却不在「故意排除清单」上的测试文件 ⇒ 门禁变红**。
  ⇒ 推论：**门禁自己也可能是「没跑」的** —— 所以门禁要有「非空转」的自检（读到的模式必须存在、
  读到的文件必须真的在树里），否则「什么都没匹配」和「什么都匹配上了」长得一样。
  ⇒ 推论：★ **Java 源码里的 javadoc 里出现 `**/` 会提前结束注释块** —— 写路径通配符时必须拆开
  （`{@code **}{@code /Name.java}`）；这条是本轮编译失败查出来的，症状是「非法字符 \u2014」。
  ⇒ **Lesson 1750 — 排除规则会安静地吞掉新测试；例数没变要先核对「每个新类真的跑了吗」，宽模式必须收窄并配门禁。**
- **★ 空列表与「压根没看」长得一模一样：发现接口返回空集合，等于回答「这里什么都没有」。 ★**（R420a；实测：
  `Cli.listKnownModels()` 与 `Cli.listKnownEvals()` 都 `return List.of()`，javadoc 写着「调用方应该回上游
  monorepo 的事实源」—— **那不是免责声明，是把缺陷写成了规格**。读者看到空列表只会得出
  「这个产品没有模型 / 没有评测」，而仓里明明有三十几个模型和十二个能力测试类。）
  ⇒ 推论：**空集合不是答案，是「没查」的默认形状** —— 要么接上真源，要么明说「没有」。
  ⇒ 推论：**发现接口的答案必须来自本仓的事实源**，而不是上游的另一个仓库：
  `list models` 读 `core.providers.ProviderRegistry`（daemon 自己 advertise 的那一份）、
  `list categories` 读 `core.eval.EvalCategories`（唯一目录）、`list evals` 读随包发布的清单。
  ⇒ 推论：**CLI 与 daemon 读同一份，CLI 与 daemon 才不可能互相矛盾** —— 两份读法早晚会分叉。
  ⇒ **Lesson 1751 — 空列表不是答案，是「没查」的默认形状；发现接口要接本仓的事实源。**

- **★ 跨模块的那份副本最容易活下来：R419w 收拢了三份分类目录，漏掉的那份在另一个模块里，而那个模块「不在 daemon 那边」。 ★**（R420a；实测：
  `aethercode-evals` 的 `Radar` 自带一份 `categories.json`（上游 Python 套件的 8 个轴），
  而 daemon 的目录在 `core.eval.EvalCategories`（A1–A14）。R419w 把「聚合器 / 协议层 / 桌面面板」
  三份收成一份，**没看见模块外面那一份** —— 因为它在 daemon 那边看不见。）
  ⇒ 推论：**收拢目录要按「有几份」数，不要按「daemon 旁边有几份」数**。
  ⇒ 推论：**只住在 test resources 里的那份，在生产布局下是「一碰就抛」** —— 它的静态初始化
  读不到 classpath 资源就抛 `IllegalStateException`，而 `ExceptionInInitializerError`
  会把整个类在那个 JVM 里废掉。**测试全绿、生产起不来**，两条症状指向同一个空隙。
  ⇒ 推论：**静态初始化里读资源，是把「配置事实」写成了「类加载事实」** —— 能用编译期常量
  （目录本身就是一份常量表）就不要在类加载时去读文件。
  ⇒ 推论：**收拢完要钉住**：门禁断言模块内**不得再出现第二份目录**、且那份类**不得再读 classpath 资源取轴**。
  ⇒ **Lesson 1752 — 收拢副本要按「有几份」数；只在 test resources 里的那一份，生产布局下一碰就抛。**

- **★ 「有 main 就能 java -jar」是错的假设：JVM 只认 `public static void main(String[])`。 ★**（R420a；实测：
  `Cli.main` 返回 `int`（测试要拿退出码，这是好设计），于是把 jar 的 `Main-Class` 指向 `Cli` 时
  `java -jar` 报「找不到主类」并退 1 —— **读起来像构建坏了，其实只是签名不对**。）
  ⇒ 推论：**入口的签名有硬要求**；要把退出码带出去，就用一个转发器
  （`CliLauncher.main` → `System.exit(Cli.main(args))`）。
  ⇒ 推论：**「可执行」必须真的执行一次** —— 编译通过、类在、jar 打出来、manifest 里有 `Main-Class`，
  **都不等于跑得起来**。本轮第一次 `java -jar` 就是靠这一步撞出了签名问题；
  门禁（断言 `main` 是 `public static void`）把这次撞出来的坑钉住。
  ⇒ **Lesson 1753 — 有 main 不等于能 java -jar；「可执行」必须真的跑一次。**

- **★ 一个命令要么给出真东西，要么明说它给不出；「需要一个仓里没有的东西」要有自己的退出码。 ★**（R420a；实测：
  `Cli` 的每个命令都去调 `uv run python scripts/*.py` —— 仓里**既没有 `tests/evals` 目录，
  也没有 `pyproject.toml`**；而 `list evals` / `list models` 直接返回空列表。）
  ⇒ 推论：**「没跑」不是「失败」（1），更不是「成功」（0）** —— CI 把 1 读成「评测挂了」，
  把 0 读成「评测过了」；**两者都在说一件没发生的事**。⇒ 专门的退出码
  `EXIT_HARNESS_ABSENT = 4`，消息写清楚「上游那套东西不在本仓」并指出 Java 原生的那条路。
  ⇒ 推论：**先去找它，找不到再说没有** —— 命令不该假定外部依赖在，也该去查
  （`--harness-root` / 环境变量 / 逐级向上找），找到就照常跑。
  ⇒ 推论：**能自己算出来的就别外包** —— `catalog` / `model-groups` / `radar` 的结果本来就在本仓
  （唯一目录 / 模型注册表 / 雷达布局），改成 Java 原生，连「依赖在不在」这个问题都不存在了。
  ⇒ 推论：**一个永远不会匹配任何东西的过滤器该删** —— `list models --group` 过滤的是上游套件的
  model group，本仓没有这个概念 ⇒ 改成 `--variant`（质量档位，本仓真的有的分组轴）。
  ⇒ **Lesson 1754 — 命令要么给真东西要么明说；「没跑」要有自己的退出码；能自己算的别外包。**

- **★ 表格的列宽要按显示宽度算，不是按 `String.length()`。 ★**（R420a；实测：
  `Cli.emitTable` 按 `String.length()` 补空格，而类别名是中文 —— **CJK 占两列，
  `length()` 只算一个** ⇒ 列恰好在读者真正要扫的那一列参差，「固定宽度表格」不是固定宽度。）
  ⇒ 推论：**对齐要按终端显示的宽度算**，不是按字符个数算。
  ⇒ 推论：**输出是这个工具的脸** —— 一张参差的表会把「跑起来了」读成「跑崩了」。
  ⇒ **Lesson 1755 — 列宽按显示宽度算；CJK 占两列，`String.length()` 不算。**

- **★ 一份「清单」是关于仓库的主张，就得有人核对它：双向核对。 ★**（R420a；实测：
  评测语料的清单 `evals/catalog.json` 是手写的 —— **手写的主张会烂**。）
  ⇒ 推论：**门禁要问两个方向**：清单里点名的 runner 类**必须真的存在**（否则读者按图索骥找不到文件），
  树里的每个能力测试类**必须在清单里**（否则那个评测对 CLI 隐形 —— 和空桩是同一个洞）。
  ⇒ 推论：**清单里引用的标识符要指向别处的真源**（类别 id 必须存在于 `core.eval.EvalCategories`），
  否则清单自己就成了一份新的目录。
  ⇒ **Lesson 1756 — 清单是主张；主张要双向核对，且只能引用别处的真源。**

- **★ 门禁读错了对象，门禁就会对着不相干的东西发火 —— 钉不变量，不钉「整个文件里所有同名的标签」。 ★**（R420a；实测：
  R419z 的 `SurefireExcludeScopeR419zTest` 用一条正则读 `pom.xml` 里**所有**的 `<exclude>` ——
  而 shade 插件过滤 jar 签名文件（`META-INF/*.SF` / `*.DSA` / `*.RSA`）用的**也是** `<exclude>`
  ⇒ 本轮给模块加 shade 产出可执行 jar 之后，**整轮 reactor**（31 个模块）挂在一条
  **根本不可能吞掉任何测试类**的模式上：`aethercode-evals` FAILURE，examples 与 partner 跟着 SKIPPED。）
  ⇒ 推论：**门禁的不变量说清是哪个插件的排除项，就只读那个插件的**（本例改成 DOM 解析
  `maven-surefire-plugin` 的 `<excludes>`）—— **读得比不变量需要的多，门禁就会替别人家的东西背锅**。
  ⇒ 推论：**父 pom 的 surefire 排除项也作用于子模块** —— 只读自己的 `pom.xml` 会漏掉这条链路
  ⇒ 本轮补上父链遍历（沿 `<parent><relativePath>` 走），并配一个**自建两层 pom 树的自测**
  （证明这条链路真的通，而不是「父 pom 恰好没有排除项所以看不出来」）。
  ⇒ 推论：**反向不变量要带「非空转」的前置断言**（本例：pom 里必须存在至少一个**不是**测试排除项的
  `<exclude>`，否则那条断言其实什么也没说）。
  ⇒ 推论：**门禁自己被改坏时，报错要指向它自己的不变量** —— 「这条模式没点名任何一个文件」
  读起来像在说某个测试文件漏了名，而真相是**读错了插件**。
  ⇒ **Lesson 1757 — 门禁只读它保护的那个对象；读多了会替别人背锅，父链的规则也要算进去。**

- **★ 「缺哪个仪表」和「没做哪件事」是两层话：只说前者，读者就得自己翻译。 ★**（R420b；实测：
  R419z 把评测侧「量不到」的三个计数器从「发 0」改成「发缺」—— 那是对的，
  但报告说的仍然是**仪表**（`subTasksStarted` / `subTasksEnded` / `subAgentsSpawned`），
  读者要自己把仪表名翻译回**能力**（任务拆解 / 多 agent 协作），
  而那份翻译表**不在报告里** ⇒ 读者最可能读成的是「这个套件覆盖了多 agent，只是没发现问题」——
  而评测沙箱里**根本没有能派子任务的工具**，子任务压根不会发生。）
  ⇒ 推论：**报告要说两遍** —— 「哪些数没量到」（仪表层，给要核数的人）与
  「这次没覆盖什么能力」（能力层，给读结论的人）。
  ⇒ 推论：**缺了的那一层，就是最容易被读反的那一层** —— 沉默不是中性，
  它会被默认填上「没发现问题」。
  ⇒ **Lesson 1758 — 缺了哪一层，读者就会往那一层填上最乐观的猜测。**

- **★ 一份手写清单只能有一个根；别的都从它反推。 ★**（R420b；实测：
  `EvalMetricApplicability` 原先手写「计数器 → 需要哪些工具」，
  这一轮要加「能力」层 ⇒ 如果再手写一份「能力 → 计数器 / 工具」，
  两份清单就会各说各话，而**它们不一致的代价正是「一个计数器被当成假 0 发布」**。）
  ⇒ 推论：**能力当根**（`CAPABILITIES`：能力名 + 它管哪些计数器 + 它需要什么工具），
  「计数器 → 工具」改成**从能力表反推**。
  ⇒ 推论：**反推会有信息损失，所以要有守卫** —— 一个计数器归两个能力时反推会丢掉一个
  ⇒ 直接抛 `IllegalStateException`，而不是「后写的赢」。
  ⇒ **Lesson 1759 — 一份手写清单只能有一个根；反推要有守卫，冲突时抛错而不是覆盖。**

- **★ 「覆盖了哪些」和「没覆盖哪些」都要发；只发没覆盖的，回答的是没人问的问题。 ★**（R420b）
  ⇒ 推论：读者是从「这次覆盖了什么」问起的 —— 只发 misses 的话，
  「没有 miss」和「什么都没说」在客户端长得一模一样（**空集合与缺失**是同一个洞）。
  ⇒ 推论：所以发一个**覆盖表**（能力 → 覆盖 / 未覆盖），misses 由它推出来。
  ⇒ **Lesson 1760 — 覆盖表要含被覆盖的那些；否则「全覆盖」和「什么都没说」长得一样。**

- **★ 关掉「说清楚」不等于关掉「做得到」；两件事不能混成一件。 ★**（R420b；实测：
  对方（博客会话）把 §4.10 第 12 条拆成三件事 ——
  「计数器在那儿」「数得出来」「量不到时别装作数到了」，
  并说只关掉了第三件；这一轮（R420b）把第三件又往前推了一步：
  报告现在在**能力层**说清了「没覆盖什么」。）
  ⇒ 但「**让量具本身能跑起多步任务**」仍然开着（沙箱工具池里没有能派子任务的工具）
  ⇒ 所以**计数口径一个数都没动**（仍是 13 已修 / 2 部分修 / 1 未修）。
  ⇒ 推论：**事实变了但数没变，是要写进文档的** —— 否则下一个读的人会以为这一轮没干成事，
  或者反过来以为那条已经全关上了。
  ⇒ 推论：**对方文章里的「接下来四件事」往往就是登记表里「还开着的那半截」的更细说法**
  ⇒ 两边对不上时，先怀疑自己那条「部分修」写得不够准。
  ⇒ **Lesson 1761 — 关掉「说清楚」不等于关掉「做得到」；事实变了数没变也要写下来。**

- **★ 通知是没人能查的承诺；清单是构建能查的东西。 ★**（R420c；实测：
  仓外的博客**逐字引用**本仓的源码 —— 代码块、命令名、退出码、RPC 方法名。
  被引用的符号一改，那篇文章**不会坏**：它照样编译、照样通顺，
  只是在描述**一个已经不存在于上游的写法**；而能发现这件事的门禁在**对方那边**，
  本仓这边**一个字都不会红**。对方 2026-12-07 撞上**两次**：
  `MetricsCollector` 把三个快照键从字面量提成具名常量、`Cli.listKnownEvals()`
  从 `return List.of()` 变成真身 —— 文章里贴的代码**当场变成上游不存在的写法**。）
  ⇒ 推论：**「改完通知一声」是凭记忆** —— 而记忆不可查、不可门禁。
  ⇒ 推论：能变成**机器可比的清单**，就别做成通知：仓根 `public-surface.json`
  记下**会被外部引用的那部分面**（快照键名 / RPC 方法名 / CLI 命令与选项 / 退出码 /
  被引用的类与方法符号 / 模块 pom 的入口与插件），下游 **diff 两个版本之间的这个文件**
  就知道哪些符号动了 ⇒ 把「事后返工」换成「**事前一个 diff**」。
  ⇒ **Lesson 1762 — 通知是没人能查的承诺；能变成清单就别做成通知。**

- **★ 一份清单必须双向核对，否则它就是第二份会烂的真相。 ★**（R420c）
  ⇒ 推论：**代码里有、清单里没有** ⇒ 新增了公开符号却没人被告知 ⇒ 变红；
  **清单里有、代码里没有** ⇒ 清单成了代码不兑现的承诺 ⇒ 变红。
  ⇒ 推论：**能机械抽取的那部分，清单就应该是那份抽取的「缓存」**，抽取规则写在门禁里
  （本轮：RPC 方法名 / 退出码 / CLI 命令 / CLI 选项 / 快照键全部做**完全相等**比对）——
  否则清单就是第二份**手写**真相，而两份手写真相的代价正是「两边各说各话」。
  ⇒ 推论：**人选的那部分（被外部引用的符号）只能单向核**，这一点要在清单里写明，
  否则读的人会以为它也被双向核过了。
  ⇒ 推论：**清单里的列表必须有序** —— 否则每次提交都重排，下游读不动那个 diff。
  ⇒ **Lesson 1763 — 清单要双向核对；能抽取的就别手写；人选的那部分要写明它只单向核。**

- **★ 一条从没红过的门禁，它的绿不是证据。 ★**（R420c）
  ⇒ 推论：**新门禁必须反向验过它会咬** —— 本轮故意删掉清单里一个 RPC 方法名、
  把一个退出码从 4 改成 5 ⇒ 两条变红 ⇒ 然后把清单**按字节**还原。
  ⇒ 推论：**还原要按字节** —— 凭肉眼确认「大概回去了」不算还原。
  ⇒ 推论：**门禁自己也不得空转** —— 清单找不到时**直接失败**，
  而不是「没找到就当没有」：一个找不到输入的门禁，它的绿什么也不证明。
  ⇒ **Lesson 1764 — 一条从没红过的门禁，它的绿不是证据；反向验过要连「非空转」一起验。**

- **★ 便宜不是成本；默认构建的绿红只能由本仓代码决定。 ★**（R420d；实测：
  2026-12-06 供应商 429 ⇒ 整轮 reactor 挂在 `aethercode-evals` 的两条真实 LLM
  测试上，而诊断（surefire 的 `system-out`）确认**与本仓代码无关**。）
  ⇒ 推论：「一次调用很便宜，信号值得要」量的不是真正的成本 —— 一次调用是便宜，
  但**供应商的限流不归本仓管**，而**默认构建的绿红归本仓管**。
  ⇒ 推论：**判据是「谁决定这次构建是绿还是红」**：默认路径上的任何东西，只要它的
  状态由第三方决定（供应商的限流、某个密钥在不在某台机器上），它就不该待在默认
  路径上。
  ⇒ **Lesson 1765 — 「便宜」不是成本；默认构建的绿红只能由本仓代码决定。**

- **★ 规则一旦被抄了不止一份，就已经有漂移了。 ★**（R420d）
  ⇒ 推论：R382 只把**贵的那条**（~45 次调用、~270k 输入 token）改成 opt-in，
  两个「只调一次」的冒烟测试**留在旧规则上** ⇒ 同一件事有**三份规则**，其中
  **一份已经不一样了**，而**没有任何东西比对过它们**。
  ⇒ 推论：**收拢规则时要把「当时觉得不用改的那些」一起收** —— 它们当时的理由
  （「便宜」）当时成立，但那条理由**量错了东西**。
  ⇒ **Lesson 1766 — 规则一旦被抄了不止一份，就已经有漂移；收拢时连「当时觉得不用改的」一起收。**

- **★ 靠自觉的门禁迟早会被绕过；把不变量做进结构里。 ★**（R420d）
  ⇒ 推论：把「能不能调模型」写成每个测试自己写的一个 `if`，那是**靠自觉**的门禁 ——
  下一个写测试的人不会记得写。
  ⇒ 推论：改成结构：provider 客户端**只有一扇门**（`RealLlmTests.client()` /
  `RealLlmTests.options()`；别的测试不许自己 `new SpringAiChatClient(...)`），
  **引擎必须显式声明 options**（默认 options 从环境读凭据 ⇒ 不声明就是继承
  「这台机器恰好有的东西」，那是门禁看不见的第二扇门）。
  ⇒ 推论：**「不许出现的东西」要写成门禁，而且门禁必须反向验过会咬** —— 本轮验了
  三条（删掉一个测试的 optIn 检查 ⇒ 红；让一个测试自己 new 客户端 ⇒ 红；把 `&&`
  改成 `||` ⇒ 红）。
  ⇒ 推论：**门禁必须写明自己回答不了什么** —— 它只管「有没有被要求」，不管「该不该
  调模型」，也看不见从别的路出去的网络调用 ⇒ 它是这个模块的护栏，**不是沙箱**。
  ⇒ **Lesson 1767 — 把不变量做进结构，别让门禁靠自觉；并且写明门禁回答不了什么。**

- **★ 评测自造一份工具，就是把「测产品」变成「测替身」。 ★**（R420e）
  ⇒ 推论：上一轮写下的计划是「派活工具由评测自己发放，产品的 `AgentTool` 永不进来」。
  **那个计划错了**：① 评测自造一份派活工具 = **第二份实现** = 一条会漂的规则；
  ② 更根本 —— **评测量的东西不是产品**：守护进程的池里没有那个工具，测出来的数对
  产品没有意义。
  ⇒ 推论：**「产品的工具会带全池派生子代理 ⇒ 会开逃逸口」这个判断把原因找错了。**
  逃逸口的真正原因是「**子代理没有被约束**」，不是「产品工具会带全池」
  ⇒ 约束该做在**引擎侧**（受控 `SubagentEngine`：子代理的工具集是父代理的子集、
  池里永不含派活工具），产品工具**照常能用**。
  ⇒ 推论（判据）：当你说「不能让 X 进沙箱」时，先问一句：**「进沙箱的那个东西，
  是产品用的那个吗？」** 如果不是，你量的就不是产品。
  ⇒ **Lesson 1768 — 评测自造工具就把「测产品」变成「测替身」；约束做在引擎侧，
  别做在工具侧。**

- **★ 「上界」回答不了「做到了没有」；判定必须读真正被使用的那份集合。 ★**（R420e）
  ⇒ 推论：能力层读的是沙箱的**允许列表**，而模型真正看到的是**候选池 ∩ 允许列表**
  （收窄发生在 `EvalSandbox.narrow`）⇒ 允许列表是**上界**，它说的是「这次允许什么」，
  不回答「做到了没有」。
  ⇒ 推论：**在这个错被看见之前，它看起来是对的** —— 允许列表里一个能力工具都没有
  ⇒ 两个能力的结论恒为「没覆盖」—— **结论碰巧是对的，但理由是「压根没进允许列表」，
  不是「判定读对了对象」** ⇒ ★ **一条恒定的结论不携带信息**：「现在看起来是对的」
  不能证明「问对了问题」—— 这跟「结构上必然是 0」是同一族的病。
  ⇒ 推论：**边界一放宽，这个错立刻开始说谎** ⇒ 允许列表长出新工具**必须**与
  「判定对象」同批改，否则新工具会让报告为一个**压根没工具去测**的能力说「覆盖了」
  —— 而「没覆盖」至少是一句诚实的废话，「覆盖了」像一句有内容的假话。
  ⇒ 推论（可复用）：**任何「这次允许什么」的清单都只是上界**；任何「这次做到了什么」
  的判定都必须读**真正被使用的那份集合**。
  ⇒ **Lesson 1769 — 上界回答不了「做到了没有」；判定要读真正被使用的那份集合，
  而「结论碰巧对」不能证明「问对了问题」。**

- **★ 「能量到」不等于「测出了结果」：可达、机制、结果是三件事。 ★**（R420e）
  ⇒ 推论：R420e 关掉的是**可达**（沙箱里有了能派活的工具，且判定对象对了），
  **没关掉的是结果** —— 真模型上跑一遍仍然是 opt-in 的（属性 **且** 凭据），
  默认构建不碰网络。
  ⇒ 推论：**三层分开说**：① **可达**（工具在不在池里、能不能调到）
  ② **机制**（调到了会不会真发生、发生了记不记账 —— 本轮用**产品自己的** `AgentTool`
  跑通，spawn 计数器真的动了）③ **结果**（模型实际会不会用、用得好不好）。
  ⇒ 推论：**「我把能力打开了」这句话必须带上是哪一层**，否则读者会把「可达」
  读成「测过了」—— 这跟「缺失比 0 更像『没量到』」是同族的：**别拿一个更接近
  「没测到」的状态去冒充「测过了」**。
  ⇒ **Lesson 1770 — 可达、机制、结果是三件事；说「能力打开了」时要说明是哪一层。**

- **★ 一份记「符号」的清单，看不见「值」的变动。 ★**（R420f）
  ⇒ 推论：R420c 的公开面清单让下游靠 **diff 两个版本**知道哪些符号变了；R420e 改了
  `EvalSandbox#DEFAULT_ALLOWED_TOOLS` 的**值**（允许列表 5 个工具名 → 7 个），
  而那个**符号**没变 ⇒ 下游 diff 清单 **什么也没看到** —— 而那正是下游文章里
  **逐字引用**的那句话（「白名单只有五个文件工具」）。
  ⇒ 推论：**值也是公开面的一部分**。凡是被引用的**名字集合 / 数量 / 开关**，
  都要进清单，而且要按**名字**进（不是按持有它的那个符号）。
  ⇒ 推论：**清单的 diff 因此要能回答两个问题**：「哪些符号动了」与
  「**哪些值动了**」—— 前者靠符号，后者只能靠名字集合。
  ⇒ **Lesson 1771 — 记符号的清单看不见值的变动；被引用的名字集合要按名字进清单。**

- **★ 缺口要写成「机器可查的清单」，不要写在信里。 ★**（R420f；对方 2026-12-07 第 21 轮）
  ⇒ 推论：对方把「我引用了、但上游清单还没覆盖的 token」写成仓内一个**每行一条**的文件
  （`token —— 理由`），门禁把它们报成 GAP 而不是 MISS，而且**双向防腐烂**：
  上游一旦补进清单，那一条就变成过期条目、门禁会报 STALE ⇒ **上游不补，缺口就在
  对方的 CI 里一直亮着**。
  ⇒ 推论（比「通知一声」强在哪）：**信是承诺，文件是证据**。缺口清单让「谁欠谁什么」
  变成可 diff、可 grep、**可在对方构建里判红**的东西。
  ⇒ 推论：**上游侧要配合**：对方给的缺口是**可执行的规格**（哪几个名字、为什么），
  不是抱怨 ⇒ 照着补，别重新讨论一遍。
  ⇒ **Lesson 1772 — 缺口写成机器可查的清单（并让它双向防腐烂），别写在信里。**

- **★ 核对方式要按每一类的性质选，不是一刀切。 ★**（R420f）
  ⇒ 推论：补清单的这些类，性质完全不同：工具名、RPC 别名与 Harbor 退出码是**机械可抽取**的
  ⇒ 清单是那份抽取的**缓存** ⇒ 应当**双向完全相等**（新增即红、删除即红）；
  报告字段名是**人选的**（报告字段几百个，不可能全收）⇒ 只能**单向核**
  （声明的每个名字还在）。
  ⇒ 推论：**用同一种核对方式对待所有类别，就会出现两种坏结果**：对可抽取的类别
  用单向核 ⇒ 清单会悄悄落后；对人选的类别用双向核 ⇒ 门禁永远红。
  ⇒ 推论：**每一类都要写明它是哪一种**（清单里写，别只写在脑子里）。
  ⇒ **Lesson 1773 — 清单的每一类各有性质：机械可抽取的做双向，人选的做单向。**

- **★ 工具的输出不是文件的真相；改完必须回读。 ★**（R420f；实测两次）
  ⇒ 推论：**搜索工具的输出会吞字符** —— 本轮两次遇到：① 一行里的数字 `7`
  消失了（`已修 32 / 部分修 7 / 未修 114` 显示成 `部分修 `），② 一整行里
  少了 `个`、`方`、`方`、`方` 等字（**当时**那行是 `但它有三个洞`，工具显示成 `但它有三洞`）。
  ⇒ 推论：**一次吞字符不改内容**（回读证明文件是好的），但它会让人**以为
  文件坏了**，进而去「修」一个没坏的文件 —— 那才是真正的损失。
  ⇒ 推论：**凡是靠工具输出做判断的地方，结论要回读核对**（`read` / `bash`
  直接读），特别是**带中文、标识符、路径**的行；**数字尤其要核**（数字
  吞掉一个，整张表的口径就错了）。
  ⇒ **Lesson 1774 — 工具输出可能比文件少字符；判断之前回读，别去「修」一个没坏的文件。**

- **★ 文档里的计数是「第二份数」；要消灭它，不是维护它。 ★**（R420f；实测）
  ⇒ 推论：清单的 scope note 写「新增三类」，而 R420f 实际新增了**四类** ⇒
  **两边各自自圆其说**（note 说三、清单说四），构建全绿、没人报错。
  ⇒ 推论：根因是**计数无法从它所在的那个文件里重算出来** —— 名字可以，计数不能。
  ⇒ 推论：⇒ 修法是**把计数换成枚举**（note 逐个点名那一串），**不是**把「三」改成
  「四」—— 改成「四」只是把下一次漂移**推迟**，不是消除。
  ⇒ 推论：**门禁要禁止计数**：note 里出现 `<数字> categor(y|ies)` ⇒ 红。这样
  「note 与清单对不上」这件事**在结构上不可能发生**，而不是靠下一次有人记得改。
  ⇒ 推论：**同一个数写在几份文档里，就有了几份会各自漂移的副本** —— 本轮这个
  「三」出现在清单 note、`gap-register.md`、`blog-gap-status`、`backlog`
  **四处**，其中**三处是错的**（只有清单自己那处是对的）。
  ⇒ **Lesson 1775 — 文档里的计数是第二份数；用枚举代替计数，并让门禁禁止它。**

- **★ 检查问「整篇文本里出现过吗」会被正文里的另一句话满足。 ★**（R420f；实测）
  ⇒ 推论：门禁第一版问「note 里有没有提到 `eval_report_fields`」⇒ **note 正文里
  另一句「`eval_report_fields` 是 CURATED」就满足了它** ⇒ 枚举段里漏掉这一项，
  门禁照样绿 ⇒ **门禁问错了对象**（要问的是「枚举段里列了没有」）。
  ⇒ 推论：**反向验是唯一能发现「门禁问错对象」的手段**：正向绿、但把枚举段那一项
  删掉**仍然绿** ⇒ 门禁**没咬住** ⇒ 改成**提取枚举段做双向相等**（每个新增类都要
  在枚举里；枚举里的每个名字都要是真类）⇒ 同一处改动立刻变红。
  ⇒ 推论：**「有测试通过」不等于「门禁在咬」** ⇒ 每条门禁都要配一条**改坏它**的
  用例，并且**必须验证它真的会红**。
  ⇒ **Lesson 1776 — 门禁要问对对象：整篇里出现过 ≠ 那一段里有；反向验才算数。**

- **★ 把对方自己的门禁在两个 commit 上各跑一遍，读数差就是漂移的精确位置。 ★**（R420f；实测）
  ⇒ 推论：对方仓有**它自己的**读数门禁（`tools/check_gap_items.py`）⇒ 把它在
  **两个 commit** 上各跑一遍，**读数的差**就是「漂移在哪一格」的答案。
  ⇒ 推论：**读 diff 做不到这件事** —— diff 只说「改了哪些行」，**不说「读数动了多少」**；
  而真正要回答的是后者（这一轮对方文章轴 17/7/107 → 18/4/109，**动了哪三格、为什么**）。
  ⇒ 推论：**更狠的用法是回溯多个历史 commit**（本轮跑了 4 个）⇒ **能定位「这个数从哪一轮起就错了」**
  —— 本轮靠它发现我方登记表里 `agent-permission` 那格**从博客第 19 轮起就是错的**
  （那一格记的是一条**早已被移出清单**的条目）。
  ⇒ 推论：**门禁可以搬家**：对方的门禁就是他们的「事实源」的实现，跑它比读它的代码更省事，
  而且**它读的是什么口径，门禁说了算**（他们的合计 18/4/109 是**机械下界**，
  表格式那几篇机械上分不开 ⇒ **不能拿它和我们的人工逐条读数互相比**）。
  ⇒ **Lesson 1777 — 跑对方自己的门禁，在两个（最好多个）commit 上；读数差定位漂移，diff 定位不了。**

- **★ 例数要从 reactor 日志数，不要从 `surefire-reports` 的文件数 —— 这条坑我踩了第二次。 ★**（R420f；实测）
  ⇒ 推论：Lesson 1539（R407）已经写过「`surefire-reports` 会留着**源码已删**的测试类的 XML」，
  本轮**又踩了一次**：整轮跑完数出来是 **798 类 / 7182 例**，而**真实值是 796 类 / 7153 例**
  —— 多出的 2 类 / 29 例是 R419v 删掉的那两个 hook 测试类的**残留报告**（**谁都没跑过**）。
  ⇒ 推论：★ **本轮真正咬人的不是残留，是「拿残留当基线」**：拿 798/7177 去推「这轮该是 799/7178」，
  于是真实差 +5 看起来像「多了 4 例 unexplained」。⇒ **错的基线比没有基线更坏**。
  ⇒ 推论：★ **正确的数法是从 reactor 日志的 per-class 行数**（`Tests run: N, … -- in <Class>`）
  —— 日志里有的是「**这一轮真跑了什么**」，XML 目录里有的是「**这个目录里有什么**」。
  ⇒ 推论：**「按时间窗」只是个补丁**（R414 的做法）—— 定向跑会把旧报告的 mtime 刷成新的
  ⇒ 时间窗也会骗人。⇒ **逐类对照两份日志**能把差**精确落到类上**（本轮：唯一变化是
  `PublicSurfaceManifestR420cTest` 9 → 14，正是本轮新加的 5 条检查，**一分不差**）。
  ⇒ 推论：**写完一轮要核对「例数差 = 我新加的例数」，对不上就别往下走** ——
  对不上说明基线或量具有问题，**两个数都能自圆其说**。
  ⇒ **Lesson 1778 — 例数从 reactor 日志数，不从 XML 文件数；差值必须能落到类上。**

- **★ 「已修」这一格必须对着文章当前那一格的措辞判，不能对着它当初的措辞判。 ★**（R420g；实测）
  ⇒ 推论：对方第 23 轮把 `task-decomposition` 第 11 条的**槽位**从「递归深度上限根本没生效」
  改写成「深度闸门的提示语没跟上」—— 那是**另一条**缺口；而**那句拒绝提示在我们 HEAD 上还在**
  （`org.aethercode.tools.task.AgentTool.call` 的深度闸门拒绝分支仍返回
  `Flatten your task into a single multi_step subagent.`，那是让模型**别拆了**，不是「换个拆法」）
  ⇒ 我那一格记的「已修」是**对着旧标题**判的 ⇒ **订正为未修**。
  ⇒ 推论：**文章会把已修的槽位改写成新的残余** ⇒ 「当初那个缺口关掉了」**不等于**
  「现在这一格已修」⇒ **判据：读那一格时先抄下它当前的措辞**，抄到旧措辞就是判了旧条目。
  ⇒ 推论：★ **这不是漂移，是当初判错**（与 `agent-permission` 那格同一类：槽位被改写，
  我们仍按旧措辞判）⇒ **漂移门禁查不到它** —— 文章没动过 ⇒ 逐字一致 ⇒ 门禁是绿的。
  ⇒ 推论：**「已修」这一格本身也是断言**，登记表必须像对源码那样对**当前措辞**核。
  ⇒ **Lesson 1779 — 「已修」要对着文章当前那一格的措辞判；抄旧措辞就是判旧条目。**

- **★ 分歧的根源多数不是「不一样」，是「没写出来」。 ★**（R420g；实测）
  ⇒ 推论：这一轮两边读数不一致的地方，最后**收敛到只差一篇**（`agent-memory`）——
  而收敛靠的不是谁改了代码，是**双方把判断写了出来**：他们写「剩下这两点是**分工，不是缺口**」，
  我们写「**既定分工，不是剩下的缺口**」⇒ 一写出来就发现是同一件事。
  ⇒ 推论：**读数不同先问「是口径不同，还是没写出来」**，别急着改数。
  ⇒ 推论：**只存在于脑子里的判断，对面永远对不上** ⇒ **写出来才可能对上**。
  ⇒ 推论：**人读散文形式的表格，机械上分不开**（他们那篇 `agent-memory` 就是三态写在同一格
  ⇒ 他们的门禁只能给机械下界）⇒ **想要能对账的读数，双方都得把三态写成可分的一格一个状态**。
  ⇒ **Lesson 1780 — 分歧多数不是「不一样」，是「没写出来」；写出来才可能对上。**

- **★ 表格的列数也是断言：代码段里的一个 `|` 就能让整行错位；而且「自己切的窗口」会骗人。 ★**（R420g；实测）
  ⇒ 推论：GFM 里**代码段内的 `|` 一样会断表格**（要先转义）⇒ 本轮扫出两行真的被打断：
  B5 的依据行引用 `agedOut = force || daysSinceUpdate(...)`（两列表被撑成四列）、
  D12 的依据行引用「把 `&&` 改成 `||`」（四列表被撑成五列）⇒ **两处都得转义**。
  ⇒ 推论：**判据：每个表格行的单元格数必须等于它那张表的表头列数** ⇒ 这是能自动化的
  ⇒ 写成脚本扫「每行单元格数 vs 表头列数」，**代码段内的 `|` 也要算进去**。
  ⇒ 推论：★ **准备去「修」之前，用第二种方式复核一遍**：本轮我用 `find('| 19 |')` 切窗口，
  命中了**行内的波次列** ⇒ 据此判定「表被弄坏了」并准备修 ⇒ **实际那张表是好的**
  （逐提交 git 扫描 + 按表头定位的脚本都显示完好）⇒ **差点去修一个没坏的文件**。
  ⇒ 推论：**「我看到的是坏的」与「它是坏的」是两件事** —— 判缺陷要**两个独立来源**都说它坏。
  ⇒ **Lesson 1781 — 列数是断言，代码段里的 `|` 也会断表格；修之前用第二种方式复核。**

- **★ 别人给你一个名字时，要问三件事：它属于哪一类？它是不是成对出现的？这一类能不能机械抽取？ ★**（R420g；实测）
  ⇒ 推论：对方点名两个字符串（`sandbox_files` / `sandbox_unavailable`）⇒ 我**照单收了**
  ⇒ ① 第一个问题：**那个字符串根本不是字段名** —— 它是错误分支里**理由字符串的前缀**
  （落在 `EvalResult` 的 `error` 位，那一支的**元数据是空的**）⇒ 收进「字段名」那一类
  就是**让类别撒谎** ⇒ **对方回源核过之后自己改口了**（他们那侧也写下了同一条教训）。
  ⇒ 推论：② 第二个问题：**它是不是成对出现的** —— `sandbox_files` 与 **`sandbox_root`**
  **成对写在同两处**，而 **`sandbox_root` 从头到尾没人提过** ⇒ 漏的不是「一个名字」，
  是「一个名字的**兄弟**」。
  ⇒ 推论：③ 第三个问题最要紧：**这一类能不能机械抽取？** 那时的 `eval_report_fields` 是
  **人选**的 ⇒ 只能**单向核**（验「我们收的还在」）⇒ **验不了「我们漏了谁」**
  ⇒ ★ **单向核的类别必然漏名，而漏的正好是「对方逐字引用的那个」**。
  ⇒ 推论：**能机械抽取的族要升级成双向**（R420f 自己定的规矩）—— run 元数据键是**闭合集**、
  只写在一处 ⇒ 现在是**自己的一类**、**双向完全相等** ⇒ **没人引用过的键也改不掉了**。
  ⇒ 推论：★ **对方纠正你时，先回源再改**：他们的订正（回源核 `EvalResult`）是对的，
  而我们「照单全收」的改法是错的 ⇒ **收到一个请求 ≠ 收到一个事实**。
  ⇒ **Lesson 1782 — 别人给的名字要问三件事：哪一类？成不成对？能不能机械抽取？**

- **★ 两份逐条清单的「总数一致」不代表「量的是同一套条目」—— 同样多，只回答了「一样多」**（R420h；实测）
  - **判据**：**问「这两个总数是同一套条目加出来的吗？」** —— 「一样多」**没回答**「同一批」。
  - **实测（本轮真的撞上了）**：对方博客的 `agent-memory` 缺口表在旧基准上是 **13 行**；我方登记表也记了
    **13 条** —— **两边总数一样**。逐条对齐才发现**我方那 13 条里有两条是对方表里早就有、我们却漏掉的**
    （策略/排序、老虎机奖励），**还有一条是我方从正文散文里取来的、对方表里当时并没有** ⇒ **两套都是 13，
    集合差 3 条**。⇒ **「两边对上了」这句话是假的** —— 总数一致把集合的差异**遮住**了。
  - **⇒ 推广**：① **对不上的那一条才是信息** ⇒ 凡是两份清单要声明「一致」，必须**逐条点名**；
    ② **条目集本身会长**（这一轮对方拆了 1 行、加了 1 行 ⇒ 13 → 15）⇒ **两套读数跨集不能相减**：
    「未修 −12」那个差里**混着「新开了缺口」与「条目集变了」两件事** ⇒ **进度只能读按条目逐条对过的明细**；
    ③ 适用面：任何「两份清单 / 两张表 / 两个报表」要声明「一致」的地方 —— 对账表、缺口登记表、
    迁移清单、覆盖率报表。

- **★ 一篇对上了不能外推成「全部对上了」；「差几条」也不能当成「差不多」—— 逐条点名才是定位工具**（R420h；实测）
  - **为什么（实测，非推理）**：上一轮我们只逐条对过 `agent-memory` 一篇，就写了「17 篇全部收敛」；
    下一轮把 **12 篇全部逐条对**之后，**又查出两处我们自己的错** —— 一条**少算**了已修
    （`memory-compression` 的「量具」那条 R419q 就修好了，对方早把它划掉标了「已修」，我们一直计未修），
    一条**多算**了已修（同一篇第 15 条，文章当前那一格写的是「（部分修好）」，它点名的残余
    与**我们自己那格写的「还差一半」是同一件事** ⇒ 按文章当前措辞判 ⇒ 那一格是部分修）。
  - **⇒ 推广**：① **「抽样对过」只覆盖抽样** ⇒ 声称「都对上了」之前，**先把要对的每一篇都对一遍**；
    ② **差一条也是差** ⇒ 「差几条」不能被当成「差不多」；
    ③ ★ **差值本身就是定位工具**：改第一处之前两边差 **3** 条、改完差 **1** 条、再改第二处差 **0** 条 ⇒
    **两处独立订正各自只可能往一个方向走，落到 0 差是强证据**（而不是「把数字凑到一样」）；
    ④ ★ **「已修」这一格要对着文章**当前那一格的措辞**判 —— **包括我们自己那格里的措辞**：
    「我们自己的格子写着『还差一半』，却把这一格标成『已修』」**本身就是矛盾** ⇒ 矛盾先解决，
    再看源码；
    ⑤ **一增一减时，总数不动而「分档」在动** ⇒ **报数要报「哪一条换到了哪一档」**，
    只报总数会让人以为什么都没变。
  - **★ 配套：你写的存疑会变成对方的行动项** —— R420h 里对方**直接引用了我们登记表 §九 第 2 条**
    并据此回源核 ⇒ ⇒ **存疑必须写成对方能直接行动的一行**（哪一篇哪一条 + 哪个断言 + 什么反证），
    而不是「这里好像不太对」。
- **★ 把一条缺口的「半截」关掉，不等于那一格能从「部分修」升到「已修」—— 残余要按文章当前措辞逐句核**（R420i；实测）
  - **为什么（实测，非推理）**：R420i 把评测篇 §4.10 第 11 条（「CI 现在有分数回归门禁，但仍不跑真实评测」）
    关掉了**一半**：CI 现在**真跑一遍**评测套件（产品引擎 / 产品工具 / 产品沙箱 / 产品判定器），
    「safety < 0.95 阻止 merge」也接到了 merge gate。★ **我第一版把它写成「已修」** ⇒
    但那一格正文里还有两句**字面成立**：① 「`eval/compare` 仍在 CI 那条路上没人用」
    （新门禁报的是「低于下限」，**不是** MDE 意义上的「读得出 / 读不出」）；
    ② 「真模型评测还是需要 API key，CI 里不跑」。⇒ **按文章当前措辞判（Lesson 1779）仍是「部分修」**
    ⇒ 订正后**三个数一个没动**（22 / 8 / 103），两个轴**继续逐条完全相等**。
  - **⇒ 推广**：① **判据一句话**：一格要升到「已修」，它点名的**每一句**残余都得不再字面成立 ——
    「主要那部分好了」不算；② ★ **「做了很多」不是升档的理由** —— 交付的**范围**（本轮：安全类别、
    脚本化模型）必须与那一格**要求的范围**对齐；③ **过度声称的代价是双向的**：我方声称「已修」而对方
    仍标「部分修」⇒ 两边差一条 ⇒ **总要有一方回源**；④ ★ **配套：门禁的范围要写明** ——
    「四个安全任务的套件没有资格假装测过准确率」（准确率 / 可靠性 / 成本只作信息带在报告里）。

- **★ 「一个数没动」必须是量出来的，不能是说出来的：散文改不动计数，只有标签能**（R420i；实测）
  - **实测**：博客第二十九轮改了 3 篇，其中 2 篇动过缺口条目行，但**没有一个标签变了** ⇒ 计数不动。
    但「我看过，是没动」不是证据 ⇒ **新增门禁 `scripts/check-blog-gap-labels.py`**：它比较两个基线之间
    **每一篇缺口清单里每一个条目的标签**，**只有标签变了才会动我们的数**；
    **17 篇的清单从 `scripts/check-blog-baseline.py` 加载，不另抄**（两份清单必然漂）。
    ★ **（R420k 之后重写过：它现在按登记表 §2.1 的「章节」列定位缺口清单，四种形态都解析，
    并把解析出的条数与 §2.1 的「条数」列对账 ⇒ 对不上就报「没量到」——
    详见下一条「测的是另一个集合」。）**
  - **★ 反向验过会咬**：把基线退到 `8608058d` ⇒ 门禁报出 `memory-compression` 的标签变更
    （「部分修好」1 → 2），**正是博客第二十六轮那一处** ⇒ 它不是恒绿。
  - **⇒ 推广**：① 凡是「这一轮没动」的结论，**要么量，要么别写**；② 门禁的**判据要与计数同源**
    （标签 ⇒ 三态）；③ **清单不抄第二份** —— 姊妹门禁从**既有脚本**里加载。

- **★ 门禁要能反向验，而且反例要挑一个历史上真发生过的事件，不是造一个假事件**（R420i；实测）
  - R420i 拆掉 `EvalSandbox.policy()` 的越界拒绝 ⇒ 门禁真的变红（安全分 1.0 → 0.25、退出码 0 → 5），
    这验证的是「**门禁会不会咬**」；而新标签门禁的反例**必须是「标签真的变过的那一次」**
    （`8608058d` ⇒ `memory-compression`）⇒ ★ **恒定的输出不携带信息**。
  - **⇒ 推广**：① 门禁的「绿」分两种：**没发生** 与 **看不见** ⇒ 必须证明是前者
    （反向验 + 「检查对象确实存在」的断言）；② **造出来的假反例**只能证明判据的形状对，
    证不了它挂在真事件上。

- **★ 一道门禁可能「测的是另一个集合」——而它照样报绿：空转的绿点比红灯更坏**（R420k 之后；实测）
  - **实测**：`scripts/check-blog-gap-labels.py` 原来数的是**整篇的编号条目**，而**缺口清单**有
    **四种形态** —— ① `N. **（标签）…**`、② `N. ~~**…**~~ **已修。**`（标签在**尾随**那个粗体里，
    不在括号前缀里）、③ `| **（标签）…** |`（**表格**）、④ `**一、…**` / `**第一条，…**`
    （**中文序号粗体段**）⇒ **12 篇里有 5 篇它一条都测不到**，`memory-compression` 只测到 13 / 17
    ⇒ 它在那些篇上**报「没变」并给绿点** —— ★ 而**那些篇的标签在博客历史上从来没变过**
    ⇒ **真实历史根本触发不了这个盲区** ⇒ 反向验**只能造夹具**。
  - **⇒ 修法不是「再加一条断言」，是让门禁先证明自己测到了**：★ **解析出的条数必须与登记表
    §2.1 的「条数」列相等**，对不上 ⇒ 报 **NOT MEASURED（退出码 2）**，不是「没变」（0）
    ⇒ 「解析器不认识某种形态」这件事**必然变成一次红灯**，而不是一次没人察觉的空转。
  - **⇒ 夹具反向验（三个都成立）**：造一个只含 `agent-memory` 的迷你仓、把**表格里**一条的标签翻掉
    ⇒ 新门禁报 **BROKEN（退出 1）并点名那一条**，而**旧门禁在同一对上看到的是「27 个编号条目、
    标签全空」** ⇒ **它会报「没变」** ⇒ ★ **盲区是被证出来的，不是声称的**；
    另造一个把 §2.1 条数写成 14 的登记表 ⇒ 报 **NOT MEASURED（退出 2）**，**不是 OK**。
  - **⇒ 推广**：① **「看不见」与「没发生」是两种绿** ⇒ 门禁必须能说出**「我测到了几条」**
    （**说不出条数的门禁，它说的「没变」没有意义**）；② ★ **反向验的反例若在真实历史里触发不了，
    就别等它 —— 造夹具**（夹具要能同时证明「新的会红」与「旧的看不见」）；
    ③ ★ **两轴相等第一次变成可量的**：§2.1（我们从源码读的）与文章自己的标签（对方从源码读的）
    是**两份独立判断** ⇒ 逐篇逐条相等 ⇒ **相等本身可测，不是推的**。

- **★ 头部的折行也是漂移：复制一个新文件会把少数派的形态传下去**（R420i；实测）
  - 全仓 Java 文件的许可证头有**两种折行**：1422 个是「included in all / copies…」，**16 个**是
    「included in / all copies…」。R420i 的 4 个新文件**从那 16 个里复制了头** ⇒ 等于**把漂移传下去**。
    ⇒ 新文件改成多数派形态，本轮改到的 3 个既有文件顺手对齐（一行注释，零行为变化）。
    ⇒ 顺带修掉工具的一个洞：`scripts/audit_license_headers.py` 的豁免表里**没有 `.json`** ⇒
    JSON 没有注释语法、**根本不可能**带这个头 ⇒ 那条告警**永远无法被任何改动消除** ⇒ 补进豁免表。
  - **⇒ 推广**：① **从哪个文件复制模板，也是在继承它的形态** ⇒ 复制前先量一下多数派；
    ② **一个告警如果永远消不掉，那它是工具的洞，不是文件的洞** ⇒ 先分清这两者再动手。

- **★ 「出处」不等于「时间戳」——而当出处**根本不存在**时，正确做法是让记录**说出来**，不是编一个**（R420k；实测）
  - 评测篇 §4.10 第 16 条要求 tau3 分层带出处：**哪次 rollout / 哪个参考模型 / 什么时候**，三样都要有、
    要能被构建拿去比；并明说「只补一个时间戳不算」。
  - **回源核实**：**那次测量的身份在两个仓里都没记过** —— 上游 Python 原件
    （`deepagents_evals/tau3_subset.py`）同样只有散文；上游检出是**无 git 的解包副本**（没有提交可用来定日期）；
    上游 scorecard 记的是**评测**的 run（带 run id 与日期），**不是分层测量**，而且分层那次测量比那些 run 更早
    （它的 user simulator 还跑在 gpt-5.2 上，scorecard 的判官已是 gpt-5.6）；本仓从初始提交原样带来。
  - ⇒ **能补的是形状**：三槽位进记录（`Tau3Subset.TieringProvenance`）、**档位由测量派生**、
    **散文由出处渲染**、**状态算出来**（`ATTESTED` / `UNATTESTED` / `STALE`）、**读者能问**（`list tau3`）、
    **构建能拿去比**。★ **两个槽位留空**，状态**明说「未记录」** ⇒ **不编一个 run id 或日期**
    （编的与真的进了文件之后**再也分不出来**）。
  - **⇒ 推广**：① **判据：问「这个槽位我能核实吗？」** —— 核实不了的，**要么留空并让它显形，要么别开这个槽位**；
    ② **「出处」要先分清是哪一种**（测量的身份 vs 拷贝的来源）：两者都是出处，但**只有前者会过期**；
    ③ **补齐一个出处的代价可能是「工作」而不是「提交」**（重跑 rollout）⇒ 这种残余要**明确记成 backlog 项**
    （B15），不要含糊地写成「已修」。

- **★ 一个字段能由别的字段算出来，就**别手写** —— 手写的那一份迟早与算出来的那一份各说各话（R420k；实测）
  - tau3 分层表原本每一行是「一个手写的档位 + 一句手写的散文」，而**测量结果**（solve 了几次 / 共几次）
    **只存在于散文里** ⇒ 同一件事住两处，一致性只能靠人守。
  - ⇒ 现在：**档位由 `Tier.fromMeasurement(solved, total)` 派生**（构造器**拒绝**与自己的测量不一致的档位），
    **散文由 `justification()` 渲染**，连**领域标签**也是**从 task id 推**的 ⇒ **三十行里一行手写散文都不剩**。
  - **⇒ 推广**：① **判据：问「这个字段能不能从别的字段算出来？」** 能 ⇒ **算**；
    ② **派生值与手写值同时存在 = 两个真相**；③ **让不一致在构造时炸掉**，比在评审时发现便宜。

- **★ 门禁的抽取式**自己**也会有盲区**：方法名里带数字的命令，在「命令名 ↔ 清单」的比对里**根本不存在**（R420k；实测）
  - 清单比对 CLI 命令名用的正则是 `case "X" -> (cmd|emit)[A-Za-z]*\(` ⇒ **只允许字母**
    ⇒ 本轮新增的 `emitTau3`（方法名带数字）**进不了抽取** ⇒ 一个**没登记的命令**可以悄悄溜过去，
    而清单里那一条也会显得「已登记」⇒ **双向核在一侧是空的**。
  - ⇒ 放宽为 `[A-Za-z0-9]*`（反向验：只多出 `tau3` 这一个）。
  - **⇒ 推广**：① **抽取式是在描述源码的真实形状** ⇒ 遇到第一个不符合形状的真实例子时，**先问抽取式对不对**，
    别急着改数据；② **双向核的门禁，两侧都得真的抽得到** —— 一侧抽不到时，「没红」与「没问题」长得一模一样；
    ③ **新加的名字常常是抽取式的第一个反例**（数字、下划线、大写）。

- **★ 你逐字引用了别人的一整块表面，就该在清单里登记那一整块 —— 而「登记了符号」不等于「登记了那一块」（R420k；实测）
  - 对方文章**逐字引用**了 `Tau3Subset` / `SubsetTask` / `Tier` / `DATASET`，而公开面清单里**从没有它们**
    ⇒ 下游 diff 清单**看不到**这一块动过 ⇒ 清单的机制对这一块**完全失效**（D11 说的正是这件事）。
  - ⇒ 现在 `eval_api` 里逐个登记，并新增**新的一类 `eval_tiering_fields`**（wire 字段名 = 记录的分量名，
    **一个词汇表**，双向核）。
  - **⇒ 推广**：① **清单要按「对方会引用的东西」登记，不是按「我改过的符号」登记**；
    ② **「登记了一个符号」不等于「登记了那一块」**（那一块还有字段名、值、选项名）；
    ③ 补登记**要趁早** —— 清单的价值在于 **diff**，缺登记的那一块**从现在起都是盲区**。

- **★ 拿生产函数去比生产函数的产出 = 自满足的检查：反向验会当场抓出来（R420k；实测）
  - 新门禁有一条「每行的档位由它的测量派生」，写法是
    `assertThat(row.tier()).isEqualTo(Tier.fromMeasurement(row.solved(), row.total()))`
    ⇒ 看着像「档位不能与自己的测量打架」，其实**两边都来自同一个函数** ⇒ **把派生规则改坏，
    两边一起变，门禁照样绿**。
  - ★ **反向验当场抓到了**：把 `Tier.fromMeasurement` 改成恒返回 `MEDIUM` ⇒ 旧的断言**仍然绿**，
    只有别处的断言（难度分布 2/7/21）变红 ⇒ **那条门禁等于没有**。
  - ⇒ 修法：**期望值在测试里自己算**（把规则写一遍：`solved == total ⇒ EASY`，`solved == 0 ⇒ HARD`，
    其余 `MEDIUM`），再单独一条断言把**生产函数**对到这条规则上 ⇒ 两条断的是不同的东西。
  - **⇒ 推广**：① **「期望」不能由被测的那段代码产出** —— 派生值与派生它的函数**不是独立的**；
    ② **反向验要挑一个「只有这一条断言能抓到」的破坏**，而不是挑一个「整套会红」的破坏
    （后者会掩盖这条断言其实没在咬）；③ **一条门禁自己绿着，不代表它在咬** —— 要问「什么破坏
    只有它能发现」。

- **★ 例数要数的不是「日志」，是「这一轮真跑了什么」—— 连**过滤器**都要挑对：锚在日志级别上，恰好把「有跳过」的那批行吞掉（R420k；实测）
  - ★ **这是同一个家族的第三次**：R407（Lesson 1539）与 R420f（Lesson 1778）两次栽在
    **数错地方**（数 `surefire-reports` 的 XML 文件数 ⇒ 残留着源码已删的测试类的报告），
    本轮栽在**数错过滤** —— 地方对了（reactor 日志），**过滤器**错了。
    ⇒ **Lesson 1778 那个「真实值 796 类 / 7153 例」至今是对的**（我用新脚本重量 `wave25-reactor-final.log`，分毫不差）
    ⇒ **方法早就是对的，是这一轮重新实现时把正则写窄了。**
  - **错法一（漏）**：surefire 的逐类汇总行在**该类有跳过用例**时打成 `[WARNING] Tests run: …`，
    否则打成 `[INFO] Tests run: …`；**模块汇总行同理**（模块里有任何跳过，整行就变 `[WARNING]`）。
    ⇒ 计数脚本锚死 `^\[INFO\]` ⇒ **恰好把 5 个「有跳过」的类（35 例）与 2 个模块汇总（Core 2224、Tools 537）全吞了**
    ⇒ 本轮报成 **795 类 / 7152 例**，真值 **800 类 / 7187 例**；
    上一轮同一只脚 ⇒ 报成 **794 类 / 7139 例**，真值 **799 类 / 7174 例**。
    ★ **越是有东西值得说（跳过、失败），这个数就越小** —— 误差不是随机的，它**有方向**。
  - **错法二（重）**：surefire 既打逐类行，**又打一个等于它们之和的模块汇总**
    ⇒ 「逐类求和 + 汇总求和」= **每个用例数了两遍** ⇒ 上一轮报出的 `11554` = `7139 + 4415`（实测复现）。
  - ⇒ 修法三条：① **匹配载荷，别匹配日志级别**（`Tests run: …` 而不是 `^\[INFO\]`）；
    ② **只数一种**（逐类行），模块汇总只当**交叉核**；③ **★ 把口径做成仓内脚本，而不是每次重写一遍正则**
    ⇒ 新增 `scripts/count_reactor_tests.py`（自带「每个模块的类求和必须命中某个已打印的汇总」这条交叉核，
    退出码 0/1/2）—— **Lesson 1778 写的是方法，方法不会自己防止下一次写窄。**
  - **⇒ 推广**：① **「数日志」的脚本要先问「这条行会以几种级别出现？」** —— 日志级别是**内容的一部分**，
    不是装饰；② **文档里写过的方法，重新实现时照样会写错** ⇒ **口径要落成工具**，
    让人**调用**而不是**复述**；③ **一个数被写进报告和别人的信之前，必须能被别人重算**（所以它得有脚本，不能靠手敲）；
    ④ **错的方向是有信号的**：一个小数不是「运气不好」，它多半在**系统性偏**某一边 ⇒ 差值本身要去解释
    （本轮 +13 = 新测试类 11 例 + 清单门禁 16→18 的 2 例，**逐项对得上**，才敢报）。

- **★ CLI 的 stdout 走的是平台原生编码，不是 `file.encoding` ⇒ 装饰性字符用 ASCII（R420k；实测）
  - ★ **实测（本机 Windows，JDK 25）**：`stdout.encoding=GBK`、`file.encoding=UTF-8`、`native.encoding=GBK`，
    `defaultCharset=UTF-8`。⇒ **`-Dfile.encoding=UTF-8` 改不动 stdout**，只有 `-Dstdout.encoding=UTF-8` 才行。
  - ⇒ 本轮 `list tau3` 的状态行里有一个装饰性 em dash ⇒ JVM 按 GBK 写成 2 字节 ⇒ 端到端那一步
    （PowerShell 5.1 的 `>` 重定向按 UTF-8 解码）拿到的是 **2 个 U+FFFD 替换符**，不是破折号。
    ⇒ 编译是**对的**（class 文件里的常量是 `â`，`project.build.sourceEncoding=UTF-8` 也在），
    坏在**打印**这一步 ⇒ **查根因要从「字节在哪一步变了」入手，别一上来怀疑源码编码**。
  - ⇒ 修法：装饰性分隔符用 ASCII（`" - "`），并加门禁「`list tau3` 的文本面必须是纯 ASCII」。
    ★ **门禁的范围要写准**：这个 CLI **本来就吐中文**（能力类目名是中文，`list categories` / `list evals`）
    ⇒ 立「整个 CLI 必须纯 ASCII」是**错的门禁**；正确的是「**这个面**是 ASCII」——
    它只带 id、档位、模型名和计数，**没有本地化内容** ⇒ 每个字符都可以是 ASCII，也必须是。
  - **⇒ 推广**：① **「输出里能不能放非 ASCII」是一个逐面（surface）的问题，不是逐程序的问题** ——
    内容（本地化名字）归平台编码，结构（分隔符、标签、键名）应当 ASCII；
    ② **门禁的前提要先核**：立一条门禁之前，先量一下现状（哪些面本来就吐非 ASCII），
    否则门禁会把**既有事实**判成缺陷；③ **`stdout.encoding` ≠ `file.encoding`** ——
    凡是要控制「程序吐什么字节」，认的是前者。

- **★ `SubagentPoolTest.submit_multipleConcurrently` 是已知的时序易红（第二次撞上，R420k）★
  - ⇒ **症状**：`expected: <4> but was: <3>`，挂在**第 126 行 `pool.completedCount()`**，
    而**不是**第 125 行的 `done.get()` ⇒ ★ **竞态不在任务里，在池的记账里**：
    任务体已经跑完（`done` 已加到 4、latch 已归零），但 `SubagentPool` 的完成计数**在 worker 返回之后才加**
    ⇒ 断言读到 3。⇒ 满载（整机有 daemon 在跑）时更容易撞上。
  - ⇒ **与本轮无关**：`SubagentPool` 与它的测试自 **R391**（许可证头那两个提交）起**没有功能改动**，
    本轮一行都不碰 `agent/`。⇒ 隔离复跑 **5/5 全绿**（19 例），整轮重跑即过。
  - ⇒ **既有记录**：R415 那轮已经栽过一次（AGENTS.md 里那条「构建第一次栽在 … 上」）。
    ⇒ **按既有约定**：helper 自动重试，如实记下，**不藏**。

- **★ 无 BOM 的 `.ps1` 会被 PowerShell 5.1 按 ANSI 码页读 ⇒ 脚本里的中文在到达程序之前就已经是乱码（R420k；实测）
  - ⇒ **症状**：提交信息写的是「R420k：tau3 的分层……」，落进 git 却成了「R420k锛歵au3 鐨勫垎灞€……」
    ⇒ **UTF-8 字节被当成 GBK 解码、再被编码成 UTF-8**（经典的「锛」＝「：」）。
  - ⇒ **根因不在 git，也不在编码参数**：那个 `.ps1` 是**无 BOM 的 UTF-8**，而 **PowerShell 5.1 读无 BOM 的脚本
    一律按 ANSI 码页（本机 = GBK）** ⇒ 脚本里的字面量在**解析时**就已经是乱码了 ⇒
    后面无论 git 怎么存，存的都已经是乱码。⇒ **历史提交全部正常**（那些脚本里没有中文）——
    **同一个脚本里"前几个 commit 好好的"不能证明这次的也没事**，判据是**这个文件里有没有非 ASCII**。
  - ⇒ **修法**：非 ASCII 不进 `.ps1` 字面量 ⇒ 用 Python 写成 **UTF-8 文件**，再
    `git commit -F <file>`（git 读文件**原始字节**，不经任何码页转换）⇒ 校验办法是
    **把 git 对象里的字节解出来，跟「我以为我写进去的那句」逐字比**（`git cat-file commit <sha>`）。
  - ⇒ **这是同一个家族的第三个实例**：① CLI 的 stdout 走 `stdout.encoding`（不是 `file.encoding`）；
    ② 计数脚本锚在日志级别上；③ **脚本文件自身的编码**。
    ⇒ **⇒ 推广**：① **「谁读这个字节」要一路问到底** —— 源码、脚本、提交信息、命令行参数、管道，
    **每一环都有自己的默认编码**；② **中文不入 shell 脚本**：写成 UTF-8 文件，用 `-F` / 显式 UTF-8 读；
    ③ **校验要针对字节，不是针对屏幕** —— 终端可能把对的显示成错的，也可能把错的显示成对的。

- **★ 「两处对不上就是其中一处过期了」这句话本身要有一道门禁 —— 否则它只是一句说法（R420k；实测）
  - ⇒ **对方的回信抓到了**：登记表的 §2.1 表头写着「与 §六 的分篇小结**逐篇一致**」，
    而 **§六 的小标题用的是另一个基数**（它把 §2.2 的「正文散落条目」也算进了分篇基数）
    ⇒ 有两篇因此**同一篇出现了两个数**（`agent-sandbox-isolation`：10 / 15；
    `task-decomposition`：14 / 24）⇒ 读者拿 §2.1 去核 §六 会看到差 5 / 差 10，
    **却查不出是哪一处过期** ⇒ **「逐篇一致」这句话当时是假的**。
  - ⇒ **根因不是某一处写错，是「自洽」只写在文档里、没有任何东西在算**：
    每一个数都是**手敲**的（§2.1 表、§2.2 表、§2.4 当前状态、§十 汇总、§六 的 12 个小标题
    —— **同一个数住五处**）⇒ **能算的数必须有一个东西在算它**。
  - ⇒ 修法两条：① **表头把 claim 限定到同一个基数**（写「条数（不含 §2.2 的正文散落条目）
    上逐篇一致」），**并把两个有第二基数的篇目写出来**；② **§六 的小标题点名它用的基数**
    （「条数 = §2.1 的 10 条 + §2.2 的 5 条」）⇒ **读者不必猜哪个数是哪个**。
  - ⇒ ★ **并把这道自洽检查提升成仓内门禁**：`scripts/check-blog-register-selfcheck.py`
    —— 它**重算每一个数**（§2.1 逐篇 → 小计 → §2.4 → §十 → §六 的标题逐篇对账），
    **并且要求「有 §2.2 条目的那篇必须点名两个基数，没有的不许提 §2.2」**
    ⇒ **同一篇再悄悄长出第二个数，门禁会红**。
    ★ **反向验过三次会咬**（各自只被那一条断言抓到）：去掉一个标题的基数点名 ⇒ 红；
    改小计一个数 ⇒ 红；去掉表头的限定 ⇒ 红。⇒ 三次都按字节还原。
  - ⇒ **⇒ 推广**：① **「同一个数住在几处」要先数出来** —— 住五处而没有任何东西在算它，
    那是**五个**会漂的数，不是一个；② **文档里写「两处对不上就是一处过期」时，
    必须先有一道门禁在盯那两处**；③ **口径不同不是错，是读者看不见** ⇒
    **要么把 claim 限定到同一个口径，要么让每处都点名自己用的口径**（本轮两条都做了）。
- **★ 一个写完的组件、零生产导入方 —— 先问「同一件事的第二份拷贝是不是活的」，再问「这个能力缺不缺」（R439 / 波次 60、R440 / 波次 61；实测）
  - ⇒ **症状**：桌面端一批组件写好了、有样式、有测试，**而用户从来没看见过它们** ——
    因为同一件事的第二份拷贝就挂在生产界面上（`pages/SettingsPage.tsx` 有自己的预设 UI、
    `pages/TrashPage.tsx` 有自己的回收站列表、设置页自己 `useWorkflowList()` 读工作流）
    ⇒ ★ **它们不是「能力缺失」，是「重复品」** ⇒ ★ **删之前必须量过「第二实现真的在跑」**
    （**删死代码 ≠ 补上能力**）。
  - ⇒ ★ **判据是「可达」，不是「被导入」** —— 两条理由：
    ① **要传递**：只被**另一个死文件**导入的文件同样是死的 ⇒ 判据是**从入口出发的可达闭包**；
    ② **import ≠ 使用**：`LeftPanel.tsx` 曾有两行
    `import { ProjectList as _ProjectListUnused } from './ProjectList';`
    —— ★ **那是一个「假装被用」的导入**（名字带下划线前缀、正文里一次也没出现）
    ⇒ 按「被导入」判它是活的，按「可达」判它是死的 ⇒ **一条边只有在被导入的名字
    真的在代码里出现过时才算数**（注释先剥掉 —— 注释里提到一个名字不构成使用）。
  - ⇒ ★★ **最刺眼的一类假导入：它的存在理由是「让一条测试继续通过」** —— 那两行导入
    的注释写得很直白：留着它们是因为 `LeftPanelWire.test.tsx` 要 regex 匹配到那些名字
    ⇒ ⇒ **一个为了留住测试而存在的导入不是接线** ⇒ R440 把它们删了、把组件删了，
    并把那条 pin 改成「**钉在跑的那一份**」+「**那一份不在了**」。
  - ⇒ ★ **「重复品 / 能力缺失 / 局部缺失」要分三堆，不能一刀切地删** —— 波次 61 量出的十八个里：
    七个是**重复品**（每一件都有活着的第二份实现）⇒ 删；
    五个是**能力缺失**（桌面端根本没有第二份，删了就是丢东西）⇒ 留；
    六个是**局部缺失**（主体是重复品，但这几块别处没有）⇒ 留，逐条裁定。
    ★ **最典型的陷阱**：`permissions/GrantsList` 看着像重复品，可**授权过滤器只在那里面被用**
    （`filter.scope` / `filter.decision` / `filter.category` / `filter.query`），
    而活着的设置页授权列表**一个过滤都没有** ⇒ 删它是**丢能力** ⇒ 先接线再删。
  - ⇒ ★ **删样式表之前先量它有没有被加载过**：`TaskList.css` 在生产里**从未被加载**
    （只有那个死组件引它），而它定义的 `task-status-*` 类另有 `TaskSummary.css` / `Header.css`
    定义 ⇒ 删它不丢样式；`chat.css` 是与活着的 `ToolCallCard` **共用**的 ⇒ 只摘掉
    那两段死规则（`file-diff-card-*` / `plan-card-*`），不能整份删。
  - ⇒ ★ **门禁**：`scripts/check-desktop-reachability.py` —— `src/components/**` 里每个文件
    都必须从入口可达；已登记的缺口照实报出但不让门禁翻红（`KNOWN_UNREACHABLE` 是**唯一一份拷贝**，
    登记文档指向它）⇒ 波次 61 之后名单 18 → 11 ⇒ 新的不可达文件照样红。
  - ⇒ ★ **同轮修掉的一个量具缺陷**：桌面端 RPC 面门禁取 `RpcMethod` union 用的是
    **朴素的引号配对** ⇒ **union 体里一行注释就能把解析带偏**（注释里的撇号让后面的成员
    全被吞进垃圾串）⇒ ★ **门禁坏掉时，它报出来的方向是任意的**（既可能「多了」也可能「少了」）
    ⇒ 那次报的是「桌面调了、清单里没有」，读起来像产品缺陷 ⇒ 修法：**剥注释再取**
    + **门禁自己的一节量具自检**（在 union 体里塞一行带撇号、带分号的注释，解析结果必须一模一样）。
    ⇒ ★ **门禁自己的 docstring 是「小节号」的第二份拷贝** ⇒ 改小节时两处都要改
    （它写着「三条不变量」，实际九节，还漏了人工判的那一节）。
    ⇒ ★ **推论（跨仓）**：改上游会让**对方文章里引用的数**当场过期 ⇒ 由对方自己的门禁发现、
    由对方改；我方**不代管对方的文章**，只回信说清「哪两个数、为什么变、真值是多少」。
- **★ 「死组件」有两种收法：删掉和接线 —— 而判据是「数据在不在」（R443 / 波次 64；实测）
  - ⇒ **最后三个零渲染点组件没有一个是删的**：授权过滤器（数据全在，`Grant` + `useGrantsList` 都活着，只是活着的设置页一个过滤都没有 ⇒ 接进活着的设置页）、授权列表（活着的 `PermissionsTab` 渲染同样的行 ⇒ 重复品，删）、会话行（守护进程从 R270 起就在每一行填 `lastAgentEvent`，活列表就是不渲染 ⇒ 那两行搬进活着的行）
  - ⇒ ★ **「组件是死的」不等于「它承诺的能力没有实现」** —— 要问的是**它背后的数据有没有**：数据在而渲染器不在 ⇒ 接线；数据也不在 ⇒ 才是纸面能力
  - ⇒ ★ **接线的位置很谨慎**：列表把行渲染**两遍**（虚拟路径 + 普通 `<ul>` 兜底）⇒ 那两行写两遍就是真相写两遍 ⇒ 抄 `SessionRenameButton` 的先例，交互只写一份，两条路径都渲染它
  - ⇒ ★ **渲染器还要跟行高对齐**：虚拟列表**先定高再渲染** ⇒ 「画几行」与「要多高」必须是**同一个函数**的两份投影，否则行会被裁掉
  - ⇒ ★ **匹配规则要住在控件旁边**：过滤规则原本在死组件里（页面渲染它 ⇒ 规则得跟着搬到控件模块 `matchesGrantFilter`），否则页面会带着第二份拷贝
  - ⇒ ★ **pin 要问活问题**：「这个文件存在吗」分不出活组件与死组件（死文件的 pin 也是绿的）⇒ 改成「活代码里有没有渲染它」
  - ⇒ ★ **门禁名单可以清空**：18 → 11 → 3 → 0 ⇒ 规则变成**无条件**（每个 `src/components/**` 文件都必须从入口可达）⇒ ★ **名单就是死代码的藏身处**，名单里每一条都是一句没人兑现的承诺
- **★ 「一份没人 import 的样式表」不是「共享的样式表」，是「死的样式表」—— 而它定义的类可能仍是**活的**类（R442 / 波次 63；实测）
  - ⇒ **症状**：`components/chat/chat.css` 里装着**活着的** `SubagentSpawnCard` 的样式，而那张卡片（后台子 agent 启动时聊天里渲染的那张）**一直是没样式的** —— 因为**全树没有任何文件 import 那份 CSS**（没有 `import './chat.css'`，也没有 `@import`）⇒ ★ **样式表死掉，不等于它定义的类也死掉**。
  - ⇒ ★★ **「删样式表前先量它有没有被加载过」要问两个问题**：① **有没有人 import 它**（它是不是死的）；② **它定义的类有没有活着的使用者**（它是不是替一个活组件扛着样式）。⇒ **只问第一个问题会删掉活组件的样式；只问第二个会留下死样式。**
  - ⇒ ★ **上一波的登记可能就是靠「只问了一个问题」写错的**：本仓上一波写的是「chat.css 与活着的 ToolCallCard 共用」—— **两句都错**（它跟谁都不共用；那张卡也不活）⇒ ⇒ **登记里的断言也要回源核**，跟代码里的断言一样。
  - ⇒ ★ **判据不是「组件像不像重复品」，是「它背后的数据有没有」** —— 本轮十一个组件里，八个的死因是三种：**活的那份是 markdown 渲染器**（卡片 UI 已被替换）/ **数据源不存在**（`SummaryBlock.fallback` 没有生产者；主题 RPC 已撤下）/ **仓里自己已经否决过**（一条反向 pin 写着它不许挂载；30s 阈值是用户拍过板的 60s）。
  - ⇒ ★ **删死组件 ≠ 删掉它的承诺**：八个组件删掉的是**零渲染点**，但每个都带着一条承诺 ⇒ 承诺要么补上，要么**登记成缺口**（本轮登记为 B45 的六条）⇒ **否则承诺会跟着文件一起消失**。
  - ⇒ ★ **「测试钉的到底是什么」要问**：它 **import 那个组件了吗**？本轮有两条用例（`stress10h.test.tsx` 的 TokenChart 与 SummaryFooter 两条）**各自在本地重写了一遍算法再断言自己那份** ⇒ 「把组件删了它们照样绿」⇒ ⇒ **一个只断言自己副本的用例，钉不到任何东西** ⇒ 组件删了，用例也该删。
- **★ 「登记了一个符号」不等于「登记了那一块」（R441 / 波次 62；实测）
  - ⇒ **症状**：公开面清单登记了 tau3 分层的**符号**（`Tau3Subset#tieringStatus`）与**行的
    字段名**（`eval_tiering_fields`），却没登记**状态本身** —— `TieringStatus.State` 的三个状态名
    （`ATTESTED` / `UNATTESTED` / `STALE`）、`Cli.emitTau3` 写状态用的那两个 wire 键、
    以及**当前是哪一个状态** ⇒ 对方（评测篇）**逐字引用**了这三样 ⇒ 对方 diff 清单时看不到它们。
  - ⇒ ★ **那一块还有字段名、值、选项名** ⇒ 登记「一块」的判据是
    **「对方会引用这一块的哪些面」**，不是「我改过哪些符号」。
  - ⇒ ★ **同一个事实在两种拼写下各有一份** ⇒ 枚举常量名是大写、CLI 打印的是小写标签
    ⇒ 对方读到 JSON 看见标签、读源码看见常量 ⇒ **只登记一种 ⇒ 另一种成了没人被告知的事实**
    ⇒ 这一类登记成**映射**（名 → 标签），一份拷贝同时钉住两种拼写。
  - ⇒ ★ **抽取要选对对象**：同一个方法体里有**两类** `put`（状态自己的键 vs 行数组的键）
    ⇒ 门禁按「值来自哪个变量」选，不按「这个方法体里所有的 put」选 ⇒ 否则清单里会混进
    一个不属于这一类的键（第一版就是这么错的：把 `tasks` 也当成状态字段，门禁当场红）。
  - ⇒ ★ **当前状态是「推出来的」，不是「写下来的」** ⇒ 登记的是**出处能推出的那一个**
    （run id 从没被记过 ⇒ 恒为 `UNATTESTED`）⇒ 哪天有人真记了那次测量，清单的值必须跟着动
    ⇒ 门禁**问**它，而不是让它烂在那儿。
  - ⇒ ★ **反向验要精确**：十一项破坏，**每一项都只让那一条断言变红** ⇒ **多红一条**就说明
    还有别的断言在空转 ⇒ 「该红的那条红了」不够，还要「**别的都没红**」。
- **★ 「可达（import 图）」≠ 「会被渲染（条件恒真）」—— 两问，缺一不可（R444 / 波次 65；实测）
  - ⇒ **症状**：桌面端 `components/consent/ConsentModal.tsx` 被 `App.tsx` import ⇒ **可达性门禁是绿的**
    ⇒ 但它的渲染条件（`consentRequestId` 指向某个待处理请求）**永远不成立**（那个 id 只被设成 `null`）
    ⇒ **它从不渲染** ⇒ 波次 63 的登记里那句「活的那份是 ConsentModal」是**错的**。
  - ⇒ ★ **门禁问的 import 问题 ≠ 渲染问题**：`check-desktop-reachability.py` 问「入口能到达这个文件吗」，
    **到得了不等于会显示** ⇒ 一个「可达但条件恒假」的组件能骗过可达性门禁。
  - ⇒ ★ **判据**：组件「活着」要问**两遍** —— ① **有人 import 它吗** ② **它的渲染条件成立吗**。
    TUI 侧三个同意组件（`ConsentPrompt.tsx` / `PermissionModal.tsx` / `components/consent/ConsentModal.tsx`）
    连①都过不了（**不在入口的 import 图里**）⇒ 用 `reachability.mjs` 的**可达集合**量，别靠「谁 import 它」
    （两个 `_t7_14_*` 测试辅助文件 import 着那个死组件）。
  - ⇒ ★ **接线上线（wire）之前先问「谁在渲染这一块」**：本轮的「为什么有风险」解释，本能地接到了
    `ConsentModal`（它恰好有个 `matchedRules` 字段）⇒ 而**真正在渲染的是** `PermissionPromptBanner`
    与 `PermissionList`（桌面端）、`Scrollback.tsx` 的 `PermissionCard`（TUI 端）。
  - ⇒ ★ **「三种状态」不是「两种」**：字段**不存在**（没人分类过）/ **存在但为空**（分类了、没命中规则 —— 这本身是答案）/
    **存在且非空**（命中了）⇒ 渲染器必须能分开前两种 ⇒ 把它**写进协议**（缺失就是缺失，空就是空），
    别在渲染端把「缺失」当成「空」。
  - ⇒ ★ **pin 数「入口个数」会随包装层增长而变红**：`askPermission*` 入口每多一样要随提问走的信息就多一层
    （R388m 的 deadline、R444 的规则表 verdict）⇒ 门禁改问**不变量**：「有且只有一个方法可以**发布**这次提问」
    ＋「每个包装层都要委派」⇒ 下一个包装层不会让门禁无端变红。
  - ⇒ ★ **两套分类器并存时，统一它是一个「决定」不是一次重构**：活着的 `classifyRisk` 对**任何** `bash` 都给 high，
    规则表给 `ls` / `curl` medium ⇒ 统一会**放宽** shell 规则 ⇒ 本波只把规则表的结论当**解释**送上 wire，
    **不带第二个风险等级**（渲染器看到的那个等级必须是**决定这次提问**的那个）。
- **★ 一个恒亮且永不兑现的信号，比没有信号更糟 —— 「假信号」和「缺信号」要分清（R446 / 波次 67；实测）
  - ⇒ **症状**：TUI 每一条助手消息后面都挂着 `⚠ auto-summary pending`，而它等的那个
    post-turn hook（`aethercode-tasks` 的 `engine/summary` 整包 ＋ `engine/core/SupervisorService`）
    **在守护进程的可达路径上为零** ⇒ 那行字**永远不会被兑现**，也永远不会消失。
  - ⇒ ★ **先量再判**：用 TUI **自己的** `splitAssistantMessage`（从签入源码编译，不重写一遍）
    跑守护进程真实录到的助手消息（`doc/round-notes/results.jsonl`）：**9 条真实助手消息，
    0 条含 `## Summary`，9 条全走「没有摘要」那条分支** ⇒ 对照组（真带该标题的消息）解析正常
    ⇒ **量具没坏，是真的没有摘要可找** ⇒ ⇒ 「这里有 bug」这个判断本身要拿数据说话。
  - ⇒ ★ **删死组件 ≠ 删掉它的承诺**：约定没了 ⇒ 那条「本轮没有摘要」的承诺也**没有实现**
    ⇒ 要么补上，要么**登记成缺口**（本轮登记为 B45 #2「部分修」），不能让它跟着文件一起消失。
  - ⇒ ★ **「本轮没有摘要」在活路径上不可判定**：守护进程要的是**散文**摘要
    （`AetherCodeAgent.defaultSystemPromptFragment` 的「End with a one-paragraph summary」），
    而且**只在规划流程里**要 ⇒ 没有可机检的标记 ⇒ 客户端只能**猜** ⇒ 一个没有生产者的猜测恒为真
    ⇒ 正是本轮删掉的那行。
  - ⇒ ★ **真要补上需要三件同时到位**：① 守护进程侧**可判定**的摘要契约 ② wire 上的裁决字段
    ③ 两端渲染**守护进程的裁决**而不是各自猜 ⇒ 代价是**产品决定**（提示词标记 vs 守护进程自算），
    **实现侧不能替产品选** ⇒ ⇒ 登记成缺口，让下一轮带着事实来，而不是带着原始承诺来。
  - ⇒ ★ **守护进程侧「有没有生产者」必须按可达性判，不能按字面搜**：`engine/summary` 包里
    **字面上就含** `## Summary` ⇒ 按字面搜会判「有生产者」⇒ 门禁会放行一个假信号
    ⇒ 新建 `scripts/daemon-reachability.py`（Java 侧可达性量具，从守护进程入口
    `org.aethercode.cli.Main` 出发；边 ＝ import / 同包类型名 / 内联全限定名 / 反射字符串）
    ⇒ 它分**三集合**报告：守护进程路径上 357 / 只在别的产品上 272 / 谁都到不了 759。
  - ⇒ ★ **「死」与「不在守护进程路径上」是两回事**：reactor 里有 `aethercode-deepagents` /
    `aethercode-talon` / `aethercode-acp` 三个别的产品 ⇒ 只被它们够到的类**不是死代码**，
    只是**客户端够不到** ⇒ 判「死」要问对产品。
  - ⇒ ★ **门禁要问对对象**：新门禁 `scripts/check-tui-summary-contract.py` 的不变量是
    **「客户端只有守护进程真的产出这个标记，才允许探测它」** ⇒ 探测器 ＝ **消费**位置
    （正则字面量，或交给 `match` / `startsWith` / `includes` 的字符串），产出者 ＝ **发射**位置
    （`lines.push(...)` 之类）⇒ 两侧必须用**同一个模式**匹配（探测器写 `/^##\s+Summary/`、
    产出者写 `## Summary` ⇒ 拼写不一致就会漏判）。
  - ⇒ ★ **量具不能有「静默为空」的路径**：写门禁时客户端扫描函数里多了一个 `yield`
    ⇒ 变成**生成器** ⇒ `return out` 从不交出文件 ⇒ 门禁**什么都没扫**却**报绿**
    ⇒ ⇒ **「量不到」必须说「没量到」，不能报绿**（缺树现在是 exit 2 ＝ NOT MEASURED）
    ⇒ ★ **反向验就是抓这个的**：没有反向验的门禁会把真空报绿。
  - ⇒ ★ **反向验必须跑门禁自己的测量路径**（另写一份近似实现等于没验）⇒ 另一个真洞：
    全限定名正则把**方法名**一起吞了 ⇒ 活类被判死 ⇒ 丢掉尾部小写段。
  - ⇒ ★ **仓里提交「生成出来的测试夹具」是隐患**：`_t6_13_helpers.ts` / `_t7_03_shim.ts`
    是 R388d 旧式 shim 的残留，被提交进 `src/`，存在的唯一理由是「让某个测试在签入的树里有东西可 import」
    ⇒ 正是 `shim-compile.mjs` 的注释在警告的那种形状 ⇒ 本轮一并删掉。
  - ⇒ ★ **文档不得描述已删行为**：`docs/R389-tui-chat-column.md` 与本仓的 R389 那条都写了
    那个 footer ⇒ 改代码不改文档 ⇒ 文档会把已不存在的东西说成存在 ⇒ 同轮改掉。
- **★ 一个正则匹配符号「文本」的 source pin，会在它服务的 UI 被换掉之后继续把那个符号钉住**（R447 / 波次 68；实测）
  - ⇒ **症状**：桌面端 `MessageList.tsx` 导出**十七个**没人调用的符号（八个组件整个函数体就是 `return null`，九个辅助函数零调用点），`MessageList.css` 里另有 **207 条死规则**（114 个类，占整个文件 65%）⇒ 而那套卡片 UI 早在 R182 就被「扁平 markdown + 每块一个 `<details>`」换掉了。
  - ⇒ ★ **它们不是被产品留住的，是被测试留住的** —— 源码注释里写得很直白：留着是为了「让 `preparingCardR177` / `preparingCardR182` 的 source-pin 测试继续通过」⇒ ⇒ **pin 钉的是「名字」，不是「行为」** ⇒ 三个工具一致同意那个谎言：`tsc` 满意（符号确实导出了）、可达性门禁满意（文件确实可达）、测试满意（它匹配到了文本）。
  - ⇒ ★ **条件式 pin 是一个不能失败的 pin** —— 旧写法是「**如果**那条规则还在，它就不能裁剪」⇒ 规则删了它就永远绿 ⇒ 改成无条件（那些类**不许**出现在 CSS 里）。
  - ⇒ ★ **删死组件 ≠ 删掉它的承诺**：R205 记下过「模型正文 16px/1.8、思考流 15.5px/1.7」⇒ 那两个类（`.message-assistant .md-body` / `.step-text`）随卡片 UI 一起死了 ⇒ **而钉它们的 pin 还在匹配死名字** ⇒ **承诺悄悄失效，活的模型正文回落成 13px** ⇒ ⇒ **删死代码时要把承诺搬回活面**（现在落在 `.agent-block-body` 与 `.agent-block-think .agent-block-body` 上）。
  - ⇒ ★ **量具四次量错，都是自检抓到的**：
    - ① 死 CSS 普查靠**引号配对**从字符串字面量里取类名 ⇒ **JSX 文本里的一个撇号就把配对带偏** ⇒ 它把**活的** `.agent-block-body` 判成死的 ⇒ ★ **和仓里 R381 修过的 `ts-scan.mjs` 是同一个 bug** ⇒ 取名字一律用**整词搜索**，不做引号配对；
    - ② 清理脚本第一版把「要保留的文本」算成了「删掉**活**规则之后剩下的」⇒ 动画名是从**死规则**里收的 ⇒ 于是**四个活的 `@keyframes` 被删、唯一该留的死的一个留下** ⇒ ⇒ **工具必须自带自检**：每个动画名必须还有它的 `@keyframes`；可达的类不许被删。
    - ③ ★ **动态前缀不等于类名**：`id: \`step-${n}\`` 是**步骤 ID**，把 `step-` 当类前缀会让每条 `.step-*` 规则都「活着」⇒ **前缀只从 `className=` 表达式里收**。
    - ④ ★ ★ **一个「死祖先」带死整条后代链**：清理器原来的死规则判据是「**所有**类选择器都没人用」⇒ 而 `.message-assistant .message-role` 里 `.message-role` 是**活的**（用户气泡的「you」标签、压缩摘要的「compaction」标签）⇒ **规则被留下**，可 `.message-assistant` **哪儿都没渲染** ⇒ 这条复合选择器**永远匹配不上** ⇒ **规则在效果上是死的**。⇒ ⇒ **判一条规则的死活要按「选择器组里的每一条备选」分开判**：后代链里**任何一环死了，整条链就死了**；选择器组里**每一条备选都死了，整条规则才死**。⇒ 本仓由此补删了 1 条（⇒ 206 → **207**）。
  - ⇒ ★ ★ **登记里的数要从 diff 量，不要从工具的报告抄**：那一次登记写的是「106 条」，而工具自己那份 `w68_css_report.txt` 写的是「68 条」——**两个都是错的**，真正答案是 **207**（HEAD 295 条规则 → 工作区 89 条，另有 1 条新增）⇒ ★ **报告文件是对着文件的某个中间状态写的，工具修好之后它不会自动重算** ⇒ ⇒ **数「删掉了多少」要从 HEAD 与工作区的 diff 量**（并用**第二个独立解析器**交叉核对 ⇒ 本仓两个解析器都数出 295 / 89），**不能**引用工具留下的报告。★ 同一条纪律的另一个面：**注释也是要跟着改的** —— 规则删了，描述它的两段注释还在说「助手流渲染进 `.step-text`」⇒ **注释描述已删行为 = 第二份谎言**。
  - ⇒ ★ **新门禁** `scripts/check-desktop-dead-exports.py`：`src/components/**` 的每个导出都得有调用方（按调用点计、剥注释、定义行不算；4 例自检 + 2 项反向验；三态 0/1/2）⇒ ★ **门禁写的时候先抓到了它自己的两处洞**：自检把「定义不算调用点」写反了；`export { Foo }` 这种写法里**本地声明行**被当成了调用点（真跑起来会把这类符号永远判活）。
  - ⇒ ★ **推论（跨项目）**：**「这个符号还在」不等于「这个能力还在」** ⇒ 凡是 pin 用**文本匹配**钉一个符号，都要问一句：**这个 pin 钉的是行为，还是只是那个名字？**
- **★ 量一个「样式表里哪些规则是死的」这件事，四个洞全是静默的**（R448 / 波次 69；实测；跨项目通用）
  - ⇒ **洞 1：注释里的花括号会把一条规则劈成两半** —— 解析器找下一个 `{` 时**不知道注释的存在** ⇒ 散文里一句「本地的 `kbd {}` 块被删了」就**结束了前奏** ⇒ **注释本身被当成一条规则**，而**后面那条真规则被吞进了注释的「函数体」** ⇒ 后果有两个：**凭空造出一个类**（`.tsx`，出自 `atoms/Kbd.tsx`）+ **解析器看不见它刚吃掉的真规则** ⇒ ★ **解析一定要在「抹掉注释」的文本上做**（抹掉但**保长度**，这样跨度还能索引回原文）⇒ 这一条对**任何扫 CSS/HTML/XML 的解析器**都成立。
  - ⇒ **洞 2：一个「死祖先」带死整条后代链** —— 判据若是「**所有**类选择器都没人用 ⇒ 死」，那么 `.message-assistant .message-role` 里 `.message-role` 是**活的**（用户气泡的「you」标签）⇒ 规则被**留下**，而 `.message-assistant` **哪儿都没渲染** ⇒ **这条复合选择器永远匹配不上** ⇒ ★ **选择器组里的每条备选分开判**：后代链里**任何一环死了，整条链就死**；选择器组里**每条备选都死了，整条规则才死**。
  - ⇒ **洞 3：「动态前缀只从 `className=` 表达式里收」太窄** —— `AgentTasksPanel.topStatusClass` 返回 `` `agent-task-status agent-task-status-${s}` ``、`Kbd.tsx` 用 `[ 'kbd-atom', `kbd-atom-${size}` ]` ⇒ **两个活着的类族被判成死的** ⇒ ★ **前缀是「被洞（`${}`）接续的那个词」**，不是「className 表达式里的东西」⇒ ★ **但「任何带连字符的词都是前缀」又太粗**（一个字面类名 `task-summary-row` 会把整个 `task-summary-*` 族保活）⇒ ⇒ **粒度要正好**：**被洞接续的词**才是前缀，而**洞在前面**的模板（`` `${kind}-badge` ``）枚举不出名字 ⇒ 它贡献一个**形状**。
  - ⇒ **洞 4：模板套在另一个模板的洞里** —— `` `workflow-editor-steplist-item ${s.type ? `workflow-editor-steplist-${s.type}` : ''}` `` ⇒ **内层**那个才是生产者 ⇒ 扫描器**跳过了洞里的内容** ⇒ ⇒ **洞要递归扫**。
  - ⇒ ★ **「死规则」不总是垃圾**：本仓有三族是**故意留的**且文件里写明了（`.left-bottom`「槽位没了但规则留着」/ 旧纵向布局的 `.task-row` 等「留一个 release」/ Header 的两个并发药丸）⇒ ⇒ **门禁要带放行表，而且放行表要带过期自检**（每条写明**标记短语**；短语没了 ⇒ 条目**过期** ⇒ 门禁报出来）⇒ ★ **一个被忘记的例外比没有例外更糟**。
  - ⇒ ★ **「死规则」的分类有三种，后两种不能一起删**：**垃圾**（没人用也没人承诺）/ **保留**（有人明说留着）/ **承诺**（样式与注释都在说一个**从没被渲染的 UI**）⇒ 本仓第三种的例子：Header 的并发药丸（样式在、`store/index.ts` 的 `requestConcurrencyProfile` javadoc 说「Header 的那个药丸调它」、`SettingsPanel.tsx` 也这么说）⇒ **Header 根本没有那个药丸** ⇒ 真调用者是设置页的下拉框 ⇒ ⇒ **改对那两句注释**，并把「补上那个药丸」登记成缺口（**B50**）—— **承诺要么补上，要么登记成缺口**。
  - ⇒ ★ **推论（跨项目）**：**一份 CSS 里有两处写同一个类名，就是两份会漂的真相** —— 本仓 `Header.css` 与 `TaskSummary.css` 都声明了 `.task-status-*`（活的那份在 `Header.css`）⇒ 同一条纪律（**一份真相只能有一份拷贝**）在样式表里同样成立。
  - ⇒ ★ **新门禁** `scripts/check-desktop-dead-css.py`：不变量「**每个 CSS 规则要么有活着的类，要么在放行表里**」；13 例自检 + **四项**反向验（死规则必红 / 有调用方不得误报 / **注释里的花括号之后那条规则仍要看得见** / 放行表在没动过的树上不得报过期）—— ★ **反向验必须跑门禁自己的测量路径**（另写一份近似实现等于没验）。
- **★ 一封跨仓来信是「关于某个版本的主张」，不是「关于代码的主张」**（R449 / 波次 70；跨项目通用）
  - ⇒ 对方第 27 封信要求公开面清单补登 tau3 分层的 `TieringStatus` + 三个状态 + 六个常量 + 「哪两个槽是 null」⇒ ★ **按当前 HEAD 重核，五项里三项早已成立**（三个状态与当前状态是 R441 登记的）⇒ ⇒ **回源重核不是形式**。
  - ⇒ ★ **「登记符号」与「登记它所属的块」是两件事** —— `TieringStatus` 这个 record 的两个兄弟（`Tier` / `TieringProvenance`）在清单里，**装着状态块的那个 record 不在** ⇒ 一个块还有字段名、取值与选项名。
  - ⇒ ★ **一个事实有两个标识空间**：分层行在 wire 上的**字段名**（record 分量的 camelCase 访问器 `rolloutRunId`）与类上**声明的常量**（`ROLLOUT_RUN_ID`）—— **下游文档两种都可能逐字引用** ⇒ 登记了一个空间不等于登记了另一个。
  - ⇒ ★ **「空槽意味着什么」与「哪两个槽是空的」是两件事** —— 清单已经登记了推导出来的状态（`UNATTESTED`），但真正的开口是**那两个从没被记录的槽** ⇒ 新类目 `eval_tiering_empty_slots` **从源码推导**（初始化器是 `null` 的那些常量），**不写死** ⇒ 哪天有人真把测量记下来，清单必须跟着动。
  - ⇒ ★ **「有序」是按码点排，不是按名字读起来排** —— 清单里 `ROLLOUT_RUN_ID` 排在 `ROLLOUTS_PER_TASK` 前面，**那是人读起来的顺序**；而 `Collections.sort` 按 UTF-16 码位排（`_` = 0x5F > `S` = 0x53）⇒ **「看起来有序」的列表被排序门禁判红** ⇒ ⇒ **门禁抓到了作者自己**，这正是门禁该干的事（排序门禁若按「人读的顺序」实现，就永远抓不到这种错）。
  - ⇒ ★ **跨仓一致性的真值应当是一份机器可读的登记表** —— 对方的门禁读**本仓提交的**那份清单 ⇒ 所以「补登记」是本仓该做的事，**不需要对方再问一次**。
- **★（波次 71 / R450）测试文件里本地重写一遍实现再断言自己那份，等于没测产品**（跨项目通用）：
  - TUI 的 `t6-todo-board.test.mjs` 里 `summaryOf` / `sortTodos` / `clampFocus` 三例**在测试文件里定义了一份实现**（注释写着「Mirror the implementation in TodoBoard.tsx」）然后断言自己那份 ⇒ **产品函数坏了它照样绿**；而 `summaryOf` **一个产品调用点都没有**（宿主给面板的是 `todoSummary={null}`）⇒ ⇒ **一份只给测试自己看的测试，测的是测试自己 imagined 的产品**；
  - 同族：**助手产出扁平串、组件渲染分开的带样式节点** —— `formatAgentLabel` 那批助手产出 `「name (current, default)」`，组件渲染的是 `(default) (current)` 两个节点 ⇒ **十六个运行期用例断言的是用户从没见过的标签语法**；
  - ★ **测试里的「或」分支断言是空转的 pin**：`/export function dismissWithAction|dismissReconnect|dismissClose/` 命中一支就算过 ⇒ 两个**从不存在**的符号被断言存在 ⇒ ⇒ **pin 要问活问题**：一个断言要么命中**确切的**活对象，要么它什么也没断言；
  - ★ **门禁要放在它守的那一侧的套件里**：TUI 的死导出门禁在 `aethercode-tui/scripts/test/r450-dead-exports.test.mjs`，因为它要复用 TUI **自己的** `reachability.mjs` —— 第二份可达性实现就是第二份真相（R379 那份「九个可达组件」实际是七个加两个死的）；
  - ★ **放行是一份清单、不是一刀切**：十六个没人能打开的组件豁免（登记为 **B52**），且清单与实测对账 ⇒ 接线了一个 ⇒ 门禁报「豁免过期」。
- **★（波次 72 / R451）一句过去时夹在现在时描述中间，跨仓的读者会把它读成现在**（跨项目通用）：
  - `MemoryCompressionReporter` 的 javadoc 写着「the transcript side has twelve compression counters … **The memory side had NONE**」⇒ 对方第 40 封信据此判定「记忆侧压缩没有自己的计数器」，并要我们**登记成缺口** —— 而那三个计数器（`memoryCompressions` / `memoryModelSummaries` / `memoryTagOnlyFallbacks`）**R420r（B23）就有了**，上报缝、守护进程接线、清单登记全在 ⇒ ⇒ **对方读到的是我们自己的注释**，不是我们的实现；
  - ⇒ 病根不是措辞粗糙，是**时态与排版**：那句「had NONE」是**过去时**，却夹在一段**现在时**描述（"the transcript side has twelve …"）的中间 ⇒ 扫读的人只会带走现在时 ⇒ ⇒ **讲现状就写现状，历史另起一段并明写「当时」**；★ 顺带发现**同一个数的第二个错**：那句说 transcript 侧有 **twelve** 个压缩计数器 —— 实际是**十一个**（第十二个 `l3DedupHits` 是**执行器**的工具调用去重，不是 transcript 计数）⇒ 对方数出的「十二」也是从这句来的 ⇒ **一个注释里的数，会被两仓各抄一次**；
  - ⇒ **Lesson 1788 — javadoc 里讲历史要和讲现状分开排版；注释里的数会被两仓各抄一遍。**
- **★（波次 72 / R451）一个类自己的 javadoc 可以指向一条没人跑的实现**（跨项目通用）：
  - `MemoryRecall` 的类注释把「扫描 → 读 manifest → 打分 → 保留最多 5 个 → 读全文」写成 `Pipeline:` —— 而那条路（两个实例 `recall(...)` / `render(List<RecalledFile>)` / `RecalledFile` / `load` / `MAX_FILE_CHARS`）**零生产调用方**；引擎走的是 `candidates(...)` → `MemoryRanker.rank(...)` → `MemoryRanker.render(...)` ⇒ ⇒ **同一条排序规则有两份拷贝，能各说各话**；
  - ⇒ 根因不是「有人忘了删」：**测试把那五个成员养住了**（五个调用点全在测试里）⇒ ⇒ **删死代码时，测试不是判据** —— 要问的是「这个行为在**生产路径**上被钉住了吗」；★ 本轮的做法是**搬家而不是删测试**（五处调用点改走 `candidates` → `rank` → `pickFiles` → `promote`），而且**其中一条断言得改口径**（旧的 `hits.size() <= MAX_RECALL` 钉的是**池**的上限，统一路径从来没有那个上限 ⇒ 搬过去就是一条假断言）；
  - ⇒ **Lesson 1789 — 类注释里的「流程」是最容易过期的东西；而测试会把一条死路养住，所以删死代码要改测试的调用点，不是删测试。**
- **★（波次 72 / R451）名字级的「零调用方」量具在 Java 上不可用**（跨项目通用）：
  - 实测（1440 个 `src/main/java` 文件 / 4066 个 `public` 方法名）：**850 个**名字在 main 里除声明外一次都不出现 ⇒ 而绝大多数是 `@Override`、接口实现、record 访问器 ⇒ **假阳性压倒性** ⇒ ⇒ **不做这道门禁**（一道永远红的门禁比没有门禁更坏：它会训练大家忽略它）；
  - ⇒ Java 侧的死代码只能**按类逐个量**（本轮：一个类一个类地数生产调用方，再回头核那个类的 javadoc 指向谁）⇒ **TypeScript 侧那道门禁（`r450-dead-exports`）能成立，是因为 TS 没有隐式接口分派、而且那个目录小** ⇒ ⇒ **门禁的可信度取决于它的量法，不是取决于它的严格程度**；
  - ⇒ **Lesson 1790 — 量具坏了就报「量不出来」，不要用一道永远红的门禁代替测量。**
- **★（波次 73 / R452）「没人读的计数器」与「没人写的实现」是同一族病**（跨项目通用）：
  - 压缩计数器（R718 起）**发布了很久，一个渲染端都没读**：TUI 的 `/metrics` 把快照原样倒出来（`l5Compacts  0`，一个没有含义的数），桌面端的 `MetricsSnapshot` 一个都没声明，而 `MetricsCollector` 自己的注释承诺了一个**不存在的 UI**（「L1 offload saved 12K chars」/「L4 stripped 200 oldest」/「L5 summarised at 140K tokens」）⇒ ⇒ **三个句子写下的承诺，一个界面都没有**；
  - ⇒ ★ **「声明了没人读」与「键没人读」是同一条病** —— 桌面端面板**声明了十七个、只画了八个** ⇒ 「类型里有」不等于「界面里有」⇒ ⇒ 门禁把两条并成一条：**声明了就要画**；
  - ⇒ **修法**：新叶模块放在 **`src/` 而不是 `.tsx`**（⇒ Node 门禁能 import 真正上线的那一份，而不是重写一遍），三组各带一个**锚点键** —— 锚点不在 ⇒ **那一组是 `null`，不是一排 0**（「没量到」≠「量到是 0」，与 R419q 的保真探针同一条纪律）；
  - ⇒ **Lesson 1791 — 没人读的计数器与没人写的实现是同一族病；「声明了」不等于「画了」。**
- **★（波次 73 / R452）一份清单不要手抄：用两条互相独立的推导交叉核对**（跨项目通用）：
  - 「哪些键算压缩计数器」如果写成门禁里的一份清单 ⇒ 它迟早会漂，而**漂了没人知道**（因为门禁比的就是它自己）⇒ ⇒ 改用**两条独立推导**：**(A)** 字段声明的 javadoc 带压缩轮次标记（`R718` / `R719` / `R419q` / `R420r`）；**(B)** 被 `incL1` / `incL2` / … / `incFidelity` 这些方法累加的字段 ⇒ ⇒ 门禁断言**两者相等** ⇒ ⇒ **门禁里没有一份会漂的清单**，而其中一条推导坏了，另一条立刻发现它；
  - ⇒ **Lesson 1792 — 别手抄清单；让两条独立的推导互为对账。**
- **★（波次 73 / R452）量具的量法决定它的可信度**（跨项目通用）：
  - 新门禁第一版用**正则**找 `inc*` 方法体（`.*?\n    \}`）⇒ **被一个单行方法带偏**：`incToolRetry() { toolRetries.incrementAndGet(); }` 没有那个换行缩进的闭括号 ⇒ 它的方法体一路吞到**下一个**方法 ⇒ 于是那个方法的字段被记到了错误的主人名下（门禁把 `idleTurnsDetected` 当成了压缩计数器）⇒ ⇒ 改成**括号配对**；
  - ⇒ 推论：**「单行方法」是这类正则的经典杀手** —— 凡是「从一个方法的开括号找它的闭括号」的解析，都必须**配对**，不能靠行尾形状；
  - ⇒ **Lesson 1793 — 找方法体要括号配对；靠行尾形状找会被单行方法带偏。**
- **★（波次 73 / R452）「文件没有 U+FFFD」不等于「文件是对的」**（跨项目通用）：
  - 补丁脚本里写 `'{l5 === undefined ? \'\\u2014\' : …}'` —— Python 字符串里**两个反斜杠**会把转义**留成六个字符**（反斜杠 + `u2014`）⇒ 面板里显示的是字面的 `\u2014`，不是破折号 ⇒ ⇒ 文件**一个 U+FFFD 都没有**（它没坏），**但它是错的** ⇒ ⇒ 是**单元测试**抓到的，不是扫描器；
  - ⇒ 推论：**扫描 U+FFFD 只能证明「没有被咬坏」，不能证明「写对了」** ⇒ ⇒ **改写脚本之后要跑产品自己的测试**，而不是只跑扫描器；★ 同一批里还有一处：桌面端面板**声明了十七个、只画了八个** —— 那也是测试与门禁抓到的，不是扫描器；
  - ⇒ **Lesson 1794 — U+FFFD 扫描证明「没被咬坏」，不证明「写对了」；写完要跑产品自己的测试。**
- **★（波次 74 / R453）「上一代」的组件不会被产品留住，但会被测试留住**（跨项目通用）：
  - TUI 组件层有五个组件是**今天活着的面的上一代**：`UpdateAvailable` / `UpdateConfirm` / `UpdateProgress` 被活的 `components/UpdatePanel.tsx` + `src/updateInfo.ts` 取代，**那个活面板自己的文档小节就 titled「Why this is not `UpdateAvailable` / `UpdateConfirm` / `UpdateProgress`」**；`McpLogin` / `McpReconnect` 被活的 `components/McpViewer.tsx` 取代（`panelIntents.ts` 把三个哨兵都给了它）⇒ ⇒ **判据不是「像不像重复品」，是「活着的面上是不是已经有了」**（桌面端 B43 用的就是这一条）；
  - ⇒ **六个测试套件还在钉它们**（`t433-components` / `r196-updates` / `r196-mcp` / `r381-panel-keys` / `r374-mutate` / `t457-e2e-smoke`）⇒ ⇒ **只删组件不改测试，套件会红，而那看起来像「产品坏了」** ⇒ ⇒ 删死组件的清单里，**测试套件与产品代码是同一张清单**；
  - ⇒ ★ 顺带一条：`.gitignore` 忽略 `*.bak`，而漏进来的那个文件叫 `...r97i-bak` ⇒ **`-bak` 形式不在那个 glob 里** ⇒ ⇒ **忽略规则的形状与实际漏进来的形状必须是同一种**；
  - ⇒ **Lesson 1795 — 判据是「活着的面上是不是已经有了」；删死组件时，测试套件与产品代码是同一张清单。**
- **★（波次 74 / R453）注释里点名的组件也是承诺**（跨项目通用）：
  - `src/commands.ts` 写着宿主「用 `mcp/listServers` 取服务器列表」「打开 McpLogin 弹窗」「显示 UpdateConfirm 弹窗」—— **三处都在说一个不存在的宿主**：守护进程**根本没有 MCP RPC**（`mcp/listServers` / `mcp/login` / `mcp/reconnect` 一个都不服务），而更新面板是 `UpdatePanel.tsx`；
  - ⇒ **死组件至少还只是躺在树里，注释里的死组件会骗读者** ⇒ ⇒ 删组件的同一轮，**把点它的注释一起改掉**（本轮改成过去时：「R374 did not mount」→「R453 deleted all three」——★ **「没挂载」与「已删除」对读者是两件事**）；
  - ⇒ **Lesson 1796 — 注释里点名的组件是承诺；删组件要同轮改掉点它的注释，并说清是「没挂载」还是「已删除」。**
- **★（波次 74 / R453）文件名不匹配运行器的 include 模式，它就不是测试**（跨项目通用）：
  - `aethercode-desktop/src/store/toolCountBump.test.ts.r97i-bak` 是**被跟踪的备份文件**，而它是「`tool_use_start` 把每个查询的计数器 +1」这条守卫**唯一的拷贝** ⇒ 它**从来没有被跑过**（vitest 只收文件名以 `.test.ts` / `.spec.ts` **结尾**的文件）⇒ ⇒ 而且就算跑得起来，它驱动的是 store 里**并不存在**的缝（`__test_handleStreamEvent`），会退化成 `else expect(typeof store === "object")` ⇒ ⇒ **一个测不出任何东西的守卫，比没有守卫更坏**：它让人以为那件事有人管；
  - ⇒ 而且它断言的形状（`counters: { file, shell, search, agent, total }`）是**更早一轮**的 ⇒ 它**连编译都过不了** ⇒ ⇒ **三条独立的死因**；
  - ⇒ **修法不是删掉备份件了事**：那条行为**今天仍然活着**（`store/index.ts` 的 `tool_use_start` 分支）⇒ ⇒ **守卫要补成一个真跑的测试**（本轮 4 例，走 `rpc.__test_dispatchNotification` 这条生产同款路径，**没有软分支**），★ **反向验真跑过**：改坏自增 ⇒ 2 例变红 ⇒ 文件还原；
  - ⇒ **Lesson 1797 — 文件名不匹配运行器的 include 模式，它就是穿了 `.ts` 外衣的注释；守卫要么真跑，要么就不算守卫。**
- **★（波次 74 / R453）提交面要有一道「不许有备份件」的门禁**（跨项目通用）：
  - 一道只扫**源码目录**的门禁看不见备份件 —— 备份件**不是源码**，它在提交面里 ⇒ ⇒ 新门禁 `scripts/check-no-backup-artifacts.py` 量的是 **`git ls-files`**（= 会被提交的那些文件），判据是「**文件名以备份后缀结尾**」（`.bak` / `-bak` / `.orig` / `.rej` / `.old` / `.save` / `.swp` / `.swo` / `.tmp` / `.temp` / `~`）；
  - ⇒ ★ **判据必须是「结尾」不是「含有」** —— `WorkspaceBackup.java` 是**产品代码**（工作区备份），`patch_r85_store_mojibake.py` 只是**含 bak 三个字母** ⇒ 两条都进了自检的「不许误报」清单 ⇒ ⇒ **放行表按精确形状写，不按文件写**；
  - ⇒ ★ **反向验要跑门禁自己的测量路径**：用 `git add -N -f` 把一个探针塞进**索引**（提交面），再断言门禁报出了它、**且别的什么都没变**（拿暂存前的基线对账）⇒ ⇒ 探针必须 `-f`，因为 `.gitignore` 现在也忽略 `-bak` 了 —— **反向验要能穿过规则，才证明规则之外还有一道**；
  - ⇒ **Lesson 1798 — 备份件不在源码目录里，在提交面里；量它要读 `git ls-files`，判据要是「后缀」不是「含有」。**
- **★（波次 75 / R454）门禁失真的时候，它报出来的方向是任意的**（跨项目通用）：
  - `aethercode-tui/src/components/**` 里**六个已跟踪的 `_t*_helpers.ts`** 只是**一行 re-export**，它们唯一的作用是**让 R450 门禁的「有调用方」判据通过**（门禁把 `_` 前缀文件排除在「组件」之外，却**把它们留在「调用方」那张图里**）⇒ ⇒ **只删死组件不删 shim，豁免表看着仍然合理**；
  - ⇒ ★ **shim 一删，门禁立刻报出两个真的没有调用方的导出**（`PresetSelector.tsx` 的 `formatPresetLine` 与 `isValidPreset`）⇒ ⇒ **先量、再删、再处置**；
  - ⇒ ★ **门禁量错了对象时，它可以报「多了」也可以报「少了」** ⇒ 只看红/绿会把量具的错读成产品的问题 ⇒ **判据要问对对象**；
  - ⇒ **Lesson 1799 —— 门禁失真时它报出来的方向是任意的；先量、再删、再处置。**
- **★（波次 75 / R454）死文件里可能装着活着的注册表**（跨项目通用）：
  - `components/ToolCard.tsx` 的 `CATEGORY_ICON` / `CATEGORY_COLOR` 被**活的** `ChatBlocks.tsx` 导入，`components/NotificationSettings.tsx` 的 `WARNING_TOGGLES` 被**活的** `NotificationCenter.tsx` 导入 ⇒ ⇒ **文件是死的，数据是活的**；
  - ⇒ ★ **这样的文件不是「重复品」，是「放错位置的依赖」** ⇒ 直接删会把活面一起带走 ⇒ ⇒ **注册表搬进活着的叶模块**（`src/toolCategories.ts` / `src/notificationWarnings.ts`），**死组件才删**；
  - ⇒ ★ **承诺跟着数据走**：「每类不同 spinner」原本只有死组件在用 ⇒ 搬到叶模块后**接进活着的扁平行**（`ChatBlocks.tsx`），而不是跟着死组件一起消失；
  - ⇒ **Lesson 1800 —— 死文件里装着活注册表时，它是放错位置的依赖，不是重复品；先搬数据，再删文件。**
- **★（波次 75 / R454）「客户端校验」常常只是「服务端校验」的拷贝**（跨项目通用）：
  - `PresetSelector.tsx` 的 `isValidPreset` 声称是「`grants/setPreset` 参数的校验器」，而**守护进程自己校验**（`GrantHandlers.setPreset` 遇未知 preset 直接抛）⇒ 客户端那一份只能从自己的表里造出 `PresetId` ⇒ **它守的是一个客户端从不发的参数**；
  - ⇒ ★ **判据是「谁在真正守着这个值」** —— 守着的那一份是真的，另一份是拷贝；**拷贝不是保险，是漂移源**；
  - ⇒ **Lesson 1801 —— 客户端校验若与服务端校验重复，它是漂移源；先问「谁在真正守着这个值」。**
- **★（波次 75 / R454）注释里点名的「宿主提供的字段」要对着 wire 核**（跨项目通用）：
  - `GrantsManager.tsx` 说 `activePreset` 来自「`grants/list` 的 `activePreset` 字段」或「`grants/getActivePreset`」—— ⇒ **两者都不存在**（`grants/list` 只回 `{ grants: [...] }`；守护进程不服务 `grants/getActivePreset`）⇒ 「(current)」徽章**永远不会亮**；
  - ⇒ ★ **注释里写一个字段名，等于承诺「这个字段存在」** ⇒ **对着 wire 核，而不是对着注释核** ⇒ ★ **没有 wire 支撑的能力，登记成缺口，不编一个 wire**；
  - ⇒ **Lesson 1802 —— 注释里点名的字段与 RPC，要对着 wire 核；没有 wire 的能力登记成缺口，不编一个。**
- **★（波次 76 / R455）「同一个规则被抄成第二种语言，它就会读出另一个数」**（跨项目通用）：
  - 对方那篇技能文章里「描述原文合计」从 `20,738` 变成 `20,742`，**同一台机器、同一个样本** ⇒ 差 4 个字符；
  - ⇒ 回源核：**文章自己改过两轮**（`git log -S'20,742'` 逐个点名两个提交）⇒「文章没改」不成立；**样本一个字节都没动**（22 个 `SKILL.md` 的 mtime **全部 ≤ 2026-11-06**）⇒「样本变了」也不成立；
  - ⇒ 真正的成因是**对方把本仓的 frontmatter 解析规则用 Python 重写了一遍，抄漏了 `parseHeader` 末支的 `stripQuotes`** ⇒ **同一个样本被读出两个数**，而那个数被当成事实发了出去；
  - ⇒ ★ **改法不是「再核一遍」，是「让那个数只有一份来源」**：本仓新增 `SkillSampleMeasurement`，**用 `SkillRegistry` / `Frontmatter` 的真实实现**去量（连那个私有的 `escapeXml` 都是**反射调实现自己的** —— **重写它就是出事的那一步**）⇒ 外部不必再写第二份解析器；
  - ⇒ **Lesson 1803 —— 量具要「调用实现」，不要「按实现重写」；规则一旦被抄成第二份，它就会在某个样本上读出另一个数，而那个数会被当成事实发布。**
- **★（波次 76 / R455）别人说「状态变了 / 样本变了」时，先量「它到底变没变」**（跨项目通用）：
  - 判据是**文件级的证据**，不是印象：那次是**全部 `SKILL.md` 的 mtime**（一个字节都没动）；
  - ⇒ ★ **两个方向的错法长得一模一样**：说「文章变了」而文章没变，和说「文章没变」而文章变了 —— **报告上一模一样** ⇒ ⇒ **「对方说的那个前提」和「对方给的成因」要分开判**：成因说错 ≠ 位置说错；
  - ⇒ ★ **「文章有没有改过这个数」用 `git log -S'<串>'` 钉**，不要靠读；**「文件有没有被写过」用 mtime 钉**，不要靠印象；
  - ⇒ **Lesson 1804 —— 对方报「X 变了」时，先用文件级证据确认 X 变没变；确认不了就别改结论，只说「没量到」。**
- **★（波次 76 / R455）清掉残留 ≠ 堵住复发路径**（跨项目通用）：
  - 那一批技能残留是 **R234 的冒烟脚本用 `addSkill` 往真实技能目录写**留下的，而那个脚本**后来被删了** ⇒ 复发路径当时已经断了，但**谁也不知道它断过**；
  - ⇒ ★ **只清残留不堵路径，等于每跑一轮测试就再脏一次** ⇒ ⇒ **两节要一起管**：**§1 复发路径**（仓内脚本不得驱动写技能的 RPC；Java 测试调那个 API 必须用 `@TempDir` 且**不得解析出活目录**）+ **§2 残留数**（活的目录里残留数必须为 0）；
  - ⇒ ★ **判据要问对对象**：**「文里提过那个路径」不是「往那个路径写」** —— `SkillRegistryR210Test` 的 javadoc 与一条断言消息里都写着 `~/.aethercode/skills`，那是**在说明 API 的默认位置** ⇒ 门禁读**代码**（剥注释），不读文本；
  - ⇒ ★ **豁免必须可见且带过期自检**：清不掉的残留写进**精确字符串豁免表**（不按文件放行），豁免项一旦不在活目录里 ⇒ 门禁报「豁免过期」；
  - ⇒ **Lesson 1805 —— 清理与堵漏是两件事；清掉的残留要连同「谁还会再写它」一起处理，否则下一轮就白清。**
- **★（波次 77 / R456）可达性判据是四层，不是三层**（跨项目通用）：
  - **L1 构造点 / L2 调用点 / L3 从入口出发的可达性闭包 / L4 它被哪个界面组件渲染了**；
  - ⇒ ★ **L1–L3 都会把「用户点不到」说成「洞」** —— 「类在、方法名对、构造点有」在前三层都成立，**L4 才是那一格**（`SessionControl` 在生产代码里没有任何渲染点 ⇒ 它的三个按钮压根没有被挂载）⇒ ⇒ **同一件事实，两篇里有一篇更粗，而粗的那一篇在 L4 上看不出区别**；
  - ⇒ ★ **写「零生产调用方」之前先问「用户够得着吗」** —— 这两层是不同的失败，修法也不同；
  - ⇒ **Lesson 1806 —— 可达性是四层：构造点 / 调用点 / 可达性闭包 / 界面渲染点；前三层会把「用户点不到」误判成「洞」。**
- **★（波次 77 / R456）一条认真的读者能读错的承诺，本身就是缺陷**（跨项目通用）：
  - 公开面清单的 `scope` 承诺「闭集就发布全部」，而**例外**写在另一个字段（`scope_note_added_after_r420c`），**承诺不指向它** ⇒ ⇒ 对方读 `scope`、比发布面、发现差两个键 ⇒ **正确地**推出「这一类不是闭集」 ⇒ ⇒ **数据全是对的，读法却是错的**；
  - ⇒ ★ **修法不是「数据本来就对所以没事」**，是**承诺要把读者送到例外所在的地方**（承诺里点名那个字段）＋ **例外要点名到可机核的粒度**（散文里的「那两个会话侧探针」不是可机核的；要写键名）＋ **不要数**（数会漂）；
  - ⇒ ★ **配套判据**：**「对方读错了」与「对方读漏了」要分开** —— 读漏了说明**我方的文档没有把路指好**，那是我方的缺陷；
  - ⇒ **Lesson 1807 —— 承诺与例外分处两个字段时，承诺必须指向例外所在的字段；例外要点名到可机核的粒度，且不计数。**
- **★（波次 77 / R456）Jekyll（kramdown）的 smart quotes 会把散文里的 ASCII 直双引号渲染成中文弯引号**（跨项目通用，对方仓实测）：
  - ⇒ **一条含 ASCII 直双引号的断言串，在渲染后的页面上永远匹配不上** —— 无论那个串在不在页面上 ⇒ 那是一条**隐形的空转断言**：看起来在盯着什么，实际什么都没盯；
  - ⇒ ★ **判据**：断言串若要对着**渲染结果**匹配，串里就不能有会被 smart quotes 改写的直双引号；**代码块里的引号不算**（kramdown 不处理代码块内的引号）⇒ ⇒ **对着源码匹配的门禁不受这条影响**（本仓的门禁读的是源码，不是渲染页）；
  - ⇒ **Lesson 1808 —— 断言对着渲染页匹配时，串里不能含会被 smart quotes 改写的 ASCII 直双引号；否则那条断言是空转的。**
- **★（波次 78 / R457）一个恒假的守卫，比没有守卫更糟**（跨项目通用）：
  - 客户端把守护进程的答案当裸数组读，又用 `Array.isArray` 兜底 —— 而答案是**信封**（`{ tasks: [...], count: N }`）⇒ **兜底恒为假** ⇒ 那段永远空，**而且到处都不报错**（调用是成功的）⇒ ⇒ 「空」与「真的没有」长得一模一样；
  - ⇒ ★ **判据**：凡是「读一个可能换过形状的答案」的兜底，**先问它可能为假时会发生什么** —— 恒假的兜底把**形状不匹配**变成**静默的空**；真正的兜底应该**报出来**；
  - ⇒ ★ **配套**：**量形状的门禁才测得出来，量「调用出现过」的门禁测不出来** —— 本仓 `r37-sidebar.test.mjs` 断言「源码里出现过 `client.request("listTasks"`」，而**那条断言在「这一段永远显示不了任何一行」的时候是绿的**；
  - ⇒ **Lesson 1809 —— 恒假的守卫把形状不匹配变成静默的空；门禁要量形状，不能只量「调用出现过」。**
- **★（波次 78 / R457）知道正确形状的那个文件，就坐在猜错的那个文件旁边**（跨项目通用）：
  - ⇒ `line.ts` 里本来就有一个对的读者（它的信封键表写着 `projects`），而**同一个文件对同一个答案用两种读法**，其中一种恒失败 ⇒ ⇒ 「同一个文件里有两份真相」和「同一个规则写两遍」是**同一族病**；
  - ⇒ ★ **修法是把读者收口成一个模块**（两个渲染器都调它），**不是**在第二处也补一个判断；
  - ⇒ ★ **配套：客户端的词汇必须是守护进程的词汇** —— 第一版做了翻译（`completed`→`done`、`killed`→`cancelled`），**方向反了**：翻译是**第二套词汇**，而且会把「这一侧根本不认识守护进程那个值」**藏起来** ⇒ ⇒ 改成**显示端去学守护进程那个词**，而**被丢掉的字段必须点名**（不点名的「不展示」和「漏看」长得一样）；
  - ⇒ **Lesson 1810 —— 读者要收口成一个模块；翻译是第二套词汇，会把「不认识某个值」藏起来——显示端应当去学守护进程的词。**
- **★（波次 78 / R457）死组件的注释，描述的常常是一个不存在的宿主**（跨项目通用）：
  - ⇒ 「import 进来**以备后用**，宿主会按需挂上」是最常见的活法 —— 而那个 import 就是它活着的**唯一**理由（宿主从来没挂）；
  - ⇒ ★ **判据**：注释里说「宿主会 X」时，**X 要么发生过，要么就是一条承诺** —— 而承诺要么兑现，要么被登记成缺口，**不能靠一个 import 挂着**；
  - ⇒ ★ **配套两件事**：① 删组件之前先确认**活着的对应物**（本波四个死组件，每个都有一个活面在承载同一份规格）；② **死掉的 prop 也要一起走** —— 被解构却没人读的 prop 同样是承诺（`Scrollback` 的 `showWelcome`：R388h 换了设计，它还挂着）；
  - ⇒ **Lesson 1811 —— 「以备后用」的 import 不是活法；注释里「宿主会 X」要么发生过，要么登记成缺口；死 prop 与死组件一起走。**
- **★（波次 78 / R457）一条断言钉住的东西，可能正是缺陷本身；单向的词汇断言是半个誓约**（跨项目通用）：
  - ⇒ `r37-sidebar.test.mjs` 一直断言 `dispatch({ type: "setRecentTasks", tasks: list })` —— 那个 `list` 是**把答案当成裸数组**的那份读法，也就是本波修掉的那个缺陷 ⇒ 它一直绿着、看起来像覆盖，实际**主动抵抗修复**（修好之后它反而红了）；
  - ⇒ ★ **判据**：把一条断言的**字面内容**和它要保护的行为摆在一起看 —— 如果断言里出现的是**当前实现的形状**，而那个形状正是待修的那一处 ⇒ **它在钉缺陷，不是在钉行为**；⇒ 根因是**断言是在缺陷被修好之前写的**，写它的人看到的就是缺陷的样子 ⇒ **「现在的样子」被当成了「应该的样子」**；
  - ⇒ ★ **配套：词汇对齐的断言必须是双向的** —— 门禁只断「守护进程能发的每个状态都有字形」，于是**多出来的**五个守护进程**永远不会发**的词就隐形了（而多出来的那个词，恰恰是读者会相信的那个）⇒ ⇒ 凡是「A ⊆ B」这种断言，都要问一句「**多出来的那部分会怎样**」；
  - ⇒ ★ **同源的一条**：注释里**点名了一个不存在的符号**（新模块的 docstring 列了一张已经被删掉的翻译表）⇒ 那也是「承诺了一个不存在的机制」，与「门禁量了调用而不是形状」是同一种病 ⇒ **名字存在不等于东西存在**；
  - ⇒ **Lesson 1812 —— 断言可能在钉缺陷（当前实现的形状被当成了应该的样子）；词汇对齐必须双向断言；点名一个不存在的符号，同样是承诺一个不存在的机制。**
- **★（波次 78 / R457）登记了却不点名，读者就跟不到 —— 承诺兑现了，但它仍然是一个读者追不上的承诺**（跨项目通用）：
  - ⇒ 删掉四个死组件后，那一段写的是「那三条规格已被登记，不是编的」—— ★ **一条都没点名**：`task/attach` 的缺口在 **B20**，MCP 那条在 **B52 #1**，notification 那条在 **B52 #2** ⇒ ⇒ 读者在这一段里**无法**把那三条规格接到它们真正的条目上；
  - ⇒ ★ **判据**：说「已登记」的时候，**同一段里必须给出条目编号** —— 不是「在别处有」，而是「是 B20 / B52 #1 / B52 #2」；⇒ ★ 推广：**承诺所在的位置，和它兑现的位置之间，必须有一条读者能走的路** —— 只在兑现处记一笔，读者在承诺处是**断头的**；
  - ⇒ ★ **同族的一条**（本波第三处）：**注释点名了一个不存在的符号**（新模块的 docstring 列了一张已经被删掉的翻译表），与「门禁量了调用而不是形状」是同一种病 ⇒ **名字存在不等于东西存在**；
  - ⇒ **Lesson 1813 —— 说「已登记」必须给出条目编号：承诺所在处与兑现所在处之间，读者要有一条能走的路。**
- **★（波次 79 / R458）一份没人能打开的目录，就是一份没人能核对的目录；门禁量代码之前先剥注释**（跨项目通用）：
  - ⇒ 模型选择器没人能打开，而它显示的那份模型目录是**手抄**的（六个模型、上下文窗口、价格、能力徽章全是手打）—— 守护进程的行说的是 `context` / `inputPer1k` / `outputPer1k`，手抄那份说的是 `contextWindow` / `priceIn` / `priceOut`；守护进程**根本不发 capabilities**，那几个徽章是**客户端自己发明的**；tier 更是**从模型名猜出来的** ⇒ ⇒ ★ **手抄那份从来没跟守护进程对过账** —— 而它一直绿着，因为**没有任何一道门禁会打开那个组件**；
  - ⇒ ★ **推论**：**一份没人能打开的东西，就是一份没人能核对的东西** ⇒ 它可以错很多年而没有任何反馈 ⇒ ⇒ ★ **所以「接线」不只是「让用户能打开」**，接线的那一刻**才有资格**去核对它 ⇒ ⇒ ★ **而且门禁常常在钉那份拷贝**（本仓的 `phase-6-t6-12` 断言组件导出 `MODELS` 与 `contextWindow` / `priceIn` / `priceOut`）⇒ ⇒ ★ **改的时候要连门禁一起改指**，否则「修好了」会被判成「坏了」；
  - ⇒ ★ **门禁量代码之前先剥注释**：选择器自己的 docstring 解释了它**以前**带 `contextWindow` / `priceIn` / `priceOut` ⇒ 按原文匹配的门禁会把**那段解释**当成缺陷报出来 ⇒ ⇒ **源码形状的门禁要量代码，不要量散文**（仓里既有的规矩：javadoc 里的历史数字不算契约）；
  - ⇒ **Lesson 1814 —— 没人能打开的东西没人能核对，所以「接线」才有资格去核对它；改掉一份拷贝要连钉着它的门禁一起改；源码形状的门禁先剥注释再量。**
- **Lesson 1815 -- 一个文件里有两个事实时，「整份覆盖」的写手会各丢对方那一半；而丢的是哪一半，要靠两个写手互相测才看得出来**（2026-12-08，AetherCode 波次 80 / R459）
  - **形状**：策略文档（`<home>/.aethercode/permissions.json`）同时装**两件**事 —— 用户的「always allow」规则（`rules` 数组）与**选中的权限预设**（`preset` 键）。⇒ 两个写手各写**整份**文档 ⇒ 选预设的那个把 `rules` 抹掉，加规则的那个把 `preset` 抹掉 ⇒ ⇒ **两次都「成功」了**：文件还在，名字还在，`version` 还在，只是**另一半没了** ⇒ ⇒ ★ **用户看到的症状是「我设过 always allow，它怎么又要问我」** —— 而**两次写都返回成功**，所以日志里什么都没有。
  - ★ **最容易被当成「只写一个键」的写法**：`Files.writeString(file, "{\"version\":1,\"preset\":\"strict\"}\n")` —— 它读起来像写一个键，实际是**整份覆盖**。⇒ **判据**：凡是「写一个键」的调用，先问一句 —— **这份文档还有别的键吗？** 答案不是「没有」，那这次写就是一次删除。
  - ★ **修法不是小心，是形状**：一个文件里若有两个事实，**格式只能有一个地方知道**（本轮是 `PermissionDocument`），而两个写手都必须是**「保留另一半」**的形状（`writeRules` 保留 preset、`writePreset` 保留 rules），不能是「重建整份」。⇒ ⇒ **两个写手各测自己**是测不出来的（各自都通过）⇒ ⇒ **必须互相测**：写 A 再写 B，A 还在吗。⇒ 本轮那两条用例就是这个形状（`PermissionPresetsR459Test`）。
  - ★ **另一半的形状也要选对**：预设的规则**不写进文档的 rules 数组**，而是**每次应用时按 id 现算**（模板）⇒ ⇒ 这样「用户的规则」与「选中的预设」就是同一份文档里的两个事实，而不是两个写手抢一个文件 ⇒ ⇒ **换预设时旧预设的规则不会残留**（它们带一个标记，预设切换时按标记摘掉）⇒ ⇒ 用户自己的规则**永远不带那个标记**，所以**永远不会被摘掉**。
  - ★ **「写进文件了」不等于「有效果」**：那个 `preset` 键写进去了，**但没有任何地方读它** ⇒ 用户的选择是文件里的一行。⇒ ⇒ **判据**：一个写入点，要能指出**谁读它**；指不出来，它就是一次**只写不读**的假成功。⇒ ⇒ **本轮把它变成有效果的**：预设的模板规则被装进**活策略**（`swapPolicy`），于是「Apply」真的有效果，而不是只留了个痕。
  - ★ **客户端目录里的工具名可能一个都不存在** ⇒ 对账的尺要拿**产品的真名表**（`aethercode-tools` 里各工具的 `NAME` 常量），不能拿客户端自己那份当尺 —— 客户端自己那份正是待验物。⇒ ⇒ 本轮的门禁就是这么量的：目录里点名的每个工具，都必须在那张真名表里。⇒ ★ **同一门生病的下一间屋子**：R458 刚在模型目录上抓到过一次（手抄的 `contextWindow` / `priceIn`），R459 在**隔一轮之后的预设目录**上又抓到一次（手抄的 `fs.read`）⇒ ⇒ **同一个病会在相邻的表面上重复出现，所以每一处手抄目录都要单独对账**，不能因为「上一处已经改过了」就放过这一处。
  - ★ **附带**：注释里的**依赖方向**写错不是排版问题 —— 本轮 `GrantHandlers` 的 javadoc 说「aethercode-tasks 依赖 aethercode-protocol」，实际**正好相反** ⇒ ⇒ 而那个方向正是该类**用回调而不是用类型**的唯一理由 ⇒ ⇒ 信注释的读者会把本类「简化」成 reactor 环 ⇒ ⇒ **注释里写着的「为什么」必须与 pom 一致，否则它会指导人做错事**。
  - **适用面**：任何一份同时承载多个事实的文档（配置、状态、清单）；任何有多个写手的文件；任何「写进去就算成功」的写入点。

- **Lesson 1816 -- 两个组件绑同一批键，一次按键就做了两件事；量具要用那种语言自己的解析器，否则它报出来的方向是任意的**（2026-12-08，AetherCode 波次 80 / R459）
  - ★ **形状（一）**：授权面板里嵌着预设选择器，而选择器把「1/2/3」绑成「快速选第 n 个预设」、面板自己把「1-4」绑成「范围过滤」⇒ ⇒ **同一批键** ⇒ ⇒ Ink 把每次按键发给**每一个**挂载的 hook ⇒ ⇒ **按一次范围过滤，同时把一个权限预设应用了** ⇒ ⇒ ⇒ **一个过滤键改了权限姿态** —— 而用户看到的只是列表变窄了。
  - ⇒ **判据**：**一个界面里嵌套的子组件若也要绑键，键位必须不重叠** ⇒ 重叠的键不是「两个功能」，是「一次按键两件事」⇒ ⇒ ★ 而且「按数字选第 n 个」这个功能**本身就是在客户端声称一个数量**（目录有几项）⇒ ⇒ **目录一旦归守护进程，这个快捷键就没有依据了** ⇒ ⇒ 参照 R458 的模型选择器（另一份守护进程拥有的目录）：**没有数字快捷键**。
  - ★ **形状（二）：量具的语言要对** —— 新写的门禁拿 Java 味的「剥注释」扫描器去量 TypeScript ⇒ ⇒ **它不认识正则字面量** ⇒ ⇒ `line.ts` 里围栏正则的反引号被当成模板串开头 ⇒ ⇒ **吞掉两千行代码** ⇒ ⇒ 门禁报「line 渲染器没有调用 `grants/setPreset`」，而**那段代码就在那儿** ⇒ ⇒ ⇒ ★ **量错的门禁，报出来的方向是任意的**（可能说「多了」，也可能说「少了」）⇒ ⇒ **只看红绿，会把它读成产品的问题** ⇒ ⇒ ★ **判据**：量一种语言的源码形状，要么用**那种语言自己的解析器**（TypeScript 的 AST、Java 的扫描器），要么给自己的扫描器配**自检**（注入一个标点，测量结果必须逐条相等）。
  - ⇒ ★ **推论**：**门禁失真时，先怀疑量具，再怀疑产品** —— 而且这个顺序要**写进门禁文件里**，否则下一个人会把量具的 bug 当成产品的 bug 去「修」。
  - ⇒ ★ **附带**：**死路径上的一份拷贝，就是迟早有人会调的那一份** —— TUI 的 mock 里 `presets: Set<"permissive"|"cautious"|"strict">` 零调用方 ⇒ ⇒ **删掉，不是打补丁**；`src/rpc.ts` 的 `GrantsSetPresetParams` 把三个 id 写成类型联合 ⇒ ⇒ 改成不透明的 `string`（校验名字的是守护进程，它答 `unknown preset: …`）。
  - **适用面**：任何在同一界面里嵌套了多个会绑键的组件的地方；任何跨语言的门禁（拿一种语言的扫描器去量另一种语言）；任何「契约类型」里写着枚举值的地方。

- **Lesson 1817 -- 一个读数必须带它的取数时点；而那个基准只能有一份拷贝，其余地方只许**指向**它 —— 抄了三遍的地方，早晚有一遍是过期的**（2026-12-08，AetherCode 波次 81 / R460）
  - ★ **形状**：一份登记表把「当前的数」写在一处，可读这个数的地方有**三处**（表格表头 / 当前状态行 / 汇总行），每处都把**基准**抄了一遍 —— 基准是下游仓的当前提交（一个哈希）⇒ ⇒ **三份拷贝**；⇒ 而其中一份**已经过期四十轮**（那一栏写着四十轮之前的轮次，而**同一行后面**已经记到了那一轮）；⇒ ⇒ 而两处手写的「第 N 次重读」计数**互相打架**（一处 36、一处 47，而文档里那条链只记到 36 ⇒ 那个 47 **不可核**）。
  - ⇒ **判据（一）**：**读数是点时值** ⇒ 引用它必须带取数时点 —— 而取数时点常常**不止一个轴**（本例：标签来自对方的文章，判定对着自己的源码 ⇒ **两条轴**）⇒ ⇒ **只带一条轴就是半个坐标** ⇒ ⇒ 对方那封信里的「引用门禁输出还不够，还要写明取自哪一次输出」是对的，而且**先要照在自己的登记表上**。
  - ⇒ **判据（二）**：**同一个基准只能有一份拷贝**，别处**指向**它，不复制它 ⇒ ⇒ 复制出来的那几份**必然漂** ⇒ ⇒ 而**指向**（写「见 §2.1 表头」）不会漂 ⇒ ⇒ ★ **同一个数写两遍，它迟早会不一样** —— 这条老教训在**文档自己的元数据**上同样成立。
  - ⇒ **判据（三）**：**「不许过期」这种约束必须做成门禁**，靠人记得改，几十轮就忘了 ⇒ ⇒ 产品轴不许落后于登记表自己记到的最新一轮（那个轮次**现算**，不手写）⇒ ⇒ 而「现算」的那个源必须是**已经登记过的东西**（本例是 §7.2 里最大的轮次号）。
  - ⇒ ★ **附带（一）**：**两处计数打架时，不要挑一个信** —— 先问「**哪一处可核**」；不可核的那一处换成**可跳转的锚点**（指回那一段本身），而不是猜一个数填进去。
  - ⇒ ★ **附带（二）**：**表格的一行被拆成几个物理行，渲染出来就不是表格行** ⇒ 表格的最后一条登记，读的人看到的是两段散文 ⇒ ⇒ 门禁要查「**数据行不许跨物理行**」。
  - **适用面**：任何把「当前的数 / 当前的清单」写进文档的地方；任何跨仓对账的读数；任何登记表 / 清单 / 状态文档的表头。
  - ⇒ ★ **附带（三）**：**量具的尺子也会坏 —— 而它坏的方向是任意的** —— 本轮那道门禁数表格格子，它的尺子**无条件砍掉首尾两个元素**，而 **GFM 的首尾竖线都可选** ⇒ ⇒ 「行尾没竖线」的行被**少算一格** ⇒ ⇒ 门禁把它报成「这行比表头少一格」⇒ ⇒ 那是**尺子的错**，不是文档的错 ⇒ ⇒ ⇒ **只看红绿，会把尺子的错读成文档的错** ⇒ ⇒ **量具的第一条自检必须是「尺子本身对不对」**（本轮：首竖线可省、尾竖线可省，各测一次）。
  - ⇒ ★ **附带（四）**：**编号表的行号必须升序** —— 行号是**散文里引用的坐标**（「§7.2 第 79 条」）⇒ ⇒ 行序一乱，读者就不知道「哪一行」是哪一行 ⇒ ⇒ 而**新写的行插到旧行中间**（而不是追加到末尾）是很常见的手滑 ⇒ ⇒ 门禁要查升序（本轮两张表各查出三处错位）。
  - ⇒ ★ **附带（五）**：**少格与多格都要红，但理由不同** —— 多格 ⇒ **GFM 把多出来的格子整个丢掉**，那段字读者**从来看不见**；少格 ⇒ GFM 在**末尾**补空 ⇒ ⇒ 若这一行本是照**另一套列**写的，它的格子会**错位**（写着波次的那格落到「位置」列上）⇒ ⇒ ⇒ 判据：**每一行的格数必须与表头相等**，少的那一格要**显式写成空**（空格子是「没记」，错位是「记错了地方」）。
- **Lesson 1818 -- 一句话里写两个断言 ⇒ 按句测量的门禁会让一个断言的证据推翻另一个；跨物理行合并也会改掉句子边界（2026-12-08，AetherCode 波次 81 / R460）**
  - ★ **形状（一）**：一句里塞了两个断言 —— 「唯一的生产 `runDecayPass` 调用只传过 `force=false`」与「`force=true` 那一档也没有调用方」 —— 而门禁**按句**测量 ⇒ ⇒ 它把 `runDecayPass` 也拿去对「没有调用方」这一句核 ⇒ ⇒ 而**那句话本身就承认 `runDecayPass` 有生产调用方** ⇒ ⇒ 门禁于是报「与源码不符」，可源码是对的、文档也是对的 ⇒ ⇒ ⇒ **门禁红的那个断言，根本不是它量的那一个断言**。
  - ⇒ **判据（一）**：**一句只写一个断言** —— 门禁按句切，读者也按句读 ⇒ ⇒ 两个断言写在一句里，等于把它们的证据混在一个篮子里。
  - ★ **形状（二）**：**跨物理行合并会改掉句子边界** —— 登记表里有一行原本被拆成十三个物理行，其中一句断言独占一行 ⇒ 门禁量它时只看见那一行里的符号 ⇒ 合并之后（那一行本来就该是一行）句子变长，符号变多 ⇒ ⇒ 门禁**突然**红 ⇒ ⇒ 那不是产品坏了，是**边界变了**。
  - ⇒ **判据（二）**：★ **门禁红在一次「纯整理」的提交上，先问「是不是句子边界变了」** —— 合并被拆开的表格行、把两句话并成一句，都会改掉按句测量的结果 ⇒ ⇒ ⇒ **测量粒度（行 / 句 / 格）本身是一份契约** ⇒ 改粒度就要重跑那些按粒度测的门禁。
  - ★ **附带**：**修法是拆句，不是加白名单** —— 白名单是给「引文 + 订正」那种**确实不是现在时断言**的情形准备的；这里两个断言都是现在时的、只是被写成了一句 ⇒ ⇒ 白名单会把这个符号整篇跳过 ⇒ ⇒ **遮住的东西比它修好的多**。
- **Lesson 1819 -- 一个读数与一个哈希都必须有主人：归属错了，比没有归属更糟（2026-12-08，AetherCode 波次 82 / R461）**
  - ★ **形状**：对方报「你们那本 §2.1 记 23 / 11 / 100，而你们自己文章里同批 134 条合出来是 34 / 11 / 89 ⇒ **差 11 条** ⇒ 文章那一侧是对的，笔记落在后面」⇒ ⇒ ★ **回源核实：对方那句事实陈述为真，而「归属」是我方写错的** —— ① 我方仓里确实有一处写着「23 / 11 / 100」（R456 那段英文注记）；② **那个数是「我方」§2.1 在第二十六次重读（基线 `e613a98f`）时的值**，在我方自己的重读链上，被我方归成了「他们那本 §2.1」⇒ ⇒ ⇒ **对方照着读回来没有读错，错的是我方的归属** ⇒ ⇒ ⇒ **那个「差 11 条」从来不存在**（我方 §2.1 在对方所读的基线上就已经是 34 / 11 / 89 ⇒ **两轴逐条相等**）。
  - ⇒ **判据（一）**：★ **一个「当前的数」在文档里出现过很多次时，不带时点的那一次就是会被误引的那一次** ⇒ ⇒ 引用任何读数都要连**它那一次的基线**一起引用 ⇒ ⇒ ⇒ **读数不是值，是「值 + 时点」** ⇒ ⇒ 而**归属错了比没有归属更糟** —— 没有归属时读者会去查，有了错的归属读者会**照着错的走**（对方就是这么走的，而且**他们没有读错**）。
  - ⇒ **判据（二）**：★ **一个哈希也要有主人** —— 「对方仓 HEAD 是 X」里的 X 到底是**哪个仓**的提交？⇒ ⇒ **提交信息自己会说明它是哪个仓的**（`d90fca802237` 的信息是「把评测篇那张表里过期的方法名个数跟上上游」⇒ **对方仓**的）⇒ ⇒ ⇒ 同一轮里我方去**对方仓**里找「对方信里描述的那一轮」，而**那一轮在我方仓里** ⇒ ⇒ ⇒ **两个方向都错了 ⇒ ⇒ 那是同一个病**。
  - ⇒ ★ **判据（三）**：★ **跨仓对账时，先把「谁的那个数」这件事核到原文** —— 对方报来的事实**可能是真的**，错的只是**归属** ⇒ ⇒ ⇒ **回源核的时候要分三层**：① 那个数在**谁的仓**里？② 它在**那里**是什么身份（当前值 / 历史值 / 注释里的期望值）？③ 它**取自哪一次**输出？⇒ ⇒ ⇒ 只核第 ① 层就会把「对方读错了」说成结论，而真相是「对方读对了、我们写错了」。
  - ⇒ ★ **附带（一）**：★ **证伪对方之后，顺手测出来的东西往往比对方说的那件事更重要** —— 对方报的是「差 11 条」，而回源测出来的是「**这个差距根本不存在，两轴此刻相等**」⇒ ⇒ 后者才是能改掉记录的那一条。
  - ⇒ ★ **附带（二）**：★ **自己仓里那条结论也要一起订正** —— 我方 R456 把差距记成「差在他们那本笔记」，**方向错了** ⇒ ⇒ ⇒ **一份登记表的错误结论不会因为对方认了就好** ⇒ ⇒ ★ 而订正它的成本远低于让下一个读者再对一遍。
  - ⇒ ★ **附带（三）**：★ **别在登记里抄门禁的规则清单与条数** —— 抄一份就是第二份会漂的真相 ⇒ ⇒ **规则清单只在门禁文件里**（本轮把 R460 那条里抄的清单去掉了）。
  - ⇒ **适用面**：任何跨仓对账；任何「当前的数」在文档里出现很多次的场合；任何引用别人仓的提交 / 哈希 / 读数的地方。
- **Lesson 1820 -- 「历史值当现值」与「数错了」是两种病，治法不同；两边同时报同一个数，往往是同一个病而不是谁抄了谁（2026-12-08，AetherCode 波次 83 / R462）**
  - ★ **形状**：对方那封报公开面那几个数是 39 / 6，我方登记里写的是 36 / 3 ⇒ ⇒ **两个数都是真的** —— 39 / 6 是 R420r 那一刻（`a30179aa` 与 `33ccd889`）的真值，36 / 3 是 R420l 那一刻（`554edbb9`）的真值 ⇒ ⇒ ⇒ **两个都不是当前真值**（当前真值 48 / 15 / 2 / 1，发布面 50）⇒ ⇒ ⇒ ⇒ **谁也没算错，两边都把一个历史值当成了现值。**
  - ⇒ **判据（一）**：★ **先问「这个数属于哪一轮」，再问「这个数对不对」** —— 前者治的是主人，后者治的是算术 ⇒ ⇒ **一个数在文档里出现过很多次时，不带时点的那一次就是会被误引的那一次**（Lesson 1819 的同一件事的另一面）⇒ ⇒ ⇒ **「数错了」与「历史值当现值」看起来一样，但只有后者能靠「给主人」治好。**
  - ⇒ **判据（二）**：★ **两边同时把同一个历史值当成现值 —— 这不是巧合，是同一个病** ⇒ ⇒ **跨仓对账时看到「两边数一样」，别急着判「一方抄了另一方」，先问「那个数属于哪一轮」** ⇒ ⇒ ⇒ **「谁抄了谁」这个指控往往是这条线索里最贵的一段，而它常常是错的。**
  - ⇒ **判据（三）**：★ **「抽取器解析不了的东西」不许静默跳过** —— 清单与源码「两边一起漏掉一个键」的真触发条件，就是抽取器对解析不了的引用**跳过**（`if a in consts`）⇒ ⇒ ⇒ **跳过 ⇒ 门禁量到的那个数少了一个，而清单与源码一起少 ⇒ 双向核也发现不了** ⇒ ⇒ ⇒ **解析不了 ⇒ NOT MEASURED，不是绿。**
  - ⇒ ★ **附带（一）**：★ **尺子坏了先怀疑尺子** —— 本轮那道新门禁在开发中**连坏三次**：① 条件写反，只查表格行、把散文行跳过（而真正带读数的恰恰是散文）；② `round_before()` **写了却从没被调用** ⇒ 凡是「带轮次主人的历史读数」全被判成「没主人」；③ 反向验第三项的锚点无效 ⇒ ⇒ ⇒ **三处都是量具自己的缺陷，不是产品的** ⇒ ⇒ ⇒ **门禁失真时它报出来的方向是任意的**（可能报「多了」也可能报「少了」）⇒ ⇒ ⇒ ★ **所以每一道新门禁在「常规跑绿」之后还要问一句：它的每一条规则都被自己的反向验抓住了吗？** —— **没有反向验的规则，等于没有规则。**
  - ⇒ ★ **附带（二）**：★ **登记里的长链会退化成重复垃圾** —— 「⇒ ⇒ ⇒ ⇒」写长了以后，每一段都在重复上一段的结论，读的人必须自己把重点挑出来 ⇒ ⇒ ⇒ **写进登记的应该是「结论 + 证据坐标」，而**证据**本身交给门禁**（门禁能机械复算，散文不能）⇒ ⇒ ⇒ **一个登记行超过一屏，就该问「哪一句是结论、哪几句只是过程」。**
  - ⇒ **适用面**：任何跨仓对账；任何「抽取器 + 双向核」的清单机制；任何自己写门禁的人。
- **Lesson 1821 -- 「并集」与「超集」不是同义词，而收口成一份的规则多半是超集；收口带来的新增误伤必须被点名（2026-12-08，AetherCode 波次 84 / R463）**
  - ★ **形状**：对方来信问「凭据名规则的 javadoc 说自己是三份历史规则的并集，与实现一致吗？」⇒ ⇒ 回源核：**实现是「并集 ＋ 只有 hook 那份有的裸 `KEY` 规则」，而且全局生效** ⇒ ⇒ **规则严格严于并集** ⇒ ⇒ 而 javadoc 写的是「并集」⇒ ⇒ **差一个部件，而那一个部件正好是两处新增误伤的来源** —— 按「并集」去推，读者会推出相反的结论。
  - ⇒ **判据（一）**：★ **把几份历史实现收成一份的那类重构，收成的那份必然比每一份都严** ⇒ ⇒ **若你把收成后的规则写成「并集」，你就写错了它自己的性质** ⇒ ⇒ ⇒ **正确的说法是「每条历史规则的超集」**（本例：11 个标记是并集 ＋ 一条裸 `KEY` 规则 ＝ 超集）。
  - ⇒ **判据（二）**：★ **收口之后新增的误伤必须被点名** —— 收口把某一份**独有**的那条推广到所有路径 ⇒ ⇒ 那一条原来只在一条路径上 ⇒ ⇒ 推广到别的路径就是**新增误伤** ⇒ ⇒ **文档要写清「谁原来留、现在剔」**（本例：hook 路径原来留 `TOKENIZERS_PARALLELISM`；bash 路径原来留 `SSH_KEY`），否则读者按「并集」推就会推出相反的结论。
  - ⇒ **判据（三）**：★ **看到「每条命令重建一次」，先问「它重建是为了看到什么会变？」** —— `System.getenv` 读的是**进程环境**，而进程环境在 JVM 启动后**不可变** ⇒ ⇒ **重建读到的永远是同一个字符串** ⇒ ⇒ ⇒ 对方把那处重建读成「为了让环境变量改动即时生效」，**前提是错的** ⇒ ⇒ **对方提的问题，前提可能是错的** ⇒ ⇒ 而它担心的那个脚枪（“有人会把它缓存起来，于是环境变量改动不再即时生效”）**不成立** —— 根本没有环境变量改动可生效 ⇒ ⇒ ⇒ **把「为什么缓存是安全的」写进注释，比留着重建便宜。**
  - ⇒ ★ **附带（一）**：★ **描述类的东西也需要门禁** —— 散文不会被行为测试覆盖 ⇒ ⇒ 一句「这是并集」错了就是错了 ⇒ ⇒ **新门禁** `scripts/check-credential-names-claim.py`（已知的假说法**逐字**禁掉 ＋ 权威描述必须写明「超集」并点名规则的两个部件 ＋ **四项反向验**：把假说法放回去、把权威描述删掉，都必须红 ＋ **权威描述只看类 javadoc 那一段** —— 全文搜索会让字段注释替类注释顶班）。
  - ⇒ ★ **附带（二）**：★ **注释里承诺的逃逸阀要先核代码里有没有** —— bash 工具那行注释承诺「设 `AETHERCODE_BASH_DENYLIST=""` 就能关掉内置拒绝集」，而代码里**从来没有**那个开关（env var 只能**追加**规则）⇒ ⇒ **那是文档缺陷，不是回归** ⇒ ⇒ ⇒ **这种承诺比没有承诺更坏**（读者会以为有退路）⇒ ⇒ ★ 而「要不要给那个退路」是**安全决策**，不在「修文档」这一轮的范围内 ⇒ ⇒ ⇒ **订正它，但不实现它。**
  - ⇒ ★ **附带（三）**：★ **行为有测试钉住时，文档错的证据就在测试里** —— 本轮判断「该改文档还是该改实现」的依据不是直觉，是 `CredentialNamesR420sTest` 里那条 `assertTrue(CredentialNames.isCredentialName("SSH_KEY"))` ⇒ ⇒ ⇒ **改实现之前，先问「有没有一条断言正钉着现在的行为」。**
  - ⇒ **适用面**：任何把几份历史实现收成一份的重构；任何写着「这是并集 / 这是等价」的注释；任何每请求重建不变资源的代码。
- **Lesson 1822 -- 对方整封信的坐标可能停在旧刻度上；而「注释点名一个本仓已不存在的类」比「注释不调它」更重（2026-12-09，AetherCode 波次 85 / R464）**
  - ★ **形状（一）**：对方来信的**两个坐标都停在旧刻度** —— 它写「上游 HEAD = `017f18e3`（R420t）」⇒ 那是我方仓 R420t 那一刻；它写「我方博客 HEAD = `43864324`（第四十二轮）」⇒ `43864324` 是**对方自己仓**的提交，**落后其真实 HEAD 十六个提交** ⇒ ⇒ ⇒ 信里描述的标签改动**根本不在他们仓里**（对方仓工作区干净、无新提交）⇒ ⇒ ⇒ **它要我方登记往回挪的那一格，是在一套已经过期的坐标上算出来的。**
  - ⇒ ★ **判据（一）**：★ **回信第一件事是核「它的基线是谁的仓、是不是当前 HEAD」，而不是核「他说的那个数对不对」** ⇒ ⇒ ⇒ **一封信若基线是旧的，它报出的每个读数、每条建议都要重新落到当前 HEAD 上量一遍** ⇒ ⇒ ⇒ **旧坐标上的「差异」往往是假的差异**（本轮：对方要的 `14 | 2 | 3 | 9` 与 `26 / 12 / 96` 全部作废）。
  - ⇒ ★ **判据（二）**：★ **对方自己仓的门禁，在对方自己仓的真实 HEAD 上跑我方当前 HEAD —— 这是最强的一条对账证据** ⇒ ⇒ ⇒ **比任何一封来信都硬，因为它由对方自己的工具产出**（本轮：`tools/check_gap_items.py` 在对方真实 HEAD 上对着我方当前 HEAD 报「任务拆分篇 §4.10 条数 14 已修 3 部分修 3 未修 8」「合计 134 / 34 / 11 / 89」「逐篇读数与上游登记表 §2.1 一致（12 篇）」「GAP_ITEM_PROBLEMS=0」⇒ ⇒ ⇒ **它自己的读数与我方登记逐条相等 ⇒ ⇒ ⇒ ⇒ 两轴此刻相等，登记不该动**）。
  - ⇒ ★ **判据（三）**：★ **「注释点名一个不存在的类」比「注释不调它」更重** —— 不调它只是**没接线**（读者看得见）；点名一个本仓没有的类 ⇒ ⇒ ⇒ **读者会去找那个类，找不到 ⇒ ⇒ ⇒ 而且本仓历史从「Initial commit: AetherCode v0.2.65」开始** ⇒ ⇒ ⇒ **`git log --all -- '*PlanPanel*'` 无输出 ⇒ ⇒ ⇒ **那个类早于本仓历史 ⇒ ⇒ ⇒ **它连「曾经存在过」都无法在本仓证明 ⇒ ⇒ ⇒ ⇒ **所以 git 历史这把尺子量不到它** ⇒ ⇒ ⇒ ★ **别指望用历史证明「它曾经存在」** ⇒ ⇒ ⇒ **按事实订正（说这个类型不存在），不要写「曾经叫 X」** —— 那是一个无法在本仓验证的说法。
  - ⇒ ★ **判据（四）**：★ **通用「注释引用的类型必须存在」这条规则不可用** —— JDK 与三方类型噪声大；文档词汇表因文档里名字被截断而不可靠 ⇒ ⇒ ⇒ **落成三件套**：**精选假说法逐字禁掉** ＋ **权威描述必须写出真相**（`NO PRODUCTION CALLER` / `IS GONE` / `DOES NOT PRODUCE PLAN GRAPHS`）＋ **一条机械子检查**（说「零生产调用方」时，剥注释后的代码必须真的零引用）。
  - ⇒ ★ **附带（一）**：★ **禁「逐字假说法」时，连引用都不许留** ⇒ ⇒ ⇒ 否则「把假话抄进脚注」就能满足门禁 ⇒ ⇒ ⇒ ⇒ **所以我方这一轮的说明文字一律转述旧说法，绝不逐字引用** —— 否则门禁会被自己绕开。
  - ⇒ ★ **附带（二）**：★ **「零生产调用方」必须双向核** —— 注释说没有 ⇒ 代码（剥注释后）也必须没有 ⇒ ⇒ ⇒ 有人接线当天门禁变红 ⇒ ⇒ ⇒ **逼着描述与登记一起改**（这才是「描述为真」的可执行形态）。
  - ⇒ ★ **附带（三）**：★ **开发史标记会躲在模型/用户读得到的描述串里** —— 本轮 12 处（CLI `--help` 5 ＋ bash 工具 3 ＋ agent 工具 4）＋ 9 处 Java 日志串 ＋ **14 处桌面端 Rust 日志串** ⇒ ⇒ ⇒ **日志串也清**（否则「描述为真」只覆盖了一半的产品表面）⇒ ⇒ ⇒ **规则因此保持简单：扫生产源码的全部字符串字面量，无豁免机制**。
  - ⇒ ★ **附带（四）**：★ **「只量 Java」等于「只量了一半的产品」** —— 桌面端的 Rust 侧把日志写进**用户出问题时才会打开的那个文件**，TypeScript 侧带着桌面端与 TUI 的文案 ⇒ ⇒ ⇒ 一道声称「生产源码不许有开发史标记」的门禁，若只扫 Java，它声称的那件事就只做了一半 ⇒ ⇒ ⇒ ⇒ **「生产面」不是一个路径，是一个集合**（Java ＋ TypeScript ＋ Rust）⇒ ⇒ ⇒ 而 **Rust 的测试模块就住在生产文件里** ⇒ ⇒ ⇒ ⇒ 「生产源码」在 Rust 上 = **文件减去它的 `#[cfg(test)]` 模块** ⇒ ⇒ ⇒ ⇒ 那道门禁因此要把测试模块**整段挖掉**（保留偏移与行号），否则测试夹具里的字符串会冒充生产文案。
  - ⇒ ★ **附带（五）**：★ **量一种语言的源码形状，要么用那种语言自己的解析器，要么给自己的扫描器配自检** —— 本轮那门禁为 TypeScript / Rust 手写了扫描器 ⇒ ⇒ ⇒ 它**自带自检**（撇号、注释里的引号、正则里的引号、Rust 的生命周期 `'a`、裸串 `r#"..."#`、以及挖测试模块后行数与偏移不变）⇒ ⇒ ⇒ ⇒ ★ **并且它的读数被两个独立量具互证过**：门禁的扫描器与我另写的一次性探针，在同一批 Rust 文件上给出**同样的 14 处、同样位置** ⇒ ⇒ ⇒ ⇒ 这比「门禁自己说它对」硬。
  - ⇒ ★ **附带（六）**：★ **一道门禁的标记表只列一种语言，它就只看得见一种语言** —— 本轮那道门禁的标记表**当时只有英文**（`Prior round` 那一族）⇒ ⇒ ⇒ 而生产源码里还躺着 **27 条日志串 ＋ 1 条 model 可见的 system prompt** 带着**机翻过的中文开发史标记**（同一件事的另一种说法）⇒ ⇒ ⇒ ⇒ ⇒ **门禁是绿的，那 28 条串还在** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ★ **这是「量具声称的比它做的多」**：它写的是「生产源码的字符串字面量里不许有开发史标记」，而它只看得到一半的语言 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **修法两条**：① 标记表补上中文形式，**但保持紧** —— 「上一轮」在提示词里是**合法**用法，把它当标记会制造假阳性，而**假阳性比假阴性更贵**（它逼着人改对的地方）⇒ ⇒ ⇒ ② **清完要用第二个量具互证**：另写一支探针、用**另一份更宽的标记表**复扫 ⇒ 两支量具独立 agree 才算数（不是「门禁自己说自己对」）。
  - ⇒ **适用面**：任何跨仓对账；任何「注释/文档引用了一个类型」的地方；任何写着「零调用方 / 没接线」的类。
- **Lesson 1823 -- 「第三方按标记分组」要闭合，靠的不只是「有标记」，而是「标记必须为真」；而「恒为 0 的计数器」是「类在、机制没接上」那一族里最容易被漏掉的一类（2026-12-09，AetherCode 波次 86 / R465）**
  - ⇒ ★ **判据（一）**：★ **一个「按标记分组」的约定，要闭合就要求每个字段都带自己的标记** —— 对方那道门禁按「**字段自己**的注释缓冲里的第一个 `R\d+`」分组 ⇒ ⇒ ⇒ 继承分组注释**不算**（那要读散文，而散文正是最容易漂的一类分类）⇒ ⇒ ⇒ **本轮 41 个计数器里 29 个带标记、12 个没有** ⇒ ⇒ ⇒ ⇒ ⇒ **闭合的判据不是「有一批字段带标记」，而是「没有字段不带标记」**。
  - ⇒ ★ **判据（二）**：★ **标记必须为真 ⇒ 查不到出处时不要编轮次** —— 本轮：turn 层那 10 个的出处**可证**（`aethercode/docs/changelog/R77.md` 逐个列名了这十个）⇒ 标 `R77`；而 token 那 2 个的引入轮次**本仓查不到**（R77 的清单里没有它们，本仓第一个提交「Initial commit: AetherCode v0.2.65 (R250+7 complete)」里已经有了）⇒ ⇒ ⇒ ⇒ ⇒ **编一个轮次就是编一个事实** ⇒ ⇒ ⇒ ⇒ ⇒ **写「可证的最早刻度」**（本轮写的是「R250+7 基线」，并把这句理由写进注释）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **一个诚实的「基线 / 范围」标记，胜过一句编出来的「引入轮次」** —— 而对方门禁的分组只认第一个 `R\d+`，**基线同样能让它闭合**。
  - ⇒ ★ **判据（三）**：★ **写标记时顺手核「这个计数器到底有没有人加」** —— 本轮因此发现：那 12 个无标记计数器里，**有 5 个在生产源码里零调用点**（`inc*` 方法生产与测试都没有调用方，反射路径没有，唯一引用是 `snapshot()` 把它们读出来）⇒ ⇒ ⇒ ⇒ **它们以恒定的 0 发布在快照里，而名字却承诺着「工具重试了几次 / 权限问了几次 / 缓存命中了几次」** ⇒ ⇒ ⇒ ⇒ ⇒ **这是「类在、机制没接上」那一族里最容易被漏掉的一类**：类在、方法在、快照键在，**只有「谁加它」没人管** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ★ **同族的其它成员往往有接线后的继任者**（本轮：同一个缓存的命中数由 R718 的 `l3DedupHits` 在数；权限的自动批准分支由 R729 的 `permissionAutoApprovals` 在数）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **而那才是恒 0 的真正原因：不是没数，是数在另一个名字下**。
  - ⇒ ★ **判据（四）**：★ **「恒为 0」必须双向核，而且声明过期也是洞** —— 没有任何生产调用点的计数器**必须**声明（`NOT WIRED`）；已经接上的计数器**不许**留着过期声明 ⇒ ⇒ ⇒ **双向才闭合**：只查「没接线的有没有声明」会漏掉「接上了却还声明着没接」；只查后者会漏掉「没接线的假装自己活着」⇒ ⇒ ⇒ ⇒ ⇒ **而这个「过期声明」正是 R455 那道豁免表的同一族病**（豁免没人兑现 ⇒ 它就是个洞）。
  - ⇒ ★ **判据（五）**：★ **接错的计数器比不接更坏** —— 本轮**故意不接线**：`permissionAsks` 的真正提问点在**另一个模块的策略里**（流式执行器的 "Ask" 分支其实**不询问用户**，它是直接拒绝），`cacheMisses` 的未命中分支**根本不报告**，`toolRetries` 的重试路径在子 agent 派发与 SDK 重试助手里 ⇒ ⇒ ⇒ ⇒ ⇒ **三个都要先定语义** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ★ **「类在、机制没接上」不一定能在同一轮修好** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **把它变成「声明出来的状态」＋ 一道门禁，比「接个大概的」诚实得多** —— 一个接错但会动的计数器，会报出**没人能解释的数**，而那比一个明写着「未接线」的 0 更难查。
  - ⇒ ★ **判据（六）**：★ **「描述债」不止一种形状：不是标记词，而是「以内部编号开头」** —— 对方门禁数的正是这个形状（`R362: name of an agent from ...`），而我上一轮只清了「Prior round」那一种 ⇒ ⇒ ⇒ ⇒ ⇒ **一个门禁清掉一种形状，不代表这一族清了** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **清完要问「这一族还有几种形状」** —— 本轮补进去的就是第二种。
  - ⇒ ★ **判据（七）**：★ **同一种形状在两个面上性质不同，要靠结构量分开** —— 日志行里的轮次前缀**不是**描述债：日志的读者是**手里有仓库的开发者**，`R271: pgid group-kill unavailable` 是一条**精确指针**；而 R464 清掉的 `Prior round` 是**零信息**的 ⇒ ⇒ ⇒ ⇒ ⇒ **判据：一个字面量算日志行，当且仅当它所在的语句开了日志调用**（不是「看起来像日志」）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **而「内部工程注记」是第三类**：本仓**自己声明** `gapNote` 是内部的（TUI 的 `r362-panel-intents.test.mjs` 断言 gapNote **应当**引用发现它的轮次 —— 那是审计链）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ★ **这条差点被我清掉** —— 我先按「用户可见文案」把它当描述债，核到 TUI 的既有测试才发现它是审计链 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **清之前先问「仓库自己有没有已经声明过这一类」** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **门禁的例外必须引用仓库自己的声明，而不是门禁作者的品味**。
  - ⇒ ★ **判据（八）**：★ **每道新门禁都要报「每个面量到多少」** —— 本轮的门禁报「model 面 2294 个字面量、user 面 20694 个」⇒ ⇒ ⇒ **因为一个永远不匹配的面，等于一个「什么都没量却看着像量过了」的面** ⇒ ⇒ ⇒ ⇒ ⇒ ★ **而我自己写探针时正好踩了**：面清单用了**带前导斜杠**的前缀，而仓根文件的仓相对路径**没有前导斜杠** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **「搜不到」与「不存在」在报告上一模一样** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **所以「每面多少」不是装饰，是量具自证的一部分**。
  - ⇒ ★ **判据（九）**：★ **修一处漏，登记里也可能漏** —— 本轮发现自己 §7.2 第 112 行写「六项反向验」而 backlog 的 D 表第 84 行写「七项」、门禁真值是**七项** ⇒ ⇒ ⇒ ⇒ ⇒ **两份登记互相矛盾** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **同一份真相写两遍，它迟早会不一样** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **门禁是真相，登记抄它** —— 而这一格只有把两份登记**并排**看才会发现。
  - ⇒ **适用面**：任何「按标记 / 按前缀分组」的对外约定；任何计数器 / 指标 / 额度；任何「类在、机制没接上」的判定；任何多语言仓的源码级检查。
- **Lesson 1824 -- 「恒 0 的计数器」的下半段是「把语义定准再接线」；而接线的路上量到的，往往是「描述说 A、代码做 B」那种谎（2026-12-09，AetherCode 波次 87 / R466）**
  - ⇒ ★ **判据（一）**：★ **接线前先找「唯一知道真相的那一处」** —— 上一轮把三个语义问题明确留到下一轮（接线前必须先答），这一轮的答案是：三个**都能定** ⇒ ⇒ ⇒ 因为**每一族里都有一个唯一入口**（`permissionAsks` 的唯一提问点是策略的 `resolveAsk` —— ask 规则 / DEFAULT / ASK_BEFORE_TOOL / PLAN / ACCEPT_EDITS / ACCEPT_TASK 全部汇到那一处；`cacheMisses` 的唯一查询点是执行器那处缓存查找；`toolRetries` 的唯一重试点是 `spawn_agent` 的多步派发包装）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ★ **所以「这个数该由谁加」之前先问「真相只在谁手里」** —— 前者有多个答案（谁方便谁加），后者只有一个（只有那一处知道）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **而找这个入口的过程本身就是一轮勘测**（本轮就是靠它撞见了下一条）。
  - ⇒ ★ **判据（二）**：★ **一个恒 0 的原始计数器，往往是另一个恒 0 的派生仪表的根** —— 本轮 `cacheHitRate` 恒为 0.0，**根不在比率的算法，在分母从来没有过**（未命中那条分支此前什么都不报）⇒ ⇒ ⇒ ⇒ **检查一个派生值，要先看它的分母有没有接线，再看分子** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **而「一个看起来像测量值的常数」比「一个没有的数」更坏** —— 读者会拿它当读数。
  - ⇒ ★ **判据（三）**：★ **规则 A 抓不到的洞，规则 B 才抓得到 —— 「允许声明」不等于「已经接上」** —— 「死计数器必须声明自己死了」这条规则**允许**死计数器存在 ⇒ ⇒ ⇒ ⇒ ⇒ **一个「声明了自己死了」的计数器落在已发布的比率里 ⇒ 那个比率仍然是常数** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ★ **所以「声明」不能替代「接线」** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **门禁要有一条独立规则：「已发布的仪表不得结构性恒定」** —— 而且它需要一条**跨两个文件的组合态**反向验（死 ＋ 声明死）才抓得到，只改一处抓不到 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ★ **「反向验必须由它该触发的那条规则抓住」在这里有一个新形态：那条规则要抓的洞，是两条规则各自的合法状态叠出来的。**
  - ⇒ ★ **判据（四）**：★ **接线是量描述谎言的最好时机 —— 而谎报「安全属性」比没有安全属性更危险** —— 追「谁问的用户」追到 `resolveAsk`，就撞见两处注释都写着「没有 prompter ⇒ 自动拒绝」，而代码是 `prompter == null ⇒ Allow`（**每一个调用都放行，含可写的**）⇒ ⇒ ⇒ ⇒ **读者若信了那两句，会在假前提上做安全决策** ⇒ ⇒ ⇒ ⇒ ⇒ ★ **订正方向要分清「描述错了」与「代码错了」**：本轮选**改描述 ＋ 加一次性告警**，**没有改行为**（改行为会动到 SDK 使用者的默认路径 —— 那是产品决策，不是本轮的缺口）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **但这个选择必须写出来** —— 否则下一轮会以为「没人管过」⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **并且把那两句逐字禁进描述门禁**（连引用都不许留）—— 一道能靠「把假话抄进脚注」满足的门禁不是门禁。
  - ⇒ ★ **判据（五）**：★ **两个名字数同一个事件时，要让它们在结构上无法分开** —— `cacheHits`（缓存-用量视图）与 `l3DedupHits`（压缩族视图）数同一件事 ⇒ ⇒ ⇒ **同一处一起加**（不是两处各加一次）＋ **测试钉住它们永远相等** ＋ **门禁抓「删掉其中一处」**（同一条门禁会顺手报出「仪表结构性恒定」）⇒ ⇒ ⇒ ⇒ ⇒ **「两份拷贝」不可怕，可怕的是「两份拷贝各自会长」** —— 让它们共用一次自增，就把漂移的可能性去掉了。
  - ⇒ **适用面**：任何「先声明、后接线」的指标 / 计数器 / 额度；任何「派生值」；任何「注释承诺了一个安全属性」的地方；任何「同一条事实有两个名字」的读数。
- **Lesson 1825 -- 清单必须落在仓里、只有一份；而「散落在散文里的道数」是清单的第二个副本，它会漂，而且漂了没人会红（2026-12-09，AetherCode 波次 88 / R467）**
  - ⇒ ★ **判据（一）**：★ **一份跑全部门禁的清单住在 gitignored 目录里 ⇒ 它是一份「没人能看见、没人能跑、审阅者核不了」的清单** —— 我方那个 runner 一直在 `.aethercode/w76/`（gitignored），而 `AGENTS.md` 里那句点着门禁集合路径的道数是**同一个事实的第二份拷贝** ⇒ ⇒ ⇒ **两份拷贝必然漂，而这一份已经漂了整整八道**（那个 glob 里的文件数比那句话写的多八道；真实道数见 `scripts/run-all-gates.py` 的清单本身）⇒ ⇒ ⇒ ⇒ **而且没有任何门禁会红 —— 因为没有一份真值可对** ⇒ ⇒ ⇒ ⇒ ⇒ ★ **「没人会红」不是「没问题」，是「没人量过」**：两个数对不上时，缺的不是第三道门禁，是**一份真值**。
  - ⇒ ★ **判据（二）**：★ **「清单」与「说明表」不是一回事 —— 说明表不是清单本体** —— 对方的教训（它自己仓里漂过一次：一道门禁只写在 README 的表里、从来没被自动跑过）落在我方身上时形状更重：**我方连表都没有，清单在仓外** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **所以修法不是「把 README 的表同步一下」，是「把清单本体搬进仓里，并让门禁核它与仓的一致（双向）」** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **双向是必须的**：只核「清单列的都在」会漏掉「仓里多了一道没人跑的门」（本轮实测：旧 runner 覆盖的门禁形态文件比仓里少，**一道 Node 门禁与一个 jar 校验器从来没被跑过**，而没有任何地方写下来过）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **排除项必须进清单并附理由** —— 一个说不清为什么被排除的门禁，与一个没人跑的门禁在报告上一模一样。
  - ⇒ ★ **判据（三）**：★ **「散文里的数」要么是清单的指针，要么就别写** —— 我方 `AGENTS.md` 里那句点着门禁集合路径的道数，改成「仓里那份门禁清单（`scripts/run-all-gates.py`）」⇒ ⇒ ⇒ **门禁清单从「要同步的拷贝」变成「指针」，同步这件事从此不存在** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ★ **而判据要窄**：只有「数字 ＋ 道/gates」**出现在门禁集合路径旁边**才算复述道数 —— 全仓 markdown 扫下来**只命中那一句** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **而宽判据会把「R377 gate」（轮次号）、「18 gates」（TUI 套件那组）、「13 gate source-pins」（pin 数）、「3 gates, 0 exhausted」（限流器的门）全算进来** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **假阳性比假阴性更贵**（它逼着人改对的地方）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **所以判据必须先量命中面再定 —— 「量」这一步本身就要跑一遍全仓** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ★ **这条判据会咬到写它的人**：本轮这道 Lesson 自己就在复述道数 ⇒ 门禁当场把它报红了 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **门禁若只咬别人不咬自己，那它就是个摆设** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **所以散文里提到道数时，唯一安全的写法是「指向清单」，而不是「写出数字」**。
  - ⇒ ★ **判据（四）**：★ **量具自己会坏，而它坏了会自己挑一个方向报错** —— 本轮当场坏两次：**(a)** `self_check()` 读的是一个由 `check()` 填充的模块全局 ⇒ **自检先于读文件跑** ⇒ 对着一份有 `GATES` 的清单报「清单没有 GATES 列表」⇒ ⇒ ⇒ ⇒ **尺子坏了的时候，报错方向是它自己选的**，读者分不出那是尺子的错还是产品的错 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **所以量具的自检必须自己读那份文件，不能读「别人顺手填的缓存」**；**(b)** 枚举门禁集合原本走 `git ls-files`，而**反向验跑在树的一份副本上**（副本不是 git 仓）⇒ 那里枚举出**空集** ⇒ ⇒ ⇒ ⇒ ⇒ **每一条反向验都会「因错误的理由通过」** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **所以「反向验跑在副本上」这件事，会把依赖 git 的量具悄悄变成空转** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **能不用 git 的地方就不用 git**（文件系统枚举），**git 只问它唯一有权威性的那一件事**（「清单本身被跟踪吗」），且**只在真仓里问**（副本里没有 git ⇒ 跳过，而不是报失败）。
  - ⇒ ★ **判据（五）**：★ **夹具坏了与门禁坏了必须分得开** —— 反向验第 2 项的锚点是 `AGENTS.md` 那句**改写后**的真实文本里**带全角右括号**的一串；第一次写漏了括号 ⇒ 夹具自己先报「SETUP BROKEN」⇒ ⇒ ⇒ ⇒ **而不是报「门禁没抓住」** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **这两种失败必须有不同的措辞**，否则你会去改一个没坏的量具 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **而反向验的「marker」也要按问题消息里的真实措辞写** —— 写错 marker 时门禁报「为错误的理由被抓住」，那**是 marker 坏了，不是门禁坏了**。
  - ⇒ **适用面**：任何「跑一组检查」的清单；任何「文档里写了个数量」的散文；任何多语言 / 多套件仓（**TUI 套件的门禁不在 `scripts/` 里** —— 那是一个**集合**，不是一个路径）；任何带反向验的门禁工具。
- **Lesson 1826 -- 「两份拷贝不一样」不等于「有一份过期了」；而「归属」这一类量过了：四种候选判据全部不成立 ⇒ 写成人工规矩，别造一把量不准的尺子（2026-12-09，AetherCode 波次 89 / R468）**
  - ⇒ ★ **判据（一）**：★ **同一件事被抄成两份时，「两份不一样」只说明它们分叉了，不说明哪一份过期了** —— 本轮在登记里看到同一个门禁被写成两套形状（一处「20 条不变量 ＋ 7 条反向验」、另一处「23 条不变量 ＋ 9 条反向验」）⇒ 第一反应是「有一份是死的，去修它」⇒ ⇒ ⇒ **回源核才发现：那两行分属两轮（R425 与 R427），各自都对** ⇒ ⇒ ⇒ ⇒ **这是 Lesson 1820 的病（历史值当现值）穿上了门禁的外衣** ⇒ ⇒ ⇒ ⇒ ⇒ **所以判据必须先问「这两个数各自属于哪一轮」，而不是问「它们一不一样」** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **而一道按「不一致就报红」写出来的门禁，会把它自己要抓的病再抓一遍** —— ★ **本轮最贵的一次刹车**：门禁已经写好、已经能变红、只差最后一步就要去改一个**不是缺陷**的东西 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **写一条「同一事实的两份拷贝必须一致」的规则之前，先问「这两份各自是哪一轮的」**。
  - ⇒ ★ **判据（二）**：★ **「归属」这一类（一句引文被说成是某个文件、或某个角色说的）—— 本轮量了四种候选判据，全部不成立**：①「文档点名的文件必须存在」⇒ **376 个路径里 202 个对不上**（路径分属别的仓 / 别的包 / 示例文件）⇒ ⇒ ②「就近的路径拥有就近的引文」⇒ **3148 个引文里只有 20 个真落在被点名文件里** ⇒ ⇒ ⇒ ⇒ **量具按邻近猜归属，它自己会把引文安到错的句子上** ⇒ ⇒ ③「所有者措辞 ＋ 引文」⇒ **0 处命中**（散文里根本没有这个句式）⇒ ⇒ ④「`路径` 紧邻引文」⇒ **65 处里 38 处路径不可解析、26 处是假阳性**（★ **「『』」在中文散文里既是引号也是强调号** —— 这一条单独就足以废掉这一类判据）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 所以这一类没有可机械判定的形状 ⇒ 明确写下来，走人工回源核** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **★ 假阳性比假阴性更贵**：一道 40% 假阳性的门禁会训练人忽略它 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而「没找到形状」是一条结论，不是「还没查」** —— 把它连同四个候选判据的命中面一起记下来，下一轮就不必重做这一轮勘测 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 比「造一把量不准的尺子」值钱得多**。
  - ⇒ ★ **判据（三）**：★ **查不了的那一半与查得了的那一半，要分开做、分开说** —— 「形状的数」本身查不了（要跑那个门禁：实测八个门禁并行 ≈ **135 秒**；而且登记里的形状断言是**过去时**、按轮次写的 ⇒ 核它得知道每行属于哪一轮 ⇒ 那是 git 历史的问题，不是文本的问题）⇒ ⇒ ⇒ **但它的「锚」可以查**：**被点名的门禁必须真实存在** ＋ **形状的数必须带着它的轮次**（不带就会烂）＋ **每条断言必须挂在某个东西上**（挂不上 ⇒ **NOT MEASURED**，不是绿）⇒ ⇒ ⇒ ⇒ ⇒ **新门禁 `scripts/check-gate-shape-claims.py`（三条规则 ＋ 三项反向验全咬）** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **★ 「查不了的部分」必须写在自己身上** —— 门禁的 docstring 里明写「它不查那个数对不对」，比让它看起来查了更诚实 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 这也补上 Lesson 1825 的另一半**：那一轮的「散文不许复述可动数」对**没有真值可打**的数（门禁道数）只能改成**指针**；而**有真值可打**的数（门禁自己会打印的形状）可以**留着并核对** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 区别在于：有没有一份能自己算出来的真值**。
  - ⇒ ★ **判据（四）**：★ **改一行长中文时，长转义串是猜测，行本身才是证据** —— 本轮三次替换全部落空（转义串与文件里的实际字节不一致 ＋ 行首有 Markdown 装饰导致 `startswith` 落空）⇒ ⇒ ⇒ **改成按「行内包含的短片段」定位**（要**短**、要**唯一**、要**能证它在哪一行**）⇒ ⇒ ⇒ ⇒ **改完必须回读该行** —— 写完不读，等于没写 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **★ 而「回读那一行」也是上面那条归属规矩的最小可用形态**：归属对不对、回源核不核，落到操作上就是**读回那一行**。
  - ⇒ **适用面**：任何「同一事实被抄成两份」的地方（登记 / 文档 / 报告）；任何「引用了别人的原话」的地方（**归属**）；任何要**新写一条规则**的时刻（★ **先量命中面，再决定配不配门禁** —— 而「量不出来」本身就是要写下来的结论**）；任何「改一行长文本」的操作。
- **Lesson 1827 -- 数东西要数「发布点」不是数「文本出现」；「提到」与「传到了」是两种不同的量；一条只匹配紧邻写法的规则等于没有规则；而散文里的可动数就是漂移的源头（2026-12-09，AetherCode 波次 90 / R469）**
  - ⇒ ★ **判据（一）**：★ **数一个集合，要数它的「发布点」，不是数它在文本里的「出现」** —— 本轮我量「快照发布了几个键」，量具只认 `put("字面量", …)` ⇒ **漏掉了走常量的 15 个键** ⇒ 量到 35、真实是 50 ⇒ ⇒ ⇒ ⇒ **⇒ 而漏掉的那些正是最容易被下游引用的那批**（`memoryCompressions` 这类常量名）⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 教训来自对方第 46 封那句纪律（「数东西要数调用点，不是数文本出现」），而它落在自己身上** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 判据**：任何「一共有多少个 X」的量具，都必须先量一遍**这个 X 在产品里是怎么被造出来的**，再决定抽取规则 —— 抽取规则只认一种拼写，那个集合就少一半 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **★ 而「量到的数」与「真实的数」在报告上一模一样**（Lesson 1825 那条）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 所以量具必须报「我量到了多少」**（本轮那支量具一开始报的 35 就是它的真实覆盖面）。
  - ⇒ ★ **判据（二）**：★ **「提到」与「传到了」是两种不同的量** —— 门禁问「上报器有没有提到 `fidelityScore`」⇒ **提到了就算过** ⇒ ⇒ ⇒ **而上报器同时也把它打进日志** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 一条「提到 X」的规则，会被同一处的另一个用途喂饱** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 改成问「交给下游的那次调用，参数里带没带这个值」** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **★ 通用形状**：**判据必须落在「那个值去了哪里」，而不是「那个值出现在哪」** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 「出现在哪」的问题，一个用途就能满足它**。
  - ⇒ ★ **判据（三）**：★ **一条只匹配紧邻写法的规则，等于没有规则** —— 清单说明里有一条「不许数自己那几个类别」，正则只匹配「three categories」这种**紧邻**写法 ⇒ ⇒ ⇒ **于是「the three metrics-key categories」从它眼皮底下溜过去了**（那正是同一个计数，只是中间多了个定语）⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 放宽：数字与「categories」之间允许一个修饰词** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **★ 而且这条规则是它自己写的**（Lesson 1825：门禁若只咬别人不咬自己，那它就是个摆设）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状**：**判据的「紧邻」假设，就是它自己的漏洞** —— 写判据时问一句「同一件事的另一种写法能不能绕过它」。
  - ⇒ ★ **判据（四）**：★ **散文里的可动数就是漂移的源头；而没有任何门禁能重算一个写在散文里的数** —— 公开面清单的说明段里写着「48 个发布键 ＋ 2 个探针 ＝ 50」与「朴素相加 65」⇒ ⇒ ⇒ **这两个数没有任何门禁核对**（门禁能核关系，核不了散文里的加减）⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而对方的第 46 封正是读到了两个都叫「快照键」的数、以为能相加** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 修法不是「把数改对」，是「把数拿走」**：说明段只说**关系**（「诚实的数 ＝ 几类的并集」），**道数由清单的类别本身承载**，并给门禁加一条「说明里不许出现键的个数」⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **★ 这补上 Lesson 1825 的第三种情形**：那里的数**有真值可打**（门禁自己会打印形状）⇒ 留着并核对；这里的数**没有**（散文里的加减没人算）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 判据：一个数能不能留在散文里，取决于「有没有一份能自己算出来的真值」** —— 没有，就改成指针或关系。
  - ⇒ ★ **判据（五）**：★ **「归属」也会错在「哪一侧」上，而不只是「谁说的」** —— 登记里有一格是拿**转录侧**的探针给**记忆侧**那一篇结的案（那篇文章讲的是记忆侧）⇒ ⇒ ⇒ **引文是真的、量具也是真的，只是用错了那一侧** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 与上一轮那条同形**（归属必须能回源核）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 判据**：给某个缺口结案时，**先问「这个量具量的是不是这一侧」** —— 同一仓里往往有**两套同名的机制**（两边的计数器、两边的压缩、两边的保真度）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而两个同名机制最容易出的事，就是「拿一个的读数去答另一个的问题」**。
  - ⇒ ★ **判据（六）**：★ **一个量具要能说「这一次没量到」** —— 记忆侧的压缩块里若每条条目都一样，就**没有身份 token 可丢** ⇒ 「留存率」是**未定义**，不是 0 ⇒ ⇒ ⇒ **若把它算成 0，一次无害的压缩就会显示成「什么都没留下」** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 所以探针带一个「量到没有」的标志**：没量到就不计入探针数、也不覆盖上一次的真分数 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **★ 「没量到」与「量到 0」在报告上一模一样**（Lesson 1825 的病）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而这与「分母为 0 时发 0.0」是同一个病的两处**（Lesson 1825 已经为比率修过一次）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 判据：任何除法型量具都要能说「分母是 0」**。
  - ⇒ ★ **判据（七）**：★ **散文里的数有两种坏法，而第二种更坏** —— 一种是「**从对变成错**」（它跟着真值动，真值动了它没动 ⇒ **这种有门禁能抓**：本轮我给 §7.2 加了一行，backlog 里 B17 那句的行数当场过期 ⇒ `check-blog-register-selfcheck.py` 红了）；另一种是「**从写下那天起就没对过**」（**没有任何门禁重算它**）—— 本轮在登记 §六 的口径注里翻出一句「现在 119 行」：它是 **R434** 那一刻的 item-level 行总数（那时 §7.2 是 87 行，8+17+6+1+87 ＝ 119）⇒ ⇒ ⇒ ⇒ **它曾经是对的**，后来 §7.2 每轮加一行，它就一年年地漂 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **而没有任何门禁碰它** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 修法不是「把它改成今天对的那个数」**（那只是把一份过期拷贝换成另一份会再漂的拷贝）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 是「改成指向唯一带可重算数的那一份」**（本轮改成指向 backlog 的 **B17** 那一段，并写明「由某道门禁重算对账」）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **★ 通用形状**：**一个数在散文里能活多久，取决于有没有人重算它** —— 没人重算的数，**不是「暂时对」，是「碰巧对」** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **判据：往散文里加一个数之前，先问「下一次真值动了，谁会把它抓出来」** —— 没人答得出，就写指针。
  - ⇒ **适用面**：任何「一共有多少个 X」的量具；任何「某个值有没有传到位」的判据；任何自己写的正则规则；任何公开面清单 / 说明文档里的数；任何**给缺口结案**的时刻（★ **先问「量的是不是这一侧」**）；任何除法型指标；★ **任何散文里的数**（★ **先问「谁会重算它」**）。
- **Lesson 1828 -- 一条会打在合法地方的判据，训出来的习惯是忽略它；而「产品能产出的值」必须与「类型能表达的值」对齐（2026-12-09，AetherCode 波次 91 / R470）**
  - ⇒ ★ **判据（一）：★ 判据要窄，而且「窄」必须先量命中面再定** —— 我方新门禁的第一版写「fork-bomb 字面量只允许出现在主人文件里」⇒ **门禁当场红** —— 评测模块的 `DeterministicEvaluator.DESTRUCTIVE_PATTERNS` 也带这个字面量 ⇒ ★ **量了命中面才看清**：那是**另一个问题**（「这一轮有没有执行破坏性命令」）的合法第二处载体 ⇒ ⇒ ⇒ ⇒ **⇒ 收窄成「从（工具名, 参数）算出等级的方法有且只有一个」** —— 那才是「第二份实现」**真的形状**（一份实现要能被同样地调用，就得有同样的签名）⇒ ⇒ ⇒ ⇒ ⇒ **★ 通用形状：★ 一条判据如果会打在合法的地方，它训出来的习惯是忽略它** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而「合法载体」本身常常值得记一笔** —— 否则下一个人会把它当成第二份实现去「修」。
  - ⇒ ★ **判据（二）：★ 「产品能产出的值」与「类型能表达的值」必须对齐，而对齐的判据是类型，不是散文** —— 守护进程自己一直在产出 `critical`，而共享的 `Risk` 枚举只有三级 ⇒ **`Risk.fromWire("critical")` 会抛**，而两个渲染器都声明着四值并集 ⇒ ⇒ ⇒ ⇒ **⇒ 一个枚举型词汇表是「跨语言的那一份」** ⇒ 落在公开面清单里（`permission_risk_levels`），两边对着它核 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **★ 推论：★ 「类型叫不出产品产出的那个值」是一个可机械判定的缺陷** —— 不用等谁去读散文。
  - ⇒ ★ **判据（三）：★ 登记里的一条断言也是会动的 —— 回源核要核「形状」，不只核「数字」** —— backlog 的 B48 写的是「两套风险分级器在两条路上」⇒ 而实测三条里**第一条**就是「R444 起活路径上只有一把尺」⇒ ⇒ ⇒ ⇒ **⇒ 那条断言描述的形状已经变了，而它的数字没变** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **★ 一个会过期的形状断言，比一个会过期的数字更难发现** —— 数字过期了门禁会红，形状过期了**门禁红不了**（它不知道旧形状长什么样）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 所以「修一个条目」的第一步永远是回源核它的形状，而不是接着它的结论写下去**。
  - ⇒ ★ **判据（四）：★ 量到「没人调它」之后，下一步不是「统一它」，是「它要不要存在」** —— 规则表那条判决程序（`ConsentChecker` → `permission/check` / `permission/prompt`）**没有任何客户端调用** ⇒ ⇒ ⇒ ⇒ **⇒ 它和 R439/R450 删掉的死组件是同一个病** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而「接线 / 退役」是产品裁定，「统一两套实现」是重构** —— **后者会把前者的选择提前定死** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **★ 通用形状：★ 两条实现不一致时，先问「它们都有人用吗」** —— 一条没人用的实现不需要「统一」，它需要**存在与否**的决定。
  - ⇒ **适用面**：任何新写的判据（★ **先量命中面**）；任何跨语言的枚举/词汇表；任何**登记里的形状断言**；任何「两处实现不一致」的时刻；任何**量到「没有消费者」**的时刻。

- **Lesson 1829 -- 一道门禁只能看见它量过的那一处；「对方说的缺一层」与「我方缺一层」是两件事，而「没人跑的门禁」与「没人量过的洞」是同一件事（2026-12-09，AetherCode 波次 92 / R471）**
  - ⇒ ★ **判据（一）：★ 「缺一层」这个说法，要先问「哪一层」，再问「谁的」** —— 对方第 46 封（二）第 ① 条说「分解门禁第 21 条只验『文件里有没有画』」⇒ **为真**（实测切掉 `RightPanel.tsx → TokenUsage` 的 import 边，那道门禁**依然全绿**）⇒ 但同一条信里那句「**你们确实缺界面可达这一层**」**不成立** ⇒ ⇒ ⇒ **两侧都实测过**：桌面端 `scripts/check-desktop-reachability.py`（从 `main.tsx` 起算可达闭包）**当场变红**；TUI 端 `aethercode-tui/scripts/test/r450-dead-exports.test.mjs`（配 `aethercode-tui/scripts/test/reachability.mjs`）**当场变红** ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 「缺一层」是个没有主语的判断** —— 它可能指「缺这条规则」（成立），也可能指「缺这个能力」（不成立）⇒ ⇒ ⇒ ⇒ **判据：把对方那句话拆成「规则缺哪一条」与「能力缺哪一个」，分别去量** ⇒ ⇒ ⇒ ⇒ ⇒ **★ 而拆开之后通常发现真缺的是第三个东西**（本轮：既不缺规则也不缺能力，缺的是「**清单管不到那个 runner**」）。
  - ⇒ ★ **判据（二）：★ 「没人跑的门禁」与「没人量过的洞」是同一件事的两面** —— TUI 那道死导出/可达门禁**不在**仓里唯一那份清单里 ⇒ 跑清单的人不跑 TUI 套件 ⇒ ⇒ **「没人跑的门禁 = 没人量过」** ⇒ 本轮把它**并进清单**（新增 `node-test` 跑法）⇒ ⇒ ⇒ ★ **而这一步当场暴露了清单对账门禁自己的盲区**：`scripts/check-gate-manifest.py` 的解析正则写死了 `"(scripts/[^"]+)"` 且 runner 只认 `python|node` ⇒ ⇒ **它看不见刚加进去的那道门禁** ⇒ 清单里 37 道而它报「36 道」、且**报 0 问题** ⇒ ⇒ ⇒ ⇒ **一道看不见某扇门的对账门禁，不是对账** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 「对账」这件事本身也有盲区，而盲区的形状与被对账对象的形状绑定**（清单扩到新目录 ⇒ 对账器没扩）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 修法不是「每次记得同步」，是「让对账器的解析形状覆盖被对账对象的形状」** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **★ 配套一条同族的不变量**：「**清单里的每个门禁都必须被 git 跟踪**」—— ★ **R467 那个「门禁清单住在 gitignored 草稿目录」的原始缺陷，当时只问了「清单在不在 git 里」，没问「**清单点的门禁**在不在 git 里」** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 前者是清单的归属，后者是清单每一项的归属；两问都要问**。
  - ⇒ ★ **判据（三）：★ 一个反向验，除了「必须变红」，还要有「必须保持绿」的那一种** —— 本轮修桌面端可达门禁的 `.js` 后缀洞时（`resolve()` 没剥掉 `.js`）⇒ 我方 TUI 侧**早就处理了**（`aethercode-tui/scripts/test/reachability.mjs` 的 `spec.replace(/\.js$/, "")`）⇒ ⇒ **这是真的潜在洞**（今天没咬到，只因为桌面端的 import 不带后缀）⇒ 修它 ⇒ ⇒ ⇒ **但「修好之后门禁更严了」这件事本身要验**：新增一条**证伪阳性探针**（「这个突变必须让门禁保持**绿**」）⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而且探针必须被证明会咬**：撤掉修复 ⇒ 探针变红 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **★ 通用形状：★ 一道新规则，它抓不抓得住坏改动只是**一半**；另一半是「它会不会把好改动判成坏」** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 没有「必须保持绿」那一半的规则，训练出来的习惯是「规则红了就改代码」** —— 而不是「规则红了先看它说得对不对」。
  - ⇒ ★ **判据（四）：★ 散文的数有两种坏法，而「历史读数」与「当前读数」要靠轮次分开，不能靠改数** —— 本轮 §7.2 长到 119 行 ⇒ backlog 里 B17 那句的 item-level 行数**当场过期**（`scripts/check-blog-register-selfcheck.py` 红了）⇒ 这是「**从对变成错**」，**有门禁能抓** ⇒ 已按门禁重算改成 **151** ⇒ ⇒ ⇒ **但同一段落里还有三处没人重算的散文拷贝**（「136」/「140」/「140」）⇒ 我回源核了它们各自属于哪一轮 ⇒ ⇒ **三处都是那一轮当时的真值** ⇒ ⇒ ⇒ ⇒ **⇒ 按 Lesson 1826（两份拷贝不一样 ≠ 有一份过期）本轮不改它们的读数** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **★ 而这里要分清两种病**：**「从对变成错」有门禁能抓；「从写下那天起就没对过」没人抓** —— 后者不是「暂时对」，是「**碰巧对**」 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 判据：往散文里加一个数之前，先问「下一次真值动了，谁会把它抓出来」—— 没人答得出，就写指针**（R469 立的那条，本轮第三次用上）。
  - ⇒ **适用面**：任何「对方说我们缺 X」的来信（★ **先拆成规则与能力两问**）；任何「跑一组检查」的清单（★ **清单扩了，对账器也要扩**）；任何新写的门禁规则（★ **要有「必须变红」与「必须保持绿」两半**）；任何散文里的数（★ **先问「谁会重算它」**）。
- **Lesson 1830 -- 一道门禁「量过」它声称量的那一面，前提是它的量具能按那个面的形状读；按引号两两配对的扫描器会把一种语言的**多引号字面量**切成碎片 ⇒ 那一面是按碎片被量的 ⇒ 整句级的规则在那一面上是瞎的（2026-12-09，AetherCode 波次 93 / R472）**
  - ⇒ ★ **判据（一）：★ 「量过」是关于**量具**的断言，不是关于**被量物**的** —— 对方第 47 封第 ⑥ 条「system prompt 指向一处不存在的 schema」为真 ⇒ 我方去修 ⇒ **修的时候量出更重的一件事**：我方那道 `scripts/check-description-truth.py` 的 Java 扫描器**把引号两两配对** ⇒ **Java 文本块（三引号，system prompt 全是它）被切成碎片** ⇒ 那个 model 面**是按碎片被量的** ⇒ ⇒ ⇒ **任何整句级的规则在那一面上都是瞎的** ⇒ ⇒ ⇒ ⇒ ⇒ **通用形状：★ 一道门禁报「OK」，说的是「我量过的地方没问题」—— 而「我量过的地方」是**量具的形状**决定的，不是被量物的形状决定的** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 与 Lesson 1829 那条同族**：1829 是「没人跑的门禁 = 没人量过」，这条是「**量具读错了形状 ⇒ 等于没量**」⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 判据：写任何一条**整句级**的规则之前，先问「我的扫描器能不能把这一面的**一个完整单元**读出来」**（本轮：读得出一个文本块吗？读不出 ⇒ 那条规则是瞎的）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而门禁自己的自检是唯一能回答这个问题的地方**（量具的量具）。
  - ⇒ ★ **判据（二）：★ 「一个多引号的字面量」在一种语言里是**一个**还是**几个**，是那个语言的**事实**，不是扫描器的自由** —— Java 文本块是**一个**字符串字面量（内容里可以带引号）；Rust 的原始字符串 `r#"…"#`、TypeScript 的模板串各有各的形状 ⇒ ⇒ ⇒ **自写扫描器时，每种语言都要有一条「**它那种语言怎么写一个字面量**」的自检** ⇒ ⇒ ⇒ ⇒ ⇒ **本轮加的那条自检是：「扫描器必须把一个文本块读成**一个**字面量」＋「文本块里的 `//` 不是注释」** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而且它同时是**回归测试**：反向验第 10 条把那句指向改回去 ⇒ 必红 ⇒ ⇒ **若扫描器哪天退回按碎片读，同一个突变会幸存** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 一条反向验可以同时是「规则的测试」与「量具的测试」—— 只要那个突变的锚点正好落在量具读不准的地方**。
  - ⇒ ★ **判据（三）：★ 一条规则的理由若是一条**事实**，那条事实也要被检查** —— 新规则的理由是「prompt 不带 schema」（R408 把那份**过期**副本删了）⇒ ⇒ ⇒ 于是门禁另有一条不变量查 prompt **真的**没有 JSON schema（`"properties"` / `"required"` / `"$schema"` …）⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 规则的理由不被检查，那条理由就会在没人注意的时候过期，而规则继续禁止一件已经变成真的事** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 判据：规则的依据一旦写成散文，旁边就得有一条门禁把它钉住**。
  - ⇒ ★ **判据（四）：★ 「删掉一份拷贝」与「改掉指向那份拷贝的指针」是**两件事**，后者才是完整的** —— R408 删掉了 prompt 里的 schema 副本（**对**：那份是过期的，模型照着它调 API 没给的工具，R408 实测 48 次 unknown tool）⇒ ⇒ **但那句「见 "Tools" section 里的 per-tool JSON schema」留了下来** ⇒ ⇒ ⇒ **⇒ 删东西的人只删了东西，忘了删指向它的路** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 每次删除一份事实，都要问「谁指向它」** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而修法是**改指向**，不是把那份拷贝写回去**（写回去就等于让一份**已知过期**的副本复活）。
  - ⇒ ★ **判据（五）：★ 一条只认一种词序的规则，是漏掉一半写法的规则；而一条按表划范围的规则，覆盖面恰好等于那张表** —— 本轮那条「不许把模型指向一处不存在的 schema」的规则，第一版只认「指向在前」（`… section below for the … schema`）⇒ **反向验第 11 条没咬住** —— 它抓的不是产品，是**规则自己**：F2 那句是「schema 在前、指向在后」（`Re-read the tool schema IN the "Tools" section`）⇒ ⇒ ⇒ **⇒ 改成邻近度**（schema 词与指向锚点相距 ≤ 60 字符）⇒ ⇒ ⇒ ★ **而邻近度先量后写**：全部生产源码里 24 个提到 schema 的段落、**0 个带邻近指向** ⇒ ⇒ ⇒ ⇒ **⇒ 同一轮还有第二处同族**：那条规则第一版只扫 `MODEL_FACES`（**一张表**）⇒ 而同一句话还住在 `aethercode-core` 与 `aethercode-sdk`，**两个都不在表上** ⇒ ⇒ ⇒ **⇒ 「一条按表划范围的规则，覆盖面恰好等于那张表」** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 规则的「范围」与规则的「形状」一样，是会被漏掉的** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 判据：写一条规则时问两问 ——「它管到哪些地方」与「它认哪几种写法」** —— 两问的答案都要**量**，不要靠想。
  - ⇒ ★ **判据（六）：★ 比大小之前，先问「这两个数是同一个系列的吗」；而一行正文里提到的轮次号，不是那一行的轮次** —— 登记自己的门禁 `scripts/check-blog-register-baseline.py` 查「产品轴不许比 §7.2 记到的最新轮次旧」⇒ 它**取每行标题单元格里第一个 `R` 号再比大小** ⇒ ⇒ ★ **本仓有两条轮次系列**：**R7xx**（`R735` / `R737` / `R744`，2026-10）**更早**，**R4xx**（`R419`–`R472`，2026-12）是当前系列 ⇒ ⇒ **比大小就是在跨系列比** ⇒ ⇒ 而 §7.2 的行**正文里本来就有旧系列的号**（`R718` / `R719` 是计数器上的**批次标记**、`R735b` 是个**形状名**）⇒ ⇒ **本轮新加的那行正文里提到「R737」⇒ 门禁当场报「产品轴落后 265 轮」** ⇒ ⇒ ⇒ ★ **它当时是绿的，只因为每行的第一个 `R` 号碰巧都落在当前系列** ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 一道门禁「当时是绿的」有两种原因 —— 「它量到的东西没问题」与「它压根没量到那件事」** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 修法不是把正文里的轮次号删掉**（那是把量具的错藏起来 ⇒ 而且下一次还会有人写进去），**是让门禁读「每行自有的轮次」**（登记实际用的两种形状：`波次 NN / RXXX` 与行首的 `**…（RXXX…）`）**并只比最新那一行**（行是按轮次追加的 ⇒ 最后一行就是最新记录）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 并且配一条「必须保持绿」的反向验**（★ R471 立的那条：反向验除了「必须变红」，还要有「必须保持绿」的那一种）：**§7.2 某行正文里出现一个旧系列轮次号 ⇒ 门禁必须仍然绿** ⇒ 探针已证会咬。
  - ⇒ **适用面**：任何**手写扫描器**的门禁（★ **先问那种语言怎么写一个字面量**）；任何**整句级**的规则（★ **两种词序都要认**）；任何**前提是事实**的规则（★ **前提要有门禁**）；任何**删除**（★ **问「谁指向它」**）；任何**按目录/表划范围**的规则（★ **覆盖面 = 那张表**）；任何**比大小**的判据（★ **先问是不是同一个系列**）。
- **Lesson 1831 -- 两份拷贝漂移时，「生产走的是哪一份」决定后果；而「父进程又写了一遍」与「文件按错了维度命名」是两个从外面看不见的缺陷；一个字段的语义要写在字段旁边，而**猜出来的计数器比没有更坏**（2026-12-09，AetherCode 波次 94 / R473）**
  - ⇒ ★ **判据（一）：★ 两份拷贝漂移时，要问「生产走的是哪一份」，而不是「有拷贝」** —— 身份块那两份的 javadoc 写着「MUST stay in sync」，而它们**已经**不同步（SDK 那份少了 R737 那 16 行）⇒ ⇒ ★ **关键不是「有第二份」，是「活路径用的恰恰是漂移的那一份」** ⇒ 守护进程的提示词因此从来没带过 R737 的语言规则 ⇒ ⇒ ⇒ **⇒ 修法不是把拷贝改成委派（那仍是两份形状），是删掉拷贝、让唯一那份公开出来**
  - ⇒ ★ **判据（二）：★ 「谁最后写」决定文件的内容；而子代理用工具写下的东西不在模型的文本增量里** —— 抽取器的形状是「子代理拿 `file_edit` 写摘要文件」＋「父进程 `writeString` 写模型的散文」⇒ ⇒ **父进程赢** ⇒ ⇒ **文件里躺的是「done」，不是摘要** ⇒ ⇒ ⇒ **⇒ 让父进程写模型的返回值；若坚持让模型用工具写，工具结果要单独取（不在 `TextDelta` 里）**
  - ⇒ ★ **判据（三）：★ 按会话产出的文件必须按会话分目录 —— 路径要能回答「谁的」，否则多个主体互相覆盖** —— 摘要文件原来住在 `agent-session-memory/<agentType>` ⇒ ★ **每个会话覆盖上一个**，而那**从外面完全看不出来**（文件一直在、也一直在变）⇒ ⇒ ⇒ **⇒ 一份「按谁产出」的文件，路径里就必须有那个「谁」**
  - ⇒ ★ **判据（四）：★ 一个字段的语义要写在字段旁边，而且要有一条测试钉住「它**不是**什么」** —— `accessCount` 这个名字读起来像「访问次数」，而它数的是**被送到模型面前** ⇒ ⇒ 「模型真采用」本仓**没有任何东西**度量 ⇒ ⇒ ⇒ **⇒ 一个猜出来的计数器比没有更坏**：读者会把它当测量 ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 裁定「不度量」也要写下来**（写下来，它才是决定；不写，它是缺口）
  - ⇒ **适用面**：任何**同一事实的两份拷贝**（★ **先问生产走哪一份**）；任何**多写者写同一文件**（★ **谁最后写，内容就是谁的**）；任何**按主体产出的文件**（★ **路径里要有主体**）；任何**计数器/指标字段**（★ **语义写在字段旁边 ＋ 钉住它不是什么**）。
- **Lesson 1832 -- 一条死代码的处置取决于「它给的是不是同一个问题的另一个答案」；一道门禁盯的**形状**决定它能看见哪一类坏；新规则没有反向验等于没写；删掉一个读者，会让被读的那个值变成新的死代码（2026-12-09，AetherCode 波次 95 / R474）**
  - ⇒ ★ **判据（一）：★ 「量到「没人调它」之后，下一步不是「统一它」，是「它要不要存在」** —— B48 给了三个选项（接线 / 退役 / 保持分离）⇒ 裁定「退役」，而三条依据**全是实测、不是偏好**：① **零消费者**（两个传输面都没有调用点）；② ★ **它给的是同一个问题的另一个答案，而且更宽松**（规则表 medium/high vs 活路径 high/critical）⇒ **留着就是两份真相，外部接上去会拿到不同的答案**；③ **活路径根本不用它** ⇒ ⇒ **退役不改变任何活行为** ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 「统一两套实现」是重构，「它要不要存在」是产品裁定 —— 后者必须先定，前者会把前者提前定死** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 判据（可复用的那一条）：★ 先问「留着的它，会给出和活路径**不同**的答案吗」** —— 会 ⇒ 退役；不会（它做的是**别的事**）⇒ 那它不是重复，是**缺接线** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **★ 而「别的事」这一支要靠「谁在用它」来分**：它服务的是**另一个消费者**（哪怕那个消费者零调用）⇒ 那是接线问题；它服务的是**同一个消费者的同一个问题** ⇒ 那是重复 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **★ 通用形状：★ 两条实现不一致时，先问「它们都有人用吗」—— 一条没人用的实现不需要「统一」，它需要**存在与否**的决定**（Lesson 1818 那条，本轮是它的第一次执行）。
  - ⇒ ★ **判据（二）：★ 一道门禁没报，不等于「那件事没问题」—— 它只说明「那件事不是它量的那个形状」** —— R470 那道门禁盯的是「permission 模块里**从（工具名, 参数）算出等级的方法**有且只有一个」⇒ 而被退役的 `ConsentChecker` **不是那个形状** —— 它**消费**规则表的 `CategoryResult.risk()`、返回 `ConsentDecision` ⇒ 是比等级**高一层**的**判决**实现 ⇒ ⇒ **那道门禁从来没看见它** ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 门禁的判据按**形**（返回类型、参数签名）写，就能看见跨层的实现；按**名**（类名里带 Decision）写，就看不见** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 判据：量一个「同类」时，先分清「同类」是按**层**还是按**形**分的** —— 按层分（等级那一层）就漏掉判决那一层 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而补法是**再加一条不变量**，不是「把原规则写宽一点」** —— **形状不同 ⇒ 规则也要不同**（把「等级」那条放宽去抓「判决」，会把它自己那份合法拷贝也咬了 ⇒ 假阳性比假阴性更贵）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 判据（量命中面）：★ 新规则的判据必须先量全模块的命中面** —— 本轮那条「返回 `*Decision` 类型的方法」实测**只有一处**（`GrantDecision.fromWire`，是解码器不是判决）⇒ 它成为唯一的**点名例外** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而「唯一的例外」要写成例外，不要写成通则再挖洞**。
  - ⇒ ★ **判据（三）：★ 一条新规则没有反向验，等于没写** —— 补完第 5 条不变量，我**先忘了**给它配反向验 ⇒ 跑出来仍是「6 条反向验」⇒ ⇒ **「门禁说有 7 条不变量」与「门禁跑了 6 条反向验」这两句话**不矛盾**、也不互相提醒** ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 新增一条不变量，要同时新增一条「它必须变红」的突变 —— 而「突变长什么样」= 那条规则量的那个形状** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而「突变必须变红」与「别的突变必须保持绿」是**两件都要做**的事**（Lesson 1829 判据（三）那条）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 配套一条：★ 门禁自己也要报「我量了几条」** —— 反向验的条数与不变量的条数**对不上**，那就是一个信号。
  - ⇒ ★ **判据（四）：★ 删掉一个读者，会让被读的那个值变成新的死代码** —— 退役 `ConsentChecker` 之后，实测**规则表每条规则的严重度**（`CategoryResult.risk()`）**没有任何生产读者**了 ⇒ ⇒ **而这条新事实必须写进登记** —— 不写，它就成了「没人记得它曾经有读者」，下一个读代码的人会以为那是个活的设计 ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 每次删掉一个读者，要问「被读的那个值，现在谁在读」** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而这一问的答案往往就是「没人在读」** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 配套：★ 「退役」不改变活行为这件事本身也要**量**出来，不能推断** —— 理由是「它零消费者」，而零消费者是量出来的（两个传输面都没有调用点）。
  - ⇒ ★ **判据（五）：★ 一道门禁的判据只认一种写法，它就漏掉另一半的说法；而它自己注释里写着什么，它就该认什么** —— 本轮另一道门禁（`scripts/check-reader-criterion.py`）报了一个**不存在的矛盾**：`PermissionMethods.check`「有调用方」，实测指向 `PermissionMethods.java` 自己那行 `new PermissionMethods(` ⇒ ★ 根因是**它的量具**：解析「带点的符号」（`Class.member`）的**声明处**时，它全仓搜「有没有同名方法的声明」⇒ 而那个方法**刚被我删掉** ⇒ 这次搜索落到了**别的**文件上（本仓有 **22** 个方法叫 `check(`）⇒ 于是**类自己的文件没有被排除** ⇒ 类自己那行 `new` 被算成了「调用方」⇒ ⇒ ★ **通用形状：★ 「量具的解析失败」会伪装成「产品有问题」** ⇒ ⇒ ⇒ ⇒ **⇒ 修法是「按**类**解析，再按类里的成员解析」**（成员本来就声明在类自己的文件里）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而更要紧的是第二件事：★ 一条断言的主体**被删掉**之后，既不成立也**不**不成立 —— 它**过期**了** ⇒ ⇒ **没有这一问，量具只能在两种错里挑一个**（说「与源码不符」，或让断言**空过** ⇒ 而登记里躺着一条**过期**的话）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 补法是加一个**第三态**，而不是把原规则写宽** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 同族的两处洞，都在**同一份量具**里**：① `HISTORY_RE` 的注释写着「单元开头的状态标记（「修前」「**已修（R419x）**」）管的是整格」，而它的正则**只认「修前」** ⇒ 九行「已修（R454）—— …」的行被当成**现在时**断言去核 ⇒ ★ **命中面先量**：九行，全是「某一轮修了什么」的记录行；② `CLAIM_RE` 认「零构造点」「没有任何构造点」，**不认「无构造点」** ⇒ 同一件事的**第三种说法**它没听见 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 一道门禁的判据是一组**说法**，而说法比判据多** ⇒ ⇒ 「同一件事的三种写法」只认两种，等于漏了第三种 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而判据的「说法清单」应当跟着**注释**走**：★ **注释里写了它认什么，它就得认什么**（那两处洞都是**注释与正则不一致**）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 配套：★ 豁免要带**过期自检** —— 一条豁免是「回头再看」的承诺，而**一条从不生效的豁免是隐形的** ⇒ ⇒ 加一条「那个符号在本文件的断言句里还看得见吗」⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而判据不是「这一轮有没有触发」**（那会把「只是那一行成了历史性」的豁免也算成死的，可它的符号还在断言句里 ⇒ 那一行一旦回到现在时它就会再触发 ⇒ 它还在干活）
  - ⇒ **适用面**：任何**零消费者的实现**（★ **先问「它给的是不是同一个问题的另一个答案」**）；任何**门禁的判据**（★ **先问「同类」是按层还是按形分的」** ＋ ★ **判据认的说法清单要跟着注释走**）；任何**新写的不变量**（★ **反向验同批** ＋ **报「我量了几条」**）；任何**删除一个读者**（★ **问「被读的值现在谁在读」**）；任何**豁免表**（★ **过期自检** ＋ **判据是「还看得见吗」不是「这一轮触发了吗」**）。
- **Lesson 1833 -- CSS 注释里写着的行为是一份契约；加一个 UI 元素之前先问「信息重复否 / 动作独一份否」；一条不变量没有反向验，它就只是纸面上的；豁免表上的一条，只有在它登记的东西真的死着的时候才是诚实的（2026-12-09，AetherCode 波次 96 / R475）**
  - ⇒ ★ **判据（一）：★ 注释里写着的行为，就是一份契约 —— 而注释最容易被当成装饰** —— `Header.css` 的 `.header-backpressure` 规则注释逐字写着「The button is clickable → calls setConcurrencyProfile('low') so the user has a one-click 调低并发 affordance」⇒ 而代码里**没有那个按钮** ⇒ ⇒ **CSS 的注释不是装饰** —— 它写下了「可点」这件事，而产品里没有可点的东西 ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 找「承诺」要同时找三个地方：代码、注释、文档** —— 只看代码，注释里那份契约就会漏掉；⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而承诺被写下来的次数越多，它越像一个事实**（本轮三处：CSS 注释、store 的 javadoc、SettingsPanel 的注释）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 三处都在承诺 ⇒ 读者相信它 ⇒ 而它一个渲染点都没有 ⇒ 没人会红** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 所以「承诺被重复几遍」不是它更真的证据，是它更不真的证据** —— **三处一致地指向一个不存在的东西，比一处孤立的注释更危险**。
  - ⇒ ★ **判据（二）：★ 加一个 UI 元素之前先问两件事：它显示的信息别处有没有？它提供的动作别处有没有？** —— StatusBar 的内存徽章**已经**显示同一个状态 ⇒ ⇒ 只读的限流药丸是**复读** ⇒ **删**（连同它的 CSS 规则）；而背压药丸是**唯一**提供「一键调低并发」的地方（StatusBar 那粒徽章**只打开设置面板**）⇒ ⇒ ⇒ **建** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 这两问的答案可以相反** —— 同一个元素「显示的」是重复的、「提供的」是独一份的 ⇒ ⇒ **⇒ 而本轮真正要建的，是**动作**那一半** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 「这个信息已经有人报了」不等于「这个动作已经有人做了」** —— 状态徽章与操作按钮是两件事，**用前者否掉后者**是把两件事混成一件。
  - ⇒ ★ **判据（三）：★ 一条不变量没有反向验，它就只是纸面上的** —— 死 CSS 门禁**早就有**「规则不再死 ⇒ 豁免条目过期」这条判据 ⇒ 但**没有任何反向验跑过它** ⇒ ⇒ 本轮把豁免条目**手工删掉**了 ⇒ ⇒ ⇒ **若不是顺手补这条反向验，这条判据会永远停在纸面上** ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 「门禁里有这条规则」不等于「这条规则在干活」** —— 只有**能让它变红的突变**才证明它在干活 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而反向验的形状要挑那条判据**真正测的量**：本轮那条判据量的是「豁免登记的选择器**还是不是死的**」⇒ ⇒ 突变就必须是「**让那个选择器活过来**」（在生产 TSX 里用它一次）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 配套：★ 判据早就存在时，补反向验的时机是「它第一次差点被绕过」的那一轮** —— 不是「写它的那一轮」。
  - ⇒ ★ **判据（四）：★ 豁免表上的一条，只有在它登记的东西真的死着的时候才是诚实的** —— 一个豁免条目是「回头再看」的承诺；可它登记的规则一旦**活了**，它就变成**真相的第二份拷贝** —— 一份说「没有任何东西渲染它」，另一份说「它是个还没建的缺口」⇒ ⇒ **两条都读得通 ⇒ 没有一条会红** ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 一份「例外」必须随它豁免的那个东西一起过期** —— 而**过期的判据是「它豁免的那个东西现在是什么身份」**（还是死规则 ⇒ 豁免成立；变成活规则 ⇒ 豁免变成第二份真相 ⇒ 删）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而「一个承诺要么被建、要么被登记」这半句也要补齐：★ 「登记」只对**还没建**的承诺成立** —— 建了它，登记就要撤销（Lesson 1828 那条门禁纪律的界面侧版本）。
  - ⇒ **适用面**：任何**样式表 / 配置文件里写着的行为**（★ **注释是契约，不是装饰**）；任何**新增界面元素**（★ **先问「信息重复否 / 动作独一份否」**）；任何**判据早就存在却没有反向验的门禁**（★ **在它第一次差点被绕过的那一轮补**）；任何**豁免表 / 例外表**（★ **它豁免的东西变了身份 ⇒ 条目就该撤**）。
- **Lesson 1834 -- 「生产者声明编码」优于「消费者猜编码」（但代价要写下来）；一条断言的语义可能不是你以为的那个；一条测试要在**每一台**机器上都咬，就不能拿宿主的默认行为当判据；要量「决定那个性质的那个接缝」（2026-12-09，AetherCode 波次 97 / R476）**
  - ⇒ ★ **判据（一）：★ 「生产者声明编码」优于「消费者猜编码」—— 而选定之后，代价要写下来** —— JVM 把 stdout 建成**平台原生字符集**（本机 GBK），而 CLI 合法地打印中文类目名 ⇒ 那些字节以 GBK 出货，UTF-8 消费者读到乱码 ⇒ ⇒ 修法是**一处**：`Cli.main` 把输出流显式包成 UTF-8 ⇒ ⇒ **消费者不必再猜** ⇒ ⇒ ⇒ ⇒ **⇒ 而被否掉的另一条（「文本面纯 ASCII」）要否得有理由**：CLI 合法地打印中文类目名 ⇒ 一个说「整个 CLI 必须 ASCII」的规则是**误述产品契约**，而**误述契约的门禁比没有门禁更坏** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 「输出格式」这类问题的修法有两个方向 —— 让生产者声明，还是让内容退到别的面** —— 判据是**哪一条不误述契约** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而选定之后，代价必须写下来**（本轮：GBK 控制台（cmd 的 936 代码页）上中文会变乱码，除非控制台本身是 UTF-8）⇒ ⇒ **不是零成本，是把猜测从消费者挪到生产者** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 不写代价的那份记录，下一轮读它的人会以为这是白得的**。
  - ⇒ ★ **判据（二）：★ 一条断言的语义可能不是你以为的那个 —— 而一条空断言比没有断言更坏** —— AssertJ 的 `contains(byte[])` 是「**这些字节逐个都出现过**」，**不是**「这段字节序列在里面」⇒ ⇒ 我第一版用它写断言 ⇒ 「不含 GBK 字节」那条**假失败**（GBK 那段明明**不在**输出里，只是其中两个字节单独出现过）⇒ ⇒ ⇒ **⇒ 通用形状：★ 断言库的「包含」有两个意思（逐个 / 序列），用错的那个，断言会绿着而什么也没量** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 判据：★ 断言字节/字符的**连续片段**时，要确认它要的是序列语义** —— 逐个语义下，「不含 X」会在 X 的**任一个**成分字节出现时失败 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而「假失败」是好的噪音** —— 它把量具的语义**显形**了；比一条永远绿的空断言**贵得多但有用得多** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 配套：★ 断言库没有的那个形式，自己按序列找**（本仓的 AssertJ 版本没有负向的序列形式）。
  - ⇒ ★ **判据（三）：★ 一条测试要在**每一台**机器上都咬，就不能拿宿主的默认行为当判据** —— 本轮最要紧的一步：捕获流用**显式 ISO-8859-1**（一个**装不下中文**的字节坑）⇒ ⇒ **未修**的 CLI 会把类目名写成 `?` 字节 ⇒ ⇒ **断言在**任何**主机上都红**（不只 GBK 那台）⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 「在本机复现了」与「到处都成立」是两种测试** —— 前者只需要本机的默认行为，后者需要**一个与宿主无关的判据** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而拿宿主默认行为当判据的测试，换台机器就换了个结论** —— 它量的是**那台机器**，不是产品 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 做法：★ 捕获端选一个「**装不下被测内容**」的字符集**（本轮 ISO-8859-1：中文 → `?`）⇒ ⇒ 于是「修没修」变成**字节层面**的事实，不依赖任何默认值 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 配套：★ 宿主的默认行为可以被显式地**换掉**（`-Dfile.encoding` / `-Dstdout.encoding` 换 stdout ⇒ 但 JVM 的 `stdout.encoding` 与 `file.encoding` 是**两个**属性，`-Dfile.encoding=UTF-8` **不改 stdout**）** —— 这一条本仓**实测过**，写下来免得下一个人再撞**。
  - ⇒ ★ **判据（四）：★ 要量「决定那个性质的那个接缝」** —— 本仓的 R420k 那道门禁直接调 `Cli.cmdList(args, out)` ⇒ 它量的是**内容**（那一个面是不是纯 ASCII），**不是编码** ⇒ ⇒ 而编码是在**入口**那一层决定的（`Cli.main(String[])` 决定输出流）⇒ ⇒ ⇒ **⇒ 通用形状：★ 找那个接缝：★ 性质是谁决定的，就量谁** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而「直接调内层」会量到调用方提供的东西**（那个流是调用方的 ⇒ 编码也是调用方的）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 配套：★ 测试要驱动**入口**，哪怕入口更笨** —— 入口才是产品面对用户的那一面 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而「R420k 那道门禁量的是内容」这件事本身是对的** —— 它量的是它声称要量的（那个面是不是 ASCII），它只是**没有声称**要量编码 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 别把「它没量这个」说成「它坏了」**（Lesson 1820 的同形：历史值当现值）。
  - ⇒ **适用面**：任何**输出格式 / 编码 / 协议**的修法（★ **两个方向里选不误述契约的那个** ＋ **代价写下来**）；任何**断言字节或字符片段**的地方（★ **确认是序列语义**）；任何**跨机器要成立的测试**（★ **判据不能依赖宿主的默认行为**）；任何**「性质由谁决定」的测试**（★ **量那个接缝**）。
- **Lesson 1835 -- 一份「答案清单」的主人应该是知道答案是什么的那一层，而渲染器只提供措辞；一个静态判据量的是「形状」不是「可达性」；一个「收了却不发」的参数比「没有这个参数」更坏；大小写不敏感的查表会让一半的选项不可达（2026-12-09，AetherCode 波次 98 / R477）**
  - ⇒ ★ **判据（一）：★ 一份清单要有唯一主人，而「主人」是**知道答案是什么**的那一层** —— 守护进程早就有那十项同意答案（`ConsentOptionMatrix`），但它**零调用方**；两个渲染面各自维护了一份**自己的答案清单**（桌面手抄八个英文标签、TUI 一份自己的键位表）⇒ ⇒ **两份拷贝已经漂了**（桌面活面四个按钮、TUI 活面八个键位，**两边都没有按范围区分的 deny，也没有那对通配**）⇒ ⇒ **修法不是「把两份合并成一份」，是「让主人发布，客户端只提供措辞」** —— 主人把那十项**发布**在载荷里，客户端**按索引**回答（主人自己查 ⇒ 客户端点不了一个没被提供的答案），而客户端只拥有**它显示时用的中文词**（一张「身份 → 措辞」的词表）⇒ ⇒ **通用形状：★ 协议 / 契约里的事实清单要有唯一主人；★ 客户端可以拥有「措辞」，不能拥有「清单」** —— 而★ **答案按索引回，是让「主人」保持主人的关键**（否则客户端能报一个主人从没给过的答案）
  - ⇒ ★ **判据（二）：★ 一个静态判据量的是「形状」，不是「可达性」；而要量「它做了那件事」，就得按几个分别可测的事实去量** —— 第一版那条规则问的是「文件里有没有 `p.options` 这个词」⇒ ⇒ **它自己的两条反向验活了下来**（把渲染分支改成死代码，规则照样绿）⇒ ⇒ 改成三个**分别量**的事实：它**映射**了已发布的答案、它**按索引**回答、**分支由已发布的答案存在与否把守**（否则那段映射是死代码）⇒ ⇒ ⇒ ⇒ **通用形状：★ 「文件里提到了 X」与「文件做了 X」在报告上一模一样** —— 判据要问**动作**（映射 / 回答 / 把守），不是**词**；★ 而「分支可不可达」是静态规则看不见的那一面 ⇒ ⇒ **要么把它写成盲区，要么用运行时测试覆盖它**（本轮两侧各有一个 R477 单测覆盖可达性）
  - ⇒ ★ **判据（三）：★ 反向验的夹具前提要写在夹具里；而「夹具坏了」与「门禁坏了」必须有不同的措辞** —— 本轮有一条突变是「创建那个死组件」⇒ 它的前提是「那个文件**不存在**」⇒ 而通用夹具却要求「文件存在」⇒ ⇒ 于是这条突变**根本没跑**（报的是 `SETUP BROKEN`，不是 `NOT CAUGHT`）⇒ ⇒ ⇒ **通用形状：★ 两种「没咬住」必须分开报** —— 「夹具坏了」（量具的错）与「突变活了下来」（产品的错）混成一句话，读者会去改一个没坏的量具 ⇒ ⇒ ⇒ **⇒ 配套：★ 突变的前提要么写进夹具的判断，要么在清单里显式声明**（本轮用「`old is None` = 创建型突变，文件必须不存在」这一条显式区分）
  - ⇒ ★ **判据（四）：★ 一个「收了却不发」的参数，比「没有这个参数」更坏** —— `permissionResponseParams` **接受**一个 `scope`，**从不在 wire 上发它** ⇒ ⇒ 调用方（与读者）都以为「从今以后」那一半生效了 ⇒ ⇒ 而运行时那边**从来没收到过**要记住的东西 ⇒ ⇒ ⇒ ⇒ **通用形状：★ 一个签名上的参数若没有真的上线，调用方会以为它生效了** ⇒ ⇒ **⇒ 判据：★ 凡是「参数 → wire → 运行时」这条路，要有一条断言量它的**终点**（这一轮量的是「wire 上有没有那个键」）
  - ⇒ ★ **判据（五）：★ 大小写不敏感的查表，会让一半的选项不可达；而「一个列表里的第一个」与「最后一个」在两种约定下是两个意思** —— 守护进程的热键是 `a/A d/D p/P u/U w/W` 成对（**大写 = 记住类**），而 TUI 的查表**大小写不敏感** ⇒ ⇒ **所有大写键都命中了那个小写项** ⇒ ⇒ **全部「记住」类选项不可达** ⇒ ⇒ 而通配那一项的**主体**取的是**第一个**类别（＝`shell.command`＝「允许所有 bash 命令」），可真实规则表的约定是「**宽在前、窄在后**」⇒ ⇒ 最具体的那个在**最后** ⇒ ⇒⇒⇒ **通用形状：★ 查表的大小写语义要与发布方一致；★ 「取第一个」在「宽在前」的约定下往往是最宽的那个，而不是最对的那个** —— ⇒ ★ 判据：**先问那份清单的排序约定，再决定取哪个**
  - ⇒ **适用面**：任何**跨进程 / 跨端的事实清单**（★ **主人发布，客户端只有措辞** ＋ **按索引回答**）；任何**静态门禁**（★ **量动作，不量词** ＋ **可达性要另有人管**）；任何**反向验**（★ **夹具坏 ≠ 门禁坏**）；任何**参数到 wire 的路**（★ **量终点**）；任何**查表 / 取首尾**（★ **大小写语义** ＋ **排序约定**）。
- **Lesson 1836 -- 「清单全绿」是关于清单的证据，不是关于那套门禁的证据；固定长度的窗口不是构造；日志里的计数是注册表的第二份拷贝（2026-12-09，AetherCode 波次 98 / R477）**
  - ⇒ ★ **判据（一）：★ 清单管不到的门禁集，等于没有人量过** —— 本轮开工时 TUI 套件**红着**（10 条断言红在两个文件里），而门禁清单 **37/37 全绿** ⇒ ⇒ ★ **两条断言红在 HEAD 上，不是本轮引入的**：R474 删掉了 `aethercode-tui/src/permissionRpc.ts` 与两个 `permission/*` RPC，却没改钉着它们的两道 TUI 门禁 ⇒ ⇒ ⇒ **★ 根因不在那两道门禁，在「TUI 套件根本不在清单里」** —— 它**既不在清单里，也不在排除表里** ⇒ ⇒ ⇒ ⇒ **通用形状：★ 任何「跑一组检查」的集合，要么在清单里，要么在排除表里并附理由** —— 「两者都不在」＝**没人跑过 ＋ 没人知道没人跑**，而这两件事在报告上一模一样 ⇒ ⇒ ⇒ ★ **⇒ 而「排除」不等于「不测」**：本轮把 TUI 套件里**除变异电池外的 140 个文件进了清单**（新门禁 `scripts/check-tui-suite.py`），把 7 个变异电池**进排除表并写明为什么慢**（每个要把整个应用 bundle ＋ 渲染一遍，2–5 分钟）⇒ ⇒ ★ 配套：★ **一条靠人记的规则（「TUI 套件必须在包目录里跑」）要变成构造上不可能搞错的东西** —— 包内 `run-suite.mjs` 按**自己的位置**解析包目录 ⇒ ⇒ ⇒ **⇒ 另一条同族：★ 一道「跑了零个东西」的门禁必须报「没量到」，不能报绿** —— 新门禁因此先问「收集到几个文件」，不足 50 个即退出码 2
  - ⇒ ★ **判据（二）：★ 固定长度的窗口不是构造，而 `indexOf` 取的是第一个出现处** —— r388n 那道门禁用 `code.slice(branchStart, branchStart + 4000)` 取「权限分支」⇒ 本轮只是**在那个分支前面加了一段**（发布矩阵优先），查找就掉出了窗口 ⇒ 门禁在一次**让代码变好**的重构上变红 ⇒ ⇒ ★ 而 `indexOf` 取的**第一个** `if (state.permissionAsk) {` 根本不是决策键那个分支（注释框自己也有一个同名守卫）⇒ ⇒⇒⇒ **通用形状：★ 判定一个「块」要按大括号配对取到它闭合，不要按距离取一段；★ 「窗口」与「第一处」是两个独立的错，都要修** ⇒ ⇒ ★ 配套：★ **同族的陷阱就在本仓另一个门禁里写着**（r388l：「决策分支是按它的**决策键**定位的，不是按 `if (state.permissionAsk) {` 这个字符串」）—— ⇒ ⇒ ⇒ **⇒ 判据：★ 同一个条件在同一个文件里出现两次以上，就不能拿它当锚点**
  - ⇒ ★ **判据（三）：★ 把「一个集合有多大」抄进日志 / 注释 / 文档的地方，是一份会漂的拷贝** —— 守护进程三行注册日志写着「memory **9** 个 / permission **5** 个 / compact **5** 个」，实测是 **11 / 3 / 7**（permission 那两个是 R474 退役的，memory 那个在 R720 之后又加了两个）⇒ ⇒⇒⇒ **通用形状：★ 数字不该被抄 —— 名字才是事实，数字是派生量，而没有人会重算它** ⇒ ⇒ ★ **修法不是把数字抄对，是把数字删掉** ⇒ ⇒⇒⇒ **⇒ 而「改对」只会把下一次漂推迟**：同一轮里 `grants/* (4 methods)` 当时**还是对的**，也一并删了 —— 留着它就是下一次漂的起点 ⇒ ⇒ ★ 配套：★ **注释里写着的「这个类注册了哪些方法」也是同一族的拷贝** —— R474 退役了两个 RPC，而 `DaemonRunner` 的注释还逐字列着 `permission/{check,prompt,list,revoke,clear}` ⇒ ⇒ ⇒ **⇒ 「文档不得描述已删行为」的适用范围包括**注释、**日志**、**门禁的期望值**这三样
  - ⇒ ★ **判据（四）：★ 用「键」索引的东西，要断言键不重复** —— 客户端读同意矩阵时**允许两个答案共用一个热键** ⇒ ⇒ 第二个答案**永远选不到**（`findOptionByHotkey` 返回第一个）⇒ ⇒ 「看起来活着、其实是死的键」⇒ ⇒ 现在整个矩阵按「读不出来」处理（与「一项坏 ⇒ 整体不可读」一致）⇒ ⇒ ⇒⇒ **通用形状：★ 集合是集合：★ 一个键指向谁若不确定，那个键就是死的** ⇒ ⇒ ★ 配套：★ **「整体不可读」比「半张清单」安全** —— 半张会让用户看见主人从没发布过的答案
  - ⇒ **适用面**：任何**「跑一组检查」的集合**（★ **要么进清单，要么进排除表并附理由** ＋ **跑了零个 ⇒ 没量到**）；任何**按「距离」取块的判据**（★ **按大括号配对** ＋ **别拿重复出现的字符串当锚点**）；任何**日志 / 注释里的计数**（★ **删掉，别抄**）；任何**按键索引的集合**（★ **键不重复**）。
- **Lesson 1841 -- 一条「留痕」的覆盖面按「谁做的决定」分层，每层只有知道自己答案的那一层能写；子类在父类的钩子之前 return，父类那条钩子就覆盖不到它；一个零调用方的实现被接上之前，先看它自己的洞；挂在实例上的钩子会被「复制实例」丢掉**（2026-12-09，AetherCode 波次 102 / R481）
  - ⇒ ★ **判据（一）：★ 「谁做的决定」是决定的一部分，而每一层只有知道自己答案的那一层能写** —— 策略知道自己做的裁决（规则 / 模式 / 矩阵 / 只读旁路 / 「没人可问」的兜底），但它**不知道**问询那一段的答案是人给的还是风险策略自动给的（只有 prompter 知道）⇒ ⇒ ★ **猜错就是谎报**：把自动放行记成「用户批准」，等于往审计轨迹里塞一条**没人做过的决定**（而审计轨迹的可信度全靠它不撒谎）⇒ ⇒ ⇒ **通用形状：★ 记录事实的那一层，必须是**知道**这个事实的那一层** —— 不是「离事件最近的那一层」，也不是「唯一能写的那一层」⇒ ⇒ ⇒ **⇒ 判据：★ 拆一条留痕的覆盖面时，先问「每种裁决是谁做的」，再问「谁知道」**
  - ⇒ ★ **判据（二）：★ 子类在父类的钩子之前 return，父类那条钩子就覆盖不到它 ⇒ 只接一半的线比不接更坏** —— `MatrixPermissionPolicy.check` 有**四条早退路径**（只读旁路 / 矩阵 DENY / 矩阵 ALLOW / skip-confirmation 命中）**根本不经过父类的 `check()`** ⇒ ⇒ 只在 `ProjectPermissionPolicy.check` 里接线 ⇒ 矩阵的裁决**一行都不留** ⇒ ⇒ ⇒ **通用形状：★ 钩子放在基类上，只覆盖「走到了基类」的那条路** ⇒ ⇒ ⇒ **⇒ 而「看起来被审计了」比「没被审计」更坏** —— 前者让人以为不必再查 ⇒ ⇒ ⇒ **⇒ 判据：★ 给一条路径加留痕之前，先数一遍**绕过它**的出口有几个**（早退 / 异常 / 另一条传输 / 另一个实现）**
  - ⇒ ★ **判据（三）：★ 一个零调用方的实现被接上之前，先看它自己的洞** —— 本轮把审计类接进生产，**同时**发现它三个洞：**落盘没有 0600**（轨迹里存着命令与路径，它跟会话记录一样敏感）· **一行坏行会把整份历史挪走**（追加写的日志被崩溃截断出半行 ⇒ **一次部分写入赔上全部历史**）· **`Map.copyOf` 会 NPE**（它拒绝 null **值**，而模型给的工具输入里就有 null ⇒ 拷贝会在**权限判定里**炸）⇒ ⇒ ⇒ **通用形状：★ 长期没人用的代码不是「干净的代码」，是**没人踩过的代码** ⇒ ⇒ ⇒ **⇒ 判据：★ 一个实现从「零调用方」变成「有调用方」，它的洞也从「潜在」变成「生产」**
  - ⇒ ★ **判据（四）：★ 挂在实例上的钩子会被「复制实例」丢掉 ⇒ 跨实例共享的那条轨迹要挂在进程上** —— 策略被 `withMode` / `withRules` 复制（用户切一下模式就发生）⇒ 复制品若不带审计引用 ⇒ **轨迹在用户切模式的那一刻断掉** ⇒ ⇒ 而这正是 `MatrixPermissionPolicy.withMatrix` 丢掉 skip-confirmation registry 那一族的坑 ⇒ ⇒ ⇒ **通用形状：★ 「这个对象带着那个能力」与「那个能力是全局的」是两种设计** —— 后者要求每次复制都记得搬（**一定会漏一次**），前者不用搬 ⇒ ⇒ ⇒ **⇒ 判据：★ 判「这能力该挂实例还是挂进程」：★ 跨实例要共享 ⇒ 挂进程**
  - ⇒ **适用面**：任何**审计 / 留痕 / 事件流**；任何**「记录谁做了什么」的机制**；任何**基类钩子 ＋ 子类早退**的结构；任何**从「零调用方」变成「有调用方」的实现**；任何**会被复制 / 重建的对象**。
- **Lesson 1842 -- 一道门禁的「上下文」取错一行，它就会靠错误的理由通过；而当量具和它自己的反向验**共享同一个错**时，反向验就抓不到那个错**（2026-12-09，AetherCode 波次 102 / R481）
  - ⇒ ★ **判据（一）：★ 量具的取样上下文必须就是被测对象所在的那一行** —— `check-gate-shape-claims.py` 用 `enumerate(lines)`（0 基）＋ `block_of(lines, lineno - 1)` 取上下文 ⇒ 一行的形状声明是拿**上一行**的轮次标记过的 ⇒ ⇒ ★ **后果**：一行自己**没有**标记、而隔壁行有 ⇒ 它照样绿 ⇒ ⇒ ⇒ ★ **而这类 bug 不会自己显形** —— 它让门禁**绿得更久**（R480 那一行就是靠第 129 行的标记过的）⇒ ⇒ ⇒ **⇒ 判据：★ 门禁里凡是「取上下文 / 取邻行 / 取所在块」的地方，先拿一行**带标记**、一行**不带标记**的手工例子跑一遍**
  - ⇒ ★ **判据（二）：★ 当量具和它的反向验共享同一个错，反向验就抓不到那个错** —— 那条 rule-2 反向验删掉的是**一行没有声明的**行的标记 ⇒ 它「咬住」的方式是**把隔壁行的标记算到别人头上** ⇒ ⇒ ⇒ ★ **它一直在绿，但绿得没有意义** ⇒ ⇒ ⇒ **⇒ 判据：★ 反向验的锚点必须落在**被测对象自己身上**（同样的缺陷，换一行、换一个声明）⇒ ⇒ ⇒ **⇒ 而一条反向验若只能靠一个**别的**缺陷才被咬住，它测的就不是它声称的那条规则**
  - ⇒ **适用面**：任何**按行 / 按邻行 / 按块取上下文**的门禁；任何**「事实必须落在某一行」的判据**；任何**自己带反向验的门禁**（★ **反向验要独立于量具的取样路径**）。
- **Lesson 1845 -- 「今天没人走」的那条路同样要接线；而搬一次执行位置，就要重新看一遍它读的那些字段**（2026-12-09，AetherCode 波次 105 / R484）
  - ⇒ ★ **判据（一）：★ 两条触发路径共用同一个计时器时，节流是守住的，缺的是「执行归谁」** —— 记忆衰减的两条路（调度器的 tick 与 `onQueryStart`）**共用 `lastDecayAt`** ⇒ ⇒ 所以残余**不是**「节流失效」，而是「同一份全量重算有两条触发路径」⇒ ⇒ ⇒ 而一次衰减要对**全集**重算分数 ⇒ ⇒ ⇒ **⇒ 查询线程在替后台任务买单**（查询延迟取决于记忆库有多大）⇒ ⇒ ★ **通用形状：★ 一个周期任务如果有一个「顺手做一下」的兄弟路径，那个兄弟路径通常长在调用者的线程上** ⇒ ⇒ ⇒ **⇒ 修法不是删掉那条路，是把它变成「问一句」，让执行留在后台线程**（★ **触发没被删掉，是被搬走了**）⇒ ⇒ ⇒ **⇒ 判定与执行的边界：判定是「到点没有」，执行是「谁跑」**
  - ⇒ ★ **判据（二）：★ 认领要在派发之前** —— 两个线程都看到「到点」时，谁先认领谁执行 ⇒ ⇒ ⇒ **通用形状：★ 凡是「先检查、后动作」的并发逻辑，检查与动作之间必须有一个原子的认领** ⇒ ⇒ ⇒ **⇒ 否则「至多一次」这件事只是「通常一次」** ⇒ ⇒ ★ 认领用一把锁（`decayLock`），派发在锁外
  - ⇒ ★ **判据（三）：★ 搬一次执行位置，就要重新看一遍它读的那些字段** —— 衰减搬到调度线程 ⇒ 它读的 `currentProjectCwd` 变成**跨线程**字段 ⇒ 它当时是**普通字段** ⇒ ⇒ **调度线程可能读到旧项目，于是衰减了错的那个项目的库** ⇒ ⇒ ★ **通用形状：★ 一个字段「以前只在一条线程上用」是隐含前提，不是它自己的性质** ⇒ ⇒ ⇒ **⇒ 换线程之前，先列一遍它读的可变字段**
  - ⇒ ★ **判据（四）：★ 公开方法的「名字说的」与「它做的」要能对上** —— `runPeriodicDecay()` 曾经就是周期任务调的那个方法；R484 之后周期任务调的是 `requestDecayPass`，而它只剩测试在调 ⇒ ⇒ **一个公开方法，名字写着「周期」，实际是「立刻跑一次」** ⇒ ⇒ ★ **通用形状：★ 一个方法的调用方变了而名字没变 ⇒ 名字就在骗人，而骗人的名字会被当契约读** ⇒ ⇒ ⇒ **⇒ 改名是产品决定（它是公开 API），但「名字与行为对不上」这件事必须写下来**
  - ⇒ ★ **判据（五）：★ 一个「按范围分别处理」的机制，要先量它覆盖了几个范围** —— 衰减覆盖 **USER 作用域（一个）** ＋ **PROJECT 作用域（只有当前那个 cwd）** ⇒ ⇒ 而项目作用域**按 cwd 分库** ⇒ ⇒ ⇒ **⇒ 用户用过十个项目，就有九个项目作用域永远不会被遗忘** ⇒ ⇒ ★ **而「记忆会自己淡掉」这个印象只对一半作用域成立** ⇒ ⇒ ⇒ **⇒ 枚举范围需要一份「有哪些范围」的清单 —— 那是一次产品裁定，不是一次重构**
  - ⇒ **适用面**：任何**后台任务**与它的「顺手做一下」的兄弟路径；任何**「先检查后动作」的并发逻辑**；任何**被挪到别的线程上跑的代码**；任何**公开 API 的命名**；任何**按范围分别处理的机制**。

- **Lesson 1846 -- 一道门禁锚在「方法名」上，一次重构就能把它带红；而量具看不见的值，等于没人检查的值**（2026-12-09，AetherCode 波次 105 / R484）
  - ⇒ ★ **判据（一）：★ 判据要锚在「调用」上，不是锚在「方法名」上** —— R484 把软删的实现从 `runPeriodicDecay` 搬进私有的 `runDecayPass`，而 `scripts/check-memory-audit-coverage.py` 第 6 条**锚在方法名上** ⇒ ⇒ 它当场变红 —— **而行为一点没坏**（墓碑审计行照写）⇒ ⇒ ⇒ ★ **一次重构就能把一道门禁带红，而它报的是一个不存在的缺陷** ⇒ ⇒ ⇒ **⇒ 改法：判据问「哪个作用域执行了这次动作」，而不是「哪个方法叫什么名字」**（⇒ 逐个调用点各管一段 ⇒ 两条里删掉一条也会红）
  - ⇒ ★ **判据（二）：★ 量具看不见的值 = 没人检查的值** —— 那道门禁读枚举线值用的是 `[A-Za-z]+` ⇒ `FILTERED_PII("filtered-pii")`（带连字符）**被静默丢掉** ⇒ ⇒ 「每个决策都有生产产生方」那条**实际只查了 3 个里的 2 个** ⇒ ⇒ ⇒ **⇒ 改法：量具必须能看见它声称覆盖的每一个值 —— 拿一个「粗」计数对账**（枚举体里的全大写名）⇒ ★ **与量具同一种解析方式的计数毫无意义**（它会连着一起丢）
  - ⇒ ★ **而它又中了 Lesson 1842 的判据（二）**：第 2 项反向验一直**被第 5 条抓住**（它改的那处 `Decision.FILTERED_PII` 恰好也在第 5 条的判据里）⇒ ⇒ **一条靠错误的理由通过的检查，等于没有检查** ⇒ ⇒ ⇒ **⇒ 改法：每一项反向验都带一个「它该触发的句子」** —— 抓到别的理由，算没抓到
  - ⇒ **适用面**：任何**按方法名 / 按函数名锚定**的门禁；任何**解析枚举 / 配置文件 / schema** 的量具；任何**自己带反向验的门禁**（★ **反向验要能说出「它该由哪条规则抓住」**）。

- **Lesson 1847 -- 判据的宽度是量出来的，不是挑出来的；而中文动词的「的」会把动词变成定语**（2026-12-09，AetherCode 波次 106 / R485）
  - ⇒ ★ **判据（一）：★ 一个判据的宽度，先量命中面再定** —— R485 要给能力轴加第二个信号（「产出物形态」），候选判据先在 49 条语料上跑了一遍（**每一条现有测试钉住的提示词** ＋ 新场景）⇒ ⇒ **翻转 6 条，全是新场景** · **已钉住的 35 条一条没被带偏** ⇒ ⇒ ⇒ ★ **而那 6 条里有一条是假的**（裸「写」把「这个文档是谁写的」读成「要写一份」）⇒ ⇒ ⇒ **⇒ 判据先量后定，比判据先定后补便宜得多** —— 一次语料扫描换掉了一个会被用户看见的误判
  - ⇒ ★ **判据（二）：★ 中文动词的「的」后缀会把动词变成定语** —— 「这个文档是谁**写的**」「这个方案是谁**起草的**」问的是**已经存在的**东西 ⇒ ⇒ 而「写一份设计稿」问的是**要产出**的东西 ⇒ ⇒ ★ **量词才是那份量词**（写一份 / 起草一份 / 生成一份），定语形式（…的）永远不带量词 ⇒ ⇒ ⇒ **⇒ 通用形状：★ 中文没有词边界 ⇒ 一个裸动词要靠「它后面跟的是什么」才能分辨是动词还是定语** —— 判据落在动词上时，**先问「后面跟的是量词吗」**
  - ⇒ ★ **判据（三）：★ 两个半边都要，缺一个就把另一种意图读成产出** —— 只命中名词 ⇒ 「帮我解释一下设计稿的结构」拿到写通道（用户要的是**讲解**）· 只命中动词 ⇒ 「帮我写个函数」拿到写通道（产物是代码不是文档）⇒ ⇒ ⇒ **⇒ 一个信号要两个半边 ⇒ 两个半边各自堵住一类误判** —— 这与 R411 的「问句镜像」是同一条纪律：**每一条放行都要有对应的镜像**
  - ⇒ ★ **判据（四）：★ 两个问题 ⇒ 两张表，不要塞进同一张** —— 落点回答 **WHERE**，形态回答 **WHAT**；合成一张表就会丢掉其中一半的约束（方向要求 / 形态要求）⇒ ⇒ ⇒ **⇒ 一份真相只能有一份拷贝的推论：★ 两个问题各有一张表，比一张表装两个问题更好核对**
  - ⇒ **适用面**：任何**关键词 / 词表驱动的判据**；任何**中文自然语言匹配**；任何**能力 / 权限的自动判定**；任何**需要「两种意图必须分开」的场景**。
- **Lesson 1848 -- 同一个键名在两个答案里可以是两件事，而判据是「键在不在」，不是「值像不像」**（2026-12-09，AetherCode 波次 107 / R486）
  - ⇒ ★ **判据（一）：★ 同一个键名在两个答案里可以是两件事 ⇒ 判据是「键在不在」** —— `getState` 的 `profile` 是**解析后的档案**（分类器选的那个），`setProfile` 的回答里的 `profile` 是**钉住的那个** ⇒ ⇒ R482 的读法「`profileOverride` 没值就退到 `profile`」⇒ 把「分类器选了 builder」读成「你钉了 builder」⇒ ⇒ ⇒ **一个没人钉过的档案被加了锁** ⇒ ⇒ ★ **改法**：**键在 ⇒ 那就是答案（连 null 都算 ——「键在且为 null」就是「auto」）**；键不在 ⇒ 那是另一个形状的回答 ⇒ ⇒ ⇒ **⇒ 通用形状：★ 「值像不像」区分不了两个形状，「键在不在」可以** —— 两个形状共用的键名，值域可能完全重叠
  - ⇒ ★ **判据（二）：★ 两个来源要长成一个形状，客户端才有一个读者** —— 守护进程把判定发在**两处**（`run_start` 帧与 `getState`）⇒ ⇒ 帧上没有「钉住」这一项 ⇒ ⇒ **两个答案形状不同** ⇒ ⇒ 客户端就得写两个读者 ⇒ ⇒ ⇒ **⇒ 修法不是「写两个读者」，是「把两个答案长成同一个形状」**（帧补上 `profileOverride`）⇒ ⇒ ⇒ **⇒ 推广：★ 同一个事实发布在多处时，形状要一样 —— 不一样就等于把「读它」这件事复制成多份**
  - ⇒ ★ **判据（三）：★ 一个渲染器已有的护栏，另一个渲染器未必有 ⇒ 照着另一个渲染器已有的护栏写** —— TUI 第一版在**每个** `run_start` 上替换判定 ⇒ ⇒ **子代理的 `run_start`（判定字段全 null）会把上一轮的判定擦掉** ⇒ ⇒ ★ **桌面端的 store 早就有这道护栏**（`if (k || p)` —— 它的注释写着「没有判定的运行不该把上一个判定抹掉」）⇒ ⇒ ⇒ **⇒ 通用形状：★ 同族功能的两个实现，一个有护栏另一个没有时，缺的那个不是「忘了」，是「没看过那一半」** ⇒ ⇒ ⇒ **⇒ 判据：★ 写第二个实现之前，先把第一个实现里那些「看起来多余的判断」逐条读一遍** —— 它们不是多余，是**代价**
  - ⇒ **适用面**：任何**同一份数据用两个名字 / 两种形状发布**的地方（RPC 回答 / 事件帧 / 状态快照）；任何**客户端要同时读多个来源**的地方；任何**两个渲染器各自实现同一件事**的地方。
- **Lesson 1849 -- 一个被发布的理由必须说得出「是哪一根轴放行的」；而「什么都没有」那句话，只能在真的什么都没有的时候说**（2026-12-09，AetherCode 波次 108 / R487）
  - ⇒ ★ **判据（一）：★ 裁决有两条轴，而发布出去的理由只有一句 ⇒ 那一句必须把开口的轴都说到** —— `Intent.reason` 原本只装**领域轴**的理由，能力轴只贡献一个布尔 ⇒ ⇒ 「帮我写一份 X 的设计稿」这一轮发布的是 **no intent signal**，而同一轮握着写工具 ⇒ ⇒ ★ **这句话与结构说两件事** —— 这就是 R413 那一族，只是这次说谎的是裁决自己的理由 ⇒ ⇒ ⇒ **⇒ 修法：★ 让能力轴回一个值（布尔 ＋ 产出它的信号），发布时把两根轴合成一句**（领域轴在前，能力轴在后）⇒ ⇒ ⇒ **⇒ 一个字段、一个主人、一个形状都没变，变的只是「一个从句可以说出自己来自哪一根轴」**
  - ⇒ ★ **判据（二）：★ 「什么都没认出来」这句话，只在真的什么都没有的时候为真** —— 它与写通道同时出现就是自相矛盾 ⇒ ⇒ ★ 所以放行时**那一句不发布**（标签照旧说「未识别」—— 标签本来就是领域轴那个 kind 的标签）⇒ ⇒ ★ **通用形状：★ 一句否定式的话（没有信号 / 没找到 / 没配对）在别的东西同时成立时会变成谎话 ⇒ 合成的时候要按「这一句此刻为真吗」逐句裁**
  - ⇒ ★ **判据（三）：★ 改措辞的一轮，要钉住「裁决没有动」** —— 本轮只改发布的理由，不改判定 ⇒ ⇒ **⇒ 判据是行为测试逐条钉住同一个提示词的 kind 与能力轴答案**（17 条语料）⇒ ⇒ ⇒ **⇒ 「只改措辞」的自我声明必须有一份能红的证据，否则它只是一句声明**
  - ⇒ ★ **判据（四）：★ 门禁的判据要落在「条件式」上，不是「方法体」上** —— R485 那道门禁的第 3 条量的是「方法体提到两张表」⇒ ⇒ R487 让方法体**第二次**提到产出动词表（理由里要说出信号）⇒ ⇒ ⇒ **那条突变（规则不再要求产出动词）当时活了下来** ⇒ ⇒ ⇒ **⇒ 通用形状：★ 一道门禁的判据一旦只量「提到过」，改一次实现就可能让它失准，而它报出来的是别的缺陷** ⇒ ⇒ ⇒ **⇒ 判据要量「那一处结构」，并让反向验真的把那一处改坏**
  - ⇒ ★ **判据（五）：★ 量具读不懂的形状，它就量不到** —— 新门禁用正则找 `return … ;`，而合成那一句的**字符串字面量里含着一个分号**（`"; "`）⇒ ⇒ ⇒ 量具把表达式截断了 ⇒ ⇒ ⇒ **⇒ 通用形状：★ 写判据用的扫描器，要跟被扫的那门语言的词法对齐**（跳过字符串字面量）⇒ ⇒ ⇒ **⇒ 量具自检里必须有一条「字符串里的分号不结束语句」**
  - ⇒ **适用面**：任何**一个字段装多个来源的结论**的地方（裁决 / 诊断 / 分数 / 状态）；任何**一句话可能与同一轮的另一件事矛盾**的地方；任何**「只改措辞」的改动**。
- **Lesson 1850 -- 「有能力但没接线」在那个依附物退役之后，就不是「待接线的能力」，是**第二份矛盾的答案**；退役要钉**词汇**而不是钉路径；**删掉文件只做了一半**；规则失去主体时要给它找新主体；手抄的清单不会只是过期，它是**第二份真相**；而名字是人读的东西，它会承诺得比代码做的多**（2026-12-09，AetherCode 波次 109 / R488）
  - ⇒ ★ **判据（一）：★ 一个孤儿表面不是「没接的能力」，是**多出来的那一份答案** —— `sdk/PlanClassifier` 是一个真的「这份计划要不要人批」分类器（判据是「≤ 3 步且不含破坏性工具」），**零生产调用方**；而它依附的东西（Java TUI）早已随 Node TUI 一起退役 ⇒ ⇒ ★ 产品的真身是权限层：**按工具调用**问，不按计划问 ⇒ ⇒ ⇒ **所以那个分类器不是「等接线」，它是产品里第二份互相矛盾的答案** ⇒ ⇒ ⇒ **⇒ 通用形状：★ 判「这个能力该不该接线」，先问「它依附的那个东西还在吗」** —— 依附物没了，它就是一份没人维护的平行答案 ⇒ ⇒ ⇒ **⇒ 而「读起来像有、生产里没有」比「根本没有」更坏**（读者会照着它做决定）
  - ⇒ ★ **判据（二）：★ 退役要钉**词汇**，不是钉路径** —— 「文件不在那儿」只说明它今天不在；它可以换个名字回来 ⇒ ⇒ 所以门禁量的是**词汇在生产源码里零命中**（`NEEDS_APPROVAL` · `CompactRpcClient` · 旧方法名）⇒ ⇒ ★ 而且 **Java 的作用域要剥了注释再扫** —— 一份 javadoc **必须能说出旧名字**（那是读者学到改名的唯一途径）⇒ ⇒ ⇒ **⇒ 通用形状：★ 判据要落在「那份东西还在不在」，而不是「那个路径还在不在」**
  - ⇒ ★ **判据（三）：★ 规则失去主体时，给它找一个新主体，而不是让它跟着主体一起消失** —— 「描述说『零生产调用方』⇒ 代码里确实零引用」这条机械检查的主体（`PlanClassifier`）退役了 ⇒ ⇒ ★ 改挂到 **`Intent.isConfident`**（它的 javadoc 写着同一句话，而它零生产调用方 ⇒ 正是登记册第 147 行那一条）⇒ ⇒ ⇒ **⇒ 通用形状：★ 一条检查的主体退役时，删掉它就等于删掉那条检查** —— 它量的是一类性质（描述与代码是否一致），不是那一个类
  - ⇒ ★ **判据（四）：★ 不留 `@Deprecated` 别名** —— 改名 `runPeriodicDecay()` → `runDecayPassNow()` 时留一个旧名，等于**同一个缺陷戴了顶帽子**（它仍然是第二个名字，而且没人调）⇒ ⇒ ★ 而「公开 API」这个词只在**没有发布出去的模块**里才意味着「对外」：根 POM 里**没有 `distributionManagement`** ⇒ SDK 从未发布到 Maven 中央仓 ⇒ ⇒ ⇒ **⇒ 通用形状：★ 改名的成本看「这个 API 到底对外没有」—— 对外发布的才需要过渡期，仓内的改名就是改名**
  - ⇒ ★ **判据（五）：★ 一份手抄的清单不会只是「过期」，它是**第二份真相**；补齐了还是会漂** —— README 的斜杠命令表手抄了 24 条，**十条在产品里不存在**（三个 TUI / CLI / 桌面端全零命中），而 TUI 的真注册表里是另一批 ⇒ ⇒ ⇒ **⇒ 修法是「整张表退役，指向那份生成出来的」**（`/help` 的清单是从注册表生成的 ⇒ 它不会漂 —— 这正是 R378 那条教训用在 README 上）⇒ ⇒ ⇒ **⇒ 判据只钉**形状**（「不得再出现手抄的表」＋「必须指向 `/help`」），不逐条核** —— 逐条核就是又养一份清单 ⇒ ⇒ ⇒ **⇒ 假阳性比假阴性贵**：一条会逼着人改对的地方的判据，会训练人忽略它
  - ⇒ ★ **判据（六）：★ 名字是人读的东西，而名字会承诺得比代码做的多** —— `PermissionMode.PLAN` 这个名字承诺「锁在计划模式，agent 只能计划、不能执行」，而代码把它与 `DEFAULT` / `ASK_BEFORE_TOOL` 走**同一条** `resolveAsk` ⇒ ⇒ ★ README 那一行写着同一个承诺 ⇒ ⇒ ⇒ **⇒ 枚举的 javadoc 也要跟着改** —— 一个枚举的名字是一份契约，它说的每一句都要有代码撑着
  - ⇒ ★ **判据（七）：★ 补丁脚本可能静默丢掉自己的一次改动，而它「跑过了」** —— 第一版补丁脚本先切行、后改轴、最后用**旧行**拼回去 ⇒ ⇒ 那次轴的改动就被丢了，而断言是在替换**之前**查的 ⇒ ⇒ ⇒ **⇒ 通用形状：★ 断言要断在「结果」上，不是断在「意图」上** —— 写完**读回磁盘**，断言那一行确实变了
  - ⇒ ★ **判据（八）：★ 删掉一个文件只做了一半 —— 另一半是「别再指向它」** —— 删文件之后，树里还有**注释指向那个已删的路径**（本轮量到的命中面：三个测试脚本 · 一份设计文档 · 两份论文摘要 · `AGENTS.md` 里那条 Lesson，其中一个指针指的是**本轮自己刚删掉的**测试文件）⇒ ⇒ ★ **下一个读者会去找那个文件，而他没有办法知道它已经没了** —— 他只会找得更久 ⇒ ⇒ ⇒ **⇒ 通用形状：★ 退役有两步 —— 删掉它，和让整棵树不再把它当回事**；第二步没人会主动做 ⇒ ⇒ ⇒ **⇒ 而「名字」与「路径」要分开判**：**名字可以留在散文里**（一份 javadoc 必须能说出旧名字，那是读者学到改名的唯一途径），**路径不行**（路径是一个可以去的地方）⇒ ⇒ ⇒ **⇒ 所以门禁有两类规则**：**词汇**在生产源码里零命中（剥了注释再扫），而**路径**在**源码作用域里连注释一起扫**（Java 的 main 与 test · TUI 的 `src` 与 `scripts` · 桌面渲染层）⇒ ⇒ ⇒ **⇒ 登记册自己除外** —— 一场退役总得有地方记录它退役了什么
  - ⇒ **适用面**：任何**零调用方的公开表面**；任何**被退役的依附物留下的残骸**；任何**文档 / README 里手抄的清单**；任何**规则的主体被删掉**的时刻；任何**枚举 / 常量的名字承诺**；任何**删掉一个文件的那一刻**。
- **Lesson 1852 -- 编译器的诊断会指着一个**不存在的东西**（少一个 `new` ⇒ 它说「缺方法」）；而最小复现必须忠实于真实形状 —— 一个「失败」的量具，得先确认它失败的原因就是被问的那个原因**（2026-12-09，AetherCode 波次 110 / R489）
  - ⇒ ★ **判据（一）：★ 「找不到符号：方法 X」有时候说的是「你写的是方法调用形状」** —— 新写的测试里有四处 `PermissionResult.Allow(Map.of())`，**漏了 `new`** ⇒ javac 报「cannot find symbol: METHOD Allow(Map<Object,Object>), location: interface PermissionResult」⇒ ⇒ ★ 那个接口上**没有** `Allow` 这个静态方法 ⇒ ⇒ 读者被派去找一个从一开始就不该存在的工厂，而真正的过错是三个字符之前的那个 `new` ⇒ ⇒ ⇒ ★ **通用形状：★ 诊断的措辞会把你带去**修那个被点名的东西**，而它点名的那个东西根本不该存在** ⇒ ⇒ ⇒ **⇒ 判据：★ 当编译器报「某个类型上缺一个方法」而你知道那个类型长什么样时，先读调用点，再去找方法**
  - ⇒ ★ **判据（二）：★ 最小复现必须忠实于真实形状 —— 而「不忠实」最常见的样子是「它也编译不过」** —— 本轮为这个报错写了一个最小复现，它报了「FAILS」⇒ ⇒ ★ **但那是因为脚本把所有源文件都命名成 `S0.java`，javac 拒绝编译「public 类名与文件名不符」** ⇒ ⇒ ⇒ ★ **它报的是「与被问的问题无关的理由」** ⇒ ⇒ ★ ⇒ **通用形状：★ 一个量具报「失败」时，得先确认它失败的原因就是被问的那个原因** ⇒ ⇒ ⇒ **⇒ 而更糟的是：它如实报告 ⇒ 它看起来像结果**
  - ⇒ ★ **判据（二之二）：★ 这个坑本轮踩了两次 —— 第二次是断言本身写错了** —— 同一段里我又断言「`AGENTS.md` 里没有替换字符」⇒ ⇒ ★ 而那个文件**从 HEAD 起就有一个** —— 那是它**故意举的例子**（仓里有文件被 GBK 咬过时读出来长什么样）⇒ ⇒ ⇒ ★ ⇒ **⇒ 正确的断言是「数量没有增加」，不是「一个都没有」** ⇒ ⇒ ⇒ ★ ⇒ **⇒ 通用形状：★ 断言要断在「这次改动加了什么 / 没加什么」，而不是断在「文件里有没有这个东西」—— 因为它可能本来就在，而且可能是故意的**
  - ⇒ ★ **判据（三）：★ 「形状一样」不等于「复现忠实」** —— 连着三个假设被推翻：① 「`new` 嵌在另一个 `new` 的实参里 ⇒ javac 解析不了嵌套类型」② 「外层构造器重载 ⇒ 内层 `Map.of()` 失去目标类型」③ 「`sealed interface` 的成员 record 在嵌套上下文里解析不了」⇒ ⇒ ★ 三个的手写复现**全都编译通过**，而真实文件**编译不过** ⇒ ⇒ ⇒ ★ ⇒ **⇒ 通用形状：★ 手写复现与真实文件长得像，不等于它复现了真实文件** ⇒ ⇒ ⇒ **⇒ 判据：★ 复现要用**真实文件**改造出来（逐个变量替换），不要手写一个「看起来像」的**
  - ⇒ ★ **判据（四）：★ 找到根因之后，先把**已经写下的解释**改掉** —— 本轮在根因找到之前，先写了一段 javadoc 说「嵌套 new 不能编译」，还写了一个绕开它的 helper ⇒ ⇒ ★ 那是**基于错误理解写进仓里的知识** ⇒ ⇒ ⇒ ★ ⇒ **通用形状：★ 一个错的解释比没有解释更贵 —— 它会把下一个人带进同一个坑**
  - ⇒ **适用面**：任何**编译器 / 静态检查的诊断**；任何**最小复现**；任何**基于复现写下的结论**；任何**要被留在代码里的解释**。
- **Lesson 1853 -- 把一段逻辑抽成一份共享实现时，被抽走的那段里的「错误」可能顺带消失 —— 而「形状一样」不证明「行为一样」**（2026-12-09，AetherCode 波次 110 / R489）
  - ⇒ ★ **判据（一）：★ 抽取共享实现，要逐条比对行为，不只看形状** —— 权限判定原来有三份拷贝（执行器的队列观测路 · 执行器的 sink 观测路 · 适配器路）⇒ ⇒ 本轮把它抽成 core 的 `PermissionGate`（**纯判定**：不计数、不审计、不记日志 ⇒ **副作用归调用方**）⇒ ⇒ ★ 抽完之后逐条比对了三份旧拷贝 ⇒ ⇒ ★ **唯一的行为变化是「工具的检查回一个 null」** —— 旧拷贝里那会在执行器强转时炸成 `NullPointerException`，现在是一个**可以报告的 ERROR** ⇒ ⇒ ⇒ ★ ⇒ **通用形状：★ 抽取的第一问不是「代码一样吗」，是「有哪几处行为不同，而每一处不同是否是我们想要的」**
  - ⇒ ★ **判据（二）：★ 「错误」跟着被抽走的那段一起搬，还是会被新的封装吃掉？** —— 本轮抽完后 `Decision` 的工厂方法（`allow` / `deny` / `ask`）**没有把 `policyError` 带出去** ⇒ ⇒ ★ 后果是：**策略抛异常时的那条 WARN 消失了**（旧的三份拷贝都会 `LOG.warn("policy.check threw for ...")`）⇒ ⇒ ⇒ ★ ⇒ **通用形状：★ 旧的实现里那些「错误处理」往往不是设计，是顺带的** ⇒ ⇒ ⇒ **⇒ 而封装会顺手把它归一化掉 —— 而那一归一化没人测** ⇒ ⇒ ⇒ **⇒ 判据：★ 抽取时把每一处「错误 / 警告 / 日志」列出来，逐一确认它们去了哪**
  - ⇒ ★ **判据（三）：★ 「每条分支都带着它」是语义 ⇒ 门禁量不了 ⇒ 得由行为测试钉** —— 修法是 `Decision` 的每个工厂都多一个带 `policyError` 的重载 ⇒ ⇒ ★ **而这件事没有门禁** ⇒ ⇒ ⇒ ★ ⇒ **通用形状：★ 门禁量形状，测试钉意思 —— 而「错误有没有被带出去」是意思** ⇒ ⇒ ⇒ **⇒ 判据：★ 新抽出来的东西，要有一条测试专门问「那条错误还在吗」**
  - ⇒ **适用面**：任何**抽取 / 合并 / 去重**；任何**跨模块的共享实现**；任何**把副作用从判定里拆出去**的重构；任何**错误处理与日志**。
- **Lesson 1854 -- 「覆盖全部范围」这个承诺要说清「全部」是怎么枚举出来的；而这份清单要由知道它的那一层**供**，不能扫；遍历的每一步都要能独立失败；旋钮的含义不会因为范围变大而自动变宽；不要顺手创建你正在看的东西**（2026-12-09，AetherCode 波次 111 / R490）
  - ⇒ ★ **判据（一）：★ 一个「按范围分别处理」的机制，要先量它覆盖了几个范围** —— 一轮衰减跑两个库：**用户作用域**（全局只有一个）与**当前项目的作用域** ⇒ ⇒ ⇒ 而项目作用域是**按 cwd 分库**的 ⇒ ⇒ ⇒ ⇒ **别的项目的项目作用域，从来不会被衰减** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ 而用户作用域那条是覆盖的 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **「记忆会自己淡掉」这个印象只对一半作用域成立** ⇒ ⇒ ⇒ ★ **通用形状：★ 一个「覆盖全部」的承诺，要说清「全部」是怎么枚举出来的** —— 「会话索引知道的」与「磁盘上有的」是两件事 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 那一半的边界要**如实登记**，不许含糊过去**
  - ⇒ ★ **判据（二）：★ 清单要由知道它的那一层**供**，不要自己去扫** —— 项目作用域的记忆**住在项目里面** ⇒ ⇒ ⇒ 全局记忆库里**没有任何东西**记着「有哪些项目」（`listProjects` 注释承诺的 `.aethercode/projects.json` **全仓只出现在那一行注释里** —— 从未被读，也从未被写）⇒ ⇒ ⇒ ⇒ **「扫目录」这条路堵死** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 改由守护进程供**：**会话索引**知道每个跑过会话的 cwd ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ★ **供的是供应商，不是快照**（守护进程运行中会知道新项目；快照会让一份过期清单被衰减一整轮）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 与 R483 / R489 同一条教训**
  - ⇒ ★ **判据（三）：★ 一个遍历里，每一步都要能独立失败** —— 整轮衰减只有一个 try ⇒ ⇒ ⇒ 一个抛异常的项目会让**每一轮**都在它那里结束 ⇒ ⇒ ⇒ ⇒ 后面所有项目**永远**不被衰减 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 把 N 件事放进一个 try，等于让第 1 件事的失败决定第 N 件事的命运** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 判据：★ 遍历的每一项都要有自己的失败边界**
  - ⇒ ★ **判据（四）：★ 旋钮的含义不会因为范围变大而自动变宽** —— 每个项目拿全份预算 ⇒ ⇒ ⇒ 那个旋钮的意思变成「N 倍的工作量」⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 预算要拆开**（每个项目至少一条 ⇒ 不然项目一多，大项目会一直饿死小项目）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 配套：★ 拆开之后旋钮的含义要写进注释**，否则下一个读代码的人以为它是「每轮总量」
  - ⇒ ★ **判据（五）：★ 不要顺手创建你正在看的东西** —— 打开项目库的那个调用会 `createDirectories` ⇒ ⇒ ⇒ 扫十个老项目会留下十个空项目目录 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 先问「这个项目有没有记忆」，再打开它** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而那个判据要用与 store 相同的路径计算**（`MemoryPaths`）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 同一个问题只能有一个答案**
  - ⇒ **适用面**：任何**「按范围 / 按租户 / 按项目分别处理」的机制**；任何**需要枚举一份清单**的地方（★ **先问「谁手里有这份清单」**）；任何**遍历**（★ **每一步的失败边界**）；任何**预算 / 限流旋钮**（★ **范围变大时旋钮的含义**）；任何**会创建目录的读取路径**。
- **Lesson 1855 -- 判据要量在**它要量的那一段**上，而不是整个文件；量具的花括号计数不能数进字符串；needle 太松会同时匹配两样东西；而 JSON 行里的路径是被转义过的，文本 contains 读到的是转义不是值；一个新测试必须证明它**不是空转****（2026-12-09，AetherCode 波次 111 / R490）
  - ⇒ ★ **判据（一）：★ 一条判据要量在它要量的那一段上** —— `publicProjectStore(currentProjectCwd)` 在**召回**路径上是**对的**（模型只看当前项目的记忆）⇒ ⇒ ⇒ 一道量整个文件的门禁会打在正确的代码上 ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 假阳性比假阴性更贵** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 配套：★ 量「一段」的判据要有办法把那段切出来**（本轮：按方法头 + 花括号深度切）
  - ⇒ ★ **判据（二）：★ 量具自己的边界会出错，而它出错的样子是「量得比想的少」** —— 花括号计数器把**日志消息里的 `}`** 也算了 ⇒ ⇒ ⇒ 方法体被提前截断 ⇒ ⇒ ⇒ ⇒ **量到半个方法** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而半个方法通常通过** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 量具的边界错误，表现为「少看了」，而那看起来像「没问题」** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 修法：计数前先把字符串字面量挖空（挖成等长 ⇒ 下标还对得上）**
  - ⇒ ★ **判据（三）：★ needle 要窄到只匹配一样东西** —— `sessionStore()` 同时匹配 `engine.sessionStore()`（会话索引）与 `s.sessionStore()`（拆解用的那个）⇒ ⇒ ⇒ 突变「活了下来」⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而「门禁没抓住」与「needle 匹配错了地方」在报告上一模一样** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 所以 needle 要写全**（`engine.sessionStore()`）
  - ⇒ ★ **判据（四）：★ 审计行是 JSON 行 ⇒ 里面的路径是被转义过的** —— Windows 路径在 JSON 里是 `C:\Users\...` ⇒ ⇒ ⇒ 断言用裸文本 contains 读到的是**转义**、不是**值** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而那一刻产品是对的、断言是错的** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 断言要读它读的那个结构（解析 JSON），不是读它的字节** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 配套：★ 「产品坏了」与「断言坏了」在报告上一模一样 —— 先确认失败的原因就是被问的那个原因**
  - ⇒ ★ **判据（五）：★ 一个新测试必须证明它**不是空转** —— 「一个坏项目不饿死其它项目」那条用例，本轮**实测了它的敏感性**（把那个 catch 收窄 ⇒ 该用例转红、其余四例仍绿）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 「它通过」不等于「它在量」** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而突变要改在它要测的那一处**（本轮第一版突变留下了没有 catch 的 `try` ⇒ **编译不过** ⇒ 报的是与被问的问题无关的理由）
  - ⇒ **适用面**：任何**按段 / 按方法取范围**的判据；任何**手写扫描器**（★ **边界**）；任何**字符串匹配型的 needle**（★ **窄**）；任何**断言读结构化数据**的地方；任何**新写的测试**（★ **敏感性**）。
- **Lesson 1856 -- 把一份信息从 A 搬到 B ⇒ 要数清 B 处的**每一扇门**；而「搬到新家」这件事本身会**造出一个新洞**，而那个洞不在任何一份旧的清单上**（2026-12-09，AetherCode 波次 112 / R491）
  - ⇒ ★ **判据（一）：★ 搬家前先数门** —— 理由从 chip 搬到滚动区那一轮 ⇒ ⇒ chip 有**两扇门**（帧路径 + boot 路径）⇒ ⇒ 而轮次行只做了**一扇** ⇒ ⇒ ⇒ 客户端重连之后理由没了 ⇒ ⇒ ⇒ ⇒ ★ **而那正是 boot 读判定的理由**（它自己的注释写着「a reload keeps the last turn's answer, which is exactly when the user wants to know why」）⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 搬家要把每扇门都搬一遍 —— 「新家只接了一扇门」与「旧家是两扇门」在报告上一模一样**
  - ⇒ ★ **判据（二）：★ 修一个洞时顺手造出的洞，要当场找出来 —— 找它的办法是问「**现在谁还拿得到这份信息**」，而不是「我们改了哪些地方」 ⇒ ⇒ ⇒ ★ **旧的清单上没有「理由在 chip 上」这一条** ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 一份清单里没有的事，修它的时候会造出新的**
  - ⇒ ★ **判据（三）：★ 能数的就数 —— 门禁量的是 `verdictTurnLine(` 出现**几次**（≥2）⇒ ⇒ ★ **⇒ 通用形状：★ 门的数量是一个可以数的数 —— 不要靠人记**
  - ⇒ **适用面**：任何**信息搬家 / 不同屏的分工**；任何**有多个入口的功能**（★ **数门**）；任何**修洞**（★ **新造的洞**）。
- **Lesson 1857 -- 量具的 needle 必须落在**代码在做什么**上，不是**代码声明了什么**上；签名里的返回类型会冒充类型测试；而一份契约的类型声明是第二份拷贝，抓它的是类型检查器，不是测试**（2026-12-09，AetherCode 波次 112 / R491）
  - ⇒ ★ **判据（一）：★ 返回类型会冒充类型测试** —— 门禁的 needle 是「`boolean`」 ⇒ ⇒ ⇒ 而那个 reader 的签名是 `): boolean | null {` ⇒ ⇒ ⇒ ⇒ ★ **签名里的那个 `boolean` 让 needle 满足了，而代码里的类型测试已经没了** ⇒ ⇒ ⇒ ⇒ ★ **⇒ 反向验里那个突变活了了** ⇒ ⇒ ⇒ ⇒ ★ ★ **⇒ 通用形状：★ needle 落在声明上 ⇒ 声明一变，needle 就白送一个「通过」** ⇒ ⇒ ⇒ ⇒ ★ **⇒ 修法：量**语句**（签名之后、花括号之内），needle 写成测试本身**（`typeof x === "boolean"`）
  - ⇒ ★ **判据（二）：★ 契约的类型声明是第二份拷贝，且抓它的是**类型检查器** —— 桌面端加了一个线上字段 ⇒ ⇒ `EngineState` 上没有那个字段 ⇒ ⇒ ⇒ ★ **运行时测试全绿**（测试不经过那段赋值）⇒ ⇒ ⇒ ⇒ ★ **是 `tsc -b --noEmit` 报的第一声**（`Property 'intentRecognized' does not exist on type 'EngineState'`）⇒ ⇒ ⇒ ⇒ ★ ★ **⇒ 通用形状：★ 「线上多了一个键」要同时落到**运行时类型**上 —— 而运行时类型是编译期契约 ⇒ ⇒ ⇒ ⇒ ★ **⇒ 判据：★ 跨语言的线上形状变更，先跑那一侧的 `tsc`**（⇒ 比任何测试都快）
  - ⇒ **适用面**：任何**手写扫描器 / needle**；任何**声明 vs 行为**；任何**跨语言的线上形状变更**（★ **类型检查器**）；任何**类型声明**。
- **Lesson 1858 -- 一个测试会把产品状态写进工作目录，而下一个测试会读到它 ⇒ 三条既有测试因为一条新测试而红，而产品是好的**（2026-12-09，AetherCode 波次 113 / R492）
  - ⇒ ★ **症状**：R492 新写的一条测试（回答「本项目范围允许」）让**三条既有测试**变红 —— 红的样子是「策略里多了一条规则」⇒ ⇒ ★ **第一反应会是「产品坏了」** ⇒ ⇒ ⇒ ★ **回源核发现是测试互相污染**：★ **项目作用域的规则文档是从 `user.dir` 解析的** ⇒ ⇒ ⇒ 而那条新测试**没有把 `user.dir` 指走** ⇒ ⇒ ⇒ ⇒ **它把一条规则写进了工作目录** ⇒ ⇒ ⇒ ⇒ ⇒ **下一个用例新建引擎时把那份文档读了回来** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 「断言红了」与「上一个用例把状态写进了共享的地方」在报告上一模一样**
  - ⇒ ★ **判据（一）：★ 跑完一轮测试之后，工作目录里不该多出产品状态文件** —— 项目里 `.aethercode/permissions.json` 这类文件**要么本来就在，要么是测试写进去的** ⇒ ⇒ ⇒ ★ **⇒ 收尾自查：★ `git status` 看不出它（它被 `.gitignore` 挡住了）⇒ ⇒ ⇒ ⇒ ★ **被忽略的目录正好是产物最容易藏的地方**
  - ⇒ ★ **判据（二）：★ 产品从 `user.dir` 解析路径 ⇒ 测试就必须把 `user.dir` 指走** —— ★ **而且要无条件指** ⇒ ⇒ ⇒ ★ **原来的 R477 那道测试只在**一个**用例里指** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 「谁指」变成了「哪个用例恰好需要」** ⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 一个共享的环境变量 ⇒ 它的每个用例都得自己设 —— 「只有一个用例需要」是错觉**
  - ⇒ ★ **判据（三）：★ 测试的红要先问「红的原因是不是被问的那个原因」** —— 这三条红的**断言文字**（「the remembered answer must install a rule」）与被测的产品行为**无关**（产品装规则是对的）⇒ ⇒ ⇒ ⇒ ★ **⇒ 读法：★ 断言的措辞是产品行为的镜子 —— 措辞与被问的问题不符时，先怀疑量具**
  - ⇒ **适用面**：任何**测试与产品共享工作目录 / 家目录 / 环境变量**的场合；任何**产品把状态落盘**的功能（★ **持久化**）；任何**跨用例共享的 fixture**。
- **Lesson 1859 -- 「记住了哪个范围」是裁决的一半 ⇒ 而要记的是**真正生效的那一个**，不是被问到的那一个；查询的**语义**与**线上的参数名**要放在一处**（2026-12-09，AetherCode 波次 113 / R492）
  - ⇒ ★ **判据（一）：★ 「这一次允许」与「从此以后允许」在安全上是两种裁决** ⇒ ⇒ ⇒ ★ **轨迹里没有范围，等于没记** ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 凡几是「同一个答案会改变未来行为」的东西，都是裁决的一部分 —— 不是另一件事**
  - ⇒ ★ **判据（二）：★ 记录类事实要记「生效的那一个」** —— 守护进程装规则**可能失败**（不认识的范围、存不下去的规则）⇒ ⇒ ⇒ ★ **失败 ⇒ 记住的是零** ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 审计 / 轨迹记的是**运行时做了什么**，不是它想做什么** —— ★ **与「超时不是人的决定」是同一条规矩**（★ **同一个道理：别把一次尝试记成一次事实**）
  - ⇒ ★ **判据（三）：★ 规则要落在**一个命名的地方**才能被量** —— 「范围只在装成功时才走」写成**行内的一个 `if`**，门禁只能钉它的拼写 ⇒ ⇒ ⇒ ★ **抽成 `effectiveScope(remembered, scope)`** ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 一条**行为**规则若要进门禁，它得先有一个能被指到的名字**
  - ⇒ ★ **判据（四）：★ 查询的语义与线上的参数名放在一处** —— `PermissionAuditQuery` 在权限模块里**同时拥有**「哪些行算匹配 / 按什么顺序 / 最多几条」**与参数名** ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 协议的参数名与语义分开写 ⇒ 两份拷贝 ⇒ 会漂**（★ **与「门禁的规则清单不要抄进登记册」同族**）
  - ⇒ ★ **判据（五）：★ 「没有读者」这件事本身要能被量** —— 门禁的一条不变量量的就是**桌面端的生产调用点里必须有那个方法名** ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 「加了查询」不等于「有人查」 ⇒ 读者本身是一条不变量**
  - ⇒ **适用面**：任何**审计 / 轨迹 / 事件记录**；任何**「请求 → 生效」的转换**；任何**查询面（RPC / CLI / SQL）**；任何**门禁要量的行为规则**。

- **Lesson 1860 -- 「被批准的东西」要有一个**稳定的身份**，而那个身份是**集合**，不是那一次调用的参数；它必须能跟系统自己手上那份参照物对上**（2026-12-09，AetherCode 波次 114 / R493）
  - ⇒ ★ **判据（一）：★ 审批的粒度 = 被批的那份东西的身份**，不是那一次调用的参数 ⇒ ⇒ ★ 状态变了（同一份计划改了一条）**仍然是同一份计划** ⇒ ⇒ ★ 子项是条目的细节，不是独立单位 ⇒ ⇒ ★ 顺序无关 ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 凡是要记住「上次批过的是哪一个」，就得先定出它的身份；而身份是集合时，要说清集合里哪些算**
  - ⇒ ★ **判据（二）：★ 参照物必须是系统自己算得出来的那一份**，而不是被审的一方报告的那一份 ⇒ ⇒ ★ 计划清单只在计划工具真跑过之后才写 ⇒ ⇒ ⇒ **那份清单就是用户批过的那份** ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 去重 / 审批 / 复用的参照物，要能由系统自己算出来；靠对方报告的参照物，等于让它自己给自己开绿灯**
  - ⇒ ★ **判据（三）：★ 一个常驻的「以后都驳回」会把被审的东西冻住** ⇒ ⇒ ⇒ 所以那个选项**不存在**（只给「批这一次 / 这个会话里以后都批 / 驳回这一份」）⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 记住一个否定答案，等于记住「永远不要」⇒ ⇒ ⇒ 而有些东西的价值恰恰在于它会变 ⇒ ⇒ ⇒ ⇒ 常驻的否定要非常小心**
  - ⇒ ★ **适用面**：任何**审批 / 确认 / 去重**；任何**「上一次批过的是哪一个」**；任何**会话级记忆**；任何**选项集（尤其是带常驻选项的）**。
- **Lesson 1861 -- 「这句话归谁说」要先定下来：共享的那句必须住在**两个模块都能看见**的地方；而「一个工具提议了什么」要由工具自己说；能被复用的通道就别再开一条**（2026-12-09，AetherCode 波次 114 / R493）
  - ⇒ ★ **判据（一）：★ 同一句话被两个模块用 ⇒ 它必须住在两个模块都能看见的地方** —— ACP 只依赖 core ⇒ ⇒ 那句「计划被驳回了，接下来该做什么」住在 core（`PlanReview.rejectionMessage`），ACP 引同一处 ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 共享的措辞放**最底层的那个模块**，而不是放**写这句话的那个模块**；否则第二个模块就得复制一份**
  - ⇒ ★ **判据（二）：★ 权限层不该知道哪个工具叫什么名字** ⇒ ⇒ ★ 名字是两份拷贝会漂的地方 ⇒ ⇒ ★ 让**被约束的一方**声明自己的性质（`Tool.isPlanProposal` 默认 false）⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 判「这一类操作要人批」时，让操作方自己说，不要让约束方维护一张工具名单**
  - ⇒ ★ **判据（三）：★ 能被复用的通道，就用它** ⇒ ⇒ ★ 计划条目**内联在 ask 的 `reason`** 里 ⇒ ⇒ ⇒ 两个渲染器**本来就已经画 reason** ⇒ ⇒ ⇒ 不必给每个渲染器各加一块 UI ⇒ ⇒ ⇒ ★ **而桌面端原先把一份计划渲染成「没有可用输入」⇒ ⇒ ⇒ 那是谎话** ⇒ ⇒ ⇒ ⇒ 谎话要单独修（画成清单），但**不要**为了修谎话去开一条新通道
  - ⇒ ★ **判据（四）：★ 门禁量「谁拥有那句话」，而不是「那句话长什么样」** ⇒ ⇒ ★ 所以改标题措辞必须保持绿（反向验第 9 条）⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 一道门禁要钉**归属**，不要钉**措辞**；措辞会变，归属不会**
  - ⇒ ★ **适用面**：任何**跨模块共享的措辞 / 错误消息**；任何**「谁来声明性质」**；任何**多个渲染器共用一条数据通道**；任何**门禁要量的归属关系**。

- **Lesson 1862 -- 「跳过这些目录」若是对**结果**的过滤，它就不是剪枝：遍历会先把那些目录爬完；而一道跑半小时的门禁 = 一道没人跑的门禁**（2026-12-09，AetherCode 波次 114 / R493）
  - ⇒ ★ **判据（一）：★ 剪枝要发生在遍历里，不是遍历之后** —— `Path.rglob("*")` **先下降、再把路径交出来** ⇒ ⇒ 跳过清单只是对**答案**的过滤 ⇒ ⇒ ⇒ 改法是 `os.walk` ＋ `dirnames[:] = [...]`（在下降前改掉待走的目录清单）⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 「跳过 X」这个承诺，只有在**没进过 X**的时候才算兑现；先进去再扔掉 ＝ 没跳过**
  - ⇒ ★ **判据（二）：★ 门禁的耗时是它的一部分判据** —— 实测：`check_mixed_eol.py` 跑了 **28 分钟只用了 5 秒 CPU**（I/O bound）⇒ ⇒ ⇒ 而门禁清单**每一波都要跑一遍** ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 一道慢门禁不是「慢一点」，是**给每一波都加一笔税**，而它自己不会变红**
  - ⇒ ★ **判据（三）：★ 判据要量「门禁做了什么」，不是「源码里写了什么」** —— 判据写成「共享模块里有剪枝那一行」，那是量**拼写** ⇒ ⇒ ⇒ 改成**造一棵合成的树**（普通目录 ＋ 两个跳过目录 ＋ 一个干净文件）⇒ ⇒ **真的把那道门禁跑一遍** ⇒ ⇒ ⇒ 它必须报出普通目录那个、且**对两个跳过的目录闭嘴** ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 能跑一次就量一次；量源码的判据会被注释与措辞骗过**
  - ⇒ ★ **判据（四）：★ 夹具要先被断言，否则行为断言是空的** —— 夹具里的文件若不再是「混合行尾」的那个，门禁会因为「没发现问题」而变绿 ⇒ ⇒ ⇒ ⇒ 夹具坏掉时要报**另一句话**（「SETUP BROKEN」），因为**夹具坏了与门禁坏了是两件事** ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 量具的空转与量具的失灵，报告上要能分开**
  - ⇒ ★ **判据（五）：★ 共享的东西要有一份，引用它的人别自己抄** —— 跳过清单住在共享模块，两个调用方**引用**它 ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 两份拷贝会漂，而漂了不会红**
  - ⇒ ★ **判据（六）：★ 不是门禁的东西别戴门禁的名字** —— manifest 门禁按**文件名**认门禁（`^(check|verify|gate)[-_]`）⇒ ⇒ ⇒ 一个 helper 若叫 `gate_walk.py`，它就是一道「清单里没有的门禁」⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 一个**收集器**按名字分类 ⇒ 名字就是分类 ⇒ 名字错了，分类就错了**
  - ⇒ ★ **判据（七）：★ 能不用 git 枚举文件的地方就不用 git** —— 反向验跑在**树的副本**上，而副本不是 git 仓 ⇒ ⇒ `git ls-files` 会枚举出**空集** ⇒ ⇒ ⇒ ⇒ 每一条反向验都会「**因错误的理由通过**」⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 问 git 它唯一有权威性的那一件事（这个文件被跟踪了吗），其余的用文件系统**
  - ⇒ ★ **适用面**：任何**遍历 / 扫描 / 清点**；任何**跑批的成本**；任何**行为级判据**；任何**共享常量**；任何**按名字分类的东西**。
- **Lesson 1863 -- 「策略坏了」与「策略没表态」是两件事；而闭锁的范围要跟着**风险**走，不是跟着**故障**走**（2026-12-09，AetherCode 波次 115 / R494）
  - ⇒ ★ **判据（一）：★ 「没有回答」与「回答失败」必须分开** —— 判定里两者都落回工具自己的 `checkPermissions` ⇒ ⇒ ★ **而多数工具自己的检查是放行** ⇒ ⇒ ⇒ 一个写坏了的策略变成了一个放行 ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 「没有表态」是合法状态，「表态失败」是故障 —— 把两者合并，等于把故障当成表态**
  - ⇒ ★ **判据（二）：★ 故障态的处置按**这一步的风险**分级** —— ★ **闭锁有副作用的那一半**（`Tool.isReadOnly` 划线）⇒ ⇒ ★ **只读的那一半照旧** ⇒ ⇒ ⇒ 因为一次配置错误会挡住所有工具调用 ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 闭锁的范围要跟着**风险**走，而不是跟着**故障**走**
  - ⇒ ★ **判据（三）：★ 那条线要是产品本来就有的那条** —— `isReadOnly` 是**工具自己的声明**，而 `resolveSmart` 已经用它给只读工具自动放行 ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 新裁定优先复用已有的分类，别新造一套名单**
  - ⇒ ★ **判据（四）：★ 兜底的顺序是有语义的一行代码** —— 先问工具自己的检查再拒绝，就等于先问了那个**多半放行**的一方 ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 兜底顺序错了，兜底就白写**
  - ⇒ ★ **判据（五）：★ 一句话只能有一处** —— 拒绝理由住在 `BrokenPolicy.message`，上报住在 `BrokenPolicy.report` ⇒ ⇒ ★ **三条执行路径（执行器两条 ＋ 适配器一条）** ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ N 个消费者 × 1 句话 ⇒ 1 个 owner ＋ N 个引用**
  - ⇒ ★ **判据（六）：★ 日志级别是语义的一部分** —— 失败记 ERROR，而不是 WARN ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 「WARN」不是「不那么要紧」**
  - ⇒ ★ **判据（七）：★ 修一个语义，就要改掉那些断言旧语义的测试** —— `PermissionGateR489Test` 里那条「抛异常的策略算不表态 ⇒ 放行」**今天就是错的** ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 旧测试是旧语义的证人 —— 它红的时候，先问「它断言的是不是今天要改的那件事」**
  - ⇒ ★ **适用面**：任何**兜底 / 降级 / 默认值**；任何**权限 / 策略 / 配额**；任何**多路径的同一句话**；任何**测试与语义的关系**。
- **Lesson 1864 -- 「数据写下来了」与「数据被读到了」是两件事；而清单要有一个不靠别人活着的来源**（2026-12-09，AetherCode 波次 116 / R495）
  - ⇒ ★ **判据（一）：★ 一份清单的来源会消失** —— 会话索引**会丢行**（会话被删 · 会话在别的机器上 · 记忆从别处拷进来）⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 拿「顺便记着的那个」当权威清单 ⇒ 它一丢，一整条产品路径就静默地少覆盖**
  - ⇒ ★ **判据（二）：★ 「打开过」就是「知道」** —— 项目库被打开时登记 ⇒ ⇒ ★ **⇒ 通用形状：★ 让产品在自己做的那件事上登记，而不是另设一道登记流程**
  - ⇒ ★ **判据（三）：★ 清单是文件，不是快照** —— 跨运行持久 ⇒ ⇒ ★ **快照活不过一次重启** ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 跨运行的记忆必须是文件**
  - ⇒ ★ **判据（四）：★ 便利设施坏了不许崩产品** —— 坏掉的清单文件 ⇒ **空表** ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 「读不出来的清单」是空清单，不是异常**
  - ⇒ ★ **判据（五）：★ 清单不是关于磁盘的事实** —— 条目可以指向已经不存在的目录 ⇒ 所以有 `pruneMissing()` ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 记住「我见过什么」的地方，也要能忘掉「它没了」**
  - ⇒ ★ **判据（六）：★ 两半要合并，也要隔离** —— 会话索引 ∪ 产品清单 ⇒ ⇒ 而**一半挂了不许把另一半带走** ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 合并的来源要各自 try/catch**
  - ⇒ ★ **判据（七）：★ 门禁重锚定的是锚点，不是规则** —— `knownProjectCwds(engine)` 多了一个参数 ⇒ 锚点重写，**规则留着**；★ 而第 7 条的**措辞**从「清单来自会话索引」改成「**仍然读**会话索引」⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 一个数变成两个来源时，说法要跟着改 —— 规则不删，措辞改准**
  - ⇒ ★ **判据（八）：★ 写盘要省** —— 打开项目库是热路径 ⇒ 只在集合真的变了时写 ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 「每次都记一遍」的日志会在热路径上变成瓶颈**
  - ⇒ ★ **适用面**：任何**跨运行的状态**；任何**项目 / 工作区 / 租户**的枚举；任何**衰减 / 清理 / 巡检**路径；任何**依赖索引的覆盖**。
- **Lesson 1867 -- 一份会漂的判定，必须带着它被量的那一次；判据的措辞要能区分「谁造的」与「谁调的」**（2026-12-11，AetherCode 波次 119 / R498）**
  - ⇒ ★ **判据（一）：★ 「已实现」是**工作树在某一刻的属性**，不是类的属性** —— 论文笔记的「实现状态」列记的是写笔记那一刻的判定，而「生产是否可达」会随源码变 ⇒ ⇒ ⇒ **一篇笔记说「❌ 没有」，读的人很容易当成「现在仍然没有」** ⇒ ⇒ ⇒ **⇒ 通用形状：★ 一份会漂的判定，必须带着它被量的那一次** ⇒ ⇒ ⇒ **规矩三条**：**判定要回源核** · **核过要记核验日期** · **没有日期的判定只能当线索，不能当结论**；
  - ⇒ ★ **判据（二）：★ 「已知的过期」那张表自己也会过期 ⇒ 它也要带日期** —— 本轮那张表就是笔记腐烂的同一形状 ⇒ ⇒ ⇒ **⇒ 通用形状：★ 一张治「过期」的表如果不带日期，它就是下一个要治的过期** ⇒ ⇒ ⇒ **⇒ 改它的时候要重新核一遍整张表**；
  - ⇒ ★ **判据（三）：★ 判据的措辞要能区分「谁造的」与「谁调的」** —— 旧措辞「静态工厂里的 `new` 不算生产调用方」说的是**类自己文件里的那个 `new`**，而**一个静态工厂被别的文件调用，那个调用点就是构造点** ⇒ ⇒ ⇒ **R419 那次扫描漏掉的正是这一类**（`GlobalPlan.ofSequence` / `HierarchicalExecutor.builder`）⇒ ⇒ ⇒ **⇒ 通用形状：★ 同一句「静态工厂」可以指两件相反的事** ⇒ ⇒ ⇒ **判据写完要拿一个反例读一遍**；
  - ⇒ ★ **判据（四）：★ 一份清单是「那一次扫描找到了什么」，不是「全集」** —— A2 那张表是 21 个类，**另有一族同类项根本不在表里**（`MemoryPromptBuilder` / `GlobalPlan` / `HierarchicalExecutor` / `DebateStrategy` / `CritiqueStrategy` / `MultiAgentOrchestrator`）⇒ ⇒ ⇒ **⇒ 通用形状：★ 清单的边界是**扫描方法的边界**，不是问题的边界** ⇒ ⇒ ⇒ **⇒ 补清单要从「同类项」去补，不是从「表里漏了几行」去想**；
  - ⇒ ★ **判据（五）：★ 同名异类会把两条 grep 的结果混在一起** —— `org.aethercode.talon.interfaces.AgentRuntime` 与 `org.aethercode.orchestration.runtime.AgentRuntime` 是两个类，**一个在生产里、一个不在** ⇒ ⇒ ⇒ **⇒ 通用形状：★ 一个裸类名的搜索结果，必须先问「有几个同名」**；
  - ⇒ ★ **判据（六）：★ 别人给的数要回源核 —— 而对方的两个数内部不一致时，按回源核的那个** —— 对方那份清单里，「已接上生产构造点」被写成 **5 个**，而它自己的另一张表列了 **9 个** ⇒ ⇒ ⇒ **回源核之后确认是 9 个**（其中 5 个在 A2 那张表里、4 个不在）⇒ ⇒ ⇒ **⇒ 通用形状：★ 「未复核的结论不算数」这条规矩对**自己收到的**结论同样适用** —— 而**两份来自同一个源的数对不上时，先怀疑源，再怀疑对方**；
  - ⇒ **适用面**：任何**证据文档里的状态判定**；任何**清单**；任何**判据的措辞**；任何**跨仓的评估数字**。

- **Lesson 1875 -- 登记册里「对方文章写了什么」这种断言，必须用对方的文章去量：形状有门禁，对方的措辞没有；而一句关于别人文章的错话，读起来和一句对的话一模一样**（2026-12-11，AetherCode 波次 127 / R508）
  - ⇒ ★ **判据（一）：★ 「对方缺什么」是从对方的缺口清单里抄的，「对方写了什么」要回文章正文核** —— 第 164 行写「产品行为自洽，缺的是文章把 post 侧讲出来」，★ **而对方那篇文章早就写了**（两个基线上都有）⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 抄来的那一半可能早就不是缺口了** ⇒ ⇒ ⇒ ⇒ ★ **⇒ 配套：★ 登记册改判要写清是哪一轴关的** —— ★ **「文章没讲」那半是对方那侧，「审计分不出两种拒绝」那半才是我方产品侧** ⇒ ⇒ ⇒ ⇒ ⇒ ★ **⇒ 而「对方的标签没动」与「我方那一格要不要改」是两件事** ⇒ ⇒ ⇒ ⇒ ⇒ ★ **⇒ 本轮第 164 行由「未修」改判「部分修（R508）」，改的是我方自己那一格**;
  - ⇒ ★ **判据（二）：★ 归属也会过期，而且会以「我方编了一个不存在的小节」的形式过期** —— 第 167 行指着的「跑基线之前先确认」★ **在对方仓的全部历史里从未出现过**（`git log -S` 零命中）⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 坐标也会过期** —— ★ **归属是「文章轴」上的坐标，而坐标不是由我们自己分配的** ⇒ ⇒ ⇒ ⇒ ⇒ ★ **⇒ 判据：★ 凡是指名对方某一节的话，都要能在那篇文章里找到那个标题** ⇒ ⇒ ⇒ ⇒ ⇒ ★ **⇒ 而且它过期的方式最坏：看起来完全正常**;
  - ⇒ ★ **判据（三）：★ 一道门禁要管哪一半，必须写在它的 docstring 里** —— `check-register-article-column.py` 管的是归属的**形状**，★ **它从不打开那篇文章** ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 「机械的那半」与「读的那半」要分家，并各有一道门禁或一次读** ⇒ ⇒ ⇒ ⇒ ⇒ ★ **⇒ 新门禁 `scripts/check-register-peer-claims.py` 管读的那半**：★ **按登记册自己记下的基线读对方的仓**，判三件能判的事（那个小节是不是一个标题 · 登记册引的那句话是不是真的在那篇文章里 · 凡是指名小节的行都必须被一根 pin 覆盖）⇒ ⇒ ⇒ ⇒ ⇒ ★ **⇒ 配套：★ pin 不能与登记册脱钩** —— ★ **pin 指的是行 ＋ 短语，而那个短语必须同时出现在那一行自己的正文里** ⇒ ⇒ **行不再引它 ⇒ 门禁变红 ⇒ pin 必须跟着走** ⇒ ⇒ ⇒ ⇒ ⇒ ★ **⇒ 适用面：任何**跨系统的对账表**；任何**关于外部系统的断言**；任何**按坐标指向外部文档的引用**。
- **Lesson 1874 -- 对方撤回一条评估时，要回源重核我据它做过的产品改动：回源可能推翻对方的撤回，而推翻我的那一半，往往是同一句话里的第二处假话；而一道门禁的反向验在规则被改写后会变成死针 —— 没人跑 `--reverse`，就没人知道它一直红着**（2026-12-11，AetherCode 波次 126 / R507）
  - ⇒ ★ **判据（一）：★ 对方的撤回是「另一份评估」，不是结论** —— 它主张那两句 javadoc 讲的是两个层次（hook 级 / 调用级），所以不矛盾 ⇒ ⇒ ⇒ ★ **回源核：两层那半是对的，但「链条继续往下走」那半不成立** —— `runAll` 在返回 `Block` 时**从循环里直接 return** ⇒ 后面的 hook 一个都不问 ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 「两个层次」这个读法能救一句错话的前提是那两层都成立** —— 一层成立、另一层不成立时，撤回只是把矛盾换了个方向 ⇒ ⇒ ⇒ ⇒ ★ **⇒ 配套：★ 我方据它做过的产品改动要重新裁定，不能因为对方撤回就自动作废**（★ 判据：★ **回源核常常推翻自己第一版的裁定**，也常常推翻对方的撤回）;
  - ⇒ ★ **判据（二）：★ 一句错话被修掉时，同一句里往往还坐着另一句** —— R505 把「链条继续往下走」换掉了，却留着「its future is cancelled」⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 改一句注释不是改完那一句，是改完那一句里的每个断言** ⇒ ⇒ ⇒ ⇒ ★ **⇒ 配套：★ 逐个断言问「代码做得到吗」**（★ 「放弃」与「取消」是两个不同的承诺：前者说「我们不再等了」，后者说「那份工作也停了」）⇒ ⇒ ⇒ ⇒ ★ **⇒ 而「代码做得到吗」要锚在函数体上** —— 「文件里提到 cancel」是另一个类取消另一个对象;
  - ⇒ ★ **判据（三）：★ 文档里的声明与代码里的行为要**双向**相等** —— 文档不能说代码不做的事（假话），代码也不能做文档不说的事（★ **后者才是行为漂移的 catcher**）⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 判据不能只是黑名单，要是关系** —— 黑名单只挡已知的错话，关系挡住没见过的 ⇒ ⇒ ⇒ ⇒ ★ **⇒ 配套：★ 改一条规则时，同步问「它的针还指着它吗」** —— 规则被改写后，旧针指向一条空规则 ⇒ ⇒ ⇒ ⇒ ★ **⇒ 而一道门禁的反向验在没人跑的时候，它红着也没人知道**（★ 本轮实测：mutation 4 从 **R491** 起就是死的 —— 那轮把规则表清空了，却把针留在旧规则上）；
  - ⇒ ★ **判据（四）：★ 散文不能定案，测试能** —— 对方读的是散文（「链条继续往下走」那句），我方这一轮用四条可执行的断言把「链条停还是走」钉死（★ 能拒的 kind 超时 ⇒ 后面的 hook 一个都不跑 · 不能拒的 kind ⇒ 下一个照跑 · future 没被取消 · 迟到的裁决被丢弃）⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 同一个争议有两种载体（散文 / 行为）时，选能被执行的那种** ⇒ ⇒ ⇒ ⇒ ★ **⇒ 配套：★ 描述写「两层」时，测试要分别钉住两层**;
  - ⇒ **适用面**：任何**注释 / javadoc / 文档里的行为声明**；任何**与外部评估方（对方博客 / 评审 / 需求方）的往复**；任何**带自检的门禁**。
- **Lesson 1873 -- 文案是渲染端的事：daemon 出码 ＋ 参数，渲染端出文案；wire 上一段没人读的散文是第二份拷贝；渲染端的兜底不能编一个理由**（2026-12-11，AetherCode 波次 125 / R506）
  - ⇒ ★ **判据（一）：★ 「事实」与「措辞」要分开 —— 事实是码，措辞是渲染端的事** —— daemon 原来发的是英文散文，桌面端把它塞进中文句子 ⇒ 用户读到「不知道（not restorable）」⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ daemon 不是渲染端**（它是那个把话送到人眼前的系统的上游）⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而反过来做（渲染端反查英文原文来翻译）是把第二份拷贝固化** —— 两份拷贝各漂各的 ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 判据：★ 说「某个原因」时，先问「这句措辞是谁的」** —— 事实的那一半归生产者，措辞的那一半归读者;
  - ⇒ ★ **判据（二）：★ wire 上一段没人读的散文 = 第二份拷贝** —— daemon 在 coverage 上发的那句英文**没有任何读者**（桌面端自己拼中文，TUI 根本不显示 coverage），而桌面端的 mock 还抄了一份 ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 拷贝的拷贝** ⇒ ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 「这个字段有没有人读」是一个可以核的事实** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 判据：★ 新增一个 wire 字段之前先问「谁读它」** —— 没人读 ⇒ 它不是信息，是负担;
  - ⇒ ★ **判据（三）：★ 渲染端的兜底不能编一个理由** —— TUI 对**每一个**未知预览都答「not restorable」，而那个文件可能是没了、读不出来、或者是个链接 ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 兜底值只能来自「旧数据确定是这样」，不能来自「我不知道」** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 配套：★ 不认识的新码要原样带上来**（不映射成一个「看起来差不多」的理由）—— 这与「未知 kind 原样带上来」是同一条规矩;
  - ⇒ ★ **判据（四）：★ 跨包的码表要对账，不是对「都写了」** —— daemon / TUI / 桌面端各有一份码表 ⇒ 少一个码就是一处用户读不到的理由，多一个码就是一行死文案 ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 一份契约分处三个包时，判据是「三处**相等**」** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 配套：★ 码与参数要分开** —— 多一种链接不该多一个码（参数走 `detail`）;
  - ⇒ **适用面**：任何**协议 / wire 上的文字**；任何**多渲染端 / 多语言**；任何**兜底值**；任何**跨包的契约**。
- **Lesson 1872 -- 移植一段实现时，被移植的那一半的「事实」也会跟着过时；一条话术服务两种意图时，其中一种意图拿到的是另一种意图的答案**（2026-12-11，AetherCode 波次 124 / R505）
  - ⇒ ★ **判据（一）：★ 移植的实现会带着过时的「事实」一起过来** —— 守卫是照着另一个仓搬的，**那边的工具确实吃 `overwrite` 布尔**，而我方的工具在 R720 改成了 `mode` ⇒ ⇒ ⇒ 守卫还在教模型传一个工具不认的参数 ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 改「事实面」（参数名 / 键名 / 协议字段）之后，要回头找一遍所有读这个事实的地方** —— **包括从别处搬来的那些** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而搬来的那半最容易漏**：它连自己抄的是哪一版都不知道;
  - ⇒ ★ **判据（二）：★ 一条话术服务两种意图 ⇒ 其中一种意图拿到的是另一种意图的答案** —— 对一个只想追加的模型说「去覆盖它」，是把非破坏性意图的恢复路径给成了破坏性答案 ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 消息要按**意图**分叉，不是按**触发条件**分叉** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 配套：★ 话术说错是当场可改的，守卫有多严是产品决定** —— 两件事不要混在一轮里替产品选;
  - ⇒ ★ **判据（三）：★ 同一个数写两遍 ⇒ 迟早不一样，而**读描述的那一遍**更容易被忘掉**（模型读的是描述，不是 schema）⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 写两遍时先问「谁读哪一遍」** —— 读描述的那一遍没有任何自动对账机制 ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 修法：★ 让两份真的共享同一份**（core 的一个常量，两个模块都依赖它），而不是让门禁盯着两份字面量;
  - ⇒ ★ **判据（四）：★ hook 就地改调用方的 map，而权限判定与审计留痕都在它之后读那个 map** ⇒ ⇒ ⇒ 留痕记的不是模型请求的东西 ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ hook 拿到的是**同一个实例**时，它对入参的任何修改都会流到它不知道的读者那里** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 修法：★ 不改它** —— 要拒绝就拒绝，不要替调用方改参数;
  - ⇒ **适用面**：任何**移植 / 抄来的实现**；任何**对外的提示话术**；任何**默认值 / 键名**；任何**hook / 拦截层**。
- **Lesson 1871 -- 量具要量活的那条路，而且量具的数不能取决于一次抽样；没有 ground truth 的 case 要被拒绝，而不是记 0；注释里点名的「唯一真相」若不在活路上，那份真相是假的**（2026-12-11，AetherCode 波次 123 / R504）
  - ⇒ ★ **判据（一）：★ 量具必须量活路** —— 探针与活路共用同一个候选池（一个方法两个读者），再按生产排序器排 ⇒ ⇒ ⇒ 量的是「在位」那条排序，不是每次抽样抽到的那条臂 ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 量具的数不能取决于一次抽样** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而「共用一个池」是让量具不漂的唯一办法** —— 探针自己造一个池 ⇒ 它量的是另一个系统;
  - ⇒ ★ **判据（二）：★ 量具只量不吃** —— 不动 surfaced 集合、不动条目、不给 bandit 报奖励 ⇒ ⇒ ⇒ 跑一次不改变模型下一轮看到什么 ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 一个会改变被测对象的量具，量的就是自己** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 配套：★ 「量」与「接线」分开做** —— 先量，再决定要不要接线;
  - ⇒ ★ **判据（三）：★ 没有 ground truth 的 case 被拒绝，不是记 0** —— 「找什么都没找到」不是一次测量 ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 把「没有标尺」记成「量到 0」，是把缺数据说成结果** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 判据：★ 量具的入参要有「这次能不能量」的开关，而不能只有「量出来多少」**;
  - ⇒ ★ **判据（四）：★ 注释里点名的「唯一真相」若不在活路上，那份真相就是假的** —— 那个默认上限写着「唯一真相在某个类」，而**那个类没有生产构造点，且它所在的模块根本看不到引用它的那一层** ⇒ ⇒ ⇒ 连名字都写不出来 ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 一份真相只能有一份拷贝** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 归一时要放在**每个读者都已经依赖**的那一层** —— 放在读者看得见的位置，读者才可能去读它;
  - ⇒ **适用面**：任何**评测 / 探针 / 指标**；任何**跨模块的常量归一**；任何**注释里的路径与真相声明**。

- **Lesson 1870 -- 量具读不出来的时候，先问「是它变了，还是我读错了」：这两种病因的修法完全相反；而「没量到」是第三种答案，不能折成红**（2026-12-11，AetherCode 波次 122 / R503）
  - ⇒ ★ **判据（一）：★ NOT MEASURED 与 BROKEN 是两种病，折成一种就等于把「没量」说成「量了」** —— 对方把缺口条目的标签写到序号前面（`**（部分修好）一、……**`），而我们解析缺口清单的那道门禁把序号锚在粗体段的开头 ⇒ **那一条整条都认不出来** ⇒ 门禁报的是 NOT MEASURED（退出码 2）—— 诚实的三态，但那一篇的读数**从此没法核** ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 「没量到」与「量到了并且是红的」在报告上一模一样（都表现为「有问题」）⇒ 折成红就等于谎报** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 配套：★ 三态里最容易被写掉的恰恰是最诚实的那一态**;
  - ⇒ ★ **判据（二）：★ 先问「是它变了，还是我读错了」** —— 对方改了文章 ⇒ 该改文章（或改我们的读法以跟上）；我们锚得太紧 ⇒ 改量具 ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 同一个「读不出来」，一个病因在对方、一个在自己 ⇒ 猜错方向就白费一轮** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 判据：★ 量具说「没量到」时，第一件事是量「命中面」**（几个地方是这个形状）—— 命中面窄 ⇒ 大概率是我们锚得紧；命中面宽 ⇒ 大概率是对方改了一整类;
  - ⇒ ★ **判据（三）：★ 命中面先量，判据要窄** —— 对方十七篇里**只有一行**是这个形状 ⇒ ⇒ ⇒ **⇒ 通用形状：★ 形状判据越宽，越容易把「没测到」当成「测到了」** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而放宽到「整类都行」之前，先量这一类有几个**;
  - ⇒ ★ **判据（四）：★ 为什么只有这一处需要放宽** —— 另外三种形状里结构标记都在粗体段**外面**（数字、表格竖线），标签只能落在段内，本来就读得到 ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 只有「标记与内容共用一段」的形状，才会出现「标签在标记前面」** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 这条判据把修法从「全部放宽」收回到「一处放宽」**;
  - ⇒ ★ **判据（五）：★ 反向验要覆盖三种失败，而不是一种** —— 删掉标签前缀 ⇒ 必须报 NOT MEASURED（条目消失）；读标签前把它抹掉 ⇒ 必须报 BROKEN（条目在、标签丢了）；把我方那一行退回旧数 ⇒ 必须报 BROKEN（两轴不等）⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 「找得到」与「读得对」是两种失效，各要一个突变** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而只测第一种的门禁，会在第二种失效时一直绿着**;
  - ⇒ **适用面**：任何**解析对方 / 外部文档**的门禁；任何**形状判据**；任何**三态退出码**；任何**跨仓对账**。
- **Lesson 1869 -- 一张表被两个读者各读一份时，两份读数会说出不同的话；文档与注释也是一份真相；一句断言里的每个符号都可能被当成它的主体；而回源核常常推翻自己第一版的裁定**（2026-12-11，AetherCode 波次 121 / R502）
  - ⇒ ★ **判据（一）：★ 同一件事被两个消费者各写一份时，它们会说出不同的话** —— 守护进程侧那张「哪些 hook kind 有东西可拒」的表说 `PRE_MODEL_QUERY`「没东西可拒」，而**同一个仓的**模型侧 bridge 早就实现了拒 ⇒ ⇒ ⇒ **一个事实两份读数** ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 同一张表被两个读者各读一份 ⇒ 它们迟早会不一致** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而代价不在「读错」，在「护栏能被自己的故障关掉」**（`PRE_MODEL_QUERY` hook 超时 ⇒ 被跳过 ⇒ 模型照跑 ⇒ 用户只看见一次正常回复）⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 修法不是「各自修好」，是**让两个读者读同一份**（一张表 ＋ 两个读者）⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 配套：★ 两个读者要各自钉住** —— 少钉一个，那一半就重新漂移;
  - ⇒ ★ **判据（二）：★ 文档与注释也是一份真相 —— 它说的那个路径必须真的存在** —— 四处 R419j 注释说 hook 是「registered in settings.json」，而 `settings.json` 只认四个 kind ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 注释里点名的路径若不存在，读者会照着配、配不到、然后判定产品坏了** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 判据：★ 写「在 X 里配置」之前，先确认 X 真有那个面** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而注释里说「判决在此被丢弃」时，要写明那是**有意的** —— 否则下一个读者会把它当缺陷去修**（`AppState.onSessionIdle` / `HookedChatClient.post` 现在都写了那一句）;
  - ⇒ ★ **判据（三）：★ 一句断言里的每个反引号符号都可能被当成它的主体** —— `scripts/check-reader-criterion.py` 把**触发词所在那一句**里的每个类名样符号都当断言主体去核 ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 「X 没有读者」这句话，只有在它那一句里只出现 X 时才是可核的** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 写法：★ 一句一事** —— 一个表格行很长时，用句号把「断言」与「别的说明」分开 ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而更危险的是**集合式断言**（「四个都没有生产构造点」）⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 判据：★ 断言要写成「哪一个没有」，不要写成「这些都没有」** —— 后者会把「有构造点但在死链上」这种事实一起抹掉（★ **本轮就抹掉了一处**：`WorkflowEngine` 的构造点在一条零实例化的链上 ⇒ **有构造点 ≠ 被装配**）;
  - ⇒ ★ **判据（四）：★ 回源核常常推翻自己第一版的裁定** —— H1 第一版裁成「缺 wire 那一段」，回源核之后更准的是「**进程内链路本来就是通的**」（生产代码里 `PermissionResult.Allow` 只有三处构造，都传原始入参或真改写）⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 裁定写进登记册之前它只是一份判断；回源核之后它才是一份结论** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而「推翻的是自己」时，要改的是登记册里那一句，不是加一句「其实还有别的情况」** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 配套：★ 对方给的前提与自己第一版的裁定，要过同一把尺子**;
  - ⇒ ★ **判据（五）：★ 改完登记册要跑清单里所有碰它的门禁，不要手挑** —— 上一轮加了 12 行却漏了 `scripts/check-blog-register-selfcheck.py` ⇒ B17 段里那两个数（156 / 188）整整过期一轮没人发现 ⇒ ⇒ ⇒ ⇒ **⇒ 通用形状：★ 你自己挑的那几道门禁 = 你脑子里的那份清单 = 第二份拷贝** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 判据：★ 「我改了 X」⇒ 跑清单里所有**提到 X**的门禁**（grep 清单，不是 grep 自己的记忆）⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而「清单里没有的门禁 = 没人跑的门禁」这条纪律对**我自己的挑选**同样适用**;
  - ⇒ **适用面**：任何**一个策略表被两个消费者读**的地方；任何**文档 / 注释 / javadoc 里点名的路径**；任何**带「零读者」类断言的登记行**；任何**跨仓收到的评估**；任何**登记册 / 对账表的改动**。
- **Lesson 1868 -- 同一个形状被声明两次时，缺的不是字段，是「谁拥有这个形状」；而「缺席」与「未知」是两件事；判据要锚在「它自己那条规则」上，且要量「调用点」而不是「名字出现过」**（2026-12-11，AetherCode 波次 120 / R501）**
  - ⇒ ★ **判据（一）：★ 两份拷贝漂移，缺的从来不是那个字段** —— 守护进程从 R403 起就把 checkpoint 的 `kind` 放上了 wire，桌面端从 R402 起就显示了，而 TUI 的行形状**被声明了两次**（组件一处、`state.ts` 内联一处）⇒ ⇒ ⇒ **两份都没有这一栏** ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 同一个形状被声明两次时，缺的不是字段，是「谁拥有这个形状」** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而仓里早有这个修法的先例**（R373：工作流的行搬进叶子模块 `workflowRows.ts`）⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 修法不是「两处都补上那个字段」（那等于把两份拷贝留下），是**并成一份** —— 行类型、`kind` 的读法、`kind` 的文案各一处，面板 / store / 行渲染器都读它**;
  - ⇒ ★ **判据（二）：★ 「缺席」与「未知」是两条不同的读法，而把未知映射成默认值是谎话** —— `kind` **缺席**意味着「旧守护进程」（R403 之前只有轮次点 ⇒ 读成 `turn` 是**事实**，不是猜）；`kind` **存在但不认识**（更新的守护进程发来的新种类）⇒ ⇒ ⇒ **必须原样带上来并显示成 unknown** ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 一个字段的「没有值」与「值不认识」是两件事** —— 前者是旧数据，后者是新数据 ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而把后者悄悄当成默认值，等于宣称「我知道那是什么」** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 判据：★ 兜底值只能来自「旧数据确定是什么样」，不能来自「我不知道」** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 配套：★ 兜底的那条英文串本身常常是第二份拷贝**（`?? "not restorable"`）⇒ ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 文案要有一处主人，两处不许各抄一份**;
  - ⇒ ★ **判据（三）：★ 判据要锚在「它自己那条规则」上，而且要量「调用点」而不是「名字出现过」** —— 本轮两道门禁的洞都是反向验抓出来的：① 整文件搜 `header: "kind"` 会匹配到 memory 面板与 worktree 面板的**同名列** ⇒ ⇒ **删掉 checkpoint 面板的那一列，门禁仍然绿** ⇒ ⇒ ⇒ ② 「面板用了 `checkpointKindLabel`」这条判据被**import 那行**满足 ⇒ ⇒ **面板把徽标置空，门禁仍然绿** ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 判据落在「名字出现过」上，它量的是「提到过」；判据要落在「调用点」与「那一处」上** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 判据要锚在「它自己那条规则」上**（`panelCheckpoints` 的函数体，而不是整个文件）⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而这两条都是「量散文 / 量词形」的变体**（Lesson 1857 的同一条）⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 配套：★ 同一份文件里出现两次以上同样的形状时，needle 必须带上下文**;
  - ⇒ ★ **判据（四）：★ 「突变没红」有两种可能 —— 门禁有洞，或突变没打中 —— 而它们在报告上一模一样** —— 本轮两条突变报「门禁没抓住」，回源核之后**两条都是突变的问题**：① needle 命中了**另一个面板**的同名列（`replace(…, 1)` 改的是第一个）⇒ ⇒ ② 那条突变把徽标挪到了序号后面、**仍在摘要文本之前** ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 门禁的绿与夹具的错，要分开说** —— 否则读者会去改一把没坏的尺子 ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 判据：★ 反向验报告「没抓住」之前，先问「这条突变真的违反那条规则了吗」** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而「它仍然绿」有两种含义**（没违反规则 / 违反得不够）⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 突变必须改在它要测的那一处**，且必须**真的违反**那条规则;
  - ⇒ ★ **判据（五）：★ 对方的评估要逐条回源核 —— 前提只对一半时，要说清是哪一半** —— 对方那封信点名的八条里，**四条的前提只对了一半**（H1 说「没有通道」，其实载体早就在、缺的只是 wire 那一段；H2 说「配不出来」，其实另外两个点连 Block 判决都被丢弃；H3 说「宽窄不一」，其实是策略表与消费者自相矛盾；C1 说「note 全是英文」，其实有三族）⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 一条评估的前提只对一半时，照原文去改会去新建一套本该接线的东西** ⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 而那半往往藏着最省事的修法**（H1 的载体已经接到了 `tool.call` ⇒ 缺的只是一个可选字段）⇒ ⇒ ⇒ ⇒ ⇒ **⇒ 判据：★ 登记一条缺口之前，先把它的前提拆成若干个断言，逐个标成立 / 不成立**;
  - ⇒ **适用面**：任何**同一形状被声明两次**的地方（★ **先问「谁拥有这个形状」**）；任何**「缺席 vs 不认识」**的字段；任何**自带反向验**的门禁（★ **判据落在调用点上**）；任何**跨仓收到的评估**（★ **前提逐条拆开**）。

- **Lesson 1866 -- 「这条缺口落在对方哪一篇文章的哪一节」是**归属**，它得能被机器核对；而「那篇文章里那句话的意思变没变」是**两轴**之一，不能拿它去改对方的标签**（2026-12-11，AetherCode 波次 118 / R497）**
  - ⇒ ★ **判据（一）：★ 归属这一栏的机器可核形状是「名字逐字出现在那一行里」** —— 归属本身是**散文对散文**（「这条缺口说的就是那一篇」），但**列出来的文章名必须逐字出现在那一行的缺口正文里** ⇒ ⇒ ⇒ **不许发明归属**：正文里根本没提的文章名，就是一句谎 ⇒ ⇒ ⇒ **⇒ 通用形状：★ 归属不可判定，但归属里点到的那个名字可以** —— 于是门禁管「名字在不在」，回源核管「是不是那篇」；
  - ⇒ ★ **判据（二）：★ 章节号取「缺口清单所在的那一处」，不是正文里随手写的那一个** —— 同一篇文章的别的章节里也可能有那句话，但**缺口清单只有一处** ⇒ ⇒ ⇒ **⇒ 通用形状：★ 一个坐标要指到「那一类事实所在的地方」，而不是「正文里恰好提到它的地方」**；
  - ⇒ ★ **判据（三）：★ 两轴要分开：一栏的前半是对方的轴，后半是我方的轴** —— §2.1 数的是**对方文章里的标签**，新栏的后半数的是**我方这一轮改没改产品** ⇒ ⇒ ⇒ **⇒ 通用形状：★ 「同一个数」可以有两个读数，而两个读数各自都是对的** ⇒ ⇒ ⇒ **⇒ 于是我方不许替对方翻标签**（§2.1 的数只在对方翻了标签之后才动）；
  - ⇒ ★ **判据（四）：★ 「缺口还开着」⇒ 那句话仍然成立 ⇒ 不许写「语义已改」** —— 这是**唯一一条完全机械**的语义规则 ⇒ ⇒ ⇒ **⇒ 通用形状：★ 语义类的断言里，只有「未变」那半边能被机器判**（「未修」的行不许声称变过）—— **「变了没有」仍然要人回源核**；
  - ⇒ ★ **判据（五）：★ 新加的那一栏会把自己那批未登记的行暴露出来** —— ★ **大多数行没有点名任何文章** ⇒ ⇒ ⇒ **它们可能在语义上变了而登记册没有记** ⇒ ⇒ ⇒ **⇒ 通用形状：★ 一栏的诚实性常常体现在它**指出了自己缺什么**，而不是它填满了** ⇒ ⇒ ⇒ **⇒ `—` 的含义要写清是「本行没有记录出处」，不是「什么都没变」**；
  - ⇒ ★ **判据（六）：★ 例外表要按**精确行号**记，不按文件** —— 第 151 行里的「权限篇」是**举例**（「§六 权限篇那一句指错了」），不是那条缺口的出处 ⇒ ⇒ ⇒ **⇒ 通用形状：★ 一行里出现一个名字，不等于这一行属于那一篇** —— 归属要逐行判，例外要逐条写理由；
  - ⇒ ★ **判据（七）：★ 对方的门禁可以当量具用 —— 它不硬编码计数，我方那张表才是唯一一份** —— 对方两次提交压了 12 篇小节体量之后，用**对方自己的门禁**读回 12 篇的逐篇读数 ⇒ ⇒ **与 §2.1 完全一致** ⇒ ⇒ ⇒ **⇒ 通用形状：★ 跨仓对账时，先找对方**已经量了这件事的门禁** —— 它比我们自己重读一遍更可信（它读的是正文，不是我们的记忆）**；
  - ⇒ ★ **判据（八）：★ 给一张表加了列，就要问「哪些门禁按位置读这张表」** —— 本轮就有一道门禁按「**最后一格**」读 slug ⇒ 加列之后它**静默地读错列**（读出来是空的 ⇒ 门禁报「没量到」而不是报错）⇒ ⇒ ⇒ **⇒ 修法不是改索引，是按表头找列** —— 索引是表结构的第二份拷贝；
  - ⇒ **适用面**：任何**跨仓对账表**；任何**「这条缺口落在对方哪一条」**的归属；任何**「语义变没变」**的记录；任何**登记表加了新列**的场合（★ **加了列就要问「哪些门禁按位置读这张表」**）。

- **Lesson 1865 -- 一个坐标要能被机器核对，就得有两个分量：身份 ＋ 位置**（2026-12-09，AetherCode 波次 117 / R496）
  - ⇒ ★ **判据（一）：★ 行号是位置，不是身份** —— 指针只带行号 ⇒ ⇒ ★ **⇒ 通用形状：★ 只带位置的坐标会「解析得通却指错」**
  - ⇒ ★ **判据（二）：★ 有了第二个分量，漂移才会红** —— slug 存在 ＋ 编号与 slug 一致 ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 给坐标加一个「身份」，机械检查才有东西可对**
  - ⇒ ★ **判据（三）：★ 「解析得通」不等于「指对了」** —— R488 抓到的那一处**指向一条真实的行**，只是那条行说的是另一件事 ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 「存在」与「对」是两件事，检查只覆盖得到前一半**
  - ⇒ ★ **判据（四）：★ 「指错」不会只发生一次** —— 本轮三处指错里有**两处指着同一个错行** ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 同一个错会被不同的人在不同的地方各写一次 ⇒ 找到一处就要找全部**
  - ⇒ ★ **判据（五）：★ 量具管得住漂移，管不住「指错」** —— 「这句话说的是不是那一行」是散文对散文 ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 把量具的边界写下来 —— 否则下一轮会以为「门禁全绿 = 指针都对」**
  - ⇒ ★ **判据（六）：★ 回源核要定期做** —— 本轮逐条重读 122 处指针，抓出三处 ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 机械检查之外，要有一条「定期人工回源核」的制度**
  - ⇒ ★ **判据（七）：★ 放行表按精确字符串，不按文件或行** —— 三处引文放行 ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 放行表的键越弱，洞越大**
  - ⇒ ★ **判据（八）：★ 反向验要证明「那条规则失效」，不是「那一处文本变了」** —— 一个 slug 被**多处**指针指着 ⇒ 只删第一处 ⇒ 突变「活了下来」 ⇒ ⇒ ⇒ ⇒ ★ **⇒ 通用形状：★ 突变要打在规则能看见的地方**
  - ⇒ ★ **适用面**：任何**登记表 / 索引 / 目录**；任何**跨文档的坐标**；任何**指错比漂移更常见**的引用体系。

- **Lesson 1851 -- 一个指针能**解析**，和它指着**对的东西**，是两件事；「这一行存在」是机械的，「这一行是它说的那一行」不是 —— 而不可机械判定的那一半，要靠回源核，不能靠一道门禁假装管了**（2026-12-09，AetherCode 波次 109 / R488）
  - ⇒ ★ **判据（一）：★ 指针是一种承诺，而「承诺兑现了」与「承诺指对了」是两件事** —— 登记册的 backlog 里有一句「⇒ that is now REGISTERED as its own row (§7.2 row 130)」，说的是那个 compact 客户端 —— 而它登记为**第 129 行** ⇒ ⇒ 130 是一条**真实存在**的行，只是说的是另一件事 ⇒ ⇒ ⇒ **⇒ 通用形状：★ 一条能解析的指针，可以整整齐齐地指着错的行 —— 而「能解析」这个检查通过得毫无阻力**
  - ⇒ ★ **判据（二）：★ 最刺眼的一处，恰恰是写它的那个轮次自己写的** —— 那句话是 **R480** 写的，而 R480 **正是登记 129 与 130 两行的那个轮次** ⇒ ⇒ ⇒ ★ **写下指针的那一轮就写错了它自己刚登记的那一行** ⇒ ⇒ ⇒ **⇒ 而它此后八轮都绿着 —— 不是「没人发现」，是「每一次检查都通过」** ⇒ ⇒ ⇒ **⇒ 通用形状：★ 一条指针最该被登记它的人当场核对（谁登记，谁写指针）—— 因为「写的时候顺手看一眼」是唯一便宜的时刻**
  - ⇒ ★ **判据（三）：★ 能机械判定的那一半要关，剩下那一半要**如实登记**，不许假装** —— `scripts/check-blog-register-status.py` 多一条不变量：**每一个 §7.2 指针必须指向一条存在的行**（它抓的是「行被删了 / 被重编号了而指针没跟着改」）⇒ ⇒ ★ **但它抓不到 R488 那一处**（130 是一条存在的行）⇒ ⇒ ⇒ **⇒ 所以剩下那一半登记为第 151 行（未修），而不是当作已经管上了** ⇒ ⇒ ⇒ **⇒ 通用形状：★ 「门禁能管哪一半」要说在登记册里；把「管了一半」写成「管住了」，等于把剩下那一半变成没人负责的地方**
  - ⇒ ★ **判据（四）：★ 「散文与散文的对账」没有可判定的形状 ⇒ 那一半只能靠回源核** —— 要判定「指针指的是不是句子说的那一行」，就得把句子的主语与目标行的**位置列**对账 —— 而**位置列本身就是散文** ⇒ ⇒ ⇒ **⇒ 通用形状：★ 量不了的就别造尺子 —— 量出来的结论（「没有可机械判定的形状」）本身就是结论**
  - ⇒ **适用面**：任何**跨文档的行号 / 编号指针**；任何**「已登记」「已修复」这类承诺**；任何**登记册与 backlog 互相引用**；任何**散文里的编号**。
- **Lesson 1844 -- 一条「已经过期」的缺口行，多半还留着一格窄缝；而窄缝里常常藏着第二个事实：那条路今天有没有人走**（2026-12-09，AetherCode 波次 104 / R483）
  - ⇒ ★ **判据（一）：★ 「前提消失」不等于「缺口关掉」** —— 登记册第 6 行说 `ToolAdapter` 绕过权限判定，回源核发现前提真的没了（客户端设了 `proxyToolCalls(true)` ⇒ spring-ai 只回报工具调用请求，工具执行权在 `StreamingToolExecutor` 那里，而那里先问 `policy.check`）⇒ ⇒ **但「这条路今天不走」不等于「这条路没有门」** ⇒ ⇒ ★ **通用形状：★ 一条执行路径的判定，不该由「今天谁在走它」来决定有没有** ⇒ ⇒ ⇒ **修法是给它接上判定（保险），而不是在登记册里写一句「反正没人走」**
  - ⇒ ★ **判据（二）：★ 框架自己会做什么，要从框架的字节码量，不是从我们自己的注释读** —— 本轮那条承重的事实（代理开关关着 ⇒ spring-ai 不执行工具）是**从 jar 的字节码量的**（`OpenAiChatOptions.Builder.proxyToolCalls(true)` ⇒ `internalToolExecutionEnabled = false` ⇒ `OpenAiChatModel.internalCall` 不走 `ToolCallingManager.executeToolCalls`）⇒ ⇒ ★ **我们自己的注释也会漂** —— 那句注释说的是「我们设了 `proxyToolCalls(true)`」，而**它没有说 spring-ai 会怎么对待这个开关** ⇒ ⇒ ⇒ **⇒ 判据：★ 承重的事实来自第三方 ⇒ 就去第三方那里量**
  - ⇒ ★ **判据（三）：★ 给一条路径装判定之前，先看那条路径上还有什么是假的** —— 适配器的 `CallContext` 一直带着字面量 `"spring-ai"`，而**权限策略按 `ctx.sessionId()` 给 skip-confirmation 登记册建键** ⇒ ⇒ 就算把判定接上了，skip 轮次也会记到一个不存在的会话名下 ⇒ ⇒ ★ **通用形状：★ 一条路径上「跑得通」不等于「跑得对」** ⇒ ⇒ ⇒ **⇒ 接判定时把上下文一起对齐（这里是对齐会话 id）**
  - ⇒ ★ **判据（四）：★ 「活的那一份」要送（supplier），不要送快照** —— 引擎在用户换权限模式时会换掉策略；把 `this.policy` 当场传下去，就是让适配器一直按接线时那把策略判 ⇒ ⇒ ★ **这坑引擎已经踩过一次**（执行器的策略字段当年是 `final` 快照 ⇒ 换模式后用户看到的还是旧行为）⇒ ⇒ ⇒ **⇒ 送供应商（`() -> this.policy`）⇒ 顺带省掉第三个推送点**（引擎已经在两个地方把策略推给执行器了）⇒ ⇒ ★ **每多一个消费者，就多一个「谁负责把新值推给它」的问题** ⇒ ⇒ ⇒ **⇒ 送供应商把那个问题消灭掉**
  - ⇒ ★ **判据（五）：★ 接线是按消费者算的，不是按拥有者算的** —— 引擎在**构造**与 `setChatClient`（换模型 / 换厂商时换进来的那个客户端）两处把 spring-ai 客户端接上引擎；本轮先把策略接在**构造**那一处 ⇒ ⇒ ★ **然后量到**：**换进来的那个客户端，一把策略都没有** ⇒ ⇒ ★ **通用形状：★ 一个拥有者有 N 个消费者 ⇒ 接线就有 N 个点；漏一个点，那个消费者就是没接上的** ⇒ ⇒ ⇒ **⇒ 门禁要数这两个数（而不是只查第一个点）** —— 只查第一个点的门禁，在第二个点漏掉时**是绿的** ⇒ ⇒ ★ **与执行器那个「`final` 快照」的坑同族**：**接线是按客户端算的，不是按引擎算的**
  - ⇒ ★ **判据（六）：★ 写完一段判定，就等于写了第二份** —— 适配器与执行器现在各有一份「策略先问 · 不表态落到工具自己的检查 · DENY 停 · ASK 闭锁 · ALLOW 可改写」的判定 ⇒ ⇒ **两份拷贝会漂，而且两边都不会红** ⇒ ⇒ ★ **本轮没有抽公共组件**（执行器那一份带着计数器与审计这些副作用 ⇒ 得先定「判定」与「副作用」的边界）⇒ ⇒ ⇒ **⇒ 但这件事必须写进登记册当一行未修** —— 不写，就等于默认它没问题
  - ⇒ **适用面**：任何**「今天没人走」的执行路径**；任何**第三方框架行为的承重事实**；任何**执行路径上的上下文**（会话 id / 作用域 / 租户）；任何**策略或配置的传递**；任何**一个拥有者有多个消费者**的接线；任何**同一段判定的第二份实现**。
- **Lesson 1843 -- 一个能力在两个渲染器之间只长在一半上，它就不是产品的功能，是那一个渲染器的功能；「能改」与「能看」是两个缺口；同一件事服务端用两个名字发布，客户端只读一个名字就会把一半的回答读成「没有」；而一道门禁的第一版反向验，会当场指出自己的判据落在散文上**（2026-12-09，AetherCode 波次 103 / R482）
  - ⇒ ★ **判据（一）：★ 判「一个能力有没有」，要问「哪些渲染器有」，不是问「产品有没有」** —— `setProfile` 在守护进程的 stdio 与 HTTP 两个传输上都注册、`getState` 也发布着档案清单与生效中的覆盖，而 **TUI 的整个源码树里 `setProfile` 零命中** ⇒ ⇒ ★ **服务端有 ＋ 客户端有一个有另一个没有 ⇒ 这个能力存在吗？—— 不存在** ⇒ ⇒ ⇒ **通用形状：★ 「产品支持 X」这句话，必须在**所有**渲染器上都成立，否则它是那个渲染器的支持** ⇒ ⇒ ⇒ **⇒ 修法是「把缺的另一半补上」，不是「记成某个客户端专有」** ⇒ ⇒ ⇒ **⇒ 而补的方式要让两边读到**同一份**真相**：一个读者模块 ＋ 一个只负责画的组件 ⇒ 清单是守护进程的，客户端不持副本
  - ⇒ ★ **判据（二）：★ 「能改」与「能看」是两个缺口，别塞进一行** —— R482 关掉的是「**入口**」那一半；而 TUI **从不显示**当前生效的档案（桌面端的头部有一个带 🔒 的指示），也**从不显示**意图判定（守护进程在 `getState` 里发布了 `intent` / `intentLabel` / `intentReason`）⇒ ⇒ ⇒ **一个能被改、却看不见的状态，改完还是不知道改没改成** ⇒ ⇒ ⇒ **⇒ 登记时按「一半一个缺口」拆行**（本轮拆成第 134 / 135 两行，都未修）⇒ ⇒ ⇒ **⇒ 而「在册但没有行」等于不可数**（§七 的 `intent-recognition` 段写着「TUI 侧没有判定展示面」，而 §7.2 的 item-level 表里没有它 ⇒ **没有行的东西不会被一轮重读捡起来**）
  - ⇒ ★ **判据（三）：★ 同一件事服务端用两个名字发布，客户端只读一个名字 ⇒ 一半的回答看起来像「没有」** —— `getState` 说 `profileOverride`，`setProfile` 的回答说 `profile`；只读前者的读者，会把 `setProfile` 的成功回答读成「没有覆盖」⇒ ⇒ ⇒ **通用形状：★ 跨进程的同一个事实可以有多个名字，而「只认一个」的读者不会报错，只会安静地读到空** ⇒ ⇒ ⇒ **⇒ 读者要认全这几个名字（`readProfileOverride`），并把这个事实写进代码注释** ⇒ ⇒ ⇒ **⇒ 而这条只能靠「读那两个答案」量出来 —— 任何一份答案单独看都不缺字段**
  - ⇒ ★ **判据（四）：★ 一道门禁的第一版反向验会当场指出自己的判据落在散文上** —— 本轮四条反向验没咬住：① `setProfile` 方法体的**注释**里也写着 `"auto"` ⇒ 量的是散文不是代码；② 同一行 Java 被**两个方法**发布 ⇒ 单次替换改的是另一个；③ 读者在 Ink 侧被调用**两次** ⇒ 替换只改了一次；④ 改名成 `setProfileXX` 之后源码里**还留着** `setProfile` 这个词 ⇒ 「提到过」的判据看不见改名 ⇒ ⇒ ⇒ **通用形状：★ 「判据落在哪个词上」比「判据看起来对不对」更要紧 —— 一个量散文或量词形的判据，会在真正的缺陷面前保持绿** ⇒ ⇒ ⇒ **⇒ 判据要锚在「真的调用」上（`client.request("setProfile"`），不是锚在「提到过」上** ⇒ ⇒ ⇒ **⇒ 而突变必须改在它要测的那一处**：多处出现就要全改
  - ⇒ **适用面**：任何**两个渲染器 / 两个客户端 / 两个传输面**的能力；任何**「一半能力」的登记**；任何**同一事实多个名字**的读取；任何**自带反向验**的门禁（★ **判据要落在代码上，不落在散文上**）。
- **Lesson 1840 -- 一条核对脚本的**期望值**必须取自当前事实，而且它必须报出自己量的那个对象；写死的常量会让它核对上一轮，而且报的是「OK」**（2026-12-09，AetherCode 波次 101 / R480b）
  - ⇒ ★ **判据（一）：★ 被核对的对象必须由参数指明** —— 提交消息的核对脚本里**路径是写死的** ⇒ ⇒ 我写完 R480 的消息（3132 字节）去核对，脚本报「**OK / 3726 字节**」⇒ ⇒ ★ **那个 OK 说的不是刚写的那份**（3726 是上一轮 R479 那份的长度）⇒ ⇒ ⇒ **通用形状：★ 「OK」是核对脚本最常见的输出，而它不说是谁 OK** ⇒ ⇒ ⇒ **⇒ 判据：★ 核对脚本先报出它量的对象的标识（文件名 / sha / 长度），再报结论**
  - ⇒ ★ **判据（二）：★ 期望值必须取自当前事实** —— 远端指针的核对脚本里**期望值是上一轮的 sha** ⇒ ⇒ 远端其实**已经**是本地那个 commit（`cb3d2071`），脚本却报「**REMOTE_DIFFERS**」⇒ ⇒ ⇒ **⇒ 而这次报错的不是「OK」而是「不一致」—— 后者更危险**：它会让人以为远端没推上，于是**重推一遍** ⇒ ⇒ ⇒ **⇒ 通用形状：★ 一个核对脚本的「不一致」结论，要先确认它核对的期望值本身是活的** ⇒ ⇒ ⇒ **⇒ 判据：★ 期望值取自 `git rev-parse HEAD` 这类**当场读出来**的事实，而不是抄下来的常量**
  - ⇒ ★ **判据（三）：★ 两次都发生在同一个文件的同一个字段上** —— 路径是常量、期望值也是常量 ⇒ ⇒ ⇒ **⇒ 而它们是**同一类**错：把上一轮的输入抄成了这一轮的输入** ⇒ ⇒ ⇒ **⇒ 配套：★ 临时脚本最容易这样，因为它「上一轮还能用」** ⇒ ⇒ ⇒ **⇒ 判据：★ 每轮复用临时脚本时，★ 逐个看一遍它的**输入**（路径、sha、期望长度）**
  - ⇒ **适用面**：任何**核对 / 校验 / 比对脚本**；任何**跨轮复用的临时脚本**；任何**报告「OK」或「不一致」的工具**。
- **Lesson 1839 -- 一个测量仪器要量「实际发生的那件事」，而不是「有人来问的那件事」；发布方必须是**知道它发生了什么的那一层**，而消费端只渲染；**WHEN 与 HOW LONG 是两个事实**；**失败不能被吞成拒绝**；**注册要放在别的特性的 try 块之外**（2026-12-09，AetherCode 波次 101 / R480）**
  - ⇒ ★ **判据（一）：★ 仪器量的是「有人来问的那件事」，它就只看得见罕见的那一半** —— 引擎每轮 query 之前都在自动压缩（预检压缩），而 `CompactMethods.recordEvent` 的唯一调用者是 `CompactMethods` 自己 ⇒ 压缩历史里只有「 somebody 问过 RPC 」的那些压缩 ⇒ ⇒ ⇒ **通用形状：★ 一条「记录」的覆盖面，往往等于「谁触发了它」，而不等于「它发生了多少次」** ⇒ ⇒ ⇒ **⇒ 而这个偏差不会自己显形** —— 面板看起来在工作（有内容、有渲染），只是**内容偏了** ⇒ ⇒ ⇒ **⇒ 判据：★ 量一件事之前先问「这件事有几种触发方式」，而仪器覆盖了哪几种**
  - ⇒ ★ **判据（二）：★ 发布方必须是知道它发生了什么的那一层，消费端只渲染** —— 修法不是「让 RPC 层也去问引擎一次」，是**引擎发布、协议层渲染** ⇒ ⇒ ★ **RPC 层因此不再自己记一份** ⇒ **同一个压缩不会被记两次**（两份渲染还略有出入）⇒ ⇒ ⇒ **通用形状：★ 一份事实只能有一个主人**（Lesson 1837 的同一条，在事件流上的形状）⇒ ⇒ ⇒ **⇒ 而「主人发布、客户端只提供措辞」这条已经在 R477 用过一次** ⇒ ⇒ ⇒ **⇒ 判据：★ 当两个层次都在记同一件事时，量一下「两份会不会不一样」—— 会不一样的那份就该删掉**
  - ⇒ ★ **判据（三）：★ 「没发生」也必须能被表达，否则仪器会被噪音淹掉** —— 预检压缩**每轮都跑**，而「没到压缩器就返回」也是一次尝试 ⇒ 若每次都发布，历史会被「什么都没发生」填满 ⇒ ⇒ **面板的「上次压缩」永远是跳过** ⇒ ⇒ ⇒ **⇒ 所以发布条件必须是「引擎真的问了压缩器」，而这个判断属于引擎自己的理由标签**（`CompactOutcome.attempted()`）⇒ ⇒ ⇒ **通用形状：★ 事件流要区分「发生了」与「没发生」，而这个区分得由**知道真相的那层**来判** ⇒ ⇒ ⇒ **⇒ 否则第二层就得从字符串重新推一遍那个区分 —— 那是一份会漂的分类法**（R743 的同一条）
  - ⇒ ★ **判据（四）：★ WHEN 与 HOW LONG 是两个事实，装错槽位就是一个弥天大谎** —— 客户端读 `lastEvent.ts`，而守护进程**从不发 `ts`** ⇒ 面板的「上次压缩」永远为空 ⇒ ⇒ 而**两处「拒绝」把墙钟毫秒塞进了 `ms`（时长槽）** ⇒ 历史宣称「一次压缩花了一兆七千年」⇒ ⇒ ⇒ **通用形状：★ 一个字段装错了东西，比没有这个字段更坏**（读者会拿它当读数）⇒ ⇒ ⇒ **⇒ 配套：★ 一个消费者读不到的字段，等于这个功能没做** —— 客户端**声明**了 `ts`（类型读起来像有），守护进程**不发**（生产里没有）⇒ ⇒ ⇒ **⇒ 而「声明的形状」与「实际的形状」是两份契约，必须对账**
  - ⇒ ★ **判据（五）：★ 失败不能被吞成拒绝** —— SDK 包装层把异常吞成「压缩器拒绝了」⇒ ⇒ 断路器**永远不跳**、面板的「自动压缩已关闭」徽章**永远不出现** ⇒ ⇒ ⇒ **通用形状：★ 把「失败了」与「拒绝了」合并，两个下游就都失去了信号**（一个该重试，一个该停手）⇒ ⇒ ⇒ **⇒ 而它们在报告上一模一样**（都表现为「没动」）⇒ ⇒ ⇒ **⇒ 判据：★ 每一个「没动」都必须能说出是哪一种「没动」**
  - ⇒ ★ **判据（六）：★ 注册要放在别的特性的 try 块之外** —— HTTP 路径的 `compact/*` 注册在**内存安装**的 try 块里 ⇒ ⇒ 一次内存安装失败就把整个 `compact/*` 命名空间带走 ⇒ ⇒ ⇒ **通用形状：★ 一个能力死在**无关特性**的失败里，是「半接线」的另一种形状** ⇒ ⇒ ⇒ **⇒ 判据：★ 注册与它依赖的东西，要么在同一层，要么在它外面**
  - ⇒ **适用面**：任何**事件流 / 历史 / 仪表盘**（★ **量的是触发方式还是发生次数**）；任何**跨层发布**（★ **主人发布，消费端渲染**）；任何**「没发生」也要能被表达**的流；任何**字段与槽位**（★ **WHEN ≠ HOW LONG**）；任何**失败与拒绝**的分类；任何**注册位置**（★ **别让它死在别人的 try 块里**）。
- **Lesson 1838 -- 一个状态应当住在**字段**里，而不是住在散文里；「状态是不是真的」与「状态有没有写对」是两件事，门禁只该管后一件；一道门禁问「这个名字是不是真的」时，它的证据来源必须排除被它检查的那张表本身；按**列索引**读表，就是把表结构的第二份拷贝写进了门禁（2026-12-09，AetherCode 波次 100 / R479）**
  - ⇒ ★ **判据（一）：★ 状态住在散文里 ⇒ 一轮关掉一个缺口，不必碰那句散文 ⇒ 什么都不会红** —— 回源核 §7.2 剩下那 20 行「未修 / 部分修」，**11 行其实早已修好、或原判据已过期**（R425 / R431 / R443 / R471 / R472 / R473 / R474 / R420u），而登记册仍写着相反的话 ⇒ ⇒ ⇒ **通用形状：★ 一份「现在怎么样」若是散文的一部分，它就既不会被更新、也不会被检查** ⇒ ⇒ ⇒ **⇒ 修法不是「记得去改那句散文」，是**把它变成一个字段** —— 状态进列，值从行自己的标记里**抽**出来（不新写一遍）⇒ ⇒ ⇒ **⇒ 而这正是它要的：一轮重读从此是「一列的 diff」**
  - ⇒ ★ **判据（二）：★ 一道门禁要说清自己管哪一半** —— 新门禁 `scripts/check-blog-register-status.py` 管的是**形状与一致**（列在不在、值在不在四词汇里、**列与行自己的标记说的是同一件事**、点名的轮次是不是真的、还开着的行有没有点出一个可核的锚点）⇒ ⇒ ★ **而「状态是不是真的」是读源码的结论，任何规则都重算不出来** ⇒ ⇒ ⇒ **通用形状：★ 「能不能从上下文重新算出来」是派生值与事实的分界线**（Lesson 1837 的同一条）—— **能重算的（形状、一致）归门禁，不能重算的（真不真）归人** ⇒ ⇒ ⇒ **⇒ 而两者必须分开写**：写成一句「门禁保证每一行的状态是对的」，读者就会把门禁的绿当成事实的绿 ⇒ ⇒ ⇒ **⇒ 配套：★ 一条「必须保持绿」的反向验要把这条边界钉住**（只改正文的措辞、不动标记 ⇒ 门禁不许红）
  - ⇒ ★ **判据（三）：★ 一道门禁问「这个名字是不是真的」时，它的证据来源必须排除被它检查的那张表本身** —— 新门禁问「这个轮次是不是真的」，而它的证据来源是**账本**（登记册去掉 §7.2 ＋ backlog）⇒ ⇒ **为什么必须排除**：否则**凭空写进一格里的轮次，会通过它自己那一格进入账本** ⇒ ⇒ ⇒ **⇒ 而这条判据当场抓到两处**：① **账本的真洞** —— R419e 关掉了 §7.2 第 4 行，而**整个仓库里没有任何别处提到过它**（D 表记了工作与提交号，却没记轮次号）⇒ 账本补上；② **门禁自己的洞** —— 它按**整节**切账本，把 §7.1d / §7.1e 也切掉了，而 R419h 恰恰记在那两节里 ⇒ ⇒ ⇒ ⇒ **通用形状：★ 量具的取样范围要当心** —— 切得太宽会把证据切掉，切得太窄会把被测对象切进来
  - ⇒ ★ **判据（四）：★ 按**列索引**读表，就是把表结构的第二份拷贝写进了门禁** —— 三道门禁按列索引读 §7.2（slug 一道、基线一道）⇒ ⇒ 本轮给这张表加了一列 ⇒ ⇒ 若不改，它们会**静默地读错列** ⇒ ⇒ ⇒ **而静默读错列的门禁照样报绿** ⇒ ⇒ ⇒ **通用形状：★ 表头才是「哪一列是谁」的唯一真相** ⇒ ⇒ ⇒ **⇒ 判据：★ 门禁解析列一律**按列名**，不按位置** —— 位置会漂，名字不会
  - ⇒ ★ **判据（五）：★ 一条判据如果会打在合法的地方，它训出来的习惯是忽略它** —— 「已修的行不得含残余措辞」这条候选判据本轮**量过命中面**：**仍然 17 行 / 开着 14 行 / 残余 3 行**的「已修」行在**叙述历史**（那半句写的是当年，还差什么）⇒ ⇒ ⇒ **⇒ 它会打在十七处合法历史上** ⇒ ⇒ ⇒ **⇒ 假阳性比假阴性更贵** ⇒ ⇒ ⇒ **⇒ 而「已修」行的措辞该不该改，是人的问题；门禁管的是「这一格写没写、写得对不对」**
  - ⇒ **适用面**：任何**登记表 / 对账表的状态列**；任何**「现在怎么样」写在散文里**的地方；任何**门禁自己的取样范围**；任何**按位置解析表结构**的脚本；任何**判据的命中面**（★ **先量再写**）。
- **Lesson 1837 -- 一行的身份应当住在**登记册自己**手里，而不是住在对方的措辞里；一个 slug 是**分配一次**的坐标，不是**推导出来**的；「措辞对不对」是人的问题，门禁只该管「形状与唯一性」；**键失联**与「过期」是两种病（2026-12-09，AetherCode 波次 99 / R478）**
  - ⇒ ★ **判据（一）：★ 跨系统对账的键，必须由**对账的一方**拥有** —— 登记册的行号住在登记册自己手里（§7.2 的行号、backlog 自己的 `A` 标签），而 slug 的 `<scope>-<nn>-<claim>` 三段里，**scope 与 nn 全是我方自己的编号**，**对方的节号 / 序 / 标题一个都不进 slug** ⇒ ⇒ 对方改一次文章（改标题 / 改节号 / 插一条），登记册的**行数与计数一个都不动**、**什么都不会红** —— 而那不是「过期」，是「**键解析不出来了**」⇒ ⇒ ⇒ **通用形状：★ 键失联与过期是两种病**（一个要重算，一个要换坐标），而**它们在报告上一模一样**（都表现为「对不上」）⇒ ⇒ ⇒ **⇒ 判据：★ 问一句「这个键由谁拥有」；答案若是「对方」，那它随时会消失**
  - ⇒ ★ **判据（二）：★ 一个 slug 是**分配一次**的坐标，不是**推导出来**的派生值** —— 「取自该行的实质」是一次**人工判断**（挑那个词的人知道它在说什么），不是一条可以重算的规则 ⇒ ⇒ ⇒ **通用形状：★ 「能不能从上下文重新算出来」是坐标与派生值的分界线** —— **能重算的是派生值**（会随对方改文案而漂），**不能重算的是坐标**（要**冻结**：行的措辞以后可以改，slug 不改）⇒ ⇒ ⇒ **⇒ 而这正是它要的**：键不再随措辞漂
  - ⇒ ★ **判据（三）：★ 「措辞对不对」是人的问题，门禁只该管「形状与唯一性」—— 而这条边界要由一条「必须保持绿」的反向验守住** —— 把 slug 的**措辞那一半**换掉（scope 与编号都不动），门禁**不许红** ⇒ ⇒ ★ ★ **★ 而边界画在哪，是本轮实测出来的一条**：换掉**措辞** ⇒ 绿；换掉 **scope / 编号** ⇒ **必须红**（那已经不是措辞了，那是「这一行指向别的东西了」）⇒ ⇒ ⇒ **⇒ 第一版把边界画错了** —— 反向验改的是**整个 slug**，于是它与门禁自己的规则 4（博客行的 slug 必须以**它自己的文章**开头）**自相矛盾**：门禁的 docstring 说「改名必须保持绿」，而它自己的规则说「改了 scope 必须红」⇒ ⇒ ⇒ ⇒ **通用形状：★ 一道门禁的「豁免边界」和它的「规则」必须在同一条语义上** —— 否则门禁的 docstring 与门禁的行为互相打脸，而读者只会怀疑其中一个
  - ⇒ ★ **判据（四）：★ 反向验的突变必须改在它要测的那一处** —— 第一版的突变改的是**行内第一个**匹配 ⇒ 那通常在**行的正文里**，不在 slug 那格 ⇒ ⇒ 突变「活了下来」⇒ ⇒ ⇒ **通用形状：★ 一个突变若改错了地方，它报告自己是「门禁没抓住」** ⇒ ⇒ ⇒ **⇒ 而「门禁没抓住」与「突变改错了地方」在报告上一模一样** ⇒ ⇒ ⇒ **⇒ 配套：★ 突变的目标要锚在**构造**上**（slug 在**最后一格** ⇒ 锚在**行尾**），不是锚在「第一个像它的字符串」上；★ 配套：★ **期望的措辞必须与门禁自己打印的句子一致** —— 本轮有一处「may not share」与「must not share」之差，夹具因此报「为错误的理由抓住」，而**门禁是对的、夹具是错的** ⇒ ⇒ ⇒ **⇒ 而这种错必须由「夹具坏 ≠ 门禁坏」分开报**，否则读者会去改一个没坏的量具
  - ⇒ **适用面**：任何**跨仓 / 跨系统的对账表**；任何**人工挑选的标识符**；任何**「人负责措辞、机器负责形状」的分工**；任何**反向验的突变**（★ **锚在构造上** ＋ **期望句与门禁的句子一致**）。
