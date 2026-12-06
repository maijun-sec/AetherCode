# AetherCode Evals

> 评测套件与**评测 CLI**。评测的**循环**（跑一次、判定、聚合、报告）住在
> `aethercode-core` 的 `org.aethercode.core.eval`，那是生产 classpath 上的一部分；
> 这个模块是**基准适配器 + 操作它们的命令行工具** —— 它故意不进守护进程 jar。

---

## 评测语料清单

`src/main/resources/evals/catalog.json` 是**评测语料的清单**（18 条）：每条点名
**真的存在的** runner 类、它属于哪一类（`capability` / `benchmark` / `harbor`），
以及它覆盖哪些能力类别（`A1`…`A14`，可多个、可零个）。

清单是**关于这个仓库的主张**，所以有人核对它：
`EvalCatalogManifestR420aTest` **双向**检查 ——

* 清单里的每个 runner 类**必须真的存在**；
* 树里的每个能力测试类**必须在清单里**；
* 清单引用的每个类别 id**必须存在于 `core.eval.EvalCategories`**（**唯一**的分类目录）；
* 这个模块**不得再出现第二份 `categories.json`**（R420a 删掉的那份是跨模块的第二份目录）。

---

## CLI

模块产出**可执行 jar**：

```powershell
mvn -f aethercode\pom.xml -o package -pl aethercode-evals -am -DskipTests
java -jar aethercode\aethercode-evals\target\aethercode-evals-0.1.0-SNAPSHOT.jar <command>
```

| 命令 | 回答什么 | 事实源 |
|---|---|---|
| `list categories` | 有哪些能力类别、权重多少、下限多少、喂哪道闸门 | `core.eval.EvalCategories` |
| `list models` | 这个产品能跟哪些模型说话（provider / 上下文 / 价格 / 质量档位） | `core.providers.ProviderRegistry`（**daemon 自己 advertise 的那一份**） |
| `list evals` | 这个仓有哪些评测 | `evals/catalog.json`（上面那份清单） |
| `list tiers` | 有哪些评测档位 | 固定两档 |
| `catalog` | 生成 / 漂移检查 `EVAL_CATALOG.md` | `core.eval.EvalCategories` |
| `model-groups` | 生成 / 漂移检查 `MODEL_GROUPS.md` | `core.providers.ProviderRegistry` |
| `radar` | 由 summary 算雷达图布局（JSON） | `core.eval.EvalCategories` 的轴 |

`list models --provider <名字>` 按 provider 过滤；`--variant <low\|medium\|high\|xhigh>`
按质量档位过滤（**本仓的分组轴是质量档位**；上游 Python 套件那种 model group 在本仓不存在，
所以那个过滤器被删了 —— 一个永远不会匹配任何东西的过滤器比没有过滤器更糟）。

`catalog` / `model-groups` 的 `--check` 是**漂移检测**：文件与目录对不上就退非零。

### 需要上游 Python 套件的命令

`run` / `trials` / `aggregate` 驱动的是**上游 Python monorepo** 的评测套件
（`uv run pytest tests/evals` / `scripts/run_trials.py`）—— **那套东西不在本仓**。

CLI 会**先去找它**（`--harness-root` → `AETHERCODE_EVALS_HARNESS` → 从当前目录逐级向上），
找到就照常跑；**找不到就明说**，并退 `EXIT_HARNESS_ABSENT`（**4**）——
不是「评测失败」（1），更不是「成功」（0）。

Java 原生的那条路是 daemon 的 `eval/run` + `eval/aggregate` RPC。

---

## 两处刻意的设计

**沙箱。** 评测跑在 `core.eval.EvalSandbox` 里：白名单只有五个文件工具
（**没有 shell** —— shell 能跑程序，路径规则拦不住它），带路径的入参先解析成绝对路径、
落在沙箱内才放行，**而且放行时参数已经被改写成沙箱内的绝对路径**。沙箱目录是这次 run 的
工作目录，跑完即删，**删之前先把文件清单记进结果元数据**。评测 run 不吃用户自己的
`AETHERCODE_ALLOW_ANY_PATH` 逃生舱 —— 评测 run 不是用户。

**「没量到」不是「量到 0」。** 沙箱里没有能派子任务的工具，所以
`subTasksStarted` / `subTasksEnded` / `subAgentsSpawned` 这三个计数器**结构上就是 0** ——
但 0 读起来像「量到了 0」（这个 agent 从不委派），真相是「这轮没法委派」。
`core.eval.EvalMetricApplicability` 算出哪些计数器这轮压根动不了，**这些直接不发**，
发不出去的那些**连名字带原因一起发**。同理，雷达图里没测到的类别是 `null`，不是 `0.0`。
