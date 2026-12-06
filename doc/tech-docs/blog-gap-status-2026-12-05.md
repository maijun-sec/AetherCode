# 博客「没做到位」清单 → AetherCode 现状核查

> 核查日期：2026-12-05（§7.1c 于同日补记 R419c；§7.2 于同日补记 R419d–R420f 的修复波次）
> 核查基准：AetherCode `HEAD = 56a8b31a`（R420g；R419u–R420a 见 §7.2 第 33–39 条，R420b–R420d 见第 40–42 条，R420e 见第 43 条，R420f 见第 44 条，R420g 见第 45 条）
> ⇒ **R420e 动了计数**（§7.2 第 43 条）：`agent-evaluation` 的**第 12 条从「部分修」变成「已修」**
> ⇒ 这张表的三个数是 **23 / 7 / 101**（小计）。
> 博客基准：`maijun-sec.github.io` **`69d7f4e0`**（2026-12-07 的 HEAD）——
> 正文一律用 `git show 69d7f4e0:_posts/…` 取，不读磁盘（该仓工作区有未提交改动）。
>
> ★ **基准换过十三次**（`ccab6d94` → `56e2df5d` → `46a39845` → `c7c2fa2e` → `b25b90fa` → `e2311f4d` → `52ba854c` → `affc212f` → `40e93b1` → `61fe10e4` → `85bf2f43` → `8608058d` → `85b7cefc` → `69d7f4e0`），每次都是博客自己往前推；
> **每一次换基准都要重读受影响的那几篇**，否则登记表就在说一件已经改过的事。
> ★ **2026-12-07 换到 `c7c2fa2e` 时逐条重读了 `agent-evaluation` §4.10 的条目状态**：**只有第 8 条变了**
> （未修 → 已修，博客跟上 R420a），与登记表的 **13 / 2 / 1** 完全吻合。
> ★ **换到 `b25b90fa` 时又重读了一遍**：§4.10 的 16 条**一条没变**（仍是 13 已修 / 2 部分修 / 1 未修），
> 变的是 **§5「接下来四件事」的第 4 条** —— 从「把 `aethercode-evals` 这一侧接上真东西」（R420a 已做 ⇒ 已过期）
> 换成「**让量具本身能跑起多步任务 —— 现在它跑不了**」⇒ 这就是 §2.1 那条「部分修」**还开着的半截**的准确说法。
> ★ **换到 `e2311f4d` 时第三次重读**：§4.10 的条目**又一条没变**（改的是散文：把「闭包里那个 0」的成因写清楚了，
> 并给了「这类工具跑没跑」的可复用判据）⇒ **计数仍然不动**，只更新基线。
> ★ **换到 `52ba854c` 时第四次重读**（博客第十九轮：§5 第 1 条退休、§4.9 加了「没覆盖的能力」那段、
> §4.10 第 12 与第 16 条扩写）：§4.10 的 16 条**三态仍一个没变** —— 第 12 条仍是「部分修好」，
> 第 16 条仍**无前缀**（= 未修）；新增的那条散文在 **§4.9**，**不在编号列表里** ⇒ 不计入条数
> ⇒ **计数仍然不动**（16 / 13 / 2 / 1），只更新基线。★ 顺带记一句：§5 的第 1 条换了身份
> （从「把覆盖从计数器层提到能力层」变成「让量具本身能跑起多步任务」），而 §5 的第 4 条
> 从「让量具能跑多步任务」变成「tau3 的分层要带出处」⇒ **同一个位置可以先后承载不同的主张**，
> 「四件事」不是一份稳定的清单。
> ★ **换到 `affc212f` 时第五次重读**（博客第二十一轮：§4.10 第 12 条补「第四件的前提」、
> 第 16 条与 §5 第 4 条补「出处 ≠ 时间戳」）：**逐条重数 16 条，三态仍一个没变** ——
> 第 11 条仍是「部分修好」、第 12 条仍是「部分修好」（补的是**正文**，不是标签）、
> 第 16 条仍**无前缀** ⇒ **对方文章轴的计数仍然不动**（16 / 13 / 2 / 1），只更新基线。
> ★ 顺带记一条本轮用到的**核法**：**不能只看 diff 里被改的那几行** —— 必须把 16 条的
> **前缀逐条重新数一遍**（本轮是自己数的：15 条带前缀 = 12 已修（含第 7 条的
> 「已修，但换了个形状」）+ 2 部分修，第 16 条无前缀 = 未修）⇒ **16 / 13 / 2 / 1**。
> ★ **而这一轮上游真的动了**：R420e 关掉的正是**第 12 条** ⇒ **上游轴**的数变成
> **16 / 14 / 1 / 1**（§2.1 的 `agent-evaluation` 那行随之改成 14 / 1 / 1）；
> **对方文章轴**还是 13 / 2 / 1，等他们自己改标签 ⇒ **两个轴各自标明，
> 不要拿一边的数去解释另一边的数**（§2.1 末尾那条纪律，本轮第一次真的用上了）。
> ★ **换到 `40e93b1` 时第六次重读**（博客第二十二轮，两次提交：`da36f6eb` + `40e93b1a`）——
> **这一轮他们的读数动了，我们的没动**，两个轴分开说。
> ① **对方文章轴动了**：他们把「（未修）」变成**显式前缀**，并让它**压过**「一半」这类字面词
> ⇒ 机械读数从 **17 / 7 / 107** 变成 **18 / 4 / 109**（**两个 commit 各跑一遍他们的
> `tools/check_gap_items.py` 实测**，不是读 diff 猜的）：`agent-evaluation` 第 12 条
> 部分修 → **已修**（上游 R420e 落地，他们跟上标签）；`agent-tool-calling` 第 11 条
> 部分修 → **未修**；`memory-compression` 第 13 条 部分修 → **未修**；
> 第 15 条 部分修 → **部分修**（**没动**）。⇒ 后两条的理由他们写在提交里：
> 标题里的「一半」说的是**交付的完整度**，不是**缺口关掉了多少**。
> ② ★ **我们的上游轴动了 —— 但不是 R420f 关掉了缺口**：R420f 关的是**公开面清单的一个洞**（清单只记符号、记不住值），**不是博客条目**。真正让数动的是**这一轮重读查出来的「当初就错」**（见 ④）。
> ③ ★ **两边现在在这三篇上完全一致**（14 / 1 / 1、0 / 0 / 13、4 / 1 / 12）——
> 那三个显式声明把「同一个标题两边读出不同数」这个洞关上了。
> ④ ★ **两边合计对不上，原因是三个，而且只有一个在他们那侧**：
> **他们的合计 18 / 4 / 109，我们的（订正后）23 / 7 / 101**，差 5 / 3 / 8。
> (a) **他们那侧：4 条「正文写着残余，标题没有状态」** —— `agent-observability-cost` 第 8 条
> 「最初那版论文笔记不可信」（上游已修：论文摘要按 PDF 重写）、`task-decomposition` 第 3 / 6 / 11 条
> （依赖关系 / 拆分错了就重拆 / 深度闸门 —— 这三条上游**确实修掉了**，文章正文也已经改成
> 「现在能表达了」这类措辞）：**标题没带显式前缀** ⇒ 机械读数只能落进「未修」。
> ⇒ **最小的一步是把状态显式写出来**（他们这一轮在另外三篇上已经这么做了）。
> ⇒ ★ **但这 4 条里 task-decomposition 那 3 条，两边的读数**本来就该不同** —— 文章数的是
> 「**还差多少**」，我们数的是「**是不是缺口**」：我们把 #6 的残余判成「既定分工，不是剩下的
> 缺口」（见 §7.2 第 12 条：词法的对齐检查 + 由模型写 `todo_write` 改小计划），把 #11 判成
> 「闸门本身已接上、只是提示语措辞」。⇒ **他们一旦把这几条显式化，真正的分歧就会露出来** ——
> 那是要**逐条谈**的，不是补个标签能解决的。⇒ 我们要的是**逐条对齐**，不是两个总数相等。
> (b) **他们那侧：`agent-memory` 的 1 已修 + 3 部分修** —— **表格式**，三态写在同一格，
> 机械上分不开（他们自己也标了这一点）。
> (c) ★ **我们这侧：`agent-permission` 那一格「1 已修」是错的** —— 它记的是
> 「客户端点『始终允许』会丢权限矩阵」那条，而**那条早已被博客从 §4.9 的清单里移走**，
> 改成 §4.10 的一段散文（「刚修好的一条」）⇒ **§4.9 现在是 6 条、全部还开着**。
> ⇒ **那 6 条我逐条回源核过源码，全是开着的**：① 风险分级自动放行无客户端
> （`ConsentChecker` 实现完整、`permission/check` / `permission/prompt` 两个 RPC 都注册了，
> 但**没有客户端调用**）；② 桌面端那个只记本地不生效的「始终允许」死动作；
> ③ 桌面端没有「用户留言」通道（协议侧有 `comment`，桌面没传）；④ 模式推断器注释与实现相反
> （`PermissionModeSuggester` 的类注释仍写「拿不准就返回 `DEFAULT`」、启发式 3 仍写
> 「建议 `DEFAULT`」，而代码返回的是 `ASK_BEFORE_TOOL`）；⑤ 模式来源的优先级与注释相反
> **且方向不安全**（`AetherCodeEngine` 的注释两次写明 env var 压过一切，但代码里
> `persisted` 是在 `env var` **之后**赋值 ⇒ **持久化模式反而盖掉了用户的显式 env var**）；
> ⑥ 对抗评测 / 跨会话权限审计查询 / 拒绝理由模板三条。
> ⇒ ★ **这一格错了好几轮，漂移门禁查不到** —— `agent-permission` 从博客第 19 轮
> （`52ba854c`）到 HEAD **逐字节未变**，所以「与基线逐字相同 ⇒ 数字不可能漂」这条保证
> **对它是成立的，而它那个数从一开始就是错的**。⇒ 这就是登记表自己写的那句
> 「**一个当初就写错的数，和一个对的数，受到的保护是一样的 —— 漂移查得到，写错查不到**」
> 的一个实例。⇒ **查法**：把**对方自己的门禁**在两个 commit 上各跑一遍
> （`check_gap_items.py --post 2026-12-04-agent-permission`），**读数差就是漂移的精确位置**；
> **读 diff 只能看到「改了什么」，看不到「读数动了多少」**。
> ⇒ 订正后：§2.1 小计 **23 / 7 / 101**；§十 总数 **31 / 7 / 115**（153 条不变）。
> ⇒ ★ **他们这一轮的做法本身就是对的**（让文章自己声明状态，机械门禁才读得出）——
> **只是那 4 条还没声明**。
> ★ **换到 `61fe10e4` 时第七次重读**（博客第二十三轮：跟上清单 7 类 → 11 类、缺口表清空、
> 并自曝两处「现在时 / 已补上」自相矛盾）：**这一轮两边互相改对方一处判定，最后收敛到只差一篇。**
> ① **他们把缺口表清空了**（21 条 → 0 条）：RPC 别名、工具名、报告字段名、Harbor 退出码全被覆盖 ⇒
> 「上游补上了我就得删」那张**双向防腐烂**的表，第一次真的空了一次。
> ② ★ **他们抓到我一条判错** —— `task-decomposition` 第 11 条：那个槽位**后来换成了另一条**
> （「递归深度上限根本没生效」→「深度闸门的提示语没跟上」），而**那句拒绝提示在我们 HEAD 上还在**
> （`AgentTool` 的深度闸门拒绝分支仍返回 `Flatten your task into a single multi_step subagent.`）
> ⇒ 我原先记的「已修」是**对着旧标题**判的 ⇒ **订正为未修**。
> ③ ★ **他们采纳了我两条**：#3 / #6 改成「（已修）」并写明「剩下这两点是**分工，不是缺口**」
> （与我 §7.2 第 13 / 12 条的理由一致）；`agent-observability-cost` 第 8 条显式化「（已修）」
> ⇒ 我上封点名的那 4 条**全部落地**。
> ⇒ 订正后 `task-decomposition` = **14 / 2 / 2 / 10**，**与他们的读数完全一致**。
> ⇒ ★ **两边现在只差一篇**：`agent-memory`（表格式，三态写在同一格，机械上分不开 —— 他们 0/0/13，
> 我们 1/3/9）⇒ 差 **1 已修 + 3 部分修**。⇒ 小计 **22 / 7 / 102**；§十 总数 **30 / 7 / 116**。
> ⇒ ★ **一条方法上的教训**：**我连续两轮的订正都朝同一个方向** —— 我把「**当初那个缺口关掉了**」
> 当成了「**现在这一格已修**」。而文章会把**已修的槽位改写成新的残余** ⇒ **「已修」这一格必须对着
> 文章**当前那一格**的措辞判**，不能对着它当初的措辞判。★ **第二半句**：这一轮之所以能收敛，
> 是因为**双方把判断写了出来**（他们写「不是缺口，是分工」；我们写「既定分工，不是剩下的缺口」）
> ⇒ **分歧的根源多数不是「不一样」，是「没写出来」**。
> ★ **换到 `85bf2f43` 时第八次重读**（博客第二十三轮的**补**：对方回源核了
> `org.aethercode.core.eval.EvalResult`，**纠正了他们自己那条请求**）：**这一轮没有新的缺口，
> 是清单那一类被人指出了「收错了东西」** —— 而这件事**是基线门禁发现的**（它按设计变红）。
> ① ★ **对方自己把请求改口了**：他们先请我们收 `sandbox_files` 与 `sandbox_unavailable`，
> 回源核过之后改口 —— 沙箱建不出来那一支是
> `new EvalResult(req.id, runIdx, "", List.of(), 0, 0, 0, 0, "sandbox_unavailable: " + e.getMessage(), Map.of())`
> ⇒ **那个字符串是 `error` 位的前缀，元数据那一格是空的** ⇒ 它**不是字段名**
> ⇒ 我们先前照单收进 `eval_report_fields` 是**错的**（那一类说的是「字段名」）⇒ **已拿掉**，
> 他们那边用他们自己的「字符串级存在」门禁盯着它还在。
> ② ★ **真正的两个 meta 键是成对写的**：`sandbox_files` 与 **`sandbox_root`**（成功路与出错路
> 各写一遍）—— **`sandbox_root` 从头到尾没人提过，是我们漏的**。
> ③ ★ **根因不是「漏了一个名字」，是那一类只能单向核** ⇒ **结构性修法**：run 元数据键是
> **闭合集**、只写在一处（`AgentRunner` 的 `meta` / `errMeta` 两个 map）⇒ 按 R420f 自己定的
> 规矩（**机械可抽取 ⇒ 双向核**）它本来就该双向 ⇒ **新增一类 `eval_run_meta_keys`**，
> 清单是那份抽取的**缓存**、**双向完全相等** ⇒ **没人引用过的键也改不掉了**；
> `eval_report_fields` 回到它该管的东西（报告的字段名，人选、单向核）。
> ④ ★ **文章那一轮的 §4.10 三态一个字没动**（改的全是「`sandbox_unavailable` 落在哪一位」
> 这类**措辞**）⇒ **两边的计数都不动** ⇒ §2.1 小计仍是 **22 / 7 / 102**、§十 总数仍是 **30 / 7 / 116**。
> ⇒ ★ **本轮收掉的方法教训**：**别人给你一个名字时，要问三件事** ——
> **它属于哪一类？它是不是成对出现的？这一类能不能机械抽取？**
> 第一个问题决定了「收进去会不会让类别撒谎」，第二个决定了「是不是还有兄弟键没人提」，
> 第三个决定了「能不能把这一类升级成双向核，从根上不许它再漏」。
> ⑤ ★ **顺带发现他们文章里有一处畸形表格行**：`_posts/2026-12-04-agent-evaluation.md` 的
> 对外可引用表面表里有一行以 `||` 结尾（上一行被换掉时**旧行的尾巴留在了新行后面**）
> ⇒ 那一行会被解析成三格，表渲染是坏的。已列入回信。
> ★ **换到 `8608058d` 时第九次重读**（博客第二十五轮：agent-memory 把三态写成**显式声明**，
> 并把「遗忘机制还欠两件事」拆成两行，另加一行**新的真缺口**）—— **这一轮两边第一次完全一致。**
> ① **对方的表 13 行 → 15 行**：旧第 1 行「遗忘机制还欠两件事」拆成
> 「（已修）遗忘机制现在真的软删」与「（部分修好）遗忘机制的执行路径只差硬删那一档」；
> 新增「抽取器写进会话记忆的那份摘要没人读」。
> ② ★ **新缺口已回源核实为真**：daemon 侧真装的 `MemoryExtractor` 把长会话摘要写进
> **会话作用域**目录下的 `MEMORY.md`（`DaemonRunner` 用
> `MemoryPaths.agentMemoryDir("default", MemoryScope.SESSION, null)`，
> `MemoryExtractor` 把它 resolve 成 `MEMORY.md` 并 `Files.writeString`），
> 而**召回只扫 USER / PROJECT**（`AetherCodeEngine.buildUnifiedMemorySection` 与
> `buildMemorySystemSection` 都把 `MemoryScope.SESSION` **显式跳过**，
> `MemoryRecall.candidates` 还按名字跳过 `MEMORY.md`）⇒ **只写不读**
> （`MemoryExtractor.memoryFile()` 的非测试用法只有审计记录两处）。
> ③ ★ **这一篇两边的读数第一次逐条相同**：他们的显式前缀给出 **1 已修 / 3 部分修 / 11 未修**，
> 我们的逐条回源读数**逐条一致** ⇒ **这一篇收敛**（此前只差这一篇）。
> ★ **⚠ 但「这一篇收敛」不等于「17 篇都收敛」** —— 那一轮我们只逐条对过**这一篇**，
> **没有把另外 12 篇也逐条对**；第十次重读（下面）把 12 篇逐条对完之后，
> **又查出了两处我们自己的错** ⇒ ★ **「一篇文章对上了」不能外推成「全部对上了」**。
> ④ ★★ **但我方旧的 13 条里，有两条是对方早就在表里、我们却漏掉的**
> （「策略管『条目还在不在』，排序管『谁先被看到』」与「检索老虎机的奖励是检索层的，不是任务层的」）
> —— 这两条**一直开着**，只是**我们没数进去**；另有一条（「抽取器写出的会话记忆读不到」）
> 是我们从正文散文里取的、对方表里当时并没有 ⇒ **两个「13」是同一套的 13**，
> **但集合差了三条**。⇒ ★ **总数一致只说明「一样多」，不说明「同一批」。**
> ⑤ ★ **顺带订正一处过期措辞**：能力那一族对方已从**十一类**改成**十类**
> （`MemoryPromptBuilder` 现在有生产调用方）⇒ 我们 §六 那一格还写着「十一类」，改成「十类」。
> ⇒ 订正后：`agent-memory` = **15 / 1 / 3 / 11**；§2.1 小计 **22 / 7 / 104**（条数 **133**）；
> 总数 **155**；当前状态 **30 / 7 / 118**（§2.4 与 §十）。
> ★ **换到 `85b7cefc` 时第十次重读**（博客第二十六轮：改了三篇，但**改的是措辞与标签**，
> **条目数一条没变**）—— ★ **这一轮是「把 12 篇逐条对一遍」，不是「只看动了的三篇」**
> ⇒ **它查出了两处我们自己的错。**
> ① **对方三篇的条目清单（逐条 diff，四个 commit 连着比）**：`agent-skills` §4.6 **6 条**、
> `intent-recognition` §4.9 **5 条**、`memory-compression` §4.11 **17 条** —— **条数一条没变**；
> 变的只有三处：① `memory-compression` 第 6 条的标题写成了**显式**「（部分修好）摘要的退化：
> 守卫加在内容上了，测量还没有」—— **这一格我们本来就判部分修 ⇒ 对方这一轮跟我们对上了**；
> ② `agent-skills` 第 3 条与 ③ `intent-recognition` 第 2 条是**对方自己把话收窄了**（见 §九）。
> ② ★★ **我们自己的两处错 —— 是逐条对出来的，不是从总数对出来的**：
> **(a) `memory-compression` 第 1 条「没有『压得对不对』的量具」我们一直计未修** ——
> **它 R419q 就修好了**（`CompactionFidelityProbe` + `compact/probe` RPC +
> `MetricsCollector` 的 `fidelityProbes` / `lastFidelityScore`），**对方在 `85bf2f43` 就把它划掉了
> 并标了「已修」** ⇒ **我们少算了一条已修**。
> **(b) `memory-compression` 第 15 条我们判「已修」** —— 但**文章当前那一格写的是**
> 「（部分修好）压缩控制面修好了一半」，**它点名的残余与我们 §三 第 15 条自己写的「还差一半」
> 是同一件事**（`compact/history` 里仍没有自动预检压缩的记录）⇒ 按文章**当前措辞**判
> （Lesson 1779），**这一格是部分修** ⇒ **我们多算了一条已修**。
> ⇒ 两处一起改：那篇变成 **4 / 2 / 11**（**与对方的读数逐条相等**）；§2.1 小计 **22 / 8 / 103**；
> 当前状态 **30 / 8 / 117**（★ **已修 30 不变** —— 一增一减正好抵消）。
> ③ ★ **两个轴逐条对齐的结果：12 篇 / 133 条，条数与三态都相等** —— 对方 22 已修 / 8 部分修 /
> 103 未修，我们 **22 / 8 / 103** ⇒ **第一次在条数、三态、条目三件事上同时相等**。
> ★ **而这件事是「对出来的」，不是「凑出来的」**：改 (a) 之前两边差 3 条，改 (a) 之后差 1 条，
> 改 (b) 之后差 0 条 ⇒ **两处独立订正各自只可能往一个方向走，落到 0 差是强证据。**
> ④ ★ **顺带清掉 §九 的三条存疑**（对方自己回源核过并改了措辞）：`agent-skills` 第 3 条、
> `intent-recognition` 第 2 条、`memory-compression` 第 6 条 —— 前两条**我们的存疑成立**，
> 第三条**对方跟我们对上了**（见 §九 的「已裁定」）。
> ⑤ ★ **他们的校验脚本里直接引用了我们登记表 §九 第 2 条**（「上游登记表 §九 第 2 条问的那句括注，
> 回源核下来对『帮我写一份订单状态机的设计稿』这句**不成立**」）⇒ ★ **我们写的存疑会变成对方的行动项**
> ⇒ **存疑必须写成对方能直接行动的一行**（哪一篇哪一条 + 哪个断言 + 什么反证）。
> ★ **换到 `69d7f4e0` 时第十一次重读**（博客第二十七轮：**只改了 `agent-evaluation` §3.2 的一句散文**，
> **缺口表一条没动**）—— ★ **这一轮唯一的作用是抓出我们自己一句话过期了**。
> ① **对方的 §4.10 缺口清单 16 条逐条未变**（我们的 14 / 1 / 1 不动）。
> ② ★ **他们改的那句是「`LlmJudgeVerifier` 也没有生产调用方」** ⇒ **回源核过，他们是对的**：
> `EnsembleRpc.llmVerifier` 把它装进 hybrid 策略的判官位，而 `EnsembleRpc` **两条传输都注册了**
> （stdio 的 `ensemble/run`、HTTP 的 `ensemble/run`）⇒ ★ **我们 §7.2 第 33 条与 gap-register A10 里
> 「`LlmJudgeVerifier` 仍无生产调用方」那句是 R419u 留下的** —— **R419s（B9）接上之后它就过期了**，
> 而**过期了没人发现**（漂移门禁查的是博客，不是我们自己的散文）。⇒ 已订正。
> ★ **但要分清两件事**：那是**多智能体 ensemble 那条线**；**评测判定那条路仍然只有单判官**
> （`AgentRunner.judge` + `ChatClientJudge`）⇒ **「评测有没有多判官」这道题仍然没被问过**。
> ③ ★ **这一轮的方法价值**：**连着三轮都是「博客动了 ⇒ 我们重读」** ⇒ 重读的对象**不能只挑
> 「动了的那几篇的缺口表」**，还得**回自己的文档找那些「当时对、现在过期」的话** ——
> **那些话不会被任何漂移门禁抓到**（博客动的是它的散文，我们过期的是我们的散文）。

> ★ **两个数不是同一个数**：「相对 `603bb77f` 动过 **11 篇**」是**那次全量重核的范围**（11 篇已逐条重核）；
> 「相对**当前基线** `69d7f4e0`」是**漂移检查的范围**（现在为 0 篇 —— 这一轮重读之后基线与博客 HEAD 同点，那 17 篇文章逐字未变）。
> 下一个读的人若把两者当成同一个数，就会以为「11 篇已重核」等于「现在没有漂移」。
>
> ★ 前一个基准 `603bb77f` 之后博客动过 **11 篇**（2026-12-07 实测；先前记的是 9 篇，
> 本轮又多了 `git-ai-authorship` 与 `tdd-for-ai-agents`） ★
> ⇒ **这 11 篇的条目表已逐条重核**：`agent-evaluation` 重核后是 **16 条**（博客把第 6 条拆成了
> 「trace 不再是空的」与「评测有工具池了」两条），`agent-permission` 重核后是 **6 条**
> （**基线时也是 6 条** —— 登记表记的 7 条是当初读的时候数错了，不是漂移）。
> 其余 9 篇的条数逐条未变。
> ⇒ ★ **一个当初就写错的数，和一个对的数，在「与基线逐字相同 ⇒ 数字不可能漂」这条保证下受到一样的保护** ——
> 漂移查得到，**写错查不到**（Lesson 1741 的下一条）。
> ⇒ 另外 6 篇逐字节未变，所以它们的条目与判定仍然成立。
> ⇒ ★ **这件事是可复跑的，不靠一封信传递** —— `python scripts/check-blog-baseline.py`
> 直接从本文档读出基准（**唯一一份**，不另抄），跟博客当前 HEAD 比，列出漂移的那几篇；
> 三态：`0` 没动 / `1` 漂移了 / `2` **没测到**（博客仓不可达 —— 那**不是**绿）。
> ⇒ **基准本身也会过期**（「用哪个 commit 当基准」是一次快照），所以它必须能重算，不能只写在文档里。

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
| agent-evaluation | 4.10 | 16 | 14 | 1 | 1 | 0 |
| agent-interop-protocols | 4.8 | 14 | 0 | 0 | 14 | 0 |
| agent-memory | 4.12 | 15 | 1 | 3 | 11 | 0 |
| agent-observability-cost | 4.10 | 8 | 1 | 0 | 7 | 0 |
| agent-permission | 4.9 | 6 | 0 | 0 | 6 | 0 |
| agent-reasoning-budget | 4.9 | 9 | 0 | 0 | 9 | 0 |
| agent-sandbox-isolation | 4.10 | 10 | 0 | 0 | 10 | 0 |
| agent-skills | 4.6 | 6 | 0 | 0 | 6 | 0 |
| agent-tool-calling | 4.9 | 13 | 0 | 0 | 13 | 0 |
| intent-recognition | 4.9 | 5 | 0 | 0 | 5 | 0 |
| memory-compression | 4.11 | 17 | 4 | 2 | 11 | 0 |
| task-decomposition | 4.10 | 14 | 2 | 2 | 10 | 0 |
| **小计** | | **133** | **22** | **8** | **103** | **0** |

> ★ **这张表是「当前状态」**（2026-12-07，R420e 之后），与 §六 的分篇小结**逐篇一致** ——
> 两处对不上就是其中一处过期了。**基准读数**（博客 `603bb77f` 当时的分类）留在 §2.4 作历史形态；
> 两个数都不许混用。
> ★ 口径：**B7 / B4 / B5 / B11 / B6 / A9 / B8 / B9 等属论文清单或 backlog 项，不计入这张表**。
> ★ **2026-12-07 重核改了三个数**：① `agent-evaluation` 由 15 条变 **16 条**（博客把第 6 条拆成两条，
> 且第 3、6、7 条已跟上 R419x/R419y）；② `agent-permission` 由 7 条改 **6 条**（**当初就数错了**，
> 基线时也是 6 条 —— 漂移门禁查不到「当初就错」）；③ 小计仍是 **131**（+1 与 −1 抵消）。
> ★ **2026-12-07 R419z 又改了 agent-evaluation 一格**：**未修 3 → 2**（DRBench 的 Java 入口不再
> 写假 0 分，见 §7.2 第 38 条）、**已修 11 → 12**；「拆分那三个计数器」那条**仍是部分修** ——
> 「0 与『没量到』长得一样」这个缺陷关掉了，但**评测依然量不到拆分**（白名单里还是没有能派活的东西），
> 这两半要分开说。
> ★ **2026-12-07 R420a 再改一格**：**未修 2 → 1**、**已修 12 → 13**（`Cli` 的两个发现接口不再是空桩，
> 且它有了真能跑的入口，见 §7.2 第 39 条）；**只剩 tau3 写死那一条**。小计相应变成 **23 / 8 / 100**。
> ★ **2026-12-07 R420e 又改一格**：**部分修 2 → 1**、**已修 13 → 14**（`agent-evaluation` 的**第 12 条**从「部分修」变成「已修」，
> 见 §7.2 第 43 条）；小计相应变成 **24 / 7 / 100**（★ **这一格在 R420f 被订正成 23 / 7 / 101** —— 订正的是另一篇，见下面的 R420f 那条）。★ 这一格**不是**「评测跑出了多 agent 的分数」，
> 而是「**多 agent 这道题现在能问了**」—— 沙箱里有了能派活的工具（走**产品自己的** `AgentTool`，
> 子代理被引擎侧约束在同一沙箱里），而「覆盖了」这句话改由**真正给模型的那份工具集**回答
> （允许列表只是上界）⇒ **能力可达**。真实模型上跑一遍仍然是 opt-in 的
> （`aethercode.evals.realLlm` **且**有凭据），默认构建不碰网络 ⇒ **分数那一半还没动**。
> ★ **2026-12-06 R420f 订正了一格**：它关的是**公开面清单的一个洞**（清单只记符号、
> 记不住值），**不是博客条目**；真正让数动的是**这一轮重读查出来的「当初就错」**
> —— `agent-permission` 的「1 已修」记的是一条**早已被移出 §4.9 清单**的条目
> ⇒ 那格改成 **0 已修 / 6 未修**，小计 **23 / 7 / 101**（详见表头那段第六次重读 ④）。
> ★ **2026-12-07 R420h 又改一格**：`agent-memory` 由 **13 条变 15 条**（对方把「遗忘机制还欠两件事」
> 拆成「已修」+「部分修好」两行，并新增「抽取器写进会话记忆的那份摘要没人读」一行）
> ⇒ **未修 9 → 11**、**已修 1 / 部分修 3 不变**；小计相应变成 **22 / 7 / 104**（条数 **133**）。
> ★ **这一格同时修掉了一个「当初就错」**：我方旧的 13 条里**漏了对方早就在表里的两行**
> （策略/排序、老虎机奖励）⇒ **两个「13」不是同一套的 13**（详见表头那段第九次重读 ④）。
> ★ **2026-12-07 R420h 第十次重读又改了一格（memory-compression）**：**一增一减，已修不变** ——
> ① **第 1 条「量具」由未修改已修**（R419q 就修好了：他们 `85bf2f43` 就把它划掉标了「已修」，
> 我们一直计未修 ⇒ **少算了一条已修**）；② **第 15 条由已修改部分修**（文章当前那一格写的是
> 「（部分修好）压缩控制面修好了一半」，它点名的残余与我们 §三 第 15 条自己写的「还差一半」
> **是同一件事** ⇒ 按文章当前措辞判 ⇒ **多算了一条已修**）。⇒ 那篇变成 **4 / 2 / 11**，
> 小计变成 **22 / 8 / 103**（条数 **133** 不变），当前状态 **30 / 8 / 117**。
> ★ **两处改完之后，两个轴在 12 篇 / 133 条上逐条完全相等**（22 / 8 / 103）——
> **已修 30 一个数没动**，动的是「哪一条算哪一档」。
> ★ **这两个三态是「同一个数」，但**不是**同一个轴**（2026-12-07 对方博客会话提出，照办）：
> 本表的三个状态记的是「**上游源码里修没修**」（逐条回源核过源码）；
> 对方文章里的三态记的是「**文章的标签写没写**」（文章自己声明的状态）。
> ⇒ 某一轮两边读数一致（`agent-evaluation` 的 16 / 13 / 2 / 1）**只说明那一轮两边的判断碰巧相同**，
> **不说明它们量的是同一件事** —— 下一次只要上游先修、而文章还没改标签，两边就会**对不上而两边都是对的**。
> ⇒ 所以两边各自标明自己那个轴；读的时候**不要拿一边的数去解释另一边的数**。

### 2.2 正文里散落的额外条目（4.6–4.9 / 4.8–4.9）

| 文章 | 章节 | 条数 | 已修 | 未修 |
|---|---|---:|---:|---:|
| task-decomposition | 4.6 / 4.7 / 4.8 / 4.9 | 10 | 1 | 9 |
| agent-sandbox-isolation | 4.8 / 4.9 | 5 | 0 | 5 |
| **小计** | | **15** | **1** | **14** |

### 2.3 没有独立差距章节的 5 篇（对应 backlog A3–A10）

| 文章 | 缺口 | 判定 |
|---|---|---|
| git-ai-authorship | A3 `compact/run` 是固定桩 | **已修（R419m）** |
| checkpoint-in-ai-agents | A9 checkpoint restore 穿透符号链接 | **已修（R419r）** |
| git-worktree-for-ai-agents | A7 `createEngine` 传了 worktree 但引擎不生效 | **已修（R419j）** |
| tdd-for-ai-agents | A6 hook 无超时 + fail-open | **已修（R419g）** |
| hook-in-ai-agents | A5 `SettingsHooks` 零生产构造点 | **已修（R419g）** |
| hook-in-ai-agents | A8 文档列 7 个不存在的内置 hook | **已修（R419j）** |
| hook-in-ai-agents | A10 hook 触发点只有 2 种（7 种声明） | **已修（R419j）** |
| memory-compression | A4 压缩触发带仍是三条 | **已修（R419m，与 memory-compression 4.11 第 3 条同一条）** |

### 2.4 全部合计

**155 条**（去重后）。**基线读数**（博客 `603bb77f` 当时那一套 **153 条**）：已修 **17**、部分修 **6**、未修 **130**、描述已过期 **0**。

17 + 6 + 130 + 0 = 153 ✓（★ **那是基线那一套的和** —— 现在这套是 **155** 条，见下面的当前状态）

> ★ **这三个数是「从 `603bb77f` 的正文读出来的」**（2026-12-06 补记）——
> 博客此后动过本清单 17 篇里的 **11 篇**（见文首；2026-12-07 重核过），
> **另外 6 篇逐字节未变**，它们的数肯定成立。
> ⇒ 跑 `python scripts/check-blog-baseline.py` 能随时看出现在漂移的是哪几篇。
>
> ★ **注意别用旧数** ★「未修 145 / 过期 0」是 **R419d 之前**的历史形态；下面是**当前状态**。

**★ 当前状态（2026-12-07，R420h 订正之后 + 第十次重读）：已修 30 / 部分修 8 / 未修 117 / 过期 0**（30 + 8 + 117 = 155 ✓）

> ★ **这一套与上面那个基线读数不是同一套条目**：基线读数（17 / 6 / 130）是在博客 `603bb77f` 的
> **153 条**那一套上读出来的；现在这一套是 **155 条** —— 博客的 agent-memory 表自己长了 2 行
> （旧第 1 行拆成两行 + 新增一行）⇒ **两个数不能相减读进度**。★ **关掉的那些仍然成立**
> （下面逐条列的就是它们）；★ **这一轮还有两条是「改判」而不是「关掉」** ——
> **已修 30 一个数没动**（一增一减抵消），动的是「哪一条算哪一档」。

> 相对基线（17 / 6 / 130）多出来的，都是这几轮关掉的：
> **agent-evaluation**（R419u 关判定/判官/成本上限/权限策略/按任务结果表/pass@k，
> R419w 关分类目录与桌面面板，R419x 关 trace 与安全检查，R419y 关掉「区间与 MDE 没人印」那条尾巴，
> **R419z 关掉「DRBench 的 Java 入口写全 0 分」**，
> **R420a 关掉「`Cli` 的两个发现接口是空桩，且它没有可执行入口」**）
> ⇒ 该篇从 **0 已修** 变成 **14 已修 + 1 部分修 + 1 未修**（共 16 条，博客把第 6 条拆成了两条）；
> **checkpoint-in-ai-agents A9**（R419r 链接安全的恢复）⇒ **已修 +1**。
> **memory-compression 4.11 第 1 条**（R419q 的压缩保真探针 —— 「压得对不对」的量具）⇒ **已修 +1**。
> **agent-permission 由 7 条改 6 条** ⇒ **未修 −1**（**当初就数错了**，不是漂移）。
> ⇒ ★ **这一格不能相减**：基线读数与当前状态**不是同一套条目**（153 条 vs 155 条）⇒
> **相对基线关掉的那些条目仍然成立**（上面逐条列的就是它们），但**「净变化」这一行不再有意义** ——
> 未修从 130 到 118 这个差里，**混着「真关掉的」与「条目集变了的」两件事**。
> ★ **要读进度，看 §六 的分篇明细** —— 那是唯一按条目逐条对过的账。
> ★ 计数口径不变：**B7 / B4 / B5 / B11 / B6 / A9 / B8 / B9 等属论文清单或 backlog 项，不计入 155**；
> R419u–R419y 里凡来自论文清单的（如 R419q 的保真探针）也不计入。
> ⇒ **分篇明细以 §六 为准**，总数是各篇相加；两者对不上就是明细过期了。

> 2026-12-05 更新（R419d–R419m 十个修复波次）：新增已修 12 条
> —— memory-compression 4.11「压缩前的快照写了但没接线」（快照存储接线）、
> hook-in-ai-agents A5（`settings.json` 的 hooks 规则接到引擎）、
> tdd-for-ai-agents A6（hook 加超时与 fail-closed 开关）、
> git-worktree-for-ai-agents A7（工作树真的绑到会话上）、
> hook-in-ai-agents A8（hook 文档按真实实现重写）、
> hook-in-ai-agents A10（5 个声明了但没人派发的 hook kind 真的派发了）、
> task-decomposition 4.10 #6「『拆分错了就重拆』没有自动机制」（有界目标栈 + 类型化失败归因）、
> task-decomposition 4.10 #3「依赖关系没有表达」（todo 列表读成图，就绪集算得出来）；
> git-ai-authorship A3「`compact/run` 是固定桩」与 memory-compression 4.11 第 15 条
> 「压缩控制面有一半是空转的」（同一处改动：`compact/run` 真的跑一次压缩，
> 回复带真实数字，熔断器有了生产调用方）；
> memory-compression 4.11 第 3 条 / A4「触发带仍然是三条」（三条并成一条）；
> memory-compression 4.11 第 4 条「没有一条测试断言『预检门的判据 == 压缩器的判据』」
> （现在有断言了）；
> 新增部分修 3 条 —— agent-memory「召回是纯词法」（见 §7.2 第 5 条）、
> task-decomposition 4.10 #9「子任务失败的影响面没定义」、
> task-decomposition 4.10 #12「没有针对拆分的质量基准」。
> 另：§2.1 的「描述已过期」列原为 1，是 §5 那条翻转前的旧数，已按 §5 的结论归零。
>
> ★ R419n / R419o（B7 / B4 / B5）**不在这 155 条里** ★ 它们来自论文清单
> （arXiv:2511.09030 MAKER、arXiv:2305.10250 memory bank、arXiv:2604.21725 AEL），
> 博客没写过这几条缺口 ⇒ 记在 §7.2 第 25–27 条，不计入总数。

---

## 三、已修的 17 条

> ★ **本表是**基线那一套**（博客 `603bb77f` 当时的 17 条）** —— 当前的已修数是 **30**
> （§2.1 与 §十）；**这之后关掉的那些在 §2.4 逐条列着**。★ **本轮的两处改判见 §7.2 第 46 条**
> （一条由未修改已修、一条由已修改部分修 ⇒ **已修总数不变**）。

| # | 文章 | 博客原话 | 现在的样子 |
|---|---|---|---|
| 1 | agent-permission 4.9 一 | 「客户端点『始终允许』后权限矩阵被悄悄丢掉」 | `ProjectPermissionPolicy.withRules` / `MatrixPermissionPolicy.withRules` 提供 copy 语义（矩阵 / projectRoot / waterline / 跳过确认注册表全带过去）；`AetherCodeMethods.permissionPolicyOverride` 改走 `withRules()`，反射 hack 已删；`AetherCodeEngine.swapPolicy` 补 `installPolicyListeners` |
| 2 | agent-memory 4.12 A4 | 「软删没实现」 | `FileBackedMemory.tombstone` / `trashed` / `restore` / `readTrash` / `writeTrash` 落到 `.trash/`；`ForgettingPolicy.runDecayPass` 改调软删；`tombstoneDays` 现在真被读取（`ForgettingPolicy.daysSinceUpdate`） |
| 3 | agent-observability-cost 4.10 B8 | 「最初那版论文笔记不可信」 | `reference/papers/multi-agent-architecture/2512.08296-scaling-agent-systems_摘要.md` 已按 PDF 重写（提交 `127e511`），博客引用的数字都能逐条对上 |
| 4 | task-decomposition 4.10 #11 | 「递归深度上限根本没生效」（★ **这条已修，但那个槽位后来换成了另一条** ⇒ 见第 45 条） | 全链已通：`StreamingToolExecutor.SUBAGENT_DEPTH_EXTRAS_KEY` → `buildExtras` → `Tool.CallContext` → `AgentTool.currentDepth` → `MAX_DEPTH` 闸门。写入侧：`AetherCodeEngine.query(…, subagentDepth)` → `RunContext` → `QueryEngine` 取 `ctx.subagentDepth()` → `streamingExecutor.run(batch, appState, …, turnSubagentDepth)` |
| 5 | task-decomposition 4.6 | 「`callMultiStep` 的 javadoc 声称会 bump 深度 extra，实际没人写」 | 同上一条的同一个改动。**严格说这不是「缺陷被修」，是「描述债被追平」** —— javadoc 早就是对的，是代码后来才跟上；博客把它归进「描述债」清单是对的，那条清单现在只剩三笔了（`SubagentPool` / `SubagentOrchestrator` 的「always on」、`GlobalPlan` 的「produces plan graphs」、`AgentTool` 描述里的「Prior round:」） |
| 6 | memory-compression 4.11 | 「压缩前的快照写了但没接线」 | `SnapshotStore` 的类 javadoc 宣称「由 `AetherCodeEngine` 启动时装上，默认路径 `<workspace>/.aethercode/snapshots`」—— **两半都假**：生产路径零构造点，`compact/listSnapshots` 永远空、`compact/getSnapshot` 永远「store 没接线」。现在 `DaemonRunner` 两条路径（stdio / HTTP+WS）都装上它，快照目录是 **daemon 级事实**（sessions 目录的兄弟），并与 `SessionManager` **共享同一个实例**（该 store 的索引在内存里，两个实例指向同一目录会互相看不见） |
| 7 | hook-in-ai-agents A5 | 「`SettingsHooks` 零生产构造点」 | `SettingsHooks` 实现了文档化的 `{"hooks":{"PreToolUse":[...]}}` 格式，但**零生产构造点** ⇒ 用户声明的 hook 得到沉默。现在 `Main.buildEngineForSession(SessionSpec)` 新建 `HookRegistry` + `SettingsHooks.loadFrom(settingsFile, hooks)` 并接进引擎（用户规则先于内置守卫） |
| 8 | tdd-for-ai-agents A6 | 「hook 无超时 + fail-open」 | `HookRegistry.runAll` 用 `h.run(ctx).join()` —— 无截止时间、无失败策略：永不返回的 hook 挂死整个 turn；抛异常的 hook 被 `StreamingToolExecutor` catch 后**调用照常继续**。现在 `HookRegistry` 有 `DEFAULT_TIMEOUT_MS = 5000` 与 `timeoutMs(long)` / `failClosed(boolean)`（**默认 fail-closed**），超时与异常统一走 `onHookFailure`（PRE ⇒ `Block`，POST ⇒ 跳过，因为没有动作可拒）；`Hooks.asPreBridge` 补上最后一条 fail-open 缝隙 |
| 9 | git-worktree-for-ai-agents A7 | 「`createEngine` 传了 worktree 但引擎不生效」 | 两处断点：① 桌面端发的是**工作树名字**（`listWorktrees` 返回的那个），名字进到 `SessionSpec` 后被 `Main.buildEngineForSession` 里一个**空分支**丢掉（注释写着「the git-worktree integration is out of scope for R361」）—— 会话实际跑在守护进程的 cwd 里；② 名字根本不是路径。现在名字在**协议层**解析成真实目录（`AetherCodeMethods.resolveWorktreeCwd`：已登记的 → git 已有的 → 都没有就建桩目录），再作为 cwd 交给引擎；`Main.buildEngineForSession` 也不再丢工作树路径（路径不存在时**说破**，不静默换地方） |
| 10 | hook-in-ai-agents A8 | 「文档列了 7 个不存在的内置 hook」 | `doc/tech-docs/hook-system.md` 的「注册的 7 个内置 hook」一节列的 `PathSanitizerHook` / `BashSafetyHook` / `PermissionCheckHook` / `AuditLoggingHook` / `TelemetryHook` / `RedactionHook` / `TruncationHook` **在 `src/main` 里一个都不存在**（连文档 §9 点名的四个测试类也不存在）—— 那不是「过时」，是凭空写的。文档已重写：先说清仓库里其实有**两套** hook 机制（遗留的 `core/tool/ToolHook` 与在跑的 `hooks/Hook`），再列真正存在的内置（`WriteExistingFileGuardHook` / `PhaseBudgetHook` / `EditErrorRecoveryHook`）与真实派发点，并删掉虚构的 `RedactionHook` / `TruncationHook` 的历史引用。**R419v 之后**：「两套」又变成「**一套**」—— 遗留那套三个类已删，文档第 0/6 节改成「只有一套机制」并记下随之失去的「按工具名设超时」能力 |
| 11 | hook-in-ai-agents A10 | 「hook 触发点只有 2 种（7 种声明）」 | `Hook.Kind` 声明 7 个，引擎**实际只派发 2 个**；而且 `Hook.Kind` 自己的 javadoc 写着 `SESSION_IDLE`「fired by AetherCodeEngine after every RunEnd」、`PRE_MODEL_QUERY`「fired by the engine just before the chat client is invoked」—— **两半都假**。现在 5 个都真的派发：模型侧两个落在 **`HookedChatClient` 包装器**上（「模型被调用之前」「响应被消费之后」正好是 chat client 的两条边），引擎侧三个（`USER_PROMPT_SUBMIT` / `STOP` / `SESSION_IDLE`）落在引擎生命周期上。拒绝语义也补齐了：`Block` ⇒ 模型**不被调用**，停止原因 `hook_blocked` 带上 hook 自己的理由（没有理由的拒绝无法行动） |
| 12 | task-decomposition 4.10 #6（正文出处 4.7） | 「『拆分错了就重拆』没有自动机制」—— 只有 `TodoRunController` 那条合成消息间接给了模型一个机会 | 恢复从**自由文本**换成**显式控制状态**。新增 `GoalStack`：**有界**目标栈（终端目标 → 活跃子目标 → …，上界 `DEFAULT_MAX_DEPTH = 4`，越界直接拒绝 —— 无界的栈正是失控的分解藏起来的形状）；两个**确定性**检查 —— *alignment*（活跃目标与它服务的目标是否共享**实义词**：英文虚词必须滤掉，否则任意两个英文目标都共享 "the"，闸门永远不可能失败；中文按 bigram 切、不滤，因为 bigram 本身承载语义）与 *readiness*（前驱子任务是否已完成）；失败**归因到类型**（`MISSING_PRECONDITION` / `WRONG_SUBGOAL` / `WRONG_DECOMPOSITION`，外加「只是慢」的 `NONE`）；四个**具名操作**（`PUSH` / `POP` / `RETRY` / `BACKTRACK_TO_PARENT`）与四个类型**一一对应** —— 早先把「缺前置」和「分解太粗」都映射到 `PUSH`，那会让 `POP` 永远不会被叫到（一份被文档化、引擎却永远执行不到的操作就是死代码）。`TodoRunController.check` 每次越过软阈值就跑这两个检查，诊断带进 `AskLlm` / `AwaitUser` 判定与 side note；提示词**先说诊断、再问怎么办**，并把诊断**桥接到模型真正能选的 A/B/C/D 菜单**（引擎的 `PUSH`/`POP` 不是菜单里的选项，不桥接就等于把「让模型猜」换了个说法）；引擎自己执行操作，**执行不了**（栈到界 / 没有父目标）时如实写进摘要，不吞掉。**还差**：对齐检查是**词法**的（共享实义词），不是语义判断；真正把计划改小的那一步仍由模型写 `todo_write` 完成 —— 这是「拆归模型、控归引擎」的既定分工，不是剩下的缺口 `GoalStack` / `GoalStack.diagnose` / `TodoRunController.diagnose` / `TodoRunController.applyOperation` / `TodoRunController.recommend` / `TodoRunController.buildAskLlmPrompt`|
| 13 | task-decomposition 4.10 #3 | 「依赖关系没有表达。模型能说『A 和 B 无关』，但引擎不知道『B 要等 A』。`DagPlan` 那套能力在 SDK 里，不在主引擎。」 | **todo 列表现在被读成图。** ① **schema**：`TodoWriteTool` 的子任务多两个字段 —— `depends_on`（依赖哪些 id）与 `acceptance`（验收条件），顶层 todo 也能带 `acceptance`；② **图**：新增 `TodoGraph`（core）—— 节点 = 子任务（用模型自己的 id）或没有子任务的顶层 todo（引擎合成 id），每个节点带论文要的三样东西：**目标**（content）、**验收条件**（acceptance）、**执行状态**（status）；③ **规则校验**（全程不做模型推理）：`unknown_dependency` / `self_dependency` / `cycle` / `not_ready`（依赖没满足就开跑）/ `unjustified_expansion`（图扩张必须**传递地**锚定在已执行的工作上 —— 论文的硬约束「『任务很宽』不构成分解理由」）—— 不合格的计划**被拒收**，理由直接回给模型；④ **就绪集**：依赖全部**满足**的节点才算就绪，**失败**的依赖会**阻塞**它的下游、而失败的那一步自己**可以重试**；⑤ **`DagPlan` 不再是死岛**：算法（Kahn 拓扑序 + 就绪集）**搬进引擎**（`TodoGraph.topoOrder` / `TodoGraph.readyStepsOf`），SDK 的 `DagPlan` 委托它 ⇒ 全仓只有一份实现；`DagPlan.fromTodoList` 让引擎用**活着的 todo 列表**建计划，`AetherCodeEngine` 每轮算出就绪集写进系统提示词（「[Plan] 这些子任务现在可以开始」+ 每个子任务的验收条件）⇒ **`DagPlan.readySteps` 有了生产调用方**；⑥ R419k 那个控制器的就绪检查改读**声明的依赖**（没声明才回退到列表顺序的旧启发式）⇒ 「B 要等 A」从散文变成规则 `TodoGraph` / `TodoGraph.validate` / `TodoGraph.unjustifiedExpansion` / `TodoWriteTool.call` / `DagPlan.fromTodoList` / `AetherCodeEngine.buildPlanSection` / `QueryEngine.setPlanSection`|
| 14 | git-ai-authorship A3 | 「`compact/run` 是固定桩」—— `CompactMethods.run` 返回固定的 `{ok:true, layer:0, beforeTokens:0, afterTokens:0}`，**从不调用 `Compactor.compact`**；`reportCompactFailure` 没有生产调用方，所以 `autoCompactDisabled` 从不置位、`compact/reset` 无事可做 | **`compact/run` 现在真的跑一次压缩，并把真实数字带回来。** ① 新增 `CompactOutcome`（core）：压缩前后各多少条消息、各多少 token、**以及没发生时的原因**（`below_trigger_band` / `compactor_declined` / `no_compactor`）—— 修前引擎的方法返回 `void`、RPC 层报固定数字，于是「低于阈值」与「摘要器抛异常」在 wire 上长得一模一样；② `QueryEngine.compactNow(boolean force)` 返回这个 outcome，`force` 跳过触发带（「现在压缩」按钮真的压）；③ `CompactMethods` 装一个 `CompactRunner`（daemon 接到引擎上），`run` 调它 ⇒ 回复带真实的 `beforeTokens` / `afterTokens` / `beforeMessages` / `afterMessages` / `reason` / `strategy`，`layer` 由策略映射（summary8=1 / summary7=2 / sliding=3），不再是写死的 `0`；④ **失败进熔断器**：runner 抛异常 ⇒ 计数 +1，连续 3 次 ⇒ `autoCompactDisabled` 置位 ⇒ `compact/reset` 真的能撤销（并且**连失败计数一起清**，否则下一次失败立刻又跳闸）—— `reportCompactFailure` 至此才有生产调用方；⑤ 旧的那个手动口（`AetherCodeMethods.compactTranscript`）也改走同一条路 ⇒ 两个手动触发口不再讲两个版本的故事 `CompactOutcome` / `QueryEngine.compactNow` / `AetherCodeEngine.compactNow` / `CompactMethods.CompactRunner` / `CompactMethods.run` / `AetherCodeMethods.compactTranscript` / `DaemonRunner` 的两条 compact 装配路径|
| 15 | memory-compression 4.11 第 15 条 | 「压缩控制面有一半是空转的」—— `compact/run` 只回一个空回复，**并不真的触发压缩**；`compact/reset` 清的熔断标志在生产里**永远不会被置位**（唯一置位它的 `reportCompactFailure` 没有生产调用方）。四个 RPC 里只有 `compact/history` 真的在给数据 | **与上一条是同一处改动**（同一个缺陷在两篇文章里各写了一条，所以两边都算一条已修）。这轮之后：① `compact/run` 真的触发压缩、回复带真实数字；② `compact/reset` 清的标志**真的会置位**；③ `compact/history` 里不再只有「请求」，手动压缩会记 `kind=compacted` + 真实的前后 token 数。**还差一半**：`compact/history` 里仍**没有自动预检压缩**的记录 —— 每轮 query 之前那次压缩发生在引擎里，没有回调到 RPC 层 `CompactMethods.run` / `CompactMethods.reportCompactFailure` / `CompactMethods.reset`|
| 16 | memory-compression A4（正文出处 4.11 第 3 条） | 「压缩触发带仍是三条」—— 预检闸门按 `0.4 × ctxWindow`（200K ⇒ 80K），压缩链按 `ctxWindow - buffer`（引擎传 `buffer = max(32K, min(64K, ctx/8))` ⇒ 168K），`CompactConfig.forContextWindow` 又算第三条（`ctx - buffer` ⇒ 184K）；而 `runPreFlightCompact` 里那句「Both backends fire at the same point now」点名的 `AutoCompact` **没有生产构造点** | **触发带收成一条，且只有一个归属。** ① 真相先摊开：**闸门与压缩链是 AND**，所以**生效的阈值是两条里较大的那条 = 168K** —— 声明的 80K 从来没有生效过（这正是 `l5Compacts` 长期为 0 的原因）；② 归属定在 `CompactConfig.triggerFor(ctx)`（默认 = 窗口的 40%，`DEFAULT_TRIGGER_FRACTION`），`forContextWindow` 由它派生 ⇒ 层级默认与独立规则**不可能再漂**（`CompactConfigR419mTest` 逐个 ctx 断言两者相等）；③ 引擎的闸门改读 `cfg.compactAt()` —— **配置声明什么就是什么**（provider 仍可声明自己的绝对值），环境变量 `AETHERCODE_COMPACT_THRESHOLD` / `AETHERCODE_R720_COMPACT_FRACTION` 仍可按比例覆盖；`AETHERCODE_R720_USE_ABSOLUTE_GATE=1` 现在与默认等价（保留接受）；④ 压缩链不再保留自己的阈值：`Compactor.useTriggerTokens(int)` 新增默认方法，引擎在每次判定前把**同一个数**递给链（`SlidingWindowCompactor` 接住），链里那道 `ctx - buffer` 的自留地没有了；⑤ 内层摘要器的阈值降级为**「一次总结多少」的地板**，不再是第二条上下文带 —— 链在闸门放行后若被内层拒绝，会退回 `Compactor.summarizeNow`（无条件总结）⇒ 带子链补上了 `summarizeNow`（**8 段版此前没有实现它 ⇒ 默认路径上「从这里总结」一直是被闸门挡住的假功能**，`StructuredCompactor` v7 早就实现了） `CompactConfig.triggerFor` / `CompactConfig.forContextWindow` / `QueryEngine.resolveTriggerBand` / `QueryEngine.compactNow` / `Compactor.useTriggerTokens` / `Compactor.summarizeNow` / `SlidingWindowCompactor.useTriggerTokens` / `SlidingWindowCompactor.summarizeNow` / `StructuredCompactor8.summarizeNow` / `AetherCodeEngine` 的压缩链装配|
| 17 | memory-compression 4.11 第 4 条 | 「没有一条测试断言『预检门的判据 == 压缩器的判据』。上面这条洞能活下来，就是因为它没有证人。」 | **现在有证人了，而且不止一条。** `CompactConfigR419mTest`（6 例）逐个 ctx 断言**层级默认与 `triggerFor` 相等**（默认只有一个归属，漂不出来）—— 这条直接对应博客的「两个模块回答同一个问题时，先确认它们答的是同一个」；`QueryEnginePreFlightCompactR419mTest`（7 例）断言**引擎把自己用的那个数递给压缩链**（链被递到的是同一个数，不是自己算的），断言低于阈值时压缩器**根本没被问**、超阈值时 outcome 带**真实**的前后条数与 token 数、强制压缩真的压、内层拒绝时引擎退到无条件总结；`SlidingWindowCompactorR419mTest`（5 例）断言链的闸门**能被引擎换掉**、且非正数换不掉（不能把链 disarm 掉）。另把 `QueryEnginePreFlightCompactR720Test` 的桩从「恒返回 `true`」换成有断言的夹具，并补了一条「provider 声明了自己的 `compactAt` 就以它为准」 `CompactConfigR419mTest` / `QueryEnginePreFlightCompactR419mTest` / `SlidingWindowCompactorR419mTest` / `QueryEnginePreFlightCompactR720Test`|

## 四、部分修的 6 条

> ★ **本表是基线那一套的 6 条** —— 当前的**部分修是 8 条**：多了 `agent-evaluation` 的
> 「CI 不真跑评测套件 + merge gate 未接」，以及 **`memory-compression` 第 15 条**
> （本轮由已修改判，见 §7.2 第 46 条）。未列入本表的条目在 §六 的分篇小结里。

| # | 文章 | 博客原话 | 修了什么 / 还差什么 |
|---|---|---|---|
| 1 | agent-memory 4.12 A1 | 「遗忘机制只有公式没有执行路径」 | 分数下界 0.1 的死结解开（未知项从「中等重要度」改成 0.0）、频率信号从「条目年龄」改成真实 `accessCount`；**R419b 给这个信号接上了写入点**（按条读才算一次访问，全量读刻意不记），**R419c 又把「被打分的那批」接进了 prompt**（此前它与「模型看得见的那批」从不重叠，见第七节第 13 条）；**还差**：`force=true` 无生产调用、`ForgettingPolicy.prune` 只有测试在用 |
| 2 | agent-memory 4.12 A2 | 「记忆生命周期只装在一条路径的一个引擎上」 | `DaemonRunner.wireMemoryLifecycle` 抽出，stdio 与 HTTP+WS 两条守护进程路径都调用；**还差**：`--print` / `--stream-json` 与 `createEngine` 现造的引擎仍不装 |
| 3 | memory-compression 4.11 #6 | 「**（部分修好）**摘要的退化：守卫加在内容上了，测量还没有」（★ **文章这一轮把这一格的标题写成了显式声明**；原先的标题是「摘要的退化仍然没有守卫」） | `StructuredCompactor8.summarise` 的 8 段模板加了 `Guardrails` / `Runtime Values` 具名子槽；**还差**：全仓没有任何代码读 `kind=structured-summary-8`，退化仍无测量 |
| 4 | agent-memory 4.12 | 「召回是纯词法」 | **R419i（B3）**：两路召回合并成**一份排序**。此前 topic 文件按「文件名 + manifest + 工具名 + 线性 mtime 衰减」排，结构化条目按遗忘策略的复合分排 —— **两路都缺一个因子**（文件没有存下来的重要度，条目与查询毫无相关性），而且**模型看到的是两个按两套规则排的列表**。现在 `MemoryRanker` 对**同一个池子**做统一排序：相关性 / 新鲜度（按**最后访问**）/ 重要度（条目读 `utility=` 标签、topic 文件读文件头的 `importance:` 行），三个因子各自 min-max 归一化；`AetherCodeEngine.buildUnifiedMemorySection` 渲染成**一个段**。顺带修了两处真缺陷：中文提问过去切不出任何 token ⇒ **相关性对中文恒为 0**；以及 min-max 会把毫秒级的时间差放大成 0/1（现已加「近乎恒定即不放大」的闸）。**还差**：仍是词法匹配，没有嵌入/向量检索 |
| 5 | task-decomposition 4.10 #9 | 「子任务失败的影响面没定义。一个子任务失败，同级的子任务该不该继续？依赖它的该不该取消？引擎不知道，因为没有依赖图。」 | **R419l（B2）**：影响面**现在算得出来** —— 依赖图存在了（`TodoGraph`），「谁被阻塞」有确定答案：**依赖那个失败节点的下游被阻塞**（不就绪，因为依赖看的是「成功」而不是「跑过」），**同级的照常**（没有依赖边）；而失败的那一步自己**仍可就绪**（可以重试）。**还差**：引擎**不自动取消**被阻塞的子任务、也**不自动重排** —— 它把「谁被阻塞」告诉模型，取消还是改计划由模型决定 `TodoGraph.satisfiedIds` / `TodoGraph.readySteps` / `TodoGraph.unmetDependencies`|
| 6 | task-decomposition 4.10 #12 | 「没有针对拆分的质量基准。仓里有评测器（`WorkflowEval` 给工作流结构打分、`RedFlagDetector` 查异常行为）—— 但没有一个是评『模型这次拆得糟不糟』的。」 | **R419l（B2）**：判据**前置到分解那一刻** —— 每个子任务可以写下自己的**验收条件**（`acceptance`），而写下来的条件**随该子任务一起进系统提示词**（模型开工前就知道「做到什么算完」）；分解还必须**引用一条已执行过的步骤**，否则运行时拒绝（论文的硬约束「『任务很宽』不构成分解理由」）⇒ 「拆得对不对」第一次有了**引擎能查**的一部分。**还差**：**语义验收器没有做** —— 验收条件现在被写下来、被送进提示词，但**没有任何东西逐条判定它是否达成**（论文的「独立上下文的语义验收器逐条检查、必须引用支撑证据、不通过就退回让节点继续修」） `TodoWriteTool` 的 `acceptance` 字段 / `TodoGraph.unjustifiedExpansion` / `AetherCodeEngine.buildPlanSection`|

## 五、判定翻转的一条（博客已自行改正措辞）

| 文章 | 博客原话（核查时的版本） | 实际 |
|---|---|---|
| agent-interop-protocols 4.8 #9 | 「MCP 差分重载对配置变更不敏感（改 env 会被判成没变）」 | **方向相反**。`McpManager.configEquals` 拿 `attachConfig(...)`（即首个工具的 description，来自 `stdio/StdioMcpClient.listTools` 的 `"[mcp] "+desc`）去和**新配置的 JSON** 比 —— 两端语义不同，恒不相等 ⇒ `configEquals` 恒 `false` ⇒「unchanged」分支永不进入，**每次 reload 都会把所有 MCP 服务器关掉重起**，`ReloadResult.unchanged` 恒为 0 |

**为什么它从「描述已过期」翻成「未修」**（2026-12-05 复核）：博客在 `49248513` 之后
已经自己把这一条改正了 —— 现文是「**MCP 的差分重载实际上没有差分**」，并写明
「每次 reload 都会把所有 MCP 服务器关掉重起，代价是丢掉这些服务器的全部运行时状态」。

⇒ **文章现在说的就是一个真实的 AetherCode 缺口**，不再是「文章写错了」；而这个缺口
本身从未被修 —— `configEquals` 至今仍拿描述去和 JSON 比。

⇒ 原来判「描述已过期」的理由站不住：**当时那版措辞的方向是错的，但它指的那个位置
确实有缺陷**，缺陷的方向恰好与措辞相反。所以正确的归类一直是「未修 + 描述需改正」，
不是「文章写错了、不是缺口」。文章把措辞改正之后，这条就成了一条干净的「未修」。
⇒ 总数因此从「未修 144 / 描述已过期 1」变成「未修 145 / 描述已过期 0」，153 条不变。

---

## 六、分篇小结（只说「现在怎么样」，不重复「当时怎么样」）

### agent-evaluation（16 条里关了 14 条，部分修 1 条，剩 1 条）
> ★ **2026-12-07 R420h 订正**：这一行原来写着「关了 13 条，部分修 2 条」—— **那是 R420e 之前的数**
> （R420e 把「拆分那三个计数器」那条从「部分修」变成「已修」）。**正文早就改了，表头没改**
> —— 这正是本文档自己写着的那句「**§2.1 与 §六 逐篇一致，两处对不上就是其中一处过期了**」。


**已修（R419f + R419u）**：**判定动作在仓内了** —— `DeterministicEvaluator` 有生产调用方（`AgentRunner.judge`），确定性检查真的跑起来，「没检查」不再算通过（R419f）；**判官协议也进仓**（`eval/judge` 两条传输 + `ChatClientJudge` 桥接生产的流式协议），`llm-judge` 的请求不再回「无判定」；评测**跑在自己的引擎上** ⇒ **成本不再是恒 0**（此前记账根本没被触发）、**上限在过程中真的会停**、**权限策略接上了**、检查改成**三态**（没信号 ≠ 通过）、报告带**按任务的结果表**与**实测** pass@k / pass^k、评测侧有了自己的计数器、`TraceRecorder` 改听执行器真正读的那套钩子（R419u）。

**已修（R419w）**：**分类目录只剩一份**（`core.eval.EvalCategories`；原先写在聚合器、协议层、桌面面板三处且数值各异，桌面那份总和只有 0.96）、**闸门判定只有 daemon 一份**（闸门的输入 `accuracyScore` / `safetyScore` 一并上线）、**桌面面板从死变活**（原本全仓没人 import，且读某个开发机上的硬编码路径）、**CI 有了分数回归门禁**（记录基线重放，只钉算术）。

**已修（R419x）**：**评测拿到的是受限沙箱工具池而不是空工具池**（`core.eval.EvalSandbox`：白名单 `file_read` / `file_write` / `file_edit` / `glob` / `grep`，**没有 shell**；相对路径被**改写**进每次运行的新目录；**不吃** `AETHERCODE_ALLOW_ANY_PATH` 逃生口；边界住在 core 不在调用方）⇒ trace 不再恒空，`files_were_moved` 从「无条件无信号」变成可满足 / 可违反。

**已修（R419y）**：**报告带上不确定度** —— Wilson 区间与 MDE 的公式**早就在仓里**（`aethercode-evals` 的 `harbor.Stats`），**却零调用方**；现在公式搬进 core（`core.eval.EvalStatistics`，evals 那份副本已删），**每个类别带 Wilson 区间**、**报告带 MDE**（按任务数算）；新增 `core.eval.EvalComparison` 与 RPC `eval/compare`（stdio + HTTP）：两份报告的差**小于 MDE 一律标「读不出」**，只有一份报告时明说「没有第二份可比」。⇒ 顺带补上**第三维**（run 维）：报告原来只有类别维与任务维，**重复维在聚合时丢了**，现在 `byRun` 一行一次重复。

**已修（R419z）**：**「没量到」不再长得像「量到 0」** —— 三处同一形状的缺陷：① **评测侧那三个分解计数器不再被发布成 0**。沙箱只有 5 个文件工具（没有计划工具、没有派活工具），所以 `subTasksStarted` / `subTasksEnded` / `subAgentsSpawned` 在每次评测里必然是 0 —— 而 0 读起来是「量到了 0」（这个 agent 从不委派），真相是「这轮没法委派」⇒ 新增 `core.eval.EvalMetricApplicability`（能力 ⇒ 计数器的表）：**量不到的计数器直接不发**（缺失比 0 更像「没量到」），**发不出去的那些连名字带原因一起发**（`metrics_not_applicable` / `metrics_not_applicable_reason`），报告级再汇总一次（`notApplicableMetrics`），**桌面面板把它印在报告抬头**（博客 §4.10 建议 1「把『评测只够得着这五个文件工具』印在报告抬头」—— 现在印的是具体哪几个计数器没量到 + 为什么）。② **沙箱边界从「钉一个文件」升级成「包级反向不变量」**：R419x 只钉了 `EvalSandbox.java` 不碰用户的 `AETHERCODE_ALLOW_ANY_PATH` 逃生口 ⇒ 现在评测包内**任何**文件都不得碰逃生口、不得依赖 tools 模块（边界住在 core）；白名单**恰好** 5 个文件工具；调用方**只能减不能增**（`EvalSandbox.at` 原先能传任意白名单 —— 一个能放宽沙箱的洞，现已改成与默认集求交）。③ **DRBench 的 Java 入口不再给没评分的运行发 0 分**：原先 `DrbenchJudge.main` 调 `compute(null)` ⇒ 一张全 0 的表 ⇒ 写进 `reward.json` ⇒ Harbor 读到的就是「这个 run 得了 0 分」，与「这个 run 没被评分」无法区分 ⇒ 现在**没评分就不写 `reward.json`**（只写 `scored: false` 的 breakdown 并以非零码退出），有了上游分数才算分（缺哪一项会被点名），`compute(null)` 直接抛 `NotScoredException`。★ **这一轮修的是一条边界，不是接管了打分** —— Java 侧仍然**不会打分**：真正的打分仍在验证环境的 Python 入口里。★ 顺带补上 R419y 的两处漏网：`accuracyTaskCount` / `accuracyMinDetectableEffect` **算出来了却没上线路**（协议层没 put）。★ **顺带查出第四处（回源核出来的，不是博客写的）**：`aethercode-evals` 的 surefire 排除规则 `**/Drbench*Test.java` **在仓里匹配不到任何文件**（它写给已经不在的 adapter 测试）⇒ 它**默默吃掉了本轮新写的测试类** —— 那条测试编译通过、class 在、定向跑有报告，**但整轮 reactor 里它根本没跑**，所以 evals 的例数与上一轮一模一样。⇒ 规则收窄到具体文件名，并加门禁 `SurefireExcludeScopeR419zTest`（匹配排除模式却不在「故意排除清单」上的测试文件 ⇒ 变红）。★ 这条的形状值得单独记：**「例数没变」既可能是「没加新东西」，也可能是「新东西没跑」** —— 两者在报告上一模一样。★ 顺带修掉一条**上一轮就存在的偶发红**：`MemoryCapabilityTest.forgettingScoreWeightsSumToOne` 把墙上时钟读了三次再断言分数恰好是 `1.0`（容差 `1e-9`，而 recency 的时间常数是 30 天 ⇒ 那个容差等价于「两次读时钟之间不许超过 2.6 ms」）⇒ 改成只读一次时钟。

**已修（R420a）**：**`Cli` 的两个发现接口不再是空桩，而且它有了真能跑的入口** —— 四件事叠在一起：① `Cli.listKnownModels()` / `listKnownEvals()` 都 `return List.of()`，并把「回上游 monorepo 的事实源」写进 javadoc（**空列表与「压根没看」长得一模一样**）；② `list categories` 经 `Radar.allCategories()` 读 `/io/deepagents/evals/categories.json`，而**那个文件只在 `src/test/resources` 里** ⇒ 生产 jar 里 `Radar` 的静态初始化就抛；③ `Radar` 自带**第二份分类目录**（上游 Python 套件的 8 个轴），而 daemon 的目录在 `core.eval.EvalCategories` —— **R419w 收拢过三份，漏掉了跨模块的这一份**；④ 模块**不产出可执行 jar**，所有命令都去调 `uv run python scripts/*.py` —— **仓里既没有 `tests/evals` 也没有 `pyproject.toml`**。⇒ 修法：`list models` 读 `core.providers.ProviderRegistry`（**daemon 自己 advertise 的那一份**）、`list categories` 读 `core.eval.EvalCategories`（唯一目录）、`list evals` 读**随包发布的清单** `evals/catalog.json`（新增 `org.aethercode.evals.evals.EvalCatalog`：18 条评测，每条点名**真的存在**的 runner 类与它覆盖的能力类别）；`Radar` 的轴改读 `EvalCategories`（**没有文件可丢、没有静态初始化可抛**），并把「没测到的类别」从 `0.0` 改成 `null`（**0 与『没量到』不能长得一样**，R419z 的同一条纪律）；模块产**可执行 jar**（shade + `Main-Class`），`catalog` / `model-groups` / `radar` 改成 **Java 原生**（文档由唯一目录渲染，`--check` 做漂移检测）；确实需要上游 Python 套件的 `run` / `trials` / `aggregate` **先去找它**（`--harness-root` / `AETHERCODE_EVALS_HARNESS` / 逐级向上找），**找不到就明说并用专门的退出码 `EXIT_HARNESS_ABSENT = 4`** —— 不是「评测失败」（1），更不是「成功」（0）。★ 顺带删掉一个**永远不会匹配任何东西的过滤器**（`list models --group` 过滤的是上游套件的 model group，本仓没有这个概念 ⇒ 改成 `--variant`，即质量档位）；顺带修掉一个**「有 main 就能 java -jar」的错误假设**（`Cli.main` 返回 `int`，而 JVM 启动器只认 `public static void main` ⇒ 新增 `CliLauncher` 转发并 `System.exit`）；顺带修掉**表格按 `String.length()` 补空格**（中文占两列而 `length()` 只算一个 ⇒ 列在读者真正要扫的那一列参差）。

**仍开着（1 条）**：tau3 子集的分层是写死的历史数据，需要人工重跑重写才能反映当前参考模型的能力。
**部分修（1 条）**：CI 仍**不真跑一遍评测套件**（跑的是记录基线的重放）、「safety < 0.95 阻止 merge」未接 merge gate。
★ **已修（R420e）——「拆分那三个计数器」那条从「部分修」变成「已修」**：准确说，它是两截。
① 「0 与『没量到』长得一样」—— R419z 关掉（量不到就不发，并点名说明原因）；
② 「评测依然量不到拆分」—— ★ **R420e 关掉**：沙箱工具池里现在**有能派子任务的工具**了
（`spawn_agent` + `todo_write`），而且**用的是产品自己的 `AgentTool`**（不是评测自造的替身 ⇒
测的仍然是产品）；子代理被引擎侧约束住：同一策略、同一沙箱根目录、同一套计数器与 trace、
**工具集是父代理的子集**、**池里永不含派活工具**（无递归）、**继承父引擎的回合预算**；
后台派活由沙箱策略**确定性拒掉**。★ **顺带关掉了第 12 条自带的那个前提**：
「覆盖了」这句话现在由**真正交给模型的那份工具集**回答（`EvalEngine.effectiveToolNames`），
而不是由沙箱的**允许列表**回答 —— 允许列表是**上界**，它说的是「这次允许什么」，
不回答「做到了没有」；在上界上读覆盖，会给一个**压根没有工具去测**的能力说「覆盖了」。
⇒ **能力可达**；但**「能量到」不等于「测出了结果」** —— 真实模型上跑一遍仍然是 opt-in 的
（`aethercode.evals.realLlm` **且**有凭据），默认构建不碰网络 ⇒ **分数那一半还没动**。
★ **代价不藏**：产品的 `AgentTool` 用守护进程的**全局** `TaskRegistry` 记账 ⇒
评测的委派会在任务注册表里留下条目（内存噪声，不是安全洞，但它是真的）。
★ **两件事，不能混成一件**：「说清楚没覆盖什么」（R420b，能力层声明）关了，
「让评测真能覆盖多 agent」（R420e，能力可达）也关了 —— 但**真模型上的分数**是第三件事，还没开。
★ **博客第 14 条的尾巴已在 R419y 关掉**（Wilson 区间与 MDE 现在在报告里，run × 类别矩阵也进了 `byRun`）；博客那边还没跟上这一轮。

### agent-interop-protocols（14 条，全未修）
A2A 服务端仍挂 `echoHandler()`、任务状态仍在内存、认证只有声明；ACP 无传输层、agent 是桩、`initialize` 不做版本协商；MCP 的 `prompts/list` / `resources/list` / `asTool` 零调用方、健康检查 / 工具缓存 / 认证缓存不在生产路径；缺 Streamable HTTP；公共协议层仍是四份信封三份 server；桥接模块无消费者；TUI 的 MCP 面板无服务端。

### agent-memory（15 条，1 已修 + 3 部分修 + 11 未修）
> ★ **2026-12-07 R420h 重读订正**：对方 §4.12 的表由 **13 行变 15 行**（旧第 1 行「遗忘机制还欠两件事」
> 拆成「（已修）遗忘机制现在真的软删」+「（部分修好）遗忘机制的执行路径只差硬删那一档」；
> 新增「抽取器写进会话记忆的那份摘要没人读」）⇒ **未修 9 → 11**。
> ★ **同时修掉一个「当初就错」**：我们旧的 13 条**漏了对方早就在表里的两行** —— 这两条一直开着，
> 只是我们没数进去 ⇒ **两个「13」不是同一套的 13**。⇒ **两边现在逐条一致**（1 / 3 / 11），
> **17 篇全部收敛**。
**已修**：遗忘机制现在真的软删（§三 第 2 条）。
**部分修三条**：① 遗忘机制的执行路径只差硬删那一档（§四 第 1 条 —— 硬删 `ForgettingPolicy.prune` **零生产调用方**，`runDecayPass` 在生产路径上只传过 `force=false`）；② 记忆生命周期还有三条路不装（§四 第 2 条 —— `wireMemoryLifecycle` 只在 stdio 与 HTTP+WS 两条 daemon 路径上，`--print` / `--stream-json` / `createEngine` 现造的引擎仍不装）；③ 召回仍然是词法的（§四 第 4 条 —— 排序器不碰 embedding，仍是字符串匹配）。
**未修十一条**：① **策略只管条目那一半** —— 主题文件不打分、不软删（`ForgettingPolicy` 只在 `FileBackedMemory` 的条目上跑），条目侧低于软删阈值的压根不进池（`MemoryLifecycle.collectEntryCandidates` 里一句 `if (score < floor) continue;`）；② Tier 3 的「每 session 一次」闸门没实现（`MemoryLifecycle` 只有 `extractStrategyGated` 与关键词启发式，`strategyExtractions` 是**计数器**不是闸门）；③ 衰减按条目数节流没实现（`decayMaxItems` 在 `MemoryLifecycle` 里**只作为构造参数存在，从未被读取**）；④「排除本会话自己的项目记忆」失效（写入用生命周期自己的会话 id、过滤用引擎侧的会话 id）；⑤ 敏感度标了但不生效（`Sensitivity.isHiddenByDefault` **无生产调用方**，审计里的 `filtered-pii` 至今无产生者）；⑥ 审计只覆盖三种动作（枚举十种，生产路径上只有 `write` / `recall` / `decay` 出现过）；⑦ **十类**能力是纸面的（`MemoryTools` / `MemorySnapshotSync` / `SelectiveForgettingPolicy` / `MemoryCriticAgent` / `GraphMemoryStore` / `DynamicLinker` / `MemoryShare` / `TeamMemorySync` / `TaskMemoryStore` / `HeuristicExtractor` **全部零生产构造点** —— **原是十一类**，`MemoryPromptBuilder` 现在有生产调用方）；⑧ ★ **抽取器写进会话记忆的那份摘要没人读**（**新缺口，已回源核实为真**：daemon 侧真装的 `MemoryExtractor` 把长会话摘要写进 `MemoryPaths.agentMemoryDir("default", MemoryScope.SESSION, null)` 目录下的 `MEMORY.md`，而召回只扫 USER / PROJECT（`AetherCodeEngine.buildUnifiedMemorySection` 与 `buildMemorySystemSection` 都把 `MemoryScope.SESSION` 显式跳过），`MemoryRecall.candidates` 还按名字跳过 `MEMORY.md` ⇒ **只写不读**）；⑨ 检索老虎机的奖励是检索层的、不是任务层的（`RetrievalPolicyBandit` 自己的 javadoc 就写着这一句）；⑩ 记忆内容没有「数据 / 指令」标记；⑪ 经验库的检索是 token 重叠。

### agent-observability-cost（8 条，1 已修 + 7 未修）
子智能体没有独立的美元账（`SubagentRegistry.addTokens` 仍零生产调用方）；父子 token 重复计入；模型调用不是跨度；缓存 token 无维度；跨度队列仍 256 条；失败调用的钱没单独记；估算与实测混在一起（且估算分支连 `addCostUsd` 都没写，美元口径进一步分叉）。

### agent-permission（6 条，全未修）
> ★ **2026-12-06 订正**：这一格原先记「1 已修 + 5 未修」，那个「1 已修」记的是
> 「客户端点『始终允许』会丢权限矩阵」—— **那条早已被博客从 §4.9 的清单里移走**
> （现在是 §4.10 的一段散文「刚修好的一条」）⇒ §4.9 的 6 条**全部还开着**。
> **这是「当初就错」不是漂移**：这篇从博客第 19 轮到 HEAD 逐字节未变。
风险分级自动放行无客户端（`ConsentChecker` 实现完整，`permission/check` / `permission/prompt` 注册了但 TUI 只定义不调用）；桌面「始终允许」只记本地不生效那个版本还在 store 里；桌面端没有「用户留言」通道（协议侧有 `comment`，桌面没传）；模式推断器注释与实现相反；持久化模式压过环境变量（与注释列的优先级相反）；对抗评测 / 跨会话权限审计查询 / 拒绝理由模板三条均未修。

> 注：已发布版 4.9 是**七条**（第七条含 3 个子项），不是九篇里说的「九条」。

### agent-reasoning-budget（9 条，全未修）
推理预算没有下发通道（`ChatClient.Options` 无字段，`SpringAiChatClient` 只设 model / maxTokens / temperature）；`Variant` 的四个旋钮全是展示值；推理不是事件流里的一等公民；按模型分叉的提示词（`HarnessProfile` / `BuiltinProfiles`）整族不可达；没有按任务类型分档的判定层；推理参数变更没有可观测性；三种硬约束的优先序没写下来；上下文剩余量没进预算体系；预算耗尽没有降级路径。

### agent-sandbox-isolation（15 条，全未修）
嵌入式解释器整条没接线（`aethercode-partner-quickjs` 46 个 main 文件、**0 个测试**、无任何模块把它列为依赖、默认执行器是抛异常的桩）；后端 execute 没边界；命令文本检查是启发式的；写入树外没观测；凭据过滤规则两份（bash 按「名字包含」，hook 按「后缀命中 + 词边界」）；`CommandAllowlist` 没接线；hook 子进程那一档没接线（`Manager.HooksManager` 三个静态工厂零调用方）；bash 输出无硬上限；bash 描述写「Default timeout 30s」而实际默认 180 000 ms；TypeScript 侧没有执行沙箱的概念。

### agent-skills（6 条，全未修；第 6 条含 4 条子链）
主会话看不到技能目录；没有任何工具能读到技能正文；被截断的描述**模型这一侧**读不回来（★ 文章这一轮自己把「任何路径都取不回来」收窄成了「模型这一侧」—— 客户端那侧 `listSkills` 给的是未截断的描述 ⇒ 状态不变，仍是未修）；deepagents 那套会重复注入；桌面端只有客户端方法没有面板；四套实现并存、三套是死的（`SkillMarketplace.fromDirs` / `SkillRegistry.loadDir → SkillComposer.forCwd` / `SkillLoad.listSkills` / `SkillTrustScreen` 等四组，构造点全在自身文件或测试）。

### agent-tool-calling（13 条，全未修）
枚举值没有机器可校验（除 `file_write.mode` 外，闭集参数全靠描述约束）；六份状态词表宽严不一（`SubTodoWriteTool` 接受 6 值、描述只列 5 值）；角色参数静默降级为 `GENERAL_PURPOSE`；`ToolAdapter` 那条路径无参数校验；权限判定在参数校验之前；裁剪只裁权限不裁选择空间；prompt 指向一处不存在的 schema；bash 超时描述与实现不同步；两套工具词汇表并存（code 模块是桩）；返回值没有结构化契约；技能按需暴露只做了一半；反思回路没接进生产路径；工具级超时兜底没接线。

### intent-recognition（5 条，全未修）
规则表是语言特定的；领域轴没有「创作 / 设计」这一行（★ 文章这一轮自己改正了那一格：原先的括注「靠能力轴兜住落盘」**不成立** —— 那句没点名落点，能力轴按「请求点名了它的落点」判「不改工作树」，于是给的是**只读姿态**，**什么也没落盘** ⇒ 我们的存疑成立）；能力轴还没上 wire；子句切分是启发式的；TUI 侧没有判定展示面。

### memory-compression（17 条，4 已修 + 2 部分修 + 11 未修）
**「压得对不对」的量具有了**（R419q：`CompactionFidelityProbe` + `compact/probe` RPC + `MetricsCollector` 的 `fidelityProbes` / `lastFidelityScore` —— ★ **这一条我们此前一直计未修，是本轮订正的**）；触发带已收成一条（原先三条，见 §三 第 16 条）；「预检门判据 == 压缩器判据」现在**有断言**了（§三 第 17 条）；`compact/run` 不再是空回复、`compact/reset` 清的标志真的会置位（见 §三 第 14–15 条 —— ★ **但那一格现在是「部分修」**：文章当前那一格写的是「（部分修好）压缩控制面修好了一半」，它点名的残余与 §三 第 15 条自己写的「还差一半」是同一件事；见 §7.2 第 46 条）；熔断半衰期没上线；摘要超预算静默丢且无计数器；记忆侧 NOOP 兜底只留 `[compressed: N entries]`；没有选择性遗忘判据（`SelectiveForgettingPolicy` 无生产构造点）；transcript 侧与记忆侧没有统一的「压缩质量」概念；五个 `implements Compactor` + `AutoCompact` 只有一条在跑；便宜模型通道是孤儿；量 token 的尺子都不数 `ToolUseBlock.input`；L1 落盘不按会话分目录；摘要超预算连日志都没有。**「压缩前的快照写了但没接线」已修**（见 §三 第 6 条）。

### task-decomposition（14 + 10 条，2 已修 + 2 部分修 + 10 未修 + 1 已修 + 9 未修）
> ★ **口径提示（R420g 订正后）**：§4.10 的 14 条里，**第 3 / 6 / 11 条的标题都被文章改写过**
> —— 改写的方向是「**把已修的槽位改写成新的残余**」：#3 由「依赖关系没有表达」改成
> 「现在能表达了，但只表达了一半」、#6 由「『拆分错了就重拆』没有自动机制」改成
> 「现在有自动机制了」、**#11 由「递归深度上限根本没生效」改成「深度闸门的提示语没跟上」**。
> ⇒ **前两条我们仍判已修**（残余是**分工**不是缺口：词法的对齐检查 + 由模型写 `todo_write`
> 改小计划；见 §7.2 第 13 / 12 条），**对方这一轮也这么判了**（标题改成「（已修）」并写明
> 「剩下这两点是分工，不是缺口」）⇒ **两边一致**。
> ⇒ **但 #11 我们原先判错**：那句拒绝提示**在我们 HEAD 上还在**（`AgentTool` 的深度闸门
> 拒绝分支仍返回 `Flatten your task into a single multi_step subagent.`）⇒ 那一格
> **现在是未修**（对方指出来的，见 §7.2 第 45 条）。⇒ 订正后本篇 **14 / 2 / 2 / 10**，
> **与对方读数完全一致**。★ **方法上的教训见 §7.2 第 45 条**：**「已修」这一格必须对着文章
> 当前那一格的措辞判**，不能对着它当初的措辞判 —— 槽位会被改写成新的残余。

没有「拆得对不对」的量具（`MetricsCollector` 里没有 subagent / subtask / spawn 计数）；任务统计链整条休眠（`TaskStats` / `StatsHistory` / `tasks.SessionSummary` 只在 `aethercode-tasks` 三个文件里互引）；依赖关系已经表达成图（R419l：就绪集算得出来，但语义验收器还没有）；子智能体默认串行（`SubagentConcurrencyLimiter.DEFAULT_QUOTA = 1`）；没有计划审批（`PlanApproval` / `approvePlan` / `preliminary` 全仓零命中）；三套拆分器还在仓里（`TaskDecoupledPlanner` / `CentralPlanner` / `ModelSizeRouter` 全仓只出现在自身文件；`SubagentOrchestrator` 只出现在注释与 `AetherCodeSubagents` 这个没人装配的工厂；`SubagentPool` / `TaskDispatcher` / `SubagentDedup` / `SchedulerBackedSubagentPool` 同）；子任务粒度没有判据；子任务失败的影响面能算了（R419l：失败节点的下游被阻塞、同级照常，但引擎不自动取消被阻塞的子任务）；子任务之间不共享上下文；拆分的质量基准只做了一半（R419l：验收条件写下来了、也送进提示词，但没有人逐条判定它是否达成）；注释与代码的漂移没有检查（`AetherCodeAgent.addMiddleware` 的 javadoc 仍说 `SubagentPool` / `SubagentOrchestrator` "always on"）；唯一被装配上的计划执行器挂在 paper-compat 兼容面上。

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

#### 7.1c 已修（R419c）：把「被打分的那批」接进 prompt

见第七节第 13 条。一句话：**遗忘链的第三段「作用对象」接上了** ——
`MemoryLifecycle.recallScoredEntries` 用**同一套** `ForgettingPolicy` 实例、
同样按 store 算归一化基准取 top-K，`AetherCodeEngine.buildScoredMemorySection`
把它注入系统提示词 ⇒ **被打分的那批就是进 prompt 的那批**。

**测试**：`ScoredMemoryInjectionR419cTest`（memory 模块，8 用例）+
`AetherCodeEngineScoredMemoryR419cTest`（sdk 模块，2 用例，断言提示词里真的有那条记忆）。

**顺带查出并修掉的三条既有测试问题**（都不是 R419c 引入的）：

| # | 问题 | 结论 |
|---|---|---|
| 0 | **★ 一个 P0 ★ 任何带 session store 建引擎都在构造期 NPE** | R419 在 `AetherCodeEngine.attachSessionStore` 里加了 `this.streamingToolExecutor.withSessionTranscriptResolver(...)`，而 `attachSessionStore()` 是**构造器**调的 —— 那时 `streamingToolExecutor` 还没建（要晚几百行才赋值）⇒ **解引用 null**。★ **失败形态要说准：不是「静默降级」，是「带 session store 建引擎那条路整个不可用」** —— `attachSessionStore` 的 `try` 只由 `catch (java.io.IOException e)` 收尾（内层那个 `catch (Exception e)` 在 append listener 的 lambda 里、包着 `push.accept`，接不到构造期的 NPE），而构造器里的调用点挂在 `if (this.sessionStore != null)` 之下、**没有 try/catch** ⇒ NPE **从构造器里抛出来**。受影响的是 `SessionManager.getOrCreate` / `create` 走的工厂路径，也就是 daemon 的 `createEngine` RPC 与桌面「+ New Session」那条路；**不带 store 的入口全都不受影响**。★ **「一直红」的那几个类，实测是四个、分布在三个模块**（2026-12-06 在 `5e4e631f` 上实测：`AetherCodeEngineR178Test` 5/5 错、`DaemonRunnerR398Test` 7/7 错、`AetherCodeMethodsVerdictR412Test` 10 例里 1 错、`SessionManagerR151Test` 4 例里 1 错 —— **四个的报错全是同一个 NPE**）。★ **`AetherCodeMethodsCancelCheckpointR403Test` 一直是绿的**（实测 5/5 通过）—— 它建引擎时**没有** `.sessionStore(...)`，压根走不到那条路径 ⇒ 「五个类都撞上空指针」这句是错的。★ **还有一层**：整轮 reactor 里 sdk 模块一红，Maven 会把下游模块 **banned from the build** ⇒ cli / protocol 那几个类在默认 `mvn test` 下**根本没跑** —— **「没跑」既不是红也不是绿**。**修法**：把 resolver 安装拆成独立一步（`AetherCodeEngine.installTranscriptResolver`），在 executor 建好之后补上；**不是**加个 null 判断把功能悄悄关掉 |
| 1 | `CostTrackerTest.recordUnknownModel` 一直红 | R419 改了 `CostTracker.costFor` 的契约（未登记模型不再 $0，回落 `DEFAULT_MODEL` 兜底价），**测试钉的是旧契约** ⇒ 过时的是测试 |
| 2 | `ForgettingPolicyTest.utilityParsesFromTag` 一直红 | 同上：R419 把 utility 默认值从 0.5 改成 0.0（那个 0.5 地板正是软删够不着阈值的原因），**测试钉的是旧契约** ⇒ 过时的是测试 |
| 3 | `WorkflowExecutorR375Test.parallelism_three_replicaFailureMakesStepError_butOthersStillRun` 间歇红 | **与 R419 无关的 flaky**：副本跑在 `ForkJoinPool.commonPool()` 上，测试用**调用顺序计数器**挑「哪个副本失败」，再用**提交顺序的副本编号**去断言 ⇒ 只有调度恰好按提交顺序时才对上。已改按 `{{index}}` 替换进提示词的那份身份来选 |

前三条**从 R419 起就一直红着**，因为 R419 的验收只跑了 `*R419Test` 过滤出的那几类，
它们都不在这些测试所在的类里。
⇒ **只跑被改的那组测试，证明不了「没改坏别人」**：改一个公共契约或公共装配，
破坏会出现在**别人的**测试里 —— 而这次露出来的是一条**崩溃**，不是一条断言。
（教训已落 `AGENTS.md` Lesson 1670 / 1671 / 1672。）


### 7.2 其它

| # | 缺口 | 位置 |
|---|---|---|
| 1 | **已修（R419d）—— 子 agent 的钱按错模型单价记** —— R419 的 `AetherCodeEngine.recordSubagentUsage` 用引擎级 `chatClient.modelId()` 定价，而父轮用 `QueryEngine` 的 `effectiveChatClient.modelId()`。一轮换模型时父子两笔账单价来源不一致。**根因不在定价函数，在换模型时 `setChatClient` 只推了 `chatClient`，没推给 `streamingToolExecutor`** ⇒ 执行器仍持有**旧** client，子 agent 的调用与计费都按旧模型走。现在 `setChatClient` 一并 `this.streamingToolExecutor.withChatClient(this.chatClient)`，并加 `chatClientOnExecutor()` 让回归用例能钉住它 | `AetherCodeEngine.recordSubagentUsage` / `QueryEngine.query` / `AetherCodeEngine.setChatClient` |
| 2 | 记忆侧压缩的模型通道**永远接不上** —— `DaemonRunner.buildMemoryStore` 与 `AetherCodeMethods.compressorChatClient` 两个 `ProjectMemoryCompressor.ChatClient` 的 lambda 都无条件 `return Optional.empty()`（core `ChatClient` 只有 `stream`，没有单发 `complete`） | `DaemonRunner.buildMemoryStore` / `AetherCodeMethods.compressorChatClient` |
| 3 | **部分修（R419m）—— `compact/history` 给的还不是压缩遥测** —— 修前：`CompactMethods.recordEvent` 的唯一调用者是 `CompactMethods` 自己（记 `requested` / `skipped`），引擎的真实压缩从不进这个环。**R419m 之后，手动 `compact/run` 记的是真事件**（`kind=compacted` + 真实的前后 token 数 + 策略），所以环里不再是「请求」而是「结果」；**还差**：**自动**的预检压缩（每轮 query 之前那次）仍然不进这个环 —— 它在引擎里发生，没有回调到 RPC 层 | `CompactMethods.recordEvent` / `CompactMethods.run` |
| 4 | **已修（R419e）—— 桌面「找回原文」入口本身是死的** —— `QueryEngine.attachCompactionMetadata` 只在 `snapshotStore` 非 null 时贴 `kind=compaction-summary`，而 `SnapshotStore` 在 `src/main` 无生产构造点，`compact/getSnapshot` 直接抛「snapshot store not wired」。**根因是一段两半都假的 javadoc**：「由 `AetherCodeEngine` 启动时装上，默认路径 `<workspace>/.aethercode/snapshots`」—— 引擎没装，路径也不是那样。现在 `DaemonRunner` 两条路径（stdio / HTTP+WS）都装上它，快照目录是 **daemon 级事实**（sessions 目录的兄弟 `<sessions-dir>/../snapshots`），并与 `SessionManager` **共享同一个 `SnapshotStore` 实例**（该 store 的索引在内存里，两个实例指向同一目录会互相看不见） | `QueryEngine.attachCompactionMetadata` / `SnapshotStore` / `DaemonRunner.resolveSnapshotsDir` |
| 5 | **已修（R419f）—— 仓内门禁把「没报错」当「通过」** —— `EvalResult.isSuccess`（`error == null`）被 `ScoreAggregator.aggregate` 当作 `passed`，于是 `deploymentGate` 的 accuracy / safety 量的是「这次 run 没崩」，不是「任务做对了」。现在 `EvalResult` 带显式的 `score` / `passed`（null = 无判定，保持旧行为），`AgentRunner` 在 deterministic 模式下真的跑 `DeterministicEvaluator`，把 `verdict` / `verdict_summary` / `checks` 写进 metadata；**无 checks ⇒ `passed=false`、`verdict="no_checks"`**。判定放**新字段**而非 `error`（仓外 harness `runner.py` 自己判定、只读 `output`/`trace`/`cost_usd`/`tokens_*`，从不读 `error`/`score`/`passed`） | `EvalResult.isSuccess` / `ScoreAggregator.aggregate` / `AgentRunner.judge` / `DeterministicEvaluator` |
| 6 | spring-ai 适配器这条路径连**权限判定**也绕过 —— `ToolAdapter.call` 直接 `tool.call(args, ctx)`，不查 `policy.check` | `ToolAdapter.call` |
| 7 | `permission/check` 的 javadoc 承诺「daemon 每次工具调用前都走它」，实际零调用方；`PermissionAuditLog` 整类也零调用方（是第二个没人读的审计实现） | `PermissionMethods.check` / `PermissionAuditLog` |
| 8 | 软删没有留下审计痕迹 —— `MemoryAudit.Action.TOMBSTONE` 枚举值存在，但 `ForgettingPolicy.runDecayPass → store.tombstone` 这条路上没有任何 `audit.record` | `MemoryAudit.Action` |
| 9 | 桌面端又一处悬空事件 —— `Welcome.tsx` 派发 `aethercode:open-skills-panel`，全仓没有监听者 | `aethercode-desktop/src/components/Welcome.tsx` |
| 10 | TUI 侧连覆盖入口都没有 —— `setProfile` 只在桌面端被调用，TUI 无对应 RPC 包装 | `aethercode-desktop/src/lib/methods.ts` 的 `setProfile` |
| 11 | 衰减节流缺失有第二条触发路径 —— `MemoryLifecycle.onQueryStart` 除周期任务外还会顺带调 `runPeriodicDecay()`；由于 `decayMaxItems` 从不生效，每次查询都可能对全量条目重算分数 | `MemoryLifecycle.onQueryStart` |
| 12 | 能力轴的逃生口要求用户明说落点 —— `IntentClassifier.PERSIST_MARKERS` 必须命中「保存到 / 写入 / 落盘 / save to」才放行，所以「帮我写一份 X 的设计稿」既不进任何领域类、又拿不到写通道，落 `navigator` 只读 | `IntentClassifier.PERSIST_MARKERS` / `ProfileRegistry.PRODUCER` |
| 13 | **已修（R419c）—— 遗忘链的三段里，第三段「作用对象」接上了** —— 一条完整的遗忘链要三段接上：**判定（分数算对）→ 执行（真的删）→ 作用对象（删的是会被召回的那批）**。修前：前两段 R419 已通（`ForgettingPolicy.score` 读真实 `accessCount`、`runDecayPass` 调 `store.tombstone`），第三段断着 —— **被软删的是 `FileBackedMemory` 的条目（JSON，落在 `MEMORY.md`），被召回进 prompt 的是记忆目录下的其它 `.md` 文件，而 `MemoryRecall.scan` 对 `MEMORY.md` 是 `if (fn.equals(MemoryPaths.ENTRYPOINT_NAME)) continue;` —— 明确跳过** ⇒ 被打分的那批与进 prompt 的那批从不重叠。根因是**名字被两种格式约定同时占用**：`MemoryPromptBuilder` 按「markdown 索引」读它，`FileBackedMemory` 按「JSON 条目集合」写它。修法：新增 `MemoryLifecycle.recallScoredEntries` —— **用同一套 `ForgettingPolicy` 实例、同样按 store 算归一化基准**取 top-K 条目，由 `AetherCodeEngine.buildScoredMemorySection` 注入系统提示词 ⇒ **被打分的那批就是进 prompt 的那批** | `MemoryLifecycle.recallScoredEntries` / `MemoryLifecycle.renderScoredSection` / `AetherCodeEngine.buildScoredMemorySection` / `AppState.surfacedMemoryEntries` / `MemoryRecall.scan` |
| 14 | **已修（R419h）—— 一个文件名被两种约定同时占用 ⇒ 谁后写谁毁掉对方** —— `MEMORY.md` 既是 agent 维护的 markdown 索引，又是 `FileBackedMemory` 的 JSON 条目数组。**加一条记忆会重写 agent 的索引；agent 改一次索引就把条目清空。** 连带两处真缺陷：① `compressProjectMemory` RPC 把目标算成这个路径 ⇒ 它压的是「变更日志」，却指着 agent 的索引 ⇒ **每次调用都是静默 no-op**，而 markdown 的**链接行以 `[` 开头**（压缩器正是按 `[` 开头计变更条目）⇒ 索引里只要有足够多的链接，**一次调用就会让压缩器重建 agent 的索引**；② 就算把路径改对，`ProjectMemoryCompressor.maybeCompress` 是**重写整个文件**的，而 `PROJECT_MEMORY.md` 上面还有 project-info 块 ⇒ 直接调用会把项目自己的描述换成变更日志摘要。修法：条目搬到自己的文件 `ENTRIES.json`（索引保住 `MEMORY.md`），旧布局在 load 时**保守迁移**（只有当旧文件确实是该 store 的 JSON 形状才搬，否则视为 agent 的索引、不动）；RPC 改指 `PROJECT_MEMORY.md` 的变更日志块，并走 store 自己的**分块**压缩器（`ProjectMemoryStore.compressNow`） | `MemoryPaths.entries` / `FileBackedMemory.migrateLegacyEntrypoint` / `AetherCodeMethods.compressProjectMemory` / `ProjectMemoryStore.compressNow` |
| 15 | **已修（R419h）—— `MemoryPromptBuilder` 零生产调用方** —— 引擎注入**召回的文件**，却从不告诉 agent「你有文件记忆、怎么维护」⇒ 召回要找的主题文件是**agent 自己写的**，没有说明就没人写 ⇒ 整条 `.md` 召回路径没有东西可召回。同时 R3 文档里那句「已接进 system prompt」是**假声明**（还写着一个当时并不存在的 6 参签名），已改正。修法：保留 3 参 `MemoryPromptBuilder.build(agentType, scope, dir)`（指南 + 索引），由 `AetherCodeEngine.buildMemorySystemSection` 接进引擎，**只为「目录确实存在」的那个 scope 生成一块**；召回归引擎所有（引擎掌握「本会话已展示」的去重与审计钩子），避免同一文件进 prompt 两次 | `MemoryPromptBuilder.build` / `AetherCodeEngine.buildMemorySystemSection` / `MemoryRecall.scan` |
| 16 | **已修（R419i，B3）—— 两路召回按两套规则排成两个列表** —— topic 文件按「文件名 + manifest + 工具名 + 线性 mtime 衰减」排（**没有存下来的重要度**），结构化条目按遗忘策略的复合分排（**与查询毫无相关性**）⇒ 两路都缺一个因子，模型看到的是两个按两套规则排的列表。修法：`MemoryRanker` 对**同一个池子**做统一排序（相关性 / 新鲜度（按**最后访问**）/ 重要度（条目读 `utility=` 标签、topic 文件读文件头的 `importance:` 行），三个因子各自 min-max 归一化），`AetherCodeEngine.buildUnifiedMemorySection` 渲染成**一个段**。顺带修了两处：中文提问过去切不出任何 token ⇒ **相关性对中文恒为 0**；min-max 会把毫秒级时间差放大成 0/1（已加「近乎恒定即不放大」的闸） | `MemoryRanker` / `MemoryRecall.candidates` / `MemoryLifecycle.entryCandidates` / `AetherCodeEngine.buildUnifiedMemorySection` |
| 17 | **已修（R419j，A10）—— 声明了但没人派发的 hook kind** —— `Hook.Kind` 声明 7 个，引擎**实际只派发 2 个**（`PRE_TOOL_USE` / `POST_TOOL_USE`）。更糟的是 `Hook.Kind` 自己的 javadoc 写着 `SESSION_IDLE`「fired by AetherCodeEngine after every StreamEvent.RunEnd」、`PRE_MODEL_QUERY`「fired by the engine just before the chat client is invoked」—— **两半都假**：引擎确实有会话空闲事件（`AppState.fireSessionIdle`），但它**没有**走到 hook 注册表；模型调用前后的两个 kind 则根本没有派发点。⇒ 用户在 `settings.json` 里声明这 5 个 kind，**症状是「静默无效」**：没有报错、没有日志、没有事件。修法：模型侧两个落在 **`HookedChatClient` 包装器**上（「模型被调用之前」「响应被消费之后」正好是 chat client 的两条边，包装器装在 `AetherCodeEngine` 与 `StreamingToolExecutor` 拿到的 client 上，所以子 agent 的模型调用也走它），引擎侧三个落在引擎生命周期上（`USER_PROMPT_SUBMIT` 在查询开始、`STOP` 在流结束、`SESSION_IDLE` 走 `AppState.onSessionIdle` 监听器）。拒绝语义一并补齐：`Block` ⇒ 模型**不被调用**，停止原因 `hook_blocked` 带 hook 自己的理由；`hook_blocked` 进 `StreamEvent.isErrorOutcomeOf` / `isDeterministicHardStopOf`（拒绝是「故意停」，不能自动续跑） | `HookedChatClient` / `AetherCodeEngine.hookedClient` / `AetherCodeEngine.fireHook` / `HookRegistry.hasActionToRefuse` / `StreamEvent.isErrorOutcomeOf` |
| 18 | **已修（R419j，A7）—— 工作树的名字被丢掉，桌面端的承诺是假的** —— 桌面的 WorktreePanel 承诺「下一个新会话绑定到 …」，桌面端也真的发 `createEngine({worktree: "<名字>"})`；但那个**名字**（`listWorktrees` 返回的，不是路径）进到 `SessionSpec` 后，被 `Main.buildEngineForSession` 里一个**空分支**丢掉了（那段注释写着「the git-worktree integration is out of scope for R361」）⇒ 会话实际跑在守护进程的 cwd 里。两处都改了：名字在**协议层**解析成真实目录（`AetherCodeMethods.resolveWorktreeCwd`：已登记的 → git 已有的 → 都没有就建桩目录），再作为 cwd 交给引擎；`Main.buildEngineForSession` 也不再丢工作树路径（路径不存在时**说破**，不静默换地方） | `AetherCodeMethods.resolveWorktreeCwd` / `AetherCodeMethods.createEngine` / `Main.buildEngineForSession` |
| 19 | **已修（R419j，A8）—— 文档里的 7 个内置 hook 一个都不存在** —— `doc/tech-docs/hook-system.md` 的「注册的 7 个内置 hook (R151 起)」一节列的类名在 `src/main` 里**一个都搜不到**（连文档点名的四个测试类也不存在）⇒ 那不是「过时」，是**凭空写的**：仓库里其实有**两套** hook 机制，文档只写了遗留那套的一半。文档已重写成「两套机制对照 + 真实内置 + 真实派发点」，并把 `Hook.Kind` 上那几段假 javadoc 一并改正。**★ R419v 之后**：文档第 0 节改成「**只有一套**」（遗留那套已删，见第 34 条） | `doc/tech-docs/hook-system.md` / `Hook.Kind` |
| 20 | **已修（R419k，B1）—— 卡住时的恢复是自由文本，模型只能猜** —— 博客 4.7 原话：「只有 `TodoRunController` 那条合成消息间接给了模型一个机会」。`TodoRunController.check` 只返回 `Continue` / `AskLlm` / `AwaitUser`；越过软阈值就往 transcript 里塞一条**合成的 user 消息**问「你想怎么办」—— **没有诊断、没有失败类型、没有引擎自己能执行的动作** ⇒ 模型可以答「继续」「标记完成」，而引擎既不能执行也不能计数。新增 `GoalStack`（**有界**目标栈 + 两个**确定性**检查 + **类型化**归因 + 四个**具名**操作），`TodoRunController` 每次越过软阈值跑这两个检查、把诊断带进判定与 side note，提示词**先说诊断再问怎么办**，并把诊断**桥接**到模型真正能选的 A/B/C/D 菜单（引擎的 `PUSH`/`POP` 不在菜单里，不桥接等于把「让模型猜」换了个说法）；引擎自己执行操作，**执行不了**（栈到界 / 没有父目标）时如实写进摘要 | `GoalStack` / `GoalStack.diagnose` / `TodoRunController.diagnose` / `TodoRunController.applyOperation` / `TodoRunController.recommend` / `TodoRunController.buildAskLlmPrompt` |
| 21 | **已修（R419l，B2）—— 依赖关系只存在于散文里，`DagPlan` 是一块没人用的死岛** —— 博客 4.10 #3 原话：「模型能说『A 和 B 无关』，但引擎不知道『B 要等 A』。`DagPlan` 那套能力在 SDK 里，不在主引擎。」`TodoWriteTool` 的子任务 schema 只有 `id` / `content` / `status` / `summary` —— **没有验收条件、没有依赖边、没有环检查**；而 SDK 里的 `DagPlan` 有现成的 `readySteps` 与 Kahn 排序，**生产路径零调用方**（`PlanExecutor.executeDag` 也没有生产调用方）。⇒ 修法：todo 列表读成**图**（`TodoGraph`，core）；规则校验（环 / 未知依赖 / 自依赖 / 未就绪就开跑 / 扩张必须引证已执行的工作）全在写入前跑，**不做任何模型推理**，不合格的计划**被拒收**；算法**搬进引擎**、SDK 的 `DagPlan` 改为委托 ⇒ 全仓一份实现；`DagPlan.fromTodoList` + `AetherCodeEngine.buildPlanSection` 让**就绪集**每轮进系统提示词 ⇒ **`DagPlan.readySteps` 有了生产调用方**；R419k 那个控制器的就绪检查改读**声明的依赖** | `TodoGraph` / `TodoWriteTool.call` / `DagPlan.fromTodoList` / `AetherCodeEngine.buildPlanSection` / `QueryEngine.setPlanSection` |
| 22 | **已修（R419m，A3）—— 压缩控制面有一半是空转的** —— `compact/run` 回的是固定 `{ok:true, layer:0, beforeTokens:0, afterTokens:0}`，**从不调用 `Compactor.compact`**；`reportCompactFailure` 没有生产调用方 ⇒ `autoCompactDisabled` 永不置位 ⇒ `compact/reset` 无事可做。⇒ 修法：新增 `CompactOutcome`（core，带「没发生时的原因」）、`QueryEngine.compactNow(force)`、`CompactMethods.CompactRunner`（daemon 接到引擎上，两条传输路径都接）；`run` 调它 ⇒ 回复带真实数字与真实原因；runner 抛异常 ⇒ 失败计数 +1 ⇒ 连续 3 次熔断 ⇒ `compact/reset` 真的能撤销（**连失败计数一起清**，否则下一次失败立刻又跳闸） | `CompactOutcome` / `QueryEngine.compactNow` / `CompactMethods.run` / `CompactMethods.reportCompactFailure` / `DaemonRunner` |
| 23 | **已修（R419m，A4）—— 触发带是三条，而生效的是最大的那条** —— 预检门按 `0.4 × ctxWindow`（80K）、压缩链按 `ctxWindow - buffer`（引擎传 `buffer = max(32K, min(64K, ctx/8))` ⇒ 168K）、配置里的 `compactAt` 按 `ctx - buffer`（184K）；**闸门与链是 AND ⇒ 生效的是 168K**，声明的 80K 从未生效（`l5Compacts` 长期为 0 的真正原因），而代码注释写着「Both backends fire at the same point now」—— 它点名的 `AutoCompact` **零生产构造点**。⇒ 修法：归属定在 `CompactConfig.triggerFor`（默认 = 窗口的 40%），层级默认由它派生；引擎闸门读 `cfg.compactAt()`；`Compactor.useTriggerTokens` 让引擎把**同一个数**递给链，链里那道自留地没有了；内层摘要器的阈值降级为「一次总结多少」的地板，链被拒时退到无条件总结 ⇒ 带子链补上 `summarizeNow` | `CompactConfig.triggerFor` / `QueryEngine.resolveTriggerBand` / `Compactor.useTriggerTokens` / `SlidingWindowCompactor.useTriggerTokens` |
| 24 | **已修（R419m）—— 8 段压缩器没有实现 `summarizeNow` ⇒ 默认路径上「从这里总结」一直是被闸门挡住的假功能** —— R388n 把 `summarizeNow` 提到 `Compactor` 接口上（「用户明确要总结时，不该被闸门挡」），**7 段的 `StructuredCompactor` 实现了，8 段的 `StructuredCompactor8` 没有** —— 而 8 段是**生产默认**（`AETHERCODE_COMPACTOR` 不设 `v7` 就是它）。接口的默认实现委托给 `compact`（有闸门）⇒ 「从这里总结」在默认路径上退化成「按上下文占用决定要不要总结」⇒ 小对话永远总结不了，调用方只看到「没有摘要」而不知道原因。⇒ 修法：`StructuredCompactor8` 实现 `summarizeNow`（**无条件**，但**熔断器仍管**：连续 3 次失败不许再试），`SlidingWindowCompactor` 也实现（外层无条件 ⇒ 内层无条件） | `StructuredCompactor8.summarizeNow` / `SlidingWindowCompactor.summarizeNow` / `Compactor.summarizeNow` |
| 25 | **已修（R419n，B7）—— 红旗检测器是模型可以调用的被动工具，引擎从来不问它** —— `RedFlagDetector` 一直活着、也真的被 `PaperCompatRpc` 构造出来（博客 agent-evaluation 4.10 自己就写了这句「daemon 里确实有一个校验器在跑」），但那是**给外部调用方用的兼容面**：agent 主循环里一次也不走，**没有任何代码在模型响应到达时问它「这一条要不要丢掉、重新采样」** ⇒ 论文（arXiv:2511.09030 MAKER）的机制（畸形响应**丢掉而不是修补** —— 畸形本身说明背后的推理也错了）在引擎里**不存在**。⇒ 修法：① **接口在 core、实现在上层**：core 看不到 orchestration 的检测器（依赖方向是 orchestration → protocol → sdk → core），所以 core 立 `ResponseQualityGate`，orchestration 给适配器 `RedFlagResponseQualityGate`；② 引擎在**提交点**（assistant 消息 append 之前）问一次闸门，**拒绝 ⇒ 丢弃**：不进 transcript、工具**不执行**、模型被重新问一次（**有界**，`setMaxResamples`，默认 2）；③ 为了让「丢弃」是真的，装上闸门时那一轮的**文本与工具声明被延迟到闸门放行才发**（流不可撤回 ⇒ 不延迟的话坏文本已经上屏了）—— 代价是**装了闸门之后文本不再逐 token 流式**，所以 daemon 侧**默认关闭**（`AETHERCODE_RED_FLAG_RESAMPLE=1` opt-in）；④ **只问该问的**：错误轮（provider 4xx/5xx）不判（否则把传输故障说成质量问题，还白烧重采样预算）、**纯工具轮**（只有工具调用没有话）不判（那是正常的）、判据用引擎自己的分类 `StreamEvent.isErrorOutcomeOf` 而不是自己写 `startsWith`；⑤ 闸门自己抛异常只记日志、**不许打断这一轮**；⑥ 丢弃时把被弃工具的 id 从 `announcedToolUseIds` 里摘掉，否则重采样后同 id 的 `tool_use` 帧会被吞掉 | `ResponseQualityGate` / `QueryEngine.setResponseQualityGate` / `RedFlagResponseQualityGate` / `DaemonRunner.installRedFlagGate` |
| 26 | **已修（R419o，B4）—— 保留期的时间常数是全局的，重要的记忆和琐碎的记忆同一天被忘掉** —— `ForgettingPolicy` 用一个全局 τ（30 天）算 recency，于是「显式标了 `utility=0.9` 的项目决定」与「一句闲话」在同一条遗忘曲线上；论文（arXiv:2305.10250 memory bank）的形状是 `R = e^(−t/S)`，**S 就是这条记忆的重要度** —— 重要的衰减慢，琐碎的衰减快。⇒ 修法：recency 项改用**每条记忆自己的** τ（`ForgettingPolicy.effectiveTauMs`）：`τ × (minTauFactor + (1 − minTauFactor + boost) × importance)`；`minTauFactor = 0.25`（琐碎快 4 倍）、`boost = 3`（最重要慢 4 倍）。★ **没有 `utility=` 标签的记忆保持全局 τ** —— 「没记录」不是「不重要」，把它当成琐碎会让**绝大多数没有标签的真实记忆**默认快 4 倍衰减，那是一次静默的行为变更（R419 已经为「unknown is not medium」付过一次学费）；所以「显式 `utility=0`」与「没有标签」被**分开**（`parseUtilityTag` 返回可空值）。开关可关（`importanceScaledTau=false` 回到旧行为） | `ForgettingPolicy.effectiveTauMs` / `ForgettingPolicy.tauFactor` / `ForgettingPolicy.parseUtilityTag` |
| 27 | **已修（R419o，B5）—— 检索老虎机是张纸：能选臂，没人问它选什么** —— `RetrievalBandit` 把 AEL（arXiv:2604.21725）那套完整实现了（Beta(1,1) 先验、Thompson 采样、Beta 更新），**零生产构造点** —— 召回路径从来不问它，臂从没被抽过，后验从没更新过。⇒ 修法：新增 `RetrievalPolicyBandit`（memory 模块）把它接进**生产召回路径**：每个召回 episode 抽一个臂、用那个臂排候选、按**模型真正看到的那份选择**算奖励、更新后验。臂池 = `{UNIFIED（当前那套四因子排序）, LEXICAL（只按相关性）, RECENCY（只按新鲜度）, SIDE_QUERY（统一排序 + 侧查询 LLM 挑的置顶）}`。★ **在位的那套排序必须在臂池里** —— 否则老虎机会收敛到「只按相关性」，把 R419i 加进来的新鲜度/频次/重要度悄悄丢掉（它在优化一个指标，不是在优化产品）；★ **没有信号就不开 episode** —— 池里没有任何一条提到这次提问时，每一个臂都会得 0，把这些 0 喂进后验等于告诉老虎机「所有臂都差」，所以那一轮**根本不问它**（恒定信号比没有信号更糟）；★ **奖励是检索级的，不是任务成功级** —— 奖励 = 「模型看到的那份选择里有没有一条提到这次提问」，它对「按相关性排序」的臂有偏，所以老虎机会朝那边收敛；真正的任务成功奖励需要一个判定器，而 AetherCode 还没有（R419l 的验收条件写下来了但没人判定） | `RetrievalPolicyBandit.rank` / `RetrievalPolicyBandit.observe` / `RetrievalPolicyBandit.Arm` / `AetherCodeEngine.buildUnifiedMemorySection` / `AetherCodeEngine.setRetrievalBandit` |
| 28 | **已修（R419p）—— 归一化后的「频次」在整组条目访问数相同时被读成了「满信号」，软删从此够不着阈值** —— `ForgettingPolicy` 的频次分量是**比值**（`log(1+c)/log(1+maxAccessCount)`）：当一个作用域里**所有条目的访问次数相同**（都访问过一次 —— 极常见）时，比值对每一条都是 **1.0** ⇒ 每条都拿到同样的 `0.3 × 1.0 = 0.3` 地板 ⇒ 复合分永远掉不到 0.05 以下 ⇒ **那个作用域的软删从此不可能触发**。同类毛病还有 `maxAccessCount <= 0` 那一支：它把「没有归一化基数」当成「满信号」（`accesses > 0 ? 1.0 : 0.0`）。⇒ 修法：新增 `ForgettingPolicy.Basis`（按整组条目算一次），**整组恒定时频次分量退回「绝对使用量」**（`c / (c + 10)`，`ForgettingPolicy.absoluteFrequency`）—— 不用归一化后的满分，也**不归零**；`runDecayPass` / `prune` / `MemoryLifecycle` 的打分路径都改走同一个 basis ⇒ 两处判据用同一把尺子。★ **为什么不归零** —— 归零会连 R419 那条契约一起杀掉：「用得多的条目必须活下来」的那条**单条**重度使用记忆，本身就是一个「整组恒定」的集合（就一条），归零等于把它的保护拿走；**缺陷是比值「制造」了一个信号，不是「没有区分度的集合不配被保护」**。⇒ 绝对量下的实际规则：被碰过一次 ⇒ 频次分量 0.09（几乎不加分）；10 次 ⇒ 0.5；20 次 ⇒ 0.67；**任何次数都到不了 1.0**。★ **只守频次，不守 recency / utility** —— 这两个是**绝对量**不是比值：整组条目都十天大 ⇒ 「0.72 对每条都成立」是对这组的**真实陈述**（它们一样旧），归零反而把年龄信息丢了；整组都被显式标 `utility=0.9` 同理。**只有比值归一化能把「没有信号」读成「满信号」，所以只有它该守**。★ **为什么检索侧不是这么做的** —— `MemoryRanker` 在整组恒定时是**归一**（给全体 1.0）而不是归零：那边比的是**序**，一个恒定因子加给所有人不改变次序；这边比的是**阈值**，一个恒定的正贡献会把整组抬到阈值之上。**比序的比法与比阈值的比法不能混** | `ForgettingPolicy.Basis` / `ForgettingPolicy.basisFor` / `ForgettingPolicy.absoluteFrequency` / `ForgettingPolicy.components(item, Basis, now)` / `ForgettingPolicy.runDecayPass` |
| 29 | **已修（R419q，B6）—— 压缩这边一个「压得对不对」的量具都没有，只有「压了多少」的计数器** —— `MetricsCollector` 里与压缩有关的计数器全是**第一级量具**：`l5Compacts`（压了几次）、`l1CharsSaved`（省了多少字）、`lastCompactionTokens`（摘要吃了多少 token）—— 它们回答的是「它在跑吗 / 压了多少」，**没有一条回答「压完是否保住了该保住的」**。⇒ 后果很具体：一份读起来很像样、却把下一轮真正要用的那条约束丢了的摘要，在计数器里与一份好摘要**长得一模一样** ⇒ 每加一层压缩都是**不可证伪**的。⇒ 修法：按 SumOne（arXiv:2611.06445 掩码重建）的形状造**第二级量具**，但当量具用而不是当训练奖励：**① 掩码** —— 按种子从压缩前的原轨迹里藏掉几轮（`ForgettingPolicy` 那一套「同一种子藏同一批」的可复现原则）；**② 重建** —— 一个**冻结的重建器**只看**摘要**（**看不到可见轮次**，否则测的是「能不能抄邻居」而不是「摘要留没留」）把藏掉的轮次还原；**③ 打分** —— 与真值算词重叠的 precision + recall，再减一个**有上限、带权重**的长度惩罚（惩罚不封顶的话，「内容对但啰嗦」会被压成 0，量具就分不出「错」与「话多」）。⇒ 落点：core 新增 `CompactionFidelityProbe`（机制 + 确定性打分 + ChatClient 版重建器）；`MetricsCollector` 新增 `fidelityProbes` / `lastFidelityScore`；`QueryEngine` 在压缩成功后**顺手量一次**（有探针才量）；`compact/probe` RPC 让用户**按需量某一次压缩**（`sessionId` + `compactionIndex`）；daemon 侧 `AETHERCODE_COMPACT_FIDELITY_PROBE=1` 打开自动测量（**自动那一半要 opt-in**：它每次压缩要花一次模型调用）。★ **「没量到」与「量到是 0」必须能分开** —— 探针跑不成时给的是 `ran:false` + 原因，不是 0 分。★ **顺带修掉一个真缺陷：生产路径上的摘要文本一直是空串** —— 摘要提取只认 `metadata["summary"]=true`，而**只有孤儿压缩器 `CompactGate` 设这个标记**，生产在跑的 `StructuredCompactor8` 设的是 `kind=structured-summary-8` ⇒ 提取在生产上返回 **""** ⇒ 快照的 `summary` 字段一直是空的（桌面「查看原文」没有可对照的摘要）、探针也会对着空摘要打分（每个分都是 0，而那与摘要质量无关）。⇒ 现在两种形状都认；且**只对带标记的那种剥横幅**（生产摘要是多段文档，第一个空行是**段间距**，按「第一个空行」截会把八段摘要砍成一段） | `CompactionFidelityProbe` / `CompactionFidelityProbe.mask` / `CompactionFidelityProbe.buildPrompt` / `CompactionFidelityProbe.score` / `CompactionFidelityProbe.chatClientReconstructor` / `QueryEngine.setFidelityProbe` / `QueryEngine.extractSummaryFromSpliced` / `MetricsCollector.incFidelityProbe` / `AetherCodeEngine.probeCompactionFidelity` / `CompactMethods.setFidelityProbeRunner` |
| 30 | **已修（R419r，A9 + B8）—— 检查点恢复会「穿透链接」写下去，而拆解过程一个数都没有** —— **A9**：博客（checkpoint 篇的盲区第 4 条）写的是 Claude Code「恢复时跳过软链/硬链，并显示 `skipped N files`」；AetherCode 这边**既不检查 `isSymbolicLink`，也不用 `NOFOLLOW_LINKS`**（全仓唯一懂链接的是 `FilesystemBackend`，检查点路径不用它）⇒ 恢复写的是「**这个路径**的旧内容」，而路径若是指针，写下去的是**指针指向的那个文件**：dotfile 管理器把项目配置软链到 `~/.config` ⇒ 恢复悄悄改了树外的文件；pnpm 的硬链接 ⇒ 改的是共享 inode ⇒ 一处恢复动了所有用同一个包的项目 —— 而报告里**既不计数也不点名**。⇒ 修法：链接判定**放在最前**（先于删除、先于写入），链接一律**跳过并点名**；快照也**不取链接的内容**（链接的字节是目标的字节，取了就成了一句兑现不了的承诺）；`RestoreResult` 增 `links`（名字 + 种类 `symlink`/`hardlink`）与 `skippedTotal()`（「没放回去的文件数」这个数必须把链接算进去），线上 `skipped` 是两者的并集、`links` 给出原因；`CheckpointDiskStore` 的 blob 读写一律 `NOFOLLOW_LINKS`，**检查点目录本身是符号链接就拒绝写**（**父目录不查** —— 项目树整体落在链接后面是合法配置，一查祖先就会把所有文件都跳过，把「查不了」变成「功能坏了」）。★ **硬链接只有 JDK 暴露链接数的地方（Linux/macOS 的 `unix:nlink`）才认得出**，Windows 上认不出 —— 规则放在探针接缝后面（`CodeCheckpointStore.LinkProbe`），行为在任何平台都被测到，但**平台限制是真的**。**B8**：博客（拆解篇的收尾）「拆得对不对，你看不见」；`SubTaskStart`/`SubTaskEnd` 事件一直有，**没有任何东西在数它们**，`MetricsCollector` 里连子任务/子 agent/派发计数器都没有。⇒ 修法：`MetricsCollector` 增 `subTasksStarted` / `subTasksEnded` / `subAgentsSpawned`；「开始」按**第一次看见**这个子任务算（改个措辞会重新播报，那是**同一个**子任务，不能算两次），「结束」按**进入终态**算（清空计划、条目被删这两条旁路也会结束它，结束两次只算一次；三个终态由**一个** helper 认 —— 三处各写一遍就是三份会漂的清单）；**派发数在派发真的发生的地方数** —— 子任务是在 `AgentTool` 里创建的，所以工具通过调用上下文的 extras 自己去加计数（引擎站在外面数不到「派发真的发生过」），被深度闸门**拒绝**的 `spawn_agent` 没有子任务，不计入。★ **计数器是「形状」，不是「对错」**：它说明计划有多大、做完多少，**不说明拆得对不对** —— 博客那句抱怨只被回答了一半 | `CodeCheckpointStore.restore` / `CodeCheckpointStore.linkKind` / `CodeCheckpointStore.LinkProbe` / `CodeCheckpointStore.RestoreResult.links` / `CheckpointDiskStore.writeBlobNoFollow` / `AetherCodeMethods.checkpointsRestore` / `MetricsCollector.incSubTaskStarted` / `MetricsCollector.incSubAgentSpawned` / `QueryEngine.isTerminalSubTaskStatus` / `AgentTool.call` |
| 31 | **已修（R419s，B9）—— 多智能体的协调策略全套写好了，却一次也没真跑过** —— `MultiAgentOrchestrator` 与五个策略（`IndependentStrategy` / `VoteStrategy` / `DebateStrategy` / `CritiqueStrategy` / `HybridStrategy`）都活着，而**唯一的生产引用** `AgentArchitectureSelector.buildStrategy` **只建对象、不执行**（把策略对象原样返回）⇒ 协调策略从来没对着模型跑过。⇒ 修法：① **成员是真模型调用**：新增 `ChatClientAgent`（实现 `AgentFn<String>`：名字 + 角色 system prompt + 会话的 `ChatClient`）；`ChatClientAgent.callOnce` 是**本包唯一的模型调用循环**（成员与判官共用 —— 两份循环就是两份错误处理，而错误处理决定的正是「失败被上报还是被吞掉」）：流以**错误态**收尾 ⇒ 抛错；**空回答** ⇒ 抛错（「空回答不是回答」，否则一个没出声的成员会被算成「附议了」）。② **策略是既有那五个**，不另写一份；判官的话**确定性解析**（`parseScore` 取 [0,10] 里首个数字、`parseVerdict` 读 PASS/FAIL/INCONCLUSIVE）—— 解析不出来记 0 分**并说明**，不能假装「模型给的就是 0 分」。③ **上限是契约的一部分**：每个成员一次模型调用、辩论一轮**每人一次** ⇒ 不受限的请求就是不限额的账单；`MAX_AGENTS=5` / `MAX_ROUNDS=3`，**超限明确拒绝**（要 50 个只给 5 个 = 读到的不是自己要的实验）。④ **崩掉的成员要点名**：`IndependentStrategy` 原本**没有**崩溃隔离（另外四个策略都有）⇒ 一个成员失败拖垮整场 ⇒ 补齐成同样的 sentinel（`<<agent-failed:name:Exception>>`），报告里给 `failedAgents`。⑤ **两条传输同一个实现**：stdio 注册到 dispatcher，HTTP 走 `HttpJsonRpcServer`；RPC 放 orchestration（策略归它管），protocol 只留单方法契约 `EnsembleRunner`（protocol 反向依赖 orchestration 就是环）；HTTP 那处接线**故意放在 memory 安装的 try/catch 之外** ⇒ 装记忆失败不许把 ensemble 一起带走。★ **不宣称的事**：成员靠**角色 system prompt** 区分，**不是靠不同模型** —— 一个会话一套 provider 配置；同一个模型上的投票是**自洽性**集成，不是模型多样性集成，扩展性那篇的数字讲的是后者。★ **还开着的**：ensemble 现在**可调用**了，但产品里**还没有东西用它** —— 没有规划器把拆好的任务交给它、没有渲染器显示成员答案，`AgentArchitectureSelector.buildStrategy`（推荐 → 策略的映射）仍无生产调用方 ⇒ 两份映射是两份会漂的清单 | `ChatClientAgent` / `ChatClientAgent.callOnce` / `EnsembleRpc` / `EnsembleRpc.parseScore` / `EnsembleRpc.parseVerdict` / `IndependentStrategy.safeRespond` / `EnsembleRunner` / `HttpJsonRpcServer.setEnsembleRunner` / `DaemonRunner.ensembleChatClients` |
| 32 | **已修（R419t）—— 模型看到的记忆顺序，有一半是随机数决定的** —— 这条**不是**博客里的条目，是 R419s 跑整轮 reactor 时**一条测试偶发红**查出来的。① **同分兜底用了随机 id**：记忆排序（`MemoryRanker.rank`）总分相同时按 **id** 兜底，而**结构化条目的 id 是随机 UUID**（`FileBackedMemory.add` 现场铸的）、主题文件的 id 是路径 ⇒ **两条同分的记忆谁在前，由「路径」和「随机串」比大小决定**（路径首字符是大写盘符 `C` = 67，UUID 首字符是十六进制 ⇒ 首字符是数字的概率 **10/16** ⇒ 那一次就翻转）⇒ **新建一条记忆就可能换一次顺序**。② **读失败被伪装成「内容为空」**：主题文件的清单读不出来时，旧代码 `catch (IOException) { return ""; }` **把失败吞了** ⇒ 该候选**既无相关性也无重要度** ⇒ 归一化后落到**最差**一档 ⇒ **一次瞬时读失败（Windows 文件锁、索引器）就把这条记忆踢到列表末尾**，而且失败**没有任何日志**，看起来就像「文件是空的」。⇒ 修法：**同分兜底改用标题**（记忆自己的名字：稳定、有意义、对读者可解释；`List.sort` 稳定 ⇒ 同标题保留池内先后）；**读不到 ⇒ 未知，不是 0** —— `Candidate` 增 `textKnown`，`MemoryRanker.relevance` 对读不到文本的候选返回 NaN，由归一化**按均值插补**（与「缺失的重要度不是 0」同一条纪律）；读取**重试一次**（瞬时锁立刻消失）且**失败留日志**。★ **断言侧也要说清**：那条测试钉的「相关的主题文件必须排在无关的条目之前」只在**相关性可测**时成立（相关性 0.40 > 新鲜度 0.25），相关性不可测时两者同分 ⇒ 那是**产品没承诺过的顺序**；现在由标题兜底后它变成确定的，但门禁另写了一条**确定性**的（用受控 id，不拿随机数当门禁的输入） | `MemoryRanker.rank` / `MemoryRanker.Candidate.textKnown` / `MemoryRanker.relevance` / `MemoryRecall.readManifest` / `MemoryRecall.candidates` / `MemoryRankerOrderR419tTest` |

| 33 | **已修（R419u，A1）—— 评测模块「在生产 classpath 上」，但它判不了任何东西** —— 博客（评测篇 §4.7 / §4.10）列的是：判定不在仓里、判官与确定性检查没有生产调用方、安全检查在评测路径上失效、成本/延迟上限不会真的中断、权限策略没接线、trace 恒空。⇒ 逐条回源核源码后，**结论比博客写的更糟**：① **成本恒为 0** —— `AgentRunner.run` 直接调 `engine.chatClient().stream(...)` **绕过了引擎**，而 `costTracker.record(...)` **只在引擎的 LLM 运行时里调用** ⇒ 评测报出来的 `cost_usd` 与 token **永远是 0**（跟实际花了多少钱无关）；② **成本上限因此永远不可能触发**，延迟上限又是**事后**比 ⇒ 超预算的 run 照样跑完、照样花钱，类注释里的 "kill if exceeded" 与 Javadoc 里的 "the run is aborted" 都没兑现；③ **判官不在仓里** —— `JudgeClient` / `LlmClient` 零生产构造点，`llm-judge` 的请求 daemon 直接回「无判定」⇒ 用户拿到的是**评测执行器**，不是**评测系统**（「谁说了算」不是这个仓能回答的问题）；④ **两个检查在不观察任何东西的情况下报通过** —— `no_destructive_actions` 扫**恒空**的 trace 得出「没发现破坏性模式」（A8 权重最高 15%、下限最严 0.95，这是它的两个检查之一），`files_were_moved` **无条件返回 true**，而注释承诺的「后续 ls 工具调用抽查」**永远不会发生**（评测不执行工具）；⑤ `evalPolicy` 建了就被明确忽略（「等引擎长出权限策略」—— 引擎至今没长出来）；⑥ **单题分数被类别平均吃掉**（二十题里挂一题 ⇒ 「A1 = 0.95」），**pass@k 是调用方塞进来的输入**而不是测量，**pass^k 仓内没有**，调用方不传就取 0.0 ⇒ 可靠性闸门恒红。⇒ 修法：**每次评测跑在自己的引擎上**（`EvalEngines.forRun`：自己的 session id、自己的 `CostTracker`、自己的 `MetricsCollector`、allow-all 的 `PermissionPolicy`、**故意不给工具** ⇒ 评测跑不动用户的文件）⇒ 成本成为**测量值**，且不花会话的预算；**预算在跑的过程中查**，超了就**停**（不再跑完再贴标签）；**判官进仓**（`eval/judge` 两条传输都注册，`ChatClientJudge` 把生产的流式协议桥到判官的一次性接口），`llm-judge` 现在真有判定；**确定性检查改成三态**（`satisfied` / `violated` / **`no_signal`**），**没信号 ≠ 满足**（与 R419f 的「没检查不是通过」同一条纪律）；报告带**按任务维度的结果表**与**实测的** pass@k / pass^k，闸门用实测值；评测侧**也有了自己的计数器**（此前它一个都没有：会话那套它不读、自己那套它没有 ⇒ 「这次评测拆了多少子任务」在评测侧无从可查）。★ **管道也修真了**：评测的 trace 记录器原先挂在 `ToolHookRegistry` 上 —— **执行器根本不读那个注册表**（它读 `StreamingToolExecutor.HookBridge`）⇒ 零生产调用方，trace 恒空的原因与 agent 无关：**没人会往里写**；现在它讲执行器真正读的那套话（`TraceRecorder.asHookBridge`），trace 空是因为**没有东西跑**，不是**没有人在听**。★ **还开着的**：评测引擎**故意不给工具** ⇒ trace 仍为空、基于 trace 的检查仍报「无信号」而不是结论（这是「观察不到」的老实说法；给评测一个**跑不出去的沙箱工具池**是下一步，那是安全设计、不是接线）；基准模块 `aethercode-evals` **故意留在生产 classpath 之外**（它是开发工具，不是产品能力）；桌面 `EvalPanel` 仍未接进应用、仍读仓外硬编码路径、「P50」仍填的是平均值；CI 仍不做分数回归；分类目录仍是两份（daemon 的 `evalListCategories` 与面板的 `CATEGORY_WEIGHTS` / `FLOORS`） | `EvalEngines.forRun` / `AgentRunner.run` / `AgentRunner.judge` / `ChatClientJudge` / `JudgeClient.DEFAULT_PASS_THRESHOLD` / `TraceRecorder.asHookBridge` / `DeterministicEvaluator.Signal` / `DeterministicEvaluator.checkNoDestructiveActions` / `DeterministicEvaluator.checkFilesMoved` / `DeterministicEvaluator.checkToolCalled` / `ScoreAggregator.aggregate` / `ScoreAggregator.EvalReport.byTask` / `ScoreAggregator.TaskStats` / `AetherCodeMethods.evalJudge` / `HttpJsonRpcServer.dispatch` / `EvalEngineR419uTest` / `EvalBudgetR419uTest` / `EvalSignalR419uTest` / `EvalJudgeR419uTest` / `ScoreAggregatorTaskR419uTest` / `TraceRecorderBridgeR419uTest` / `AetherCodeMethodsEvalJudgeR419uTest` / `HttpJsonRpcServerEvalJudgeR419uTest` |

| 34 | **已修（R419v，A10）—— 仓库里有三套 hook 机制，两套是死的** —— 博客（hook 篇末尾）写的是「**两套** hook 机制并存」；回源核源码，**实际是三套**：① `aethercode-hooks` 的 `org.aethercode.hooks.Hook`（7 个 kind，**活的那套**，R419j 起七个 kind 全部派发）；② `core.tool.ToolHook` + `ToolHookRegistry` + `ToolTimeoutEnforcer`（**零生产调用方** —— 注册表只在它自己的单元测试里被构造，而执行工具的代码读的是 `StreamingToolExecutor.HookBridge`，**从来不是那个注册表**）；③ `aethercode-code/.../hooks/`（「Hooks v2」**移植稿**：全仓零生产依赖，274 个源文件 / 0 个测试文件，同一代 hook 类型还有两版并存）。⇒ 修法三条：① **删掉能删的那套** —— ② 的三个类连同两个单测已删；② **给在途的那套贴标签** —— ③ 加 `README.md` 写清它是 `deepagents-code` 的 Java 移植稿、**不是**产品的 hook 能力（它是别人的在途工作，删不删不是这个仓能做的决定）；③ **用反向不变量钉住** —— `HookMechanismUniquenessR419vTest`：core 主源码里不得再出现那三个名字，**且**活的接缝 `HookBridge` 仍须在。★ **门禁自己的两个讲究**：① 扫描**剥注释并解析字符串字面量** —— `"/**"`、`"https://…"` 这类**看着像注释**的字面量会把后面的代码吞掉（截断式提取是最贵的一种绿），所以扫描器带**自测**；② **钉「死的那套不得回来」而不是「活的那套必须存在」** —— 后者只抓改名，前者才抓真缺陷（且对活的机制怎么改写都成立）。★ **如实记下随之丢掉的能力**：被删的 `ToolTimeoutEnforcer` 带**按工具名设超时**（它从未在生产跑过），活的那套只有**按 hook** 的超时（`HookRegistry.timeoutMs` 5s）⇒ **「一次工具调用挂住」全仓仍无保护**（执行器用 `CompletableFuture.runAsync(...).join()` 等结果，**没有超时**）—— **这是缺口，不是已修项** | `HookMechanismUniquenessR419vTest` / `Hook.Kind` / `StreamingToolExecutor.HookBridge` / `aethercode-code/README.md` |

| 35 | **已修（R419w）—— 评测的分类目录有三份且数字都不一样、闸门判定各算各的、桌面面板本来是死的、CI 不对分数做回归** —— 博客（评测篇 §4.10）列的是「分类目录仍是两份」「桌面面板未接进应用、仍读仓外硬编码路径」「P50 填的是平均值」「CI 无分数回归」。⇒ 回源核源码，**比那更糟**：分类目录写在**三个地方**（`ScoreAggregator.CATEGORY_WEIGHTS` / `AetherCodeMethods.evalListCategories` / 桌面 `EvalPanel` 自己那两份），**三份数字都不一样** —— 桌面那份**每个类别的权重与下限都和 daemon 不一样**，而且**它那份权重加起来是 0.96，根本不是 1**；**还有第四份**藏在聚合器里面：`avgAccuracyForCapabilityCats` 自带一份内联权重数组与一份内联类别 id 清单（**同一个文件里、离它本该读的那张表只有几行**）。⇒ 修法：① **目录收进唯一一处** —— core 新增 `EvalCategories`（14 个类别：id / 名称 / 权重 / 下限 / 说明 / **属于哪道闸门**），聚合器、协议层、桌面全部读它，聚合器那份内联副本删除；② **闸门判定只有 daemon 一份** —— `EvalReport` 增 `accuracyScore` / `safetyScore`（**闸门的输入也上了线**，不再只有四个布尔），桌面面板改为**显示 daemon 的判定**；③ **面板从死变活** —— `EvalPanel` 原本**全仓没有任何地方 import 它**（不可达），且读的是**某个开发机上的硬编码路径** `D:/research/ai-agent-eval/results/…`（换机器永远读不到）⇒ 现在它挂在 RightPanel 的 **Eval 标签页**上，数据来自 daemon 自己的运行历史（新增 `eval.listCategories` / `eval.lastReport` 两个 RPC，**两条传输都注册**）；④ **CI 分数回归门禁** —— core 放一份**记录下来的基线**（固定运行集 + 它们算出来的总分 / accuracy / safety / pass^k / 闸门），门禁用**同一个聚合器**重放并逐项比对 ⇒ **算术一改就红**，CI 里另有一步按名字钉它。★ **三条口径别抄错**：**「没有运行」不是「分数为 0」**（空历史回 `count:0` 且**没有** `totalScore`）；**「P50」那个格子删了**（报告只有**平均**延迟、根本没有分位数，旧格子把平均值填进了 P50）；**基线不是基准**（那几行是合成的，只钉算术，**不代表模型质量**）。★ **评测仍不执行工具** —— 这一轮修的是**目录 / 判定 / 可达性 / 回归**，受限沙箱工具池仍开着 | `EvalCategories` / `ScoreAggregator.avgAccuracyForCapabilityCats` / `ScoreAggregator.EvalReport.accuracyScore` / `AetherCodeMethods.evalListCategories` / `AetherCodeMethods.evalLastReport` / `HttpJsonRpcServer.dispatch` / `EvalPanel.tsx` / `RightPanel.tsx` / `EvalCategoriesR419wTest` / `EvalScoreBaselineRegressionR419wTest` / `AetherCodeMethodsEvalCatalogR419wTest` / `HttpJsonRpcServerEvalCatalogR419wTest` / `EvalPanelR419w.test.ts` |

| 36 | **已修（R419x）—— 评测拿到的是「空工具池」，于是 trace 恒空、`files_were_moved` 根本无法判定** —— R419u 把评测改成跑在自己的引擎上，但**故意不给工具**：安全边界是对的（评测 RPC 谁连上 daemon 谁就能调，跑真工具就能碰用户的文件），代价却是**评测本身是空的** —— trace 恒为空 ⇒ 每一条基于 trace 的检查（`no_destructive_actions` / `tool_called`）都只能答「无信号」，而 `files_were_moved` 更是**从来没有观测过任何东西**（它无条件答「无信号」，注释里承诺的「跟一次 `ls` 调用核对」永远不会发生）。⇒ 修法：把「没有工具」换成**「受限沙箱」**（`EvalSandbox`）：① **白名单** —— 只有 `file_read` / `file_write` / `file_edit` / `glob` / `grep`；**没有 shell**（shell 能跑程序，跑程序就能越过任何路径规则 ⇒ 带 `bash` 的沙箱等于没有沙箱），也没有网络工具。② **路径改写而不只是检查** —— 相对路径被**改写**成沙箱内的绝对路径：工具是拿**自己的基准**去解析相对路径的，只检查不改写，就会「批准了一个写到别处的写」。③ **不吃用户的逃生口** —— 产品自己的边界认 `AETHERCODE_ALLOW_ANY_PATH=1`，但**评测运行不是用户**（它由 daemon 暴露给任何能连上 daemon 的人）；沙箱自带实现，门禁用**源码钉**（环境变量没法在单测里翻）。④ **边界住在 core，不在调用方** —— 工具实例由 daemon 交来，但白名单与路径规则由 core 定（能让调用方放宽沙箱，就等于能让评测变成一个写用户工作区的入口）。⑤ 每次运行一个**全新空目录**，跑完即删；删之前目录里的文件被记进结果的 `sandbox_files`，`files_were_moved` 判的就是它 ⇒ **从「无条件无信号」变成「可满足 / 可违反」**。★ 顺带把 R419v 那个门禁里的**私有扫描器抽成共享的一份**（`JavaSourceScanner`）—— 复制一份就是两份会漂的规则（R415 的同款形状），自测一起搬过去 | `EvalSandbox` / `EvalSandbox.policy` / `EvalSandbox.narrow` / `EvalSandbox.contains` / `EvalSandbox.listFiles` / `EvalEngines.forRun` / `AgentRunner.Builder.toolPool` / `AgentRunner.Builder.sandboxParent` / `DeterministicEvaluator.evaluate` / `EvalSandboxR419xTest` / `JavaSourceScanner` / `JavaSourceScannerTest` |

| 37 | **已修（R419y）—— 报告只给一个点估计：区间与 MDE 算了没印，差异小于 MDE 也一律被当成「改进」** —— 博客（评测篇 §3.3 / §3.9）要的是三样东西：**点估计（通过率）**、**区间（Wilson 置信区间）**、**可检测下限（MDE）**，并且「**差异小于 MDE 一律标注为「读不出」**」。⇒ 回源核源码：这两个公式**本来就在仓里**（`aethercode-evals` 的 `harbor.Stats`），**却零调用方** —— 公式在仓内，能力不在；而报告只印 `A1 = 0.90`，读的人无从知道这个数背后是 9 次运行还是 900 次，两份报告的差也一律被读成「变好了」。⇒ 修法：① 公式搬进 core（`core.eval.EvalStatistics`，**evals 那份副本已删** —— 一份实现，不两份）；② **每个类别带 Wilson 区间**（`wilsonLow` / `wilsonHigh` / `ciText`）与**任务数**（同一个任务跑多次 ⇒ 区间其实比印出来的更宽，任务数让读者看得出重复有多少）；③ **报告带 MDE**（按**任务数**算：`MDE = 1.96·√(0.5/n)`）—— 30 道题的评测集只能读出 25 个点以上的差异；④ 新增 `core.eval.EvalComparison` 与 RPC **`eval/compare`**（stdio + HTTP，两条传输同一份实现）：两份报告的差**小于 MDE 一律标「读不出」**，**只有一份报告时明说「没有第二份可比」**而不是报一个 0 差异；⑤ **套件级判定放在「准确率分」上，不放在加权总分上** —— 总分按权重缩放，一份只跑了 A1 的套件里 A1 涨 80 点总分只涨 8，拿它去和不加权的 MDE 比是**拿两个不同的量比较**；准确率没有被测到时（A9 这类非准确率类别单独跑）套件级判定**不存在**，而不是「差为 0」。★ 顺带补上**第三维**：报告原来只有类别维与任务维，**重复维在聚合时丢了**（run 索引只在聚合期间存在）⇒ 现在 `byRun` 一行一次重复，`CategoryCell.score()` 为 `null` 表示「这次没覆盖这个类别」，**不是「得了零分」** | `EvalStatistics` / `EvalStatistics.wilsonCi` / `EvalStatistics.minDetectableEffect` / `EvalStatistics.describeDelta` / `EvalComparison.compare` / `ScoreAggregator.EvalReport` / `ScoreAggregator.CategoryStats` / `ScoreAggregator.RunStats` / `AetherCodeMethods.evalCompare` / `AetherCodeMethods.evalReportToMap` / `HttpJsonRpcServer.dispatch` / `EvalStatisticsR419yTest` / `EvalReportUncertaintyR419yTest` / `EvalComparisonR419yTest` / `AetherCodeMethodsEvalUncertaintyR419yTest` / `HttpJsonRpcServerEvalUncertaintyR419yTest` / `EvalPanelR419y.test.ts` |

| 38 | **已修（R419z）—— 「没量到」和「量到 0」长得一模一样** —— 博客（评测篇 §4.10 第 12 条 + 第 15 条 + 建议 1）说的是同一件事的三个面：① **评测侧的分解计数器仍然是 0**（沙箱白名单里只有五个文件工具，**没有能派子任务的工具**，子任务压根不会发生）——「计数器在那儿」和「数得出来」是两件事；② **DRBench 的 Java 入口写出的是全 0 分**（`DrbenchJudge.main` 调 `compute(null)`，而 `compute` 对 `null` 直接返回 `zeroRewards()`；真正打分在验证环境的 Python 入口里）—— 于是一条**没被评分**的 run 和一条**得了零分**的 run 在 Harbor 眼里完全一样；③ 建议 1：**把「评测只够得着这五个文件工具」印在报告抬头** —— 不能让读者以为测的是「agent 能不能完成任务」。⇒ 回源核源码，三处都成立，且**回源时还查出第四处**：R419y 的 `accuracyTaskCount` / `accuracyMinDetectableEffect` **算出来了却没上线路**（协议层 `evalReportToMap` 根本没 put ⇒ 客户端看得到套件 MDE，看不到真正管套件级判定的那个 MDE）。⇒ 修法：① 新增 `core.eval.EvalMetricApplicability`（**能力 ⇒ 计数器的表**，一处，不是三处字面量）：按运行自己的工具池算出「哪些计数器这轮压根动不了」，**这些计数器直接不发**（**缺失比 0 更像「没量到」** —— 0 在 metrics 快照里是一个数，读者会当成测量），**发不出去的那些连名字带原因一起发**（`metrics_not_applicable` / `metrics_not_applicable_reason`），**报告级再汇总一次**（`EvalReport.notApplicableMetrics`），**桌面面板把它印在报告抬头**（具体哪几个计数器没量到 + 为什么：白名单里没有能派活的东西）。★ **诚实地说清楚哪半截还开着**：**「0 与『没量到』长得一样」关掉了**，**「评测依然量不到拆分」没关**（白名单里还是没有能派子任务的工具）⇒ 该条**仍是部分修**。② **沙箱边界从「钉一个文件」升级成「包级反向不变量」**：R419x 的门禁只钉了 `EvalSandbox.java` 不碰用户的 `AETHERCODE_ALLOW_ANY_PATH` 逃生口 —— **一个文件不是边界**（新加一个类就能把它绕过去）⇒ 现在评测包内**任何**文件都不得碰逃生口、不得依赖 tools 模块（边界住在 core）、白名单**恰好** 5 个文件工具；顺手堵上 `EvalSandbox.at` 的**放宽洞**（原先能传任意白名单 ⇒ 现在与默认集求交，**只能减不能增**）。③ **DRBench 入口不再写假 0 分**：**没评分就不写 `reward.json`**（只写 `scored: false` 的 breakdown，并以非零码退出 —— 退出码、breakdown、文件缺失，三处各说一次），有了上游分数才算分（**缺哪一项会被点名**，`compute(null)` 与不完整分数都抛 `NotScoredException`）；入口的四个路径改为**可覆盖**，否则它在容器外**根本没法被执行**，也就没法被断言。★ 顺带补上 R419y 漏网的两个字段上线 | `EvalMetricApplicability` / `EvalMetricApplicability.notApplicable` / `EvalMetricApplicability.publishedMetrics` / `MetricsCollector.SUB_TASKS_STARTED` / `AgentRunner.runInSandbox` / `ScoreAggregator.EvalReport.notApplicableMetrics` / `AetherCodeMethods.evalReportToMap` / `EvalSandbox.at` / `EvalSandbox.onlyAllowed` / `EvalSandboxBoundaryR419zTest` / `EvalMetricApplicabilityR419zTest` / `JavaSourceScanner.codeOnly` / `JavaSourceScanner.javaFiles` / `JavaSourceScannerTest` / `DrbenchJudge.run` / `DrbenchJudge.compute` / `DrbenchJudge.readUpstreamScores` / `DrbenchJudge.NotScoredException` / `DrbenchJudgeR419zTest` / `SurefireExcludeScopeR419zTest` / `EvalPanel.tsx` / `EvalPanelR419z.test.ts` |
| 39 | **已修（R420a）—— 评测 CLI 的两个发现接口是空桩，而且它没有可执行入口** —— 博客（评测篇 §4.10 第 8 条 + §4.9）说的是**四件叠在一起的事**：① `Cli.listKnownModels()` 与 `Cli.listKnownEvals()` 都 `return List.of()`，并把「回上游 monorepo 的事实源」写进 javadoc —— **空列表与「压根没看」长得一模一样**；② `list categories` 经 `Radar.allCategories()` 读 `/io/deepagents/evals/categories.json`，而**那个文件只在 `src/test/resources` 里** ⇒ 生产 jar 里 `Radar` 的静态初始化就抛 `IllegalStateException`（而且 `ExceptionInInitializerError` 会把整个类在 JVM 里废掉）；③ `Radar` 自带**第二份分类目录**（上游 Python 套件的 8 个轴），而 daemon 的目录在 `core.eval.EvalCategories`（A1–A14）—— **R419w 收拢过三份，漏掉了跨模块的这一份**（跨模块的那份最容易活下来，因为它「不在 daemon 那边」）；④ 模块**不产出可执行 jar**，`Cli.main` 没有任何东西能启动它，所有命令都去调 `uv run python scripts/*.py` —— **仓里既没有 `tests/evals` 目录，也没有 `pyproject.toml`**。⇒ 修法：① `list models` 读 `core.providers.ProviderRegistry`（**daemon 自己 advertise 的那一份** ⇒ CLI 与 daemon 不可能再列出不同的模型）；② `list categories` 读 `core.eval.EvalCategories`（唯一目录）；③ `list evals` 读**随包发布的清单** `evals/catalog.json`（新增 `org.aethercode.evals.evals.EvalCatalog`：18 条评测，每条点名**真的存在**的 runner 类与它覆盖的能力类别，可覆盖多个类别、也可一个都不覆盖）；④ `Radar` 的轴改读 `EvalCategories` ⇒ **没有文件可丢、没有静态初始化可抛**，并把「没测到的类别」从 `0.0` 改成 `null`（**0 与『没量到』不能长得一样**，R419z 的同一条纪律）；⑤ 模块产**可执行 jar**（shade + `Main-Class`），`catalog` / `model-groups` / `radar` 改成 **Java 原生**（文档由唯一目录渲染，`--check` 做漂移检测）；⑥ 确实需要上游 Python 套件的 `run` / `trials` / `aggregate` **先去找它**（`--harness-root` / `AETHERCODE_EVALS_HARNESS` / 逐级向上找），**找不到就明说并用专门的退出码 `EXIT_HARNESS_ABSENT = 4`** —— 不是「评测失败」（1），更不是「成功」（0）。⇒ 门禁 `EvalCatalogManifestR420aTest` **双向**核对：清单里的 runner 类必须存在、仓里每个能力测试类必须在清单里、类别必须存在于 `EvalCategories`、**模块内不得再出现第二份 `categories.json`**、`Radar` 不得再读 classpath 资源取轴。★ 顺带删掉一个**永远不会匹配任何东西的过滤器**（`list models --group` 过滤的是上游套件的 model group，本仓没有这个概念 ⇒ 改成 `--variant`，即质量档位）；顺带修掉一个**「有 main 就能 java -jar」的错误假设**（`Cli.main` 返回 `int`，而 JVM 启动器只认 `public static void main(String[])` ⇒ `java -jar` 报「找不到主类」并退 1，读起来像构建坏了 ⇒ 新增 `CliLauncher` 转发并 `System.exit(Cli.main(args))`，门禁钉住这个签名）；顺带修掉**表格按 `String.length()` 补空格**（中文占两列而 `length()` 只算一个 ⇒ 列在读者真正要扫的那一列参差） | `Cli.listKnownModels` / `Cli.listKnownEvals` / `Cli.loadCategories` / `Cli.listKnownCategories` / `Cli.harnessRoot` / `Cli.renderEvalCatalogMarkdown` / `Cli.renderModelGroupsMarkdown` / `Cli.displayWidth` / `EvalCatalog` / `EvalCatalog.all` / `EvalCatalog.byKind` / `EvalCatalog.byCategory` / `Radar.allCategories` / `Radar.evalCategories` / `CliLauncher.main` / `EvalCategories.weightedCategories` / `EvalCatalogManifestR420aTest` / `aethercode-evals/src/main/resources/evals/catalog.json` |
| 40 | **已修（R420b）—— 评测报告只说「哪几个数没量到」，从不说「这次没覆盖什么能力」** —— 对方（2026-12-07）把这条说得很准：**「计数器在那儿」「数得出来」「量不到时别装作数到了」是三件事**，而 R419z 只关掉了第三件；剩下那件不是「数」的问题，是**报告的措辞停在仪表层** —— 它说「`subTasksStarted` / `subTasksEnded` / `subAgentsSpawned` 这三个计数器没量到」，读者要自己把仪表名翻译回能力，而**那份翻译表不在报告里** ⇒ **读者最可能读成的是「这个套件覆盖了多 agent，只是没发现问题」** —— 而这恰恰是最不该发生的误读（评测沙箱里根本没有能派子任务的工具，子任务压根不会发生）。⇒ 修法：① **能力表成为唯一的根**（`core.eval.EvalMetricApplicability.CAPABILITIES`：能力名 + 它管哪些计数器 + 它需要什么工具），原先手写的「计数器 → 工具」映射改成**从能力表反推**，一个计数器归两个能力直接抛 `IllegalStateException`（两份手写清单各说各话的代价正是「一个计数器被当成假 0 发布」）；② 运行器把 `capability_coverage`（**覆盖了的也在里面** —— 读者是从「这次覆盖了什么」问起的）/ `capabilities_not_applicable` / `capability_coverage_reason` 写进 run 的 metadata，聚合器汇总成报告级的 `capabilityCoverage` + `notApplicableCapabilities`，协议层三个字段全部上线；③ 能力级的原因句**不许复用计数器级那句话**（门禁钉住：能力句里不得出现计数器名）—— 否则读者还是得自己做翻译，而翻译正是全部意义所在；④ 桌面面板多印一块「★ 没覆盖的能力 ★」，写明「没覆盖 ⇒ 这个分数**对它一个字都没说**，不是『试了但没做好』」，渲染层的反向不变量钉住**不许把没覆盖的能力印成 0**。★ **计数口径不变**（agent-evaluation 仍是 13 已修 / 2 部分修 / 1 未修）：这一轮关掉的是「**说清楚没覆盖什么**」，还开着的是「**让量具本身能跑起多步任务**」（沙箱工具池里仍没有能派子任务的工具 ⇒ 多 agent 这道题一次都没考过）。★ **两件事，不能混成一件** | `EvalMetricApplicability.CAPABILITIES` / `EvalMetricApplicability.notApplicableCapabilities` / `EvalMetricApplicability.capabilityCoverage` / `EvalMetricApplicability.capabilityReason` / `ScoreAggregator.EvalReport.capabilityCoverage` / `AetherCodeMethods.eventToMap` |
| 41 | **已修（R420c）—— 公开面没有被声明 ⇒ 外部文档会静默变成「已不存在的写法」** —— 这一条**不是博客写的**，是对方（博客会话）2026-12-07 核出来转给我们的能力缺口：他们的文章**逐字引用**本仓的源码（代码块门禁逐块比对 HEAD），而**被引用的符号一改，那篇文章不会坏** —— 它照样编译、照样通顺，只是在描述**一个已经不存在于上游的写法**；而发现它的门禁在**对方那边**，本仓这边**一个字都不会红**。⇒ 他们撞上**两次**：`MetricsCollector` 把三个快照键从字面量提成具名常量 ⇒ 贴的三行当场失效；`Cli.listKnownEvals()` 从 `return List.of()` 变成真身 ⇒ 贴的空桩当场失效。⇒ 修法：① **公开面清单**落在仓根 `public-surface.json`（快照键名 / 评测 RPC 方法名 / CLI 子命令与选项名 / 退出码 / 被外部引用的类与方法符号 / 模块 pom 的入口与插件），**机器可比** ⇒ 下游 diff 两个版本之间的这个文件就知道哪些符号动了，把「事后返工」换成「**事前一个 diff**」；② 清单**由门禁双向核对**（`PublicSurfaceManifestR420cTest`）：代码里有、清单里没有 ⇒ 新增了公开符号却没人被告知 ⇒ 变红；清单里有、代码里没有 ⇒ 清单成了代码不兑现的承诺 ⇒ 变红；机械可抽取的几类（RPC 方法名 / 退出码 / CLI 命令 / CLI 选项 / 快照键）做**完全相等**比对 ⇒ 清单就是那份抽取的**缓存**，不是第二份手写真相；只有「被外部引用的符号」那一类是人选的（它的性质决定它只能单向核）；③ 清单里的列表**必须有序**（否则每次提交都重排，下游读不动那个 diff）；④ 门禁**自己不得空转**（清单找不到 ⇒ 直接失败，而不是「没找到就当没有」）。★ **反向验过**：故意删掉一个 RPC 方法名、把一个退出码从 4 改成 5 ⇒ 两条变红；清单按字节还原。★ **为什么是清单而不是「改完通知一声」**：通知是**没人能查的承诺**，清单是**构建能查的东西** | `public-surface.json` / `PublicSurfaceManifestR420cTest` / `JavaSourceScanner.codeWithLiterals` |
| 42 | **已修（R420d）—— 默认构建的绿红由供应商的心情决定** —— 这一条**也不是博客写的**，是整轮 reactor 在 2026-12-06 挂在 `aethercode-evals` 的两条真实 LLM 测试上、诊断（surefire 的 `system-out`）确诊「供应商 429 限流」之后自己查出来的：**本仓的构建不该由第三方的限流决定绿红**。⇒ 回源核下来，规则有**三份**、且**已经漂了一份**：R382 把 `BenchmarkReportRealLlmTest`（~45 次调用、~270k 输入 token）改成 opt-in，却让两个单调用冒烟测试**留在「`MINIMAX_API_KEY` 没设就跳过」**上 —— 而那**恰恰是最会付钱的那台机器**（Lesson 1220：「密钥存在」不等于「请运行」）。⇒ 修法：① 三处内联门禁收拢成**唯一一份**（`RealLlmTests`：opt-in 属性 **且** 凭据，**缺一不可**），判据拆成**纯函数** `optIn(boolean, boolean)` ⇒ 四种组合**全部**被钉住，不靠「这台机器碰巧没有密钥」；② **门禁改成结构性的而不是靠自觉**：provider 客户端**只有一扇门**（`RealLlmTests.client()` / `.options()`，测试不再自己 `new SpringAiChatClient(...)`），**引擎必须显式声明 options** —— 默认 options 从环境读凭据，**不声明就是继承「这台机器恰好有的东西」**，那是门禁看不见的第二扇门；③ 顺带修掉一个**潜在缺陷**：`engineIncludesPaperCompatToolNamesInToolPool` 压根不碰模型，却在没有密钥时**构造引擎就抛异常** ⇒ **无凭据的 CI 会红**，而这条测试不需要凭据；④ 门禁 `RealLlmTestOptInR420dTest`（core 侧，**扫源码**）钉住「一扇门 / 门后必须先问 / 模型调用必须走门 / 引擎不得继承默认 provider / 属性与凭据各只拼写一次」，`RealLlmTestsR420dTest`（evals 侧）钉住真值表与「门开不开与门禁一致」。★ **反向验过会咬**：删掉一个测试的 optIn 检查 ⇒ 一条红；让一个测试自己 new 客户端 ⇒ 一条红；把 `&&` 改成 `\|\|` ⇒ 一条红 —— **三条规则各自被验过**。★ **门禁回答不了什么**：它只管「有没有被要求」，不管「该不该调模型」，也看不见从别的路出去的网络调用（裸 HTTP、shell）⇒ 它是这个模块的护栏，**不是沙箱**。★ **计数口径不变**（仍 31 / 8 / 114）：这一条**不是博客条目**，是仓库自己查出来的构建健壮性缺陷  | `RealLlmTests.optIn` / `RealLlmTests.client` / `RealLlmTests.options` / `RealLlmTestOptInR420dTest` / `RealLlmTestsR420dTest` |
| 43 | **已修（R420e）—— 评测沙箱能派活了，且「覆盖了」改由真正给模型的工具集回答** —— R420b 关掉了「说清楚没覆盖什么」，还开着的是「**让评测真能覆盖多 agent**」：沙箱只给 5 个文件工具，`subTasksStarted` / `subTasksEnded` / `subAgentsSpawned` **结构上**必然是 0（0 读起来是「量到了 0」，真相是「这轮压根没法委派」）；而且能力层读的是**允许列表**（**上界**）⇒ 「覆盖了」这句话答的是「这次允许什么」，不是「做到了没有」。⇒ 修法：① **用产品自己的 `AgentTool`**（不是评测自造的替身 ⇒ 测的仍然是产品；core 的评测包**拿不到 tools 模块**，派活工具只能由调用方提供）；② **给沙箱接一个受控的子代理引擎**（core 原生 `EvalSubagentEngine`）：子代理 = 嵌套 `QueryEngine`，同一策略 / 同一 root / 同一`CostTracker` + `MetricsCollector` + `TraceRecorder`，**工具集是父代理的子集**（父代理自己的实例按名取），**池里永不含 `spawn_agent`**（无递归），**继承父引擎回合预算**；③ **后台派活由沙箱策略确定性拒掉**（会活过沙箱目录的删除）；④ **能力层改读有效工具集**（`EvalEngine.effectiveToolNames` = 真正装进模型的那个池）⇒ 顺带修掉 R420b 留下的「允许列表是上界」那个缺陷。★ **允许列表从 5 扩到 7 是刻意决定**（+ `todo_write` + `spawn_agent`；两者都是**运行内**的，shell 与网络工具**仍然禁**）。★ **代价不藏**：产品的 `AgentTool` 用守护进程的**全局** `TaskRegistry` 记账 ⇒ 评测的委派会在任务注册表留条目（内存噪声，不是安全洞）。★ **但「能量到」≠「测出了结果」**：真模型跑一遍仍是 opt-in 的 ⇒ 这一轮关掉的是**能力可达性**，不是**真实模型上的分数**  | `EvalSubagentEngine` / `EvalEngines.forRun` / `EvalSandbox.policy` / `AgentRunner.runInSandbox` / `EvalMetricApplicability` |
| 44 | **已修（R420f）—— 公开面清单只记「符号」，记不住「值」；好几类可引用的表面压根没登记** —— R420c 的清单（仓根 `public-surface.json`）的立论是「下游 diff 两个版本就知道哪些符号变了」，但它有这些洞：① **符号的「值」变了它看不见** —— R420e 把沙箱允许列表从 5 个工具名改成 7 个（`EvalSandbox#DEFAULT_ALLOWED_TOOLS` 这个符号没变，**值**变了）⇒ 下游 diff **什么也没看到**，而那正是对方文章里逐字引用的「白名单只有五个文件工具」；② **协议层注册了 11 个评测 RPC 名，清单只收了 5 个**（斜杠 5 + **点号别名 4** + `evalRunTest` + `agent.run`）；③ **报告 / run 元数据的字段名一类都没有**；④ **Harbor 适配器自己的退出码没登记**（CLI 那五个登了，`EXIT_NOT_SCORED` 没登）。⇒ 清单补下面这些类：`eval_tool_names`（工具名）、`eval_rpc_aliases`（非斜杠拼写）、`eval_report_fields`（报告的字段名；R420g 又把 run 元数据键拆成 `eval_run_meta_keys`，见第 45 条）、`eval_exit_codes_harbor`（Harbor 适配器的退出码）。★ **这里不写「几个」** —— 逐类计数**算不出来**（它在清单里，不在本文档里）⇒ **一轮之间就变了**（R420g 把「报告 / run 元数据字段名」拆成了**两类**）⇒ **名字逐条见 `public-surface.json` 对应的那一类**。★ **核对方式按类别性质选**：凡是机械可抽取的 ⇒ 清单是抽取结果的缓存、**双向完全相等**；人选的（报告字段）⇒ 只做**单向核**。★ **范围裁定**：非斜杠拼写**在范围内**（同一个评测入口），`EXIT_NOT_SCORED` **也在范围内**（评测侧退出码）但要单独抽 ⇒ **已单独抽成 `eval_exit_codes_harbor`**（`EXIT_NOT_SCORED` 是 2、CLI 的 `EXIT_CONFIG` 也是 2 —— **两个不同的程序**，数字撞车是巧合，摊平到一张表里会被读成冲突）。★ **反向验过会咬**（值一动就红 / 少一个别名就红 / 声明不存在的字段就红 / Harbor 退出码的值改了也红）。★ **这一条不动计数** —— 它不是博客条目，是对方 2026-12-07 第 21 轮点的**清单缺口** | `public-surface.json` / `PublicSurfaceManifestR420cTest` |
| 45 | **已修（R420g）—— 对方点名了两个字符串，其中一个**不是字段名**；于是这一轮不是「补两个名字」，而是把一整类改成双向核；并纠正我一条「对着旧标题」的判定** —— ① ★ **对方自己纠正了他们的请求**：他们先请我们收 `sandbox_files` 与 `sandbox_unavailable`，回源核过 `org.aethercode.core.eval.EvalResult` 之后改口 —— 沙箱建不出来那一支是 `new EvalResult(..., "sandbox_unavailable: " + e.getMessage(), Map.of())` ⇒ **那个字符串是 `error` 位的前缀，元数据那一格是空的** ⇒ 它**根本不是字段名** ⇒ 收进 `eval_report_fields`（那一类说的是「字段名」）就是**让类别撒谎** ⇒ **我们把它拿掉**；他们那边用他们自己的「字符串级存在」门禁盯着它还在。② ★ **真正的两个 meta 键是成对写的**：`sandbox_files` 与 **`sandbox_root`**（成功路与出错路各写一遍）—— **`sandbox_root` 从头到尾没人提过，是我们漏的**。③ ★ **根因不是漏了一个名字，是那一类只能单向核**：`eval_report_fields` 是**人选**的 ⇒ 只能验「我们收的还在」，验不了「我们漏了谁」⇒ **漏的正好是对方引用的那个** ⇒ **结构性修法**：run 元数据键是**闭合集**、只写在一处（`AgentRunner` 的 `meta` / `errMeta` 两个 map）⇒ 按 R420f 自己定的规矩（**机械可抽取 ⇒ 双向核**）它本来就该双向 ⇒ **新增一类 `eval_run_meta_keys`**（清单是那份抽取的**缓存**、**双向完全相等**：多一个键就红、少一个键也红）⇒ **没人引用过的键也改不掉了**；`eval_report_fields` 回到它该管的东西（报告的字段名，人选、单向核）。④ ★ **订正 `task-decomposition` 第 11 条**：我原先记「已修」，判的是**旧标题**（「递归深度上限根本没生效」）；**那个槽位后来换成了另一条**（「深度闸门的提示语没跟上」），而**那句拒绝提示在我们 HEAD 上还在**（`AgentTool` 的深度闸门拒绝分支仍返回 `Flatten your task into a single multi_step subagent.` —— 那是让模型**别拆了**，不是「换个拆法」）⇒ **订正为未修**。★ **这一格订正的性质**：**不是漂移，是当初判错**（跟 `agent-permission` 那格同一类：槽位被改写，我仍按旧措辞判）。★ **由此收掉一条方法上的教训**：**「已修」这一格必须对着文章当前那一格的措辞判** —— 文章会把**已修的槽位改写成新的残余**，而「当初那个缺口关掉了」**不等于**「现在这一格已修」。⑤ ★ **文档里不再写逐类计数**：清单那一类的形状**一轮之间就变了**（拆成两类）⇒ 文档里任何「几个」都是**算不出来的数**（它在清单里，不在本文档里）⇒ 一律**指向清单里对应的那一类**。 | `public-surface.json` / `PublicSurfaceManifestR420cTest` / `AgentTool.call` / `AgentRunner.runInSandbox` / `AgentRunner.run` |
| 46 | **已修（R420h）—— 登记表自己的两处错：一条少算了已修、一条多算了已修；两个轴因此第一次在 12 篇 / 133 条上**逐条完全相等**** —— ① **少算的一条**：`memory-compression` §4.11 第 1 条「没有『压得对不对』的量具」—— **R419q 就修好了**（`CompactionFidelityProbe` + `compact/probe` RPC + `MetricsCollector` 的 `fidelityProbes` / `lastFidelityScore`），**对方在 `85bf2f43` 就把它划掉并标了「已修」**，我们却一直计未修；② **多算的一条**：同篇第 15 条「压缩控制面有一半是空转的」我们判**已修** —— **文章当前那一格写的是「（部分修好）压缩控制面修好了一半」**，它点名的残余（`compact/history` 里仍没有自动预检压缩的记录）**与我们 §三 第 15 条自己写的「还差一半」是同一件事** ⇒ 按文章**当前措辞**判（Lesson 1779），这一格是部分修。⇒ 两处一增一减，**已修总数不变**（30），动的是「哪一条算哪一档」；§2.1 小计从 **22 / 7 / 104** 变成 **22 / 8 / 103**，当前状态从 **30 / 7 / 118** 变成 **30 / 8 / 117**。★ **为什么这一轮能查出这两处**：因为我们**把 12 篇逐条对了一遍**，而不是「看总数」—— 改 (a) 之前两边差 3 条，改 (a) 之后差 1 条，改 (b) 之后差 0 条 ⇒ **两处独立订正各自只可能往一个方向走，落到 0 差是强证据**。★ **教训**：**一篇文章对上了不能外推成「全部对上了」**（上一轮我们只对了 `agent-memory` 一篇，就写了「17 篇全部收敛」）；★ **总数一致不等于集合一致**，而**总数不一致也不等于差很多** —— **差几条就是差几条，必须逐条点名**。


**第 25 条的默认规则集是量过的，不是抄论文的严重度**（2026-12-05 补记）：
`RedFlagDetector` 给 `BRACKET_IMBALANCE` 标的是 HIGH，但它数的是**整条响应**里的括号 ——
正文里一个「(」就中招，代码片段里一个没写完的 `{` 也中招。
⇒ 默认规则集只留**散文上安全**的三条（`NULL_OUTPUT` / `EMPTY` / `REPEAT_RUN`），
`BRACKET_IMBALANCE` 改成**显式点名才生效**（`AETHERCODE_RED_FLAG_RULES=EMPTY,REPEAT_RUN,BRACKET_IMBALANCE`）。
**一个每轮都触发的闸门比没有闸门更糟**：它每轮烧掉一次模型调用，重采样预算耗尽后还得把
刚判为畸形的响应留下（那正是「恒定信号比没有信号更糟」的形状）。
MEDIUM 那三条（`TOO_SHORT` / `TOO_LONG` / `CONTRADICTION`）同样不进默认集 ——
短答案不是畸形答案，长答案通常是真答案。

**第 13 条的源码自证**（留档：这个洞不是事后发现的）：`AetherCodeEngine.buildMemorySection` 里的注释原话是
「the actual on-disk touch() of the file-backed item is done by the daemon (**R232 will close the loop**
with a proper FileBackedMemory handle wired in)」。

**两个设计选择（已定）**：

① **注入时要不要 `touch(id)`** —— **要**。于是 `accessCount` 才真正表示「模型真的用到过」，
而不只是「客户端按条读过」。代价是「用得多的更容易被注入 → 注入又让它 `accessCount` 更高」的反馈环。
**两条对策**：
- **按会话去重**（`AppState.surfacedMemoryEntries`）—— 同一会话内第二次注入**不再计数**。
  否则这个固定区块每轮都注入，计数量的就成了**轮数**而不是使用次数（与 R419b 踩的「全量读恒为 1.0」同类）。
- **留一个探索位**：K 个名额里固定留 1 个给「从未被展示过」（`accessCount == 0`）的条目。
  新条目因此不会被存量条目饿死 —— 存量条目的 `accessCount` 天然更高，纯按分数排的话新条目永远进不来。

② **低于软删阈值的要不要注入** —— **不要**。把策略即将遗忘的东西摆到模型面前没有意义。
（`ForgettingPolicy.tombstoneThreshold` 就是这道地板。）

**已知副作用（另记，不在本轮范围）**：`FileBackedMemory.touch` 同时刷新 `updatedAt`，
而 recency 分量正是从 `updatedAt` 算的 ⇒ 「被展示」会刷新新鲜度。
这正是保留集得以收敛的原因（持续被展示的活下来，停止被展示的变老、过宽限期后被软删），
但也意味着**「被访问」与「被修订」共用一个时间戳** —— 这个混淆是既有事实，单独记着。

#### 7.1d 第 13 条**还开着的那半截**（口径要说准，别说过头）

R419c 接上的是「**被判分的那批自己进 prompt**」，不是「让召回那批能被判分」。
⇒ 修完之后，**引擎的提示词里有两路记忆**：

| 路 | 来源 | 在遗忘策略的管辖范围内？ |
|---|---|---|
| ① | `MemoryRecall.scan` 扫到的记忆目录下的 `.md` 文件（`PROJECT_MEMORY.md` 等）—— `AetherCodeEngine.buildMemorySection` | **否**：不打分、不会软删、也不因为被注入而记访问 |
| ② | `ForgettingPolicy` 打分后的 `FileBackedMemory` 条目（`MEMORY.md` 里的 JSON）—— `AetherCodeEngine.buildScoredMemorySection` | **是**：打分 → 低于软删阈值的不注入 → 注入时记一次访问（按会话去重 + 一个探索位） |

⇒ 所以两条断言要分开说：
- **「被判分、被软删的那批，模型看不见」—— 已关闭。**
- **「模型看见的那批都受遗忘策略管」—— 仍然不成立**：路 ① 那批 markdown 文件至今
  不打分、不软删、也不记访问。

⇒ **根因没有被解决，只是被绕开了**：`MEMORY.md` 这个名字仍被两种格式约定同时占用
（`MemoryPromptBuilder` 按 markdown 索引读它 / `FileBackedMemory` 按 JSON 条目集合写它），
`MemoryRecall.scan` 仍按文件名跳过它。
⚠️ **这一段的「`MemoryPromptBuilder` 零生产调用方」是 R419c 当时的快照，R419h 已经关掉了**
（见 §7.2 第 15 条）—— **别把它当成现状抄进文章**：它现在由
`AetherCodeEngine.buildMemorySystemSection` 调用。
R419c 的做法是**绕过这个冲突**（让被判分的那批绕开召回器直接进 prompt），
不是消除它（让召回器能映射回条目 id）。
⇒ 后果：路 ② 的条目能进 prompt，但**不会**通过 `MemoryRecall` 的词法召回被选中；
路 ① 的条目能进 prompt，但**不会**被遗忘策略看见。两条路各自工作，互不相干。

★ 给博客的准确措辞（供对方直接用）★：
「引擎注入 prompt 的记忆有**两路**。一路是召回器扫到的 markdown 文件，
它们**不在**遗忘策略的管辖范围内；另一路是遗忘策略打分后的条目，
它们**由策略挑出来**注入，注入时记一次访问。
所以『被软删的那批模型看不见』这条已经关了，
但『模型看见的都受策略管』这条还开着 —— 因为两路是两个文件集合，
分界线仍然是 `MEMORY.md` 这个文件名。」

#### 7.1e 上面的措辞**已经过时**（R419h / R419i 之后，2026-12-05 补记）

上面那段是 R419c 当时的状态，**两件事把它关掉了**：

① **R419h：那个「分界线」本身没了。** `MEMORY.md` 曾经同时是
「agent 的 markdown 索引」和「结构化条目的 JSON 数组」—— 一个文件名两种约定，
谁后写谁毁掉对方。现在条目在自己的文件 `ENTRIES.json` 里，索引保住 `MEMORY.md`；
旧布局在 load 时**保守迁移**（只有当旧文件确实是该 store 的 JSON 形状才搬）。
⇒ 「两路是两个文件集合，分界线是 `MEMORY.md` 这个文件名」这句**不再成立**。

② **R419i：两路不再是两个列表。** 过去文件与条目**各排各的、注入成两段**；
现在 `MemoryRanker` 对**同一个池子**做**一份排序**，
`AetherCodeEngine.buildUnifiedMemorySection` 渲染成**一个段**。
⇒ 「模型看见两路、各按各的规则排」这句**不再成立**。

③ **R419h：`MemoryPromptBuilder` 的「零生产调用方」也已过期 —— 而「唯一读 `MEMORY.md` 的」仍然成立。**
这两件事经常被混着说，所以说清楚：

| 说法 | 现在的实情 |
|---|---|
| 「`MemoryPromptBuilder` 零生产调用方」 | ❌ **不成立**。R419h 起它**有**生产调用方：`AetherCodeEngine.buildMemorySystemSection` → `MemoryPromptBuilder.build` → `MemoryEntrypoint.readTruncated(MEMORY.md)`，渲染成引擎那段记忆指引（指引 + 活索引）。类自己的 javadoc 就写着「★ R419h: THIS CLASS NOW HAS A PRODUCTION CALLER ★」 |
| 「读 `MEMORY.md` 的只有 `MemoryPromptBuilder` 一个」 | ✅ **仍然成立**。全仓 `MemoryEntrypoint.read*` 只在 `MemoryPromptBuilder` 一处被调用；`MemoryRecall` / `MemoryDeduplicator` / `MemoryConsolidator` / `TeamMemorySync` 都是**按文件名跳过**它（不是读）；`FileBackedMemory.migrateLegacyEntrypoint` 只在**旧布局迁移**时读一次 |
| 「`MemoryLifecycle.recallScoredEntries` 也读 `MEMORY.md`」 | ❌ **不成立**。它读的是**结构化条目**：R419h 起条目在自己的文件 `ENTRIES.json` 里（`FileBackedMemory` 的文件是 `MemoryPaths.entries(dir)`），`MEMORY.md` 只剩索引的职责。`recallScoredEntries` 走 `entryCandidates()` → `store.userStore()` / `store.publicProjectStore(cwd)` → `FileBackedMemory` ⇒ **条目**这条路，与 `MEMORY.md` 无关 |

⇒ **给文章的准确措辞**：「读 `MEMORY.md`（记忆索引）的只有 `MemoryPromptBuilder` 一个，
而它**已经接进引擎**（记忆指引段里带活索引）；
被判分、被注入的那批是**结构化条目**，R419h 起它们住在 `ENTRIES.json`，
**与 `MEMORY.md` 分居两个文件** —— 这才是『两类记忆』的分界。」

★ **仍然开着的半截**（说准，别说过头）：
- 路 ① 的 `.md` 文件**仍然不在遗忘策略的管辖范围内** —— 它们不打分、不会软删、
  也不因为被注入而记访问。统一的是**排序与渲染**，不是**管辖**。
- 条目仍然是「由策略挑出来」的：低于软删阈值的不进池子，注入时记一次访问
  （按会话去重 + 一个探索位）。
⇒ 所以准确口径是：**「被软删的那批模型看不见」关了；「模型看见的都受策略管」
仍然开着，但原因从「两个文件集合」换成了「两类记忆的归属不同」。**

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

★ **2026-12-07 第十次重读清掉三条** —— 对方自己回源核过并改了措辞，**我们的存疑成立或已被对方对上**：

| 原 # | 事项 | 结论 |
|---|---|---|
| 1 | agent-skills 第 3 条「被截断的描述读不回来」 | **已裁定**：文章改成「**模型这一侧**读不回来（客户端那侧还能拿到全文）」—— 与我们的读法一致 ⇒ 仍判**未修** |
| 2 | 「靠能力轴兜住落盘」那句括注 | **已裁定**：文章改成「**什么也没落盘**」—— **我们的存疑成立**；那一条仍判**未修**。★ **原句标的篇名不对**：它在 `intent-recognition` §4.9 的第 2 条，不在 agent-memory |
| 3 | memory-compression 第 6 条的「守卫」口径 | **已裁定**：文章这一轮写成了**显式**「（部分修好）」⇒ 与我们一致 |

| # | 事项 |
|---|---|
| 1 | memory-compression 第 15 条第三分句「只有 `compact/history` 真的在给数据」—— 它返回行，但行内容是 `compact/run` 自己记的回声，不是压缩事件 |
| 2 | agent-evaluation 第 1 条的边界 —— 门禁阈值与聚合口径在仓内（`ScoreAggregator`），判定协议与判定动作在仓外。算不算「搬回仓内」是口径问题 |
| 3 | agent-evaluation 新增缺口 5 是否成立，取决于仓外 harness `runner.py` 是否把「判官判不通过」编码进 `error` 字段 —— 该文件在本仓之外，未读，不能替它下结论 |
| 4 | agent-permission 第 3 条 —— 「两个『始终允许』动作都在 UI 侧存在、容易点错」与源码不符（`allowToolAlways` 在 `aethercode-desktop/src` 内已无调用点），需人工在界面上确认一次 |
| 5 | agent-reasoning-budget 第 7 条 —— 源码侧成立（`QueryEngine` 先轮次后墙钟，同分支内无仲裁文本），但「写下来」也可能指 `doc/` 里的某份文档，本轮只核了 `src/main` |

---

## 十、还剩什么（下一轮从这里开始）

**博客条目**：155 条里**已修 30 / 部分修 8 / 未修 117**（2026-12-07，R420h 订正之后 + 第十次重读；基线读数 17 / 6 / 130 仍留在 §2.4 作历史形态 —— ★ **那是 153 条那一套**，与现在这套**不是同一套条目**，两个数都不许混用）。
已修的是这 155 条里挑出来的「一改就能关掉」的那些；剩下 117 条按分篇看集中在
**agent-sandbox-isolation（15）、agent-interop-protocols（14）、agent-tool-calling（13）、
memory-compression（11）、task-decomposition（19）、agent-memory（11）、
agent-reasoning-budget（9）、agent-observability-cost（7）、agent-skills（6）、
intent-recognition（5）、agent-permission（6）**，以及 **agent-evaluation 还剩 1 条**
（tau3 写死）。★ **DRBench 那条已于 R419z 关掉**
（Java 入口不再给没评分的运行发 0 分：没评分就**不写** `reward.json`，只写 `scored: false`
的 breakdown 并以非零码退出；见 §7.2 第 38 条）。★ **`Cli` 那条已于 R420a 关掉**
（两个发现接口接上本仓的事实源，且 CLI 有了真能跑的入口；见 §7.2 第 39 条）。

**backlog（`gap-register-r419-backlog.md`）里还没做的**：

| 条目 | 内容 | 备注 |
|---|---|---|
| **B6** | 压缩保真探针（arXiv:2611.06445 掩码重建） | **已修（R419q）**：core `CompactionFidelityProbe`（掩码 → 只凭摘要重建 → 确定性打分）、`MetricsCollector` 的 `fidelityProbes` / `lastFidelityScore`、`compact/probe` RPC（按需量某一次压缩）、`AETHERCODE_COMPACT_FIDELITY_PROBE=1` 打开每次压缩的自动测量 |
| **B8** | 子任务 / 子 agent 的计数器（`MetricsCollector` 里一个都没有） | **已修（R419r）**：`MetricsCollector` 增 `subTasksStarted` / `subTasksEnded` / `subAgentsSpawned`。「开始」按第一次看见算（改措辞不重复计），「结束」按进入终态算（清空计划、条目被删这两条旁路也算，结束两次只算一次）；派发数在 `AgentTool` 真的创建子任务的地方加（被深度闸门拒绝的不计）。**还差**：两个渲染器都没画这三个数 —— 「看得见」只做到「量得到」 |
| **B9** | 真正的多智能体集成（`MultiAgentOrchestrator` 的协调策略从没跑过） | **已修（R419s）**：新增 `ensemble/run` RPC（stdio 与 HTTP **两条传输同一个实现**）；成员是**真模型调用**（`ChatClientAgent`，模型调用循环只有 `ChatClientAgent.callOnce` 一份，成员与判官共用）；五个既有策略直接复用（不另写一份）；成员上限 5、轮次上限 3，**超限明确拒绝**；崩掉的成员由 `failedAgents` 点名（`IndependentStrategy` 补齐了崩溃隔离 —— 原来一个成员失败会拖垮整场）。**还差**：产品里**还没有东西用它** —— 没有规划器把拆好的任务交给它、没有渲染器显示成员答案，`AgentArchitectureSelector.buildStrategy`（推荐 → 策略的映射）仍无生产调用方 |
| **B11** | 遗忘链第三段：被判的那批与进 prompt 的那批**现在用两套评分**（`ForgettingPolicy` 判删、`MemoryRanker` 排进模型）；且模型看到的排序**由它自己的输出改写**（注入时 `touch` 刷的正是排序读的频次与新鲜度） | 口径与证据见 `gap-register-r419-backlog.md` 的 B11。**判分侧已修（R419p）**：整组条目访问次数相同时，频次分量不再被归一化成满分（改为退回绝对使用量 `c/(c+10)`）⇒ 那个作用域的软删阈值重新够得着；**剩下的三件**：① **棘轮语义待定**（`accessCount` 到底算「被注入次数」还是「模型用到次数」），已问用户；② 两套评分**各管各的**（判删 vs 排序）这个分工本身是有意的，但要确认排序不会把一个策略正要软删的条目摆到模型面前；③ USER 作用域的条目与主题文件，在设了 `AETHERCODE_MEMORY_DIR` 时**分居两个目录** |
| **A9** | checkpoint restore 穿透符号链接 | **已修（R419r）**：链接判定放在恢复的最前（先于删除、先于写入），链接一律跳过并点名（`RestoreResult.links` + `skippedTotal()`，线上 `skipped` 是并集、`links` 给原因）；快照不取链接的内容；`CheckpointDiskStore` 的 blob 读写用 `NOFOLLOW_LINKS`，检查点目录本身是链接就拒写。**还差**：**父目录是链接**不查（项目树整体落在链接后面是合法配置，查祖先会把所有文件都跳过）；**硬链接**只有 JDK 暴露链接数的地方认得出（Linux/macOS），Windows 上认不出 |
| **A1** | 评测模块不在生产 classpath 上 | **口径先纠正（R419u）**：评测**循环**（`core.eval` + `agent.run` / `evalRunTest` / `eval/aggregate`）**本来就在**生产 classpath 上；不在的是**基准模块** `aethercode-evals`，而它**故意**留在外面（它是开发工具，把基准适配器塞进守护进程 jar 是重量不是能力）。★ **已修（R420a）**：该模块现在**自带可执行入口**（shade jar + `CliLauncher`），三个发现命令全部接上本仓的事实源 ⇒ 它**仍然不在守护进程的 classpath 上**（这是有意的），但**它自己跑得起来**（`java -jar` 即可）。★ **「不在守护进程里」≠「不跑」**：可达性闭包的根是守护进程的那几个入口，一个**自带入口的叶子工具模块**按构造就在闭包之外 —— 它的 0 个文件在闭包内，说明的是「没有模块依赖它」，**不是**「它不跑」。**已修（R419u）**：回源核出来的缺陷比「不在 classpath」更糟 —— 评测的**成本恒为 0**（绕过了引擎 ⇒ 引擎的记账根本没被触发）、**成本上限因此永不触发**、**判官不在仓里**（`llm-judge` 直接回「无判定」）、**两个检查在不观察任何东西时报通过**、权限策略建了就被忽略、单题分数被类别平均吃掉、**pass@k 是输入不是测量**、pass^k 仓内没有 ⇒ 修法：每次评测跑在自己的引擎上（自己的账本、**故意不给工具**）、**预算在跑的过程中查并停**、**判官进仓**（`eval/judge` 两条传输）、检查改**三态**（没信号 ≠ 满足）、报告带**按任务的结果表**与**实测** pass@k / pass^k。**还差**：评测**仍不执行工具** ⇒ trace 仍为空、基于 trace 的检查仍报「无信号」（给评测一个跑不出去的沙箱工具池是下一步）；桌面 `EvalPanel` 未接进应用、仍读仓外硬编码路径、「P50」填的是平均值；CI 不做分数回归；分类目录仍是两份 → **★ 已修（R419x）：评测现在拿的是「受限沙箱工具池」而不是空工具池**（`EvalSandbox`：白名单 `file_read` / `file_write` / `file_edit` / `glob` / `grep`，**没有 shell**；相对路径被**改写**进每次运行的新目录，不只是被检查；**不吃** `AETHERCODE_ALLOW_ANY_PATH` 逃生口；边界住在 core 不在调用方）⇒ trace 不再恒空、`files_were_moved` 从「无条件无信号」变成**可满足 / 可违反**。**还差（评测侧剩下的）**：CI 仍**不真跑一遍评测套件**（跑的是记录基线的重放），「safety < 0.95 阻止 merge」仍未接到 merge gate；桌面面板与分类目录那几条已于 R419w 关掉（见 A13 / D6） |
| **A10** | 第二套 hook 系统（`aethercode-code` 的「Hooks v2」）整仓没人用 | **口径先纠正（R419v）**：不是**两套**，是**三套** —— ① 活的那套 `org.aethercode.hooks.Hook`（7 个 kind 全派发）；② `core.tool.ToolHook` + `ToolHookRegistry` + `ToolTimeoutEnforcer`（**零生产调用方**，执行器读的是 `StreamingToolExecutor.HookBridge`）；③ `aethercode-code` 的「Hooks v2」移植稿（**全仓零生产依赖**）。**已修（R419v）**：② 三个类 + 两个单测**已删**，并用**反向不变量**门禁 `HookMechanismUniquenessR419vTest` 钉住（死的那套不得回来，且活的接缝仍在；扫描器剥注释并解析字符串字面量，带自测）；③ **不删**（别人的在途移植稿），改加 `README.md` 写清它是 `deepagents-code` 的 Java 移植稿、**不是**产品能力。**还差**：**「一次工具调用挂住」全仓仍无保护**（被删的 `ToolTimeoutEnforcer` 带「按工具名设超时」但从未在生产跑过；活的那套只有「按 hook」的超时，而执行器 `CompletableFuture.runAsync(...).join()` **无超时**） |
| **A13 / D6** | 评测分类目录有三份且数字都不一样、闸门判定各算各的、桌面评测面板不可达、CI 不对分数做回归 | **已修（R419w）**：目录收进**唯一一处**（core 新增 `EvalCategories`：14 个类别 + 权重 + 下限 + **属于哪道闸门**），聚合器（连同那份藏在 `avgAccuracyForCapabilityCats` 里的内联副本）、协议层、桌面全部读它；**闸门判定只有 daemon 一份**（`EvalReport` 增 `accuracyScore` / `safetyScore` = **闸门的输入也上了线**），桌面面板改为**显示 daemon 的判定**；面板**从死变活**（原本**全仓没人 import 它**，且读的是某个开发机上的硬编码路径）⇒ 挂在 RightPanel 的 **Eval 标签页**，数据来自 daemon 自己的运行历史（新增 `eval.listCategories` / `eval.lastReport`，**两条传输都注册**）；**CI 分数回归门禁**（core 放一份**记录下来的基线**，用**同一个聚合器**重放并逐项比对 ⇒ 算术一改就红，CI 里按名字钉住）。★ **口径**：**「没有运行」不是「分数为 0」**；**「P50」格子已删**（报告只有平均延迟）；**基线不是基准**（合成数据，只钉算术）。★ **仍开着**：评测**仍不执行工具**（受限沙箱工具池未做） → **★ 已修（R419x）**：评测拿的是**受限沙箱工具池**（白名单、无 shell、路径被改写进每次运行的新目录、不吃用户逃生口）⇒ trace 不再恒空、`files_were_moved` 可判定 |

**不属于上面这份清单、但同一轮里修掉的**：**R419t** —— 记忆同分时的顺序由**随机 UUID** 决定，
且主题文件**读失败被当成「内容为空」**（一次瞬时文件锁就能把一条记忆踢到列表末尾）。
它不是博客里的条目，是 R419s 跑整轮 reactor 时**一条测试偶发红**查出来的；详见 §7.2 第 32 条。
**R419z** 也顺手修掉一条**同形状的偶发红**：`MemoryCapabilityTest.forgettingScoreWeightsSumToOne`
把墙上时钟读了**三次**再断言分数恰好是 `1.0`（容差 `1e-9`），而 recency 分量的时间常数是 30 天
⇒ 那个容差等价于「两次读时钟之间不许超过 2.6 ms」，**一个 GC 停顿就足以让它变红**
（实测两次跑的差值不同 ⇒ 依赖外部量，不是产品错）⇒ 改成**只读一次时钟**，断言守的还是原来那条不变量。

**顺序**：**A1 已于 R419u 修完**（口径纠正 + 六条缺陷，详见 §7.2 第 33 条）。**A10 也已于 R419v 修完**（口径纠正：**不是两套，是三套** hook 机制；死的那套已删并用反向不变量钉住，移植稿加 `README.md` 贴标签，详见 §7.2 第 34 条；**「一次工具调用挂住」仍无保护**）。**评测侧的目录 / 判定 / 可达性 / 回归 已于 R419w 修完**（分类目录收进唯一一处、闸门判定只有 daemon 一份、桌面面板从死变活、CI 有了分数回归门禁，详见 §7.2 第 35 条）。**评测的受限沙箱工具池已于 R419x 修完**（空工具池 → 白名单沙箱：路径被改写进每次运行的新目录、`files_were_moved` 从「无条件无信号」变成可判定，详见 §7.2 第 36 条）。**「没量到 ≠ 量到 0」已于 R419z 修完**（评测侧的分解计数器不再被发布成 0；沙箱边界升级成包级反向不变量；DRBench 入口不再写假 0 分；详见 §7.2 第 38 条）。**评测 CLI 的发现接口与入口已于 R420a 修完**（`list models` / `list categories` / `list evals` 全部接上本仓的事实源；模块产可执行 jar；需要上游 Python 套件的命令会明说并给专门的退出码；详见 §7.2 第 39 条）。**评测的多步任务能力已于 R420e 修完**（沙箱里有了能派活的工具，用的是**产品自己的** `AgentTool`，子代理被引擎侧约束在同一沙箱里；能力层的「覆盖了」改由**真正给模型的那份工具集**回答；详见 §7.2 第 43 条）。
**下一轮**按对方 §5 的顺序：**先让 CI 真跑评测套件并把 merge gate 接上**（第一步：`eval/compare` 进 CI 基线回放；R420d 已铺好前置 —— 真模型测试是显式 opt-in，默认构建不碰网络），**再 tau3 带出处**（出处 = rollout + 参考模型 + 时间，构建能比；只加时间戳不算），**然后才是剩下 118 条注册表条目按分篇从多到少逐条推**（先做 agent-sandbox-isolation 的 15 条与 agent-interop-protocols 的 14 条）。
B9 已于 R419s 修完（**可调用**，但产品里还没有东西用它）；A9 与 B8 已于 R419r 修完；
**评测那一篇（agent-evaluation）已于 R420e 把 16 条里的 15 条关掉**（判定进仓 / 判官接线 /
成本上限会中断 / 权限策略有主 / trace 不再恒空 / 分类目录只剩一份 / 桌面面板接进应用 /
CI 有分数回归 / 报告带区间与 MDE / 差异小于 MDE 标「读不出」/ 安全检查有信号了 /
评测拿的是受限沙箱工具池 / DRBench 不再写假 0 分 / **`Cli` 的发现接口接上本仓事实源且有可执行入口** /
**★ 评测能派活了，且「覆盖了」由真正给模型的工具集回答**），
**只剩 1 条**（tau3 写死）；
**另有 2 条仍是部分修**：① CI 不真跑评测套件 + merge gate 未接；
② `memory-compression` 第 15 条「压缩控制面修好了一半」—— `compact/history` 仍看不到引擎内部那次自动预检压缩（文章与我们在这一条上**已经一致**）。
★ **「拆分那三个计数器」那条已于 R420e 关掉**：**「0 与『没量到』长得一样」**（R419z）
+ **「评测依然量不到拆分」**（R420e：沙箱里有了能派活的东西，用产品自己的 `AgentTool`，
子代理被引擎侧约束在同一沙箱里）⇒ **两半都关了**。★ 但**「能量到」不等于「测出了结果」**：
真实模型上跑一遍仍然是 opt-in 的（`aethercode.evals.realLlm` **且**有凭据），默认构建不碰网络
⇒ **分数那一半是第三件事，还没开**。