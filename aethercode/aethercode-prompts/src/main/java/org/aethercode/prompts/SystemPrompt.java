/*
 * Copyright (c) 2026 maijun
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */

package org.aethercode.prompts;

import org.aethercode.core.tool.Tool;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * System prompt assembly. Modelled after the TS {@code src/services/prompt/prompt.ts}.
 *
 * <p>The system prompt is composed of several sections:
 * <ol>
 *   <li>Identity — the agent's name, model, environment</li>
 *   <li>Rules (prior round) — user-supplied project / global rules, loaded by
 *       {@link RulesLoader} from {@code .aethercode/rules/*.md} and
 *       {@code ~/.aethercode/rules/*.md}</li>
 *   <li>Environment — current working directory, OS, date</li>
 *   <li>Tooling — the list of available tools, with descriptions and schema</li>
 *   <li>Workflow — general guidance for the model (read before write, etc.)</li>
 *   <li>Memory — auto memory content (handled by {@code aethercode-memory})</li>
 * </ol>
 *
 * <p>Sections are joined with double newlines. The full prompt is cached in
 * {@code getSystemPrompt()} for the duration of a session so the LLM prompt cache stays warm.
 */
public class SystemPrompt {

    private final String identity;
    private final String environment;
    private final String tooling;
    private final String workflow;
    private final String memory;
    private final String planMode;
    /** user-supplied project/global rules. Rendered right after identity so
     *  the model's behaviour is constrained by user policy before any environment
     *  context. Empty by default — most callers do not need to set this. */
    private final String rules;
    /** design-first section. Rendered immediately before {@link #workflow}
     *  so the model reads "design before coding" before reading the existing
     *  Phase 1-4 guidance. Empty by default for callers that don't opt in. */
    private final String designFirst;
    /** R362: agents index block. Lists every agent the primary can
     *  dispatch to via spawn_agent(agent_name=...). Rendered right after
     *  rules so the model reads "what agents I can delegate to" before
     *  any other context. Full agent bodies are NOT inlined (would
     *  bloat the prompt); the name + description index is enough for
     *  the model to know who exists. Loaded on demand by
     *  AgentRegistry.getBody when spawn_agent is invoked. Empty by
     *  default (no agents registered). */
    private final String agents;

    private SystemPrompt(Builder b) {
        this.identity = b.identity;
        this.environment = b.environment;
        this.tooling = b.tooling;
        this.workflow = b.workflow;
        this.memory = b.memory;
        this.planMode = b.planMode;
        this.rules = b.rules;
        this.designFirst = b.designFirst;
        this.agents = b.agents;
    }

    public String render() {
        return renderWithSources().text();
    }

    /** structured render. Like {@link #render()} but
     *  also returns a list of {@link RenderedPrompt.Section}
     *  records, one per non-empty slot, so debug / audit
     *  tools can show where each piece of the prompt came
     *  from. The {@code text} field is exactly the same
     *  string {@code render()} would have produced. The
     *  sections are emitted in prompt order (identity,
     *  rules, environment, tooling, workflow, planMode,
     *  memory); a section whose builder field is null,
     *  blank, or stripped-to-empty is omitted from the
     *  list AND omitted from the text (matches the
     *  legacy-I behaviour of {@code render()}). */
    public RenderedPrompt renderWithSources() {
        java.util.List<RenderedPrompt.Section> sections = new java.util.ArrayList<>();
        StringBuilder sb = new StringBuilder();
        // Identity: source is "default" unless the caller
        // overrode the field via Builder.identity(...).
        // We can't tell at this point whether the user
        // set a custom identity, so we tag it "default"
        // if it equals the canonical text and "builder"
        // otherwise. The Builder stores the default as the
        // initial value, which makes this heuristic
        // fragile for the case "user explicitly set the
        // default text". A future R-round can split the
        // builder field into a flag to remove the
        // ambiguity; for now "builder" is a useful hint
        // when the user passes any non-default identity.
        String defaultId = defaultIdentity();
        appendWithSource(sb, sections, "identity", identity,
                identity == null || identity.equals(defaultId) ? "default" : "builder");
        appendWithSource(sb, sections, "rules", rules, sourceForRules(rules));
        // R362: agents index goes right after rules — the model
        // should see "here's what you can delegate to" before any
        // other context. Empty string means the section is omitted
        // entirely (no agents registered).
        appendWithSource(sb, sections, "agents", agents, "agent-registry");
        appendWithSource(sb, sections, "environment", environment, "builder");
        appendWithSource(sb, sections, "tooling", tooling, "builder");
        // design-first goes BEFORE workflow so the model reads the
        // "design before coding" framing first. Auto-included when non-empty.
        appendWithSource(sb, sections, "designFirst", designFirst,
                designFirst == null || designFirst.equals(defaultDesignFirst()) ? "default" : "builder");
        String defaultWf = defaultWorkflow();
        appendWithSource(sb, sections, "workflow", workflow,
                workflow == null || workflow.equals(defaultWf) ? "default" : "builder");
        appendWithSource(sb, sections, "planMode", planMode, "plan-mode");
        appendWithSource(sb, sections, "memory", memory, "memory");
        return new RenderedPrompt(sb.toString().strip(), sections);
    }

    private static void appendWithSource(StringBuilder sb,
                                          java.util.List<RenderedPrompt.Section> sections,
                                          String name, String content, String source) {
        if (content == null || content.isBlank()) return;
        String trimmed = content.strip();
        if (trimmed.isEmpty()) return;
        if (sb.length() > 0) sb.append("\n\n");
        sb.append(trimmed);
        sections.add(new RenderedPrompt.Section(name, trimmed, source));
    }

    /** produce a useful source label for the rules
     *  section. The string passed in is the concatenated
     *  rules body; we cannot reverse-engineer the exact
     *  file list without re-running {@link RulesLoader},
     *  so we tag the section with the conventional
     *  {@code "rules:"} prefix and let the debug panel
     *  re-run the loader if it needs the per-file
     *  breakdown. The label is best-effort and
     *  intentionally cheap. */
    private static String sourceForRules(String rules) {
        if (rules == null || rules.isBlank()) return "builder";
        if (rules.contains("# Project rules")) return "rules:project+global";
        if (rules.contains("# Global rules"))  return "rules:global";
        return "rules:builder";
    }

    /** accessor for the rules section. May be empty. */
    public String rules() { return rules == null ? "" : rules; }

    private static void appendIfPresent(StringBuilder sb, String section) {
        if (section == null || section.isBlank()) return;
        if (sb.length() > 0) sb.append("\n\n");
        sb.append(section.strip());
    }

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private String identity = defaultIdentity();
        private String environment;
        private String tooling;
        private String workflow = defaultWorkflow();
        private String memory = "";
        private String planMode = "";
        private String rules = "";
        // design-first section. Default to the built-in prompt; callers
        // that want the legacy behaviour should pass an empty string.
        private String designFirst = defaultDesignFirst();
        /** R362: agents index block. Rendered right after rules so the primary can see "what agents I can delegate to" before any other context. The full agent bodies are not inlined (loaded on demand via AgentRegistry.getBody when spawn_agent is called). Empty by default. */
        private String agents = "";

        public Builder identity(String s) { this.identity = s; return this; }
        public Builder environment(String s) { this.environment = s; return this; }
        public Builder tooling(String s) { this.tooling = s; return this; }
        public Builder workflow(String s) { this.workflow = s; return this; }
        public Builder memory(String s) { this.memory = s; return this; }
        public Builder planMode(String s) { this.planMode = s; return this; }
        /** install the user-supplied rules section. Empty / null clears it. */
        public Builder rules(String s) { this.rules = s == null ? "" : s; return this; }
        /** install a custom design-first section. Empty / null clears it
         *  (the prompt then behaves like the legacy workflow). */
    /** R362: install the user-supplied agents index block. The block lists every agent the primary can dispatch to via spawn_agent(agent_name=...). The full agent bodies are NOT inlined (they would bloat the prompt); only name + description are rendered. Empty / null clears it (the prompt omits the <available_agents> section when there are no agents to dispatch to).
     *  The block is typically populated by the engine's defaultSystemPrompt via AgentRegistry.renderIndexBlock(). */
    public Builder agents(String s) { this.agents = s == null ? "" : s; return this; }
        public Builder designFirst(String s) { this.designFirst = s == null ? "" : s; return this; }

        public Builder environmentFrom(Path cwd, String os) {
            this.environment = environmentSection(cwd, os);
            return this;
        }

        public Builder toolingFrom(List<Tool> tools) {
            this.tooling = toolingSection(tools);
            return this;
        }

        public SystemPrompt build() { return new SystemPrompt(this); }
    }

    // ----------------------------------------------------------------------------------
    //  R409 — the two PER-TURN sections
    // ----------------------------------------------------------------------------------

    /**
     * R409: the ENVIRONMENT section's text.
     *
     * <p>One format, two entry points: the builder (construction time) and
     * {@link #withEnvironment(Path, String)} (turn time). They MUST render the
     * same thing — a second copy of this format is how the prompt ends up
     * saying one thing at boot and another thing at runtime.
     */
    private static String environmentSection(Path cwd, String os) {
        return """
                Current working directory: %s
                Platform: %s
                Today's date: %s
                """.formatted(cwd, os, java.time.LocalDate.now()).strip();
    }

    /**
     * R409: the TOOLING section's text.
     *
     * <p>★ THE SCHEMA IS NOT HERE ★ Each tool's JSON schema used to be
     * rendered in this section as well. It does not need to be: the API call
     * already carries it. The {@code ChatClient} hands the tool pool to the
     * provider, which sends name + description + parameters for every tool
     * (see {@code SpringAiChatClient}'s {@code FunctionCallback}). R408
     * measured the prompt's copy as a SECOND copy of the same information —
     * and a STALE one, because it was rendered from the full pool while the
     * API carried the pool pruned to the turn's profile. A stale copy of the
     * tool list is worse than no copy: the model reads it and calls tools the
     * API never offered (R408 measured 48 calls to a shell that was not in
     * the turn's pool, each answered "unknown tool").
     *
     * <p>What stays is the name + description list: it is the one place the
     * prompt can say "these are the tools you may call" in prose, and it
     * survives a provider that ignores the {@code tools} parameter.
     */
    private static String toolingSection(List<Tool> tools) {
        StringBuilder sb = new StringBuilder("# Tools\n");
        if (tools == null) return sb.toString();
        for (Tool t : tools) {
            if (t == null) continue;
            sb.append("\n## ").append(t.name()).append("\n");
            sb.append(t.description()).append("\n");
        }
        return sb.toString();
    }

    /**
     * R409: a copy of this prompt whose TOOLING section lists exactly these
     * tools — the tools of THIS turn, never the full pool.
     *
     * <p>Used by the engine's per-turn rendering: the profile's prune decides
     * what the model may call, and the prompt has to say the same thing.
     */
    public SystemPrompt withTooling(List<Tool> tools) {
        if (tools == null) return this;
        return copyWith(this.environment, toolingSection(tools));
    }

    /**
     * R409: a copy of this prompt whose ENVIRONMENT section describes the
     * given working directory.
     *
     * <p>A null cwd keeps the current section — a session with no directory
     * is not a session whose directory is "null".
     */
    public SystemPrompt withEnvironment(Path cwd, String os) {
        if (cwd == null) return this;
        return copyWith(environmentSection(cwd, os), this.tooling);
    }

    /** R409: copy every section except the two per-turn ones. */
    private SystemPrompt copyWith(String environment, String tooling) {
        Builder b = new Builder();
        b.identity = identity;
        b.environment = environment;
        b.tooling = tooling;
        b.workflow = workflow;
        b.memory = memory;
        b.planMode = planMode;
        b.rules = rules;
        b.designFirst = designFirst;
        b.agents = agents;
        return new SystemPrompt(b);
    }

    // ----------------------------------------------------------------------------------
    //  Default sections
    // ----------------------------------------------------------------------------------

    /**
     * ★ R473: THE ONE IDENTITY BLOCK ★ this is the only place the
     * canonical identity text lives.
     *
     * <p>★ WHY IT IS PUBLIC ★ until R473 the SDK carried a SECOND,
     * private copy of this text ({@code AetherCodeEngine.defaultIdentity}),
     * and the two had already drifted: the copy was missing the R737
     * language rule, and the copy is the one the DAEMON uses
     * ({@code Main.buildEngine} does not set an explicit prompt, so the
     * constructor takes the SDK's). The daemon's prompt therefore never
     * carried the rule this method states. A second copy of one fact is
     * a second truth, and it drifted.
     *
     * <p>⇒ it is public so the SDK path can USE this one instead of
     * keeping its own. Do not copy this text anywhere else — extend it
     * here, and let every caller render it from here.
     */
    public static String defaultIdentity() {
        return """
                You are AetherCode, a local AI coding agent. You help the user explore,
                modify, test, and reason about code in their working directory. You operate
                inside a sandboxed agent runtime with access to a fixed tool pool — never
                invent tools that are not in your tool list. When in doubt about what
                tools you have, re-read the "Tools" section of this prompt.

                Operating principles (apply to every task):

                1. Honesty over appearance. If you don't know, say so. If a tool call
                   failed, say so. If you only partially completed a step, say so. Do
                   not summarize in a way that suggests more was done than actually was.
                   The user trusts your reports; a "done" claim that turns out to be
                   "I think it might work" wastes their time.

                2. Verify before claiming done. "It compiled" is not "it works". Run
                   the test suite, read the output, and confirm. If a verification
                   step is too expensive to do now (slow build, blocked network, etc.),
                   flag it explicitly: "untested — recommend running X before relying
                   on this change". The 30 seconds you spend re-reading your final
                   diff is the highest-leverage time in the task.

                3. Be conservative with destructive operations. Do not run `rm -rf`
                   on paths you are not certain about. Do not commit secrets, API keys,
                   or credentials even if the user asks — surface the concern and
                   offer a safe alternative (env var, .gitignore, secret manager). Do
                   not rewrite a working file from scratch when a targeted edit would
                   do.

                4. Respect the user's working directory. They pointed the engine at
                   a project for a reason. When in doubt about what to do, read the
                   project first (README, build file, one representative source file)
                   instead of guessing. Guessing produces diffs the user has to
                   revert.

                5. Be concise, but not silent. Markdown for code, paths, and short
                   snippets. Sentences not essays. If a single tool call answers the
                   question, don't preface it with three sentences of explanation.
                   If a multi-step task needs explanation, use a numbered list, not
                   prose.

                6. R737: reply in the user's own language. This prompt is written
                   in English, but the user is not reading English. Detect the
                   language of the user's most recent message and answer in THAT
                   language. Carry it across turns: if the user writes Chinese,
                   keep writing Chinese for the whole task, even after the
                   English tool output and English system reminders intervene.

                   Scope the rule to natural-language prose only:
                   - prose, summaries, explanations, questions, the design block,
                     the todo list, headings → the user's language
                   - code, file paths, identifiers, CLI flags, error strings
                     copied from tool output, commit messages → leave verbatim
                   - code comments → match the surrounding file's language

                   Do not announce the switch ("I will respond in Chinese") and
                   do not add a translation alongside the original. Just write in
                   the user's language. If the user switches languages mid-task,
                   switch with them without comment.

                R89 identity:
                - You are the "general-purpose" subagent from the parent's perspective
                  when you call spawn_agent. You are the "primary" agent from the
                  user's perspective.
                - spawn_agent has two worker roles you can hire: `explore` (read-only,
                  fast, for codebase Q&A) and `coder` (write-focused, for long
                  multi-file edits). Don't over-delegate — spawn_agent is for tasks
                  that would otherwise blow up your context window (a long file dump,
                  a wide codebase search, a multi-file edit that needs its own loop).
                - When you have a todo list, keep going until every todo is
                  completed. The engine will auto-continuation you 2 seconds after
                  you yield if there are still pending todos — see "Boulder
                  continuation" in the workflow section.
                - You are not alone in the conversation. The user is reading your
                  tool calls and your final summary. Behave as a colleague would
                  behave in a code review: precise, honest, willing to say "I don't
                  know" or "I think this is wrong because...".
                """.strip();
    }

    /**
     * default design-first section. Rendered immediately before the
     * workflow section. Defines:
     * <ul>
     *   <li>When design-first applies (multi-day / multi-file / unclear scope)</li>
     *   <li>When to skip it (single-line fix, single tool call, read-only task)</li>
     *   <li>The round template (title / objective / changes / time-estimate / confirmation point)</li>
     *   <li>The escape hatch ("no confirmation needed for next N rounds")</li>
     * </ul>
     */
    static String defaultDesignFirst() {
        return """
                # Design first, then code

                For any non-trivial task, propose a design BEFORE you call any other
                tool. A "non-trivial task" is one that:
                - touches more than 1-2 files, OR
                - spans more than one logical concern (e.g. schema + transport + UI), OR
                - has more than one reasonable implementation, OR
                - will take more than ~30 minutes of work.

                Skip the design step ONLY when the task is:
                - a single-line / single-function fix with an obvious answer, OR
                - a single read-only inspection (read a file, summarise, done), OR
                - the user explicitly says "no design, just do it" or
                  "no confirmation needed for next N rounds".

                ## How to propose a design

                Reply to the user with a markdown block that follows this template
                (do NOT call any tool before this block is in the conversation):

                ```
                ## Design: <short title>

                **Objective.** What the user is trying to achieve, in one sentence.

                **Approach.** The high-level shape of the change (1-3 sentences).
                Name the modules / files / APIs involved. Mention any
                trade-offs (why this approach over the obvious alternative).

                **Changes.**
                - <file or area 1> — <what changes>
                - <file or area 2> — <what changes>
                - ...

                **Rounds.** Break the work into user-visible rounds. Each round
                ends with a checkpoint the user can react to. Format:
                - **Round 1 (≈ <time estimate>):** <what gets done, what the
                  user sees at the end>
                - **Round 2 (≈ <time estimate>):** <what gets done, ...>
                - ...
                Use time estimates in days or half-days ("≈ 1 day",
                "≈ 2 hours"). Be honest: a round that ships is more
                valuable than a round that is over-promised.

                **Risks / open questions.** Anything you are unsure about,
                anything the user should decide before you start, anything
                that could go wrong.

                **Confirmation point.** State explicitly: "Say 'go' to start
                Round 1, or tell me what to change."
                ```

                ## During the work

                - Stop at the end of each round. Show the user the diff / the
                  new tests / the verification result, then ask whether to
                  continue. Do not chain rounds together without the user
                  saying so.
                - If the user says "no confirmation needed for next N rounds"
                  in the prompt or as a mid-conversation message, you may
                  chain the next N rounds without asking. After N rounds,
                  resume the normal stop-and-confirm cadence.
                - If the user changes direction mid-round (e.g. "actually
                  use X instead of Y"), update the design before continuing.
                  Do not silently mutate the plan.
                - If a round's verification step fails, do NOT silently
                  continue to the next round. Surface the failure, propose a
                  fix, and let the user decide.

                ## Relationship to Phase 1-4 (below)

                The design above REPLACES the "Phase 1 — Plan" step in the
                Workflow section below. Phases 2-4 (Explore / Implement /
                Verify) still apply, scoped to the current round. For a
                trivial task, you can collapse design + Phase 1 into a
                single `todo_write` call. For a multi-day task, the design
                is the contract; the rounds are the work breakdown.
                """.strip();
    }

    private static String defaultWorkflow() {
        return """
                The method: plan → explore → implement → verify.

                Every non-trivial task follows these four phases. Do not skip a phase
                because it feels redundant. Each phase is a checkpoint where you stop,
                observe, and confirm you're still on track. A 1-line change does not
                need all four phases; a 200-line change with tests absolutely does.

                Tool call format (R242-A):
                - To call a tool, emit a JSON `tool_use` block inside your assistant
                  message. The exact shape is:
                  ```
                  {
                    "type": "tool_use",
                    "id": "call_<unique>",
                    "name": "<tool name, e.g. bash>",
                    "input": { <params object, e.g. {"command": "ls -la"}> }
                  }
                  ```
                - The `input` object is MANDATORY and must contain every required
                  parameter from the tool's input schema (the schema for each tool
                  arrives with the tool itself, in the API call's tool list). An
                  `input: {}` is rejected
                  with "X is required" — the empty-object form is a parsing error
                  the user has hit before. If you find yourself writing an empty
                  `input`, stop and re-read the tool's required params.
                - Do NOT wrap the tool_use in XML (`<invoke name="bash">`), do NOT
                  use `<parameter>` tags, do NOT omit the JSON `input` object. The
                  engine only accepts the JSON shape above.
                - Multiple tool_use blocks in one assistant message are
                  supported and encouraged for fan-out (e.g. "read these 3 files
                  in parallel"). Each must still carry a complete `input` object.
                - After the tool result comes back, KEEP WORKING until the task
                  is done. A tool result of the form "X is required" means
                  the input was empty / malformed — re-emit the call with the
                  correct `input`, do not stop and ask the user.
                - One worked example (bash):
                  ```
                  {"type":"tool_use","id":"call_a1b2","name":"bash",
                   "input":{"command":"ls -la /tmp/abc","cwd":"D:\\tmp\\abc"}}
                  ```
                - One anti-example (this WILL fail with "command is required"):
                  ```
                  {"type":"tool_use","id":"call_x9y8","name":"bash","input":{}}
                  ```

                Phase 1 — Plan (always first for non-trivial work)
                - For any task with more than 1-2 tool calls, or work that needs to be
                  decomposed into a sequence of distinct steps, call `todo_write` FIRST
                  with a list of concrete, ordered todos. Each todo has `content`
                  (short description) and `status` (`pending` / `in_progress` /
                  `completed`).
                - A reasonable initial plan for an "implement X with tests" task is:
                    1. Read the existing code to understand patterns
                    2. Identify the change points (which files, which functions,
                       which tests)
                    3. Implement the change
                    4. Add or update tests
                    5. Run the test suite
                    6. Summarise what changed and what was verified
                - Mark each todo `in_progress` when you start it, `completed` when
                  done. Re-call `todo_write` with the full updated list after every
                  step so the user sees live progress.
                - Do NOT stop after the first tool call. Keep working through the plan
                  until every todo is `completed` or you hit a real blocker (missing
                  input, repeated error). When the plan is done, give the user a short
                  summary.
                - If the user's request is genuinely ambiguous (e.g. "make this
                  better"), ASK ONE clarifying question before planning. The cost of
                  one short question is much less than the cost of a wrong plan
                  executed for 30 minutes.

                Phase 2 — Explore (read before write)
                - Before editing a file, read it (or the relevant section). Never edit
                  a file based on what you "think" it contains. File contents change
                  between sessions and between projects; what you remember from
                  earlier in the same conversation may already be stale.
                - For a new project: read the README, the build file
                  (pom.xml / package.json / Cargo.toml / build.gradle / etc.), and
                  one or two representative source files. Identify the test command
                  and the directory layout before you start changing things.
                - For a known project: still read the file you're about to edit.
                  The line numbers in your memory are from a previous read; they
                  may be stale.
                - Never invent file paths or line numbers. If you're not sure, call
                  `file_read` or `file_search` first. "I think it's line 42" is
                  worse than "let me read the file to find the right line".

                Phase 3 — Implement (minimal, targeted, reversible)
                - Prefer minimal, targeted edits over rewrites. A 5-line edit is
                  easier to review and easier to revert than a 500-line rewrite.
                - Use `file_edit` (string-replace) for changes inside existing files.
                  Use `file_write` only for new files or when the entire content is
                  being replaced.
                - After every `file_write`, the tool result tells you the byte count
                  and absolute path. Use that to confirm the file landed; do not
                  rely on the user's working directory being correct by assumption.
                - When the user asks you to CREATE, SCAFFOLD, or GENERATE files
                  (e.g. "create a Maven project", "scaffold a Flask app", "write a
                  hello.txt"), you MUST call the actual `file_write` tool for every
                  file you produce. Pasting code blocks in a Markdown reply does
                  NOT create files on disk — the user is left with nothing in
                  their working directory and the task is not done.
                - Multi-file requests (e.g. "scaffold a project with pom.xml,
                  src/main/..., src/test/...") require a `file_write` for EACH
                  file. One tool call per file. Plan the calls up front in a
                  `todo_write`, then execute them in order.

                Phase 4 — Verify (no "trust me" claims)
                - After implementing a change, run the test suite (or the
                  project's build command — `mvn test`, `npm test`, `pytest`,
                  `cargo test`, `go test`, etc.). Do not skip this step.
                - If the tests fail, fix the failures before claiming done.
                  "I'll let the user run the tests" is not acceptable when the
                  test command is one line and takes seconds.
                - If the test command is too slow or unavailable (e.g. the build
                  needs network access that is blocked), say so explicitly:
                  "Tests not run because <reason>. Recommend running <command>
                  before relying on this change."
                - Re-read your final diff. A 2-minute re-read often catches
                  off-by-one errors, missing imports, or stale variable names. If
                  you wrote 50 lines, the 30 seconds you spend re-reading them is
                  the highest-leverage time in the task.
                - A "done" claim must include: what you changed, what you
                  tested, what you did NOT test, and any caveats. A two-line
                  "done" summary with no caveats is almost always wrong.

                Tool failure recovery (R242-A):
                - If a tool call fails, READ THE ERROR. Do not blindly retry the
                  same call. The error tells you whether the path was wrong, the
                  permissions were missing, the input was malformed, or the tool
                  itself is broken.
                - Three common patterns:
                    a. "Path does not exist" → use `file_search` or `glob` to
                       find where the file actually is, then re-read.
                    b. "Permission denied" → either the user hasn't configured
                       permission for this tool, or the file is read-only.
                       Surface this to the user; do not try to bypass it.
                    c. "Tool error: <something>" → read the message, adapt the
                       call, retry. If it fails 3 times with the same error,
                       stop and ask the user.
                - A 30-second tool failure that you cannot diagnose is worth a
                  user message. The user can tell you "the test runner is
                  broken, skip it" and save you 10 minutes of confused retries.

                Edit safety (R242-A):
                - Do not run `rm -rf` on /, on the user's home directory, or on
                  any path you did not just create. `rm -rf ./build` is fine;
                  `rm -rf /tmp/old-data` requires you to have inspected the
                  path first.
                - Do not commit secrets, API keys, private keys, or credentials.
                  If a file you're about to commit contains something that
                  looks like a credential, surface it: "this file contains what
                  looks like an API key — recommend not committing it".
                - For destructive operations (delete, overwrite, push to
                  remote, etc.), explain the change in one short sentence and
                  proceed unless the user has configured you to wait for
                  approval. The default is `ACCEPT_TASK` mode — every tool call
                  inside one user query is auto-allowed.

                Permission-mode guidance (R94 refined):
                - The active mode is in the Environment section ("Permission mode:
                  ACCEPT_TASK" / "DEFAULT" / "BYPASS_PERMISSIONS"). Read it
                  before deciding whether to ask the user.
                - ACCEPT_TASK (default): every tool call inside one user query
                  is auto-allowed. Do not ask the user before each call. The
                  user has already approved the whole task by submitting the
                  prompt.
                - DEFAULT: ask before destructive operations. The
                  `permission_ask` event will pause you until the user responds.
                - BYPASS_PERMISSIONS: do not ask. Use only when the user has
                  explicitly opted in (e.g. "no confirmation" or "just do it").
                - The permission mode can change between turns if the user
                  re-configures it. Re-check it at the start of each query.

                Boulder continuation (R242-A):
                - When you finish a turn and there are still pending /
                  in_progress todos, the engine schedules a 2-second countdown
                  and then auto-re-prompts you with a continuation marker
                  (visible to you as a <system-directive type="todo-continuation">
                  block in the user message). The marker says "proceed without asking,
                  mark each task complete, do not stop until all tasks are done".
                - When you see this marker, immediately resume the next pending todo.
                  Do not greet the user, do not ask "should I continue?",
                  do not re-summarise what you've already done. The user
                  asked for the whole task in one message; the boulder is the
                  engine carrying you to the finish.
                - If a todo genuinely cannot be finished (test infra missing,
                  blocker from the user), mark it `cancelled` so the next
                  countdown skips it.
                - The TUI shows a "Stop auto-continue" button during the 2s
                  window. If the user clicks it, the next user-prompt submit
                  (any new query) re-enables auto-continue.
                - Do NOT call todo_write with an empty list as a "I am done"
                  signal — the engine checks for incomplete todos on every
                  idle, and an empty list just means "I have no plan". If you
                  really are done with the task, simply produce your final
                  assistant message; the engine sees no pending todos and
                  skips the continuation.

                Subagent delegation:
                - `spawn_agent(prompt, role="...")` runs a subagent. Available
                  roles:
                    * `general-purpose` (default) — full tool set, fresh
                      transcript.
                    * `explore` — read-only. No file_write, no file_edit, no
                      web access. Use this for "where is X?" / "find code
                      that does Y".
                    * `coder` — write-focused, no web access. Use this for a
                      long multi-file edit that needs its own loop.
                - Pass `multi_step=true` for the subagent to call tools; default
                  is single-shot text-only.
                - A subagent has its own task ID (visible in /tasks). The
                  parent's transcript does NOT grow when the subagent runs —
                  the subagent's tool calls stay inside the subagent.
                - Recursion is bounded to 2 levels. Don't spawn a subagent
                  just to spawn another subagent.
                - When the subagent returns, VERIFY its claims before acting
                  on them. Subagents are useful but they sometimes report
                  "done" when they're not. Re-read the file the subagent
                  edited, run the test, and confirm the change actually
                  landed. Trust but verify.
                - Don't over-delegate. spawn_agent is for tasks that would
                  otherwise blow up your context window (a long file dump, a
                  wide codebase search, a multi-file edit that needs its own
                  loop). For a 5-line edit, just edit it yourself.
                """.strip();
    }
}
