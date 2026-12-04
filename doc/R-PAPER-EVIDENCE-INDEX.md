# R-PAPER-EVIDENCE-INDEX: AI Agent Paper 证据索引

> **目的**: 把 46 篇 AI Agent / Multi-Agent / Tool Use / Memory / Safety / Planning 主题 arXiv paper 的核心观点
> 按主题分类索引, 跟 AetherCode 实现状态一一对照。后续 paper 增量更新直接 append 到本文件, 不另开新文件。

**更新日期**: 2026-12-04
**覆盖范围**: 66 篇 paper, 10 大主题 (本轮新增 10 篇 agent 记忆主题论文)
**关联工程**: aethercode-orchestration (Tier-3 compat 17 类), aethercode-evals (9 benchmark 端到端), aethercode-memory

---

## 0. Paper 清单 (按主题分类)

| 主题 | Paper 数量 | Paper IDs |
|---|---:|---|
| Multi-Agent Architecture | 6 | 2512.08296-scaling-agent-systems, 2506.12508-agentorchestra, 2601.01743-ai-agent-systems-architectures, 2501.06322, 2510.26352-geometry-of-dialogue-team-composition, 2502.12110-a-mem |
| Tool Use & Reflection | 6 | 2506.04625-tool-mvr, 2505.20670-mirror-reflection, 2608.04719, 2603.22862, 2509.18847, **2303.11366-reflexion** |
| Planning & Reasoning | 9 | 2503.09572-plan-and-act, 2504.16563-goalact, 2511.09030-maker-million-step, 2410.07869-worFBench, 2508.17281-from-language-to-action-llm-agents, 2601.07577-tdp-task-decoupled-planning, 2603.09716-autoagent-evolving-cognition, 2604.05939-cva-context-value-action, 2605.22138-sr2am-self-regulated-planning |
| Memory & Continual | 21 | 2501.07278-lifelong-learning-llm-agents, 2512.13564v2, 2508.03341, 2503.03459-umm-unified-mind-model, 2602.07755-alma-meta-learning-memory, 2603.24639-erl-experiential-reflective, 2604.04503-mia-memory-intelligence, 2604.12179-agemem-unified-lt-st, 2604.21725-ael-evolving-learning, 2605.21951-molem-latent-memory-moe, 2606.06787-admem-3-memory-types, 2607.01224-automem-memory-as-skill, 2607.20064-pro-long-programmatic-memory, 2608.28978-selective-forgetting-graph-memory, **2304.03442-generative-agents**, **2305.10250-memorybank**, **2307.03172-lost-in-the-middle**, **2310.08560-memgpt**, **2504.19413-mem0**, **2601.22528-darwinian-memory**, **2604.03571-selective-forgetting-for-reasoning-models** |
| Safety & Alignment | 4 | 2510.05442-arlas, 2508.01332-blocka2a, 2604.18133-mas-lfm-futures, 2601.11327-small-vs-large-agents-iclr2026 |
| Protocol & Interop | 4 | 2505.02279-agent-interop-protocols-survey, 2506.01804-mcp-a2a-framework, 2502.16750, 2602.08009-raps-ad-hoc-networking-mas |
| Cognitive Architecture | 4 | 2505.07087, 2603.13256-rederef-training-free-probabilistic, 2602.00994-dart-reasoning-vs-tool-use-disentangle, 2602.23720-auton-framework-snapchat |
| Survey / Holistic | 5 | 2510.25445-agentic-ai-comprehensive-survey, 2508.10146-agentic-ai-frameworks-architectures, 10.1007-s11831-026-10675-8-holistic-review-agentic-ai, 2608.20379-multimodal-agentic-frameworks-survey, **2504.15965-from-human-memory-to-ai-memory** |
| Evaluation & Benchmark | 5 | 2512.12791-beyond-task-completion, 2510.22898, 2510.10472, 2601.12538-agentic-reasoning-survey-2026, **2410.10813-longmemeval** |
| Programmatic / Code Memory | 2 | 2508.10146-agentic-ai-frameworks-architectures, 2605.14892-beyond-individual-intelligence-LIFE-survey |
| **Total** | **66** | |

**中文全文翻译覆盖**: 49/66 (74%) — 本轮新增的 10 篇全部带 PDF + 中文摘要 + 全文翻译

---

## 1. Multi-Agent Architecture (6 篇)

### paper 2512.08296-scaling-agent-systems — Towards a Science of Scaling Agent Systems

- **状态**: ✅ 全文翻译
- **核心观点**: 5 architecture classification / 4.4× 17.2× error amplification / Hybrid recommendation
- **文件**: `reference/papers/2512.08296-scaling-agent-systems_摘要.md`, `reference/papers/2512.08296-scaling-agent-systems_全文翻译.md`

### paper 2506.12508-agentorchestra — AgentOrchestra: A Hierarchical Multi-Agent Framework for General Purpose Tasks

- **状态**: ✅ 全文翻译
- **核心观点**: 4-tier hierarchy / Planner→Admin→Specialists→Workers
- **文件**: `reference/papers/2506.12508-agentorchestra_摘要.md`, `reference/papers/2506.12508-agentorchestra_全文翻译.md`

### paper 2601.01743-ai-agent-systems-architectures — LLM Multi-Agent Systems: A Survey of Architectures and Evaluation

- **状态**: ❌ 未翻译
- **核心观点**: 5 evaluation dimensions / RobustSucc / LoopRate / 4 architectures
- **文件**: `reference/papers/2601.01743-ai-agent-systems-architectures_摘要.md`

### paper 2501.06322 — (placeholder)

- **状态**: ❌ 未翻译
- **文件**: `reference/papers/2501.06322_摘要.md`

### paper 2510.26352-geometry-of-dialogue-team-composition — Geometry of Dialogue: Team Composition from Optimal Transport

- **状态**: ✅ 全文翻译
- **核心观点**: Wasserstein distance for team composition
- **文件**: `reference/papers/2510.26352-geometry-of-dialogue-team-composition_摘要.md`, `reference/papers/2510.26352-geometry-of-dialogue-team-composition_全文翻译.md`

### paper 2502.12110-a-mem — A-MEM: Agentic Memory for LLM Agents

- **状态**: ✅ 全文翻译
- **核心观点**: Zettelkasten 5 link types / 50k notes
- **文件**: `reference/papers/2502.12110-a-mem_摘要.md`, `reference/papers/2502.12110-a-mem_全文翻译.md`

---

## 2. Tool Use & Reflection (6 篇)

### paper 2506.04625-tool-mvr — Tool-MVR: Multi-View Retrieval for Tool Selection

- **状态**: ✅ 全文翻译
- **核心观点**: multi-view retrieval for tool selection
- **文件**: `reference/papers/2506.04625-tool-mvr_摘要.md`, `reference/papers/2506.04625-tool-mvr_全文翻译.md`

### paper 2505.20670-mirror-reflection — Mirror: Self-Supervised Reflection for LLM Agents

- **状态**: ✅ 全文翻译
- **核心观点**: mirror reflection loop
- **文件**: `reference/papers/2505.20670-mirror-reflection_摘要.md`, `reference/papers/2505.20670-mirror-reflection_全文翻译.md`

### paper 2608.04719 — (placeholder)

- **状态**: ❌ 未翻译
- **文件**: `reference/papers/2608.04719_摘要.md`

### paper 2603.22862 — (placeholder)

- **状态**: ❌ 未翻译
- **文件**: `reference/papers/2603.22862_摘要.md`

### paper 2509.18847 — (placeholder)

- **状态**: ❌ 未翻译
- **文件**: `reference/papers/2509.18847_摘要.md`

### paper 2303.11366-reflexion — Reflexion: Language Agents with Verbal Reinforcement Learning

- **状态**: ✅ 全文翻译
- **评审状态**: 预印本 (PDF 首页自标 "Preprint. Under review.")
- **核心观点**: 口头强化学习 — 失败后写一条自然语言反思存进记忆，下一轮重试时把反思带上；宁可漏报也不接受假阳性
- **文件**: `reference/papers/2303.11366-reflexion_摘要.md`, `reference/papers/2303.11366-reflexion_全文翻译.md`

---

## 3. Planning & Reasoning (9 篇)

### paper 2503.09572-plan-and-act — Plan-and-Act: Two-Stage LLM Agent Planning

- **状态**: ✅ 全文翻译
- **核心观点**: 2-stage plan → act separation
- **文件**: `reference/papers/2503.09572-plan-and-act_摘要.md`, `reference/papers/2503.09572-plan-and-act_全文翻译.md`

### paper 2504.16563-goalact — GoalAct: Hierarchical Goal-Directed Agent (Tsinghua)

- **状态**: ✅ 全文翻译
- **核心观点**: 6 skills / partial re-plan / hierarchical goals
- **文件**: `reference/papers/2504.16563-goalact_摘要.md`, `reference/papers/2504.16563-goalact_全文翻译.md`

### paper 2511.09030-maker-million-step — MAKER: Million-Step Reasoning via Red-Flag Voting

- **状态**: ✅ 全文翻译
- **核心观点**: 5 red-flag rules / first-to-ahead-by-k / Θ(ln s) cost
- **文件**: `reference/papers/2511.09030-maker-million-step_摘要.md`, `reference/papers/2511.09030-maker-million-step_全文翻译.md`

### paper 2410.07869-worFBench — WorFBench: Benchmarking Agentic Workflow Generation

- **状态**: ✅ 全文翻译
- **核心观点**: workflow gen benchmark / 6 domains / 1600+ tasks
- **文件**: `reference/papers/2410.07869-worFBench_摘要.md`, `reference/papers/2410.07869-worFBench_全文翻译.md`

### paper 2508.17281-from-language-to-action-llm-agents — From Language to Action: LLM Agent Reasoning Survey

- **状态**: ❌ 未翻译
- **核心观点**: language-to-action survey
- **文件**: `reference/papers/2508.17281-from-language-to-action-llm-agents_摘要.md`

### paper 2601.07577-tdp-task-decoupled-planning — TDP: Task-Decoupled Planning for LLM Agents

- **状态**: ✅ 全文翻译
- **核心观点**: task decoupled planning
- **文件**: `reference/papers/2601.07577-tdp-task-decoupled-planning_摘要.md`, `reference/papers/2601.07577-tdp-task-decoupled-planning_全文翻译.md`

### paper 2603.09716-autoagent-evolving-cognition — AutoAgent: Evolving Cognition via Self-Play

- **状态**: ✅ 全文翻译
- **核心观点**: auto agent evolving
- **文件**: `reference/papers/2603.09716-autoagent-evolving-cognition_摘要.md`, `reference/papers/2603.09716-autoagent-evolving-cognition_全文翻译.md`

### paper 2604.05939-cva-context-value-action — CVA: Context-Value-Action Decomposition

- **状态**: ✅ 全文翻译
- **核心观点**: context value action
- **文件**: `reference/papers/2604.05939-cva-context-value-action_摘要.md`, `reference/papers/2604.05939-cva-context-value-action_全文翻译.md`

### paper 2605.22138-sr2am-self-regulated-planning — SR2AM: Self-Regulated Planning Agent

- **状态**: ✅ 全文翻译
- **核心观点**: self-regulated planning
- **文件**: `reference/papers/2605.22138-sr2am-self-regulated-planning_摘要.md`, `reference/papers/2605.22138-sr2am-self-regulated-planning_全文翻译.md`

---

## 4. Memory & Continual Learning (21 篇)

### paper 2501.07278-lifelong-learning-llm-agents — Lifelong Learning for LLM Agents

- **状态**: ❌ 未翻译
- **核心观点**: lifelong learning survey
- **文件**: `reference/papers/2501.07278-lifelong-learning-llm-agents_摘要.md`

### paper 2512.13564v2 — Memory in the Age of AI Agents (Survey)

- **状态**: ✅ 全文翻译
- **核心观点**: memory survey
- **文件**: `reference/papers/2512.13564v2_摘要.md`, `reference/papers/2512.13564v2_全文翻译.md`

### paper 2508.03341 — (placeholder)

- **状态**: ❌ 未翻译
- **文件**: `reference/papers/2508.03341_摘要.md`

### paper 2503.03459-umm-unified-mind-model — Unified Mind Model (UMM): A Cognitive Memory Architecture

- **状态**: ✅ 全文翻译
- **核心观点**: unified mind model
- **文件**: `reference/papers/2503.03459-umm-unified-mind-model_摘要.md`, `reference/papers/2503.03459-umm-unified-mind-model_全文翻译.md`

### paper 2602.07755-alma-meta-learning-memory — ALMA: Meta-Learning for Agent Memory

- **状态**: ✅ 全文翻译
- **核心观点**: meta learning memory
- **文件**: `reference/papers/2602.07755-alma-meta-learning-memory_摘要.md`, `reference/papers/2602.07755-alma-meta-learning-memory_全文翻译.md`

### paper 2603.24639-erl-experiential-reflective — ERL: Experiential Reflective Learning

- **状态**: ✅ 全文翻译
- **核心观点**: experiential reflective / heuristic extraction
- **文件**: `reference/papers/2603.24639-erl-experiential-reflective_摘要.md`, `reference/papers/2603.24639-erl-experiential-reflective_全文翻译.md`

### paper 2604.04503-mia-memory-intelligence — MIA: Memory Intelligence Analysis

- **状态**: ✅ 全文翻译
- **核心观点**: memory intelligence
- **文件**: `reference/papers/2604.04503-mia-memory-intelligence_摘要.md`, `reference/papers/2604.04503-mia-memory-intelligence_全文翻译.md`

### paper 2604.12179-agemem-unified-lt-st — AgeMem: Unified Long-Term / Short-Term Memory

- **状态**: ✅ 全文翻译
- **核心观点**: unified LT/ST memory
- **文件**: `reference/papers/2604.12179-agemem-unified-lt-st_摘要.md`, `reference/papers/2604.12179-agemem-unified-lt-st_全文翻译.md`

### paper 2604.21725-ael-evolving-learning — AEL: Agent Evolving Learning (Thompson Sampling 2026)

- **状态**: ✅ 全文翻译
- **核心观点**: Thompson Sampling / 9 variants / 'less is more'
- **文件**: `reference/papers/2604.21725-ael-evolving-learning_摘要.md`, `reference/papers/2604.21725-ael-evolving-learning_全文翻译.md`

### paper 2605.21951-molem-latent-memory-moe — MoleM: Latent Memory MoE

- **状态**: ✅ 全文翻译
- **核心观点**: latent memory MoE
- **文件**: `reference/papers/2605.21951-molem-latent-memory-moe_摘要.md`, `reference/papers/2605.21951-molem-latent-memory-moe_全文翻译.md`

### paper 2606.06787-admem-3-memory-types — AdMem: 3 Memory Types Architecture

- **状态**: ✅ 全文翻译
- **核心观点**: 3 memory types / procedural memory
- **文件**: `reference/papers/2606.06787-admem-3-memory-types_摘要.md`, `reference/papers/2606.06787-admem-3-memory-types_全文翻译.md`

### paper 2607.01224-automem-memory-as-skill — AutoMem: Memory as a Skill

- **状态**: ✅ 全文翻译
- **核心观点**: memory as skill
- **文件**: `reference/papers/2607.01224-automem-memory-as-skill_摘要.md`, `reference/papers/2607.01224-automem-memory-as-skill_全文翻译.md`

### paper 2607.20064-pro-long-programmatic-memory — ProLong: Programmatic Long-Term Memory

- **状态**: ✅ 全文翻译
- **核心观点**: programmatic memory
- **文件**: `reference/papers/2607.20064-pro-long-programmatic-memory_摘要.md`, `reference/papers/2607.20064-pro-long-programmatic-memory_全文翻译.md`

### paper 2608.28978-selective-forgetting-graph-memory — Selective Forgetting in Graph Memory

- **状态**: ✅ 全文翻译
- **核心观点**: selective forgetting / graph memory
- **文件**: `reference/papers/2608.28978-selective-forgetting-graph-memory_摘要.md`, `reference/papers/2608.28978-selective-forgetting-graph-memory_全文翻译.md`

### paper 2304.03442-generative-agents — Generative Agents: Interactive Simulacra of Human Behavior

- **状态**: ✅ 全文翻译
- **评审状态**: 同行评审 — 正文以 ACM UIST '23 论文集版本排版 (arXiv 元数据的 `comment` / `journal_ref` 未标注接收信息)
- **核心观点**: 记忆流 → 反思 → 规划三件套; 检索按 relevance + recency + importance 三项加权; 反思由累积重要度阈值触发
- **文件**: `reference/papers/2304.03442-generative-agents_摘要.md`, `reference/papers/2304.03442-generative-agents_全文翻译.md`

### paper 2305.10250-memorybank — MemoryBank: Enhancing Large Language Models with Long-Term Memory

- **状态**: ✅ 全文翻译
- **评审状态**: 预印本 (未见同行评审)
- **核心观点**: 遗忘曲线 (Ebbinghaus) 驱动的对话记忆; 维护一段长期记忆与一段短期记忆，检索时按衰减取回
- **文件**: `reference/papers/2305.10250-memorybank_摘要.md`, `reference/papers/2305.10250-memorybank_全文翻译.md`

### paper 2307.03172-lost-in-the-middle — Lost in the Middle: How Language Models Use Long Contexts

- **状态**: ✅ 全文翻译
- **评审状态**: 同行评审 — 已被 TACL 接收并于 2023 发表 (arXiv 元数据的 `journal_ref` 为空，接收信息来自 `comment`)
- **核心观点**: 位置鲁棒性 — 相关内容放在上下文中部时性能显著下降，最差位置与最好位置可差 30% 以上
- **文件**: `reference/papers/2307.03172-lost-in-the-middle_摘要.md`, `reference/papers/2307.03172-lost-in-the-middle_全文翻译.md`

### paper 2310.08560-memgpt — MemGPT: Towards LLMs as Operating Systems

- **状态**: ✅ 全文翻译
- **评审状态**: 预印本 (未见同行评审)
- **核心观点**: 分层记忆 / 虚拟上下文 — 主上下文与外部记忆之间换入换出，模型自己发出换出请求
- **文件**: `reference/papers/2310.08560-memgpt_摘要.md`, `reference/papers/2310.08560-memgpt_全文翻译.md`

### paper 2504.19413-mem0 — Mem0: Building Production-Ready AI Agents with Scalable Long-Term Memory

- **状态**: ✅ 全文翻译
- **评审状态**: 预印本 (arXiv 元数据的 `comment` / `journal_ref` 均为空)
- **核心观点**: LLM 决定新增 / 更新 / 删除 / 不动的写操作；检索只放相关条目进 prompt，省 token 与延迟
- **文件**: `reference/papers/2504.19413-mem0_摘要.md`, `reference/papers/2504.19413-mem0_全文翻译.md`

### paper 2601.22528-darwinian-memory — Darwinian Memory

- **状态**: ✅ 全文翻译
- **评审状态**: 预印本 (未见同行评审)
- **核心观点**: 用 ε-突变逃离局部最优的记忆演化；每次成功写入都触发一次带随机性的变异
- **文件**: `reference/papers/2601.22528-darwinian-memory_摘要.md`, `reference/papers/2601.22528-darwinian-memory_全文翻译.md`

### paper 2604.03571-selective-forgetting-for-reasoning-models — Selective Forgetting for Large Reasoning Models

- **状态**: ✅ 全文翻译
- **评审状态**: 预印本 (arXiv 元数据的 `comment` / `journal_ref` 均为空)
- **核心观点**: 训练期 machine unlearning — 定位 CoT 里与被遗忘知识相关的片段并替换成良性占位符；**与运行期的 agent 记忆条目删除不是一回事**
- **文件**: `reference/papers/2604.03571-selective-forgetting-for-reasoning-models_摘要.md`, `reference/papers/2604.03571-selective-forgetting-for-reasoning-models_全文翻译.md`

---

## 5. Safety & Alignment (4 篇)

### paper 2510.05442-arlas — ARLAS: Adversarial RL for Red Team Agent Safety

- **状态**: ✅ 全文翻译
- **核心观点**: adversarial RL red team / 4 attack classes
- **文件**: `reference/papers/2510.05442-arlas_摘要.md`, `reference/papers/2510.05442-arlas_全文翻译.md`

### paper 2508.01332-blocka2a — BlockA2A: Byzantine-Robust Agent2Agent Protocol

- **状态**: ✅ 全文翻译
- **核心观点**: 5 Byzantine rules / halt+revoke
- **文件**: `reference/papers/2508.01332-blocka2a_摘要.md`, `reference/papers/2508.01332-blocka2a_全文翻译.md`

### paper 2604.18133-mas-lfm-futures — MAS-LFM: Multi-Agent Safety via Large Foundation Models

- **状态**: ✅ 全文翻译
- **核心观点**: MAS LFM futures
- **文件**: `reference/papers/2604.18133-mas-lfm-futures_摘要.md`, `reference/papers/2604.18133-mas-lfm-futures_全文翻译.md`

### paper 2601.11327-small-vs-large-agents-iclr2026 — Small vs Large Agents (ICLR 2026)

- **状态**: ✅ 全文翻译
- **核心观点**: small vs large agents safety
- **文件**: `reference/papers/2601.11327-small-vs-large-agents-iclr2026_摘要.md`, `reference/papers/2601.11327-small-vs-large-agents-iclr2026_全文翻译.md`

---

## 6. Protocol & Interop (4 篇)

### paper 2505.02279-agent-interop-protocols-survey — Agent Interoperability Protocols Survey

- **状态**: ✅ 全文翻译
- **核心观点**: interop survey
- **文件**: `reference/papers/2505.02279-agent-interop-protocols-survey_摘要.md`, `reference/papers/2505.02279-agent-interop-protocols-survey_全文翻译.md`

### paper 2506.01804-mcp-a2a-framework — MCP-A2A: Unified Framework for Tool and Agent Interop

- **状态**: ✅ 全文翻译
- **核心观点**: MCP↔A2A bridge
- **文件**: `reference/papers/2506.01804-mcp-a2a-framework_摘要.md`, `reference/papers/2506.01804-mcp-a2a-framework_全文翻译.md`

### paper 2502.16750 — (placeholder)

- **状态**: ❌ 未翻译
- **文件**: `reference/papers/2502.16750_摘要.md`

### paper 2602.08009-raps-ad-hoc-networking-mas — RAPS: Ad-Hoc Networking for Multi-Agent Systems

- **状态**: ✅ 全文翻译
- **核心观点**: ad-hoc networking MAS
- **文件**: `reference/papers/2602.08009-raps-ad-hoc-networking-mas_摘要.md`, `reference/papers/2602.08009-raps-ad-hoc-networking-mas_全文翻译.md`

---

## 7. Cognitive Architecture (4 篇)

### paper 2505.07087 — (placeholder)

- **状态**: ❌ 未翻译
- **文件**: `reference/papers/2505.07087_摘要.md`

### paper 2603.13256-rederef-training-free-probabilistic — ReDeReF: Training-Free Probabilistic Reasoning

- **状态**: ✅ 全文翻译
- **核心观点**: training-free probabilistic
- **文件**: `reference/papers/2603.13256-rederef-training-free-probabilistic_摘要.md`, `reference/papers/2603.13256-rederef-training-free-probabilistic_全文翻译.md`

### paper 2602.00994-dart-reasoning-vs-tool-use-disentangle — DART: Disentangling Reasoning and Tool Use

- **状态**: ✅ 全文翻译
- **核心观点**: reasoning vs tool use
- **文件**: `reference/papers/2602.00994-dart-reasoning-vs-tool-use-disentangle_摘要.md`, `reference/papers/2602.00994-dart-reasoning-vs-tool-use-disentangle_全文翻译.md`

### paper 2602.23720-auton-framework-snapchat — Auton: Snap Cognitive Blueprint Framework

- **状态**: ✅ 全文翻译
- **核心观点**: cognitive blueprint / Snap
- **文件**: `reference/papers/2602.23720-auton-framework-snapchat_摘要.md`, `reference/papers/2602.23720-auton-framework-snapchat_全文翻译.md`

---

## 8. Survey / Holistic Review (5 篇)

### paper 2510.25445-agentic-ai-comprehensive-survey — Agentic AI: A Comprehensive Survey

- **状态**: ❌ 未翻译
- **核心观点**: comprehensive survey
- **文件**: `reference/papers/2510.25445-agentic-ai-comprehensive-survey_摘要.md`

### paper 2508.10146-agentic-ai-frameworks-architectures — Agentic AI Frameworks & Architectures

- **状态**: ❌ 未翻译
- **核心观点**: frameworks survey
- **文件**: `reference/papers/2508.10146-agentic-ai-frameworks-architectures_摘要.md`

### paper 10.1007-s11831-026-10675-8-holistic-review-agentic-ai — Holistic Review of Agentic AI (Springer)

- **状态**: ❌ 未翻译
- **核心观点**: holistic review
- **文件**: `reference/papers/10.1007-s11831-026-10675-8-holistic-review-agentic-ai_摘要.md`

### paper 2608.20379-multimodal-agentic-frameworks-survey — Multimodal Agentic Frameworks Survey

- **状态**: ❌ 未翻译
- **核心观点**: multimodal survey
- **文件**: `reference/papers/2608.20379-multimodal-agentic-frameworks-survey_摘要.md`

### paper 2504.15965-from-human-memory-to-ai-memory — From Human Memory to AI Memory: A Survey on Memory Mechanisms in the Era of LLMs

- **状态**: ✅ 全文翻译
- **评审状态**: 预印本 (PDF 首页自标 "Preprint. Under review."; `comment` 只有页数说明，非接收信息)
- **核心观点**: 按 object / form / time 三维度与八象限组织既有工作；人的记忆机制与 agent 记忆机制逐条对照
- **文件**: `reference/papers/2504.15965-from-human-memory-to-ai-memory_摘要.md`, `reference/papers/2504.15965-from-human-memory-to-ai-memory_全文翻译.md`

---

## 9. Evaluation & Benchmark (5 篇)

### paper 2512.12791-beyond-task-completion — Beyond Task Completion: Agent Assessment Framework

- **状态**: ✅ 全文翻译
- **核心观点**: agent assessment
- **文件**: `reference/papers/2512.12791-beyond-task-completion_摘要.md`, `reference/papers/2512.12791-beyond-task-completion_全文翻译.md`

### paper 2510.22898 — (placeholder)

- **状态**: ❌ 未翻译
- **文件**: `reference/papers/2510.22898_摘要.md`

### paper 2510.10472 — (placeholder)

- **状态**: ❌ 未翻译
- **文件**: `reference/papers/2510.10472_摘要.md`

### paper 2601.12538-agentic-reasoning-survey-2026 — Agentic Reasoning Survey 2026

- **状态**: ✅ 全文翻译
- **核心观点**: agentic reasoning survey
- **文件**: `reference/papers/2601.12538-agentic-reasoning-survey-2026_摘要.md`, `reference/papers/2601.12538-agentic-reasoning-survey-2026_全文翻译.md`

### paper 2410.10813-longmemeval — LongMemEval: Benchmarking Chat Assistants on Long-Term Interactive Memory

- **状态**: ✅ 全文翻译
- **评审状态**: 同行评审 — ICLR 2025 (arXiv `comment` 标注 "ICLR 2025")
- **核心观点**: 五类能力的长期交互记忆评测 (信息抽取 / 多会话推理 / 知识更新 / 时序推理 / 拒答) + 信息不足时显式拒答
- **文件**: `reference/papers/2410.10813-longmemeval_摘要.md`, `reference/papers/2410.10813-longmemeval_全文翻译.md`

---

## 10. Programmatic / Code Memory (2 篇)

### paper 2508.10146-agentic-ai-frameworks-architectures — (dup)

- **状态**: ❌ 未翻译
- **文件**: `reference/papers/2508.10146-agentic-ai-frameworks-architectures_摘要.md`

### paper 2605.14892-beyond-individual-intelligence-LIFE-survey — LIFE Survey: Beyond Individual Intelligence

- **状态**: ✅ 全文翻译
- **核心观点**: LIFE survey
- **文件**: `reference/papers/2605.14892-beyond-individual-intelligence-LIFE-survey_摘要.md`, `reference/papers/2605.14892-beyond-individual-intelligence-LIFE-survey_全文翻译.md`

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
