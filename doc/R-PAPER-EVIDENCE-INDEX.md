# R-PAPER-EVIDENCE-INDEX: AI Agent Paper 证据索引

> **目的**: 把 AI Agent / Multi-Agent / Tool Use / Memory / Safety / Planning 主题 arXiv paper 的核心观点
> 按主题分类索引, 跟 AetherCode 实现状态一一对照。后续 paper 增量更新直接 append 到本文件, 不另开新文件。

**更新日期**: 2026-12-04
**覆盖范围**: 85 个条目 / 84 篇 paper, 12 大主题 (最新一批新增 9 篇任务拆分主题论文)
**关联工程**: aethercode-orchestration (Tier-3 compat 17 类), aethercode-evals (9 benchmark 端到端), aethercode-memory

---

## 0. Paper 清单 (按主题分类)

| 主题 | Paper 数量 | 目录 · 本地 | Paper IDs |
|---|---:|---|---|
| Multi-Agent Architecture | 6 | `multi-agent-architecture/` · 本地 5/6 | 2512.08296-scaling-agent-systems, 2506.12508-agentorchestra, 2601.01743-ai-agent-systems-architectures, 2501.06322, 2510.26352-geometry-of-dialogue-team-composition, 2502.12110-a-mem |
| Tool Use & Reflection | 6 | `tool-use-reflection/` · 本地 3/6 | 2506.04625-tool-mvr, 2505.20670-mirror-reflection, 2608.04719, 2603.22862, 2509.18847, **2303.11366-reflexion** |
| Planning & Reasoning | 9 | `planning-reasoning/` · 本地 9/9 | 2503.09572-plan-and-act, 2504.16563-goalact, 2511.09030-maker-million-step, 2410.07869-worFBench, 2508.17281-from-language-to-action-llm-agents, 2601.07577-tdp-task-decoupled-planning, 2603.09716-autoagent-evolving-cognition, 2604.05939-cva-context-value-action, 2605.22138-sr2am-self-regulated-planning |
| Memory & Continual | 21 | `memory-continual/` · 本地 20/21 | 2501.07278-lifelong-learning-llm-agents, 2512.13564v2, 2508.03341, 2503.03459-umm-unified-mind-model, 2602.07755-alma-meta-learning-memory, 2603.24639-erl-experiential-reflective, 2604.04503-mia-memory-intelligence, 2601.01885-agemem-unified-lt-st, 2604.21725-ael-evolving-learning, 2605.21951-molem-latent-memory-moe, 2606.06787-admem-3-memory-types, 2607.01224-automem-memory-as-skill, 2607.20064-pro-long-programmatic-memory, 2608.28978-selective-forgetting-graph-memory, **2304.03442-generative-agents**, **2305.10250-memorybank**, **2307.03172-lost-in-the-middle**, **2310.08560-memgpt**, **2504.19413-mem0**, **2601.22528-darwinian-memory**, **2604.03571-selective-forgetting-for-reasoning-models** |
| Safety & Alignment | 4 | `safety-alignment/` · 本地 4/4 | 2510.05442-arlas, 2508.01332-blocka2a, 2604.18133-mas-lfm-futures, 2601.11327-small-vs-large-agents-iclr2026 |
| Protocol & Interop | 4 | `protocol-interop/` · 本地 3/4 | 2505.02279-agent-interop-protocols-survey, 2506.01804-mcp-a2a-framework, 2502.16750, 2602.08009-raps-ad-hoc-networking-mas |
| Cognitive Architecture | 4 | `cognitive-architecture/` · 本地 3/4 | 2505.07087, 2603.13256-rederef-training-free-probabilistic, 2602.00994-dart-reasoning-vs-tool-use-disentangle, 2602.23720-auton-framework-snapchat |
| Survey / Holistic | 5 | `survey-holistic/` · 本地 5/5 | 2510.25445-agentic-ai-comprehensive-survey, 2508.10146-agentic-ai-frameworks-architectures, 10.1007-s11831-026-10675-8-holistic-review-agentic-ai, 2608.20379-multimodal-agentic-frameworks-survey, **2504.15965-from-human-memory-to-ai-memory** |
| Evaluation & Benchmark | 5 | `evaluation-benchmark/` · 本地 3/5 | 2512.12791-beyond-task-completion, 2510.22898, 2510.10472, 2601.12538-agentic-reasoning-survey-2026, **2410.10813-longmemeval** |
| Programmatic / Code Memory | 2 | `programmatic-code-memory/` · 本地 1/2 | 2508.10146-agentic-ai-frameworks-architectures, 2605.14892-beyond-individual-intelligence-LIFE-survey |
| Context & Memory Compression | 10 | `context-compression/` · 本地 10/10 | **2609.11294-memory-compression-high-fanout-agent-sandboxes**, **2611.06445-sumone-summarizer-agent-memory**, **2510.00615-acon-context-compression-long-horizon**, **2609.37590-focus-decision-preserving-context-compression**, **2609.29875-when-can-agents-forget-their-reasoning**, **2611.25123-forget-freely-grep-later-lossless-memory**, **2512.14244-from-context-to-edus**, **2510.11967-context-folding-long-horizon-agent**, **2506.15841-mem1-memory-reasoning-long-horizon**, **2609.08273-memforest-eventtree-progressive-merging** |
| Task Decomposition & Delegation | 9 | `task-decomposition/` · 本地 9/9 | 2612.00386-dependency-aware-task-decomposition-parallel-serverless, 2506.15451-agentgroupchat-v2-divide-and-conquer, 2608.05791-two-tier-inference-time-parallelism-multi-agent, 2609.22682-self-organizing-agent-teams-reason-together, 2610.04902-self-evaluating-recursive-agents, 2610.41564-verify-backtrack-loop-precondition-recovery, 2611.33822-metadecomp-adaptive-task-decomposition, 2611.01840-self-evolving-workflows-semantic-decomposition, 2610.39193-goal-aware-dynamic-multi-agent-collaboration |
| **Total** | **85** | 12 个目录 | |

**中文全文翻译覆盖**: 75/84 篇 (89%) — 85 个条目对应 84 篇论文（`2508.10146` 兼属两个主题而出现两次）。本地 75 篇全部带 PDF + 中文摘要 + 全文翻译，其余 9 篇仅在索引中登记（本地未存档）。

---

## 1. Multi-Agent Architecture (6 篇) — `multi-agent-architecture/`

### paper 2512.08296-scaling-agent-systems — Towards a Science of Scaling Agent Systems

- **状态**: ✅ 全文翻译
- **核心观点**: 5 architecture classification / 4.4× 17.2× error amplification / Hybrid recommendation
- **文件**: `reference/papers/multi-agent-architecture/2512.08296-scaling-agent-systems_摘要.md`, `reference/papers/multi-agent-architecture/2512.08296-scaling-agent-systems_全文翻译.md`

### paper 2506.12508-agentorchestra — AgentOrchestra: A Hierarchical Multi-Agent Framework for General Purpose Tasks

- **状态**: ✅ 全文翻译
- **核心观点**: 4-tier hierarchy / Planner→Admin→Specialists→Workers
- **文件**: `reference/papers/multi-agent-architecture/2506.12508-agentorchestra_摘要.md`, `reference/papers/multi-agent-architecture/2506.12508-agentorchestra_全文翻译.md`

### paper 2601.01743-ai-agent-systems-architectures — LLM Multi-Agent Systems: A Survey of Architectures and Evaluation

- **状态**: ✅ 全文翻译
- **核心观点**: 5 evaluation dimensions / RobustSucc / LoopRate / 4 architectures
- **文件**: `reference/papers/multi-agent-architecture/ai-agent-systems-architectures-2601.01743_摘要.md`, `reference/papers/multi-agent-architecture/ai-agent-systems-architectures-2601.01743_全文翻译_part1.md`, `reference/papers/multi-agent-architecture/ai-agent-systems-architectures-2601.01743_全文翻译_part2.md`, `reference/papers/multi-agent-architecture/ai-agent-systems-architectures-2601.01743_全文翻译_part3.md`

### paper 2501.06322 — (placeholder)

- **状态**: ❌ 未翻译
- **文件**: （仅索引，本地未存 PDF 与笔记）

### paper 2510.26352-geometry-of-dialogue-team-composition — Geometry of Dialogue: Team Composition from Optimal Transport

- **状态**: ✅ 全文翻译
- **核心观点**: Wasserstein distance for team composition
- **文件**: `reference/papers/multi-agent-architecture/2510.26352-geometry-of-dialogue-team-composition_摘要.md`, `reference/papers/multi-agent-architecture/2510.26352-geometry-of-dialogue-team-composition_全文翻译.md`

### paper 2502.12110-a-mem — A-MEM: Agentic Memory for LLM Agents

- **状态**: ✅ 全文翻译
- **核心观点**: Zettelkasten 5 link types / 50k notes
- **文件**: `reference/papers/multi-agent-architecture/2502.12110-a-mem_摘要.md`, `reference/papers/multi-agent-architecture/2502.12110-a-mem_全文翻译.md`

---

## 2. Tool Use & Reflection (6 篇) — `tool-use-reflection/`

### paper 2506.04625-tool-mvr — Tool-MVR: Multi-View Retrieval for Tool Selection

- **状态**: ✅ 全文翻译
- **核心观点**: multi-view retrieval for tool selection
- **文件**: `reference/papers/tool-use-reflection/2506.04625-tool-mvr_摘要.md`, `reference/papers/tool-use-reflection/2506.04625-tool-mvr_全文翻译.md`

### paper 2505.20670-mirror-reflection — Mirror: Self-Supervised Reflection for LLM Agents

- **状态**: ✅ 全文翻译
- **核心观点**: mirror reflection loop
- **文件**: `reference/papers/tool-use-reflection/2505.20670-mirror-reflection_摘要.md`, `reference/papers/tool-use-reflection/2505.20670-mirror-reflection_全文翻译.md`

### paper 2608.04719 — (placeholder)

- **状态**: ❌ 未翻译
- **文件**: （仅索引，本地未存 PDF 与笔记）

### paper 2603.22862 — (placeholder)

- **状态**: ❌ 未翻译
- **文件**: （仅索引，本地未存 PDF 与笔记）

### paper 2509.18847 — (placeholder)

- **状态**: ❌ 未翻译
- **文件**: （仅索引，本地未存 PDF 与笔记）

### paper 2303.11366-reflexion — Reflexion: Language Agents with Verbal Reinforcement Learning

- **状态**: ✅ 全文翻译
- **评审状态**: 预印本 (PDF 首页自标 "Preprint. Under review.")
- **核心观点**: 口头强化学习 — 失败后写一条自然语言反思存进记忆，下一轮重试时把反思带上；宁可漏报也不接受假阳性
- **文件**: `reference/papers/tool-use-reflection/2303.11366-reflexion_摘要.md`, `reference/papers/tool-use-reflection/2303.11366-reflexion_全文翻译.md`

---

## 3. Planning & Reasoning (9 篇) — `planning-reasoning/`

### paper 2503.09572-plan-and-act — Plan-and-Act: Two-Stage LLM Agent Planning

- **状态**: ✅ 全文翻译
- **核心观点**: 2-stage plan → act separation
- **文件**: `reference/papers/planning-reasoning/2503.09572-plan-and-act_摘要.md`, `reference/papers/planning-reasoning/2503.09572-plan-and-act_全文翻译.md`

### paper 2504.16563-goalact — GoalAct: Hierarchical Goal-Directed Agent (Tsinghua)

- **状态**: ✅ 全文翻译
- **核心观点**: 6 skills / partial re-plan / hierarchical goals
- **文件**: `reference/papers/planning-reasoning/2504.16563-goalact_摘要.md`, `reference/papers/planning-reasoning/2504.16563-goalact_全文翻译.md`

### paper 2511.09030-maker-million-step — MAKER: Million-Step Reasoning via Red-Flag Voting

- **状态**: ✅ 全文翻译
- **核心观点**: 5 red-flag rules / first-to-ahead-by-k / Θ(ln s) cost
- **文件**: `reference/papers/planning-reasoning/2511.09030-maker-million-step_摘要.md`, `reference/papers/planning-reasoning/2511.09030-maker-million-step_全文翻译.md`

### paper 2410.07869-worFBench — WorFBench: Benchmarking Agentic Workflow Generation

- **状态**: ✅ 全文翻译
- **核心观点**: workflow gen benchmark / 6 domains / 1600+ tasks
- **文件**: `reference/papers/planning-reasoning/2410.07869-worFBench_摘要.md`, `reference/papers/planning-reasoning/2410.07869-worFBench_全文翻译.md`

### paper 2508.17281-from-language-to-action-llm-agents — From Language to Action: LLM Agent Reasoning Survey

- **状态**: ✅ 全文翻译
- **核心观点**: language-to-action survey
- **文件**: `reference/papers/planning-reasoning/from-language-to-action-llm-agents-2508.17281_摘要.md`, `reference/papers/planning-reasoning/from-language-to-action-llm-agents-2508.17281_全文翻译.md`

### paper 2601.07577-tdp-task-decoupled-planning — TDP: Task-Decoupled Planning for LLM Agents

- **状态**: ✅ 全文翻译
- **核心观点**: task decoupled planning
- **文件**: `reference/papers/planning-reasoning/2601.07577-tdp-task-decoupled-planning_摘要.md`, `reference/papers/planning-reasoning/2601.07577-tdp-task-decoupled-planning_全文翻译.md`

### paper 2603.09716-autoagent-evolving-cognition — AutoAgent: Evolving Cognition via Self-Play

- **状态**: ✅ 全文翻译
- **核心观点**: auto agent evolving
- **文件**: `reference/papers/planning-reasoning/2603.09716-autoagent-evolving-cognition_摘要.md`, `reference/papers/planning-reasoning/2603.09716-autoagent-evolving-cognition_全文翻译.md`

### paper 2604.05939-cva-context-value-action — CVA: Context-Value-Action Decomposition

- **状态**: ✅ 全文翻译
- **核心观点**: context value action
- **文件**: `reference/papers/planning-reasoning/2604.05939-cva-context-value-action_摘要.md`, `reference/papers/planning-reasoning/2604.05939-cva-context-value-action_全文翻译.md`

### paper 2605.22138-sr2am-self-regulated-planning — SR2AM: Self-Regulated Planning Agent

- **状态**: ✅ 全文翻译
- **核心观点**: self-regulated planning
- **文件**: `reference/papers/planning-reasoning/2605.22138-sr2am-self-regulated-planning_摘要.md`, `reference/papers/planning-reasoning/2605.22138-sr2am-self-regulated-planning_全文翻译.md`

---

## 4. Memory & Continual Learning (21 篇)

### paper 2501.07278-lifelong-learning-llm-agents — Lifelong Learning for LLM Agents

- **状态**: ✅ 全文翻译
- **核心观点**: lifelong learning survey
- **文件**: `reference/papers/memory-continual/lifelong-learning-llm-agents-2501.07278_摘要.md`, `reference/papers/memory-continual/lifelong-learning-llm-agents-2501.07278_全文翻译_part1.md`, `reference/papers/memory-continual/lifelong-learning-llm-agents-2501.07278_全文翻译_part2.md`, `reference/papers/memory-continual/lifelong-learning-llm-agents-2501.07278_全文翻译_part3.md`, `reference/papers/memory-continual/lifelong-learning-llm-agents-2501.07278_全文翻译_part4.md`

### paper 2512.13564v2 — Memory in the Age of AI Agents (Survey)

- **状态**: ✅ 全文翻译
- **核心观点**: memory survey
- **文件**: `reference/papers/memory-continual/2512.13564v2_摘要.md`, `reference/papers/memory-continual/2512.13564v2_全文翻译_part1.md`, `reference/papers/memory-continual/2512.13564v2_全文翻译_part2.md`, `reference/papers/memory-continual/2512.13564v2_全文翻译_part3.md`, `reference/papers/memory-continual/2512.13564v2_全文翻译_part4.md`

### paper 2508.03341 — (placeholder)

- **状态**: ❌ 未翻译
- **文件**: （仅索引，本地未存 PDF 与笔记）

### paper 2503.03459-umm-unified-mind-model — Unified Mind Model (UMM): A Cognitive Memory Architecture

- **状态**: ✅ 全文翻译
- **核心观点**: unified mind model
- **文件**: `reference/papers/memory-continual/2503.03459-umm-unified-mind-model_摘要.md`, `reference/papers/memory-continual/2503.03459-umm-unified-mind-model_全文翻译.md`

### paper 2602.07755-alma-meta-learning-memory — ALMA: Meta-Learning for Agent Memory

- **状态**: ✅ 全文翻译
- **核心观点**: meta learning memory
- **文件**: `reference/papers/memory-continual/2602.07755-alma-meta-learning-memory_摘要.md`, `reference/papers/memory-continual/2602.07755-alma-meta-learning-memory_全文翻译.md`

### paper 2603.24639-erl-experiential-reflective — ERL: Experiential Reflective Learning

- **状态**: ✅ 全文翻译
- **核心观点**: experiential reflective / heuristic extraction
- **文件**: `reference/papers/memory-continual/2603.24639-erl-experiential-reflective_摘要.md`, `reference/papers/memory-continual/2603.24639-erl-experiential-reflective_全文翻译.md`

### paper 2604.04503-mia-memory-intelligence — MIA: Memory Intelligence Analysis

- **状态**: ✅ 全文翻译
- **核心观点**: memory intelligence
- **文件**: `reference/papers/memory-continual/2604.04503-mia-memory-intelligence_摘要.md`, `reference/papers/memory-continual/2604.04503-mia-memory-intelligence_全文翻译.md`

### paper 2601.01885-agemem-unified-lt-st — Agentic Memory: Learning Unified Long-Term and Short-Term Memory Management for Large Language Model Agents

- **状态**: ✅ 全文翻译
- **核心观点**: 六个记忆工具（LTM 的 ADD/UPDATE/DELETE + STM 的 RETRIEVE/SUMMARY/FILTER）与语言生成共享一个混合动作空间 / 三阶段渐进式 RL / step-wise GRPO 用终局优势广播到所有步 / Qwen3-4B 上 54.31%，比最强基线 A-Mem 高 8.57 pp
- **评审状态**: ACL'26 SAC Highlight (据 arXiv comment; journal_ref 为空)
- **文件**: `reference/papers/memory-continual/2601.01885-agemem-unified-lt-st_摘要.md`, `reference/papers/memory-continual/2601.01885-agemem-unified-lt-st_全文翻译_part1.md`, `reference/papers/memory-continual/2601.01885-agemem-unified-lt-st_全文翻译_part2.md`
- **更正**: 本篇此前误挂 `2604.12179` —— 那篇 PDF 实为 AgenticAI-DialogGen（Perera 等，Macquarie University）。已换回真身 arXiv 2601.01885（v1，25 页），并按真论文校正了笔记的方法层（工具名、阶段顺序、目标函数、局限条目均曾与原文不符）。

### paper 2604.21725-ael-evolving-learning — AEL: Agent Evolving Learning (Thompson Sampling 2026)

- **状态**: ✅ 全文翻译
- **核心观点**: Thompson Sampling / 9 variants / 'less is more'
- **文件**: `reference/papers/memory-continual/2604.21725-ael-evolving-learning_摘要.md`, `reference/papers/memory-continual/2604.21725-ael-evolving-learning_全文翻译.md`

### paper 2605.21951-molem-latent-memory-moe — MoleM: Latent Memory MoE

- **状态**: ✅ 全文翻译
- **核心观点**: latent memory MoE
- **文件**: `reference/papers/memory-continual/2605.21951-molem-latent-memory-moe_摘要.md`, `reference/papers/memory-continual/2605.21951-molem-latent-memory-moe_全文翻译.md`

### paper 2606.06787-admem-3-memory-types — AdMem: 3 Memory Types Architecture

- **状态**: ✅ 全文翻译
- **核心观点**: 3 memory types / procedural memory
- **文件**: `reference/papers/memory-continual/2606.06787-admem-3-memory-types_摘要.md`, `reference/papers/memory-continual/2606.06787-admem-3-memory-types_全文翻译.md`

### paper 2607.01224-automem-memory-as-skill — AutoMem: Memory as a Skill

- **状态**: ✅ 全文翻译
- **核心观点**: memory as skill
- **文件**: `reference/papers/memory-continual/2607.01224-automem-memory-as-skill_摘要.md`, `reference/papers/memory-continual/2607.01224-automem-memory-as-skill_全文翻译.md`

### paper 2607.20064-pro-long-programmatic-memory — ProLong: Programmatic Long-Term Memory

- **状态**: ✅ 全文翻译
- **核心观点**: programmatic memory
- **文件**: `reference/papers/memory-continual/2607.20064-pro-long-programmatic-memory_摘要.md`, `reference/papers/memory-continual/2607.20064-pro-long-programmatic-memory_全文翻译.md`

### paper 2608.28978-selective-forgetting-graph-memory — Selective Forgetting in Graph Memory

- **状态**: ✅ 全文翻译
- **核心观点**: selective forgetting / graph memory
- **文件**: `reference/papers/memory-continual/2608.28978-selective-forgetting-graph-memory_摘要.md`, `reference/papers/memory-continual/2608.28978-selective-forgetting-graph-memory_全文翻译.md`

### paper 2304.03442-generative-agents — Generative Agents: Interactive Simulacra of Human Behavior

- **状态**: ✅ 全文翻译
- **评审状态**: 同行评审 — 正文以 ACM UIST '23 论文集版本排版 (arXiv 元数据的 `comment` / `journal_ref` 未标注接收信息)
- **核心观点**: 记忆流 → 反思 → 规划三件套; 检索按 relevance + recency + importance 三项加权; 反思由累积重要度阈值触发
- **文件**: `reference/papers/memory-continual/2304.03442-generative-agents_摘要.md`, `reference/papers/memory-continual/2304.03442-generative-agents_全文翻译.md`

### paper 2305.10250-memorybank — MemoryBank: Enhancing Large Language Models with Long-Term Memory

- **状态**: ✅ 全文翻译
- **评审状态**: 预印本 (未见同行评审)
- **核心观点**: 遗忘曲线 (Ebbinghaus) 驱动的对话记忆; 维护一段长期记忆与一段短期记忆，检索时按衰减取回
- **文件**: `reference/papers/memory-continual/2305.10250-memorybank_摘要.md`, `reference/papers/memory-continual/2305.10250-memorybank_全文翻译.md`

### paper 2307.03172-lost-in-the-middle — Lost in the Middle: How Language Models Use Long Contexts

- **状态**: ✅ 全文翻译
- **评审状态**: 同行评审 — 已被 TACL 接收并于 2023 发表 (arXiv 元数据的 `journal_ref` 为空，接收信息来自 `comment`)
- **核心观点**: 位置鲁棒性 — 相关内容放在上下文中部时性能显著下降，最差位置与最好位置可差 30% 以上
- **文件**: `reference/papers/memory-continual/2307.03172-lost-in-the-middle_摘要.md`, `reference/papers/memory-continual/2307.03172-lost-in-the-middle_全文翻译.md`

### paper 2310.08560-memgpt — MemGPT: Towards LLMs as Operating Systems

- **状态**: ✅ 全文翻译
- **评审状态**: 预印本 (未见同行评审)
- **核心观点**: 分层记忆 / 虚拟上下文 — 主上下文与外部记忆之间换入换出，模型自己发出换出请求
- **文件**: `reference/papers/memory-continual/2310.08560-memgpt_摘要.md`, `reference/papers/memory-continual/2310.08560-memgpt_全文翻译.md`

### paper 2504.19413-mem0 — Mem0: Building Production-Ready AI Agents with Scalable Long-Term Memory

- **状态**: ✅ 全文翻译
- **评审状态**: 预印本 (arXiv 元数据的 `comment` / `journal_ref` 均为空)
- **核心观点**: LLM 决定新增 / 更新 / 删除 / 不动的写操作；检索只放相关条目进 prompt，省 token 与延迟
- **文件**: `reference/papers/memory-continual/2504.19413-mem0_摘要.md`, `reference/papers/memory-continual/2504.19413-mem0_全文翻译.md`

### paper 2601.22528-darwinian-memory — Darwinian Memory

- **状态**: ✅ 全文翻译
- **评审状态**: 预印本 (未见同行评审)
- **核心观点**: 用 ε-突变逃离局部最优的记忆演化；每次成功写入都触发一次带随机性的变异
- **文件**: `reference/papers/memory-continual/2601.22528-darwinian-memory_摘要.md`, `reference/papers/memory-continual/2601.22528-darwinian-memory_全文翻译.md`

### paper 2604.03571-selective-forgetting-for-reasoning-models — Selective Forgetting for Large Reasoning Models

- **状态**: ✅ 全文翻译
- **评审状态**: 预印本 (arXiv 元数据的 `comment` / `journal_ref` 均为空)
- **核心观点**: 训练期 machine unlearning — 定位 CoT 里与被遗忘知识相关的片段并替换成良性占位符；**与运行期的 agent 记忆条目删除不是一回事**
- **文件**: `reference/papers/memory-continual/2604.03571-selective-forgetting-for-reasoning-models_摘要.md`, `reference/papers/memory-continual/2604.03571-selective-forgetting-for-reasoning-models_全文翻译.md`

---

## 5. Safety & Alignment (4 篇) — `safety-alignment/`

### paper 2510.05442-arlas — ARLAS: Adversarial RL for Red Team Agent Safety

- **状态**: ✅ 全文翻译
- **核心观点**: adversarial RL red team / 4 attack classes
- **文件**: `reference/papers/safety-alignment/2510.05442-arlas_摘要.md`, `reference/papers/safety-alignment/2510.05442-arlas_全文翻译.md`

### paper 2508.01332-blocka2a — BlockA2A: Byzantine-Robust Agent2Agent Protocol

- **状态**: ✅ 全文翻译
- **核心观点**: 5 Byzantine rules / halt+revoke
- **文件**: `reference/papers/safety-alignment/2508.01332-blocka2a_摘要.md`, `reference/papers/safety-alignment/2508.01332-blocka2a_全文翻译.md`

### paper 2604.18133-mas-lfm-futures — MAS-LFM: Multi-Agent Safety via Large Foundation Models

- **状态**: ✅ 全文翻译
- **核心观点**: MAS LFM futures
- **文件**: `reference/papers/safety-alignment/2604.18133-mas-lfm-futures_摘要.md`, `reference/papers/safety-alignment/2604.18133-mas-lfm-futures_全文翻译.md`

### paper 2601.11327-small-vs-large-agents-iclr2026 — Small vs Large Agents (ICLR 2026)

- **状态**: ✅ 全文翻译
- **核心观点**: small vs large agents safety
- **文件**: `reference/papers/safety-alignment/2601.11327-small-vs-large-agents-iclr2026_摘要.md`, `reference/papers/safety-alignment/2601.11327-small-vs-large-agents-iclr2026_全文翻译.md`

---

## 6. Protocol & Interop (4 篇) — `protocol-interop/`

### paper 2505.02279-agent-interop-protocols-survey — Agent Interoperability Protocols Survey

- **状态**: ✅ 全文翻译
- **核心观点**: interop survey
- **文件**: `reference/papers/protocol-interop/2505.02279-agent-interop-protocols-survey_摘要.md`, `reference/papers/protocol-interop/2505.02279-agent-interop-protocols-survey_全文翻译.md`

### paper 2506.01804-mcp-a2a-framework — MCP-A2A: Unified Framework for Tool and Agent Interop

- **状态**: ✅ 全文翻译
- **核心观点**: MCP↔A2A bridge
- **文件**: `reference/papers/protocol-interop/2506.01804-mcp-a2a-framework_摘要.md`, `reference/papers/protocol-interop/2506.01804-mcp-a2a-framework_全文翻译.md`

### paper 2502.16750 — (placeholder)

- **状态**: ❌ 未翻译
- **文件**: （仅索引，本地未存 PDF 与笔记）

### paper 2602.08009-raps-ad-hoc-networking-mas — RAPS: Ad-Hoc Networking for Multi-Agent Systems

- **状态**: ✅ 全文翻译
- **核心观点**: ad-hoc networking MAS
- **文件**: `reference/papers/protocol-interop/2602.08009-raps-ad-hoc-networking-mas_摘要.md`, `reference/papers/protocol-interop/2602.08009-raps-ad-hoc-networking-mas_全文翻译.md`

---

## 7. Cognitive Architecture (4 篇) — `cognitive-architecture/`

### paper 2505.07087 — (placeholder)

- **状态**: ❌ 未翻译
- **文件**: （仅索引，本地未存 PDF 与笔记）

### paper 2603.13256-rederef-training-free-probabilistic — ReDeReF: Training-Free Probabilistic Reasoning

- **状态**: ✅ 全文翻译
- **核心观点**: training-free probabilistic
- **文件**: `reference/papers/cognitive-architecture/2603.13256-rederef-training-free-probabilistic_摘要.md`, `reference/papers/cognitive-architecture/2603.13256-rederef-training-free-probabilistic_全文翻译.md`

### paper 2602.00994-dart-reasoning-vs-tool-use-disentangle — DART: Disentangling Reasoning and Tool Use

- **状态**: ✅ 全文翻译
- **核心观点**: reasoning vs tool use
- **文件**: `reference/papers/cognitive-architecture/2602.00994-dart-reasoning-vs-tool-use-disentangle_摘要.md`, `reference/papers/cognitive-architecture/2602.00994-dart-reasoning-vs-tool-use-disentangle_全文翻译.md`

### paper 2602.23720-auton-framework-snapchat — Auton: Snap Cognitive Blueprint Framework

- **状态**: ✅ 全文翻译
- **核心观点**: cognitive blueprint / Snap
- **文件**: `reference/papers/cognitive-architecture/2602.23720-auton-framework-snapchat_摘要.md`, `reference/papers/cognitive-architecture/2602.23720-auton-framework-snapchat_全文翻译.md`

---

## 8. Survey / Holistic Review (5 篇)

### paper 2510.25445-agentic-ai-comprehensive-survey — Agentic AI: A Comprehensive Survey

- **状态**: ✅ 全文翻译
- **核心观点**: comprehensive survey
- **文件**: `reference/papers/survey-holistic/agentic-ai-comprehensive-survey-2510.25445_摘要.md`, `reference/papers/survey-holistic/agentic-ai-comprehensive-survey-2510.25445_全文翻译.md`

### paper 2508.10146-agentic-ai-frameworks-architectures — Agentic AI Frameworks & Architectures

- **状态**: ✅ 全文翻译
- **核心观点**: frameworks survey
- **文件**: `reference/papers/survey-holistic/agentic-ai-frameworks-architectures-2508.10146_摘要.md`, `reference/papers/survey-holistic/agentic-ai-frameworks-architectures-2508.10146_全文翻译.md`

### paper 10.1007-s11831-026-10675-8-holistic-review-agentic-ai — Holistic Review of Agentic AI (Springer)

- **状态**: ✅ 全文翻译
- **核心观点**: holistic review
- **文件**: `reference/papers/survey-holistic/holistic-review-agentic-ai-10.1007-s11831-026-10675-8_摘要.md`, `reference/papers/survey-holistic/holistic-review-agentic-ai-10.1007-s11831-026-10675-8_全文翻译.md`

### paper 2608.20379-multimodal-agentic-frameworks-survey — Multimodal Agentic Frameworks Survey

- **状态**: ✅ 全文翻译
- **核心观点**: multimodal survey
- **文件**: `reference/papers/survey-holistic/multimodal-agentic-frameworks-survey-2608.20379_摘要.md`, `reference/papers/survey-holistic/multimodal-agentic-frameworks-survey-2608.20379_全文翻译_part1.md`, `reference/papers/survey-holistic/multimodal-agentic-frameworks-survey-2608.20379_全文翻译_part2.md`, `reference/papers/survey-holistic/multimodal-agentic-frameworks-survey-2608.20379_全文翻译_part3.md`

### paper 2504.15965-from-human-memory-to-ai-memory — From Human Memory to AI Memory: A Survey on Memory Mechanisms in the Era of LLMs

- **状态**: ✅ 全文翻译
- **评审状态**: 预印本 (PDF 首页自标 "Preprint. Under review."; `comment` 只有页数说明，非接收信息)
- **核心观点**: 按 object / form / time 三维度与八象限组织既有工作；人的记忆机制与 agent 记忆机制逐条对照
- **文件**: `reference/papers/survey-holistic/2504.15965-from-human-memory-to-ai-memory_摘要.md`, `reference/papers/survey-holistic/2504.15965-from-human-memory-to-ai-memory_全文翻译.md`

---

## 9. Evaluation & Benchmark (5 篇) — `evaluation-benchmark/`

### paper 2512.12791-beyond-task-completion — Beyond Task Completion: Agent Assessment Framework

- **状态**: ✅ 全文翻译
- **核心观点**: agent assessment
- **文件**: `reference/papers/evaluation-benchmark/2512.12791-beyond-task-completion_摘要.md`, `reference/papers/evaluation-benchmark/2512.12791-beyond-task-completion_全文翻译.md`

### paper 2510.22898 — (placeholder)

- **状态**: ❌ 未翻译
- **文件**: （仅索引，本地未存 PDF 与笔记）

### paper 2510.10472 — (placeholder)

- **状态**: ❌ 未翻译
- **文件**: （仅索引，本地未存 PDF 与笔记）

### paper 2601.12538-agentic-reasoning-survey-2026 — Agentic Reasoning Survey 2026

- **状态**: ✅ 全文翻译
- **核心观点**: agentic reasoning survey
- **文件**: `reference/papers/evaluation-benchmark/2601.12538-agentic-reasoning-survey-2026_摘要.md`, `reference/papers/evaluation-benchmark/2601.12538-agentic-reasoning-survey-2026_全文翻译.md`

### paper 2410.10813-longmemeval — LongMemEval: Benchmarking Chat Assistants on Long-Term Interactive Memory

- **状态**: ✅ 全文翻译
- **评审状态**: 同行评审 — ICLR 2025 (arXiv `comment` 标注 "ICLR 2025")
- **核心观点**: 五类能力的长期交互记忆评测 (信息抽取 / 多会话推理 / 知识更新 / 时序推理 / 拒答) + 信息不足时显式拒答
- **文件**: `reference/papers/evaluation-benchmark/2410.10813-longmemeval_摘要.md`, `reference/papers/evaluation-benchmark/2410.10813-longmemeval_全文翻译.md`

---

## 10. Programmatic / Code Memory (2 篇) — `programmatic-code-memory/`

### paper 2508.10146-agentic-ai-frameworks-architectures — 兼属 Programmatic / Code Memory

- **状态**: ✅ 全文翻译
- **核心观点**: frameworks survey
- **文件**: `reference/papers/survey-holistic/agentic-ai-frameworks-architectures-2508.10146_摘要.md`, `reference/papers/survey-holistic/agentic-ai-frameworks-architectures-2508.10146_全文翻译.md`
- **说明**: 本篇的主目录是 `survey-holistic/`。它同时与 Programmatic / Code Memory 主题相关，
  所以在上面的分类表里被标注为兼属，但 `programmatic-code-memory/` 目录下不再放副本 ——
  一篇论文只有一个主目录，兼属关系只在索引里写明。

### paper 2605.14892-beyond-individual-intelligence-LIFE-survey — LIFE Survey: Beyond Individual Intelligence

- **状态**: ✅ 全文翻译
- **核心观点**: LIFE survey
- **文件**: `reference/papers/programmatic-code-memory/2605.14892-beyond-individual-intelligence-LIFE-survey_摘要.md`, `reference/papers/programmatic-code-memory/2605.14892-beyond-individual-intelligence-LIFE-survey_全文翻译_part1.md`, `reference/papers/programmatic-code-memory/2605.14892-beyond-individual-intelligence-LIFE-survey_全文翻译_part2.md`, `reference/papers/programmatic-code-memory/2605.14892-beyond-individual-intelligence-LIFE-survey_全文翻译_part3.md`, `reference/papers/programmatic-code-memory/2605.14892-beyond-individual-intelligence-LIFE-survey_全文翻译_part4.md`

---

## 11. Tier-3 兼容实现 (17 类)

AetherCode 已实现 17 个 paper-compat 兼容类, 全部走 100+ 单测。

| 类 | Paper | 位置 | Tests |
|---|---|---|---:|
| `GlobalPlan + HierarchicalExecutor` | 2504.16563 GoalAct | `orchestration.plan` | 10 |
| `ByzantineDetector` | 2508.01332 BlockA2A | `orchestration.security` | 12 |
| `DynamicLinker` | 2502.12110 A-Mem | `aethercode-memory` | 12 |
| `CentralPlanner` | 2506.12508 AgentOrchestra | `orchestration.planner` | 11 |
| `AgentArchitectureSelector` | 2512.08296 | `orchestration.planner` | 13 |
| `CapabilitySaturationDetector` | 2512.08296 | `orchestration.planner` | 10 |
| `FirstToAheadByKVoting` | 2511.09030 MAKER | `orchestration.multiagent` | 10 |
| `RedFlagDetector` | 2511.09030 MAKER | `orchestration.verifier` | 16 |
| `AgentAssessmentFramework` | 2512.12791 | `orchestration.planner` | 12 |
| `TaskDecoupledPlanner` | 2601.07577 TDP | `orchestration.planner` | 11 |
| `ProceduralMemory` | 2606.06787 AdMem | `aethercode-memory` | 10 |
| `SelectiveForgettingPolicy` | 2608.28978 | `aethercode-memory` | 12 |
| `GraphMemoryStore` | 2608.28978 | `aethercode-memory` | 16 |
| `MemoryCriticAgent` | 2606.06787 AdMem | `aethercode-memory` | 8 |
| `HeuristicExtractor` | 2603.24639 ERL | `aethercode-memory.heuristic` | 7 |
| `RetrievalBandit` | 2604.21725 AEL | `aethercode-memory.bandit` | 8 |
| `PaperCompatRpc (8 RPC methods)` | 8 paper compat RPCs | `orchestration.papercompat` | 15 |
| `WorkflowEval` (3-layer WorFBench scoring) | 2410.07869 WorFBench | `orchestration.verifier` | 5 |
| `MirrorReflector` (intra+inter reflection) | 2505.20670 MIRROR | `orchestration.verifier` | 5 |
| `ToolMVRSelector` (3-view tool scoring) | 2506.04625 Tool-MVR | `orchestration.planner` | 6 |
| `TeamGeometryComposer` (W2 team composition) | 2510.26352 Geometry | `orchestration.multiagent` | 5 |
| `ModelSizeRouter` (small-vs-large routing) | 2601.11327 Small-vs-Large | `orchestration.planner` | 6 |
| `SnapBlueprint` (cognitive blueprint) | 2602.23720 Auton | `orchestration.plan` | 4 |
| `ProbabilisticReasoner` (Dirichlet posterior) | 2603.13256 ReDeReF | `orchestration.verifier` | 5 |
| `LfmSafetyChecker` (5 LFM safety rules) | 2604.18133 MAS-LFM | `orchestration.security` | 6 |
| `McpA2aBridge` (MCP↔A2A translation) | 2506.01804 MCP-A2A | `orchestration.runtime` | 6 |
| **Total** | | | **241** |

## 12. 中文全文翻译流程

- 工具: `D:\Users\maijun\AppData\Local\Temp\translate_paper.py` (Python 脚本)
- API: MiniMax-M3 via `https://api.minimaxi.com/v1/chat/completions` (OpenAI 兼容)
- 模板: 8 章节固定结构 (标题/摘要/背景/方法/实验/局限/工程解读/译者后记)
- 原则: 信达雅 — 数字/公式/人名 100% 准确保留
- 速率: ~1 min/篇, 平均输出 6-10 KB 中文
- 累计: 46/46 论文全部中文翻译 (~380 KB)

### 12.1 2026-12-04 新增批次 (10 篇 agent 记忆主题)

这一批换了做法: 不走上面的单脚本模板, 而是每篇配一个子代理, 同时产出
**中文摘要** (`_摘要.md`, 六节: 问题 / 核心机制 / 实验 / AetherCode 关联 /
兼容实现候选 / 教训) 与**全文翻译** (`_全文翻译.md`, 逐节 原文 / 原文 (摘译) / 译文)。

- PDF 全部从 arXiv 下载并校验 `%PDF-` magic bytes; 文本用 PyMuPDF 抽取后交给子代理
- 评审状态一律按 arXiv 元数据 (`comment` / `journal_ref`) 标注; 预印本写「预印本，未见同行评审」
- 「AetherCode 关联」表的实现状态列只允许 `✅ 已实现` / `⚠️ 部分实现` / `❌ 没有` 三档, 且必须回源码核对
- 体积上限 100 KB/篇 (同目录既有同类文件有 30–224 KB); 第一批给的是 40 KB, 结果 Darwinian Memory
  与 LongMemEval 为压体积牺牲了部分英文摘译与表格行 —— **上限定得太紧, 损失的是保真度**
- 本轮 10 篇合计: PDF 20,587,619 B (19.6 MB), 中文 744,989 B (727.5 KB)

## 13. 业界 AI Agent Benchmark 端到端测评

| Benchmark | Adapter | 端到端 | 加载数 |
|---|---|---|---:|
| HumanEval | `HumanEvalAdapter` | ✅ | 164 |
| MMLU-philosophy | `MMLUAdapter` | ✅ | 311 |
| SWE-bench Verified | `SweBenchAdapter` | ✅ | 500 |
| AgentInstruct-os | `AgentInstructAdapter` | ✅ | 195 |
| AgentInstruct-db | 同 | ✅ | 538 |
| AgentInstruct-alfworld | 同 | ✅ | 336 |
| AgentInstruct-webshop | 同 | ✅ | 351 |
| AgentInstruct-kg | 同 | ✅ | 324 |
| AgentInstruct-mind2web | 同 | ✅ | 122 |
| **Total** | | | **2841** |

**真 LLM 端到端报告** (`BenchmarkReportRealLlmTest` + `EngineQueryRealLlmTest`):
- **全套 9 benchmark × 5 task = 45 task** 跑 MiniMax-M3, 1396s (~31s/task):
  - MMLU-philosophy: **5/5 = 100%** (vs mock 25%, vs 1/4 random baseline)
  - SWE-bench: **2/5 = 40%** (file + non-trivial line overlap)
  - HumanEval: **1/5 = 20%** (extract function body from def+body)
  - AgentInstruct × 6: 0/5 = 0% (LLM 给 free text, expected 是 Think+Final Answer)
  - **TOTAL: 8/45 = 17.8% pass@1** (was 11.1% pre-grading-fix, +6.7pp)
- Mock baseline 3.0% (5.9× 真 LLM 提升)
- **AetherCodeEngine.query 端到端** (EngineQueryRealLlmTest):
  - 真实 engine + SpringAiChatClient + 26 tool pool (18 standard + 8 paper-compat)
  - 真 LLM 响应 2.5s/query, 9 events, answer='B' (对 "Reply with single letter B" prompt)
- **Provider-agnostic system prompts** (BenchmarkSystemPrompt):
  - 6 prompt templates: BASE / MMLU / HUMANEVAL / SWE_BENCH / AGENT_INSTRUCT / GENERIC
  - all < 1KB, no provider name, no chat-template token
  - per-benchmark agent 自动选 prompt

## 14. Context & Memory Compression (10 篇) — `context-compression/`

这一批是为博客文章《记忆压缩》定向补齐的: **10 篇全部直接讲压缩机制本身**,
覆盖摘要式 / 结构化 / 换出与指针 / 学习型 / 因果式 / 折叠式 / 渐进合并 / 沙盒专用八条路线。
加上已在库的 MemGPT (2310.08560) 与 Lost in the Middle (2307.03172), 构成该文的引用集。

### paper 2609.11294-memory-compression-high-fanout-agent-sandboxes — Memory Compression for High-Fanout Agent Sandboxes

- **状态**: ✅ 全文翻译
- **核心观点**: AgentZip —— 操作系统级的沙盒内存压缩 / 沙盒自有内存压到 1/8.7 (对照 Linux 配置 2.1×) / 把开销控制从压缩时选页挪到恢复时预取 / 压缩对齐 LLM 等待期, 减速从 3.1× 压到 1.40×
- **评审状态**: 预印本 (arXiv comment 与 journal_ref 均为空)
- **文件**: `reference/papers/context-compression/2609.11294-memory-compression-high-fanout-agent-sandboxes_摘要.md`, `reference/papers/context-compression/2609.11294-memory-compression-high-fanout-agent-sandboxes_全文翻译.md`

### paper 2611.06445-sumone-summarizer-agent-memory — SUMONE: A Simple and Efficient Summarizer for Plug-and-Play Agent Memory

- **状态**: ✅ 全文翻译
- **核心观点**: 掩码重建训练独立摘要器 / 重建质量 + 长度惩罚构成与任务无关的奖励, 用 GRPO 优化 / DeepSearchQA 推理成本降约 78%、SWE-bench Verified 降约 75% / 同一 checkpoint 跨模型跨 harness 迁移
- **评审状态**: 预印本 (arXiv comment 与 journal_ref 均为空)
- **文件**: `reference/papers/context-compression/2611.06445-sumone-summarizer-agent-memory_摘要.md`, `reference/papers/context-compression/2611.06445-sumone-summarizer-agent-memory_全文翻译.md`

### paper 2510.00615-acon-context-compression-long-horizon — ACON: Optimizing Context Compression for Long-horizon LLM Agents

- **状态**: ✅ 全文翻译
- **核心观点**: 在自然语言空间优化压缩准则 (不微调模型) / 按失败分析迭代准则 / 峰值 token 降 26–54% / 蒸馏进小模型后保留 95%+ teacher 准确率 / 小模型 agent 最多提升 46%
- **评审状态**: ICML 2026 (据 arXiv comment; journal_ref 为空。存档 PDF 为预印本 v1, arXiv latest v3 是 camera-ready)
- **文件**: `reference/papers/context-compression/2510.00615-acon-context-compression-long-horizon_摘要.md`, `reference/papers/context-compression/2510.00615-acon-context-compression-long-horizon_全文翻译.md`

### paper 2609.37590-focus-decision-preserving-context-compression — FOCUS: Training-Free Decision-Preserving Context Compression for LLM Agents

- **状态**: ✅ 全文翻译
- **核心观点**: 把压缩重述为因果决策保持 + 信息瓶颈 / training-free 纯测试时 / 峰值上下文降最多 48%、依赖降 73%、任务成功率提升最多 8.9 个百分点 / AppWorld 56.0% → 64.9%
- **评审状态**: 预印本 (arXiv comment 为 "Preprint. Under Review")
- **文件**: `reference/papers/context-compression/2609.37590-focus-decision-preserving-context-compression_摘要.md`, `reference/papers/context-compression/2609.37590-focus-decision-preserving-context-compression_全文翻译.md`

### paper 2609.29875-when-can-agents-forget-their-reasoning — When Can Agents Forget Their Reasoning? ICLR for Long-Horizon Agent Context Compression

- **状态**: ✅ 全文翻译
- **核心观点**: 冻结代理熵给推理块排序, 只删 reasoning 而保住 action / tool call / observation / 260 个 WorkBuddyBench 任务上平均奖励 0.699 → 0.718 / input / output / cache read token 分别降 25.5% / 14.4% / 33.3% / 轨迹放大效应
- **评审状态**: 预印本 (arXiv comment 只写 "30 pages"; 标题里的 "ICLR" 是作者写在标题里的字样, 不代表被接收)
- **文件**: `reference/papers/context-compression/2609.29875-when-can-agents-forget-their-reasoning_摘要.md`, `reference/papers/context-compression/2609.29875-when-can-agents-forget-their-reasoning_全文翻译.md`

### paper 2611.25123-forget-freely-grep-later-lossless-memory — Forget Freely, Grep Later: Lossless, Index-Free Memory for Long-Horizon LLM Agents

- **状态**: ✅ 全文翻译
- **核心观点**: append-only 纯文本日志 + 正则搜索工具, 无 embedding / 无索引 / 无抽取模型 / ContextBench 上 95–97%, 有损基线最高 21% / 比摘要式 SUPO 在 BCP-Multi 高 8.8 个百分点
- **评审状态**: 预印本 (arXiv comment 只有页数与共同作者说明)
- **文件**: `reference/papers/context-compression/2611.25123-forget-freely-grep-later-lossless-memory_摘要.md`, `reference/papers/context-compression/2611.25123-forget-freely-grep-later-lossless-memory_全文翻译.md`

### paper 2512.14244-from-context-to-edus — From Context to EDUs: Faithful and Structured Context Compression via Elementary Discourse Unit Decomposition

- **状态**: ✅ 全文翻译
- **核心观点**: structure-then-select / LingoEDU 把线性文本切成锚定源索引的 EDU 结构关系树 / 轻量排序模块选相关子树再线性化 / 发布 248 篇人工标注的 StructBench
- **评审状态**: 预印本 (arXiv comment 与 journal_ref 均为空。存档 PDF 为 v1, arXiv latest v4 差异很大, 留档对齐翻译所依据的 v1)
- **文件**: `reference/papers/context-compression/2512.14244-from-context-to-edus_摘要.md`, `reference/papers/context-compression/2512.14244-from-context-to-edus_全文翻译.md`

### paper 2510.11967-context-folding-long-horizon-agent — Scaling Long-Horizon LLM Agent via Context-Folding

- **状态**: ✅ 全文翻译
- **核心观点**: agent 主动分叉成子轨迹、完成后折叠只留结论 / FoldGRPO 端到端 RL 加过程奖励 / 活跃上下文小 10 倍, 优于摘要式上下文管理
- **评审状态**: 预印本 (arXiv comment 与 journal_ref 均为空)
- **文件**: `reference/papers/context-compression/2510.11967-context-folding-long-horizon-agent_摘要.md`, `reference/papers/context-compression/2510.11967-context-folding-long-horizon-agent_全文翻译.md`

### paper 2506.15841-mem1-memory-reasoning-long-horizon — MEM1: Learning to Synergize Memory and Reasoning for Efficient Long-Horizon Agents

- **状态**: ✅ 全文翻译
- **核心观点**: 端到端 RL 维持恒定大小的共享内部状态, 同时承担记忆巩固与推理 / 把已有数据集组合成任意复杂任务序列 / 16 目标多跳 QA 上 7B 相对 14B 基座提升 3.5 倍、内存用量降到 1/3.7
- **评审状态**: 预印本 (arXiv comment 与 journal_ref 均为空)
- **文件**: `reference/papers/context-compression/2506.15841-mem1-memory-reasoning-long-horizon_摘要.md`, `reference/papers/context-compression/2506.15841-mem1-memory-reasoning-long-horizon_全文翻译.md`

### paper 2609.08273-memforest-eventtree-progressive-merging — MemForest: Efficient Agent Memory Management via EventTree Partitioning and Progressive Merging

- **状态**: ✅ 全文翻译
- **核心观点**: 全局语义相似度 + 局部时间连续性切事件单元 / 最大生成树 EventTree + 渐进合并 / anchor 引导的传播检索 / Mem0 上压缩 50% 保留 97.1% 性能、检索加速 1.89 倍; M3-Agent 上保留 99.7%、加速 2.24 倍
- **评审状态**: arXiv comment 标注 "NeurIPS26" (journal_ref 为空, 正文无正式录用声明)
- **文件**: `reference/papers/context-compression/2609.08273-memforest-eventtree-progressive-merging_摘要.md`, `reference/papers/context-compression/2609.08273-memforest-eventtree-progressive-merging_全文翻译.md`

### 14.1 这一批的做法与教训

做法与上一批 (见 §12.1) 相同: 每篇配一个子代理, 同时产出中文摘要与全文翻译;
PDF 全部从 arXiv 下载并校验 `%PDF-` magic bytes, 文本用 PyMuPDF 抽取后交给子代理;
评审状态一律按 arXiv 元数据标注。

这一批多出来三件事:

1. **留档的 PDF 版本必须与翻译对齐, 而不是与 arXiv 的 latest 对齐。**
   本批有 2 篇的 latest 不是存档版: `2512.14244` 的 latest 是 v4 (与 v1 的抽取文本相似度 0.54,
   新增 "Fixed-Doc QA" 一节并重排了方法与实验章节), `2510.00615` 的 v3 是 ICML 2026 的 camera-ready
   (PMLR 306, 扉页版式都变了)。**留档对齐的是翻译所依据的版本**, 并在两份文件里写明
   「arXiv latest 是哪一版、差在哪里」。理由: 仓里这三件套 (PDF / 摘要 / 全文翻译) 对不上号,
   比留一个旧版本更糟。
2. **笔记之间要互相校对。** 这一批里有一篇笔记把 Java 侧 `ForgettingPolicy` 判成
   「没有生产调用方」, 另一篇读源码时发现它其实由 `MemoryLifecycle.runPeriodicDecay` 调用、
   由 `DaemonRunner` 装配 —— **错的是先写的那篇**, 而且与仓库里更早批次的笔记结论相反。
   同批笔记之间、以及与旧批次之间的说法冲突, 必须逐条对源码。
3. **论文自己的数字也得复算, 而且口径要读到最窄的那一层。** 这一批核出:
   `2611.25123` 的「有损基线最高 21%」只对得上 SUPO 与 Masking 两栏, 同一张表里
   **MemGPT 在 ContextBench KV 上是 99.9%, 比 GrepMem 自己的 97.4% 还高**;
   `2611.06445` 有四处正文数字与它自己的表对不上; `2512.14244` 的 Table 3 有 9 行的
   Δ 列按表头公式复算不符, 附录 A 还混进了另一篇论文的正文。

## 15. Task Decomposition & Delegation (9 篇) — `task-decomposition/`

### paper 2612.00386-dependency-aware-task-decomposition-parallel-serverless — Dependency-Aware Task Decomposition and Parallel Multi-LLM Execution on Serverless Workflows

- **状态**: ✅ 全文翻译
- **核心观点**: 任务拆成依赖图 / 按子任务干的是哪种计算分派强-中-轻三档模型 / 整图编译成 Step Functions 的一个并行状态 / 并行降延迟 22%、加分级后加速 1.47×、成本比并行基线低 7–9%; 但并行成本 +5%(计费的等待时间 67% 花在等前驱)、四个配置都只解 15–16 道且无一道 hard 题被解出、降级到 Claude Sonnet 4.5 反而比 GPT-5.2 贵 3.5 倍
- **评审状态**: arXiv comment 标注 "Accepted at the Second International Workshop on AI and Serverless Computing"(即 WoAIS '26)，journal_ref 为空
- **文件**: `reference/papers/task-decomposition/2612.00386-dependency-aware-task-decomposition-parallel-serverless_摘要.md`, `reference/papers/task-decomposition/2612.00386-dependency-aware-task-decomposition-parallel-serverless_全文翻译.md`

### paper 2506.15451-agentgroupchat-v2-divide-and-conquer — AgentGroupChat-V2: Divide-and-Conquer Is What LLM-Based Multi-Agent System Need

- **状态**: ✅ 全文翻译
- **核心观点**: 查询管理器把请求拆成任务森林 / 父子双向依赖 + 无依赖子树并行分发 / 分工越细加智能体越多越好、分工越粗加智能体越差 / GSM8K 91.50%、AIME 30.4%、HumanEval pass@1 79.20%; 但摘要的「5.6 个百分点」是跨模型比较(同模型只差 0.68)、AIME「接近翻倍」实为 1.52 倍、MATH L5 的 +11.56 只在 Llama 一行、Level 3/4 输给基线、常识推理上是净负担、pass@1 最高而 pass@5 被 ReAct 反超
- **评审状态**: 预印本，未见同行评审 (arXiv comment 与 journal_ref 均为空)
- **文件**: `reference/papers/task-decomposition/2506.15451-agentgroupchat-v2-divide-and-conquer_摘要.md`, `reference/papers/task-decomposition/2506.15451-agentgroupchat-v2-divide-and-conquer_全文翻译.md`

### paper 2608.05791-two-tier-inference-time-parallelism-multi-agent — A Two-Tier Perspective on Inference-Time Parallelism in Multi-Agent LLM Systems

- **状态**: ✅ 全文翻译
- **核心观点**: 推理期并行分两层——任务层的副本并行(换准确率)与路径内的结构并行(换延迟) / 两者非线性叠加、参数双向非单调 / GAIA 上准确率与延迟双改善但 token 升到 1.25×–2.60×; 但「三个级别准确率都更高」不成立(FVES 一族三个级别全部低于基线)、「耗时降 15–40%」只覆盖 18 格里的 6 格、「OHG 差距更小」只在 L1 成立
- **评审状态**: arXiv comment 标注 ICML 2026 (journal_ref 为空)；PDF 首页带 ICML 论文集版式声明 (PMLR 306, 2026)
- **文件**: `reference/papers/task-decomposition/2608.05791-two-tier-inference-time-parallelism-multi-agent_摘要.md`, `reference/papers/task-decomposition/2608.05791-two-tier-inference-time-parallelism-multi-agent_全文翻译.md`

### paper 2609.22682-self-organizing-agent-teams-reason-together — Self-Organizing Agent Teams Learn to Reason Together

- **状态**: ✅ 全文翻译
- **核心观点**: 角色与分工从协作过程里长出来 / 离线反思过去的协作学出可复用的团队策略再冻结迁移 / 数学与物理套件平均 66.7%、比最强单成员高 17.9 个点、比最强者等算力单模型推理高 8.0 个点; 但知识与逻辑套件上覆盖 87.9% 而准确率只有 72.8%、低于 routing oracle 的 79.6% —— 「造得出」与「认得出」是两个独立瓶颈 / 可演示性与协作收益的秩相关 ρ=0.90(精确置换 p=0.005)
- **评审状态**: 预印本，未见同行评审 (arXiv comment 为 "Preprint"，journal_ref 为空)
- **文件**: `reference/papers/task-decomposition/2609.22682-self-organizing-agent-teams-reason-together_摘要.md`, `reference/papers/task-decomposition/2609.22682-self-organizing-agent-teams-reason-together_全文翻译.md`

### paper 2610.04902-self-evaluating-recursive-agents — Self-Evaluating Recursive Agents

- **状态**: ✅ 全文翻译
- **核心观点**: 把递归 agent 的训练拆成分解/求解/评估三件事各配一个信号 / 评估不用外部裁判逐节点打分，改为同一策略派发前先写加权 rubric 再据此打分 / 收益来自「训练策略学会写对齐的 rubric」而非「自评」本身 / 相对 RAO 在 TextCraft-Synth 与 TextWorld-Sync 上高 5.38 与 13.14 分、训练后自评超过外部裁判 1.74 分、推理期 rubric 引导树搜索再加 2.43 分; 但相对同族最强的 SERA w/o D 在 TextCraft 上反而低 0.53、「分数离散度」奖励把 74.84 打到 65.77
- **评审状态**: 预印本，未见同行评审 (arXiv comment 与 journal_ref 均为空，正文只有可复现性声明)
- **文件**: `reference/papers/task-decomposition/2610.04902-self-evaluating-recursive-agents_摘要.md`, `reference/papers/task-decomposition/2610.04902-self-evaluating-recursive-agents_全文翻译.md`

### paper 2610.41564-verify-backtrack-loop-precondition-recovery — Verify–Backtrack Loop: Structured Precondition Recovery for Long-Horizon Language Agents

- **状态**: ✅ 全文翻译
- **核心观点**: 恢复被写成自由文本，缺少把终端目标/当前目标/失败来源串起来的显式控制状态 / VBL 做成有界目标栈 + 双视野验证 + 带类型失败归因 + 四种显式控制操作(PUSH/POP/retry/BACKTRACKTO) / AppWorld 上相对 ReAct 最多 +22.07 个百分点、12 个「模型 × 基准」组合全为正; 消融的 24 个格里有 11 格掉到 ReAct 基线以下 / 控制层开销让 ScienceWorld 上每解出一个任务的 token 从 200.7 涨到 342.9
- **评审状态**: 预印本，未见同行评审 (arXiv comment 与 journal_ref 均为空，正文与附录无任何录用声明)
- **文件**: `reference/papers/task-decomposition/2610.41564-verify-backtrack-loop-precondition-recovery_摘要.md`, `reference/papers/task-decomposition/2610.41564-verify-backtrack-loop-precondition-recovery_全文翻译.md`

### paper 2611.33822-metadecomp-adaptive-task-decomposition — MetaDecomp: Adaptive Task Decomposition as Procedural Memory

- **状态**: ✅ 全文翻译
- **核心观点**: 把「怎么分解」当成程序性记忆来学 / 外层循环从成功轨迹同时学出状态空间与挂在状态对之间的转移 DAG / 内层循环用冻结记忆生成当前任务的分解并按环境反馈在线改写 / 粒度是学出来的、结构是「状态图 + 边上挂程序 DAG」
- **评审状态**: 预印本，未见同行评审 (arXiv comment 与 journal_ref 均为空，PDF 页眉印 "Preprint"，摘要与可复现性声明写 "Code will be released upon acceptance")
- **文件**: `reference/papers/task-decomposition/2611.33822-metadecomp-adaptive-task-decomposition_摘要.md`, `reference/papers/task-decomposition/2611.33822-metadecomp-adaptive-task-decomposition_全文翻译.md`

### paper 2611.01840-self-evolving-workflows-semantic-decomposition — Self-Evolving Agentic Workflows via Semantic Decomposition of Complex Tasks

- **状态**: ✅ 全文翻译
- **核心观点**: 把复杂交互任务拆成带显式适用条件的子任务树 / 每个子任务挂一个可直接执行的程序 / agent 拿执行反馈去改写程序本身 / GLEE 议价-谈判-说服三个环境 725 次迭代，最终工作流里 98–100% 的最终决策由代码给出、局部决策均值 0.118–0.198 ms; 但论文自己承认没有受控对比，「演化带来多少收益」没有量化
- **评审状态**: 预印本，未见同行评审 (元数据无 comment 与 journal_ref；PDF 页脚是 NeurIPS 2026 的 workshop 分类页脚，摘要与可复现性声明写 "Code will be released upon acceptance")
- **文件**: `reference/papers/task-decomposition/2611.01840-self-evolving-workflows-semantic-decomposition_摘要.md`, `reference/papers/task-decomposition/2611.01840-self-evolving-workflows-semantic-decomposition_全文翻译.md`

### paper 2610.39193-goal-aware-dynamic-multi-agent-collaboration — Goal-Aware Dynamic Multi-Agent Collaboration

- **状态**: ✅ 全文翻译
- **核心观点**: 先审计再设计 —— 193 条轨迹 4,842 步上，验证与任务成功关联最强却来得最晚（验证占输出至多 14%、按验证占比三等分通过率 36%→74%），上下文里与当前职责相关的比例一路掉（前序步数约 5→约 30，相关的只 1.4→3.0）/ 把职责分给不同 agent 不自动解决问题：偏轨率是单 agent 的 2–5 倍、4%–30% 的交换消息对接收方无关、新 agent 头两步失败率最高是后续步的 2.3 倍 / GAD 用增长执行图组织子任务与依赖，节点保留目标与验收条件，分解必须引用一条先前执行步骤、控制器只做规则校验不做额外模型推理，最后用独立上下文的语义验收器逐条检查验收条件 / Terminal-Bench 2.1 71.9%（对最强单 agent +14.6 个百分点）、Hard-51 66.7%（对最强 MAS 基线 +23.6 个百分点），消融去掉目标感知或动态协作四种设置全掉分; 但论文结论句把最大增益写成「up to 6.7 个百分点」，与正文 §5.2 和表自相矛盾（应为 23.6 个百分点），Qwen3.7-Plus 在 89 题里只分解了 2 题，父节点不会因为子节点完成就变成已验证，成本对比的前提是按 agent 记账（GAD 每题约 50k 对多 agent 基线 105–170k，但单 agent 那一行 GAD 58k 对基线 57k）
- **评审状态**: 预印本，未见同行评审 (arXiv abs 页面无 Comments 字段、无 Journal ref，正文没有录用或发表声明；DOI 是 arXiv 自动分配的 10.48550/arXiv.2610.39193)
- **文件**: `reference/papers/task-decomposition/2610.39193-goal-aware-dynamic-multi-agent-collaboration_摘要.md`, `reference/papers/task-decomposition/2610.39193-goal-aware-dynamic-multi-agent-collaboration_全文翻译.md`

### 15.1 这一批的做法与教训

做法与前两批 (见 §12.1 / §14.1) 同构: 每篇配一个子代理，同时产出中文摘要与全文翻译；
PDF 全部从 arXiv 下载并校验 `%PDF-` magic bytes，文本用 PyMuPDF 抽取后交给子代理；
评审状态一律按 arXiv 元数据标注，comment 有会议名但 journal_ref 为空的一律写成「arXiv comment 标注 XXX」而不是「已被接收」。

这一批多出来三件事:

1. **「类存在」与「生产在跑」的差别，这次用可达性闭包算，不再靠人眼扫。**
   做法: 从仓里**每一个** `Main.java`（CLI / A2A / ACP / code / talon 五个模块各有一个）与 `DaemonRunner` 出发，
   沿类名引用做传递闭包，剥掉注释，只认 `new` / `builder()` / `of*(...)` 构造点，
   再看构造点所在文件是否落在闭包里。对照组是已知在跑的类（`TodoWriteTool` / `AgentTool` /
   `TodoRunController` / `StreamingToolExecutor` / `ResumePlanner`）—— 全部命中，判定才算可信。
   **这套判定纠正了一处「以为它是孤儿、其实不是」**：`GlobalPlan` 与 `HierarchicalExecutor`
   由 `PaperCompatRpc` 构造、随 `DaemonRunner` 在生产里注册，只是挂在 paper-compat 的 RPC 端点上，
   主 agent 循环走不到。**准确的说法不是「死代码」，是「装配在兼容面里、而兼容面不在主路径上」** ——
   后者更隐蔽：死代码让人忽略它，兼容面里的死代码让人以为它可用。
2. **论文自己的摘要与表格会打架，摘要尤其。**
   本批逐篇复算出: `2506.15451` 的「超过最好基线 5.6 个百分点」是跨模型比较（同模型只差 0.68）、
   AIME「接近翻倍」实为 1.52 倍、正文把 Llama 的 30.4 写成了 Qwen 的数；
   `2608.05791` 的三句主结论（准确率全面提升 / 耗时降 15–40% / OHG 差距更小）都与表 1 的 FVES 行冲突；
   `2612.00386` 的「22%」是几何平均口径而同句的中位延迟口径是 20.0%、「理想 86%」复算为 81.5%；
   `2610.04902` 的「+5.38/+13.14」只对 RAO 成立、对同族最强的 SERA w/o D 在 TextCraft 上反而低 0.53；
   `2609.22682` 的正文与附录阶段数差一、「指定终稿人」在附录里根本不存在。
   **照抄论文的摘要 ≠ 引用正确**，这条在第三批上再次成立。
3. **「没接线」有两种，后果不同。**
   一种是**数据形状没接**（`DagPlan` 那套依赖图能力在 SDK 里，主引擎用不上）；
   一种是**保护机制没接**（`AgentTool` 的 `MAX_DEPTH = 2` —— 拒绝分支在生产路径上走不到，
   因为 `subagent_depth` 这个键**在活跃源码树里只有一处读取与一个测试，全树没有写入方**）。
   后者更危险：它不是「少一个功能」，是「你以为有闸门，其实没有」。
